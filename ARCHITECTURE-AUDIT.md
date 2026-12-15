# Mila Browse — Architecture Audit and Repair Plan

**Baseline examined:** 0.20.52 source  
**Status:** shared start-page, Settings and tab UI repair now present in 0.20.67; physical-device behavior remains unverified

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

## Shared native surfaces and navigation toolbar — 0.20.62

- Added `BrowserToolbarEngine` as the single layout resolver for Top, Bottom, Split and desktop toolbar modes. The address row no longer shares its width with every navigation button; an even-width dock is used for the action controls.
- Browser Activity uses `SOFT_INPUT_ADJUST_NOTHING`, while ordinary form activities retain `ADJUST_RESIZE`. The shared inset installer no longer adds IME height a second time as bottom padding. This pins the browser dock to the window rather than resizing it with the on-screen keyboard.
- Added `MilaSurfaceEngine` as the common entry point for dialogs, menus, selection surfaces, colour palettes and anchored panels. The settings/profile sort/style selectors and tab-group/bookmark selections use the same text-first selection surface.
- Profile Apps mode now uses transparent icon-first tiles and independent sizing/column count; it is no longer the Grid card with a different label.
- The tab switcher has a direct close action for each row, retains pin/group/clone/refresh actions, and avoids stretching low-resolution WebView favicons. High-resolution site touch icons are preferred and cached separately.
- Replaced the previous teal swirl image with the December 8 gradient ribbon mark. The image is alpha-backed; the adaptive launcher uses the dark background colour, and the shared mark is used by header, profile mark and Recents task imagery.
- Added an alphabetically ordered catalog of 97 Android vector resources from Google Material Icons, with Apache-2.0 licensing noted. Imported framework tint references use the Android framework attribute; compatibility aliases are limited to legacy drawable names.

## Single native surface engine and corrected toolbar — 0.20.63

- Corrected Top mode to keep only Back/Tabs on the top address row; it no longer creates a second navigation dock above the page. Button-bar moves the selected actions to the bottom dock, and Split distributes Back/Tabs above with Forward/Home/New tab below. More-button position is independent. Desktop input mode does not create a mobile bottom dock.
- The browser window uses `SOFT_INPUT_ADJUST_NOTHING`; API 30+ only applies system bars/display cutout insets and Android 9/10 applies the stable bottom navigation inset. Keyboard height is excluded from browser bottom padding.
- Expanded `MilaSurfaceEngine` into the single owner of common native UI rendering: dialog styling, floating menus, anchored panels, selection/multi-select popups, color palette, wallpaper gallery, address suggestions, surface/ripple/gradient shapes, cards, settings rows, toggles, headers, chips, editor fields and action controls.
- `UiKit` and `MilaComponents` are now compatibility facades for shared primitives and screen components. Their previous popup and component renderers have been moved into the shared engine; popup constructors exist only in `MilaSurfaceEngine`.
- The shared engine also applies system window surfaces/activity transitions and owns the edge-to-edge inset installation policy. The legacy `MilaWindowInsets.install` entry point is a compatibility facade; it no longer has a second inset implementation.
- Fixed primitive helper ownership so the central engine constructs its own drawable shapes/gradients directly rather than calling back into its compatibility facade. This avoids recursion when opening menus or rendering cards.

## Unified shape, control and profile sorting engine — 0.20.64

- Centralized the proportional corner geometry for native drawables, ripples, rounded-square icon/favicons, selected marks, wallpaper preview cards and custom Canvas illustrations in `MilaSurfaceEngine`. `FlatIllustrations` and the Android task/Recents icon now call the same Canvas rounded-rectangle helper. The only zero-radius surfaces are intentional full-bleed wallpapers and divider lines.
- Moved the `MilaSwitch` implementation into `MilaSurfaceEngine`. `MilaComponents` and `UiKit` now provide compatibility delegates; settings rows, quick-setting rows and toggle surfaces share the same switch state, track/thumb geometry and callback flow.
- Replaced square platform CheckBox selection marks in multi-select surfaces with shared rounded selection tiles. Toolbar buttons, More tools, accent colours, sort choices, wallpaper selection and generic choices use the central popup and panel geometry.
- The 20-entry Quick Settings catalogue added during the previous iteration has been removed in 0.20.65. No new Quick Settings panel is exposed; browser settings remain in their existing categories and are now routed through `BrowserSettingsEngine`.
- `BrowserMenuToolCatalog` supplies the 19 supported More tools to both the settings picker and browser menu. The obsolete Quick Settings menu entry has been removed.
- Added `toolbar_dock_position` with a default of `bottom`. The toggle is in Toolbar buttons selection, applies only to Button-bar mode, and is checked on browser resume. More-button placement remains independent, including the top-dock/bottom-More combination.
- Extended persistent profile usage tracking with last-use timestamps and open counts. Sort options now include recently/least recently used, most/least used, newest/oldest, A–Z/Z–A, colour and manual order. Reset manual order restores the newest-first order before returning to manual mode.
- Long-pressing a profile applies an accent surface and rounded outline to that profile tile only; the shared menu's own tool rows are not highlighted. The highlight is restored on popup dismissal.
- Wired the page-switcher address preference into both its fallback title and secondary domain line; a policy helper covers the enabled/disabled cases.

