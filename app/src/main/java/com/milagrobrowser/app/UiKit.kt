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


        // Three predictable tint levels. Strong is the maximum accent mix used by the design system.
        val INTENSITY_LEVEL_NAMES = arrayOf("Soft", "Medium", "Strong")
        private val INTENSITY_TINTS = floatArrayOf(0.10f, 0.38f, 0.68f)

        fun tintIndex(context: Context): Int {
            val prefs = context.getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE)
            val current = prefs.getInt("accent_intensity_v3", -1)
            if (current in INTENSITY_TINTS.indices) return current
            val old = prefs.getInt("accent_intensity_v2", -1)
            val legacy = prefs.getInt("accent_intensity", 1).coerceIn(0, 3)
            val migrated = when { old >= 12 -> 2; old >= 4 -> 1; old >= 0 -> 0; legacy >= 3 -> 2; legacy == 2 -> 2; legacy == 1 -> 1; else -> 0 }
            prefs.edit { putInt("accent_intensity_v3", migrated) }
            return migrated
        }

        fun tintStrength(context: Context): Float = INTENSITY_TINTS[tintIndex(context)]

        fun from(context: Context, accentOverride: Int? = null): Palette {
            val prefs = context.getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE)
            val mode = prefs.getString("theme", "system") ?: "system"
            val dark = isDarkMode(context, mode)
            val accentIndex = (accentOverride ?: prefs.getInt("accent", 0)).coerceIn(ACCENTS.indices.first, DYNAMIC_ACCENT_INDEX)
            val dynamicColors = if (accentIndex == DYNAMIC_ACCENT_INDEX) systemAccentColors(context) else null
            val baseAccentIndex = if (accentIndex == DYNAMIC_ACCENT_INDEX && dynamicColors == null) 5 else accentIndex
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
            val mode = modeOverride ?: context.getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE).getString("theme", "system") ?: "system"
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
        val requested = (accentOverride ?: activity.getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE)
            .getInt("accent", 0)).coerceIn(0, Palette.DYNAMIC_ACCENT_INDEX)
        val selected = if (requested == Palette.DYNAMIC_ACCENT_INDEX) 5 else requested.coerceIn(ACCENT_THEME_OVERLAYS.indices)
        activity.theme.applyStyle(ACCENT_THEME_OVERLAYS[selected], true)
    }

    fun dp(context: Context, value: Int): Int {
        val densityMode = context.getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE)
            .getInt("density", 1).coerceIn(0, 2)
        val densityFactor = when (densityMode) { 0 -> 0.90f; 2 -> 1.08f; else -> 1f }
        return (value * densityFactor * context.resources.displayMetrics.density).toInt()
    }

    /** Accessibility enlarges interactive hit targets only; it must not scale gutters or cards. */
    fun touchTargetDp(context: Context, value: Int, minimumDp: Int = 48): Int {
        val enlarged = context.getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE)
            .getBoolean("accessibility_large_targets", false)
        return dp(context, MilaUiPolicy.touchTargetSize(value, enlarged, minimumDp))
    }

    fun shape(color: Int, radiusDp: Float, strokeColor: Int? = null, strokeDp: Int = 1, context: Context): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp * context.resources.displayMetrics.density
            if (strokeColor != null) setStroke(dp(context, strokeDp), strokeColor)
        }

    fun gradientShape(start: Int, end: Int, radiusDp: Float, context: Context, strokeColor: Int? = null): GradientDrawable {
        val middle = blend(start, end, 0.5f)
        return gradientShape(intArrayOf(start, middle, end), radiusDp, context, strokeColor)
    }

    fun gradientShape(colors: IntArray, radiusDp: Float, context: Context, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors.copyOf()).apply {
            cornerRadius = radiusDp * context.resources.displayMetrics.density
            if (strokeColor != null) setStroke(dp(context, 1), strokeColor)
        }

    /** Transparent rounded-square mask for real website favicons; no tile, tint, or inset. */
    fun faviconShape(context: Context, sizeDp: Int = 48): GradientDrawable =
        shape(Color.TRANSPARENT, (sizeDp * 0.22f).coerceAtLeast(2f), null, context = context)

    /** Consistent rounded-square tile for all native app and page illustrations. */
    fun roundedSquareShape(context: Context, color: Int, sizeDp: Int = 40, strokeColor: Int? = null): GradientDrawable =
        shape(color, (sizeDp * 0.22f).coerceAtLeast(8f), strokeColor, context = context)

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
            val scale = context.getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE).getInt("app_text_scale", 100).coerceIn(85, 120) / 100f
            textSize = size * scale
            setTextColor(color)
            val boldInterface = context.getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE)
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
        shape(palette.surface, radiusDp, null, context = context)

    fun selectedBackground(context: Context, palette: Palette, radiusDp: Float = 14f): GradientDrawable =
        shape(palette.accentSoft, radiusDp, null, context = context)

    fun dividerColor(palette: Palette): Int = palette.outline

    /** Select readable foreground for a saturated accent surface, independent of theme mode. */
    fun onAccent(palette: Palette): Int = contrastingForeground(palette.accent)

    fun contrastingForeground(color: Int): Int = MilaUiPolicy.accentForeground(color)

    fun inputBackground(context: Context, palette: Palette, radiusDp: Float = 14f): GradientDrawable =
        shape(palette.field, radiusDp, null, context = context)

    fun rippleBackground(
        context: Context,
        palette: Palette,
        fillColor: Int,
        radiusDp: Float,
        strokeColor: Int? = null
    ): RippleDrawable = RippleDrawable(
        ColorStateList.valueOf(palette.accentSoft),
        shape(fillColor, radiusDp, strokeColor, context = context),
        shape(Color.WHITE, radiusDp, null, context = context)
    )

    fun brandLogo(context: Context, sizeDp: Int, radiusDp: Float = 12f): ImageView =
        ImageView(context).apply {
            setImageResource(R.drawable.mila_app_mark)
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = shape(Color.TRANSPARENT, radiusDp, context = context)
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            setPadding(0, 0, 0, 0)
            clipToOutline = true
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
        val largeTargets = context.getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE)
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

    data class FloatingMenuItem(
        val title: String,
        val icon: Int,
        val action: () -> Unit,
        val checked: Boolean = false,
        val destructive: Boolean = false,
        val section: String? = null
    )

    /** Consistent anchored profile-colour palette, with selected colour and accessible names. */
    fun showColorPalette(
        context: Context,
        anchor: View,
        palette: Palette,
        selectedIndex: Int,
        title: String = "Profile colour",
        onSelect: (Int) -> Unit
    ): PopupWindow {
        val margin = dp(context, 12)
        val visibleFrame = android.graphics.Rect()
        anchor.getWindowVisibleDisplayFrame(visibleFrame)
        if (visibleFrame.width() <= 0 || visibleFrame.height() <= 0) {
            visibleFrame.set(0, 0, context.resources.displayMetrics.widthPixels, context.resources.displayMetrics.heightPixels)
        }
        val width = dp(context, 304).coerceAtMost((visibleFrame.width() - margin * 2).coerceAtLeast(dp(context, 200)))
        val columns = when {
            width >= dp(context, 286) -> 5
            width >= dp(context, 240) -> 4
            else -> 3
        }
        val cellWidth = ((width - dp(context, 24)) / columns).coerceAtLeast(dp(context, 42))
        val swatchSize = (cellWidth - dp(context, 18)).coerceIn(dp(context, 22), dp(context, 30))
        val rows = (Palette.ACCENT_NAMES.size + columns - 1) / columns
        val grid = GridLayout(context).apply {
            columnCount = columns
            rowCount = rows
            alignmentMode = GridLayout.ALIGN_BOUNDS
            useDefaultMargins = false
        }
        lateinit var popup: PopupWindow
        Palette.ACCENT_NAMES.indices.forEach { index ->
            val name = Palette.ACCENT_NAMES[index]
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                contentDescription = "$name${if (index == selectedIndex) ", selected" else ""}"
                setPadding(dp(context, 1), dp(context, 2), dp(context, 1), dp(context, 2))
            }
            val swatchPalette = Palette.from(context, index)
            val swatch = FrameLayout(context).apply {
                background = gradientShape(
                    intArrayOf(swatchPalette.accent, swatchPalette.secondaryAccent, swatchPalette.accentEnd),
                    10f,
                    context,
                    if (index == selectedIndex) contrastingForeground(swatchPalette.accent) else null
                )
                clipToOutline = true
            }
            if (index == selectedIndex) {
                swatch.addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_check)
                    imageTintList = ColorStateList.valueOf(contrastingForeground(swatchPalette.accent))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, FrameLayout.LayoutParams(dp(context, 10), dp(context, 10), Gravity.TOP or Gravity.END))
            }
            cell.addView(swatch, LinearLayout.LayoutParams(swatchSize, swatchSize).apply {
                bottomMargin = dp(context, 3)
            })
            cell.addView(text(context, name, 9f, palette.text, index == selectedIndex).apply {
                maxLines = 2
                minLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
                includeFontPadding = false
            }, LinearLayout.LayoutParams(cellWidth, dp(context, 25)))
            cell.setOnClickListener {
                popup.dismiss()
                onSelect(index)
            }
            grid.addView(cell, GridLayout.LayoutParams(
                GridLayout.spec(index / columns), GridLayout.spec(index % columns, 1f)
            ).apply {
                this.width = 0
                height = dp(context, 58)
                setMargins(dp(context, 1), dp(context, 1), dp(context, 1), dp(context, 1))
            })
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 10), dp(context, 9), dp(context, 10), dp(context, 9))
            background = shape(palette.elevated, 20f, palette.outline, context = context)
            clipToOutline = true
            addView(text(context, title, 13f, palette.text, true).apply {
                setPadding(dp(context, 2), 0, dp(context, 2), dp(context, 6))
            })
            addView(grid, LinearLayout.LayoutParams(-1, -2))
        }
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        popup = PopupWindow(panel, width, panel.measuredHeight, true).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            isOutsideTouchable = true
            isClippingEnabled = true
            elevation = dp(context, 14).toFloat()
        }
        val anchorLocation = IntArray(2)
        anchor.getLocationOnScreen(anchorLocation)
        val left = (anchorLocation[0] + anchor.width - width)
            .coerceIn(visibleFrame.left + margin, visibleFrame.right - width - margin)
        val belowTop = anchorLocation[1] + anchor.height + dp(context, 6)
        val aboveTop = anchorLocation[1] - panel.measuredHeight - dp(context, 6)
        val belowSpace = visibleFrame.bottom - belowTop - margin
        val aboveSpace = anchorLocation[1] - visibleFrame.top - margin
        val top = if (panel.measuredHeight <= belowSpace || belowSpace >= aboveSpace) {
            belowTop.coerceAtMost(visibleFrame.bottom - panel.measuredHeight - margin)
        } else {
            aboveTop.coerceAtLeast(visibleFrame.top + margin)
        }
        val rootPosition = IntArray(2)
        anchor.rootView.getLocationOnScreen(rootPosition)
        popup.showAtLocation(anchor.rootView, Gravity.TOP or Gravity.START,
            left - rootPosition[0], top - rootPosition[1])
        return popup
    }

    /** A compact, anchored menu with a fixed title row and a correctly bounded scroll region. */
    fun showFloatingMenu(
        context: Context,
        anchor: View,
        palette: Palette,
        items: List<FloatingMenuItem>,
        widthDp: Int = 248,
        maxHeightDp: Int = 520,
        heading: String? = null
    ): PopupWindow {
        val margin = dp(context, 12)
        val screenWidth = context.resources.displayMetrics.widthPixels
        val visibleFrame = android.graphics.Rect()
        anchor.getWindowVisibleDisplayFrame(visibleFrame)
        if (visibleFrame.width() <= 0 || visibleFrame.height() <= 0) {
            visibleFrame.set(0, 0, screenWidth, context.resources.displayMetrics.heightPixels)
        }
        val availableWidth = (visibleFrame.width() - margin * 2).coerceAtLeast(dp(context, 180))
        val widthPx = dp(context, widthDp.coerceIn(210, 320)).coerceAtMost(availableWidth)
        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 7), dp(context, 6), dp(context, 7), dp(context, 7))
            background = shape(palette.elevated, 21f, palette.outline, context = context)
            clipToOutline = true
        }
        var headingHeight = 0
        if (!heading.isNullOrBlank()) {
            val title = TextView(context).apply {
                text = heading
                textSize = 14f
                setTextColor(palette.text)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                includeFontPadding = false
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 11), dp(context, 7), dp(context, 11), dp(context, 9))
            }
            outer.addView(title, LinearLayout.LayoutParams(-1, dp(context, 36)))
            headingHeight = dp(context, 36)
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val popupHolder = arrayOfNulls<PopupWindow>(1)
        var previousSection: String? = null
        items.forEachIndexed { index, item ->
            val section = item.section
            if (index > 0 && section != previousSection) {
                list.addView(View(context).apply { setBackgroundColor(palette.outline) },
                    LinearLayout.LayoutParams(-1, dp(context, 1)).apply {
                        topMargin = dp(context, 5)
                        bottomMargin = dp(context, 5)
                        leftMargin = dp(context, 11)
                        rightMargin = dp(context, 11)
                    })
            }
            previousSection = section
            val tint = if (item.destructive) palette.danger else palette.text
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(context, 46)
                setPadding(dp(context, 12), dp(context, 4), dp(context, 11), dp(context, 4))
                background = RippleDrawable(
                    ColorStateList.valueOf(palette.accentSoft),
                    Color.TRANSPARENT.toDrawable(),
                    shape(Color.WHITE, 13f, null, context = context)
                )
                isClickable = true
                isFocusable = true
                contentDescription = item.title
            }
            val icon = ImageView(context).apply {
                setImageResource(item.icon)
                imageTintList = ColorStateList.valueOf(tint)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(context, 24), dp(context, 24)).apply {
                rightMargin = dp(context, 13)
            })
            val label = TextView(context).apply {
                text = item.title
                textSize = 14f
                setTextColor(tint)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
            }
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            if (item.checked) {
                row.addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_check)
                    imageTintList = ColorStateList.valueOf(palette.accent)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)).apply {
                    leftMargin = dp(context, 8)
                })
            }
            list.addView(row, LinearLayout.LayoutParams(-1, dp(context, 46)))
            row.setOnClickListener {
                popupHolder[0]?.dismiss()
                item.action.invoke()
            }
        }
        val scroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(list, ViewGroup.LayoutParams(widthPx - dp(context, 14), -2))
        }
        list.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx - dp(context, 14), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val fullHeight = list.measuredHeight + headingHeight + dp(context, 13)
        val maxScreenHeight = (visibleFrame.height() - margin * 2).coerceAtLeast(dp(context, 180))
        val targetHeight = fullHeight.coerceAtMost(dp(context, maxHeightDp).coerceAtMost(maxScreenHeight))
        val scrollHeight = (targetHeight - headingHeight - dp(context, 13)).coerceAtLeast(dp(context, 90))
        outer.addView(scroll, LinearLayout.LayoutParams(-1, scrollHeight))
        outer.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(targetHeight, View.MeasureSpec.AT_MOST)
        )
        val popupHeight = outer.measuredHeight.coerceAtMost(maxScreenHeight)
        val popup = PopupWindow(outer, widthPx, popupHeight, true).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            isOutsideTouchable = true
            isClippingEnabled = true
            elevation = dp(context, 14).toFloat()
        }
        popupHolder[0] = popup
        // Let Android place the popup relative to the tapped control. This avoids
        // incorrect screen/root offsets inside nested AlertDialogs and scroll lists.
        if (anchor.isAttachedToWindow) {
            popup.showAsDropDown(anchor, 0, dp(context, 6), Gravity.END)
        } else {
            popup.showAtLocation(anchor.rootView, Gravity.CENTER, 0, 0)
        }
        return popup
    }

    fun togglePill(context: Context, palette: Palette, initial: Boolean, label: String = "", onChange: (Boolean) -> Unit): TextView = TextView(context).apply {
        var checked = initial
        textSize = 10f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        minWidth = touchTargetDp(context, if (label.isBlank()) 44 else 64)
        minHeight = touchTargetDp(context, 36)
        setPadding(dp(context, if (label.isBlank()) 5 else 10), dp(context, 5), dp(context, if (label.isBlank()) 5 else 10), dp(context, 5))
        fun paint() {
            text = if (label.isBlank()) "" else label
            contentDescription = if (label.isBlank()) (if (checked) "On" else "Off") else "$label, ${if (checked) "on" else "off"}"
            setTextColor(if (checked) palette.accent else palette.muted)
            background = if (checked) selectedBackground(context, palette, 18f)
                else shape(palette.field, 18f, null, context = context)
            if (label.isBlank()) {
                val track = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(context, 16).toFloat()
                    setColor(if (checked) blend(palette.accentSoft, palette.accent, 0.15f) else palette.field)
                }
                val thumb = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (checked) palette.accent else palette.muted)
                }
                val layers = android.graphics.drawable.LayerDrawable(arrayOf(track, thumb))
                val thumbInset = dp(context, 3)
                val thumbSize = dp(context, 14)
                val leftInset = if (checked) dp(context, 24) else thumbInset
                val rightInset = if (checked) thumbInset else dp(context, 24)
                layers.setLayerInset(1, leftInset, thumbInset, rightInset, thumbInset)
                layers.setLayerSize(1, thumbSize, thumbSize)
                layers.setLayerGravity(1, Gravity.TOP or Gravity.START)
                background = layers
                text = ""
                minWidth = touchTargetDp(context, 44)
                minHeight = touchTargetDp(context, 36)
                setPadding(0, 0, 0, 0)
                gravity = Gravity.CENTER
            }
        }
        paint()
        quiet(this)
        setOnClickListener { checked = !checked; paint(); onChange(checked) }
    }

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

    fun applyWindow(window: Window, palette: Palette) {
        window.setWindowAnimations(0)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        window.statusBarColor = palette.background
        window.navigationBarColor = palette.background
        @Suppress("DEPRECATION")
        run {
            var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            if (!palette.isDark) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility = flags
        }
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
    }
}
