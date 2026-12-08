package com.milagrobrowser.app

import android.content.Context
import android.os.Build
import android.webkit.WebSettings

/** A compact set of common browser identities, using the installed WebView's Chromium version. */
object UserAgentCatalog {
    data class Preset(val id: String, val label: String, val desktop: Boolean)

    val presets = listOf(
        Preset("android_chrome", "Android · Chrome", false),
        Preset("android_samsung", "Android · Samsung Internet", false),
        Preset("android_firefox", "Android · Firefox", false),
        Preset("android_edge", "Android · Microsoft Edge", false),
        Preset("android_brave", "Android · Brave", false),
        Preset("android_opera", "Android · Opera", false),
        Preset("android_ddg", "Android · DuckDuckGo", false),
        Preset("android_vivaldi", "Android · Vivaldi", false),
        Preset("android_kiwi", "Android · Kiwi", false),
        Preset("android_webview", "Android · WebView default", false),
        Preset("desktop_chrome_windows", "Desktop · Chrome (Windows)", true),
        Preset("desktop_chrome_mac", "Desktop · Chrome (macOS)", true),
        Preset("desktop_chrome_linux", "Desktop · Chrome (Linux)", true),
        Preset("desktop_edge_windows", "Desktop · Edge (Windows)", true),
        Preset("desktop_edge_mac", "Desktop · Edge (macOS)", true),
        Preset("desktop_firefox_windows", "Desktop · Firefox (Windows)", true),
        Preset("desktop_firefox_mac", "Desktop · Firefox (macOS)", true),
        Preset("desktop_firefox_linux", "Desktop · Firefox (Linux)", true),
        Preset("desktop_safari_mac", "Desktop · Safari (macOS)", true),
        Preset("desktop_opera_windows", "Desktop · Opera (Windows)", true)
    )

    fun label(id: String): String = when (id) {
        "custom" -> "Custom"
        else -> presets.firstOrNull { it.id == id }?.label ?: presets.first().label
    }

    fun isDesktop(id: String): Boolean = presets.firstOrNull { it.id == id }?.desktop == true

    fun resolve(context: Context, id: String, custom: String): String {
        if (id == "custom" && custom.isNotBlank()) return custom.trim().take(512)
        val base = WebSettings.getDefaultUserAgent(context)
        val chrome = Regex("Chrome/([0-9.]+)").find(base)?.groupValues?.getOrNull(1) ?: "120.0.0.0"
        val androidChrome = base.replace(" Version/4.0", "").replace("; wv", "")
        val firefox = "161.0"
        return when (id) {
            "android_samsung" -> "$androidChrome SamsungBrowser/28.0"
            "android_firefox" -> "Mozilla/5.0 (Android ${Build.VERSION.RELEASE}; Mobile; rv:$firefox) Gecko/$firefox Firefox/$firefox"
            "android_edge" -> "$androidChrome EdgA/$chrome"
            "android_brave" -> "$androidChrome Brave/1.70.123"
            "android_opera" -> "$androidChrome OPR/$chrome"
            "android_ddg" -> "$androidChrome DuckDuckGo/5"
            "android_vivaldi" -> "$androidChrome Vivaldi/7.0"
            "android_kiwi" -> "$androidChrome Kiwi/124.0.6327.4"
            "android_webview" -> base
            "desktop_chrome_windows" -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
            "desktop_chrome_mac" -> "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
            "desktop_chrome_linux" -> "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
            "desktop_edge_windows" -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36 Edg/$chrome"
            "desktop_edge_mac" -> "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36 Edg/$chrome"
            "desktop_firefox_windows" -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:$firefox) Gecko/20100101 Firefox/$firefox"
            "desktop_firefox_mac" -> "Mozilla/5.0 (Macintosh; Intel Mac OS X 10.15; rv:$firefox) Gecko/20100101 Firefox/$firefox"
            "desktop_firefox_linux" -> "Mozilla/5.0 (X11; Linux x86_64; rv:$firefox) Gecko/20100101 Firefox/$firefox"
            "desktop_safari_mac" -> "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/27.2 Safari/605.1.15"
            "desktop_opera_windows" -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36 OPR/$chrome"
            else -> androidChrome
        }
    }
}
