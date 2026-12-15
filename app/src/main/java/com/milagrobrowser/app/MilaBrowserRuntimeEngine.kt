package com.milagrobrowser.app

import com.milagrobrowser.core.*

/** One tab/navigation engine implementation is hosted by every isolated profile Activity. */
internal class MilaBrowserEngine<T : BrowserTabIdentity>(
    homeAlias: String,
    homeAssetUrl: String,
    homeAssetPrefix: String,
    val maximumTabs: Int = MilaBrowserLimits.MAX_TABS_PER_PROFILE,
    val maximumWarmBackgroundTabs: Int = MilaBrowserLimits.MAX_WARM_BACKGROUND_TABS
) {
    val tabs = BrowserTabSession<T>()
    val navigation = BrowserNavigationStateMachine(homeAlias, homeAssetUrl, homeAssetPrefix)

    fun canCreateTab(): Boolean = tabs.size < maximumTabs
    fun add(tab: T) = tabs.add(tab)
    fun select(tab: T?) = tabs.select(tab)
    fun remove(tab: T): Boolean = tabs.remove(tab)
    fun contains(tab: T): Boolean = tabs.contains(tab)
    fun replaceAt(index: Int, tab: T) = tabs.replaceAt(index, tab)
    fun clear() = tabs.clear()
}
