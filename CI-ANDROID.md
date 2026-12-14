# Android CI and emulator coverage

The project currently compiles against Android 17 / API 37. That SDK is distributed on the Android SDK preview channel, so CI installs the API 37 platform and Build Tools with `sdkmanager --channel=3`.

The GitHub Actions workflow `.github/workflows/android-five-emulators.yml` builds the app and runs policy checks and release lint, then installs the same debug APK on five independent Android emulators (API 28, 29, 31, 34 and 36). Each emulator launches `com.milagrobrowser.app` and checks that the expected package version is running.

The emulator matrix is a startup/install smoke test. It does not replace full profile-isolation, Google sign-in, tab retention, downloads, WebView provider, or long-running stability tests on real devices.
