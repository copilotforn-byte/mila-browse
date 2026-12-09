package com.milagrobrowser.app

/** Mutable navigation fields required by the state machine; no Android types are exposed. */
internal interface BrowserNavigationRecord {
    var url: String
    var pendingUrl: String?
    var navigationEpoch: Long
    var lastSnapshotUrl: String?
    var lastSnapshotEpoch: Long
    var stopRequested: Boolean
    var isLoading: Boolean
    var progressPercent: Int
    var rendererUnresponsive: Boolean
    var cacheFallbackTried: Boolean
    var cacheFallbackLoad: Boolean
    var offlineFailedUrl: String?
    var offlineFailedDescription: String?
}

internal enum class BrowserNavigationDestination { HOME, WEBSITE }

/**
 * Owns the state transitions for one navigation record. WebView calls and UI updates stay
 * in the Android host; this class makes the ordering and invariants deterministic/testable.
 */
internal class BrowserNavigationStateMachine(
    private val homeAlias: String,
    private val homeAssetUrl: String,
    private val homeAssetPrefix: String
) {
    fun begin(tab: BrowserNavigationRecord, target: String): BrowserNavigationDestination {
        val value = target.trim().ifBlank { homeAlias }
        tab.offlineFailedUrl = null
        tab.offlineFailedDescription = null
        tab.pendingUrl = value
        tab.navigationEpoch += 1
        tab.lastSnapshotUrl = null
        tab.lastSnapshotEpoch = -1L
        tab.stopRequested = false
        tab.isLoading = false
        tab.progressPercent = 0
        tab.rendererUnresponsive = false
        tab.cacheFallbackTried = false
        tab.cacheFallbackLoad = false
        return if (isHome(value)) BrowserNavigationDestination.HOME else BrowserNavigationDestination.WEBSITE
    }

    fun pageStarted(tab: BrowserNavigationRecord, url: String): Boolean {
        val changedDocument = tab.url != url
        if (changedDocument) tab.cacheFallbackTried = false
        tab.stopRequested = false
        tab.isLoading = true
        tab.rendererUnresponsive = false
        tab.progressPercent = 0
        tab.offlineFailedUrl = null
        tab.offlineFailedDescription = null
        tab.pendingUrl = null
        return changedDocument
    }

    fun requestStop(tab: BrowserNavigationRecord): Boolean {
        if (!tab.isLoading || tab.stopRequested) return false
        tab.stopRequested = true
        tab.isLoading = false
        tab.rendererUnresponsive = false
        tab.cacheFallbackLoad = false
        return true
    }

    fun beginReload(tab: BrowserNavigationRecord) {
        tab.navigationEpoch += 1
        tab.stopRequested = false
        tab.isLoading = true
        tab.rendererUnresponsive = false
        tab.progressPercent = 0
        tab.cacheFallbackTried = false
        tab.cacheFallbackLoad = false
    }

    /** A history traversal is a new document transition, not a passive WebView button call. */
    fun beginHistoryNavigation(tab: BrowserNavigationRecord) = beginReload(tab)

    /** Retry the same failed URL from cache without reopening the fallback retry gate. */
    fun beginCacheFallback(tab: BrowserNavigationRecord, url: String) {
        tab.navigationEpoch += 1
        tab.lastSnapshotUrl = null
        tab.lastSnapshotEpoch = -1L
        tab.pendingUrl = url
        tab.stopRequested = false
        tab.isLoading = true
        tab.progressPercent = 0
        tab.rendererUnresponsive = false
        tab.cacheFallbackTried = true
        tab.cacheFallbackLoad = true
        tab.offlineFailedUrl = null
        tab.offlineFailedDescription = null
    }

    /** Returns whether the navigation was explicitly stopped by the user. */
    fun pageFinished(tab: BrowserNavigationRecord): Boolean {
        val stoppedByUser = tab.stopRequested
        tab.isLoading = false
        tab.rendererUnresponsive = false
        if (!stoppedByUser) tab.stopRequested = false
        tab.cacheFallbackLoad = false
        tab.offlineFailedUrl = null
        tab.offlineFailedDescription = null
        tab.progressPercent = 100
        return stoppedByUser
    }

    fun isHome(value: String): Boolean = value == homeAlias || value == homeAssetUrl || value.startsWith(homeAssetPrefix)
}
