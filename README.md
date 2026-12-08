# Mila Browse 0.20.53

Mila Browse is a native Android browser built on the device's Android System WebView. The engine is supplied by Android / the installed WebView provider; Mila Browse does not bundle a second Chromium engine.

## Profiles and isolation

- Up to **20 user-created persistent browser profiles**. There is no preinstalled ChatGPT profile; ChatGPT remains available as a normal website and Quick Access shortcut.
- When the installed provider supports AndroidX WebKit `MULTI_PROFILE`, each WebView is assigned to its exact named profile before settings, clients or navigation are configured.
- If named profiles are not supported, each profile is routed to its own Android process and unique `WebView.setDataDirectorySuffix`. If a provider advertises named-profile support but its exact profile cannot be assigned, Mila stops that launch instead of silently moving the profile into a new cookie store.
- Existing native-profile data remains on the native backend when the provider supports it; fallback process slots are persisted and are never reassigned until their exact WebView data directory has been wiped. One reserved legacy slot does not reduce the 20-profile user limit.
- Profile document tasks are keyed by a stable per-profile URI. The launcher explicitly foregrounds an existing matching task and creates a new document task only when none exists.
- Each recycled profile tile has one gesture owner across its full surface, including its logo. Long-press respects the configured Show actions / Open profile / Disabled setting.
- Profile-specific tab sessions, bookmarks, history, appearance and website settings are retained.

A profile is never declared isolated just because a feature flag is present: the launcher obtains that exact profile and probes `WebViewCompat.setProfile` before opening the native-profile path. The selected backend is persisted, and slot ownership is recovered from the owner record if its index is missing; conflicting records stop safely.

## Browser and downloads

- Per-profile tabs with preserved background WebViews and tab history. The selected tab and five recent background tabs remain warm while the browser is foregrounded; all WebViews owned by that browser window are paused when it leaves the foreground and resumed when it returns.
- Download detection through WebView's `DownloadListener` and file transfer through Android `DownloadManager`.
- Authenticated download requests use the active profile's cookie manager, user-agent and referer.
- Download library with active/completed/failed filters, progress, open/install, share, retry, cancel and delete actions.
- Filename parsing supports RFC 6266 `filename` and UTF-8 `filename*`, plus MIME-based extensions.

Blob URLs are not advertised as supported by the HTTP DownloadManager path.

## Appearance

The profile dashboard supports Grid, Apps and List views with the website favicon as the only icon artwork, clipped to a rounded square without a coloured tile. Website favicons appear throughout profile cards, tabs, bookmarks, recent pages and Quick Access, using cached PNG/WebP sources. The profile icon picker includes a searchable site catalog and custom website favicon entry. The start page uses each profile’s live accent palette and removes its section arrows. App tint has three ordered strengths: Soft, Medium and Strong (maximum). The launcher, launch screen and browser header share the glossy cyan-to-blue-to-violet infinity ribbon inside a dark rounded-square tile. The surrounding splash canvas remains AMOLED black; settings headers do not show the brand mark.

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
- Version: `0.20.53` (versionCode 83)
- Minimum Android: 9 (API 28)

## Verification

For 0.20.53, `:app:assembleRelease` and `:app:lintRelease` completed successfully; Android lint reports no issues. `verifyBrowserCorePolicies` passed deterministic JVM checks for renderer budgeting, popup policy, memory policy, search routing, profile backend routing, tab-session invariants and adaptive Android window classes. The signed APK is ZIP-aligned and verifies with APK Signature Scheme v3. The public GoFile listing at `https://gofile.io/d/FrRAcnDM` was opened in Chrome, the APK was downloaded, and the final download was compared byte-for-byte with the signed local file (SHA-256 `61e8a87b34b3ed94cdd463809ae3545ab29d451df82febac57bc9888ce02d70c`). No physical Android install, System WebView provider matrix, profile cookie-isolation, Google sign-in or page-freeze stress test was run in this build environment. There are JVM policy checks but no Android instrumentation/UI test suite. Kotlin compiler deprecation and unused-result warnings remain distinct from the clean Android lint report.


## Icon assets

- Native Android icons are VectorDrawable resources in `res/drawable`, named alphabetically and mapped through `IconCatalog.kt` categories (Navigation, Browser, Profiles, Devices, Appearance, Content and Common).
- Reused glyphs resolve through resource aliases, avoiding duplicate path data.
- The home screen uses lightweight CSS-drawn search, grid, bookmark and history glyphs; the APK no longer carries a separate SVG icon directory.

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

Mila Browse is still not a complete Chrome-equivalent browser. The following remain incomplete: a first-party encrypted password vault (the app currently delegates to Android autofill), full website notification/push controls, complete per-site popup and notification preferences, integrated page translation, broader accessibility options, a complete profile backup including WebView cookies/site storage/downloads/custom assets, and an end-to-end automated regression suite. The shared visual foundation has been rebuilt in 0.20.53, but it still needs screenshot and interaction review on real phones, tablets and expanded Android windows before visual polish can be certified.

The reported website freezes still require repeatable device-side testing against the installed Android System WebView provider. The renderer-hang prompt and adaptive warm-tab pool improve recovery and reduce avoidable memory pressure, but they are not proof that every unresponsive site or WebView provider issue is resolved.


## Visual foundation and adaptive Android layout (0.20.53)

- Shared palette now uses muted neutral light/dark surfaces with accent-tinted surfaces. Soft, Medium and Strong have distinct controlled tint strengths; the optional AMOLED mode remains explicit.
- Settings sections and rows use consistent compact dimensions, solid surfaces, short labels and quieter dividers. Profile, downloads, site-permission and site-data screens use the same surface and centered-content helpers.
- The start page has a separate lightweight CSS skin that consumes the same profile accent colors, theme and tint strength. It uses muted surfaces and reduced gradients rather than a competing visual system.
- Android windows at 840dp and wider show a horizontal tab strip. Hardware keyboard/mouse on expanded Android windows enables a desktop-style navigation bar and Ctrl/Alt browser shortcuts. The UI recomputes when the Android window size or input-device configuration changes.
- This repository has only an Android application module. The expanded-window UI is not a native Windows/macOS/Linux desktop browser; a separate desktop app and browser engine are not included.

The 0.20.53 source still delegates page rendering to the installed Android System WebView. It does not ship Chromium, a first-party password vault, web push/notification permission UI, or an integrated translation engine. Android Autofill remains the password integration and page translation remains a web hand-off. The updated UI has not been visually certified on a physical phone, tablet or ChromeOS device in this build environment.
