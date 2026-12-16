package com.thanhduy.lichtautphcm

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

object ShipRepository {

    const val URL_CANGVU = "https://cangvuhanghaitphcm.gov.vn/index.aspx?page=shipschedule&cat=3107"
    const val URL_CANGVU_PLAN = "https://kehoach.cangvuhanghaitphcm.gov.vn/"
    const val URL_PILOTCO = "https://www.pilotcosouth.vn/ke-hoach-dieu-dong-tau"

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
    private val leadingPunctRegex = Regex("""^[^A-Za-z0-9]+""")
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
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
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

    fun normalizeNameForSort(rawName: String): String {
        val trimmed = rawName.trim()
        val stripped = leadingPunctRegex.replace(trimmed, "").ifBlank { trimmed }
        val replacedD = stripped.replace('Đ', 'D').replace('đ', 'd')
        val decomposed = Normalizer.normalize(replacedD, Normalizer.Form.NFD)
        return diacriticsRegex.replace(decomposed, "").lowercase(Locale.US).trim()
    }

    fun sortShipsAZ(items: List<JSONObject>): List<JSONObject> {
        return items.sortedWith(object : Comparator<JSONObject> {
            override fun compare(a: JSONObject, b: JSONObject): Int {
                val na = normalizeNameForSort(a.optString("name"))
                val nb = normalizeNameForSort(b.optString("name"))
                val cmpName = na.compareTo(nb)
                if (cmpName != 0) return cmpName
                val cmpTime = a.optInt("sortMinutes", 9999).compareTo(b.optInt("sortMinutes", 9999))
                if (cmpTime != 0) return cmpTime
                return a.optString("source").compareTo(b.optString("source"))
            }
        })
    }

