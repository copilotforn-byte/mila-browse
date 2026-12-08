package com.milagrobrowser.app

import androidx.core.graphics.scale
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import androidx.core.graphics.drawable.toDrawable
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.window.OnBackInvokedCallback
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.io.IOException
import java.util.concurrent.Executors
import android.os.Handler
import android.os.Looper

/** A compact settings screen with profile-level overrides. */
class SettingsActivity : Activity() {
    companion object {
        const val EXTRA_PROFILE_ID = "settings_profile_id"
        const val EXTRA_OPEN_WALLPAPERS = "open_wallpapers"
        private const val PROFILE_BACKUP_IMPORT_REQUEST = 9324
        private const val PROFILE_BACKUP_EXPORT_REQUEST = 9325
        private const val PROFILE_BACKUP_REPLACE_IMPORT_REQUEST = 9326
    }

    private lateinit var root: LinearLayout
    private lateinit var palette: Palette
    private lateinit var categoryStrip: LinearLayout
    private lateinit var categoryScroller: android.widget.HorizontalScrollView
    private lateinit var contentHost: LinearLayout
    private lateinit var settingsScroll: ScrollView
    private lateinit var settingsHeaderTitle: TextView
    private val categoryViews = linkedMapOf<String, LinearLayout>()
    private var profileId: String? = null
    private var profileOptions = BrowserOptions()
    private var selectedCategory = "Appearance"
    private var pendingWallpaperProfileId: String? = null
    private val wallpaperExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, "MilaWallpaperImport").apply { isDaemon = true } }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val profileWallpaperRequest = 9323
    private var settingsBackCallback: OnBackInvokedCallback? = null
    private var selectionAnchor: View? = null

    private val isProfileMode get() = !profileId.isNullOrBlank()
    private fun profileAccentIndex(): Int? = profileId?.let { id ->
        Profiles.all(this).firstOrNull { it.id == id }?.colorIndex
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val requestedProfileId = intent.getStringExtra(EXTRA_PROFILE_ID)?.takeIf { it.isNotBlank() }
        val launchAccent = requestedProfileId?.let { id -> Profiles.all(this).firstOrNull { it.id == id }?.colorIndex }
        setTheme(if (Palette.isDarkMode(this)) R.style.AppTheme_Internal_Dark else R.style.AppTheme_Internal_Light)
        UiKit.applyAccentTheme(this, launchAccent)
        super.onCreate(savedInstanceState)
        window.setWindowAnimations(0)
        if (Build.VERSION.SDK_INT >= 33) {
            val callback = OnBackInvokedCallback { navigateBack() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            settingsBackCallback = callback
        }
        profileId = intent.getStringExtra(EXTRA_PROFILE_ID)?.takeIf { it.isNotBlank() }
        if (isProfileMode) {
            profileOptions = Profiles.options(this, profileId!!)
            selectedCategory = "Profile"
        }
        palette = Palette.from(this, launchAccent)
        UiKit.applyWindow(window, palette)
        buildScreen()
        if (intent.getBooleanExtra(EXTRA_OPEN_WALLPAPERS, false)) root.post { showWallpaperPicker() }
    }

    override fun onResume() {
        super.onResume()
        val fresh = Palette.from(this, profileAccentIndex())
        if (::root.isInitialized && fresh != palette) {
            palette = fresh
            UiKit.applyAccentTheme(this, profileAccentIndex())
            UiKit.applyWindow(window, palette)
            buildScreen()
        }
        UiKit.quietTree(window.decorView)
    }

    private fun isKeyboardVisible(): Boolean {
        if (Build.VERSION.SDK_INT >= 30) {
            return window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
        }
        val visibleFrame = android.graphics.Rect()
        window.decorView.getWindowVisibleDisplayFrame(visibleFrame)
        return window.decorView.rootView.height - visibleFrame.bottom > dp(120)
    }

    private fun navigateBack() {
        // System Back and the toolbar arrow share one path. Only consume Back for an
        // editor when the keyboard is actually visible, not merely accepting input.
        val focused = currentFocus
        val inputMethod = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (focused is EditText && focused.hasFocus()) {
            val keyboardWasVisible = isKeyboardVisible()
            inputMethod?.hideSoftInputFromWindow(focused.windowToken, 0)
            focused.clearFocus()
            if (keyboardWasVisible) return
        }
        // Categories are peer tabs, not nested pages. Back leaves Settings.
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    @Deprecated("Use OnBackInvokedCallback on Android 13 and newer.")
    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("GestureBackNavigation")
    override fun onBackPressed() = navigateBack()

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) settingsBackCallback?.let {
            try {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
            } catch (_: IllegalArgumentException) {
                // The callback may already have been removed by the system.
            }
        }
        settingsBackCallback = null
        super.onDestroy()
    }

    private fun categoryIcon(category: String): Int = when (category) {
        "Profile" -> R.drawable.ic_person
        "Page" -> R.drawable.ic_web
        "Appearance" -> R.drawable.ic_palette
        "Browsing" -> R.drawable.ic_language
        "Privacy" -> R.drawable.ic_shield
        "Accessibility" -> R.drawable.ic_touch
        "Performance" -> R.drawable.ic_tune
        "Data & safety" -> R.drawable.ic_verified_user
        else -> R.drawable.ic_settings
    }

    private fun categories(): List<String> = if (isProfileMode)
        listOf("Profile", "Page", "Privacy", "Performance", "Data & safety")
    else listOf("Appearance", "Browsing", "Accessibility", "Privacy", "Performance", "Data & safety")

    private fun buildScreen() {
        if (selectedCategory !in categories()) selectedCategory = categories().first()
        if (!::root.isInitialized) {
            root = LinearLayout(this).apply {
                layoutTransition = null
                clearAnimation()
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(palette.background)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                setOnApplyWindowInsetsListener { view, insets ->
                    if (Build.VERSION.SDK_INT >= 30) {
                        val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                        view.setPadding(dp(16), bars.top + dp(8), dp(16), bars.bottom + dp(8))
                    } else {
                        @Suppress("DEPRECATION")
                        view.setPadding(dp(16), insets.systemWindowInsetTop + dp(8), dp(16), insets.systemWindowInsetBottom + dp(8))
                    }
                    insets
                }
            }
            val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            header.addView(UiKit.iconButton(this, R.drawable.ic_back, palette, "Back", 40) { navigateBack() }.apply {
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(8) }
            })
            settingsHeaderTitle = UiKit.text(this, if (isProfileMode) "Customize profile" else "Settings", 20f, palette.text, true)
            header.addView(settingsHeaderTitle, LinearLayout.LayoutParams(0, -2, 1f))
            header.addView(UiKit.iconButton(this, R.drawable.ic_profile_layout, palette, "Profiles", 38) {
                startActivity(Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                ))
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(40), dp(44)) })
            root.addView(header)
            categoryStrip = LinearLayout(this).apply { layoutTransition = null; orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            categoryScroller = android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                layoutTransition = null
                clipToPadding = false
                addView(categoryStrip)
            }
            root.addView(categoryScroller, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10); bottomMargin = dp(3) })
            settingsScroll = ScrollView(this).apply { overScrollMode = View.OVER_SCROLL_NEVER; isFillViewport = true; layoutTransition = null }
            contentHost = LinearLayout(this).apply {
                layoutTransition = null
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), 0, dp(22))
                setBackgroundColor(palette.background)
            }
            settingsScroll.addView(contentHost)
            root.addView(settingsScroll, LinearLayout.LayoutParams(-1, 0, 1f))
            setContentView(root)
            UiKit.quietTree(window.decorView)
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        } else {
            root.setBackgroundColor(palette.background)
            settingsHeaderTitle.text = if (isProfileMode) "Customize profile" else "Settings"
        }
        renderCategoryPills()
        renderCategoryContent()
    }

    private fun selectCategory(category: String) {
        if (category !in categories() || category == selectedCategory) return
        val focused = currentFocus
        if (focused is EditText) {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.hideSoftInputFromWindow(focused.windowToken, 0)
            focused.clearFocus()
        }
        selectedCategory = category
        renderCategoryPills()
        renderCategoryContent()
    }

    private fun renderCategoryPills() {
        val available = categories()
        if (categoryViews.keys.toList() != available) {
            categoryStrip.removeAllViews()
            categoryViews.clear()
            available.forEach { category ->
                val chip = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    setPadding(dp(13), dp(9), dp(15), dp(9))
                    isClickable = true
                    isFocusable = true
                    stateListAnimator = null
                    clearAnimation()
                    UiKit.quiet(this)
                    val icon = ImageView(this@SettingsActivity).apply {
                        tag = "category_icon"
                        setImageResource(categoryIcon(category))
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                    addView(icon, LinearLayout.LayoutParams(dp(17), dp(17)).apply { rightMargin = dp(7) })
                    addView(UiKit.text(this@SettingsActivity, category, 12f, palette.text, true).apply {
                        tag = "category_label"
                        maxLines = 1
                    })
                    contentDescription = category
                    setOnClickListener { selectCategory(category) }
                }
                categoryViews[category] = chip
                categoryStrip.addView(chip, LinearLayout.LayoutParams(-2, dp(44)).apply { rightMargin = dp(7) })
            }
        }
        categoryViews.forEach { (category, chip) ->
            val selected = category == selectedCategory
            chip.background = if (selected) UiKit.accentGradient(this, palette, 22f)
                else UiKit.gradientShape(palette.surface, palette.elevated, 22f, this, palette.outline)
            chip.findViewWithTag<ImageView>("category_icon")?.imageTintList = android.content.res.ColorStateList.valueOf(
                if (selected) Color.WHITE else palette.muted
            )
            chip.findViewWithTag<TextView>("category_label")?.setTextColor(if (selected) Color.WHITE else palette.text)
            chip.contentDescription = "$category${if (selected) ", selected" else ""}"
        }
        categoryScroller.post {
            val child = categoryViews[selectedCategory] ?: return@post
            val maxScroll = (categoryStrip.width - categoryScroller.width).coerceAtLeast(0)
            val targetX = (child.left - (categoryScroller.width - child.width) / 2).coerceIn(0, maxScroll)
            categoryScroller.scrollTo(targetX, 0)
        }
    }

    private fun renderCategoryContent() {
        val nextHost = LinearLayout(this).apply {
            layoutTransition = null
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(22))
            setBackgroundColor(palette.background)
        }
        if (isProfileMode) buildProfileSettings(nextHost, selectedCategory)
        else buildAppSettings(nextHost, selectedCategory)
        if (::contentHost.isInitialized) settingsScroll.removeView(contentHost)
        settingsScroll.addView(nextHost, FrameLayout.LayoutParams(-1, -2))
        UiKit.quietTree(nextHost)
        contentHost = nextHost
        settingsScroll.scrollTo(0, 0)
        settingsScroll.clearFocus()
    }

    private fun buildAppSettings(content: LinearLayout, category: String) {
        when (category) {
            "Appearance" -> {
                section(content, "Appearance")
                card(content) {
                    row("Theme", themeLabel(), "") { chooseTheme() }
                    divider(this)
                    row("Accent colour", accentLabel(), "") { chooseAccent() }
                    divider(this)
                    row("Tint strength", Palette.INTENSITY_LEVEL_NAMES[Palette.tintIndex(this@SettingsActivity)], "") { chooseTintStrength() }
                    divider(this)
                    row("Home wallpaper", wallpaperLabel(), "") { showWallpaperPicker() }
                    divider(this)
                    row("Toolbar position", toolbarLayoutLabel(), "") { chooseToolbarLayout() }
                    divider(this)
                    row("Toolbar buttons", toolbarButtonsLabel(), "") { chooseToolbarButtons() }
                    divider(this)
                    row("Layout density", densityLabel(), "") { chooseDensity() }
                    divider(this)
                    row("App text size", "${AppPrefs.int(this@SettingsActivity, "app_text_scale", 100)}%", "") { chooseAppTextScale() }
                    divider(this)
                    row("More button position", if (AppPrefs.string(this@SettingsActivity, "more_position", "top") == "bottom") "Bottom bar" else "Top bar", "") { chooseMorePosition() }
                    divider(this)
                    row("Choose More tools", moreToolsLabel(), "") { chooseBrowserMenuTools() }
                    divider(this)
                    row("More button behaviour", moreTriggerLabel(), "") { chooseMoreTrigger() }
                    divider(this)
                    row("Profile long-press", profileLongPressLabel(), "") { chooseProfileLongPress() }
                }
            }
            "Browsing" -> {
                card(content) {
                    toggleRow("Ask before opening app links", "Confirm links that open another app", AppPrefs.bool(this@SettingsActivity, "confirm_external_links", true)) { setGlobal("confirm_external_links", it) }
                    divider(this)
                    toggleRow("Open links in background", "", AppPrefs.bool(this@SettingsActivity, "open_links_background", false)) { setGlobal("open_links_background", it) }
                    divider(this)
                    row("Page switcher style", if (AppPrefs.string(this@SettingsActivity, "tab_style", "comfortable") == "compact") "Compact" else "Comfortable", "") { chooseTabStyle() }
                    divider(this)
                    toggleRow("Show website address in page switcher", "", AppPrefs.bool(this@SettingsActivity, "tab_show_domain", true)) { setGlobal("tab_show_domain", it) }
                }
                section(content, "Startup and search")
                card(content) {
                    toggleRow("Restore open tabs on startup", "", AppPrefs.bool(this@SettingsActivity, "restore_last_session", true)) { setGlobal("restore_last_session", it) }
                    divider(this)
                    toggleRow("Search suggestions", "Use this profile’s history and shortcuts", AppPrefs.bool(this@SettingsActivity, "search_suggestions", true)) { setGlobal("search_suggestions", it) }
                }
                section(content, "Search engine")
                card(content) {
                    row("Search engine", searchLabel(AppPrefs.string(this@SettingsActivity, "search_engine", "google")), "") { chooseGlobalSearch() }
                }
                section(content, "Downloads")
                card(content) {
                    row("Download folder", AppPrefs.string(this@SettingsActivity, "download_subfolder", "").ifBlank { "Downloads" }, "") { chooseDownloadSubfolder() }
                }
                section(content, "Page")
                card(content) {
                    row("Default text size", "${AppPrefs.int(this@SettingsActivity, "default_text_zoom", 100)}%", "") { chooseDefaultTextZoom() }
                    divider(this)
                    row("Font family", BrowserFontCatalog.label(AppPrefs.string(this@SettingsActivity, "default_font_family", "system")), "") { chooseDefaultFontFamily() }
                    divider(this)
                    row("Translate pages to", LanguageCatalog.label(AppPrefs.string(this@SettingsActivity, "translation_language", "en")), "") { chooseTranslationLanguage(null) }
                    divider(this)
                    toggleRow("Android password autofill", "Use the device's saved sign-ins", AppPrefs.bool(this@SettingsActivity, "system_autofill", true)) { setGlobal("system_autofill", it) }
                    divider(this)
                    toggleRow("JavaScript", "", AppPrefs.bool(this@SettingsActivity, "default_js", true)) { setGlobal("default_js", it) }
                    divider(this)
                    toggleRow("Load images", "", AppPrefs.bool(this@SettingsActivity, "default_images", true)) { setGlobal("default_images", it) }
                    divider(this)
                    row("User agent", UserAgentCatalog.label(AppPrefs.string(this@SettingsActivity, "default_user_agent", "android_chrome")), "") { chooseGlobalUserAgent() }
                    divider(this)
                    toggleRow("Request desktop sites", "", UserAgentCatalog.isDesktop(AppPrefs.string(this@SettingsActivity, "default_user_agent", "android_chrome"))) { enabled ->
                        AppPrefs.putBool(this@SettingsActivity, "default_desktop", enabled)
                        AppPrefs.putString(this@SettingsActivity, "default_custom_user_agent", "")
                        AppPrefs.putString(this@SettingsActivity, "default_user_agent", if (enabled) "desktop_chrome_windows" else "android_chrome")
                        buildScreen()
                    }
                    divider(this)
                    toggleRow("Dark webpages", "", AppPrefs.bool(this@SettingsActivity, "default_dark_pages", false)) { setGlobal("default_dark_pages", it) }
                    divider(this)
                    toggleRow("Zoom controls", "", AppPrefs.bool(this@SettingsActivity, "default_zoom_controls", true)) { setGlobal("default_zoom_controls", it) }
                    divider(this)
                    toggleRow("Pop-ups", "", AppPrefs.bool(this@SettingsActivity, "default_popups", false)) { setGlobal("default_popups", it) }
                    divider(this)
                    toggleRow("Autoplay media", "", AppPrefs.bool(this@SettingsActivity, "default_autoplay", false)) { setGlobal("default_autoplay", it) }
                    divider(this)
                    row("Link long-press", linkLongPressLabel(), "") { chooseLinkLongPress() }
                    divider(this)
                    row("Manage scripts", "Open", "") { openScriptManager() }
                }
            }
            "Accessibility" -> {
                section(content, "Display and interaction")
                card(content) {
                    toggleRow("Bold interface text", "", AppPrefs.bool(this@SettingsActivity, "accessibility_bold_text", false)) {
                        AppPrefs.putBool(this@SettingsActivity, "accessibility_bold_text", it)
                        buildScreen()
                    }
                    divider(this)
                    toggleRow("Higher contrast", "", AppPrefs.bool(this@SettingsActivity, "accessibility_high_contrast", false)) {
                        AppPrefs.putBool(this@SettingsActivity, "accessibility_high_contrast", it)
                        palette = Palette.from(this@SettingsActivity, profileAccentIndex())
                        UiKit.applyWindow(window, palette)
                        buildScreen()
                    }
                    divider(this)
                    toggleRow("Larger touch targets", "", AppPrefs.bool(this@SettingsActivity, "accessibility_large_targets", false)) {
                        AppPrefs.putBool(this@SettingsActivity, "accessibility_large_targets", it)
                        buildScreen()
                    }
                }
            }
            "Privacy" -> {
                section(content, "Privacy and security")
                card(content) {
                    toggleRow("Tracking protection", "", AppPrefs.bool(this@SettingsActivity, "default_trackers", false)) { setGlobal("default_trackers", it) }
                    divider(this)
                    toggleRow("Accept cookies", "", AppPrefs.bool(this@SettingsActivity, "default_cookies", true)) { setGlobal("default_cookies", it) }
                    divider(this)
                    toggleRow("Third-party cookies", "", AppPrefs.bool(this@SettingsActivity, "default_thirdparty", true)) { setGlobal("default_thirdparty", it) }
                    divider(this)
                    toggleRow("Safe Browsing", "", AppPrefs.bool(this@SettingsActivity, "default_safe", true)) { setGlobal("default_safe", it) }
                    divider(this)
                    row("Site permissions", "Manage", "") { openSitePermissions(null) }
                }
            }
            "Performance" -> {
                section(content, "Performance")
                card(content) {
                    row("Active background tabs", AppPrefs.int(this@SettingsActivity, "warm_background_tabs", 5).coerceIn(0, 5).let { if (it == 0) "Off" else it.toString() }, "") { chooseWarmBackgroundTabs() }
                    divider(this)
                    toggleRow("Use saved website cache", "", AppPrefs.bool(this@SettingsActivity, "web_cache_enabled", true)) { setGlobal("web_cache_enabled", it) }
                    divider(this)
                    toggleRow("Reduce website motion", "", AppPrefs.bool(this@SettingsActivity, "default_reduce_motion", true)) { setGlobal("default_reduce_motion", it) }
                }
            }
            "Data & safety" -> {
                section(content, "Sensitive actions")
                card(content) {
                    row("Clear browser cache", "Clear", "") { confirmClearBrowserCache() }
                    divider(this)
                    row("Clear all browsing data", "Clear", "") { confirmClearAll() }
                    divider(this)
                    row("Reset settings", "Reset", "") { confirmResetSettings() }
                }
            }
        }
    }

    private fun buildProfileSettings(content: LinearLayout, category: String) {
        val id = profileId ?: return
        when (category) {
            "Profile" -> {
                section(content, "Profile customisation")
                card(content) {
                    val profile = Profiles.all(this@SettingsActivity).firstOrNull { it.id == id }
                    row("Profile icon", profile?.let { it.iconTitle?.takeIf(String::isNotBlank) ?: ProfileIconCatalog.label(it.icon) } ?: "Website icon", "") {
                        profile?.let { ProfileIconPicker.show(this@SettingsActivity, it) { buildScreen() } }
                    }
                    divider(this)
                    rowWithAnchor("Profile colour", Palette.ACCENT_NAMES.getOrNull(profile?.colorIndex ?: 0) ?: "Mint", "") { anchor -> chooseProfileColour(anchor) }
                    divider(this)
                    row("Profile wallpaper", if (profileOptions.homeWallpaper.isBlank()) "App default" else wallpaperName(profileOptions.homeWallpaper), "") { showWallpaperPicker() }
                    divider(this)
                    toggleRow("Restore this profile on startup", "", profileOptions.restoreLastSession) { updateProfile { copy(restoreLastSession = it) } }
                }
            }
            "Page" -> {
                section(content, "Start, search and page")
                card(content) {
                    row("Search engine", searchLabel(profileOptions.searchEngine.ifBlank { AppPrefs.string(this@SettingsActivity, "search_engine", "google") }), "") { chooseProfileSearch() }
                    divider(this)
                    toggleRow("Search suggestions", "", profileOptions.searchSuggestions) { updateProfile { copy(searchSuggestions = it) } }
                    divider(this)
                    toggleRow("JavaScript", "", profileOptions.javaScript) { updateProfile { copy(javaScript = it) } }
                    divider(this)
                    toggleRow("Load images", "", profileOptions.loadImages) { updateProfile { copy(loadImages = it) } }
                    divider(this)
                    row("User agent", UserAgentCatalog.label(profileOptions.userAgentPreset), "") { chooseProfileUserAgent() }
                    divider(this)
                    toggleRow("Request desktop sites", "", profileOptions.desktopMode || UserAgentCatalog.isDesktop(profileOptions.userAgentPreset)) { enabled ->
                        updateProfile { copy(
                            desktopMode = enabled,
                            userAgentPreset = if (enabled) "desktop_chrome_windows" else "android_chrome",
                            customUserAgent = ""
                        ) }
                    }
                    divider(this)
                    row("Text size", "${profileOptions.textZoom}%", "") { chooseTextZoom() }
                    divider(this)
                    row("Font family", BrowserFontCatalog.label(profileOptions.fontFamilyPreset), "") { chooseProfileFontFamily() }
                    divider(this)
                    row("Translate pages to", LanguageCatalog.label(profileOptions.translationLanguage), "") { chooseTranslationLanguage(id) }
                    divider(this)
                    toggleRow("Android password autofill", "Use the device's saved sign-ins", profileOptions.useSystemAutofill) { updateProfile { copy(useSystemAutofill = it) } }
                    divider(this)
                    toggleRow("Zoom controls", "", profileOptions.zoomControls) { updateProfile { copy(zoomControls = it) } }
                    divider(this)
                    toggleRow("Allow pop-ups", "", profileOptions.allowPopups) { updateProfile { copy(allowPopups = it) } }
                    divider(this)
                    toggleRow("Autoplay media", "", profileOptions.allowAutoplay) { updateProfile { copy(allowAutoplay = it) } }
                    divider(this)
                    toggleRow("Dark webpages", "", profileOptions.darkWebPages) { updateProfile { copy(darkWebPages = it) } }
                    divider(this)
                    row("Manage scripts", "Open", "") { openScriptManager() }
                }
            }
            "Privacy" -> {
                section(content, "Privacy and security")
                card(content) {
                    toggleRow("Accept cookies", "", profileOptions.acceptCookies) { updateProfile { copy(acceptCookies = it) } }
                    divider(this)
                    toggleRow("Third-party cookies", "", profileOptions.thirdPartyCookies) { updateProfile { copy(thirdPartyCookies = it) } }
                    divider(this)
                    toggleRow("Tracking protection", "", profileOptions.blockTrackers) { updateProfile { copy(blockTrackers = it) } }
                    divider(this)
                    toggleRow("Safe Browsing", "", profileOptions.safeBrowsing) { updateProfile { copy(safeBrowsing = it) } }
                    divider(this)
                    row("Site permissions", "Manage", "") { openSitePermissions(id) }
                    if (canManageSiteData(id)) {
                        divider(this)
                        row("Site data", "Manage", "") { openSiteData(id) }
                    }
                }
            }
            "Performance" -> {
                section(content, "Performance")
                card(content) {
                    toggleRow("Use saved website cache", "", profileOptions.cacheMode != "disabled") {
                        updateProfile { copy(cacheMode = if (it) "default" else "disabled") }
                    }
                    divider(this)
                    toggleRow("Reduce website motion", "", profileOptions.reduceMotion) { updateProfile { copy(reduceMotion = it) } }
                }
            }
            "Data & safety" -> {
                section(content, "Profile backup")
                card(content) {
                    row("Export profile data", "Save", "") { exportProfileBackup() }
                    divider(this)
                    row("Merge profile backup", "Import", "") { chooseProfileBackupImport(false) }
                    divider(this)
                    row("Replace profile data", "Import", "") { chooseProfileBackupImport(true) }
                }
                section(content, "Sensitive actions")
                card(content) {
                    row("Clear browser cache", "Clear", "") { confirmClearBrowserCache() }
                    divider(this)
                    row("Clear profile data", "Clear", "") { confirmClearProfile() }
                    divider(this)
                    row("Reset settings", "Reset", "") { confirmResetProfile() }
                }
            }
        }
        content.tag = id
    }

    private fun exportProfileBackup() {
        val id = profileId ?: return
        val title = Profiles.all(this).firstOrNull { it.id == id }?.title.orEmpty()
            .replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-').take(24).ifBlank { "Profile" }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "Mila-$title-backup.json")
        }
        runCatching { startActivityForResult(intent, PROFILE_BACKUP_EXPORT_REQUEST) }
            .onFailure { Toast.makeText(this, "Could not open the export destination", Toast.LENGTH_SHORT).show() }
    }

    private fun chooseProfileBackupImport(replaceExisting: Boolean) {
        val message = if (replaceExisting)
            "Saved bookmarks, history, Quick Access, scripts and settings in this profile will be replaced. Website cookies and passwords are not part of the backup."
        else "Backup data will be merged into this profile. Existing bookmarks and history are kept."
        AlertDialog.Builder(this).setTitle(if (replaceExisting) "Replace profile data?" else "Merge profile backup?")
            .setMessage(message)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                }
                runCatching { startActivityForResult(intent, if (replaceExisting) PROFILE_BACKUP_REPLACE_IMPORT_REQUEST else PROFILE_BACKUP_IMPORT_REQUEST) }
                    .onFailure { Toast.makeText(this, "Could not open the backup file picker", Toast.LENGTH_SHORT).show() }
            }.create().also(::show)
    }

    @Deprecated("Kept for Android 9 profile backup document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            PROFILE_BACKUP_EXPORT_REQUEST -> {
                runCatching {
                    val id = profileId ?: error("No profile selected")
                    val text = ProfileDataTransfer.exportJson(this, id)
                    contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(text) }
                        ?: error("Could not write backup file")
                    Toast.makeText(this, "Profile backup exported", Toast.LENGTH_SHORT).show()
                }.onFailure { Toast.makeText(this, it.message ?: "Could not export profile backup", Toast.LENGTH_LONG).show() }
            }
            PROFILE_BACKUP_IMPORT_REQUEST, PROFILE_BACKUP_REPLACE_IMPORT_REQUEST -> {
                val replace = requestCode == PROFILE_BACKUP_REPLACE_IMPORT_REQUEST
                runCatching {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not read backup file")
                    require(bytes.size in 1..16_000_000) { "Backup file is too large or empty" }
                    val result = ProfileDataTransfer.importJson(this, profileId ?: error("No profile selected"),
                        String(bytes, Charsets.UTF_8), replace)
                    profileOptions = Profiles.options(this, profileId!!)
                    palette = Palette.from(this, profileAccentIndex())
                    UiKit.applyAccentTheme(this, profileAccentIndex())
                    UiKit.applyWindow(window, palette)
                    buildScreen()
                    Toast.makeText(this,
                        "Imported ${result.bookmarks} bookmarks, ${result.history} history entries and ${result.scripts} disabled scripts",
                        Toast.LENGTH_LONG).show()
                }.onFailure { Toast.makeText(this, it.message ?: "Could not import profile backup", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun canManageSiteData(targetProfileId: String): Boolean {
        // Slot-backed profiles are opened in their own declared SiteDataSlotXX activity.
        // The launcher process can safely route to that activity; it must not read WebStorage here.
        if (ProfileProcessSlots.isNativeProfile(this, targetProfileId)) return true
        return ProfileProcessSlots.existingSlot(this, targetProfileId) != null
    }

    private fun openSiteData(targetProfileId: String) {
        val existingSlot = ProfileProcessSlots.existingSlot(this, targetProfileId)
        val target = if (ProfileProcessSlots.isNativeProfile(this, targetProfileId)) {
            Intent(this, SiteDataActivity::class.java)
        } else {
            val slot = existingSlot ?: run {
                Toast.makeText(this, "Open this profile once before managing its site data", Toast.LENGTH_LONG).show()
                return
            }
            Intent().setClassName(this, ProfileProcessSlots.siteDataActivityClassName(slot))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                .setData("milabrowse://site-data/${android.net.Uri.encode(targetProfileId)}".toUri())
        }
        target.putExtra(SiteDataActivity.EXTRA_PROFILE_ID, targetProfileId)
        runCatching { startActivity(target) }
            .onFailure { Toast.makeText(this, "Could not open this profile's site data", Toast.LENGTH_LONG).show() }
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun openSitePermissions(targetProfileId: String?) {
        val intent = Intent(this, SitePermissionsActivity::class.java)
        targetProfileId?.let { intent.putExtra(SitePermissionsActivity.EXTRA_PROFILE_ID, it) }
        startActivity(intent)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun openScriptManager() {
        val target = profileId ?: run {
            val profiles = Profiles.all(this)
            if (profiles.isEmpty()) return
            val labels = profiles.map { it.title }.toTypedArray()
            showChoices("Choose a profile", labels, 0) { index ->
                profiles.getOrNull(index)?.let { profile ->
                    startActivity(Intent(this, UserScriptsActivity::class.java)
                        .putExtra(UserScriptsActivity.EXTRA_PROFILE_ID, profile.id))
                }
            }
            return
        }
        startActivity(Intent(this, UserScriptsActivity::class.java)
            .putExtra(UserScriptsActivity.EXTRA_PROFILE_ID, target))
    }

    private fun updateProfile(change: BrowserOptions.() -> BrowserOptions) {
        profileOptions = profileOptions.change()
        Profiles.saveOptions(this, profileId ?: return, profileOptions)
    }

    private fun headerButton(symbol: String, description: String, action: () -> Unit): TextView = TextView(this).apply {
        text = symbol
        textSize = if (symbol == "‹") 27f else 17f
        minWidth = dp(44)
        minHeight = dp(44)
        gravity = Gravity.CENTER
        setTextColor(palette.text)
        contentDescription = description
        background = UiKit.shape(palette.surface, 13f, palette.outline, context = this@SettingsActivity)
        isClickable = true
        isFocusable = true
        UiKit.quiet(this)
        setOnClickListener { action() }
        tooltipText = description
    }

    private fun section(parent: LinearLayout, title: String) {
        parent.addView(UiKit.text(this, title.uppercase(), 11f, palette.muted, true).apply {
            letterSpacing = 0.08f
            setPadding(dp(3), dp(18), dp(3), dp(8))
        })
    }

    private fun card(parent: LinearLayout, build: LinearLayout.() -> Unit) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.gradientShape(palette.surface, palette.elevated, 19f, this@SettingsActivity, palette.outline)
            setPadding(dp(14), dp(2), dp(14), dp(2))
            build()
        }
        parent.addView(panel, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
    }

    private fun LinearLayout.row(title: String, value: String, subtitle: String, action: () -> Unit) {
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(66)
            setPadding(dp(2), dp(10), dp(2), dp(10))
            addView(UiKit.text(this@SettingsActivity, title, 14f, palette.text, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(UiKit.text(this@SettingsActivity, value, 12f, palette.accent, true).apply { maxWidth = dp(132); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(ImageView(this@SettingsActivity).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = android.content.res.ColorStateList.valueOf(palette.muted)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(5), dp(5), 0, dp(5))
            }, LinearLayout.LayoutParams(dp(24), dp(24)))
            UiKit.quiet(this)
            setOnClickListener {
                selectionAnchor = this
                try { action() } finally { selectionAnchor = null }
            }
        })
    }

    private fun LinearLayout.rowWithAnchor(title: String, value: String, subtitle: String, action: (View) -> Unit) {
        val item = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(66)
            setPadding(dp(2), dp(10), dp(2), dp(10))
            addView(UiKit.text(this@SettingsActivity, title, 14f, palette.text, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(UiKit.text(this@SettingsActivity, value, 12f, palette.accent, true).apply {
                maxWidth = dp(132); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(ImageView(this@SettingsActivity).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = android.content.res.ColorStateList.valueOf(palette.muted)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(5), dp(5), 0, dp(5))
            }, LinearLayout.LayoutParams(dp(24), dp(24)))
            UiKit.quiet(this)
            setOnClickListener { action(this) }
        }
        addView(item)
    }

    private fun LinearLayout.toggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(60)
            setPadding(dp(2), dp(7), 0, dp(7))
            addView(UiKit.text(this@SettingsActivity, title, 14f, palette.text, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(UiKit.togglePill(this@SettingsActivity, palette, checked) { value -> onChange(value) })
        })
    }

    private fun divider(parent: LinearLayout) {
        parent.addView(View(this).apply { setBackgroundColor(palette.outline) }, LinearLayout.LayoutParams(-1, dp(1)))
    }

    private fun button(value: String, size: Float, action: () -> Unit) = TextView(this).apply {
        text = value; textSize = size; gravity = Gravity.CENTER; setTextColor(palette.text)
        background = UiKit.shape(palette.field, 14f, context = this@SettingsActivity)
        UiKit.quiet(this); setOnClickListener { action() }
    }

    private data class WallpaperItem(val id: String, val title: String)

    private val wallpapers = listOf(
        WallpaperItem("wp_01", "Deep Teal"), WallpaperItem("wp_02", "Blue Hour"),
        WallpaperItem("wp_03", "Violet"), WallpaperItem("wp_04", "Warm Ember"),
        WallpaperItem("wp_05", "Forest"), WallpaperItem("wp_06", "Lagoon"),
        WallpaperItem("wp_07", "Orchid"), WallpaperItem("wp_08", "Sandstone")
    ) + MilaWallpapers.gradients.map { WallpaperItem(it.id, it.title) }

    private fun showSelectionPopup(
        panel: View,
        anchor: View,
        widthDp: Int = 340,
        maxHeightDp: Int = 540
    ): android.widget.PopupWindow {
        val visible = android.graphics.Rect()
        anchor.getWindowVisibleDisplayFrame(visible)
        if (visible.width() <= 0 || visible.height() <= 0) {
            visible.set(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        }
        val width = dp(widthDp).coerceAtMost((visible.width() - dp(28)).coerceAtLeast(dp(220)))
        val maxHeight = dp(maxHeightDp).coerceAtMost((visible.height() - dp(36)).coerceAtLeast(dp(180)))
        UiKit.quietTree(panel)
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST)
        )
        val height = panel.measuredHeight.coerceAtMost(maxHeight).coerceAtLeast(dp(180))
        val popup = android.widget.PopupWindow(panel, width, height, true).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            isOutsideTouchable = true
            isClippingEnabled = true
            elevation = dp(16).toFloat()
            setOnDismissListener { selectionAnchor = null }
        }
        popup.showAtLocation(anchor.rootView, Gravity.CENTER, 0, 0)
        return popup
    }

    private fun selectionPanel(title: String, close: () -> Unit): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(10))
        background = UiKit.shape(palette.elevated, 22f, palette.outline, context = this@SettingsActivity)
        clipToOutline = true
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(2), dp(2), dp(9))
            addView(UiKit.text(this@SettingsActivity, title, 14f, palette.text, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(UiKit.iconButton(this@SettingsActivity, R.drawable.ic_close, palette, "Close", 34) { close() })
        }, LinearLayout.LayoutParams(-1, dp(42)))
    }

    private fun chooseProfileColour(anchor: View) {
        val id = profileId ?: return
        val profile = Profiles.all(this).firstOrNull { it.id == id } ?: return
        UiKit.showColorPalette(this, anchor, palette, profile.colorIndex) { index ->
            Profiles.setColor(this, id, index)
            palette = Palette.from(this, index)
            UiKit.applyAccentTheme(this, index)
            UiKit.applyWindow(window, palette)
            buildScreen()
        }
    }

    private fun profileWallpaperDirectory(id: String = profileId.orEmpty()): File =
        File(File(filesDir, "ProfileWallpapers"), id).apply { mkdirs() }

    private fun profileWallpaperFile(fileName: String, id: String = profileId.orEmpty()): File? {
        if (!fileName.matches(Regex("wallpaper_[A-Za-z0-9_-]+\\.webp"))) return null
        return File(profileWallpaperDirectory(id), fileName)
    }

    private fun chooseProfileWallpaper() {
        val id = profileId ?: return
        pendingWallpaperProfileId = id
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        runCatching { startActivityForResult(intent, profileWallpaperRequest) }
            .onFailure { Toast.makeText(this, "No photo picker available", Toast.LENGTH_SHORT).show() }
    }

    private fun saveProfileWallpaper(uri: Uri, id: String) {
        Toast.makeText(this, "Preparing wallpaper…", Toast.LENGTH_SHORT).show()
        wallpaperExecutor.execute {
            val result = runCatching {
                val source = File.createTempFile("mila-wallpaper-source-", ".img", cacheDir)
                try {
                    FileOutputStream(source).use { output ->
                        val direct = runCatching { contentResolver.openInputStream(uri) }.getOrNull()
                        if (direct != null) {
                            direct.use { stream -> copyPhotoStream(stream, output) }
                        } else {
                            val descriptor = runCatching { contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
                                ?: throw IOException("The selected photo could not be accessed. Choose it again from Gallery or Files.")
                            descriptor.use { afd -> afd.createInputStream().use { stream -> copyPhotoStream(stream, output) } }
                        }
                        output.flush()
                    }
                    require(source.isFile && source.length() > 0L) { "The selected photo is empty" }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(source.absolutePath, bounds)
                    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "This photo format is not supported. Use JPG, PNG or WebP." }
                    require(bounds.outWidth.toLong() * bounds.outHeight.toLong() <= 160_000_000L) { "Photo dimensions are too large" }
                    var sample = 1
                    while (bounds.outWidth / sample > 1920 || bounds.outHeight / sample > 1920) sample *= 2
                    val decoded = BitmapFactory.decodeFile(source.absolutePath, BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }) ?: throw IOException("This photo could not be decoded. Choose another image.")
                    val maxEdge = maxOf(decoded.width, decoded.height)
                    val bitmap = if (maxEdge > 1920) {
                        val ratio = 1920f / maxEdge
                        decoded.scale((decoded.width * ratio).toInt().coerceAtLeast(1), (decoded.height * ratio).toInt().coerceAtLeast(1)).also { if (it !== decoded) decoded.recycle() }
                    } else decoded
                    val fileName = "wallpaper_${UUID.randomUUID().toString().replace("-", "")}.webp"
                    val destination = File(profileWallpaperDirectory(id), fileName)
                    try {
                        FileOutputStream(destination).use { output ->
                            val webpFormat = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
                                else Bitmap.CompressFormat.valueOf("WEBP")
                            check(bitmap.compress(webpFormat, 86, output)) { "Could not save this photo" }
                            output.flush()
                        }
                        require(destination.length() in 1..(8L * 1024L * 1024L)) { "The compressed photo is too large" }
                    } catch (error: Throwable) {
                        destination.delete()
                        throw error
                    } finally {
                        bitmap.recycle()
                    }
                    fileName
                } finally {
                    source.delete()
                }
            }
            mainHandler.post {
                if (isFinishing || isDestroyed || profileId != id) return@post
                result.onSuccess { fileName ->
                    updateProfile { copy(homeWallpaper = "custom:$fileName") }
                    Toast.makeText(this, "Wallpaper applied", Toast.LENGTH_SHORT).show()
                    buildScreen()
                    showWallpaperPicker()
                }.onFailure { error ->
                    val message = error.message?.takeIf { it.isNotBlank() }
                        ?: "Choose a JPG, PNG or WebP image from Gallery or Files"
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun copyPhotoStream(input: java.io.InputStream, output: java.io.OutputStream) {
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= 32L * 1024L * 1024L) { "Photo file is too large" }
            output.write(buffer, 0, count)
        }
    }

    private fun showWallpaperPicker() {
        val current = if (isProfileMode) profileOptions.homeWallpaper
            else AppPrefs.string(this, "home_wallpaper", "")
        val builtIns = if (isProfileMode) {
            listOf(WallpaperItem("", "App default"), WallpaperItem("plain", "Plain")) + wallpapers
        } else listOf(WallpaperItem("", "Plain")) + wallpapers
        val uploaded = if (isProfileMode) {
            profileWallpaperDirectory().listFiles()?.filter { file ->
                file.isFile && file.extension.equals("webp", true) && file.name.matches(Regex("wallpaper_[A-Za-z0-9_-]+\\.webp"))
            }?.sortedByDescending { it.lastModified() }?.map { file ->
                WallpaperItem("custom:${file.name}", file.nameWithoutExtension.removePrefix("wallpaper_").take(8).let { "Uploaded · $it" })
            }.orEmpty()
        } else emptyList()
        val items = builtIns + uploaded
        val grid = GridView(this).apply {
            numColumns = 3
            horizontalSpacing = dp(8); verticalSpacing = dp(8)
            columnWidth = dp(100); stretchMode = GridView.STRETCH_COLUMN_WIDTH
            setPadding(dp(12), dp(12), dp(12), dp(12))
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        grid.adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                val item = items[position]
                val frame = (convertView as? FrameLayout) ?: FrameLayout(this@SettingsActivity).apply {
                    layoutParams = FrameLayout.LayoutParams(-1, dp(132))
                    background = UiKit.shape(palette.elevated, 15f, palette.outline, context = this@SettingsActivity)
                    clipToOutline = true
                    addView(ImageView(this@SettingsActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; tag = "wall" }, FrameLayout.LayoutParams(-1, -1))
                    addView(View(this@SettingsActivity).apply { setBackgroundColor(0x55000000); tag = "shade" }, FrameLayout.LayoutParams(-1, -1))
                    addView(ImageView(this@SettingsActivity).apply {
                        tag = "wall_icon"
                        setImageResource(R.drawable.ic_wallpaper)
                        imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                        alpha = 0.9f
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(27) })
                    addView(TextView(this@SettingsActivity).apply {
                        tag = "label"; setTextColor(Color.WHITE); textSize = 11f; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                        setPadding(dp(4), 0, dp(4), dp(9)); maxLines = 2
                    }, FrameLayout.LayoutParams(-1, -1))
                }
                val image = frame.findViewWithTag<ImageView>("wall")
                val gradient = MilaWallpapers.find(item.id)
                if (gradient != null) {
                    image.setImageBitmap(null)
                    image.background = android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                        intArrayOf(gradient.start.toColorInt(), gradient.middle.toColorInt(), gradient.end.toColorInt())
                    )
                } else if (item.id.isNotBlank()) {
                    image.background = null
                    image.setImageBitmap(loadWallpaperThumb(item.id))
                } else {
                    image.setImageDrawable(null)
                    image.background = null
                    image.setBackgroundColor(palette.field)
                }
                frame.findViewWithTag<ImageView>("wall_icon")?.setImageResource(
                    IconCatalog.Appearance.wallpaperIcon(item.id)
                )
                frame.findViewWithTag<TextView>("label").text = if (item.id == current) "✓  ${item.title}" else item.title
                frame.foreground = if (item.id == current) UiKit.shape(Color.TRANSPARENT, 15f, palette.accent, 2, this@SettingsActivity) else null
                return frame
            }
        }
        var wallpaperPopup: android.widget.PopupWindow? = null
        val panel = selectionPanel("Home wallpaper") { wallpaperPopup?.dismiss() }
        if (isProfileMode) {
            val upload = TextView(this).apply {
                text = getString(R.string.upload_wallpaper)
                textSize = 13f
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(palette.accent)
                background = UiKit.shape(palette.accentSoft, 15f, null, context = this@SettingsActivity)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                UiKit.quiet(this)
                setOnClickListener {
                    wallpaperPopup?.dismiss()
                    chooseProfileWallpaper()
                }
            }
            panel.addView(upload, LinearLayout.LayoutParams(-1, dp(46)).apply {
                leftMargin = dp(12); rightMargin = dp(12); topMargin = dp(10)
            })
        }
        panel.addView(grid, LinearLayout.LayoutParams(-1, dp(if (isProfileMode) 350 else 330)))
        grid.setOnItemClickListener { _, _, position, _ ->
            val item = items[position]
            if (isProfileMode) updateProfile { copy(homeWallpaper = item.id) }
            else AppPrefs.putString(this, "home_wallpaper", item.id)
            wallpaperPopup?.dismiss()
            buildScreen()
        }
        wallpaperPopup = showSelectionPopup(panel, selectionAnchor ?: root, widthDp = 348, maxHeightDp = 540)
    }

    private fun loadWallpaperThumb(id: String): Bitmap? = runCatching {
        val options = BitmapFactory.Options().apply { inSampleSize = 4; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        if (id.startsWith("custom:")) {
            val file = profileWallpaperFile(id.removePrefix("custom:")) ?: return@runCatching null
            if (!file.isFile) return@runCatching null
            BitmapFactory.decodeFile(file.absolutePath, options)
        } else {
            val shippedId = id.takeIf { it.matches(Regex("wp_[0-9]{2}")) } ?: return@runCatching null
            assets.open("wallpapers/$shippedId.webp").use { BitmapFactory.decodeStream(it, null, options) }
        }
    }.getOrNull()

    private fun wallpaperName(id: String): String = when {
        id.isBlank() || id == "plain" -> "Plain"
        id.startsWith("custom:") -> "Uploaded photo"
        else -> wallpapers.firstOrNull { it.id == id }?.title ?: "Custom"
    }
    private fun wallpaperLabel(): String = AppPrefs.string(this, "home_wallpaper", "").let { id -> if (id.isBlank()) "Plain" else wallpaperName(id) }

    private fun chooseToolbarLayout() {
        val labels = arrayOf("Top bar", "Button bar", "Split bar")
        val values = arrayOf("top", "buttons", "split")
        val current = AppPrefs.string(this, "toolbar_layout", "top")
        showChoices("Toolbar position", labels, values.indexOf(current).coerceAtLeast(0)) { index ->
            AppPrefs.putString(this, "toolbar_layout", values[index])
            buildScreen()
        }
    }


    private fun chooseTheme() {
        val labels = arrayOf("System", "Light", "Dark", "AMOLED")
        val values = arrayOf("system", "light", "dark", "amoled")
        showChoices("Theme", labels, values.indexOf(AppPrefs.string(this, "theme", "system")).coerceAtLeast(0)) { index ->
            AppPrefs.putString(this, "theme", values[index]); recreate()
        }
    }


    private fun chooseAccent() {
        val selected = AppPrefs.int(this, "accent", 0).coerceIn(Palette.ACCENT_NAMES.indices)
        val anchor = selectionAnchor ?: root
        UiKit.showColorPalette(this, anchor, palette, selected, title = "Accent colour") { index ->
            AppPrefs.putInt(this, "accent", index)
            AppPrefs.putString(this, "accent_hex", "")
            AppPrefs.putBool(this, "dynamic_color", false)
            palette = Palette.from(this, profileAccentIndex())
            UiKit.applyAccentTheme(this, profileAccentIndex())
            UiKit.applyWindow(window, palette)
            buildScreen()
        }
    }

    private fun chooseTintStrength() {
        val labels = Palette.INTENSITY_LEVEL_NAMES
        showChoices("Tint strength", labels, Palette.tintIndex(this)) { index ->
            AppPrefs.putInt(this, "accent_intensity_v3", index.coerceIn(labels.indices))
            palette = Palette.from(this, profileAccentIndex())
            UiKit.applyAccentTheme(this, profileAccentIndex())
            UiKit.applyWindow(window, palette)
            buildScreen()
        }
    }


    private fun chooseWarmBackgroundTabs() {
        val values = (0..5).toList()
        val labels = arrayOf("Off", "1 tab", "2 tabs", "3 tabs", "4 tabs", "5 tabs")
        val selected = AppPrefs.int(this, "warm_background_tabs", 5).coerceIn(values.indices)
        showChoices("Active background tabs", labels, selected) { index ->
            AppPrefs.putInt(this, "warm_background_tabs", values[index])
            buildScreen()
        }
    }

    private fun chooseDensity() = showChoices("Layout density", arrayOf("Compact", "Comfortable", "Spacious"), AppPrefs.int(this, "density", 1)) { index ->
        AppPrefs.putInt(this, "density", index); recreate()
    }

    private fun chooseAppTextScale() {
        val values = intArrayOf(85, 90, 95, 100, 105, 110, 115, 120, 130, 140)
        showChoices("App text size", values.map { "$it%" }.toTypedArray(), values.indexOf(AppPrefs.int(this, "app_text_scale", 100)).coerceAtLeast(0)) { index ->
            AppPrefs.putInt(this, "app_text_scale", values[index]); recreate()
        }
    }


    private fun chooseMorePosition() {
        val labels = arrayOf("Top bar", "Bottom bar")
        val values = arrayOf("top", "bottom")
        showChoices("More button position", labels, values.indexOf(AppPrefs.string(this, "more_position", "top")).coerceAtLeast(0)) { index ->
            AppPrefs.putString(this, "more_position", values[index]); buildScreen()
        }
    }


    private data class MoreToolOption(val key: String, val label: String)

    private val toolbarButtonOptions = listOf(
        MoreToolOption("back", "Back"),
        MoreToolOption("forward", "Forward"),
        MoreToolOption("tabs", "Tabs"),
        MoreToolOption("home", "Home"),
        MoreToolOption("new_tab", "New tab")
    )

    private fun toolbarButtonsLabel(): String = "${toolbarButtonOptions.count { AppPrefs.bool(this, "toolbar_button_${it.key}", true) }} of ${toolbarButtonOptions.size} shown"

    private fun chooseToolbarButtons() {
        val initial = BooleanArray(toolbarButtonOptions.size) { index ->
            AppPrefs.bool(this, "toolbar_button_${toolbarButtonOptions[index].key}", true)
        }
        showMultiSelectPopup("Toolbar buttons", toolbarButtonOptions.map { it.label }, initial) { checked ->
            toolbarButtonOptions.forEachIndexed { index, option ->
                AppPrefs.putBool(this, "toolbar_button_${option.key}", checked[index])
            }
            buildScreen()
        }
    }

    private val moreToolOptions = listOf(
        MoreToolOption("new_tab", "New tab"),
        MoreToolOption("bookmarks", "Bookmarks"),
        MoreToolOption("history", "Recent visits"),
        MoreToolOption("downloads", "Downloads"),
        MoreToolOption("offline_pages", "Offline pages"),
        MoreToolOption("find_in_page", "Find in page"),
        MoreToolOption("reader_mode", "Reader mode"),
        MoreToolOption("translate_page", "Translate page"),
        MoreToolOption("save_offline", "Save page offline"),
        MoreToolOption("import_export", "Import / export bookmarks"),
        MoreToolOption("open_external", "Open in another app"),
        MoreToolOption("desktop_site", "Desktop / mobile site"),
        MoreToolOption("zoom_in", "Zoom in"),
        MoreToolOption("zoom_out", "Zoom out"),
        MoreToolOption("reset_zoom", "Reset zoom"),
        MoreToolOption("print_page", "Print page"),
        MoreToolOption("scripts", "Scripts"),
        MoreToolOption("quick_settings", "Quick settings"),
        MoreToolOption("profile_settings", "Settings"),
        MoreToolOption("switch_profile", "Switch profile")
    )

    private fun moreToolsLabel(): String {
        val selected = moreToolOptions.count { AppPrefs.bool(this, "more_tool_${it.key}", true) }
        return "$selected of ${moreToolOptions.size} selected"
    }

    private fun chooseBrowserMenuTools() {
        val initial = BooleanArray(moreToolOptions.size) { index ->
            AppPrefs.bool(this, "more_tool_${moreToolOptions[index].key}", true)
        }
        showMultiSelectPopup("Choose More tools", moreToolOptions.map { it.label }, initial) { checked ->
            moreToolOptions.forEachIndexed { index, option ->
                AppPrefs.putBool(this, "more_tool_${option.key}", checked[index])
            }
            buildScreen()
        }
    }

    private fun showMultiSelectPopup(
        title: String,
        labels: List<String>,
        initial: BooleanArray,
        onApply: (BooleanArray) -> Unit
    ) {
        if (labels.isEmpty()) return
        val checked = initial.copyOf()
        val width = dp(304).coerceAtMost(resources.displayMetrics.widthPixels - dp(28))
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(8), dp(9), dp(9))
            background = UiKit.shape(palette.elevated, 22f, palette.outline, context = this@SettingsActivity)
            clipToOutline = true
        }
        panel.addView(UiKit.text(this, title, 14f, palette.text, true).apply {
            setPadding(dp(11), dp(7), dp(11), dp(10))
        })
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rowViews = ArrayList<LinearLayout>(labels.size)
        val checkViews = ArrayList<ImageView>(labels.size)
        labels.forEachIndexed { index, label ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(44)
                setPadding(dp(11), dp(5), dp(10), dp(5))
                isClickable = true
                isFocusable = true
                UiKit.quiet(this)
            }
            val optionIcon = ImageView(this).apply {
                setImageResource(selectionIconFor(title, index, label))
                imageTintList = android.content.res.ColorStateList.valueOf(palette.muted)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            row.addView(optionIcon, LinearLayout.LayoutParams(dp(19), dp(19)).apply { rightMargin = dp(11) })
            row.addView(UiKit.text(this, label, 13f, palette.text, false), LinearLayout.LayoutParams(0, -2, 1f))
            val check = ImageView(this).apply {
                setImageResource(if (checked[index]) R.drawable.ic_check_circle else R.drawable.ic_radio_button_unchecked)
                imageTintList = android.content.res.ColorStateList.valueOf(if (checked[index]) palette.accent else palette.muted)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            row.addView(check, LinearLayout.LayoutParams(dp(21), dp(21)))
            row.setOnClickListener {
                checked[index] = !checked[index]
                check.setImageResource(if (checked[index]) R.drawable.ic_check_circle else R.drawable.ic_radio_button_unchecked)
                check.imageTintList = android.content.res.ColorStateList.valueOf(if (checked[index]) palette.accent else palette.muted)
                row.background = if (checked[index]) UiKit.accentGradient(this, palette, 13f, soft = true)
                    else UiKit.shape(Color.TRANSPARENT, 13f, null, context = this@SettingsActivity)
            }
            row.background = if (checked[index]) UiKit.accentGradient(this, palette, 13f, soft = true)
                else UiKit.shape(Color.TRANSPARENT, 13f, null, context = this@SettingsActivity)
            rows.addView(row, LinearLayout.LayoutParams(-1, dp(44)))
            rowViews += row
            checkViews += check
        }
        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(rows, ViewGroup.LayoutParams(-1, -2))
        }
        val maxListHeight = dp(390).coerceAtMost(resources.displayMetrics.heightPixels - dp(220))
        panel.addView(scroll, LinearLayout.LayoutParams(-1, maxListHeight.coerceAtLeast(dp(150))))
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(9), dp(2), 0)
        }
        fun actionButton(label: String, emphasized: Boolean, action: () -> Unit): TextView = UiKit.text(
            this, label, 12f, if (emphasized) Color.WHITE else palette.accent, true
        ).apply {
            gravity = Gravity.CENTER
            minHeight = dp(40)
            background = if (emphasized) UiKit.accentGradient(this@SettingsActivity, palette, 13f)
                else UiKit.shape(palette.accentSoft, 13f, null, context = this@SettingsActivity)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            UiKit.quiet(this)
            setOnClickListener { action() }
        }
        val selectAll = actionButton("All", false) {
            checked.fill(true)
            labels.indices.forEach { index ->
                checkViews[index].setImageResource(R.drawable.ic_check_circle)
                checkViews[index].imageTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                rowViews[index].background = UiKit.accentGradient(this, palette, 13f, soft = true)
            }
        }
        val clear = actionButton("None", false) {
            checked.fill(false)
            labels.indices.forEach { index ->
                checkViews[index].setImageResource(R.drawable.ic_radio_button_unchecked)
                checkViews[index].imageTintList = android.content.res.ColorStateList.valueOf(palette.muted)
                rowViews[index].background = UiKit.shape(Color.TRANSPARENT, 13f, null, context = this@SettingsActivity)
            }
        }
        lateinit var popup: android.widget.PopupWindow
        val cancel = actionButton("Cancel", false) { popup.dismiss() }
        val apply = actionButton("Apply", true) { popup.dismiss(); onApply(checked.copyOf()) }
        actions.addView(selectAll, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5) })
        actions.addView(clear, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5) })
        actions.addView(cancel, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5) })
        actions.addView(apply, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(actions, LinearLayout.LayoutParams(-1, -2))
        popup = android.widget.PopupWindow(panel, width, -2, true).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            isOutsideTouchable = true
            isClippingEnabled = true
            elevation = dp(16).toFloat()
        }
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(resources.displayMetrics.heightPixels - dp(72), View.MeasureSpec.AT_MOST)
        )
        popup.height = panel.measuredHeight
        val anchor = selectionAnchor ?: root
        val frame = android.graphics.Rect()
        anchor.getWindowVisibleDisplayFrame(frame)
        val top = frame.top + (frame.height() - popup.height) / 2
        val left = frame.left + (frame.width() - width) / 2
        val rootPosition = IntArray(2)
        anchor.rootView.getLocationOnScreen(rootPosition)
        popup.showAtLocation(anchor.rootView, Gravity.TOP or Gravity.START, left - rootPosition[0], top - rootPosition[1])
    }

    private fun chooseMoreTrigger() {
        val labels = arrayOf("Tap", "Long press", "Tap + long press")
        val values = arrayOf("tap", "long_press", "both")
        val legacyDefault = if (AppPrefs.bool(this, "more_long_press", false)) "both" else "tap"
        showChoices("More button behaviour", labels, values.indexOf(AppPrefs.string(this, "more_trigger", legacyDefault)).coerceAtLeast(0)) { index ->
            AppPrefs.putString(this, "more_trigger", values[index])
            AppPrefs.putBool(this, "more_long_press", values[index] == "both")
            buildScreen()
        }
    }

    private fun chooseProfileLongPress() {
        val labels = arrayOf("Show profile actions", "Open profile", "Disabled")
        val values = arrayOf("menu", "open", "off")
        showChoices("Profile long-press", labels, values.indexOf(AppPrefs.string(this, "profile_long_press_action", "menu")).coerceAtLeast(0)) { index ->
            AppPrefs.putString(this, "profile_long_press_action", values[index])
            buildScreen()
        }
    }

    private fun chooseLinkLongPress() {
        val labels = arrayOf("Show link actions", "Open in new tab", "Open in background", "Copy link", "Share link", "Disabled")
        val values = arrayOf("menu", "open_tab", "open_background", "copy", "share", "off")
        showChoices("Link long-press", labels, values.indexOf(AppPrefs.string(this, "link_long_press_action", "menu")).coerceAtLeast(0)) { index ->
            AppPrefs.putString(this, "link_long_press_action", values[index])
            buildScreen()
        }
    }

    private fun chooseGlobalSearch() {
        val labels = arrayOf("Google", "DuckDuckGo", "Brave", "Bing", "Startpage", "Qwant", "Ecosia", "Custom")
        val values = arrayOf("google", "duckduckgo", "brave", "bing", "startpage", "qwant", "ecosia", "custom")
        showChoices("Search engine", labels, values.indexOf(AppPrefs.string(this, "search_engine", "google")).coerceAtLeast(0)) { index ->
            if (values[index] == "custom") editGlobalSearchUrl()
            else { AppPrefs.putString(this, "search_engine", values[index]); buildScreen() }
        }
    }

    private fun chooseProfileSearch() {
        val labels = arrayOf("Use app default", "Google", "DuckDuckGo", "Brave", "Bing", "Startpage", "Qwant", "Ecosia", "Custom")
        val values = arrayOf("", "google", "duckduckgo", "brave", "bing", "startpage", "qwant", "ecosia", "custom")
        val selected = values.indexOf(profileOptions.searchEngine).coerceAtLeast(0)
        showChoices("Search engine", labels, selected) { index ->
            if (values[index] == "custom") editProfileSearchUrl()
            else { updateProfile { copy(searchEngine = values[index]) }; buildScreen() }
        }
    }

    private fun editGlobalSearchUrl() = editTextDialog("Custom search URL", AppPrefs.string(this, "custom_search_url", ""), "https://example.com/search?q=%s") { value ->
        if (value.isNotBlank() && value.contains("%s")) {
            AppPrefs.putString(this, "custom_search_url", value.trim())
            AppPrefs.putString(this, "search_engine", "custom")
            buildScreen()
        } else Toast.makeText(this, "Enter a search URL containing %s", Toast.LENGTH_SHORT).show()
    }

    private fun editProfileSearchUrl() = editTextDialog("Custom search URL", profileOptions.customSearchUrl, "https://example.com/search?q=%s") { value ->
        if (value.isNotBlank() && value.contains("%s")) {
            updateProfile { copy(searchEngine = "custom", customSearchUrl = value.trim()) }
            buildScreen()
        } else Toast.makeText(this, "Enter a search URL containing %s", Toast.LENGTH_SHORT).show()
    }

    private fun chooseGlobalUserAgent() {
        val current = AppPrefs.string(this, "default_user_agent", "android_chrome")
        val labels = (UserAgentCatalog.presets.map { it.label } + "Custom user agent").toTypedArray()
        val selected = UserAgentCatalog.presets.indexOfFirst { it.id == current }.let { if (it >= 0) it else UserAgentCatalog.presets.size }
        showSingleColumnChoices("User agent", labels, selected) { index ->
            if (index == UserAgentCatalog.presets.size) {
                editTextDialog("Custom user agent", AppPrefs.string(this, "default_custom_user_agent", ""), "Paste a user-agent string") { value ->
                    if (value.isBlank()) Toast.makeText(this, "Enter a user-agent string", Toast.LENGTH_SHORT).show()
                    else {
                        AppPrefs.putString(this, "default_custom_user_agent", value.take(512))
                        AppPrefs.putString(this, "default_user_agent", "custom")
                        buildScreen()
                    }
                }
            } else {
                AppPrefs.putString(this, "default_custom_user_agent", "")
                AppPrefs.putString(this, "default_user_agent", UserAgentCatalog.presets[index].id)
                buildScreen()
            }
        }
    }

    private fun chooseProfileUserAgent() {
        val current = profileOptions.userAgentPreset
        val labels = (UserAgentCatalog.presets.map { it.label } + "Custom user agent").toTypedArray()
        val selected = UserAgentCatalog.presets.indexOfFirst { it.id == current }.let { if (it >= 0) it else UserAgentCatalog.presets.size }
        showSingleColumnChoices("User agent", labels, selected) { index ->
            if (index == UserAgentCatalog.presets.size) {
                editTextDialog("Custom user agent", profileOptions.customUserAgent, "Paste a user-agent string") { value ->
                    if (value.isBlank()) Toast.makeText(this, "Enter a user-agent string", Toast.LENGTH_SHORT).show()
                    else {
                        updateProfile { copy(userAgentPreset = "custom", customUserAgent = value.take(512), desktopMode = false) }
                        buildScreen()
                    }
                }
            } else {
                val preset = UserAgentCatalog.presets[index]
                updateProfile { copy(userAgentPreset = preset.id, customUserAgent = "", desktopMode = preset.desktop) }
                buildScreen()
            }
        }
    }

    private fun editBlockedHosts() {
        val input = EditText(this).apply {
            setText(profileOptions.blockedHosts)
            hint = "ads.example.com\ntracker.example.net"
            minLines = 4; maxLines = 8; gravity = Gravity.TOP
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            styleInput(this)
        }
        AlertDialog.Builder(this).setTitle("Blocked domains").setView(input)
            .setMessage("One domain per line, or separate domains with commas. Works when Tracking protection is on.")
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                updateProfile { copy(blockedHosts = input.text.toString().trim().take(12000)) }
                buildScreen()
            }.create().also(::show)
    }

    private fun editCustomCss() {
        val input = EditText(this).apply {
            setText(profileOptions.customCss)
            hint = "body { font-size: 17px; }"
            minLines = 5; maxLines = 12; gravity = Gravity.TOP
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            styleInput(this)
        }
        AlertDialog.Builder(this).setTitle("Custom CSS").setView(input)
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                updateProfile { copy(customCss = input.text.toString().take(12000)) }
                buildScreen()
            }.setNeutralButton("Clear", null).create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.window?.setWindowAnimations(0)
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        updateProfile { copy(customCss = "") }; dialog.dismiss(); buildScreen()
                    }
                }
                dialog.show(); dialog.window?.setWindowAnimations(0)
            }
    }

    private fun chooseDefaultTextZoom() {
        val values = intArrayOf(75, 80, 85, 90, 95, 100, 105, 110, 115, 120, 125, 130, 140, 150)
        showChoices("Default text zoom", values.map { "$it%" }.toTypedArray(), values.indexOf(AppPrefs.int(this, "default_text_zoom", 100)).coerceAtLeast(0)) { index ->
            AppPrefs.putInt(this, "default_text_zoom", values[index]); buildScreen()
        }
    }

    private fun chooseDefaultFontFamily() {
        val labels = BrowserFontCatalog.presets.map { it.label }.toTypedArray()
        val selected = BrowserFontCatalog.presets.indexOfFirst {
            it.id == AppPrefs.string(this, "default_font_family", "system")
        }.coerceAtLeast(0)
        showSingleColumnChoices("Default font family", labels, selected) { index ->
            AppPrefs.putString(this, "default_font_family", BrowserFontCatalog.presets[index].id)
            buildScreen()
        }
    }

    private fun chooseTranslationLanguage(targetProfileId: String?) {
        val current = targetProfileId?.let { profileOptions.translationLanguage }
            ?: AppPrefs.string(this, "translation_language", "en")
        val labels = LanguageCatalog.languages.map { it.label }.toTypedArray()
        val selected = LanguageCatalog.languages.indexOfFirst { it.code == current }.coerceAtLeast(0)
        showSingleColumnChoices("Translate pages to", labels, selected) { index ->
            val code = LanguageCatalog.languages[index].code
            if (targetProfileId == null) AppPrefs.putString(this, "translation_language", code)
            else updateProfile { copy(translationLanguage = code) }
            buildScreen()
        }
    }

    private fun chooseDownloadSubfolder() {
        val input = EditText(this).apply {
            hint = "For example: Mila Browse"
            setText(AppPrefs.string(this@SettingsActivity, "download_subfolder", ""))
            setSingleLine(true)
            styleInput(this)
        }
        AlertDialog.Builder(this).setTitle("Download folder")
            .setMessage("Saved under the public Downloads folder. Use a folder name, or up to two nested folder names.")
            .setView(input).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                val cleaned = input.text.toString().trim().split('/').filter { it.isNotBlank() && it != "." && it != ".." }
                    .map { it.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().take(32) }
                    .filter { it.isNotBlank() }.take(2).joinToString("/")
                AppPrefs.putString(this, "download_subfolder", cleaned)
                buildScreen()
            }.create().also(::show)
    }

    private fun chooseProfileFontFamily() {
        val labels = BrowserFontCatalog.presets.map { it.label }.toTypedArray()
        val selected = BrowserFontCatalog.presets.indexOfFirst { it.id == profileOptions.fontFamilyPreset }.coerceAtLeast(0)
        showSingleColumnChoices("Font family", labels, selected) { index ->
            updateProfile { copy(fontFamilyPreset = BrowserFontCatalog.presets[index].id) }
            buildScreen()
        }
    }

    private fun chooseTextZoom() {
        val values = intArrayOf(75, 80, 85, 90, 95, 100, 105, 110, 115, 120, 125, 130, 140, 150, 175, 200)
        showChoices("Text zoom", values.map { "$it%" }.toTypedArray(), values.indexOf(profileOptions.textZoom).coerceAtLeast(0)) { index ->
            updateProfile { copy(textZoom = values[index]) }
            buildScreen()
        }
    }

    private fun editTextDialog(title: String, current: String, hintText: String, onSave: (String) -> Unit) {
        val input = EditText(this).apply {
            setSingleLine(true); hint = hintText; setText(current)
            setSelection(text.length); styleInput(this)
        }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(input)
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ -> onSave(input.text.toString().trim()) }.create()
        show(dialog)
    }

    private fun showSingleColumnChoices(title: String, labels: Array<String>, selected: Int, onSelect: (Int) -> Unit) {
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(8)) }
        labels.forEachIndexed { index, label ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = if (index == selected) UiKit.shape(palette.accentSoft, 14f, palette.accent, context = this@SettingsActivity)
                    else UiKit.shape(palette.surface, 14f, palette.outline, context = this@SettingsActivity)
                addView(ImageView(this@SettingsActivity).apply {
                    setImageResource(selectionIconFor(title, index, label))
                    imageTintList = android.content.res.ColorStateList.valueOf(if (index == selected) palette.accent else palette.muted)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(11) })
                addView(UiKit.text(this@SettingsActivity, label, 13f, if (index == selected) palette.accent else palette.text, index == selected).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (index == selected) addView(ImageView(this@SettingsActivity).apply {
                    setImageResource(R.drawable.ic_check)
                    imageTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, LinearLayout.LayoutParams(dp(19), dp(19)).apply { leftMargin = dp(8) })
                UiKit.quiet(this)
            }
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER; addView(list) }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton("Close", null).create()
        for (index in 0 until list.childCount) {
            list.getChildAt(index).setOnClickListener { dialog.dismiss(); onSelect(index) }
        }
        show(dialog)
    }

    private fun selectionIconFor(title: String, index: Int, label: String): Int =
        IconCatalog.forChoice(title, index, label)

    private fun showChoices(title: String, labels: Array<String>, selected: Int, onSelect: (Int) -> Unit) {
        if (labels.isEmpty()) return
        val anchor = selectionAnchor ?: root
        val items = labels.mapIndexed { index, label ->
            UiKit.FloatingMenuItem(
                title = label,
                icon = selectionIconFor(title, index, label),
                action = { onSelect(index) },
                checked = index == selected
            )
        }
        UiKit.showFloatingMenu(
            this,
            anchor,
            palette,
            items,
            widthDp = 258,
            maxHeightDp = 460,
            heading = title
        )
    }

    private fun show(dialog: AlertDialog) {
        dialog.setOnShowListener {
            dialog.window?.apply {
                setWindowAnimations(0)
                setBackgroundDrawable(UiKit.shape(palette.surface, 24f, null, context = this@SettingsActivity))
                setLayout((resources.displayMetrics.widthPixels - dp(28)).coerceAtMost(dp(460)), -2)
            }
            dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(palette.muted)
            listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL).forEach { which ->
                dialog.getButton(which)?.setTextColor(palette.accent)
            }
        }
        dialog.show()
        dialog.window?.setWindowAnimations(0)
    }

    private fun styleInput(input: EditText) {
        input.textSize = 15f
        input.setTextColor(palette.text)
        input.setHintTextColor(palette.muted)
        input.setPadding(dp(15), dp(12), dp(15), dp(12))
        input.background = UiKit.inputBackground(this, palette, 14f)
        input.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.TRANSPARENT)
    }

    private fun chooseTabStyle() {
        val labels = arrayOf("Comfortable", "Compact")
        val values = arrayOf("comfortable", "compact")
        showChoices("Tab list", labels, values.indexOf(AppPrefs.string(this, "tab_style", "comfortable")).coerceAtLeast(0)) { index ->
            AppPrefs.putString(this, "tab_style", values[index])
            buildScreen()
        }
    }


    private fun setGlobal(key: String, value: Boolean) {
        AppPrefs.putBool(this, key, value)
    }

    private fun confirmClearBrowserCache() {
        AlertDialog.Builder(this).setTitle("Clear browser cache?")
            .setMessage("This removes temporary website files for every profile. It does not remove cookies or sign you out.")
            .setNegativeButton("Cancel", null).setPositiveButton("Clear cache") { _, _ ->
                (application as MilaApplication).clearBrowserCache(this) { cleared ->
                    Toast.makeText(this, if (cleared) "Browser cache cleared" else "Could not clear browser cache", Toast.LENGTH_SHORT).show()
                }
            }.create().also(::show)
    }

    private fun confirmClearAll() {
        AlertDialog.Builder(this).setTitle("Clear all browsing data?")
            .setMessage("This removes website data and signs out in every profile. Your profile names and appearance stay.")
            .setNegativeButton("Cancel", null).setPositiveButton("Clear") { _, _ ->
                val app = application as MilaApplication
                val profiles = Profiles.all(this)
                if (profiles.isEmpty()) Toast.makeText(this, "No profile data to clear", Toast.LENGTH_SHORT).show()
                else {
                    val remaining = java.util.concurrent.atomic.AtomicInteger(profiles.size)
                    profiles.forEach { profile ->
                        app.clearProfileData(profile.id) {
                            if (remaining.decrementAndGet() == 0) runOnUiThread {
                                Toast.makeText(this, "Browsing data cleared", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }.create().also(::show)
    }

    private fun confirmClearProfile() {
        val id = profileId ?: return
        AlertDialog.Builder(this).setTitle("Clear this profile?")
            .setMessage("This removes this profile's website data and signs it out. Other profiles stay untouched.")
            .setNegativeButton("Cancel", null).setPositiveButton("Clear") { _, _ ->
                (application as MilaApplication).clearProfileData(id) {
                    runOnUiThread { Toast.makeText(this, "Profile data cleared", Toast.LENGTH_SHORT).show(); finish() }
                }
            }.create().also(::show)
    }

    private fun confirmResetProfile() {
        AlertDialog.Builder(this).setTitle("Reset settings?")
            .setNegativeButton("Cancel", null).setPositiveButton("Reset") { _, _ ->
                Profiles.resetOptions(this, profileId ?: return@setPositiveButton)
                profileOptions = Profiles.options(this, profileId!!)
                buildScreen()
            }.create().also(::show)
    }

    private fun confirmResetSettings() {
        AlertDialog.Builder(this).setTitle("Reset settings?")
            .setNegativeButton("Cancel", null).setPositiveButton("Reset") { _, _ ->
                listOf("theme", "accent_hex", "search_engine", "custom_search_url").forEach { AppPrefs.putString(this, it, "") }
                AppPrefs.putString(this, "home_wallpaper", "")
                AppPrefs.putString(this, "toolbar_layout", "top")
                AppPrefs.putString(this, "more_position", "top")
                toolbarButtonOptions.forEach { AppPrefs.putBool(this, "toolbar_button_${it.key}", true) }
                listOf("accent", "density", "app_text_scale", "default_text_zoom").forEach { key -> AppPrefs.putInt(this, key, when (key) { "app_text_scale", "default_text_zoom" -> 100; "density" -> 1; else -> 0 }) }
                AppPrefs.putString(this, "default_cache", "default")
                AppPrefs.putString(this, "default_font_family", "system")
                AppPrefs.putString(this, "translation_language", "en")
                AppPrefs.putString(this, "download_subfolder", "")
                AppPrefs.putBool(this, "system_autofill", true)
                AppPrefs.putBool(this, "default_desktop", false)
                AppPrefs.putBool(this, "restore_last_session", true)
                AppPrefs.putBool(this, "search_suggestions", true)
                AppPrefs.putInt(this, "warm_background_tabs", 5)
                AppPrefs.putBool(this, "accessibility_bold_text", false)
                AppPrefs.putBool(this, "accessibility_high_contrast", false)
                AppPrefs.putBool(this, "accessibility_large_targets", false)
                AppPrefs.putString(this, "default_user_agent", "android_chrome")
                AppPrefs.putString(this, "default_custom_user_agent", "")
                AppPrefs.putInt(this, "max_tabs", 5)
                AppPrefs.putBool(this, "dynamic_color", Build.VERSION.SDK_INT >= 31)
                AppPrefs.putBool(this, "keep_background_tabs", true)
                AppPrefs.putBool(this, "restore_tabs", true)
                AppPrefs.putBool(this, "open_links_background", false)
                listOf("default_js", "default_images", "default_cookies", "default_thirdparty", "default_safe", "default_popups", "default_autoplay", "default_trackers", "default_dark_pages", "default_zoom_controls").forEach { AppPrefs.putBool(this, it, keyDefault(it)) }
                recreate()
            }.create().also(::show)
    }

    private fun keyDefault(key: String) = when (key) {
        "default_js", "default_images", "default_cookies", "default_thirdparty", "default_safe", "default_zoom_controls" -> true
        else -> false
    }

    private fun normalizeAddress(value: String): String {
        val trimmed = value.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed == "about:blank") return trimmed
        return if (trimmed.contains("://")) trimmed else "https://$trimmed"
    }

    private fun searchLabel(value: String) = when (value) {
        "duckduckgo" -> "DuckDuckGo"; "brave" -> "Brave"; "bing" -> "Bing"; "startpage" -> "Startpage"
        "qwant" -> "Qwant"; "ecosia" -> "Ecosia"; "custom" -> "Custom"; else -> "Google"
    }
    private fun shortUrl(value: String): String = value.removePrefix("https://").removePrefix("http://").let { if (it.length > 28) it.take(25) + "…" else it }
    private fun toolbarLayoutLabel() = when (AppPrefs.string(this, "toolbar_layout", "top")) { "buttons" -> "Button bar"; "split" -> "Split bar"; else -> "Top bar" }
    private fun themeLabel() = when (AppPrefs.string(this, "theme", "system")) { "light" -> "Light"; "dark" -> "Dark"; "amoled" -> "AMOLED"; else -> "System" }
    private fun accentLabel() =
        Palette.ACCENT_NAMES[AppPrefs.int(this, "accent", 0).coerceIn(Palette.ACCENT_NAMES.indices)]

    private fun moreTriggerLabel(): String = when (AppPrefs.string(this, "more_trigger", if (AppPrefs.bool(this, "more_long_press", false)) "both" else "tap")) {
        "long_press" -> "Long press"
        "both" -> "Tap + long press"
        else -> "Tap"
    }

    private fun densityLabel() = arrayOf("Compact", "Comfortable", "Spacious")[AppPrefs.int(this, "density", 1).coerceIn(0, 2)]
    private fun profileLongPressLabel() = when (AppPrefs.string(this, "profile_long_press_action", "menu")) { "open" -> "Open profile"; "off" -> "Disabled"; else -> "Show actions" }
    private fun linkLongPressLabel() = when (AppPrefs.string(this, "link_long_press_action", "menu")) { "open_tab" -> "Open in new tab"; "open_background" -> "Open in background"; "copy" -> "Copy link"; "share" -> "Share link"; "off" -> "Disabled"; else -> "Show actions" }
    private fun dp(value: Int) = UiKit.dp(this, value)
}
