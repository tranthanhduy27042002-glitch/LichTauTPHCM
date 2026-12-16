package com.thanhduy.lichtautphcm

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.util.Calendar
import java.util.IdentityHashMap
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * Dedicated, isolated scraper & parser for Hoa tiêu Hàng hải Miền Nam (pilotcosouth.vn).
 * Built from scratch with strict deny-by-default date gating:
 * - At 00:00 (GMT+7) and throughout the day, NEVER accepts any ship dated before Today (e.g. yesterday 15/12).
 * - Before 15:00 (GMT+7), NEVER queries or accepts Tomorrow's Pilotco schedule.
 * - From 15:00 (GMT+7) onwards, scans for Tomorrow (e.g. 17/12) and ONLY imports it when explicitly confirmed.
 */
object PilotcoRepository {

    const val SOURCE_NAME = "Hoa tiêu Miền Nam"

    private val vnTz: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
    private val viLocale = Locale("vi", "VN")

    private val isoDateRegex = Regex("""(?<!\d)(20\d{2})\s*[/\-.]\s*(\d{1,2})\s*[/\-.]\s*(\d{1,2})(?!\d)""")
    private val fullDateRegex = Regex("""(?<!\d)(\d{1,2})\s*[/\-.]\s*(\d{1,2})\s*[/\-.]\s*(20\d{2}|\d{2})(?!\d)""")
    private val vnTextDateRegex = Regex("""(?i)(?:ngày\s*)?(\d{1,2})\s*(?:tháng|thg)\s*(\d{1,2})(?:\s*(?:năm)?\s*(20\d{2}))?""")
    private val compactIsoRegex = Regex("""(?<!\d)(20\d{2})(0[1-9]|1[0-2])(0[1-9]|[12]\d|3[01])(?!\d)""")
    private val compactDmyRegex = Regex("""(?<!\d)(0[1-9]|[12]\d|3[01])(0[1-9]|1[0-2])(20\d{2})(?!\d)""")
    private val shortSlashRegex = Regex("""(?<!\d)(\d{1,2})/(\d{1,2})(?!\d)""")
    private val shortDashRegex = Regex("""(?<!\d)(\d{1,2})-(\d{1,2})(?!\d)""")
    private val shortDotRegex = Regex("""(?<!\d)(\d{1,2})\.(\d{1,2})(?!\d)""")
    private val pureShortDateRegex = Regex("""^\s*\d{1,2}[/\-.]\d{1,2}\s*$""")
    private val timeRegex = Regex("""(?<!\d)([01]?\d|2[0-3])[:hH]([0-5]\d)(?!\d)""")
    private val fourDigitTimeRegex = Regex("""(?<!\d)([01]\d|2[0-3])([0-5]\d)(?!\d)""")
    private val pureTimeOnlyRegex = Regex("""^\s*([01]?\d|2[0-3])[:hH]([0-5]\d)(?:\s*[-–→/]\s*([01]?\d|2[0-3])[:hH]([0-5]\d))?\s*$""")
    private val pureNumberRegex = Regex("""^\s*[\d.,:/\-–\s]+\s*$""")
    private val numericTokenRegex = Regex("""\d+(?:[.,]\d+)*""")
    private val multiSpaceRegex = Regex("""\s+""")
    private val safeIdRegex = Regex("""^[A-Za-z0-9_-]+$""")
    private val hasDigitRegex = Regex("""\d""")
    private val pilotSuffixInitialRegex = Regex("""^[\p{L}]+\s+[A-Z]$""")
    private val vnDiacriticCharRegex = Regex("""[ÀÁÂÃÈÉÊÌÍÒÓÔÕÙÚĂĐĨŨƠƯẠẢẤẦẨẪẬẮẰẲẴẶẸẺẼẾỀỂỄỆỈỊỌỎỐỒỔỖỘỚỜỞỠỢỤỦỨỪỬỮỰỲỴÝỶỸàáâãèéêìíòóôõùúăđĩũơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵýỷỹ]""")
    private val updateClauseRegex = Regex(
        """(?i)(?:\(\s*(?:cập\s*nhật|cap\s*nhat|updated?|ngày\s*lập|ngày\s*đăng)[^)]*\)|(?:[-|;,]\s*)?(?:cập\s*nhật|cap\s*nhat|updated?|ngày\s*lập|ngày\s*đăng)\s*[^-|;\n]{0,40})"""
    )

    @Volatile
    var lastSyncReport: String = "Chưa đồng bộ"
        private set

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

    private data class TimeInfo(
        val time: String,
        val oldTime: String,
        val rescheduled: Boolean,
        val oldDateKey: String = "",
        val newDateKey: String = ""
    )

    private data class VesselDims(
        val loa: String,
        val draft: String,
        val dwt: String,
        val grt: String
    ) {
        val hasAny: Boolean get() = loa.isNotEmpty() || draft.isNotEmpty() || dwt.isNotEmpty() || grt.isNotEmpty()
    }

    private data class ScannedTable(
        val table: Element,
        val gridRows: List<GridRow>,
        val explicitDate: String?,
        val inheritedRunningDate: String?,
        val inHiddenPane: Boolean,
        val contextType: String?
    )

    private data class ParseOutcome(
        val ships: List<JSONObject>,
        val keptTableSummary: List<String>,
        val skippedTableSummary: List<String>
    )

    /**
     * Entry point called by ShipRepository.fetchAllConcurrent().
     */
    fun fetchSchedules(
        todayKey: String,
        tomorrowKey: String,
        includeTomorrow: Boolean
    ): List<JSONObject> {
        val baseUrl = ShipRepository.URL_PILOTCO
        val allowedDates = if (includeTomorrow) setOf(todayKey, tomorrowKey) else setOf(todayKey)
        val combined = mutableListOf<JSONObject>()
        val seen = HashSet<String>()

        val baseHtml = downloadHtmlFresh(baseUrl)
        val primaryOutcome = parsePilotcoDocument(baseHtml, todayKey, tomorrowKey, includeTomorrow)

        appendUnique(combined, seen, primaryOutcome.ships.filter { allowedDates.contains(it.optString("dateKey")) })

        // If landing page had 0 Today ships (e.g. default view was stuck on yesterday), follow explicit Today link ONLY
        if (combined.none { it.optString("dateKey") == todayKey }) {
            val doc = Jsoup.parse(baseHtml, baseUrl)
            val todayUrls = findDateCandidateLinks(doc, baseUrl, todayKey, includeRelativeWord = "hôm nay")
            for (u in todayUrls.take(2)) {
                val subHtml = runCatching { downloadHtmlFresh(u) }.getOrNull() ?: continue
                if (isSamePageText(baseHtml, subHtml)) continue
                if (!htmlConfirmsTargetDate(subHtml, todayKey)) continue
                val subOutcome = parsePilotcoDocument(subHtml, todayKey, tomorrowKey, includeTomorrow = false)
                val todayOnly = subOutcome.ships.filter { it.optString("dateKey") == todayKey }
                if (todayOnly.isNotEmpty()) {
                    appendUnique(combined, seen, todayOnly)
                    break
                }
            }
            if (combined.none { it.optString("dateKey") == todayKey }) {
                val yesterdayKey = ShipRepository.getVnDateKey(-1)
                for (formHtml in ShipRepository.submitFormCandidatesForDate(doc, baseUrl, todayKey, yesterdayKey)) {
                    if (!htmlConfirmsTargetDate(formHtml, todayKey)) continue
                    val subOutcome = parsePilotcoDocument(formHtml, todayKey, tomorrowKey, includeTomorrow = false, fallbackDefaultDate = todayKey)
                    val todayOnly = subOutcome.ships.filter { it.optString("dateKey") == todayKey }
                    if (todayOnly.isNotEmpty()) {
                        appendUnique(combined, seen, todayOnly)
                        break
                    }
                }
            }
        }

        // Only from 15:00 onwards: scan for Tomorrow (17/12) using ALL 4 HTTP strategies if not already on main page
        if (includeTomorrow && combined.none { it.optString("dateKey") == tomorrowKey }) {
            val doc = Jsoup.parse(baseHtml, baseUrl)
            val todaySigs = buildSignatures(combined.filter { it.optString("dateKey") == todayKey })
            var foundTomorrow = false

            // Strategy 1: HTML <form> submission (date inputs, <select> dropdowns, ASP.NET/POST/AJAX)
            for (formHtml in ShipRepository.submitFormCandidatesForDate(doc, baseUrl, tomorrowKey, todayKey)) {
                val tomShips = extractGenuineTomorrow(formHtml, baseHtml, todaySigs, todayKey, tomorrowKey)
                if (tomShips.isNotEmpty()) {
                    appendUnique(combined, seen, tomShips)
                    foundTomorrow = true
                    break
                }
            }

            // Strategy 2: Check iframes embedded on the Pilotco page
            if (!foundTomorrow) {
                for (iframe in doc.select("iframe[src]").take(2)) {
                    val src = iframe.absUrl("src").ifBlank {
                        runCatching { URI(baseUrl).resolve(iframe.attr("src")).toString() }.getOrDefault("")
                    }
                    if (!src.startsWith("http") || src == baseUrl) continue
                    val ifHtml = runCatching { downloadHtmlFresh(src) }.getOrNull() ?: continue
                    val directTom = extractGenuineTomorrow(ifHtml, baseHtml, todaySigs, todayKey, tomorrowKey)
                    if (directTom.isNotEmpty()) {
                        appendUnique(combined, seen, directTom)
                        foundTomorrow = true
                        break
                    }
                    val ifDoc = Jsoup.parse(ifHtml, src)
                    for (formHtml in ShipRepository.submitFormCandidatesForDate(ifDoc, src, tomorrowKey, todayKey)) {
                        val tomShips = extractGenuineTomorrow(formHtml, ifHtml, todaySigs, todayKey, tomorrowKey)
                        if (tomShips.isNotEmpty()) {
                            appendUnique(combined, seen, tomShips)
                            foundTomorrow = true
                            break
                        }
                    }
                    if (foundTomorrow) break
                }
            }

            // Strategy 3: Explicit <a href> link matching Tomorrow
            if (!foundTomorrow) {
                val tomLinks = findDateCandidateLinks(doc, baseUrl, tomorrowKey, includeRelativeWord = "ngày mai")
                for (u in tomLinks.take(2)) {
                    val subHtml = runCatching { downloadHtmlFresh(u) }.getOrNull() ?: continue
                    val tomShips = extractGenuineTomorrow(subHtml, baseHtml, todaySigs, todayKey, tomorrowKey)
                    if (tomShips.isNotEmpty()) {
                        appendUnique(combined, seen, tomShips)
                        foundTomorrow = true
                        break
                    }
                }
            }

            // Strategy 4: Query parameter probes (?date=, ?ngay=, ?day=)
            if (!foundTomorrow) {
                val baseHttp = baseUrl.toHttpUrlOrNull()
                if (baseHttp != null) {
                    val tomFull = ShipRepository.formatDateFull(tomorrowKey)
                    val tomDash = ShipRepository.formatDateDash(tomorrowKey)
                    val probes = listOf(
                        "date" to tomorrowKey,
                        "ngay" to tomFull,
                        "date" to tomFull,
                        "ngay" to tomorrowKey,
                        "day" to tomDash
                    )
                    for ((k, v) in probes) {
                        val probeUrl = baseHttp.newBuilder().setQueryParameter(k, v).build().toString()
                        if (probeUrl == baseUrl) continue
                        val subHtml = runCatching { downloadHtmlFresh(probeUrl) }.getOrNull() ?: continue
                        val tomShips = extractGenuineTomorrow(subHtml, baseHtml, todaySigs, todayKey, tomorrowKey)
                        if (tomShips.isNotEmpty()) {
                            appendUnique(combined, seen, tomShips)
                            break
                        }
                    }
                }
            }
        }

        val finalList = combined.filter { s ->
            val dk = s.optString("dateKey")
            dk >= todayKey && allowedDates.contains(dk)
        }

        val todayCnt = finalList.count { it.optString("dateKey") == todayKey }
        val tomCnt = finalList.count { it.optString("dateKey") == tomorrowKey }
        val keptStr = if (primaryOutcome.keptTableSummary.isEmpty()) "0" else primaryOutcome.keptTableSummary.joinToString(", ")
        val skipStr = if (primaryOutcome.skippedTableSummary.isEmpty()) "0" else primaryOutcome.skippedTableSummary.joinToString(", ")
        lastSyncReport = "Hôm nay: $todayCnt • Mai: $tomCnt | Giữ: [$keptStr] | Loại: [$skipStr]"

        return finalList
    }

