package com.milagrobrowser.app

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Single owner for profile WebView storage assignment and access.
 *
 * A profile is permanently pinned to either an AndroidX named WebView profile or one
 * isolated Android process/data directory. This engine never migrates cookies or
 * silently changes a stored assignment. UI activities receive an assignment and launch
 * the matching browser process; they do not independently choose a cookie jar.
 */
internal object MilaProfileStorageEngine {
    sealed class Route {
        object NamedWebViewProfile : Route()
        data class IsolatedProcess(val existingSlot: Int?) : Route()
    }

    /** Resolve a persisted assignment without creating, moving or deleting any data. */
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

    @android.annotation.SuppressLint("RequiresFeature")
    fun supportsNamedProfiles(): Boolean = runCatching {
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    }.getOrDefault(false)

    /** Get the exact named-profile handle or fail without switching to another store. */
    @android.annotation.SuppressLint("RequiresFeature")
    fun namedProfile(context: Context, profileId: String) =
        ProfileStore.getInstance().getOrCreateProfile(profileId).also { profile ->
            check(profile.name == profileId) { "Profile storage assignment mismatch" }
        }

    /**
     * Pin an already-resolved native profile without changing any existing process-slot
     * assignment. Call only after the provider returned the exact named profile handle.
     */
    fun markNamedBackend(context: Context, profileId: String) {
        require(profileId.isNotBlank()) { "Profile ID is empty" }
        check(ProfileProcessSlots.existingSlot(context, profileId) == null) {
            "This profile already owns process-isolated storage and cannot be moved."
        }
        if (!ProfileProcessSlots.isNativeProfile(context, profileId)) {
            ProfileProcessSlots.markNativeProfile(context, profileId)
        }
    }

    /** Resolve and permanently pin the named backend after exact profile lookup. */
    @android.annotation.SuppressLint("RequiresFeature")
    fun pinNamedStorage(context: Context, profileId: String) = namedProfile(context, profileId).also {
        markNamedBackend(context, profileId)
    }

    fun isNamedBackend(context: Context, profileId: String): Boolean =
        ProfileProcessSlots.isNativeProfile(context, profileId)

    fun existingProcessSlot(context: Context, profileId: String): Int? =
        ProfileProcessSlots.existingSlot(context, profileId)

    fun reserveProcessSlot(context: Context, profileId: String): Int =
        ProfileProcessSlots.slotFor(context, profileId)

    /** Release the mapping only after the caller has successfully wiped its store. */
    fun releaseBackend(context: Context, profileId: String) =
        ProfileProcessSlots.release(context, profileId)

    /** Delete a named profile only after its browser data has been cleared successfully. */
    @android.annotation.SuppressLint("RequiresFeature")
    fun deleteNamedProfile(profileId: String) {
        ProfileStore.getInstance().deleteProfile(profileId)
    }

    /** Bind before any other WebView operation except attachment to the view hierarchy. */
    @android.annotation.SuppressLint("RequiresFeature")
    fun bindNamedProfile(view: WebView, profileId: String) {
        WebViewCompat.setProfile(view, profileId)
        check(WebViewCompat.getProfile(view).name == profileId) {
            "WebView rejected this profile's storage partition"
        }
    }

    /**
     * Check a profile name without materializing a Profile wrapper. Some WebView
     * providers expose MULTI_PROFILE but return a broken boundary object from
     * getProfile(); AndroidX then dereferences getName() while constructing the
     * wrapper. The name list is the non-materializing source of truth.
     */
    internal fun namedProfileExists(profileNames: Collection<String>, profileId: String): Boolean =
        profileId.isNotBlank() && profileId in profileNames

    @android.annotation.SuppressLint("RequiresFeature")
    fun hasNamedProfile(context: Context, profileId: String): Boolean {
        if (profileId.isBlank() || !supportsNamedProfiles()) return false
        return runCatching {
            namedProfileExists(ProfileStore.getInstance().getAllProfileNames(), profileId)
        }.getOrDefault(true)
    }

