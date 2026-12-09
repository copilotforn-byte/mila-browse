package com.milagrobrowser.app

import androidx.core.net.toUri

data class ProfileSite(val key: String, val label: String, val host: String)

/** Curated raster-favicon sources for profiles. Custom pages can supply any HTTPS host. */
object ProfileIconCatalog {
    val sites = listOf(
        ProfileSite("google", "Google", "google.com"),
        ProfileSite("chatgpt", "ChatGPT", "chatgpt.com"),
        ProfileSite("openai", "OpenAI", "openai.com"),
        ProfileSite("youtube", "YouTube", "youtube.com"),
        ProfileSite("gmail", "Gmail", "mail.google.com"),
        ProfileSite("drive", "Drive", "drive.google.com"),
        ProfileSite("docs", "Docs", "docs.google.com"),
        ProfileSite("maps", "Maps", "maps.google.com"),
        ProfileSite("photos", "Photos", "photos.google.com"),
        ProfileSite("calendar", "Calendar", "calendar.google.com"),
        ProfileSite("meet", "Meet", "meet.google.com"),
        ProfileSite("whatsapp", "WhatsApp", "whatsapp.com"),
        ProfileSite("instagram", "Instagram", "instagram.com"),
        ProfileSite("facebook", "Facebook", "facebook.com"),
        ProfileSite("messenger", "Messenger", "messenger.com"),
        ProfileSite("threads", "Threads", "threads.net"),
        ProfileSite("reddit", "Reddit", "reddit.com"),
        ProfileSite("x", "X", "x.com"),
        ProfileSite("pinterest", "Pinterest", "pinterest.com"),
        ProfileSite("tiktok", "TikTok", "tiktok.com"),
        ProfileSite("snapchat", "Snapchat", "snapchat.com"),
        ProfileSite("linkedin", "LinkedIn", "linkedin.com"),
        ProfileSite("microsoft", "Microsoft", "microsoft.com"),
        ProfileSite("outlook", "Outlook", "outlook.com"),
        ProfileSite("office", "Office", "office.com"),
        ProfileSite("github", "GitHub", "github.com"),
        ProfileSite("gitlab", "GitLab", "gitlab.com"),
        ProfileSite("stackoverflow", "Stack Overflow", "stackoverflow.com"),
        ProfileSite("amazon", "Amazon", "amazon.com"),
        ProfileSite("ebay", "eBay", "ebay.com"),
        ProfileSite("aliexpress", "AliExpress", "aliexpress.com"),
        ProfileSite("netflix", "Netflix", "netflix.com"),
        ProfileSite("disneyplus", "Disney+", "disneyplus.com"),
        ProfileSite("spotify", "Spotify", "spotify.com"),
        ProfileSite("soundcloud", "SoundCloud", "soundcloud.com"),
        ProfileSite("apple", "Apple", "apple.com"),
        ProfileSite("icloud", "iCloud", "icloud.com"),
        ProfileSite("telegram", "Telegram", "telegram.org"),
        ProfileSite("discord", "Discord", "discord.com"),
        ProfileSite("twitch", "Twitch", "twitch.tv"),
        ProfileSite("steam", "Steam", "steampowered.com"),
        ProfileSite("roblox", "Roblox", "roblox.com"),
        ProfileSite("wikipedia", "Wikipedia", "wikipedia.org"),
        ProfileSite("notion", "Notion", "notion.so"),
        ProfileSite("slack", "Slack", "slack.com"),
        ProfileSite("zoom", "Zoom", "zoom.us"),
        ProfileSite("dropbox", "Dropbox", "dropbox.com"),
        ProfileSite("onedrive", "OneDrive", "onedrive.live.com"),
        ProfileSite("canva", "Canva", "canva.com"),
        ProfileSite("figma", "Figma", "figma.com"),
        ProfileSite("wordpress", "WordPress", "wordpress.com"),
        ProfileSite("blogger", "Blogger", "blogger.com"),
        ProfileSite("yahoo", "Yahoo", "yahoo.com"),
        ProfileSite("protonmail", "Proton Mail", "proton.me"),
        ProfileSite("brave", "Brave", "brave.com"),
        ProfileSite("duckduckgo", "DuckDuckGo", "duckduckgo.com"),
        ProfileSite("bing", "Bing", "bing.com"),
        ProfileSite("cloudflare", "Cloudflare", "cloudflare.com"),
        ProfileSite("amazonprime", "Prime Video", "primevideo.com"),
        ProfileSite("bbc", "BBC", "bbc.com"),
        ProfileSite("cnn", "CNN", "cnn.com"),
        ProfileSite("adobe", "Adobe", "adobe.com"),
        ProfileSite("behance", "Behance", "behance.net"),
        ProfileSite("dribbble", "Dribbble", "dribbble.com"),
        ProfileSite("etsy", "Etsy", "etsy.com"),
        ProfileSite("paypal", "PayPal", "paypal.com"),
        ProfileSite("stripe", "Stripe", "stripe.com"),
        ProfileSite("shopify", "Shopify", "shopify.com"),
        ProfileSite("medium", "Medium", "medium.com"),
        ProfileSite("substack", "Substack", "substack.com"),
        ProfileSite("quora", "Quora", "quora.com"),
        ProfileSite("twitch", "Twitch", "twitch.tv"),
        ProfileSite("kick", "Kick", "kick.com"),
        ProfileSite("vimeo", "Vimeo", "vimeo.com"),
        ProfileSite("dailymotion", "Dailymotion", "dailymotion.com"),
        ProfileSite("soundcloud", "SoundCloud", "soundcloud.com"),
        ProfileSite("deezer", "Deezer", "deezer.com"),
        ProfileSite("applemusic", "Apple Music", "music.apple.com"),
        ProfileSite("icloud", "iCloud", "icloud.com"),
        ProfileSite("proton", "Proton", "proton.me"),
        ProfileSite("fastmail", "Fastmail", "fastmail.com"),
        ProfileSite("salesforce", "Salesforce", "salesforce.com"),
        ProfileSite("trello", "Trello", "trello.com"),
        ProfileSite("asana", "Asana", "asana.com"),
        ProfileSite("notioncalendar", "Notion Calendar", "calendar.notion.so"),
        ProfileSite("linear", "Linear", "linear.app"),
        ProfileSite("atlassian", "Atlassian", "atlassian.com"),
        ProfileSite("jira", "Jira", "atlassian.net"),
        ProfileSite("figjam", "FigJam", "figma.com"),
        ProfileSite("vercel", "Vercel", "vercel.com"),
        ProfileSite("netlify", "Netlify", "netlify.com"),
        ProfileSite("render", "Render", "render.com"),
        ProfileSite("replit", "Replit", "replit.com"),
        ProfileSite("codesandbox", "CodeSandbox", "codesandbox.io"),
        ProfileSite("npm", "npm", "npmjs.com"),
        ProfileSite("docker", "Docker", "docker.com"),
        ProfileSite("gitbook", "GitBook", "gitbook.com"),
        ProfileSite("medium", "Medium", "medium.com"),
        ProfileSite("booking", "Booking", "booking.com"),
        ProfileSite("airbnb", "Airbnb", "airbnb.com"),
        ProfileSite("uber", "Uber", "uber.com"),
        ProfileSite("bolt", "Bolt", "bolt.eu"),
        ProfileSite("maps", "Maps", "maps.google.com"),
        ProfileSite("notion", "Notion", "notion.so"),
        ProfileSite("coursera", "Coursera", "coursera.org"),
        ProfileSite("udemy", "Udemy", "udemy.com"),
        ProfileSite("khanacademy", "Khan Academy", "khanacademy.org"),
        ProfileSite("duolingo", "Duolingo", "duolingo.com"),
        ProfileSite("figma", "Figma", "figma.com"),
        ProfileSite("perplexity", "Perplexity", "perplexity.ai"),
        ProfileSite("claude", "Claude", "claude.ai"),
        ProfileSite("gemini", "Gemini", "gemini.google.com"),
        ProfileSite("huggingface", "Hugging Face", "huggingface.co"),
        ProfileSite("huggingchat", "HuggingChat", "huggingface.co/chat"),
        ProfileSite("mistral", "Mistral", "mistral.ai"),
        ProfileSite("deepseek", "DeepSeek", "deepseek.com")
    ).distinct()

