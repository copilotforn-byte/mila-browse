package com.milagrobrowser.app

import androidx.core.net.toUri
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Lets a profile use a page title and a fetched, cached favicon. */
object ProfileFaviconDialog {
    fun show(activity: Activity, profile: BrowserProfile, onSaved: () -> Unit) {
        val palette = Palette.from(activity)
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(activity, 18), UiKit.dp(activity, 12), UiKit.dp(activity, 18), UiKit.dp(activity, 4))
        }
        fun field(hintText: String): EditText = EditText(activity).apply {
            hint = hintText
            textSize = 14f
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            setPadding(UiKit.dp(activity, 14), UiKit.dp(activity, 11), UiKit.dp(activity, 14), UiKit.dp(activity, 11))
            background = UiKit.inputBackground(activity, palette, 14f)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.TRANSPARENT)
            isSingleLine = true
        }
        val title = field("Page title")
        val url = field("https://example.com")
        panel.addView(title, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 48)).apply { bottomMargin = UiKit.dp(activity, 9) })
        panel.addView(url, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 48)))
        val previewRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val preview = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = UiKit.faviconShape(activity, 48)
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            setPadding(0, 0, 0, 0)
            contentDescription = "Fetched page favicon"
            setImageDrawable(null)
        }
        previewRow.addView(preview, LinearLayout.LayoutParams(UiKit.dp(activity, 48), UiKit.dp(activity, 48)).apply { rightMargin = UiKit.dp(activity, 12) })
        val fetch = TextView(activity).apply {
            text = activity.getString(R.string.fetch_favicon)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(palette.accent)
            background = UiKit.shape(palette.accentSoft, 16f, null, context = activity)
            setPadding(UiKit.dp(activity, 16), UiKit.dp(activity, 11), UiKit.dp(activity, 16), UiKit.dp(activity, 11))
            UiKit.quiet(this)
        }
        previewRow.addView(fetch, LinearLayout.LayoutParams(0, UiKit.dp(activity, 42), 1f))
        panel.addView(previewRow, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 58)).apply { topMargin = UiKit.dp(activity, 10) })
        fun faviconUrl(): String? {
            var raw = url.text.toString().trim()
            if (raw.isNotBlank() && !raw.contains("://")) raw = "https://$raw"
            val parsed = runCatching { raw.toUri() }.getOrNull() ?: return null
            val host = parsed.host?.lowercase()?.removePrefix("www.")
            if (host.isNullOrBlank() || !host.contains('.') || parsed.scheme !in listOf("http", "https")) return null
            return ProfileIconCatalog.faviconUrlForHost(host)
        }
        fetch.setOnClickListener {
            val iconUrl = faviconUrl()
            if (iconUrl == null) url.error = "Enter a valid website address"
            else {
                preview.imageTintList = null
                ProfileImageLoader.load(activity, iconUrl, preview)
            }
        }
        val dialog = AlertDialog.Builder(activity).setTitle("Add page favicon").setView(panel)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        dialog.setOnShowListener {
            dialog.window?.setWindowAnimations(0)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(palette.accent)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(palette.muted)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val cleanTitle = title.text.toString().trim()
                val iconUrl = faviconUrl()
                if (cleanTitle.isBlank()) { title.error = "Enter a page title"; return@setOnClickListener }
                if (iconUrl == null) { url.error = "Enter a valid website address"; return@setOnClickListener }
                ProfileImageLoader.load(activity, iconUrl, preview)
                Profiles.setIconUri(activity, profile.id, iconUrl, cleanTitle)
                dialog.dismiss()
                onSaved()
            }
        }
        dialog.show()
        dialog.window?.setWindowAnimations(0)
    }
}
