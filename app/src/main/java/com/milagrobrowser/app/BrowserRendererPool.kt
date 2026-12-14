package com.milagrobrowser.app

import com.milagrobrowser.core.*

import android.webkit.WebView

/** Owns renderer budgeting and lifecycle policy for the tabs in one browser process. */
internal class BrowserRendererPool(
    private val maximumBackgroundTabs: Int = MilaBrowserLimits.MAX_WARM_BACKGROUND_TABS
) {
    /**
     * Reconcile the live WebViews with the current foreground/background budget.
     * Cold tabs are handed back to the activity for snapshotting and destruction;
     * this class never owns persistence or destroys a WebView itself.
     *
     * @return the effective warm-background limit after applying the configured cap.
     */
    fun reconcile(
        tabs: List<BrowserTab>,
        selected: BrowserTab?,
        activityResumed: Boolean,
        requestedWarmTabs: Int,
        configuredWarmTabs: Int,
        evictColdTab: (BrowserTab) -> Unit
    ): Int {
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = tabs.map { tab ->
                RendererTabCandidate(
                    tabId = tab.sessionId,
                    lastUsedAt = tab.lastUsedAt,
                    hasLiveView = tab.existingView != null
                )
            },
            selectedTabId = selected?.sessionId,
            requestedWarmTabs = requestedWarmTabs,
            configuredWarmTabs = configuredWarmTabs,
            maximumBackgroundTabs = maximumBackgroundTabs
        )
        val warmSet = plan.warmBackgroundTabIds

        // Cold-tab save/teardown is deliberately delegated to BrowserActivity so the
        // profile-specific session store remains the single owner of persistence.
        tabs.filter { it.sessionId in plan.evictColdTabIds }.forEach(evictColdTab)

        tabs.forEach { tab ->
            val view = tab.existingView ?: return@forEach
            val foreground = activityResumed && tab === selected
            val warm = tab === selected || tab.sessionId in warmSet
            val priority = when {
                foreground -> WebView.RENDERER_PRIORITY_IMPORTANT
                warm -> WebView.RENDERER_PRIORITY_BOUND
                else -> WebView.RENDERER_PRIORITY_WAIVED
            }
            val waiveWhenNotVisible = !warm
            if (tab.rendererPriorityApplied != priority ||
                tab.rendererWaivedWhenNotVisibleApplied != waiveWhenNotVisible) {
                if (runCatching { view.setRendererPriorityPolicy(priority, waiveWhenNotVisible) }.isSuccess) {
                    tab.rendererPriorityApplied = priority
                    tab.rendererWaivedWhenNotVisibleApplied = waiveWhenNotVisible
                }
            }

            val shouldPause = !activityResumed || !warm
            // Rasterize only the selected page. Hidden warm tabs retain their documents
            // without multiplying their bitmap memory cost.
            runCatching { view.settings.setOffscreenPreRaster(foreground) }
            if (tab.rendererPausedApplied != shouldPause) {
                if (runCatching { if (shouldPause) view.onPause() else view.onResume() }.isSuccess) {
                    tab.rendererPausedApplied = shouldPause
                }
            }
        }
        return plan.effectiveWarmLimit
    }
}
