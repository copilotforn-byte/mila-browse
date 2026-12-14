package com.milagrobrowser.app

import android.content.Context
import androidx.core.content.edit
import com.milagrobrowser.core.SearchEngineCatalog

/** Compatibility access to the single app-wide preference store. */
object AppPrefs {
    private const val PREFS = "mila_browse_settings"
    private fun prefs(context: Context) = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
    fun string(context: Context, key: String, fallback: String) = prefs(context).getString(key, fallback) ?: fallback
    fun bool(context: Context, key: String, fallback: Boolean) = prefs(context).getBoolean(key, fallback)
    fun int(context: Context, key: String, fallback: Int) = prefs(context).getInt(key, fallback)
    fun putString(context: Context, key: String, value: String) = prefs(context).edit(commit = true) {putString(key, value)}
    fun putBool(context: Context, key: String, value: Boolean) = prefs(context).edit(commit = true) {putBoolean(key, value)}
    fun putInt(context: Context, key: String, value: Int) = prefs(context).edit(commit = true) {putInt(key, value)}
    fun defaultStartPage(context: Context): String = "mila://home"
    fun searchUrl(context: Context, query: String): String = SearchEngineCatalog.url(
        string(context, "search_engine", SearchEngineCatalog.DEFAULT_ID), query
    )

    fun searchUrl(context: Context, query: String, options: BrowserOptions): String = SearchEngineCatalog.url(
        options.searchEngine.ifBlank { string(context, "search_engine", SearchEngineCatalog.DEFAULT_ID) }, query
    )

}
