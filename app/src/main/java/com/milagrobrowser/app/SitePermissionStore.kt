package com.milagrobrowser.app

import android.content.Context
import androidx.core.content.edit
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject

data class SitePermissionEntry(
    val profileId: String,
    val origin: String,
    val capability: String,
    val allowed: Boolean,
    val updatedAt: Long
)

/** Remember allow/block decisions per isolated browser profile and site origin. */
object SitePermissionStore {
    private const val PREFS = "mila_site_permissions"
    private val lock = Any()

    private fun validProfile(value: String) = value.matches(Regex("[A-Za-z0-9_-]{1,100}"))
    private fun key(profileId: String) = "permissions_$profileId"
    private fun cleanCapability(value: String): String? = value.takeIf {
        it == "location" || it == "camera" || it == "microphone" || it == "popups"
    }

    fun normalizeOrigin(raw: String): String {
        val uri = runCatching { raw.toUri() }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        if ((scheme != "http" && scheme != "https") || host.isBlank()) return ""
        val port = if (uri.port > 0 && !((scheme == "https" && uri.port == 443) || (scheme == "http" && uri.port == 80))) ":${uri.port}" else ""
        return "$scheme://$host$port"
    }

    private fun read(context: Context, profileId: String): JSONArray {
        if (!validProfile(profileId)) return JSONArray()
        return runCatching {
            JSONArray(MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).getString(key(profileId), "[]"))
        }.getOrDefault(JSONArray())
    }

    fun get(context: Context, profileId: String, origin: String, capability: String): Boolean? =
        synchronized(lock) {
            val normalized = normalizeOrigin(origin)
            val type = cleanCapability(capability)
            if (normalized.isBlank() || type == null) return@synchronized null
            val array = read(context, profileId)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                if (item.optString("origin") == normalized && item.optString("capability") == type) {
                    return@synchronized item.optBoolean("allowed")
                }
            }
            null
        }

    fun set(context: Context, profileId: String, origin: String, capability: String, allowed: Boolean) =
        synchronized(lock) {
            val normalized = normalizeOrigin(origin)
            val type = cleanCapability(capability)
            if (!validProfile(profileId) || normalized.isBlank() || type == null) return@synchronized
            val old = read(context, profileId)
            val result = JSONArray()
            for (index in 0 until old.length()) {
                val item = old.optJSONObject(index) ?: continue
                if (item.optString("origin") != normalized || item.optString("capability") != type) result.put(item)
            }
            result.put(JSONObject()
                .put("origin", normalized)
                .put("capability", type)
                .put("allowed", allowed)
                .put("updatedAt", System.currentTimeMillis()))
            MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit(commit = true) {
                putString(key(profileId), result.toString())
            }
        }

    fun entries(context: Context, profileId: String): List<SitePermissionEntry> =
        synchronized(lock) {
            val array = read(context, profileId)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val origin = item.optString("origin")
                    val capability = cleanCapability(item.optString("capability")) ?: continue
                    if (origin.isBlank()) continue
                    add(SitePermissionEntry(
                        profileId, origin, capability, item.optBoolean("allowed"),
                        item.optLong("updatedAt")
                    ))
                }
            }.sortedWith(compareBy<SitePermissionEntry> { it.origin }.thenBy { it.capability })
        }

    fun remove(context: Context, profileId: String, origin: String, capability: String) =
        synchronized(lock) {
            val normalized = normalizeOrigin(origin)
            val type = cleanCapability(capability) ?: return@synchronized
            if (!validProfile(profileId) || normalized.isBlank()) return@synchronized
            val old = read(context, profileId)
            val result = JSONArray()
            for (index in 0 until old.length()) {
                val item = old.optJSONObject(index) ?: continue
                if (item.optString("origin") != normalized || item.optString("capability") != type) result.put(item)
            }
            MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit(commit = true) {
                putString(key(profileId), result.toString())
            }
        }

    fun clearProfile(context: Context, profileId: String) {
        if (!validProfile(profileId)) return
        MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit(commit = true) { remove(key(profileId)) }
    }
}
