package com.milagrobrowser.app

/**
 * Canonical navigation-bar layout contract shared by all browser profiles.
 * Layout aliases are retained so existing preferences continue to open.
 */
internal object BrowserToolbarEngine {
    data class Plan(
        val mode: String,
        val topButtons: List<String>,
        val bottomButtons: List<String>,
        val moreAtBottom: Boolean
    )

    private val ordered = listOf("back", "forward", "tabs", "home", "new_tab")

    fun resolve(
        requestedMode: String?,
        enabledButtons: Set<String>,
        morePosition: String?,
        desktopInputMode: Boolean
    ): Plan {
        val mode = when (requestedMode?.lowercase()) {
            "buttons", "bottom", "bottom_bar" -> "bottom"
            "split", "split_bar" -> "split"
            "desktop" -> "desktop"
            else -> "top"
        }
        val enabled = ordered.filter { it in enabledButtons }
        val moreAtBottom = morePosition == "bottom"
        if (desktopInputMode || mode == "desktop") {
            return Plan("desktop", enabled, emptyList(), moreAtBottom)
        }
        return when (mode) {
            "bottom" -> Plan(
                mode = mode,
                topButtons = emptyList(),
                bottomButtons = enabled,
                moreAtBottom = moreAtBottom
            )
            "split" -> Plan(
                mode = mode,
                topButtons = enabled.filter { it == "back" || it == "tabs" },
                bottomButtons = enabled.filterNot { it == "back" || it == "tabs" },
                moreAtBottom = moreAtBottom
            )
            else -> Plan(
                mode = "top",
                topButtons = enabled,
                bottomButtons = emptyList(),
                moreAtBottom = moreAtBottom
            )
        }
    }
}
