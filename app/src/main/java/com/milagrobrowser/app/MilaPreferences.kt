package com.milagrobrowser.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.net.toUri
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * Cross-process SharedPreferences compatibility layer.
 *
 * Only MilaPreferenceProvider opens the underlying XML files. Client processes keep
 * an optimistic per-file cache, read small values in bounded pages, fetch large values
 * in bounded chunks, and persist apply() writes on a serial background executor.
 * Existing preference file names, keys and Android value types are unchanged.
 */
internal object MilaPreferences {
    private val stores = ConcurrentHashMap<String, SharedPreferences>()
    private val clientId = UUID.randomUUID().toString()

    fun get(
        context: Context,
        name: String,
        mode: Int = Context.MODE_PRIVATE
    ): SharedPreferences {
        require(name.isNotBlank()) { "Preference file name is empty" }
        require(mode == Context.MODE_PRIVATE) { "Mila preferences support private app storage only" }
        val appContext = context.applicationContext
        return stores.computeIfAbsent(name) { RemoteSharedPreferences(appContext, name) }
    }

    internal fun uri(context: Context, name: String): Uri =
        "content://${context.packageName}.preferences/preferences".toUri()
            .buildUpon().appendPath(name).build()

    private fun changeUri(context: Context, name: String, key: String?, origin: String): Uri =
        uri(context, name).buildUpon()
            .appendQueryParameter(EXTRA_CHANGED_KEY, key.orEmpty())
            .appendQueryParameter(EXTRA_ORIGIN, origin)
            .build()

    internal fun reserveIndexedOwner(
        context: Context,
        name: String,
        profileId: String,
        count: Int,
        slotPrefix: String,
        ownerPrefix: String,
        nativePrefix: String
    ): Int {
        val extras = Bundle().apply {
            putString("profileId", profileId)
            putInt("count", count)
            putString("slotPrefix", slotPrefix)
            putString("ownerPrefix", ownerPrefix)
            putString("nativePrefix", nativePrefix)
        }
        val result = call(context, name, METHOD_RESERVE_INDEXED_OWNER, extras)
        invalidate(context, name)
        return result.getInt("slot", -1).takeIf { it in 0 until count }
            ?: throw IllegalStateException("No clean isolated profile storage slot is available.")
    }

    internal fun markIndexedOwnerNative(
        context: Context,
        name: String,
        profileId: String,
        slotPrefix: String,
        ownerPrefix: String,
        nativePrefix: String
    ) {
        val extras = Bundle().apply {
            putString("profileId", profileId)
            putString("slotPrefix", slotPrefix)
            putString("ownerPrefix", ownerPrefix)
            putString("nativePrefix", nativePrefix)
        }
        call(context, name, METHOD_MARK_INDEXED_OWNER_NATIVE, extras)
        invalidate(context, name)
    }

    internal fun releaseIndexedOwner(
        context: Context,
        name: String,
        profileId: String,
        slotPrefix: String,
        ownerPrefix: String,
        nativePrefix: String
    ) {
        val extras = Bundle().apply {
            putString("profileId", profileId)
            putString("slotPrefix", slotPrefix)
            putString("ownerPrefix", ownerPrefix)
            putString("nativePrefix", nativePrefix)
        }
        call(context, name, METHOD_RELEASE_INDEXED_OWNER, extras)
        invalidate(context, name)
    }

    private fun invalidate(context: Context, name: String) {
        (stores[name] as? RemoteSharedPreferences)?.invalidateAll()
    }

    /** Waits for every apply() queued by this process before its activities leave the foreground. */
    internal fun flushPendingWrites() {
        stores.values.forEach { store ->
            (store as? RemoteSharedPreferences)?.awaitPendingWrites()
        }
    }

    private fun call(
        context: Context,
        name: String,
        method: String,
        extras: Bundle? = null
    ): Bundle {
        val request = Bundle(extras ?: Bundle()).apply { putString(EXTRA_ORIGIN, clientId) }
        return context.contentResolver.call(uri(context, name), method, name, request)
            ?: throw IllegalStateException("Mila shared state provider returned no response")
    }

