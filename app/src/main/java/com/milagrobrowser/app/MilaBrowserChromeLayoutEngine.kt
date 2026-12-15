package com.milagrobrowser.app

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.EditText
import com.milagrobrowser.core.BrowserToolbarEngine
import androidx.core.graphics.drawable.toDrawable

/** The browser's responsive screen skeleton, excluding tab state and WebView ownership. */
internal data class MilaBrowserChromeLayout(
    val root: LinearLayout,
    val shell: FrameLayout,
    val desktopTabsHost: LinearLayout?,
    val progress: ProgressBar,
    val webContainer: FrameLayout
)

/**
 * Owns address-toolbar composition, navigation docks, desktop tab-strip host,
 * progress rail, WebView viewport and initial loading shell in one renderer.
 * Click behavior remains supplied by BrowserActivity-owned views and callbacks.
 */
internal object MilaBrowserChromeLayoutEngine {
    fun build(
        activity: Activity,
        palette: Palette,
        adaptiveLayoutSpec: BrowserLayoutSpec,
        toolbarPlan: BrowserToolbarEngine.Plan,
        profileMark: ImageView,
        address: EditText,
        tabsButton: ImageView,
        navigationButtons: Map<String, ImageView>,
        moreButton: ImageView,
        loadingOverlay: View?,
        toolbarStyle: String = "pill",
        toolbarHeightDp: Int = 48,
        toolbarButtonSizeDp: Int = 34,
        toolbarRadiusDp: Int = 28
    ): MilaBrowserChromeLayout {
        fun dp(value: Int): Int = UiKit.dp(activity, value)
        val colors = palette.material3Colors
        val root = UiKit.screenRoot(activity, palette)
        val toolbarButtonSize = dp(toolbarButtonSizeDp.coerceIn(24, 42))
        val toolbarHeight = dp(toolbarHeightDp.coerceIn(42, 64))
        val toolbarRadius = toolbarRadiusDp.coerceIn(12, 40).toFloat()
        val moreAtBottom = toolbarPlan.moreAtBottom

        fun barButton(button: ImageView): View {
            button.background = when {
                button === tabsButton -> Color.TRANSPARENT.toDrawable()
                button.contentDescription == "Home" -> UiKit.shape(colors.primaryContainer, 18f, context = activity)
                else -> UiKit.shape(colors.surfaceContainerHigh, 18f, context = activity)
            }
            val inset = dp(if (toolbarPlan.mode == "top") 3 else 8)
            button.setPadding(inset, inset, inset, inset)
            button.scaleType = ImageView.ScaleType.FIT_CENTER
            return button
        }

        val topRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val narrowTop = toolbarPlan.mode == "top" &&
                MilaAdaptiveLayoutPolicy.isNarrowBrowser(activity.resources.configuration.screenWidthDp)
            val horizontalPadding = dp(if (narrowTop) 7 else 10)
            setPadding(horizontalPadding, dp(4), horizontalPadding, dp(4))
            background = when (toolbarStyle) {
                "flat" -> Color.TRANSPARENT.toDrawable()
                "raised" -> UiKit.shape(colors.surfaceContainerHigh, toolbarRadius, colors.outlineVariant, context = activity)
                else -> UiKit.shape(colors.surfaceContainer, toolbarRadius, colors.outlineVariant, context = activity)
            }
            clipToOutline = toolbarStyle != "flat"
            elevation = dp(if (toolbarStyle == "raised") 2 else 0).toFloat()
            // Home is deliberately first and visually emphasized; the profile mark
            // remains available for task/dashboard navigation without hiding Home.
            if ("home" in toolbarPlan.topButtons) {
                addView(barButton(navigationButtons.getValue("home")),
                    LinearLayout.LayoutParams(toolbarButtonSize, toolbarButtonSize).apply { rightMargin = dp(4) })
            }
            addView(profileMark, LinearLayout.LayoutParams(toolbarButtonSize, toolbarButtonSize).apply {
                rightMargin = dp(4)
            })
            toolbarPlan.topButtons.filter { it == "back" || it == "forward" }.forEach { key ->
                addView(barButton(navigationButtons.getValue(key)),
                    LinearLayout.LayoutParams(toolbarButtonSize, toolbarButtonSize).apply { rightMargin = dp(2) })
            }
            addView(address, LinearLayout.LayoutParams(0, (toolbarHeight - dp(8)).coerceAtLeast(dp(36)), 1f).apply {
                leftMargin = dp(2)
                rightMargin = dp(4)
                width = 0
            })
            toolbarPlan.topButtons.filter { it == "tabs" || it == "new_tab" }.forEach { key ->
                addView(barButton(navigationButtons.getValue(key)),
                    LinearLayout.LayoutParams(toolbarButtonSize, toolbarButtonSize).apply { leftMargin = dp(2) })
            }
            if (!moreAtBottom) {
                addView(barButton(moreButton),
                    LinearLayout.LayoutParams(toolbarButtonSize, toolbarButtonSize).apply { leftMargin = dp(2) })
            }
        }

