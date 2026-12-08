package com.milagrobrowser.app

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/** Manage remembered camera, microphone and location decisions for one or all profiles. */
class SitePermissionsActivity : Activity() {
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
        window.setWindowAnimations(0)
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
            val card = MilaComponents.card(this, palette, radiusDp = 16f, horizontalPaddingDp = 12) {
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
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = UiKit.dp(this@SitePermissionsActivity, 54)
                }
                val labels = LinearLayout(this@SitePermissionsActivity).apply { orientation = LinearLayout.VERTICAL }
                labels.addView(UiKit.text(this@SitePermissionsActivity,
                    capabilityLabel(entry.capability), 14f, palette.text, true))
                labels.addView(UiKit.text(this@SitePermissionsActivity,
                    if (entry.allowed) "Allowed" else "Blocked", 11f,
                    if (entry.allowed) palette.accent else palette.danger).apply {
                    setPadding(0, UiKit.dp(this@SitePermissionsActivity, 3), 0, 0)
                })
                if (profileId == null) labels.addView(UiKit.text(this@SitePermissionsActivity, profile.title,
                    10.5f, palette.muted).apply { setPadding(0, UiKit.dp(this@SitePermissionsActivity, 2), 0, 0) })
                row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(UiKit.togglePill(this@SitePermissionsActivity, palette, entry.allowed) { allowed ->
                    SitePermissionStore.set(this@SitePermissionsActivity, profile.id, entry.origin, entry.capability, allowed)
                    renderEntries()
                })
                row.addView(UiKit.iconButton(this@SitePermissionsActivity, R.drawable.ic_close, palette,
                    "Forget ${entry.capability} permission for ${entry.origin}", 34) {
                    SitePermissionStore.remove(this@SitePermissionsActivity, profile.id, entry.origin, entry.capability)
                    renderEntries()
                    Toast.makeText(this@SitePermissionsActivity, "Permission decision removed", Toast.LENGTH_SHORT).show()
                }.apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@SitePermissionsActivity, 34),
                    UiKit.dp(this@SitePermissionsActivity, 34)).apply { leftMargin = UiKit.dp(this@SitePermissionsActivity, 7) } })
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
        android.app.AlertDialog.Builder(this)
            .setTitle("Reset site permissions?")
            .setMessage("Saved allow and block decisions will be removed. Sites will ask again next time.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Reset") { _, _ ->
                val profiles = profileId?.let { id -> Profiles.all(this).filter { it.id == id } } ?: Profiles.all(this)
                profiles.forEach { profile -> SitePermissionStore.clearProfile(this, profile.id) }
                renderEntries()
            }
            .show()
    }
}