    private class RemoteSharedPreferences(
        private val context: Context,
        private val name: String
    ) : SharedPreferences {
        private val lock = Any()
        private val snapshotLock = Any()
        private val values = LinkedHashMap<String, Any?>()
        private val loadedValues = HashSet<String>()
        private var existingKeys: MutableSet<String>? = null
        private val invalidKeys = HashSet<String>()
        private val versions = HashMap<String, Long>()
        private val pendingOverrides = HashMap<String, Any?>()
        private var allKeysLoaded = false
        private var clearVersion = 0L
        private var pendingClearVersion = 0L
        private var nextVersion = 0L
        private val listeners = CopyOnWriteArraySet<SharedPreferences.OnSharedPreferenceChangeListener>()
        private val baseUri = MilaPreferences.uri(context, name)
        private val writer = Executors.newSingleThreadExecutor { task ->
            Thread(task, "Mila-Prefs-$name").apply { isDaemon = true }
        }
        private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                if (uri?.getQueryParameter(EXTRA_ORIGIN) == clientId) return
                val changedKey = uri?.getQueryParameter(EXTRA_CHANGED_KEY).orEmpty()
                if (changedKey.isBlank()) {
                    val oldKeys = synchronized(lock) {
                        val previous = LinkedHashSet<String>().apply {
                            addAll(existingKeys.orEmpty())
                            addAll(loadedValues)
                            addAll(values.keys)
                            addAll(pendingOverrides.keys)
                        }
                        allKeysLoaded = false
                        existingKeys = null
                        loadedValues.clear()
                        values.clear()
                        invalidKeys.clear()
                        previous
                    }
                    if (listeners.isNotEmpty()) listenerExecutor.execute {
                        runCatching { refreshAllAndNotify(oldKeys) }
                            .onFailure { Log.w(TAG, "Could not refresh changed preference file $name", it) }
                    }
                } else {
                    val previous = synchronized(lock) {
                        if (pendingOverrides.containsKey(changedKey)) return
                        val known = loadedValues.contains(changedKey)
                        val oldValue = values[changedKey]
                        loadedValues.remove(changedKey)
                        values.remove(changedKey)
                        invalidKeys.add(changedKey)
                        known to oldValue
                    }
                    if (listeners.isNotEmpty()) listenerExecutor.execute {
                        runCatching {
                            val latest = readValue(changedKey)
                            val notify = synchronized(lock) {
                                if (pendingOverrides.containsKey(changedKey)) return@synchronized false
                                applyRemoteValue(changedKey, latest.first, latest.second)
                                !previous.first || previous.second != latest.second || !latest.first
                            }
                            if (notify) notifyKey(changedKey)
                        }.onFailure { Log.w(TAG, "Could not refresh preference $name/$changedKey", it) }
                    }
                }
            }
        }

        init {
            context.contentResolver.registerContentObserver(baseUri, true, observer)
        }

        override fun getAll(): MutableMap<String, *> {
            ensureSmallSnapshot()
            val largeKeys = synchronized(lock) {
                existingKeys.orEmpty().filterNot { loadedValues.contains(it) || pendingOverrides.containsKey(it) }
            }
            largeKeys.forEach { key -> loadValue(key) }
            return synchronized(lock) {
                val result = LinkedHashMap<String, Any?>()
                existingKeys.orEmpty().forEach { key ->
                    val value = if (pendingOverrides.containsKey(key)) pendingOverrides[key] else values[key]
                    if (value !== REMOVED && (loadedValues.contains(key) || pendingOverrides.containsKey(key))) {
                        result[key] = copyValue(value)
                    }
                }
                pendingOverrides.forEach { (key, value) ->
                    if (value === REMOVED) result.remove(key) else result[key] = copyValue(value)
                }
                result
            }
        }

        override fun getString(key: String, defValue: String?): String? =
            typedValue<String>(key)?.let { it } ?: if (containsKey(key)) null else defValue

        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? {
            val value = getValue(key)
            return when {
                !value.first -> defValues?.toMutableSet()
                value.second == null -> null
                value.second is Set<*> -> {
                    val set = value.second as Set<*>
                    if (set.any { it !is String }) throw ClassCastException("Preference '$key' is not a String set")
                    set.filterIsInstance<String>().toMutableSet()
                }
                else -> throw ClassCastException("Preference '$key' is not a String set")
            }
        }

        override fun getInt(key: String, defValue: Int): Int = typedOrDefault(key, defValue)
        override fun getLong(key: String, defValue: Long): Long = typedOrDefault(key, defValue)
        override fun getFloat(key: String, defValue: Float): Float = typedOrDefault(key, defValue)
        override fun getBoolean(key: String, defValue: Boolean): Boolean = typedOrDefault(key, defValue)

        private inline fun <reified T : Any> typedOrDefault(key: String, defValue: T): T {
            val entry = getValue(key)
            if (!entry.first) return defValue
            return entry.second as? T
                ?: throw ClassCastException("Preference '$key' is not a ${T::class.java.simpleName}")
        }

        private inline fun <reified T : Any> typedValue(key: String): T? {
            val entry = getValue(key)
            if (!entry.first) return null
            if (entry.second == null) return null
            return entry.second as? T
                ?: throw ClassCastException("Preference '$key' is not a ${T::class.java.simpleName}")
        }

        private fun containsKey(key: String): Boolean = getValue(key).first
        override fun contains(key: String): Boolean = getValue(key).first
        override fun edit(): SharedPreferences.Editor = RemoteEditor()

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            if (listener != null) listeners.add(listener)
        }

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            if (listener != null) listeners.remove(listener)
        }

        fun awaitPendingWrites() {
            val failure = runCatching {
                writer.submit(java.util.concurrent.Callable { true }).get()
            }.exceptionOrNull()
            if (failure != null) Log.e(TAG, "Could not flush pending preferences for $name", failure)
        }

        fun invalidateAll() {
            synchronized(lock) {
                allKeysLoaded = false
                existingKeys = null
                loadedValues.clear()
                values.clear()
                invalidKeys.clear()
            }
        }

        private fun getValue(key: String): Pair<Boolean, Any?> {
            require(key.isNotBlank()) { "Preference key is empty" }
            synchronized(lock) {
                if (pendingOverrides.containsKey(key)) {
                    val value = pendingOverrides[key]
                    return (value !== REMOVED) to if (value === REMOVED) null else copyValue(value)
                }
            }
            ensureSmallSnapshot()
            synchronized(lock) {
                if (pendingOverrides.containsKey(key)) {
                    val value = pendingOverrides[key]
                    return (value !== REMOVED) to if (value === REMOVED) null else copyValue(value)
                }
                if (loadedValues.contains(key)) return true to copyValue(values[key])
                if (allKeysLoaded && key !in existingKeys.orEmpty() && key !in invalidKeys) return false to null
            }
            loadValue(key)
            synchronized(lock) {
                if (pendingOverrides.containsKey(key)) {
                    val value = pendingOverrides[key]
                    return (value !== REMOVED) to if (value === REMOVED) null else copyValue(value)
                }
                return (key in existingKeys.orEmpty()) to copyValue(values[key])
            }
        }

        private fun ensureSmallSnapshot() {
            synchronized(snapshotLock) {
                if (synchronized(lock) { allKeysLoaded }) return
                val allKeys = linkedSetOf<String>()
                val smallValues = LinkedHashMap<String, Any?>()
                var offset = 0
                var total = Int.MAX_VALUE
                while (offset < total) {
                    val extras = Bundle().apply {
                        putInt("offset", offset)
                        putInt("limit", MilaPreferenceTransferPolicy.KEY_PAGE_SIZE)
                    }
                    val page = MilaPreferences.call(context, name, METHOD_READ_SMALL_SNAPSHOT, extras)
                    total = page.getInt("total", 0)
                    val keys = page.getStringArrayList("keys").orEmpty()
                    allKeys.addAll(keys)
                    smallValues.putAll(MilaPreferenceWire.decode(page.getBundle(EXTRA_WIRE)))
                    if (keys.isEmpty()) break
                    offset += keys.size
                }
                synchronized(lock) {
                    if (!allKeysLoaded) {
                        existingKeys = allKeys.toMutableSet()
                        smallValues.forEach { (key, value) ->
                            if (!pendingOverrides.containsKey(key)) {
                                values[key] = copyValue(value)
                                loadedValues.add(key)
                            }
                        }
                        allKeysLoaded = true
                        invalidKeys.removeAll(smallValues.keys)
                        pendingOverrides.forEach { (key, value) ->
                            if (value === REMOVED) existingKeys?.remove(key)
                            else existingKeys?.add(key)
                        }
                    }
                }
            }
        }

        private fun loadValue(key: String) {
            val result = readValue(key)
            synchronized(lock) {
                if (!pendingOverrides.containsKey(key)) applyRemoteValue(key, result.first, result.second)
            }
        }

        private fun applyRemoteValue(key: String, exists: Boolean, value: Any?) {
            loadedValues.add(key)
            invalidKeys.remove(key)
            if (exists) {
                existingKeys?.add(key)
                values[key] = copyValue(value)
            } else {
                existingKeys?.remove(key)
                values.remove(key)
            }
        }

        private fun readValue(key: String): Pair<Boolean, Any?> {
            var response = MilaPreferences.call(context, name, METHOD_READ_KEY, Bundle().apply {
                putString("key", key)
                putInt("offset", 0)
            })
            if (!response.getBoolean("exists", false)) return false to null
            return when (response.getInt("type")) {
                TYPE_STRING -> {
                    val length = response.getInt("length", 0)
                    require(length in 0..MilaPreferenceTransferPolicy.MAX_VALUE_CHARS) {
                        "Preference '$key' exceeds the supported transfer size."
                    }
                    val builder = StringBuilder(length)
                    var offset = 0
                    while (offset < length) {
                        val chunk = response.getString("chunk").orEmpty()
                        require(chunk.isNotEmpty()) { "Preference '$key' returned an incomplete string." }
                        builder.append(chunk)
                        offset += chunk.length
                        if (offset < length) {
                            response = MilaPreferences.call(context, name, METHOD_READ_KEY, Bundle().apply {
                                putString("key", key)
                                putInt("offset", offset)
                            })
                        }
                    }
                    true to builder.toString()
                }
                TYPE_STRING_SET -> {
                    val count = response.getInt("count", 0)
                    require(count in 0..MilaPreferenceTransferPolicy.MAX_STRING_SET_ITEMS) {
                        "Preference '$key' contains too many values."
                    }
                    val result = LinkedHashSet<String>()
                    var totalChars = 0L
                    var offset = 0
                    while (offset < count) {
                        val page = response.getStringArrayList("items").orEmpty()
                        require(page.isNotEmpty()) { "Preference '$key' returned an incomplete set." }
                        page.forEach { item ->
                            totalChars += item.length
                            require(totalChars <= MilaPreferenceTransferPolicy.MAX_VALUE_CHARS) {
                                "Preference '$key' exceeds the supported set transfer size."
                            }
                            result.add(item)
                        }
                        offset += page.size
                        if (offset < count) {
                            response = MilaPreferences.call(context, name, METHOD_READ_KEY, Bundle().apply {
                                putString("key", key)
                                putInt("offset", offset)
                            })
                        }
                    }
                    true to result
                }
                else -> true to MilaPreferenceWire.decode(response.getBundle(EXTRA_WIRE))[key]
            }
        }

        private fun refreshAllAndNotify(previousKeys: Set<String>) {
            ensureSmallSnapshot()
            val snapshot = getAll()
            val keys = LinkedHashSet<String>().apply { addAll(previousKeys); addAll(snapshot.keys) }
            keys.forEach(::notifyKey)
        }

        private fun notifyKey(key: String) {
            listeners.forEach { listener ->
                runCatching { listener.onSharedPreferenceChanged(this, key) }
                    .onFailure { Log.w(TAG, "Preference listener failed for $name/$key", it) }
            }
        }

        private fun applyChanges(
            clear: Boolean,
            removals: Set<String>,
            changes: Map<String, Any?>,
            waitForWrite: Boolean
        ): Boolean {
            val changedKeys = LinkedHashSet<String>()
            val operationVersions = LinkedHashMap<String, Long>()
            val thisClearVersion: Long
            synchronized(lock) {
                if (clear) {
                    changedKeys.addAll(existingKeys.orEmpty())
                    changedKeys.addAll(loadedValues)
                    changedKeys.addAll(pendingOverrides.keys)
                    values.clear()
                    loadedValues.clear()
                    existingKeys = linkedSetOf()
                    allKeysLoaded = true
                    invalidKeys.clear()
                    pendingOverrides.clear()
                    nextVersion++
                    clearVersion = nextVersion
                    pendingClearVersion = clearVersion
                }
                thisClearVersion = if (clear) clearVersion else 0L
                (removals + changes.keys).forEach { key ->
                    changedKeys.add(key)
                    nextVersion++
                    versions[key] = nextVersion
                    operationVersions[key] = nextVersion
                }
                removals.forEach { key ->
                    values.remove(key)
                    loadedValues.add(key)
                    existingKeys?.remove(key)
                    pendingOverrides[key] = REMOVED
                }
                changes.forEach { (key, value) ->
                    values[key] = copyValue(value)
                    loadedValues.add(key)
                    existingKeys?.add(key)
                    pendingOverrides[key] = copyValue(value)
                }
                if (clear) changedKeys.addAll(changes.keys)
            }

            changedKeys.forEach(::notifyKey)
            val operation = WriteOperation(
                clear = clear,
                removals = removals.toSet(),
                changes = changes.mapValues { copyValue(it.value) },
                versions = operationVersions,
                clearVersion = thisClearVersion,
                changedKeys = changedKeys
            )
            val write = writer.submit<Boolean> {
                try {
                    writeRemote(operation)
                    synchronized(lock) {
                        operation.versions.forEach { (key, version) ->
                            if (versions[key] == version) pendingOverrides.remove(key)
                        }
                        if (operation.clear && pendingClearVersion == operation.clearVersion) pendingClearVersion = 0L
                    }
                    true
                } catch (error: Throwable) {
                    Log.e(TAG, "Could not persist preferences $name", error)
                    synchronized(lock) {
                        if (operation.clear) {
                            // A failed clear leaves the provider's actual key set uncertain.
                            // Drop the snapshot but retain newer optimistic edits for replay.
                            allKeysLoaded = false
                            existingKeys = null
                            loadedValues.clear()
                            values.clear()
                            invalidKeys.clear()
                            if (pendingClearVersion == operation.clearVersion) pendingClearVersion = 0L
                        }
                        operation.changedKeys.forEach { key ->
                            val operationVersion = operation.versions[key]
                            val stillOwnedByOperation = if (operationVersion != null) {
                                versions[key] == operationVersion
                            } else {
                                operation.clear && (versions[key] ?: 0L) <= operation.clearVersion
                            }
                            if (stillOwnedByOperation) {
                                loadedValues.remove(key)
                                values.remove(key)
                                pendingOverrides.remove(key)
                                invalidKeys.add(key)
                            }
                        }
                    }
                    false
                }
            }
            if (!waitForWrite) return true
            return runCatching { write.get() }.getOrElse { error ->
                Log.e(TAG, "Synchronous preference commit failed for $name", error)
                false
            }
        }

        private fun writeRemote(operation: WriteOperation) {
            val largeStrings = LinkedHashMap<String, String>()
            val largeSets = LinkedHashMap<String, List<String>>()
            val inline = LinkedHashMap<String, Any?>()
            operation.changes.forEach { (key, value) ->
                when {
                    value is String && MilaPreferenceTransferPolicy.requiresStringChunks(value) -> largeStrings[key] = value
                    value is Set<*> && value.all { it is String } -> {
                        @Suppress("UNCHECKED_CAST")
                        val set = (value as Set<String>).toList().sorted()
                        require(set.size <= MilaPreferenceTransferPolicy.MAX_STRING_SET_ITEMS &&
                            set.sumOf { it.length.toLong() } <= MilaPreferenceTransferPolicy.MAX_VALUE_CHARS) {
                            "Preference set '$key' exceeds the supported transfer size."
                        }
                        if (MilaPreferenceTransferPolicy.requiresSetChunks(set.toSet())) largeSets[key] = set
                        else inline[key] = set.toSet()
                    }
                    else -> inline[key] = value
                }
            }
            val extras = Bundle().apply {
                putBoolean(EXTRA_CLEAR, operation.clear)
                putStringArrayList(EXTRA_REMOVALS, ArrayList(operation.removals))
                putBundle(EXTRA_WIRE, MilaPreferenceWire.encode(inline))
                // The API's apply() path reaches this code on the remote writer thread.
                // Commit there so a profile process can exit without losing queued data.
                putBoolean("commit", true)
                putStringArrayList("largeStringKeys", ArrayList(largeStrings.keys))
                putIntegerArrayList("largeStringLengths", ArrayList(largeStrings.values.map(String::length)))
                putStringArrayList("largeSetKeys", ArrayList(largeSets.keys))
                putIntegerArrayList("largeSetCounts", ArrayList(largeSets.values.map(List<String>::size)))
            }
            if (largeStrings.isEmpty() && largeSets.isEmpty()) {
                val response = MilaPreferences.call(context, name, METHOD_WRITE, extras)
                check(response.getBoolean(EXTRA_SUCCESS, false)) { "Preference write was not committed." }
                return
            }
            val writeId = UUID.randomUUID().toString()
            extras.putString(EXTRA_WRITE_ID, writeId)
            MilaPreferences.call(context, name, METHOD_BEGIN_WRITE, extras)
            try {
                largeStrings.forEach { (key, value) ->
                    var offset = 0
                    while (offset < value.length) {
                        val end = MilaPreferenceTransferPolicy.chunkEnd(value.length, offset)
                        MilaPreferences.call(context, name, METHOD_APPEND_STRING, Bundle().apply {
                            putString(EXTRA_WRITE_ID, writeId)
                            putString("key", key)
                            putInt("offset", offset)
                            putString("chunk", value.substring(offset, end))
                        })
                        offset = end
                    }
                }
                largeSets.forEach { (key, items) ->
                    var offset = 0
                    while (offset < items.size) {
                        val page = MilaPreferenceTransferPolicy.nextSetPage(items, offset)
                        check(page.isNotEmpty()) { "Could not encode preference set '$key'." }
                        MilaPreferences.call(context, name, METHOD_APPEND_SET, Bundle().apply {
                            putString(EXTRA_WRITE_ID, writeId)
                            putString("key", key)
                            putInt("offset", offset)
                            putStringArrayList("items", ArrayList(page))
                        })
                        offset = MilaPreferenceTransferPolicy.nextSetOffset(offset, page)
                    }
                }
                val response = MilaPreferences.call(context, name, METHOD_FINISH_WRITE, Bundle().apply {
                    putString(EXTRA_WRITE_ID, writeId)
                })
                check(response.getBoolean(EXTRA_SUCCESS, false)) { "Preference write was not committed." }
            } catch (error: Throwable) {
                runCatching {
                    MilaPreferences.call(context, name, METHOD_ABORT_WRITE, Bundle().apply {
                        putString(EXTRA_WRITE_ID, writeId)
                    })
                }.exceptionOrNull()?.let { abortError ->
                    Log.w(TAG, "Could not abort incomplete preference transaction $writeId", abortError)
                }
                throw error
            }
        }

        private data class WriteOperation(
            val clear: Boolean,
            val removals: Set<String>,
            val changes: Map<String, Any?>,
            val versions: Map<String, Long>,
            val clearVersion: Long,
            val changedKeys: Set<String>
        )

        private inner class RemoteEditor : SharedPreferences.Editor {
            private val changes = LinkedHashMap<String, Any?>()
            private val removals = LinkedHashSet<String>()
            private var clearRequested = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor =
                if (value == null) remove(key) else put(key, value)

            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor =
                if (values == null) remove(key) else put(key, values.toSet())

            override fun putInt(key: String, value: Int): SharedPreferences.Editor = put(key, value)
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = put(key, value)
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = put(key, value)
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = put(key, value)

            private fun put(key: String, value: Any?): SharedPreferences.Editor {
                require(key.isNotBlank()) { "Preference key is empty" }
                changes[key] = copyValue(value)
                removals.remove(key)
                return this
            }

            override fun remove(key: String): SharedPreferences.Editor {
                changes.remove(key)
                removals.add(key)
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearRequested = true
                return this
            }

            private fun persist(waitForWrite: Boolean): Boolean {
                val clear = clearRequested
                val stagedRemovals = removals.toSet()
                val stagedChanges = changes.mapValues { copyValue(it.value) }
                clearRequested = false
                removals.clear()
                changes.clear()
                return applyChanges(clear, stagedRemovals, stagedChanges, waitForWrite = waitForWrite)
            }

            override fun commit(): Boolean = persist(waitForWrite = true)
            override fun apply() { persist(waitForWrite = false) }
        }

        companion object {
            private const val TAG = "MilaPreferences"
            private val listenerExecutor = Executors.newSingleThreadExecutor { task ->
                Thread(task, "Mila-Prefs-Observer").apply { isDaemon = true }
            }
        }
    }

    private fun copyValue(value: Any?): Any? = when (value) {
        is Set<*> -> value.toSet()
        else -> value
    }

    private val REMOVED = Any()
    private const val TAG = "MilaPreferences"
    private const val EXTRA_WIRE = "wire"
    private const val EXTRA_CLEAR = "clear"
    private const val EXTRA_REMOVALS = "removals"
    private const val EXTRA_SUCCESS = "success"
    private const val EXTRA_ORIGIN = "origin"
    private const val EXTRA_CHANGED_KEY = "changedKey"
    private const val EXTRA_WRITE_ID = "writeId"
    private const val METHOD_READ_SMALL_SNAPSHOT = "mila.preferences.READ_SMALL_SNAPSHOT"
    private const val METHOD_READ_KEY = "mila.preferences.READ_KEY"
    private const val METHOD_WRITE = "mila.preferences.WRITE"
    private const val METHOD_BEGIN_WRITE = "mila.preferences.BEGIN_WRITE"
    private const val METHOD_APPEND_STRING = "mila.preferences.APPEND_STRING"
    private const val METHOD_APPEND_SET = "mila.preferences.APPEND_SET"
    private const val METHOD_FINISH_WRITE = "mila.preferences.FINISH_WRITE"
    private const val METHOD_ABORT_WRITE = "mila.preferences.ABORT_WRITE"
    private const val METHOD_RESERVE_INDEXED_OWNER = "mila.preferences.RESERVE_INDEXED_OWNER"
    private const val METHOD_MARK_INDEXED_OWNER_NATIVE = "mila.preferences.MARK_INDEXED_OWNER_NATIVE"
    private const val METHOD_RELEASE_INDEXED_OWNER = "mila.preferences.RELEASE_INDEXED_OWNER"
    private const val TYPE_STRING = 1
    private const val TYPE_STRING_SET = 2
}

