package com.thanhduy.lichtautphcm

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.app.Activity
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpCookie
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private val syncExecutor = Executors.newSingleThreadExecutor()
    private val httpExecutor = Executors.newFixedThreadPool(2)
    private val isSyncing = AtomicBoolean(false)

    companion object {
        private const val DEFAULT_SOURCE_URL =
            "https://cangvuhanghaitphcm.gov.vn/index.aspx?page=shipschedule&cat=3107"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        private const val MAX_PAGES_PER_DAY = 12
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        applyStatusBarStyle(true)

        webView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#0b1120"))
        }
        setContentView(webView)

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        }

        webView.clearCache(true)
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: ""
                if (scheme == "http" || scheme == "https") {
                    openInBrowser(uri.toString())
                    return true
                }
                return false
            }
        }

        val bridge = AndroidBridge()
        webView.addJavascriptInterface(bridge, "AndroidBridge")
        webView.addJavascriptInterface(bridge, "Android")
        webView.loadUrl("file:///android_asset/index.html")
    }

    override fun onDestroy() {
        super.onDestroy()
        syncExecutor.shutdownNow()
        httpExecutor.shutdownNow()
        webView.destroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (this::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    private fun applyStatusBarStyle(isDark: Boolean) {
        try {
            window.statusBarColor = if (isDark) Color.parseColor("#0b1120") else Color.parseColor("#f1f5f9")
            window.navigationBarColor = if (isDark) Color.parseColor("#0b1120") else Color.parseColor("#f1f5f9")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                @Suppress("DEPRECATION")
                val flags = window.decorView.systemUiVisibility
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = if (isDark) {
                    flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
                } else {
                    flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun openInBrowser(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun sendJsCallback(fnName: String, arg1: String?, jsonPayload: String) {
        val b64 = Base64.encodeToString(jsonPayload.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val js = if (arg1 != null) {
            val safeArg = JSONObject.quote(arg1)
            "if(window.$fnName){window.$fnName($safeArg,'$b64');}"
        } else {
            "if(window.$fnName){window.$fnName('$b64');}"
        }
        runOnUiThread {
            if (this::webView.isInitialized) {
                webView.evaluateJavascript(js, null)
            }
        }
    }

    // =========================================================================
    // JavascriptInterface Bridge
    // =========================================================================
    inner class AndroidBridge {

        @JavascriptInterface
        fun getAppInfo(): String {
            val obj = JSONObject()
            val pkg = this@MainActivity.packageName
            try {
                val pInfo = this@MainActivity.packageManager.getPackageInfo(pkg, 0)
                val vCode: Long = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pInfo.versionCode.toLong()
                }
                obj.put("packageName", pkg)
                obj.put("versionName", pInfo.versionName ?: "5.0.0")
                obj.put("versionCode", vCode)
            } catch (_: Exception) {
                obj.put("packageName", pkg)
                obj.put("versionName", "5.0.0")
                obj.put("versionCode", 500L)
            }
            return obj.toString()
        }

        @JavascriptInterface
        fun copyText(text: String) {
            runOnUiThread {
                try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("LichTauTPHCM", text))
                } catch (_: Exception) {
                }
            }
        }

        @JavascriptInterface
        fun openExternal(url: String) {
            runOnUiThread { openInBrowser(url) }
        }

        @JavascriptInterface
        fun setTheme(isDark: Boolean) {
            runOnUiThread { applyStatusBarStyle(isDark) }
        }

        @JavascriptInterface
        fun clearWebCache() {
            runOnUiThread {
                try {
                    webView.clearCache(true)
                } catch (_: Exception) {
                }
            }
        }

        @JavascriptInterface
        fun httpGet(url: String, reqId: String) {
            httpExecutor.execute {
                val resultObj = JSONObject()
                try {
                    val cm = newCookieManager()
                    val busted = appendCacheBuster(url)
                    val res = executeHttp(busted, "GET", null, cm, null)
                    resultObj.put("ok", res.code in 200..299 && res.body.isNotEmpty())
                    resultObj.put("code", res.code)
                    resultObj.put("body", res.body)
                    resultObj.put("error", res.error ?: "")
                } catch (e: Exception) {
                    resultObj.put("ok", false)
                    resultObj.put("code", 0)
                    resultObj.put("body", "")
                    resultObj.put("error", e.message ?: e.javaClass.simpleName)
                }
                sendJsCallback("__onNativeHttpResult", reqId, resultObj.toString())
            }
        }

        @JavascriptInterface
        fun syncSchedule(sourceUrl: String?, todayIso: String, tomorrowIso: String) {
            if (!isSyncing.compareAndSet(false, true)) {
                return
            }
            syncExecutor.execute {
                val payload = JSONObject()
                try {
                    val baseUrl = if (!sourceUrl.isNullOrBlank()) sourceUrl.trim() else DEFAULT_SOURCE_URL
                    val bundle = fetchFullScheduleBundle(baseUrl, todayIso, tomorrowIso)
                    sendJsCallback("__onNativeScheduleSync", null, bundle.toString())
                } catch (e: Exception) {
                    payload.put("ok", false)
                    payload.put("error", e.message ?: "Lỗi đồng bộ không xác định")
                    payload.put("todayIso", todayIso)
                    payload.put("tomorrowIso", tomorrowIso)
                    sendJsCallback("__onNativeScheduleSync", null, payload.toString())
                } finally {
                    isSyncing.set(false)
                }
            }
        }
    }

    // =========================================================================
    // Zero-Cache ASP.NET WebForms Multi-Day & Multi-Page Crawler
    // =========================================================================
    private data class HttpResult(
        val code: Int,
        val finalUrl: String,
        val body: String,
        val error: String? = null
    )

    private data class FormInfo(
        val actionUrl: String,
        val fields: LinkedHashMap<String, String>,
        val dateFields: List<Pair<String, String>>, // (name, currentValue)
        val submitName: String?,
        val submitValue: String?,
        val categorySelectName: String?,
        val categoryOptions: List<Pair<String, String>>,
        val paginationTargets: List<Pair<String, String>>, // (eventTarget, eventArg)
        val paginationUrls: List<String>
    )

    private fun newCookieManager(): CookieManager {
        return CookieManager(null, CookiePolicy.ACCEPT_ALL)
    }

    private fun appendCacheBuster(url: String): String {
        val sep = if (url.contains("?")) "&" else "?"
        return "${url}${sep}_ts=${System.currentTimeMillis()}"
    }

    private fun isoToVnDate(iso: String): String {
        val parts = iso.split("-")
        return if (parts.size == 3) "${parts[2]}/${parts[1]}/${parts[0]}" else iso
    }

    private fun formatDateMatchingSample(iso: String, sampleValue: String): String {
        val parts = iso.split("-")
        if (parts.size != 3) return iso
        val y = parts[0]
        val m = parts[1]
        val d = parts[2]
        return when {
            Regex("^\\d{4}-\\d{2}-\\d{2}").containsMatchIn(sampleValue) -> "$y-$m-$d"
            Regex("^\\d{1,2}-\\d{1,2}-\\d{4}").containsMatchIn(sampleValue) -> "$d-$m-$y"
            else -> "$d/$m/$y"
        }
    }

    private fun nowVnTimestamp(): String {
        val sdf = SimpleDateFormat("HH:mm dd/MM", Locale.ROOT)
        sdf.timeZone = TimeZone.getTimeZone("GMT+07:00")
        return sdf.format(Date())
    }

    private fun fetchFullScheduleBundle(baseUrl: String, todayIso: String, tomorrowIso: String): JSONObject {
        val warnings = JSONArray()
        val todayPages = JSONArray()
        val tomorrowPages = JSONArray()
        val seenHashesToday = HashSet<Int>()
        val seenHashesTomorrow = HashSet<Int>()

        fun addPage(arr: JSONArray, seen: HashSet<Int>, label: String, html: String, url: String) {
            if (html.length < 200) return
            val h = html.hashCode()
            if (seen.add(h)) {
                val p = JSONObject()
                p.put("label", label)
                p.put("url", url)
                p.put("html", html)
                arr.put(p)
            }
        }

        // ---- SESSION 1: TODAY (Fresh CookieManager + Fresh GET) ----
        val cmToday = newCookieManager()
        val firstGetUrl = appendCacheBuster(baseUrl)
        val firstRes = executeHttp(firstGetUrl, "GET", null, cmToday, null)

        if (firstRes.code !in 200..299 || firstRes.body.isEmpty()) {
            return JSONObject().apply {
                put("ok", false)
                put("httpStatus", firstRes.code)
                put("error", firstRes.error ?: "Không kết nối được trang Cảng vụ (HTTP ${firstRes.code})")
                put("todayIso", todayIso)
                put("tomorrowIso", tomorrowIso)
            }
        }

        addPage(todayPages, seenHashesToday, "default_p1", firstRes.body, firstRes.finalUrl)
        val formToday = parseAspNetForm(firstRes.body, firstRes.finalUrl)

        // Crawl ALL pagination pages from default view
        crawlAllPages(
            firstRes.body,
            firstRes.finalUrl,
            cmToday,
            "default",
            todayPages,
            seenHashesToday,
            warnings
        )

        // Also check if a category dropdown has separate Arrival/Departure/Shifting options
        if (formToday.categorySelectName != null && formToday.categoryOptions.size in 2..6) {
            val selectedVal = formToday.fields[formToday.categorySelectName] ?: ""
            val hasAllOption = formToday.categoryOptions.any { (_, lbl) ->
                val l = lbl.lowercase(Locale.ROOT)
                l.contains("tất cả") || l.contains("tat ca") || l.contains("all")
            }
            if (!hasAllOption || formToday.categoryOptions.none { it.first == selectedVal && (it.second.lowercase(Locale.ROOT).contains("tất cả") || it.second.lowercase(Locale.ROOT).contains("all")) }) {
                for ((optVal, optLbl) in formToday.categoryOptions) {
                    if (optVal == selectedVal) continue
                    val l = optLbl.lowercase(Locale.ROOT)
                    if (l.contains("chọn") || l.contains("chon")) continue
                    val catCm = newCookieManager()
                    val catGet = executeHttp(appendCacheBuster(baseUrl), "GET", null, catCm, null)
                    if (catGet.code !in 200..299) continue
                    val catForm = parseAspNetForm(catGet.body, catGet.finalUrl)
                    val postFields = LinkedHashMap(catForm.fields)
                    postFields[formToday.categorySelectName] = optVal
                    if (catForm.submitName != null) {
                        postFields[catForm.submitName] = catForm.submitValue ?: ""
                    } else {
                        postFields["__EVENTTARGET"] = formToday.categorySelectName
                        postFields["__EVENTARGUMENT"] = ""
                    }
                    val catRes = executeHttp(catForm.actionUrl, "POST", encodeForm(postFields), catCm, catGet.finalUrl)
                    if (catRes.code in 200..299 && catRes.body.isNotEmpty()) {
                        addPage(todayPages, seenHashesToday, "cat_${optVal}_p1", catRes.body, catRes.finalUrl)
                        crawlAllPages(catRes.body, catRes.finalUrl, catCm, "cat_${optVal}", todayPages, seenHashesToday, warnings)
                    }
                }
            }
        }

        // Explicit POST for TODAY if form has date fields (in case default page defaults to a subset)
        if (formToday.dateFields.isNotEmpty()) {
            val todayPostCm = newCookieManager()
            val todayGet = executeHttp(appendCacheBuster(baseUrl), "GET", null, todayPostCm, null)
            if (todayGet.code in 200..299 && todayGet.body.isNotEmpty()) {
                val tf = parseAspNetForm(todayGet.body, todayGet.finalUrl)
                val postFields = buildDatePostFields(tf, todayIso)
                val todayPostRes = executeHttp(tf.actionUrl, "POST", encodeForm(postFields), todayPostCm, todayGet.finalUrl)
                if (todayPostRes.code in 200..299 && todayPostRes.body.isNotEmpty()) {
                    addPage(todayPages, seenHashesToday, "today_post_p1", todayPostRes.body, todayPostRes.finalUrl)
                    crawlAllPages(todayPostRes.body, todayPostRes.finalUrl, todayPostCm, "today_post", todayPages, seenHashesToday, warnings)
                }
            }
        }

        // ---- SESSION 2: TOMORROW (100% FRESH CookieManager + FRESH GET + FRESH POST!) ----
        val cmTomorrow = newCookieManager()
        val tomFreshGet = executeHttp(appendCacheBuster(baseUrl), "GET", null, cmTomorrow, null)
        var tomorrowMethod = "none"

        if (tomFreshGet.code in 200..299 && tomFreshGet.body.isNotEmpty()) {
            val tfTom = parseAspNetForm(tomFreshGet.body, tomFreshGet.finalUrl)
            // Always also keep default page available to tomorrow parser in case page renders both today+tomorrow
            addPage(tomorrowPages, seenHashesTomorrow, "tom_base_p1", tomFreshGet.body, tomFreshGet.finalUrl)

            if (tfTom.dateFields.isNotEmpty()) {
                tomorrowMethod = "aspnet_post"
                val tomFields = buildDatePostFields(tfTom, tomorrowIso)
                val tomPostRes = executeHttp(tfTom.actionUrl, "POST", encodeForm(tomFields), cmTomorrow, tomFreshGet.finalUrl)
                if (tomPostRes.code in 200..299 && tomPostRes.body.isNotEmpty()) {
                    addPage(tomorrowPages, seenHashesTomorrow, "tom_post_p1", tomPostRes.body, tomPostRes.finalUrl)
                    crawlAllPages(tomPostRes.body, tomPostRes.finalUrl, cmTomorrow, "tom_post", tomorrowPages, seenHashesTomorrow, warnings)
                } else {
                    warnings.put("POST ngày mai thất bại (HTTP ${tomPostRes.code})")
                }
            } else {
                // Fallback: try query string parameters for Tomorrow
                tomorrowMethod = "query_fallback"
                val vnTom = URLEncoder.encode(isoToVnDate(tomorrowIso), "UTF-8")
                val sep = if (baseUrl.contains("?")) "&" else "?"
                val altUrls = listOf(
                    "${baseUrl}${sep}date=$vnTom&_ts=${System.currentTimeMillis()}",
                    "${baseUrl}${sep}ngay=$vnTom&_ts=${System.currentTimeMillis()}"
                )
                for ((idx, u) in altUrls.withIndex()) {
                    val altRes = executeHttp(u, "GET", null, cmTomorrow, tomFreshGet.finalUrl)
                    if (altRes.code in 200..299 && altRes.body.isNotEmpty()) {
                        addPage(tomorrowPages, seenHashesTomorrow, "tom_q${idx}_p1", altRes.body, altRes.finalUrl)
                    }
                }
            }
        } else {
            warnings.put("Không thể tải phiên mới cho ngày mai (HTTP ${tomFreshGet.code})")
        }

        val diag = JSONObject().apply {
            put("httpStatus", firstRes.code)
            put("firstPageBytes", firstRes.body.length)
            put("todayPagesFetched", todayPages.length())
            put("tomorrowPagesFetched", tomorrowPages.length())
            put("dateFields", JSONArray(formToday.dateFields.map { "${it.first}=${it.second}" }))
            put("submitButton", formToday.submitName ?: "none")
            put("paginationDetected", formToday.paginationTargets.size + formToday.paginationUrls.size)
            put("tomorrowMethod", tomorrowMethod)
            put("warnings", warnings)
        }

        return JSONObject().apply {
            put("ok", true)
            put("syncedAt", nowVnTimestamp())
            put("syncedEpochMs", System.currentTimeMillis())
            put("todayIso", todayIso)
            put("tomorrowIso", tomorrowIso)
            put("todayPages", todayPages)
            put("tomorrowPages", tomorrowPages)
            put("diagnostics", diag)
        }
    }

    private fun buildDatePostFields(form: FormInfo, targetIso: String): LinkedHashMap<String, String> {
        val postFields = LinkedHashMap(form.fields)
        for ((fieldName, sampleVal) in form.dateFields) {
            postFields[fieldName] = formatDateMatchingSample(targetIso, sampleVal)
        }
        // Reset category dropdown to "All" if an "All" option exists
        if (form.categorySelectName != null) {
            val allOpt = form.categoryOptions.firstOrNull { (optVal, lbl) ->
                val l = lbl.lowercase(Locale.ROOT)
                l.contains("tất cả") || l.contains("tat ca") || l.contains("all") || optVal == "" || optVal == "0" || optVal == "-1"
            }
            if (allOpt != null) {
                postFields[form.categorySelectName] = allOpt.first
            }
        }
        if (form.submitName != null) {
            if (form.submitName.startsWith("__LINKBTN__")) {
                postFields["__EVENTTARGET"] = form.submitName.removePrefix("__LINKBTN__")
                postFields["__EVENTARGUMENT"] = ""
            } else {
                postFields[form.submitName] = form.submitValue ?: ""
                postFields["__EVENTTARGET"] = ""
                postFields["__EVENTARGUMENT"] = ""
            }
        } else if (form.dateFields.isNotEmpty()) {
            postFields["__EVENTTARGET"] = form.dateFields[0].first
            postFields["__EVENTARGUMENT"] = ""
        }
        return postFields
    }

    private fun crawlAllPages(
        initialHtml: String,
        initialUrl: String,
        cm: CookieManager,
        prefix: String,
        destArray: JSONArray,
        seenHashes: HashSet<Int>,
        warnings: JSONArray
    ) {
        var curHtml = initialHtml
        var curUrl = initialUrl
        val visitedArgs = HashSet<String>()
        visitedArgs.add("Page\$1")

        // 1. ASP.NET __doPostBack pagination (Page$2, Page$3, ...)
        var pageCount = 1
        while (pageCount < MAX_PAGES_PER_DAY) {
            val f = parseAspNetForm(curHtml, curUrl)
            val nextTarget = f.paginationTargets.firstOrNull { (_, arg) -> !visitedArgs.contains(arg) }
                ?: break
            visitedArgs.add(nextTarget.second)
            pageCount++

            val postFields = LinkedHashMap(f.fields)
            postFields["__EVENTTARGET"] = nextTarget.first
            postFields["__EVENTARGUMENT"] = nextTarget.second
            val res = executeHttp(f.actionUrl, "POST", encodeForm(postFields), cm, curUrl)
            if (res.code in 200..299 && res.body.isNotEmpty()) {
                val h = res.body.hashCode()
                if (seenHashes.add(h)) {
                    val p = JSONObject()
                    p.put("label", "${prefix}_p${pageCount}")
                    p.put("url", res.finalUrl)
                    p.put("html", res.body)
                    destArray.put(p)
                }
                curHtml = res.body
                curUrl = res.finalUrl
            } else {
                warnings.put("Lỗi tải trang ${nextTarget.second} (HTTP ${res.code})")
                break
            }
        }

        // 2. Direct link pagination (if any href pagination exists instead of postback)
        val initialForm = parseAspNetForm(initialHtml, initialUrl)
        var hrefCount = 0
        for (pUrl in initialForm.paginationUrls) {
            if (hrefCount >= MAX_PAGES_PER_DAY - 1) break
            hrefCount++
            val res = executeHttp(appendCacheBuster(pUrl), "GET", null, cm, initialUrl)
            if (res.code in 200..299 && res.body.isNotEmpty()) {
                val h = res.body.hashCode()
                if (seenHashes.add(h)) {
                    val p = JSONObject()
                    p.put("label", "${prefix}_link_${hrefCount}")
                    p.put("url", res.finalUrl)
                    p.put("html", res.body)
                    destArray.put(p)
                }
            }
        }
    }

    private fun parseAspNetForm(html: String, baseUrl: String): FormInfo {
        val fields = LinkedHashMap<String, String>()
        val dateFields = ArrayList<Pair<String, String>>()
        var submitName: String? = null
        var submitValue: String? = null
        var categorySelectName: String? = null
        val categoryOptions = ArrayList<Pair<String, String>>()

        // Resolve <form action="...">
        var actionUrl = baseUrl
        val formMatch = Regex("<form[^>]*\\baction\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).find(html)
        if (formMatch != null) {
            val rawAction = decodeHtmlEntities(formMatch.groupValues[1]).trim()
            if (rawAction.isNotEmpty()) {
                actionUrl = resolveUrl(baseUrl, rawAction)
            }
        }

        // Parse <input ...>
        val inputRegex = Regex("<input\\b([^>]*)/?>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        for (m in inputRegex.findAll(html)) {
            val attrs = parseTagAttrs(m.groupValues[1])
            val name = attrs["name"] ?: continue
            if (name.isBlank()) continue
            val type = (attrs["type"] ?: "text").lowercase(Locale.ROOT)
            val value = attrs["value"] ?: ""
            val id = attrs["id"] ?: ""
            val nLower = (name + " " + id).lowercase(Locale.ROOT)

            when (type) {
                "submit", "image" -> {
                    val vLower = value.lowercase(Locale.ROOT)
                    val isSearchBtn = Regex("xem|tim|search|loc|filter|view|ok|tra\\s*cuu|btnxem|btntim|btnsearch|btnloc")
                        .containsMatchIn("$nLower $vLower")
                    if (isSearchBtn || submitName == null) {
                        if (isSearchBtn) {
                            submitName = name
                            submitValue = value
                        } else if (submitName == null && !nLower.contains("login") && !nLower.contains("cancel")) {
                            submitName = name
                            submitValue = value
                        }
                    }
                }
                "checkbox", "radio" -> {
                    if (attrs.containsKey("checked")) {
                        fields[name] = if (value.isNotEmpty()) value else "on"
                    }
                }
                "button", "reset", "file" -> { /* skip */ }
                else -> {
                    fields[name] = value
                    val isDateField = type == "date" ||
                        Regex("ngay|date|tungay|denngay|fromdate|todate|txtdate|txtngay|cal").containsMatchIn(nLower) ||
                        Regex("^\\d{1,2}[/-]\\d{1,2}[/-]\\d{4}$").matches(value.trim()) ||
                        Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(value.trim())
                    if (isDateField && type != "hidden") {
                        dateFields.add(Pair(name, value))
                    }
                }
            }
        }

        // Parse <button type="submit" ...> and ASP.NET LinkButton <a href="javascript:__doPostBack(...)">
        if (submitName == null) {
            val btnRegex = Regex("<button\\b([^>]*)>(.*?)</button>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            for (bm in btnRegex.findAll(html)) {
                val bAttrs = parseTagAttrs(bm.groupValues[1])
                val bName = bAttrs["name"] ?: continue
                val bText = decodeHtmlEntities(bm.groupValues[2].replace(Regex("<[^>]+>"), " ")).lowercase(Locale.ROOT)
                val bAll = (bName + " " + (bAttrs["id"] ?: "") + " " + bText).lowercase(Locale.ROOT)
                if (Regex("xem|tim|search|loc|filter|view|tra\\s*cuu").containsMatchIn(bAll)) {
                    submitName = bName
                    submitValue = bAttrs["value"] ?: ""
                    break
                }
            }
        }
        if (submitName == null) {
            val linkBtnRegex = Regex("<a\\b[^>]*href\\s*=\\s*['\"]javascript:__doPostBack\\s*\\(\\s*['\"]([^'\"]+)['\"]\\s*,\\s*['\"]['\"]\\s*\\)[^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            for (lm in linkBtnRegex.findAll(html)) {
                val lTgt = decodeHtmlEntities(lm.groupValues[1])
                val lText = decodeHtmlEntities(lm.groupValues[2].replace(Regex("<[^>]+>"), " ")).lowercase(Locale.ROOT)
                if (Regex("xem|tim|search|loc|filter|view|tra\\s*cuu|btnxem|btntim|btnsearch").containsMatchIn("$lTgt $lText")) {
                    submitName = "__LINKBTN__$lTgt"
                    submitValue = ""
                    break
                }
            }
        }

        // Parse <select ...> ... </select>
        val selectRegex = Regex("<select\\b([^>]*)>(.*?)</select>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val optionRegex = Regex("<option\\b([^>]*)>(.*?)</option>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        for (sm in selectRegex.findAll(html)) {
            val sAttrs = parseTagAttrs(sm.groupValues[1])
            val sName = sAttrs["name"] ?: continue
            if (sName.isBlank()) continue
            val inner = sm.groupValues[2]
            val opts = ArrayList<Pair<String, String>>()
            var selectedVal: String? = null
            for (om in optionRegex.findAll(inner)) {
                val oAttrs = parseTagAttrs(om.groupValues[1])
                val oText = decodeHtmlEntities(om.groupValues[2].replace(Regex("<[^>]+>"), " ")).trim()
                val oVal = oAttrs["value"] ?: oText
                opts.add(Pair(oVal, oText))
                if (oAttrs.containsKey("selected")) {
                    selectedVal = oVal
                }
            }
            if (selectedVal == null && opts.isNotEmpty()) {
                selectedVal = opts[0].first
            }
            if (selectedVal != null) {
                fields[sName] = selectedVal
            }

            // Detect category dropdown (Arrival / Departure / Shifting)
            val allLabels = opts.joinToString(" ") { it.second.lowercase(Locale.ROOT) }
            if (categorySelectName == null &&
                (allLabels.contains("vào") || allLabels.contains("vao") || allLabels.contains("cập")) &&
                (allLabels.contains("rời") || allLabels.contains("roi"))
            ) {
                categorySelectName = sName
                categoryOptions.clear()
                categoryOptions.addAll(opts)
            }
        }

        // Detect ASP.NET GridView / DataPager __doPostBack pagination
        val paginationTargets = ArrayList<Pair<String, String>>()
        val seenTargets = HashSet<String>()
        val pbRegex = Regex("__doPostBack\\s*\\(\\s*['\"]([^'\"]+)['\"]\\s*,\\s*['\"](Page\\$\\d+|Next|Last)['\"]\\s*\\)", RegexOption.IGNORE_CASE)
        for (pm in pbRegex.findAll(html)) {
            val tgt = decodeHtmlEntities(pm.groupValues[1])
            val arg = decodeHtmlEntities(pm.groupValues[2])
            if (arg.equals("Page\$1", ignoreCase = true)) continue
            val key = "$tgt|$arg"
            if (seenTargets.add(key)) {
                paginationTargets.add(Pair(tgt, arg))
            }
        }

        // Detect direct href pagination links (e.g. ?page=shipschedule&cat=3107&p=2)
        val paginationUrls = ArrayList<String>()
        val seenUrls = HashSet<String>()
        val hrefRegex = Regex("<a\\b[^>]*\\bhref\\s*=\\s*['\"]([^'\"]*(?:[?&](?:p|pg|pagenum|pageindex)=\\d+)[^'\"]*)['\"]", RegexOption.IGNORE_CASE)
        for (hm in hrefRegex.findAll(html)) {
            val resolved = resolveUrl(baseUrl, decodeHtmlEntities(hm.groupValues[1]))
            if (resolved != baseUrl && seenUrls.add(resolved)) {
                paginationUrls.add(resolved)
            }
        }

        return FormInfo(
            actionUrl = actionUrl,
            fields = fields,
            dateFields = dateFields,
            submitName = submitName,
            submitValue = submitValue,
            categorySelectName = categorySelectName,
            categoryOptions = categoryOptions,
            paginationTargets = paginationTargets,
            paginationUrls = paginationUrls
        )
    }

    private fun parseTagAttrs(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        val attrRegex = Regex("([a-zA-Z0-9_:\\-]+)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'=<>`]+)))?")
        for (m in attrRegex.findAll(raw)) {
            val k = m.groupValues[1].lowercase(Locale.ROOT)
            val v = when {
                m.groups[2] != null -> decodeHtmlEntities(m.groupValues[2])
                m.groups[3] != null -> decodeHtmlEntities(m.groupValues[3])
                m.groups[4] != null -> decodeHtmlEntities(m.groupValues[4])
                else -> ""
            }
            map[k] = v
        }
        return map
    }

    private fun decodeHtmlEntities(s: String): String {
        return s.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
    }

    private fun resolveUrl(base: String, rel: String): String {
        return try {
            URL(URL(base), rel).toString()
        } catch (_: Exception) {
            base
        }
    }

    private fun encodeForm(fields: Map<String, String>): String {
        val sb = StringBuilder()
        var first = true
        for ((k, v) in fields) {
            if (!first) sb.append('&')
            first = false
            sb.append(URLEncoder.encode(k, "UTF-8"))
            sb.append('=')
            sb.append(URLEncoder.encode(v, "UTF-8"))
        }
        return sb.toString()
    }

    private fun executeHttp(
        urlStr: String,
        method: String,
        postBody: String?,
        cookieManager: CookieManager,
        referer: String?
    ): HttpResult {
        return try {
            doHttpAttempt(urlStr, method, postBody, cookieManager, referer, false)
        } catch (e: SSLException) {
            // Vietnam .gov.vn sites often have intermediate certificate chain issues on Android
            if (urlStr.contains(".gov.vn", ignoreCase = true)) {
                try {
                    doHttpAttempt(urlStr, method, postBody, cookieManager, referer, true)
                } catch (e2: Exception) {
                    HttpResult(0, urlStr, "", e2.message ?: e2.javaClass.simpleName)
                }
            } else {
                HttpResult(0, urlStr, "", e.message ?: "Lỗi SSL")
            }
        } catch (e: Exception) {
            HttpResult(0, urlStr, "", e.message ?: e.javaClass.simpleName)
        }
    }

    private fun doHttpAttempt(
        urlStr: String,
        method: String,
        postBody: String?,
        cookieManager: CookieManager,
        referer: String?,
        allowGovSslFallback: Boolean
    ): HttpResult {
        var currentUrl = urlStr
        var currentMethod = method
        var currentBody = postBody
        var redirects = 0

        while (redirects < 6) {
            val url = URL(currentUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                useCaches = false
                defaultUseCaches = false
                connectTimeout = 20000
                readTimeout = 25000
                requestMethod = currentMethod
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8")
                setRequestProperty("Accept-Encoding", "gzip")
                setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate")
                setRequestProperty("Pragma", "no-cache")
                if (!referer.isNullOrBlank()) {
                    setRequestProperty("Referer", referer)
                }
            }

            if (allowGovSslFallback && conn is HttpsURLConnection) {
                val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
                })
                val sc = SSLContext.getInstance("TLS")
                sc.init(null, trustAll, SecureRandom())
                conn.sslSocketFactory = sc.socketFactory
                conn.hostnameVerifier = HostnameVerifier { _, _ -> true }
            }

            // Attach session cookies
            val uri = URI(currentUrl)
            val cookies = cookieManager.cookieStore.get(uri)
            if (cookies.isNotEmpty()) {
                val cookieHeader = cookies.joinToString("; ") { "${it.name}=${it.value}" }
                conn.setRequestProperty("Cookie", cookieHeader)
            }

            if (currentMethod == "POST" && currentBody != null) {
                val bytes = currentBody.toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                conn.setRequestProperty("Content-Length", bytes.size.toString())
                conn.outputStream.use { os ->
                    os.write(bytes)
                    os.flush()
                }
            }

            val code = conn.responseCode

            // Save returned cookies
            val headerFields = conn.headerFields
            val setCookies = headerFields["Set-Cookie"] ?: headerFields["set-cookie"]
            if (setCookies != null) {
                for (sc in setCookies) {
                    try {
                        for (c in HttpCookie.parse(sc)) {
                            cookieManager.cookieStore.add(uri, c)
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) {
                    return HttpResult(code, currentUrl, "", "Redirect không có Location")
                }
                currentUrl = resolveUrl(currentUrl, loc)
                if (code == 301 || code == 302 || code == 303) {
                    currentMethod = "GET"
                    currentBody = null
                }
                redirects++
                continue
            }

            val rawStream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
            val bodyBytes = if (rawStream != null) {
                val isGzip = (conn.contentEncoding ?: "").contains("gzip", ignoreCase = true)
                val stream = if (isGzip) GZIPInputStream(rawStream) else rawStream
                stream.use { readAllBytes(it) }
            } else {
                ByteArray(0)
            }
            val contentType = conn.contentType ?: ""
            conn.disconnect()

            val charset = detectCharset(contentType, bodyBytes)
            val bodyStr = String(bodyBytes, charset)
            return HttpResult(code, currentUrl, bodyStr, if (code in 200..299) null else "HTTP $code")
        }

        return HttpResult(0, currentUrl, "", "Quá nhiều lần chuyển hướng")
    }

    private fun readAllBytes(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun detectCharset(contentType: String, bytes: ByteArray): Charset {
        val m = Regex("charset\\s*=\\s*([a-zA-Z0-9_\\-]+)", RegexOption.IGNORE_CASE).find(contentType)
        if (m != null) {
            try {
                return Charset.forName(m.groupValues[1])
            } catch (_: Exception) {
            }
        }
        val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
        val metaMatch = Regex("charset\\s*=\\s*[\"']?([a-zA-Z0-9_\\-]+)", RegexOption.IGNORE_CASE).find(head)
        if (metaMatch != null) {
            try {
                return Charset.forName(metaMatch.groupValues[1])
            } catch (_: Exception) {
            }
        }
        return Charsets.UTF_8
    }
}
