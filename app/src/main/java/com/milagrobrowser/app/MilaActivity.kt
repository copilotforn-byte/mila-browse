package com.milagrobrowser.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap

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
            // Task/Recents previews follow the AMOLED browser surface. The white
            // backing is reserved for the adaptive launcher icon only.
            canvas.drawColor(Color.BLACK)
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
        setTaskDescription(android.app.ActivityManager.TaskDescription(label, bitmap, Color.BLACK))
    }

    @Suppress("DEPRECATION")
    override fun onResume() {
        super.onResume()
        window.setWindowAnimations(
            if (MilaDesignSystem.accessibility(this).animationsEnabled) R.style.MilaWindowAnimations else 0
        )
        window.setSoftInputMode(softInputAdjustment())
        setTaskBrand(title?.toString()?.takeIf { it.isNotBlank() } ?: "Mila Browse")
    }

    override fun onPause() {
        // Shared browser metadata is persisted by the dedicated state process.
        // Drain apply() work before Android can reclaim this profile/dashboard process.
        MilaPreferences.flushPendingWrites()
        super.onPause()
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
