package io.github.lojteek.ikmobile

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.CaughtSlot
import io.github.lojteek.ikmobile.core.Category
import io.github.lojteek.ikmobile.core.ExamType
import io.github.lojteek.ikmobile.core.MonitorConfig
import io.github.lojteek.ikmobile.core.Slot
import io.github.lojteek.ikmobile.core.StaticData
import io.github.lojteek.ikmobile.core.WordCenter
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Settings and status, kept in private SharedPreferences. */
class Store(context: Context) {
    private val app = context.applicationContext
    private val demo = Demo.active
    val revision: Long get() = prefs.getLong("revision", 0)
    val confirmed: Boolean get() = outcome == Outcome.SLOT_FOUND.name || outcome == Outcome.NO_SLOT.name
    var lastSuccessAt by long("last_success_at", 0L)
    // Keep every result of the previous successful poll, independently of the 20-row history.
    var previousMatches: Set<String>
        get() = prefs.getStringSet("previous_matches", null)
            ?: caught.mapTo(mutableSetOf()) { it.slot.signature }
        set(value) = prefs.edit().putStringSet("previous_matches", value).apply()

    val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(if (Demo.active) Demo.FILE else FILE, Context.MODE_PRIVATE)

    var config: MonitorConfig?
        get() = prefs.getString("config", null)?.let(::decodeConfig)
        set(value) = prefs.edit().putString("config", value?.let(::encodeConfig)).apply()

    var awaitingAlertSince by long("awaiting_alert_since", 0L)
    var monitoringEnabled by bool("monitoring_enabled", false)
    var autoRelogin by bool("auto_relogin", true)

    /** When the current session was obtained (millis), 0 if never. */
    var sessionCapturedAt by long("session_captured_at", 0L)

    var lastCheckAt by long("last_check_at", 0L)
    var nextCheckAt by long("next_check_at", 0L)
    var outcome by string("outcome", "")
    var message by string("message", "")
    var hitsJson by string("hits", "")
    var rateLimitUntil by long("rate_limit_until", 0L) // epoch seconds
    var rateLimitNotified by long("rate_limit_notified", 0L) // epoch seconds of the block we already told them about
    var lastNotifiedSignature by string("last_notified_signature", "")
    var poolNotified by string("pool_notified", "") // CSV of pooled slot signatures already notified
    var notifiedSlots by string("notified_slots", "") // CSV of own slot signatures already shown in a notification
    var authNotified by bool("auth_notified", false)

    var reloginFailures by int("relogin_failures", 0)
    var reloginNextAttemptAt by long("relogin_next_attempt_at", 0L)
    var reloginPaused by bool("relogin_paused", false)
    var reloginLastError by string("relogin_last_error", "")

