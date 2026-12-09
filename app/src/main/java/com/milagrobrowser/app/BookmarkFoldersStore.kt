package com.milagrobrowser.app

import android.content.Context
import androidx.core.content.edit
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class BrowserBookmark(
    val id: String,
    val url: String,
    val title: String,
    val folder: String,
    val addedAt: Long
)

/** A profile's bookmarks and folders, with one-time migration from the legacy URL set. */
object BookmarkFoldersStore {
    const val DEFAULT_FOLDER = "Other bookmarks"
    private const val PREFS = "mila_browse_bookmark_folders"
    private const val MAX_BOOKMARKS = 5000
    private val lock = Any()

    private fun key(profileId: String) = "items_$profileId"
    private fun validProfile(value: String) = value.matches(Regex("[A-Za-z0-9_-]{1,100}"))
    private fun cleanFolder(value: String): String =
        value.trim().replace(Regex("\\s+"), " ").take(32).ifBlank { DEFAULT_FOLDER }

    private fun hostTitle(url: String): String =
        runCatching { url.toUri().host?.removePrefix("www.").orEmpty() }
            .getOrDefault("").ifBlank { url }

    private fun parse(context: Context, profileId: String): MutableList<BrowserBookmark> {
        if (!validProfile(profileId)) return mutableListOf()
        val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(key(profileId), null)
        if (raw == null) {
            val legacy = MilaPreferences.get(context, "mila_browse_profiles", Context.MODE_PRIVATE)
                .getStringSet("bookmarks_$profileId", emptySet()).orEmpty()
            val migrated = legacy.filter { it.startsWith("https://") || it.startsWith("http://") }
                .take(MAX_BOOKMARKS)
                .map { BrowserBookmark(UUID.randomUUID().toString(), it, hostTitle(it), DEFAULT_FOLDER, System.currentTimeMillis()) }
                .toMutableList()
            if (migrated.isNotEmpty()) save(context, profileId, migrated)
            return migrated
        }
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val url = item.optString("url")
                if (!url.startsWith("https://") && !url.startsWith("http://")) continue
                add(BrowserBookmark(
                    id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                    url = url.take(4096),
                    title = item.optString("title").ifBlank { hostTitle(url) }.take(120),
                    folder = cleanFolder(item.optString("folder", DEFAULT_FOLDER)),
                    addedAt = item.optLong("addedAt", 0L)
                ))
            }
        }.take(MAX_BOOKMARKS).toMutableList()
    }

    private fun save(context: Context, profileId: String, entries: List<BrowserBookmark>) {
        if (!validProfile(profileId)) return
        val array = JSONArray()
        entries.take(MAX_BOOKMARKS).forEach { entry ->
            array.put(JSONObject()
                .put("id", entry.id)
                .put("url", entry.url)
                .put("title", entry.title)
                .put("folder", entry.folder)
                .put("addedAt", entry.addedAt))
        }
        MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit {
            putString(key(profileId), array.toString())
        }
    }

    fun list(context: Context, profileId: String, folder: String? = null): List<BrowserBookmark> =
        synchronized(lock) {
            parse(context, profileId)
                .filter { folder.isNullOrBlank() || it.folder == folder }
                .sortedWith(compareBy<BrowserBookmark> { it.folder.lowercase() }.thenBy { it.title.lowercase() })
        }

    fun folders(context: Context, profileId: String): List<String> =
        synchronized(lock) {
            val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
            val stored = runCatching { JSONArray(prefs.getString("folders_$profileId", "[]")) }
                .getOrDefault(JSONArray())
            val names = linkedSetOf(DEFAULT_FOLDER)
            for (index in 0 until stored.length()) {
                cleanFolder(stored.optString(index)).takeIf { it != DEFAULT_FOLDER }?.let(names::add)
            }
            parse(context, profileId).map { it.folder }.forEach(names::add)
            names.sortedWith(compareBy<String> { if (it == DEFAULT_FOLDER) 0 else 1 }.thenBy { it.lowercase() })
        }

    fun add(
        context: Context,
        profileId: String,
        url: String,
        title: String = "",
        folder: String = DEFAULT_FOLDER
    ) = synchronized(lock) {
        if (!validProfile(profileId) || (!url.startsWith("https://") && !url.startsWith("http://"))) return@synchronized
        val entries = parse(context, profileId)
        val index = entries.indexOfFirst { it.url == url }
        val cleanTitle = title.trim().ifBlank { hostTitle(url) }.take(120)
        val replacement = BrowserBookmark(
            id = entries.getOrNull(index)?.id ?: UUID.randomUUID().toString(),
            url = url.take(4096),
            title = cleanTitle,
            folder = cleanFolder(folder),
            addedAt = entries.getOrNull(index)?.addedAt?.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
        if (index >= 0) entries[index] = replacement else entries.add(replacement)
        save(context, profileId, entries)
    }

    fun remove(context: Context, profileId: String, url: String) = synchronized(lock) {
        save(context, profileId, parse(context, profileId).filterNot { it.url == url })
    }

    fun move(context: Context, profileId: String, url: String, folder: String) = synchronized(lock) {
        val entries = parse(context, profileId)
        val index = entries.indexOfFirst { it.url == url }
        if (index < 0) return@synchronized
        entries[index] = entries[index].copy(folder = cleanFolder(folder))
        save(context, profileId, entries)
    }

    fun createFolder(context: Context, profileId: String, name: String): String? = synchronized(lock) {
        val clean = cleanFolder(name)
        if (clean == DEFAULT_FOLDER || folders(context, profileId).any { it.equals(clean, true) }) return@synchronized null
        val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
        val current = runCatching { JSONArray(prefs.getString("folders_$profileId", "[]")) }.getOrDefault(JSONArray())
        current.put(clean)
        prefs.edit { putString("folders_$profileId", current.toString()) }
        clean
    }

    fun renameFolder(context: Context, profileId: String, oldName: String, newName: String): Boolean = synchronized(lock) {
        val clean = cleanFolder(newName)
        if (oldName == DEFAULT_FOLDER || clean == DEFAULT_FOLDER || folders(context, profileId).any { it.equals(clean, true) && !it.equals(oldName, true) }) return@synchronized false
        val entries = parse(context, profileId).map { if (it.folder == oldName) it.copy(folder = clean) else it }
        val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
        val stored = runCatching { JSONArray(prefs.getString("folders_$profileId", "[]")) }.getOrDefault(JSONArray())
        val rewritten = JSONArray()
        for (index in 0 until stored.length()) {
            val name = stored.optString(index)
            if (name != oldName) rewritten.put(name)
        }
        rewritten.put(clean)
        prefs.edit { putString("folders_$profileId", rewritten.toString()) }
        save(context, profileId, entries)
        true
    }

    fun deleteFolder(context: Context, profileId: String, name: String) = synchronized(lock) {
        if (name == DEFAULT_FOLDER) return@synchronized
        val entries = parse(context, profileId).map { if (it.folder == name) it.copy(folder = DEFAULT_FOLDER) else it }
        save(context, profileId, entries)
        val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
        val stored = runCatching { JSONArray(prefs.getString("folders_$profileId", "[]")) }.getOrDefault(JSONArray())
        val rewritten = JSONArray()
        for (index in 0 until stored.length()) {
            val value = stored.optString(index)
            if (value != name) rewritten.put(value)
        }
        prefs.edit { putString("folders_$profileId", rewritten.toString()) }
    }

    fun exportJson(context: Context, profileId: String): String {
        return JSONObject()
            .put("version", 2)
            .put("folders", JSONArray().apply { folders(context, profileId).filter { it != DEFAULT_FOLDER }.forEach(::put) })
            .put("bookmarks", JSONArray().apply {
                list(context, profileId).forEach { entry ->
                    put(JSONObject()
                        .put("url", entry.url)
                        .put("title", entry.title)
                        .put("folder", entry.folder)
                        .put("addedAt", entry.addedAt))
                }
            }).toString(2)
    }

    fun replaceJson(context: Context, profileId: String, text: String): Int = synchronized(lock) {
        val parsed = runCatching { org.json.JSONTokener(text).nextValue() }.getOrNull()
        val supported = when (parsed) {
            is JSONArray -> true
            is JSONObject -> parsed.optJSONArray("bookmarks") != null || parsed.optJSONArray("items") != null
            else -> false
        }
        if (!supported) return@synchronized 0
        MilaPreferences.get(context, "mila_browse_profiles", Context.MODE_PRIVATE).edit {
            remove("bookmarks_$profileId")
        }
        clearProfile(context, profileId)
        importJson(context, profileId, text)
    }

    fun importJson(context: Context, profileId: String, text: String): Int = synchronized(lock) {
        val root = runCatching { org.json.JSONTokener(text).nextValue() }.getOrNull()
        val entriesArray = when (root) {
            is JSONArray -> root
            is JSONObject -> root.optJSONArray("bookmarks") ?: root.optJSONArray("items")
            else -> null
        } ?: return@synchronized 0
        if (root is JSONObject) {
            root.optJSONArray("folders")?.let { array ->
                for (index in 0 until array.length()) createFolder(context, profileId, array.optString(index))
            }
        }
        var added = 0
        for (index in 0 until entriesArray.length()) {
            val item = entriesArray.opt(index)
            val url = when (item) {
                is String -> item
                is JSONObject -> item.optString("url", item.optString("href", ""))
                else -> ""
            }
            if (!url.startsWith("https://") && !url.startsWith("http://")) continue
            val title = (item as? JSONObject)?.optString("title").orEmpty()
            val folder = (item as? JSONObject)?.optString("folder", DEFAULT_FOLDER) ?: DEFAULT_FOLDER
            add(context, profileId, url, title, folder)
            added++
        }
        added
    }

    fun clearProfile(context: Context, profileId: String) {
        if (!validProfile(profileId)) return
        MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit {
            remove(key(profileId))
            remove("folders_$profileId")
        }
    }
}
