package com.milagrobrowser.app

import androidx.core.net.toUri
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/** Profile-scoped userscript manager. */
class UserScriptsActivity : MilaActivity() {
    companion object {
        const val EXTRA_PROFILE_ID = "userscripts_profile_id"
        const val EXTRA_CURRENT_URL = "userscripts_current_url"
        private const val IMPORT_REQUEST = 9610
    }

    private lateinit var profileId: String
    private lateinit var palette: Palette
    private lateinit var root: LinearLayout
    private lateinit var list: LinearLayout
    private var currentUrl: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        val requestedProfile = intent.getStringExtra(EXTRA_PROFILE_ID).orEmpty()
        val launchAccent = Profiles.all(this).firstOrNull { it.id == requestedProfile }?.colorIndex
        setTheme(if (Palette.isDarkMode(this)) R.style.AppTheme_Internal_Dark else R.style.AppTheme_Internal_Light)
        UiKit.applyAccentTheme(this, launchAccent)
        super.onCreate(savedInstanceState)
        setBackHandler(::finish)
        profileId = requestedProfile
        currentUrl = intent.getStringExtra(EXTRA_CURRENT_URL).orEmpty()
        if (profileId.isBlank() || Profiles.all(this).none { it.id == profileId }) { finish(); return }
        palette = Palette.from(this, launchAccent)
        UiKit.applyWindow(window, palette)
        buildScreen()
    }

    override fun onResume() {
        super.onResume()
        val fresh = Palette.from(this, Profiles.all(this).firstOrNull { it.id == profileId }?.colorIndex)
        if (::root.isInitialized && fresh != palette) {
            palette = fresh
            UiKit.applyAccentTheme(this, Profiles.all(this).firstOrNull { it.id == profileId }?.colorIndex)
            UiKit.applyWindow(window, palette)
            buildScreen()
        } else if (::list.isInitialized) render()
        UiKit.quietTree(window.decorView)
    }

    private fun buildScreen() {
        root = UiKit.screenColumn(
            this, palette, maxContentWidthDp = 920,
            minInsetDp = MilaDesignTokens.Space.LG, topInsetDp = 8, bottomInsetDp = 8
        )
        val scripts = UserScriptStore.all(this, profileId)
        root.addView(MilaComponents.screenHeader(
            this, palette, "Scripts", profileName(), onBack = { finish() },
            actions = listOf(MilaComponents.HeaderAction(R.drawable.ic_add, "New script") { showEditor(null) })
        ))

        val scroll = ScrollView(this).apply { overScrollMode = View.OVER_SCROLL_NEVER; isFillViewport = true }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(14), 0, dp(18)) }
        content.addView(MilaComponents.sectionTitle(this, palette, "Your scripts"))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)

        content.addView(MilaComponents.actionButton(
            this, palette, "Import JS / TXT", primary = true, icon = R.drawable.ic_download
        ) { importScript() }, LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(this, 44)).apply {
            topMargin = dp(12)
        })

        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        MilaWindowInsets.install(root, dp(16), dp(8), dp(16), dp(8))
        UiKit.quietTree(window.decorView)
        render()
    }

    private fun render() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val scripts = UserScriptStore.all(this, profileId)
        if (scripts.isEmpty()) {
            list.addView(MilaComponents.emptyState(
                this, palette, R.drawable.ic_code, "No scripts yet", "Import a script to get started."
            ))
            UiKit.quietTree(list)
            return
        }
        scripts.forEachIndexed { index, script ->
            val row = MilaComponents.settingsToggleRow(
                this, palette, script.name, script.enabled, "",
                MilaComponents.HeaderAction(R.drawable.ic_edit, "Edit ${script.name}") { showEditor(script) }
            ) { checked ->
                UserScriptStore.toggle(this@UserScriptsActivity, profileId, script.id, checked)
                render()
            }.apply {
                background = UiKit.rippleBackground(this@UserScriptsActivity, palette, palette.material3Colors.surface, 15f, palette.material3Colors.outlineVariant)
                setOnLongClickListener { showScriptActions(script); true }
            }
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
        UiKit.quietTree(list)
    }

    private fun showEditor(existing: UserScript?) {
        val current = existing ?: UserScript(
            name = "New script",
            matches = listOf(defaultMatch()),
            code = "// Your JavaScript\n",
            runAt = "document-end"
        )
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(4)) }
        fun field(hintText: String, value: String, multiline: Boolean = false): EditText =
            MilaComponents.editorField(
                this, palette, hintText, value,
                multiline = multiline,
                minLines = if (multiline) 3 else 1,
                maxLines = if (multiline) 5 else 1
            )
        val name = field("", current.name)
        val matches = field("", current.matches.joinToString("\n"), true)
        val excludes = field("", current.excludes.joinToString("\n"), true)
        val runAtValues = listOf("document-start", "document-end", "document-idle")
        val runAtLabels = listOf("Document start", "Document end", "Document idle")
        var runAtIndex = runAtValues.indexOf(UserScriptStore.normalizeRunAt(current.runAt)).coerceAtLeast(0)
        lateinit var runAtRow: LinearLayout
        runAtRow = MilaComponents.settingsRow(this, palette, "Run timing", runAtLabels[runAtIndex]) { anchor ->
            MilaSurfaceEngine.showSelection(
                context = this, anchor = anchor, palette = palette, title = "Run timing",
                labels = runAtLabels, selectedIndex = runAtIndex,
                onSelect = { index ->
                    runAtIndex = index
                    runAtRow.findViewWithTag<android.widget.TextView>("mila_settings_value")?.text = runAtLabels[index]
                }
            )
        }
        val code = field("", current.code, true).apply {
            minLines = 8
            maxLines = 12
            typeface = android.graphics.Typeface.MONOSPACE
            MilaTypographySystem.apply(this, this@UserScriptsActivity, 12f)
            isVerticalScrollBarEnabled = true
            setHorizontallyScrolling(false)
        }
        var enabledValue = current.enabled
        val enabledControl = MilaComponents.switchControl(this, palette, "Enabled", current.enabled) { enabledValue = it }
        listOf("Name", "Websites and @include patterns", "Excluded websites", "Run timing", "JavaScript").forEach {
            panel.addView(UiKit.text(this, it, 12f, palette.material3Colors.onSurfaceVariant, true).apply { setPadding(dp(2), dp(10), 0, dp(5)) })
        }
        panel.addView(name, LinearLayout.LayoutParams(-1, dp(46)))
        panel.addView(matches, LinearLayout.LayoutParams(-1, dp(82)).apply { topMargin = dp(6) })
        panel.addView(excludes, LinearLayout.LayoutParams(-1, dp(72)).apply { topMargin = dp(6) })
        panel.addView(runAtRow, LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(this, 48)).apply { topMargin = dp(6) })
        panel.addView(code, LinearLayout.LayoutParams(-1, dp(190)).apply { topMargin = dp(6) })
        panel.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(UiKit.text(this@UserScriptsActivity, "Enabled", 13f, palette.material3Colors.onSurface, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(enabledControl, LinearLayout.LayoutParams(dp(58), UiKit.touchTargetDp(this@UserScriptsActivity, 48)))
        }.apply { setPadding(0, dp(10), 0, 0) })
        val scroll = ScrollView(this).apply { overScrollMode = View.OVER_SCROLL_NEVER; addView(panel) }
        val actions = mutableListOf<MilaDialogAction>()
        if (existing != null) actions += MilaDialogAction("Delete", destructive = true) { confirmDelete(existing) }
        actions += MilaDialogAction("Cancel")
        actions += MilaDialogAction("Save", primary = true, dismissOnClick = false) { dialog ->
            val matchList = matches.text.toString().lines().map { it.trim() }.filter { it.isNotBlank() }
            val excludeList = excludes.text.toString().lines().map { it.trim() }.filter { it.isNotBlank() }
            val source = code.text.toString().trim()
            if (name.text.isNullOrBlank() || matchList.isEmpty() || source.isBlank()) {
                Toast.makeText(this, "Add a name, website and JavaScript code.", Toast.LENGTH_LONG).show()
                return@MilaDialogAction
            }
            if (matchList.any { !UserScriptStore.validMatch(it) } || excludeList.any { !UserScriptStore.validMatch(it) }) {
                Toast.makeText(this, "Use a URL pattern or a valid /regular expression/.", Toast.LENGTH_LONG).show()
                return@MilaDialogAction
            }
            UserScriptStore.save(this, profileId, current.copy(
                name = name.text.toString().trim(), matches = matchList, excludes = excludeList,
                code = source, enabled = enabledValue, runAt = runAtValues[runAtIndex]
            ))
            dialog.dismiss()
            render()
        }
        MilaSurfaceEngine.showMilaDialog(
            this, palette, if (existing == null) "New script" else "Edit script", scroll, actions,
            maxWidthDp = 460, maxHeightFraction = 0.84f
        )
    }

    private fun showScriptActions(script: UserScript) {
        MilaSurfaceEngine.showMenu(this, list, palette, listOf(
            UiKit.FloatingMenuItem("Edit", R.drawable.ic_edit, action = { showEditor(script) }),
            UiKit.FloatingMenuItem("Delete", R.drawable.ic_delete, action = { confirmDelete(script) }, destructive = true)
        ), widthDp = 238, maxHeightDp = 200, heading = script.name)
    }

    private fun importScript() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "text/javascript", "application/javascript", "application/x-javascript",
                "text/plain", "application/octet-stream"
            ))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        }
        try {
            startActivityForResult(intent, IMPORT_REQUEST)
        } catch (_: Exception) {
            Toast.makeText(this, "No file picker is available", Toast.LENGTH_SHORT).show()
        }
    }

    private fun defaultMatch(): String {
        val uri = runCatching { currentUrl.toUri() }.getOrNull()
        val host = uri?.host?.takeIf { it.isNotBlank() } ?: return "https://example.com/*"
        val scheme = uri.scheme?.takeIf { it == "http" || it == "https" } ?: "https"
        return "$scheme://$host/*"
    }

    private fun displayName(uri: Uri): String {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("").substringBeforeLast('.').ifBlank { "Imported script" }
    }

    private fun readScript(uri: Uri): String {
        val output = ByteArrayOutputStream()
        contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(8192)
            var count = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                count += read
                require(count <= 512 * 1024) { "Script file is too large" }
                output.write(buffer, 0, read)
            }
        } ?: error("Cannot read file")
        return output.toByteArray().toString(Charsets.UTF_8)
    }

    @Deprecated("Activity result is retained for Android 9 compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != IMPORT_REQUEST || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val source = runCatching { readScript(uri) }.getOrElse {
            Toast.makeText(this, it.message ?: "Could not read script file", Toast.LENGTH_SHORT).show()
            return
        }
        if (source.isBlank()) { Toast.makeText(this, "The selected file is empty", Toast.LENGTH_SHORT).show(); return }
        val parsed = UserScriptStore.parse(source)
        val script = parsed.copy(
            name = if (parsed.name == "Imported userscript") displayName(uri) else parsed.name,
            matches = parsed.matches.ifEmpty { listOf(defaultMatch()) }
        )
        val warnings = UserScriptStore.metadataWarnings(source)
        if (warnings.isEmpty()) showEditor(script) else {
            MilaSurfaceEngine.showMilaDialog(this, palette, "Some script features may not work", actions = listOf(
                MilaDialogAction("Cancel"),
                MilaDialogAction("Continue", primary = true) { showEditor(script) }
            ))
        }
    }

    private fun confirmDelete(script: UserScript) {
        MilaSurfaceEngine.showConfirmDialog(this, palette, "Delete ${script.name}?", "Delete", destructive = true, onConfirm = {
            UserScriptStore.remove(this, profileId, script.id)
            render()
        })
    }

    private fun profileName() = Profiles.all(this).firstOrNull { it.id == profileId }?.title ?: "Profile"

    private fun dp(value: Int) = UiKit.dp(this, value)
}