/** Bundle codec preserving native SharedPreferences value types across Binder. */
private object MilaPreferenceWire {
    private const val VALUES = "values"
    private const val TYPES = "types"
    private const val TYPE_NULL = 0
    private const val TYPE_STRING = 1
    private const val TYPE_INT = 2
    private const val TYPE_LONG = 3
    private const val TYPE_FLOAT = 4
    private const val TYPE_BOOLEAN = 5
    private const val TYPE_STRING_SET = 6

    fun encode(source: Map<String, *>): Bundle {
        val values = Bundle()
        val types = Bundle()
        source.forEach { (key, value) ->
            when (value) {
                null -> { values.putString(key, null); types.putInt(key, TYPE_NULL) }
                is String -> { values.putString(key, value); types.putInt(key, TYPE_STRING) }
                is Int -> { values.putInt(key, value); types.putInt(key, TYPE_INT) }
                is Long -> { values.putLong(key, value); types.putInt(key, TYPE_LONG) }
                is Float -> { values.putFloat(key, value); types.putInt(key, TYPE_FLOAT) }
                is Boolean -> { values.putBoolean(key, value); types.putInt(key, TYPE_BOOLEAN) }
                is Set<*> -> {
                    val items = value.map { it as? String ?: throw IllegalArgumentException("Preference '$key' contains a non-String set item") }
                    values.putStringArrayList(key, ArrayList(items))
                    types.putInt(key, TYPE_STRING_SET)
                }
                else -> throw IllegalArgumentException("Unsupported preference type for '$key': ${value.javaClass.name}")
            }
        }
        return Bundle().apply { putBundle(VALUES, values); putBundle(TYPES, types) }
    }

