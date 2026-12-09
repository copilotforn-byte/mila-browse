package com.milagrobrowser.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import android.graphics.PixelFormat

/**
 * Lightweight, locally drawn flat artwork used for profile, page, tab and bookmark artwork.
 * Motif, composition and accent tones are deterministic for a seed, so the same
 * profile or website keeps its illustration without fetching or caching image files.
 */
class FlatIllustrationDrawable(
    private val seed: String,
    palette: Palette
) : Drawable() {
    private val primary = palette.accent
    private val secondary = palette.secondaryAccent
    private val tertiary = palette.accentEnd
    private val paper = if (palette.isDark) blend(palette.surface, Color.WHITE, 0.16f)
        else blend(palette.surface, Color.WHITE, 0.72f)
    private val shade = if (palette.isDark) blend(palette.surface, Color.BLACK, 0.12f)
        else blend(palette.surface, Color.BLACK, 0.08f)
    private val motif = Math.floorMod(seed.lowercase().hashCode(), 8)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val shape = RectF()
    private val clip = Path()
    private var drawableAlpha = 255

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.width() <= 0 || bounds.height() <= 0) return
        val side = minOf(bounds.width(), bounds.height()).toFloat()
        canvas.withTranslation(
            bounds.left + (bounds.width() - side) / 2f,
            bounds.top + (bounds.height() - side) / 2f
        ) {
            scale(side / 100f, side / 100f)
            shape.set(1f, 1f, 99f, 99f)
            fill.color = applyAlpha(paper)
            MilaSurfaceEngine.drawRoundedRect(this, shape, fill)
            clip.reset()
            MilaSurfaceEngine.addRoundedRect(clip, shape, Path.Direction.CW)
            withClip(clip) { drawMotif(this) }
        }
    }

    private fun drawMotif(canvas: Canvas) {
        val a = applyAlpha(primary)
        val b = applyAlpha(secondary)
        val c = applyAlpha(tertiary)
        val w = 6.2f
        when (motif) {
            0 -> { // Conversation card
                fill.color = a
                shape.set(17f, 22f, 83f, 70f)
                MilaSurfaceEngine.drawRoundedRect(canvas, shape, fill)
                val tail = Path().apply { moveTo(31f, 64f); lineTo(25f, 82f); lineTo(48f, 66f); close() }
                canvas.drawPath(tail, fill)
                fill.color = applyAlpha(Color.WHITE)
                canvas.drawCircle(36f, 46f, 4f, fill)
                canvas.drawCircle(50f, 46f, 4f, fill)
                canvas.drawCircle(64f, 46f, 4f, fill)
                fill.color = b
                canvas.drawCircle(78f, 23f, 8f, fill)
            }
            1 -> { // Globe / discovery
                fill.color = b
                canvas.drawCircle(50f, 50f, 32f, fill)
                stroke.color = applyAlpha(Color.WHITE)
                stroke.strokeWidth = w
                shape.set(31f, 18f, 69f, 82f)
                canvas.drawOval(shape, stroke)
                canvas.drawLine(18f, 50f, 82f, 50f, stroke)
                shape.set(22f, 34f, 78f, 66f)
                canvas.drawOval(shape, stroke)
                fill.color = a
                canvas.drawCircle(72f, 27f, 8f, fill)
            }
            2 -> { // Folder / collection
                fill.color = c
                val folder = Path().apply {
                    moveTo(13f, 32f); quadTo(13f, 24f, 22f, 24f)
                    lineTo(43f, 24f); lineTo(52f, 34f); lineTo(78f, 34f)
                    quadTo(87f, 34f, 87f, 43f); lineTo(82f, 75f)
                    quadTo(81f, 82f, 73f, 82f); lineTo(22f, 82f)
                    quadTo(14f, 82f, 13f, 74f); close()
                }
                canvas.drawPath(folder, fill)
                fill.color = a
                shape.set(22f, 42f, 77f, 70f)
                MilaSurfaceEngine.drawRoundedRect(canvas, shape, fill)
                fill.color = applyAlpha(Color.WHITE)
                MilaSurfaceEngine.drawRoundedRect(canvas, RectF(31f, 50f, 46f, 54f), fill)
                MilaSurfaceEngine.drawRoundedRect(canvas, RectF(31f, 59f, 65f, 63f), fill)
            }
            3 -> { // Media / play
                fill.color = a
                shape.set(18f, 16f, 82f, 84f)
                MilaSurfaceEngine.drawRoundedRect(canvas, shape, fill)
                fill.color = c
                canvas.drawCircle(69f, 30f, 8f, fill)
                fill.color = applyAlpha(Color.WHITE)
                val play = Path().apply {
                    moveTo(42f, 34f); quadTo(38f, 32f, 38f, 40f)
                    lineTo(38f, 65f); quadTo(38f, 72f, 45f, 68f)
                    lineTo(67f, 56f); quadTo(74f, 52f, 67f, 48f); close()
                }
                canvas.drawPath(play, fill)
            }
            4 -> { // Envelope / messages
                fill.color = b
                shape.set(14f, 25f, 86f, 76f)
                MilaSurfaceEngine.drawRoundedRect(canvas, shape, fill)
                fill.color = applyAlpha(Color.WHITE)
                val flap = Path().apply { moveTo(18f, 32f); lineTo(50f, 57f); lineTo(82f, 32f) }
                stroke.color = applyAlpha(Color.WHITE)
                stroke.strokeWidth = 6f
                canvas.drawPath(flap, stroke)
                stroke.color = a
                stroke.strokeWidth = 5f
                val left = Path().apply { moveTo(18f, 69f); lineTo(39f, 51f) }
                val right = Path().apply { moveTo(82f, 69f); lineTo(61f, 51f) }
                canvas.drawPath(left, stroke)
                canvas.drawPath(right, stroke)
                fill.color = c
                canvas.drawCircle(78f, 24f, 8f, fill)
            }
            5 -> { // Code / tools
                fill.color = shade
                shape.set(14f, 19f, 86f, 81f)
                MilaSurfaceEngine.drawRoundedRect(canvas, shape, fill)
                stroke.color = a
                stroke.strokeWidth = 8f
                val left = Path().apply { moveTo(43f, 37f); lineTo(29f, 50f); lineTo(43f, 63f) }
                val right = Path().apply { moveTo(57f, 37f); lineTo(71f, 50f); lineTo(57f, 63f) }
                canvas.drawPath(left, stroke)
                canvas.drawPath(right, stroke)
                stroke.color = c
                stroke.strokeWidth = 6f
                canvas.drawLine(55f, 30f, 45f, 70f, stroke)
            }
            6 -> { // Plant / growth
                fill.color = c
                shape.set(28f, 61f, 72f, 84f)
                MilaSurfaceEngine.drawRoundedRect(canvas, shape, fill)
                fill.color = a
                val stem = Path().apply { moveTo(50f, 65f); cubicTo(49f, 49f, 52f, 37f, 50f, 23f) }
                stroke.color = a
                stroke.strokeWidth = 5f
                canvas.drawPath(stem, stroke)
                val leafLeft = Path().apply {
                    moveTo(49f, 48f); cubicTo(19f, 49f, 20f, 25f, 43f, 30f)
                    cubicTo(49f, 34f, 51f, 42f, 49f, 48f); close()
                }
                val leafRight = Path().apply {
                    moveTo(51f, 40f); cubicTo(79f, 39f, 81f, 18f, 58f, 22f)
                    cubicTo(52f, 26f, 49f, 34f, 51f, 40f); close()
                }
                canvas.drawPath(leafLeft, fill)
                fill.color = b
                canvas.drawPath(leafRight, fill)
            }
            else -> { // Spark / planner
                fill.color = shade
                shape.set(17f, 17f, 83f, 83f)
                MilaSurfaceEngine.drawRoundedRect(canvas, shape, fill)
                fill.color = a
                drawStar(canvas, 48f, 48f, 24f, 11f)
                fill.color = c
                canvas.drawCircle(76f, 25f, 7f, fill)
                fill.color = b
                canvas.drawCircle(25f, 74f, 6f, fill)
                fill.color = applyAlpha(Color.WHITE)
                canvas.drawCircle(48f, 48f, 5f, fill)
            }
        }
        // A small secondary geometric accent changes with the seed but stays in the same
        // rounded-square composition system.
        fill.color = applyAlpha(if (motif % 2 == 0) tertiary else secondary)
        canvas.drawCircle(82f, 80f, 4f + (motif % 3), fill)
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, outer: Float, inner: Float) {
        val path = Path()
        for (i in 0 until 10) {
            val angle = Math.PI * i / 5.0 - Math.PI / 2.0
            val radius = if (i % 2 == 0) outer else inner
            val x = cx + kotlin.math.cos(angle).toFloat() * radius
            val y = cy + kotlin.math.sin(angle).toFloat() * radius
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, fill)
    }

    private fun applyAlpha(color: Int): Int =
        Color.argb(Color.alpha(color) * drawableAlpha / 255, Color.red(color), Color.green(color), Color.blue(color))

    override fun setAlpha(alpha: Int) {
        drawableAlpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        fill.colorFilter = colorFilter
        stroke.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android graphics API")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = 96
    override fun getIntrinsicHeight(): Int = 96

    companion object {
        private fun blend(a: Int, b: Int, ratio: Float): Int {
            val t = ratio.coerceIn(0f, 1f)
            return Color.rgb(
                (Color.red(a) * (1f - t) + Color.red(b) * t).toInt(),
                (Color.green(a) * (1f - t) + Color.green(b) * t).toInt(),
                (Color.blue(a) * (1f - t) + Color.blue(b) * t).toInt()
            )
        }
    }
}
