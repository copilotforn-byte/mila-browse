package com.milagrobrowser.app

import com.milagrobrowser.core.*
import androidx.core.content.edit
import android.content.Context
import java.util.UUID

/**
 * Single owner of the visible browser-profile catalog and its metadata.
 *
 * Storage keys and value formats are intentionally the same as the historical
 * Profiles implementation. The legacy default profile remains hidden and untouched,
 * preserving the mapping to any existing WebView process data directory.
 */
internal object MilaProfileCatalogEngine {
    const val MAX_PROFILES = MilaBrowserLimits.MAX_PROFILES
    const val DEFAULT_PROFILE_ID = "mila_default_compat"

    private const val PREFS = "mila_browse_profiles"
    private const val IDS = "profile_ids"
    private const val TITLE = "title_"
    private const val COLOR = "color_"
    private const val ICON = "icon_"
    private const val ICON_URI = "icon_uri_"
    private const val ICON_TITLE = "icon_title_"
    private const val HOME = "home_"
    private const val CREATED_AT = "created_at_"
    private const val LAST_USED_AT = "last_used_at_"
    private const val OPEN_COUNT = "open_count_"
    private const val PROFILE_ORDER = "profile_order"
    private const val SORT_MODE = "profile_sort_mode"

    private val mutationLock = Any()
    private val sortModes = setOf(
        "az", "za", "newest", "oldest", "recent", "least_recent", "most_used", "least_used", "color", "manual"
    )

    private fun prefs(context: Context) = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)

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
        prefs.edit(commit = true) {
            putStringSet(IDS, ids).putString(PROFILE_ORDER, org.json.JSONArray(order).toString())
                .remove(CREATED_AT + id).remove(TITLE + id).remove(COLOR + id).remove(ICON + id)
                .remove(ICON_URI + id).remove(ICON_TITLE + id).remove("artwork_$id").remove(HOME + id)
        }
        BrowserSettingsEngine.clearProfile(context, id)
        UserScriptStore.clear(context, id)
        MilaBrowserSessionEngine.clearProfile(context, id, clearLastUrl = true)
        MilaProfileContentEngine.clearProfile(context, id)
    }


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
