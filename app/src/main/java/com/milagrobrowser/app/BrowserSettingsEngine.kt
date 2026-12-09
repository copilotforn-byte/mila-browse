package com.milagrobrowser.app

import android.content.Context

/**
 * Single mutation boundary for app-wide and profile browser settings.
 * Settings screens render these values; they do not own parallel preference stores.
 * General values are defaults; saved profile overrides remain independent.
 */
internal object BrowserSettingsEngine {
    private val globalBooleanKeys = setOf(
        "confirm_external_links", "open_links_background", "tab_show_domain",
        "restore_last_session", "search_suggestions", "system_autofill",
        "default_js", "default_images", "default_desktop", "default_dark_pages",
        "default_zoom_controls", "default_popups", "default_autoplay",
        "app_animations_enabled", "accessibility_bold_text", "accessibility_high_contrast",
        "accessibility_large_targets", "default_trackers", "default_cookies",
        "default_thirdparty", "default_safe", "web_cache_enabled",
        "default_reduce_motion", "default_remove_transitions", "default_remove_visual_effects",
        "default_lightweight_pages", "default_disable_website_css", "dynamic_color",
        "keep_background_tabs", "restore_tabs", "more_long_press"
    )

    private val globalStringKeys = setOf(
        "accent_hex", "custom_search_url", "default_cache", "default_custom_user_agent", "default_font_family",
        "default_user_agent", "download_subfolder", "home_wallpaper", "link_long_press_action",
        "more_position", "more_trigger", "profile_long_press_action", "search_engine",
        "profile_view_style", "tab_style", "tab_layout", "tab_sort", "theme", "toolbar_dock_position", "toolbar_layout", "translation_language"
    )

    private val globalIntKeys = setOf(
        "accent", "last_manual_accent", "accent_intensity_v3", "app_text_scale", "default_text_zoom", "density",
        "max_tabs", "warm_background_tabs"
    )

    val supportedGlobalBooleanKeys: Set<String> get() = globalBooleanKeys
    val supportedGlobalStringKeys: Set<String> get() = globalStringKeys
    val supportedGlobalIntKeys: Set<String> get() = globalIntKeys

    fun globalBoolean(context: Context, key: String, default: Boolean): Boolean {
        require(key in globalBooleanKeys || key.startsWith("toolbar_button_") || key.startsWith("more_tool_"))
        return AppPrefs.bool(context, key, default)
    }

    fun globalString(context: Context, key: String, default: String = ""): String {
        require(key in globalStringKeys)
        return AppPrefs.string(context, key, default)
    }

    fun globalInt(context: Context, key: String, default: Int): Int {
        require(key in globalIntKeys)
        return AppPrefs.int(context, key, default)
    }

    /** Pure option mappings used by policy checks and profile-default migrations. */
    fun applyGlobalBooleanToOptions(options: BrowserOptions, key: String, value: Boolean): BrowserOptions = when (key) {
        "default_js" -> options.copy(javaScript = value)
        "default_images" -> options.copy(loadImages = value)
        "default_desktop" -> options.copy(desktopMode = value,
            userAgentPreset = if (value) "desktop_chrome_windows" else "android_chrome", customUserAgent = "")
        "default_dark_pages" -> options.copy(darkWebPages = value)
        "default_zoom_controls" -> options.copy(zoomControls = value)
        "default_popups" -> options.copy(allowPopups = value)
        "default_autoplay" -> options.copy(allowAutoplay = value)
        "default_trackers" -> options.copy(blockTrackers = value)
        "default_cookies" -> options.copy(acceptCookies = value)
        "default_thirdparty" -> options.copy(thirdPartyCookies = value)
        "default_safe" -> options.copy(safeBrowsing = value)
        "default_reduce_motion" -> options.copy(reduceMotion = value)
        "default_remove_transitions" -> options.copy(removeTransitions = value)
        "default_remove_visual_effects" -> options.copy(removeVisualEffects = value)
        "default_lightweight_pages" -> options.copy(lightweightPages = value)
        "default_disable_website_css" -> options.copy(disableWebsiteCss = value)
        "system_autofill" -> options.copy(useSystemAutofill = value)
        "search_suggestions" -> options.copy(searchSuggestions = value)
        "restore_last_session" -> options.copy(restoreLastSession = value)
        else -> options
    }

    fun applyGlobalStringToOptions(options: BrowserOptions, key: String, value: String): BrowserOptions = when (key) {
        "default_user_agent" -> options.copy(userAgentPreset = value,
            desktopMode = UserAgentCatalog.isDesktop(value), customUserAgent = "")
        "default_custom_user_agent" -> options.copy(customUserAgent = value.take(512),
            userAgentPreset = if (value.isBlank()) "android_chrome" else "custom")
        "default_font_family" -> options.copy(fontFamilyPreset = BrowserFontCatalog.normalize(value))
        "default_cache" -> options.copy(cacheMode = value.takeIf { it in setOf(
            "default", "cache_else_network", "network_else_cache", "cache_only", "disabled"
        ) } ?: "default")
        "translation_language" -> options.copy(translationLanguage = value.ifBlank { "en" })
        "search_engine" -> options.copy(searchEngine = value)
        else -> options
    }

    fun applyGlobalIntToOptions(options: BrowserOptions, key: String, value: Int): BrowserOptions = when (key) {
        "default_text_zoom" -> options.copy(textZoom = value.coerceIn(30, 300))
        else -> options
    }


    fun putGlobalBoolean(context: Context, key: String, value: Boolean) {
        require(key in globalBooleanKeys || key.startsWith("toolbar_button_") || key.startsWith("more_tool_")) {
            "Unsupported global boolean setting: $key"
        }
        AppPrefs.putBool(context, key, value)
    }

    fun putGlobalString(context: Context, key: String, value: String) {
        require(key in globalStringKeys) { "Unsupported global string setting: $key" }
        AppPrefs.putString(context, key, value)
    }

    fun putGlobalInt(context: Context, key: String, value: Int) {
        require(key in globalIntKeys) { "Unsupported global integer setting: $key" }
        AppPrefs.putInt(context, key, value)
    }

    fun updateProfile(
        context: Context,
        profileId: String,
        current: BrowserOptions,
        change: BrowserOptions.() -> BrowserOptions
    ): BrowserOptions {
        require(profileId.isNotBlank()) { "A profile must be selected" }
        val updated = current.change()
        Profiles.saveOptions(context, profileId, updated)
        return updated
    }

    fun saveProfile(context: Context, profileId: String, options: BrowserOptions) {
        require(profileId.isNotBlank()) { "A profile must be selected" }
        Profiles.saveOptions(context, profileId, options)
    }

    fun readProfile(context: Context, profileId: String): BrowserOptions =
        Profiles.options(context, profileId)
}
