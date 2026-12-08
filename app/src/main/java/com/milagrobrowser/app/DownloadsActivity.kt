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
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Full-screen downloads manager backed by Android's persistent DownloadManager queue. */
class DownloadsActivity : Activity() {
    companion object {
        private const val STORAGE_PERMISSION_REQUEST = 9701
        private const val INSTALL_PERMISSION_REQUEST = 9702
    }

    private lateinit var palette: Palette
    private lateinit var list: LinearLayout
    private lateinit var countLabel: TextView
    private lateinit var searchField: EditText
    private lateinit var searchRow: LinearLayout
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
        setTheme(if (Palette.isDarkMode(this)) R.style.AppTheme_Internal_Dark else R.style.AppTheme_Internal_Light)
        palette = Palette.from(this)
        super.onCreate(savedInstanceState)
        UiKit.applyAccentTheme(this)
        UiKit.applyWindow(window, palette)
        buildUi()
        refresh()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            setPadding(dp(16), dp(7), dp(16), dp(10))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(UiKit.iconButton(this, R.drawable.ic_back, palette, "Back", 44) { finish() },
            LinearLayout.LayoutParams(dp(44), dp(44)))
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heading.addView(UiKit.text(this, "Downloads", 20f, palette.text, true))
        countLabel = UiKit.text(this, "", 11f, palette.muted)
        heading.addView(countLabel)
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        header.addView(UiKit.iconButton(this, R.drawable.ic_search, palette, "Search downloads", 42) {
            searchVisible = !searchVisible
            searchRow.visibility = if (searchVisible) View.VISIBLE else View.GONE
            if (searchVisible) {
                searchField.requestFocus()
            } else {
                query = ""
                searchField.setText("")
            }
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        header.addView(UiKit.iconButton(this, R.drawable.ic_refresh, palette, "Refresh downloads", 42) {
            refresh()
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        header.addView(UiKit.iconButton(this, R.drawable.ic_more, palette, "More downloads actions", 42) {
            showMoreActions()
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(header, LinearLayout.LayoutParams(-1, dp(54)))

        searchRow = LinearLayout(this).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(7))
        }
        searchField = EditText(this).apply {
            hint = "Search downloads"
            textSize = 14f
            isSingleLine = true
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            setPadding(dp(15), 0, dp(15), 0)
            background = UiKit.inputBackground(this@DownloadsActivity, palette, 18f)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.TRANSPARENT)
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
            val chip = TextView(this).apply {
                text = value
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(15), dp(9), dp(15), dp(9))
                background = UiKit.shape(
                    if (filter == value) palette.accentSoft else palette.surface,
                    22f,
                    strokeColor = if (filter == value) palette.accent else palette.outline,
                    context = this@DownloadsActivity
                )
                setTextColor(if (filter == value) palette.accent else palette.muted)
                setOnClickListener {
                    filter = value
                    updateFilterAppearance(filterRow)
                    render(currentEntries)
                }
                tag = value
            }
            filterRow.addView(chip, LinearLayout.LayoutParams(-2, dp(38)).apply {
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
        UiKit.quietTree(window.decorView)
    }

    private fun updateFilterAppearance(row: LinearLayout) {
        for (index in 0 until row.childCount) {
            val chip = row.getChildAt(index) as? TextView ?: continue
            val selected = chip.tag == filter
            chip.background = UiKit.shape(
                if (selected) palette.accentSoft else palette.surface,
                22f,
                strokeColor = if (selected) palette.accent else palette.outline,
                context = this
            )
            chip.setTextColor(if (selected) palette.accent else palette.muted)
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
                    countLabel.text = resources.getQuantityString(R.plurals.download_items, it.size, it.size)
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
                textSize = 11f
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
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(13), dp(12), dp(12))
            background = UiKit.gradientShape(
                intArrayOf(
                    blend(palette.surface, palette.accent, 0.10f),
                    blend(palette.elevated, palette.secondaryAccent, 0.075f),
                    blend(palette.surface, palette.accentEnd, 0.085f)
                ), 20f, this@DownloadsActivity, palette.outline
            )
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val icon = ImageView(this).apply {
            setImageResource(if (apk) R.drawable.ic_apps else R.drawable.ic_download)
            imageTintList = android.content.res.ColorStateList.valueOf(if (failed) palette.danger else palette.accent)
            background = Color.TRANSPARENT.toDrawable()
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(0, 0, 0, 0)
        }
        head.addView(icon, LinearLayout.LayoutParams(dp(46), dp(46)).apply { rightMargin = dp(12) })
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(UiKit.text(this, item.title, 13.5f, palette.text, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        val detail = TextView(this).apply {
            text = getString(R.string.download_status_and_size, statusText(item), sizeText(item))
            textSize = 10.5f
            setTextColor(if (failed) palette.danger else palette.muted)
            setPadding(0, dp(4), 0, 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        titles.addView(detail)
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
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
        if (complete) {
            action(actions, if (apk) "Install" else "Open", R.drawable.ic_public, palette.accent) { open(item) }
            action(actions, "Share", R.drawable.ic_share, palette.muted) { share(item) }
        } else if (failed || item.status == DownloadManager.STATUS_PAUSED) {
            action(actions, "Retry", R.drawable.ic_refresh, palette.accent) { retry(item) }
        } else if (active) {
            action(actions, "Cancel", R.drawable.ic_close, palette.danger) { confirmRemove(item, "Cancel download?") }
        }
        val spacer = View(this)
        actions.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
        val remove = ImageView(this).apply {
            setImageResource(R.drawable.ic_delete)
            imageTintList = android.content.res.ColorStateList.valueOf(palette.muted)
            background = UiKit.roundedSquareShape(this@DownloadsActivity, Color.TRANSPARENT, 40)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = if (active) "Cancel download" else "Remove download"
            setOnClickListener { confirmRemove(item, if (active) "Cancel download?" else "Remove download?") }
        }
        actions.addView(remove, LinearLayout.LayoutParams(dp(40), dp(40)))
        card.addView(actions)
        return card
    }

    private fun action(row: LinearLayout, label: String, iconRes: Int, color: Int, onClick: () -> Unit) {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.shape(palette.surface, 18f, strokeColor = palette.outline, context = this@DownloadsActivity)
            setPadding(dp(10), dp(7), dp(12), dp(7))
            val icon = ImageView(this@DownloadsActivity).apply {
                setImageResource(iconRes)
                imageTintList = android.content.res.ColorStateList.valueOf(color)
                scaleType = ImageView.ScaleType.CENTER
            }
            addView(icon, LinearLayout.LayoutParams(dp(17), dp(17)).apply { rightMargin = dp(6) })
            addView(UiKit.text(this@DownloadsActivity, label, 11f, color, true))
            setOnClickListener { onClick() }
            UiKit.quiet(this)
        }
        row.addView(item, LinearLayout.LayoutParams(-2, dp(34)).apply { rightMargin = dp(7) })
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

    private fun confirmRemove(item: MilaDownload, title: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(if (item.status == DownloadManager.STATUS_RUNNING || item.status == DownloadManager.STATUS_PENDING) "The active transfer and partial file will be removed." else "The saved download will be removed from Downloads.")
            .setNegativeButton("Keep", null)
            .setPositiveButton("Remove") { _, _ ->
                DownloadRepository.remove(this, item.id)
                refresh()
            }
            .show()
    }

    private fun showMoreActions() {
        val labels = arrayOf("Open system Downloads", "Remove completed downloads")
        AlertDialog.Builder(this)
            .setItems(labels) { _, index ->
                when (index) {
                    0 -> runCatching { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
                        .onFailure { Toast.makeText(this, "System Downloads is unavailable", Toast.LENGTH_SHORT).show() }
                    1 -> {
                        val completed = currentEntries.filter { it.status == DownloadManager.STATUS_SUCCESSFUL || it.status == DownloadManager.STATUS_FAILED }
                        if (completed.isEmpty()) Toast.makeText(this, "No completed downloads to remove", Toast.LENGTH_SHORT).show()
                        else AlertDialog.Builder(this).setTitle("Remove completed downloads?")
                            .setMessage("${completed.size} files will be removed from the device.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Remove") { _, _ -> DownloadRepository.removeCompleted(this, completed); refresh() }
                            .show()
                    }
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showEmpty(title: String, subtitle: String) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(76), dp(24), dp(70))
        }
        val mark = ImageView(this).apply {
            setImageResource(R.drawable.ic_download)
            imageTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            background = UiKit.shape(palette.accentSoft, 25f, null, context = this@DownloadsActivity)
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        wrap.addView(mark, LinearLayout.LayoutParams(dp(68), dp(68)).apply { bottomMargin = dp(18) })
        wrap.addView(UiKit.text(this, title, 16f, palette.text, true).apply { gravity = Gravity.CENTER })
        wrap.addView(UiKit.text(this, subtitle, 12f, palette.muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(7), 0, 0) })
        list.addView(wrap, LinearLayout.LayoutParams(-1, -2))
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
