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

- Extract navigation/address handling, WebView setup/client callbacks, site permission handling, download orchestration, and tab actions from `BrowserActivity` into independently testable components.
- Extract preferences/profile settings state from `SettingsActivity` into repositories and typed settings models. Add versioned preference migrations and validate every control against the actual WebView setting it changes.
- Complete per-site permission coverage only where Android System WebView exposes a real permission surface. Camera, microphone and geolocation are present; notifications/push and full popup controls are not complete.
- Extend export/import only with explicitly supported, privacy-safe data. WebView cookies/local storage, passwords, and downloaded file contents are not part of the current profile backup.
- Decide the password solution before claiming password management: the current application delegates to Android Autofill and does not include an encrypted first-party vault.
- Build an actual translation workflow before describing translation as integrated; the current action is an external Google Translate hand-off.

### P2 — Cohesive UI and design system

- Establish one token source for spacing, type scale, icon sizes, shape radii, elevation, surfaces, and accent roles. Remove duplicated ad-hoc dimensions and color blending in screen-specific code.
- Rebuild browser chrome, tab switcher, profile dashboard, settings cards and floating menus from shared components rather than screen-by-screen overrides.
- Keep labels short and functional; avoid explanatory subtitles unless they clarify a consequential setting.
- Capture screenshots at multiple densities, font scales, light/dark/AMOLED modes, and profile accent strengths. Use those screenshots as review artifacts before making more visual changes.
- Validate the saved Mila infinity mark and launcher/splash/header assets at their actual rendered sizes. The current repair has not changed the brand artwork.

## Release gate

Do not call Mila Browse complete or publish an architecture repair as a polished browser until P0 instrumentation passes on real Android devices, freeze reports are reproducible and addressed, and P2 visual review is done against screenshots. A successful Gradle build and lint run only establishes that the source compiles and passes static lint checks.
