package com.milagrobrowser.app

/** Storage backend selection rules shared by the dashboard and browser entry point. */
internal object ProfileStorageRoutingPolicy {
    sealed class Route {
        object NamedWebViewProfile : Route()
        data class IsolatedProcess(val existingSlot: Int?) : Route()
    }

    fun resolve(
        existingSlot: Int?,
        nativeWasAssigned: Boolean,
        nativeAvailable: Boolean
    ): Route {
        require(existingSlot == null || existingSlot in 0 until ProfileProcessSlots.COUNT) {
            "Profile storage slot is outside the supported range."
        }
        check(!(nativeWasAssigned && existingSlot != null)) {
            "This profile has conflicting storage assignments. Its website data has been left untouched."
        }
        check(!(nativeWasAssigned && !nativeAvailable)) {
            "This profile uses WebView's named storage. Update Android System WebView before opening it; its data has not been moved or cleared."
        }
        return when {
            nativeWasAssigned -> Route.NamedWebViewProfile
            existingSlot != null -> Route.IsolatedProcess(existingSlot)
            nativeAvailable -> Route.NamedWebViewProfile
            else -> Route.IsolatedProcess(null)
        }
    }

    fun browserShouldUseNamedProfile(
        nativeAvailable: Boolean,
        privateSession: Boolean,
        requestedSlot: Int,
        existingSlot: Int?
    ): Boolean = nativeAvailable &&
        (privateSession || (requestedSlot !in 0 until ProfileProcessSlots.COUNT && existingSlot == null))

    /**
     * A failed named-profile probe may use a fresh process slot only when no durable
     * backend assignment exists. Once a profile has stored cookies in either backend,
     * switching stores would silently fork its login session.
     */
    fun mayFallbackFromUnassignedNamedProfile(nativeWasAssigned: Boolean, existingSlot: Int?): Boolean =
        !nativeWasAssigned && existingSlot == null

    /** A slot is valid only when the process and persisted owner agree with the launch. */
    fun ownsProcessSlot(requestedSlot: Int, currentProcessSlot: Int?, assignedProfileSlot: Int?): Boolean =
        requestedSlot in 0 until ProfileProcessSlots.COUNT &&
            currentProcessSlot == requestedSlot && assignedProfileSlot == requestedSlot
}
