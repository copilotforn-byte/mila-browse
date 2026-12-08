# Mila Browse — Architecture Audit and Repair Plan

**Baseline examined:** 0.20.52 source  
**Status:** engineering repair in progress; not a release certification

## Findings from the source

1. `BrowserActivity.kt` is approximately 218 KB and combines profile startup/routing, WebView configuration and clients, URL navigation, tab UI and lifecycle, permissions, downloads, bookmarks/history, menus, and renderer recovery. This concentration makes regressions difficult to isolate.
2. `SettingsActivity.kt` is approximately 98 KB and combines settings navigation, UI construction, preference reads/writes, backup import/export, appearance pickers, and profile-specific settings.
3. `MainActivity.kt` also owns profile dashboard rendering, profile actions, storage-backend selection, and task launch. Before this repair, storage-backend rules were partly duplicated between the dashboard and browser entry point.
4. The baseline had one standalone JVM test file for renderer-budget policy. It did not exercise profile-storage routing or tab-session membership/selection, and there was no UI/WebView instrumentation suite.
5. The baseline performed synchronous WebView-history snapshots for the active tab and up to five warm background tabs during the UI-hidden memory callback. Heavy pages can make this lifecycle work expensive on the UI thread.
6. The baseline used a JavaScript DOM-body probe during resume and reloaded pages whenever the callback did not return exactly `true`. An empty page or script-restricted page is not, by itself, evidence of a broken renderer.
7. The app is a native shell around Android System WebView. It does not bundle a standalone Chromium engine; the provider installed on the device supplies the rendering engine and its version-specific behavior.

## Repairs in this working tree

- Added `ProfileStorageRoutingPolicy` as a shared decision point for native named WebView profiles and process-isolated fallback slots.
- The fallback browser route now verifies that the requested slot, current process slot, and persisted slot owner all match before using that WebView data directory.
- Removed the resume-time JavaScript body heuristic and its automatic reload behavior.
- Removed the UI-hidden callback's loop that synchronously snapshotted warm background WebViews. The active tab is still checkpointed on pause; cold tabs are checkpointed when evicted and otherwise retain a URL fallback.
- Extracted search-engine definitions and URL building into `SearchEngineCatalog`. Custom homepage and custom search-URL configuration are no longer presented or stored as active BrowserOptions; legacy preference keys are left harmlessly available for cleanup/migration.
- Made `BrowserTabSession` generic over a small, Android-free tab identity interface, allowing the ordered-tab/session invariants to be tested without constructing WebViews.
- Expanded standalone JVM checks to cover renderer budgeting, popup policy, memory trim policy, supported search engines, profile routing, and tab-session invariants.

## Verification performed

- `verifyBrowserCorePolicies`: passed. Checks cover renderer-pool 5, popup policy 5, memory policy 6, search catalog 6, profile routing 14, and tab-session 9 assertions.
- `:app:lintRelease`: passed with no lint errors.
- `:app:assembleRelease`: passed.
- Kotlin compiler and Gradle deprecation/unused-result warnings remain in existing source files; a clean Android lint result does not mean the Kotlin compiler emits no warnings.
- No physical-device install, Android System WebView provider matrix, Google sign-in, multi-profile cookie isolation, or website-freeze reproduction was run in this environment.

## Visual foundation and adaptive Android UI — 0.20.53

- `UiKit` now defines muted neutral light/dark/AMOLED palette surfaces, accent roles, shared selected states, responsive content insets, dividers and quieter touch controls.
- Settings, profile tiles, downloads, site permissions, site data, tab lists, bookmark/history lists, offline pages and the WebView start page use the shared surface language. Tint strength is connected to both native UI and the web start page; decorative gradients have been reduced to only deliberate primary controls.
- Android windows at 840dp+ gain a horizontal tab strip; expanded windows with a keyboard or mouse switch to top navigation controls and desktop-oriented keyboard shortcuts. Compact Android phones retain touch navigation and the original mobile toolbar positioning options.
- The implementation remains an Android app. It does not add a native desktop target or a desktop browser engine.
- Browser screens still need screenshot and interaction review on physical phones/tablets and the browser/settings activities still need deeper component extraction.

## Priority repair plan

### P0 — Data isolation and lifecycle correctness

- Keep one authoritative profile backend assignment. Add persistence and migration tests for every route: named profiles, old assigned slots, conflicting owner records, removed profiles, process death, and provider capability changes.
- Move tab restore/save/eviction into a dedicated lifecycle coordinator. Define which events checkpoint the active tab, which checkpoint background tabs, and how interrupted loads fall back without UI-thread stalls.
- Add instrumentation tests for create/open/switch/close/stop/reopen flows across several profiles, including cookie and DOM-storage separation.
- Collect reproducible WebView traces for freezes before changing renderer strategy. Record Android version, System WebView package/version, memory pressure, URL, foreground/background transition, renderer callbacks, and logcat around the hang.

