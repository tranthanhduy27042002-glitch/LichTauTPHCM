package com.thanhduy.lichtautphcm

import android.annotation.SuppressLint
import android.content.ClipData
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
import android.webkit.SslErrorHandler
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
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
        const val K_CACHE = "ship_cache_v6"
        const val K_TIME_HIST = "ship_time_hist_v1"
        const val K_REPO = "ota_repo_v1"
        const val K_LIGHT = "light_theme_v1"
        const val DEFAULT_REPO = "tranthanhduy27042002-glitch/LichTauTPHCM"
        const val DAY_CHECK_INTERVAL_MS = 60L * 1000L

        const val SYNC_IDLE = 0
        const val SYNC_LOADING = 1
        const val SYNC_SUCCESS = 2
        const val SYNC_ERROR = 3
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hiddenScraper: WebView? = null
    private var pendingApk: File? = null

    private var stateJson = JSONObject()
    private var cachedShips = listOf<JSONObject>()
    private var currentTodayKey = ShipRepository.getVnDateKey(0)
    private var selectedDateKey = currentTodayKey
    private var activeType = "in"
    private var searchQueryNorm = ""
    private var isLight = false
    private var isSyncing = false
    private var syncUiState = SYNC_IDLE
    private var lastSyncMillis = 0L

    private var otaUrl = ""
    private var otaLabel = ""
    private var otaNotes = ""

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
    private val statNums = LinkedHashMap<String, TextView>()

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

    private val dayAndAutoSyncRunnable = object : Runnable {
        override fun run() {
            checkNewDayOrAutoSync()
            mainHandler.postDelayed(this, DAY_CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ParserConfig.loadCached(this)
        isLight = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(K_LIGHT, false)
        currentTodayKey = ShipRepository.getVnDateKey(0)
        selectedDateKey = currentTodayKey

        buildUi()
        setContentView(rootLayout)
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left + dp(12), bars.top + dp(6), bars.right + dp(12), bars.bottom + dp(6))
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
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }

        // 1. OTA Banner (only shown when a new APK release exists)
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

        // 2. Clean Header Card (no elapsed seconds, no A-Z text, clean meta row)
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
            setOnClickListener { triggerSync() }
        }
        topRow.addView(titleTv); topRow.addView(themeBtn); topRow.addView(settingsBtn); topRow.addView(syncBtn)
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
            selectedDateKey = ShipRepository.getVnDateKey(1)
            renderShips()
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

        // 5. 3 Movement Tabs: Cập cảng | Rời cảng | Dời cảng (NO "Tất cả")
        val statsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        statsRow.addView(buildStatChip("in", "Cập cảng", colIn), chipLp(0, 4))
        statsRow.addView(buildStatChip("out", "Rời cảng", colOut), chipLp(4, 4))
        statsRow.addView(buildStatChip("move", "Dời cảng", colMove), chipLp(4, 0))
        rootLayout.addView(statsRow, mlp(8))

        // 6. Full-width Optimized Search Bar with Clear (✕) and Search (🔍) button (NO source spinner)
        searchBarBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(3), dp(4), dp(3))
        }
        searchInput = EditText(this).apply {
            hint = "Tìm tên tàu, cầu bến, ETA..."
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

        // 7. Recycled ListView (NO bottom footer)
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
            setPadding(dp(6), dp(8), dp(6), dp(8))
            setOnClickListener { activeType = key; updateStatBorders(); renderShips() }
        }
        val tTv = TextView(this).apply {
            text = label
            textSize = 12f
            maxLines = 1
            setTypeface(null, Typeface.BOLD)
            setTextColor(color)
        }
        val numTv = TextView(this).apply {
            text = "0"
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(color)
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

        updateStatBorders()
        updateDateTabs(cachedShips)
    }

    private fun updateStatBorders() {
        for ((k, card) in statCards) {
            val on = k == activeType
            val activeCol = when (k) {
                "out" -> colOut
                "move" -> colMove
                else -> colIn
            }
            card.background = bgBox(colCard, if (on) activeCol else colBorder, if (on) 2 else 1, 12)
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

    private fun refreshAnnouncementBanner() {
        val note = ParserConfig.current.announcement
        if (note.isNotBlank()) {
            announcementTv.text = "📢 $note"
            announcementCard.visibility = View.VISIBLE
        } else {
            announcementCard.visibility = View.GONE
        }
    }

    /**
     * Tracks vessel ETA across syncs for Today & Tomorrow.
     * If a vessel's ETA changes between syncs, automatically marks `isRescheduled = true` (yellow badge).
     */
    private fun applyTimeChangeTracking(data: JSONObject) {
        val arr = data.optJSONArray("ships") ?: return
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val todayKey = currentTodayKey
        val tomorrowKey = ShipRepository.getVnDateKey(1)
        val allowedPrefixes = listOf("$todayKey|", "$tomorrowKey|")

        val histRaw = prefs.getString(K_TIME_HIST, null)
        val oldHist = runCatching { if (!histRaw.isNullOrBlank()) JSONObject(histRaw) else JSONObject() }.getOrDefault(JSONObject())
        val newHist = JSONObject()

        // Keep only Today & Tomorrow entries so storage stays minimal
        val oldKeys = oldHist.keys()
        while (oldKeys.hasNext()) {
            val k = oldKeys.next()
            if (allowedPrefixes.any { k.startsWith(it) }) {
                newHist.put(k, oldHist.optJSONObject(k))
            }
        }

        for (i in 0 until arr.length()) {
            val ship = arr.optJSONObject(i) ?: continue
            if (ship.optBoolean("isCancelled", false)) continue

            val dateKey = ship.optString("dateKey")
            val canon = ship.optString("canonKey").ifBlank { ShipRepository.canonicalShipKey(ship.optString("name")) }
            val curTime = ship.optString("time").trim()
            if (dateKey.isBlank() || canon.isBlank() || curTime.isBlank() || curTime == "00:00") continue

            val key = "$dateKey|$canon"
            val prevRec = newHist.optJSONObject(key)

            if (prevRec == null) {
                val rec = JSONObject().apply {
                    put("lastTime", curTime)
                    put("oldTime", ship.optString("oldTime"))
                    put("changed", ship.optBoolean("isRescheduled", false))
                }
                newHist.put(key, rec)
            } else {
                val prevTime = prevRec.optString("lastTime", "")
                val wasChanged = prevRec.optBoolean("changed", false)
                val storedOld = prevRec.optString("oldTime", "")

                if (prevTime.isNotBlank() && prevTime != curTime) {
                    ship.put("isRescheduled", true)
                    ship.put("oldTime", prevTime)
                    prevRec.put("oldTime", prevTime)
                    prevRec.put("lastTime", curTime)
                    prevRec.put("changed", true)
                } else if (wasChanged || ship.optBoolean("isRescheduled", false)) {
                    ship.put("isRescheduled", true)
                    if (ship.optString("oldTime").isBlank() && storedOld.isNotBlank()) {
                        ship.put("oldTime", storedOld)
                    }
                    prevRec.put("changed", true)
                }
                newHist.put(key, prevRec)
            }
        }

        prefs.edit().putString(K_TIME_HIST, newHist.toString()).apply()
    }

    private fun triggerSync() {
        if (isSyncing) return
        currentTodayKey = ShipRepository.getVnDateKey(0)
        if (selectedDateKey != currentTodayKey && selectedDateKey != ShipRepository.getVnDateKey(1)) {
            selectedDateKey = currentTodayKey
        }
        isSyncing = true
        updateSyncButtonAppearance(SYNC_LOADING)
        val repo = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_REPO, DEFAULT_REPO) ?: DEFAULT_REPO

        // Fire-and-forget hot-rule refresh in background so it NEVER delays ship sync!
        scope.launch(Dispatchers.IO) {
            val ruleRes = ParserConfig.refreshFromRemote(this@MainActivity, repo)
            runOnUiThread {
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

        // Parallel sync of both maritime sources
        scope.launch(Dispatchers.IO) {
            val res = try {
                ShipRepository.fetchAllConcurrent()
            } catch (e: Exception) {
                JSONObject().apply {
                    put("updatedAt", ShipRepository.nowVnTime())
                    put("syncedDateKey", currentTodayKey)
                    put("rawCangVuCount", 0)
                    put("rawPilotcoCount", 0)
                    put("ships", JSONArray())
                    put("errors", JSONArray().put(e.message ?: "Lỗi kết nối mạng"))
                }
            }

            applyTimeChangeTracking(res)

            runOnUiThread {
                lastSyncMillis = System.currentTimeMillis()
                applySyncResult(res)
                isSyncing = false

                val hasShips = (res.optJSONArray("ships")?.length() ?: 0) > 0
                updateSyncButtonAppearance(if (hasShips) SYNC_SUCCESS else SYNC_ERROR)

                if (res.optInt("rawCangVuCount", 0) == 0 && res.optInt("rawPilotcoCount", 0) > 0) {
                    scrapeCangVuBg(res)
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
            rebuildShipListFromState()
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(K_CACHE, data.toString()).apply()
        } else {
            stateJson.put("updatedAt", data.optString("updatedAt", ShipRepository.nowVnTime()))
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
                                applyTimeChangeTracking(base)
                                runOnUiThread { applySyncResult(base) }
                            }
                        }
                        runOnUiThread { hiddenScraper?.destroy(); hiddenScraper = null }
                    }
                }, 1800)
            }
        }
        wv.loadUrl(ShipRepository.URL_CANGVU_PLAN)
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
        sourceStatsTv.text = "CV: $dayCv • HT: $dayHt"

        val matched = byDate.filter { s ->
            if (s.optString("type") != activeType) return@filter false
            if (searchQueryNorm.isBlank()) return@filter true
            val hay = ShipRepository.stripVietnameseDiacritics(
                s.optString("name") + " " +
                    s.optString("route") + " " +
                    s.optString("time") + " " +
                    s.optString("spec") + " " +
                    (if (s.optBoolean("isCancelled", false)) "huy cancel" else "") + " " +
                    (if (s.optBoolean("isRescheduled", false)) "doi gio delay" else "") + " " +
                    (s.optJSONObject("details")?.toString() ?: "")
            )
            hay.contains(searchQueryNorm)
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
            } else if (searchQueryNorm.isNotBlank()) {
                "Không tìm thấy tàu phù hợp với từ khóa."
            } else {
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

                val metaTv = TextView(this@MainActivity).apply {
                    textSize = 12f
                    setPadding(0, dp(5), 0, 0)
                    setLineSpacing(dp(2).toFloat(), 1f)
                }
                inner.addView(metaTv)
                outer.addView(stripe)
                outer.addView(inner)

                holder = ShipViewHolder(outer, stripe, nameTv, etaTv, metaTv)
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
                timeStr.isNotBlank() -> "ETA $timeStr"
                else -> "ETA --:--"
            }

            holder.outer.background = bgBox(colCard, if (isCancelled) colRed else colBorder, 1, 13)
            holder.stripe.background = bgBox(statusColor, radiusDp = 4)

            holder.nameTv.text = ship.optString("name", "Không rõ")
            holder.nameTv.setTextColor(if (isCancelled) colRed else colText)
            holder.nameTv.paintFlags = if (isCancelled) {
                holder.nameTv.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                holder.nameTv.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }

            holder.etaTv.text = etaLabel
            holder.etaTv.setTextColor(statusColor)
            holder.etaTv.background = bgBox(
                Color.argb(42, Color.red(statusColor), Color.green(statusColor), Color.blue(statusColor)),
                radiusDp = 16
            )

            // Clean card body: NO date/time row and NO source row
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

    private fun showDetailDialog(ship: JSONObject) {
        val name = ship.optString("name", "Chi tiết tàu")
        val dateStr = ship.optString("dateDisplay", ShipRepository.formatDateFull(selectedDateKey))
        val timeStr = ship.optString("time").trim().ifBlank { "--:--" }
        val oldTime = ship.optString("oldTime").trim()
        val isCancelled = ship.optBoolean("isCancelled", false)
        val isRescheduled = !isCancelled && ship.optBoolean("isRescheduled", false)
        val typeText = when (ship.optString("type", "in")) {
            "out" -> "Rời cảng"
            "move" -> "Dời cảng"
            else -> "Cập cảng"
        }

        val lines = mutableListOf<String>()
        val copy = mutableListOf("🚢 $name ($typeText - ETA $timeStr)")

        lines.add("• Trạng thái: " + when {
            isCancelled -> "ĐÃ HỦY"
            isRescheduled -> if (oldTime.isNotBlank()) "ĐỔI GIỜ ($oldTime → $timeStr)" else "ĐỔI GIỜ (ETA $timeStr)"
            else -> "$typeText • ETA $timeStr"
        })
        lines.add("• Ngày lịch: $dateStr")

        val details = ship.optJSONObject("details") ?: JSONObject()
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

    private fun makeDialogSectionCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = bgBox(colCardAlt, colBorder, 1, 12)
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

        // Dialog Header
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

        // Section 1: App Info & Color Legend
        val infoCard = makeDialogSectionCard()
        infoCard.addView(TextView(this).apply {
            text = "Thông tin ứng dụng"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colText)
        })
        infoCard.addView(TextView(this).apply {
            text = "Luật đọc: ${ParserConfig.current.rulesVersion} • Phát triển: by ThanhDuy2k2\n" +
                "Chú thích ETA: Vàng = Đổi giờ • Đỏ = Tàu bị hủy"
            textSize = 11.5f
            setTextColor(colMuted)
            setPadding(0, dp(4), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        })
        root.addView(infoCard, mlp(10))

        // Section 2: OTA & Live Rules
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
            else "Tự động kiểm tra luật đọc mới khi đồng bộ. Nhấn Kiểm tra để xem bản APK mới."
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

        // Section 3: Quick Source Links & Cache Reset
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

        // Close Button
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
            renderShips()
            dialog.dismiss()
            triggerSync()
        }

        checkBtn.setOnClickListener {
            val repo = repoInput.text.toString().trim().ifBlank { DEFAULT_REPO }
            prefs.edit().putString(K_REPO, repo).apply()
            otaTv.text = "Đang kiểm tra luật đọc & phiên bản..."
            dlBtn.visibility = View.GONE; bar.visibility = View.GONE; checkBtn.isEnabled = false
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
                            otaTv.text = "$hotLine\n✔️ Đang dùng bản mới nhất v${BuildConfig.VERSION_NAME}."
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

        dialog.show()
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }
}
