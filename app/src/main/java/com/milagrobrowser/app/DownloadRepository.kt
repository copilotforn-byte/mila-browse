package com.milagrobrowser.app

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.core.net.toUri
import androidx.webkit.URLUtilCompat
import java.io.File
import android.os.Environment
import android.webkit.URLUtil
import org.json.JSONObject
import java.util.UUID
import java.util.Locale

/** Durable Android DownloadManager queue plus the request headers needed for safe retries. */
data class MilaDownload(
    val id: Long,
    val title: String,
    val sourceUrl: String,
    val status: Int,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val mimeType: String,
    val reason: Int,
    val modifiedAt: Long,
    val description: String
) {
    val progress: Int
        get() = MilaDownloadEngine.progressPercent(bytesDownloaded, totalBytes)
}

object DownloadRepository {
    private const val METADATA_DIRECTORY = "download-request-metadata"

    data class RequestData(
        val url: String,
        val userAgent: String,
        val referer: String,
        val cookie: String,
        val mimeType: String,
        val fileName: String
    )

    fun enqueue(
        context: Context,
        url: String,
        userAgent: String,
        referer: String,
        cookie: String,
        mimeType: String,
        requestedName: String? = null
    ): Long {
        val uri = url.toUri()
        require(uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) {
            "Only HTTP and HTTPS downloads are supported"
        }
        // Some file hosts label APKs as application/octet-stream. Preserve the real
        // extension from the URL/header instead of allowing URLUtil to append .bin.
        val clean = resolveFileName(url, null, mimeType, requestedName)
        val resolvedMimeType = resolveMimeType(clean, mimeType)
        val base = clean.substringBeforeLast('.', clean).ifBlank { "download" }
        val extension = clean.substringAfterLast('.', "").takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
        val destinationName = "$base (${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)})$extension"
        val request = DownloadManager.Request(uri).apply {
            setTitle(destinationName)
            setDescription(uri.host.orEmpty().ifBlank { "Mila Browse" })
            setMimeType(resolvedMimeType)
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            val subfolder = AppPrefs.string(context, "download_subfolder", "").trim()
                .split('/').filter { segment -> segment.isNotBlank() && segment != "." && segment != ".." }
                .map { segment -> segment.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().take(32) }
                .filter { it.isNotBlank() }.take(2).joinToString("/")
            val relativePath = listOf(subfolder, destinationName).filter { it.isNotBlank() }.joinToString("/")
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, relativePath)
            setAllowedOverMetered(true)
            addRequestHeader("User-Agent", userAgent.ifBlank { android.webkit.WebSettings.getDefaultUserAgent(context) })
            addRequestHeader("Accept", "*/*")
            addRequestHeader("Accept-Language", java.util.Locale.getDefault().toLanguageTag())
            referer.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?.let { addRequestHeader("Referer", it) }
            cookie.takeIf { it.isNotBlank() }?.let { addRequestHeader("Cookie", it) }
        }
        val id = (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
        saveRequest(context, id, RequestData(url, userAgent, referer, cookie, resolvedMimeType, destinationName))
        return id
    }

    private fun sanitizeFileName(input: String): String = input.substringAfterLast('/')
        .substringAfterLast('\\')
        .replace(Regex("[\\p{Cntrl}\\\\/:*?\"<>|]"), "_")
        .trim()
        .trim('.')
        .take(140)
        .ifBlank { "download" }

