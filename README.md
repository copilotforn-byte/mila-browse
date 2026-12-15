# Mila Browse 0.20.85

> **Current release candidate — 15 December 2026**
> Application version `0.20.85` (`versionCode` 115), minimum Android 9 / API 28, target SDK 37. The historical release notes below are retained for project context; they are not all claims about the current build.

## 0.20.85 release-candidate changes

- Restores the 0.20.83 address-bar focus behavior: focusing the address field places the caret at the end rather than forcing a full-text selection. The current debounced suggestions and profile/navigation rebuild remain in place.
- Rotates APK signing from the previously used Android Debug certificate to a new private release key. The public signing-lineage file is only certificate history/proof-of-rotation; the new PKCS#12 private key and password are kept outside the repository and in the encrypted `mila-release` GitHub Actions environment.
- The release workflow verifies in-place update from the published 0.20.84 APK before running the minified 0.20.85 smoke suite on Android API 31 and 36. Publication occurs only after both emulator jobs pass.

## Current source and verification

The project remains the existing Mila Browse Android application; this repository does not replace it with a new browser implementation. Existing artwork, assets, WebView partitions, profile IDs and saved preference formats are retained. The app now uses shared semantic Material 3 color/typography roles, adaptive window and component breakpoints, icon-role geometry, screen roots and system-glyph binding. Feature ownership has also been separated into profile-catalog, settings, content, session, storage, download, site-permission, browser-runtime, Back, window, and page-optimization engines. Legacy preference keys, WebView backend assignments and tab-snapshot file paths remain unchanged; this refactor performs no automatic profile-data migration or wipe.

Profile-data deletion now fails closed: active renderers must release, WebStorage and cookies must clear, and local files/profile metadata must be removed before a profile backend reservation is released. Failed cleanup leaves the profile visible and its existing backend assignment intact. Dashboard and Settings surfaces receive explicit cleanup success/failure results rather than assuming success.

- `:app` builds the Android application.
- `:browser-core` compiles the shared policy source and runs its focused JVM-side invariant checks. Its source path is a relative symlink to `app/src/main/java/com/milagrobrowser/core`, so keep the single source of truth there when moving or renaming those files.
- `verifyCorePolicies` runs the core invariants and the app-level browser policy checks.
- `local.properties` is intentionally not version-controlled; set `sdk.dir` locally or define `ANDROID_HOME` for your Android SDK.
- Build output directories are excluded from Git. The repository contains source/resources and full Git history, not generated APKs or local signing keys.

Build and verify with:

```bash
./gradlew verifyCorePolicies
./gradlew :app:lintRelease
./gradlew :app:assembleRelease
```

For the 0.20.84 development source state, a clean build completed `:browser-core:verifyCorePolicies`, `:app:verifyBrowserCorePolicies`, `:app:lintRelease`, `:app:assembleDebug` and `:app:assembleRelease`. The policy runner covers all 20 accents, four tint levels, light/dark/AMOLED and high-contrast combinations (3,520 foreground/background checks), plus adaptive component widths, profile backend routing, tab session restoration, Google OAuth routing, profile content, site-permission decisions and download request lifecycle. Release lint reports no issues. The debug APK packages the full 11-file home asset set; the minified release APK passes ZIP integrity checks. Local Gradle output remains unsigned intentionally: GitHub Actions signs only in the protected `mila-release` environment, with the private PKCS#12 key supplied as an encrypted environment secret.

The 0.20.85 candidate is gated by GitHub Actions emulator coverage on Android API 31 and 36. Those checks include the minified signed APK and an in-place upgrade from 0.20.84 using Android v3 signing-certificate lineage. A successful build or policy check alone is not treated as release acceptance.

This remains a staged rebuild, not a claim that the entire browser UI has been decomposed. `BrowserActivity` and some settings/dashboard screen compositions still have substantial responsibilities and remain candidates for careful further extraction.

---

Mila Browse is a native Android browser built on the device's Android System WebView. The engine is supplied by Android / the installed WebView provider; Mila Browse does not bundle a second Chromium engine.

## Profiles and isolation

