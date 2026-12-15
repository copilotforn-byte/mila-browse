package com.milagrobrowser.app

import com.milagrobrowser.core.BrowserTabSwitcherPolicy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ProfileImportResult(
    val bookmarks: Int = 0,
    val history: Int = 0,
    val quickLinks: Int = 0,
    val scripts: Int = 0,
    val blockedPermissions: Int = 0
)

/**
 * Portable Mila-managed profile data. WebView cookies, passwords, local storage and
 * downloaded file contents are deliberately excluded; those belong to Android WebView
 * and DownloadManager rather than this app-level profile backup.
 */
object ProfileDataTransfer {
    private const val FORMAT = "mila-browser-profile"
    private const val VERSION = 1
    private const val MAX_FILE_CHARS = 16_000_000
    private const val MAX_HISTORY = 120
    private const val MAX_LINKS = 24
    private const val MAX_SCRIPTS = 100
    private const val MAX_SCRIPT_CHARS = 50_000

    fun exportJson(context: Context, profileId: String): String {
        require(Profiles.all(context).any { it.id == profileId }) { "Profile does not exist." }
        val options = BrowserSettingsEngine.readProfile(context, profileId)
        val profile = Profiles.all(context).first { it.id == profileId }
        val settings = JSONObject().apply {
            put("javaScript", options.javaScript)
            put("desktopMode", options.desktopMode)
            put("blockTrackers", options.blockTrackers)
            put("loadImages", options.loadImages)
            put("acceptCookies", options.acceptCookies)
            put("thirdPartyCookies", options.thirdPartyCookies)
            put("allowPopups", options.allowPopups)
            put("safeBrowsing", options.safeBrowsing)
            put("allowAutoplay", options.allowAutoplay)
            put("zoomControls", options.zoomControls)
            put("textZoom", options.textZoom)
            put("fontFamilyPreset", BrowserFontCatalog.normalize(options.fontFamilyPreset))
            put("customUserAgent", options.customUserAgent.take(512))
            put("userAgentPreset", options.userAgentPreset)
            put("cacheMode", options.cacheMode)
            put("searchEngine", options.searchEngine)
            put("searchSuggestions", options.searchSuggestions)
            put("restoreLastSession", options.restoreLastSession)
            put("useSystemAutofill", options.useSystemAutofill)
            put("translationLanguage", options.translationLanguage)
            put("blockedHosts", options.blockedHosts.take(4096))
            put("customCss", options.customCss.take(12_000))
            put("darkWebPages", options.darkWebPages)
            put("homeWallpaper", options.homeWallpaper.takeUnless { it.startsWith("custom:") }.orEmpty())
            put("reduceMotion", options.reduceMotion)
            put("removeTransitions", options.removeTransitions)
            put("removeVisualEffects", options.removeVisualEffects)
            put("lightweightPages", options.lightweightPages)
            put("disableWebsiteCss", options.disableWebsiteCss)
            put("toolbarStyle", options.toolbarStyle)
            put("toolbarHeightDp", options.toolbarHeightDp)
            put("toolbarIconSizeDp", options.toolbarIconSizeDp)
            put("toolbarRadiusDp", options.toolbarRadiusDp)
            put("tabPreviewHeightDp", options.tabPreviewHeightDp)
            put("tabPreviewWidthDp", options.tabPreviewWidthDp)
            put("gradientPreset", options.gradientPreset)
            put("tintStrengthIndex", options.tintStrengthIndex)
            put("tabSwitcherLayout", options.tabSwitcherLayout)
            put("tabSortOrder", options.tabSortOrder)
            put("showTabDomain", options.showTabDomain)
            put("toolbarUi", JSONObject().apply {
                listOf("toolbar_layout", "more_position", "toolbar_dock_position").forEach { key ->
                    BrowserSettingsEngine.profileUiStringOverride(context, profileId, key)?.let { value ->
                        put(key, value)
                    }
                }
                listOf("back", "forward", "tabs", "home", "new_tab").forEach { button ->
                    BrowserSettingsEngine.profileUiBooleanOverride(context, profileId, "toolbar_button_$button")?.let { value ->
                        put("toolbar_button_$button", value)
                    }
                }
            })
        }

        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("exportedAt", System.currentTimeMillis())
            .put("profile", JSONObject()
                .put("title", profile.title)
                .put("colorIndex", profile.colorIndex)
            )
            .put("settings", settings)
            .put("bookmarks", JSONObject(BookmarkFoldersStore.exportJson(context, profileId)))
            .put("history", JSONArray().apply {
                Profiles.historyEntries(context, profileId).take(MAX_HISTORY).forEach { item ->
                    put(JSONObject()
                        .put("url", item.url)
                        .put("title", item.title)
                        .put("time", item.time))
                }
            })
            .put("quickLinks", JSONArray().apply {
                Profiles.quickLinks(context, profileId).take(MAX_LINKS).forEach { item ->
                    put(JSONObject().put("title", item.title).put("url", item.url))
                }
            })
            .put("scripts", JSONArray().apply {
                UserScriptStore.all(context, profileId).take(MAX_SCRIPTS).forEach { script ->
                    put(JSONObject()
                        .put("name", script.name.take(100))
                        .put("matches", JSONArray(script.matches.take(32)))
                        .put("excludes", JSONArray(script.excludes.take(32)))
                        .put("code", script.code.take(MAX_SCRIPT_CHARS))
                        .put("description", script.description.take(500))
                        .put("runAt", UserScriptStore.normalizeRunAt(script.runAt))
                        .put("enabled", script.enabled))
                }
            })
            .put("blockedSitePermissions", JSONArray().apply {
                SitePermissionStore.entries(context, profileId)
                    .filterNot { it.allowed }
                    .forEach { item ->
                        put(JSONObject()
                            .put("origin", item.origin)
                            .put("capability", item.capability))
                    }
            })
        val backup = root.toString(2)
        require(backup.length <= MAX_FILE_CHARS) { "This profile backup is larger than the supported file size." }
        return backup
    }

