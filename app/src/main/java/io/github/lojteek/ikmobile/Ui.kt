package io.github.lojteek.ikmobile

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale

class App : Application() {
    private val widgetListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in setOf("outcome", "last_check_at", "monitoring_enabled", "hits", "access_until", "config")) {
            RadarWidget.refresh(this)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        Account.init(this)
        Billing.init(this)
        Store(this).prefs.registerOnSharedPreferenceChangeListener(widgetListener)
        // Initialise WebView's cookie store on the UI thread before any background use.
        CookieManager.getInstance().setAcceptCookie(true)
    }
}

/** Colors for light and dark mode. */
class Palette(night: Boolean) {
    val background = if (night) 0xFF0A0F21.toInt() else 0xFFF4F6FB.toInt()
    val card = if (night) 0xFF141B2E.toInt() else 0xFFFFFFFF.toInt()
    val cardAlt = if (night) 0xFF1E2640.toInt() else 0xFFEEF2FA.toInt()
    val text = if (night) 0xFFF1F4FA.toInt() else 0xFF101828.toInt()
    val secondary = if (night) 0xFF98A2B8.toInt() else 0xFF5F6B85.toInt()
    val tertiary = if (night) 0xFF4E5873.toInt() else 0xFFB3BDD1.toInt()
    val divider = if (night) 0xFF222B45.toInt() else 0xFFE6EAF3.toInt()
    val hairline = if (night) 0x12FFFFFF else 0x141F5BD8
    /** Text on mint: deep navy in both modes. */
    val ink = 0xFF0A1433.toInt()

    companion object {
        // Brand colors, taken from the logo.
        const val BLUE = 0xFF1F5BD8.toInt()
        const val INDIGO = 0xFF4338CA.toInt()
        const val MINT = 0xFF34E0A1.toInt()   // the radar blip
        // Status colors, used sparingly.
        const val GREEN = 0xFF0E9F6E.toInt()  // found / free
        const val TEAL = 0xFF13B88A.toInt()
        const val ORANGE = 0xFFED7320.toInt() // needs attention
        const val AMBER = 0xFFF5B021.toInt()
        const val RED = 0xFFDB383D.toInt()    // errors, destructive
        // Neutrals with a hint of the brand blue.
        const val SLATE = 0xFF475A85.toInt()
        const val SLATE_LIGHT = 0xFF7385AD.toInt()

        fun alpha(color: Int, fraction: Float): Int = (color and 0x00FFFFFF) or ((fraction * 255).toInt() shl 24)
    }
}

/** The big top card: card color, brand glow in a corner, thin brand outline. */
class GlowCardDrawable(private val card: Int, private val radius: Float, private val strokePx: Float) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val clip = Path()
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        rect.set(b)
        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        fill.color = card
        canvas.drawRect(rect, fill)
        val r1 = b.width() * 0.75f
        glow.shader = RadialGradient(b.right.toFloat(), b.top.toFloat(), r1, Palette.alpha(Palette.BLUE, 0.30f), 0, Shader.TileMode.CLAMP)
        canvas.drawCircle(b.right.toFloat(), b.top.toFloat(), r1, glow)
        val r2 = b.width() * 0.6f
        glow.shader = RadialGradient(b.left.toFloat(), b.bottom.toFloat(), r2, Palette.alpha(Palette.MINT, 0.10f), 0, Shader.TileMode.CLAMP)
        canvas.drawCircle(b.left.toFloat(), b.bottom.toFloat(), r2, glow)
        canvas.restore()
        val half = strokePx / 2
        rect.inset(half, half)
        stroke.strokeWidth = strokePx
        stroke.shader = LinearGradient(b.right.toFloat(), b.top.toFloat(), b.left.toFloat(), b.bottom.toFloat(),
            Palette.alpha(Palette.BLUE, 0.45f), Palette.alpha(Palette.BLUE, 0.06f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, radius - half, radius - half, stroke)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Ring that fills up until the next check; text drawn by the caller on top. */
class RingView(context: Context) : View(context) {
    var progress = 0f
        set(value) { field = value; invalidate() }
    var track = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val oval = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = 10f * resources.displayMetrics.density
        oval.set(w / 2, w / 2, width - w / 2, height - w / 2)
        paint.strokeWidth = w
        paint.shader = null
        paint.color = track
        canvas.drawArc(oval, 0f, 360f, false, paint)
        if (progress > 0f) {
            paint.shader = SweepGradient(width / 2f, height / 2f,
                intArrayOf(Palette.BLUE, Palette.INDIGO, Palette.MINT, Palette.BLUE), null).apply {
                setLocalMatrix(android.graphics.Matrix().apply { setRotate(-90f, width / 2f, height / 2f) })
            }
            canvas.drawArc(oval, -90f, 360f * progress.coerceIn(0f, 1f), false, paint)
        }
    }
}

