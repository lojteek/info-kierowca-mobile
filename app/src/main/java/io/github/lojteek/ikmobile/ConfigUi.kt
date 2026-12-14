package io.github.lojteek.ikmobile

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.Toast
import io.github.lojteek.ikmobile.Ui.addFull
import io.github.lojteek.ikmobile.Ui.addWeighted
import io.github.lojteek.ikmobile.Ui.dp
import io.github.lojteek.ikmobile.core.Api
import io.github.lojteek.ikmobile.core.ExamType
import io.github.lojteek.ikmobile.core.PkkProfile
import io.github.lojteek.ikmobile.core.StaticData
import io.github.lojteek.ikmobile.core.WordCenter
import java.time.LocalDate
import kotlin.concurrent.thread

/** Pieces for editing what to search, shared by the first-run setup and the Monitoring tab. */
object ConfigUi {
    private val CATEGORY_NAMES = mapOf(
        "A" to "motocykl", "A1" to "lekki motocykl", "A2" to "motocykl średniej mocy", "AM" to "motorower",
        "B" to "samochód osobowy", "B1" to "czterokołowiec", "B+E" to "samochód z przyczepą",
        "C" to "samochód ciężarowy", "C1" to "lekki samochód ciężarowy", "C+E" to "ciężarowy z przyczepą",
        "C1+E" to "lekki ciężarowy z przyczepą", "D" to "autobus", "D1" to "mały autobus",
        "D+E" to "autobus z przyczepą", "D1+E" to "mały autobus z przyczepą", "T" to "ciągnik rolniczy", "PT" to "tramwaj",
    )

    fun categoryName(code: String) = CATEGORY_NAMES[code] ?: code

    fun categoryCode(context: Context, id: Int) = Catalog.categories(context).firstOrNull { it.id == id }?.code ?: "—"

    fun centerLabel(c: WordCenter) =
        if (c.location.isNotBlank() && !c.name.contains(c.location)) "${c.name} (${c.location})" else c.name

    fun examLabel(types: Set<ExamType>) = when {
        types.size == 2 -> "Teoria i praktyka"
        ExamType.PRACTICE in types -> "Praktyka"
        ExamType.THEORETICAL in types -> "Teoria"
        else -> "nie wybrano"
    }

    fun hoursLabel(from: Int, to: Int) = if (from == 0 && to == 24) "cały dzień" else "$from:00 – $to:00"

