package com.thanhduy.lichtautphcm

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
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

    fun fetchAll(): JSONObject {
        val ships = JSONArray()
        val errors = JSONArray()
        var cangvuCount = 0
        var pilotcoCount = 0

        try {
            val html = downloadHtml(URL_PILOTCO)
            val list = parseHtmlTables(html, "Hoa tiêu Miền Nam")
            pilotcoCount = list.size
            list.forEach { ships.put(it) }
        } catch (e: Exception) {
            errors.put("Hoa tiêu Miền Nam: ${e.message ?: "Lỗi kết nối"}")
        }

        try {
            val list = fetchCangVuDirect()
            cangvuCount = list.size
            list.forEach { ships.put(it) }
        } catch (e: Exception) {
            errors.put("Cảng vụ TP.HCM: ${e.message ?: "Lỗi kết nối"}")
        }

        return JSONObject().apply {
            put("updatedAt", nowVnTime())
            put("cangvuCount", cangvuCount)
            put("pilotcoCount", pilotcoCount)
            put("ships", ships)
            put("errors", errors)
        }
    }

    fun nowVnTime(): String {
        val sdf = SimpleDateFormat("HH:mm (dd/MM)", Locale("vi", "VN")).apply {
            timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        }
        return sdf.format(Date())
    }

    private fun fetchCangVuDirect(): List<JSONObject> {
        val html = downloadHtml(URL_CANGVU)
        val direct = parseHtmlTables(html, "Cảng vụ TP.HCM")
        if (direct.isNotEmpty()) return direct

        val doc = Jsoup.parse(html, URL_CANGVU)
        for (iframe in doc.select("iframe[src]")) {
            val src = iframe.absUrl("src").ifBlank { resolveUrl(URL_CANGVU, iframe.attr("src")) }
            if (src.startsWith("http")) {
                runCatching {
                    val subHtml = downloadHtml(src)
                    val subList = parseHtmlTables(subHtml, "Cảng vụ TP.HCM")
                    if (subList.isNotEmpty()) return subList
                }
            }
        }

        return runCatching {
            val planHtml = downloadHtml(URL_CANGVU_PLAN)
            parseHtmlTables(planHtml, "Cảng vụ TP.HCM")
        }.getOrDefault(emptyList())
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

    private fun detectSectionType(text: String): String? {
        val t = text.lowercase(Locale("vi", "VN"))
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
        table.selectFirst("caption")?.text()?.let { detectSectionType(it)?.let { t -> return t } }
        var prev = table.previousElementSibling()
        var steps = 0
        while (prev != null && steps < 4) {
            detectSectionType(prev.text())?.let { return it }
            prev = prev.previousElementSibling()
            steps++
        }
        var parent = table.parent()
        var pSteps = 0
        while (parent != null && pSteps < 3) {
            val heading = parent.selectFirst("h1, h2, h3, h4, h5, .panel-heading, .card-header, .title, strong")
            if (heading != null) {
                detectSectionType(heading.text())?.let { return it }
            }
            parent = parent.parent()
            pSteps++
        }
        return null
    }

    private fun extractExpandedHeaders(tr: Element): List<String> {
        val out = mutableListOf<String>()
        val cellEls = tr.select("th, td")
        for ((index, el) in cellEls.withIndex()) {
            val txt = el.text().replace(Regex("\\s+"), " ").trim()
            val span = el.attr("colspan").toIntOrNull()?.coerceIn(1, 5) ?: 1
            if (span == 2 && index == 0 && txt.lowercase(Locale("vi", "VN")).contains("tàu")) {
                out.add("STT")
                out.add(txt)
            } else {
                repeat(span) { out.add(txt) }
            }
        }
        return out
    }

    fun parseHtmlTables(html: String, sourceName: String): List<JSONObject> {
        val doc = Jsoup.parse(html)
        val result = mutableListOf<JSONObject>()
        val seen = HashSet<String>()

        for (table in doc.select("table")) {
            val rows = table.select("tr")
            if (rows.size < 2) continue

            var currentType = findContextTypeForTable(table) ?: "in"
            var headers = listOf<String>()

            for ((idx, tr) in rows.withIndex()) {
                val rawCells = tr.select("th, td").map { it.text().replace(Regex("\\s+"), " ").trim() }
                if (rawCells.isEmpty() || rawCells.all { it.isEmpty() }) continue

                val rowJoined = rawCells.joinToString(" ").lowercase(Locale("vi", "VN"))

                if (rawCells.size <= 2) {
                    detectSectionType(rowJoined)?.let { currentType = it }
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

                val time = pickField(alignedHeaders, rawCells, listOf("t.g", "tg", "giờ", "thời gian", "pob", "eta", "etd", "ngày"))
                    ?: rawCells.firstOrNull { Regex("\\d{1,2}[:h]\\d{2}").containsMatchIn(it) } ?: ""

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

                val dedupKey = "$sourceName|$rowType|$name|$time|$route"
                if (!seen.add(dedupKey)) continue

                result.add(JSONObject().apply {
                    put("source", sourceName)
                    put("type", rowType)
                    put("name", name)
                    put("time", time)
                    put("route", route)
                    put("spec", spec)
                    put("details", detailMap)
                })
            }
        }
        return result
    }

    private fun pickField(headers: List<String>, cells: List<String>, keywords: List<String>): String? {
        for (i in headers.indices) {
            if (i >= cells.size) break
            val h = headers[i].lowercase(Locale("vi", "VN"))
            if (keywords.any { h.contains(it) } && cells[i].isNotBlank()) {
                return cells[i]
            }
        }
        return null
    }
}
