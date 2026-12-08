package com.milagrobrowser.app

/**
 * Single source of truth for native toolbar and settings icons.
 * Android requires drawable resources to live in a flat resource directory;
 * these groups provide the logical folders and keep option lists ordered.
 */
internal object IconCatalog {
    object Navigation {
        val main = intArrayOf(R.drawable.ic_arrow_back, R.drawable.ic_arrow_forward, R.drawable.ic_home, R.drawable.ic_refresh, R.drawable.ic_search)
        val tabs = intArrayOf(R.drawable.ic_tab, R.drawable.ic_tabs, R.drawable.ic_tab_counter, R.drawable.ic_tab_unselected)
    }
    object Browser {
        val actions = intArrayOf(R.drawable.ic_add, R.drawable.ic_add_box, R.drawable.ic_bookmark, R.drawable.ic_bookmarks, R.drawable.ic_download, R.drawable.ic_history, R.drawable.ic_more_vert, R.drawable.ic_share)
    }
    object Profiles {
        val chooser = intArrayOf(
            R.drawable.ic_person, R.drawable.ic_account_circle, R.drawable.ic_web,
            R.drawable.ic_public, R.drawable.ic_language, R.drawable.ic_search,
            R.drawable.ic_apps, R.drawable.ic_devices, R.drawable.ic_smartphone,
            R.drawable.ic_desktop_windows, R.drawable.ic_work, R.drawable.ic_shield,
            R.drawable.ic_lock, R.drawable.ic_incognito, R.drawable.ic_tabs,
            R.drawable.ic_bookmarks, R.drawable.ic_history, R.drawable.ic_settings,
            R.drawable.ic_palette, R.drawable.ic_code
        )
    }
    object Devices {
        val userAgents = intArrayOf(
            R.drawable.ic_smartphone, R.drawable.ic_devices, R.drawable.ic_public,
            R.drawable.ic_web, R.drawable.ic_shield, R.drawable.ic_language,
            R.drawable.ic_search, R.drawable.ic_tabs, R.drawable.ic_apps,
            R.drawable.ic_settings_applications, R.drawable.ic_desktop_windows,
            R.drawable.ic_work, R.drawable.ic_code, R.drawable.ic_open_in_browser,
            R.drawable.ic_pageview, R.drawable.ic_person, R.drawable.ic_article,
            R.drawable.ic_screen_lock_portrait, R.drawable.ic_dashboard,
            R.drawable.ic_extension, R.drawable.ic_fit_screen
        )
    }
    object Appearance {
        val themes = intArrayOf(
            R.drawable.ic_brightness_auto, R.drawable.ic_brightness_7,
            R.drawable.ic_brightness_4, R.drawable.ic_contrast, R.drawable.ic_palette
        )
        val wallpaperPhotos = intArrayOf(
            R.drawable.ic_palette, R.drawable.ic_brightness_7, R.drawable.ic_brightness_4,
            R.drawable.ic_bolt, R.drawable.ic_work, R.drawable.ic_water,
            R.drawable.ic_flower, R.drawable.ic_landscape
        )
        val wallpaperGradients = intArrayOf(
            R.drawable.ic_language, R.drawable.ic_devices, R.drawable.ic_apps,
            R.drawable.ic_web, R.drawable.ic_search, R.drawable.ic_code,
            R.drawable.ic_tabs, R.drawable.ic_bookmarks, R.drawable.ic_history,
            R.drawable.ic_extension, R.drawable.ic_shield, R.drawable.ic_public,
            R.drawable.ic_dashboard, R.drawable.ic_lock, R.drawable.ic_star,
            R.drawable.ic_image, R.drawable.ic_verified_user, R.drawable.ic_security
        )
        val wallpaperTiles = wallpaperPhotos + wallpaperGradients