/** Gradient card background with two soft decorative circles. */
class HeroDrawable(private val colors: IntArray, private val radius: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val circle = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        rect.set(b)
        paint.shader = LinearGradient(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), colors, null, Shader.TileMode.CLAMP)
        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(rect, paint)
        circle.color = 0x16FFFFFF
        canvas.drawCircle(b.right - b.width() * 0.08f, b.top + b.height() * 0.05f, b.width() * 0.33f, circle)
        circle.color = 0x10FFFFFF
        canvas.drawCircle(b.left + b.width() * 0.05f, b.bottom - b.height() * 0.02f, b.width() * 0.24f, circle)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Lays out children left to right, wrapping to new lines. */
class FlowLayout(context: Context, private val spacing: Int) : ViewGroup(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxWidth = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var lineHeight = 0
        var widest = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.measure(MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
            if (x > 0 && x + child.measuredWidth > maxWidth) {
                x = 0
                y += lineHeight + spacing
                lineHeight = 0
            }
            x += child.measuredWidth + spacing
            widest = maxOf(widest, x - spacing)
            lineHeight = maxOf(lineHeight, child.measuredHeight)
        }
        setMeasuredDimension(
            resolveSize(widest + paddingLeft + paddingRight, widthMeasureSpec),
            y + lineHeight + paddingTop + paddingBottom,
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxWidth = r - l - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var lineHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (x > 0 && x + child.measuredWidth > maxWidth) {
                x = 0
                y += lineHeight + spacing
                lineHeight = 0
            }
            child.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + child.measuredWidth, paddingTop + y + child.measuredHeight)
            x += child.measuredWidth + spacing
            lineHeight = maxOf(lineHeight, child.measuredHeight)
        }
    }
}

/** Small helpers for building screens in code. */
object Ui {
    val MONTHS = arrayOf("STY", "LUT", "MAR", "KWI", "MAJ", "CZE", "LIP", "SIE", "WRZ", "PAŹ", "LIS", "GRU")
    val MONTHS_LONG = arrayOf(
        "stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca", "lipca", "sierpnia",
        "września", "października", "listopada", "grudnia",
    )
    val WEEKDAYS = arrayOf("poniedziałek", "wtorek", "środa", "czwartek", "piątek", "sobota", "niedziela")
    val WEEKDAYS_SHORT = arrayOf("pon.", "wt.", "śr.", "czw.", "pt.", "sob.", "nd.")

    fun time(millis: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

    fun dateTime(millis: Long): String = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(millis))

    private val DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    fun date(d: LocalDate?): String = d?.format(DATE) ?: "—"

    fun daysFromToday(d: LocalDate): Long = ChronoUnit.DAYS.between(LocalDate.now(), d)

    fun relative(d: LocalDate): String = when (val n = daysFromToday(d)) {
        in Long.MIN_VALUE..0L -> "dziś"
        1L -> "jutro"
        else -> "za $n dni"
    }

    fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()

