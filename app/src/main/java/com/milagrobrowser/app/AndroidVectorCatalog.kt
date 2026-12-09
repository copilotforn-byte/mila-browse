package com.milagrobrowser.app

/** Searchable metadata; safe for deterministic JVM policy checks. */
internal object AndroidVectorCatalog {
    data class Entry(val name: String, val category: String)
    val categories: List<String> = listOf("Navigation", "Browser", "Profiles", "Appearance", "Privacy & safety", "Content & tools", "Common")
    val all: List<Entry> = listOf(
        Entry("ic_arrow_back", "Navigation"),
        Entry("ic_arrow_forward", "Navigation"),
        Entry("ic_arrow_upward", "Navigation"),
        Entry("ic_chevron_right", "Navigation"),
        Entry("ic_close", "Navigation"),
        Entry("ic_expand_more", "Navigation"),
        Entry("ic_home", "Navigation"),
        Entry("ic_menu", "Navigation"),
        Entry("ic_refresh", "Navigation"),
        Entry("ic_stop", "Navigation"),
        Entry("ic_content_copy", "Browser"),
        Entry("ic_link", "Browser"),
        Entry("ic_open_in_browser", "Browser"),
        Entry("ic_public", "Browser"),
        Entry("ic_search", "Browser"),
        Entry("ic_share", "Browser"),
        Entry("ic_tab", "Browser"),
        Entry("ic_tab_counter", "Browser"),
        Entry("ic_tab_unselected", "Browser"),
        Entry("ic_tabs", "Browser"),
        Entry("ic_translate", "Browser"),
        Entry("ic_web", "Browser"),
        Entry("ic_account_circle", "Profiles"),
        Entry("ic_apps", "Profiles"),
        Entry("ic_drag_handle", "Profiles"),
        Entry("ic_grid_view", "Profiles"),
        Entry("ic_incognito", "Profiles"),
        Entry("ic_pageview", "Profiles"),
        Entry("ic_person", "Profiles"),
        Entry("ic_sort", "Profiles"),
        Entry("ic_tune", "Profiles"),
        Entry("ic_view_agenda", "Profiles"),
        Entry("ic_view_list", "Profiles"),
        Entry("ic_brightness_4", "Appearance"),
        Entry("ic_brightness_7", "Appearance"),
        Entry("ic_brightness_auto", "Appearance"),
        Entry("ic_contrast", "Appearance"),
        Entry("ic_image", "Appearance"),
        Entry("ic_palette", "Appearance"),
        Entry("ic_wallpaper", "Appearance"),
        Entry("ic_block", "Privacy & safety"),
        Entry("ic_lock", "Privacy & safety"),
        Entry("ic_lock_open", "Privacy & safety"),
        Entry("ic_screen_lock_portrait", "Privacy & safety"),
        Entry("ic_security", "Privacy & safety"),
        Entry("ic_shield", "Privacy & safety"),
        Entry("ic_add", "Content & tools"),
        Entry("ic_add_box", "Content & tools"),
        Entry("ic_bookmark", "Content & tools"),
        Entry("ic_bookmarks", "Content & tools"),
        Entry("ic_cloud_download", "Content & tools"),
        Entry("ic_delete", "Content & tools"),
        Entry("ic_delete_sweep", "Content & tools"),
        Entry("ic_edit", "Content & tools"),
        Entry("ic_extension", "Content & tools"),
        Entry("ic_file_download", "Content & tools"),
        Entry("ic_folder", "Content & tools"),
        Entry("ic_folder_open", "Content & tools"),
        Entry("ic_history", "Content & tools"),
        Entry("ic_print", "Content & tools"),
        Entry("ic_star", "Content & tools"),
        Entry("ic_article", "Common"),
        Entry("ic_autorenew", "Common"),
        Entry("ic_bolt", "Common"),
        Entry("ic_cached", "Common"),
        Entry("ic_check", "Common"),
        Entry("ic_check_circle", "Common"),
        Entry("ic_code", "Common"),
        Entry("ic_dashboard", "Common"),
        Entry("ic_desktop_windows", "Common"),
        Entry("ic_devices", "Common"),
        Entry("ic_email", "Common"),
        Entry("ic_error", "Common"),
        Entry("ic_event", "Common"),
        Entry("ic_find_in_page", "Common"),
        Entry("ic_fit_screen", "Common"),
        Entry("ic_flower", "Common"),
        Entry("ic_format_size", "Common"),
        Entry("ic_hold", "Common"),
        Entry("ic_landscape", "Common"),
        Entry("ic_language", "Common"),
        Entry("ic_list", "Common"),
        Entry("ic_more_vert", "Common"),
        Entry("ic_multi_touch", "Common"),
        Entry("ic_open_in_new", "Common"),
        Entry("ic_radio_button_unchecked", "Common"),
        Entry("ic_remove", "Common"),
        Entry("ic_save", "Common"),
        Entry("ic_send", "Common"),
        Entry("ic_settings", "Common"),
        Entry("ic_settings_applications", "Common"),
        Entry("ic_smartphone", "Common"),
        Entry("ic_splash_empty", "Common"),
        Entry("ic_touch", "Common"),
        Entry("ic_verified_user", "Common"),
        Entry("ic_water", "Common"),
        Entry("ic_work", "Common"),
    )
    val byName: Map<String, Entry> = all.associateBy { it.name }
    val byCategory: Map<String, List<Entry>> = all.groupBy { it.category }
    fun find(name: String): Entry? = byName[name]
    /** Android resource IDs are only resolved when the picker is displayed. */
    fun resource(name: String): Int = when (name) {
        "ic_arrow_back" -> R.drawable.ic_arrow_back
        "ic_arrow_forward" -> R.drawable.ic_arrow_forward
        "ic_arrow_upward" -> R.drawable.ic_arrow_upward
        "ic_chevron_right" -> R.drawable.ic_chevron_right
        "ic_close" -> R.drawable.ic_close
        "ic_expand_more" -> R.drawable.ic_expand_more
        "ic_home" -> R.drawable.ic_home
        "ic_menu" -> R.drawable.ic_menu
        "ic_refresh" -> R.drawable.ic_refresh
        "ic_stop" -> R.drawable.ic_stop
        "ic_content_copy" -> R.drawable.ic_content_copy
        "ic_link" -> R.drawable.ic_link
        "ic_open_in_browser" -> R.drawable.ic_open_in_browser
        "ic_public" -> R.drawable.ic_public
        "ic_search" -> R.drawable.ic_search
        "ic_share" -> R.drawable.ic_share
        "ic_tab" -> R.drawable.ic_tab
        "ic_tab_counter" -> R.drawable.ic_tab_counter
        "ic_tab_unselected" -> R.drawable.ic_tab_unselected
        "ic_tabs" -> R.drawable.ic_tabs
        "ic_translate" -> R.drawable.ic_translate
        "ic_web" -> R.drawable.ic_web
        "ic_account_circle" -> R.drawable.ic_account_circle
        "ic_apps" -> R.drawable.ic_apps
        "ic_drag_handle" -> R.drawable.ic_drag_handle
        "ic_grid_view" -> R.drawable.ic_grid_view
        "ic_incognito" -> R.drawable.ic_incognito
        "ic_pageview" -> R.drawable.ic_pageview
        "ic_person" -> R.drawable.ic_person
        "ic_sort" -> R.drawable.ic_sort
        "ic_tune" -> R.drawable.ic_tune
        "ic_view_agenda" -> R.drawable.ic_view_agenda
        "ic_view_list" -> R.drawable.ic_view_list
        "ic_brightness_4" -> R.drawable.ic_brightness_4
        "ic_brightness_7" -> R.drawable.ic_brightness_7
        "ic_brightness_auto" -> R.drawable.ic_brightness_auto
        "ic_contrast" -> R.drawable.ic_contrast
        "ic_image" -> R.drawable.ic_image
        "ic_palette" -> R.drawable.ic_palette
        "ic_wallpaper" -> R.drawable.ic_wallpaper
        "ic_block" -> R.drawable.ic_block
        "ic_lock" -> R.drawable.ic_lock
        "ic_lock_open" -> R.drawable.ic_lock_open
        "ic_screen_lock_portrait" -> R.drawable.ic_screen_lock_portrait
        "ic_security" -> R.drawable.ic_security
        "ic_shield" -> R.drawable.ic_shield
        "ic_add" -> R.drawable.ic_add
        "ic_add_box" -> R.drawable.ic_add_box
        "ic_bookmark" -> R.drawable.ic_bookmark
        "ic_bookmarks" -> R.drawable.ic_bookmarks
        "ic_cloud_download" -> R.drawable.ic_cloud_download
        "ic_delete" -> R.drawable.ic_delete
        "ic_delete_sweep" -> R.drawable.ic_delete_sweep
        "ic_edit" -> R.drawable.ic_edit
        "ic_extension" -> R.drawable.ic_extension
        "ic_file_download" -> R.drawable.ic_file_download
        "ic_folder" -> R.drawable.ic_folder
        "ic_folder_open" -> R.drawable.ic_folder_open
        "ic_history" -> R.drawable.ic_history
        "ic_print" -> R.drawable.ic_print
        "ic_star" -> R.drawable.ic_star
        "ic_article" -> R.drawable.ic_article
        "ic_autorenew" -> R.drawable.ic_autorenew
        "ic_bolt" -> R.drawable.ic_bolt
        "ic_cached" -> R.drawable.ic_cached
        "ic_check" -> R.drawable.ic_check
        "ic_check_circle" -> R.drawable.ic_check_circle
        "ic_code" -> R.drawable.ic_code
        "ic_dashboard" -> R.drawable.ic_dashboard
        "ic_desktop_windows" -> R.drawable.ic_desktop_windows
        "ic_devices" -> R.drawable.ic_devices
        "ic_email" -> R.drawable.ic_email
        "ic_error" -> R.drawable.ic_error
        "ic_event" -> R.drawable.ic_event
        "ic_find_in_page" -> R.drawable.ic_find_in_page
        "ic_fit_screen" -> R.drawable.ic_fit_screen
        "ic_flower" -> R.drawable.ic_flower
        "ic_format_size" -> R.drawable.ic_format_size
        "ic_hold" -> R.drawable.ic_hold
        "ic_landscape" -> R.drawable.ic_landscape
        "ic_language" -> R.drawable.ic_language
        "ic_list" -> R.drawable.ic_list
        "ic_more_vert" -> R.drawable.ic_more_vert
        "ic_multi_touch" -> R.drawable.ic_multi_touch
        "ic_open_in_new" -> R.drawable.ic_open_in_new
        "ic_radio_button_unchecked" -> R.drawable.ic_radio_button_unchecked
        "ic_remove" -> R.drawable.ic_remove
        "ic_save" -> R.drawable.ic_save
        "ic_send" -> R.drawable.ic_send
        "ic_settings" -> R.drawable.ic_settings
        "ic_settings_applications" -> R.drawable.ic_settings_applications
        "ic_smartphone" -> R.drawable.ic_smartphone
        "ic_splash_empty" -> R.drawable.ic_splash_empty
        "ic_touch" -> R.drawable.ic_touch
        "ic_verified_user" -> R.drawable.ic_verified_user
        "ic_water" -> R.drawable.ic_water
        "ic_work" -> R.drawable.ic_work
        else -> 0
    }
}
