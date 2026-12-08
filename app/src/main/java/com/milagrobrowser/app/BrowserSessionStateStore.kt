package com.milagrobrowser.app

import android.content.Context
import android.os.Bundle
import android.os.Parcel
import android.util.AtomicFile
import android.util.Log
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.File
import java.io.IOException

/**
 * Durable, bounded WebView navigation snapshots, kept outside SharedPreferences.
 *
 * Only navigation state is stored here. Cookies, local storage and other website data
 * remain owned by the profile's isolated WebView data directory.
 */
internal object BrowserSessionStateStore {
    private const val TAG = "MilaTabState"
    private const val MAGIC = 0x4D494C41 // MILA
    private const val FORMAT_VERSION = 1
    private const val MAX_STATE_BYTES = 96 * 1024
    private const val MAX_FILE_BYTES = 112 * 1024

    private fun validKey(value: String): Boolean =
        value.matches(Regex("[A-Za-z0-9_-]{1,100}"))

    private fun stateFile(context: Context, profileId: String, tabId: String): AtomicFile? {
        if (!validKey(profileId) || !validKey(tabId)) return null
        val directory = File(File(context.filesDir, "BrowserSessions"), profileId)
        if (!directory.exists() && !directory.mkdirs()) return null
        return AtomicFile(File(directory, "tab_$tabId.state"))
    }

    /** Save a bounded state snapshot for one stable tab identity. Must run on UI thread. */
    fun save(
        context: Context,
        profileId: String,
        tabId: String,
        expectedUrl: String,
        webView: WebView
    ): Boolean {
        if (expectedUrl.isBlank() || expectedUrl.length > 4096) return false
        val file = stateFile(context, profileId, tabId) ?: return false
        val state = Bundle()
        val captured = runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SAVE_STATE)) {
                WebViewCompat.saveState(webView, state, MAX_STATE_BYTES, true)
                true
            } else {
                // Older providers can still save history, but their payload is capped below.
                webView.saveState(state) != null
            }
        }.onFailure {
            Log.w(TAG, "WebView history snapshot failed for tab $tabId", it)
        }.getOrDefault(false)
        if (!captured) return false

        val parcel = Parcel.obtain()
        return try {
            parcel.writeInt(MAGIC)
            parcel.writeInt(FORMAT_VERSION)
            parcel.writeString(expectedUrl)
            parcel.writeBundle(state)
            val bytes = parcel.marshall()
            if (bytes.isEmpty() || bytes.size > MAX_FILE_BYTES) {
                Log.w(TAG, "Tab history snapshot exceeded the safe size limit for $tabId")
                return false
            }
            val output = file.startWrite()
            try {
                output.write(bytes)
                file.finishWrite(output)
                true
            } catch (error: Exception) {
                file.failWrite(output)
                throw error
            }
        } catch (error: Exception) {
            Log.w(TAG, "Could not persist tab history for $tabId", error)
            false
        } finally {
            parcel.recycle()
        }
    }

    /** Load only when the persisted URL still matches the tab's current session URL. */
    fun load(
        context: Context,
        profileId: String,
        tabId: String,
        expectedUrl: String
    ): Bundle? {
        if (expectedUrl.isBlank()) return null
        val file = stateFile(context, profileId, tabId) ?: return null
        if (!file.baseFile.isFile) return null
        val parcel = Parcel.obtain()
        return try {
            val bytes = file.openRead().use { input ->
                if (input.available() > MAX_FILE_BYTES) throw IOException("Tab state file is too large")
                input.readBytes()
            }
            if (bytes.isEmpty() || bytes.size > MAX_FILE_BYTES) throw IOException("Invalid tab state size")
            parcel.unmarshall(bytes, 0, bytes.size)
            parcel.setDataPosition(0)
            if (parcel.readInt() != MAGIC || parcel.readInt() != FORMAT_VERSION) {
                throw IOException("Unknown tab state format")
            }
            val savedUrl = parcel.readString() ?: throw IOException("Missing tab URL")
            if (savedUrl != expectedUrl) {
                delete(context, profileId, tabId)
                return null
            }
            parcel.readBundle(context.classLoader)
        } catch (error: Exception) {
            Log.w(TAG, "Could not read persisted tab history for $tabId", error)
            delete(context, profileId, tabId)
            null
        } finally {
            parcel.recycle()
        }
    }

    fun delete(context: Context, profileId: String, tabId: String) {
        stateFile(context, profileId, tabId)?.delete()
    }

    fun clearProfile(context: Context, profileId: String) {
        if (!validKey(profileId)) return
        runCatching {
            File(File(context.filesDir, "BrowserSessions"), profileId).deleteRecursively()
        }.onFailure {
            Log.w(TAG, "Could not clear saved tab state for profile $profileId", it)
        }
    }
}