    fun isNight(context: Context): Boolean =
        (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    fun palette(context: Context) = Palette(isNight(context))

    /** Status and navigation bars in the screen's background color. */
    @Suppress("DEPRECATION")
    fun styleWindow(activity: Activity) {
        val p = palette(activity)
        val window = activity.window
        window.statusBarColor = p.background
        window.navigationBarColor = p.background
        var flags = window.decorView.systemUiVisibility
        if (!isNight(activity)) {
            flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (Build.VERSION.SDK_INT >= 27) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        window.decorView.systemUiVisibility = flags
        window.decorView.setBackgroundColor(p.background)
    }

    fun column(context: Context, padding: Int = 16): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(context, padding)
        setPadding(p, p, p, p)
    }

    fun row(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun text(
        context: Context,
        value: CharSequence = "",
        sizeSp: Float = 15f,
        bold: Boolean = false,
        color: Int? = null,
        medium: Boolean = false,
    ): TextView = TextView(context).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        typeface = when {
            bold -> Typeface.create("sans-serif", Typeface.BOLD)
            medium -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }
        setTextColor(color ?: palette(context).text)
        setLineSpacing(0f, 1.12f)
    }

    fun rounded(color: Int, radiusPx: Float, strokeColor: Int? = null, strokePx: Int = 0) = GradientDrawable().apply {
        cornerRadius = radiusPx
        setColor(color)
        if (strokeColor != null) setStroke(strokePx, strokeColor)
    }

    fun gradient(colors: IntArray, radiusPx: Float, orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.LEFT_RIGHT) =
        GradientDrawable(orientation, colors).apply { cornerRadius = radiusPx }

    /** Wraps a background with a touch ripple. */
    fun clickable(view: View, radiusPx: Float, onClick: () -> Unit) {
        val mask = rounded(0xFFFFFFFF.toInt(), radiusPx)
        val rippleColor = ColorStateList.valueOf(if (isNight(view.context)) 0x33FFFFFF else 0x1A000000)
        view.background = RippleDrawable(rippleColor, view.background, mask)
        view.isClickable = true
        view.isFocusable = true
        view.setOnClickListener { onClick() }
    }

    fun card(context: Context, paddingDp: Int = 16): LinearLayout = column(context, paddingDp).apply {
        background = rounded(palette(context).card, dp(context, 24).toFloat(), palette(context).hairline, maxOf(1, dp(context, 1)))
        elevation = dp(context, 1).toFloat()
        outlineAmbientShadowColorCompat(this)
    }

    private fun outlineAmbientShadowColorCompat(view: View) {
        if (Build.VERSION.SDK_INT >= 28) {
            view.outlineAmbientShadowColor = 0x40000000
            view.outlineSpotShadowColor = 0x30000000
        }
    }

    fun icon(context: Context, res: Int, tint: Int, sizeDp: Int): ImageView = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
    }

