package com.milagrobrowser.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.WebStorageCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewStartUpConfig
import androidx.webkit.WebViewStartUpResult
import androidx.webkit.WebViewStartupException
import androidx.webkit.WebViewOutcomeReceiver
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Implemented by browser windows so a profile's renderers can be released before data is wiped. */
interface ProfileSessionOwner {
    val profileSessionId: String
    fun releaseSessionsForDataClear()
    fun clearBrowserCacheForProfile()
}

class MilaApplication : Application() {
    companion object {
        const val EXTRA_STORAGE_PROFILE_ID = "storage_profile_id"
        const val EXTRA_STORAGE_RESULT = "storage_result"
        const val RESULT_STORAGE_CLEARED = 1
        const val RESULT_CACHE_CLEARED = 2
        const val EXTRA_CLEAR_CACHE_ONLY = "clear_cache_only"
        private const val ACTION_CLEAR_PROFILE_STORAGE = "com.milagrobrowser.app.action.CLEAR_PROFILE_STORAGE"
        private const val ACTION_CLEAR_PROFILE_CACHE = "com.milagrobrowser.app.action.CLEAR_PROFILE_CACHE"
    }

    private val launchThemeLock = Any()
    private var launchThemeConsumed = false

    fun consumeInitialLauncherTheme(): Boolean = synchronized(launchThemeLock) {
        if (launchThemeConsumed) false else {
            launchThemeConsumed = true
            true
        }
    }

    private var webViewProcess = false
    private val startupLock = Any()
    private val startupCallbacks = mutableListOf<() -> Unit>()
    @Volatile private var webViewStartupComplete = false

