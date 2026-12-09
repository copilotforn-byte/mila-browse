package com.milagrobrowser.app

/** Binder-safe transfer limits for values stored by the cross-process preference provider. */
internal object MilaPreferenceTransferPolicy {
    // Stay well below Binder's shared transaction buffer, including Bundle/Parcel overhead.
    const val INLINE_STRING_LIMIT = 4 * 1024
    const val INLINE_STRING_SET_CHARS = 8 * 1024
    const val STRING_CHUNK_CHARS = 64 * 1024
    const val STRING_SET_CHUNK_CHARS = 64 * 1024
    const val STRING_SET_CHUNK_ITEMS = 512
    const val KEY_PAGE_SIZE = 32
    const val MAX_VALUE_CHARS = 32 * 1024 * 1024
    const val MAX_STRING_SET_ITEMS = 20_000

    fun requiresStringChunks(value: String): Boolean = value.length > INLINE_STRING_LIMIT

    fun requiresSetChunks(values: Set<String>): Boolean =
        values.size > STRING_SET_CHUNK_ITEMS || values.sumOf(String::length) > INLINE_STRING_SET_CHARS

    fun chunkEnd(totalLength: Int, offset: Int, chunkSize: Int = STRING_CHUNK_CHARS): Int {
        require(totalLength >= 0 && offset in 0..totalLength && chunkSize > 0)
        return (offset + chunkSize).coerceAtMost(totalLength)
    }

    fun nextSetPage(values: List<String>, offset: Int): List<String> {
        require(offset in 0..values.size)
        if (offset == values.size) return emptyList()
        val result = ArrayList<String>()
        var chars = 0
        var index = offset
        while (index < values.size && result.size < STRING_SET_CHUNK_ITEMS) {
            val value = values[index]
            require(value.length <= STRING_SET_CHUNK_CHARS) { "Preference set item is too large to transfer safely" }
            if (result.isNotEmpty() && chars + value.length > STRING_SET_CHUNK_CHARS) break
            result += value
            chars += value.length
            index++
        }
        return result
    }

    fun nextSetOffset(offset: Int, page: List<String>): Int = offset + page.size
}
