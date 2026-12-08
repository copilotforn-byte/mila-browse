# No reflection-based libraries are used in the MVP.
# Keep this file for future WebView bridge / release hardening rules.

# JavaScript bridge methods are called by name from the bundled Mila home page.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.milagrobrowser.app.BrowserActivity$HomeBridge { *; }

# Browser components are addressed by stable profile-slot class names at runtime.
-keep class com.milagrobrowser.app.PrivateBrowserActivity { *; }
-keep class com.milagrobrowser.app.ProfileBrowserSlot*Activity { *; }
-keep class com.milagrobrowser.app.ProfileStorageSlot*Service { *; }
