package com.milagrobrowser.app

/** Single source of truth for browser chrome placement and keyboard interaction. */
internal object BrowserChromeLayoutPolicy {
    enum class Mode { TOP, BOTTOM, SPLIT }
    enum class Dock { TOP, BOTTOM }

    fun mode(value: String): Mode = when (value.lowercase().replace('-', '_')) {
        "split", "split_bar" -> Mode.SPLIT
        "bottom", "buttons", "button", "button_bar", "bottom_bar" -> Mode.BOTTOM
        else -> Mode.TOP
    }

    fun dock(value: String): Dock = if (value.equals("top", ignoreCase = true)) Dock.TOP else Dock.BOTTOM

    /** Keep browser chrome and the WebView viewport above the IME while preserving system bars. */
    fun bottomInset(systemBarsBottom: Int, imeBottom: Int): Int =
        maxOf(systemBarsBottom, imeBottom).coerceAtLeast(0)

    /** Only Android's own IME is used; app chrome is not resized or translated by it. */
    fun softInputAdjustment(): Int = android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING

    fun dockOnTop(toolbarMode: String, dockPosition: String): Boolean =
        mode(toolbarMode) != Mode.TOP && dock(dockPosition) == Dock.TOP
}
