package com.thanhduy.lichtautphcm

import kotlinx.coroutines.Dispatchers
import okhttp3.ConnectionPool
import okhttp3.ConnectionSpec
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Comparator
import java.util.Date
import java.util.IdentityHashMap
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.math.abs

object ShipRepository {

    val URL_CANGVU: String get() = ParserConfig.current.urlCangVu
    val URL_CANGVU_PLAN: String get() = ParserConfig.current.urlCangVuPlan
    val URL_CANGVU_API: String get() = ParserConfig.current.urlCangVuApi

    @Volatile
    var lastCangVuActiveUrl: String = ""
        private set

    @Volatile
    var lastSyncDiag: String = "Chưa đồng bộ"
        private set

    private val vnTz: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
    private val viLocale = Locale("vi", "VN")

    private val fullDateRegex = Regex("""(?<!\d)(\d{1,2})[/\-.](\d{1,2})[/\-.](20\d{2}|\d{2})(?!\d)""")
    private val vnTextDateRegex = Regex("""(?i)(?:ngày\s*)?(\d{1,2})\s*(?:tháng|thg)\s*(\d{1,2})(?:\s*(?:năm)?\s*(20\d{2}))?""")
    private val isoDateRegex = Regex("""(?<!\d)(20\d{2})[/\-.](\d{1,2})[/\-.](\d{1,2})(?!\d)""")
    private val shortSlashDateRegex = Regex("""(?<!\d)(\d{1,2})/(\d{1,2})(?!\d)""")
    private val shortDashDateRegex = Regex("""(?<!\d)(\d{1,2})-(\d{1,2})(?!\d)""")
    private val shortDotDateRegex = Regex("""(?<!\d)(\d{1,2})\.(\d{1,2})(?!\d)""")
    private val bareDayRegex = Regex("""^(\d{1,2})$""")
    private val pureSlashDateRegex = Regex("""^\d{1,2}/\d{1,2}$""")
    private val pureDashDateRegex = Regex("""^\d{1,2}-\d{1,2}$""")
    private val pureDotDateRegex = Regex("""^\d{1,2}\.\d{1,2}$""")
    private val updateClauseRegex = Regex("""(?i)(?:\(\s*(?:cập\s*nhật|cap\s*nhat|updated?|ngày\s*lập|ngày\s*đăng)[^)]*\)|(?:[-|;,]\s*)?(?:cập\s*nhật|cap\s*nhat|updated?|ngày\s*lập|ngày\s*đăng)\s*[^-|;\n]{0,40})""")
    private val pureTimeOnlyRegex = Regex("""^\s*([01]?\d|2[0-3])[:hH]([0-5]\d)(?:\s*[-–→/]\s*([01]?\d|2[0-3])[:hH]([0-5]\d))?\s*$""")
    private val pureNumberRegex = Regex("""^\s*[\d.,:/\-–\s]+\s*$""")
    private val timeRegex = Regex("""(?<!\d)([01]?\d|2[0-3])[:hH]([0-5]\d)(?!\d)""")
    private val fourDigitTimeRegex = Regex("""(?<!\d)([01]\d|2[0-3])([0-5]\d)(?!\d)""")
    private val safeIdRegex = Regex("""^[A-Za-z0-9_-]+$""")
    private val diacriticsRegex = Regex("""\p{InCombiningDiacriticalMarks}+""")
    private val leadingSymbolsRegex = Regex("""^[\s*•\-+#.,;:()\[\]]+""")
    private val trailingSymbolsRegex = Regex("""[\s*•]+$""")
    private val trailingParenFlagRegex = Regex("""\s*\([^)]{1,20}\)\s*$""")
    private val trailingCallsignRegex = Regex("""\s*/\s*(?=[A-Z0-9]{3,8}$)(?=.*\d)[A-Z0-9]{3,8}$""", RegexOption.IGNORE_CASE)
    private val leadingZeroNumberRegex = Regex("""(?<![0-9])0+(\d+)""")
    private val vesselPrefixRegex = Regex("""^(?:M/V|MV|M\.V\.?|S/V|SV|TÀU|TAU)\s+""", RegexOption.IGNORE_CASE)
    private val nonAlnumRegex = Regex("""[^a-z0-9]""")
    private val multiSpaceRegex = Regex("""\s+""")
    private val vtWordRegex = Regex("""(^|[\s(\-])vt($|[\s)\-])""")
    private val hasDigitRegex = Regex("""\d""")
    private val numericTokenRegex = Regex("""\d+(?:[.,]\d+)*""")
    private val pilotSuffixInitialRegex = Regex("""^[\p{L}]+\s+[A-Z]$""")
    private val vnDiacriticCharRegex = Regex("""[ÀÁÂÃÈÉÊÌÍÒÓÔÕÙÚĂĐĨŨƠƯẠẢẤẦẨẪẬẮẰẲẴẶẸẺẼẾỀỂỄỆỈỊỌỎỐỒỔỖỘỚỜỞỠỢỤỦỨỪỬỮỰỲỴÝỶỸàáâãèéêìíòóôõùúăđĩũơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵýỷỹ]""")
    private val doPostBackRegex = Regex("""__doPostBack\(\s*\\?['"]([^'"\\]+)\\?['"]\s*,\s*\\?['"]([^'"\\]*)\\?['"]\s*\)""")
    private val webFormOptionsRegex = Regex("""WebForm_PostBackOptions\(\s*\\?['"]([^'"\\]+)\\?['"]\s*,\s*\\?['"]([^'"\\]*)\\?['"]""")
    private val sttTokenRegex = Regex("""^\d+\.?$""")
    private val digitsOnlyRegex = Regex("""^\d+$""")
    private val nonAlnumSplitRegex = Regex("""[^a-z0-9]+""")

    private fun extractPostBackTargetAndArg(attrStr: String): Pair<String, String>? {
        val m1 = doPostBackRegex.find(attrStr)
        if (m1 != null) return m1.groupValues[1] to m1.groupValues[2]
        val m2 = webFormOptionsRegex.find(attrStr)
        if (m2 != null) return m2.groupValues[1] to m2.groupValues[2]
        return null
    }

    private fun resolveFormActionPreservingQuery(pageUrl: String, actionRaw: String): String {
        if (actionRaw.isBlank() || actionRaw == "#") return pageUrl
        val resolved = resolveUrl(pageUrl, actionRaw).ifBlank { return pageUrl }
        if (pageUrl.contains("?") && !resolved.contains("?")) {
            val samePath = runCatching {
                val p1 = URI(pageUrl).path?.trimEnd('/') ?: ""
                val p2 = URI(resolved).path?.trimEnd('/') ?: ""
                p1.equals(p2, ignoreCase = true)
            }.getOrDefault(false)
            if (samePath) return pageUrl
        }
        return resolved
    }

    private class RowspanCarry(
        val text: String,
        val struck: Boolean,
        var remaining: Int
    )

    private class GridRow(
        val cells: List<String>,
        val struckCols: Set<Int>,
        val carriedCols: Set<Int>,
        val physicalCellCount: Int,
        val thCount: Int,
        val rowStruck: Boolean
    )

    data class RescheduleSpan(
        val oldDateKey: String,
        val newDateKey: String,
        val isCrossDay: Boolean
    )

    private data class TimeParseResult(
        val time: String,
        val oldTime: String,
        val rescheduled: Boolean,
        val oldDateKey: String = "",
        val newDateKey: String = ""
    )

    private data class VesselDimensions(
        val loa: String,
        val draft: String,
        val dwt: String,
        val grt: String
    ) {
        val hasAny: Boolean
            get() = loa.isNotEmpty() || draft.isNotEmpty() || dwt.isNotEmpty() || grt.isNotEmpty()
    }

