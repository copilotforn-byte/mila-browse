package com.milagrobrowser.app

/** Deterministic decisions for the app-wide Material You palette and tint roles. */
internal object MilaColorEngine {
    fun shouldUseSystemPalette(
        sdkInt: Int,
        enabled: Boolean,
        selectedAccentIndex: Int,
        systemAccentIndex: Int
    ): Boolean = sdkInt >= 31 && (enabled || selectedAccentIndex == systemAccentIndex)

    fun fallbackAccentIndex(
        selectedAccentIndex: Int,
        systemAccentIndex: Int,
        savedManualAccentIndex: Int,
        accentCount: Int
    ): Int {
        val selected = if (selectedAccentIndex == systemAccentIndex) savedManualAccentIndex else selectedAccentIndex
        return selected.coerceIn(0, (accentCount - 1).coerceAtLeast(0))
    }

    fun tintStrength(index: Int): Float = TINT_LEVELS[index.coerceIn(TINT_LEVELS.indices)]

    data class AccentTriad(val primary: Int, val secondary: Int, val tertiary: Int)

    /** Pure RGB-to-HSV accent family generation shared by previews, native UI and home CSS. */
    fun accentTriad(seed: Int, gradientPreset: String = "aurora"): AccentTriad {
        val red = (seed ushr 16 and 0xff) / 255f
        val green = (seed ushr 8 and 0xff) / 255f
        val blue = (seed and 0xff) / 255f
        val maximum = maxOf(red, green, blue)
        val minimum = minOf(red, green, blue)
        val delta = maximum - minimum
        var hue = when {
            delta == 0f -> 0f
            maximum == red -> 60f * (((green - blue) / delta) % 6f)
            maximum == green -> 60f * (((blue - red) / delta) + 2f)
            else -> 60f * (((red - green) / delta) + 4f)
        }
        if (hue < 0f) hue += 360f
        val saturation = if (maximum == 0f) 0f else delta / maximum
        val value = maximum
        fun rotate(hueOffset: Float, saturationScale: Float, saturationFloor: Float, valueScale: Float, valueFloor: Float): Int {
            val h = ((hue + hueOffset) % 360f + 360f) % 360f
            val sat = (saturation * saturationScale).coerceIn(saturationFloor, 1f)
            val v = (value * valueScale).coerceIn(valueFloor, 1f)
            val chroma = v * sat
            val segment = h / 60f
            val x = chroma * (1f - kotlin.math.abs(segment % 2f - 1f))
            val (r1, g1, b1) = when (segment.toInt()) {
                0 -> Triple(chroma, x, 0f)
                1 -> Triple(x, chroma, 0f)
                2 -> Triple(0f, chroma, x)
                3 -> Triple(0f, x, chroma)
                4 -> Triple(x, 0f, chroma)
                else -> Triple(chroma, 0f, x)
            }
            val offset = v - chroma
            val r = ((r1 + offset) * 255f).toInt().coerceIn(0, 255)
            val g = ((g1 + offset) * 255f).toInt().coerceIn(0, 255)
            val b = ((b1 + offset) * 255f).toInt().coerceIn(0, 255)
            return (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
        val (secondaryHue, tertiaryHue) = when (gradientPreset) {
            "vivid" -> 82f to 172f
            "sunset" -> -28f to 28f
            "complement" -> 150f to 210f
            "ocean" -> 28f to 92f
            "forest" -> 42f to 112f
            "sunrise" -> -52f to 24f
            "candy" -> 112f to 198f
            "twilight" -> 74f to 146f
            "ember" -> -22f to 58f
            else -> 34f to 76f // Aurora
        }
        return AccentTriad(
            primary = seed,
            secondary = rotate(secondaryHue, 0.98f, 0.68f, 1.06f, 0.64f),
            tertiary = rotate(tertiaryHue, 0.94f, 0.62f, 0.96f, 0.56f)
        )
    }

    fun blend(first: Int, second: Int, amount: Float): Int {
        val ratio = amount.coerceIn(0f, 1f)
        val inverse = 1f - ratio
        val red = (((first ushr 16) and 0xff) * inverse + ((second ushr 16) and 0xff) * ratio).toInt()
        val green = (((first ushr 8) and 0xff) * inverse + ((second ushr 8) and 0xff) * ratio).toInt()
        val blue = ((first and 0xff) * inverse + (second and 0xff) * ratio).toInt()
        return (0xff shl 24) or (red.coerceIn(0, 255) shl 16) or
            (green.coerceIn(0, 255) shl 8) or blue.coerceIn(0, 255)
    }

    fun normalizeTintIndex(index: Int): Int = index.coerceIn(TINT_LEVELS.indices)

    val TINT_NAMES = arrayOf("Soft", "Medium", "Strong", "Extra strong")
    private val TINT_LEVELS = floatArrayOf(0.10f, 0.36f, 0.70f, 1.00f)
}
