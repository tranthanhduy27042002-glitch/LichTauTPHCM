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
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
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

class MainActivity : AppCompatActivity() {

    private companion object {
        const val PREFS = "lich_tau_prefs"
        const val K_CACHE = "ship_cache_v24"
        const val K_TIME_HIST = "ship_time_hist_v4"
        const val K_LAST_OTA_CHECK = "last_ota_check_ms"
        const val K_REPO = "ota_repo_v1"
        const val K_LIGHT = "light_theme_v1"
        const val DEFAULT_REPO = "tranthanhduy27042002-glitch/LichTauTPHCM"
        const val DAY_CHECK_INTERVAL_MS = 60L * 1000L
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

    private var stateJson = JSONObject()
    private var cachedShips = listOf<JSONObject>()
    private var nameIndexMap = HashMap<JSONObject, String>()
    private var nameCompactMap = HashMap<JSONObject, String>()
    private var currentTodayKey = ShipRepository.getVnDateKey(0)
    private var selectedDateKey = currentTodayKey
    private var activeType = "in"
    private var searchQueryNorm = ""
    private var isLight = false
    private var isSyncing = false
    private var isProbingTomorrow = false
    private var tomorrowWebProbedDate = ""
    private var pilotcoTomorrowWebProbedDate = ""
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

    private val dayAndAutoSyncRunnable = object : Runnable {
        override fun run() {
            checkNewDayOrAutoSync()
            mainHandler.postDelayed(this, DAY_CHECK_INTERVAL_MS)
        }
    }

    private val midnightRolloverRunnable = Runnable {
        onClockOrTimezoneChanged()
        scheduleExactTimeTriggers()
    }

    private val dualHourTriggerRunnable = Runnable {
        checkNewDayOrAutoSync()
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
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left + dp(12), bars.top + dp(6), bars.right + dp(12), bars.bottom + dp(6))
            insets
        }
        applyTheme()
        loadCache()
        renderShips()
        triggerSync()
        mainHandler.postDelayed({ checkOtaSilentlyIfDue() }, 3000)
    }

    private fun scheduleExactTimeTriggers() {
        mainHandler.removeCallbacks(midnightRolloverRunnable)
        mainHandler.removeCallbacks(dualHourTriggerRunnable)
        mainHandler.postDelayed(midnightRolloverRunnable, ShipRepository.msUntilNextVnHour(0))
        val dualH = ParserConfig.current.dualSourceTomorrowHour
        mainHandler.postDelayed(dualHourTriggerRunnable, ShipRepository.msUntilNextVnHour(dualH))
    }

    private fun onClockOrTimezoneChanged() {
        val realToday = ShipRepository.getVnDateKey(0)
        val realTomorrow = ShipRepository.getVnDateKey(1)
        val dayChanged = realToday != currentTodayKey
        currentTodayKey = realToday
        if (dayChanged || (selectedDateKey != realToday && selectedDateKey != realTomorrow)) {
            selectedDateKey = realToday
            tomorrowWebProbedDate = ""
            pilotcoTomorrowWebProbedDate = ""
        }
        // Immediately purge any stale yesterday entries from memory & cache
        purgeYesterdayFromState()
        renderShips()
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
        mainHandler.removeCallbacks(dayAndAutoSyncRunnable)
        mainHandler.postDelayed(dayAndAutoSyncRunnable, DAY_CHECK_INTERVAL_MS)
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
        mainHandler.removeCallbacks(dayAndAutoSyncRunnable)
        mainHandler.removeCallbacks(midnightRolloverRunnable)
        mainHandler.removeCallbacks(dualHourTriggerRunnable)
        mainHandler.removeCallbacks(searchDebounce)
        destroyHiddenScraper()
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
        val dualHour = ParserConfig.current.dualSourceTomorrowHour
        val crossedDualHour = ShipRepository.getVnHour() >= dualHour && !stateJson.optBoolean("tomorrowDualMode", false)
        val intervalMs = ParserConfig.current.autoSyncMinutes.toLong() * 60L * 1000L
        if (!isSyncing && (crossedDualHour || (lastSyncMillis > 0L && (nowMs - lastSyncMillis) >= intervalMs))) {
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
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleTv = TextView(this).apply {
            text = "Lịch Tàu TP.HCM"
            textSize = 17f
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
            pilotcoTomorrowWebProbedDate = ""
                triggerSync()
            }
        }
        topRow.addView(titleTv); topRow.addView(themeBtn); topRow.addView(settingsBtn); topRow.addView(syncBtn)
        headerCard.addView(topRow)

        dividerView = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(8); bottomMargin = dp(6) }
        }
        headerCard.addView(dividerView)

        val metaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        updatedTv = TextView(this).apply { text = "Cập nhật: --"; textSize = 11f; maxLines = 1; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        sourceStatsTv = TextView(this).apply { text = "CV: 0 • HT: 0"; textSize = 11f; maxLines = 1; gravity = Gravity.END }
        metaRow.addView(updatedTv); metaRow.addView(sourceStatsTv)
        headerCard.addView(metaRow)
        rootLayout.addView(headerCard, mlp(8))

        // 3. Date Tabs: Hôm nay & Ngày mai
        val dateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnToday = makeDateTabBtn {
            selectedDateKey = currentTodayKey
            renderShips()
        }
        btnTomorrow = makeDateTabBtn {
            val tomKey = ShipRepository.getVnDateKey(1)
            selectedDateKey = tomKey
            renderShips()
            if (!isSyncing && !isProbingTomorrow) {
                val hasCvTom = cachedShips.any { it.optString("dateKey") == tomKey && it.optBoolean("fromCangVu", false) }
                val hasHtTom = cachedShips.any { it.optString("dateKey") == tomKey && it.optBoolean("fromPilotco", false) }
                val dualReady = ShipRepository.getVnHour() >= ParserConfig.current.dualSourceTomorrowHour
                if (!hasCvTom && tomorrowWebProbedDate != tomKey) {
                    probeTomorrowViaWebView(tomKey)
                } else if (dualReady && !hasHtTom && pilotcoTomorrowWebProbedDate != tomKey) {
                    probePilotcoTomorrowViaWebView(tomKey)
                }
            }
        }
        dateRow.addView(btnToday, LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(4) })
        dateRow.addView(btnTomorrow, LinearLayout.LayoutParams(0, dp(36), 1f).apply { leftMargin = dp(4) })
        rootLayout.addView(dateRow, mlp(8))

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

        // 5. Redesigned 3 Movement Tabs: Cập cảng | Rời cảng | Dời cảng
        val statsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        statsRow.addView(buildStatChip("in", "Cập cảng", colIn), chipLp(0, 4))
        statsRow.addView(buildStatChip("out", "Rời cảng", colOut), chipLp(4, 4))
        statsRow.addView(buildStatChip("move", "Dời cảng", colMove), chipLp(4, 0))
        rootLayout.addView(statsRow, mlp(8))

        // 6. Full-width Optimized Search Bar
        searchBarBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(3), dp(4), dp(3))
        }
        searchInput = EditText(this).apply {
            hint = "Nhập tên tàu..."
            textSize = 13f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = null
            setPadding(dp(2), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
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
                    mainHandler.postDelayed(searchDebounce, 80)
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
            layoutParams = LinearLayout.LayoutParams(-2, dp(32)).apply { leftMargin = dp(4) }
            setOnClickListener { applySearchNow(hideIme = true) }
        }
        searchBarBox.addView(searchInput)
        searchBarBox.addView(clearSearchBtn)
        searchBarBox.addView(searchBtn)
        rootLayout.addView(searchBarBox, mlp(8))

        // 7. Recycled ListView
        shipAdapter = ShipAdapter()
        shipListView = ListView(this).apply {
            divider = null
            dividerHeight = dp(8)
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
        LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(left); rightMargin = dp(right) }

    private fun buildStatChip(key: String, label: String, color: Int): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(9), dp(8), dp(9))
            setOnClickListener {
                if (activeType != key) {
                    activeType = key
                    updateStatStyles()
                    renderShips()
                }
            }
        }
        val labelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
            layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply { rightMargin = dp(5) }
        }
        val tTv = TextView(this).apply {
            text = label
            textSize = 12f
            maxLines = 1
            setTypeface(null, Typeface.BOLD)
            setTextColor(color)
        }
        labelRow.addView(dot)
        labelRow.addView(tTv)

        val numTv = TextView(this).apply {
            text = "0"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(color)
            setPadding(0, dp(2), 0, 0)
        }

        card.addView(labelRow)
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
        updateDateTabs(cachedShips)
    }

    private fun updateStatStyles() {
        for ((k, card) in statCards) {
            val on = k == activeType
            val accent = when (k) {
                "out" -> colOut
                "move" -> colMove
                else -> colIn
            }
            if (on) {
                val tintAlpha = if (isLight) 28 else 42
                val tintedBg = Color.argb(tintAlpha, Color.red(accent), Color.green(accent), Color.blue(accent))
                card.background = bgBox(tintedBg, accent, 2, 13)
                statLabels[k]?.setTextColor(accent)
                statNums[k]?.setTextColor(accent)
                statDots[k]?.alpha = 1f
            } else {
                card.background = bgBox(colCard, colBorder, 1, 13)
                statLabels[k]?.setTextColor(colMuted)
                statNums[k]?.setTextColor(colText)
                statDots[k]?.alpha = 0.65f
            }
        }
    }

    private fun loadCache() {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Clean up any legacy cache keys so old yesterday Hoa tiêu data is completely wiped
        val ed = prefs.edit()
        for (v in 1..23) ed.remove("ship_cache_v$v")
        for (hv in 1..3) ed.remove("ship_time_hist_v$hv")
        ed.apply()

        val raw = prefs.getString(K_CACHE, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                stateJson = JSONObject(raw)
                purgeYesterdayFromState()
            }
        }
    }

    private fun isShipAllowedNow(s: JSONObject, todayKey: String, tomorrowKey: String, allowPilotcoTomorrow: Boolean): Boolean {
        val dk = s.optString("dateKey")
        if (dk != todayKey && dk != tomorrowKey) return false
        if (dk < todayKey) return false
        // Before 15:00, never allow Hoa-tiêu-only Tomorrow ships; wait until >= 15:00
        if (dk == tomorrowKey && !allowPilotcoTomorrow && s.optBoolean("fromPilotco", false) && !s.optBoolean("fromCangVu", false)) {
            return false
        }
        return true
    }

    private fun purgeYesterdayFromState(persistToDisk: Boolean = true) {
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)
        val allowPilotcoTom = ShipRepository.getVnHour() >= ParserConfig.current.dualSourceTomorrowHour
        val arr = stateJson.optJSONArray("ships")
        val kept = JSONArray()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                if (isShipAllowedNow(s, todayKey, tomorrowKey, allowPilotcoTom)) {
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
            prefs.edit()
                .putString(K_CACHE, stateJson.toString())
                .putString(K_TIME_HIST, cleanedHist.toString())
                .apply()
        }
        rebuildShipListFromState()
    }

    private fun rebuildShipListFromState() {
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)
        val allowPilotcoTom = ShipRepository.getVnHour() >= ParserConfig.current.dualSourceTomorrowHour
        val list = mutableListOf<JSONObject>()
        val nMap = HashMap<JSONObject, String>()
        val cMap = HashMap<JSONObject, String>()
        val arr = stateJson.optJSONArray("ships")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                if (!isShipAllowedNow(s, todayKey, tomorrowKey, allowPilotcoTom)) continue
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

    private fun applyTimeChangeTracking(data: JSONObject) {
        val arr = data.optJSONArray("ships") ?: return
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)
        val allowedDates = setOf(todayKey, tomorrowKey)
        val allowedPrefixes = listOf("$todayKey|", "$tomorrowKey|")

        val histRaw = prefs.getString(K_TIME_HIST, null)
        val oldHist = runCatching { if (!histRaw.isNullOrBlank()) JSONObject(histRaw) else JSONObject() }.getOrDefault(JSONObject())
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
                newHist.put(k, rec)
            }
        }

        val presentDayKeys = HashSet<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val dk = s.optString("dateKey")
            val tp = s.optString("type", "in")
            val cn = s.optString("canonKey").ifBlank { ShipRepository.canonicalShipKey(s.optString("name")) }
            if (dk.isNotBlank() && cn.isNotBlank()) {
                presentDayKeys.add("$dk|$tp|$cn")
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
            if (dateKey.isBlank() || canon.isBlank() || curTime.isBlank()) continue

            val dayKey = "$dateKey|$type|$canon"
            val xdayKey = "xday|$type|$canon"
            val prevRec = newHist.optJSONObject(dayKey)
            val prevXRec = newHist.optJSONObject(xdayKey)
            if (curTime == "00:00" && prevRec == null && !ship.optBoolean("isRescheduled", false)) continue

            var oldTimeVal = ship.optString("oldTime").trim()
            var oldDateVal = ship.optString("oldDateKey").trim()
            var newDateVal = ship.optString("newDateKey").trim()
            var changed = ship.optBoolean("isRescheduled", false)

            if (prevRec != null) {
                val prevTime = prevRec.optString("lastTime", "").trim()
                val prevRoute = prevRec.optString("route", "").trim()
                val wasChanged = prevRec.optBoolean("changed", false)
                val storedOldTime = prevRec.optString("oldTime", "").trim()
                val storedOldDate = prevRec.optString("oldDateKey", "").trim()
                val storedNewDate = prevRec.optString("newDateKey", "").trim()
                val sameBerth = ShipRepository.areRoutesCompatible(prevRoute, curRoute)

                if (sameBerth) {
                    if (prevTime.isNotBlank() && prevTime != curTime) {
                        changed = true
                        oldTimeVal = storedOldTime.ifBlank { prevTime }
                        if (oldDateVal.isBlank()) oldDateVal = storedOldDate.ifBlank { dateKey }
                        newDateVal = ""
                    } else if (wasChanged || changed) {
                        changed = true
                        if (oldTimeVal.isBlank()) oldTimeVal = storedOldTime
                        if (oldDateVal.isBlank()) oldDateVal = storedOldDate
                        if (newDateVal.isBlank()) newDateVal = storedNewDate
                    }
                }
                // If berth changed completely (e.g. SITV -> TAN.T.2), it is a separate port call, NOT a reschedule!
            } else if (prevXRec != null && !changed) {
                // Cross-day reschedule ONLY when:
                // 1) Ship disappeared from prevDate and now appears on dateKey (prevDate != dateKey)
                // 2) Same berth/terminal (prevents SITV on 16/12 triggering false reschedule for TAN.T.2 on 17/12!)
                // 3) Previous time was afternoon/evening (>= 12:00) moving to next day (not a 01:00 ship already berthed!)
                val prevDate = prevXRec.optString("lastDateKey", "").trim()
                val prevTime = prevXRec.optString("lastTime", "").trim()
                val prevRoute = prevXRec.optString("route", "").trim()
                val prevPresentNow = prevDate.isNotBlank() && presentDayKeys.contains("$prevDate|$type|$canon")
                val sameBerth = ShipRepository.areRoutesCompatible(prevRoute, curRoute)
                val prevMin = ShipRepository.extractSortMinutes(prevTime)
                val plausibleRollover = (prevDate < dateKey && prevMin in 720..1439) ||
                    (prevDate > dateKey && prevMin in 0..720)

                if (prevDate.isNotBlank() && prevDate != dateKey && !prevPresentNow &&
                    prevTime.isNotBlank() && sameBerth && plausibleRollover
                ) {
                    changed = true
                    oldTimeVal = prevXRec.optString("oldTime").trim().ifBlank { prevTime }
                    oldDateVal = prevXRec.optString("oldDateKey").trim().ifBlank { prevDate }
                    newDateVal = dateKey
                }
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

                val rec = JSONObject().apply {
                    put("lastDateKey", dateKey)
                    put("lastTime", curTime)
                    put("route", curRoute)
                    put("oldTime", oldTimeVal)
                    put("oldDateKey", span.oldDateKey)
                    put("newDateKey", span.newDateKey)
                    put("changed", true)
                }
                newHist.put(dayKey, rec)
                newHist.put(xdayKey, JSONObject(rec.toString()))
            } else {
                val rec = JSONObject().apply {
                    put("lastDateKey", dateKey)
                    put("lastTime", curTime)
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

        prefs.edit().putString(K_TIME_HIST, newHist.toString()).apply()
    }

    private fun triggerSync() {
        if (isSyncing) return
        destroyHiddenScraper()
        currentTodayKey = ShipRepository.getVnDateKey(0)
        if (selectedDateKey != currentTodayKey && selectedDateKey != ShipRepository.getVnDateKey(1)) {
            selectedDateKey = currentTodayKey
        }
        isSyncing = true
        updateSyncButtonAppearance(SYNC_LOADING)
        val repo = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_REPO, DEFAULT_REPO) ?: DEFAULT_REPO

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
            val res = try {
                ShipRepository.fetchAllConcurrent()
            } catch (e: Throwable) {
                JSONObject().apply {
                    put("updatedAt", ShipRepository.nowVnTime())
                    put("syncedDateKey", currentTodayKey)
                    put("rawCangVuCount", 0)
                    put("rawPilotcoCount", 0)
                    put("rawCangVuTomorrowCount", 0)
                    put("ships", JSONArray())
                    put("errors", JSONArray().put(e.message ?: "Lỗi kết nối mạng"))
                }
            }

            runCatching { applyTimeChangeTracking(res) }

            mainHandler.post {
                if (!isActivityAlive()) return@post
                lastSyncMillis = System.currentTimeMillis()
                applySyncResult(res)
                isSyncing = false

                val hasShips = (res.optJSONArray("ships")?.length() ?: 0) > 0
                updateSyncButtonAppearance(if (hasShips) SYNC_SUCCESS else SYNC_ERROR)

                val tomKey = ShipRepository.getVnDateKey(1)
                val dualReady = ShipRepository.getVnHour() >= ParserConfig.current.dualSourceTomorrowHour
                val hasCvTomorrow = res.optInt("rawCangVuTomorrowCount", 0) > 0 ||
                    cachedShips.any { it.optString("dateKey") == tomKey && it.optBoolean("fromCangVu", false) }
                val hasHtTomorrow = res.optInt("rawPilotcoTomorrowCount", 0) > 0 ||
                    cachedShips.any { it.optString("dateKey") == tomKey && it.optBoolean("fromPilotco", false) }

                if (res.optInt("rawCangVuCount", 0) == 0 && res.optInt("rawPilotcoCount", 0) > 0) {
                    scrapeCangVuBg(res)
                } else if (selectedDateKey == tomKey && !hasCvTomorrow && !isProbingTomorrow && tomorrowWebProbedDate != tomKey) {
                    probeTomorrowViaWebView(tomKey)
                } else if (selectedDateKey == tomKey && dualReady && !hasHtTomorrow && !isProbingTomorrow && pilotcoTomorrowWebProbedDate != tomKey) {
                    probePilotcoTomorrowViaWebView(tomKey)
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
            val todayKey = currentTodayKey
            val newList = mutableListOf<JSONObject>()
            for (i in 0 until ships.length()) {
                ships.optJSONObject(i)?.let { newList.add(it) }
            }

            // If pilotcosouth.vn rotated its front page to Tomorrow (17/12) so fresh sync has 0 Today Hoa tiêu ships,
            // preserve Today's (16/12) Hoa tiêu ships already synced earlier today (automatically cleared at 00:00!).
            val hasNewHtToday = data.optInt("rawPilotcoTodayCount", -1) > 0 ||
                newList.any { it.optString("dateKey") == todayKey && it.optBoolean("fromPilotco", false) }
            val prevTodayHt = if (!hasNewHtToday) {
                cachedShips.filter { it.optString("dateKey") == todayKey && it.optBoolean("fromPilotco", false) }
                    .map { JSONObject(it.toString()) }
            } else {
                emptyList()
            }

            if (prevTodayHt.isNotEmpty()) {
                val newCvAll = newList.filter { it.optBoolean("fromCangVu", false) }
                val newHtTomorrow = newList.filter {
                    it.optBoolean("fromPilotco", false) && it.optString("dateKey") != todayKey
                }
                val reMerged = ShipRepository.mergeAndDeduplicate(newCvAll, prevTodayHt + newHtTomorrow)
                val reArr = JSONArray()
                for (item in reMerged) reArr.put(item)
                data.put("ships", reArr)
                data.put("rawPilotcoTodayCount", prevTodayHt.size)
            }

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
        val existingHtSnapshot = cachedShips
            .filter { it.optBoolean("fromPilotco", false) }
            .map { JSONObject(it.toString()) }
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
                if (host.endsWith("cangvuhanghaitphcm.gov.vn") || host.endsWith("pilotcosouth.vn")) h?.proceed() else h?.cancel()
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
                                    val merged = ShipRepository.mergeAndDeduplicate(extraCv, existingHtSnapshot)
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
        runCatching { wv.loadUrl(ShipRepository.URL_CANGVU_PLAN) }.onFailure { destroyHiddenScraper() }
    }

    /**
     * Crash-proof, thread-safe on-demand JS WebView probe for Tomorrow's schedule.
     * Runs ONLY when user opens the Tomorrow tab and HTTP returned 0 Cảng vụ tomorrow ships.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun probeTomorrowViaWebView(tomorrowKey: String) {
        if (!isActivityAlive()) return
        val candidates = LinkedHashSet<String>()
        val lastActive = ShipRepository.lastCangVuActiveUrl.trim()
        if (lastActive.startsWith("http")) candidates.add(lastActive)
        candidates.add(ShipRepository.URL_CANGVU)
        candidates.add(ShipRepository.URL_CANGVU_PLAN)
        probeTomorrowUrlsSequentially(tomorrowKey, candidates.toList(), 0, visitedIframes = HashSet())
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun probeTomorrowUrlsSequentially(
        tomorrowKey: String,
        urls: List<String>,
        urlIndex: Int,
        visitedIframes: HashSet<String>
    ) {
        if (!isActivityAlive() || urlIndex >= urls.size) {
            destroyHiddenScraper()
            if (isActivityAlive()) {
                renderShips()
                val dualReady = ShipRepository.getVnHour() >= ParserConfig.current.dualSourceTomorrowHour
                val hasHtTom = cachedShips.any { it.optString("dateKey") == tomorrowKey && it.optBoolean("fromPilotco", false) }
                if (selectedDateKey == tomorrowKey && dualReady && !hasHtTom && pilotcoTomorrowWebProbedDate != tomorrowKey) {
                    probePilotcoTomorrowViaWebView(tomorrowKey)
                }
            }
            return
        }

        val targetUrl = urls[urlIndex]
        destroyHiddenScraper()
        val myToken = ++webProbeToken
        isProbingTomorrow = true
        tomorrowWebProbedDate = tomorrowKey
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
            "function findAndSubmit(doc, win){" +
            "if(!doc) return null;" +
            "var inps=doc.querySelectorAll('input[type=date],input[type=text],input:not([type])');" +
            "var bestInp=null, bestScore=0;" +
            "for(var j=0;j<inps.length;j++){" +
            "var el=inps[j];" +
            "if(el.disabled) continue;" +
            "var tp=(el.type||'text').toLowerCase();" +
            "if(tp==='hidden'||tp==='submit'||tp==='button'||tp==='image'||tp==='checkbox'||tp==='radio'||tp==='password') continue;" +
            "var v=(el.value||'').trim();" +
            "var nm=((el.id||'')+' '+(el.name||'')+' '+(el.className||'')).toLowerCase();" +
            "var sc=0;" +
            "if(tp==='date') sc+=14;" +
            "if(v.indexOf('$todayFull')>=0||v.indexOf('$tomFull')>=0) sc+=22;" +
            "else if(/^\\d{1,2}[\\/\\-]\\d{1,2}[\\/\\-]\\d{4}$/.test(v)) sc+=16;" +
            "if(nm.indexOf('ngay')>=0||nm.indexOf('date')>=0||nm.indexOf('day')>=0||nm.indexOf('time')>=0) sc+=8;" +
            "var par=el.parentElement;" +
            "for(var p=0;p<3&&par;p++){var pt=(par.innerText||'').toLowerCase();if(pt.length<200&&(pt.indexOf('ngày:')>=0||pt.indexOf('ngày ')>=0)){sc+=8;break;}par=par.parentElement;}" +
            "if(nm.indexOf('key')>=0||nm.indexOf('searchbox')>=0||nm.indexOf('timkiem')>=0) sc-=14;" +
            "if(sc>bestScore){bestScore=sc;bestInp=el;}}" +
            "if(bestInp && bestScore>=6){" +
            "bestInp.removeAttribute('readonly');" +
            "var newVal=(bestInp.type==='date')?'$tomIso':((bestInp.value||'').indexOf('-')>=0?'$tomDash':'$tomFull');" +
            "bestInp.focus();" +
            "bestInp.value=newVal;" +
            "bestInp.defaultValue=newVal;" +
            "bestInp.setAttribute('value',newVal);" +
            "try{if(win&&win.jQuery){var jq=win.jQuery(bestInp);if(jq.datepicker){try{jq.datepicker('setDate',newVal);}catch(e1){}}jq.val(newVal).trigger('input').trigger('change');}}catch(e){}" +
            "try{if(win&&win.\$find&&bestInp.id){var c1=win.\$find(bestInp.id.replace(/_dateInput$/,''));if(c1&&c1.set_selectedDate)c1.set_selectedDate(new Date($tomY,${tomM - 1},$tomD));}}catch(e){}" +
            "try{if(win&&win.Sys&&win.Sys.Application){var comps=win.Sys.Application.getComponents();for(var ci=0;ci<comps.length;ci++){var cp=comps[ci];if(cp&&cp.get_element&&cp.get_element()===bestInp&&cp.set_selectedDate){cp.set_selectedDate(new Date($tomY,${tomM - 1},$tomD));}}}}catch(e){}" +
            "bestInp.dispatchEvent(new Event('input',{bubbles:true}));" +
            "bestInp.dispatchEvent(new Event('change',{bubbles:true}));" +
            "bestInp.dispatchEvent(new Event('blur',{bubbles:true}));" +
            "var bestBtn=null, bestBScore=-99;" +
            "var scope=bestInp.parentElement;" +
            "for(var up=0;up<7&&scope;up++){" +
            "var btns=scope.querySelectorAll('input[type=submit],input[type=button],button,a');" +
            "for(var k=0;k<btns.length;k++){" +
            "var b=btns[k];" +
            "var bt=((b.value||'')+' '+(b.innerText||'')+' '+(b.title||'')).trim().toLowerCase();" +
            "var bsc=0;" +
            "if(bt.indexOf('tìm kiếm')>=0||bt.indexOf('tim kiem')>=0) bsc=120-up*6;" +
            "else if(bt==='tìm'||bt.indexOf('xem')>=0||bt.indexOf('lọc')>=0||bt.indexOf('tra cứu')>=0||bt.indexOf('search')>=0) bsc=80-up*6;" +
            "if(bsc>bestBScore){bestBScore=bsc;bestBtn=b;}}" +
            "if(bestBScore>=80) break;" +
            "scope=scope.parentElement;}" +
            "if(bestBtn){bestBtn.click();return 'clicked:'+bestBScore;}" +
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

        // Slim DOM extractor: grabs ONLY headings + schedule tables + date inputs (strips __VIEWSTATE/scripts/styles -> 95% less RAM!)
        val jsReadState = "(function(){" +
            "function readDoc(doc){" +
            "if(!doc||!doc.body) return {h:'',v:''};" +
            "var vals=[];var inps=doc.querySelectorAll('input[type=text],input[type=date],input:not([type])');" +
            "for(var i=0;i<inps.length;i++){var val=(inps[i].value||'').trim();if(val&&val.length<40)vals.push(val);}" +
            "var parts=[];var tbls=doc.querySelectorAll('table');" +
            "for(var t=0;t<tbls.length;t++){" +
            "var tb=tbls[t];if(tb.querySelector('table')) continue;" +
            "var prev=tb.previousElementSibling;var st=0;" +
            "while(prev&&st<3){var pt=(prev.innerText||'').trim();if(pt&&pt.length<160){parts.push('<h3>'+pt+'</h3>');break;}prev=prev.previousElementSibling;st++;}" +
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
            val stateSnapshotStr = stateJson.toString()

            curWv.evaluateJavascript(jsReadState) { raw ->
                if (webProbeToken != myToken || !isActivityAlive()) return@evaluateJavascript
                scope.launch(Dispatchers.IO) {
                    try {
                        val jsonStr = runCatching { JSONArray("[$raw]").optString(0, "") }.getOrDefault("")
                        val payload = runCatching { JSONObject(jsonStr) }.getOrNull()
                        val html = payload?.optString("html", "") ?: ""
                        val liveVals = payload?.optString("vals", "") ?: ""

                        val tomParsed = if (html.isNotBlank()) {
                            ShipRepository.parseHtmlTables(
                                "<html><body>$html</body></html>",
                                "Cảng vụ TP.HCM",
                                defaultDateKey = tomorrowKey,
                                preferDefaultDate = true
                            ).filter { it.optString("dateKey") == tomorrowKey }
                        } else emptyList()

                        // Compare STRICTLY against Today's Cảng vụ-only ships (never mixed CV+HT!)
                        val todayCvSigs = shipsSnapshot
                            .filter { it.optString("dateKey") == todayKeySnap && it.optBoolean("fromCangVu", false) }
                            .map { "${it.optString("canonKey")}|${it.optString("type")}|${it.optString("time")}" }
                            .toSet()
                        val overlap = tomParsed.count {
                            todayCvSigs.contains("${it.optString("canonKey")}|${it.optString("type")}|${it.optString("time")}")
                        }
                        val overlapRatio = if (tomParsed.isEmpty()) 1.0 else overlap.toDouble() / tomParsed.size.toDouble()
                        val htmlConfirmed = html.contains(tomFull) || html.contains(tomIso)
                        // NEVER trust liveVals (JS itself just typed tomFull into the input before the table reloaded!)
                        // Require genuine table change (overlapRatio < 0.55) OR completed PostBack with non-echoed list!
                        val isGenuine = tomParsed.isNotEmpty() && (
                            (todayCvSigs.isEmpty() && postbackCompleted && htmlConfirmed) ||
                                overlapRatio < 0.55 ||
                                (postbackCompleted && overlapRatio < 0.72)
                            )

                        if (isGenuine) {
                            val allowedKeep = setOf(todayKeySnap, tomorrowKey)
                            val existingCv = shipsSnapshot.filter {
                                it.optBoolean("fromCangVu", false) && it.optString("dateKey") == todayKeySnap
                            } + tomParsed
                            val existingHt = shipsSnapshot.filter {
                                it.optBoolean("fromPilotco", false) && allowedKeep.contains(it.optString("dateKey"))
                            }
                            val merged = ShipRepository.mergeAndDeduplicate(existingCv, existingHt)
                            val arr = JSONArray()
                            for (s in merged) arr.put(s)
                            val updatedState = runCatching { JSONObject(stateSnapshotStr) }.getOrDefault(JSONObject()).apply {
                                put("ships", arr)
                                put("rawCangVuTomorrowCount", tomParsed.size)
                                put("updatedAt", ShipRepository.nowVnTime())
                            }
                            runCatching { applyTimeChangeTracking(updatedState) }
                            mainHandler.post {
                                if (webProbeToken != myToken || !isActivityAlive()) return@post
                                destroyHiddenScraper()
                                applySyncResult(updatedState)
                                val dualReady = ShipRepository.getVnHour() >= ParserConfig.current.dualSourceTomorrowHour
                                val hasHtTom = cachedShips.any { it.optString("dateKey") == tomorrowKey && it.optBoolean("fromPilotco", false) }
                                if (selectedDateKey == tomorrowKey && dualReady && !hasHtTom && pilotcoTomorrowWebProbedDate != tomorrowKey) {
                                    probePilotcoTomorrowViaWebView(tomorrowKey)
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
                if (host.endsWith("cangvuhanghaitphcm.gov.vn") || host.endsWith("pilotcosouth.vn")) h?.proceed() else h?.cancel()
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
                    postManaged(600) {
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

    /**
     * On-demand JS WebView probe for Hoa tiêu Miền Nam Tomorrow (17/12) schedule.
     * Runs ONLY after 15:00 GMT+7 when HTTP didn't find Tomorrow Pilotco ships and user views Tomorrow tab.
     * Clicks JS tabs/buttons/datepickers for Tomorrow, parses via PilotcoRepository (zero yesterday leak),
     * merges cleanly with Cảng vụ Tomorrow (zero duplicates), and immediately destroys WebView for battery safety.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun probePilotcoTomorrowViaWebView(tomorrowKey: String) {
        if (!isActivityAlive()) return
        if (ShipRepository.getVnHour() < ParserConfig.current.dualSourceTomorrowHour) return

        destroyHiddenScraper()
        val myToken = ++webProbeToken
        isProbingTomorrow = true
        pilotcoTomorrowWebProbedDate = tomorrowKey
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
        hiddenWebHost.addView(wv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(640)))

        val todayKeySnap = currentTodayKey
        val todayFull = ShipRepository.formatDateFull(todayKeySnap)
        val tomFull = ShipRepository.formatDateFull(tomorrowKey)
        val tomDash = ShipRepository.formatDateDash(tomorrowKey)
        val tomShort = ShipRepository.formatDateShort(tomorrowKey)
        val tomIso = tomorrowKey
        val tomParts = tomorrowKey.split("-")
        val tomY = tomParts.getOrElse(0) { "2026" }
        val tomM = tomParts.getOrElse(1) { "01" }.toIntOrNull() ?: 1
        val tomD = tomParts.getOrElse(2) { "01" }.toIntOrNull() ?: 1

        var initScheduled = false
        var actionTriggered = false
        var pageReloaded = false

        fun postManaged(delayMs: Long, action: () -> Unit) {
            val r = Runnable {
                if (webProbeToken == myToken && isActivityAlive()) action()
            }
            activeProbeRunnables.add(r)
            mainHandler.postDelayed(r, delayMs)
        }

        fun finishProbeDeferred() {
            mainHandler.post {
                if (webProbeToken != myToken || !isActivityAlive()) return@post
                destroyHiddenScraper()
                renderShips()
            }
        }

        val jsClickPilotcoTomorrow = "(function(){" +
            "function tryDoc(doc, win){" +
            "if(!doc) return null;" +
            "var els=doc.querySelectorAll('a,button,li,span,div,[role=tab]');" +
            "for(var i=0;i<els.length;i++){" +
            "var e=els[i];" +
            "if(e.querySelector('table')) continue;" +
            "var t=(e.innerText||'').trim().toLowerCase();" +
            "if(t.length>=4 && t.length<=55 && (t.indexOf('$tomFull')>=0 || t.indexOf('$tomDash')>=0 || t.indexOf('$tomShort')>=0 || t.indexOf('ngày mai')>=0)){" +
            "if(e.tagName==='A'||e.tagName==='BUTTON'||e.tagName==='LI'||e.getAttribute('role')==='tab'||e.onclick){e.click();return 'tab';}}}" +
            "var sels=doc.querySelectorAll('select');" +
            "for(var s=0;s<sels.length;s++){" +
            "var sel=sels[s];" +
            "for(var o=0;o<sel.options.length;o++){" +
            "var opt=sel.options[o];" +
            "var ot=((opt.text||'')+' '+(opt.value||'')).toLowerCase();" +
            "if(ot.indexOf('$tomFull')>=0||ot.indexOf('$tomIso')>=0||ot.indexOf('$tomShort')>=0){" +
            "sel.selectedIndex=o;sel.dispatchEvent(new Event('change',{bubbles:true}));return 'select';}}}" +
            "var inps=doc.querySelectorAll('input[type=date],input[type=text],input:not([type])');" +
            "for(var j=0;j<inps.length;j++){" +
            "var el=inps[j];" +
            "if(el.disabled) continue;" +
            "var tp=(el.type||'text').toLowerCase();" +
            "if(tp==='hidden'||tp==='submit'||tp==='button'||tp==='image'||tp==='checkbox'||tp==='radio') continue;" +
            "var v=(el.value||'').trim();" +
            "var nm=((el.id||'')+' '+(el.name||'')+' '+(el.className||'')).toLowerCase();" +
            "if(tp==='date'||v.indexOf('$todayFull')>=0||nm.indexOf('ngay')>=0||nm.indexOf('date')>=0){" +
            "el.removeAttribute('readonly');" +
            "var nv=(tp==='date')?'$tomIso':((v.indexOf('-')>=0)?'$tomDash':'$tomFull');" +
            "el.value=nv;el.setAttribute('value',nv);" +
            "try{if(win&&win.jQuery){var jq=win.jQuery(el);if(jq.datepicker){try{jq.datepicker('setDate',nv);}catch(e1){}}jq.val(nv).trigger('change');}}catch(e){}" +
            "el.dispatchEvent(new Event('input',{bubbles:true}));" +
            "el.dispatchEvent(new Event('change',{bubbles:true}));" +
            "var scope=el.parentElement;" +
            "for(var up=0;up<5&&scope;up++){" +
            "var btns=scope.querySelectorAll('input[type=submit],input[type=button],button,a');" +
            "for(var k=0;k<btns.length;k++){" +
            "var b=btns[k];var bt=((b.value||'')+' '+(b.innerText||'')).trim().toLowerCase();" +
            "if(bt.indexOf('tìm')>=0||bt.indexOf('xem')>=0||bt.indexOf('lọc')>=0||bt.indexOf('search')>=0){b.click();return 'btn';}}" +
            "scope=scope.parentElement;}" +
            "if(el.form){el.form.submit();return 'form';}" +
            "return 'set';}}" +
            "return null;}" +
            "var r=tryDoc(document,window);" +
            "if(r) return r;" +
            "var ifs=document.querySelectorAll('iframe');" +
            "for(var f=0;f<ifs.length;f++){try{var ir=tryDoc(ifs[f].contentDocument,ifs[f].contentWindow);if(ir) return 'if:'+ir;}catch(e){}}" +
            "return 'none';})()"

        val jsReadPilotcoTables = "(function(){" +
            "function readDoc(doc){" +
            "if(!doc||!doc.body) return '';" +
            "var parts=[];" +
            "var hdrs=doc.querySelectorAll('h1,h2,h3,h4,h5,.title,.active,strong,b');" +
            "for(var h=0;h<hdrs.length;h++){var ht=(hdrs[h].innerText||'').trim();if(ht.length>=4&&ht.length<=120&&(ht.indexOf('$tomFull')>=0||ht.indexOf('$tomDash')>=0||ht.indexOf('$tomShort')>=0)){parts.push('<h2>'+ht+'</h2>');break;}}" +
            "var tbls=doc.querySelectorAll('table');" +
            "for(var t=0;t<tbls.length;t++){" +
            "var tb=tbls[t];if(tb.querySelector('table')) continue;" +
            "var style=window.getComputedStyle?window.getComputedStyle(tb):null;" +
            "if(style&&(style.display==='none'||style.visibility==='hidden')) continue;" +
            "var prev=tb.previousElementSibling;var st=0;" +
            "while(prev&&st<3){var pt=(prev.innerText||'').trim();if(pt&&pt.length<180){parts.push('<h3>'+pt+'</h3>');break;}prev=prev.previousElementSibling;st++;}" +
            "parts.push(tb.outerHTML);}" +
            "var out=parts.join('\\n');if(out.length>350000)out=out.substring(0,350000);" +
            "return out;}" +
            "var main=readDoc(document);" +
            "var ifs=document.querySelectorAll('iframe');" +
            "for(var f=0;f<ifs.length;f++){try{var ir=readDoc(ifs[f].contentDocument);if(ir)main+='\\n'+ir;}catch(e){}}" +
            "return main;})()"

        fun inspectPilotcoWebView(isFinalAttempt: Boolean) {
            if (webProbeToken != myToken || !isActivityAlive()) return
            val curWv = hiddenScraper ?: return
            val shipsSnapshot = cachedShips.map { JSONObject(it.toString()) }
            val stateSnapshotStr = stateJson.toString()

            curWv.evaluateJavascript(jsReadPilotcoTables) { raw ->
                if (webProbeToken != myToken || !isActivityAlive()) return@evaluateJavascript
                scope.launch(Dispatchers.IO) {
                    try {
                        val html = runCatching { JSONArray("[$raw]").optString(0, "") }.getOrDefault("")
                        val todayHtSigs = shipsSnapshot
                            .filter { it.optString("dateKey") == todayKeySnap && it.optBoolean("fromPilotco", false) }
                            .map { "${it.optString("canonKey")}|${it.optString("type")}|${it.optString("time")}" }
                            .toSet()

                        val htmlHasTomDate = html.contains(tomFull) || html.contains(tomDash) || html.contains(tomShort) || html.contains(tomIso)
                        val tomHt = if (html.isNotBlank() && (htmlHasTomDate || pageReloaded)) {
                            PilotcoRepository.parseTomorrowFromWebHtml(
                                html = "<html><body>$html</body></html>",
                                todayKey = todayKeySnap,
                                tomorrowKey = tomorrowKey,
                                todayPilotcoSigs = todayHtSigs,
                                allowFallbackToTomorrow = htmlHasTomDate || pageReloaded
                            )
                        } else emptyList()

                        if (tomHt.isNotEmpty()) {
                            val allowedKeep = setOf(todayKeySnap, tomorrowKey)
                            val existingCv = shipsSnapshot.filter {
                                it.optBoolean("fromCangVu", false) && allowedKeep.contains(it.optString("dateKey"))
                            }
                            val existingHtToday = shipsSnapshot.filter {
                                it.optBoolean("fromPilotco", false) && it.optString("dateKey") == todayKeySnap
                            }
                            val merged = ShipRepository.mergeAndDeduplicate(existingCv, existingHtToday + tomHt)
                            val arr = JSONArray()
                            for (s in merged) arr.put(s)
                            val updatedState = runCatching { JSONObject(stateSnapshotStr) }.getOrDefault(JSONObject()).apply {
                                put("ships", arr)
                                put("rawPilotcoTomorrowCount", tomHt.size)
                                put("updatedAt", ShipRepository.nowVnTime())
                            }
                            runCatching { applyTimeChangeTracking(updatedState) }
                            mainHandler.post {
                                if (webProbeToken != myToken || !isActivityAlive()) return@post
                                destroyHiddenScraper()
                                applySyncResult(updatedState)
                            }
                        } else if (isFinalAttempt) {
                            finishProbeDeferred()
                        }
                    } catch (_: Throwable) {
                        if (isFinalAttempt) finishProbeDeferred()
                    }
                }
            }
        }

        wv.webViewClient = object : WebViewClient() {
            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(v: WebView?, h: SslErrorHandler?, e: SslError?) {
                val host = Uri.parse(e?.url ?: "").host ?: ""
                if (host.endsWith("cangvuhanghaitphcm.gov.vn") || host.endsWith("pilotcosouth.vn")) h?.proceed() else h?.cancel()
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                if (webProbeToken == myToken) finishProbeDeferred()
                return true
            }

            override fun onPageFinished(v: WebView?, url: String?) {
                if (webProbeToken != myToken || !isActivityAlive()) return
                if (!actionTriggered) {
                    if (initScheduled) return
                    initScheduled = true
                    postManaged(600) {
                        val curWv = hiddenScraper ?: return@postManaged
                        curWv.evaluateJavascript(jsClickPilotcoTomorrow) { rawRes ->
                            if (webProbeToken != myToken || !isActivityAlive()) return@evaluateJavascript
                            val resStr = runCatching { JSONArray("[$rawRes]").optString(0, "") }.getOrDefault("")
                            if (resStr == "none" || resStr.isEmpty()) {
                                // Still inspect once in case Tomorrow rendered dynamically via JS on initial load
                                postManaged(1200) { inspectPilotcoWebView(isFinalAttempt = true) }
                                return@evaluateJavascript
                            }
                            actionTriggered = true
                            postManaged(2000) { inspectPilotcoWebView(isFinalAttempt = false) }
                            postManaged(4200) { inspectPilotcoWebView(isFinalAttempt = false) }
                            postManaged(7000) { inspectPilotcoWebView(isFinalAttempt = true) }
                        }
                    }
                } else {
                    pageReloaded = true
                    postManaged(600) { inspectPilotcoWebView(isFinalAttempt = false) }
                    postManaged(1800) { inspectPilotcoWebView(isFinalAttempt = true) }
                }
            }
        }

        postManaged(11000) { finishProbeDeferred() }
        runCatching { wv.loadUrl(ShipRepository.URL_PILOTCO) }.onFailure { finishProbeDeferred() }
    }

    private fun updateDateTabs(allShips: List<JSONObject>) {
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)

        val todayCount = allShips.count { it.optString("dateKey") == todayKey }
        val tomorrowCount = allShips.count { it.optString("dateKey") == tomorrowKey }

        btnToday.text = "Hôm nay ${ShipRepository.formatDateShort(todayKey)} ($todayCount)"
        btnTomorrow.text = "Ngày mai ${ShipRepository.formatDateShort(tomorrowKey)} ($tomorrowCount)"

        val isToday = selectedDateKey == todayKey
        btnToday.background = bgBox(if (isToday) colBlueBtn else colCard, if (isToday) colAccent else colBorder, if (isToday) 2 else 1, 10)
        btnToday.setTextColor(if (isToday) Color.WHITE else colText)

        btnTomorrow.background = bgBox(if (!isToday) colBlueBtn else colCard, if (!isToday) colAccent else colBorder, if (!isToday) 2 else 1, 10)
        btnTomorrow.setTextColor(if (!isToday) Color.WHITE else colText)
    }

    private fun renderShips() {
        updateDateTabs(cachedShips)

        val byDate = cachedShips.filter { it.optString("dateKey") == selectedDateKey }
        val dayCv = byDate.count { it.optBoolean("fromCangVu", false) }
        val dayHt = byDate.count { it.optBoolean("fromPilotco", false) }

        statNums["in"]?.text = byDate.count { it.optString("type") == "in" }.toString()
        statNums["out"]?.text = byDate.count { it.optString("type") == "out" }.toString()
        statNums["move"]?.text = byDate.count { it.optString("type") == "move" }.toString()

        updatedTv.text = "Cập nhật: " + stateJson.optString("updatedAt", "--").ifBlank { "--" }
        val cutoffH = ParserConfig.current.dualSourceTomorrowHour
        val isTomBeforeCutoff = selectedDateKey != currentTodayKey && ShipRepository.getVnHour() < cutoffH
        sourceStatsTv.text = if (isTomBeforeCutoff) {
            "CV: $dayCv (Ưu tiên <${cutoffH}h)"
        } else {
            "CV: $dayCv • HT: $dayHt"
        }

        val qClean = searchQueryNorm.trim()
        val qCompact = qClean.replace(" ", "").replace("-", "")
        val matched = byDate.filter { s ->
            if (s.optString("type") != activeType) return@filter false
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
            emptyTv.text = when {
                isSyncing || isProbingTomorrow -> "Đang kiểm tra lịch tàu $dayName..."
                searchQueryNorm.isNotBlank() -> "Không tìm thấy tên tàu phù hợp."
                selectedDateKey != currentTodayKey ->
                    if (ShipRepository.getVnHour() < ParserConfig.current.dualSourceTomorrowHour) {
                        "Chưa có dữ liệu từ Cảng vụ cho $dayName.\n(Trước ${ParserConfig.current.dualSourceTomorrowHour}h ưu tiên Cảng vụ; từ ${ParserConfig.current.dualSourceTomorrowHour}h trở đi đồng bộ cả 2 nguồn.)"
                    } else {
                        "Chưa có dữ liệu lịch tàu cho $dayName.\nNhấn Đồng bộ để kiểm tra lại từ cả 2 nguồn."
                    }
                else -> "Chưa có lượt tàu cho $dayName.\nNhấn Đồng bộ để kiểm tra lại."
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

                val metaTv = TextView(this@MainActivity).apply {
                    textSize = 12f
                    setPadding(0, dp(4), 0, 0)
                    setLineSpacing(dp(2).toFloat(), 1f)
                }
                inner.addView(metaTv)
                outer.addView(stripe)
                outer.addView(inner)

                holder = ShipViewHolder(outer, stripe, nameTv, etaTv, rescheduleTv, metaTv)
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

            val metaLines = mutableListOf<String>()
            val route = ship.optString("route").trim()
            val spec = ship.optString("spec").trim()
            if (route.isNotBlank()) metaLines.add("⚓ $route")
            if (spec.isNotBlank()) metaLines.add("📏 $spec")

            if (metaLines.isEmpty()) {
                holder.metaTv.visibility = View.GONE
            } else {
                holder.metaTv.visibility = View.VISIBLE
                holder.metaTv.text = metaLines.joinToString("\n")
                holder.metaTv.setTextColor(colMuted)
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

        // 4. Route Highlight Card
        if (route.isNotBlank()) {
            val routeCard = makeDialogSectionCard()
            routeCard.addView(TextView(this).apply {
                text = "⚓ Tuyến / Cầu bến"
                textSize = 11f
                setTextColor(colMuted)
            })
            routeCard.addView(TextView(this).apply {
                text = route
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(colText)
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
        val sourceLabel = when {
            ship.optBoolean("fromCangVu", false) && ship.optBoolean("fromPilotco", false) -> "Cảng vụ TP.HCM & Hoa tiêu Miền Nam"
            ship.optBoolean("fromPilotco", false) -> "Hoa tiêu Miền Nam"
            ship.optBoolean("fromCangVu", false) -> "Cảng vụ TP.HCM"
            else -> ship.optString("source").trim()
        }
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

        // 6. Action Buttons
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
                "Hoa tiêu: ${PilotcoRepository.lastSyncReport}"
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
        val linksRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        val btnHt = Button(this).apply {
            text = "🌐 Hoa tiêu"
            isAllCaps = false
            textSize = 12f
            setTextColor(colText)
            background = bgBox(colCard, colBorder, 1, 9)
            minHeight = 0; minimumHeight = dp(34)
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(4) }
            setOnClickListener { openUrl(ShipRepository.URL_PILOTCO) }
        }
        val btnCv = Button(this).apply {
            text = "🌐 Cảng vụ"
            isAllCaps = false
            textSize = 12f
            setTextColor(colText)
            background = bgBox(colCard, colBorder, 1, 9)
            minHeight = 0; minimumHeight = dp(34)
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { leftMargin = dp(4) }
            setOnClickListener { openUrl(ShipRepository.URL_CANGVU) }
        }
        linksRow.addView(btnHt); linksRow.addView(btnCv)

        val clearCacheBtn = Button(this).apply {
            text = "🗑 Xóa bộ nhớ đệm & Đồng bộ lại"
            isAllCaps = false
            textSize = 12f
            setTextColor(colRed)
            background = bgBox(Color.argb(24, 239, 68, 68), colRed, 1, 9)
            minHeight = 0; minimumHeight = dp(34)
            layoutParams = LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(8) }
        }
        utilCard.addView(linksRow)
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
            stateJson = JSONObject()
            cachedShips = emptyList()
            nameIndexMap.clear()
            nameCompactMap.clear()
            tomorrowWebProbedDate = ""
            pilotcoTomorrowWebProbedDate = ""
            renderShips()
            dialog.dismiss()
            triggerSync()
        }

        checkBtn.setOnClickListener {
            val repo = repoInput.text.toString().trim().ifBlank { DEFAULT_REPO }
            prefs.edit().putString(K_REPO, repo).apply()
            otaTv.text = "Đang kiểm tra phiên bản mới..."
            dlBtn.visibility = View.GONE; bar.visibility = View.GONE; checkBtn.isEnabled = false
            scope.launch(Dispatchers.IO) {
                val hotRes = ParserConfig.refreshFromRemote(this@MainActivity, repo)
                runOnUiThread { refreshAnnouncementBanner() }
                try {
                    val res = OtaUpdater.checkForUpdate(repo)
                    prefs.edit().putLong(K_LAST_OTA_CHECK, System.currentTimeMillis()).apply()
                    runOnUiThread {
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
                } catch (e: Throwable) {
                    runOnUiThread { dlBtn.isEnabled = true; checkBtn.isEnabled = true; otaTv.text = "❌ ${e.message ?: "Lỗi tải APK"}" }
                }
            }
        }

        dialog.show()
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }
}
