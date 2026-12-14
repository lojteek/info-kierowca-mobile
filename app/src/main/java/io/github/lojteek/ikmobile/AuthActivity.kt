package io.github.lojteek.ikmobile

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import io.github.lojteek.ikmobile.Ui.addFull
import io.github.lojteek.ikmobile.Ui.addWeighted

/** Sign in or create a PrawkoRadar account: e-mail, Google or Apple. */
class AuthActivity : Activity() {
    private lateinit var pal: Palette
    private lateinit var content: LinearLayout
    private var registering = false
    private var busy = false
    private var error: String? = null
    private var email = ""
    private var password = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pal = Ui.palette(this)
        Ui.styleWindow(this)
        registering = intent.getBooleanExtra(EXTRA_REGISTER, false)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(32))
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            fitsSystemWindows = true
            addView(content)
        }
        setContentView(scroll)
        render()
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun render() {
        content.removeAllViews()

        // Brand.
        content.addView(
            ImageView(this).apply { setImageResource(R.drawable.logo_mark) },
            LinearLayout.LayoutParams(dp(76), dp(76)).apply { gravity = Gravity.CENTER_HORIZONTAL },
        )
        val name = SpannableString("PrawkoRadar").apply {
            setSpan(ForegroundColorSpan(Palette.BLUE), 6, 11, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        content.addFull(Ui.text(this, name, 30f, bold = true).apply { gravity = Gravity.CENTER; letterSpacing = -0.01f }, 14)
        content.addFull(
            Ui.text(this, "Złap wcześniejszy termin egzaminu\nna prawo jazdy.", 15f, color = pal.secondary).apply { gravity = Gravity.CENTER },
            4,
        )

        content.addFull(segmented(), 26)

        // E-mail form.
        val form = Ui.card(this, 16)
        val emailField = field("Adres e-mail", R.drawable.ic_mail, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, email) { email = it }
        val passwordField = field(
            if (registering) "Hasło (min. 6 znaków)" else "Hasło",
            R.drawable.ic_lock,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            password,
        ) { password = it }
        form.addFull(emailField.first)
        form.addFull(passwordField.first, 10)
        passwordField.second.imeOptions = EditorInfo.IME_ACTION_DONE
        passwordField.second.setOnEditorActionListener { _, _, _ -> submit(); true }

        error?.let { message ->
            val row = Ui.row(this).apply {
                gravity = Gravity.TOP
                background = Ui.rounded(Palette.alpha(Palette.RED, 0.1f), dp(12).toFloat())
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            row.addView(Ui.icon(this, R.drawable.ic_warning, Palette.RED, 18))
            row.addWeighted(Ui.text(this, message, 13.5f, color = Palette.RED).apply { setPadding(dp(8), 0, 0, 0) })
            form.addFull(row, 12)
        }

        val primaryLabel = when {
            busy -> "Chwileczkę…"
            registering -> "Załóż konto"
            else -> "Zaloguj się"
        }
        form.addFull(
            Ui.pillButton(
                this, primaryLabel, null,
                Ui.gradient(intArrayOf(Palette.BLUE, Palette.INDIGO), dp(50).toFloat()), 0xFFFFFFFF.toInt(),
            ) { submit() }.apply { alpha = if (busy) 0.7f else 1f },
            14,
        )
        if (!registering) {
            form.addFull(
                Ui.text(this, "Nie pamiętasz hasła?", 14f, medium = true, color = Palette.BLUE).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(12), 0, dp(2))
                    setOnClickListener { resetPassword() }
                },
            )
        }
        content.addFull(form, 14)

        // Or.
        val or = Ui.row(this).apply { setPadding(dp(4), dp(18), dp(4), dp(14)) }
        val line = { Ui.divider(this).also { or.addView(it, LinearLayout.LayoutParams(0, maxOf(1, dp(1) / 2), 1f)) } }
        line()
        or.addView(Ui.text(this, "lub", 13f, color = pal.secondary).apply { setPadding(dp(12), 0, dp(12), 0) })
        line()
        content.addFull(or)

        content.addFull(providerButton("Kontynuuj z Google", R.drawable.ic_google, tinted = false, dark = false) { social { Account.google(this, it) } })
        content.addFull(providerButton("Kontynuuj z Apple", R.drawable.ic_apple, tinted = true, dark = !Ui.isNight(this)) { social { Account.apple(this, it) } }, 10)

        content.addFull(
            Ui.text(this, "Zobacz przykład bez konta", 14f, medium = true, color = Palette.BLUE).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(20), 0, dp(4))
                setOnClickListener {
                    Demo.enable(this@AuthActivity)
                    openMain()
                }
            },
        )
        content.addFull(
            Ui.text(
                this,
                "Konto PrawkoRadar przechowuje Twój dostęp do monitorowania. Do info-kierowca.pl zalogujesz się osobno, przez login.gov.pl.",
                12f, color = pal.secondary,
            ).apply { gravity = Gravity.CENTER },
            10,
        )
    }

    /** "Zaloguj się | Załóż konto" switch. */
    private fun segmented(): LinearLayout {
        val bar = Ui.row(this).apply {
            background = Ui.rounded(pal.cardAlt, dp(50).toFloat())
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        fun tab(label: String, selected: Boolean, onClick: () -> Unit) {
            val t = Ui.text(this, label, 15f, bold = selected, medium = !selected, color = if (selected) pal.text else pal.secondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(10))
                if (selected) {
                    background = Ui.rounded(pal.card, dp(50).toFloat())
                    elevation = dp(2).toFloat()
                }
                setOnClickListener { onClick() }
            }
            bar.addWeighted(t)
        }
        tab("Zaloguj się", !registering) { if (registering) { registering = false; error = null; render() } }
        tab("Załóż konto", registering) { if (!registering) { registering = true; error = null; render() } }
        return bar
    }

    /** Text field with a leading icon; returns the row and the EditText. */
    private fun field(hint: String, icon: Int, type: Int, value: String, onChange: (String) -> Unit): Pair<View, EditText> {
        val row = Ui.row(this).apply {
            background = Ui.rounded(pal.cardAlt, dp(14).toFloat())
            setPadding(dp(14), 0, dp(6), 0)
        }
        row.addView(Ui.icon(this, icon, pal.secondary, 20))
        val edit = EditText(this).apply {
            this.hint = hint
            inputType = type
            setText(value)
            setTextColor(pal.text)
            setHintTextColor(pal.tertiary)
            textSize = 16f
            background = null
            setSingleLine(true)
            setPadding(dp(10), dp(14), dp(8), dp(14))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) = onChange(s?.toString().orEmpty())
            })
        }
        row.addWeighted(edit)
        return row to edit
    }

    private fun providerButton(label: String, icon: Int, tinted: Boolean, dark: Boolean, onClick: () -> Unit): LinearLayout {
        val bg = if (dark) 0xFF000000.toInt() else if (tinted) 0xFFFFFFFF.toInt() else pal.card
        val fg = if (dark) 0xFFFFFFFF.toInt() else if (tinted) 0xFF000000.toInt() else pal.text
        return Ui.row(this).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(bg, dp(50).toFloat(), if (dark || tinted) null else pal.divider, dp(1))
            setPadding(dp(16), dp(13), dp(16), dp(13))
            val image = ImageView(this@AuthActivity).apply {
                setImageResource(icon)
                if (tinted) imageTintList = android.content.res.ColorStateList.valueOf(fg)
            }
            addView(image, LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(10) })
            addView(Ui.text(this@AuthActivity, label, 16f, bold = true, color = fg))
            Ui.clickable(this, dp(50).toFloat(), onClick)
        }
    }

    private fun submit() {
        if (busy) return
        val e = email.trim()
        when {
            e.isEmpty() || "@" !in e -> return showError("Wpisz adres e-mail.")
            password.isEmpty() -> return showError("Wpisz hasło.")
            registering && password.length < 6 -> return showError("Hasło musi mieć co najmniej 6 znaków.")
        }
        setBusy(true)
        val done: (String?) -> Unit = { result -> onResult(result) }
        if (registering) Account.register(this, e, password, done) else Account.signIn(this, e, password, done)
    }

    private fun social(start: ((String?) -> Unit) -> Unit) {
        if (busy) return
        setBusy(true)
        start { result -> onResult(result) }
    }

    private fun onResult(result: String?) {
        setBusy(false)
        when (result) {
            null -> {
                if (registering && Account.user?.isEmailVerified == false && Account.user?.email != null) {
                    Toast.makeText(this, "Konto założone. Wysłaliśmy e-mail z linkiem potwierdzającym.", Toast.LENGTH_LONG).show()
                }
                openMain()
            }
            Account.CANCELLED -> {}
            else -> showError(result)
        }
    }

    private fun resetPassword() {
        val e = email.trim()
        if (e.isEmpty() || "@" !in e) return showError("Wpisz adres e-mail, a wyślemy link do zmiany hasła.")
        setBusy(true)
        Account.resetPassword(e) { result ->
            setBusy(false)
            if (result == null) {
                error = null
                render()
                Toast.makeText(this, "Wysłaliśmy link do zmiany hasła na $e", Toast.LENGTH_LONG).show()
            } else {
                showError(result)
            }
        }
    }

    private fun setBusy(value: Boolean) {
        busy = value
        if (value) error = null
        render()
    }

    private fun showError(message: String) {
        error = message
        render()
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    companion object {
        const val EXTRA_REGISTER = "register"
    }
}
