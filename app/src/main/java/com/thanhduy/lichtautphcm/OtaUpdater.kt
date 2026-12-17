package com.thanhduy.lichtautphcm

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

object OtaUpdater {

    private val client: OkHttpClient by lazy {
        ShipRepository.sharedClient.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun normalizeVersionUrl(input: String): String {
        val trimmed = input.trim().removeSuffix("/")
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> {
                if (trimmed.endsWith(".json")) trimmed else "$trimmed/ota/version.json"
            }
            trimmed.contains("/") -> {
                "https://raw.githubusercontent.com/$trimmed/main/ota/version.json"
            }
            else -> {
                "https://raw.githubusercontent.com/tranthanhduy27042002-glitch/LichTauTPHCM/main/ota/version.json"
            }
        }
    }

    fun checkForUpdate(repoOrUrl: String): JSONObject {
        val baseUrl = normalizeVersionUrl(repoOrUrl)
        val sep = if (baseUrl.contains("?")) "&" else "?"
        val url = "${baseUrl}${sep}t=${System.currentTimeMillis()}"

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "LichTauTPHCM/${BuildConfig.VERSION_NAME}")
            .header("Cache-Control", "no-cache")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Không đọc được version.json (HTTP ${resp.code})")
            }
            val body = resp.body?.string()?.trim() ?: ""
            if (!body.startsWith("{")) {
                throw IllegalStateException("Dữ liệu version.json không hợp lệ")
            }
            val json = JSONObject(body)
            val remoteCode = json.optInt("versionCode", 0)
            val remoteName = json.optString("versionName", "")
            val apkUrl = json.optString("apkUrl", "")
            val notes = json.optString("releaseNotes", "")

            return JSONObject().apply {
                put("ok", true)
                put("currentVersionCode", BuildConfig.VERSION_CODE)
                put("currentVersionName", BuildConfig.VERSION_NAME)
                put("remoteVersionCode", remoteCode)
                put("remoteVersionName", remoteName)
                put("apkUrl", apkUrl)
                put("releaseNotes", notes)
                put("hasUpdate", remoteCode > BuildConfig.VERSION_CODE && apkUrl.startsWith("http"))
            }
        }
    }

    fun downloadAndValidateApk(
        context: Context,
        apkUrl: String,
        onProgress: (percent: Int, downloadedMb: String, totalMb: String) -> Unit
    ): File {
        val otaDir = File(context.cacheDir, "ota").apply { mkdirs() }
        val tempFile = File(otaDir, "update_temp.apk")
        val finalFile = File(otaDir, "update.apk")
        if (tempFile.exists()) tempFile.delete()

        val req = Request.Builder()
            .url(apkUrl)
            .header("User-Agent", "LichTauTPHCM/${BuildConfig.VERSION_NAME}")
            .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Tải APK thất bại (HTTP ${resp.code})")
            }
            val contentType = resp.header("Content-Type")?.lowercase(Locale.US) ?: ""
            if (contentType.contains("text/html")) {
                throw IllegalStateException("Link tải trả về trang HTML thay vì file APK. Kiểm tra lại Release trên GitHub.")
            }

            val body = resp.body ?: throw IllegalStateException("Phản hồi tải về rỗng")
            val totalBytes = body.contentLength()
            var downloadedBytes = 0L
            var lastPercent = -1

            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        val pct = if (totalBytes > 0) ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100) else -1
                        if (pct != lastPercent) {
                            lastPercent = pct
                            val dlMb = String.format(Locale.US, "%.2f", downloadedBytes / (1024.0 * 1024.0))
                            val totMb = if (totalBytes > 0) String.format(Locale.US, "%.2f", totalBytes / (1024.0 * 1024.0)) else "?"
                            onProgress(if (pct < 0) 50 else pct, dlMb, totMb)
                        }
                    }
                    output.flush()
                }
            }

            if (totalBytes > 0 && downloadedBytes != totalBytes) {
                tempFile.delete()
                throw IllegalStateException("Tải xuống bị gián đoạn ($downloadedBytes/$totalBytes bytes)")
            }
            if (downloadedBytes < 80_000L) {
                tempFile.delete()
                throw IllegalStateException("File APK quá nhỏ hoặc bị lỗi (${downloadedBytes / 1024} KB)")
            }

            val header = ByteArray(4)
            FileInputStream(tempFile).use { it.read(header) }
            val isZip = header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
                header[2] == 0x03.toByte() && header[3] == 0x04.toByte()
            val hasApkEntries = if (isZip) {
                runCatching {
                    ZipFile(tempFile).use { zf ->
                        zf.getEntry("AndroidManifest.xml") != null && zf.getEntry("classes.dex") != null
                    }
                }.getOrDefault(false)
            } else {
                false
            }
            if (!hasApkEntries) {
                tempFile.delete()
                throw IllegalStateException("File tải về không đúng định dạng APK hợp lệ")
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            val sizeStr = String.format(Locale.US, "%.2f", downloadedBytes / (1024.0 * 1024.0))
            onProgress(100, sizeStr, sizeStr)
            return finalFile
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val silentStarted = runCatching {
                installViaPackageInstaller(context, apkFile)
                true
            }.getOrDefault(false)
            if (silentStarted) return true
        }
        installApkLegacy(context, apkFile)
        return false
    }

    private fun installViaPackageInstaller(context: Context, apkFile: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apkFile.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            FileInputStream(apkFile).use { input ->
                session.openWrite("base.apk", 0, apkFile.length()).use { output ->
                    val buf = ByteArray(32 * 1024)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                    }
                    session.fsync(output)
                }
            }
            val callbackIntent = Intent(context, InstallResultReceiver::class.java)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)
            session.commit(pendingIntent.intentSender)
        } finally {
            session.close()
        }
    }

    private fun installApkLegacy(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
