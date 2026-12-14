package io.github.lojteek.ikmobile

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import io.github.lojteek.ikmobile.Ui.addFull
import io.github.lojteek.ikmobile.Ui.addWeighted
import io.github.lojteek.ikmobile.core.ExamType
import io.github.lojteek.ikmobile.core.StaticData

/** First run: connect info-kierowca.pl, then what and where to watch. */
class OnboardingActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var pal: Palette
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private var step = 0
    private var profileFetched = false
    private val centers = mutableListOf<Int>()

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        if (requestCode == Nearby.REQUEST) nearby.resume()
        else super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    private val nearby by lazy { Nearby(this) }

    override fun onDestroy() {
        nearby.cancel()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (step > 0) go(step - 1) else finish()
            }
        })
        store = Store(this)
        pal = Ui.palette(this)
        Ui.styleWindow(this)
        if (store.config == null) store.config = Store.emptyConfig()
        centers += store.config!!.organizationIds
        step = intent.getIntExtra(EXTRA_STEP, savedInstanceState?.getInt(EXTRA_STEP) ?: 0)

        topBar = Ui.row(this).apply { setPadding(dp(12), dp(12), dp(20), dp(4)) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(24))
        }
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(content) }
        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), dp(18))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addFull(topBar)
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addFull(bottomBar)
        }
        setContentView(root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(EXTRA_STEP, step)
    }

    override fun onResume() {
        super.onResume()
        render()
        // Just connected: fill in the PKK number and category from the account.
        if (Session.present() && !profileFetched && store.config?.profileNumber.isNullOrBlank()) {
            profileFetched = true
            ConfigUi.fetchProfile(this, quiet = true) { profile ->
                if (profile != null) {
                    val category = StaticData.categoryIdForName(Catalog.categories(this), profile.categoryName)
                    store.editConfig { it.copy(profileNumber = profile.pkkNumber, category = category ?: it.category) }
                    render()
                }
            }
        }
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun go(to: Int) {
        step = to
        render()
        scroll.scrollTo(0, 0)
    }

    private fun render() {
        renderTop()
        content.removeAllViews()
        bottomBar.removeAllViews()
        when (step) {
            0 -> stepConnect()
            1 -> stepCenters()
            2 -> stepExam()
            else -> stepWhen()
        }
    }

    /** Back arrow and four progress segments. */
    private fun renderTop() {
        topBar.removeAllViews()
        val back = FrameLayout(this).apply {
            if (step > 0) {
                addView(Ui.icon(this@OnboardingActivity, R.drawable.ic_back, pal.text, 24), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
                background = Ui.rounded(0, dp(22).toFloat())
                Ui.clickable(this, dp(22).toFloat()) { go(step - 1) }
            }
        }
        topBar.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        val bars = Ui.row(this).apply { setPadding(dp(8), 0, 0, 0) }
        for (i in 0 until STEPS) {
            val bar = View(this).apply { background = Ui.rounded(if (i <= step) Palette.BLUE else pal.divider, dp(3).toFloat()) }
            bars.addView(bar, LinearLayout.LayoutParams(0, dp(6), 1f).apply { if (i > 0) leftMargin = dp(6) })
        }
        topBar.addWeighted(bars)
    }

    private fun heading(eyebrow: String, title: String, text: String) {
        content.addFull(Ui.text(this, eyebrow.uppercase(), 12.5f, bold = true, color = Palette.BLUE).apply { letterSpacing = 0.08f }, 14)
        content.addFull(Ui.text(this, title, 28f, bold = true).apply { letterSpacing = -0.01f }, 4)
        content.addFull(Ui.text(this, text, 15f, color = pal.secondary), 6)
    }

    private fun primary(label: String, enabled: Boolean = true, onClick: () -> Unit) {
        bottomBar.addFull(
            Ui.pillButton(this, label, null, Ui.gradient(intArrayOf(Palette.BLUE, Palette.INDIGO), dp(50).toFloat()), 0xFFFFFFFF.toInt()) {
                if (enabled) onClick()
            }.apply { alpha = if (enabled) 1f else 0.45f },
        )
    }

    private fun secondary(label: String, onClick: () -> Unit) {
        bottomBar.addFull(Ui.text(this, label, 15f, medium = true, color = Palette.BLUE).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(4))
            setOnClickListener { onClick() }
        })
    }

    // Step 1: info-kierowca.pl.
    private fun stepConnect() {
        heading("Krok 1 z $STEPS", "Połącz info-kierowca.pl", "Terminy sprawdzam na Twoim koncie info-kierowca.pl — tak samo, jak robisz to w przeglądarce.")
        val connected = Session.present()
        val card = Ui.card(this, 18)
        val head = Ui.row(this)
        head.addView(Ui.softIcon(this, if (connected) R.drawable.ic_check else R.drawable.ic_shield, if (connected) Palette.GREEN else Palette.BLUE, 48))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        texts.addView(Ui.text(this, if (connected) "Połączono" else "Logowanie przez login.gov.pl", 17f, bold = true, color = if (connected) Palette.GREEN else pal.text))
        texts.addView(Ui.text(this, if (connected) "Konto info-kierowca.pl jest połączone." else "Profil Zaufany, mObywatel lub bankowość.", 13.5f, color = pal.secondary))
        head.addWeighted(texts)
        card.addFull(head)
        listOf(
            R.drawable.ic_lock to "Nie znamy Twojego hasła — logujesz się na stronie rządowej.",
            R.drawable.ic_search to "Szukam tylko terminów; nic nie rezerwuję bez Ciebie.",
            R.drawable.ic_key to "Później możesz włączyć automatyczne logowanie (zakładka Profil).",
        ).forEach { (icon, line) ->
            val r = Ui.row(this).apply { gravity = Gravity.TOP; setPadding(0, dp(14), 0, 0) }
            r.addView(Ui.icon(this, icon, Palette.BLUE, 20))
            r.addWeighted(Ui.text(this, line, 14f).apply { setPadding(dp(12), 0, 0, 0) })
            card.addFull(r)
        }
        content.addFull(card, 22)
        if (connected) {
            primary("Dalej") { go(1) }
        } else {
            primary("Połącz konto") { startActivity(WebActivity.login(this, auto = false)) }
            secondary("Zrobię to później") { go(1) }
        }
    }

    // Step 2: centers.
    private fun stepCenters() {
        heading("Krok 2 z $STEPS", "Gdzie zdajesz?", "Wybierz do 3 ośrodków WORD. Jedno sprawdzenie obejmuje wszystkie.")
        val count = Ui.text(this, "", 14f, medium = true, color = Palette.BLUE)
        content.addFull(count, 10)
        fun updateCount() {
            count.text = if (centers.isEmpty()) "Nie wybrano ośrodka" else "Wybrano ${centers.size} z 3"
            count.setTextColor(if (centers.isEmpty()) pal.secondary else Palette.BLUE)
        }
        updateCount()
        content.addFull(ConfigUi.centerPicker(this, nearby, centers) {
            updateCount()
            store.editConfig { it.copy(organizationIds = centers.toList()) }
            renderCentersButton()
        }, 12)
        renderCentersButton()
    }

    private fun renderCentersButton() {
        if (step != 1) return
        bottomBar.removeAllViews()
        primary(if (centers.isEmpty()) "Wybierz ośrodek" else "Dalej", enabled = centers.isNotEmpty()) { go(2) }
    }

    // Step 3: exam, category, PKK.
    private fun stepExam() {
        heading("Krok 3 z $STEPS", "Jaki egzamin?", "Powiadomię Cię tylko o egzaminach, które Cię interesują.")
        val config = store.config ?: Store.emptyConfig()

        content.addFull(label("Egzamin"), 18)
        val types = Ui.row(this)
        fun typeCard(type: ExamType, icon: Int, title: String, sub: String) {
            val on = type in config.examTypes
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(16))
                background = Ui.rounded(if (on) Palette.alpha(Palette.BLUE, 0.1f) else pal.card, dp(20).toFloat(), if (on) Palette.BLUE else pal.divider, dp(2))
                addView(Ui.icon(this@OnboardingActivity, icon, if (on) Palette.BLUE else pal.secondary, 28))
                addView(Ui.text(this@OnboardingActivity, title, 17f, bold = true, color = if (on) Palette.BLUE else pal.text).apply { setPadding(0, dp(10), 0, 0) })
                addView(Ui.text(this@OnboardingActivity, sub, 13f, color = pal.secondary))
            }
            Ui.clickable(card, dp(20).toFloat()) {
                store.editConfig { c ->
                    val next = if (on) c.examTypes - type else c.examTypes + type
                    c.copy(examTypes = next.ifEmpty { c.examTypes })
                }
                render()
            }
            if (types.childCount > 0) types.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
            types.addWeighted(card)
        }
        typeCard(ExamType.PRACTICE, R.drawable.ic_car, "Praktyka", "jazda po mieście")
        typeCard(ExamType.THEORETICAL, R.drawable.ic_book, "Teoria", "test na komputerze")
        content.addFull(types, 8)

        content.addFull(label("Kategoria"), 22)
        val chips = FlowLayout(this, dp(8))
        val popular = listOf("B", "A", "AM", "A2", "C", "B+E", "D", "T")
        val categories = Catalog.categories(this)
        val shown = categories.filter { it.code in popular || it.id == config.category }.sortedBy { popular.indexOf(it.code).let { i -> if (i < 0) 99 else i } }
        shown.forEach { cat ->
            val on = cat.id == config.category
            chips.addView(Ui.text(this, cat.code, 16f, bold = true, color = if (on) 0xFFFFFFFF.toInt() else pal.text).apply {
                gravity = Gravity.CENTER
                minWidth = dp(56)
                setPadding(dp(16), dp(11), dp(16), dp(11))
                background = if (on) Ui.gradient(intArrayOf(Palette.BLUE, Palette.INDIGO), dp(14).toFloat())
                else Ui.rounded(pal.card, dp(14).toFloat(), pal.divider, dp(1))
                setOnClickListener { store.editConfig { it.copy(category = cat.id) }; render() }
            })
        }
        chips.addView(Ui.text(this, "Inna…", 15f, medium = true, color = Palette.BLUE).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnClickListener { ConfigUi.pickCategory(this@OnboardingActivity, config.category) { id -> store.editConfig { it.copy(category = id) }; render() } }
        })
        content.addFull(chips, 8)
        val catCode = ConfigUi.categoryCode(this, config.category)
        content.addFull(Ui.text(this, "$catCode — ${ConfigUi.categoryName(catCode)}", 13f, color = pal.secondary).apply { setPadding(dp(4), 0, 0, 0) }, 8)

        content.addFull(label("Numer PKK"), 22)
        val pkkCard = Ui.card(this, 4)
        pkkCard.addFull(
            ConfigUi.row(this, R.drawable.ic_person, "PKK", config.profileNumber.ifBlank { "Uzupełnij" }, if (config.profileNumber.isBlank()) Palette.ORANGE else null) {
                ConfigUi.editPkk(this, config.profileNumber) { pkk, category ->
                    store.editConfig { it.copy(profileNumber = pkk, category = category ?: it.category) }
                    render()
                }
            },
        )
        content.addFull(pkkCard, 8)
        content.addFull(
            Ui.text(
                this,
                if (Session.present()) "Pobrałem go z Twojego konta info-kierowca.pl — sprawdź, czy się zgadza." else "Po połączeniu konta info-kierowca.pl uzupełnię go sam.",
                12.5f, color = pal.secondary,
            ).apply { setPadding(dp(4), 0, 0, 0) },
            8,
        )

        val ok = config.examTypes.isNotEmpty() && config.category > 0 && config.profileNumber.isNotBlank()
        primary(if (config.profileNumber.isBlank()) "Uzupełnij numer PKK" else "Dalej", enabled = ok) { go(3) }
    }

    // Step 4: dates and hours.
    private fun stepWhen() {
        heading("Krok 4 z $STEPS", "Kiedy?", "Szukam terminów wcześniejszych niż Twój obecny. Oba pola są opcjonalne.")
        val config = store.config ?: Store.emptyConfig()
        val card = Ui.card(this, 4)
        card.addFull(ConfigUi.row(this, R.drawable.ic_event, "Mój obecny termin", config.currentSlotDate?.let { Ui.date(it) } ?: "nie mam") {
            ConfigUi.pickDate(this, "Obecny termin egzaminu", config.currentSlotDate, "Nie mam") { d -> store.editConfig { it.copy(currentSlotDate = d) }; render() }
        })
        card.addFull(Ui.divider(this, 56))
        card.addFull(ConfigUi.row(this, R.drawable.ic_schedule, "Godziny", ConfigUi.hoursLabel(config.earliestHour, config.latestHour)) {
            ConfigUi.pickHours(this, config.earliestHour, config.latestHour) { from, to -> store.editConfig { it.copy(earliestHour = from, latestHour = to) }; render() }
        })
        card.addFull(Ui.divider(this, 56))
        card.addFull(ConfigUi.row(this, R.drawable.ic_calendar, "Szukaj od", config.searchStartDate?.let { Ui.date(it) } ?: "jak najwcześniej") {
            ConfigUi.pickDate(this, "Szukaj od dnia", config.searchStartDate, "Jak najwcześniej") { d -> store.editConfig { it.copy(searchStartDate = d) }; render() }
        })
        content.addFull(card, 20)

        val summary = Ui.card(this, 18).apply { background = Ui.rounded(Palette.alpha(Palette.BLUE, 0.08f), dp(22).toFloat()) }
        summary.addFull(Ui.text(this, "Radar będzie szukał", 13f, bold = true, color = Palette.BLUE))
        summary.addFull(Ui.text(this, ConfigUi.summary(this), 17f, bold = true), 4)
        summary.addFull(Ui.text(this, "Sprawdzam bez przerwy, w tle — dostaniesz powiadomienie, gdy pojawi się wcześniejszy termin.", 13.5f, color = pal.secondary), 6)
        content.addFull(summary, 18)

        primary("Włącz radar") { finishSetup() }
    }

    private fun label(text: String) = Ui.text(this, text, 15f, bold = true).apply { setPadding(dp(4), 0, 0, 0) }

    private fun finishSetup() {
        val problems = store.config?.problems().orEmpty()
        if (problems.isNotEmpty()) {
            Toast.makeText(this, problems.joinToString("\n"), Toast.LENGTH_LONG).show()
            return
        }
        store.onboarded = true
        store.tab = "monitoring"
        store.log("Zapisano ustawienia")
        if (!Demo.active && Billing.hasAccess(this) && !store.monitoringEnabled) {
            store.authNotified = false
            try {
                MonitorService.start(this)
            } catch (e: Exception) {
                store.log("Nie udało się uruchomić monitorowania: ${e.message}")
            }
        }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    companion object {
        const val EXTRA_STEP = "step"
        private const val STEPS = 4
    }
}
