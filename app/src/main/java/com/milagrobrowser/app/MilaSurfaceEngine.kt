package com.milagrobrowser.app

import com.milagrobrowser.core.*

import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.Window
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.toColorInt

/** A deterministic, palette-aware switch independent of OEM platform styling. */
class MilaSwitch(
    context: Context,
    private val palette: Palette,
    private val title: String,
    checked: Boolean,
    private val onChange: (Boolean) -> Unit
) : FrameLayout(context) {
    constructor(context: Context) : this(context, Palette.from(context), "Setting", false, {})

    private val track = View(context)
    private val thumb = View(context)

    var isChecked: Boolean = checked
        set(value) {
            if (field == value) return
            field = value
            renderState()
        }

    init {
        minimumWidth = UiKit.dp(context, MilaDesignTokens.Size.SWITCH_WIDTH)
        minimumHeight = UiKit.touchTargetDp(context, MilaDesignTokens.Size.MIN_TOUCH_TARGET)
        isClickable = true
        isFocusable = true
        clipChildren = false
        clipToPadding = false
        addView(track, LayoutParams(
            UiKit.dp(context, MilaDesignTokens.Size.SWITCH_TRACK_WIDTH),
            UiKit.dp(context, MilaDesignTokens.Size.SWITCH_TRACK_HEIGHT), Gravity.CENTER
        ))
        addView(thumb, LayoutParams(
            UiKit.dp(context, MilaDesignTokens.Size.SWITCH_THUMB),
            UiKit.dp(context, MilaDesignTokens.Size.SWITCH_THUMB), Gravity.START or Gravity.CENTER_VERTICAL
        ))
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Switch::class.java.name
                info.isCheckable = true
                info.isChecked = isChecked
                info.isClickable = true
            }
        }
        renderState()
        UiKit.quiet(this)
    }

    private fun renderState() {
        val colors = palette.material3Colors
        val trackFill = if (isChecked) colors.primary else colors.surfaceVariant
        val trackStroke = if (isChecked) colors.primary else colors.outline
        track.background = MilaSurfaceEngine.shape(context, trackFill, MilaDesignTokens.Size.SWITCH_TRACK_HEIGHT * 0.64f, trackStroke)
        thumb.background = MilaSurfaceEngine.shape(
            context,
            if (isChecked) colors.onPrimary else colors.surfaceContainerHigh,
            MilaDesignTokens.Size.SWITCH_THUMB.toFloat(),
            if (isChecked) null else colors.outlineVariant
        )
        (thumb.layoutParams as? LayoutParams)?.let { params ->
            params.marginStart = UiKit.dp(context, if (isChecked) 31 else 5)
            thumb.layoutParams = params
        }
        contentDescription = "$title, ${if (isChecked) "on" else "off"}"
        if (android.os.Build.VERSION.SDK_INT >= 30) stateDescription = if (isChecked) "On" else "Off"
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        isChecked = !isChecked
        onChange(isChecked)
        return true
    }
}


/** A scroll container that never consumes the complete window height for short content. */
private class MilaBoundedScrollView(context: Context, private val maximumHeightPx: Int) : ScrollView(context) {
    constructor(context: Context) : this(context, context.resources.displayMetrics.heightPixels)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val incomingMode = View.MeasureSpec.getMode(heightMeasureSpec)
        val incomingSize = View.MeasureSpec.getSize(heightMeasureSpec)
        val cap = when (incomingMode) {
            View.MeasureSpec.UNSPECIFIED -> maximumHeightPx
            else -> minOf(maximumHeightPx, incomingSize)
        }.coerceAtLeast(1)
        super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST))
    }
}

internal data class MilaDialogAction(
    val label: String,
    val primary: Boolean = false,
    val destructive: Boolean = false,
    val dismissOnClick: Boolean = true,
    val onClick: (Dialog) -> Unit = { it.dismiss() }
)

/**
 * The only entry point for native Mila surfaces: dialogs, menus, selectors,
 * multi-selects, palettes, wallpaper galleries, and anchored panels.
 * Screen activities supply data and callbacks, never their own popup geometry.
 */
internal object MilaSurfaceEngine {
    const val ROUNDED_SQUARE_RADIUS_RATIO = MilaIconSystem.ROUNDED_SQUARE_RATIO
    const val RADIUS_CARD_DP = MilaDesignTokens.Radius.CARD
    const val RADIUS_DIALOG_DP = MilaDesignTokens.Radius.DIALOG
    const val RADIUS_CONTROL_DP = MilaDesignTokens.Radius.CONTROL
    const val RADIUS_CHIP_DP = MilaDesignTokens.Radius.CHIP
    const val RADIUS_MENU_DP = MilaDesignTokens.Radius.MENU
    const val PROFILE_APPS_ICON_SIZE_DP = MilaDesignTokens.Size.PROFILE_APPS_ICON
    const val PROFILE_GRID_ICON_SIZE_DP = MilaDesignTokens.Size.PROFILE_GRID_ICON
    const val PROFILE_LIST_ICON_SIZE_DP = MilaDesignTokens.Size.PROFILE_LIST_ICON
    const val QUICK_ACCESS_ICON_SIZE_DP = MilaDesignTokens.Size.QUICK_ACCESS_ICON

    fun profileIconSizeDp(layout: String): Int = when (layout) {
        "list" -> PROFILE_LIST_ICON_SIZE_DP
        "apps" -> PROFILE_APPS_ICON_SIZE_DP
        else -> PROFILE_GRID_ICON_SIZE_DP
    }

    fun profileIconRadiusPercent(): Float = ROUNDED_SQUARE_RADIUS_RATIO * 100f
    data class WallpaperChoice(val id: String, val title: String)

    /**
     * Canonical root column for full-screen settings/tools surfaces. Activities provide
     * content and events; the shared engine owns responsive max-width, page gutters,
     * background role and the no-transition layout contract.
     */
    /** Base root for every full-screen native surface; no screen should invent its own root policy. */
    fun screenRoot(
        context: Context,
        palette: Palette,
        surfaceBackground: android.graphics.drawable.Drawable? = null
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutTransition = null
        clearAnimation()
        background = surfaceBackground ?: palette.material3Colors.background.toDrawable()
        clipToPadding = false
    }

    /**
     * Responsive page root for dashboard/settings/tools surfaces. The base root owns
     * background and transition behavior; this layer adds the shared content-width
     * contract and the page's selected vertical rhythm.
     */
    fun screenColumn(
        context: Context,
        palette: Palette,
        maxContentWidthDp: Int = 920,
        minInsetDp: Int = MilaDesignTokens.Space.LG,
        topInsetDp: Int = MilaDesignTokens.Space.SM,
        bottomInsetDp: Int = MilaDesignTokens.Space.SM,
        surfaceBackground: android.graphics.drawable.Drawable? = null
    ): LinearLayout {
        val inset = UiKit.contentInset(context, maxContentWidthDp, minInsetDp)
        return screenRoot(context, palette, surfaceBackground).apply {
            setPadding(
                inset,
                UiKit.dp(context, topInsetDp),
                inset,
                UiKit.dp(context, bottomInsetDp)
            )
        }
    }

    data class BrowserTabItem(
        val id: String,
        val title: String,
        val host: String,
        val detail: String,
        val isSelected: Boolean,
        val isHome: Boolean,
        val isLoading: Boolean,
        val isUnresponsive: Boolean,
        val isPinned: Boolean,
        val group: String,
        val favicon: Bitmap? = null,
        val lastUsedAt: Long = 0L
    )

    data class ToggleItem(
        val key: String,
        val title: String,
        val description: String,
        val group: String,
        val checked: Boolean,
        val onChange: (Boolean) -> Unit
    )

    data class HeaderAction(val icon: Int, val description: String, val action: () -> Unit)

