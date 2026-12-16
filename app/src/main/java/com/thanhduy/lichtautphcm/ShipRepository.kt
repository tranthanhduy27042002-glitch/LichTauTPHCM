package com.thanhduy.lichtautphcm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.ConnectionPool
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
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.math.abs

object ShipRepository {

    val URL_CANGVU: String get() = ParserConfig.current.urlCangVu
    val URL_CANGVU_PLAN: String get() = ParserConfig.current.urlCangVuPlan
    val URL_PILOTCO: String get() = ParserConfig.current.urlPilotco

    private val vnTz: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
    private val viLocale = Locale("vi", "VN")

    private val fullDateRegex = Regex("""(?<!\d)(\d{1,2})[/\-.](\d{1,2})[/\-.](20\d{2}|\d{2})(?!\d)""")
    private val isoDateRegex = Regex("""(?<!\d)(20\d{2})[/\-.](\d{1,2})[/\-.](\d{1,2})(?!\d)""")
    private val shortSlashDateRegex = Regex("""(?<!\d)(\d{1,2})/(\d{1,2})(?!\d)""")
    private val shortDashDateRegex = Regex("""(?<!\d)(\d{1,2})-(\d{1,2})(?!\d)""")
    private val shortDotDateRegex = Regex("""(?<!\d)(\d{1,2})\.(\d{1,2})(?!\d)""")
    private val bareDayRegex = Regex("""^(\d{1,2})$""")
    private val pureSlashDateRegex = Regex("""^\d{1,2}/\d{1,2}$""")
    private val timeRegex = Regex("""(?<!\d)([01]?\d|2[0-3])[:hH]([0-5]\d)(?!\d)""")
    private val fourDigitTimeRegex = Regex("""(?<!\d)([01]\d|2[0-3])([0-5]\d)(?!\d)""")
    private val safeIdRegex = Regex("""^[A-Za-z0-9_-]+$""")
    private val diacriticsRegex = Regex("""\p{InCombiningDiacriticalMarks}+""")
    private val leadingSymbolsRegex = Regex("""^[\s*•\-+#.,;:()\[\]]+""")
    private val trailingSymbolsRegex = Regex("""[\s*•]+$""")
    private val vesselPrefixRegex = Regex("""^(?:M/V|MV|M\.V\.?|S/V|SV|TÀU|TAU)\s+""", RegexOption.IGNORE_CASE)
    private val nonAlnumRegex = Regex("""[^a-z0-9]""")
    private val multiSpaceRegex = Regex("""\s+""")
    private val vtWordRegex = Regex("""(^|[\s(\-])vt($|[\s)\-])""")

    private val client: OkHttpClient by lazy {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        }
        OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .connectionPool(ConnectionPool(6, 3, TimeUnit.MINUTES))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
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

    fun formatDateShort(dateKey: String): String {
        val parts = dateKey.split("-")
        return if (parts.size == 3) "${parts[2]}/${parts[1]}" else dateKey
    }

    fun formatDateFull(dateKey: String): String {
        val parts = dateKey.split("-")
        return if (parts.size == 3) "${parts[2]}/${parts[1]}/${parts[0]}" else dateKey
    }

    fun nowVnTime(): String {
        val sdf = SimpleDateFormat("HH:mm (dd/MM)", viLocale).apply { timeZone = vnTz }
        return sdf.format(Date())
    }

    /**
     * Clean vessel display name: strips leading `* `, `M/V `, stray punctuation, collapses spaces.
     */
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

    /**
     * Canonical key for cross-source deduplication (ignores spaces, hyphens, dots, diacritics, `*`, `MV`).
     */
    fun canonicalShipKey(rawName: String): String {
        val cleaned = cleanShipName(rawName)
        val replacedD = cleaned.replace('Đ', 'D').replace('đ', 'd')
        val decomposed = Normalizer.normalize(replacedD, Normalizer.Form.NFD)
        val ascii = diacriticsRegex.replace(decomposed, "").lowercase(Locale.US)
        return nonAlnumRegex.replace(ascii, "")
    }

