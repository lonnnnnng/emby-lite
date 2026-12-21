package com.yellowgm.emby.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class AggregateFeedCache {
    internal data class Key(val accountId: String, val feed: EmbyRepository.Feed)
    internal data class Request(val generation: Long, val revision: Long)
    private data class Entry(val items: List<EmbyItem>, val savedAtMs: Long)

    private val lock = Any()
    private val items = mutableMapOf<Key, Entry>()
    private val revisions = mutableMapOf<Key, Long>()
    private val requests = mutableMapOf<Key, Long>()
    private val _revision = MutableStateFlow(0L)
    val revision = _revision.asStateFlow()

    fun cached(key: Key, ttlDays: Int = 7): List<EmbyItem>? = synchronized(lock) {
        val entry = items[key] ?: return@synchronized null
        if (mediaCacheEntryExpired(entry.savedAtMs, System.currentTimeMillis(), ttlDays)) {
            invalidateLocked(key)
            _revision.value += 1L
            return@synchronized null
        }
        entry.items
    }

    fun revision(key: Key): Long = synchronized(lock) { revisions[key] ?: 0L }

    // long：同一分段只接受最后发起的请求，防止较早的慢响应覆盖手动刷新或状态变更后的结果。
    fun beginRequest(key: Key): Request = synchronized(lock) {
        val generation = (requests[key] ?: 0L) + 1L
        requests[key] = generation
        Request(generation, revisions[key] ?: 0L)
    }

    // long：检查版本与写入放在同一临界区，避免失效刚清缓存时旧响应又把旧快照写回来。
    fun cacheIfCurrent(key: Key, request: Request, result: List<EmbyItem>, accountExists: Boolean): Boolean =
        synchronized(lock) {
            if (!accountExists || requests[key] != request.generation || (revisions[key] ?: 0L) != request.revision) {
                return@synchronized false
            }
            items[key] = Entry(result, System.currentTimeMillis())
            true
        }

    fun invalidate(accountId: String, feeds: Set<EmbyRepository.Feed>) {
        if (feeds.isEmpty()) return
        synchronized(lock) {
            feeds.forEach { feed -> invalidateLocked(Key(accountId, feed)) }
            _revision.value += 1L
        }
    }

    fun removeAccount(accountId: String) {
        synchronized(lock) {
            val keys = (items.keys + revisions.keys + requests.keys).filter { it.accountId == accountId }.toSet()
            keys.forEach(::invalidateLocked)
            // long：账号移除后即使当前没有已缓存分段，也要让页面丢弃该账号持有的旧快照。
            _revision.value += 1L
        }
    }

    fun clear() {
        synchronized(lock) {
            val keys = (items.keys + revisions.keys + requests.keys).toSet()
            keys.forEach(::invalidateLocked)
            _revision.value += 1L
        }
    }

    private fun invalidateLocked(key: Key) {
        items.remove(key)
        revisions[key] = (revisions[key] ?: 0L) + 1L
        requests[key] = (requests[key] ?: 0L) + 1L
    }
}
