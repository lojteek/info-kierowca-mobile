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
import android.view.Gravity
import android.view.View
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import io.github.lojteek.ikmobile.Ui.addFull
import io.github.lojteek.ikmobile.Ui.addSpace
import io.github.lojteek.ikmobile.Ui.addWeighted
import io.github.lojteek.ikmobile.Ui.dp
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.ExamType
import io.github.lojteek.ikmobile.core.Slot
import io.github.lojteek.ikmobile.core.searchStartDate
import io.github.lojteek.ikmobile.core.shortWordName
import java.time.LocalDate
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var pal: Palette
    private var slotsAnchor: View? = null
    private var logExpanded = false
    private var initialScreen: String? = null

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        content.removeCallbacks(refreshRunnable)
        content.postDelayed(refreshRunnable, 150)
    }
    private val refreshRunnable = Runnable { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra(EXTRA_DEMO, false) && MonitorService.instance == null) Demo.enable(this)
        initialScreen = intent.getStringExtra(EXTRA_SCREEN)
        store = Store(this)
        pal = Ui.palette(this)
        Ui.styleWindow(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 16), 0, dp(this@MainActivity, 16), dp(this@MainActivity, 32))
        }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        scroll.fitsSystemWindows = true
        setContentView(scroll)
        if (!Demo.active && Build.VERSION.SDK_INT >= 33 && !Notifications.canPost(this)) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
        }
        when (initialScreen) {
            "settings" -> startActivity(Intent(this, SettingsActivity::class.java))
            "notification" -> Demo.postSampleNotification(this)
        }
    }

    override fun onResume() {
        super.onResume()
        store.prefs.registerOnSharedPreferenceChangeListener(listener)
        // Restart the service if it was killed while monitoring was meant to be on.
        if (!Demo.active && store.monitoringEnabled && MonitorService.instance == null) {
            try {
                MonitorService.start(this)
            } catch (e: Exception) {
                store.log("Nie udało się wznowić monitorowania: ${e.message}")
            }
        }
        render()
        if (initialScreen == "slots") {
            initialScreen = null
            scroll.postDelayed({ slotsAnchor?.let { scroll.scrollTo(0, it.top - dp(this, 8)) } }, 300)
        }
    }

    override fun onPause() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(listener)
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        render()
    }

    private fun bestSlot(): Slot? {
        val current = store.config?.currentSlotDate
        return store.hits.firstOrNull { it.isBetterThan(current) }
    }

    private fun render() {
        val y = scroll.scrollY
        content.removeAllViews()
        slotsAnchor = null
        renderHeader()
        if (Demo.active) renderDemoBanner()
        renderHero()
        renderQuickActions()
        bestSlot()?.let { renderBestSlot(it) }
        renderTodo()
        renderCaught()
        renderSlots()
        renderWatch()
        renderLog()
        renderFooter()
        scroll.post { scroll.scrollTo(0, y) }
    }

    /** Logo, name and the settings button. */
    private fun renderHeader() {
        val row = Ui.row(this).apply { setPadding(dp(this@MainActivity, 2), dp(this@MainActivity, 18), 0, dp(this@MainActivity, 14)) }
        row.addView(ImageView(this).apply { setImageResource(R.drawable.logo_mark) }, LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)))
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 12), 0, 0, 0)
        }
        val name = SpannableString("PrawkoRadar").apply {
            setSpan(ForegroundColorSpan(Palette.BLUE), 6, 11, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        titles.addView(Ui.text(this, name, 26f, bold = true).apply { letterSpacing = -0.01f })
        titles.addView(Ui.text(this, "Wcześniejszy egzamin na prawo jazdy", 13f, color = pal.secondary))
        row.addWeighted(titles)
        row.addView(Ui.circleButton(this, R.drawable.ic_settings) { startActivity(Intent(this, SettingsActivity::class.java)) })
        content.addFull(row)
    }

    // region Hero

    private enum class Mood { FOUND, WATCHING, ATTENTION, IDLE }

    private fun mood(outcome: Outcome?): Mood {
        if (!store.monitoringEnabled) return if (outcome == Outcome.SLOT_FOUND) Mood.FOUND else Mood.IDLE
        return when (outcome) {
            Outcome.SLOT_FOUND -> Mood.FOUND
            Outcome.NO_SESSION, Outcome.AUTH_EXPIRED, Outcome.SETUP_INCOMPLETE, Outcome.UNEXPECTED, Outcome.NETWORK_ERROR -> Mood.ATTENTION
            else -> Mood.WATCHING
        }
    }

    private fun renderHero() {
        val outcome = Outcome.entries.firstOrNull { it.name == store.outcome }
        val mood = mood(outcome)
        val colors = when (mood) {
            Mood.FOUND -> intArrayOf(Palette.BLUE, Palette.INDIGO)
            Mood.WATCHING -> intArrayOf(Palette.BLUE, Palette.INDIGO)
            Mood.ATTENTION -> intArrayOf(Palette.ORANGE, Palette.RED)
            Mood.IDLE -> intArrayOf(Palette.SLATE, Palette.SLATE_LIGHT)
        }
        val icon = when (mood) {
            Mood.FOUND -> R.drawable.ic_check
            Mood.WATCHING -> R.drawable.ic_search
            Mood.ATTENTION -> R.drawable.ic_warning
            Mood.IDLE -> R.drawable.ic_pause
        }
        val eyebrow = when (mood) {
            Mood.FOUND -> "ZNALEZIONO TERMIN"
            Mood.WATCHING -> "SZUKAM TERMINÓW"
            Mood.ATTENTION -> "WYMAGA UWAGI"
            Mood.IDLE -> "MONITOROWANIE WYŁĄCZONE"
        }
        val best = bestSlot()
        val title: String
        var subtitle: String
        if (mood == Mood.FOUND && best != null) {
            val d = best.dateTime
            title = "${d.dayOfMonth} ${Ui.MONTHS_LONG[d.monthValue - 1]}, %02d:%02d".format(d.hour, d.minute)
            subtitle = "${best.examType.label} · ${shortWordName(best.wordName)}"
            store.config?.currentSlotDate?.let { current ->
                val gain = Ui.daysFromToday(current) - Ui.daysFromToday(d.toLocalDate())
                if (gain > 0) subtitle += "\n$gain dni wcześniej niż Twój obecny termin"
            }
        } else if (outcome == null) {
            title = "Gotowy do startu"
            subtitle = "Ustaw ośrodki i datę obecnego egzaminu, zaloguj się i naciśnij Start."
        } else {
            title = outcome.label
            subtitle = store.message
        }

        val white = 0xFFFFFFFF.toInt()
        val hero = Ui.column(this, 20)
        hero.background = HeroDrawable(colors, dp(this, 28).toFloat())
        hero.elevation = dp(this, 8).toFloat()
        if (Build.VERSION.SDK_INT >= 28) {
            hero.outlineSpotShadowColor = colors[0]
            hero.outlineAmbientShadowColor = colors[0]
        }
        hero.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(this@MainActivity, 28).toFloat())
            }
        }

        val top = Ui.row(this)
        val found = mood == Mood.FOUND
        val iconCircle = FrameLayout(this).apply {
            background = Ui.rounded(if (found) Palette.MINT else 0x33FFFFFF, dp(this@MainActivity, 27).toFloat())
            addView(Ui.icon(this@MainActivity, icon, if (found) Palette.INDIGO else white, 28), FrameLayout.LayoutParams(dp(this@MainActivity, 28), dp(this@MainActivity, 28), Gravity.CENTER))
        }
        top.addView(iconCircle, LinearLayout.LayoutParams(dp(this, 54), dp(this, 54)))
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 14), 0, 0, 0)
        }
        titles.addView(Ui.text(this, eyebrow, 12f, bold = true, color = if (found) Palette.MINT else 0xDDFFFFFF.toInt()).apply { letterSpacing = 0.08f })
        titles.addView(Ui.text(this, title, 24f, bold = true, color = white).apply { maxLines = 2 })
        top.addWeighted(titles)
        hero.addFull(top)

        if (subtitle.isNotBlank()) hero.addFull(Ui.text(this, subtitle, 15f, color = 0xEEFFFFFF.toInt(), medium = true), 14)

        val chips = FlowLayout(this, dp(this, 8))
        fun chip(res: Int, label: String) {
            chips.addView(Ui.pill(this, res, label, white).apply {
                background = Ui.rounded(0x2EFFFFFF, dp(this@MainActivity, 50).toFloat())
                setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 6), dp(this@MainActivity, 11), dp(this@MainActivity, 6))
            })
        }
        if (store.lastCheckAt > 0) chip(R.drawable.ic_schedule, "Sprawdzono ${Ui.time(store.lastCheckAt)}")
        if (store.monitoringEnabled && store.nextCheckAt > System.currentTimeMillis()) chip(R.drawable.ic_timer, "Następne ${Ui.time(store.nextCheckAt)}")
        if (Session.present()) {
            val expiry = Session.estimatedExpiry(store)
            chip(R.drawable.ic_shield, if (expiry > 0) "Sesja do ${Ui.time(expiry)}" else "Zalogowano")
        } else {
            chip(R.drawable.ic_person, "Niezalogowano")
        }
        if (!Demo.active && Credentials.has(this) && store.autoRelogin) {
            chip(R.drawable.ic_key, if (store.reloginPaused) "Auto-logowanie wstrzymane" else "Auto-logowanie PZ")
        }
        hero.addFull(chips, 16)

        val monitoring = store.monitoringEnabled
        hero.addFull(
            Ui.pillButton(
                this,
                if (monitoring) "Zatrzymaj monitorowanie" else "Rozpocznij monitorowanie",
                if (monitoring) R.drawable.ic_stop else R.drawable.ic_play,
                Ui.rounded(white, dp(this, 50).toFloat()),
                colors[0],
            ) { toggleMonitoring() },
            18,
        )
        content.addFull(hero, 4)
    }

    private fun toggleMonitoring() {
        if (Demo.active) {
            store.monitoringEnabled = !store.monitoringEnabled
            return
        }
        if (store.monitoringEnabled) MonitorService.stop(this) else startMonitoring()
        content.postDelayed({ render() }, 300)
    }

    // endregion

    private fun renderQuickActions() {
        val row = Ui.row(this)
        fun tile(res: Int, label: String, tint: Int, onClick: () -> Unit) {
            val t = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(this@MainActivity, 14), 0, dp(this@MainActivity, 12))
                background = Ui.rounded(pal.card, dp(this@MainActivity, 20).toFloat())
                elevation = dp(this@MainActivity, 1).toFloat()
                addView(Ui.softIcon(this@MainActivity, res, tint))
                addView(Ui.text(this@MainActivity, label, 13f, medium = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(this@MainActivity, 8), 0, 0)
                })
            }
            Ui.clickable(t, dp(this, 20).toFloat(), onClick)
            if (row.childCount > 0) row.addSpace(12)
            row.addWeighted(t)
        }
        tile(R.drawable.ic_refresh, "Sprawdź", Palette.BLUE) { checkNow() }
        tile(R.drawable.ic_calendar, "Rezerwacja", Palette.BLUE) { startActivity(WebActivity.browse(this, Api.RESERVATION_URL)) }
        tile(R.drawable.ic_login, if (Session.present()) "Konto" else "Zaloguj", Palette.BLUE) {
            startActivity(WebActivity.login(this, auto = false))
        }
        content.addFull(row, 18)
    }

    private fun renderBestSlot(slot: Slot) {
        val card = Ui.card(this, 18)
        card.background = Ui.rounded(pal.card, dp(this, 22).toFloat(), Palette.alpha(Palette.GREEN, 0.4f), dp(this, 2))
        val head = Ui.row(this)
        head.addView(Ui.pill(this, R.drawable.ic_star, "NAJLEPSZY TERMIN", Palette.GREEN, filled = true))
        head.addWeighted(View(this))
        head.addView(Ui.text(this, Ui.relative(slot.dateTime.toLocalDate()), 14f, bold = true, color = Palette.GREEN))
        card.addFull(head)

        val body = Ui.row(this)
        body.addView(Ui.dateBadge(this, slot.dateTime.toLocalDate(), true))
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 14), 0, 0, 0)
        }
        val d = slot.dateTime
        info.addView(Ui.text(this, "${Ui.WEEKDAYS[d.dayOfWeek.value - 1].replaceFirstChar { it.uppercase() }}, godz. %02d:%02d".format(d.hour, d.minute), 17f, bold = true))
        info.addView(Ui.text(this, slot.wordName, 14f, color = pal.secondary))
        val pills = Ui.row(this).apply { setPadding(0, dp(this@MainActivity, 6), 0, 0) }
        pills.addView(Ui.pill(this, examIcon(slot.examType), slot.examType.label, Palette.BLUE))
        slot.places?.let {
            pills.addSpace(6)
            pills.addView(Ui.pill(this, R.drawable.ic_seat, "$it wolne", Palette.GREEN))
        }
        info.addView(pills)
        body.addWeighted(info)
        card.addFull(body, 14)

        card.addFull(
            Ui.pillButton(
                this, "Zarezerwuj na info-kierowca.pl", R.drawable.ic_event,
                Ui.gradient(intArrayOf(Palette.GREEN, Palette.TEAL), dp(this, 50).toFloat()), 0xFFFFFFFF.toInt(),
            ) { startActivity(WebActivity.browse(this, Api.RESERVATION_URL)) },
            16,
        )
        content.addFull(card, 18)
    }

    private fun examIcon(type: ExamType) = if (type == ExamType.PRACTICE) R.drawable.ic_car else R.drawable.ic_book

    // region To do

    private data class Todo(val icon: Int, val color: Int, val title: String, val detail: String, val action: () -> Unit)

    @SuppressLint("BatteryLife")
    private fun todos(): List<Todo> {
        val list = mutableListOf<Todo>()
        val config = store.config
        val problems = config?.problems() ?: listOf("numer PKK, ośrodki i rodzaj egzaminu")
        if (problems.isNotEmpty()) {
            list += Todo(R.drawable.ic_settings, Palette.BLUE, "Uzupełnij ustawienia", problems.joinToString(", ")) {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }
        if (!Session.present()) {
            list += Todo(R.drawable.ic_login, Palette.BLUE, "Zaloguj się", "Przez login.gov.pl — Profil Zaufany lub mObywatel") {
                startActivity(WebActivity.login(this, auto = Credentials.has(this)))
            }
        }
        if (Demo.active) return list
        if (!Notifications.canPost(this)) {
            list += Todo(R.drawable.ic_notifications, Palette.BLUE, "Włącz powiadomienia", "Inaczej nie dowiesz się o wolnym terminie") {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }
        }
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            val detail = if (Features.asksBatteryExemption(this)) "Inaczej system może wstrzymywać sprawdzanie w tle"
            else "Ustaw PrawkoRadar na „Bez ograniczeń”, inaczej system może wstrzymywać sprawdzanie"
            list += Todo(R.drawable.ic_battery, Palette.BLUE, "Wyłącz optymalizację baterii", detail) {
                val intent = if (Features.asksBatteryExemption(this)) {
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                }
                startActivity(intent)
            }
        }
        if (!MonitorService.canScheduleExact(this) && Build.VERSION.SDK_INT >= 31) {
            list += Todo(R.drawable.ic_alarm, Palette.BLUE, "Zezwól na „Alarmy i przypomnienia”", "Żeby sprawdzanie odbywało się punktualnie") {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        if (Features.readsSms(this) && Credentials.has(this) && store.autoRelogin &&
            checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED
        ) {
            list += Todo(R.drawable.ic_sms, Palette.BLUE, "Zgoda na odbiór SMS", "Automatyczne logowanie wpisze kod z SMS-a") {
                requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS), REQ_SMS)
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
        if (!Session.present() && MonitorService.instance == null) {
            list += Todo(R.drawable.ic_play, Palette.BLUE, "Zobacz przykład", "Tryb demonstracyjny z przykładowymi danymi") {
                Demo.enable(this)
                recreate()
            }
        }
        return list
    }

    private fun renderTodo() {
        val items = todos()
        if (items.isEmpty()) return
        content.addFull(Ui.sectionTitle(this, "Do zrobienia"), 6)
        val card = Ui.card(this, 6)
        items.forEachIndexed { i, item ->
            val row = Ui.row(this).apply { setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 12), dp(this@MainActivity, 10), dp(this@MainActivity, 12)) }
            row.addView(Ui.iconBadge(this, item.icon, item.color, 34))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@MainActivity, 14), 0, dp(this@MainActivity, 8), 0)
                addView(Ui.text(this@MainActivity, item.title, 15f, medium = true))
                addView(Ui.text(this@MainActivity, item.detail, 13f, color = pal.secondary))
            }
            row.addWeighted(texts)
            row.addView(Ui.icon(this, R.drawable.ic_chevron, pal.tertiary, 20))
            row.background = Ui.rounded(0, dp(this, 16).toFloat())
            Ui.clickable(row, dp(this, 16).toFloat(), item.action)
            card.addFull(row)
            if (i < items.size - 1) card.addFull(Ui.divider(this, 58))
        }
        content.addFull(card)
    }

    // endregion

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
        if (caught.isEmpty()) return
        val available = store.hits.map { it.signature }.toSet()
        content.addFull(Ui.sectionTitle(this, "Ostatnio złapane", if (caught.size > 8) "8 z ${caught.size}" else caught.size.toString()), 6)
        val card = Ui.card(this, 6)
        caught.take(8).forEachIndexed { i, c ->
            val free = c.slot.signature in available
            val d = c.slot.dateTime
            val row = Ui.row(this).apply { setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 11), dp(this@MainActivity, 10), dp(this@MainActivity, 11)) }
            val tint = if (free) Palette.GREEN else Palette.SLATE_LIGHT
            val date = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = Ui.rounded(Palette.alpha(tint, 0.13f), dp(this@MainActivity, 12).toFloat())
                addView(Ui.text(this@MainActivity, d.dayOfMonth.toString(), 17f, bold = true, color = tint).apply { gravity = Gravity.CENTER })
                addView(Ui.text(this@MainActivity, Ui.MONTHS[d.monthValue - 1], 10f, bold = true, color = tint).apply { gravity = Gravity.CENTER })
            }
            row.addView(date, LinearLayout.LayoutParams(dp(this, 46), dp(this, 46)))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@MainActivity, 12), 0, dp(this@MainActivity, 8), 0)
            }
            texts.addView(
                Ui.text(this, "${Ui.WEEKDAYS_SHORT[d.dayOfWeek.value - 1]} %02d:%02d · ${shortWordName(c.slot.wordName)}".format(d.hour, d.minute), 15f, medium = true)
                    .apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END },
            )
            texts.addView(Ui.text(this, "${c.slot.examType.label} · złapano ${caughtWhen(c.foundAtMillis)}", 13f, color = pal.secondary))
            row.addWeighted(texts)
            row.addView(Ui.pill(this, null, if (free) "wolny" else "zajęty", tint, filled = free))
            if (free) {
                row.background = Ui.rounded(0, dp(this, 16).toFloat())
                Ui.clickable(row, dp(this, 16).toFloat()) { startActivity(WebActivity.browse(this, Api.RESERVATION_URL)) }
            }
            card.addFull(row)
            if (i < minOf(caught.size, 8) - 1) card.addFull(Ui.divider(this, 68))
        }
        content.addFull(card)
        content.addFull(
            Ui.text(this, "Wolne terminy szybko znikają — rezerwuj od razu po powiadomieniu.", 12f, color = pal.secondary)
                .apply { setPadding(dp(this@MainActivity, 6), dp(this@MainActivity, 8), 0, 0) },
        )
    }

    private fun renderSlots() {
        val hits = store.hits
        val current = store.config?.currentSlotDate
        val title = Ui.sectionTitle(this, "Znalezione terminy", if (hits.isEmpty()) null else hits.size.toString())
        content.addFull(title, 6)
        slotsAnchor = title
        if (hits.isEmpty()) {
            val empty = Ui.card(this, 20).apply { gravity = Gravity.CENTER_HORIZONTAL }
            empty.addView(Ui.softIcon(this, R.drawable.ic_calendar, Palette.SLATE_LIGHT, 56))
            empty.addView(Ui.text(this, "Tu pojawią się wolne terminy", 16f, bold = true).apply { setPadding(0, dp(this@MainActivity, 10), 0, 2) })
            empty.addView(Ui.text(this, "Powiadomię Cię, gdy znajdę termin wcześniejszy niż Twój obecny.", 13f, color = pal.secondary).apply { gravity = Gravity.CENTER })
            content.addFull(empty)
            return
        }
        for ((i, slot) in hits.take(30).withIndex()) {
            val better = slot.isBetterThan(current)
            val card = Ui.card(this, 12)
            card.orientation = LinearLayout.HORIZONTAL
            card.gravity = Gravity.CENTER_VERTICAL
            card.addView(Ui.dateBadge(this, slot.dateTime.toLocalDate(), better))
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@MainActivity, 14), 0, dp(this@MainActivity, 6), 0)
            }
            val d = slot.dateTime
            val line = Ui.row(this)
            line.addView(Ui.text(this, "${Ui.WEEKDAYS_SHORT[d.dayOfWeek.value - 1]} %02d:%02d".format(d.hour, d.minute), 17f, bold = true))
            if (better) {
                line.addSpace(6)
                line.addView(Ui.icon(this, R.drawable.ic_star, Palette.AMBER, 16))
            }
            info.addView(line)
            info.addView(Ui.text(this, shortWordName(slot.wordName), 14f, color = pal.secondary).apply { maxLines = 1 })
            val pills = FlowLayout(this, dp(this, 6)).apply { setPadding(0, dp(this@MainActivity, 5), 0, 0) }
            pills.addView(Ui.pill(this, examIcon(slot.examType), slot.examType.label, if (better) Palette.BLUE else pal.secondary))
            slot.places?.let { pills.addView(Ui.pill(this, R.drawable.ic_seat, it.toString(), if (better) Palette.GREEN else pal.secondary)) }
            pills.addView(Ui.pill(this, null, Ui.relative(d.toLocalDate()), pal.secondary))
            info.addView(pills)
            card.addWeighted(info)
            card.addView(Ui.icon(this, R.drawable.ic_chevron, pal.tertiary, 20))
            if (!better) card.alpha = 0.72f
            Ui.clickable(card, dp(this, 22).toFloat()) { startActivity(WebActivity.browse(this, Api.RESERVATION_URL)) }
            content.addFull(card, if (i == 0) 0 else 10)
        }
    }

    private fun renderWatch() {
        val config = store.config ?: return
        content.addFull(Ui.sectionTitle(this, "Obserwujesz"), 6)
        val card = Ui.card(this, 16)
        val chips = FlowLayout(this, dp(this, 8))
        config.organizationIds.forEach { chips.addView(Ui.pill(this, R.drawable.ic_location, Catalog.centerName(this, it), Palette.BLUE)) }
        card.addFull(chips)
        card.addFull(Ui.divider(this), 14)
        fun row(res: Int, color: Int, title: String, value: String) {
            val r = Ui.row(this).apply { setPadding(0, dp(this@MainActivity, 12), 0, 0) }
            r.addView(Ui.iconBadge(this, res, color, 28))
            r.addWeighted(Ui.text(this, title, 15f).apply { setPadding(dp(this@MainActivity, 12), 0, 0, 0) })
            r.addView(Ui.text(this, value, 15f, medium = true, color = pal.secondary).apply { gravity = Gravity.END })
            card.addFull(r)
        }
        row(R.drawable.ic_event, Palette.BLUE, "Obecny termin", config.currentSlotDate?.let { Ui.date(it) } ?: "brak")
        row(R.drawable.ic_calendar, Palette.BLUE, "Szukam od", Ui.date(searchStartDate(config.searchStartDate, LocalDate.now())))
        row(R.drawable.ic_schedule, Palette.BLUE, "Godziny", "${config.earliestHour}:00 – ${config.latestHour}:00")
        row(
            if (ExamType.PRACTICE in config.examTypes) R.drawable.ic_car else R.drawable.ic_book, Palette.BLUE, "Egzamin",
            config.examTypes.map { it.label }.sorted().joinToString(" i "),
        )
        val cat = Catalog.categories(this).firstOrNull { it.id == config.category }
        if (cat != null) row(R.drawable.ic_info, Palette.BLUE, "Kategoria", cat.code)
        content.addFull(card)
    }

    private fun renderLog() {
        val log = store.recentLog().take(20)
        if (log.isEmpty()) return
        val card = Ui.card(this, 16)
        val head = Ui.row(this)
        head.addView(Ui.icon(this, R.drawable.ic_history, Palette.BLUE, 22))
        head.addWeighted(Ui.text(this, "Dziennik", 15f, medium = true).apply { setPadding(dp(this@MainActivity, 10), 0, 0, 0) })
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

    private fun renderFooter() {
        val row = Ui.row(this).apply {
            gravity = Gravity.TOP
            setPadding(dp(this@MainActivity, 6), dp(this@MainActivity, 16), dp(this@MainActivity, 6), 0)
        }
        row.addView(Ui.icon(this, R.drawable.ic_info, Palette.SLATE_LIGHT, 18))
        row.addWeighted(
            Ui.text(
                this,
                "Sprawdzam w tle co kilka minut, także przy wyłączonym ekranie. Sesja info-kierowca.pl trwa ok. godzinę — " +
                    if (Features.readsSms(this)) "potem zaloguję się ponownie przez Profil Zaufany i sam wpiszę kod z SMS-a."
                    else "potem przypomnę o logowaniu, a login i hasło wpiszę za Ciebie.",
                12f, color = pal.secondary,
            ).apply { setPadding(dp(this@MainActivity, 10), 0, 0, 0) },
        )
        content.addFull(row)
    }

    private fun renderDemoBanner() {
        val banner = Ui.row(this).apply {
            background = Ui.rounded(Palette.alpha(Palette.INDIGO, 0.13f), dp(this@MainActivity, 50).toFloat())
            setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 10), dp(this@MainActivity, 14), dp(this@MainActivity, 10))
        }
        banner.addView(Ui.icon(this, R.drawable.ic_play, Palette.INDIGO, 18))
        banner.addWeighted(Ui.text(this, "Tryb demonstracyjny — przykładowe dane", 13f, medium = true).apply { setPadding(dp(this@MainActivity, 8), 0, 0, 0) })
        banner.addView(Ui.text(this, "Zakończ", 13f, bold = true, color = Palette.INDIGO).apply {
            setOnClickListener {
                Demo.disable()
                recreate()
            }
        })
        content.addFull(banner, 0)
        content.addSpace(14)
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
    }
}
