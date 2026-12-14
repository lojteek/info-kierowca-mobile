package io.github.lojteek.ikmobile

import io.github.lojteek.ikmobile.core.gain

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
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
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.Switch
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
class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var nav: LinearLayout
    private lateinit var pal: Palette
    private var tab = TAB_MONITORING
    private var historyExpanded = false
    private var logExpanded = false
    private var price: String? = null
    private var buying = false
    private var tick: (() -> Unit)? = null
    private var subPage: String? = null

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "tab") return@OnSharedPreferenceChangeListener
        content.removeCallbacks(refreshRunnable)
        content.postDelayed(refreshRunnable, 150)
    }
    private val refreshRunnable = Runnable { render() }
    private val ticker = object : Runnable {
        override fun run() {
            tick?.invoke()
            content.postDelayed(this, 1000)
        }
    }

    private val nearby by lazy { Nearby(this) }

    override fun onDestroy() {
        nearby.cancel()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, subPageBack)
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

        if (tab == TAB_SETTINGS) tab = TAB_ACCOUNT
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
        if (screen == TAB_SETTINGS) openSub(TAB_SETTINGS)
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
        if (!Demo.active && Account.user != null) {
            Stats.register()
            Stats.profile(store.config, store.monitoringEnabled)
        }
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

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == Nearby.REQUEST) return nearby.resume()
        render()
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun bestSlot(): Slot? = foundSlots().firstOrNull()

    /**
     * The nearest found slots the radar surfaces: earlier than the current booking
     * (all free slots when none is set), nearest first, capped to [Api.SHOWN_SLOTS].
     */
    private fun foundSlots(): List<Slot> {
        val current = store.config?.currentSlotDate
        return store.hits.filter { (it.places ?: 1) > 0 && it.isBetterThan(current) }.take(Api.SHOWN_SLOTS)
    }

    private fun select(newTab: String) {
        if (subPage != null) closeSub()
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
        tick = null
        if (Demo.active) renderDemoBanner()
        when {
            subPage == SUB_WHERE_WHEN -> renderWhereWhenScreen()
            tab == TAB_SLOTS -> renderSlotsTab()
            subPage == TAB_SETTINGS -> renderSettingsTab()
            tab == TAB_ACCOUNT -> renderAccountTab()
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
        item(TAB_MONITORING, R.drawable.ic_search, "Radar")
        item(TAB_SLOTS, R.drawable.ic_event, "Terminy", badge = found && tab != TAB_SLOTS)
        item(TAB_ACCOUNT, R.drawable.ic_account, "Profil")
    }

    private fun pageTitle(title: String, subtitle: String? = null, eyebrow: String? = "PrawkoRadar") {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(18), dp(4), dp(12))
        }
        if (eyebrow != null) box.addView(Ui.text(this, eyebrow.uppercase(), 13f, bold = true, color = Palette.BLUE).apply { letterSpacing = 0.1f })
        box.addView(Ui.text(this, title, 30f, bold = true).apply { letterSpacing = -0.01f })
        if (subtitle != null) box.addView(Ui.text(this, subtitle, 14f, color = pal.secondary))
        content.addFull(box)
    }

    // endregion

    // region Monitoring

    private enum class Mood { WATCHING, ATTENTION, IDLE }

    private fun mood(): Mood {
        if (!store.monitoringEnabled) return Mood.IDLE
        return when (Outcome.entries.firstOrNull { it.name == store.outcome }) {
            Outcome.NO_SESSION, Outcome.AUTH_EXPIRED, Outcome.SETUP_INCOMPLETE, Outcome.UNEXPECTED, Outcome.NETWORK_ERROR -> Mood.ATTENTION
            else -> Mood.WATCHING
        }
    }

    private fun pollMinutes() = (store.config?.effectivePollIntervalSeconds() ?: Api.DEFAULT_POLL_INTERVAL_SECONDS) / 60

    private fun renderMonitoringTab() {
        pageTitle("Mój radar", eyebrow = null)
        renderNextSlotHero()
        renderRadarStatus()
        renderFilters()
        if (!Billing.hasAccess(this)) renderAccessCard(compact = true) else renderAccessRow()
        renderTodo()
    }

    private fun primaryButton(label: String, icon: Int?, onClick: () -> Unit) =
        Ui.pillButton(this, label, icon, Ui.gradient(intArrayOf(Palette.BLUE, Palette.INDIGO), dp(16).toFloat()), 0xFFFFFFFF.toInt(), onClick)

    private fun secondaryButton(label: String, icon: Int?, onClick: () -> Unit) =
        Ui.pillButton(this, label, icon, Ui.rounded(Palette.alpha(Palette.BLUE, 0.1f), dp(16).toFloat()), Palette.BLUE, onClick)

    /** The big top card: brand glow, outlined, roomier. */
    private fun heroCard(): LinearLayout = Ui.column(this, 22).apply {
        background = GlowCardDrawable(pal.card, dp(30).toFloat(), dp(1).toFloat())
    }

    private fun heroLabel(trailing: String?): LinearLayout = Ui.row(this).apply {
        addView(Ui.icon(this@MainActivity, R.drawable.ic_search, pal.secondary, 16), LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(6) })
        addWeighted(Ui.text(this@MainActivity, "Najbliższy wolny termin", 14f, medium = true, color = pal.secondary))
        if (trailing != null) {
            addView(Ui.text(this@MainActivity, trailing, 13f, bold = true, color = pal.ink).apply {
                background = Ui.rounded(Palette.MINT, dp(50).toFloat())
                setPadding(dp(11), dp(4), dp(11), dp(4))
            })
        }
    }

    private fun bigText(value: String, sizeSp: Float = 38f) = Ui.text(this, value, sizeSp, bold = true).apply {
        letterSpacing = -0.02f
        maxLines = 1
        setPadding(0, dp(8), 0, dp(2))
    }

    private fun renderNextSlotHero() {
        val best = bestSlot() ?: return
        val white = android.graphics.Color.WHITE
        val card = Ui.column(this, 20)
        card.background = Ui.gradient(intArrayOf(Palette.BLUE, 0xFF353DC7.toInt()), dp(22).toFloat())
        val header = Ui.row(this)
        header.addWeighted(Ui.text(this, "Najbliższy termin", 15f, medium = true, color = white))
        header.addView(Ui.text(this, Ui.relative(best.dateTime.toLocalDate()), 13f, bold = true, color = pal.ink).apply {
            background = Ui.rounded(Palette.MINT, dp(18).toFloat())
            setPadding(dp(10), dp(4), dp(10), dp(4))
        })
        card.addFull(header)
        card.addFull(Ui.text(this, bigDate(best), 32f, bold = true, color = white), 8)
        card.addFull(Ui.text(this, "${shortWordName(best.wordName)} · ${best.examType.label}", 15f, color = white), 4)
        best.gain(store.config?.currentSlotDate)?.let {
            card.addFull(Ui.text(this, "Możesz zdawać ${Access.daysLabel(it)} wcześniej", 15f, bold = true, color = white), 8)
        }
        card.addFull(Ui.text(this, "Zobacz szczegóły  →", 14f, bold = true, color = white), 16)
        Ui.clickable(card, dp(22).toFloat()) { select(TAB_SLOTS) }
        content.addFull(card, 4)
    }

    private fun renderFilters() {
        val config = store.config ?: Store.emptyConfig()
        val names = config.organizationIds.joinToString(", ") { shortWordName(Catalog.centerName(this, it)) }
        val card = Ui.card(this, 6)
        card.addFull(actionRow(R.drawable.ic_location, Palette.BLUE, "Ośrodki WORD",
            names.ifBlank { "Wybierz ośrodki" }, null) { editCenters() })
        card.addFull(Ui.divider(this, 58))
        card.addFull(actionRow(R.drawable.ic_settings, Palette.BLUE, "Filtry egzaminu",
            rangeText(config), null) { openSub(SUB_WHERE_WHEN) })
        content.addFull(card, 14)
    }

    /** What is watched and when the next check comes, with a countdown ring. */
    private fun renderRadarStatus() {
        val config = store.config ?: Store.emptyConfig()
        val mood = mood()
        val card = Ui.card(this, 20)
        val top = Ui.row(this)
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(Ui.text(this, "Monitoring", 21f, bold = true).apply { setPadding(0, 0, 0, dp(8)) })
        val (chipText, chipColor) = when (mood) {
            Mood.WATCHING -> "Aktywny · co ${pollMinutes()} min" to Palette.GREEN
            Mood.ATTENTION -> "Wymaga uwagi" to Palette.ORANGE
            Mood.IDLE -> "Wyłączony" to Palette.SLATE_LIGHT
        }
        val chip = Ui.row(this).apply {
            background = Ui.rounded(Palette.alpha(chipColor, 0.12f), dp(50).toFloat())
            setPadding(dp(11), dp(6), dp(12), dp(6))
            addView(View(this@MainActivity).apply { background = Ui.rounded(chipColor, dp(4).toFloat()) }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(7) })
            addView(Ui.text(this@MainActivity, chipText, 13f, bold = true))
        }
        left.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        left.addView(Ui.text(this, "Kat. ${ConfigUi.categoryCode(this, config.category)} · ${ConfigUi.examLabel(config.examTypes)}", 13f, color = pal.secondary).apply { setPadding(0, dp(10), 0, 0) })
        top.addWeighted(left)

        val ringBox = FrameLayout(this)
        val ring = RingView(this).apply { track = pal.cardAlt }
        ringBox.addView(ring, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val center = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        val big = Ui.text(this, "", 22f, bold = true).apply { gravity = Gravity.CENTER }
        val small = Ui.text(this, "", 11f, color = pal.secondary).apply { gravity = Gravity.CENTER }
        center.addView(big)
        center.addView(small)
        ringBox.addView(center, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        top.addView(ringBox, LinearLayout.LayoutParams(dp(88), dp(88)).apply { leftMargin = dp(12) })
        card.addFull(top)

        when (mood) {
            Mood.WATCHING -> {
                val interval = (store.config?.effectivePollIntervalSeconds() ?: Api.DEFAULT_POLL_INTERVAL_SECONDS) * 1000.0
                tick = {
                    val ms = (store.nextCheckAt - System.currentTimeMillis()).coerceAtLeast(0)
                    val s = ms / 1000
                    big.text = if (s > 0) "%d:%02d".format(s / 60, s % 60) else "…"
                    small.text = if (s > 0) "do sprawdz." else "sprawdzam"
                    ring.progress = (1 - ms / interval).toFloat().coerceIn(0.02f, 1f)
                }
                tick?.invoke()
            }
            Mood.ATTENTION -> {
                big.text = "!"
                big.setTextColor(Palette.ORANGE)
                card.addFull(Ui.text(this, store.message.ifBlank { "Sprawdź połączenie z info-kierowca.pl." }, 13.5f, medium = true, color = Palette.ORANGE), 14)
                if (!Session.present()) {
                    card.addFull(primaryButton("Zaloguj ponownie", R.drawable.ic_login) { startActivity(WebActivity.login(this, auto = Credentials.has(this))) }, 12)
                }
            }
            Mood.IDLE -> {
                big.text = "—"
                big.setTextColor(pal.secondary)
                config.problems().firstOrNull()?.let { problem ->
                    card.addFull(Ui.text(this, problem, 13.5f, medium = true, color = Palette.ORANGE).apply {
                        Ui.clickable(this, dp(8).toFloat()) { openSub(SUB_WHERE_WHEN) }
                    }, 14)
                }
            }
        }
        val rlUntil = store.rateLimitUntil * 1000
        if (store.outcome == Outcome.RATE_LIMITED.name && rlUntil > System.currentTimeMillis()) {
            val banner = Ui.text(this, "", 13.5f, medium = true, color = Palette.AMBER).apply {
                background = Ui.rounded(Palette.alpha(Palette.AMBER, 0.12f), dp(12).toFloat())
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val prevTick = tick
            tick = {
                prevTick?.invoke()
                val s = ((rlUntil - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
                banner.text = "info-kierowca.pl wstrzymał wyszukiwanie — wróci za %d:%02d".format(s / 60, s % 60)
            }
            tick?.invoke()
            card.addFull(banner, 14)
        }
        val on = store.monitoringEnabled
        val toggle = if (on) secondaryButton("Wstrzymaj", null) { toggleMonitoring() }
            else primaryButton("Włącz", R.drawable.ic_play) { toggleMonitoring() }
        val check = if (on) primaryButton("Sprawdź", R.drawable.ic_refresh) { checkNow() }
            else secondaryButton("Sprawdź", R.drawable.ic_refresh) { checkNow() }
        val screen = resources.configuration
        if (screen.screenWidthDp < 360 || screen.fontScale > 1.15f) {
            card.addFull(toggle, 16)
            card.addFull(check, 8)
        } else {
            val actions = Ui.row(this)
            actions.addWeighted(toggle)
            actions.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
            actions.addWeighted(check)
            card.addFull(actions, 16)
        }
        content.addFull(card, 14)
    }

    private fun rangeText(c: io.github.lojteek.ikmobile.core.MonitorConfig): String {
        val from = c.searchStartDate?.let { "od ${Ui.date(it)}" } ?: "od zaraz"
        val to = c.currentSlotDate?.let { "przed ${Ui.date(it)}" } ?: "bez limitu"
        val hours = if (c.earliestHour == 0 && c.latestHour == 24) "" else " · ${c.earliestHour}–${c.latestHour}"
        return "Szukam $from, $to$hours"
    }

    /** "Dostęp do radaru · aktywny do …", opens Konto. */
    private fun renderAccessRow() {
        if (!Billing.configured && !Demo.active) return
        val until = Billing.until(this)
        content.addFull(
            Ui.card(this, 4).apply {
                addFull(actionRow(R.drawable.ic_premium, Palette.BLUE, if (!Demo.active && until == Billing.trialEnd()) "7 dni gratis" else "Dostęp do radaru",
                    if (until > 0) "aktywny do ${java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.getDefault()).format(java.util.Date(until))}" else "aktywny",
                    null) { select(TAB_ACCOUNT) })
            },
            14,
        )
    }

    /** "Gdzie i kiedy" as its own screen (from Filtry egzaminu). */
    private fun renderWhereWhenScreen() {
        val bar = Ui.row(this).apply { setPadding(0, dp(12), 0, dp(4)) }
        val back = FrameLayout(this).apply {
            addView(Ui.icon(this@MainActivity, R.drawable.ic_back, pal.text, 24), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            Ui.clickable(this, dp(22).toFloat()) { closeSub() }
        }
        bar.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        bar.addWeighted(Ui.text(this, "Gdzie i kiedy", 22f, bold = true).apply { setPadding(dp(4), 0, 0, 0) })
        content.addFull(bar)
        renderWhereWhen()
        content.addFull(
            Ui.text(this, "Zmiany zapisują się od razu i obowiązują od następnego sprawdzenia.", 12f, color = pal.secondary)
                .apply { setPadding(dp(6), 0, dp(6), 0) },
            12,
        )
    }

    private val subPageBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeSub()
    }

    private fun openSub(name: String) {
        subPage = name
        subPageBack.isEnabled = true
        render()
        scroll.scrollTo(0, 0)
    }

    private fun closeSub() {
        subPage = null
        subPageBack.isEnabled = false
        render()
        scroll.scrollTo(0, 0)
    }

    private fun clock(slot: Slot) = "%02d:%02d".format(slot.dateTime.hour, slot.dateTime.minute)

    /** "12 sty · 13:15" */
    private fun bigDate(slot: Slot) = "${slot.dateTime.dayOfMonth} ${Ui.MONTHS[slot.dateTime.monthValue - 1].lowercase()} · ${clock(slot)}"

    /** "śr. 30 grudnia, 08:50" */
    private fun longDay(slot: Slot): String {
        val d = slot.dateTime
        return "${Ui.WEEKDAYS_SHORT[d.dayOfWeek.value - 1]} ${d.dayOfMonth} ${Ui.MONTHS_LONG[d.monthValue - 1]}, ${clock(slot)}"
    }

    private fun plural(n: Int, one: String, few: String, many: String) = when {
        n == 1 -> "1 $one"
        n % 10 in 2..4 && n % 100 !in 12..14 -> "$n $few"
        else -> "$n $many"
    }

    private fun centersLabel(n: Int) = if (n == 0) "Brak ośrodków" else plural(n, "ośrodek", "ośrodki", "ośrodków")
    private fun places(n: Int) = plural(n, "miejsce", "miejsca", "miejsc")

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
        val card = Ui.card(this, 4)
        fun add(view: View, last: Boolean = false) {
            card.addFull(view)
            if (!last) card.addFull(Ui.divider(this, 62))
        }
        val centers = config.organizationIds.joinToString(", ") { shortWordName(Catalog.centerName(this, it)) }.ifBlank { "Wybierz" }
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
            ConfigUi.row(this, R.drawable.ic_person, "Numer PKK", config.profileNumber.ifBlank { "Uzupełnij numer" }, if (config.profileNumber.isBlank()) Palette.ORANGE else null) {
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
            addFull(ConfigUi.centerPicker(this@MainActivity, nearby, selected) {})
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
        pageTitle("Terminy", eyebrow = null)
        renderCheckedLine()
        val best = bestSlot()
        if (best != null) renderBestSlot(best) else renderNoBest()
        renderAvailable()
        renderCaught()
    }

    /** "● 3 terminy w 2 ośrodkach · sprawdzono 2 min temu" */
    private fun renderCheckedLine() {
        val hits = foundSlots()
        val centers = hits.map { it.wordId }.distinct().size
        val found = if (!store.confirmed) {
            Outcome.entries.find { it.name == store.outcome }?.label ?: "Czekam na sprawdzenie"
        } else if (hits.isEmpty()) "Brak wolnych terminów" else "${plural(hits.size, "termin", "terminy", "terminów")} w ${if (centers == 1) "1 ośrodku" else "$centers ośrodkach"}"
        val checked = if (!store.confirmed) {
            if (store.lastSuccessAt > 0) " · ostatni sukces: " + Ui.dateTime(store.lastSuccessAt) else ""
        } else if (store.lastCheckAt > 0) {
            val m = (System.currentTimeMillis() - store.lastCheckAt) / 60_000
            " · sprawdzono " + when {
                m < 1 -> "przed chwilą"
                m < 60 -> "$m min temu"
                else -> "o ${Ui.time(store.lastCheckAt)}"
            }
        } else ""
        val row = Ui.row(this).apply { setPadding(dp(4), 0, dp(4), dp(12)) }
        row.addView(View(this).apply { background = Ui.rounded(if (store.monitoringEnabled && store.confirmed) Palette.GREEN else Palette.SLATE_LIGHT, dp(4).toFloat()) },
            LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(8) })
        row.addView(Ui.text(this, found + checked, 14f, color = pal.secondary).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        content.addFull(row)
    }

    private fun renderNoBest() {
        val card = heroCard()
        card.addFull(heroLabel(null))
        val waiting = !store.confirmed
        card.addFull(bigText(when {
            !store.monitoringEnabled -> "Radar stoi"
            waiting -> "Brak aktualnych danych"
            else -> "Jeszcze nic"
        }, 29f))
        val current = store.config?.currentSlotDate
        val detail = when {
            !store.monitoringEnabled -> "Włącz radar, a dam znać o wcześniejszym terminie."
            waiting -> "Ostatnia próba nie potwierdziła dostępności. Sprawdź stan radaru."
            current != null -> "Szukam terminu przed ${Ui.date(current)}. Gdy go złapię, dostaniesz powiadomienie."
            else -> "Gdy złapię pasujący termin, dostaniesz powiadomienie."
        }
        card.addFull(Ui.text(this, detail, 14.5f, color = pal.secondary))
        if (!store.monitoringEnabled) card.addFull(secondaryButton("Przejdź do monitoringu", null) { select(TAB_MONITORING) }, 14)
        content.addFull(card)
    }

    private fun renderBestSlot(slot: Slot) {
        val card = heroCard()
        val d = slot.dateTime
        card.addFull(heroLabel(Ui.relative(d.toLocalDate())))
        card.addFull(bigText(bigDate(slot)))
        card.addFull(Ui.text(this, shortWordName(slot.wordName), 19f, bold = true).apply { setPadding(0, dp(6), 0, 0) })
        card.addFull(
            Ui.text(
                this,
                "${Ui.WEEKDAYS[d.dayOfWeek.value - 1].replaceFirstChar { it.uppercase() }} · ${slot.examType.label}" + (slot.places?.let { " · ${places(it)}" } ?: ""),
                14f, color = pal.secondary,
            ),
        )
        store.config?.currentSlotDate?.let { current ->
            val gain = Ui.daysFromToday(current) - Ui.daysFromToday(d.toLocalDate())
            if (gain > 0) card.addFull(Ui.text(this, "↗  ${Access.daysLabel(gain.toInt())} wcześniej niż Twój termin (${Ui.date(current)})", 14f, bold = true, color = Palette.GREEN), 12)
        }
        card.addFull(
            Ui.pillButton(this, "Zarezerwuj na info-kierowca.pl", R.drawable.ic_event, Ui.gradient(intArrayOf(Palette.GREEN, Palette.TEAL), dp(18).toFloat()), 0xFFFFFFFF.toInt()) {
                startActivity(WebActivity.browse(this, Api.RESERVATION_URL))
            },
            16,
        )
        content.addFull(card)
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

    /** One slot in a list: date tile, WORD name, day and time, trailing status. */
    private fun slotRow(slot: Slot, subtitle: String, trailing: String, active: Boolean, struck: Boolean = false, onClick: (() -> Unit)?): LinearLayout {
        val d = slot.dateTime
        val tint = if (active) Palette.GREEN else Palette.SLATE_LIGHT
        val row = Ui.row(this).apply { setPadding(dp(10), dp(12), dp(10), dp(12)) }
        val date = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = Ui.rounded(Palette.alpha(tint, 0.13f), dp(15).toFloat())
            addView(Ui.text(this@MainActivity, d.dayOfMonth.toString(), 18f, bold = true, color = tint).apply { gravity = Gravity.CENTER; includeFontPadding = false })
            addView(Ui.text(this@MainActivity, Ui.MONTHS[d.monthValue - 1], 10f, bold = true, color = tint).apply { gravity = Gravity.CENTER })
        }
        row.addView(date, LinearLayout.LayoutParams(dp(48), dp(48)))
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(8), 0)
        }
        texts.addView(Ui.text(this, shortWordName(slot.wordName), 15.5f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        texts.addView(Ui.text(this, subtitle, 13f, color = pal.secondary).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            if (struck) paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
        })
        row.addWeighted(texts)
        row.addView(Ui.text(this, trailing, 13f, medium = true, color = if (active) Palette.GREEN else pal.secondary))
        if (onClick != null) {
            row.addView(Ui.icon(this, R.drawable.ic_chevron, pal.tertiary, 18), LinearLayout.LayoutParams(dp(18), dp(18)).apply { leftMargin = dp(4) })
            row.background = Ui.rounded(0, dp(16).toFloat())
            Ui.clickable(row, dp(16).toFloat(), onClick)
        }
        return row
    }

    /** Earlier-than-booked slots the radar caught recently, also those taken since. */
    private fun renderCaught() {
        val caught = store.caught
        content.addFull(Ui.sectionTitle(this, "Historia radaru", null), 8)
        if (caught.isEmpty()) {
            content.addFull(
                Ui.text(this, "Zbieramy statystyki. Potrwa to kilka dni. Tutaj zobaczysz ostatnie wykrycia.", 13.5f, color = pal.secondary)
                    .apply { setPadding(dp(4), 0, dp(4), 0) },
            )
            return
        }
        val available = store.hits.map { it.signature }.toSet()
        val card = Ui.card(this, 6)
        val freeCount = caught.count { it.slot.signature in available }
        val centerCount = caught.map { it.slot.wordId }.distinct().size
        card.addFull(actionRow(R.drawable.ic_event, Palette.BLUE,
            "W historii: ${caught.size} · nadal wolne: $freeCount",
            "${centersLabel(centerCount)} · " + if (historyExpanded) "Zwiń historię" else "Pokaż historię",
            null) {
            historyExpanded = !historyExpanded
            render()
        })
        if (!historyExpanded) {
            content.addFull(card)
            return
        }
        val zone = java.time.ZoneId.of("Europe/Warsaw")
        val times = caught.map { java.time.Instant.ofEpochMilli(it.foundAtMillis).atZone(zone) }
        val hour = times.groupingBy { it.hour }.eachCount().maxByOrNull { it.value }?.key
        val today = times.count { it.toLocalDate() == LocalDate.now(zone) }
        val summary = "Dzisiaj: $today · Najczęściej o %02d:00–%02d:00".format(hour, (hour ?: 0) + 1)
        card.addFull(Ui.text(this, summary, 14f, bold = true, color = Palette.BLUE), 6)
        card.addFull(Ui.text(this, "Wykrycia w historii telefonu: ${caught.size}", 13f, color = pal.secondary), 4)
        card.addFull(Ui.divider(this, 58), 12)
        caught.forEachIndexed { i, c ->
            val free = c.slot.signature in available
            card.addFull(
                slotRow(
                    c.slot, "${longDay(c.slot)} · złapano ${caughtWhen(c.foundAtMillis)}",
                    if (free) "wolny" else "zajęty", active = free, struck = !free,
                    onClick = if (free) ({ startActivity(WebActivity.browse(this, Api.RESERVATION_URL)) }) else null,
                ),
            )
            if (i < caught.size - 1) card.addFull(Ui.divider(this, 72))
        }
        content.addFull(card)
    }

    /** The nearest found slots after the hero (capped), earliest first. */
    private fun renderAvailable() {
        val rest = foundSlots().drop(1)
        if (rest.isEmpty()) return
        val current = store.config?.currentSlotDate
        content.addFull(Ui.sectionTitle(this, "Kolejne wolne terminy", rest.size.toString()), 8)
        val card = Ui.card(this, 6)
        val shown = rest
        shown.forEachIndexed { i, slot ->
            card.addFull(
                slotRow(slot, "${longDay(slot)} · ${slot.examType.label}", Ui.relative(slot.dateTime.toLocalDate()), active = slot.isBetterThan(current)) {
                    startActivity(WebActivity.browse(this, Api.RESERVATION_URL))
                },
            )
            if (i < shown.size - 1) card.addFull(Ui.divider(this, 72))
        }
        content.addFull(card)
        content.addFull(
            Ui.text(this, "Wolne terminy szybko znikają — rezerwuj od razu po powiadomieniu.", 12f, color = pal.secondary)
                .apply { setPadding(dp(6), dp(8), 0, 0) },
        )
    }

    // endregion

    // region Konto

    private fun renderAccountTab() {
        pageTitle("Profil", eyebrow = null)
        content.addFull(Ui.card(this, 4).apply {
            addFull(actionRow(R.drawable.ic_settings, Palette.BLUE, "Ustawienia", null, null) { openSub(TAB_SETTINGS) })
        })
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
            .setMessage("Zatrzymamy radar i usuniemy z telefonu sesję, zapisany login, PKK, ustawienia i historię. Twój dostęp pozostanie na koncie.")
            .setPositiveButton("Wyloguj") { _, _ ->
                Account.signOut(this) { openAuth() }
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setTitle("Usunąć konto?")
            .setMessage("Konto PrawkoRadar zostanie usunięte na zawsze, a niewykorzystany dostęp przepadnie. Usuniemy też dane z tego telefonu (ustawienia, login Profilu Zaufanego).")
            .setPositiveButton("Usuń konto") { _, _ ->
                Account.delete(this) { error ->
                    if (error != null) {
                        Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this, "Konto usunięte", Toast.LENGTH_LONG).show()
                        openAuth()
                    }
                }
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    /** 9,99 zł for 14 days: status, buy, restore. */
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
                "Pierwsze 7 dni od rejestracji gratis, potem 14 dni bez odnawiania",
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
                synchronized(Store.lock) {
                    Session.clear()
                    store.forgetSession()
                }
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
        content.addFull(Ui.topBar(this, "Ustawienia", back = true, onBack = { closeSub() }))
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
        if (!Billing.hasAccess(this)) {
            Toast.makeText(this, "Przedłuż dostęp do radaru w profilu.", Toast.LENGTH_SHORT).show()
            select(TAB_ACCOUNT)
            return
        }
        thread { Checker(applicationContext).run() }
    }

    companion object {
        private const val REQ_NOTIFICATIONS = 1
        private const val REQ_SMS = 2
        const val EXTRA_DEMO = "demo"
        private const val SUB_WHERE_WHEN = "wherewhen"
        const val EXTRA_SCREEN = "screen"
        const val TAB_SLOTS = "terminy"
        const val TAB_MONITORING = "monitoring"
        const val TAB_ACCOUNT = "konto"
        const val TAB_SETTINGS = "ustawienia"
        private val TABS = setOf(TAB_SLOTS, TAB_MONITORING, TAB_ACCOUNT, TAB_SETTINGS)
    }
}
