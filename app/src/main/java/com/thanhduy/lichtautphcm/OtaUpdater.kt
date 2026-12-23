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

    private const val DEFAULT_REPO = "tranthanhduy27042002-glitch/LichTauTPHCM"
    private val semverRegex = Regex("""(\d+)\.(\d+)(?:\.(\d+))?""")

    private val client: OkHttpClient by lazy {
        ShipRepository.secureClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private fun extractRepoSlug(input: String): String {
        val trimmed = input.trim().removeSuffix("/")
        if (trimmed.isEmpty()) return DEFAULT_REPO
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            val parts = trimmed.split("/").filter { it.isNotBlank() }
            return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else DEFAULT_REPO
        }
        val m = Regex("""github(?:usercontent)?\.com/([^/]+/[^/]+)""").find(trimmed)
        return m?.groupValues?.getOrNull(1)?.removeSuffix(".git") ?: DEFAULT_REPO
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
                "https://raw.githubusercontent.com/$DEFAULT_REPO/main/ota/version.json"
            }
        }
    }

    private fun compareSemver(a: String, b: String): Int {
        val ma = semverRegex.find(a) ?: return 0
        val mb = semverRegex.find(b) ?: return 0
        val a1 = ma.groupValues[1].toIntOrNull() ?: 0
        val a2 = ma.groupValues[2].toIntOrNull() ?: 0
        val a3 = ma.groupValues[3].toIntOrNull() ?: 0
        val b1 = mb.groupValues[1].toIntOrNull() ?: 0
        val b2 = mb.groupValues[2].toIntOrNull() ?: 0
        val b3 = mb.groupValues[3].toIntOrNull() ?: 0
        if (a1 != b1) return a1.compareTo(b1)
        if (a2 != b2) return a2.compareTo(b2)
        return a3.compareTo(b3)
    }

    private fun semverToNumericCode(verName: String): Int {
        val m = semverRegex.find(verName) ?: return 0
        val major = m.groupValues[1].toIntOrNull() ?: 0
        val minor = m.groupValues[2].toIntOrNull() ?: 0
        val patch = m.groupValues[3].toIntOrNull() ?: 0
        return if (minor < 10 && patch < 10) {
            major * 100 + minor * 10 + patch
        } else {
            major * 10000 + minor * 100 + patch
        }
    }

    private data class RemoteReleaseInfo(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val notes: String,
        val isEstimatedCode: Boolean = false
    )

    private fun fetchFromVersionJson(repoOrUrl: String): RemoteReleaseInfo? {
        val baseUrl = normalizeVersionUrl(repoOrUrl)
        val sep = if (baseUrl.contains("?")) "&" else "?"
        val url = "${baseUrl}${sep}t=${System.currentTimeMillis()}"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "LichTauTPHCM/${BuildConfig.VERSION_NAME}")
            .header("Cache-Control", "no-cache, no-store")
            .build()

        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string()?.trim() ?: return@use null
                if (!body.startsWith("{")) return@use null
                val json = JSONObject(body)
                val rCode = json.optInt("versionCode", 0)
                val rName = json.optString("versionName", "").trim()
                val apkUrl = json.optString("apkUrl", "").trim()
                val notes = json.optString("releaseNotes", "").trim()
                if (!apkUrl.startsWith("https://")) return@use null
                RemoteReleaseInfo(rCode, rName, apkUrl, notes, isEstimatedCode = false)
            }
        }.getOrNull()
    }

    private fun fetchFromGithubReleaseApi(repoSlug: String): RemoteReleaseInfo? {
        val url = "https://api.github.com/repos/$repoSlug/releases/latest"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "LichTauTPHCM/${BuildConfig.VERSION_NAME}")
            .header("Accept", "application/vnd.github+json")
            .header("Cache-Control", "no-cache")
            .build()

        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string()?.trim() ?: return@use null
                if (!body.startsWith("{")) return@use null
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").trim().removePrefix("v").removePrefix("V")
                val notes = json.optString("body", "").trim().take(240)
                val assets = json.optJSONArray("assets") ?: return@use null
                var apkUrl = ""
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name", "").lowercase(Locale.US)
                    val dl = a.optString("browser_download_url", "").trim()
                    if (name.endsWith(".apk") && dl.startsWith("https://")) {
                        apkUrl = dl
                        break
                    }
                }
                if (apkUrl.isBlank()) return@use null
                val codeEst = semverToNumericCode(tag)
                RemoteReleaseInfo(codeEst, tag, apkUrl, notes, isEstimatedCode = true)
            }
        }.getOrNull()
    }

    /**
     * Checks BOTH `ota/version.json` AND GitHub Releases API (`releases/latest`), picking whichever is newer.
     * Prevents missed updates when CDN caches `version.json` or when a Release was published without updating `version.json`.
     */
    fun checkForUpdate(repoOrUrl: String): JSONObject {
        val repoSlug = extractRepoSlug(repoOrUrl)
        val fromJson = fetchFromVersionJson(repoOrUrl)
        val fromRelease = fetchFromGithubReleaseApi(repoSlug)

        val chosen = when {
            fromJson != null && fromRelease != null -> {
                val cmpName = compareSemver(fromRelease.versionName, fromJson.versionName)
                if (cmpName > 0 || (cmpName == 0 && !fromRelease.isEstimatedCode && fromRelease.versionCode > fromJson.versionCode)) {
                    fromRelease
                } else {
                    fromJson
                }
            }
            fromJson != null -> fromJson
            fromRelease != null -> fromRelease
            else -> throw IllegalStateException("Không thể kết nối GitHub để kiểm tra bản cập nhật.")
        }

        val semverCmp = compareSemver(chosen.versionName, BuildConfig.VERSION_NAME)
        val newerByName = semverCmp > 0
        val newerByCode = !chosen.isEstimatedCode && chosen.versionCode > BuildConfig.VERSION_CODE &&
            (chosen.versionName.isBlank() || semverCmp >= 0)
        val hasUpdate = chosen.apkUrl.startsWith("https://") && (newerByName || newerByCode)

        return JSONObject().apply {
            put("ok", true)
            put("currentVersionCode", BuildConfig.VERSION_CODE)
            put("currentVersionName", BuildConfig.VERSION_NAME)
            put("remoteVersionCode", chosen.versionCode)
            put("remoteVersionName", chosen.versionName)
            put("apkUrl", chosen.apkUrl)
            put("releaseNotes", chosen.notes)
            put("hasUpdate", hasUpdate)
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
