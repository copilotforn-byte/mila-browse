package com.milagrobrowser.app

import android.webkit.WebSettings

/** Real WebView font-family presets; text size remains controlled independently. */
object BrowserFontCatalog {
    data class Preset(val id: String, val label: String)

    val presets = listOf(
        Preset("system", "System default"),
        Preset("sans", "Sans serif"),
        Preset("serif", "Serif"),
        Preset("monospace", "Monospace")
    )

    fun label(id: String): String = presets.firstOrNull { it.id == id }?.label ?: presets.first().label

    fun normalize(id: String): String = presets.firstOrNull { it.id == id }?.id ?: "system"

    fun apply(settings: WebSettings, preset: String) {
        when (normalize(preset)) {
            "serif" -> {
                settings.standardFontFamily = "serif"
                settings.sansSerifFontFamily = "serif"
                settings.serifFontFamily = "serif"
                settings.fixedFontFamily = "monospace"
            }
            "monospace" -> {
                settings.standardFontFamily = "monospace"
                settings.sansSerifFontFamily = "monospace"
                settings.serifFontFamily = "monospace"
                settings.fixedFontFamily = "monospace"
            }
            "sans" -> {
                settings.standardFontFamily = "sans-serif"
                settings.sansSerifFontFamily = "sans-serif"
                settings.serifFontFamily = "serif"
                settings.fixedFontFamily = "monospace"
            }
            else -> {
                settings.standardFontFamily = "sans-serif"
                settings.sansSerifFontFamily = "sans-serif"
                settings.serifFontFamily = "serif"
                settings.fixedFontFamily = "monospace"
            }
        }
    }
}
