package com.milagrobrowser.app

import java.net.URI

/** Provider-specific external-user-agent rules for browser navigation. */
internal object MilaAuthNavigationPolicy {
    /**
     * Google OAuth authorization endpoints must not be rendered in an embedded WebView.
     * Keep this deliberately narrow: verification widgets and ordinary Google pages
     * still belong in the current profile's WebView.
     */
    fun requiresSystemBrowser(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return false
        if (!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) return false
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return false
        val path = uri.rawPath.orEmpty().lowercase()
        return when (host) {
            "accounts.google.com" -> path.startsWith("/o/oauth2/") ||
                path.startsWith("/oauth/") ||
                path.startsWith("/signin/oauth") ||
                path.startsWith("/v3/signin") ||
                path.startsWith("/signin/identifier") ||
                path.startsWith("/servicelogin")
            "google.com" -> path.startsWith("/o/oauth2/") ||
                path.startsWith("/signin/oauth") || path.startsWith("/oauth/")
            else -> false
        }
    }
}
