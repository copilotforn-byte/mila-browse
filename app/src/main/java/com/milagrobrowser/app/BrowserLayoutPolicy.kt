package com.milagrobrowser.app

/** Android window classes are intentionally independent of Compose or a particular UI toolkit. */
enum class BrowserWindowClass { COMPACT, MEDIUM, EXPANDED }

data class BrowserLayoutSpec(
    val windowClass: BrowserWindowClass,
    val showHorizontalTabStrip: Boolean,
    val desktopInputMode: Boolean,
    val profileGridColumns: Int,
    val maximumContentWidthDp: Int,
    val compactControls: Boolean
)

internal object BrowserLayoutPolicy {
    fun resolve(widthDp: Int, heightDp: Int, hasHardwareKeyboard: Boolean, hasMouse: Boolean): BrowserLayoutSpec {
        val width = widthDp.coerceAtLeast(320)
        val windowClass = when {
            width >= 840 -> BrowserWindowClass.EXPANDED
            width >= 600 -> BrowserWindowClass.MEDIUM
            else -> BrowserWindowClass.COMPACT
        }
        val desktopInput = windowClass == BrowserWindowClass.EXPANDED && (hasHardwareKeyboard || hasMouse)
        val columns = when (windowClass) {
            BrowserWindowClass.COMPACT -> 3
            BrowserWindowClass.MEDIUM -> 4
            BrowserWindowClass.EXPANDED -> if (desktopInput) 7 else 5
        }
        return BrowserLayoutSpec(
            windowClass = windowClass,
            showHorizontalTabStrip = windowClass == BrowserWindowClass.EXPANDED,
            desktopInputMode = desktopInput,
            profileGridColumns = columns,
            maximumContentWidthDp = if (desktopInput) 1120 else 920,
            compactControls = windowClass == BrowserWindowClass.COMPACT && heightDp < 720
        )
    }
}
