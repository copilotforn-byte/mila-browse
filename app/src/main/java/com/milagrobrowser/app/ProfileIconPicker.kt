package com.milagrobrowser.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.BaseAdapter
import android.widget.EditText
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
        val custom = TextView(activity).apply {
            text = activity.getString(R.string.add_page_title_and_fetch_favicon)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(palette.accent)
            background = UiKit.shape(palette.accentSoft, 16f, null, context = activity)
            setPadding(UiKit.dp(activity, 14), UiKit.dp(activity, 10), UiKit.dp(activity, 14), UiKit.dp(activity, 10))
            UiKit.quiet(this)
        }
        panel.addView(custom, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 42)).apply {
            bottomMargin = UiKit.dp(activity, 8)
        })
        val search = EditText(activity).apply {
            hint = "Search websites"
            isSingleLine = true
            textSize = 13f
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            setPadding(UiKit.dp(activity, 13), 0, UiKit.dp(activity, 13), 0)
            background = UiKit.inputBackground(activity, palette, 13f)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.TRANSPARENT)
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
        val dialog = AlertDialog.Builder(activity).setTitle("Choose profile favicon").setView(panel)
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
                    setTextColor(if (site.key == profile.icon && profile.iconUri.isNullOrBlank()) palette.accent else palette.text)
                }
                cell.contentDescription = site.label
                cell.layoutParams = android.widget.AbsListView.LayoutParams(-1, UiKit.dp(activity, 78))
                ProfileImageLoader.load(activity, ProfileIconCatalog.faviconUrl(site.key), image)
                return cell
            }
        }
        grid.adapter = adapter
        panel.addView(grid, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 350)))
        custom.setOnClickListener {
            ProfileFaviconDialog.show(activity, profile) {
                dialog.dismiss()
                onChanged()
            }
        }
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
        dialog.setOnShowListener { dialog.window?.setWindowAnimations(0) }
        dialog.show()
        dialog.window?.apply {
            setWindowAnimations(0)
            setBackgroundDrawable(UiKit.shape(palette.surface, 22f, null, context = activity))
            setLayout((activity.resources.displayMetrics.widthPixels - UiKit.dp(activity, 30)).coerceAtMost(UiKit.dp(activity, 440)), UiKit.dp(activity, 500).coerceAtMost(activity.resources.displayMetrics.heightPixels - UiKit.dp(activity, 100)))
        }
    }
}
