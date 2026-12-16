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
import java.text.SimpleDateFormat
import java.util.Calendar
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
    private val shortDateRegex = Regex("""(?<!\d)(\d{1,2})/(\d{1,2})(?!\d)""")
    private val timeRegex = Regex("""(?<!\d)([01]?\d|2[0-3])[:hH]([0-5]\d)(?!\d)""")
    private val fourDigitTimeRegex = Regex("""(?<!\d)([01]\d|2[0-3])([0-5]\d)(?!\d)""")
    private val safeIdRegex = Regex("""^[A-Za-z0-9_-]+$""")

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

    fun fetchAll(): JSONObject {
        val ships = JSONArray()
        val errors = JSONArray()
        val todayKey = getVnDateKey(0)
        val tomorrowKey = getVnDateKey(1)
        var cangvuCount = 0
        var pilotcoCount = 0

        try {
            val list = fetchPilotcoMultiDay(todayKey, tomorrowKey)
            pilotcoCount = list.size
            for (item in list) ships.put(item)
        } catch (e: Exception) {
            errors.put("Hoa tiêu Miền Nam: ${e.message ?: "Lỗi kết nối"}")
        }

        try {
            val list = fetchCangVuDirect(todayKey, tomorrowKey)
            cangvuCount = list.size
            for (item in list) ships.put(item)
        } catch (e: Exception) {
            errors.put("Cảng vụ TP.HCM: ${e.message ?: "Lỗi kết nối"}")
        }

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

    private fun extractDateKey(text: String?, allowShortDate: Boolean = true): String? {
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
            val shortMatch = shortDateRegex.find(clean)
            if (shortMatch != null) {
                val d = shortMatch.groupValues[1].toIntOrNull()
                val mo = shortMatch.groupValues[2].toIntOrNull()
                if (d != null && mo != null && d in 1..31 && mo in 1..12) {
                    val y = inferYearForShortDate(mo)
                    val res = toDateKey(y, mo, d)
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
        return when {
            t.contains("tàu rời") || t.contains("tàu ra") || t.contains("rời cảng") ||
                t.contains("xuất bến") || t.contains("tàu đi") || t.contains("rời cầu") -> "out"
            t.contains("tàu dời") || t.contains("dời tại cảng") || t.contains("di chuyển") ||
                t.contains("dời cầu") || t.contains("chuyển vị trí") || t.contains("chuyển cầu") -> "move"
            t.contains("tàu vào") || t.contains("đến cảng") || t.contains("vào cầu") ||
                t.contains("tàu đến") -> "in"
            else -> null
        }
    }

    private fun findContextTypeForTable(table: Element): String? {
        val cap = table.selectFirst("caption")?.text()
        if (cap != null) {
            val t = detectSectionType(cap)
            if (t != null) return t
        }
        var prev = table.previousElementSibling()
        var steps = 0
        while (prev != null && steps < 5) {
            val t = detectSectionType(prev.text())
            if (t != null) return t
            prev = prev.previousElementSibling()
            steps++
        }
        var parent = table.parent()
        var pSteps = 0
        while (parent != null && pSteps < 3) {
            val heading = parent.selectFirst("h1, h2, h3, h4, h5, .panel-heading, .card-header, .title, strong")
            if (heading != null) {
                val t = detectSectionType(heading.text())
                if (t != null) return t
            }
            parent = parent.parent()
            pSteps++
        }
        return null
    }

    private fun findContextDateForTable(doc: Document, table: Element): String? {
        val cap = table.selectFirst("caption")?.text()
        if (cap != null) {
            val d = extractDateKey(cap)
            if (d != null) return d
        }

        var ancestor: Element? = table.parent()
        var depth = 0
        while (ancestor != null && depth < 6) {
            val current = ancestor
            val id = current.id().trim()
            if (id.isNotEmpty()) {
                val fromId = extractDateKey(id)
                if (fromId != null) return fromId
                if (safeIdRegex.matches(id)) {
                    val tabLinks = runCatching {
                        doc.select("a[href=\"#$id\"], [data-target=\"#$id\"], [data-bs-target=\"#$id\"], [aria-controls=\"$id\"]")
                    }.getOrNull()
                    if (tabLinks != null) {
                        for (tab in tabLinks) {
                            val d = extractDateKey(tab.text())
                            if (d != null) return d
                        }
                    }
                }
            }
            val dataDate = current.attr("data-date").ifBlank { current.attr("data-day") }
            if (dataDate.isNotBlank()) {
                val d = extractDateKey(dataDate)
                if (d != null) return d
            }
            ancestor = current.parent()
            depth++
        }

        var prev = table.previousElementSibling()
        var steps = 0
        while (prev != null && steps < 6) {
            val d = extractDateKey(prev.text())
            if (d != null) return d
            prev = prev.previousElementSibling()
            steps++
        }

        var parent = table.parent()
        var pSteps = 0
        while (parent != null && pSteps < 4) {
            for (child in parent.children()) {
                val tag = child.tagName().lowercase(Locale.US)
                if (tag == "h1" || tag == "h2" || tag == "h3" || tag == "h4" || tag == "h5" || tag == "p" ||
                    child.hasClass("panel-heading") || child.hasClass("card-header") || child.hasClass("title")
                ) {
                    val d = extractDateKey(child.text())
                    if (d != null) return d
                }
            }
            parent = parent.parent()
            pSteps++
        }

        return null
    }

    private fun findPageDefaultDate(doc: Document): String? {
        val dateInput = doc.selectFirst("input[type=date][value]")?.attr("value")
        if (dateInput != null) {
            val d = extractDateKey(dateInput)
            if (d != null) return d
        }
        val activeTab = doc.selectFirst(".nav-tabs .active, .tab.active, .active[data-date]")?.text()
        if (activeTab != null) {
            val d = extractDateKey(activeTab)
            if (d != null) return d
        }
        for (h in doc.select("h1, h2, h3, .page-title, .title")) {
            val d = extractDateKey(h.text())
            if (d != null) return d
        }
        return null
    }

    private fun extractExpandedHeaders(tr: Element): List<String> {
        val out = mutableListOf<String>()
        val cellEls = tr.select("th, td")
        for ((index, el) in cellEls.withIndex()) {
            val txt = el.text().replace(Regex("\\s+"), " ").trim()
            val span = el.attr("colspan").toIntOrNull()?.coerceIn(1, 5) ?: 1
            if (span == 2 && index == 0 && txt.lowercase(viLocale).contains("tàu")) {
                out.add("STT")
                out.add(txt)
            } else {
                repeat(span) { out.add(txt) }
            }
        }
        return out
    }

    fun parseHtmlTables(html: String, sourceName: String, defaultDateKey: String = getVnDateKey(0)): List<JSONObject> {
        val doc = Jsoup.parse(html)
        val result = mutableListOf<JSONObject>()
        val seen = HashSet<String>()
        val pageDate = findPageDefaultDate(doc) ?: defaultDateKey

        for (table in doc.select("table")) {
            val rows = table.select("tr")
            if (rows.size < 2) continue

            var currentType = findContextTypeForTable(table) ?: "in"
            var currentDate = findContextDateForTable(doc, table) ?: pageDate
            var headers = listOf<String>()

            for ((idx, tr) in rows.withIndex()) {
                val rawCells = tr.select("th, td").map { it.text().replace(Regex("\\s+"), " ").trim() }
                if (rawCells.isEmpty() || rawCells.all { it.isEmpty() }) continue

                val rowJoined = rawCells.joinToString(" ").lowercase(viLocale)

                if (rawCells.size <= 2) {
                    detectSectionType(rowJoined)?.let { currentType = it }
                    extractDateKey(rowJoined)?.let { currentDate = it }
                    continue
                }

                val isHeader = idx == 0 ||
                    tr.select("th").size >= 2 ||
                    rowJoined.contains("tên tàu") ||
                    rowJoined.contains("tàu vào cảng") ||
                    rowJoined.contains("tàu rời cảng") ||
                    rowJoined.contains("tàu dời") ||
                    (rowJoined.contains("grt") && (rowJoined.contains("cầu bến") || rowJoined.contains("dài")))

                if (isHeader) {
                    detectSectionType(rowJoined)?.let { currentType = it }
                    extractDateKey(rowJoined)?.let { currentDate = it }
                    headers = extractExpandedHeaders(tr)
                    continue
                }

                if (rawCells.size < 3) continue

                val hasSttFirst = rawCells[0].matches(Regex("^\\d+\\.?$"))
                val alignedHeaders = if (hasSttFirst && headers.size == rawCells.size - 1) {
                    listOf("STT") + headers
                } else {
                    headers
                }

                val rowType = detectSectionType(rowJoined) ?: currentType
                val detailMap = JSONObject()
                for (i in rawCells.indices) {
                    val key = if (i < alignedHeaders.size && alignedHeaders[i].isNotBlank()) alignedHeaders[i] else "Cột ${i + 1}"
                    if (rawCells[i].isNotBlank()) {
                        detailMap.put(key, rawCells[i])
                    }
                }

                val name = pickField(alignedHeaders, rawCells, listOf("tên tàu", "tàu vào", "tàu rời", "tàu dời", "tàu", "vessel", "ship"))
                    ?: if (hasSttFirst && rawCells.size > 1) rawCells[1] else rawCells[0]

                if (name.isBlank() || name.equals("tổng", ignoreCase = true) || name.matches(Regex("^\\d+$"))) continue

                val rawDateField = pickField(alignedHeaders, rawCells, listOf("ngày", "date", "kế hoạch", "dự kiến", "pob", "eta", "etd", "thời gian", "t.g", "tg"))
                var rowDateKey = extractDateKey(rawDateField, allowShortDate = true)
                if (rowDateKey == null) {
                    for (cell in rawCells) {
                        val found = extractDateKey(cell, allowShortDate = false)
                        if (found != null) {
                            rowDateKey = found
                            break
                        }
                    }
                }
                if (rowDateKey == null) {
                    for (cell in rawCells) {
                        if (timeRegex.containsMatchIn(cell) || cell.lowercase(viLocale).contains("ngày")) {
                            val found = extractDateKey(cell, allowShortDate = true)
                            if (found != null) {
                                rowDateKey = found
                                break
                            }
                        }
                    }
                }
                val finalDateKey = rowDateKey ?: currentDate

                val rawTimeField = pickField(
                    alignedHeaders,
                    rawCells,
                    listOf("t.g", "tg", "t/g", "giờ", "gio", "thời gian", "pob", "eta", "etd", "lúc", "dự kiến", "khởi hành", "thực hiện")
                )
                val time = rawTimeField
                    ?: rawCells.firstOrNull { timeRegex.containsMatchIn(it) }
                    ?: ""

                val sortMinutes = extractSortMinutes(time)

                val route = listOfNotNull(
                    pickField(alignedHeaders, rawCells, listOf("cầu bến", "từ", "vị trí", "cầu", "bến", "from")),
                    pickField(alignedHeaders, rawCells, listOf("đến", "vào cầu", "tới", "to"))
                ).distinct().joinToString(" → ")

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
                    put("type", rowType)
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

    private fun pickField(headers: List<String>, cells: List<String>, keywords: List<String>): String? {
        for (i in headers.indices) {
            if (i >= cells.size) break
            val h = headers[i].lowercase(viLocale)
            if (keywords.any { h.contains(it) } && cells[i].isNotBlank()) {
                return cells[i]
            }
        }
        return null
    }
}
