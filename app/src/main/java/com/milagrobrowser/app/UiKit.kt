package com.milagrobrowser.app

import androidx.core.graphics.drawable.toDrawable
import androidx.core.content.edit
import androidx.core.graphics.toColorInt
import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.Gravity
import android.widget.PopupWindow
import android.widget.ScrollView
import android.text.TextUtils
import android.view.Window
import android.widget.TextView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.GridLayout
import android.content.res.ColorStateList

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
    companion object {
        val ACCENTS = intArrayOf(
            Color.rgb(8, 127, 111),    // Mint
            Color.rgb(0, 105, 119),    // Ocean
            Color.rgb(0, 121, 107),    // Teal
            Color.rgb(0, 124, 145),    // Cyan
            Color.rgb(2, 119, 189),    // Sky
            Color.rgb(26, 115, 232),   // Blue
            Color.rgb(36, 85, 197),    // Royal
            Color.rgb(57, 73, 171),    // Indigo
            Color.rgb(94, 53, 177),    // Violet
            Color.rgb(123, 31, 162),   // Purple
            Color.rgb(142, 36, 170),   // Orchid
            Color.rgb(173, 20, 87),    // Magenta
            Color.rgb(194, 24, 91),    // Rose
            Color.rgb(197, 34, 31),    // Red
            Color.rgb(216, 67, 21),    // Coral
            Color.rgb(230, 81, 0),     // Orange
            Color.rgb(154, 103, 0),    // Amber
            Color.rgb(102, 124, 0),    // Olive
            Color.rgb(46, 125, 50),    // Green
            Color.rgb(69, 90, 100)     // Slate
        )
        val ACCENT_NAMES = arrayOf(
            "Mint", "Ocean", "Teal", "Cyan", "Sky", "Blue", "Royal", "Indigo", "Violet", "Purple",
            "Orchid", "Magenta", "Rose", "Red", "Coral", "Orange", "Amber", "Olive", "Green", "Slate", "System"
        )
        val DYNAMIC_ACCENT_INDEX = ACCENTS.size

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
        private val INTENSITY_TINTS = floatArrayOf(0.10f, 0.38f, 0.68f, 0.84f)

        fun tintIndex(context: Context): Int {
            val prefs = MilaPreferences.get(context, "mila_browse_settings", Context.MODE_PRIVATE)
            val current = prefs.getInt("accent_intensity_v3", -1)
            if (current in INTENSITY_TINTS.indices) return current
            val old = prefs.getInt("accent_intensity_v2", -1)
            val legacy = prefs.getInt("accent_intensity", 1).coerceIn(0, 3)
            val migrated = when { old >= 12 -> 2; old >= 4 -> 1; old >= 0 -> 0; legacy >= 3 -> 2; legacy == 2 -> 2; legacy == 1 -> 1; else -> 0 }
            prefs.edit { putInt("accent_intensity_v3", migrated) }
            return migrated
        }

        fun tintStrength(context: Context): Float = MilaColorEngine.tintStrength(tintIndex(context))

        fun from(context: Context, accentOverride: Int? = null): Palette {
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
            val hsv = FloatArray(3)
            Color.colorToHSV(accent, hsv)
            val middleHsv = hsv.copyOf().apply {
                this[0] = (this[0] + 34f) % 360f
                this[1] = (this[1] * 0.98f).coerceIn(0.68f, 1f)
                this[2] = (this[2] * 1.06f).coerceIn(0.64f, 1f)
            }
            val endHsv = hsv.copyOf().apply {
                this[0] = (this[0] + 76f) % 360f
                this[1] = (this[1] * 0.94f).coerceIn(0.62f, 1f)
                this[2] = (this[2] * 0.96f).coerceIn(0.56f, 1f)
            }
            val middle = dynamicColors?.second ?: Color.HSVToColor(middleHsv)
            val end = dynamicColors?.third ?: Color.HSVToColor(endHsv)
            val tint = tintStrength(context)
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
            val surfaceTint = 0.02f + tint * 0.16f
            val fieldTint = 0.03f + tint * 0.18f
            val accentSurface = if (dark) {
                blend(Color.rgb(36, 41, 48), accent, 0.10f + tint * 0.20f)
            } else {
                blend(Color.rgb(247, 248, 250), accent, 0.06f + tint * 0.20f)
            }
            return if (dark) Palette(
                background = if (amoled) Color.BLACK else blend(darkBackground, accent, 0.018f + tint * 0.055f),
                surface = blend(darkSurface, accent, surfaceTint),
                elevated = blend(darkElevated, middle, surfaceTint * 0.72f),
                text = Color.rgb(237, 240, 244),
                muted = if (highContrast) Color.rgb(221, 226, 234) else Color.rgb(174, 183, 194),
                outline = if (highContrast) Color.rgb(126, 139, 153) else blend(Color.rgb(65, 75, 87), middle, tint * 0.16f),
                accent = accent, accentSoft = accentSurface,
                field = blend(darkField, accent, fieldTint),
                danger = Color.rgb(255, 133, 139), isDark = true,
                secondaryAccent = middle, accentEnd = end
            ) else Palette(
                background = blend(lightBackground, accent, 0.018f + tint * 0.06f),
                surface = blend(lightSurface, accent, surfaceTint),
                elevated = blend(lightElevated, middle, surfaceTint * 0.65f),
                text = Color.rgb(31, 38, 46),
                muted = if (highContrast) Color.rgb(66, 75, 86) else Color.rgb(101, 112, 124),
                outline = if (highContrast) Color.rgb(151, 162, 174) else blend(Color.rgb(216, 222, 229), middle, tint * 0.14f),
                accent = accent, accentSoft = accentSurface,
                field = blend(lightField, accent, fieldTint),
                danger = Color.rgb(184, 55, 68), isDark = false,
                secondaryAccent = middle, accentEnd = end
            )
        }

        fun isDarkMode(context: Context, modeOverride: String? = null): Boolean {
            val mode = modeOverride ?: MilaPreferences.get(context, "mila_browse_settings", Context.MODE_PRIVATE).getString("theme", "system") ?: "system"
            val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return when (mode) { "dark", "amoled" -> true; "light" -> false; else -> systemDark }
        }

        private fun blend(a: Int, b: Int, ratio: Float): Int {
            val inverse = 1f - ratio
            return Color.rgb(
                (Color.red(a) * inverse + Color.red(b) * ratio).toInt(),
                (Color.green(a) * inverse + Color.green(b) * ratio).toInt(),
                (Color.blue(a) * inverse + Color.blue(b) * ratio).toInt()
            )
        }
    }
}