        fun buildToolbarDock(items: List<View>): LinearLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(3), dp(5), dp(3))
            background = UiKit.shape(colors.surface, 16f, colors.outlineVariant, context = activity)
            items.forEach { item ->
                if (item is ImageView) barButton(item)
                addView(item, LinearLayout.LayoutParams(0, UiKit.touchTargetDp(activity, 42, 44), 1f).apply {
                    leftMargin = dp(2)
                    rightMargin = dp(2)
                })
            }
        }

        // Navigation dock placement and More-button placement are independent.
        val navigationDockItems = toolbarPlan.bottomButtons.mapNotNull(navigationButtons::get)
        val topButtonBar = if (toolbarPlan.dockAtTop && navigationDockItems.isNotEmpty())
            buildToolbarDock(navigationDockItems) else null
        val bottomToolbarItems =
            (if (toolbarPlan.dockAtTop) emptyList() else navigationDockItems) +
                if (moreAtBottom) listOf(moreButton) else emptyList()
        val bottomButtonBar = if (bottomToolbarItems.isNotEmpty()) buildToolbarDock(bottomToolbarItems) else null

        root.addView(topRow, LinearLayout.LayoutParams(-1, toolbarHeight).apply {
            leftMargin = dp(10)
            rightMargin = dp(10)
            topMargin = dp(5)
            bottomMargin = dp(3)
        })
        topButtonBar?.let { dock ->
            root.addView(dock, LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(activity, 50)).apply {
                leftMargin = dp(8); rightMargin = dp(8); topMargin = dp(2); bottomMargin = dp(3)
            })
        }

        val desktopTabsHost = if (adaptiveLayoutSpec.showHorizontalTabStrip) {
            val host = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(7), dp(3), dp(7), dp(3))
            }
            val scroller = HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                clipToPadding = false
                addView(host, android.view.ViewGroup.LayoutParams(-2, -1))
            }
            root.addView(scroller, LinearLayout.LayoutParams(-1, dp(46)))
            host
        } else null

        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            isIndeterminate = false
            visibility = View.GONE
            progressTintList = android.content.res.ColorStateList.valueOf(colors.primary)
        }
        root.addView(progress, LinearLayout.LayoutParams(-1, dp(2)))
        val webContainer = FrameLayout(activity).apply { setBackgroundColor(colors.background) }
        root.addView(webContainer, LinearLayout.LayoutParams(-1, 0, 1f))
        bottomButtonBar?.let { dock ->
            root.addView(dock, LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(activity, 50)).apply {
                leftMargin = dp(8); rightMargin = dp(8); topMargin = dp(4); bottomMargin = dp(5)
            })
        }

        // The first-document placeholder belongs to the webpage viewport, not the
        // whole browser window. Hiding the root until WebView's first commit kept the
        // toolbar and profile identity invisible while slow first-party/remote pages
        // initialized, and made a new profile look as if its Activity had not opened.
        val shell = FrameLayout(activity).apply {
            setBackgroundColor(colors.background)
        }
        shell.addView(root, FrameLayout.LayoutParams(-1, -1))
        loadingOverlay?.let { overlay ->
            webContainer.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        }

        return MilaBrowserChromeLayout(root, shell, desktopTabsHost, progress, webContainer)
    }
}