    /**
     * Resolve the server filename using RFC 6266 (including UTF-8 filename*) before
     * URL fallbacks. AndroidX WebKit's compat helper is available on our minSdk and
     * avoids old URLUtil behaviour that frequently produced an incorrect .bin name.
     */
    fun resolveFileName(
        url: String,
        contentDisposition: String?,
        mimeType: String?,
        preferredName: String? = null
    ): String {
        fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        fun isUseful(name: String): Boolean = extensionOf(name).isNotBlank() && extensionOf(name) != "bin"
        val dispositionName = contentDisposition?.takeIf { it.isNotBlank() }?.let { header ->
            runCatching { URLUtilCompat.getFilenameFromContentDisposition(header) }.getOrNull()
        }
        val webKitGuess = runCatching {
            URLUtilCompat.guessFileName(url, contentDisposition, mimeType)
        }.getOrNull()
        val urlPathName = runCatching { url.toUri().lastPathSegment }.getOrNull()
        val candidates = listOfNotNull(
            preferredName?.takeIf { it.isNotBlank() },
            dispositionName,
            webKitGuess,
            runCatching { URLUtil.guessFileName(url, contentDisposition, mimeType) }.getOrNull(),
            runCatching { URLUtil.guessFileName(url, null, null) }.getOrNull(),
            urlPathName
        ).map(::sanitizeFileName).filter { it.isNotBlank() }

        val chosen = candidates.firstOrNull(::isUseful)
            ?: candidates.firstOrNull { extensionOf(it).isBlank() }
            ?: candidates.firstOrNull()
            ?: "download"
        val mime = mimeType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        val mimeExtension = when (mime) {
            "application/vnd.android.package-archive" -> "apk"
            "application/pdf" -> "pdf"
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "video/mp4" -> "mp4"
            "audio/mpeg" -> "mp3"
            "application/zip" -> "zip"
            "text/plain" -> "txt"
            "text/html" -> "html"
            else -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                ?.lowercase(Locale.ROOT)
        }?.takeIf { it.matches(Regex("[a-z0-9]{1,10}")) && it != "bin" }

        val currentExtension = extensionOf(chosen)
        if (currentExtension == "bin" || currentExtension.isBlank()) {
            val base = if (currentExtension == "bin") chosen.substringBeforeLast('.') else chosen
            return if (mimeExtension != null) "$base.$mimeExtension" else base.ifBlank { "download" }
        }
        return chosen
    }

    /** Derive a specific MIME type from the extension when the server sends a generic type. */
    fun resolveMimeType(fileName: String, suppliedMimeType: String?): String {
        val supplied = suppliedMimeType.orEmpty().substringBefore(';').trim().lowercase()
        if (supplied.isNotBlank() && supplied !in setOf("application/octet-stream", "binary/octet-stream", "application/binary")) {
            return supplied
        }
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return when (extension) {
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "zip" -> "application/zip"
            "txt" -> "text/plain"
            "html", "htm" -> "text/html"
            else -> android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                ?: "application/octet-stream"
        }
    }

    private fun metadataFile(context: Context, id: Long): AtomicFile {
        val directory = File(context.filesDir, METADATA_DIRECTORY).apply { mkdirs() }
        return AtomicFile(File(directory, "$id.json"))
    }

    private fun writeMetadata(context: Context, id: Long, json: JSONObject) {
        val file = metadataFile(context, id)
        var stream: java.io.FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(json.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Exception) {
            stream?.let { output ->
                try { file.failWrite(output) } catch (_: Exception) { /* Preserve the original write failure. */ }
            }
            throw error
        }
    }

    private fun saveRequest(context: Context, id: Long, data: RequestData) {
        val json = JSONObject()
            .put("url", data.url)
            .put("userAgent", data.userAgent)
            .put("referer", data.referer)
            .put("cookie", data.cookie)
            .put("mimeType", data.mimeType)
            .put("fileName", data.fileName)
        val writeResult = runCatching { writeMetadata(context, id, json) }
        writeResult.exceptionOrNull()?.let {
            android.util.Log.w("MilaBrowse", "Could not persist retry metadata for download $id", it)
        }
    }

    fun requestData(context: Context, id: Long): RequestData? = runCatching {
        val json = JSONObject(metadataFile(context, id).openRead().bufferedReader().use { it.readText() })
        RequestData(
            url = json.optString("url"),
            userAgent = json.optString("userAgent"),
            referer = json.optString("referer"),
            cookie = json.optString("cookie"),
            mimeType = json.optString("mimeType"),
            fileName = json.optString("fileName")
        ).takeIf { it.url.startsWith("https://") || it.url.startsWith("http://") }
    }.getOrNull()

