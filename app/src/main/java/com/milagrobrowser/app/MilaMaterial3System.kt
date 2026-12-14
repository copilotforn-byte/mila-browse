package com.milagrobrowser.app

import android.content.Context
import android.graphics.Typeface
import android.widget.TextView
import com.milagrobrowser.core.AdaptiveWindowPolicy

/**
 * Material 3 semantic roles resolved from Mila's existing palette.
 *
 * The application keeps its native Views/WebView shell, so these roles are rendered by
 * MilaSurfaceEngine instead of introducing a second Compose component tree. This keeps
 * profile-specific accents, AMOLED mode and saved preferences as the single colour source.
 */
internal data class MilaMaterial3ColorScheme(
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val onTertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val error: Int,
    val onError: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val surfaceTint: Int,
    val outline: Int,
    val outlineVariant: Int,
    val surfaceDim: Int,
    val surfaceBright: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    val inverseSurface: Int,
    val inverseOnSurface: Int,
    val inversePrimary: Int,
    val shadow: Int,
    val scrim: Int
) {
    companion object {
        private const val BLACK = 0xff000000.toInt()
        private const val WHITE = 0xffffffff.toInt()

        fun from(palette: Palette): MilaMaterial3ColorScheme {
            val secondary = palette.secondaryAccent
            val tertiary = palette.accentEnd
            val primaryContainer = palette.accentSoft
            val secondaryContainer = MilaColorEngine.blend(palette.surface, secondary, if (palette.isDark) 0.30f else 0.16f)
            val tertiaryContainer = MilaColorEngine.blend(palette.surface, tertiary, if (palette.isDark) 0.28f else 0.15f)
            val errorContainer = MilaColorEngine.blend(palette.surface, palette.danger, if (palette.isDark) 0.34f else 0.16f)
            val surfaceLowest = if (palette.isDark) {
                MilaColorEngine.blend(palette.background, palette.surface, 0.20f)
            } else {
                MilaColorEngine.blend(palette.background, WHITE, 0.78f)
            }
            val surfaceLow = MilaColorEngine.blend(palette.background, palette.surface, 0.54f)
            val surfaceHigh = MilaColorEngine.blend(palette.surface, palette.elevated, 0.52f)
            val surfaceBright = if (palette.isDark) {
                MilaColorEngine.blend(palette.elevated, WHITE, 0.09f)
            } else WHITE
            val surfaceDim = if (palette.isDark) {
                MilaColorEngine.blend(palette.background, BLACK, 0.24f)
            } else {
                MilaColorEngine.blend(palette.background, palette.surface, 0.68f)
            }
            return MilaMaterial3ColorScheme(
                primary = palette.accent,
                onPrimary = MilaUiPolicy.accentForeground(palette.accent),
                primaryContainer = primaryContainer,
                onPrimaryContainer = MilaUiPolicy.accentForeground(primaryContainer),
                secondary = secondary,
                onSecondary = MilaUiPolicy.accentForeground(secondary),
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = MilaUiPolicy.accentForeground(secondaryContainer),
                tertiary = tertiary,
                onTertiary = MilaUiPolicy.accentForeground(tertiary),
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = MilaUiPolicy.accentForeground(tertiaryContainer),
                error = palette.danger,
                onError = MilaUiPolicy.accentForeground(palette.danger),
                errorContainer = errorContainer,
                onErrorContainer = MilaUiPolicy.accentForeground(errorContainer),
                background = palette.background,
                onBackground = palette.text,
                surface = palette.surface,
                onSurface = palette.text,
                surfaceVariant = palette.field,
                onSurfaceVariant = MilaUiPolicy.ensureContrast(palette.muted, palette.surface, 4.5),
                surfaceTint = palette.accent,
                outline = palette.outline,
                outlineVariant = MilaColorEngine.blend(palette.outline, palette.field, 0.54f),
                surfaceDim = surfaceDim,
                surfaceBright = surfaceBright,
                surfaceContainerLowest = surfaceLowest,
                surfaceContainerLow = surfaceLow,
                surfaceContainer = palette.surface,
                surfaceContainerHigh = surfaceHigh,
                surfaceContainerHighest = palette.field,
                inverseSurface = palette.text,
                inverseOnSurface = palette.background,
                inversePrimary = if (palette.isDark) {
                    MilaColorEngine.blend(palette.accent, WHITE, 0.28f)
                } else {
                    MilaColorEngine.blend(palette.accent, BLACK, 0.20f)
                },
                shadow = BLACK,
                scrim = BLACK
            )
        }

    }
}


/** Semantic M3 typography roles used by shared text components. */
internal enum class MilaTypographyRole {
    DISPLAY_LARGE, DISPLAY_MEDIUM, DISPLAY_SMALL,
    HEADLINE_LARGE, HEADLINE_MEDIUM, HEADLINE_SMALL,
    TITLE_LARGE, TITLE_MEDIUM, TITLE_SMALL,
    BODY_LARGE, BODY_MEDIUM, BODY_SMALL,
    LABEL_LARGE, LABEL_MEDIUM, LABEL_SMALL
}

internal enum class MilaFontWeight { REGULAR, MEDIUM, BOLD }

