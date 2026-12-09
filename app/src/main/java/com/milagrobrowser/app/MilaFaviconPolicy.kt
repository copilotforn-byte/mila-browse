package com.milagrobrowser.app

/** Favicon quality policy: prefer large originals but keep valid small icons without enlarging them. */
internal object MilaFaviconPolicy {
    const val MIN_SOURCE_SIDE = 16
    const val PREFERRED_SOURCE_SIDE = 144
    const val MAX_SOURCE_EDGE = 4096
    const val MAX_ASPECT_RATIO = 3f

    fun isUsable(width: Int, height: Int): Boolean {
        if (width < MIN_SOURCE_SIDE || height < MIN_SOURCE_SIDE) return false
        val shortSide = minOf(width, height)
        val longSide = maxOf(width, height)
        return longSide <= MAX_SOURCE_EDGE && longSide.toFloat() / shortSide <= MAX_ASPECT_RATIO
    }

    fun qualityScore(width: Int, height: Int): Int {
        if (!isUsable(width, height)) return Int.MIN_VALUE
        val shortSide = minOf(width, height)
        val ratioPenalty = (kotlin.math.abs(width - height) * 2).coerceAtMost(2048)
        return shortSide * 100 - ratioPenalty
    }

    fun keepSearching(width: Int, height: Int): Boolean =
        !isUsable(width, height) || minOf(width, height) < PREFERRED_SOURCE_SIDE

    /** Size to display in a slot while never scaling a source above its native pixel dimensions. */
    fun displaySize(sourceWidth: Int, sourceHeight: Int, slotPx: Int): Pair<Int, Int> {
        if (sourceWidth <= 0 || sourceHeight <= 0 || slotPx <= 0) return 0 to 0
        val scale = minOf(1f, slotPx.toFloat() / maxOf(sourceWidth, sourceHeight))
        return (sourceWidth * scale).toInt().coerceAtLeast(1) to
            (sourceHeight * scale).toInt().coerceAtLeast(1)
    }
}
