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

class MainActivity : Activity() {
    private lateinit var grid: GridView
    private lateinit var profileSearch: EditText
    private var profileAdapter: ProfileAdapter? = null
    private lateinit var palette: Palette
    private var profileQuery = ""
    private var layoutSignature = ""
    private var dashboardBackCallback: OnBackInvokedCallback? = null

    private fun currentLayoutSignature() = listOf(
        AppPrefs.int(this, "density", 1),
        AppPrefs.int(this, "app_text_scale", 100),
        AppPrefs.string(this, "home_wallpaper", "")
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
        getSharedPreferences("mila_browse_settings", Context.MODE_PRIVATE).edit()
            .remove("profile_view_style")
            .remove("grid_columns")
            .remove("tile_size")
            .apply()
        UiKit.applyWindow(window, palette)
        // The built-in ChatGPT profile must exist even when users already have
        // additional profiles; otherwise older installs can lose its launch tile.
        runCatching { Profiles.ensureFallbackProfile(this) }
            .onFailure { android.util.Log.w("MilaBrowse", "Built-in profile unavailable at the 20-profile limit", it) }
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
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = dashboardBackground()
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    view.setPadding(dp(18), bars.top + dp(12), dp(18), bars.bottom + dp(12))
                } else {
                    @Suppress("DEPRECATION")
                    view.setPadding(dp(18), insets.systemWindowInsetTop + dp(12), dp(18), insets.systemWindowInsetBottom + dp(12))
                }
                insets
            }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val logo = UiKit.brandLogo(this, 42, 13f).apply {
            contentDescription = "Mila Browse contacts"
            isClickable = true
            isFocusable = true
            UiKit.quiet(this)
            setOnClickListener { showContactDetails() }
        }
        top.addView(logo, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(11) })
        top.addView(UiKit.text(this, "Mila Browse", 22f, palette.text, true).apply {
            isClickable = true
            isFocusable = true
            UiKit.quiet(this)
            setOnClickListener { showContactDetails() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(UiKit.iconButton(this, R.drawable.ic_incognito, palette, "Private browsing") {
            openPrivateSession()
        }.apply { layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(6) } })
        top.addView(UiKit.iconButton(this, R.drawable.ic_settings, palette, "Settings") {
            startActivity(Intent(this, SettingsActivity::class.java))
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        })
        root.addView(top)

        val addProfile = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(13), 0)
            background = UiKit.shape(palette.accent, 14f, null, context = this@MainActivity)
            val mark = ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_add)
                imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                setPadding(0, 0, 0, 0)
            }
            addView(mark, LinearLayout.LayoutParams(dp(17), dp(17)).apply { rightMargin = dp(5) })
            addView(UiKit.text(this@MainActivity, "New", 12f, Color.WHITE, true))
            UiKit.quiet(this)
            contentDescription = "Create new profile"
            setOnClickListener { createProfile() }
        }
        profileSearch = EditText(this).apply {
            isSingleLine = true
            textSize = 14f
            hint = "Find a profile"
            setText(profileQuery)
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            setPadding(dp(14), 0, dp(14), 0)
            background = UiKit.inputBackground(this@MainActivity, palette, 15f)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.TRANSPARENT)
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

        grid = GridView(this).apply {
            numColumns = GridView.AUTO_FIT
            horizontalSpacing = dp(8)
            verticalSpacing = dp(8)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            columnWidth = dp(148)
            setPadding(0, dp(8), 0, dp(8))
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isAnimationCacheEnabled = false
            layoutAnimation = null
        }
        profileAdapter = ProfileAdapter()
        grid.adapter = profileAdapter
        // GridView must receive a bounded height directly. Wrapping it in a ScrollView
        // can force measurement of every row and defeat adapter view recycling.
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        renderProfiles()
    }

    private fun renderProfiles() {
        if (!::grid.isInitialized) return
        profileAdapter?.refresh()
    }

    private inner class ProfileAdapter : BaseAdapter() {
        private var items: List<BrowserProfile> = emptyList()
        fun refresh() {
            val all = Profiles.all(this@MainActivity)
            val nextItems = if (profileQuery.isBlank()) all else all.filter { it.title.contains(profileQuery.trim(), ignoreCase = true) }
            if (nextItems == items) return
            items = nextItems
            notifyDataSetChanged()
        }
        override fun getCount(): Int = items.size
        fun itemAt(position: Int): BrowserProfile? = items.getOrNull(position)
        override fun getItem(position: Int): Any? = itemAt(position)
        override fun getItemId(position: Int): Long = items[position].id.hashCode().toLong()
        override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
            val profile = items[position]
            val tile = (convertView as? FrameLayout)?.takeIf { it.tag == "profile_tile" } ?: profileTile(profile)
            tile.layoutParams = android.widget.AbsListView.LayoutParams(-1, dp(112))
            bindProfileTile(tile, profile)
            return tile
        }
    }

    private fun profileTile(profile: BrowserProfile): FrameLayout {
        val profilePalette = Palette.from(this, profile.colorIndex)
        val frame = FrameLayout(this).apply {
            tag = "profile_tile"
            minimumHeight = dp(112)
            isClickable = true
            isFocusable = true
            setOnClickListener { openProfile(profile) }
            setOnLongClickListener {
                when (AppPrefs.string(this@MainActivity, "profile_long_press_action", "menu")) {
                    "open" -> openProfile(profile)
                    "off" -> return@setOnLongClickListener false
                    else -> showProfileActions(profile, this)
                }
                true
            }
            background = UiKit.gradientShape(
                profileTileColors(profilePalette),
                19f,
                this@MainActivity,
                profilePalette.outline
            )
            clipToOutline = true
        }
        val row = LinearLayout(this).apply {
            tag = "profile_content"
            gravity = Gravity.CENTER
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(7), dp(32), dp(7))
        }
        val icon = ImageView(this).apply {
            tag = "profile_icon"
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = UiKit.faviconShape(this@MainActivity, 58)
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            setPadding(0, 0, 0, 0)
            contentDescription = profile.title + " website icon"
            isClickable = true
            isFocusable = true
            setOnClickListener { openProfile(profile) }
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(58), dp(58)).apply { bottomMargin = dp(7) })
        row.addView(UiKit.text(this, profile.title, 14f, palette.text, true).apply {
            tag = "profile_title"
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            includeFontPadding = false
            minWidth = 0
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            isClickable = true
            isFocusable = true
            setOnClickListener { openProfile(profile) }
        }, LinearLayout.LayoutParams(-1, -2))
        row.isClickable = true
        row.isFocusable = true
        row.setOnClickListener { openProfile(profile) }
        frame.addView(row, FrameLayout.LayoutParams(-1, -1))
        UiKit.quiet(frame)
        val dots = ImageView(this).apply {
            tag = "profile_overflow"
            setImageResource(R.drawable.ic_more)
            imageTintList = android.content.res.ColorStateList.valueOf(profilePalette.accent)
            scaleType = ImageView.ScaleType.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = UiKit.shape(palette.accentSoft, 10f, palette.outline, context = this@MainActivity)
            contentDescription = "${profile.title} profile options"
            isClickable = true
            isFocusable = true
            UiKit.quiet(this)
            setOnClickListener { anchor -> showProfileActions(profile, anchor) }
        }
        frame.addView(dots, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END).apply {
            rightMargin = dp(5); topMargin = dp(5)
        })
        dots.bringToFront()
        return frame
    }

    private fun profileTileColors(profilePalette: Palette): IntArray {
        val strength = Palette.tintStrength(this)
        return intArrayOf(
            blendProfileColor(profilePalette.surface, profilePalette.accent, 0.18f + strength * 0.42f),
            blendProfileColor(profilePalette.elevated, profilePalette.secondaryAccent, 0.16f + strength * 0.40f),
            blendProfileColor(profilePalette.surface, profilePalette.accentEnd, 0.17f + strength * 0.43f)
        )
    }

    private fun bindProfileTile(tile: FrameLayout, profile: BrowserProfile) {
        val icon = tile.findViewWithTag<ImageView>("profile_icon")
        icon.layoutParams = (icon.layoutParams as? LinearLayout.LayoutParams)?.apply {
            width = dp(58)
            height = dp(58)
        } ?: icon.layoutParams
        icon.setImageDrawable(null)
        icon.imageTintList = null
        icon.clearColorFilter()
        icon.imageAlpha = 255
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        icon.setPadding(0, 0, 0, 0)
        icon.background = UiKit.faviconShape(this, 58)
        icon.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        icon.clipToOutline = true
        icon.contentDescription = profile.iconTitle?.takeIf { it.isNotBlank() } ?: "${profile.title} website icon"
        val iconSource = profile.iconUri?.takeIf { it.isNotBlank() } ?: ProfileIconCatalog.faviconUrl(profile.icon)
        ProfileImageLoader.load(this, iconSource, icon)

        val profilePalette = Palette.from(this, profile.colorIndex)
        tile.background = UiKit.gradientShape(
            profileTileColors(profilePalette),
            19f,
            this,
            profilePalette.outline
        )
        tile.findViewWithTag<TextView>("profile_title").apply {
            text = profile.title
            setOnClickListener { openProfile(profile) }
        }
        tile.findViewWithTag<ImageView>("profile_overflow").apply {
            isClickable = true
            isFocusable = true
            bringToFront()
            setOnClickListener { anchor -> showProfileActions(profile, anchor) }
        }
        tile.findViewWithTag<LinearLayout>("profile_content")?.setOnClickListener { openProfile(profile) }
        tile.isClickable = true
        tile.isFocusable = true
        tile.contentDescription = "Open ${profile.title} profile"
        tile.setOnClickListener { openProfile(profile) }
        tile.setOnLongClickListener {
            when (AppPrefs.string(this, "profile_long_press_action", "menu")) {
                "open" -> openProfile(profile)
                "off" -> return@setOnLongClickListener false
                else -> showProfileActions(profile, tile)
            }
            true
        }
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
                background = UiKit.shape(palette.field, 15f, palette.outline, context = this@MainActivity)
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
            imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            background = UiKit.accentGradient(this@MainActivity, palette, 14f)
            setPadding(dp(9), dp(9), dp(9), dp(9))
        }
        heading.addView(symbol, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(11) })
        heading.addView(UiKit.text(this, "New profile", 17f, palette.text, true))
        panel.addView(heading, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        val input = EditText(this).apply {
            hint = "Profile name"
            setSingleLine(true)
            textSize = 15f
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = UiKit.inputBackground(this@MainActivity, palette, 15f)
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
        dialog.window?.setWindowAnimations(0)
    }

    private fun showProfileActions(profile: BrowserProfile, anchor: View) {
        val actions = listOf(
            UiKit.FloatingMenuItem("Open profile", R.drawable.ic_public, action = { openProfile(profile) }),
            UiKit.FloatingMenuItem("Profile icon", R.drawable.ic_public, action = { ProfileIconPicker.show(this, profile) { renderProfiles() } }),
            UiKit.FloatingMenuItem("Profile colour", R.drawable.ic_color_lens, action = { chooseProfileColour(profile, anchor) }),
            UiKit.FloatingMenuItem("Customize profile", R.drawable.ic_tune, action = {
                startActivity(Intent(this, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.EXTRA_PROFILE_ID, profile.id))
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }),
            UiKit.FloatingMenuItem("Rename", R.drawable.ic_edit, action = { renameProfile(profile) }),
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
            }),
            UiKit.FloatingMenuItem("Delete profile", R.drawable.ic_delete, action = { confirmDelete(profile) }, destructive = true)
        )
        runCatching {
            UiKit.showFloatingMenu(this, anchor, palette, actions, widthDp = 252, maxHeightDp = 500)
        }.onFailure {
            val labels = actions.map { it.title }.toTypedArray()
            showAppDialog(
                AlertDialog.Builder(this)
                    .setTitle(profile.title + " options")
                    .setItems(labels) { _, index -> actions[index].action.invoke() }
                    .setNegativeButton("Close", null)
                    .create()
            )
        }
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
        val field = EditText(this).apply {
            setSingleLine(true)
            setText(profile.title)
            textSize = 15f
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = UiKit.inputBackground(this@MainActivity, palette, 14f)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.TRANSPARENT)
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
        dialog.setOnShowListener { dialog.window?.setWindowAnimations(0) }
        dialog.show(); dialog.window?.setWindowAnimations(0)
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
        val current = Profiles.all(this).firstOrNull { it.id == profile.id }
            ?: if (profile.id == Profiles.DEFAULT_PROFILE_ID) runCatching { Profiles.ensureFallbackProfile(this) }.getOrNull() else null
        if (current == null) {
            Toast.makeText(this, "This profile is no longer available", Toast.LENGTH_SHORT).show()
            renderProfiles()
            return
        }
        val app = application as MilaApplication
        app.afterWebViewStartup {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                try {
                    val existingSlot = ProfileProcessSlots.existingSlot(this, current.id)
                    // Choose the native backend only after obtaining this exact named profile.
                    // Feature support alone (or a failed allProfileNames query) is not proof
                    // that this provider can open the requested profile. A failed lookup/create
                    // must route to the profile's dedicated data-directory process instead.
                    val nativeProfile = if (existingSlot == null && app.supportsWebViewProfiles()) {
                        runCatching {
                            val profile = ProfileStore.getInstance().getOrCreateProfile(current.id)
                            check(profile.name == current.id) { "WebView returned a different profile" }
                            // Probe the exact operation that the browser must perform. A
                            // provider may expose ProfileStore but still reject assignment
                            // on WebView; discover that before launching a dead browser task.
                            val probe = WebView(this)
                            try {
                                WebViewCompat.setProfile(probe, current.id)
                                check(WebViewCompat.getProfile(probe).name == current.id) {
                                    "WebView rejected profile assignment"
                                }
                            } finally {
                                runCatching { probe.stopLoading(); probe.destroy() }
                            }
                            profile
                        }.onFailure { error ->
                            android.util.Log.w("MilaBrowse", "Native WebView profile unavailable for ${current.id}; using its isolated process", error)
                        }.getOrNull()
                    } else null
                    val useNative = nativeProfile != null
                    val slot = if (useNative) null else existingSlot ?: ProfileProcessSlots.slotFor(this, current.id)
                    val component = if (useNative) android.content.ComponentName(this, BrowserActivity::class.java)
                        else android.content.ComponentName(this, ProfileProcessSlots.activityClassName(slot!!))
                    val profileUri = "milabrowse://profile/${android.net.Uri.encode(current.id)}".toUri()
                    val existingTask = runCatching {
                        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).appTasks.firstOrNull { task ->
                            val base = task.taskInfo?.baseIntent ?: return@firstOrNull false
                            base.component == component && base.data == profileUri
                        }
                    }.getOrNull()
                    if (existingTask != null) {
                        val foregrounded = runCatching { existingTask.moveToFront(); true }.getOrDefault(false)
                        if (foregrounded) return@runOnUiThread
                    }
                    val intent = if (useNative) Intent(this, BrowserActivity::class.java)
                        else ProfileProcessSlots.activityIntent(this, slot!!)
                    intent.apply {
                        action = Intent.ACTION_VIEW
                        flags = Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                        data = profileUri
                        putExtra(BrowserActivity.EXTRA_PROFILE_ID, current.id)
                        putExtra(BrowserActivity.EXTRA_PROFILE_NAME, current.title)
                        if (slot != null) putExtra(ProfileProcessSlots.EXTRA_PROFILE_SLOT, slot)
                    }
                    startActivity(intent)
                    @Suppress("DEPRECATION")
                    overridePendingTransition(0, 0)
                } catch (error: Exception) {
                    android.util.Log.e("MilaBrowse", "Could not open isolated profile ${current.id}", error)
                    Toast.makeText(this, error.message?.takeIf(String::isNotBlank) ?: "Could not open this profile", Toast.LENGTH_LONG).show()
                }
            }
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
        val veil = (if (palette.isDark) Color.BLACK else Color.WHITE).toDrawable().apply { alpha = if (palette.isDark) 108 else 158 }
        return LayerDrawable(arrayOf(base, veil))
    }

    private fun showAppDialog(dialog: AlertDialog) {
        dialog.setOnShowListener {
            dialog.window?.apply {
                setWindowAnimations(0)
                setBackgroundDrawable(UiKit.shape(palette.surface, 24f, null, context = this@MainActivity))
                setLayout((resources.displayMetrics.widthPixels - dp(28)).coerceAtMost(dp(440)), -2)
            }
            listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL).forEach { which ->
                dialog.getButton(which)?.setTextColor(palette.accent)
            }
        }
        dialog.show()
        dialog.window?.setWindowAnimations(0)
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
