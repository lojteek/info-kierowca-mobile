package io.github.lojteek.ikmobile

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The logo's radar, alive: rings, the "L" axes, a rotating sweep while
 * monitoring, and mint blips for caught slots.
 */
class RadarView(context: Context) : View(context) {
    /** Blips as (angle in degrees, distance 0..1). */
    var blips: List<Pair<Float, Float>> = emptyList()
        set(value) { field = value; invalidate() }

    var running = false
        set(value) {
            field = value
            if (value) start() else stop()
            invalidate()
        }

    private var angle = 0f
    private var animator: ValueAnimator? = null
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x40FFFFFF }
    private val axis = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xCCFFFFFF.toInt(); strokeCap = Paint.Cap.ROUND }
    private val sweep = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.MINT }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.alpha(Palette.MINT, 0.3f) }

    private fun start() {
        if (animator != null) return
        animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 3600
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { angle = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun stop() {
        animator?.cancel()
        animator = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (running) start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - 1f
        val density = resources.displayMetrics.density
        ring.strokeWidth = 1.2f * density
        for (i in 1..3) canvas.drawCircle(cx, cy, r * i / 3f, ring)

        if (running) {
            sweep.shader = SweepGradient(
                cx, cy,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Palette.alpha(Palette.MINT, 0.05f), Palette.alpha(Palette.MINT, 0.55f)),
                floatArrayOf(0f, 0.72f, 0.8f, 1f),
            )
            canvas.save()
            canvas.rotate(angle, cx, cy)
            canvas.drawCircle(cx, cy, r, sweep)
            canvas.restore()
        }

        // The learner "L": its arms are the radar axes.
        axis.strokeWidth = maxOf(2.5f * density, r * 0.07f)
        canvas.drawLine(cx - r * 0.55f, cy - r * 0.62f, cx - r * 0.55f, cy + r * 0.5f, axis)
        canvas.drawLine(cx - r * 0.55f, cy + r * 0.5f, cx + r * 0.62f, cy + r * 0.5f, axis)

        for ((deg, dist) in blips) {
            val a = Math.toRadians(deg.toDouble())
            val x = cx + (cos(a) * r * dist).toFloat()
            val y = cy + (sin(a) * r * dist).toFloat()
            canvas.drawCircle(x, y, maxOf(5f * density, r * 0.11f), glow)
            canvas.drawCircle(x, y, maxOf(2.5f * density, r * 0.055f), blip)
        }
    }
}
