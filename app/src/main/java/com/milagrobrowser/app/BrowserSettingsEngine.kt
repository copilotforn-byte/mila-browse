package com.milagrobrowser.app

import com.milagrobrowser.core.*
import android.content.Context
import androidx.core.content.edit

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
        "profile_view_style", "tab_style", "tab_layout", "tab_sort", "theme", "toolbar_dock_position", "toolbar_layout", "toolbar_style", "gradient_preset", "translation_language"
    )

    private val globalIntKeys = setOf(
        "accent", "last_manual_accent", "accent_intensity_v3", "app_text_scale", "default_text_zoom", "density",
        "max_tabs", "warm_background_tabs", "toolbar_height_dp", "toolbar_icon_size_dp", "toolbar_corner_dp", "tab_preview_height_dp", "tab_preview_width_dp"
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

    private fun profilePreferences(context: Context) =
        MilaPreferences.get(context, "mila_browse_profiles", Context.MODE_PRIVATE)

    private val profileUiStringKeys = setOf("toolbar_layout", "more_position", "toolbar_dock_position")
    private val profileUiBooleanKeys = setOf(
        "toolbar_button_back", "toolbar_button_forward", "toolbar_button_tabs",
        "toolbar_button_home", "toolbar_button_new_tab"
    )
    val supportedProfileUiStringKeys: Set<String> get() = profileUiStringKeys
    val supportedProfileUiBooleanKeys: Set<String> get() = profileUiBooleanKeys

    fun isSupportedProfileUiStringValue(key: String, value: String): Boolean = when (key) {
        "toolbar_layout" -> value in setOf("top", "buttons", "split")
        "more_position", "toolbar_dock_position" -> value in setOf("top", "bottom")
        else -> false
    }

    private fun profileUiPreferenceKey(profileId: String, key: String): String {
        require(profileId.isNotBlank()) { "A profile must be selected" }
        require(key in profileUiStringKeys || key in profileUiBooleanKeys) {
            "Unsupported profile interface setting: $key"
        }
        return "profile_ui_${profileId}_$key"
    }

    /** Read an app-level interface value unless this profile has its own saved override. */
    fun profileUiString(context: Context, profileId: String, key: String, default: String): String {
        require(key in profileUiStringKeys)
        val stored = profilePreferences(context).getString(profileUiPreferenceKey(profileId, key), null)
        return stored ?: default
    }

    fun profileUiStringOverride(context: Context, profileId: String, key: String): String? {
        require(key in profileUiStringKeys)
        val preferences = profilePreferences(context)
        val preferenceKey = profileUiPreferenceKey(profileId, key)
        return if (preferences.contains(preferenceKey)) preferences.getString(preferenceKey, null) else null
    }

    /** Null removes an override and immediately restores inheritance from app settings. */
    fun putProfileUiString(context: Context, profileId: String, key: String, value: String?) {
        require(key in profileUiStringKeys)
        if (value != null) {
            require(isSupportedProfileUiStringValue(key, value)) {
                "Invalid value for profile interface setting: $key"
            }
        }
        val preferenceKey = profileUiPreferenceKey(profileId, key)
        profilePreferences(context).edit(commit = true) {
            if (value == null) remove(preferenceKey) else putString(preferenceKey, value)
        }
    }

    fun profileUiBoolean(context: Context, profileId: String, key: String, default: Boolean): Boolean {
        require(key in profileUiBooleanKeys)
        return profilePreferences(context).getBoolean(profileUiPreferenceKey(profileId, key), default)
    }

    fun profileUiBooleanOverride(context: Context, profileId: String, key: String): Boolean? {
        require(key in profileUiBooleanKeys)
        val preferences = profilePreferences(context)
        val preferenceKey = profileUiPreferenceKey(profileId, key)
        return if (preferences.contains(preferenceKey)) preferences.getBoolean(preferenceKey, false) else null
    }

    /** Null removes an override and makes this toolbar button follow the app setting. */
    fun putProfileUiBoolean(context: Context, profileId: String, key: String, value: Boolean?) {
        require(key in profileUiBooleanKeys)
        val preferenceKey = profileUiPreferenceKey(profileId, key)
        profilePreferences(context).edit(commit = true) {
            if (value == null) remove(preferenceKey) else putBoolean(preferenceKey, value)
        }
    }

    fun clearProfileUiOverrides(context: Context, profileId: String) {
        require(profileId.isNotBlank()) { "A profile must be selected" }
        val preferences = profilePreferences(context)
        val keys = (profileUiStringKeys + profileUiBooleanKeys).map { profileUiPreferenceKey(profileId, it) }
        preferences.edit(commit = true) { keys.forEach(::remove) }
    }

    fun readProfile(context: Context, profileId: String): BrowserOptions {
        val p = profilePreferences(context)
        return BrowserOptions(
            javaScript = p.getBoolean("js_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_js", true)),
            desktopMode = p.getBoolean("desktop_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_desktop", false)),
            blockTrackers = p.getBoolean("trackers_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_trackers", false)),
            loadImages = p.getBoolean("images_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_images", true)),
            acceptCookies = p.getBoolean("cookies_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_cookies", true)),
            thirdPartyCookies = p.getBoolean("thirdparty_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_thirdparty", true)),
            allowPopups = p.getBoolean("popups_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_popups", false)),
            safeBrowsing = p.getBoolean("safe_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_safe", true)),
            allowAutoplay = p.getBoolean("autoplay_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_autoplay", false)),
            zoomControls = p.getBoolean("zoomcontrols_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_zoom_controls", true)),
            textZoom = p.getInt("zoom_$profileId", BrowserSettingsEngine.globalInt(context, "default_text_zoom", 100)).coerceIn(50, 200),
            fontFamilyPreset = BrowserFontCatalog.normalize(p.getString("font_family_$profileId", BrowserSettingsEngine.globalString(context, "default_font_family", "system")) ?: "system"),
            customUserAgent = p.getString("ua_$profileId", BrowserSettingsEngine.globalString(context, "default_custom_user_agent", "")) ?: "",
            userAgentPreset = p.getString("ua_preset_$profileId", null)
                ?: if (p.getBoolean("desktop_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_desktop", false))) "desktop_chrome_windows"
                else (BrowserSettingsEngine.globalString(context, "default_user_agent", "android_chrome")),
            cacheMode = p.getString("cache_$profileId", BrowserSettingsEngine.globalString(context, "default_cache", "default")) ?: "default",
            searchEngine = SearchEngineCatalog.normalizeOverride(p.getString("search_engine_$profileId", "") ?: ""),
            searchSuggestions = p.getBoolean("suggestions_$profileId", BrowserSettingsEngine.globalBoolean(context, "search_suggestions", true)),
            restoreLastSession = p.getBoolean("restore_session_$profileId", BrowserSettingsEngine.globalBoolean(context, "restore_last_session", true)),
            useSystemAutofill = p.getBoolean("autofill_$profileId", BrowserSettingsEngine.globalBoolean(context, "system_autofill", true)),
            translationLanguage = LanguageCatalog.normalize(p.getString("translate_language_$profileId", BrowserSettingsEngine.globalString(context, "translation_language", "en")) ?: "en"),
            blockedHosts = p.getString("blocked_hosts_$profileId", "") ?: "",
            customCss = p.getString("custom_css_$profileId", "") ?: "",
            darkWebPages = p.getBoolean("dark_pages_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_dark_pages", false)),
            homeWallpaper = p.getString("wallpaper_$profileId", "") ?: "",
            reduceMotion = p.getBoolean("motion_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_reduce_motion", true)),
            removeTransitions = p.getBoolean("transitions_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_remove_transitions", false)),
            removeVisualEffects = p.getBoolean("visual_effects_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_remove_visual_effects", false)),
            lightweightPages = p.getBoolean("lightweight_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_lightweight_pages", true)),
            disableWebsiteCss = p.getBoolean("disable_css_$profileId", BrowserSettingsEngine.globalBoolean(context, "default_disable_website_css", false)),
            toolbarStyle = p.getString("toolbar_style_$profileId", BrowserSettingsEngine.globalString(context, "toolbar_style", "pill")) ?: "pill",
            toolbarHeightDp = p.getInt("toolbar_height_$profileId", BrowserSettingsEngine.globalInt(context, "toolbar_height_dp", 48)).coerceIn(42, 64),
            toolbarIconSizeDp = p.getInt("toolbar_icon_size_$profileId", BrowserSettingsEngine.globalInt(context, "toolbar_icon_size_dp", 34)).coerceIn(24, 42),
            toolbarRadiusDp = p.getInt("toolbar_radius_$profileId", BrowserSettingsEngine.globalInt(context, "toolbar_corner_dp", 28)).coerceIn(12, 40),
            tabPreviewHeightDp = p.getInt("tab_preview_height_$profileId", BrowserSettingsEngine.globalInt(context, "tab_preview_height_dp", 120)).coerceIn(76, 180),
            tabPreviewWidthDp = p.getInt("tab_preview_width_$profileId", BrowserSettingsEngine.globalInt(context, "tab_preview_width_dp", 168)).coerceIn(112, 240),
            gradientPreset = p.getString("gradient_preset_$profileId", BrowserSettingsEngine.globalString(context, "gradient_preset", "aurora")) ?: "aurora",
            tintStrengthIndex = p.getInt("tint_strength_$profileId", -1).coerceIn(-1, 3),
            tabSwitcherLayout = BrowserTabSwitcherPolicy.layout(
                p.getString("tab_layout_$profileId", null) ?: globalString(context, "tab_layout", ""),
                p.getString("tab_style_$profileId", null) ?: globalString(context, "tab_style", "comfortable")
            ),
            tabSortOrder = BrowserTabSwitcherPolicy.sort(
                p.getString("tab_sort_$profileId", globalString(context, "tab_sort", "recent"))
                    ?: globalString(context, "tab_sort", "recent")
            ),
            showTabDomain = p.getBoolean("tab_show_domain_$profileId", globalBoolean(context, "tab_show_domain", true))
        )
    }

    fun saveProfile(context: Context, profileId: String, options: BrowserOptions) {
        profilePreferences(context).edit(commit = true) {
            fun bool(key: String, value: Boolean, default: Boolean) {
                if (value == default) remove("$key$profileId") else putBoolean("$key$profileId", value)
            }
            fun string(key: String, value: String, default: String = "") {
                if (value == default) remove("$key$profileId") else putString("$key$profileId", value)
            }
            fun int(key: String, value: Int, default: Int) {
                if (value == default) remove("$key$profileId") else putInt("$key$profileId", value)
            }

            // Only persist profile overrides. Matching the app default removes the
            // profile key so future global changes continue to flow through.
            bool("js_", options.javaScript, BrowserSettingsEngine.globalBoolean(context, "default_js", true))
            bool("desktop_", options.desktopMode, BrowserSettingsEngine.globalBoolean(context, "default_desktop", false))
            bool("trackers_", options.blockTrackers, BrowserSettingsEngine.globalBoolean(context, "default_trackers", false))
            bool("images_", options.loadImages, BrowserSettingsEngine.globalBoolean(context, "default_images", true))
            bool("cookies_", options.acceptCookies, BrowserSettingsEngine.globalBoolean(context, "default_cookies", true))
            bool("thirdparty_", options.thirdPartyCookies, BrowserSettingsEngine.globalBoolean(context, "default_thirdparty", true))
            bool("popups_", options.allowPopups, BrowserSettingsEngine.globalBoolean(context, "default_popups", false))
            bool("safe_", options.safeBrowsing, BrowserSettingsEngine.globalBoolean(context, "default_safe", true))
            bool("autoplay_", options.allowAutoplay, BrowserSettingsEngine.globalBoolean(context, "default_autoplay", false))
            bool("zoomcontrols_", options.zoomControls, BrowserSettingsEngine.globalBoolean(context, "default_zoom_controls", true))
            int("zoom_", options.textZoom, BrowserSettingsEngine.globalInt(context, "default_text_zoom", 100))
            string("font_family_", BrowserFontCatalog.normalize(options.fontFamilyPreset), BrowserSettingsEngine.globalString(context, "default_font_family", "system"))
            string("ua_", options.customUserAgent.trim(), BrowserSettingsEngine.globalString(context, "default_custom_user_agent", ""))
            string("ua_preset_", options.userAgentPreset, BrowserSettingsEngine.globalString(context, "default_user_agent", "android_chrome"))
            string("cache_", options.cacheMode, BrowserSettingsEngine.globalString(context, "default_cache", "default"))
            string("search_engine_", options.searchEngine)
            bool("suggestions_", options.searchSuggestions, BrowserSettingsEngine.globalBoolean(context, "search_suggestions", true))
            bool("restore_session_", options.restoreLastSession, BrowserSettingsEngine.globalBoolean(context, "restore_last_session", true))
            bool("autofill_", options.useSystemAutofill, BrowserSettingsEngine.globalBoolean(context, "system_autofill", true))
            string("translate_language_", LanguageCatalog.normalize(options.translationLanguage), BrowserSettingsEngine.globalString(context, "translation_language", "en"))
            string("blocked_hosts_", options.blockedHosts.trim())
            string("custom_css_", options.customCss)
            bool("dark_pages_", options.darkWebPages, BrowserSettingsEngine.globalBoolean(context, "default_dark_pages", false))
            string("wallpaper_", options.homeWallpaper, BrowserSettingsEngine.globalString(context, "home_wallpaper", ""))
            bool("motion_", options.reduceMotion, BrowserSettingsEngine.globalBoolean(context, "default_reduce_motion", true))
            bool("transitions_", options.removeTransitions, BrowserSettingsEngine.globalBoolean(context, "default_remove_transitions", false))
            bool("visual_effects_", options.removeVisualEffects, BrowserSettingsEngine.globalBoolean(context, "default_remove_visual_effects", false))
            bool("lightweight_", options.lightweightPages, BrowserSettingsEngine.globalBoolean(context, "default_lightweight_pages", true))
            bool("disable_css_", options.disableWebsiteCss, BrowserSettingsEngine.globalBoolean(context, "default_disable_website_css", false))
            string("toolbar_style_", options.toolbarStyle, BrowserSettingsEngine.globalString(context, "toolbar_style", "pill"))
            int("toolbar_height_", options.toolbarHeightDp.coerceIn(42, 64), BrowserSettingsEngine.globalInt(context, "toolbar_height_dp", 48))
            int("toolbar_icon_size_", options.toolbarIconSizeDp.coerceIn(24, 42), BrowserSettingsEngine.globalInt(context, "toolbar_icon_size_dp", 34))
            int("toolbar_radius_", options.toolbarRadiusDp.coerceIn(12, 40), BrowserSettingsEngine.globalInt(context, "toolbar_corner_dp", 28))
            int("tab_preview_height_", options.tabPreviewHeightDp.coerceIn(76, 180), BrowserSettingsEngine.globalInt(context, "tab_preview_height_dp", 120))
            int("tab_preview_width_", options.tabPreviewWidthDp.coerceIn(112, 240), BrowserSettingsEngine.globalInt(context, "tab_preview_width_dp", 168))
            string("gradient_preset_", options.gradientPreset, BrowserSettingsEngine.globalString(context, "gradient_preset", "aurora"))
            int("tint_strength_", options.tintStrengthIndex.coerceIn(-1, 3), -1)
            val inheritedTabLayout = BrowserTabSwitcherPolicy.layout(
                globalString(context, "tab_layout", ""), globalString(context, "tab_style", "comfortable")
            )
            string("tab_layout_", options.tabSwitcherLayout, inheritedTabLayout)
            string("tab_sort_", options.tabSortOrder, BrowserTabSwitcherPolicy.sort(globalString(context, "tab_sort", "recent")))
            bool("tab_show_domain_", options.showTabDomain, globalBoolean(context, "tab_show_domain", true))
            // Every profile has 20 retained tabs and exactly 5 warm renderers.
            remove("max_open_tabs_$profileId")
        }
    }

    /** All historical and current per-profile option keys; retained until profile deletion/reset. */
    private val profileOptionPrefixes = listOf(
        "js_", "desktop_", "trackers_", "home_", "images_", "cookies_", "thirdparty_",
        "popups_", "safe_", "autoplay_", "zoomcontrols_", "zoom_", "font_family_",
        "ua_", "ua_preset_", "cache_", "css_", "script_", "search_engine_", "search_url_",
        "blocked_", "blocked_hosts_", "custom_css_", "dark_pages_", "wallpaper_", "motion_",
        "suggestions_", "restore_session_", "autofill_", "translate_language_", "max_open_tabs_",
        "transitions_", "visual_effects_", "lightweight_", "disable_css_", "toolbar_style_",
        "toolbar_height_", "toolbar_icon_size_", "toolbar_radius_", "tab_preview_height_", "tab_preview_width_", "gradient_preset_", "tint_strength_", "tab_layout_", "tab_sort_", "tab_show_domain_"
    )

    fun clearProfile(context: Context, profileId: String) {
        require(profileId.isNotBlank()) { "A profile must be selected" }
        val preferences = profilePreferences(context)
        val profileToolKeys = preferences.all.keys.filter { it.startsWith("profile_tool_${profileId}_") }
        val profileUiKeys = preferences.all.keys.filter { it.startsWith("profile_ui_${profileId}_") }
        preferences.edit(commit = true) {
            profileOptionPrefixes.forEach { remove(it + profileId) }
            profileToolKeys.forEach(::remove)
            profileUiKeys.forEach(::remove)
        }
    }

    fun resetProfile(context: Context, profileId: String) = clearProfile(context, profileId)

    fun profileToolEnabled(context: Context, profileId: String, toolKey: String): Boolean {
        require(profileId.isNotBlank() && BrowserMenuToolCatalog.isSupported(toolKey))
        val key = "profile_tool_${profileId}_$toolKey"
        val inherited = AppPrefs.bool(context, "more_tool_$toolKey", true)
        return profilePreferences(context).getBoolean(key, inherited)
    }

    fun putProfileToolEnabled(context: Context, profileId: String, toolKey: String, enabled: Boolean) {
        require(profileId.isNotBlank() && BrowserMenuToolCatalog.isSupported(toolKey))
        val key = "profile_tool_${profileId}_$toolKey"
        val inherited = AppPrefs.bool(context, "more_tool_$toolKey", true)
        profilePreferences(context).edit(commit = true) {
            if (enabled == inherited) remove(key) else putBoolean(key, enabled)
        }
    }

    /** Only browser-engine preferences should trigger a WebView settings pass. */
    fun requiresWebViewUpdate(previous: BrowserOptions, next: BrowserOptions): Boolean =
        previous.javaScript != next.javaScript ||
            previous.desktopMode != next.desktopMode ||
            previous.blockTrackers != next.blockTrackers ||
            previous.loadImages != next.loadImages ||
            previous.acceptCookies != next.acceptCookies ||
            previous.thirdPartyCookies != next.thirdPartyCookies ||
            previous.allowPopups != next.allowPopups ||
            previous.safeBrowsing != next.safeBrowsing ||
            previous.allowAutoplay != next.allowAutoplay ||
            previous.zoomControls != next.zoomControls ||
            previous.textZoom != next.textZoom ||
            previous.fontFamilyPreset != next.fontFamilyPreset ||
            previous.customUserAgent != next.customUserAgent ||
            previous.userAgentPreset != next.userAgentPreset ||
            previous.cacheMode != next.cacheMode ||
            previous.useSystemAutofill != next.useSystemAutofill ||
            previous.darkWebPages != next.darkWebPages ||
            previous.reduceMotion != next.reduceMotion ||
            previous.removeTransitions != next.removeTransitions ||
            previous.removeVisualEffects != next.removeVisualEffects ||
            previous.lightweightPages != next.lightweightPages ||
            previous.disableWebsiteCss != next.disableWebsiteCss ||
            previous.customCss != next.customCss

    fun updateProfile(
        context: Context,
        profileId: String,
        current: BrowserOptions,
        change: BrowserOptions.() -> BrowserOptions
    ): BrowserOptions {
        require(profileId.isNotBlank()) { "A profile must be selected" }
        val updated = current.change()
        saveProfile(context, profileId, updated)
        return updated
    }
}