internal object MilaTypographySystem {
    fun sizeSp(role: MilaTypographyRole): Float = when (role) {
        MilaTypographyRole.DISPLAY_LARGE -> 57f
        MilaTypographyRole.DISPLAY_MEDIUM -> 45f
        MilaTypographyRole.DISPLAY_SMALL -> 36f
        MilaTypographyRole.HEADLINE_LARGE -> 32f
        MilaTypographyRole.HEADLINE_MEDIUM -> 28f
        MilaTypographyRole.HEADLINE_SMALL -> 24f
        MilaTypographyRole.TITLE_LARGE -> 22f
        MilaTypographyRole.TITLE_MEDIUM -> 16f
        MilaTypographyRole.TITLE_SMALL -> 14f
        MilaTypographyRole.BODY_LARGE -> 16f
        MilaTypographyRole.BODY_MEDIUM -> 14f
        MilaTypographyRole.BODY_SMALL -> 12f
        MilaTypographyRole.LABEL_LARGE -> 14f
        MilaTypographyRole.LABEL_MEDIUM -> 12f
        MilaTypographyRole.LABEL_SMALL -> 11f
    }

    /** One weight policy shared by semantic roles and older numeric-size call sites. */
    fun resolveWeight(sizeSp: Float, bold: Boolean, accessibilityBold: Boolean): MilaFontWeight = when {
        bold || accessibilityBold -> MilaFontWeight.BOLD
        sizeSp <= 12.5f -> MilaFontWeight.MEDIUM
        else -> MilaFontWeight.REGULAR
    }

    fun apply(view: TextView, context: Context, requestedSp: Float, bold: Boolean = false) {
        val access = MilaDesignSystem.accessibility(context)
        view.textSize = MilaDesignSystem.scaledTextSize(context, requestedSp)
        view.typeface = when (resolveWeight(requestedSp, bold, access.boldText)) {
            MilaFontWeight.REGULAR -> Typeface.create("sans-serif", Typeface.NORMAL)
            MilaFontWeight.MEDIUM -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            MilaFontWeight.BOLD -> Typeface.create("sans-serif", Typeface.BOLD)
        }
        view.includeFontPadding = false
    }
}

/** Explicit compact/medium/expanded breakpoints shared by every native screen. */
internal enum class MilaWindowSizeClass { COMPACT, MEDIUM, EXPANDED }

internal object MilaAdaptiveLayoutPolicy {
    fun sizeClass(widthDp: Int): MilaWindowSizeClass = when (AdaptiveWindowPolicy.sizeClass(widthDp)) {
        com.milagrobrowser.core.AdaptiveWindowClass.COMPACT -> MilaWindowSizeClass.COMPACT
        com.milagrobrowser.core.AdaptiveWindowClass.MEDIUM -> MilaWindowSizeClass.MEDIUM
        com.milagrobrowser.core.AdaptiveWindowClass.EXPANDED -> MilaWindowSizeClass.EXPANDED
    }

    fun contentMaxWidthDp(widthDp: Int): Int = AdaptiveWindowPolicy.contentMaxWidthDp(widthDp)
    fun horizontalInsetDp(widthDp: Int): Int = AdaptiveWindowPolicy.horizontalInsetDp(widthDp)
    fun profileGridColumns(widthDp: Int): Int = AdaptiveWindowPolicy.profileGridColumns(widthDp)
    fun profileAppsColumns(widthDp: Int): Int = AdaptiveWindowPolicy.profileAppsColumns(widthDp)
    fun profileIconPickerColumns(widthDp: Int): Int = AdaptiveWindowPolicy.profileIconPickerColumns(widthDp)
    fun profileDashboardHorizontalGutterDp(widthDp: Int): Int =
        AdaptiveWindowPolicy.profileDashboardHorizontalGutterDp(widthDp)
    fun isNarrowBrowser(widthDp: Int): Boolean = AdaptiveWindowPolicy.isNarrowBrowser(widthDp)
    fun tabSwitcherColumns(availableWidthDp: Int): Int = AdaptiveWindowPolicy.tabSwitcherColumns(availableWidthDp)
}

/** One geometry/tint contract for system glyphs; site and profile artwork remain untinted. */
internal enum class MilaIconRole { INLINE, CONTROL, NAVIGATION, FEATURE, APP_ARTWORK }

internal data class MilaIconMetrics(
    val glyphDp: Int,
    val containerDp: Int,
    val touchTargetDp: Int,
    val usesRoundedContainer: Boolean,
    val cornerRatio: Float
)

internal object MilaIconSystem {
    const val ROUNDED_SQUARE_RATIO = 0.235f
    const val MIN_TOUCH_TARGET_DP = 48

    fun metrics(role: MilaIconRole): MilaIconMetrics = when (role) {
        MilaIconRole.INLINE -> MilaIconMetrics(18, 0, MIN_TOUCH_TARGET_DP, false, ROUNDED_SQUARE_RATIO)
        MilaIconRole.CONTROL -> MilaIconMetrics(22, 40, MIN_TOUCH_TARGET_DP, true, ROUNDED_SQUARE_RATIO)
        MilaIconRole.NAVIGATION -> MilaIconMetrics(22, 40, MIN_TOUCH_TARGET_DP, true, ROUNDED_SQUARE_RATIO)
        MilaIconRole.FEATURE -> MilaIconMetrics(24, 48, 56, true, ROUNDED_SQUARE_RATIO)
        MilaIconRole.APP_ARTWORK -> MilaIconMetrics(40, 40, 48, true, ROUNDED_SQUARE_RATIO)
    }

    fun cornerRadiusDp(sizeDp: Float): Float = sizeDp.coerceAtLeast(0f) * ROUNDED_SQUARE_RATIO
}
