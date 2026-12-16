package com.thanhduy.lichtautphcm

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.webkit.SslErrorHandler
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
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
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private companion object {
        const val PREFS = "lich_tau_prefs"
        const val K_CACHE = "ship_cache_v3"
        const val K_REPO = "ota_repo_v1"
        const val K_LIGHT = "light_theme_v1"
        const val DEFAULT_REPO = "tranthanhduy27042002-glitch/LichTauTPHCM"
        const val AUTO_SYNC_INTERVAL_MS = 15L * 60L * 1000L
        const val DAY_CHECK_INTERVAL_MS = 60L * 1000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hiddenScraper: WebView? = null
    private var pendingApk: File? = null

    private var stateJson = JSONObject()
    private var currentTodayKey = ShipRepository.getVnDateKey(0)
    private var selectedDateKey = currentTodayKey
    private var activeType = "all"
    private var selectedSource = "all"
    private var searchQuery = ""
    private var isLight = false
    private var isSyncing = false
    private var lastSyncMillis = 0L

    private var otaUrl = ""
    private var otaLabel = ""
    private var otaNotes = ""

    private lateinit var rootFrame: FrameLayout
    private lateinit var scrollView: ScrollView
    private lateinit var otaBanner: LinearLayout
    private lateinit var otaBannerTv: TextView
    private lateinit var headerCard: LinearLayout
    private lateinit var titleTv: TextView
    private lateinit var statusTv: TextView
    private lateinit var themeBtn: Button
    private lateinit var settingsBtn: Button
    private lateinit var syncBtn: Button
    private lateinit var dividerView: View
    private lateinit var updatedTv: TextView
    private lateinit var sourceStatsTv: TextView
    private lateinit var dateTabRow: LinearLayout
    private lateinit var btnToday: Button
    private lateinit var btnTomorrow: Button
    private lateinit var btnOtherDate: Button
    private lateinit var announcementCard: LinearLayout
    private lateinit var announcementTv: TextView
    private lateinit var errorCard: LinearLayout
    private lateinit var errorTv: TextView
    private lateinit var searchInput: EditText
    private lateinit var sourceSpinner: Spinner
    private lateinit var shipListBox: LinearLayout
    private lateinit var footerTv: TextView

    private val statCards = LinkedHashMap<String, LinearLayout>()
    private val statNums = LinkedHashMap<String, TextView>()
    private lateinit var allTitleTv: TextView
    private val subLabels = mutableListOf<TextView>()

    private val colBg get() = Color.parseColor(if (isLight) "#F1F5F9" else "#0B1220")
    private val colCard get() = Color.parseColor(if (isLight) "#FFFFFF" else "#131C2E")
    private val colBorder get() = Color.parseColor(if (isLight) "#CBD5E1" else "#1F2D47")
    private val colText get() = Color.parseColor(if (isLight) "#0F172A" else "#F1F5F9")
    private val colMuted get() = Color.parseColor(if (isLight) "#64748B" else "#94A3B8")
    private val colAccent = Color.parseColor("#38BDF8")
    private val colBlueBtn = Color.parseColor("#0284C7")
    private val colIn = Color.parseColor("#22C55E")
    private val colOut = Color.parseColor("#F59E0B")
    private val colMove = Color.parseColor("#A855F7")

    private val dayAndAutoSyncRunnable = object : Runnable {
        override fun run() {
            checkNewDayOrAutoSync()
            mainHandler.postDelayed(this, DAY_CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ParserConfig.loadCached(this)
        isLight = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(K_LIGHT, false)
        currentTodayKey = ShipRepository.getVnDateKey(0)
        selectedDateKey = currentTodayKey

        buildUi()
        setContentView(rootFrame)
        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        applyTheme()
        loadCache()
        renderShips()
        triggerSync()
        mainHandler.postDelayed({ checkOtaSilently() }, 2500)
        mainHandler.postDelayed(dayAndAutoSyncRunnable, DAY_CHECK_INTERVAL_MS)
    }

    override fun onResume() {
        super.onResume()
        val f = pendingApk
        if (f != null && f.exists() && OtaUpdater.canInstallPackages(this)) {
            pendingApk = null
            OtaUpdater.installApk(this, f)
        }
        checkNewDayOrAutoSync()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        hiddenScraper?.destroy()
        hiddenScraper = null
        scope.cancel()
    }

    private fun checkNewDayOrAutoSync() {
        val realToday = ShipRepository.getVnDateKey(0)
        val nowMs = System.currentTimeMillis()
        if (realToday != currentTodayKey) {
            currentTodayKey = realToday
            selectedDateKey = realToday
            Toast.makeText(
                this,
                "Đã sang ngày mới ${ShipRepository.formatDateShort(realToday)}, đang tự động đồng bộ...",
                Toast.LENGTH_SHORT
            ).show()
            renderShips()
            triggerSync()
            return
        }
        val intervalMs = ParserConfig.current.autoSyncMinutes.toLong() * 60L * 1000L
        if (lastSyncMillis > 0L && (nowMs - lastSyncMillis) >= intervalMs && !isSyncing) {
            triggerSync()
        }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun bgBox(fill: Int, stroke: Int = Color.TRANSPARENT, strokeDp: Int = 1, radiusDp: Int = 14) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            if (stroke != Color.TRANSPARENT) setStroke(dp(strokeDp), stroke)
        }

    private fun mlp(bottom: Int = 0) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(bottom)
        }

    private fun buildUi() {
        rootFrame = FrameLayout(this)
        scrollView = ScrollView(this).apply { isFillViewport = true }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(28))
        }
        scrollView.addView(body, FrameLayout.LayoutParams(-1, -1))
        rootFrame.addView(scrollView, FrameLayout.LayoutParams(-1, -1))

        otaBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = bgBox(colBlueBtn, radiusDp = 14)
            visibility = View.GONE
        }
        otaBannerTv = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val otaBtn = Button(this).apply {
            text = "Cập nhật"
            isAllCaps = false
            textSize = 12f
            setTextColor(Color.parseColor("#0369A1"))
            background = bgBox(Color.WHITE, radiusDp = 10)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            minHeight = 0; minimumHeight = dp(32)
            setOnClickListener { showSettingsDialog() }
        }
        otaBanner.addView(otaBannerTv)
        otaBanner.addView(otaBtn)
        body.addView(otaBanner, mlp(10))

        headerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        titleTv = TextView(this).apply { text = "Lịch Tàu TP.HCM"; textSize = 18f; setTypeface(null, Typeface.BOLD) }
        statusTv = TextView(this).apply { text = "Đang khởi động..."; textSize = 12f }
        titleCol.addView(titleTv); titleCol.addView(statusTv)

        themeBtn = iconBtn("☀️") { toggleTheme() }
        settingsBtn = iconBtn("⚙️") { showSettingsDialog() }
        syncBtn = Button(this).apply {
            text = "↻ Đồng bộ"
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.WHITE)
            background = bgBox(colBlueBtn, radiusDp = 12)
            setPadding(dp(12), 0, dp(12), 0)
            minWidth = 0; minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(-2, dp(38)).apply { leftMargin = dp(6) }
            setOnClickListener { triggerSync() }
        }
        topRow.addView(titleCol); topRow.addView(themeBtn); topRow.addView(settingsBtn); topRow.addView(syncBtn)
        headerCard.addView(topRow)

        dividerView = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(10); bottomMargin = dp(8) }
        }
        headerCard.addView(dividerView)

        val metaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        updatedTv = TextView(this).apply { text = "Cập nhật: --"; textSize = 12f; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        sourceStatsTv = TextView(this).apply { text = "CV: 0 • HT: 0"; textSize = 12f; gravity = Gravity.END }
        metaRow.addView(updatedTv); metaRow.addView(sourceStatsTv)
        headerCard.addView(metaRow)
        body.addView(headerCard, mlp(10))

        dateTabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnToday = makeDateTabBtn {
            selectedDateKey = currentTodayKey
            renderShips()
        }
        btnTomorrow = makeDateTabBtn {
            selectedDateKey = ShipRepository.getVnDateKey(1)
            renderShips()
        }
        btnOtherDate = makeDateTabBtn { onOtherDateClicked() }.apply {
            visibility = View.GONE
        }
        dateTabRow.addView(btnToday, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(6) })
        dateTabRow.addView(btnTomorrow, LinearLayout.LayoutParams(0, dp(42), 1f))
        dateTabRow.addView(btnOtherDate, LinearLayout.LayoutParams(-2, dp(42)).apply { leftMargin = dp(6) })
        body.addView(dateTabRow, mlp(10))

        announcementCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = bgBox(Color.parseColor("#0F2942"), colAccent, 1, 12)
            visibility = View.GONE
        }
        announcementTv = TextView(this).apply {
            setTextColor(Color.parseColor("#E0F2FE"))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        announcementCard.addView(announcementTv)
        body.addView(announcementCard, mlp(10))

        errorCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = bgBox(Color.parseColor("#2B1F0A"), Color.parseColor("#B45309"), 1, 14)
            visibility = View.GONE
        }
        errorTv = TextView(this).apply { setTextColor(Color.parseColor("#FCD34D")); textSize = 12f }
        val linkRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        linkRow.addView(linkBtn("Mở Hoa tiêu") { openUrl(ShipRepository.URL_PILOTCO) })
        linkRow.addView(linkBtn("Mở Cảng vụ") { openUrl(ShipRepository.URL_CANGVU) }.apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(8)
        })
        errorCard.addView(errorTv); errorCard.addView(linkRow)
        body.addView(errorCard, mlp(10))

        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r1.addView(buildStatCard("all", "Tất cả", "Tổng lượt trong ngày", Color.parseColor("#94A3B8")), gridLp(0, 5))
        r1.addView(buildStatCard("in", "Tàu Vào", "Đến cảng / Vào cầu", colIn), gridLp(5, 0))
        body.addView(r1, mlp(10))

        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r2.addView(buildStatCard("out", "Tàu Ra", "Rời cảng / Xuất bến", colOut), gridLp(0, 5))
        r2.addView(buildStatCard("move", "Di Chuyển", "Dời cầu / Chuyển vị trí", colMove), gridLp(5, 0))
        body.addView(r2, mlp(12))

        val fRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        searchInput = EditText(this).apply {
            hint = "Tìm tên tàu, bến, đại lý..."
            textSize = 13f
            isSingleLine = true
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1.25f).apply { rightMargin = dp(8) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {
                    searchQuery = s?.toString()?.trim()?.lowercase(Locale("vi", "VN")) ?: ""
                    renderShips()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        val sources = listOf("Tất cả nguồn", "Cảng vụ TP.HCM", "Hoa tiêu Miền Nam")
        sourceSpinner = Spinner(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, sources)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    (v as? TextView)?.apply { setTextColor(colText); textSize = 13f }
                    selectedSource = if (pos == 0) "all" else sources[pos]
                    renderShips()
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        fRow.addView(searchInput); fRow.addView(sourceSpinner)
        body.addView(fRow, mlp(12))

        shipListBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(shipListBox, mlp(16))

        footerTv = TextView(this).apply {
            text = buildFooterText()
            textSize = 11f
            gravity = Gravity.CENTER
        }
        body.addView(footerTv)
    }

    private fun makeDateTabBtn(onClick: () -> Unit) = Button(this).apply {
        isAllCaps = false
        textSize = 11f
        maxLines = 2
        gravity = Gravity.CENTER
        setTypeface(null, Typeface.BOLD)
        setPadding(dp(6), dp(2), dp(6), dp(2))
        minWidth = 0; minimumWidth = 0
        setOnClickListener { onClick() }
    }

    private fun iconBtn(txt: String, onClick: () -> Unit) = Button(this).apply {
        text = txt; textSize = 15f; setPadding(0, 0, 0, 0); minWidth = 0; minimumWidth = 0
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { leftMargin = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun linkBtn(txt: String, onClick: () -> Unit) = Button(this).apply {
        text = txt; isAllCaps = false; textSize = 12f; setTextColor(colAccent)
        background = bgBox(Color.parseColor("#1E3A5F"), radiusDp = 10)
        setPadding(dp(10), dp(4), dp(10), dp(4)); minHeight = 0; minimumHeight = dp(30)
        layoutParams = LinearLayout.LayoutParams(-2, -2)
        setOnClickListener { onClick() }
    }

    private fun gridLp(left: Int, right: Int) =
        LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(left); rightMargin = dp(right) }

    private fun buildStatCard(key: String, label: String, sub: String, color: Int): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { activeType = key; updateStatBorders(); renderShips() }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val tTv = TextView(this).apply {
            text = label; textSize = 13f; setTypeface(null, Typeface.BOLD)
            setTextColor(if (key == "all") colText else color)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        if (key == "all") allTitleTv = tTv
        val dot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9))
        }
        top.addView(tTv); top.addView(dot)
        val numTv = TextView(this).apply {
            text = "0"; textSize = 26f; setTypeface(null, Typeface.BOLD)
            setTextColor(if (key == "all") colText else color)
            setPadding(0, dp(3), 0, dp(2))
        }
        val subTv = TextView(this).apply { text = sub; textSize = 11f }
        subLabels.add(subTv)
        card.addView(top); card.addView(numTv); card.addView(subTv)
        statCards[key] = card
        statNums[key] = numTv
        return card
    }

    private fun toggleTheme() {
        isLight = !isLight
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(K_LIGHT, isLight).apply()
        applyTheme()
        renderShips()
    }

    private fun applyTheme() {
        rootFrame.setBackgroundColor(colBg)
        scrollView.setBackgroundColor(colBg)
        headerCard.background = bgBox(colCard, colBorder, 1, 18)
        titleTv.setTextColor(colText)
        statusTv.setTextColor(colMuted)
        dividerView.setBackgroundColor(colBorder)
        updatedTv.setTextColor(colMuted)
        sourceStatsTv.setTextColor(colMuted)
        footerTv.setTextColor(colMuted)
        val iconFill = Color.parseColor(if (isLight) "#E2E8F0" else "#24324A")
        themeBtn.background = bgBox(iconFill, radiusDp = 12)
        themeBtn.text = if (isLight) "🌙" else "☀️"
        settingsBtn.background = bgBox(iconFill, radiusDp = 12)
        searchInput.background = bgBox(colCard, colBorder, 1, 12)
        searchInput.setTextColor(colText)
        searchInput.setHintTextColor(colMuted)
        sourceSpinner.background = bgBox(colCard, colBorder, 1, 12)
        (sourceSpinner.selectedView as? TextView)?.setTextColor(colText)
        allTitleTv.setTextColor(colText)
        statNums["all"]?.setTextColor(colText)
        subLabels.forEach { it.setTextColor(colMuted) }
        updateStatBorders()
    }

    private fun updateStatBorders() {
        for ((k, card) in statCards) {
            val on = k == activeType
            card.background = bgBox(colCard, if (on) colAccent else colBorder, if (on) 2 else 1, 16)
        }
    }

    private fun loadCache() {
        val raw = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_CACHE, null)
        if (!raw.isNullOrBlank()) runCatching { stateJson = JSONObject(raw) }
    }

    private fun buildFooterText(): String {
        val sortTxt = if (ParserConfig.current.sortMode == "time") "Theo giờ" else "A-Z"
        return "Lịch Tàu TP.HCM v${BuildConfig.VERSION_NAME} • Luật ${ParserConfig.current.rulesVersion} ($sortTxt) • by ThanhDuy2k2"
    }

    private fun refreshAnnouncementBanner() {
        val note = ParserConfig.current.announcement
        if (note.isNotBlank()) {
            announcementTv.text = "📢 $note"
            announcementCard.visibility = View.VISIBLE
        } else {
            announcementCard.visibility = View.GONE
        }
        footerTv.text = buildFooterText()
    }

    private fun triggerSync() {
        if (isSyncing) return
        currentTodayKey = ShipRepository.getVnDateKey(0)
        isSyncing = true
        syncBtn.isEnabled = false
        syncBtn.text = "Đang tải..."
        statusTv.text = "Đang kiểm tra cập nhật & đồng bộ tàu..."
        val repo = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_REPO, DEFAULT_REPO) ?: DEFAULT_REPO

        scope.launch(Dispatchers.IO) {
            // 1. Hot-update scraping rules from GitHub immediately (no APK reinstall required)
            val ruleRes = ParserConfig.refreshFromRemote(this@MainActivity, repo)
            if (ruleRes.updated) {
                runOnUiThread {
                    refreshAnnouncementBanner()
                    Toast.makeText(
                        this@MainActivity,
                        "Đã tự động cập nhật bộ lọc mới (${ruleRes.version})",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } else {
                runOnUiThread { refreshAnnouncementBanner() }
            }

            // 2. Scrape live ship schedules using the freshly updated rules
            val res = try {
                ShipRepository.fetchAll()
            } catch (e: Exception) {
                JSONObject().apply {
                    put("updatedAt", ShipRepository.nowVnTime())
                    put("syncedDateKey", currentTodayKey)
                    put("cangvuCount", 0); put("pilotcoCount", 0)
                    put("ships", JSONArray())
                    put("errors", JSONArray().put(e.message ?: "Lỗi kết nối mạng"))
                }
            }
            runOnUiThread {
                lastSyncMillis = System.currentTimeMillis()
                applySyncResult(res)
                isSyncing = false
                syncBtn.isEnabled = true
                syncBtn.text = "↻ Đồng bộ"
                if (res.optInt("cangvuCount", 0) == 0) scrapeCangVuBg(res)
            }
        }
    }

    private fun applySyncResult(data: JSONObject) {
        val errs = data.optJSONArray("errors")
        if (errs != null && errs.length() > 0) {
            val list = (0 until errs.length()).map { errs.optString(it) }
            errorTv.text = "Lưu ý: " + list.joinToString(" | ")
            errorCard.visibility = View.VISIBLE
        } else {
            errorCard.visibility = View.GONE
        }
        val ships = data.optJSONArray("ships")
        if (ships != null && ships.length() > 0) {
            stateJson = data
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(K_CACHE, data.toString()).apply()
            statusTv.text = "Đồng bộ trực tiếp thành công (A-Z)"
        } else {
            stateJson.put("updatedAt", data.optString("updatedAt", ShipRepository.nowVnTime()))
            statusTv.text = "Chưa lấy được dữ liệu mới"
        }
        renderShips()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun scrapeCangVuBg(base: JSONObject) {
        hiddenScraper?.destroy()
        val wv = WebView(this).apply {
            visibility = View.GONE
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36"
        }
        hiddenScraper = wv
        var done = false
        wv.webViewClient = object : WebViewClient() {
            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(v: WebView?, h: SslErrorHandler?, e: SslError?) {
                val host = Uri.parse(e?.url ?: "").host ?: ""
                if (host.endsWith("cangvuhanghaitphcm.gov.vn") || host.endsWith("pilotcosouth.vn")) h?.proceed() else h?.cancel()
            }
            override fun onPageFinished(v: WebView?, url: String?) {
                if (done) return
                done = true
                mainHandler.postDelayed({
                    wv.evaluateJavascript("(function(){return document.documentElement?document.documentElement.outerHTML:'';})()") { raw ->
                        scope.launch(Dispatchers.IO) {
                            val html = runCatching { JSONArray("[$raw]").optString(0, "") }.getOrDefault("")
                            val extra = if (html.isNotBlank()) {
                                ShipRepository.parseHtmlTables(html, "Cảng vụ TP.HCM", defaultDateKey = currentTodayKey)
                            } else emptyList()
                            if (extra.isNotEmpty()) {
                                val merged = mutableListOf<JSONObject>()
                                val existingArr = base.optJSONArray("ships")
                                if (existingArr != null) {
                                    for (i in 0 until existingArr.length()) {
                                        existingArr.optJSONObject(i)?.let { merged.add(it) }
                                    }
                                }
                                merged.addAll(extra)
                                val sorted = ShipRepository.sortShipsAZ(merged)
                                val arr = JSONArray()
                                for (shipObj in sorted) arr.put(shipObj)
                                base.put("cangvuCount", extra.size)
                                base.put("updatedAt", ShipRepository.nowVnTime())
                                base.put("ships", arr)
                                runOnUiThread { applySyncResult(base) }
                            }
                        }
                        runOnUiThread { hiddenScraper?.destroy(); hiddenScraper = null }
                    }
                }, 4500)
            }
        }
        wv.loadUrl(ShipRepository.URL_CANGVU_PLAN)
    }

    private fun getAllShipsList(): List<JSONObject> {
        val list = mutableListOf<JSONObject>()
        val arr = stateJson.optJSONArray("ships") ?: return list
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { list.add(it) }
        }
        return list
    }

    private fun getOtherDatesMap(bySrc: List<JSONObject>): HashMap<String, Int> {
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)
        val counts = HashMap<String, Int>()
        for (item in bySrc) {
            val d = item.optString("dateKey", todayKey)
            if (d.isNotBlank() && d != todayKey && d != tomorrowKey) {
                counts[d] = (counts[d] ?: 0) + 1
            }
        }
        return counts
    }

    private fun onOtherDateClicked() {
        val bySrc = getAllShipsList().filter { selectedSource == "all" || it.optString("source") == selectedSource }
        val counts = getOtherDatesMap(bySrc)
        if (counts.isEmpty()) {
            Toast.makeText(this, "Không có dữ liệu ngày khác", Toast.LENGTH_SHORT).show()
            return
        }
        if (counts.size == 1) {
            selectedDateKey = counts.keys.first()
            renderShips()
            return
        }
        val keys = counts.keys.sortedDescending()
        val yesterdayKey = ShipRepository.getVnDateKey(-1)
        val labels = keys.map { k ->
            val tag = if (k == yesterdayKey) "Hôm qua • " else ""
            "$tag${ShipRepository.formatDateFull(k)} (${counts[k] ?: 0} lượt)"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Chọn ngày riêng biệt")
            .setItems(labels) { _, which ->
                selectedDateKey = keys[which]
                renderShips()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun updateDateTabs(bySrc: List<JSONObject>) {
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)
        val yesterdayKey = ShipRepository.getVnDateKey(-1)

        val todayCount = bySrc.count { it.optString("dateKey", todayKey) == todayKey }
        val tomorrowCount = bySrc.count { it.optString("dateKey") == tomorrowKey }
        val otherMap = getOtherDatesMap(bySrc)
        val otherCount = otherMap.values.sum()

        btnToday.text = "Hôm nay ${ShipRepository.formatDateShort(todayKey)} ($todayCount)"
        btnTomorrow.text = "Ngày mai ${ShipRepository.formatDateShort(tomorrowKey)} ($tomorrowCount)"

        val isTodaySelected = selectedDateKey == todayKey
        val isTomorrowSelected = selectedDateKey == tomorrowKey
        val isOtherSelected = !isTodaySelected && !isTomorrowSelected

        btnToday.background = bgBox(if (isTodaySelected) colBlueBtn else colCard, if (isTodaySelected) colAccent else colBorder, if (isTodaySelected) 2 else 1, 12)
        btnToday.setTextColor(if (isTodaySelected) Color.WHITE else colText)

        btnTomorrow.background = bgBox(if (isTomorrowSelected) colBlueBtn else colCard, if (isTomorrowSelected) colAccent else colBorder, if (isTomorrowSelected) 2 else 1, 12)
        btnTomorrow.setTextColor(if (isTomorrowSelected) Color.WHITE else colText)

        if (otherCount > 0 || isOtherSelected) {
            btnOtherDate.visibility = View.VISIBLE
            btnOtherDate.text = when {
                otherMap.size == 1 && otherMap.containsKey(yesterdayKey) ->
                    "Hôm qua ${ShipRepository.formatDateShort(yesterdayKey)} ($otherCount)"
                isOtherSelected ->
                    "${ShipRepository.formatDateShort(selectedDateKey)} ▾"
                else ->
                    "Khác ($otherCount) ▾"
            }
            btnOtherDate.background = bgBox(if (isOtherSelected) colBlueBtn else colCard, if (isOtherSelected) colAccent else colBorder, if (isOtherSelected) 2 else 1, 12)
            btnOtherDate.setTextColor(if (isOtherSelected) Color.WHITE else colText)
        } else {
            btnOtherDate.visibility = View.GONE
        }
    }

    private fun renderShips() {
        val all = getAllShipsList()
        val bySrcAllDates = if (selectedSource == "all") all else all.filter { it.optString("source") == selectedSource }
        updateDateTabs(bySrcAllDates)

        val byDateAllSources = all.filter { it.optString("dateKey", currentTodayKey) == selectedDateKey }
        val dayCangVu = byDateAllSources.count { it.optString("source") == "Cảng vụ TP.HCM" }
        val dayPilotco = byDateAllSources.count { it.optString("source") == "Hoa tiêu Miền Nam" }

        val byDateAndSrc = if (selectedSource == "all") byDateAllSources else byDateAllSources.filter { it.optString("source") == selectedSource }

        statNums["all"]?.text = byDateAndSrc.size.toString()
        statNums["in"]?.text = byDateAndSrc.count { it.optString("type") == "in" }.toString()
        statNums["out"]?.text = byDateAndSrc.count { it.optString("type") == "out" }.toString()
        statNums["move"]?.text = byDateAndSrc.count { it.optString("type") == "move" }.toString()

        updatedTv.text = "Cập nhật: " + stateJson.optString("updatedAt", "--").ifBlank { "--" }
        sourceStatsTv.text = "Ngày ${ShipRepository.formatDateShort(selectedDateKey)} • CV: $dayCangVu • HT: $dayPilotco"

        val matched = byDateAndSrc.filter { s ->
            if (activeType != "all" && s.optString("type") != activeType) return@filter false
            if (searchQuery.isBlank()) return@filter true
            (s.optString("name") + " " + s.optString("route") + " " + s.optString("spec") + " " +
                (s.optJSONObject("details")?.toString() ?: "")).lowercase(Locale("vi", "VN")).contains(searchQuery)
        }
        val filtered = ShipRepository.sortShipsAZ(matched)

        shipListBox.removeAllViews()
        if (filtered.isEmpty()) {
            val dayName = when (selectedDateKey) {
                currentTodayKey -> "Hôm nay (${ShipRepository.formatDateShort(selectedDateKey)})"
                ShipRepository.getVnDateKey(1) -> "Ngày mai (${ShipRepository.formatDateShort(selectedDateKey)})"
                ShipRepository.getVnDateKey(-1) -> "Hôm qua (${ShipRepository.formatDateShort(selectedDateKey)})"
                else -> "Ngày ${ShipRepository.formatDateFull(selectedDateKey)}"
            }
            shipListBox.addView(TextView(this).apply {
                text = if (isSyncing) "Đang đồng bộ lịch tàu $dayName..."
                else "Chưa có lượt tàu nào cho $dayName.\n(Cảng vụ & Hoa tiêu có thể chưa đăng lịch ngày này, nhấn ↻ Đồng bộ để kiểm tra lại.)"
                textSize = 13f; setTextColor(colMuted); gravity = Gravity.CENTER
                setPadding(dp(16), dp(28), dp(16), dp(28))
            })
            return
        }
        for (ship in filtered) shipListBox.addView(buildShipCard(ship), mlp(10))
    }

    private fun buildShipCard(ship: JSONObject): View {
        val type = ship.optString("type", "in")
        val stripeCol = when (type) { "out" -> colOut; "move" -> colMove; else -> colIn }
        val badgeTxt = when (type) { "out" -> "Tàu Ra"; "move" -> "Di Chuyển"; else -> "Tàu Vào" }

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = bgBox(colCard, colBorder, 1, 14)
            setOnClickListener { showDetailDialog(ship) }
        }
        val stripe = View(this).apply {
            background = bgBox(stripeCol, radiusDp = 4)
            layoutParams = LinearLayout.LayoutParams(dp(4), -1).apply { topMargin = dp(8); bottomMargin = dp(8); leftMargin = dp(6) }
        }
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val nameTv = TextView(this).apply {
            text = ship.optString("name", "Không rõ"); textSize = 15f; setTypeface(null, Typeface.BOLD)
            setTextColor(colText); layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val badge = TextView(this).apply {
            text = badgeTxt; textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(stripeCol)
            background = bgBox(Color.argb(40, Color.red(stripeCol), Color.green(stripeCol), Color.blue(stripeCol)), radiusDp = 20)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        top.addView(nameTv); top.addView(badge); inner.addView(top)

        val dateStr = ship.optString("dateDisplay", ShipRepository.formatDateFull(selectedDateKey))
        val timeStr = ship.optString("time").trim()
        val timeLine = if (timeStr.isNotBlank()) "🕒 $timeStr • 📅 $dateStr" else "📅 $dateStr"

        val meta = listOfNotNull(
            timeLine,
            ship.optString("route").takeIf { it.isNotBlank() }?.let { "⚓ $it" },
            ship.optString("spec").takeIf { it.isNotBlank() }?.let { "📏 $it" },
            ship.optString("source").takeIf { it.isNotBlank() }?.let { "📡 $it" }
        ).joinToString("\n")

        inner.addView(TextView(this).apply {
            text = meta; textSize = 12f; setTextColor(colMuted)
            setPadding(0, dp(6), 0, 0); setLineSpacing(dp(3).toFloat(), 1f)
        })
        outer.addView(stripe); outer.addView(inner)
        return outer
    }

    private fun showDetailDialog(ship: JSONObject) {
        val name = ship.optString("name", "Chi tiết tàu")
        val dateStr = ship.optString("dateDisplay", ShipRepository.formatDateFull(selectedDateKey))
        val details = ship.optJSONObject("details") ?: JSONObject()
        val lines = mutableListOf("• Ngày lịch: $dateStr")
        val copy = mutableListOf("🚢 $name (${ship.optString("source")} - $dateStr)")
        val keys = details.keys()
        while (keys.hasNext()) {
            val k = keys.next(); val v = details.optString(k)
            if (v.isNotBlank()) { lines.add("• $k: $v"); copy.add("- $k: $v") }
        }
        AlertDialog.Builder(this)
            .setTitle(name)
            .setMessage(lines.joinToString("\n"))
            .setPositiveButton("📋 Sao chép gửi Zalo") { _, _ ->
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("LichTau", copy.joinToString("\n")))
                Toast.makeText(this, "Đã sao chép thông tin tàu", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun checkOtaSilently() {
        val repo = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_REPO, DEFAULT_REPO) ?: DEFAULT_REPO
        scope.launch(Dispatchers.IO) {
            runCatching {
                val res = OtaUpdater.checkForUpdate(repo)
                if (res.optBoolean("hasUpdate", false)) {
                    otaUrl = res.optString("apkUrl", "")
                    otaLabel = "v${res.optString("remoteVersionName")} (${res.optInt("remoteVersionCode")})"
                    otaNotes = res.optString("releaseNotes", "")
                    runOnUiThread { otaBannerTv.text = "Có bản mới $otaLabel"; otaBanner.visibility = View.VISIBLE }
                }
            }
        }
    }

    private fun showSettingsDialog() {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(12), dp(18), dp(8)) }
        box.addView(TextView(this).apply {
            text = "App: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • Luật đọc: ${ParserConfig.current.rulesVersion}\nTự động kiểm tra & cập nhật luật đọc trực tuyến mỗi lần mở/đồng bộ (không cần cài lại APK).\nNgười phát triển: by ThanhDuy2k2"
            textSize = 13f; setPadding(0, 0, 0, dp(10))
        })
        box.addView(TextView(this).apply { text = "Kho GitHub OTA (owner/repo):"; textSize = 12f })
        val repoInput = EditText(this).apply {
            setText(prefs.getString(K_REPO, DEFAULT_REPO) ?: DEFAULT_REPO)
            isSingleLine = true; textSize = 13f
        }
        val otaTv = TextView(this).apply {
            text = if (otaUrl.isNotBlank()) "Đã có bản mới: $otaLabel\n$otaNotes"
            else "Nhấn Kiểm tra để xem bản cập nhật trên GitHub Releases."
            textSize = 12f; setPadding(0, dp(10), 0, dp(8))
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = 0; visibility = View.GONE
        }
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        val checkBtn = Button(this).apply { text = "🔍 Kiểm tra"; isAllCaps = false; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        val dlBtn = Button(this).apply {
            text = "⬇️ Tải & Cài đặt"; isAllCaps = false
            visibility = if (otaUrl.isNotBlank()) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) }
        }
        btnRow.addView(checkBtn); btnRow.addView(dlBtn)

        val links = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        links.addView(linkBtn("🌐 Mở Hoa tiêu") { openUrl(ShipRepository.URL_PILOTCO) })
        links.addView(linkBtn("🌐 Mở Cảng vụ") { openUrl(ShipRepository.URL_CANGVU) }.apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(8)
        })

        box.addView(repoInput); box.addView(otaTv); box.addView(bar); box.addView(btnRow); box.addView(links)

        checkBtn.setOnClickListener {
            val repo = repoInput.text.toString().trim().ifBlank { DEFAULT_REPO }
            prefs.edit().putString(K_REPO, repo).apply()
            otaTv.text = "Đang kiểm tra từ GitHub..."; dlBtn.visibility = View.GONE; bar.visibility = View.GONE; checkBtn.isEnabled = false
            scope.launch(Dispatchers.IO) {
                val hotRes = ParserConfig.refreshFromRemote(this@MainActivity, repo)
                runOnUiThread { refreshAnnouncementBanner() }
                try {
                    val res = OtaUpdater.checkForUpdate(repo)
                    runOnUiThread {
                        checkBtn.isEnabled = true
                        val hotLine = if (hotRes.ok) "⚡ ${hotRes.message}" else "⚡ Luật đọc hiện tại: v${hotRes.version}"
                        if (res.optBoolean("hasUpdate", false)) {
                            otaUrl = res.optString("apkUrl", "")
                            otaLabel = "v${res.optString("remoteVersionName")} (${res.optInt("remoteVersionCode")})"
                            otaNotes = res.optString("releaseNotes", "")
                            otaBannerTv.text = "Có bản mới $otaLabel"; otaBanner.visibility = View.VISIBLE
                            otaTv.text = "$hotLine\n✅ Có bản APK mới: $otaLabel\n$otaNotes"; dlBtn.visibility = View.VISIBLE
                        } else {
                            otaTv.text = "$hotLine\n✔️ Ứng dụng đang ở bản mới nhất v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})."
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        checkBtn.isEnabled = true
                        val hotLine = if (hotRes.ok) "⚡ ${hotRes.message}\n" else ""
                        otaTv.text = "${hotLine}⚠️ ${e.message ?: "Lỗi kiểm tra cập nhật"}"
                    }
                }
            }
        }

        dlBtn.setOnClickListener {
            if (otaUrl.isBlank()) return@setOnClickListener
            dlBtn.isEnabled = false; checkBtn.isEnabled = false
            bar.visibility = View.VISIBLE; bar.progress = 5
            otaTv.text = "Đang tải file APK..."
            scope.launch(Dispatchers.IO) {
                try {
                    val file = OtaUpdater.downloadAndValidateApk(this@MainActivity, otaUrl) { pct, dlMb, totMb ->
                        runOnUiThread { bar.progress = pct; otaTv.text = "Đang tải: $pct% ($dlMb / $totMb MB)" }
                    }
                    runOnUiThread {
                        dlBtn.isEnabled = true; checkBtn.isEnabled = true
                        if (!OtaUpdater.canInstallPackages(this@MainActivity)) {
                            pendingApk = file
                            otaTv.text = "🔐 Bật 'Cho phép từ nguồn này' rồi quay lại app để cài đặt."
                            OtaUpdater.openInstallPermissionSettings(this@MainActivity)
                        } else {
                            bar.progress = 100
                            val silent = OtaUpdater.installApk(this@MainActivity, file)
                            otaTv.text = if (silent) {
                                "✅ Đang tự động cài đặt bản mới (không cần thao tác)..."
                            } else {
                                "✅ Đã tải xong. Đang mở trình cài đặt..."
                            }
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread { dlBtn.isEnabled = true; checkBtn.isEnabled = true; otaTv.text = "❌ ${e.message ?: "Lỗi tải APK"}" }
                }
            }
        }

        AlertDialog.Builder(this).setTitle("⚙️ Cài đặt & Cập nhật OTA").setView(box).setNegativeButton("Đóng", null).show()
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }
}
