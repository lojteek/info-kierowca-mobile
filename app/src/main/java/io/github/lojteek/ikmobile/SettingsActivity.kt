package io.github.lojteek.ikmobile

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.os.Bundle
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.view.View
import io.github.lojteek.ikmobile.Ui.addFull
import io.github.lojteek.ikmobile.Ui.addWeighted
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.ExamType
import io.github.lojteek.ikmobile.core.MonitorConfig
import io.github.lojteek.ikmobile.core.StaticData
import java.time.LocalDate
import kotlin.concurrent.thread

class SettingsActivity : Activity() {
    private lateinit var store: Store

    private lateinit var pkk: EditText
    private lateinit var category: Spinner
    private lateinit var theory: Switch
    private lateinit var practice: Switch
    private lateinit var currentDateButton: TextView
    private lateinit var startDateButton: TextView
    private lateinit var hourFrom: EditText
    private lateinit var hourTo: EditText
    private lateinit var interval: EditText
    private lateinit var autoRelogin: Switch
    private lateinit var pzUser: EditText
    private lateinit var pzPass: EditText
    private lateinit var pzState: TextView

    private var selectedCenters = mutableListOf<Int>()
    private var currentSlotDate: LocalDate? = null
    private var searchStartDate: LocalDate? = null

    private lateinit var pal: Palette

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        pal = Ui.palette(this)
        Ui.styleWindow(this)
        val config = store.config
        val categories = Catalog.categories(this)
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(32))
        }
        val saveTop = Ui.text(this, "Zapisz", 16f, bold = true, color = Palette.BLUE).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = Ui.rounded(Palette.alpha(Palette.BLUE, 0.12f), dp(50).toFloat())
            setOnClickListener { save() }
        }
        c.addFull(Ui.topBar(this, "Ustawienia", back = true, trailing = saveTop)).also { it.setPadding(0, dp(14), 0, dp(6)) }

        // Exam.
        section(c, "Twój egzamin")
        val exam = Ui.card(this, 14)
        pkk = field("Numer PKK (20 cyfr)", InputType.TYPE_CLASS_NUMBER).apply {
            setText(config?.profileNumber?.takeIf { it.isNotBlank() } ?: store.prefs.getString("prefill_pkk", "") ?: "")
        }
        exam.addFull(labeled(R.drawable.ic_person, Palette.BLUE, "Numer PKK", pkk))
        exam.addFull(secondaryButton("Pobierz PKK i kategorię z konta", R.drawable.ic_login) { fetchProfiles() }, 10)
        category = Spinner(this).apply {
            adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, categories.map { it.label })
            val wanted = config?.category ?: store.prefs.getInt("prefill_category", 5)
            setSelection(categories.indexOfFirst { it.id == wanted }.coerceAtLeast(0))
            background = Ui.rounded(pal.cardAlt, dp(14).toFloat())
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        exam.addFull(labeled(R.drawable.ic_car, Palette.TEAL, "Kategoria", category), 14)
        exam.addFull(Ui.divider(this), 14)
        theory = switch(config?.examTypes?.contains(ExamType.THEORETICAL) ?: true)
        practice = switch(config?.examTypes?.contains(ExamType.PRACTICE) ?: false)
        exam.addFull(switchRow(R.drawable.ic_book, Palette.ORANGE, "Egzamin teoretyczny", theory), 6)
        exam.addFull(switchRow(R.drawable.ic_car, Palette.GREEN, "Egzamin praktyczny", practice))
        c.addFull(exam)

        // Centers.
        section(c, "Ośrodki WORD (maks. ${Api.MAX_WATCHED_CENTERS})")
        val centersCard = Ui.card(this, 14)
        selectedCenters = config?.organizationIds?.toMutableList() ?: mutableListOf()
        centersChips = FlowLayout(this, dp(8))
        centersCard.addFull(centersChips)
        centersCard.addFull(secondaryButton("Wybierz ośrodki (do ${Api.MAX_WATCHED_CENTERS})", R.drawable.ic_location) { pickCenters() }, 12)
        c.addFull(centersCard)
        updateCentersButton()

        // Dates.
        section(c, "Terminy")
        val dates = Ui.card(this, 14)
        currentSlotDate = config?.currentSlotDate
        searchStartDate = config?.searchStartDate
        currentDateButton = dateValue { pickDate(currentSlotDate) { currentSlotDate = it; updateDateButtons() } }
        dates.addFull(dateRow(R.drawable.ic_event, Palette.RED, "Obecny termin", currentDateButton) { currentSlotDate = null; updateDateButtons() })
        dates.addFull(hint("Powiadomię tylko o wcześniejszych. Puste = każdy pasujący termin."))
        startDateButton = dateValue { pickDate(searchStartDate) { searchStartDate = it; updateDateButtons() } }
        dates.addFull(dateRow(R.drawable.ic_calendar, Palette.INDIGO, "Szukaj od", startDateButton) { searchStartDate = null; updateDateButtons() }, 10)
        dates.addFull(hint("Opcjonalnie; serwis pozwala szukać od pojutrza."))
        updateDateButtons()
        dates.addFull(Ui.divider(this), 12)

        hourFrom = numberField((config?.earliestHour ?: 0).toString())
        hourTo = numberField((config?.latestHour ?: 24).toString())
        val hours = Ui.row(this)
        hours.addWeighted(hourFrom)
        hours.addView(Ui.text(this, "–", 18f, bold = true, color = pal.secondary).apply { setPadding(dp(10), 0, dp(10), 0) })
        hours.addWeighted(hourTo)
        dates.addFull(labeled(R.drawable.ic_schedule, Palette.AMBER, "Godziny egzaminu (od – do)", hours), 12)
        interval = numberField(((config?.pollIntervalSeconds ?: Api.DEFAULT_POLL_INTERVAL_SECONDS) / 60).toString())
        dates.addFull(labeled(R.drawable.ic_timer, Palette.SLATE, "Sprawdzaj co (minut, 5–30)", interval), 12)
        dates.addFull(hint("Serwis pozwala na ok. 10 wyszukiwań na godzinę."))
        c.addFull(dates)

        // Profil Zaufany.
        section(c, "Automatyczne logowanie")
        val pz = Ui.card(this, 14)
        pz.addFull(
            hint(
                "Sesja info-kierowca.pl wygasa po ok. godzinie. " +
                    (
                        if (Features.readsSms(this)) {
                            "Z zapisanym loginem Profilu Zaufanego aplikacja loguje się sama w tle i odczytuje kod z SMS-a, który przychodzi na ten telefon. "
                        } else {
                            "Z zapisanym loginem Profilu Zaufanego aplikacja sama przeklika logowanie i wpisze login i hasło — Ty podajesz tylko kod z SMS-a. "
                        }
                        ) +
                    "Hasło jest szyfrowane kluczem z Android Keystore i nie opuszcza telefonu.",
            ).apply { setPadding(0, 0, 0, dp(10)) },
        )
        autoRelogin = switch(store.autoRelogin)
        pz.addFull(switchRow(R.drawable.ic_key, Palette.INDIGO, "Loguj automatycznie", autoRelogin))
        pzState = Ui.text(this, "", 13f, medium = true)
        pz.addFull(pzState, 8)
        pzUser = field("Login lub e-mail Profilu Zaufanego", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        pzPass = field("Hasło", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        pz.addFull(pzUser, 10)
        pz.addFull(pzPass, 8)
        val pzButtons = Ui.row(this)
        pzButtons.addWeighted(secondaryButton("Zapisz dane", R.drawable.ic_check) { saveCredentials() })
        pzButtons.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        pzButtons.addWeighted(secondaryButton("Usuń", R.drawable.ic_close, Palette.RED) {
            Credentials.clear(this)
            updatePzState()
        })
        pz.addFull(pzButtons, 12)
        c.addFull(pz)
        updatePzState()

        c.addFull(
            Ui.pillButton(
                this, "Wyloguj (usuń sesję)", R.drawable.ic_logout, Ui.rounded(Palette.alpha(Palette.RED, 0.12f), dp(50).toFloat()), Palette.RED,
            ) {
                Session.clear()
                store.sessionCapturedAt = 0
                store.log("Sesja usunięta")
                Toast.makeText(this, "Wylogowano", Toast.LENGTH_SHORT).show()
            },
            20,
        )
        c.addFull(
            Ui.pillButton(
                this, "Zapisz ustawienia", R.drawable.ic_check,
                Ui.gradient(intArrayOf(Palette.BLUE, Palette.INDIGO), dp(50).toFloat()), 0xFFFFFFFF.toInt(),
            ) { save() },
            12,
        )

        setContentView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; fitsSystemWindows = true; addView(c) })
    }

    private lateinit var centersChips: FlowLayout

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun section(parent: LinearLayout, title: String) {
        parent.addFull(
            Ui.text(this, title.uppercase(), 13f, bold = true, color = pal.secondary).apply {
                letterSpacing = 0.06f
                setPadding(dp(6), dp(18), 0, dp(8))
            },
        )
    }

    private fun hint(value: String) = Ui.text(this, value, 12.5f, color = pal.secondary).apply { setPadding(dp(4), dp(6), 0, 0) }

    private fun field(hintText: String, type: Int) = EditText(this).apply {
        hint = hintText
        inputType = type
        setTextColor(pal.text)
        setHintTextColor(pal.tertiary)
        textSize = 16f
        background = Ui.rounded(pal.cardAlt, dp(14).toFloat())
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun numberField(value: String) = field("", InputType.TYPE_CLASS_NUMBER).apply {
        setText(value)
        gravity = android.view.Gravity.CENTER
    }

    private fun switch(checked: Boolean) = Switch(this).apply {
        isChecked = checked
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = android.content.res.ColorStateList(states, intArrayOf(Palette.BLUE, 0xFFFFFFFF.toInt()))
        trackTintList = android.content.res.ColorStateList(states, intArrayOf(Palette.alpha(Palette.BLUE, 0.5f), pal.tertiary))
    }

    private fun switchRow(icon: Int, color: Int, label: String, sw: Switch): LinearLayout = Ui.row(this).apply {
        setPadding(0, dp(6), 0, dp(6))
        addView(Ui.iconBadge(this@SettingsActivity, icon, color, 30))
        addWeighted(Ui.text(this@SettingsActivity, label, 16f).apply { setPadding(dp(12), 0, 0, 0) })
        addView(sw)
        setOnClickListener { sw.toggle() }
    }

    private fun labeled(icon: Int, color: Int, label: String, control: android.view.View): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val head = Ui.row(this@SettingsActivity)
            head.addView(Ui.iconBadge(this@SettingsActivity, icon, color, 26))
            head.addWeighted(Ui.text(this@SettingsActivity, label, 14f, medium = true).apply { setPadding(dp(10), 0, 0, 0) })
            addFull(head)
            addFull(control, 8)
        }

    private fun secondaryButton(label: String, icon: Int, tint: Int = Palette.BLUE, onClick: () -> Unit) =
        Ui.pillButton(this, label, icon, Ui.rounded(Palette.alpha(tint, 0.12f), dp(50).toFloat()), tint, onClick).apply {
            setPadding(dp(14), dp(11), dp(14), dp(11))
        }

    private fun dateValue(onClick: () -> Unit) = Ui.text(this, "", 15f, bold = true, color = Palette.BLUE).apply {
        background = Ui.rounded(Palette.alpha(Palette.BLUE, 0.1f), dp(12).toFloat())
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setOnClickListener { onClick() }
    }

    private fun dateRow(icon: Int, color: Int, label: String, value: TextView, onClear: () -> Unit): LinearLayout =
        Ui.row(this).apply {
            addView(Ui.iconBadge(this@SettingsActivity, icon, color, 30))
            addWeighted(Ui.text(this@SettingsActivity, label, 16f).apply { setPadding(dp(12), 0, 0, 0) })
            addView(value)
            val clear = Ui.icon(this@SettingsActivity, R.drawable.ic_close, pal.tertiary, 20).apply {
                setPadding(dp(2), dp(2), dp(2), dp(2))
                setOnClickListener { onClear() }
            }
            addView(clear, LinearLayout.LayoutParams(dp(32), dp(32)).apply { leftMargin = dp(6) })
        }

    private fun updateDateButtons() {
        currentDateButton.text = currentSlotDate?.let { Ui.date(it) } ?: "nie podano"
        startDateButton.text = searchStartDate?.let { Ui.date(it) } ?: "jak najwcześniej"
    }

    private fun pickDate(initial: LocalDate?, onPicked: (LocalDate) -> Unit) {
        val d = initial ?: LocalDate.now().plusDays(2)
        DatePickerDialog(this, { _, y, m, day -> onPicked(LocalDate.of(y, m + 1, day)) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
    }

    private fun updateCentersButton() {
        centersChips.removeAllViews()
        if (selectedCenters.isEmpty()) {
            centersChips.addView(Ui.text(this, "Nie wybrano jeszcze ośrodka", 14f, color = pal.secondary))
        }
        selectedCenters.forEach { centersChips.addView(Ui.pill(this, R.drawable.ic_location, Catalog.centerName(this, it), Palette.BLUE)) }
    }

    private fun pickCenters() {
        val all = Catalog.centers(this)
        val labels = all.map { if (it.location.isNotBlank() && !it.name.contains(it.location)) "${it.name} (${it.location})" else it.name }.toTypedArray()
        val checked = all.map { it.id in selectedCenters }.toBooleanArray()
        val chosen = selectedCenters.toMutableList()
        AlertDialog.Builder(this)
            .setTitle("Wybierz do ${Api.MAX_WATCHED_CENTERS} ośrodków")
            .setMultiChoiceItems(labels, checked) { dialog, which, isChecked ->
                val id = all[which].id
                if (isChecked) {
                    if (chosen.size >= Api.MAX_WATCHED_CENTERS) {
                        (dialog as AlertDialog).listView.setItemChecked(which, false)
                        checked[which] = false
                        Toast.makeText(this, "Najwyżej ${Api.MAX_WATCHED_CENTERS} ośrodki", Toast.LENGTH_SHORT).show()
                    } else if (id !in chosen) chosen.add(id)
                } else chosen.remove(id)
            }
            .setPositiveButton("OK") { _, _ ->
                selectedCenters = chosen
                updateCentersButton()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    private fun updatePzState() {
        val saved = Credentials.has(this)
        pzState.text = if (saved) "✓ Dane logowania zapisane. Wpisz nowe, aby je zmienić." else "Brak zapisanych danych."
        pzState.setTextColor(if (saved) Palette.GREEN else pal.secondary)
    }

    private fun saveCredentials() {
        val u = pzUser.text.toString().trim()
        val p = pzPass.text.toString()
        if (u.isEmpty() || p.isEmpty()) {
            Toast.makeText(this, "Podaj login i hasło", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            Credentials.save(this, Credentials.Pz(u, p))
        } catch (e: Exception) {
            Toast.makeText(this, "Nie udało się zaszyfrować danych: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }
        pzUser.setText("")
        pzPass.setText("")
        store.reloginPaused = false
        store.reloginFailures = 0
        store.reloginNextAttemptAt = 0
        updatePzState()
        if (Features.readsSms(this) &&
            checkSelfPermission(Manifest.permission.RECEIVE_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS), 1)
        }
        Toast.makeText(this, "Zapisano", Toast.LENGTH_SHORT).show()
    }

    private fun fetchProfiles() {
        if (!Session.present()) {
            Toast.makeText(this, "Najpierw zaloguj się do info-kierowca.pl", Toast.LENGTH_LONG).show()
            return
        }
        val app = applicationContext
        thread {
            val result = Http.request(app, Api.PKK_PROFILES_URL)
            val profiles = if (result.status == 200) StaticData.parsePkkProfiles(result.body) else emptyList()
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (profiles.isEmpty()) {
                    Toast.makeText(this, "Nie udało się pobrać profili (HTTP ${result.status ?: "brak sieci"})", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val categories = Catalog.categories(this)
                val choose = { i: Int ->
                    pkk.setText(profiles[i].pkkNumber)
                    StaticData.categoryIdForName(categories, profiles[i].categoryName)?.let { id ->
                        category.setSelection(categories.indexOfFirst { it.id == id }.coerceAtLeast(0))
                    }
                }
                if (profiles.size == 1) choose(0) else {
                    AlertDialog.Builder(this)
                        .setTitle("Wybierz profil PKK")
                        .setItems(profiles.map { "Kat. ${it.categoryName} — ${it.pkkNumber}" }.toTypedArray()) { _, i -> choose(i) }
                        .show()
                }
            }
        }
    }

    private fun save() {
        val categories = Catalog.categories(this)
        val types = buildSet {
            if (theory.isChecked) add(ExamType.THEORETICAL)
            if (practice.isChecked) add(ExamType.PRACTICE)
        }
        val config = MonitorConfig(
            organizationIds = selectedCenters.toList(),
            category = categories.getOrNull(category.selectedItemPosition)?.id ?: 0,
            profileNumber = pkk.text.toString().trim(),
            examTypes = types,
            currentSlotDate = currentSlotDate,
            searchStartDate = searchStartDate,
            earliestHour = hourFrom.text.toString().toIntOrNull() ?: 0,
            latestHour = hourTo.text.toString().toIntOrNull() ?: 24,
            pollIntervalSeconds = ((interval.text.toString().toIntOrNull() ?: 7) * 60)
                .coerceIn(Api.MIN_POLL_INTERVAL_SECONDS, Api.MAX_POLL_INTERVAL_SECONDS),
        )
        val problems = config.problems()
        if (problems.isNotEmpty()) {
            Toast.makeText(this, problems.joinToString("\n"), Toast.LENGTH_LONG).show()
            return
        }
        store.config = config
        store.autoRelogin = autoRelogin.isChecked
        store.lastNotifiedSignature = ""
        store.log("Zapisano ustawienia")
        Toast.makeText(this, "Zapisano", Toast.LENGTH_SHORT).show()
        finish()
    }
}
