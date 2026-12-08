package com.milagrobrowser.app

import android.content.Context
import android.content.Intent
import android.app.Application
import android.app.ActivityManager
import androidx.core.content.edit
import androidx.core.net.toUri

/** Stable one-profile-per-process mapping for API 28+ WebView data-directory isolation. */
object ProfileProcessSlots {
    const val COUNT = 21
    const val EXTRA_PROFILE_SLOT = "mila_profile_process_slot"
    private const val PREFS = "mila_profile_process_slots"
    private const val SLOT_PREFIX = "slot_"
    private const val OWNER_PREFIX = "owner_"
    private const val NATIVE_PREFIX = "native_"
    private val lock = Any()

    fun slotFor(context: Context, profileId: String): Int = synchronized(lock) {
        require(profileId.isNotBlank()) { "Profile ID is empty" }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        check(!prefs.getBoolean(NATIVE_PREFIX + profileId, false)) {
            "This profile is assigned to WebView named storage and must not be moved to a process slot."
        }
        val stored = prefs.getInt(SLOT_PREFIX + profileId, -1)
        if (stored in 0 until COUNT && prefs.getString(OWNER_PREFIX + stored, null) == profileId) {
            return@synchronized stored
        }
        val ownerSlot = (0 until COUNT).firstOrNull { prefs.getString(OWNER_PREFIX + it, null) == profileId }
        if (ownerSlot != null) {
            prefs.edit(commit = true) { putInt(SLOT_PREFIX + profileId, ownerSlot) }
            return@synchronized ownerSlot
        }
        // An owner missing from profile metadata is not proof that its Chromium
        // data directory is empty. Reuse only slots released after a confirmed wipe.
        val available = (0 until COUNT).firstOrNull { slot ->
            prefs.getString(OWNER_PREFIX + slot, null).isNullOrBlank()
        } ?: throw IllegalStateException(
            "No clean isolated profile storage slot is available. Existing profile data was not overwritten."
        )
        prefs.edit(commit = true) {
            putString(OWNER_PREFIX + available, profileId)
                .putInt(SLOT_PREFIX + profileId, available)
        }
        available
    }

    /** Persist the storage backend so a WebView provider upgrade cannot silently fork cookies. */
    fun markNativeProfile(context: Context, profileId: String) {
        require(profileId.isNotBlank())
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            check(existingSlot(context, profileId) == null) {
                "Profile already owns process-isolated storage."
            }
            prefs.edit(commit = true) { putBoolean(NATIVE_PREFIX + profileId, true) }
        }
    }

    fun isNativeProfile(context: Context, profileId: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(NATIVE_PREFIX + profileId, false)

    /** Recover an owner record if the index was partially written; never move its data. */
    fun existingSlot(context: Context, profileId: String): Int? = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getInt(SLOT_PREFIX + profileId, -1)
        if (stored in 0 until COUNT && prefs.getString(OWNER_PREFIX + stored, null) == profileId) {
            return@synchronized stored
        }
        val ownerSlot = (0 until COUNT).firstOrNull { prefs.getString(OWNER_PREFIX + it, null) == profileId }
        if (ownerSlot != null) {
            prefs.edit(commit = true) { putInt(SLOT_PREFIX + profileId, ownerSlot) }
            return@synchronized ownerSlot
        }
        check(stored !in 0 until COUNT) {
            "Profile storage index conflicts with another owner. Its website data was not moved."
        }
        null
    }

    /** Called only after the slot's WebView data directory has been wiped. */
    fun release(context: Context, profileId: String) = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ownedSlot = (0 until COUNT).firstOrNull { prefs.getString(OWNER_PREFIX + it, null) == profileId }
        prefs.edit(commit = true) {
            remove(SLOT_PREFIX + profileId)
            remove(NATIVE_PREFIX + profileId)
            if (ownedSlot != null) remove(OWNER_PREFIX + ownedSlot)
        }
    }

    data class StopProfileResult(
        val matchingTasks: Int,
        val stoppedTasks: Int,
        val failedTasks: Int
    )

    /**
     * Removes only browser document tasks belonging to this profile. Browser teardown
     * saves the tab session and flushes cookies; persistent website storage is untouched.
     */
    fun stopProfileTasks(context: Context, profileId: String): StopProfileResult {
        require(profileId.isNotBlank()) { "Profile ID is empty" }
        val expectedUri = ("milabrowse://profile/" + android.net.Uri.encode(profileId)).toUri()
        val browserPrefix = context.packageName + ".ProfileBrowserSlot"
        val browserClass = context.packageName + ".BrowserActivity"
        val tasks = runCatching {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).appTasks
                .filter { task ->
                    val base = runCatching { task.taskInfo?.baseIntent }.getOrNull()
                        ?: return@filter false
                    val component = base.component ?: return@filter false
                    val isBrowserTask = component.packageName == context.packageName &&
                        (component.className == browserClass ||
                            component.className.startsWith(browserPrefix))
                    isBrowserTask && base.data == expectedUri
                }
        }.getOrElse { error ->
            android.util.Log.e("MilaProfileStop", "Could not enumerate browser tasks for " + profileId, error)
            return StopProfileResult(0, 0, 1)
        }
        var stopped = 0
        var failed = 0
        tasks.forEach { task ->
            runCatching { task.finishAndRemoveTask() }
                .onSuccess { stopped++ }
                .onFailure { error ->
                    failed++
                    android.util.Log.e("MilaProfileStop", "Could not stop browser task for " + profileId, error)
                }
        }
        return StopProfileResult(tasks.size, stopped, failed)
    }

    fun activityClassName(slot: Int): String {
        require(slot in 0 until COUNT)
        return "com.milagrobrowser.app.ProfileBrowserSlot" + slot.toString().padStart(2, '0') + "Activity"
    }

    fun slotFromServiceClassName(className: String): Int? {
        val suffix = className.substringAfterLast("ProfileStorageSlot", "").substringBefore("Service")
        return suffix.toIntOrNull()?.takeIf { it in 0 until COUNT }
    }

    fun serviceClassName(slot: Int): String {
        require(slot in 0 until COUNT)
        return "com.milagrobrowser.app.ProfileStorageSlot" + slot.toString().padStart(2, '0') + "Service"
    }

    fun siteDataActivityClassName(slot: Int): String {
        require(slot in 0 until COUNT)
        return "com.milagrobrowser.app.SiteDataSlot" + slot.toString().padStart(2, '0') + "Activity"
    }

    fun activityIntent(context: Context, slot: Int): Intent =
        Intent().setClassName(context, activityClassName(slot))

    fun serviceIntent(context: Context, slot: Int): Intent =
        Intent().setClassName(context, serviceClassName(slot))

    fun processSuffixForName(processName: String): String? {
        val suffix = processName.substringAfterLast(':', "")
        if (suffix == "web_private") return "mila_private"
        if (suffix.startsWith("web_profile_")) {
            val number = suffix.removePrefix("web_profile_").toIntOrNull() ?: return null
            if (number in 0 until COUNT) return "mila_profile_" + number.toString().padStart(2, '0')
        }
        return null
    }

    fun currentProcessSlot(): Int? {
        val process = Application.getProcessName()
        val suffix = process.substringAfterLast(':', "")
        if (!suffix.startsWith("web_profile_")) return null
        return suffix.removePrefix("web_profile_").toIntOrNull()?.takeIf { it in 0 until COUNT }
    }

    fun isPrivateProcess(): Boolean =
        Application.getProcessName().substringAfterLast(':', "") == "web_private"
}
