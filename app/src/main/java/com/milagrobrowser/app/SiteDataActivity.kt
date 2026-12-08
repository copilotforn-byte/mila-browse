package com.milagrobrowser.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.WebStorage
import androidx.core.net.toUri
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.ProfileStore
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature
import java.util.Locale

/** Lists and clears site-owned cookies/cache/storage inside exactly one profile partition. */
open class SiteDataActivity : Activity() {
    companion object {
        const val EXTRA_PROFILE_ID = "site_data_profile_id"
    }

    private data class OriginEntry(val origin: String, val usage: Long, val quota: Long)

    private lateinit var profileId: String
    private lateinit var palette: Palette
    private lateinit var content: LinearLayout
    private var webStorage: WebStorage? = null
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        profileId = intent.getStringExtra(EXTRA_PROFILE_ID).orEmpty()
        if (profileId.isBlank() || Profiles.all(this).none { it.id == profileId }) {
            finish()
            return
        }
        val accent = Profiles.all(this).firstOrNull { it.id == profileId }?.colorIndex
        setTheme(if (Palette.isDarkMode(this)) R.style.AppTheme_Internal_Dark else R.style.AppTheme_Internal_Light)
        UiKit.applyAccentTheme(this, accent)
        super.onCreate(savedInstanceState)
        window.setWindowAnimations(0)
        palette = Palette.from(this, accent)
        UiKit.applyWindow(window, palette)
        buildScreen()
        (application as MilaApplication).afterWebViewStartup {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) connectStorage()
            }
        }
    }

    private fun connectStorage() {
        runCatching {
            val storage = when {
                ProfileProcessSlots.isNativeProfile(this, profileId) -> {
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                        ProfileStore.getInstance().getOrCreateProfile(profileId).webStorage
                    } else {
                        error("This WebView provider cannot access named profile storage.")
                    }
                }
                else -> {
                    val slot = ProfileProcessSlots.existingSlot(this, profileId)
                        ?: error("This profile has not opened its isolated browser storage yet.")
                    check(ProfileProcessSlots.currentProcessSlot() == slot) {
                        "The site-data screen is not running in this profile's isolated process."
                    }
                    WebStorage.getInstance()
                }
            }
            webStorage = storage
            loadOrigins()
        }.onFailure { error ->
            content.removeAllViews()
            content.addView(UiKit.text(this, error.message ?: "This profile's site data is not available in this process.", 13f, palette.muted).apply {
                gravity = Gravity.CENTER
                setPadding(UiKit.dp(this@SiteDataActivity, 24), UiKit.dp(this@SiteDataActivity, 36),
                    UiKit.dp(this@SiteDataActivity, 24), UiKit.dp(this@SiteDataActivity, 12))
            })
        }
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(this@SiteDataActivity, 16), UiKit.dp(this@SiteDataActivity, 8),
                UiKit.dp(this@SiteDataActivity, 16), UiKit.dp(this@SiteDataActivity, 8))
            setBackgroundColor(palette.background)
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(UiKit.iconButton(this, R.drawable.ic_back, palette, "Back", 40) { finish() })
        header.addView(UiKit.text(this, "Site data", 20f, palette.text, true),
            LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = UiKit.dp(this@SiteDataActivity, 8) })
        header.addView(UiKit.iconButton(this, R.drawable.ic_add, palette, "Clear data for a website", 40) { promptSite() })
        header.addView(UiKit.iconButton(this, R.drawable.ic_refresh, palette, "Refresh site list", 40) { loadOrigins() })
        root.addView(header)
        root.addView(UiKit.text(this, "Stored by websites in this profile", 12f, palette.muted).apply {
            setPadding(UiKit.dp(this@SiteDataActivity, 8), UiKit.dp(this@SiteDataActivity, 5),
                UiKit.dp(this@SiteDataActivity, 8), UiKit.dp(this@SiteDataActivity, 10))
        })
        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, UiKit.dp(this@SiteDataActivity, 24))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        UiKit.quietTree(window.decorView)
    }

    private fun loadOrigins() {
        val storage = webStorage ?: return
        if (loading || isFinishing || isDestroyed) return
        loading = true
        content.removeAllViews()
        content.addView(UiKit.text(this, "Loading…", 13f, palette.muted).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(this@SiteDataActivity, 35), 0, UiKit.dp(this@SiteDataActivity, 35))
        })
        runCatching {
            storage.getOrigins { raw ->
                runOnUiThread {
                    loading = false
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val origins = linkedMapOf<String, OriginEntry>()
                    val originMap: Map<*, *> = raw
                    originMap.forEach { (_, rawValue) ->
                        val value = rawValue as? WebStorage.Origin ?: return@forEach
                        val origin = SitePermissionStore.normalizeOrigin(value.origin.orEmpty())
                        if (origin.isNotBlank()) origins[origin] = OriginEntry(
                            origin, value.usage.coerceAtLeast(0L), value.quota.coerceAtLeast(0L)
                        )
                    }
                    val knownUrls = buildList {
                        addAll(Profiles.historyEntries(this@SiteDataActivity, profileId).take(120).map { it.url })
                        addAll(BookmarkFoldersStore.list(this@SiteDataActivity, profileId).map { it.url })
                        addAll(Profiles.quickLinks(this@SiteDataActivity, profileId).map { it.url })
                    }
                    knownUrls.forEach { url ->
                        val origin = SitePermissionStore.normalizeOrigin(url)
                        if (origin.isNotBlank()) origins.putIfAbsent(origin, OriginEntry(origin, 0L, 0L))
                    }
                    renderOrigins(origins.values.sortedByDescending { it.usage })
                }
            }
        }.onFailure {
            loading = false
            content.removeAllViews()
            content.addView(UiKit.text(this, "Could not read site data from Android System WebView.", 13f, palette.muted).apply {
                gravity = Gravity.CENTER
                setPadding(UiKit.dp(this@SiteDataActivity, 20), UiKit.dp(this@SiteDataActivity, 30),
                    UiKit.dp(this@SiteDataActivity, 20), UiKit.dp(this@SiteDataActivity, 20))
            })
        }
    }

    private fun renderOrigins(origins: List<OriginEntry>) {
        content.removeAllViews()
        if (origins.isEmpty()) {
            content.addView(UiKit.text(this, "No stored site data", 15f, palette.text, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, UiKit.dp(this@SiteDataActivity, 45), 0, UiKit.dp(this@SiteDataActivity, 8))
            })
            content.addView(UiKit.text(this, "Websites appear here after they store cookies or other site data.", 12f, palette.muted).apply {
                gravity = Gravity.CENTER
                setPadding(UiKit.dp(this@SiteDataActivity, 22), 0, UiKit.dp(this@SiteDataActivity, 22), 0)
            })
            return
        }

        content.addView(UiKit.text(this, "${origins.size} sites", 11.5f, palette.muted, true).apply {
            setPadding(UiKit.dp(this@SiteDataActivity, 4), UiKit.dp(this@SiteDataActivity, 6),
                UiKit.dp(this@SiteDataActivity, 4), UiKit.dp(this@SiteDataActivity, 8))
        })
        origins.forEach { entry ->
            val host = runCatching { entry.origin.toUri().host?.removePrefix("www.").orEmpty() }
                .getOrDefault(entry.origin)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(this@SiteDataActivity, 13), UiKit.dp(this@SiteDataActivity, 11),
                    UiKit.dp(this@SiteDataActivity, 8), UiKit.dp(this@SiteDataActivity, 11))
                background = UiKit.gradientShape(palette.surface, palette.elevated, 17f, this@SiteDataActivity, palette.outline)
            }
            val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            labels.addView(UiKit.text(this, host.ifBlank { entry.origin }, 13.5f, palette.text, true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            labels.addView(UiKit.text(this, "${formatBytes(entry.usage)} stored", 10.5f, palette.muted).apply {
                setPadding(0, UiKit.dp(this@SiteDataActivity, 4), 0, 0)
            })
            card.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(UiKit.iconButton(this, R.drawable.ic_delete, palette, "Delete data for $host", 38) {
                confirmDeleteSite(entry)
            })
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = UiKit.dp(this@SiteDataActivity, 7)
            })
        }
    }

    private fun promptSite() {
        val input = android.widget.EditText(this).apply {
            hint = "https://example.com"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            setPadding(UiKit.dp(this@SiteDataActivity, 14), UiKit.dp(this@SiteDataActivity, 11),
                UiKit.dp(this@SiteDataActivity, 14), UiKit.dp(this@SiteDataActivity, 11))
            background = UiKit.inputBackground(this@SiteDataActivity, palette, 13f)
        }
        val dialog = AlertDialog.Builder(this).setTitle("Clear website data")
            .setView(input).setNegativeButton("Cancel", null).setPositiveButton("Continue", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(palette.accent)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(palette.muted)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val origin = SitePermissionStore.normalizeOrigin(input.text.toString().trim())
                if (origin.isBlank()) {
                    Toast.makeText(this, "Enter a valid website address", Toast.LENGTH_SHORT).show()
                } else {
                    dialog.dismiss()
                    confirmDeleteSite(OriginEntry(origin, 0L, 0L))
                }
            }
        }
        dialog.show()
    }

    private fun confirmDeleteSite(entry: OriginEntry) {
        val host = runCatching { entry.origin.toUri().host.orEmpty() }.getOrDefault(entry.origin)
        AlertDialog.Builder(this)
            .setTitle("Delete data for $host?")
            .setMessage("This removes cookies, cache and JavaScript storage for this domain and its subdomains when the installed WebView provider supports complete per-site deletion. It may sign you out.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> deleteSite(entry.origin) }
            .show()
    }

    private fun deleteSite(origin: String) {
        val storage = webStorage ?: return
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
            runCatching {
                WebStorageCompat.deleteBrowsingDataForSite(storage, origin, Runnable {
                    Toast.makeText(this, "Site data deleted", Toast.LENGTH_SHORT).show()
                    loadOrigins()
                })
            }.onFailure {
                Toast.makeText(this, "Could not delete site data", Toast.LENGTH_SHORT).show()
            }
        } else {
            runCatching { storage.deleteOrigin(origin) }
                .onSuccess {
                    Toast.makeText(this, "Web storage deleted. This WebView provider cannot remove all site cookies individually.", Toast.LENGTH_LONG).show()
                    loadOrigins()
                }
                .onFailure { Toast.makeText(this, "Could not delete site storage", Toast.LENGTH_SHORT).show() }
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024f * 1024f))
        bytes >= 1024L -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024f)
        else -> "$bytes B"
    }
}