    fun fetchAll(): JSONObject {
        val allItems = mutableListOf<JSONObject>()
        val errors = JSONArray()
        val todayKey = getVnDateKey(0)
        val tomorrowKey = getVnDateKey(1)
        var cangvuCount = 0
        var pilotcoCount = 0

        try {
            val list = fetchPilotcoMultiDay(todayKey, tomorrowKey)
            pilotcoCount = list.size
            allItems.addAll(list)
        } catch (e: Exception) {
            errors.put("Hoa tiêu Miền Nam: ${e.message ?: "Lỗi kết nối"}")
        }

        try {
            val list = fetchCangVuDirect(todayKey, tomorrowKey)
            cangvuCount = list.size
            allItems.addAll(list)
        } catch (e: Exception) {
            errors.put("Cảng vụ TP.HCM: ${e.message ?: "Lỗi kết nối"}")
        }

        val sorted = sortShipsAZ(allItems)
        val ships = JSONArray()
        for (item in sorted) ships.put(item)

        return JSONObject().apply {
            put("updatedAt", nowVnTime())
            put("syncedDateKey", todayKey)
            put("cangvuCount", cangvuCount)
            put("pilotcoCount", pilotcoCount)
            put("ships", ships)
            put("errors", errors)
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
        return sortShipsAZ(combined)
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

        return sortShipsAZ(combined)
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
            "${item.optString("name")}|${item.optString("time")}|${item.optString("route")}"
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
                if (res != null) return res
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
                if (res != null) return res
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
                    if (res != null) return res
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
                        if (res != null) return res
                    }
                }
                val dotMatch = shortDotDateRegex.find(clean)
                if (dotMatch != null) {
                    val d = dotMatch.groupValues[1].toIntOrNull()
                    val mo = dotMatch.groupValues[2].toIntOrNull()
                    if (d != null && mo != null && d in 1..31 && mo in 1..12) {
                        val y = inferYearForShortDate(mo)
                        val res = toDateKey(y, mo, d)
                        if (res != null) return res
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
                    if (res != null) return res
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
        val hasOut = t.contains("tàu rời") || t.contains("tàu ra") || t.contains("rời cảng") ||
            t.contains("xuất bến") || t.contains("xuất cảng") || t.contains("tàu đi") ||
            t.contains("rời cầu") || t.contains("khởi hành") || t.contains("departure")
        val hasMove = t.contains("tàu dời") || t.contains("dời tại cảng") || t.contains("di chuyển") ||
            t.contains("dịch chuyển") || t.contains("dời cầu") || t.contains("chuyển vị trí") ||
            t.contains("chuyển cầu") || t.contains("sang cầu") || t.contains("điều động nội bộ") ||
            t.contains("shifting")
        val hasIn = t.contains("tàu vào") || t.contains("vào cảng") || t.contains("đến cảng") ||
            t.contains("nhập cảng") || t.contains("vào cầu") || t.contains("tàu đến") ||
            t.contains("arrival")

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
        if (t.contains("phao số 0") || t.contains("phao so 0") || t.contains("phao 0") ||
            t.contains("neo vt") || t.contains("neo vũng tàu") || t.contains("neo vung tau") ||
            t.contains("vũng tàu") || t.contains("vung tau") || t.contains("ra biển") ||
            t.contains("ngoài biển") || t.contains("đi biển") || t.contains("từ biển") ||
            t.contains("định an") || t.contains("dinh an") || t.contains("gành rái") ||
            t.contains("ganh rai") || t.contains("ps0") || t.contains("ngoài phao") ||
            t.contains("cửa biển") || t.contains("biển đông")
        ) {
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

    private fun extractNearestDateInElement(el: Element): String? {
        val dataDate = el.attr("data-date").ifBlank { el.attr("data-day") }
        if (dataDate.isNotBlank()) {
            extractDateKey(dataDate, allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
        }
        val inputs = el.select("input[value], option[selected]")
        for (i in inputs.size - 1 downTo 0) {
            val inp = inputs[i]
            val v = if (inp.tagName().equals("option", ignoreCase = true)) {
                inp.text().ifBlank { inp.attr("value") }
            } else {
                inp.attr("value")
            }
            extractDateKey(v, allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
        }

        val candidates = el.select("h1, h2, h3, h4, h5, h6, .panel-heading, .card-header, .title, .date, caption, legend, strong, b, label, span, p, a, div")
        for (i in candidates.size - 1 downTo 0) {
            val c = candidates[i]
            if (c.selectFirst("table") != null) continue
            val txt = c.text().trim()
            if (txt.isNotEmpty() && txt.length <= 240) {
                extractDateKey(txt, allowShortDate = true)?.let { return it }
            }
        }
        val full = el.text().trim()
        if (full.isNotEmpty() && full.length <= 260) {
            extractDateKey(full, allowShortDate = true)?.let { return it }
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

    private fun findContextDateForTable(doc: Document, table: Element): String? {
        val cap = table.selectFirst("caption")?.text()
        if (cap != null) {
            extractDateKey(cap, allowShortDate = true)?.let { return it }
        }

        var node: Element? = table
        var depth = 0
        while (node != null && depth < 7) {
            val cur = node
            if (cur.tagName().equals("body", ignoreCase = true)) break

            val id = cur.id().trim()
            if (id.isNotEmpty()) {
                extractDateKey(id, allowShortDate = false)?.let { return it }
                findTabTriggerText(doc, id)?.let { tabTxt ->
                    extractDateKey(tabTxt, allowShortDate = true)?.let { return it }
                }
            }
            val dataDate = cur.attr("data-date").ifBlank { cur.attr("data-day") }
            if (dataDate.isNotBlank()) {
                extractDateKey(dataDate, allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
            }

            var sib = cur.previousElementSibling()
            var steps = 0
            while (sib != null && steps < 10) {
                val curSib = sib
                if (!containsDataTable(curSib)) {
                    extractNearestDateInElement(curSib)?.let { return it }
                } else {
                    val nonTableHeadings = curSib.select("h1, h2, h3, h4, h5, .panel-heading, .card-header, .title, caption")
                    for (i in nonTableHeadings.size - 1 downTo 0) {
                        val hTxt = nonTableHeadings[i].text().trim()
                        if (hTxt.length <= 200) {
                            extractDateKey(hTxt, allowShortDate = true)?.let { return it }
                        }
                    }
                }
                sib = curSib.previousElementSibling()
                steps++
            }

            node = cur.parent()
            depth++
        }
        return null
    }

    private fun findPageDefaultDate(doc: Document): String? {
        for (inp in doc.select("input[type=date][value], input[type=text][value]")) {
            val ident = "${inp.id()} ${inp.attr("name")} ${inp.className()}".lowercase(Locale.US)
            if (inp.attr("type").equals("date", ignoreCase = true) ||
                ident.contains("ngay") || ident.contains("date") || ident.contains("day") || ident.contains("lich")
            ) {
                extractDateKey(inp.attr("value"), allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
            }
        }
        for (opt in doc.select("select option[selected]")) {
            val parentSel = opt.parent()
            val ident = "${parentSel?.id().orEmpty()} ${parentSel?.attr("name").orEmpty()}".lowercase(Locale.US)
            if (ident.contains("ngay") || ident.contains("date") || ident.contains("day")) {
                extractDateKey(opt.text().ifBlank { opt.attr("value") }, allowShortDate = true, allowDashOrDotShort = true)?.let { return it }
            }
        }

        val activeTab = doc.selectFirst(".nav-tabs .active, .tab.active, .active[data-date], [aria-selected=true]")?.text()
        if (activeTab != null) {
            extractDateKey(activeTab, allowShortDate = true)?.let { return it }
        }

        for (el in doc.select("h1, h2, h3, h4, .page-title, .title, .schedule-title, strong, b, span")) {
            val txt = el.text().trim()
            if (txt.length in 6..220) {
                val low = txt.lowercase(viLocale)
                if (low.contains("kế hoạch") || low.contains("lịch tàu") || low.contains("điều động") ||
                    low.contains("tàu vào") || low.contains("tàu rời") || low.contains("tàu đến")
                ) {
                    extractDateKey(txt, allowShortDate = true)?.let { return it }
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
            val txt = el.text().replace(Regex("\\s+"), " ").trim()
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
        val pageDate = findPageDefaultDate(doc) ?: defaultDateKey

        for (table in doc.select("table")) {
            val rows = getDirectTableRows(table)
            if (rows.size < 2) continue

            val tableContextType = findContextTypeForTable(doc, table)
            var currentType: String? = tableContextType
            var currentDate = findContextDateForTable(doc, table) ?: pageDate
            var headers = listOf<String>()
            var lastRowWasHeader = false

            for ((idx, tr) in rows.withIndex()) {
                val cellEls = getDirectRowCells(tr)
                if (cellEls.isEmpty()) continue
                val rawCells = cellEls.map { it.text().replace(Regex("\\s+"), " ").trim() }
                val nonEmptyCells = rawCells.filter { it.isNotBlank() }
                if (nonEmptyCells.isEmpty()) continue

                val rowJoined = nonEmptyCells.joinToString(" ").lowercase(viLocale)

                if (nonEmptyCells.size <= 2) {
                    detectSectionType(rowJoined)?.let { currentType = it }
                    extractDateKey(rowJoined, allowShortDate = true)?.let { currentDate = it }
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
                    extractDateKey(rowJoined, allowShortDate = true)?.let { currentDate = it }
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

                val name = pickField(
                    alignedHeaders,
                    rawCells,
                    listOf("tên tàu", "tàu vào", "tàu rời", "tàu dời", "vessel", "ship", "tàu"),
                    excludeKeywords = listOf("loại", "quốc", "cờ", "hô hiệu", "chủ", "đại lý", "hoa tiêu")
                ) ?: if (hasSttFirst && rawCells.size > 1) rawCells[1] else rawCells[0]

                if (name.isBlank() || name.equals("tổng", ignoreCase = true) || name.matches(Regex("^\\d+$"))) continue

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
                val finalType = colType ?: currentType ?: headerType ?: rowPhraseType ?: routeType ?: "in"

                val rowDateKey = extractRowDateKey(alignedHeaders, rawCells, finalType)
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
                    put("dateKey", finalDateKey)
                    put("dateDisplay", formatDateFull(finalDateKey))
                    put("type", finalType)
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
        return sortShipsAZ(result)
    }

    private fun extractRowDateKey(headers: List<String>, cells: List<String>, moveType: String): String? {
        val ignoredDateHeaders = listOf("cập nhật", "ngày lập", "ngày đăng", "ngày tạo")

        val preferredKeywords = when (moveType) {
            "out" -> listOf("ngày rời", "ngày ra", "ngày đi", "etd", "rời")
            "move" -> listOf("ngày dời", "ngày chuyển", "ngày di chuyển")
            else -> listOf("ngày vào", "ngày đến", "ngày cập", "eta")
        }
        val strictDateKeywords = listOf("ngày", "ngay", "date")
        val datetimeKeywords = listOf("eta", "etd", "pob", "thời gian", "t.g", "tg", "t/g", "dự kiến", "lúc", "kế hoạch", "khởi hành", "thực hiện", "giờ")

        // Pass 0: Type-matched date/datetime columns
        for (i in headers.indices) {
            if (i >= cells.size) break
            val h = headers[i].lowercase(viLocale)
            val c = cells[i]
            if (c.isBlank() || ignoredDateHeaders.any { h.contains(it) }) continue
            if (preferredKeywords.any { h.contains(it) }) {
                val isStrict = strictDateKeywords.any { h.contains(it) }
                val found = extractDateKey(c, allowShortDate = true, allowDashOrDotShort = true, allowBareDay = isStrict)
                if (found != null) return found
            }
        }

        // Pass 1: Strict date columns ("Ngày", "Date")
        for (i in headers.indices) {
            if (i >= cells.size) break
            val h = headers[i].lowercase(viLocale)
            val c = cells[i]
            if (c.isBlank() || ignoredDateHeaders.any { h.contains(it) }) continue
            if (strictDateKeywords.any { h.contains(it) }) {
                val found = extractDateKey(c, allowShortDate = true, allowDashOrDotShort = true, allowBareDay = true)
                if (found != null) return found
            }
        }

        // Pass 2: Combined date-time columns
        for (i in headers.indices) {
            if (i >= cells.size) break
            val h = headers[i].lowercase(viLocale)
            val c = cells[i]
            if (c.isBlank() || ignoredDateHeaders.any { h.contains(it) }) continue
            if (datetimeKeywords.any { h.contains(it) }) {
                val found = extractDateKey(c, allowShortDate = true, allowDashOrDotShort = true, allowBareDay = false)
                if (found != null) return found
            }
        }

        // Pass 3: Any cell containing a full date with year (skipping metadata columns)
        for (i in cells.indices) {
            val h = if (i < headers.size) headers[i].lowercase(viLocale) else ""
            val c = cells[i]
            if (c.isBlank() || ignoredDateHeaders.any { h.contains(it) }) continue
            val found = extractDateKey(c, allowShortDate = false)
            if (found != null) return found
        }

        // Pass 4: Any cell formatted as pure dd/MM or containing time + dd/MM or the word "ngày"
        for (i in cells.indices) {
            val h = if (i < headers.size) headers[i].lowercase(viLocale) else ""
            val c = cells[i]
            if (c.isBlank() || ignoredDateHeaders.any { h.contains(it) }) continue
            val trimmed = c.trim()
            val hasTime = timeRegex.containsMatchIn(trimmed)
            if (pureSlashDateRegex.matches(trimmed) || hasTime || trimmed.lowercase(viLocale).contains("ngày")) {
                val found = extractDateKey(trimmed, allowShortDate = true, allowDashOrDotShort = hasTime)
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
            val fullStr = m4.value
            val asInt = fullStr.toIntOrNull() ?: 0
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
