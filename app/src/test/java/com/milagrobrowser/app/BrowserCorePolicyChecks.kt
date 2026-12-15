package com.milagrobrowser.app

import com.milagrobrowser.core.*

private fun candidate(id: String, recency: Long, live: Boolean = true) =
    RendererTabCandidate(id, recency, live)

/** Standalone checks intentionally use Kotlin's built-in check() and no test framework. */
fun main() {
    run {
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = listOf(candidate("a", 5), candidate("b", 4), candidate("c", 3)),
            selectedTabId = "a",
            requestedWarmTabs = 0,
            configuredWarmTabs = 5
        )
        check(plan.warmBackgroundTabIds.isEmpty())
        check(plan.evictColdTabIds == setOf("b", "c"))
        check(plan.effectiveWarmLimit == 0)
    }
    run {
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = listOf(
                candidate("selected", 100), candidate("old", 10), candidate("newest", 90),
                candidate("middle", 50), candidate("older", 5)
            ),
            selectedTabId = "selected",
            requestedWarmTabs = 2,
            configuredWarmTabs = 4
        )
        check(plan.warmBackgroundTabIds == setOf("newest", "middle"))
        check(plan.evictColdTabIds == setOf("old", "older"))
        check(plan.effectiveWarmLimit == 2)
    }
    run {
        val candidates = (0..8).map { candidate("tab$it", it.toLong()) }
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = candidates,
            selectedTabId = "tab8",
            requestedWarmTabs = 8,
            configuredWarmTabs = 9,
            maximumBackgroundTabs = 5
        )
        check(plan.effectiveWarmLimit == 5)
        check(plan.warmBackgroundTabIds.size == 5)
        check("tab8" !in plan.evictColdTabIds)
    }
    run {
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = listOf(candidate("selected", 10), candidate("warm-record", 9, live = false), candidate("live-cold", 1)),
            selectedTabId = "selected",
            requestedWarmTabs = 1,
            configuredWarmTabs = 1
        )
        // Cold records do not occupy renderer slots; the live background page stays warm.
        check(plan.warmBackgroundTabIds == setOf("live-cold"))
        check(plan.evictColdTabIds.isEmpty())
    }
    run {
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = listOf(candidate("selected", 10), candidate("cold-only", 9, live = false)),
            selectedTabId = "selected",
            requestedWarmTabs = 5,
            configuredWarmTabs = 5
        )
        check(plan.warmBackgroundTabIds.isEmpty())
        check(plan.evictColdTabIds.isEmpty())
    }
    check(MilaBrowserLimits.MAX_PROFILES == 20)
    check(MilaBrowserLimits.MAX_TABS_PER_PROFILE == 20)
    check(MilaBrowserLimits.MAX_WARM_BACKGROUND_TABS == 5)
    check(StarterProfilePolicy.shouldCreateChatGPT(0, 20))
    check(StarterProfilePolicy.shouldCreateChatGPT(19, 20))
    check(!StarterProfilePolicy.shouldCreateChatGPT(20, 20))
    check(!StarterProfilePolicy.shouldCreateChatGPT(0, 0))
    check(!StarterProfilePolicy.shouldCreateChatGPT(-1, 20))
    run {
        val plan = BrowserRendererPoolPolicy.plan(
            tabs = listOf(candidate("a", 1)),
            selectedTabId = "a",
            requestedWarmTabs = -2,
            configuredWarmTabs = -1,
            maximumBackgroundTabs = -3
        )
        check(plan.effectiveWarmLimit == 0)
        check(plan.warmBackgroundTabIds.isEmpty())
        check(plan.evictColdTabIds.isEmpty())
    }
    check(!BrowserPopupPolicy.shouldAllow(siteDecision = false, globallyAllowed = true, userGesture = true))
    check(BrowserPopupPolicy.shouldAllow(siteDecision = true, globallyAllowed = false, userGesture = false))
    check(BrowserPopupPolicy.shouldAllow(siteDecision = null, globallyAllowed = false, userGesture = true))
    check(!BrowserPopupPolicy.shouldAllow(siteDecision = null, globallyAllowed = false, userGesture = false))
    check(BrowserPopupPolicy.shouldAllow(siteDecision = null, globallyAllowed = true, userGesture = false))
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(20, 5, 0) == 5) // UI hidden: keep configured tabs.
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(25, 5, 0) == 5) // Future intermediate hidden level.
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(15, 5, 5) == 0) // Running critical.
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(10, 5, 5) == 1) // Running low.
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(40, 5, 5) == 0) // Background pressure.
    check(BrowserMemoryPolicy.warmBackgroundTabsForTrim(5, 3, 5) == 3)  // Moderate/no change above configured cap.
    run {
        val gate = MilaTabCreationGate(220L)
        check(gate.shouldAccept(1_000L))
        check(!gate.shouldAccept(1_080L))
        check(!gate.shouldAccept(1_219L))
        check(gate.shouldAccept(1_220L))
        check(gate.shouldAccept(900L)) // elapsed clock reset/recreated Activity
    }
    check(BrowserAddressPolicy.resolve("192.168.1.1:8080/admin", { it }) == "https://192.168.1.1:8080/admin")
    check(BrowserAddressPolicy.resolve("localhost:3000", { it }) == "https://localhost:3000")
    check(BrowserAddressPolicy.resolve("[::1]:8443", { it }) == "https://[::1]:8443")
    check(BrowserAddressPolicy.resolve("999.999.999.999", { "search:$it" }) == "search:999.999.999.999")
    check(!BrowserAddressPolicy.isWebDestination("file:///etc/passwd"))
    check(!BrowserAddressPolicy.isWebDestination("javascript:alert(1)"))
    check(MilaUiPolicy.accentForeground(0xff000000.toInt()) == 0xffffffff.toInt())
    check(MilaUiPolicy.accentForeground(0xffffffff.toInt()) == 0xff000000.toInt())
    check(MilaUiPolicy.accentForeground(0xffffd54f.toInt()) == 0xff000000.toInt())
    check(MilaUiPolicy.accentForeground(0xff1a237e.toInt()) == 0xffffffff.toInt())
    check(MilaUiPolicy.touchTargetSize(40, largeTargets = false) == 40)
    check(MilaUiPolicy.touchTargetSize(40, largeTargets = true) == 48)
    check(MilaUiPolicy.touchTargetSize(56, largeTargets = true) == 56)
    check(MilaUiPolicy.contrastRatio(0xffffffff.toInt(), 0xff000000.toInt()) == 21.0)
    check(MilaUiPolicy.contrastRatio(
        MilaUiPolicy.ensureContrast(0xff65707c.toInt(), 0xffe9f1f2.toInt()), 0xffe9f1f2.toInt()
    ) >= 4.5)
    check(MilaUiPolicy.ensureContrast(0xff000000.toInt(), 0xffffffff.toInt()) == 0xff000000.toInt())
    run {
        val lightBackground = 0xffeff2f6.toInt()
        val lightSurface = 0xfff7f8fa.toInt()
        val lightElevated = 0xfffbfbfc.toInt()
        val lightField = 0xffe6ebf1.toInt()
        val darkBackground = 0xff1c2026.toInt()
        val darkSurface = 0xff242930.toInt()
        val darkElevated = 0xff2d333c.toInt()
        val darkField = 0xff2b313a.toInt()
        var checkedPalettes = 0
        for (accent in Palette.ACCENTS) {
            val family = MilaColorEngine.accentTriad(accent)
            check(family.primary == accent)
            check(family.secondary != family.primary)
            check(family.tertiary != family.primary)
            check((family.secondary ushr 24) == 0xff)
            check((family.tertiary ushr 24) == 0xff)
            for (tintIndex in 0..3) {
                val tint = MilaColorEngine.tintStrength(tintIndex)
                val surfaceTint = 0.025f + tint * 0.31f
                val fieldTint = 0.04f + tint * 0.39f
                val lightAccentSurface = MilaColorEngine.blend(lightSurface, accent, 0.10f + tint * 0.44f)
                val darkAccentSurface = MilaColorEngine.blend(0xff22272e.toInt(), accent, 0.12f + tint * 0.42f)
                for (highContrast in listOf(false, true)) {
                    val light = Palette(
                        background = MilaColorEngine.blend(lightBackground, accent, 0.02f + tint * 0.14f),
                        surface = MilaColorEngine.blend(lightSurface, accent, surfaceTint),
                        elevated = MilaColorEngine.blend(lightElevated, family.secondary, surfaceTint * 0.84f),
                        text = 0xff1f262e.toInt(),
                        muted = if (highContrast) 0xff424b56.toInt() else 0xff65707c.toInt(),
                        outline = if (highContrast) 0xff97a2ae.toInt()
                            else MilaColorEngine.blend(0xffd8dee5.toInt(), family.secondary, tint * 0.28f),
                        accent = accent, accentSoft = lightAccentSurface,
                        field = MilaColorEngine.blend(lightField, accent, fieldTint),
                        danger = 0xffb83744.toInt(), isDark = false,
                        secondaryAccent = family.secondary, accentEnd = family.tertiary
                    )
                    val lightRoles = light.material3Colors
                    for ((foreground, background) in listOf(
                        lightRoles.onPrimary to lightRoles.primary,
                        lightRoles.onPrimaryContainer to lightRoles.primaryContainer,
                        lightRoles.onSecondary to lightRoles.secondary,
                        lightRoles.onSecondaryContainer to lightRoles.secondaryContainer,
                        lightRoles.onTertiary to lightRoles.tertiary,
                        lightRoles.onTertiaryContainer to lightRoles.tertiaryContainer,
                        lightRoles.onError to lightRoles.error,
                        lightRoles.onErrorContainer to lightRoles.errorContainer,
                        lightRoles.onSurface to lightRoles.surface,
                        lightRoles.onSurfaceVariant to lightRoles.surface,
                        lightRoles.onBackground to lightRoles.background
                    )) {
                        val ratio = MilaUiPolicy.contrastRatio(foreground, background)
                        check(ratio >= 4.5) {
                            "Light accent ${accent.toUInt().toString(16)} tint=$tintIndex HC=$highContrast contrast=$ratio"
                        }
                    }

                    for (amoled in listOf(false, true)) {
                        val dark = Palette(
                            background = if (amoled) 0xff000000.toInt()
                                else MilaColorEngine.blend(darkBackground, accent, 0.025f + tint * 0.12f),
                            surface = MilaColorEngine.blend(
                                if (amoled) 0xff14171c.toInt() else darkSurface, accent, surfaceTint
                            ),
                            elevated = MilaColorEngine.blend(
                                if (amoled) 0xff191d23.toInt() else darkElevated, family.secondary, surfaceTint * 0.88f
                            ),
                            text = 0xffedf0f4.toInt(),
                            muted = if (highContrast) 0xffdde2ea.toInt() else 0xffaeb7c2.toInt(),
                            outline = if (highContrast) 0xff7e8b99.toInt()
                                else MilaColorEngine.blend(0xff414b57.toInt(), family.secondary, tint * 0.30f),
                            accent = accent, accentSoft = darkAccentSurface,
                            field = MilaColorEngine.blend(
                                if (amoled) 0xff1a1e24.toInt() else darkField, accent, fieldTint
                            ),
                            danger = 0xffff858b.toInt(), isDark = true,
                            secondaryAccent = family.secondary, accentEnd = family.tertiary
                        )
                        val darkRoles = dark.material3Colors
                        for ((foreground, background) in listOf(
                            darkRoles.onPrimary to darkRoles.primary,
                            darkRoles.onPrimaryContainer to darkRoles.primaryContainer,
                            darkRoles.onSecondary to darkRoles.secondary,
                            darkRoles.onSecondaryContainer to darkRoles.secondaryContainer,
                            darkRoles.onTertiary to darkRoles.tertiary,
                            darkRoles.onTertiaryContainer to darkRoles.tertiaryContainer,
                            darkRoles.onError to darkRoles.error,
                            darkRoles.onErrorContainer to darkRoles.errorContainer,
                            darkRoles.onSurface to darkRoles.surface,
                            darkRoles.onSurfaceVariant to darkRoles.surface,
                            darkRoles.onBackground to darkRoles.background
                        )) {
                            val ratio = MilaUiPolicy.contrastRatio(foreground, background)
                            check(ratio >= 4.5) {
                                "Dark accent ${accent.toUInt().toString(16)} tint=$tintIndex HC=$highContrast AMOLED=$amoled contrast=$ratio"
                            }
                        }
                        checkedPalettes++
                    }
                }
            }
        }
        check(checkedPalettes == 448)
    }
    run {
        val neutralLight = 0xfff7f8fa.toInt()
        val neutralDark = 0xff242930.toInt()
        val softLight = 0xffe6ebf1.toInt()
        val softDark = 0xff2b313a.toInt()
        for (accent in Palette.ACCENTS) {
            val palette = Palette(
                background = 0xffeff2f6.toInt(), surface = neutralLight, elevated = 0xfffbfbfc.toInt(),
                text = 0xff1f262e.toInt(), muted = 0xff65707c.toInt(), outline = 0xffd8dee5.toInt(),
                accent = accent, accentSoft = 0xffd6e9e5.toInt(), field = softLight,
                danger = 0xffb83744.toInt(), isDark = false,
                secondaryAccent = 0xff006977.toInt(), accentEnd = 0xff3949ab.toInt()
            )
            val roles = palette.material3Colors
            check(MilaUiPolicy.contrastRatio(roles.onPrimary, roles.primary) >= 4.5)
            check(MilaUiPolicy.contrastRatio(roles.onPrimaryContainer, roles.primaryContainer) >= 4.5)
            check(MilaUiPolicy.contrastRatio(roles.onSecondary, roles.secondary) >= 4.5)
            check(MilaUiPolicy.contrastRatio(roles.onSecondaryContainer, roles.secondaryContainer) >= 4.5)
            check(MilaUiPolicy.contrastRatio(roles.onTertiary, roles.tertiary) >= 4.5)
            check(MilaUiPolicy.contrastRatio(roles.onTertiaryContainer, roles.tertiaryContainer) >= 4.5)
            check(roles.surface == neutralLight && roles.surfaceVariant == softLight)

            val darkPalette = palette.copy(
                background = 0xff1c2026.toInt(), surface = neutralDark, elevated = 0xff2d333c.toInt(),
                text = 0xffedf0f4.toInt(), muted = 0xffaeb7c2.toInt(), outline = 0xff414b57.toInt(),
                accentSoft = 0xff28534d.toInt(), field = softDark, danger = 0xffffb4ab.toInt(), isDark = true
            )
            val darkRoles = darkPalette.material3Colors
            check(MilaUiPolicy.contrastRatio(darkRoles.onPrimary, darkRoles.primary) >= 4.5)
            check(MilaUiPolicy.contrastRatio(darkRoles.onPrimaryContainer, darkRoles.primaryContainer) >= 4.5)
            check(MilaUiPolicy.contrastRatio(darkRoles.onError, darkRoles.error) >= 4.5)
            check(MilaUiPolicy.contrastRatio(darkRoles.onSurfaceVariant, darkRoles.surface) >= 4.5)
        }
    }
    run {
        val typeSizes = MilaTypographyRole.entries.map(MilaTypographySystem::sizeSp)
        check(typeSizes.size == 15)
        check(MilaTypographySystem.resolveWeight(14f, bold = false, accessibilityBold = false) == MilaFontWeight.REGULAR)
        check(MilaTypographySystem.resolveWeight(12f, bold = false, accessibilityBold = false) == MilaFontWeight.MEDIUM)
        check(MilaTypographySystem.resolveWeight(14f, bold = false, accessibilityBold = true) == MilaFontWeight.BOLD)
        check(MilaTypographySystem.resolveWeight(14f, bold = true, accessibilityBold = false) == MilaFontWeight.BOLD)
        check(MilaTypographySystem.sizeSp(MilaTypographyRole.DISPLAY_LARGE) >
            MilaTypographySystem.sizeSp(MilaTypographyRole.HEADLINE_LARGE))
        check(MilaTypographySystem.sizeSp(MilaTypographyRole.HEADLINE_LARGE) >
            MilaTypographySystem.sizeSp(MilaTypographyRole.TITLE_LARGE))
        check(MilaTypographySystem.sizeSp(MilaTypographyRole.TITLE_LARGE) >
            MilaTypographySystem.sizeSp(MilaTypographyRole.BODY_LARGE))
        check(MilaTypographySystem.sizeSp(MilaTypographyRole.BODY_LARGE) >
            MilaTypographySystem.sizeSp(MilaTypographyRole.LABEL_LARGE))
    }
    run {
        check(MilaAdaptiveLayoutPolicy.sizeClass(599) == MilaWindowSizeClass.COMPACT)
        check(MilaAdaptiveLayoutPolicy.sizeClass(600) == MilaWindowSizeClass.MEDIUM)
        check(MilaAdaptiveLayoutPolicy.sizeClass(839) == MilaWindowSizeClass.MEDIUM)
    check(AdaptiveWindowPolicy.sizeClass(599) == AdaptiveWindowClass.COMPACT)
    check(AdaptiveWindowPolicy.sizeClass(600) == AdaptiveWindowClass.MEDIUM)
    check(AdaptiveWindowPolicy.sizeClass(839) == AdaptiveWindowClass.MEDIUM)
    check(AdaptiveWindowPolicy.sizeClass(840) == AdaptiveWindowClass.EXPANDED)
    check(MilaAdaptiveLayoutPolicy.profileAppsColumns(599) == 5)
    check(MilaAdaptiveLayoutPolicy.profileAppsColumns(600) == 7)
    check(MilaAdaptiveLayoutPolicy.profileAppsColumns(840) == 8)
    check(MilaAdaptiveLayoutPolicy.profileAppsColumns(1100) == 9)
    check(MilaAdaptiveLayoutPolicy.profileIconPickerColumns(439) == 5)
    check(MilaAdaptiveLayoutPolicy.profileIconPickerColumns(440) == 6)
    check(MilaAdaptiveLayoutPolicy.isNarrowBrowser(379))
    check(!MilaAdaptiveLayoutPolicy.isNarrowBrowser(380))
    check(MilaAdaptiveLayoutPolicy.tabSwitcherColumns(349) == 1)
    check(MilaAdaptiveLayoutPolicy.tabSwitcherColumns(350) == 2)
    check(MilaAdaptiveLayoutPolicy.tabSwitcherColumns(720) == 3)
        check(MilaAdaptiveLayoutPolicy.sizeClass(840) == MilaWindowSizeClass.EXPANDED)
        check(MilaAdaptiveLayoutPolicy.contentMaxWidthDp(480) == 600)
        check(MilaAdaptiveLayoutPolicy.contentMaxWidthDp(720) == 840)
        check(MilaAdaptiveLayoutPolicy.contentMaxWidthDp(1080) == 1200)
        check(MilaAdaptiveLayoutPolicy.horizontalInsetDp(480) == 16)
        check(MilaAdaptiveLayoutPolicy.horizontalInsetDp(720) == 24)
        check(MilaAdaptiveLayoutPolicy.horizontalInsetDp(1080) == 32)
        check(MilaAdaptiveLayoutPolicy.profileGridColumns(480) == 3)
        check(MilaAdaptiveLayoutPolicy.profileGridColumns(720) == 4)
        check(MilaAdaptiveLayoutPolicy.profileGridColumns(1080) == 5)
        check(BrowserLayoutPolicy.resolve(480, 800, false, false).profileGridColumns == 3)
        check(BrowserLayoutPolicy.resolve(720, 900, false, false).profileGridColumns == 4)
        check(BrowserLayoutPolicy.resolve(1080, 900, false, false).profileGridColumns == 5)
        check(BrowserLayoutPolicy.resolve(1080, 900, true, true).profileGridColumns == 7)
        check(MilaSettingsPolicy.useNavigationRail(599).not())
        check(MilaSettingsPolicy.useNavigationRail(600))
        for (role in MilaIconRole.entries) {
            val metrics = MilaIconSystem.metrics(role)
            check(metrics.cornerRatio == MilaIconSystem.ROUNDED_SQUARE_RATIO)
            check(metrics.touchTargetDp >= MilaIconSystem.MIN_TOUCH_TARGET_DP)
            check(metrics.glyphDp > 0)
        }
        check(kotlin.math.abs(MilaIconSystem.cornerRadiusDp(40f) - 9.4f) < 0.001f)
        check(kotlin.math.abs(MilaIconSystem.cornerRadiusDp(22f) - 5.17f) < 0.001f)
        check(MilaDesignTokens.StateLayer.PRESSED == 0.12f)
        check(MilaUiPolicy.touchTargetSize(40, false) == 40)
        check(MilaUiPolicy.touchTargetSize(48, true) == 48)
        check(MilaUiPolicy.touchTargetSize(40, true) == 48)
    }
    run {
        val video = "android.webkit.resource.VIDEO_CAPTURE"
        val audio = "android.webkit.resource.AUDIO_CAPTURE"
        val unknown = "android.webkit.resource.SCREEN_CAPTURE"
        check(MilaSitePermissionEngine.mediaRequest(listOf(video)).let { it.isSupported && it.capabilities == setOf("camera") })
        check(MilaSitePermissionEngine.mediaRequest(listOf(audio)).let { it.isSupported && it.capabilities == setOf("microphone") })
        check(MilaSitePermissionEngine.mediaRequest(listOf(video, audio)).let { it.isSupported && it.capabilities == setOf("camera", "microphone") })
        check(!MilaSitePermissionEngine.mediaRequest(listOf(unknown)).isSupported)
        check(!MilaSitePermissionEngine.mediaRequest(emptyList()).isSupported)
        check(MilaSitePermissionEngine.rememberedDecision(false, listOf(true)) == MilaSitePermissionEngine.RememberedDecision.ALLOW)
        check(MilaSitePermissionEngine.rememberedDecision(false, listOf(false)) == MilaSitePermissionEngine.RememberedDecision.BLOCK)
        check(MilaSitePermissionEngine.rememberedDecision(false, listOf(true, null)) == MilaSitePermissionEngine.RememberedDecision.ASK)
        check(MilaSitePermissionEngine.rememberedDecision(false, listOf(true, false)) == MilaSitePermissionEngine.RememberedDecision.BLOCK)
        check(MilaSitePermissionEngine.rememberedDecision(true, listOf(true)) == MilaSitePermissionEngine.RememberedDecision.ASK)
        check(MilaSitePermissionEngine.locationDecision(true, true) == null)
        check(MilaSitePermissionEngine.locationDecision(false, false) == false)
        check(MilaSitePermissionEngine.shouldRemember(false) && !MilaSitePermissionEngine.shouldRemember(true))
        check(MilaSitePermissionEngine.requiredAndroidPermissions(setOf("camera", "microphone")) ==
            listOf(android.Manifest.permission.CAMERA, android.Manifest.permission.RECORD_AUDIO))
        check(MilaSitePermissionEngine.missingAndroidPermissions(
            setOf("camera", "microphone"), setOf(android.Manifest.permission.CAMERA)
        ) == listOf(android.Manifest.permission.RECORD_AUDIO))
    }
    run {
        check(MilaProfileContentEngine.isWebUrl("https://example.com/path"))
        check(MilaProfileContentEngine.isWebUrl("HTTP://example.com/path"))
        check(!MilaProfileContentEngine.isWebUrl("file:///data/file.html"))
        check(!MilaProfileContentEngine.isWebUrl("https://"))
        check(!MilaProfileContentEngine.isWebUrl("https://example.com:invalid/"))
        check(MilaProfileContentEngine.quickLinkIdentity("https://www.example.com:443/a/") == "https://example.com/a")
        check(MilaProfileContentEngine.quickLinkIdentity("http://example.com:80/") == "http://example.com/")
        check(MilaProfileContentEngine.quickLinkIdentity("HTTPS://EXAMPLE.COM:443/a?x=1#part") == "https://example.com/a?x=1")
        check(MilaProfileContentEngine.quickLinkIdentity("https://example.com/a?x=2") != MilaProfileContentEngine.quickLinkIdentity("https://example.com/a?x=1"))
    }
    run {
        check(MilaAuthNavigationPolicy.requiresSystemBrowser("https://accounts.google.com/o/oauth2/v2/auth?client_id=x"))
        check(MilaAuthNavigationPolicy.requiresSystemBrowser("https://accounts.google.com/signin/oauth/chooseaccount"))
        check(MilaAuthNavigationPolicy.requiresSystemBrowser("https://accounts.google.com/v3/signin/identifier"))
        check(MilaAuthNavigationPolicy.requiresSystemBrowser("https://google.com/o/oauth2/auth"))
        check(!MilaAuthNavigationPolicy.requiresSystemBrowser("https://accounts.google.com.evil.example/o/oauth2/auth"))
        check(!MilaAuthNavigationPolicy.requiresSystemBrowser("https://example.com/o/oauth2/auth"))
        check(MilaAuthNavigationPolicy.requiresSystemBrowser("https://accounts.google.com/ServiceLogin"))
        check(!MilaAuthNavigationPolicy.requiresSystemBrowser("https://recaptcha.net/recaptcha/api2/anchor"))
        check(!MilaAuthNavigationPolicy.requiresSystemBrowser("https://challenges.cloudflare.com/turnstile"))
        check(!MilaAuthNavigationPolicy.requiresSystemBrowser("javascript:location.href='https://accounts.google.com/o/oauth2/auth'"))
    }
    run {
        check(MilaDownloadEngine.isHttpUrl("https://example.com/file.apk"))
        check(MilaDownloadEngine.isHttpUrl("HTTP://example.com/archive.zip"))
        check(!MilaDownloadEngine.isHttpUrl("file:///sdcard/file.apk"))
        check(!MilaDownloadEngine.isHttpUrl("javascript:alert(1)"))
        check(!MilaDownloadEngine.isHttpUrl("https://"))
        check(!MilaDownloadEngine.isHttpUrl("https://example.com/file name.apk"))
        check(MilaDownloadEngine.requiresLegacyStoragePermission(28, permissionGranted = false))
        check(!MilaDownloadEngine.requiresLegacyStoragePermission(28, permissionGranted = true))
        check(!MilaDownloadEngine.requiresLegacyStoragePermission(29, permissionGranted = false))
        check(!MilaDownloadEngine.requiresLegacyStoragePermission(35, permissionGranted = false))
        val pending = android.app.DownloadManager.STATUS_PENDING
        val running = android.app.DownloadManager.STATUS_RUNNING
        val paused = android.app.DownloadManager.STATUS_PAUSED
        val complete = android.app.DownloadManager.STATUS_SUCCESSFUL
        val failed = android.app.DownloadManager.STATUS_FAILED
        check(MilaDownloadEngine.isActive(pending))
        check(MilaDownloadEngine.isActive(running))
        check(MilaDownloadEngine.isActive(paused))
        check(!MilaDownloadEngine.isActive(complete))
        check(!MilaDownloadEngine.isActive(failed))
        check(MilaDownloadEngine.matchesFilter(pending, MilaDownloadFilter.ACTIVE))
        check(MilaDownloadEngine.matchesFilter(paused, MilaDownloadFilter.ACTIVE))
        check(MilaDownloadEngine.matchesFilter(complete, MilaDownloadFilter.COMPLETED))
        check(MilaDownloadEngine.matchesFilter(failed, MilaDownloadFilter.FAILED))
        check(!MilaDownloadEngine.matchesFilter(complete, MilaDownloadFilter.FAILED))
        check(MilaDownloadEngine.isRetryable(paused) && MilaDownloadEngine.isRetryable(failed))
        check(MilaDownloadFilter.entries == listOf(
            MilaDownloadFilter.ALL, MilaDownloadFilter.ACTIVE,
            MilaDownloadFilter.COMPLETED, MilaDownloadFilter.FAILED
        ))
        check(MilaDownloadEngine.progressPercent(0, 100) == 0)
        check(MilaDownloadEngine.progressPercent(50, 100) == 50)
        check(MilaDownloadEngine.progressPercent(1, 3) == 33)
        check(MilaDownloadEngine.progressPercent(10, 3) == 100)
        check(MilaDownloadEngine.progressPercent(Long.MAX_VALUE - 1, Long.MAX_VALUE) == 100)
        check(MilaDownloadEngine.progressPercent(20, 0) == 0)
        check(MilaDownloadEngine.progressPercent(20, -1) == 0)
        check(MilaDownloadEngine.needsCredentialCleanup("SID=abc"))
        check(!MilaDownloadEngine.needsCredentialCleanup(""))
        check(!MilaDownloadEngine.needsCredentialCleanup(null))
        val safeRequest = MilaBrowserDownloadRequest(
            sourceTabId = "tab-a", url = "https://example.com/file.bin", userAgent = "UA",
            referer = "https://example.com/", mimeType = "application/octet-stream",
            contentDisposition = null, fileName = "file.bin", cookieHeader = "SECRET=session-cookie"
        )
        check(!safeRequest.toString().contains("SECRET"))
        check(safeRequest.toString().contains("tab-a"))
    }
    run {
        check(MilaBrowserSessionEngine.normalizedActiveIndex(-1, 0) == 0)
        check(MilaBrowserSessionEngine.normalizedActiveIndex(-1, 1) == 0)
        check(MilaBrowserSessionEngine.normalizedActiveIndex(0, 20) == 0)
        check(MilaBrowserSessionEngine.normalizedActiveIndex(19, 20) == 19)
        check(MilaBrowserSessionEngine.normalizedActiveIndex(20, 20) == 19)
        check(MilaBrowserSessionEngine.normalizedActiveIndex(Int.MAX_VALUE, 20) == 19)
        check(MilaBrowserSessionEngine.validTabIndexes(emptyList()).isEmpty())
        check(MilaBrowserSessionEngine.validTabIndexes(listOf("https://a", "", "https://b")) == listOf(0, 2))
        check(MilaBrowserSessionEngine.validTabIndexes(List(24) { "https://$it.example" }) == (0 until 20).toList())
    }
    check(MilaDesignScalePolicy.densityScale(0) == 0.90f)
    check(MilaDesignScalePolicy.densityScale(1) == 1f)
    check(MilaDesignScalePolicy.densityScale(2) == 1.08f)
    check(MilaDesignTokens.Radius.CARD == MilaSurfaceEngine.RADIUS_CARD_DP)
    check(MilaDesignTokens.Radius.ROUNDED_SQUARE_RATIO == MilaSurfaceEngine.ROUNDED_SQUARE_RADIUS_RATIO)
    check(MilaDesignTokens.Size.MIN_TOUCH_TARGET == 48)
    check(BrowserSuggestionPolicy.shouldShow(true, privateSession = false, addressFocused = true))
    check(!BrowserSuggestionPolicy.shouldShow(false, privateSession = false, addressFocused = true))
    check(!BrowserSuggestionPolicy.shouldShow(true, privateSession = true, addressFocused = true))
    check(!BrowserSuggestionPolicy.shouldShow(true, privateSession = false, addressFocused = false))
    check(BrowserAddressPolicy.resolve("https://example.com/path?q=a", { it }) == "https://example.com/path?q=a")
    check(BrowserAddressPolicy.resolve("example.com/path", { it }) == "https://example.com/path")
    check(BrowserAddressPolicy.resolve("www.example.org", { it }) == "https://www.example.org")
    check(BrowserAddressPolicy.resolve("mila browse") { "search:$it" } == "search:mila browse")
    check(BrowserAddressPolicy.resolve("javascript:alert(1)", { it }) == "javascript:alert(1)")
    check(BrowserAddressPolicy.resolve("intent://open#Intent;scheme=https;end", { it }) == "intent://open#Intent;scheme=https;end")
    check(BrowserAddressPolicy.resolve("https://", { it }) == "https://")
    check(BrowserAddressPolicy.resolve("", { it }) == null)
    check(BrowserAddressPolicy.isWebDestination("https://example.com"))
    check(BrowserAddressPolicy.isWebDestination("http://localhost:8080"))
    check(!BrowserAddressPolicy.isWebDestination("javascript:alert(1)"))
    check(!BrowserAddressPolicy.isWebDestination("intent://open#Intent;scheme=https;end"))
    check(!BrowserAddressPolicy.isWebDestination("https://"))
    check(SearchEngineCatalog.normalize("duckduckgo") == "duckduckgo")
    check(SearchEngineCatalog.normalize("custom") == SearchEngineCatalog.DEFAULT_ID)
    check(SearchEngineCatalog.normalizeOverride("custom").isEmpty())
    check(SearchEngineCatalog.label("brave") == "Brave")
    check(SearchEngineCatalog.url("brave", "mila browse & tabs") == "https://search.brave.com/search?q=mila%20browse%20%26%20tabs")
    check(SearchEngineCatalog.url("unsupported", "hello") == "https://www.google.com/search?q=hello")
    check(MilaProfileStorageEngine.resolve(null, nativeWasAssigned = false, nativeAvailable = true) ===
        MilaProfileStorageEngine.Route.NamedWebViewProfile)
    check(MilaProfileStorageEngine.resolve(4, nativeWasAssigned = false, nativeAvailable = true) ==
        MilaProfileStorageEngine.Route.IsolatedProcess(4))
    check(MilaProfileStorageEngine.resolve(null, nativeWasAssigned = false, nativeAvailable = false) ==
        MilaProfileStorageEngine.Route.IsolatedProcess(null))
    check(MilaProfileStorageEngine.resolve(null, nativeWasAssigned = true, nativeAvailable = true) ===
        MilaProfileStorageEngine.Route.NamedWebViewProfile)
    check(runCatching { MilaProfileStorageEngine.resolve(4, nativeWasAssigned = true, nativeAvailable = true) }.isFailure)
    check(runCatching { MilaProfileStorageEngine.resolve(null, nativeWasAssigned = true, nativeAvailable = false) }.isFailure)
    check(MilaProfileStorageEngine.ownsProcessSlot(4, currentProcessSlot = 4, assignedProfileSlot = 4))
    check(!MilaProfileStorageEngine.ownsProcessSlot(4, currentProcessSlot = 4, assignedProfileSlot = 3))
    check(!MilaProfileStorageEngine.ownsProcessSlot(4, currentProcessSlot = 3, assignedProfileSlot = 4))
    check(!MilaProfileStorageEngine.ownsProcessSlot(21, currentProcessSlot = 21, assignedProfileSlot = 21))
    // Slot zero is the first valid isolated WebView process and must not be treated
    // as an unset/false value by either the route or process-name resolver.
    check(ProfileProcessSlots.activityClassName(0) == "com.milagrobrowser.app.ProfileBrowserSlot00Activity")
    check(ProfileProcessSlots.processSuffixForName("com.milagrobrowser.app:web_profile_00") == "mila_profile_00")
    check(MilaProfileStorageEngine.ownsProcessSlot(0, currentProcessSlot = 0, assignedProfileSlot = 0))
    check(!MilaProfileStorageEngine.ownsProcessSlot(0, currentProcessSlot = null, assignedProfileSlot = 0))
    check(MilaProfileStorageEngine.resolve(0, nativeWasAssigned = false, nativeAvailable = true) ==
        MilaProfileStorageEngine.Route.IsolatedProcess(0))
    run {
        check(MilaProfileStorageEngine.resolve(0, nativeWasAssigned = false, nativeAvailable = true) ==
            MilaProfileStorageEngine.Route.IsolatedProcess(0))
        check(runCatching {
            MilaProfileStorageEngine.resolve(4, nativeWasAssigned = true, nativeAvailable = true)
        }.isFailure)
    }
    check(MilaProfileStorageEngine.mayFallbackFromUnassignedNamedProfile(nativeWasAssigned = false, existingSlot = null))
    check(!MilaProfileStorageEngine.mayFallbackFromUnassignedNamedProfile(nativeWasAssigned = true, existingSlot = null))
    check(!MilaProfileStorageEngine.mayFallbackFromUnassignedNamedProfile(nativeWasAssigned = false, existingSlot = 0))
    check(!MilaProfileStorageEngine.mayFallbackFromUnassignedNamedProfile(
        nativeWasAssigned = false, existingSlot = null, namedProfileExists = true
    ))
    check(!MilaProfileStorageEngine.namedProfileExists(emptyList(), "profile-a"))
    check(MilaProfileStorageEngine.namedProfileExists(listOf("default", "profile-a"), "profile-a"))
    check(!MilaProfileStorageEngine.namedProfileExists(listOf("profile-ab"), "profile-a"))
    check(!MilaProfileStorageEngine.namedProfileExists(listOf("profile-a"), ""))
    run {
        check(MilaProfileStorageEngine.resolveBrowserEntry(
            privateSession = true, requestedSlot = -1, existingSlot = null,
            nativeWasAssigned = false, nativeAvailable = true
        ) === MilaProfileStorageEngine.Route.NamedWebViewProfile)
        check(MilaProfileStorageEngine.resolveBrowserEntry(
            privateSession = true, requestedSlot = -1, existingSlot = null,
            nativeWasAssigned = false, nativeAvailable = false
        ) == MilaProfileStorageEngine.Route.IsolatedProcess(null))
        check(MilaProfileStorageEngine.resolveBrowserEntry(
            privateSession = false, requestedSlot = -1, existingSlot = null,
            nativeWasAssigned = false, nativeAvailable = true
        ) === MilaProfileStorageEngine.Route.NamedWebViewProfile)
        check(MilaProfileStorageEngine.resolveBrowserEntry(
            privateSession = false, requestedSlot = -1, existingSlot = 4,
            nativeWasAssigned = false, nativeAvailable = true
        ) == MilaProfileStorageEngine.Route.IsolatedProcess(4))
        check(MilaProfileStorageEngine.resolveBrowserEntry(
            privateSession = false, requestedSlot = 4, existingSlot = 4,
            nativeWasAssigned = false, nativeAvailable = true
        ) == MilaProfileStorageEngine.Route.IsolatedProcess(4))
        check(runCatching {
            MilaProfileStorageEngine.resolveBrowserEntry(
                privateSession = false, requestedSlot = 3, existingSlot = 4,
                nativeWasAssigned = false, nativeAvailable = true
            )
        }.isFailure)
        check(runCatching {
            MilaProfileStorageEngine.resolveBrowserEntry(
                privateSession = false, requestedSlot = 4, existingSlot = null,
                nativeWasAssigned = true, nativeAvailable = true
            )
        }.isFailure)
        check(runCatching {
            MilaProfileStorageEngine.resolveBrowserEntry(
                privateSession = false, requestedSlot = 4, existingSlot = null,
                nativeWasAssigned = false, nativeAvailable = true
            )
        }.isFailure)
        check(runCatching {
            MilaProfileStorageEngine.resolveBrowserEntry(
                privateSession = false, requestedSlot = -1, existingSlot = null,
                nativeWasAssigned = true, nativeAvailable = false
            )
        }.isFailure)
    }
    check(MilaProfileStorageEngine.mayFallbackFromUnassignedNamedProfile(nativeWasAssigned = false, existingSlot = null))
    run {
        class EqualTab(override val sessionId: String) : BrowserTabIdentity {
            override fun equals(other: Any?): Boolean = other is EqualTab
            override fun hashCode(): Int = 1
        }
        val first = EqualTab("first")
        val second = EqualTab("second")
        val session = BrowserTabSession<EqualTab>()
        session.add(first)
        session.add(second)
        session.select(second)
        check(session.remove(second))
        check(session.tabs.size == 1 && session.tabs.single() === first)
        check(session.activeTab == null)
    }
    run {
        data class TestTab(override val sessionId: String) : BrowserTabIdentity
        val first = TestTab("first")
        val second = TestTab("second")
        val replacement = TestTab("first")
        val session = BrowserTabSession<TestTab>()
        session.add(first)
        session.add(second)
        session.select(first)
        check(session.tabs == listOf(first, second))
        check(session.activeTab === first)
        session.replaceAt(0, replacement)
        check(session.activeTab === replacement)
        check(session.tabs[0] === replacement)
        check(runCatching { session.add(TestTab("second")) }.isFailure)
        check(runCatching { session.select(TestTab("outside")) }.isFailure)
        check(session.remove(replacement))
        check(session.activeTab == null)
        check(session.tabs == listOf(second))
    }
    run {
        val gate = BrowserRendererRecoveryGate()
        check(gate.trySchedule("tab-a"))
        check(!gate.trySchedule("tab-a")) // Repeated unresponsive callbacks keep the original deadline.
        check(gate.trySchedule("tab-b"))
        check(gate.complete("tab-a"))
        check(!gate.complete("tab-a"))
        check(gate.trySchedule("tab-a"))
        gate.clear()
        check(gate.trySchedule("tab-a"))
    }
    run {
        class Record : BrowserNavigationRecord {
            override var url = "https://old.example/"
            override var pendingUrl: String? = null
            override var navigationEpoch = 4L
            override var lastSnapshotUrl: String? = url
            override var lastSnapshotEpoch = 4L
            override var stopRequested = false
            override var isLoading = true
            override var progressPercent = 45
            override var rendererUnresponsive = true
            override var cacheFallbackTried = true
            override var cacheFallbackLoad = true
            override var offlineFailedUrl: String? = url
            override var offlineFailedDescription: String? = "offline"
        }
        val machine = BrowserNavigationStateMachine("mila://home", "https://appassets.androidplatform.net/assets/home/index.html", "https://appassets.androidplatform.net/assets/home/")
        val record = Record()
        check(machine.begin(record, "  https://new.example/path  ") == BrowserNavigationDestination.WEBSITE)
        check(record.pendingUrl == "https://new.example/path")
        check(record.navigationEpoch == 5L && record.lastSnapshotUrl == null && record.lastSnapshotEpoch == -1L)
        check(!record.isLoading && !record.stopRequested && !record.rendererUnresponsive)
        check(!record.cacheFallbackTried && !record.cacheFallbackLoad)
        check(record.offlineFailedUrl == null && record.offlineFailedDescription == null)
        check(machine.pageStarted(record, "https://new.example/path"))
        check(record.isLoading && record.progressPercent == 0 && record.pendingUrl == null)
        check(machine.requestStop(record))
        check(!machine.requestStop(record))
        check(machine.pageFinished(record))
        check(!record.isLoading && record.stopRequested && record.progressPercent == 100)
        machine.beginReload(record)
        check(record.navigationEpoch == 6L && record.isLoading && !record.stopRequested)
        check(!record.rendererUnresponsive && record.progressPercent == 0)
        check(!record.cacheFallbackTried && !record.cacheFallbackLoad)
        machine.beginHistoryNavigation(record)
        check(record.navigationEpoch == 7L)
        check(record.isLoading && !record.stopRequested)
        check(!record.rendererUnresponsive && record.progressPercent == 0)
        check(!record.cacheFallbackTried && !record.cacheFallbackLoad)
        machine.beginCacheFallback(record, "https://new.example/path")
        check(record.navigationEpoch == 8L)
        check(record.pendingUrl == "https://new.example/path")
        check(record.isLoading && !record.stopRequested && record.progressPercent == 0)
        check(record.cacheFallbackTried && record.cacheFallbackLoad)
        check(record.offlineFailedUrl == null && record.offlineFailedDescription == null)
        check(!machine.pageFinished(record))
        check(!record.isLoading && !record.stopRequested && record.progressPercent == 100)
        check(machine.begin(record, "") == BrowserNavigationDestination.HOME)
        check(record.pendingUrl == "mila://home")
        check(machine.isHome("https://appassets.androidplatform.net/assets/home/index.html?v=1"))
        check(!machine.isHome("https://example.com/"))
    }
    run {
        val phone = BrowserLayoutPolicy.resolve(393, 852, false, false)
        check(phone.windowClass == BrowserWindowClass.COMPACT)
        check(!phone.showHorizontalTabStrip && !phone.desktopInputMode)
        check(phone.profileGridColumns == 3)
        val tablet = BrowserLayoutPolicy.resolve(720, 1000, false, false)
        check(tablet.windowClass == BrowserWindowClass.MEDIUM)
        check(!tablet.showHorizontalTabStrip && tablet.profileGridColumns == 4)
        val wideTouch = BrowserLayoutPolicy.resolve(1024, 768, false, false)
        check(wideTouch.windowClass == BrowserWindowClass.EXPANDED)
        check(wideTouch.showHorizontalTabStrip && !wideTouch.desktopInputMode)
        val desktopAndroid = BrowserLayoutPolicy.resolve(1366, 900, true, true)
        check(desktopAndroid.desktopInputMode)
        check(desktopAndroid.profileGridColumns == 7)
        check(desktopAndroid.maximumContentWidthDp == 1120)
        val externalDisplay = BrowserLayoutPolicy.resolve(1920, 1080, false, true)
        check(externalDisplay.showHorizontalTabStrip && externalDisplay.desktopInputMode)
        val shortPhone = BrowserLayoutPolicy.resolve(412, 690, false, false)
        check(shortPhone.compactControls)
        val profileApps = ProfileLayoutEngine.resolve("apps", 360, 800)
        check(profileApps.style == "apps" && profileApps.appsStyle && profileApps.columns == 5)
        check(profileApps.itemHeightDp == 72 && profileApps.iconSizeDp == 34)
        val profileGrid = ProfileLayoutEngine.resolve("grid", 360, 800)
        check(profileGrid.style == "grid" && !profileGrid.appsStyle && profileGrid.columns == 3)
        check(profileGrid.iconSizeDp == 42 && profileGrid.itemHeightDp == 104)
        val profileList = ProfileLayoutEngine.resolve("list", 360, 800)
        check(profileList.style == "list" && profileList.listStyle && profileList.columns == 1)
        check(profileList.iconSizeDp == 36 && profileList.itemHeightDp == 62)
        check(ProfileLayoutEngine.next("grid", "apps") == "apps")
        check(ProfileLayoutEngine.next("apps", "apps") == null)
        check(ProfileLayoutEngine.normalize("APP_STYLE") == "apps")
    }
    run {
        val profiles = listOf(
            BrowserProfile("older", "Zeta", 4, createdAt = 100L, lastUsedAt = 300L, openCount = 9L),
            BrowserProfile("newest", "Beta", 2, createdAt = 300L, lastUsedAt = 100L, openCount = 2L),
            BrowserProfile("middle", "Alpha", 1, createdAt = 200L, lastUsedAt = 200L, openCount = 5L),
            BrowserProfile("unused", "Gamma", 0, createdAt = 400L, lastUsedAt = 0L, openCount = 0L)
        )
        check(ProfileSortPolicy.sort(profiles, "newest", emptyList()).map { it.id } == listOf("unused", "newest", "middle", "older"))
        check(ProfileSortPolicy.sort(profiles, "oldest", emptyList()).map { it.id } == listOf("older", "middle", "newest", "unused"))
        check(ProfileSortPolicy.sort(profiles, "az", emptyList()).map { it.title } == listOf("Alpha", "Beta", "Gamma", "Zeta"))
        check(ProfileSortPolicy.sort(profiles, "za", emptyList()).map { it.title } == listOf("Zeta", "Gamma", "Beta", "Alpha"))
        check(ProfileSortPolicy.sort(profiles, "recent", emptyList()).map { it.id } == listOf("older", "middle", "newest", "unused"))
        check(ProfileSortPolicy.sort(profiles, "least_recent", emptyList()).map { it.id } == listOf("unused", "newest", "middle", "older"))
        check(ProfileSortPolicy.sort(profiles, "most_used", emptyList()).map { it.id } == listOf("older", "middle", "newest", "unused"))
        check(ProfileSortPolicy.sort(profiles, "least_used", emptyList()).map { it.id } == listOf("unused", "newest", "middle", "older"))
        check(ProfileSortPolicy.sort(profiles, "color", emptyList()).map { it.id } == listOf("unused", "middle", "newest", "older"))
        check(ProfileSortPolicy.sort(profiles, "manual", listOf("middle", "older", "newest", "unused")).map { it.id } == listOf("middle", "older", "newest", "unused"))
        check(BrowserMenuToolCatalog.all.size == 19)
        check(BrowserMenuToolCatalog.all.map { it.key }.distinct().size == 19)
        check(BrowserMenuToolCatalog.all.all { BrowserMenuToolCatalog.isSupported(it.key) })
        check(!BrowserMenuToolCatalog.isSupported("quick_settings"))
        check(AndroidVectorCatalog.all.isNotEmpty())
        check(AndroidVectorCatalog.all.map { it.name }.distinct().size == AndroidVectorCatalog.all.size)
        check(AndroidVectorCatalog.byName.size == AndroidVectorCatalog.all.size)
        check(AndroidVectorCatalog.byCategory.keys.all { it in AndroidVectorCatalog.categories })
        check(ProfileIconCatalog.normalize("vector:ic_search") == "vector:ic_search")
        check(AndroidVectorCatalog.find("ic_search")?.name == "ic_search")
        check(!ProfileIconCatalog.faviconUrlForHost("example.com").contains("google.com/s2/favicons"))
        AndroidVectorCatalog.categories.forEach { category ->
            val names = AndroidVectorCatalog.byCategory[category].orEmpty().map { it.name }
            check(names == names.sorted())
        }
        check(MilaWallpapers.photos.size == 8)
        check(MilaWallpapers.photos.all { MilaWallpapers.isPhotoPreset(it.first) })
        check(MilaWallpapers.gradients.size == 18)
        check(MilaWallpapers.find("grad_01") != null && MilaWallpapers.find("gradient_missing") == null)
        check(!MilaWallpapers.isPhotoPreset("wp_99"))
        check(BrowserSettingsEngine.supportedGlobalBooleanKeys.size >= 25)
        check(BrowserChromeLayoutPolicy.mode("top") == BrowserChromeLayoutPolicy.Mode.TOP)
        check(BrowserChromeLayoutPolicy.mode("split") == BrowserChromeLayoutPolicy.Mode.SPLIT)
        check(BrowserChromeLayoutPolicy.mode("split_bar") == BrowserChromeLayoutPolicy.Mode.SPLIT)
        check(BrowserChromeLayoutPolicy.mode("bottom") == BrowserChromeLayoutPolicy.Mode.BOTTOM)
        check(BrowserChromeLayoutPolicy.mode("button_bar") == BrowserChromeLayoutPolicy.Mode.BOTTOM)
        check(BrowserChromeLayoutPolicy.dock("top") == BrowserChromeLayoutPolicy.Dock.TOP)
        check(BrowserChromeLayoutPolicy.dock("bottom") == BrowserChromeLayoutPolicy.Dock.BOTTOM)
        check(BrowserChromeLayoutPolicy.dockOnTop("buttons", "top"))
        check(BrowserChromeLayoutPolicy.dockOnTop("split", "top"))
        check(!BrowserChromeLayoutPolicy.dockOnTop("top", "top"))
        check(BrowserChromeLayoutPolicy.bottomInset(24, 520) == 520)
        check(BrowserChromeLayoutPolicy.bottomInset(0, 360) == 360)
        check(BrowserChromeLayoutPolicy.bottomInset(520, 0) == 520)
        check(BrowserChromeLayoutPolicy.softInputAdjustment() == android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        val baselineOptions = BrowserOptions()
        check(!BrowserSettingsEngine.requiresWebViewUpdate(
            baselineOptions, baselineOptions.copy(tabPreviewHeightDp = 96, tabPreviewWidthDp = 128, toolbarHeightDp = 56)
        ))
        check(BrowserSettingsEngine.requiresWebViewUpdate(baselineOptions, baselineOptions.copy(javaScript = false)))
        check(BrowserSettingsEngine.requiresWebViewUpdate(baselineOptions, baselineOptions.copy(textZoom = 110)))
        check(!BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_js", false).javaScript)
        check(!BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_images", false).loadImages)
        check(BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_desktop", true).desktopMode)
        check(BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_dark_pages", true).darkWebPages)
        check(!BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_zoom_controls", false).zoomControls)
        check(BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_popups", true).allowPopups)
        check(BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_autoplay", true).allowAutoplay)
        check(BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_trackers", true).blockTrackers)
        check(!BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_cookies", false).acceptCookies)
        check(!BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_thirdparty", false).thirdPartyCookies)
        check(!BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_safe", false).safeBrowsing)
        check(!BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_reduce_motion", false).reduceMotion)
        check(BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_remove_transitions", true).removeTransitions)
        check(BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_remove_visual_effects", true).removeVisualEffects)
        check(!BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_lightweight_pages", false).lightweightPages)
        check(BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "default_disable_website_css", true).disableWebsiteCss)
        check(!BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "system_autofill", false).useSystemAutofill)
        check(!BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "search_suggestions", false).searchSuggestions)
        check(!BrowserSettingsEngine.applyGlobalBooleanToOptions(baselineOptions, "restore_last_session", false).restoreLastSession)
        check(BrowserSettingsEngine.applyGlobalStringToOptions(baselineOptions, "translation_language", "fr").translationLanguage == "fr")
        check(BrowserSettingsEngine.applyGlobalStringToOptions(baselineOptions, "search_engine", "duckduckgo").searchEngine == "duckduckgo")
        check(BrowserSettingsEngine.applyGlobalIntToOptions(baselineOptions, "default_text_zoom", 125).textZoom == 125)
        check(setOf(
            "confirm_external_links", "open_links_background", "tab_show_domain",
            "restore_last_session", "search_suggestions", "system_autofill",
            "default_js", "default_images", "default_desktop", "default_dark_pages",
            "default_zoom_controls", "default_popups", "default_autoplay",
            "app_animations_enabled", "accessibility_bold_text", "accessibility_high_contrast",
            "accessibility_large_targets", "default_trackers", "default_cookies",
            "default_thirdparty", "default_safe", "web_cache_enabled",
            "default_reduce_motion", "default_remove_transitions", "default_remove_visual_effects",
            "default_lightweight_pages", "default_disable_website_css"
        ).all { it in BrowserSettingsEngine.supportedGlobalBooleanKeys })
        check(setOf(
            "accent_hex", "custom_search_url", "default_cache", "default_custom_user_agent",
            "default_font_family", "default_user_agent", "download_subfolder", "home_wallpaper",
            "link_long_press_action", "more_position", "more_trigger", "profile_long_press_action",
            "profile_view_style", "search_engine", "tab_style", "theme", "toolbar_dock_position", "toolbar_layout", "translation_language"
        ).all { it in BrowserSettingsEngine.supportedGlobalStringKeys })
        check(setOf(
            "accent", "accent_intensity_v3", "app_text_scale", "default_text_zoom", "density",
            "max_tabs", "warm_background_tabs"
        ).all { it in BrowserSettingsEngine.supportedGlobalIntKeys })
        val equalTime = listOf(
            BrowserProfile("id-z", "Same", 0, createdAt = 500L),
            BrowserProfile("id-a", "Same", 0, createdAt = 500L),
            BrowserProfile("id-m", "Same", 0, createdAt = 500L)
        )
        check(ProfileSortPolicy.sort(equalTime, "newest", emptyList()).map { it.id } == listOf("id-a", "id-m", "id-z"))
        check(ProfileSortPolicy.sort(equalTime, "oldest", emptyList()).map { it.id } == listOf("id-a", "id-m", "id-z"))
        check(ProfileSortPolicy.sort(equalTime, "manual", listOf("id-m", "id-a", "id-z")).map { it.id } == listOf("id-m", "id-a", "id-z"))
        check(ProfileOrderPolicy.move(listOf("a", "b", "c", "d"), "a", "c", after = false) == listOf("b", "a", "c", "d"))
        check(ProfileOrderPolicy.move(listOf("a", "b", "c", "d"), "a", "c", after = true) == listOf("b", "c", "a", "d"))
        check(ProfileOrderPolicy.move(listOf("a", "b", "c", "d"), "d", "a", after = false) == listOf("d", "a", "b", "c"))
        check(ProfileOrderPolicy.move(listOf("a", "b", "c"), "b", "b", after = true) == listOf("a", "b", "c"))
        check(ProfileOrderPolicy.move(listOf("a", "b", "c"), "x", "b", after = false) == listOf("a", "b", "c"))
    }
    run {
        check(MilaBackPolicy.resolve(MilaBackPolicy.BrowserState(fullscreen = true, imeVisible = true)) == MilaBackPolicy.Action.HIDE_FULLSCREEN)
        check(MilaBackPolicy.resolve(MilaBackPolicy.BrowserState(imeVisible = true, canGoBack = true)) == MilaBackPolicy.Action.DISMISS_KEYBOARD)
        check(MilaBackPolicy.resolve(MilaBackPolicy.BrowserState(addressFocused = true)) == MilaBackPolicy.Action.CLEAR_ADDRESS_FOCUS)
        check(MilaBackPolicy.resolve(MilaBackPolicy.BrowserState(blockedWhileLoading = true, canGoBack = true)) == MilaBackPolicy.Action.WAIT_FOR_NAVIGATION)
        check(MilaBackPolicy.resolve(MilaBackPolicy.BrowserState(canGoBack = true, isLoading = true)) == MilaBackPolicy.Action.GO_BACK)
        check(MilaBackPolicy.resolve(MilaBackPolicy.BrowserState(isLoading = true)) == MilaBackPolicy.Action.STOP_LOADING)
        check(MilaBackPolicy.resolve(MilaBackPolicy.BrowserState(tabCount = 3)) == MilaBackPolicy.Action.CLOSE_TAB)
        check(MilaBackPolicy.resolve(MilaBackPolicy.BrowserState(privateSession = true, homePage = true)) == MilaBackPolicy.Action.FINISH_PRIVATE)
        check(MilaBackPolicy.resolve(MilaBackPolicy.BrowserState(privateSession = true, homePage = false)) == MilaBackPolicy.Action.LOAD_PRIVATE_HOME)
        check(MilaBackPolicy.resolve(MilaBackPolicy.BrowserState(tabCount = 0)) == MilaBackPolicy.Action.FINISH_EMPTY_WINDOW)
        check(MilaBackPolicy.resolve(MilaBackPolicy.BrowserState()) == MilaBackPolicy.Action.SHOW_PROFILE_DASHBOARD)
        check(MilaBackPolicy.shouldDismissIme(true))
        check(!MilaBackPolicy.shouldDismissIme(false))
        check(BrowserProfileResumePolicy.shouldLoadFallback(null, false, false))
        check(BrowserProfileResumePolicy.shouldLoadFallback("about:blank", false, false))
        check(!BrowserProfileResumePolicy.shouldLoadFallback("", true, false))
        check(!BrowserProfileResumePolicy.shouldLoadFallback("", false, true))
        check(!BrowserProfileResumePolicy.shouldLoadFallback("https://chatgpt.com/", false, false))
        check(!BrowserProfileResumePolicy.shouldLoadFallback("about:blank", true, true))
        check(BrowserProfileResumePolicy.shouldSnapshotTab("https://example.com", false, false))
        check(BrowserProfileResumePolicy.shouldSnapshotTab("mila://home", false, false))
        check(!BrowserProfileResumePolicy.shouldSnapshotTab("https://example.com", true, false))
        check(!BrowserProfileResumePolicy.shouldSnapshotTab("https://example.com", false, true))
        check(!BrowserProfileResumePolicy.shouldSnapshotTab("", false, false))
    }
    run {
        data class FakeTab(override val sessionId: String) : BrowserTabIdentity
        val engine = MilaBrowserEngine<FakeTab>("mila://home", "https://assets.mila/home", "https://assets.mila/home/", 1, 5)
        val first = FakeTab("tab-1")
        check(engine.canCreateTab())
        check(engine.maximumTabs == 1)
        check(engine.maximumWarmBackgroundTabs == 5)
        engine.add(first)
        check(!engine.canCreateTab())
        check(engine.tabs.size == 1)
        engine.select(first)
        check(engine.tabs.activeTab === first)
        val replacement = FakeTab("tab-1")
        engine.replaceAt(0, replacement)
        check(engine.tabs.activeTab === replacement)
        check(engine.contains(replacement))
        check(!engine.contains(first))
        check(engine.remove(replacement))
        check(engine.tabs.isEmpty)
        check(engine.canCreateTab())
        engine.clear()
        check(engine.tabs.activeTab == null)
    }
    run {
        check(BrowserFontCatalog.normalize("system") == "system")
        check(BrowserFontCatalog.normalize("sans") == "sans")
        check(BrowserFontCatalog.normalize("serif") == "serif")
        check(BrowserFontCatalog.normalize("monospace") == "monospace")
        check(BrowserFontCatalog.normalize("unknown") == "system")
        check(BrowserFontCatalog.label("serif") == "Serif")
    }
    run {
        val narrow = MilaPopupGeometryPolicy.place(
            frameLeft = 0, frameTop = 0, frameRight = 180, frameBottom = 220,
            requestedWidth = 300, requestedHeight = 480,
            anchorLeft = 150, anchorTop = 200, anchorWidth = 36, anchorHeight = 36,
            margin = 12, spacing = 6
        )
        check(narrow.width == 156)
        check(narrow.height == 196)
        check(narrow.left >= 0 && narrow.left + narrow.width <= 180)
        check(narrow.top >= 0 && narrow.top + narrow.height <= 220)
        val tiny = MilaPopupGeometryPolicy.place(
            frameLeft = 8, frameTop = 14, frameRight = 8, frameBottom = 14,
            requestedWidth = 240, requestedHeight = 460,
            anchorLeft = -200, anchorTop = -200, anchorWidth = 40, anchorHeight = 40,
            margin = 12, spacing = 6
        )
        check(tiny.width == 1 && tiny.height == 1)
        check(tiny.left == 8 && tiny.top == 14)
        check(MilaPopupGeometryPolicy.availableWidth(120, 12, 280) == 96)
        check(MilaPopupGeometryPolicy.availableHeight(90, 12, 400) == 66)
        check(MilaPopupGeometryPolicy.availableWidth(0, 12, 280) == 1)
        check(MilaPopupGeometryPolicy.availableHeight(-20, 10, 400) == 1)
    }
    run {
        val optimized = WebsiteOptimizationEngine.script(BrowserOptions(
            lightweightPages = true,
            reduceMotion = true,
            removeTransitions = true,
            removeVisualEffects = true,
            disableWebsiteCss = true
        ))
        check("animation:none!important" in optimized)
        check("transition:none!important" in optimized)
        check("backdrop-filter:none!important" in optimized)
        check("data-mila-css-state" in optimized)
        val standard = WebsiteOptimizationEngine.script(BrowserOptions())
        check("setSheets(false)" in standard)
    }
    run {
        check(BrowserTabLabelPolicy.title("ChatGPT", "chatgpt.com", true) == "ChatGPT")
        check(BrowserTabLabelPolicy.title("", "chatgpt.com", true) == "chatgpt.com")
        check(BrowserTabLabelPolicy.title("", "chatgpt.com", false) == "New tab")
        check(BrowserTabLabelPolicy.stateLabel(false, false, false, "chatgpt.com", true) == "chatgpt.com")
        check(BrowserTabLabelPolicy.stateLabel(false, false, false, "chatgpt.com", false).isEmpty())
        check(BrowserTabLabelPolicy.stateLabel(true, true, false, "chatgpt.com", false) == "Not responding")
        check(BrowserTabLabelPolicy.stateLabel(false, true, false, "chatgpt.com", false) == "Loading")
        check(BrowserTabLabelPolicy.stateLabel(false, false, true, "", false) == "Start page")
    }
    run {
        check(kotlin.math.abs(MilaSurfaceEngine.roundedCornerRadius(100f, 100f) - 23.5f) < 0.01f)
        check(ProfileLayoutEngine.normalize("app_style") == "apps")
        check(ProfileLayoutEngine.normalize("launcher") == "apps")
        check(ProfileLayoutEngine.normalize("rows") == "list")
        check(ProfileLayoutEngine.normalize("unknown") == "grid")
        check(MilaSurfaceEngine.profileIconSizeDp("apps") == 34)
        check(MilaSurfaceEngine.profileIconSizeDp("grid") == 42)
        check(MilaSurfaceEngine.profileIconSizeDp("list") == 36)
        check(MilaSurfaceEngine.QUICK_ACCESS_ICON_SIZE_DP == 38)
        check(kotlin.math.abs(MilaSurfaceEngine.profileIconRadiusPercent() - 23.5f) < 0.01f)
        check(kotlin.math.abs(MilaSurfaceEngine.roundedCornerRadius(100f, 40f) - 9.4f) < 0.01f)
        check(kotlin.math.abs(MilaSurfaceEngine.roundedCornerRadius(40f, 100f) - 9.4f) < 0.01f)
        check(MilaSurfaceEngine.roundedCornerRadius(0f, 100f) == 0f)
    }
    run {
        val enabled = setOf("back", "forward", "tabs", "home", "new_tab")
        val top = BrowserToolbarEngine.resolve("top", enabled, "top", desktopInputMode = false)
        check(top.mode == "top")
        check(top.topButtons == listOf("home", "back", "forward", "tabs", "new_tab"))
        check(top.bottomButtons.isEmpty() && !top.moreAtBottom)
        val topWithBottomMore = BrowserToolbarEngine.resolve("top", enabled, "bottom", desktopInputMode = false)
        check(topWithBottomMore.topButtons == listOf("home", "back", "forward", "tabs", "new_tab"))
        check(topWithBottomMore.bottomButtons.isEmpty() && topWithBottomMore.moreAtBottom)
        val buttonBar = BrowserToolbarEngine.resolve("buttons", enabled, "bottom", desktopInputMode = false)
        check(buttonBar.mode == "buttons" && buttonBar.topButtons.isEmpty())
        check(buttonBar.bottomButtons == listOf("home", "back", "forward", "tabs", "new_tab"))
        check(buttonBar.moreAtBottom && !buttonBar.dockAtTop)
        val topDock = BrowserToolbarEngine.resolve("buttons", enabled, "top", desktopInputMode = false, dockPosition = "top")
        check(topDock.mode == "buttons" && topDock.bottomButtons == buttonBar.bottomButtons && topDock.dockAtTop)
        val topDockBottomMore = BrowserToolbarEngine.resolve("buttons", enabled, "bottom", desktopInputMode = false, dockPosition = "top")
        check(topDockBottomMore.dockAtTop && topDockBottomMore.moreAtBottom)
        val buttonBarWithTopMore = BrowserToolbarEngine.resolve("buttons", enabled, "top", desktopInputMode = false)
        check(buttonBarWithTopMore.bottomButtons == listOf("home", "back", "forward", "tabs", "new_tab"))
        check(!buttonBarWithTopMore.moreAtBottom)
        val alias = BrowserToolbarEngine.resolve("bottom", enabled, "top", desktopInputMode = false)
        check(alias.mode == "buttons" && alias.bottomButtons == buttonBar.bottomButtons)
        val split = BrowserToolbarEngine.resolve("split", enabled, "bottom", desktopInputMode = false)
        check(split.topButtons == listOf("home", "back", "tabs"))
        check(split.bottomButtons == listOf("forward", "new_tab"))
        check(split.moreAtBottom)
        val splitTopDock = BrowserToolbarEngine.resolve("split", enabled, "bottom", false, "top")
        check(splitTopDock.topButtons == listOf("home", "back", "tabs"))
        check(splitTopDock.bottomButtons == listOf("forward", "new_tab"))
        check(splitTopDock.dockAtTop)
        val filtered = BrowserToolbarEngine.resolve("split", setOf("back", "tabs", "new_tab"), "top", false)
        check(filtered.topButtons == listOf("back", "tabs"))
        check(filtered.bottomButtons == listOf("new_tab"))
        val desktop = BrowserToolbarEngine.resolve("buttons", enabled, "bottom", desktopInputMode = true)
        check(desktop.mode == "desktop" && desktop.topButtons == listOf("home", "back", "forward", "tabs", "new_tab"))
        check(desktop.bottomButtons.isEmpty() && !desktop.moreAtBottom && !desktop.dockAtTop)
    }
    run {
        check(MilaColorEngine.shouldUseSystemPalette(30, enabled = true, selectedAccentIndex = 2, systemAccentIndex = 20).not())
        check(MilaColorEngine.shouldUseSystemPalette(31, enabled = true, selectedAccentIndex = 2, systemAccentIndex = 20))
        check(MilaColorEngine.shouldUseSystemPalette(31, enabled = false, selectedAccentIndex = 20, systemAccentIndex = 20))
        check(!MilaColorEngine.shouldUseSystemPalette(30, enabled = false, selectedAccentIndex = 20, systemAccentIndex = 20))
        check(MilaColorEngine.fallbackAccentIndex(20, 20, 5, 20) == 5)
        check(MilaColorEngine.fallbackAccentIndex(4, 20, 5, 20) == 4)
        check(MilaColorEngine.fallbackAccentIndex(20, 20, 99, 20) == 19)
        check(MilaColorEngine.normalizeTintIndex(-1) == 0)
        check(MilaColorEngine.normalizeTintIndex(99) == 3)
        check(MilaColorEngine.tintStrength(0) < MilaColorEngine.tintStrength(1))
        check(MilaColorEngine.tintStrength(1) < MilaColorEngine.tintStrength(2))
        check(MilaColorEngine.tintStrength(2) < MilaColorEngine.tintStrength(3))
        check(MilaColorEngine.tintStrength(0) == 0.10f)
        check(MilaColorEngine.tintStrength(3) == 1.00f)
        check(MilaColorEngine.normalizeTintIndex(3) == 3)
        val seed = Palette.ACCENTS.first()
        check(MilaColorEngine.accentTriad(seed, "vivid") != MilaColorEngine.accentTriad(seed, "aurora"))
        check(MilaColorEngine.accentTriad(seed, "sunset") != MilaColorEngine.accentTriad(seed, "complement"))
        val gradientPresets = listOf("aurora", "vivid", "sunset", "complement", "ocean", "forest", "sunrise", "candy", "twilight", "ember")
        check(gradientPresets.map { preset ->
            MilaColorEngine.accentTriad(seed, preset).let { it.secondary to it.tertiary }
        }.distinct().size == gradientPresets.size)
        check(Palette.ACCENTS.size >= 28)
        check(Palette.DYNAMIC_ACCENT_INDEX == Palette.ACCENTS.size)
        check(Palette.ACCENT_NAMES.last() == "System")
    }
    run {
        check(MilaFaviconPolicy.isUsable(16, 16))
        check(MilaFaviconPolicy.isUsable(144, 144))
        check(!MilaFaviconPolicy.isUsable(15, 144))
        check(!MilaFaviconPolicy.isUsable(4096, 16))
        check(!MilaFaviconPolicy.isUsable(5000, 5000))
        check(MilaFaviconPolicy.qualityScore(256, 256) > MilaFaviconPolicy.qualityScore(64, 64))
        check(MilaFaviconPolicy.keepSearching(64, 64))
        check(!MilaFaviconPolicy.keepSearching(144, 144))
        check(MilaFaviconPolicy.displaySize(320, 160, 80) == (80 to 40))
        check(MilaFaviconPolicy.displaySize(32, 32, 96) == (32 to 32))
        check(MilaFaviconPolicy.displaySize(0, 32, 96) == (0 to 0))
    }
    run {
        check(BrowserTabSwitcherPolicy.layout("grid") == "grid")
        check(BrowserTabSwitcherPolicy.layout("TILES") == "grid")
        check(BrowserTabSwitcherPolicy.layout("List") == "list")
        check(BrowserTabSwitcherPolicy.layout("COMFORTABLE", "COMPACT") == "compact")
        check(BrowserTabSwitcherPolicy.layout("unknown", "COMPACT") == "compact")
        check(BrowserTabSwitcherPolicy.sort("TITLE") == "title")
        check(BrowserTabSwitcherPolicy.sort("OLDEST") == "oldest")
        check(BrowserTabSwitcherPolicy.sort("invalid") == "recent")
        check(BrowserTabSwitcherPolicy.columns("grid", 320) == 1)
        check(BrowserTabSwitcherPolicy.columns("grid", 400) == 2)
        check(BrowserTabSwitcherPolicy.columns("grid", 800) == 3)
        check(BrowserTabSwitcherPolicy.columns("grid", 360, 120) == 3)
        check(BrowserTabSwitcherPolicy.columns("grid", 360, 180) == 2)
        check(BrowserTabSwitcherPolicy.columns("grid", 360, 240) == 1)
        check(BrowserTabSwitcherPolicy.columns("list", 800) == 1)
        val entries = listOf(
            BrowserTabSwitcherPolicy.Entry("recent", "Zulu", "zulu.example", "Work", false, 90, originalIndex = 0),
            BrowserTabSwitcherPolicy.Entry("pinned", "Alpha", "alpha.example", "Personal", true, 10, originalIndex = 1),
            BrowserTabSwitcherPolicy.Entry("middle", "Mike", "middle.example", "Work", false, 50, originalIndex = 2)
        )
        check(BrowserTabSwitcherPolicy.ordered(entries, "recent").map { it.id } == listOf("pinned", "recent", "middle"))
        check(BrowserTabSwitcherPolicy.ordered(entries, "title").map { it.id } == listOf("pinned", "middle", "recent"))
        check(BrowserTabSwitcherPolicy.ordered(entries, "oldest").map { it.id } == listOf("pinned", "middle", "recent"))
        check(BrowserTabSwitcherPolicy.ordered(entries, "domain").first().id == "pinned")
        check(BrowserTabSwitcherPolicy.ordered(entries, "group").first().id == "pinned")
    }
    run {
        check(!MilaSettingsPolicy.useNavigationRail(599))
        check(MilaSettingsPolicy.useNavigationRail(600))
        check(MilaSettingsPolicy.useNavigationRail(840))
        check(MilaSettingsPolicy.categories(false) == listOf(
            "Customizations", "Browsing", "Content & tools", "Privacy & safety", "Performance", "Data & safety"
        ))
        check(MilaSettingsPolicy.categories(true) == listOf(
            "Profile", "Customizations", "Page", "Content & tools", "Privacy & safety", "Performance", "Data & safety"
        ))
        check(MilaSettingsPolicy.iconKey("Customizations") == "palette")
        check(MilaSettingsPolicy.iconKey("Privacy & safety") == "shield-check")
        check(BrowserSettingsEngine.supportedProfileUiStringKeys == setOf("toolbar_layout", "more_position", "toolbar_dock_position"))
        check(BrowserSettingsEngine.supportedProfileUiBooleanKeys == setOf(
            "toolbar_button_back", "toolbar_button_forward", "toolbar_button_tabs", "toolbar_button_home", "toolbar_button_new_tab"
        ))
        check(BrowserSettingsEngine.isSupportedProfileUiStringValue("toolbar_layout", "split"))
        check(!BrowserSettingsEngine.isSupportedProfileUiStringValue("toolbar_layout", "unknown"))
        check(BrowserSettingsEngine.isSupportedProfileUiStringValue("more_position", "bottom"))
        check(!BrowserSettingsEngine.isSupportedProfileUiStringValue("more_position", "left"))
    }
    run {
        val transfer = MilaPreferenceTransferPolicy
        check(transfer.KEY_PAGE_SIZE == 32)
        check(!transfer.requiresStringChunks("x".repeat(transfer.INLINE_STRING_LIMIT)))
        check(transfer.requiresStringChunks("x".repeat(transfer.INLINE_STRING_LIMIT + 1)))
        check(!transfer.requiresSetChunks(setOf("one", "two")))
        check(transfer.requiresSetChunks(setOf("x".repeat(transfer.INLINE_STRING_SET_CHARS + 1))))
        check(transfer.chunkEnd(0, 0) == 0)
        check(transfer.chunkEnd(transfer.STRING_CHUNK_CHARS * 2 + 17, 0) == transfer.STRING_CHUNK_CHARS)
        check(transfer.chunkEnd(transfer.STRING_CHUNK_CHARS * 2 + 17, transfer.STRING_CHUNK_CHARS) == transfer.STRING_CHUNK_CHARS * 2)
        check(transfer.chunkEnd(transfer.STRING_CHUNK_CHARS * 2 + 17, transfer.STRING_CHUNK_CHARS * 2) == transfer.STRING_CHUNK_CHARS * 2 + 17)
        val multiMegabyte = "bookmark-data".repeat(220_000)
        var offset = 0
        var chunks = 0
        val rebuilt = StringBuilder(multiMegabyte.length)
        while (offset < multiMegabyte.length) {
            val end = transfer.chunkEnd(multiMegabyte.length, offset)
            val chunk = multiMegabyte.substring(offset, end)
            check(chunk.length <= transfer.STRING_CHUNK_CHARS)
            rebuilt.append(chunk)
            chunks++
            offset = end
        }
        check(rebuilt.toString() == multiMegabyte && chunks > 1)
        val legacyBookmarks = (0 until 5000).map { "https://bookmark-$it.example/path" }
        var setOffset = 0
        var setPages = 0
        val rebuiltSet = linkedSetOf<String>()
        while (setOffset < legacyBookmarks.size) {
            val page = transfer.nextSetPage(legacyBookmarks, setOffset)
            check(page.isNotEmpty())
            check(page.size <= transfer.STRING_SET_CHUNK_ITEMS)
            check(page.sumOf { it.length } <= transfer.STRING_SET_CHUNK_CHARS)
            rebuiltSet.addAll(page)
            setOffset = transfer.nextSetOffset(setOffset, page)
            setPages++
        }
        check(rebuiltSet == legacyBookmarks.toSet() && setPages > 1)
        check(transfer.MAX_VALUE_CHARS >= multiMegabyte.length)
        check(transfer.MAX_STRING_SET_ITEMS >= legacyBookmarks.size)
    }
    run {
        check(MilaWallpaperEngine.safeCustomFileName("wallpaper_abc123.webp"))
        check(!MilaWallpaperEngine.safeCustomFileName("../wallpaper_abc123.webp"))
        check(!MilaWallpaperEngine.safeCustomFileName("wallpaper_abc123.png"))
        check(!MilaWallpaperEngine.safeCustomFileName(""))
    }
    println("Browser core checks passed: address 19, suggestions 4, UI 7, navigation 22, recovery 7, renderer pool 6, popup 5, memory 6, search 6, profile route 17, tabs 10, adaptive 12, profile sort 13, slot-00 10, back engine 13, browser engine 13, profile resume 6, background snapshots 5, page optimization 5, font policy 6, history navigation 5, cache fallback 5, popup geometry 10, toolbar engine 23, profile sort 20, settings registry 53, more tools 38, rounded geometry 4, tab labels 8, wallpapers 23, profile UI geometry 5, profile layout engine 10, dynamic colour 12, favicon quality 11, tab switcher 15, preference transfer 20, wallpaper validation 4, Material 3 color roles 220, accent triads 60, full palette contrast 4928, profile browser-entry routes 10, typography roles 19, adaptive layout tokens 19, adaptive component widths 16, icon contract 18, visual settings state 6, browser session selection 9, OAuth routing 10, profile content 9, site permission policy 14, downloads 39")
}
