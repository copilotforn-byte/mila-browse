package com.milagrobrowser.app

/**
 * One source of truth for browser chrome placement.
 *
 * Top mode keeps Back/Tabs on the address row and has no button dock.
 * Button mode moves every enabled navigation action into the bottom dock.
 * Split mode keeps Back/Tabs above and moves the remaining actions below.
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
        val requested = when (requestedMode?.lowercase()) {
            "buttons", "button", "bottom", "bottom_bar" -> "buttons"
            "split", "split_bar" -> "split"
            else -> "top"
        }
        val enabled = ordered.filter { it in enabledButtons }
        val moreAtBottom = morePosition == "bottom"
        if (desktopInputMode) {
            return Plan("desktop", enabled, emptyList(), false)
        }
        return when (requested) {
            "buttons" -> Plan(
                mode = "buttons",
                topButtons = emptyList(),
                bottomButtons = enabled,
                moreAtBottom = moreAtBottom
            )
            "split" -> Plan(
                mode = "split",
                topButtons = enabled.filter { it == "back" || it == "tabs" },
                bottomButtons = enabled.filterNot { it == "back" || it == "tabs" },
                moreAtBottom = moreAtBottom
            )
            else -> Plan(
                mode = "top",
                topButtons = enabled.filter { it == "back" || it == "tabs" },
                bottomButtons = emptyList(),
                moreAtBottom = moreAtBottom
            )
        }
    }
}
