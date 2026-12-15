package com.milagrobrowser.app

import androidx.core.net.toUri
import android.app.Activity
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout

/** Lets a profile use a page title and a fetched, cached favicon. */
object ProfileFaviconDialog {
    fun show(activity: Activity, profile: BrowserProfile, onSaved: () -> Unit) {
        val palette = Palette.from(activity, profile.colorIndex)
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(activity, 18), UiKit.dp(activity, 12), UiKit.dp(activity, 18), UiKit.dp(activity, 4))
        }
        fun field(hintText: String): EditText = MilaComponents.editorField(
            activity, palette, hintText
        ).apply { setPadding(UiKit.dp(activity, 14), UiKit.dp(activity, 11), UiKit.dp(activity, 14), UiKit.dp(activity, 11)) }
        val title = field("Page title")
        val url = field("https://example.com")
        panel.addView(title, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 48)).apply { bottomMargin = UiKit.dp(activity, 9) })
        panel.addView(url, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 48)))
        val previewRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val preview = ImageView(activity).apply {
            UiKit.configureFavicon(this, 48)
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            setPadding(0, 0, 0, 0)
            contentDescription = "Fetched page favicon"
            setImageDrawable(null)
        }
        previewRow.addView(preview, LinearLayout.LayoutParams(UiKit.dp(activity, 48), UiKit.dp(activity, 48)).apply { rightMargin = UiKit.dp(activity, 12) })
        fun faviconUrl(): String? {
            var raw = url.text.toString().trim()
            if (raw.isNotBlank() && !raw.contains("://")) raw = "https://$raw"
            val parsed = runCatching { raw.toUri() }.getOrNull() ?: return null
            val host = parsed.host?.lowercase()?.removePrefix("www.")
            if (host.isNullOrBlank() || !host.contains('.') || parsed.scheme !in listOf("http", "https")) return null
            return ProfileIconCatalog.faviconUrlForHost(host)
        }
        val fetch = MilaComponents.actionButton(
            activity, palette, activity.getString(R.string.fetch_favicon), primary = false,
            icon = R.drawable.ic_refresh
        ) {
            val iconUrl = faviconUrl()
            if (iconUrl == null) url.error = "Enter a valid website address"
            else {
                preview.imageTintList = null
                UiKit.bindSystemGlyph(
                    preview, R.drawable.ic_public, palette, MilaIconRole.APP_ARTWORK,
                    palette.material3Colors.onSurfaceVariant, "Website icon preview"
                )
                ProfileImageLoader.load(activity, iconUrl, preview, placeholderTint = palette.material3Colors.primary) { loaded ->
                    if (loaded) preview.imageTintList = null
                }
            }
        }
        previewRow.addView(fetch, LinearLayout.LayoutParams(0, UiKit.touchTargetDp(activity, 42), 1f))
        panel.addView(previewRow, LinearLayout.LayoutParams(-1, UiKit.dp(activity, 58)).apply { topMargin = UiKit.dp(activity, 10) })
        MilaSurfaceEngine.showMilaDialog(activity, palette, "Add page favicon", panel, listOf(
            MilaDialogAction("Cancel"),
            MilaDialogAction("Save", primary = true, dismissOnClick = false) { dialog ->
                val cleanTitle = title.text.toString().trim()
                val iconUrl = faviconUrl()
                if (cleanTitle.isBlank()) { title.error = "Enter a page title"; return@MilaDialogAction }
                if (iconUrl == null) { url.error = "Enter a valid website address"; return@MilaDialogAction }
                ProfileImageLoader.load(activity, iconUrl, preview, placeholderTint = palette.material3Colors.primary) { loaded ->
                    if (!loaded) UiKit.bindSystemGlyph(
                        preview, R.drawable.ic_public, palette, MilaIconRole.APP_ARTWORK,
                        palette.material3Colors.onSurfaceVariant, "Website icon unavailable"
                    )
                }
                Profiles.setIconUri(activity, profile.id, iconUrl, cleanTitle)
                dialog.dismiss()
                onSaved()
            }
        ), maxWidthDp = 440)
    }
}
