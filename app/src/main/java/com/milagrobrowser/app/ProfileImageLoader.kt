package com.milagrobrowser.app

import androidx.core.net.toUri
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors

/** Original-resolution PNG/WebP icon loader with request coalescing and a versioned disk cache. */
object ProfileImageLoader {
    private const val CACHE_DIR = "profile-favicons-hires-v12"
    private const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
    private const val MAX_HTML_BYTES = 256 * 1024
    private const val CONNECT_TIMEOUT_MS = 2_200
    private const val READ_TIMEOUT_MS = 2_800

    private val executor = Executors.newFixedThreadPool(4) { task ->
        Thread(task, "MilaFavicon").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    private val cache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    private data class PendingTarget(
        val view: WeakReference<ImageView>,
        val onComplete: ((Boolean) -> Unit)?
    )
    private data class IconCandidate(val url: String, val score: Int)

    private val lock = Any()
    private val failedUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val pending = mutableMapOf<String, MutableList<PendingTarget>>()

    fun load(
        context: Context,
        uriValue: String,
        target: ImageView,
        placeholderTint: Int? = null,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        if (uriValue.isBlank()) return
        val previousUri = target.getTag(R.id.profile_image_uri) as? String
        target.setTag(R.id.profile_image_uri, uriValue)
        if (previousUri != uriValue || target.drawable == null) {
            // A site image must retain the full transparent rounded-square viewport.
            // The temporary glyph therefore uses no inset; a later PNG/WebP decode
            // can replace it without inheriting icon-button padding.
            val palette = Palette.from(context)
            UiKit.configureFavicon(target, 48)
            UiKit.bindSystemGlyph(
                target,
                R.drawable.ic_globe,
                palette,
                MilaIconRole.APP_ARTWORK,
                placeholderTint ?: palette.material3Colors.primary,
                "Website icon loading"
            )
        }
        target.clearColorFilter()
        target.imageAlpha = 255
        val now = System.currentTimeMillis()
        val retryAfter = failedUntil[uriValue]
        if (retryAfter != null && retryAfter > now) {
            onComplete?.invoke(false)
            return
        }
        if (retryAfter != null) failedUntil.remove(uriValue)
        cache.get(uriValue)?.let {
            target.imageTintList = null
            target.setImageBitmap(it)
            onComplete?.invoke(true)
            return
        }
        val shouldStart = synchronized(lock) {
            val existing = pending[uriValue]
            if (existing != null) {
                existing.add(PendingTarget(WeakReference(target), onComplete))
                false
            } else {
                pending[uriValue] = mutableListOf(PendingTarget(WeakReference(target), onComplete))
                true
            }
        }
        if (!shouldStart) return

        val appContext = context.applicationContext
        executor.execute {
            val bitmap = runCatching {
                if (uriValue.startsWith("https://") || uriValue.startsWith("http://")) {
                    loadRemote(appContext, uriValue)
                } else {
                    decodeContentUri(appContext, uriValue)
                }
            }.getOrNull()
            if (bitmap != null) {
                cache.put(uriValue, bitmap)
                failedUntil.remove(uriValue)
            } else {
                // Retry transient host failures soon; don't leave a broken icon stuck for half an hour.
                failedUntil[uriValue] = System.currentTimeMillis() + 35_000L
            }
            val targets = synchronized(lock) { pending.remove(uriValue).orEmpty().toList() }
            main.post {
                targets.forEach { item ->
                    val image = item.view.get()
                    val accepted = image != null && image.getTag(R.id.profile_image_uri) == uriValue && bitmap != null
                    if (accepted) {
                        image.imageTintList = null
                        image.setImageBitmap(bitmap)
                    }
                    item.onComplete?.invoke(accepted)
                }
            }
        }
    }

    fun clearCache(context: Context) {
        cache.evictAll()
        failedUntil.clear()
        val cacheDirectory = File(context.cacheDir, CACHE_DIR)
        executor.execute {
            runCatching { cacheDirectory.deleteRecursively() }
                .onFailure { android.util.Log.w("MilaBrowse", "Could not clear the profile-image cache", it) }
        }
    }

    /** Invalidate only the selected website, leaving every other profile favicon cached. */
    fun clearCacheForUrl(context: Context, pageUrl: String) {
        val origin = originPageUrl(pageUrl)
        val host = runCatching { URI(origin).host }.getOrNull()
            ?.lowercase(Locale.ROOT)?.removePrefix("www.")?.trimEnd('.') ?: return
        cache.snapshot().keys.filter { candidate ->
            candidate == pageUrl || runCatching {
                URI(originPageUrl(candidate)).host?.lowercase(Locale.ROOT)?.removePrefix("www.")?.trimEnd('.') == host
            }.getOrDefault(false)
        }.forEach { cache.remove(it) }
        failedUntil.keys.filter { candidate ->
            candidate == pageUrl || runCatching {
                URI(originPageUrl(candidate)).host?.lowercase(Locale.ROOT)?.removePrefix("www.")?.trimEnd('.') == host
            }.getOrDefault(false)
        }.forEach { failedUntil.remove(it) }
        // Disk entries are partitioned by origin host and then by exact icon URL,
        // so clearing one site invalidates every discovered/custom favicon for it.
        executor.execute {
            runCatching { File(File(context.cacheDir, CACHE_DIR), sha256(host)).deleteRecursively() }
                .onFailure { android.util.Log.w("MilaBrowse", "Could not clear cached site icons for $host", it) }
        }
    }

    private fun decodeContentUri(context: Context, uriValue: String): Bitmap? {
        val uri = uriValue.toUri()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = decodeOptions(bounds.outWidth, bounds.outHeight)
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun loadRemote(context: Context, primaryUrl: String): Bitmap? {
        val cacheDir = File(context.cacheDir, CACHE_DIR).apply { mkdirs() }
        val pageUrl = originPageUrl(primaryUrl)
        val host = runCatching { URI(pageUrl).host }.getOrNull()
            ?.lowercase(Locale.ROOT)?.removePrefix("www.")?.trimEnd('.')
        val primaryUri = runCatching { URI(primaryUrl) }.getOrNull()
        val isFaviconProxy = primaryUri?.host.equals("www.google.com", ignoreCase = true) &&
            primaryUri?.path == "/s2/favicons"
        val hasExplicitImagePath = !isFaviconProxy && primaryUri?.path.orEmpty().let { it.isNotBlank() && it != "/" }
        // A user-selected icon URL must have its own cache key. Keying every request by
        // host made two different profile artworks on the same site overwrite each other.
        val cacheKey = if (hasExplicitImagePath) primaryUrl else host?.takeIf { it.isNotBlank() } ?: primaryUrl
        val originKey = host?.takeIf { it.isNotBlank() } ?: sha256(pageUrl)
        val hostCache = File(cacheDir, sha256(originKey)).apply { mkdirs() }
        val cacheFile = File(hostCache, sha256(cacheKey) + ".img")
        if (cacheFile.isFile && cacheFile.length() in 1..MAX_IMAGE_BYTES.toLong()) {
            val bytes = runCatching { cacheFile.readBytes() }.getOrNull()
            if (bytes != null) decodeOriginalImage(bytes)?.let { return it }
            cacheFile.delete()
        }

        val candidates = linkedSetOf<String>()
        // A user-selected artwork URL is authoritative, but the origin's larger
        // touch icons are also evaluated before accepting a tiny favicon proxy result.
        if (hasExplicitImagePath) candidates += primaryUrl
        when {
            host == "chatgpt.com" -> candidates += "https://chatgpt.com/cdn/assets/startup-v2/optimized/assets/favicon-180x180.9e0103ce69.png"
            host == "google.com" -> candidates += "https://www.google.com/favicon.ico"
            host == "youtube.com" -> candidates += "https://www.youtube.com/s/desktop/f20cf4c8/img/favicon_144x144.png"
            host == "mail.google.com" || host == "gmail.com" -> candidates += "https://mail.google.com/favicon.ico"
            host == "whatsapp.com" || host?.endsWith(".whatsapp.com") == true -> candidates += "https://www.whatsapp.com/favicon.ico"
            host == "instagram.com" -> candidates += "https://static.cdninstagram.com/rsrc.php/yw/r/icwX0xAk0pz.webp"
            host == "facebook.com" -> candidates += "https://www.facebook.com/favicon.ico"
            host == "reddit.com" -> candidates += "https://www.redditstatic.com/shreddit/assets/favicon/64x64.png"
        }
        if (!host.isNullOrBlank()) {
            candidates += "https://$host/apple-touch-icon.png"
            candidates += "https://$host/apple-touch-icon-precomposed.png"
            candidates += "https://$host/android-chrome-512x512.png"
            candidates += "https://$host/favicon-192x192.png"
            candidates += "https://$host/favicon-128x128.png"
            candidates += "https://$host/favicon-256x256.png"
            candidates += "https://$host/favicon.png"
            candidates += "https://$host/favicon.webp"
        }
        if (!isFaviconProxy) candidates += primaryUrl
        if (!host.isNullOrBlank()) candidates += ProfileIconCatalog.faviconUrlForHost(host)
        if (!host.isNullOrBlank()) candidates += "https://$host/favicon.ico"

        var bestBitmap: Bitmap? = null
        var bestBytes: ByteArray? = null
        var bestScore = Int.MIN_VALUE
        for (candidate in candidates) {
            val bytes = fetchBytes(candidate, "image/png,image/webp,image/*;q=0.8,*/*;q=0.2", MAX_IMAGE_BYTES)
                ?: continue
            val bitmap = decodeOriginalImage(bytes) ?: continue
            if (!MilaFaviconPolicy.isUsable(bitmap.width, bitmap.height)) {
                bitmap.recycle()
                continue
            }
            val shortSide = minOf(bitmap.width, bitmap.height)
            val ratioPenalty = (kotlin.math.abs(bitmap.width - bitmap.height) * 2).coerceAtMost(2048)
            val formatBonus = when (candidate.substringBefore('?').substringAfterLast('.', "").lowercase(Locale.ROOT)) {
                "png" -> 5
                "webp" -> 4
                else -> 0
            }
            val score = shortSide * 100 - ratioPenalty + formatBonus
            if (score > bestScore) {
                bestBitmap?.takeUnless { it.isRecycled }?.recycle()
                bestBitmap = bitmap
                bestBytes = bytes
                bestScore = score
            } else bitmap.recycle()
        }
        // If well-known endpoints only provide a 144px tile, inspect page metadata
        // for a larger declared touch icon before accepting it. The proxy fallback
        // is excluded for legacy profiles because it can upscale a tiny source.
        if (!host.isNullOrBlank() && (bestBitmap == null || MilaFaviconPolicy.keepSearching(bestBitmap.width, bestBitmap.height) || minOf(bestBitmap.width, bestBitmap.height) < 256)) {
            var discoveredBitmap: Bitmap? = null
            var discoveredBytes: ByteArray? = null
            var discoveredScore = bestScore
            discoverPageIcons(pageUrl).take(4).forEach { candidate ->
                val bytes = fetchBytes(candidate.url, "image/png,image/webp,image/*;q=0.8,*/*;q=0.2", MAX_IMAGE_BYTES)
                    ?: return@forEach
                val bitmap = decodeOriginalImage(bytes) ?: return@forEach
                if (!MilaFaviconPolicy.isUsable(bitmap.width, bitmap.height)) {
                    bitmap.recycle()
                    return@forEach
                }
                val score = MilaFaviconPolicy.qualityScore(bitmap.width, bitmap.height) + candidate.score / 100
                if (score > discoveredScore) {
                    discoveredBitmap?.takeUnless { it.isRecycled }?.recycle()
                    discoveredBitmap = bitmap
                    discoveredBytes = bytes
                    discoveredScore = score
                } else bitmap.recycle()
            }
            if (discoveredBitmap != null && discoveredBytes != null) {
                bestBitmap?.takeUnless { it.isRecycled }?.recycle()
                bestBitmap = discoveredBitmap
                bestBytes = discoveredBytes
            }
        }
        if (bestBitmap != null && bestBytes != null) {
            val encoded = bestBytes
            runCatching { cacheFile.writeBytes(encoded) }
                .onFailure { android.util.Log.w("MilaBrowse", "Could not cache profile image", it) }
            return bestBitmap
        }
        bestBitmap?.takeUnless { it.isRecycled }?.recycle()
        return null
    }

    private fun originPageUrl(primaryUrl: String): String {
        val uri = runCatching { primaryUrl.toUri() }.getOrNull()
        val queried = uri?.getQueryParameter("domain_url")
        val candidate = queried ?: primaryUrl
        return runCatching {
            val parsed = URI(candidate)
            if (parsed.scheme in listOf("http", "https") && !parsed.host.isNullOrBlank()) {
                "${parsed.scheme}://${parsed.rawAuthority}/"
            } else candidate
        }.getOrDefault(candidate)
    }

    private fun discoverPageIcons(pageUrl: String): List<IconCandidate> {
        val connection = runCatching { URL(pageUrl).openConnection() as HttpURLConnection }.getOrNull() ?: return emptyList()
        val html: String
        val finalUrl: String
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome Mobile Safari/537.36")
            connection.setRequestProperty("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.5")
            if (connection.responseCode !in 200..299) return emptyList()
            finalUrl = connection.url.toString()
            html = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (total < MAX_HTML_BYTES) {
                    val read = input.read(buffer, 0, minOf(buffer.size, MAX_HTML_BYTES - total))
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    total += read
                }
                output.toString(Charsets.UTF_8.name())
            }
        } catch (_: Exception) {
            return emptyList()
        } finally {
            connection.disconnect()
        }

        val links = mutableListOf<IconCandidate>()
        val linkTags = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
        val attribute = Regex("""([a-zA-Z:-]+)\s*=\s*["']([^"']*)["']""")
        for (tag in linkTags.findAll(html)) {
            val attrs = attribute.findAll(tag.value).associate {
                it.groupValues[1].lowercase(Locale.ROOT) to it.groupValues[2].trim()
            }
            val rel = attrs["rel"].orEmpty().lowercase(Locale.ROOT)
            if (!("icon" in rel || "apple-touch-icon" in rel)) continue
            val href = attrs["href"]?.takeIf { it.isNotBlank() } ?: continue
            val type = attrs["type"].orEmpty().lowercase(Locale.ROOT)
            val isPngWebp = type.contains("image/png") || type.contains("image/webp") ||
                href.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT).let { it.endsWith(".png") || it.endsWith(".webp") }
            if (!isPngWebp || href.startsWith("data:", true)) continue
            val resolved = runCatching { URI(finalUrl).resolve(href).toString() }.getOrNull() ?: continue
            if (!resolved.startsWith("https://") && !resolved.startsWith("http://")) continue
            val sizes = attrs["sizes"].orEmpty()
            val maxSize = Regex("(\\d+)x(\\d+)", RegexOption.IGNORE_CASE).findAll(sizes)
                .mapNotNull { it.groupValues[1].toIntOrNull()?.coerceAtMost(2048) }
                .maxOrNull() ?: 0
            val touch = "apple-touch-icon" in rel
            val score = (if (touch) 5000 else 1000) + maxSize * 10 + (if (type.contains("image/webp")) 2 else 1)
            links += IconCandidate(resolved, score)
        }
        return links.sortedByDescending { it.score }.distinctBy { it.url }
    }

    private fun fetchBytes(urlValue: String, accept: String, maxBytes: Int): ByteArray? {
        val connection = runCatching { URL(urlValue).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome Mobile Safari/537.36")
            connection.setRequestProperty("Accept", accept)
            if (connection.responseCode !in 200..299) return null
            val contentType = connection.contentType.orEmpty().lowercase(Locale.ROOT)
            if (contentType.contains("text/html") || contentType.contains("image/svg") || contentType.contains("application/json")) return null
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (total < maxBytes) {
                    val read = input.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    total += read
                }
                output.toByteArray().takeIf { it.isNotEmpty() }
            }
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun decodeOriginalImage(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions(bounds.outWidth, bounds.outHeight))
    }

    private fun decodeOptions(width: Int, height: Int) = BitmapFactory.Options().apply {
        // Retain original favicon dimensions (including PNG/WebP transparency). Only
        // exceptionally large custom artwork is sampled to keep memory bounded.
        var sample = 1
        while (width / sample > 1024 || height / sample > 1024) sample *= 2
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inScaled = false
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
}
