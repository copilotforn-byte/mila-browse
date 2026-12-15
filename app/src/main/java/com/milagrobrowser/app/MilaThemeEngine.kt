package com.milagrobrowser.app

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build

/** Small native design system: immediate controls, no motion and no heavyweight UI runtime. */
data class Palette(
    val background: Int,
    val surface: Int,
    val elevated: Int,
    val text: Int,
    val muted: Int,
    val outline: Int,
    val accent: Int,
    val accentSoft: Int,
    val field: Int,
    val danger: Int,
    val isDark: Boolean,
    val secondaryAccent: Int = accent,
    val accentEnd: Int = secondaryAccent
) {
    /** One role object per immutable palette; prevents repeated per-control colour blending. */
    internal val material3Colors: MilaMaterial3ColorScheme by lazy(LazyThreadSafetyMode.PUBLICATION) {
        MilaMaterial3ColorScheme.from(this)
    }

    companion object {
        // Keep this catalogue a plain ARGB value table so Android-free policy checks
        // can exercise colour selection without loading android.graphics.Color.
        val ACCENTS = intArrayOf(
            0xff087f6f.toInt(), // Mint
            0xff006977.toInt(), // Ocean
            0xff00796b.toInt(), // Teal
            0xff007c91.toInt(), // Cyan
            0xff0277bd.toInt(), // Sky
            0xff1a73e8.toInt(), // Blue
            0xff2455c5.toInt(), // Royal
            0xff3949ab.toInt(), // Indigo
            0xff5e35b1.toInt(), // Violet
            0xff7b1fa2.toInt(), // Purple
            0xff8e24aa.toInt(), // Orchid
            0xffad1457.toInt(), // Magenta
            0xffc2185b.toInt(), // Rose
            0xffc5221f.toInt(), // Red
            0xffd84315.toInt(), // Coral
            0xffe65100.toInt(), // Orange
            0xff9a6700.toInt(), // Amber
            0xff667c00.toInt(), // Olive
            0xff2e7d32.toInt(), // Green
            0xff455a64.toInt(), // Slate
            0xff00a6a6.toInt(), // Lagoon
            0xff5cc8ff.toInt(), // Glacier
            0xff3157d5.toInt(), // Cobalt
            0xff5936a8.toInt(), // Iris
            0xffb23a9b.toInt(), // Fuchsia
            0xffb63f51.toInt(), // Crimson
            0xffc38a19.toInt(), // Saffron
            0xff176b52.toInt()  // Forest
        )
        val ACCENT_NAMES = arrayOf(
            "Mint", "Ocean", "Teal", "Cyan", "Sky", "Blue", "Royal", "Indigo", "Violet", "Purple",
            "Orchid", "Magenta", "Rose", "Red", "Coral", "Orange", "Amber", "Olive", "Green", "Slate",
            "Lagoon", "Glacier", "Cobalt", "Iris", "Fuchsia", "Crimson", "Saffron", "Forest", "System"
        )
        val DYNAMIC_ACCENT_INDEX = ACCENTS.size
        private const val LEGACY_DYNAMIC_ACCENT_INDEX = 20
        @Volatile private var accentIndexMigrationComplete = false
        private val accentIndexMigrationLock = Any()

        internal fun migrateLegacySystemAccentIndex(context: Context) {
            if (accentIndexMigrationComplete) return
            synchronized(accentIndexMigrationLock) {
                if (accentIndexMigrationComplete) return
                val prefs = MilaPreferences.get(context, "mila_browse_settings", Context.MODE_PRIVATE)
                if (!prefs.getBoolean("accent_index_migration_v2", false)) {
                    if (prefs.getInt("accent", -1) == LEGACY_DYNAMIC_ACCENT_INDEX) {
                        prefs.edit { putInt("accent", DYNAMIC_ACCENT_INDEX) }
                    }
                    if (prefs.getInt("last_manual_accent", 5) >= ACCENTS.size) {
                        prefs.edit { putInt("last_manual_accent", 5) }
                    }
                    // Previously the System swatch was index 20. Move only profiles
                    // carrying that legacy value; explicit saved colour indices remain.
                    // Leave the migration marker unset if profile metadata cannot be read
                    // or written; the next launch safely retries still-unmigrated profiles.
                    try {
                        Profiles.all(context).filter { it.colorIndex == LEGACY_DYNAMIC_ACCENT_INDEX }
                            .forEach { Profiles.setColor(context, it.id, DYNAMIC_ACCENT_INDEX) }
                    } catch (error: Exception) {
                        android.util.Log.e("MilaPalette", "Could not complete legacy System accent migration", error)
                        return
                    }
                    prefs.edit(commit = true) { putBoolean("accent_index_migration_v2", true) }
                }
                accentIndexMigrationComplete = true
            }
        }

        /** Android 12+ wallpaper-derived tonal accents; older devices keep a safe blue fallback. */
        private fun systemAccentColors(context: Context): Triple<Int, Int, Int>? {
            if (Build.VERSION.SDK_INT < 31) return null
            return runCatching {
                Triple(
                    context.getColor(android.R.color.system_accent1_500),
                    context.getColor(android.R.color.system_accent2_500),
                    context.getColor(android.R.color.system_accent3_500)
                )
            }.getOrNull()
        }


        // Four predictable tonal-strength levels shared by native surfaces and WebView home.
        val INTENSITY_LEVEL_NAMES = MilaColorEngine.TINT_NAMES

        fun tintIndex(context: Context): Int {
            val prefs = MilaPreferences.get(context, "mila_browse_settings", Context.MODE_PRIVATE)
            val current = prefs.getInt("accent_intensity_v3", -1)
            if (current in 0..3) return MilaColorEngine.normalizeTintIndex(current)
            val old = prefs.getInt("accent_intensity_v2", -1)
            val legacy = prefs.getInt("accent_intensity", 1).coerceIn(0, 3)
            val migrated = when { old >= 12 -> 2; old >= 4 -> 1; old >= 0 -> 0; legacy >= 3 -> 2; legacy == 2 -> 2; legacy == 1 -> 1; else -> 0 }
            prefs.edit { putInt("accent_intensity_v3", migrated) }
            return migrated
        }

        fun tintStrength(context: Context): Float = MilaColorEngine.tintStrength(tintIndex(context))

        fun from(
            context: Context,
            accentOverride: Int? = null,
            gradientPresetOverride: String? = null,
            tintStrengthOverride: Int? = null
        ): Palette {
            migrateLegacySystemAccentIndex(context)
            val prefs = MilaPreferences.get(context, "mila_browse_settings", Context.MODE_PRIVATE)
            val mode = prefs.getString("theme", "system") ?: "system"
            val dark = isDarkMode(context, mode)
            val accentIndex = (accentOverride ?: prefs.getInt("accent", 0)).coerceIn(ACCENTS.indices.first, DYNAMIC_ACCENT_INDEX)
            // A profile's explicit colour takes priority over the app-wide dynamic
            // preference; the System swatch remains available as a per-profile choice.
            val dynamicEnabled = if (accentOverride == null) prefs.getBoolean("dynamic_color", false) else accentIndex == DYNAMIC_ACCENT_INDEX
            val useSystemPalette = MilaColorEngine.shouldUseSystemPalette(
                Build.VERSION.SDK_INT, dynamicEnabled, accentIndex, DYNAMIC_ACCENT_INDEX
            )
            val dynamicColors = if (useSystemPalette) systemAccentColors(context) else null
            val savedManualAccent = prefs.getInt("last_manual_accent", 5)
            val baseAccentIndex = if (dynamicEnabled || accentIndex == DYNAMIC_ACCENT_INDEX) {
                MilaColorEngine.fallbackAccentIndex(accentIndex, DYNAMIC_ACCENT_INDEX, savedManualAccent, ACCENTS.size)
            } else accentIndex
            val accent = dynamicColors?.first ?: ACCENTS[baseAccentIndex]
            val gradientPreset = gradientPresetOverride
                ?: prefs.getString("gradient_preset", "aurora") ?: "aurora"
            val accentTriad = MilaColorEngine.accentTriad(accent, gradientPreset)
            val usePresetGradient = gradientPreset != "aurora"
            val middle = dynamicColors?.second?.takeUnless { usePresetGradient } ?: accentTriad.secondary
            val end = dynamicColors?.third?.takeUnless { usePresetGradient } ?: accentTriad.tertiary
            val tintIndex = tintStrengthOverride?.takeIf { it in 0..3 } ?: tintIndex(context)
            val tint = MilaColorEngine.tintStrength(tintIndex)
            // A warm, muted neutral base keeps the website visually dominant. Accent
            // intensity changes the tonal surfaces in measurable steps; bright accents
            // are reserved for selected/active controls rather than every container.
            val highContrast = prefs.getBoolean("accessibility_high_contrast", false)
            val amoled = mode == "amoled"
            val lightBackground = Color.rgb(239, 242, 246)
            val lightSurface = Color.rgb(247, 248, 250)
            val lightElevated = Color.rgb(251, 251, 252)
            val lightField = Color.rgb(230, 235, 241)
            val darkBackground = if (amoled) Color.rgb(12, 14, 17) else Color.rgb(28, 32, 38)
            val darkSurface = if (amoled) Color.rgb(20, 23, 28) else Color.rgb(36, 41, 48)
            val darkElevated = if (amoled) Color.rgb(25, 29, 35) else Color.rgb(45, 51, 60)
            val darkField = if (amoled) Color.rgb(26, 30, 36) else Color.rgb(43, 49, 58)
            // The highest preset reaches a full tint-strength input. Mid-levels
            // remain restrained, while Extra strong is intentionally unmistakable.
            val surfaceTint = 0.025f + tint * 0.31f
            val fieldTint = 0.04f + tint * 0.39f
            val accentSurface = if (dark) {
                MilaColorEngine.blend(Color.rgb(34, 39, 46), accent, 0.12f + tint * 0.42f)
            } else {
                MilaColorEngine.blend(Color.rgb(247, 248, 250), accent, 0.10f + tint * 0.44f)
            }
            return if (dark) Palette(
                background = if (amoled) Color.BLACK else MilaColorEngine.blend(darkBackground, accent, 0.025f + tint * 0.12f),
                surface = MilaColorEngine.blend(darkSurface, accent, surfaceTint),
                elevated = MilaColorEngine.blend(darkElevated, middle, surfaceTint * 0.88f),
                text = Color.rgb(237, 240, 244),
                muted = if (highContrast) Color.rgb(221, 226, 234) else Color.rgb(174, 183, 194),
                outline = if (highContrast) Color.rgb(126, 139, 153) else MilaColorEngine.blend(Color.rgb(65, 75, 87), middle, tint * 0.30f),
                accent = accent, accentSoft = accentSurface,
                field = MilaColorEngine.blend(darkField, accent, fieldTint),
                danger = Color.rgb(255, 133, 139), isDark = true,
                secondaryAccent = middle, accentEnd = end
            ) else Palette(
                background = MilaColorEngine.blend(lightBackground, accent, 0.02f + tint * 0.14f),
                surface = MilaColorEngine.blend(lightSurface, accent, surfaceTint),
                elevated = MilaColorEngine.blend(lightElevated, middle, surfaceTint * 0.84f),
                text = Color.rgb(31, 38, 46),
                muted = if (highContrast) Color.rgb(66, 75, 86) else Color.rgb(101, 112, 124),
                outline = if (highContrast) Color.rgb(151, 162, 174) else MilaColorEngine.blend(Color.rgb(216, 222, 229), middle, tint * 0.28f),
                accent = accent, accentSoft = accentSurface,
                field = MilaColorEngine.blend(lightField, accent, fieldTint),
                danger = Color.rgb(184, 55, 68), isDark = false,
                secondaryAccent = middle, accentEnd = end
            )
        }

        fun isDarkMode(context: Context, modeOverride: String? = null): Boolean {
            val mode = modeOverride ?: MilaPreferences.get(context, "mila_browse_settings", Context.MODE_PRIVATE).getString("theme", "system") ?: "system"
            val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return when (mode) { "dark", "amoled" -> true; "light" -> false; else -> systemDark }
        }

    }
}

