package com.milagrobrowser.app

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/** Manage remembered camera, microphone and location decisions for one or all profiles. */
class SitePermissionsActivity : MilaActivity() {
    companion object {
        const val EXTRA_PROFILE_ID = "site_permissions_profile_id"
    }

    private var profileId: String? = null
    private lateinit var palette: Palette
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        profileId = intent.getStringExtra(EXTRA_PROFILE_ID)?.takeIf { it.isNotBlank() }
        val accent = profileId?.let { id -> Profiles.all(this).firstOrNull { it.id == id }?.colorIndex }
        setTheme(if (Palette.isDarkMode(this)) R.style.AppTheme_Internal_Dark else R.style.AppTheme_Internal_Light)
        UiKit.applyAccentTheme(this, accent)
        super.onCreate(savedInstanceState)
        setBackHandler(::finish)
        palette = Palette.from(this, accent)
        UiKit.applyWindow(window, palette)
        buildScreen()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = UiKit.contentInset(this@SitePermissionsActivity, 820)
            setPadding(inset, UiKit.dp(this@SitePermissionsActivity, 8), inset, UiKit.dp(this@SitePermissionsActivity, 8))
            setBackgroundColor(palette.background)
        }
        root.addView(MilaComponents.screenHeader(
            this, palette, "Site permissions", onBack = { finish() },
            actions = listOf(MilaComponents.HeaderAction(R.drawable.ic_delete_sweep,
                "Reset saved site decisions", ::confirmReset))
        ))
        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, UiKit.dp(this@SitePermissionsActivity, 12), 0, UiKit.dp(this@SitePermissionsActivity, 24))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        val inset = UiKit.contentInset(this, 820)
        MilaWindowInsets.install(root, inset, UiKit.dp(this, 8), inset, UiKit.dp(this, 8))
        renderEntries()
        UiKit.quietTree(window.decorView)
    }

    private fun renderEntries() {
        content.removeAllViews()
        val profiles = profileId?.let { id -> Profiles.all(this).filter { it.id == id } } ?: Profiles.all(this)
        val grouped = profiles.flatMap { profile ->
            SitePermissionStore.entries(this, profile.id).map { profile to it }
        }.groupBy { it.second.origin }
        if (grouped.isEmpty()) {
            content.addView(MilaComponents.emptyState(
                this, palette, R.drawable.ic_shield, "No saved permissions",
                "Site decisions will appear here."
            ))
            return
        }

        grouped.toSortedMap().forEach { (origin, entries) ->
            content.addView(UiKit.text(this, origin, 14f, palette.text, true).apply {
                setPadding(UiKit.dp(this@SitePermissionsActivity, 4), UiKit.dp(this@SitePermissionsActivity, 15),
                    UiKit.dp(this@SitePermissionsActivity, 4), UiKit.dp(this@SitePermissionsActivity, 7))
            })
            val card = MilaComponents.card(this, palette, radiusDp = MilaDesignTokens.Radius.CARD, horizontalPaddingDp = MilaDesignTokens.Space.MD) {
                setPadding(UiKit.dp(this@SitePermissionsActivity, 12), UiKit.dp(this@SitePermissionsActivity, 5),
                    UiKit.dp(this@SitePermissionsActivity, 8), UiKit.dp(this@SitePermissionsActivity, 5))
            }
            entries.forEachIndexed { index, pair ->
                val profile = pair.first
                val entry = pair.second
                if (index > 0) {
                    card.addView(View(this).apply { setBackgroundColor(palette.outline) },
                        LinearLayout.LayoutParams(-1, UiKit.dp(this@SitePermissionsActivity, 1)))
                }
                val subtitle = buildList {
                    add(if (entry.allowed) "Allowed" else "Blocked")
                    if (profileId == null) add(profile.title)
                }.joinToString(" · ")
                val row = MilaComponents.settingsToggleRow(
                    this@SitePermissionsActivity, palette, capabilityLabel(entry.capability), entry.allowed,
                    subtitle,
                    MilaComponents.HeaderAction(R.drawable.ic_close,
                        "Forget ${entry.capability} permission for ${entry.origin}") {
                        SitePermissionStore.remove(this@SitePermissionsActivity, profile.id, entry.origin, entry.capability)
                        renderEntries()
                        Toast.makeText(this@SitePermissionsActivity, "Permission decision removed", Toast.LENGTH_SHORT).show()
                    }
                ) { allowed ->
                    SitePermissionStore.set(this@SitePermissionsActivity, profile.id, entry.origin, entry.capability, allowed)
                    renderEntries()
                }
                card.addView(row)
            }
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = UiKit.dp(this@SitePermissionsActivity, 5)
            })
        }
    }

    private fun capabilityLabel(value: String): String = when (value) {
        "popups" -> "Pop-ups"
        "microphone" -> "Microphone"
        "camera" -> "Camera"
        "location" -> "Location"
        else -> value.replaceFirstChar { it.uppercase() }
    }

    private fun confirmReset() {
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Reset site permissions?")
            .setMessage("Saved allow and block decisions will be removed. Sites will ask again next time.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Reset") { _, _ ->
                val profiles = profileId?.let { id -> Profiles.all(this).filter { it.id == id } } ?: Profiles.all(this)
                profiles.forEach { profile -> SitePermissionStore.clearProfile(this, profile.id) }
                renderEntries()
            }
            .create()
        dialog.show()
        MilaSurfaceEngine.showDialog(dialog, palette, this, 440)
    }
}
