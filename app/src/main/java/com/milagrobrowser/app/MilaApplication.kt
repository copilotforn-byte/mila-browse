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
        if (runNow) callback()
    }

    private fun finishWebViewStartup() {
        val callbacks = synchronized(startupLock) {
            webViewStartupComplete = true
            startupCallbacks.toList().also { startupCallbacks.clear() }
        }
        callbacks.forEach { callback -> callback() }
    }

    private val ownerLock = Any()
    private val sessionOwners = mutableListOf<WeakReference<ProfileSessionOwner>>()
    private val privateSessionOwners = mutableSetOf<ProfileSessionOwner>()
    private val privateReadyCallbacks = mutableListOf<() -> Unit>()
    private var privateStoreReady = false
    private var privateStorePreparing = false

    /** True only in the default process and when the provider exposes AndroidX named profiles. */
    @android.annotation.SuppressLint("RequiresFeature")
    fun supportsWebViewProfiles(): Boolean = !webViewProcess && runCatching {
        // MULTI_PROFILE is the storage-isolation capability. MULTI_PROCESS is a
        // separate renderer capability and must not gate access to existing profile
        // stores, or an upgrade could strand a user's saved cookies in a new process.
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    }.getOrDefault(false)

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
    fun beginPrivateSession(owner: ProfileSessionOwner, onReady: () -> Unit) {
        if (supportsWebViewProfiles()) {
            onReady()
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
        else if (synchronized(ownerLock) { privateStoreReady }) onReady()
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
        if (shouldClear) clearPrivateStoreAndNotify(onComplete) else onComplete?.invoke()
    }

    fun clearPrivateSessionData(onComplete: (() -> Unit)? = null) {
        clearDefaultBrowsingData { onComplete?.invoke() }
    }

    private fun clearPrivateStoreAndNotify(onComplete: (() -> Unit)? = null) {
        clearDefaultBrowsingData {
            val callbacks = synchronized(ownerLock) {
                privateStorePreparing = false
                privateStoreReady = true
                privateReadyCallbacks.toList().also { privateReadyCallbacks.clear() }
            }
            callbacks.forEach { callback -> callback() }
            onComplete?.invoke()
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
                ProfileStore.getInstance().getOrCreateProfile(profileId)
                val probe = WebView(this)
                try {
                    WebViewCompat.setProfile(probe, profileId)
                    check(WebViewCompat.getProfile(probe).name == profileId) { "WebView cache profile mismatch" }
                    ProfileProcessSlots.markNativeProfile(this, profileId)
                    probe.clearCache(true)
                } finally { probe.destroy() }
            }
        }.onFailure { android.util.Log.e("MilaBrowse", "Could not clear native website cache for $profileId", it) }.isSuccess
    }

    /** Clears the default WebView store in the calling isolated process only. */
    fun clearCurrentProcessProfileData(profileId: String, expectedSlot: Int, onComplete: () -> Unit) {
        val processSlot = ProfileProcessSlots.currentProcessSlot()
        if (processSlot == null || processSlot != expectedSlot) {
            android.util.Log.e("MilaBrowse", "Refusing to clear the wrong WebView data directory for $profileId")
            onComplete()
            return
        }
        val owners = synchronized(ownerLock) {
            sessionOwners.removeAll { it.get() == null }
            sessionOwners.mapNotNull { it.get() }.filter { it.profileSessionId == profileId }
        }
        owners.forEach { owner -> runCatching { owner.releaseSessionsForDataClear() } }
        clearDefaultBrowsingData(onComplete)
    }

    private fun clearDefaultBrowsingData(onComplete: () -> Unit) {
        val completed = AtomicBoolean(false)
        val finishOnce = { if (completed.compareAndSet(false, true)) onComplete() }
        val clearCookies = {
            val cookies = CookieManager.getInstance()
            runCatching {
                cookies.removeAllCookies {
                    runCatching { cookies.flush() }
                    finishOnce()
                }
            }.onFailure {
                runCatching { cookies.removeAllCookie(); cookies.flush() }
                finishOnce()
            }
        }
        runCatching {
            val storage = WebStorage.getInstance()
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                WebStorageCompat.deleteBrowsingData(storage, Runnable { clearCookies() })
            } else {
                storage.deleteAllData()
                clearCookies()
            }
        }.onFailure {
            runCatching { WebStorage.getInstance().deleteAllData() }
            clearCookies()
        }
    }

    /**
     * Wipe a profile from the launcher/settings process by invoking a maintenance service
     * inside that profile's own WebView process. CookieManager/WebStorage are process-local.
     */
    @android.annotation.SuppressLint("RequiresFeature")
    private fun clearNativeWebViewProfile(profile: androidx.webkit.Profile, profileId: String, onComplete: (Boolean) -> Unit) {
        val owners = synchronized(ownerLock) {
            sessionOwners.removeAll { it.get() == null }
            sessionOwners.mapNotNull { it.get() }.filter { it.profileSessionId == profileId }
        }
        owners.forEach { owner -> runCatching { owner.releaseSessionsForDataClear() } }
        val done = AtomicBoolean(false)
        val finish = { success: Boolean -> if (done.compareAndSet(false, true)) onComplete(success) }
        runCatching {
            val clearCookies = {
                runCatching {
                    profile.cookieManager.removeAllCookies {
                        runCatching { profile.cookieManager.flush() }
                        finish(true)
                    }
                }.onFailure { finish(false) }
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                WebStorageCompat.deleteBrowsingData(profile.webStorage, Runnable { clearCookies() })
            } else {
                profile.webStorage.deleteAllData()
                clearCookies()
            }
        }.onFailure {
            android.util.Log.e("MilaBrowse", "Could not clear native WebView profile $profileId", it)
            finish(false)
        }
    }

    @android.annotation.SuppressLint("RequiresFeature")
    private fun clearProfileDataInternal(profileId: String, onComplete: (Boolean) -> Unit) {
        if (profileId.isBlank()) {
            onComplete(false)
            return
        }
        val existingSlot = ProfileProcessSlots.existingSlot(this, profileId)
        val nativeWasAssigned = ProfileProcessSlots.isNativeProfile(this, profileId)
        val nativeAvailable = supportsWebViewProfiles()
        if (nativeWasAssigned && existingSlot != null) {
            android.util.Log.e("MilaBrowse", "Profile $profileId has conflicting storage-backend records")
            onComplete(false)
            return
        }
        if (nativeWasAssigned && !nativeAvailable) {
            android.util.Log.e("MilaBrowse", "Refusing to clear $profileId through a different storage backend")
            onComplete(false)
            return
        }
        // Once a profile uses AndroidX named storage, never fall back to a process
        // slot on a transient API failure: that would clear a different cookie jar.
        val nativeProfile = if (existingSlot == null && nativeAvailable) {
            runCatching { ProfileStore.getInstance().getOrCreateProfile(profileId) }
                .onFailure { android.util.Log.e("MilaBrowse", "Could not open native profile storage for $profileId", it) }
                .getOrNull()
        } else null
        if (nativeAvailable && existingSlot == null && nativeProfile == null) {
            onComplete(false)
            return
        }
        if (nativeProfile != null) {
            ProfileProcessSlots.markNativeProfile(this, profileId)
            clearNativeWebViewProfile(nativeProfile, profileId, onComplete)
            return
        }
        val slot = runCatching { existingSlot ?: ProfileProcessSlots.slotFor(this, profileId) }.getOrElse {
            android.util.Log.e("MilaBrowse", "Could not locate profile storage slot", it)
            onComplete(false)
            return
        }
        if (ProfileProcessSlots.currentProcessSlot() == slot) {
            clearCurrentProcessProfileData(profileId, slot) { onComplete(true) }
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

    fun clearProfileData(profileId: String, onComplete: (() -> Unit)? = null) {
        clearProfileDataInternal(profileId) { success ->
            if (success) {
                Profiles.clearHistory(this, profileId)
                Profiles.clearSession(this, profileId)
                onComplete?.invoke()
            } else {
                android.util.Log.e("MilaBrowse", "Profile data cleanup failed for $profileId")
            }
        }
    }

    @android.annotation.SuppressLint("RequiresFeature")
    fun deleteProfileData(profileId: String, onComplete: (() -> Unit)? = null) {
        if (profileId.isBlank()) {
            onComplete?.invoke()
            return
        }
        clearProfileDataInternal(profileId) { success ->
            if (!success) {
                android.util.Log.e("MilaBrowse", "Refusing to release profile slot without wiping its browser data")
                return@clearProfileDataInternal
            }
            if (ProfileProcessSlots.isNativeProfile(this, profileId)) {
                if (!supportsWebViewProfiles()) {
                    android.util.Log.e("MilaBrowse", "Keeping native profile metadata because its storage provider is unavailable")
                    return@clearProfileDataInternal
                }
                val removed = runCatching { ProfileStore.getInstance().deleteProfile(profileId); true }
                    .onFailure { android.util.Log.w("MilaBrowse", "Native profile data was cleared but its WebView handle could not be deleted", it) }
                    .getOrDefault(false)
                // Keep the native-backend marker if the provider refuses deletion. Never
                // let the same profile ID be reassigned to a different cookie directory.
                if (removed) ProfileProcessSlots.release(this, profileId)
            } else {
                ProfileProcessSlots.release(this, profileId)
            }
            Profiles.removeMetadata(this, profileId)
            File(filesDir, "Offline/$profileId").deleteRecursively()
            File(File(filesDir, "ProfileWallpapers"), profileId).deleteRecursively()
            onComplete?.invoke()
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
        val pinnedNativeIds = profileIds.filter { ProfileProcessSlots.isNativeProfile(appContext, it) }
        val unsupportedNativeIds = if (nativeProfilesAvailable) emptyList() else pinnedNativeIds
        val nativeIds = if (nativeProfilesAvailable) {
            profileIds.filter { ProfileProcessSlots.existingSlot(appContext, it) == null }
        } else emptyList()
        val fallbackIds = profileIds.filter { id ->
            id !in pinnedNativeIds && (ProfileProcessSlots.existingSlot(appContext, id) != null || !nativeProfilesAvailable)
        }
        var allSucceeded = unsupportedNativeIds.isEmpty()

        fun finishFallback(index: Int) {
            if (index >= fallbackIds.size) {
                onComplete?.invoke(allSucceeded)
                return
            }
            val profileId = fallbackIds[index]
            val slot = ProfileProcessSlots.existingSlot(appContext, profileId)
                ?: runCatching { ProfileProcessSlots.slotFor(appContext, profileId) }.getOrNull()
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
