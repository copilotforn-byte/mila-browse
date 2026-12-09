package com.milagrobrowser.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.drawable.toDrawable

/**
 * The only entry point for native Mila surfaces: dialogs, menus, selectors,
 * multi-selects, palettes, wallpaper galleries, and anchored panels.
 * Screen activities supply data and callbacks, never their own popup geometry.
 */
internal object MilaSurfaceEngine {
    data class WallpaperChoice(val id: String, val title: String)

    data class HeaderAction(val icon: Int, val description: String, val action: () -> Unit)

    fun screenHeader(
        context: Context,
        palette: Palette,
        title: String,
        onBack: () -> Unit,
        actions: List<HeaderAction> = emptyList()
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val backSize = UiKit.touchTargetDp(context, 40)
        addView(UiKit.iconButton(context, R.drawable.ic_back, palette, "Back", 40, palette.surface, onBack),
            LinearLayout.LayoutParams(backSize, backSize).apply { rightMargin = UiKit.dp(context, 8) })
        addView(UiKit.brandLogo(context, 30), LinearLayout.LayoutParams(
            UiKit.dp(context, 30), UiKit.dp(context, 30)
        ).apply { rightMargin = UiKit.dp(context, 9) })
        val heading = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiKit.text(context, title, 18f, palette.text, true).apply {
                tag = "screen_header_title"
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        actions.forEach { item ->
            val touchSize = UiKit.touchTargetDp(context, 40)
            addView(UiKit.iconButton(context, item.icon, palette, item.description, 40, palette.surface, item.action),
                LinearLayout.LayoutParams(touchSize, touchSize).apply { leftMargin = UiKit.dp(context, 5) })
        }
        quiet(this)
    }

    fun sectionTitle(context: Context, palette: Palette, title: String): TextView =
        UiKit.text(context, title, 12.5f, palette.muted, true).apply {
            setPadding(UiKit.dp(context, 2), UiKit.dp(context, 13), UiKit.dp(context, 2), UiKit.dp(context, 6))
        }

    fun card(
        context: Context,
        palette: Palette,
        radiusDp: Float = 16f,
        horizontalPaddingDp: Int = 12,
        content: LinearLayout.() -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = surfaceBackground(context, palette, radiusDp)
        setPadding(UiKit.dp(context, horizontalPaddingDp), UiKit.dp(context, 1),
            UiKit.dp(context, horizontalPaddingDp), UiKit.dp(context, 1))
        clipToOutline = true
        content()
    }

    fun divider(context: Context, palette: Palette, insetDp: Int = 2): View = View(context).apply {
        setBackgroundColor(palette.outline)
        layoutParams = LinearLayout.LayoutParams(-1, UiKit.dp(context, 1)).apply {
            leftMargin = UiKit.dp(context, insetDp)
            rightMargin = UiKit.dp(context, insetDp)
        }
    }

    fun settingsRow(
        context: Context,
        palette: Palette,
        title: String,
        value: String = "",
        onClick: (View) -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = UiKit.dp(context, 54)
        setPadding(UiKit.dp(context, 2), UiKit.dp(context, 8), UiKit.dp(context, 2), UiKit.dp(context, 8))
        isClickable = true
        isFocusable = true
        background = rowRipple(context, palette, Color.TRANSPARENT, 12f)
        addView(UiKit.text(context, title, 14f, palette.text), LinearLayout.LayoutParams(0, -2, 1f))
        if (value.isNotBlank()) {
            addView(UiKit.text(context, value, 12f, palette.muted).apply {
                maxWidth = UiKit.dp(context, 132)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }, LinearLayout.LayoutParams(-2, -2))
        }
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_chevron_right)
            imageTintList = ColorStateList.valueOf(palette.muted)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(UiKit.dp(context, 5), UiKit.dp(context, 5), 0, UiKit.dp(context, 5))
            contentDescription = "Open $title"
        }, LinearLayout.LayoutParams(UiKit.dp(context, 20), UiKit.dp(context, 20)))
        quiet(this)
        setOnClickListener { onClick(this) }
    }

    fun switchControl(context: Context, palette: Palette, title: String,
        checked: Boolean, onChange: (Boolean) -> Unit): MilaSwitch =
        MilaSwitch(context, palette, title, checked, onChange)

    fun settingsToggleRow(
        context: Context,
        palette: Palette,
        title: String,
        checked: Boolean,
        trailingAction: HeaderAction? = null,
        onChange: (Boolean) -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = UiKit.touchTargetDp(context, 54)
        setPadding(UiKit.dp(context, 10), UiKit.dp(context, 5), UiKit.dp(context, 7), UiKit.dp(context, 5))
        background = rowRipple(context, palette, Color.TRANSPARENT, 13f)
        isClickable = true
        isFocusable = true
        val labels = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(UiKit.text(context, title, 13.5f, palette.text, true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        addView(labels, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = UiKit.dp(context, 8) })
        val row = this
        val control = switchControl(context, palette, title, checked) { value ->
            row.contentDescription = "$title, ${if (value) "on" else "off"}"
            if (android.os.Build.VERSION.SDK_INT >= 30) row.stateDescription = if (value) "On" else "Off"
            onChange(value)
        }
        addView(control, LinearLayout.LayoutParams(UiKit.touchTargetDp(context, 56), UiKit.touchTargetDp(context, 48)))
        trailingAction?.let { action ->
            addView(UiKit.iconButton(context, action.icon, palette, action.description, 36, action = action.action),
                LinearLayout.LayoutParams(UiKit.touchTargetDp(context, 40), UiKit.touchTargetDp(context, 48)).apply {
                    leftMargin = UiKit.dp(context, 2)
                })
        }
        contentDescription = "$title, ${if (checked) "on" else "off"}"
        if (android.os.Build.VERSION.SDK_INT >= 30) stateDescription = if (checked) "On" else "Off"
        setOnClickListener { control.performClick() }
        quiet(this)
    }

    fun primaryAction(context: Context, palette: Palette, title: String, icon: Int,
        onClick: () -> Unit): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        minimumHeight = UiKit.dp(context, 42)
        setPadding(UiKit.dp(context, 12), 0, UiKit.dp(context, 13), 0)
        background = rowRipple(context, palette, palette.accent, 14f)
        val foreground = UiKit.onAccent(palette)
        addView(ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(foreground)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(UiKit.dp(context, 17), UiKit.dp(context, 17)).apply {
            rightMargin = UiKit.dp(context, 5)
        })
        addView(UiKit.text(context, title, 12f, foreground, true))
        contentDescription = title
        isClickable = true
        isFocusable = true
        quiet(this)
        setOnClickListener { onClick() }
    }

    fun choiceChip(context: Context, palette: Palette, label: String, selected: Boolean,
        onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 12f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        minHeight = UiKit.touchTargetDp(context, 36)
        setPadding(UiKit.dp(context, 13), UiKit.dp(context, 6), UiKit.dp(context, 13), UiKit.dp(context, 6))
        applyChoiceChipStyle(this, context, palette, selected)
        contentDescription = "$label${if (selected) ", selected" else ""}"
        isClickable = true
        isFocusable = true
        quiet(this)
        setOnClickListener { onClick() }
    }

    fun applyChoiceChipStyle(view: TextView, context: Context, palette: Palette, selected: Boolean) {
        val fill = if (selected) palette.accentSoft else palette.surface
        val stroke = if (selected) palette.accent else palette.outline
        view.background = rowRipple(context, palette, fill, 20f, stroke)
        view.setTextColor(if (selected) palette.accent else palette.muted)
        view.contentDescription = "${view.text}${if (selected) ", selected" else ""}"
    }

    fun editorField(
        context: Context,
        palette: Palette,
        hint: String,
        value: String = "",
        multiline: Boolean = false,
        minLines: Int = 1,
        maxLines: Int = if (multiline) 6 else 1,
        monospace: Boolean = false
    ): EditText = EditText(context).apply {
        this.hint = hint
        setText(value)
        textSize = if (multiline) 13f else 14f
        setTextColor(palette.text)
        setHintTextColor(palette.muted)
        setPadding(UiKit.dp(context, 13), UiKit.dp(context, if (multiline) 10 else 8),
            UiKit.dp(context, 13), UiKit.dp(context, if (multiline) 10 else 8))
        background = inputBackground(context, palette, 14f)
        backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
        includeFontPadding = false
        this.minLines = minLines
        this.maxLines = maxLines
        if (multiline) {
            gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isVerticalScrollBarEnabled = true
            setHorizontallyScrolling(false)
        } else isSingleLine = true
        if (monospace) typeface = Typeface.MONOSPACE
        quiet(this)
    }

    fun searchField(context: Context, palette: Palette, hint: String): EditText =
        editorField(context, palette, hint).apply {
            isSingleLine = true
            setPadding(UiKit.dp(context, 14), 0, UiKit.dp(context, 14), 0)
        }

    fun emptyState(context: Context, palette: Palette, iconRes: Int, title: String, detail: String = ""): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(UiKit.dp(context, 24), UiKit.dp(context, 36), UiKit.dp(context, 24), UiKit.dp(context, 28))
            val icon = ImageView(context).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(palette.accent)
                background = shape(context, palette.accentSoft, 22f)
                setPadding(UiKit.dp(context, 16), UiKit.dp(context, 16), UiKit.dp(context, 16), UiKit.dp(context, 16))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            addView(icon, LinearLayout.LayoutParams(UiKit.dp(context, 52), UiKit.dp(context, 52)).apply {
                bottomMargin = UiKit.dp(context, 12)
            })
            addView(UiKit.text(context, title, 15f, palette.text, true).apply { gravity = Gravity.CENTER })
            quietTree(this)
        }

    fun actionButton(context: Context, palette: Palette, label: String, primary: Boolean,
        icon: Int? = null, onClick: () -> Unit): TextView = UiKit.text(context, label, 12.5f,
        if (primary) UiKit.onAccent(palette) else palette.text, true).apply {
        gravity = Gravity.CENTER
        minHeight = UiKit.touchTargetDp(context, 42)
        setPadding(UiKit.dp(context, 12), UiKit.dp(context, 8), UiKit.dp(context, 12), UiKit.dp(context, 8))
        background = rowRipple(context, palette,
            if (primary) palette.accent else palette.surface, 14f, if (primary) null else palette.outline)
        icon?.let { drawable ->
            setCompoundDrawablesWithIntrinsicBounds(drawable, 0, 0, 0)
            compoundDrawableTintList = ColorStateList.valueOf(if (primary) UiKit.onAccent(palette) else palette.accent)
            compoundDrawablePadding = UiKit.dp(context, 5)
        }
        contentDescription = label
        isClickable = true
        isFocusable = true
        quiet(this)
        setOnClickListener { onClick() }
    }

    // Primitive compatibility adapters used by the migrated popup renderers.
    private fun dp(context: Context, value: Int): Int = UiKit.dp(context, value)
    private fun shape(color: Int, radiusDp: Float, strokeColor: Int? = null, strokeDp: Int = 1, context: Context): GradientDrawable =
        roundedSurface(context, color, radiusDp, strokeColor, strokeDp)
    private fun gradientShape(colors: IntArray, radiusDp: Float, context: Context, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors.copyOf()).apply {
            cornerRadius = radiusDp * context.resources.displayMetrics.density
            if (strokeColor != null) setStroke(UiKit.dp(context, 1), strokeColor)
        }
    private fun text(context: Context, value: CharSequence, size: Float, color: Int, bold: Boolean = false): TextView =
        UiKit.text(context, value, size, color, bold)
    private fun quiet(view: View) = UiKit.quiet(view)
    private fun quietTree(view: View) = UiKit.quietTree(view)
    private fun contrastingForeground(color: Int): Int = UiKit.contrastingForeground(color)

    @Suppress("DEPRECATION")
    fun applyActivityTransition(activity: Activity) {
        if (AppPrefs.bool(activity, "app_animations_enabled", true)) {
            activity.overridePendingTransition(R.anim.mila_activity_enter, R.anim.mila_activity_exit)
        } else activity.overridePendingTransition(0, 0)
    }

    fun installWindowInsets(
        root: View,
        baseLeft: Int = 0,
        baseTop: Int = 0,
        baseRight: Int = 0,
        baseBottom: Int = 0
    ) {
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val system = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
                )
                view.setPadding(
                    baseLeft + system.left,
                    baseTop + system.top,
                    baseRight + system.right,
                    baseBottom + system.bottom
                )
            } else {
                @Suppress("DEPRECATION")
                val stableBottomInset = insets.stableInsetBottom
                // Legacy systemWindowInsetBottom may include the IME. Keep browser
                // chrome anchored to the stable navigation-bar inset on Android 9/10.
                @Suppress("DEPRECATION")
                view.setPadding(
                    baseLeft + insets.systemWindowInsetLeft,
                    baseTop + insets.systemWindowInsetTop,
                    baseRight + insets.systemWindowInsetRight,
                    baseBottom + stableBottomInset
                )
            }
            insets
        }
        root.requestApplyInsets()
    }

    fun applyWindow(window: Window, palette: Palette) {
        window.setWindowAnimations(
            if (AppPrefs.bool(window.context, "app_animations_enabled", true)) R.style.MilaWindowAnimations else 0
        )
        if (android.os.Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        window.statusBarColor = palette.background
        window.navigationBarColor = palette.background
        @Suppress("DEPRECATION")
        run {
            var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            if (!palette.isDark) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility = flags
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
    }

    fun styleDialog(
        dialog: AlertDialog,
        palette: Palette,
        context: Context = dialog.context,
        maxWidthDp: Int = 460
    ) {
        dialog.window?.apply {
            setWindowAnimations(if (AppPrefs.bool(context, "app_animations_enabled", true)) R.style.MilaWindowAnimations else 0)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.34f }
            setBackgroundDrawable(shape(context, palette.elevated, 23f, palette.outline))
            val visibleFrame = android.graphics.Rect()
            decorView.getWindowVisibleDisplayFrame(visibleFrame)
            val frameWidth = visibleFrame.width().takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
            val available = MilaPopupGeometryPolicy.availableWidth(frameWidth, UiKit.dp(context, 16), UiKit.dp(context, maxWidthDp))
            val requestedHeight = attributes.height.takeIf { it != 0 } ?: -2
            setLayout(available, requestedHeight)
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.findViewById<TextView>(android.R.id.title)?.apply {
            setTextColor(palette.text)
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        dialog.findViewById<TextView>(android.R.id.message)?.apply {
            setTextColor(palette.muted)
            textSize = 13f
        }
        listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL).forEach { which ->
            dialog.getButton(which)?.apply {
                setTextColor(if (which == AlertDialog.BUTTON_NEGATIVE) palette.muted else palette.accent)
                minHeight = UiKit.touchTargetDp(context, 44)
                isAllCaps = false
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
        }
        dialog.listView?.apply {
            setBackgroundColor(palette.elevated)
            divider = shape(context, palette.outline, 0f)
            dividerHeight = UiKit.dp(context, 1)
            selector = rowRipple(context, palette, palette.accentSoft, 10f)
            setPadding(0, UiKit.dp(context, 3), 0, UiKit.dp(context, 3))
        }
        val checkedTint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(palette.accent, palette.muted)
        )
        val switchTrackTint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(palette.accentSoft, palette.field)
        )
        fun styleControls(view: View) {
            when (view) {
                is android.widget.EditText -> {
                    view.setTextColor(palette.text)
                    view.setHintTextColor(palette.muted)
                    view.background = inputBackground(context, palette, 14f)
                    view.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
                }
                is android.widget.Switch -> {
                    view.thumbTintList = checkedTint
                    view.trackTintList = switchTrackTint
                    view.textOn = "On"
                    view.textOff = "Off"
                }
                is android.widget.CompoundButton -> view.buttonTintList = checkedTint
                is android.widget.SeekBar -> {
                    view.progressTintList = ColorStateList.valueOf(palette.accent)
                    view.progressBackgroundTintList = ColorStateList.valueOf(palette.outline)
                    view.thumbTintList = ColorStateList.valueOf(palette.accent)
                }
                is android.widget.ProgressBar -> {
                    view.progressTintList = ColorStateList.valueOf(palette.accent)
                    view.indeterminateTintList = ColorStateList.valueOf(palette.accent)
                    view.progressBackgroundTintList = ColorStateList.valueOf(palette.outline)
                }
                is android.widget.Spinner -> view.backgroundTintList = ColorStateList.valueOf(palette.outline)
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) styleControls(view.getChildAt(index))
            }
        }
        dialog.window?.decorView?.let(::styleControls)
    }

    fun showDialog(
        dialog: AlertDialog,
        palette: Palette,
        context: Context = dialog.context,
        maxWidthDp: Int = 460
    ): AlertDialog {
        if (!dialog.isShowing) dialog.show()
        styleDialog(dialog, palette, context, maxWidthDp)
        return dialog
    }

    fun showMenu(
        context: Context,
        anchor: View,
        palette: Palette,
        items: List<UiKit.FloatingMenuItem>,
        widthDp: Int = 248,
        maxHeightDp: Int = 520,
        heading: String? = null
    ): PopupWindow = createFloatingMenu(context, anchor, palette, items, widthDp, maxHeightDp, heading)

    fun showSelection(
        context: Context,
        anchor: View,
        palette: Palette,
        title: String,
        labels: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit,
        maxHeightDp: Int = 460
    ): PopupWindow? {
        if (labels.isEmpty()) return null
        val items = labels.mapIndexed { index, label ->
            UiKit.FloatingMenuItem(
                title = label,
                icon = 0,
                action = { onSelect(index) },
                checked = index == selectedIndex,
                showIcon = false
            )
        }
        return showMenu(context, anchor, palette, items, widthDp = 270,
            maxHeightDp = maxHeightDp, heading = title)
    }

    fun showMultiSelect(
        context: Context,
        anchor: View,
        palette: Palette,
        title: String,
        labels: List<String>,
        initial: BooleanArray,
        onApply: (BooleanArray) -> Unit,
        maxHeightDp: Int = 540
    ): PopupWindow? {
        if (labels.isEmpty()) return null
        val checked = BooleanArray(labels.size) { initial.getOrElse(it) { false } }
        var popup: PopupWindow? = null
        val panel = panel(context, palette, title) { popup?.dismiss() }
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val options = ArrayList<CheckBox>(labels.size)
        labels.forEachIndexed { index, label ->
            val check = CheckBox(context).apply {
                text = label
                textSize = 13f
                setTextColor(palette.text)
                buttonTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(palette.accent, palette.muted)
                )
                isChecked = checked[index]
                minHeight = UiKit.touchTargetDp(context, 46)
                setPadding(UiKit.dp(context, 10), UiKit.dp(context, 5), UiKit.dp(context, 8), UiKit.dp(context, 5))
                background = rowRipple(context, palette)
                setOnCheckedChangeListener { _, value -> checked[index] = value }
                contentDescription = label
            }
            rows.addView(check, LinearLayout.LayoutParams(-1, -2))
            options += check
        }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(rows, ViewGroup.LayoutParams(-1, -2))
        }
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 2), UiKit.dp(context, 9), UiKit.dp(context, 2), 0)
        }
        fun action(label: String, emphasized: Boolean, callback: () -> Unit): TextView = TextView(context).apply {
            text = label
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            minHeight = UiKit.touchTargetDp(context, 42)
            setTextColor(if (emphasized) UiKit.onAccent(palette) else palette.accent)
            background = rowRipple(context, palette, if (emphasized) palette.accent else palette.accentSoft, 12f)
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 5), UiKit.dp(context, 7), UiKit.dp(context, 5))
            UiKit.quiet(this)
            setOnClickListener { callback() }
        }
        val all = action("All", false) {
            checked.fill(true)
            options.forEach { it.isChecked = true }
        }
        val none = action("None", false) {
            checked.fill(false)
            options.forEach { it.isChecked = false }
        }
        val cancel = action("Cancel", false) { popup?.dismiss() }
        val apply = action("Apply", true) {
            popup?.dismiss()
            onApply(checked.copyOf())
        }
        listOf(all, none, cancel, apply).forEachIndexed { index, view ->
            actions.addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (index < 3) rightMargin = UiKit.dp(context, 5)
            })
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, UiKit.dp(context, 380).coerceAtMost(
            context.resources.displayMetrics.heightPixels - UiKit.dp(context, 210)
        ).coerceAtLeast(UiKit.dp(context, 150))))
        panel.addView(actions, LinearLayout.LayoutParams(-1, -2))
        popup = showPanel(context, anchor, panel, widthDp = 320, maxHeightDp = maxHeightDp)
        return popup
    }

    fun showWallpaperPicker(
        context: Context,
        anchor: View,
        palette: Palette,
        title: String,
        choices: List<WallpaperChoice>,
        selectedId: String,
        loadThumbnail: (String) -> Bitmap?,
        onChoose: (String) -> Unit,
        uploadLabel: String? = null,
        onUpload: (() -> Unit)? = null,
        maxHeightDp: Int = 540
    ): PopupWindow? {
        if (choices.isEmpty()) return null
        var popup: PopupWindow? = null
        val content = panel(context, palette, title) { popup?.dismiss() }
        if (uploadLabel != null && onUpload != null) {
            val upload = TextView(context).apply {
                text = uploadLabel
                textSize = 13f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(palette.accent)
                background = roundedSurface(context, palette.accentSoft, 14f)
                minHeight = UiKit.touchTargetDp(context, 46)
                setPadding(UiKit.dp(context, 14), UiKit.dp(context, 8), UiKit.dp(context, 14), UiKit.dp(context, 8))
                UiKit.quiet(this)
                setOnClickListener {
                    popup?.dismiss()
                    onUpload()
                }
            }
            content.addView(upload, LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = UiKit.dp(context, 10)
                rightMargin = UiKit.dp(context, 10)
                topMargin = UiKit.dp(context, 8)
                bottomMargin = UiKit.dp(context, 5)
            })
        }
        val grid = GridView(context).apply {
            numColumns = 3
            horizontalSpacing = UiKit.dp(context, 8)
            verticalSpacing = UiKit.dp(context, 8)
            columnWidth = UiKit.dp(context, 96)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10))
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            selector = ColorDrawable(Color.TRANSPARENT)
        }
        grid.adapter = object : BaseAdapter() {
            override fun getCount(): Int = choices.size
            override fun getItem(position: Int): WallpaperChoice = choices[position]
            override fun getItemId(position: Int): Long = choices[position].id.hashCode().toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val choice = choices[position]
                val frame = (convertView as? FrameLayout) ?: FrameLayout(context).apply {
                    background = roundedSurface(context, palette.elevated, 14f, palette.outline)
                    clipToOutline = true
                    addView(ImageView(context).apply {
                        tag = "mila_wallpaper_preview"
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }, FrameLayout.LayoutParams(-1, -1))
                    addView(View(context).apply {
                        tag = "mila_wallpaper_shade"
                        setBackgroundColor(0x55000000)
                    }, FrameLayout.LayoutParams(-1, -1))
                    addView(TextView(context).apply {
                        tag = "mila_wallpaper_label"
                        setTextColor(Color.WHITE)
                        textSize = 10.5f
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                        setPadding(UiKit.dp(context, 4), 0, UiKit.dp(context, 4), UiKit.dp(context, 8))
                        maxLines = 2
                        includeFontPadding = false
                    }, FrameLayout.LayoutParams(-1, -1))
                }
                frame.layoutParams = android.widget.AbsListView.LayoutParams(-1, UiKit.dp(context, 126))
                val image = frame.findViewWithTag<ImageView>("mila_wallpaper_preview")
                val gradient = MilaWallpapers.find(choice.id)
                when {
                    gradient != null -> {
                        image.setImageDrawable(null)
                        image.background = GradientDrawable(
                            GradientDrawable.Orientation.TL_BR,
                            intArrayOf(Color.parseColor(gradient.start), Color.parseColor(gradient.middle), Color.parseColor(gradient.end))
                        )
                    }
                    choice.id.isBlank() || choice.id == "plain" -> {
                        image.setImageDrawable(null)
                        image.setBackgroundColor(palette.field)
                    }
                    else -> {
                        image.background = null
                        val bitmap = loadThumbnail(choice.id)
                        if (bitmap != null && !bitmap.isRecycled) image.setImageBitmap(bitmap)
                        else {
                            image.setImageDrawable(null)
                            image.setBackgroundColor(palette.field)
                        }
                    }
                }
                val selected = choice.id == selectedId
                frame.findViewWithTag<TextView>("mila_wallpaper_label").text =
                    if (selected) "✓  ${choice.title}" else choice.title
                frame.foreground = if (selected) roundedSurface(context, Color.TRANSPARENT, 14f, palette.accent, 2) else null
                frame.contentDescription = "${choice.title}${if (selected) ", selected" else ""}"
                frame.setOnClickListener {
                    popup?.dismiss()
                    onChoose(choice.id)
                }
                return frame
            }
        }
        content.addView(grid, LinearLayout.LayoutParams(-1, UiKit.dp(context, 350)))
        popup = showPanel(context, anchor, content, widthDp = 348, maxHeightDp = maxHeightDp)
        return popup
    }

    fun showPalette(
        context: Context,
        anchor: View,
        palette: Palette,
        selectedIndex: Int,
        title: String = "Accent colour",
        onSelect: (Int) -> Unit
    ): PopupWindow = createColorPalette(context, anchor, palette, selectedIndex, title, onSelect)

    fun showPanel(
        context: Context,
        anchor: View,
        panel: View,
        widthDp: Int,
        maxHeightDp: Int = 540
    ): PopupWindow = createAnchoredPanel(context, anchor, panel, widthDp, maxHeightDp)

    fun shape(
        context: Context,
        color: Int,
        radiusDp: Float,
        strokeColor: Int? = null,
        strokeWidthDp: Int = 1
    ): GradientDrawable = roundedSurface(context, color, radiusDp, strokeColor, strokeWidthDp)

    fun gradientShape(context: Context, colors: IntArray, radiusDp: Float, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors.copyOf()).apply {
            cornerRadius = radiusDp * context.resources.displayMetrics.density
            if (strokeColor != null) setStroke(UiKit.dp(context, 1), strokeColor)
        }

    fun inputBackground(context: Context, palette: Palette, radiusDp: Float = 14f): GradientDrawable =
        roundedSurface(context, palette.field, radiusDp)

    fun createColorPalette(
        context: Context,
        anchor: View,
        palette: Palette,
        selectedIndex: Int,
        title: String = "Profile colour",
        onSelect: (Int) -> Unit
    ): PopupWindow {
        val margin = dp(context, 12)
        val visibleFrame = android.graphics.Rect()
        anchor.getWindowVisibleDisplayFrame(visibleFrame)
        if (visibleFrame.width() <= 0 || visibleFrame.height() <= 0) {
            visibleFrame.set(0, 0, context.resources.displayMetrics.widthPixels, context.resources.displayMetrics.heightPixels)
        }
        val width = MilaPopupGeometryPolicy.availableWidth(visibleFrame.width(), margin, dp(context, 304))
        val columns = when {
            width >= dp(context, 286) -> 5
            width >= dp(context, 240) -> 4
            width >= dp(context, 170) -> 3
            else -> 2
        }
        val cellWidth = ((width - dp(context, 20)) / columns).coerceAtLeast(dp(context, 30))
        val swatchSize = (cellWidth - dp(context, 18)).coerceIn(dp(context, 22), dp(context, 30))
        val rows = (Palette.ACCENT_NAMES.size + columns - 1) / columns
        val grid = GridLayout(context).apply {
            columnCount = columns
            rowCount = rows
            alignmentMode = GridLayout.ALIGN_BOUNDS
            useDefaultMargins = false
        }
        lateinit var popup: PopupWindow
        Palette.ACCENT_NAMES.indices.forEach { index ->
            val name = Palette.ACCENT_NAMES[index]
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                contentDescription = "$name${if (index == selectedIndex) ", selected" else ""}"
                setPadding(dp(context, 1), dp(context, 2), dp(context, 1), dp(context, 2))
            }
            val swatchPalette = Palette.from(context, index)
            val swatch = FrameLayout(context).apply {
                background = gradientShape(
                    intArrayOf(swatchPalette.accent, swatchPalette.secondaryAccent, swatchPalette.accentEnd),
                    10f,
                    context,
                    if (index == selectedIndex) contrastingForeground(swatchPalette.accent) else null
                )
                clipToOutline = true
            }
            if (index == selectedIndex) {
                swatch.addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_check)
                    imageTintList = ColorStateList.valueOf(contrastingForeground(swatchPalette.accent))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, FrameLayout.LayoutParams(dp(context, 10), dp(context, 10), Gravity.TOP or Gravity.END))
            }
            cell.addView(swatch, LinearLayout.LayoutParams(swatchSize, swatchSize).apply {
                bottomMargin = dp(context, 3)
            })
            cell.addView(text(context, name, 9f, palette.text, index == selectedIndex).apply {
                maxLines = 2
                minLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
                includeFontPadding = false
            }, LinearLayout.LayoutParams(cellWidth, dp(context, 25)))
            cell.setOnClickListener {
                popup.dismiss()
                onSelect(index)
            }
            grid.addView(cell, GridLayout.LayoutParams(
                GridLayout.spec(index / columns), GridLayout.spec(index % columns, 1f)
            ).apply {
                this.width = 0
                height = dp(context, 58)
                setMargins(dp(context, 1), dp(context, 1), dp(context, 1), dp(context, 1))
            })
        }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(grid, ViewGroup.LayoutParams(-1, -2))
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 10), dp(context, 9), dp(context, 10), dp(context, 9))
            background = shape(palette.elevated, 20f, palette.outline, context = context)
            clipToOutline = true
            addView(text(context, title, 13f, palette.text, true).apply {
                setPadding(dp(context, 2), 0, dp(context, 2), dp(context, 6))
            }, LinearLayout.LayoutParams(-1, -2))
            addView(scroll, LinearLayout.LayoutParams(-1, -2))
        }
        val maximumPanelHeight = MilaPopupGeometryPolicy.availableHeight(
            visibleFrame.height(), margin, dp(context, 430)
        )
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maximumPanelHeight, View.MeasureSpec.AT_MOST)
        )
        popup = PopupWindow(panel, width, panel.measuredHeight.coerceAtMost(maximumPanelHeight).coerceAtLeast(1), true).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            isOutsideTouchable = true
            isClippingEnabled = true
            elevation = dp(context, 14).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            animationStyle = if (AppPrefs.bool(context, "app_animations_enabled", true)) R.style.MilaPopupAnimations else 0
        }
        val anchorLocation = IntArray(2)
        anchor.getLocationOnScreen(anchorLocation)
        val bounds = MilaPopupGeometryPolicy.place(
            visibleFrame.left, visibleFrame.top, visibleFrame.right, visibleFrame.bottom,
            width, panel.measuredHeight, anchorLocation[0], anchorLocation[1], anchor.width,
            anchor.height, margin, dp(context, 6)
        )
        val rootPosition = IntArray(2)
        anchor.rootView.getLocationOnScreen(rootPosition)
        popup.showAtLocation(anchor.rootView, Gravity.TOP or Gravity.START,
            bounds.left - rootPosition[0], bounds.top - rootPosition[1])
        return popup
    }

    fun createAnchoredPanel(
        context: Context,
        anchor: View,
        panel: View,
        widthDp: Int,
        maxHeightDp: Int = 540
    ): PopupWindow {
        val margin = dp(context, 12)
        val visibleFrame = android.graphics.Rect()
        anchor.getWindowVisibleDisplayFrame(visibleFrame)
        if (visibleFrame.width() <= 0 || visibleFrame.height() <= 0) {
            visibleFrame.set(0, 0, context.resources.displayMetrics.widthPixels,
                context.resources.displayMetrics.heightPixels)
        }
        val width = MilaPopupGeometryPolicy.availableWidth(visibleFrame.width(), margin, dp(context, widthDp))
        val maxHeight = MilaPopupGeometryPolicy.availableHeight(visibleFrame.height(), margin, dp(context, maxHeightDp))
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST)
        )
        val height = panel.measuredHeight.coerceAtMost(maxHeight).coerceAtLeast(dp(context, 120))
        val popup = PopupWindow(panel, width, height, true).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            isOutsideTouchable = true
            isClippingEnabled = true
            elevation = dp(context, 16).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            animationStyle = if (AppPrefs.bool(context, "app_animations_enabled", true)) R.style.MilaPopupAnimations else 0
        }
        if (!anchor.isAttachedToWindow) {
            popup.showAtLocation(anchor.rootView, Gravity.CENTER, 0, 0)
            return popup
        }
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        val bounds = MilaPopupGeometryPolicy.place(
            visibleFrame.left, visibleFrame.top, visibleFrame.right, visibleFrame.bottom,
            width, height, location[0], location[1], anchor.width, anchor.height, margin, dp(context, 6)
        )
        val rootLocation = IntArray(2)
        anchor.rootView.getLocationOnScreen(rootLocation)
        popup.showAtLocation(anchor.rootView, Gravity.TOP or Gravity.START,
            bounds.left - rootLocation[0], bounds.top - rootLocation[1])
        return popup
    }

    fun createFloatingMenu(
        context: Context,
        anchor: View,
        palette: Palette,
        items: List<UiKit.FloatingMenuItem>,
        widthDp: Int = 248,
        maxHeightDp: Int = 520,
        heading: String? = null
    ): PopupWindow {
        val margin = dp(context, 12)
        val screenWidth = context.resources.displayMetrics.widthPixels
        val visibleFrame = android.graphics.Rect()
        anchor.getWindowVisibleDisplayFrame(visibleFrame)
        if (visibleFrame.width() <= 0 || visibleFrame.height() <= 0) {
            visibleFrame.set(0, 0, screenWidth, context.resources.displayMetrics.heightPixels)
        }
        val widthPx = MilaPopupGeometryPolicy.availableWidth(
            visibleFrame.width(), margin, dp(context, widthDp.coerceIn(150, 320))
        )
        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 7), dp(context, 6), dp(context, 7), dp(context, 7))
            background = shape(palette.elevated, 21f, palette.outline, context = context)
            clipToOutline = true
        }
        var headingHeight = 0
        if (!heading.isNullOrBlank()) {
            val title = TextView(context).apply {
                text = heading
                textSize = 14f
                setTextColor(palette.text)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                includeFontPadding = false
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 11), dp(context, 7), dp(context, 11), dp(context, 9))
            }
            outer.addView(title, LinearLayout.LayoutParams(-1, dp(context, 36)))
            headingHeight = dp(context, 36)
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val popupHolder = arrayOfNulls<PopupWindow>(1)
        var previousSection: String? = null
        items.forEachIndexed { index, item ->
            val section = item.section?.takeIf(String::isNotBlank)
            if (index > 0 && section != previousSection) {
                list.addView(View(context).apply { setBackgroundColor(palette.outline) },
                    LinearLayout.LayoutParams(-1, dp(context, 1)).apply {
                        topMargin = dp(context, 5)
                        bottomMargin = dp(context, 5)
                        leftMargin = dp(context, 11)
                        rightMargin = dp(context, 11)
                    })
            }
            if (section != null && section != previousSection) {
                list.addView(TextView(context).apply {
                    text = section.uppercase(java.util.Locale.ROOT)
                    textSize = 9.5f
                    letterSpacing = 0.08f
                    setTextColor(palette.muted)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    includeFontPadding = false
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 12), dp(context, 7), dp(context, 8), dp(context, 3))
                }, LinearLayout.LayoutParams(-1, dp(context, 25)))
            }
            previousSection = section
            val tint = when {
                item.destructive -> palette.danger
                item.checked -> palette.accent
                else -> palette.text
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(context, 52)
                setPadding(dp(context, 10), dp(context, 5), dp(context, 10), dp(context, 5))
                background = RippleDrawable(
                    ColorStateList.valueOf(palette.accentSoft),
                    Color.TRANSPARENT.toDrawable(),
                    shape(Color.WHITE, 13f, null, context = context)
                )
                isClickable = true
                isFocusable = true
                contentDescription = item.title
            }
            if (item.showIcon) {
                val iconTile = FrameLayout(context).apply {
                    background = shape(
                        if (item.checked) palette.accentSoft else palette.field,
                        10f, null, context = context
                    )
                    addView(ImageView(context).apply {
                        setImageResource(item.icon)
                        imageTintList = ColorStateList.valueOf(if (item.destructive) palette.danger else if (item.checked) palette.accent else palette.muted)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }, FrameLayout.LayoutParams(dp(context, 18), dp(context, 18), Gravity.CENTER))
                }
                row.addView(iconTile, LinearLayout.LayoutParams(dp(context, 32), dp(context, 32)).apply {
                    rightMargin = dp(context, 10)
                })
            }
            val label = TextView(context).apply {
                text = item.title
                textSize = 13.5f
                setTextColor(tint)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
            }
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            if (item.checked) {
                row.addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_check)
                    imageTintList = ColorStateList.valueOf(palette.accent)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)).apply {
                    leftMargin = dp(context, 8)
                })
            }
            list.addView(row, LinearLayout.LayoutParams(-1, dp(context, 52)))
            row.setOnClickListener {
                popupHolder[0]?.dismiss()
                item.action.invoke()
            }
        }
        val scroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(list, ViewGroup.LayoutParams(widthPx - dp(context, 14), -2))
        }
        list.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx - dp(context, 14), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val fullHeight = list.measuredHeight + headingHeight + dp(context, 13)
        val maxScreenHeight = MilaPopupGeometryPolicy.availableHeight(
            visibleFrame.height(), margin, dp(context, maxHeightDp)
        )
        val maximumHeight = maxScreenHeight
        val desiredHeight = fullHeight.coerceAtMost(maximumHeight)
        val scrollHeight = (desiredHeight - headingHeight - dp(context, 13)).coerceAtLeast(1)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, scrollHeight))
        outer.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(desiredHeight, View.MeasureSpec.AT_MOST)
        )
        val popupHeight = outer.measuredHeight.coerceAtMost(maxScreenHeight).coerceAtLeast(1)
        val popup = PopupWindow(outer, widthPx, popupHeight, true).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            isOutsideTouchable = true
            isClippingEnabled = true
            elevation = dp(context, 14).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            animationStyle = if (AppPrefs.bool(context, "app_animations_enabled", true)) R.style.MilaPopupAnimations else 0
        }
        popupHolder[0] = popup
        if (!anchor.isAttachedToWindow) {
            popup.showAtLocation(anchor.rootView, Gravity.CENTER, 0, 0)
            return popup
        }
        val anchorLocation = IntArray(2)
        anchor.getLocationOnScreen(anchorLocation)
        val bounds = MilaPopupGeometryPolicy.place(
            visibleFrame.left, visibleFrame.top, visibleFrame.right, visibleFrame.bottom,
            widthPx, popupHeight, anchorLocation[0], anchorLocation[1], anchor.width, anchor.height,
            margin, dp(context, 6)
        )
        val rootPosition = IntArray(2)
        anchor.rootView.getLocationOnScreen(rootPosition)
        popup.showAtLocation(anchor.rootView, Gravity.TOP or Gravity.START,
            bounds.left - rootPosition[0], bounds.top - rootPosition[1])
        return popup
    }

    fun showInputSuggestions(context: Context, anchor: View, panel: View): PopupWindow {
        UiKit.quietTree(panel)
        val popup = PopupWindow(panel, anchor.width.coerceAtLeast(UiKit.dp(context, 220)), -2, false).apply {
            isOutsideTouchable = true
            isFocusable = false
            setBackgroundDrawable(UiKit.shape(Color.TRANSPARENT, 17f, context = context))
            elevation = UiKit.dp(context, 8).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            animationStyle = 0
        }
        popup.showAsDropDown(anchor, 0, UiKit.dp(context, 4))
        return popup
    }

    fun surfaceBackground(context: Context, palette: Palette, radiusDp: Float = 16f): GradientDrawable =
        roundedSurface(context, palette.surface, radiusDp)

    fun selectedBackground(context: Context, palette: Palette, radiusDp: Float = 14f): GradientDrawable =
        roundedSurface(context, palette.accentSoft, radiusDp)

    fun popupBackground(context: Context, palette: Palette): GradientDrawable =
        roundedSurface(context, palette.elevated, 21f, palette.outline)

    fun rowRipple(context: Context, palette: Palette, fill: Int = Color.TRANSPARENT, radiusDp: Float = 12f, strokeColor: Int? = null): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(palette.accentSoft),
            roundedSurface(context, fill, radiusDp, strokeColor),
            roundedSurface(context, Color.WHITE, radiusDp)
        )

    private fun panel(context: Context, palette: Palette, title: String, close: () -> Unit): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 10))
        background = popupBackground(context, palette)
        clipToOutline = true
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 8), UiKit.dp(context, 2), UiKit.dp(context, 2), UiKit.dp(context, 5))
            addView(UiKit.text(context, title, 14f, palette.text, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(UiKit.iconButton(context, R.drawable.ic_close, palette, "Close", 34, action = close))
        }, LinearLayout.LayoutParams(-1, UiKit.dp(context, 40)))
    }

    private fun roundedSurface(
        context: Context,
        color: Int,
        radiusDp: Float,
        stroke: Int? = null,
        strokeWidthDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * context.resources.displayMetrics.density
        if (stroke != null) setStroke(UiKit.dp(context, strokeWidthDp), stroke)
    }
}
