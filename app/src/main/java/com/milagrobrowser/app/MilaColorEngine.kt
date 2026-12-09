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

    fun normalizeTintIndex(index: Int): Int = index.coerceIn(TINT_LEVELS.indices)

    val TINT_NAMES = arrayOf("Soft", "Medium", "Strong", "Extra strong")
    private val TINT_LEVELS = floatArrayOf(0.10f, 0.36f, 0.70f, 1.00f)
}