    fun retry(context: Context, item: MilaDownload): Long? {
        val saved = requestData(context, item.id) ?: item.sourceUrl.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?.let { RequestData(it, android.webkit.WebSettings.getDefaultUserAgent(context), "", "", item.mimeType, item.title) }
            ?: return null
        return enqueue(context, saved.url, saved.userAgent, saved.referer, saved.cookie, saved.mimeType, saved.fileName)
    }

    fun query(context: Context): List<MilaDownload> {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val result = ArrayList<MilaDownload>()
        manager.query(DownloadManager.Query())?.use { cursor ->
            val id = cursor.getColumnIndex(DownloadManager.COLUMN_ID)
            val title = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE)
            val uri = cursor.getColumnIndex(DownloadManager.COLUMN_URI)
            val status = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val bytes = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val total = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val mime = cursor.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
            val reason = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)
            val modified = cursor.getColumnIndex(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
            val description = cursor.getColumnIndex(DownloadManager.COLUMN_DESCRIPTION)
            if (id >= 0 && title >= 0 && status >= 0) {
                while (cursor.moveToNext()) {
                    val downloadId = cursor.getLong(id)
                    val currentStatus = cursor.getInt(status)
                    if (currentStatus == DownloadManager.STATUS_SUCCESSFUL) markCompleted(context, downloadId)
                    result += MilaDownload(
                        id = downloadId,
                        title = cursor.getString(title).orEmpty().ifBlank { "Downloaded file" },
                        sourceUrl = if (uri >= 0) cursor.getString(uri).orEmpty() else requestData(context, downloadId)?.url.orEmpty(),
                        status = currentStatus,
                        bytesDownloaded = if (bytes >= 0) cursor.getLong(bytes) else 0L,
                        totalBytes = if (total >= 0) cursor.getLong(total) else -1L,
                        mimeType = if (mime >= 0) cursor.getString(mime).orEmpty() else "",
                        reason = if (reason >= 0) cursor.getInt(reason) else 0,
                        modifiedAt = if (modified >= 0) cursor.getLong(modified) else 0L,
                        description = if (description >= 0) cursor.getString(description).orEmpty() else ""
                    )
                }
            }
        }
        return result.sortedByDescending { it.modifiedAt.takeIf { time -> time > 0L } ?: it.id }
    }

    fun markCompleted(context: Context, id: Long) {
        val file = metadataFile(context, id)
        runCatching {
            val json = JSONObject(file.openRead().bufferedReader().use { it.readText() })
            // DownloadManager completion can arrive from the manifest receiver and
            // from a foreground queue refresh. Avoid rewriting the same AtomicFile
            // on every subsequent refresh once the retry-only cookie has been erased.
            if (!MilaDownloadEngine.needsCredentialCleanup(json.optString("cookie"))) return
            json.put("cookie", "")
            writeMetadata(context, id, json)
        }.onFailure { android.util.Log.w("MilaBrowse", "Could not clear completed download credentials", it) }
    }

    fun remove(context: Context, id: Long) {
        (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(id)
        metadataFile(context, id).delete()
    }

    fun removeCompleted(context: Context, entries: List<MilaDownload>) {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        entries.filter { it.status == DownloadManager.STATUS_SUCCESSFUL || it.status == DownloadManager.STATUS_FAILED }
            .forEach { item ->
                manager.remove(item.id)
                metadataFile(context, item.id).delete()
            }
    }

    fun fileUri(context: Context, item: MilaDownload): Uri? = runCatching {
        if (item.status != DownloadManager.STATUS_SUCCESSFUL) return null
        (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).getUriForDownloadedFile(item.id)
    }.getOrNull()

    fun mimeType(item: MilaDownload): String {
        item.mimeType.takeIf { it.isNotBlank() && it != "application/octet-stream" }?.let { return it }
        val extension = item.title.substringAfterLast('.', "").lowercase()
        return when (extension) {
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "zip" -> "application/zip"
            "txt" -> "text/plain"
            "html", "htm" -> "text/html"
            else -> android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "*/*"
        }
    }
}