## Shared Quick Access, Settings and tabs — 0.20.65

- Rebuilt the shared WebView start page to contain the Mila Browse wordmark, search and one Quick Access section only. All normal profile WebViews load the same versioned HTML/CSS/JS; the native bridge supplies profile-specific Quick Access data, theme and wallpaper. Incognito uses the same start page renderer with Quick Access hidden.
- Quick Access icon corner radius and size are sourced from `MilaSurfaceEngine` and passed through the home bridge, matching the native profile-grid geometry. Native profile tile icon size is now 48dp in Grid/Apps and 40dp in List; Quick Access glyphs are 38dp.
- Removed the previously introduced Quick Settings panel/catalogue and removed its More-menu entry. No new Quick Settings options were added. Existing controls stay in their current Settings categories.
- Added `BrowserSettingsEngine` as the validated read/write boundary for global boolean/string/integer settings and profile `BrowserOptions`. SettingsActivity routes all preference mutations through it; BrowserActivity and ProfileDataTransfer use it for profile reads/writes. BrowserActivity refreshes the resolved profile options and applies mutable settings to live WebViews on resume.
- Settings toggles and rows share the `MilaSurfaceEngine` switch/row renderer. Fixed the row facade dropping subtitles. Existing setting actions (toolbar, accent, wallpaper, text/UA, downloads, permissions, profile settings, data actions) remain in their original screens rather than being copied into another panel.
- Centralized the 8 photo and 18 gradient wallpaper presets in `MilaWallpapers`. The common `MilaSurfaceEngine.showWallpaperPicker` handles global and profile wallpaper choices; the same catalog resolves the dashboard and profile home wallpaper URLs/gradients.
- Added `MilaSurfaceEngine.showTabSwitcher` as the shared tab-list renderer. BrowserActivity passes tab view models and callbacks, while the browser/tab session remains profile-local. The same renderer is inherited by Incognito and process-slot browser activities. Compact/comfortable rows, selection, favicon, groups, recently closed, close and More actions are rendered centrally.
- Replaced separate profile layout and sort header buttons with one compact controls icon that opens both sections in the shared floating-menu renderer. Reduced the incognito/settings controls, Settings category icons, profile icon dimensions and Quick Access favicon dimensions. The dashboard and start-page header wordmark now visibly reads “Mila Browse”.

## Verification performed — 0.20.65

- Clean `verifyBrowserCorePolicies`, `:app:lintRelease` and `:app:assembleRelease`: passed.
- Policy runner includes the shared settings registry, 19 More-tool definitions, toolbar policy, profile sort, common tab-label behavior, 8 photo/18 gradient wallpaper catalog entries and profile/Quick Access icon geometry.
- `:app:lintRelease`: **0 errors, 16 warnings**. Kotlin compiler deprecation and unused-result notices remain; no blanket warning suppression was added.
- Release APK package/version/minSdk/targetSdk manifest values checked. APK Signature Scheme v3 verification and ZIP alignment passed.
- Public GoFile folder `https://gofile.io/d/jzJDlTCV` was opened and its downloaded APK compared byte-for-byte to the signed local build. SHA-256: `6669a094e362038a30c746c39abbcbc803aa017407adf2f89126b397b571fd73`.
- A desktop browser preview checked the wordmark, search field and Quick Access-only start page. Physical Android install, native profile switching, Google sign-in, WebView cookie isolation, Android 9/10 keyboard behavior and live tab stress have not been device-tested in this environment.

