package com.milagrobrowser.app

import android.content.Context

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
    val disableWebsiteCss: Boolean = false,
    val toolbarStyle: String = "pill",
    val toolbarHeightDp: Int = 48,
    val toolbarIconSizeDp: Int = 34,
    val toolbarRadiusDp: Int = 28,
    val tabPreviewHeightDp: Int = 120,
    val tabPreviewWidthDp: Int = 168,
    val gradientPreset: String = "aurora",
    val tintStrengthIndex: Int = -1,
    val tabSwitcherLayout: String = "list",
    val tabSortOrder: String = "recent",
    val showTabDomain: Boolean = true
)

object Profiles {
    const val MAX_PROFILES = MilaProfileCatalogEngine.MAX_PROFILES
    const val DEFAULT_PROFILE_ID = MilaProfileCatalogEngine.DEFAULT_PROFILE_ID

    fun sortMode(context: Context): String = MilaProfileCatalogEngine.sortMode(context)

    fun setSortMode(context: Context, mode: String) = MilaProfileCatalogEngine.setSortMode(context, mode)

    fun all(context: Context): List<BrowserProfile> = MilaProfileCatalogEngine.all(context)

    fun markUsed(context: Context, profileId: String) = MilaProfileCatalogEngine.markUsed(context, profileId)

    fun reorder(context: Context, orderedIds: List<String>) = MilaProfileCatalogEngine.reorder(context, orderedIds)

    fun resetManualOrder(context: Context) = MilaProfileCatalogEngine.resetManualOrder(context)

    fun moveBefore(context: Context, movingId: String, targetId: String): Boolean =
        MilaProfileCatalogEngine.moveBefore(context, movingId, targetId)

    fun moveTo(context: Context, movingId: String, targetId: String, after: Boolean): Boolean =
        MilaProfileCatalogEngine.moveTo(context, movingId, targetId, after)

    fun create(context: Context, title: String, colorIndex: Int? = null, icon: String? = null): BrowserProfile =
        MilaProfileCatalogEngine.create(context, title, colorIndex, icon)

    fun rename(context: Context, profile: BrowserProfile, newTitle: String) =
        MilaProfileCatalogEngine.rename(context, profile, newTitle)

    fun setColor(context: Context, id: String, colorIndex: Int) =
        MilaProfileCatalogEngine.setColor(context, id, colorIndex)

    fun setIcon(context: Context, id: String, icon: String) =
        MilaProfileCatalogEngine.setIcon(context, id, icon)

    fun setIconUri(context: Context, id: String, uri: String?, pageTitle: String? = null) =
        MilaProfileCatalogEngine.setIconUri(context, id, uri, pageTitle)

    fun removeMetadata(context: Context, id: String) = MilaProfileCatalogEngine.removeMetadata(context, id)

    fun lastUrl(context: Context, id: String): String? = MilaBrowserSessionEngine.lastUrl(context, id)

    fun saveLastUrl(context: Context, id: String, url: String) =
        MilaBrowserSessionEngine.saveLastUrl(context, id, url)

    fun options(context: Context, id: String): BrowserOptions =
        BrowserSettingsEngine.readProfile(context, id)

    fun saveOptions(context: Context, id: String, options: BrowserOptions) =
        BrowserSettingsEngine.saveProfile(context, id, options)

    fun resetOptions(context: Context, id: String) =
        BrowserSettingsEngine.resetProfile(context, id)

    fun bookmarks(context: Context, id: String): List<String> = MilaProfileContentEngine.bookmarks(context, id)

    fun addBookmark(context: Context, id: String, url: String, title: String = "") =
        MilaProfileContentEngine.addBookmark(context, id, url, title)

    fun removeBookmark(context: Context, id: String, url: String) =
        MilaProfileContentEngine.removeBookmark(context, id, url)

    data class HistoryEntry(val url: String, val title: String, val time: Long)

    fun addHistory(context: Context, id: String, url: String, title: String = "") =
        MilaProfileContentEngine.addHistory(context, id, url, title)

    fun historyEntries(context: Context, id: String): List<HistoryEntry> =
        MilaProfileContentEngine.historyEntries(context, id)

    data class QuickLink(val title: String, val url: String)

    fun quickLinks(context: Context, id: String): List<QuickLink> =
        MilaProfileContentEngine.quickLinks(context, id)

    fun saveQuickLinks(context: Context, id: String, links: List<QuickLink>) =
        MilaProfileContentEngine.saveQuickLinks(context, id, links)

    fun addQuickLink(context: Context, id: String, title: String, url: String) =
        MilaProfileContentEngine.addQuickLink(context, id, title, url)

    fun removeQuickLink(context: Context, id: String, url: String) =
        MilaProfileContentEngine.removeQuickLink(context, id, url)

    fun removeHistory(context: Context, id: String, url: String) =
        MilaProfileContentEngine.removeHistory(context, id, url)

    fun clearHistory(context: Context, id: String) = MilaProfileContentEngine.clearHistory(context, id)

    /** Clear stored browsing sessions and site decisions without deleting bookmarks or profile settings. */
    fun clearSession(context: Context, id: String) = MilaBrowserSessionEngine.clearProfile(context, id)

    fun history(context: Context, id: String): List<String> = historyEntries(context, id).map { it.url }
}
