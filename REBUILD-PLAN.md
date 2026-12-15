# Mila Browse — major rebuild plan

This plan governs the current rebuild branch. A build passing is a prerequisite, not an acceptance result. No unfinished feature is to be labelled complete.

## Platform baseline

- Minimum supported Android: API 28 (Android 9).
- Required acceptance devices: API 31 (Android 12) and API 36 (Android 16).
- Preserve the existing package, profile IDs, preference keys, WebView process/storage assignments, and user data unless a migration is separately designed and verified.
- Keep Google identity-provider restrictions intact; do not spoof a user-agent or bypass embedded-WebView OAuth policy.

## Architecture decisions

1. **Activity and Back:** use AndroidX `ComponentActivity` and its lifecycle-aware `OnBackPressedDispatcher` as the one Back entry point. Keep browser-specific priority rules in a pure navigation policy; system Back, toolbar Back, and hardware Back call the same command.
2. **Navigation:** keep one navigation-state owner per tab. A WebView history operation is allowed only after checking the selected tab's actual `canGoBack`/`canGoForward` state. Page-start, page-commit, page-finish, stop, and renderer failure update that tab's state; they do not recreate the Activity or WebView.
3. **Tabs:** one tab-session collection owns add/select/close/replace. New tabs load the Mila home document by default; URL changes update title/favicon/snapshot only for the tab that emitted the callback. Restoring a tab must not also trigger a second initial-tab path.
4. **Profiles:** profile-specific WebView data directories/processes or supported named WebView profiles remain the only storage isolation boundary. Settings, tool actions, downloads, and permissions must carry the explicit profile ID and originating tab ID.
5. **Keyboard/window:** the browser keeps `adjustNothing` so the root is not resized by an uncoordinated legacy path; the browser root explicitly consumes the IME inset and follows `WindowInsetsAnimationCompat`. This moves the viewport/chrome above the keyboard without destroying or reloading the WebView. Android 12 and 16 tests must exercise both the address field and a webpage form field.
6. **Chrome and customization:** render the responsive toolbar in one layout engine from persisted style/size tokens. Global appearance defaults and profile overrides have separate storage and precedence. A setting must change the visible renderer, not just its label.
7. **Settings/tools:** use one settings category catalogue and explicit global/profile setting scopes. Tools are actions with a defined owner and tab/profile context; settings are persisted preferences, not duplicate menu entries.

## Rebuild phases and exit gates

### Phase A — foundation and reproducible tests
- Replace manual Back callback registration with AndroidX dispatcher.
- Fix IME inset handling without WebView recreation.
- Move emulator acceptance matrix to API 31 and 36.
- Expand the real-UI smoke suite and retain logs, accessibility tree, screenshot, task/process list, and fixture request report.

**Gate:** clean policy build and lint; both emulators launch the starter profile, pass home/HTTP smoke, and complete an isolated two-profile storage round-trip.

### Phase B — navigation and tab lifecycle
- Consolidate all tab list mutations behind one controller.
- Make open-tab, close-tab, duplicate, restore, and popup creation paths explicit and idempotent.
- Keep navigation state, forward history, pending URL, last committed URL, and title/favicon tied to a stable tab ID.
- Verify the new-tab home preview, title-based previews, and configurable DP tab dimensions.

**Gate:** API 31/36 tests cover back/forward, two-tab switching, close/restore, new-tab count, title update, and state preservation without extra loads.

### Phase C — toolbar and customization hub
- Replace the current split toolbar composition with a responsive rounded-pill toolbar (Home, address/search, tab counter, overflow; navigation controls remain configurable).
- Put all interface customization under Settings → Customizations with logical subcategories.
- Add profile overrides for supported toolbar/tab dimensions and colours; keep app-wide defaults separate.
- Add curated gradient presets and make accent strength observable on the native toolbar, controls, and home page.

**Gate:** settings selections survive process restart and profile switches; API 31/36 screenshots and dimensions are reviewed at phone and wide-window sizes.

### Phase D — tools and application audit
- Separate global tools from profile actions.
- Verify downloads, bookmarks, history, user scripts, site permissions, page actions, data export/import, and privacy operations respect profile/tab scope.
- Audit lifecycle, adaptive layout, performance, accessibility, and WebView renderer recovery.

**Gate:** feature-specific tests and no new lint errors; no profile-scoped operation crosses profile IDs.

## Evidence policy

Every gate records the commit SHA, emulator API level, exact smoke cases, result, and retained evidence. A failed gate must stay visible and be fixed before acceptance. CI API 31/36 coverage supplements, but does not replace, final physical-device checks. A release is not complete without a production signing configuration and a separately verified release artifact.

## Current candidate status — 0.20.84 (2026-12-15)

This is a working candidate, not a release acceptance declaration.

### Implemented in the current rebuild branch

- Central AndroidX Activity Back dispatch with a single browser back-priority policy; toolbar Back/Forward use the selected WebView's actual history.
- Single tab-session insertion path, duplicate session-ID rejection, 220 ms duplicate gesture gate, bounded per-profile tabs, and explicit cold-tab restoration.
- Per-tab page URL/title/favicon/navigation state; native tab previews now receive page-start and late title/icon changes.
- Start page no longer includes the Bookmarks section. New tabs route through the bundled Mila home page.
- One responsive toolbar layout engine with rounded toolbar styling and separate global/profile layout tokens.
- Profile/global customization options include tab preview height and grid-card width, toolbar dimensions/radius/icon size, gradients and tint strength; new gradient choices are persisted and transferred in profile backup JSON.
- Visual-only profile changes no longer run the full WebView settings pass. Settings content re-renders in place and keeps the current category's scroll position after a value change.
- Browser address input requests the IME through AndroidX `WindowInsetsControllerCompat` semantics. The browser root keeps a stable no-resize window policy and applies IME insets without rebuilding the WebView.
- Expanded emulator smoke script covers API 31/36, dashboard/starter profile, browser chrome, HTTP/JavaScript, webpage keyboard/input, WebView Back/Forward, title preview, new-tab preview and profile cookie/localStorage isolation.

### Local verification completed

- `bash -n scripts/android-emulator-smoke.sh`: passed.
- `git diff --check`: passed.
- `:browser-core:verifyCorePolicies`: passed.
- `:app:verifyBrowserCorePolicies`: passed, including newly added gradient, card-width and WebView-settings-scope assertions.
- `:app:lintDebug` and `:app:lintRelease`: passed.
- `:app:assembleDebug` and `:app:assembleRelease`: passed.
- The local release output is **unsigned** (`app-release-unsigned.apk`); it is not a publishable install artifact. Debug APK build size is about 12 MB.

### Outstanding acceptance gates

- Run this exact revision on API 31 (Android 12) and API 36 (Android 16) using the GitHub Actions Android emulators. The Box build host does not contain `adb` or an Android Emulator binary.
- Resolve any failures found by those real UI/WebView smoke runs and rerun both API levels.
- Review the resulting emulator screenshots/accessibility dumps for the reference toolbar proportions and compact tab previews. The original screenshot file was not present in the mounted project tree during this pass, so a side-by-side visual comparison is still pending.
- Confirm device keyboard response on both emulators; the implementation uses the recommended AndroidX IME controller API, but a hard 1–100 ms latency cannot be guaranteed by app code or claimed without device measurements.
- A production-signed release artifact requires the project's authorized release signing configuration and verification; do not distribute the unsigned release output.
- Minimum API 28 / Android 9–10, OEM keyboards, Google sign-in, downloads and renderer recovery still require broader device coverage beyond the two requested emulator API levels.
