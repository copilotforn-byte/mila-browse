package com.milagrobrowser.core

private class TestNavigationRecord : BrowserNavigationRecord {
    override var url: String = ""
    override var pendingUrl: String? = null
    override var navigationEpoch: Long = 0L
    override var lastSnapshotUrl: String? = null
    override var lastSnapshotEpoch: Long = -1L
    override var stopRequested: Boolean = false
    override var isLoading: Boolean = false
    override var progressPercent: Int = 0
    override var rendererUnresponsive: Boolean = false
    override var cacheFallbackTried: Boolean = false
    override var cacheFallbackLoad: Boolean = false
    override var offlineFailedUrl: String? = null
    override var offlineFailedDescription: String? = null
}

private class TestTab(override val sessionId: String, private val value: Int) : BrowserTabIdentity {
    override fun equals(other: Any?): Boolean = other is TestTab && value == other.value
    override fun hashCode(): Int = value
}

/** Deterministic no-emulator checks for the rules shared by every browser profile. */
fun main() {
    check(MilaBrowserLimits.MAX_PROFILES == 20)
    check(MilaBrowserLimits.MAX_TABS_PER_PROFILE == 20)
    check(MilaBrowserLimits.MAX_WARM_BACKGROUND_TABS == 5)

    check(BrowserAddressPolicy.resolve("example.com/path") { "search:$it" } == "https://example.com/path")
    check(BrowserAddressPolicy.resolve("localhost:3000") { "search:$it" } == "https://localhost:3000")
    check(BrowserAddressPolicy.resolve("192.168.1.1:8080/admin") { "search:$it" } == "https://192.168.1.1:8080/admin")
    check(BrowserAddressPolicy.resolve("mila browse") { "search:$it" } == "search:mila browse")
    check(!BrowserAddressPolicy.isWebDestination("javascript:alert(1)"))
    check(!BrowserAddressPolicy.isWebDestination("file:///etc/passwd"))

    check(SearchEngineCatalog.normalize("duckduckgo") == "duckduckgo")
    check(SearchEngineCatalog.normalize("unavailable") == SearchEngineCatalog.DEFAULT_ID)
    check(SearchEngineCatalog.url("brave", "mila browse & tabs") == "https://search.brave.com/search?q=mila%20browse%20%26%20tabs")

    run {
        val tab = TestNavigationRecord()
        val machine = BrowserNavigationStateMachine("mila://home", "https://assets.test/home.html", "https://assets.test/home/")
        check(machine.begin(tab, "mila://home") == BrowserNavigationDestination.HOME)
        check(tab.pendingUrl == "mila://home" && tab.navigationEpoch == 1L)
        tab.url = "https://site.test/"
        check(machine.pageStarted(tab, "https://site.test/").not())
        check(tab.isLoading && tab.progressPercent == 0)
        check(machine.requestStop(tab))
        check(!machine.requestStop(tab))
        check(machine.pageFinished(tab))
        check(!tab.isLoading && tab.progressPercent == 100)
        machine.beginCacheFallback(tab, "https://site.test/")
        check(tab.cacheFallbackTried && tab.cacheFallbackLoad)
    }

    run {
        val session = BrowserTabSession<TestTab>()
        val original = TestTab("same", 1)
        val equalButDistinct = TestTab("sibling", 1)
        session.add(original)
        session.add(equalButDistinct)
        session.select(original)
        check(session.remove(equalButDistinct))
        check(session.activeTab === original && session.tabs.single() === original)
        check(!session.remove(equalButDistinct))
    }

    run {
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = listOf(
                RendererTabCandidate("selected", 100, true),
                RendererTabCandidate("cold", 90, false),
                RendererTabCandidate("live", 5, true)
            ),
            selectedTabId = "selected",
            requestedWarmTabs = 1,
            configuredWarmTabs = 1
        )
        check(plan.warmBackgroundTabIds == setOf("live"))
        check(plan.evictColdTabIds.isEmpty())
    }
    check(!BrowserPopupPolicy.shouldAllow(false, true, true))
    check(BrowserPopupPolicy.shouldAllow(null, false, true))
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(40, 5, 5) == 0)

    val tabs = listOf(
        BrowserTabSwitcherPolicy.Entry("old", "Old", "old.test", "", false, 1),
        BrowserTabSwitcherPolicy.Entry("new", "New", "new.test", "", false, 10, selected = true)
    )
    check(BrowserTabSwitcherPolicy.ordered(tabs, "recent").first().id == "new")
    check(BrowserTabSwitcherPolicy.columns("grid", 400) == 2)
    val toolbar = BrowserToolbarEngine.resolve("split", setOf("back", "tabs", "home", "new_tab"), "bottom", false)
    check(toolbar.topButtons == listOf("back", "tabs"))
    check(toolbar.bottomButtons == listOf("home", "new_tab"))
}