- Up to **20 persistent browser profiles**, including a first-class ChatGPT starter profile whenever the catalog has room and no ChatGPT profile already exists. The starter uses its own storage identity and opens `https://chatgpt.com`; existing profiles and the hidden legacy compatibility store are never reused or migrated.
- When the installed provider supports AndroidX WebKit `MULTI_PROFILE`, each WebView is assigned to its exact named profile before settings, clients or navigation are configured.
- If named profiles are not supported, each profile is routed to its own Android process and unique `WebView.setDataDirectorySuffix`. If an existing named profile cannot be verified, Mila stops that launch and keeps its data pinned. Only a verified-new, unassigned profile may use process storage after its empty named entry is successfully deleted.
- Existing native-profile data remains on the native backend when the provider supports it; fallback process slots are persisted and are never reassigned until their exact WebView data directory has been wiped. One reserved legacy slot does not reduce the 20-profile user limit.
- Profile document tasks are keyed by a stable per-profile URI. The launcher explicitly foregrounds an existing matching task and creates a new document task only when none exists.
- Each recycled profile tile has one gesture owner across its full surface, including its logo. Long-press respects the configured Show actions / Open profile / Disabled setting.
- Profile-specific tab sessions, bookmarks, history, appearance and website settings are retained.

A profile is never declared isolated just because a feature flag is present: the launcher obtains that exact profile and probes `WebViewCompat.setProfile` before opening the native-profile path. The selected backend is persisted, and slot ownership is recovered from the owner record if its index is missing; conflicting records stop safely.

## Browser and downloads

- Per-profile tabs with preserved background WebViews and tab history. The selected tab and five recent background tabs remain warm while the browser is foregrounded; all WebViews owned by that browser window are paused when it leaves the foreground and resumed when it returns.
- Download detection through WebView's `DownloadListener` and file transfer through Android `DownloadManager`.
- Authenticated download requests use the active profile's cookie manager, user-agent and referer.
- Arbitrary HTTPS and HTTP navigation are supported. HTTP is unencrypted; use HTTPS for sign-ins and sensitive activity. The emulator smoke suite checks real HTTP navigation, JavaScript, and two-profile cookie/localStorage isolation across profile switching using a local fixture.
- Download library with active/completed/failed filters, progress, open/install, share, retry, cancel and delete actions.
- Filename parsing supports RFC 6266 `filename` and UTF-8 `filename*`, plus MIME-based extensions.

Blob URLs are not advertised as supported by the HTTP DownloadManager path.

## Appearance

The profile dashboard supports Grid, Apps and List views with the website favicon as the only icon artwork, clipped to a rounded square without a coloured tile. Website favicons appear throughout profile cards, tabs, bookmarks, recent pages and Quick Access, using cached PNG/WebP sources. The profile icon picker includes a searchable site catalog and custom website favicon entry. The start page uses each profile’s live accent palette and removes its section arrows. App tint has three ordered strengths: Soft, Medium and Strong (maximum). The launcher, profile bootstrap, Recents task card and app header use the December 8 glossy gradient ribbon mark as a transparent foreground with no baked-in tile. Android applies the rounded adaptive-icon mask over the AMOLED dark launcher background; the OS app-launch splash remains dark. The Android Material VectorDrawable pack contains 97 alphabetically catalogued resources with its Apache-2.0 attribution retained.

## Unified feature owners — 0.20.84

- `MilaMaterial3System` resolves semantic colour roles, typography weights, accessibility text behavior and icon-role geometry. `AdaptiveWindowPolicy` is the single owner of window classes and component width breakpoints.
- `MilaSurfaceEngine` owns screen roots, shared surfaces, native dialogs, floating menus, system glyphs, icon buttons and reusable controls. `UiKit` and `MilaComponents` are compatibility facades; website favicons and uploaded artwork retain their own untinted source-image path.
- `MilaProfileCatalogEngine`, `BrowserSettingsEngine`, `MilaProfileContentEngine`, `MilaBrowserSessionEngine` and `MilaProfileStorageEngine` separately own profile metadata, browser options, bookmarks/history/Quick Access, durable tabs and WebView storage assignment.
- Named WebView profile presence is checked through `ProfileStore.getAllProfileNames()` before any profile wrapper is materialized. If a provider advertises multi-profile support but fails the first profile probe, only a verified-new, unassigned profile may fall back after its empty named entry is deleted; existing named-profile data is never redirected.
- `MilaDownloadEngine` owns browser-to-download requests, profile cookie capture, queue status, retry and transfer lifecycle; `DownloadRepository` is its Android DownloadManager/metadata adapter.
- `MilaSitePermissionEngine` owns remembered site-permission decisions, private-mode behavior and Android camera/microphone permission mapping. `MilaAuthNavigationPolicy` applies the external-user-agent rule to recognized Google OAuth authorization URLs only.
- `MilaBrowserRuntimeEngine`, `MilaBackNavigationEngine`, `MilaWindowEngine` and `MilaBrowserPageEngine` separate browser tab state, ordered Back handling, edge-to-edge insets and page-optimization/resume policy from the base Activity.
- Existing `Profiles` entry points remain as thin compatibility delegates so older browser, backup and screen call sites preserve their public API while data ownership is centralized.

## Shared native UI engine — 0.20.66

