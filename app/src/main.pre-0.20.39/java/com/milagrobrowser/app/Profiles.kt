package com.milagrobrowser.app

import androidx.core.content.edit
import androidx.core.net.toUri
import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID

data class BrowserProfile(
    val id: String,
    val title: String,
    val colorIndex: Int,
    val icon: String = "google",
    val iconUri: String? = null,
    val iconTitle: String? = null
)

data class BrowserOptions(
    val javaScript: Boolean = true,
    val desktopMode: Boolean = false,
    val blockTrackers: Boolean = false,
    val customHomePage: String = "",
    val loadImages: Boolean = true,
    val acceptCookies: Boolean = true,
    val thirdPartyCookies: Boolean = true,
    val allowPopups: Boolean = false,
    val safeBrowsing: Boolean = true,
    val allowAutoplay: Boolean = false,
    val zoomControls: Boolean = true,
    val textZoom: Int = 100,
    val customUserAgent: String = "",
    val userAgentPreset: String = "android_chrome",
    val cacheMode: String = "default",
    val searchEngine: String = "",
    val customSearchUrl: String = "",
    val blockedHosts: String = "",
    val customCss: String = "",
    val darkWebPages: Boolean = false,
    val homeWallpaper: String = "",
    val reduceMotion: Boolean = true
)

object Profiles {
    const val MAX_PROFILES = 20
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

