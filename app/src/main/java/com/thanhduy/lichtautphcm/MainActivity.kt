package com.thanhduy.lichtautphcm

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var pendingApkFile: File? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(webView)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = true
        }
        webView.webViewClient = WebViewClient()
        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")
        webView.loadUrl("file:///android_asset/index.html")
    }

    override fun onResume() {
        super.onResume()
        val pending = pendingApkFile
        if (pending != null && pending.exists() && OtaUpdater.canInstallPackages(this)) {
            pendingApkFile = null
            OtaUpdater.installApk(this, pending)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    private fun callJs(fnName: String, jsonPayload: String) {
        val safe = JSONObject.quote(jsonPayload)
        runOnUiThread {
            webView.evaluateJavascript("if(window.$fnName) window.$fnName($safe);", null)
        }
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun getAppVersion(): String {
            return JSONObject().apply {
                put("versionName", BuildConfig.VERSION_NAME)
                put("versionCode", BuildConfig.VERSION_CODE)
            }.toString()
        }

        @JavascriptInterface
        fun syncShips() {
            scope.launch(Dispatchers.IO) {
                val json = try {
                    ShipRepository.fetchAllAsJson()
                } catch (e: Exception) {
                    JSONObject().apply {
                        put("updatedAt", "")
                        put("ships", org.json.JSONArray())
                        put("errors", org.json.JSONArray().put(e.message ?: "Lỗi đồng bộ"))
                    }.toString()
                }
                callJs("onNativeSyncResult", json)
            }
        }

        @JavascriptInterface
        fun checkOtaUpdate(repoOrUrl: String) {
            scope.launch(Dispatchers.IO) {
                val res = try {
                    OtaUpdater.checkForUpdate(repoOrUrl)
                } catch (e: Exception) {
                    JSONObject().apply {
                        put("ok", false)
                        put("error", e.message ?: "Không kiểm tra được bản cập nhật")
                        put("currentVersionCode", BuildConfig.VERSION_CODE)
                        put("currentVersionName", BuildConfig.VERSION_NAME)
                    }
                }
                callJs("onOtaCheckResult", res.toString())
            }
        }

        @JavascriptInterface
        fun downloadAndInstallOta(apkUrl: String) {
            scope.launch(Dispatchers.IO) {
                try {
                    val file = OtaUpdater.downloadAndValidateApk(
                        this@MainActivity,
                        apkUrl
                    ) { percent, dlMb, totMb ->
                        val p = JSONObject().apply {
                            put("status", "downloading")
                            put("percent", percent)
                            put("downloadedMb", dlMb)
                            put("totalMb", totMb)
                        }
                        callJs("onOtaDownloadProgress", p.toString())
                    }

                    runOnUiThread {
                        if (!OtaUpdater.canInstallPackages(this@MainActivity)) {
                            pendingApkFile = file
                            Toast.makeText(
                                this@MainActivity,
                                "Hãy bật 'Cho phép từ nguồn này' rồi quay lại để cài đặt",
                                Toast.LENGTH_LONG
                            ).show()
                            callJs(
                                "onOtaDownloadProgress",
                                JSONObject().apply {
                                    put("status", "need_permission")
                                    put("message", "Cần cấp quyền cài đặt ứng dụng không xác định, sau đó quay lại app.")
                                }.toString()
                            )
                            OtaUpdater.openInstallPermissionSettings(this@MainActivity)
                        } else {
                            callJs(
                                "onOtaDownloadProgress",
                                JSONObject().apply {
                                    put("status", "ready")
                                    put("percent", 100)
                                    put("message", "Đã xác thực file APK hợp lệ. Đang mở trình cài đặt...")
                                }.toString()
                            )
                            OtaUpdater.installApk(this@MainActivity, file)
                        }
                    }
                } catch (e: Exception) {
                    callJs(
                        "onOtaDownloadProgress",
                        JSONObject().apply {
                            put("status", "error")
                            put("message", e.message ?: "Lỗi tải bản cập nhật")
                        }.toString()
                    )
                }
            }
        }

        @JavascriptInterface
        fun copyText(text: String) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("LichTau", text))
            runOnUiThread {
                Toast.makeText(this@MainActivity, "Đã sao chép thông tin tàu", Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun openUrl(url: String) {
            runOnUiThread {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        }
    }
}