    /**
     * Reserve or verify a profile's permanent backend before opening its browser task.
     * An existing named profile is never sent to a process-slot fallback. If a brand
     * new empty named profile fails its first probe, it must be deleted successfully
     * before the fallback store can be reserved.
     */
    @android.annotation.SuppressLint("RequiresFeature")
    fun assignForLaunch(context: Context, profileId: String, nativeAvailable: Boolean): Route {
        require(profileId.isNotBlank()) { "Profile ID is empty" }
        val existingSlot = ProfileProcessSlots.existingSlot(context, profileId)
        val nativeWasAssigned = ProfileProcessSlots.isNativeProfile(context, profileId)
        return when (val route = resolve(existingSlot, nativeWasAssigned, nativeAvailable)) {
            Route.NamedWebViewProfile -> {
                val store = ProfileStore.getInstance()
                // getProfile() constructs an AndroidX Profile wrapper and can throw
                // inside the provider boundary on otherwise feature-advertising WebView
                // builds. getAllProfileNames() lets us prove whether this exact name
                // already owns data without touching/constructing that wrapper.
                val namedProfileExisted = runCatching {
                    namedProfileExists(store.getAllProfileNames(), profileId)
                }.getOrElse { error ->
                    throw IllegalStateException(
                        "The WebView provider could not verify existing named profiles. No storage backend was changed.",
                        error
                    )
                }
                val probeResult = runCatching {
                    namedProfile(context, profileId)
                    val probe = WebView(context)
                    try {
                        bindNamedProfile(probe, profileId)
                    } finally {
                        runCatching { probe.stopLoading(); probe.destroy() }
                            .onFailure { error ->
                                android.util.Log.w("MilaProfileStorage", "Could not release profile assignment probe", error)
                            }
                    }
                }
                probeResult.exceptionOrNull()?.let { error ->
                    if (!mayFallbackFromUnassignedNamedProfile(
                            nativeWasAssigned = nativeWasAssigned,
                            existingSlot = existingSlot,
                            namedProfileExists = namedProfileExisted
                        )) {
                        throw IllegalStateException(
                            "The existing named WebView profile could not be verified. Its cookie store was kept and no fallback was opened.",
                            error
                        )
                    }
                    val removed = runCatching { store.deleteProfile(profileId) }.getOrDefault(false)
                    if (!removed) {
                        throw IllegalStateException(
                            "A new named WebView profile failed its first probe and could not be safely removed; no alternate store was assigned.",
                            error
                        )
                    }
                    return Route.IsolatedProcess(reserveProcessSlot(context, profileId))
                }
                markNamedBackend(context, profileId)
                route
            }
            is Route.IsolatedProcess -> {
                val slot = route.existingSlot ?: reserveProcessSlot(context, profileId)
                Route.IsolatedProcess(slot)
            }
        }
    }

    /** Pure browser-entry policy; callers cannot override an already persisted backend. */
    fun resolveBrowserEntry(
        privateSession: Boolean,
        requestedSlot: Int,
        existingSlot: Int?,
        nativeWasAssigned: Boolean,
        nativeAvailable: Boolean
    ): Route {
        if (privateSession) {
            return if (nativeAvailable) Route.NamedWebViewProfile else Route.IsolatedProcess(null)
        }
        val route = resolve(existingSlot, nativeWasAssigned, nativeAvailable)
        when (route) {
            Route.NamedWebViewProfile -> check(requestedSlot !in 0 until ProfileProcessSlots.COUNT) {
                "A process-slot launch was requested for a profile pinned to named WebView storage."
            }
            is Route.IsolatedProcess -> if (requestedSlot in 0 until ProfileProcessSlots.COUNT) {
                check(route.existingSlot == requestedSlot) {
                    "The requested WebView process slot does not own this profile's saved storage."
                }
            }
        }
        return route
    }

    /** Read the profile's saved assignment, then apply the pure browser-entry contract. */
    fun resolveBrowserEntry(
        context: Context,
        profileId: String,
        privateSession: Boolean,
        requestedSlot: Int,
        nativeAvailable: Boolean
    ): Route {
        require(profileId.isNotBlank() || privateSession) { "Profile ID is empty" }
        val existingSlot = if (privateSession) null else ProfileProcessSlots.existingSlot(context, profileId)
        val nativeWasAssigned = !privateSession && ProfileProcessSlots.isNativeProfile(context, profileId)
        return resolveBrowserEntry(privateSession, requestedSlot, existingSlot, nativeWasAssigned, nativeAvailable)
    }

    /** A failed named-profile probe can fall back only before a durable backend is assigned. */
    fun mayFallbackFromUnassignedNamedProfile(
        nativeWasAssigned: Boolean,
        existingSlot: Int?,
        namedProfileExists: Boolean = false
    ): Boolean = !nativeWasAssigned && existingSlot == null && !namedProfileExists

    /** A slot is valid only when process, launch request and persisted owner all agree. */
    fun ownsProcessSlot(requestedSlot: Int, currentProcessSlot: Int?, assignedProfileSlot: Int?): Boolean =
        requestedSlot in 0 until ProfileProcessSlots.COUNT &&
            currentProcessSlot == requestedSlot && assignedProfileSlot == requestedSlot

    /** Return the cookie manager belonging to the exact WebView instance's backend. */
    @android.annotation.SuppressLint("RequiresFeature")
    fun cookieManager(view: WebView, namedProfile: Boolean): CookieManager =
        if (namedProfile) WebViewCompat.getProfile(view).cookieManager else CookieManager.getInstance()

    /**
     * Read one profile's WebStorage in the process that owns it. Named profiles use
     * their own storage object; slot-backed profiles can only be accessed in their
     * matching WebView data-directory process.
     */
    @android.annotation.SuppressLint("RequiresFeature")
    fun webStorage(context: Context, profileId: String): WebStorage {
        require(profileId.isNotBlank()) { "Profile ID is empty" }
        val route = resolve(
            existingSlot = ProfileProcessSlots.existingSlot(context, profileId),
            nativeWasAssigned = ProfileProcessSlots.isNativeProfile(context, profileId),
            nativeAvailable = supportsNamedProfiles()
        )
        return when (route) {
            Route.NamedWebViewProfile -> pinNamedStorage(context, profileId).webStorage
            is Route.IsolatedProcess -> {
                val slot = route.existingSlot
                    ?: error("This profile has not opened its isolated browser storage yet.")
                check(ProfileProcessSlots.currentProcessSlot() == slot) {
                    "The site-data screen is not running in this profile's isolated process."
                }
                WebStorage.getInstance()
            }
        }
    }
}
