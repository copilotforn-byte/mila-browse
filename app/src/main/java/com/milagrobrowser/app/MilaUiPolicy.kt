package com.milagrobrowser.app

/** Small, platform-independent rules shared by Mila's native design system. */
internal object MilaUiPolicy {
    private const val BLACK = -0x1000000
    private const val WHITE = -1
    private const val BLACK_WHITE_CROSSOVER = 0.179

    /** Pick the black or white foreground with the higher contrast against an sRGB fill. */
    fun accentForeground(color: Int): Int {
        fun linear(channel: Int): Double {
            val value = channel / 255.0
            return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
        }
        val red = (color shr 16) and 0xff
        val green = (color shr 8) and 0xff
        val blue = color and 0xff
        val luminance = 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
        return if (luminance > BLACK_WHITE_CROSSOVER) BLACK else WHITE
    }

    /** WCAG relative-luminance contrast ratio for two opaque sRGB colours. */
    fun contrastRatio(foreground: Int, background: Int): Double {
        fun luminance(color: Int): Double {
            fun linear(channel: Int): Double {
                val value = channel / 255.0
                return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
            }
            val red = (color shr 16) and 0xff
            val green = (color shr 8) and 0xff
            val blue = color and 0xff
            return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
        }
        val first = luminance(foreground)
        val second = luminance(background)
        val lighter = maxOf(first, second)
        val darker = minOf(first, second)
        return (lighter + 0.05) / (darker + 0.05)
    }

    /** Adjust a text/icon foreground only as far as needed to meet a contrast floor. */
    fun ensureContrast(foreground: Int, background: Int, minimumRatio: Double = 4.5): Int {
        require(minimumRatio >= 1.0) { "Minimum contrast ratio must be at least 1.0" }
        if (contrastRatio(foreground, background) >= minimumRatio) return foreground
        val blackContrast = contrastRatio(BLACK, background)
        val whiteContrast = contrastRatio(WHITE, background)
        val endpoint = if (blackContrast >= whiteContrast) BLACK else WHITE
        if (maxOf(blackContrast, whiteContrast) < minimumRatio) return endpoint

        fun blend(amount: Double): Int {
            val inverse = 1.0 - amount
            val red = (((foreground ushr 16) and 0xff) * inverse + ((endpoint ushr 16) and 0xff) * amount).toInt()
            val green = (((foreground ushr 8) and 0xff) * inverse + ((endpoint ushr 8) and 0xff) * amount).toInt()
            val blue = ((foreground and 0xff) * inverse + (endpoint and 0xff) * amount).toInt()
            return (0xff shl 24) or (red.coerceIn(0, 255) shl 16) or
                (green.coerceIn(0, 255) shl 8) or blue.coerceIn(0, 255)
        }
        var low = 0.0
        var high = 1.0
        repeat(24) {
            val middle = (low + high) / 2.0
            if (contrastRatio(blend(middle), background) >= minimumRatio) high = middle else low = middle
        }
        return blend(high)
    }

    /** Enlarges controls only; ordinary layout gutters and surfaces stay unchanged. */
    fun touchTargetSize(requestedDp: Int, largeTargets: Boolean, minimumDp: Int = 48): Int =
        if (largeTargets) requestedDp.coerceAtLeast(minimumDp.coerceAtLeast(1)) else requestedDp
}


/** Geometry contract for every anchored menu, palette and floating settings surface. */
internal object MilaPopupGeometryPolicy {
    data class Bounds(val left: Int, val top: Int, val width: Int, val height: Int)

    fun place(
        frameLeft: Int,
        frameTop: Int,
        frameRight: Int,
        frameBottom: Int,
        requestedWidth: Int,
        requestedHeight: Int,
        anchorLeft: Int,
        anchorTop: Int,
        anchorWidth: Int,
        anchorHeight: Int,
        margin: Int,
        spacing: Int
    ): Bounds {
        val frameWidth = (frameRight - frameLeft).coerceAtLeast(1)
        val frameHeight = (frameBottom - frameTop).coerceAtLeast(1)
        val horizontalMargin = margin.coerceAtLeast(0).coerceAtMost((frameWidth - 1) / 2)
        val verticalMargin = margin.coerceAtLeast(0).coerceAtMost((frameHeight - 1) / 2)
        val width = requestedWidth.coerceAtLeast(1).coerceAtMost((frameWidth - horizontalMargin * 2).coerceAtLeast(1))
        val height = requestedHeight.coerceAtLeast(1).coerceAtMost((frameHeight - verticalMargin * 2).coerceAtLeast(1))
        val minLeft = frameLeft + horizontalMargin
        val maxLeft = (frameRight - width - horizontalMargin).coerceAtLeast(minLeft)
        val left = (anchorLeft + anchorWidth - width).coerceIn(minLeft, maxLeft)

        val below = anchorTop + anchorHeight + spacing.coerceAtLeast(0)
        val above = anchorTop - height - spacing.coerceAtLeast(0)
        val belowSpace = (frameBottom - verticalMargin - below).coerceAtLeast(0)
        val aboveSpace = (anchorTop - frameTop - verticalMargin).coerceAtLeast(0)
        val desiredTop = when {
            height <= belowSpace -> below
            height <= aboveSpace -> above
            belowSpace >= aboveSpace -> frameBottom - verticalMargin - height
            else -> frameTop + verticalMargin
        }
        val minTop = frameTop + verticalMargin
        val maxTop = (frameBottom - height - verticalMargin).coerceAtLeast(minTop)
        val top = desiredTop.coerceIn(minTop, maxTop)
        return Bounds(left, top, width, height)
    }

    fun availableWidth(frameWidth: Int, margin: Int, requestedWidth: Int): Int {
        val safeFrame = frameWidth.coerceAtLeast(1)
        val safeMargin = margin.coerceAtLeast(0).coerceAtMost((safeFrame - 1) / 2)
        return requestedWidth.coerceAtLeast(1).coerceAtMost((safeFrame - safeMargin * 2).coerceAtLeast(1))
    }

    fun availableHeight(frameHeight: Int, margin: Int, requestedHeight: Int): Int {
        val safeFrame = frameHeight.coerceAtLeast(1)
        val safeMargin = margin.coerceAtLeast(0).coerceAtMost((safeFrame - 1) / 2)
        return requestedHeight.coerceAtLeast(1).coerceAtMost((safeFrame - safeMargin * 2).coerceAtLeast(1))
    }
}
