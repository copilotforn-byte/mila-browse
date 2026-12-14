package com.milagrobrowser.app

import androidx.core.graphics.withTranslation
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.text.TextPaint
import kotlin.math.min

/** Chrome-style tab outline from a native Android vector, with a live count overlaid. */
class ChromeTabCountDrawable(context: Context, tint: Int) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val textScale = MilaDesignSystem.textScale(context)
    private val fontWeight = MilaTypographySystem.resolveWeight(
        sizeSp = 10.5f,
        bold = false,
        accessibilityBold = MilaDesignSystem.accessibility(context).boldText
    )
    private val tabShape = context.getDrawable(R.drawable.ic_tab_counter)!!.mutate().apply {
        setTint(tint)
    }
    private val numberPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        textAlign = Paint.Align.CENTER
        typeface = when (fontWeight) {
            MilaFontWeight.REGULAR -> android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            MilaFontWeight.MEDIUM -> android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            MilaFontWeight.BOLD -> android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        }
    }
    private var tabCount = 0
    private var alphaValue = 255

    fun updateCount(value: Int) {
        val next = value.coerceAtLeast(0)
        if (tabCount == next) return
        tabCount = next
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val unit = min(b.width(), b.height()) / 24f
        val left = b.left + (b.width() - 24f * unit) / 2f
        val top = b.top + (b.height() - 24f * unit) / 2f
        canvas.withTranslation(left, top) {
            scale(unit, unit)
            tabShape.alpha = alphaValue
            tabShape.setBounds(0, 0, 24, 24)
            tabShape.draw(this)
            val countText = when {
                tabCount <= 0 -> ""
                tabCount > 99 -> "99+"
                else -> tabCount.toString()
            }
            if (countText.isNotEmpty()) {
                numberPaint.textSize = when {
                    countText.length == 1 -> 10.5f
                    countText.length == 2 -> 8.3f
                    else -> 6.7f
                }
                numberPaint.textSize *= textScale
                numberPaint.alpha = alphaValue
                val metrics = numberPaint.fontMetrics
                val baseline = 12f - (metrics.ascent + metrics.descent) / 2f
                drawText(countText, 12f, baseline, numberPaint)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha.coerceIn(0, 255)
        tabShape.alpha = alphaValue
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        tabShape.colorFilter = colorFilter
        numberPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android graphics API")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = (24f * density).toInt()
    override fun getIntrinsicHeight(): Int = (24f * density).toInt()
}
