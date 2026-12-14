package com.milagrobrowser.app

import android.Manifest

/** Central permission policy for browser-origin requests and Android runtime grants. */
internal object MilaSitePermissionEngine {
    enum class RememberedDecision { ALLOW, BLOCK, ASK }

    data class MediaRequest(
        val capabilities: Set<String>,
        val isSupported: Boolean
    )

    fun mediaRequest(resources: Collection<String>): MediaRequest {
        val supported = resources.all {
            it == "android.webkit.resource.VIDEO_CAPTURE" ||
                it == "android.webkit.resource.AUDIO_CAPTURE"
        }
        val capabilities = buildSet {
            if ("android.webkit.resource.VIDEO_CAPTURE" in resources) add("camera")
            if ("android.webkit.resource.AUDIO_CAPTURE" in resources) add("microphone")
        }
        return MediaRequest(capabilities, supported && capabilities.isNotEmpty())
    }

    fun rememberedDecision(privateSession: Boolean, decisions: Collection<Boolean?>): RememberedDecision {
        if (privateSession) return RememberedDecision.ASK
        if (decisions.any { it == false }) return RememberedDecision.BLOCK
        if (decisions.isNotEmpty() && decisions.all { it == true }) return RememberedDecision.ALLOW
        return RememberedDecision.ASK
    }

    fun shouldRemember(privateSession: Boolean): Boolean = !privateSession

    fun requiredAndroidPermissions(capabilities: Set<String>): List<String> = buildList {
        if ("camera" in capabilities) add(Manifest.permission.CAMERA)
        if ("microphone" in capabilities) add(Manifest.permission.RECORD_AUDIO)
    }

    fun missingAndroidPermissions(capabilities: Set<String>, granted: Set<String>): List<String> =
        requiredAndroidPermissions(capabilities).filterNot { it in granted }

    fun locationDecision(privateSession: Boolean, remembered: Boolean?): Boolean? =
        if (privateSession) null else remembered
}