    /** Rounded square with a white symbol, like in the iOS Settings app. */
    fun iconBadge(context: Context, res: Int, color: Int, sizeDp: Int = 32): FrameLayout = FrameLayout(context).apply {
        val size = dp(context, sizeDp)
        background = gradient(
            if (color == Palette.BLUE) intArrayOf(Palette.BLUE, Palette.INDIGO) else intArrayOf(Palette.alpha(color, 0.82f), color),
            size * 0.28f,
            GradientDrawable.Orientation.TL_BR,
        )
        val inner = (sizeDp * 0.58f).toInt()
        addView(icon(context, res, 0xFFFFFFFF.toInt(), inner), FrameLayout.LayoutParams(dp(context, inner), dp(context, inner), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(size, size)
    }

    /** Soft tinted rounded square with a colored symbol. */
    fun softIcon(context: Context, res: Int, color: Int, sizeDp: Int = 46): FrameLayout = FrameLayout(context).apply {
        val size = dp(context, sizeDp)
        background = rounded(Palette.alpha(color, 0.14f), size * 0.3f)
        val inner = (sizeDp * 0.5f).toInt()
        addView(icon(context, res, color, inner), FrameLayout.LayoutParams(dp(context, inner), dp(context, inner), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(size, size)
    }

    fun pill(context: Context, iconRes: Int?, label: String, tint: Int, filled: Boolean = false): LinearLayout =
        row(context).apply {
            val fg = if (filled) 0xFFFFFFFF.toInt() else tint
            background = rounded(if (filled) tint else Palette.alpha(tint, 0.13f), dp(context, 50).toFloat())
            setPadding(dp(context, 9), dp(context, 4), dp(context, 10), dp(context, 4))
            if (iconRes != null) {
                addView(icon(context, iconRes, fg, 13), LinearLayout.LayoutParams(dp(context, 13), dp(context, 13)).apply { rightMargin = dp(context, 4) })
            }
            addView(text(context, label, 12f, color = fg, medium = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        }

    /** A tear-off calendar page: month on top, day number below. */
    fun dateBadge(context: Context, d: LocalDate, highlighted: Boolean): LinearLayout = LinearLayout(context).apply {
        val p = palette(context)
        orientation = LinearLayout.VERTICAL
        val r = dp(context, 12).toFloat()
        background = rounded(p.cardAlt, r, if (highlighted) Palette.alpha(Palette.BLUE, 0.35f) else p.divider, dp(context, 1))
        clipToOutline = true
        val month = text(context, MONTHS[d.monthValue - 1], 11f, bold = true, color = 0xFFFFFFFF.toInt()).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.06f
            setPadding(0, dp(context, 3), 0, dp(context, 3))
            background = GradientDrawable().apply {
                setColor(if (highlighted) Palette.BLUE else Palette.SLATE_LIGHT)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        addView(month, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(
            text(context, d.dayOfMonth.toString(), 23f, bold = true).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        layoutParams = LinearLayout.LayoutParams(dp(context, 54), dp(context, 60))
    }

    fun sectionTitle(context: Context, title: String, trailing: String? = null): LinearLayout = row(context).apply {
        setPadding(dp(context, 4), dp(context, 16), dp(context, 4), dp(context, 8))
        addWeighted(text(context, title.uppercase(), 13f, bold = true, color = palette(context).secondary).apply { letterSpacing = 0.08f })
        if (trailing != null) addView(text(context, trailing, 14f, medium = true, color = palette(context).secondary))
    }

    /** Full-width capsule button. */
    fun pillButton(
        context: Context,
        label: String,
        iconRes: Int?,
        background: Drawable,
        foreground: Int,
        onClick: () -> Unit,
    ): LinearLayout = row(context).apply {
        gravity = Gravity.CENTER
        this.background = background
        setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        if (iconRes != null) {
            addView(icon(context, iconRes, foreground, 20), LinearLayout.LayoutParams(dp(context, 20), dp(context, 20)).apply { rightMargin = dp(context, 8) })
        }
        addView(text(context, label, 16f, bold = true, color = foreground))
        clickable(this, dp(context, 50).toFloat(), onClick)
    }

    fun divider(context: Context, insetDp: Int = 0): View = View(context).apply {
        setBackgroundColor(palette(context).divider)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(context, 1) / 2)).apply {
            leftMargin = dp(context, insetDp)
        }
    }

    /** Screen title bar: optional back arrow, title, optional trailing view. */
    fun topBar(activity: Activity, title: String, subtitle: String? = null, back: Boolean = false, trailing: View? = null, onBack: (() -> Unit)? = null): LinearLayout =
        row(activity).apply {
            setPadding(dp(activity, if (back) 8 else 20), dp(activity, 14), dp(activity, 12), dp(activity, 6))
            if (back) {
                val b = FrameLayout(activity).apply {
                    addView(icon(activity, R.drawable.ic_back, palette(activity).text, 24), FrameLayout.LayoutParams(dp(activity, 24), dp(activity, 24), Gravity.CENTER))
                    background = rounded(0, dp(activity, 22).toFloat())
                    clickable(this, dp(activity, 22).toFloat()) { onBack?.invoke() ?: activity.finish() }
                }
                addView(b, LinearLayout.LayoutParams(dp(activity, 44), dp(activity, 44)).apply { rightMargin = dp(activity, 4) })
            }
            val titles = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            titles.addView(text(activity, title, if (back) 22f else 30f, bold = true))
            if (subtitle != null) titles.addView(text(activity, subtitle, 14f, color = palette(activity).secondary))
            addWeighted(titles)
            if (trailing != null) addView(trailing)
        }

    /** Round icon button, e.g. the gear in the top bar. */
    fun circleButton(context: Context, res: Int, onClick: () -> Unit): FrameLayout = FrameLayout(context).apply {
        val p = palette(context)
        background = rounded(p.card, dp(context, 22).toFloat())
        elevation = dp(context, 1).toFloat()
        addView(icon(context, res, p.text, 22), FrameLayout.LayoutParams(dp(context, 22), dp(context, 22), Gravity.CENTER))
        clickable(this, dp(context, 22).toFloat(), onClick)
        layoutParams = LinearLayout.LayoutParams(dp(context, 44), dp(context, 44))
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

    fun LinearLayout.addSpace(sizeDp: Int) {
        addView(View(context), LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp)))
    }
}
