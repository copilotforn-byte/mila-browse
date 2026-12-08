package com.milagrobrowser.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.view.accessibility.AccessibilityNodeInfo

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
        minimumWidth = UiKit.dp(context, 56)
        minimumHeight = UiKit.touchTargetDp(context, 48)
        isClickable = true
        isFocusable = true
        clipChildren = false
        clipToPadding = false
        addView(track, LayoutParams(UiKit.dp(context, 50), UiKit.dp(context, 28), Gravity.CENTER))
        addView(thumb, LayoutParams(UiKit.dp(context, 20), UiKit.dp(context, 20), Gravity.START or Gravity.CENTER_VERTICAL))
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
        val trackFill = if (isChecked) palette.accent else palette.field
        val trackStroke = if (isChecked) palette.accent else palette.outline
        track.background = UiKit.shape(trackFill, 18f, trackStroke, context = context)
        thumb.background = UiKit.shape(
            if (isChecked) UiKit.onAccent(palette) else palette.elevated,
            20f,
            if (isChecked) null else palette.outline,
            context = context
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

/** Shared compact components used by every native Mila screen. */
internal object MilaComponents {

    data class HeaderAction(val icon: Int, val description: String, val action: () -> Unit)

    fun screenHeader(
        context: Context,
        palette: Palette,
        title: String,
        subtitle: String = "",
        onBack: () -> Unit,
        actions: List<HeaderAction> = emptyList()
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val backSize = UiKit.touchTargetDp(context, 40)
        addView(UiKit.iconButton(context, R.drawable.ic_back, palette, "Back", 40, palette.surface, onBack),
            LinearLayout.LayoutParams(backSize, backSize).apply {
                rightMargin = UiKit.dp(context, 8)
            })
        val heading = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiKit.text(context, title, 18f, palette.text, true).apply {
                tag = "screen_header_title"
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(UiKit.text(context, subtitle, 10.5f, palette.muted).apply {
                tag = "screen_header_subtitle"
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
        addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        actions.forEach { item ->
            val touchSize = UiKit.touchTargetDp(context, 40)
            addView(UiKit.iconButton(context, item.icon, palette, item.description, 40, palette.surface, item.action),
                LinearLayout.LayoutParams(touchSize, touchSize).apply {
                    leftMargin = UiKit.dp(context, 5)
                })
        }
        UiKit.quiet(this)
    }

    fun sectionTitle(context: Context, palette: Palette, title: String): TextView =
        UiKit.text(context, title, 12.5f, palette.muted, true).apply {
            setPadding(UiKit.dp(context, 2), UiKit.dp(context, 13), UiKit.dp(context, 2), UiKit.dp(context, 6))
        }

    fun card(
        context: Context,
        palette: Palette,
        radiusDp: Float = 16f,
        horizontalPaddingDp: Int = 12,
        content: LinearLayout.() -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = UiKit.surfaceBackground(context, palette, radiusDp)
        setPadding(UiKit.dp(context, horizontalPaddingDp), UiKit.dp(context, 1),
            UiKit.dp(context, horizontalPaddingDp), UiKit.dp(context, 1))
        clipToOutline = true
        content()
    }

    fun divider(context: Context, palette: Palette, insetDp: Int = 2): View =
        View(context).apply {
            setBackgroundColor(UiKit.dividerColor(palette))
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
        minimumHeight = UiKit.dp(context, 54)
        setPadding(UiKit.dp(context, 2), UiKit.dp(context, 8), UiKit.dp(context, 2), UiKit.dp(context, 8))
        isClickable = true
        isFocusable = true
        background = UiKit.rippleBackground(context, palette, Color.TRANSPARENT, 12f)
        addView(UiKit.text(context, title, 14f, palette.text),
            LinearLayout.LayoutParams(0, -2, 1f))
        if (value.isNotBlank()) {
            addView(UiKit.text(context, value, 12f, palette.muted).apply {
                maxWidth = UiKit.dp(context, 132)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }, LinearLayout.LayoutParams(-2, -2))
        }
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_chevron_right)
            imageTintList = ColorStateList.valueOf(palette.muted)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(UiKit.dp(context, 5), UiKit.dp(context, 5), 0, UiKit.dp(context, 5))
            contentDescription = "Open $title"
        }, LinearLayout.LayoutParams(UiKit.dp(context, 20), UiKit.dp(context, 20)))
        UiKit.quiet(this)
        setOnClickListener { onClick(this) }
    }

    /** Shared custom switch used in settings, permissions and quick controls. */
    fun switchControl(
        context: Context,
        palette: Palette,
        title: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit
    ): MilaSwitch = MilaSwitch(context, palette, title, checked, onChange)

    fun settingsToggleRow(
        context: Context,
        palette: Palette,
        title: String,
        checked: Boolean,
        subtitle: String = "",
        trailingAction: HeaderAction? = null,
        onChange: (Boolean) -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = UiKit.touchTargetDp(context, if (subtitle.isBlank()) 54 else 64)
        setPadding(UiKit.dp(context, 10), UiKit.dp(context, 5), UiKit.dp(context, 7), UiKit.dp(context, 5))
        background = UiKit.rippleBackground(context, palette, Color.TRANSPARENT, 13f)
        isClickable = true
        isFocusable = true

        val labels = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiKit.text(context, title, 13.5f, palette.text, true).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            if (subtitle.isNotBlank()) {
                addView(UiKit.text(context, subtitle, 11f, palette.muted).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, UiKit.dp(context, 3), 0, 0)
                })
            }
        }
        addView(labels, LinearLayout.LayoutParams(0, -2, 1f).apply {
            rightMargin = UiKit.dp(context, 8)
        })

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
        UiKit.quiet(this)
    }

    fun primaryAction(
        context: Context,
        palette: Palette,
        title: String,
        icon: Int,
        onClick: () -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        minimumHeight = UiKit.dp(context, 42)
        setPadding(UiKit.dp(context, 12), 0, UiKit.dp(context, 13), 0)
        background = UiKit.rippleBackground(context, palette, palette.accent, 14f)
        val foreground = UiKit.onAccent(palette)
        addView(ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(foreground)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(UiKit.dp(context, 17), UiKit.dp(context, 17)).apply {
            rightMargin = UiKit.dp(context, 5)
        })
        addView(UiKit.text(context, title, 12f, foreground, true))
        contentDescription = title
        isClickable = true
        isFocusable = true
        UiKit.quiet(this)
        setOnClickListener { onClick() }
    }

    fun choiceChip(
        context: Context,
        palette: Palette,
        label: String,
        selected: Boolean,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        textSize = 12f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        minHeight = UiKit.touchTargetDp(context, 36)
        setPadding(UiKit.dp(context, 13), UiKit.dp(context, 6), UiKit.dp(context, 13), UiKit.dp(context, 6))
        applyChoiceChipStyle(this, context, palette, selected)
        contentDescription = "$label${if (selected) ", selected" else ""}"
        isClickable = true
        isFocusable = true
        UiKit.quiet(this)
        setOnClickListener { onClick() }
    }

    fun applyChoiceChipStyle(view: TextView, context: Context, palette: Palette, selected: Boolean) {
        val fill = if (selected) palette.accentSoft else palette.surface
        val stroke = if (selected) palette.accent else palette.outline
        view.background = UiKit.rippleBackground(context, palette, fill, 20f, stroke)
        view.setTextColor(if (selected) palette.accent else palette.muted)
        view.contentDescription = "${view.text}${if (selected) ", selected" else ""}"
    }

    fun searchField(context: Context, palette: Palette, hint: String): EditText =
        editorField(context, palette, hint).apply {
            isSingleLine = true
            setPadding(UiKit.dp(context, 14), 0, UiKit.dp(context, 14), 0)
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
        textSize = if (multiline) 13f else 14f
        setTextColor(palette.text)
        setHintTextColor(palette.muted)
        setPadding(UiKit.dp(context, 13), UiKit.dp(context, if (multiline) 10 else 8),
            UiKit.dp(context, 13), UiKit.dp(context, if (multiline) 10 else 8))
        background = UiKit.inputBackground(context, palette, 14f)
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
        } else {
            isSingleLine = true
        }
        if (monospace) typeface = Typeface.MONOSPACE
        UiKit.quiet(this)
    }

    fun actionButton(
        context: Context,
        palette: Palette,
        label: String,
        primary: Boolean,
        icon: Int? = null,
        onClick: () -> Unit
    ): TextView = UiKit.text(context, label, 12.5f,
        if (primary) UiKit.onAccent(palette) else palette.text, true).apply {
        gravity = Gravity.CENTER
        minHeight = UiKit.touchTargetDp(context, 42)
        setPadding(UiKit.dp(context, 12), UiKit.dp(context, 8), UiKit.dp(context, 12), UiKit.dp(context, 8))
        background = UiKit.rippleBackground(
            context, palette,
            if (primary) palette.accent else palette.surface,
            14f,
            if (primary) null else palette.outline
        )
        icon?.let { drawable ->
            setCompoundDrawablesWithIntrinsicBounds(drawable, 0, 0, 0)
            compoundDrawableTintList = ColorStateList.valueOf(if (primary) UiKit.onAccent(palette) else palette.accent)
            compoundDrawablePadding = UiKit.dp(context, 5)
        }
        contentDescription = label
        isClickable = true
        isFocusable = true
        UiKit.quiet(this)
        setOnClickListener { onClick() }
    }

    fun emptyState(
        context: Context,
        palette: Palette,
        iconRes: Int,
        title: String,
        detail: String
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(UiKit.dp(context, 24), UiKit.dp(context, 36),
            UiKit.dp(context, 24), UiKit.dp(context, 28))
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(palette.accent)
            background = UiKit.shape(palette.accentSoft, 22f, null, context = context)
            setPadding(UiKit.dp(context, 16), UiKit.dp(context, 16),
                UiKit.dp(context, 16), UiKit.dp(context, 16))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        addView(icon, LinearLayout.LayoutParams(UiKit.dp(context, 52), UiKit.dp(context, 52)).apply {
            bottomMargin = UiKit.dp(context, 12)
        })
        addView(UiKit.text(context, title, 15f, palette.text, true).apply { gravity = Gravity.CENTER })
        addView(UiKit.text(context, detail, 12f, palette.muted).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(context, 6), 0, 0)
            maxLines = 2
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        })
        UiKit.quietTree(this)
    }
}

