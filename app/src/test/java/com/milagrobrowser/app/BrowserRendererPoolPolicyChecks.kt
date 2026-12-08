package com.milagrobrowser.app

private fun candidate(id: String, recency: Long, live: Boolean = true) =
    RendererTabCandidate(id, recency, live)

/** Standalone checks intentionally use Kotlin's built-in check() and no test framework. */
fun main() {
    run {
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = listOf(candidate("a", 5), candidate("b", 4), candidate("c", 3)),
            selectedTabId = "a",
            requestedWarmTabs = 0,
            configuredWarmTabs = 5
        )
        check(plan.warmBackgroundTabIds.isEmpty())
        check(plan.evictColdTabIds == setOf("b", "c"))
        check(plan.effectiveWarmLimit == 0)
    }
    run {
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = listOf(
                candidate("selected", 100), candidate("old", 10), candidate("newest", 90),
                candidate("middle", 50), candidate("older", 5)
            ),
            selectedTabId = "selected",
            requestedWarmTabs = 2,
            configuredWarmTabs = 4
        )
        check(plan.warmBackgroundTabIds == setOf("newest", "middle"))
        check(plan.evictColdTabIds == setOf("old", "older"))
        check(plan.effectiveWarmLimit == 2)
    }
    run {
        val candidates = (0..8).map { candidate("tab$it", it.toLong()) }
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = candidates,
            selectedTabId = "tab8",
            requestedWarmTabs = 8,
            configuredWarmTabs = 9,
            maximumBackgroundTabs = 5
        )
        check(plan.effectiveWarmLimit == 5)
        check(plan.warmBackgroundTabIds.size == 5)
        check("tab8" !in plan.evictColdTabIds)
    }
    run {
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = listOf(candidate("selected", 10), candidate("warm-record", 9, live = false), candidate("live-cold", 1)),
            selectedTabId = "selected",
            requestedWarmTabs = 1,
            configuredWarmTabs = 1
        )
        check(plan.warmBackgroundTabIds == setOf("warm-record"))
        check(plan.evictColdTabIds == setOf("live-cold"))
    }
    run {
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = listOf(candidate("a", 1)),
            selectedTabId = "a",
            requestedWarmTabs = -2,
            configuredWarmTabs = -1,
            maximumBackgroundTabs = -3
        )
        check(plan.effectiveWarmLimit == 0)
        check(plan.warmBackgroundTabIds.isEmpty())
        check(plan.evictColdTabIds.isEmpty())
    }
    check(!BrowserPopupPolicy.shouldAllow(siteDecision = false, globallyAllowed = true, userGesture = true))
    check(BrowserPopupPolicy.shouldAllow(siteDecision = true, globallyAllowed = false, userGesture = false))
    check(BrowserPopupPolicy.shouldAllow(siteDecision = null, globallyAllowed = false, userGesture = true))
    check(!BrowserPopupPolicy.shouldAllow(siteDecision = null, globallyAllowed = false, userGesture = false))
    check(BrowserPopupPolicy.shouldAllow(siteDecision = null, globallyAllowed = true, userGesture = false))
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(20, 5, 0) == 5) // UI hidden: keep configured tabs.
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(25, 5, 0) == 5) // Future intermediate hidden level.
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(15, 5, 5) == 0) // Running critical.
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(10, 5, 5) == 1) // Running low.
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(40, 5, 5) == 0) // Background pressure.
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(5, 3, 5) == 3)  // Moderate/no change above configured cap.
    println("Browser policies: renderer pool 5/5, pop-ups 5/5, memory lifecycle 5/5 checks passed")
}
