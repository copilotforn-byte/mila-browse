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
}

class MilaApplication : Application() {
    companion object {
        const val EXTRA_STORAGE_PROFILE_ID = "storage_profile_id"
        const val EXTRA_STORAGE_RESULT = "storage_result"
        const val RESULT_STORAGE_CLEARED = 1
        private const val ACTION_CLEAR_PROFILE_STORAGE = "com.milagrobrowser.app.action.CLEAR_PROFILE_STORAGE"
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
        // As in the launch path, route to native storage only when this exact profile
        // handle can be obtained. Never interpret an API/query failure as native support.
        val nativeProfile = if (existingSlot == null && supportsWebViewProfiles()) {
            runCatching { ProfileStore.getInstance().getOrCreateProfile(profileId) }
                .onFailure { android.util.Log.w("MilaBrowse", "Native profile unavailable while clearing $profileId; checking its isolated process", it) }
                .getOrNull()
        } else null
        if (nativeProfile != null) {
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
            if (supportsWebViewProfiles() && ProfileProcessSlots.existingSlot(this, profileId) == null) {
                runCatching { ProfileStore.getInstance().deleteProfile(profileId) }
                    .onFailure { android.util.Log.w("MilaBrowse", "Native profile data was cleared but its WebView handle could not be deleted", it) }
            } else {
                ProfileProcessSlots.release(this, profileId)
            }
            Profiles.removeMetadata(this, profileId)
            File(filesDir, "Offline/$profileId").deleteRecursively()
            File(File(filesDir, "ProfileWallpapers"), profileId).deleteRecursively()
            onComplete?.invoke()
        }
    }

    /** The Chromium HTTP cache is per isolated process. This launcher-side helper avoids creating a shared WebView. */
    fun clearBrowserCache(context: Context, onComplete: ((Boolean) -> Unit)? = null) {
        ProfileImageLoader.clearCache(context.applicationContext)
        onComplete?.invoke(true)
    }
}
