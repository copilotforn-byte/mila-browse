package com.milagrobrowser.app

import com.milagrobrowser.core.*

import androidx.core.graphics.scale
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import androidx.core.graphics.drawable.toDrawable
import android.app.Activity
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
class SettingsActivity : MilaActivity() {
    companion object {
        const val EXTRA_PROFILE_ID = "settings_profile_id"
        const val EXTRA_OPEN_WALLPAPERS = "open_wallpapers"
        private const val PROFILE_BACKUP_IMPORT_REQUEST = 9324
        private const val PROFILE_BACKUP_EXPORT_REQUEST = 9325
        private const val PROFILE_BACKUP_REPLACE_IMPORT_REQUEST = 9326
        private const val GLOBAL_WALLPAPER_IMPORT_REQUEST = 9327
    }

    private lateinit var root: LinearLayout
    private lateinit var palette: Palette
    private lateinit var categoryStrip: LinearLayout
    private var categoryScroller: android.widget.HorizontalScrollView? = null
    private var categoryRailScroll: ScrollView? = null
    private var expandedSettingsLayout = false
    private lateinit var contentHost: LinearLayout
    private lateinit var settingsScroll: ScrollView
    private lateinit var settingsHeaderTitle: TextView
    private val categoryViews = linkedMapOf<String, LinearLayout>()
    private var profileId: String? = null
    private var profileOptions = BrowserOptions()
    private var selectedCategory = "Customizations"
    private var lastRenderedCategory: String? = null
    private val wallpaperExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, "MilaWallpaperImport").apply { isDaemon = true } }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val profileWallpaperRequest = 9323
    private var selectionAnchor: View? = null

    private val isProfileMode get() = !profileId.isNullOrBlank()
    private fun profileAccentIndex(): Int? = profileId?.let { id ->
        Profiles.all(this).firstOrNull { it.id == id }?.colorIndex
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Palette.migrateLegacySystemAccentIndex(this)
        val requestedProfileId = intent.getStringExtra(EXTRA_PROFILE_ID)?.takeIf { it.isNotBlank() }
        val launchAccent = requestedProfileId?.let { id -> Profiles.all(this).firstOrNull { it.id == id }?.colorIndex }
        setTheme(if (Palette.isDarkMode(this)) R.style.AppTheme_Internal_Dark else R.style.AppTheme_Internal_Light)
        UiKit.applyAccentTheme(this, launchAccent)
        super.onCreate(savedInstanceState)
        setBackHandler(::navigateBack, dismissImeFirst = false)
        profileId = intent.getStringExtra(EXTRA_PROFILE_ID)?.takeIf { it.isNotBlank() }
        if (isProfileMode) {
            profileOptions = BrowserSettingsEngine.readProfile(this, profileId!!)
            selectedCategory = "Profile"
        }
        palette = Palette.from(this, launchAccent, profileOptions.gradientPreset.takeIf { isProfileMode }, profileOptions.tintStrengthIndex.takeIf { isProfileMode })
        UiKit.applyWindow(window, palette)
        buildScreen()
        if (intent.getBooleanExtra(EXTRA_OPEN_WALLPAPERS, false)) root.post { showWallpaperPicker() }
    }

    override fun onResume() {
        super.onResume()
        val fresh = Palette.from(this, profileAccentIndex(), profileOptions.gradientPreset.takeIf { isProfileMode }, profileOptions.tintStrengthIndex.takeIf { isProfileMode })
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
        UiKit.applyActivityTransition(this)
    }

    private fun categoryIcon(category: String): Int = when (category) {
        "Profile" -> R.drawable.ic_person
        "Page", "Browsing" -> R.drawable.ic_language
        "Appearance", "Customizations" -> R.drawable.ic_palette
        "Content & tools" -> R.drawable.ic_extension
        "Privacy & safety" -> R.drawable.ic_shield
        "Accessibility" -> R.drawable.ic_touch
        "Performance" -> R.drawable.ic_tune
        "Data & safety" -> R.drawable.ic_verified_user
        else -> R.drawable.ic_settings
    }

    private fun categories(): List<String> = MilaSettingsPolicy.categories(isProfileMode)

    private fun buildScreen() {
        if (selectedCategory !in categories()) selectedCategory = categories().first()
        if (!::root.isInitialized) {
            expandedSettingsLayout = MilaSettingsPolicy.useNavigationRail(resources.configuration.screenWidthDp)
            root = UiKit.screenColumn(
                this, palette, maxContentWidthDp = 1040,
                minInsetDp = MilaDesignTokens.Space.LG, topInsetDp = 8, bottomInsetDp = 8
            )
            val header = MilaComponents.screenHeader(
                this, palette, if (isProfileMode) "Customize profile" else "Settings",
                onBack = { navigateBack() },
                actions = listOf(MilaComponents.HeaderAction(R.drawable.ic_profile_layout, "Profiles") {
                    startActivity(Intent(this, MainActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    ))
                    @Suppress("DEPRECATION")
                    UiKit.applyActivityTransition(this)
                })
            )
            settingsHeaderTitle = header.findViewWithTag("screen_header_title")
            root.addView(header, LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(this, 48)))
            categoryStrip = LinearLayout(this).apply {
                layoutTransition = null
                orientation = if (expandedSettingsLayout) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
            settingsScroll = ScrollView(this).apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                isFillViewport = true
                layoutTransition = null
            }
            contentHost = LinearLayout(this).apply {
                layoutTransition = null
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), 0, dp(22))
                setBackgroundColor(palette.material3Colors.background)
            }
            settingsScroll.addView(contentHost)
            if (expandedSettingsLayout) {
                categoryScroller = null
                val body = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                    layoutTransition = null
                }
                val navRail = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dp(8), dp(8), dp(8))
                }
                categoryRailScroll = ScrollView(this).apply {
                    isVerticalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                    addView(categoryStrip)
                }
                navRail.addView(categoryRailScroll, LinearLayout.LayoutParams(-1, 0, 1f))
                body.addView(navRail, LinearLayout.LayoutParams(dp(MilaSettingsPolicy.NAV_RAIL_WIDTH_DP), -1))
                body.addView(settingsScroll, LinearLayout.LayoutParams(0, -1, 1f))
                root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
            } else {
                categoryRailScroll = null
                categoryScroller = android.widget.HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    layoutTransition = null
                    clipToPadding = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                    addView(categoryStrip)
                }
                root.addView(categoryScroller, LinearLayout.LayoutParams(-1, dp(48)).apply {
                    topMargin = dp(4)
                    bottomMargin = dp(2)
                })
                root.addView(settingsScroll, LinearLayout.LayoutParams(-1, 0, 1f))
            }
            setContentView(root)
            val inset = UiKit.contentInset(this, 1040)
            MilaWindowInsets.install(root, inset, dp(8), inset, dp(8))
            UiKit.quietTree(window.decorView)
        } else {
            root.setBackgroundColor(palette.material3Colors.background)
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
                val displayCategory = if (expandedSettingsLayout) category else when (category) {
                    "Content & tools" -> "Content"
                    "Privacy & safety" -> "Privacy"
                    "Accessibility" -> "Access"
                    "Performance" -> "Speed"
                    "Data & safety" -> "Data"
                    else -> category
                }
                val chip = MilaSurfaceEngine.categoryChip(
                    context = this,
                    palette = palette,
                    label = displayCategory,
                    iconRes = categoryIcon(category),
                    selected = category == selectedCategory,
                    compact = !expandedSettingsLayout
                ) { selectCategory(category) }.apply {
                    contentDescription = category
                }
                categoryViews[category] = chip
                val params = if (expandedSettingsLayout) {
                    LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(this, 48)).apply {
                        bottomMargin = dp(4)
                    }
                } else {
                    LinearLayout.LayoutParams(-2, UiKit.touchTargetDp(this, 40)).apply {
                        rightMargin = dp(7)
                    }
                }
                categoryStrip.addView(chip, params)
            }
        }
        categoryViews.forEach { (category, chip) ->
            MilaSurfaceEngine.applyCategoryChipState(
                chip, this, palette, category == selectedCategory, compact = !expandedSettingsLayout
            )
            chip.contentDescription = "$category${if (category == selectedCategory) ", selected" else ""}"
        }
        categoryScroller?.post {
            val child = categoryViews[selectedCategory] ?: return@post
            val scroller = categoryScroller ?: return@post
            val maxScroll = (categoryStrip.width - scroller.width).coerceAtLeast(0)
            val targetX = (child.left - (scroller.width - child.width) / 2).coerceIn(0, maxScroll)
            scroller.scrollTo(targetX, 0)
        }
        categoryRailScroll?.post {
            val child = categoryViews[selectedCategory] ?: return@post
            val scroller = categoryRailScroll ?: return@post
            val maxScroll = (categoryStrip.height - scroller.height).coerceAtLeast(0)
            val targetY = (child.top - (scroller.height - child.height) / 2).coerceIn(0, maxScroll)
            scroller.scrollTo(0, targetY)
        }
    }

    private fun renderCategoryContent() {
        val nextHost = LinearLayout(this).apply {
            layoutTransition = null
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(22))
            setBackgroundColor(palette.material3Colors.background)
        }
        if (isProfileMode) buildProfileSettings(nextHost, selectedCategory)
        else buildAppSettings(nextHost, selectedCategory)
        val keepPosition = lastRenderedCategory == selectedCategory
        val previousScrollY = settingsScroll.scrollY
        if (::contentHost.isInitialized) settingsScroll.removeView(contentHost)
        settingsScroll.addView(nextHost, FrameLayout.LayoutParams(-1, -2))
        UiKit.quietTree(nextHost)
        contentHost = nextHost
        lastRenderedCategory = selectedCategory
        if (keepPosition) {
            settingsScroll.post { settingsScroll.scrollTo(0, previousScrollY) }
        } else {
            settingsScroll.scrollTo(0, 0)
        }
        settingsScroll.clearFocus()
    }

    private fun buildAppSettings(content: LinearLayout, category: String) {
        when (category) {
            "Customizations" -> {
                section(content, "Theme")
                card(content) {
                    row("Theme", themeLabel(), "") { chooseTheme() }
                    divider(this)
                    row("Accent colour", accentLabel(), "") { chooseAccent() }
                    divider(this)
                    row("Accent strength", Palette.INTENSITY_LEVEL_NAMES[Palette.tintIndex(this@SettingsActivity)], "") { chooseTintStrength() }
                    if (Build.VERSION.SDK_INT >= 31) {
                        divider(this)
                        toggleRow("Use device wallpaper colors", "Use Android's wallpaper-derived Material You colors", AppPrefs.bool(this@SettingsActivity, "dynamic_color", false)) { enabled ->
                            val currentAccent = AppPrefs.int(this@SettingsActivity, "accent", 0)
                            if (enabled && currentAccent != Palette.DYNAMIC_ACCENT_INDEX) {
                                BrowserSettingsEngine.putGlobalInt(this@SettingsActivity, "last_manual_accent", currentAccent.coerceIn(Palette.ACCENTS.indices))
                            }
                            BrowserSettingsEngine.putGlobalBoolean(this@SettingsActivity, "dynamic_color", enabled)
                            if (enabled) BrowserSettingsEngine.putGlobalInt(this@SettingsActivity, "accent", Palette.DYNAMIC_ACCENT_INDEX)
                            else BrowserSettingsEngine.putGlobalInt(this@SettingsActivity, "accent", AppPrefs.int(this@SettingsActivity, "last_manual_accent", 5).coerceIn(Palette.ACCENTS.indices))
                            palette = Palette.from(this@SettingsActivity, profileAccentIndex(), profileOptions.gradientPreset.takeIf { isProfileMode }, profileOptions.tintStrengthIndex.takeIf { isProfileMode })
                            UiKit.applyAccentTheme(this@SettingsActivity, profileAccentIndex())
                            UiKit.applyWindow(window, palette)
                            buildScreen()
                        }
                    }
                }
                section(content, "Home screen")
                card(content) {
                    row("Home wallpaper", wallpaperLabel(), "") { showWallpaperPicker() }
                }
                section(content, "Browser layout")
                card(content) {
                    row("Toolbar position", toolbarLayoutLabel(), "") { chooseToolbarLayout() }
                    divider(this)
                    row("Toolbar buttons", toolbarButtonsLabel(), "") { chooseToolbarButtons() }
                    divider(this)
                    row("Toolbar style", toolbarStyleLabel(AppPrefs.string(this@SettingsActivity, "toolbar_style", "pill")), "") { chooseToolbarStyle() }
                    divider(this)
                    row("Toolbar height", "${AppPrefs.int(this@SettingsActivity, "toolbar_height_dp", 48)} dp", "") { chooseToolbarDimension("Toolbar height", "toolbar_height_dp", 42, 64, 48, 2) }
                    divider(this)
                    row("Toolbar button size", "${AppPrefs.int(this@SettingsActivity, "toolbar_icon_size_dp", 34)} dp", "") { chooseToolbarDimension("Toolbar button size", "toolbar_icon_size_dp", 24, 42, 34, 2) }
                    divider(this)
                    row("Toolbar corner radius", "${AppPrefs.int(this@SettingsActivity, "toolbar_corner_dp", 28)} dp", "") { chooseToolbarDimension("Toolbar corner radius", "toolbar_corner_dp", 12, 40, 28, 2) }
                    divider(this)
                    row("Tab preview height", "${AppPrefs.int(this@SettingsActivity, "tab_preview_height_dp", 120)} dp", "") { chooseToolbarDimension("Tab preview height", "tab_preview_height_dp", 76, 180, 120, 4) }
                    divider(this)
                    row("Tab grid card width", "${AppPrefs.int(this@SettingsActivity, "tab_preview_width_dp", 168)} dp", "") { chooseToolbarDimension("Tab grid card width", "tab_preview_width_dp", 112, 240, 168, 8) }
                    divider(this)
                    row("Colour gradient", gradientPresetLabel(AppPrefs.string(this@SettingsActivity, "gradient_preset", "aurora")), "") { chooseGradientPreset() }
                    divider(this)
                    row("Layout density", densityLabel(), "") { chooseDensity() }
                    divider(this)
                    row("App text size", "${AppPrefs.int(this@SettingsActivity, "app_text_scale", 100)}%", "") { chooseAppTextScale() }
                }
                section(content, "Tab switcher")
                card(content) {
                    row("Tab preview layout", tabLayoutLabel(), "") { chooseTabStyle() }
                    divider(this)
                    row("Tab sorting", tabSortLabel(), "") { chooseTabSort() }
                    divider(this)
                    toggleRow("Show website address in tab previews", "Show the domain below the page title", AppPrefs.bool(this@SettingsActivity, "tab_show_domain", true)) {
                        setGlobal("tab_show_domain", it)
                        buildScreen()
                    }
                }
                section(content, "Quick actions")
                card(content) {
                    row("More button position", if (AppPrefs.string(this@SettingsActivity, "more_position", "top") == "bottom") "Bottom bar" else "Top bar", "") { chooseMorePosition() }
                    divider(this)
                    row("Choose More tools", moreToolsLabel(), "") { chooseBrowserMenuTools() }
                    divider(this)
                    row("More button behaviour", moreTriggerLabel(), "") { chooseMoreTrigger() }
                }
                section(content, "Profile interactions")
                card(content) {
                    row("Profile long-press", profileLongPressLabel(), "") { chooseProfileLongPress() }
                }
                section(content, "Interface and accessibility")
                card(content) {
                    toggleRow("App animations", "", AppPrefs.bool(this@SettingsActivity, "app_animations_enabled", false)) {
                        BrowserSettingsEngine.putGlobalBoolean(this@SettingsActivity, "app_animations_enabled", it)
                        UiKit.applyWindow(window, palette)
                    }
                    divider(this)
                    toggleRow("Bold interface text", "", AppPrefs.bool(this@SettingsActivity, "accessibility_bold_text", false)) {
                        BrowserSettingsEngine.putGlobalBoolean(this@SettingsActivity, "accessibility_bold_text", it)
                        buildScreen()
                    }
                    divider(this)
                    toggleRow("Higher contrast", "", AppPrefs.bool(this@SettingsActivity, "accessibility_high_contrast", false)) {
                        BrowserSettingsEngine.putGlobalBoolean(this@SettingsActivity, "accessibility_high_contrast", it)
                        palette = Palette.from(this@SettingsActivity, profileAccentIndex(), profileOptions.gradientPreset.takeIf { isProfileMode }, profileOptions.tintStrengthIndex.takeIf { isProfileMode })
                        UiKit.applyWindow(window, palette)
                        buildScreen()
                    }
                    divider(this)
                    toggleRow("Larger touch targets", "", AppPrefs.bool(this@SettingsActivity, "accessibility_large_targets", false)) {
                        BrowserSettingsEngine.putGlobalBoolean(this@SettingsActivity, "accessibility_large_targets", it)
                        buildScreen()
                    }
                }
            }
            "Browsing" -> {
                card(content) {
                    toggleRow("Ask before opening app links", "Confirm links that open another app", AppPrefs.bool(this@SettingsActivity, "confirm_external_links", true)) { setGlobal("confirm_external_links", it) }
                    divider(this)
                    toggleRow("Open links in background", "", AppPrefs.bool(this@SettingsActivity, "open_links_background", false)) { setGlobal("open_links_background", it) }
                    divider(this)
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
            }
            "Content & tools" -> {
                section(content, "Downloads")
                card(content) {
                    row("Download folder", AppPrefs.string(this@SettingsActivity, "download_subfolder", "").ifBlank { "Downloads" }, "") { chooseDownloadSubfolder() }
                }
                section(content, "Reading")
                card(content) {
                    row("Default text size", "${AppPrefs.int(this@SettingsActivity, "default_text_zoom", 100)}%", "") { chooseDefaultTextZoom() }
                    divider(this)
                    row("Font family", BrowserFontCatalog.label(AppPrefs.string(this@SettingsActivity, "default_font_family", "system")), "") { chooseDefaultFontFamily() }
                    divider(this)
                    row("Translate pages to", LanguageCatalog.label(AppPrefs.string(this@SettingsActivity, "translation_language", "en")), "") { chooseTranslationLanguage(null) }
                }
                section(content, "Website behaviour")
                card(content) {
                    toggleRow("Android password autofill", "Use the device's saved sign-ins", AppPrefs.bool(this@SettingsActivity, "system_autofill", true)) { setGlobal("system_autofill", it) }
                    divider(this)
                    toggleRow("JavaScript", "", AppPrefs.bool(this@SettingsActivity, "default_js", true)) { setGlobal("default_js", it) }
                    divider(this)
                    toggleRow("Load images", "", AppPrefs.bool(this@SettingsActivity, "default_images", true)) { setGlobal("default_images", it) }
                    divider(this)
                    toggleRow("Pop-ups", "", AppPrefs.bool(this@SettingsActivity, "default_popups", false)) { setGlobal("default_popups", it) }
                    divider(this)
                    toggleRow("Autoplay media", "", AppPrefs.bool(this@SettingsActivity, "default_autoplay", false)) { setGlobal("default_autoplay", it) }
                }
                section(content, "Display and compatibility")
                card(content) {
                    row("User agent", UserAgentCatalog.label(AppPrefs.string(this@SettingsActivity, "default_user_agent", "android_chrome")), "") { chooseGlobalUserAgent() }
                    divider(this)
                    toggleRow("Request desktop sites", "", UserAgentCatalog.isDesktop(AppPrefs.string(this@SettingsActivity, "default_user_agent", "android_chrome"))) { enabled ->
                        BrowserSettingsEngine.putGlobalBoolean(this@SettingsActivity, "default_desktop", enabled)
                        BrowserSettingsEngine.putGlobalString(this@SettingsActivity, "default_custom_user_agent", "")
                        BrowserSettingsEngine.putGlobalString(this@SettingsActivity, "default_user_agent", if (enabled) "desktop_chrome_windows" else "android_chrome")
                        buildScreen()
                    }
                    divider(this)
                    toggleRow("Dark webpages", "", AppPrefs.bool(this@SettingsActivity, "default_dark_pages", false)) { setGlobal("default_dark_pages", it) }
                    divider(this)
                    toggleRow("Zoom controls", "", AppPrefs.bool(this@SettingsActivity, "default_zoom_controls", true)) { setGlobal("default_zoom_controls", it) }
                }
                section(content, "Page actions")
                card(content) {
                    row("Link long-press", linkLongPressLabel(), "") { chooseLinkLongPress() }
                    divider(this)
                    row("Manage scripts", "Open", "") { openScriptManager() }
                }
            }
            "Privacy & safety" -> {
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
                    toggleRow("Disable website animations", "", AppPrefs.bool(this@SettingsActivity, "default_reduce_motion", true)) { setGlobal("default_reduce_motion", it) }
                    divider(this)
                    toggleRow("Disable page transitions", "", AppPrefs.bool(this@SettingsActivity, "default_remove_transitions", false)) { setGlobal("default_remove_transitions", it) }
                    divider(this)
                    toggleRow("Remove blur and shadows", "", AppPrefs.bool(this@SettingsActivity, "default_remove_visual_effects", false)) { setGlobal("default_remove_visual_effects", it) }
                    divider(this)
                    toggleRow("Lightweight pages", "", AppPrefs.bool(this@SettingsActivity, "default_lightweight_pages", true)) { setGlobal("default_lightweight_pages", it) }
                    divider(this)
                    toggleRow("Disable page CSS", "", AppPrefs.bool(this@SettingsActivity, "default_disable_website_css", false)) { setGlobal("default_disable_website_css", it) }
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
                section(content, "Identity")
                card(content) {
                    val profile = Profiles.all(this@SettingsActivity).firstOrNull { it.id == id }
                    row("Profile icon", profile?.let { it.iconTitle?.takeIf(String::isNotBlank) ?: ProfileIconCatalog.label(it.icon) } ?: "Website icon", "") {
                        profile?.let { ProfileIconPicker.show(this@SettingsActivity, it) { buildScreen() } }
                    }
                    divider(this)
                    toggleRow("Restore this profile on startup", "", profileOptions.restoreLastSession) { updateProfile { copy(restoreLastSession = it) } }
                }
            }
            "Customizations" -> {
                section(content, "Profile colours and home screen")
                card(content) {
                    val profile = Profiles.all(this@SettingsActivity).firstOrNull { it.id == id }
                    rowWithAnchor("Profile accent", Palette.ACCENT_NAMES.getOrNull(profile?.colorIndex ?: 0) ?: "Mint", "") { anchor -> chooseProfileColour(anchor) }
                    divider(this)
                    row("Accent strength", if (profileOptions.tintStrengthIndex in 0..3) Palette.INTENSITY_LEVEL_NAMES[profileOptions.tintStrengthIndex] else "Use app default", "") { chooseProfileTintStrength() }
                    divider(this)
                    row("Profile wallpaper", if (profileOptions.homeWallpaper.isBlank()) "App default" else wallpaperName(profileOptions.homeWallpaper), "") { showWallpaperPicker() }
                }
                section(content, "Profile toolbar and tabs")
                card(content) {
                    row("Toolbar layout", profileToolbarLayoutLabel(id), "") { chooseProfileToolbarLayout(id) }
                    divider(this)
                    row("Toolbar buttons", profileToolbarButtonsLabel(id), "") { chooseProfileToolbarButtons(id) }
                    divider(this)
                    row("Navigation dock position", profileToolbarDockLabel(id), "") { chooseProfileToolbarDockPosition(id) }
                    divider(this)
                    row("More button position", profileMorePositionLabel(id), "") { chooseProfileMorePosition(id) }
                    divider(this)
                    row("Toolbar defaults", "Restore app toolbar settings", "") { resetProfileToolbarOverrides(id) }
                    divider(this)
                    row("Toolbar style", toolbarStyleLabel(profileOptions.toolbarStyle), "") { chooseProfileToolbarStyle() }
                    divider(this)
                    row("Toolbar height", "${profileOptions.toolbarHeightDp} dp", "") { chooseProfileDimension("Toolbar height", 42, 64, profileOptions.toolbarHeightDp, 2) { value -> copy(toolbarHeightDp = value) } }
                    divider(this)
                    row("Toolbar button size", "${profileOptions.toolbarIconSizeDp} dp", "") { chooseProfileDimension("Toolbar button size", 24, 42, profileOptions.toolbarIconSizeDp, 2) { value -> copy(toolbarIconSizeDp = value) } }
                    divider(this)
                    row("Toolbar corner radius", "${profileOptions.toolbarRadiusDp} dp", "") { chooseProfileDimension("Toolbar corner radius", 12, 40, profileOptions.toolbarRadiusDp, 2) { value -> copy(toolbarRadiusDp = value) } }
                    divider(this)
                    row("Tab preview height", "${profileOptions.tabPreviewHeightDp} dp", "") { chooseProfileDimension("Tab preview height", 76, 180, profileOptions.tabPreviewHeightDp, 4) { value -> copy(tabPreviewHeightDp = value) } }
                    divider(this)
                    row("Tab grid card width", "${profileOptions.tabPreviewWidthDp} dp", "") { chooseProfileDimension("Tab grid card width", 112, 240, profileOptions.tabPreviewWidthDp, 8) { value -> copy(tabPreviewWidthDp = value) } }
                    divider(this)
                    row("Colour gradient", gradientPresetLabel(profileOptions.gradientPreset), "") { chooseProfileGradientPreset() }
                    divider(this)
                    row("Tab preview layout", tabLayoutLabel(profileOptions.tabSwitcherLayout), "") { chooseProfileTabLayout() }
                    divider(this)
                    row("Tab sorting", tabSortLabel(profileOptions.tabSortOrder), "") { chooseProfileTabSort() }
                    divider(this)
                    toggleRow("Show website address in tab previews", "", profileOptions.showTabDomain) {
                        updateProfile { copy(showTabDomain = it) }
                        buildScreen()
                    }
                }
            }
            "Page" -> {
                section(content, "Search and loading")
                card(content) {
                    row("Search engine", if (profileOptions.searchEngine.isBlank()) "Use app default" else searchLabel(profileOptions.searchEngine), "") { chooseProfileSearch() }
                    divider(this)
                    toggleRow("Search suggestions", "", profileOptions.searchSuggestions) { updateProfile { copy(searchSuggestions = it) } }
                    divider(this)
                    toggleRow("JavaScript", "", profileOptions.javaScript) { updateProfile { copy(javaScript = it) } }
                    divider(this)
                    toggleRow("Load images", "", profileOptions.loadImages) { updateProfile { copy(loadImages = it) } }
                }
                section(content, "Display and text")
                card(content) {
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
                }
                section(content, "Site behaviour")
                card(content) {
                    toggleRow("Android password autofill", "Use the device's saved sign-ins", profileOptions.useSystemAutofill) { updateProfile { copy(useSystemAutofill = it) } }
                    divider(this)
                    toggleRow("Zoom controls", "", profileOptions.zoomControls) { updateProfile { copy(zoomControls = it) } }
                    divider(this)
                    toggleRow("Allow pop-ups", "", profileOptions.allowPopups) { updateProfile { copy(allowPopups = it) } }
                    divider(this)
                    toggleRow("Autoplay media", "", profileOptions.allowAutoplay) { updateProfile { copy(allowAutoplay = it) } }
                    divider(this)
                    toggleRow("Dark webpages", "", profileOptions.darkWebPages) { updateProfile { copy(darkWebPages = it) } }
                }
            }
            "Content & tools" -> {
                section(content, "Profile tools")
                card(content) {
                    row("Choose profile tools", profileToolsLabel(id), "") { chooseProfileMenuTools(id) }
                    divider(this)
                    row("Site permissions", "Manage this profile's site access", "") { openSitePermissions(id) }
                    if (canManageSiteData(id)) {
                        divider(this)
                        row("Site data", "Manage cookies and site storage", "") { openSiteData(id) }
                    }
                }
                section(content, "Content and page tools")
                card(content) {
                    row("Manage scripts", "Open", "") { openScriptManager() }
                }
            }
            "Privacy & safety" -> {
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
                    toggleRow("Disable website animations", "", profileOptions.reduceMotion) { updateProfile { copy(reduceMotion = it) } }
                    divider(this)
                    toggleRow("Disable page transitions", "", profileOptions.removeTransitions) { updateProfile { copy(removeTransitions = it) } }
                    divider(this)
                    toggleRow("Remove blur and shadows", "", profileOptions.removeVisualEffects) { updateProfile { copy(removeVisualEffects = it) } }
                    divider(this)
                    toggleRow("Lightweight pages", "", profileOptions.lightweightPages) { updateProfile { copy(lightweightPages = it) } }
                    divider(this)
                    toggleRow("Disable page CSS", "", profileOptions.disableWebsiteCss) { updateProfile { copy(disableWebsiteCss = it) } }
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

    private fun pendingWallpaperProfileIdOrCurrent(): String? = profileId?.takeIf { isProfileMode }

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
        MilaSurfaceEngine.showConfirmDialog(
            context = this,
            palette = palette,
            title = if (replaceExisting) "Replace profile data?" else "Merge profile backup?",
            confirmLabel = "Continue",
            maxWidthDp = 420,
            onConfirm = {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                }
                runCatching { startActivityForResult(intent, if (replaceExisting) PROFILE_BACKUP_REPLACE_IMPORT_REQUEST else PROFILE_BACKUP_IMPORT_REQUEST) }
                    .onFailure { Toast.makeText(this, "Could not open the backup file picker", Toast.LENGTH_SHORT).show() }
            }
        )
    }

    @Deprecated("Kept for Android 9 profile backup document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            profileWallpaperRequest -> saveWallpaper(uri, pendingWallpaperProfileIdOrCurrent())
            GLOBAL_WALLPAPER_IMPORT_REQUEST -> saveWallpaper(uri, null)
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
                    profileOptions = BrowserSettingsEngine.readProfile(this, profileId!!)
                    palette = Palette.from(this, profileAccentIndex(), profileOptions.gradientPreset.takeIf { isProfileMode }, profileOptions.tintStrengthIndex.takeIf { isProfileMode })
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
        if (MilaProfileStorageEngine.isNamedBackend(this, targetProfileId)) return true
        return MilaProfileStorageEngine.existingProcessSlot(this, targetProfileId) != null
    }

    private fun openSiteData(targetProfileId: String) {
        val existingSlot = MilaProfileStorageEngine.existingProcessSlot(this, targetProfileId)
        val target = if (MilaProfileStorageEngine.isNamedBackend(this, targetProfileId)) {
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
        UiKit.applyActivityTransition(this)
    }

    private fun openSitePermissions(targetProfileId: String?) {
        val intent = Intent(this, SitePermissionsActivity::class.java)
        targetProfileId?.let { intent.putExtra(SitePermissionsActivity.EXTRA_PROFILE_ID, it) }
        startActivity(intent)
        @Suppress("DEPRECATION")
        UiKit.applyActivityTransition(this)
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
        val id = profileId ?: return
        profileOptions = BrowserSettingsEngine.updateProfile(this, id, profileOptions, change)
    }

    private fun headerButton(symbol: String, description: String, action: () -> Unit): TextView = TextView(this).apply {
        text = symbol
        MilaTypographySystem.apply(this, this@SettingsActivity, if (symbol == "‹") 27f else 17f)
        minWidth = dp(44)
        minHeight = dp(44)
        gravity = Gravity.CENTER
        setTextColor(palette.material3Colors.onSurface)
        contentDescription = description
        background = UiKit.rippleBackground(this@SettingsActivity, palette, palette.material3Colors.surface, 13f, palette.material3Colors.outlineVariant)
        isClickable = true
        isFocusable = true
        UiKit.quiet(this)
        setOnClickListener { action() }
        tooltipText = description
    }

    private fun section(parent: LinearLayout, title: String) {
        parent.addView(MilaComponents.sectionTitle(this, palette, title))
    }

    private fun card(parent: LinearLayout, build: LinearLayout.() -> Unit) {
        parent.addView(MilaComponents.card(this, palette, content = build),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }

    private fun LinearLayout.row(title: String, value: String, subtitle: String, action: () -> Unit) {
        addView(MilaComponents.settingsRow(this@SettingsActivity, palette, title, value) { item ->
            selectionAnchor = item
            try { action() } finally { selectionAnchor = null }
        })
    }

    private fun LinearLayout.rowWithAnchor(title: String, value: String, subtitle: String, action: (View) -> Unit) {
        addView(MilaComponents.settingsRow(this@SettingsActivity, palette, title, value, action))
    }

    private fun LinearLayout.toggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        addView(MilaComponents.settingsToggleRow(this@SettingsActivity, palette, title, checked, subtitle, null, onChange))
    }

    private fun divider(parent: LinearLayout) {
        parent.addView(MilaComponents.divider(this, palette))
    }

    private fun button(value: String, size: Float, action: () -> Unit) = TextView(this).apply {
        text = value; MilaTypographySystem.apply(this, this@SettingsActivity, size); gravity = Gravity.CENTER; setTextColor(palette.material3Colors.onSurface)
        background = UiKit.rippleBackground(this@SettingsActivity, palette, palette.material3Colors.surfaceVariant, 14f)
        UiKit.quiet(this); setOnClickListener { action() }
    }

    private data class WallpaperItem(val id: String, val title: String)

    private val wallpapers = MilaWallpapers.photos.map { WallpaperItem(it.first, it.second) } +
        MilaWallpapers.gradients.map { WallpaperItem(it.id, it.title) }

    private fun chooseProfileColour(anchor: View) {
        val id = profileId ?: return
        val profile = Profiles.all(this).firstOrNull { it.id == id } ?: return
        MilaSurfaceEngine.showPalette(this, anchor, palette, profile.colorIndex) { index ->
            Profiles.setColor(this, id, index)
            palette = Palette.from(this, index, profileOptions.gradientPreset, profileOptions.tintStrengthIndex)
            UiKit.applyAccentTheme(this, index)
            UiKit.applyWindow(window, palette)
            buildScreen()
        }
    }

    private fun wallpaperDirectory(targetProfileId: String? = if (isProfileMode) profileId else null): File =
        if (targetProfileId.isNullOrBlank()) MilaWallpaperEngine.appDirectory(this)
        else MilaWallpaperEngine.profileDirectory(this, targetProfileId)

    private fun wallpaperFile(fileName: String, targetProfileId: String? = if (isProfileMode) profileId else null): File? {
        if (!MilaWallpaperEngine.safeCustomFileName(fileName)) return null
        return File(wallpaperDirectory(targetProfileId), fileName)
    }

    private fun profileWallpaperDirectory(id: String = profileId.orEmpty()): File =
        MilaWallpaperEngine.profileDirectory(this, id)

    private fun chooseProfileWallpaper() {
        val id = profileId ?: return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        runCatching { startActivityForResult(intent, profileWallpaperRequest) }
            .onFailure { Toast.makeText(this, "No photo picker available", Toast.LENGTH_SHORT).show() }
    }

    private fun chooseGlobalWallpaper() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        runCatching { startActivityForResult(intent, GLOBAL_WALLPAPER_IMPORT_REQUEST) }
            .onFailure { Toast.makeText(this, "No photo picker available", Toast.LENGTH_SHORT).show() }
    }

    private fun saveWallpaper(uri: Uri, targetProfileId: String?) {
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
                        decoded.scale((decoded.width * ratio).toInt().coerceAtLeast(1), (decoded.height * ratio).toInt().coerceAtLeast(1)).also {
                            if (it !== decoded) decoded.recycle()
                        }
                    } else decoded
                    val fileName = "wallpaper_${UUID.randomUUID().toString().replace("-", "")}.webp"
                    val destination = File(wallpaperDirectory(targetProfileId), fileName)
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
                if (isFinishing || isDestroyed || profileId != targetProfileId) return@post
                result.onSuccess { fileName ->
                    val selection = "custom:$fileName"
                    if (targetProfileId != null) updateProfile { copy(homeWallpaper = selection) }
                    else BrowserSettingsEngine.putGlobalString(this, "home_wallpaper", selection)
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
        val uploaded = wallpaperDirectory().listFiles()?.filter { file ->
            file.isFile && file.extension.equals("webp", true) && MilaWallpaperEngine.safeCustomFileName(file.name)
        }?.sortedByDescending { it.lastModified() }?.map { file ->
            WallpaperItem("custom:${file.name}", file.nameWithoutExtension.removePrefix("wallpaper_").take(8).let { "Uploaded · $it" })
        }.orEmpty()
        val choices = (builtIns + uploaded).map { MilaSurfaceEngine.WallpaperChoice(it.id, it.title) }
        MilaSurfaceEngine.showWallpaperPicker(
            context = this,
            anchor = selectionAnchor?.takeIf { it.isAttachedToWindow } ?: root,
            palette = palette,
            title = "Home wallpaper",
            choices = choices,
            selectedId = current,
            loadThumbnail = ::loadWallpaperThumb,
            onChoose = { id ->
                if (isProfileMode) updateProfile { copy(homeWallpaper = id) }
                else BrowserSettingsEngine.putGlobalString(this, "home_wallpaper", id)
                buildScreen()
            },
            uploadLabel = getString(R.string.upload_wallpaper),
            onUpload = if (isProfileMode) ::chooseProfileWallpaper else ::chooseGlobalWallpaper,
            maxHeightDp = 540
        )
    }

    private fun loadWallpaperThumb(id: String): Bitmap? = runCatching {
        val options = BitmapFactory.Options().apply { inSampleSize = 4; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        if (id.startsWith("custom:")) {
            val file = wallpaperFile(id.removePrefix("custom:")) ?: return@runCatching null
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
        val labels = arrayOf("Top bar", "Bottom bar", "Split bar")
        val values = arrayOf("top", "buttons", "split")
        val current = BrowserToolbarEngine.resolve(
            AppPrefs.string(this, "toolbar_layout", "top"),
            enabledButtons = emptySet(),
            morePosition = AppPrefs.string(this, "more_position", "top"),
            desktopInputMode = false
        ).mode
        showChoices("Toolbar position", labels, values.indexOf(current).coerceAtLeast(0)) { index ->
            BrowserSettingsEngine.putGlobalString(this, "toolbar_layout", values[index])
            buildScreen()
        }
    }


    private fun chooseTheme() {
        val labels = arrayOf("System", "Light", "Dark", "AMOLED")
        val values = arrayOf("system", "light", "dark", "amoled")
        showChoices("Theme", labels, values.indexOf(AppPrefs.string(this, "theme", "system")).coerceAtLeast(0)) { index ->
            BrowserSettingsEngine.putGlobalString(this, "theme", values[index])
            palette = Palette.from(this, profileAccentIndex(), profileOptions.gradientPreset.takeIf { isProfileMode }, profileOptions.tintStrengthIndex.takeIf { isProfileMode })
            UiKit.applyAccentTheme(this, profileAccentIndex())
            UiKit.applyWindow(window, palette)
            buildScreen()
        }
    }


    private fun chooseAccent() {
        val selected = AppPrefs.int(this, "accent", 0).coerceIn(Palette.ACCENT_NAMES.indices)
        val anchor = selectionAnchor ?: root
        MilaSurfaceEngine.showPalette(this, anchor, palette, selected, title = "Accent colour") { index ->
            if (index == Palette.DYNAMIC_ACCENT_INDEX) {
                val currentAccent = AppPrefs.int(this, "accent", 0)
                if (currentAccent != Palette.DYNAMIC_ACCENT_INDEX) {
                    BrowserSettingsEngine.putGlobalInt(this, "last_manual_accent", currentAccent.coerceIn(Palette.ACCENTS.indices))
                }
                BrowserSettingsEngine.putGlobalBoolean(this, "dynamic_color", true)
            } else {
                BrowserSettingsEngine.putGlobalInt(this, "last_manual_accent", index)
                BrowserSettingsEngine.putGlobalBoolean(this, "dynamic_color", false)
            }
            BrowserSettingsEngine.putGlobalInt(this, "accent", index)
            BrowserSettingsEngine.putGlobalString(this, "accent_hex", "")
            palette = Palette.from(this, profileAccentIndex(), profileOptions.gradientPreset.takeIf { isProfileMode }, profileOptions.tintStrengthIndex.takeIf { isProfileMode })
            UiKit.applyAccentTheme(this, profileAccentIndex())
            UiKit.applyWindow(window, palette)
            categoryViews.clear()
            buildScreen()
        }
    }

    private fun chooseTintStrength() {
        val labels = Palette.INTENSITY_LEVEL_NAMES
        showChoices("Accent strength", labels, Palette.tintIndex(this)) { index ->
            BrowserSettingsEngine.putGlobalInt(this, "accent_intensity_v3", index.coerceIn(labels.indices))
            palette = Palette.from(this, profileAccentIndex(), profileOptions.gradientPreset.takeIf { isProfileMode }, profileOptions.tintStrengthIndex.takeIf { isProfileMode })
            UiKit.applyAccentTheme(this, profileAccentIndex())
            UiKit.applyWindow(window, palette)
            buildScreen()
        }
    }


    private fun toolbarStyleLabel(value: String): String = when (value) {
        "flat" -> "Flat"
        "raised" -> "Raised pill"
        else -> "Rounded pill"
    }

    private fun gradientPresetLabel(value: String): String = when (value) {
        "vivid" -> "Vivid spectrum"
        "sunset" -> "Sunset"
        "complement" -> "Complementary"
        "ocean" -> "Ocean depth"
        "forest" -> "Forest"
        "sunrise" -> "Sunrise"
        "candy" -> "Candy"
        "twilight" -> "Twilight"
        "ember" -> "Ember"
        else -> "Aurora"
    }

    private fun chooseToolbarStyle() {
        val values = arrayOf("pill", "raised", "flat")
        val labels = arrayOf("Rounded pill", "Raised pill", "Flat")
        showChoices("Toolbar style", labels, values.indexOf(AppPrefs.string(this, "toolbar_style", "pill")).coerceAtLeast(0)) { index ->
            BrowserSettingsEngine.putGlobalString(this, "toolbar_style", values[index])
            buildScreen()
        }
    }

    private fun chooseGradientPreset() {
        val values = arrayOf("aurora", "vivid", "sunset", "complement", "ocean", "forest", "sunrise", "candy", "twilight", "ember")
        val labels = arrayOf("Aurora", "Vivid spectrum", "Sunset", "Complementary", "Ocean depth", "Forest", "Sunrise", "Candy", "Twilight", "Ember")
        showChoices("Colour gradient", labels, values.indexOf(AppPrefs.string(this, "gradient_preset", "aurora")).coerceAtLeast(0)) { index ->
            BrowserSettingsEngine.putGlobalString(this, "gradient_preset", values[index])
            palette = Palette.from(this, profileAccentIndex(), profileOptions.gradientPreset.takeIf { isProfileMode }, profileOptions.tintStrengthIndex.takeIf { isProfileMode })
            UiKit.applyAccentTheme(this, profileAccentIndex())
            buildScreen()
        }
    }

    private fun chooseToolbarDimension(title: String, key: String, minimum: Int, maximum: Int, defaultValue: Int, step: Int) {
        val values = (minimum..maximum step step).toList()
        showChoices(title, values.map { "$it dp" }.toTypedArray(),
            values.indexOf(AppPrefs.int(this, key, defaultValue)).coerceAtLeast(0)) { index ->
            BrowserSettingsEngine.putGlobalInt(this, key, values[index])
            buildScreen()
        }
    }

    private fun chooseProfileToolbarStyle() {
        val values = arrayOf("pill", "raised", "flat")
        val labels = arrayOf("Rounded pill", "Raised pill", "Flat")
        showChoices("Toolbar style", labels, values.indexOf(profileOptions.toolbarStyle).coerceAtLeast(0)) { index ->
            updateProfile { copy(toolbarStyle = values[index]) }
            buildScreen()
        }
    }

    private fun chooseProfileTintStrength() {
        val values = intArrayOf(-1, 0, 1, 2, 3)
        val labels = arrayOf("Use app default", *Palette.INTENSITY_LEVEL_NAMES)
        showChoices("Profile accent strength", labels, values.indexOf(profileOptions.tintStrengthIndex).coerceAtLeast(0)) { index ->
            updateProfile { copy(tintStrengthIndex = values[index]) }
            palette = Palette.from(this, profileAccentIndex(), profileOptions.gradientPreset, profileOptions.tintStrengthIndex)
            UiKit.applyAccentTheme(this, profileAccentIndex())
            UiKit.applyWindow(window, palette)
            buildScreen()
        }
    }

    private fun chooseProfileGradientPreset() {
        val values = arrayOf("aurora", "vivid", "sunset", "complement", "ocean", "forest", "sunrise", "candy", "twilight", "ember")
        val labels = arrayOf("Aurora", "Vivid spectrum", "Sunset", "Complementary", "Ocean depth", "Forest", "Sunrise", "Candy", "Twilight", "Ember")
        showChoices("Colour gradient", labels, values.indexOf(profileOptions.gradientPreset).coerceAtLeast(0)) { index ->
            profileOptions = BrowserSettingsEngine.updateProfile(this, profileId!!, profileOptions) {
                copy(gradientPreset = values[index])
            }
            palette = Palette.from(this, profileAccentIndex(), profileOptions.gradientPreset, profileOptions.tintStrengthIndex)
            UiKit.applyAccentTheme(this, profileAccentIndex())
            UiKit.applyWindow(window, palette)
            buildScreen()
        }
    }

    private fun chooseProfileDimension(
        title: String, minimum: Int, maximum: Int, current: Int, step: Int,
        change: BrowserOptions.(Int) -> BrowserOptions
    ) {
        val values = (minimum..maximum step step).toList()
        showChoices(title, values.map { "$it dp" }.toTypedArray(), values.indexOf(current).coerceAtLeast(0)) { index ->
            updateProfile { change(values[index]) }
            buildScreen()
        }
    }

    private fun chooseWarmBackgroundTabs() {
        val values = (0..5).toList()
        val labels = arrayOf("Off", "1 tab", "2 tabs", "3 tabs", "4 tabs", "5 tabs")
        val selected = AppPrefs.int(this, "warm_background_tabs", 5).coerceIn(values.indices)
        showChoices("Active background tabs", labels, selected) { index ->
            BrowserSettingsEngine.putGlobalInt(this, "warm_background_tabs", values[index])
            buildScreen()
        }
    }

    private fun chooseDensity() = showChoices("Layout density", arrayOf("Compact", "Comfortable", "Spacious"), AppPrefs.int(this, "density", 1)) { index ->
        BrowserSettingsEngine.putGlobalInt(this, "density", index); buildScreen()
    }

    private fun chooseAppTextScale() {
        val values = intArrayOf(85, 90, 95, 100, 105, 110, 115, 120, 130, 140)
        showChoices("App text size", values.map { "$it%" }.toTypedArray(), values.indexOf(AppPrefs.int(this, "app_text_scale", 100)).coerceAtLeast(0)) { index ->
            BrowserSettingsEngine.putGlobalInt(this, "app_text_scale", values[index]); buildScreen()
        }
    }


    private fun profileToolbarLayoutLabel(targetProfileId: String): String =
        when (BrowserSettingsEngine.profileUiStringOverride(this, targetProfileId, "toolbar_layout")) {
            null -> "App default · ${toolbarLayoutLabel()}"
            "buttons" -> "Button bar"
            "split" -> "Split bar"
            else -> "Top bar"
        }

    private fun profileToolbarButtonsLabel(targetProfileId: String): String {
        val enabled = toolbarButtonOptions.count { option ->
            BrowserSettingsEngine.profileUiBoolean(
                this, targetProfileId, "toolbar_button_${option.key}",
                AppPrefs.bool(this, "toolbar_button_${option.key}", true)
            )
        }
        val hasOverrides = toolbarButtonOptions.any { option ->
            BrowserSettingsEngine.profileUiBooleanOverride(this, targetProfileId, "toolbar_button_${option.key}") != null
        }
        return "$enabled of ${toolbarButtonOptions.size} enabled · ${if (hasOverrides) "Profile" else "App default"}"
    }

    private fun profileToolbarDockLabel(targetProfileId: String): String =
        when (BrowserSettingsEngine.profileUiStringOverride(this, targetProfileId, "toolbar_dock_position")) {
            null -> "App default · ${if (AppPrefs.string(this, "toolbar_dock_position", "bottom") == "top") "Top" else "Bottom"}"
            "top" -> "Top"
            else -> "Bottom"
        }

    private fun profileMorePositionLabel(targetProfileId: String): String =
        when (BrowserSettingsEngine.profileUiStringOverride(this, targetProfileId, "more_position")) {
            null -> "App default · ${if (AppPrefs.string(this, "more_position", "top") == "bottom") "Bottom" else "Top"}"
            "bottom" -> "Bottom"
            else -> "Top"
        }

    private fun chooseProfileToolbarLayout(targetProfileId: String) {
        val values = arrayOf<String?>(null, "top", "buttons", "split")
        val labels = arrayOf("Use app default", "Top bar", "Button bar", "Split bar")
        val selected = values.indexOf(BrowserSettingsEngine.profileUiStringOverride(this, targetProfileId, "toolbar_layout")).coerceAtLeast(0)
        showChoices("Profile toolbar layout", labels, selected) { index ->
            BrowserSettingsEngine.putProfileUiString(this, targetProfileId, "toolbar_layout", values[index])
            buildScreen()
        }
    }

    private fun chooseProfileToolbarDockPosition(targetProfileId: String) {
        chooseProfileToolbarPosition(
            targetProfileId, "toolbar_dock_position", "Navigation dock position",
            arrayOf<String?>(null, "top", "bottom"), arrayOf("Use app default", "Top", "Bottom")
        )
    }

    private fun chooseProfileMorePosition(targetProfileId: String) {
        chooseProfileToolbarPosition(
            targetProfileId, "more_position", "More button position",
            arrayOf<String?>(null, "top", "bottom"), arrayOf("Use app default", "Top bar", "Bottom bar")
        )
    }

    private fun chooseProfileToolbarPosition(
        targetProfileId: String,
        key: String,
        title: String,
        values: Array<String?>,
        labels: Array<String>
    ) {
        val selected = values.indexOf(BrowserSettingsEngine.profileUiStringOverride(this, targetProfileId, key)).coerceAtLeast(0)
        showChoices(title, labels, selected) { index ->
            BrowserSettingsEngine.putProfileUiString(this, targetProfileId, key, values[index])
            buildScreen()
        }
    }

    private fun chooseProfileToolbarButtons(targetProfileId: String) {
        var pendingDockAtTop = BrowserSettingsEngine.profileUiString(
            this, targetProfileId, "toolbar_dock_position", AppPrefs.string(this, "toolbar_dock_position", "bottom")
        ) == "top"
        val initial = BooleanArray(toolbarButtonOptions.size) { index ->
            val key = "toolbar_button_${toolbarButtonOptions[index].key}"
            BrowserSettingsEngine.profileUiBoolean(this, targetProfileId, key, AppPrefs.bool(this, key, true))
        }
        showMultiSelectPopup(
            title = "Profile toolbar buttons",
            labels = toolbarButtonOptions.map { it.label },
            initial = initial,
            toggleLabel = "Place the button bar at the top",
            toggleChecked = pendingDockAtTop,
            onToggleChange = { pendingDockAtTop = it },
            onApply = { checked ->
                toolbarButtonOptions.forEachIndexed { index, option ->
                    BrowserSettingsEngine.putProfileUiBoolean(
                        this, targetProfileId, "toolbar_button_${option.key}", checked[index]
                    )
                }
                BrowserSettingsEngine.putProfileUiString(
                    this, targetProfileId, "toolbar_dock_position", if (pendingDockAtTop) "top" else "bottom"
                )
                buildScreen()
            }
        )
    }

    private fun resetProfileToolbarOverrides(targetProfileId: String) {
        listOf("toolbar_layout", "more_position", "toolbar_dock_position").forEach { key ->
            BrowserSettingsEngine.putProfileUiString(this, targetProfileId, key, null)
        }
        toolbarButtonOptions.forEach { option ->
            BrowserSettingsEngine.putProfileUiBoolean(this, targetProfileId, "toolbar_button_${option.key}", null)
        }
        buildScreen()
    }

    private fun chooseMorePosition() {
        val labels = arrayOf("Top bar", "Bottom bar")
        val values = arrayOf("top", "bottom")
        showChoices("More button position", labels, values.indexOf(AppPrefs.string(this, "more_position", "top")).coerceAtLeast(0)) { index ->
            BrowserSettingsEngine.putGlobalString(this, "more_position", values[index]); buildScreen()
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

    private fun toolbarButtonsLabel(): String = "${toolbarButtonOptions.count { AppPrefs.bool(this, "toolbar_button_${it.key}", true) }}/${toolbarButtonOptions.size} · ${if (AppPrefs.string(this, "toolbar_dock_position", "bottom") == "top") "Top" else "Bottom"}"

    private fun chooseToolbarButtons() {
        var pendingDockAtTop = AppPrefs.string(this, "toolbar_dock_position", "bottom") == "top"
        val initial = BooleanArray(toolbarButtonOptions.size) { index ->
            AppPrefs.bool(this, "toolbar_button_${toolbarButtonOptions[index].key}", true)
        }
        showMultiSelectPopup(
            title = "Toolbar buttons",
            labels = toolbarButtonOptions.map { it.label },
            initial = initial,
            toggleLabel = "Place the button bar at the top",
            toggleChecked = AppPrefs.string(this, "toolbar_dock_position", "bottom") == "top",
            onToggleChange = { value -> pendingDockAtTop = value },
            onApply = { checked ->
                toolbarButtonOptions.forEachIndexed { index, option ->
                    BrowserSettingsEngine.putGlobalBoolean(this, "toolbar_button_${option.key}", checked[index])
                }
                BrowserSettingsEngine.putGlobalString(this, "toolbar_dock_position", if (pendingDockAtTop) "top" else "bottom")
                buildScreen()
            }
        )
    }

    private val moreToolOptions = BrowserMenuToolCatalog.all.map { MoreToolOption(it.key, it.label) }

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
                BrowserSettingsEngine.putGlobalBoolean(this, "more_tool_${option.key}", checked[index])
            }
            buildScreen()
        }
    }

    private fun profileToolsLabel(targetProfileId: String): String {
        val enabled = moreToolOptions.count { BrowserSettingsEngine.profileToolEnabled(this, targetProfileId, it.key) }
        return "$enabled of ${moreToolOptions.size} enabled"
    }

    private fun chooseProfileMenuTools(targetProfileId: String) {
        val initial = BooleanArray(moreToolOptions.size) { index ->
            BrowserSettingsEngine.profileToolEnabled(this, targetProfileId, moreToolOptions[index].key)
        }
        showMultiSelectPopup("Profile tools", moreToolOptions.map { it.label }, initial) { checked ->
            moreToolOptions.forEachIndexed { index, option ->
                BrowserSettingsEngine.putProfileToolEnabled(this, targetProfileId, option.key, checked[index])
            }
            buildScreen()
        }
    }

    private fun showMultiSelectPopup(
        title: String,
        labels: List<String>,
        initial: BooleanArray,
        toggleLabel: String? = null,
        toggleChecked: Boolean = false,
        onToggleChange: ((Boolean) -> Unit)? = null,
        onApply: (BooleanArray) -> Unit
    ) {
        MilaSurfaceEngine.showMultiSelect(
            context = this,
            anchor = selectionAnchor?.takeIf { it.isAttachedToWindow } ?: root,
            palette = palette,
            title = title,
            labels = labels,
            initial = initial,
            onApply = onApply,
            maxHeightDp = 540,
            toggleLabel = toggleLabel,
            toggleChecked = toggleChecked,
            onToggleChange = onToggleChange
        )
    }

    private fun chooseMoreTrigger() {
        val labels = arrayOf("Tap", "Long press", "Tap + long press")
        val values = arrayOf("tap", "long_press", "both")
        val legacyDefault = if (AppPrefs.bool(this, "more_long_press", false)) "both" else "tap"
        showChoices("More button behaviour", labels, values.indexOf(AppPrefs.string(this, "more_trigger", legacyDefault)).coerceAtLeast(0)) { index ->
            BrowserSettingsEngine.putGlobalString(this, "more_trigger", values[index])
            BrowserSettingsEngine.putGlobalBoolean(this, "more_long_press", values[index] == "both")
            buildScreen()
        }
    }

    private fun chooseProfileLongPress() {
        val labels = arrayOf("Show profile actions", "Open profile", "Disabled")
        val values = arrayOf("menu", "open", "off")
        showChoices("Profile long-press", labels, values.indexOf(AppPrefs.string(this, "profile_long_press_action", "menu")).coerceAtLeast(0)) { index ->
            BrowserSettingsEngine.putGlobalString(this, "profile_long_press_action", values[index])
            buildScreen()
        }
    }

    private fun chooseLinkLongPress() {
        val labels = arrayOf("Show link actions", "Open in new tab", "Open in background", "Copy link", "Share link", "Disabled")
        val values = arrayOf("menu", "open_tab", "open_background", "copy", "share", "off")
        showChoices("Link long-press", labels, values.indexOf(AppPrefs.string(this, "link_long_press_action", "menu")).coerceAtLeast(0)) { index ->
            BrowserSettingsEngine.putGlobalString(this, "link_long_press_action", values[index])
            buildScreen()
        }
    }

    private fun chooseGlobalSearch() {
        val engines = SearchEngineCatalog.engines
        val labels = engines.map { it.label }.toTypedArray()
        val values = engines.map { it.id }
        val selected = values.indexOf(SearchEngineCatalog.normalize(AppPrefs.string(this, "search_engine", SearchEngineCatalog.DEFAULT_ID)))
            .coerceAtLeast(0)
        showChoices("Search engine", labels, selected) { index ->
            BrowserSettingsEngine.putGlobalString(this, "search_engine", values[index])
            buildScreen()
        }
    }

    private fun chooseProfileSearch() {
        val engines = SearchEngineCatalog.engines
        val labels = (listOf("Use app default") + engines.map { it.label }).toTypedArray()
        val values = listOf("") + engines.map { it.id }
        val selected = values.indexOf(SearchEngineCatalog.normalizeOverride(profileOptions.searchEngine)).coerceAtLeast(0)
        showChoices("Search engine", labels, selected) { index ->
            updateProfile { copy(searchEngine = values[index]) }
            buildScreen()
        }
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
                        BrowserSettingsEngine.putGlobalString(this, "default_custom_user_agent", value.take(512))
                        BrowserSettingsEngine.putGlobalString(this, "default_user_agent", "custom")
                        buildScreen()
                    }
                }
            } else {
                BrowserSettingsEngine.putGlobalString(this, "default_custom_user_agent", "")
                BrowserSettingsEngine.putGlobalString(this, "default_user_agent", UserAgentCatalog.presets[index].id)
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
            hint = ""
            minLines = 4; maxLines = 8; gravity = Gravity.TOP
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            styleInput(this)
        }
        MilaSurfaceEngine.showMilaDialog(this, palette, "Blocked domains", input, listOf(
            MilaDialogAction("Cancel"),
            MilaDialogAction("Save", primary = true) {
                updateProfile { copy(blockedHosts = input.text.toString().trim().take(12000)) }
                buildScreen()
            }
        ))
    }

    private fun editCustomCss() {
        val input = EditText(this).apply {
            setText(profileOptions.customCss)
            hint = ""
            minLines = 5; maxLines = 12; gravity = Gravity.TOP
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            styleInput(this)
        }
        MilaSurfaceEngine.showMilaDialog(this, palette, "Custom CSS", input, listOf(
            MilaDialogAction("Clear") {
                updateProfile { copy(customCss = "") }
                buildScreen()
            },
            MilaDialogAction("Cancel"),
            MilaDialogAction("Save", primary = true) {
                updateProfile { copy(customCss = input.text.toString().take(12000)) }
                buildScreen()
            }
        ))
    }

    private fun chooseDefaultTextZoom() {
        val values = intArrayOf(75, 80, 85, 90, 95, 100, 105, 110, 115, 120, 125, 130, 140, 150)
        showChoices("Default text zoom", values.map { "$it%" }.toTypedArray(), values.indexOf(AppPrefs.int(this, "default_text_zoom", 100)).coerceAtLeast(0)) { index ->
            BrowserSettingsEngine.putGlobalInt(this, "default_text_zoom", values[index]); buildScreen()
        }
    }

    private fun chooseDefaultFontFamily() {
        val labels = BrowserFontCatalog.presets.map { it.label }.toTypedArray()
        val selected = BrowserFontCatalog.presets.indexOfFirst {
            it.id == AppPrefs.string(this, "default_font_family", "system")
        }.coerceAtLeast(0)
        showSingleColumnChoices("Default font family", labels, selected) { index ->
            BrowserSettingsEngine.putGlobalString(this, "default_font_family", BrowserFontCatalog.presets[index].id)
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
            if (targetProfileId == null) BrowserSettingsEngine.putGlobalString(this, "translation_language", code)
            else updateProfile { copy(translationLanguage = code) }
            buildScreen()
        }
    }

    private fun chooseDownloadSubfolder() {
        val input = EditText(this).apply {
            hint = ""
            setText(AppPrefs.string(this@SettingsActivity, "download_subfolder", ""))
            setSingleLine(true)
            styleInput(this)
        }
        MilaSurfaceEngine.showMilaDialog(this, palette, "Download folder", input, listOf(
            MilaDialogAction("Cancel"),
            MilaDialogAction("Save", primary = true) {
                val cleaned = input.text.toString().trim().split('/').filter { it.isNotBlank() && it != "." && it != ".." }
                    .map { it.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().take(32) }
                    .filter { it.isNotBlank() }.take(2).joinToString("/")
                BrowserSettingsEngine.putGlobalString(this, "download_subfolder", cleaned)
                buildScreen()
            }
        ))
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
        MilaSurfaceEngine.showMilaDialog(this, palette, title, input, listOf(
            MilaDialogAction("Cancel"),
            MilaDialogAction("Save", primary = true) { onSave(input.text.toString().trim()) }
        ))
    }

    private fun showSingleColumnChoices(title: String, labels: Array<String>, selected: Int, onSelect: (Int) -> Unit) {
        if (labels.isEmpty()) return
        val anchor = selectionAnchor ?: root
        val choices = labels.mapIndexed { index, label ->
            UiKit.FloatingMenuItem(
                title = label,
                icon = selectionIconFor(title, index, label),
                action = { onSelect(index) },
                checked = index == selected,
                section = title
            )
        }
        MilaSurfaceEngine.showMenu(this, anchor, palette, choices,
            widthDp = 270, maxHeightDp = 470, heading = title)
    }

    private fun selectionIconFor(title: String, index: Int, label: String): Int =
        IconCatalog.forChoice(title, index, label)

    private fun showChoices(title: String, labels: Array<String>, selected: Int, onSelect: (Int) -> Unit) {
        val anchor = selectionAnchor ?: root
        MilaSurfaceEngine.showSelection(
            context = this,
            anchor = anchor,
            palette = palette,
            title = title,
            labels = labels.toList(),
            selectedIndex = selected,
            onSelect = onSelect,
            maxHeightDp = 460
        )
    }

    private fun styleInput(input: EditText) {
        MilaTypographySystem.apply(input, this@SettingsActivity, 15f)
        input.setTextColor(palette.material3Colors.onSurface)
        input.setHintTextColor(palette.material3Colors.onSurfaceVariant)
        input.setPadding(dp(15), dp(12), dp(15), dp(12))
        input.background = UiKit.inputBackground(this, palette, 14f)
        input.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.TRANSPARENT)
    }

    private fun tabLayoutLabel(): String = when (BrowserTabSwitcherPolicy.layout(
        AppPrefs.string(this, "tab_layout", ""), AppPrefs.string(this, "tab_style", "comfortable")
    )) {
        "grid" -> "Grid cards"
        "compact" -> "Compact rows"
        else -> "List rows"
    }

    private fun tabSortLabel(): String = when (BrowserTabSwitcherPolicy.sort(AppPrefs.string(this, "tab_sort", "recent"))) {
        "oldest" -> "Oldest first"
        "title" -> "Title"
        "domain" -> "Website"
        "group" -> "Group"
        else -> "Most recent"
    }

    private fun tabLayoutLabel(value: String): String = when (BrowserTabSwitcherPolicy.layout(value)) {
        "grid" -> "Grid cards"
        "compact" -> "Compact rows"
        else -> "List rows"
    }

    private fun tabSortLabel(value: String): String = when (BrowserTabSwitcherPolicy.sort(value)) {
        "oldest" -> "Oldest first"
        "title" -> "Title"
        "domain" -> "Website"
        "group" -> "Group"
        else -> "Most recent"
    }

    private fun chooseProfileTabLayout() {
        val labels = arrayOf("Grid cards", "List rows", "Compact rows")
        val values = BrowserTabSwitcherPolicy.layouts
        showChoices("Profile tab preview layout", labels, values.indexOf(profileOptions.tabSwitcherLayout).coerceAtLeast(0)) { index ->
            updateProfile { copy(tabSwitcherLayout = values[index]) }
            buildScreen()
        }
    }

    private fun chooseProfileTabSort() {
        val labels = arrayOf("Most recent", "Oldest first", "Title", "Website", "Group")
        val values = BrowserTabSwitcherPolicy.sorts
        showChoices("Profile tab sorting", labels, values.indexOf(profileOptions.tabSortOrder).coerceAtLeast(0)) { index ->
            updateProfile { copy(tabSortOrder = values[index]) }
            buildScreen()
        }
    }

    private fun chooseTabStyle() {
        val labels = arrayOf("Grid cards", "List rows", "Compact rows")
        val values = BrowserTabSwitcherPolicy.layouts
        val selected = values.indexOf(BrowserTabSwitcherPolicy.layout(
            AppPrefs.string(this, "tab_layout", ""), AppPrefs.string(this, "tab_style", "comfortable")
        )).coerceAtLeast(0)
        showChoices("Tab switcher layout", labels, selected) { index ->
            BrowserSettingsEngine.putGlobalString(this, "tab_layout", values[index])
            BrowserSettingsEngine.putGlobalString(this, "tab_style", if (values[index] == "compact") "compact" else "comfortable")
            buildScreen()
        }
    }

    private fun chooseTabSort() {
        val labels = arrayOf("Most recent", "Oldest first", "Title", "Website", "Group")
        val values = BrowserTabSwitcherPolicy.sorts
        val selected = values.indexOf(BrowserTabSwitcherPolicy.sort(AppPrefs.string(this, "tab_sort", "recent"))).coerceAtLeast(0)
        showChoices("Tab sorting", labels, selected) { index ->
            BrowserSettingsEngine.putGlobalString(this, "tab_sort", values[index])
            buildScreen()
        }
    }


    private fun setGlobal(key: String, value: Boolean) {
        BrowserSettingsEngine.putGlobalBoolean(this, key, value)
    }

    private fun confirmClearBrowserCache() {
        MilaSurfaceEngine.showConfirmDialog(this, palette, "Clear browser cache?", "Clear cache", onConfirm = {
            (application as MilaApplication).clearBrowserCache(this) { cleared ->
                Toast.makeText(this, if (cleared) "Browser cache cleared" else "Could not clear browser cache", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun confirmClearAll() {
        MilaSurfaceEngine.showConfirmDialog(this, palette, "Clear all browsing data?", "Clear", destructive = true, onConfirm = {
            val app = application as MilaApplication
            val profiles = Profiles.all(this)
            if (profiles.isEmpty()) Toast.makeText(this, "No profile data to clear", Toast.LENGTH_SHORT).show()
            else {
                val remaining = java.util.concurrent.atomic.AtomicInteger(profiles.size)
                val allSucceeded = java.util.concurrent.atomic.AtomicBoolean(true)
                profiles.forEach { profile ->
                    app.clearProfileData(profile.id, onResult = { success ->
                        if (!success) allSucceeded.set(false)
                        if (remaining.decrementAndGet() == 0) runOnUiThread {
                            Toast.makeText(
                                this,
                                if (allSucceeded.get()) "Browsing data cleared" else "Some profile data could not be cleared",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    })
                }
            }
        })
    }

    private fun confirmClearProfile() {
        val id = profileId ?: return
        MilaSurfaceEngine.showConfirmDialog(this, palette, "Clear this profile?", "Clear", destructive = true, onConfirm = {
            (application as MilaApplication).clearProfileData(id, onResult = { success ->
                runOnUiThread {
                    if (success) {
                        Toast.makeText(this, "Profile data cleared", Toast.LENGTH_SHORT).show()
                        finish()
                    } else {
                        Toast.makeText(this, "Could not clear all profile data. Its storage assignment was kept.", Toast.LENGTH_LONG).show()
                    }
                }
            })
        })
    }

    private fun confirmResetProfile() {
        MilaSurfaceEngine.showConfirmDialog(this, palette, "Reset settings?", "Reset", destructive = true, onConfirm = {
            val id = profileId ?: return@showConfirmDialog
            BrowserSettingsEngine.resetProfile(this, id)
            profileOptions = BrowserSettingsEngine.readProfile(this, id)
            buildScreen()
        })
    }

    private fun confirmResetSettings() {
        MilaSurfaceEngine.showConfirmDialog(this, palette, "Reset settings?", "Reset", destructive = true, onConfirm = {
            listOf("theme", "accent_hex", "search_engine", "custom_search_url").forEach { BrowserSettingsEngine.putGlobalString(this, it, "") }
            BrowserSettingsEngine.putGlobalString(this, "home_wallpaper", "")
            BrowserSettingsEngine.putGlobalString(this, "toolbar_layout", "top")
            BrowserSettingsEngine.putGlobalString(this, "toolbar_style", "pill")
            BrowserSettingsEngine.putGlobalString(this, "gradient_preset", "aurora")
            BrowserSettingsEngine.putGlobalInt(this, "toolbar_height_dp", 48)
            BrowserSettingsEngine.putGlobalInt(this, "toolbar_icon_size_dp", 34)
            BrowserSettingsEngine.putGlobalInt(this, "toolbar_corner_dp", 28)
            BrowserSettingsEngine.putGlobalInt(this, "tab_preview_height_dp", 120)
            BrowserSettingsEngine.putGlobalInt(this, "tab_preview_width_dp", 168)
            BrowserSettingsEngine.putGlobalString(this, "tab_layout", "list")
            BrowserSettingsEngine.putGlobalString(this, "tab_sort", "recent")
            BrowserSettingsEngine.putGlobalString(this, "tab_style", "comfortable")
            BrowserSettingsEngine.putGlobalString(this, "toolbar_dock_position", "bottom")
            BrowserSettingsEngine.putGlobalString(this, "more_position", "top")
            toolbarButtonOptions.forEach { BrowserSettingsEngine.putGlobalBoolean(this, "toolbar_button_${it.key}", true) }
            listOf("accent", "density", "app_text_scale", "default_text_zoom", "last_manual_accent").forEach { key ->
                BrowserSettingsEngine.putGlobalInt(this, key, when (key) {
                    "app_text_scale", "default_text_zoom" -> 100
                    "density" -> 1
                    "last_manual_accent" -> 5
                    else -> if (key == "accent" && Build.VERSION.SDK_INT >= 31) Palette.DYNAMIC_ACCENT_INDEX else 5
                })
            }
            BrowserSettingsEngine.putGlobalString(this, "default_cache", "default")
            BrowserSettingsEngine.putGlobalString(this, "default_font_family", "system")
            BrowserSettingsEngine.putGlobalString(this, "translation_language", "en")
            BrowserSettingsEngine.putGlobalString(this, "download_subfolder", "")
            BrowserSettingsEngine.putGlobalBoolean(this, "system_autofill", true)
            BrowserSettingsEngine.putGlobalBoolean(this, "default_desktop", false)
            BrowserSettingsEngine.putGlobalBoolean(this, "restore_last_session", true)
            BrowserSettingsEngine.putGlobalBoolean(this, "search_suggestions", true)
            BrowserSettingsEngine.putGlobalInt(this, "warm_background_tabs", 5)
            BrowserSettingsEngine.putGlobalBoolean(this, "accessibility_bold_text", false)
            BrowserSettingsEngine.putGlobalBoolean(this, "accessibility_high_contrast", false)
            BrowserSettingsEngine.putGlobalBoolean(this, "accessibility_large_targets", false)
            BrowserSettingsEngine.putGlobalString(this, "default_user_agent", "android_chrome")
            BrowserSettingsEngine.putGlobalString(this, "default_custom_user_agent", "")
            BrowserSettingsEngine.putGlobalInt(this, "max_tabs", 5)
            BrowserSettingsEngine.putGlobalBoolean(this, "dynamic_color", Build.VERSION.SDK_INT >= 31)
            BrowserSettingsEngine.putGlobalBoolean(this, "keep_background_tabs", true)
            BrowserSettingsEngine.putGlobalBoolean(this, "restore_tabs", true)
            BrowserSettingsEngine.putGlobalBoolean(this, "open_links_background", false)
            listOf("default_js", "default_images", "default_cookies", "default_thirdparty", "default_safe", "default_popups", "default_autoplay", "default_trackers", "default_dark_pages", "default_zoom_controls").forEach { BrowserSettingsEngine.putGlobalBoolean(this, it, keyDefault(it)) }
            recreate()
        })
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

    private fun searchLabel(value: String) = SearchEngineCatalog.label(value)
    private fun shortUrl(value: String): String = value.removePrefix("https://").removePrefix("http://").let { if (it.length > 28) it.take(25) + "…" else it }
    private fun toolbarLayoutLabel() = when (BrowserToolbarEngine.resolve(AppPrefs.string(this, "toolbar_layout", "top"), emptySet(), "top", false).mode) { "buttons" -> "Button bar"; "split" -> "Split bar"; else -> "Top bar" }
    private fun themeLabel() = when (AppPrefs.string(this, "theme", "system")) { "light" -> "Light"; "dark" -> "Dark"; "amoled" -> "AMOLED"; else -> "System" }
    private fun accentLabel(): String {
        if (Build.VERSION.SDK_INT >= 31 && AppPrefs.bool(this, "dynamic_color", false)) return "System"
        return Palette.ACCENT_NAMES[AppPrefs.int(this, "accent", 0).coerceIn(Palette.ACCENT_NAMES.indices)]
    }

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
