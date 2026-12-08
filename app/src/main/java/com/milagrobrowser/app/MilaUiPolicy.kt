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

    /** Enlarges controls only; ordinary layout gutters and surfaces stay unchanged. */
    fun touchTargetSize(requestedDp: Int, largeTargets: Boolean, minimumDp: Int = 48): Int =
        if (largeTargets) requestedDp.coerceAtLeast(minimumDp.coerceAtLeast(1)) else requestedDp
}
