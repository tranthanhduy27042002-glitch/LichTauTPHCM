package com.thanhduy.lichtautphcm

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.IntentFilter
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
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
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.app.Activity
import android.app.AlertDialog
import android.text.TextUtils
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

class MainActivity : Activity() {

    private companion object {
        const val PREFS = "lich_tau_prefs"
        const val K_CACHE = "ship_cache_v33"
        const val K_TIME_HIST = "ship_time_hist_v7"
        const val K_LAST_OTA_CHECK = "last_ota_check_ms"
        const val K_REPO = "ota_repo_v1"
        const val K_LIGHT = "light_theme_v1"
        const val DEFAULT_REPO = "tranthanhduy27042002-glitch/LichTauTPHCM"
        const val OTA_SILENT_INTERVAL_MS = 6L * 60L * 60L * 1000L

        const val SYNC_IDLE = 0
        const val SYNC_LOADING = 1
        const val SYNC_SUCCESS = 2
        const val SYNC_ERROR = 3
    }

    private val crashGuardHandler = CoroutineExceptionHandler { _, throwable ->
        mainHandler.post {
            if (isActivityAlive()) {
                isSyncing = false
                isSyncingTomorrow = false
                isProbingTomorrow = false
                updateSyncButtonAppearance(SYNC_ERROR)
                val msg = throwable.message?.take(120) ?: throwable.javaClass.simpleName
                errorTv.text = "Lỗi đồng bộ: $msg"
                errorCard.visibility = View.VISIBLE
            }
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + crashGuardHandler)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hiddenScraper: WebView? = null
    private var webProbeToken = 0
    private val activeProbeRunnables = mutableListOf<Runnable>()
    private var pendingApk: File? = null

    private var densityCache = 0f
    private var lastSavedCacheStr = ""
    private var lastSavedHistStr = ""
    private var stateJson = JSONObject()
    private var cachedShips = listOf<JSONObject>()
    private var nameIndexMap = HashMap<JSONObject, String>()
    private var nameCompactMap = HashMap<JSONObject, String>()
    private var currentTodayKey = ShipRepository.getVnDateKey(0)
    private var selectedDateKey = currentTodayKey
    private var activeType = "in"
    private var statusFilter = "all"
    private var searchQueryNorm = ""
    private var isLight = false
    private var isSyncing = false
    private var isSyncingTomorrow = false
    private var syncSessionToken = 0
    private var isProbingTomorrow = false
    private var tomorrowWebProbedDate = ""
    private var syncUiState = SYNC_IDLE
    private var lastSyncMillis = 0L

    private var otaUrl = ""
    private var otaLabel = ""
    private var otaNotes = ""

    private lateinit var rootFrame: FrameLayout
    private lateinit var hiddenWebHost: FrameLayout
    private lateinit var rootLayout: LinearLayout
    private lateinit var otaBanner: LinearLayout
    private lateinit var otaBannerTv: TextView
    private lateinit var headerCard: LinearLayout
    private lateinit var titleTv: TextView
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
    private lateinit var searchBarBox: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var clearSearchBtn: Button
    private lateinit var searchBtn: Button
    private lateinit var shipListView: ListView
    private lateinit var emptyTv: TextView

    private lateinit var shipAdapter: ShipAdapter

    private val statCards = LinkedHashMap<String, LinearLayout>()
    private val statLabels = LinkedHashMap<String, TextView>()
    private val statNums = LinkedHashMap<String, TextView>()
    private val statDots = LinkedHashMap<String, View>()
    private lateinit var filterChipRow: LinearLayout
    private val filterChips = LinkedHashMap<String, TextView>()

    private val colBg get() = Color.parseColor(if (isLight) "#F1F5F9" else "#0B1220")
    private val colCard get() = Color.parseColor(if (isLight) "#FFFFFF" else "#131C2E")
    private val colCardAlt get() = Color.parseColor(if (isLight) "#F8FAFC" else "#0F172A")
    private val colBorder get() = Color.parseColor(if (isLight) "#CBD5E1" else "#1F2D47")
    private val colText get() = Color.parseColor(if (isLight) "#0F172A" else "#F1F5F9")
    private val colMuted get() = Color.parseColor(if (isLight) "#64748B" else "#94A3B8")
    private val colAccent = Color.parseColor("#38BDF8")
    private val colBlueBtn = Color.parseColor("#0284C7")
    private val colSyncing = Color.parseColor("#D97706")
    private val colSynced = Color.parseColor("#16A34A")
    private val colError = Color.parseColor("#DC2626")

    private val colIn = Color.parseColor("#22C55E")
    private val colOut = Color.parseColor("#38BDF8")
    private val colMove = Color.parseColor("#A855F7")
    private val colYellow get() = Color.parseColor(if (isLight) "#CA8A04" else "#FACC15")
    private val colRed = Color.parseColor("#EF4444")

    private fun routeHighlightColor(type: String, isCancelled: Boolean): Int {
        if (isCancelled) return colRed
        return when (type) {
            "out" -> Color.parseColor(if (isLight) "#0369A1" else "#7DD3FC")
            "move" -> Color.parseColor(if (isLight) "#7E22CE" else "#D8B4FE")
            else -> Color.parseColor(if (isLight) "#15803D" else "#86EFAC")
        }
    }

    private val searchDebounce = Runnable { renderShips() }

    private var timeReceiverRegistered = false

    private val timeChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_DATE_CHANGED ||
                action == Intent.ACTION_TIME_CHANGED ||
                action == Intent.ACTION_TIMEZONE_CHANGED
            ) {
                onClockOrTimezoneChanged()
            }
        }
    }

    private val autoSyncRunnable = Runnable {
        checkNewDayOrAutoSync()
        scheduleNextAutoSync()
    }

    private val midnightRolloverRunnable = Runnable {
        onClockOrTimezoneChanged()
        scheduleExactTimeTriggers()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ParserConfig.loadCached(this)
        isLight = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(K_LIGHT, false)
        currentTodayKey = ShipRepository.getVnDateKey(0)
        selectedDateKey = currentTodayKey

        buildUi()
        setContentView(rootFrame)
        val fallbackTopInset = run {
            val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
            if (resId > 0) resources.getDimensionPixelSize(resId) else dp(28)
        }
        rootLayout.setPadding(dp(12), fallbackTopInset + dp(6), dp(12), dp(8))
        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val safeTop = maxOf(bars.top, fallbackTopInset)
            rootLayout.setPadding(
                bars.left + dp(12),
                safeTop + dp(6),
                bars.right + dp(12),
                bars.bottom + dp(6)
            )
            insets
        }
        ViewCompat.requestApplyInsets(rootFrame)
        applyTheme()
        loadCache()
        renderShips()
        triggerSync()
        mainHandler.postDelayed({ checkOtaSilentlyIfDue() }, 3000)
    }

    private fun scheduleExactTimeTriggers() {
        mainHandler.removeCallbacks(midnightRolloverRunnable)
        mainHandler.postDelayed(midnightRolloverRunnable, ShipRepository.msUntilNextVnHour(0))
        scheduleNextAutoSync()
    }

    private fun scheduleNextAutoSync() {
        mainHandler.removeCallbacks(autoSyncRunnable)
        val intervalMs = ParserConfig.current.autoSyncMinutes.coerceAtLeast(5).toLong() * 60L * 1000L
        val elapsed = if (lastSyncMillis > 0L) (System.currentTimeMillis() - lastSyncMillis).coerceAtLeast(0L) else 0L
        val delayMs = (intervalMs - elapsed).coerceIn(30_000L, intervalMs)
        mainHandler.postDelayed(autoSyncRunnable, delayMs)
    }

    private fun onClockOrTimezoneChanged() {
        val realToday = ShipRepository.getVnDateKey(0)
        val realTomorrow = ShipRepository.getVnDateKey(1)
        val dayChanged = realToday != currentTodayKey
        currentTodayKey = realToday
        if (dayChanged || (selectedDateKey != realToday && selectedDateKey != realTomorrow)) {
            selectedDateKey = realToday
            tomorrowWebProbedDate = ""
        }
        // Immediately purge any stale yesterday entries from memory & cache
        purgeYesterdayFromState()
        renderShips()
        syncSessionToken++
        isSyncingTomorrow = false
        if (!isSyncing) {
            triggerSync()
        }
    }

    override fun onStart() {
        super.onStart()
        // Battery-friendly: listen to date/time/timezone broadcasts & exact triggers ONLY while foregrounded
        if (!timeReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            runCatching {
                ContextCompat.registerReceiver(this, timeChangeReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                timeReceiverRegistered = true
            }
        }
        scheduleExactTimeTriggers()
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

    override fun onStop() {
        super.onStop()
        if (timeReceiverRegistered) {
            runCatching { unregisterReceiver(timeChangeReceiver) }
            timeReceiverRegistered = false
        }
        mainHandler.removeCallbacks(autoSyncRunnable)
        mainHandler.removeCallbacks(midnightRolloverRunnable)
        mainHandler.removeCallbacks(searchDebounce)
        destroyHiddenScraper()
        // Release idle HTTP sockets on background thread so mobile modem drops to low-power sleep immediately
        scope.launch(Dispatchers.IO) { ShipRepository.evictIdleConnections() }
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        destroyHiddenScraper()
        scope.cancel()
    }

    private fun isActivityAlive(): Boolean = !isFinishing && !isDestroyed

    private fun cancelActiveProbeRunnables() {
        for (r in activeProbeRunnables) {
            mainHandler.removeCallbacks(r)
        }
        activeProbeRunnables.clear()
    }

    private fun destroyHiddenScraper() {
        webProbeToken++
        cancelActiveProbeRunnables()
        val wv = hiddenScraper
        hiddenScraper = null
        isProbingTomorrow = false
        if (wv != null) {
            runCatching {
                wv.webViewClient = WebViewClient()
                wv.stopLoading()
                wv.onPause()
                (wv.parent as? ViewGroup)?.removeView(wv)
            }
            // ALWAYS defer wv.destroy() to next looper tick so we NEVER destroy synchronously inside a WebView callback!
            mainHandler.post {
                runCatching { wv.destroy() }
            }
        }
    }

    private fun checkNewDayOrAutoSync() {
        val realToday = ShipRepository.getVnDateKey(0)
        val nowMs = System.currentTimeMillis()
        if (realToday != currentTodayKey) {
            onClockOrTimezoneChanged()
            return
        }
        val intervalMs = ParserConfig.current.autoSyncMinutes.toLong() * 60L * 1000L
        if (!isSyncing && lastSyncMillis > 0L && (nowMs - lastSyncMillis) >= intervalMs) {
            triggerSync()
        }
    }

    private fun dp(v: Int): Int {
        if (densityCache == 0f) densityCache = resources.displayMetrics.density
        return (v * densityCache + 0.5f).toInt()
    }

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

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
        searchInput.clearFocus()
    }

    private fun updateSyncButtonAppearance(state: Int) {
        syncUiState = state
        when (state) {
            SYNC_LOADING -> {
                syncBtn.isEnabled = false
                syncBtn.text = "⟳ Đang tải..."
                syncBtn.background = bgBox(colSyncing, radiusDp = 10)
            }
            SYNC_SUCCESS -> {
                syncBtn.isEnabled = true
                syncBtn.text = "✓ Đã đồng bộ"
                syncBtn.background = bgBox(colSynced, radiusDp = 10)
            }
            SYNC_ERROR -> {
                syncBtn.isEnabled = true
                syncBtn.text = "↻ Thử lại"
                syncBtn.background = bgBox(colError, radiusDp = 10)
            }
            else -> {
                syncBtn.isEnabled = true
                syncBtn.text = "↻ Đồng bộ"
                syncBtn.background = bgBox(colBlueBtn, radiusDp = 10)
            }
        }
    }

    private fun buildUi() {
        rootFrame = FrameLayout(this)
        hiddenWebHost = FrameLayout(this).apply {
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        rootFrame.addView(
            hiddenWebHost,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(640))
        )
        rootFrame.addView(
            rootLayout,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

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

        // 2. Clean Header Card
        headerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), dp(7), dp(11), dp(7))
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleTv = TextView(this).apply {
            text = "Lịch Tàu TP.HCM"
            textSize = 15.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        themeBtn = iconBtn("☀️") { toggleTheme() }
        settingsBtn = iconBtn("⚙️") { showSettingsDialog() }
        syncBtn = Button(this).apply {
            text = "↻ Đồng bộ"
            isAllCaps = false
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = bgBox(colBlueBtn, radiusDp = 10)
            setPadding(dp(11), 0, dp(11), 0)
            minWidth = 0; minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(-2, dp(36)).apply { leftMargin = dp(6) }
            setOnClickListener {
                tomorrowWebProbedDate = ""
                triggerSync(forceRefreshTomorrow = true)
            }
        }
        topRow.addView(titleTv); topRow.addView(themeBtn); topRow.addView(settingsBtn); topRow.addView(syncBtn)
        headerCard.addView(topRow)

        dividerView = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(6); bottomMargin = dp(5) }
        }
        headerCard.addView(dividerView)

        val metaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        updatedTv = TextView(this).apply { text = "Cập nhật: --"; textSize = 11f; maxLines = 1; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        sourceStatsTv = TextView(this).apply { text = "Cảng vụ: 0 lượt"; textSize = 11f; maxLines = 1; gravity = Gravity.END }
        metaRow.addView(updatedTv); metaRow.addView(sourceStatsTv)
        headerCard.addView(metaRow)
        rootLayout.addView(headerCard, mlp(6))

        // 3. Date Tabs: Hôm nay & Ngày mai
        val dateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnToday = makeDateTabBtn {
            selectedDateKey = currentTodayKey
            ensureActiveTypeHasShipsForDate(selectedDateKey)
            renderShips()
        }
        btnTomorrow = makeDateTabBtn {
            val tomKey = ShipRepository.getVnDateKey(1)
            selectedDateKey = tomKey
            ensureActiveTypeHasShipsForDate(selectedDateKey)
            renderShips()
            if (!isSyncing && !isSyncingTomorrow && !isProbingTomorrow) {
                val hasCvTom = cachedShips.any { it.optString("dateKey") == tomKey }
                if (!hasCvTom && tomorrowWebProbedDate != tomKey) {
                    probeTomorrowViaWebView(tomKey)
                }
            }
        }
        dateRow.addView(btnToday, LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(3) })
        dateRow.addView(btnTomorrow, LinearLayout.LayoutParams(0, dp(34), 1f).apply { leftMargin = dp(3) })
        rootLayout.addView(dateRow, mlp(6))

        // 4. Optional Announcement & Error Banners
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
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = bgBox(Color.parseColor("#2B1F0A"), Color.parseColor("#B45309"), 1, 10)
            visibility = View.GONE
        }
        errorTv = TextView(this).apply { setTextColor(Color.parseColor("#FCD34D")); textSize = 11f }
        errorCard.addView(errorTv)
        rootLayout.addView(errorCard, mlp(8))

        // 5. Ultra-compact single-row 3 Movement Tabs: Cập cảng | Rời cảng | Dời cảng (34dp height)
        val statsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        statsRow.addView(buildStatChip("in", "Cập cảng", colIn), chipLp(0, 3))
        statsRow.addView(buildStatChip("out", "Rời cảng", colOut), chipLp(3, 3))
        statsRow.addView(buildStatChip("move", "Dời cảng", colMove), chipLp(3, 0))
        rootLayout.addView(statsRow, mlp(6))

        // 6. Full-width Optimized Search Bar
        searchBarBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(2), dp(4), dp(2))
        }
        searchInput = EditText(this).apply {
            hint = "Nhập tên tàu..."
            textSize = 13f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = null
            setPadding(dp(2), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    applySearchNow(hideIme = true)
                    true
                } else {
                    false
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {
                    val raw = s?.toString()?.trim() ?: ""
                    clearSearchBtn.visibility = if (raw.isNotEmpty()) View.VISIBLE else View.GONE
                    searchQueryNorm = ShipRepository.stripVietnameseDiacritics(raw)
                    mainHandler.removeCallbacks(searchDebounce)
                    mainHandler.postDelayed(searchDebounce, 120)
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        clearSearchBtn = Button(this).apply {
            text = "✕"
            textSize = 13f
            background = null
            setPadding(0, 0, 0, 0)
            minWidth = 0; minimumWidth = 0
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(32))
            setOnClickListener {
                searchInput.setText("")
                searchQueryNorm = ""
                renderShips()
            }
        }
        searchBtn = Button(this).apply {
            text = "🔍 Tìm"
            isAllCaps = false
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = bgBox(colBlueBtn, radiusDp = 9)
            setPadding(dp(11), 0, dp(11), 0)
            minWidth = 0; minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(-2, dp(30)).apply { leftMargin = dp(4) }
            setOnClickListener { applySearchNow(hideIme = true) }
        }
        searchBarBox.addView(searchInput)
        searchBarBox.addView(clearSearchBtn)
        searchBarBox.addView(searchBtn)
        rootLayout.addView(searchBarBox, mlp(6))

        // 6b. Compact Status Filter Chips (auto-shown only when rescheduled/cancelled ships exist)
        filterChipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        filterChipRow.addView(buildStatusFilterChip("all", "Tất cả"))
        filterChipRow.addView(buildStatusFilterChip("rescheduled", "🟡 Đổi giờ"))
        filterChipRow.addView(buildStatusFilterChip("cancelled", "🔴 Đã hủy"))
        rootLayout.addView(filterChipRow, mlp(6))

        // 7. Recycled ListView
        shipAdapter = ShipAdapter()
        shipListView = ListView(this).apply {
            divider = null
            dividerHeight = dp(7)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            adapter = shipAdapter
            setOnItemClickListener { _, _, position, _ ->
                showDetailDialog(shipAdapter.getItem(position))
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
    }

    private fun applySearchNow(hideIme: Boolean) {
        mainHandler.removeCallbacks(searchDebounce)
        val raw = searchInput.text?.toString()?.trim() ?: ""
        searchQueryNorm = ShipRepository.stripVietnameseDiacritics(raw)
        renderShips()
        if (hideIme) hideKeyboard()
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

    private fun chipLp(left: Int, right: Int) =
        LinearLayout.LayoutParams(0, dp(34), 1f).apply { leftMargin = dp(left); rightMargin = dp(right) }

    private fun buildStatusFilterChip(key: String, label: String): TextView {
        val tv = TextView(this).apply {
            text = label
            textSize = 11f
            maxLines = 1
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                if (key != "all") leftMargin = dp(6)
            }
            setOnClickListener {
                if (statusFilter != key) {
                    statusFilter = key
                    updateStatusChipStyles()
                    renderShips()
                }
            }
        }
        filterChips[key] = tv
        return tv
    }

    private fun updateStatusChipStyles() {
        for ((k, tv) in filterChips) {
            val on = k == statusFilter
            val accent = when (k) {
                "rescheduled" -> colYellow
                "cancelled" -> colRed
                else -> colAccent
            }
            if (on) {
                val fill = Color.argb(if (isLight) 28 else 42, Color.red(accent), Color.green(accent), Color.blue(accent))
                tv.background = bgBox(fill, accent, 1, 14)
                tv.setTextColor(if (k == "all") (if (isLight) colBlueBtn else colAccent) else accent)
            } else {
                tv.background = bgBox(colCard, colBorder, 1, 14)
                tv.setTextColor(colMuted)
            }
        }
    }

    private fun buildStatChip(key: String, label: String, color: Int): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener {
                if (activeType != key) {
                    activeType = key
                    statusFilter = "all"
                    updateStatStyles()
                    updateStatusChipStyles()
                    renderShips()
                }
            }
        }
        val dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
            layoutParams = LinearLayout.LayoutParams(dp(5), dp(5)).apply { rightMargin = dp(3) }
        }
        val tTv = TextView(this).apply {
            text = label
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(null, Typeface.BOLD)
            setTextColor(color)
        }
        val numTv = TextView(this).apply {
            text = "0"
            textSize = 10.5f
            maxLines = 1
            setTypeface(null, Typeface.BOLD)
            setTextColor(color)
            setPadding(dp(4), dp(1), dp(4), dp(1))
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(3) }
        }

        card.addView(dot)
        card.addView(tTv)
        card.addView(numTv)
        statCards[key] = card
        statLabels[key] = tTv
        statNums[key] = numTv
        statDots[key] = dot
        return card
    }

    private fun toggleTheme() {
        isLight = !isLight
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(K_LIGHT, isLight).apply()
        applyTheme()
        shipAdapter.notifyDataSetChanged()
    }

    private fun applyTheme() {
        window.statusBarColor = colBg
        window.navigationBarColor = colBg
        val insetsCtrl = WindowCompat.getInsetsController(window, window.decorView)
        insetsCtrl.isAppearanceLightStatusBars = isLight
        insetsCtrl.isAppearanceLightNavigationBars = isLight

        rootLayout.setBackgroundColor(colBg)
        headerCard.background = bgBox(colCard, colBorder, 1, 14)
        titleTv.setTextColor(colText)
        dividerView.setBackgroundColor(colBorder)
        updatedTv.setTextColor(colMuted)
        sourceStatsTv.setTextColor(colMuted)
        emptyTv.setTextColor(colMuted)

        val iconFill = Color.parseColor(if (isLight) "#E2E8F0" else "#24324A")
        themeBtn.background = bgBox(iconFill, radiusDp = 10)
        themeBtn.text = if (isLight) "🌙" else "☀️"
        settingsBtn.background = bgBox(iconFill, radiusDp = 10)
        updateSyncButtonAppearance(syncUiState)

        searchBarBox.background = bgBox(colCard, colBorder, 1, 11)
        searchInput.setTextColor(colText)
        searchInput.setHintTextColor(colMuted)
        clearSearchBtn.setTextColor(colMuted)

        updateStatStyles()
        updateStatusChipStyles()
        updateDateTabs(cachedShips)
    }

    private fun updateStatStyles() {
        val badgeIdleBg = Color.parseColor(if (isLight) "#E2E8F0" else "#1E293B")
        for ((k, card) in statCards) {
            val on = k == activeType
            val accent = when (k) {
                "out" -> colOut
                "move" -> colMove
                else -> colIn
            }
            if (on) {
                val tintAlpha = if (isLight) 26 else 40
                val tintedBg = Color.argb(tintAlpha, Color.red(accent), Color.green(accent), Color.blue(accent))
                val badgeOnBg = Color.argb(if (isLight) 38 else 56, Color.red(accent), Color.green(accent), Color.blue(accent))
                card.background = bgBox(tintedBg, accent, 2, 10)
                statLabels[k]?.setTextColor(accent)
                statNums[k]?.apply {
                    setTextColor(accent)
                    background = bgBox(badgeOnBg, radiusDp = 8)
                }
                statDots[k]?.alpha = 1f
            } else {
                val subtleStroke = Color.argb(if (isLight) 70 else 80, Color.red(accent), Color.green(accent), Color.blue(accent))
                card.background = bgBox(colCard, subtleStroke, 1, 10)
                statLabels[k]?.setTextColor(colText)
                statNums[k]?.apply {
                    setTextColor(colText)
                    background = bgBox(badgeIdleBg, radiusDp = 8)
                }
                statDots[k]?.alpha = 0.9f
            }
        }
    }

    private fun loadCache() {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Clean up any legacy cache keys on upgrade
        val ed = prefs.edit()
        for (v in 1..32) ed.remove("ship_cache_v$v")
        for (hv in 1..6) ed.remove("ship_time_hist_v$hv")
        ed.apply()

        val raw = prefs.getString(K_CACHE, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                lastSavedCacheStr = raw
                stateJson = JSONObject(raw)
                val beforeLen = stateJson.optJSONArray("ships")?.length() ?: 0
                purgeYesterdayFromState(persistToDisk = false)
                val afterLen = stateJson.optJSONArray("ships")?.length() ?: 0
                if (afterLen != beforeLen) {
                    purgeYesterdayFromState(persistToDisk = true)
                }
            }
        }
    }

    private fun isShipAllowedNow(s: JSONObject, todayKey: String, tomorrowKey: String): Boolean {
        if (!s.optBoolean("fromCangVu", true)) return false
        val dk = s.optString("dateKey")
        return (dk == todayKey || dk == tomorrowKey) && dk >= todayKey
    }

    private fun purgeYesterdayFromState(persistToDisk: Boolean = true) {
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)
        val arr = stateJson.optJSONArray("ships")
        val kept = JSONArray()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                if (isShipAllowedNow(s, todayKey, tomorrowKey)) {
                    kept.put(s)
                }
            }
        }
        stateJson.put("ships", kept)
        if (persistToDisk) {
            val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val histRaw = prefs.getString(K_TIME_HIST, null)
            val cleanedHist = JSONObject()
            if (!histRaw.isNullOrBlank()) {
                runCatching {
                    val oldH = JSONObject(histRaw)
                    val allowedDates = setOf(todayKey, tomorrowKey)
                    val allowedPrefixes = listOf("$todayKey|", "$tomorrowKey|")
                    val ks = oldH.keys()
                    while (ks.hasNext()) {
                        val k = ks.next()
                        val rec = oldH.optJSONObject(k) ?: continue
                        val keepByPrefix = allowedPrefixes.any { k.startsWith(it) }
                        val keepByXday = k.startsWith("xday|") && (
                            allowedDates.contains(rec.optString("lastDateKey")) ||
                                allowedDates.contains(rec.optString("newDateKey"))
                            )
                        if (keepByPrefix || keepByXday) {
                            cleanedHist.put(k, rec)
                        }
                    }
                }
            }
            val cacheStr = stateJson.toString()
            val histStr = cleanedHist.toString()
            if (cacheStr != lastSavedCacheStr || histStr != lastSavedHistStr) {
                val ed = prefs.edit()
                if (cacheStr != lastSavedCacheStr) {
                    ed.putString(K_CACHE, cacheStr)
                    lastSavedCacheStr = cacheStr
                }
                if (histStr != lastSavedHistStr) {
                    ed.putString(K_TIME_HIST, histStr)
                    lastSavedHistStr = histStr
                }
                ed.apply()
            }
        }
        rebuildShipListFromState()
    }

    private fun rebuildShipListFromState() {
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)
        val list = mutableListOf<JSONObject>()
        val nMap = HashMap<JSONObject, String>()
        val cMap = HashMap<JSONObject, String>()
        val arr = stateJson.optJSONArray("ships")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                if (!isShipAllowedNow(s, todayKey, tomorrowKey)) continue
                list.add(s)
                val cleanNorm = ShipRepository.stripVietnameseDiacritics(s.optString("name")).trim()
                val compact = cleanNorm.replace(" ", "").replace("-", "")
                nMap[s] = cleanNorm
                cMap[s] = compact
            }
        }
        cachedShips = list
        nameIndexMap = nMap
        nameCompactMap = cMap
    }

    private fun refreshAnnouncementBanner() {
        val note = ParserConfig.current.announcement
        if (note.isNotBlank()) {
            announcementTv.text = "📢 $note"
            announcementCard.visibility = View.VISIBLE
        } else {
            announcementCard.visibility = View.GONE
        }
    }

    private fun resolveLeaveVtTimeForShip(ship: JSONObject): String {
        val direct = ship.optString("leaveVtTime").trim()
        if (direct.isNotBlank()) return direct
        val details = ship.optJSONObject("details") ?: return ""
        val keys = details.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val low = k.lowercase(Locale("vi", "VN"))
            if (low.contains("rời vt") || low.contains("rời vũng tàu") || low.contains("pob")) {
                val v = details.optString(k).trim()
                if (v.isNotBlank()) return v
            }
        }
        return ""
    }

    private fun applyTimeChangeTracking(data: JSONObject) {
        val arr = data.optJSONArray("ships") ?: return
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)
        val allowedDates = setOf(todayKey, tomorrowKey)
        val allowedPrefixes = listOf("$todayKey|", "$tomorrowKey|")

        val histRaw = prefs.getString(K_TIME_HIST, null)
        val oldHist = runCatching { if (!histRaw.isNullOrBlank()) JSONObject(histRaw) else JSONObject() }.getOrDefault(JSONObject())
        // Immutable snapshot of previous sync history (NEVER read from newHist while writing in the same loop!)
        val prevHist = JSONObject()
        val newHist = JSONObject()

        val oldKeys = oldHist.keys()
        while (oldKeys.hasNext()) {
            val k = oldKeys.next()
            val rec = oldHist.optJSONObject(k) ?: continue
            val keepByPrefix = allowedPrefixes.any { k.startsWith(it) }
            val keepByXday = k.startsWith("xday|") && (
                allowedDates.contains(rec.optString("lastDateKey")) ||
                    allowedDates.contains(rec.optString("newDateKey"))
                )
            if (keepByPrefix || keepByXday) {
                prevHist.put(k, rec)
                newHist.put(k, JSONObject(rec.toString()))
            }
        }

        val presentDayKeys = HashSet<String>()
        val dayKeyCounts = HashMap<String, Int>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val dk = s.optString("dateKey")
            val tp = s.optString("type", "in")
            val cn = s.optString("canonKey").ifBlank { ShipRepository.canonicalShipKey(s.optString("name")) }
            if (dk.isNotBlank() && cn.isNotBlank()) {
                val key = "$dk|$tp|$cn"
                presentDayKeys.add(key)
                dayKeyCounts[key] = (dayKeyCounts[key] ?: 0) + 1
            }
        }

        for (i in 0 until arr.length()) {
            val ship = arr.optJSONObject(i) ?: continue
            if (ship.optBoolean("isCancelled", false)) continue

            val dateKey = ship.optString("dateKey")
            val type = ship.optString("type", "in")
            val canon = ship.optString("canonKey").ifBlank { ShipRepository.canonicalShipKey(ship.optString("name")) }
            val curTime = ship.optString("time").trim()
            val curRoute = ship.optString("route").trim()
            val curLeaveVt = resolveLeaveVtTimeForShip(ship)
            if (dateKey.isBlank() || canon.isBlank() || curTime.isBlank()) continue

            val dayKey = "$dateKey|$type|$canon"
            val xdayKey = "xday|$type|$canon"
            val isMultiTripSameDay = (dayKeyCounts[dayKey] ?: 0) > 1
            val prevRec = prevHist.optJSONObject(dayKey)
            val prevXRec = prevHist.optJSONObject(xdayKey)
            if (curTime == "00:00" && prevRec == null && !ship.optBoolean("isRescheduled", false)) continue

            var oldTimeVal = ship.optString("oldTime").trim()
            var oldDateVal = ship.optString("oldDateKey").trim()
            var newDateVal = ship.optString("newDateKey").trim()
            var changed = ship.optBoolean("isRescheduled", false)

            // Guard: NEVER confuse "Dự kiến đến VT" (e.g. 06:00) vs "Thời gian rời VT" (e.g. 13:00) as a reschedule!
            fun isLeaveVtConfusion(aTime: String, bTime: String, prevLeaveVt: String): Boolean {
                if (type != "in" || aTime.isBlank() || bTime.isBlank()) return false
                if (curLeaveVt.isNotBlank() && ((aTime == curLeaveVt && bTime == curTime) || (bTime == curLeaveVt && aTime == curTime))) {
                    return true
                }
                if (prevLeaveVt.isNotBlank() && (aTime == prevLeaveVt || bTime == prevLeaveVt)) {
                    return true
                }
                return false
            }

            if (!isMultiTripSameDay && prevRec != null) {
                val prevTime = prevRec.optString("lastTime", "").trim()
                val prevRoute = prevRec.optString("route", "").trim()
                val prevLeaveVt = prevRec.optString("leaveVtTime", "").trim()
                val wasChanged = prevRec.optBoolean("changed", false)
                val storedOldTime = prevRec.optString("oldTime", "").trim()
                val storedOldDate = prevRec.optString("oldDateKey", "").trim()
                val storedNewDate = prevRec.optString("newDateKey", "").trim()
                val sameBerth = ShipRepository.areRoutesCompatible(prevRoute, curRoute)

                if (sameBerth) {
                    if (prevTime.isNotBlank() && prevTime != curTime) {
                        if (!isLeaveVtConfusion(prevTime, curTime, prevLeaveVt)) {
                            val candidateOld = if (storedOldTime.isNotBlank() && !isLeaveVtConfusion(storedOldTime, curTime, prevLeaveVt)) {
                                storedOldTime
                            } else {
                                prevTime
                            }
                            if (candidateOld != curTime) {
                                changed = true
                                oldTimeVal = candidateOld
                                if (oldDateVal.isBlank()) oldDateVal = storedOldDate.ifBlank { dateKey }
                                newDateVal = ""
                            }
                        }
                    } else if (wasChanged || changed) {
                        if (!isLeaveVtConfusion(storedOldTime, curTime, prevLeaveVt)) {
                            changed = true
                            if (oldTimeVal.isBlank()) oldTimeVal = storedOldTime
                            if (oldDateVal.isBlank()) oldDateVal = storedOldDate
                            if (newDateVal.isBlank()) newDateVal = storedNewDate
                        } else {
                            changed = false
                            oldTimeVal = ""
                        }
                    }
                }
            } else if (!isMultiTripSameDay && prevXRec != null && !changed) {
                val prevDate = prevXRec.optString("lastDateKey", "").trim()
                val prevTime = prevXRec.optString("lastTime", "").trim()
                val prevRoute = prevXRec.optString("route", "").trim()
                val prevLeaveVt = prevXRec.optString("leaveVtTime", "").trim()
                val prevPresentNow = prevDate.isNotBlank() && presentDayKeys.contains("$prevDate|$type|$canon")
                val sameBerth = ShipRepository.areRoutesCompatible(prevRoute, curRoute)
                val prevMin = ShipRepository.extractSortMinutes(prevTime)
                val curMin = ShipRepository.extractSortMinutes(curTime)
                val circularShift = if (prevMin in 0..1439 && curMin in 0..1439) {
                    val d = kotlin.math.abs(prevMin - curMin)
                    minOf(d, 1440 - d)
                } else 9999
                val plausibleRollover = (prevDate < dateKey && prevMin in 1080..1439 && curMin in 0..360 && circularShift <= 360) ||
                    (prevDate > dateKey && prevMin in 0..360 && curMin in 1080..1439 && circularShift <= 360)

                if (prevDate.isNotBlank() && prevDate != dateKey && !prevPresentNow &&
                    prevTime.isNotBlank() && sameBerth && plausibleRollover &&
                    !isLeaveVtConfusion(prevTime, curTime, prevLeaveVt)
                ) {
                    changed = true
                    oldTimeVal = prevXRec.optString("oldTime").trim().ifBlank { prevTime }
                    oldDateVal = prevXRec.optString("oldDateKey").trim().ifBlank { prevDate }
                    newDateVal = dateKey
                }
            }

            if (changed && oldTimeVal.isNotBlank() && isLeaveVtConfusion(oldTimeVal, curTime, "")) {
                changed = false
                oldTimeVal = ""
                oldDateVal = ""
                newDateVal = ""
                ship.put("isRescheduled", false)
                ship.put("oldTime", "")
            }

            if (changed) {
                val span = ShipRepository.resolveRescheduleDates(
                    baseDateKey = dateKey,
                    oldTime = oldTimeVal,
                    newTime = curTime,
                    explicitOldDateKey = oldDateVal,
                    explicitNewDateKey = newDateVal
                )
                ship.put("isRescheduled", true)
                if (oldTimeVal.isNotBlank()) ship.put("oldTime", oldTimeVal)
                ship.put("oldDateKey", span.oldDateKey)
                ship.put("newDateKey", span.newDateKey)
                ship.put("isCrossDay", span.isCrossDay)

                if (!isMultiTripSameDay) {
                    val rec = JSONObject().apply {
                        put("lastDateKey", dateKey)
                        put("lastTime", curTime)
                        put("leaveVtTime", curLeaveVt)
                        put("route", curRoute)
                        put("oldTime", oldTimeVal)
                        put("oldDateKey", span.oldDateKey)
                        put("newDateKey", span.newDateKey)
                        put("changed", true)
                    }
                    newHist.put(dayKey, rec)
                    newHist.put(xdayKey, JSONObject(rec.toString()))
                }
            } else if (!isMultiTripSameDay) {
                val rec = JSONObject().apply {
                    put("lastDateKey", dateKey)
                    put("lastTime", curTime)
                    put("leaveVtTime", curLeaveVt)
                    put("route", curRoute)
                    put("oldTime", "")
                    put("oldDateKey", dateKey)
                    put("newDateKey", dateKey)
                    put("changed", false)
                }
                newHist.put(dayKey, rec)
                if (!presentDayKeys.contains("$todayKey|$type|$canon") || dateKey == todayKey) {
                    newHist.put(xdayKey, JSONObject(rec.toString()))
                }
            }
        }

        val newHistStr = newHist.toString()
        if (newHistStr != lastSavedHistStr) {
            prefs.edit().putString(K_TIME_HIST, newHistStr).apply()
            lastSavedHistStr = newHistStr
        }
    }

    private fun triggerSync(forceRefreshTomorrow: Boolean = false) {
        if (isSyncing) return
        destroyHiddenScraper()
        currentTodayKey = ShipRepository.getVnDateKey(0)
        val todayKeySnap = currentTodayKey
        val tomKeySnap = ShipRepository.getVnDateKey(1)
        if (selectedDateKey != todayKeySnap && selectedDateKey != tomKeySnap) {
            selectedDateKey = todayKeySnap
        }

        val mySyncToken = ++syncSessionToken
        isSyncing = true
        isSyncingTomorrow = false
        updateSyncButtonAppearance(SYNC_LOADING)
        val repo = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_REPO, DEFAULT_REPO) ?: DEFAULT_REPO

        // Snapshot existing cached Tomorrow ships so Today's instant Phase-1 render never flickers Tomorrow to (0)
        val cachedTomorrowSnapshot = cachedShips
            .filter { it.optString("dateKey") == tomKeySnap }
            .map { JSONObject(it.toString()) }

        // Battery-friendly throttled hot-rule check (max once every 30 min automatically)
        if (ParserConfig.shouldAutoRefresh(this)) {
            scope.launch(Dispatchers.IO) {
                val ruleRes = ParserConfig.refreshFromRemote(this@MainActivity, repo)
                mainHandler.post {
                    if (!isActivityAlive()) return@post
                    refreshAnnouncementBanner()
                    if (ruleRes.updated) {
                        Toast.makeText(
                            this@MainActivity,
                            "Đã cập nhật bộ lọc mới (${ruleRes.version})",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }

        scope.launch(Dispatchers.IO) {
            // ===== PHASE 1: PRIORITY TODAY SYNC (1 fast HTTP GET -> render Today immediately!) =====
            val bundle = try {
                ShipRepository.fetchTodayPriority(todayKeySnap, tomKeySnap)
            } catch (e: Throwable) {
                ShipRepository.TodaySyncBundle(
                    todayKey = todayKeySnap,
                    tomorrowKey = tomKeySnap,
                    todayShips = emptyList(),
                    earlyTomorrowShips = emptyList(),
                    pageConfirmedTomorrow = false,
                    activeUrl = ShipRepository.URL_CANGVU,
                    activeHtml = "",
                    activeDoc = null,
                    errorMessage = e.message ?: "Lỗi kết nối mạng"
                )
            }

            val phase1Tomorrow = if (bundle.pageConfirmedTomorrow && bundle.earlyTomorrowShips.isNotEmpty()) {
                bundle.earlyTomorrowShips
            } else {
                cachedTomorrowSnapshot
            }
            val phase1Payload = ShipRepository.buildSyncPayload(
                todayKey = todayKeySnap,
                tomorrowKey = tomKeySnap,
                shipsList = bundle.todayShips + phase1Tomorrow,
                errorMessage = bundle.errorMessage
            )
            runCatching { applyTimeChangeTracking(phase1Payload) }

            // Always run Phase 2 so Official JSON API (getDSTau4) + HTML Tomorrow merge executes every sync cycle
            val needsPhase2Tomorrow = true

            mainHandler.post {
                if (!isActivityAlive() || syncSessionToken != mySyncToken) return@post
                lastSyncMillis = System.currentTimeMillis()
                isSyncing = false
                isSyncingTomorrow = needsPhase2Tomorrow
                applySyncResult(phase1Payload)
                scheduleNextAutoSync()

                val hasToday = bundle.todayShips.isNotEmpty()
                updateSyncButtonAppearance(if (hasToday || cachedShips.isNotEmpty()) SYNC_SUCCESS else SYNC_ERROR)

                if (!hasToday && bundle.errorMessage == null) {
                    scrapeCangVuBg(phase1Payload)
                }
            }

            // ===== PHASE 2: NON-BLOCKING TOMORROW SYNC (Official JSON API getDSTau4 + HTML ASP.NET Merge) =====
            if (needsPhase2Tomorrow && syncSessionToken == mySyncToken) {
                val tomOutcome = runCatching { ShipRepository.fetchTomorrowFromBundle(bundle) }
                    .getOrDefault(ShipRepository.TomorrowFetchOutcome(emptyList(), confirmedFromServer = false))
                if (syncSessionToken != mySyncToken) return@launch

                val mergedErr = if (bundle.todayShips.isNotEmpty() || tomOutcome.ships.isNotEmpty()) null else bundle.errorMessage
                val finalPayload = if (tomOutcome.ships.isNotEmpty() || tomOutcome.confirmedFromServer) {
                    val p2 = ShipRepository.buildSyncPayload(
                        todayKey = todayKeySnap,
                        tomorrowKey = tomKeySnap,
                        shipsList = bundle.todayShips + tomOutcome.ships,
                        errorMessage = mergedErr
                    )
                    runCatching { applyTimeChangeTracking(p2) }
                    p2
                } else {
                    null
                }

                mainHandler.post {
                    if (!isActivityAlive() || syncSessionToken != mySyncToken) return@post
                    isSyncingTomorrow = false
                    if (tomOutcome.ships.isNotEmpty()) {
                        tomorrowWebProbedDate = tomKeySnap
                        updateSyncButtonAppearance(SYNC_SUCCESS)
                    }
                    if (finalPayload != null) {
                        applySyncResult(finalPayload)
                        if (selectedDateKey == tomKeySnap && tomOutcome.ships.isNotEmpty()) {
                            ensureActiveTypeHasShipsForDate(tomKeySnap)
                            renderShips()
                        }
                    } else {
                        renderShips()
                    }
                    val gotFreshTomorrow = tomOutcome.ships.isNotEmpty() || tomOutcome.confirmedFromServer
                    val shouldProbeTom = !gotFreshTomorrow && !isProbingTomorrow && (
                        forceRefreshTomorrow ||
                            (tomorrowWebProbedDate != tomKeySnap && (selectedDateKey == tomKeySnap || ShipRepository.getVnHour() >= 11))
                        )
                    if (shouldProbeTom) {
                        probeTomorrowViaWebView(tomKeySnap)
                    }
                }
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
            purgeYesterdayFromState(persistToDisk = true)
        } else {
            stateJson.put("updatedAt", data.optString("updatedAt", ShipRepository.nowVnTime()))
            purgeYesterdayFromState(persistToDisk = true)
        }
        renderShips()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun scrapeCangVuBg(base: JSONObject) {
        if (!isActivityAlive()) return
        destroyHiddenScraper()
        val myToken = ++webProbeToken
        val baseSnapshotStr = base.toString()
        val todayKeySnap = currentTodayKey
        val tomKeySnap = ShipRepository.getVnDateKey(1)

        val wv = runCatching {
            WebView(this).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadsImagesAutomatically = false
                settings.blockNetworkImage = true
                settings.userAgentString = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36"
            }
        }.getOrNull() ?: return

        hiddenScraper = wv
        hiddenWebHost.removeAllViews()
        hiddenWebHost.addView(wv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(640)))
        var done = false

        wv.webViewClient = object : WebViewClient() {
            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(v: WebView?, h: SslErrorHandler?, e: SslError?) {
                val host = Uri.parse(e?.url ?: "").host ?: ""
                if (host.endsWith("cangvuhanghaitphcm.gov.vn")) h?.proceed() else h?.cancel()
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                if (webProbeToken == myToken) destroyHiddenScraper()
                return true
            }

            override fun onPageFinished(v: WebView?, url: String?) {
                if (done || webProbeToken != myToken || !isActivityAlive()) return
                done = true
                val r = Runnable {
                    if (webProbeToken != myToken || !isActivityAlive()) return@Runnable
                    val curWv = hiddenScraper ?: return@Runnable
                    curWv.evaluateJavascript(
                        "(function(){var t=document.querySelectorAll('table');var s='';for(var i=0;i<t.length;i++){s+=t[i].outerHTML;}return s;})()"
                    ) { raw ->
                        if (webProbeToken != myToken || !isActivityAlive()) return@evaluateJavascript
                        destroyHiddenScraper()
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                val html = runCatching { JSONArray("[$raw]").optString(0, "") }.getOrDefault("")
                                val allowed = setOf(todayKeySnap, tomKeySnap)
                                val extraCv = if (html.isNotBlank()) {
                                    ShipRepository.parseHtmlTables(html, "Cảng vụ TP.HCM", defaultDateKey = todayKeySnap)
                                        .filter { allowed.contains(it.optString("dateKey")) }
                                } else emptyList()
                                if (extraCv.isNotEmpty()) {
                                    val merged = ShipRepository.deduplicateAndSortCangVu(extraCv)
                                    val arr = JSONArray()
                                    for (shipObj in merged) arr.put(shipObj)
                                    val updated = JSONObject(baseSnapshotStr).apply {
                                        put("rawCangVuCount", extraCv.size)
                                        put("updatedAt", ShipRepository.nowVnTime())
                                        put("ships", arr)
                                    }
                                    runCatching { applyTimeChangeTracking(updated) }
                                    mainHandler.post {
                                        if (isActivityAlive()) applySyncResult(updated)
                                    }
                                }
                            }
                        }
                    }
                }
                activeProbeRunnables.add(r)
                mainHandler.postDelayed(r, 1800)
            }
        }
        runCatching { wv.loadUrl(ShipRepository.URL_CANGVU) }.onFailure { destroyHiddenScraper() }
    }

    /**
     * Crash-proof, thread-safe on-demand JS WebView probe for Tomorrow's schedule.
     * Runs ONLY when both Official JSON API and HTTP ASP.NET POST returned 0 Tomorrow ships.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun probeTomorrowViaWebView(tomorrowKey: String) {
        if (!isActivityAlive()) return
        val candidates = LinkedHashSet<String>()
        val lastActive = ShipRepository.lastCangVuActiveUrl.trim()
        if (lastActive.startsWith("http") && !lastActive.contains("kehoach.cangvuhanghaitphcm.gov.vn", ignoreCase = true)) {
            candidates.add(lastActive)
        }
        candidates.add(ShipRepository.URL_CANGVU)
        val planUrl = ShipRepository.URL_CANGVU_PLAN.trim()
        if (planUrl.startsWith("http") && !planUrl.contains("kehoach.cangvuhanghaitphcm.gov.vn", ignoreCase = true)) {
            candidates.add(planUrl)
        }
        probeTomorrowUrlsSequentially(tomorrowKey, candidates.toList(), 0, visitedIframes = HashSet())
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun probeTomorrowUrlsSequentially(
        tomorrowKey: String,
        urls: List<String>,
        urlIndex: Int,
        visitedIframes: HashSet<String>
    ) {
        if (!isActivityAlive()) {
            destroyHiddenScraper()
            return
        }
        if (urlIndex >= urls.size) {
            tomorrowWebProbedDate = tomorrowKey
            destroyHiddenScraper()
            renderShips()
            return
        }

        val targetUrl = urls[urlIndex]
        destroyHiddenScraper()
        val myToken = ++webProbeToken
        isProbingTomorrow = true
        renderShips()

        val wv = runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            val created = WebView(this).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadsImagesAutomatically = false
                settings.blockNetworkImage = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                settings.userAgentString = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            }
            cm.setAcceptThirdPartyCookies(created, true)
            created
        }.getOrNull()

        if (wv == null) {
            destroyHiddenScraper()
            renderShips()
            return
        }

        hiddenScraper = wv
        hiddenWebHost.removeAllViews()
        hiddenWebHost.addView(
            wv,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(640))
        )

        val todayKeySnap = currentTodayKey
        val todayFull = ShipRepository.formatDateFull(todayKeySnap)
        val todayDash = ShipRepository.formatDateDash(todayKeySnap)
        val todayIso = todayKeySnap
        val tomFull = ShipRepository.formatDateFull(tomorrowKey)
        val tomDash = ShipRepository.formatDateDash(tomorrowKey)
        val tomShort = ShipRepository.formatDateShort(tomorrowKey)
        val tomIso = tomorrowKey
        val tomParts = tomorrowKey.split("-")
        val tomY = tomParts.getOrElse(0) { "2026" }
        val tomM = tomParts.getOrElse(1) { "01" }.toIntOrNull() ?: 1
        val tomD = tomParts.getOrElse(2) { "01" }.toIntOrNull() ?: 1

        var initScheduled = false
        var formSubmitted = false
        var postbackCompleted = false

        fun postManaged(delayMs: Long, action: () -> Unit) {
            val r = Runnable {
                if (webProbeToken == myToken && isActivityAlive()) action()
            }
            activeProbeRunnables.add(r)
            mainHandler.postDelayed(r, delayMs)
        }

        fun moveToNextUrlDeferred() {
            // ALWAYS post asynchronously so WebView callback stack finishes before destroy()!
            mainHandler.post {
                if (webProbeToken != myToken || !isActivityAlive()) return@post
                probeTomorrowUrlsSequentially(tomorrowKey, urls, urlIndex + 1, visitedIframes)
            }
        }

        val jsSelectTomorrow = "(function(){" +
            "function applyDateToInput(el, win){" +
            "el.removeAttribute('readonly');" +
            "var cur=(el.value||'').trim();" +
            "var newVal=(el.type==='date')?'$tomIso':(cur.indexOf('$todayIso')>=0?'$tomIso':(cur.indexOf('-')>=0?'$tomDash':'$tomFull'));" +
            "el.focus();" +
            "try{var proto=win&&win.HTMLInputElement?win.HTMLInputElement.prototype:HTMLInputElement.prototype;" +
            "var desc=Object.getOwnPropertyDescriptor(proto,'value');if(desc&&desc.set)desc.set.call(el,newVal);else el.value=newVal;}catch(e0){el.value=newVal;}" +
            "el.defaultValue=newVal;" +
            "el.setAttribute('value',newVal);" +
            "try{if(win&&win.jQuery){var jq=win.jQuery(el);if(jq.datepicker){try{jq.datepicker('setDate',newVal);}catch(e1){}}jq.val(newVal).trigger('input').trigger('change');}}catch(e){}" +
            "try{if(win&&win.\$find&&el.id){var c1=win.\$find(el.id.replace(/_dateInput$/,''));if(c1&&c1.set_selectedDate)c1.set_selectedDate(new Date($tomY,${tomM - 1},$tomD));}}catch(e){}" +
            "try{if(win&&win.Sys&&win.Sys.Application){var comps=win.Sys.Application.getComponents();for(var ci=0;ci<comps.length;ci++){var cp=comps[ci];if(cp&&cp.get_element&&cp.get_element()===el&&cp.set_selectedDate){cp.set_selectedDate(new Date($tomY,${tomM - 1},$tomD));}}}}catch(e){}" +
            "el.dispatchEvent(new Event('input',{bubbles:true}));" +
            "el.dispatchEvent(new Event('change',{bubbles:true}));" +
            "el.dispatchEvent(new Event('blur',{bubbles:true}));}" +
            "function findAndSubmit(doc, win){" +
            "if(!doc) return null;" +
            "var sels=doc.querySelectorAll('select');" +
            "for(var s=0;s<sels.length;s++){var sel=sels[s];if(sel.disabled)continue;" +
            "for(var oi=0;oi<sel.options.length;oi++){var op=sel.options[oi];var ot=((op.text||'')+' '+(op.value||'')).toLowerCase();" +
            "if(ot.indexOf('$tomFull')>=0||ot.indexOf('$tomIso')>=0||ot.indexOf('$tomDash')>=0||ot.indexOf('ngày mai')>=0){" +
            "sel.selectedIndex=oi;sel.value=op.value;sel.dispatchEvent(new Event('change',{bubbles:true}));" +
            "if(typeof sel.onchange==='function'){try{sel.onchange();}catch(e){}}return 'select';}}}" +
            "var inps=doc.querySelectorAll('input[type=date],input[type=text],input:not([type])');" +
            "var bestInp=null, bestScore=0, companionInps=[];" +
            "for(var j=0;j<inps.length;j++){" +
            "var el=inps[j];" +
            "if(el.disabled) continue;" +
            "var tp=(el.type||'text').toLowerCase();" +
            "if(tp==='hidden'||tp==='submit'||tp==='button'||tp==='image'||tp==='checkbox'||tp==='radio'||tp==='password') continue;" +
            "var v=(el.value||'').trim();" +
            "var nm=((el.id||'')+' '+(el.name||'')+' '+(el.className||'')).toLowerCase();" +
            "var sc=0;" +
            "if(tp==='date') sc+=14;" +
            "if(v.indexOf('$todayFull')>=0||v.indexOf('$todayDash')>=0||v.indexOf('$todayIso')>=0||v.indexOf('$tomFull')>=0) sc+=22;" +
            "else if(/^\\d{1,2}[\\/\\-]\\d{1,2}[\\/\\-]\\d{4}$/.test(v)) sc+=16;" +
            "if(nm.indexOf('ngay')>=0||nm.indexOf('date')>=0||nm.indexOf('day')>=0||nm.indexOf('time')>=0) sc+=8;" +
            "var par=el.parentElement;" +
            "for(var p=0;p<3&&par;p++){var pt=(par.innerText||'').toLowerCase();if(pt.length<200&&(pt.indexOf('ngày:')>=0||pt.indexOf('ngày ')>=0)){sc+=8;break;}par=par.parentElement;}" +
            "if(nm.indexOf('key')>=0||nm.indexOf('searchbox')>=0||nm.indexOf('timkiem')>=0) sc-=14;" +
            "if(sc>=14) companionInps.push(el);" +
            "if(sc>bestScore){bestScore=sc;bestInp=el;}}" +
            "if(bestInp && bestScore>=6){" +
            "applyDateToInput(bestInp, win);" +
            "for(var ci2=0;ci2<companionInps.length;ci2++){if(companionInps[ci2]!==bestInp)applyDateToInput(companionInps[ci2], win);}" +
            "var bestBtn=null, bestBScore=-99;" +
            "var scope=bestInp.parentElement;" +
            "for(var up=0;up<7&&scope;up++){" +
            "var btns=scope.querySelectorAll('input[type=submit],input[type=button],button,a');" +
            "for(var k=0;k<btns.length;k++){" +
            "var b=btns[k];" +
            "var bt=((b.value||'')+' '+(b.innerText||'')+' '+(b.title||'')).trim().toLowerCase();" +
            "var bid=((b.id||'')+' '+(b.name||'')).toLowerCase();" +
            "var bsc=0;" +
            "if(bt.indexOf('tìm kiếm')>=0||bt.indexOf('tim kiem')>=0) bsc=120-up*6;" +
            "else if(bt==='tìm'||bt.indexOf('xem')>=0||bt.indexOf('lọc')>=0||bt.indexOf('tra cứu')>=0||bt.indexOf('search')>=0) bsc=80-up*6;" +
            "if(bid.indexOf('header')>=0||bid.indexOf('menu')>=0||bid.indexOf('tintuc')>=0) bsc-=90;" +
            "if(bsc>bestBScore){bestBScore=bsc;bestBtn=b;}}" +
            "if(bestBScore>=80) break;" +
            "scope=scope.parentElement;}" +
            "if(bestBtn&&bestBScore>0){bestBtn.click();return 'clicked:'+bestBScore;}" +
            "if(typeof bestInp.onchange==='function'){try{bestInp.onchange();return 'onchange';}catch(e){}}" +
            "if(bestInp.form){bestInp.form.submit();return 'form';}" +
            "return 'set_only';}" +
            "var links=doc.querySelectorAll('a,button,li,[role=tab]');" +
            "for(var i=0;i<links.length;i++){" +
            "var t=(links[i].innerText||'').trim().toLowerCase();" +
            "if(t.length>0&&t.length<40&&(t.indexOf('$tomShort')>=0||t.indexOf('$tomFull')>=0||t.indexOf('ngày mai')>=0)){links[i].click();return 'link';}}" +
            "return null;}" +
            "var r=findAndSubmit(document,window);" +
            "if(r) return r;" +
            "var ifs=document.querySelectorAll('iframe');" +
            "for(var f=0;f<ifs.length;f++){" +
            "try{var ir=findAndSubmit(ifs[f].contentDocument,ifs[f].contentWindow);if(ir) return 'if:'+ir;}catch(e){}" +
            "var src=(ifs[f].src||'').trim();" +
            "if(src&&src.indexOf('http')===0&&src.indexOf('facebook')<0&&src.indexOf('youtube')<0&&src.indexOf('google')<0){return 'nav_iframe:'+src;}}" +
            "return 'none';})()"

        // Slim DOM extractor: prioritizes explicit movement section headings (Tàu đến / rời / dời) above each schedule table
        val jsReadState = "(function(){" +
            "var kwRe=/(tàu\\s*(đến|vào|rời|ra|dời|di\\s*chuyển)|kế\\s*hoạch)/i;" +
            "function esc(s){return s.replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;');}" +
            "function readDoc(doc){" +
            "if(!doc||!doc.body) return {h:'',v:''};" +
            "var vals=[];var inps=doc.querySelectorAll('input[type=text],input[type=date],input:not([type])');" +
            "for(var i=0;i<inps.length;i++){var val=(inps[i].value||'').trim();if(val&&val.length<40)vals.push(val);}" +
            "var parts=[];var tbls=doc.querySelectorAll('table');" +
            "for(var t=0;t<tbls.length;t++){" +
            "var tb=tbls[t];if(tb.querySelector('table')) continue;" +
            "var bestKwH='', fallbackH='', cur=tb;" +
            "for(var up=0;up<4&&cur&&!bestKwH;up++){" +
            "var prev=cur.previousElementSibling;var st=0;" +
            "while(prev&&st<8){" +
            "if(!prev.querySelector('table')){" +
            "var pt=(prev.innerText||'').trim();" +
            "if(pt&&pt.length>=4&&pt.length<180){" +
            "if(kwRe.test(pt)){bestKwH=pt;break;}" +
            "if(!fallbackH)fallbackH=pt;}}" +
            "prev=prev.previousElementSibling;st++;}" +
            "cur=cur.parentElement;}" +
            "var chosenH=bestKwH||fallbackH;" +
            "if(chosenH){parts.push('<h3>'+esc(chosenH)+'</h3>');}" +
            "parts.push(tb.outerHTML);}" +
            "var hOut=parts.join('\\n');if(hOut.length>350000)hOut=hOut.substring(0,350000);" +
            "return {h:hOut,v:vals.join('|')};}" +
            "var main=readDoc(document);" +
            "var allH=main.h; var allV=main.v;" +
            "var ifs=document.querySelectorAll('iframe');" +
            "for(var f=0;f<ifs.length;f++){try{var ir=readDoc(ifs[f].contentDocument);if(ir.h)allH+='\\n'+ir.h;if(ir.v)allV+='|'+ir.v;}catch(e){}}" +
            "return JSON.stringify({html:allH,vals:allV});})()"

        fun inspectWebView(isFinalAttempt: Boolean) {
            if (webProbeToken != myToken || !isActivityAlive()) return
            val curWv = hiddenScraper ?: return
            // Snapshot immutable copies on UI thread BEFORE jumping to Dispatchers.IO!
            val shipsSnapshot = cachedShips.map { JSONObject(it.toString()) }

            curWv.evaluateJavascript(jsReadState) { raw ->
                if (webProbeToken != myToken || !isActivityAlive()) return@evaluateJavascript
                scope.launch(Dispatchers.IO) {
                    try {
                        val jsonStr = runCatching { JSONArray("[$raw]").optString(0, "") }.getOrDefault("")
                        val payload = runCatching { JSONObject(jsonStr) }.getOrNull()
                        val html = payload?.optString("html", "") ?: ""

                        val tomParsed = if (html.isNotBlank()) {
                            ShipRepository.parseHtmlTables(
                                "<html><body>$html</body></html>",
                                "Cảng vụ TP.HCM",
                                defaultDateKey = tomorrowKey,
                                preferDefaultDate = true
                            ).filter { it.optString("dateKey") == tomorrowKey }
                        } else emptyList()

                        // Compare STRICTLY against Today's Cảng vụ-only ships
                        val todayCvSigs = shipsSnapshot
                            .filter { it.optString("dateKey") == todayKeySnap && it.optBoolean("fromCangVu", false) }
                            .map { "${it.optString("canonKey")}|${it.optString("type")}|${it.optString("time")}" }
                            .toSet()
                        val overlap = tomParsed.count {
                            todayCvSigs.contains("${it.optString("canonKey")}|${it.optString("type")}|${it.optString("time")}")
                        }
                        val overlapRatio = if (tomParsed.isEmpty()) 1.0 else overlap.toDouble() / tomParsed.size.toDouble()
                        val htmlConfirmed = html.contains(tomFull) || html.contains(tomIso) || html.contains(tomDash)
                        val hasTodayBaseline = todayCvSigs.isNotEmpty()
                        val isGenuine = tomParsed.isNotEmpty() && (
                            (hasTodayBaseline && overlapRatio < 0.55) ||
                                (postbackCompleted && (!hasTodayBaseline || overlapRatio < 0.72)) ||
                                (htmlConfirmed && (!hasTodayBaseline || overlapRatio < 0.80))
                            )

                        if (isGenuine) {
                            val existingToday = shipsSnapshot.filter {
                                it.optString("dateKey") == todayKeySnap
                            }
                            val existingTom = shipsSnapshot.filter {
                                it.optString("dateKey") == tomorrowKey
                            }
                            val mergedTom = ShipRepository.mergeHtmlAndApiShips(tomParsed, existingTom)
                            val updatedState = ShipRepository.buildSyncPayload(
                                todayKey = todayKeySnap,
                                tomorrowKey = tomorrowKey,
                                shipsList = existingToday + mergedTom,
                                errorMessage = null
                            )
                            runCatching { applyTimeChangeTracking(updatedState) }
                            mainHandler.post {
                                if (webProbeToken != myToken || !isActivityAlive()) return@post
                                tomorrowWebProbedDate = tomorrowKey
                                destroyHiddenScraper()
                                applySyncResult(updatedState)
                                updateSyncButtonAppearance(SYNC_SUCCESS)
                                if (selectedDateKey == tomorrowKey) {
                                    ensureActiveTypeHasShipsForDate(tomorrowKey)
                                    renderShips()
                                }
                            }
                        } else if (isFinalAttempt) {
                            moveToNextUrlDeferred()
                        }
                    } catch (_: Throwable) {
                        if (isFinalAttempt) moveToNextUrlDeferred()
                    }
                }
            }
        }

        wv.webViewClient = object : WebViewClient() {
            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(v: WebView?, h: SslErrorHandler?, e: SslError?) {
                val host = Uri.parse(e?.url ?: "").host ?: ""
                if (host.endsWith("cangvuhanghaitphcm.gov.vn")) h?.proceed() else h?.cancel()
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                // Prevent Android OS from killing the app if Chromium renderer crashes or is evicted!
                if (webProbeToken == myToken) moveToNextUrlDeferred()
                return true
            }

            override fun onPageFinished(v: WebView?, url: String?) {
                if (webProbeToken != myToken || !isActivityAlive()) return
                if (!formSubmitted) {
                    if (initScheduled) return
                    initScheduled = true
                    postManaged(650) {
                        val curWv = hiddenScraper ?: return@postManaged
                        curWv.evaluateJavascript(jsSelectTomorrow) { rawRes ->
                            if (webProbeToken != myToken || !isActivityAlive()) return@evaluateJavascript
                            val resStr = runCatching { JSONArray("[$rawRes]").optString(0, "") }.getOrDefault("")
                            if (resStr.startsWith("nav_iframe:")) {
                                val iframeUrl = resStr.removePrefix("nav_iframe:").trim()
                                if (iframeUrl.startsWith("http") && visitedIframes.add(iframeUrl)) {
                                    initScheduled = false
                                    formSubmitted = false
                                    cancelActiveProbeRunnables()
                                    mainHandler.post {
                                        if (webProbeToken == myToken && isActivityAlive()) {
                                            runCatching { curWv.loadUrl(iframeUrl) }.onFailure { moveToNextUrlDeferred() }
                                        }
                                    }
                                    return@evaluateJavascript
                                }
                            }
                            if (resStr == "none" || resStr.isEmpty()) {
                                moveToNextUrlDeferred()
                                return@evaluateJavascript
                            }
                            formSubmitted = true
                            postManaged(2200) { inspectWebView(isFinalAttempt = false) }
                            postManaged(4500) { inspectWebView(isFinalAttempt = false) }
                            postManaged(7500) { inspectWebView(isFinalAttempt = true) }
                        }
                    }
                } else {
                    postbackCompleted = true
                    postManaged(550) { inspectWebView(isFinalAttempt = false) }
                    postManaged(1800) { inspectWebView(isFinalAttempt = true) }
                }
            }
        }
        // Safety hard timeout so a hung WebView can NEVER linger or burn battery
        postManaged(11000) { moveToNextUrlDeferred() }
        runCatching { wv.loadUrl(targetUrl) }.onFailure { moveToNextUrlDeferred() }
    }

    private fun ensureActiveTypeHasShipsForDate(dateKey: String) {
        val forDate = cachedShips.filter { it.optString("dateKey") == dateKey }
        if (forDate.isEmpty()) return
        if (forDate.any { it.optString("type") == activeType }) return
        val fallbackType = listOf("in", "out", "move").firstOrNull { t -> forDate.any { it.optString("type") == t } }
        if (fallbackType != null && fallbackType != activeType) {
            activeType = fallbackType
            updateStatStyles()
        }
    }

    private fun updateDateTabs(allShips: List<JSONObject>) {
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)

        val todayCount = allShips.count { it.optString("dateKey") == todayKey }
        val tomorrowCount = allShips.count { it.optString("dateKey") == tomorrowKey }

        btnToday.text = "Hôm nay ${ShipRepository.formatDateShort(todayKey)} ($todayCount)"
        val loadingTom = isSyncingTomorrow || isProbingTomorrow
        btnTomorrow.text = when {
            loadingTom && tomorrowCount == 0 -> "Ngày mai ${ShipRepository.formatDateShort(tomorrowKey)} (⟳)"
            loadingTom -> "Ngày mai ${ShipRepository.formatDateShort(tomorrowKey)} ($tomorrowCount ⟳)"
            else -> "Ngày mai ${ShipRepository.formatDateShort(tomorrowKey)} ($tomorrowCount)"
        }

        val isToday = selectedDateKey == todayKey
        btnToday.background = bgBox(if (isToday) colBlueBtn else colCard, if (isToday) colAccent else colBorder, if (isToday) 2 else 1, 10)
        btnToday.setTextColor(if (isToday) Color.WHITE else colText)

        btnTomorrow.background = bgBox(if (!isToday) colBlueBtn else colCard, if (!isToday) colAccent else colBorder, if (!isToday) 2 else 1, 10)
        btnTomorrow.setTextColor(if (!isToday) Color.WHITE else colText)
    }

    private fun renderShips() {
        updateDateTabs(cachedShips)

        val byDate = cachedShips.filter { it.optString("dateKey") == selectedDateKey }
        statNums["in"]?.text = byDate.count { it.optString("type") == "in" }.toString()
        statNums["out"]?.text = byDate.count { it.optString("type") == "out" }.toString()
        statNums["move"]?.text = byDate.count { it.optString("type") == "move" }.toString()

        updatedTv.text = "Cập nhật: " + stateJson.optString("updatedAt", "--").ifBlank { "--" }
        sourceStatsTv.text = "Cảng vụ: ${byDate.size} lượt"

        val byType = byDate.filter { it.optString("type") == activeType }
        val reschedCount = byType.count { !it.optBoolean("isCancelled", false) && it.optBoolean("isRescheduled", false) }
        val cancelCount = byType.count { it.optBoolean("isCancelled", false) }
        if (reschedCount > 0 || cancelCount > 0) {
            filterChips["all"]?.text = "Tất cả (${byType.size})"
            filterChips["rescheduled"]?.apply {
                text = "🟡 Đổi giờ ($reschedCount)"
                visibility = if (reschedCount > 0) View.VISIBLE else View.GONE
            }
            filterChips["cancelled"]?.apply {
                text = "🔴 Đã hủy ($cancelCount)"
                visibility = if (cancelCount > 0) View.VISIBLE else View.GONE
            }
            if ((statusFilter == "rescheduled" && reschedCount == 0) || (statusFilter == "cancelled" && cancelCount == 0)) {
                statusFilter = "all"
                updateStatusChipStyles()
            }
            filterChipRow.visibility = View.VISIBLE
        } else {
            if (statusFilter != "all") {
                statusFilter = "all"
                updateStatusChipStyles()
            }
            filterChipRow.visibility = View.GONE
        }

        val qClean = searchQueryNorm.trim()
        val qCompact = qClean.replace(" ", "").replace("-", "")
        val matched = byType.filter { s ->
            when (statusFilter) {
                "rescheduled" -> if (s.optBoolean("isCancelled", false) || !s.optBoolean("isRescheduled", false)) return@filter false
                "cancelled" -> if (!s.optBoolean("isCancelled", false)) return@filter false
            }
            if (qClean.isEmpty()) return@filter true
            val nameNorm = nameIndexMap[s] ?: ShipRepository.stripVietnameseDiacritics(s.optString("name")).trim()
            val nameCompact = nameCompactMap[s] ?: nameNorm.replace(" ", "").replace("-", "")
            if (qClean.length == 1) {
                nameNorm.startsWith(qClean)
            } else {
                nameNorm.contains(qClean) || (qCompact.length >= 2 && nameCompact.contains(qCompact))
            }
        }
        val filtered = if (qClean.length >= 2) {
            val baseSorted = ShipRepository.sortShipsAZ(matched)
            val prefixList = mutableListOf<JSONObject>()
            val wordPrefixList = mutableListOf<JSONObject>()
            val otherList = mutableListOf<JSONObject>()
            for (s in baseSorted) {
                val n = nameIndexMap[s] ?: ShipRepository.stripVietnameseDiacritics(s.optString("name")).trim()
                when {
                    n.startsWith(qClean) -> prefixList.add(s)
                    n.split(" ").any { it.startsWith(qClean) } -> wordPrefixList.add(s)
                    else -> otherList.add(s)
                }
            }
            prefixList + wordPrefixList + otherList
        } else {
            ShipRepository.sortShipsAZ(matched)
        }

        shipAdapter.updateItems(filtered)
        if (filtered.isEmpty()) {
            val dayName = if (selectedDateKey == currentTodayKey) {
                "Hôm nay (${ShipRepository.formatDateShort(selectedDateKey)})"
            } else {
                "Ngày mai (${ShipRepository.formatDateShort(selectedDateKey)})"
            }
            val activeTypeLabel = when (activeType) {
                "out" -> "Rời cảng"
                "move" -> "Dời cảng"
                else -> "Cập cảng"
            }
            emptyTv.text = when {
                isSyncing || (selectedDateKey != currentTodayKey && (isSyncingTomorrow || isProbingTomorrow)) ->
                    "Đang tải lịch tàu $dayName..."
                searchQueryNorm.isNotBlank() ->
                    "Không tìm thấy tên tàu phù hợp."
                byDate.isNotEmpty() ->
                    "Chưa có tàu $activeTypeLabel cho $dayName."
                selectedDateKey != currentTodayKey ->
                    "Chưa có dữ liệu lịch tàu từ Cảng vụ cho $dayName.\nNhấn Đồng bộ để kiểm tra lại."
                else ->
                    "Chưa có lượt tàu cho $dayName.\nNhấn Đồng bộ để kiểm tra lại."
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
        val etaTv: TextView,
        val rescheduleTv: TextView,
        val routeTv: TextView,
        val specTv: TextView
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
                val etaTv = TextView(this@MainActivity).apply {
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(9), dp(3), dp(9), dp(3))
                }
                top.addView(nameTv)
                top.addView(etaTv)
                inner.addView(top)

                val rescheduleTv = TextView(this@MainActivity).apply {
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, dp(4), 0, 0)
                    visibility = View.GONE
                }
                inner.addView(rescheduleTv)

                val routeTv = TextView(this@MainActivity).apply {
                    textSize = 12.5f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(5) }
                }
                inner.addView(routeTv)

                val specTv = TextView(this@MainActivity).apply {
                    textSize = 11.5f
                    setPadding(0, dp(4), 0, 0)
                }
                inner.addView(specTv)
                outer.addView(stripe)
                outer.addView(inner)

                holder = ShipViewHolder(outer, stripe, nameTv, etaTv, rescheduleTv, routeTv, specTv)
                outer.tag = holder
                view = outer
            } else {
                view = convertView
                holder = convertView.tag as ShipViewHolder
            }

            val ship = items[position]
            val type = ship.optString("type", "in")
            val isCancelled = ship.optBoolean("isCancelled", false)
            val isRescheduled = !isCancelled && ship.optBoolean("isRescheduled", false)
            val timeStr = ship.optString("time").trim()
            val oldTime = ship.optString("oldTime").trim()
            val baseDateKey = ship.optString("dateKey", selectedDateKey)

            val span = if (isRescheduled && oldTime.isNotBlank() && timeStr.isNotBlank()) {
                ShipRepository.resolveRescheduleDates(
                    baseDateKey = baseDateKey,
                    oldTime = oldTime,
                    newTime = timeStr,
                    explicitOldDateKey = ship.optString("oldDateKey"),
                    explicitNewDateKey = ship.optString("newDateKey")
                )
            } else {
                ShipRepository.RescheduleSpan(baseDateKey, baseDateKey, false)
            }
            val isCrossDay = isRescheduled && span.isCrossDay

            val normalCol = when (type) {
                "out" -> colOut
                "move" -> colMove
                else -> colIn
            }
            val statusColor = when {
                isCancelled -> colRed
                isRescheduled -> colYellow
                else -> normalCol
            }

            val etaLabel = when {
                isCancelled -> if (timeStr.isNotBlank()) "HỦY • $timeStr" else "HỦY"
                isCrossDay && timeStr.isNotBlank() -> "ETA $timeStr (${ShipRepository.formatDateShort(span.newDateKey)})"
                timeStr.isNotBlank() -> "ETA $timeStr"
                else -> "ETA --:--"
            }

            val cardBg = (holder.outer.background as? GradientDrawable) ?: bgBox(colCard, colBorder, 1, 13).also {
                holder.outer.background = it
            }
            cardBg.setColor(colCard)
            cardBg.setStroke(dp(1), when { isCancelled -> colRed; isRescheduled -> colYellow; else -> colBorder })

            val stripeBg = (holder.stripe.background as? GradientDrawable) ?: bgBox(statusColor, radiusDp = 4).also {
                holder.stripe.background = it
            }
            stripeBg.setColor(statusColor)

            holder.nameTv.text = ship.optString("name", "Không rõ")
            holder.nameTv.setTextColor(if (isCancelled) colRed else colText)
            holder.nameTv.paintFlags = if (isCancelled) {
                holder.nameTv.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                holder.nameTv.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }

            holder.etaTv.text = etaLabel
            holder.etaTv.setTextColor(statusColor)
            val etaBg = (holder.etaTv.background as? GradientDrawable) ?: bgBox(Color.TRANSPARENT, radiusDp = 16).also {
                holder.etaTv.background = it
            }
            etaBg.setColor(Color.argb(42, Color.red(statusColor), Color.green(statusColor), Color.blue(statusColor)))

            // Display yellow before/after time & date for ALL rescheduled vessels (both same-day & cross-day!)
            if (isRescheduled) {
                val oldDShort = ShipRepository.formatDateShort(span.oldDateKey)
                val newDShort = ShipRepository.formatDateShort(span.newDateKey)
                holder.rescheduleTv.text = when {
                    oldTime.isNotBlank() && timeStr.isNotBlank() ->
                        "⏱ $oldTime $oldDShort - $timeStr $newDShort"
                    timeStr.isNotBlank() ->
                        "⏱ Đổi giờ → $timeStr $newDShort"
                    else ->
                        "⏱ Đã đổi giờ"
                }
                holder.rescheduleTv.setTextColor(colYellow)
                holder.rescheduleTv.visibility = View.VISIBLE
            } else {
                holder.rescheduleTv.visibility = View.GONE
            }

            val route = ship.optString("route").trim()
            val spec = ship.optString("spec").trim()

            if (route.isBlank()) {
                holder.routeTv.visibility = View.GONE
            } else {
                val actionTag = when (type) {
                    "out" -> "Rời"
                    "move" -> "Dời"
                    else -> "Cập"
                }
                val routeAccent = if (isCancelled) colRed else normalCol
                val routeTextCol = routeHighlightColor(type, isCancelled)
                val routeBg = (holder.routeTv.background as? GradientDrawable) ?: bgBox(Color.TRANSPARENT, radiusDp = 7).also {
                    holder.routeTv.background = it
                }
                routeBg.setColor(Color.argb(if (isLight) 20 else 28, Color.red(routeAccent), Color.green(routeAccent), Color.blue(routeAccent)))
                routeBg.setStroke(dp(1), Color.argb(if (isLight) 80 else 95, Color.red(routeAccent), Color.green(routeAccent), Color.blue(routeAccent)))
                holder.routeTv.text = "⚓ $actionTag: $route"
                holder.routeTv.setTextColor(routeTextCol)
                holder.routeTv.visibility = View.VISIBLE
            }

            val channel = ship.optString("channel").trim()
            val agency = ship.optString("agency").trim()
            val leaveVt = if (type == "in") resolveLeaveVtTimeForShip(ship) else ""
            val subLines = mutableListOf<String>()
            if (spec.isNotBlank()) subLines.add("📏 $spec")
            val extraParts = mutableListOf<String>()
            if (leaveVt.isNotBlank() && leaveVt != timeStr) extraParts.add("Rời VT: $leaveVt")
            if (channel.isNotBlank()) extraParts.add("🌊 $channel")
            if (agency.isNotBlank()) extraParts.add("ĐL: $agency")
            if (extraParts.isNotEmpty()) subLines.add(extraParts.joinToString(" • "))

            if (subLines.isEmpty()) {
                holder.specTv.visibility = View.GONE
            } else {
                holder.specTv.text = subLines.joinToString("\n")
                holder.specTv.setLineSpacing(dp(2).toFloat(), 1f)
                holder.specTv.setTextColor(colMuted)
                holder.specTv.visibility = View.VISIBLE
            }
            return view
        }
    }

    private fun makeDialogSectionCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = bgBox(colCardAlt, colBorder, 1, 12)
        }
    }

    private fun makeMetricTile(label: String, value: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(6), dp(8), dp(6), dp(8))
            background = bgBox(colCardAlt, colBorder, 1, 10)
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 10.5f
                setTextColor(colMuted)
            })
            addView(TextView(this@MainActivity).apply {
                text = value
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(colText)
                setPadding(0, dp(2), 0, 0)
            })
        }
    }

    /**
     * Redesigned modern Vessel Detail Modal (theme-synced card, ETA badge, metric tiles, route box, structured 2-col table).
     */
    private fun showDetailDialog(ship: JSONObject) {
        val name = ship.optString("name", "Chi tiết tàu")
        val type = ship.optString("type", "in")
        val baseDateKey = ship.optString("dateKey", selectedDateKey)
        val dateStr = ship.optString("dateDisplay", ShipRepository.formatDateFull(baseDateKey))
        val timeStr = ship.optString("time").trim()
        val oldTime = ship.optString("oldTime").trim()
        val route = ship.optString("route").trim()
        val loa = ship.optString("loa").trim()
        val draft = ship.optString("draft").trim()
        val dwt = ship.optString("dwt").trim()
        val grt = ship.optString("grt").trim()
        val isCancelled = ship.optBoolean("isCancelled", false)
        val isRescheduled = !isCancelled && ship.optBoolean("isRescheduled", false)

        val span = if (isRescheduled && oldTime.isNotBlank() && timeStr.isNotBlank()) {
            ShipRepository.resolveRescheduleDates(
                baseDateKey = baseDateKey,
                oldTime = oldTime,
                newTime = timeStr,
                explicitOldDateKey = ship.optString("oldDateKey"),
                explicitNewDateKey = ship.optString("newDateKey")
            )
        } else {
            ShipRepository.RescheduleSpan(baseDateKey, baseDateKey, false)
        }
        val isCrossDay = isRescheduled && span.isCrossDay
        val oldDateFull = ShipRepository.formatDateFull(span.oldDateKey)
        val newDateFull = ShipRepository.formatDateFull(span.newDateKey)
        val newDateShort = ShipRepository.formatDateShort(span.newDateKey)

        val typeColor = when (type) { "out" -> colOut; "move" -> colMove; else -> colIn }
        val typeText = when (type) { "out" -> "Rời cảng"; "move" -> "Dời cảng"; else -> "Cập cảng" }
        val statusColor = when {
            isCancelled -> colRed
            isRescheduled -> colYellow
            else -> typeColor
        }
        val etaBadgeText = when {
            isCancelled -> if (timeStr.isNotBlank()) "HỦY • $timeStr" else "ĐÃ HỦY"
            isCrossDay && timeStr.isNotBlank() -> "ĐỔI GIỜ • $timeStr ($newDateShort)"
            isRescheduled -> if (timeStr.isNotBlank()) "ĐỔI GIỜ • $timeStr" else "ĐỔI GIỜ"
            timeStr.isNotBlank() -> "ETA $timeStr"
            else -> "ETA --:--"
        }

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(14))
            background = bgBox(colCard, when { isCancelled -> colRed; isRescheduled -> colYellow; else -> colBorder }, 1, 18)
        }
        scroll.addView(root)

        // 1. Header: Vessel Name + ETA/Status Badge
        val hdrRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val nameTv = TextView(this).apply {
            text = name
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (isCancelled) colRed else colText)
            if (isCancelled) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) }
        }
        val statusBadge = TextView(this).apply {
            text = etaBadgeText
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(statusColor)
            background = bgBox(
                Color.argb(42, Color.red(statusColor), Color.green(statusColor), Color.blue(statusColor)),
                radiusDp = 14
            )
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        hdrRow.addView(nameTv)
        hdrRow.addView(statusBadge)
        root.addView(hdrRow, mlp(6))

        // 2. Subtitle Pills: Movement Type + Date (+ Old -> New time if rescheduled)
        val subRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val typePill = TextView(this).apply {
            text = typeText
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(typeColor)
            background = bgBox(
                Color.argb(30, Color.red(typeColor), Color.green(typeColor), Color.blue(typeColor)),
                radiusDp = 8
            )
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }
        val dateTv = TextView(this).apply {
            text = if (isCrossDay) "📅 $oldDateFull - $newDateFull" else "📅 $dateStr"
            textSize = 12f
            setTextColor(colMuted)
            setPadding(dp(8), 0, 0, 0)
        }
        subRow.addView(typePill)
        subRow.addView(dateTv)
        root.addView(subRow, mlp(if (isRescheduled) 10 else 12))

        // Highlighted Yellow Reschedule Card for ALL rescheduled vessels (same-day & cross-day)
        if (isRescheduled) {
            val reschedCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = bgBox(
                    Color.argb(if (isLight) 28 else 38, Color.red(colYellow), Color.green(colYellow), Color.blue(colYellow)),
                    colYellow,
                    1,
                    12
                )
            }
            reschedCard.addView(TextView(this).apply {
                text = if (isCrossDay) {
                    "⏱ Đổi giờ qua ngày (Trước đổi - Sau đổi)"
                } else {
                    "⏱ Thông tin đổi giờ (Trước đổi - Sau đổi)"
                }
                textSize = 11f
                setTextColor(colYellow)
            })
            reschedCard.addView(TextView(this).apply {
                text = when {
                    oldTime.isNotBlank() && timeStr.isNotBlank() ->
                        "$oldTime $oldDateFull - $timeStr $newDateFull"
                    timeStr.isNotBlank() ->
                        "Đổi giờ → $timeStr $newDateFull"
                    else ->
                        "Tàu đã điều chỉnh giờ"
                }
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(colYellow)
                setPadding(0, dp(3), 0, 0)
            })
            root.addView(reschedCard, mlp(10))
        }

        // 3. Technical Dimension Tiles (Dài / Mớn / DWT / GRT)
        val metrics = mutableListOf<Pair<String, String>>()
        if (loa.isNotBlank()) metrics.add("Chiều dài" to "${loa}m")
        if (draft.isNotBlank()) metrics.add("Mớn nước" to "${draft}m")
        if (dwt.isNotBlank()) metrics.add("DWT" to dwt)
        if (grt.isNotBlank()) metrics.add("GRT" to grt)

        if (metrics.isNotEmpty()) {
            val metricsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((idx, pair) in metrics.withIndex()) {
                val tile = makeMetricTile(pair.first, pair.second)
                val lp = LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (idx > 0) leftMargin = dp(6)
                }
                metricsRow.addView(tile, lp)
            }
            root.addView(metricsRow, mlp(10))
        }

        // 4. Route Highlight Card (accent-tinted to match Cập / Rời / Dời)
        if (route.isNotBlank()) {
            val routeAccent = if (isCancelled) colRed else typeColor
            val routeTextCol = routeHighlightColor(type, isCancelled)
            val routeTitle = when (type) {
                "out" -> "⚓ Cảng rời bến"
                "move" -> "⚓ Tuyến dời cảng"
                else -> "⚓ Cảng cập bến"
            }
            val routeCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = bgBox(
                    Color.argb(if (isLight) 20 else 28, Color.red(routeAccent), Color.green(routeAccent), Color.blue(routeAccent)),
                    Color.argb(if (isLight) 105 else 120, Color.red(routeAccent), Color.green(routeAccent), Color.blue(routeAccent)),
                    1,
                    12
                )
            }
            routeCard.addView(TextView(this).apply {
                text = routeTitle
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(routeAccent)
            })
            routeCard.addView(TextView(this).apply {
                text = route
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(routeTextCol)
                setPadding(0, dp(3), 0, 0)
            })
            root.addView(routeCard, mlp(10))
        }

        // 5. Structured 2-Column Details Table (filters out STT & redundant raw columns)
        val copyTimeSummary = when {
            isCancelled -> if (timeStr.isNotBlank()) "ĐÃ HỦY ($timeStr)" else "ĐÃ HỦY"
            isCrossDay && oldTime.isNotBlank() && timeStr.isNotBlank() -> "Đổi giờ: $oldTime $oldDateFull - $timeStr $newDateFull"
            isRescheduled && oldTime.isNotBlank() && timeStr.isNotBlank() -> "Đổi giờ: $oldTime $oldDateFull - $timeStr $newDateFull"
            timeStr.isNotBlank() -> "ETA $timeStr"
            else -> dateStr
        }
        val copyLines = mutableListOf("🚢 $name ($typeText • $copyTimeSummary)")
        if (route.isNotBlank()) copyLines.add("- Cầu bến: $route")
        if (ship.optString("spec").isNotBlank()) copyLines.add("- Thông số: ${ship.optString("spec")}")

        val details = ship.optJSONObject("details") ?: JSONObject()
        val displayRows = mutableListOf<Pair<String, String>>()
        val sourceLabel = ship.optString("source", "Cảng vụ TP.HCM").ifBlank { "Cảng vụ TP.HCM" }
        if (sourceLabel.isNotBlank()) {
            displayRows.add("Nguồn dữ liệu" to sourceLabel)
        }
        val skipKeys = setOf("stt", "tt", "no", "no.", "n.", "n", "tên tàu", "tàu vào cảng", "tàu rời cảng", "tàu dời tại cảng")

        val keys = details.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = details.optString(k).trim()
            if (v.isBlank()) continue
            val kLow = k.lowercase(Locale("vi", "VN")).trim()
            if (skipKeys.contains(kLow)) continue
            if (v.equals(name, ignoreCase = true)) continue
            displayRows.add(k to v)
            copyLines.add("- $k: $v")
        }

        if (displayRows.isNotEmpty()) {
            val tableCard = makeDialogSectionCard()
            tableCard.addView(TextView(this).apply {
                text = "Thông tin chi tiết"
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(colText)
                setPadding(0, 0, 0, dp(6))
            })

            for ((idx, pair) in displayRows.withIndex()) {
                if (idx > 0) {
                    tableCard.addView(View(this).apply {
                        setBackgroundColor(Color.argb(90, Color.red(colBorder), Color.green(colBorder), Color.blue(colBorder)))
                        layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
                            topMargin = dp(5); bottomMargin = dp(5)
                        }
                    })
                }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val kTv = TextView(this).apply {
                    text = pair.first
                    textSize = 12f
                    setTextColor(colMuted)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 0.9f).apply { rightMargin = dp(8) }
                }
                val vTv = TextView(this).apply {
                    text = pair.second
                    textSize = 12.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(colText)
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1.3f)
                }
                row.addView(kTv)
                row.addView(vTv)
                tableCard.addView(row)
            }
            root.addView(tableCard, mlp(12))
        }

        // 6. VesselFinder Direct AIS Lookup Button + Copy/Close Actions
        val cleanVfName = ShipRepository.cleanVesselNameForSearch(name)
        val vfUrl = "https://www.vesselfinder.com/?name=${Uri.encode(cleanVfName)}"
        if (cleanVfName.isNotBlank()) {
            val vfBtn = Button(this).apply {
                text = "🧭 Định vị $cleanVfName trên VesselFinder"
                isAllCaps = false
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (isLight) colBlueBtn else colAccent)
                background = bgBox(
                    Color.argb(if (isLight) 20 else 32, 56, 189, 248),
                    colAccent,
                    1,
                    10
                )
                minHeight = 0; minimumHeight = dp(38)
                layoutParams = LinearLayout.LayoutParams(-1, dp(38)).apply { bottomMargin = dp(8) }
                setOnClickListener { openUrl(vfUrl) }
            }
            root.addView(vfBtn)
        }

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val copyBtn = Button(this).apply {
            text = "📋 Sao chép Zalo"
            isAllCaps = false
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = bgBox(colBlueBtn, radiusDp = 10)
            minHeight = 0; minimumHeight = dp(38)
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1.3f).apply { rightMargin = dp(6) }
        }
        val closeBtn = Button(this).apply {
            text = "Đóng"
            isAllCaps = false
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colText)
            background = bgBox(colCardAlt, colBorder, 1, 10)
            minHeight = 0; minimumHeight = dp(38)
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 0.8f).apply { leftMargin = dp(4) }
        }
        btnRow.addView(copyBtn)
        btnRow.addView(closeBtn)
        root.addView(btnRow)

        val dialog = AlertDialog.Builder(this).setView(scroll).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        copyBtn.setOnClickListener {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("LichTau", copyLines.joinToString("\n")))
            Toast.makeText(this, "Đã sao chép thông tin tàu", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }
        closeBtn.setOnClickListener { dialog.dismiss() }
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun checkOtaSilentlyIfDue() {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong(K_LAST_OTA_CHECK, 0L)
        if ((System.currentTimeMillis() - lastCheck) < OTA_SILENT_INTERVAL_MS) return

        val repo = prefs.getString(K_REPO, DEFAULT_REPO) ?: DEFAULT_REPO
        scope.launch(Dispatchers.IO) {
            runCatching {
                val res = OtaUpdater.checkForUpdate(repo)
                prefs.edit().putLong(K_LAST_OTA_CHECK, System.currentTimeMillis()).apply()
                if (res.optBoolean("hasUpdate", false)) {
                    otaUrl = res.optString("apkUrl", "")
                    otaLabel = "v${res.optString("remoteVersionName")} (${res.optInt("remoteVersionCode")})"
                    otaNotes = res.optString("releaseNotes", "")
                    mainHandler.post { if (isActivityAlive()) { otaBannerTv.text = "Có bản mới $otaLabel"; otaBanner.visibility = View.VISIBLE } }
                }
            }
        }
    }

    private fun showSettingsDialog() {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(14))
            background = bgBox(colCard, colBorder, 1, 18)
        }
        scroll.addView(root)

        val hdrRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val hdrTitle = TextView(this).apply {
            text = "⚙️ Cài đặt"
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colText)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val verPill = TextView(this).apply {
            text = "v${BuildConfig.VERSION_NAME}"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colAccent)
            background = bgBox(Color.argb(35, 56, 189, 248), radiusDp = 12)
            setPadding(dp(9), dp(3), dp(9), dp(3))
        }
        hdrRow.addView(hdrTitle)
        hdrRow.addView(verPill)
        root.addView(hdrRow, mlp(12))

        val infoCard = makeDialogSectionCard()
        infoCard.addView(TextView(this).apply {
            text = "Thông tin ứng dụng"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colText)
        })
        infoCard.addView(TextView(this).apply {
            text = "Phiên bản: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) • Phát triển: by ThanhDuy2k2\n" +
                "Đồng bộ Cảng vụ: ${ShipRepository.lastSyncDiag}"
            textSize = 12f
            setTextColor(colMuted)
            setPadding(0, dp(5), 0, 0)
        })
        root.addView(infoCard, mlp(10))

        // Highlighted ETA Color Legend Card
        val etaLegendCard = makeDialogSectionCard()
        etaLegendCard.addView(TextView(this).apply {
            text = "🎨 Chú thích màu ETA"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colText)
            setPadding(0, 0, 0, dp(8))
        })

        fun makeLegendRow(pillText: String, pillColor: Int, desc: String): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val pill = TextView(this@MainActivity).apply {
                    text = pillText
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(pillColor)
                    gravity = Gravity.CENTER
                    background = bgBox(
                        Color.argb(46, Color.red(pillColor), Color.green(pillColor), Color.blue(pillColor)),
                        pillColor,
                        1,
                        12
                    )
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    layoutParams = LinearLayout.LayoutParams(dp(92), -2).apply { rightMargin = dp(10) }
                }
                val descTv = TextView(this@MainActivity).apply {
                    text = desc
                    textSize = 12f
                    setTextColor(colText)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                addView(pill)
                addView(descTv)
            }
        }

        etaLegendCard.addView(makeLegendRow("ETA 08:00", colIn, "Lịch dự kiến đúng giờ (Cập / Rời / Dời)"), mlp(6))
        etaLegendCard.addView(makeLegendRow("ETA 09:30", colYellow, "Tàu đổi giờ so với lịch ban đầu"), mlp(6))
        etaLegendCard.addView(makeLegendRow("HỦY • 08:00", colRed, "Tàu bị hủy chuyến (gạch ngang tên)"))
        root.addView(etaLegendCard, mlp(10))

        val otaCard = makeDialogSectionCard()
        otaCard.addView(TextView(this).apply {
            text = "Cập nhật trực tuyến (OTA)"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colText)
        })
        val repoInput = EditText(this).apply {
            setText(prefs.getString(K_REPO, DEFAULT_REPO) ?: DEFAULT_REPO)
            hint = "owner/repo"
            isSingleLine = true
            textSize = 12f
            setTextColor(colText)
            setHintTextColor(colMuted)
            background = bgBox(colCard, colBorder, 1, 9)
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }
        val otaTv = TextView(this).apply {
            text = if (otaUrl.isNotBlank()) "Có bản mới: $otaLabel\n$otaNotes"
            else "Nhấn Kiểm tra để cập nhật phiên bản mới nhất."
            textSize = 11.5f
            setTextColor(colMuted)
            setPadding(0, dp(8), 0, dp(6))
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = 0; visibility = View.GONE
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }
        val checkBtn = Button(this).apply {
            text = "🔍 Kiểm tra"
            isAllCaps = false
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = bgBox(colBlueBtn, radiusDp = 10)
            minHeight = 0; minimumHeight = dp(36)
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
        }
        val dlBtn = Button(this).apply {
            text = "⬇️ Tải & Cài đặt"
            isAllCaps = false
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = bgBox(colSynced, radiusDp = 10)
            minHeight = 0; minimumHeight = dp(36)
            visibility = if (otaUrl.isNotBlank()) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { leftMargin = dp(8) }
        }
        btnRow.addView(checkBtn); btnRow.addView(dlBtn)

        otaCard.addView(repoInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        otaCard.addView(otaTv)
        otaCard.addView(bar)
        otaCard.addView(btnRow)
        root.addView(otaCard, mlp(10))

        val utilCard = makeDialogSectionCard()
        utilCard.addView(TextView(this).apply {
            text = "Nguồn dữ liệu & Tiện ích"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colText)
        })
        val btnCv = Button(this).apply {
            text = "🌐 Mở cổng thông tin Cảng vụ TP.HCM"
            isAllCaps = false
            textSize = 12f
            setTextColor(colText)
            background = bgBox(colCard, colBorder, 1, 9)
            minHeight = 0; minimumHeight = dp(34)
            layoutParams = LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(8) }
            setOnClickListener { openUrl(ShipRepository.URL_CANGVU) }
        }

        val clearCacheBtn = Button(this).apply {
            text = "🗑 Xóa bộ nhớ đệm & Đồng bộ lại"
            isAllCaps = false
            textSize = 12f
            setTextColor(colRed)
            background = bgBox(Color.argb(24, 239, 68, 68), colRed, 1, 9)
            minHeight = 0; minimumHeight = dp(34)
            layoutParams = LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(8) }
        }
        utilCard.addView(btnCv)
        utilCard.addView(clearCacheBtn)
        root.addView(utilCard, mlp(12))

        val closeBtn = Button(this).apply {
            text = "Đóng"
            isAllCaps = false
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colText)
            background = bgBox(colCardAlt, colBorder, 1, 10)
            minHeight = 0; minimumHeight = dp(38)
            layoutParams = LinearLayout.LayoutParams(-1, dp(38))
        }
        root.addView(closeBtn)

        val dialog = AlertDialog.Builder(this).setView(scroll).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        closeBtn.setOnClickListener { dialog.dismiss() }
        clearCacheBtn.setOnClickListener {
            prefs.edit().remove(K_CACHE).remove(K_TIME_HIST).apply()
            lastSavedCacheStr = ""
            lastSavedHistStr = ""
            stateJson = JSONObject()
            cachedShips = emptyList()
            nameIndexMap.clear()
            nameCompactMap.clear()
            tomorrowWebProbedDate = ""
            renderShips()
            dialog.dismiss()
            triggerSync(forceRefreshTomorrow = true)
        }

        checkBtn.setOnClickListener {
            val repo = repoInput.text.toString().trim().ifBlank { DEFAULT_REPO }
            prefs.edit().putString(K_REPO, repo).apply()
            otaTv.text = "Đang kiểm tra phiên bản mới..."
            dlBtn.visibility = View.GONE; bar.visibility = View.GONE; checkBtn.isEnabled = false
            scope.launch(Dispatchers.IO) {
                val hotRes = ParserConfig.refreshFromRemote(this@MainActivity, repo)
                runOnUiThread {
                    if (isActivityAlive()) refreshAnnouncementBanner()
                }
                try {
                    val res = OtaUpdater.checkForUpdate(repo)
                    prefs.edit().putLong(K_LAST_OTA_CHECK, System.currentTimeMillis()).apply()
                    runOnUiThread {
                        if (!isActivityAlive()) return@runOnUiThread
                        checkBtn.isEnabled = true
                        val hotLine = if (hotRes.ok && hotRes.updated) "⚡ Đã cập nhật cấu hình mới" else ""
                        if (res.optBoolean("hasUpdate", false)) {
                            otaUrl = res.optString("apkUrl", "")
                            otaLabel = "v${res.optString("remoteVersionName")} (${res.optInt("remoteVersionCode")})"
                            otaNotes = res.optString("releaseNotes", "")
                            otaBannerTv.text = "Có bản mới $otaLabel"; otaBanner.visibility = View.VISIBLE
                            otaTv.text = (if (hotLine.isNotEmpty()) "$hotLine\n" else "") + "✅ Có phiên bản mới: $otaLabel\n$otaNotes"; dlBtn.visibility = View.VISIBLE
                        } else {
                            otaTv.text = (if (hotLine.isNotEmpty()) "$hotLine\n" else "") + "✔️ Đang dùng phiên bản mới nhất v${BuildConfig.VERSION_NAME}."
                        }
                    }
                } catch (e: Throwable) {
                    runOnUiThread {
                        if (!isActivityAlive()) return@runOnUiThread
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
                        runOnUiThread {
                            if (!isActivityAlive()) return@runOnUiThread
                            bar.progress = pct
                            otaTv.text = "Đang tải: $pct% ($dlMb / $totMb MB)"
                        }
                    }
                    runOnUiThread {
                        if (!isActivityAlive()) return@runOnUiThread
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
                } catch (e: Throwable) {
                    runOnUiThread {
                        if (!isActivityAlive()) return@runOnUiThread
                        dlBtn.isEnabled = true
                        checkBtn.isEnabled = true
                        otaTv.text = "❌ ${e.message ?: "Lỗi tải APK"}"
                    }
                }
            }
        }

        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }
}
