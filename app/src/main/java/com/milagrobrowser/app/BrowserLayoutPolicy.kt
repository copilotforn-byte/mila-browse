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

/** One complete profile dashboard layout contract; adapter and GridView share this spec. */
internal data class ProfileLayoutSpec(
    val style: String,
    val columns: Int,
    val columnWidthDp: Int,
    val itemHeightDp: Int,
    val iconSizeDp: Int,
    val titleSizeSp: Float,
    val listStyle: Boolean,
    val appsStyle: Boolean
)

internal object ProfileLayoutEngine {
    private val styles = setOf("grid", "apps", "list")

    fun normalize(value: String?): String = when (value?.lowercase()?.replace('-', '_')) {
        "app", "apps", "app_style", "launcher", "launcher_grid" -> "apps"
        "list", "rows", "row" -> "list"
        "grid" -> "grid"
        else -> "grid"
    }

    fun resolve(styleValue: String?, widthDp: Int, heightDp: Int): ProfileLayoutSpec {
        val style = normalize(styleValue)
        val layout = BrowserLayoutPolicy.resolve(widthDp, heightDp, hasHardwareKeyboard = false, hasMouse = false)
        val columns = when (style) {
            "list" -> 1
            "apps" -> when {
                widthDp >= 1100 -> 9
                widthDp >= 840 -> 8
                widthDp >= 600 -> 7
                else -> 5
            }
            else -> layout.profileGridColumns
        }
        val horizontalGutter = if (widthDp >= 840) 36 else 32
        val spacing = if (style == "apps") 4 else 8
        val availableWidth = (widthDp - horizontalGutter).coerceAtLeast(280)
        val columnWidth = ((availableWidth - spacing * (columns - 1)) / columns)
            .coerceAtLeast(if (style == "apps") 46 else 58)
        return when (style) {
            "list" -> ProfileLayoutSpec(style, 1, availableWidth, 62, 36, 12.5f, true, false)
            "apps" -> ProfileLayoutSpec(style, columns, columnWidth, 72, minOf(34, columnWidth - 8).coerceAtLeast(28), 9f, false, true)
            else -> ProfileLayoutSpec(style, columns, columnWidth, 104, minOf(42, columnWidth - 16).coerceAtLeast(32), 12.5f, false, false)
        }
    }

    fun next(current: String?, requested: String?): String? {
        val normalized = normalize(current)
        val target = normalize(requested)
        return target.takeIf { it != normalized }
    }
}
