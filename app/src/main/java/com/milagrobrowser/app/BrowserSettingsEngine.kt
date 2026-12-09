package com.milagrobrowser.app

import android.content.Context

/**
 * Single mutation boundary for app-wide and profile browser settings.
 * Settings screens render these values; they do not own parallel preference stores.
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
        "tab_style", "theme", "toolbar_dock_position", "toolbar_layout", "translation_language"
    )

    private val globalIntKeys = setOf(
        "accent", "accent_intensity_v3", "app_text_scale", "default_text_zoom", "density",
        "max_tabs", "warm_background_tabs"
    )

    val supportedGlobalBooleanKeys: Set<String> get() = globalBooleanKeys
    val supportedGlobalStringKeys: Set<String> get() = globalStringKeys
    val supportedGlobalIntKeys: Set<String> get() = globalIntKeys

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