- `MilaSurfaceEngine` owns the native visual primitives and component renderers: shapes, gradients, ripples, cards, settings headers/rows/toggles, chips, editor fields, action buttons, dialogs, floating menus, selections, multi-selects, colour palettes, wallpaper galleries, and anchored/input popups.
- `MilaComponents` and `UiKit` are compatibility facades for older call sites. They delegate rendering and geometry into the same engine; they do not maintain separate card, dialog or popup implementations.
- The shared engine also applies the app window surface, edge-to-edge system bars, activity transitions and stable system-bar insets. Android 9/10 bottom padding uses the stable navigation inset rather than an IME-sensitive bottom inset.

## Unified rounded surfaces, controls and profile tools — 0.20.64

- `MilaSurfaceEngine` owns the single proportional rounded-corner geometry for native shape/ripple drawables, icons, favicon masks, selection marks, settings controls, task imagery and Canvas-drawn flat illustrations. `UiKit`, `MilaComponents` and the window-inset facade delegate to it.
- The app's only custom `PopupWindow` constructors are in `MilaSurfaceEngine`; dialog, floating-menu, selection, multi-select, palette and wallpaper surfaces use its geometry and component renderers.
- The 19 More tools share one catalogue between their settings picker and browser-menu dispatcher. No separate Quick Settings panel is added; the full set of browser controls belongs in Settings.
- The Toolbar buttons picker contains a switch to place the entire button dock at the top with the address toolbar or keep it at the bottom. The preference is applied on return from Settings; More-button placement remains independent.
- Profile sorting includes recently used, least recently used, most used, least used, newest, oldest, A–Z, Z–A, colour and manual order. Last-use time and open counts are persisted. The profile tile alone receives a rounded accent outline while its long-press menu is open.
- The Page switcher address toggle now controls both the website-host fallback title and the secondary host line.

## Shared browser controls and profile surfaces — 0.20.67

- Top toolbar now exposes all enabled navigation actions; Split keeps Back/Tabs beside the address field and places the remaining actions in its dock. Bottom/Button mode can move the whole dock above the page. The dock-position switch is wired from the existing toolbar-button selector and applies to both Button and Split modes.
- The browser window uses Android's native input method and `SOFT_INPUT_ADJUST_NOTHING`; browser chrome consumes stable system bars only, never IME height. Ordinary Settings and text-entry dialogs retain their own resize behavior.
- Profile layout selection rebuilds the dashboard grid with the selected layout's actual columns and measurements. Apps mode is a compact five-column launcher grid on phones; the profile layout/sort actions remain under the same compact icon.
- Global and profile options are read and written through `BrowserSettingsEngine`; global values provide defaults, and profile overrides remain separately persisted. The browser re-reads profile options on resume and applies them to existing tabs.
- Tab lists use one shared single-column renderer for all profiles, with switch, close, swipe-close, tab actions, groups, pinning and recently closed. Wallpaper and the Quick Access-only start page remain shared across profile WebViews.
- All native dialogs pass through the common rounded dialog surface. The visible profile tile owns its clipped rounded ripple and long-press highlight; tool controls are outside that gesture surface.
- The local icon catalogue has 97 compiled Android VectorDrawable resources in seven sorted categories. Profile icons can be selected from that catalog; legacy Google favicon-proxy URLs no longer return upscaled low-resolution imagery. Native and home-page favicon renderers reject small images and preserve aspect ratio.
- Restored the Library M ribbon artwork as a transparent WebP centered on the white rounded-square app/header tile. The visible application name remains **Mila Browse**.

## Toolbar, IME, settings and vector catalog corrections — 0.20.67

- Browser windows force Android's native IME with `SOFT_INPUT_ADJUST_NOTHING`; system navigation-bar insets are kept separate from IME height so keyboard visibility cannot lift the bottom action dock. Settings screens keep normal OS resize behavior.
- `BrowserChromeLayoutPolicy` canonicalizes Top, Bottom and Split toolbar aliases, determines whether the action dock belongs at the top, and defines the browser system-bar-only inset rule. The button-dock position control applies to both Bottom and Split modes; Top remains a single top row.
- The global Settings engine applies general browsing defaults to existing profiles' actual `BrowserOptions` fields (JavaScript, image loading, cookies, tracking, safe browsing, desktop UA, dark pages, zoom, pop-ups, autoplay, optimization, autofill, suggestions, cache, font, translation and text zoom). The same options repository is read by BrowserActivity and profile Settings.
- `AndroidVectorCatalog` indexes the bundled VectorDrawable resources in sorted category/name order and omits path-identical duplicate artwork from the picker catalogue. It uses compiled Android resources, not remote SVG requests at runtime.
- `MilaSurfaceEngine` is the single rounded-square/ripple/dialog-shape source. All native alert dialogs routed through its renderer receive the same rounded panel, outline and dim treatment. The common tab list adds swipe-left-to-close and keeps profile-local state/actions.