### P1 — Browser behavior and data systems

- Navigation-state transitions and address-bar resolution have now been extracted into Android-free policies. Still extract WebView setup/client callbacks, site-permission orchestration, download orchestration, tab actions, and tab lifecycle persistence from `BrowserActivity` into independently testable components.
- Extract preferences/profile settings state from `SettingsActivity` into repositories and typed settings models. Add versioned preference migrations and validate every control against the actual WebView setting it changes.
- Complete per-site permission coverage only where Android System WebView exposes a real permission surface. Camera, microphone and geolocation are present; notifications/push and full popup controls are not complete.
- Extend export/import only with explicitly supported, privacy-safe data. WebView cookies/local storage, passwords, and downloaded file contents are not part of the current profile backup.
- Decide the password solution before claiming password management: the current application delegates to Android Autofill and does not include an encrypted first-party vault.
- Build an actual translation workflow before describing translation as integrated; the current action is an external Google Translate hand-off.

### P2 — Cohesive UI and design system

- The shared color/surface system and adaptive Android layout have been introduced; finish centralizing spacing, type scale, icon sizes, shape radii, elevation, and component dimensions, then remove remaining duplicated screen-specific values.
- Continue rebuilding browser chrome, tab switcher, profile dashboard, settings cards and floating menus from shared components. The current source still contains large Activity-owned UI and needs a full screen-by-screen screenshot review.
- Keep labels short and functional; avoid explanatory subtitles unless they clarify a consequential setting.
- Capture screenshots at multiple densities, font scales, light/dark/AMOLED modes, and profile accent strengths. Use those screenshots as review artifacts before making more visual changes.
- Validate the saved Mila infinity mark and launcher/splash/header assets at their actual rendered sizes. The current repair has not changed the brand artwork.

## Release gate

Do not call Mila Browse complete or publish an architecture repair as a polished browser until P0 instrumentation passes on real Android devices, freeze reports are reproducible and addressed, and P2 visual review is done against screenshots. A successful Gradle build and lint run only establishes that the source compiles and passes static lint checks.


## Additional core-browser repairs — ongoing working tree

- Extracted `BrowserNavigationStateMachine` from the Activity. It now owns the common navigation-start, page-start, stop, reload, and completion state transitions through an Android-free record interface.
- Extracted `BrowserRendererRecoveryGate` so repeated `onRenderProcessUnresponsive` callbacks cannot reset and indefinitely postpone the same seven-second recovery timer. A timer is retained until a responsive callback, tab teardown, or its deadline.
- Hardened address resolution for ordinary domains, localhost ports, IPv4 and bracketed IPv6; malformed or non-HTTP schemes become search input rather than being passed into WebView as a navigation destination. Search suggestions now correctly obey the profile-level off switch and remain disabled in Private browsing.
- Scoped Reader mode to an individual tab and use the current palette's background/text colours instead of a fixed light-only presentation. The reader presentation is reapplied after an in-tab reload/restore when that mode remains enabled.
- Expanded the deterministic JVM policy suite to 109 assertions across address handling, navigation-state transitions, renderer recovery gating, renderer budgeting, popup policy, memory trim policy, search engines, profile routing, tab-session invariants, and adaptive layouts.

The renderer recovery timer change addresses a specific callback starvation defect. It does not prove that all website hangs are fixed; long-running JavaScript or WebView-provider defects can still make a page unresponsive. Runtime verification on target devices remains required.


## 0.20.54 verification record

- Clean build: `clean verifyBrowserCorePolicies :app:lintRelease :app:assembleRelease` passed.
- Android lint: `No issues found.`
- Deterministic JVM policy checks: 109 assertions passed.
- APK: 747,278 bytes; package `com.milagrobrowser.app`; versionCode 84; versionName 0.20.54; minSdk 28.
- APK ZIP alignment and v3 signature verification passed.
- GoFile page `https://gofile.io/d/SUyfh0oz` was opened and its browser download compared byte-for-byte with the signed build. SHA-256: `a7dbbd87109809cb0413e8ef7b2f7b41880a0bd5ad7c4f89e3d29d6bebfd78d1`.
- This verifies the build artifact and delivery only. There was no real-device install, WebView provider stress test, Google sign-in test, profile cookie test or screenshot certification.


## 0.20.56 shared UI repair record

