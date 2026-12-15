package com.milagrobrowser.core

/**
 * Toolkit-independent responsive layout rules shared by every native screen and
 * browser component. Individual components may choose different densities, but
 * their breakpoints live here so they cannot drift independently.
 */
enum class AdaptiveWindowClass { COMPACT, MEDIUM, EXPANDED }

object AdaptiveWindowPolicy {
    const val COMPACT_MAX_WIDTH_DP = 599
    const val MEDIUM_MAX_WIDTH_DP = 839
    const val NARROW_PHONE_MAX_WIDTH_DP = 379

    fun sizeClass(widthDp: Int): AdaptiveWindowClass = when {
        widthDp < 600 -> AdaptiveWindowClass.COMPACT
        widthDp < 840 -> AdaptiveWindowClass.MEDIUM
        else -> AdaptiveWindowClass.EXPANDED
    }

    fun contentMaxWidthDp(widthDp: Int): Int = when (sizeClass(widthDp)) {
        AdaptiveWindowClass.COMPACT -> 600
        AdaptiveWindowClass.MEDIUM -> 840
        AdaptiveWindowClass.EXPANDED -> 1200
    }

    fun horizontalInsetDp(widthDp: Int): Int = when (sizeClass(widthDp)) {
        AdaptiveWindowClass.COMPACT -> 16
        AdaptiveWindowClass.MEDIUM -> 24
        AdaptiveWindowClass.EXPANDED -> 32
    }

    fun profileGridColumns(widthDp: Int): Int = when (sizeClass(widthDp)) {
        AdaptiveWindowClass.COMPACT -> 3
        AdaptiveWindowClass.MEDIUM -> 4
        AdaptiveWindowClass.EXPANDED -> 5
    }

    fun profileAppsColumns(widthDp: Int): Int = when {
        widthDp >= 1100 -> 9
        widthDp >= 840 -> 8
        widthDp >= 600 -> 7
        else -> 5
    }

    fun profileIconPickerColumns(widthDp: Int): Int = if (widthDp >= 440) 6 else 5

    fun profileDashboardHorizontalGutterDp(widthDp: Int): Int =
        if (sizeClass(widthDp) == AdaptiveWindowClass.EXPANDED) 36 else 32

    fun isNarrowBrowser(widthDp: Int): Boolean = widthDp <= NARROW_PHONE_MAX_WIDTH_DP

    /** Available width is measured inside the tab-switcher card, after outer gutters. */
    fun tabSwitcherColumns(availableWidthDp: Int): Int = when {
        availableWidthDp >= 720 -> 3
        availableWidthDp >= 350 -> 2
        else -> 1
    }
}
