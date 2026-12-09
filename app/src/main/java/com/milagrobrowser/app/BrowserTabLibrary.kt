package com.milagrobrowser.app

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

data class BrowserTabFeatures(
    val pinned: Boolean = false,
    val group: String = ""
)

data class ClosedBrowserTab(
    val id: String,
    val url: String,
    val title: String,
    val closedAt: Long,
    val pinned: Boolean,
    val group: String
)

/** Profile-scoped tab metadata and recently-closed history. */
object BrowserTabLibrary {
    private const val PREFS = "mila_browser_tabs"
    private const val MAX_RECENTLY_CLOSED = 20
    private val lock = Any()

    private fun validKey(value: String): Boolean =
        value.matches(Regex("[A-Za-z0-9_-]{1,100}"))

    private fun metaKey(profileId: String) = "meta_$profileId"
    private fun closedKey(profileId: String) = "closed_$profileId"

    private fun metadata(context: Context, profileId: String): JSONObject {
        if (!validKey(profileId)) return JSONObject()
        val raw = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
            .getString(metaKey(profileId), null)
        return runCatching { if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw) }
            .getOrDefault(JSONObject())
    }

    fun features(context: Context, profileId: String, tabId: String): BrowserTabFeatures =
        synchronized(lock) {
            if (!validKey(tabId)) return@synchronized BrowserTabFeatures()
            val item = metadata(context, profileId).optJSONObject(tabId) ?: return@synchronized BrowserTabFeatures()
            BrowserTabFeatures(
                pinned = item.optBoolean("pinned", false),
                group = item.optString("group", "").trim().take(32)
            )
        }

    fun setPinned(context: Context, profileId: String, tabId: String, pinned: Boolean) =
        update(context, profileId, tabId) { put("pinned", pinned) }

    fun setGroup(context: Context, profileId: String, tabId: String, group: String) =
        update(context, profileId, tabId) { put("group", group.trim().take(32)) }

    private fun update(
        context: Context,
        profileId: String,
        tabId: String,
        change: JSONObject.() -> Unit
    ) = synchronized(lock) {
        if (!validKey(profileId) || !validKey(tabId)) return@synchronized
        val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
        val root = metadata(context, profileId)
        val item = root.optJSONObject(tabId) ?: JSONObject()
        item.change()
        root.put(tabId, item)
        prefs.edit(commit = true) { putString(metaKey(profileId), root.toString()) }
    }

    fun clearTab(context: Context, profileId: String, tabId: String) = synchronized(lock) {
        if (!validKey(profileId) || !validKey(tabId)) return@synchronized
        val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
        val root = metadata(context, profileId)
        root.remove(tabId)
        prefs.edit(commit = true) { putString(metaKey(profileId), root.toString()) }
    }

    fun groups(context: Context, profileId: String): List<String> = synchronized(lock) {
        val root = metadata(context, profileId)
        val names = linkedSetOf<String>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            root.optJSONObject(key)?.optString("group", "")?.trim()
                ?.takeIf { it.isNotBlank() }?.let(names::add)
        }
        names.sortedBy { it.lowercase() }
    }

    fun recordClosed(
        context: Context,
        profileId: String,
        tabId: String,
        url: String,
        title: String
    ) = synchronized(lock) {
        if (!validKey(profileId) || !validKey(tabId)) return@synchronized
        if (!url.startsWith("https://") && !url.startsWith("http://")) return@synchronized
        val current = features(context, profileId, tabId)
        val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
        val entries = runCatching {
            JSONArray(prefs.getString(closedKey(profileId), "[]"))
        }.getOrDefault(JSONArray())
        val updated = JSONArray()
        for (index in 0 until entries.length()) {
            val item = entries.optJSONObject(index) ?: continue
            if (item.optString("id") != tabId) updated.put(item)
        }
        updated.put(JSONObject()
            .put("id", tabId)
            .put("url", url.take(4096))
            .put("title", title.take(120))
            .put("closedAt", System.currentTimeMillis())
            .put("pinned", current.pinned)
            .put("group", current.group))
        val bounded = JSONArray()
        val start = (updated.length() - MAX_RECENTLY_CLOSED).coerceAtLeast(0)
        for (index in start until updated.length()) bounded.put(updated.getJSONObject(index))
        prefs.edit(commit = true) { putString(closedKey(profileId), bounded.toString()) }
    }

    fun recentlyClosed(context: Context, profileId: String): List<ClosedBrowserTab> =
        synchronized(lock) {
            if (!validKey(profileId)) return@synchronized emptyList()
            val raw = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
                .getString(closedKey(profileId), "[]")
            val array = runCatching { JSONArray(raw ?: "[]") }.getOrDefault(JSONArray())
            buildList {
                for (index in array.length() - 1 downTo 0) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id")
                    val url = item.optString("url")
                    if (!validKey(id) || (!url.startsWith("https://") && !url.startsWith("http://"))) continue
                    add(ClosedBrowserTab(
                        id = id,
                        url = url,
                        title = item.optString("title").take(120),
                        closedAt = item.optLong("closedAt"),
                        pinned = item.optBoolean("pinned"),
                        group = item.optString("group").take(32)
                    ))
                }
            }
        }

    fun removeClosed(context: Context, profileId: String, tabId: String) = synchronized(lock) {
        if (!validKey(profileId) || !validKey(tabId)) return@synchronized
        val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
        val source = runCatching { JSONArray(prefs.getString(closedKey(profileId), "[]")) }
            .getOrDefault(JSONArray())
        val result = JSONArray()
        for (index in 0 until source.length()) {
            val item = source.optJSONObject(index) ?: continue
            if (item.optString("id") != tabId) result.put(item)
        }
        prefs.edit(commit = true) { putString(closedKey(profileId), result.toString()) }
    }

    fun clearRecentlyClosed(context: Context, profileId: String) {
        if (!validKey(profileId)) return
        MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit(commit = true) { remove(closedKey(profileId)) }
    }

    fun clearProfile(context: Context, profileId: String) {
        if (!validKey(profileId)) return
        MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            remove(metaKey(profileId))
            remove(closedKey(profileId))
        }
    }
}