/**
 * Canonical native UI tokens. All native screens resolve dimensions, typography and
 * geometry through this layer; components must not make their own density assumptions.
 */
object MilaDesignTokens {
    object Space {
        const val XXS = 2
        const val XS = 4
        const val SM = 8
        const val MD = 12
        const val LG = 16
        const val XL = 20
        const val XXL = 24
        const val XXXL = 32
    }
    object Radius {
        const val ROUNDED_SQUARE_RATIO = MilaIconSystem.ROUNDED_SQUARE_RATIO
        const val CARD = 19f
        const val DIALOG = 22f
        const val CONTROL = 14f
        const val ROW = 12f
        const val CHIP = 100f
        const val MENU = 20f
    }
    object Size {
        const val MIN_TOUCH_TARGET = 48
        const val BRAND_LOGO_SIZE = 36
        const val ICON_SMALL = 18
        const val ICON_MEDIUM = 22
        const val ICON_LARGE = 28
        const val PROFILE_APPS_ICON = 34
        const val PROFILE_GRID_ICON = 42
        const val PROFILE_LIST_ICON = 36
        const val QUICK_ACCESS_ICON = 38
        const val SETTINGS_ROW_MIN = 54
        const val SETTINGS_TOGGLE_ROW_MIN = 56
        const val HEADER_MIN = 48
        const val SWITCH_WIDTH = 56
        const val SWITCH_TRACK_WIDTH = 50
        const val SWITCH_TRACK_HEIGHT = 28
        const val SWITCH_THUMB = 20
        const val MENU_ROW_HEIGHT = 48
    }
    object Type {
        const val CAPTION = 11f
        const val LABEL = 12.5f
        const val LABEL_LARGE = 14f
        const val BODY = 14f
        const val BODY_LARGE = 15f
        const val SECTION = 13f
        const val TITLE = 18f
        const val TITLE_MEDIUM = 16f
        const val HEADLINE = 20f
        const val HEADLINE_SMALL = 24f
        const val DIALOG_TITLE = 18f
        const val DIALOG_BODY = 13f
        const val MENU_ITEM = 13.5f
        const val CONTROL = 12.5f
    }
    object StateLayer {
        const val HOVER = 0.08f
        const val FOCUS = 0.12f
        const val PRESSED = 0.12f
        const val DRAGGED = 0.16f
    }
}

