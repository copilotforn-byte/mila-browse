package com.milagrobrowser.core

import java.util.Locale

/** Pure presentation and ordering rules for the native tab switcher. */
object BrowserTabSwitcherPolicy {
    val layouts = listOf("grid", "list", "compact")
    val sorts = listOf("recent", "oldest", "title", "domain", "group")

    data class Entry(
        val id: String,
        val title: String,
        val host: String,
        val group: String,
        val pinned: Boolean,
        val lastUsedAt: Long,
        val selected: Boolean = false,
        val originalIndex: Int = 0
    )

    fun layout(value: String, legacyStyle: String = "comfortable"): String {
        val normalized = value.lowercase(Locale.ROOT)
        val legacy = legacyStyle.lowercase(Locale.ROOT)
        return when (normalized) {
            "grid", "cards", "tiles" -> "grid"
            "compact", "dense" -> "compact"
            "list", "comfortable", "rows" -> if (normalized == "comfortable" && legacy == "compact") "compact" else "list"
            else -> if (legacy == "compact") "compact" else "list"
        }
    }

    fun sort(value: String): String = value.lowercase(Locale.ROOT).takeIf { it in sorts } ?: "recent"

    fun columns(layoutValue: String, availableWidthDp: Int, requestedCardWidthDp: Int? = null): Int = when (layout(layoutValue)) {
        "grid" -> {
            val width = requestedCardWidthDp?.coerceIn(112, 240)
            if (width == null) AdaptiveWindowPolicy.tabSwitcherColumns(availableWidthDp)
            else (availableWidthDp.coerceAtLeast(240) / width).coerceIn(1, 4)
        }
        else -> 1
    }

    fun ordered(entries: List<Entry>, sort: String): List<Entry> {
        val mode = sort(sort)
        val base = when (mode) {
            "oldest" -> compareBy<Entry> { it.lastUsedAt }
            "title" -> compareBy<Entry> { it.title.trim().lowercase(Locale.ROOT) }
                .thenBy { it.host.lowercase(Locale.ROOT) }
            "domain" -> compareBy<Entry> { it.host.lowercase(Locale.ROOT) }
                .thenBy { it.title.lowercase(Locale.ROOT) }
            "group" -> compareBy<Entry> { it.group.trim().lowercase(Locale.ROOT) }
                .thenBy { it.title.lowercase(Locale.ROOT) }
            else -> compareByDescending<Entry> { it.lastUsedAt }
        }
        return entries.sortedWith(
            compareByDescending<Entry> { it.pinned }
                .then(base)
                .thenByDescending { it.selected }
                .thenBy { it.originalIndex }
        )
    }
}
