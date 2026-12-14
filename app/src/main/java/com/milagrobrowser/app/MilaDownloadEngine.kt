package com.milagrobrowser.app

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import java.net.URI
import kotlin.math.roundToInt

/** Immutable transfer request; never retains a WebView or Activity instance. */
internal data class MilaBrowserDownloadRequest(
    val sourceTabId: String,
    val url: String,
    val userAgent: String,
    val referer: String,
    val mimeType: String,
    val contentDisposition: String?,
    val fileName: String,
    internal val cookieHeader: String
) {
    // Authentication headers must never leak through accidental debug logging.
    override fun toString(): String =
        "MilaBrowserDownloadRequest(tab=$sourceTabId, url=$url, mimeType=$mimeType, fileName=$fileName)"
}

internal enum class MilaDownloadFilter { ALL, ACTIVE, COMPLETED, FAILED }

/**
 * Owns the browser-to-download transfer contract, leaving DownloadRepository as the
 * durable DownloadManager/storage adapter. Profile cookies are captured from the
 * exact WebView profile's CookieManager before the request enters Android's queue.
 */
internal object MilaDownloadEngine {
    fun isHttpUrl(value: String): Boolean {
        if (value.isBlank() || value.any(Char::isWhitespace)) return false
        val parsed = runCatching { URI(value) }.getOrNull() ?: return false
        return (parsed.scheme.equals("http", true) || parsed.scheme.equals("https", true)) &&
            !parsed.host.isNullOrBlank()
    }

    fun prepareBrowserRequest(
        sourceTabId: String,
        url: String,
        userAgent: String,
        referer: String,
        contentDisposition: String?,
        mimeType: String?,
        cookieManager: CookieManager
    ): MilaBrowserDownloadRequest? {
        if (!isHttpUrl(url)) return null
        val resolvedName = DownloadRepository.resolveFileName(url, contentDisposition, mimeType)
        val resolvedMime = DownloadRepository.resolveMimeType(resolvedName, mimeType)
        val cookies = runCatching { cookieManager.getCookie(url) }.getOrNull().orEmpty()
        return MilaBrowserDownloadRequest(
            sourceTabId = sourceTabId,
            url = url,
            userAgent = userAgent,
            referer = referer.takeIf(::isHttpUrl).orEmpty(),
            mimeType = resolvedMime,
            contentDisposition = contentDisposition,
            fileName = resolvedName,
            cookieHeader = cookies
        )
    }

    fun requiresLegacyStoragePermission(apiLevel: Int, permissionGranted: Boolean): Boolean =
        apiLevel <= 28 && !permissionGranted

    fun enqueue(context: Context, request: MilaBrowserDownloadRequest): Long {
        require(isHttpUrl(request.url)) { "Only valid HTTP and HTTPS downloads are supported" }
        return DownloadRepository.enqueue(
            context = context,
            url = request.url,
            userAgent = request.userAgent,
            referer = request.referer,
            cookie = request.cookieHeader,
            mimeType = request.mimeType,
            requestedName = request.fileName
        )
    }

    fun retry(context: Context, item: MilaDownload): Long? = DownloadRepository.retry(context, item)

    fun query(context: Context): List<MilaDownload> = DownloadRepository.query(context)

    fun remove(context: Context, id: Long) = DownloadRepository.remove(context, id)

    fun removeCompleted(context: Context, entries: List<MilaDownload>) =
        DownloadRepository.removeCompleted(context, entries)

    fun fileUri(context: Context, item: MilaDownload): Uri? = DownloadRepository.fileUri(context, item)

    fun mimeType(item: MilaDownload): String = DownloadRepository.mimeType(item)

    /** Remove retry-only authentication data once Android reports a completed transfer. */
    fun markCompleted(context: Context, id: Long) = DownloadRepository.markCompleted(context, id)

    fun needsCredentialCleanup(cookieHeader: String?): Boolean = !cookieHeader.isNullOrBlank()

    fun isActive(status: Int): Boolean =
        status == android.app.DownloadManager.STATUS_PENDING ||
            status == android.app.DownloadManager.STATUS_RUNNING ||
            status == android.app.DownloadManager.STATUS_PAUSED

    fun isCompleted(status: Int): Boolean = status == android.app.DownloadManager.STATUS_SUCCESSFUL

    fun isFailed(status: Int): Boolean = status == android.app.DownloadManager.STATUS_FAILED

    fun isRetryable(status: Int): Boolean = isFailed(status) || status == android.app.DownloadManager.STATUS_PAUSED

    fun matchesFilter(status: Int, filter: MilaDownloadFilter): Boolean = when (filter) {
        MilaDownloadFilter.ALL -> true
        MilaDownloadFilter.ACTIVE -> isActive(status)
        MilaDownloadFilter.COMPLETED -> isCompleted(status)
        MilaDownloadFilter.FAILED -> isFailed(status)
    }

    fun progressPercent(downloaded: Long, total: Long): Int = when {
        total <= 0L -> 0
        downloaded <= 0L -> 0
        downloaded >= total -> 100
        else -> (downloaded.toDouble() / total.toDouble() * 100.0).roundToInt().coerceIn(0, 100)
    }
}