## Quick Access, unified settings and shared tabs — 0.20.66

- The start page is now a single shared WebView asset for all profiles. It contains the Mila Browse wordmark, search field and **Quick Access only**; Bookmarks and Recent Visits are no longer separate start-page sections. Quick Access remains profile-specific in storage but uses one renderer across profiles.
- Quick Access icons and native profile icons use the same `MilaSurfaceEngine` radius and icon sizing contract. The shared surface engine exposes the rounded-square ratio and compact icon dimensions to the native profile grid and the WebView home bridge.
- Settings remain in their existing categories. No extra Quick Settings panel or new 20-switch catalogue is added. Existing global boolean/string/integer writes are validated by `BrowserSettingsEngine`; profile options are read, updated and saved through the same boundary, then applied to live WebViews through `BrowserWebViewConfigurator` and BrowserActivity's resume path.
- Toolbar, accessibility, browsing, privacy, performance and profile toggles use the shared Mila switch and settings-row component. The settings row now preserves each option's description instead of discarding it.
- The wallpaper presets are defined once by `MilaWallpapers` (8 photo presets and 18 gradient presets). Settings uses the common `MilaSurfaceEngine` wallpaper picker, while dashboard and profile start pages resolve images/gradients through the same catalog.
- The tabs switcher is rendered by `MilaSurfaceEngine.showTabSwitcher`. BrowserActivity supplies data and actions; the common renderer is used in every profile and Incognito. Tab session state, groups, recently closed items and actions stay scoped to the active profile/session.
- Profile layout and sorting are now opened from one small header icon. Incognito and Settings header controls are also compact. The visible header wordmark reads “Mila Browse”.

## Native interface and navigation

- Top, Button and Split toolbar layouts share one layout policy. Top has only the normal address row with Back/Tabs; it never adds a second button dock. Button-bar places the selected navigation controls in a dock below the WebView by default, with an option inside Toolbar buttons to move that dock above the WebView beside the address toolbar. Split keeps Back/Tabs above and Forward/Home/New tab below. More-button placement remains independent. Legacy `bottom` values are accepted as Button-bar aliases.
- Browser windows use the OS input method without an in-app keyboard. The browser window uses a fixed IME adjustment policy; system-bar insets never add keyboard height to the bottom dock on Android 9/10 or newer. Form dialogs retain normal resize behavior.
- Native dialogs, anchored menus, selections, colour pickers and panels route through one palette/geometry surface engine. Profile Grid, Apps and List layouts have separate rendering modes; Apps is an icon-first transparent launcher grid.
- WebView-provided 16px favicons are not enlarged as app icons. The loader checks high-resolution touch icons and PNG/WebP alternatives, rejects undersized images and retains a host-specific cache.

## Compatibility and authentication

- Minimum Android: 9 (API 28).
- Target SDK: 37.
- AndroidX WebKit: 1.18.0.
- Java/Kotlin source compatibility: Java 17.

Some identity providers reject OAuth requests inside embedded WebViews. In particular, Google documents `disallowed_useragent` for authorization displayed in a disallowed embedded user-agent. Mila Browse does not spoof browser identity or try to bypass that restriction. The app's profile cookies and normal WebView login sessions are preserved; Google OAuth acceptance still requires device/account testing.

## Build

```bash
./gradlew :app:assembleRelease
./gradlew :app:lintRelease
```

- Application ID: `com.milagrobrowser.app`
- Current development version: `0.20.84` (versionCode 114)
- Minimum Android: 9 (API 28)

## Verification

For **0.20.67**, a clean `verifyBrowserCorePolicies`, `lintRelease` and `assembleRelease` run passed. The policy runner covers profile sorting, toolbar placement, the Settings key registries, More-tool dispatch, rounded geometry, profile/Quick Access icon sizing, wallpaper catalogs and tab-label behavior. Android lint reports **0 errors and 16 warnings**; existing Kotlin deprecation/unused-result notices remain visible and were not suppressed.

