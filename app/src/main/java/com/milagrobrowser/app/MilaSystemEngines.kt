package com.milagrobrowser.app

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.createBitmap
import android.graphics.Color

/** One tab/navigation engine implementation is hosted by every isolated profile Activity. */
internal class MilaBrowserEngine<T : BrowserTabIdentity>(
    homeAlias: String,
    homeAssetUrl: String,
    homeAssetPrefix: String,
    val maximumTabs: Int = 20,
    val maximumWarmBackgroundTabs: Int = 5
) {
    val tabs = BrowserTabSession<T>()
    val navigation = BrowserNavigationStateMachine(homeAlias, homeAssetUrl, homeAssetPrefix)

    fun canCreateTab(): Boolean = tabs.size < maximumTabs
    fun add(tab: T) = tabs.add(tab)
    fun select(tab: T?) = tabs.select(tab)
    fun remove(tab: T): Boolean = tabs.remove(tab)
    fun contains(tab: T): Boolean = tabs.contains(tab)
    fun replaceAt(index: Int, tab: T) = tabs.replaceAt(index, tab)
    fun clear() = tabs.clear()
}


/** Base Activity: all app surfaces share the same predictive/system Back registration. */
open class MilaActivity : Activity() {
    private var systemBackDispatcher: MilaBackDispatcher? = null
    private var recentsIconBitmap: Bitmap? = null

    /** Screen-owned IME policy: browser controls stay fixed; ordinary forms resize. */
    protected open fun softInputAdjustment(): Int = android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE

    protected fun setBackHandler(handler: () -> Unit, dismissImeFirst: Boolean = true) {
        systemBackDispatcher?.unregister()
        systemBackDispatcher = MilaBackDispatcher(this) {
            if (dismissImeFirst && dismissInputMethod()) return@MilaBackDispatcher
            handler()
        }.also { it.register() }
    }

    private fun dismissInputMethod(): Boolean {
        if (!MilaBackPolicy.shouldDismissIme(MilaWindowInsets.isVisible(window))) return false
        val focused = currentFocus
        val token = focused?.windowToken ?: window.decorView.windowToken
        if (token != null) {
            (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                ?.hideSoftInputFromWindow(token, 0)
        }
        // Keep focus until the editor itself handles the next Back. This avoids
        // closing its screen on the same press that dismisses the system keyboard.
        window.decorView.requestApplyInsets()
        return true
    }

    protected fun setTaskBrand(label: String) {
        val bitmap = recentsIconBitmap ?: run {
            val dimension = (56f * resources.displayMetrics.density).toInt().coerceAtLeast(56)
            val created = createBitmap(dimension, dimension)
            val canvas = Canvas(created)
            val backing = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            val corner = dimension * 0.22f
            canvas.drawRoundRect(0f, 0f, dimension.toFloat(), dimension.toFloat(), corner, corner, backing)
            val mark = getDrawable(R.drawable.mila_browse_logo)
            if (mark == null) {
                created.recycle()
                return
            }
            val inset = (dimension * 0.09f).toInt()
            mark.setBounds(inset, inset, dimension - inset, dimension - inset)
            mark.draw(canvas)
            created.also { recentsIconBitmap = it }
        }
        @Suppress("DEPRECATION")
        setTaskDescription(android.app.ActivityManager.TaskDescription(label, bitmap, Color.TRANSPARENT))
    }

    @Suppress("DEPRECATION")
    override fun onResume() {
        super.onResume()
        window.setWindowAnimations(
            if (AppPrefs.bool(this, "app_animations_enabled", true)) R.style.MilaWindowAnimations else 0
        )
        window.setSoftInputMode(softInputAdjustment())
        setTaskBrand(title?.toString()?.takeIf { it.isNotBlank() } ?: "Mila Browse")
    }

    @Deprecated("System Back is handled by MilaBackDispatcher")
    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("GestureBackNavigation")
    override fun onBackPressed() {
        val dispatcher = systemBackDispatcher
        if (dispatcher != null) dispatcher.dispatchLegacy() else super.onBackPressed()
    }

    override fun onDestroy() {
        systemBackDispatcher?.unregister()
        systemBackDispatcher = null
        recentsIconBitmap?.takeIf { !it.isRecycled }?.recycle()
        recentsIconBitmap = null
        super.onDestroy()
    }
}

/** The same ordered back contract is shared by browser, dashboard and settings surfaces. */
internal object MilaBackPolicy {
    data class BrowserState(
        val fullscreen: Boolean = false,
        val imeVisible: Boolean = false,
        val addressFocused: Boolean = false,
        val blockedWhileLoading: Boolean = false,
        val canGoBack: Boolean = false,
        val isLoading: Boolean = false,
        val tabCount: Int = 1,
        val privateSession: Boolean = false,
        val homePage: Boolean = false
    )