    fun normalizeNameForSort(rawName: String): String {
        val cleaned = cleanShipName(rawName)
        val replacedD = cleaned.replace('Đ', 'D').replace('đ', 'd')
        val decomposed = Normalizer.normalize(replacedD, Normalizer.Form.NFD)
        return diacriticsRegex.replace(decomposed, "").lowercase(Locale.US).trim()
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

    /**
     * Only accept dates within [today - 1 day .. today + 2 days] as valid schedule dates.
     * Prevents stale page notices / un-updated captions (e.g. 24/11/2026) from hijacking live schedules!
     */
    private fun isValidScheduleDate(dateKey: String, validWindow: Set<String>): Boolean {
        return validWindow.contains(dateKey)
    }

    private fun buildValidDateWindow(): Set<String> {
        return setOf(
            getVnDateKey(-1),
            getVnDateKey(0),
            getVnDateKey(1),
            getVnDateKey(2)
        )
    }

    /**
     * Parallel concurrent sync of both Pilotco & CangVu, keeping strictly Today & Tomorrow,
     * and merging duplicate vessels across sources so counts never double-count.
     */
    suspend fun fetchAllConcurrent(): JSONObject = coroutineScope {
        val startMs = System.currentTimeMillis()
        val todayKey = getVnDateKey(0)
        val tomorrowKey = getVnDateKey(1)
        val allowedDates = setOf(todayKey, tomorrowKey)

        val pilotcoDeferred = async(Dispatchers.IO) {
            runCatching { fetchPilotcoMultiDay(todayKey, tomorrowKey) }
        }
        val cangvuDeferred = async(Dispatchers.IO) {
            runCatching { fetchCangVuDirect(todayKey, tomorrowKey) }
        }

        val pilotcoRes = pilotcoDeferred.await()
        val cangvuRes = cangvuDeferred.await()

        val errors = JSONArray()
        val pilotcoList = pilotcoRes.getOrElse { e ->
            errors.put("Hoa tiêu Miền Nam: ${e.message ?: "Lỗi kết nối"}")
            emptyList()
        }.filter { allowedDates.contains(it.optString("dateKey")) }

        val cangvuList = cangvuRes.getOrElse { e ->
            errors.put("Cảng vụ TP.HCM: ${e.message ?: "Lỗi kết nối"}")
            emptyList()
        }.filter { allowedDates.contains(it.optString("dateKey")) }

        val merged = mergeAndDeduplicate(cangvuList, pilotcoList)
        val ships = JSONArray()
        for (item in merged) ships.put(item)

        val elapsedMs = System.currentTimeMillis() - startMs

        JSONObject().apply {
            put("updatedAt", nowVnTime())
            put("syncedDateKey", todayKey)
            put("elapsedMs", elapsedMs)
            put("rawCangVuCount", cangvuList.size)
            put("rawPilotcoCount", pilotcoList.size)
            put("ships", ships)
            put("errors", errors)
        }
    }

    /**
     * Merges ships from Cảng vụ and Hoa tiêu into a single deduplicated list:
     * - Same (dateKey, type, canonicalName) across sources -> merged into 1 record with both flags true.
     * - Same (dateKey, canonicalName) across sources with matching/missing time -> merged into 1 record
     *   (prefers explicit movement type, real HH:mm over 00:00, full origin->dest route, combined specs & details).
     * - Guarantees NO duplicate ship names and NO double-counting when viewing all sources!
     */
    fun mergeAndDeduplicate(cangvuRaw: List<JSONObject>, pilotcoRaw: List<JSONObject>): List<JSONObject> {
        val cvList = dedupWithinSource(cangvuRaw, isCangVu = true)
        val htList = dedupWithinSource(pilotcoRaw, isCangVu = false)

        val matchedHtIndices = HashSet<Int>()
        val result = mutableListOf<JSONObject>()

        // Pass 1: Exact match on (dateKey, type, canonicalName)
        val cvUnmatched = mutableListOf<JSONObject>()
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
                cvUnmatched.add(cv)
            }
        }

