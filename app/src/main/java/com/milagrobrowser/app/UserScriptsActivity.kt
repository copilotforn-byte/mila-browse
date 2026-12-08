package com.milagrobrowser.app

import androidx.core.net.toUri
import android.app.Activity
import android.app.AlertDialog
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
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/** Profile-scoped userscript manager. */
class UserScriptsActivity : Activity() {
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
        window.setWindowAnimations(0)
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
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(dp(16), bars.top + dp(8), dp(16), bars.bottom + dp(8))
                } else {
                    @Suppress("DEPRECATION")
                    v.setPadding(dp(16), insets.systemWindowInsetTop + dp(8), dp(16), insets.systemWindowInsetBottom + dp(8))
                }
                insets
            }
        }
        val scripts = UserScriptStore.all(this, profileId)
        val enabledCount = scripts.count { it.enabled }
        root.addView(MilaComponents.screenHeader(
            this, palette, "Scripts", profileName(), onBack = { finish() },
            actions = listOf(MilaComponents.HeaderAction(R.drawable.ic_add, "New script") { showEditor(null) })
        ))

        val scroll = ScrollView(this).apply { overScrollMode = View.OVER_SCROLL_NEVER; isFillViewport = true }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(14), 0, dp(18)) }
        content.addView(MilaComponents.sectionTitle(this, palette, "Your scripts"))
        content.addView(UiKit.text(this, "$enabledCount enabled · ${scripts.size} total", 11f, palette.muted).apply {
            setPadding(dp(2), 0, dp(2), dp(12))
        })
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
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = UiKit.dp(this@UserScriptsActivity, 60)
                setPadding(dp(14), dp(10), dp(12), dp(10))
                background = UiKit.rippleBackground(this@UserScriptsActivity, palette, palette.surface, 16f, palette.outline)
            }
            val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            text.addView(UiKit.text(this, script.name, 14f, palette.text, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            val hostLabel = script.matches.take(2).joinToString(" · ").ifBlank { "Choose websites" }
            text.addView(UiKit.text(this, hostLabel, 11f, palette.muted).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0) })
            row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(UiKit.togglePill(this, palette, script.enabled, "") { checked ->
                UserScriptStore.toggle(this@UserScriptsActivity, profileId, script.id, checked); render()
            })
            row.setOnClickListener { showEditor(script) }
            row.setOnLongClickListener {
                showScriptActions(script)
                true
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
        val name = field("Name", current.name)
        val matches = field("Run on — URL pattern or /regular expression/", current.matches.joinToString("\n"), true)
        val excludes = field("Do not run on — optional", current.excludes.joinToString("\n"), true)
        val runAtValues = listOf("document-start", "document-end", "document-idle")
        val runAtSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@UserScriptsActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Document start", "Document end", "Document idle"))
            setSelection(runAtValues.indexOf(UserScriptStore.normalizeRunAt(current.runAt)).coerceAtLeast(0))
        }
        val code = field("JavaScript", current.code, true).apply {
            minLines = 8
            maxLines = 12
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 12f
            isVerticalScrollBarEnabled = true
            setHorizontallyScrolling(false)
        }
        var enabledValue = current.enabled
        val enabledPill = UiKit.togglePill(this, palette, current.enabled, "Enabled") { enabledValue = it }
        listOf("Name", "Websites and @include patterns", "Excluded websites", "Run timing", "JavaScript").forEach { panel.addView(UiKit.text(this, it, 12f, palette.muted, true).apply { setPadding(dp(2), dp(10), 0, dp(5)) }) }
        panel.addView(name, LinearLayout.LayoutParams(-1, dp(46)))
        panel.addView(matches, LinearLayout.LayoutParams(-1, dp(82)).apply { topMargin = dp(6) })
        panel.addView(excludes, LinearLayout.LayoutParams(-1, dp(72)).apply { topMargin = dp(6) })
        panel.addView(runAtSpinner, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(6) })
        panel.addView(code, LinearLayout.LayoutParams(-1, dp(190)).apply { topMargin = dp(6) })
        panel.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(UiKit.text(this@UserScriptsActivity, "Enabled", 13f, palette.text, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(enabledPill)
        }.apply { setPadding(0, dp(10), 0, 0) })
        val scroll = ScrollView(this).apply { overScrollMode = View.OVER_SCROLL_NEVER; addView(panel) }
        val dialog = AlertDialog.Builder(this).setTitle(if (existing == null) "New script" else "Edit script")
            .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Save", null)
            .setNeutralButton(if (existing == null) "" else "Delete", null).create()
        dialog.setOnShowListener {
            styleDialogWindow(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(palette.accent)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(palette.muted)
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(palette.accent)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val matchList = matches.text.toString().lines().map { it.trim() }.filter { it.isNotBlank() }
                val excludeList = excludes.text.toString().lines().map { it.trim() }.filter { it.isNotBlank() }
                val source = code.text.toString().trim()
                if (name.text.isNullOrBlank() || matchList.isEmpty() || source.isBlank()) {
                    Toast.makeText(this, "Add a name, website and JavaScript code.", Toast.LENGTH_LONG).show(); return@setOnClickListener
                }
                if (matchList.any { !UserScriptStore.validMatch(it) } || excludeList.any { !UserScriptStore.validMatch(it) }) {
                    Toast.makeText(this, "Use a URL pattern or a valid /regular expression/.", Toast.LENGTH_LONG).show(); return@setOnClickListener
                }
                UserScriptStore.save(this, profileId, current.copy(
                    name = name.text.toString().trim(), matches = matchList, excludes = excludeList,
                    code = source, enabled = enabledValue,
                    runAt = runAtValues.getOrElse(runAtSpinner.selectedItemPosition) { "document-end" }
                ))
                dialog.dismiss(); render()
            }
            if (existing == null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.visibility = View.GONE
            else dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { dialog.dismiss(); confirmDelete(existing) }
        }
        dialog.show()
        styleDialogWindow(dialog)
    }

    private fun showScriptActions(script: UserScript) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(8))
        }
        lateinit var dialog: AlertDialog
        listOf("Edit" to { showEditor(script) }, "Delete" to { confirmDelete(script) }).forEach { (label, action) ->
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = UiKit.shape(palette.surface, 14f, null, context = this@UserScriptsActivity)
                addView(UiKit.text(this@UserScriptsActivity, label, 14f, palette.text, true))
                setOnClickListener { dialog.dismiss(); action() }
                UiKit.quiet(this)
            }
            panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }
        dialog = AlertDialog.Builder(this).setTitle(script.name).setView(panel).setNegativeButton("Done", null).create()
        showDialog(dialog)
    }

    private fun showDialog(dialog: AlertDialog) {
        dialog.setOnShowListener {
            styleDialogWindow(dialog)
            listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL).forEach { which ->
                dialog.getButton(which)?.setTextColor(palette.accent)
            }
        }
        dialog.show()
        styleDialogWindow(dialog)
    }

    private fun styleDialogWindow(dialog: AlertDialog) {
        dialog.window?.apply {
            setWindowAnimations(0)
            setBackgroundDrawable(UiKit.shape(palette.surface, 23f, null, context = this@UserScriptsActivity))
            setLayout((resources.displayMetrics.widthPixels - dp(28)).coerceAtMost(dp(460)), -2)
        }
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
            val dialog = AlertDialog.Builder(this)
                .setTitle("Some script features may not work")
                .setMessage(warnings.joinToString("\\n"))
                .setPositiveButton("Continue") { _, _ -> showEditor(script) }
                .setNegativeButton("Cancel", null).create()
            showDialog(dialog)
        }
    }

    private fun confirmDelete(script: UserScript) {
        val dialog = AlertDialog.Builder(this).setTitle("Delete " + script.name + "?")
            .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                UserScriptStore.remove(this, profileId, script.id); render()
            }.create()
        showDialog(dialog)
    }

    private fun profileName() = Profiles.all(this).firstOrNull { it.id == profileId }?.title ?: "Profile"

    private fun dp(value: Int) = UiKit.dp(this, value)
}
