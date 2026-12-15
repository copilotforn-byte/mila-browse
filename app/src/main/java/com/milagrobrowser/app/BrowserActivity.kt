package com.milagrobrowser.app

import com.milagrobrowser.core.*

import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewAssetLoader
import java.io.File
import java.io.ByteArrayInputStream
import android.webkit.URLUtil
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider

private class MilaBrowserWebView(context: Context) : WebView(context) {
    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

open class BrowserActivity : MilaActivity(), ProfileSessionOwner {
    override fun softInputAdjustment(): Int =
        android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING

    companion object {
        const val EXTRA_PROFILE_ID = "profile_id"
        const val EXTRA_PROFILE_NAME = "profile_name"
        const val EXTRA_PRIVATE = "private_session"
        private const val FILE_PICKER_REQUEST = 9410
        private const val WEB_PERMISSION_REQUEST = 9411
        private const val GEO_PERMISSION_REQUEST = 9412
        private const val BOOKMARK_IMPORT_REQUEST = 9413
        private const val BOOKMARK_EXPORT_REQUEST = 9414
        private const val DOWNLOAD_PERMISSION_REQUEST = 9415
        private const val INSTALL_SOURCE_REQUEST = 9416
        internal const val MAX_OPEN_TABS = MilaBrowserLimits.MAX_TABS_PER_PROFILE
        private const val MAX_BACKGROUND_WARM_TABS = MilaBrowserLimits.MAX_WARM_BACKGROUND_TABS
        private const val HOME_ALIAS = "mila://home"
        private const val HOME_ASSET_URL = "https://appassets.androidplatform.net/assets/home/index.html?v=090"
    }



    private lateinit var profileId: String
    private lateinit var profileName: String
    private var isPrivateSession = false
    private var useNativeWebViewProfile = false
    override val profileSessionId: String get() = profileId
    private lateinit var palette: Palette
    private lateinit var webContainer: FrameLayout
    private lateinit var tabsButton: ImageView
    private var moreButtonView: ImageView? = null
    private var tabCountDrawable: ChromeTabCountDrawable? = null
    private lateinit var backButton: ImageView
    private lateinit var forwardButton: ImageView
    private lateinit var address: EditText
    private var profileIllustrationView: ImageView? = null
    private lateinit var progress: ProgressBar
    private var desktopTabsHost: LinearLayout? = null
    private var desktopTabsSignature = ""
    private var adaptiveLayoutSpec = BrowserLayoutPolicy.resolve(400, 800, false, false)
    private val browserEngine = MilaBrowserEngine<BrowserTab>(
        HOME_ALIAS,
        HOME_ASSET_URL,
        "https://appassets.androidplatform.net/assets/home/",
        MAX_OPEN_TABS,
        MAX_BACKGROUND_WARM_TABS
    )
    private val navigationState get() = browserEngine.navigation
    private val tabs: List<BrowserTab> get() = browserEngine.tabs.tabs
    private var activeTab: BrowserTab?
        get() = browserEngine.tabs.activeTab
        set(value) = browserEngine.select(value)
    private var options = BrowserOptions()
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private val pendingCaptureFiles = linkedMapOf<Uri, File>()
    private val pendingBrowserDownloads = ArrayDeque<MilaBrowserDownloadRequest>()
    private var pendingWebPermission: PermissionRequest? = null
    private var pendingGeoCallback: GeolocationPermissions.Callback? = null
    private var pendingGeoOrigin: String? = null
    private var pendingGeoRememberDecision = false
    private var pendingWebPermissionOrigin: String? = null
    private var pendingWebPermissionCapabilities: Set<String> = emptySet()
    private var profileLoadingOverlay: View? = null
    private var profileLoadingContent: View? = null
    private var profileLoadingShell: FrameLayout? = null
    private var firstProfileDocumentVisible = false
    private var activeFloatingMenu: PopupWindow? = null
    private var addressSuggestionPopup: PopupWindow? = null
    private var pendingAddressSuggestion: Runnable? = null
    private var addressNavigationQueued = false
    private var bookmarkFolderFilter: String? = null
    private var tabGroupFilter: String? = null
    private val rendererRecoveryHandler = Handler(Looper.getMainLooper())
    private val rendererRecoveryGate = BrowserRendererRecoveryGate()
    private val rendererRecoveryTasks = mutableMapOf<String, Runnable>()
    private var rendererRecoveryOverlay: View? = null
    private var rendererRecoveryTabId: String? = null
    // WebView calls shouldInterceptRequest from a Chromium worker thread. A nullable,
    // volatile reference makes the callback safe during startup/teardown and prevents
    // a lateinit read from crashing a profile before local assets are prepared.
    @Volatile private var assetLoader: WebViewAssetLoader? = null
    private lateinit var offlineDirectory: File
    private var loadedScriptRevision: Long = -1L
    private var toolbarLayoutApplied = "top"
    private var morePositionApplied = "top"
    private var toolbarDockPositionApplied = "bottom"
    private var toolbarButtonsApplied = ""
    private var toolbarAppearanceApplied = ""
    private var accessibilityUiApplied = ""
    private fun accessibilityUiSignature(): String = listOf(
        "app_animations_enabled", "accessibility_bold_text", "accessibility_high_contrast", "accessibility_large_targets"
    ).joinToString("|") { key -> AppPrefs.bool(this, key, false).toString() }
    private var activityResumed = false
    private val rendererPool = BrowserRendererPool(MAX_BACKGROUND_WARM_TABS)
    private var backgroundWarmLimit = MAX_BACKGROUND_WARM_TABS
    private fun configuredBackgroundWarmLimit(): Int =
        AppPrefs.int(this, "warm_background_tabs", browserEngine.maximumWarmBackgroundTabs)
            .coerceIn(0, browserEngine.maximumWarmBackgroundTabs)
    private var lastUsedClock = System.currentTimeMillis()
    private val newTabCreationGate = MilaTabCreationGate()
    private var fullscreenView: View? = null
    private var fullscreenContainer: FrameLayout? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var previousRequestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var previousSystemUiVisibility = 0
    private var fullscreenKeepScreenOnOriginal = false
    private var pendingInstallUri: Uri? = null
    private var pendingInstallName: String? = null
    private var waitingForInstallPermission = false
    private var connectivityCallback: ConnectivityManager.NetworkCallback? = null
    private var hasValidatedInternet = false
    private var offlineOverlay: View? = null

    @android.annotation.SuppressLint("RequiresFeature")
    override fun onCreate(savedInstanceState: Bundle?) {
        Palette.migrateLegacySystemAccentIndex(this)
        val launchProfileId = intent.getStringExtra(EXTRA_PROFILE_ID).orEmpty()
        val launchingPrivate = intent.getBooleanExtra(EXTRA_PRIVATE, false)
        val launchAccent = if (launchingPrivate) null
            else Profiles.all(this).firstOrNull { it.id == launchProfileId }?.colorIndex
        setTheme(if (Palette.isDarkMode(this)) R.style.AppTheme_Internal_Dark else R.style.AppTheme_Internal_Light)
        UiKit.applyAccentTheme(this, launchAccent)
        super.onCreate(savedInstanceState)
        // Keep the browser chrome anchored to the actual window; never resize it to the IME.
        window.setSoftInputMode(BrowserChromeLayoutPolicy.softInputAdjustment())
        val expectedPrivate = launchingPrivate
        val app = application as MilaApplication
        val requestedSlot = intent.getIntExtra(ProfileProcessSlots.EXTRA_PROFILE_SLOT, -1)
        // A stale/corrupt slot index must not crash Activity creation before the
        // normal browser-startup error path can report it. Never repair or move the
        // stored assignment here: the dashboard owns the guarded routing decision.
        val nativeAvailable = app.supportsWebViewProfiles()
        val storageRoute = runCatching {
            MilaProfileStorageEngine.resolveBrowserEntry(
                context = this,
                profileId = launchProfileId,
                privateSession = expectedPrivate,
                requestedSlot = requestedSlot,
                nativeAvailable = nativeAvailable
            )
        }.getOrElse { error ->
            android.util.Log.e("MilaProfileRoute", "Profile storage assignment is inconsistent for $launchProfileId", error)
            Toast.makeText(
                this,
                error.message?.takeIf(String::isNotBlank) ?: "Profile storage is unavailable. Website data was left untouched.",
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }
        val nativeProfilesAvailable = storageRoute === MilaProfileStorageEngine.Route.NamedWebViewProfile
        android.util.Log.i(
            "MilaProfileRoute",
            "Browser entry: profile=$launchProfileId class=${javaClass.simpleName} process=${android.app.Application.getProcessName()} requestedSlot=$requestedSlot route=${storageRoute::class.simpleName}"
        )
        val expectedSlot = when (storageRoute) {
            MilaProfileStorageEngine.Route.NamedWebViewProfile -> null
            is MilaProfileStorageEngine.Route.IsolatedProcess -> if (expectedPrivate) null else {
                storageRoute.existingSlot ?: runCatching {
                    MilaProfileStorageEngine.reserveProcessSlot(this, launchProfileId)
                }.getOrElse { error ->
                    Toast.makeText(this, error.message ?: "Profile storage unavailable", Toast.LENGTH_LONG).show()
                    finish()
                    return
                }
            }
        }
        val expectedComponent = expectedSlot?.let(ProfileProcessSlots::activityClassName)
        val processIsCorrect = when {
            nativeProfilesAvailable -> javaClass == BrowserActivity::class.java
            expectedPrivate -> ProfileProcessSlots.isPrivateProcess()
            expectedSlot != null -> javaClass.name == expectedComponent && ProfileProcessSlots.currentProcessSlot() == expectedSlot
            else -> false
        }
        if (!processIsCorrect) {
            android.util.Log.e(
                "MilaProfileRoute",
                "Wrong browser process for $launchProfileId: class=${javaClass.name}, expected=$expectedComponent, processSlot=${ProfileProcessSlots.currentProcessSlot()}, expectedSlot=$expectedSlot"
            )
            val redirect = when {
                nativeProfilesAvailable -> Intent(this, BrowserActivity::class.java)
                expectedPrivate -> Intent(this, PrivateBrowserActivity::class.java)
                else -> expectedComponent?.let { Intent().setClassName(this, it) }
            }
            if (redirect == null) {
                Toast.makeText(this, "Could not assign an isolated browser process to this profile", Toast.LENGTH_LONG).show()
                finish()
                return
            }
            redirect.action = intent.action ?: Intent.ACTION_VIEW
            redirect.data = intent.data ?: if (expectedPrivate) "milabrowse://private/${java.util.UUID.randomUUID()}".toUri()
                else "milabrowse://profile/${android.net.Uri.encode(launchProfileId)}".toUri()
            redirect.putExtras(intent)
            if (!nativeProfilesAvailable && expectedSlot != null) redirect.putExtra(ProfileProcessSlots.EXTRA_PROFILE_SLOT, expectedSlot)
            redirect.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            finish()
            runCatching { startActivity(redirect) }.onFailure {
                android.util.Log.e("MilaBrowse", "Could not route profile to its isolated process", it)
            }
            return
        }
        isPrivateSession = intent.getBooleanExtra(EXTRA_PRIVATE, false)
        useNativeWebViewProfile = nativeProfilesAvailable
        profileId = if (isPrivateSession) "mila_private_" + java.util.UUID.randomUUID().toString().replace("-", "")
            else intent.getStringExtra(EXTRA_PROFILE_ID).orEmpty()
        profileName = if (isPrivateSession) "Private" else intent.getStringExtra(EXTRA_PROFILE_NAME).orEmpty()
        title = profileName.ifBlank { "Mila Browse" }
        setTaskBrand(title.toString())
        setBackHandler(::handleBackGesture, dismissImeFirst = false)
        if (profileId.isBlank() || (!isPrivateSession && Profiles.all(this).none { it.id == profileId })) {
            android.util.Log.e("MilaProfileRoute", "Rejecting browser launch: profile metadata missing for $profileId")
            finish()
            return
        }
        palette = Palette.from(this, launchAccent)
        UiKit.applyWindow(window, palette)
        showProfileBootstrap()
        app.registerSessionOwner(this)
        val prepare = {
            if (!isFinishing && !isDestroyed) {
                try {
                    if (useNativeWebViewProfile) {
                        MilaProfileStorageEngine.pinNamedStorage(this, profileId)
                    } else {
                        val ownsStorage = if (isPrivateSession) {
                            ProfileProcessSlots.isPrivateProcess()
                        } else {
                            val expected = intent.getIntExtra(ProfileProcessSlots.EXTRA_PROFILE_SLOT, -1)
                            val assigned = MilaProfileStorageEngine.existingProcessSlot(this@BrowserActivity, profileId)
                            MilaProfileStorageEngine.ownsProcessSlot(
                                requestedSlot = expected,
                                currentProcessSlot = ProfileProcessSlots.currentProcessSlot(),
                                assignedProfileSlot = assigned
                            )
                        }
                        check(ownsStorage) { "Browser process does not own the requested profile storage slot" }
                    }
                    val offlineRoot = if (isPrivateSession) cacheDir else filesDir
                    val offlinePath = if (isPrivateSession) "MilaPrivate/$profileId" else "Offline/$profileId"
                    offlineDirectory = File(offlineRoot, offlinePath).apply { mkdirs() }
                    val profileWallpaperRoot = File(filesDir, "ProfileWallpapers").apply { mkdirs() }
                    val appWallpaperRoot = MilaWallpaperEngine.appDirectory(this)
                    assetLoader = WebViewAssetLoader.Builder()
                        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
                        .addPathHandler("/offline/", WebViewAssetLoader.InternalStoragePathHandler(this, offlineDirectory))
                        .addPathHandler("/profile-wallpapers/", WebViewAssetLoader.InternalStoragePathHandler(this, profileWallpaperRoot))
                        .addPathHandler("/app-wallpapers/", WebViewAssetLoader.InternalStoragePathHandler(this, appWallpaperRoot))
                        .build()
                    options = effectiveProfileOptions()
                    palette = Palette.from(this, profileAccentIndex(), options.gradientPreset, options.tintStrengthIndex)
                    UiKit.applyWindow(window, palette)
                    android.util.Log.i(
                        "MilaProfileRoute",
                        "Browser storage ready: profile=$profileId backend=${if (useNativeWebViewProfile) "named" else "process-slot"} process=${android.app.Application.getProcessName()}"
                    )
                    buildBrowser()
                    openInitialTab()
                } catch (error: Exception) {
                    android.util.Log.e("MilaBrowse", "Could not prepare profile browser: $profileId", error)
                    Toast.makeText(this, "Could not open this profile. Check Android System WebView and try again.", Toast.LENGTH_LONG).show()
                    if (tabs.isNotEmpty()) releaseSessionsForDataClear()
                    finish()
                }
            }
        }
        app.afterWebViewStartup {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (isPrivateSession) {
                    app.beginPrivateSession(this) { success ->
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            if (success) prepare() else {
                                Toast.makeText(this, "Private browsing storage could not be cleared. It was not opened.", Toast.LENGTH_LONG).show()
                                finish()
                            }
                        }
                    }
                } else prepare()
            }
        }
    }

    private fun showProfileBootstrap() {
        firstProfileDocumentVisible = false
        // Keep the full profile-opening surface black while the isolated WebView
        // profile starts. The shared artwork itself has transparency; only the
        // adaptive launcher icon supplies a white tile.
        window.setBackgroundDrawable(Color.BLACK.toDrawable())
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val mark = UiKit.brandLogo(this).apply { contentDescription = "" }
        root.addView(mark, FrameLayout.LayoutParams(
            dp(MilaDesignTokens.Size.BRAND_LOGO_SIZE), dp(MilaDesignTokens.Size.BRAND_LOGO_SIZE), Gravity.CENTER
        ))
        profileLoadingOverlay = root
        setContentView(root)
    }

    private fun createProfileLoadingOverlay(): View = FrameLayout(this).apply {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        isFocusable = true
        addView(UiKit.brandLogo(this@BrowserActivity).apply { contentDescription = "" },
            FrameLayout.LayoutParams(
                dp(MilaDesignTokens.Size.BRAND_LOGO_SIZE), dp(MilaDesignTokens.Size.BRAND_LOGO_SIZE), Gravity.CENTER
            ))
    }

    private fun hideProfileLoadingOverlay() {
        firstProfileDocumentVisible = true
        profileLoadingContent?.alpha = 1f
        profileLoadingShell?.setBackgroundColor(palette.material3Colors.background)
        profileLoadingOverlay?.let { overlay ->
            (overlay.parent as? android.view.ViewGroup)?.removeView(overlay)
        }
        profileLoadingOverlay = null
        profileLoadingContent = null
        profileLoadingShell = null
        if (::webContainer.isInitialized) webContainer.invalidate()
    }

    private fun refreshUserScriptsWithoutReload(tab: BrowserTab) {
        val view = tab.existingView ?: return
        installUserScripts(tab, view)
        val url = view.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return
        if (!options.javaScript || isAuthenticationOrVerificationPage(url)) return
        tab.executedScripts.clear()
        injectUserScripts(tab, view, url, "document-start", includeNative = true)
        injectUserScripts(tab, view, url, "document-end", includeNative = true)
        view.post {
            if (!isFinishing && !isDestroyed && tab.existingView === view && view.url == url) {
                injectUserScripts(tab, view, url, "document-idle", includeNative = true)
                applyWebsiteOptimization(view)
            }
        }
    }

    private fun applyWebsiteOptimization(view: WebView) {
        if (!options.javaScript) return
        val script = WebsiteOptimizationEngine.script(options)
        runCatching { view.evaluateJavascript(script, null) }
            .onFailure { android.util.Log.w("MilaBrowse", "Could not apply website optimization to the active document", it) }
    }

