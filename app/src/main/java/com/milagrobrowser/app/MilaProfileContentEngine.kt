package com.milagrobrowser.app

import android.content.Context
import androidx.core.content.edit
import java.net.URI
import java.util.Locale

/**
 * Owns profile-local user content: bookmarks, recent visits and Quick Access links.
 *
 * BookmarkFoldersStore remains the structured bookmark/folder persistence adapter;
 * recent visits and Quick Access retain their existing SharedPreferences keys and
 * wire formats. Profiles delegates to this engine so screen code has one content API.
 */
internal object MilaProfileContentEngine {
    private const val PROFILE_PREFERENCES = "mila_browse_profiles"
    private const val HISTORY_LIMIT = 120
    private const val QUICK_LINK_LIMIT = 24
    private const val HISTORY_TITLE_LIMIT = 160
    private const val QUICK_LINK_TITLE_LIMIT = 32

    private fun preferences(context: Context) =
        MilaPreferences.get(context, PROFILE_PREFERENCES, Context.MODE_PRIVATE)

    fun isWebUrl(raw: String): Boolean {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        return (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) &&
            !uri.host.isNullOrBlank()
    }

    /** Normalized host/path identity for Quick Access de-duplication. */
    fun quickLinkIdentity(rawUrl: String): String {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return rawUrl.trim()
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return rawUrl.trim()
        val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return rawUrl.trim()
        val port = when {
            uri.port < 0 -> ""
            scheme == "http" && uri.port == 80 -> ""
            scheme == "https" && uri.port == 443 -> ""
            else -> ":${uri.port}"
        }
        val path = uri.rawPath.orEmpty().ifBlank { "/" }.trimEnd('/').ifBlank { "/" }
        val query = uri.rawQuery?.takeIf(String::isNotBlank)?.let { "?$it" }.orEmpty()
        return "$scheme://$host$port$path$query"
    }

    fun bookmarks(context: Context, profileId: String): List<String> =
        BookmarkFoldersStore.list(context, profileId).map { it.url }

    fun addBookmark(context: Context, profileId: String, url: String, title: String = "") {
        BookmarkFoldersStore.add(context, profileId, url, title)
    }

    fun removeBookmark(context: Context, profileId: String, url: String) {
        BookmarkFoldersStore.remove(context, profileId, url)
    }

    fun addHistory(context: Context, profileId: String, url: String, title: String = "") {
        if (profileId.isBlank() || !isWebUrl(url)) return
        val prefs = preferences(context)
        val key = "history_$profileId"
        val values = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        values.removeAll { historyUrl(it) == url }
        values.add("${System.currentTimeMillis()}|$url|${title.replace('|', ' ').take(HISTORY_TITLE_LIMIT)}")
        while (values.size > HISTORY_LIMIT) {
            values.minByOrNull { historyTime(it) }?.let(values::remove) ?: break
        }
        prefs.edit { putStringSet(key, values) }
    }

    fun historyEntries(context: Context, profileId: String): List<Profiles.HistoryEntry> =
        preferences(context).getStringSet("history_$profileId", emptySet()).orEmpty()
            .mapNotNull(::parseHistoryEntry)
            .sortedByDescending { it.time }

    fun parseHistoryEntry(raw: String): Profiles.HistoryEntry? {
        val parts = raw.split('|', limit = 3)
        val time = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        val url = parts.getOrNull(1)?.takeIf(::isWebUrl) ?: return null
        val title = parts.getOrNull(2).orEmpty().ifBlank {
            runCatching { URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")
        }
        return Profiles.HistoryEntry(url, title, time)
    }

    private fun historyUrl(raw: String): String? = raw.split('|', limit = 3).getOrNull(1)

    private fun historyTime(raw: String): Long =
        raw.substringBefore('|').toLongOrNull() ?: 0L

    fun quickLinks(context: Context, profileId: String): List<Profiles.QuickLink> {
        val raw = preferences(context).getString("quick_links_$profileId", null)
        if (raw == null) return defaultQuickLinks()
        return runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val url = item.optString("url", "")
                if (!isWebUrl(url)) return@mapNotNull null
                Profiles.QuickLink(item.optString("title", URI(url).host.orEmpty()), url)
            }.distinctBy { quickLinkIdentity(it.url) }.take(QUICK_LINK_LIMIT)
        }.getOrDefault(emptyList())
    }

    private fun defaultQuickLinks() = listOf(
        Profiles.QuickLink("ChatGPT", "https://chatgpt.com"),
        Profiles.QuickLink("Google", "https://www.google.com"),
        Profiles.QuickLink("YouTube", "https://www.youtube.com"),
        Profiles.QuickLink("Gmail", "https://mail.google.com"),
        Profiles.QuickLink("WhatsApp", "https://web.whatsapp.com"),
        Profiles.QuickLink("Instagram", "https://www.instagram.com"),
        Profiles.QuickLink("Facebook", "https://www.facebook.com"),
        Profiles.QuickLink("Reddit", "https://www.reddit.com")
    )

    fun saveQuickLinks(context: Context, profileId: String, links: List<Profiles.QuickLink>) {
        require(profileId.isNotBlank()) { "Profile ID is empty" }
        val array = org.json.JSONArray()
        links.filter { isWebUrl(it.url) }
            .distinctBy { quickLinkIdentity(it.url) }
            .take(QUICK_LINK_LIMIT)
            .forEach { link ->
                array.put(org.json.JSONObject()
                    .put("title", link.title.trim().take(QUICK_LINK_TITLE_LIMIT))
                    .put("url", link.url))
            }
        preferences(context).edit { putString("quick_links_$profileId", array.toString()) }
    }

    fun addQuickLink(context: Context, profileId: String, title: String, url: String) {
        if (profileId.isBlank() || !isWebUrl(url)) return
        val identity = quickLinkIdentity(url)
        val current = quickLinks(context, profileId)
            .filterNot { quickLinkIdentity(it.url) == identity }
            .toMutableList()
        current.add(0, Profiles.QuickLink(
            title.trim().ifBlank { URI(url).host.orEmpty() }.take(QUICK_LINK_TITLE_LIMIT), url
        ))
        saveQuickLinks(context, profileId, current)
    }

    fun removeQuickLink(context: Context, profileId: String, url: String) {
        if (profileId.isBlank()) return
        val identity = quickLinkIdentity(url)
        saveQuickLinks(context, profileId,
            quickLinks(context, profileId).filterNot { quickLinkIdentity(it.url) == identity })
    }

    fun removeHistory(context: Context, profileId: String, url: String) {
        val prefs = preferences(context)
        val key = "history_$profileId"
        val values = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        values.removeAll { historyUrl(it) == url }
        prefs.edit { putStringSet(key, values) }
    }

    fun clearHistory(context: Context, profileId: String) {
        preferences(context).edit { remove("history_$profileId") }
        MilaBrowserSessionEngine.clearLastUrl(context, profileId)
    }

    fun clearProfile(context: Context, profileId: String) {
        if (profileId.isBlank()) return
        preferences(context).edit {
            remove("bookmarks_$profileId")
            remove("history_$profileId")
            remove("quick_links_$profileId")
        }
        BookmarkFoldersStore.clearProfile(context, profileId)
    }
}