## Verification performed — 0.20.64

- Clean `verifyBrowserCorePolicies`, `:app:lintRelease`, and `:app:assembleRelease`: passed.
- Policy runner passed its browser-core checks, including toolbar placement (23), profile sorting (20), quick-setting model transitions (60), More-tool registry/gates (40), rounded-corner geometry (4), and page-switcher label policy (8), alongside navigation, tabs, isolation routing and recovery checks.
- `:app:lintRelease`: 0 errors, 14 warnings. Kotlin compiler deprecation and unused-result warnings remain; they were not hidden by blanket suppressions.
- APK v3 signature verification, ZIP alignment and manifest checks passed. The GoFile 0.20.64 download was compared byte-for-byte with the signed local APK.
- No physical-device install, Android System WebView provider matrix, Google sign-in, multi-profile cookie isolation, keyboard behavior or native visual regression test was run in this environment.

## Previous verification — 0.20.63 and earlier

- Earlier release checks and source-level work are retained in the preceding version sections. The 0.20.61 GoFile verification details are preserved in README history.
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


## Shared runtime, start page and keyboard/back repair — 0.20.59

- `MilaBrowserEngine` now owns the shared tab session and navigation state for every profile Activity. Its tab operations and limits are consumed by BrowserActivity instead of an Activity-owned parallel tab/session list.
- `MilaActivity` centralizes predictive/system Back dispatch for Browser, Dashboard, Settings, Downloads, Site Data, Site Permissions and Scripts. `MilaBackPolicy` is the pure ordered decision policy. Android 13+ callback registration is isolated to a nested API-33 registration class so the base Activity does not expose the newer callback type on Android 9/10.
- `MilaWindowInsets` is shared by top-level screen roots. The OS controls keyboard position/resize; popup windows no longer set a separate keyboard adjustment mode.
- Profile GridView owns item click and long-press routing; recycled tile children are passive. Interrupted reorder mode is cleared and rebound on resume. Profile opening is de-duplicated by a temporary profile-ID gate.
- Existing profile tasks are foregrounded by matching their stable document URI. No new task is made when that task is found. A transparent M logo is shown only for a newly recreated/starting profile; the initial browser surface is kept alive beneath it and revealed when its active page commits.
- All profile processes use the same tab/navigation/UI/Back/page-optimization code. WebView storage remains isolated by named profiles or the preassigned per-profile process slot; the shared runtime does not merge cookie stores.
- Rebuilt the home page without SVG elements. Quick Access, Bookmark and Recent rows are compact, labelled and bold; lists are single-column. The same bridge API is retained. Existing profile raster wallpapers and gradients are preserved without vector overlays.
- Added a page optimization engine with persistent per-profile controls: lightweight mode, animations, CSS transitions, visual effects and complete stylesheet disabling/restoration. It observes late-added stylesheets while CSS is disabled. The engine applies in place to current documents and on every new page commit; script/settings changes do not require destructive page reloads.
- Central app animation preference controls activity transitions, dialogs and floating menus; separate website preferences control content animations. The App animation preference is global, while website optimization options can be overridden per profile.
- The 0.20.59 core suite passed 171 deterministic assertions. Android static lint reported no issues and the release APK was signed, aligned and verified.
- No physical device is attached. Browser preview, JVM policy execution, Android resource linking, release lint and APK integrity checks do not replace real-device verification of slot-00 first launch, system keyboard behavior, WebView renderer/provider behavior, OAuth or cross-profile cookies.


## Shared Back and profile resume hardening — 0.20.60