object UiKit {
    private val ACCENT_THEME_OVERLAYS = intArrayOf(
        R.style.MilaAccentMint, R.style.MilaAccentOcean, R.style.MilaAccentTeal, R.style.MilaAccentCyan,
        R.style.MilaAccentSky, R.style.MilaAccentBlue, R.style.MilaAccentRoyal, R.style.MilaAccentIndigo,
        R.style.MilaAccentViolet, R.style.MilaAccentPurple, R.style.MilaAccentOrchid, R.style.MilaAccentMagenta,
        R.style.MilaAccentRose, R.style.MilaAccentRed, R.style.MilaAccentCoral, R.style.MilaAccentOrange,
        R.style.MilaAccentAmber, R.style.MilaAccentOlive, R.style.MilaAccentGreen, R.style.MilaAccentSlate
    )

    /** Apply the selected palette to platform widgets as well as Mila's custom controls. */
    fun applyAccentTheme(activity: Activity, accentOverride: Int? = null) {
        val requested = (accentOverride ?: MilaPreferences.get(activity, "mila_browse_settings", Context.MODE_PRIVATE)
            .getInt("accent", 0)).coerceIn(0, Palette.DYNAMIC_ACCENT_INDEX)
        val selected = if (requested == Palette.DYNAMIC_ACCENT_INDEX) 5 else requested.coerceIn(ACCENT_THEME_OVERLAYS.indices)
        activity.theme.applyStyle(ACCENT_THEME_OVERLAYS[selected], true)
    }

    fun dp(context: Context, value: Int): Int {
        val densityMode = MilaPreferences.get(context, "mila_browse_settings", Context.MODE_PRIVATE)
            .getInt("density", 1).coerceIn(0, 2)
        val densityFactor = when (densityMode) { 0 -> 0.90f; 2 -> 1.08f; else -> 1f }
        return (value * densityFactor * context.resources.displayMetrics.density).toInt()
    }

    /** Accessibility enlarges interactive hit targets only; it must not scale gutters or cards. */
    fun touchTargetDp(context: Context, value: Int, minimumDp: Int = 48): Int {
        val enlarged = MilaPreferences.get(context, "mila_browse_settings", Context.MODE_PRIVATE)
            .getBoolean("accessibility_large_targets", false)
        return dp(context, MilaUiPolicy.touchTargetSize(value, enlarged, minimumDp))
    }

    fun shape(color: Int, radiusDp: Float, strokeColor: Int? = null, strokeDp: Int = 1, context: Context): GradientDrawable =
        MilaSurfaceEngine.shape(context, color, radiusDp, strokeColor, strokeDp)

    fun gradientShape(start: Int, end: Int, radiusDp: Float, context: Context, strokeColor: Int? = null): GradientDrawable {
        val middle = blend(start, end, 0.5f)
        return gradientShape(intArrayOf(start, middle, end), radiusDp, context, strokeColor)
    }

