package com.milagrobrowser.app

import com.milagrobrowser.core.*

import androidx.core.content.edit
import androidx.core.net.toUri
import android.content.Context
import java.io.File
import java.util.UUID

data class BrowserProfile(
    val id: String,
    val title: String,
    val colorIndex: Int,
    val icon: String = "google",
    val iconUri: String? = null,
    val iconTitle: String? = null,
    val createdAt: Long = 0L,
    val lastUsedAt: Long = 0L,
    val openCount: Long = 0L
)

data class BrowserOptions(
    val javaScript: Boolean = true,
    val desktopMode: Boolean = false,
    val blockTrackers: Boolean = false,
    val loadImages: Boolean = true,
    val acceptCookies: Boolean = true,
    val thirdPartyCookies: Boolean = true,
    val allowPopups: Boolean = false,
    val safeBrowsing: Boolean = true,
    val allowAutoplay: Boolean = false,
    val zoomControls: Boolean = true,
    val textZoom: Int = 100,
    val fontFamilyPreset: String = "system",
    val customUserAgent: String = "",
    val userAgentPreset: String = "android_chrome",
    val cacheMode: String = "default",
    val searchEngine: String = "",
    val searchSuggestions: Boolean = true,
    val restoreLastSession: Boolean = true,
    val useSystemAutofill: Boolean = true,
    val translationLanguage: String = "en",
    val blockedHosts: String = "",
    val customCss: String = "",
    val darkWebPages: Boolean = false,
    val homeWallpaper: String = "",
    val reduceMotion: Boolean = true,
    val removeTransitions: Boolean = false,
    val removeVisualEffects: Boolean = false,
    val lightweightPages: Boolean = true,
    val disableWebsiteCss: Boolean = false
)

internal data class BrowserMenuToolDefinition(
    val key: String,
    val label: String,
    val privateAllowed: Boolean = false
)

/** The settings picker and browser menu share this exact supported-tool registry. */
internal object BrowserMenuToolCatalog {
    val all = listOf(
        BrowserMenuToolDefinition("new_tab", "New tab", true),
        BrowserMenuToolDefinition("bookmarks", "Bookmarks"),
        BrowserMenuToolDefinition("history", "Recent visits"),
        BrowserMenuToolDefinition("downloads", "Downloads", true),
        BrowserMenuToolDefinition("offline_pages", "Offline pages"),
        BrowserMenuToolDefinition("find_in_page", "Find in page", true),
        BrowserMenuToolDefinition("reader_mode", "Reader mode", true),
        BrowserMenuToolDefinition("translate_page", "Translate page", true),
        BrowserMenuToolDefinition("save_offline", "Save page offline"),
        BrowserMenuToolDefinition("import_export", "Import / export bookmarks"),
        BrowserMenuToolDefinition("open_external", "Open in another app", true),
        BrowserMenuToolDefinition("desktop_site", "Desktop / mobile site", true),
        BrowserMenuToolDefinition("zoom_in", "Zoom in", true),
        BrowserMenuToolDefinition("zoom_out", "Zoom out", true),
        BrowserMenuToolDefinition("reset_zoom", "Reset zoom", true),
        BrowserMenuToolDefinition("print_page", "Print page", true),
        BrowserMenuToolDefinition("scripts", "Scripts"),
        BrowserMenuToolDefinition("profile_settings", "Settings"),
        BrowserMenuToolDefinition("switch_profile", "Switch profile")
    )
    private val byKey = all.associateBy { it.key }
    fun find(key: String): BrowserMenuToolDefinition? = byKey[key]
    fun isSupported(key: String): Boolean = key in byKey
}

object Profiles {
    const val MAX_PROFILES = MilaBrowserLimits.MAX_PROFILES
    const val DEFAULT_PROFILE_ID = "mila_default_compat"
    private val mutationLock = Any()
    private const val PREFS = "mila_browse_profiles"
    private const val IDS = "profile_ids"
    private const val TITLE = "title_"
    private const val COLOR = "color_"
    private const val ICON = "icon_"
    private const val ICON_URI = "icon_uri_"
    private const val ICON_TITLE = "icon_title_"
    private const val HOME = "home_"
    private const val LAST_URL = "last_url_"

    private const val CREATED_AT = "created_at_"
    private const val LAST_USED_AT = "last_used_at_"
    private const val OPEN_COUNT = "open_count_"
    private const val PROFILE_ORDER = "profile_order"
    private const val SORT_MODE = "profile_sort_mode"
    private val sortModes = setOf(
        "az", "za", "newest", "oldest", "recent", "least_recent", "most_used", "least_used", "color", "manual"
    )

