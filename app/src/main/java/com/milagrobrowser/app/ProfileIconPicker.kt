package com.milagrobrowser.app

import android.app.Activity
import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Shared profile favicon picker. Website artwork is the icon itself, not a nested tile. */
object ProfileIconPicker {
    fun show(activity: Activity, profile: BrowserProfile, onChanged: () -> Unit) {
        val palette = Palette.from(activity, profile.colorIndex)
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(activity, 12), UiKit.dp(activity, 10), UiKit.dp(activity, 12), UiKit.dp(activity, 8))
        }
        lateinit var dialog: AlertDialog
        val custom = MilaComponents.primaryAction(
            activity, palette, "Add page favicon", R.drawable.ic_add
        ) {
            ProfileFaviconDialog.show(activity, profile) {
                dialog.dismiss()
                onChanged()
            }
        }
        panel.addView(custom, LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(activity, 42)).apply {
            bottomMargin = UiKit.dp(activity, 6)
        })
        val androidIcons = MilaComponents.primaryAction(
            activity, palette, "Choose Android vector icon", R.drawable.ic_apps
        ) { showAndroidVectorPicker(activity, profile, palette, onChanged) }
        panel.addView(androidIcons, LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(activity, 42)).apply {
            bottomMargin = UiKit.dp(activity, 8)
        })
        val search = MilaComponents.searchField(activity, palette, "Search websites").apply {
            textSize = 13f
            setPadding(UiKit.dp(activity, 13), 0, UiKit.dp(activity, 13), 0)
        }
        panel.addView(search, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 42)).apply {
            bottomMargin = UiKit.dp(activity, 8)
        })
        var filtered = ProfileIconCatalog.uniqueSites
        val grid = GridView(activity).apply {
            numColumns = 4
            horizontalSpacing = UiKit.dp(activity, 5)
            verticalSpacing = UiKit.dp(activity, 5)
            columnWidth = UiKit.dp(activity, 68)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isFocusable = true
            isFocusableInTouchMode = true
        }
        dialog = AlertDialog.Builder(activity).setTitle("Choose profile favicon").setView(panel)
            .setNegativeButton("Close", null).create()
        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = filtered.size
            override fun getItem(position: Int): ProfileSite = filtered[position]
            override fun getItemId(position: Int): Long = filtered[position].key.hashCode().toLong()

            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                val site = filtered[position]
                val cell = (convertView as? LinearLayout) ?: LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(UiKit.dp(activity, 3), UiKit.dp(activity, 4), UiKit.dp(activity, 3), UiKit.dp(activity, 4))
                    addView(ImageView(activity).apply {
                        tag = "profile_favicon"
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        background = UiKit.faviconShape(activity, 48)
                        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                        clipToOutline = true
                        setPadding(0, 0, 0, 0)
                    }, LinearLayout.LayoutParams(UiKit.dp(activity, 48), UiKit.dp(activity, 48)))
                    addView(TextView(activity).apply {
                        tag = "profile_favicon_label"
                        textSize = 10f
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 22)).apply {
                        topMargin = UiKit.dp(activity, 3)
                    })
                }
                val selected = site.key == profile.icon && profile.iconUri.isNullOrBlank()
                cell.background = UiKit.rippleBackground(
                    activity, palette,
                    if (selected) palette.accentSoft else palette.surface,
                    13f, if (selected) palette.accent else palette.outline
                )
                val image = cell.findViewWithTag<ImageView>("profile_favicon")
                image.setImageDrawable(null)
                image.imageTintList = null
                image.clearColorFilter()
                image.background = UiKit.faviconShape(activity, 48)
                image.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                image.clipToOutline = true
                image.contentDescription = site.label
                cell.findViewWithTag<TextView>("profile_favicon_label")?.apply {
                    text = site.label
                    setTextColor(if (selected) palette.accent else palette.text)
                }
                cell.contentDescription = site.label
                cell.layoutParams = android.widget.AbsListView.LayoutParams(-1, UiKit.dp(activity, 78))
                val source = ProfileIconCatalog.faviconUrl(site.key)
                ProfileImageLoader.load(activity, source, image, placeholderTint = palette.accent) { loaded ->
                    if (!loaded && image.getTag(R.id.profile_image_uri) == source) {
                        image.setImageResource(R.drawable.ic_public)
                        image.imageTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                        image.scaleType = ImageView.ScaleType.CENTER_INSIDE
                        image.setPadding(UiKit.dp(activity, 11), UiKit.dp(activity, 11),
                            UiKit.dp(activity, 11), UiKit.dp(activity, 11))
                    }
                }
                return cell
            }
        }
        grid.adapter = adapter
        panel.addView(grid, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 350)))
        grid.setOnItemClickListener { _, _, index, _ ->
            Profiles.setIcon(activity, profile.id, filtered[index].key)
            dialog.dismiss()
            onChanged()
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim().orEmpty()
                filtered = if (query.isEmpty()) ProfileIconCatalog.uniqueSites else ProfileIconCatalog.uniqueSites.filter {
                    it.label.contains(query, true) || it.key.contains(query, true) || it.host.contains(query, true)
                }
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        dialog.show()
        MilaSurfaceEngine.showDialog(dialog, palette, activity, 440)
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels - UiKit.dp(activity, 30)).coerceAtMost(UiKit.dp(activity, 440)),
            UiKit.dp(activity, 500).coerceAtMost(activity.resources.displayMetrics.heightPixels - UiKit.dp(activity, 100))
        )
    }
    private fun showAndroidVectorPicker(
        activity: Activity,
        profile: BrowserProfile,
        palette: Palette,
        onChanged: () -> Unit
    ) {
        val entries = AndroidVectorCatalog.all
        var activeCategory: String? = null
        var filtered = entries
        lateinit var dialog: AlertDialog
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(activity, 10), UiKit.dp(activity, 8), UiKit.dp(activity, 10), UiKit.dp(activity, 8))
        }
        val categoryScroll = android.widget.HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val categoryRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        categoryScroll.addView(categoryRow)
        panel.addView(categoryScroll, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 42)).apply {
            bottomMargin = UiKit.dp(activity, 8)
        })
        val grid = GridView(activity).apply {
            numColumns = if (activity.resources.configuration.screenWidthDp >= 440) 6 else 5
            horizontalSpacing = UiKit.dp(activity, 3)
            verticalSpacing = UiKit.dp(activity, 3)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
        }
        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = filtered.size
            override fun getItem(position: Int): AndroidVectorCatalog.Entry = filtered[position]
            override fun getItemId(position: Int): Long = filtered[position].name.hashCode().toLong()
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                val entry = filtered[position]
                val selected = profile.icon == "vector:${entry.name}"
                val cell = (convertView as? LinearLayout) ?: LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(UiKit.dp(activity, 2), UiKit.dp(activity, 4), UiKit.dp(activity, 2), UiKit.dp(activity, 3))
                    addView(ImageView(activity).apply {
                        tag = "vector_image"
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setPadding(UiKit.dp(activity, 7), UiKit.dp(activity, 7), UiKit.dp(activity, 7), UiKit.dp(activity, 7))
                    }, LinearLayout.LayoutParams(UiKit.dp(activity, 34), UiKit.dp(activity, 34)))
                    addView(TextView(activity).apply {
                        tag = "vector_label"
                        textSize = 8.5f
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 18)))
                }
                cell.background = UiKit.rippleBackground(
                    activity, palette,
                    if (selected) palette.accentSoft else palette.surface,
                    11f, if (selected) palette.accent else palette.outline
                )
                cell.findViewWithTag<ImageView>("vector_image")?.apply {
                    setImageResource(AndroidVectorCatalog.resource(entry.name))
                    imageTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                    contentDescription = entry.name
                }
                cell.findViewWithTag<TextView>("vector_label")?.apply {
                    text = entry.name.removePrefix("ic_").replace('_', ' ')
                    setTextColor(if (selected) palette.accent else palette.text)
                }
                cell.contentDescription = entry.name.removePrefix("ic_").replace('_', ' ')
                cell.layoutParams = android.widget.AbsListView.LayoutParams(-1, UiKit.dp(activity, 58))
                return cell
            }
        }
        fun renderCategories() {
            categoryRow.removeAllViews()
            (listOf("All" to null) + AndroidVectorCatalog.categories.map { it to it }).forEach { (label, value) ->
                categoryRow.addView(MilaComponents.choiceChip(
                    activity, palette, label, activeCategory == value
                ) {
                    activeCategory = value
                    filtered = if (value == null) entries else AndroidVectorCatalog.byCategory[value].orEmpty()
                    renderCategories()
                    adapter.notifyDataSetChanged()
                }, LinearLayout.LayoutParams(-2, UiKit.dp(activity, 34)).apply {
                    rightMargin = UiKit.dp(activity, 5)
                })
            }
        }
        renderCategories()
        grid.adapter = adapter
        panel.addView(grid, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 350)))
        dialog = AlertDialog.Builder(activity).setTitle("Android vector icons").setView(panel)
            .setNegativeButton("Close", null).create()
        grid.setOnItemClickListener { _, _, position, _ ->
            val entry = filtered.getOrNull(position) ?: return@setOnItemClickListener
            Profiles.setIcon(activity, profile.id, "vector:${entry.name}")
            dialog.dismiss()
            onChanged()
        }
        MilaSurfaceEngine.showDialog(dialog, palette, activity, 460)
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels - UiKit.dp(activity, 28)).coerceAtMost(UiKit.dp(activity, 460)),
            UiKit.dp(activity, 470).coerceAtMost(activity.resources.displayMetrics.heightPixels - UiKit.dp(activity, 100))
        )
    }

}
