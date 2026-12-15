package com.thanhduy.lichtautphcm

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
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

    private const val URL_CANGVU = "https://cangvuhanghaitphcm.gov.vn/index.aspx?page=shipschedule&cat=3107"
    private const val URL_PILOTCO = "https://www.pilotcosouth.vn/ke-hoach-dieu-dong-tau"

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
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun fetchAllAsJson(): String {
        val ships = JSONArray()
        val errors = JSONArray()
        var cangvuCount = 0
        var pilotcoCount = 0

        try {
            val html = downloadHtml(URL_CANGVU)
            val list = parseHtmlTables(html, "Cảng vụ TP.HCM")
            cangvuCount = list.size
            list.forEach { ships.put(it) }
        } catch (e: Exception) {
            errors.put("Cảng vụ TP.HCM: ${e.message ?: "Lỗi kết nối"}")
        }

        try {
            val html = downloadHtml(URL_PILOTCO)
            val list = parseHtmlTables(html, "Hoa tiêu Miền Nam")
            pilotcoCount = list.size
            list.forEach { ships.put(it) }
        } catch (e: Exception) {
            errors.put("Hoa tiêu Miền Nam: ${e.message ?: "Lỗi kết nối"}")
        }

        val sdf = SimpleDateFormat("HH:mm (dd/MM)", Locale("vi", "VN")).apply {
            timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        }

        val root = JSONObject().apply {
            put("updatedAt", sdf.format(Date()))
            put("cangvuCount", cangvuCount)
            put("pilotcoCount", pilotcoCount)
            put("ships", ships)
            put("errors", errors)
        }
        return root.toString()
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
            t.contains("tàu rời") || t.contains("tàu ra") || t.contains("rời cảng") || t.contains("xuất bến") -> "out"
            t.contains("tàu dời") || t.contains("di chuyển") || t.contains("dời cầu") || t.contains("chuyển vị trí") -> "move"
            t.contains("tàu vào") || t.contains("đến cảng") || t.contains("vào cầu") -> "in"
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

    private fun parseHtmlTables(html: String, sourceName: String): List<JSONObject> {
        val doc = Jsoup.parse(html)
        val result = mutableListOf<JSONObject>()

        val tables = doc.select("table")
        for (table in tables) {
            val rows = table.select("tr")
            if (rows.size < 2) continue

            val tableType = findContextTypeForTable(table)
            var currentType = tableType ?: "in"
            var headers = listOf<String>()

            for ((idx, tr) in rows.withIndex()) {
                val cells = tr.select("th, td").map { it.text().replace(Regex("\\s+"), " ").trim() }
                if (cells.isEmpty() || cells.all { it.isEmpty() }) continue

                if (cells.size <= 2) {
                    detectSectionType(cells.joinToString(" "))?.let { currentType = it }
                    continue
                }

                val rowJoined = cells.joinToString(" ").lowercase(Locale("vi", "VN"))
                val isHeader = idx == 0 ||
                    tr.select("th").size >= 3 ||
                    (rowJoined.contains("tên tàu") && (rowJoined.contains("stt") || rowJoined.contains("thời gian") || rowJoined.contains("loa")))

                if (isHeader) {
                    headers = cells
                    continue
                }

                if (cells.size < 3) continue

                val rowType = detectSectionType(rowJoined) ?: currentType
                val detailMap = JSONObject()
                for (i in cells.indices) {
                    val key = if (i < headers.size && headers[i].isNotBlank()) headers[i] else "Cột ${i + 1}"
                    if (cells[i].isNotBlank()) {
                        detailMap.put(key, cells[i])
                    }
                }

                val name = pickField(headers, cells, listOf("tên tàu", "tàu", "vessel", "ship"))
                    ?: if (cells.size > 1 && cells[0].matches(Regex("^\\d+\\.?$"))) cells[1] else cells[0]

                if (name.isBlank() || name.equals("tổng", ignoreCase = true)) continue

                val time = pickField(headers, cells, listOf("giờ", "thời gian", "pob", "eta", "etd", "ngày"))
                    ?: cells.firstOrNull { Regex("\\d{1,2}[:h]\\d{2}").containsMatchIn(it) } ?: ""

                val route = listOfNotNull(
                    pickField(headers, cells, listOf("từ", "vị trí", "cầu bến", "bến", "from")),
                    pickField(headers, cells, listOf("đến", "vào cầu", "tới", "to"))
                ).distinct().joinToString(" → ")

                val spec = listOfNotNull(
                    pickField(headers, cells, listOf("loa", "dài"))?.let { "LOA: $it" },
                    pickField(headers, cells, listOf("mớn", "draft", "dwt"))?.let { "Mớn: $it" },
                    pickField(headers, cells, listOf("grt", "gt"))?.let { "GRT: $it" }
                ).joinToString(" • ")

                val obj = JSONObject().apply {
                    put("source", sourceName)
                    put("type", rowType)
                    put("name", name)
                    put("time", time)
                    put("route", route)
                    put("spec", spec)
                    put("details", detailMap)
                }
                result.add(obj)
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