    private fun extractGenuineTomorrow(
        candidateHtml: String,
        baseHtml: String,
        todaySigs: Set<String>,
        todayKey: String,
        tomorrowKey: String
    ): List<JSONObject> {
        if (candidateHtml.isBlank() || isSamePageText(baseHtml, candidateHtml)) return emptyList()
        if (!htmlConfirmsTargetDate(candidateHtml, tomorrowKey)) return emptyList()

        // Pass 1: Normal multi-day parse (respects explicit dates on every table; rejects 15/12 & 16/12!)
        val outcome1 = parsePilotcoDocument(candidateHtml, todayKey, tomorrowKey, includeTomorrow = true, fallbackDefaultDate = todayKey)
        var tomShips = outcome1.ships.filter { it.optString("dateKey") == tomorrowKey }

        // Pass 2: Dedicated Tomorrow response where tables don't repeat 17/12 in every table -> use fallbackDefaultDate = tomorrowKey
        if (tomShips.isEmpty()) {
            val outcome2 = parsePilotcoDocument(candidateHtml, todayKey, tomorrowKey, includeTomorrow = true, fallbackDefaultDate = tomorrowKey)
            tomShips = outcome2.ships.filter { it.optString("dateKey") == tomorrowKey }
        }
        if (tomShips.isEmpty()) return emptyList()

        if (todaySigs.isEmpty()) return tomShips
        val candSigs = buildSignatures(tomShips)
        val overlap = candSigs.count { todaySigs.contains(it) }
        val ratio = overlap.toDouble() / candSigs.size.coerceAtLeast(1).toDouble()
        return if (ratio < 0.72) tomShips else emptyList()
    }

    /**
     * Public entry point for MainActivity's on-demand WebView fallback (after 15:00 when HTTP returned 0 Tomorrow Pilotco ships).
     * Strictly rejects yesterday (< todayKey) and echoes of Today's Pilotco ships!
     */
    fun parseTomorrowFromWebHtml(
        html: String,
        todayKey: String,
        tomorrowKey: String,
        todayPilotcoSigs: Set<String>,
        allowFallbackToTomorrow: Boolean
    ): List<JSONObject> {
        if (html.isBlank()) return emptyList()
        val outcome1 = parsePilotcoDocument(html, todayKey, tomorrowKey, includeTomorrow = true, fallbackDefaultDate = todayKey)
        var tomShips = outcome1.ships.filter { it.optString("dateKey") == tomorrowKey }

        if (tomShips.isEmpty() && allowFallbackToTomorrow) {
            val outcome2 = parsePilotcoDocument(html, todayKey, tomorrowKey, includeTomorrow = true, fallbackDefaultDate = tomorrowKey)
            tomShips = outcome2.ships.filter { it.optString("dateKey") == tomorrowKey }
        }
        if (tomShips.isEmpty()) return emptyList()

        if (todayPilotcoSigs.isNotEmpty()) {
            val candSigs = buildSignatures(tomShips)
            val overlap = candSigs.count { todayPilotcoSigs.contains(it) }
            val ratio = overlap.toDouble() / candSigs.size.coerceAtLeast(1).toDouble()
            if (ratio >= 0.70) return emptyList()
        }

        lastSyncReport = "$lastSyncReport + WebMai(${tomShips.size})"
        return tomShips
    }