    private fun currentAdaptiveLayoutSpec(): BrowserLayoutSpec {
        val devices = InputDevice.getDeviceIds().map { deviceId -> InputDevice.getDevice(deviceId) }.filterNotNull()
        val hasMouse = devices.any { (it.sources and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE }
        val hasKeyboard = resources.configuration.keyboard != Configuration.KEYBOARD_NOKEYS ||
            devices.any { (it.sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD }
        return BrowserLayoutPolicy.resolve(
            resources.configuration.screenWidthDp,
            resources.configuration.screenHeightDp,
            hasHardwareKeyboard = hasKeyboard,
            hasMouse = hasMouse
        )
    }

    private fun resolvedToolbarLayout(): String = (if (::profileId.isInitialized && !isPrivateSession) {
        BrowserSettingsEngine.profileUiString(this, profileId, "toolbar_layout", AppPrefs.string(this, "toolbar_layout", "top"))
    } else AppPrefs.string(this, "toolbar_layout", "top")).ifBlank { "top" }

    private fun resolvedMorePosition(): String = if (::profileId.isInitialized && !isPrivateSession) {
        BrowserSettingsEngine.profileUiString(this, profileId, "more_position", AppPrefs.string(this, "more_position", "top"))
    } else AppPrefs.string(this, "more_position", "top")

    private fun resolvedToolbarDockPosition(): String = if (::profileId.isInitialized && !isPrivateSession) {
        BrowserSettingsEngine.profileUiString(this, profileId, "toolbar_dock_position", AppPrefs.string(this, "toolbar_dock_position", "bottom"))
    } else AppPrefs.string(this, "toolbar_dock_position", "bottom")

    private fun isToolbarButtonEnabled(key: String): Boolean {
        val appDefault = AppPrefs.bool(this, "toolbar_button_$key", true)
        return if (::profileId.isInitialized && !isPrivateSession) {
            BrowserSettingsEngine.profileUiBoolean(this, profileId, "toolbar_button_$key", appDefault)
        } else appDefault
    }

    private fun buildBrowser() {
        adaptiveLayoutSpec = currentAdaptiveLayoutSpec()
        desktopTabsSignature = ""
        val enabledToolbarButtons = listOf("back", "forward", "tabs", "home", "new_tab")
            .filter(::isToolbarButtonEnabled).toSet()
        val toolbarPlan = BrowserToolbarEngine.resolve(
            requestedMode = resolvedToolbarLayout(),
            enabledButtons = enabledToolbarButtons,
            morePosition = resolvedMorePosition(),
            desktopInputMode = adaptiveLayoutSpec.desktopInputMode,
            dockPosition = resolvedToolbarDockPosition()
        )
        toolbarLayoutApplied = resolvedToolbarLayout()
        morePositionApplied = resolvedMorePosition()
        toolbarDockPositionApplied = resolvedToolbarDockPosition()
        toolbarButtonsApplied = toolbarButtonsPreferenceSignature()
        toolbarAppearanceApplied = toolbarAppearanceSignature()
        accessibilityUiApplied = accessibilityUiSignature()
        val profile = Profiles.all(this).firstOrNull { it.id == profileId }
        val profileMark = ImageView(this).apply {
            UiKit.configureFavicon(this, 36)
            imageTintList = null
            if (isPrivateSession) {
                UiKit.bindSystemGlyph(
                    this, R.drawable.ic_incognito, palette, MilaIconRole.APP_ARTWORK,
                    palette.material3Colors.primary, "Private browsing"
                )
                background = Color.TRANSPARENT.toDrawable()
            } else {
                setImageDrawable(null)
                UiKit.configureFavicon(this, 36)
                profile?.let { selected ->
                    val vector = ProfileIconCatalog.vectorDrawable(selected.icon)
                    if (vector != null) {
                        UiKit.bindSystemGlyph(
                            this, vector, palette, MilaIconRole.APP_ARTWORK,
                            palette.material3Colors.primary,
                            profile.iconTitle?.takeIf(String::isNotBlank) ?: profile.title + " icon",
                            contentPaddingDp = 8
                        )
                    } else {
                        val source = selected.iconUri?.takeIf(String::isNotBlank) ?: ProfileIconCatalog.faviconUrl(selected.icon)
                        ProfileImageLoader.load(this@BrowserActivity, source, this, placeholderTint = palette.material3Colors.primary)
                    }
                }
            }
            contentDescription = if (isPrivateSession) "Private browsing" else profile?.iconTitle?.takeIf(String::isNotBlank) ?: profile?.title ?: "Profile"
            setOnClickListener { if (isPrivateSession) loadHome() else showDashboard() }
        }
        profileIllustrationView = profileMark
        address = MilaComponents.searchField(this, palette, "Search or enter URL").apply {
            id = R.id.browser_address
            background = UiKit.inputBackground(this@BrowserActivity, palette, 24f)
            setSingleLine(true)
            ellipsize = android.text.TextUtils.TruncateAt.END
            MilaTypographySystem.apply(this, this@BrowserActivity, if (MilaAdaptiveLayoutPolicy.isNarrowBrowser(resources.configuration.screenWidthDp)) 12.5f else 14f)
            setPadding(dp(9), 0, dp(7), 0)
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSelectAllOnFocus(true)
            setOnFocusChangeListener { _, focused ->
                if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) android.util.Log.d(
                    "MilaAddress",
                    "focus profile=$profileId focused=$focused hasWindowFocus=${hasWindowFocus()} tab=${activeTab?.sessionId.orEmpty()}"
                )
                val current = activeTab ?: return@setOnFocusChangeListener
                val shown = when {
                    current.url == HOME_ALIAS -> ""
                    focused -> current.url
                    else -> displayTitle(current)
                }
                if (text.toString() != shown) setText(shown)
                // Preserve the 0.20.83 keyboard interaction: focus places the caret
                // at the end of the current address/title. The user's next typing,
                // cursor movement and IME action remain under normal EditText control.
                if (focused) setSelection(text.length)
            }
            // A normal tap should focus/select the address for typing. Copy, clear and
            // select-all actions belong to the explicit long-press affordance.
            setOnLongClickListener { showAddressActions(); true }
            setOnEditorActionListener { _, actionId, event ->
                // Gboard may submit GO with an editor action or an Enter key event.
                // Queue navigation after the IME callback returns: clearing focus or
                // dismissing suggestions inside sendKeyEvent can invalidate the active
                // InputConnection before Android finishes dispatching the key.
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER
                val submit = actionId == EditorInfo.IME_ACTION_GO ||
                    actionId == EditorInfo.IME_ACTION_DONE ||
                    actionId == EditorInfo.IME_ACTION_SEARCH || enter
                if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) android.util.Log.d(
                    "MilaAddress",
                    "editor profile=$profileId actionId=$actionId key=${event?.keyCode} action=${event?.action} focused=${address.hasFocus()} chars=${text?.length ?: 0}"
                )
                if (submit) {
                    if (!addressNavigationQueued) {
                        addressNavigationQueued = true
                        address.post {
                            addressNavigationQueued = false
                            if (!isFinishing && !isDestroyed) navigateFromAddress()
                        }
                    }
                    true
                } else false
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    if (!isPrivateSession && options.searchSuggestions) {
                        scheduleAddressSuggestions(s?.toString().orEmpty())
                    } else hideAddressSuggestions()
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        tabsButton = UiKit.iconButton(this, R.drawable.ic_tab_counter, palette, "Open tabs", 38) {
            showTabs()
        }
        tabsButton.background = UiKit.rippleBackground(this, palette, Color.TRANSPARENT, 12f)
        tabsButton.setPadding(dp(4), dp(4), dp(4), dp(4))
        tabCountDrawable = ChromeTabCountDrawable(this, palette.material3Colors.onSurface).also { drawable ->
            tabsButton.setImageDrawable(drawable)
            tabsButton.imageTintList = null
            tabsButton.scaleType = ImageView.ScaleType.FIT_CENTER
        }
        updateTabCounter()
        backButton = UiKit.iconButton(this, R.drawable.ic_back, palette, "Back", 38) {
            handleBackGesture()
        }
        forwardButton = UiKit.iconButton(this, R.drawable.ic_forward, palette, "Forward", 38) {
            activeTab?.let { traverseHistory(it, forward = true) }
        }
        val home = UiKit.iconButton(this, R.drawable.ic_home, palette, "Home", 38) { loadHome() }
        val newTab = UiKit.iconButton(this, R.drawable.ic_add, palette, "New tab", 38) { newTab() }
        fun moreTrigger(): String = AppPrefs.string(this, "more_trigger", if (AppPrefs.bool(this, "more_long_press", false)) "both" else "tap")
        lateinit var moreButton: ImageView
        moreButton = UiKit.iconButton(this, R.drawable.ic_more, palette, "More options", 38) {
            if (moreTrigger() != "long_press") showBrowserMenu(moreButton)
        }
        moreButtonView = moreButton
        moreButton.setOnLongClickListener {
            if (moreTrigger() == "long_press" || moreTrigger() == "both") { showBrowserMenu(moreButton); true } else false
        }
        val buttonByKey = mapOf(
            "back" to backButton,
            "forward" to forwardButton,
            "tabs" to tabsButton,
            "home" to home,
            "new_tab" to newTab
        )
        val loadingOverlay = if (!firstProfileDocumentVisible) createProfileLoadingOverlay() else null
        val chrome = MilaBrowserChromeLayoutEngine.build(
            activity = this,
            palette = palette,
            adaptiveLayoutSpec = adaptiveLayoutSpec,
            toolbarPlan = toolbarPlan,
            profileMark = profileMark,
            address = address,
            tabsButton = tabsButton,
            navigationButtons = buttonByKey,
            moreButton = moreButton,
            loadingOverlay = loadingOverlay,
            toolbarStyle = options.toolbarStyle,
            toolbarHeightDp = options.toolbarHeightDp,
            toolbarButtonSizeDp = options.toolbarIconSizeDp,
            toolbarRadiusDp = options.toolbarRadiusDp
        )
        desktopTabsHost = chrome.desktopTabsHost
        progress = chrome.progress
        webContainer = chrome.webContainer
        if (loadingOverlay != null) {
            profileLoadingContent = chrome.root
            profileLoadingShell = chrome.shell
            profileLoadingOverlay = loadingOverlay
        }
        setContentView(chrome.shell)
        MilaWindowInsets.install(chrome.root, includeIme = true)
        UiKit.quietTree(window.decorView)
        // Detach inactive WebViews from the previous toolbar/container hierarchy.
        // Their tab objects and renderer state remain in the profile list; only the
        // selected WebView belongs to the visible browser container.
        tabs.forEach { tab ->
            if (tab !== activeTab) {
                tab.existingView?.let { view ->
                    (view.parent as? android.view.ViewGroup)?.removeView(view)
                    view.visibility = View.GONE
                }
            }
        }
        // Keep the first-document placeholder as the topmost child of the WebView
        // viewport while replacing only tab renderers. It must not cover the toolbar.
        for (index in webContainer.childCount - 1 downTo 0) {
            val child = webContainer.getChildAt(index)
            if (child !== profileLoadingOverlay) webContainer.removeViewAt(index)
        }
        activeTab?.let { tab ->
            (tab.view.parent as? android.view.ViewGroup)?.removeView(tab.view)
            webContainer.addView(tab.view, 0, FrameLayout.LayoutParams(-1, -1))
            tab.view.visibility = View.VISIBLE
        }
        offlineOverlay = null
        activeTab?.takeIf { it.offlineFailedUrl != null }?.let { showOfflineOverlay(isInternetValidated()) }
        webContainer.setOnClickListener { address.clearFocus() }
    }

    private fun openInitialTab() {
        if (!::webContainer.isInitialized || tabs.isNotEmpty()) return
        val restoreLastSession = !isPrivateSession && options.restoreLastSession
        backgroundWarmLimit = configuredBackgroundWarmLimit()
        val saved = if (restoreLastSession) MilaBrowserSessionEngine.restore(this, profileId)
            else MilaBrowserSessionEngine.RestoreData(emptyList(), 0)
        if (!restoreLastSession && !isPrivateSession) MilaBrowserSessionEngine.clearTabSnapshots(this, profileId)
        // Startup behavior is explicit: restore the saved tab set or start with one clean tab.
        val restored = if (saved.urls.isNotEmpty()) saved.urls else {
            listOf(if (restoreLastSession) MilaBrowserSessionEngine.lastUrl(this, profileId) ?: startPage() else startPage())
        }
        // Restore every tab as metadata first. Only the selected tab is materialized;
        // five recently used neighbours are materialized after foreground startup.
        restored.forEachIndexed { index, url ->
            val requestedId = saved.tabIds.getOrNull(index)?.takeIf { id ->
                id.isNotBlank() && tabs.none { it.sessionId == id }
            }
            val tab = createTab(sessionId = requestedId)
            tab.pendingUrl = url
            tab.title = saved.titles.getOrNull(index).orEmpty()
            tab.lastUsedAt = saved.lastUsed.getOrNull(index)?.takeIf { it > 0L } ?: nextLastUsed()
            lastUsedClock = maxOf(lastUsedClock, tab.lastUsedAt)
            registerTab(tab, showLimitMessage = false)
        }
        if (tabs.isEmpty()) {
            val initial = createTab().apply { pendingUrl = startPage() }
            check(registerTab(initial, showLimitMessage = false)) { "Could not create the initial browser tab" }
        }
        selectTab(tabs[saved.activeIndex.coerceIn(0, tabs.lastIndex)])
        // Recreate only the five most-recent background pages. All remaining saved
        // tabs stay as URL/title records until the user opens them.
        tabs.asSequence()
            .filter { it !== activeTab && !it.pendingUrl.isNullOrBlank() }
            .sortedByDescending { it.lastUsedAt }
            .take(backgroundWarmLimit.coerceIn(0, MAX_BACKGROUND_WARM_TABS))
            .forEach { tab ->
                val restoreUrl = tab.pendingUrl ?: tab.url
                val view = tab.view
                // createTabWebView clears pendingUrl only when a saved WebView history
                // snapshot was restored. Otherwise the URL is loaded as a safe fallback.
                if (!tab.pendingUrl.isNullOrBlank()) {
                    tab.pendingUrl = null
                    navigateTo(tab, restoreUrl)
                }
                view.visibility = View.GONE
            }
        updateRendererPriorities()
        persistSession()
    }

    private fun isHomeAsset(url: String): Boolean = url.startsWith("https://appassets.androidplatform.net/assets/home/")

    private fun isAuthenticationOrVerificationPage(rawUrl: String): Boolean {
        val uri = runCatching { rawUrl.toUri() }.getOrNull() ?: return false
        val host = uri.host.orEmpty().lowercase()
        val path = uri.path.orEmpty().lowercase()
        return host == "accounts.google.com" ||
            host.endsWith(".accounts.google.com") ||
            (host == "google.com" && (path.contains("/signin") || path.contains("/oauth") || path.contains("/challenge"))) ||
            host == "recaptcha.net" || host.endsWith(".recaptcha.net") ||
            host == "hcaptcha.com" || host.endsWith(".hcaptcha.com") ||
            host == "challenges.cloudflare.com" ||
            host == "verify.cloudflare.com"
    }

    private fun profileAccentIndex(): Int? = if (isPrivateSession) null
        else Profiles.all(this).firstOrNull { it.id == profileId }?.colorIndex

    private fun effectiveProfileOptions(): BrowserOptions = BrowserSettingsEngine.readProfile(this, profileId)

    private fun startPage(): String = if (isPrivateSession) HOME_ALIAS else AppPrefs.defaultStartPage(this)

    private fun useSavedWebsiteCache(): Boolean =
        BrowserSettingsEngine.globalBoolean(this, "web_cache_enabled", true) && options.cacheMode != "disabled"

    /** JavaScript and the cache policy are centralized so every profile tab uses the same rules. */
    private fun setBrowserJavaScriptEnabled(settings: WebSettings, enabled: Boolean) {
        @Suppress("SetJavaScriptEnabled")
        run { settings.javaScriptEnabled = enabled }
    }

    private fun applyWebsiteCache(settings: WebSettings) {
        BrowserWebViewConfigurator.applyCache(settings, useSavedWebsiteCache())
    }

    private fun navigateTo(tab: BrowserTab, target: String) {
        cancelRendererRecovery(tab)
        val destination = navigationState.begin(tab, target)
        val value = tab.pendingUrl ?: HOME_ALIAS
        if (activeTab === tab) hideOfflineOverlay()
        tab.executedScripts.clear()
        if (destination == BrowserNavigationDestination.HOME) {
            setBrowserJavaScriptEnabled(tab.view.settings, true)
            tab.view.settings.loadsImagesAutomatically = true
            tab.view.settings.blockNetworkImage = false
            applyWebsiteCache(tab.view.settings)
            installHomeBridge(tab, tab.view)
            tab.view.loadUrl(HOME_ASSET_URL)
            return
        }
        removeHomeBridge(tab, tab.view)
        tab.view.settings.apply {
            setBrowserJavaScriptEnabled(this, options.javaScript)
            applyWebsiteCache(this)
        }
        installUserScripts(tab)
        tab.view.loadUrl(value)
    }

    // The More menu owns Reload/Stop. Keep its accessibility state and progress strip
    // synchronized with the active tab's real navigation state.
    private fun updateReloadButton(tab: BrowserTab? = activeTab) {
        val current = tab ?: return
        if (activeTab !== current) return
        val loading = current.isLoading && !current.stopRequested &&
            (current.progressPercent < 100 || current.rendererUnresponsive)
        moreButtonView?.contentDescription = if (loading) "More options. Stop loading" else "More options. Refresh page"
        progress.isIndeterminate = loading && current.rendererUnresponsive
        progress.progress = current.progressPercent.coerceIn(0, 100)
        progress.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun toolbarButtonsPreferenceSignature(): String = listOf("back", "forward", "tabs", "home", "new_tab")
        .joinToString("|") { key -> "$key:${isToolbarButtonEnabled(key)}" }

    private fun toolbarAppearanceSignature(): String = listOf(
        options.toolbarStyle, options.toolbarHeightDp, options.toolbarIconSizeDp,
        options.toolbarRadiusDp
    ).joinToString(":")

    private fun traverseHistory(tab: BrowserTab, forward: Boolean) {
        if (!browserEngine.contains(tab) || isFinishing || isDestroyed) return
        if (!forward && tab.clearBackStackAfterLoad) return
        val view = tab.existingView ?: return
        val available = if (forward) view.canGoForward() else view.canGoBack()
        if (!available) return

        navigationState.beginHistoryNavigation(tab)
        if (activeTab === tab) {
            hideOfflineOverlay()
            updateReloadButton(tab)
        }
        val result = runCatching {
            if (forward) view.goForward() else view.goBack()
        }
        if (result.isFailure) {
            tab.isLoading = false
            tab.rendererUnresponsive = false
            tab.progressPercent = 100
            if (activeTab === tab) updateReloadButton(tab)
            android.util.Log.w("MilaNavigation", "History traversal failed for ${tab.sessionId}", result.exceptionOrNull())
        }
    }

    private fun stopTabLoading(tab: BrowserTab) {
        if (!navigationState.requestStop(tab)) return
        cancelRendererRecovery(tab)
        tab.view.stopLoading()
        if (activeTab === tab) {
            progress.visibility = View.GONE
            progress.isIndeterminate = false
            updateReloadButton(tab)
        }
    }

    private fun reloadOrStop(tab: BrowserTab) {
        if (tab.isLoading && !tab.stopRequested &&
            (tab.progressPercent < 100 || tab.rendererUnresponsive)) stopTabLoading(tab)
        else reloadWithSmartCache(tab)
    }

    private fun reloadWithSmartCache(tab: BrowserTab) {
        runCatching {
            cancelRendererRecovery(tab)
            navigationState.beginReload(tab)
            if (activeTab === tab) updateReloadButton(tab)
            applyWebsiteCache(tab.view.settings)
            tab.view.reload()
        }.onFailure {
            tab.isLoading = false
            tab.stopRequested = false
            if (activeTab === tab) updateReloadButton(tab)
        }
    }

    private fun refreshOnline(tab: BrowserTab) {
        val url = (tab.pendingUrl ?: tab.view.url ?: tab.url).takeIf {
            it.startsWith("https://") || it.startsWith("http://")
        }
        if (url == null) {
            reloadWithSmartCache(tab)
            return
        }
        runCatching {
            cancelRendererRecovery(tab)
            navigationState.beginReload(tab)
            tab.pendingUrl = url
            tab.offlineFailedUrl = null
            tab.offlineFailedDescription = null
            if (activeTab === tab) {
                hideOfflineOverlay()
                progress.isIndeterminate = false
                progress.progress = 0
                progress.visibility = View.VISIBLE
                updateReloadButton(tab)
            }
            applyWebsiteCache(tab.view.settings)
            tab.view.loadUrl(url, mapOf("Cache-Control" to "no-cache", "Pragma" to "no-cache"))
        }.onFailure {
            tab.isLoading = false
            if (activeTab === tab) updateReloadButton(tab)
            Toast.makeText(this, "Could not refresh this page online", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showFullscreenPlayer(view: View, requestedOrientation: Int?, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreenView != null) {
            callback.onCustomViewHidden()
            return
        }
        val decor = window.decorView as? android.view.ViewGroup ?: run {
            callback.onCustomViewHidden()
            return
        }
        previousRequestedOrientation = this.requestedOrientation
        previousSystemUiVisibility = decor.systemUiVisibility
        fullscreenKeepScreenOnOriginal = view.keepScreenOn
        fullscreenView = view
        fullscreenCallback = callback

        // Some embedded players hand WebView a custom view that still has a parent.
        // Detach it first so adding it to the decor cannot throw and crash the browser.
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            isFocusable = true
            isFocusableInTouchMode = true
            requestFocus()
            addView(view, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        }
        fullscreenContainer = container
        view.keepScreenOn = true
        this.requestedOrientation = when (requestedOrientation) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE -> requestedOrientation
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        decor.addView(container, android.view.ViewGroup.LayoutParams(-1, -1))
        container.bringToFront()
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let { controller ->
                controller.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            decor.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
        decor.requestApplyInsets()
    }

    private fun hideFullscreenPlayer(notifyWebView: Boolean = true) {
        val view = fullscreenView ?: return
        val callback = fullscreenCallback
        fullscreenView = null
        fullscreenCallback = null
        fullscreenContainer?.let { container ->
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            (container.parent as? android.view.ViewGroup)?.removeView(container)
        }
        fullscreenContainer = null
        view.keepScreenOn = fullscreenKeepScreenOnOriginal
        requestedOrientation = previousRequestedOrientation
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.show(WindowInsets.Type.systemBars())
        }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = previousSystemUiVisibility
        window.decorView.requestApplyInsets()
        if (notifyWebView) runCatching { callback?.onCustomViewHidden() }
        view.clearAnimation()
    }

    private fun isInternetValidated(): Boolean = runCatching {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return@runCatching false
        val capabilities = manager.getNetworkCapabilities(network) ?: return@runCatching false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    private fun registerConnectivityMonitor() {
        if (connectivityCallback != null) return
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Handler(Looper.getMainLooper()).post { updateConnectivityState(isInternetValidated()) }
            }
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val validated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                Handler(Looper.getMainLooper()).post { updateConnectivityState(validated) }
            }
            override fun onLost(network: Network) {
                Handler(Looper.getMainLooper()).post { updateConnectivityState(isInternetValidated()) }
            }
        }
        runCatching {
            manager.registerDefaultNetworkCallback(callback)
            connectivityCallback = callback
            updateConnectivityState(isInternetValidated())
        }
    }

    private fun unregisterConnectivityMonitor() {
        val callback = connectivityCallback ?: return
        connectivityCallback = null
        runCatching { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(callback) }
    }

    private fun updateConnectivityState(online: Boolean) {
        val wasOnline = hasValidatedInternet
        hasValidatedInternet = online
        if (online && !wasOnline) retryActiveOfflinePage()
        else if (!online) activeTab?.takeIf { it.offlineFailedUrl != null }?.let { showOfflineOverlay(false) }
    }

    private fun retryActiveOfflinePage() {
        val tab = activeTab ?: return
        val url = tab.offlineFailedUrl ?: run { hideOfflineOverlay(); return }
        if (!activityResumed || !isInternetValidated()) return
        tab.offlineFailedUrl = null
        tab.offlineFailedDescription = null
        hideOfflineOverlay()
        if (!isFinishing && !isDestroyed && activityResumed && activeTab === tab && isInternetValidated()) {
            navigateTo(tab, url)
        } else if (!isFinishing && !isDestroyed && tab.offlineFailedUrl == null) {
            tab.offlineFailedUrl = url
        }
    }

    private fun showOfflineOverlay(connectionAvailable: Boolean) {
        if (!::webContainer.isInitialized) return
        val failedTab = activeTab ?: return
        val failedUrl = failedTab.offlineFailedUrl ?: return
        val failureReason = if (!connectionAvailable) {
            "net::ERR_INTERNET_DISCONNECTED"
        } else {
            failedTab.offlineFailedDescription?.takeIf { it.isNotBlank() }
                ?: "net::ERR_CONNECTION_FAILED"
        }

        val existing = offlineOverlay
        if (existing != null && existing.parent === webContainer) {
            existing.findViewWithTag<TextView>("offline_title")?.text = getString(R.string.offline_page_not_available)
            existing.findViewWithTag<TextView>("offline_detail")?.text = getString(R.string.offline_the_webpage_at)
            existing.findViewWithTag<TextView>("offline_url")?.text = failedUrl
            existing.findViewWithTag<TextView>("offline_reason")?.text =
                getString(R.string.offline_could_not_load_reason, failureReason)
            existing.visibility = View.VISIBLE
            existing.bringToFront()
            return
        }

        // A compact, persistent toast-style card keeps the failed URL and Chromium
        // diagnostic visible without replacing the entire page with an error screen.
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(palette.material3Colors.background)
            isClickable = false
            isFocusable = false
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(12), dp(11), dp(12))
            background = UiKit.surfaceBackground(this@BrowserActivity, palette, 16f)
            elevation = dp(8).toFloat()
        }
        val mark = ImageView(this).apply {
            setImageDrawable(FlatIllustrationDrawable(failedUrl, palette))
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Offline page illustration"
        }
        card.addView(mark, LinearLayout.LayoutParams(dp(40), dp(40)).apply {
            rightMargin = dp(11)
        })

        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        copy.addView(UiKit.text(this, getString(R.string.offline_page_not_available), 13f, palette.material3Colors.onSurface, true).apply {
            tag = "offline_title"
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        copy.addView(UiKit.text(this, getString(R.string.offline_the_webpage_at), 10.5f, palette.material3Colors.onSurfaceVariant).apply {
            tag = "offline_detail"
            setPadding(0, dp(3), 0, 0)
        })
        copy.addView(UiKit.text(this, failedUrl, 10.5f, palette.material3Colors.primary, true).apply {
            tag = "offline_url"
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        })
        copy.addView(UiKit.text(this, getString(R.string.offline_could_not_load_reason, failureReason), 10.5f, palette.material3Colors.onSurfaceVariant).apply {
            tag = "offline_reason"
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        })
        card.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))

        val retry = TextView(this).apply {
            text = getString(R.string.try_again)
            gravity = Gravity.CENTER
            MilaTypographySystem.apply(this, this@BrowserActivity, 11.5f, bold = true)
            setTextColor(UiKit.onAccent(palette))
            background = UiKit.shape(palette.material3Colors.primary, 12f, null, context = this@BrowserActivity)
            setPadding(dp(11), dp(10), dp(11), dp(10))
            isClickable = true
            isFocusable = true
            UiKit.quiet(this)
            setOnClickListener {
                val tab = activeTab ?: return@setOnClickListener
                val url = tab.offlineFailedUrl ?: return@setOnClickListener
                if (!isInternetValidated()) {
                    showOfflineOverlay(false)
                    return@setOnClickListener
                }
                tab.offlineFailedUrl = null
                tab.offlineFailedDescription = null
                hideOfflineOverlay()
                navigateTo(tab, url)
            }
        }
        card.addView(retry, LinearLayout.LayoutParams(-2, dp(38)).apply {
            leftMargin = dp(9)
        })

        overlay.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = dp(13)
            rightMargin = dp(13)
            bottomMargin = dp(18)
        })
        offlineOverlay = overlay
        webContainer.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        overlay.bringToFront()
    }

    private fun hideOfflineOverlay() {
        offlineOverlay?.let { view -> (view.parent as? android.view.ViewGroup)?.removeView(view) }
        offlineOverlay = null
    }

    private fun nextLastUsed(): Long {
        lastUsedClock = maxOf(lastUsedClock + 1L, System.currentTimeMillis())
        return lastUsedClock
    }

    /**
     * The only insertion boundary for this profile's ordered tab collection. It rejects
     * identity collisions and enforces the per-profile limit before the WebView or tab UI
     * can observe the new record. Restored records use the same boundary.
     */
    private fun registerTab(tab: BrowserTab, showLimitMessage: Boolean = true): Boolean {
        if (tabs.any { it.sessionId == tab.sessionId }) {
            android.util.Log.e("MilaTabs", "Rejected duplicate tab session id ${tab.sessionId}")
            return false
        }
        if (!browserEngine.canCreateTab()) {
            if (showLimitMessage) Toast.makeText(this, "$MAX_OPEN_TABS tabs are already open. Close one to open another.", Toast.LENGTH_SHORT).show()
            return false
        }
        browserEngine.add(tab)
        return true
    }

    /** Existing tabs are never evicted in the background; new tabs stop at the per-profile limit. */
    private fun ensureTabSlot(): Boolean {
        if (browserEngine.canCreateTab()) return true
        Toast.makeText(this, "$MAX_OPEN_TABS tabs are already open. Close one to open another.", Toast.LENGTH_SHORT).show()
        return false
    }

    private fun enforceTabLimit() {
        // Never destroy restored tabs automatically. A profile's saved session is durable.
        updateRendererPriorities()
        persistSession()
    }


    private fun activeTabRowBackground(): android.graphics.drawable.Drawable {
        return UiKit.selectedBackground(this, palette, 14f)
    }

    private fun displayTitle(tab: BrowserTab): String = tab.title.ifBlank {
        runCatching { tab.url.toUri().host?.removePrefix("www.") }.getOrNull().orEmpty().ifBlank { "New tab" }
    }

    private fun updateNavigationState(tab: BrowserTab) {
        // Navigation affordances mirror the selected tab's committed WebView history.
        // Read the already-materialized renderer only: refreshing a cold tab just to
        // update a disabled arrow would recreate its WebView and lose the cold state.
        val view = tab.existingView
        if (::backButton.isInitialized) {
            backButton.isEnabled = (view?.canGoBack() == true || tab.canGoBack) && !tab.clearBackStackAfterLoad
            backButton.alpha = if (backButton.isEnabled) 1f else 0.38f
        }
        if (::forwardButton.isInitialized) {
            forwardButton.isEnabled = view?.canGoForward() == true || tab.canGoForward
            forwardButton.alpha = if (forwardButton.isEnabled) 1f else 0.38f
        }
    }

    private fun updateTabCounter() {
        tabCountDrawable?.updateCount(tabs.size)
        if (::tabsButton.isInitialized) tabsButton.contentDescription = "${tabs.size} open tabs"
        renderDesktopTabs()
    }

    /** Expanded Android windows with a keyboard/mouse get a compact horizontal tab bar. */
    @Suppress("UseKtx")
    private fun renderDesktopTabs() {
        val host = desktopTabsHost ?: return
        val signature = tabs.joinToString("|") { tab ->
            "${tab.sessionId}:${tab.title}:${tab.url}:${tab === activeTab}:${tab.favicon?.hashCode() ?: 0}"
        }
        if (signature == desktopTabsSignature && host.childCount > 0) return
        desktopTabsSignature = signature
        host.removeAllViews()
        tabs.forEach { tab ->
            val selected = tab === activeTab
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(4), dp(5), dp(4))
                background = UiKit.rippleBackground(
                    this@BrowserActivity, palette,
                    if (selected) palette.material3Colors.primaryContainer else palette.material3Colors.surface, 11f,
                    if (selected) palette.material3Colors.primary else palette.material3Colors.outlineVariant
                )
                isClickable = true
                isFocusable = true
                contentDescription = "${displayTitle(tab)}${if (selected) ", selected tab" else ", tab"}"
                setOnClickListener { selectTab(tab) }
                setOnLongClickListener { showTabActions(tab, this, { selectTab(tab) }, { updateTabCounter() }); true }
            }
            val icon = ImageView(this).apply {
                UiKit.configureFavicon(this, 18)
                val currentIcon = tab.favicon?.takeUnless { it.isRecycled }
                if (currentIcon != null) {
                    setImageBitmap(currentIcon)
                } else {
                    UiKit.bindSystemGlyph(
                        this, R.drawable.ic_web, palette, MilaIconRole.APP_ARTWORK,
                        palette.material3Colors.onSurfaceVariant, "Website icon loading"
                    )
                    val displayedUrl = tab.pendingUrl?.takeIf(String::isNotBlank) ?: tab.url
                    ProfileIconCatalog.faviconUrlForPage(displayedUrl)?.let { source ->
                        ProfileImageLoader.load(this@BrowserActivity, source, this, placeholderTint = palette.material3Colors.primary) { loaded ->
                            val bitmap = (drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                            val stillSamePage = (tab.pendingUrl?.takeIf(String::isNotBlank) ?: tab.url) == displayedUrl
                            if (loaded && bitmap != null && !bitmap.isRecycled && tabs.any { it === tab } && stillSamePage) {
                                tab.favicon = bitmap
                                imageTintList = null
                                desktopTabsSignature = ""
                            } else if (!loaded && getTag(R.id.profile_image_uri) == source) {
                                UiKit.bindSystemGlyph(
                                    this, R.drawable.ic_web, palette, MilaIconRole.APP_ARTWORK,
                                    palette.material3Colors.onSurfaceVariant, "Website icon unavailable"
                                )
                            }
                        }
                    }
                }
            }
            item.addView(icon, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(7) })
            item.addView(UiKit.text(this, displayTitle(tab), 12f, if (selected) palette.material3Colors.primary else palette.material3Colors.onSurface, selected).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val close = UiKit.systemGlyph(
                this, R.drawable.ic_close, palette, MilaIconRole.CONTROL,
                palette.material3Colors.onSurfaceVariant, "Close tab"
            ).apply {
                setPadding(dp(4), dp(4), dp(4), dp(4))
                background = MilaSurfaceEngine.iconControlBackground(this@BrowserActivity, palette, Color.TRANSPARENT, 32)
                contentDescription = "Close tab"
                isClickable = true
                isFocusable = true
                setOnClickListener { closeTab(tab) }
                setOnLongClickListener { showTabActions(tab, this, { selectTab(tab) }, { updateTabCounter() }); true }
            }
            item.addView(close, LinearLayout.LayoutParams(dp(32), dp(32)).apply { leftMargin = dp(3) })
            host.addView(item, LinearLayout.LayoutParams(dp(180), dp(40)).apply { rightMargin = dp(5) })
        }
        val add = UiKit.iconButton(this, R.drawable.ic_add, palette, "New tab", 32, palette.material3Colors.surfaceVariant) { newTab() }
        host.addView(add, LinearLayout.LayoutParams(dp(40), dp(40)).apply { leftMargin = dp(2) })
    }

    private fun focusAddressBar() {
        if (!::address.isInitialized) return
        address.requestFocus()
        address.setSelection(address.text?.length ?: 0)
        androidx.core.view.WindowCompat.getInsetsController(window, address)
            .show(androidx.core.view.WindowInsetsCompat.Type.ime())
    }

    private fun cycleTab(forward: Boolean) {
        if (tabs.size < 2) return
        val current = tabs.indexOf(activeTab).coerceAtLeast(0)
        val next = if (forward) (current + 1) % tabs.size else (current - 1 + tabs.size) % tabs.size
        selectTab(tabs[next])
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.isCtrlPressed) {
            when (keyCode) {
                KeyEvent.KEYCODE_L -> { focusAddressBar(); return true }
                KeyEvent.KEYCODE_T -> {
                    if (event.isShiftPressed && !isPrivateSession) {
                        BrowserTabLibrary.recentlyClosed(this, profileId).firstOrNull()?.let(::restoreClosedTab)
                            ?: showRecentlyClosedTabs()
                    } else newTab()
                    return true
                }
                KeyEvent.KEYCODE_W -> { activeTab?.let(::closeTab); return true }
                KeyEvent.KEYCODE_TAB -> { cycleTab(!event.isShiftPressed); return true }
                in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> {
                    val index = keyCode - KeyEvent.KEYCODE_1
                    tabs.getOrNull(index)?.let(::selectTab)
                    return true
                }
                KeyEvent.KEYCODE_R -> { activeTab?.let(::reloadOrStop); return true }
                KeyEvent.KEYCODE_F -> { findInPage(); return true }
                KeyEvent.KEYCODE_J -> {
                    startActivity(Intent(this, DownloadsActivity::class.java).apply {
                        if (!isPrivateSession) putExtra(DownloadsActivity.EXTRA_PROFILE_ID, profileId)
                    })
                    @Suppress("DEPRECATION")
                    UiKit.applyActivityTransition(this)
                    return true
                }
                KeyEvent.KEYCODE_H -> { if (!isPrivateSession) showSavedPages(true); return true }
                KeyEvent.KEYCODE_D -> {
                    if (!isPrivateSession) activeTab?.takeIf {
                        it.url.startsWith("http://") || it.url.startsWith("https://")
                    }?.let { tab ->
                        Profiles.addBookmark(this, profileId, tab.url, tab.title)
                        Toast.makeText(this, "Bookmarked", Toast.LENGTH_SHORT).show()
                    }
                    return true
                }
                KeyEvent.KEYCODE_B -> { if (!isPrivateSession) showSavedPages(false); return true }
                KeyEvent.KEYCODE_0 -> { setTextZoom(100); return true }
            }
        }
        return super.onKeyShortcut(keyCode, event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (event.isAltPressed) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { handleBackGesture(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    activeTab?.let { tab -> traverseHistory(tab, forward = true) }
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun persistSession() {
        updateTabCounter()
        if (profileId.isBlank() || isPrivateSession) return
        MilaBrowserSessionEngine.save(
            this,
            profileId,
            tabs.map { tab -> (tab.pendingUrl ?: tab.url).ifBlank { HOME_ALIAS } },
            tabs.indexOf(activeTab).coerceAtLeast(0),
            tabs.map { it.title },
            tabs.map { it.lastUsedAt },
            tabs.map { it.sessionId }
        )
    }

    private fun resolvedHomeWallpaper(): MilaWallpaperEngine.Resolved = MilaWallpaperEngine.resolve(
        context = this,
        privateSession = isPrivateSession,
        profileId = if (::profileId.isInitialized) profileId.takeIf(String::isNotBlank) else null,
        profileSelection = options.homeWallpaper,
        appSelection = AppPrefs.string(this, "home_wallpaper", "")
    )

    private fun homeWallpaperId(): String = resolvedHomeWallpaper().id

    /** Install the profile-scoped JS bridge once on this exact WebView instance. */
    private fun installHomeBridge(tab: BrowserTab, view: WebView) {
        if (tab.homeBridgeView === view) return
        runCatching {
            view.addJavascriptInterface(HomeBridge(tab), "Mila")
            tab.homeBridgeView = view
            android.util.Log.i("MilaHomeBridge", "Installed home bridge for profile=$profileId tab=${tab.sessionId}")
        }.onFailure { error ->
            tab.homeBridgeView = null
            android.util.Log.e("MilaHomeBridge", "Could not install home bridge for profile=$profileId", error)
        }
    }

    /** Remove the bridge only from the WebView instance on which it was installed. */
    private fun removeHomeBridge(tab: BrowserTab, view: WebView) {
        if (tab.homeBridgeView !== view) return
        runCatching { view.removeJavascriptInterface("Mila") }
            .onFailure { android.util.Log.w("MilaHomeBridge", "Could not remove home bridge for profile=$profileId", it) }
        tab.homeBridgeView = null
    }

    private inner class HomeBridge(private val tab: BrowserTab) {
        @JavascriptInterface fun getHomeData(): String {
            val json = org.json.JSONObject()
            val accent = String.format("#%06X", 0xFFFFFF and palette.material3Colors.primary)
            json.put("private", isPrivateSession)
            json.put("profileName", if (isPrivateSession) "Private browsing" else profileName)
            json.put("theme", if (palette.isDark) "dark" else "light")
            json.put("amoled", AppPrefs.string(this@BrowserActivity, "theme", "system") == "amoled")
            json.put("accent", accent)
            json.put("accentForeground", String.format("#%06X", 0xFFFFFF and UiKit.onAccent(palette)))
            json.put("accentSecondary", String.format("#%06X", 0xFFFFFF and palette.material3Colors.secondary))
            json.put("accentTertiary", String.format("#%06X", 0xFFFFFF and palette.material3Colors.tertiary))
            // The HTML profile home must use the same live tint strength as native
            // profile tiles and settings popups; otherwise the extra strength levels
            // appear to do nothing on the actual home screen.
            val effectiveTintIndex = options.tintStrengthIndex.takeIf { it in 0..3 }
                ?: Palette.tintIndex(this@BrowserActivity)
            json.put("accentStrength", MilaColorEngine.tintStrength(effectiveTintIndex).toDouble())
            json.put("iconCornerRadiusPercent", MilaSurfaceEngine.profileIconRadiusPercent().toDouble())
            json.put("quickAccessIconSizeDp", MilaSurfaceEngine.QUICK_ACCESS_ICON_SIZE_DP)
            val wallpaper = resolvedHomeWallpaper()
            json.put("wallpaper", MilaWallpaperEngine.webPath(wallpaper))
            wallpaper.gradient?.let { gradient -> json.put(
                "wallpaperGradient",
                org.json.JSONObject()
                    .put("start", gradient.start)
                    .put("middle", gradient.middle)
                    .put("end", gradient.end)
            ) }
            val shortcuts = org.json.JSONArray()
            if (!isPrivateSession) {
                val links = try {
                    Profiles.quickLinks(this@BrowserActivity, profileId)
                } catch (error: Throwable) {
                    android.util.Log.e("MilaHomeBridge", "Could not read Quick Access for profile=$profileId", error)
                    throw error
                }
                android.util.Log.i("MilaHomeBridge", "Home data requested for profile=$profileId quickLinks=${links.size} tab=${tab.sessionId}")
                links.forEach { link ->
                    shortcuts.put(org.json.JSONObject().put("title", link.title).put("url", link.url))
                }
            } else {
                android.util.Log.i("MilaHomeBridge", "Private home data requested; Quick Access omitted")
            }
            json.put("quickLinks", shortcuts)
            return json.toString()
        }


        @JavascriptInterface fun openUrl(url: String) { runOnUiThread { navigateFromHome(tab, url) } }
        @JavascriptInterface fun search(query: String) { runOnUiThread { if (query.isNotBlank()) navigateFromHome(tab, AppPrefs.searchUrl(this@BrowserActivity, query, options)) } }
        @JavascriptInterface fun newTab() { runOnUiThread { this@BrowserActivity.newTab() } }
        // Incognito is deliberately settings-free: its start page and More menu never open Settings.
        @JavascriptInterface fun openSettings() { runOnUiThread { if (!isPrivateSession) showProfileSettings() } }
        @JavascriptInterface fun chooseWallpaper() { runOnUiThread {
            if (!isPrivateSession) {
                startActivity(Intent(this@BrowserActivity, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.EXTRA_PROFILE_ID, profileId)
                    .putExtra(SettingsActivity.EXTRA_OPEN_WALLPAPERS, true))
                @Suppress("DEPRECATION")
                UiKit.applyActivityTransition(this@BrowserActivity)
            }
        } }
        @JavascriptInterface fun requestAddShortcut() { runOnUiThread { if (!isPrivateSession) showAddShortcutDialog(tab) } }
        @JavascriptInterface fun manageShortcut(url: String) { runOnUiThread { if (!isPrivateSession) showShortcutActions(tab, url) } }
        @JavascriptInterface fun reloadShortcutFavicon(url: String) {
            runOnUiThread {
                if (!isPrivateSession) {
                    val safe = org.json.JSONObject.quote(url)
                    tab.view.evaluateJavascript("window.reloadShortcutFavicon&&window.reloadShortcutFavicon($safe)", null)
                }
            }
        }
        @JavascriptInterface fun addShortcut(title: String, url: String) { runOnUiThread { if (!isPrivateSession) { Profiles.addQuickLink(this@BrowserActivity, profileId, title, url); refreshHome(tab) } } }
        @JavascriptInterface fun removeShortcut(url: String) { runOnUiThread { if (!isPrivateSession) { Profiles.removeQuickLink(this@BrowserActivity, profileId, url); refreshHome(tab) } } }
    }

    private fun refreshHome(tab: BrowserTab) {
        tab.view.evaluateJavascript("window.refreshMilaHome&&window.refreshMilaHome()", null)
    }

    private fun showAddShortcutDialog(tab: BrowserTab) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(8), dp(17), dp(5))
        }
        val titleInput = EditText(this).apply {
            hint = "Website name"; setSingleLine(true); MilaTypographySystem.apply(this, this@BrowserActivity, 15f)
            setTextColor(palette.material3Colors.onSurface); setHintTextColor(palette.material3Colors.onSurfaceVariant)
            setPadding(dp(15), dp(12), dp(15), dp(12))
            background = UiKit.inputBackground(this@BrowserActivity, palette, 15f)
            backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
        }
        val urlInput = EditText(this).apply {
            hint = "https://example.com"; setSingleLine(true); MilaTypographySystem.apply(this, this@BrowserActivity, 15f)
            setTextColor(palette.material3Colors.onSurface); setHintTextColor(palette.material3Colors.onSurfaceVariant)
            setPadding(dp(15), dp(12), dp(15), dp(12))
            background = UiKit.inputBackground(this@BrowserActivity, palette, 15f)
            backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        panel.addView(titleInput, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(10) })
        panel.addView(urlInput, LinearLayout.LayoutParams(-1, dp(48)))
        lateinit var dialog: Dialog
        dialog = MilaSurfaceEngine.showMilaDialog(this, palette, "Add to Quick access", panel, listOf(
            MilaDialogAction("Cancel"),
            MilaDialogAction("Save", primary = true, dismissOnClick = false) { activeDialog ->
                var url = urlInput.text.toString().trim()
                if (url.isNotBlank() && !url.matches(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*"))) url = "https://$url"
                val parsed = runCatching { url.toUri() }.getOrNull()
                if (parsed == null || parsed.scheme !in listOf("http", "https") || parsed.host.isNullOrBlank()) {
                    urlInput.error = "Enter a valid website address"
                    return@MilaDialogAction
                }
                Profiles.addQuickLink(this, profileId,
                    titleInput.text.toString().ifBlank { parsed.host.orEmpty().removePrefix("www.") }, parsed.toString())
                activeDialog.dismiss()
                refreshHome(tab)
            }
        ), maxWidthDp = 430)
    }

    private fun showShortcutActions(tab: BrowserTab, url: String) {
        val current = Profiles.quickLinks(this, profileId).firstOrNull { it.url == url } ?: return
        showActionSheet("Quick access", listOf(
            "Reload favicon" to {
                val safe = org.json.JSONObject.quote(url)
                tab.view.evaluateJavascript("window.reloadShortcutFavicon&&window.reloadShortcutFavicon($safe)", null)
            },
            "Rename" to {
                val field = EditText(this).apply {
                    setSingleLine(true); setText(current.title); setSelection(text.length)
                    setTextColor(palette.material3Colors.onSurface); setHintTextColor(palette.material3Colors.onSurfaceVariant)
                    setPadding(dp(14), dp(11), dp(14), dp(11))
                    background = UiKit.inputBackground(this@BrowserActivity, palette, 14f)
            backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
                }
                MilaSurfaceEngine.showMilaDialog(this, palette, "Rename website", field, listOf(
                    MilaDialogAction("Cancel"),
                    MilaDialogAction("Save", primary = true) {
                        val latest = Profiles.quickLinks(this, profileId).filterNot { it.url == url }.toMutableList()
                        latest.add(0, Profiles.QuickLink(field.text.toString().trim().ifBlank { current.title }, url))
                        Profiles.saveQuickLinks(this, profileId, latest)
                        refreshHome(tab)
                    }
                ), maxWidthDp = 430)
            },
            "Remove from Quick access" to {
                Profiles.removeQuickLink(this, profileId, url)
                refreshHome(tab)
            }
        ), anchor = address)
    }

    private fun showAddressActions() {
        showActionSheet("Address", listOf(
            "Copy address" to {
                val value = address.text.toString().takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?: activeTab?.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
                if (value.isNotBlank()) copyText(value)
            },
            "Clear" to {
                address.setText("")
                address.requestFocus()
                address.setSelection(0)
                (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(address, InputMethodManager.SHOW_IMPLICIT)
            },
            "Select all" to { address.selectAll() }
        ), anchor = address)
    }

    private fun showActionSheet(
        title: String,
        actions: List<Pair<String, () -> Unit>>,
        anchor: View = address
    ) {
        fun iconFor(label: String): Int = when {
            label.contains("Refresh", true) || label.contains("Reload", true) -> R.drawable.ic_refresh
            label.contains("Stop", true) -> R.drawable.ic_stop
            label.contains("Share", true) -> R.drawable.ic_share
            label.contains("Clone", true) -> R.drawable.ic_copy
            label.contains("bookmark", true) -> R.drawable.ic_bookmark
            label.contains("Close", true) || label.contains("Remove", true) -> R.drawable.ic_close
            label.contains("Copy", true) -> R.drawable.ic_copy
            label.contains("Open in new tab", true) || label.contains("Open in background", true) -> R.drawable.ic_tabs
            label.contains("Back", true) -> R.drawable.ic_back
            label.contains("Forward", true) -> R.drawable.ic_forward
            label.contains("Home", true) -> R.drawable.ic_home
            label.contains("Translate", true) -> R.drawable.ic_translate
            label.contains("Find", true) -> R.drawable.ic_search
            label.contains("Reader", true) -> R.drawable.ic_reader
            label.contains("Download", true) -> R.drawable.ic_download
            label.contains("History", true) || label.contains("Recent", true) -> R.drawable.ic_history
            label.contains("New tab", true) -> R.drawable.ic_add
            else -> R.drawable.ic_globe
        }
        showAnchoredMenu(anchor, actions.map { (label, action) ->
            BrowserMenuItem(label, iconFor(label), action = action)
        }, heading = title)
    }

    private fun navigateFromHome(tab: BrowserTab, raw: String) {
        // The built-in start page is a transient new-tab surface, not a browser history
        // destination. Clear it after the target document commits so Back never revives
        // an old cached homepage UI (or an older page stack hidden behind it).
        tab.clearBackStackAfterLoad = true
        safeNavigate(tab, raw)
    }

    private fun safeNavigate(tab: BrowserTab, raw: String) {
        if (BrowserAddressPolicy.isWebDestination(raw)) navigateTo(tab, raw.trim())
    }

    private fun requestSiteGeolocation(origin: String, callback: GeolocationPermissions.Callback) {
        val remembered = if (isPrivateSession) null
            else SitePermissionStore.get(this, profileId, origin, "location")
        when (MilaSitePermissionEngine.locationDecision(isPrivateSession, remembered)) {
            false -> callback.invoke(origin, false, false)
            true -> requestAndroidGeolocation(origin, callback)
            null -> {
                val host = SitePermissionStore.normalizeOrigin(origin).ifBlank { origin }
                MilaSurfaceEngine.showMilaDialog(this, palette, "Allow location?", actions = listOf(
                    MilaDialogAction("Block", destructive = true, onClick = {
                        if (MilaSitePermissionEngine.shouldRemember(isPrivateSession)) {
                            SitePermissionStore.set(this, profileId, origin, "location", false)
                        }
                        callback.invoke(origin, false, false)
                    }),
                    MilaDialogAction("Allow", primary = true) { requestAndroidGeolocation(origin, callback) }
                ), onCancel = { callback.invoke(origin, false, false) })
            }
        }
    }

    private fun requestAndroidGeolocation(origin: String, callback: GeolocationPermissions.Callback) {
        val grantedPermissions = buildSet {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }
        if (Manifest.permission.ACCESS_FINE_LOCATION in grantedPermissions ||
            Manifest.permission.ACCESS_COARSE_LOCATION in grantedPermissions) {
            if (MilaSitePermissionEngine.shouldRemember(isPrivateSession)) {
                SitePermissionStore.set(this, profileId, origin, "location", true)
            }
            callback.invoke(origin, true, false)
            return
        }
        pendingGeoCallback?.let { previous -> pendingGeoOrigin?.let { previous.invoke(it, false, false) } }
        pendingGeoOrigin = origin
        pendingGeoCallback = callback
        pendingGeoRememberDecision = MilaSitePermissionEngine.shouldRemember(isPrivateSession)
        requestPermissions(
            arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION),
            GEO_PERMISSION_REQUEST
        )
    }

    private fun requestSiteMediaPermission(request: PermissionRequest) {
        val policy = MilaSitePermissionEngine.mediaRequest(request.resources.toList())
        val capabilities = policy.capabilities
        if (!policy.isSupported) {
            request.deny()
            return
        }
        val origin = request.origin?.toString().orEmpty()
        if (origin.isBlank()) {
            request.deny()
            return
        }
        val decisions = capabilities.map { capability ->
            if (isPrivateSession) null else SitePermissionStore.get(this, profileId, origin, capability)
        }
        when (MilaSitePermissionEngine.rememberedDecision(isPrivateSession, decisions)) {
            MilaSitePermissionEngine.RememberedDecision.BLOCK -> {
                request.deny()
                return
            }
            MilaSitePermissionEngine.RememberedDecision.ALLOW -> {
                grantWebMediaPermission(request, origin, capabilities)
                return
            }
            MilaSitePermissionEngine.RememberedDecision.ASK -> Unit
        }
        val capabilityText = capabilities.joinToString(" and ") { it }
        MilaSurfaceEngine.showMilaDialog(this, palette, "Allow $capabilityText?", actions = listOf(
            MilaDialogAction("Block", destructive = true, onClick = {
                if (MilaSitePermissionEngine.shouldRemember(isPrivateSession)) {
                    capabilities.forEach { SitePermissionStore.set(this, profileId, origin, it, false) }
                }
                request.deny()
            }),
            MilaDialogAction("Allow", primary = true) { grantWebMediaPermission(request, origin, capabilities) }
        ), onCancel = { request.deny() })
    }

    private fun grantWebMediaPermission(request: PermissionRequest, origin: String, capabilities: Set<String>) {
        val required = MilaSitePermissionEngine.requiredAndroidPermissions(capabilities)
        val granted = required.filter { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }.toSet()
        val missing = MilaSitePermissionEngine.missingAndroidPermissions(capabilities, granted)
        if (missing.isEmpty()) {
            if (MilaSitePermissionEngine.shouldRemember(isPrivateSession)) {
                capabilities.forEach { SitePermissionStore.set(this, profileId, origin, it, true) }
            }
            request.grant(request.resources)
            return
        }
        pendingWebPermission?.takeIf { it !== request }?.deny()
        pendingWebPermission = request
        pendingWebPermissionOrigin = origin
        pendingWebPermissionCapabilities = capabilities
        requestPermissions(missing.toTypedArray(), WEB_PERMISSION_REQUEST)
    }

    private fun createTab(
        isPopup: Boolean = false,
        parent: BrowserTab? = null,
        sessionId: String? = null
    ): BrowserTab {
        lateinit var tab: BrowserTab
        val stableId = sessionId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,100}")) }
            ?: java.util.UUID.randomUUID().toString()
        tab = BrowserTab(
            viewFactory = { createTabWebView(tab) },
            sessionId = stableId,
            popup = isPopup,
            parent = parent,
            lastUsedAt = nextLastUsed()
        )
        return tab
    }

    @android.annotation.SuppressLint("RequiresFeature")
    private fun createTabWebView(tab: BrowserTab): WebView {
        val view = MilaBrowserWebView(this)
        // Prefer the provider's existing persistent named profile when available. This
        // preserves cookies and WebStorage across upgrades. Older providers use this
        // activity's isolated process/data-directory instead.
        if (useNativeWebViewProfile) {
            MilaProfileStorageEngine.bindNamedProfile(view, profileId)
        }
        // New tabs start cold while hidden; selection promotes them to foreground.
        view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
        view.onPause()
        cookieManagerFor(view).apply {
            setAcceptCookie(options.acceptCookies)
            setAcceptThirdPartyCookies(view, options.thirdPartyCookies)
        }

        BrowserWebViewConfigurator.configureNewView(
            context = this,
            view = view,
            options = options,
            palette = palette,
            useSavedWebsiteCache = useSavedWebsiteCache()
        )
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE)) {
            runCatching {
                WebViewCompat.setWebViewRenderProcessClient(
                    view,
                    java.util.concurrent.Executor { command -> runOnUiThread(command) },
                    object : androidx.webkit.WebViewRenderProcessClient() {
                        override fun onRenderProcessUnresponsive(view: WebView, renderer: androidx.webkit.WebViewRenderProcess?) {
                            val current = tabs.firstOrNull { it.existingView === view } ?: return
                            current.rendererUnresponsive = true
                            scheduleRendererRecovery(current)
                            if (activeTab === current && !isFinishing) {
                                current.isLoading = true
                                progress.isIndeterminate = true
                                progress.visibility = View.VISIBLE
                                updateReloadButton(current)
                            }
                        }
                        override fun onRenderProcessResponsive(view: WebView, renderer: androidx.webkit.WebViewRenderProcess?) {
                            val current = tabs.firstOrNull { it.existingView === view } ?: return
                            current.rendererUnresponsive = false
                            cancelRendererRecovery(current)
                            if (current.progressPercent >= 100) current.isLoading = false
                            if (activeTab === current && !isFinishing) {
                                progress.isIndeterminate = false
                                progress.progress = current.progressPercent.coerceIn(0, 100)
                                progress.visibility = if (current.isLoading && current.progressPercent < 100) View.VISIBLE else View.GONE
                                updateReloadButton(current)
                            }
                        }
                    }
                )
            }
        }


        var touchDownX = 0f
        var touchDownY = 0f
        val touchSlop = android.view.ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        view.setOnTouchListener { touchedView, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    touchDownX = event.x
                    touchDownY = event.y
                    tab.lastTouchX = event.x
                    tab.lastTouchY = event.y
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    tab.lastTouchX = event.x
                    tab.lastTouchY = event.y
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val dx = event.x - touchDownX
                    val dy = event.y - touchDownY
                    if (dx * dx + dy * dy <= touchSlop * touchSlop) touchedView.performClick()
                }
            }
            false
        }
        installUserScripts(tab, view)
        view.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, pageIcon: android.graphics.Bitmap?) {
                val documentChanged = navigationState.pageStarted(tab, url)
                cancelRendererRecovery(tab)
                if (documentChanged) {
                    tab.favicon = null
                    tab.readerModeEnabled = false
                    tab.title = if (isHomeAsset(url)) "New tab" else
                        runCatching { url.toUri().host?.removePrefix("www.").orEmpty() }
                            .getOrDefault("").ifBlank { "Loading" }
                }
                tab.executedScripts.clear()
                if (activeTab === tab) { hideOfflineOverlay(); updateReloadButton(tab) }
                val isHome = isHomeAsset(url)
                val isTransientBlank = url.equals("about:blank", ignoreCase = true)
                if (isHome) installHomeBridge(tab, view)
                if (!isHome && !isTransientBlank) removeHomeBridge(tab, view)
                tab.url = if (isHome) HOME_ALIAS else url
                if (isHome) tab.title = "New tab"
                renderDesktopTabs()
                tab.canGoBack = view.canGoBack()
                tab.canGoForward = view.canGoForward()
                if (activeTab === tab) updateNavigationState(tab)
                if (activeTab === tab) {
                    if (!address.hasFocus()) address.setText(if (isHome) "" else displayTitle(tab))
                    progress.progress = 0
                    progress.isIndeterminate = false
                    progress.visibility = View.VISIBLE
                }
                if (!isPrivateSession) MilaBrowserSessionEngine.saveLastUrl(this@BrowserActivity, profileId, tab.url)
                persistSession()
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                if (view.url != url) return
                val isHome = isHomeAsset(url)
                if (tab.clearBackStackAfterLoad || (isHome && tab.clearHistoryOnLoad)) {
                    // Prune the transient start page as soon as the replacement is visible.
                    // Waiting for onPageFinished leaves a window where Back can resurrect it.
                    runCatching { view.clearHistory() }
                    tab.clearBackStackAfterLoad = false
                    tab.clearHistoryOnLoad = false
                    tab.canGoBack = view.canGoBack()
                    tab.canGoForward = view.canGoForward()
                    if (activeTab === tab) updateNavigationState(tab)
                    persistSession()
                }
                if (!isHome && !isAuthenticationOrVerificationPage(url) && options.javaScript) {
                    // Native document-start handlers are filtered out inside injectUserScripts;
                    // this is the best-effort fallback for older WebView providers.
                    injectUserScripts(tab, view, url, "document-start")
                }
                if (!isHome && !isAuthenticationOrVerificationPage(url)) applyWebsiteOptimization(view)
                if (tab === activeTab) hideProfileLoadingOverlay()
            }

            override fun onPageFinished(view: WebView, url: String) {
                // Ignore late finish callbacks from a document that has already been replaced.
                if (view.url != url) return
                val completedEpoch = tab.navigationEpoch
                val stoppedByUser = navigationState.pageFinished(tab)
                if (activeTab === tab) hideOfflineOverlay()
                applyWebsiteCache(view.settings)
                if (activeTab === tab) updateReloadButton(tab)
                val isHome = isHomeAsset(url)
                val authFlow = isAuthenticationOrVerificationPage(url)
                if (isHome) {
                    // The bridge was attached before the document load (or once at
                    // page-start for a restored history entry). Avoid replacing the
                    // JavaScript object while the home document is already executing.
                    installHomeBridge(tab, view)
                    view.evaluateJavascript("window.refreshMilaHome&&window.refreshMilaHome()", null)
                }
                if (!isHome && !authFlow && tab.readerModeEnabled) {
                    view.evaluateJavascript(readerModeScript(true), null)
                }
                if (!isHome && !authFlow && options.javaScript) {
                    injectUserScripts(tab, view, url, "document-end")
                    view.post {
                        if (!isFinishing && !isDestroyed && tab.navigationEpoch == completedEpoch &&
                            tab.view.isAttachedToWindow && view.url == url) {
                            injectUserScripts(tab, view, url, "document-idle")
                        }
                    }
                }
                if (!isHome && !authFlow) applyWebsiteOptimization(view)
                if (tab === activeTab) hideProfileLoadingOverlay()
                if (!isHome && !authFlow && options.customCss.isNotBlank()) {
                    val css = org.json.JSONObject.quote(options.customCss)
                    view.evaluateJavascript("(function(){var s=document.getElementById('mila-profile-css');if(!s){s=document.createElement('style');s.id='mila-profile-css';document.head.appendChild(s);}s.textContent=$css;})()", null)
                }
                tab.url = if (isHome) HOME_ALIAS else url
                val committedTitle = if (isHome) "New tab" else view.title.orEmpty().trim()
                val titleChanged = committedTitle != tab.title
                tab.title = committedTitle
                if (titleChanged) renderDesktopTabs()
                if (tab.clearBackStackAfterLoad || (isHome && tab.clearHistoryOnLoad)) {
                    runCatching { view.clearHistory() }
                    tab.clearBackStackAfterLoad = false
                    tab.clearHistoryOnLoad = false
                }
                if (!isHome && !isPrivateSession) Profiles.addHistory(this@BrowserActivity, profileId, url, tab.title)
                tab.canGoBack = view.canGoBack()
                tab.canGoForward = view.canGoForward()
                if (activeTab === tab) updateNavigationState(tab)
                if (activeTab === tab) {
                    if (!address.hasFocus()) address.setText(if (isHome) "" else displayTitle(tab))
                    progress.isIndeterminate = false
                    progress.progress = 100
                    progress.visibility = View.GONE
                }
                // Keep completion work lightweight. Full WebView history snapshots are
                // taken at lifecycle boundaries and when a tab leaves the warm pool.
                persistSession()
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val target = uri.toString()
                if (request.isForMainFrame && MilaAuthNavigationPolicy.requiresSystemBrowser(target)) {
                    openGoogleAuthorizationInSystemBrowser(target)
                    return true
                }
                val scheme = uri.scheme.orEmpty().lowercase()
                if (scheme == "http" || scheme == "https" || scheme == "about" ||
                    scheme == "blob" || scheme == "data" || scheme == "javascript") return false
                return openExternalUrl(target)
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                if (MilaAuthNavigationPolicy.requiresSystemBrowser(url)) {
                    openGoogleAuthorizationInSystemBrowser(url)
                    return true
                }
                val uri = runCatching { url.toUri() }.getOrNull() ?: return false
                val scheme = uri.scheme.orEmpty().lowercase()
                if (scheme == "http" || scheme == "https" || scheme == "about" ||
                    scheme == "blob" || scheme == "data" || scheme == "javascript") return false
                return openExternalUrl(url)
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                // The callback runs off the UI thread. Snapshot the published loader once;
                // a request arriving during construction/teardown falls through to WebView.
                val loader = assetLoader
                val localAsset = loader?.shouldInterceptRequest(request.url)
                if (localAsset != null) return localAsset
                if (options.blockTrackers && !isAuthenticationOrVerificationPage(request.url.toString()) &&
                    isTrackerRequest(request.url.toString())) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                if (tab === activeTab) hideProfileLoadingOverlay()
                val internetUnavailable = !isInternetValidated()
                val transientNetworkFailure = internetUnavailable || error.errorCode in setOf(
                    WebViewClient.ERROR_HOST_LOOKUP,
                    WebViewClient.ERROR_CONNECT,
                    WebViewClient.ERROR_TIMEOUT,
                    WebViewClient.ERROR_IO
                )
                if (transientNetworkFailure && !isAuthenticationOrVerificationPage(request.url.toString()) &&
                    useSavedWebsiteCache() && !tab.cacheFallbackTried) {
                    navigationState.beginCacheFallback(tab, request.url.toString())
                    view.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                    view.loadUrl(request.url.toString())
                    return
                }
                val stoppedByUser = tab.stopRequested
                tab.isLoading = false
                tab.rendererUnresponsive = false
                if (!stoppedByUser) tab.stopRequested = false
                tab.cacheFallbackLoad = false
                tab.offlineFailedUrl = null
                tab.offlineFailedDescription = null
                if (activeTab === tab) hideOfflineOverlay()
                applyWebsiteCache(view.settings)
                if (transientNetworkFailure) {
                    tab.offlineFailedUrl = request.url.toString()
                    tab.offlineFailedDescription = if (!isInternetValidated()) {
                        "net::ERR_INTERNET_DISCONNECTED"
                    } else {
                        error.description.toString().trim().takeIf { it.isNotBlank() }
                            ?: "net::ERR_CONNECTION_FAILED"
                    }
                    if (activeTab === tab) showOfflineOverlay(isInternetValidated())
                }
                if (activeTab === tab) {
                    progress.isIndeterminate = false
                    progress.visibility = View.GONE
                    updateReloadButton(tab)
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                cancelRendererRecovery(tab)
                val wasActive = activeTab === tab
                val previousIndex = tabs.indexOf(tab)
                if (previousIndex >= 0 && !isFinishing) {
                    val restoreUrl = tab.pendingUrl ?: tab.url.ifBlank { startPage() }
                    if (wasActive) activeTab = null
                    destroyTab(tab)
                    MilaBrowserSessionEngine.deleteTabSnapshot(this@BrowserActivity, profileId, tab.sessionId)
                    val replacement = createTab(isPopup = tab.popup, parent = tab.parent, sessionId = tab.sessionId).apply {
                        pendingUrl = restoreUrl
                        title = tab.title
                        lastUsedAt = tab.lastUsedAt
                    }
                    browserEngine.replaceAt(previousIndex, replacement)
                    if (wasActive) {
                        selectTab(replacement)
                        Toast.makeText(this@BrowserActivity, "Page restored", Toast.LENGTH_SHORT).show()
                    }
                    updateRendererPriorities()
                    persistSession()
                }
                return true
            }
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                showFullscreenPlayer(view, null, callback)
            }

            override fun onShowCustomView(view: View, requestedOrientation: Int, callback: CustomViewCallback) {
                showFullscreenPlayer(view, requestedOrientation, callback)
            }

            override fun onHideCustomView() {
                hideFullscreenPlayer(notifyWebView = true)
            }

            override fun onProgressChanged(view: WebView, newProgress: Int) {
                tab.progressPercent = newProgress.coerceIn(0, 100)
                if (!tab.stopRequested) tab.isLoading = newProgress < 100 || tab.rendererUnresponsive
                if (activeTab === tab) updateReloadButton(tab)
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                val nextTitle = if (tab.url == HOME_ALIAS || isHomeAsset(view.url.orEmpty())) {
                    "New tab"
                } else title.orEmpty().trim()
                if (nextTitle.isBlank() || nextTitle == tab.title) return
                tab.title = nextTitle
                if (activeTab === tab && !address.hasFocus()) {
                    address.setText(if (tab.url == HOME_ALIAS) "" else displayTitle(tab))
                }
                // A late/dynamic document title is part of the visible tab identity.
                // Re-render the desktop strip without touching the WebView or its history.
                renderDesktopTabs()
                persistSession()
            }

            override fun onReceivedIcon(view: WebView, icon: android.graphics.Bitmap?) {
                if (icon != null && !icon.isRecycled && MilaFaviconPolicy.isUsable(icon.width, icon.height)) {
                    tab.favicon = icon
                    if (activeTab === tab) updateTabCounter() else renderDesktopTabs()
                }
            }

            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
                // An explicit per-site block takes precedence over the global setting and
                // the user-gesture exception. Default-blocked script popups are recorded
                // so the user can review and change that site's decision in Site permissions.
                val popupOrigin = SitePermissionStore.normalizeOrigin(tab.pendingUrl ?: tab.url)
                val sitePopupDecision = if (isPrivateSession) null else
                    SitePermissionStore.get(this@BrowserActivity, profileId, popupOrigin, "popups")
                val allowPopup = BrowserPopupPolicy.shouldAllow(sitePopupDecision, options.allowPopups, isUserGesture)
                if (!allowPopup) {
                    if (!isPrivateSession && sitePopupDecision == null && popupOrigin.isNotBlank()) {
                        SitePermissionStore.set(this@BrowserActivity, profileId, popupOrigin, "popups", false)
                    }
                    return false
                }
                // Pop-up windows share the same per-profile tab allowance as normal tabs.
                if (!ensureTabSlot()) return false
                val newTab = createTab(isPopup = true, parent = tab)
                if (!registerTab(newTab)) return false
                if (AppPrefs.bool(this@BrowserActivity, "open_links_background", false)) {
                    newTab.view.visibility = View.GONE
                    updateTabCounter()
                    updateRendererPriorities()
                } else {
                    selectTab(newTab)
                }
                persistSession()
                val transport = resultMsg.obj as? WebView.WebViewTransport
                if (transport == null) {
                    closeTab(newTab)
                    return false
                }
                transport.webView = newTab.view
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView) {
                tabs.firstOrNull { it.existingView === window }?.let(::closeTab)
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                pendingFileCallback?.onReceiveValue(null)
                pendingCaptureFiles.values.filter { it.length() == 0L }.forEach { it.delete() }
                pendingCaptureFiles.clear()
                pendingFileCallback = filePathCallback
                return try {
                    val accepted = normalizeAcceptedTypes(fileChooserParams.acceptTypes)
                    val picker = fileChooserParams.createIntent().apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        if (accepted.isEmpty()) type = "*/*"
                        else if (accepted.size == 1) type = accepted.first()
                        else {
                            type = "*/*"
                            putExtra(Intent.EXTRA_MIME_TYPES, accepted.toTypedArray())
                        }
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                    }
                    val captureIntents = mutableListOf<Intent>()
                    if (fileChooserParams.isCaptureEnabled) {
                        if (accepted.isEmpty() || accepted.any { it.startsWith("image/") }) {
                            createCaptureIntent(MediaStore.ACTION_IMAGE_CAPTURE, ".jpg")?.let(captureIntents::add)
                        }
                        if (accepted.any { it.startsWith("video/") }) {
                            createCaptureIntent(MediaStore.ACTION_VIDEO_CAPTURE, ".mp4")?.let(captureIntents::add)
                        }
                    }
                    val launch = if (captureIntents.isEmpty()) picker else Intent.createChooser(
                        picker, fileChooserParams.title?.toString()?.takeIf { it.isNotBlank() } ?: "Choose file"
                    ).apply { putExtra(Intent.EXTRA_INITIAL_INTENTS, captureIntents.toTypedArray()) }
                    startActivityForResult(launch, FILE_PICKER_REQUEST)
                    true
                } catch (_: Exception) {
                    pendingFileCallback = null
                    pendingCaptureFiles.values.forEach { it.delete() }
                    pendingCaptureFiles.clear()
                    filePathCallback.onReceiveValue(null)
                    false
                }
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                runOnUiThread { requestSiteGeolocation(origin, callback) }
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread { requestSiteMediaPermission(request) }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (pendingWebPermission === request) {
                    pendingWebPermission = null
                    pendingWebPermissionOrigin = null
                    pendingWebPermissionCapabilities = emptySet()
                }
            }
        }

        view.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            startDownload(tab, url, userAgent, contentDisposition, mimeType)
        }
        view.setOnLongClickListener {
            val hit = view.hitTestResult
            val hitType = hit.type
            val hitExtra = hit.extra.orEmpty()
            val isLink = hitType == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
            val isImage = hitType == WebView.HitTestResult.IMAGE_TYPE ||
                hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
            if (!isLink && !isImage) return@setOnLongClickListener false
            showWebContextMenu(tab, hitType, hitExtra)
            true
        }

        val expectedStateUrl = tab.pendingUrl?.takeIf(String::isNotBlank) ?: tab.url
        if (!isPrivateSession && expectedStateUrl.isNotBlank()) {
            val savedState = MilaBrowserSessionEngine.restoreTabSnapshot(this, profileId, tab.sessionId, expectedStateUrl)
            if (savedState != null) {
                val restored = runCatching { view.restoreState(savedState) }.getOrNull()
                if (restored != null) {
                    val restoredUrl = view.url?.takeIf(String::isNotBlank) ?: expectedStateUrl
                    tab.url = if (isHomeAsset(restoredUrl)) HOME_ALIAS else restoredUrl
                    tab.pendingUrl = null
                    // A snapshot is consumed once. A later background save writes fresh history.
                    MilaBrowserSessionEngine.deleteTabSnapshot(this, profileId, tab.sessionId)
                } else {
                    MilaBrowserSessionEngine.deleteTabSnapshot(this, profileId, tab.sessionId)
                    if (tab.pendingUrl.isNullOrBlank()) tab.pendingUrl = expectedStateUrl
                }
            } else if (tab.pendingUrl.isNullOrBlank()) {
                // A cold tab without a valid snapshot must still reopen at its last URL.
                tab.pendingUrl = expectedStateUrl
            }
        }
        if (::webContainer.isInitialized && view.parent == null) {
            view.visibility = View.GONE
            // Renderer views sit below the profile's first-document placeholder.
            webContainer.addView(view, 0, FrameLayout.LayoutParams(-1, -1))
        }
        return view
    }

    private fun showWebContextMenu(tab: BrowserTab, hitType: Int, hitExtra: String) {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val scale = tab.view.scale.takeIf { it > 0f } ?: density
        val x = (tab.lastTouchX / scale).coerceAtLeast(0f)
        val y = (tab.lastTouchY / scale).coerceAtLeast(0f)
        val script = """(function(){try{var e=document.elementFromPoint($x,$y);if(!e)return '{}';var a=e.closest&&e.closest('a[href]');var i=e.tagName==='IMG'?e:(e.querySelector?e.querySelector('img'):null);if(!i&&e.closest){var p=e.closest('picture');if(p)i=p.querySelector('img');}var sel=(window.getSelection&&String(window.getSelection()))||'';return JSON.stringify({link:a?a.href:'',linkText:a?((a.innerText||a.getAttribute('aria-label')||a.title||'').trim()):'',image:i?(i.currentSrc||i.src||''):'',alt:i?(i.alt||i.getAttribute('aria-label')||''):'',selectedText:sel.trim()});}catch(e){return '{}';}})()"""
        fun present(info: org.json.JSONObject) {
            val linkUrl = info.optString("link").takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: hitExtra.takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
            val imageUrl = info.optString("image").takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: if (hitType == WebView.HitTestResult.IMAGE_TYPE) hitExtra.takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty() else ""
            val linkText = info.optString("linkText").ifBlank { info.optString("alt") }
            val selectedText = info.optString("selectedText")
            val actions = mutableListOf<Pair<String, () -> Unit>>()
            if (linkUrl.isNotBlank()) {
                when (AppPrefs.string(this, "link_long_press_action", "menu")) {
                    "open_tab" -> { openLinkInNewTab(tab, linkUrl, false); return }
                    "open_background" -> { openLinkInNewTab(tab, linkUrl, true); return }
                    "copy" -> { copyText(linkUrl); return }
                    "share" -> { shareText(linkUrl); return }
                    "off" -> Unit
                    else -> {
                        actions += "Open link in new tab" to { openLinkInNewTab(tab, linkUrl, false) }
                        actions += "Open link in background" to { openLinkInNewTab(tab, linkUrl, true) }
                        actions += "Open link in app" to { openExternalUrl(linkUrl, forceChooser = true) }
                        actions += "Copy link" to { copyText(linkUrl) }
                        if (linkText.isNotBlank()) actions += "Copy link text" to { copyText(linkText) }
                        actions += "Share link" to { shareText(linkUrl) }
                    }
                }
            }
            if (imageUrl.isNotBlank()) {
                actions += "Open image in new tab" to { openLinkInNewTab(tab, imageUrl, false) }
                actions += "Save image" to {
                    startDownload(tab, imageUrl, tab.view.settings.userAgentString, null,
                        MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(imageUrl)) ?: "application/octet-stream")
                }
                actions += "Copy image address" to { copyText(imageUrl) }
                actions += "Share image" to { shareText(imageUrl) }
            }
            if (selectedText.isNotBlank()) actions += "Copy selected text" to { copyText(selectedText) }
            if (actions.isNotEmpty()) showActionSheet(if (imageUrl.isNotBlank()) "Image" else "Link", actions, anchor = address)
        }
        if (!tab.view.settings.javaScriptEnabled) {
            val fallback = org.json.JSONObject()
            when (hitType) {
                WebView.HitTestResult.IMAGE_TYPE -> fallback.put("image", hitExtra)
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                    fallback.put("image", hitExtra)
                    fallback.put("link", hitExtra)
                }
                else -> fallback.put("link", hitExtra)
            }
            present(fallback)
            return
        }
        tab.view.evaluateJavascript(script) { raw ->
            if (isFinishing || isDestroyed || !tabs.contains(tab)) return@evaluateJavascript
            val decoded = runCatching { org.json.JSONTokener(raw ?: "{}").nextValue() as? String }.getOrNull()
            val info = runCatching { org.json.JSONObject(decoded ?: "{}") }.getOrDefault(org.json.JSONObject())
            present(info)
        }
    }

    private fun openLinkInNewTab(source: BrowserTab, url: String, background: Boolean) {
        if (!ensureTabSlot()) return
        val next = createTab(isPopup = false, parent = source)
        if (!registerTab(next)) return
        if (!background) selectTab(next)
        navigateTo(next, url)
        updateRendererPriorities()
        persistSession()
    }

    private fun selectTab(tab: BrowserTab) {
        if (!browserEngine.contains(tab) || isFinishing || isDestroyed) return
        if (tab.view.parent !== webContainer) {
            (tab.view.parent as? android.view.ViewGroup)?.removeView(tab.view)
            // Keep any viewport loading/recovery overlay above the selected renderer.
            webContainer.addView(tab.view, 0, FrameLayout.LayoutParams(-1, -1))
        }
        tabs.forEach { other ->
            // Cold tabs are lightweight records with no WebView instance. Touch only
            // materialized tabs; accessing `view` here would defeat lazy restoration.
            other.existingView?.let { view ->
                view.animate().cancel()
                view.alpha = 1f
                view.translationY = 0f
                view.visibility = if (other === tab) View.VISIBLE else View.GONE
                if (other !== tab && view.parent === webContainer) webContainer.removeView(view)
            }
        }
        activeTab = tab
        tab.lastUsedAt = nextLastUsed()
        if (tab.rendererUnresponsive) showRendererRecoveryOverlay(tab)
        if (tab.offlineFailedUrl != null) {
            if (isInternetValidated()) retryActiveOfflinePage() else showOfflineOverlay(false)
        } else hideOfflineOverlay()
        updateTabCounter()
        updateReloadButton(tab)
        updateRendererPriorities()
        val deferredUrl = tab.pendingUrl
        if (deferredUrl != null) {
            tab.pendingUrl = null
            navigateTo(tab, deferredUrl)
        }
        updateNavigationState(tab)
        if (tab.scriptRevision != UserScriptStore.revision(this, profileId)) {
            refreshUserScriptsWithoutReload(tab)
        }
        if (!address.hasFocus()) address.setText(if (tab.url == HOME_ALIAS) "" else displayTitle(tab))
        // Restore the selected tab's true loading state. The old unconditional GONE
        // assignment hid the stop/progress state whenever a loading background tab
        // was selected again.
        updateReloadButton(tab)
        persistSession()
    }

    /** Release a background WebView outside the warm pool while retaining its navigation state. */
    private fun evictColdTab(tab: BrowserTab) {
        if (tab === activeTab) return
        val view = tab.existingView ?: return
        val currentUrl = tab.url.takeIf(String::isNotBlank)
            ?: tab.pendingUrl?.takeIf(String::isNotBlank)
            ?: view.url?.takeIf(String::isNotBlank)
            ?: HOME_ALIAS
        val stable = !tab.isLoading && !tab.rendererUnresponsive && !isPrivateSession
        val alreadySaved = stable && tab.lastSnapshotUrl == currentUrl &&
            tab.lastSnapshotEpoch == tab.navigationEpoch
        val saved = stable && (alreadySaved || saveTabState(tab, view, currentUrl))
        if (saved) {
            tab.pendingUrl = null
        } else {
            // Loading or unstable pages fall back to their last known URL, never a stale snapshot.
            MilaBrowserSessionEngine.deleteTabSnapshot(this, profileId, tab.sessionId)
            tab.pendingUrl = currentUrl
        }
        tab.isLoading = false
        tab.rendererUnresponsive = false
        destroyTab(tab)
    }

    private fun updateRendererPriorities() {
        backgroundWarmLimit = rendererPool.reconcile(
            tabs = tabs,
            selected = activeTab,
            activityResumed = activityResumed,
            requestedWarmTabs = backgroundWarmLimit,
            configuredWarmTabs = configuredBackgroundWarmLimit(),
            evictColdTab = ::evictColdTab
        )
    }

    private fun newTab() {
        if (!newTabCreationGate.shouldAccept(android.os.SystemClock.elapsedRealtime())) return
        if (!ensureTabSlot()) return
        val tab = createTab()
        if (!registerTab(tab)) return
        selectTab(tab)
        navigateTo(tab, HOME_ALIAS)
        persistSession()
    }

    private fun closeTab(tab: BrowserTab) {
        if (!browserEngine.contains(tab) || isFinishing || isDestroyed) return
        if (tabs.size <= 1) {
            if (!isPrivateSession) {
                BrowserTabLibrary.recordClosed(this, profileId, tab.sessionId,
                    tab.pendingUrl ?: tab.url, tab.title)
                BrowserTabLibrary.clearTab(this, profileId, tab.sessionId)
                MilaBrowserSessionEngine.deleteTabSnapshot(this, profileId, tab.sessionId)
            }
            tab.view.stopLoading()
            tab.clearHistoryOnLoad = true
            tab.clearBackStackAfterLoad = true
            tab.title = "New tab"
            tab.canGoBack = false
            navigateTo(tab, startPage())
                persistSession()
            return
        }
        val wasActive = activeTab === tab
        val preferred = tab.parent?.takeIf { parent -> tabs.any { it === parent && parent !== tab } }
            ?: tabs.getOrNull((tabs.indexOf(tab) - 1).coerceAtLeast(0))?.takeIf { it !== tab }
            ?: tabs.firstOrNull { it !== tab }
        if (!isPrivateSession) {
            BrowserTabLibrary.recordClosed(this, profileId, tab.sessionId,
                tab.pendingUrl ?: tab.url, tab.title)
            BrowserTabLibrary.clearTab(this, profileId, tab.sessionId)
            MilaBrowserSessionEngine.deleteTabSnapshot(this, profileId, tab.sessionId)
        }
        browserEngine.remove(tab)
        if (wasActive) activeTab = null
        destroyTab(tab)
        if (wasActive) preferred?.let(::selectTab)
        updateRendererPriorities()
        persistSession()
    }

    private fun scheduleRendererRecovery(tab: BrowserTab) {
        // WebView may report unresponsive repeatedly for the same hung renderer.
        // Keep the first deadline; resetting it on every callback can starve the UI forever.
        if (!rendererRecoveryGate.trySchedule(tab.sessionId)) return
        val task = Runnable {
            rendererRecoveryTasks.remove(tab.sessionId)
            rendererRecoveryGate.complete(tab.sessionId)
            if (!isFinishing && !isDestroyed && activeTab === tab && tab.rendererUnresponsive) {
                showRendererRecoveryOverlay(tab)
            }
        }
        rendererRecoveryTasks[tab.sessionId] = task
        rendererRecoveryHandler.postDelayed(task, 7_000L)
    }

    private fun cancelRendererRecovery(tab: BrowserTab) {
        rendererRecoveryGate.complete(tab.sessionId)
        rendererRecoveryTasks.remove(tab.sessionId)?.let(rendererRecoveryHandler::removeCallbacks)
        if (rendererRecoveryTabId == tab.sessionId) {
            rendererRecoveryOverlay?.let { overlay -> (overlay.parent as? android.view.ViewGroup)?.removeView(overlay) }
            rendererRecoveryOverlay = null
            rendererRecoveryTabId = null
        }
    }

    private fun showRendererRecoveryOverlay(tab: BrowserTab) {
        if (activeTab !== tab || !::webContainer.isInitialized || !tab.rendererUnresponsive || isFinishing || isDestroyed) return
        if (rendererRecoveryTabId == tab.sessionId && rendererRecoveryOverlay?.parent === webContainer) return
        rendererRecoveryOverlay?.let { overlay -> (overlay.parent as? android.view.ViewGroup)?.removeView(overlay) }
        val overlay = FrameLayout(this).apply { setBackgroundColor(0x66000000) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(17), dp(18), dp(15))
            background = UiKit.surfaceBackground(this@BrowserActivity, palette, 16f)
        }
        card.addView(UiKit.text(this, "This page is not responding", 15f, palette.material3Colors.onSurface, true))
        card.addView(UiKit.text(this, "Wait for the page, reload it, or close this tab.", 12f, palette.material3Colors.onSurfaceVariant).apply {
            setPadding(0, dp(6), 0, dp(12))
        })
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        fun action(label: String, emphasized: Boolean = false, perform: () -> Unit): TextView =
            UiKit.text(this, label, 12f, if (emphasized) UiKit.onAccent(palette) else palette.material3Colors.onSurface, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = UiKit.rippleBackground(
                    this@BrowserActivity, palette,
                    if (emphasized) palette.material3Colors.primary else palette.material3Colors.surfaceVariant, 13f
                )
                isClickable = true
                isFocusable = true
                setOnClickListener { perform() }
                UiKit.quiet(this)
            }
        buttons.addView(action("Wait") { cancelRendererRecovery(tab) })
        buttons.addView(action("Reload", true) { recoverUnresponsiveTab(tab) }.apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(7) }
        })
        buttons.addView(action("Close") { closeTab(tab) }.apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(7) }
        })
        card.addView(buttons)
        overlay.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply {
            leftMargin = dp(20); rightMargin = dp(20)
        })
        webContainer.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        overlay.bringToFront()
        rendererRecoveryOverlay = overlay
        rendererRecoveryTabId = tab.sessionId
    }

    private fun recoverUnresponsiveTab(tab: BrowserTab) {
        val index = tabs.indexOf(tab)
        if (index < 0 || isFinishing || isDestroyed) return
        val wasActive = activeTab === tab
        val url = tab.pendingUrl?.takeIf(String::isNotBlank) ?: tab.url.ifBlank { startPage() }
        val replacement = createTab(isPopup = tab.popup, parent = tab.parent, sessionId = tab.sessionId).apply {
            pendingUrl = url
            title = tab.title
            lastUsedAt = tab.lastUsedAt
        }
        browserEngine.replaceAt(index, replacement)
        if (wasActive) activeTab = null
        destroyTab(tab)
        if (wasActive) selectTab(replacement)
        updateRendererPriorities()
        persistSession()
    }

    private fun destroyTab(tab: BrowserTab) {
        cancelRendererRecovery(tab)
        tab.scriptHandlers.forEach { handler -> runCatching { handler.remove() } }
        tab.scriptHandlers.clear()
        val view = tab.existingView ?: return
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        runCatching {
            view.stopLoading()
            view.visibility = View.GONE
            view.webChromeClient = null
            view.setDownloadListener(null)
            removeHomeBridge(tab, view)
            view.destroy()
        }
        tab.releaseView(view)
    }

    private fun readerModeScript(enabled: Boolean): String {
        if (!enabled) return "(function(){var s=document.getElementById('mila-reader-style');if(s)s.remove();document.documentElement.style.background='';})()"
        val readerBackground = String.format(java.util.Locale.ROOT, "#%06X", 0xFFFFFF and palette.material3Colors.background)
        val readerText = String.format(java.util.Locale.ROOT, "#%06X", 0xFFFFFF and palette.material3Colors.onSurface)
        val readerCss = "body{max-width:760px!important;margin:0 auto!important;padding:24px!important;font-size:1.08em!important;line-height:1.78!important;background:$readerBackground!important;color:$readerText!important}body *{max-width:100%!important}img,video,iframe{max-height:45vh!important}header,nav,aside,footer,[role=navigation],[aria-label*=advert],[class*=advert],[id*=advert]{display:none!important}"
        val quotedCss = org.json.JSONObject.quote(readerCss)
        val quotedBackground = org.json.JSONObject.quote(readerBackground)
        return "(function(){var s=document.getElementById('mila-reader-style');if(!s){s=document.createElement('style');s.id='mila-reader-style';document.head.appendChild(s);}s.textContent=$quotedCss;document.documentElement.style.background=$quotedBackground;})()"
    }

    private fun toggleReaderMode() {
        val tab = activeTab ?: return
        if (!options.javaScript) {
            Toast.makeText(this, "Enable JavaScript to use Reader mode", Toast.LENGTH_SHORT).show()
            return
        }
        tab.readerModeEnabled = !tab.readerModeEnabled
        tab.view.evaluateJavascript(readerModeScript(tab.readerModeEnabled), null)
        Toast.makeText(this, if (tab.readerModeEnabled) "Reader mode on" else "Reader mode off", Toast.LENGTH_SHORT).show()
    }

    private fun translateCurrentPage() {
        val url = activeTab?.url?.takeIf { it.startsWith("http") && !it.startsWith("https://appassets.androidplatform.net/") } ?: return
        val translate = "https://translate.google.com/translate?sl=auto&tl=${Uri.encode(LanguageCatalog.normalize(options.translationLanguage))}&u=${Uri.encode(url)}"
        activeTab?.let { navigateTo(it, translate) }
    }

    private fun savePageOffline() {
        val tab = activeTab ?: return
        if (!tab.url.startsWith("http") || tab.url.startsWith("https://appassets.androidplatform.net/")) {
            Toast.makeText(this, "Open a website before saving", Toast.LENGTH_SHORT).show()
            return
        }
        if (!offlineDirectory.exists()) offlineDirectory.mkdirs()
        val safeName = URLUtil.guessFileName(tab.url, null, "text/html").substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_-]"), "_").take(48)
        val file = File(offlineDirectory, "${safeName}_${System.currentTimeMillis()}.mht")
        tab.view.saveWebArchive(file.absolutePath, false) { saved ->
            runOnUiThread {
                if (saved != null && File(saved).exists()) {
                    Toast.makeText(this, "Saved for offline reading", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Could not save page", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showOfflinePages() {
        val files = offlineDirectory.listFiles()?.filter { it.isFile && it.extension.equals("mht", true) }
            ?.sortedByDescending { it.lastModified() }.orEmpty()
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(10)) }
        if (files.isEmpty()) {
            panel.addView(UiKit.text(this, "No offline pages yet", 15f, palette.material3Colors.onSurface, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(28), 0, dp(8)) })
        }
        val scroll = android.widget.ScrollView(this).apply { overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false }
        lateinit var dialog: Dialog
        files.forEach { file ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(76)
                setPadding(dp(12), dp(10), dp(8), dp(10))
                background = UiKit.rippleBackground(this@BrowserActivity, palette, palette.material3Colors.surface, 15f, palette.material3Colors.outlineVariant)
                val mark = UiKit.systemGlyph(
                    this@BrowserActivity, R.drawable.ic_cloud_download, palette, MilaIconRole.FEATURE,
                    palette.material3Colors.primary, "Offline page"
                ).apply {
                    background = MilaSurfaceEngine.roundedSquare(this@BrowserActivity, palette.material3Colors.primaryContainer, 48)
                    setPadding(dp(11), dp(11), dp(11), dp(11))
                }
                addView(mark, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(12) })
                val labels = LinearLayout(this@BrowserActivity).apply { orientation = LinearLayout.VERTICAL }
                labels.addView(UiKit.text(this@BrowserActivity, file.nameWithoutExtension.substringBeforeLast('_').replace('_', ' ').ifBlank { "Saved page" }, 13.5f, palette.material3Colors.onSurface, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                labels.addView(UiKit.text(this@BrowserActivity, android.text.format.DateFormat.format("MMM d · h:mm a", file.lastModified()).toString() + " · Offline copy", 11f, palette.material3Colors.onSurfaceVariant).apply { setPadding(0, dp(4), 0, 0) })
                addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
                addView(UiKit.iconButton(this@BrowserActivity, R.drawable.ic_close, palette, "Delete offline page", 34) {
                    file.delete(); dialog.dismiss()
                    window.decorView.post { if (!isFinishing && !isDestroyed) showOfflinePages() }
                })
                setOnClickListener {
                    dialog.dismiss()
                    window.decorView.post {
                        if (!isFinishing && !isDestroyed) {
                            if (!ensureTabSlot()) return@post
                            else {
                                val tab = createTab()
                                if (!registerTab(tab)) return@post
                                selectTab(tab)
                                navigateTo(tab, "https://appassets.androidplatform.net/offline/${Uri.encode(file.name)}")
                                persistSession()
                            }
                        }
                    }
                }
            }
            panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
        scroll.addView(panel)
        dialog = MilaSurfaceEngine.showMilaDialog(this, palette, "Offline pages · ${files.size}", scroll,
            listOf(MilaDialogAction("Done")), maxWidthDp = 470, maxHeightFraction = 0.82f)
    }

    private fun showTabs() {
        val tabGroups = if (isPrivateSession) emptyList() else BrowserTabLibrary.groups(this, profileId)
        val visibleTabs = if (isPrivateSession || tabGroupFilter.isNullOrBlank()) tabs.toList() else
            tabs.filter { BrowserTabLibrary.features(this, profileId, it.sessionId).group == tabGroupFilter }
        val tabLayout = if (isPrivateSession) BrowserTabSwitcherPolicy.layout(
            AppPrefs.string(this, "tab_layout", ""), AppPrefs.string(this, "tab_style", "comfortable")
        ) else BrowserTabSwitcherPolicy.layout(options.tabSwitcherLayout)
        val tabSort = if (isPrivateSession) BrowserTabSwitcherPolicy.sort(AppPrefs.string(this, "tab_sort", "recent"))
            else BrowserTabSwitcherPolicy.sort(options.tabSortOrder)
        val orderEntries = visibleTabs.mapIndexed { index, tab ->
            val features = if (isPrivateSession) BrowserTabFeatures()
                else BrowserTabLibrary.features(this, profileId, tab.sessionId)
            val url = tab.pendingUrl ?: tab.url
            val host = runCatching { url.toUri().host?.removePrefix("www.").orEmpty() }.getOrDefault("")
            BrowserTabSwitcherPolicy.Entry(
                id = tab.sessionId,
                title = tab.title.ifBlank { host.ifBlank { "New tab" } },
                host = host,
                group = features.group,
                pinned = features.pinned,
                lastUsedAt = tab.lastUsedAt,
                selected = activeTab === tab,
                originalIndex = index
            )
        }
        val order = BrowserTabSwitcherPolicy.ordered(orderEntries, tabSort).map { it.id }
        val tabById = visibleTabs.associateBy { it.sessionId }
        val orderedTabs = order.mapNotNull(tabById::get)
        val showAddress = if (isPrivateSession) AppPrefs.bool(this, "tab_show_domain", true) else options.showTabDomain
        val items = orderedTabs.map { tab ->
            val url = tab.pendingUrl ?: tab.url
            val host = runCatching { url.toUri().host?.removePrefix("www.").orEmpty() }.getOrDefault("")
            val isHome = url == HOME_ALIAS || isHomeAsset(url)
            val title = BrowserTabLabelPolicy.title(tab.title, host, showAddress)
            val features = if (isPrivateSession) BrowserTabFeatures()
                else BrowserTabLibrary.features(this, profileId, tab.sessionId)
            val state = BrowserTabLabelPolicy.stateLabel(
                rendererUnresponsive = tab.rendererUnresponsive,
                loading = tab.isLoading,
                isHome = isHome,
                host = host,
                showAddress = showAddress
            )
            MilaSurfaceEngine.BrowserTabItem(
                id = tab.sessionId,
                title = title,
                host = host,
                detail = state,
                isSelected = activeTab === tab,
                isHome = isHome,
                isLoading = tab.isLoading,
                isUnresponsive = tab.rendererUnresponsive,
                isPinned = features.pinned,
                group = features.group,
                favicon = tab.favicon,
                lastUsedAt = tab.lastUsedAt
            )
        }
        val recentlyClosedCount = if (isPrivateSession) 0 else BrowserTabLibrary.recentlyClosed(this, profileId).size
        MilaSurfaceEngine.showTabSwitcher(
            context = this,
            palette = palette,
            tabs = items,
            totalTabCount = tabs.size,
            maxTabCount = MAX_OPEN_TABS,
            groups = tabGroups,
            selectedGroup = tabGroupFilter,
            layout = tabLayout,
            sort = tabSort,
            recentlyClosedCount = recentlyClosedCount,
            showRecentlyClosed = !isPrivateSession,
            tabPreviewHeightDp = options.tabPreviewHeightDp,
            tabPreviewWidthDp = if (isPrivateSession) AppPrefs.int(this, "tab_preview_width_dp", 168) else options.tabPreviewWidthDp,
            onSelectGroup = { group ->
                tabGroupFilter = group
                window.decorView.post { if (!isFinishing && !isDestroyed) showTabs() }
            },
            onSelectTab = { id ->
                tabs.firstOrNull { it.sessionId == id }?.let { tab ->
                    window.decorView.post { if (!isFinishing && !isDestroyed && browserEngine.contains(tab)) selectTab(tab) }
                }
            },
            onCloseTab = { id ->
                tabs.firstOrNull { it.sessionId == id }?.let(::closeTab)
                window.decorView.post { if (!isFinishing && !isDestroyed) showTabs() }
            },
            onTabOptions = { id, optionsAnchor, dismissSwitcher ->
                tabs.firstOrNull { it.sessionId == id }?.let { tab ->
                    showTabActions(
                        tab,
                        optionsAnchor,
                        switchToTab = {
                            dismissSwitcher()
                            if (browserEngine.contains(tab)) selectTab(tab)
                        },
                        refreshTabList = {
                            dismissSwitcher()
                            window.decorView.post { if (!isFinishing && !isDestroyed) showTabs() }
                        }
                    )
                }
            },
            onRecentlyClosed = { showRecentlyClosedTabs() },
            onChangeLayout = { selected ->
                if (isPrivateSession) {
                    BrowserSettingsEngine.putGlobalString(this, "tab_layout", selected)
                    BrowserSettingsEngine.putGlobalString(this, "tab_style", if (selected == "compact") "compact" else "comfortable")
                } else {
                    options = BrowserSettingsEngine.updateProfile(this, profileId, options) {
                        copy(tabSwitcherLayout = selected)
                    }
                }
                window.decorView.post { if (!isFinishing && !isDestroyed) showTabs() }
            },
            onChangeSort = { selected ->
                if (isPrivateSession) BrowserSettingsEngine.putGlobalString(this, "tab_sort", selected)
                else options = BrowserSettingsEngine.updateProfile(this, profileId, options) {
                    copy(tabSortOrder = selected)
                }
                window.decorView.post { if (!isFinishing && !isDestroyed) showTabs() }
            },
            onNewTab = { window.decorView.post { if (!isFinishing && !isDestroyed) newTab() } }
        )
    }

    private fun duplicateTab(tab: BrowserTab) {
        if (!ensureTabSlot()) return
        val duplicate = createTab()
        if (!registerTab(duplicate)) return
        selectTab(duplicate)
        navigateTo(duplicate, tab.pendingUrl ?: tab.url.ifBlank { HOME_ALIAS })
        persistSession()
    }

    private fun chooseTabGroup(tab: BrowserTab, refreshTabList: () -> Unit) {
        if (isPrivateSession) return
        val groups = BrowserTabLibrary.groups(this, profileId)
        val choices = listOf("No group") + groups + "Create new group…"
        val selected = when {
            BrowserTabLibrary.features(this, profileId, tab.sessionId).group.isBlank() -> 0
            else -> groups.indexOf(BrowserTabLibrary.features(this, profileId, tab.sessionId).group).let { (it + 1).coerceAtLeast(0) }
        }
        MilaSurfaceEngine.showSelection(
            context = this,
            anchor = moreButtonView ?: tabsButton,
            palette = palette,
            title = "Tab group",
            labels = choices,
            selectedIndex = selected,
            onSelect = { index ->
                when (index) {
                    0 -> {
                        BrowserTabLibrary.setGroup(this, profileId, tab.sessionId, "")
                        refreshTabList()
                    }
                    choices.lastIndex -> createTabGroup(tab, refreshTabList)
                    else -> {
                        BrowserTabLibrary.setGroup(this, profileId, tab.sessionId, groups[index - 1])
                        refreshTabList()
                    }
                }
            },
            maxHeightDp = 360
        )
    }

    private fun createTabGroup(tab: BrowserTab, refreshTabList: () -> Unit) {
        val input = EditText(this).apply {
            hint = "Group name"
            setSingleLine(true)
            setTextColor(palette.material3Colors.onSurface)
            setHintTextColor(palette.material3Colors.onSurfaceVariant)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = UiKit.inputBackground(this@BrowserActivity, palette, 13f)
        }
        MilaSurfaceEngine.showMilaDialog(this, palette, "New tab group", input, listOf(
            MilaDialogAction("Cancel"),
            MilaDialogAction("Create", primary = true, dismissOnClick = false) { activeDialog ->
                val name = input.text.toString().trim().take(32)
                when {
                    name.isBlank() -> Toast.makeText(this, "Enter a group name", Toast.LENGTH_SHORT).show()
                    BrowserTabLibrary.groups(this, profileId).any { it.equals(name, true) } ->
                        Toast.makeText(this, "That group already exists", Toast.LENGTH_SHORT).show()
                    else -> {
                        BrowserTabLibrary.setGroup(this, profileId, tab.sessionId, name)
                        activeDialog.dismiss()
                        refreshTabList()
                    }
                }
            }
        ), maxWidthDp = 420)
    }

    private fun showRecentlyClosedTabs() {
        if (isPrivateSession) return
        val entries = BrowserTabLibrary.recentlyClosed(this, profileId)
        if (entries.isEmpty()) {
            Toast.makeText(this, "No recently closed tabs", Toast.LENGTH_SHORT).show()
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(10))
        }
        val scroll = android.widget.ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
        }
        lateinit var dialog: Dialog
        entries.forEach { entry ->
            val host = runCatching { entry.url.toUri().host?.removePrefix("www.").orEmpty() }.getOrDefault("")
            val title = entry.title.ifBlank { host.ifBlank { entry.url } }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(60)
                setPadding(dp(11), dp(8), dp(7), dp(8))
                background = UiKit.shape(palette.material3Colors.surface, 14f, palette.material3Colors.outlineVariant, context = this@BrowserActivity)
                val labels = LinearLayout(this@BrowserActivity).apply { orientation = LinearLayout.VERTICAL }
                labels.addView(UiKit.text(this@BrowserActivity, title.take(54), 13f, palette.material3Colors.onSurface, true).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
                addView(UiKit.iconButton(this@BrowserActivity, R.drawable.ic_close, palette, "Forget recently closed tab", 34) {
                    BrowserTabLibrary.removeClosed(this@BrowserActivity, profileId, entry.id)
                    dialog.dismiss()
                    window.decorView.post { if (!isFinishing && !isDestroyed) showRecentlyClosedTabs() }
                })
                setOnClickListener {
                    dialog.dismiss()
                    window.decorView.post { if (!isFinishing && !isDestroyed) restoreClosedTab(entry) }
                }
                UiKit.quiet(this)
            }
            panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        scroll.addView(panel)
        dialog = MilaSurfaceEngine.showMilaDialog(this, palette, "Recently closed · ${entries.size}", scroll, listOf(
            MilaDialogAction("Clear", destructive = true) {
                BrowserTabLibrary.clearRecentlyClosed(this, profileId)
            },
            MilaDialogAction("Done")
        ), maxWidthDp = 470, maxHeightFraction = 0.76f)
    }

    private fun restoreClosedTab(entry: ClosedBrowserTab) {
        if (!ensureTabSlot()) return
        val tab = createTab(sessionId = entry.id).apply {
            title = entry.title
            lastUsedAt = nextLastUsed()
        }
        if (!registerTab(tab)) return
        BrowserTabLibrary.removeClosed(this, profileId, entry.id)
        BrowserTabLibrary.setPinned(this, profileId, entry.id, entry.pinned)
        BrowserTabLibrary.setGroup(this, profileId, entry.id, entry.group)
        selectTab(tab)
        navigateTo(tab, entry.url)
        persistSession()
    }

    private fun showTabActions(
        tab: BrowserTab,
        anchor: View,
        switchToTab: () -> Unit,
        refreshTabList: () -> Unit
    ) {
        val actions = mutableListOf<BrowserMenuItem>()
        val loadingWhenMenuOpened = tab.isLoading && !tab.stopRequested &&
            (tab.progressPercent < 100 || tab.rendererUnresponsive)
        actions += BrowserMenuItem(if (loadingWhenMenuOpened) "Stop loading" else "Refresh", if (loadingWhenMenuOpened) R.drawable.ic_stop else R.drawable.ic_refresh) {
            if (tab.isLoading && !tab.stopRequested && (tab.progressPercent < 100 || tab.rendererUnresponsive)) stopTabLoading(tab)
            else reloadWithSmartCache(tab)
        }
        if (!isPrivateSession) {
            val features = BrowserTabLibrary.features(this, profileId, tab.sessionId)
            actions += BrowserMenuItem(if (features.pinned) "Unpin tab" else "Pin tab", R.drawable.ic_tab) {
                BrowserTabLibrary.setPinned(this, profileId, tab.sessionId, !features.pinned)
                refreshTabList()
            }
            actions += BrowserMenuItem(if (features.group.isBlank()) "Add to group" else "Change tab group", R.drawable.ic_folder) {
                chooseTabGroup(tab, refreshTabList)
            }
        }
        if (tab.url.startsWith("http://") || tab.url.startsWith("https://")) {
            actions += BrowserMenuItem("Share page", R.drawable.ic_share) { shareText(tab.url) }
            actions += BrowserMenuItem("Copy address", R.drawable.ic_copy) { copyText(tab.url) }
        }
        if (activeTab !== tab) actions += BrowserMenuItem("Switch to tab", R.drawable.ic_tabs, action = switchToTab)
        actions += BrowserMenuItem("Clone tab", R.drawable.ic_copy) {
            duplicateTab(tab)
            refreshTabList()
        }
        if (tabs.size > 1) actions += BrowserMenuItem("Close other tabs", R.drawable.ic_close) {
            tabs.toList().filterNot { it === tab }.forEach { other ->
                if (!isPrivateSession) {
                    BrowserTabLibrary.recordClosed(this, profileId, other.sessionId, other.pendingUrl ?: other.url, other.title)
                    BrowserTabLibrary.clearTab(this, profileId, other.sessionId)
                    MilaBrowserSessionEngine.deleteTabSnapshot(this, profileId, other.sessionId)
                }
                browserEngine.remove(other)
                destroyTab(other)
            }
            selectTab(tab)
            persistSession()
            refreshTabList()
        }
        if (!isPrivateSession && (tab.url.startsWith("http://") || tab.url.startsWith("https://"))) {
            actions += BrowserMenuItem("Add bookmark", R.drawable.ic_bookmark) {
                Profiles.addBookmark(this, profileId, tab.url, tab.title)
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            }
        }
        actions += BrowserMenuItem("Close tab", R.drawable.ic_close) {
            closeTab(tab)
            refreshTabList()
        }
        showAnchoredMenu(anchor, actions, heading = "Tab options")
    }

    private data class BrowserMenuItem(val title: String, val icon: Int, val section: String? = null, val action: () -> Unit)

    private fun showBrowserMenu(anchor: View) {
        val current = activeTab
        val loading = current?.let {
            it.isLoading && !it.stopRequested && (it.progressPercent < 100 || it.rendererUnresponsive)
        } == true
        val items = mutableListOf<BrowserMenuItem>()
        fun toolEnabled(key: String): Boolean {
            val definition = BrowserMenuToolCatalog.find(key) ?: return false
            if (isPrivateSession && !definition.privateAllowed) return false
            return if (isPrivateSession) AppPrefs.bool(this, "more_tool_$key", true)
                else BrowserSettingsEngine.profileToolEnabled(this, profileId, key)
        }
        val pageUrl = current?.url.orEmpty()
        val isWebsite = pageUrl.startsWith("https://") || pageUrl.startsWith("http://")
        val isLocalHome = pageUrl == HOME_ALIAS || isHomeAsset(pageUrl)

        // Essential actions are always first and cannot be hidden by customization.
        items += BrowserMenuItem(if (loading) "Stop loading" else "Refresh", if (loading) R.drawable.ic_stop else R.drawable.ic_refresh) {
            current?.let { tab ->
                if (tab.isLoading && !tab.stopRequested && (tab.progressPercent < 100 || tab.rendererUnresponsive)) stopTabLoading(tab)
                else reloadWithSmartCache(tab)
            }
        }
        items += BrowserMenuItem("Online Refresh", R.drawable.ic_refresh) {
            if (current != null && isWebsite && !isLocalHome) refreshOnline(current)
            else Toast.makeText(this, "Open a website to refresh it online", Toast.LENGTH_SHORT).show()
        }
        items += BrowserMenuItem("Share page", R.drawable.ic_share) {
            if (isWebsite && !isLocalHome) shareText(pageUrl)
            else Toast.makeText(this, "Open a page to share", Toast.LENGTH_SHORT).show()
        }
        items += BrowserMenuItem("Copy page address", R.drawable.ic_copy) {
            if (isWebsite && !isLocalHome) copyText(pageUrl)
            else Toast.makeText(this, "No page address", Toast.LENGTH_SHORT).show()
        }
        current?.takeIf { !it.clearBackStackAfterLoad && it.view.canGoBack() }?.let { tab ->
            items += BrowserMenuItem("Back", R.drawable.ic_back) { traverseHistory(tab, forward = false) }
        }
        current?.takeIf { it.view.canGoForward() }?.let { tab ->
            items += BrowserMenuItem("Forward", R.drawable.ic_forward) { traverseHistory(tab, forward = true) }
        }
        if (!isPrivateSession) items += BrowserMenuItem("Add bookmark", R.drawable.ic_bookmark) {
            if (isWebsite && !isLocalHome) {
                Profiles.addBookmark(this, profileId, pageUrl, current?.title.orEmpty())
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            } else Toast.makeText(this, "Open a page to bookmark", Toast.LENGTH_SHORT).show()
        }
        items += BrowserMenuItem("Home", R.drawable.ic_home) { loadHome() }
        if (isWebsite && !isLocalHome) items += BrowserMenuItem("Refresh website icon", R.drawable.ic_refresh) {
            current?.let { tab ->
                val page = tab.pendingUrl?.takeIf(String::isNotBlank) ?: tab.url
                ProfileImageLoader.clearCacheForUrl(applicationContext, page)
                tab.favicon = null
                desktopTabsSignature = ""
                renderDesktopTabs()
                Toast.makeText(this, "Website icon cache cleared", Toast.LENGTH_SHORT).show()
            }
        }

        // Additional browser actions.
        if (toolEnabled("new_tab")) items += BrowserMenuItem("New tab", R.drawable.ic_add, section = "Tools") { newTab() }
        if (!isPrivateSession && toolEnabled("bookmarks")) items += BrowserMenuItem("Bookmarks", R.drawable.ic_bookmark, section = "Tools") { showSavedPages(false) }
        if (!isPrivateSession && toolEnabled("history")) items += BrowserMenuItem("Recent visits", R.drawable.ic_history, section = "Tools") { showSavedPages(true) }
        if (toolEnabled("downloads")) items += BrowserMenuItem("Downloads", R.drawable.ic_download, section = "Tools") { showDownloads() }
        if (!isPrivateSession && toolEnabled("offline_pages")) items += BrowserMenuItem("Offline pages", R.drawable.ic_bookmarks, section = "Tools") { showOfflinePages() }
        if (toolEnabled("find_in_page")) items += BrowserMenuItem("Find in page", R.drawable.ic_search, section = "Tools") { findInPage() }
        if (toolEnabled("reader_mode")) items += BrowserMenuItem("Reader mode", R.drawable.ic_reader, section = "Tools") { toggleReaderMode() }
        if (toolEnabled("translate_page")) items += BrowserMenuItem("Translate page", R.drawable.ic_translate, section = "Tools") { translateCurrentPage() }
        if (!isPrivateSession && toolEnabled("save_offline")) items += BrowserMenuItem("Save page offline", R.drawable.ic_download, section = "Tools") { savePageOffline() }
        if (!isPrivateSession && toolEnabled("import_export")) items += BrowserMenuItem("Import / export bookmarks", R.drawable.ic_bookmarks, section = "Tools") { showBookmarkTools() }
        if (toolEnabled("open_external")) items += BrowserMenuItem("Open in another app", R.drawable.ic_globe, section = "Tools") {
            if (isWebsite && !isLocalHome) openExternalUrl(pageUrl, forceChooser = true)
            else Toast.makeText(this, "Open a website first", Toast.LENGTH_SHORT).show()
        }
        if (toolEnabled("desktop_site")) items += BrowserMenuItem(
            if (options.desktopMode) "Mobile site" else "Desktop site", R.drawable.ic_globe, section = "Tools"
        ) { toggleDesktopSite() }
        if (toolEnabled("zoom_in")) items += BrowserMenuItem("Zoom in", R.drawable.ic_add, section = "Tools") { adjustTextZoom(10) }
        if (toolEnabled("zoom_out")) items += BrowserMenuItem("Zoom out", R.drawable.ic_search, section = "Tools") { adjustTextZoom(-10) }
        if (toolEnabled("reset_zoom")) items += BrowserMenuItem("Reset zoom", R.drawable.ic_refresh, section = "Tools") { setTextZoom(100) }
        if (toolEnabled("print_page")) items += BrowserMenuItem("Print page", R.drawable.ic_download, section = "Tools") { printCurrentPage() }
        if (!isPrivateSession && toolEnabled("scripts")) items += BrowserMenuItem("Scripts", R.drawable.ic_extensions, section = "Tools") {
            startActivity(Intent(this, UserScriptsActivity::class.java)
                .putExtra(UserScriptsActivity.EXTRA_PROFILE_ID, profileId)
                .putExtra(UserScriptsActivity.EXTRA_CURRENT_URL, activeTab?.url.orEmpty()))
        }
        if (!isPrivateSession && toolEnabled("profile_settings")) items += BrowserMenuItem("Settings", R.drawable.ic_settings, section = "Settings") { showProfileSettings() }
        if (!isPrivateSession && toolEnabled("switch_profile")) items += BrowserMenuItem("Switch profile", R.drawable.ic_profile_layout, section = "Profile") { showDashboard() }
        showAnchoredMenu(anchor, items)
    }

    private fun showAnchoredMenu(anchor: View, items: List<BrowserMenuItem>, heading: String = "More") {
        if (items.isEmpty() || isFinishing || isDestroyed) return
        activeFloatingMenu?.dismiss()
        val popup = MilaSurfaceEngine.showMenu(
            this, anchor, palette,
            items.map { item -> UiKit.FloatingMenuItem(item.title, item.icon, action = { item.action.invoke() }, section = item.section) },
            widthDp = 264,
            maxHeightDp = 560,
            heading = heading
        )
        activeFloatingMenu = popup
        popup.setOnDismissListener { if (activeFloatingMenu === popup) activeFloatingMenu = null }
    }

    private fun toggleDesktopSite() {
        val nextDesktop = !options.desktopMode
        options = options.copy(
            desktopMode = nextDesktop,
            userAgentPreset = if (nextDesktop) "desktop_chrome_windows" else "android_chrome",
            customUserAgent = ""
        )
        BrowserSettingsEngine.saveProfile(this, profileId, options)
        applyOptionsToTabs()
        // Update the WebView's UA immediately for the next request. Keep the current
        // document and every tab alive; the user chooses when to navigate/reload.
        Toast.makeText(this, if (nextDesktop) "Desktop site set" else "Mobile site set", Toast.LENGTH_SHORT).show()
    }

    private fun adjustTextZoom(delta: Int) = setTextZoom(options.textZoom + delta)

    private fun setTextZoom(value: Int) {
        val next = value.coerceIn(50, 200)
        options = options.copy(textZoom = next)
        BrowserSettingsEngine.saveProfile(this, profileId, options)
        tabs.forEach { tab -> tab.existingView?.let { view -> runCatching { view.settings.textZoom = next } } }
        Toast.makeText(this, "Text size ${next}%", Toast.LENGTH_SHORT).show()
    }

    private fun printCurrentPage() {
        val tab = activeTab ?: return
        if (tab.url.isBlank() || tab.url == HOME_ALIAS) {
            Toast.makeText(this, "Open a page first", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val manager = getSystemService(Context.PRINT_SERVICE) as android.print.PrintManager
            val adapter = tab.view.createPrintDocumentAdapter(tab.title.ifBlank { "Mila Browse page" })
            manager.print("Mila - ${tab.title.ifBlank { "Page" }}", adapter, android.print.PrintAttributes.Builder().build())
        }.onFailure { Toast.makeText(this, "Printing is unavailable", Toast.LENGTH_SHORT).show() }
    }

    private fun applyReducedMotion(view: WebView) = applyWebsiteOptimization(view)

    private fun applyOptionsToTabs(refreshScriptsForSettingsChange: Boolean = false) {
        tabs.forEach { tab ->
            val view = tab.existingView ?: return@forEach
            BrowserWebViewConfigurator.applyPageOptions(
                context = this,
                view = view,
                options = options,
                useSavedWebsiteCache = useSavedWebsiteCache(),
                javaScriptEnabled = if (tab.url == HOME_ALIAS || isHomeAsset(tab.url)) true else options.javaScript
            )
            runCatching {
                cookieManagerFor(view).apply {
                    setAcceptCookie(options.acceptCookies)
                    setAcceptThirdPartyCookies(view, options.thirdPartyCookies)
                }
            }
            if (refreshScriptsForSettingsChange || tab.scriptRevision != UserScriptStore.revision(this, profileId)) {
                refreshUserScriptsWithoutReload(tab)
            }
            if (options.javaScript && tab.url.isNotBlank() && tab.url != HOME_ALIAS) {
                applyWebsiteOptimization(view)
                val css = org.json.JSONObject.quote(options.customCss)
                view.evaluateJavascript("(function(){var s=document.getElementById('mila-profile-css');if(!$css.length){if(s)s.remove();return;}if(!s){s=document.createElement('style');s.id='mila-profile-css';document.head.appendChild(s);}s.textContent=$css;})()", null)
            }
        }
    }


    private fun activeUserScripts(): List<UserScript> {
        if (isPrivateSession) return emptyList()
        return UserScriptStore.all(this, profileId).filter { it.enabled }
    }

    private fun injectUserScripts(
        tab: BrowserTab,
        view: WebView,
        url: String,
        runAt: String,
        includeNative: Boolean = false
    ) {
        if (isPrivateSession || !options.javaScript || isHomeAsset(url)) return
        val nativeIds = when (runAt) {
            "document-start" -> tab.nativeStartScripts
            "document-end" -> tab.nativeEndScripts
            else -> emptySet()
        }
        activeUserScripts().asSequence()
            .filter { UserScriptStore.normalizeRunAt(it.runAt) == runAt }
            .filter { includeNative || it.id !in nativeIds }
            .filter { script -> script.matches.any { UserScriptStore.matchesUrl(it, url) } }
            .filter { script -> script.excludes.none { UserScriptStore.matchesUrl(it, url) } }
            .forEach { script ->
                val key = "${tab.navigationEpoch}:${script.id}:$runAt"
                if (tab.executedScripts.add(key)) {
                    runCatching { view.evaluateJavascript(UserScriptStore.documentStartWrapper(script), null) }
                        .onFailure { error -> android.util.Log.w("MilaBrowse", "Could not run userscript ${script.name}", error) }
                }
            }
    }

    private fun installUserScripts(tab: BrowserTab, view: WebView = tab.view) {
        tab.scriptHandlers.forEach { runCatching { it.remove() } }
        tab.scriptHandlers.clear()
        tab.nativeStartScripts.clear()
        tab.nativeEndScripts.clear()
        loadedScriptRevision = UserScriptStore.revision(this, profileId)
        tab.scriptRevision = loadedScriptRevision
        if (isPrivateSession || !options.javaScript) return

        val scripts = activeUserScripts()
        val pageWorld = if (WebViewFeature.isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD)) {
            runCatching {
                WebViewCompat.getExecutionWorld(view, androidx.webkit.JavaScriptExecutionWorld.PAGE_WORLD_NAME)
            }.getOrNull()
        } else null

        scripts.forEach { script ->
            val runAt = UserScriptStore.normalizeRunAt(script.runAt)
            if (runAt == "document-idle") return@forEach
            val rules = UserScriptStore.originRules(script.matches)
            if (rules.isEmpty()) return@forEach
            val wrapper = UserScriptStore.documentStartWrapper(script)
            runCatching {
                when {
                    WebViewFeature.isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD) && pageWorld != null -> {
                        val event = if (runAt == "document-start") WebViewCompat.INJECTION_EVENT_DOCUMENT_START
                            else WebViewCompat.INJECTION_EVENT_DOCUMENT_END
                        val handler = WebViewCompat.addJavaScriptOnEvent(view, wrapper, event, rules, pageWorld)
                        tab.scriptHandlers.add(handler)
                        if (runAt == "document-start") tab.nativeStartScripts.add(script.id)
                        else tab.nativeEndScripts.add(script.id)
                    }
                    runAt == "document-start" && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) -> {
                        tab.scriptHandlers.add(WebViewCompat.addDocumentStartJavaScript(view, wrapper, rules))
                        tab.nativeStartScripts.add(script.id)
                    }
                }
            }.onFailure { error ->
                android.util.Log.w("MilaBrowse", "Could not register userscript ${script.name}", error)
            }
        }
    }

    private fun showSavedPages(history: Boolean) {
        val historyEntries = if (history) Profiles.historyEntries(this, profileId) else emptyList()
        val bookmarkEntries = if (!history) BookmarkFoldersStore.list(this, profileId, bookmarkFolderFilter) else emptyList()
        val entries = if (history) historyEntries.map { it.url } else bookmarkEntries.map { it.url }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(10)) }
        lateinit var dialog: Dialog

        if (!history) {
            val folderScroller = android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
            }
            val folderStrip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val folderLabels = listOf("All") + BookmarkFoldersStore.folders(this, profileId)
            folderLabels.forEach { label ->
                val all = label == "All"
                val selected = if (all) bookmarkFolderFilter == null else bookmarkFolderFilter == label
                val chip = MilaComponents.choiceChip(this, palette, label, selected) {
                    bookmarkFolderFilter = if (all) null else label
                    dialog.dismiss()
                    window.decorView.post { if (!isFinishing && !isDestroyed) showSavedPages(false) }
                }
                folderStrip.addView(chip, LinearLayout.LayoutParams(-2, UiKit.touchTargetDp(this, 36)).apply { rightMargin = dp(6) })
            }
            folderScroller.addView(folderStrip)
            panel.addView(folderScroller, LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(this, 40)).apply { bottomMargin = dp(7) })
            val manageFolders = UiKit.text(this, "Manage folders", 11.5f, palette.material3Colors.primary, true).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(3), dp(5), dp(3), dp(8))
                isClickable = true
                setOnClickListener {
                    dialog.dismiss()
                    window.decorView.post { if (!isFinishing && !isDestroyed) showBookmarkFoldersManager() }
                }
                UiKit.quiet(this)
            }
            panel.addView(manageFolders, LinearLayout.LayoutParams(-2, dp(32)))
        }

        if (entries.isEmpty()) {
            panel.addView(UiKit.text(this, if (history) "No recent pages" else "No bookmarks in this folder", 15f, palette.material3Colors.onSurface, true).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(28), 0, dp(8))
            })
            panel.addView(UiKit.text(this, if (history) "Pages you visit will appear here" else "Save a page using the bookmark action in More", 12f, palette.material3Colors.onSurfaceVariant).apply {
                gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), dp(26))
            })
        }
        val scroll = android.widget.ScrollView(this).apply { overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false }
        entries.forEach { url ->
            val bookmark = if (history) null else bookmarkEntries.firstOrNull { it.url == url }
            val host = runCatching { url.toUri().host?.removePrefix("www.").orEmpty() }.getOrDefault("")
            val pageTitle = if (history) historyEntries.firstOrNull { it.url == url }?.title.orEmpty()
                .ifBlank { host.ifBlank { "Saved page" } }
                else bookmark?.title?.ifBlank { host.ifBlank { "Saved page" } } ?: "Saved page"
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(72)
                setPadding(dp(12), dp(10), dp(8), dp(10))
                background = UiKit.rippleBackground(this@BrowserActivity, palette, palette.material3Colors.surface, 15f, palette.material3Colors.outlineVariant)
                val mark = ImageView(this@BrowserActivity).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    background = UiKit.faviconShape(this@BrowserActivity, 50)
                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                    clipToOutline = true
                    setPadding(0, 0, 0, 0)
                    contentDescription = pageTitle + " website icon"
                    ProfileIconCatalog.faviconUrlForPage(url)?.let { source -> ProfileImageLoader.load(this@BrowserActivity, source, this, placeholderTint = palette.material3Colors.primary) }
                }
                addView(mark, LinearLayout.LayoutParams(dp(50), dp(50)).apply { rightMargin = dp(12) })
                val labels = LinearLayout(this@BrowserActivity).apply { orientation = LinearLayout.VERTICAL }
                labels.addView(UiKit.text(this@BrowserActivity, pageTitle, 13.5f, palette.material3Colors.onSurface, true).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
                if (!history) addView(UiKit.iconButton(this@BrowserActivity, R.drawable.ic_folder, palette, "Move bookmark to folder", 34) {
                    showBookmarkFolderPicker(url) {
                        dialog.dismiss()
                        window.decorView.post { if (!isFinishing && !isDestroyed) showSavedPages(false) }
                    }
                })
                addView(UiKit.iconButton(this@BrowserActivity, R.drawable.ic_close, palette,
                    if (history) "Remove from history" else "Remove bookmark", 34) {
                    if (history) Profiles.removeHistory(this@BrowserActivity, profileId, url)
                    else Profiles.removeBookmark(this@BrowserActivity, profileId, url)
                    dialog.dismiss()
                    window.decorView.post { if (!isFinishing && !isDestroyed) showSavedPages(history) }
                })
                setOnClickListener {
                    dialog.dismiss()
                    window.decorView.post { if (!isFinishing && !isDestroyed) activeTab?.let { navigateTo(it, url) } }
                }
                UiKit.quiet(this)
            }
            panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
        scroll.addView(panel)
        val primaryAction = if (history) "Clear history" else "Bookmark tools"
        dialog = MilaSurfaceEngine.showMilaDialog(this, palette,
            if (history) "History · ${entries.size}" else "Bookmarks · ${entries.size}",
            scroll,
            listOf(
                MilaDialogAction(primaryAction, primary = true, destructive = history) {
                    window.decorView.post {
                        if (!isFinishing && !isDestroyed) {
                            if (history) {
                                MilaSurfaceEngine.showConfirmDialog(this, palette, "Clear history?", "Clear",
                                    destructive = true, onConfirm = {
                                        Profiles.clearHistory(this, profileId)
                                        Toast.makeText(this, "History cleared", Toast.LENGTH_SHORT).show()
                                    })
                            } else showBookmarkTools()
                        }
                    }
                },
                MilaDialogAction("Done")
            ), maxWidthDp = 470, maxHeightFraction = 0.78f)
    }

    private fun showBookmarkTools() {
        val choices = listOf("New folder", "Manage folders", "Import bookmarks", "Export bookmarks")
        MilaSurfaceEngine.showSelection(
            context = this,
            anchor = moreButtonView ?: tabsButton,
            palette = palette,
            title = "Bookmarks",
            labels = choices,
            selectedIndex = -1,
            onSelect = { index ->
                when (index) {
                    0 -> createBookmarkFolder()
                    1 -> showBookmarkFoldersManager()
                    2 -> {
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/html", "text/plain"))
                        }
                        startActivityForResult(intent, BOOKMARK_IMPORT_REQUEST)
                    }
                    3 -> {
                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/json"
                            putExtra(Intent.EXTRA_TITLE, "Mila-bookmarks.json")
                        }
                        startActivityForResult(intent, BOOKMARK_EXPORT_REQUEST)
                    }
                }
            },
            maxHeightDp = 300
        )
    }

    private fun createBookmarkFolder(onCreated: ((String) -> Unit)? = null) {
        val input = EditText(this).apply {
            hint = "Folder name"
            setSingleLine(true)
            setTextColor(palette.material3Colors.onSurface)
            setHintTextColor(palette.material3Colors.onSurfaceVariant)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = UiKit.inputBackground(this@BrowserActivity, palette, 13f)
        }
        MilaSurfaceEngine.showMilaDialog(this, palette, "New bookmark folder", input, listOf(
            MilaDialogAction("Cancel"),
            MilaDialogAction("Create", primary = true, dismissOnClick = false) { activeDialog ->
                val name = input.text.toString().trim()
                if (name.isBlank()) Toast.makeText(this, "Enter a folder name", Toast.LENGTH_SHORT).show()
                else {
                    val created = BookmarkFoldersStore.createFolder(this, profileId, name)
                    if (created == null) Toast.makeText(this, "That folder already exists", Toast.LENGTH_SHORT).show()
                    else {
                        activeDialog.dismiss()
                        if (onCreated != null) onCreated(created)
                        else {
                            bookmarkFolderFilter = created
                            showSavedPages(false)
                        }
                    }
                }
            }
        ), maxWidthDp = 420)
    }

    private fun showBookmarkFoldersManager() {
        val folders = BookmarkFoldersStore.folders(this, profileId)
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(10)) }
        lateinit var dialog: Dialog
        folders.forEach { folder ->
            val count = BookmarkFoldersStore.list(this, profileId, folder).size
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52)
                setPadding(dp(9), dp(5), dp(5), dp(5))
                val label = LinearLayout(this@BrowserActivity).apply { orientation = LinearLayout.VERTICAL }
                label.addView(UiKit.text(this@BrowserActivity, folder, 13f, palette.material3Colors.onSurface, true))
                addView(label, LinearLayout.LayoutParams(0, -2, 1f))
                if (folder != BookmarkFoldersStore.DEFAULT_FOLDER) {
                    addView(UiKit.iconButton(this@BrowserActivity, R.drawable.ic_edit, palette, "Rename folder", 34) {
                        dialog.dismiss()
                        window.decorView.post { if (!isFinishing && !isDestroyed) renameBookmarkFolder(folder) }
                    })
                    addView(UiKit.iconButton(this@BrowserActivity, R.drawable.ic_delete, palette, "Delete folder", 34) {
                        MilaSurfaceEngine.showConfirmDialog(
                            this@BrowserActivity, palette, "Delete $folder?", "Delete", destructive = true,
                            onConfirm = {
                                BookmarkFoldersStore.deleteFolder(this@BrowserActivity, profileId, folder)
                                if (bookmarkFolderFilter == folder) bookmarkFolderFilter = null
                                dialog.dismiss()
                                window.decorView.post { if (!isFinishing && !isDestroyed) showBookmarkFoldersManager() }
                            }
                        )
                    })
                }
                UiKit.quiet(this)
            }
            panel.addView(row)
        }
        val scroll = android.widget.ScrollView(this).apply { addView(panel); overScrollMode = View.OVER_SCROLL_NEVER }
        dialog = MilaSurfaceEngine.showMilaDialog(this, palette, "Bookmark folders", scroll, listOf(
            MilaDialogAction("New folder", primary = true) {
                createBookmarkFolder()
            },
            MilaDialogAction("Done")
        ), maxWidthDp = 460, maxHeightFraction = 0.76f)
    }

    private fun renameBookmarkFolder(oldName: String) {
        val input = EditText(this).apply {
            setText(oldName)
            setSingleLine(true)
            setTextColor(palette.material3Colors.onSurface)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = UiKit.inputBackground(this@BrowserActivity, palette, 13f)
        }
        MilaSurfaceEngine.showMilaDialog(this, palette, "Rename folder", input, listOf(
            MilaDialogAction("Cancel"),
            MilaDialogAction("Save", primary = true, dismissOnClick = false) { activeDialog ->
                val name = input.text.toString().trim()
                if (BookmarkFoldersStore.renameFolder(this, profileId, oldName, name)) {
                    if (bookmarkFolderFilter == oldName) bookmarkFolderFilter = name.take(32)
                    activeDialog.dismiss()
                    showBookmarkFoldersManager()
                } else Toast.makeText(this, "Choose a different folder name", Toast.LENGTH_SHORT).show()
            }
        ), maxWidthDp = 420)
    }

    private fun showBookmarkFolderPicker(url: String, onDone: () -> Unit) {
        val folders = BookmarkFoldersStore.folders(this, profileId)
        if (folders.isEmpty()) {
            createBookmarkFolder { folder ->
                BookmarkFoldersStore.move(this, profileId, url, folder)
                onDone()
            }
            return
        }
        MilaSurfaceEngine.showSelection(
            context = this,
            anchor = moreButtonView ?: tabsButton,
            palette = palette,
            title = "Move bookmark",
            labels = folders,
            selectedIndex = -1,
            onSelect = { index ->
                folders.getOrNull(index)?.let { folder ->
                    BookmarkFoldersStore.move(this, profileId, url, folder)
                    onDone()
                }
            },
            maxHeightDp = 360
        )
    }

    private fun importBookmarks(uri: Uri) {
        runCatching {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: error("Cannot read file")
            val imported = BookmarkFoldersStore.importJson(this, profileId, text)
            if (imported > 0) {
                Toast.makeText(this, "Imported $imported bookmarks", Toast.LENGTH_SHORT).show()
                return@runCatching
            }
            val urls = linkedSetOf<String>()
            runCatching {
                val root = org.json.JSONTokener(text).nextValue()
                val array = when (root) {
                    is org.json.JSONArray -> root
                    is org.json.JSONObject -> root.optJSONArray("bookmarks") ?: root.optJSONArray("items")
                    else -> null
                }
                if (array != null) for (i in 0 until array.length()) {
                    val item = array.opt(i)
                    val url = when (item) {
                        is String -> item
                        is org.json.JSONObject -> item.optString("url", item.optString("href", ""))
                        else -> ""
                    }
                    if (url.startsWith("http://") || url.startsWith("https://")) urls.add(url)
                }
            }
            if (urls.isEmpty()) {
                Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                    .findAll(text).map { it.groupValues[1] }
                    .filter { it.startsWith("http://") || it.startsWith("https://") }.forEach(urls::add)
            }
            urls.forEach { Profiles.addBookmark(this, profileId, it) }
            Toast.makeText(this, "Imported ${urls.size} bookmarks", Toast.LENGTH_SHORT).show()
        }.onFailure { Toast.makeText(this, "Could not import bookmarks", Toast.LENGTH_SHORT).show() }
    }

    private fun exportBookmarks(uri: Uri) {
        runCatching {
            val json = BookmarkFoldersStore.exportJson(this, profileId)
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
                ?: error("Cannot write file")
            Toast.makeText(this, "Bookmarks exported", Toast.LENGTH_SHORT).show()
        }.onFailure { Toast.makeText(this, "Could not export bookmarks", Toast.LENGTH_SHORT).show() }
    }

    private fun showProfileSettings() {
        startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PROFILE_ID, profileId))
        @Suppress("DEPRECATION")
        UiKit.applyActivityTransition(this)
    }

    private fun copyText(value: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Mila Browse", value))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    private fun shareText(value: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, value)
        }, "Share"))
    }

    private fun findInPage() {
        val input = EditText(this).apply { setSingleLine(true); hint = "Find text" }
        MilaSurfaceEngine.showMilaDialog(this, palette, "Find in page", input, listOf(
            MilaDialogAction("Close"),
            MilaDialogAction("Clear") { activeTab?.view?.clearMatches() },
            MilaDialogAction("Find", primary = true) {
                val query = input.text.toString().trim()
                if (query.isNotEmpty()) activeTab?.view?.findAllAsync(query)
            }
        ), maxWidthDp = 420)
    }

    private fun showDownloads() {
        runCatching { startActivity(Intent(this, DownloadsActivity::class.java).apply {
            if (!isPrivateSession) putExtra(DownloadsActivity.EXTRA_PROFILE_ID, profileId)
        }) }
            .onFailure { Toast.makeText(this, "Downloads could not be opened", Toast.LENGTH_SHORT).show() }
    }

    private fun installDownloadedApk(uri: Uri, fileName: String) {
        if (!packageManager.canRequestPackageInstalls()) {
            pendingInstallUri = uri
            pendingInstallName = fileName
            waitingForInstallPermission = true
            runCatching {
                startActivityForResult(
                    Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:$packageName".toUri()),
                    INSTALL_SOURCE_REQUEST
                )
            }.onFailure {
                waitingForInstallPermission = false
                pendingInstallUri = null
                pendingInstallName = null
                Toast.makeText(this, "Allow Mila Browse to install apps in Android settings", Toast.LENGTH_LONG).show()
            }
            return
        }
        launchApkInstaller(uri, fileName)
    }

    private fun launchApkInstaller(uri: Uri, fileName: String) {
        fun installerIntent(action: String) = Intent(action).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(contentResolver, fileName, uri)
        }
        try {
            val install = installerIntent(Intent.ACTION_VIEW)
            if (install.resolveActivity(packageManager) != null) {
                startActivity(install)
            } else {
                val view = installerIntent(Intent.ACTION_VIEW)
                if (view.resolveActivity(packageManager) == null) throw android.content.ActivityNotFoundException()
                startActivity(view)
            }
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "No Android package installer is available for this file", Toast.LENGTH_LONG).show()
        } catch (error: SecurityException) {
            android.util.Log.w("MilaBrowse", "Installer could not read downloaded APK: $fileName", error)
            Toast.makeText(this, "Android couldn't read this installer file", Toast.LENGTH_LONG).show()
        } catch (error: Exception) {
            android.util.Log.w("MilaBrowse", "Could not launch installer for $fileName", error)
            Toast.makeText(this, "Android couldn't open this installer file", Toast.LENGTH_LONG).show()
        }
    }

    private fun reloadCurrentInNewTab() {
        val old = activeTab
        val url = old?.url?.ifBlank { MilaBrowserSessionEngine.lastUrl(this, profileId) }.orEmpty()
        if (old != null) closeTabFromList(old)
        val tab = createTab()
        if (!registerTab(tab)) return
        selectTab(tab)
        navigateTo(tab, url.ifBlank { startPage() })
        persistSession()
    }

    private fun closeTabFromList(tab: BrowserTab) {
        if (!isPrivateSession) {
            BrowserTabLibrary.recordClosed(this, profileId, tab.sessionId, tab.pendingUrl ?: tab.url, tab.title)
            BrowserTabLibrary.clearTab(this, profileId, tab.sessionId)
            MilaBrowserSessionEngine.deleteTabSnapshot(this, profileId, tab.sessionId)
        }
        browserEngine.remove(tab)
        if (activeTab === tab) activeTab = null
        destroyTab(tab)
        updateTabCounter()
        updateRendererPriorities()
        persistSession()
    }

    private fun loadHome() {
        activeTab?.let { tab ->
            tab.clearBackStackAfterLoad = true
            if (isPrivateSession) {
                tab.clearHistoryOnLoad = true
                navigateTo(tab, HOME_ALIAS)
            } else if (tab.url == HOME_ALIAS || isHomeAsset(tab.url)) {
                reloadWithSmartCache(tab)
            } else navigateTo(tab, startPage())
        }
    }

    private fun navigateFromAddress() {
        hideAddressSuggestions()
        val raw = address.text.toString().trim()
        if (raw.isBlank()) {
            if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) android.util.Log.w("MilaAddress", "navigation ignored: blank address profile=$profileId")
            return
        }
        val url = BrowserAddressPolicy.resolve(raw) { query -> AppPrefs.searchUrl(this, query, options) }
        if (url == null) {
            if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) android.util.Log.w("MilaAddress", "navigation rejected: invalid address profile=$profileId chars=${raw.length}")
            return
        }
        if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) android.util.Log.d(
            "MilaAddress",
            "navigate profile=$profileId tab=${activeTab?.sessionId.orEmpty()} host=${runCatching { url.toUri().host }.getOrNull()} focused=${address.hasFocus()}"
        )
        activeTab?.let { navigateTo(it, url) } ?: run {
            if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) android.util.Log.e("MilaAddress", "navigation has no active tab profile=$profileId")
        }
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(address.windowToken, 0)
        address.clearFocus()
    }

    /**
     * Search suggestions are intentionally debounced. The previous TextWatcher
     * rebuilt a PopupWindow and synchronously scanned profile history, quick links,
     * and bookmarks for every character. That work ran on the UI thread while the
     * IME was delivering keystrokes, causing long URLs to lose input under load.
     * Keep typing on the hot path and render suggestions only after the user pauses.
     */
    private fun scheduleAddressSuggestions(rawQuery: String) {
        pendingAddressSuggestion?.let(rendererRecoveryHandler::removeCallbacks)
        pendingAddressSuggestion = null
        addressSuggestionPopup?.dismiss()
        addressSuggestionPopup = null
        if (!BrowserSuggestionPolicy.shouldShow(options.searchSuggestions, isPrivateSession, address.hasFocus()) ||
            rawQuery.isBlank() || rawQuery == activeTab?.url || rawQuery == activeTab?.let(::displayTitle) ||
            isDirectAddressInput(rawQuery)) {
            return
        }
        val task = Runnable {
            pendingAddressSuggestion = null
            if (isFinishing || isDestroyed || !::address.isInitialized || !address.hasFocus() ||
                address.text.toString() != rawQuery) return@Runnable
            showAddressSuggestions(rawQuery)
        }
        pendingAddressSuggestion = task
        rendererRecoveryHandler.postDelayed(task, 180L)
    }

    private fun hideAddressSuggestions() {
        pendingAddressSuggestion?.let(rendererRecoveryHandler::removeCallbacks)
        pendingAddressSuggestion = null
        addressSuggestionPopup?.dismiss()
        addressSuggestionPopup = null
    }

    /**
     * Suggestions are for search text, not destinations. Showing a search popup while a
     * user is typing a URL can steal/dismiss the IME connection just as GO is submitted.
     */
    private fun isDirectAddressInput(rawQuery: String): Boolean {
        val query = rawQuery.trim()
        if (query.isBlank()) return false
        return BrowserAddressPolicy.isWebDestination(query) ||
            BrowserAddressPolicy.resolve(query) { query } != query
    }

    private fun showAddressSuggestions(rawQuery: String) {
        if (!::address.isInitialized ||
            !BrowserSuggestionPolicy.shouldShow(options.searchSuggestions, isPrivateSession, address.hasFocus())) {
            hideAddressSuggestions()
            return
        }
        val query = rawQuery.trim()
        val currentUrl = activeTab?.url.orEmpty()
        if (query.isBlank() || query == currentUrl || query == displayTitle(activeTab ?: return) ||
            query.length < 1 || isDirectAddressInput(query)) {
            hideAddressSuggestions()
            return
        }
        val normalized = query.lowercase()
        val suggestions = linkedMapOf<String, Pair<String, String>>()
        fun add(title: String, url: String) {
            if (url.startsWith("http://") || url.startsWith("https://")) {
                suggestions.putIfAbsent(url, title to url)
            }
        }
        Profiles.historyEntries(this, profileId).asSequence().take(120)
            .filter { it.title.contains(normalized, true) || it.url.contains(normalized, true) }
            .take(5).forEach { add(it.title.ifBlank { it.url }, it.url) }
        Profiles.quickLinks(this, profileId).asSequence()
            .filter { it.title.contains(normalized, true) || it.url.contains(normalized, true) }
            .take(4).forEach { add(it.title, it.url) }
        if (suggestions.size < 5) {
            BookmarkFoldersStore.list(this, profileId).asSequence().take(100)
                .filter { it.title.contains(normalized, true) || it.url.contains(normalized, true) }
                .take(5 - suggestions.size).forEach { add(it.title, it.url) }
        }
        val rows = suggestions.values.take(6)
        if (rows.isEmpty() && query.length < 2) {
            hideAddressSuggestions()
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = UiKit.shape(palette.material3Colors.surfaceContainerHigh, 17f, palette.material3Colors.outlineVariant, context = this@BrowserActivity)
        }
        rows.forEach { (title, url) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                addView(UiKit.text(this@BrowserActivity, title.take(64), 13f, palette.material3Colors.onSurface, true).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(UiKit.text(this@BrowserActivity, url, 10.5f, palette.material3Colors.onSurfaceVariant).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0)
                })
                setOnClickListener {
                    hideAddressSuggestions()
                    address.setText(url)
                    address.clearFocus()
                    activeTab?.let { navigateTo(it, url) }
                    (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                        ?.hideSoftInputFromWindow(address.windowToken, 0)
                }
                UiKit.quiet(this)
            }
            panel.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        val searchRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(46)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            addView(UiKit.text(this@BrowserActivity, "Search for  $query", 13f, palette.material3Colors.primary, true),
                LinearLayout.LayoutParams(-1, -2))
            setOnClickListener {
                hideAddressSuggestions()
                address.setText(query)
                navigateFromAddress()
            }
            UiKit.quiet(this)
        }
        panel.addView(searchRow, LinearLayout.LayoutParams(-1, -2))
        hideAddressSuggestions()
        addressSuggestionPopup = MilaSurfaceEngine.showInputSuggestions(this, address, panel).apply {
            setOnDismissListener { if (addressSuggestionPopup === this) addressSuggestionPopup = null }
        }
    }

    /** Open Google OAuth only in a secure external user-agent, never an embedded WebView. */
    private fun openGoogleAuthorizationInSystemBrowser(url: String) {
        Toast.makeText(
            this,
            "Google sign-in opens in your system browser. Its account session is separate from this profile's private website storage.",
            Toast.LENGTH_LONG
        ).show()
        if (!openExternalUrl(url, confirmed = true)) {
            Toast.makeText(this, "No system browser is available for Google sign-in", Toast.LENGTH_LONG).show()
        }
    }

    private fun openExternalUrl(url: String, forceChooser: Boolean = false, confirmed: Boolean = false): Boolean {
        val clean = url.trim()
        if (clean.isBlank()) return false
        if (!confirmed && AppPrefs.bool(this, "confirm_external_links", true)) {
            MilaSurfaceEngine.showMilaDialog(this, palette, "Open another app?", actions = listOf(
                MilaDialogAction("Stay here"),
                MilaDialogAction("Open", primary = true) {
                    openExternalUrl(clean, forceChooser = forceChooser, confirmed = true)
                }
            ))
            return true
        }
        return try {
            if (clean.startsWith("intent:", ignoreCase = true)) {
                val parsed = Intent.parseUri(clean, Intent.URI_INTENT_SCHEME)
                val fallback = parsed.getStringExtra("browser_fallback_url")
                    ?: parsed.getStringExtra("S.browser_fallback_url")
                val external = parsed.apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    // Preserve the package encoded by the originating app link, but
                    // never launch a website-supplied explicit component.
                    component = null
                    selector = null
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    startActivity(external)
                    true
                } catch (_: android.content.ActivityNotFoundException) {
                    val fallbackUri = runCatching { fallback.orEmpty().toUri() }.getOrNull()
                    if (fallbackUri?.scheme in listOf("http", "https")) {
                        activeTab?.let { navigateTo(it, fallbackUri.toString()) }
                        true
                    } else {
                        Toast.makeText(this, "The required app is not installed", Toast.LENGTH_SHORT).show()
                        false
                    }
                }
            } else {
                val uri = clean.toUri()
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme.isBlank()) return false
                val baseIntent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
                if (forceChooser && scheme in setOf("http", "https")) {
                    val targets = packageManager.queryIntentActivities(baseIntent, PackageManager.MATCH_DEFAULT_ONLY)
                        .asSequence()
                        .filter { it.activityInfo?.packageName != packageName }
                        .distinctBy { it.activityInfo?.packageName }
                        .mapNotNull { info ->
                            val activity = info.activityInfo ?: return@mapNotNull null
                            Intent(baseIntent).setClassName(activity.packageName, activity.name)
                        }
                        .toList()
                    when (targets.size) {
                        0 -> {
                            Toast.makeText(this, "No installed app is registered for this link", Toast.LENGTH_SHORT).show()
                            false
                        }
                        1 -> {
                            startActivity(targets.first())
                            true
                        }
                        else -> {
                            val chooser = Intent.createChooser(targets.first(), "Open with")
                            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, targets.drop(1).take(6).toTypedArray())
                            startActivity(chooser)
                            true
                        }
                    }
                } else {
                    startActivity(baseIntent)
                    true
                }
            }
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "No installed app can open this link", Toast.LENGTH_SHORT).show()
            false
        } catch (_: SecurityException) {
            Toast.makeText(this, "This app cannot open that link", Toast.LENGTH_SHORT).show()
            false
        } catch (error: Exception) {
            android.util.Log.w("MilaBrowse", "Could not open external URL: $clean", error)
            Toast.makeText(this, "Could not open this link", Toast.LENGTH_SHORT).show()
            false
        }
    }


    @android.annotation.SuppressLint("RequiresFeature")
    private fun cookieManagerFor(view: WebView): CookieManager =
        MilaProfileStorageEngine.cookieManager(view, useNativeWebViewProfile)

    private fun normalizeAcceptedTypes(types: Array<String>): List<String> {
        val mimeMap = MimeTypeMap.getSingleton()
        return types.flatMap { it.split(',') }
            .map { it.trim().lowercase() }
            .mapNotNull { value ->
                when {
                    value.contains('/') -> value
                    value.startsWith('.') -> mimeMap.getMimeTypeFromExtension(value.removePrefix("."))
                    else -> null
                }
            }.distinct()
    }

    private fun createCaptureIntent(action: String, extension: String): Intent? {
        return runCatching {
            val folder = File(cacheDir, "web-capture").apply { mkdirs() }
            val file = File(folder, "capture_${System.currentTimeMillis()}_${pendingCaptureFiles.size}$extension")
            val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
            val intent = Intent(action).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                clipData = ClipData.newUri(contentResolver, "Mila capture", uri)
            }
            if (intent.resolveActivity(packageManager) == null) {
                file.delete()
                null
            } else {
                pendingCaptureFiles[uri] = file
                intent
            }
        }.getOrNull()
    }

    private fun startDownload(tab: BrowserTab, url: String, userAgent: String, disposition: String?, mimeType: String?) {
        if (!browserEngine.contains(tab)) return
        val request = MilaDownloadEngine.prepareBrowserRequest(
            sourceTabId = tab.sessionId,
            url = url,
            userAgent = userAgent.ifBlank { tab.view.settings.userAgentString },
            referer = tab.url,
            contentDisposition = disposition,
            mimeType = mimeType,
            cookieManager = cookieManagerFor(tab.view)
        )
        if (request == null) {
            Toast.makeText(this, "This download link isn't supported", Toast.LENGTH_SHORT).show()
            return
        }
        val legacyPermissionRequired = MilaDownloadEngine.requiresLegacyStoragePermission(
            apiLevel = android.os.Build.VERSION.SDK_INT,
            permissionGranted = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        )
        if (legacyPermissionRequired) {
            if (pendingBrowserDownloads.size >= 32) {
                Toast.makeText(this, "Too many downloads are waiting for permission", Toast.LENGTH_SHORT).show()
                return
            }
            val shouldRequestPermission = pendingBrowserDownloads.isEmpty()
            pendingBrowserDownloads.addLast(request)
            if (shouldRequestPermission) {
                requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), DOWNLOAD_PERMISSION_REQUEST)
            }
            return
        }
        enqueueBrowserDownload(tab, request)
    }

    private fun enqueueBrowserDownload(tab: BrowserTab, request: MilaBrowserDownloadRequest) {
        if (!browserEngine.contains(tab) || request.sourceTabId != tab.sessionId) {
            Toast.makeText(this, "The tab that started this download is no longer available", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching { MilaDownloadEngine.enqueue(this, request) }
            .onSuccess { Toast.makeText(this, "Download added", Toast.LENGTH_SHORT).show() }
            .onFailure {
                android.util.Log.w("MilaBrowse", "Download could not be queued: ${request.url}", it)
                Toast.makeText(this, it.message?.takeIf(String::isNotBlank) ?: "Could not start download", Toast.LENGTH_SHORT).show()
            }
    }

    private fun isTrackerRequest(raw: String): Boolean {
        val host = runCatching { raw.toUri().host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank()) return false
        val blocked = listOf(
            "doubleclick.net", "googlesyndication.com", "google-analytics.com", "googletagmanager.com",
            "adservice.google.com", "adnxs.com", "scorecardresearch.com", "taboola.com", "outbrain.com",
            "criteo.com", "hotjar.com", "clarity.ms", "mixpanel.com", "segment.io", "segment.com"
        )
        val userBlocked = options.blockedHosts.split(Regex("[,\n\r ]+"))
            .map { it.trim().lowercase().removePrefix("*.").trim('.') }
            .filter { it.contains('.') && it.length <= 253 }
        return blocked.any { host == it || host.endsWith(".$it") } ||
            userBlocked.any { host == it || host.endsWith(".$it") }
    }

    private fun handleBackGesture() {
        val tab = activeTab
        if (tab?.clearBackStackAfterLoad == true && !tab.isLoading) {
            tab.existingView?.let { view -> runCatching { view.clearHistory() } }
            tab.clearBackStackAfterLoad = false
            updateNavigationState(tab)
        }
        val state = MilaBackPolicy.BrowserState(
            fullscreen = fullscreenView != null,
            imeVisible = MilaWindowInsets.isVisible(window),
            addressFocused = ::address.isInitialized && address.hasFocus(),
            blockedWhileLoading = tab?.clearBackStackAfterLoad == true && tab.isLoading,
            canGoBack = tab?.existingView?.canGoBack() == true,
            isLoading = tab?.isLoading == true,
            tabCount = tabs.size,
            privateSession = isPrivateSession,
            homePage = tab?.let { it.url == HOME_ALIAS || isHomeAsset(it.url) } == true
        )
        when (MilaBackPolicy.resolve(state)) {
            MilaBackPolicy.Action.HIDE_FULLSCREEN -> hideFullscreenPlayer()
            MilaBackPolicy.Action.DISMISS_KEYBOARD -> {
                val focused = currentFocus ?: address.takeIf { ::address.isInitialized }
                focused?.windowToken?.let { token ->
                    (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                        ?.hideSoftInputFromWindow(token, 0)
                }
                if (::address.isInitialized) address.clearFocus()
            }
            MilaBackPolicy.Action.CLEAR_ADDRESS_FOCUS -> if (::address.isInitialized) address.clearFocus()
            MilaBackPolicy.Action.WAIT_FOR_NAVIGATION -> Unit
            MilaBackPolicy.Action.FINISH_EMPTY_WINDOW -> finish()
            MilaBackPolicy.Action.CLEAR_HOME_HISTORY -> tab?.existingView?.let { view ->
                runCatching { view.clearHistory() }
            }
            MilaBackPolicy.Action.GO_BACK -> tab?.let { traverseHistory(it, forward = false) }
            MilaBackPolicy.Action.STOP_LOADING -> tab?.let(::stopTabLoading)
            MilaBackPolicy.Action.CLOSE_TAB -> tab?.let(::closeTab)
            MilaBackPolicy.Action.FINISH_PRIVATE -> finish()
            MilaBackPolicy.Action.LOAD_PRIVATE_HOME -> loadHome()
            MilaBackPolicy.Action.SHOW_PROFILE_DASHBOARD -> showDashboard()
        }
    }

    private fun showDashboard() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        ))
        @Suppress("DEPRECATION")
        UiKit.applyActivityTransition(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val next = currentAdaptiveLayoutSpec()
        if (next != adaptiveLayoutSpec && ::webContainer.isInitialized) {
            val selected = activeTab
            buildBrowser()
            selected?.let(::selectTab)
            updateTabCounter()
        }
    }

    override fun onResume() {
        window.setSoftInputMode(BrowserChromeLayoutPolicy.softInputAdjustment())
        super.onResume()
        UiKit.applyWindow(window, palette)
        activityResumed = true
        backgroundWarmLimit = configuredBackgroundWarmLimit()
        updateRendererPriorities()
        activeTab?.let { tab ->
            if (::webContainer.isInitialized) {
                if (tab.view.parent !== webContainer) {
                    (tab.view.parent as? android.view.ViewGroup)?.removeView(tab.view)
                    webContainer.addView(tab.view, 0, FrameLayout.LayoutParams(-1, -1))
                }
                tab.view.visibility = View.VISIBLE
                val renderedUrl = runCatching { tab.view.url.orEmpty() }.getOrDefault("")
                val restoreUrl = tab.pendingUrl?.takeIf { it.isNotBlank() } ?: when {
                    tab.url == HOME_ALIAS -> HOME_ALIAS
                    isHomeAsset(tab.url) -> tab.url
                    tab.url.startsWith("https://") || tab.url.startsWith("http://") -> tab.url
                    else -> MilaBrowserSessionEngine.lastUrl(this, profileId)?.takeIf { it.isNotBlank() } ?: startPage()
                }
                if (BrowserProfileResumePolicy.shouldLoadFallback(renderedUrl, tab.isLoading, tab.rendererUnresponsive)) {
                    tab.pendingUrl = null
                    runCatching { tab.view.onResume() }
                    navigateTo(tab, restoreUrl)
                }
                // Do not infer renderer failure from document.body or a JavaScript return
                // value. Empty documents and script-restricted pages are valid; reloading
                // them here caused unwanted navigation whenever the app resumed.
            }
        }
        registerConnectivityMonitor()
        if (::profileId.isInitialized && !isPrivateSession) {
            val profile = Profiles.all(this).firstOrNull { it.id == profileId }
            profileName = profile?.title ?: profileName
            title = profileName.ifBlank { "Mila Browse" }
            setTaskBrand(title.toString())
            profile?.let {
                profileIllustrationView?.let { image ->
                    image.setImageDrawable(null)
                    UiKit.configureFavicon(image, 36)
                    val vector = ProfileIconCatalog.vectorDrawable(it.icon)
                    if (vector != null) {
                        UiKit.bindSystemGlyph(
                            image, vector, palette, MilaIconRole.APP_ARTWORK,
                            palette.material3Colors.primary,
                            it.iconTitle?.takeIf(String::isNotBlank) ?: it.title + " icon",
                            contentPaddingDp = 8
                        )
                    } else {
                        val source = it.iconUri?.takeIf(String::isNotBlank) ?: ProfileIconCatalog.faviconUrl(it.icon)
                        ProfileImageLoader.load(this, source, image, placeholderTint = palette.material3Colors.primary)
                    }
                    image.contentDescription = it.iconTitle?.takeIf(String::isNotBlank) ?: it.title + " website icon"
                }
            }
        }
        if (::profileId.isInitialized && tabs.isNotEmpty() && !isPrivateSession) {
            val latestRevision = UserScriptStore.revision(this, profileId)
            if (latestRevision != loadedScriptRevision) {
                tabs.forEach { tab ->
                    if (tab.existingView != null && tab.scriptRevision != latestRevision) {
                        refreshUserScriptsWithoutReload(tab)
                    }
                }
                loadedScriptRevision = latestRevision
            }
        }
        if (::profileId.isInitialized && !isPrivateSession && Profiles.all(this).none { it.id == profileId }) {
            finish()
            return
        }
        if (!::palette.isInitialized) return
        if (!isPrivateSession) Profiles.markUsed(this, profileId)
        val refreshed = effectiveProfileOptions()
        if (refreshed != options) {
            val javaScriptChanged = refreshed.javaScript != options.javaScript
            val userAgentChanged = refreshed.userAgentPreset != options.userAgentPreset ||
                refreshed.customUserAgent != options.customUserAgent
            val wallpaperChanged = refreshed.homeWallpaper != options.homeWallpaper
            val webViewSettingsChanged = BrowserSettingsEngine.requiresWebViewUpdate(options, refreshed)
            options = refreshed
            if (webViewSettingsChanged) {
                applyOptionsToTabs(refreshScriptsForSettingsChange = javaScriptChanged || userAgentChanged)
            }
            if (wallpaperChanged) activeTab?.takeIf { it.url == HOME_ALIAS || isHomeAsset(it.url) }?.let(::refreshHome)
        }
        val freshPalette = Palette.from(this, profileAccentIndex(), options.gradientPreset, options.tintStrengthIndex)
        val paletteChanged = freshPalette != palette
        if (paletteChanged) {
            palette = freshPalette
            UiKit.applyAccentTheme(this, profileAccentIndex())
            UiKit.applyWindow(window, palette)
        }
        tabs.forEach { tab -> tab.existingView?.let { view -> runCatching { applyWebsiteCache(view.settings) } } }
        val currentToolbar = resolvedToolbarLayout()
        val currentMorePosition = resolvedMorePosition()
        val currentToolbarButtons = toolbarButtonsPreferenceSignature()
        val currentToolbarAppearance = toolbarAppearanceSignature()
        val currentAccessibilityUi = accessibilityUiSignature()
        val currentToolbarDockPosition = resolvedToolbarDockPosition()
        if (paletteChanged || currentToolbar != toolbarLayoutApplied || currentMorePosition != morePositionApplied ||
            currentToolbarDockPosition != toolbarDockPositionApplied || currentToolbarButtons != toolbarButtonsApplied ||
            currentToolbarAppearance != toolbarAppearanceApplied || currentAccessibilityUi != accessibilityUiApplied) {
            val currentTab = activeTab
            buildBrowser()
            currentTab?.let(::selectTab)
        }
        if (tabs.isEmpty()) openInitialTab()
        updateRendererPriorities()
        activeTab?.takeIf { it.offlineFailedUrl != null }?.let {
            if (isInternetValidated()) retryActiveOfflinePage() else showOfflineOverlay(false)
        }
        if (activeTab?.url == HOME_ALIAS) activeTab?.view?.evaluateJavascript("window.refreshMilaHome&&window.refreshMilaHome()", null)
        UiKit.quietTree(window.decorView)
    }

    override fun onTrimMemory(level: Int) {
        // UI_HIDDEN is a lifecycle signal, not a request to synchronously snapshot every
        // warm renderer. The selected tab is checkpointed in onPause; background tabs
        // retain their saved URL and are checkpointed if they are later cold-evicted.
        backgroundWarmLimit = BrowserMemoryPolicy.warmBackgroundTabsForTrim(
            trimLevel = level,
            configuredWarmTabs = configuredBackgroundWarmLimit(),
            currentWarmTabs = backgroundWarmLimit,
            maximumBackgroundTabs = MAX_BACKGROUND_WARM_TABS
        )
        updateRendererPriorities()
        super.onTrimMemory(level)
    }

    override fun onLowMemory() {
        // Under critical pressure keep only the selected WebView materialized.
        backgroundWarmLimit = 0
        updateRendererPriorities()
        super.onLowMemory()
    }

    @Deprecated("Runtime permission callback is required for Android 9 compatibility")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            WEB_PERMISSION_REQUEST -> {
                val request = pendingWebPermission
                val origin = pendingWebPermissionOrigin
                val capabilities = pendingWebPermissionCapabilities
                pendingWebPermission = null
                pendingWebPermissionOrigin = null
                pendingWebPermissionCapabilities = emptySet()
                if (request != null) {
                    val allowed = request.resources.all { resource ->
                        when (resource) {
                            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            else -> false
                        }
                    }
                    if (!isPrivateSession && origin != null) capabilities.forEach {
                        SitePermissionStore.set(this, profileId, origin, it, allowed)
                    }
                    if (allowed) request.grant(request.resources) else request.deny()
                }
            }
            GEO_PERMISSION_REQUEST -> {
                val origin = pendingGeoOrigin
                val callback = pendingGeoCallback
                val remember = pendingGeoRememberDecision
                pendingGeoOrigin = null
                pendingGeoCallback = null
                pendingGeoRememberDecision = false
                if (origin != null && callback != null) {
                    val allowed = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (remember && !isPrivateSession) SitePermissionStore.set(this, profileId, origin, "location", allowed)
                    callback.invoke(origin, allowed, false)
                }
            }
            DOWNLOAD_PERMISSION_REQUEST -> {
                val queuedRequests = pendingBrowserDownloads.toList()
                pendingBrowserDownloads.clear()
                val granted = permissions.indices.any { index ->
                    permissions[index] == Manifest.permission.WRITE_EXTERNAL_STORAGE &&
                        grantResults.getOrNull(index) == PackageManager.PERMISSION_GRANTED
                }
                if (granted && queuedRequests.isNotEmpty()) {
                    queuedRequests.forEach { request ->
                        val sourceTab = tabs.firstOrNull { it.sessionId == request.sourceTabId }
                        if (sourceTab != null) enqueueBrowserDownload(sourceTab, request)
                    }
                } else if (queuedRequests.isNotEmpty()) {
                    Toast.makeText(this, "Storage permission is needed to save downloads", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    @Deprecated("Activity result API is retained for Android 9 compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            FILE_PICKER_REQUEST -> {
                val callback = pendingFileCallback
                pendingFileCallback = null
                val capture = if (resultCode == RESULT_OK) pendingCaptureFiles.entries.firstOrNull { it.value.exists() && it.value.length() > 0L }?.key else null
                val parsed = if (resultCode == RESULT_OK) WebChromeClient.FileChooserParams.parseResult(resultCode, data) else null
                val uris = when {
                    resultCode != RESULT_OK -> null
                    capture != null -> arrayOf(capture)
                    parsed != null -> parsed
                    data?.clipData != null -> Array(data.clipData!!.itemCount) { index -> data.clipData!!.getItemAt(index).uri }
                    data?.data != null -> arrayOf(data.data!!)
                    else -> null
                }
                callback?.onReceiveValue(uris)
                pendingCaptureFiles.forEach { (uri, file) -> if (uri != capture && file.length() == 0L) file.delete() }
                pendingCaptureFiles.clear()
                return
            }
            INSTALL_SOURCE_REQUEST -> {
                waitingForInstallPermission = false
                val uri = pendingInstallUri
                val name = pendingInstallName ?: "Downloaded app.apk"
                pendingInstallUri = null
                pendingInstallName = null
                if (uri != null && packageManager.canRequestPackageInstalls()) {
                    launchApkInstaller(uri, name)
                } else if (uri != null) {
                    Toast.makeText(this, "Allow Mila Browse to install apps, then try again", Toast.LENGTH_LONG).show()
                }
                return
            }
            BOOKMARK_IMPORT_REQUEST -> {
                if (resultCode == RESULT_OK) data?.data?.let(::importBookmarks)
                return
            }
            BOOKMARK_EXPORT_REQUEST -> {
                if (resultCode == RESULT_OK) data?.data?.let(::exportBookmarks)
                return
            }
        }
    }


    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val requestedProfile = intent.getStringExtra(EXTRA_PROFILE_ID).orEmpty()
        val requestedPrivate = intent.getBooleanExtra(EXTRA_PRIVATE, false)
        if ((requestedProfile.isNotBlank() && requestedProfile != profileId) || requestedPrivate != isPrivateSession) {
            android.util.Log.e("MilaBrowse", "Android reused a browser task for a different profile; reopening in a separate task")
            val replacement = Intent(this, javaClass).apply {
                action = intent.action ?: Intent.ACTION_VIEW
                data = intent.data
                flags = Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                putExtras(intent)
            }
            finish()
            runCatching { startActivity(replacement) }.onFailure {
                android.util.Log.e("MilaBrowse", "Could not recover mismatched profile task", it)
            }
            return
        }
        setIntent(intent)
        if (!isPrivateSession) {
                profileName = Profiles.all(this).firstOrNull { it.id == profileId }?.title ?: profileName
            title = profileName.ifBlank { "Mila Browse" }
        }
        // Deliberately do not call openInitialTab(), navigateTo(), reload(), or recreate tabs.
        activeTab?.let { tab ->
            if (!address.hasFocus()) address.setText(if (tab.url == HOME_ALIAS) "" else displayTitle(tab))
            updateReloadButton(tab)
            updateNavigationState(tab)
        }
    }

    /** Save a WebView history snapshot once for its current navigation epoch. */
    private fun saveTabState(tab: BrowserTab, view: WebView, currentUrl: String): Boolean {
        val saved = MilaBrowserSessionEngine.saveTabSnapshot(this, profileId, tab.sessionId, currentUrl, view)
        if (saved) {
            tab.lastSnapshotUrl = currentUrl
            tab.lastSnapshotEpoch = tab.navigationEpoch
        } else {
            tab.lastSnapshotUrl = null
            tab.lastSnapshotEpoch = -1L
            MilaBrowserSessionEngine.deleteTabSnapshot(this, profileId, tab.sessionId)
        }
        return saved
    }

    /**
     * Checkpoint warm background renderers as well as the foreground page. A profile
     * window can remain paused for a long time and Android may reclaim its process;
     * preserving every stable warm WebView keeps its back/forward history recoverable.
     * Loading or blocked renderers keep their last known URL and discard stale snapshots.
     */
    private fun saveWarmTabStates() {
        if (isPrivateSession || !::profileId.isInitialized) return
        tabs.forEach { tab ->
            if (tab === activeTab) return@forEach
            val view = tab.existingView ?: return@forEach
            val currentUrl = tab.pendingUrl?.takeIf(String::isNotBlank)
                ?: tab.url.takeIf(String::isNotBlank)
                ?: view.url?.takeIf(String::isNotBlank)
                ?: return@forEach
            if (!BrowserProfileResumePolicy.shouldSnapshotTab(
                    expectedUrl = currentUrl,
                    isLoading = tab.isLoading,
                    rendererUnresponsive = tab.rendererUnresponsive
                )) {
                MilaBrowserSessionEngine.deleteTabSnapshot(this, profileId, tab.sessionId)
                tab.lastSnapshotUrl = null
                tab.lastSnapshotEpoch = -1L
                return@forEach
            }
            val alreadySaved = tab.lastSnapshotUrl == currentUrl &&
                tab.lastSnapshotEpoch == tab.navigationEpoch
            if (!alreadySaved) saveTabState(tab, view, currentUrl)
        }
    }

    /** Keep the visible tab safe across Activity pause and process recreation. */
    private fun saveActiveTabState() {
        if (isPrivateSession || !::profileId.isInitialized) return
        val tab = activeTab ?: return
        val view = tab.existingView ?: return
        val currentUrl = tab.pendingUrl?.takeIf(String::isNotBlank)
            ?: tab.url.takeIf(String::isNotBlank)
            ?: view.url?.takeIf(String::isNotBlank)
            ?: return
        if (tab.isLoading || tab.rendererUnresponsive) {
            MilaBrowserSessionEngine.deleteTabSnapshot(this, profileId, tab.sessionId)
            tab.lastSnapshotUrl = null
            tab.lastSnapshotEpoch = -1L
            return
        }
        saveTabState(tab, view, currentUrl)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (!isPrivateSession && ::profileId.isInitialized) persistSession()
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        saveActiveTabState()
        saveWarmTabStates()
        activityResumed = false
        unregisterConnectivityMonitor()
        // Preserve tab documents and their history while pausing every WebView
        // renderer owned by this backgrounded browser window.
        updateRendererPriorities()
        // Cookies belong to the profile, not the active tab. Flush profile data on exit.
        activeTab?.existingView?.let { view -> runCatching { cookieManagerFor(view).flush() } }
        if (!isPrivateSession) activeTab?.url?.takeIf { it.isNotBlank() }?.let { MilaBrowserSessionEngine.saveLastUrl(this, profileId, it) }
        persistSession()
        super.onPause()
    }

    override fun clearBrowserCacheForProfile() {
        if (!::profileId.isInitialized || isPrivateSession || isFinishing || isDestroyed) return
        tabs.forEach { tab -> tab.existingView?.let { view -> runCatching { view.clearCache(true) } } }
    }

    override fun releaseSessionsForDataClear() {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        pendingBrowserDownloads.clear()
        pendingInstallUri = null
        pendingInstallName = null
        waitingForInstallPermission = false
        pendingCaptureFiles.values.forEach { it.delete() }
        pendingCaptureFiles.clear()
        pendingWebPermission?.deny()
        pendingWebPermission = null
        pendingWebPermissionOrigin = null
        pendingWebPermissionCapabilities = emptySet()
        pendingGeoCallback?.let { callback -> pendingGeoOrigin?.let { callback.invoke(it, false, false) } }
        pendingGeoCallback = null
        pendingGeoOrigin = null
        pendingGeoRememberDecision = false
        hideAddressSuggestions()
        tabs.toList().forEach { tab ->
            if (isPrivateSession) tab.existingView?.let { view -> runCatching { view.clearCache(true) } }
            destroyTab(tab)
        }
        browserEngine.clear()
        activeTab = null
        if (::webContainer.isInitialized) webContainer.removeAllViews()
    }

    override fun onDestroy() {
        activityResumed = false
        hideFullscreenPlayer()
        unregisterConnectivityMonitor()
        hideOfflineOverlay()
        hideProfileLoadingOverlay()
        val app = application as MilaApplication
        app.unregisterSessionOwner(this)
        // Explicitly stopping a profile removes its browser document task. Save one
        // final tab snapshot and flush cookies before destroying the WebViews.
        if (!isPrivateSession && ::profileId.isInitialized && tabs.isNotEmpty()) {
            runCatching { persistSession() }.onFailure {
                android.util.Log.w("MilaBrowse", "Final tab session save failed for " + profileId, it)
            }
            activeTab?.existingView?.let { view ->
                runCatching { cookieManagerFor(view).flush() }.onFailure {
                    android.util.Log.w("MilaBrowse", "Final cookie flush failed for " + profileId, it)
                }
            }
        }
        releaseSessionsForDataClear()
        rendererRecoveryTasks.values.forEach(rendererRecoveryHandler::removeCallbacks)
        rendererRecoveryTasks.clear()
        rendererRecoveryGate.clear()
        if (isPrivateSession) {
            runCatching { if (::offlineDirectory.isInitialized) offlineDirectory.deleteRecursively() }
            app.endPrivateSession(this) { Profiles.removeMetadata(this, profileId) }
        }
        super.onDestroy()
    }

    private fun dp(value: Int) = UiKit.dp(this, value)
}