    fun all(context: Context): List<BrowserProfile> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val storedIds = prefs.getStringSet(IDS, emptySet()).orEmpty()
        // StringSet storage has no artificial profile-count ceiling. IDs are stable
        // and each ID is also the Android WebView profile name.
        return storedIds.mapNotNull { id ->
            val storedTitle = prefs.getString(TITLE + id, null) ?: return@mapNotNull null
            val title = if (id == DEFAULT_PROFILE_ID && storedTitle == "ChatGPT 1") {
                prefs.edit {putString(TITLE + id, "ChatGPT")}
                "ChatGPT"
            } else storedTitle
            BrowserProfile(
                id = id,
                title = title,
                colorIndex = prefs.getInt(COLOR + id, 0),
                icon = ProfileIconCatalog.normalize(prefs.getString(ICON + id, ProfileIconCatalog.suggestedForTitle(title)) ?: "google"),
                iconUri = prefs.getString(ICON_URI + id, null),
                iconTitle = prefs.getString(ICON_TITLE + id, null)
            )
        }.sortedBy { it.title.lowercase() }
    }

    fun ensureFallbackProfile(context: Context, title: String = "ChatGPT"): BrowserProfile = synchronized(mutationLock) {
        val existing = all(context).firstOrNull { it.id == DEFAULT_PROFILE_ID }
        if (existing != null) return@synchronized existing
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(IDS, emptySet()).orEmpty().toMutableSet()
        check(ids.size < MAX_PROFILES) { "Mila Browse supports up to $MAX_PROFILES profiles." }
        ids.add(DEFAULT_PROFILE_ID)
        val defaultIcon = "chatgpt"
        val profile = BrowserProfile(DEFAULT_PROFILE_ID, title, 0, defaultIcon)
        prefs.edit(commit = true) {
            putStringSet(IDS, ids)
                .putString(TITLE + DEFAULT_PROFILE_ID, title)
                .putInt(COLOR + DEFAULT_PROFILE_ID, 0)
                .putString(ICON + DEFAULT_PROFILE_ID, defaultIcon)
        }
        profile
    }

    fun create(
        context: Context,
        title: String,
        colorIndex: Int? = null,
        icon: String? = null
    ): BrowserProfile = synchronized(mutationLock) {
        val cleanTitle = title.trim().take(36).ifBlank { "New profile" }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(IDS, emptySet()).orEmpty().toMutableSet()
        check(ids.size < MAX_PROFILES) { "Mila Browse supports up to $MAX_PROFILES profiles." }
        var id: String
        do {
            id = "mila_" + UUID.randomUUID().toString().replace("-", "")
        } while (ids.contains(id))
        ids.add(id)
        val color = (colorIndex ?: (ids.size - 1) % Palette.ACCENTS.size).coerceIn(Palette.ACCENTS.indices)
        val chosenIcon = ProfileIconCatalog.normalize(icon ?: ProfileIconCatalog.suggestedForTitle(cleanTitle))
        prefs.edit(commit = true) {
            putStringSet(IDS, ids)
                .putString(TITLE + id, cleanTitle)
                .putInt(COLOR + id, color)
                .putString(ICON + id, chosenIcon)
        }
        BrowserProfile(id, cleanTitle, color, chosenIcon)
    }

    fun rename(context: Context, profile: BrowserProfile, newTitle: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(TITLE + profile.id, newTitle.trim().take(36))}
    }

    fun setColor(context: Context, id: String, colorIndex: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putInt(COLOR + id, colorIndex.coerceIn(Palette.ACCENTS.indices))}
    }

    fun setIcon(context: Context, id: String, icon: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(ICON + id, ProfileIconCatalog.normalize(icon))
                .remove(ICON_URI + id)
                .remove(ICON_TITLE + id)
        }
    }

    fun setIconUri(context: Context, id: String, uri: String?, pageTitle: String? = null) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            if (uri.isNullOrBlank()) remove(ICON_URI + id) else putString(ICON_URI + id, uri)
            if (pageTitle.isNullOrBlank()) remove(ICON_TITLE + id) else putString(ICON_TITLE + id, pageTitle.trim().take(100))
        }
    }

    fun removeMetadata(context: Context, id: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(IDS, emptySet()).orEmpty().toMutableSet()
        ids.remove(id)
        prefs.edit { putStringSet(IDS, ids).remove(TITLE + id).remove(COLOR + id).remove(ICON + id).remove(ICON_URI + id).remove(ICON_TITLE + id).remove("artwork_$id").remove(HOME + id).remove(LAST_URL + id)
            listOf("js_", "desktop_", "images_", "thirdparty_", "cookies_", "zoom_", "ua_", "motion_", "autoplay_", "popups_", "trackers_", "safe_", "zoomcontrols_", "ua_preset_", "cache_", "css_", "script_", "blocked_", "home_", "search_engine_", "search_url_", "blocked_hosts_", "custom_css_", "dark_pages_", "wallpaper_", "max_open_tabs_").forEach { remove(it + id) }
            remove("bookmarks_$id").remove("history_$id").remove("quick_links_$id")
            .remove("tabs_$id").remove("tab_titles_$id").remove("tab_recency_$id").remove("active_tab_$id")}
        UserScriptStore.clear(context, id)
    }

    fun lastUrl(context: Context, id: String): String? = prefs(context).getString(LAST_URL + id, null)
    fun saveLastUrl(context: Context, id: String, url: String) = prefs(context).edit {putString(LAST_URL + id, url)}

    data class SessionRestore(
        val urls: List<String>,
        val activeIndex: Int,
        val titles: List<String> = emptyList(),
        val lastUsed: List<Long> = emptyList()
    )

    fun saveSession(
        context: Context,
        id: String,
        urls: List<String>,
        activeIndex: Int,
        titles: List<String> = emptyList(),
        lastUsed: List<Long> = emptyList()
    ) {
        val indexes = urls.indices.filter { urls[it].isNotBlank() }.take(20)
        val array = org.json.JSONArray()
        val titleArray = org.json.JSONArray()
        val recencyArray = org.json.JSONArray()
        indexes.forEach { index ->
            array.put(urls[index])
            titleArray.put(titles.getOrNull(index).orEmpty().take(100))
            recencyArray.put(lastUsed.getOrNull(index) ?: (index + 1L))
        }
        val activeCleanIndex = indexes.indexOf(activeIndex).takeIf { it >= 0 } ?: activeIndex.coerceIn(0, (indexes.size - 1).coerceAtLeast(0))
        prefs(context).edit {
                putString("tabs_$id", array.toString())
                .putString("tab_titles_$id", titleArray.toString())
                .putString("tab_recency_$id", recencyArray.toString())
                .putInt("active_tab_$id", activeCleanIndex)
            }
    }

    fun session(context: Context, id: String): SessionRestore {
        val raw = prefs(context).getString("tabs_$id", null) ?: return SessionRestore(emptyList(), 0)
        val urls = runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.take(20)
        }.getOrDefault(emptyList())
        val titles = runCatching {
            val array = org.json.JSONArray(prefs(context).getString("tab_titles_$id", "[]"))
            (0 until array.length()).map { array.optString(it).take(100) }
        }.getOrDefault(emptyList())
        val recency = runCatching {
            val array = org.json.JSONArray(prefs(context).getString("tab_recency_$id", "[]"))
            (0 until array.length()).map { array.optLong(it, it + 1L) }
        }.getOrDefault(emptyList())
        val active = prefs(context).getInt("active_tab_$id", 0).coerceIn(0, (urls.size - 1).coerceAtLeast(0))
        return SessionRestore(urls, active, titles, recency)
    }

    fun options(context: Context, id: String): BrowserOptions {
        val p = prefs(context)
        val g = context.getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE)
        return BrowserOptions(
            javaScript = p.getBoolean("js_$id", g.getBoolean("default_js", true)),
            desktopMode = p.getBoolean("desktop_$id", g.getBoolean("default_desktop", false)),
            blockTrackers = p.getBoolean("trackers_$id", g.getBoolean("default_trackers", false)),
            customHomePage = p.getString("home_$id", "") ?: "",
            loadImages = p.getBoolean("images_$id", g.getBoolean("default_images", true)),
            acceptCookies = p.getBoolean("cookies_$id", g.getBoolean("default_cookies", true)),
            thirdPartyCookies = p.getBoolean("thirdparty_$id", g.getBoolean("default_thirdparty", true)),
            allowPopups = p.getBoolean("popups_$id", g.getBoolean("default_popups", false)),
            safeBrowsing = p.getBoolean("safe_$id", g.getBoolean("default_safe", true)),
            allowAutoplay = p.getBoolean("autoplay_$id", g.getBoolean("default_autoplay", false)),
            zoomControls = p.getBoolean("zoomcontrols_$id", g.getBoolean("default_zoom_controls", true)),
            textZoom = p.getInt("zoom_$id", g.getInt("default_text_zoom", 100)).coerceIn(50, 200),
            customUserAgent = p.getString("ua_$id", g.getString("default_custom_user_agent", "") ?: "") ?: "",
            userAgentPreset = p.getString("ua_preset_$id", null)
                ?: if (p.getBoolean("desktop_$id", g.getBoolean("default_desktop", false))) "desktop_chrome_windows"
                else (g.getString("default_user_agent", "android_chrome") ?: "android_chrome"),
            cacheMode = p.getString("cache_$id", g.getString("default_cache", "default")) ?: "default",
            searchEngine = p.getString("search_engine_$id", "") ?: "",
            customSearchUrl = p.getString("search_url_$id", "") ?: "",
            blockedHosts = p.getString("blocked_hosts_$id", "") ?: "",
            customCss = p.getString("custom_css_$id", "") ?: "",
            darkWebPages = p.getBoolean("dark_pages_$id", g.getBoolean("default_dark_pages", false)),
            homeWallpaper = p.getString("wallpaper_$id", "") ?: "",
            reduceMotion = p.getBoolean("motion_$id", g.getBoolean("default_reduce_motion", true))
        )
    }

    fun saveOptions(context: Context, id: String, o: BrowserOptions) {
        val global = context.getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE)
        prefs(context).edit {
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
            bool("js_", o.javaScript, global.getBoolean("default_js", true))
            bool("desktop_", o.desktopMode, global.getBoolean("default_desktop", false))
            bool("trackers_", o.blockTrackers, global.getBoolean("default_trackers", false))
            bool("images_", o.loadImages, global.getBoolean("default_images", true))
            bool("cookies_", o.acceptCookies, global.getBoolean("default_cookies", true))
            bool("thirdparty_", o.thirdPartyCookies, global.getBoolean("default_thirdparty", true))
            bool("popups_", o.allowPopups, global.getBoolean("default_popups", false))
            bool("safe_", o.safeBrowsing, global.getBoolean("default_safe", true))
            bool("autoplay_", o.allowAutoplay, global.getBoolean("default_autoplay", false))
            bool("zoomcontrols_", o.zoomControls, global.getBoolean("default_zoom_controls", true))
            int("zoom_", o.textZoom, global.getInt("default_text_zoom", 100))
            string("home_", o.customHomePage)
            string("ua_", o.customUserAgent.trim(), global.getString("default_custom_user_agent", "") ?: "")
            string("ua_preset_", o.userAgentPreset, global.getString("default_user_agent", "android_chrome") ?: "android_chrome")
            string("cache_", o.cacheMode, global.getString("default_cache", "default") ?: "default")
            string("search_engine_", o.searchEngine)
            string("search_url_", o.customSearchUrl.trim())
            string("blocked_hosts_", o.blockedHosts.trim())
            string("custom_css_", o.customCss)
            bool("dark_pages_", o.darkWebPages, global.getBoolean("default_dark_pages", false))
            string("wallpaper_", o.homeWallpaper, global.getString("home_wallpaper", "") ?: "")
            bool("motion_", o.reduceMotion, global.getBoolean("default_reduce_motion", true))
            // Every profile has 20 retained tabs and exactly 5 warm renderers.
            remove("max_open_tabs_$id")
        }
    }

    fun resetOptions(context: Context, id: String) {
        prefs(context).edit {
            listOf("js_", "desktop_", "trackers_", "home_", "images_", "cookies_", "thirdparty_", "popups_", "safe_", "autoplay_", "zoomcontrols_", "zoom_", "ua_", "ua_preset_", "cache_", "search_engine_", "search_url_", "blocked_hosts_", "custom_css_", "dark_pages_", "wallpaper_", "motion_", "max_open_tabs_")
                .forEach { remove(it + id) }
        }
    }

    fun bookmarks(context: Context, id: String): List<String> = prefs(context).getStringSet("bookmarks_$id", emptySet()).orEmpty().toList().sorted()
    fun addBookmark(context: Context, id: String, url: String) {
        val p = prefs(context); val values = p.getStringSet("bookmarks_$id", emptySet()).orEmpty().toMutableSet(); values.add(url); p.edit {putStringSet("bookmarks_$id", values)}
    }
    fun removeBookmark(context: Context, id: String, url: String) {
        val p = prefs(context); val values = p.getStringSet("bookmarks_$id", emptySet()).orEmpty().toMutableSet(); values.remove(url); p.edit {putStringSet("bookmarks_$id", values)}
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
    fun history(context: Context, id: String): List<String> = historyEntries(context, id).map { it.url }
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

object AppPrefs {
    private const val PREFS = "mila_browse_settings"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun string(context: Context, key: String, fallback: String) = prefs(context).getString(key, fallback) ?: fallback
    fun bool(context: Context, key: String, fallback: Boolean) = prefs(context).getBoolean(key, fallback)
    fun int(context: Context, key: String, fallback: Int) = prefs(context).getInt(key, fallback)
    fun putString(context: Context, key: String, value: String) = prefs(context).edit {putString(key, value)}
    fun putBool(context: Context, key: String, value: Boolean) = prefs(context).edit {putBoolean(key, value)}
    fun putInt(context: Context, key: String, value: Int) = prefs(context).edit {putInt(key, value)}
    fun defaultStartPage(context: Context): String = "mila://home"
    fun searchUrl(context: Context, query: String): String {
        val encoded = Uri.encode(query)
        val template = string(context, "custom_search_url", "")
        if (string(context, "search_engine", "google") == "custom" && template.contains("%s")) return template.replace("%s", encoded)
        return when (string(context, "search_engine", "google")) {
            "duckduckgo" -> "https://duckduckgo.com/?q=$encoded"
            "brave" -> "https://search.brave.com/search?q=$encoded"
            "bing" -> "https://www.bing.com/search?q=$encoded"
            "startpage" -> "https://www.startpage.com/sp/search?query=$encoded"
            "qwant" -> "https://www.qwant.com/?q=$encoded"
            "ecosia" -> "https://www.ecosia.org/search?q=$encoded"
            else -> "https://www.google.com/search?q=$encoded"
        }
    }

    fun searchUrl(context: Context, query: String, options: BrowserOptions): String {
        val encoded = Uri.encode(query)
        val engine = options.searchEngine.ifBlank { string(context, "search_engine", "google") }
        val template = options.customSearchUrl.ifBlank { string(context, "custom_search_url", "") }
        if (engine == "custom" && template.contains("%s")) return template.replace("%s", encoded)
        return when (engine) {
            "duckduckgo" -> "https://duckduckgo.com/?q=$encoded"
            "brave" -> "https://search.brave.com/search?q=$encoded"
            "bing" -> "https://www.bing.com/search?q=$encoded"
            "startpage" -> "https://www.startpage.com/sp/search?query=$encoded"
            "qwant" -> "https://www.qwant.com/?q=$encoded"
            "ecosia" -> "https://www.ecosia.org/search?q=$encoded"
            else -> "https://www.google.com/search?q=$encoded"
        }
    }

}
