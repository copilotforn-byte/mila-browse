package com.milagrobrowser.app

import android.content.Context
import android.content.Intent
import android.app.Application
import androidx.core.content.edit

/** Stable one-profile-per-process mapping for API 28+ WebView data-directory isolation. */
object ProfileProcessSlots {
    const val COUNT = 20
    const val EXTRA_PROFILE_SLOT = "mila_profile_process_slot"
    private const val PREFS = "mila_profile_process_slots"
    private const val SLOT_PREFIX = "slot_"
    private const val OWNER_PREFIX = "owner_"
    private val lock = Any()

    fun slotFor(context: Context, profileId: String): Int = synchronized(lock) {
        require(profileId.isNotBlank()) { "Profile ID is empty" }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val profileIds = Profiles.all(context).mapTo(mutableSetOf()) { it.id }
        val stored = prefs.getInt(SLOT_PREFIX + profileId, -1)
        if (stored in 0 until COUNT && prefs.getString(OWNER_PREFIX + stored, null) == profileId) {
            return@synchronized stored
        }
        val ownerSlot = (0 until COUNT).firstOrNull { prefs.getString(OWNER_PREFIX + it, null) == profileId }
        if (ownerSlot != null) {
            prefs.edit(commit = true) { putInt(SLOT_PREFIX + profileId, ownerSlot) }
            return@synchronized ownerSlot
        }
        val available = (0 until COUNT).firstOrNull { slot ->
            val owner = prefs.getString(OWNER_PREFIX + slot, null)
            owner.isNullOrBlank() || owner !in profileIds
        } ?: throw IllegalStateException("All ${COUNT} isolated profile slots are occupied")
        val oldOwner = prefs.getString(OWNER_PREFIX + available, null)
        prefs.edit(commit = true) {
            if (!oldOwner.isNullOrBlank()) remove(SLOT_PREFIX + oldOwner)
            putString(OWNER_PREFIX + available, profileId)
                .putInt(SLOT_PREFIX + profileId, available)
        }
        available
    }

    fun existingSlot(context: Context, profileId: String): Int? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val slot = prefs.getInt(SLOT_PREFIX + profileId, -1)
        return slot.takeIf { it in 0 until COUNT && prefs.getString(OWNER_PREFIX + it, null) == profileId }
    }

    /** Called only after the slot's WebView data directory has been wiped. */
    fun release(context: Context, profileId: String) = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val slot = prefs.getInt(SLOT_PREFIX + profileId, -1)
        prefs.edit(commit = true) {
            remove(SLOT_PREFIX + profileId)
            if (slot in 0 until COUNT && prefs.getString(OWNER_PREFIX + slot, null) == profileId) {
                remove(OWNER_PREFIX + slot)
            }
        }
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
