package com.milagrobrowser.app

import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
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
import android.window.OnBackInvokedCallback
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

private class ProfileTileFrame(context: Context) : FrameLayout(context)

class MainActivity : Activity() {
    private lateinit var grid: GridView
    private lateinit var profileSearch: EditText
    private var profileAdapter: ProfileAdapter? = null
    private lateinit var palette: Palette
    private var profileQuery = ""
    private var layoutSignature = ""
    private var dashboardBackCallback: OnBackInvokedCallback? = null
    private var reorderMode = false
    private var reorderBanner: LinearLayout? = null
    private var draggingProfileId: String? = null
    private var dragOrderChanged = false
    private var dragHoverTile: ProfileTileFrame? = null
    private var dragHoverOriginalBackground: android.graphics.drawable.Drawable? = null

    private fun currentLayoutSignature() = listOf(
        AppPrefs.int(this, "density", 1),
        AppPrefs.int(this, "app_text_scale", 100),
        AppPrefs.string(this, "home_wallpaper", ""),
        AppPrefs.string(this, "profile_view_style", "grid")
    ).joinToString(":")

    override fun onCreate(savedInstanceState: Bundle?) {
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
        window.setWindowAnimations(0)
        if (Build.VERSION.SDK_INT >= 33) {
            val callback = OnBackInvokedCallback { handleDashboardBack() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            dashboardBackCallback = callback
        }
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
    }

    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("GestureBackNavigation")
    override fun onBackPressed() = handleDashboardBack()

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) dashboardBackCallback?.let {
            runCatching { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        }
        dashboardBackCallback = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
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
        } else if (::grid.isInitialized) renderProfiles()
        UiKit.quietTree(window.decorView)
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = dashboardBackground()
            val inset = UiKit.contentInset(this@MainActivity, 1120, 18)
            setPadding(inset, dp(12), inset, dp(12))
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    val inset = UiKit.contentInset(this@MainActivity, 1120, 18)
                    view.setPadding(inset, bars.top + dp(12), inset, bars.bottom + dp(12))
                } else {
                    @Suppress("DEPRECATION")
                    val inset = UiKit.contentInset(this@MainActivity, 1120, 18)
                    view.setPadding(inset, insets.systemWindowInsetTop + dp(12), inset, insets.systemWindowInsetBottom + dp(12))
                }
                insets
            }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val logo = UiKit.brandLogo(this, 42, 9f).apply {
            contentDescription = "Mila Browse contacts"
            isClickable = true
            isFocusable = true
            UiKit.quiet(this)
            setOnClickListener { showContactDetails() }
        }
        top.addView(logo, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(11) })
        top.addView(UiKit.text(this, "Mila Browse", 22f, palette.text, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            isClickable = true
            isFocusable = true
            UiKit.quiet(this)
            setOnClickListener { showContactDetails() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val headerButtonSize = UiKit.touchTargetDp(this, 42)
        top.addView(UiKit.iconButton(this, R.drawable.ic_incognito, palette, "Private browsing") {
            openPrivateSession()
        }.apply { layoutParams = LinearLayout.LayoutParams(headerButtonSize, headerButtonSize).apply { rightMargin = dp(6) } })
        val activeProfileStyle = AppPrefs.string(this, "profile_view_style", "grid")
        val profileStyleIcon = when (activeProfileStyle) {
            "apps" -> R.drawable.ic_apps
            "list" -> R.drawable.ic_view_list
            else -> R.drawable.ic_grid_view
        }
        lateinit var profileStyleButton: ImageView
        profileStyleButton = UiKit.iconButton(
            this, profileStyleIcon, palette,
            "Profile layout: ${activeProfileStyle.replaceFirstChar { it.uppercase() }}. Change layout"
        ) { showProfileStyleMenu(profileStyleButton) }
        profileStyleButton.layoutParams = LinearLayout.LayoutParams(headerButtonSize, headerButtonSize).apply {
            rightMargin = dp(6)
        }
        top.addView(profileStyleButton)
        lateinit var sortButton: ImageView
        sortButton = UiKit.iconButton(this, R.drawable.ic_sort, palette, "Sort and arrange profiles") {
            showProfileSortMenu(sortButton)
        }
        sortButton.layoutParams = LinearLayout.LayoutParams(headerButtonSize, headerButtonSize).apply { rightMargin = dp(6) }
        top.addView(sortButton)
        top.addView(UiKit.iconButton(this, R.drawable.ic_settings, palette, "Settings") {
            startActivity(Intent(this, SettingsActivity::class.java))
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        })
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
            background = UiKit.shape(palette.accentSoft, 13f, palette.outline, context = this@MainActivity)
            addView(UiKit.text(this@MainActivity, "Long-press a profile, then drag it to reorder", 11.5f, palette.text, true),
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

        grid = GridView(this).apply {
            val layoutSpec = BrowserLayoutPolicy.resolve(
                resources.configuration.screenWidthDp,
                resources.configuration.screenHeightDp,
                resources.configuration.keyboard != android.content.res.Configuration.KEYBOARD_NOKEYS,
                false
            )
            numColumns = when (AppPrefs.string(this@MainActivity, "profile_view_style", "grid")) {
                "apps" -> (layoutSpec.profileGridColumns + 1).coerceAtMost(8)
                "list" -> 1
                else -> layoutSpec.profileGridColumns
            }
            horizontalSpacing = dp(8)
            verticalSpacing = dp(8)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            columnWidth = when (AppPrefs.string(this@MainActivity, "profile_view_style", "grid")) { "apps" -> dp(82); "list" -> dp(320); else -> dp(112) }
            setPadding(0, dp(8), 0, dp(8))
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isAnimationCacheEnabled = false
            layoutAnimation = null
        }
        profileAdapter = ProfileAdapter()
        grid.adapter = profileAdapter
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
                            val targetPalette = targetProfile?.let { Palette.from(this, it.colorIndex) } ?: palette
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
        UiKit.quietTree(window.decorView)
        renderProfiles()
    }

    private fun renderProfiles(forceRebind: Boolean = false) {
        if (!::grid.isInitialized) return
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
        }
        override fun getCount(): Int = items.size
        fun itemAt(position: Int): BrowserProfile? = items.getOrNull(position)
        override fun getItem(position: Int): Any? = itemAt(position)
        override fun getItemId(position: Int): Long = items[position].id.hashCode().toLong()
        override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
            val profile = items[position]
            val style = AppPrefs.string(this@MainActivity, "profile_view_style", "grid")
            val tile = (convertView as? ProfileTileFrame)?.takeIf { it.tag == "profile_tile:$style" } ?: profileTile(profile)
            tile.layoutParams = android.widget.AbsListView.LayoutParams(-1, when (AppPrefs.string(this@MainActivity, "profile_view_style", "grid")) { "list" -> dp(64); "apps" -> dp(92); else -> dp(112) })
            bindProfileTile(tile, profile)
            return tile
        }
    }

    private fun profileTile(profile: BrowserProfile): ProfileTileFrame {
        val style = AppPrefs.string(this, "profile_view_style", "grid")
        val listStyle = style == "list"
        val iconSize = if (listStyle) 42 else if (style == "apps") 48 else 56
        val itemPalette = Palette.from(this, profile.colorIndex)
        val frame = ProfileTileFrame(this).apply {
            tag = "profile_tile:$style"
            minimumHeight = dp(if (listStyle) 64 else 90)
            background = UiKit.rippleBackground(this@MainActivity, itemPalette, itemPalette.surface, 16f, itemPalette.outline)
            isClickable = true
            isFocusable = true
            isLongClickable = true
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        val row = LinearLayout(this).apply {
            tag = "profile_content"
            gravity = if (listStyle) Gravity.CENTER_VERTICAL else Gravity.CENTER
            orientation = if (listStyle) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(dp(if (listStyle) 10 else 2), dp(5), dp(6), dp(5))
            isClickable = false
            isFocusable = false
            isLongClickable = false
        }
        val icon = ImageView(this).apply {
            tag = "profile_icon"; scaleType = ImageView.ScaleType.FIT_CENTER
            background = UiKit.faviconShape(this@MainActivity, iconSize)
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND; clipToOutline = true
            setPadding(0, 0, 0, 0); contentDescription = profile.title + " website icon"
            // The card frame owns taps and long presses; letting child ImageViews
            // consume ACTION_DOWN prevented the icon's gesture from reaching it.
            isClickable = false
            isFocusable = false
            isLongClickable = false
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(iconSize), dp(iconSize)).apply { if (listStyle) rightMargin = dp(13) else bottomMargin = dp(6) })
        row.addView(UiKit.text(this, profile.title, if (style == "apps") 11f else 13f, itemPalette.text, true).apply {
            tag = "profile_title"; gravity = if (listStyle) Gravity.CENTER_VERTICAL else Gravity.CENTER
            textAlignment = if (listStyle) View.TEXT_ALIGNMENT_VIEW_START else View.TEXT_ALIGNMENT_CENTER
            includeFontPadding = false; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            isClickable = false
            isFocusable = false
            isLongClickable = false
        }, LinearLayout.LayoutParams(if (listStyle) 0 else -1, -2, if (listStyle) 1f else 0f))
        frame.addView(row, FrameLayout.LayoutParams(-1, -1))
        val dragHandle = ImageView(this).apply {
            tag = "profile_drag_handle"
            setImageResource(R.drawable.ic_drag_handle)
            imageTintList = android.content.res.ColorStateList.valueOf(itemPalette.accent)
            background = UiKit.shape(itemPalette.accentSoft, 9f, null, context = this@MainActivity)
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
        val style = AppPrefs.string(this, "profile_view_style", "grid")
        val listStyle = style == "list"
        val iconSize = if (listStyle) 42 else if (style == "apps") 48 else 56
        val itemPalette = Palette.from(this, profile.colorIndex)
        tile.background = UiKit.rippleBackground(this, itemPalette, itemPalette.surface, 16f, itemPalette.outline)
        tile.findViewWithTag<ImageView>("profile_drag_handle")?.apply {
            visibility = if (reorderMode) View.VISIBLE else View.GONE
            imageTintList = android.content.res.ColorStateList.valueOf(itemPalette.accent)
            background = UiKit.shape(itemPalette.accentSoft, 9f, null, context = this@MainActivity)
        }
        val row = tile.findViewWithTag<LinearLayout>("profile_content")
        row?.orientation = if (listStyle) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        row?.gravity = if (listStyle) Gravity.CENTER_VERTICAL else Gravity.CENTER
        row?.setPadding(dp(if (listStyle) 10 else 2), dp(5), dp(6), dp(5))
        val icon = tile.findViewWithTag<ImageView>("profile_icon")
        icon.layoutParams = (icon.layoutParams as? LinearLayout.LayoutParams)?.apply { width = dp(iconSize); height = dp(iconSize); rightMargin = if (listStyle) dp(13) else 0; bottomMargin = if (listStyle) 0 else dp(6) }
        icon.setImageDrawable(null); icon.imageTintList = null; icon.clearColorFilter(); icon.imageAlpha = 255
        icon.scaleType = ImageView.ScaleType.FIT_CENTER; icon.setPadding(0, 0, 0, 0)
        icon.background = UiKit.faviconShape(this, iconSize); icon.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND; icon.clipToOutline = true
        icon.contentDescription = profile.iconTitle?.takeIf(String::isNotBlank) ?: "${profile.title} website icon"
        val source = profile.iconUri?.takeIf(String::isNotBlank) ?: ProfileIconCatalog.faviconUrl(profile.icon)
        ProfileImageLoader.load(this, source, icon, placeholderTint = itemPalette.accent) { loaded ->
            if (!loaded && icon.getTag(R.id.profile_image_uri) == source) {
                icon.setImageResource(R.drawable.ic_public)
                icon.imageTintList = android.content.res.ColorStateList.valueOf(itemPalette.accent)
                icon.scaleType = ImageView.ScaleType.CENTER_INSIDE
                icon.setPadding(dp(11), dp(11), dp(11), dp(11))
            }
        }
        val title = tile.findViewWithTag<TextView>("profile_title")?.apply {
            text = profile.title
            setTextColor(itemPalette.text)
            textSize = if (style == "apps") 11f else 13f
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

        // Important: children never consume touch. The actual tile view is the
        // single click/long-click target over the whole visual surface, including
        // the website logo. Rebind the action on every recycled adapter bind.
        tile.setTag(R.id.profile_tile_id, profile.id)
        tile.isClickable = true
        tile.isFocusable = true
        tile.isLongClickable = true
        tile.setOnClickListener { if (!reorderMode) openProfile(profile) }
        tile.setOnLongClickListener {
            if (reorderMode) {
                val payload = android.content.ClipData.newPlainText("Mila Browse profile", profile.id)
                draggingProfileId = profile.id
                dragOrderChanged = false
                val started = tile.startDragAndDrop(payload, View.DragShadowBuilder(tile), profile.id, 0)
                if (!started) draggingProfileId = null
                started
            } else {
                when (AppPrefs.string(this, "profile_long_press_action", "menu")) {
                    "open" -> { openProfile(profile); true }
                    "off" -> false
                    else -> { showProfileActions(profile, tile); true }
                }
            }
        }
        tile.contentDescription = if (reorderMode) "Drag ${profile.title} to reorder profiles" else
            "Open ${profile.title} profile. Long press for profile actions"
    }

    private fun showProfileSortMenu(anchor: View) {
        val selected = Profiles.sortMode(this)
        val choices = listOf(
            UiKit.FloatingMenuItem("Created · newest first", R.drawable.ic_history,
                action = { setProfileSortMode("newest") }, checked = selected == "newest", section = "Sort profiles"),
            UiKit.FloatingMenuItem("Created · oldest first", R.drawable.ic_history,
                action = { setProfileSortMode("oldest") }, checked = selected == "oldest", section = "Sort profiles"),
            UiKit.FloatingMenuItem("Name A–Z", R.drawable.ic_sort,
                action = { setProfileSortMode("az") }, checked = selected == "az", section = "Sort profiles"),
            UiKit.FloatingMenuItem("Name Z–A", R.drawable.ic_sort,
                action = { setProfileSortMode("za") }, checked = selected == "za", section = "Sort profiles"),
            UiKit.FloatingMenuItem("Arrange manually", R.drawable.ic_grid_view,
                action = { enterProfileReorderMode() }, checked = selected == "manual", section = "Manual order")
        )
        UiKit.showFloatingMenu(this, anchor, palette, choices, widthDp = 238, maxHeightDp = 320, heading = "Sort profiles")
    }

    private fun setProfileSortMode(mode: String) {
        Profiles.setSortMode(this, mode)
        reorderMode = false
        reorderBanner?.visibility = View.GONE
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
        Toast.makeText(this, "Long-press a profile, then drag it to reorder", Toast.LENGTH_SHORT).show()
    }

    private fun showProfileStyleMenu(anchor: View) {
        val selected = AppPrefs.string(this, "profile_view_style", "grid")
        val choices = listOf(
            UiKit.FloatingMenuItem("Grid", R.drawable.ic_grid_view,
                action = { setProfileViewStyle("grid") }, checked = selected == "grid"),
            UiKit.FloatingMenuItem("Apps", R.drawable.ic_apps,
                action = { setProfileViewStyle("apps") }, checked = selected == "apps"),
            UiKit.FloatingMenuItem("List", R.drawable.ic_view_list,
                action = { setProfileViewStyle("list") }, checked = selected == "list")
        )
        UiKit.showFloatingMenu(
            this, anchor, palette, choices,
            widthDp = 220, maxHeightDp = 230, heading = "Profile layout"
        )
    }

    private fun setProfileViewStyle(style: String) {
        if (style !in setOf("grid", "apps", "list")) return
        if (AppPrefs.string(this, "profile_view_style", "grid") == style) return
        AppPrefs.putString(this, "profile_view_style", style)
        layoutSignature = currentLayoutSignature()
        buildScreen()
    }

    private fun showContactDetails() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(8))
        }
        panel.addView(UiKit.text(this, "Contacts", 19f, palette.text, true))
        panel.addView(UiKit.text(this, "Contacts for Donations and Feedbacks", 12f, palette.muted).apply {
            setPadding(0, dp(4), 0, dp(14))
        })
        fun contactRow(iconId: Int, label: String, value: String, action: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = UiKit.rippleBackground(this@MainActivity, palette, palette.field, 15f, palette.outline)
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
            val icon = ImageView(this).apply {
                setImageResource(iconId)
                imageTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                scaleType = ImageView.ScaleType.CENTER
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(12) })
            row.addView(UiKit.text(this, label, 14f, palette.text, true),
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
        showAppDialog(AlertDialog.Builder(this).setView(panel).setPositiveButton("Close", null).create())
    }

    private fun createProfile() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(6))
        }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val symbol = ImageView(this).apply {
            setImageResource(R.drawable.ic_add)
            imageTintList = android.content.res.ColorStateList.valueOf(UiKit.onAccent(palette))
            background = UiKit.shape(palette.accent, 14f, null, context = this@MainActivity)
            setPadding(dp(9), dp(9), dp(9), dp(9))
        }
        heading.addView(symbol, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(11) })
        heading.addView(UiKit.text(this, "New profile", 17f, palette.text, true))
        panel.addView(heading, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        val input = MilaComponents.searchField(this, palette, "Profile name").apply {
            textSize = 15f
            setPadding(dp(14), dp(11), dp(14), dp(11))
        }
        panel.addView(input, LinearLayout.LayoutParams(-1, dp(48)))
        val dialog = AlertDialog.Builder(this).setView(panel)
            .setNegativeButton("Cancel", null).setPositiveButton("Create", null).create()
        dialog.setOnShowListener {
            dialog.window?.setWindowAnimations(0)
            dialog.window?.setLayout((resources.displayMetrics.widthPixels - dp(56)).coerceAtMost(dp(340)), -2)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(palette.accent)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(palette.muted)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                if (name.isEmpty()) { input.error = "Enter a profile name"; return@setOnClickListener }
                try {
                    val profile = Profiles.create(this, name)
                    dialog.dismiss()
                    renderProfiles()
                    openProfile(profile)
                } catch (_: IllegalStateException) {
                    Toast.makeText(this, "Could not create profile", Toast.LENGTH_SHORT).show()
                }
            }
        }
        dialog.show()
        UiKit.styleDialog(dialog, palette, this, 380)
    }

    private fun showProfileActions(profile: BrowserProfile, anchor: View) {
        val actions = listOf(
            UiKit.FloatingMenuItem("Open profile", R.drawable.ic_public, action = { openProfile(profile) }, section = "Session"),
            UiKit.FloatingMenuItem("Stop profile", R.drawable.ic_stop, action = { stopProfile(profile) }, section = "Session"),
            UiKit.FloatingMenuItem("Profile icon", R.drawable.ic_public, action = { ProfileIconPicker.show(this, profile) { renderProfiles() } }, section = "Profile"),
            UiKit.FloatingMenuItem("Profile colour", R.drawable.ic_color_lens, action = { chooseProfileColour(profile, anchor) }, section = "Profile"),
            UiKit.FloatingMenuItem("Customize profile", R.drawable.ic_tune, action = {
                startActivity(Intent(this, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.EXTRA_PROFILE_ID, profile.id))
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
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
        val profilePalette = Palette.from(this, profile.colorIndex)
        runCatching {
            UiKit.showFloatingMenu(this, anchor, profilePalette, actions, widthDp = 252, maxHeightDp = 500,
                heading = profile.title)
        }.onFailure {
            val labels = actions.map { it.title }.toTypedArray()
            val dialog = AlertDialog.Builder(this)
                .setTitle(profile.title + " options")
                .setItems(labels) { _, index -> actions[index].action.invoke() }
                .setNegativeButton("Close", null)
                .create()
            dialog.show()
            UiKit.styleDialog(dialog, profilePalette, this, 420)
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
        val mark = ImageView(this).apply {
            setImageResource(R.drawable.ic_edit)
            imageTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            background = UiKit.shape(palette.accentSoft, 12f, null, context = this@MainActivity)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(9), dp(9), dp(9), dp(9))
        }
        heading.addView(mark, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(11) })
        heading.addView(UiKit.text(this, "Rename profile", 17f, palette.text, true))
        panel.addView(heading)
        panel.addView(UiKit.text(this, "Profile name", 11f, palette.muted, true).apply {
            setPadding(dp(2), 0, dp(2), dp(6))
        })
        val field = MilaComponents.searchField(this, palette, "Profile name").apply {
            setText(profile.title)
            textSize = 15f
            setPadding(dp(14), dp(11), dp(14), dp(11))
            selectAll()
        }
        panel.addView(field, LinearLayout.LayoutParams(-1, dp(48)))
        val dialog = AlertDialog.Builder(this).setView(panel)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        showAppDialog(dialog)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = field.text.toString().trim()
            if (name.isBlank()) {
                field.error = "Enter a profile name"
                return@setOnClickListener
            }
            Profiles.rename(this, profile, name)
            dialog.dismiss()
            renderProfiles()
        }
        field.requestFocus()
    }

    private fun chooseProfileColour(profile: BrowserProfile, anchor: View) {
        UiKit.showColorPalette(this, anchor, Palette.from(this, profile.colorIndex), profile.colorIndex, title = "Profile accent") { index ->
            Profiles.setColor(this, profile.id, index)
            renderProfiles()
        }
    }

    private fun confirmDelete(profile: BrowserProfile) {
        val dialog = AlertDialog.Builder(this).setTitle("Delete ${profile.title}?")
            .setMessage("This permanently deletes this profile and its saved website data.")
            .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                (application as MilaApplication).deleteProfileData(profile.id) {
                    runOnUiThread {
                        Profiles.removeMetadata(this, profile.id)
                        File(File(filesDir, "ProfileWallpapers"), profile.id).deleteRecursively()
                        renderProfiles()
                    }
                }
            }.create()
        showAppDialog(dialog)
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
            overridePendingTransition(0, 0)
        } catch (error: Exception) {
            android.util.Log.e("MilaBrowse", "Could not open private browser", error)
            Toast.makeText(this, "Private browsing could not be opened", Toast.LENGTH_LONG).show()
        }
    }

    @android.annotation.SuppressLint("RequiresFeature")
    private fun openProfile(profile: BrowserProfile) {
        android.util.Log.i("MilaProfileRoute", "Profile item selected: id=${profile.id}")
        val current = Profiles.all(this).firstOrNull { it.id == profile.id }
        if (current == null) {
            Toast.makeText(this, "This profile is no longer available", Toast.LENGTH_SHORT).show()
            renderProfiles()
            return
        }

        // Resolve the backend and launch from one serialized decision after WebView
        // startup. This keeps profiles on their already-assigned data backend and avoids
        // racing the main-process WebView capability check against a new slot process.
        val app = application as MilaApplication
        android.util.Log.i("MilaProfileRoute", "Resolving initial storage backend for ${current.id}")
        app.afterWebViewStartup {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val existingSlot = runCatching { ProfileProcessSlots.existingSlot(this, current.id) }
                    .getOrElse { error ->
                        android.util.Log.e("MilaProfileRoute", "Could not read storage assignment for ${current.id}", error)
                        Toast.makeText(this, error.message ?: "Profile storage could not be checked", Toast.LENGTH_LONG).show()
                        return@runOnUiThread
                    }
                val nativeWasAssigned = ProfileProcessSlots.isNativeProfile(this, current.id)
                try {
                    val nativeAvailable = app.supportsWebViewProfiles()
                    when (val route = ProfileStorageRoutingPolicy.resolve(
                        existingSlot = existingSlot,
                        nativeWasAssigned = nativeWasAssigned,
                        nativeAvailable = nativeAvailable
                    )) {
                        ProfileStorageRoutingPolicy.Route.NamedWebViewProfile -> {
                            // Probe the exact named partition before opening it. Never fall
                            // back to a new cookie jar if this provider rejects assignment.
                            val stored = ProfileStore.getInstance().getOrCreateProfile(current.id)
                            check(stored.name == current.id) { "WebView returned a different profile" }
                            val probe = WebView(this)
                            try {
                                WebViewCompat.setProfile(probe, current.id)
                                check(WebViewCompat.getProfile(probe).name == current.id) {
                                    "WebView rejected profile assignment"
                                }
                            } finally {
                                runCatching { probe.stopLoading(); probe.destroy() }
                            }
                            if (!nativeWasAssigned) ProfileProcessSlots.markNativeProfile(this, current.id)
                            android.util.Log.i("MilaProfileRoute", "Resolved ${current.id} to named WebView profile")
                            launchProfileTask(current, nativeProfile = true, slot = null)
                        }
                        is ProfileStorageRoutingPolicy.Route.IsolatedProcess -> {
                            val slot = route.existingSlot ?: ProfileProcessSlots.slotFor(this, current.id)
                            android.util.Log.i("MilaProfileRoute", "Resolved ${current.id} to isolated slot $slot")
                            launchProfileTask(current, nativeProfile = false, slot = slot)
                        }
                    }
                } catch (error: Exception) {
                    android.util.Log.e("MilaProfileRoute", "Could not resolve route for ${current.id}", error)
                    if (ProfileStorageRoutingPolicy.mayFallbackFromUnassignedNamedProfile(nativeWasAssigned, existingSlot) &&
                        !ProfileProcessSlots.isNativeProfile(this, current.id)) {
                        // Some Android System WebView builds advertise MULTI_PROFILE but
                        // reject getOrCreateProfile/setProfile at runtime. For a profile
                        // that has never been assigned storage, a dedicated process slot
                        // is a safe first assignment. Never take this path for an existing
                        // native/slot partition: that would fork cookies and sign-ins.
                        runCatching {
                            val slot = ProfileProcessSlots.slotFor(this, current.id)
                            android.util.Log.w("MilaProfileRoute", "Named-profile probe failed; assigning unassigned profile ${current.id} to isolated slot $slot")
                            launchProfileTask(current, nativeProfile = false, slot = slot)
                        }.onFailure { fallbackError ->
                            android.util.Log.e("MilaProfileRoute", "Safe isolated fallback failed for ${current.id}", fallbackError)
                            Toast.makeText(this, fallbackError.message ?: "Could not open this profile", Toast.LENGTH_LONG).show()
                        }
                    } else {
                        Toast.makeText(
                            this,
                            error.message?.takeIf(String::isNotBlank) ?: "Could not open this profile",
                            Toast.LENGTH_LONG
                        ).show()
                    }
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
            overridePendingTransition(0, 0)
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
        val id = AppPrefs.string(this, "home_wallpaper", "")
        MilaWallpapers.find(id)?.let { wallpaper ->
            return android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(wallpaper.start.toColorInt(), wallpaper.middle.toColorInt(), wallpaper.end.toColorInt())
            )
        }
        if (!id.matches(Regex("wp_[0-9]{2}"))) return palette.background.toDrawable()
        val bitmap = runCatching {
            val decode = BitmapFactory.Options().apply { inSampleSize = 2 }
            assets.open("wallpapers/$id.webp").use { BitmapFactory.decodeStream(it, null, decode) }
        }.getOrNull() ?: return palette.background.toDrawable()
        val base = bitmap.toDrawable(resources).apply { gravity = Gravity.FILL }
        val veilColor = if (palette.isDark) Color.rgb(20, 28, 35) else Color.rgb(224, 230, 237)
        val veil = veilColor.toDrawable().apply { alpha = if (palette.isDark) 96 else 112 }
        return LayerDrawable(arrayOf(base, veil))
    }

    private fun showAppDialog(dialog: AlertDialog) {
        if (!dialog.isShowing) dialog.show()
        UiKit.styleDialog(dialog, palette, this, 440)
    }

    private fun blendProfileColor(base: Int, tint: Int, amount: Float): Int {
        val ratio = amount.coerceIn(0f, 1f)
        val inverse = 1f - ratio
        return Color.rgb(
            (Color.red(base) * inverse + Color.red(tint) * ratio).toInt(),
            (Color.green(base) * inverse + Color.green(tint) * ratio).toInt(),
            (Color.blue(base) * inverse + Color.blue(tint) * ratio).toInt()
        )
    }

    private fun dp(value: Int) = UiKit.dp(this, value)
}