        // Pass 2: Same (dateKey, canonicalName) across sources where time matches (<= 90m) or one lacks real time
        for (cv in cvUnmatched) {
            val cvDate = cv.optString("dateKey")
            val cvCanon = cv.optString("canonKey")
            val cvMin = cv.optInt("sortMinutes", 9999)

            var matchIdx = -1
            for (i in htList.indices) {
                if (matchedHtIndices.contains(i)) continue
                val ht = htList[i]
                if (ht.optString("dateKey") == cvDate && ht.optString("canonKey") == cvCanon) {
                    val htMin = ht.optInt("sortMinutes", 9999)
                    val eitherNoRealTime = (cvMin == 9999 || cvMin == 0) || (htMin == 9999 || htMin == 0)
                    val closeTime = abs(cvMin - htMin) <= 90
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

        // Add remaining unmatched Hoa tiêu records
        for (i in htList.indices) {
            if (!matchedHtIndices.contains(i)) {
                result.add(htList[i])
            }
        }

        return sortShipsAZ(result)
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
            val min = copy.optInt("sortMinutes", 9999)
            val timeBucket = if (min in 1..1439) (min / 60).toString() else "any"
            val key = "$dateKey|$type|$canon|$timeBucket"

            val existing = byKey[key]
            if (existing == null) {
                byKey[key] = copy
            } else {
                byKey[key] = pickRicherSameSource(existing, copy)
            }
        }
        return byKey.values.toList()
    }

    private fun pickRicherSameSource(a: JSONObject, b: JSONObject): JSONObject {
        val scoreA = recordRichness(a)
        val scoreB = recordRichness(b)
        return if (scoreB > scoreA) b else a
    }

    private fun recordRichness(obj: JSONObject): Int {
        var score = 0
        val t = obj.optString("time")
        if (t.isNotBlank() && t != "00:00") score += 4
        if (obj.optString("route").contains("→")) score += 3 else if (obj.optString("route").isNotBlank()) score += 1
        if (obj.optString("spec").isNotBlank()) score += 2
        score += (obj.optJSONObject("details")?.length() ?: 0)
        return score
    }

    private fun combineRecords(cv: JSONObject, ht: JSONObject): JSONObject {
        val cvName = cv.optString("name")
        val htName = ht.optString("name")
        val bestName = if (htName.length >= cvName.length) htName else cvName

        // Prefer Hoa tiêu's explicit type when types differ (Pilotco tables are strictly separated by movement)
        val cvExplicit = cv.optBoolean("typeExplicit", false)
        val htExplicit = ht.optBoolean("typeExplicit", false)
        val bestType = when {
            cv.optString("type") == ht.optString("type") -> cv.optString("type")
            htExplicit && !cvExplicit -> ht.optString("type")
            cvExplicit && !htExplicit -> cv.optString("type")
            else -> ht.optString("type")
        }

        // Prefer real HH:mm over empty or "00:00"
        val cvTime = cv.optString("time").trim()
        val htTime = ht.optString("time").trim()
        val bestTime = when {
            htTime.isNotBlank() && htTime != "00:00" -> htTime
            cvTime.isNotBlank() && cvTime != "00:00" -> cvTime
            htTime.isNotBlank() -> htTime
            else -> cvTime
        }
        val bestSortMin = extractSortMinutes(bestTime)

        // Prefer route with origin -> destination arrow, otherwise longer route
        val cvRoute = cv.optString("route").trim()
        val htRoute = ht.optString("route").trim()
        val bestRoute = when {
            cvRoute.contains("→") && !htRoute.contains("→") -> cvRoute
            htRoute.contains("→") && !cvRoute.contains("→") -> htRoute
            cvRoute.length >= htRoute.length -> cvRoute
            else -> htRoute
        }

        // Merge spec tokens cleanly without duplicate labels (e.g. Dài, Mớn, GRT, Cano)
        val specMap = LinkedHashMap<String, String>()
        for (rawSpec in listOf(ht.optString("spec"), cv.optString("spec"))) {
            for (part in rawSpec.split("•")) {
                val p = part.trim()
                if (p.isEmpty()) continue
                val label = p.substringBefore(":").trim().lowercase(viLocale)
                if (!specMap.containsKey(label)) {
                    specMap[label] = p
                }
            }
        }
        val bestSpec = specMap.values.joinToString(" • ")

        // Merge details cleanly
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
            put("sortMinutes", bestSortMin)
            put("route", bestRoute)
            put("spec", bestSpec)
            put("details", mergedDetails)
        }
    }