    fun decode(payload: Bundle?): Map<String, Any?> {
        val values = payload?.getBundle(VALUES) ?: return emptyMap()
        val types = payload.getBundle(TYPES) ?: Bundle()
        val result = LinkedHashMap<String, Any?>()
        values.keySet().forEach { key ->
            result[key] = when (types.getInt(key, TYPE_NULL)) {
                TYPE_NULL -> null
                TYPE_STRING -> values.getString(key)
                TYPE_INT -> values.getInt(key)
                TYPE_LONG -> values.getLong(key)
                TYPE_FLOAT -> values.getFloat(key)
                TYPE_BOOLEAN -> values.getBoolean(key)
                TYPE_STRING_SET -> values.getStringArrayList(key)?.toSet() ?: emptySet<String>()
                else -> throw IllegalStateException("Unknown preference wire type for '$key'")
            }
        }
        return result
    }
}

private data class PendingPreferenceWrite(
    val name: String,
    val clear: Boolean,
    val removals: List<String>,
    val inlineValues: Map<String, Any?>,
    val expectedStrings: Map<String, Int>,
    val expectedSets: Map<String, Int>,
    val commit: Boolean,
    val origin: String,
    val strings: MutableMap<String, StringBuilder> = LinkedHashMap(),
    val sets: MutableMap<String, LinkedHashSet<String>> = LinkedHashMap(),
    val stringOffsets: MutableMap<String, Int> = LinkedHashMap(),
    val setOffsets: MutableMap<String, Int> = LinkedHashMap()
)

