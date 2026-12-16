package com.thanhduy.lichtautphcm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.ConnectionPool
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
    val URL_PILOTCO: String get() = ParserConfig.current.urlPilotco

    @Volatile
    var lastCangVuActiveUrl: String = ""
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
    private val doPostBackRegex = Regex("""__doPostBack\(\s*'([^']+)'\s*,\s*'([^']*)'\s*\)""")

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
     * Single shared OkHttpClient across the entire app (saves RAM, threads, and battery).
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
            .hostnameVerifier { _, _ -> true }
            .connectionPool(ConnectionPool(4, 60, TimeUnit.SECONDS))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun getVnDateKey(offsetDays: Int = 0): String {
        val cal = Calendar.getInstance(vnTz)
        if (offsetDays != 0) cal.add(Calendar.DAY_OF_MONTH, offsetDays)
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = vnTz }
        return sdf.format(cal.time)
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
            .split(Regex("[^a-z0-9]+")).filter { it.length >= 2 && !stopWords.contains(it) }.toSet()
        val tokB = stripVietnameseDiacritics(extractRouteDestination(routeB))
            .split(Regex("[^a-z0-9]+")).filter { it.length >= 2 && !stopWords.contains(it) }.toSet()
        if (tokA.isNotEmpty() && tokB.isNotEmpty() && tokA.any { tokB.contains(it) }) return true
        return false
    }

    private fun cleanDisplayNameForMerge(cvName: String, htName: String): String {
        val cvNoCs = trailingCallsignRegex.replace(cvName, "").trim()
        val htNoCs = trailingCallsignRegex.replace(htName, "").trim()
        val a = if (cvNoCs.length >= 3) cvNoCs else cvName
        val b = if (htNoCs.length >= 3) htNoCs else htName
        // Prefer the version with Vietnamese accents if same base, else longer clean name
        val aHasDiac = vnDiacriticCharRegex.containsMatchIn(a)
        val bHasDiac = vnDiacriticCharRegex.containsMatchIn(b)
        return when {
            aHasDiac && !bHasDiac && canonicalShipKey(a) == canonicalShipKey(b) -> a
            bHasDiac && !aHasDiac && canonicalShipKey(a) == canonicalShipKey(b) -> b
            b.length >= a.length -> b
            else -> a
        }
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

    suspend fun fetchAllConcurrent(): JSONObject = coroutineScope {
        val todayKey = getVnDateKey(0)
        val tomorrowKey = getVnDateKey(1)
        val allowedDates = setOf(todayKey, tomorrowKey)
        val dualTomorrow = getVnHour() >= ParserConfig.current.dualSourceTomorrowHour

        val pilotcoDeferred = async(Dispatchers.IO) {
            runCatching { PilotcoRepository.fetchSchedules(todayKey, tomorrowKey, includeTomorrow = dualTomorrow) }
        }
        val cangvuDeferred = async(Dispatchers.IO) {
            runCatching { fetchCangVuDirect(todayKey, tomorrowKey, includeTomorrow = true) }
        }

        val pilotcoRes = pilotcoDeferred.await()
        val cangvuRes = cangvuDeferred.await()

        val errors = JSONArray()
        val pilotcoAllowed = if (dualTomorrow) allowedDates else setOf(todayKey)
        val pilotcoList = pilotcoRes.getOrElse { e ->
            errors.put("Hoa tiêu: ${e.message ?: "Lỗi kết nối"}")
            emptyList()
        }.filter { pilotcoAllowed.contains(it.optString("dateKey")) }

        val cangvuList = cangvuRes.getOrElse { e ->
            errors.put("Cảng vụ: ${e.message ?: "Lỗi kết nối"}")
            emptyList()
        }.filter { allowedDates.contains(it.optString("dateKey")) }

        val merged = mergeAndDeduplicate(cangvuList, pilotcoList)
        val ships = JSONArray()
        for (item in merged) ships.put(item)

        val cvTodayCount = cangvuList.count { it.optString("dateKey") == todayKey }
        val htTodayCount = pilotcoList.count { it.optString("dateKey") == todayKey }
        val cvTomCount = cangvuList.count { it.optString("dateKey") == tomorrowKey }
        val htTomCount = pilotcoList.count { it.optString("dateKey") == tomorrowKey }

        JSONObject().apply {
            put("updatedAt", nowVnTime())
            put("syncedDateKey", todayKey)
            put("tomorrowDualMode", dualTomorrow)
            put("rawCangVuCount", cangvuList.size)
            put("rawPilotcoCount", pilotcoList.size)
            put("rawCangVuTodayCount", cvTodayCount)
            put("rawPilotcoTodayCount", htTodayCount)
            put("rawCangVuTomorrowCount", cvTomCount)
            put("rawPilotcoTomorrowCount", htTomCount)
            put("ships", ships)
            put("errors", errors)
        }
    }

    private fun areSimilarVesselSpecs(a: JSONObject, b: JSONObject): Boolean {
        val loaA = a.optString("loa").replace(",", ".").toDoubleOrNull()
        val loaB = b.optString("loa").replace(",", ".").toDoubleOrNull()
        if (loaA != null && loaB != null && abs(loaA - loaB) <= 3.0) return true
        val minA = a.optInt("sortMinutes", 9999)
        val minB = b.optInt("sortMinutes", 9999)
        if (minA in 1..1439 && minB in 1..1439 && abs(minA - minB) <= 90) return true
        return false
    }

    private fun isFuzzySameShipName(canonA: String, canonB: String): Boolean {
        if (canonA.isEmpty() || canonB.isEmpty()) return false
        if (canonA == canonB) return true
        val shorter = if (canonA.length <= canonB.length) canonA else canonB
        val longer = if (canonA.length <= canonB.length) canonB else canonA
        if (shorter.length < 5) return false
        return longer.startsWith(shorter) || longer.endsWith(shorter)
    }

    fun mergeAndDeduplicate(cangvuRaw: List<JSONObject>, pilotcoRaw: List<JSONObject>): List<JSONObject> {
        val cvList = dedupWithinSource(cangvuRaw, isCangVu = true)
        val htList = dedupWithinSource(pilotcoRaw, isCangVu = false)

        val matchedHtIndices = HashSet<Int>()
        val result = mutableListOf<JSONObject>()

        // Pass 1: Exact match on (dateKey, type, canonKey)
        val cvPass2 = mutableListOf<JSONObject>()
        for (cv in cvList) {
            val cvDate = cv.optString("dateKey")
            val cvType = cv.optString("type")
            val cvCanon = cv.optString("canonKey")

            var matchIdx = -1
            for (i in htList.indices) {
                if (matchedHtIndices.contains(i)) continue
                val ht = htList[i]
                if (ht.optString("dateKey") == cvDate &&
                    ht.optString("type") == cvType &&
                    ht.optString("canonKey") == cvCanon
                ) {
                    matchIdx = i
                    break
                }
            }

            if (matchIdx >= 0) {
                matchedHtIndices.add(matchIdx)
                result.add(combineRecords(cv, htList[matchIdx]))
            } else {
                cvPass2.add(cv)
            }
        }

        // Pass 2: Same (dateKey, type) with fuzzy tug+barge / suffix match corroborated by LOA or time
        val cvPass3 = mutableListOf<JSONObject>()
        for (cv in cvPass2) {
            val cvDate = cv.optString("dateKey")
            val cvType = cv.optString("type")
            val cvCanon = cv.optString("canonKey")

            var matchIdx = -1
            for (i in htList.indices) {
                if (matchedHtIndices.contains(i)) continue
                val ht = htList[i]
                if (ht.optString("dateKey") == cvDate &&
                    ht.optString("type") == cvType &&
                    isFuzzySameShipName(cvCanon, ht.optString("canonKey")) &&
                    areSimilarVesselSpecs(cv, ht)
                ) {
                    matchIdx = i
                    break
                }
            }

            if (matchIdx >= 0) {
                matchedHtIndices.add(matchIdx)
                result.add(combineRecords(cv, htList[matchIdx]))
            } else {
                cvPass3.add(cv)
            }
        }

        // Pass 3: Same (dateKey, canonKey) across sources when movement type wasn't explicitly conflicting
        for (cv in cvPass3) {
            val cvDate = cv.optString("dateKey")
            val cvCanon = cv.optString("canonKey")
            val cvType = cv.optString("type")
            val cvExplicit = cv.optBoolean("typeExplicit", false)
            val cvMin = cv.optInt("sortMinutes", 9999)

            var matchIdx = -1
            for (i in htList.indices) {
                if (matchedHtIndices.contains(i)) continue
                val ht = htList[i]
                if (ht.optString("dateKey") == cvDate && ht.optString("canonKey") == cvCanon) {
                    val htType = ht.optString("type")
                    val htExplicit = ht.optBoolean("typeExplicit", false)
                    if (cvExplicit && htExplicit && cvType != htType) continue
                    val htMin = ht.optInt("sortMinutes", 9999)
                    val eitherNoRealTime = (cvMin == 9999 || cvMin == 0) || (htMin == 9999 || htMin == 0)
                    val closeTime = abs(cvMin - htMin) <= 120
                    if (eitherNoRealTime || closeTime) {
                        matchIdx = i
                        break
                    }
                }
            }

            if (matchIdx >= 0) {
                matchedHtIndices.add(matchIdx)
                result.add(combineRecords(cv, htList[matchIdx]))
            } else {
                result.add(cv)
            }
        }

        for (i in htList.indices) {
            if (!matchedHtIndices.contains(i)) {
                result.add(htList[i])
            }
        }

        // Final guarantee: NEVER allow two entries with identical (dateKey, type, canonKey) in the same tab!
        val finalMap = LinkedHashMap<String, JSONObject>()
        for (item in result) {
            val canon = item.optString("canonKey").ifBlank { canonicalShipKey(item.optString("name")) }
            val k = "${item.optString("dateKey")}|${item.optString("type")}|$canon"
            val ex = finalMap[k]
            if (ex == null) {
                finalMap[k] = item
            } else {
                val mergedItem = if (ex.optBoolean("fromCangVu", false) && item.optBoolean("fromPilotco", false)) {
                    combineRecords(ex, item)
                } else if (item.optBoolean("fromCangVu", false) && ex.optBoolean("fromPilotco", false)) {
                    combineRecords(item, ex)
                } else {
                    mergeSameSourceDuplicate(ex, item)
                }
                finalMap[k] = mergedItem
            }
        }

        return sortShipsAZ(finalMap.values.toList())
    }

    private fun dedupWithinSource(items: List<JSONObject>, isCangVu: Boolean): List<JSONObject> {
        val byKey = LinkedHashMap<String, JSONObject>()
        for (raw in items) {
            val copy = JSONObject(raw.toString())
            copy.put("fromCangVu", isCangVu)
            copy.put("fromPilotco", !isCangVu)
            val canon = canonicalShipKey(copy.optString("name"))
            if (canon.isEmpty()) continue
            copy.put("canonKey", canon)

            val dateKey = copy.optString("dateKey")
            val type = copy.optString("type")
            val key = "$dateKey|$type|$canon"

            val existing = byKey[key]
            if (existing == null) {
                byKey[key] = copy
            } else {
                byKey[key] = mergeSameSourceDuplicate(existing, copy)
            }
        }
        return byKey.values.toList()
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
        for (field in listOf("loa", "draft", "dwt", "grt")) {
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

    private fun combineRecords(cv: JSONObject, ht: JSONObject): JSONObject {
        val cvName = cv.optString("name")
        val htName = ht.optString("name")
        val bestName = cleanDisplayNameForMerge(cvName, htName)

        val cvExplicit = cv.optBoolean("typeExplicit", false)
        val htExplicit = ht.optBoolean("typeExplicit", false)
        val bestType = when {
            cv.optString("type") == ht.optString("type") -> cv.optString("type")
            htExplicit && !cvExplicit -> ht.optString("type")
            cvExplicit && !htExplicit -> cv.optString("type")
            else -> ht.optString("type")
        }

        val cvTime = cv.optString("time").trim()
        val htTime = ht.optString("time").trim()
        val cvReal = cvTime.isNotBlank() && cvTime != "00:00"
        val htReal = htTime.isNotBlank() && htTime != "00:00"
        val bestTime = when {
            htReal -> htTime
            cvReal -> cvTime
            htTime.isNotBlank() -> htTime
            else -> cvTime
        }
        val bestSortMin = extractSortMinutes(bestTime)

        val isCancelled = cv.optBoolean("isCancelled", false) || ht.optBoolean("isCancelled", false)
        var isRescheduled = !isCancelled && (cv.optBoolean("isRescheduled", false) || ht.optBoolean("isRescheduled", false))
        var oldTime = ht.optString("oldTime").ifBlank { cv.optString("oldTime") }
        var oldDateKey = ht.optString("oldDateKey").ifBlank { cv.optString("oldDateKey") }
        var newDateKey = ht.optString("newDateKey").ifBlank { cv.optString("newDateKey") }

        val cvRouteRaw = cv.optString("route").trim()
        val htRouteRaw = ht.optString("route").trim()
        // Only flag cross-source time difference as rescheduled when BOTH sources refer to the SAME berth/call
        // and differ by >= 60 min (avoids false yellow alerts from VT-vs-POB offset or different terminals!)
        if (!isCancelled && !isRescheduled && cvReal && htReal && cvTime != htTime &&
            areRoutesCompatible(cvRouteRaw, htRouteRaw)
        ) {
            val cvMin = extractSortMinutes(cvTime)
            val htMin = extractSortMinutes(htTime)
            if (cvMin in 0..1439 && htMin in 0..1439) {
                val linearDiff = abs(cvMin - htMin)
                val circularDiff = minOf(linearDiff, 1440 - linearDiff)
                if (circularDiff >= 60) {
                    isRescheduled = true
                    oldTime = cvTime
                    val span = resolveRescheduleDates(cv.optString("dateKey"), cvTime, htTime)
                    oldDateKey = span.oldDateKey
                    newDateKey = span.newDateKey
                }
            }
        }

        val cvRoute = cv.optString("route").trim()
        val htRoute = ht.optString("route").trim()
        val bestRoute = when {
            cvRoute.contains("→") && !htRoute.contains("→") -> cvRoute
            htRoute.contains("→") && !cvRoute.contains("→") -> htRoute
            cvRoute.length >= htRoute.length -> cvRoute
            else -> htRoute
        }

        val bestLoa = cv.optString("loa").ifBlank { ht.optString("loa") }
        val bestDraft = cv.optString("draft").ifBlank { ht.optString("draft") }
        val bestDwt = cv.optString("dwt").ifBlank { ht.optString("dwt") }
        val bestGrt = ht.optString("grt").ifBlank { cv.optString("grt") }

        val specParts = mutableListOf<String>()
        if (bestLoa.isNotBlank()) specParts.add("Dài: $bestLoa")
        if (bestDraft.isNotBlank()) specParts.add("Mớn: $bestDraft")
        if (bestDwt.isNotBlank()) specParts.add("DWT: $bestDwt")
        if (bestGrt.isNotBlank()) specParts.add("GRT: $bestGrt")
        val bestSpec = specParts.joinToString(" • ")

        val mergedDetails = JSONObject()
        val seenDetailVals = HashSet<String>()
        val htDetails = ht.optJSONObject("details")
        if (htDetails != null) {
            val keys = htDetails.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = htDetails.optString(k).trim()
                if (v.isNotBlank()) {
                    mergedDetails.put(k, v)
                    seenDetailVals.add("${k.lowercase(viLocale)}|$v")
                }
            }
        }
        val cvDetails = cv.optJSONObject("details")
        if (cvDetails != null) {
            val keys = cvDetails.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = cvDetails.optString(k).trim()
                if (v.isBlank()) continue
                val sig = "${k.lowercase(viLocale)}|$v"
                if (seenDetailVals.contains(sig)) continue
                val outKey = if (mergedDetails.has(k)) "$k (CV)" else k
                mergedDetails.put(outKey, v)
            }
        }

        return JSONObject().apply {
            put("source", "Cảng vụ & Hoa tiêu")
            put("fromCangVu", true)
            put("fromPilotco", true)
            put("canonKey", cv.optString("canonKey"))
            put("dateKey", cv.optString("dateKey"))
            put("dateDisplay", cv.optString("dateDisplay"))
            put("type", bestType)
            put("typeExplicit", cvExplicit || htExplicit)
            put("name", bestName)
            put("time", bestTime)
            put("oldTime", oldTime)
            put("oldDateKey", oldDateKey)
            put("newDateKey", newDateKey)
            put("isRescheduled", isRescheduled)
            put("isCancelled", isCancelled)
            put("sortMinutes", bestSortMin)
            put("route", bestRoute)
            put("loa", bestLoa)
            put("draft", bestDraft)
            put("dwt", bestDwt)
            put("grt", bestGrt)
            put("spec", bestSpec)
            put("details", mergedDetails)
        }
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
        val doc = Jsoup.parse(html)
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
        candidateHtml: String,
        candidates: List<JSONObject>,
        todaySigs: Set<String>,
        tomorrowKey: String,
        requireExplicitDateConfirm: Boolean = false
    ): Boolean {
        if (candidates.isEmpty()) return false
        val explicitTom = candidates.filter { it.optString("dateKey") == tomorrowKey }
        if (explicitTom.isEmpty()) return false

        val confirmsDate = htmlConfirmsDate(candidateHtml, tomorrowKey)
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

    internal fun submitFormCandidatesForDate(
        doc: Document,
        pageUrl: String,
        targetDateKey: String,
        todayKey: String
    ): List<String> {
        val results = mutableListOf<String>()
        val todaySlash = formatDateFull(todayKey)
        val todayDash = formatDateDash(todayKey)
        val tomSlash = formatDateFull(targetDateKey)
        val tomShort = formatDateShort(targetDateKey)
        val tomDash = formatDateDash(targetDateKey)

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

            val targetFormatted = formatDateMatchingSample(dateInputFormatSample, targetDateKey)
            val actionRaw = form.attr("action").trim()
            val actionUrl = if (actionRaw.isBlank() || actionRaw == "#") pageUrl else resolveUrl(pageUrl, actionRaw).ifBlank { pageUrl }
            val method = form.attr("method").lowercase(Locale.US).ifBlank { "get" }
            val datePrefix = aspNetContainerPrefix(dateInputName)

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
                                val isCompanion = !isAspSystem && mutateCompanionHidden && (
                                    (datePrefix.isNotEmpty() && name.startsWith(datePrefix)) ||
                                        name.lowercase(Locale.US).contains("date") ||
                                        name.lowercase(Locale.US).contains("ngay") ||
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
                                        idLow.contains("den_ngay") || idLow.contains("denngay") || idLow.contains("todate")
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

            // Rank submit buttons (strongly prefer "Tìm kiếm" next to date input; reject calendar icons)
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
                if (datePrefix.isNotEmpty() && name.startsWith(datePrefix)) score += 35
                else if (dateInputName.isNotEmpty()) score += countSharedDollarSegments(dateInputName, name) * 9

                if (bestDateInput != null) {
                    val sameParent = el.parent() != null && el.parent() === bestDateInput.parent()
                    val sameGrand = el.parent()?.parent() != null && el.parent()?.parent() === bestDateInput.parent()?.parent()
                    val sameGreat = el.parent()?.parent()?.parent() != null &&
                        el.parent()?.parent()?.parent() === bestDateInput.parent()?.parent()?.parent()
                    if (sameParent) score += 18 else if (sameGrand) score += 14 else if (sameGreat) score += 10
                    val dist = idx - bestDateInputIdx
                    if (dist in 1..8) score += (10 - dist)
                }

                if (type == "image" && !hasExplicitSearchText) score -= 50
                if (ident.contains("cal") || ident.contains("picker") || ident.contains("popup") ||
                    ident.contains("header") || ident.contains("top") || ident.contains("menu") ||
                    ident.contains("login") || ident.contains("newsletter") || ident.contains("article") ||
                    ident.contains("tintuc")
                ) {
                    score -= 25
                }

                scoredBtns.add(score to el)
            }
            scoredBtns.sortByDescending { it.first }

            fun executeRequest(reqParams: Map<String, String>, asyncAjax: Boolean = false): String? {
                return runCatching {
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
                }.getOrNull()
            }

            val topBtn = if (scoredBtns.isNotEmpty() && scoredBtns[0].first > 0) scoredBtns[0].second else null
            val scriptMgrName = detectScriptManagerName(form)

            // Candidate 1: Clean ASP.NET WebForms POST with untouched hidden fields (zero EventValidation error!)
            if (topBtn != null) {
                val p = LinkedHashMap(cleanParams)
                val bName = topBtn.attr("name").trim()
                val bType = topBtn.attr("type").lowercase(Locale.US)
                if (bType == "image") {
                    p["$bName.x"] = "12"
                    p["$bName.y"] = "12"
                } else {
                    p[bName] = topBtn.attr("value").ifBlank { topBtn.text().ifBlank { "Tìm kiếm" } }
                }
                executeRequest(p, asyncAjax = false)?.let { results.add(it) }

                // Candidate 2: ASP.NET AJAX UpdatePanel async postback if ScriptManager exists
                if (scriptMgrName.isNotEmpty() && method == "post") {
                    val ap = LinkedHashMap(p)
                    ap[scriptMgrName] = "$scriptMgrName|$bName"
                    ap["__ASYNCPOST"] = "true"
                    executeRequest(ap, asyncAjax = true)?.let { results.add(it) }
                }

                // Candidate 3: Companion hidden / ClientState date-mutated POST (Telerik/DevExpress)
                val mutatedParams = buildBaseParams(mutateCompanionHidden = true)
                if (mutatedParams != cleanParams) {
                    val mp = LinkedHashMap(mutatedParams)
                    if (bType == "image") {
                        mp["$bName.x"] = "12"
                        mp["$bName.y"] = "12"
                    } else {
                        mp[bName] = topBtn.attr("value").ifBlank { topBtn.text().ifBlank { "Tìm kiếm" } }
                    }
                    executeRequest(mp, asyncAjax = false)?.let { results.add(it) }
                }
            }

            // Candidate 4: ASP.NET __doPostBack (LinkButton "Tìm kiếm" or AutoPostBack date input)
            if (cleanParams.containsKey("__VIEWSTATE")) {
                var bestTarget = ""
                var bestArg = ""
                var bestLinkScore = 0
                for (a in form.select("a[href*='__doPostBack'], input[onclick*='__doPostBack'], input[onchange*='__doPostBack'], button[onclick*='__doPostBack']")) {
                    val txt = "${a.text()} ${a.attr("value")}".lowercase(viLocale).trim()
                    val attrStr = a.attr("href").ifBlank { a.attr("onclick") }.ifBlank { a.attr("onchange") }
                    val m = doPostBackRegex.find(attrStr) ?: continue
                    val target = m.groupValues[1]
                    var lScore = 0
                    if (txt.contains("tìm kiếm") || txt.contains("tim kiem") || txt.contains("xem") || txt.contains("lọc") || txt == "tìm") lScore += 45
                    if (datePrefix.isNotEmpty() && target.startsWith(datePrefix)) lScore += 25
                    if (a.attr("name") == dateInputName) lScore += 20
                    if (lScore > bestLinkScore) {
                        bestLinkScore = lScore
                        bestTarget = target
                        bestArg = m.groupValues[2]
                    }
                }
                if (bestTarget.isNotEmpty()) {
                    val p = LinkedHashMap(cleanParams)
                    p["__EVENTTARGET"] = bestTarget
                    p["__EVENTARGUMENT"] = bestArg
                    executeRequest(p, asyncAjax = false)?.let { results.add(it) }
                }
            }

            if (results.isEmpty()) {
                executeRequest(cleanParams, asyncAjax = false)?.let { results.add(it) }
            }
        }
        return results
    }

    private fun parseTomorrowCandidate(
        candidateHtml: String,
        baseHtml: String,
        sourceName: String,
        todaySigs: Set<String>,
        tomorrowKey: String
    ): List<JSONObject> {
        if (candidateHtml.isBlank() || isEffectivelySameHtml(baseHtml, candidateHtml)) return emptyList()
        val isPilotco = sourceName == "Hoa tiêu Miền Nam"

        // For Hoa tiêu, REQUIRE explicit 17/12 confirmation in the returned HTML so 16/12+15/12 can NEVER pose as 17/12!
        if (isPilotco && !htmlConfirmsDate(candidateHtml, tomorrowKey)) {
            return emptyList()
        }

        // Pass A: Parse with full multi-day context (preferDefaultDate = false) so any 15/12 or 16/12 tables stay excluded!
        val contextParsed = parseHtmlTables(candidateHtml, sourceName, defaultDateKey = tomorrowKey, preferDefaultDate = false)
            .filter { it.optString("dateKey") == tomorrowKey }
        if (contextParsed.isNotEmpty() && isGenuineTomorrowResult(
                candidateHtml,
                contextParsed,
                todaySigs,
                tomorrowKey,
                requireExplicitDateConfirm = isPilotco
            )
        ) {
            return contextParsed
        }

        // Pass B: For single-day pages (like Cảng vụ POST result) where rows lack explicit date column, use preferDefaultDate = true
        if (!isPilotco || htmlConfirmsDate(candidateHtml, tomorrowKey)) {
            val todayKey = getVnDateKey(0)
            val yestKey = getVnDateKey(-1)
            val hasOldDateSections = isPilotco && (
                candidateHtml.contains(formatDateFull(yestKey)) || candidateHtml.contains(formatDateFull(todayKey))
                )
            // If a Pilotco response STILL contains both yesterday & today sections, do NOT force-tag everything as tomorrow!
            if (!hasOldDateSections) {
                val forcedParsed = parseHtmlTables(candidateHtml, sourceName, defaultDateKey = tomorrowKey, preferDefaultDate = true)
                    .filter { it.optString("dateKey") == tomorrowKey }
                if (isGenuineTomorrowResult(
                        candidateHtml,
                        forcedParsed,
                        todaySigs,
                        tomorrowKey,
                        requireExplicitDateConfirm = isPilotco
                    )
                ) {
                    return forcedParsed
                }
            }
        }
        return emptyList()
    }

    private fun tryFetchTomorrowFromPage(
        baseHtml: String,
        baseUrl: String,
        sourceName: String,
        todayItems: List<JSONObject>,
        todayKey: String,
        tomorrowKey: String
    ): List<JSONObject> {
        val doc = Jsoup.parse(baseHtml, baseUrl)
        val todaySigs = buildShipSignatures(todayItems.filter { it.optString("dateKey") == todayKey })
        val tomShort = formatDateShort(tomorrowKey)
        val tomFull = formatDateFull(tomorrowKey)
        val tomDash = formatDateDash(tomorrowKey)

        // Strategy 1: HTML <form> candidates
        for (formHtml in submitFormCandidatesForDate(doc, baseUrl, tomorrowKey, todayKey)) {
            val valid = parseTomorrowCandidate(formHtml, baseHtml, sourceName, todaySigs, tomorrowKey)
            if (valid.isNotEmpty()) return valid
        }

        // Strategy 2: Check iframes inside page
        for (iframe in doc.select("iframe[src]").take(2)) {
            val src = iframe.absUrl("src").ifBlank { resolveUrl(baseUrl, iframe.attr("src")) }
            if (src.startsWith("http") && src != baseUrl) {
                val ifHtml = runCatching { downloadHtml(src) }.getOrNull() ?: continue
                if (sourceName == "Cảng vụ TP.HCM") lastCangVuActiveUrl = src
                val ifDoc = Jsoup.parse(ifHtml, src)
                for (formHtml in submitFormCandidatesForDate(ifDoc, src, tomorrowKey, todayKey)) {
                    val valid = parseTomorrowCandidate(formHtml, ifHtml, sourceName, todaySigs, tomorrowKey)
                    if (valid.isNotEmpty()) return valid
                }
            }
        }

        // Strategy 3: Explicit <a href> link for Tomorrow
        val candidateLinks = doc.select("a[href]").filter { a ->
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
                val valid = parseTomorrowCandidate(subHtml, baseHtml, sourceName, todaySigs, tomorrowKey)
                if (valid.isNotEmpty()) return valid
            }
        }

        // Strategy 4: Query parameter probes (?date= / ?ngay=)
        val baseHttp = baseUrl.toHttpUrlOrNull()
        if (baseHttp != null) {
            val probes = listOf(
                "date" to tomFull,
                "ngay" to tomFull,
                "date" to tomorrowKey,
                "ngay" to tomorrowKey
            )
            for ((paramKey, paramVal) in probes) {
                val probeUrl = baseHttp.newBuilder().setQueryParameter(paramKey, paramVal).build().toString()
                if (probeUrl == baseUrl) continue
                val subHtml = runCatching { downloadHtml(probeUrl) }.getOrNull() ?: continue
                val valid = parseTomorrowCandidate(subHtml, baseHtml, sourceName, todaySigs, tomorrowKey)
                if (valid.isNotEmpty()) return valid
            }
        }

        return emptyList()
    }

    private fun fetchCangVuDirect(
        todayKey: String,
        tomorrowKey: String,
        includeTomorrow: Boolean
    ): List<JSONObject> {
        val combined = mutableListOf<JSONObject>()
        val seen = HashSet<String>()

        var activeUrl = URL_CANGVU
        var activeHtml = downloadHtml(URL_CANGVU)
        appendUnique(combined, seen, parseHtmlTables(activeHtml, "Cảng vụ TP.HCM", defaultDateKey = todayKey))

        val doc = Jsoup.parse(activeHtml, URL_CANGVU)
        if (combined.isEmpty()) {
            for (iframe in doc.select("iframe[src]")) {
                val src = iframe.absUrl("src").ifBlank { resolveUrl(URL_CANGVU, iframe.attr("src")) }
                if (src.startsWith("http")) {
                    runCatching {
                        val subHtml = downloadHtml(src)
                        val subParsed = parseHtmlTables(subHtml, "Cảng vụ TP.HCM", defaultDateKey = todayKey)
                        if (subParsed.isNotEmpty()) {
                            activeUrl = src
                            activeHtml = subHtml
                            appendUnique(combined, seen, subParsed)
                        }
                    }
                    if (combined.isNotEmpty()) break
                }
            }
        }

        if (combined.isEmpty()) {
            runCatching {
                val planHtml = downloadHtml(URL_CANGVU_PLAN)
                val planParsed = parseHtmlTables(planHtml, "Cảng vụ TP.HCM", defaultDateKey = todayKey)
                if (planParsed.isNotEmpty()) {
                    activeUrl = URL_CANGVU_PLAN
                    activeHtml = planHtml
                    appendUnique(combined, seen, planParsed)
                }
            }
        }

        lastCangVuActiveUrl = activeUrl

        // If default page was still displaying yesterday's date (0 Today ships), actively query Today via form!
        if (combined.none { it.optString("dateKey") == todayKey }) {
            val activeDoc = Jsoup.parse(activeHtml, activeUrl)
            val yesterdayKey = getVnDateKey(-1)
            for (formHtml in submitFormCandidatesForDate(activeDoc, activeUrl, todayKey, yesterdayKey)) {
                if (htmlConfirmsDate(formHtml, todayKey)) {
                    val parsedToday = parseHtmlTables(formHtml, "Cảng vụ TP.HCM", defaultDateKey = todayKey, preferDefaultDate = true)
                        .filter { it.optString("dateKey") == todayKey }
                    if (parsedToday.isNotEmpty()) {
                        activeHtml = formHtml
                        appendUnique(combined, seen, parsedToday)
                        break
                    }
                }
            }
        }

        if (includeTomorrow && combined.none { it.optString("dateKey") == tomorrowKey }) {
            val tomList = tryFetchTomorrowFromPage(activeHtml, activeUrl, "Cảng vụ TP.HCM", combined, todayKey, tomorrowKey)
            appendUnique(combined, seen, tomList)
        }

        // If primary URL still had no tomorrow ships, also try URL_CANGVU_PLAN for tomorrow!
        if (includeTomorrow && combined.none { it.optString("dateKey") == tomorrowKey } && activeUrl != URL_CANGVU_PLAN) {
            runCatching {
                val planHtml = downloadHtml(URL_CANGVU_PLAN)
                val planTom = tryFetchTomorrowFromPage(planHtml, URL_CANGVU_PLAN, "Cảng vụ TP.HCM", combined, todayKey, tomorrowKey)
                if (planTom.isNotEmpty()) {
                    lastCangVuActiveUrl = URL_CANGVU_PLAN
                    appendUnique(combined, seen, planTom)
                }
            }
        }

        return combined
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
        val joined = headers.joinToString(" ").lowercase(viLocale)
        detectSectionType(joined)?.let { return it }
        val hasFromAndToBerth = headers.any { h ->
            val l = h.lowercase(viLocale)
            l.contains("neo đậu từ") || l.contains("vị trí từ") || l.contains("từ cầu") || l.contains("từ bến")
        } && headers.any { h ->
            val l = h.lowercase(viLocale)
            l.contains("neo đậu đến") || l.contains("vị trí đến") || l.contains("đến cầu") || l.contains("đến bến")
        }
        val hasOut = joined.contains("giờ rời") || joined.contains("ngày rời") || joined.contains("etd")
        val hasMove = hasFromAndToBerth || joined.contains("giờ dời") || joined.contains("ngày dời") ||
            joined.contains("di chuyển") || joined.contains("chuyển cầu")
        val hasIn = joined.contains("giờ vào") || joined.contains("ngày vào") || joined.contains("ngày đến") || joined.contains("eta")
        val matchedCount = (if (hasIn) 1 else 0) + (if (hasOut) 1 else 0) + (if (hasMove) 1 else 0)
        if (matchedCount != 1) return null
        return when {
            hasOut -> "out"
            hasMove -> "move"
            hasIn -> "in"
            else -> null
        }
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
        } else if (ParserConfig.current.rescheduleKeywords.any { joinedSub.contains(it) }) {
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
                    (lastWasHeader && (rowJoined.contains("ngày") || rowJoined.contains("giờ") || rowJoined.contains("từ") || rowJoined.contains("đến") || rowJoined.contains("dài")))
                )
            if (isHeader) {
                headers = if (lastWasHeader && rawCells.size < headers.size) mergeSubHeaders(headers, rawCells) else rawCells
                lastWasHeader = true
                continue
            }
            lastWasHeader = false
            if (rawCells.size < 3) continue

            val hasSttFirst = rawCells[0].matches(Regex("^\\d+\\.?$"))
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
     * (critical for Pilotco South where "Tàu vào cảng" / "Tàu rời cảng" / "Tàu dời tại cảng" is inside `<th>`, not above `<table>`).
     */
    private fun detectTypeFromTableHeaderRows(gridRows: List<GridRow>): String? {
        val lim = minOf(3, gridRows.size)
        for (i in 0 until lim) {
            val row = gridRows[i]
            val nonEmpty = row.cells.filter { it.isNotBlank() }
            if (nonEmpty.isEmpty()) continue
            val joined = nonEmpty.joinToString(" ")
            detectSectionType(joined)?.let { return it }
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
        val doc = Jsoup.parse(html)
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
            var lastSttNumInSection = 0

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
                        lastSttNumInSection = 0
                    }
                    val divDates = extractAllDistinctDates(rowJoined, contextWindow)
                    if (divDates.size == 1) {
                        val dk = divDates.first()
                        currentDate = dk
                        lastSttNumInSection = 0
                        if (!preferDefaultDate) {
                            lastTableEffectiveDate = dk
                        }
                    }
                    lastRowWasHeader = false
                    continue
                }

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
                        (lastRowWasHeader && (rowJoined.contains("ngày") || rowJoined.contains("giờ") || rowJoined.contains("từ") || rowJoined.contains("đến") || rowJoined.contains("dài")))
                    )

                if (isHeader) {
                    detectSectionType(rowJoined)?.let { newSecType ->
                        if (newSecType != currentType) lastSttNumInSection = 0
                        currentType = newSecType
                        lastShipInTable = null
                    }
                    val hdrDates = extractAllDistinctDates(rowJoined, contextWindow)
                    if (hdrDates.size == 1) {
                        val dk = hdrDates.first()
                        currentDate = dk
                        lastSttNumInSection = 0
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

                val hasSttFirst = rawCells[0].matches(Regex("^\\d+\\.?$"))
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
                if (name.length < 2 || ParserConfig.current.skipShipNames.any { nameLow == it } || name.matches(Regex("^\\d+$"))) continue

                // STRICT VESSEL DIMENSION CHECK (LOA / Mớn / DWT / GRT):
                // Real ships ALWAYS carry technical vessel dimensions; pilot rows NEVER do!
                val dims = extractVesselDimensions(alignedHeaders, rawCells)
                if (!dims.hasAny) {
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
                    "cập nhật", "tên tàu", "tàu đến", "tàu vào", "tàu rời", "hoa tiêu"
                )
                val strictFrom = pickPlaceField(alignedHeaders, rawCells, listOf("từ cầu", "từ bến", "từ vị trí", "từ", "from"), routeExcludes)
                val genericBerth = pickPlaceField(alignedHeaders, rawCells, listOf("cầu bến", "vị trí", "cầu", "bến"), routeExcludes)
                val toPlace = pickPlaceField(alignedHeaders, rawCells, listOf("đến cầu", "đến bến", "đến vị trí", "vào cầu", "đến", "tới", "to"), routeExcludes)

                val fromPlace = strictFrom ?: genericBerth
                val route = listOfNotNull(fromPlace, toPlace).distinct().joinToString(" → ")

                if (route.isBlank() && looksLikePilotName(name)) {
                    continue
                }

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

                val extractedRowDate = extractRowDateKey(alignedHeaders, rawCells, finalType, validWindow)
                // Strictly prevent yesterday / recent past rows from leaking into Today or Tomorrow!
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
                val sortMinutes = extractSortMinutes(time)

                val notesText = listOfNotNull(
                    pickField(alignedHeaders, rawCells, listOf("ghi chú", "trạng thái", "tình trạng", "diễn giải", "note", "remark", "status")),
                    rowJoined
                ).joinToString(" ").lowercase(viLocale)

                val rules = ParserConfig.current
                val isCancelled = gridRow.rowStruck ||
                    gridRow.struckCols.contains(effectiveNameIdx) ||
                    rules.cancelKeywords.any { notesText.contains(it) }
                val rawNoteCell = pickField(alignedHeaders, rawCells, listOf("ghi chú", "trạng thái", "tình trạng", "diễn giải", "note", "remark", "status")) ?: ""
                val noteHasReschedKw = rules.rescheduleKeywords.any { notesText.contains(it) }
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
                    put("fromPilotco", sourceName == "Hoa tiêu Miền Nam")
                    put("canonKey", canonicalShipKey(name))
                    put("dateKey", finalDateKey)
                    put("dateDisplay", formatDateFull(finalDateKey))
                    put("hasExplicitRowDate", extractedRowDate != null)
                    put("type", finalType)
                    put("typeExplicit", explicitType != null)
                    put("name", name)
                    put("time", finalTimeStr)
                    put("oldTime", finalOldTimeStr)
                    put("oldDateKey", finalOldDateStr)
                    put("newDateKey", finalNewDateStr)
                    put("isRescheduled", isRescheduled)
                    put("isCancelled", isCancelled)
                    put("sortMinutes", finalSortMin)
                    put("route", route)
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
        val ignoredDateHeaders = listOf("cập nhật", "ngày lập", "ngày đăng", "ngày tạo")

        val preferredKeywords = when (moveType) {
            "out" -> listOf("ngày rời", "ngày ra", "ngày đi", "etd", "rời")
            "move" -> listOf("ngày dời", "ngày chuyển", "ngày di chuyển")
            else -> listOf("ngày vào", "ngày đến", "ngày cập", "eta")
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
                val found = extractDateKey(c, validWindow, allowShortDate = true, allowDashOrDotShort = true, allowBareDay = isStrict)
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
                val found = extractDateKey(c, validWindow, allowShortDate = true, allowDashOrDotShort = true, allowBareDay = false)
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

    private fun extractRowTimeInfo(
        headers: List<String>,
        cells: List<String>,
        moveType: String,
        struckCols: Set<Int>
    ): TimeParseResult {
        val preferred = when (moveType) {
            "out" -> listOf("giờ rời", "giờ ra", "etd")
            "move" -> listOf("giờ dời", "giờ chuyển")
            else -> listOf("giờ vào", "giờ đến", "eta")
        }
        val timeKeywords = preferred + listOf("giờ", "gio", "t.g", "tg", "t/g", "thời gian", "pob", "eta", "etd", "lúc", "dự kiến", "khởi hành", "thực hiện")

        for (kw in timeKeywords) {
            for (i in headers.indices) {
                if (i >= cells.size) break
                val h = headers[i].lowercase(viLocale)
                val c = cells[i].trim()
                if (c.isBlank()) continue
                if (h.contains(kw)) {
                    val parsed = parseTimeCell(c, struckCols.contains(i))
                    if (parsed != null) return parsed
                }
            }
        }

        for (i in cells.indices) {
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
            val changed = (first != last) || (expOldDate.isNotEmpty() && expOldDate != expNewDate)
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