    fun gradientShape(colors: IntArray, radiusDp: Float, context: Context, strokeColor: Int? = null): GradientDrawable =
        MilaSurfaceEngine.gradientShape(context, colors, radiusDp, strokeColor)

    /** Transparent rounded-square mask for real website favicons; no tile, tint, or inset. */
    fun faviconShape(context: Context, sizeDp: Int = 48): GradientDrawable =
        MilaSurfaceEngine.roundedSquare(context, Color.TRANSPARENT, sizeDp)

    /** Standard favicon mask; CENTER_INSIDE keeps 16/32px sources crisp rather than enlarging them. */
    fun configureFavicon(image: ImageView, sizeDp: Int = 48) {
        val context = image.context
        image.scaleType = ImageView.ScaleType.CENTER_INSIDE
        image.imageTintList = null
        image.clearColorFilter()
        image.imageAlpha = 255
        image.background = faviconShape(context, sizeDp)
        image.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        image.clipToOutline = true
        image.setPadding(0, 0, 0, 0)
    }

    /** The one proportional rounded-square geometry for every icon tile and control. */
    fun roundedSquareShape(context: Context, color: Int, sizeDp: Int = 40, strokeColor: Int? = null): GradientDrawable =
        MilaSurfaceEngine.roundedSquare(context, color, sizeDp, strokeColor)

    fun accentGradient(context: Context, palette: Palette, radiusDp: Float, soft: Boolean = false): GradientDrawable {
        val colors = if (soft) {
            intArrayOf(
                blend(palette.surface, palette.accent, 0.12f),
                blend(palette.surface, palette.secondaryAccent, 0.16f),
                blend(palette.surface, palette.accentEnd, 0.13f)
            )
        } else intArrayOf(palette.accent, palette.secondaryAccent, palette.accentEnd)
        return gradientShape(colors, radiusDp, context)
    }

    private fun blend(first: Int, second: Int, ratio: Float): Int {
        val inverse = 1f - ratio
        return Color.rgb(
            (Color.red(first) * inverse + Color.red(second) * ratio).toInt(),
            (Color.green(first) * inverse + Color.green(second) * ratio).toInt(),
            (Color.blue(first) * inverse + Color.blue(second) * ratio).toInt()
        )
    }

