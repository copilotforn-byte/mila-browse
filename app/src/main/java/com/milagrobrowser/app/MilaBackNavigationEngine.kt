package com.milagrobrowser.app

import android.app.Activity
import android.os.Build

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
