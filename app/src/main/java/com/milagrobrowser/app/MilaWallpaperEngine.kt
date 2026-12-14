package com.milagrobrowser.app

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.toColorInt
import java.io.File

/** One resolver for dashboard, profile start pages, previews and the WebView home bridge. */
internal object MilaWallpaperEngine {
    private const val CUSTOM_PREFIX = "custom:"
    private val customName = Regex("wallpaper_[A-Za-z0-9_-]+\\.webp")

    enum class Kind { PLAIN, PHOTO, GRADIENT, CUSTOM_PROFILE, CUSTOM_APP }

    data class Resolved(
        val id: String,
        val kind: Kind,
        val profileId: String? = null,
        val fileName: String? = null,
        val gradient: MilaWallpaper? = null
    ) {
        val isPlain: Boolean get() = kind == Kind.PLAIN
        val isGradient: Boolean get() = kind == Kind.GRADIENT
        val isImage: Boolean get() = kind == Kind.PHOTO || kind == Kind.CUSTOM_PROFILE || kind == Kind.CUSTOM_APP
    }

    fun safeCustomFileName(value: String): Boolean = customName.matches(value)

    fun resolve(
        context: Context,
        privateSession: Boolean,
        profileId: String?,
        profileSelection: String?,
        appSelection: String
    ): Resolved {
        if (privateSession) return Resolved("", Kind.PLAIN)
        val profileValue = profileSelection.orEmpty()
        if (profileValue.isNotBlank()) {
            candidate(context, profileValue, profileId)?.let { return it }
        }
        return candidate(context, appSelection, null) ?: Resolved("", Kind.PLAIN)
    }

    private fun candidate(context: Context, raw: String, profileId: String?): Resolved? {
        val value = raw.trim()
        if (value.isBlank() || value == "plain") return Resolved(value, Kind.PLAIN)
        MilaWallpapers.find(value)?.let { return Resolved(value, Kind.GRADIENT, gradient = it) }
        if (MilaWallpapers.isPhotoPreset(value)) return Resolved(value, Kind.PHOTO)
        if (value.startsWith(CUSTOM_PREFIX)) {
            val name = value.removePrefix(CUSTOM_PREFIX)
            if (!safeCustomFileName(name)) return null
            val folder = if (profileId.isNullOrBlank()) appDirectory(context) else profileDirectory(context, profileId)
            val file = File(folder, name)
            if (!file.isFile || file.length() !in 1..(8L * 1024L * 1024L)) return null
            return Resolved(value, if (profileId.isNullOrBlank()) Kind.CUSTOM_APP else Kind.CUSTOM_PROFILE,
                profileId = profileId, fileName = name)
        }
        return null
    }

    fun profileDirectory(context: Context, profileId: String): File =
        File(File(context.filesDir, "ProfileWallpapers"), profileId).apply { mkdirs() }

    fun appDirectory(context: Context): File = File(context.filesDir, "AppWallpapers").apply { mkdirs() }

    fun file(context: Context, wallpaper: Resolved): File? = when (wallpaper.kind) {
        Kind.CUSTOM_PROFILE -> wallpaper.fileName?.let { File(profileDirectory(context, wallpaper.profileId.orEmpty()), it) }
        Kind.CUSTOM_APP -> wallpaper.fileName?.let { File(appDirectory(context), it) }
        else -> null
    }

    /** Validated URL understood by the profile WebView's asset loader and home.js. */
    fun webPath(wallpaper: Resolved): String = when (wallpaper.kind) {
        Kind.PHOTO -> MilaWallpapers.assetPath(wallpaper.id).orEmpty()
        Kind.CUSTOM_PROFILE -> "/profile-wallpapers/${android.net.Uri.encode(wallpaper.profileId.orEmpty())}/${android.net.Uri.encode(wallpaper.fileName.orEmpty())}"
        Kind.CUSTOM_APP -> "/app-wallpapers/${android.net.Uri.encode(wallpaper.fileName.orEmpty())}"
        else -> ""
    }

    fun title(context: Context, wallpaper: Resolved): String = when (wallpaper.kind) {
        Kind.PLAIN -> "Plain"
        Kind.GRADIENT -> wallpaper.gradient?.title ?: "Gradient"
        Kind.PHOTO -> MilaWallpapers.photoTitle(wallpaper.id) ?: "Photo"
        Kind.CUSTOM_PROFILE, Kind.CUSTOM_APP -> "Uploaded photo"
    }

    /** Native dashboard background uses the same three-stop catalog and selected asset as WebView home. */
    fun nativeBackground(context: Context, palette: Palette, wallpaper: Resolved): Drawable {
        wallpaper.gradient?.let { gradient ->
            return MilaSurfaceEngine.wallpaperGradient(context,
                intArrayOf(gradient.start.toColorInt(), gradient.middle.toColorInt(), gradient.end.toColorInt()))
        }
        if (!wallpaper.isImage) return palette.material3Colors.background.toDrawable()
        val bitmap = runCatching {
            val options = BitmapFactory.Options().apply { inSampleSize = 2; inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888 }
            when (wallpaper.kind) {
                Kind.PHOTO -> context.assets.open("wallpapers/${wallpaper.id}.webp").use { BitmapFactory.decodeStream(it, null, options) }
                Kind.CUSTOM_PROFILE, Kind.CUSTOM_APP -> file(context, wallpaper)?.takeIf(File::isFile)
                    ?.let { BitmapFactory.decodeFile(it.absolutePath, options) }
                else -> null
            }
        }.getOrNull() ?: return palette.material3Colors.background.toDrawable()
        val base = bitmap.toDrawable(context.resources).apply { gravity = android.view.Gravity.FILL }
        val veilColor = if (palette.isDark) Color.rgb(20, 28, 35) else Color.rgb(224, 230, 237)
        val veil = veilColor.toDrawable().apply { alpha = if (palette.isDark) 96 else 112 }
        return LayerDrawable(arrayOf(base, veil))
    }

}
