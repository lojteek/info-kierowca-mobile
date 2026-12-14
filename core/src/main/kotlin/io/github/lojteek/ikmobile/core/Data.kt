package io.github.lojteek.ikmobile.core

import org.json.JSONArray
import org.json.JSONObject

data class WordCenter(val id: Int, val name: String, val location: String, val lat: Double = 0.0, val lon: Double = 0.0)

data class Category(val id: Int, val code: String, val label: String)

data class PkkProfile(val pkkNumber: String, val categoryName: String)

object StaticData {
    fun parseCenters(json: String): List<WordCenter> {
        val arr = JSONArray(json)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if (!o.has("id")) return@mapNotNull null
            WordCenter(o.getInt("id"), o.optString("name"), o.optString("location"), o.optDouble("lat", 0.0), o.optDouble("lon", 0.0))
        }
    }

    fun parseCategories(json: String): List<Category> {
        val arr = JSONArray(json)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Category(o.getInt("id"), o.optString("code"), o.optString("label"))
        }
    }

    fun categoryIdForName(categories: List<Category>, name: String): Int? {
        val wanted = name.replace(" ", "").uppercase()
        return categories.firstOrNull { it.code.replace(" ", "").uppercase() == wanted }?.id
    }

    private val PKK_KEYS = listOf("pkkNumber", "pkk", "pkkNo", "numerPkk", "nrPkk", "profileNumber")
    private val CATEGORY_KEYS = listOf("categoryName", "category", "categoryCode", "kategoria", "drivingLicenseCategory")
    private val PKK_VALUE = Regex(""""(?i:${PKK_KEYS.joinToString("|")})"\s*:\s*"?([0-9][0-9 ]{5,})"?""")
    private val CATEGORY_VALUE = Regex(""""(?i:${CATEGORY_KEYS.joinToString("|")})"\s*:\s*"([^"]{1,8})"""")

    /**
     * Keeps only the PKK number and category of each profile; the endpoint also returns
     * PESEL, name and birth date, which this app never stores. Tolerant of the shape:
     * a list or a list inside an object, the number as text or as a JSON number
     * (read from the raw text, since a 20-digit number does not fit a double).
     */
    fun parsePkkProfiles(json: String): List<PkkProfile> {
        val out = mutableListOf<PkkProfile>()
        for (m in PKK_VALUE.findAll(json)) {
            val digits = m.groupValues[1].filter { it.isDigit() }
            if (digits.length < 6 || out.any { it.pkkNumber == digits }) continue
            val range = m.groups[1]!!.range
            val start = json.lastIndexOf('{', range.first).let { if (it < 0) 0 else it }
            val end = json.indexOf('}', range.last).let { if (it < 0) json.length else it }
            val category = CATEGORY_VALUE.find(json.substring(start, end))?.groupValues?.get(1)?.trim() ?: ""
            out += PkkProfile(digits, category)
        }
        return out
    }

    /**
     * The human-readable messages of an error reply such as
     * [{"message":"Validation error","details":[{"message":"…"}]}], or null.
     */
    fun serverMessage(json: String): String? {
        val out = mutableListOf<String>()
        fun walk(o: Any?) {
            when (o) {
                is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i))
                is JSONObject -> {
                    val details = o.optJSONArray("details")
                    if (details != null && details.length() > 0) { walk(details); return }
                    if (o.has("errors")) { walk(o.opt("errors")); return }
                    for (key in listOf("message", "detail", "title")) {
                        val m = o.optString(key, "")
                        if (m.isNotEmpty()) { out += m; return }
                    }
                }
            }
        }
        val t = json.trim()
        try {
            when {
                t.startsWith("[") -> walk(JSONArray(t))
                t.startsWith("{") -> walk(JSONObject(t))
                else -> return null
            }
        } catch (e: Exception) {
            return null
        }
        return out.distinct().joinToString("; ").take(220).ifEmpty { null }
    }

    /** The response's shape without any values (for the log when no PKK was found). */
    fun jsonShape(json: String): String {
        fun keys(o: Any?): String = when (o) {
            is JSONObject -> "{" + o.keys().asSequence().sorted().joinToString(",") + "}"
            is JSONArray -> "[${o.length()}×" + (if (o.length() > 0) keys(o.opt(0)) else "") + "]"
            else -> "wartość"
        }
        val t = json.trim()
        return try {
            when {
                t.isEmpty() -> "pusta odpowiedź"
                t.startsWith("[") -> keys(JSONArray(t))
                t.startsWith("{") -> keys(JSONObject(t))
                else -> "nie JSON (${t.length} zn.)"
            }
        } catch (e: Exception) {
            "nie JSON (${t.length} zn.)"
        }
    }
}

/** One-time codes sent by Profil Zaufany (PZePUAP) as SMS. */
object PzSms {
    private val CODE_AFTER_LABEL = Regex("""kod\s*(?:sms|autoryzacyjny|weryfikacyjny)?\s*[:\-]?\s*(\d{8})\b""", RegexOption.IGNORE_CASE)
    private val BARE_CODE = Regex("""(?<!\d)(\d{8})(?!\d)""")
    private val PZ_MARKERS = listOf("profil zaufany", "profilu zaufanego", "pzepuap", "pz.gov.pl", "login.gov.pl", "logowanie")

    val CODE_FORMAT = Regex("""\d{8}""")

    /** The 8-digit code in a PZ SMS, or null if this does not look like one. */
    fun extractCode(body: String?): String? {
        if (body.isNullOrBlank()) return null
        CODE_AFTER_LABEL.find(body)?.let { return it.groupValues[1] }
        val lower = body.lowercase()
        if (PZ_MARKERS.none { it in lower }) return null
        val bare = BARE_CODE.findAll(body).map { it.groupValues[1] }.toList()
        return bare.singleOrNull()
    }
}

fun Slot.gain(current: java.time.LocalDate?): Int? = current?.let {
    (it.toEpochDay() - dateTime.toLocalDate().toEpochDay()).toInt().takeIf { days -> days > 0 }
}