    enum class Action {
        HIDE_FULLSCREEN,
        DISMISS_KEYBOARD,
        CLEAR_ADDRESS_FOCUS,
        WAIT_FOR_NAVIGATION,
        CLEAR_HOME_HISTORY,
        GO_BACK,
        STOP_LOADING,
        CLOSE_TAB,
        FINISH_EMPTY_WINDOW,
        FINISH_PRIVATE,
        LOAD_PRIVATE_HOME,
        SHOW_PROFILE_DASHBOARD
    }

    fun shouldDismissIme(imeVisible: Boolean): Boolean = imeVisible

    fun resolve(state: BrowserState): Action = when {
        state.fullscreen -> Action.HIDE_FULLSCREEN
        state.tabCount <= 0 -> Action.FINISH_EMPTY_WINDOW
        state.imeVisible -> Action.DISMISS_KEYBOARD
        state.addressFocused -> Action.CLEAR_ADDRESS_FOCUS
        state.blockedWhileLoading -> Action.WAIT_FOR_NAVIGATION
        state.privateSession && state.homePage && state.canGoBack && state.tabCount == 1 -> Action.CLEAR_HOME_HISTORY
        state.canGoBack -> Action.GO_BACK
        state.isLoading -> Action.STOP_LOADING
        state.tabCount > 1 -> Action.CLOSE_TAB
        state.privateSession && state.homePage -> Action.FINISH_PRIVATE
        state.privateSession -> Action.LOAD_PRIVATE_HOME
        else -> Action.SHOW_PROFILE_DASHBOARD
    }
}

/** Single registration path for Android predictive Back and the pre-Android-13 fallback. */
internal class MilaBackDispatcher(
    private val activity: Activity,
    private val handler: () -> Unit
) {
    private interface Registration {
        fun remove()
    }

    private var registration: Registration? = null

    fun register() {
        if (Build.VERSION.SDK_INT < 33 || registration != null) return
        registration = Api33BackRegistration(activity, handler)
    }

    fun dispatchLegacy() = handler()

    fun unregister() {
        registration?.remove()
        registration = null
    }

    @androidx.annotation.RequiresApi(33)
    private class Api33BackRegistration(
        activity: Activity,
        handler: () -> Unit
    ) : Registration {
        private val owner = activity
        private val callback = android.window.OnBackInvokedCallback { handler() }

        init {
            owner.onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback
            )
        }

        override fun remove() {
            runCatching { owner.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback) }
                .fold(onSuccess = {}, onFailure = {})
        }
    }
}

/** Edge-to-edge layout with IME-aware resize; the system keyboard owns its own position. */
internal object MilaWindowInsets {
    fun install(
        root: View,
        baseLeft: Int = 0,
        baseTop: Int = 0,
        baseRight: Int = 0,
        baseBottom: Int = 0
    ) {
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val system = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                view.setPadding(
                    baseLeft + system.left,
                    baseTop + system.top,
                    baseRight + system.right,
                    baseBottom + system.bottom
                )
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(
                    baseLeft + insets.systemWindowInsetLeft,
                    baseTop + insets.systemWindowInsetTop,
                    baseRight + insets.systemWindowInsetRight,
                    baseBottom + insets.systemWindowInsetBottom
                )
            }
            insets
        }
        root.requestApplyInsets()
    }

    fun isVisible(window: Window): Boolean {
        if (Build.VERSION.SDK_INT >= 30) {
            return window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
        }
        val visible = android.graphics.Rect()
        window.decorView.getWindowVisibleDisplayFrame(visible)
        return window.decorView.rootView.height - visible.bottom >
            (window.decorView.resources.displayMetrics.density * 120f)
    }
}