    fun sortMode(context: Context): String = prefs(context).getString(SORT_MODE, "newest")
        ?.takeIf { it in sortModes } ?: "newest"

    fun setSortMode(context: Context, mode: String) {
        require(mode in sortModes)
        synchronized(mutationLock) {
            val store = prefs(context)
            if (mode == "manual" && store.getString(SORT_MODE, "newest") != "manual") {
                val visibleOrder = all(context).map { it.id }
                val order = org.json.JSONArray().apply { visibleOrder.forEach(::put) }
                store.edit(commit = true) {
                    putString(PROFILE_ORDER, order.toString())
                    putString(SORT_MODE, "manual")
                }
            } else {
                store.edit(commit = true) { putString(SORT_MODE, mode) }
            }
        }
    }

    private fun storedOrder(context: Context): MutableList<String> {
        val raw = prefs(context).getString(PROFILE_ORDER, null) ?: return mutableListOf()
        return runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toMutableList()
        }.getOrDefault(mutableListOf())
    }

    fun all(context: Context): List<BrowserProfile> {
        val store = prefs(context)
        val storedIds = store.getStringSet(IDS, emptySet()).orEmpty()
        // Keep any legacy profile record hidden, rather than deleting metadata during
        // a read. Its data-directory slot may still contain Chromium data and must not
        // become reusable until that exact store has been wiped.
        val visibleIds = storedIds.filterNot { it == DEFAULT_PROFILE_ID }
        val missingCreationTimes = visibleIds.filter { store.getLong(CREATED_AT + it, 0L) <= 0L }
            .sortedWith(compareBy<String> { store.getString(TITLE + it, "")?.lowercase(java.util.Locale.ROOT).orEmpty() }.thenBy { it })
        if (missingCreationTimes.isNotEmpty()) {
            // Older builds did not save a creation timestamp. Their original creation
            // order cannot be reconstructed from a SharedPreferences StringSet, so do
            // not invent an order from profile names. Give the legacy cohort one shared
            // timestamp; newly-created profiles then sort ahead/behind it accurately.
            val legacyCreatedAt = (System.currentTimeMillis() - 1L).coerceAtLeast(1L)
            store.edit(commit = true) {
                missingCreationTimes.forEach { id -> putLong(CREATED_AT + id, legacyCreatedAt) }
            }
        }
        val profiles = visibleIds.mapNotNull { id ->
            val title = store.getString(TITLE + id, null) ?: return@mapNotNull null
            BrowserProfile(
                id = id,
                title = title,
                colorIndex = store.getInt(COLOR + id, 0),
                icon = ProfileIconCatalog.normalize(store.getString(ICON + id, ProfileIconCatalog.suggestedForTitle(title)) ?: "google"),
                iconUri = store.getString(ICON_URI + id, null),
                iconTitle = store.getString(ICON_TITLE + id, null),
                createdAt = store.getLong(CREATED_AT + id, 0L),
                lastUsedAt = store.getLong(LAST_USED_AT + id, 0L),
                openCount = store.getLong(OPEN_COUNT + id, 0L)
            )
        }
        return ProfileSortPolicy.sort(profiles, sortMode(context), storedOrder(context))
    }

    fun markUsed(context: Context, profileId: String) {
        if (profileId.isBlank() || profileId == DEFAULT_PROFILE_ID) return
        synchronized(mutationLock) {
            val store = prefs(context)
            val ids = store.getStringSet(IDS, emptySet()).orEmpty()
            if (profileId !in ids) return
            val next = maxOf(System.currentTimeMillis(), store.getLong(LAST_USED_AT + profileId, 0L) + 1L)
            val usageCount = (store.getLong(OPEN_COUNT + profileId, 0L) + 1L).coerceAtMost(Long.MAX_VALUE)
            store.edit(commit = true) {
                putLong(LAST_USED_AT + profileId, next)
                putLong(OPEN_COUNT + profileId, usageCount)
            }
        }
    }

    /** Persist the drag order independently of profile metadata and browser storage. */
    fun reorder(context: Context, orderedIds: List<String>) {
        synchronized(mutationLock) {
            val valid = prefs(context).getStringSet(IDS, emptySet()).orEmpty()
                .filterNot { it == DEFAULT_PROFILE_ID }.toSet()
            val completeOrder = orderedIds.filter { it in valid }.distinct().toMutableList()
            val remainder = valid.filterNot { it in completeOrder }
                .sortedWith(compareBy<String> { prefs(context).getString(TITLE + it, "")?.lowercase(java.util.Locale.ROOT).orEmpty() }.thenBy { it })
            completeOrder.addAll(remainder)
            val array = org.json.JSONArray().apply { completeOrder.forEach(::put) }
            prefs(context).edit(commit = true) {
                putString(PROFILE_ORDER, array.toString())
                putString(SORT_MODE, "manual")
            }
        }
    }

    fun resetManualOrder(context: Context) {
        synchronized(mutationLock) {
            setSortMode(context, "newest")
            val defaultOrder = all(context).map { it.id }
            reorder(context, defaultOrder)
        }
    }

    fun moveBefore(context: Context, movingId: String, targetId: String): Boolean =
        moveTo(context, movingId, targetId, after = false)

    fun moveTo(context: Context, movingId: String, targetId: String, after: Boolean): Boolean {
        val current = all(context).map { it.id }
        val next = ProfileOrderPolicy.move(current, movingId, targetId, after)
        if (next == current) return false
        reorder(context, next)
        return true
    }

    fun create(
        context: Context,
        title: String,
        colorIndex: Int? = null,
        icon: String? = null
    ): BrowserProfile = synchronized(mutationLock) {
        val cleanTitle = title.trim().take(36).ifBlank { "New profile" }
        val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(IDS, emptySet()).orEmpty().toMutableSet()
        val visibleCount = ids.count { it != DEFAULT_PROFILE_ID }
        check(visibleCount < MAX_PROFILES) { "Mila Browse supports up to $MAX_PROFILES profiles." }
        var id: String
        do {
            id = "mila_" + UUID.randomUUID().toString().replace("-", "")
        } while (ids.contains(id))
        ids.add(id)
        val color = (colorIndex ?: (ids.size - 1) % Palette.ACCENT_NAMES.size).coerceIn(Palette.ACCENT_NAMES.indices)
        val chosenIcon = ProfileIconCatalog.normalize(icon ?: ProfileIconCatalog.suggestedForTitle(cleanTitle))
        // Persist a strictly increasing sequence even when several profiles are added
        // in the same clock tick or the device clock moves backwards.
        val newestStored = ids.asSequence().map { prefs.getLong(CREATED_AT + it, 0L) }.maxOrNull() ?: 0L
        val createdAt = maxOf(System.currentTimeMillis(), newestStored + 1L)
        prefs.edit(commit = true) {
            putStringSet(IDS, ids)
                .putString(TITLE + id, cleanTitle)
                .putInt(COLOR + id, color)
                .putString(ICON + id, chosenIcon)
                .putLong(CREATED_AT + id, createdAt)
        }
        if (prefs.getString(SORT_MODE, "newest") == "manual") {
            val order = storedOrder(context).apply { remove(id); add(id) }
            prefs.edit(commit = true) { putString(PROFILE_ORDER, org.json.JSONArray(order).toString()) }
        }
        BrowserProfile(id, cleanTitle, color, chosenIcon, createdAt = createdAt)
    }

    fun rename(context: Context, profile: BrowserProfile, newTitle: String) {
        MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            putString(TITLE + profile.id, newTitle.trim().take(36))}
    }

    fun setColor(context: Context, id: String, colorIndex: Int) {
        MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            putInt(COLOR + id, colorIndex.coerceIn(Palette.ACCENT_NAMES.indices))}
    }

    fun setIcon(context: Context, id: String, icon: String) {
        MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            putString(ICON + id, ProfileIconCatalog.normalize(icon))
                .remove(ICON_URI + id)
                .remove(ICON_TITLE + id)
        }
    }

    fun setIconUri(context: Context, id: String, uri: String?, pageTitle: String? = null) {
        MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            if (uri.isNullOrBlank()) remove(ICON_URI + id) else putString(ICON_URI + id, uri)
            if (pageTitle.isNullOrBlank()) remove(ICON_TITLE + id) else putString(ICON_TITLE + id, pageTitle.trim().take(100))
        }
    }

    fun removeMetadata(context: Context, id: String) {
        val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(IDS, emptySet()).orEmpty().toMutableSet()
        ids.remove(id)
        val order = storedOrder(context).apply { remove(id) }
        prefs.edit(commit = true) { putStringSet(IDS, ids).putString(PROFILE_ORDER, org.json.JSONArray(order).toString())
            .remove(CREATED_AT + id).remove(TITLE + id).remove(COLOR + id).remove(ICON + id).remove(ICON_URI + id).remove(ICON_TITLE + id).remove("artwork_$id").remove(HOME + id).remove(LAST_URL + id)
            listOf("js_", "desktop_", "images_", "thirdparty_", "cookies_", "zoom_", "font_family_", "ua_", "motion_", "autoplay_", "popups_", "trackers_", "safe_", "zoomcontrols_", "ua_preset_", "cache_", "css_", "script_", "blocked_", "home_", "search_engine_", "search_url_", "blocked_hosts_", "custom_css_", "dark_pages_", "wallpaper_", "suggestions_", "restore_session_", "autofill_", "translate_language_", "max_open_tabs_", "transitions_", "visual_effects_", "lightweight_", "disable_css_").forEach { remove(it + id) }
            remove("bookmarks_$id").remove("history_$id").remove("quick_links_$id")
            .remove("tabs_$id").remove("tab_titles_$id").remove("tab_recency_$id").remove("tab_ids_$id").remove("active_tab_$id")}
        UserScriptStore.clear(context, id)
        BrowserSessionStateStore.clearProfile(context, id)
        BrowserTabLibrary.clearProfile(context, id)
        BookmarkFoldersStore.clearProfile(context, id)
        SitePermissionStore.clearProfile(context, id)
    }

    fun lastUrl(context: Context, id: String): String? = prefs(context).getString(LAST_URL + id, null)
    fun saveLastUrl(context: Context, id: String, url: String) = prefs(context).edit {putString(LAST_URL + id, url)}

    data class SessionRestore(
        val urls: List<String>,
        val activeIndex: Int,
        val titles: List<String> = emptyList(),
        val lastUsed: List<Long> = emptyList(),
        val tabIds: List<String> = emptyList()
    )

    fun saveSession(
        context: Context,
        id: String,
        urls: List<String>,
        activeIndex: Int,
        titles: List<String> = emptyList(),
        lastUsed: List<Long> = emptyList(),
        tabIds: List<String> = emptyList()
    ) {
        val indexes = urls.indices.filter { urls[it].isNotBlank() }.take(MilaBrowserLimits.MAX_TABS_PER_PROFILE)
        val array = org.json.JSONArray()
        val titleArray = org.json.JSONArray()
        val recencyArray = org.json.JSONArray()
        val tabIdArray = org.json.JSONArray()
        indexes.forEach { index ->
            array.put(urls[index])
            titleArray.put(titles.getOrNull(index).orEmpty().take(100))
            recencyArray.put(lastUsed.getOrNull(index) ?: (index + 1L))
            tabIdArray.put(tabIds.getOrNull(index).orEmpty())
        }
        val activeCleanIndex = indexes.indexOf(activeIndex).takeIf { it >= 0 } ?: activeIndex.coerceIn(0, (indexes.size - 1).coerceAtLeast(0))
        prefs(context).edit(commit = true) {
                putString("tabs_$id", array.toString())
                .putString("tab_titles_$id", titleArray.toString())
                .putString("tab_recency_$id", recencyArray.toString())
                .putString("tab_ids_$id", tabIdArray.toString())
                .putInt("active_tab_$id", activeCleanIndex)
            }
    }

    fun session(context: Context, id: String): SessionRestore {
        val raw = prefs(context).getString("tabs_$id", null) ?: return SessionRestore(emptyList(), 0)
        val urls = runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.take(MilaBrowserLimits.MAX_TABS_PER_PROFILE)
        }.getOrDefault(emptyList())
        val titles = runCatching {
            val array = org.json.JSONArray(prefs(context).getString("tab_titles_$id", "[]"))
            (0 until array.length()).map { array.optString(it).take(100) }
        }.getOrDefault(emptyList())
        val recency = runCatching {
            val array = org.json.JSONArray(prefs(context).getString("tab_recency_$id", "[]"))
            (0 until array.length()).map { array.optLong(it, it + 1L) }
        }.getOrDefault(emptyList())
        val tabIds = runCatching {
            val array = org.json.JSONArray(prefs(context).getString("tab_ids_$id", "[]"))
            (0 until array.length()).map { array.optString(it).take(100) }
        }.getOrDefault(emptyList())
        val active = prefs(context).getInt("active_tab_$id", 0).coerceIn(0, (urls.size - 1).coerceAtLeast(0))
        return SessionRestore(urls, active, titles, recency, tabIds)
    }

    fun options(context: Context, id: String): BrowserOptions {
        val p = prefs(context)
        return BrowserOptions(
            javaScript = p.getBoolean("js_$id", BrowserSettingsEngine.globalBoolean(context, "default_js", true)),
            desktopMode = p.getBoolean("desktop_$id", BrowserSettingsEngine.globalBoolean(context, "default_desktop", false)),
            blockTrackers = p.getBoolean("trackers_$id", BrowserSettingsEngine.globalBoolean(context, "default_trackers", false)),
            loadImages = p.getBoolean("images_$id", BrowserSettingsEngine.globalBoolean(context, "default_images", true)),
            acceptCookies = p.getBoolean("cookies_$id", BrowserSettingsEngine.globalBoolean(context, "default_cookies", true)),
            thirdPartyCookies = p.getBoolean("thirdparty_$id", BrowserSettingsEngine.globalBoolean(context, "default_thirdparty", true)),
            allowPopups = p.getBoolean("popups_$id", BrowserSettingsEngine.globalBoolean(context, "default_popups", false)),
            safeBrowsing = p.getBoolean("safe_$id", BrowserSettingsEngine.globalBoolean(context, "default_safe", true)),
            allowAutoplay = p.getBoolean("autoplay_$id", BrowserSettingsEngine.globalBoolean(context, "default_autoplay", false)),
            zoomControls = p.getBoolean("zoomcontrols_$id", BrowserSettingsEngine.globalBoolean(context, "default_zoom_controls", true)),
            textZoom = p.getInt("zoom_$id", BrowserSettingsEngine.globalInt(context, "default_text_zoom", 100)).coerceIn(50, 200),
            fontFamilyPreset = BrowserFontCatalog.normalize(p.getString("font_family_$id", BrowserSettingsEngine.globalString(context, "default_font_family", "system")) ?: "system"),
            customUserAgent = p.getString("ua_$id", BrowserSettingsEngine.globalString(context, "default_custom_user_agent", "")) ?: "",
            userAgentPreset = p.getString("ua_preset_$id", null)
                ?: if (p.getBoolean("desktop_$id", BrowserSettingsEngine.globalBoolean(context, "default_desktop", false))) "desktop_chrome_windows"
                else (BrowserSettingsEngine.globalString(context, "default_user_agent", "android_chrome")),
            cacheMode = p.getString("cache_$id", BrowserSettingsEngine.globalString(context, "default_cache", "default")) ?: "default",
            searchEngine = SearchEngineCatalog.normalizeOverride(p.getString("search_engine_$id", "") ?: ""),
            searchSuggestions = p.getBoolean("suggestions_$id", BrowserSettingsEngine.globalBoolean(context, "search_suggestions", true)),
            restoreLastSession = p.getBoolean("restore_session_$id", BrowserSettingsEngine.globalBoolean(context, "restore_last_session", true)),
            useSystemAutofill = p.getBoolean("autofill_$id", BrowserSettingsEngine.globalBoolean(context, "system_autofill", true)),
            translationLanguage = LanguageCatalog.normalize(p.getString("translate_language_$id", BrowserSettingsEngine.globalString(context, "translation_language", "en")) ?: "en"),
            blockedHosts = p.getString("blocked_hosts_$id", "") ?: "",
            customCss = p.getString("custom_css_$id", "") ?: "",
            darkWebPages = p.getBoolean("dark_pages_$id", BrowserSettingsEngine.globalBoolean(context, "default_dark_pages", false)),
            homeWallpaper = p.getString("wallpaper_$id", "") ?: "",
            reduceMotion = p.getBoolean("motion_$id", BrowserSettingsEngine.globalBoolean(context, "default_reduce_motion", true)),
            removeTransitions = p.getBoolean("transitions_$id", BrowserSettingsEngine.globalBoolean(context, "default_remove_transitions", false)),
            removeVisualEffects = p.getBoolean("visual_effects_$id", BrowserSettingsEngine.globalBoolean(context, "default_remove_visual_effects", false)),
            lightweightPages = p.getBoolean("lightweight_$id", BrowserSettingsEngine.globalBoolean(context, "default_lightweight_pages", true)),
            disableWebsiteCss = p.getBoolean("disable_css_$id", BrowserSettingsEngine.globalBoolean(context, "default_disable_website_css", false))
        )
    }

    fun saveOptions(context: Context, id: String, o: BrowserOptions) {
        prefs(context).edit(commit = true) {
            fun bool(key: String, value: Boolean, default: Boolean) {
                if (value == default) remove("$key$id") else putBoolean("$key$id", value)
            }
            fun string(key: String, value: String, default: String = "") {
                if (value == default) remove("$key$id") else putString("$key$id", value)
            }
            fun int(key: String, value: Int, default: Int) {
                if (value == default) remove("$key$id") else putInt("$key$id", value)
            }

            // Only persist profile overrides. Matching the app default removes the
            // profile key so future global changes continue to flow through.
            bool("js_", o.javaScript, BrowserSettingsEngine.globalBoolean(context, "default_js", true))
            bool("desktop_", o.desktopMode, BrowserSettingsEngine.globalBoolean(context, "default_desktop", false))
            bool("trackers_", o.blockTrackers, BrowserSettingsEngine.globalBoolean(context, "default_trackers", false))
            bool("images_", o.loadImages, BrowserSettingsEngine.globalBoolean(context, "default_images", true))
            bool("cookies_", o.acceptCookies, BrowserSettingsEngine.globalBoolean(context, "default_cookies", true))
            bool("thirdparty_", o.thirdPartyCookies, BrowserSettingsEngine.globalBoolean(context, "default_thirdparty", true))
            bool("popups_", o.allowPopups, BrowserSettingsEngine.globalBoolean(context, "default_popups", false))
            bool("safe_", o.safeBrowsing, BrowserSettingsEngine.globalBoolean(context, "default_safe", true))
            bool("autoplay_", o.allowAutoplay, BrowserSettingsEngine.globalBoolean(context, "default_autoplay", false))
            bool("zoomcontrols_", o.zoomControls, BrowserSettingsEngine.globalBoolean(context, "default_zoom_controls", true))
            int("zoom_", o.textZoom, BrowserSettingsEngine.globalInt(context, "default_text_zoom", 100))
            string("font_family_", BrowserFontCatalog.normalize(o.fontFamilyPreset), BrowserSettingsEngine.globalString(context, "default_font_family", "system"))
            string("ua_", o.customUserAgent.trim(), BrowserSettingsEngine.globalString(context, "default_custom_user_agent", ""))
            string("ua_preset_", o.userAgentPreset, BrowserSettingsEngine.globalString(context, "default_user_agent", "android_chrome"))
            string("cache_", o.cacheMode, BrowserSettingsEngine.globalString(context, "default_cache", "default"))
            string("search_engine_", o.searchEngine)
            bool("suggestions_", o.searchSuggestions, BrowserSettingsEngine.globalBoolean(context, "search_suggestions", true))
            bool("restore_session_", o.restoreLastSession, BrowserSettingsEngine.globalBoolean(context, "restore_last_session", true))
            bool("autofill_", o.useSystemAutofill, BrowserSettingsEngine.globalBoolean(context, "system_autofill", true))
            string("translate_language_", LanguageCatalog.normalize(o.translationLanguage), BrowserSettingsEngine.globalString(context, "translation_language", "en"))
            string("blocked_hosts_", o.blockedHosts.trim())
            string("custom_css_", o.customCss)
            bool("dark_pages_", o.darkWebPages, BrowserSettingsEngine.globalBoolean(context, "default_dark_pages", false))
            string("wallpaper_", o.homeWallpaper, BrowserSettingsEngine.globalString(context, "home_wallpaper", ""))
            bool("motion_", o.reduceMotion, BrowserSettingsEngine.globalBoolean(context, "default_reduce_motion", true))
            bool("transitions_", o.removeTransitions, BrowserSettingsEngine.globalBoolean(context, "default_remove_transitions", false))
            bool("visual_effects_", o.removeVisualEffects, BrowserSettingsEngine.globalBoolean(context, "default_remove_visual_effects", false))
            bool("lightweight_", o.lightweightPages, BrowserSettingsEngine.globalBoolean(context, "default_lightweight_pages", true))
            bool("disable_css_", o.disableWebsiteCss, BrowserSettingsEngine.globalBoolean(context, "default_disable_website_css", false))
            // Every profile has 20 retained tabs and exactly 5 warm renderers.
            remove("max_open_tabs_$id")
        }
    }

    fun resetOptions(context: Context, id: String) {
        prefs(context).edit {
            listOf("js_", "desktop_", "trackers_", "home_", "images_", "cookies_", "thirdparty_", "popups_", "safe_", "autoplay_", "zoomcontrols_", "zoom_", "font_family_", "ua_", "ua_preset_", "cache_", "search_engine_", "search_url_", "blocked_hosts_", "custom_css_", "dark_pages_", "wallpaper_", "motion_", "suggestions_", "restore_session_", "autofill_", "translate_language_", "max_open_tabs_", "transitions_", "visual_effects_", "lightweight_", "disable_css_")
                .forEach { remove(it + id) }
        }
    }

    fun bookmarks(context: Context, id: String): List<String> =
        BookmarkFoldersStore.list(context, id).map { it.url }

    fun addBookmark(context: Context, id: String, url: String, title: String = "") {
        BookmarkFoldersStore.add(context, id, url, title)
    }

    fun removeBookmark(context: Context, id: String, url: String) {
        BookmarkFoldersStore.remove(context, id, url)
    }
    data class HistoryEntry(val url: String, val title: String, val time: Long)

    fun addHistory(context: Context, id: String, url: String, title: String = "") {
        if (!url.startsWith("http")) return
        val p = prefs(context)
        val key = "history_$id"
        val values = p.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        values.removeAll { it.split('|', limit = 3).getOrNull(1) == url }
        values.add("${System.currentTimeMillis()}|$url|${title.replace('|', ' ').take(160)}")
        while (values.size > 120) {
            values.minByOrNull { it.substringBefore('|').toLongOrNull() ?: 0L }?.let(values::remove)
        }
        p.edit {putStringSet(key, values)}
    }

    fun historyEntries(context: Context, id: String): List<HistoryEntry> =
        prefs(context).getStringSet("history_$id", emptySet()).orEmpty()
            .mapNotNull { raw ->
                val parts = raw.split('|', limit = 3)
                val time = parts.getOrNull(0)?.toLongOrNull() ?: 0L
                val url = parts.getOrNull(1) ?: return@mapNotNull null
                val title = parts.getOrNull(2).orEmpty().ifBlank { url.toUri().host.orEmpty().removePrefix("www.") }
                HistoryEntry(url, title, time)
            }.sortedByDescending { it.time }

    data class QuickLink(val title: String, val url: String)

    private fun quickLinkIdentity(url: String): String {
        val uri = runCatching { url.toUri() }.getOrNull() ?: return url.trim()
        val scheme = uri.scheme?.lowercase(java.util.Locale.ROOT) ?: return url.trim()
        val host = uri.host?.lowercase(java.util.Locale.ROOT)?.removePrefix("www.") ?: return url.trim()
        val port = when {
            uri.port < 0 -> ""
            scheme == "http" && uri.port == 80 -> ""
            scheme == "https" && uri.port == 443 -> ""
            else -> ":${uri.port}"
        }
        val path = uri.encodedPath.orEmpty().ifBlank { "/" }.trimEnd('/').ifBlank { "/" }
        val query = uri.encodedQuery?.takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()
        return "$scheme://$host$port$path$query"
    }

    fun quickLinks(context: Context, id: String): List<QuickLink> {
        val raw = prefs(context).getString("quick_links_$id", null)
        if (raw == null) return listOf(
            QuickLink("ChatGPT", "https://chatgpt.com"),
            QuickLink("Google", "https://www.google.com"),
            QuickLink("YouTube", "https://www.youtube.com"),
            QuickLink("Gmail", "https://mail.google.com"),
            QuickLink("WhatsApp", "https://web.whatsapp.com"),
            QuickLink("Instagram", "https://www.instagram.com"),
            QuickLink("Facebook", "https://www.facebook.com"),
            QuickLink("Reddit", "https://www.reddit.com")
        )
        return runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                val url = item.optString("url", "")
                if (!url.startsWith("https://") && !url.startsWith("http://")) return@mapNotNull null
                QuickLink(item.optString("title", url.toUri().host.orEmpty()), url)
            }.distinctBy { quickLinkIdentity(it.url) }.take(24)
        }.getOrDefault(emptyList())
    }

    fun saveQuickLinks(context: Context, id: String, links: List<QuickLink>) {
        val array = org.json.JSONArray()
        links.distinctBy { quickLinkIdentity(it.url) }.take(24).forEach { link ->
            array.put(org.json.JSONObject().put("title", link.title.take(32)).put("url", link.url))
        }
        prefs(context).edit {putString("quick_links_$id", array.toString())}
    }

    fun addQuickLink(context: Context, id: String, title: String, url: String) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        val identity = quickLinkIdentity(url)
        val current = quickLinks(context, id).filterNot { quickLinkIdentity(it.url) == identity }.toMutableList()
        current.add(0, QuickLink(title.trim().ifBlank { url.toUri().host.orEmpty() }.take(32), url))
        saveQuickLinks(context, id, current)
    }

    fun removeQuickLink(context: Context, id: String, url: String) {
        val identity = quickLinkIdentity(url)
        saveQuickLinks(context, id, quickLinks(context, id).filterNot { quickLinkIdentity(it.url) == identity })
    }

    fun removeHistory(context: Context, id: String, url: String) {
        val p = prefs(context)
        val key = "history_$id"
        val values = p.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        values.removeAll { it.split('|', limit = 3).getOrNull(1) == url }
        p.edit {putStringSet(key, values)}
    }

    fun clearHistory(context: Context, id: String) {
        prefs(context).edit {remove("history_$id").remove(LAST_URL + id)}
    }

    /** Clear stored browsing sessions and site decisions without deleting bookmarks or profile settings. */
    fun clearSession(context: Context, id: String) {
        prefs(context).edit {
            remove("tabs_$id").remove("tab_titles_$id").remove("tab_recency_$id")
                .remove("tab_ids_$id").remove("active_tab_$id")
        }
        BrowserSessionStateStore.clearProfile(context, id)
        BrowserTabLibrary.clearProfile(context, id)
        SitePermissionStore.clearProfile(context, id)
    }

    fun history(context: Context, id: String): List<String> = historyEntries(context, id).map { it.url }
    private fun prefs(context: Context) = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
}


