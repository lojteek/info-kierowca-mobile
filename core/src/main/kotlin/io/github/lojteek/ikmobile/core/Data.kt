package io.github.lojteek.ikmobile.core

import org.json.JSONArray

data class WordCenter(val id: Int, val name: String, val location: String)

data class Category(val id: Int, val code: String, val label: String)

data class PkkProfile(val pkkNumber: String, val categoryName: String)

object StaticData {
    fun parseCenters(json: String): List<WordCenter> {
        val arr = JSONArray(json)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if (!o.has("id")) return@mapNotNull null
            WordCenter(o.getInt("id"), o.optString("name"), o.optString("location"))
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

    /**
     * Keeps only the PKK number and category of each profile; the endpoint also returns
     * PESEL, name and birth date, which this app never stores.
     */
    fun parsePkkProfiles(json: String): List<PkkProfile> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val pkk = o.optString("pkkNumber", "")
            val cat = o.optString("categoryName", "")
            if (pkk.isBlank() || cat.isBlank() || pkk == "null") null else PkkProfile(pkk, cat)
        }
    } catch (e: Exception) {
        emptyList()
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
