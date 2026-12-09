package com.milagrobrowser.app

data class MilaWallpaper(
    val id: String,
    val title: String,
    val start: String,
    val end: String,
    val middle: String = end
)

object MilaWallpapers {
    // Photo presets and gradients are kept in one catalog for Settings, dashboard
    // previews and every profile's start page.
    val photos = listOf(
        "wp_01" to "Deep Teal", "wp_02" to "Blue Hour", "wp_03" to "Violet",
        "wp_04" to "Warm Ember", "wp_05" to "Forest", "wp_06" to "Lagoon",
        "wp_07" to "Orchid", "wp_08" to "Sandstone"
    )

    fun isPhotoPreset(id: String): Boolean = photos.any { it.first == id }
    fun photoTitle(id: String): String? = photos.firstOrNull { it.first == id }?.second
    fun assetPath(id: String): String? = id.takeIf(::isPhotoPreset)?.let { "/assets/wallpapers/$it.webp" }

    // Each preset uses three coordinated stops, with no raster work or runtime blur.
    val gradients = listOf(
        MilaWallpaper("grad_01", "Aurora", "#0F766E", "#4338CA", "#0EA5E9"),
        MilaWallpaper("grad_02", "Candy", "#EC4899", "#8B5CF6", "#F472B6"),
        MilaWallpaper("grad_03", "Sunset", "#F97316", "#9333EA", "#DB2777"),
        MilaWallpaper("grad_04", "Ocean", "#0284C7", "#0F766E", "#14B8A6"),
        MilaWallpaper("grad_05", "Lavender", "#6D28D9", "#C084FC", "#DBEAFE"),
        MilaWallpaper("grad_06", "Forest", "#14532D", "#16A34A", "#A3E635"),
        MilaWallpaper("grad_07", "Berry", "#BE123C", "#7C3AED", "#DB2777"),
        MilaWallpaper("grad_08", "Skyline", "#1D4ED8", "#0EA5E9", "#38BDF8"),
        MilaWallpaper("grad_09", "Peach", "#EA580C", "#FB923C", "#FBCFE8"),
        MilaWallpaper("grad_10", "Mint", "#047857", "#34D399", "#A7F3D0"),
        MilaWallpaper("grad_11", "Midnight", "#050816", "#312E81", "#164E63"),
        MilaWallpaper("grad_12", "Sand", "#92400E", "#D97706", "#FDE68A"),
        MilaWallpaper("grad_13", "Electric", "#4F46E5", "#06B6D4", "#A855F7"),
        MilaWallpaper("grad_14", "Flame", "#B91C1C", "#F97316", "#FACC15"),
        MilaWallpaper("grad_15", "Lagoon", "#155E75", "#0891B2", "#2DD4BF"),
        MilaWallpaper("grad_16", "Orchid", "#701A75", "#C026D3", "#F0ABFC"),
        MilaWallpaper("grad_17", "Graphite", "#111827", "#334155", "#64748B"),
        MilaWallpaper("grad_18", "Prism", "#2563EB", "#A21CAF", "#EA580C")
    )

    fun find(id: String): MilaWallpaper? = gradients.firstOrNull { it.id == id }
}