/** Pure policy for the app density modes, shared by all dimensional renderers. */
object MilaDesignScalePolicy {
    fun densityScale(mode: Int): Float = when (mode.coerceIn(0, 2)) {
        0 -> 0.90f
        2 -> 1.08f
        else -> 1f
    }
}

/** One dimensional and typographic resolver for every native Mila component. */
object MilaDesignSystem {
    private val VISUAL_KEYS = setOf(
        "density", "app_text_scale", "accessibility_large_targets", "accessibility_bold_text",
        "accessibility_high_contrast", "app_animations_enabled"
    )

    internal data class VisualSettings(
        val densityScale: Float,
        val textScale: Float,
        val largeTargets: Boolean,
        val boldText: Boolean,
        val highContrast: Boolean,
        val animationsEnabled: Boolean
    )

    @Volatile private var visualSettings = VisualSettings(
        densityScale = MilaDesignScalePolicy.densityScale(1),
        textScale = 1f,
        largeTargets = false,
        boldText = false,
        highContrast = false,
        animationsEnabled = false
    )
    @Volatile private var observedPreferences: SharedPreferences? = null
    private val preferenceLock = Any()
    private val visualPreferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { preferences, key ->
        if (key == null || key in VISUAL_KEYS) refreshVisualSettings(preferences)
    }

