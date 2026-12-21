package com.lostf1sh.pixelplayeross.data.service.auto

/**
 * Last search results per browser. A browser searches once and then reads the results page by
 * page, so each page must come from the same result list instead of a new library query.
 */
internal class AutoSearchCache<T>(private val maxEntries: Int = 4) {
    private val entries = object : LinkedHashMap<String, List<T>>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<T>>): Boolean =
            size > maxEntries
    }

    fun put(browserKey: String, query: String, results: List<T>) {
        synchronized(entries) { entries[key(browserKey, query)] = results }
    }

    fun get(browserKey: String, query: String): List<T>? =
        synchronized(entries) { entries[key(browserKey, query)] }

    private fun key(browserKey: String, query: String) = "$browserKey\u0000${query.trim()}"
}