    private fun fetchPilotcoMultiDay(todayKey: String, tomorrowKey: String): List<JSONObject> {
        val html = downloadHtml(URL_PILOTCO)
        val combined = mutableListOf<JSONObject>()
        val seen = HashSet<String>()

        appendUnique(combined, seen, parseHtmlTables(html, "Hoa tiêu Miền Nam", defaultDateKey = todayKey))

        val hasTomorrow = combined.any { it.optString("dateKey") == tomorrowKey }
        if (!hasTomorrow) {
            val doc = Jsoup.parse(html, URL_PILOTCO)
            val tomShort = formatDateShort(tomorrowKey)
            val tomFull = formatDateFull(tomorrowKey)
            val candidateLinks = doc.select("a[href]").filter { a ->
                val t = a.text().lowercase(viLocale)
                val href = a.attr("href")
                href.isNotBlank() && !href.startsWith("#") && !href.startsWith("javascript") &&
                    (t.contains(tomShort) || t.contains(tomFull) || t.contains("ngày mai") ||
                        href.contains(tomorrowKey) || href.contains(tomFull))
            }
            for (a in candidateLinks.take(2)) {
                val url = a.absUrl("href").ifBlank { resolveUrl(URL_PILOTCO, a.attr("href")) }
                if (url.startsWith("http") && url != URL_PILOTCO) {
                    runCatching {
                        val subHtml = downloadHtml(url)
                        appendUnique(combined, seen, parseHtmlTables(subHtml, "Hoa tiêu Miền Nam", defaultDateKey = tomorrowKey))
                    }
                }
            }
        }
        return combined
    }

    private fun fetchCangVuDirect(todayKey: String, tomorrowKey: String): List<JSONObject> {
        val combined = mutableListOf<JSONObject>()
        val seen = HashSet<String>()

        val html = downloadHtml(URL_CANGVU)
        appendUnique(combined, seen, parseHtmlTables(html, "Cảng vụ TP.HCM", defaultDateKey = todayKey))

        val doc = Jsoup.parse(html, URL_CANGVU)
        if (combined.isEmpty()) {
            for (iframe in doc.select("iframe[src]")) {
                val src = iframe.absUrl("src").ifBlank { resolveUrl(URL_CANGVU, iframe.attr("src")) }
                if (src.startsWith("http")) {
                    runCatching {
                        val subHtml = downloadHtml(src)
                        appendUnique(combined, seen, parseHtmlTables(subHtml, "Cảng vụ TP.HCM", defaultDateKey = todayKey))
                    }
                }
            }
        }

        if (combined.isEmpty()) {
            runCatching {
                val planHtml = downloadHtml(URL_CANGVU_PLAN)
                appendUnique(combined, seen, parseHtmlTables(planHtml, "Cảng vụ TP.HCM", defaultDateKey = todayKey))
            }
        }

        if (combined.none { it.optString("dateKey") == tomorrowKey }) {
            val tomShort = formatDateShort(tomorrowKey)
            val tomFull = formatDateFull(tomorrowKey)
            val links = doc.select("a[href]").filter { a ->
                val t = a.text().lowercase(viLocale)
                val href = a.attr("href")
                href.isNotBlank() && !href.startsWith("#") && !href.startsWith("javascript") &&
                    (t.contains(tomShort) || t.contains(tomFull) || t.contains("ngày mai") ||
                        href.contains(tomorrowKey) || href.contains(tomFull))
            }
            for (a in links.take(2)) {
                val url = a.absUrl("href").ifBlank { resolveUrl(URL_CANGVU, a.attr("href")) }
                if (url.startsWith("http") && url != URL_CANGVU) {
                    runCatching {
                        val subHtml = downloadHtml(url)
                        appendUnique(combined, seen, parseHtmlTables(subHtml, "Cảng vụ TP.HCM", defaultDateKey = tomorrowKey))
                    }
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

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            return resp.body?.string() ?: ""
        }
    }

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
        val hasOut = joined.contains("giờ rời") || joined.contains("ngày rời") || joined.contains("etd")
        val hasMove = joined.contains("giờ dời") || joined.contains("ngày dời") || joined.contains("di chuyển") || joined.contains("chuyển cầu")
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
            doc.select("a[href=\"#$id\"], [data-target=\"#$id\"], [data-bs-target=\"#$id\"], [aria-controls=\"$id\"]")
        }.getOrNull() ?: return null
        val texts = tabLinks.map { it.text().trim() }.filter { it.isNotEmpty() }
        return if (texts.isEmpty()) null else texts.joinToString(" ")
    }