- `MilaActivity.setBackHandler` supports the common IME-first Back rule. Auxiliary Activities hide the OS keyboard before executing their close action; Browser, Settings and Dashboard opt into their own richer Back state machines. The input method itself remains owned/positioned by Android.
- `BrowserProfileResumePolicy` is a pure policy used by BrowserActivity. It prevents re-navigation on resume when a selected tab is still loading or its renderer is unresponsive, and permits fallback only for a blank WebView with no active load/recovery.
- Removed the transition call from Settings `buildScreen`; Activity transitions are now only applied around real launches and finishes.
- `verifyBrowserCorePolicies` passes 179 deterministic assertions. Clean `clean verifyBrowserCorePolicies :app:lintRelease :app:assembleRelease` completed successfully; Android lint reports `No issues found.`
- APK: 768,148 bytes; package `com.milagrobrowser.app`; versionCode 90 / versionName `0.20.60`; minSdk 28; targetSdk 37. APK ZIP alignment and v3 signature passed. SHA-256: `06b94e6979a9ef1f6a2ed8fa629c5041103a36fa5fbd3d818de8ffe2f3a64e9f`; MD5: `a3e9e61678c4d1d615f47148434ada4d`.
- Public [GoFile download](https://gofile.io/d/XYeD52ia) was opened in Chrome, downloaded and compared byte-for-byte with the local signed APK. Its hashes, signature, package and version all match.
- No physical device is attached, so system IME behavior, actual Recents task rendering, profile-slot switching, WebView cookies and OAuth still need handset validation.


## Tab transition and profile backup consistency — 0.20.61

- Centralized browser history traversal through `BrowserActivity.traverseHistory`; toolbar Forward, keyboard Forward, menu Back/Forward and ordered system Back now all advance navigation epoch before calling WebView history traversal. The state machine clears stale pending/loading/recovery flags consistently.
- Added `BrowserNavigationStateMachine.beginCacheFallback`. The one-time cached retry advances navigation epoch, preserves the retry-attempt gate and clears the stale offline failure overlay before the same URL is retried from WebView cache. This prevents late callbacks from the failed network attempt being accepted as the active page.
- Offline-archive tab creation now calls `navigateTo`, not `WebView.loadUrl` directly, and thus passes through the same profile settings and navigation state. Home-on-home refresh now uses `reloadWithSmartCache`.
- Removed duplicate Pin/Unpin list refresh and an extra Profile settings divider.
- Added missing `fontFamilyPreset` to profile backup JSON export/import. Existing version-1 backups without the optional key remain valid; the import keeps the destination profile's current font when the field is absent and normalizes unknown values to System default.
- `verifyBrowserCorePolicies` passed **195 deterministic assertions**. The clean `clean verifyBrowserCorePolicies :app:lintRelease :app:assembleRelease` build passed and Android lint reports `No issues found.`
- APK: 768,148 bytes; package `com.milagrobrowser.app`; versionCode 91 / versionName 0.20.61; minSdk 28; targetSdk 37. ZIP alignment and APK Signature Scheme v3 passed. SHA-256: `b5324b4f2437a777bd19b47eeddedf3445835408d5b61538e2bb2c690ef0c971`; MD5: `ad63044d46e7b07e359f53ba00992c08`.
- Public [GoFile download](https://gofile.io/d/RSLzPtGB) was opened in Chrome, downloaded and compared byte-for-byte; its hashes, signature, package and version match the local APK.
- No physical Android device is attached. These checks do not validate real WebView back-stack behavior, OEM IME behavior, multi-profile cookie separation or Google login on a handset.


## 0.20.67 UI/runtime audit

The browser toolbar layout plan now exposes all Top-mode buttons and supports the top dock in both Button and Split modes. The BrowserActivity forces the native system IME with no window resize and the shared inset policy excludes IME dimensions. General defaults and per-profile overrides are read/written through BrowserSettingsEngine. The profile tile owns its rounded foreground ripple. The tab switcher is a common one-column task list. The common dialog helper applies its rounded window before returning. The 97-resource AndroidVectorCatalog is grouped and sorted for the profile icon picker.

## Crash-path and dialog repair — 0.20.68 candidate

- Guarded profile storage-slot lookup during `BrowserActivity.onCreate`. A stale or conflicting saved owner/index now logs a route error, preserves the existing WebView data directory, reports the problem, and exits that Activity instead of throwing before the normal startup error handler.
- Removed the final `decorView.setBackgroundColor(Color.TRANSPARENT)` in `MilaSurfaceEngine.showDialog`; it replaced the rounded window drawable that `styleDialog` had just applied. Dialog styling now has one owner and the rounded background remains intact.
- The handset crash has not yet been reproduced in this environment: no Android device/emulator or `adb` is available. The release candidate therefore still needs the user's crash screen/stack trace and on-device validation before the original crash can be called resolved.

## Brand asset corruption repair — 0.20.69 candidate

- Root cause confirmed: the `mila_browse_logo.webp` introduced in 0.20.67 is not decodable. ImageMagick reports `insufficient image data`; the WebP chunk parser showed an extended `VP8X` + `ALPH` + `VP8` file that the decoder rejects. This asset was shared by the adaptive launcher icon, Android 12+ splash icon, launch background, browser bootstrap and in-app logo views.
- Restored the prior valid 384×384 transparent gradient infinity/ribbon artwork from Git history, converted it to lossless RGBA PNG, and removed the malformed WebP. All consumers retain the same `mila_browse_logo` resource ID/name, so no UI or icon call site had to be rewritten.
- Verified the restored artwork decodes in ImageMagick; a standard-library PNG checker validates chunk CRCs, dimensions, alpha channel and the full decompressed pixel-row length.
- This directly addresses the identified logo decode failure. The APK still needs real-device launch testing to verify OEM-specific splash/launcher behavior.

## User-provided branding and AMOLED launch — 0.20.70 candidate

- Replaced the prior infinity artwork with the user's uploaded multicolor M orb. The file has a transparent canvas and is stored as a 384×384 indexed PNG with explicit transparency; its palette, alpha table, chunk CRCs and decompressed pixel data are validated by `tools/verify_brand_asset.py`.
- Kept the white adaptive-icon background as the only white logo tile (`mipmap/mila_launcher.xml`). The dashboard brand mark is transparent over its parent surface.
- App launch/profile Activity backgrounds remain pure black via the shared launch layer; Internal.Light initial status/navigation bars are now black with light system icons until runtime palette styling is applied.
- Task/Recents branding uses a black canvas rather than drawing a second white rounded tile.
- Both the early profile bootstrap and later profile-loading overlay now use an opaque AMOLED-black root/window; neither draws a white tile or clips the transparent logo.

## Cross-process application-state repair — 0.20.72 working tree

- Confirmed the AndroidX named-profile route and legacy process-slot route both reuse the same `BrowserActivity`, `MilaBrowserEngine`, WebView configurator, native surface engine and action code. Profile storage is selected once and remains pinned; existing cookie partitions are not moved during this repair.
- The legacy compatibility route deliberately hosts each profile in its own Android process and WebView data-directory suffix. Android `SharedPreferences` does not support multi-process use, so independently cached preference instances could return stale profile metadata and settings or overwrite concurrent changes.
- Added `MilaPreferenceProvider` in a dedicated `:mila_state` process. It is non-exported and is now the only process opening the existing preference XML files. All 47 app-level SharedPreferences access points use a type-preserving proxy through that provider; preference filenames, keys and value types remain unchanged, so existing profile/settings data is read in place rather than migrated or deleted.
- Provider operations are synchronized per preference file. Fallback slot reservation, backend pinning and release are atomic provider operations, so two clients cannot reserve the same profile slot through a read-then-write race. Profile backend markers are invalidated in the caller cache and published through ContentResolver change notifications.
- The proxy preserves `SharedPreferences` value types and defensive-copy behavior for string sets. `Editor.clear()` follows Android's documented ordering (clear first, then staged puts/removals); null string/string-set values remove the key.
- Verification so far: Debug Kotlin and unit-test compilation passed; `verifyBrowserCorePolicies` passed all reported checks; release lint completed. A combined clean release build was interrupted when the Gradle daemon disappeared during R8. A separate successful signed APK has not yet been produced.
- Device-only gate still outstanding: Android 9/10 process-slot profile launch, create/rename/delete, cross-process settings/bookmark/history/tab restoration, profile isolation, Google login and download flows require an actual handset or emulator. No profile data was cleared or migrated.


## Tab renderer and session identity repair — 0.20.82

- Centralized profile, per-profile tab, and warm-background renderer capacities in `MilaBrowserLimits` so the dashboard, profile store, session engine, and renderer policy share 20 / 20 / 5 limits.
- Fixed renderer planning so URL-only cold tab records do not consume one of the five live background renderer slots. The most-recent *live* background WebViews now retain the warm budget; other live views are evicted only when outside that set.
- Fixed tab-session removal to use object identity, matching the identity contract already used by `contains`, `select`, and `replaceAt`; custom tab equality can no longer remove the wrong tab.
- Added regression cases for cold-record renderer accounting, zero live background renderers, centralized capacity values, and equal-but-distinct tab instances.
- Verification: `verifyBrowserCorePolicies`, `lintDebug`, and `assembleDebug` passed for the source changes. Release lint/signing and package verification are being run for this version.
- Emulator gate: the Ramus and ApkRunner free quotas on this account are already exhausted for December 2026; the Box host has no Android Emulator binary or KVM device. No emulator or handset run is claimed for this release.
- Google OAuth constraint: Google blocks OAuth authorization in embedded WebViews. System browser / Custom Tab authentication is the supported alternative, but its cookies are not the profile's isolated WebView cookies; this cannot be bypassed by UA spoofing.
- Release artifact: `MilaBrowse-0.20.82.apk`, 920,386 bytes; package `com.milagrobrowser.app`; versionCode `112`; versionName `0.20.82`; minSdk `28`; targetSdk `37`.
- Release checks: `verifyBrowserCorePolicies`, `lintRelease` (`No issues found`), and `assembleRelease` passed. APK Signature Scheme v3 verification passed; ZIP alignment passed. Signing certificate SHA-256: `bab5614eb5a6f7cc6f6d39a4fad269f22f280d2f27927d8811c54dd62477f9b0`.
- APK SHA-256: `a56e735eca228a31ca9abff8617ab6ec568fb11b114a873ad76bbb358ca5fcd1`; MD5: `074c97b4ba52447a4b2cb2ac7ef4c6bc`.
- Public GoFile page: `https://gofile.io/d/RQPLgljc`. The page's Download action was exercised and the downloaded 920,386-byte APK was compared byte-for-byte against the build output; the SHA-256 matched exactly.
- Build reliability: Gradle is configured for a single sequential build with in-process Kotlin compilation and a 3 GiB heap. This avoids concurrent oversized Gradle/Kotlin daemons that previously caused the limited build host to kill the release build.


## Major rebuild candidate — 0.20.84 (2026-12-15)

### Architecture changes in the current branch

- Consolidated browser Back dispatch on `ComponentActivity` / `OnBackPressedDispatcher`; BrowserActivity uses one ordered `MilaBackPolicy` decision path for keyboard dismissal, address focus, loading, WebView history, tab closing, private-window completion and dashboard exit. Toolbar history actions query the selected tab's live WebView `canGoBack` / `canGoForward` state before traversing.
- Made `MilaBrowserEngine` the source for the ordered tab collection and selected-tab state. All new/restored tab records pass through `registerTab`; duplicate session IDs and tab-limit overflow are rejected before the UI can observe them. The New Tab gesture has a narrow duplicate-delivery gate, and new tabs use the bundled home asset.
- Kept each tab's `WebView`/history and navigation metadata associated with its tab identity. Navigation start, commit/finish and asynchronous title/favicon callbacks refresh the tab switcher without recreating a WebView. Session state remains persisted through the existing per-profile session manager.
- Removed the Bookmarks block from the default profile home; Quick Access and the search surface remain. Bookmarks stay available from the browser's profile tools/library rather than the default start page.
- Kept the single `MilaBrowserChromeLayoutEngine` as the native toolbar composer and extended its pill-style geometry with style, height, radius, icon-size, button visibility and dock-position inputs. Global and per-profile customizations are persisted separately.
- Added per-profile/global tab preview height and grid-card width. Height/width no longer participate in the toolbar rebuild signature. Grid density is resolved from the selected profile's requested card width.
- Added six more gradient hue families (Ocean, Forest, Sunrise, Candy, Twilight, Ember) beside Aurora, Vivid, Sunset and Complementary. The options are stored with profile preferences and validated during profile backup import. The profile home bridge now uses the effective profile tint-strength selection rather than always reading the global tint.
- Added `BrowserSettingsEngine.requiresWebViewUpdate` to distinguish page-engine settings from purely visual settings. BrowserActivity no longer reapplies every WebView option after toolbar/tab sizing or similar presentation-only changes. Settings content changes are applied inside the current Settings Activity and preserve scroll position within the selected category.
- Address-bar IME requests use `WindowCompat.getInsetsController(...).show(Type.ime())`; the browser window retains the `ADJUST_NOTHING` policy and shared edge-to-edge/IME-inset handling. This avoids destroying or navigating the WebView as a keyboard workaround.
- Extended the host-served WebView fixture and smoke script to exercise webpage text input/IME visibility, HTTP + JavaScript, history Back/Forward, title-based tab preview, new-tab preview and profile cookie/localStorage isolation.

### Verification evidence for this candidate

- Local command passed: `:browser-core:verifyCorePolicies :app:verifyBrowserCorePolicies :app:lintDebug :app:lintRelease :app:assembleDebug :app:assembleRelease`.
- `bash -n scripts/android-emulator-smoke.sh` and `git diff --check` passed.
- New deterministic policy assertions cover all ten gradient presets producing distinct secondary/tertiary pairs, tab-grid sizing at three card widths, and visual-only options not requesting a WebView settings pass.
- The local release APK is emitted as `app-release-unsigned.apk`; no production signing credentials/configuration were found, so it is not a distributable release. Debug APK is approximately 12 MB.
- Android SDK repository metadata produced network-unreachable warnings on the Box host; builds used already-installed/cached SDK components and completed. Kotlin deprecation and unused-result warnings remain in legacy areas; Android lint tasks passed.

### Acceptance status and remaining limits

- The exact API 31 / API 36 acceptance evidence is recorded in the following section, for commit `567bae2`; both required emulator suites passed on that revision.
- The original reference toolbar screenshot was not present in the mounted project tree, so a pixel-by-pixel comparison has not been performed.
- The keyboard suite verifies that the system keyboard becomes visible for webpage input, but it does not measure or claim a 1–100 ms response target. OEM IMEs and physical-device viewport behavior still need broader validation.
- Android 9/10 physical-device compatibility, end-to-end downloads, renderer recovery under memory pressure, OEM keyboard variance and broader website compatibility remain outside the two-emulator acceptance suite.
- Google restricts OAuth authorization in embedded WebViews. Mila Browse uses the supported system-browser flow for Google authorization; that flow does not share the isolated profile WebView cookie jar. No per-profile Google WebView OAuth session guarantee is claimed.
- `assembleRelease` passed, but the release output remains unsigned because no authorized production signing configuration is present. The CI debug APK is the artifact installed by the emulator matrix; this is not yet a distributable production release.


## 0.20.84 emulator acceptance — commit `567bae2` (2026-12-15)

The rebuilt candidate has now passed the required API 31 / API 36 GitHub Actions matrix on the same source revision.

- Source commit: `567bae2da598c632ce2d7fe779907547a5329c8b` on `rebuild/complete-ui-common-engine`.
- CI run: [Android build and emulator checks #2](https://github.com/copilotforn-byte/mila-browse/actions/runs/49589287626); clean build, browser policy checks, Android debug/release lint, release assembly and debug APK upload all passed.
- Android 12 / API 31 job `152705253442`: passed. Android 16 / API 36 job `152705253630`: passed. Both emitted `EMULATOR_SMOKE_OK`.
- Both emulators passed the starter ChatGPT profile launch, browser chrome identity/address/tab controls, HTTP and JavaScript, webpage input and system keyboard visibility, Back/Forward, title-based tab preview, starter Quick Access and new-tab creation/home-data checks.
- Both completed two-profile cookie and localStorage isolation checks. Profile 1 and Profile 2 values were verified independently, including an empty third-party/default profile store and the reverse profile-switching round trip.
- Both completed `PROFILE_PAGE_PRESERVED_AFTER_SETTINGS_OK`: opening profile Settings and changing its toolbar did not discard the active webpage.
- Per-profile toolbar scope was verified on both Android versions: Profile 1 selected a bottom navigation dock and bottom More button; Profile 2 retained the app-wide top defaults. Reopening Profile 1 restored its own bottom placement.
- `PROFILE_TOOLBAR_RESTORE_AFTER_RESTART_OK` passed on both emulators after force-stopping and relaunching the app. The profile's layout and placement preferences remained saved.
- The UI smoke harness now treats the WebView home page by its document title plus a fresh `MilaHomeBridge` profile Quick Access data request. This avoids relying on HTML child labels that Android 16's WebView accessibility provider does not expose even though the page is visibly rendered.
- The final crash gate now identifies failures in `com.milagrobrowser.app` rather than treating a separate Android `UiAutomation` accessibility-service Binder exception as an application crash.

This acceptance is limited to the automated API 31 and API 36 emulator matrix. It does not certify Android 9/10 physical devices, OEM keyboards, Google identity-provider sign-in, download completion, memory-pressure renderer recovery or the reference screenshot's pixel-level layout comparison. The release output remains unsigned because no authorized production signing configuration is present; the CI debug APK is the artifact installed by the emulator tests.
