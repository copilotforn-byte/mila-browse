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
        track.background = MilaSurfaceEngine.shape(context, trackFill, 18f, trackStroke)
        thumb.background = MilaSurfaceEngine.shape(
            context,
            if (isChecked) UiKit.onAccent(palette) else palette.elevated,
            20f,
            if (isChecked) null else palette.outline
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
    ): LinearLayout = MilaSurfaceEngine.screenHeader(
        context, palette, title, onBack,
        actions.map { MilaSurfaceEngine.HeaderAction(it.icon, it.description, it.action) }
    )

    fun sectionTitle(context: Context, palette: Palette, title: String): TextView =
        MilaSurfaceEngine.sectionTitle(context, palette, title)

    fun card(
        context: Context,
        palette: Palette,
        radiusDp: Float = 16f,
        horizontalPaddingDp: Int = 12,
        content: LinearLayout.() -> Unit
    ): LinearLayout = MilaSurfaceEngine.card(context, palette, radiusDp, horizontalPaddingDp, content)

    fun divider(context: Context, palette: Palette, insetDp: Int = 2): View =
        MilaSurfaceEngine.divider(context, palette, insetDp)

    fun settingsRow(
        context: Context,
        palette: Palette,
        title: String,
        value: String = "",
        onClick: (View) -> Unit
    ): LinearLayout = MilaSurfaceEngine.settingsRow(context, palette, title, value, onClick)

    fun switchControl(
        context: Context,
        palette: Palette,
        title: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit
    ): MilaSwitch = MilaSurfaceEngine.switchControl(context, palette, title, checked, onChange)

    fun settingsToggleRow(
        context: Context,
        palette: Palette,
        title: String,
        checked: Boolean,
        subtitle: String = "",
        trailingAction: HeaderAction? = null,
        onChange: (Boolean) -> Unit
    ): LinearLayout = MilaSurfaceEngine.settingsToggleRow(
        context, palette, title, checked,
        trailingAction?.let { MilaSurfaceEngine.HeaderAction(it.icon, it.description, it.action) },
        onChange
    )

    fun primaryAction(
        context: Context,
        palette: Palette,
        title: String,
        icon: Int,
        onClick: () -> Unit
    ): LinearLayout = MilaSurfaceEngine.primaryAction(context, palette, title, icon, onClick)

    fun choiceChip(
        context: Context,
        palette: Palette,
        label: String,
        selected: Boolean,
        onClick: () -> Unit
    ): TextView = MilaSurfaceEngine.choiceChip(context, palette, label, selected, onClick)

    fun applyChoiceChipStyle(view: TextView, context: Context, palette: Palette, selected: Boolean) =
        MilaSurfaceEngine.applyChoiceChipStyle(view, context, palette, selected)

    fun searchField(context: Context, palette: Palette, hint: String): EditText =
        MilaSurfaceEngine.searchField(context, palette, hint)

    fun editorField(
        context: Context,
        palette: Palette,
        hint: String,
        value: String = "",
        multiline: Boolean = false,
        minLines: Int = 1,
        maxLines: Int = if (multiline) 6 else 1,
        monospace: Boolean = false
    ): EditText = MilaSurfaceEngine.editorField(context, palette, hint, value, multiline, minLines, maxLines, monospace)

    fun actionButton(
        context: Context,
        palette: Palette,
        label: String,
        primary: Boolean,
        icon: Int? = null,
        onClick: () -> Unit
    ): TextView = MilaSurfaceEngine.actionButton(context, palette, label, primary, icon, onClick)

    fun emptyState(context: Context, palette: Palette, iconRes: Int, title: String, detail: String): LinearLayout =
        MilaSurfaceEngine.emptyState(context, palette, iconRes, title, detail)
}
