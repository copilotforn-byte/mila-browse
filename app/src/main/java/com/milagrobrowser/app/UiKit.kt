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

    fun dp(context: Context, value: Int): Int = MilaDesignSystem.dp(context, value)

    fun dp(context: Context, value: Float): Float = MilaDesignSystem.dp(context, value)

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
            textSize = MilaDesignSystem.scaledTextSize(context, size)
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

    fun surfaceBackground(context: Context, palette: Palette, radiusDp: Float = MilaDesignTokens.Radius.CARD): GradientDrawable =
        MilaSurfaceEngine.surfaceBackground(context, palette, radiusDp)

    fun selectedBackground(context: Context, palette: Palette, radiusDp: Float = MilaDesignTokens.Radius.CONTROL): GradientDrawable =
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
