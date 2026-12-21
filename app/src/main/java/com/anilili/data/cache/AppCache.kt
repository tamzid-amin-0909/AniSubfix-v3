package com.anilili.data.cache

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

class AppCache(
    val json: Json,
) {
    private data class Entry(val raw: String, val expiresAtMs: Long)

    private val entries = ConcurrentHashMap<String, Entry>()
    private val keyLocks = ConcurrentHashMap<String, Mutex>()

    fun <T> getIfFresh(key: String, deserializer: DeserializationStrategy<T>): T? {
        val entry = entries[key] ?: return null
        if (System.currentTimeMillis() > entry.expiresAtMs) {
            entries.remove(key)
            return null
        }
        return runCatching { json.decodeFromString(deserializer, entry.raw) }
            .onFailure { entries.remove(key) }
            .getOrNull()
    }

    suspend fun <T> getOrFetch(
        key: String,
        serializer: KSerializer<T>,
        ttlMs: Long,
        staleForMs: Long = 0L,
        forceRefresh: Boolean = false,
        cacheIf: (T) -> Boolean = { true },
        fetch: suspend () -> T,
    ): T {
        if (!forceRefresh) {
            getIfFresh(key, serializer)?.let { return it }
        }
        val lock = keyLocks.getOrPut(key) { Mutex() }
        return lock.withLock {
            if (!forceRefresh) {
                getIfFresh(key, serializer)?.let { return@withLock it }
            }
            val value = fetch()
            if (cacheIf(value)) {
                runCatching {
                    entries[key] = Entry(
                        raw = json.encodeToString(serializer, value),
                        expiresAtMs = System.currentTimeMillis() + ttlMs,
                    )
                }
            }
            value
        }
    }

    fun putBatch(items: Map<String, String>, ttlMs: Long) {
        val expiresAt = System.currentTimeMillis() + ttlMs
        items.forEach { (k, v) ->
            entries[k] = Entry(raw = v, expiresAtMs = expiresAt)
        }
    }

    fun clear() {
        entries.clear()
    }
}
