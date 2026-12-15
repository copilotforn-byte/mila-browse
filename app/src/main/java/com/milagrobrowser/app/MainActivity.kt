package com.milagrobrowser.app

import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.content.Context
import android.net.Uri
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.webkit.WebView
import android.view.inputmethod.InputMethodManager
import java.io.File

private class ProfileTileFrame(context: Context) : FrameLayout(context) {
    override fun performClick(): Boolean = super.performClick()
}

class MainActivity : MilaActivity() {
    private lateinit var grid: GridView
    private lateinit var profileSearch: EditText
    private lateinit var profileGridAccessibility: ProfileGridAccessibilityHelper
    private var profileAdapter: ProfileAdapter? = null
    private lateinit var palette: Palette
    private var profileQuery = ""
    private var layoutSignature = ""
    private var reorderMode = false
    private var reorderBanner: LinearLayout? = null
    private var draggingProfileId: String? = null
    private var dragOrderChanged = false
    private val openingProfileIds = mutableSetOf<String>()
    private var dragHoverTile: ProfileTileFrame? = null
    private var dragHoverOriginalBackground: android.graphics.drawable.Drawable? = null

    private fun currentLayoutSignature() = listOf(
        AppPrefs.int(this, "density", 1),
        AppPrefs.int(this, "app_text_scale", 100),
        AppPrefs.string(this, "home_wallpaper", ""),
        BrowserSettingsEngine.globalString(this, "profile_view_style", "grid")
    ).joinToString(":")

    override fun onCreate(savedInstanceState: Bundle?) {
        Palette.migrateLegacySystemAccentIndex(this)
        val firstDashboard = (application as MilaApplication).consumeInitialLauncherTheme()
        val dark = Palette.isDarkMode(this)
        setTheme(
            if (firstDashboard) {
                if (dark) R.style.AppTheme_Dark else R.style.AppTheme_Light
            } else {
                if (dark) R.style.AppTheme_Internal_Dark else R.style.AppTheme_Internal_Light
            }
        )
        UiKit.applyAccentTheme(this)
        super.onCreate(savedInstanceState)
        setTaskBrand("Mila Browse")
        setBackHandler(::handleDashboardBack, dismissImeFirst = false)
        palette = Palette.from(this)
        UiKit.applyWindow(window, palette)
        layoutSignature = currentLayoutSignature()
        buildScreen()
    }

