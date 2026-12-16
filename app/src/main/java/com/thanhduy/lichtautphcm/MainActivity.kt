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
import android.view.ViewGroup
import android.webkit.SslErrorHandler
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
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
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private companion object {
        const val PREFS = "lich_tau_prefs"
        const val K_CACHE = "ship_cache_v4"
        const val K_REPO = "ota_repo_v1"
        const val K_LIGHT = "light_theme_v1"
        const val DEFAULT_REPO = "tranthanhduy27042002-glitch/LichTauTPHCM"
        const val DAY_CHECK_INTERVAL_MS = 60L * 1000L
        const val SRC_ALL = "all"
        const val SRC_CANGVU = "cangvu"
        const val SRC_PILOTCO = "pilotco"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hiddenScraper: WebView? = null
    private var pendingApk: File? = null

    private var stateJson = JSONObject()
    private var cachedShips = listOf<JSONObject>()
    private var currentTodayKey = ShipRepository.getVnDateKey(0)
    private var selectedDateKey = currentTodayKey
    private var activeType = "all"
    private var selectedSource = SRC_ALL
    private var searchQuery = ""
    private var isLight = false
    private var isSyncing = false
    private var lastSyncMillis = 0L

    private var otaUrl = ""
    private var otaLabel = ""
    private var otaNotes = ""

    private lateinit var rootLayout: LinearLayout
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
    private lateinit var btnToday: Button
    private lateinit var btnTomorrow: Button
    private lateinit var announcementCard: LinearLayout
    private lateinit var announcementTv: TextView
    private lateinit var errorCard: LinearLayout
    private lateinit var errorTv: TextView
    private lateinit var searchInput: EditText
    private lateinit var sourceSpinner: Spinner
    private lateinit var shipListView: ListView
    private lateinit var emptyTv: TextView
    private lateinit var footerTv: TextView

    private lateinit var shipAdapter: ShipAdapter

    private val statCards = LinkedHashMap<String, LinearLayout>()
    private val statNums = LinkedHashMap<String, TextView>()
    private lateinit var allTitleTv: TextView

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

    private val searchDebounce = Runnable { renderShips() }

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
        setContentView(rootLayout)
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left + dp(12), bars.top + dp(8), bars.right + dp(12), bars.bottom + dp(6))
            insets
        }
        applyTheme()
        loadCache()
        renderShips()
        triggerSync()
        mainHandler.postDelayed({ checkOtaSilently() }, 2000)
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
                "Đã sang ngày mới ${ShipRepository.formatDateShort(realToday)}, đang đồng bộ...",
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

    private fun bgBox(fill: Int, stroke: Int = Color.TRANSPARENT, strokeDp: Int = 1, radiusDp: Int = 12) =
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
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(6))
        }

        // 1. OTA Banner
        otaBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(10), dp(8))
            background = bgBox(colBlueBtn, radiusDp = 12)
            visibility = View.GONE
        }
        otaBannerTv = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val otaBtn = Button(this).apply {
            text = "Cập nhật"
            isAllCaps = false
            textSize = 11f
            setTextColor(Color.parseColor("#0369A1"))
            background = bgBox(Color.WHITE, radiusDp = 8)
            setPadding(dp(10), dp(3), dp(10), dp(3))
            minHeight = 0; minimumHeight = dp(28)
            setOnClickListener { showSettingsDialog() }
        }
        otaBanner.addView(otaBannerTv)
        otaBanner.addView(otaBtn)
        rootLayout.addView(otaBanner, mlp(8))

        // 2. Compact Header Card
        headerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        titleTv = TextView(this).apply { text = "Lịch Tàu TP.HCM"; textSize = 17f; setTypeface(null, Typeface.BOLD) }
        statusTv = TextView(this).apply { text = "Đang khởi động..."; textSize = 11f }
        titleCol.addView(titleTv); titleCol.addView(statusTv)

        themeBtn = iconBtn("☀️") { toggleTheme() }
        settingsBtn = iconBtn("⚙️") { showSettingsDialog() }
        syncBtn = Button(this).apply {
            text = "↻ Đồng bộ"
            isAllCaps = false
            textSize = 12f
            setTextColor(Color.WHITE)
            background = bgBox(colBlueBtn, radiusDp = 10)
            setPadding(dp(11), 0, dp(11), 0)
            minWidth = 0; minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(-2, dp(36)).apply { leftMargin = dp(6) }
            setOnClickListener { triggerSync() }
        }
        topRow.addView(titleCol); topRow.addView(themeBtn); topRow.addView(settingsBtn); topRow.addView(syncBtn)
        headerCard.addView(topRow)

        dividerView = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(8); bottomMargin = dp(6) }
        }
        headerCard.addView(dividerView)

        val metaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        updatedTv = TextView(this).apply { text = "Cập nhật: --"; textSize = 11f; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        sourceStatsTv = TextView(this).apply { text = "CV: 0 • HT: 0"; textSize = 11f; gravity = Gravity.END }
        metaRow.addView(updatedTv); metaRow.addView(sourceStatsTv)
        headerCard.addView(metaRow)
        rootLayout.addView(headerCard, mlp(8))

        // 3. Date Tabs: Strictly Hôm nay & Ngày mai (NO "Khác")
        val dateRow = LinearLayout(this).apply {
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
        dateRow.addView(btnToday, LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(4) })
        dateRow.addView(btnTomorrow, LinearLayout.LayoutParams(0, dp(38), 1f).apply { leftMargin = dp(4) })
        rootLayout.addView(dateRow, mlp(8))

        // 4. Announcement & Error banners (hidden unless needed)
        announcementCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = bgBox(Color.parseColor("#0F2942"), colAccent, 1, 10)
            visibility = View.GONE
        }
        announcementTv = TextView(this).apply {
            setTextColor(Color.parseColor("#E0F2FE"))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        announcementCard.addView(announcementTv)
        rootLayout.addView(announcementCard, mlp(8))

        errorCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = bgBox(Color.parseColor("#2B1F0A"), Color.parseColor("#B45309"), 1, 10)
            visibility = View.GONE
        }
        errorTv = TextView(this).apply { setTextColor(Color.parseColor("#FCD34D")); textSize = 11f }
        errorCard.addView(errorTv)
        rootLayout.addView(errorCard, mlp(8))

        // 5. Sleek 4-column Stat Strip (Tất cả | Vào | Ra | Dời) — compact & zero bloat
        val statsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        statsRow.addView(buildStatChip("all", "Tất cả", Color.parseColor("#94A3B8")), chipLp(0, 3))
        statsRow.addView(buildStatChip("in", "Vào", colIn), chipLp(3, 3))
        statsRow.addView(buildStatChip("out", "Ra", colOut), chipLp(3, 3))
        statsRow.addView(buildStatChip("move", "Di chuyển", colMove), chipLp(3, 0))
        rootLayout.addView(statsRow, mlp(8))

        // 6. Search + Source Filter
        val fRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        searchInput = EditText(this).apply {
            hint = "Tìm tên tàu, cầu bến..."
            textSize = 13f
            isSingleLine = true
            setPadding(dp(11), dp(6), dp(11), dp(6))
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1.2f).apply { rightMargin = dp(6) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {
                    searchQuery = s?.toString()?.trim()?.lowercase(Locale("vi", "VN")) ?: ""
                    mainHandler.removeCallbacks(searchDebounce)
                    mainHandler.postDelayed(searchDebounce, 100)
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        val sourceLabels = listOf("Tất cả (gộp)", "Cảng vụ TP.HCM", "Hoa tiêu Miền Nam")
        sourceSpinner = Spinner(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, sourceLabels)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    (v as? TextView)?.apply { setTextColor(colText); textSize = 12f }
                    selectedSource = when (pos) {
                        1 -> SRC_CANGVU
                        2 -> SRC_PILOTCO
                        else -> SRC_ALL
                    }
                    renderShips()
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        fRow.addView(searchInput); fRow.addView(sourceSpinner)
        rootLayout.addView(fRow, mlp(8))

        // 7. Recycled ListView (60/120fps silky smooth scrolling!)
        shipAdapter = ShipAdapter()
        shipListView = ListView(this).apply {
            divider = null
            dividerHeight = dp(8)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            adapter = shipAdapter
            setOnItemClickListener { _, _, position, _ ->
                val item = shipAdapter.getItem(position)
                showDetailDialog(item)
            }
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        rootLayout.addView(shipListView)

        emptyTv = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(28), dp(16), dp(28))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        rootLayout.addView(emptyTv)

        // 8. Slim Footer
        footerTv = TextView(this).apply {
            text = buildFooterText()
            textSize = 10f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(2))
        }
        rootLayout.addView(footerTv)
    }

    private fun makeDateTabBtn(onClick: () -> Unit) = Button(this).apply {
        isAllCaps = false
        textSize = 12f
        maxLines = 1
        gravity = Gravity.CENTER
        setTypeface(null, Typeface.BOLD)
        setPadding(dp(6), 0, dp(6), 0)
        minWidth = 0; minimumWidth = 0
        setOnClickListener { onClick() }
    }

    private fun iconBtn(txt: String, onClick: () -> Unit) = Button(this).apply {
        text = txt; textSize = 14f; setPadding(0, 0, 0, 0); minWidth = 0; minimumWidth = 0
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { leftMargin = dp(5) }
        setOnClickListener { onClick() }
    }

    private fun linkBtn(txt: String, onClick: () -> Unit) = Button(this).apply {
        text = txt; isAllCaps = false; textSize = 12f; setTextColor(colAccent)
        background = bgBox(Color.parseColor("#1E3A5F"), radiusDp = 10)
        setPadding(dp(10), dp(4), dp(10), dp(4)); minHeight = 0; minimumHeight = dp(30)
        layoutParams = LinearLayout.LayoutParams(-2, -2)
        setOnClickListener { onClick() }
    }

    private fun chipLp(left: Int, right: Int) =
        LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(left); rightMargin = dp(right) }

    private fun buildStatChip(key: String, label: String, color: Int): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(7), dp(4), dp(7))
            setOnClickListener { activeType = key; updateStatBorders(); renderShips() }
        }
        val tTv = TextView(this).apply {
            text = label
            textSize = 11f
            maxLines = 1
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (key == "all") colText else color)
        }
        if (key == "all") allTitleTv = tTv
        val numTv = TextView(this).apply {
            text = "0"
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (key == "all") colText else color)
        }
        card.addView(tTv)
        card.addView(numTv)
        statCards[key] = card
        statNums[key] = numTv
        return card
    }

    private fun toggleTheme() {
        isLight = !isLight
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(K_LIGHT, isLight).apply()
        applyTheme()
        shipAdapter.notifyDataSetChanged()
    }

    private fun applyTheme() {
        rootLayout.setBackgroundColor(colBg)
        headerCard.background = bgBox(colCard, colBorder, 1, 14)
        titleTv.setTextColor(colText)
        statusTv.setTextColor(colMuted)
        dividerView.setBackgroundColor(colBorder)
        updatedTv.setTextColor(colMuted)
        sourceStatsTv.setTextColor(colMuted)
        emptyTv.setTextColor(colMuted)
        footerTv.setTextColor(colMuted)
        val iconFill = Color.parseColor(if (isLight) "#E2E8F0" else "#24324A")
        themeBtn.background = bgBox(iconFill, radiusDp = 10)
        themeBtn.text = if (isLight) "🌙" else "☀️"
        settingsBtn.background = bgBox(iconFill, radiusDp = 10)
        searchInput.background = bgBox(colCard, colBorder, 1, 10)
        searchInput.setTextColor(colText)
        searchInput.setHintTextColor(colMuted)
        sourceSpinner.background = bgBox(colCard, colBorder, 1, 10)
        (sourceSpinner.selectedView as? TextView)?.setTextColor(colText)
        allTitleTv.setTextColor(colText)
        statNums["all"]?.setTextColor(colText)
        updateStatBorders()
        updateDateTabs(filterBySource(cachedShips))
    }

    private fun updateStatBorders() {
        for ((k, card) in statCards) {
            val on = k == activeType
            card.background = bgBox(colCard, if (on) colAccent else colBorder, if (on) 2 else 1, 12)
        }
    }

    private fun loadCache() {
        val raw = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_CACHE, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                stateJson = JSONObject(raw)
                rebuildShipListFromState()
            }
        }
    }

    private fun rebuildShipListFromState() {
        val list = mutableListOf<JSONObject>()
        val arr = stateJson.optJSONArray("ships")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(it) }
            }
        }
        cachedShips = list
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
        if (selectedDateKey != currentTodayKey && selectedDateKey != ShipRepository.getVnDateKey(1)) {
            selectedDateKey = currentTodayKey
        }
        isSyncing = true
        syncBtn.isEnabled = false
        syncBtn.text = "Đang tải..."
        statusTv.text = "Đang đồng bộ song song 2 nguồn..."
        val repo = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_REPO, DEFAULT_REPO) ?: DEFAULT_REPO

        scope.launch {
            val rulesDeferred = async(Dispatchers.IO) {
                ParserConfig.refreshFromRemote(this@MainActivity, repo)
            }
            val syncDeferred = async(Dispatchers.IO) {
                try {
                    ShipRepository.fetchAllConcurrent()
                } catch (e: Exception) {
                    JSONObject().apply {
                        put("updatedAt", ShipRepository.nowVnTime())
                        put("syncedDateKey", currentTodayKey)
                        put("elapsedMs", 0L)
                        put("rawCangVuCount", 0)
                        put("rawPilotcoCount", 0)
                        put("ships", JSONArray())
                        put("errors", JSONArray().put(e.message ?: "Lỗi kết nối mạng"))
                    }
                }
            }

            val ruleRes = rulesDeferred.await()
            val res = syncDeferred.await()

            refreshAnnouncementBanner()
            if (ruleRes.updated) {
                Toast.makeText(
                    this@MainActivity,
                    "Đã tự động cập nhật bộ lọc (${ruleRes.version})",
                    Toast.LENGTH_SHORT
                ).show()
            }

            lastSyncMillis = System.currentTimeMillis()
            applySyncResult(res)
            isSyncing = false
            syncBtn.isEnabled = true
            syncBtn.text = "↻ Đồng bộ"

            if (res.optInt("rawCangVuCount", 0) == 0) {
                scrapeCangVuBg(res)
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
            rebuildShipListFromState()
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(K_CACHE, data.toString()).apply()
            val sec = String.format(Locale.US, "%.1f", data.optLong("elapsedMs", 0L) / 1000.0)
            statusTv.text = "Đồng bộ xong (${sec}s) • A-Z"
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
                            val allowed = setOf(currentTodayKey, ShipRepository.getVnDateKey(1))
                            val extraCv = if (html.isNotBlank()) {
                                ShipRepository.parseHtmlTables(html, "Cảng vụ TP.HCM", defaultDateKey = currentTodayKey)
                                    .filter { allowed.contains(it.optString("dateKey")) }
                            } else emptyList()
                            if (extraCv.isNotEmpty()) {
                                val existingHt = cachedShips.filter { it.optBoolean("fromPilotco", false) }
                                val merged = ShipRepository.mergeAndDeduplicate(extraCv, existingHt)
                                val arr = JSONArray()
                                for (shipObj in merged) arr.put(shipObj)
                                base.put("rawCangVuCount", extraCv.size)
                                base.put("updatedAt", ShipRepository.nowVnTime())
                                base.put("ships", arr)
                                runOnUiThread { applySyncResult(base) }
                            }
                        }
                        runOnUiThread { hiddenScraper?.destroy(); hiddenScraper = null }
                    }
                }, 2500)
            }
        }
        wv.loadUrl(ShipRepository.URL_CANGVU_PLAN)
    }

    private fun filterBySource(items: List<JSONObject>): List<JSONObject> {
        return when (selectedSource) {
            SRC_CANGVU -> items.filter { it.optBoolean("fromCangVu", false) }
            SRC_PILOTCO -> items.filter { it.optBoolean("fromPilotco", false) }
            else -> items
        }
    }

    private fun updateDateTabs(bySrc: List<JSONObject>) {
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)

        val todayCount = bySrc.count { it.optString("dateKey") == todayKey }
        val tomorrowCount = bySrc.count { it.optString("dateKey") == tomorrowKey }

        btnToday.text = "Hôm nay ${ShipRepository.formatDateShort(todayKey)} ($todayCount)"
        btnTomorrow.text = "Ngày mai ${ShipRepository.formatDateShort(tomorrowKey)} ($tomorrowCount)"

        val isToday = selectedDateKey == todayKey
        btnToday.background = bgBox(if (isToday) colBlueBtn else colCard, if (isToday) colAccent else colBorder, if (isToday) 2 else 1, 10)
        btnToday.setTextColor(if (isToday) Color.WHITE else colText)

        btnTomorrow.background = bgBox(if (!isToday) colBlueBtn else colCard, if (!isToday) colAccent else colBorder, if (!isToday) 2 else 1, 10)
        btnTomorrow.setTextColor(if (!isToday) Color.WHITE else colText)
    }

    private fun renderShips() {
        val bySrcAll = filterBySource(cachedShips)
        updateDateTabs(bySrcAll)

        val byDateAll = cachedShips.filter { it.optString("dateKey") == selectedDateKey }
        val uniqueDayTotal = byDateAll.size
        val dayCv = byDateAll.count { it.optBoolean("fromCangVu", false) }
        val dayHt = byDateAll.count { it.optBoolean("fromPilotco", false) }

        val byDateAndSrc = filterBySource(byDateAll)

        statNums["all"]?.text = byDateAndSrc.size.toString()
        statNums["in"]?.text = byDateAndSrc.count { it.optString("type") == "in" }.toString()
        statNums["out"]?.text = byDateAndSrc.count { it.optString("type") == "out" }.toString()
        statNums["move"]?.text = byDateAndSrc.count { it.optString("type") == "move" }.toString()

        updatedTv.text = "Cập nhật: " + stateJson.optString("updatedAt", "--").ifBlank { "--" }
        sourceStatsTv.text = "Lọc gộp: $uniqueDayTotal (CV: $dayCv • HT: $dayHt)"

        val matched = byDateAndSrc.filter { s ->
            if (activeType != "all" && s.optString("type") != activeType) return@filter false
            if (searchQuery.isBlank()) return@filter true
            (s.optString("name") + " " + s.optString("route") + " " + s.optString("spec") + " " +
                (s.optJSONObject("details")?.toString() ?: "")).lowercase(Locale("vi", "VN")).contains(searchQuery)
        }
        val filtered = ShipRepository.sortShipsAZ(matched)

        shipAdapter.updateItems(filtered)
        if (filtered.isEmpty()) {
            val dayName = if (selectedDateKey == currentTodayKey) {
                "Hôm nay (${ShipRepository.formatDateShort(selectedDateKey)})"
            } else {
                "Ngày mai (${ShipRepository.formatDateShort(selectedDateKey)})"
            }
            emptyTv.text = if (isSyncing) {
                "Đang đồng bộ lịch tàu $dayName..."
            } else {
                "Chưa có lượt tàu cho $dayName.\nNhấn ↻ Đồng bộ để kiểm tra lại."
            }
            emptyTv.visibility = View.VISIBLE
            shipListView.visibility = View.GONE
        } else {
            emptyTv.visibility = View.GONE
            shipListView.visibility = View.VISIBLE
        }
    }

    private class ShipViewHolder(
        val outer: LinearLayout,
        val stripe: View,
        val nameTv: TextView,
        val badgeTv: TextView,
        val metaTv: TextView
    )

    private inner class ShipAdapter : BaseAdapter() {
        private var items: List<JSONObject> = emptyList()

        fun updateItems(newItems: List<JSONObject>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun getCount(): Int = items.size
        override fun getItem(position: Int): JSONObject = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val holder: ShipViewHolder
            val view: View
            if (convertView == null) {
                val outer = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                val stripe = View(this@MainActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(4), -1).apply {
                        topMargin = dp(8); bottomMargin = dp(8); leftMargin = dp(6)
                    }
                }
                val inner = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(9), dp(12), dp(9))
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                val top = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val nameTv = TextView(this@MainActivity).apply {
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                val badgeTv = TextView(this@MainActivity).apply {
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(8), dp(2), dp(8), dp(2))
                }
                top.addView(nameTv)
                top.addView(badgeTv)
                inner.addView(top)

                val metaTv = TextView(this@MainActivity).apply {
                    textSize = 12f
                    setPadding(0, dp(5), 0, 0)
                    setLineSpacing(dp(2).toFloat(), 1f)
                }
                inner.addView(metaTv)
                outer.addView(stripe)
                outer.addView(inner)

                holder = ShipViewHolder(outer, stripe, nameTv, badgeTv, metaTv)
                outer.tag = holder
                view = outer
            } else {
                view = convertView
                holder = convertView.tag as ShipViewHolder
            }

            val ship = items[position]
            val type = ship.optString("type", "in")
            val stripeCol = when (type) { "out" -> colOut; "move" -> colMove; else -> colIn }
            val badgeTxt = when (type) { "out" -> "Tàu Ra"; "move" -> "Di Chuyển"; else -> "Tàu Vào" }

            holder.outer.background = bgBox(colCard, colBorder, 1, 13)
            holder.stripe.background = bgBox(stripeCol, radiusDp = 4)
            holder.nameTv.text = ship.optString("name", "Không rõ")
            holder.nameTv.setTextColor(colText)

            holder.badgeTv.text = badgeTxt
            holder.badgeTv.setTextColor(stripeCol)
            holder.badgeTv.background = bgBox(
                Color.argb(38, Color.red(stripeCol), Color.green(stripeCol), Color.blue(stripeCol)),
                radiusDp = 16
            )

            val dateStr = ship.optString("dateDisplay", ShipRepository.formatDateFull(selectedDateKey))
            val timeStr = ship.optString("time").trim()
            val timeLine = if (timeStr.isNotBlank()) "🕒 $timeStr • 📅 $dateStr" else "📅 $dateStr"

            val meta = listOfNotNull(
                timeLine,
                ship.optString("route").takeIf { it.isNotBlank() }?.let { "⚓ $it" },
                ship.optString("spec").takeIf { it.isNotBlank() }?.let { "📏 $it" },
                ship.optString("source").takeIf { it.isNotBlank() }?.let { "📡 $it" }
            ).joinToString("\n")

            holder.metaTv.text = meta
            holder.metaTv.setTextColor(colMuted)
            return view
        }
    }

    private fun showDetailDialog(ship: JSONObject) {
        val name = ship.optString("name", "Chi tiết tàu")
        val dateStr = ship.optString("dateDisplay", ShipRepository.formatDateFull(selectedDateKey))
        val source = ship.optString("source")
        val details = ship.optJSONObject("details") ?: JSONObject()
        val lines = mutableListOf("• Ngày lịch: $dateStr", "• Nguồn: $source")
        val copy = mutableListOf("🚢 $name ($source - $dateStr)")
        val keys = details.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = details.optString(k)
            if (v.isNotBlank()) {
                lines.add("• $k: $v")
                copy.add("- $k: $v")
            }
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
            text = "App: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • Luật đọc: ${ParserConfig.current.rulesVersion}\nĐồng bộ song song, gộp trùng 2 nguồn & tự cập nhật luật không cần cài APK.\nNgười phát triển: by ThanhDuy2k2"
            textSize = 13f; setPadding(0, 0, 0, dp(10))
        })
        box.addView(TextView(this).apply { text = "Kho GitHub OTA (owner/repo):"; textSize = 12f })
        val repoInput = EditText(this).apply {
            setText(prefs.getString(K_REPO, DEFAULT_REPO) ?: DEFAULT_REPO)
            isSingleLine = true; textSize = 13f
        }
        val otaTv = TextView(this).apply {
            text = if (otaUrl.isNotBlank()) "Đã có bản mới: $otaLabel\n$otaNotes"
            else "Nhấn Kiểm tra để cập nhật luật đọc nóng & bản APK mới nhất."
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
            otaTv.text = "Đang kiểm tra luật đọc & phiên bản..."; dlBtn.visibility = View.GONE; bar.visibility = View.GONE; checkBtn.isEnabled = false
            scope.launch(Dispatchers.IO) {
                val hotRes = ParserConfig.refreshFromRemote(this@MainActivity, repo)
                runOnUiThread { refreshAnnouncementBanner() }
                try {
                    val res = OtaUpdater.checkForUpdate(repo)
                    runOnUiThread {
                        checkBtn.isEnabled = true
                        val hotLine = if (hotRes.ok) "⚡ ${hotRes.message}" else "⚡ Luật hiện tại: v${hotRes.version}"
                        if (res.optBoolean("hasUpdate", false)) {
                            otaUrl = res.optString("apkUrl", "")
                            otaLabel = "v${res.optString("remoteVersionName")} (${res.optInt("remoteVersionCode")})"
                            otaNotes = res.optString("releaseNotes", "")
                            otaBannerTv.text = "Có bản mới $otaLabel"; otaBanner.visibility = View.VISIBLE
                            otaTv.text = "$hotLine\n✅ Có bản APK mới: $otaLabel\n$otaNotes"; dlBtn.visibility = View.VISIBLE
                        } else {
                            otaTv.text = "$hotLine\n✔️ Đang dùng bản mới nhất v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})."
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
                                "✅ Đang tự động cài đặt bản mới..."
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