    fun screenHeader(
        context: Context,
        palette: Palette,
        title: String,
        onBack: () -> Unit,
        actions: List<HeaderAction> = emptyList()
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val backSize = UiKit.touchTargetDp(context, 34)
        addView(UiKit.iconButton(context, R.drawable.ic_back, palette, "Back", 34, palette.material3Colors.surface, onBack),
            LinearLayout.LayoutParams(backSize, backSize).apply { rightMargin = UiKit.dp(context, 6) })
        addView(UiKit.brandLogo(context), LinearLayout.LayoutParams(
            UiKit.dp(context, MilaDesignTokens.Size.BRAND_LOGO_SIZE),
            UiKit.dp(context, MilaDesignTokens.Size.BRAND_LOGO_SIZE)
        ).apply { rightMargin = UiKit.dp(context, 9) })
        val heading = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiKit.text(context, title, MilaTypographyRole.TITLE_LARGE, palette.material3Colors.onSurface, true).apply {
                tag = "screen_header_title"
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        actions.forEach { item ->
            val touchSize = UiKit.touchTargetDp(context, 34)
            addView(UiKit.iconButton(context, item.icon, palette, item.description, 34, palette.material3Colors.surface, item.action),
                LinearLayout.LayoutParams(touchSize, touchSize).apply { leftMargin = UiKit.dp(context, 4) })
        }
        quiet(this)
    }

    fun sectionTitle(context: Context, palette: Palette, title: String): TextView =
        UiKit.text(context, title, MilaTypographyRole.LABEL_LARGE, palette.material3Colors.onSurfaceVariant, true).apply {
            setPadding(UiKit.dp(context, 4), UiKit.dp(context, 15), UiKit.dp(context, 4), UiKit.dp(context, 7))
        }

    fun card(
        context: Context,
        palette: Palette,
        radiusDp: Float = RADIUS_CARD_DP,
        horizontalPaddingDp: Int = MilaDesignTokens.Space.MD,
        content: LinearLayout.() -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedSurface(context, palette.material3Colors.surfaceContainerLow, radiusDp, palette.material3Colors.outlineVariant, 1)
        setPadding(UiKit.dp(context, horizontalPaddingDp), UiKit.dp(context, 3),
            UiKit.dp(context, horizontalPaddingDp), UiKit.dp(context, 3))
        clipToOutline = true
        content()
    }

    fun divider(context: Context, palette: Palette, insetDp: Int = 2): View = View(context).apply {
        setBackgroundColor(palette.material3Colors.outlineVariant)
        layoutParams = LinearLayout.LayoutParams(-1, UiKit.dp(context, 1)).apply {
            leftMargin = UiKit.dp(context, insetDp)
            rightMargin = UiKit.dp(context, insetDp)
        }
    }

    fun settingsRow(
        context: Context,
        palette: Palette,
        title: String,
        value: String = "",
        onClick: (View) -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = UiKit.touchTargetDp(context, MilaDesignTokens.Size.SETTINGS_ROW_MIN)
        setPadding(UiKit.dp(context, 2), UiKit.dp(context, 8), UiKit.dp(context, 2), UiKit.dp(context, 8))
        isClickable = true
        isFocusable = true
        background = rowRipple(context, palette, Color.TRANSPARENT, MilaDesignTokens.Radius.ROW)
        val colors = palette.material3Colors
        addView(UiKit.text(context, title, MilaTypographyRole.BODY_MEDIUM, colors.onSurface), LinearLayout.LayoutParams(0, -2, 1f))
        if (value.isNotBlank()) {
            addView(UiKit.text(context, value, MilaTypographyRole.LABEL_MEDIUM, colors.onSurfaceVariant).apply {
                tag = "mila_settings_value"
                maxWidth = UiKit.dp(context, 132)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }, LinearLayout.LayoutParams(-2, -2))
        }
        addView(systemGlyph(
            context, R.drawable.ic_chevron_right, palette, MilaIconRole.INLINE,
            colors.onSurfaceVariant, "Open $title"
        ).apply {
            setPadding(UiKit.dp(context, 5), UiKit.dp(context, 5), 0, UiKit.dp(context, 5))
        }, LinearLayout.LayoutParams(UiKit.dp(context, 20), UiKit.dp(context, 20)))
        quiet(this)
        setOnClickListener { onClick(this) }
    }

    fun switchControl(context: Context, palette: Palette, title: String,
        checked: Boolean, onChange: (Boolean) -> Unit): MilaSwitch =
        MilaSwitch(context, palette, title, checked, onChange)

    fun settingsToggleRow(
        context: Context,
        palette: Palette,
        title: String,
        checked: Boolean,
        description: String = "",
        trailingAction: HeaderAction? = null,
        onChange: (Boolean) -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = UiKit.touchTargetDp(context, MilaDesignTokens.Size.SETTINGS_TOGGLE_ROW_MIN)
        setPadding(UiKit.dp(context, 10), UiKit.dp(context, 5), UiKit.dp(context, 7), UiKit.dp(context, 5))
        background = rowRipple(context, palette, Color.TRANSPARENT, 13f)
        isClickable = true
        isFocusable = true
        val labels = UiKit.text(context, title, MilaTypographyRole.BODY_MEDIUM, palette.material3Colors.onSurface, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
        }
        addView(labels, LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = UiKit.dp(context, 8) })
        val row = this
        val control = switchControl(context, palette, title, checked) { value ->
            row.contentDescription = "$title, ${if (value) "on" else "off"}"
            if (android.os.Build.VERSION.SDK_INT >= 30) row.stateDescription = if (value) "On" else "Off"
            onChange(value)
        }
        addView(control, LinearLayout.LayoutParams(UiKit.touchTargetDp(context, 56), UiKit.touchTargetDp(context, 48)))
        trailingAction?.let { action ->
            addView(UiKit.iconButton(context, action.icon, palette, action.description, 36, action = action.action),
                LinearLayout.LayoutParams(UiKit.touchTargetDp(context, 40), UiKit.touchTargetDp(context, 48)).apply {
                    leftMargin = UiKit.dp(context, 2)
                })
        }
        contentDescription = "$title, ${if (checked) "on" else "off"}"
        if (android.os.Build.VERSION.SDK_INT >= 30) stateDescription = if (checked) "On" else "Off"
        setOnClickListener { control.performClick() }
        quiet(this)
    }