    private fun handleDashboardBack() {
        if (::profileSearch.isInitialized && profileSearch.hasFocus()) {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.hideSoftInputFromWindow(profileSearch.windowToken, 0)
            if (profileQuery.isNotBlank()) profileSearch.setText("")
            profileSearch.clearFocus()
            return
        }
        // Profile browsers live in separate Android tasks. Finishing the dashboard
        // would reveal the previously used profile task and look like an unwanted switch.
        // Return to the launcher while leaving every profile task untouched in Recents.
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(home) }
            .onFailure { android.util.Log.w("MilaBrowse", "Could not return the dashboard to the launcher", it) }
    }


    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        var resetReorderState = false
        if (draggingProfileId != null || reorderMode || dragHoverTile != null) {
            resetReorderState = true
            dragHoverTile?.background = dragHoverOriginalBackground
            dragHoverTile = null
            dragHoverOriginalBackground = null
            draggingProfileId = null
            dragOrderChanged = false
            reorderMode = false
            reorderBanner?.visibility = View.GONE
        }
        val fresh = Palette.from(this)
        if (fresh != palette) {
            palette = fresh
            UiKit.applyAccentTheme(this)
            UiKit.applyWindow(window, palette)
            layoutSignature = currentLayoutSignature()
            if (::grid.isInitialized) buildScreen()
        } else if (::grid.isInitialized && layoutSignature != currentLayoutSignature()) {
            layoutSignature = currentLayoutSignature()
            buildScreen()
        } else if (::grid.isInitialized) renderProfiles(forceRebind = resetReorderState)
        UiKit.quietTree(window.decorView)
    }

    private fun buildScreen() {
        val root = UiKit.screenColumn(
            this, palette, maxContentWidthDp = 1120,
            minInsetDp = 18, topInsetDp = 12, bottomInsetDp = 12,
            surfaceBackground = dashboardBackground()
        )
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val logo = UiKit.brandLogo(this).apply {
            contentDescription = "Mila Browse contacts"
            isClickable = true
            isFocusable = true
            UiKit.quiet(this)
            setOnClickListener { showContactDetails() }
        }
        top.addView(logo, LinearLayout.LayoutParams(dp(MilaDesignTokens.Size.BRAND_LOGO_SIZE), dp(MilaDesignTokens.Size.BRAND_LOGO_SIZE)).apply { rightMargin = dp(7) })
        top.addView(UiKit.text(this, "Mila Browse", 19f, palette.material3Colors.onSurface, true).apply {
            maxLines = 1
            minimumWidth = dp(104)
            ellipsize = android.text.TextUtils.TruncateAt.END
            isClickable = true
            isFocusable = true
            UiKit.quiet(this)
            setOnClickListener { showContactDetails() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val headerButtonSize = UiKit.touchTargetDp(this, 32)
        top.addView(UiKit.iconButton(this, R.drawable.ic_incognito, palette, "Private browsing", 28, palette.material3Colors.surface) {
            openPrivateSession()
        }.apply { layoutParams = LinearLayout.LayoutParams(headerButtonSize, headerButtonSize).apply { rightMargin = dp(4) } })
        lateinit var profileControlsButton: ImageView
        profileControlsButton = UiKit.iconButton(
            this, R.drawable.ic_tune, palette, "Profile layout and sorting", 28, palette.material3Colors.surface
        ) { showProfileControlsMenu(profileControlsButton) }
        profileControlsButton.layoutParams = LinearLayout.LayoutParams(headerButtonSize, headerButtonSize).apply {
            rightMargin = dp(4)
        }
        top.addView(profileControlsButton)
        top.addView(UiKit.iconButton(this, R.drawable.ic_settings, palette, "Settings", 28, palette.material3Colors.surface) {
            startActivity(Intent(this, SettingsActivity::class.java))
            @Suppress("DEPRECATION")
            UiKit.applyActivityTransition(this)
        }.apply { layoutParams = LinearLayout.LayoutParams(headerButtonSize, headerButtonSize) })
        root.addView(top)

        val addProfile = MilaComponents.primaryAction(
            this, palette, "New", R.drawable.ic_add, ::createProfile
        )
        profileSearch = MilaComponents.searchField(this, palette, "Find a profile").apply {
            setText(profileQuery)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    profileQuery = s?.toString().orEmpty()
                    renderProfiles()
                }
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            })
        }
        val finderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(profileSearch, LinearLayout.LayoutParams(0, dp(46), 1f).apply { rightMargin = dp(8) })
            addView(addProfile, LinearLayout.LayoutParams(-2, dp(42)))
        }
        root.addView(finderRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(18)
            bottomMargin = dp(6)
        })
        reorderBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = if (reorderMode) View.VISIBLE else View.GONE
            setPadding(dp(11), dp(5), dp(5), dp(5))
            background = UiKit.shape(palette.material3Colors.primaryContainer, 13f, palette.material3Colors.outlineVariant, context = this@MainActivity)
            addView(UiKit.text(this@MainActivity, "Reorder profiles", 11.5f, palette.material3Colors.onSurface, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(MilaComponents.actionButton(this@MainActivity, palette, "Done", true) {
                reorderMode = false
                visibility = View.GONE
                renderProfiles()
            }, LinearLayout.LayoutParams(-2, dp(38)))
        }
        root.addView(reorderBanner, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(5)
            bottomMargin = dp(5)
        })

        val profileLayout = currentProfileLayout()
        grid = GridView(this).apply {
            numColumns = profileLayout.columns
            horizontalSpacing = dp(if (profileLayout.appsStyle) 5 else 8)
            verticalSpacing = dp(if (profileLayout.appsStyle) 5 else 8)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            columnWidth = dp(profileLayout.columnWidthDp)
            setPadding(0, dp(8), 0, dp(8))
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isClickable = true
            isFocusable = true
            isLongClickable = true
            selector = Color.TRANSPARENT.toDrawable()
            layoutAnimation = null
        }
        profileAdapter = ProfileAdapter()
        grid.adapter = profileAdapter
        grid.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        grid.setOnItemClickListener { _, _, position, _ ->
            if (!reorderMode) profileAdapter?.itemAt(position)?.let { profile ->
                logProfileRoute("GridView item callback received for ${profile.title} at $position")
                openProfile(profile)
            }
        }
        grid.setOnItemLongClickListener { _, itemView, position, _ ->
            val profile = profileAdapter?.itemAt(position) ?: return@setOnItemLongClickListener false
            val tile = itemView as? ProfileTileFrame ?: return@setOnItemLongClickListener false
            handleProfileLongPress(profile, tile)
        }
        profileGridAccessibility = ProfileGridAccessibilityHelper(grid)
        ViewCompat.setAccessibilityDelegate(grid, profileGridAccessibility)
        grid.setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: android.widget.AbsListView?, scrollState: Int) = Unit
            override fun onScroll(
                view: android.widget.AbsListView?,
                firstVisibleItem: Int,
                visibleItemCount: Int,
                totalItemCount: Int
            ) {
                if (::profileGridAccessibility.isInitialized) profileGridAccessibility.invalidateRoot()
            }
        })
        grid.setOnDragListener { _, event ->
            fun dropPosition(): Int {
                val direct = grid.pointToPosition(event.x.toInt(), event.y.toInt())
                if (direct != GridView.INVALID_POSITION) return direct
                // GridView reports INVALID_POSITION in the gutters between cells. Pick
                // the nearest visible cell so a drop beside an item still has a target.
                var nearestPosition = GridView.INVALID_POSITION
                var nearestDistance = Float.MAX_VALUE
                for (index in 0 until grid.childCount) {
                    val child = grid.getChildAt(index)
                    val dx = when {
                        event.x < child.left -> child.left - event.x
                        event.x > child.right -> event.x - child.right
                        else -> 0f
                    }
                    val dy = when {
                        event.y < child.top -> child.top - event.y
                        event.y > child.bottom -> event.y - child.bottom
                        else -> 0f
                    }
                    val distance = dx * dx + dy * dy
                    if (distance < nearestDistance) {
                        nearestDistance = distance
                        nearestPosition = grid.firstVisiblePosition + index
                    }
                }
                return nearestPosition
            }
            fun restoreHover() {
                dragHoverTile?.background = dragHoverOriginalBackground
                dragHoverTile = null
                dragHoverOriginalBackground = null
            }
            when (event.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> reorderMode &&
                    event.clipDescription?.hasMimeType("text/plain") == true
                android.view.DragEvent.ACTION_DRAG_ENTERED -> reorderMode
                android.view.DragEvent.ACTION_DRAG_LOCATION -> {
                    if (!reorderMode) return@setOnDragListener false
                    val position = dropPosition()
                    val candidate = if (position == GridView.INVALID_POSITION) null
                        else grid.getChildAt(position - grid.firstVisiblePosition) as? ProfileTileFrame
                    if (candidate !== dragHoverTile) {
                        restoreHover()
                        if (candidate != null) {
                            dragHoverTile = candidate
                            dragHoverOriginalBackground = candidate.background
                            val id = candidate.getTag(R.id.profile_tile_id) as? String
                            val targetProfile = id?.let { targetId -> Profiles.all(this).firstOrNull { it.id == targetId } }
                            val targetPalette = targetProfile?.let { target ->
                                val targetOptions = BrowserSettingsEngine.readProfile(this, target.id)
                                Palette.from(this, target.colorIndex, targetOptions.gradientPreset, targetOptions.tintStrengthIndex)
                            } ?: palette
                            candidate.background = UiKit.rippleBackground(this, targetPalette,
                                targetPalette.accentSoft, 17f, targetPalette.accent)
                        }
                    }
                    // Edge scrolling lets a long profile list be reordered without
                    // requiring a precise drop inside the currently visible rows.
                    if (event.y < dp(42)) grid.smoothScrollBy(-dp(28), 90)
                    else if (event.y > grid.height - dp(42)) grid.smoothScrollBy(dp(28), 90)
                    true
                }
                android.view.DragEvent.ACTION_DRAG_EXITED -> {
                    restoreHover()
                    reorderMode
                }
                android.view.DragEvent.ACTION_DROP -> {
                    val movingId = event.localState as? String ?: draggingProfileId
                    val position = dropPosition()
                    val targetProfile = profileAdapter?.itemAt(position)
                    val child = if (position == GridView.INVALID_POSITION) null
                        else grid.getChildAt(position - grid.firstVisiblePosition)
                    if (reorderMode && !movingId.isNullOrBlank() && targetProfile != null && !dragOrderChanged) {
                        val listStyle = AppPrefs.string(this, "profile_view_style", "grid") == "list"
                        val after = child != null && if (listStyle) {
                            event.y > child.top + child.height / 2f
                        } else {
                            val horizontalOffset = kotlin.math.abs(event.x - (child.left + child.width / 2f))
                            val verticalOffset = kotlin.math.abs(event.y - (child.top + child.height / 2f))
                            if (horizontalOffset >= verticalOffset) event.x > child.left + child.width / 2f
                            else event.y > child.top + child.height / 2f
                        }
                        dragOrderChanged = Profiles.moveTo(this, movingId, targetProfile.id, after)
                    }
                    restoreHover()
                    true
                }
                android.view.DragEvent.ACTION_DRAG_ENDED -> {
                    val source = event.localState as? String
                    restoreHover()
                    if (source != null && source == draggingProfileId) {
                        draggingProfileId = null
                        val changed = dragOrderChanged
                        dragOrderChanged = false
                        if (changed) grid.post {
                            if (!isFinishing && !isDestroyed && reorderMode) renderProfiles(forceRebind = true)
                        }
                    }
                    reorderMode
                }
                else -> false
            }
        }
        // GridView must receive a bounded height directly. Wrapping it in a ScrollView
        // can force measurement of every row and defeat adapter view recycling.
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        val contentInset = UiKit.contentInset(this, 1120, 18)
        MilaWindowInsets.install(root, contentInset, dp(12), contentInset, dp(12))
        UiKit.quietTree(window.decorView)
        renderProfiles()
    }

    private fun currentProfileLayout(): ProfileLayoutSpec = ProfileLayoutEngine.resolve(
        AppPrefs.string(this, "profile_view_style", "grid"),
        resources.configuration.screenWidthDp,
        resources.configuration.screenHeightDp
    )

    private fun renderProfiles(forceRebind: Boolean = false) {
        if (!::grid.isInitialized) return
        // Seed the dedicated ChatGPT profile once, without ever reusing the legacy
        // compatibility profile's hidden storage or changing existing user profiles.
        MilaProfileCatalogEngine.ensureStarterChatGPTProfile(this)
        profileAdapter?.refresh(forceRebind)
    }

    private inner class ProfileAdapter : BaseAdapter() {
        private var items: List<BrowserProfile> = emptyList()
        fun refresh(forceRebind: Boolean = false) {
            val all = Profiles.all(this@MainActivity)
            val nextItems = if (profileQuery.isBlank()) all else all.filter { it.title.contains(profileQuery.trim(), ignoreCase = true) }
            if (!forceRebind && nextItems == items) return
            items = nextItems
            notifyDataSetChanged()
            if (::profileGridAccessibility.isInitialized) profileGridAccessibility.invalidateRoot()
        }
        override fun getCount(): Int = items.size
        fun itemAt(position: Int): BrowserProfile? = items.getOrNull(position)
        fun positionOf(profileId: String): Int = items.indexOfFirst { it.id == profileId }
        override fun getItem(position: Int): Any? = itemAt(position)
        override fun getItemId(position: Int): Long = items[position].id.hashCode().toLong()
        override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
            val profile = items[position]
            val layout = currentProfileLayout()
            val style = layout.style
            val tile = (convertView as? ProfileTileFrame)?.takeIf { it.tag == "profile_tile:$style" } ?: profileTile(profile)
            tile.layoutParams = android.widget.AbsListView.LayoutParams(-1, dp(layout.itemHeightDp))
            bindProfileTile(tile, profile)
            return tile
        }
    }

    private fun profileTile(profile: BrowserProfile): ProfileTileFrame {
        val layout = currentProfileLayout()
        val style = layout.style
        val listStyle = layout.listStyle
        val iconSize = layout.iconSizeDp
        val itemPalette = Palette.from(this, profile.colorIndex, BrowserSettingsEngine.readProfile(this, profile.id).gradientPreset, BrowserSettingsEngine.readProfile(this, profile.id).tintStrengthIndex)
        val frame = ProfileTileFrame(this).apply {
            tag = "profile_tile:$style"
            minimumHeight = dp(layout.itemHeightDp)
            background = MilaSurfaceEngine.profileTileBackground(this@MainActivity, itemPalette, appsStyle = style == "apps")
            foreground = MilaSurfaceEngine.profileTileForeground(this@MainActivity, itemPalette, appsStyle = style == "apps")
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            isDuplicateParentStateEnabled = true
            isClickable = true
            isFocusable = false
            isLongClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        val row = LinearLayout(this).apply {
            tag = "profile_content"
            gravity = if (listStyle) Gravity.CENTER_VERTICAL else Gravity.CENTER
            orientation = if (listStyle) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(dp(if (listStyle) 10 else if (style == "apps") 0 else 2), dp(if (style == "apps") 2 else 5), dp(6), dp(5))
            isClickable = false
            isFocusable = false
            isLongClickable = false
        }
        val icon = ImageView(this).apply {
            tag = "profile_icon"
            UiKit.configureFavicon(this, iconSize)
            contentDescription = profile.title + " website icon"
            // The card frame owns taps and long presses; letting child ImageViews
            // consume ACTION_DOWN prevented the icon's gesture from reaching it.
            isClickable = false
            isFocusable = false
            isLongClickable = false
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(iconSize), dp(iconSize)).apply { if (listStyle) rightMargin = dp(13) else bottomMargin = dp(if (style == "apps") 4 else 6) })
        row.addView(UiKit.text(this, profile.title, layout.titleSizeSp, itemPalette.material3Colors.onSurface, true).apply {
            tag = "profile_title"; gravity = if (listStyle) Gravity.CENTER_VERTICAL else Gravity.CENTER
            textAlignment = if (listStyle) View.TEXT_ALIGNMENT_VIEW_START else View.TEXT_ALIGNMENT_CENTER
            includeFontPadding = false; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            isClickable = false
            isFocusable = false
            isLongClickable = false
        }, LinearLayout.LayoutParams(if (listStyle) 0 else -1, -2, if (listStyle) 1f else 0f))
        frame.addView(row, FrameLayout.LayoutParams(-1, -1))
        val dragHandle = UiKit.systemGlyph(
            this, R.drawable.ic_drag_handle, itemPalette, MilaIconRole.CONTROL,
            itemPalette.material3Colors.primary, "Drag to reorder"
        ).apply {
            tag = "profile_drag_handle"
            background = MilaSurfaceEngine.iconTile(this@MainActivity, itemPalette, 22)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            visibility = if (reorderMode) View.VISIBLE else View.GONE
            isClickable = false
            isFocusable = false
            contentDescription = "Drag to reorder"
        }
        frame.addView(dragHandle, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(2); rightMargin = dp(5)
        })
        UiKit.quiet(frame)
        return frame
    }

    private fun bindProfileTile(tile: ProfileTileFrame, profile: BrowserProfile) {
        val layout = currentProfileLayout()
        val style = layout.style
        val listStyle = layout.listStyle
        val iconSize = layout.iconSizeDp
        val itemPalette = Palette.from(this, profile.colorIndex, BrowserSettingsEngine.readProfile(this, profile.id).gradientPreset, BrowserSettingsEngine.readProfile(this, profile.id).tintStrengthIndex)
        tile.background = MilaSurfaceEngine.profileTileBackground(this, itemPalette, appsStyle = style == "apps")
        tile.foreground = MilaSurfaceEngine.profileTileForeground(this, itemPalette, appsStyle = style == "apps")
        tile.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        tile.clipToOutline = true
        tile.isDuplicateParentStateEnabled = true
        tile.findViewWithTag<ImageView>("profile_drag_handle")?.apply {
            visibility = if (reorderMode) View.VISIBLE else View.GONE
            imageTintList = android.content.res.ColorStateList.valueOf(itemPalette.material3Colors.primary)
            background = MilaSurfaceEngine.iconTile(this@MainActivity, itemPalette, 22)
        }
        val row = tile.findViewWithTag<LinearLayout>("profile_content")
        row?.orientation = if (listStyle) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        row?.gravity = if (listStyle) Gravity.CENTER_VERTICAL else Gravity.CENTER
        row?.setPadding(dp(if (listStyle) 10 else if (style == "apps") 0 else 2), dp(if (style == "apps") 2 else 5), dp(6), dp(5))
        val icon = tile.findViewWithTag<ImageView>("profile_icon")
        icon.layoutParams = (icon.layoutParams as? LinearLayout.LayoutParams)?.apply { width = dp(iconSize); height = dp(iconSize); rightMargin = if (listStyle) dp(13) else 0; bottomMargin = if (listStyle) 0 else dp(if (style == "apps") 4 else 6) }
        icon.setImageDrawable(null); icon.imageTintList = null; icon.clearColorFilter(); icon.imageAlpha = 255
        UiKit.configureFavicon(icon, iconSize)
        icon.contentDescription = profile.iconTitle?.takeIf(String::isNotBlank) ?: "${profile.title} website icon"
        val vector = ProfileIconCatalog.vectorDrawable(profile.icon)
        if (vector != null) {
            UiKit.bindSystemGlyph(
                icon, vector, itemPalette, MilaIconRole.APP_ARTWORK,
                itemPalette.material3Colors.primary,
                profile.iconTitle?.takeIf(String::isNotBlank) ?: profile.title + " icon",
                contentPaddingDp = 8
            )
            icon.setTag(R.id.profile_image_uri, profile.icon)
        } else {
            val source = profile.iconUri?.takeIf(String::isNotBlank) ?: ProfileIconCatalog.faviconUrl(profile.icon)
            ProfileImageLoader.load(this, source, icon, placeholderTint = itemPalette.material3Colors.primary) { loaded ->
                if (!loaded && icon.getTag(R.id.profile_image_uri) == source) {
                    UiKit.bindSystemGlyph(
                        icon, R.drawable.ic_public, itemPalette, MilaIconRole.APP_ARTWORK,
                        itemPalette.material3Colors.primary, "Website icon unavailable", contentPaddingDp = 11
                    )
                }
            }
        }
        val title = tile.findViewWithTag<TextView>("profile_title")?.apply {
            text = profile.title
            setTextColor(itemPalette.material3Colors.onSurface)
            MilaTypographySystem.apply(this, this@MainActivity, layout.titleSizeSp, bold = true)
            gravity = if (listStyle) Gravity.CENTER_VERTICAL else Gravity.CENTER
            textAlignment = if (listStyle) View.TEXT_ALIGNMENT_VIEW_START else View.TEXT_ALIGNMENT_CENTER
            isClickable = false
            isFocusable = false
            isLongClickable = false
        }
        row?.apply {
            isClickable = false
            isFocusable = false
            isLongClickable = false
        }
        icon.isClickable = false
        icon.isFocusable = false
        icon.isLongClickable = false

        // The tile handles physical input and forwards it into the existing GridView
        // item contract. ExploreByTouchHelper separately exposes one virtual node for
        // TalkBack/UIAutomator, avoiding duplicate native and virtual accessibility items.
        tile.setTag(R.id.profile_tile_id, profile.id)
        tile.isClickable = true
        tile.isFocusable = false
        tile.isLongClickable = true
        tile.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        tile.contentDescription = null
        var tapDispatched = false
        var longPressHandled = false
        var touchMoved = false
        var downX = 0f
        var downY = 0f
        val touchSlop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        tile.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    tapDispatched = false
                    longPressHandled = false
                    touchMoved = false
                    downX = event.x
                    downY = event.y
                    logProfileRoute("Physical profile tile touch down")
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.abs(event.x - downX) > touchSlop ||
                        kotlin.math.abs(event.y - downY) > touchSlop) touchMoved = true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    logProfileRoute("Physical profile tile touch up; moved=$touchMoved longPress=$longPressHandled")
                    // Some GridView/provider combinations deliver DOWN/UP to a clickable
                    // recycled child without invoking View.performClick(). Dispatch the
                    // tap here as a guarded fallback; return false so ViewGroup scrolling,
                    // pressed-state handling and the configured long-press callback remain intact.
                    if (!touchMoved && !longPressHandled && !tapDispatched) {
                        logProfileRoute("Dispatching direct ACTION_UP tap for ${profile.title}")
                        // Do not set tapDispatched here. The OnClickListener below owns
                        // that transition; it marks the gesture consumed immediately
                        // before dispatching the profile action. Setting it first makes
                        // performClick() invoke a listener that rejects its own click.
                        val delivered = tile.performClick()
                        logProfileRoute("Direct ACTION_UP performClick delivered=$delivered for ${profile.title}")
                    }
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    tapDispatched = true
                    touchMoved = true
                }
            }
            false
        }
        tile.setOnClickListener {
            if (!tapDispatched && !longPressHandled) {
                tapDispatched = true
                logProfileRoute("Profile tile OnClickListener accepted ${profile.title}")
                performProfileTileClick(profile, tile)
            } else {
                logProfileRoute("Ignored duplicate profile tile click for ${profile.title}; tapDispatched=$tapDispatched longPress=$longPressHandled")
            }
        }
        tile.setOnLongClickListener {
            longPressHandled = true
            tapDispatched = true
            val position = visibleProfileTilePosition(profile.id, tile)
            if (position == GridView.INVALID_POSITION) {
                android.util.Log.w("MilaProfileRoute", "Ignored stale long-press on a recycled profile tile")
                false
            } else {
                handleProfileLongPress(profile, tile)
            }
        }
    }

    private fun showProfileControlsMenu(anchor: View) {
        val currentStyle = AppPrefs.string(this, "profile_view_style", "grid")
        val currentSort = Profiles.sortMode(this)
        val items = mutableListOf<UiKit.FloatingMenuItem>()
        listOf(
            Triple("grid", "Grid layout", R.drawable.ic_grid_view),
            Triple("apps", "Apps layout", R.drawable.ic_apps),
            Triple("list", "List layout", R.drawable.ic_view_list)
        ).forEach { (value, label, icon) ->
            items += UiKit.FloatingMenuItem(
                title = label, icon = icon,
                action = { setProfileViewStyle(value) },
                checked = currentStyle == value,
                section = "Profile layout"
            )
        }
        val sortModes = listOf(
            Triple("recent", "Recently used", R.drawable.ic_history),
            Triple("least_recent", "Least recently used", R.drawable.ic_history),
            Triple("most_used", "Most used", R.drawable.ic_sort),
            Triple("least_used", "Least used", R.drawable.ic_sort),
            Triple("newest", "Newest profiles", R.drawable.ic_event),
            Triple("oldest", "Oldest profiles", R.drawable.ic_event),
            Triple("az", "Name · A to Z", R.drawable.ic_sort),
            Triple("za", "Name · Z to A", R.drawable.ic_sort),
            Triple("color", "Profile colour", R.drawable.ic_palette)
        )
        sortModes.forEach { (mode, label, icon) ->
            items += UiKit.FloatingMenuItem(
                title = label, icon = icon,
                action = { setProfileSortMode(mode) },
                checked = currentSort == mode,
                section = "Sort profiles"
            )
        }
        items += UiKit.FloatingMenuItem(
            title = "Arrange manually", icon = R.drawable.ic_drag_handle,
            action = { enterProfileReorderMode() },
            checked = currentSort == "manual", section = "Sort profiles"
        )
        if (currentSort == "manual") items += UiKit.FloatingMenuItem(
            title = "Reset manual order", icon = R.drawable.ic_refresh,
            action = { resetManualProfileOrder() }, section = "Sort profiles"
        )
        MilaSurfaceEngine.showMenu(
            context = this, anchor = anchor, palette = palette,
            items = items, widthDp = 266, maxHeightDp = 560,
            heading = "Profiles"
        )
    }


    private fun setProfileSortMode(mode: String) {
        Profiles.setSortMode(this, mode)
        reorderMode = false
        reorderBanner?.visibility = View.GONE
        renderProfiles(forceRebind = true)
    }

    private fun resetManualProfileOrder() {
        // Resolve the current profile set by the canonical creation-time policy,
        // persist that complete sequence, then return to the manual editor.
        Profiles.resetManualOrder(this)
        reorderMode = true
        draggingProfileId = null
        dragOrderChanged = false
        reorderBanner?.visibility = View.VISIBLE
        renderProfiles(forceRebind = true)
    }

    private fun enterProfileReorderMode() {
        if (profileQuery.isNotBlank()) profileSearch.setText("")
        Profiles.setSortMode(this, "manual")
        reorderMode = true
        draggingProfileId = null
        dragOrderChanged = false
        reorderBanner?.visibility = View.VISIBLE
        renderProfiles(forceRebind = true)
    }


    private fun setProfileViewStyle(style: String) {
        val normalized = ProfileLayoutEngine.normalize(style)
        BrowserSettingsEngine.putGlobalString(this, "profile_view_style", normalized)
        layoutSignature = ""
        buildScreen()
        if (::grid.isInitialized) renderProfiles(forceRebind = true)
    }

    private fun showContactDetails() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(8))
        }
        panel.addView(UiKit.text(this, "Contacts", 19f, palette.material3Colors.onSurface, true))
        fun contactRow(iconId: Int, label: String, value: String, action: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = UiKit.rippleBackground(this@MainActivity, palette, palette.material3Colors.surfaceVariant, 15f, palette.material3Colors.outlineVariant)
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
                setOnLongClickListener {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
                    Toast.makeText(this@MainActivity, "$label copied", Toast.LENGTH_SHORT).show()
                    true
                }
            }
            val icon = UiKit.systemGlyph(
                this, iconId, palette, MilaIconRole.FEATURE,
                palette.material3Colors.primary, label
            )
            row.addView(icon, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(12) })
            row.addView(UiKit.text(this, label, 14f, palette.material3Colors.onSurface, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
        }
        contactRow(R.drawable.ic_email, "Gmail", "gospelahaneku500@gmail.com") {
            runCatching { startActivity(Intent(Intent.ACTION_SENDTO, "mailto:gospelahaneku500@gmail.com".toUri())) }
                .onFailure { Toast.makeText(this, "No email app available", Toast.LENGTH_SHORT).show() }
        }
        contactRow(R.drawable.ic_send, "Telegram", "https://t.me/+rLUAYq3Ik7M0Njk0") {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, "https://t.me/+rLUAYq3Ik7M0Njk0".toUri())) }
                .onFailure { Toast.makeText(this, "Telegram link could not be opened", Toast.LENGTH_SHORT).show() }
        }
        MilaSurfaceEngine.showMilaDialog(this, palette, "Contacts", panel, listOf(
            MilaDialogAction("Close")
        ), maxWidthDp = 380)
    }

    private fun createProfile() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(6))
        }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val symbol = UiKit.systemGlyph(
            this, R.drawable.ic_add, palette, MilaIconRole.CONTROL, palette.material3Colors.onPrimary, "New profile"
        ).apply {
            background = MilaSurfaceEngine.roundedSquare(this@MainActivity, palette.material3Colors.primary, 38)
            setPadding(dp(9), dp(9), dp(9), dp(9))
        }
        heading.addView(symbol, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(11) })
        heading.addView(UiKit.text(this, "New profile", 17f, palette.material3Colors.onSurface, true))
        panel.addView(heading, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        val input = MilaComponents.searchField(this, palette, "Profile name").apply {
            MilaTypographySystem.apply(this, this@MainActivity, 15f)
            setPadding(dp(14), dp(11), dp(14), dp(11))
        }
        panel.addView(input, LinearLayout.LayoutParams(-1, dp(48)))
        MilaSurfaceEngine.showMilaDialog(this, palette, "New profile", panel, listOf(
            MilaDialogAction("Cancel"),
            MilaDialogAction("Create", primary = true, dismissOnClick = false) { dialog ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) { input.error = "Enter a profile name"; return@MilaDialogAction }
                try {
                    val profile = Profiles.create(this, name)
                    dialog.dismiss()
                    renderProfiles()
                    openProfile(profile)
                } catch (_: IllegalStateException) {
                    Toast.makeText(this, "Could not create profile", Toast.LENGTH_SHORT).show()
                }
            }
        ), maxWidthDp = 380)
    }

    /**
     * GridView exposes its recycled AdapterView children inconsistently across Android
     * and System WebView/OEM combinations. Model the visible profile tiles as virtual
     * accessibility children instead: this is the supported ExploreByTouchHelper path
     * for custom/recycled drawing surfaces and keeps one stable, actionable node/card.
     */
    private inner class ProfileGridAccessibilityHelper(host: GridView) : ExploreByTouchHelper(host) {
        override fun getVirtualViewAt(x: Float, y: Float): Int {
            val position = grid.pointToPosition(x.toInt(), y.toInt())
            return if (position == GridView.INVALID_POSITION || profileAdapter?.itemAt(position) == null) {
                INVALID_ID
            } else {
                position + 1
            }
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            val first = grid.firstVisiblePosition
            for (offset in 0 until grid.childCount) {
                val position = first + offset
                if (profileAdapter?.itemAt(position) != null) virtualViewIds += position + 1
            }
        }

        @Suppress("DEPRECATION") // ExploreByTouchHelper requires parent-relative bounds for virtual nodes.
        override fun onPopulateNodeForVirtualView(
            virtualViewId: Int,
            node: AccessibilityNodeInfoCompat
        ) {
            val position = virtualViewId - 1
            val profile = profileAdapter?.itemAt(position)
            val child = grid.getChildAt(position - grid.firstVisiblePosition)
            if (profile == null || child == null) {
                node.contentDescription = "Profile unavailable"
                node.isEnabled = false
                return
            }
            node.className = android.widget.Button::class.java.name
            node.text = profile.title
            node.contentDescription = if (reorderMode) {
                "Drag ${profile.title} to reorder profiles"
            } else {
                "Open ${profile.title} profile. Long press for profile actions"
            }
            node.isEnabled = child.isEnabled
            node.isClickable = true
            node.isLongClickable = true
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            node.addAction(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK)
            node.setBoundsInParent(android.graphics.Rect(child.left, child.top, child.right, child.bottom))
        }

        override fun onPerformActionForVirtualView(
            virtualViewId: Int,
            action: Int,
            arguments: Bundle?
        ): Boolean {
            val position = virtualViewId - 1
            val profile = profileAdapter?.itemAt(position) ?: return false
            val tile = grid.getChildAt(position - grid.firstVisiblePosition) as? ProfileTileFrame
                ?: return false
            return when (action) {
                AccessibilityNodeInfoCompat.ACTION_CLICK -> {
                    if (reorderMode) return false
                    val handled = performProfileTileClick(profile, tile)
                    if (handled) sendEventForVirtualView(
                        virtualViewId,
                        android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED
                    )
                    handled
                }
                AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> {
                    val handled = handleProfileLongPress(profile, tile)
                    if (handled) sendEventForVirtualView(
                        virtualViewId,
                        android.view.accessibility.AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
                    )
                    handled
                }
                else -> false
            }
        }
    }

    private fun logProfileRoute(message: String) {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            android.util.Log.i("MilaProfileRoute", message)
        }
    }

    /** Resolve a visible adapter row and verify it still owns the recycled view. */
    private fun visibleProfileTilePosition(profileId: String, tile: ProfileTileFrame): Int {
        val position = profileAdapter?.positionOf(profileId) ?: GridView.INVALID_POSITION
        val childIndex = position - grid.firstVisiblePosition
        if (position == GridView.INVALID_POSITION || childIndex !in 0 until grid.childCount) {
            logProfileRoute("Profile tile $profileId is not visible: position=$position first=${grid.firstVisiblePosition} childIndex=$childIndex childCount=${grid.childCount}")
            return GridView.INVALID_POSITION
        }
        val ownsView = grid.getChildAt(childIndex) === tile && profileAdapter?.itemAt(position)?.id == profileId
        if (!ownsView) logProfileRoute("Profile tile $profileId no longer owns child index $childIndex")
        return if (ownsView) position else GridView.INVALID_POSITION
    }

    /** Route touch and virtual accessibility clicks through the same AdapterView callback. */
    private fun performProfileTileClick(profile: BrowserProfile, tile: ProfileTileFrame): Boolean {
        if (reorderMode) return false
        val position = visibleProfileTilePosition(profile.id, tile)
        if (position == GridView.INVALID_POSITION) {
            android.util.Log.w("MilaProfileRoute", "Ignored stale click on a recycled profile tile")
            return false
        }
        logProfileRoute("Dispatching profile tile click at adapter position $position")
        val handled = grid.performItemClick(tile, position, profile.id.hashCode().toLong())
        logProfileRoute("Profile tile click dispatched: $handled")
        if (!handled) openProfile(profile)
        return true
    }

    private fun handleProfileLongPress(profile: BrowserProfile, tile: ProfileTileFrame): Boolean {
        if (reorderMode) {
            val payload = android.content.ClipData.newPlainText("Mila Browse profile", profile.id)
            draggingProfileId = profile.id
            dragOrderChanged = false
            val started = tile.startDragAndDrop(payload, View.DragShadowBuilder(tile), profile.id, 0)
            if (!started) draggingProfileId = null
            return true
        }
        return when (AppPrefs.string(this, "profile_long_press_action", "menu")) {
            "open" -> { openProfile(profile); true }
            "off" -> true
            else -> { showProfileActions(profile, tile); true }
        }
    }

    private fun showProfileActions(profile: BrowserProfile, anchor: View) {
        val actions = listOf(
            UiKit.FloatingMenuItem("Open profile", R.drawable.ic_public, action = { openProfile(profile) }, section = "Session"),
            UiKit.FloatingMenuItem("Stop profile", R.drawable.ic_stop, action = { stopProfile(profile) }, section = "Session"),
            UiKit.FloatingMenuItem("Profile icon", R.drawable.ic_public, action = { ProfileIconPicker.show(this, profile) { renderProfiles() } }, section = "Profile"),
            UiKit.FloatingMenuItem("Profile colour", R.drawable.ic_palette, action = { chooseProfileColour(profile, anchor) }, section = "Profile"),
            UiKit.FloatingMenuItem("Customize profile", R.drawable.ic_tune, action = {
                startActivity(Intent(this, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.EXTRA_PROFILE_ID, profile.id))
                @Suppress("DEPRECATION")
                UiKit.applyActivityTransition(this)
            }, section = "Profile"),
            UiKit.FloatingMenuItem("Rename", R.drawable.ic_edit, action = { renameProfile(profile) }, section = "Manage"),
            UiKit.FloatingMenuItem("Clone profile", R.drawable.ic_add, action = {
                try {
                    if (Profiles.all(this).size >= Profiles.MAX_PROFILES) {
                        Toast.makeText(this, "Up to ${Profiles.MAX_PROFILES} profiles", Toast.LENGTH_SHORT).show()
                        return@FloatingMenuItem
                    }
                    val cloned = Profiles.create(this, profile.title + " copy", profile.colorIndex, profile.icon)
                    if (!profile.iconUri.isNullOrBlank()) Profiles.setIconUri(this, cloned.id, profile.iconUri, profile.iconTitle)
                    renderProfiles()
                } catch (_: IllegalStateException) {
                    Toast.makeText(this, "Could not create profile", Toast.LENGTH_SHORT).show()
                }
            }, section = "Manage"),
            UiKit.FloatingMenuItem("Delete profile", R.drawable.ic_delete, action = { confirmDelete(profile) }, destructive = true, section = "Manage")
        )
        val profilePalette = Palette.from(this, profile.colorIndex, BrowserSettingsEngine.readProfile(this, profile.id).gradientPreset, BrowserSettingsEngine.readProfile(this, profile.id).tintStrengthIndex)
        val originalBackground = anchor.background?.constantState?.newDrawable(resources)?.mutate()
            ?: anchor.background
        anchor.background = MilaSurfaceEngine.profileTileHighlight(this, profilePalette)
        anchor.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        anchor.clipToOutline = true
        val popup = runCatching {
            MilaSurfaceEngine.showMenu(this, anchor, profilePalette, actions, widthDp = 252, maxHeightDp = 500,
                heading = profile.title)
        }.getOrElse {
            MilaSurfaceEngine.showMenu(this, window.decorView, profilePalette, actions, widthDp = 252,
                maxHeightDp = 500, heading = "${profile.title} options")
        }
        popup.setOnDismissListener {
            if (anchor.isAttachedToWindow && originalBackground != null) {
                anchor.background = originalBackground
                anchor.invalidateOutline()
            }
        }
    }

    private fun stopProfile(profile: BrowserProfile) {
        val title = profile.title
        val result = ProfileProcessSlots.stopProfileTasks(this, profile.id)
        when {
            result.stoppedTasks > 0 -> Toast.makeText(
                this,
                "$title stopped. Tabs and website data are saved.",
                Toast.LENGTH_SHORT
            ).show()
            result.matchingTasks == 0 && result.failedTasks == 0 ->
                Toast.makeText(this, "$title is already stopped", Toast.LENGTH_SHORT).show()
            else -> Toast.makeText(this, "Could not stop $title", Toast.LENGTH_LONG).show()
        }
        renderProfiles()
    }

    private fun renameProfile(profile: BrowserProfile) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(8))
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        val mark = UiKit.systemGlyph(
            this, R.drawable.ic_edit, palette, MilaIconRole.CONTROL, palette.material3Colors.primary, "Rename profile"
        ).apply {
            background = MilaSurfaceEngine.roundedSquare(this@MainActivity, palette.material3Colors.primaryContainer, 38)
            setPadding(dp(9), dp(9), dp(9), dp(9))
        }
        heading.addView(mark, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(11) })
        heading.addView(UiKit.text(this, "Rename profile", 17f, palette.material3Colors.onSurface, true))
        panel.addView(heading)
        panel.addView(UiKit.text(this, "Profile name", 11f, palette.material3Colors.onSurfaceVariant, true).apply {
            setPadding(dp(2), 0, dp(2), dp(6))
        })
        val field = MilaComponents.searchField(this, palette, "Profile name").apply {
            setText(profile.title)
            MilaTypographySystem.apply(this, this@MainActivity, 15f)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            selectAll()
        }
        panel.addView(field, LinearLayout.LayoutParams(-1, dp(48)))
        MilaSurfaceEngine.showMilaDialog(this, palette, "Rename profile", panel, listOf(
            MilaDialogAction("Cancel"),
            MilaDialogAction("Save", primary = true, dismissOnClick = false) { dialog ->
                val name = field.text.toString().trim()
                if (name.isBlank()) {
                    field.error = "Enter a profile name"
                    return@MilaDialogAction
                }
                Profiles.rename(this, profile, name)
                dialog.dismiss()
                renderProfiles()
            }
        ), maxWidthDp = 380)
        field.requestFocus()
    }

    private fun chooseProfileColour(profile: BrowserProfile, anchor: View) {
        MilaSurfaceEngine.showPalette(this, anchor, Palette.from(this, profile.colorIndex, BrowserSettingsEngine.readProfile(this, profile.id).gradientPreset, BrowserSettingsEngine.readProfile(this, profile.id).tintStrengthIndex), profile.colorIndex, title = "Profile accent") { index ->
            Profiles.setColor(this, profile.id, index)
            renderProfiles()
        }
    }

    private fun confirmDelete(profile: BrowserProfile) {
        MilaSurfaceEngine.showConfirmDialog(
            context = this,
            palette = palette,
            title = "Delete ${profile.title}?",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = {
                (application as MilaApplication).deleteProfileData(profile.id, onResult = { success ->
                    runOnUiThread {
                        if (success) renderProfiles()
                        else Toast.makeText(
                            this,
                            "Profile data could not be fully removed. Its storage assignment was kept.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                })
            }
        )
    }

    private fun openPrivateSession() {
        try {
            val nativeProfiles = (application as MilaApplication).supportsWebViewProfiles()
            startActivity(Intent(this, if (nativeProfiles) BrowserActivity::class.java else PrivateBrowserActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                flags = Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                data = "milabrowse://private/${java.util.UUID.randomUUID()}".toUri()
                putExtra(BrowserActivity.EXTRA_PRIVATE, true)
            })
            @Suppress("DEPRECATION")
            UiKit.applyActivityTransition(this)
        } catch (error: Exception) {
            android.util.Log.e("MilaBrowse", "Could not open private browser", error)
            Toast.makeText(this, "Private browsing could not be opened", Toast.LENGTH_LONG).show()
        }
    }

    @android.annotation.SuppressLint("RequiresFeature")
    private fun openProfile(profile: BrowserProfile) {
        logProfileRoute("openProfile entered for ${profile.title}")
        if (!openingProfileIds.add(profile.id)) return
        val current = Profiles.all(this).firstOrNull { it.id == profile.id }
        if (current == null) {
            openingProfileIds.remove(profile.id)
            Toast.makeText(this, "Profile unavailable", Toast.LENGTH_SHORT).show()
            renderProfiles(forceRebind = true)
            return
        }
        val app = application as MilaApplication
        logProfileRoute("Requesting WebView startup gate for ${current.title}")
        app.afterWebViewStartup {
            logProfileRoute("WebView startup gate released for ${current.title}")
            runOnUiThread {
                try {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val nativeAvailable = app.supportsWebViewProfiles()
                    when (val route = MilaProfileStorageEngine.assignForLaunch(this, current.id, nativeAvailable)) {
                        MilaProfileStorageEngine.Route.NamedWebViewProfile ->
                            launchProfileTask(current, nativeProfile = true, slot = null)
                        is MilaProfileStorageEngine.Route.IsolatedProcess ->
                            launchProfileTask(current, nativeProfile = false, slot = requireNotNull(route.existingSlot))
                    }
                } catch (error: Exception) {
                    android.util.Log.e("MilaProfileRoute", "Could not launch profile ${current.id}", error)
                    val safeFallback = runCatching {
                        MilaProfileStorageEngine.mayFallbackFromUnassignedNamedProfile(
                            nativeWasAssigned = MilaProfileStorageEngine.isNamedBackend(this, current.id),
                            existingSlot = MilaProfileStorageEngine.existingProcessSlot(this, current.id),
                            namedProfileExists = MilaProfileStorageEngine.hasNamedProfile(this, current.id)
                        )
                    }.getOrDefault(false)
                    if (safeFallback) {
                        runCatching {
                            val slot = MilaProfileStorageEngine.reserveProcessSlot(this, current.id)
                            launchProfileTask(current, nativeProfile = false, slot = slot)
                        }.onFailure { fallback ->
                            Toast.makeText(this, fallback.message ?: "Could not open profile", Toast.LENGTH_LONG).show()
                        }
                    } else {
                        Toast.makeText(this, error.message ?: "Could not open profile", Toast.LENGTH_LONG).show()
                    }
                } finally {
                    openingProfileIds.remove(current.id)
                    profileAdapter?.refresh(forceRebind = true)
                }
            }
        }
    }

    private fun launchProfileTask(profile: BrowserProfile, nativeProfile: Boolean, slot: Int?) {
        if (isFinishing || isDestroyed) return
        if (nativeProfile == (slot != null)) {
            throw IllegalArgumentException("A profile route must use exactly one storage backend")
        }
        val component = if (nativeProfile) {
            android.content.ComponentName(this, BrowserActivity::class.java)
        } else {
            android.content.ComponentName(this, ProfileProcessSlots.activityClassName(requireNotNull(slot)))
        }
        val profileUri = "milabrowse://profile/${android.net.Uri.encode(profile.id)}".toUri()

        val existingTask = runCatching {
            (getSystemService(ACTIVITY_SERVICE) as ActivityManager).appTasks.firstOrNull { task ->
                val base = task.taskInfo?.baseIntent ?: return@firstOrNull false
                base.component == component && base.data == profileUri
            }
        }.getOrNull()
        if (existingTask != null) {
            val moved = runCatching { existingTask.moveToFront(); true }.getOrDefault(false)
            if (moved) {
                android.util.Log.i("MilaProfileRoute", "Foregrounded existing profile task ${profile.id}")
                return
            }
        }

        val intent = if (nativeProfile) Intent(this, BrowserActivity::class.java)
            else ProfileProcessSlots.activityIntent(this, requireNotNull(slot))
        intent.apply {
            action = Intent.ACTION_VIEW
            // Distinct document tasks are created only after the exact profile task
            // could not be foregrounded above. MULTIPLE_TASK prevents Android from
            // merging two different profile sessions into one task.
            flags = Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            data = profileUri
            putExtra(BrowserActivity.EXTRA_PROFILE_ID, profile.id)
            putExtra(BrowserActivity.EXTRA_PROFILE_NAME, profile.title)
            if (slot != null) putExtra(ProfileProcessSlots.EXTRA_PROFILE_SLOT, slot)
        }
        try {
            android.util.Log.i("MilaProfileRoute", "Starting ${component.className} for ${profile.id}; slot=$slot; named=$nativeProfile; created=${profile.createdAt}")
            startActivity(intent)
            @Suppress("DEPRECATION")
            UiKit.applyActivityTransition(this)
        } catch (error: Exception) {
            android.util.Log.e("MilaProfileRoute", "Activity launch failed for ${profile.id}", error)
            Toast.makeText(
                this,
                error.message?.takeIf(String::isNotBlank) ?: "Android could not start this profile",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun dashboardBackground(): android.graphics.drawable.Drawable {
        val wallpaper = MilaWallpaperEngine.resolve(
            context = this,
            privateSession = false,
            profileId = null,
            profileSelection = null,
            appSelection = AppPrefs.string(this, "home_wallpaper", "")
        )
        return MilaWallpaperEngine.nativeBackground(this, palette, wallpaper)
    }


    private fun dp(value: Int) = UiKit.dp(this, value)
}
