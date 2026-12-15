package com.milagrobrowser.app

/** Filters duplicate delivery of one New Tab gesture without blocking deliberate later taps. */
internal class MilaTabCreationGate(
    private val duplicateWindowMs: Long = 220L
) {
    private var lastAcceptedAtMs = Long.MIN_VALUE

    fun shouldAccept(nowMs: Long): Boolean {
        val previous = lastAcceptedAtMs
        if (previous != Long.MIN_VALUE && nowMs >= previous && nowMs - previous < duplicateWindowMs) {
            return false
        }
        lastAcceptedAtMs = nowMs
        return true
    }
}
