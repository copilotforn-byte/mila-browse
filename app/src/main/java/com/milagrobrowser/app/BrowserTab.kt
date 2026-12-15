package com.milagrobrowser.app

import com.milagrobrowser.core.*

import android.webkit.WebView

/**
 * Per-tab navigation record. A WebView is materialized lazily and may be released
 * by the renderer pool while this durable tab identity and its navigation metadata remain.
 * UI ownership and persistence are intentionally kept outside this model.
 */
internal class BrowserTab(
    private val viewFactory: (BrowserTab) -> WebView,
    override val sessionId: String,
    var popup: Boolean = false,
    var parent: BrowserTab? = null,
    var lastUsedAt: Long = 0L
) : BrowserTabIdentity, BrowserNavigationRecord {
    private var liveView: WebView? = null
    /** Exact WebView instance currently hosting this tab's profile-scoped home bridge. */
    var homeBridgeView: WebView? = null
    val view: WebView get() = liveView ?: viewFactory(this).also { liveView = it }
    val existingView: WebView? get() = liveView
    fun releaseView(expected: WebView) {
        if (liveView === expected) liveView = null
    }
    override var url: String = ""
    var title: String = ""
    var canGoBack: Boolean = false
    var canGoForward: Boolean = false
    override var pendingUrl: String? = null
    val scriptHandlers: MutableList<androidx.webkit.ScriptHandler> = mutableListOf()
    var scriptRevision: Long = -1L
    var clearHistoryOnLoad: Boolean = false
    var clearBackStackAfterLoad: Boolean = false
    var readerModeEnabled: Boolean = false
    override var isLoading: Boolean = false
    override var progressPercent: Int = 0
    var favicon: android.graphics.Bitmap? = null
    override var stopRequested: Boolean = false
    override var navigationEpoch: Long = 0L
    override var lastSnapshotUrl: String? = null
    override var lastSnapshotEpoch: Long = -1L
    override var cacheFallbackTried: Boolean = false
    override var cacheFallbackLoad: Boolean = false
    override var offlineFailedUrl: String? = null
    override var offlineFailedDescription: String? = null
    var rendererPriorityApplied: Int = WebView.RENDERER_PRIORITY_WAIVED
    var rendererWaivedWhenNotVisibleApplied: Boolean = true
    var rendererPausedApplied: Boolean = true
    override var rendererUnresponsive: Boolean = false
    var lastTouchX: Float = 0f
    var lastTouchY: Float = 0f
    val executedScripts: MutableSet<String> = mutableSetOf()
    val nativeStartScripts: MutableSet<String> = mutableSetOf()
    val nativeEndScripts: MutableSet<String> = mutableSetOf()
}