internal object ProfileOrderPolicy {
    /** Move a dragged ID immediately before or after the target; unknown/self drops are no-ops. */
    fun move(ids: List<String>, movingId: String, targetId: String, after: Boolean): List<String> {
        if (movingId == targetId || movingId !in ids || targetId !in ids) return ids
        val result = ids.toMutableList()
        result.remove(movingId)
        val targetIndex = result.indexOf(targetId)
        if (targetIndex < 0) return ids
        result.add((targetIndex + if (after) 1 else 0).coerceIn(0, result.size), movingId)
        return result
    }
}

internal object ProfileSortPolicy {
    private val alpha = compareBy<BrowserProfile> { it.title.trim().lowercase(java.util.Locale.ROOT) }.thenBy { it.id }
    private val newest = compareByDescending<BrowserProfile> { it.createdAt }
        .thenBy { it.title.trim().lowercase(java.util.Locale.ROOT) }.thenBy { it.id }

    fun sort(profiles: List<BrowserProfile>, mode: String, manualOrder: List<String>): List<BrowserProfile> = when (mode) {
        "az" -> profiles.sortedWith(alpha)
        "za" -> profiles.sortedWith(alpha.reversed())
        "oldest" -> profiles.sortedWith(compareBy<BrowserProfile> { it.createdAt }
            .thenBy { it.title.trim().lowercase(java.util.Locale.ROOT) }.thenBy { it.id })
        "recent" -> profiles.sortedWith(compareByDescending<BrowserProfile> { it.lastUsedAt > 0L }
            .thenByDescending { it.lastUsedAt }.thenByDescending { it.createdAt }
            .thenBy { it.title.trim().lowercase(java.util.Locale.ROOT) }.thenBy { it.id })
        "least_recent" -> profiles.sortedWith(compareBy<BrowserProfile> { it.lastUsedAt > 0L }
            .thenBy { it.lastUsedAt }.thenBy { it.createdAt }
            .thenBy { it.title.trim().lowercase(java.util.Locale.ROOT) }.thenBy { it.id })
        "most_used" -> profiles.sortedWith(compareByDescending<BrowserProfile> { it.openCount }
            .thenByDescending { it.lastUsedAt }.thenBy { it.title.trim().lowercase(java.util.Locale.ROOT) }.thenBy { it.id })
        "least_used" -> profiles.sortedWith(compareBy<BrowserProfile> { it.openCount }
            .thenBy { it.lastUsedAt }.thenBy { it.title.trim().lowercase(java.util.Locale.ROOT) }.thenBy { it.id })
        "color" -> profiles.sortedWith(compareBy<BrowserProfile> { it.colorIndex }
            .thenBy { it.title.trim().lowercase(java.util.Locale.ROOT) }.thenBy { it.id })
        "manual" -> {
            val rank = manualOrder.withIndex().associate { it.value to it.index }
            profiles.sortedWith(compareBy<BrowserProfile> { rank[it.id] ?: Int.MAX_VALUE }
                .thenByDescending { it.createdAt }
                .thenBy { it.title.trim().lowercase(java.util.Locale.ROOT) }
                .thenBy { it.id })
        }
        else -> profiles.sortedWith(newest)
    }
}

object AppPrefs {
    private const val PREFS = "mila_browse_settings"
    private fun prefs(context: Context) = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
    fun string(context: Context, key: String, fallback: String) = prefs(context).getString(key, fallback) ?: fallback
    fun bool(context: Context, key: String, fallback: Boolean) = prefs(context).getBoolean(key, fallback)
    fun int(context: Context, key: String, fallback: Int) = prefs(context).getInt(key, fallback)
    fun putString(context: Context, key: String, value: String) = prefs(context).edit(commit = true) {putString(key, value)}
    fun putBool(context: Context, key: String, value: Boolean) = prefs(context).edit(commit = true) {putBoolean(key, value)}
    fun putInt(context: Context, key: String, value: Int) = prefs(context).edit(commit = true) {putInt(key, value)}
    fun defaultStartPage(context: Context): String = "mila://home"
    fun searchUrl(context: Context, query: String): String = SearchEngineCatalog.url(
        string(context, "search_engine", SearchEngineCatalog.DEFAULT_ID), query
    )

    fun searchUrl(context: Context, query: String, options: BrowserOptions): String = SearchEngineCatalog.url(
        options.searchEngine.ifBlank { string(context, "search_engine", SearchEngineCatalog.DEFAULT_ID) }, query
    )

}