/** Consistent per-profile page-lightening rules, injected into every tab by one engine. */
internal object BrowserProfileResumePolicy {
    /** A live/loading/renderer-blocked WebView must never be re-navigated on task resume. */
    fun shouldLoadFallback(renderedUrl: String?, isLoading: Boolean, rendererUnresponsive: Boolean): Boolean {
        val blank = renderedUrl.isNullOrBlank() || renderedUrl == "about:blank"
        return blank && !isLoading && !rendererUnresponsive
    }
}

internal object WebsiteOptimizationEngine {
    private fun quoteJavaScriptString(value: String): String = buildString(value.length + 2) {
        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> { append('\\'); append('\\') }
                '"' -> { append('\\'); append('"') }
                '\b' -> { append('\\'); append('b') }
                '\u000C' -> { append('\\'); append('f') }
                '\n' -> { append('\\'); append('n') }
                '\r' -> { append('\\'); append('r') }
                '\t' -> { append('\\'); append('t') }
                else -> if (char.code < 0x20) {
                    append('\\'); append('u'); append(char.code.toString(16).padStart(4, '0'))
                } else append(char)
            }
        }
        append('"')
    }

    fun script(options: BrowserOptions): String {
        val css = buildString {
            if (options.lightweightPages || options.reduceMotion) {
                append("html{scroll-behavior:auto!important}*,*::before,*::after{animation:none!important;animation-duration:0s!important;animation-iteration-count:1!important}")
            }
            if (options.lightweightPages || options.removeTransitions) {
                append("*,*::before,*::after{transition:none!important;transition-duration:0s!important;scroll-behavior:auto!important}")
            }
            if (options.lightweightPages || options.removeVisualEffects) {
                append("*,*::before,*::after{filter:none!important;backdrop-filter:none!important;-webkit-backdrop-filter:none!important;box-shadow:none!important;text-shadow:none!important;background-attachment:scroll!important}")
            }
            if (options.lightweightPages) {
                append("img,video,iframe{box-shadow:none!important;filter:none!important}video{animation:none!important;transition:none!important}")
            }
        }
        val quotedCss = quoteJavaScriptString(css)
        val disableCss = options.disableWebsiteCss
        return """(function(){try{
            var disabled=$disableCss;
            var selector='link[rel~="stylesheet"],style:not(#mila-page-optimization)';
            function disableNode(node){
              if(!node||node.nodeType!==1||!node.matches||!node.matches(selector))return;
              if(!node.hasAttribute('data-mila-css-state')){
                node.setAttribute('data-mila-css-state','1');
                node.setAttribute('data-mila-old-media',node.media||'');
                node.setAttribute('data-mila-old-disabled',node.disabled?'1':'0');
              }
              node.disabled=true;
              node.media='not all';
            }
            function setSheets(turnOff){
              document.querySelectorAll(selector).forEach(function(node){
                if(turnOff){disableNode(node);}
                else if(node.hasAttribute('data-mila-css-state')){
                  node.disabled=node.getAttribute('data-mila-old-disabled')==='1';
                  node.media=node.getAttribute('data-mila-old-media')||'';
                  node.removeAttribute('data-mila-css-state');
                  node.removeAttribute('data-mila-old-media');
                  node.removeAttribute('data-mila-old-disabled');
                }
              });
            }
            if(window.__milaCssObserver){window.__milaCssObserver.disconnect();window.__milaCssObserver=null;}
            if(disabled){setSheets(true);window.__milaCssObserver=new MutationObserver(function(records){records.forEach(function(r){r.addedNodes.forEach(function(n){if(n.nodeType===1){disableNode(n);if(n.querySelectorAll)n.querySelectorAll(selector).forEach(disableNode);}});});});window.__milaCssObserver.observe(document.documentElement||document,{childList:true,subtree:true});}
            else {setSheets(false);}
            var style=document.getElementById('mila-page-optimization');
            if(!$quotedCss.length){if(style)style.remove();return;}
            if(!style){style=document.createElement('style');style.id='mila-page-optimization';(document.head||document.documentElement).appendChild(style);}
            style.textContent=$quotedCss;
          }catch(e){}})()""".trimIndent()
    }
}
