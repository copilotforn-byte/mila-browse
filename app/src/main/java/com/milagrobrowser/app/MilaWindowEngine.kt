package com.milagrobrowser.app

import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.view.View
import android.view.Window

/** Compatibility facade for the shared edge-to-edge and stable-IME-inset policy. */
internal object MilaWindowInsets {
    fun install(
        root: View,
        baseLeft: Int = 0,
        baseTop: Int = 0,
        baseRight: Int = 0,
        baseBottom: Int = 0,
        includeIme: Boolean = false
    ) = MilaSurfaceEngine.installWindowInsets(
        root, baseLeft, baseTop, baseRight, baseBottom, includeIme
    )

    fun isVisible(window: Window): Boolean {
        val rootInsets = ViewCompat.getRootWindowInsets(window.decorView)
        if (rootInsets != null) return rootInsets.isVisible(WindowInsetsCompat.Type.ime())
        val visible = android.graphics.Rect()
        window.decorView.getWindowVisibleDisplayFrame(visible)
        return window.decorView.rootView.height - visible.bottom >
            (window.decorView.resources.displayMetrics.density * 120f)
    }
}