The signed **0.20.66 APK is 809,193 bytes**, package `com.milagrobrowser.app`, versionCode 95, minSdk 28 and targetSdk 37. APK Signature Scheme v3 verification and ZIP alignment passed. The public [GoFile download](https://gofile.io/d/jzJDlTCV) was opened and downloaded; the downloaded APK was compared byte-for-byte with the locally signed file. SHA-256: `6669a094e362038a30c746c39abbcbc803aa017407adf2f89126b397b571fd73`. MD5: `fcc0c667b760a28fed5ebd045267eeff`. The APK uses the same Android Debug keystore certificate as prior development releases; this is not a production-managed signing certificate.

The start page was checked in a desktop browser preview. No physical Android install, native screenshot/interaction pass, Android System WebView provider matrix, multi-profile cookie-isolation stress test or real-device keyboard test was run. Successful compilation and JVM policy checks do not replace those device tests.



## Icon assets

- Native Android icons are VectorDrawable resources in `res/drawable`, named alphabetically and mapped through `IconCatalog.kt` categories (Navigation, Browser, Profiles, Devices, Appearance, Content and Common).
- Reused glyphs resolve through resource aliases, avoiding duplicate path data.
- The start page uses a CSS search glyph and a single Quick Access grid. Native screens use shared VectorDrawable resources. Wallpaper previews contain only raster WebP photographs or CSS gradients, with no vector icon overlays. The APK does not carry a separate SVG icon directory.

## Reliability corrections in 0.20.47

- Settings categories switch without the previous horizontal scroll, fade or slide animations.
- Native controls and dynamically rendered screen trees suppress Android click sounds and haptic feedback.
- Browser windows pause their own WebViews when backgrounded and resume them when foregrounded, while retaining session URLs and warm-tab selection.
- Named WebView profiles are pinned to their chosen storage backend. A failed native-profile assignment no longer silently creates a different process-backed cookie store; cache clearing and deletion refuse to operate on a different backend.
- The reduce-motion stylesheet shortens CSS animation and transition duration rather than stripping animation declarations from loading indicators.
- The active-tab accent now uses the selected Soft / Medium / Strong intensity instead of a fixed blend.

## Branding correction in 0.20.47

- Replaced the incorrect four-colour M asset with the saved glossy gradient infinity app mark. The same image resource is shared by launcher, splash and browser header. The adaptive launcher background now uses a matching deep navy rather than white; a separate white infinity silhouette is supplied for themed monochrome launchers.

## Stop profile in 0.20.48

- The profile action menu includes Stop profile. It removes only the browser document task whose profile URI matches that profile ID; it does not stop the whole app or clear website data.
- Browser teardown saves tab URLs, titles and selection, then flushes the profile cookie manager before destroying the WebViews. Reopening the profile restores its saved session.


## Tab lifecycle and session durability in 0.20.50–0.20.51

- Restored tabs are lightweight records containing their URL, title, stable tab ID, selection and recency; a WebView is created only when the tab enters the selected/background warm pool.
- The selected tab and the configured 0–5 most-recent background tabs are materialized. All other saved tabs remain dormant, so a 20-tab session does not create 20 live WebViews at startup.
- Tab listing, switching, renderer policies, settings updates, cache maintenance and teardown skip dormant tabs instead of accidentally instantiating them. Live views outside the warm pool are destroyed after their bounded navigation state has been saved.
- Navigation history is now checkpointed to app-private, profile-specific files after completed loads and on Activity pause, state-save, teardown and UI-hidden memory callbacks. Snapshots are written atomically, capped at 96 KiB by AndroidX WebKit when supported, validated against the tab's saved URL, and deleted when the tab closes or profile data is cleared. Forward history is included where the provider supports the bounded save API.
- If a snapshot is missing, too large, corrupt, incompatible or rejected by WebView, Mila falls back to the tab's saved URL. This restores navigation history when WebView accepts the snapshot; it does not preserve a live page's pixels or guarantee restoration of every website's in-memory form/JavaScript state.
- Private sessions never write tab-history snapshots to persistent storage.
- When the browser process is backgrounded, every live WebView is paused; returning foreground reactivates the selected page and warm background pool.


## Browser management additions in 0.20.52

- Tabs now support profile-persisted pin state, named tab groups, group filtering, pinned-first ordering and a bounded recently-closed list. Reopening a recently closed tab restores its URL and group/pin metadata; a live WebView process and JavaScript heap are not kept for a closed tab.
- Bookmarks now have named folders, create/rename/delete/move actions and a folder-aware JSON export/import format. Existing URL-only bookmarks are migrated to the default folder.
- Camera, microphone and geolocation access use per-origin allow/block decisions within each persistent profile, in addition to Android runtime permission checks. Private sessions ask again and do not save origin decisions. A manager can inspect, change and forget saved decisions.
- Site Data management operates on the selected profile's actual WebView partition. AndroidX WebKit per-site deletion is used when supported; older providers fall back to WebStorage origin deletion and cannot guarantee individual-cookie removal. On the process-isolated backend, the screen runs in the profile's corresponding WebView process.
- Address-bar suggestions are local to the current profile (history, bookmarks and Quick Access); typed text is not sent to a remote suggestions service.
- Startup can restore the saved tab set or start clean. Background WebView retention is configurable from zero to five and shrinks under Android memory pressure; preraster is limited to the foreground page.
- Android password/autofill services can be enabled or excluded from WebView autofill. Mila does not include its own password vault; saved credentials remain under the user's Android autofill provider.
- Profile backup/restore covers Mila-managed settings, bookmarks/folders, history, Quick Access links, user scripts and explicit site-permission blocks. Imported scripts are disabled until reviewed. Website cookies, website local storage, passwords, downloads and custom wallpaper/icon files are not included.
- Page text can use system/sans/serif/monospace families. Translation target language is configurable, but translation remains a Google Translate page hand-off, not an integrated translation engine.
- Downloads can be saved into a validated subfolder under the public Downloads directory. App accessibility options control bold interface text, stronger secondary text/borders and larger touch targets. Android 12+ System accent uses wallpaper-derived platform colors while retaining the 20 custom palettes and Soft/Medium/Strong tint strengths.

## Known incomplete browser systems

Mila Browse is still not a complete Chrome-equivalent browser. Remaining work includes a first-party encrypted password vault (the app currently delegates to Android Autofill), full website notification/push controls, complete per-site popup and notification preferences, integrated page translation, broader accessibility options, and a complete profile backup including WebView cookies/site storage, downloads and custom assets. `BrowserActivity` and `SettingsActivity` also still need deeper component extraction, and the project needs an Android instrumentation/UI regression suite. The shared visual foundation has not yet been screenshot-reviewed on real phones, tablets and expanded Android windows.

The reported website freezes still require repeatable device-side testing against the installed Android System WebView provider. The renderer-hang prompt and adaptive warm-tab pool improve recovery and reduce avoidable memory pressure, but they are not proof that every unresponsive site or WebView provider issue is resolved.


## Visual foundation and adaptive Android layout (0.20.53)

- Shared palette now uses muted neutral light/dark surfaces with accent-tinted surfaces. Soft, Medium and Strong have distinct controlled tint strengths; the optional AMOLED mode remains explicit.
- Settings sections and rows use consistent compact dimensions, solid surfaces, short labels and quieter dividers. Profile, downloads, site-permission and site-data screens use the same surface and centered-content helpers.
- The start page has a separate lightweight CSS skin that consumes the same profile accent colors, theme and tint strength. It uses muted surfaces and reduced gradients rather than a competing visual system.
- Android windows at 840dp and wider show a horizontal tab strip. Hardware keyboard/mouse on expanded Android windows enables a desktop-style navigation bar and Ctrl/Alt browser shortcuts. The UI recomputes when the Android window size or input-device configuration changes.
- This repository has only an Android application module. The expanded-window UI is not a native Windows/macOS/Linux desktop browser; a separate desktop app and browser engine are not included.

The 0.20.60 source still delegates page rendering to the installed Android System WebView. It does not ship Chromium, a first-party password vault, web push/notification permission UI, or an integrated translation engine. Android Autofill remains the password integration and page translation remains a Google Translate hand-off. The updated UI has not been visually certified on a physical phone, tablet or ChromeOS device in this build environment.



## Navigation, recovery and address-bar fixes (0.20.55)

- Extracted navigation state transitions into an Android-free state machine for navigation begin, page start, stop, reload and completion.
- Prevented repeated renderer-unresponsive callbacks from indefinitely postponing the tab recovery prompt, and cancel pending timers when navigation, stopping or reload makes the old recovery deadline stale.
- Improved URL entry for localhost, host:port, IPv4 and bracketed IPv6 addresses; unsupported schemes are search terms rather than WebView navigation destinations.
- Enforced the per-profile search-suggestions switch and disabled address suggestions in Private browsing.
- Made Reader mode tab-scoped and palette-aware, with reapplication after a same-tab reload or restoration.
- Expanded deterministic core checks to 109 assertions.

Build validation does not replace Android device testing. This release candidate has not been installed on a physical device and does not resolve the limitations listed above: there is no first-party password vault, integrated translator, web-push notification stack, or native Windows/macOS/Linux target.


## Unified UI repair (0.20.57)

- Introduced `MilaComponents` for compact screen headers, section titles, cards, settings rows/toggles, selected chips, primary actions, search inputs and empty states. Settings, downloads, profiles, browser filters, site data and site permissions now share these primitives.
- Standardized headers across Settings, Downloads, Site Data and Site Permissions; removed the redundant Site Data subtitle and reduced empty-state text.
- Unified ripple feedback, corner radii, row spacing and chip states across the tab switcher, bookmark/history lists, downloads and profile tiles.
- Fixed profile tile titles to use the profile's own palette, rather than the app-global text color.
- Replaced the start-page CSS-drawn pseudo icons with small inline SVG icons. Accent foregrounds now use a luminance contrast policy, including start-page search/add controls and native primary actions.
- Quick Access fallback initials no longer imitate bordered favicon tiles. Favicon loading prefers the website's own `/favicon.ico` before remote fallback services, and the cache namespace was advanced so stale remote icons are not retained.
- Corrected accessibility sizing: large touch targets enlarge controls only, not gutters, cards, and general layout dimensions. Toolbar controls and horizontally scrolling chips honor the preference.
- Soft, Medium and Strong tint values now have more clearly separated levels while retaining muted surfaces.
- Unified the Userscripts manager, script editor, profile favicon picker and custom favicon dialog with the same components and profile-specific palette.
- Script editor inputs, action buttons and empty states now use the same shared surfaces and contrast-aware action colors; duplicate “New script” actions were removed from the manager header/content stack.
- Removed the old unused “add page title and fetch favicon” resource label.
- Expanded deterministic core coverage to 116 assertions, including accent foreground selection and touch-target sizing.

The homepage was checked in a local desktop-browser preview in light and dark palettes. All native screen source compiles and passes static lint; it was not run on a handset or emulator. Full visual QA at phone density, font scaling and Android device configurations remains outstanding.


## Profile and native UI repair (0.20.58)

- Fixed the favicon loader so it retains an explicit custom artwork URL, tries that image before a site fallback, and accepts valid small favicons rather than leaving the profile tile blank after rejecting every image below 48 pixels. Cache keys for explicit image URLs are distinct, so same-host custom images do not overwrite one another. A palette-tinted local placeholder appears while an image loads.
- Rebuilt the start-page card spacing and Quick Access layout. Hidden empty-state content no longer reserves visible height; Quick Access menu controls sit above the favicons rather than covering the website artwork. The page uses the active profile's accent, foreground contrast, theme and tint strength.
- Refined the custom settings switch dimensions, label alignment, accessibility state and row spacing. Settings category icons now sit in consistent rounded icon wells with selected-state accent foregrounds. Dialog theming covers text fields, switches, checkboxes/radio buttons, progress controls and spinners. Floating action menus use matching rounded icon tiles and profile accent colours.
- Updated downloads UI actions and status handling. The per-download menu routes Open/Install, Share, Retry, Cancel, Copy address and Remove to their corresponding handlers; the bulk action removes successful downloads only.
- Profile creation timestamps now advance monotonically, so Newest and Oldest sorting are based on persisted creation data. Legacy profiles that never stored a timestamp are kept in one stable timestamp cohort because their true historic order cannot be recovered. Manual drag sorting now shows a drag affordance, highlights a valid target, handles gutter drops and supports edge scrolling.
- Audited profile-menu, browser-menu, Quick Access-menu and download-menu action dispatch. Each displayed action is linked to its operation handler; menu headings follow the actual action group. The first process slot (slot 00) remains an explicit valid route, with regression checks for its activity class, process suffix, slot ownership and named-profile routing decision.
- Profile-accent matching is applied to profile options, settings, downloads, site data, site permissions, user scripts, favicon pickers, browser menus and the new-tab page.
- `verifyBrowserCorePolicies` passed **142 deterministic assertions**. `:app:lintRelease` reports `No issues found.` Release compile and APK packaging passed.
- The start page was previewed in desktop Chrome with test data. This is not Android native-device visual QA. No handset/emulator is attached; first-profile startup, WebView-provider-specific routing, Google sign-in, cookie isolation, drag interactions and download actions still need on-device verification. Kotlin compiler deprecation and unused-result warnings remain, even though Android lint is clean.

Release APK: **763,774 bytes**, package `com.milagrobrowser.app`, versionCode 88, versionName `0.20.58`, minSdk 28, targetSdk 37. [GoFile download](https://gofile.io/d/FICTjrUx) was opened in Chrome, downloaded, and compared byte-for-byte with the final signed APK. ZIP alignment and APK Signature Scheme v3 verification passed. SHA-256: `70efb270ffdfc46f88c594c5b2a9c899a00fc68229550e7dcb35d3f0439a068c`. MD5: `469a78ca701975d8aada2cbf6e33121c`.


## Shared profile runtime and lightweight-page rebuild (0.20.59)

- Introduced `MilaBrowserEngine` as the single tab/session/navigation owner hosted by every profile browser process. Selection, addition, removal, replacement, clear, maximum-tab and warm-tab limits route through the same engine. Switching back to an existing profile task foregrounds that task instead of creating a new browser window.
- Replaced screen-specific Back callback setup with `MilaActivity` and one predictive/system Back dispatcher. `MilaBackPolicy` defines the shared browser order for fullscreen, IME, address focus, blocked navigation, history, loading, tab close and profile return. The IME now uses OS-managed resize plus shared `WindowInsets`; app popups no longer set their own keyboard resize/position.
- Profile grid click and long-press handling now belongs to the GridView rather than recycled tile children. The dashboard clears interrupted reorder mode on resume and forces a rebind. A per-profile launch gate prevents repeat taps from queuing duplicate task startup.
- First startup displays the new Google-colour Mila M foreground on a transparent surface while the selected page initializes. The browser surface stays hidden but alive until the active tab commits; background warm tabs cannot dismiss the active profile's startup mark. Foregrounding an already-running profile does not show the startup overlay or reload its page.
- Replaced the old Mila mark with one gradient M foreground VectorDrawable and a matching white monochrome foreground. The icon artwork itself has no backplate; the adaptive launcher background is transparent.
- Rebuilt the shared start page in HTML/CSS/JS without inline SVGs. It uses bold section labels, compact Quick Access, one-column Bookmarks/Recent lists, working View all and shortcut menus, no descriptive subtitles, and retains profile wallpaper/gradient settings as raster/CSS backgrounds. Wallpaper previews no longer draw vector icons over the wallpaper.
- Added per-profile page controls for Lightweight pages (default on), Disable website animations, Disable page transitions, Remove blur and shadows, and Disable page CSS. The lightweight engine injects common page rules without reloading the current document, watches late-loaded stylesheets if CSS is disabled, and restores styles when re-enabled. New navigations and already-open tabs use the same engine.
- Settings changes and user-script revisions update existing WebViews in place; profile/settings/page switches no longer reload all open tabs merely to refresh a setting. Desktop/mobile user-agent selection affects the next request without forcibly reloading the current document.
- App-only activity, dialog and floating-menu animations are controlled by one global App animations switch; website animation controls remain separate. Shared dialog, switch, popup and inset helpers are used by the top-level app screens.
- `BrowserTabSession`, profile sorting, storage routing, page optimization and Back-order policies are covered by deterministic JVM checks. The release build is still subject to compile/lint/packaging verification below; a physical Android/WebView run is not available in this environment.


## Shared Back, resume and task behavior — 0.20.60

- The shared `MilaActivity` Back host now dismisses the system IME first on Downloads, Site Data, Site Permissions and Scripts. Browser, Settings and Dashboard keep their own ordered IME-aware handlers. The Android keyboard remains system-positioned; no custom keyboard window or fixed keyboard placement was added.
- Extracted `BrowserProfileResumePolicy`, an Android-free rule that prevents the profile task from navigating to its fallback URL if the selected WebView is already loading or renderer-unresponsive. A blank/incomplete selected WebView only falls back when no navigation is active. This protects active profile pages from accidental reloads on resume.
- Removed an Activity transition override incorrectly called while Settings rebuilt its own content. Transitions now remain tied to actual Activity start/finish calls and shared dialog/popup window styling.
- Reorder instructions and the contact subtitle were removed in favour of short labels.
- Deterministic checks now cover global IME-first decisions and profile resume fallback: **179 total assertions**.
- The source remains built around installed Android System WebView. This build was compiled and statically checked but has no attached physical Android device for native IME, Recents, profile-slot or WebView runtime validation.


## Tab navigation and profile backup consistency — 0.20.61

- Routed every browser Back/Forward entry point (toolbar, hardware keyboard, browser menu and system Back) through `traverseHistory` and `BrowserNavigationStateMachine.beginHistoryNavigation`. History traversal now advances the tab navigation epoch, resets loading/recovery flags and prevents stale document-start/idle callbacks from crossing into the history destination.
- The one-time cached-page retry now uses `beginCacheFallback` before reloading the failed URL. It advances the navigation epoch and retains the retry gate so a second failure cannot loop.
- Opening a saved offline archive now uses `navigateTo`, so it goes through the same per-tab state, JavaScript, cache and WebView setup as other destinations. Reloading the already-open start page uses the normal reload policy.
- Removed the duplicate Pin/Unpin tab-list refresh. Removed an extra divider in Profile font settings.
- Added `fontFamilyPreset` to profile backup export/import with validation through `BrowserFontCatalog.normalize`; backups created before this field existed remain compatible and preserve the receiving profile's current/default font.
- Expanded `verifyBrowserCorePolicies` to **195 deterministic JVM assertions**, including font-preset normalization, history-navigation transitions and cache-fallback state.
- Android release lint and final APK signature/alignment/GoFile validation are recorded below. Physical Android/WebView testing remains outstanding.