    private fun extractNearestTypeInElement(el: Element): String? {
        val idClass = "${el.id()} ${el.className()}"
        detectTypeFromIdentifier(idClass)?.let { return it }

        val candidates = el.select("h1, h2, h3, h4, h5, h6, .panel-heading, .card-header, .title, .header, caption, legend, strong, b, span, p, a, div")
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
                if (containsDataTable(curSib)) break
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
        for (inp in doc.select("input[type=date][value], input[type=text][value]")) {
            val ident = "${inp.id()} ${inp.attr("name")} ${inp.className()}".lowercase(Locale.US)
            if (inp.attr("type").equals("date", ignoreCase = true) ||
                ident.contains("ngay") || ident.contains("date") || ident.contains("day") || ident.contains("lich")
            ) {
                extractDateKey(inp.attr("value"), validWindow, allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
            }
        }
        for (opt in doc.select("select option[selected]")) {
            val parentSel = opt.parent()
            val ident = "${parentSel?.id().orEmpty()} ${parentSel?.attr("name").orEmpty()}".lowercase(Locale.US)
            if (ident.contains("ngay") || ident.contains("date") || ident.contains("day")) {
                extractDateKey(opt.text().ifBlank { opt.attr("value") }, validWindow, allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
            }
        }

        val activeTab = doc.selectFirst(".nav-tabs .active, .tab.active, .active[data-date], [aria-selected=true]")?.text()
        if (activeTab != null) {
            extractDateKey(activeTab, validWindow, allowShortDate = true)?.let { return it }
        }

        for (el in doc.select("h1, h2, h3, h4, .page-title, .title, .schedule-title, strong, b, span")) {
            val txt = el.text().trim()
            if (txt.length in 6..220) {
                val low = txt.lowercase(viLocale)
                if (low.contains("kế hoạch") || low.contains("lịch tàu") || low.contains("điều động") ||
                    low.contains("tàu vào") || low.contains("tàu rời") || low.contains("tàu đến")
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

    private fun extractExpandedHeaders(cellEls: List<Element>): List<String> {
        val out = mutableListOf<String>()
        for ((index, el) in cellEls.withIndex()) {
            val txt = multiSpaceRegex.replace(el.text(), " ").trim()
            val span = el.attr("colspan").toIntOrNull()?.coerceIn(1, 6) ?: 1
            if (span == 2 && index == 0 && txt.lowercase(viLocale).contains("tàu")) {
                out.add("STT")
                out.add(txt)
            } else {
                repeat(span) { out.add(txt) }
            }
        }
        return out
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

    fun parseHtmlTables(html: String, sourceName: String, defaultDateKey: String = getVnDateKey(0)): List<JSONObject> {
        val doc = Jsoup.parse(html)
        val result = mutableListOf<JSONObject>()
        val seen = HashSet<String>()
        val validWindow = buildValidDateWindow()
        val pageDate = findPageDefaultDate(doc, validWindow) ?: defaultDateKey

        for (table in doc.select("table")) {
            val rows = getDirectTableRows(table)
            if (rows.size < 2) continue

            val tableContextType = findContextTypeForTable(doc, table)
            var currentType: String? = tableContextType
            var currentDate = findContextDateForTable(doc, table, validWindow) ?: pageDate
            var headers = listOf<String>()
            var lastRowWasHeader = false

            for ((idx, tr) in rows.withIndex()) {
                val cellEls = getDirectRowCells(tr)
                if (cellEls.isEmpty()) continue
                val rawCells = cellEls.map { multiSpaceRegex.replace(it.text(), " ").trim() }
                val nonEmptyCells = rawCells.filter { it.isNotBlank() }
                if (nonEmptyCells.isEmpty()) continue

                val rowJoined = nonEmptyCells.joinToString(" ").lowercase(viLocale)

                if (nonEmptyCells.size <= 2) {
                    detectSectionType(rowJoined)?.let { currentType = it }
                    extractDateKey(rowJoined, validWindow, allowShortDate = true)?.let { currentDate = it }
                    lastRowWasHeader = false
                    continue
                }

                val thCount = cellEls.count { it.tagName().equals("th", ignoreCase = true) }
                val isHeader = idx == 0 ||
                    thCount >= 2 ||
                    rowJoined.contains("tên tàu") ||
                    rowJoined.contains("tàu vào cảng") ||
                    rowJoined.contains("tàu rời cảng") ||
                    rowJoined.contains("tàu dời") ||
                    rowJoined.contains("tàu di chuyển") ||
                    (rowJoined.contains("grt") && (rowJoined.contains("cầu bến") || rowJoined.contains("dài") || rowJoined.contains("từ"))) ||
                    (lastRowWasHeader && (rowJoined.contains("ngày") || rowJoined.contains("giờ") || rowJoined.contains("từ") || rowJoined.contains("đến") || rowJoined.contains("dài")))

                if (isHeader) {
                    detectSectionType(rowJoined)?.let { currentType = it }
                    extractDateKey(rowJoined, validWindow, allowShortDate = true)?.let { currentDate = it }
                    val expanded = extractExpandedHeaders(cellEls)
                    headers = if (lastRowWasHeader && expanded.size < headers.size) {
                        mergeSubHeaders(headers, expanded)
                    } else {
                        expanded
                    }
                    lastRowWasHeader = true
                    continue
                }
                lastRowWasHeader = false

                if (rawCells.size < 3) continue

                val hasSttFirst = rawCells[0].matches(Regex("^\\d+\\.?$"))
                val alignedHeaders = if (hasSttFirst && headers.size == rawCells.size - 1) {
                    listOf("STT") + headers
                } else {
                    headers
                }

                val detailMap = JSONObject()
                for (i in rawCells.indices) {
                    val key = if (i < alignedHeaders.size && alignedHeaders[i].isNotBlank()) alignedHeaders[i] else "Cột ${i + 1}"
                    if (rawCells[i].isNotBlank()) {
                        detailMap.put(key, rawCells[i])
                    }
                }

                val rawName = pickField(
                    alignedHeaders,
                    rawCells,
                    listOf("tên tàu", "tàu vào", "tàu rời", "tàu dời", "vessel", "ship", "tàu"),
                    excludeKeywords = listOf("loại", "quốc", "cờ", "hô hiệu", "chủ", "đại lý", "hoa tiêu")
                ) ?: if (hasSttFirst && rawCells.size > 1) rawCells[1] else rawCells[0]

                val name = cleanShipName(rawName)
                val nameLow = name.lowercase(viLocale).trim()
                if (name.length < 2 || ParserConfig.current.skipShipNames.any { nameLow == it } || name.matches(Regex("^\\d+$"))) continue

                val routeExcludes = listOf("ngày", "ngay", "giờ", "gio", "thời gian", "t.g", "tg", "eta", "etd", "date", "time", "tên tàu", "tàu đến", "tàu vào", "tàu rời")
                val strictFrom = pickField(alignedHeaders, rawCells, listOf("từ cầu", "từ bến", "từ vị trí", "từ", "from"), excludeKeywords = routeExcludes)
                val genericBerth = pickField(alignedHeaders, rawCells, listOf("cầu bến", "vị trí", "cầu", "bến"), excludeKeywords = routeExcludes)
                val toPlace = pickField(alignedHeaders, rawCells, listOf("đến cầu", "đến bến", "đến vị trí", "vào cầu", "đến", "tới", "to"), excludeKeywords = routeExcludes)

                val fromPlace = strictFrom ?: genericBerth
                val route = listOfNotNull(fromPlace, toPlace).distinct().joinToString(" → ")

                val typeColVal = pickField(
                    alignedHeaders,
                    rawCells,
                    listOf("loại", "lượt", "tác nghiệp", "hình thức", "hướng", "trạng thái", "diễn giải", "kế hoạch", "điều động", "vào/ra", "đến/rời", "vào/rời", "type", "status", "action")
                )
                val colType = if (typeColVal != null) detectTypeFromTypeCell(typeColVal) else null
                val headerType = detectTypeFromHeaders(alignedHeaders)
                val rowPhraseType = detectSectionType(rowJoined)
                val routeType = inferTypeFromRoute(strictFrom ?: fromPlace, toPlace)

                val explicitType = colType ?: currentType ?: headerType ?: rowPhraseType
                val finalType = explicitType ?: routeType ?: "in"

                val rowDateKey = extractRowDateKey(alignedHeaders, rawCells, finalType, validWindow)
                val finalDateKey = rowDateKey ?: currentDate

                val time = extractRowTime(alignedHeaders, rawCells, finalType)
                val sortMinutes = extractSortMinutes(time)

                val spec = listOfNotNull(
                    pickField(alignedHeaders, rawCells, listOf("dài", "loa"))?.let { "Dài: $it" },
                    pickField(alignedHeaders, rawCells, listOf("m'n", "mớn", "mon", "draft"))?.let { "Mớn: $it" },
                    pickField(alignedHeaders, rawCells, listOf("grt", "gt"))?.let { "GRT: $it" },
                    pickField(alignedHeaders, rawCells, listOf("cano"))?.let { "Cano: $it" }
                ).joinToString(" • ")

                val item = JSONObject().apply {
                    put("source", sourceName)
                    put("fromCangVu", sourceName == "Cảng vụ TP.HCM")
                    put("fromPilotco", sourceName == "Hoa tiêu Miền Nam")
                    put("canonKey", canonicalShipKey(name))
                    put("dateKey", finalDateKey)
                    put("dateDisplay", formatDateFull(finalDateKey))
                    put("type", finalType)
                    put("typeExplicit", explicitType != null)
                    put("name", name)
                    put("time", time)
                    put("sortMinutes", sortMinutes)
                    put("route", route)
                    put("spec", spec)
                    put("details", detailMap)
                }

                if (seen.add(buildDedupKey(item))) {
                    result.add(item)
                }
            }
        }
        return result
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

        for (i in cells.indices) {
            val h = if (i < headers.size) headers[i].lowercase(viLocale) else ""
            val c = cells[i]
            if (c.isBlank() || ignoredDateHeaders.any { h.contains(it) }) continue
            val trimmed = c.trim()
            val hasTime = timeRegex.containsMatchIn(trimmed)
            if (pureSlashDateRegex.matches(trimmed) || hasTime || trimmed.lowercase(viLocale).contains("ngày")) {
                val found = extractDateKey(trimmed, validWindow, allowShortDate = true, allowDashOrDotShort = hasTime)
                if (found != null) return found
            }
        }

        return null
    }

    private fun extractRowTime(headers: List<String>, cells: List<String>, moveType: String): String {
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
                    val formatted = formatTimeValue(c)
                    if (formatted != null) return formatted
                }
            }
        }

        for (c in cells) {
            val m = timeRegex.find(c)
            if (m != null) {
                val hh = m.groupValues[1].padStart(2, '0')
                val mm = m.groupValues[2]
                return "$hh:$mm"
            }
        }
        return ""
    }

    private fun formatTimeValue(raw: String): String? {
        val m = timeRegex.find(raw)
        if (m != null) {
            val hh = m.groupValues[1].padStart(2, '0')
            val mm = m.groupValues[2]
            return "$hh:$mm"
        }
        val m4 = fourDigitTimeRegex.find(raw)
        if (m4 != null) {
            val asInt = m4.value.toIntOrNull() ?: 0
            if (asInt !in 2020..2035) {
                return "${m4.groupValues[1]}:${m4.groupValues[2]}"
            }
        }
        return null
    }

    private fun extractSortMinutes(timeStr: String): Int {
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
