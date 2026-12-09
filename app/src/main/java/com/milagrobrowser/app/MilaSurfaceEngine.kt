package com.milagrobrowser.app

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.PopupWindow

/**
 * Single native surface system. All screens route dialogs, selectable menus,
 * colour selectors and anchored panels through the same palette and geometry.
 */
internal object MilaSurfaceEngine {
    fun showDialog(
        dialog: AlertDialog,
        palette: Palette,
        context: Context = dialog.context,
        maxWidthDp: Int = 460
    ): AlertDialog {
        if (!dialog.isShowing) dialog.show()
        UiKit.styleDialog(dialog, palette, context, maxWidthDp)
        return dialog
    }

    fun showMenu(
        context: Context,
        anchor: View,
        palette: Palette,
        items: List<UiKit.FloatingMenuItem>,
        widthDp: Int = 248,
        maxHeightDp: Int = 520,
        heading: String? = null
    ): PopupWindow = UiKit.showFloatingMenu(
        context, anchor, palette, items, widthDp, maxHeightDp, heading
    )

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

    fun showPalette(
        context: Context,
        anchor: View,
        palette: Palette,
        selectedIndex: Int,
        title: String = "Accent colour",
        onSelect: (Int) -> Unit
    ): PopupWindow = UiKit.showColorPalette(context, anchor, palette, selectedIndex, title, onSelect)

    fun showPanel(
        context: Context,
        anchor: View,
        panel: View,
        widthDp: Int,
        maxHeightDp: Int = 540
    ): PopupWindow = UiKit.showAnchoredPanel(context, anchor, panel, widthDp, maxHeightDp)
}
