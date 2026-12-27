package com.sh4d.autocachecleaner

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.sin

private fun loop(ms: Long, onFrame: (Float) -> Unit) = ValueAnimator.ofFloat(0f, 1f).apply {
    duration = ms
    repeatCount = ValueAnimator.INFINITE
    interpolator = LinearInterpolator()
    addUpdateListener { onFrame(it.animatedValue as Float) }
}

/** Potted plant: leaves sway and the halo breathes, faster while a task runs. */
class PlantView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private val anim = loop(10_000) { phase = it; invalidate() }
    var busy = false
        set(v) {
            if (field == v) return
            field = v
            val running = anim.isStarted
            anim.duration = if (v) 1800 else 10_000
            if (running) { anim.cancel(); anim.start() }
        }

    // colour, base angle, length, width
    private val leaves = listOf(
        Triple(0xFF4F7D45, -68f, 66f), Triple(0xFF6E9C58, 62f, 76f), Triple(0xFF86B36A, 2f, 94f),
        Triple(0xFF5C8B4D, 36f, 82f), Triple(0xFF77A660, -42f, 68f)
    )

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) anim.resume() else anim.pause()
    }

    override fun onDraw(canvas: Canvas) {
        val s = width / 140f
        canvas.save()
        canvas.scale(s, s)
        val wave = sin(phase * 2 * PI).toFloat()
        paint.color = Color.parseColor("#14BEE2BE")
        canvas.drawCircle(70f, 66f, 58f * (1f + 0.07f * wave), paint)
        leaves.forEachIndexed { i, (color, angle, len) ->
            canvas.save()
            canvas.rotate(angle + 3.5f * sin(phase * 2 * PI + i).toFloat(), 70f, 108f)
            paint.color = color.toInt()
            val leaf = Path().apply {
                moveTo(70f, 108f)
                quadTo(70f - len * 0.27f, 108f - len * 0.55f, 70f, 108f - len)
                quadTo(70f + len * 0.27f, 108f - len * 0.55f, 70f, 108f)
                close()
            }
            canvas.drawPath(leaf, paint)
            canvas.restore()
        }
        paint.color = 0xFFE4E8E0.toInt()
        val pot = Path().apply { moveTo(42f, 106f); lineTo(98f, 106f); lineTo(92f, 144f); quadTo(90f, 150f, 82f, 150f); lineTo(58f, 150f); quadTo(50f, 150f, 48f, 144f); close() }
        canvas.drawPath(pot, paint)
        paint.color = 0xFFF3F5EF.toInt()
        canvas.drawRoundRect(RectF(39f, 102f, 101f, 111f), 4.5f, 4.5f, paint)
        canvas.restore()
    }
}

/** The main button with a soft shine sweeping across it. */
class ShineButton(context: Context) : TextView(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val matrixShift = Matrix()
    private var shader: Shader? = null
    private var phase = 0f
    private val anim = loop(4500) { phase = it; invalidate() }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) anim.resume() else anim.pause()
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        shader = LinearGradient(0f, 0f, w * 0.4f, 0f, intArrayOf(0, 0x73FFFFFF, 0), null, Shader.TileMode.CLAMP)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = shader ?: return
        if (phase > 0.35f) return
        matrixShift.setTranslate(width * (phase / 0.35f * 1.5f - 0.45f), 0f)
        s.setLocalMatrix(matrixShift)
        paint.shader = s
        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), height / 2f, height / 2f, paint)
    }
}

/** Thin line under the status text: swipes only while running. */
class ProgressLine(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pos = 0f
    private val anim = loop(1250) { pos = it; invalidate() }
    var phase = Phase.IDLE
        set(v) {
            field = v
            if (v == Phase.RUNNING) { if (!anim.isStarted) anim.start() } else anim.cancel()
            invalidate()
        }

    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.color = if (phase == Phase.FAILED) Palette.error else Palette.mint
        when (phase) {
            Phase.RUNNING -> canvas.drawRoundRect(w * (pos * 1.4f - 0.4f), 0f, w * (pos * 1.4f), h, h, h, paint)
            Phase.SUCCESS, Phase.FAILED -> canvas.drawRect(0f, 0f, w, h, paint)
            Phase.IDLE -> Unit
        }
    }
}
