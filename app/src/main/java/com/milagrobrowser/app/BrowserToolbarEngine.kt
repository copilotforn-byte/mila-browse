package com.milagrobrowser.app

/** One source of truth for address-toolbar and navigation-dock placement. */
internal object BrowserToolbarEngine {
    data class Plan(
        val mode: String,
        val topButtons: List<String>,
        val bottomButtons: List<String>,
        val moreAtBottom: Boolean,
        val dockAtTop: Boolean = false
    )

    private val ordered = listOf("back", "forward", "tabs", "home", "new_tab")

    fun resolve(
        requestedMode: String?,
        enabledButtons: Set<String>,
        morePosition: String?,
        desktopInputMode: Boolean,
        dockPosition: String? = "bottom"
    ): Plan {
        val requested = when (requestedMode?.lowercase()) {
            "buttons", "button", "bottom", "bottom_bar" -> "buttons"
            "split", "split_bar" -> "split"
            else -> "top"
        }
        val enabled = ordered.filter { it in enabledButtons }
        val moreAtBottom = morePosition == "bottom"
        if (desktopInputMode) return Plan("desktop", enabled, emptyList(), false, false)
        return when (requested) {
            "buttons" -> Plan(
                mode = "buttons",
                topButtons = emptyList(),
                bottomButtons = enabled,
                moreAtBottom = moreAtBottom,
                dockAtTop = dockPosition == "top"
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

internal object BrowserTabLabelPolicy {
    fun title(pageTitle: String, host: String, showAddress: Boolean): String =
        pageTitle.takeIf(String::isNotBlank) ?: if (showAddress) host.ifBlank { "New tab" } else "New tab"

    fun stateLabel(
        rendererUnresponsive: Boolean,
        loading: Boolean,
        isHome: Boolean,
        host: String,
        showAddress: Boolean
    ): String = when {
        rendererUnresponsive -> "Not responding"
        loading -> "Loading"
        isHome -> "Start page"
        showAddress -> host
        else -> ""
    }
}