- Added a shared `MilaComponents` layer for headers, section titles, cards, settings rows/toggles, chips, primary actions, search/editor fields and empty states; migrated Settings, Downloads, Site Data, Site Permissions, Userscripts, profile controls and browser filter chips.
- Applied the same input/action styling and profile-specific palette to the script editor, favicon picker and custom-favicon dialog; consolidated duplicate create-script actions.
- Unified selected-chip/ripple feedback and card/row surfaces across tab switcher, bookmarks/history, downloads and profile tiles. Profile tile label foregrounds now use the profile's own palette.
- Rebuilt the new-tab page glyphs as small inline SVGs. The page sends an accent-aware foreground token to its search/add controls. Website `/favicon.ico` is attempted before remote fallbacks; cache namespace changed to invalidate older remote-first results.
- Fixed the accessibility large-target dimension policy: gutters/cards remain at normal density; only interactive targets are enlarged. Explicit parent dimensions for toolbar/chips now honor that setting.
- Extracted the contrast and touch-target policies into `MilaUiPolicy`, with deterministic checks for light/dark accents and enlarged target sizing.
- Desktop-browser previews of the start page were inspected in light (amber) and dark (blue) palettes. No Android emulator or attached physical device was available for visual interaction tests.
- Removed the unused favicon-picker string resource found by release lint.
- 0.20.57 validation: 116 core policy assertions passed, Android release lint reports no issues, and the release build compiled/packaged.
- APK: 747,278 bytes; versionCode 87; package `com.milagrobrowser.app`; minSdk 28; v3 signature and ZIP alignment verified.
- GoFile download `https://gofile.io/d/g3C5GH8u` was retrieved and byte-compared with the signed APK. SHA-256: `878e5ebb46a4de59c24c21d6c4392dfa3843a26f786a249fad6562f0a126aae4`; MD5: `101993a5315f901c7ea437bcbad2fd30`.


## Profile, start-page and native UI repair — 0.20.58

- Fixed favicon resolution to preserve explicitly selected image URLs, check the requested image before conventional website icon endpoints, accept small-but-valid icon files, isolate cache entries by explicit image URL and display a palette-tinted placeholder while loading.
- Rebuilt the start-page card spacing and Quick Access presentation. A hidden empty state no longer reserves space, and three-dot controls are offset above the favicon artwork. The native WebView bridge identifiers and action handlers remain in place.
- Refined the custom switch component and settings toggle rows. Added a layout-tool-compatible switch constructor, compact track/thumb geometry, aligned label/control sizing and accessibility state. Category icon badges use the active palette.
- Expanded shared dialog styling to include native switches, checkbox/radio controls, seek/progress indicators, spinners and text editors. Floating menus use consistent rounded accent/field icon surfaces.
- Downloads cards/menu actions were inspected and updated; bulk removal is scoped to successful downloads instead of also removing failed entries.
- Profile timestamps are now monotonically increasing for newly-created profiles. Existing profiles without creation metadata receive a shared legacy timestamp because no true original ordering exists in their stored unordered ID set. Manual sort persists an explicit order; drag targets have gutter fallback, target highlighting and edge scrolling.
- Profile-specific palette routing is used by profile menus and remains propagated across browser/settings/download/site-data/site-permission/userscript/icon-picker surfaces. Browser/profile/Quick Access/download menu dispatch closures were audited.
- Slot zero is the first valid isolated WebView process. Tests explicitly cover slot-00 Activity routing, process suffix parsing, ownership validation and preservation of existing named-profile decisions. This is source-level coverage, not a real Android first-launch test.

### 0.20.58 verification

- `verifyBrowserCorePolicies`: passed 142 deterministic assertions (including 17 profile-routing, 13 profile-sort and 10 slot-zero assertions).
- `:app:lintRelease`: passed; report states `No issues found.`
- `:app:assembleRelease`: passed. Kotlin compilation still emits deprecated-API and unused-result warnings; these are distinct from Android lint findings.
- APK: 763,774 bytes, package `com.milagrobrowser.app`, versionCode 88, versionName 0.20.58, minSdk 28, targetSdk 37. [GoFile download](https://gofile.io/d/FICTjrUx) was retrieved and compared byte-for-byte to the final signed APK. APK v3 signature and ZIP alignment verified. SHA-256: `70efb270ffdfc46f88c594c5b2a9c899a00fc68229550e7dcb35d3f0439a068c`; MD5 `469a78ca701975d8aada2cbf6e33121c`.
- Desktop Chrome preview checked the updated start page with representative data. No attached Android device or emulator was available, so native screen interaction, installed System WebView behavior, slot-00 first launch, Google OAuth, cross-profile cookie isolation and real download operations remain unverified.
