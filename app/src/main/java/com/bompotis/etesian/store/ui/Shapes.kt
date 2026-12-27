package com.bompotis.etesian.store.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** The N9's shapes: the squircle, and the squircle cut in half and pulled apart that buttons and fields have. */
object Shapes {
    /** Measured on the N9's own icons (the design guide's Shape page). */
    private const val N = 2.8

    /** The squircle in a square of side 1. */
    private val unit = Path().apply {
        for (i in 0 until 160) {
            val t = 2 * Math.PI * i / 160
            val x = (0.5 + 0.5 * sign(cos(t)) * abs(cos(t)).pow(2 / N)).toFloat()
            val y = (0.5 + 0.5 * sign(sin(t)) * abs(sin(t)).pow(2 / N)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    fun squircle(size: Float, left: Float = 0f, top: Float = 0f): Path =
        Path().apply { unit.transform(Matrix().apply { setScale(size, size); postTranslate(left, top) }, this) }

    /** [r] with a half squircle at its left and right end, or a straight end where [left] or [right] is false. */
    fun ends(r: RectF, left: Boolean = true, right: Boolean = true): Path {
        val h = minOf(r.height(), r.width())
        val path = Path()
        path.addRect(RectF(if (left) r.left + h / 2 else r.left, r.top, if (right) r.right - h / 2 else r.right, r.bottom), Path.Direction.CW)
        if (left) path.op(squircle(h, r.left, r.top), Path.Op.UNION)
        if (right) path.op(squircle(h, r.right - h, r.top), Path.Op.UNION)
        return path
    }

    /** A button's, field's or segment's face: lit from the top, with a [rim] that follows its ends. */
    class Face(
        private val top: Int, private val bottom: Int, private val rim: Int = 0, private val rimWidth: Float = 0f,
        private val left: Boolean = true, private val right: Boolean = true, private val stateful: Boolean = true,
    ) : Drawable() {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = rim }
        private var outer = Path()
        private var inner = Path()

        override fun onBoundsChange(b: Rect) {
            val r = RectF(b)
            outer = ends(r, left, right)
            r.inset(rimWidth, rimWidth)
            inner = if (rim != 0) ends(r, left, right) else outer
            light()
        }

        private fun light() {
            val pressed = stateful && android.R.attr.state_pressed in state
            // Pressed: the light goes.
            val (a, z) = if (pressed) Ui.shade(bottom, 0.94f) to bottom else top to bottom
            fill.shader = LinearGradient(0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(), a, z, Shader.TileMode.CLAMP)
        }

        override fun draw(canvas: Canvas) {
            if (rim != 0) canvas.drawPath(outer, edge)
            canvas.drawPath(inner, fill)
        }

        override fun isStateful() = stateful
        override fun onStateChange(state: IntArray): Boolean { light(); invalidateSelf(); return true }
        override fun setAlpha(alpha: Int) { fill.alpha = alpha; edge.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { fill.colorFilter = filter }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** The N9 switch's track (blue when on, dark when off) or, with [knob], its white squircle. */
    class Switch(private val knob: Boolean, private val dp: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun draw(canvas: Canvas) {
            val r = RectF(bounds)
            if (knob) {
                val side = 23 * dp
                paint.color = 0xFFFFFFFF.toInt()
                canvas.drawPath(squircle(side, r.centerX() - side / 2, r.centerY() - side / 2), paint)
                return
            }
            val on = android.R.attr.state_checked in state
            paint.color = if (on) Ui.shade(Ui.BLUE, 0.9f) else 0xFF181818.toInt()
            canvas.drawPath(ends(r), paint)
            r.inset(dp, dp)
            paint.color = if (on) Ui.BLUE else 0xFF2D2E2D.toInt()
            canvas.drawPath(ends(r), paint)
        }

        override fun getIntrinsicWidth() = ((if (knob) 27 else 54) * dp).toInt()
        override fun getIntrinsicHeight() = (33 * dp).toInt()
        override fun isStateful() = true
        override fun onStateChange(state: IntArray): Boolean { invalidateSelf(); return true }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