    /** Set after the first-run setup; older installs with a working config count as done. */
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false) || config?.problems()?.isEmpty() == true
        set(value) = prefs.edit().putBoolean("onboarded", value).apply()

    /** End of paid access (epoch millis), cached from the store. */
    var accessUntil by long("access_until", 0L)

    /** Selected bottom tab. */
    var tab by string("tab", "monitoring")

    fun editConfig(change: (MonitorConfig) -> MonitorConfig) {
        synchronized(lock) {
            val current = config
            val updated = change(current ?: emptyConfig())
            if (updated == current) return
            val changes = prefs.edit().putString("config", encodeConfig(updated))
                .remove("last_notified_signature").remove("pool_notified").remove("notified_slots")
                .remove("rate_limit_notified").remove("last_success_at").remove("last_check_at")
            if (current == null || current.category != updated.category || current.profileNumber != updated.profileNumber) {
                changes.putStringSet("previous_matches", emptySet())
                changes.remove("caught")
            }
            invalidate(changes)
        }
        if (!demo) MonitorService.instance?.settingsChanged()
    }

    private fun invalidate(changes: SharedPreferences.Editor) {
        changes.putLong("revision", revision + 1).remove("hits").remove("outcome").remove("message").apply()
        if (!demo) Notifications.cancelSlots(app)
    }

    fun forgetSession() = synchronized(lock) {
        invalidate(prefs.edit().remove("session_captured_at"))
        outcome = Outcome.NO_SESSION.name
        if (!demo) MonitorService.instance?.settingsChanged()
    }

    var hits: List<Slot>
        get() = if (confirmed) Slot.listFromJson(hitsJson).filter { (it.places ?: 1) > 0 } else emptyList()
        set(value) { hitsJson = Slot.listToJson(value) }

    var caught: List<CaughtSlot>
        get() = CaughtSlot.listFromJson(prefs.getString("caught", ""))
        set(value) = prefs.edit().putString("caught", CaughtSlot.listToJson(value)).apply()

    var searchTimes: List<Long>
        get() = prefs.getString("search_times", "")!!.split(',').mapNotNull { it.toLongOrNull() }
        set(value) = prefs.edit().putString("search_times", value.joinToString(",")).apply()

    fun log(line: String) {
        val stamp = SimpleDateFormat("dd.MM HH:mm:ss", Locale.US).format(Date())
        val lines = (listOf("$stamp  $line") + recentLog()).take(60)
        prefs.edit().putString("log", lines.joinToString("\n")).apply()
    }

    fun recentLog(): List<String> = prefs.getString("log", "")!!.split('\n').filter { it.isNotBlank() }

    fun onSuccessfulLogin() {
        sessionCapturedAt = System.currentTimeMillis()
        if (!Demo.active) Stats.status("CONNECTED")
        if (outcome == "NO_SESSION" || outcome == "AUTH_EXPIRED") outcome = ""
        reloginFailures = 0
        reloginNextAttemptAt = 0
        reloginPaused = false
        reloginLastError = ""
        authNotified = false
    }

    private fun bool(key: String, default: Boolean) = object : kotlin.properties.ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = prefs.getBoolean(key, default)
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
    }

    private fun long(key: String, default: Long) = object : kotlin.properties.ReadWriteProperty<Any?, Long> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = prefs.getLong(key, default)
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Long) = prefs.edit().putLong(key, value).apply()
    }

    private fun int(key: String, default: Int) = object : kotlin.properties.ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = prefs.getInt(key, default)
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Int) = prefs.edit().putInt(key, value).apply()
    }

    private fun string(key: String, default: String) = object : kotlin.properties.ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = prefs.getString(key, default) ?: default
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: String) = prefs.edit().putString(key, value).apply()
    }

    companion object {
        // Serialize publication with filter changes and account teardown, never network I/O.
        val lock = Any()

        /** Starting point for a new setup: category B, practical exam. */
        fun emptyConfig() = MonitorConfig(
            organizationIds = emptyList(),
            category = 5,
            profileNumber = "",
            examTypes = setOf(ExamType.PRACTICE),
            currentSlotDate = null,
            searchStartDate = null,
        )

        const val FILE = "ik_state"

        fun encodeConfig(c: MonitorConfig): String = JSONObject()
            .put("organizationIds", JSONArray(c.organizationIds))
            .put("category", c.category)
            .put("profileNumber", c.profileNumber)
            .put("examTypes", JSONArray(c.examTypes.map { it.apiName }))
            .put("currentSlotDate", c.currentSlotDate?.toString() ?: "")
            .put("searchStartDate", c.searchStartDate?.toString() ?: "")
            .put("earliestHour", c.earliestHour)
            .put("latestHour", c.latestHour)
            .put("pollIntervalSeconds", c.pollIntervalSeconds)
            .toString()

        fun decodeConfig(raw: String): MonitorConfig? = try {
            val o = JSONObject(raw)
            val ids = o.getJSONArray("organizationIds")
            val types = o.getJSONArray("examTypes")
            MonitorConfig(
                organizationIds = (0 until ids.length()).map { ids.getInt(it) },
                category = o.getInt("category"),
                profileNumber = o.getString("profileNumber"),
                examTypes = (0 until types.length()).mapNotNull { ExamType.fromApi(types.getString(it)) }.toSet(),
                currentSlotDate = o.optString("currentSlotDate").takeIf { it.isNotBlank() }?.let(LocalDate::parse),
                searchStartDate = o.optString("searchStartDate").takeIf { it.isNotBlank() }?.let(LocalDate::parse),
                earliestHour = o.optInt("earliestHour", 0),
                latestHour = o.optInt("latestHour", 24),
                pollIntervalSeconds = o.optInt("pollIntervalSeconds", Api.DEFAULT_POLL_INTERVAL_SECONDS),
            )
        } catch (e: Exception) {
            null
        }
    }
}

/** WORD centers and license categories shipped with the app. */
object Catalog {
    @Volatile private var centers: List<WordCenter>? = null
    @Volatile private var categories: List<Category>? = null

    fun centers(context: Context): List<WordCenter> = centers ?: StaticData.parseCenters(
        context.assets.open("word_centers.json").bufferedReader().use { it.readText() },
    ).sortedBy { it.name.lowercase() }.also { centers = it }

    fun categories(context: Context): List<Category> = categories ?: StaticData.parseCategories(
        context.assets.open("categories.json").bufferedReader().use { it.readText() },
    ).also { categories = it }

    fun centerName(context: Context, id: Int): String = centers(context).firstOrNull { it.id == id }?.name ?: "WORD #$id"
}

/**
 * Profil Zaufany login and password, encrypted with a key that never leaves
 * the Android Keystore.
 */
object Credentials {
    private const val KEY_ALIAS = "ik_pz_credentials"
    private const val PREF = "pz_credentials"

    data class Pz(val username: String, val password: String)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    fun save(context: Context, creds: Pz) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val plain = JSONObject().put("u", creds.username).put("p", creds.password).toString().toByteArray()
        val blob = cipher.iv + cipher.doFinal(plain)
        Store(context).prefs.edit().putString(PREF, Base64.encodeToString(blob, Base64.NO_WRAP)).apply()
    }

    fun load(context: Context): Pz? = try {
        val raw = Store(context).prefs.getString(PREF, null)
        if (raw == null) null else {
            val blob = Base64.decode(raw, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, 12))
            val o = JSONObject(String(cipher.doFinal(blob, 12, blob.size - 12)))
            Pz(o.getString("u"), o.getString("p"))
        }
    } catch (e: Exception) {
        null
    }

    fun has(context: Context) = Store(context).prefs.contains(PREF)

    fun clear(context: Context) = Store(context).prefs.edit().remove(PREF).apply()
}
