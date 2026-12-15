package com.milagrobrowser.app

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/** Single source of truth for WebView settings applied to every browser tab. */
internal object BrowserWebViewConfigurator {
    /** Apply settings that are invariant for the lifetime of a WebView instance. */
    @SuppressLint("SetJavaScriptEnabled")
    fun configureNewView(
        context: Context,
        view: WebView,
        options: BrowserOptions,
        palette: Palette,
        useSavedWebsiteCache: Boolean
    ) {
        view.setBackgroundColor(palette.material3Colors.background)
        val settings = view.settings
        applyPageOptions(
            context = context,
            view = view,
            options = options,
            useSavedWebsiteCache = useSavedWebsiteCache,
            javaScriptEnabled = options.javaScript
        )
        settings.apply {
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            setOffscreenPreRaster(false)
            allowFileAccess = false
            allowContentAccess = true
        }
    }

    /** Apply mutable per-profile settings without rebuilding the WebView or tab. */
    @SuppressLint("SetJavaScriptEnabled")
    fun applyPageOptions(
        context: Context,
        view: WebView,
        options: BrowserOptions,
        useSavedWebsiteCache: Boolean,
        javaScriptEnabled: Boolean = options.javaScript
    ) {
        view.settings.apply {
            this.javaScriptEnabled = javaScriptEnabled
            domStorageEnabled = true
            loadsImagesAutomatically = options.loadImages
            blockNetworkImage = !options.loadImages
            javaScriptCanOpenWindowsAutomatically = options.allowPopups
            setSupportMultipleWindows(true)
            mediaPlaybackRequiresUserGesture = !options.allowAutoplay
            builtInZoomControls = options.zoomControls
            displayZoomControls = false
            textZoom = options.textZoom
            BrowserFontCatalog.apply(this, options.fontFamilyPreset)
            safeBrowsingEnabled = options.safeBrowsing
            userAgentString = UserAgentCatalog.resolve(context, options.userAgentPreset, options.customUserAgent)
            applyCache(this, useSavedWebsiteCache)
        }
        view.importantForAutofill = if (options.useSystemAutofill) {
            View.IMPORTANT_FOR_AUTOFILL_YES
        } else {
            View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        applyDarkWebPages(view.settings, options.darkWebPages)
    }

    /** Reuse fresh HTTP resources but validate stale ones with the origin server. */
    fun applyCache(settings: WebSettings, useSavedWebsiteCache: Boolean) {
        settings.cacheMode = if (useSavedWebsiteCache) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_NO_CACHE
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
    }

    private fun applyDarkWebPages(settings: WebSettings, enabled: Boolean) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            runCatching { WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, enabled) }
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            runCatching {
                WebSettingsCompat.setForceDark(
                    settings,
                    if (enabled) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF
                )
            }
        }
    }
}
