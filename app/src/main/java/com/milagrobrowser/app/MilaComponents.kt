package com.milagrobrowser.app

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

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
        radiusDp: Float = MilaDesignTokens.Radius.CARD,
        horizontalPaddingDp: Int = MilaDesignTokens.Space.MD,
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
        context = context,
        palette = palette,
        title = title,
        checked = checked,
        description = subtitle,
        trailingAction = trailingAction?.let { MilaSurfaceEngine.HeaderAction(it.icon, it.description, it.action) },
        onChange = onChange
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
