package com.thanhduy.lichtautphcm

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

object ParserConfig {

    private const val PREFS_NAME = "lich_tau_prefs"
    private const val KEY_RULES_JSON = "parser_rules_cache_v19"
    private const val KEY_LAST_CHECK = "parser_rules_last_check_ms"
    private const val DEFAULT_REPO = "tranthanhduy27042002-glitch/LichTauTPHCM"
    private const val MIN_AUTO_REFRESH_MS = 30L * 60L * 1000L

    data class Rules(
        val rulesVersion: String,
        val announcement: String,
        val autoSyncMinutes: Int,
        val dualSourceTomorrowHour: Int,
        val sortMode: String,
        val urlCangVu: String,
        val urlCangVuPlan: String,
        val urlPilotco: String,
        val outKeywords: List<String>,
        val moveKeywords: List<String>,
        val inKeywords: List<String>,
        val seaOuterPoints: List<String>,
        val skipShipNames: List<String>,
        val rescheduleKeywords: List<String>,
        val cancelKeywords: List<String>
    )

    data class RefreshResult(
        val ok: Boolean,
        val updated: Boolean,
        val version: String,
        val message: String
    )

    private val client: OkHttpClient by lazy {
        ShipRepository.sharedClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    var current: Rules = defaultRules()
        private set

    fun defaultRules(): Rules {
        return Rules(
            rulesVersion = "3.4.0-local",
            announcement = "",
            autoSyncMinutes = 15,
            dualSourceTomorrowHour = 15,
            sortMode = "az",
            urlCangVu = "https://cangvuhanghaitphcm.gov.vn/index.aspx?page=shipschedule&cat=3107",
            urlCangVuPlan = "https://kehoach.cangvuhanghaitphcm.gov.vn/",
            urlPilotco = "https://www.pilotcosouth.vn/ke-hoach-dieu-dong-tau",
            outKeywords = listOf(
                "tàu rời", "tàu ra", "rời cảng", "xuất bến", "xuất cảng",
                "tàu đi", "rời cầu", "khởi hành", "departure"
            ),
            moveKeywords = listOf(
                "tàu dời", "dời tại cảng", "di chuyển", "dịch chuyển",
                "dời cầu", "chuyển vị trí", "chuyển cầu", "sang cầu",
                "điều động nội bộ", "shifting"
            ),
            inKeywords = listOf(
                "tàu vào", "vào cảng", "đến cảng", "nhập cảng",
                "vào cầu", "tàu đến", "arrival"
            ),
            seaOuterPoints = listOf(
                "phao số 0", "phao so 0", "phao 0", "neo vt", "neo vũng tàu", "neo vung tau",
                "vũng tàu", "vung tau", "ra biển", "ngoài biển", "đi biển", "từ biển",
                "định an", "dinh an", "gành rái", "ganh rai", "ps0", "ngoài phao",
                "cửa biển", "biển đông"
            ),
            skipShipNames = listOf(
                "tổng", "tổng cộng", "stt", "tên tàu", "ghi chú",
                "hoa tiêu", "trực ban", "dự bị", "cano", "ca trực"
            ),
            rescheduleKeywords = listOf(
                "đổi giờ", "điều chỉnh", "dời giờ", "hoãn", "lùi giờ",
                "chuyển giờ", "thay đổi", "(đg)", "delay", "postpone", "reschedule", "revised"
            ),
            cancelKeywords = listOf(
                "hủy", "huỷ", "bãi bỏ", "không vào", "không rời",
                "không đến", "cancel", "canceled", "cancelled", "abort"
            )
        )
    }

    fun loadCached(context: Context) {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RULES_JSON, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                current = parseJson(JSONObject(raw), defaultRules())
            }
        }
    }

    fun shouldAutoRefresh(context: Context): Boolean {
        val last = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_CHECK, 0L)
        return (System.currentTimeMillis() - last) >= MIN_AUTO_REFRESH_MS
    }

    fun normalizeRulesUrl(repoOrUrl: String): String {
        val trimmed = repoOrUrl.trim().removeSuffix("/")
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> {
                when {
                    trimmed.endsWith("parser_rules.json") -> trimmed
                    trimmed.endsWith("version.json") -> trimmed.removeSuffix("version.json") + "parser_rules.json"
                    trimmed.endsWith(".json") -> trimmed
                    else -> "$trimmed/ota/parser_rules.json"
                }
            }
            trimmed.contains("/") -> {
                "https://raw.githubusercontent.com/$trimmed/main/ota/parser_rules.json"
            }
            else -> {
                "https://raw.githubusercontent.com/$DEFAULT_REPO/main/ota/parser_rules.json"
            }
        }
    }

    fun refreshFromRemote(context: Context, repoOrUrl: String): RefreshResult {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val baseUrl = normalizeRulesUrl(repoOrUrl)
            val sep = if (baseUrl.contains("?")) "&" else "?"
            val url = "${baseUrl}${sep}t=${System.currentTimeMillis()}"

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "LichTauTPHCM/${BuildConfig.VERSION_NAME}")
                .header("Cache-Control", "no-cache")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return RefreshResult(false, false, current.rulesVersion, "HTTP ${resp.code}")
                }
                val body = resp.body?.string()?.trim() ?: ""
                if (!body.startsWith("{")) {
                    return RefreshResult(false, false, current.rulesVersion, "JSON không hợp lệ")
                }

                val json = JSONObject(body)
                val parsed = parseJson(json, defaultRules())
                val oldRaw = prefs.getString(KEY_RULES_JSON, "") ?: ""
                val changed = parsed.rulesVersion != current.rulesVersion || oldRaw != body

                current = parsed
                prefs.edit()
                    .putString(KEY_RULES_JSON, body)
                    .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
                    .apply()

                RefreshResult(
                    ok = true,
                    updated = changed,
                    version = parsed.rulesVersion,
                    message = if (changed) "Đã cập nhật luật v${parsed.rulesVersion}" else "Luật đọc v${parsed.rulesVersion} đã mới nhất"
                )
            }
        } catch (e: Throwable) {
            RefreshResult(false, false, current.rulesVersion, e.message ?: "Không tải được cấu hình")
        }
    }

    private fun parseJson(json: JSONObject, fallback: Rules): Rules {
        val urls = json.optJSONObject("urls")
        val typeKw = json.optJSONObject("typeKeywords")
        val syncMin = json.optInt("autoSyncMinutes", fallback.autoSyncMinutes).coerceIn(5, 120)
        val dualHour = json.optInt("dualSourceTomorrowHour", fallback.dualSourceTomorrowHour).coerceIn(0, 23)
        val sortRaw = json.optString("sortMode", fallback.sortMode).lowercase(Locale.US).trim()
        val sortMode = if (sortRaw == "time") "time" else "az"

        return Rules(
            rulesVersion = json.optString("rulesVersion", fallback.rulesVersion).ifBlank { fallback.rulesVersion },
            announcement = json.optString("announcement", "").trim(),
            autoSyncMinutes = syncMin,
            dualSourceTomorrowHour = dualHour,
            sortMode = sortMode,
            urlCangVu = urls?.optString("cangvu")?.takeIf { it.startsWith("http") } ?: fallback.urlCangVu,
            urlCangVuPlan = urls?.optString("cangvuPlan")?.takeIf { it.startsWith("http") } ?: fallback.urlCangVuPlan,
            urlPilotco = urls?.optString("pilotco")?.takeIf { it.startsWith("http") } ?: fallback.urlPilotco,
            outKeywords = readStringList(typeKw?.optJSONArray("out"), fallback.outKeywords),
            moveKeywords = readStringList(typeKw?.optJSONArray("move"), fallback.moveKeywords),
            inKeywords = readStringList(typeKw?.optJSONArray("in"), fallback.inKeywords),
            seaOuterPoints = readStringList(json.optJSONArray("seaOuterPoints"), fallback.seaOuterPoints),
            skipShipNames = readStringList(json.optJSONArray("skipShipNames"), fallback.skipShipNames),
            rescheduleKeywords = readStringList(json.optJSONArray("rescheduleKeywords"), fallback.rescheduleKeywords),
            cancelKeywords = readStringList(json.optJSONArray("cancelKeywords"), fallback.cancelKeywords)
        )
    }

    private fun readStringList(arr: JSONArray?, fallback: List<String>): List<String> {
        if (arr == null || arr.length() == 0) return fallback
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim().lowercase(Locale("vi", "VN"))
            if (s.isNotEmpty()) list.add(s)
        }
        return if (list.isEmpty()) fallback else list
    }
}
