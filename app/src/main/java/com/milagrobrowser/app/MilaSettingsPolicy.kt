package com.milagrobrowser.app

/** Responsive settings navigation and stable category ordering shared by app/profile settings. */
internal object MilaSettingsPolicy {
    const val NAV_RAIL_BREAKPOINT_DP = 600
    const val NAV_RAIL_WIDTH_DP = 176

    private val appCategories = listOf(
        "Customizations", "Browsing", "Content & tools", "Privacy & safety",
        "Performance", "Accessibility", "Data & safety"
    )
    private val profileCategories = listOf(
        "Profile", "Customizations", "Page", "Content & tools", "Privacy & safety", "Performance", "Data & safety"
    )

    fun useNavigationRail(widthDp: Int): Boolean =
        MilaAdaptiveLayoutPolicy.sizeClass(widthDp) != MilaWindowSizeClass.COMPACT

    fun categories(profileMode: Boolean): List<String> =
        if (profileMode) profileCategories else appCategories

    fun iconKey(category: String): String = when (category) {
        "Profile" -> "user-round"
        "Page", "Browsing" -> "globe"
        "Appearance", "Customizations" -> "palette"
        "Content & tools" -> "wrench"
        "Privacy & safety" -> "shield-check"
        "Accessibility" -> "accessibility"
        "Performance" -> "gauge"
        "Data & safety" -> "database"
        else -> "settings"
    }
}