    fun primaryAction(context: Context, palette: Palette, title: String, icon: Int,
        onClick: () -> Unit): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        minimumHeight = UiKit.touchTargetDp(context, 42)
        setPadding(UiKit.dp(context, 12), 0, UiKit.dp(context, 13), 0)
        background = rowRipple(context, palette, palette.material3Colors.primary, MilaDesignTokens.Radius.CONTROL)
        val colors = palette.material3Colors
        val foreground = colors.onPrimary
        addView(systemGlyph(context, icon, palette, MilaIconRole.INLINE, foreground, title),
            LinearLayout.LayoutParams(UiKit.dp(context, 17), UiKit.dp(context, 17)).apply {
                rightMargin = UiKit.dp(context, 5)
            })
        addView(UiKit.text(context, title, 12f, foreground, true))
        contentDescription = title
        isClickable = true
        isFocusable = true
        quiet(this)
        setOnClickListener { onClick() }
    }

    fun choiceChip(context: Context, palette: Palette, label: String, selected: Boolean,
        onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        MilaTypographySystem.apply(this, context, MilaDesignTokens.Type.LABEL)
        gravity = Gravity.CENTER
        minHeight = UiKit.touchTargetDp(context, 36)
        setPadding(UiKit.dp(context, 13), UiKit.dp(context, 6), UiKit.dp(context, 13), UiKit.dp(context, 6))
        applyChoiceChipStyle(this, context, palette, selected)
        contentDescription = "$label${if (selected) ", selected" else ""}"
        isClickable = true
        isFocusable = true
        quiet(this)
        setOnClickListener { onClick() }
    }

    fun applyChoiceChipStyle(view: TextView, context: Context, palette: Palette, selected: Boolean) {
        val colors = palette.material3Colors
        val fill = if (selected) colors.primaryContainer else colors.surfaceContainerLow
        val stroke = if (selected) colors.primary else colors.outlineVariant
        view.background = rowRipple(context, palette, fill, MilaDesignTokens.Radius.CHIP, stroke)
        view.setTextColor(if (selected) colors.primary else colors.onSurfaceVariant)
        view.contentDescription = "${view.text}${if (selected) ", selected" else ""}"
    }

    /**
     * Shared category pill used by settings and future native category rails.
     * The activity owns the category data; this renderer owns icon geometry,
     * padding, hit target, selected treatment and accessible state.
     */
    fun categoryChip(
        context: Context,
        palette: Palette,
        label: String,
        iconRes: Int,
        selected: Boolean,
        compact: Boolean = true,
        onClick: () -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val iconSize = if (compact) 26 else 30
        val symbolSize = if (compact) 16 else 18
        setPadding(
            UiKit.dp(context, if (compact) 6 else 9), UiKit.dp(context, 4),
            UiKit.dp(context, if (compact) 7 else 12), UiKit.dp(context, 4)
        )
        minimumHeight = UiKit.touchTargetDp(context, if (compact) 40 else 48)
        val iconFrame = FrameLayout(context).apply {
            tag = "mila_category_icon_frame"
            background = roundedSquare(context,
                if (selected) palette.material3Colors.primary else palette.material3Colors.surfaceVariant, iconSize)
            addView(systemGlyph(
                context, iconRes, palette, MilaIconRole.INLINE,
                if (selected) palette.material3Colors.onPrimary else palette.material3Colors.onSurfaceVariant,
                label
            ).apply { tag = "mila_category_icon" },
                FrameLayout.LayoutParams(UiKit.dp(context, symbolSize), UiKit.dp(context, symbolSize), Gravity.CENTER))
        }
        addView(iconFrame, LinearLayout.LayoutParams(UiKit.dp(context, iconSize), UiKit.dp(context, iconSize)).apply {
            rightMargin = UiKit.dp(context, if (compact) 4 else 9)
        })
        addView(UiKit.text(context, label, if (compact) 11.5f else 13f,
            if (selected) palette.material3Colors.primary else palette.material3Colors.onSurface, true).apply {
            tag = "mila_category_label"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-2, -2))
        isClickable = true
        isFocusable = true
        background = rowRipple(context, palette,
            if (selected) palette.material3Colors.primaryContainer else if (compact) palette.material3Colors.surfaceContainerLow else Color.TRANSPARENT,
            MilaDesignTokens.Radius.CHIP, if (selected) palette.material3Colors.primary else if (compact) palette.material3Colors.outlineVariant else null)
        contentDescription = "$label${if (selected) ", selected" else ""}"
        quiet(this)
        setOnClickListener { onClick() }
    }.also { applyCategoryChipState(it, context, palette, selected, compact) }

    fun applyCategoryChipState(
        view: LinearLayout,
        context: Context,
        palette: Palette,
        selected: Boolean,
        compact: Boolean = true
    ) {
        val colors = palette.material3Colors
        val fill = if (selected) colors.primaryContainer else if (compact) colors.surfaceContainerLow else Color.TRANSPARENT
        view.background = rowRipple(context, palette, fill, MilaDesignTokens.Radius.CHIP,
            if (selected) colors.primary else if (compact) colors.outlineVariant else null)
        view.findViewWithTag<FrameLayout>("mila_category_icon_frame")?.background = roundedSquare(
            context, if (selected) colors.primary else colors.surfaceVariant, if (compact) 26 else 30
        )
        view.findViewWithTag<ImageView>("mila_category_icon")?.imageTintList = ColorStateList.valueOf(
            if (selected) colors.onPrimary else colors.onSurfaceVariant
        )
        view.findViewWithTag<TextView>("mila_category_label")?.setTextColor(if (selected) colors.primary else colors.onSurface)
        val label = view.findViewWithTag<TextView>("mila_category_label")?.text?.toString().orEmpty()
        view.contentDescription = "$label${if (selected) ", selected" else ""}"
    }

    fun editorField(
        context: Context,
        palette: Palette,
        hint: String,
        value: String = "",
        multiline: Boolean = false,
        minLines: Int = 1,
        maxLines: Int = if (multiline) 6 else 1,
        monospace: Boolean = false
    ): EditText = EditText(context).apply {
        this.hint = hint
        setText(value)
        MilaTypographySystem.apply(this, context, if (multiline) 13f else MilaDesignTokens.Type.BODY)
        setTextColor(palette.material3Colors.onSurface)
        setHintTextColor(palette.material3Colors.onSurfaceVariant)
        setPadding(UiKit.dp(context, 13), UiKit.dp(context, if (multiline) 10 else 8),
            UiKit.dp(context, 13), UiKit.dp(context, if (multiline) 10 else 8))
        background = inputBackground(context, palette, 14f)
        backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
        includeFontPadding = false
        this.minLines = minLines
        this.maxLines = maxLines
        if (multiline) {
            gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isVerticalScrollBarEnabled = true
            setHorizontallyScrolling(false)
        } else isSingleLine = true
        if (monospace) typeface = Typeface.MONOSPACE
        quiet(this)
    }

    fun searchField(context: Context, palette: Palette, hint: String): EditText =
        editorField(context, palette, hint).apply {
            isSingleLine = true
            setPadding(UiKit.dp(context, 14), 0, UiKit.dp(context, 14), 0)
        }

    fun emptyState(context: Context, palette: Palette, iconRes: Int, title: String, detail: String = ""): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(UiKit.dp(context, 24), UiKit.dp(context, 36), UiKit.dp(context, 24), UiKit.dp(context, 28))
            val icon = systemGlyph(
                context, iconRes, palette, MilaIconRole.FEATURE,
                palette.material3Colors.primary, title
            ).apply {
                background = roundedSquare(context, palette.material3Colors.primaryContainer, 52)
                setPadding(UiKit.dp(context, 16), UiKit.dp(context, 16), UiKit.dp(context, 16), UiKit.dp(context, 16))
            }
            addView(icon, LinearLayout.LayoutParams(UiKit.dp(context, 52), UiKit.dp(context, 52)).apply {
                bottomMargin = UiKit.dp(context, 12)
            })
            addView(UiKit.text(context, title, 15f, palette.material3Colors.onSurface, true).apply { gravity = Gravity.CENTER })
            quietTree(this)
        }

    fun actionButton(context: Context, palette: Palette, label: String, primary: Boolean,
        icon: Int? = null, onClick: () -> Unit): TextView = UiKit.text(context, label, 12.5f,
        if (primary) palette.material3Colors.onPrimary else palette.material3Colors.onSurface, true).apply {
        gravity = Gravity.CENTER
        minHeight = UiKit.touchTargetDp(context, 42)
        setPadding(UiKit.dp(context, 12), UiKit.dp(context, 8), UiKit.dp(context, 12), UiKit.dp(context, 8))
        background = rowRipple(context, palette,
            if (primary) palette.material3Colors.primary else palette.material3Colors.surfaceContainerLow,
            MilaDesignTokens.Radius.CONTROL, if (primary) null else palette.material3Colors.outlineVariant)
        icon?.let { drawable ->
            setCompoundDrawablesWithIntrinsicBounds(drawable, 0, 0, 0)
            compoundDrawableTintList = ColorStateList.valueOf(if (primary) palette.material3Colors.onPrimary else palette.material3Colors.primary)
            compoundDrawablePadding = UiKit.dp(context, 5)
        }
        contentDescription = label
        isClickable = true
        isFocusable = true
        quiet(this)
        setOnClickListener { onClick() }
    }

    // Primitive compatibility adapters used by the migrated popup renderers.
    private fun dp(context: Context, value: Int): Int = UiKit.dp(context, value)
    private fun shape(color: Int, radiusDp: Float, strokeColor: Int? = null, strokeDp: Int = 1, context: Context): GradientDrawable =
        roundedSurface(context, color, radiusDp, strokeColor, strokeDp)
    private fun gradientShape(colors: IntArray, radiusDp: Float, context: Context, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors.copyOf()).apply {
            cornerRadius = normalizedCornerRadius(context, radiusDp)
            if (strokeColor != null) setStroke(UiKit.dp(context, 1), strokeColor)
        }
    private fun text(context: Context, value: CharSequence, size: Float, color: Int, bold: Boolean = false): TextView =
        UiKit.text(context, value, size, color, bold)
    private fun quiet(view: View) = UiKit.quiet(view)
    private fun quietTree(view: View) = UiKit.quietTree(view)
    private fun contrastingForeground(color: Int): Int = UiKit.contrastingForeground(color)

    @Suppress("DEPRECATION")
    fun applyActivityTransition(activity: Activity) {
        if (MilaDesignSystem.accessibility(activity).animationsEnabled) {
            activity.overridePendingTransition(R.anim.mila_activity_enter, R.anim.mila_activity_exit)
        } else activity.overridePendingTransition(0, 0)
    }

    /**
     * One edge-to-edge inset policy for Android 9 through current Android.
     * Browser surfaces opt into IME insets so the webpage viewport and bottom chrome
     * remain above the keyboard without recreating the WebView or changing its history.
     * Other forms keep the platform's regular resize behaviour.
     */
    fun installWindowInsets(
        root: View,
        baseLeft: Int = 0,
        baseTop: Int = 0,
        baseRight: Int = 0,
        baseBottom: Int = 0,
        includeIme: Boolean = false
    ) {
        fun applyInsets(view: View, insets: WindowInsetsCompat) {
            val barsAndCutout = WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout()
            val stable = insets.getInsetsIgnoringVisibility(barsAndCutout)
            val ime = if (includeIme && insets.isVisible(WindowInsetsCompat.Type.ime())) {
                insets.getInsets(WindowInsetsCompat.Type.ime())
            } else androidx.core.graphics.Insets.NONE
            val bottom = if (includeIme) BrowserChromeLayoutPolicy.bottomInset(stable.bottom, ime.bottom)
                else stable.bottom
            view.setPadding(
                baseLeft + stable.left,
                baseTop + stable.top,
                baseRight + stable.right,
                baseBottom + bottom
            )
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            applyInsets(view, insets)
            insets
        }
        if (includeIme) {
            ViewCompat.setWindowInsetsAnimationCallback(root,
                object : WindowInsetsAnimationCompat.Callback(
                    WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE
                ) {
                    override fun onProgress(
                        insets: WindowInsetsCompat,
                        runningAnimations: MutableList<WindowInsetsAnimationCompat>
                    ): WindowInsetsCompat {
                        applyInsets(root, insets)
                        return insets
                    }

                    override fun onEnd(animation: WindowInsetsAnimationCompat) {
                        ViewCompat.requestApplyInsets(root)
                    }
                }
            )
        } else {
            ViewCompat.setWindowInsetsAnimationCallback(root, null)
        }
        ViewCompat.requestApplyInsets(root)
    }

    fun applyWindow(window: Window, palette: Palette) {
        window.setWindowAnimations(
            if (MilaDesignSystem.accessibility(window.context).animationsEnabled) R.style.MilaWindowAnimations else 0
        )
        // WindowCompat applies the same edge-to-edge flags on Android 9/10/11+;
        // don't overwrite them with a legacy systemUiVisibility assignment.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = !palette.isDark
        controller.isAppearanceLightNavigationBars = !palette.isDark
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
    }

    /**
     * Builds every native dialog from the same shell, title row, bounded body,
     * footer actions, palette, shape and window geometry. Description/message
     * strings are intentionally not rendered: controls keep their labels only.
     */
    fun showMilaDialog(
        context: Context,
        palette: Palette,
        title: String,
        content: View? = null,
        actions: List<MilaDialogAction> = emptyList(),
        maxWidthDp: Int = 460,
        maxHeightFraction: Float = 0.78f,
        cancelable: Boolean = true,
        onCancel: (() -> Unit)? = null
    ): Dialog {
        val dialog = Dialog(context)
        dialog.setCancelable(cancelable)
        dialog.setCanceledOnTouchOutside(cancelable)
        dialog.setOnCancelListener { onCancel?.invoke() }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedSurface(context, palette.material3Colors.surface, RADIUS_DIALOG_DP, palette.material3Colors.outlineVariant, 1)
            setPadding(UiKit.dp(context, MilaDesignTokens.Space.MD), UiKit.dp(context, MilaDesignTokens.Space.SM),
                UiKit.dp(context, MilaDesignTokens.Space.MD), UiKit.dp(context, MilaDesignTokens.Space.MD))
            clipToOutline = true
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, MilaDesignTokens.Space.XS), 0, 0, UiKit.dp(context, MilaDesignTokens.Space.XS))
        }
        header.addView(UiKit.text(context, title, MilaDesignTokens.Type.TITLE, palette.material3Colors.onSurface, true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(UiKit.iconButton(context, R.drawable.ic_close, palette, "Close", 34, palette.material3Colors.surface) {
            dialog.cancel()
        }, LinearLayout.LayoutParams(UiKit.touchTargetDp(context, 40), UiKit.touchTargetDp(context, 40)).apply {
            leftMargin = UiKit.dp(context, MilaDesignTokens.Space.XS)
        })
        root.addView(header, LinearLayout.LayoutParams(-1, UiKit.dp(context, 44)))

        content?.let { supplied ->
            val body = when {
                supplied is ScrollView && supplied.childCount == 1 -> supplied.getChildAt(0).also(supplied::removeView)
                else -> supplied
            }
            val screenHeight = context.resources.displayMetrics.heightPixels
            val maxBodyHeight = (screenHeight * maxHeightFraction.coerceIn(0.35f, 0.88f)).toInt()
                .coerceAtLeast(UiKit.dp(context, 160))
            val scroll = MilaBoundedScrollView(context, maxBodyHeight).apply {
                isFillViewport = false
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                clipToPadding = false
                addView(body, ViewGroup.LayoutParams(-1, -2))
            }
            root.addView(scroll, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = UiKit.dp(context, MilaDesignTokens.Space.XS)
                bottomMargin = if (actions.isNotEmpty()) UiKit.dp(context, MilaDesignTokens.Space.SM) else 0
            })
        }

        if (actions.isNotEmpty()) {
            val footer = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            actions.forEachIndexed { index, action ->
                val foreground = when {
                    action.primary || action.destructive -> UiKit.onAccent(
                        palette.copy(accent = if (action.destructive) palette.material3Colors.error else palette.material3Colors.primary)
                    )
                    else -> palette.material3Colors.onSurface
                }
                val fill = when {
                    action.destructive -> palette.material3Colors.error
                    action.primary -> palette.material3Colors.primary
                    else -> palette.material3Colors.surfaceVariant
                }
                val stroke = if (action.primary || action.destructive) null else palette.material3Colors.outlineVariant
                val button = TextView(context).apply {
                    text = action.label
                    MilaTypographySystem.apply(this, context, MilaDesignTokens.Type.LABEL)
                    gravity = Gravity.CENTER
                    minHeight = UiKit.touchTargetDp(context, 44)
                    setPadding(UiKit.dp(context, MilaDesignTokens.Space.MD), UiKit.dp(context, MilaDesignTokens.Space.SM),
                        UiKit.dp(context, MilaDesignTokens.Space.MD), UiKit.dp(context, MilaDesignTokens.Space.SM))
                    setTextColor(if (action.primary || action.destructive) foreground else if (action.label.equals("Cancel", true) || action.label.equals("Done", true)) palette.material3Colors.onSurfaceVariant else palette.material3Colors.onSurface)
                    background = rowRipple(context, palette, fill, MilaDesignTokens.Radius.CONTROL, stroke)
                    isClickable = true
                    isFocusable = true
                    contentDescription = action.label
                    quiet(this)
                    setOnClickListener {
                        if (action.dismissOnClick) dialog.dismiss()
                        action.onClick(dialog)
                    }
                }
                footer.addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (index > 0) leftMargin = UiKit.dp(context, MilaDesignTokens.Space.XS)
                })
            }
            root.addView(footer, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = UiKit.dp(context, MilaDesignTokens.Space.XS)
            })
        }

        UiKit.quietTree(root)
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.42f)
            setWindowAnimations(if (MilaDesignSystem.accessibility(context).animationsEnabled) R.style.MilaWindowAnimations else 0)
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        dialog.window?.let { window ->
            val width = MilaPopupGeometryPolicy.availableWidth(
                context.resources.displayMetrics.widthPixels, UiKit.dp(context, MilaDesignTokens.Space.LG),
                UiKit.dp(context, maxWidthDp.coerceIn(280, 560))
            )
            window.setLayout(width, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        }
        return dialog
    }

    fun showConfirmDialog(
        context: Context,
        palette: Palette,
        title: String,
        confirmLabel: String,
        onConfirm: (Dialog) -> Unit,
        cancelLabel: String = "Cancel",
        destructive: Boolean = false,
        onCancel: (() -> Unit)? = null,
        maxWidthDp: Int = 420
    ): Dialog = showMilaDialog(
        context, palette, title,
        actions = listOf(
            MilaDialogAction(cancelLabel, dismissOnClick = true),
            MilaDialogAction(confirmLabel, primary = !destructive, destructive = destructive, onClick = onConfirm)
        ),
        maxWidthDp = maxWidthDp,
        onCancel = onCancel
    )

    fun showMenu(
        context: Context,
        anchor: View,
        palette: Palette,
        items: List<UiKit.FloatingMenuItem>,
        widthDp: Int = 248,
        maxHeightDp: Int = 520,
        heading: String? = null
    ): PopupWindow = createFloatingMenu(context, anchor, palette, items, widthDp, maxHeightDp, heading)

    fun showSelection(
        context: Context,
        anchor: View,
        palette: Palette,
        title: String,
        labels: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit,
        maxHeightDp: Int = 460
    ): PopupWindow? {
        if (labels.isEmpty()) return null
        val items = labels.mapIndexed { index, label ->
            UiKit.FloatingMenuItem(
                title = label,
                icon = 0,
                action = { onSelect(index) },
                checked = index == selectedIndex,
                showIcon = false
            )
        }
        return showMenu(context, anchor, palette, items, widthDp = 270,
            maxHeightDp = maxHeightDp, heading = title)
    }

    fun showMultiSelect(
        context: Context,
        anchor: View,
        palette: Palette,
        title: String,
        labels: List<String>,
        initial: BooleanArray,
        onApply: (BooleanArray) -> Unit,
        maxHeightDp: Int = 540,
        toggleLabel: String? = null,
        toggleChecked: Boolean = false,
        onToggleChange: ((Boolean) -> Unit)? = null
    ): PopupWindow? {
        if (labels.isEmpty()) return null
        val checked = BooleanArray(labels.size) { initial.getOrElse(it) { false } }
        var popup: PopupWindow? = null
        val panel = panel(context, palette, title) { popup?.dismiss() }
        if (!toggleLabel.isNullOrBlank() && onToggleChange != null) {
            panel.addView(settingsToggleRow(context, palette, toggleLabel, toggleChecked, onChange = onToggleChange),
                LinearLayout.LayoutParams(-1, -2).apply {
                    leftMargin = UiKit.dp(context, 5)
                    rightMargin = UiKit.dp(context, 5)
                    bottomMargin = UiKit.dp(context, 6)
                })
        }
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val optionViews = ArrayList<LinearLayout>(labels.size)
        fun renderOption(index: Int) {
            val selected = checked[index]
            val row = optionViews[index]
            val mark = row.findViewWithTag<FrameLayout>("mila_multiselect_mark")
            mark.background = roundedSquare(context,
                if (selected) palette.material3Colors.primary else palette.material3Colors.surfaceVariant, 24,
                if (selected) palette.material3Colors.primary else palette.material3Colors.outlineVariant)
            val check = mark.findViewWithTag<ImageView>("mila_multiselect_check")
            check.visibility = if (selected) View.VISIBLE else View.GONE
            check.imageTintList = ColorStateList.valueOf(UiKit.onAccent(palette))
            row.findViewWithTag<TextView>("mila_multiselect_label")?.setTextColor(if (selected) palette.material3Colors.primary else palette.material3Colors.onSurface)
            row.background = rowRipple(context, palette,
                if (selected) palette.material3Colors.primaryContainer else Color.TRANSPARENT, 12f)
            row.contentDescription = "${labels[index]}${if (selected) ", selected" else ""}"
        }
        labels.forEachIndexed { index, label ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = UiKit.touchTargetDp(context, 48)
                setPadding(UiKit.dp(context, 10), UiKit.dp(context, 5), UiKit.dp(context, 10), UiKit.dp(context, 5))
                isClickable = true
                isFocusable = true
                addView(FrameLayout(context).apply {
                    tag = "mila_multiselect_mark"
                    background = roundedSquare(context, palette.material3Colors.surfaceVariant, 24, palette.material3Colors.outlineVariant)
                    addView(systemGlyph(
                        context, R.drawable.ic_check, palette, MilaIconRole.INLINE,
                        palette.material3Colors.onPrimary, "Selected"
                    ).apply {
                        tag = "mila_multiselect_check"
                        visibility = View.GONE
                    }, FrameLayout.LayoutParams(UiKit.dp(context, 14), UiKit.dp(context, 14), Gravity.CENTER))
                }, LinearLayout.LayoutParams(UiKit.dp(context, 24), UiKit.dp(context, 24)).apply {
                    rightMargin = UiKit.dp(context, 12)
                })
                addView(UiKit.text(context, label, 13f, palette.material3Colors.onSurface, true).apply {
                    tag = "mila_multiselect_label"
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, -2, 1f))
                setOnClickListener {
                    checked[index] = !checked[index]
                    renderOption(index)
                }
                UiKit.quiet(this)
            }
            optionViews += row
            rows.addView(row, LinearLayout.LayoutParams(-1, -2))
            renderOption(index)
        }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(rows, ViewGroup.LayoutParams(-1, -2))
        }
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 2), UiKit.dp(context, 9), UiKit.dp(context, 2), 0)
        }
        fun action(label: String, emphasized: Boolean, callback: () -> Unit): TextView = TextView(context).apply {
            text = label
            MilaTypographySystem.apply(this, context, MilaDesignTokens.Type.LABEL)
            gravity = Gravity.CENTER
            minHeight = UiKit.touchTargetDp(context, 42)
            setTextColor(if (emphasized) UiKit.onAccent(palette) else palette.material3Colors.primary)
            background = rowRipple(context, palette,
                if (emphasized) palette.material3Colors.primary else palette.material3Colors.primaryContainer, 14f,
                if (emphasized) palette.material3Colors.primary else palette.material3Colors.outlineVariant)
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 5), UiKit.dp(context, 7), UiKit.dp(context, 5))
            UiKit.quiet(this)
            setOnClickListener { callback() }
        }
        val all = action("All", false) {
            checked.fill(true)
            optionViews.indices.forEach(::renderOption)
        }
        val none = action("None", false) {
            checked.fill(false)
            optionViews.indices.forEach(::renderOption)
        }
        val cancel = action("Cancel", false) { popup?.dismiss() }
        val apply = action("Apply", true) {
            popup?.dismiss()
            onApply(checked.copyOf())
        }
        listOf(all, none, cancel, apply).forEachIndexed { index, view ->
            actions.addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (index < 3) rightMargin = UiKit.dp(context, 5)
            })
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, UiKit.dp(context, 380).coerceAtMost(
            context.resources.displayMetrics.heightPixels - UiKit.dp(context, 230)
        ).coerceAtLeast(UiKit.dp(context, 150))))
        panel.addView(actions, LinearLayout.LayoutParams(-1, -2))
        popup = showPanel(context, anchor, panel, widthDp = 330, maxHeightDp = maxHeightDp)
        return popup
    }

    fun showTogglePanel(
        context: Context,
        anchor: View,
        palette: Palette,
        title: String,
        items: List<ToggleItem>,
        maxHeightDp: Int = 620
    ): PopupWindow? {
        if (items.isEmpty()) return null
        var popup: PopupWindow? = null
        val content = panel(context, palette, title) { popup?.dismiss() }
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var previousGroup: String? = null
        items.forEach { item ->
            if (item.group != previousGroup) {
                rows.addView(TextView(context).apply {
                    text = item.group.uppercase(java.util.Locale.ROOT)
                    MilaTypographySystem.apply(this, context, 9.5f)
                    letterSpacing = 0.08f
                    setTextColor(palette.material3Colors.onSurfaceVariant)
                    includeFontPadding = false
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(UiKit.dp(context, 10), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 4))
                }, LinearLayout.LayoutParams(-1, UiKit.dp(context, 27)))
                previousGroup = item.group
            }
            rows.addView(settingsToggleRow(
                context = context,
                palette = palette,
                title = item.title,
                checked = item.checked,
                description = item.description,
                onChange = item.onChange
            ), LinearLayout.LayoutParams(-1, -2))
        }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(rows, ViewGroup.LayoutParams(-1, -2))
        }
        content.addView(scroll, LinearLayout.LayoutParams(-1, UiKit.dp(context, 510)))
        popup = showPanel(context, anchor, content, widthDp = 350, maxHeightDp = maxHeightDp)
        return popup
    }

    fun showTabSwitcher(
        context: Context,
        palette: Palette,
        tabs: List<BrowserTabItem>,
        totalTabCount: Int,
        maxTabCount: Int,
        groups: List<String>,
        selectedGroup: String?,
        layout: String,
        sort: String,
        recentlyClosedCount: Int,
        showRecentlyClosed: Boolean,
        onSelectGroup: (String?) -> Unit,
        onSelectTab: (String) -> Unit,
        onCloseTab: (String) -> Unit,
        onTabOptions: (String, View, () -> Unit) -> Unit,
        onRecentlyClosed: () -> Unit,
        onChangeLayout: (String) -> Unit,
        onChangeSort: (String) -> Unit,
        onNewTab: () -> Unit,
        tabPreviewHeightDp: Int = 120,
        tabPreviewWidthDp: Int = 168
    ): Dialog {
        lateinit var dialog: Dialog
        val normalizedLayout = BrowserTabSwitcherPolicy.layout(layout)
        val normalizedSort = BrowserTabSwitcherPolicy.sort(sort)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(context, 11), UiKit.dp(context, 7), UiKit.dp(context, 11), UiKit.dp(context, 10))
        }
        val scroller = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = false
            isVerticalScrollBarEnabled = false
        }
        val summary = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 4), UiKit.dp(context, 5), UiKit.dp(context, 4), UiKit.dp(context, 8))
            addView(UiKit.text(context, "Tabs", 16f, palette.material3Colors.onSurface, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(UiKit.text(context, "$totalTabCount / $maxTabCount", 11f, palette.material3Colors.primary, true))
        }
        panel.addView(summary, LinearLayout.LayoutParams(-1, -2))

        if (showRecentlyClosed) {
            val recentlyClosed = TextView(context).apply {
                text = context.getString(R.string.recently_closed_tabs_count, recentlyClosedCount)
                MilaTypographySystem.apply(this, context, 11.5f)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = UiKit.touchTargetDp(context, 36)
                setPadding(UiKit.dp(context, 10), UiKit.dp(context, 5), UiKit.dp(context, 10), UiKit.dp(context, 5))
                setTextColor(if (recentlyClosedCount > 0) palette.material3Colors.primary else palette.material3Colors.onSurfaceVariant)
                background = rowRipple(context, palette, palette.material3Colors.surfaceVariant, 12f, palette.material3Colors.outlineVariant)
                isClickable = true
                isFocusable = true
                contentDescription = "Recently closed tabs, $recentlyClosedCount"
                UiKit.quiet(this)
                setOnClickListener { dialog.dismiss(); onRecentlyClosed() }
            }
            panel.addView(recentlyClosed, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = UiKit.dp(context, 7) })
        }

        // Layout modes are first-class switcher views. On narrow windows Grid falls
        // back to one column; medium/expanded windows use 2–3 balanced cards.
        val modeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, UiKit.dp(context, 1), 0, UiKit.dp(context, 7))
        }
        listOf("grid" to "Grid", "list" to "List", "compact" to "Compact").forEach { (value, label) ->
            val chip = choiceChip(context, palette, label, normalizedLayout == value) {
                dialog.dismiss()
                onChangeLayout(value)
            }
            modeRow.addView(chip, LinearLayout.LayoutParams(0, UiKit.touchTargetDp(context, 34), 1f).apply {
                if (value != "compact") rightMargin = UiKit.dp(context, 5)
            })
        }
        val sortLabels = listOf("Most recent", "Oldest first", "Title", "Website", "Group")
        val sortValues = BrowserTabSwitcherPolicy.sorts
        val sortIndex = sortValues.indexOf(normalizedSort).coerceAtLeast(0)
        lateinit var sortButton: TextView
        sortButton = choiceChip(context, palette, "Sort · ${sortLabels[sortIndex]}", false) {
            showSelection(
                context = context,
                anchor = sortButton,
                palette = palette,
                title = "Sort tabs",
                labels = sortLabels,
                selectedIndex = sortIndex,
                onSelect = { index ->
                    dialog.dismiss()
                    onChangeSort(sortValues[index])
                }
            )
        }
        modeRow.addView(sortButton, LinearLayout.LayoutParams(-2, UiKit.touchTargetDp(context, 34)).apply {
            leftMargin = UiKit.dp(context, 5)
        })
        panel.addView(modeRow, LinearLayout.LayoutParams(-1, -2))

        if (groups.isNotEmpty()) {
            val groupScroll = android.widget.HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                overScrollMode = View.OVER_SCROLL_NEVER
            }
            val strip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            (listOf("All tabs") + groups).forEach { label ->
                val isAll = label == "All tabs"
                val selected = if (isAll) selectedGroup.isNullOrBlank() else selectedGroup == label
                val chip = choiceChip(context, palette, label, selected) {
                    dialog.dismiss()
                    onSelectGroup(if (isAll) null else label)
                }
                strip.addView(chip, LinearLayout.LayoutParams(-2, UiKit.touchTargetDp(context, 32)).apply {
                    rightMargin = UiKit.dp(context, 5)
                })
            }
            groupScroll.addView(strip)
            panel.addView(groupScroll, LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(context, 36)).apply {
                bottomMargin = UiKit.dp(context, 6)
            })
        }

        val availableWidth = (context.resources.configuration.screenWidthDp - 32).coerceAtLeast(240)
        val columns = BrowserTabSwitcherPolicy.columns(normalizedLayout, availableWidth, tabPreviewWidthDp)
        val cards = GridLayout(context).apply {
            columnCount = columns
            useDefaultMargins = false
            alignmentMode = GridLayout.ALIGN_BOUNDS
        }
        tabs.forEachIndexed { tabIndex, item ->
            val gridMode = normalizedLayout == "grid"
            val compactMode = normalizedLayout == "compact"
            val card = LinearLayout(context).apply {
                orientation = if (gridMode) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                gravity = if (gridMode) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
                minimumHeight = UiKit.dp(context, when {
                    gridMode -> tabPreviewHeightDp.coerceIn(76, 180)
                    compactMode -> (tabPreviewHeightDp * 0.48f).toInt().coerceIn(54, 86)
                    else -> (tabPreviewHeightDp * 0.62f).toInt().coerceIn(64, 112)
                })
                setPadding(
                    UiKit.dp(context, if (gridMode) 9 else 8),
                    UiKit.dp(context, if (compactMode) 5 else 8),
                    UiKit.dp(context, if (gridMode) 9 else 7),
                    UiKit.dp(context, if (compactMode) 5 else 8)
                )
                background = rowRipple(context, palette,
                    if (item.isSelected) palette.material3Colors.primaryContainer else palette.material3Colors.surface,
                    if (gridMode) 17f else 14f,
                    if (item.isSelected) palette.material3Colors.primary else palette.material3Colors.outlineVariant)
                isClickable = true
                isFocusable = true
                contentDescription = "${item.title}${if (item.isSelected) ", active tab" else ""}"

                val iconSize = UiKit.dp(context, when {
                    gridMode -> 44
                    compactMode -> 30
                    else -> 36
                })
                val icon = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    imageTintList = null
                    background = roundedSquare(context, Color.TRANSPARENT, if (gridMode) 44 else 36)
                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                    clipToOutline = true
                    setPadding(0, 0, 0, 0)
                    if (item.isHome) {
                        setImageResource(R.drawable.mila_browse_logo)
                    } else {
                        val original = item.favicon?.takeIf { bitmap ->
                            !bitmap.isRecycled && MilaFaviconPolicy.isUsable(bitmap.width, bitmap.height)
                        }
                        if (original != null) {
                            setImageBitmap(original)
                        } else {
                            UiKit.bindSystemGlyph(
                                this, R.drawable.ic_public, palette, MilaIconRole.APP_ARTWORK,
                                palette.material3Colors.onSurfaceVariant, "Website icon loading"
                            )
                            val host = item.host.trim().removePrefix("www.")
                            if (host.isNotBlank() && !host.contains(' ')) {
                                ProfileImageLoader.load(context,
                                    ProfileIconCatalog.faviconUrlForHost(host), this,
                                    placeholderTint = palette.material3Colors.onSurfaceVariant)
                            }
                        }
                    }
                    contentDescription = if (item.isHome) "Mila Browse start page" else "Website icon"
                }

                val labels = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = if (gridMode) Gravity.CENTER else Gravity.CENTER_VERTICAL
                }
                labels.addView(UiKit.text(context, item.title.take(64), if (compactMode) 11.5f else 12.5f,
                    palette.material3Colors.onSurface, true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = if (gridMode) Gravity.CENTER else Gravity.START
                })

                lateinit var menu: ImageView
                menu = UiKit.iconButton(context, R.drawable.ic_more, palette,
                    "Options for ${item.title}", 30, Color.TRANSPARENT) {
                    onTabOptions(item.id, menu) { dialog.dismiss() }
                }.apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 34)) }
                val close = UiKit.iconButton(context, R.drawable.ic_close, palette,
                    "Close ${item.title}", 30, Color.TRANSPARENT) {
                    dialog.dismiss()
                    onCloseTab(item.id)
                }.apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 34)) }

                if (gridMode) {
                    val actions = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                        addView(menu)
                        addView(close)
                    }
                    addView(FrameLayout(context).apply {
                        addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
                        addView(actions, FrameLayout.LayoutParams(-1, UiKit.dp(context, 32), Gravity.TOP or Gravity.END))
                    }, LinearLayout.LayoutParams(-1, UiKit.dp(context, 48)))
                    addView(labels, LinearLayout.LayoutParams(-1, -2).apply {
                        topMargin = UiKit.dp(context, 5)
                    })
                    if (item.isSelected) addView(UiKit.text(context, "ACTIVE", 8.5f, palette.material3Colors.primary, true).apply {
                        gravity = Gravity.CENTER
                        letterSpacing = 0.08f
                        setPadding(0, UiKit.dp(context, 4), 0, 0)
                    })
                } else {
                    addView(icon, LinearLayout.LayoutParams(iconSize, iconSize).apply { rightMargin = UiKit.dp(context, 8) })
                    addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(menu, LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 34)))
                    addView(close, LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 34)))
                    if (item.isSelected) background = rowRipple(context, palette, palette.material3Colors.primaryContainer,
                        if (compactMode) 12f else 14f, palette.material3Colors.primary)
                }

                var swipeDownX = 0f
                setOnTouchListener { view, event ->
                    when (event.actionMasked) {
                        android.view.MotionEvent.ACTION_DOWN -> {
                            swipeDownX = event.rawX
                            true
                        }
                        android.view.MotionEvent.ACTION_UP -> {
                            val delta = event.rawX - swipeDownX
                            if (delta < -UiKit.dp(context, 64).toFloat()) {
                                dialog.dismiss()
                                onCloseTab(item.id)
                            } else view.performClick()
                            true
                        }
                        android.view.MotionEvent.ACTION_CANCEL -> true
                        else -> true
                    }
                }
                setOnClickListener { dialog.dismiss(); onSelectTab(item.id) }
                setOnLongClickListener {
                    onTabOptions(item.id, menu) { dialog.dismiss() }
                    true
                }
                UiKit.quiet(this)
            }
            val rowIndex = tabIndex / columns
            val columnIndex = tabIndex % columns
            cards.addView(card, GridLayout.LayoutParams(
                GridLayout.spec(rowIndex), GridLayout.spec(columnIndex, 1, 1f)
            ).apply {
                width = 0
                height = -2
                setMargins(UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3))
            })
        }
        panel.addView(cards, LinearLayout.LayoutParams(-1, -2))
        scroller.addView(panel)
        dialog = showMilaDialog(
            context = context,
            palette = palette,
            title = "Tabs · $totalTabCount/$maxTabCount",
            content = scroller,
            actions = listOf(
                MilaDialogAction("New tab", primary = true) { onNewTab() },
                MilaDialogAction("Done")
            ),
            maxWidthDp = 520,
            maxHeightFraction = 0.82f
        )
        return dialog
    }

    fun showWallpaperPicker(
        context: Context,
        anchor: View,
        palette: Palette,
        title: String,
        choices: List<WallpaperChoice>,
        selectedId: String,
        loadThumbnail: (String) -> Bitmap?,
        onChoose: (String) -> Unit,
        uploadLabel: String? = null,
        onUpload: (() -> Unit)? = null,
        maxHeightDp: Int = 540
    ): PopupWindow? {
        if (choices.isEmpty()) return null
        var popup: PopupWindow? = null
        val content = panel(context, palette, title) { popup?.dismiss() }
        if (uploadLabel != null && onUpload != null) {
            val upload = TextView(context).apply {
                text = uploadLabel
                MilaTypographySystem.apply(this, context, 13f)
                gravity = Gravity.CENTER
                setTextColor(palette.material3Colors.primary)
                background = roundedSurface(context, palette.material3Colors.primaryContainer, 14f)
                minHeight = UiKit.touchTargetDp(context, 46)
                setPadding(UiKit.dp(context, 14), UiKit.dp(context, 8), UiKit.dp(context, 14), UiKit.dp(context, 8))
                UiKit.quiet(this)
                setOnClickListener {
                    popup?.dismiss()
                    onUpload()
                }
            }
            content.addView(upload, LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = UiKit.dp(context, 10)
                rightMargin = UiKit.dp(context, 10)
                topMargin = UiKit.dp(context, 8)
                bottomMargin = UiKit.dp(context, 5)
            })
        }
        val grid = GridView(context).apply {
            numColumns = 3
            horizontalSpacing = UiKit.dp(context, 8)
            verticalSpacing = UiKit.dp(context, 8)
            columnWidth = UiKit.dp(context, 96)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10))
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            selector = Color.TRANSPARENT.toDrawable()
        }
        grid.adapter = object : BaseAdapter() {
            override fun getCount(): Int = choices.size
            override fun getItem(position: Int): WallpaperChoice = choices[position]
            override fun getItemId(position: Int): Long = choices[position].id.hashCode().toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val choice = choices[position]
                val frame = (convertView as? FrameLayout) ?: FrameLayout(context).apply {
                    background = roundedSurface(context, palette.material3Colors.surfaceContainerHigh, 14f, palette.material3Colors.outlineVariant)
                    clipToOutline = true
                    addView(ImageView(context).apply {
                        tag = "mila_wallpaper_preview"
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }, FrameLayout.LayoutParams(-1, -1))
                    addView(View(context).apply {
                        tag = "mila_wallpaper_shade"
                        setBackgroundColor(0x55000000)
                    }, FrameLayout.LayoutParams(-1, -1))
                    addView(TextView(context).apply {
                        tag = "mila_wallpaper_label"
                        setTextColor(Color.WHITE)
                        MilaTypographySystem.apply(this, context, 10.5f)
                        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                        setPadding(UiKit.dp(context, 4), 0, UiKit.dp(context, 4), UiKit.dp(context, 8))
                        maxLines = 2
                        includeFontPadding = false
                    }, FrameLayout.LayoutParams(-1, -1))
                }
                frame.layoutParams = android.widget.AbsListView.LayoutParams(-1, UiKit.dp(context, 126))
                val image = frame.findViewWithTag<ImageView>("mila_wallpaper_preview")
                val gradient = MilaWallpapers.find(choice.id)
                when {
                    gradient != null -> {
                        image.setImageDrawable(null)
                        image.background = gradientShape(
                            intArrayOf(gradient.start.toColorInt(), gradient.middle.toColorInt(), gradient.end.toColorInt()),
                            14f, context
                        )
                    }
                    choice.id.isBlank() || choice.id == "plain" -> {
                        image.setImageDrawable(null)
                        image.setBackgroundColor(palette.material3Colors.surfaceVariant)
                    }
                    else -> {
                        image.background = null
                        val bitmap = loadThumbnail(choice.id)
                        if (bitmap != null && !bitmap.isRecycled) image.setImageBitmap(bitmap)
                        else {
                            image.setImageDrawable(null)
                            image.setBackgroundColor(palette.material3Colors.surfaceVariant)
                        }
                    }
                }
                val selected = choice.id == selectedId
                frame.findViewWithTag<TextView>("mila_wallpaper_label").text =
                    if (selected) "✓  ${choice.title}" else choice.title
                frame.foreground = if (selected) roundedSurface(context, Color.TRANSPARENT, 14f, palette.material3Colors.primary, 2) else null
                frame.contentDescription = "${choice.title}${if (selected) ", selected" else ""}"
                frame.setOnClickListener {
                    popup?.dismiss()
                    onChoose(choice.id)
                }
                return frame
            }
        }
        content.addView(grid, LinearLayout.LayoutParams(-1, UiKit.dp(context, 350)))
        popup = showPanel(context, anchor, content, widthDp = 348, maxHeightDp = maxHeightDp)
        return popup
    }

    fun showPalette(
        context: Context,
        anchor: View,
        palette: Palette,
        selectedIndex: Int,
        title: String = "Accent colour",
        onSelect: (Int) -> Unit
    ): PopupWindow = createColorPalette(context, anchor, palette, selectedIndex, title, onSelect)

    fun showPanel(
        context: Context,
        anchor: View,
        panel: View,
        widthDp: Int,
        maxHeightDp: Int = 540
    ): PopupWindow = createAnchoredPanel(context, anchor, panel, widthDp, maxHeightDp)

    fun shape(
        context: Context,
        color: Int,
        radiusDp: Float,
        strokeColor: Int? = null,
        strokeWidthDp: Int = 1
    ): GradientDrawable = roundedSurface(context, color, radiusDp, strokeColor, strokeWidthDp)

    /** Shared proportional corner geometry for native shapes and Canvas-drawn artwork. */
    fun roundedCornerRadius(width: Float, height: Float, ratio: Float = ROUNDED_SQUARE_RADIUS_RATIO): Float =
        minOf(width.coerceAtLeast(0f), height.coerceAtLeast(0f)) * ratio.coerceIn(0f, 0.5f)

    fun drawRoundedRect(
        canvas: android.graphics.Canvas,
        rect: android.graphics.RectF,
        paint: android.graphics.Paint,
        ratio: Float = ROUNDED_SQUARE_RADIUS_RATIO
    ) {
        val radius = roundedCornerRadius(rect.width(), rect.height(), ratio)
        canvas.drawRoundRect(rect, radius, radius, paint)
    }

    fun addRoundedRect(
        path: android.graphics.Path,
        rect: android.graphics.RectF,
        direction: android.graphics.Path.Direction = android.graphics.Path.Direction.CW,
        ratio: Float = ROUNDED_SQUARE_RADIUS_RATIO
    ) {
        val radius = roundedCornerRadius(rect.width(), rect.height(), ratio)
        path.addRoundRect(rect, radius, radius, direction)
    }

    fun roundedSquare(
        context: Context,
        color: Int,
        sizeDp: Int,
        strokeColor: Int? = null,
        strokeWidthDp: Int = 1
    ): GradientDrawable = roundedSquareSurface(context, color, sizeDp.toFloat(), strokeColor, strokeWidthDp)

    private fun roundedSquareSurface(
        context: Context,
        color: Int,
        sizeDp: Float,
        strokeColor: Int? = null,
        strokeWidthDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        // Do not clamp small app icons to the generic 8dp card minimum: that changes
        // their corner ratio and was the source of inconsistent small rounded-square glyphs.
        cornerRadius = MilaDesignSystem.dp(context, MilaIconSystem.cornerRadiusDp(sizeDp))
        if (strokeColor != null) setStroke(UiKit.dp(context, strokeWidthDp), strokeColor)
    }

    /**
     * Creates a system vector glyph using the shared icon-family contract.
     * Website favicons, uploaded profile art and wallpaper images must use their
     * dedicated untinted image paths instead of this renderer.
     */
    fun bindSystemGlyph(
        image: ImageView,
        drawableId: Int,
        palette: Palette,
        role: MilaIconRole = MilaIconRole.INLINE,
        tintColor: Int? = null,
        description: String? = null,
        contentPaddingDp: Int = 0
    ) {
        val metrics = MilaIconSystem.metrics(role)
        val resolvedTint = tintColor ?: when (role) {
            MilaIconRole.INLINE -> palette.material3Colors.onSurfaceVariant
            MilaIconRole.CONTROL, MilaIconRole.NAVIGATION -> palette.material3Colors.onSurface
            MilaIconRole.FEATURE -> palette.material3Colors.primary
            MilaIconRole.APP_ARTWORK -> null
        }
        image.setImageResource(drawableId)
        image.imageTintList = resolvedTint?.let(ColorStateList::valueOf)
        image.clearColorFilter()
        image.imageAlpha = 255
        image.contentDescription = description
        image.scaleType = ImageView.ScaleType.CENTER_INSIDE
        image.adjustViewBounds = false
        // Binding an existing ImageView must not alter its parent's measured geometry.
        // The view's LayoutParams own its viewport; role metrics are applied only by
        // systemGlyph() when the engine creates a new icon surface.
        image.setPadding(
            UiKit.dp(image.context, contentPaddingDp), UiKit.dp(image.context, contentPaddingDp),
            UiKit.dp(image.context, contentPaddingDp), UiKit.dp(image.context, contentPaddingDp)
        )
        UiKit.quiet(image)
    }

    fun systemGlyph(
        context: Context,
        drawableId: Int,
        palette: Palette,
        role: MilaIconRole = MilaIconRole.INLINE,
        tintColor: Int? = null,
        description: String? = null
    ): ImageView = ImageView(context).apply {
        bindSystemGlyph(this, drawableId, palette, role, tintColor, description)
        val metrics = MilaIconSystem.metrics(role)
        minimumWidth = UiKit.dp(context, metrics.glyphDp)
        minimumHeight = UiKit.dp(context, metrics.glyphDp)
        background = Color.TRANSPARENT.toDrawable()
    }

    /** One button contract for every top bar, row action and anchored control. */
    fun iconButton(
        context: Context,
        drawableId: Int,
        palette: Palette,
        description: String,
        sizeDp: Int = 42,
        backgroundColor: Int = palette.material3Colors.surfaceVariant,
        action: () -> Unit
    ): ImageView = ImageView(context).apply {
        setImageResource(drawableId)
        imageTintList = ColorStateList.valueOf(palette.material3Colors.onSurface)
        contentDescription = description
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val largeTargets = MilaDesignSystem.accessibility(context).largeTargets
        val metrics = MilaIconSystem.metrics(MilaIconRole.CONTROL)
        val targetSize = MilaUiPolicy.touchTargetSize(sizeDp, largeTargets, metrics.touchTargetDp)
        val inset = ((targetSize - metrics.glyphDp).coerceAtLeast(0) / 2).coerceAtLeast(4)
        setPadding(UiKit.dp(context, inset), UiKit.dp(context, inset), UiKit.dp(context, inset), UiKit.dp(context, inset))
        background = iconControlBackground(context, palette, backgroundColor, targetSize)
        clipToOutline = true
        layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, targetSize), UiKit.dp(context, targetSize))
        isClickable = true
        isFocusable = true
        UiKit.quiet(this)
        setOnClickListener { action() }
    }

    fun iconControlBackground(
        context: Context,
        palette: Palette,
        fillColor: Int,
        sizeDp: Int,
        strokeColor: Int? = null
    ): RippleDrawable = RippleDrawable(
        ColorStateList.valueOf(palette.material3Colors.primaryContainer),
        roundedSquare(context, fillColor, sizeDp, strokeColor),
        roundedSquare(context, Color.WHITE, sizeDp)
    )

    fun iconTile(
        context: Context,
        palette: Palette,
        sizeDp: Int,
        selected: Boolean = false
    ): GradientDrawable = roundedSquare(
        context,
        if (selected) palette.material3Colors.primaryContainer else palette.material3Colors.surfaceVariant,
        sizeDp,
        if (selected) palette.material3Colors.primary else null
    )

    fun profileTileBackground(context: Context, palette: Palette, appsStyle: Boolean = false): GradientDrawable =
        roundedSurface(
            context,
            if (appsStyle) Color.TRANSPARENT else palette.material3Colors.surfaceContainerLow,
            RADIUS_CARD_DP,
            if (appsStyle) null else palette.material3Colors.outlineVariant
        )

    fun profileTileForeground(context: Context, palette: Palette, appsStyle: Boolean = false): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(palette.material3Colors.primaryContainer),
            null,
            roundedSurface(context, Color.WHITE, RADIUS_CARD_DP)
        )

    fun profileTileHighlight(context: Context, palette: Palette): GradientDrawable =
        roundedSurface(context, MilaColorEngine.blend(palette.material3Colors.surfaceContainerLow, palette.material3Colors.primary, 0.24f),
            RADIUS_CARD_DP, palette.material3Colors.primary, 2)

    fun itemPressSelector(context: Context, palette: Palette, radiusDp: Float = MilaDesignTokens.Radius.CARD): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(palette.material3Colors.primaryContainer),
            roundedSurface(context, palette.material3Colors.surfaceContainerLow, radiusDp, palette.material3Colors.primary, 1),
            roundedSurface(context, Color.WHITE, radiusDp)
        )

    fun wallpaperGradient(context: Context, colors: IntArray): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors.copyOf()).apply {
            cornerRadius = 0f // Full-bleed wallpaper, not a UI tile or control.
        }


    fun gradientShape(context: Context, colors: IntArray, radiusDp: Float, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors.copyOf()).apply {
            cornerRadius = normalizedCornerRadius(context, radiusDp)
            if (strokeColor != null) setStroke(UiKit.dp(context, 1), strokeColor)
        }

    fun inputBackground(context: Context, palette: Palette, radiusDp: Float = MilaDesignTokens.Radius.CONTROL): GradientDrawable =
        roundedSurface(context, palette.material3Colors.surfaceVariant, radiusDp)

    fun createColorPalette(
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
        val width = MilaPopupGeometryPolicy.availableWidth(visibleFrame.width(), margin, dp(context, 304))
        val columns = when {
            width >= dp(context, 286) -> 4
            width >= dp(context, 220) -> 3
            else -> 2
        }
        val cellWidth = ((width - dp(context, 20)) / columns).coerceAtLeast(dp(context, 44))
        val swatchSize = (cellWidth - dp(context, 18)).coerceIn(dp(context, 38), dp(context, 48))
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
                    (swatchSize / context.resources.displayMetrics.density * 0.235f).coerceAtLeast(8f),
                    context,
                    if (index == selectedIndex) contrastingForeground(swatchPalette.accent) else null
                )
                clipToOutline = true
            }
            if (index == selectedIndex) {
                swatch.addView(systemGlyph(
                    context, R.drawable.ic_check, swatchPalette, MilaIconRole.INLINE,
                    contrastingForeground(swatchPalette.accent), "Selected accent"
                ), FrameLayout.LayoutParams(dp(context, 10), dp(context, 10), Gravity.TOP or Gravity.END))
            }
            cell.addView(swatch, LinearLayout.LayoutParams(swatchSize, swatchSize).apply {
                bottomMargin = dp(context, 3)
            })
            cell.addView(text(context, name, 10.5f, palette.material3Colors.onSurface, index == selectedIndex).apply {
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
                height = dp(context, 76)
                setMargins(dp(context, 1), dp(context, 1), dp(context, 1), dp(context, 1))
            })
        }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(grid, ViewGroup.LayoutParams(-1, -2))
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 10), dp(context, 9), dp(context, 10), dp(context, 9))
            background = shape(palette.material3Colors.surfaceContainerHigh, 20f, palette.material3Colors.outlineVariant, context = context)
            clipToOutline = true
            addView(text(context, title, 13f, palette.material3Colors.onSurface, true).apply {
                setPadding(dp(context, 2), 0, dp(context, 2), dp(context, 6))
            }, LinearLayout.LayoutParams(-1, -2))
            addView(scroll, LinearLayout.LayoutParams(-1, -2))
        }
        val maximumPanelHeight = MilaPopupGeometryPolicy.availableHeight(
            visibleFrame.height(), margin, dp(context, 500)
        )
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maximumPanelHeight, View.MeasureSpec.AT_MOST)
        )
        popup = PopupWindow(panel, width, panel.measuredHeight.coerceAtMost(maximumPanelHeight).coerceAtLeast(1), true).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            isOutsideTouchable = true
            isClippingEnabled = true
            elevation = dp(context, 14).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            animationStyle = if (MilaDesignSystem.accessibility(context).animationsEnabled) R.style.MilaPopupAnimations else 0
        }
        val anchorLocation = IntArray(2)
        anchor.getLocationOnScreen(anchorLocation)
        val bounds = MilaPopupGeometryPolicy.place(
            visibleFrame.left, visibleFrame.top, visibleFrame.right, visibleFrame.bottom,
            width, panel.measuredHeight, anchorLocation[0], anchorLocation[1], anchor.width,
            anchor.height, margin, dp(context, 6)
        )
        val rootPosition = IntArray(2)
        anchor.rootView.getLocationOnScreen(rootPosition)
        popup.showAtLocation(anchor.rootView, Gravity.TOP or Gravity.START,
            bounds.left - rootPosition[0], bounds.top - rootPosition[1])
        return popup
    }

    fun createAnchoredPanel(
        context: Context,
        anchor: View,
        panel: View,
        widthDp: Int,
        maxHeightDp: Int = 540
    ): PopupWindow {
        val margin = dp(context, 12)
        val visibleFrame = android.graphics.Rect()
        anchor.getWindowVisibleDisplayFrame(visibleFrame)
        if (visibleFrame.width() <= 0 || visibleFrame.height() <= 0) {
            visibleFrame.set(0, 0, context.resources.displayMetrics.widthPixels,
                context.resources.displayMetrics.heightPixels)
        }
        val width = MilaPopupGeometryPolicy.availableWidth(visibleFrame.width(), margin, dp(context, widthDp))
        val maxHeight = MilaPopupGeometryPolicy.availableHeight(visibleFrame.height(), margin, dp(context, maxHeightDp))
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST)
        )
        val height = panel.measuredHeight.coerceAtMost(maxHeight).coerceAtLeast(dp(context, 120))
        val popup = PopupWindow(panel, width, height, true).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            isOutsideTouchable = true
            isClippingEnabled = true
            elevation = dp(context, 16).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            animationStyle = if (MilaDesignSystem.accessibility(context).animationsEnabled) R.style.MilaPopupAnimations else 0
        }
        if (!anchor.isAttachedToWindow) {
            popup.showAtLocation(anchor.rootView, Gravity.CENTER, 0, 0)
            return popup
        }
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        val bounds = MilaPopupGeometryPolicy.place(
            visibleFrame.left, visibleFrame.top, visibleFrame.right, visibleFrame.bottom,
            width, height, location[0], location[1], anchor.width, anchor.height, margin, dp(context, 6)
        )
        val rootLocation = IntArray(2)
        anchor.rootView.getLocationOnScreen(rootLocation)
        popup.showAtLocation(anchor.rootView, Gravity.TOP or Gravity.START,
            bounds.left - rootLocation[0], bounds.top - rootLocation[1])
        return popup
    }

    fun createFloatingMenu(
        context: Context,
        anchor: View,
        palette: Palette,
        items: List<UiKit.FloatingMenuItem>,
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
        val widthPx = MilaPopupGeometryPolicy.availableWidth(
            visibleFrame.width(), margin, dp(context, widthDp.coerceIn(150, 320))
        )
        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 7), dp(context, 6), dp(context, 7), dp(context, 7))
            background = shape(palette.material3Colors.surfaceContainerHigh, MilaDesignTokens.Radius.MENU, palette.material3Colors.outlineVariant, context = context)
            clipToOutline = true
        }
        var headingHeight = 0
        if (!heading.isNullOrBlank()) {
            val title = TextView(context).apply {
                text = heading
                MilaTypographySystem.apply(this, context, 14f)
                setTextColor(palette.material3Colors.onSurface)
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
            val section = item.section?.takeIf(String::isNotBlank)
            if (index > 0 && section != previousSection) {
                list.addView(View(context).apply { setBackgroundColor(palette.material3Colors.outlineVariant) },
                    LinearLayout.LayoutParams(-1, dp(context, 1)).apply {
                        topMargin = dp(context, 5)
                        bottomMargin = dp(context, 5)
                        leftMargin = dp(context, 11)
                        rightMargin = dp(context, 11)
                    })
            }
            if (section != null && section != previousSection) {
                list.addView(TextView(context).apply {
                    text = section.uppercase(java.util.Locale.ROOT)
                    MilaTypographySystem.apply(this, context, 9.5f)
                    letterSpacing = 0.08f
                    setTextColor(palette.material3Colors.onSurfaceVariant)
                    includeFontPadding = false
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 12), dp(context, 7), dp(context, 8), dp(context, 3))
                }, LinearLayout.LayoutParams(-1, dp(context, 25)))
            }
            previousSection = section
            val tint = when {
                item.destructive -> palette.material3Colors.error
                item.checked -> palette.material3Colors.primary
                else -> palette.material3Colors.onSurface
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = UiKit.touchTargetDp(context, MilaDesignTokens.Size.MENU_ROW_HEIGHT)
                setPadding(dp(context, 9), dp(context, 4), dp(context, 9), dp(context, 4))
                background = RippleDrawable(
                    ColorStateList.valueOf(palette.material3Colors.primaryContainer),
                    Color.TRANSPARENT.toDrawable(),
                    shape(Color.WHITE, 13f, null, context = context)
                )
                isClickable = true
                isFocusable = true
                contentDescription = item.title
            }
            if (item.showIcon) {
                val iconTile = FrameLayout(context).apply {
                    background = iconTile(context, palette, 26, selected = item.checked)
                    addView(systemGlyph(
                        context, item.icon, palette, MilaIconRole.INLINE,
                        if (item.destructive) palette.material3Colors.error
                        else if (item.checked) palette.material3Colors.primary
                        else palette.material3Colors.onSurfaceVariant,
                        item.title
                    ), FrameLayout.LayoutParams(dp(context, 16), dp(context, 16), Gravity.CENTER))
                }
                row.addView(iconTile, LinearLayout.LayoutParams(dp(context, 26), dp(context, 26)).apply {
                    rightMargin = dp(context, 8)
                })
            }
            val label = TextView(context).apply {
                text = item.title
                MilaTypographySystem.apply(this, context, MilaDesignTokens.Type.MENU_ITEM)
                setTextColor(tint)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
            }
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            if (item.checked) {
                row.addView(systemGlyph(
                    context, R.drawable.ic_check, palette, MilaIconRole.INLINE,
                    palette.material3Colors.primary, "Selected"
                ), LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)).apply {
                    leftMargin = dp(context, 8)
                })
            }
            list.addView(row, LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(context, MilaDesignTokens.Size.MENU_ROW_HEIGHT)))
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
        val maxScreenHeight = MilaPopupGeometryPolicy.availableHeight(
            visibleFrame.height(), margin, dp(context, maxHeightDp)
        )
        val maximumHeight = maxScreenHeight
        val desiredHeight = fullHeight.coerceAtMost(maximumHeight)
        val scrollHeight = (desiredHeight - headingHeight - dp(context, 13)).coerceAtLeast(1)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, scrollHeight))
        outer.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(desiredHeight, View.MeasureSpec.AT_MOST)
        )
        val popupHeight = outer.measuredHeight.coerceAtMost(maxScreenHeight).coerceAtLeast(1)
        val popup = PopupWindow(outer, widthPx, popupHeight, true).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            isOutsideTouchable = true
            isClippingEnabled = true
            elevation = dp(context, 14).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            animationStyle = if (MilaDesignSystem.accessibility(context).animationsEnabled) R.style.MilaPopupAnimations else 0
        }
        popupHolder[0] = popup
        if (!anchor.isAttachedToWindow) {
            popup.showAtLocation(anchor.rootView, Gravity.CENTER, 0, 0)
            return popup
        }
        val anchorLocation = IntArray(2)
        anchor.getLocationOnScreen(anchorLocation)
        val bounds = MilaPopupGeometryPolicy.place(
            visibleFrame.left, visibleFrame.top, visibleFrame.right, visibleFrame.bottom,
            widthPx, popupHeight, anchorLocation[0], anchorLocation[1], anchor.width, anchor.height,
            margin, dp(context, 6)
        )
        val rootPosition = IntArray(2)
        anchor.rootView.getLocationOnScreen(rootPosition)
        popup.showAtLocation(anchor.rootView, Gravity.TOP or Gravity.START,
            bounds.left - rootPosition[0], bounds.top - rootPosition[1])
        return popup
    }

    fun showInputSuggestions(context: Context, anchor: View, panel: View): PopupWindow {
        UiKit.quietTree(panel)
        val popup = PopupWindow(panel, anchor.width.coerceAtLeast(UiKit.dp(context, 220)), -2, false).apply {
            isOutsideTouchable = true
            isFocusable = false
            setBackgroundDrawable(shape(context, Color.TRANSPARENT, 17f))
            elevation = UiKit.dp(context, 8).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            animationStyle = 0
        }
        popup.showAsDropDown(anchor, 0, UiKit.dp(context, 4))
        return popup
    }

    fun surfaceBackground(context: Context, palette: Palette, radiusDp: Float = MilaDesignTokens.Radius.CARD): GradientDrawable =
        roundedSurface(context, palette.material3Colors.surfaceContainer, radiusDp, palette.material3Colors.outlineVariant, 1)

    fun selectedBackground(context: Context, palette: Palette, radiusDp: Float = MilaDesignTokens.Radius.CONTROL): GradientDrawable =
        roundedSurface(context, palette.material3Colors.primaryContainer, radiusDp)

    fun popupBackground(context: Context, palette: Palette): GradientDrawable =
        roundedSurface(context, palette.material3Colors.surfaceContainerHigh, MilaDesignTokens.Radius.MENU, palette.material3Colors.outlineVariant)

    fun rowRipple(context: Context, palette: Palette, fill: Int = Color.TRANSPARENT, radiusDp: Float = MilaDesignTokens.Radius.ROW, strokeColor: Int? = null): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(palette.material3Colors.primaryContainer),
            roundedSurface(context, fill, radiusDp, strokeColor),
            roundedSurface(context, Color.WHITE, radiusDp)
        )

    private fun panel(context: Context, palette: Palette, title: String, close: () -> Unit): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 10))
        background = popupBackground(context, palette)
        clipToOutline = true
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 8), UiKit.dp(context, 2), UiKit.dp(context, 2), UiKit.dp(context, 5))
            addView(UiKit.text(context, title, 14f, palette.material3Colors.onSurface, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(UiKit.iconButton(context, R.drawable.ic_close, palette, "Close", 34, action = close))
        }, LinearLayout.LayoutParams(-1, UiKit.dp(context, 40)))
    }

    private fun normalizedCornerRadius(context: Context, radiusDp: Float): Float {
        if (radiusDp <= 0f) return 0f
        val roundedDp = radiusDp.coerceAtLeast(8f)
        return MilaDesignSystem.dp(context, roundedDp)
    }

    private fun roundedSurface(
        context: Context,
        color: Int,
        radiusDp: Float,
        stroke: Int? = null,
        strokeWidthDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = normalizedCornerRadius(context, radiusDp)
        if (stroke != null) setStroke(UiKit.dp(context, strokeWidthDp), stroke)
    }
}
