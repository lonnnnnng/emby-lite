package com.yellowgm.emby.data

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class HomeLayoutPreferences(
    private val scope: CoroutineScope,
    private val writeLocal: suspend (String, EmbyRepository.HomeLayout) -> Unit,
    private val readRemote: suspend (Session) -> DisplayPreferences?,
    private val writeRemote: suspend (Session, DisplayPreferences) -> Unit,
) {
    private class Entry {
        val state = MutableStateFlow(EmbyRepository.HomeLayout())
        val localWrites = Mutex()
        val remoteWrites = Mutex()
        var hasLocalValue = false
        var revision = 0L
        var uploadedRevision = 0L
    }

    private val entries = ConcurrentHashMap<String, Entry>()
    private val signedOut = MutableStateFlow(EmbyRepository.HomeLayout()).asStateFlow()

    private fun entry(accountId: String): Entry = entries.getOrPut(accountId) { Entry() }

    fun state(accountId: String?): StateFlow<EmbyRepository.HomeLayout> =
        accountId?.let { entry(it).state.asStateFlow() } ?: signedOut

    // long：账号恢复前一次读入本地偏好，设置页首帧即可使用保存值，不依赖首页媒体缓存是否开启。
    fun restore(layouts: Map<String, EmbyRepository.HomeLayout>) {
        layouts.forEach { (accountId, layout) ->
            val entry = entry(accountId)
            synchronized(entry) {
                if (!entry.hasLocalValue) {
                    entry.state.value = layout
                    entry.hasLocalValue = true
                }
            }
        }
    }

    suspend fun load(accountId: String, session: Session): EmbyRepository.HomeLayout {
        val entry = entry(accountId)
        if (synchronized(entry) { entry.hasLocalValue }) return entry.state.value
        return entry.remoteWrites.withLock {
            if (synchronized(entry) { entry.hasLocalValue }) return@withLock entry.state.value
            val remote = readRemote(session) ?: return@withLock entry.state.value
            entry.localWrites.withLock {
                val imported = synchronized(entry) {
                    // long：首次迁移服务器偏好期间仍允许操作开关，迟到的旧响应不能覆盖刚保存的本地选择。
                    if (entry.hasLocalValue) null else {
                        EmbyRepository.HomeLayout.decode(remote.customPrefs[EmbyRepository.HomeLayout.keyName()])
                            .also {
                                entry.state.value = it
                                entry.hasLocalValue = true
                            }
                    }
                }
                if (imported != null) writeLocal(accountId, imported)
            }
            entry.state.value
        }
    }

    fun update(
        accountId: String,
        session: Session,
        transform: (EmbyRepository.HomeLayout) -> EmbyRepository.HomeLayout,
    ): Job {
        val entry = entry(accountId)
        synchronized(entry) {
            entry.state.value = transform(entry.state.value)
            entry.hasLocalValue = true
            entry.revision++
        }
        // long：先在应用作用域落盘，离开设置页不会取消保存；远端慢请求也不能拖住后续本地操作。
        return scope.launch(start = CoroutineStart.UNDISPATCHED) {
            entry.localWrites.withLock { writeLocal(accountId, entry.state.value) }
            try {
                entry.remoteWrites.withLock {
                    if (synchronized(entry) { entry.revision == entry.uploadedRevision }) return@withLock
                    // long：旧版服务器可能还没有 DisplayPreferences 记录，仍要创建 EmbyLite 偏好，不能让首次点击只停留在本机。
                    val existing = readRemote(session) ?: DisplayPreferences()
                    val (layout, revision) = synchronized(entry) { entry.state.value to entry.revision }
                    // long：先合并服务器其他显示偏好，并按账号串行上传，避免连续点击的请求倒序覆盖新设置。
                    writeRemote(session, existing.copy(
                        customPrefs = existing.customPrefs + (EmbyRepository.HomeLayout.keyName() to layout.encode()),
                    ))
                    synchronized(entry) { entry.uploadedRevision = revision }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // long：服务器同步失败时仍以已落盘的本地选择为准，不能把开关恢复成默认值。
            }
        }
    }
}