    /** Settings-style row: icon badge, title, value and a chevron. */
    fun row(context: Context, icon: Int, title: String, value: String, valueColor: Int? = null, onClick: () -> Unit): LinearLayout {
        val pal = Ui.palette(context)
        return Ui.row(context).apply {
            setPadding(dp(context, 10), dp(context, 11), dp(context, 10), dp(context, 11))
            addView(Ui.softIcon(context, icon, valueColor ?: Palette.BLUE, 40))
            val texts = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(context, 14), 0, dp(context, 8), 0)
                addView(Ui.text(context, title, 12.5f, color = pal.secondary))
                addView(Ui.text(context, value, 15.5f, bold = true, color = valueColor ?: pal.text).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
            }
            addWeighted(texts)
            addView(Ui.icon(context, R.drawable.ic_chevron, pal.tertiary, 18), LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)))
            background = Ui.rounded(0, dp(context, 16).toFloat())
            Ui.clickable(this, dp(context, 16).toFloat(), onClick)
        }
    }

    /**
     * Searchable list of WORD centers; up to [Api.MAX_WATCHED_CENTERS] can be ticked.
     * [selected] is changed in place.
     */
    fun centerPicker(context: Context, nearby: Nearby, selected: MutableList<Int>, onChange: () -> Unit): LinearLayout {
        val pal = Ui.palette(context)
        val all = Catalog.centers(context).sortedBy { it.name }
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val search = Ui.row(context).apply {
            background = Ui.rounded(pal.cardAlt, dp(context, 14).toFloat())
            setPadding(dp(context, 14), 0, dp(context, 8), 0)
        }
        search.addView(Ui.icon(context, R.drawable.ic_search, pal.secondary, 20))
        val query = EditText(context).apply {
            hint = "Szukaj miasta lub ośrodka"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            background = null
            textSize = 16f
            setTextColor(pal.text)
            setHintTextColor(pal.tertiary)
            setPadding(dp(context, 10), dp(context, 13), dp(context, 8), dp(context, 13))
        }
        search.addWeighted(query)
        val actions = Ui.row(context)
        fun action(label: String, click: () -> Unit) = Ui.text(context, label, 15f, bold = true, color = Palette.BLUE).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 14), 0, dp(context, 14))
            setOnClickListener { click() }
        }
        root.addFull(actions)
        root.addFull(search)
        val list = Ui.card(context, 6)
        root.addFull(list, 12)

        fun rebuild() {
            list.removeAllViews()
            val q = query.text.toString().trim().lowercase()
            val shown = all.filter { q.isEmpty() || centerLabel(it).lowercase().contains(q) }
                .sortedByDescending { it.id in selected }
            if (shown.isEmpty()) {
                list.addFull(Ui.text(context, "Brak ośrodka „$q”", 14f, color = pal.secondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(context, 18), 0, dp(context, 18))
                })
            }
            shown.forEachIndexed { i, c ->
                val on = c.id in selected
                val r = Ui.row(context).apply { setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12)) }
                r.addView(Ui.softIcon(context, R.drawable.ic_location, if (on) Palette.BLUE else Palette.SLATE_LIGHT, 36))
                val texts = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(context, 12), 0, dp(context, 8), 0)
                }
                texts.addView(Ui.text(context, c.name, 15f, medium = true))
                if (c.location.isNotBlank() && !c.name.contains(c.location)) texts.addView(Ui.text(context, c.location, 13f, color = pal.secondary))
                r.addWeighted(texts)
                val check = android.widget.FrameLayout(context).apply {
                    background = if (on) Ui.rounded(Palette.BLUE, dp(context, 13).toFloat())
                    else Ui.rounded(0, dp(context, 13).toFloat(), pal.tertiary, dp(context, 2))
                    if (on) addView(Ui.icon(context, R.drawable.ic_check, 0xFFFFFFFF.toInt(), 16), android.widget.FrameLayout.LayoutParams(dp(context, 16), dp(context, 16), Gravity.CENTER))
                }
                r.addView(check, LinearLayout.LayoutParams(dp(context, 26), dp(context, 26)))
                r.background = Ui.rounded(0, dp(context, 16).toFloat())
                Ui.clickable(r, dp(context, 16).toFloat()) {
                    if (on) {
                        selected.remove(c.id)
                    } else if (selected.size >= Api.MAX_WATCHED_CENTERS) {
                        Toast.makeText(context, "Możesz wybrać najwyżej ${Api.MAX_WATCHED_CENTERS} ośrodki", Toast.LENGTH_SHORT).show()
                        return@clickable
                    } else {
                        selected.add(c.id)
                    }
                    onChange()
                    rebuild()
                }
                list.addFull(r)
                if (i < shown.size - 1) list.addFull(Ui.divider(context, 60))
            }
        }
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = rebuild()
        })
        actions.addWeighted(action("Najbliższe") {
            nearby.locate { ids ->
                selected.clear()
                selected.addAll(ids)
                query.setText("")
                onChange()
                rebuild()
            }
        })
        actions.addWeighted(action("Mapa WORD") {
            nearby.map { id ->
                all.find { it.id == id }?.let { query.setText(it.name) }
            }
        })
        rebuild()
        return root
    }

    fun pickCategory(activity: Activity, current: Int, onPicked: (Int) -> Unit) {
        val categories = Catalog.categories(activity)
        val labels = categories.map { "${it.code} — ${categoryName(it.code)}" }.toTypedArray()
        AlertDialog.Builder(activity)
            .setTitle("Kategoria prawa jazdy")
            .setSingleChoiceItems(labels, categories.indexOfFirst { it.id == current }) { d, i ->
                onPicked(categories[i].id)
                d.dismiss()
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    fun pickExamTypes(activity: Activity, current: Set<ExamType>, onPicked: (Set<ExamType>) -> Unit) {
        val types = listOf(ExamType.THEORETICAL, ExamType.PRACTICE)
        val checked = types.map { it in current }.toBooleanArray()
        AlertDialog.Builder(activity)
            .setTitle("Który egzamin?")
            .setMultiChoiceItems(arrayOf("Teoria", "Praktyka (jazda)"), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("OK") { _, _ ->
                val picked = types.filterIndexed { i, _ -> checked[i] }.toSet()
                if (picked.isEmpty()) Toast.makeText(activity, "Wybierz co najmniej jeden egzamin", Toast.LENGTH_SHORT).show()
                else onPicked(picked)
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    /** Date dialog; "Usuń" clears the value when [clearLabel] is given. */
    fun pickDate(activity: Activity, title: String, initial: LocalDate?, clearLabel: String?, onPicked: (LocalDate?) -> Unit) {
        val d = initial ?: LocalDate.now().plusDays(Api.SEARCH_START_MIN_DAYS_AHEAD)
        val dialog = DatePickerDialog(activity, { _, y, m, day -> onPicked(LocalDate.of(y, m + 1, day)) }, d.year, d.monthValue - 1, d.dayOfMonth)
        dialog.setTitle(title)
        dialog.datePicker.minDate = System.currentTimeMillis() - 1000
        if (clearLabel != null) dialog.setButton(DatePickerDialog.BUTTON_NEUTRAL, clearLabel) { _, _ -> onPicked(null) }
        dialog.show()
    }

    fun pickHours(activity: Activity, from: Int, to: Int, onPicked: (Int, Int) -> Unit) {
        val presets = listOf("Cały dzień" to (0 to 24), "Rano (6–12)" to (6 to 12), "Po południu (12–18)" to (12 to 18), "Własne godziny…" to null)
        AlertDialog.Builder(activity)
            .setTitle("Godziny egzaminu")
            .setItems(presets.map { it.first }.toTypedArray()) { _, i ->
                val range = presets[i].second
                if (range != null) onPicked(range.first, range.second) else customHours(activity, from, to, onPicked)
            }
            .show()
    }

    private fun customHours(activity: Activity, from: Int, to: Int, onPicked: (Int, Int) -> Unit) {
        val start = NumberPicker(activity).apply { minValue = 0; maxValue = 23; value = from.coerceIn(0, 23) }
        val end = NumberPicker(activity).apply { minValue = 1; maxValue = 24; value = to.coerceIn(1, 24) }
        val row = Ui.row(activity).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(activity, 12), 0, 0)
            addView(Ui.text(activity, "od", 15f).apply { setPadding(0, 0, dp(activity, 8), 0) })
            addView(start)
            addView(Ui.text(activity, "do", 15f).apply { setPadding(dp(activity, 20), 0, dp(activity, 8), 0) })
            addView(end)
        }
        AlertDialog.Builder(activity)
            .setTitle("Godziny egzaminu")
            .setView(row)
            .setPositiveButton("OK") { _, _ ->
                if (start.value >= end.value) Toast.makeText(activity, "Godzina „od” musi być wcześniejsza niż „do”", Toast.LENGTH_SHORT).show()
                else onPicked(start.value, end.value)
            }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    fun editPkk(activity: Activity, current: String, onPicked: (String, Int?) -> Unit) {
        val pal = Ui.palette(activity)
        val field = EditText(activity).apply {
            setText(current)
            hint = "20 cyfr"
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(pal.text)
            setHintTextColor(pal.tertiary)
            background = Ui.rounded(pal.cardAlt, dp(activity, 12).toFloat())
            setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12))
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 22), dp(activity, 8), dp(activity, 22), 0)
            addFull(field)
            addFull(Ui.text(activity, "Profilowy Kandydata na Kierowcę — znajdziesz go na info-kierowca.pl albo u instruktora.", 12.5f, color = pal.secondary), 8)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Numer PKK")
            .setView(box)
            .setPositiveButton("Zapisz", null)
            .setNegativeButton("Anuluj", null)
            .setNeutralButton("Pobierz z konta", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val digits = field.text.toString().filter { it.isDigit() }
                if (digits.isNotEmpty() && digits.length != Api.PKK_LENGTH) {
                    field.error = "Numer PKK ma ${Api.PKK_LENGTH} cyfr — wpisano ${digits.length}"
                } else {
                    onPicked(digits, null)
                    dialog.dismiss()
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                fetchProfile(activity) { profile ->
                    if (profile != null) {
                        val category = StaticData.categoryIdForName(Catalog.categories(activity), profile.categoryName)
                        onPicked(profile.pkkNumber, category)
                        dialog.dismiss()
                    }
                }
            }
        }
        dialog.show()
    }

    /**
     * All PKK profiles of the account, blocking (call off the main thread). Tries twice:
     * right after logging in the endpoint sometimes is not ready yet. On failure logs why
     * (status and field names only, never values) and returns the reason.
     */
    fun loadProfiles(context: Context): Pair<List<PkkProfile>, String> {
        var problem = ""
        repeat(2) { attempt ->
            if (attempt > 0) Thread.sleep(2000)
            val result = Http.request(context, Api.PKK_PROFILES_URL)
            if (result.status == 200) {
                val profiles = StaticData.parsePkkProfiles(result.body)
                if (profiles.isNotEmpty()) return profiles to ""
                problem = "brak numeru w odpowiedzi ${StaticData.jsonShape(result.body)}"
            } else {
                problem = result.status?.let { "HTTP $it" } ?: "brak połączenia"
            }
        }
        Store(context).log("Numer PKK: nie udało się pobrać ($problem)")
        return emptyList<PkkProfile>() to problem
    }

    /** PKK number and category from the info-kierowca.pl account (needs a session). */
    fun fetchProfile(activity: Activity, quiet: Boolean = false, done: (PkkProfile?) -> Unit) {
        if (!Session.present()) {
            if (!quiet) Toast.makeText(activity, "Najpierw połącz konto info-kierowca.pl", Toast.LENGTH_LONG).show()
            return done(null)
        }
        if (Demo.active) return done(PkkProfile("00000000000000000000", "B"))
        val app = activity.applicationContext
        val epoch = Account.epoch
        thread {
            val (profiles, problem) = loadProfiles(app)
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed || Account.epoch != epoch) return@runOnUiThread
                when {
                    profiles.isEmpty() -> {
                        if (!quiet) Toast.makeText(activity, "Nie udało się pobrać numeru PKK ($problem). Wpisz go ręcznie.", Toast.LENGTH_LONG).show()
                        done(null)
                    }
                    profiles.size == 1 || quiet -> done(profiles[0])
                    else -> AlertDialog.Builder(activity)
                        .setTitle("Wybierz profil PKK")
                        .setItems(profiles.map { "Kat. ${it.categoryName} — ${it.pkkNumber}" }.toTypedArray()) { _, i -> done(profiles[i]) }
                        .setOnCancelListener { done(null) }
                        .show()
                }
            }
        }
    }

    /** One line about the search for headers: "Warszawa Bemowo +1 · Praktyka B". */
    fun summary(context: Context): String {
        val c = Store(context).config ?: return "Nie ustawiono"
        val first = c.organizationIds.firstOrNull()?.let { io.github.lojteek.ikmobile.core.shortWordName(Catalog.centerName(context, it)) } ?: "brak ośrodka"
        val more = if (c.organizationIds.size > 1) " +${c.organizationIds.size - 1}" else ""
        return "$first$more · ${examLabel(c.examTypes)} ${categoryCode(context, c.category)}"
    }}
