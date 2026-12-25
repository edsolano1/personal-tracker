package com.edsolano.tracker.widget

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import kotlin.math.ceil

/** The same sky, hills and wallet as the ride in the wallet's Story, drawn to fit the widget. Sizes are in dp. */
object WidgetArt {
    fun tall(h: Float) = h >= 110f
    fun wide(w: Float) = w >= 250f

    /** A tiny widget is all number. */
    fun hasWallet(w: Float, h: Float) = tall(h) || (w >= 150f && h >= 76f)

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun Canvas.box(l: Float, t: Float, w: Float, h: Float, r: Float, color: Int) {
        p.reset(); p.isAntiAlias = true; p.color = color
        drawRoundRect(l, t, l + w, t + h, r, r, p)
    }

    private fun Canvas.dot(x: Float, y: Float, r: Float, color: Int) {
        p.reset(); p.isAntiAlias = true; p.color = color
        drawCircle(x, y, r, p)
    }

    private fun Canvas.line(x0: Float, y0: Float, x1: Float, y1: Float, w: Float, color: Int, round: Boolean = true) {
        p.reset(); p.isAntiAlias = true; p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = w
        p.strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
        drawLine(x0, y0, x1, y1, p)
    }

    @Synchronized
    fun draw(c: Canvas, w: Float, h: Float, left: Double, along: Float?) {
        val over = left <= -0.5
        val tall = tall(h)
        val wide = wide(w)
        p.reset(); p.isAntiAlias = true
        p.shader = LinearGradient(0f, 0f, 0f, h, argb(if (over) "F2B5A8" else "8FD0EE"), argb(if (over) "FCE9E2" else "EAF8F1"), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)

        val sun = argb(if (over) "F58B4E" else "FFD25C")
        if (tall) {
            // On a narrow one the words need the whole top.
            if (wide) c.dot(w - 30f, 30f, 15f, sun) else if (h > 140f) c.dot(w - 32f, h * .48f, 14f, sun)
            if (h > 140f) cloud(c, w - if (wide) 74f else 66f, h * .53f, if (wide) .8f else .7f)
            if (wide) cloud(c, w * .55f, 34f, .9f)
        } else if (hasWallet(w, h)) {
            c.dot(w - 24f, 20f, 10f, sun)
            if (wide) cloud(c, w - 96f, 26f, .6f)
        }
        hill(c, w, h, h * .78f, h * .72f, argb(if (over) "F2B09B" else "C3E8CF"))
        hill(c, w, h, h * .92f, h * .86f, argb(if (over) "E78F78" else "94CFAF"))

        if (!hasWallet(w, h)) return
        // The track, payday to payday. A short, narrow widget has no room for it, so the wallet just parks.
        val floor = h - if (tall) 26f else 15f
        val size = if (tall) (h / 230f).coerceIn(.55f, 1f) else .62f
        val a = if (tall) 20f else if (wide) 150f else 16f
        val b = w - if (tall) 20f else 16f
        val roll = along != null && (tall || wide)
        val x = if (roll) (a + (b - a) * along!!).coerceIn(a + 34f * size, b - 34f * size) else b - 32f * size
        val thick = if (tall) 5f else 3.6f
        c.line(a, floor, b, floor, thick + 2.6f, 0x4715201A)
        c.line(a, floor, b, floor, thick, argb("FFFFFF"))
        if (roll) c.line(a, floor, x, floor, thick, argb(if (over) "D8362B" else "1F9E5C"))
        c.save()
        c.translate(x, floor - 3f * size)
        c.scale(size, size)
        wallet(c, left, over)
        c.restore()
    }

    private fun argb(hex: String) = (0xFF shl 24) or hex.toInt(16)

    private fun hill(c: Canvas, w: Float, h: Float, a: Float, b: Float, color: Int) {
        val path = Path().apply {
            moveTo(0f, h); lineTo(0f, a)
            cubicTo(w * .3f, a - h * .16f, w * .45f, b + h * .1f, w * .7f, b)
            quadTo(w * .88f, b - h * .05f, w, b + h * .05f)
            lineTo(w, h); close()
        }
        p.reset(); p.isAntiAlias = true; p.color = color
        c.drawPath(path, p)
    }

    private fun cloud(c: Canvas, x: Float, y: Float, s: Float) {
        val path = Path().apply {
            addCircle(x, y, 9 * s, Path.Direction.CW)
            addCircle(x + 12 * s, y - 6 * s, 12 * s, Path.Direction.CW)
            addCircle(x + 27 * s, y, 9 * s, Path.Direction.CW)
            addRoundRect(x - 9 * s, y - s, x + 36 * s, y + 9 * s, 5 * s, 5 * s, Path.Direction.CW)
        }
        p.reset(); p.isAntiAlias = true; p.color = 0xD0FFFFFF.toInt()
        c.drawPath(path, p)
    }

    /** The ride's wallet: one bill for about every $90, none when he's over. */
    private fun wallet(c: Canvas, left: Double, over: Boolean) {
        val n = ceil(left / 90).toInt().coerceIn(0, 10)
        for (i in 0 until n) {
            val off = i - (n - 1) / 2f
            c.save()
            c.translate(off * 3.2f, -34f)
            c.rotate(off * 7.45f)
            c.box(-9f, -30f, 18f, 34f, 2.5f, argb("1F6E48"))
            c.box(-7.9f, -28.9f, 15.8f, 31.8f, 1.7f, argb(if (i % 2 == 1) "3FC47A" else "5FE09A"))
            c.dot(0f, -17f, 4f, argb("1F6E48"))
            c.restore()
        }
        val body = argb(if (over) "B3261E" else "125C38")
        val flap = argb(if (over) "8E1610" else "0C4529")
        c.box(-29f, -38f, 58f, 31f, 9f, body)
        val top = Path().apply { addRoundRect(-29f, -38f, 29f, -27f, floatArrayOf(9f, 9f, 9f, 9f, 3f, 3f, 3f, 3f), Path.Direction.CW) }
        p.reset(); p.isAntiAlias = true; p.color = flap
        c.drawPath(top, p)
        c.box(11f, -27f, 21f, 13f, 6.5f, argb("FFC93C"))
        c.dot(19f, -20.5f, 3f, if (over) flap else body)
        c.box(-34f, -10f, 68f, 6f, 3f, argb("FFC93C"))
        for (x in listOf(-19f, 19f)) {
            c.dot(x, -2f, 8f, argb("15201A"))
            c.line(x - 4.5f, -2f, x + 4.5f, -2f, 2f, argb("FFFFFF"), round = false)
            c.line(x, -6.5f, x, 2.5f, 2f, argb("FFFFFF"), round = false)
        }
    }
}
