package com.milagrobrowser.app

import java.net.URI

/** Pure address-bar resolution and navigation-scheme policy. */
internal object BrowserAddressPolicy {
    private val explicitScheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")
    private val domainLike = Regex(
        "^(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+[A-Za-z]{2,}(?::[0-9]{1,5})?(?:[/?#].*)?$|^localhost(?::[0-9]{1,5})?(?:[/?#].*)?$",
        RegexOption.IGNORE_CASE
    )
    private val ipv4Like = Regex(
        "^(?:[0-9]{1,3}\\.){3}[0-9]{1,3}(?::[0-9]{1,5})?(?:[/?#].*)?$"
    )
    private val bracketedIpv6Like = Regex("^\\[[0-9A-Fa-f:.]+](?::[0-9]{1,5})?(?:[/?#].*)?$")

    /** Only valid HTTP(S) destinations enter WebView. Other schemes become search text. */
    fun resolve(rawInput: String, search: (String) -> String): String? {
        val input = rawInput.trim()
        if (input.isEmpty()) return null
        if (input.any(Char::isWhitespace)) return search(input)

        // Check host:port before the generic scheme prefix so localhost:3000 and
        // example.com:8443 are not mistaken for custom URI schemes.
        if (domainLike.matches(input) || ipv4Like.matches(input) || bracketedIpv6Like.matches(input)) {
            val candidate = parseWebUri("https://$input")
            if (candidate != null) return candidate.toASCIIString()
        }

        if (explicitScheme.containsMatchIn(input)) {
            val parsed = parseWebUri(input)
            return parsed?.toASCIIString() ?: search(input)
        }
        return search(input)
    }

    fun isWebDestination(rawUrl: String): Boolean = parseWebUri(rawUrl.trim()) != null

    private fun parseWebUri(value: String): URI? {
        val parsed = runCatching { URI(value) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = parsed.host?.takeIf(String::isNotBlank) ?: return null
        if (parsed.port > 65535 || parsed.port == 0) return null
        // URI accepts some malformed numeric IPv4 hostnames; reject invalid octets.
        if (host.matches(Regex("^[0-9.]+$"))) {
            val parts = host.split('.')
            if (parts.size != 4 || parts.any { it.toIntOrNull()?.let { octet -> octet in 0..255 } != true }) return null
        }
        return parsed
    }
}


/** Search history/shortcut suggestions are opt-in, profile-scoped and never shown in Private. */
internal object BrowserSuggestionPolicy {
    fun shouldShow(enabled: Boolean, privateSession: Boolean, addressFocused: Boolean): Boolean =
        enabled && !privateSession && addressFocused
}
