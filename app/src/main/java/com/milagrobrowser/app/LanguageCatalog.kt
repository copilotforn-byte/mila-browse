package com.milagrobrowser.app

/** Target-language choices for the browser's external Translate-page hand-off. */
object LanguageCatalog {
    data class Language(val code: String, val label: String)
    val languages = listOf(
        Language("en", "English"), Language("af", "Afrikaans"), Language("ar", "Arabic"),
        Language("bn", "Bengali"), Language("de", "German"), Language("es", "Spanish"),
        Language("fr", "French"), Language("ha", "Hausa"), Language("hi", "Hindi"),
        Language("ig", "Igbo"), Language("it", "Italian"), Language("ja", "Japanese"),
        Language("ko", "Korean"), Language("pt", "Portuguese"), Language("ru", "Russian"),
        Language("sw", "Swahili"), Language("tr", "Turkish"), Language("ur", "Urdu"),
        Language("yo", "Yoruba"), Language("zh-CN", "Chinese (Simplified)")
    )
    fun normalize(code: String): String = languages.firstOrNull { it.code == code }?.code ?: "en"
    fun label(code: String): String = languages.firstOrNull { it.code == normalize(code) }?.label ?: "English"
}