    fun importJson(
        context: Context,
        profileId: String,
        raw: String,
        replaceExisting: Boolean
    ): ProfileImportResult {
        require(raw.length in 1..MAX_FILE_CHARS) { "The backup file is empty or too large." }
        require(Profiles.all(context).any { it.id == profileId }) { "Profile does not exist." }
        val root = JSONObject(raw)
        require(root.optString("format") == FORMAT) { "This is not a Mila Browse profile backup." }
        require(root.optInt("version", -1) == VERSION) { "This backup version is not supported." }

        val settings = root.optJSONObject("settings")
        if (settings != null) {
            importSettings(context, profileId, settings)
            importToolbarUi(context, profileId, settings.optJSONObject("toolbarUi"), replaceExisting)
        } else if (replaceExisting) {
            BrowserSettingsEngine.clearProfileUiOverrides(context, profileId)
        }

        val bookmarkPayload = root.optJSONObject("bookmarks")
        var bookmarkCount = 0
        if (bookmarkPayload != null) {
            val bookmarkJson = bookmarkPayload.toString()
            bookmarkCount = if (replaceExisting) {
                BookmarkFoldersStore.replaceJson(context, profileId, bookmarkJson)
            } else {
                BookmarkFoldersStore.importJson(context, profileId, bookmarkJson)
            }
        } else if (replaceExisting) {
            BookmarkFoldersStore.replaceJson(context, profileId, JSONObject()
                .put("version", 2).put("folders", JSONArray()).put("bookmarks", JSONArray()).toString())
        }

        val historyArray = root.optJSONArray("history") ?: JSONArray()
        if (replaceExisting) Profiles.clearHistory(context, profileId)
        var historyCount = 0
        for (index in 0 until historyArray.length().coerceAtMost(MAX_HISTORY)) {
            val item = historyArray.optJSONObject(index) ?: continue
            val url = validWebUrl(item.optString("url")) ?: continue
            Profiles.addHistory(context, profileId, url, item.optString("title").take(160))
            historyCount++
        }

        val quickArray = root.optJSONArray("quickLinks") ?: JSONArray()
        val incomingLinks = ArrayList<Profiles.QuickLink>()
        for (index in 0 until quickArray.length().coerceAtMost(MAX_LINKS)) {
            val item = quickArray.optJSONObject(index) ?: continue
            val url = validWebUrl(item.optString("url")) ?: continue
            incomingLinks += Profiles.QuickLink(item.optString("title").take(32).ifBlank { url }, url)
        }
        val currentLinks = if (replaceExisting) emptyList() else Profiles.quickLinks(context, profileId)
        val mergedLinks = (incomingLinks + currentLinks)
            .distinctBy { it.url }
            .take(MAX_LINKS)
        Profiles.saveQuickLinks(context, profileId, mergedLinks)

        val scriptArray = root.optJSONArray("scripts") ?: JSONArray()
        if (replaceExisting) UserScriptStore.clear(context, profileId)
        var scriptsCount = 0
        for (index in 0 until scriptArray.length().coerceAtMost(MAX_SCRIPTS)) {
            val item = scriptArray.optJSONObject(index) ?: continue
            val code = item.optString("code").take(MAX_SCRIPT_CHARS)
            if (code.isBlank()) continue
            val matches = item.optJSONArray("matches").toStringValues(32).filter(UserScriptStore::validMatch)
            if (matches.isEmpty()) continue
            val excludes = item.optJSONArray("excludes").toStringValues(32).filter(UserScriptStore::validMatch)
            // Imported scripts are disabled until the profile owner reviews and enables them.
            UserScriptStore.save(context, profileId, UserScript(
                id = UUID.randomUUID().toString(),
                name = item.optString("name").take(100).ifBlank { "Imported script" },
                matches = matches,
                excludes = excludes,
                code = code,
                enabled = false,
                description = item.optString("description").take(500),
                runAt = UserScriptStore.normalizeRunAt(item.optString("runAt"))
            ))
            scriptsCount++
        }

        val permissionArray = root.optJSONArray("blockedSitePermissions") ?: JSONArray()
        if (replaceExisting) SitePermissionStore.clearProfile(context, profileId)
        var blockedCount = 0
        for (index in 0 until permissionArray.length()) {
            val item = permissionArray.optJSONObject(index) ?: continue
            val origin = item.optString("origin")
            val capability = item.optString("capability")
            if (SitePermissionStore.normalizeOrigin(origin).isBlank()) continue
            if (capability !in setOf("camera", "microphone", "location", "popups")) continue
            // Only explicit blocks transfer. Permission grants must be approved again
            // on the receiving device and by its Android OS permission manager.
            SitePermissionStore.set(context, profileId, origin, capability, false)
            blockedCount++
        }

        val exportedColor = root.optJSONObject("profile")?.optInt("colorIndex", -1) ?: -1
        if (exportedColor in Palette.ACCENT_NAMES.indices) Profiles.setColor(context, profileId, exportedColor)
        return ProfileImportResult(bookmarkCount, historyCount, mergedLinks.size, scriptsCount, blockedCount)
    }

