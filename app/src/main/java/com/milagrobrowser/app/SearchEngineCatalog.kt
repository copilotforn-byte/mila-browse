package com.milagrobrowser.app

import java.net.URLEncoder

/** Supported search destinations. Custom URL templates are intentionally not exposed. */
internal object SearchEngineCatalog {
    data class Engine(val id: String, val label: String)

    const val DEFAULT_ID = "google"
    val engines: List<Engine> = listOf(
        Engine("google", "Google"),
        Engine("duckduckgo", "DuckDuckGo"),
        Engine("brave", "Brave"),
        Engine("bing", "Bing"),
        Engine("startpage", "Startpage"),
        Engine("qwant", "Qwant"),
        Engine("ecosia", "Ecosia")
    )

    fun normalize(id: String?): String = engines.firstOrNull { it.id == id }?.id ?: DEFAULT_ID

    /** Empty is a valid profile override meaning "inherit the application default". */
    fun normalizeOverride(id: String?): String = when {
        id.isNullOrBlank() -> ""
        engines.any { it.id == id } -> id
        else -> ""
    }

    fun label(id: String?): String = engines.firstOrNull { it.id == id }?.label ?: "Google"

    fun url(id: String?, query: String): String {
        @Suppress("DEPRECATION") // The name-based overload is available on Android 9+.
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        return when (normalize(id)) {
            "duckduckgo" -> "https://duckduckgo.com/?q=$encoded"
            "brave" -> "https://search.brave.com/search?q=$encoded"
            "bing" -> "https://www.bing.com/search?q=$encoded"
            "startpage" -> "https://www.startpage.com/sp/search?query=$encoded"
            "qwant" -> "https://www.qwant.com/?q=$encoded"
            "ecosia" -> "https://www.ecosia.org/search?q=$encoded"
            else -> "https://www.google.com/search?q=$encoded"
        }
    }
}
