package io.github.lojteek.ikmobile

import android.app.Application
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        // Initialise WebView's cookie store on the UI thread before any background use.
        CookieManager.getInstance().setAcceptCookie(true)
    }
}

/** Small helpers for building screens in code. */
object Ui {
    fun time(millis: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

    fun dateTime(millis: Long): String = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(millis))

    private val DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    fun date(d: LocalDate?): String = d?.format(DATE) ?: "—"

    fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()

    fun column(context: Context, padding: Int = 16): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(context, padding)
        setPadding(p, p, p, p)
    }

    fun row(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun text(context: Context, value: CharSequence = "", sizeSp: Float = 15f, bold: Boolean = false): TextView =
        TextView(context).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(context, 4), 0, dp(context, 4))
        }

    fun header(context: Context, value: String): TextView = text(context, value, 13f, bold = true).apply {
        setPadding(0, dp(context, 20), 0, dp(context, 6))
        setTextColor(0xFF1E5AA8.toInt())
        isAllCaps = true
    }

    fun button(context: Context, label: String, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    fun card(context: Context, color: Int): LinearLayout = column(context, 14).apply {
        background = GradientDrawable().apply {
            cornerRadius = dp(context, 12).toFloat()
            setColor(color)
        }
    }

    fun ViewGroup.addFull(view: View, topMarginDp: Int = 0): View {
        addView(
            view,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(context, topMarginDp)
            },
        )
        return view
    }

    fun LinearLayout.addWeighted(view: View, weight: Float = 1f): View {
        addView(view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight))
        return view
    }

    fun isNight(context: Context): Boolean =
        (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
}
