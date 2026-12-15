package com.milagrobrowser.app

/** Typed browser feature registry shared by Settings and the browser's More menu. */
internal data class BrowserMenuToolDefinition(
    val key: String,
    val label: String,
    val privateAllowed: Boolean = false
)

/** The settings picker and browser menu share this exact supported-tool registry. */
internal object BrowserMenuToolCatalog {
    val all = listOf(
        BrowserMenuToolDefinition("new_tab", "New tab", true),
        BrowserMenuToolDefinition("bookmarks", "Bookmarks"),
        BrowserMenuToolDefinition("history", "Recent visits"),
        BrowserMenuToolDefinition("downloads", "Downloads", true),
        BrowserMenuToolDefinition("offline_pages", "Offline pages"),
        BrowserMenuToolDefinition("find_in_page", "Find in page", true),
        BrowserMenuToolDefinition("reader_mode", "Reader mode", true),
        BrowserMenuToolDefinition("translate_page", "Translate page", true),
        BrowserMenuToolDefinition("save_offline", "Save page offline"),
        BrowserMenuToolDefinition("import_export", "Import / export bookmarks"),
        BrowserMenuToolDefinition("open_external", "Open in another app", true),
        BrowserMenuToolDefinition("desktop_site", "Desktop / mobile site", true),
        BrowserMenuToolDefinition("zoom_in", "Zoom in", true),
        BrowserMenuToolDefinition("zoom_out", "Zoom out", true),
        BrowserMenuToolDefinition("reset_zoom", "Reset zoom", true),
        BrowserMenuToolDefinition("print_page", "Print page", true),
        BrowserMenuToolDefinition("scripts", "Scripts"),
        BrowserMenuToolDefinition("profile_settings", "Settings"),
        BrowserMenuToolDefinition("switch_profile", "Switch profile")
    )
    private val byKey = all.associateBy { it.key }
    fun find(key: String): BrowserMenuToolDefinition? = byKey[key]
    fun isSupported(key: String): Boolean = key in byKey
}
