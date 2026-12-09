package com.milagrobrowser.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isNotEmpty
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Full-screen downloads manager backed by Android's persistent DownloadManager queue. */
class DownloadsActivity : MilaActivity() {
    companion object {
        const val EXTRA_PROFILE_ID = "downloads_profile_id"
        private const val STORAGE_PERMISSION_REQUEST = 9701
        private const val INSTALL_PERMISSION_REQUEST = 9702
    }

    private var profileId: String? = null
    private lateinit var palette: Palette
    private lateinit var list: LinearLayout
    private lateinit var searchField: EditText
    private lateinit var searchRow: LinearLayout
    private var moreActionsAnchor: View? = null
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Mila-Downloads").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    private val refreshToken = AtomicInteger(0)
    private var query = ""
    private var filter = "All"
    private var searchVisible = false
    private var pendingRetry: MilaDownload? = null
    private var pendingInstallUri: Uri? = null
    private var pendingInstallName: String? = null
    private var receiverRegistered = false
    private var currentEntries: List<MilaDownload> = emptyList()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                DownloadManager.ACTION_DOWNLOAD_COMPLETE,
                DownloadManager.ACTION_NOTIFICATION_CLICKED -> refresh()
            }
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            refresh()
            if (currentEntries.any { it.status == DownloadManager.STATUS_RUNNING || it.status == DownloadManager.STATUS_PENDING }) {
                main.postDelayed(this, 1100L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        profileId = intent.getStringExtra(EXTRA_PROFILE_ID)?.takeIf { id -> Profiles.all(this).any { it.id == id } }
        val launchAccent = profileId?.let { id -> Profiles.all(this).firstOrNull { it.id == id }?.colorIndex }
        setTheme(if (Palette.isDarkMode(this)) R.style.AppTheme_Internal_Dark else R.style.AppTheme_Internal_Light)
        UiKit.applyAccentTheme(this, launchAccent)
        super.onCreate(savedInstanceState)
        setBackHandler(::finish)
        palette = Palette.from(this, launchAccent)
        UiKit.applyWindow(window, palette)
        buildUi()
        refresh()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            val inset = UiKit.contentInset(this@DownloadsActivity, 920)
            setPadding(inset, dp(7), inset, dp(10))
        }
        val header = MilaComponents.screenHeader(
            this, palette, "Downloads", "", onBack = { finish() },
            actions = listOf(
                MilaComponents.HeaderAction(R.drawable.ic_search, "Search downloads", {
                    searchVisible = !searchVisible
                    searchRow.visibility = if (searchVisible) View.VISIBLE else View.GONE
                    if (searchVisible) searchField.requestFocus() else {
                        query = ""
                        searchField.setText("")
                    }
                }),
                MilaComponents.HeaderAction(R.drawable.ic_refresh, "Refresh downloads", ::refresh),
                MilaComponents.HeaderAction(R.drawable.ic_more, "More downloads actions", ::showMoreActions)
            )
        )
        moreActionsAnchor = header.getChildAt(header.childCount - 1) ?: header
        root.addView(header, LinearLayout.LayoutParams(-1, UiKit.touchTargetDp(this, 54)))

        searchRow = LinearLayout(this).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(7))
        }
        searchField = MilaComponents.searchField(this, palette, "Search downloads").apply {
            setPadding(dp(15), 0, dp(15), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    query = s?.toString().orEmpty()
                    render(currentEntries)
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        searchRow.addView(searchField, LinearLayout.LayoutParams(-1, dp(48)))
        root.addView(searchRow, LinearLayout.LayoutParams(-1, -2))

        val filters = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(10))
        }
        listOf("All", "Active", "Completed", "Failed").forEach { value ->
            val chip = MilaComponents.choiceChip(this, palette, value, filter == value) {
                filter = value
                updateFilterAppearance(filterRow)
                render(currentEntries)
            }.apply { tag = value }
            filterRow.addView(chip, LinearLayout.LayoutParams(-2, UiKit.touchTargetDp(this, 40)).apply {
                rightMargin = dp(7)
            })
        }
        filters.addView(filterRow)
        root.addView(filters, LinearLayout.LayoutParams(-1, -2))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(1), 0, dp(18))
        }
        scroll.addView(list, ViewGroup.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        val inset = UiKit.contentInset(this, 920)
        MilaWindowInsets.install(root, inset, dp(7), inset, dp(10))
        UiKit.quietTree(window.decorView)
    }

    private fun updateFilterAppearance(row: LinearLayout) {
        for (index in 0 until row.childCount) {
            val chip = row.getChildAt(index) as? TextView ?: continue
            val selected = chip.tag == filter
            MilaComponents.applyChoiceChipStyle(chip, this, palette, selected)
        }
    }

    private fun refresh() {
        if (isFinishing || isDestroyed) return
        val token = refreshToken.incrementAndGet()
        worker.execute {
            val result = runCatching { DownloadRepository.query(this) }
            main.post {
                if (token != refreshToken.get() || isFinishing || isDestroyed) return@post
                result.onSuccess {
                    currentEntries = it
                    render(it)
                    main.removeCallbacks(poll)
                    if (it.any { item -> item.status == DownloadManager.STATUS_RUNNING || item.status == DownloadManager.STATUS_PENDING }) {
                        main.postDelayed(poll, 1100L)
                    }
                }.onFailure {
                    android.util.Log.w("MilaBrowse", "Could not query downloads", it)
                    showEmpty("Downloads unavailable", "Refresh to try again")
                }
            }
        }
    }

    private fun render(entries: List<MilaDownload>) {
        list.removeAllViews()
        val filtered = entries.filter { item ->
            val matchesFilter = when (filter) {
                "Active" -> item.status == DownloadManager.STATUS_PENDING || item.status == DownloadManager.STATUS_RUNNING || item.status == DownloadManager.STATUS_PAUSED
                "Completed" -> item.status == DownloadManager.STATUS_SUCCESSFUL
                "Failed" -> item.status == DownloadManager.STATUS_FAILED
                else -> true
            }
            matchesFilter && (query.isBlank() || item.title.contains(query, true) || item.sourceUrl.contains(query, true))
        }
        if (filtered.isEmpty()) {
            val emptyTitle = when {
                query.isNotBlank() -> "No matching downloads"
                filter != "All" -> "Nothing here yet"
                else -> "No downloads yet"
            }
            showEmpty(emptyTitle, if (filter == "All" && query.isBlank()) "Files saved from Mila Browse will appear here" else "Try another search or filter")
            UiKit.quietTree(list)
            return
        }
        val groups = filtered.groupBy { dayLabel(it.modifiedAt) }
        groups.forEach { (day, group) ->
            val label = TextView(this).apply {
                text = day
                textSize = MilaDesignSystem.scaledTextSize(this@DownloadsActivity, 11f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.muted)
                setPadding(dp(4), dp(8), dp(4), dp(8))
            }
            list.addView(label)
            group.forEach { item -> list.addView(downloadCard(item), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }) }
        }
        UiKit.quietTree(list)
    }

    private fun downloadCard(item: MilaDownload): View {
        val active = item.status == DownloadManager.STATUS_RUNNING || item.status == DownloadManager.STATUS_PENDING || item.status == DownloadManager.STATUS_PAUSED
        val complete = item.status == DownloadManager.STATUS_SUCCESSFUL
        val failed = item.status == DownloadManager.STATUS_FAILED
        val apk = DownloadRepository.mimeType(item) == "application/vnd.android.package-archive" || item.title.endsWith(".apk", true)
        val card = MilaComponents.card(this, palette, radiusDp = MilaDesignTokens.Radius.CARD, horizontalPaddingDp = MilaDesignTokens.Space.MD) {
            setPadding(dp(12), dp(11), dp(10), dp(10))
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val iconTile = FrameLayout(this).apply {
            background = UiKit.shape(
                if (failed) palette.field else palette.accentSoft,
                13f, null, context = this@DownloadsActivity
            )
            addView(ImageView(this@DownloadsActivity).apply {
                setImageResource(if (apk) R.drawable.ic_apps else R.drawable.ic_download)
                imageTintList = android.content.res.ColorStateList.valueOf(if (failed) palette.danger else palette.accent)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = if (apk) "Application file" else "Downloaded file"
            }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        head.addView(iconTile, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(11) })
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(UiKit.text(this, item.title, 13.5f, palette.text, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        val detail = TextView(this).apply {
            text = getString(R.string.download_status_and_size, statusText(item), sizeText(item))
            textSize = MilaDesignSystem.scaledTextSize(this@DownloadsActivity, 10.5f)
            setTextColor(if (failed) palette.danger else palette.muted)
            setPadding(0, dp(4), 0, 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        titles.addView(detail)
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        lateinit var more: ImageView
        more = UiKit.iconButton(this, R.drawable.ic_more, palette, "Options for ${item.title}", 42) {
            showDownloadOptions(more, item, complete, failed, active, apk)
        }
        head.addView(more)
        card.addView(head)

        if (active && item.totalBytes > 0L) {
            val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                this.progress = item.progress
                progressTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(palette.outline)
            }
            card.addView(progress, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(12) })
        } else if (active && item.status == DownloadManager.STATUS_RUNNING) {
            val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = true
                indeterminateTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            }
            card.addView(progress, LinearLayout.LayoutParams(-1, dp(3)).apply { topMargin = dp(12) })
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        when {
            complete -> action(actions, if (apk) "Install" else "Open", R.drawable.ic_public, palette.accent) { open(item) }
            failed || item.status == DownloadManager.STATUS_PAUSED -> action(actions, "Retry", R.drawable.ic_refresh, palette.accent) { retry(item) }
            // Running items keep their progress surface clean; Cancel remains in More.
        }
        if (actions.isNotEmpty()) {
            val spacer = View(this)
            actions.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
            card.addView(actions)
        }
        return card
    }

    private fun showDownloadOptions(anchor: View, item: MilaDownload, complete: Boolean, failed: Boolean, active: Boolean, apk: Boolean) {
        val actions = mutableListOf<UiKit.FloatingMenuItem>()
        if (complete) {
            actions += UiKit.FloatingMenuItem(if (apk) "Install" else "Open", R.drawable.ic_public,
                action = { open(item) }, section = "File")
            actions += UiKit.FloatingMenuItem("Share", R.drawable.ic_share,
                action = { share(item) }, section = "File")
        } else if (failed || item.status == DownloadManager.STATUS_PAUSED) {
            actions += UiKit.FloatingMenuItem("Retry download", R.drawable.ic_refresh,
                action = { retry(item) }, section = "Transfer")
        } else if (active) {
            actions += UiKit.FloatingMenuItem("Cancel download", R.drawable.ic_close,
                action = { confirmRemove(item, "Cancel download?") }, destructive = true, section = "Transfer")
        }
        if (item.sourceUrl.isNotBlank()) actions += UiKit.FloatingMenuItem("Copy download address", R.drawable.ic_copy,
            action = {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Download address", item.sourceUrl))
                Toast.makeText(this, "Address copied", Toast.LENGTH_SHORT).show()
            }, section = "More")
        if (!active || failed || item.status == DownloadManager.STATUS_PAUSED) actions += UiKit.FloatingMenuItem("Remove from downloads", R.drawable.ic_delete,
            action = { confirmRemove(item, "Remove download?") },
            destructive = true, section = "Manage")
        MilaSurfaceEngine.showMenu(this, anchor, palette, actions, widthDp = 246, maxHeightDp = 360, heading = "Download options")
    }

    private fun action(row: LinearLayout, label: String, iconRes: Int, color: Int, onClick: () -> Unit) {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.rippleBackground(this@DownloadsActivity, palette, palette.field, 12f)
            minimumHeight = UiKit.touchTargetDp(this@DownloadsActivity, 42)
            setPadding(dp(11), dp(8), dp(13), dp(8))
            val icon = ImageView(this@DownloadsActivity).apply {
                setImageResource(iconRes)
                imageTintList = android.content.res.ColorStateList.valueOf(color)
                scaleType = ImageView.ScaleType.CENTER
            }
            addView(icon, LinearLayout.LayoutParams(dp(17), dp(17)).apply { rightMargin = dp(6) })
            addView(UiKit.text(this@DownloadsActivity, label, 11.5f, color, true))
            setOnClickListener { onClick() }
            UiKit.quiet(this)
        }
        row.addView(item, LinearLayout.LayoutParams(-2, UiKit.touchTargetDp(this, 42)).apply { rightMargin = dp(6) })
    }

    private fun statusText(item: MilaDownload): String = when (item.status) {
        DownloadManager.STATUS_SUCCESSFUL -> "Completed"
        DownloadManager.STATUS_FAILED -> "Failed · ${failureReason(item.reason)}"
        DownloadManager.STATUS_RUNNING -> if (item.totalBytes > 0) "Downloading · ${item.progress}%" else "Downloading"
        DownloadManager.STATUS_PAUSED -> when (item.reason) {
            DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Waiting for network"
            DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Waiting for Wi-Fi"
            DownloadManager.PAUSED_WAITING_TO_RETRY -> "Retrying"
            else -> "Paused"
        }
        else -> "Queued"
    }

    private fun failureReason(reason: Int): String = when (reason) {
        DownloadManager.ERROR_CANNOT_RESUME -> "cannot resume"
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "storage unavailable"
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "file already exists"
        DownloadManager.ERROR_FILE_ERROR -> "file error"
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "server response error"
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "not enough space"
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "too many redirects"
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "unsupported server response"
        DownloadManager.ERROR_UNKNOWN -> "unknown error"
        else -> "download error"
    }

    private fun sizeText(item: MilaDownload): String = when {
        item.totalBytes > 0L -> "${android.text.format.Formatter.formatFileSize(this, item.bytesDownloaded)} / ${android.text.format.Formatter.formatFileSize(this, item.totalBytes)}"
        item.bytesDownloaded > 0L -> android.text.format.Formatter.formatFileSize(this, item.bytesDownloaded)
        else -> "File"
    }

    private fun dayLabel(timestamp: Long): String {
        if (timestamp <= 0L) return "Downloads"
        val now = java.util.Calendar.getInstance()
        val date = java.util.Calendar.getInstance().apply { timeInMillis = timestamp }
        val today = now.get(java.util.Calendar.YEAR) == date.get(java.util.Calendar.YEAR) &&
            now.get(java.util.Calendar.DAY_OF_YEAR) == date.get(java.util.Calendar.DAY_OF_YEAR)
        val yesterday = (now.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
        val isYesterday = yesterday.get(java.util.Calendar.YEAR) == date.get(java.util.Calendar.YEAR) &&
            yesterday.get(java.util.Calendar.DAY_OF_YEAR) == date.get(java.util.Calendar.DAY_OF_YEAR)
        return when {
            today -> "Today"
            isYesterday -> "Yesterday"
            else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(timestamp))
        }
    }

    private fun open(item: MilaDownload) {
        val uri = DownloadRepository.fileUri(this, item)
        if (uri == null) {
            Toast.makeText(this, "Downloaded file is missing", Toast.LENGTH_SHORT).show()
            return
        }
        val mime = DownloadRepository.mimeType(item)
        if (mime == "application/vnd.android.package-archive" || item.title.endsWith(".apk", true)) {
            installApk(uri, item.title)
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(contentResolver, item.title, uri)
        }
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, "No app can open this file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun share(item: MilaDownload) {
        val uri = DownloadRepository.fileUri(this, item) ?: return
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = DownloadRepository.mimeType(item)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = ClipData.newUri(contentResolver, item.title, uri)
            }
            startActivity(Intent.createChooser(send, "Share file"))
        }.onFailure { Toast.makeText(this, "Could not share this file", Toast.LENGTH_SHORT).show() }
    }

    private fun retry(item: MilaDownload) {
        if (android.os.Build.VERSION.SDK_INT == 28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingRetry = item
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), STORAGE_PERMISSION_REQUEST)
            return
        }
        runCatching { DownloadRepository.retry(this, item) }
            .onSuccess { id ->
                if (id == null) Toast.makeText(this, "Original download details are unavailable", Toast.LENGTH_SHORT).show()
                else {
                    Toast.makeText(this, "Retry added", Toast.LENGTH_SHORT).show()
                    refresh()
                }
            }
            .onFailure { Toast.makeText(this, it.message ?: "Retry failed", Toast.LENGTH_SHORT).show() }
    }

    private fun showStyledDialog(dialog: AlertDialog, widthDp: Int = 460) {
        dialog.show()
        MilaSurfaceEngine.showDialog(dialog, palette, this, widthDp)
    }

    private fun confirmRemove(item: MilaDownload, title: String) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(if (item.status == DownloadManager.STATUS_RUNNING || item.status == DownloadManager.STATUS_PENDING) "The active transfer and partial file will be removed." else "The saved download will be removed from Downloads.")
            .setNegativeButton("Keep", null)
            .setPositiveButton("Remove") { _, _ ->
                DownloadRepository.remove(this, item.id)
                refresh()
            }
            .create()
        showStyledDialog(dialog)
    }

    private fun showMoreActions() {
        val actions = listOf(
            UiKit.FloatingMenuItem("Open system Downloads", R.drawable.ic_download,
                action = {
                    runCatching { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
                        .onFailure { Toast.makeText(this, "System Downloads is unavailable", Toast.LENGTH_SHORT).show() }
                }, section = "Downloads"),
            UiKit.FloatingMenuItem("Remove completed downloads", R.drawable.ic_delete,
                action = {
                    val completed = currentEntries.filter {
                        it.status == DownloadManager.STATUS_SUCCESSFUL
                    }
                    if (completed.isEmpty()) {
                        Toast.makeText(this, "No completed downloads to remove", Toast.LENGTH_SHORT).show()
                    } else {
                        val confirm = AlertDialog.Builder(this).setTitle("Remove completed downloads?")
                            .setMessage("${completed.size} files will be removed from the device.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Remove") { _, _ -> DownloadRepository.removeCompleted(this, completed); refresh() }
                            .create()
                        showStyledDialog(confirm)
                    }
                }, destructive = true, section = "Manage")
        )
        MilaSurfaceEngine.showMenu(this, moreActionsAnchor ?: window.decorView, palette, actions,
            widthDp = 254, maxHeightDp = 250, heading = "Downloads")
    }

    private fun showEmpty(title: String, subtitle: String) {
        list.addView(MilaComponents.emptyState(this, palette, R.drawable.ic_download, title, subtitle),
            LinearLayout.LayoutParams(-1, -2))
    }

    private fun installApk(uri: Uri, fileName: String) {
        if (!packageManager.canRequestPackageInstalls()) {
            pendingInstallUri = uri
            pendingInstallName = fileName
            runCatching {
                startActivityForResult(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:$packageName".toUri()), INSTALL_PERMISSION_REQUEST)
            }.onFailure { Toast.makeText(this, "Allow Mila Browse to install apps in Android settings", Toast.LENGTH_LONG).show() }
            return
        }
        launchInstaller(uri, fileName)
    }

    private fun launchInstaller(uri: Uri, name: String) {
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(contentResolver, name, uri)
        }
        runCatching {
            if (intent.resolveActivity(packageManager) != null) startActivity(intent)
            else startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = ClipData.newUri(contentResolver, name, uri)
            })
        }.onFailure { Toast.makeText(this, "No installer can open this file", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Kept for Android 9 storage and installer permission callbacks")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == STORAGE_PERMISSION_REQUEST) {
            val item = pendingRetry
            pendingRetry = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && item != null) retry(item)
            else Toast.makeText(this, "Storage permission is needed to retry downloads", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Activity result API is retained for Android 9 compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == INSTALL_PERMISSION_REQUEST) {
            val uri = pendingInstallUri
            val name = pendingInstallName ?: "Downloaded app.apk"
            pendingInstallUri = null
            pendingInstallName = null
            if (uri != null && packageManager.canRequestPackageInstalls()) launchInstaller(uri, name)
            else if (uri != null) Toast.makeText(this, "Allow Mila Browse to install apps, then try again", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        val fresh = Palette.from(this, profileId?.let { id -> Profiles.all(this).firstOrNull { it.id == id }?.colorIndex })
        if (fresh != palette) {
            palette = fresh
            UiKit.applyAccentTheme(this, profileId?.let { id -> Profiles.all(this).firstOrNull { it.id == id }?.colorIndex })
            UiKit.applyWindow(window, palette)
            buildUi()
        }
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
                addAction(DownloadManager.ACTION_NOTIFICATION_CLICKED)
            }
            ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            receiverRegistered = true
        }
        refresh()
        UiKit.quietTree(window.decorView)
    }

    override fun onPause() {
        main.removeCallbacks(poll)
        if (receiverRegistered) {
            runCatching { unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        super.onPause()
    }

    override fun onDestroy() {
        main.removeCallbacks(poll)
        refreshToken.incrementAndGet()
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun blend(base: Int, tint: Int, amount: Float): Int {
        val a = amount.coerceIn(0f, 1f)
        val inverse = 1f - a
        return Color.rgb(
            (Color.red(base) * inverse + Color.red(tint) * a).toInt().coerceIn(0, 255),
            (Color.green(base) * inverse + Color.green(tint) * a).toInt().coerceIn(0, 255),
            (Color.blue(base) * inverse + Color.blue(tint) * a).toInt().coerceIn(0, 255)
        )
    }

    private fun dp(value: Int) = UiKit.dp(this, value)
}