    private fun importToolbarUi(
        context: Context,
        profileId: String,
        json: JSONObject?,
        replaceExisting: Boolean
    ) {
        if (replaceExisting) BrowserSettingsEngine.clearProfileUiOverrides(context, profileId)
        if (json == null) return
        listOf("toolbar_layout", "more_position", "toolbar_dock_position").forEach { key ->
            if (!json.has(key) || json.isNull(key)) return@forEach
            val value = json.optString(key, "")
            if (BrowserSettingsEngine.isSupportedProfileUiStringValue(key, value)) {
                BrowserSettingsEngine.putProfileUiString(context, profileId, key, value)
            }
        }
        listOf("back", "forward", "tabs", "home", "new_tab").forEach { button ->
            val key = "toolbar_button_$button"
            if (!json.has(key)) return@forEach
            val value = json.opt(key)
            if (value is Boolean) BrowserSettingsEngine.putProfileUiBoolean(context, profileId, key, value)
        }
    }

    private fun importSettings(context: Context, profileId: String, json: JSONObject) {
        val current = BrowserSettingsEngine.readProfile(context, profileId)
        fun bool(key: String, fallback: Boolean) = json.opt(key).takeIf { it is Boolean } as? Boolean ?: fallback
        fun boundedInt(key: String, fallback: Int, min: Int, max: Int) =
            json.optInt(key, fallback).coerceIn(min, max)
        fun boundedString(key: String, fallback: String, max: Int) =
            json.optString(key, fallback).take(max)

        val engine = boundedString("searchEngine", current.searchEngine, 32)
            .takeIf { it in setOf("", "google", "duckduckgo", "brave", "bing", "startpage", "qwant", "ecosia") }
            ?: current.searchEngine
        val preset = boundedString("userAgentPreset", current.userAgentPreset, 64)
            .takeIf { it == "custom" || UserAgentCatalog.presets.any { preset -> preset.id == it } }
            ?: current.userAgentPreset
        val fontFamily = BrowserFontCatalog.normalize(boundedString("fontFamilyPreset", current.fontFamilyPreset, 32))
        val cache = boundedString("cacheMode", current.cacheMode, 32)
            .takeIf { it in setOf("default", "disabled") } ?: current.cacheMode
        val wallpaper = boundedString("homeWallpaper", current.homeWallpaper, 64)
            .takeIf { it.isBlank() || it.matches(Regex("wp_0[1-8]")) || MilaWallpapers.find(it) != null }
            ?: current.homeWallpaper

        BrowserSettingsEngine.saveProfile(context, profileId, current.copy(
            javaScript = bool("javaScript", current.javaScript),
            desktopMode = bool("desktopMode", current.desktopMode),
            blockTrackers = bool("blockTrackers", current.blockTrackers),
            loadImages = bool("loadImages", current.loadImages),
            acceptCookies = bool("acceptCookies", current.acceptCookies),
            thirdPartyCookies = bool("thirdPartyCookies", current.thirdPartyCookies),
            allowPopups = bool("allowPopups", current.allowPopups),
            safeBrowsing = bool("safeBrowsing", current.safeBrowsing),
            allowAutoplay = bool("allowAutoplay", current.allowAutoplay),
            zoomControls = bool("zoomControls", current.zoomControls),
            textZoom = boundedInt("textZoom", current.textZoom, 50, 200),
            fontFamilyPreset = fontFamily,
            customUserAgent = boundedString("customUserAgent", current.customUserAgent, 512),
            userAgentPreset = preset,
            cacheMode = cache,
            searchEngine = engine,
            searchSuggestions = bool("searchSuggestions", current.searchSuggestions),
            restoreLastSession = bool("restoreLastSession", current.restoreLastSession),
            useSystemAutofill = bool("useSystemAutofill", current.useSystemAutofill),
            translationLanguage = LanguageCatalog.normalize(boundedString("translationLanguage", current.translationLanguage, 16)),
            blockedHosts = boundedString("blockedHosts", current.blockedHosts, 4096),
            customCss = boundedString("customCss", current.customCss, 12_000),
            darkWebPages = bool("darkWebPages", current.darkWebPages),
            homeWallpaper = wallpaper,
            reduceMotion = bool("reduceMotion", current.reduceMotion),
            removeTransitions = bool("removeTransitions", current.removeTransitions),
            removeVisualEffects = bool("removeVisualEffects", current.removeVisualEffects),
            lightweightPages = bool("lightweightPages", current.lightweightPages),
            disableWebsiteCss = bool("disableWebsiteCss", current.disableWebsiteCss),
            toolbarStyle = boundedString("toolbarStyle", current.toolbarStyle, 16)
                .takeIf { it in setOf("pill", "raised", "flat") } ?: current.toolbarStyle,
            toolbarHeightDp = boundedInt("toolbarHeightDp", current.toolbarHeightDp, 42, 64),
            toolbarIconSizeDp = boundedInt("toolbarIconSizeDp", current.toolbarIconSizeDp, 24, 42),
            toolbarRadiusDp = boundedInt("toolbarRadiusDp", current.toolbarRadiusDp, 12, 40),
            tabPreviewHeightDp = boundedInt("tabPreviewHeightDp", current.tabPreviewHeightDp, 76, 180),
            tabPreviewWidthDp = boundedInt("tabPreviewWidthDp", current.tabPreviewWidthDp, 112, 240),
            gradientPreset = boundedString("gradientPreset", current.gradientPreset, 24)
                .takeIf { it in setOf("aurora", "vivid", "sunset", "complement", "ocean", "forest", "sunrise", "candy", "twilight", "ember") } ?: current.gradientPreset,
            tintStrengthIndex = boundedInt("tintStrengthIndex", current.tintStrengthIndex, -1, 3),
            tabSwitcherLayout = boundedString("tabSwitcherLayout", current.tabSwitcherLayout, 16)
                .takeIf { it in BrowserTabSwitcherPolicy.layouts } ?: current.tabSwitcherLayout,
            tabSortOrder = boundedString("tabSortOrder", current.tabSortOrder, 16)
                .takeIf { it in BrowserTabSwitcherPolicy.sorts } ?: current.tabSortOrder,
            showTabDomain = bool("showTabDomain", current.showTabDomain)
        ))
    }

    private fun validWebUrl(value: String): String? = value.takeIf {
        it.length <= 4096 && (it.startsWith("https://") || it.startsWith("http://"))
    }

    private fun JSONArray?.toStringValues(limit: Int): List<String> {
        if (this == null) return emptyList()
        return (0 until length().coerceAtMost(limit))
            .mapNotNull { index -> optString(index).takeIf(String::isNotBlank) }
    }
}