/** The only process that opens underlying preference XML files. */
class MilaPreferenceProvider : ContentProvider() {
    private val locks = ConcurrentHashMap<String, Any>()
    private val pendingWrites = ConcurrentHashMap<String, PendingPreferenceWrite>()

    override fun onCreate(): Boolean = true

    @Suppress("ApplySharedPref")
    private fun commitAndVerify(editor: SharedPreferences.Editor): Boolean = editor.commit()

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val name = arg?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Preference file name is missing")
        val appContext = context ?: throw IllegalStateException("Preference provider is not attached")
        val prefs = appContext.getSharedPreferences(name, Context.MODE_PRIVATE)
        val request = extras ?: Bundle()
        val lock = locks.computeIfAbsent(name) { Any() }
        return synchronized(lock) {
            when (method) {
                METHOD_READ_SMALL_SNAPSHOT -> readSmallSnapshot(prefs, request)
                METHOD_READ_KEY -> readKey(prefs, request)
                METHOD_WRITE -> {
                    val success = writeValues(prefs, request, appContext, name)
                    Bundle().apply { putBoolean(EXTRA_SUCCESS, success) }
                }
                METHOD_BEGIN_WRITE -> beginWrite(name, request)
                METHOD_APPEND_STRING -> appendString(name, request)
                METHOD_APPEND_SET -> appendSet(name, request)
                METHOD_FINISH_WRITE -> finishWrite(name, request, prefs, appContext)
                METHOD_ABORT_WRITE -> {
                    request.getString(EXTRA_WRITE_ID)?.let { pendingWrites.remove(it) }
                    Bundle.EMPTY
                }
                METHOD_RESERVE_INDEXED_OWNER -> reserveIndexedOwner(prefs, request, appContext, name)
                METHOD_MARK_INDEXED_OWNER_NATIVE -> markIndexedOwnerNative(prefs, request, appContext, name)
                METHOD_RELEASE_INDEXED_OWNER -> releaseIndexedOwner(prefs, request, appContext, name)
                else -> throw IllegalArgumentException("Unsupported Mila preference operation: $method")
            }
        }
    }

    private fun readSmallSnapshot(prefs: SharedPreferences, request: Bundle): Bundle {
        val all = prefs.all
        val keys = all.keys.sorted()
        val offset = request.getInt("offset", 0).coerceIn(0, keys.size)
        val limit = request.getInt("limit", MilaPreferenceTransferPolicy.KEY_PAGE_SIZE)
            .coerceIn(1, MilaPreferenceTransferPolicy.KEY_PAGE_SIZE)
        val pageKeys = keys.drop(offset).take(limit)
        val small = LinkedHashMap<String, Any?>()
        pageKeys.forEach { key ->
            val value = all[key]
            when (value) {
                is String -> if (!MilaPreferenceTransferPolicy.requiresStringChunks(value)) small[key] = value
                is Set<*> -> {
                    val items = value.filterIsInstance<String>()
                    if (items.size == value.size && !MilaPreferenceTransferPolicy.requiresSetChunks(items.toSet())) small[key] = items.toSet()
                }
                is Int, is Long, is Float, is Boolean -> small[key] = value
            }
        }
        return Bundle().apply {
            putInt("total", keys.size)
            putStringArrayList("keys", ArrayList(pageKeys))
            putBundle(EXTRA_WIRE, MilaPreferenceWire.encode(small))
        }
    }

    private fun readKey(prefs: SharedPreferences, request: Bundle): Bundle {
        val key = request.getString("key")?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Preference key is missing")
        val value = prefs.all[key] ?: return Bundle().apply { putBoolean("exists", false) }
        val offset = request.getInt("offset", 0).coerceAtLeast(0)
        return when (value) {
            is String -> {
                require(value.length <= MilaPreferenceTransferPolicy.MAX_VALUE_CHARS) { "Preference '$key' is too large" }
                val start = offset.coerceAtMost(value.length)
                val end = MilaPreferenceTransferPolicy.chunkEnd(value.length, start)
                Bundle().apply {
                    putBoolean("exists", true)
                    putInt("type", TYPE_STRING)
                    putInt("length", value.length)
                    putString("chunk", value.substring(start, end))
                }
            }
            is Set<*> -> {
                val items = value.map { it as? String ?: throw IllegalStateException("Preference '$key' has an invalid set value") }.sorted()
                require(items.sumOf { it.length.toLong() } <= MilaPreferenceTransferPolicy.MAX_VALUE_CHARS) {
                    "Preference '$key' exceeds the supported set transfer size"
                }
                require(items.size <= MilaPreferenceTransferPolicy.MAX_STRING_SET_ITEMS) { "Preference '$key' contains too many values" }
                val start = offset.coerceAtMost(items.size)
                val page = MilaPreferenceTransferPolicy.nextSetPage(items, start)
                Bundle().apply {
                    putBoolean("exists", true)
                    putInt("type", TYPE_STRING_SET)
                    putInt("count", items.size)
                    putStringArrayList("items", ArrayList(page))
                }
            }
            else -> Bundle().apply {
                putBoolean("exists", true)
                putBundle(EXTRA_WIRE, MilaPreferenceWire.encode(mapOf(key to value)))
            }
        }
    }

    private fun beginWrite(name: String, request: Bundle): Bundle {
        val id = request.getString(EXTRA_WRITE_ID)?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("Preference write ID is missing")
        check(!pendingWrites.containsKey(id)) { "Duplicate preference write ID" }
        val stringKeys = request.getStringArrayList("largeStringKeys").orEmpty()
        val stringLengths = request.getIntegerArrayList("largeStringLengths").orEmpty()
        val setKeys = request.getStringArrayList("largeSetKeys").orEmpty()
        val setCounts = request.getIntegerArrayList("largeSetCounts").orEmpty()
        require(stringKeys.size == stringLengths.size && setKeys.size == setCounts.size)
        val expectedStrings = stringKeys.zip(stringLengths).toMap()
        val expectedSets = setKeys.zip(setCounts).toMap()
        expectedStrings.values.forEach { require(it in 0..MilaPreferenceTransferPolicy.MAX_VALUE_CHARS) }
        expectedSets.values.forEach { require(it in 0..MilaPreferenceTransferPolicy.MAX_STRING_SET_ITEMS) }
        val stage = PendingPreferenceWrite(
            name = name,
            clear = request.getBoolean(EXTRA_CLEAR, false),
            removals = request.getStringArrayList(EXTRA_REMOVALS).orEmpty(),
            inlineValues = MilaPreferenceWire.decode(request.getBundle(EXTRA_WIRE)),
            expectedStrings = expectedStrings,
            expectedSets = expectedSets,
            commit = request.getBoolean("commit", false),
            origin = request.getString(EXTRA_ORIGIN).orEmpty()
        )
        expectedStrings.keys.forEach {
            stage.strings[it] = StringBuilder(expectedStrings.getValue(it))
            stage.stringOffsets[it] = 0
        }
        expectedSets.keys.forEach {
            stage.sets[it] = LinkedHashSet()
            stage.setOffsets[it] = 0
        }
        pendingWrites[id] = stage
        return Bundle.EMPTY
    }

    private fun appendString(name: String, request: Bundle): Bundle {
        val id = request.getString(EXTRA_WRITE_ID).orEmpty()
        val key = request.getString("key").orEmpty()
        val stage = pendingWrites[id]?.takeIf { it.name == name }
            ?: throw IllegalStateException("Preference write transaction was not found")
        val chunk = request.getString("chunk").orEmpty()
        val expectedOffset = stage.stringOffsets[key]
            ?: throw IllegalArgumentException("Unexpected large string key '$key'")
        val offset = request.getInt("offset", -1)
        check(offset == expectedOffset) { "Preference string chunk arrived out of order" }
        val target = stage.strings.getValue(key)
        check(target.length + chunk.length <= stage.expectedStrings.getValue(key))
        target.append(chunk)
        stage.stringOffsets[key] = target.length
        return Bundle.EMPTY
    }

    private fun appendSet(name: String, request: Bundle): Bundle {
        val id = request.getString(EXTRA_WRITE_ID).orEmpty()
        val key = request.getString("key").orEmpty()
        val stage = pendingWrites[id]?.takeIf { it.name == name }
            ?: throw IllegalStateException("Preference write transaction was not found")
        val expectedOffset = stage.setOffsets[key]
            ?: throw IllegalArgumentException("Unexpected large set key '$key'")
        check(request.getInt("offset", -1) == expectedOffset) { "Preference set chunk arrived out of order" }
        val items = request.getStringArrayList("items").orEmpty()
        val target = stage.sets.getValue(key)
        target.addAll(items)
        stage.setOffsets[key] = expectedOffset + items.size
        check(target.size <= stage.expectedSets.getValue(key))
        return Bundle.EMPTY
    }

    private fun finishWrite(
        name: String,
        request: Bundle,
        prefs: SharedPreferences,
        appContext: Context
    ): Bundle {
        val id = request.getString(EXTRA_WRITE_ID).orEmpty()
        val stage = pendingWrites.remove(id)?.takeIf { it.name == name }
            ?: throw IllegalStateException("Preference write transaction was not found")
        stage.expectedStrings.forEach { (key, length) ->
            check(stage.strings[key]?.length == length) { "Preference string '$key' is incomplete" }
        }
        stage.expectedSets.forEach { (key, count) ->
            check(stage.sets[key]?.size == count) { "Preference set '$key' is incomplete" }
        }
        val allValues = LinkedHashMap(stage.inlineValues)
        stage.strings.forEach { (key, value) -> allValues[key] = value.toString() }
        stage.sets.forEach { (key, value) -> allValues[key] = value.toSet() }
        val success = applyEditor(prefs, stage.clear, stage.removals.toSet(), allValues, stage.commit)
        notifyChanges(appContext, name, if (stage.clear) emptySet() else (stage.removals + allValues.keys).toSet(), stage.clear, stage.origin)
        return Bundle().apply { putBoolean(EXTRA_SUCCESS, success) }
    }

    private fun writeValues(prefs: SharedPreferences, request: Bundle, appContext: Context, name: String): Boolean {
        val clear = request.getBoolean(EXTRA_CLEAR, false)
        val removals = request.getStringArrayList(EXTRA_REMOVALS).orEmpty().toSet()
        val values = MilaPreferenceWire.decode(request.getBundle(EXTRA_WIRE))
        val success = applyEditor(prefs, clear, removals, values, request.getBoolean("commit", false))
        notifyChanges(appContext, name, if (clear) emptySet() else (removals + values.keys), clear, request.getString(EXTRA_ORIGIN).orEmpty())
        return success
    }

    private fun applyEditor(
        prefs: SharedPreferences,
        clear: Boolean,
        removals: Set<String>,
        values: Map<String, Any?>,
        commit: Boolean
    ): Boolean {
        val editor = prefs.edit()
        if (clear) editor.clear()
        removals.forEach(editor::remove)
        values.forEach { (key, value) ->
            when (value) {
                null -> editor.remove(key)
                is String -> editor.putString(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toMutableSet())
                else -> throw IllegalArgumentException("Unsupported preference value for '$key'")
            }
        }
        return if (commit) commitAndVerify(editor) else { editor.apply(); true }
    }

    private fun notifyChanges(
        context: Context,
        name: String,
        keys: Set<String>,
        clear: Boolean,
        origin: String
    ) {
        if (clear) {
            context.contentResolver.notifyChange(MilaPreferences.uri(context, name).buildUpon()
                .appendQueryParameter(EXTRA_CHANGED_KEY, "")
                .appendQueryParameter(EXTRA_ORIGIN, origin).build(), null)
        } else {
            keys.forEach { key ->
                context.contentResolver.notifyChange(
                    MilaPreferences.uri(context, name).buildUpon()
                        .appendQueryParameter(EXTRA_CHANGED_KEY, key)
                        .appendQueryParameter(EXTRA_ORIGIN, origin).build(), null
                )
            }
        }
    }

    private fun reserveIndexedOwner(prefs: SharedPreferences, request: Bundle, appContext: Context, name: String): Bundle {
        val profileId = request.getString("profileId").orEmpty()
        val count = request.getInt("count")
        val slotPrefix = request.getString("slotPrefix").orEmpty()
        val ownerPrefix = request.getString("ownerPrefix").orEmpty()
        val nativePrefix = request.getString("nativePrefix").orEmpty()
        require(profileId.isNotBlank() && count > 0 && slotPrefix.isNotBlank() && ownerPrefix.isNotBlank() && nativePrefix.isNotBlank())
        check(!prefs.getBoolean(nativePrefix + profileId, false)) {
            "This profile is assigned to WebView named storage and must not be moved to a process slot."
        }
        val stored = prefs.getInt(slotPrefix + profileId, -1)
        val owned = (0 until count).firstOrNull { prefs.getString(ownerPrefix + it, null) == profileId }
        val slot = when {
            stored in 0 until count && prefs.getString(ownerPrefix + stored, null) == profileId -> stored
            owned != null -> {
                check(stored !in 0 until count || stored == owned) { "Profile storage index conflicts with another owner. Its website data was not moved." }
                check(commitAndVerify(prefs.edit().putInt(slotPrefix + profileId, owned))) { "Could not repair the existing profile storage index." }
                owned
            }
            stored in 0 until count -> throw IllegalStateException("Profile storage index conflicts with another owner. Its website data was not moved.")
            else -> {
                val available = (0 until count).firstOrNull { prefs.getString(ownerPrefix + it, null).isNullOrBlank() }
                    ?: throw IllegalStateException("No clean isolated profile storage slot is available. Existing profile data was not overwritten.")
                check(commitAndVerify(prefs.edit().putString(ownerPrefix + available, profileId).putInt(slotPrefix + profileId, available))) {
                    "Could not reserve a profile storage slot."
                }
                available
            }
        }
        notifyChanges(appContext, name, setOf(slotPrefix + profileId, ownerPrefix + slot), false, request.getString(EXTRA_ORIGIN).orEmpty())
        return Bundle().apply { putInt("slot", slot) }
    }

    private fun markIndexedOwnerNative(prefs: SharedPreferences, request: Bundle, appContext: Context, name: String): Bundle {
        val profileId = request.getString("profileId").orEmpty()
        val slotPrefix = request.getString("slotPrefix").orEmpty()
        val ownerPrefix = request.getString("ownerPrefix").orEmpty()
        val nativePrefix = request.getString("nativePrefix").orEmpty()
        require(profileId.isNotBlank() && slotPrefix.isNotBlank() && ownerPrefix.isNotBlank() && nativePrefix.isNotBlank())
        val stored = prefs.getInt(slotPrefix + profileId, -1)
        val owned = (0 until ProfileProcessSlots.COUNT).firstOrNull { prefs.getString(ownerPrefix + it, null) == profileId }
        check(stored !in 0 until ProfileProcessSlots.COUNT && owned == null) { "Profile already owns process-isolated storage." }
        check(commitAndVerify(prefs.edit().putBoolean(nativePrefix + profileId, true))) { "Could not save the profile storage backend." }
        notifyChanges(appContext, name, setOf(nativePrefix + profileId), false, request.getString(EXTRA_ORIGIN).orEmpty())
        return Bundle.EMPTY
    }

    private fun releaseIndexedOwner(prefs: SharedPreferences, request: Bundle, appContext: Context, name: String): Bundle {
        val profileId = request.getString("profileId").orEmpty()
        val slotPrefix = request.getString("slotPrefix").orEmpty()
        val ownerPrefix = request.getString("ownerPrefix").orEmpty()
        val nativePrefix = request.getString("nativePrefix").orEmpty()
        require(profileId.isNotBlank() && slotPrefix.isNotBlank() && ownerPrefix.isNotBlank() && nativePrefix.isNotBlank())
        val owned = (0 until ProfileProcessSlots.COUNT).firstOrNull { prefs.getString(ownerPrefix + it, null) == profileId }
        val editor = prefs.edit().remove(slotPrefix + profileId).remove(nativePrefix + profileId)
        if (owned != null) editor.remove(ownerPrefix + owned)
        check(commitAndVerify(editor)) { "Could not release the profile storage slot." }
        val keys = buildSet { add(slotPrefix + profileId); add(nativePrefix + profileId); owned?.let { add(ownerPrefix + it) } }
        notifyChanges(appContext, name, keys, false, request.getString(EXTRA_ORIGIN).orEmpty())
        return Bundle.EMPTY
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val METHOD_READ_SMALL_SNAPSHOT = "mila.preferences.READ_SMALL_SNAPSHOT"
        private const val METHOD_READ_KEY = "mila.preferences.READ_KEY"
        private const val METHOD_WRITE = "mila.preferences.WRITE"
        private const val METHOD_BEGIN_WRITE = "mila.preferences.BEGIN_WRITE"
        private const val METHOD_APPEND_STRING = "mila.preferences.APPEND_STRING"
        private const val METHOD_APPEND_SET = "mila.preferences.APPEND_SET"
        private const val METHOD_FINISH_WRITE = "mila.preferences.FINISH_WRITE"
        private const val METHOD_ABORT_WRITE = "mila.preferences.ABORT_WRITE"
        private const val METHOD_RESERVE_INDEXED_OWNER = "mila.preferences.RESERVE_INDEXED_OWNER"
        private const val METHOD_MARK_INDEXED_OWNER_NATIVE = "mila.preferences.MARK_INDEXED_OWNER_NATIVE"
        private const val METHOD_RELEASE_INDEXED_OWNER = "mila.preferences.RELEASE_INDEXED_OWNER"
        private const val EXTRA_WIRE = "wire"
        private const val EXTRA_CLEAR = "clear"
        private const val EXTRA_REMOVALS = "removals"
        private const val EXTRA_SUCCESS = "success"
        private const val EXTRA_ORIGIN = "origin"
        private const val EXTRA_CHANGED_KEY = "changedKey"
        private const val EXTRA_WRITE_ID = "writeId"
        private const val TYPE_STRING = 1
        private const val TYPE_STRING_SET = 2
    }
}
