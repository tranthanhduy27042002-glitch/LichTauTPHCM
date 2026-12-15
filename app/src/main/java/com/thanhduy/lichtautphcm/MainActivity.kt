package com.thanhduy.lichtautphcm

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var webView: WebView
    private var hiddenScraperView: WebView? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingApkFile: File? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0B1220"))
        }

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1220"))
        }
        rootContainer.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(rootContainer)

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = true
        }
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(cm: ConsoleMessage): Boolean {
                if (cm.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, "JS: ${cm.message()}", Toast.LENGTH_SHORT).show()
                    }
                }
                return true
            }
        }
        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        val html = assets.open("index.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        webView.loadDataWithBaseURL(
            "https://app.lichtautphcm.local/",
            html,
            "text/html",
            "UTF-8",
            null
        )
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
        mainHandler.removeCallbacksAndMessages(null)
        hiddenScraperView?.destroy()
        hiddenScraperView = null
        scope.cancel()
    }

    private fun callJs(fnName: String, jsonPayload: String) {
        val safe = JSONObject.quote(jsonPayload)
        runOnUiThread {
            webView.evaluateJavascript("if(window.$fnName){window.$fnName($safe);}", null)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun scrapeCangVuWithWebView(baseResult: JSONObject) {
        runOnUiThread {
            hiddenScraperView?.destroy()
            val scraper = WebView(this).apply {
                visibility = View.GONE
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.userAgentString =
                    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            }
            hiddenScraperView = scraper
            var extracted = false

            scraper.webViewClient = object : WebViewClient() {
                @SuppressLint("WebViewClientOnReceivedSslError")
                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                    val host = Uri.parse(error?.url ?: "").host ?: ""
                    if (host.endsWith("cangvuhanghaitphcm.gov.vn") || host.endsWith("pilotcosouth.vn")) {
                        handler?.proceed()
                    } else {
                        handler?.cancel()
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (extracted) return
                    extracted = true
                    mainHandler.postDelayed({
                        scraper.evaluateJavascript(
                            "(function(){return document.documentElement?document.documentElement.outerHTML:'';})()"
                        ) { raw ->
                            scope.launch(Dispatchers.IO) {
                                val html = runCatching {
                                    JSONArray("[$raw]").optString(0, "")
                                }.getOrDefault("")
                                val extra = if (html.isNotBlank()) {
                                    ShipRepository.parseHtmlTables(html, "Cảng vụ TP.HCM")
                                } else {
                                    emptyList()
                                }
                                if (extra.isNotEmpty()) {
                                    val ships = baseResult.optJSONArray("ships") ?: JSONArray()
                                    extra.forEach { ships.put(it) }
                                    baseResult.put("cangvuCount", extra.size)
                                    baseResult.put("updatedAt", ShipRepository.nowVnTime())
                                    baseResult.put("ships", ships)
                                    callJs("onNativeSyncResult", baseResult.toString())
                                }
                            }
                            runOnUiThread {
                                hiddenScraperView?.destroy()
                                hiddenScraperView = null
                            }
                        }
                    }, 4500)
                }
            }
            scraper.loadUrl(ShipRepository.URL_CANGVU_PLAN)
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
                val result = try {
                    ShipRepository.fetchAll()
                } catch (e: Exception) {
                    JSONObject().apply {
                        put("updatedAt", ShipRepository.nowVnTime())
                        put("cangvuCount", 0)
                        put("pilotcoCount", 0)
                        put("ships", JSONArray())
                        put("errors", JSONArray().put(e.message ?: "Lỗi đồng bộ"))
                    }
                }
                callJs("onNativeSyncResult", result.toString())

                if (result.optInt("cangvuCount", 0) == 0) {
                    scrapeCangVuWithWebView(result)
                }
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
