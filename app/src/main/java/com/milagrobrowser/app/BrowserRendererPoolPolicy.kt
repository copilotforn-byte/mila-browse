package com.milagrobrowser.app

/** The small, platform-independent part of renderer budgeting that can be regression-tested. */
internal data class RendererTabCandidate(
    val tabId: String,
    val lastUsedAt: Long,
    val hasLiveView: Boolean
)

internal data class RendererPoolPlan(
    val warmBackgroundTabIds: Set<String>,
    val evictColdTabIds: Set<String>,
    val effectiveWarmLimit: Int
)

internal object BrowserRendererPoolPolicy {
    fun plan(
        tabs: List<RendererTabCandidate>,
        selectedTabId: String?,
        requestedWarmTabs: Int,
        configuredWarmTabs: Int,
        maximumBackgroundTabs: Int = MilaBrowserLimits.MAX_WARM_BACKGROUND_TABS
    ): RendererPoolPlan {
        val maximum = maximumBackgroundTabs.coerceAtLeast(0)
        val configured = configuredWarmTabs.coerceIn(0, maximum)
        val effective = requestedWarmTabs.coerceIn(0, configured)
        // A URL-only/cold tab has no renderer to keep alive and must not consume
        // one of the warm slots. Otherwise a recently opened cold record can evict
        // a still-running background WebView and force an unnecessary page reload.
        val warm = tabs.asSequence()
            .filter { it.hasLiveView && it.tabId != selectedTabId }
            .sortedByDescending { it.lastUsedAt }
            .take(effective)
            .map { it.tabId }
            .toSet()
        val evict = tabs.asSequence()
            .filter { it.hasLiveView && it.tabId != selectedTabId && it.tabId !in warm }
            .map { it.tabId }
            .toSet()
        return RendererPoolPlan(warm, evict, effective)
    }
}

/** Explicit site blocks override both global popup preferences and transient gestures. */
internal object BrowserPopupPolicy {
    fun shouldAllow(siteDecision: Boolean?, globallyAllowed: Boolean, userGesture: Boolean): Boolean =
        siteDecision ?: (globallyAllowed || userGesture)
}

/** Maps Android trim callbacks to a warm-WebView budget without confusing UI-hidden with pressure. */
internal object BrowserMemoryPolicy {
    private const val TRIM_MEMORY_RUNNING_LOW = 10
    private const val TRIM_MEMORY_RUNNING_CRITICAL = 15
    private const val TRIM_MEMORY_UI_HIDDEN = 20
    private const val TRIM_MEMORY_BACKGROUND = 40

    fun warmBackgroundTabsForTrim(
        trimLevel: Int,
        configuredWarmTabs: Int,
        currentWarmTabs: Int,
        maximumBackgroundTabs: Int = MilaBrowserLimits.MAX_WARM_BACKGROUND_TABS
    ): Int {
        val configured = configuredWarmTabs.coerceIn(0, maximumBackgroundTabs.coerceAtLeast(0))
        return when {
            trimLevel >= TRIM_MEMORY_BACKGROUND -> 0
            trimLevel >= TRIM_MEMORY_UI_HIDDEN -> configured
            trimLevel >= TRIM_MEMORY_RUNNING_CRITICAL -> 0
            trimLevel >= TRIM_MEMORY_RUNNING_LOW -> minOf(configured, 1)
            else -> currentWarmTabs.coerceIn(0, configured)
        }
    }
}
