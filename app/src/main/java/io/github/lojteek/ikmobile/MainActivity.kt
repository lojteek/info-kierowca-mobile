package io.github.lojteek.ikmobile

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import io.github.lojteek.ikmobile.Ui.addFull
import io.github.lojteek.ikmobile.Ui.addWeighted
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.describe
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var content: LinearLayout

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        content.removeCallbacks(refreshRunnable)
        content.postDelayed(refreshRunnable, 150)
    }
    private val refreshRunnable = Runnable { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        content = Ui.column(this)
        setContentView(ScrollView(this).apply { addView(content) })
        if (Build.VERSION.SDK_INT >= 33 && !Notifications.canPost(this)) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        store.prefs.registerOnSharedPreferenceChangeListener(listener)
        // Restart the service if it was killed while monitoring was meant to be on.
        if (store.monitoringEnabled && MonitorService.instance == null) {
            try {
                MonitorService.start(this)
            } catch (e: Exception) {
                store.log("Nie udało się wznowić monitorowania: ${e.message}")
            }
        }
        render()
    }

    override fun onPause() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(listener)
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        render()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, "Ustawienia")
        menu.add(0, 2, 1, "Wyloguj (usuń sesję)")
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            1 -> startActivity(Intent(this, SettingsActivity::class.java))
            2 -> {
                Session.clear()
                store.sessionCapturedAt = 0
                store.log("Sesja usunięta")
                render()
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    @SuppressLint("BatteryLife")
    private fun render() {
        content.removeAllViews()
        val config = store.config
        val outcome = Outcome.entries.firstOrNull { it.name == store.outcome }
        val night = Ui.isNight(this)

        // Status card.
        val color = when (outcome) {
            Outcome.SLOT_FOUND -> if (night) 0xFF1B4D2B.toInt() else 0xFFD8F3DC.toInt()
            Outcome.NO_SESSION, Outcome.AUTH_EXPIRED, Outcome.UNEXPECTED, Outcome.SETUP_INCOMPLETE ->
                if (night) 0xFF5C2323.toInt() else 0xFFFDE2E1.toInt()
            else -> if (night) 0xFF263238.toInt() else 0xFFECEFF1.toInt()
        }
        val card = Ui.card(this, color)
        card.addFull(Ui.text(this, if (store.monitoringEnabled) "● Monitorowanie włączone" else "○ Monitorowanie wyłączone", 13f))
        card.addFull(Ui.text(this, outcome?.label ?: "Jeszcze nie sprawdzano", 21f, bold = true))
        if (store.message.isNotBlank()) card.addFull(Ui.text(this, store.message))
        val times = buildString {
            if (store.lastCheckAt > 0) append("Ostatnie sprawdzenie: ${Ui.dateTime(store.lastCheckAt)}")
            if (store.monitoringEnabled && store.nextCheckAt > System.currentTimeMillis()) append("\nNastępne ok. ${Ui.time(store.nextCheckAt)}")
        }
        if (times.isNotBlank()) card.addFull(Ui.text(this, times, 13f))
        val session = if (Session.present()) {
            val expiry = Session.estimatedExpiry(store)
            if (expiry > 0) "Sesja: zalogowano ${Ui.time(store.sessionCapturedAt)}, wygasa ok. ${Ui.time(expiry)}" else "Sesja: aktywna"
        } else "Sesja: brak — zaloguj się"
        card.addFull(Ui.text(this, session, 13f))
        val auto = when {
            !Credentials.has(this) -> "Automatyczne logowanie PZ: nie skonfigurowane"
            !store.autoRelogin -> "Automatyczne logowanie PZ: wyłączone"
            Relogin.running -> "Automatyczne logowanie PZ: trwa logowanie…"
            store.reloginPaused -> "Automatyczne logowanie PZ: wstrzymane (${store.reloginLastError})"
            else -> "Automatyczne logowanie PZ: włączone"
        }
        card.addFull(Ui.text(this, auto, 13f))
        config?.let {
            val centers = it.organizationIds.joinToString(", ") { id -> Catalog.centerName(this, id) }
            card.addFull(Ui.text(this, "Obserwowane: $centers\nObecny termin: ${Ui.date(it.currentSlotDate)}", 13f))
        }
        content.addFull(card)

        // Main actions.
        val row1 = Ui.row(this)
        row1.addWeighted(
            Ui.button(this, if (store.monitoringEnabled) "Zatrzymaj" else "Start") {
                if (store.monitoringEnabled) MonitorService.stop(this) else startMonitoring()
                content.postDelayed({ render() }, 300)
            },
        )
        row1.addWeighted(Ui.button(this, "Sprawdź teraz") { checkNow() })
        content.addFull(row1, 8)
        val row2 = Ui.row(this)
        row2.addWeighted(Ui.button(this, "Zaloguj się") { startActivity(WebActivity.login(this, auto = false)) })
        row2.addWeighted(Ui.button(this, "Rezerwacja") { startActivity(WebActivity.browse(this, Api.RESERVATION_URL)) })
        row2.addWeighted(Ui.button(this, "Ustawienia") { startActivity(Intent(this, SettingsActivity::class.java)) })
        content.addFull(row2)

        renderWarnings()

        // Slots.
        val hits = store.hits
        if (hits.isNotEmpty()) {
            content.addFull(Ui.header(this, "Znalezione terminy (${hits.size})"))
            for (slot in hits.take(30)) {
                val better = slot.isBetterThan(config?.currentSlotDate)
                val t = Ui.text(this, (if (better) "★ " else "   ") + slot.describe(), 15f, bold = better)
                t.setOnClickListener { startActivity(WebActivity.browse(this, Api.RESERVATION_URL)) }
                content.addFull(t)
            }
            content.addFull(Ui.text(this, "★ = wcześniej niż obecny termin. Dotknij, aby otworzyć rezerwację.", 12f))
        }

        // Log.
        val log = store.recentLog().take(15)
        if (log.isNotEmpty()) {
            content.addFull(Ui.header(this, "Dziennik"))
            content.addFull(Ui.text(this, log.joinToString("\n"), 11f).apply { typeface = android.graphics.Typeface.MONOSPACE })
        }
    }

    @SuppressLint("BatteryLife")
    private fun renderWarnings() {
        val warnings = mutableListOf<Pair<String, (() -> Unit)?>>()
        val config = store.config
        if (config == null || config.problems().isNotEmpty()) {
            warnings += "Uzupełnij ustawienia: ${config?.problems()?.joinToString(", ") ?: "numer PKK, ośrodki, rodzaj egzaminu"}" to
                { startActivity(Intent(this, SettingsActivity::class.java)) }
        }
        if (!Session.present()) warnings += "Nie jesteś zalogowany do info-kierowca.pl." to { startActivity(WebActivity.login(this, auto = Credentials.has(this))) }
        if (!Notifications.canPost(this)) {
            warnings += "Brak zgody na powiadomienia — nie dowiesz się o terminie." to {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }
        }
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            warnings += "Optymalizacja baterii może wstrzymywać sprawdzanie w tle. Dotknij, aby ją wyłączyć dla tej aplikacji." to {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }
        }
        if (!MonitorService.canScheduleExact(this) && Build.VERSION.SDK_INT >= 31) {
            warnings += "Zezwól na „Alarmy i przypomnienia”, aby sprawdzanie odbywało się punktualnie." to {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        if (Credentials.has(this) && store.autoRelogin &&
            checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED
        ) {
            warnings += "Automatyczne logowanie PZ potrzebuje zgody na odbiór SMS (żeby wpisać kod)." to {
                requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS), REQ_SMS)
            }
        }
        if (store.reloginPaused && Credentials.has(this)) {
            warnings += "Automatyczne logowanie wstrzymane po błędach. Dotknij, aby wznowić." to {
                store.reloginPaused = false
                store.reloginFailures = 0
                store.reloginNextAttemptAt = 0
                store.authNotified = false
                MonitorService.instance?.checkNow()
            }
        }
        if (warnings.isEmpty()) return
        content.addFull(Ui.header(this, "Do zrobienia"))
        for ((message, action) in warnings) {
            val t = Ui.text(this, "⚠ $message", 14f)
            if (action != null) t.setOnClickListener { action() }
            content.addFull(t, 4)
        }
    }

    private fun startMonitoring() {
        val problems = store.config?.problems() ?: listOf("brak ustawień")
        if (problems.isNotEmpty()) {
            Toast.makeText(this, "Najpierw ustawienia: ${problems.joinToString(", ")}", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, SettingsActivity::class.java))
            return
        }
        store.authNotified = false
        MonitorService.start(this)
    }

    private fun checkNow() {
        val service = MonitorService.instance
        if (service != null) {
            service.checkNow()
            Toast.makeText(this, "Sprawdzam…", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "Sprawdzam jednorazowo…", Toast.LENGTH_SHORT).show()
        thread { Checker(applicationContext).run() }
    }

    companion object {
        private const val REQ_NOTIFICATIONS = 1
        private const val REQ_SMS = 2
    }
}
