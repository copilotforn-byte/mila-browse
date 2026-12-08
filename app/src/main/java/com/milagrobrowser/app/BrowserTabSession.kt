package com.milagrobrowser.app

/**
 * Owns one profile window's ordered tab set and selected-tab identity.
 * The UI may inspect the ordered tabs but must mutate membership through this type,
 * keeping selection valid when tabs are closed or replaced after renderer failure.
 */
internal class BrowserTabSession {
    private val entries = mutableListOf<BrowserTab>()
    val tabs: List<BrowserTab> get() = entries
    var activeTab: BrowserTab? = null
        private set

    fun add(tab: BrowserTab) {
        require(entries.none { it === tab }) { "Tab is already registered" }
        require(entries.none { it.sessionId == tab.sessionId }) { "Tab session ID is already registered" }
        entries.add(tab)
    }

    fun select(tab: BrowserTab?) {
        if (tab == null) {
            activeTab = null
            return
        }
        require(entries.any { it === tab }) { "Cannot select a tab outside this browser session" }
        activeTab = tab
    }

    fun remove(tab: BrowserTab): Boolean {
        val removed = entries.remove(tab)
        if (removed && activeTab === tab) activeTab = null
        return removed
    }

    /** Replace a tab without changing its stable identity or its position in the switcher. */
    fun replaceAt(index: Int, replacement: BrowserTab) {
        require(index in entries.indices) { "Tab index is outside this browser session" }
        val current = entries[index]
        require(current.sessionId == replacement.sessionId) { "Replacement must retain the tab identity" }
        require(entries.withIndex().none { (position, tab) -> position != index && tab.sessionId == replacement.sessionId }) {
            "Replacement tab identity is already in use"
        }
        entries[index] = replacement
        if (activeTab === current) activeTab = replacement
    }

    fun clear() {
        entries.clear()
        activeTab = null
    }

    fun contains(tab: BrowserTab): Boolean = entries.any { it === tab }
    fun indexOf(tab: BrowserTab): Int = entries.indexOf(tab)
    val size: Int get() = entries.size
    val isEmpty: Boolean get() = entries.isEmpty()
}