        fun wallpaperIcon(id: String): Int {
            if (id.startsWith("custom:")) return R.drawable.ic_image
            if (id.isBlank() || id == "plain") return R.drawable.ic_wallpaper
            val photoIndex = id.removePrefix("wp_").toIntOrNull()?.minus(1)
            if (id.startsWith("wp_") && photoIndex != null && photoIndex in wallpaperPhotos.indices) {
                return wallpaperPhotos[photoIndex]
            }
            val gradientIndex = id.removePrefix("grad_").toIntOrNull()?.minus(1)
            if (id.startsWith("grad_") && gradientIndex != null && gradientIndex in wallpaperGradients.indices) {
                return wallpaperGradients[gradientIndex]
            }
            return R.drawable.ic_wallpaper
        }
    }
    object Content {
        val textAndReading = intArrayOf(
            R.drawable.ic_format_size, R.drawable.ic_fit_screen, R.drawable.ic_article,
            R.drawable.ic_pageview, R.drawable.ic_list, R.drawable.ic_dashboard,
            R.drawable.ic_apps, R.drawable.ic_web, R.drawable.ic_public,
            R.drawable.ic_search, R.drawable.ic_code, R.drawable.ic_translate,
            R.drawable.ic_history, R.drawable.ic_bookmarks, R.drawable.ic_star, R.drawable.ic_event
        )
    }
    object Common {
        val fallback = intArrayOf(
            R.drawable.ic_settings, R.drawable.ic_palette, R.drawable.ic_public,
            R.drawable.ic_tune, R.drawable.ic_apps, R.drawable.ic_web,
            R.drawable.ic_dashboard, R.drawable.ic_language, R.drawable.ic_extension,
            R.drawable.ic_pageview, R.drawable.ic_devices, R.drawable.ic_bolt
        )
    }

