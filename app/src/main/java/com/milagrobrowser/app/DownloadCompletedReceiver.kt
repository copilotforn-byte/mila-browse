package com.milagrobrowser.app

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Clears retry-only authentication headers even when the Downloads screen is closed. */
class DownloadCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        if (id <= 0L) return
        val pending = goAsync()
        val appContext = context.applicationContext
        Thread({
            try {
                MilaDownloadEngine.markCompleted(appContext, id)
            } catch (error: Exception) {
                android.util.Log.w("MilaBrowse", "Could not erase retry credentials for completed download $id", error)
            } finally {
                pending.finish()
            }
        }, "Mila-Download-Cleanup").apply { isDaemon = true }.start()
    }
}
