package com.milagrobrowser.app

import com.milagrobrowser.core.*
import android.content.Context
import android.webkit.WebView
import androidx.core.content.edit
import org.json.JSONArray

/**
 * Single owner of durable per-profile browser sessions.
 *
 * Lightweight tab metadata remains in the existing profile preference file, while
 * provider-specific WebView navigation snapshots remain in bounded AtomicFiles. The
 * engine coordinates both stores and preserves their established keys/paths so session
 * upgrades do not migrate, reset or fork existing browser data.
 */
internal object MilaBrowserSessionEngine {
    private const val PROFILE_PREFERENCES = "mila_browse_profiles"
    private const val LAST_URL_PREFIX = "last_url_"

    data class RestoreData(
        val urls: List<String>,
        val activeIndex: Int,
        val titles: List<String> = emptyList(),
        val lastUsed: List<Long> = emptyList(),
        val tabIds: List<String> = emptyList()
    )

    private fun preferences(context: Context) =
        MilaPreferences.get(context, PROFILE_PREFERENCES, Context.MODE_PRIVATE)

    fun normalizedActiveIndex(requestedIndex: Int, tabCount: Int): Int =
        if (tabCount <= 0) 0 else requestedIndex.coerceIn(0, tabCount - 1)

    /** Original JSON indices retained so invalid URL entries cannot shift tab metadata. */
    fun validTabIndexes(urls: List<String>): List<Int> = urls.indices
        .filter { urls[it].isNotBlank() }
        .take(MilaBrowserLimits.MAX_TABS_PER_PROFILE)

    fun save(
        context: Context,
        profileId: String,
        urls: List<String>,
        activeIndex: Int,
        titles: List<String> = emptyList(),
        lastUsed: List<Long> = emptyList(),
        tabIds: List<String> = emptyList()
    ) {
        require(profileId.isNotBlank()) { "Profile ID is empty" }
        val indexes = validTabIndexes(urls)
        val savedUrls = JSONArray()
        val savedTitles = JSONArray()
        val savedRecency = JSONArray()
        val savedTabIds = JSONArray()
        indexes.forEach { index ->
            savedUrls.put(urls[index])
            savedTitles.put(titles.getOrNull(index).orEmpty().take(100))
            savedRecency.put(lastUsed.getOrNull(index)?.takeIf { it > 0L } ?: (index + 1L))
            savedTabIds.put(tabIds.getOrNull(index).orEmpty().take(100))
        }
        val cleanedActiveIndex = normalizedActiveIndex(
            requestedIndex = indexes.indexOf(activeIndex),
            tabCount = indexes.size
        )
        preferences(context).edit(commit = true) {
            putString("tabs_$profileId", savedUrls.toString())
            putString("tab_titles_$profileId", savedTitles.toString())
            putString("tab_recency_$profileId", savedRecency.toString())
            putString("tab_ids_$profileId", savedTabIds.toString())
            putInt("active_tab_$profileId", cleanedActiveIndex)
        }
    }

    fun restore(context: Context, profileId: String): RestoreData {
        require(profileId.isNotBlank()) { "Profile ID is empty" }
        val prefs = preferences(context)
        val raw = prefs.getString("tabs_$profileId", null)
            ?: return RestoreData(emptyList(), 0)
        val urlArray = runCatching { JSONArray(raw) }.getOrNull()
        val validIndexes = urlArray?.let { array ->
            validTabIndexes((0 until minOf(array.length(), MilaBrowserLimits.MAX_TABS_PER_PROFILE))
                .map { index -> array.optString(index) })
        }.orEmpty()
        val urls = urlArray?.let { array -> validIndexes.map { array.optString(it) } }.orEmpty()
        val titlesArray = readArray(prefs.getString("tab_titles_$profileId", "[]").orEmpty()) { it }
        val titles = validIndexes.map { index -> titlesArray?.optString(index).orEmpty().take(100) }
        val recencyArray = readArray(prefs.getString("tab_recency_$profileId", "[]").orEmpty()) { it }
        val recency = validIndexes.map { index -> (recencyArray?.optLong(index, index + 1L) ?: (index + 1L)).coerceAtLeast(1L) }
        val tabIdsArray = readArray(prefs.getString("tab_ids_$profileId", "[]").orEmpty()) { it }
        val tabIds = validIndexes.map { index -> tabIdsArray?.optString(index).orEmpty().take(100) }
        return RestoreData(
            urls = urls,
            activeIndex = normalizedActiveIndex(prefs.getInt("active_tab_$profileId", 0), urls.size),
            titles = titles,
            lastUsed = recency,
            tabIds = tabIds
        )
    }

    private inline fun <T> readArray(raw: String, transform: (JSONArray) -> T): T? =
        runCatching { transform(JSONArray(raw)) }.getOrNull()

    fun lastUrl(context: Context, profileId: String): String? =
        preferences(context).getString(LAST_URL_PREFIX + profileId, null)

    fun saveLastUrl(context: Context, profileId: String, url: String, commit: Boolean = false) {
        if (profileId.isBlank() || url.isBlank()) return
        preferences(context).edit(commit = commit) { putString(LAST_URL_PREFIX + profileId, url) }
    }

    fun clearLastUrl(context: Context, profileId: String) {
        if (profileId.isBlank()) return
        preferences(context).edit { remove(LAST_URL_PREFIX + profileId) }
    }

    fun saveTabSnapshot(
        context: Context,
        profileId: String,
        tabId: String,
        expectedUrl: String,
        webView: WebView
    ): Boolean = BrowserSessionStateStore.save(context, profileId, tabId, expectedUrl, webView)

    fun restoreTabSnapshot(
        context: Context,
        profileId: String,
        tabId: String,
        expectedUrl: String
    ): android.os.Bundle? = BrowserSessionStateStore.load(context, profileId, tabId, expectedUrl)

    fun deleteTabSnapshot(context: Context, profileId: String, tabId: String) =
        BrowserSessionStateStore.delete(context, profileId, tabId)

    fun clearTabSnapshots(context: Context, profileId: String) =
        BrowserSessionStateStore.clearProfile(context, profileId)

    /** Clear the complete session for one profile but preserve profile settings/branding. */
    fun clearProfile(context: Context, profileId: String, clearLastUrl: Boolean = false) {
        if (profileId.isBlank()) return
        preferences(context).edit(commit = true) {
            remove("tabs_$profileId")
            remove("tab_titles_$profileId")
            remove("tab_recency_$profileId")
            remove("tab_ids_$profileId")
            remove("active_tab_$profileId")
            if (clearLastUrl) remove(LAST_URL_PREFIX + profileId)
        }
        BrowserSessionStateStore.clearProfile(context, profileId)
        BrowserTabLibrary.clearProfile(context, profileId)
        SitePermissionStore.clearProfile(context, profileId)
    }
}