    fun text(context: Context, value: CharSequence, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(context).apply {
            text = value
            val scale = MilaPreferences.get(context, "mila_browse_settings", Context.MODE_PRIVATE).getInt("app_text_scale", 100).coerceIn(85, 120) / 100f
            textSize = size * scale
            setTextColor(color)
            val boldInterface = MilaPreferences.get(context, "mila_browse_settings", Context.MODE_PRIVATE)
                .getBoolean("accessibility_bold_text", false)
            if (bold || boldInterface) setTypeface(typeface, Typeface.BOLD)
            includeFontPadding = false
        }

    /** Standardized responsive content gutter; wide settings/tools stay readable and centered. */
    fun contentInset(context: Context, maxContentWidthDp: Int = 920, minInsetDp: Int = 16): Int {
        val widthDp = context.resources.configuration.screenWidthDp.coerceAtLeast(320)
        val inset = if (widthDp > maxContentWidthDp) (widthDp - maxContentWidthDp) / 2 else minInsetDp
        return dp(context, inset.coerceAtLeast(minInsetDp))
    }

    fun surfaceBackground(context: Context, palette: Palette, radiusDp: Float = 16f): GradientDrawable =
        MilaSurfaceEngine.surfaceBackground(context, palette, radiusDp)

    fun selectedBackground(context: Context, palette: Palette, radiusDp: Float = 14f): GradientDrawable =
        MilaSurfaceEngine.selectedBackground(context, palette, radiusDp)

    fun dividerColor(palette: Palette): Int = palette.outline

    /** Select readable foreground for a saturated accent surface, independent of theme mode. */
    fun onAccent(palette: Palette): Int = contrastingForeground(palette.accent)

    fun contrastingForeground(color: Int): Int = MilaUiPolicy.accentForeground(color)

    fun inputBackground(context: Context, palette: Palette, radiusDp: Float = 14f): GradientDrawable =
        MilaSurfaceEngine.inputBackground(context, palette, radiusDp)

    fun rippleBackground(
        context: Context,
        palette: Palette,
        fillColor: Int,
        radiusDp: Float,
        strokeColor: Int? = null
    ): RippleDrawable = MilaSurfaceEngine.rowRipple(context, palette, fillColor, radiusDp, strokeColor)

    @Suppress("UNUSED_PARAMETER")
    fun brandLogo(context: Context, sizeDp: Int, radiusDp: Float = 12f): ImageView =
        ImageView(context).apply {
            setImageResource(R.drawable.mila_browse_logo)
            imageTintList = null
            scaleType = ImageView.ScaleType.FIT_CENTER
            // Artwork remains transparent here; the white tile belongs only to
            // the adaptive launcher icon, never the dashboard/header surface.
            background = Color.TRANSPARENT.toDrawable()
            setPadding(0, 0, 0, 0)
            clipToOutline = false
            contentDescription = "Mila Browse"
            layoutParams = android.widget.LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
        }

    fun iconButton(
        context: Context,
        drawableId: Int,
        palette: Palette,
        description: String,
        sizeDp: Int = 42,
        backgroundColor: Int = palette.field,
        action: () -> Unit
    ): ImageView = ImageView(context).apply {
        setImageResource(drawableId)
        imageTintList = ColorStateList.valueOf(palette.text)
        contentDescription = description
        scaleType = ImageView.ScaleType.FIT_CENTER
        // Android vector assets have a 24dp intrinsic size. Keep that size intact
        // inside the larger touch target instead of scaling to the button bounds.
        val largeTargets = MilaPreferences.get(context, "mila_browse_settings", Context.MODE_PRIVATE)
            .getBoolean("accessibility_large_targets", false)
        val targetLogicalSize = MilaUiPolicy.touchTargetSize(sizeDp, largeTargets)
        val inset = ((targetLogicalSize - 22).coerceAtLeast(0) / 2).coerceAtLeast(4)
        setPadding(dp(context, inset), dp(context, inset), dp(context, inset), dp(context, inset))
        background = rippleBackground(context, palette, backgroundColor, targetLogicalSize * 0.22f)
        clipToOutline = true
        layoutParams = android.widget.LinearLayout.LayoutParams(dp(context, targetLogicalSize), dp(context, targetLogicalSize))
        isClickable = true
        isFocusable = true
        quiet(this)
        setOnClickListener { action() }
    }

    /** Compatibility entry point; native dialog styling is owned by MilaSurfaceEngine. */
    fun styleDialog(
        dialog: android.app.AlertDialog,
        palette: Palette,
        context: Context = dialog.context,
        maxWidthDp: Int = 460
    ) = MilaSurfaceEngine.styleDialog(dialog, palette, context, maxWidthDp)

    data class FloatingMenuItem(
        val title: String,
        val icon: Int,
        val action: () -> Unit,
        val checked: Boolean = false,
        val destructive: Boolean = false,
        val section: String? = null,
        val showIcon: Boolean = true
    )

    /** Consistent anchored profile-colour palette, with selected colour and accessible names. */
    fun showColorPalette(context: Context, anchor: View, palette: Palette, selectedIndex: Int,
        title: String = "Profile colour", onSelect: (Int) -> Unit): PopupWindow =
        MilaSurfaceEngine.createColorPalette(context, anchor, palette, selectedIndex, title, onSelect)

    /** Anchored popup surface for richer settings panels such as wallpaper grids. */
    fun showAnchoredPanel(context: Context, anchor: View, panel: View, widthDp: Int,
        maxHeightDp: Int = 540): PopupWindow =
        MilaSurfaceEngine.createAnchoredPanel(context, anchor, panel, widthDp, maxHeightDp)

    /** A compact, anchored menu with a fixed title row and a correctly bounded scroll region. */
    fun showFloatingMenu(context: Context, anchor: View, palette: Palette, items: List<FloatingMenuItem>,
        widthDp: Int = 248, maxHeightDp: Int = 520, heading: String? = null): PopupWindow =
        MilaSurfaceEngine.createFloatingMenu(context, anchor, palette, items, widthDp, maxHeightDp, heading)

    fun togglePill(context: Context, palette: Palette, initial: Boolean, label: String = "", onChange: (Boolean) -> Unit): MilaSwitch =
        MilaComponents.switchControl(context, palette, label.ifBlank { "Setting" }, initial, onChange)

    fun quiet(view: View) {
        view.stateListAnimator = null
        view.isHapticFeedbackEnabled = false
        view.isSoundEffectsEnabled = false
        view.setBackgroundTintList(null)
    }

    /** Apply silent/no-haptic input to existing and dynamically composed screen trees. */
    fun quietTree(root: View) {
        root.isHapticFeedbackEnabled = false
        root.isSoundEffectsEnabled = false
        if (root is android.view.ViewGroup) {
            for (index in 0 until root.childCount) quietTree(root.getChildAt(index))
        }
    }

    fun applyActivityTransition(activity: Activity) = MilaSurfaceEngine.applyActivityTransition(activity)

    fun applyWindow(window: Window, palette: Palette) = MilaSurfaceEngine.applyWindow(window, palette)

}