    /**
     * Standard TLS-verified HTTP client used strictly for GitHub OTA & remote rule updates.
     */
    val secureClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
            .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Shared OkHttpClient for Cảng vụ TP.HCM portals & port-5000 Plan API (handles missing intermediate government TLS certs).
     */
    val sharedClient: OkHttpClient by lazy {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        }
        val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()
        val memoryCookieJar = object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                val host = url.host.lowercase(Locale.US)
                val existing = cookieStore.getOrPut(host) { mutableListOf() }
                synchronized(existing) {
                    for (c in cookies) {
                        existing.removeAll { it.name == c.name && it.path == c.path }
                        if (c.expiresAt > System.currentTimeMillis()) {
                            existing.add(c)
                        }
                    }
                }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val host = url.host.lowercase(Locale.US)
                val now = System.currentTimeMillis()
                val out = mutableListOf<Cookie>()
                for ((k, list) in cookieStore) {
                    if (host == k || host.endsWith(".$k")) {
                        synchronized(list) {
                            list.removeAll { it.expiresAt <= now }
                            for (c in list) {
                                if (c.matches(url)) out.add(c)
                            }
                        }
                    }
                }
                return out
            }
        }
        OkHttpClient.Builder()
            .cookieJar(memoryCookieJar)
            .sslSocketFactory(sslContext.socketFactory, trustAll)
            .hostnameVerifier { hostname, session ->
                hostname.endsWith("cangvuhanghaitphcm.gov.vn", ignoreCase = true) ||
                    javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier().verify(hostname, session)
            }
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS, ConnectionSpec.CLEARTEXT))
            .connectionPool(ConnectionPool(4, 30, TimeUnit.SECONDS))
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(14, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Releases idle TCP/TLS sockets immediately when app goes to background so mobile radio enters sleep mode faster.
     */
    fun evictIdleConnections() {
        runCatching { sharedClient.connectionPool.evictAll() }
        runCatching { secureClient.connectionPool.evictAll() }
    }

    fun getVnDateKey(offsetDays: Int = 0): String {
        val cal = Calendar.getInstance(vnTz)
        if (offsetDays != 0) cal.add(Calendar.DAY_OF_MONTH, offsetDays)
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun getVnHour(): Int {
        return Calendar.getInstance(vnTz).get(Calendar.HOUR_OF_DAY)
    }

    fun formatDateShort(dateKey: String): String {
        val parts = dateKey.split("-")
        return if (parts.size == 3) "${parts[2]}/${parts[1]}" else dateKey
    }

    fun formatDateFull(dateKey: String): String {
        val parts = dateKey.split("-")
        return if (parts.size == 3) "${parts[2]}/${parts[1]}/${parts[0]}" else dateKey
    }

    fun formatDateDash(dateKey: String): String {
        val parts = dateKey.split("-")
        return if (parts.size == 3) "${parts[2]}-${parts[1]}-${parts[0]}" else dateKey
    }

    fun addDaysToDateKey(dateKey: String, deltaDays: Int): String {
        val parts = dateKey.split("-")
        if (parts.size != 3) return dateKey
        val y = parts[0].toIntOrNull() ?: return dateKey
        val mo = parts[1].toIntOrNull() ?: return dateKey
        val d = parts[2].toIntOrNull() ?: return dateKey
        return runCatching {
            val cal = Calendar.getInstance(vnTz).apply {
                set(Calendar.YEAR, y)
                set(Calendar.MONTH, mo - 1)
                set(Calendar.DAY_OF_MONTH, d)
                add(Calendar.DAY_OF_MONTH, deltaDays)
            }
            String.format(
                Locale.US,
                "%04d-%02d-%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH)
            )
        }.getOrDefault(dateKey)
    }

    /**
     * Resolves expected date (oldDateKey) and rescheduled date (newDateKey) for a time change.
     * Automatically detects midnight rollover (e.g. 21:00 on 16/12 -> 01:00 on 17/12) when explicit dates aren't separate.
     */
    fun resolveRescheduleDates(
        baseDateKey: String,
        oldTime: String,
        newTime: String,
        explicitOldDateKey: String = "",
        explicitNewDateKey: String = ""
    ): RescheduleSpan {
        val base = baseDateKey.trim()
        val expOld = explicitOldDateKey.trim()
        val expNew = explicitNewDateKey.trim()
        if (expOld.isNotEmpty() && expNew.isNotEmpty()) {
            return RescheduleSpan(expOld, expNew, expOld != expNew)
        }
        if (expOld.isNotEmpty() && base.isNotEmpty() && expOld != base) {
            return RescheduleSpan(expOld, base, true)
        }
        if (expNew.isNotEmpty() && base.isNotEmpty() && expNew != base) {
            return RescheduleSpan(base, expNew, true)
        }
        val oldMin = extractSortMinutes(oldTime)
        val newMin = extractSortMinutes(newTime)
        if (base.isNotEmpty() && oldMin in 0..1439 && newMin in 0..1439 && oldMin != newMin) {
            val diff = oldMin - newMin
            val crossedMidnight = (diff > 12 * 60) || (oldMin >= 18 * 60 && newMin <= 8 * 60 && diff >= 10 * 60)
            if (crossedMidnight) {
                return RescheduleSpan(base, addDaysToDateKey(base, 1), true)
            }
        }
        return RescheduleSpan(base, base, false)
    }

    fun nowVnTime(): String {
        return runCatching {
            val sdf = SimpleDateFormat("HH:mm dd/MM", viLocale).apply { timeZone = vnTz }
            "${sdf.format(Date())} (GMT+7)"
        }.getOrDefault("--")
    }

    /**
     * Exact milliseconds until the next occurrence of [targetHour]:00:02 in Asia/Ho_Chi_Minh (GMT+7).
     */
    fun msUntilNextVnHour(targetHour: Int): Long {
        val now = Calendar.getInstance(vnTz)
        val next = Calendar.getInstance(vnTz).apply {
            set(Calendar.HOUR_OF_DAY, targetHour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 2)
            set(Calendar.MILLISECOND, 0)
            if (!after(now)) {
                add(Calendar.DAY_OF_MONTH, 1)
            }
        }
        return (next.timeInMillis - now.timeInMillis).coerceAtLeast(2_000L)
    }

    fun stripVietnameseDiacritics(input: String): String {
        val replacedD = input.replace('Đ', 'D').replace('đ', 'd')
        val decomposed = Normalizer.normalize(replacedD, Normalizer.Form.NFD)
        return diacriticsRegex.replace(decomposed, "").lowercase(Locale.US)
    }

    fun cleanShipName(rawName: String): String {
        var s = multiSpaceRegex.replace(rawName, " ").trim()
        s = leadingSymbolsRegex.replace(s, "")
        s = trailingSymbolsRegex.replace(s, "")
        val withoutPrefix = vesselPrefixRegex.replace(s, "").trim()
        if (withoutPrefix.length >= 2) {
            s = withoutPrefix
        }
        s = leadingSymbolsRegex.replace(s, "").trim()
        return s.uppercase(viLocale)
    }

    fun canonicalShipKey(rawName: String): String {
        var cleaned = cleanShipName(rawName)
        val withoutFlag = trailingParenFlagRegex.replace(cleaned, "").trim()
        if (withoutFlag.length >= 3) {
            cleaned = withoutFlag
        }
        val withoutCallsign = trailingCallsignRegex.replace(cleaned, "").trim()
        if (withoutCallsign.length >= 3) {
            cleaned = withoutCallsign
        }
        val ascii = stripVietnameseDiacritics(cleaned)
        val normNumbers = leadingZeroNumberRegex.replace(ascii, "$1")
        return nonAlnumRegex.replace(normNumbers, "")
    }

    fun cleanVesselNameForSearch(rawName: String): String {
        var s = cleanShipName(rawName)
        val noFlag = trailingParenFlagRegex.replace(s, "").trim()
        if (noFlag.length >= 2) s = noFlag
        val noCs = trailingCallsignRegex.replace(s, "").trim()
        if (noCs.length >= 2) s = noCs
        return s.trim()
    }

    private fun extractRouteDestination(route: String): String {
        val trimmed = route.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.contains("→")) trimmed.substringAfterLast("→").trim() else trimmed
    }

    fun normalizeRouteCore(route: String): String {
        val dest = extractRouteDestination(route)
        if (dest.isEmpty()) return ""
        var s = stripVietnameseDiacritics(dest)
        s = s.replace("cau cang", " ")
            .replace("ben cang", " ")
            .replace("cang quoc te", " ")
            .replace("cang", " ")
            .replace("ben phao", " ")
            .replace("ben", " ")
            .replace("cau", " ")
            .replace("phao", " ")
            .replace("khu neo", " ")
            .replace("neo dau", " ")
            .replace("neo", " ")
        s = leadingZeroNumberRegex.replace(s, "$1")
        return nonAlnumRegex.replace(s, "")
    }

    /**
     * Checks whether two route/berth strings refer to the same berth/port call (or one is missing).
     * Prevents false "Đổi giờ" alerts when a ship calls two different terminals (e.g. CẦU CẢNG SITV vs TAN.T.2).
     */
    fun areRoutesCompatible(routeA: String, routeB: String): Boolean {
        val a = normalizeRouteCore(routeA)
        val b = normalizeRouteCore(routeB)
        if (a.isEmpty() || b.isEmpty()) return true
        if (a == b) return true
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        if (shorter.length >= 3 && longer.contains(shorter)) return true
        // Token overlap check on meaningful words (length >= 2)
        val stopWords = setOf("cau", "cang", "ben", "phao", "neo", "quoc", "te", "vt", "khu", "thi", "cong", "so")
        val tokA = stripVietnameseDiacritics(extractRouteDestination(routeA))
            .split(nonAlnumSplitRegex).filter { it.length >= 2 && !stopWords.contains(it) }.toSet()
        val tokB = stripVietnameseDiacritics(extractRouteDestination(routeB))
            .split(nonAlnumSplitRegex).filter { it.length >= 2 && !stopWords.contains(it) }.toSet()
        if (tokA.isNotEmpty() && tokB.isNotEmpty() && tokA.any { tokB.contains(it) }) return true
        return false
    }


    fun normalizeNameForSort(rawName: String): String {
        return stripVietnameseDiacritics(cleanShipName(rawName)).trim()
    }

    fun sortShipsAZ(items: List<JSONObject>): List<JSONObject> {
        val byTime = ParserConfig.current.sortMode == "time"
        return items.sortedWith(object : Comparator<JSONObject> {
            override fun compare(a: JSONObject, b: JSONObject): Int {
                if (byTime) {
                    val cmpTimeFirst = a.optInt("sortMinutes", 9999).compareTo(b.optInt("sortMinutes", 9999))
                    if (cmpTimeFirst != 0) return cmpTimeFirst
                }
                val na = normalizeNameForSort(a.optString("name"))
                val nb = normalizeNameForSort(b.optString("name"))
                val cmpName = na.compareTo(nb)
                if (cmpName != 0) return cmpName
                val cmpTime = a.optInt("sortMinutes", 9999).compareTo(b.optInt("sortMinutes", 9999))
                if (cmpTime != 0) return cmpTime
                return a.optString("type").compareTo(b.optString("type"))
            }
        })
    }

    private fun isValidScheduleDate(dateKey: String, validWindow: Set<String>): Boolean {
        return validWindow.contains(dateKey)
    }

    /**
     * Recognizes recent past dates (today - 7 .. today - 1) + active schedule dates (today .. today + 2).
     * Recognizing past 7 days ensures yesterday / older pages & rows are tagged with their TRUE past date
     * and strictly filtered out — instead of returning null and accidentally falling back to Today!
     * Dates older than 7 days (e.g. a 3-week-old original arrival date on a shifting ship) remain ignored.
     */
    private fun buildValidDateWindow(): Set<String> {
        val set = HashSet<String>()
        for (offset in -7..2) {
            set.add(getVnDateKey(offset))
        }
        return set
    }

    private fun buildRecentPastSet(): Set<String> {
        val set = HashSet<String>()
        for (offset in -7..-1) {
            set.add(getVnDateKey(offset))
        }
        return set
    }

    /**
     * Wider window (-30..+3 days) used strictly for page/tab/section/table context dates
     * so any older date tab or section (e.g. yesterday 15/12 or earlier) is recognized as past and skipped completely.
     */
    private fun buildContextDateWindow(): Set<String> {
        val set = HashSet<String>()
        for (offset in -30..3) {
            set.add(getVnDateKey(offset))
        }
        return set
    }

    data class TodaySyncBundle(
        val todayKey: String,
        val tomorrowKey: String,
        val todayShips: List<JSONObject>,
        val earlyTomorrowShips: List<JSONObject>,
        val pageConfirmedTomorrow: Boolean,
        val activeUrl: String,
        val activeHtml: String,
        val activeDoc: Document?,
        val errorMessage: String?
    )

    data class TomorrowFetchOutcome(
        val ships: List<JSONObject>,
        val confirmedFromServer: Boolean
    )

    /**
     * Parses a Cảng vụ page for Today: when the page explicitly confirms Today's date AND does NOT confirm Tomorrow's date
     * (standard single-day Cảng vụ schedule page), lock all rows on that page to Today (`preferDefaultDate = true`)
     * so no stray cell text (e.g. a Dời cảng note mentioning 19/12) can ever leak into Tomorrow and block Phase 2!
     */
    private fun detectPrimaryInputOrTitleDate(doc: Document, validWindow: Set<String>): String? {
        // 1. Date picker input value on Cảng vụ (e.g. <input value="21/12/2026">) is the single source of truth!
        for (inp in doc.select("input[value], option[selected]")) {
            val v = if (inp.tagName().equals("option", ignoreCase = true)) {
                "${inp.text()} ${inp.attr("value")}"
            } else {
                inp.attr("value")
            }
            extractDateKey(v, validWindow, allowShortDate = false)?.let { return it }
        }
        // 2. Main schedule title ("Kế hoạch điều động tàu ngày 21/12/2026")
        for (h in doc.select("h1, h2, h3, h4, .title, .page-title, strong, b, span, div")) {
            if (h.selectFirst("table") != null) continue
            val t = h.text().trim()
            if (t.length in 10..120) {
                val low = t.lowercase(viLocale)
                if (low.contains("kế hoạch") && (low.contains("điều động") || low.contains("ngày"))) {
                    extractDateKey(t, validWindow, allowShortDate = true)?.let { return it }
                }
            }
        }
        return null
    }

    private fun parseCangVuTodayDoc(doc: Document, todayKey: String, tomorrowKey: String): List<JSONObject> {
        val ctxWin = buildContextDateWindow()
        val primaryPageDate = detectPrimaryInputOrTitleDate(doc, ctxWin)
        // On Cảng vụ single-day pages, if the date input/title is Today (or null when default page is Today),
        // ALWAYS lock preferDefaultDate = true so Table 1 (Cập cảng) can NEVER be dropped by stray dates!
        val lockToToday = (primaryPageDate == todayKey) ||
            (primaryPageDate == null && htmlConfirmsDateDoc(doc, todayKey))
        if (primaryPageDate != null && primaryPageDate < todayKey) {
            // Page is still showing yesterday -> return empty so fetchTodayPriority actively queries Today via form!
            return emptyList()
        }
        return parseHtmlTablesDoc(
            doc = doc,
            sourceName = "Cảng vụ TP.HCM",
            defaultDateKey = if (primaryPageDate == tomorrowKey) tomorrowKey else todayKey,
            preferDefaultDate = lockToToday || (primaryPageDate == tomorrowKey)
        )
    }

    data class PlanApiOutcome(
        val ships: List<JSONObject>,
        val ok: Boolean
    )

    private fun isSpaShellUrl(url: String): Boolean {
        val low = url.lowercase(Locale.US)
        return low.contains("kehoach.cangvuhanghaitphcm.gov.vn")
    }

    private fun cleanJsonString(obj: JSONObject, key: String): String {
        if (obj.isNull(key)) return ""
        val raw = obj.optString(key, "").trim()
        if (raw.isEmpty() || raw.equals("null", ignoreCase = true) || raw.equals("none", ignoreCase = true)) {
            return ""
        }
        return multiSpaceRegex.replace(raw, " ")
    }

    private fun cleanJsonNumberRaw(obj: JSONObject, key: String): String {
        if (obj.isNull(key)) return ""
        val v = obj.opt(key) ?: return ""
        val s = v.toString().trim()
        if (s.isEmpty() || s.equals("null", ignoreCase = true) || s.equals("none", ignoreCase = true) || s == "0" || s == "0.0") {
            return ""
        }
        return if (s.endsWith(".0")) s.removeSuffix(".0") else s
    }

    private fun cleanJsonMeasure(
        obj: JSONObject,
        key: String,
        minVal: Double,
        maxVal: Double,
        integerPreferred: Boolean = false
    ): String {
        if (obj.isNull(key)) return ""
        val raw = obj.opt(key)?.toString()?.trim().orEmpty()
        if (raw.isEmpty() || raw.equals("null", ignoreCase = true) || raw.equals("none", ignoreCase = true)) {
            return ""
        }
        val num = raw.replace(',', '.').toDoubleOrNull()
        if (num != null) {
            if (num < minVal || num > maxVal) return ""
            if (integerPreferred || num == num.toLong().toDouble()) {
                return num.toLong().toString()
            }
            return String.format(Locale.US, "%.2f", num).trimEnd('0').trimEnd('.')
        }
        return parseNumericMeasure(raw, minVal, maxVal, allowThousandDot = integerPreferred)
    }

    private fun extractNormalizedTime(raw: String): String {
        if (raw.isBlank()) return ""
        val m = timeRegex.find(raw)
        if (m != null) {
            return "${m.groupValues[1].padStart(2, '0')}:${m.groupValues[2]}"
        }
        val m4 = fourDigitTimeRegex.find(raw)
        if (m4 != null) {
            val asInt = m4.value.toIntOrNull() ?: 0
            if (asInt !in 2020..2035) {
                return "${m4.groupValues[1]}:${m4.groupValues[2]}"
            }
        }
        return ""
    }

    /**
     * Queries Cảng vụ TP.HCM's official JSON schedule API (`apikehoach.cangvuhanghaitphcm.gov.vn:5000/api/cangvu/getDSTau4?ngay=DD/MM/YYYY`).
     * Works with a single fast HTTP GET (~1s), requires no ASP.NET __VIEWSTATE or WebView JS, and returns structured movement records:
     * - idloai=1 (DEN) -> Cập cảng ("in")
     * - idloai=2 (DI) -> Rời cảng ("out")
     * - idloai=4 (DI_CHUYEN) -> Dời cảng ("move")
     */
    fun fetchFromPlanApi(targetDateKey: String): PlanApiOutcome {
        val apiBase = URL_CANGVU_API.trim()
        if (!apiBase.startsWith("http")) return PlanApiOutcome(emptyList(), ok = false)
        val dateParam = formatDateFull(targetDateKey)
        val httpUrl = apiBase.toHttpUrlOrNull()?.newBuilder()
            ?.setQueryParameter("ngay", dateParam)
            ?.build()
            ?: return PlanApiOutcome(emptyList(), ok = false)

        val req = Request.Builder()
            .url(httpUrl)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "application/json, text/plain, */*")
            .header("Origin", "https://kehoach.cangvuhanghaitphcm.gov.vn")
            .header("Referer", "https://kehoach.cangvuhanghaitphcm.gov.vn/home")
            .header("Cache-Control", "no-cache")
            .build()

        return runCatching {
            sharedClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use PlanApiOutcome(emptyList(), ok = false)
                val bodyStr = resp.body?.string()?.trim().orEmpty()
                if (!bodyStr.startsWith("{")) return@use PlanApiOutcome(emptyList(), ok = false)
                val parsed = parsePlanApiJson(bodyStr, targetDateKey) ?: return@use PlanApiOutcome(emptyList(), ok = false)
                PlanApiOutcome(parsed, ok = true)
            }
        }.getOrDefault(PlanApiOutcome(emptyList(), ok = false))
    }

    fun parsePlanApiJson(bodyStr: String, targetDateKey: String): List<JSONObject>? {
        val root = runCatching { JSONObject(bodyStr) }.getOrNull() ?: return null
        if (root.has("success") && !root.optBoolean("success", true)) return null
        val dataArr = root.optJSONArray("data") ?: return null

        val ctxWin = buildContextDateWindow()
        val out = mutableListOf<JSONObject>()
        val skipNames = ParserConfig.current.skipShipNames

        for (i in 0 until dataArr.length()) {
            val row = dataArr.optJSONObject(i) ?: continue
            val idLoai = row.optInt("idloai", 0)
            val srcType = cleanJsonString(row, "source_type").uppercase(Locale.US)
            val convDen = row.optBoolean("converted_from_den", false)
            val convMove = row.optBoolean("converted_from_dichuyen", false)

            val moveType = when {
                idLoai == 1 || srcType == "DEN" || convDen -> "in"
                idLoai == 2 || srcType == "DI" -> "out"
                idLoai == 4 || srcType == "DI_CHUYEN" || convMove -> "move"
                else -> continue // Strictly exclude idloai=3 (NEO - long-term anchored ships)
            }

            val ngaysosanh = cleanJsonString(row, "ngaysosanh")
            if (ngaysosanh.isNotEmpty()) {
                val explicitDate = extractDateKey(ngaysosanh, ctxWin, allowShortDate = false)
                if (explicitDate != null && explicitDate != targetDateKey) {
                    continue
                }
            } else if (convDen || convMove) {
                continue
            }

            val rawName = cleanJsonString(row, "ten_tau")
            val name = cleanShipName(rawName)
            val nameLow = name.lowercase(viLocale).trim()
            if (name.length < 2 || skipNames.any { nameLow == it } || name.matches(digitsOnlyRegex)) continue

            val pobTime = if (moveType == "in") {
                extractNormalizedTime(cleanJsonString(row, "ngay_roi").ifBlank { cleanJsonString(row, "gio_roi") })
            } else {
                ""
            }
            val rawPrimaryTime = when (moveType) {
                "in" -> cleanJsonString(row, "ngay_den").ifBlank { cleanJsonString(row, "gio_den") }
                "out" -> cleanJsonString(row, "ngay_roi").ifBlank { cleanJsonString(row, "gio_roi") }
                else -> cleanJsonString(row, "ngay_doi")
            }
            val primaryExtracted = extractNormalizedTime(rawPrimaryTime)
            val fallbackNs = extractNormalizedTime(ngaysosanh)
            val timeStr = when {
                primaryExtracted.isNotEmpty() -> primaryExtracted
                moveType == "in" && pobTime.isNotEmpty() && fallbackNs == pobTime -> ""
                else -> fallbackNs
            }
            val sortMin = extractSortMinutes(timeStr)

            val cauPhao = cleanJsonString(row, "cau_phao").ifBlank { cleanJsonString(row, "ten_cang") }
            val tuCau = cleanJsonString(row, "tu_cau_phao")
            val denCau = cleanJsonString(row, "den_cau_phao")
            val route = if (moveType == "move") {
                listOf(tuCau, denCau).filter { it.isNotEmpty() }.distinct().joinToString(" → ").ifBlank { cauPhao }
            } else {
                cauPhao.ifBlank { listOf(tuCau, denCau).filter { it.isNotEmpty() }.distinct().joinToString(" → ") }
            }

            val loa = cleanJsonMeasure(row, "loa", 5.0, 450.0)
            val draft = cleanJsonMeasure(row, "mon_nuoc_lai", 0.3, 25.0)
            val dwt = cleanJsonMeasure(row, "dwt", 10.0, 600000.0, integerPreferred = true)
            val grt = cleanJsonMeasure(row, "grt", 10.0, 400000.0, integerPreferred = true)

            val specParts = mutableListOf<String>()
            if (loa.isNotEmpty()) specParts.add("Dài: $loa")
            if (draft.isNotEmpty()) specParts.add("Mớn: $draft")
            if (dwt.isNotEmpty()) specParts.add("DWT: $dwt")
            if (grt.isNotEmpty()) specParts.add("GRT: $grt")
            val spec = specParts.joinToString(" • ")

            val channel = cleanJsonString(row, "tuyen_luong")
            val agency = cleanJsonString(row, "dai_ly")
            val flag = cleanJsonString(row, "quoc_tich")
            val callsign = cleanJsonString(row, "ho_hieu")
            val pilot = cleanJsonString(row, "hoa_tieu")
            val tug = cleanJsonString(row, "tau_lai")
            val cargo = cleanJsonString(row, "ten_hang_hoa")
            val cargoQty = cleanJsonNumberRaw(row, "sl_hang_hoa")
            val imo = cleanJsonNumberRaw(row, "imo")
            val mmsi = cleanJsonNumberRaw(row, "mmsi")
            val plannedDepDate = cleanJsonString(row, "ngay_di")
            val plannedDepTime = extractNormalizedTime(cleanJsonString(row, "gio_di"))

            val details = JSONObject().apply {
                if (flag.isNotEmpty()) put("Quốc tịch", flag)
                if (callsign.isNotEmpty()) put("Hô hiệu", callsign)
                if (imo.isNotEmpty()) put("Số IMO", imo)
                if (mmsi.isNotEmpty()) put("MMSI", mmsi)
                if (loa.isNotEmpty()) put("Chiều dài (LOA)", "${loa}m")
                if (draft.isNotEmpty()) put("Mớn nước", "${draft}m")
                if (dwt.isNotEmpty()) put("Trọng tải (DWT)", dwt)
                if (grt.isNotEmpty()) put("Dung tích (GRT)", grt)
                when (moveType) {
                    "in" -> {
                        if (timeStr.isNotEmpty()) put("Dự kiến đến VT", timeStr)
                        if (pobTime.isNotEmpty()) put("Thời gian rời VT", pobTime)
                        if (route.isNotEmpty()) put("Vị trí neo đậu", route)
                    }
                    "out" -> {
                        if (route.isNotEmpty()) put("Vị trí neo đậu", route)
                        if (timeStr.isNotEmpty()) put("Giờ rời cảng", "$timeStr (${formatDateFull(targetDateKey)})")
                    }
                    "move" -> {
                        if (tuCau.isNotEmpty()) put("Từ vị trí", tuCau)
                        if (denCau.isNotEmpty()) put("Đến vị trí", denCau)
                        if (timeStr.isNotEmpty()) put("Giờ di chuyển", "$timeStr (${formatDateFull(targetDateKey)})")
                    }
                }
                if (plannedDepDate.isNotEmpty() || plannedDepTime.isNotEmpty()) {
                    put("Dự kiến rời cảng", listOf(plannedDepTime, plannedDepDate).filter { it.isNotEmpty() }.joinToString(" "))
                }
                if (cargo.isNotEmpty() && !cargo.equals("NIL", ignoreCase = true)) {
                    put("Hàng hóa", if (cargoQty.isNotEmpty()) "$cargo ($cargoQty)" else cargo)
                } else if (cargo.equals("NIL", ignoreCase = true)) {
                    put("Hàng hóa", "NIL")
                }
                if (channel.isNotEmpty()) put("Tuyến luồng", channel)
                if (pilot.isNotEmpty()) put("Hoa tiêu", pilot)
                if (tug.isNotEmpty()) put("Tàu lai", tug)
                if (agency.isNotEmpty()) put("Đại lý", agency)
            }

            val item = JSONObject().apply {
                put("source", "Cảng vụ TP.HCM")
                put("fromCangVu", true)
                put("fromPlanApi", true)
                put("canonKey", canonicalShipKey(name))
                put("dateKey", targetDateKey)
                put("dateDisplay", formatDateFull(targetDateKey))
                put("hasExplicitRowDate", true)
                put("type", moveType)
                put("typeExplicit", true)
                put("name", name)
                put("time", timeStr)
                put("leaveVtTime", pobTime)
                put("oldTime", "")
                put("oldDateKey", "")
                put("newDateKey", "")
                put("isRescheduled", false)
                put("isCancelled", false)
                put("sortMinutes", sortMin)
                put("route", route)
                put("channel", channel)
                put("agency", agency)
                put("flag", flag)
                put("callsign", callsign)
                put("loa", loa)
                put("draft", draft)
                put("dwt", dwt)
                put("grt", grt)
                put("spec", spec)
                put("details", details)
            }
            out.add(item)
        }
        return deduplicateAndSortCangVu(out)
    }

    /**
     * Smart-merges HTML table records (which preserve multi-call rows, strike-through cancellations, and reschedule notes)
     * with Official Plan API JSON records (which provide reliable Tomorrow sync + tug/IMO/MMSI/cargo metadata)
     * without creating duplicate cards when a ship's time slightly changed.
     */
    fun mergeHtmlAndApiShips(htmlShips: List<JSONObject>, apiShips: List<JSONObject>): List<JSONObject> {
        if (htmlShips.isEmpty()) return deduplicateAndSortCangVu(apiShips)
        if (apiShips.isEmpty()) return deduplicateAndSortCangVu(htmlShips)

        val baseHtml = deduplicateAndSortCangVu(htmlShips)
        val byGroup = HashMap<String, MutableList<JSONObject>>()
        for (h in baseHtml) {
            val canon = h.optString("canonKey").ifBlank { canonicalShipKey(h.optString("name")) }
            val gk = "${h.optString("dateKey")}|${h.optString("type")}|$canon"
            byGroup.getOrPut(gk) { mutableListOf() }.add(h)
        }

        val extras = mutableListOf<JSONObject>()
        for (api in apiShips) {
            val canon = api.optString("canonKey").ifBlank { canonicalShipKey(api.optString("name")) }
            val gk = "${api.optString("dateKey")}|${api.optString("type")}|$canon"
            val candidates = byGroup[gk]
            val apiRoute = api.optString("route")
            val match = candidates?.firstOrNull { cand ->
                areRoutesCompatible(cand.optString("route"), apiRoute)
            }
            if (match != null) {
                for (field in listOf("loa", "draft", "dwt", "grt", "spec", "channel", "agency", "flag", "callsign", "route", "leaveVtTime")) {
                    if (match.optString(field).isBlank() && api.optString(field).isNotBlank()) {
                        match.put(field, api.optString(field))
                    }
                }
                val mTime = match.optString("time").trim()
                val aTime = api.optString("time").trim()
                if ((mTime.isBlank() || mTime == "00:00") && aTime.isNotBlank() && aTime != "00:00") {
                    match.put("time", aTime)
                    match.put("sortMinutes", extractSortMinutes(aTime))
                }
                val mDetails = match.optJSONObject("details") ?: JSONObject().also { match.put("details", it) }
                val aDetails = api.optJSONObject("details")
                if (aDetails != null) {
                    val existingKeysLow = HashSet<String>()
                    val mk = mDetails.keys()
                    while (mk.hasNext()) existingKeysLow.add(mk.next().lowercase(viLocale).trim())
                    val ak = aDetails.keys()
                    while (ak.hasNext()) {
                        val k = ak.next()
                        val kLow = k.lowercase(viLocale).trim()
                        val v = aDetails.optString(k).trim()
                        if (v.isNotBlank() && !existingKeysLow.contains(kLow)) {
                            mDetails.put(k, v)
                            existingKeysLow.add(kLow)
                        }
                    }
                }
            } else {
                extras.add(api)
            }
        }
        return deduplicateAndSortCangVu(baseHtml + extras)
    }

    /**
     * Phase 1 (Priority): Loads TODAY's schedule from Cảng vụ TP.HCM as fast as possible (1 HTTP GET, 1 DOM parse)
     * without waiting for Tomorrow's POST/AJAX queries, and falls back to the Official JSON API if HTML is unreachable.
     */
    fun fetchTodayPriority(
        todayKey: String = getVnDateKey(0),
        tomorrowKey: String = getVnDateKey(1)
    ): TodaySyncBundle {
        val allowedDates = setOf(todayKey, tomorrowKey)
        val combined = mutableListOf<JSONObject>()
        val seen = HashSet<String>()

        val primaryUrl = lastCangVuActiveUrl.takeIf { it.startsWith("http") && !isSpaShellUrl(it) } ?: URL_CANGVU
        var activeUrl = primaryUrl
        var activeHtml = ""
        var activeDoc: Document? = null

        val loadRes = runCatching {
            val h = runCatching { downloadHtml(primaryUrl) }.getOrElse {
                if (primaryUrl != URL_CANGVU) {
                    activeUrl = URL_CANGVU
                    downloadHtml(URL_CANGVU)
                } else {
                    throw it
                }
            }
            activeHtml = h
            val d = Jsoup.parse(h, activeUrl)
            activeDoc = d
            appendUnique(combined, seen, parseCangVuTodayDoc(d, todayKey, tomorrowKey))

            if (combined.isEmpty() && activeUrl != URL_CANGVU) {
                runCatching {
                    val fbHtml = downloadHtml(URL_CANGVU)
                    val fbDoc = Jsoup.parse(fbHtml, URL_CANGVU)
                    val fbParsed = parseCangVuTodayDoc(fbDoc, todayKey, tomorrowKey)
                    if (fbParsed.isNotEmpty()) {
                        activeUrl = URL_CANGVU
                        activeHtml = fbHtml
                        activeDoc = fbDoc
                        appendUnique(combined, seen, fbParsed)
                    }
                }
            }

            val curDocForIframe = activeDoc
            if (combined.isEmpty() && curDocForIframe != null) {
                for (iframe in curDocForIframe.select("iframe[src]").take(2)) {
                    val src = iframe.absUrl("src").ifBlank { resolveUrl(activeUrl, iframe.attr("src")) }
                    if (src.startsWith("http") && !isSpaShellUrl(src)) {
                        runCatching {
                            val subHtml = downloadHtml(src)
                            val subDoc = Jsoup.parse(subHtml, src)
                            val subParsed = parseCangVuTodayDoc(subDoc, todayKey, tomorrowKey)
                            if (subParsed.isNotEmpty()) {
                                activeUrl = src
                                activeHtml = subHtml
                                activeDoc = subDoc
                                appendUnique(combined, seen, subParsed)
                            }
                        }
                        if (combined.isNotEmpty()) break
                    }
                }
            }

            if (combined.isEmpty() && activeUrl != URL_CANGVU_PLAN && !isSpaShellUrl(URL_CANGVU_PLAN)) {
                runCatching {
                    val planHtml = downloadHtml(URL_CANGVU_PLAN)
                    val planDoc = Jsoup.parse(planHtml, URL_CANGVU_PLAN)
                    val planParsed = parseCangVuTodayDoc(planDoc, todayKey, tomorrowKey)
                    if (planParsed.isNotEmpty()) {
                        activeUrl = URL_CANGVU_PLAN
                        activeHtml = planHtml
                        activeDoc = planDoc
                        appendUnique(combined, seen, planParsed)
                    }
                }
            }

            lastCangVuActiveUrl = activeUrl

            // If default page was still displaying yesterday's date (0 Today ships), actively query Today via form
            val docForTodayForm = activeDoc
            if (combined.none { it.optString("dateKey") == todayKey } && docForTodayForm != null) {
                val yesterdayKey = getVnDateKey(-1)
                submitFormCandidatesLazily(docForTodayForm, activeUrl, todayKey, yesterdayKey) { formHtml ->
                    val fDoc = Jsoup.parse(formHtml, activeUrl)
                    if (htmlConfirmsDateDoc(fDoc, todayKey)) {
                        val parsedToday = parseHtmlTablesDoc(fDoc, "Cảng vụ TP.HCM", defaultDateKey = todayKey, preferDefaultDate = true)
                            .filter { it.optString("dateKey") == todayKey }
                        if (parsedToday.isNotEmpty()) {
                            activeHtml = formHtml
                            activeDoc = fDoc
                            appendUnique(combined, seen, parsedToday)
                            true
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                }
            }
        }

        var errMsg = loadRes.exceptionOrNull()?.let { "Cảng vụ: ${it.message ?: "Lỗi kết nối"}" }
        var valid = deduplicateAndSortCangVu(combined.filter { allowedDates.contains(it.optString("dateKey")) })
        var todayList = valid.filter { it.optString("dateKey") == todayKey }
        val earlyTomList = valid.filter { it.optString("dateKey") == tomorrowKey }

        // Rescue fallback: if HTML portal returned 0 Today ships (timeout / firewall / un-updated form), query Official JSON API
        if (todayList.isEmpty()) {
            val apiToday = fetchFromPlanApi(todayKey)
            if (apiToday.ok) {
                errMsg = null
                if (apiToday.ships.isNotEmpty()) {
                    todayList = apiToday.ships
                }
            }
        }

        val finalDoc = activeDoc
        val pageConfirmedTom = finalDoc != null && htmlConfirmsDateDoc(finalDoc, tomorrowKey) && earlyTomList.isNotEmpty()

        return TodaySyncBundle(
            todayKey = todayKey,
            tomorrowKey = tomorrowKey,
            todayShips = todayList,
            earlyTomorrowShips = if (pageConfirmedTom) earlyTomList else emptyList(),
            pageConfirmedTomorrow = pageConfirmedTom,
            activeUrl = activeUrl,
            activeHtml = activeHtml,
            activeDoc = finalDoc,
            errorMessage = errMsg
        )
    }

    /**
     * Phase 2 (Background): Fetches TOMORROW's schedule combining:
     * 1) Cảng vụ TP.HCM's Official JSON REST API (`getDSTau4?ngay=DD/MM/YYYY`) — instant, ViewState-free, 100% reliable!
     * 2) Cảng vụ HTML portal ASP.NET schedule tables — smart-merged to preserve strike-through cancellations & notes!
     */
    fun fetchTomorrowFromBundle(bundle: TodaySyncBundle): TomorrowFetchOutcome {
        val apiOutcome = fetchFromPlanApi(bundle.tomorrowKey)

        if (bundle.pageConfirmedTomorrow && bundle.earlyTomorrowShips.isNotEmpty()) {
            val mergedEarly = mergeHtmlAndApiShips(bundle.earlyTomorrowShips, apiOutcome.ships)
            return TomorrowFetchOutcome(mergedEarly, confirmedFromServer = true)
        }

        var htmlTomShips: List<JSONObject> = emptyList()
        var htmlConfirmedEmpty = false

        val baseDoc = bundle.activeDoc
        if (baseDoc != null && bundle.activeHtml.isNotBlank()) {
            val tomRes = runCatching {
                tryFetchTomorrowFromPage(
                    baseDoc = baseDoc,
                    baseHtml = bundle.activeHtml,
                    baseUrl = bundle.activeUrl,
                    sourceName = "Cảng vụ TP.HCM",
                    todayItems = bundle.todayShips,
                    todayKey = bundle.todayKey,
                    tomorrowKey = bundle.tomorrowKey
                )
            }.getOrNull()

            if (tomRes != null) {
                if (tomRes.ships.isNotEmpty()) {
                    htmlTomShips = tomRes.ships.filter { it.optString("dateKey") == bundle.tomorrowKey }
                } else if (tomRes.confirmedEmpty) {
                    htmlConfirmedEmpty = true
                }
            }
        }

        if (htmlTomShips.isEmpty() && !htmlConfirmedEmpty && bundle.activeUrl != URL_CANGVU_PLAN && !isSpaShellUrl(URL_CANGVU_PLAN)) {
            val planRes = runCatching {
                val planHtml = downloadHtml(URL_CANGVU_PLAN)
                val planDoc = Jsoup.parse(planHtml, URL_CANGVU_PLAN)
                tryFetchTomorrowFromPage(
                    baseDoc = planDoc,
                    baseHtml = planHtml,
                    baseUrl = URL_CANGVU_PLAN,
                    sourceName = "Cảng vụ TP.HCM",
                    todayItems = bundle.todayShips,
                    todayKey = bundle.todayKey,
                    tomorrowKey = bundle.tomorrowKey
                )
            }.getOrNull()
            if (planRes != null) {
                if (planRes.ships.isNotEmpty()) {
                    htmlTomShips = planRes.ships.filter { it.optString("dateKey") == bundle.tomorrowKey }
                } else if (planRes.confirmedEmpty) {
                    htmlConfirmedEmpty = true
                }
            }
        }

        val merged = mergeHtmlAndApiShips(htmlTomShips, apiOutcome.ships)
        if (merged.isNotEmpty()) {
            return TomorrowFetchOutcome(merged, confirmedFromServer = true)
        }
        val confirmed = apiOutcome.ok || htmlConfirmedEmpty
        return TomorrowFetchOutcome(emptyList(), confirmedFromServer = confirmed)
    }

    fun buildSyncPayload(
        todayKey: String,
        tomorrowKey: String,
        shipsList: List<JSONObject>,
        errorMessage: String? = null
    ): JSONObject {
        val cleaned = deduplicateAndSortCangVu(
            shipsList.filter {
                val dk = it.optString("dateKey")
                dk == todayKey || dk == tomorrowKey
            }
        )
        val ships = JSONArray()
        for (item in cleaned) ships.put(item)

        val cvTodayCount = cleaned.count { it.optString("dateKey") == todayKey }
        val cvTomCount = cleaned.count { it.optString("dateKey") == tomorrowKey }
        val errors = JSONArray()
        if (!errorMessage.isNullOrBlank()) errors.put(errorMessage)

        lastSyncDiag = "Hôm nay: $cvTodayCount • Ngày mai: $cvTomCount"
        return JSONObject().apply {
            put("updatedAt", nowVnTime())
            put("syncedDateKey", todayKey)
            put("rawCangVuCount", cleaned.size)
            put("rawCangVuTodayCount", cvTodayCount)
            put("rawCangVuTomorrowCount", cvTomCount)
            put("ships", ships)
            put("errors", errors)
        }
    }

    suspend fun fetchAllConcurrent(): JSONObject {
        val todayKey = getVnDateKey(0)
        val tomorrowKey = getVnDateKey(1)
        val bundle = fetchTodayPriority(todayKey, tomorrowKey)
        val tomOutcome = fetchTomorrowFromBundle(bundle)
        val err = if (bundle.todayShips.isNotEmpty() || tomOutcome.ships.isNotEmpty()) null else bundle.errorMessage
        return buildSyncPayload(todayKey, tomorrowKey, bundle.todayShips + tomOutcome.ships, err)
    }

    fun deduplicateAndSortCangVu(cangvuRaw: List<JSONObject>): List<JSONObject> {
        val byKey = LinkedHashMap<String, JSONObject>()
        for (raw in cangvuRaw) {
            val copy = raw
            copy.put("source", "Cảng vụ TP.HCM")
            copy.put("fromCangVu", true)
            val canon = canonicalShipKey(copy.optString("name"))
            if (canon.isEmpty()) continue
            copy.put("canonKey", canon)

            val dateKey = copy.optString("dateKey")
            val type = copy.optString("type")
            val timePart = copy.optString("time").trim()
            val routePart = copy.optString("route").trim().lowercase(viLocale)
            val slotKey = if (timePart.isNotBlank()) timePart else routePart
            val key = "$dateKey|$type|$canon|$slotKey"

            val existing = byKey[key]
            if (existing == null) {
                byKey[key] = copy
            } else {
                byKey[key] = mergeSameSourceDuplicate(existing, copy)
            }
        }
        return sortShipsAZ(byKey.values.toList())
    }

    private fun mergeSameSourceDuplicate(a: JSONObject, b: JSONObject): JSONObject {
        val winner = if (recordRichness(b) > recordRichness(a)) b else a
        val loser = if (winner === b) a else b
        if (loser.optBoolean("isCancelled", false)) winner.put("isCancelled", true)
        if (loser.optBoolean("isRescheduled", false)) {
            winner.put("isRescheduled", true)
            if (winner.optString("oldTime").isBlank() && loser.optString("oldTime").isNotBlank()) {
                winner.put("oldTime", loser.optString("oldTime"))
            }
            if (winner.optString("oldDateKey").isBlank() && loser.optString("oldDateKey").isNotBlank()) {
                winner.put("oldDateKey", loser.optString("oldDateKey"))
            }
            if (winner.optString("newDateKey").isBlank() && loser.optString("newDateKey").isNotBlank()) {
                winner.put("newDateKey", loser.optString("newDateKey"))
            }
        }
        val winTime = winner.optString("time").trim()
        val loseTime = loser.optString("time").trim()
        if ((winTime.isBlank() || winTime == "00:00") && loseTime.isNotBlank() && loseTime != "00:00") {
            winner.put("time", loseTime)
            winner.put("sortMinutes", extractSortMinutes(loseTime))
        }
        for (field in listOf("loa", "draft", "dwt", "grt", "leaveVtTime")) {
            if (winner.optString(field).isBlank() && loser.optString(field).isNotBlank()) {
                winner.put(field, loser.optString(field))
            }
        }
        return winner
    }

    private fun recordRichness(obj: JSONObject): Int {
        var score = 0
        val t = obj.optString("time")
        if (t.isNotBlank() && t != "00:00") score += 4
        if (obj.optString("route").contains("→")) score += 3 else if (obj.optString("route").isNotBlank()) score += 1
        if (obj.optString("loa").isNotBlank()) score += 2
        if (obj.optString("draft").isNotBlank()) score += 2
        if (obj.optString("dwt").isNotBlank()) score += 2
        if (obj.optString("grt").isNotBlank()) score += 2
        score += (obj.optJSONObject("details")?.length() ?: 0)
        return score
    }

    // ==================== MULTI-DAY (TODAY + TOMORROW) FETCHING ====================

    private fun buildShipSignatures(items: List<JSONObject>): Set<String> {
        val set = HashSet<String>()
        for (it in items) {
            set.add("${canonicalShipKey(it.optString("name"))}|${it.optString("type")}|${it.optString("time")}")
        }
        return set
    }

    private fun htmlConfirmsDate(html: String, targetDateKey: String): Boolean {
        return htmlConfirmsDateDoc(Jsoup.parse(html), targetDateKey)
    }

    private fun htmlConfirmsDateDoc(doc: Document, targetDateKey: String): Boolean {
        val fullSlash = formatDateFull(targetDateKey)
        val fullDash = formatDateDash(targetDateKey)
        val shortSlash = formatDateShort(targetDateKey)
        val parts = targetDateKey.split("-")
        val dayNum = parts.getOrElse(2) { "" }.toIntOrNull()
        val monNum = parts.getOrElse(1) { "" }.toIntOrNull()
        val vnShort = if (dayNum != null && monNum != null) "$dayNum tháng $monNum" else ""

        // 1. Check date inputs / selected options first (highest confidence)
        for (inp in doc.select("input[value], option[selected]")) {
            val v = if (inp.tagName().equals("option", ignoreCase = true)) {
                inp.text() + " " + inp.attr("value")
            } else {
                inp.attr("value")
            }
            if (v.contains(fullSlash) || v.contains(fullDash) || v.contains(targetDateKey)) {
                return true
            }
        }
        // 2. Check schedule headings / captions / active tabs
        for (h in doc.select("h1, h2, h3, h4, h5, .title, .page-title, .active, caption, strong, b, button, a")) {
            val t = h.text().trim()
            if (t.length > 220) continue
            val low = t.lowercase(viLocale)
            if (t.contains(fullSlash) || t.contains(fullDash) || t.contains(targetDateKey)) {
                return true
            }
            if (vnShort.isNotEmpty() && low.contains(vnShort)) {
                return true
            }
            if (t.length <= 120 && (low.contains("kế hoạch") || low.contains("điều động") || low.contains("ngày")) && t.contains(shortSlash)) {
                return true
            }
        }
        return false
    }

    private fun isEffectivelySameHtml(baseHtml: String, candidateHtml: String): Boolean {
        if (baseHtml == candidateHtml) return true
        val lenDiff = abs(baseHtml.length - candidateHtml.length)
        if (baseHtml.length > 500 && lenDiff <= 40) {
            val bText = Jsoup.parse(baseHtml).text()
            val cText = Jsoup.parse(candidateHtml).text()
            if (bText == cText) return true
        }
        return false
    }

    private fun isGenuineTomorrowResult(
        candidateDoc: Document,
        candidates: List<JSONObject>,
        todaySigs: Set<String>,
        tomorrowKey: String,
        requireExplicitDateConfirm: Boolean = false
    ): Boolean {
        if (candidates.isEmpty()) return false
        val explicitTom = candidates.filter { it.optString("dateKey") == tomorrowKey }
        if (explicitTom.isEmpty()) return false

        val confirmsDate = htmlConfirmsDateDoc(candidateDoc, tomorrowKey)
        if (requireExplicitDateConfirm && !confirmsDate) return false
        if (todaySigs.isEmpty()) return confirmsDate

        val candSigs = buildShipSignatures(explicitTom)
        var overlap = 0
        for (s in candSigs) {
            if (todaySigs.contains(s)) overlap++
        }
        val overlapRatio = overlap.toDouble() / candSigs.size.coerceAtLeast(1).toDouble()

        if (overlapRatio >= 0.92 && candSigs.size == todaySigs.size) return false
        return overlapRatio < 0.75 || (confirmsDate && overlapRatio < 0.92)
    }

    private fun formatDateMatchingSample(sampleValue: String, targetDateKey: String): String {
        val v = sampleValue.trim()
        return when {
            isoDateRegex.containsMatchIn(v) -> targetDateKey
            v.contains("-") -> formatDateDash(targetDateKey)
            v.contains(".") -> formatDateFull(targetDateKey).replace('/', '.')
            else -> formatDateFull(targetDateKey)
        }
    }

    private fun aspNetContainerPrefix(fieldName: String): String {
        val lastDollar = fieldName.lastIndexOf('$')
        return if (lastDollar > 0) fieldName.substring(0, lastDollar + 1) else ""
    }

    private fun countSharedDollarSegments(a: String, b: String): Int {
        if (!a.contains('$') || !b.contains('$')) return 0
        val pa = a.split('$')
        val pb = b.split('$')
        val lim = minOf(pa.size - 1, pb.size - 1)
        var matched = 0
        for (i in 0 until lim) {
            if (pa[i] == pb[i]) matched++ else break
        }
        return matched
    }

    private fun nearDateLabelScore(el: Element): Int {
        var cur: Element? = el.parent()
        for (level in 0 until 3) {
            val txt = cur?.text()?.lowercase(viLocale).orEmpty()
            if (txt.length <= 180 && (txt.contains("ngày:") || txt.contains("ngày ") || txt.contains("date"))) {
                return if (level == 0) 8 else if (level == 1) 6 else 4
            }
            cur = cur?.parent()
        }
        return 0
    }

    private fun replaceTodayDateStrings(
        rawValue: String,
        todayKey: String,
        todaySlash: String,
        todayDash: String,
        targetDateKey: String,
        tomSlash: String,
        tomDash: String
    ): String {
        var out = rawValue
        if (out.contains(todaySlash)) out = out.replace(todaySlash, tomSlash)
        if (out.contains(todayDash)) out = out.replace(todayDash, tomDash)
        if (out.contains(todayKey)) out = out.replace(todayKey, targetDateKey)
        return out
    }

    /**
     * Extracts HTML markup from an ASP.NET AJAX UpdatePanel Delta response (`len|updatePanel|id|<html>|...`)
     * or returns the raw HTML untouched if it is a normal HTML document.
     */
    private fun extractHtmlFromAjaxOrFull(body: String): String {
        val trimmed = body.trim()
        if (!trimmed.contains("|updatePanel|")) return body
        val sb = StringBuilder()
        var pos = 0
        val marker = "|updatePanel|"
        while (pos < trimmed.length) {
            val idx = trimmed.indexOf(marker, pos)
            if (idx < 0) break
            val idStart = idx + marker.length
            val idEnd = trimmed.indexOf('|', idStart)
            if (idEnd < 0) break
            // Length token immediately precedes `|updatePanel|`
            val prevPipe = trimmed.lastIndexOf('|', idx - 1)
            val lenStr = if (prevPipe >= 0) trimmed.substring(prevPipe + 1, idx) else trimmed.substring(0, idx)
            val contentLen = lenStr.trim().toIntOrNull()
            val contentStart = idEnd + 1
            if (contentLen != null && contentLen > 0 && contentStart + contentLen <= trimmed.length) {
                sb.append(trimmed.substring(contentStart, contentStart + contentLen)).append('\n')
                pos = contentStart + contentLen
            } else {
                sb.append(trimmed.substring(contentStart)).append('\n')
                break
            }
        }
        return if (sb.isNotEmpty()) "<html><body>$sb</body></html>" else body
    }

    private fun detectScriptManagerName(form: Element): String {
        for (inp in form.select("input[type=hidden][name]")) {
            val n = inp.attr("name").trim()
            val low = n.lowercase(Locale.US)
            if (low.contains("scriptmanager") || low.contains("toolkitscriptmanager") || low.endsWith("_tsm")) {
                return n
            }
        }
        return ""
    }

    private data class TomorrowEvalResult(
        val ships: List<JSONObject>,
        val confirmedEmpty: Boolean = false
    )

    private data class FormProbeOutcome(
        val hadDateForm: Boolean,
        val confirmedEmpty: Boolean
    )

    /**
     * Streams form submission candidates lazily and stops IMMEDIATELY as soon as `onCandidate(html)` returns true!
     * Cuts HTTP roundtrips by 3x-5x compared to collecting all 4 POST candidates upfront.
     */
    private fun submitFormCandidatesLazily(
        doc: Document,
        pageUrl: String,
        targetDateKey: String,
        todayKey: String,
        onCandidate: (String) -> Boolean
    ): FormProbeOutcome {
        val todaySlash = formatDateFull(todayKey)
        val todayDash = formatDateDash(todayKey)
        val tomSlash = formatDateFull(targetDateKey)
        val tomShort = formatDateShort(targetDateKey)
        val tomDash = formatDateDash(targetDateKey)
        var hadDateForm = false
        var confirmedEmpty = false

        for (form in doc.select("form")) {
            val inputs = form.select("input, select, button, textarea")
            var bestDateInput: Element? = null
            var bestDateInputIdx = -1
            var bestDateScore = 0
            var dateInputFormatSample = todaySlash

            var selectDateName = ""
            var selectDateVal = ""

            for ((idx, el) in inputs.withIndex()) {
                val tag = el.tagName().lowercase(Locale.US)
                val name = el.attr("name").trim()
                if (name.isEmpty()) continue
                val idLow = "${el.id()} $name ${el.className()} ${el.attr("placeholder")}".lowercase(Locale.US)

                if (tag == "input") {
                    val type = el.attr("type").lowercase(Locale.US)
                    if (type == "hidden" || type == "submit" || type == "button" || type == "image" ||
                        type == "checkbox" || type == "radio" || type == "password" || type == "file"
                    ) continue
                    val curVal = el.attr("value").trim()
                    var score = 0
                    if (type == "date") score += 12
                    if (curVal.contains(todaySlash) || curVal.contains(todayDash) || curVal.contains(todayKey)) score += 20
                    else if (fullDateRegex.containsMatchIn(curVal) || isoDateRegex.containsMatchIn(curVal)) score += 14
                    if (idLow.contains("ngay") || idLow.contains("date") || idLow.contains("day") ||
                        idLow.contains("tungay") || idLow.contains("tu_ngay") || idLow.contains("fromdate") ||
                        idLow.contains("calendar") || idLow.contains("lich") || idLow.contains("time")
                    ) score += 8
                    score += nearDateLabelScore(el)
                    if (idLow.contains("keyword") || idLow.contains("searchbox") || idLow.contains("txtkey") || idLow.contains("timkiem")) score -= 14

                    if (score > bestDateScore) {
                        bestDateScore = score
                        bestDateInput = el
                        bestDateInputIdx = idx
                        dateInputFormatSample = if (type == "date") todayKey else curVal.ifBlank { todaySlash }
                    }
                } else if (tag == "select" && selectDateName.isEmpty()) {
                    for (opt in el.select("option")) {
                        val ot = opt.text().lowercase(viLocale)
                        val ov = opt.attr("value").trim()
                        if (ov.contains(targetDateKey) || ov.contains(tomSlash) || ov.contains(tomDash) ||
                            ot.contains(tomSlash) || ot.contains(tomShort) || ot.contains("ngày mai")
                        ) {
                            selectDateName = name
                            selectDateVal = ov.ifBlank { opt.text().trim() }
                            break
                        }
                    }
                }
            }

            val dateInputName = bestDateInput?.attr("name")?.trim().orEmpty()
            if (dateInputName.isEmpty() && selectDateName.isEmpty()) continue
            hadDateForm = true

            val targetFormatted = formatDateMatchingSample(dateInputFormatSample, targetDateKey)
            val actionRaw = form.attr("action").trim()
            val actionUrl = resolveFormActionPreservingQuery(pageUrl, actionRaw)
            val method = form.attr("method").lowercase(Locale.US).ifBlank { "get" }
            val datePrefix = aspNetContainerPrefix(dateInputName.ifEmpty { selectDateName })

            fun buildBaseParams(mutateCompanionHidden: Boolean): LinkedHashMap<String, String> {
                val map = LinkedHashMap<String, String>()
                for (el in inputs) {
                    val tag = el.tagName().lowercase(Locale.US)
                    val name = el.attr("name").trim()
                    if (name.isEmpty() || el.hasAttr("disabled")) continue

                    if (tag == "input") {
                        val type = el.attr("type").lowercase(Locale.US)
                        when (type) {
                            "checkbox", "radio" -> {
                                if (el.hasAttr("checked")) map[name] = el.attr("value").ifBlank { "on" }
                            }
                            "submit", "image", "button", "reset", "file" -> Unit
                            "hidden" -> {
                                val curVal = el.attr("value")
                                val isAspSystem = name.startsWith("__")
                                val lowName = name.lowercase(Locale.US)
                                val isCompanion = !isAspSystem && mutateCompanionHidden && (
                                    (datePrefix.isNotEmpty() && name.startsWith(datePrefix)) ||
                                        lowName.contains("date") ||
                                        lowName.contains("ngay") ||
                                        name.endsWith("_ClientState")
                                    )
                                map[name] = if (isCompanion) {
                                    replaceTodayDateStrings(curVal, todayKey, todaySlash, todayDash, targetDateKey, tomSlash, tomDash)
                                } else {
                                    curVal
                                }
                            }
                            else -> {
                                val idLow = "${el.id()} $name".lowercase(Locale.US)
                                val curVal = el.attr("value").trim()
                                val isSecondDate = (name != dateInputName) && (
                                    curVal.contains(todaySlash) || curVal.contains(todayDash) || curVal.contains(todayKey) ||
                                        idLow.contains("den_ngay") || idLow.contains("denngay") || idLow.contains("todate") ||
                                        idLow.contains("enddate") || idLow.contains("to_date")
                                    )
                                map[name] = when {
                                    name == dateInputName -> targetFormatted
                                    isSecondDate -> formatDateMatchingSample(curVal.ifBlank { dateInputFormatSample }, targetDateKey)
                                    else -> curVal
                                }
                            }
                        }
                    } else if (tag == "select") {
                        if (name == selectDateName) {
                            map[name] = selectDateVal
                        } else {
                            val selOpt = el.selectFirst("option[selected]") ?: el.selectFirst("option")
                            if (selOpt != null) {
                                map[name] = selOpt.attr("value").ifBlank { selOpt.text().trim() }
                            }
                        }
                    } else if (tag == "textarea") {
                        map[name] = el.text()
                    }
                }
                return map
            }

            val cleanParams = buildBaseParams(mutateCompanionHidden = false)
            val mutatedParams = buildBaseParams(mutateCompanionHidden = true)
            val primaryParams = if (mutatedParams != cleanParams) mutatedParams else cleanParams
            val anchorFieldName = dateInputName.ifEmpty { selectDateName }

            val scoredBtns = mutableListOf<Pair<Int, Element>>()
            for ((idx, el) in inputs.withIndex()) {
                val tag = el.tagName().lowercase(Locale.US)
                val name = el.attr("name").trim()
                if (name.isEmpty() || el.hasAttr("disabled")) continue
                val type = el.attr("type").lowercase(Locale.US)
                val isSubmitCandidate = (tag == "input" && (type == "submit" || type == "image")) ||
                    (tag == "button" && (type.isBlank() || type == "submit"))
                if (!isSubmitCandidate) continue

                val visibleText = "${el.attr("value")} ${el.text()} ${el.attr("alt")} ${el.attr("title")}".lowercase(viLocale).trim()
                val ident = "${el.id()} $name".lowercase(viLocale)
                var score = 0

                val hasExplicitSearchText = visibleText.contains("tìm kiếm") || visibleText.contains("tim kiem") ||
                    visibleText.contains("xem") || visibleText.contains("lọc") ||
                    visibleText.contains("search") || visibleText.contains("tra cứu") || visibleText == "tìm"

                if (hasExplicitSearchText) score += 60
                if (datePrefix.isNotEmpty() && name.startsWith(datePrefix)) {
                    score += 45
                } else if (anchorFieldName.isNotEmpty()) {
                    val sharedSegs = countSharedDollarSegments(anchorFieldName, name)
                    score += sharedSegs * 10
                    if (anchorFieldName.contains('$') && name.contains('$') && sharedSegs <= 1) {
                        score -= 35
                    }
                }

                if (bestDateInput != null) {
                    val sameParent = el.parent() != null && el.parent() === bestDateInput.parent()
                    val sameGrand = el.parent()?.parent() != null && el.parent()?.parent() === bestDateInput.parent()?.parent()
                    val sameGreat = el.parent()?.parent()?.parent() != null &&
                        el.parent()?.parent()?.parent() === bestDateInput.parent()?.parent()?.parent()
                    if (sameParent) score += 22 else if (sameGrand) score += 16 else if (sameGreat) score += 10
                    val dist = idx - bestDateInputIdx
                    if (dist in 1..8) score += (10 - dist)
                }

                // Strongly reject global site-wide news/keyword search buttons sitting outside the date filter box
                val nearContainer = el.parent()?.parent() ?: el.parent()
                if (nearContainer != null && (bestDateInput == null || !nearContainer.select("*").contains(bestDateInput))) {
                    val hasKeywordBoxNearby = nearContainer.select("input[type=text], input[type=search], input:not([type])").any { inp ->
                        val kLow = "${inp.id()} ${inp.attr("name")} ${inp.className()} ${inp.attr("placeholder")}".lowercase(Locale.US)
                        kLow.contains("keyword") || kLow.contains("searchbox") || kLow.contains("txtkey") ||
                            kLow.contains("timkiem") || kLow.contains("txtsearch")
                    }
                    if (hasKeywordBoxNearby) score -= 90
                }

                if (type == "image" && !hasExplicitSearchText) score -= 50
                if (ident.contains("cal") || ident.contains("picker") || ident.contains("popup") ||
                    ident.contains("header") || ident.contains("top") || ident.contains("menu") ||
                    ident.contains("login") || ident.contains("newsletter") || ident.contains("article") ||
                    ident.contains("tintuc")
                ) {
                    score -= 35
                }
                scoredBtns.add(score to el)
            }
            scoredBtns.sortByDescending { it.first }

            var attemptedAny = false
            fun tryExecute(reqParams: Map<String, String>, asyncAjax: Boolean = false): Boolean {
                attemptedAny = true
                val html = runCatching {
                    val raw = if (method == "post") {
                        postFormHtml(actionUrl, reqParams, pageUrl, asyncAjax)
                    } else {
                        val httpUrlBuilder = actionUrl.toHttpUrlOrNull()?.newBuilder()
                        if (httpUrlBuilder != null) {
                            for ((k, v) in reqParams) httpUrlBuilder.setQueryParameter(k, v)
                            downloadHtml(httpUrlBuilder.build().toString())
                        } else null
                    }
                    if (!raw.isNullOrBlank()) extractHtmlFromAjaxOrFull(raw) else null
                }.getOrNull() ?: return false
                return onCandidate(html)
            }

            val topBtn = if (scoredBtns.isNotEmpty() && scoredBtns[0].first > 0) scoredBtns[0].second else null
            val scriptMgrName = detectScriptManagerName(form)

            // Candidate 1: Primary ASP.NET WebForms POST (with synchronized ClientState / companion hidden dates)
            if (topBtn != null) {
                val p = LinkedHashMap(primaryParams)
                val bName = topBtn.attr("name").trim()
                val bType = topBtn.attr("type").lowercase(Locale.US)
                if (bType == "image") {
                    p["$bName.x"] = "12"
                    p["$bName.y"] = "12"
                } else {
                    p[bName] = topBtn.attr("value").ifBlank { topBtn.text().ifBlank { "Tìm kiếm" } }
                }
                if (tryExecute(p, asyncAjax = false)) return FormProbeOutcome(true, true)

                // Candidate 2: ASP.NET AJAX UpdatePanel async postback
                if (scriptMgrName.isNotEmpty() && method == "post") {
                    val ap = LinkedHashMap(p)
                    ap[scriptMgrName] = "$scriptMgrName|$bName"
                    ap["__ASYNCPOST"] = "true"
                    if (tryExecute(ap, asyncAjax = true)) return FormProbeOutcome(true, true)
                }

                // Candidate 3: Unmutated hidden fallback if mutated params differed
                if (primaryParams !== cleanParams) {
                    val cp = LinkedHashMap(cleanParams)
                    if (bType == "image") {
                        cp["$bName.x"] = "12"
                        cp["$bName.y"] = "12"
                    } else {
                        cp[bName] = topBtn.attr("value").ifBlank { topBtn.text().ifBlank { "Tìm kiếm" } }
                    }
                    if (tryExecute(cp, asyncAjax = false)) return FormProbeOutcome(true, true)
                }
            }

            // Candidate 3b: Try 2nd highest-scored submit button (if primary button was a calendar/nav control)
            if (scoredBtns.size >= 2 && scoredBtns[1].first > 0) {
                val btn2 = scoredBtns[1].second
                val p2 = LinkedHashMap(primaryParams)
                val b2Name = btn2.attr("name").trim()
                val b2Type = btn2.attr("type").lowercase(Locale.US)
                if (b2Type == "image") {
                    p2["$b2Name.x"] = "12"
                    p2["$b2Name.y"] = "12"
                } else {
                    p2[b2Name] = btn2.attr("value").ifBlank { btn2.text().ifBlank { "Tìm kiếm" } }
                }
                if (tryExecute(p2, asyncAjax = false)) return FormProbeOutcome(true, true)
            }

            // Candidate 4: ASP.NET __doPostBack / WebForm_DoPostBackWithOptions / AutoPostBack (supports escaped \' quotes!)
            if (primaryParams.containsKey("__VIEWSTATE") || form.selectFirst("[href*='__doPostBack'], [onclick*='__doPostBack'], [onchange*='__doPostBack']") != null) {
                var bestTarget = ""
                var bestArg = ""
                var bestLinkScore = 0
                val pbSelector = "a[href*='__doPostBack'], a[onclick*='__doPostBack'], " +
                    "a[href*='WebForm_PostBackOptions'], a[onclick*='WebForm_PostBackOptions'], " +
                    "input[onclick*='__doPostBack'], input[onchange*='__doPostBack'], " +
                    "input[onclick*='WebForm_PostBackOptions'], input[onchange*='WebForm_PostBackOptions'], " +
                    "select[onchange*='__doPostBack'], button[onclick*='__doPostBack']"
                for (a in form.select(pbSelector)) {
                    val txt = "${a.text()} ${a.attr("value")} ${a.attr("title")}".lowercase(viLocale).trim()
                    val attrStr = listOf(a.attr("href"), a.attr("onclick"), a.attr("onchange")).firstOrNull {
                        it.contains("__doPostBack") || it.contains("WebForm_PostBackOptions")
                    } ?: continue
                    val parsedPb = extractPostBackTargetAndArg(attrStr) ?: continue
                    val target = parsedPb.first
                    var lScore = 0
                    if (txt.contains("tìm kiếm") || txt.contains("tim kiem") || txt.contains("xem") ||
                        txt.contains("lọc") || txt.contains("tra cứu") || txt == "tìm"
                    ) lScore += 50
                    if (datePrefix.isNotEmpty() && target.startsWith(datePrefix)) lScore += 35
                    else if (anchorFieldName.isNotEmpty()) lScore += countSharedDollarSegments(anchorFieldName, target) * 9
                    if (a.attr("name") == dateInputName || a.attr("name") == selectDateName || target == anchorFieldName) lScore += 30
                    if (lScore > bestLinkScore) {
                        bestLinkScore = lScore
                        bestTarget = target
                        bestArg = parsedPb.second
                    }
                }
                if (bestTarget.isNotEmpty()) {
                    val p = LinkedHashMap(primaryParams)
                    p["__EVENTTARGET"] = bestTarget
                    p["__EVENTARGUMENT"] = bestArg
                    if (tryExecute(p, asyncAjax = false)) return FormProbeOutcome(true, true)

                    if (scriptMgrName.isNotEmpty() && method == "post") {
                        val ap = LinkedHashMap(p)
                        ap[scriptMgrName] = "$scriptMgrName|$bestTarget"
                        ap["__ASYNCPOST"] = "true"
                        if (tryExecute(ap, asyncAjax = true)) return FormProbeOutcome(true, true)
                    }
                }
            }

            if (!attemptedAny) {
                if (tryExecute(primaryParams, asyncAjax = false)) return FormProbeOutcome(true, true)
            }
        }
        return FormProbeOutcome(hadDateForm, confirmedEmpty)
    }

    private fun evaluateTomorrowCandidate(
        candidateHtml: String,
        baseHtml: String,
        sourceName: String,
        todaySigs: Set<String>,
        tomorrowKey: String
    ): TomorrowEvalResult {
        if (candidateHtml.isBlank() || isEffectivelySameHtml(baseHtml, candidateHtml)) {
            return TomorrowEvalResult(emptyList(), confirmedEmpty = false)
        }
        // Single Jsoup.parse per candidate HTML (reused for Pass A, Pass B, AND date confirmation!)
        val candDoc = Jsoup.parse(candidateHtml)
        val confirmsTomorrowDate = htmlConfirmsDateDoc(candDoc, tomorrowKey)

        // Pass A: Multi-day context
        val contextParsed = parseHtmlTablesDoc(candDoc, sourceName, defaultDateKey = tomorrowKey, preferDefaultDate = false)
            .filter { it.optString("dateKey") == tomorrowKey }
        val contextOk = contextParsed.isNotEmpty() && isGenuineTomorrowResult(
            candDoc,
            contextParsed,
            todaySigs,
            tomorrowKey,
            requireExplicitDateConfirm = false
        )

        // Pass B: Single-day Cảng vụ POST result where movement rows only contain HH:mm without a date column
        val forcedParsed = parseHtmlTablesDoc(candDoc, sourceName, defaultDateKey = tomorrowKey, preferDefaultDate = true)
            .filter { it.optString("dateKey") == tomorrowKey }
        val forcedOk = forcedParsed.isNotEmpty() && isGenuineTomorrowResult(
            candDoc,
            forcedParsed,
            todaySigs,
            tomorrowKey,
            requireExplicitDateConfirm = false
        )

        // Never let Pass A truncate a 60-ship single-day page down to 1-2 rows that happened to mention a secondary date!
        if (forcedOk && (confirmsTomorrowDate || !contextOk || forcedParsed.size > contextParsed.size)) {
            return TomorrowEvalResult(forcedParsed, confirmedEmpty = false)
        }
        if (contextOk) {
            return TomorrowEvalResult(contextParsed, confirmedEmpty = false)
        }

        // Fast-path: Server explicitly confirmed tomorrow's date AND returned 0 ships -> schedule not published yet!
        val confirmedNoShipsYet = confirmsTomorrowDate && contextParsed.isEmpty() && forcedParsed.isEmpty()
        return TomorrowEvalResult(emptyList(), confirmedEmpty = confirmedNoShipsYet)
    }

    private fun tryFetchTomorrowFromPage(
        baseDoc: Document,
        baseHtml: String,
        baseUrl: String,
        sourceName: String,
        todayItems: List<JSONObject>,
        todayKey: String,
        tomorrowKey: String
    ): TomorrowEvalResult {
        val todaySigs = buildShipSignatures(todayItems.filter { it.optString("dateKey") == todayKey })
        val tomShort = formatDateShort(tomorrowKey)
        val tomFull = formatDateFull(tomorrowKey)
        val tomDash = formatDateDash(tomorrowKey)

        // Strategy 1: Try ALL form candidates (normal POST, AJAX UpdatePanel, ClientState-mutated POST, __doPostBack).
        // Stops IMMEDIATELY on first non-empty Tomorrow ship list; NEVER prematurely aborts on an empty echo!
        var foundShips: List<JSONObject> = emptyList()
        var sawConfirmedEmpty = false
        val formOutcome = submitFormCandidatesLazily(baseDoc, baseUrl, tomorrowKey, todayKey) { formHtml ->
            val ev = evaluateTomorrowCandidate(formHtml, baseHtml, sourceName, todaySigs, tomorrowKey)
            if (ev.ships.isNotEmpty()) {
                foundShips = ev.ships
                true
            } else {
                if (ev.confirmedEmpty) sawConfirmedEmpty = true
                false
            }
        }
        if (foundShips.isNotEmpty()) return TomorrowEvalResult(foundShips, confirmedEmpty = false)

        // Strategy 2: Check iframes inside page (only if main page had no date form)
        if (!formOutcome.hadDateForm) {
            for (iframe in baseDoc.select("iframe[src]").take(2)) {
                val src = iframe.absUrl("src").ifBlank { resolveUrl(baseUrl, iframe.attr("src")) }
                if (src.startsWith("http") && src != baseUrl) {
                    val ifHtml = runCatching { downloadHtml(src) }.getOrNull() ?: continue
                    if (sourceName == "Cảng vụ TP.HCM") lastCangVuActiveUrl = src
                    val ifDoc = Jsoup.parse(ifHtml, src)
                    submitFormCandidatesLazily(ifDoc, src, tomorrowKey, todayKey) { formHtml ->
                        val ev = evaluateTomorrowCandidate(formHtml, ifHtml, sourceName, todaySigs, tomorrowKey)
                        if (ev.ships.isNotEmpty()) {
                            foundShips = ev.ships
                            true
                        } else {
                            if (ev.confirmedEmpty) sawConfirmedEmpty = true
                            false
                        }
                    }
                    if (foundShips.isNotEmpty()) return TomorrowEvalResult(foundShips, confirmedEmpty = false)
                }
            }
        }

        // Strategy 3: Explicit <a href> link for Tomorrow
        val candidateLinks = baseDoc.select("a[href]").filter { a ->
            val t = a.text().lowercase(viLocale)
            val href = a.attr("href")
            href.isNotBlank() && !href.startsWith("#") && !href.startsWith("javascript") &&
                (t.contains(tomShort) || t.contains(tomFull) || t.contains("ngày mai") ||
                    href.contains(tomorrowKey) || href.contains(tomFull) || href.contains(tomDash))
        }
        for (a in candidateLinks.take(2)) {
            val url = a.absUrl("href").ifBlank { resolveUrl(baseUrl, a.attr("href")) }
            if (url.startsWith("http") && url != baseUrl) {
                val subHtml = runCatching { downloadHtml(url) }.getOrNull() ?: continue
                val ev = evaluateTomorrowCandidate(subHtml, baseHtml, sourceName, todaySigs, tomorrowKey)
                if (ev.ships.isNotEmpty()) return TomorrowEvalResult(ev.ships, confirmedEmpty = false)
                if (ev.confirmedEmpty) return TomorrowEvalResult(emptyList(), confirmedEmpty = true)
            }
        }

        // Strategy 4: Query parameter probes ONLY when page had NO WebForms date form (saves 4 wasted GETs on ASP.NET!)
        if (!formOutcome.hadDateForm) {
            val baseHttp = baseUrl.toHttpUrlOrNull()
            if (baseHttp != null) {
                val probes = listOf("ngay" to tomFull, "date" to tomorrowKey)
                for ((paramKey, paramVal) in probes) {
                    val probeUrl = baseHttp.newBuilder().setQueryParameter(paramKey, paramVal).build().toString()
                    if (probeUrl == baseUrl) continue
                    val subHtml = runCatching { downloadHtml(probeUrl) }.getOrNull() ?: continue
                    val ev = evaluateTomorrowCandidate(subHtml, baseHtml, sourceName, todaySigs, tomorrowKey)
                    if (ev.ships.isNotEmpty()) return TomorrowEvalResult(ev.ships, confirmedEmpty = false)
                    if (ev.confirmedEmpty) return TomorrowEvalResult(emptyList(), confirmedEmpty = true)
                }
            }
        }

        return TomorrowEvalResult(emptyList(), confirmedEmpty = sawConfirmedEmpty)
    }

    private fun appendUnique(target: MutableList<JSONObject>, seen: HashSet<String>, items: List<JSONObject>) {
        for (item in items) {
            if (seen.add(buildDedupKey(item))) {
                target.add(item)
            }
        }
    }

    private fun buildDedupKey(item: JSONObject): String {
        return "${item.optString("source")}|${item.optString("dateKey")}|${item.optString("type")}|" +
            "${canonicalShipKey(item.optString("name"))}|${item.optString("time")}|${item.optString("route")}"
    }

    private fun resolveUrl(base: String, rel: String): String {
        return runCatching { URI(base).resolve(rel).toString() }.getOrDefault("")
    }

    private fun downloadHtml(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8")
            .build()

        sharedClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val bodyStr = resp.body?.string() ?: ""
            return if (bodyStr.length > 3_500_000) bodyStr.substring(0, 3_500_000) else bodyStr
        }
    }

    private fun postFormHtml(
        url: String,
        params: Map<String, String>,
        referer: String,
        asyncAjax: Boolean = false
    ): String {
        val formBuilder = FormBody.Builder()
        for ((k, v) in params) {
            formBuilder.add(k, v)
        }
        val origin = runCatching {
            val u = URI(url)
            "${u.scheme}://${u.authority}"
        }.getOrDefault("")
        val reqBuilder = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8")
            .header("Referer", referer)
            .post(formBuilder.build())
        if (origin.isNotEmpty()) reqBuilder.header("Origin", origin)
        if (asyncAjax) {
            reqBuilder.header("X-MicrosoftAjax", "Delta=true")
            reqBuilder.header("X-Requested-With", "XMLHttpRequest")
        }
        val req = reqBuilder.build()

        sharedClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val bodyStr = resp.body?.string() ?: ""
            return if (bodyStr.length > 3_500_000) bodyStr.substring(0, 3_500_000) else bodyStr
        }
    }

    // ==================== DATE / TYPE / DIMENSION EXTRACTION ====================

    private fun toDateKey(year: Int, month: Int, day: Int): String? {
        if (month !in 1..12 || day !in 1..31 || year !in 2020..2035) return null
        val cal = Calendar.getInstance(vnTz).apply {
            isLenient = false
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
        }
        return runCatching {
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH) + 1
            val d = cal.get(Calendar.DAY_OF_MONTH)
            String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
        }.getOrNull()
    }

    private fun inferYearForShortDate(month: Int): Int {
        val cal = Calendar.getInstance(vnTz)
        val curYear = cal.get(Calendar.YEAR)
        val curMonth = cal.get(Calendar.MONTH) + 1
        return when {
            curMonth == 12 && month == 1 -> curYear + 1
            curMonth == 1 && month == 12 -> curYear - 1
            else -> curYear
        }
    }

    private fun inferDateFromBareDay(day: Int): String? {
        if (day !in 1..31) return null
        val cal = Calendar.getInstance(vnTz)
        val curDay = cal.get(Calendar.DAY_OF_MONTH)
        var year = cal.get(Calendar.YEAR)
        var month = cal.get(Calendar.MONTH) + 1
        if (curDay <= 3 && day >= 27) {
            month -= 1
            if (month < 1) {
                month = 12
                year -= 1
            }
        } else if (curDay >= 27 && day <= 3) {
            month += 1
            if (month > 12) {
                month = 1
                year += 1
            }
        }
        return toDateKey(year, month, day)
    }

    private fun extractDateKey(
        text: String?,
        validWindow: Set<String>,
        allowShortDate: Boolean = true,
        allowDashOrDotShort: Boolean = false,
        allowBareDay: Boolean = false
    ): String? {
        if (text.isNullOrBlank()) return null
        val clean = text.trim()

        val isoMatch = isoDateRegex.find(clean)
        if (isoMatch != null) {
            val y = isoMatch.groupValues[1].toIntOrNull()
            val mo = isoMatch.groupValues[2].toIntOrNull()
            val d = isoMatch.groupValues[3].toIntOrNull()
            if (y != null && mo != null && d != null) {
                val res = toDateKey(y, mo, d)
                if (res != null && isValidScheduleDate(res, validWindow)) return res
            }
        }

        val fullMatch = fullDateRegex.find(clean)
        if (fullMatch != null) {
            val d = fullMatch.groupValues[1].toIntOrNull()
            val mo = fullMatch.groupValues[2].toIntOrNull()
            val yRaw = fullMatch.groupValues[3].toIntOrNull()
            if (d != null && mo != null && yRaw != null) {
                val y = if (yRaw < 100) yRaw + 2000 else yRaw
                val res = toDateKey(y, mo, d)
                if (res != null && isValidScheduleDate(res, validWindow)) return res
            }
        }

        val vnMatch = vnTextDateRegex.find(clean)
        if (vnMatch != null) {
            val d = vnMatch.groupValues[1].toIntOrNull()
            val mo = vnMatch.groupValues[2].toIntOrNull()
            val yOpt = vnMatch.groupValues[3].toIntOrNull()
            if (d != null && mo != null && d in 1..31 && mo in 1..12) {
                val y = yOpt ?: inferYearForShortDate(mo)
                val res = toDateKey(y, mo, d)
                if (res != null && isValidScheduleDate(res, validWindow)) return res
            }
        }

        if (allowShortDate) {
            val slashMatch = shortSlashDateRegex.find(clean)
            if (slashMatch != null) {
                val d = slashMatch.groupValues[1].toIntOrNull()
                val mo = slashMatch.groupValues[2].toIntOrNull()
                if (d != null && mo != null && d in 1..31 && mo in 1..12) {
                    val y = inferYearForShortDate(mo)
                    val res = toDateKey(y, mo, d)
                    if (res != null && isValidScheduleDate(res, validWindow)) return res
                }
            }
            if (allowDashOrDotShort) {
                val dashMatch = shortDashDateRegex.find(clean)
                if (dashMatch != null) {
                    val d = dashMatch.groupValues[1].toIntOrNull()
                    val mo = dashMatch.groupValues[2].toIntOrNull()
                    if (d != null && mo != null && d in 1..31 && mo in 1..12) {
                        val y = inferYearForShortDate(mo)
                        val res = toDateKey(y, mo, d)
                        if (res != null && isValidScheduleDate(res, validWindow)) return res
                    }
                }
                val dotMatch = shortDotDateRegex.find(clean)
                if (dotMatch != null) {
                    val d = dotMatch.groupValues[1].toIntOrNull()
                    val mo = dotMatch.groupValues[2].toIntOrNull()
                    if (d != null && mo != null && d in 1..31 && mo in 1..12) {
                        val y = inferYearForShortDate(mo)
                        val res = toDateKey(y, mo, d)
                        if (res != null && isValidScheduleDate(res, validWindow)) return res
                    }
                }
            }
        }

        if (allowBareDay) {
            val bare = bareDayRegex.find(clean)
            if (bare != null) {
                val d = bare.groupValues[1].toIntOrNull()
                if (d != null) {
                    val res = inferDateFromBareDay(d)
                    if (res != null && isValidScheduleDate(res, validWindow)) return res
                }
            }
        }

        val low = clean.lowercase(viLocale)
        return when {
            low.contains("ngày mai") || low.contains("hôm sau") -> getVnDateKey(1)
            low.contains("hôm nay") -> getVnDateKey(0)
            low.contains("hôm qua") -> getVnDateKey(-1)
            else -> null
        }
    }

    private fun extractAllDistinctDates(text: String?, validWindow: Set<String>): Set<String> {
        if (text.isNullOrBlank()) return emptySet()
        val found = LinkedHashSet<String>()
        val clean = updateClauseRegex.replace(text, " ").trim()
        if (clean.isEmpty()) return emptySet()

        for (m in isoDateRegex.findAll(clean)) {
            val y = m.groupValues[1].toIntOrNull() ?: continue
            val mo = m.groupValues[2].toIntOrNull() ?: continue
            val d = m.groupValues[3].toIntOrNull() ?: continue
            toDateKey(y, mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
        }
        for (m in fullDateRegex.findAll(clean)) {
            val d = m.groupValues[1].toIntOrNull() ?: continue
            val mo = m.groupValues[2].toIntOrNull() ?: continue
            val yRaw = m.groupValues[3].toIntOrNull() ?: continue
            val y = if (yRaw < 100) yRaw + 2000 else yRaw
            toDateKey(y, mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
        }
        for (m in vnTextDateRegex.findAll(clean)) {
            val d = m.groupValues[1].toIntOrNull() ?: continue
            val mo = m.groupValues[2].toIntOrNull() ?: continue
            if (d !in 1..31 || mo !in 1..12) continue
            val y = m.groupValues[3].toIntOrNull() ?: inferYearForShortDate(mo)
            toDateKey(y, mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
        }
        if (found.isEmpty()) {
            for (m in shortSlashDateRegex.findAll(clean)) {
                val d = m.groupValues[1].toIntOrNull() ?: continue
                val mo = m.groupValues[2].toIntOrNull() ?: continue
                if (d !in 1..31 || mo !in 1..12) continue
                val y = inferYearForShortDate(mo)
                toDateKey(y, mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
            }
        }
        if (found.isEmpty()) {
            val lowClean = clean.lowercase(viLocale)
            if (lowClean.contains("ngày") || lowClean.contains("kế hoạch") || lowClean.contains("lịch") || pureDashDateRegex.matches(clean)) {
                for (m in shortDashDateRegex.findAll(clean)) {
                    val d = m.groupValues[1].toIntOrNull() ?: continue
                    val mo = m.groupValues[2].toIntOrNull() ?: continue
                    if (d !in 1..31 || mo !in 1..12) continue
                    val y = inferYearForShortDate(mo)
                    toDateKey(y, mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
                }
            }
        }
        if (found.isEmpty()) {
            val low = clean.lowercase(viLocale)
            if (low.contains("ngày mai") || low.contains("hôm sau")) found.add(getVnDateKey(1))
            if (low.contains("hôm nay")) found.add(getVnDateKey(0))
            if (low.contains("hôm qua")) found.add(getVnDateKey(-1))
        }
        return found
    }

    private fun parseNumericMeasure(
        raw: String,
        minVal: Double,
        maxVal: Double,
        allowThousandDot: Boolean = false
    ): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || timeRegex.containsMatchIn(trimmed) || fullDateRegex.containsMatchIn(trimmed)) {
            return ""
        }
        val m = numericTokenRegex.find(trimmed) ?: return ""
        val token = m.value
        val normalized = when {
            token.contains(",") && token.contains(".") -> {
                if (token.lastIndexOf(',') > token.lastIndexOf('.')) {
                    token.replace(".", "").replace(',', '.')
                } else {
                    token.replace(",", "")
                }
            }
            token.contains(",") -> {
                val afterComma = token.substringAfterLast(',')
                if (afterComma.length == 3 && !token.contains(".")) token.replace(",", "") else token.replace(',', '.')
            }
            token.contains(".") -> {
                val dotCount = token.count { it == '.' }
                val afterDot = token.substringAfterLast('.')
                if (dotCount > 1 || (allowThousandDot && afterDot.length == 3)) {
                    token.replace(".", "")
                } else {
                    token
                }
            }
            else -> token
        }
        val num = normalized.toDoubleOrNull() ?: return ""
        if (num < minVal || num > maxVal) return ""
        return token
    }

    private fun extractVesselDimensions(headers: List<String>, cells: List<String>): VesselDimensions {
        val rawLoa = pickField(
            headers,
            cells,
            listOf("chiều dài", "chieu dai", "dài", "loa", "l.o.a", "length"),
            excludeKeywords = listOf("đại lý", "dai ly", "hành trình")
        )
        val rawDraft = pickField(
            headers,
            cells,
            listOf("mớn nước", "mon nuoc", "m'n", "m.n", "mớn", "mon", "draft")
        )
        val rawDwt = pickField(
            headers,
            cells,
            listOf("dwt", "trọng tải", "trong tai")
        )
        val rawGrt = pickField(
            headers,
            cells,
            listOf("grt", "gt", "dung tích", "dung tich")
        )

        val loa = if (rawLoa != null) parseNumericMeasure(rawLoa, 5.0, 450.0, allowThousandDot = false) else ""
        val draft = if (rawDraft != null) parseNumericMeasure(rawDraft, 0.3, 25.0, allowThousandDot = false) else ""
        val dwt = if (rawDwt != null) parseNumericMeasure(rawDwt, 10.0, 600000.0, allowThousandDot = true) else ""
        val grt = if (rawGrt != null) parseNumericMeasure(rawGrt, 10.0, 400000.0, allowThousandDot = true) else ""

        return VesselDimensions(loa, draft, dwt, grt)
    }

    private fun detectSectionType(text: String): String? {
        val t = text.lowercase(viLocale)
        val rules = ParserConfig.current
        val hasOut = rules.outKeywords.any { t.contains(it) }
        val hasMove = rules.moveKeywords.any { t.contains(it) }
        val hasIn = rules.inKeywords.any { t.contains(it) }

        val matchedCount = (if (hasIn) 1 else 0) + (if (hasOut) 1 else 0) + (if (hasMove) 1 else 0)
        if (matchedCount != 1) return null
        return when {
            hasOut -> "out"
            hasMove -> "move"
            hasIn -> "in"
            else -> null
        }
    }

    private fun detectTypeFromIdentifier(attrText: String): String? {
        val t = attrText.lowercase(Locale.US)
        val hasMove = t.contains("dichuyen") || t.contains("di_chuyen") || t.contains("di-chuyen") ||
            t.contains("chuyencau") || t.contains("doicau") || t.contains("shift") ||
            t.contains("noibo")
        val hasOut = t.contains("tauroi") || t.contains("tau_roi") || t.contains("tau-roi") ||
            t.contains("taura") || t.contains("tau_ra") || t.contains("roicang") ||
            t.contains("xuatcang") || t.contains("depart")
        val hasIn = t.contains("tauvao") || t.contains("tau_vao") || t.contains("tau-vao") ||
            t.contains("tauden") || t.contains("vaocang") || t.contains("nhapcang") ||
            t.contains("arriv")

        val matchedCount = (if (hasIn) 1 else 0) + (if (hasOut) 1 else 0) + (if (hasMove) 1 else 0)
        if (matchedCount != 1) return null
        return when {
            hasMove -> "move"
            hasOut -> "out"
            hasIn -> "in"
            else -> null
        }
    }

    private fun detectTypeFromTypeCell(cellText: String): String? {
        detectSectionType(cellText)?.let { return it }
        val t = cellText.lowercase(viLocale).trim()
        if (t.isEmpty()) return null
        return when {
            t == "ra" || t == "rời" || t == "đi" || t == "xuất" || t == "out" || t == "dep" ||
                t.startsWith("ra ") || t.startsWith("rời ") || t.startsWith("xuất ") || t.startsWith("đi ") -> "out"
            t == "dời" || t == "chuyển" || t == "dc" || t == "move" || t == "shift" ||
                t.contains("dời") || t.contains("chuyển") || t.contains("nội bộ") -> "move"
            t == "vào" || t == "đến" || t == "nhập" || t == "in" || t == "arr" ||
                t.startsWith("vào ") || t.startsWith("đến ") || t.startsWith("nhập ") -> "in"
            else -> null
        }
    }

    private fun detectTypeFromHeaders(headers: List<String>): String? {
        val distinct = headers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (distinct.isEmpty()) return null
        val joined = distinct.joinToString(" ").lowercase(viLocale)
        if (distinct.size <= 2 ||
            joined.contains("tàu vào cảng") || joined.contains("tàu đến cảng") ||
            joined.contains("tàu rời cảng") || joined.contains("tàu dời") ||
            joined.contains("tàu di chuyển")
        ) {
            detectSectionType(joined)?.let { return it }
        }
        val hasFromAndToBerth = distinct.any { h ->
            val l = h.lowercase(viLocale)
            l.contains("neo đậu từ") || l.contains("vị trí từ") || l.contains("từ vị trí") || l.contains("từ cầu") || l.contains("từ bến")
        } && distinct.any { h ->
            val l = h.lowercase(viLocale)
            l.contains("neo đậu đến") || l.contains("vị trí đến") || l.contains("đến vị trí") || l.contains("đến cầu") || l.contains("đến bến")
        }
        val hasMove = hasFromAndToBerth || joined.contains("giờ dời") || joined.contains("ngày dời") ||
            joined.contains("di chuyển") || joined.contains("chuyển cầu")
        val hasIn = joined.contains("giờ vào") || joined.contains("ngày vào") || joined.contains("ngày đến") ||
            joined.contains("dự kiến đến") || joined.contains("đến vt") || joined.contains("eta")
        // Note: Cảng vụ Arrival ("in") and Shifting ("move") tables ALSO include a secondary "Thời gian rời cảng" column!
        // Only classify as "out" when neither Arrival nor Shifting primary columns are present.
        if (hasMove && !hasIn) return "move"
        if (hasIn && !hasMove) return "in"
        val hasOut = joined.contains("giờ rời") || joined.contains("ngày rời") ||
            joined.contains("thời gian rời") || joined.contains("rời cảng") || joined.contains("etd")
        if (hasOut && !hasIn && !hasMove) return "out"
        return null
    }

    private fun isSeaOrOuterPoint(place: String): Boolean {
        val t = place.lowercase(viLocale).trim()
        if (t.isEmpty()) return false
        if (ParserConfig.current.seaOuterPoints.any { t.contains(it) }) {
            return true
        }
        return t == "vt" || t == "biển" || t == "bien" || t == "sea" || t == "p0" ||
            vtWordRegex.containsMatchIn(t)
    }

    private fun inferTypeFromRoute(fromPlace: String?, toPlace: String?): String? {
        val from = fromPlace?.trim().orEmpty()
        val to = toPlace?.trim().orEmpty()
        if (from.isEmpty() || to.isEmpty()) return null
        val fromOuter = isSeaOrOuterPoint(from)
        val toOuter = isSeaOrOuterPoint(to)
        return when {
            !fromOuter && toOuter -> "out"
            fromOuter && !toOuter -> "in"
            !fromOuter && !toOuter && !from.equals(to, ignoreCase = true) -> "move"
            else -> null
        }
    }

    private fun isLikelyPlaceName(raw: String): Boolean {
        val t = raw.trim()
        if (t.length < 2) return false
        if (pureTimeOnlyRegex.matches(t)) return false
        if (pureNumberRegex.matches(t)) return false
        if (fullDateRegex.matches(t) || isoDateRegex.matches(t) || pureSlashDateRegex.matches(t)) return false
        return t.any { it.isLetter() }
    }

    private fun containsDataTable(el: Element): Boolean {
        if (el.tagName().equals("table", ignoreCase = true)) {
            return getDirectTableRows(el).size >= 2
        }
        for (tbl in el.select("table")) {
            if (getDirectTableRows(tbl).size >= 2) return true
        }
        return false
    }

    private fun findTabTriggerText(doc: Document, id: String): String? {
        if (id.isEmpty() || !safeIdRegex.matches(id)) return null
        val tabLinks = runCatching {
            doc.select(
                "a[href=\"#$id\"], [data-target=\"#$id\"], [data-bs-target=\"#$id\"], " +
                    "[aria-controls=\"$id\"], [data-tab=\"$id\"], [data-tab=\"#$id\"], " +
                    "[onclick*=\"'$id'\"], [onclick*=\"\"$id\"\"]"
            )
        }.getOrNull() ?: return null
        val texts = tabLinks.map { it.text().trim() }.filter { it.isNotEmpty() }
        return if (texts.isEmpty()) null else texts.joinToString(" ")
    }

    private fun isNavChromeElement(el: Element): Boolean {
        var cur: Element? = el
        var depth = 0
        while (cur != null && depth < 6) {
            val curEl = cur
            val tag = curEl.tagName().lowercase(Locale.US)
            val cls = " ${curEl.className().lowercase(Locale.US)} "
            val role = curEl.attr("role").lowercase(Locale.US)
            if (tag == "nav" || tag == "footer" || tag == "select") return true
            // Only treat top-level site <header> as chrome; NEVER skip <article><header> or <section><header> date banners!
            if (tag == "header") {
                val pTag = curEl.parent()?.tagName()?.lowercase(Locale.US).orEmpty()
                if (pTag == "body" || cls.contains(" site-header ") || cls.contains(" main-header ") ||
                    cls.contains(" top-header ") || cls.contains(" navbar ")
                ) {
                    return true
                }
            }
            if (role == "tablist" || role == "navigation" ||
                cls.contains(" nav-tabs ") || cls.contains(" nav-pills ") ||
                cls.contains(" tab-nav ") || cls.contains(" tablist ") ||
                cls.contains(" navbar ") || cls.contains(" pagination ") ||
                cls.contains(" breadcrumb ")
            ) {
                return true
            }
            cur = curEl.parent()
            depth++
        }
        return false
    }

    private fun isLeafDataTable(table: Element): Boolean {
        if (!table.tagName().equals("table", ignoreCase = true)) return false
        if (table.select("table").any { it !== table }) return false
        return runCatching { getDirectTableRows(table).size >= 2 }.getOrDefault(false)
    }

    private fun isHiddenOrInactivePane(el: Element): Boolean {
        val style = el.attr("style").lowercase(Locale.US).replace(" ", "")
        if (style.contains("display:none") || style.contains("visibility:hidden") || el.hasAttr("hidden")) {
            return true
        }
        val cls = " ${el.className().lowercase(Locale.US)} "
        val role = el.attr("role").lowercase(Locale.US)
        val isPane = cls.contains(" tab-pane ") || cls.contains(" tab-panel ") || role == "tabpanel"
        if (isPane && !cls.contains(" active ") && !cls.contains(" show ") && !cls.contains(" in ") && !cls.contains(" current ")) {
            return true
        }
        return false
    }

    private fun isTableInsideHiddenInactivePane(table: Element): Boolean {
        var cur: Element? = table.parent()
        var depth = 0
        while (cur != null && depth < 8) {
            val curEl = cur
            if (curEl.tagName().equals("body", ignoreCase = true)) break
            if (isHiddenOrInactivePane(curEl)) return true
            cur = curEl.parent()
            depth++
        }
        return false
    }

    private fun findPaneContainerForTriggers(tabList: Element, triggerCount: Int): Element? {
        var anchor: Element? = tabList
        for (up in 0 until 3) {
            val curAnchor = anchor ?: break
            var sib = curAnchor.nextElementSibling()
            var step = 0
            while (sib != null && step < 4) {
                val curSib = sib
                val cls = curSib.className().lowercase(Locale.US)
                val childPanes = curSib.children().filter { ch ->
                    val t = ch.tagName().lowercase(Locale.US)
                    (t == "div" || t == "section" || t == "article") &&
                        (ch.selectFirst("table") != null || ch.className().lowercase(Locale.US).contains("tab"))
                }
                if (cls.contains("tab-content") || cls.contains("tab-panel") || childPanes.size == triggerCount) {
                    return curSib
                }
                sib = curSib.nextElementSibling()
                step++
            }
            anchor = curAnchor.parent()
        }
        return null
    }

    private fun buildTabPaneDateMap(doc: Document, contextWindow: Set<String>): IdentityHashMap<Element, String> {
        val map = IdentityHashMap<Element, String>()

        // 1. Explicit ID-linked tabs & aria-labelledby panes
        for (el in doc.select("[id], [aria-labelledby]")) {
            val id = el.id().trim()
            if (id.isNotEmpty() && safeIdRegex.matches(id)) {
                val trigTxt = findTabTriggerText(doc, id)
                if (trigTxt != null) {
                    val dates = extractAllDistinctDates(trigTxt, contextWindow)
                    if (dates.size == 1) {
                        map[el] = dates.first()
                        continue
                    }
                }
            }
            val labelledBy = el.attr("aria-labelledby").trim()
            if (labelledBy.isNotEmpty() && safeIdRegex.matches(labelledBy)) {
                val labelEl = doc.getElementById(labelledBy)
                if (labelEl != null) {
                    val dates = extractAllDistinctDates(labelEl.text(), contextWindow)
                    if (dates.size == 1) {
                        map[el] = dates.first()
                    }
                }
            }
        }

        // 2. Generic structural tab-list detector (NO CSS class dependency!)
        //    Any container holding 2..10 direct child triggers where >= 2 carry distinct single dates!
        val body = doc.body() ?: return map
        for (container in body.select("ul, ol, div, nav, section")) {
            if (container.selectFirst("table") != null) continue
            val children = container.children()
            if (children.size !in 2..10) continue
            val validTriggers = children.all { ch ->
                val t = ch.tagName().lowercase(Locale.US)
                (t == "li" || t == "a" || t == "button" || t == "div" || t == "span") && ch.text().trim().length <= 80
            }
            if (!validTriggers) continue

            val triggerDates = children.map { ch ->
                val ds = extractAllDistinctDates(ch.text(), contextWindow)
                if (ds.size == 1) ds.first() else null
            }
            val distinctDates = triggerDates.filterNotNull().toSet()
            if (distinctDates.size < 2) continue

            val paneContainer = findPaneContainerForTriggers(container, children.size) ?: continue
            val panes = paneContainer.children().filter { ch ->
                val t = ch.tagName().lowercase(Locale.US)
                t == "div" || t == "section" || t == "article"
            }
            val count = minOf(panes.size, triggerDates.size)
            for (k in 0 until count) {
                val dk = triggerDates[k]
                if (dk != null && !map.containsKey(panes[k])) {
                    map[panes[k]] = dk
                }
            }
        }

        return map
    }

    /**
     * Resolves ONLY direct / explicit date signals for each table (caption, dated tab pane,
     * ancestor header/data-date, table banner row, OR a NEW date heading appearing AFTER the previous table).
     * Does NOT store stale inherited dates from earlier tables so that `lastTableEffectiveDate`
     * (including dominant row dates from Tàu vào 15/12 -> Tàu rời 15/12 -> Tàu dời 15/12) is NEVER shadowed!
     */
    private fun resolveTableContextDates(doc: Document, contextWindow: Set<String>): IdentityHashMap<Element, String> {
        val result = IdentityHashMap<Element, String>()
        val paneDateMap = buildTabPaneDateMap(doc, contextWindow)
        val body = doc.body() ?: return result

        var pendingHeadingDate: String? = null
        val allElements = body.select("*")

        for (el in allElements) {
            if (isNavChromeElement(el)) continue

            val tag = el.tagName().lowercase(Locale.US)
            if (tag == "table") {
                val rows = runCatching { getDirectTableRows(el) }.getOrDefault(emptyList())
                if (rows.size < 2) continue

                var directDate: String? = null

                // 1. Explicit table caption date
                el.selectFirst("caption")?.text()?.let { cap ->
                    val ds = extractAllDistinctDates(cap, contextWindow)
                    if (ds.size == 1) directDate = ds.first()
                }

                // 2. Nearest ancestor in dated tab-pane map (strongest container signal!)
                if (directDate == null) {
                    var anc: Element? = el.parent()
                    var d = 0
                    while (anc != null && d < 8) {
                        val curAnc = anc
                        val paneD = paneDateMap[curAnc]
                        if (paneD != null) {
                            directDate = paneD
                            break
                        }
                        anc = curAnc.parent()
                        d++
                    }
                }

                // 3. Table's own banner / first header row date (most specific to this table)
                if (directDate == null) {
                    for (rIdx in 0 until minOf(2, rows.size)) {
                        val rTxt = rows[rIdx].text().trim()
                        if (rTxt.length in 5..220) {
                            val ds = extractAllDistinctDates(rTxt, contextWindow)
                            if (ds.size == 1) {
                                directDate = ds.first()
                                break
                            }
                        }
                    }
                }

                // 4. Consume NEW date heading that appeared specifically between the previous table and this table!
                //    MUST run BEFORE ancestor scan so a local `15/12` heading always overrides an outer page `<h1>16/12</h1>`!
                if (directDate == null && pendingHeadingDate != null) {
                    directDate = pendingHeadingDate
                }
                pendingHeadingDate = null

                // 5. Nearest SINGLE-DAY ancestor attribute/header ONLY (strictly skip multi-day containers wrapping 16/12 + 15/12!)
                if (directDate == null) {
                    var anc: Element? = el.parent()
                    var d = 0
                    while (anc != null && d < 5) {
                        val cur = anc
                        if (cur.tagName().equals("body", ignoreCase = true)) break
                        // If this ancestor wraps multiple distinct dates (e.g. both 16/12 and 15/12), STOP walking up!
                        val ancDates = extractAllDistinctDates(cur.text(), contextWindow)
                        if (ancDates.size > 1) break

                        val dataDate = cur.attr("data-date").ifBlank { cur.attr("data-day") }
                        if (dataDate.isNotBlank()) {
                            val ds = extractAllDistinctDates(dataDate, contextWindow)
                            if (ds.size == 1) {
                                directDate = ds.first()
                                break
                            }
                        }
                        val own = cur.ownText().trim()
                        if (own.length in 5..200) {
                            val ds = extractAllDistinctDates(own, contextWindow)
                            if (ds.size == 1) {
                                directDate = ds.first()
                                break
                            }
                        }
                        val headerEl = cur.selectFirst("> .panel-heading, > .card-header, > .accordion-header, > header, > h1, > h2, > h3, > h4, > h5")
                        if (headerEl != null && headerEl.selectFirst("table") == null) {
                            val ds = extractAllDistinctDates(headerEl.text(), contextWindow)
                            if (ds.size == 1) {
                                directDate = ds.first()
                                break
                            }
                        }
                        anc = cur.parent()
                        d++
                    }
                }

                if (directDate != null) {
                    result[el] = directDate
                }
                continue
            }

            // Skip elements containing a table, or inside a leaf ship data table
            if (el.selectFirst("table") != null) continue
            var insideLeafTable = false
            var p: Element? = el.parent()
            while (p != null) {
                val curP = p
                if (isLeafDataTable(curP)) {
                    insideLeafTable = true
                    break
                }
                p = curP.parent()
            }
            if (insideLeafTable) continue

            // Skip elements inside an already-dated tab pane so hidden panes don't leak into outer headings
            var inDatedPane = false
            var pa: Element? = el.parent()
            var pd = 0
            while (pa != null && pd < 8) {
                val curPa = pa
                if (paneDateMap.containsKey(curPa)) {
                    inDatedPane = true
                    break
                }
                pa = curPa.parent()
                pd++
            }
            if (inDatedPane) continue

            val txt = el.text().trim()
            if (txt.length !in 4..220) continue
            val isHeadingTag = tag == "h1" || tag == "h2" || tag == "h3" || tag == "h4" || tag == "h5" || tag == "h6" ||
                tag == "caption" || tag == "legend" || tag == "strong" || tag == "b" || tag == "button" ||
                tag == "header" || tag == "p" || tag == "label" || tag == "span" || tag == "div" || tag == "a" || tag == "li"
            if (!isHeadingTag) continue
            if (el.children().any { ch -> ch.text().trim() == txt }) continue

            val dates = extractAllDistinctDates(txt, contextWindow)
            if (dates.size == 1) {
                val low = txt.lowercase(viLocale)
                val looksLikeScheduleHeading = tag.startsWith("h") || tag == "strong" || tag == "b" ||
                    tag == "caption" || tag == "button" || tag == "header" ||
                    low.contains("ngày") || low.contains("kế hoạch") || low.contains("lịch") ||
                    low.contains("điều động") || low.contains("tàu") || low.contains("date") ||
                    txt.length <= 28
                if (looksLikeScheduleHeading) {
                    pendingHeadingDate = dates.first()
                }
            }
        }

        return result
    }

    private fun extractNearestTypeInElement(el: Element): String? {
        val idClass = "${el.id()} ${el.className()}"
        detectTypeFromIdentifier(idClass)?.let { return it }

        val candidates = el.select("h1, h2, h3, h4, h5, h6, .panel-heading, .card-header, .title, .header, caption, legend, strong, b, span, p, a, div, td, th")
        for (i in candidates.size - 1 downTo 0) {
            val c = candidates[i]
            if (c.selectFirst("table") != null) continue
            val txt = c.text().trim()
            if (txt.isNotEmpty() && txt.length <= 220) {
                detectSectionType(txt)?.let { return it }
            }
        }
        val full = el.text().trim()
        if (full.isNotEmpty() && full.length <= 240) {
            detectSectionType(full)?.let { return it }
        }
        return null
    }

    private fun extractNearestDateInElement(el: Element, validWindow: Set<String>): String? {
        val dataDate = el.attr("data-date").ifBlank { el.attr("data-day") }
        if (dataDate.isNotBlank()) {
            extractDateKey(dataDate, validWindow, allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
        }
        val inputs = el.select("input[value], option[selected]")
        for (i in inputs.size - 1 downTo 0) {
            val inp = inputs[i]
            val v = if (inp.tagName().equals("option", ignoreCase = true)) {
                inp.text().ifBlank { inp.attr("value") }
            } else {
                inp.attr("value")
            }
            extractDateKey(v, validWindow, allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
        }

        val candidates = el.select("h1, h2, h3, h4, h5, h6, .panel-heading, .card-header, .title, .date, caption, legend, strong, b, label, span, p")
        for (i in candidates.size - 1 downTo 0) {
            val c = candidates[i]
            if (c.selectFirst("table") != null) continue
            val txt = c.text().trim()
            if (txt.isNotEmpty() && txt.length <= 200) {
                extractDateKey(txt, validWindow, allowShortDate = true)?.let { return it }
            }
        }
        return null
    }

    private fun findContextTypeForTable(doc: Document, table: Element): String? {
        val cap = table.selectFirst("caption")?.text()
        if (cap != null) {
            detectSectionType(cap)?.let { return it }
        }
        detectTypeFromIdentifier("${table.id()} ${table.className()}")?.let { return it }

        var node: Element? = table
        var depth = 0
        while (node != null && depth < 6) {
            val cur = node
            if (cur.tagName().equals("body", ignoreCase = true)) break

            if (cur !== table) {
                detectTypeFromIdentifier("${cur.id()} ${cur.className()}")?.let { return it }
                findTabTriggerText(doc, cur.id().trim())?.let { tabTxt ->
                    detectSectionType(tabTxt)?.let { return it }
                }
            }

            var sib = cur.previousElementSibling()
            var steps = 0
            while (sib != null && steps < 8) {
                val curSib = sib
                if (containsDataTable(curSib)) {
                    // Check if curSib has a trailing section heading placed AFTER its last nested data table
                    val children = curSib.children()
                    for (ci in children.size - 1 downTo 0) {
                        val ch = children[ci]
                        if (containsDataTable(ch)) break
                        extractNearestTypeInElement(ch)?.let { return it }
                    }
                    break
                }
                extractNearestTypeInElement(curSib)?.let { return it }
                sib = curSib.previousElementSibling()
                steps++
            }

            node = cur.parent()
            depth++
        }
        return null
    }

    private fun findContextDateForTable(doc: Document, table: Element, validWindow: Set<String>): String? {
        val cap = table.selectFirst("caption")?.text()
        if (cap != null) {
            extractDateKey(cap, validWindow, allowShortDate = true)?.let { return it }
        }

        var node: Element? = table
        var depth = 0
        while (node != null && depth < 6) {
            val cur = node
            if (cur.tagName().equals("body", ignoreCase = true)) break

            val id = cur.id().trim()
            if (id.isNotEmpty()) {
                extractDateKey(id, validWindow, allowShortDate = false)?.let { return it }
                findTabTriggerText(doc, id)?.let { tabTxt ->
                    extractDateKey(tabTxt, validWindow, allowShortDate = true)?.let { return it }
                }
            }
            val dataDate = cur.attr("data-date").ifBlank { cur.attr("data-day") }
            if (dataDate.isNotBlank()) {
                extractDateKey(dataDate, validWindow, allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
            }

            var sib = cur.previousElementSibling()
            var steps = 0
            while (sib != null && steps < 6) {
                val curSib = sib
                if (containsDataTable(curSib)) break
                extractNearestDateInElement(curSib, validWindow)?.let { return it }
                sib = curSib.previousElementSibling()
                steps++
            }

            node = cur.parent()
            depth++
        }
        return null
    }

    private fun findPageDefaultDate(doc: Document, validWindow: Set<String>): String? {
        // 1. Date inputs (type="date", date-named inputs, OR any visible input whose value is a full dd/MM/yyyy or yyyy-MM-dd)
        for (inp in doc.select("input[value]")) {
            val type = inp.attr("type").lowercase(Locale.US)
            if (type == "hidden" || type == "submit" || type == "button" || type == "image" || type == "checkbox" || type == "radio") continue
            val rawVal = inp.attr("value").trim()
            val ident = "${inp.id()} ${inp.attr("name")} ${inp.className()}".lowercase(Locale.US)
            val isDateVal = fullDateRegex.matches(rawVal) || isoDateRegex.matches(rawVal)
            if (type == "date" || isDateVal || ident.contains("ngay") || ident.contains("date") || ident.contains("day") || ident.contains("lich")) {
                extractDateKey(rawVal, validWindow, allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
            }
        }
        // 2. Selected date dropdowns
        for (opt in doc.select("select option[selected]")) {
            val parentSel = opt.parent()
            val ident = "${parentSel?.id().orEmpty()} ${parentSel?.attr("name").orEmpty()}".lowercase(Locale.US)
            val v = opt.text().ifBlank { opt.attr("value") }.trim()
            if (ident.contains("ngay") || ident.contains("date") || ident.contains("day") || fullDateRegex.containsMatchIn(v)) {
                extractDateKey(v, validWindow, allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
            }
        }
        // 3. Active tab containing a date
        val activeTab = doc.selectFirst(".nav-tabs .active, .tab.active, .active[data-date], [aria-selected=true]")?.text()
        if (activeTab != null) {
            extractDateKey(activeTab, validWindow, allowShortDate = true)?.let { return it }
        }
        // 4. Schedule banner/heading (catches un-updated pages still showing yesterday's schedule!)
        for (el in doc.select("h1, h2, h3, h4, h5, .page-title, .title, .schedule-title, caption, strong, b, label, p")) {
            if (el.selectFirst("table") != null) continue
            val txt = el.text().trim()
            if (txt.length in 6..220) {
                val low = txt.lowercase(viLocale)
                if (low.contains("kế hoạch") || low.contains("lịch tàu") || low.contains("điều động") ||
                    low.contains("tàu vào") || low.contains("tàu rời") || low.contains("tàu đến") ||
                    low.contains("tàu dời") || low.startsWith("ngày ") || low.startsWith("ngày:")
                ) {
                    extractDateKey(txt, validWindow, allowShortDate = true)?.let { return it }
                }
            }
        }
        return null
    }

    private fun getDirectTableRows(table: Element): List<Element> {
        val rows = mutableListOf<Element>()
        for (child in table.children()) {
            val tag = child.tagName().lowercase(Locale.US)
            if (tag == "tr") {
                rows.add(child)
            } else if (tag == "thead" || tag == "tbody" || tag == "tfoot") {
                for (grand in child.children()) {
                    if (grand.tagName().equals("tr", ignoreCase = true)) {
                        rows.add(grand)
                    }
                }
            }
        }
        return rows
    }

    private fun getDirectRowCells(tr: Element): List<Element> {
        val cells = mutableListOf<Element>()
        for (child in tr.children()) {
            val tag = child.tagName().lowercase(Locale.US)
            if (tag == "td" || tag == "th") {
                cells.add(child)
            }
        }
        return cells
    }

    private fun hasStrikeThrough(el: Element): Boolean {
        val style = el.attr("style").lowercase(Locale.US)
        val cls = el.className().lowercase(Locale.US)
        if (style.contains("line-through") || cls.contains("cancel") || cls.contains("strike") || cls.contains("huy")) {
            return true
        }
        if (el.selectFirst("del, s, strike") != null) return true
        for (styled in el.select("[style]")) {
            if (styled.attr("style").lowercase(Locale.US).contains("line-through")) return true
        }
        return false
    }

    private fun expandTableGrid(rows: List<Element>): List<GridRow> {
        val grid = mutableListOf<GridRow>()
        val activeRowspans = HashMap<Int, RowspanCarry>()

        for (tr in rows) {
            val cellEls = getDirectRowCells(tr)
            if (cellEls.isEmpty()) continue

            val rowStruck = tr.attr("style").lowercase(Locale.US).contains("line-through") ||
                tr.className().lowercase(Locale.US).contains("cancel") ||
                tr.className().lowercase(Locale.US).contains("huy")

            val thCount = cellEls.count { it.tagName().equals("th", ignoreCase = true) }
            val rowCells = mutableListOf<String>()
            val struckCols = HashSet<Int>()
            val carriedCols = HashSet<Int>()
            var colIdx = 0

            fun fillCarriedUpToCurrent() {
                while (activeRowspans.containsKey(colIdx)) {
                    val carry = activeRowspans[colIdx]
                    if (carry != null) {
                        rowCells.add(carry.text)
                        if (carry.struck) struckCols.add(colIdx)
                        carriedCols.add(colIdx)
                        carry.remaining -= 1
                        if (carry.remaining <= 0) {
                            activeRowspans.remove(colIdx)
                        }
                    } else {
                        rowCells.add("")
                    }
                    colIdx++
                }
            }

            for ((elIdx, el) in cellEls.withIndex()) {
                fillCarriedUpToCurrent()
                val txt = multiSpaceRegex.replace(el.text(), " ").trim()
                val cellStruck = hasStrikeThrough(el)
                val colspan = el.attr("colspan").toIntOrNull()?.coerceIn(1, 10) ?: 1
                val rowspan = el.attr("rowspan").toIntOrNull()?.coerceIn(1, 20) ?: 1

                val lowTxt = txt.lowercase(viLocale)
                val splitSttAndShip = colspan == 2 && elIdx == 0 && (
                    lowTxt.contains("tên tàu") || lowTxt.contains("tàu vào") ||
                        lowTxt.contains("tàu rời") || lowTxt.contains("tàu dời") ||
                        (thCount >= 1 && lowTxt.contains("tàu"))
                    )
                for (c in 0 until colspan) {
                    val cellText = if (splitSttAndShip && c == 0) "STT" else txt
                    rowCells.add(cellText)
                    if (cellStruck) struckCols.add(colIdx)
                    if (rowspan > 1) {
                        activeRowspans[colIdx] = RowspanCarry(cellText, cellStruck, rowspan - 1)
                    }
                    colIdx++
                }
            }

            if (activeRowspans.isNotEmpty()) {
                val maxCarryCol = activeRowspans.keys.maxOrNull() ?: -1
                while (colIdx <= maxCarryCol) {
                    val carry = activeRowspans[colIdx]
                    if (carry != null) {
                        rowCells.add(carry.text)
                        if (carry.struck) struckCols.add(colIdx)
                        carriedCols.add(colIdx)
                        carry.remaining -= 1
                        if (carry.remaining <= 0) {
                            activeRowspans.remove(colIdx)
                        }
                    } else {
                        rowCells.add("")
                    }
                    colIdx++
                }
            }

            grid.add(GridRow(rowCells, struckCols, carriedCols, cellEls.size, thCount, rowStruck))
        }
        return grid
    }

    private fun mergeSubHeaders(parentHeaders: List<String>, subHeaders: List<String>): List<String> {
        if (parentHeaders.isEmpty() || subHeaders.size >= parentHeaders.size) return subHeaders
        val merged = parentHeaders.toMutableList()
        var subIdx = 0
        var i = 0
        while (i < merged.size && subIdx < subHeaders.size) {
            val cur = merged[i]
            val isDuplicateGroup = (i + 1 < merged.size && merged[i + 1] == cur) ||
                (i > 0 && parentHeaders[i - 1] == cur)
            if (isDuplicateGroup) {
                val sub = subHeaders[subIdx]
                merged[i] = if (cur.isNotBlank() && sub.isNotBlank()) "$cur - $sub" else sub.ifBlank { cur }
                subIdx++
            }
            i++
        }
        return merged
    }

    private fun isNonShipRosterTable(headers: List<String>): Boolean {
        if (headers.isEmpty()) return false
        val joined = headers.joinToString(" ").lowercase(viLocale)
        val hasShipColumns = joined.contains("tên tàu") || joined.contains("tàu vào") ||
            joined.contains("tàu rời") || joined.contains("tàu dời") ||
            joined.contains("vessel") || joined.contains("ship") ||
            joined.contains("grt") || joined.contains("dwt") ||
            joined.contains("dài") || joined.contains("loa") ||
            joined.contains("m'n") || joined.contains("mớn") || joined.contains("cầu bến")
        val hasRosterColumns = joined.contains("hoa tiêu") || joined.contains("trực") ||
            joined.contains("dự bị") || joined.contains("ca trực") || joined.contains("danh sách")
        return hasRosterColumns && !hasShipColumns
    }

    private fun looksLikePilotName(cleanName: String): Boolean {
        if (cleanName.isBlank()) return true
        if (hasDigitRegex.containsMatchIn(cleanName)) return false
        if (pilotSuffixInitialRegex.matches(cleanName)) return true

        val words = cleanName.split(" ").filter { it.isNotBlank() }
        if (words.size == 1 && vnDiacriticCharRegex.containsMatchIn(cleanName) && cleanName.length <= 10) {
            return true
        }
        if (words.size in 2..4 && vnDiacriticCharRegex.containsMatchIn(cleanName) && cleanName.length <= 22) {
            val low = cleanName.lowercase(viLocale)
            val hasMaritimeWord = low.contains("tàu") || low.contains("sà lan") || low.contains("biển") ||
                low.contains("cảng") || low.contains("hải") || low.contains("việt") ||
                low.contains("sông") || low.contains("đông") || low.contains("nam") ||
                low.contains("phương đông") || low.contains("thành công") || low.contains("hòa phát") ||
                low.contains("hoàng") || low.contains("tân")
            if (!hasMaritimeWord) return true
        }
        return false
    }

    private fun findColumnIndex(
        headers: List<String>,
        keywords: List<String>,
        excludeKeywords: List<String> = emptyList()
    ): Int {
        for (kw in keywords) {
            for (i in headers.indices) {
                val h = headers[i].lowercase(viLocale)
                if (excludeKeywords.any { h.contains(it) }) continue
                if (h.contains(kw)) return i
            }
        }
        return -1
    }

    private fun mergeContinuationIntoParent(
        parent: JSONObject,
        alignedHeaders: List<String>,
        rawCells: List<String>,
        carriedCols: Set<Int>
    ) {
        val parentDetails = parent.optJSONObject("details") ?: JSONObject()

        val existingTime = parent.optString("time").trim()
        if (existingTime.isBlank() || existingTime == "00:00") {
            val subTimeRes = extractRowTimeInfo(alignedHeaders, rawCells, parent.optString("type", "in"), emptySet())
            if (subTimeRes.time.isNotBlank() && subTimeRes.time != "00:00") {
                parent.put("time", subTimeRes.time)
                parent.put("sortMinutes", extractSortMinutes(subTimeRes.time))
                if (subTimeRes.rescheduled) {
                    parent.put("isRescheduled", true)
                    if (subTimeRes.oldTime.isNotBlank()) parent.put("oldTime", subTimeRes.oldTime)
                }
            }
        }

        // If continuation row carries an explicit past date (e.g. yesterday 15/12) and parent had no row date, tag parent!
        if (!parent.optBoolean("hasExplicitRowDate", false)) {
            val validWin = buildValidDateWindow()
            val subDate = extractRowDateKey(alignedHeaders, rawCells, parent.optString("type", "in"), validWin)
            if (subDate != null) {
                parent.put("dateKey", subDate)
                parent.put("dateDisplay", formatDateFull(subDate))
                parent.put("hasExplicitRowDate", true)
            }
        }

        val joinedSub = rawCells.joinToString(" ").lowercase(viLocale)
        if (ParserConfig.current.cancelKeywords.any { joinedSub.contains(it) }) {
            parent.put("isCancelled", true)
        } else if (rawCells.size <= 4 && ParserConfig.current.rescheduleKeywords.any { joinedSub.contains(it) }) {
            parent.put("isRescheduled", true)
        }

        val isShiftedRow = carriedCols.isEmpty() && rawCells.size < alignedHeaders.size
        for (i in rawCells.indices) {
            if (carriedCols.contains(i)) continue
            val v = rawCells[i].trim()
            if (v.isBlank()) continue
            val key = if (isShiftedRow) {
                if (timeRegex.containsMatchIn(v)) "Giờ bổ sung" else "Hoa tiêu"
            } else if (i < alignedHeaders.size && alignedHeaders[i].isNotBlank()) {
                alignedHeaders[i]
            } else {
                "Hoa tiêu"
            }
            val existing = parentDetails.optString(key, "").trim()
            if (existing.isBlank()) {
                parentDetails.put(key, v)
            } else if (!existing.contains(v, ignoreCase = true)) {
                parentDetails.put(key, "$existing / $v")
            }
        }
        parent.put("details", parentDetails)
    }

    /**
     * Pre-scans a table's data rows to check if the table's rows overwhelmingly share a specific date
     * (e.g., all/most rows in a Tàu vào or Tàu rời table carry 15/12/2026).
     */
    private fun detectDominantRowDateInTable(
        gridRows: List<GridRow>,
        contextWindow: Set<String>,
        fallbackType: String
    ): String? {
        var headers = listOf<String>()
        var lastWasHeader = false
        val dateCounts = HashMap<String, Int>()
        var totalDatedRows = 0

        for ((idx, gridRow) in gridRows.withIndex()) {
            val rawCells = gridRow.cells
            val nonEmpty = rawCells.filter { it.isNotBlank() }
            if (nonEmpty.isEmpty()) continue
            val rowJoined = nonEmpty.joinToString(" ").lowercase(viLocale)

            if ((gridRow.physicalCellCount <= 2 || nonEmpty.distinct().size <= 2) && gridRow.carriedCols.isEmpty()) {
                lastWasHeader = false
                continue
            }

            val isSubHeaderRow = lastWasHeader &&
                !rawCells[0].matches(sttTokenRegex) &&
                !timeRegex.containsMatchIn(rowJoined) &&
                (gridRow.thCount >= 1 || rawCells.size < headers.size) &&
                (rowJoined.contains("ngày") || rowJoined.contains("giờ") || rowJoined.contains("từ") || rowJoined.contains("đến") || rowJoined.contains("dài"))

            val isHeader = gridRow.carriedCols.isEmpty() && (
                idx == 0 ||
                    gridRow.thCount >= 2 ||
                    rowJoined.contains("tên tàu") ||
                    rowJoined.contains("tàu vào cảng") ||
                    rowJoined.contains("tàu rời cảng") ||
                    rowJoined.contains("tàu dời") ||
                    rowJoined.contains("tàu di chuyển") ||
                    (rowJoined.contains("grt") && (rowJoined.contains("cầu bến") || rowJoined.contains("dài") || rowJoined.contains("từ"))) ||
                    (rowJoined.contains("dwt") && (rowJoined.contains("dài") || rowJoined.contains("mớn") || rowJoined.contains("tên tàu"))) ||
                    isSubHeaderRow
                )
            if (isHeader) {
                headers = if (lastWasHeader && rawCells.size < headers.size) mergeSubHeaders(headers, rawCells) else rawCells
                lastWasHeader = true
                continue
            }
            lastWasHeader = false
            if (rawCells.size < 3) continue

            val hasSttFirst = rawCells[0].matches(sttTokenRegex)
            val alignedHeaders = if (hasSttFirst && headers.size == rawCells.size - 1) listOf("STT") + headers else headers
            val rowDate = extractRowDateKey(alignedHeaders, rawCells, fallbackType, contextWindow)
            if (rowDate != null) {
                dateCounts[rowDate] = (dateCounts[rowDate] ?: 0) + 1
                totalDatedRows++
            }
        }

        if (totalDatedRows == 0) return null
        var bestDate: String? = null
        var bestCount = 0
        for ((dk, cnt) in dateCounts) {
            if (cnt > bestCount) {
                bestCount = cnt
                bestDate = dk
            }
        }
        return if (bestDate != null && bestCount.toDouble() / totalDatedRows.toDouble() >= 0.65) bestDate else null
    }

    /**
     * Detects a table's movement type ("in" / "out" / "move") from its own top header rows
     * (handles tables where "Tàu vào cảng" / "Tàu rời cảng" / "Tàu dời tại cảng" is inside `<th>`, not above `<table>`).
     */
    private fun detectTypeFromTableHeaderRows(gridRows: List<GridRow>): String? {
        val lim = minOf(3, gridRows.size)
        for (i in 0 until lim) {
            val row = gridRows[i]
            val nonEmpty = row.cells.filter { it.isNotBlank() }
            if (nonEmpty.isEmpty()) continue
            if (nonEmpty.distinct().size <= 2) {
                detectSectionType(nonEmpty.distinct().joinToString(" "))?.let { return it }
            }
            detectTypeFromHeaders(nonEmpty)?.let { return it }
        }
        return null
    }

    fun parseHtmlTables(
        html: String,
        sourceName: String,
        defaultDateKey: String = getVnDateKey(0),
        preferDefaultDate: Boolean = false
    ): List<JSONObject> {
        return parseHtmlTablesDoc(Jsoup.parse(html), sourceName, defaultDateKey, preferDefaultDate)
    }

    private fun parseHtmlTablesDoc(
        doc: Document,
        sourceName: String,
        defaultDateKey: String = getVnDateKey(0),
        preferDefaultDate: Boolean = false
    ): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        val seen = HashSet<String>()
        val todayKey = getVnDateKey(0)
        val validWindow = buildValidDateWindow()
        val contextWindow = buildContextDateWindow()
        val recentPastSet = buildRecentPastSet()
        val tableDateMap = if (preferDefaultDate) {
            IdentityHashMap<Element, String>()
        } else {
            resolveTableContextDates(doc, contextWindow)
        }
        val pageDate = if (preferDefaultDate) {
            defaultDateKey
        } else {
            findPageDefaultDate(doc, contextWindow) ?: defaultDateKey
        }

        var lastTableEffectiveDate: String? = null

        for (table in doc.select("table")) {
            val rawRows = runCatching { getDirectTableRows(table) }.getOrDefault(emptyList())
            if (rawRows.size < 2) continue

            val gridRows = expandTableGrid(rawRows)
            if (gridRows.size < 2) continue

            val tableContextType = findContextTypeForTable(doc, table)
            val tableHeaderType = detectTypeFromTableHeaderRows(gridRows)
            val effectiveTableType = tableContextType ?: tableHeaderType
            var currentType: String? = effectiveTableType

            // Use ONLY direct table/pane/new-heading dates from resolveTableContextDates (NEVER walk up past sibling tables to page header 16/12!)
            val explicitContextDate = if (preferDefaultDate) {
                null
            } else {
                tableDateMap[table]
            }
            val dominantRowDate = if (preferDefaultDate) {
                null
            } else {
                detectDominantRowDateInTable(gridRows, contextWindow, effectiveTableType ?: "in")
            }

            val resolvedTableSignal = dominantRowDate ?: explicitContextDate

            // Guard A: Hidden/inactive tab pane with NO confirmed >= todayKey date -> NEVER leak into Today!
            if (!preferDefaultDate && isTableInsideHiddenInactivePane(table)) {
                if (resolvedTableSignal == null || resolvedTableSignal < todayKey) {
                    continue
                }
            }

            var currentDate = if (preferDefaultDate) {
                defaultDateKey
            } else {
                resolvedTableSignal ?: lastTableEffectiveDate ?: pageDate
            }

            if (!preferDefaultDate && resolvedTableSignal != null) {
                lastTableEffectiveDate = resolvedTableSignal
            }

            // Fast skip: if entire table is clearly dated before Today and has no future row overrides, skip immediately!
            if (!preferDefaultDate && currentDate < todayKey && (dominantRowDate == null || dominantRowDate < todayKey)) {
                continue
            }
            var headers = listOf<String>()
            var lastRowWasHeader = false
            var skipCurrentTable = false
            var lastShipInTable: JSONObject? = null

            for ((idx, gridRow) in gridRows.withIndex()) {
                val rawCells = gridRow.cells
                val nonEmptyCells = rawCells.filter { it.isNotBlank() }
                if (nonEmptyCells.isEmpty()) continue

                val distinctNonEmpty = nonEmptyCells.distinct()
                val rowJoined = distinctNonEmpty.joinToString(" ").lowercase(viLocale)

                // Catch BOTH narrow rows AND full-width `<td colspan="9">Ngày 15/12/2026</td>` divider rows!
                if ((gridRow.physicalCellCount <= 2 || distinctNonEmpty.size <= 2) && gridRow.carriedCols.isEmpty()) {
                    detectSectionType(rowJoined)?.let {
                        currentType = it
                        lastShipInTable = null
                    }
                    val divDates = extractAllDistinctDates(rowJoined, contextWindow)
                    if (divDates.size == 1) {
                        val dk = divDates.first()
                        currentDate = dk
                        if (!preferDefaultDate) {
                            lastTableEffectiveDate = dk
                        }
                    }
                    lastRowWasHeader = false
                    continue
                }

                val isSubHeaderRow = lastRowWasHeader &&
                    !rawCells[0].matches(sttTokenRegex) &&
                    !timeRegex.containsMatchIn(rowJoined) &&
                    (gridRow.thCount >= 1 || rawCells.size < headers.size) &&
                    (rowJoined.contains("ngày") || rowJoined.contains("giờ") || rowJoined.contains("từ") || rowJoined.contains("đến") || rowJoined.contains("dài"))

                val isHeader = gridRow.carriedCols.isEmpty() && (
                    idx == 0 ||
                        gridRow.thCount >= 2 ||
                        rowJoined.contains("tên tàu") ||
                        rowJoined.contains("tàu vào cảng") ||
                        rowJoined.contains("tàu rời cảng") ||
                        rowJoined.contains("tàu dời") ||
                        rowJoined.contains("tàu di chuyển") ||
                        (rowJoined.contains("grt") && (rowJoined.contains("cầu bến") || rowJoined.contains("dài") || rowJoined.contains("từ"))) ||
                        (rowJoined.contains("dwt") && (rowJoined.contains("dài") || rowJoined.contains("mớn") || rowJoined.contains("tên tàu"))) ||
                        isSubHeaderRow
                    )

                if (isHeader) {
                    val headerSecType = if (distinctNonEmpty.size <= 2) {
                        detectSectionType(rowJoined)
                    } else if (currentType == null) {
                        detectTypeFromHeaders(distinctNonEmpty)
                    } else {
                        null
                    }
                    if (headerSecType != null) {
                        currentType = headerSecType
                        lastShipInTable = null
                    }
                    val hdrDates = extractAllDistinctDates(rowJoined, contextWindow)
                    if (hdrDates.size == 1) {
                        val dk = hdrDates.first()
                        currentDate = dk
                        if (!preferDefaultDate) {
                            lastTableEffectiveDate = dk
                        }
                    }
                    headers = if (lastRowWasHeader && rawCells.size < headers.size) {
                        mergeSubHeaders(headers, rawCells)
                    } else {
                        rawCells
                    }
                    skipCurrentTable = isNonShipRosterTable(headers)
                    lastRowWasHeader = true
                    continue
                }
                lastRowWasHeader = false

                if (skipCurrentTable) continue
                if (rawCells.size < 3) continue

                val hasSttFirst = rawCells[0].matches(sttTokenRegex)
                val alignedHeaders = if (hasSttFirst && headers.size == rawCells.size - 1) {
                    listOf("STT") + headers
                } else {
                    headers
                }

                val nameColIdx = findColumnIndex(
                    alignedHeaders,
                    listOf("tên tàu", "tàu vào", "tàu rời", "tàu dời", "vessel", "ship", "tàu"),
                    excludeKeywords = listOf("loại", "quốc", "cờ", "hô hiệu", "chủ", "đại lý", "hoa tiêu")
                )

                // Continuation row via rowspan on name column
                if (nameColIdx >= 0 && gridRow.carriedCols.contains(nameColIdx)) {
                    val parentShip = lastShipInTable
                    if (parentShip != null) {
                        mergeContinuationIntoParent(parentShip, alignedHeaders, rawCells, gridRow.carriedCols)
                    }
                    continue
                }

                val expectedCols = alignedHeaders.size
                if (nameColIdx >= 0) {
                    val rawCellAtName = if (nameColIdx < rawCells.size) rawCells[nameColIdx].trim() else ""
                    if (rawCellAtName.isBlank()) {
                        val parentShip = lastShipInTable
                        if (parentShip != null) {
                            mergeContinuationIntoParent(parentShip, alignedHeaders, rawCells, gridRow.carriedCols)
                        }
                        continue
                    }
                }
                if (expectedCols >= 6 && gridRow.physicalCellCount <= 4 && gridRow.carriedCols.isEmpty()) {
                    val parentShip = lastShipInTable
                    if (parentShip != null) {
                        mergeContinuationIntoParent(parentShip, alignedHeaders, rawCells, gridRow.carriedCols)
                    }
                    continue
                }

                val effectiveNameIdx = when {
                    nameColIdx >= 0 && nameColIdx < rawCells.size -> nameColIdx
                    hasSttFirst && rawCells.size > 1 -> 1
                    else -> 0
                }
                val rawName = rawCells[effectiveNameIdx]

                val name = cleanShipName(rawName)
                val nameLow = name.lowercase(viLocale).trim()
                if (name.length < 2 || ParserConfig.current.skipShipNames.any { nameLow == it } || name.matches(digitsOnlyRegex)) continue

                // Vessel dimensions (LOA / Mớn / DWT / GRT):
                // Accept rows with dimensions OR with an explicit numeric STT (preserves barges/tugs/coastal vessels on Cảng vụ!)
                val dims = extractVesselDimensions(alignedHeaders, rawCells)
                if (!dims.hasAny && !hasSttFirst) {
                    val parentShip = lastShipInTable
                    if (parentShip != null) {
                        mergeContinuationIntoParent(parentShip, alignedHeaders, rawCells, gridRow.carriedCols)
                    }
                    continue
                }

                // Secondary safety check: reject if extracted name equals pilot column or matches pilot pattern without route
                val pilotColIdx = findColumnIndex(alignedHeaders, listOf("hoa tiêu", "pilot"))
                val pilotCellVal = if (pilotColIdx in rawCells.indices) cleanShipName(rawCells[pilotColIdx]) else ""
                if (pilotCellVal.isNotBlank() && pilotCellVal == name && effectiveNameIdx != pilotColIdx) {
                    continue
                }

                val routeExcludes = listOf(
                    "ngày", "ngay", "giờ", "gio", "thời gian", "t.g", "tg", "t/g",
                    "eta", "etd", "pob", "date", "time", "dự kiến", "thực hiện", "lúc",
                    "cập nhật", "tên tàu", "tàu đến", "tàu vào", "tàu rời", "hoa tiêu",
                    "tuyến luồng", "tuyen luong", "luồng", "luong", "tuyến", "đại lý", "tàu lai"
                )
                val strictFrom = pickPlaceField(alignedHeaders, rawCells, listOf("từ cầu", "từ bến", "từ vị trí", "từ", "from"), routeExcludes)
                val genericBerth = pickPlaceField(alignedHeaders, rawCells, listOf("vị trí neo đậu", "vị trí neo", "cầu bến", "vị trí", "cầu", "bến"), routeExcludes)
                val toPlace = pickPlaceField(alignedHeaders, rawCells, listOf("đến cầu", "đến bến", "đến vị trí", "vào cầu", "đến", "tới", "to"), routeExcludes)

                val fromPlace = strictFrom ?: genericBerth
                val route = listOfNotNull(fromPlace, toPlace).distinct().joinToString(" → ")
                val channel = pickField(alignedHeaders, rawCells, listOf("tuyến luồng", "tuyen luong", "luồng", "tuyến"))?.trim().orEmpty()
                val agency = pickField(alignedHeaders, rawCells, listOf("đại lý", "dai ly", "agent", "agency"))?.trim().orEmpty()
                val flag = pickField(alignedHeaders, rawCells, listOf("quốc tịch", "quoc tich", "cờ", "flag"))?.trim().orEmpty()
                val callsign = pickField(alignedHeaders, rawCells, listOf("hô hiệu", "ho hieu", "callsign", "call sign"))?.trim().orEmpty()

                // Cảng vụ single-source: keep all valid vessel rows

                val specParts = mutableListOf<String>()
                if (dims.loa.isNotEmpty()) specParts.add("Dài: ${dims.loa}")
                if (dims.draft.isNotEmpty()) specParts.add("Mớn: ${dims.draft}")
                if (dims.dwt.isNotEmpty()) specParts.add("DWT: ${dims.dwt}")
                if (dims.grt.isNotEmpty()) specParts.add("GRT: ${dims.grt}")
                val spec = specParts.joinToString(" • ")

                val detailMap = JSONObject()
                for (i in rawCells.indices) {
                    val key = if (i < alignedHeaders.size && alignedHeaders[i].isNotBlank()) alignedHeaders[i] else "Cột ${i + 1}"
                    if (rawCells[i].isNotBlank()) {
                        detailMap.put(key, rawCells[i])
                    }
                }

                val typeColVal = pickField(
                    alignedHeaders,
                    rawCells,
                    listOf("loại lượt", "loại tác nghiệp", "tác nghiệp", "hình thức", "hướng", "điều động", "vào/ra", "đến/rời", "vào/rời", "lượt", "trạng thái", "loại", "type", "status", "action"),
                    excludeKeywords = listOf("hàng", "hang", "hàng hóa", "hang hoa", "loại tàu", "loai tau", "cargo", "vessel type", "ship type")
                )
                val colType = if (typeColVal != null) detectTypeFromTypeCell(typeColVal) else null
                val headerType = detectTypeFromHeaders(alignedHeaders)
                val rowPhraseType = detectSectionType(rowJoined)
                val routeType = inferTypeFromRoute(strictFrom ?: fromPlace, toPlace)

                // Priority: explicit section/table heading -> explicit movement column -> header columns -> row phrase -> route inference
                val explicitType = currentType ?: colType ?: headerType ?: rowPhraseType
                val finalType = explicitType ?: routeType ?: "in"

                val extractedRowDate = if (preferDefaultDate) {
                    null
                } else {
                    extractRowDateKey(alignedHeaders, rawCells, finalType, validWindow)
                }
                // Strictly prevent yesterday / recent past rows from leaking into Today or Tomorrow on multi-day pages!
                if (extractedRowDate != null && (recentPastSet.contains(extractedRowDate) || extractedRowDate < todayKey)) {
                    continue
                }
                val finalDateKey = if (preferDefaultDate) {
                    defaultDateKey
                } else {
                    extractedRowDate ?: currentDate
                }
                // Hard guard: NEVER emit any ship dated before Today (e.g., 15/12/2026)!
                if (!preferDefaultDate && finalDateKey < todayKey) {
                    continue
                }

                val timeInfo = extractRowTimeInfo(alignedHeaders, rawCells, finalType, gridRow.struckCols)
                val time = timeInfo.time
                val leaveVtTime = extractLeaveVtTime(alignedHeaders, rawCells, finalType)

                val rawNoteCell = pickField(alignedHeaders, rawCells, listOf("ghi chú", "trạng thái", "tình trạng", "diễn giải", "note", "remark", "status")) ?: ""
                val noteLower = rawNoteCell.lowercase(viLocale)

                val rules = ParserConfig.current
                // Check cancel keywords STRICTLY inside Ghi chú / Trạng thái column (never rowJoined -> eliminates false 33 cancelled!)
                val isCancelled = gridRow.rowStruck ||
                    gridRow.struckCols.contains(effectiveNameIdx) ||
                    (noteLower.isNotBlank() && rules.cancelKeywords.any { noteLower.contains(it) })
                val noteHasReschedKw = noteLower.isNotBlank() && rules.rescheduleKeywords.any { noteLower.contains(it) }
                var finalTimeStr = time
                var finalOldTimeStr = timeInfo.oldTime
                var finalOldDateStr = timeInfo.oldDateKey
                var finalNewDateStr = timeInfo.newDateKey
                val isRescheduled = !isCancelled && (timeInfo.rescheduled || noteHasReschedKw)

                if (isRescheduled && finalOldTimeStr.isBlank() && rawNoteCell.isNotBlank()) {
                    val noteTimes = timeRegex.findAll(rawNoteCell)
                        .map { "${it.groupValues[1].padStart(2, '0')}:${it.groupValues[2]}" }
                        .toList()
                    val noteNewTime = noteTimes.lastOrNull()
                    if (noteNewTime != null && finalTimeStr.isNotBlank() && noteNewTime != finalTimeStr) {
                        finalOldTimeStr = finalTimeStr
                        finalTimeStr = noteNewTime
                        val span = resolveRescheduleDates(finalDateKey, finalOldTimeStr, finalTimeStr)
                        finalOldDateStr = span.oldDateKey
                        finalNewDateStr = span.newDateKey
                    }
                }
                val finalSortMin = extractSortMinutes(finalTimeStr)

                val item = JSONObject().apply {
                    put("source", sourceName)
                    put("fromCangVu", sourceName == "Cảng vụ TP.HCM")
                    put("canonKey", canonicalShipKey(name))
                    put("dateKey", finalDateKey)
                    put("dateDisplay", formatDateFull(finalDateKey))
                    put("hasExplicitRowDate", extractedRowDate != null)
                    put("type", finalType)
                    put("typeExplicit", explicitType != null)
                    put("name", name)
                    put("time", finalTimeStr)
                    put("leaveVtTime", leaveVtTime)
                    put("oldTime", finalOldTimeStr)
                    put("oldDateKey", finalOldDateStr)
                    put("newDateKey", finalNewDateStr)
                    put("isRescheduled", isRescheduled)
                    put("isCancelled", isCancelled)
                    put("sortMinutes", finalSortMin)
                    put("route", route)
                    put("channel", channel)
                    put("agency", agency)
                    put("flag", flag)
                    put("callsign", callsign)
                    put("loa", dims.loa)
                    put("draft", dims.draft)
                    put("dwt", dims.dwt)
                    put("grt", dims.grt)
                    put("spec", spec)
                    put("details", detailMap)
                }

                if (seen.add(buildDedupKey(item))) {
                    result.add(item)
                    lastShipInTable = item
                }
            }
        }
        return if (preferDefaultDate) {
            result.filter { !recentPastSet.contains(it.optString("dateKey")) }
        } else {
            result.filter { it.optString("dateKey") >= todayKey }
        }
    }

    private fun extractRowDateKey(
        headers: List<String>,
        cells: List<String>,
        moveType: String,
        validWindow: Set<String>
    ): String? {
        val baseIgnoredHeaders = listOf("cập nhật", "ngày lập", "ngày đăng", "ngày tạo")
        val oppositeMoveDateHeaders = when (moveType) {
            "in" -> listOf("rời cảng", "ngày rời", "giờ rời", "ngày đi", "giờ đi", "xuất bến", "xuất cảng", "etd")
            "out" -> listOf("đến cảng", "vào cảng", "ngày đến", "ngày vào", "ngày cập", "giờ đến", "giờ vào", "vào cầu", "eta")
            "move" -> listOf("rời cảng", "ngày rời cảng", "thời gian rời cảng", "ngày đến", "ngày vào")
            else -> emptyList()
        }
        val ignoredDateHeaders = baseIgnoredHeaders + oppositeMoveDateHeaders

        val preferredKeywords = when (moveType) {
            "out" -> listOf("ngày rời", "thời gian rời", "ngày ra", "ngày đi", "etd", "rời")
            "move" -> listOf("ngày dời", "thời gian di chuyển", "ngày chuyển", "ngày di chuyển")
            else -> listOf("ngày vào", "ngày đến", "dự kiến đến", "ngày cập", "eta")
        }
        val strictDateKeywords = listOf("ngày", "ngay", "date")
        val datetimeKeywords = listOf("eta", "etd", "pob", "thời gian", "t.g", "tg", "t/g", "dự kiến", "lúc", "kế hoạch", "khởi hành", "thực hiện", "giờ")

        for (i in headers.indices) {
            if (i >= cells.size) break
            val h = headers[i].lowercase(viLocale)
            val c = cells[i]
            if (c.isBlank() || ignoredDateHeaders.any { h.contains(it) }) continue
            if (preferredKeywords.any { h.contains(it) }) {
                val isStrict = strictDateKeywords.any { h.contains(it) }
                val found = extractDateKey(c, validWindow, allowShortDate = true, allowDashOrDotShort = isStrict, allowBareDay = isStrict)
                if (found != null) return found
            }
        }

        for (i in headers.indices) {
            if (i >= cells.size) break
            val h = headers[i].lowercase(viLocale)
            val c = cells[i]
            if (c.isBlank() || ignoredDateHeaders.any { h.contains(it) }) continue
            if (strictDateKeywords.any { h.contains(it) }) {
                val found = extractDateKey(c, validWindow, allowShortDate = true, allowDashOrDotShort = true, allowBareDay = true)
                if (found != null) return found
            }
        }

        for (i in headers.indices) {
            if (i >= cells.size) break
            val h = headers[i].lowercase(viLocale)
            val c = cells[i]
            if (c.isBlank() || ignoredDateHeaders.any { h.contains(it) }) continue
            if (datetimeKeywords.any { h.contains(it) }) {
                val found = extractDateKey(c, validWindow, allowShortDate = true, allowDashOrDotShort = false, allowBareDay = false)
                if (found != null) return found
            }
        }

        for (i in cells.indices) {
            val h = if (i < headers.size) headers[i].lowercase(viLocale) else ""
            val c = cells[i]
            if (c.isBlank() || ignoredDateHeaders.any { h.contains(it) }) continue
            val found = extractDateKey(c, validWindow, allowShortDate = false)
            if (found != null) return found
        }

        val nonDateRowHeaders = listOf("tên tàu", "tàu vào", "tàu rời", "tàu dời", "cầu bến", "vị trí", "hàng hóa", "đại lý", "hô hiệu", "dài", "mớn", "dwt", "grt")
        for (i in cells.indices) {
            val h = if (i < headers.size) headers[i].lowercase(viLocale) else ""
            val c = cells[i]
            if (c.isBlank() || ignoredDateHeaders.any { h.contains(it) } || nonDateRowHeaders.any { h.contains(it) }) continue
            val trimmed = c.trim()
            val hasColonTime = timeRegex.containsMatchIn(trimmed)
            val hasFourDigitTime = fourDigitTimeRegex.containsMatchIn(trimmed)
            val hasAnyTime = hasColonTime || hasFourDigitTime
            val hasSlashDate = shortSlashDateRegex.containsMatchIn(trimmed)
            val isPureDashOrDot = pureDashDateRegex.matches(trimmed) || pureDotDateRegex.matches(trimmed)
            if (pureSlashDateRegex.matches(trimmed) || isPureDashOrDot ||
                hasSlashDate || hasAnyTime || trimmed.lowercase(viLocale).contains("ngày")
            ) {
                val found = extractDateKey(
                    trimmed,
                    validWindow,
                    allowShortDate = true,
                    allowDashOrDotShort = hasAnyTime || isPureDashOrDot
                )
                if (found != null) return found
            }
        }

        return null
    }

    private fun extractLeaveVtTime(
        headers: List<String>,
        cells: List<String>,
        moveType: String
    ): String {
        if (moveType != "in") return ""
        val leaveKeys = listOf("thời gian rời vt", "giờ rời vt", "rời vt", "rời vũng tàu", "pob")
        for (kw in leaveKeys) {
            for (i in headers.indices) {
                if (i >= cells.size) break
                val h = headers[i].lowercase(viLocale)
                if (h.contains(kw)) {
                    val parsed = parseTimeCell(cells[i].trim(), false)
                    if (parsed != null && parsed.time.isNotBlank()) return parsed.time
                }
            }
        }
        return ""
    }

    private fun extractRowTimeInfo(
        headers: List<String>,
        cells: List<String>,
        moveType: String,
        struckCols: Set<Int>
    ): TimeParseResult {
        val preferred = when (moveType) {
            "out" -> listOf("giờ rời", "thời gian rời", "dự kiến rời", "ngày rời", "giờ ra", "etd")
            "move" -> listOf("giờ dời", "thời gian di chuyển", "giờ di chuyển", "ngày dời", "giờ chuyển")
            else -> listOf("dự kiến đến vt", "dự kiến đến", "đến vt", "giờ vào", "giờ đến", "vào cầu", "cập cầu", "eta")
        }
        val excludedTimeHeaders = when (moveType) {
            "in" -> listOf(
                "rời vt", "rời vũng tàu", "thời gian rời", "giờ rời",
                "rời cảng", "ngày đi", "giờ đi", "pob", "etd"
            )
            "out" -> listOf("dự kiến đến", "đến vt", "giờ đến", "giờ vào", "vào cầu", "cập cầu", "eta")
            "move" -> listOf("đến vt", "rời vt", "rời cảng", "thời gian rời cảng", "dự kiến đến", "ngày đi", "giờ đi")
            else -> emptyList()
        }
        val timeKeywords = preferred + listOf("giờ", "gio", "t.g", "tg", "t/g", "thời gian", "lúc", "dự kiến", "khởi hành", "thực hiện")

        for (kw in timeKeywords) {
            for (i in headers.indices) {
                if (i >= cells.size) break
                val h = headers[i].lowercase(viLocale)
                if (excludedTimeHeaders.any { h.contains(it) }) continue
                val c = cells[i].trim()
                if (c.isBlank()) continue
                if (h.contains(kw)) {
                    val parsed = parseTimeCell(c, struckCols.contains(i))
                    if (parsed != null) return parsed
                }
            }
        }

        for (i in cells.indices) {
            val h = if (i < headers.size) headers[i].lowercase(viLocale) else ""
            if (excludedTimeHeaders.any { h.contains(it) }) continue
            val parsed = parseTimeCell(cells[i].trim(), struckCols.contains(i))
            if (parsed != null) return parsed
        }
        return TimeParseResult("", "", false)
    }

    private fun parseTimeCell(raw: String, cellHasStrike: Boolean): TimeParseResult? {
        val matches = timeRegex.findAll(raw).map { m ->
            "${m.groupValues[1].padStart(2, '0')}:${m.groupValues[2]}"
        }.toList()

        if (matches.size >= 2) {
            val first = matches.first()
            val last = matches.last()
            val cellDates = extractAllDistinctDates(raw, buildContextDateWindow()).toList()
            val expOldDate = if (cellDates.size >= 2) cellDates.first() else ""
            val expNewDate = if (cellDates.size >= 2) cellDates.last() else ""
            val hasChangeConnector = cellHasStrike || raw.contains("→") || raw.contains("->") ||
                raw.contains("=>") || raw.contains("/") ||
                ParserConfig.current.rescheduleKeywords.any { raw.lowercase(viLocale).contains(it) }
            val changed = hasChangeConnector && ((first != last) || (expOldDate.isNotEmpty() && expOldDate != expNewDate))
            return TimeParseResult(
                time = last,
                oldTime = if (changed) first else "",
                rescheduled = changed || cellHasStrike,
                oldDateKey = expOldDate,
                newDateKey = expNewDate
            )
        }
        if (matches.size == 1) {
            return TimeParseResult(
                time = matches[0],
                oldTime = "",
                rescheduled = cellHasStrike
            )
        }

        val m4 = fourDigitTimeRegex.find(raw)
        if (m4 != null) {
            val asInt = m4.value.toIntOrNull() ?: 0
            if (asInt !in 2020..2035) {
                return TimeParseResult(
                    time = "${m4.groupValues[1]}:${m4.groupValues[2]}",
                    oldTime = "",
                    rescheduled = cellHasStrike
                )
            }
        }
        return null
    }

    fun extractSortMinutes(timeStr: String): Int {
        val m = timeRegex.find(timeStr)
        if (m != null) {
            val h = m.groupValues[1].toIntOrNull()
            val min = m.groupValues[2].toIntOrNull()
            if (h != null && min != null) return h * 60 + min
        }
        val fourDigit = fourDigitTimeRegex.find(timeStr)
        if (fourDigit != null) {
            val h = fourDigit.groupValues[1].toIntOrNull()
            val min = fourDigit.groupValues[2].toIntOrNull()
            if (h != null && min != null) return h * 60 + min
        }
        return 9999
    }

    private fun pickPlaceField(
        headers: List<String>,
        cells: List<String>,
        keywords: List<String>,
        excludeKeywords: List<String>
    ): String? {
        for (kw in keywords) {
            for (i in headers.indices) {
                if (i >= cells.size) break
                val h = headers[i].lowercase(viLocale)
                if (excludeKeywords.any { h.contains(it) }) continue
                if (h.contains(kw) && isLikelyPlaceName(cells[i])) {
                    return cells[i]
                }
            }
        }
        return null
    }

    private fun pickField(
        headers: List<String>,
        cells: List<String>,
        keywords: List<String>,
        excludeKeywords: List<String> = emptyList()
    ): String? {
        for (kw in keywords) {
            for (i in headers.indices) {
                if (i >= cells.size) break
                val h = headers[i].lowercase(viLocale)
                if (excludeKeywords.any { h.contains(it) }) continue
                if (h.contains(kw) && cells[i].isNotBlank()) {
                    return cells[i]
                }
            }
        }
        return null
    }
}