    /**
     * Android 9+ requires every process that hosts WebView to own a unique data directory.
     * Set the suffix here, before Application.onCreate, content activities, or any WebKit call.
     * The launcher/settings process deliberately never initializes WebView.
     */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val processName = Application.getProcessName()
        val suffix = ProfileProcessSlots.processSuffixForName(processName)
        if (suffix != null) {
            WebView.setDataDirectorySuffix(suffix)
            webViewProcess = true
        }
    }

    override fun onCreate() {
        super.onCreate()
        val isMainAppProcess = Application.getProcessName() == packageName
        if (!webViewProcess && !isMainAppProcess) {
            webViewStartupComplete = true
            return
        }
        // Keep the default process's existing AndroidX named profiles available on
        // providers that support MULTI_PROFILE. Fallback slot processes are also warmed
        // here, after attachBaseContext has assigned their independent data-directory suffix.
        val executor = Executors.newSingleThreadExecutor { task ->
            Thread(task, "Mila-WebView-Startup").apply { isDaemon = true }
        }
        val started = runCatching {
            val config = WebViewStartUpConfig.Builder(executor).build()
            WebViewCompat.startUpWebView(
                this,
                config,
                object : WebViewOutcomeReceiver<WebViewStartUpResult, WebViewStartupException> {
                    override fun onResult(result: WebViewStartUpResult) {
                        executor.shutdown()
                        finishWebViewStartup()
                    }
                    override fun onError(error: WebViewStartupException) {
                        android.util.Log.e("MilaBrowse", "WebView startup failed in ${Application.getProcessName()}", error)
                        executor.shutdown()
                        finishWebViewStartup()
                    }
                }
            )
        }.isSuccess
        if (!started) {
            executor.shutdown()
            finishWebViewStartup()
        }
    }

    fun afterWebViewStartup(callback: () -> Unit) {
        val runNow = synchronized(startupLock) {
            if (webViewStartupComplete) true else {
                startupCallbacks.add(callback)
                false
            }
        }
        android.util.Log.i("MilaWebViewStartup", "Startup callback ${if (runNow) "running immediately" else "queued"}; process=${Application.getProcessName()}")
        if (runNow) callback()
    }

    private fun finishWebViewStartup() {
        val callbacks = synchronized(startupLock) {
            webViewStartupComplete = true
            startupCallbacks.toList().also { startupCallbacks.clear() }
        }
        android.util.Log.i("MilaWebViewStartup", "Startup complete; releasing ${callbacks.size} queued callbacks in ${Application.getProcessName()}")
        callbacks.forEach { callback -> callback() }
    }

    private val ownerLock = Any()
    private val sessionOwners = mutableListOf<WeakReference<ProfileSessionOwner>>()
    private val privateSessionOwners = mutableSetOf<ProfileSessionOwner>()
    private val privateReadyCallbacks = mutableListOf<(Boolean) -> Unit>()
    private var privateStoreReady = false
    private var privateStorePreparing = false

    /** True only in the default process and when the provider exposes AndroidX named profiles. */
    @android.annotation.SuppressLint("RequiresFeature")
    fun supportsWebViewProfiles(): Boolean = !webViewProcess &&
        MilaProfileStorageEngine.supportsNamedProfiles()

    /** API 28+ has process/data-directory isolation as a provider-independent fallback. */
    fun supportsIsolatedProfiles(): Boolean = true

    fun registerSessionOwner(owner: ProfileSessionOwner) {
        synchronized(ownerLock) {
            sessionOwners.removeAll { it.get() == null || it.get() === owner }
            sessionOwners.add(WeakReference(owner))
        }
    }

    fun unregisterSessionOwner(owner: ProfileSessionOwner) {
        synchronized(ownerLock) {
            sessionOwners.removeAll { it.get() == null || it.get() === owner }
            privateSessionOwners.remove(owner)
        }
    }

    /** All private windows share a dedicated private-only process and data directory. */
    fun beginPrivateSession(owner: ProfileSessionOwner, onReady: (Boolean) -> Unit) {
        if (supportsWebViewProfiles()) {
            onReady(true)
            return
        }
        val shouldClear = synchronized(ownerLock) {
            privateSessionOwners.add(owner)
            if (privateStoreReady) false else {
                privateReadyCallbacks.add(onReady)
                if (privateStorePreparing) false else {
                    privateStorePreparing = true
                    true
                }
            }
        }
        if (shouldClear) clearPrivateStoreAndNotify()
        else if (synchronized(ownerLock) { privateStoreReady }) onReady(true)
    }

    /** Clear the private partition only after its last private browser window closes. */
    fun endPrivateSession(owner: ProfileSessionOwner, onComplete: (() -> Unit)? = null) {
        if (supportsWebViewProfiles()) {
            deleteProfileData(owner.profileSessionId) { onComplete?.invoke() }
            return
        }
        val shouldClear = synchronized(ownerLock) {
            privateSessionOwners.remove(owner)
            if (privateSessionOwners.isEmpty()) {
                privateStoreReady = false
                if (!privateStorePreparing) {
                    privateStorePreparing = true
                    true
                } else false
            } else false
        }
        if (shouldClear) clearPrivateStoreAndNotify { success -> if (success) onComplete?.invoke() }
        else onComplete?.invoke()
    }

    fun clearPrivateSessionData(onComplete: (() -> Unit)? = null) {
        clearDefaultBrowsingData { success ->
            if (success) onComplete?.invoke()
            else android.util.Log.e("MilaBrowse", "Private browsing data could not be completely cleared")
        }
    }

    private fun clearPrivateStoreAndNotify(onComplete: ((Boolean) -> Unit)? = null) {
        clearDefaultBrowsingData { success ->
            val callbacks = synchronized(ownerLock) {
                privateStorePreparing = false
                privateStoreReady = success
                privateReadyCallbacks.toList().also { privateReadyCallbacks.clear() }
            }
            callbacks.forEach { callback -> callback(success) }
            onComplete?.invoke(success)
        }
    }

    /** Clear only the Chromium HTTP/resource cache for this exact isolated profile. */
    fun clearCurrentProcessProfileCache(profileId: String, expectedSlot: Int, onComplete: (Boolean) -> Unit) {
        val processSlot = ProfileProcessSlots.currentProcessSlot()
        if (processSlot == null || processSlot != expectedSlot) {
            android.util.Log.e("MilaBrowse", "Refusing to clear the wrong WebView cache for $profileId")
            onComplete(false)
            return
        }
        val owners = synchronized(ownerLock) {
            sessionOwners.removeAll { it.get() == null }
            sessionOwners.mapNotNull { it.get() }.filter { it.profileSessionId == profileId }
        }
        val success = runCatching {
            if (owners.isNotEmpty()) owners.forEach { it.clearBrowserCacheForProfile() }
            else {
                val probe = WebView(this)
                try { probe.clearCache(true) } finally { probe.destroy() }
            }
        }.onFailure { android.util.Log.e("MilaBrowse", "Could not clear website cache for $profileId", it) }.isSuccess
        onComplete(success)
    }

    @android.annotation.SuppressLint("RequiresFeature")
    private fun clearNativeProfileCache(profileId: String): Boolean {
        val owners = synchronized(ownerLock) {
            sessionOwners.removeAll { it.get() == null }
            sessionOwners.mapNotNull { it.get() }.filter { it.profileSessionId == profileId }
        }
        return runCatching {
            if (owners.isNotEmpty()) owners.forEach { it.clearBrowserCacheForProfile() }
            else {
                MilaProfileStorageEngine.namedProfile(this, profileId)
                val probe = WebView(this)
                try {
                    MilaProfileStorageEngine.bindNamedProfile(probe, profileId)
                    MilaProfileStorageEngine.markNamedBackend(this, profileId)
                    probe.clearCache(true)
                } finally { probe.destroy() }
            }
        }.onFailure { android.util.Log.e("MilaBrowse", "Could not clear native website cache for $profileId", it) }.isSuccess
    }

    /** Release every live renderer before clearing its process-local website storage. */
    private fun releaseProfileOwners(profileId: String): Boolean {
        val owners = synchronized(ownerLock) {
            sessionOwners.removeAll { it.get() == null }
            sessionOwners.mapNotNull { it.get() }.filter { it.profileSessionId == profileId }
        }
        var success = true
        owners.forEach { owner ->
            runCatching { owner.releaseSessionsForDataClear() }.onFailure { error ->
                success = false
                android.util.Log.e("MilaBrowse", "Could not release browser renderers for profile $profileId", error)
            }
        }
        return success
    }

    /** Clears the default WebView store in the calling isolated process only. */
    fun clearCurrentProcessProfileData(profileId: String, expectedSlot: Int, onComplete: (Boolean) -> Unit) {
        val processSlot = ProfileProcessSlots.currentProcessSlot()
        if (processSlot == null || processSlot != expectedSlot) {
            android.util.Log.e("MilaBrowse", "Refusing to clear the wrong WebView data directory for $profileId")
            onComplete(false)
            return
        }
        if (!releaseProfileOwners(profileId)) {
            onComplete(false)
            return
        }
        clearDefaultBrowsingData(onComplete)
    }

    /**
     * Delete DOM storage first, then remove cookies and flush them to disk. A failed
     * WebStorage operation or cookie API call is reported as failure; callers retain
     * the profile backend mapping and must not recycle that storage directory.
     */
    private fun clearStorageAndCookies(
        storage: WebStorage,
        cookies: CookieManager,
        onComplete: (Boolean) -> Unit
    ) {
        val completed = AtomicBoolean(false)
        val finishOnce: (Boolean) -> Unit = { success ->
            if (completed.compareAndSet(false, true)) onComplete(success)
        }
        val clearCookies: () -> Unit = {
            runCatching {
                // The Boolean indicates whether any cookies existed, not whether the
                // clear operation itself was accepted. A false result with an empty jar
                // is valid; successful callback + flush is the completion contract.
                cookies.removeAllCookies {
                    runCatching { cookies.flush() }
                        .onSuccess { finishOnce(true) }
                        .onFailure { error ->
                            android.util.Log.e("MilaBrowse", "Could not flush cleared profile cookies", error)
                            finishOnce(false)
                        }
                }
            }.onFailure { error ->
                android.util.Log.e("MilaBrowse", "Could not clear profile cookies", error)
                finishOnce(false)
            }
        }
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                WebStorageCompat.deleteBrowsingData(storage, Runnable { clearCookies() })
            } else {
                storage.deleteAllData()
                clearCookies()
            }
        }.onFailure { error ->
            android.util.Log.w("MilaBrowse", "Provider browsing-data deletion failed; trying its legacy storage clear", error)
            runCatching { storage.deleteAllData() }
                .onSuccess { clearCookies() }
                .onFailure { fallbackError ->
                    android.util.Log.e("MilaBrowse", "Could not clear profile WebStorage", fallbackError)
                    finishOnce(false)
                }
        }
    }

    private fun clearDefaultBrowsingData(onComplete: (Boolean) -> Unit) {
        val storage = runCatching { WebStorage.getInstance() }.getOrElse { error ->
            android.util.Log.e("MilaBrowse", "Could not access profile WebStorage", error)
            onComplete(false)
            return
        }
        val cookies = runCatching { CookieManager.getInstance() }.getOrElse { error ->
            android.util.Log.e("MilaBrowse", "Could not access profile CookieManager", error)
            onComplete(false)
            return
        }
        clearStorageAndCookies(storage, cookies, onComplete)
    }

    /**
     * Wipe a profile from the launcher/settings process by invoking a maintenance service
     * inside that profile's own WebView process. CookieManager/WebStorage are process-local.
     */
    @android.annotation.SuppressLint("RequiresFeature")
    private fun clearNativeWebViewProfile(
        profile: androidx.webkit.Profile,
        profileId: String,
        onComplete: (Boolean) -> Unit
    ) {
        if (!releaseProfileOwners(profileId)) {
            onComplete(false)
            return
        }
        clearStorageAndCookies(profile.webStorage, profile.cookieManager, onComplete)
    }

    @android.annotation.SuppressLint("RequiresFeature")
    private fun clearProfileDataInternal(profileId: String, onComplete: (Boolean) -> Unit) {
        if (profileId.isBlank()) {
            onComplete(false)
            return
        }
        val nativeAvailable = supportsWebViewProfiles()
        val route = runCatching {
            MilaProfileStorageEngine.resolve(
                existingSlot = MilaProfileStorageEngine.existingProcessSlot(this, profileId),
                nativeWasAssigned = MilaProfileStorageEngine.isNamedBackend(this, profileId),
                nativeAvailable = nativeAvailable
            )
        }.getOrElse { error ->
            android.util.Log.e("MilaBrowse", "Refusing unsafe profile-data clear for $profileId", error)
            onComplete(false)
            return
        }
        val nativeProfile = if (route === MilaProfileStorageEngine.Route.NamedWebViewProfile) {
            runCatching { MilaProfileStorageEngine.namedProfile(this, profileId) }
                .onFailure { android.util.Log.e("MilaBrowse", "Could not open named profile storage for $profileId", it) }
                .getOrNull()
        } else null
        if (route === MilaProfileStorageEngine.Route.NamedWebViewProfile && nativeProfile == null) {
            onComplete(false)
            return
        }
        if (nativeProfile != null) {
            MilaProfileStorageEngine.markNamedBackend(this, profileId)
            clearNativeWebViewProfile(nativeProfile, profileId, onComplete)
            return
        }
        val processRoute = route as? MilaProfileStorageEngine.Route.IsolatedProcess
            ?: run {
                onComplete(false)
                return
            }
        val slot = runCatching {
            processRoute.existingSlot ?: MilaProfileStorageEngine.reserveProcessSlot(this, profileId)
        }.getOrElse {
            android.util.Log.e("MilaBrowse", "Could not locate profile storage slot", it)
            onComplete(false)
            return
        }
        if (ProfileProcessSlots.currentProcessSlot() == slot) {
            clearCurrentProcessProfileData(profileId, slot, onComplete)
            return
        }
        val resultReceiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                onComplete(resultCode == RESULT_STORAGE_CLEARED)
            }
        }
        val serviceIntent = ProfileProcessSlots.serviceIntent(this, slot).apply {
            action = ACTION_CLEAR_PROFILE_STORAGE
            putExtra(EXTRA_STORAGE_PROFILE_ID, profileId)
            putExtra(EXTRA_STORAGE_RESULT, resultReceiver)
        }
        runCatching { startService(serviceIntent) }
            .onFailure {
                android.util.Log.e("MilaBrowse", "Could not start isolated profile storage cleanup", it)
                onComplete(false)
            }
    }

    fun clearProfileData(
        profileId: String,
        onComplete: (() -> Unit)? = null,
        onResult: ((Boolean) -> Unit)? = null
    ) {
        clearProfileDataInternal(profileId) { storageCleared ->
            val success = if (storageCleared) {
                runCatching {
                    Profiles.clearHistory(this, profileId)
                    Profiles.clearSession(this, profileId)
                }.onFailure { error ->
                    android.util.Log.e("MilaBrowse", "Saved profile data cleanup failed for $profileId", error)
                }.isSuccess
            } else false
            if (success) onComplete?.invoke()
            else android.util.Log.e("MilaBrowse", "Profile data cleanup failed for $profileId")
            onResult?.invoke(success)
        }
    }

    @android.annotation.SuppressLint("RequiresFeature")
    fun deleteProfileData(
        profileId: String,
        onComplete: (() -> Unit)? = null,
        onResult: ((Boolean) -> Unit)? = null
    ) {
        if (profileId.isBlank()) {
            onResult?.invoke(false)
            return
        }
        clearProfileDataInternal(profileId) { storageCleared ->
            if (!storageCleared) {
                android.util.Log.e("MilaBrowse", "Refusing to release profile storage after an incomplete wipe")
                onResult?.invoke(false)
                return@clearProfileDataInternal
            }

            // Remove profile-local files before releasing the pinned WebView backend.
            // On failure the profile remains visible and keeps its original assignment,
            // so the owner can retry cleanup instead of silently creating a new store.
            val localFilesRemoved = runCatching {
                val offlineDirectory = File(filesDir, "Offline/$profileId")
                val wallpaperDirectory = File(File(filesDir, "ProfileWallpapers"), profileId)
                (!offlineDirectory.exists() || offlineDirectory.deleteRecursively()) &&
                    (!wallpaperDirectory.exists() || wallpaperDirectory.deleteRecursively())
            }.onFailure { error ->
                android.util.Log.e("MilaBrowse", "Could not remove local profile files for $profileId", error)
            }.getOrDefault(false)
            if (!localFilesRemoved) {
                onResult?.invoke(false)
                return@clearProfileDataInternal
            }

            if (MilaProfileStorageEngine.isNamedBackend(this, profileId)) {
                if (!supportsWebViewProfiles()) {
                    android.util.Log.e("MilaBrowse", "Keeping named profile assignment because its provider is unavailable")
                    onResult?.invoke(false)
                    return@clearProfileDataInternal
                }
                val removed = runCatching {
                    MilaProfileStorageEngine.deleteNamedProfile(profileId)
                    true
                }.onFailure { error ->
                    android.util.Log.e("MilaBrowse", "Could not delete cleared named WebView profile $profileId", error)
                }.getOrDefault(false)
                if (!removed) {
                    // Keep visible metadata and the backend marker for a safe retry.
                    onResult?.invoke(false)
                    return@clearProfileDataInternal
                }
            }

            val metadataRemoved = runCatching {
                Profiles.removeMetadata(this, profileId)
            }.onFailure { error ->
                android.util.Log.e("MilaBrowse", "Could not remove profile metadata for $profileId", error)
            }.isSuccess
            if (!metadataRemoved) {
                // Do not recycle the old storage mapping if metadata still references it.
                onResult?.invoke(false)
                return@clearProfileDataInternal
            }

            runCatching { MilaProfileStorageEngine.releaseBackend(this, profileId) }
                .onFailure { error ->
                    android.util.Log.e("MilaBrowse", "Profile was deleted but its empty backend reservation could not be released", error)
                }
            onComplete?.invoke()
            onResult?.invoke(true)
        }
    }

    /** Clears Chromium's website cache separately inside every profile partition. */
    @android.annotation.SuppressLint("RequiresFeature")
    fun clearBrowserCache(context: Context, onComplete: ((Boolean) -> Unit)? = null) {
        val appContext = context.applicationContext
        ProfileImageLoader.clearCache(appContext)
        val profileIds = Profiles.all(appContext).map { it.id }
        if (profileIds.isEmpty()) {
            onComplete?.invoke(true)
            return
        }
        val nativeProfilesAvailable = supportsWebViewProfiles()
        val pinnedNativeIds = profileIds.filter { MilaProfileStorageEngine.isNamedBackend(appContext, it) }
        val unsupportedNativeIds = if (nativeProfilesAvailable) emptyList() else pinnedNativeIds
        val nativeIds = if (nativeProfilesAvailable) {
            profileIds.filter { MilaProfileStorageEngine.existingProcessSlot(appContext, it) == null }
        } else emptyList()
        val fallbackIds = profileIds.filter { id ->
            id !in pinnedNativeIds && (MilaProfileStorageEngine.existingProcessSlot(appContext, id) != null || !nativeProfilesAvailable)
        }
        var allSucceeded = unsupportedNativeIds.isEmpty()

        fun finishFallback(index: Int) {
            if (index >= fallbackIds.size) {
                onComplete?.invoke(allSucceeded)
                return
            }
            val profileId = fallbackIds[index]
            val slot = MilaProfileStorageEngine.existingProcessSlot(appContext, profileId)
                ?: runCatching { MilaProfileStorageEngine.reserveProcessSlot(appContext, profileId) }.getOrNull()
            if (slot == null) {
                allSucceeded = false
                finishFallback(index + 1)
                return
            }
            if (ProfileProcessSlots.currentProcessSlot() == slot) {
                clearCurrentProcessProfileCache(profileId, slot) { success ->
                    allSucceeded = allSucceeded && success
                    finishFallback(index + 1)
                }
                return
            }
            val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                    allSucceeded = allSucceeded && (resultCode == RESULT_CACHE_CLEARED)
                    finishFallback(index + 1)
                }
            }
            val serviceIntent = ProfileProcessSlots.serviceIntent(appContext, slot).apply {
                action = ACTION_CLEAR_PROFILE_CACHE
                putExtra(EXTRA_STORAGE_PROFILE_ID, profileId)
                putExtra(EXTRA_CLEAR_CACHE_ONLY, true)
                putExtra(EXTRA_STORAGE_RESULT, receiver)
            }
            runCatching { appContext.startService(serviceIntent) }.onFailure {
                android.util.Log.e("MilaBrowse", "Could not start cache cleanup for $profileId", it)
                allSucceeded = false
                finishFallback(index + 1)
            }
        }

        afterWebViewStartup {
            Handler(Looper.getMainLooper()).post {
                nativeIds.forEach { profileId ->
                    if (!clearNativeProfileCache(profileId)) allSucceeded = false
                }
                finishFallback(0)
            }
        }
    }
}