    private fun downloadHtmlFresh(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8")
            .build()

        ShipRepository.sharedClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val bodyStr = resp.body?.string() ?: ""
            return if (bodyStr.length > 3_500_000) bodyStr.substring(0, 3_500_000) else bodyStr
        }
    }

    private fun findDateCandidateLinks(
        doc: Document,
        baseUrl: String,
        targetDateKey: String,
        includeRelativeWord: String
    ): List<String> {
        val shortSlash = ShipRepository.formatDateShort(targetDateKey)
        val fullSlash = ShipRepository.formatDateFull(targetDateKey)
        val fullDash = ShipRepository.formatDateDash(targetDateKey)
        val out = LinkedHashSet<String>()

        for (a in doc.select("a[href]")) {
            val href = a.attr("href").trim()
            if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript", ignoreCase = true)) continue
            val t = a.text().lowercase(viLocale)
            if (t.contains(shortSlash) || t.contains(fullSlash) || t.contains(fullDash) ||
                t.contains(includeRelativeWord) || href.contains(targetDateKey) ||
                href.contains(fullSlash) || href.contains(fullDash)
            ) {
                val absUrl = a.absUrl("href").ifBlank { runCatching { URI(baseUrl).resolve(href).toString() }.getOrDefault("") }
                if (absUrl.startsWith("http") && absUrl != baseUrl) {
                    out.add(absUrl)
                }
            }
        }
        return out.toList()
    }

    private fun isSamePageText(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length > 500 && abs(a.length - b.length) <= 40) {
            return Jsoup.parse(a).text() == Jsoup.parse(b).text()
        }
        return false
    }

    private fun htmlConfirmsTargetDate(html: String, targetDateKey: String): Boolean {
        val doc = Jsoup.parse(html)
        val contextWindow = buildContextDateWindow()
        val body = doc.body() ?: return false
        for (el in body.select("h1, h2, h3, h4, h5, caption, strong, b, button, a, .title, .active, input[value], option[selected], td, th, p, span, font")) {
            if (el.select("table").any { it !== el }) continue
            val txt = when (el.tagName().lowercase(Locale.US)) {
                "input" -> el.attr("value").trim()
                "option" -> "${el.text()} ${el.attr("value")}".trim()
                else -> el.text().trim()
            }
            if (txt.length !in 4..240) continue
            val ds = extractDistinctDates(txt, contextWindow, allowShortSlash = true)
            if (ds.contains(targetDateKey)) return true
        }
        return false
    }

    // ==================== CORE ZERO-LEAK DOM WALKER & PARSER ====================

    private fun parsePilotcoDocument(
        html: String,
        todayKey: String,
        tomorrowKey: String,
        includeTomorrow: Boolean,
        fallbackDefaultDate: String = todayKey
    ): ParseOutcome {
        val doc = Jsoup.parse(html)
        val contextWindow = buildContextDateWindow()
        val rowWindow = buildRowDateWindow()
        val allowedDates = if (includeTomorrow) setOf(todayKey, tomorrowKey) else setOf(todayKey)

        val scannedTables = scanAllPilotcoTablesInOrder(doc, contextWindow)
        val singleDayPageDate = detectSinglePageDate(doc, contextWindow)

        val ships = mutableListOf<JSONObject>()
        val seenDedup = HashSet<String>()
        val keptSummary = mutableListOf<String>()
        val skippedSummary = mutableListOf<String>()

        val anyVisibleTable = scannedTables.any { !it.inHiddenPane }
        val completedTodayTypes = HashSet<String>()
        val completedTomorrowTypes = HashSet<String>()
        var seenPastDateTable = false
        var inConfirmedTomorrowSection = false
        var lastConfirmedTableDate: String? = null

        for (st in scannedTables) {
            val headerType = detectTypeFromTopRows(st.gridRows)
            val tableType = st.contextType ?: headerType
            val domRowDate = detectDominantRowDate(st.gridRows, contextWindow, tableType ?: "in")

            // Direct table-own signal (domRowDate / caption / tab pane) takes strict precedence over inherited runningDate!
            val strongOwnSignal = domRowDate ?: st.explicitDate
            // If we already entered Tomorrow via strongOwnSignal on Table 4 (Tàu vào 17/12), do NOT let stale runningDate (16/12) drag Table 5/6 back!
            val effectiveSignal = when {
                strongOwnSignal != null -> strongOwnSignal
                inConfirmedTomorrowSection && st.inheritedRunningDate == todayKey -> tomorrowKey
                else -> st.inheritedRunningDate
            }
            val typeTag = when (tableType) { "out" -> "Rời"; "move" -> "Dời"; "in" -> "Vào"; else -> "?" }

            // GATE 1: Hidden / inactive pane without confirmed allowed date -> DROP (only when visible tables exist!)
            if (anyVisibleTable && st.inHiddenPane && (effectiveSignal == null || !allowedDates.contains(effectiveSignal))) {
                skippedSummary.add("ẩn:$typeTag")
                continue
            }

            // GATE 2: Explicit past date (< todayKey, e.g. 15/12/2026) -> DROP ENTIRE TABLE!
            if (effectiveSignal != null && effectiveSignal < todayKey) {
                seenPastDateTable = true
                inConfirmedTomorrowSection = false
                lastConfirmedTableDate = effectiveSignal
                skippedSummary.add("${ShipRepository.formatDateShort(effectiveSignal)}:$typeTag")
                continue
            }

            // GATE 3: Explicit future date before 15:00 (or > tomorrow) -> DROP ENTIRE TABLE!
            if (effectiveSignal != null && !allowedDates.contains(effectiveSignal)) {
                inConfirmedTomorrowSection = false
                lastConfirmedTableDate = effectiveSignal
                skippedSummary.add("${ShipRepository.formatDateShort(effectiveSignal)}:$typeTag")
                continue
            }

            // GATE 4: Unlabeled table appearing AFTER a past-date table -> stays dropped until new >= today date!
            if (effectiveSignal == null && seenPastDateTable) {
                skippedSummary.add("cũ:$typeTag")
                continue
            }

            // Determine whether this table belongs to Tomorrow (`17/12`)
            val isTomorrowCandidate = includeTomorrow && (
                effectiveSignal == tomorrowKey ||
                    (effectiveSignal == null && inConfirmedTomorrowSection) ||
                    (effectiveSignal == null && lastConfirmedTableDate == null && fallbackDefaultDate == tomorrowKey)
                )

            // GATE 5: Prevent duplicate movement-type cycles from leaking Yesterday into Today or Tomorrow!
            if (isTomorrowCandidate) {
                if (tableType != null && completedTomorrowTypes.contains(tableType) && strongOwnSignal != tomorrowKey) {
                    seenPastDateTable = true
                    inConfirmedTomorrowSection = false
                    skippedSummary.add("lặpM:$typeTag")
                    continue
                }
            } else if (tableType != null && completedTodayTypes.contains(tableType)) {
                val hasDirectToday = (strongOwnSignal == todayKey)
                if (!hasDirectToday) {
                    seenPastDateTable = true
                    skippedSummary.add("lặp:$typeTag")
                    continue
                }
            }

            val tableDate = when {
                effectiveSignal != null -> effectiveSignal
                inConfirmedTomorrowSection && includeTomorrow -> tomorrowKey
                lastConfirmedTableDate != null -> lastConfirmedTableDate
                fallbackDefaultDate == tomorrowKey && includeTomorrow -> tomorrowKey
                singleDayPageDate != null -> singleDayPageDate
                else -> fallbackDefaultDate
            }

            if (effectiveSignal != null) {
                lastConfirmedTableDate = effectiveSignal
                seenPastDateTable = false
                inConfirmedTomorrowSection = (effectiveSignal == tomorrowKey && includeTomorrow)
            } else if (tableDate == tomorrowKey && includeTomorrow) {
                inConfirmedTomorrowSection = true
            }

            if (tableDate < todayKey || !allowedDates.contains(tableDate)) {
                if (tableDate < todayKey) seenPastDateTable = true
                skippedSummary.add("${ShipRepository.formatDateShort(tableDate)}:$typeTag")
                continue
            }

            val completedForThisDate = if (tableDate == tomorrowKey) completedTomorrowTypes else completedTodayTypes
            val parsedFromTable = parseSinglePilotcoTable(
                gridRows = st.gridRows,
                initialType = tableType,
                initialDate = tableDate,
                todayKey = todayKey,
                allowedDates = allowedDates,
                contextWindow = contextWindow,
                rowWindow = rowWindow,
                completedTodayTypes = completedForThisDate
            )

            var addedCount = 0
            for (item in parsedFromTable) {
                val dk = item.optString("dateKey")
                if (dk < todayKey || !allowedDates.contains(dk)) continue
                if (seenDedup.add(buildDedupKey(item))) {
                    ships.add(item)
                    addedCount++
                    if (dk == todayKey) {
                        completedTodayTypes.add(item.optString("type"))
                    } else if (dk == tomorrowKey) {
                        completedTomorrowTypes.add(item.optString("type"))
                    }
                }
            }

            if (addedCount > 0) {
                keptSummary.add("${ShipRepository.formatDateShort(tableDate)}:$typeTag($addedCount)")
            }
        }

        return ParseOutcome(ships, keptSummary, skippedSummary)
    }

    /**
     * Depth-first DOM traversal that NEVER misses ANY tag (`<td>`, `<th>`, `<font>`, `<button>`, `<h3>`, `<span>`, `<div>`, etc.)
     * and collects every ship data table alongside its exact owning date & hidden-pane state.
     */
    private fun scanAllPilotcoTablesInOrder(doc: Document, contextWindow: Set<String>): List<ScannedTable> {
        val paneDateMap = buildTabPaneDateMap(doc, contextWindow)
        val body = doc.body() ?: return emptyList()

        // Pre-mark all leaf ship data tables so we never treat rows inside them as outer date headings
        val leafShipTables = IdentityHashMap<Element, List<GridRow>>()
        for (tbl in doc.select("table")) {
            val hasNestedDataTable = tbl.select("table").any { inner ->
                inner !== tbl && runCatching { getDirectTableRows(inner).size >= 2 }.getOrDefault(false)
            }
            if (hasNestedDataTable) continue
            val rawRows = runCatching { getDirectTableRows(tbl) }.getOrDefault(emptyList())
            if (rawRows.size < 2) continue
            val grid = expandTableGrid(rawRows)
            if (grid.size < 2) continue
            if (looksLikeShipScheduleTable(grid)) {
                leafShipTables[tbl] = grid
            }
        }

        val scanned = mutableListOf<ScannedTable>()
        var runningDate: String? = null
        var runningType: String? = null

        fun walk(el: Element, insideDatedPaneDate: String?, insideHiddenPane: Boolean) {
            val tag = el.tagName().lowercase(Locale.US)
            if (tag == "script" || tag == "style" || tag == "noscript" || tag == "svg" || tag == "nav" || tag == "footer") {
                return
            }
            if (isSiteChromeOrTabBar(el, contextWindow)) {
                // Before skipping a tab bar, capture the active/selected tab's date if present!
                if (insideDatedPaneDate == null) {
                    extractActiveTabDate(el, contextWindow)?.let { activeDate ->
                        runningDate = activeDate
                    }
                }
                return
            }

            val paneDate = paneDateMap[el] ?: insideDatedPaneDate
            val hiddenNow = insideHiddenPane || isElementHiddenOrInactivePane(el)

            // Check element's own attributes (id / data-date / data-day / data-ngay) for a single date
            val attrDate = extractDateFromAttributes(el, contextWindow)
            val effectivePaneDate = paneDate ?: attrDate

            // Case 1: This element IS a leaf ship data table!
            val grid = leafShipTables[el]
            if (grid != null) {
                val captionDate = el.selectFirst("caption")?.text()?.let { resolveScheduleHeadingDate(it, contextWindow) }
                val bannerDate = detectTableBannerDate(grid, contextWindow)
                val explicitDate = captionDate ?: bannerDate ?: effectivePaneDate
                val inheritedDate = if (explicitDate == null) runningDate else null

                val capType = el.selectFirst("caption")?.text()?.let { detectMovementType(it) }
                val ctxType = capType ?: runningType

                scanned.add(
                    ScannedTable(
                        table = el,
                        gridRows = grid,
                        explicitDate = explicitDate,
                        inheritedRunningDate = inheritedDate,
                        inHiddenPane = hiddenNow,
                        contextType = ctxType
                    )
                )

                // If table had an explicit banner/caption date outside a tab pane, carry it forward to sibling tables!
                if (effectivePaneDate == null && (captionDate != null || bannerDate != null)) {
                    runningDate = captionDate ?: bannerDate
                }
                // Reset runningType after consuming it for this table so it doesn't mislabel the next table
                runningType = null
                return
            }

            // Case 2: Non-ship element (genuine schedule heading, 1-row banner <table>, <font>, <td>, <h1..h6>, etc.)
            val containsShipTable = el.select("table").any { it !== el && leafShipTables.containsKey(it) }
            if (!containsShipTable) {
                val rawText = when (tag) {
                    "input" -> el.attr("value").trim()
                    "select" -> el.selectFirst("option[selected]")?.text()?.trim().orEmpty()
                    else -> el.text().trim()
                }
                val lowRaw = rawText.lowercase(viLocale)
                val hasScheduleCue = lowRaw.contains("ngày") || lowRaw.contains("kế hoạch") ||
                    lowRaw.contains("điều động") || lowRaw.contains("lịch") ||
                    lowRaw.contains("tàu") || lowRaw.contains("hôm nay") ||
                    lowRaw.contains("hôm qua") || lowRaw.contains("ngày mai")

                // Skip multi-link nav/archive anchors, but ALLOW article/schedule title links (`<h2><a>Kế hoạch ... 17/12/2026</a></h2>`)!
                val isNavLink = if (tag == "a") {
                    val href = el.attr("href").trim()
                    val isExternalOrRoute = href.isNotBlank() && !href.startsWith("#") && !href.startsWith("javascript", ignoreCase = true)
                    val pTag = el.parent()?.tagName()?.lowercase(Locale.US).orEmpty()
                    val pCls = el.parent()?.className()?.lowercase(Locale.US).orEmpty()
                    val inHeadingWrapper = pTag.startsWith("h") || pCls.contains("title") || pCls.contains("header") || pCls.contains("heading")
                    val siblingLinks = el.parent()?.children()?.count { it.tagName().equals("a", ignoreCase = true) } ?: 0
                    isExternalOrRoute && (!inHeadingWrapper && (!hasScheduleCue || siblingLinks >= 2))
                } else {
                    false
                }

                if (!isNavLink && rawText.length in 4..260) {
                    val isScheduleContext = tag.startsWith("h") || tag == "caption" || tag == "strong" || tag == "b" ||
                        tag == "font" || tag == "th" || tag == "td" || tag == "p" || tag == "div" ||
                        tag == "span" || tag == "button" || tag == "header" || tag == "a"
                    val resolvedHeadingDate = resolveScheduleHeadingDate(
                        rawText,
                        contextWindow,
                        allowShortSlash = hasScheduleCue
                    )
                    if (isScheduleContext && resolvedHeadingDate != null && effectivePaneDate == null) {
                        val hasFullFourDigitYear = fullDateRegex.containsMatchIn(rawText) || isoDateRegex.containsMatchIn(rawText)
                        if (hasScheduleCue || (rawText.length <= 65 && hasFullFourDigitYear)) {
                            runningDate = resolvedHeadingDate
                        }
                    }
                    detectMovementType(rawText)?.let { mt ->
                        if (rawText.length <= 140) runningType = mt
                    }
                }
                if (el.children().isEmpty()) return
            } else {
                // Element wraps ship tables — still inspect its ownText() for a direct label before its children!
                val own = el.ownText().trim()
                if (own.length in 4..220) {
                    val foundOwnDate = resolveScheduleHeadingDate(own, contextWindow)
                    if (foundOwnDate != null && effectivePaneDate == null) {
                        runningDate = foundOwnDate
                    }
                    detectMovementType(own)?.let { runningType = it }
                }
            }

            for (child in el.children()) {
                walk(child, effectivePaneDate, hiddenNow)
            }
        }

        walk(body, insideDatedPaneDate = null, insideHiddenPane = false)
        return scanned
    }

    private fun parseSinglePilotcoTable(
        gridRows: List<GridRow>,
        initialType: String?,
        initialDate: String,
        todayKey: String,
        allowedDates: Set<String>,
        contextWindow: Set<String>,
        rowWindow: Set<String>,
        completedTodayTypes: Set<String>
    ): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        val yesterdayKey = ShipRepository.getVnDateKey(-1)

        var currentType = initialType
        var currentDate = initialDate
        var headers = listOf<String>()
        var lastRowWasHeader = false
        var skipSection = false
        var lastShip: JSONObject? = null
        var lastSttNum = 0
        var emittedInCurrentSection = 0
        val completedInThisTable = HashSet<String>(completedTodayTypes)

        for ((idx, gridRow) in gridRows.withIndex()) {
            val rawCells = gridRow.cells
            val nonEmpty = rawCells.filter { it.isNotBlank() }
            if (nonEmpty.isEmpty()) continue

            val distinctNonEmpty = nonEmpty.distinct()
            val rowJoined = distinctNonEmpty.joinToString(" ").lowercase(viLocale)

            // 1. Section / Date divider row (narrow OR full-width colspan)
            if ((gridRow.physicalCellCount <= 2 || distinctNonEmpty.size <= 2) && gridRow.carriedCols.isEmpty()) {
                detectMovementType(rowJoined)?.let { newType ->
                    if (newType != currentType) {
                        val prevType = currentType
                        if (emittedInCurrentSection > 0 && prevType != null && currentDate == initialDate) {
                            completedInThisTable.add(prevType)
                        }
                        currentType = newType
                        lastShip = null
                        lastSttNum = 0
                        emittedInCurrentSection = 0
                        skipSection = false
                    }
                }
                singleDateOrNull(rowJoined, contextWindow)?.let { dk ->
                    currentDate = dk
                    lastShip = null
                    lastSttNum = 0
                    emittedInCurrentSection = 0
                    skipSection = (dk < todayKey || !allowedDates.contains(dk))
                }
                lastRowWasHeader = false
                continue
            }

            // 2. Table header / repeated sub-header row
            val isHeader = gridRow.carriedCols.isEmpty() && (
                idx == 0 ||
                    gridRow.thCount >= 2 ||
                    rowJoined.contains("tên tàu") ||
                    rowJoined.contains("tàu vào cảng") ||
                    rowJoined.contains("tàu rời cảng") ||
                    rowJoined.contains("tàu dời") ||
                    rowJoined.contains("tàu di chuyển") ||
                    (rowJoined.contains("grt") && (rowJoined.contains("cầu bến") || rowJoined.contains("dài") || rowJoined.contains("m'n"))) ||
                    (lastRowWasHeader && (rowJoined.contains("giờ") || rowJoined.contains("t.g") || rowJoined.contains("dài") || rowJoined.contains("m'n")))
                )

            if (isHeader) {
                val hdrDate = singleDateOrNull(rowJoined, contextWindow)
                val hdrType = detectMovementType(rowJoined)

                if (hdrDate != null) {
                    currentDate = hdrDate
                    skipSection = (hdrDate < todayKey || !allowedDates.contains(hdrDate))
                    lastSttNum = 0
                    emittedInCurrentSection = 0
                }
                if (hdrType != null) {
                    val prevType = currentType
                    if (emittedInCurrentSection > 0 && prevType != null && currentDate == initialDate) {
                        completedInThisTable.add(prevType)
                    }
                    // Repeated header of an ALREADY completed Today movement type without an explicit new allowed date -> SKIP!
                    if (hdrDate == null && completedInThisTable.contains(hdrType)) {
                        skipSection = true
                    } else if (hdrDate == null && currentDate >= todayKey) {
                        skipSection = false
                    }
                    currentType = hdrType
                    lastShip = null
                    lastSttNum = 0
                    emittedInCurrentSection = 0
                }

                headers = if (lastRowWasHeader && rawCells.size < headers.size) {
                    mergeSubHeaders(headers, rawCells)
                } else {
                    rawCells
                }
                if (isNonShipRosterHeader(headers)) {
                    skipSection = true
                }
                lastRowWasHeader = true
                continue
            }
            lastRowWasHeader = false

            if (skipSection || currentDate < todayKey || !allowedDates.contains(currentDate)) continue
            if (rawCells.size < 3) continue

            val hasSttFirst = rawCells[0].trim().matches(Regex("^\\d+\\.?$"))
            val alignedHeaders = if (hasSttFirst && headers.size == rawCells.size - 1) {
                listOf("STT") + headers
            } else {
                headers
            }

            val nameColIdx = findColIdx(
                alignedHeaders,
                listOf("tên tàu", "tàu vào", "tàu rời", "tàu dời", "vessel", "ship", "tàu"),
                exclude = listOf("loại", "quốc", "cờ", "hô hiệu", "chủ", "đại lý", "hoa tiêu")
            )

            // Continuation row via rowspan or blank ship name
            val isCarriedName = nameColIdx >= 0 && gridRow.carriedCols.contains(nameColIdx)
            val isBlankName = nameColIdx >= 0 && (nameColIdx >= rawCells.size || rawCells[nameColIdx].isBlank())
            val isNarrowSubRow = alignedHeaders.size >= 6 && gridRow.physicalCellCount <= 4 && gridRow.carriedCols.isEmpty()
            if (isCarriedName || isBlankName || isNarrowSubRow) {
                val parent = lastShip
                if (parent != null) {
                    mergeContinuationRow(parent, alignedHeaders, rawCells, gridRow.carriedCols, rowWindow)
                }
                continue
            }

            val effNameIdx = when {
                nameColIdx in rawCells.indices -> nameColIdx
                hasSttFirst && rawCells.size > 1 -> 1
                else -> 0
            }
            val cleanName = ShipRepository.cleanShipName(rawCells[effNameIdx])
            val lowName = cleanName.lowercase(viLocale).trim()
            if (cleanName.length < 2 || ParserConfig.current.skipShipNames.any { lowName == it } || cleanName.matches(Regex("^\\d+$"))) {
                continue
            }

            // STRICT VESSEL DIMENSION CHECK (LOA / M'n / DWT / GRT): eliminates 100% of pilot names!
            val dims = extractVesselDims(alignedHeaders, rawCells)
            if (!dims.hasAny) {
                val parent = lastShip
                if (parent != null) {
                    mergeContinuationRow(parent, alignedHeaders, rawCells, gridRow.carriedCols, rowWindow)
                }
                continue
            }

            // Reject if name equals pilot column
            val pilotIdx = findColIdx(alignedHeaders, listOf("hoa tiêu", "pilot"))
            val pilotVal = if (pilotIdx in rawCells.indices) ShipRepository.cleanShipName(rawCells[pilotIdx]) else ""
            if (pilotVal.isNotBlank() && pilotVal == cleanName && effNameIdx != pilotIdx) continue

            // Mid-table STT (`N.`) reset protection: if numbering jumps back to 1 after >= 2 ships in same section
            val rowStt = rawCells[0].trim().removeSuffix(".").toIntOrNull()
            if (rowStt != null && rowStt == 1 && lastSttNum >= 2 && currentDate == initialDate) {
                currentDate = yesterdayKey
                skipSection = true
                continue
            }
            if (rowStt != null && rowStt > 0) {
                lastSttNum = rowStt
            }

            // Explicit per-row date check across all cells (if row mentions yesterday 15/12 -> DROP immediately!)
            val rowDate = extractRowDate(alignedHeaders, rawCells, rowWindow)
            if (rowDate != null && (rowDate < todayKey || !allowedDates.contains(rowDate))) {
                continue
            }
            val finalDateKey = rowDate ?: currentDate
            if (finalDateKey < todayKey || !allowedDates.contains(finalDateKey)) continue

            val routeExcludes = listOf("ngày", "ngay", "giờ", "gio", "thời gian", "t.g", "tg", "t/g", "eta", "etd", "pob", "date", "time", "tên tàu", "tàu vào", "tàu rời", "tàu dời", "hoa tiêu")
            val fromP = pickPlace(alignedHeaders, rawCells, listOf("từ cầu", "từ bến", "từ vị trí", "từ", "from"), routeExcludes)
                ?: pickPlace(alignedHeaders, rawCells, listOf("cầu bến", "vị trí", "cầu", "bến"), routeExcludes)
            val toP = pickPlace(alignedHeaders, rawCells, listOf("đến cầu", "đến bến", "đến vị trí", "vào cầu", "đến", "tới", "to"), routeExcludes)
            val route = listOfNotNull(fromP, toP).distinct().joinToString(" → ")

            if (route.isBlank() && looksLikePilotName(cleanName)) continue

            val finalType = currentType ?: detectMovementType(alignedHeaders.joinToString(" ")) ?: "in"
            val timeInfo = extractRowTime(alignedHeaders, rawCells, gridRow.struckCols)
            val sortMin = extractSortMinutes(timeInfo.time)

            val notesText = listOfNotNull(
                pickCell(alignedHeaders, rawCells, listOf("ghi chú", "trạng thái", "tình trạng", "note", "remark")),
                rowJoined
            ).joinToString(" ").lowercase(viLocale)

            val rules = ParserConfig.current
            val isCancelled = gridRow.rowStruck ||
                gridRow.struckCols.contains(effNameIdx) ||
                rules.cancelKeywords.any { notesText.contains(it) }
            val rawNoteCell = pickCell(alignedHeaders, rawCells, listOf("ghi chú", "trạng thái", "tình trạng", "note", "remark")) ?: ""
            val noteHasReschedKw = rules.rescheduleKeywords.any { notesText.contains(it) }
            var finalTimeStr = timeInfo.time
            var finalOldTimeStr = timeInfo.oldTime
            var finalOldDateStr = timeInfo.oldDateKey
            var finalNewDateStr = timeInfo.newDateKey
            var isRescheduled = !isCancelled && (timeInfo.rescheduled || noteHasReschedKw)

            // If Ghi chú mentions a reschedule keyword + a new HH:mm time, extract before -> after automatically!
            if (isRescheduled && finalOldTimeStr.isBlank() && rawNoteCell.isNotBlank()) {
                val noteTimeMatches = timeRegex.findAll(rawNoteCell)
                    .map { "${it.groupValues[1].padStart(2, '0')}:${it.groupValues[2]}" }
                    .toList()
                val noteNewTime = noteTimeMatches.lastOrNull()
                if (noteNewTime != null && finalTimeStr.isNotBlank() && noteNewTime != finalTimeStr) {
                    finalOldTimeStr = finalTimeStr
                    finalTimeStr = noteNewTime
                    val span = ShipRepository.resolveRescheduleDates(finalDateKey, finalOldTimeStr, finalTimeStr)
                    finalOldDateStr = span.oldDateKey
                    finalNewDateStr = span.newDateKey
                }
            }
            val finalSortMin = extractSortMinutes(finalTimeStr)

            val specParts = mutableListOf<String>()
            if (dims.loa.isNotEmpty()) specParts.add("Dài: ${dims.loa}")
            if (dims.draft.isNotEmpty()) specParts.add("Mớn: ${dims.draft}")
            if (dims.dwt.isNotEmpty()) specParts.add("DWT: ${dims.dwt}")
            if (dims.grt.isNotEmpty()) specParts.add("GRT: ${dims.grt}")

            val detailMap = JSONObject()
            for (i in rawCells.indices) {
                val key = if (i < alignedHeaders.size && alignedHeaders[i].isNotBlank()) alignedHeaders[i] else "Cột ${i + 1}"
                if (rawCells[i].isNotBlank()) detailMap.put(key, rawCells[i])
            }

            val item = JSONObject().apply {
                put("source", SOURCE_NAME)
                put("fromCangVu", false)
                put("fromPilotco", true)
                put("canonKey", ShipRepository.canonicalShipKey(cleanName))
                put("dateKey", finalDateKey)
                put("dateDisplay", ShipRepository.formatDateFull(finalDateKey))
                put("hasExplicitRowDate", rowDate != null)
                put("type", finalType)
                put("typeExplicit", currentType != null)
                put("name", cleanName)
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
                put("spec", specParts.joinToString(" • "))
                put("details", detailMap)
            }

            out.add(item)
            lastShip = item
            emittedInCurrentSection++
        }

        // Post-filter in case a continuation row revealed a past date on its parent ship
        return out.filter { s ->
            val dk = s.optString("dateKey")
            dk >= todayKey && allowedDates.contains(dk)
        }
    }

    // ==================== HELPER UTILITIES ====================

    private fun buildContextDateWindow(): Set<String> {
        val set = HashSet<String>()
        for (offset in -30..3) set.add(ShipRepository.getVnDateKey(offset))
        return set
    }

    private fun buildRowDateWindow(): Set<String> {
        val set = HashSet<String>()
        for (offset in -10..2) set.add(ShipRepository.getVnDateKey(offset))
        return set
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
            String.format(
                Locale.US,
                "%04d-%02d-%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH)
            )
        }.getOrNull()
    }

    private fun inferYear(month: Int): Int {
        val cal = Calendar.getInstance(vnTz)
        val curY = cal.get(Calendar.YEAR)
        val curM = cal.get(Calendar.MONTH) + 1
        return when {
            curM == 12 && month == 1 -> curY + 1
            curM == 1 && month == 12 -> curY - 1
            else -> curY
        }
    }

    private fun extractDistinctDates(
        rawText: String?,
        validWindow: Set<String>,
        allowShortSlash: Boolean = true,
        allowCompactDigits: Boolean = false
    ): Set<String> {
        if (rawText.isNullOrBlank()) return emptySet()
        val cleaned = updateClauseRegex.replace(rawText, " ").trim()
        if (cleaned.isEmpty()) return emptySet()
        val found = LinkedHashSet<String>()

        for (m in isoDateRegex.findAll(cleaned)) {
            val y = m.groupValues[1].toIntOrNull() ?: continue
            val mo = m.groupValues[2].toIntOrNull() ?: continue
            val d = m.groupValues[3].toIntOrNull() ?: continue
            toDateKey(y, mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
        }
        for (m in fullDateRegex.findAll(cleaned)) {
            val d = m.groupValues[1].toIntOrNull() ?: continue
            val mo = m.groupValues[2].toIntOrNull() ?: continue
            val yRaw = m.groupValues[3].toIntOrNull() ?: continue
            val y = if (yRaw < 100) yRaw + 2000 else yRaw
            toDateKey(y, mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
        }
        for (m in vnTextDateRegex.findAll(cleaned)) {
            val d = m.groupValues[1].toIntOrNull() ?: continue
            val mo = m.groupValues[2].toIntOrNull() ?: continue
            if (d !in 1..31 || mo !in 1..12) continue
            val y = m.groupValues[3].toIntOrNull() ?: inferYear(mo)
            toDateKey(y, mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
        }
        if (allowCompactDigits && found.isEmpty()) {
            for (m in compactIsoRegex.findAll(cleaned)) {
                val y = m.groupValues[1].toIntOrNull() ?: continue
                val mo = m.groupValues[2].toIntOrNull() ?: continue
                val d = m.groupValues[3].toIntOrNull() ?: continue
                toDateKey(y, mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
            }
            for (m in compactDmyRegex.findAll(cleaned)) {
                val d = m.groupValues[1].toIntOrNull() ?: continue
                val mo = m.groupValues[2].toIntOrNull() ?: continue
                val y = m.groupValues[3].toIntOrNull() ?: continue
                toDateKey(y, mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
            }
        }
        if (allowShortSlash && found.isEmpty()) {
            val low = cleaned.lowercase(viLocale)
            val dateCue = low.contains("ngày") || low.contains("kế hoạch") || low.contains("lịch") ||
                low.contains("điều động") || low.contains("tàu") || pureShortDateRegex.matches(cleaned) || cleaned.length <= 24
            if (dateCue) {
                for (m in shortSlashRegex.findAll(cleaned)) {
                    val d = m.groupValues[1].toIntOrNull() ?: continue
                    val mo = m.groupValues[2].toIntOrNull() ?: continue
                    if (d !in 1..31 || mo !in 1..12) continue
                    toDateKey(inferYear(mo), mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
                }
                if (found.isEmpty()) {
                    for (m in shortDashRegex.findAll(cleaned)) {
                        val d = m.groupValues[1].toIntOrNull() ?: continue
                        val mo = m.groupValues[2].toIntOrNull() ?: continue
                        if (d !in 1..31 || mo !in 1..12) continue
                        toDateKey(inferYear(mo), mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
                    }
                }
                if (found.isEmpty()) {
                    for (m in shortDotRegex.findAll(cleaned)) {
                        val d = m.groupValues[1].toIntOrNull() ?: continue
                        val mo = m.groupValues[2].toIntOrNull() ?: continue
                        if (d !in 1..31 || mo !in 1..12) continue
                        toDateKey(inferYear(mo), mo, d)?.takeIf { validWindow.contains(it) }?.let { found.add(it) }
                    }
                }
            }
        }
        if (found.isEmpty()) {
            val low = cleaned.lowercase(viLocale)
            if (low.contains("ngày mai") || low.contains("hôm sau")) found.add(ShipRepository.getVnDateKey(1))
            if (low.contains("hôm nay")) found.add(ShipRepository.getVnDateKey(0))
            if (low.contains("hôm qua")) found.add(ShipRepository.getVnDateKey(-1))
        }
        return found
    }

    private fun singleDateOrNull(rawText: String?, validWindow: Set<String>, allowCompactDigits: Boolean = false): String? {
        val ds = extractDistinctDates(rawText, validWindow, allowShortSlash = true, allowCompactDigits = allowCompactDigits)
        return if (ds.size == 1) ds.first() else null
    }

    /**
     * Resolves a schedule heading's target date:
     * - Single date (e.g. "Kế hoạch ngày 17/12/2026") -> returns "2026-12-17".
     * - Consecutive 2-day shift span (e.g. "Từ 17h00 ngày 16/12/2026 đến 17h00 ngày 17/12/2026") -> returns the primary target day "2026-12-17"!
     * - Multi-day navigation bars (>= 3 dates or non-consecutive dates) -> returns null.
     */
    private fun resolveScheduleHeadingDate(
        rawText: String?,
        validWindow: Set<String>,
        allowShortSlash: Boolean = true
    ): String? {
        if (rawText.isNullOrBlank()) return null
        val ds = extractDistinctDates(rawText, validWindow, allowShortSlash = allowShortSlash, allowCompactDigits = false)
        if (ds.size == 1) return ds.first()
        if (ds.size == 2) {
            val low = rawText.lowercase(viLocale)
            val hasSpanCue = low.contains("kế hoạch") || low.contains("điều động") || low.contains("lịch") ||
                low.contains("từ") || low.contains("đến") || low.contains("đêm") || low.contains("ngày")
            if (hasSpanCue) {
                val sorted = ds.sorted()
                val d1 = sorted[0]
                val d2 = sorted[1]
                if (ShipRepository.addDaysToDateKey(d1, 1) == d2) {
                    return d2
                }
            }
        }
        return null
    }

    private fun extractActiveTabDate(tabBarEl: Element, contextWindow: Set<String>): String? {
        for (item in tabBarEl.select(".active, .current, .selected, [aria-selected=true]")) {
            val ds = extractDistinctDates(item.text(), contextWindow, allowShortSlash = true)
            if (ds.size == 1) return ds.first()
        }
        return null
    }

    private fun extractDateFromAttributes(el: Element, contextWindow: Set<String>): String? {
        val attrs = listOf(
            el.attr("data-date"),
            el.attr("data-day"),
            el.attr("data-ngay"),
            el.attr("aria-label"),
            el.id()
        )
        for (a in attrs) {
            if (a.isBlank()) continue
            // Strictly require FULL 4-digit year (e.g. 2026-12-16, 16/12/2026, 20261216) so CSS IDs like "col-12-12" NEVER match!
            val ds = extractDistinctDates(a, contextWindow, allowShortSlash = false, allowCompactDigits = true)
            if (ds.size == 1) return ds.first()
        }
        return null
    }

    private fun detectSinglePageDate(doc: Document, contextWindow: Set<String>): String? {
        val body = doc.body() ?: return null
        val allDates = LinkedHashSet<String>()
        for (el in body.select("h1, h2, h3, h4, h5, caption, strong, b, font, p, span, td, th, div, a, .title, .page-title, .active, input[value], option[selected]")) {
            if (el.select("table").any { it !== el }) continue
            val tag = el.tagName().lowercase(Locale.US)
            if (tag == "a" && !el.hasClass("active") && !el.hasClass("current")) {
                val pTag = el.parent()?.tagName()?.lowercase(Locale.US).orEmpty()
                val lowT = el.text().lowercase(viLocale)
                if (!pTag.startsWith("h") && !lowT.contains("kế hoạch") && !lowT.contains("điều động")) continue
            }
            val t = if (tag == "input") el.attr("value").trim() else el.text().trim()
            if (t.length !in 4..220) continue
            val low = t.lowercase(viLocale)
            val hasCue = low.contains("ngày") || low.contains("kế hoạch") || low.contains("điều động") ||
                low.contains("lịch") || el.hasClass("active") || tag.startsWith("h") || tag == "caption" || tag == "strong" || tag == "b"
            if (!hasCue && !fullDateRegex.containsMatchIn(t) && !isoDateRegex.containsMatchIn(t)) continue
            resolveScheduleHeadingDate(t, contextWindow, allowShortSlash = hasCue)?.let { allDates.add(it) }
        }
        return if (allDates.size == 1) allDates.first() else null
    }

    private fun isMultiDateSwitcherBar(el: Element, contextWindow: Set<String>): Boolean {
        if (el.select("table").any { it !== el }) return false
        val ch = el.children()
        if (ch.size !in 2..12) return false
        val allCompact = ch.all { c ->
            val t = c.tagName().lowercase(Locale.US)
            (t == "a" || t == "li" || t == "button" || t == "span" || t == "div") && c.text().trim().length <= 80
        }
        if (!allCompact) return false
        val distinctDates = HashSet<String>()
        for (c in ch) {
            val ds = extractDistinctDates(c.text(), contextWindow, allowShortSlash = true)
            if (ds.size == 1) distinctDates.add(ds.first())
        }
        return distinctDates.size >= 2
    }

    private fun isSiteChromeOrTabBar(el: Element, contextWindow: Set<String>): Boolean {
        val tag = el.tagName().lowercase(Locale.US)
        val cls = " ${el.className().lowercase(Locale.US)} "
        val idLow = el.id().lowercase(Locale.US)
        val role = el.attr("role").lowercase(Locale.US)
        if (tag == "aside") return true
        if (tag == "header") {
            val pTag = el.parent()?.tagName()?.lowercase(Locale.US).orEmpty()
            if (pTag == "body" || cls.contains(" site-header ") || cls.contains(" main-header ") || cls.contains(" top-header ")) {
                return true
            }
        }
        if (role == "tablist" || role == "navigation" ||
            cls.contains(" nav-tabs ") || cls.contains(" nav-pills ") ||
            cls.contains(" tab-nav ") || cls.contains(" tablist ") ||
            cls.contains(" navbar ") || cls.contains(" pagination ") ||
            cls.contains(" breadcrumb ") || cls.contains(" sidebar ") ||
            cls.contains(" widget ") || cls.contains(" menu ") ||
            idLow.contains("sidebar") || idLow.contains("menu")
        ) {
            return true
        }
        return isMultiDateSwitcherBar(el, contextWindow)
    }

    private fun isElementHiddenOrInactivePane(el: Element): Boolean {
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

    private fun buildTabPaneDateMap(doc: Document, contextWindow: Set<String>): IdentityHashMap<Element, String> {
        val map = IdentityHashMap<Element, String>()
        for (el in doc.select("[id], [aria-labelledby]")) {
            val id = el.id().trim()
            if (id.isNotEmpty() && safeIdRegex.matches(id)) {
                val links = runCatching {
                    doc.select(
                        "a[href=\"#$id\"], [data-target=\"#$id\"], [data-bs-target=\"#$id\"], " +
                            "[aria-controls=\"$id\"], [data-tab=\"$id\"], [data-tab=\"#$id\"], " +
                            "[onclick*=\"'$id'\"], [onclick*=\"\"$id\"\"]"
                    )
                }.getOrNull()
                if (links != null && links.isNotEmpty()) {
                    val txt = links.map { it.text().trim() }.filter { it.isNotEmpty() }.joinToString(" ")
                    val foundDate = singleDateOrNull(txt, contextWindow)
                    if (foundDate != null) {
                        map[el] = foundDate
                        continue
                    }
                }
            }
            val lb = el.attr("aria-labelledby").trim()
            if (lb.isNotEmpty() && safeIdRegex.matches(lb)) {
                doc.getElementById(lb)?.let { labelEl ->
                    singleDateOrNull(labelEl.text(), contextWindow)?.let { map[el] = it }
                }
            }
        }

        // Structural ordinal tab matching (independent of CSS class names)
        val body = doc.body() ?: return map
        for (container in body.select("ul, ol, div, nav, section")) {
            if (container.selectFirst("table") != null) continue
            val children = container.children()
            if (children.size !in 2..10) continue
            val allTriggers = children.all { ch ->
                val t = ch.tagName().lowercase(Locale.US)
                (t == "li" || t == "a" || t == "button" || t == "div" || t == "span") && ch.text().trim().length <= 80
            }
            if (!allTriggers) continue
            val trigDates = children.map { ch -> singleDateOrNull(ch.text(), contextWindow) }
            if (trigDates.filterNotNull().toSet().size < 2) continue

            var anchor: Element? = container
            var paneContainer: Element? = null
            for (up in 0 until 3) {
                val curAnchor = anchor ?: break
                var sib = curAnchor.nextElementSibling()
                var step = 0
                while (sib != null && step < 4) {
                    val curSib = sib
                    val cls = curSib.className().lowercase(Locale.US)
                    val childPanes = curSib.children().filter { ch ->
                        val t = ch.tagName().lowercase(Locale.US)
                        (t == "div" || t == "section" || t == "article") && ch.selectFirst("table") != null
                    }
                    if (cls.contains("tab-content") || cls.contains("tab-panel") || childPanes.size == children.size) {
                        paneContainer = curSib
                        break
                    }
                    sib = curSib.nextElementSibling()
                    step++
                }
                if (paneContainer != null) break
                anchor = curAnchor.parent()
            }
            if (paneContainer != null) {
                val panes = paneContainer.children().filter { ch ->
                    val t = ch.tagName().lowercase(Locale.US)
                    t == "div" || t == "section" || t == "article"
                }
                val count = minOf(panes.size, trigDates.size)
                for (k in 0 until count) {
                    val dk = trigDates[k]
                    if (dk != null && !map.containsKey(panes[k])) {
                        map[panes[k]] = dk
                    }
                }
            }
        }
        return map
    }

    private fun looksLikeShipScheduleTable(gridRows: List<GridRow>): Boolean {
        val lim = minOf(4, gridRows.size)
        for (i in 0 until lim) {
            val joined = gridRows[i].cells.joinToString(" ").lowercase(viLocale)
            if (joined.contains("tên tàu") || joined.contains("tàu vào") ||
                joined.contains("tàu rời") || joined.contains("tàu dời") ||
                joined.contains("grt") || joined.contains("dwt") ||
                (joined.contains("dài") && (joined.contains("m'n") || joined.contains("mớn") || joined.contains("cầu bến")))
            ) {
                return true
            }
        }
        return false
    }

    private fun isNonShipRosterHeader(headers: List<String>): Boolean {
        val joined = headers.joinToString(" ").lowercase(viLocale)
        val hasShip = joined.contains("tên tàu") || joined.contains("tàu vào") || joined.contains("tàu rời") ||
            joined.contains("tàu dời") || joined.contains("grt") || joined.contains("dwt") ||
            joined.contains("dài") || joined.contains("m'n") || joined.contains("mớn") || joined.contains("cầu bến")
        val hasRoster = joined.contains("hoa tiêu") || joined.contains("trực") || joined.contains("dự bị")
        return hasRoster && !hasShip
    }

    private fun detectMovementType(text: String): String? {
        val t = text.lowercase(viLocale)
        val rules = ParserConfig.current
        val hasOut = rules.outKeywords.any { t.contains(it) }
        val hasMove = rules.moveKeywords.any { t.contains(it) }
        val hasIn = rules.inKeywords.any { t.contains(it) }
        val count = (if (hasIn) 1 else 0) + (if (hasOut) 1 else 0) + (if (hasMove) 1 else 0)
        if (count != 1) return null
        return when {
            hasOut -> "out"
            hasMove -> "move"
            else -> "in"
        }
    }

    private fun detectTypeFromTopRows(gridRows: List<GridRow>): String? {
        val lim = minOf(3, gridRows.size)
        for (i in 0 until lim) {
            val joined = gridRows[i].cells.filter { it.isNotBlank() }.distinct().joinToString(" ")
            detectMovementType(joined)?.let { return it }
        }
        return null
    }

    private fun detectTableBannerDate(gridRows: List<GridRow>, contextWindow: Set<String>): String? {
        val lim = minOf(2, gridRows.size)
        for (i in 0 until lim) {
            val row = gridRows[i]
            val distinct = row.cells.filter { it.isNotBlank() }.distinct()
            if (distinct.isEmpty()) continue
            val joined = distinct.joinToString(" ")
            if (joined.length in 5..220 && (row.physicalCellCount <= 3 || distinct.size <= 3 || row.thCount >= 1)) {
                resolveScheduleHeadingDate(joined, contextWindow)?.let { return it }
            }
        }
        return null
    }

    private fun detectDominantRowDate(gridRows: List<GridRow>, contextWindow: Set<String>, moveType: String): String? {
        var headers = listOf<String>()
        var lastWasHeader = false
        val counts = HashMap<String, Int>()
        var total = 0

        for ((idx, row) in gridRows.withIndex()) {
            val nonEmpty = row.cells.filter { it.isNotBlank() }
            if (nonEmpty.isEmpty()) continue
            val distinct = nonEmpty.distinct()
            val joined = distinct.joinToString(" ").lowercase(viLocale)
            if ((row.physicalCellCount <= 2 || distinct.size <= 2) && row.carriedCols.isEmpty()) {
                lastWasHeader = false
                continue
            }
            val isHdr = row.carriedCols.isEmpty() && (
                idx == 0 || row.thCount >= 2 || joined.contains("tên tàu") ||
                    joined.contains("tàu vào cảng") || joined.contains("tàu rời cảng") || joined.contains("tàu dời") ||
                    (joined.contains("grt") && (joined.contains("cầu bến") || joined.contains("dài")))
                )
            if (isHdr) {
                headers = if (lastWasHeader && row.cells.size < headers.size) mergeSubHeaders(headers, row.cells) else row.cells
                lastWasHeader = true
                continue
            }
            lastWasHeader = false
            if (row.cells.size < 3) continue
            val hasStt = row.cells[0].trim().matches(Regex("^\\d+\\.?$"))
            val aligned = if (hasStt && headers.size == row.cells.size - 1) listOf("STT") + headers else headers
            val rd = extractRowDate(aligned, row.cells, contextWindow)
            if (rd != null) {
                counts[rd] = (counts[rd] ?: 0) + 1
                total++
            }
        }
        if (total == 0) return null
        var bestD: String? = null
        var bestC = 0
        for ((d, c) in counts) {
            if (c > bestC) {
                bestC = c
                bestD = d
            }
        }
        return if (bestD != null && bestC.toDouble() / total.toDouble() >= 0.60) bestD else null
    }

    private fun extractRowDate(headers: List<String>, cells: List<String>, window: Set<String>): String? {
        val ignored = listOf("cập nhật", "ngày lập", "ngày đăng", "ngày tạo")
        val skipCols = listOf("tên tàu", "tàu vào", "tàu rời", "tàu dời", "cầu bến", "vị trí", "hàng hóa", "đại lý", "hô hiệu", "dài", "m'n", "mớn", "dwt", "grt")

        // Pass 1: Explicit date/time columns
        for (i in headers.indices) {
            if (i >= cells.size) break
            val h = headers[i].lowercase(viLocale)
            val c = cells[i].trim()
            if (c.isBlank() || ignored.any { h.contains(it) }) continue
            if (h.contains("ngày") || h.contains("ngay") || h.contains("date") || h.contains("t.g") || h.contains("giờ") || h.contains("eta") || h.contains("etd")) {
                singleDateOrNull(c, window)?.let { return it }
            }
        }
        // Pass 2: Any non-spec cell containing a date (full or short with date/time cue)
        for (i in cells.indices) {
            val h = if (i < headers.size) headers[i].lowercase(viLocale) else ""
            val c = cells[i].trim()
            if (c.isBlank() || ignored.any { h.contains(it) } || skipCols.any { h.contains(it) }) continue
            val dsFull = extractDistinctDates(c, window, allowShortSlash = false)
            if (dsFull.size == 1) return dsFull.first()
            val hasTime = timeRegex.containsMatchIn(c) || fourDigitTimeRegex.containsMatchIn(c)
            if (pureShortDateRegex.matches(c) || hasTime || c.lowercase(viLocale).contains("ngày") || shortSlashRegex.containsMatchIn(c)) {
                singleDateOrNull(c, window)?.let { return it }
            }
        }
        return null
    }

    private fun mergeContinuationRow(
        parent: JSONObject,
        alignedHeaders: List<String>,
        rawCells: List<String>,
        carriedCols: Set<Int>,
        rowWindow: Set<String>
    ) {
        if (!parent.optBoolean("hasExplicitRowDate", false)) {
            extractRowDate(alignedHeaders, rawCells, rowWindow)?.let { dk ->
                parent.put("dateKey", dk)
                parent.put("dateDisplay", ShipRepository.formatDateFull(dk))
                parent.put("hasExplicitRowDate", true)
            }
        }
        val existingTime = parent.optString("time").trim()
        if (existingTime.isBlank() || existingTime == "00:00") {
            val subTime = extractRowTime(alignedHeaders, rawCells, emptySet())
            if (subTime.time.isNotBlank() && subTime.time != "00:00") {
                parent.put("time", subTime.time)
                parent.put("sortMinutes", extractSortMinutes(subTime.time))
                if (subTime.rescheduled) {
                    parent.put("isRescheduled", true)
                    if (subTime.oldTime.isNotBlank()) parent.put("oldTime", subTime.oldTime)
                }
            }
        }
        val joinedSub = rawCells.joinToString(" ").lowercase(viLocale)
        if (ParserConfig.current.cancelKeywords.any { joinedSub.contains(it) }) {
            parent.put("isCancelled", true)
        } else if (ParserConfig.current.rescheduleKeywords.any { joinedSub.contains(it) }) {
            parent.put("isRescheduled", true)
        }

        val details = parent.optJSONObject("details") ?: JSONObject()
        val isShifted = carriedCols.isEmpty() && rawCells.size < alignedHeaders.size
        for (i in rawCells.indices) {
            if (carriedCols.contains(i)) continue
            val v = rawCells[i].trim()
            if (v.isBlank()) continue
            val key = if (isShifted) {
                if (timeRegex.containsMatchIn(v)) "Giờ bổ sung" else "Hoa tiêu"
            } else if (i < alignedHeaders.size && alignedHeaders[i].isNotBlank()) {
                alignedHeaders[i]
            } else {
                "Hoa tiêu"
            }
            val ex = details.optString(key, "").trim()
            if (ex.isBlank()) details.put(key, v) else if (!ex.contains(v, ignoreCase = true)) details.put(key, "$ex / $v")
        }
        parent.put("details", details)
    }

    private fun getDirectTableRows(table: Element): List<Element> {
        val rows = mutableListOf<Element>()
        for (child in table.children()) {
            val tag = child.tagName().lowercase(Locale.US)
            if (tag == "tr") {
                rows.add(child)
            } else if (tag == "thead" || tag == "tbody" || tag == "tfoot") {
                for (grand in child.children()) {
                    if (grand.tagName().equals("tr", ignoreCase = true)) rows.add(grand)
                }
            }
        }
        return rows
    }

    private fun getDirectRowCells(tr: Element): List<Element> {
        val cells = mutableListOf<Element>()
        for (child in tr.children()) {
            val tag = child.tagName().lowercase(Locale.US)
            if (tag == "td" || tag == "th") cells.add(child)
        }
        return cells
    }

    private fun hasStrikeThrough(el: Element): Boolean {
        val style = el.attr("style").lowercase(Locale.US)
        val cls = el.className().lowercase(Locale.US)
        if (style.contains("line-through") || cls.contains("cancel") || cls.contains("strike") || cls.contains("huy")) return true
        if (el.selectFirst("del, s, strike") != null) return true
        for (s in el.select("[style]")) {
            if (s.attr("style").lowercase(Locale.US).contains("line-through")) return true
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

            fun fillCarried() {
                while (activeRowspans.containsKey(colIdx)) {
                    val carry = activeRowspans[colIdx]
                    if (carry != null) {
                        rowCells.add(carry.text)
                        if (carry.struck) struckCols.add(colIdx)
                        carriedCols.add(colIdx)
                        carry.remaining -= 1
                        if (carry.remaining <= 0) activeRowspans.remove(colIdx)
                    } else {
                        rowCells.add("")
                    }
                    colIdx++
                }
            }

            for ((elIdx, el) in cellEls.withIndex()) {
                fillCarried()
                val txt = multiSpaceRegex.replace(el.text(), " ").trim()
                val cellStruck = hasStrikeThrough(el)
                val colspan = el.attr("colspan").toIntOrNull()?.coerceIn(1, 10) ?: 1
                val rowspan = el.attr("rowspan").toIntOrNull()?.coerceIn(1, 20) ?: 1
                val lowTxt = txt.lowercase(viLocale)
                val splitSttAndShip = colspan == 2 && elIdx == 0 && (
                    lowTxt.contains("tên tàu") || lowTxt.contains("tàu vào") ||
                        lowTxt.contains("tàu rời") || lowTxt.contains("tàu dời")
                    )
                for (c in 0 until colspan) {
                    val cellText = if (splitSttAndShip && c == 0) "STT" else txt
                    rowCells.add(cellText)
                    if (cellStruck) struckCols.add(colIdx)
                    if (rowspan > 1) activeRowspans[colIdx] = RowspanCarry(cellText, cellStruck, rowspan - 1)
                    colIdx++
                }
            }

            if (activeRowspans.isNotEmpty()) {
                val maxCol = activeRowspans.keys.maxOrNull() ?: -1
                while (colIdx <= maxCol) {
                    val carry = activeRowspans[colIdx]
                    if (carry != null) {
                        rowCells.add(carry.text)
                        if (carry.struck) struckCols.add(colIdx)
                        carriedCols.add(colIdx)
                        carry.remaining -= 1
                        if (carry.remaining <= 0) activeRowspans.remove(colIdx)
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

    private fun mergeSubHeaders(parent: List<String>, sub: List<String>): List<String> {
        if (parent.isEmpty() || sub.size >= parent.size) return sub
        val merged = parent.toMutableList()
        var subIdx = 0
        var i = 0
        while (i < merged.size && subIdx < sub.size) {
            val cur = merged[i]
            val isDup = (i + 1 < merged.size && merged[i + 1] == cur) || (i > 0 && parent[i - 1] == cur)
            if (isDup) {
                val s = sub[subIdx]
                merged[i] = if (cur.isNotBlank() && s.isNotBlank()) "$cur - $s" else s.ifBlank { cur }
                subIdx++
            }
            i++
        }
        return merged
    }

    private fun parseMeasure(raw: String, minV: Double, maxV: Double, thousandDot: Boolean = false): String {
        val t = raw.trim()
        if (t.isEmpty() || timeRegex.containsMatchIn(t) || fullDateRegex.containsMatchIn(t)) return ""
        val m = numericTokenRegex.find(t) ?: return ""
        val tok = m.value
        val norm = when {
            tok.contains(",") && tok.contains(".") -> {
                if (tok.lastIndexOf(',') > tok.lastIndexOf('.')) tok.replace(".", "").replace(',', '.') else tok.replace(",", "")
            }
            tok.contains(",") -> {
                if (tok.substringAfterLast(',').length == 3) tok.replace(",", "") else tok.replace(',', '.')
            }
            tok.contains(".") -> {
                if (tok.count { it == '.' } > 1 || (thousandDot && tok.substringAfterLast('.').length == 3)) tok.replace(".", "") else tok
            }
            else -> tok
        }
        val num = norm.toDoubleOrNull() ?: return ""
        return if (num in minV..maxV) tok else ""
    }

    private fun extractVesselDims(headers: List<String>, cells: List<String>): VesselDims {
        val rawLoa = pickCell(headers, cells, listOf("chiều dài", "dài", "loa", "l.o.a", "length"), listOf("đại lý"))
        val rawDraft = pickCell(headers, cells, listOf("mớn nước", "m'n", "m.n", "mớn", "mon", "draft"))
        val rawDwt = pickCell(headers, cells, listOf("dwt", "trọng tải"))
        val rawGrt = pickCell(headers, cells, listOf("grt", "gt", "dung tích"))
        return VesselDims(
            loa = if (rawLoa != null) parseMeasure(rawLoa, 5.0, 450.0, false) else "",
            draft = if (rawDraft != null) parseMeasure(rawDraft, 0.3, 25.0, false) else "",
            dwt = if (rawDwt != null) parseMeasure(rawDwt, 10.0, 600000.0, true) else "",
            grt = if (rawGrt != null) parseMeasure(rawGrt, 10.0, 400000.0, true) else ""
        )
    }

    private fun looksLikePilotName(cleanName: String): Boolean {
        if (cleanName.isBlank()) return true
        if (hasDigitRegex.containsMatchIn(cleanName)) return false
        if (pilotSuffixInitialRegex.matches(cleanName)) return true
        val words = cleanName.split(" ").filter { it.isNotBlank() }
        if (words.size == 1 && vnDiacriticCharRegex.containsMatchIn(cleanName) && cleanName.length <= 10) return true
        return false
    }

    private fun isLikelyPlace(raw: String): Boolean {
        val t = raw.trim()
        if (t.length < 2) return false
        if (pureTimeOnlyRegex.matches(t) || pureNumberRegex.matches(t) || fullDateRegex.matches(t) || pureShortDateRegex.matches(t)) return false
        return t.any { it.isLetter() }
    }

    private fun findColIdx(headers: List<String>, keywords: List<String>, exclude: List<String> = emptyList()): Int {
        for (kw in keywords) {
            for (i in headers.indices) {
                val h = headers[i].lowercase(viLocale)
                if (exclude.any { h.contains(it) }) continue
                if (h.contains(kw)) return i
            }
        }
        return -1
    }

    private fun pickCell(headers: List<String>, cells: List<String>, keywords: List<String>, exclude: List<String> = emptyList()): String? {
        for (kw in keywords) {
            for (i in headers.indices) {
                if (i >= cells.size) break
                val h = headers[i].lowercase(viLocale)
                if (exclude.any { h.contains(it) }) continue
                if (h.contains(kw) && cells[i].isNotBlank()) return cells[i]
            }
        }
        return null
    }

    private fun pickPlace(headers: List<String>, cells: List<String>, keywords: List<String>, exclude: List<String>): String? {
        for (kw in keywords) {
            for (i in headers.indices) {
                if (i >= cells.size) break
                val h = headers[i].lowercase(viLocale)
                if (exclude.any { h.contains(it) }) continue
                if (h.contains(kw) && isLikelyPlace(cells[i])) return cells[i]
            }
        }
        return null
    }

    private fun extractRowTime(headers: List<String>, cells: List<String>, struckCols: Set<Int>): TimeInfo {
        val kws = listOf("t.g", "tg", "t/g", "giờ", "gio", "thời gian", "pob", "eta", "etd", "lúc")
        for (kw in kws) {
            for (i in headers.indices) {
                if (i >= cells.size) break
                val h = headers[i].lowercase(viLocale)
                val c = cells[i].trim()
                if (c.isBlank()) continue
                if (h.contains(kw)) {
                    parseTimeCell(c, struckCols.contains(i))?.let { return it }
                }
            }
        }
        for (i in cells.indices) {
            parseTimeCell(cells[i].trim(), struckCols.contains(i))?.let { return it }
        }
        return TimeInfo("", "", false)
    }

    private fun parseTimeCell(raw: String, struck: Boolean): TimeInfo? {
        val ms = timeRegex.findAll(raw).map { "${it.groupValues[1].padStart(2, '0')}:${it.groupValues[2]}" }.toList()
        if (ms.size >= 2) {
            val cellDates = extractDistinctDates(raw, buildContextDateWindow(), allowShortSlash = true).toList()
            val expOldD = if (cellDates.size >= 2) cellDates.first() else ""
            val expNewD = if (cellDates.size >= 2) cellDates.last() else ""
            val changed = (ms.first() != ms.last()) || (expOldD.isNotEmpty() && expOldD != expNewD)
            return TimeInfo(ms.last(), if (changed) ms.first() else "", changed || struck, expOldD, expNewD)
        }
        if (ms.size == 1) return TimeInfo(ms[0], "", struck)
        val m4 = fourDigitTimeRegex.find(raw)
        if (m4 != null) {
            val v = m4.value.toIntOrNull() ?: 0
            if (v !in 2020..2035) return TimeInfo("${m4.groupValues[1]}:${m4.groupValues[2]}", "", struck)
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
        return 9999
    }

    private fun appendUnique(target: MutableList<JSONObject>, seen: HashSet<String>, items: List<JSONObject>) {
        for (item in items) {
            if (seen.add(buildDedupKey(item))) target.add(item)
        }
    }

    private fun buildDedupKey(item: JSONObject): String {
        return "$SOURCE_NAME|${item.optString("dateKey")}|${item.optString("type")}|" +
            "${ShipRepository.canonicalShipKey(item.optString("name"))}|${item.optString("time")}"
    }

    private fun buildSignatures(items: List<JSONObject>): Set<String> {
        val set = HashSet<String>()
        for (it in items) {
            set.add("${ShipRepository.canonicalShipKey(it.optString("name"))}|${it.optString("type")}|${it.optString("time")}")
        }
        return set
    }
}
