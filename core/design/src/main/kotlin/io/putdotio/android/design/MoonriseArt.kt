package io.putdotio.android.design

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.geometry.Offset
import androidx.core.graphics.withSave
import androidx.core.graphics.withScale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

internal data class NightSky(val stars: Bitmap, val moon: Bitmap, val saucer: Bitmap)

private fun clamp(v: Float) = v.coerceIn(0f, 1f)
private fun out(v: Float) = (1 - clamp(v)).let { 1 - it * it * it }

// The guide specifies the drawing in a 350-unit viewport and seconds, including the seeded offsets.
@Suppress("MagicNumber")
internal class MoonriseArt(private val logo: Bitmap, private val sky: NightSky?, private val format: MoonriseFormat) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val source = Rect()
    private val dest = RectF()
    private val scale = format.mark / 376f
    private val x = (350f - format.mark) / 2
    private val y get() = (viewportHeight - 112 * scale) / 2
    private var viewportHeight = 0f
    private var t = 0f
    private val gold = 0xfffdce45.toInt()
    private val bounds = intArrayOf(0, 82, 162, 223, 255, 295, 376)
    private fun noise(i: Int) = (abs(sin(i * 937.47) * 9781.43) % 1).toFloat()
    private fun smooth(v: Float) = clamp(v).let { it * it * (3 - 2 * it) }

    fun draw(canvas: Canvas, identity: MoonriseIdentity, millis: Long, w: Float, h: Float) {
        if (w <= 0 || h <= 0) return
        t = millis / 1000f
        viewportHeight = h * 350f / w
        canvas.withScale(w / 350f, w / 350f) {
            paint.color = Color.WHITE
            when (identity) {
                MoonriseIdentity.CHARCOAL -> pixelDrop()
                MoonriseIdentity.BLUEPRINT -> plot()
                MoonriseIdentity.STARFIELD -> encounter(requireNotNull(sky))
            }
        }
    }

    private fun Canvas.part(left: Int, top: Int, w: Int, h: Int, offset: Offset = Offset.Zero) {
        source.set(left * 3, top * 3, (left + w) * 3, (top + h) * 3)
        val l = x + left * scale + offset.x
        val upper = y + top * scale + offset.y
        dest.set(l, upper, l + w * scale, upper + h * scale)
        drawBitmap(logo, source, dest, paint)
    }

    private fun Canvas.spark(cx: Float, cy: Float, r: Float, color: Int) {
        paint.color = color
        drawRect(cx - r, cy - r / 4, cx + r, cy + r / 4, paint)
        drawRect(cx - r / 4, cy - r, cx + r / 4, cy + r, paint)
    }

    private fun Canvas.pixelDrop() {
        if (t >= 1.32f) return part(0, 0, 376, 112)
        paint.alpha = 33
        part(0, 0, 376, 112)
        paint.alpha = 255
        for (i in 0 until bounds.lastIndex) {
            val start = bounds[i]
            val span = bounds[i + 1] - start
            val u = (t - i * .055f) / .43f
            when {
                i == 3 -> part(start, 0, span, 60, Offset(0f, -(1 - out((t - .11f) / .4f)) * 36))
                u >= 1.1f -> part(start, 0, span, 112)
                else -> pixels(start, span, u)
            }
        }
        val u = clamp((t - .05f) / .78f)
        val px = x + (8 + 231 * u) * scale
        val py = y + 76 * scale - (1 - u) * 24 - abs(sin(PI.toFloat() * 3 * u)) * (1 - u * .7f) * 64
        if (u < 1) {
            paint.color = gold
            drawRect(px - 5, py - 5, px + 5, py + 5, paint)
        } else {
            part(223, 60, 32, 52)
            val f = out((t - .83f) / .4f)
            repeat(8) { spark(px + cos(it * .785f) * 22 * f, py + sin(it * .785f) * 22 * f, 3 * (1 - f), gold) }
        }
    }

    private fun Canvas.pixels(start: Int, span: Int, u: Float) {
        val bounce = sin(clamp((u - .65f) / .45f) * PI.toFloat()) * 5
        for (row in 0 until 112 step 14) {
            for (col in 0 until span step 14) {
                val f = out(u * 1.45f - noise(col * 7 + row) * .35f)
                paint.alpha = (255 * f).toInt()
                part(
                    start + col, row, min(14, span - col), 14,
                    Offset(
                        (noise(col + row) * 2 - 1) * 24 * (1 - f),
                        -(1 - f) * (32 + noise(col * 9 + row) * 65) - bounce,
                    ),
                )
            }
        }
        paint.alpha = 255
    }

    private fun Canvas.encounter(art: NightSky) {
        val height = viewportHeight
        var top = -350f
        while (top < height) {
            dest.set(0f, top + t * 2, 350f, top + t * 2 + 350)
            drawBitmap(art.stars, null, dest, paint)
            top += 350
        }
        repeat(20) { i ->
            val py = noise(i + 7) * height
            if (abs(py - height / 2) > format.mark * .18f) {
                spark(noise(i + 12) * 350, py, 1.9f + 1.6f * sin(t * 3 + i), if (i % 3 == 0) gold else Color.WHITE)
            }
        }
        val moon = min(420f, height * .74f)
        val rise = height - moon * (.17f + .29f * out(t / .9f))
        dest.set(-moon * .4f, rise, moon * .6f, rise + moon)
        drawBitmap(art.moon, null, dest, paint)
        val dotX = x + 273 * scale
        val dotY = y + 28 * scale
        val lift = smooth((t - .48f) / .44f) - smooth((t - 1.13f) / .34f)
        val drift = smooth((t - 1.6f) / .7f)
        val approach = 1 - out(t / .56f)
        val sx = dotX + approach * 170 + drift * (16 + sin(t * 3) * 6)
        val sy = height * .255f + sin(t * 4) * 3
        beam(sx, sy, dotX, dotY)
        part(0, 0, 255, 112)
        part(255, 46, 40, 66)
        part(295, 0, 81, 112)
        val ship = format.ship
        part(255, 0, 40, 46, Offset(0f, (sy + ship * .23f - dotY) * lift))
        translate(sx, sy)
        rotate(Math.toDegrees((-approach * .38 + sin(t * 3) * .045)).toFloat())
        dest.set(-ship / 2, -ship * .23f, ship / 2, ship * .23f)
        drawBitmap(art.saucer, null, dest, paint)
    }

    private fun Canvas.beam(sx: Float, sy: Float, dotX: Float, dotY: Float) {
        val opacity = clamp((t - .36f) * 9) * clamp((1.56f - t) * 8)
        if (opacity <= 0) return
        paint.alpha = (opacity * 255).toInt()
        paint.shader = LinearGradient(sx, sy, sx, dotY, 0x99ffdc7b.toInt(), 0x10ffdc7b, Shader.TileMode.CLAMP)
        drawPath(Path().apply {
            moveTo(sx - 4, sy)
            lineTo(dotX - 15, dotY + 4)
            lineTo(dotX + 15, dotY + 4)
            lineTo(sx + 4, sy)
            close()
        }, paint)
        paint.shader = null
        repeat(6) { j ->
            val py = sy + (dotY - sy) * ((j / 6f + 2 - t * .84f) % 1)
            spark(dotX + sin(j * 4f) * 5, py, 1.4f, Color.argb(opacity, 1f, 1f, 1f))
        }
        paint.alpha = 255
    }

    private fun Canvas.plot() {
        val height = viewportHeight
        val grid = out(t / .55f)
        paint.strokeWidth = .7f
        for (i in -20..20) {
            paint.color = if (i % 4 == 0) 0x44ffffff else 0x22ffffff
            val offset = i * 20
            drawLine(175f + offset, height / 2 * (1 - grid), 175f + offset, height / 2 * (1 + grid), paint)
            drawLine(175 * (1 - grid), height / 2 + offset, 175 * (1 + grid), height / 2 + offset, paint)
        }
        val trace = smooth(t / .95f)
        paint.alpha = 43
        part(0, 0, 376, 112)
        paint.alpha = 255
        withSave {
            clipRect(x, y, x + format.mark * trace, y + 112 * scale)
            part(0, 0, 376, 112)
        }
        if (t >= 1.38f) return
        val opacity = clamp((1.38f - t) * 3)
        val px = x + format.mark * trace
        val py = y + (56 + 35 * sin(38 * trace)) * scale
        paint.strokeWidth = 1f
        paint.color = Color.argb(opacity * .6f, 1f, 1f, 1f)
        paint.pathEffect = DashPathEffect(floatArrayOf(4f, 4f), 0f)
        for (v in floatArrayOf(y + 16 * scale, y + 96 * scale)) drawLine(0f, v, 350f, v, paint)
        for (v in floatArrayOf(x, x + format.mark)) drawLine(v, 0f, v, height, paint)
        paint.pathEffect = null
        paint.alpha = (opacity * 170).toInt()
        drawLine(px, 0f, px, height, paint)
        paint.alpha = (opacity * 136).toInt()
        drawLine(0f, py, 350f, py, paint)
        paint.alpha = (opacity * 255).toInt()
        paint.style = Paint.Style.STROKE
        drawCircle(px, py, 7f, paint)
        paint.style = Paint.Style.FILL
        spark(px, py, 4f, paint.color)
    }
}