    private fun canonicalIconHost(value: String): String = value.trim().lowercase().removePrefix("https://")
        .removePrefix("http://").removePrefix("www.").substringBefore('/').substringBefore(':').trimEnd('.')

    // The same host may be listed under multiple aliases; expose it only once.
    val uniqueSites = sites.distinctBy { it.key.lowercase() }
        .distinctBy { canonicalIconHost(it.host) }
    val keys = uniqueSites.map { it.key }
    val labels = uniqueSites.map { it.label }

    private val legacyMap = mapOf(
        "sparkles" to "chatgpt", "globe" to "google", "chat" to "chatgpt", "code" to "github",
        "briefcase" to "microsoft", "book" to "wikipedia", "shopping" to "amazon", "play" to "youtube",
        "music" to "spotify", "heart" to "instagram", "star" to "google", "home" to "google",
        "school" to "wikipedia", "suitcase" to "microsoft", "gamepad" to "discord", "image" to "instagram",
        "mail" to "gmail", "calendar" to "calendar", "compass" to "maps", "folder" to "drive",
        "figjam" to "figma", "proton" to "protonmail", "huggingchat" to "huggingface",
        "✦" to "chatgpt", "✧" to "chatgpt", "☆" to "google", "◉" to "whatsapp",
        "◎" to "instagram", "◈" to "google", "☾" to "google", "☀" to "google",
        "▶" to "youtube", "✉" to "gmail", "f" to "facebook", "r" to "reddit"
    )

