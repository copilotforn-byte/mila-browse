package com.milagrobrowser.app

/** Prevents repeated renderer callbacks from continually postponing one recovery timer per tab. */
internal class BrowserRendererRecoveryGate {
    private val pendingTabIds = mutableSetOf<String>()

    @Synchronized
    fun trySchedule(tabId: String): Boolean = tabId.isNotBlank() && pendingTabIds.add(tabId)

    @Synchronized
    fun complete(tabId: String): Boolean = pendingTabIds.remove(tabId)

    @Synchronized
    fun clear() = pendingTabIds.clear()
}
