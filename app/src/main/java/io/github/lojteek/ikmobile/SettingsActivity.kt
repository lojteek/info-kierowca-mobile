package io.github.lojteek.ikmobile

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.os.Bundle
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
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
    private lateinit var theory: CheckBox
    private lateinit var practice: CheckBox
    private lateinit var centersButton: Button
    private lateinit var currentDateButton: Button
    private lateinit var startDateButton: Button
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val config = store.config
        val categories = Catalog.categories(this)
        val c = Ui.column(this)

        // Exam.
        c.addFull(Ui.header(this, "Twój egzamin"))
        c.addFull(Ui.text(this, "Numer PKK (profil kandydata na kierowcę)", 13f))
        pkk = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(config?.profileNumber?.takeIf { it.isNotBlank() } ?: store.prefs.getString("prefill_pkk", "") ?: "")
        }
        c.addFull(pkk)
        c.addFull(Ui.button(this, "Pobierz PKK i kategorię z konta") { fetchProfiles() })
        c.addFull(Ui.text(this, "Kategoria", 13f))
        category = Spinner(this).apply {
            adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, categories.map { it.label })
            val wanted = config?.category ?: store.prefs.getInt("prefill_category", 5)
            setSelection(categories.indexOfFirst { it.id == wanted }.coerceAtLeast(0))
        }
        c.addFull(category)
        val types = Ui.row(this)
        theory = CheckBox(this).apply { text = "Teoria"; isChecked = config?.examTypes?.contains(ExamType.THEORETICAL) ?: true }
        practice = CheckBox(this).apply { text = "Praktyka"; isChecked = config?.examTypes?.contains(ExamType.PRACTICE) ?: false }
        types.addWeighted(theory)
        types.addWeighted(practice)
        c.addFull(types)

        // Centers.
        c.addFull(Ui.header(this, "Ośrodki WORD (1–${Api.SEARCH_ORG_ID_COUNT})"))
        selectedCenters = config?.organizationIds?.toMutableList() ?: mutableListOf()
        centersButton = Ui.button(this, "") { pickCenters() }
        c.addFull(centersButton)
        updateCentersButton()

        // Dates.
        c.addFull(Ui.header(this, "Terminy"))
        currentSlotDate = config?.currentSlotDate
        searchStartDate = config?.searchStartDate
        c.addFull(Ui.text(this, "Data egzaminu, na który już jesteś zapisany — powiadomię tylko o wcześniejszych. Puste = każdy pasujący termin.", 13f))
        currentDateButton = Ui.button(this, "") { pickDate(currentSlotDate) { currentSlotDate = it; updateDateButtons() } }
        c.addFull(dateRow(currentDateButton) { currentSlotDate = null; updateDateButtons() })
        c.addFull(Ui.text(this, "Najwcześniejsza akceptowalna data (opcjonalnie; serwis pozwala szukać od pojutrza).", 13f))
        startDateButton = Ui.button(this, "") { pickDate(searchStartDate) { searchStartDate = it; updateDateButtons() } }
        c.addFull(dateRow(startDateButton) { searchStartDate = null; updateDateButtons() })
        updateDateButtons()

        c.addFull(Ui.text(this, "Godziny egzaminu: od – do", 13f))
        val hours = Ui.row(this)
        hourFrom = numberField((config?.earliestHour ?: 0).toString())
        hourTo = numberField((config?.latestHour ?: 24).toString())
        hours.addWeighted(hourFrom)
        hours.addView(Ui.text(this, "  –  "))
        hours.addWeighted(hourTo)
        c.addFull(hours)

        c.addFull(Ui.text(this, "Sprawdzaj co (minut, 5–30). Serwis pozwala na ok. 10 wyszukiwań na godzinę.", 13f))
        interval = numberField(((config?.pollIntervalSeconds ?: Api.DEFAULT_POLL_INTERVAL_SECONDS) / 60).toString())
        c.addFull(interval)

        // Profil Zaufany.
        c.addFull(Ui.header(this, "Automatyczne logowanie (Profil Zaufany)"))
        c.addFull(
            Ui.text(
                this,
                "Sesja info-kierowca.pl wygasa po ok. godzinie. Z zapisanym loginem Profilu Zaufanego aplikacja " +
                    "loguje się sama w tle i odczytuje kod z SMS-a, który przychodzi na ten telefon. " +
                    "Hasło jest szyfrowane kluczem z Android Keystore i nie opuszcza telefonu.",
                13f,
            ),
        )
        autoRelogin = Switch(this).apply { text = "Loguj automatycznie"; isChecked = store.autoRelogin }
        c.addFull(autoRelogin)
        pzState = Ui.text(this, "", 13f)
        c.addFull(pzState)
        pzUser = EditText(this).apply { hint = "Login lub e-mail Profilu Zaufanego"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        pzPass = EditText(this).apply { hint = "Hasło"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        c.addFull(pzUser)
        c.addFull(pzPass)
        val pzButtons = Ui.row(this)
        pzButtons.addWeighted(Ui.button(this, "Zapisz dane PZ") { saveCredentials() })
        pzButtons.addWeighted(Ui.button(this, "Usuń") {
            Credentials.clear(this)
            updatePzState()
        })
        c.addFull(pzButtons)
        updatePzState()

        c.addFull(Ui.button(this, "Zapisz ustawienia") { save() }, 24)

        setContentView(ScrollView(this).apply { addView(c) })
    }

    private fun numberField(value: String) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(value)
    }

    private fun dateRow(button: Button, onClear: () -> Unit): LinearLayout = Ui.row(this).apply {
        addWeighted(button, 3f)
        addWeighted(Ui.button(this@SettingsActivity, "Wyczyść") { onClear() }, 1f)
    }

    private fun updateDateButtons() {
        currentDateButton.text = "Obecny termin: ${currentSlotDate?.let { Ui.date(it) } ?: "nie podano"}"
        startDateButton.text = "Szukaj od: ${searchStartDate?.let { Ui.date(it) } ?: "jak najwcześniej"}"
    }

    private fun pickDate(initial: LocalDate?, onPicked: (LocalDate) -> Unit) {
        val d = initial ?: LocalDate.now().plusDays(2)
        DatePickerDialog(this, { _, y, m, day -> onPicked(LocalDate.of(y, m + 1, day)) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
    }

    private fun updateCentersButton() {
        centersButton.text = if (selectedCenters.isEmpty()) "Wybierz ośrodki…" else
            selectedCenters.joinToString("\n") { Catalog.centerName(this, it) }
    }

    private fun pickCenters() {
        val all = Catalog.centers(this)
        val labels = all.map { if (it.location.isNotBlank() && !it.name.contains(it.location)) "${it.name} (${it.location})" else it.name }.toTypedArray()
        val checked = all.map { it.id in selectedCenters }.toBooleanArray()
        val chosen = selectedCenters.toMutableList()
        AlertDialog.Builder(this)
            .setTitle("Wybierz do ${Api.SEARCH_ORG_ID_COUNT} ośrodków")
            .setMultiChoiceItems(labels, checked) { dialog, which, isChecked ->
                val id = all[which].id
                if (isChecked) {
                    if (chosen.size >= Api.SEARCH_ORG_ID_COUNT) {
                        (dialog as AlertDialog).listView.setItemChecked(which, false)
                        checked[which] = false
                        Toast.makeText(this, "Najwyżej ${Api.SEARCH_ORG_ID_COUNT} ośrodków", Toast.LENGTH_SHORT).show()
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
        pzState.text = if (Credentials.has(this)) "✓ Dane logowania zapisane. Wpisz nowe, aby je zmienić." else "Brak zapisanych danych."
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
        if (checkSelfPermission(Manifest.permission.RECEIVE_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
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