    /**
     * Observe the shared preference cache once per process. Dimension/text helpers are
     * used heavily while building Views, so they must not cross the preference provider
     * boundary or re-decode settings for every margin, icon and label.
     */
    private fun ensureVisualSettings(context: Context) {
        if (observedPreferences != null) return
        synchronized(preferenceLock) {
            if (observedPreferences != null) return
            val preferences = MilaPreferences.get(
                context.applicationContext, "mila_browse_settings", Context.MODE_PRIVATE
            )
            refreshVisualSettings(preferences)
            preferences.registerOnSharedPreferenceChangeListener(visualPreferenceListener)
            observedPreferences = preferences
        }
    }

    private fun refreshVisualSettings(preferences: SharedPreferences) {
        visualSettings = VisualSettings(
            densityScale = MilaDesignScalePolicy.densityScale(preferences.getInt("density", 1)),
            textScale = preferences.getInt("app_text_scale", 100).coerceIn(85, 120) / 100f,
            largeTargets = preferences.getBoolean("accessibility_large_targets", false),
            boldText = preferences.getBoolean("accessibility_bold_text", false),
            highContrast = preferences.getBoolean("accessibility_high_contrast", false),
            animationsEnabled = preferences.getBoolean("app_animations_enabled", false)
        )
    }

    fun scale(context: Context): Float {
        ensureVisualSettings(context)
        return visualSettings.densityScale
    }

    fun dp(context: Context, value: Int): Int = dp(context, value.toFloat()).toInt()

    fun dp(context: Context, value: Float): Float =
        (value * scale(context) * context.resources.displayMetrics.density).coerceAtLeast(0f)

    fun cornerRadiusPx(context: Context, radiusDp: Float): Float =
        if (radiusDp <= 0f) 0f else dp(context, radiusDp.coerceAtLeast(8f))

    fun textScale(context: Context): Float {
        ensureVisualSettings(context)
        return visualSettings.textScale
    }

    internal fun accessibility(context: Context): VisualSettings {
        ensureVisualSettings(context)
        return visualSettings
    }

    fun scaledTextSize(context: Context, requestedSp: Float): Float = requestedSp * textScale(context)
}