    fun forChoice(title: String, index: Int, label: String): Int {
        val key = title.lowercase()
        val value = label.lowercase()
        fun byLabel(pairs: List<Pair<String, Int>>, fallback: Int): Int =
            pairs.firstOrNull { value.contains(it.first) }?.second ?: fallback
        return when {
            "tint" in key || "accent strength" in key -> when (value) {
                "soft" -> R.drawable.ic_brightness_4
                "medium" -> R.drawable.ic_contrast
                "strong" -> R.drawable.ic_bolt
                else -> R.drawable.ic_tune
            }
            "theme" in key -> when (value) {
                "system" -> Appearance.themes[0]
                "light" -> Appearance.themes[1]
                "dark" -> Appearance.themes[2]
                "amoled" -> Appearance.themes[3]
                else -> Appearance.themes[4]
            }
            "choose a profile" in key -> {
                val profileIcons = Profiles.chooser
                profileIcons.getOrElse(index) { R.drawable.ic_person }
            }
            "user agent" in key -> {
                val userAgentIcons = Devices.userAgents
                userAgentIcons.getOrElse(index) { R.drawable.ic_edit }
            }
            "search" in key -> byLabel(listOf(
                "use app default" to R.drawable.ic_settings_applications,
                "google" to R.drawable.ic_search,
                "duckduckgo" to R.drawable.ic_incognito,
                "brave" to R.drawable.ic_shield,
                "bing" to R.drawable.ic_web,
                "startpage" to R.drawable.ic_public,
                "qwant" to R.drawable.ic_globe,
                "ecosia" to R.drawable.ic_language,
                "custom" to R.drawable.ic_code
            ), R.drawable.ic_search)
            "toolbar buttons" in key -> byLabel(listOf(
                "back" to Navigation.main[0],
                "forward" to Navigation.main[1],
                "tabs" to Navigation.tabs[1],
                "home" to Navigation.main[2],
                "new tab" to R.drawable.ic_add_box
            ), R.drawable.ic_tune)
            "choose more tools" in key -> byLabel(listOf(
                "new tab" to R.drawable.ic_add_box,
                "import / export bookmarks" to R.drawable.ic_folder_open,
                "bookmarks" to R.drawable.ic_bookmarks,
                "recent visits" to R.drawable.ic_history,
                "downloads" to R.drawable.ic_download,
                "offline pages" to R.drawable.ic_save,
                "find in page" to R.drawable.ic_find_in_page,
                "reader mode" to R.drawable.ic_reader,
                "translate page" to R.drawable.ic_translate,
                "save page offline" to R.drawable.ic_file_download,
                "import / export" to R.drawable.ic_folder_open,
                "open in another app" to R.drawable.ic_open_in_new,
                "desktop / mobile" to R.drawable.ic_desktop_windows,
                "zoom in" to R.drawable.ic_add,
                "zoom out" to R.drawable.ic_remove,
                "reset zoom" to R.drawable.ic_autorenew,
                "print page" to R.drawable.ic_print,
                "scripts" to R.drawable.ic_code,
                "quick settings" to R.drawable.ic_tune,
                "settings" to R.drawable.ic_settings,
                "switch profile" to R.drawable.ic_profile_layout
            ), Browser.actions.getOrElse(index) { R.drawable.ic_tune })
            "toolbar position" in key -> when (index) {
                0 -> R.drawable.ic_view_agenda
                1 -> R.drawable.ic_view_list
                else -> R.drawable.ic_dashboard
            }
            "more button position" in key -> if (value.contains("top")) R.drawable.ic_arrow_upward else R.drawable.ic_expand_more
            "density" in key -> when (value) {
                "compact" -> R.drawable.ic_fit_screen
                "comfortable" -> R.drawable.ic_dashboard
                "spacious" -> R.drawable.ic_apps
                else -> R.drawable.ic_tune
            }
            "text" in key || "zoom" in key -> {
                val textIcons = Content.textAndReading
                textIcons.getOrElse(index) { R.drawable.ic_tune }
            }
            "profile long-press" in key -> byLabel(listOf(
                "show profile actions" to R.drawable.ic_menu,
                "open profile" to R.drawable.ic_open_in_browser,
                "disabled" to R.drawable.ic_block
            ), R.drawable.ic_person)
            "link long-press" in key -> byLabel(listOf(
                "show link actions" to R.drawable.ic_menu,
                "open in new tab" to R.drawable.ic_add_box,
                "open in background" to R.drawable.ic_tab_unselected,
                "copy link" to R.drawable.ic_content_copy,
                "share link" to R.drawable.ic_share,
                "disabled" to R.drawable.ic_block
            ), R.drawable.ic_link)
            "more button behaviour" in key -> when (value) {
                "tap" -> R.drawable.ic_touch
                "long press" -> R.drawable.ic_hold
                else -> R.drawable.ic_multi_touch
            }
            "tabs" in key -> byLabel(listOf(
                "compact" to Navigation.tabs[0],
                "comfortable" to Navigation.tabs[1]
            ), Navigation.tabs[3])
            "wallpaper" in key -> Appearance.wallpaperTiles.getOrElse(index) { R.drawable.ic_wallpaper }
            "cache" in key || "storage" in key -> byLabel(listOf(
                "enabled" to R.drawable.ic_cached,
                "disabled" to R.drawable.ic_block,
                "default" to R.drawable.ic_folder
            ), R.drawable.ic_delete_sweep)
            "download" in key -> byLabel(listOf(
                "active" to R.drawable.ic_download,
                "completed" to R.drawable.ic_check_circle,
                "failed" to R.drawable.ic_error,
                "all" to R.drawable.ic_folder_open
            ), R.drawable.ic_file_download)
            "privacy" in key || "security" in key -> byLabel(listOf(
                "on" to R.drawable.ic_verified_user,
                "off" to R.drawable.ic_lock_open,
                "enabled" to R.drawable.ic_security,
                "disabled" to R.drawable.ic_block
            ), R.drawable.ic_shield)
            else -> {
                val generalIcons = Common.fallback
                generalIcons.getOrElse(index) { R.drawable.ic_settings }
            }
        }
    }

}
