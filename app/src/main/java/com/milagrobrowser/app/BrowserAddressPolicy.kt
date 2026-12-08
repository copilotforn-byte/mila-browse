package com.milagrobrowser.app

import java.net.URI

/** Pure address-bar resolution and navigation-scheme policy. */
internal object BrowserAddressPolicy {
    private val explicitScheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")
    private val domainLike = Regex("^(?:[A-Za-z0-9-]+\\.)+[A-Za-z]{2,}(?::[0-9]{1,5})?(?:[/?#].*)?$|^localhost(?::[0-9]{1,5})?(?:[/?#].*)?$", RegexOption.IGNORE_CASE)

    /** Only HTTP(S) destinations enter the WebView. Everything else is treated as search text. */
    fun resolve(rawInput: String, search: (String) -> String): String? {
        val input = rawInput.trim()
        if (input.isEmpty()) return null
        if (input.any(Char::isWhitespace)) return search(input)

        if (explicitScheme.containsMatchIn(input)) {
            val parsed = runCatching { URI(input) }.getOrNull()
            val scheme = parsed?.scheme?.lowercase()
            return if (scheme in setOf("http", "https") && !parsed?.host.isNullOrBlank()) {
                parsed.toASCIIString()
            } else search(input)
        }

        if (domainLike.matches(input)) {
            val candidate = runCatching { URI("https://$input") }.getOrNull()
            if (!candidate?.host.isNullOrBlank()) return candidate.toASCIIString()
        }
        return search(input)
    }

    fun isWebDestination(rawUrl: String): Boolean {
        val parsed = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        return parsed.scheme?.lowercase() in setOf("http", "https") && !parsed.host.isNullOrBlank()
    }
}