    fun normalize(key: String): String = when {
        key.startsWith("vector:") && AndroidVectorCatalog.find(key.removePrefix("vector:")) != null -> key
        key in keys -> key
        legacyMap.containsKey(key) -> legacyMap.getValue(key)
        else -> "google"
    }

    fun label(key: String): String {
        val normalized = normalize(key)
        if (normalized.startsWith("vector:")) return AndroidVectorCatalog.find(normalized.removePrefix("vector:"))
            ?.name.orEmpty().removePrefix("ic_").replace('_', ' ').replaceFirstChar { it.uppercase() }
        return uniqueSites.firstOrNull { it.key == normalized }?.label ?: "Google"
    }

    fun vectorDrawable(key: String): Int? = key.takeIf { it.startsWith("vector:") }
        ?.removePrefix("vector:")?.let(AndroidVectorCatalog::resource)
    fun host(key: String): String = uniqueSites.firstOrNull { it.key == normalize(key) }?.host ?: "google.com"

    /** Google S2 serves downloaded PNG favicons instead of a site's inline SVG. */
    private fun preferredArtworkHost(rawHost: String): String = rawHost.lowercase().removePrefix("www.")

    fun faviconUrl(key: String): String =
        if (vectorDrawable(key) != null) "" else faviconUrlForHost(preferredArtworkHost(host(key)))

    fun faviconUrlForPage(rawUrl: String): String? {
        val parsed = runCatching { rawUrl.toUri() }.getOrNull() ?: return null
        val host = parsed.host?.lowercase()?.removePrefix("www.")?.takeIf { it.contains('.') } ?: return null
        return faviconUrlForHost(preferredArtworkHost(host))
    }

    fun faviconUrlForHost(host: String): String = "https://$host/apple-touch-icon.png"

    fun suggestedForTitle(title: String): String {
        val value = title.lowercase()
        return uniqueSites.firstOrNull { it.label.lowercase() in value || it.key in value }?.key ?: when {
            "video" in value -> "youtube"
            "mail" in value -> "gmail"
            "photo" in value || "picture" in value -> "photos"
            "shop" in value || "store" in value -> "amazon"
            "music" in value -> "spotify"
            "code" in value || "dev" in value -> "github"
            else -> "google"
        }
    }

    fun drawable(@Suppress("UNUSED_PARAMETER") key: String): Int = R.drawable.ic_globe
}
