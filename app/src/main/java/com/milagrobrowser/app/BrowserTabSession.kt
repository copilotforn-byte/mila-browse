package com.milagrobrowser.app

/** Stable identity required by the tab-session model; deliberately contains no Android types. */
internal interface BrowserTabIdentity {
    val sessionId: String
}

/**
 * Owns one profile window's ordered tab set and selected-tab identity.
 * Generic tab identities keep membership/selection rules testable without WebView or Activity.
 */
internal class BrowserTabSession<T : BrowserTabIdentity> {
    private val entries = mutableListOf<T>()
    val tabs: List<T> get() = entries
    var activeTab: T? = null
        private set

    fun add(tab: T) {
        require(entries.none { it === tab }) { "Tab is already registered" }
        require(entries.none { it.sessionId == tab.sessionId }) { "Tab session ID is already registered" }
        entries.add(tab)
    }

    fun select(tab: T?) {
        if (tab == null) {
            activeTab = null
            return
        }
        require(entries.any { it === tab }) { "Cannot select a tab outside this browser session" }
        activeTab = tab
    }

    fun remove(tab: T): Boolean {
        // Membership, selection and replacement are identity-based. Use the same
        // rule here so a custom tab type with value equality cannot remove a sibling.
        val index = entries.indexOfFirst { it === tab }
        if (index < 0) return false
        val removed = entries.removeAt(index)
        if (activeTab === removed) activeTab = null
        return true
    }

    /** Replace a tab without changing its stable identity or its position in the switcher. */
    fun replaceAt(index: Int, replacement: T) {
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

    fun contains(tab: T): Boolean = entries.any { it === tab }
    fun indexOf(tab: T): Int = entries.indexOf(tab)
    val size: Int get() = entries.size
    val isEmpty: Boolean get() = entries.isEmpty()
}
