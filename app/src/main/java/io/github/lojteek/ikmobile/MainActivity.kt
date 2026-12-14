package io.github.lojteek.ikmobile

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.lojteek.ikmobile.Ui.addFull
import io.github.lojteek.ikmobile.Ui.addSpace
import io.github.lojteek.ikmobile.Ui.addWeighted
import io.github.lojteek.ikmobile.core.Access
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.ExamType
import io.github.lojteek.ikmobile.core.Slot
import io.github.lojteek.ikmobile.core.shortWordName
import java.time.LocalDate
import kotlin.concurrent.thread

/** The app after sign-in and setup: four tabs at the bottom. */
class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var nav: LinearLayout
    private lateinit var pal: Palette
    private var tab = TAB_MONITORING
    private var logExpanded = false
    private var price: String? = null
    private var buying = false
    private var countdown: TextView? = null

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "tab") return@OnSharedPreferenceChangeListener
        content.removeCallbacks(refreshRunnable)
        content.postDelayed(refreshRunnable, 150)
    }
    private val refreshRunnable = Runnable { render() }
    private val ticker = object : Runnable {
        override fun run() {
            countdown?.text = countdownText()
            content.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra(EXTRA_DEMO, false) && MonitorService.instance == null) Demo.enable(this)
        val screen = intent.getStringExtra(EXTRA_SCREEN)
        when (screen) {
            "auth" -> { startActivity(Intent(this, AuthActivity::class.java)); finish(); return }
            "setup" -> { startActivity(Intent(this, OnboardingActivity::class.java).putExtra(OnboardingActivity.EXTRA_STEP, 1)); finish(); return }
        }
        store = Store(this)
        // Sign in first, then the first-run setup.
        if (Account.needsSignIn()) {
            startActivity(Intent(this, AuthActivity::class.java))
            finish()
            return
        }
        if (!Demo.active && !store.onboarded) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }
        pal = Ui.palette(this)
        Ui.styleWindow(this)
        tab = if (screen != null && screen in TABS) screen else store.tab.takeIf { it in TABS } ?: TAB_MONITORING

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(28))
        }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        nav = Ui.row(this).apply {
            setBackgroundColor(pal.card)
            elevation = dp(8).toFloat()
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addFull(nav)
        }
        setContentView(root)
        if (!Demo.active && Build.VERSION.SDK_INT >= 33 && !Notifications.canPost(this)) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
        }
        if (screen == "notification") Demo.postSampleNotification(this)
        if (!Demo.active && Billing.configured) Billing.price { p -> price = p; render() }
    }

    override fun onResume() {
        super.onResume()
        if (!::content.isInitialized) return
        store.prefs.registerOnSharedPreferenceChangeListener(listener)
        // Restart the service if it was killed while monitoring was meant to be on.
        if (!Demo.active && store.monitoringEnabled && MonitorService.instance == null && Billing.hasAccess(this)) {
            try {
                MonitorService.start(this)
            } catch (e: Exception) {
                store.log("Nie udało się wznowić monitorowania: ${e.message}")
            }
        }
        if (!Demo.active) Billing.refresh { render() }
        render()
        content.post(ticker)
    }

    override fun onPause() {
        if (::content.isInitialized) {
            store.prefs.unregisterOnSharedPreferenceChangeListener(listener)
            content.removeCallbacks(ticker)
        }
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        render()
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun bestSlot(): Slot? {
        val current = store.config?.currentSlotDate
        return store.hits.firstOrNull { it.isBetterThan(current) }
    }

    private fun select(newTab: String) {
        if (newTab == tab) {
            scroll.smoothScrollTo(0, 0)
            return
        }
        tab = newTab
        store.tab = newTab
        render()
        scroll.scrollTo(0, 0)
    }

    private fun render() {
        val y = scroll.scrollY
        content.removeAllViews()
        countdown = null
        if (Demo.active) renderDemoBanner()
        when (tab) {
            TAB_SLOTS -> renderSlotsTab()
            TAB_ACCOUNT -> renderAccountTab()
            TAB_SETTINGS -> renderSettingsTab()
            else -> renderMonitoringTab()
        }
        renderNav()
        scroll.post { scroll.scrollTo(0, y) }
    }

    // region Navigation

    private fun renderNav() {
        nav.removeAllViews()
        val found = bestSlot() != null
        fun item(id: String, icon: Int, label: String, badge: Boolean = false) {
            val on = id == tab
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(4), 0, dp(4))
            }
            val iconWrap = FrameLayout(this).apply {
                background = Ui.rounded(if (on) Palette.alpha(Palette.BLUE, 0.13f) else 0, dp(16).toFloat())
                addView(Ui.icon(this@MainActivity, icon, if (on) Palette.BLUE else pal.secondary, 24), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
                if (badge) {
                    addView(
                        View(this@MainActivity).apply { background = Ui.rounded(Palette.GREEN, dp(6).toFloat(), pal.card, dp(2)) },
                        FrameLayout.LayoutParams(dp(12), dp(12), Gravity.TOP or Gravity.END).apply { topMargin = dp(2); rightMargin = dp(12) },
                    )
                }
            }
            box.addView(iconWrap, LinearLayout.LayoutParams(dp(60), dp(32)))
            box.addView(Ui.text(this, label, 12f, bold = on, medium = !on, color = if (on) Palette.BLUE else pal.secondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, 0)
            })
            box.background = Ui.rounded(0, dp(16).toFloat())
            Ui.clickable(box, dp(16).toFloat()) { select(id) }
            nav.addWeighted(box)
        }
        item(TAB_SLOTS, R.drawable.ic_event, "Terminy", badge = found && tab != TAB_SLOTS)
        item(TAB_MONITORING, R.drawable.ic_search, "Monitoring")
        item(TAB_ACCOUNT, R.drawable.ic_account, "Konto", badge = false)
        item(TAB_SETTINGS, R.drawable.ic_settings, "Ustawienia")
    }

    private fun pageTitle(title: String, subtitle: String? = null) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(18), dp(4), dp(12))
        }
        box.addView(Ui.text(this, title, 30f, bold = true).apply { letterSpacing = -0.01f })
        if (subtitle != null) box.addView(Ui.text(this, subtitle, 14f, color = pal.secondary))
        content.addFull(box)
    }

    // endregion

    // region Monitoring

    private enum class Mood { FOUND, WATCHING, ATTENTION, IDLE }

    private fun mood(outcome: Outcome?): Mood {
        if (!store.monitoringEnabled) return if (outcome == Outcome.SLOT_FOUND && bestSlot() != null) Mood.FOUND else Mood.IDLE
        return when (outcome) {
            Outcome.SLOT_FOUND -> if (bestSlot() != null) Mood.FOUND else Mood.WATCHING
            Outcome.NO_SESSION, Outcome.AUTH_EXPIRED, Outcome.SETUP_INCOMPLETE, Outcome.UNEXPECTED, Outcome.NETWORK_ERROR -> Mood.ATTENTION
            else -> Mood.WATCHING
        }
    }

    private fun renderMonitoringTab() {
        // Brand header.
        val head = Ui.row(this).apply { setPadding(dp(2), dp(16), 0, dp(14)) }
        head.addView(ImageView(this).apply { setImageResource(R.drawable.logo_mark) }, LinearLayout.LayoutParams(dp(40), dp(40)))
        val name = SpannableString("PrawkoRadar").apply {
            setSpan(ForegroundColorSpan(Palette.BLUE), 6, 11, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        head.addWeighted(Ui.text(this, name, 24f, bold = true).apply { setPadding(dp(10), 0, 0, 0); letterSpacing = -0.01f })
        content.addFull(head)

        renderRadar()
        if (!Billing.hasAccess(this)) renderAccessCard(compact = true)
        renderTodo()
        renderWhereWhen()
        content.addFull(
            Ui.text(
                this,
                "Radar sprawdza co ${(store.config?.effectivePollIntervalSeconds() ?: Api.DEFAULT_POLL_INTERVAL_SECONDS) / 60} min — tak często, jak pozwala info-kierowca.pl " +
                    "(ok. 10 wyszukiwań na godzinę; częstsze grożą blokadą). Jedno sprawdzenie obejmuje wszystkie Twoje ośrodki.",
                12f, color = pal.secondary,
            ).apply { setPadding(dp(6), 0, dp(6), 0) },
            14,
        )
    }

    private fun renderRadar() {
        val outcome = Outcome.entries.firstOrNull { it.name == store.outcome }
        val mood = mood(outcome)
        val colors = when (mood) {
            Mood.FOUND, Mood.WATCHING -> intArrayOf(Palette.BLUE, Palette.INDIGO)
            Mood.ATTENTION -> intArrayOf(Palette.ORANGE, Palette.RED)
            Mood.IDLE -> intArrayOf(Palette.SLATE, Palette.SLATE_LIGHT)
        }
        val white = 0xFFFFFFFF.toInt()
        val card = Ui.column(this, 20)
        card.gravity = Gravity.CENTER_HORIZONTAL
        card.background = HeroDrawable(colors, dp(28).toFloat())
        card.elevation = dp(8).toFloat()
        if (Build.VERSION.SDK_INT >= 28) {
            card.outlineSpotShadowColor = colors[0]
            card.outlineAmbientShadowColor = colors[0]
        }
        card.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(28).toFloat())
            }
        }

        val eyebrow = when (mood) {
            Mood.FOUND -> "ZNALEZIONO TERMIN"
            Mood.WATCHING -> "RADAR AKTYWNY"
            Mood.ATTENTION -> "WYMAGA UWAGI"
            Mood.IDLE -> "RADAR WYŁĄCZONY"
        }
        card.addFull(Ui.text(this, eyebrow, 12.5f, bold = true, color = if (mood == Mood.FOUND) Palette.MINT else 0xDDFFFFFF.toInt()).apply {
            letterSpacing = 0.1f
            gravity = Gravity.CENTER
        })

        val radar = RadarView(this).apply {
            running = store.monitoringEnabled && mood != Mood.ATTENTION
            blips = store.caught.take(5).map { c ->
                val h = c.slot.signature.hashCode()
                ((h and 0xFFFF) % 360).toFloat() to (0.35f + ((h ushr 16) and 0xFF) / 255f * 0.55f)
            }
        }
        card.addView(radar, LinearLayout.LayoutParams(dp(176), dp(176)).apply { topMargin = dp(14); bottomMargin = dp(14) })

        val best = bestSlot()
        val title = when {
            mood == Mood.FOUND && best != null -> {
                val d = best.dateTime
                "${d.dayOfMonth} ${Ui.MONTHS_LONG[d.monthValue - 1]}, %02d:%02d".format(d.hour, d.minute)
            }
            mood == Mood.WATCHING -> "Szukam wcześniejszego terminu"
            mood == Mood.ATTENTION -> outcome?.label ?: "Wymaga uwagi"
            else -> "Włącz radar, a ja poszukam"
        }
        card.addFull(Ui.text(this, title, 22f, bold = true, color = white).apply { gravity = Gravity.CENTER })
        val subtitle = when {
            mood == Mood.FOUND && best != null -> "${best.examType.label} · ${shortWordName(best.wordName)}"
            mood == Mood.ATTENTION && store.message.isNotBlank() -> store.message
            else -> ConfigUi.summary(this)
        }
        card.addFull(Ui.text(this, subtitle, 14.5f, medium = true, color = 0xE6FFFFFF.toInt()).apply { gravity = Gravity.CENTER; maxLines = 3 }, 4)

        val timer = Ui.text(this, countdownText(), 13.5f, medium = true, color = white).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(0x2EFFFFFF, dp(50).toFloat())
            setPadding(dp(14), dp(7), dp(14), dp(7))
        }
        countdown = timer
        card.addView(timer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(14)
            gravity = Gravity.CENTER_HORIZONTAL
        })

        val buttons = Ui.row(this)
        val monitoring = store.monitoringEnabled
        buttons.addWeighted(
            Ui.pillButton(
                this,
                if (monitoring) "Zatrzymaj" else "Włącz radar",
                if (monitoring) R.drawable.ic_stop else R.drawable.ic_play,
                Ui.rounded(white, dp(50).toFloat()),
                colors[0],
            ) { toggleMonitoring() },
        )
        if (mood == Mood.FOUND) {
            buttons.addSpace(10)
            buttons.addWeighted(
                Ui.pillButton(this, "Zobacz", R.drawable.ic_event, Ui.rounded(Palette.MINT, dp(50).toFloat()), Palette.INDIGO) { select(TAB_SLOTS) },
            )
        } else if (mood == Mood.ATTENTION && !Session.present()) {
            buttons.addSpace(10)
            buttons.addWeighted(
                Ui.pillButton(this, "Zaloguj", R.drawable.ic_login, Ui.rounded(0x33FFFFFF, dp(50).toFloat()), white) {
                    startActivity(WebActivity.login(this, auto = Credentials.has(this)))
                },
            )
        }
        card.addFull(buttons, 18)
        content.addFull(card, 0)
    }

    private fun countdownText(): String {
        val now = System.currentTimeMillis()
        val last = if (store.lastCheckAt > 0) " · ostatnie ${Ui.time(store.lastCheckAt)}" else ""
        if (!store.monitoringEnabled) return if (store.lastCheckAt > 0) "Ostatnie sprawdzenie ${Ui.time(store.lastCheckAt)}" else "Radar czeka na włączenie"
        val left = (store.nextCheckAt - now) / 1000
        return if (left > 0) "Następne sprawdzenie za %d:%02d%s".format(left / 60, left % 60, last) else "Sprawdzam teraz…$last"
    }

    private fun toggleMonitoring() {
        if (Demo.active) {
            store.monitoringEnabled = !store.monitoringEnabled
            if (store.monitoringEnabled) store.nextCheckAt = System.currentTimeMillis() + 5 * 60_000
            return
        }
        if (store.monitoringEnabled) {
            MonitorService.stop(this)
        } else {
            startMonitoring()
        }
        content.postDelayed({ render() }, 300)
    }

    private fun startMonitoring() {
        val problems = store.config?.problems() ?: listOf("brak ustawień")
        if (problems.isNotEmpty()) {
            Toast.makeText(this, "Uzupełnij: ${problems.joinToString(", ")}", Toast.LENGTH_LONG).show()
            return
        }
        if (!Billing.hasAccess(this)) {
            Toast.makeText(this, "Radar wymaga dostępu: ${Access.PRICE_LABEL} za ${Access.DAYS} dni", Toast.LENGTH_LONG).show()
            select(TAB_ACCOUNT)
            return
        }
        store.authNotified = false
        MonitorService.start(this)
    }

    /** Where and when to look: edited in place, saved at once. */
    private fun renderWhereWhen() {
        val config = store.config ?: Store.emptyConfig()
        content.addFull(Ui.sectionTitle(this, "Gdzie i kiedy"), 8)
        val card = Ui.card(this, 4)
        fun add(view: View, last: Boolean = false) {
            card.addFull(view)
            if (!last) card.addFull(Ui.divider(this, 56))
        }
        val centers = config.organizationIds.joinToString("\n") { shortWordName(Catalog.centerName(this, it)) }.ifBlank { "Wybierz" }
        add(ConfigUi.row(this, R.drawable.ic_location, "Ośrodki WORD", centers, if (config.organizationIds.isEmpty()) Palette.ORANGE else null) { editCenters() })
        add(ConfigUi.row(this, if (ExamType.PRACTICE in config.examTypes) R.drawable.ic_car else R.drawable.ic_book, "Egzamin", ConfigUi.examLabel(config.examTypes)) {
            ConfigUi.pickExamTypes(this, config.examTypes) { t -> store.editConfig { it.copy(examTypes = t) } }
        })
        add(ConfigUi.row(this, R.drawable.ic_car, "Kategoria", ConfigUi.categoryCode(this, config.category)) {
            ConfigUi.pickCategory(this, config.category) { id -> store.editConfig { it.copy(category = id) } }
        })
        add(ConfigUi.row(this, R.drawable.ic_event, "Mój obecny termin", config.currentSlotDate?.let { Ui.date(it) } ?: "nie mam") {
            ConfigUi.pickDate(this, "Obecny termin egzaminu", config.currentSlotDate, "Nie mam") { d -> store.editConfig { it.copy(currentSlotDate = d) } }
        })
        add(ConfigUi.row(this, R.drawable.ic_calendar, "Szukaj od", config.searchStartDate?.let { Ui.date(it) } ?: "jak najwcześniej") {
            ConfigUi.pickDate(this, "Szukaj od dnia", config.searchStartDate, "Jak najwcześniej") { d -> store.editConfig { it.copy(searchStartDate = d) } }
        })
        add(ConfigUi.row(this, R.drawable.ic_schedule, "Godziny", ConfigUi.hoursLabel(config.earliestHour, config.latestHour)) {
            ConfigUi.pickHours(this, config.earliestHour, config.latestHour) { from, to -> store.editConfig { it.copy(earliestHour = from, latestHour = to) } }
        })
        add(
            ConfigUi.row(this, R.drawable.ic_person, "Numer PKK", config.profileNumber.ifBlank { "Uzupełnij" }, if (config.profileNumber.isBlank()) Palette.ORANGE else null) {
                ConfigUi.editPkk(this, config.profileNumber) { pkk, category -> store.editConfig { it.copy(profileNumber = pkk, category = category ?: it.category) } }
            },
            last = true,
        )
        content.addFull(card)
    }

    private fun editCenters() {
        val selected = (store.config?.organizationIds ?: emptyList()).toMutableList()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), 0)
            addFull(ConfigUi.centerPicker(this@MainActivity, selected) {})
        }
        AlertDialog.Builder(this)
            .setTitle("Ośrodki WORD (do ${Api.MAX_WATCHED_CENTERS})")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Zapisz") { _, _ ->
                if (selected.isEmpty()) Toast.makeText(this, "Wybierz co najmniej jeden ośrodek", Toast.LENGTH_SHORT).show()
                else store.editConfig { it.copy(organizationIds = selected.toList()) }
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    // endregion

    // region To do

    private data class Todo(val icon: Int, val color: Int, val title: String, val detail: String, val action: () -> Unit)

    private fun todos(): List<Todo> {
        val list = mutableListOf<Todo>()
        if (!Session.present()) {
            list += Todo(R.drawable.ic_login, Palette.ORANGE, "Połącz info-kierowca.pl", "Zaloguj się przez login.gov.pl — bez tego radar nie szuka") {
                startActivity(WebActivity.login(this, auto = Credentials.has(this)))
            }
        }
        if (Demo.active) return list
        if (!Notifications.canPost(this)) {
            list += Todo(R.drawable.ic_notifications, Palette.BLUE, "Włącz powiadomienia", "Inaczej nie dowiesz się o wolnym terminie") {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }
        }
        if (store.reloginPaused && Credentials.has(this)) {
            list += Todo(R.drawable.ic_key, Palette.RED, "Automatyczne logowanie wstrzymane", "Po kilku błędach. Dotknij, aby wznowić") {
                store.reloginPaused = false
                store.reloginFailures = 0
                store.reloginNextAttemptAt = 0
                store.authNotified = false
                MonitorService.instance?.checkNow()
            }
        }
        return list
    }

    private fun renderTodo() {
        val items = todos()
        if (items.isEmpty()) return
        content.addFull(Ui.sectionTitle(this, "Do zrobienia"), 8)
        val card = Ui.card(this, 6)
        items.forEachIndexed { i, item ->
            card.addFull(actionRow(item.icon, item.color, item.title, item.detail, null, item.action))
            if (i < items.size - 1) card.addFull(Ui.divider(this, 58))
        }
        content.addFull(card)
    }

    /** Row with an icon badge, title and detail; a trailing view or a chevron. */
    private fun actionRow(icon: Int, color: Int, title: String, detail: String?, trailing: View?, action: (() -> Unit)?): LinearLayout {
        val row = Ui.row(this).apply { setPadding(dp(10), dp(12), dp(10), dp(12)) }
        row.addView(Ui.iconBadge(this, icon, color, 34))
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(8), 0)
            addView(Ui.text(this@MainActivity, title, 15f, medium = true))
            if (detail != null) addView(Ui.text(this@MainActivity, detail, 13f, color = pal.secondary))
        }
        row.addWeighted(texts)
        if (trailing != null) row.addView(trailing) else if (action != null) row.addView(Ui.icon(this, R.drawable.ic_chevron, pal.tertiary, 20))
        if (action != null) {
            row.background = Ui.rounded(0, dp(16).toFloat())
            Ui.clickable(row, dp(16).toFloat(), action)
        }
        return row
    }

    // endregion

    // region Terminy

    private fun renderSlotsTab() {
        pageTitle("Terminy", ConfigUi.summary(this))
        val best = bestSlot()
        if (best != null) renderBestSlot(best) else renderNoBest()
        renderCaught()
        renderAvailable()
    }

    private fun renderNoBest() {
        val card = Ui.card(this, 22).apply { gravity = Gravity.CENTER_HORIZONTAL }
        card.addView(Ui.softIcon(this, R.drawable.ic_search, Palette.BLUE, 60))
        card.addView(Ui.text(this, "Jeszcze nic wcześniejszego", 18f, bold = true).apply { setPadding(0, dp(12), 0, dp(2)); gravity = Gravity.CENTER })
        val current = store.config?.currentSlotDate
        val detail = when {
            !store.monitoringEnabled -> "Włącz radar w zakładce Monitoring — dam znać, gdy pojawi się wcześniejszy termin."
            current != null -> "Szukam terminu przed ${Ui.date(current)}. Gdy go złapię, dostaniesz powiadomienie."
            else -> "Gdy złapię pasujący termin, dostaniesz powiadomienie."
        }
        card.addView(Ui.text(this, detail, 14f, color = pal.secondary).apply { gravity = Gravity.CENTER })
        if (store.lastCheckAt > 0) {
            card.addView(
                Ui.pill(this, R.drawable.ic_schedule, "Ostatnie sprawdzenie ${Ui.time(store.lastCheckAt)}", Palette.BLUE),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) },
            )
        }
        content.addFull(card)
    }

    private fun renderBestSlot(slot: Slot) {
        val card = Ui.card(this, 18)
        card.background = Ui.rounded(pal.card, dp(22).toFloat(), Palette.alpha(Palette.GREEN, 0.45f), dp(2))
        val head = Ui.row(this)
        head.addView(Ui.pill(this, R.drawable.ic_star, "NAJBLIŻSZY TERMIN", Palette.GREEN, filled = true))
        head.addWeighted(View(this))
        head.addView(Ui.text(this, Ui.relative(slot.dateTime.toLocalDate()), 14f, bold = true, color = Palette.GREEN))
        card.addFull(head)

        val body = Ui.row(this)
        body.addView(Ui.dateBadge(this, slot.dateTime.toLocalDate(), true))
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        val d = slot.dateTime
        info.addView(Ui.text(this, "${Ui.WEEKDAYS[d.dayOfWeek.value - 1].replaceFirstChar { it.uppercase() }}, godz. %02d:%02d".format(d.hour, d.minute), 18f, bold = true))
        info.addView(Ui.text(this, slot.wordName, 14f, color = pal.secondary))
        val pills = Ui.row(this).apply { setPadding(0, dp(6), 0, 0) }
        pills.addView(Ui.pill(this, examIcon(slot.examType), slot.examType.label, Palette.BLUE))
        slot.places?.let {
            pills.addSpace(6)
            pills.addView(Ui.pill(this, R.drawable.ic_seat, "$it wolne", Palette.GREEN))
        }
        info.addView(pills)
        body.addWeighted(info)
        card.addFull(body, 14)
        store.config?.currentSlotDate?.let { current ->
            val gain = Ui.daysFromToday(current) - Ui.daysFromToday(d.toLocalDate())
            if (gain > 0) {
                card.addFull(Ui.text(this, "$gain dni wcześniej niż Twój obecny termin (${Ui.date(current)})", 14f, medium = true, color = Palette.GREEN), 12)
            }
        }
        card.addFull(
            Ui.pillButton(
                this, "Zarezerwuj na info-kierowca.pl", R.drawable.ic_event,
                Ui.gradient(intArrayOf(Palette.GREEN, Palette.TEAL), dp(50).toFloat()), 0xFFFFFFFF.toInt(),
            ) { startActivity(WebActivity.browse(this, Api.RESERVATION_URL)) },
            16,
        )
        content.addFull(card)
        content.addFull(
            Ui.text(this, "Wolne terminy szybko znikają — rezerwuj od razu po powiadomieniu.", 12f, color = pal.secondary)
                .apply { setPadding(dp(6), dp(8), 0, 0) },
        )
    }

    private fun examIcon(type: ExamType) = if (type == ExamType.PRACTICE) R.drawable.ic_car else R.drawable.ic_book

    private fun caughtWhen(millis: Long): String {
        val day = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return when (day) {
            LocalDate.now() -> "dziś ${Ui.time(millis)}"
            LocalDate.now().minusDays(1) -> "wczoraj ${Ui.time(millis)}"
            else -> Ui.dateTime(millis)
        }
    }

    /** Earlier-than-booked slots the radar caught recently, also those taken since. */
    private fun renderCaught() {
        val caught = store.caught
        content.addFull(Ui.sectionTitle(this, "Ostatnio złapane", if (caught.size > 8) "8 z ${caught.size}" else caught.size.takeIf { it > 0 }?.toString()), 8)
        if (caught.isEmpty()) {
            content.addFull(
                Ui.text(this, "Tu zobaczysz każdy wcześniejszy termin, który radar złapał — także te, które ktoś już zajął.", 13.5f, color = pal.secondary)
                    .apply { setPadding(dp(4), 0, dp(4), 0) },
            )
            return
        }
        val available = store.hits.map { it.signature }.toSet()
        val card = Ui.card(this, 6)
        caught.take(8).forEachIndexed { i, c ->
            val free = c.slot.signature in available
            val d = c.slot.dateTime
            val row = Ui.row(this).apply { setPadding(dp(10), dp(11), dp(10), dp(11)) }
            val tint = if (free) Palette.GREEN else Palette.SLATE_LIGHT
            val date = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = Ui.rounded(Palette.alpha(tint, 0.13f), dp(12).toFloat())
                addView(Ui.text(this@MainActivity, d.dayOfMonth.toString(), 17f, bold = true, color = tint).apply { gravity = Gravity.CENTER })
                addView(Ui.text(this@MainActivity, Ui.MONTHS[d.monthValue - 1], 10f, bold = true, color = tint).apply { gravity = Gravity.CENTER })
            }
            row.addView(date, LinearLayout.LayoutParams(dp(46), dp(46)))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
            }
            texts.addView(
                Ui.text(this, "${Ui.WEEKDAYS_SHORT[d.dayOfWeek.value - 1]} %02d:%02d · ${shortWordName(c.slot.wordName)}".format(d.hour, d.minute), 15f, medium = true)
                    .apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
            )
            texts.addView(Ui.text(this, "${c.slot.examType.label} · złapano ${caughtWhen(c.foundAtMillis)}", 13f, color = pal.secondary))
            row.addWeighted(texts)
            row.addView(Ui.pill(this, null, if (free) "wolny" else "zajęty", tint, filled = free))
            if (free) {
                row.background = Ui.rounded(0, dp(16).toFloat())
                Ui.clickable(row, dp(16).toFloat()) { startActivity(WebActivity.browse(this, Api.RESERVATION_URL)) }
            }
            card.addFull(row)
            if (i < minOf(caught.size, 8) - 1) card.addFull(Ui.divider(this, 68))
        }
        content.addFull(card)
    }

    /** Everything the last search returned, earliest first. */
    private fun renderAvailable() {
        val hits = store.hits
        if (hits.isEmpty()) return
        val current = store.config?.currentSlotDate
        content.addFull(Ui.sectionTitle(this, "Wszystkie wolne", hits.size.toString()), 8)
        val card = Ui.card(this, 6)
        hits.take(20).forEachIndexed { i, slot ->
            val better = slot.isBetterThan(current)
            val d = slot.dateTime
            val row = Ui.row(this).apply { setPadding(dp(10), dp(10), dp(10), dp(10)) }
            row.addView(Ui.dateBadge(this, d.toLocalDate(), better))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
            }
            texts.addView(Ui.text(this, "${Ui.WEEKDAYS_SHORT[d.dayOfWeek.value - 1]} %02d:%02d · ${slot.examType.label}".format(d.hour, d.minute), 15f, medium = true))
            texts.addView(Ui.text(this, shortWordName(slot.wordName) + (slot.places?.let { " · miejsc: $it" } ?: ""), 13f, color = pal.secondary).apply { maxLines = 1 })
            row.addWeighted(texts)
            row.addView(Ui.text(this, Ui.relative(d.toLocalDate()), 12.5f, medium = true, color = if (better) Palette.GREEN else pal.secondary))
            if (!better) row.alpha = 0.75f
            row.background = Ui.rounded(0, dp(16).toFloat())
            Ui.clickable(row, dp(16).toFloat()) { startActivity(WebActivity.browse(this, Api.RESERVATION_URL)) }
            card.addFull(row)
            if (i < minOf(hits.size, 20) - 1) card.addFull(Ui.divider(this, 64))
        }
        content.addFull(card)
    }

    // endregion

    // region Konto

    private fun renderAccountTab() {
        pageTitle("Konto")
        renderProfile()
        renderAccessCard(compact = false)
        renderInfoKierowca()
        renderAutoLogin()
    }

    private fun renderProfile() {
        val card = Ui.card(this, 16)
        val row = Ui.row(this)
        val name = when {
            Demo.active -> "kierowca@example.pl"
            Account.configured -> Account.displayName()
            else -> "Konto lokalne"
        }
        val initial = name.firstOrNull()?.uppercaseChar()?.toString() ?: "P"
        row.addView(
            Ui.text(this, initial, 22f, bold = true, color = 0xFFFFFFFF.toInt()).apply {
                gravity = Gravity.CENTER
                background = Ui.gradient(intArrayOf(Palette.BLUE, Palette.INDIGO), dp(28).toFloat(), android.graphics.drawable.GradientDrawable.Orientation.TL_BR)
            },
            LinearLayout.LayoutParams(dp(56), dp(56)),
        )
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        texts.addView(Ui.text(this, name, 17f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        texts.addView(
            Ui.text(
                this,
                when {
                    Demo.active -> "Tryb demonstracyjny"
                    Account.configured -> "Logowanie: ${Account.providerLabel()}"
                    else -> "Konta wyłączone w tej wersji aplikacji"
                },
                13.5f, color = pal.secondary,
            ),
        )
        row.addWeighted(texts)
        card.addFull(row)
        if (Account.configured && !Demo.active) {
            card.addFull(Ui.divider(this), 14)
            card.addFull(actionRow(R.drawable.ic_logout, Palette.SLATE, "Wyloguj się", null, null) { confirmSignOut() }, 6)
            card.addFull(actionRow(R.drawable.ic_delete, Palette.RED, "Usuń konto", "Trwale, razem z danymi na telefonie", null) { confirmDelete() })
        }
        content.addFull(card)
    }

    private fun openAuth() {
        startActivity(Intent(this, AuthActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    private fun confirmSignOut() {
        AlertDialog.Builder(this)
            .setTitle("Wylogować się?")
            .setMessage("Radar zostanie zatrzymany. Twój dostęp zostaje na koncie — wrócisz do niego po zalogowaniu.")
            .setPositiveButton("Wyloguj") { _, _ ->
                if (store.monitoringEnabled) MonitorService.stop(this)
                Account.signOut(this)
                openAuth()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setTitle("Usunąć konto?")
            .setMessage("Konto PrawkoRadar zostanie usunięte na zawsze, a niewykorzystany dostęp przepadnie. Usuniemy też dane z tego telefonu (ustawienia, login Profilu Zaufanego).")
            .setPositiveButton("Usuń konto") { _, _ ->
                if (store.monitoringEnabled) MonitorService.stop(this)
                Account.delete(this) { error ->
                    if (error != null) {
                        Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                    } else {
                        Credentials.clear(this)
                        store.prefs.edit().clear().apply()
                        Toast.makeText(this, "Konto usunięte", Toast.LENGTH_LONG).show()
                        openAuth()
                    }
                }
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    /** 20 zł for 30 days: status, buy, restore. */
    private fun renderAccessCard(compact: Boolean) {
        if (compact) content.addFull(View(this), 14)
        else content.addFull(Ui.sectionTitle(this, "Dostęp do radaru"), 8)
        val card = Ui.card(this, 18)
        if (!Billing.configured && !Demo.active) {
            card.addFull(Ui.text(this, "Płatności są wyłączone w tej wersji aplikacji — radar działa bez opłat.", 14f, color = pal.secondary))
            content.addFull(card)
            return
        }
        val until = Billing.until(this)
        val active = Access.isActive(until)
        val head = Ui.row(this)
        head.addView(Ui.iconBadge(this, R.drawable.ic_premium, if (active) Palette.GREEN else Palette.BLUE, 40))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        if (active) {
            texts.addView(Ui.text(this, "Aktywny — jeszcze ${Access.daysLabel(Access.daysLeft(until))}", 17f, bold = true, color = Palette.GREEN))
            texts.addView(Ui.text(this, "do ${Ui.dateTime(until)}", 13.5f, color = pal.secondary))
        } else {
            texts.addView(Ui.text(this, "${Access.PRICE_LABEL} za ${Access.DAYS} dni", 19f, bold = true))
            texts.addView(Ui.text(this, if (until > 0) "Twój dostęp wygasł ${Ui.dateTime(until)}" else "Jednorazowo, bez odnawiania", 13.5f, color = pal.secondary))
        }
        head.addWeighted(texts)
        card.addFull(head)
        if (!compact) {
            listOf(
                "Radar w tle bez przerwy, co 6 minut",
                "Do 3 ośrodków WORD naraz",
                "Powiadomienie od razu, gdy złapię termin",
                "Bez subskrypcji — płacisz raz za 30 dni",
            ).forEach { line ->
                val r = Ui.row(this).apply { setPadding(dp(2), dp(10), 0, 0) }
                r.addView(Ui.icon(this, R.drawable.ic_check, Palette.GREEN, 18))
                r.addWeighted(Ui.text(this, line, 14.5f).apply { setPadding(dp(10), 0, 0, 0) })
                card.addFull(r)
            }
        }
        val label = when {
            buying -> "Chwileczkę…"
            active -> "Przedłuż o ${Access.DAYS} dni · ${price ?: Access.PRICE_LABEL}"
            else -> "Kup ${Access.DAYS} dni · ${price ?: Access.PRICE_LABEL}"
        }
        card.addFull(
            Ui.pillButton(this, label, R.drawable.ic_bolt, Ui.gradient(intArrayOf(Palette.BLUE, Palette.INDIGO), dp(50).toFloat()), 0xFFFFFFFF.toInt()) { buy() },
            16,
        )
        if (!compact) {
            card.addFull(Ui.text(this, "Przywróć zakupy", 14f, medium = true, color = Palette.BLUE).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, 0)
                setOnClickListener { restore() }
            })
        }
        content.addFull(card)
    }

    private fun restore() {
        if (Demo.active) return
        Billing.restore { e ->
            val text = e ?: if (Billing.hasAccess(this)) "Przywrócono dostęp" else "Nie znaleziono aktywnego zakupu"
            Toast.makeText(this, text, Toast.LENGTH_LONG).show()
            render()
        }
    }

    private fun buy() {
        if (Demo.active) {
            Toast.makeText(this, "W trybie demonstracyjnym nic nie kupujesz", Toast.LENGTH_SHORT).show()
            return
        }
        if (buying) return
        buying = true
        render()
        Billing.buy(this) { error ->
            buying = false
            when (error) {
                null -> {
                    Toast.makeText(this, "Dziękujemy! Radar działa do ${Ui.dateTime(Billing.until(this))}", Toast.LENGTH_LONG).show()
                    if (!store.monitoringEnabled && store.config?.problems()?.isEmpty() == true) startMonitoring()
                }
                Account.CANCELLED -> {}
                else -> Toast.makeText(this, error, Toast.LENGTH_LONG).show()
            }
            render()
        }
    }

    private fun renderInfoKierowca() {
        content.addFull(Ui.sectionTitle(this, "info-kierowca.pl"), 8)
        val card = Ui.card(this, 6)
        val connected = Session.present()
        val expiry = Session.estimatedExpiry(store)
        card.addFull(
            actionRow(
                if (connected) R.drawable.ic_shield else R.drawable.ic_login,
                if (connected) Palette.GREEN else Palette.ORANGE,
                if (connected) "Połączono" else "Niepołączono",
                if (connected) (if (expiry > 0) "Sesja ważna do ok. ${Ui.time(expiry)}" else "Sesja aktywna") else "Zaloguj się przez login.gov.pl",
                null,
            ) { startActivity(WebActivity.login(this, auto = false)) },
        )
        card.addFull(Ui.divider(this, 58))
        card.addFull(actionRow(R.drawable.ic_calendar, Palette.BLUE, "Otwórz rezerwację", "Strona info-kierowca.pl w aplikacji", null) {
            startActivity(WebActivity.browse(this, Api.RESERVATION_URL))
        })
        if (connected) {
            card.addFull(Ui.divider(this, 58))
            card.addFull(actionRow(R.drawable.ic_logout, Palette.SLATE, "Rozłącz", "Usuwa sesję z telefonu", null) {
                Session.clear()
                store.sessionCapturedAt = 0
                store.log("Sesja usunięta")
                render()
            })
        }
        content.addFull(card)
    }

    private fun renderAutoLogin() {
        content.addFull(Ui.sectionTitle(this, "Automatyczne logowanie"), 8)
        val card = Ui.card(this, 16)
        card.addFull(
            Ui.text(
                this,
                "Sesja info-kierowca.pl wygasa po ok. godzinie. " +
                    if (Features.readsSms(this)) "Z zapisanym loginem Profilu Zaufanego zaloguję się sam w tle i odczytam kod z SMS-a."
                    else "Z zapisanym loginem Profilu Zaufanego sam przeklikam logowanie — podasz tylko kod z SMS-a.",
                13.5f, color = pal.secondary,
            ),
        )
        val sw = Switch(this).apply {
            isChecked = store.autoRelogin
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = android.content.res.ColorStateList(states, intArrayOf(Palette.BLUE, 0xFFFFFFFF.toInt()))
            trackTintList = android.content.res.ColorStateList(states, intArrayOf(Palette.alpha(Palette.BLUE, 0.5f), pal.tertiary))
            setOnCheckedChangeListener { _, on -> store.autoRelogin = on }
        }
        card.addFull(actionRow(R.drawable.ic_key, Palette.BLUE, "Loguj automatycznie", null, sw, null).apply { setPadding(0, dp(12), 0, dp(4)) }, 4)
        if (Credentials.has(this)) {
            card.addFull(Ui.text(this, "✓ Login Profilu Zaufanego zapisany (zaszyfrowany na tym telefonie).", 13.5f, medium = true, color = Palette.GREEN), 6)
            card.addFull(
                Ui.pillButton(this, "Usuń zapisany login", R.drawable.ic_close, Ui.rounded(Palette.alpha(Palette.RED, 0.1f), dp(50).toFloat()), Palette.RED) {
                    Credentials.clear(this)
                    render()
                }.apply { setPadding(dp(14), dp(11), dp(14), dp(11)) },
                12,
            )
        } else {
            val user = field("Login lub e-mail Profilu Zaufanego", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            val pass = field("Hasło", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            card.addFull(user, 10)
            card.addFull(pass, 8)
            card.addFull(
                Ui.pillButton(this, "Zapisz login", R.drawable.ic_check, Ui.rounded(Palette.alpha(Palette.BLUE, 0.12f), dp(50).toFloat()), Palette.BLUE) {
                    saveCredentials(user.text.toString().trim(), pass.text.toString())
                }.apply { setPadding(dp(14), dp(11), dp(14), dp(11)) },
                12,
            )
        }
        content.addFull(card)
    }

    private fun field(hintText: String, type: Int) = EditText(this).apply {
        hint = hintText
        inputType = type
        setTextColor(pal.text)
        setHintTextColor(pal.tertiary)
        textSize = 16f
        background = Ui.rounded(pal.cardAlt, dp(14).toFloat())
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun saveCredentials(user: String, password: String) {
        if (user.isEmpty() || password.isEmpty()) {
            Toast.makeText(this, "Podaj login i hasło", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            Credentials.save(this, Credentials.Pz(user, password))
        } catch (e: Exception) {
            Toast.makeText(this, "Nie udało się zaszyfrować danych: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }
        store.reloginPaused = false
        store.reloginFailures = 0
        store.reloginNextAttemptAt = 0
        if (Features.readsSms(this) && checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS), REQ_SMS)
        }
        Toast.makeText(this, "Zapisano", Toast.LENGTH_SHORT).show()
        render()
    }

    // endregion

    // region Ustawienia

    private fun renderSettingsTab() {
        pageTitle("Ustawienia")
        val config = store.config ?: Store.emptyConfig()

        content.addFull(Ui.sectionTitle(this, "Radar"), 0)
        val radar = Ui.card(this, 4)
        radar.addFull(ConfigUi.row(this, R.drawable.ic_timer, "Sprawdzaj co", "${config.effectivePollIntervalSeconds() / 60} min") { pickInterval() })
        radar.addFull(Ui.divider(this, 56))
        radar.addFull(ConfigUi.row(this, R.drawable.ic_refresh, "Sprawdź teraz", if (store.lastCheckAt > 0) "ostatnio ${Ui.time(store.lastCheckAt)}" else "") { checkNow() })
        content.addFull(radar)
        content.addFull(
            Ui.text(this, "Najczęściej co 6 minut: info-kierowca.pl pozwala na ok. 10 wyszukiwań na godzinę, a częstsze grożą kilkugodzinną blokadą.", 12f, color = pal.secondary)
                .apply { setPadding(dp(6), dp(8), dp(6), 0) },
        )

        renderPhone()

        content.addFull(Ui.sectionTitle(this, "Pomoc"), 8)
        val help = Ui.card(this, 6)
        help.addFull(actionRow(R.drawable.ic_info, Palette.BLUE, "Jak działa PrawkoRadar", null, null) { showHowItWorks() })
        help.addFull(Ui.divider(this, 58))
        help.addFull(actionRow(R.drawable.ic_settings, Palette.BLUE, "Konfiguracja od nowa", "Ośrodki, egzamin, kategoria", null) {
            startActivity(Intent(this, OnboardingActivity::class.java).putExtra(OnboardingActivity.EXTRA_STEP, 1))
        })
        help.addFull(Ui.divider(this, 58))
        help.addFull(
            actionRow(R.drawable.ic_play, Palette.INDIGO, if (Demo.active) "Zakończ tryb demonstracyjny" else "Tryb demonstracyjny", "Przykładowe dane", null) {
                if (Demo.active) Demo.disable() else Demo.enable(this)
                recreate()
            },
        )
        content.addFull(help)

        renderLog()
        content.addFull(
            Ui.text(this, "PrawkoRadar ${BuildConfig.VERSION_NAME} · niezależna aplikacja, niezwiązana z WORD ani info-kierowca.pl", 12f, color = pal.secondary).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(18), dp(10), 0)
            },
        )
    }

    @SuppressLint("BatteryLife")
    private fun renderPhone() {
        if (Demo.active) return
        content.addFull(Ui.sectionTitle(this, "Telefon"), 8)
        val card = Ui.card(this, 6)
        val items = mutableListOf<View>()
        fun status(ok: Boolean) = Ui.pill(this, if (ok) R.drawable.ic_check else null, if (ok) "OK" else "Włącz", if (ok) Palette.GREEN else Palette.ORANGE, filled = !ok)
        val notifications = Notifications.canPost(this)
        items += actionRow(R.drawable.ic_notifications, Palette.BLUE, "Powiadomienia", "O wolnym terminie", status(notifications)) {
            if (Build.VERSION.SDK_INT >= 33 && !notifications) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        val battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        items += actionRow(R.drawable.ic_battery, Palette.BLUE, "Praca w tle", "Bez oszczędzania baterii", status(battery)) {
            if (Features.asksBatteryExemption(this) && !battery) {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } else {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            val exact = MonitorService.canScheduleExact(this)
            items += actionRow(R.drawable.ic_alarm, Palette.BLUE, "Alarmy i przypomnienia", "Punktualne sprawdzanie", status(exact)) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        if (Features.readsSms(this)) {
            val sms = checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
            items += actionRow(R.drawable.ic_sms, Palette.BLUE, "Odbiór SMS", "Kod do automatycznego logowania", status(sms)) {
                requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS), REQ_SMS)
            }
        }
        items.forEachIndexed { i, v ->
            card.addFull(v)
            if (i < items.size - 1) card.addFull(Ui.divider(this, 58))
        }
        content.addFull(card)
    }

    private fun pickInterval() {
        val picker = NumberPicker(this).apply {
            minValue = Api.MIN_POLL_INTERVAL_SECONDS / 60
            maxValue = Api.MAX_POLL_INTERVAL_SECONDS / 60
            value = (store.config?.effectivePollIntervalSeconds() ?: Api.DEFAULT_POLL_INTERVAL_SECONDS) / 60
        }
        AlertDialog.Builder(this)
            .setTitle("Sprawdzaj co (minut)")
            .setView(picker)
            .setPositiveButton("OK") { _, _ -> store.editConfig { it.copy(pollIntervalSeconds = picker.value * 60) } }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun showHowItWorks() {
        AlertDialog.Builder(this)
            .setTitle("Jak działa PrawkoRadar")
            .setMessage(
                "1. Łączysz swoje konto info-kierowca.pl (logowanie przez login.gov.pl).\n\n" +
                    "2. Wybierasz do 3 ośrodków WORD, egzamin, kategorię i godziny.\n\n" +
                    "3. Radar w tle sprawdza wolne terminy co 6 minut — tak często, jak pozwala serwis.\n\n" +
                    "4. Gdy pojawi się termin wcześniejszy niż Twój, dostajesz powiadomienie. Dotknij go i zarezerwuj na info-kierowca.pl — aplikacja nic nie rezerwuje sama.\n\n" +
                    "Sesja info-kierowca.pl trwa ok. godzinę. Z zapisanym loginem Profilu Zaufanego aplikacja odnawia ją za Ciebie.",
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun renderLog() {
        val log = store.recentLog().take(20)
        if (log.isEmpty()) return
        val card = Ui.card(this, 16)
        val head = Ui.row(this)
        head.addView(Ui.icon(this, R.drawable.ic_history, Palette.BLUE, 22))
        head.addWeighted(Ui.text(this, "Dziennik", 15f, medium = true).apply { setPadding(dp(10), 0, 0, 0) })
        head.addView(Ui.icon(this, R.drawable.ic_chevron, pal.tertiary, 20).apply { rotation = if (logExpanded) 90f else 0f })
        head.setOnClickListener {
            logExpanded = !logExpanded
            render()
        }
        card.addFull(head)
        if (logExpanded) {
            card.addFull(
                Ui.text(this, log.joinToString("\n"), 11f, color = pal.secondary).apply { typeface = android.graphics.Typeface.MONOSPACE },
                10,
            )
        }
        content.addFull(card, 18)
    }

    // endregion

    private fun renderDemoBanner() {
        val banner = Ui.row(this).apply {
            background = Ui.rounded(Palette.alpha(Palette.INDIGO, 0.13f), dp(50).toFloat())
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        banner.addView(Ui.icon(this, R.drawable.ic_play, Palette.INDIGO, 18))
        banner.addWeighted(Ui.text(this, "Tryb demonstracyjny — przykładowe dane", 13f, medium = true).apply { setPadding(dp(8), 0, 0, 0) })
        banner.addView(Ui.text(this, "Zakończ", 13f, bold = true, color = Palette.INDIGO).apply {
            setOnClickListener {
                Demo.disable()
                recreate()
            }
        })
        content.addFull(banner, 12)
    }

    private fun checkNow() {
        if (Demo.active) {
            store.lastCheckAt = System.currentTimeMillis()
            Toast.makeText(this, "Sprawdzono (tryb demonstracyjny)", Toast.LENGTH_SHORT).show()
            return
        }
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
        const val EXTRA_DEMO = "demo"
        const val EXTRA_SCREEN = "screen"
        const val TAB_SLOTS = "terminy"
        const val TAB_MONITORING = "monitoring"
        const val TAB_ACCOUNT = "konto"
        const val TAB_SETTINGS = "ustawienia"
        private val TABS = setOf(TAB_SLOTS, TAB_MONITORING, TAB_ACCOUNT, TAB_SETTINGS)
    }
}
