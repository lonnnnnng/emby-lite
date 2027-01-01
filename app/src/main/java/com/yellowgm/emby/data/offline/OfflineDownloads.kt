package com.yellowgm.emby.data.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.yellowgm.emby.data.EmbyApi
import com.yellowgm.emby.data.EmbyException
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.RetryInterceptor
import com.yellowgm.emby.data.Session
import com.yellowgm.emby.data.versionLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.util.UUID

internal class OfflineDownloads(
    context: Context,
    private val repository: EmbyRepository,
    private val api: EmbyApi,
    httpClient: OkHttpClient,
    json: Json,
    private val scope: CoroutineScope,
) {
    private val store = OfflineIndexStore(File(context.noBackupFilesDir, "offline"), json, scope)
    val state = store.state
    val ready = store.ready
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val commands = Mutex()
    private val queueOwner = Mutex()
    private val queueChanges = Channel<Unit>(Channel.CONFLATED)
    private var transfer: Pair<String, Job>? = null

    private val client = httpClient.newBuilder().apply {
        // long：原文件请求带账号令牌，不能把它或续传头转发给未核实的重定向目标。
        followRedirects(false)
        followSslRedirects(false)
        retryOnConnectionFailure(false)
        interceptors().removeAll { it is RetryInterceptor }
    }.build()

    suspend fun freeBytes(): Long {
        ready.await()
        return withContext(Dispatchers.IO) { store.directory.usableSpace }
    }

    suspend fun enqueue(accountId: String, item: EmbyItem, source: MediaSource): OfflineDownload = commands.withLock {
        ready.await()
        require(item.type == "Movie" || item.type == "Episode")
        item.offlineEligibility(source)?.let { throw DownloadProblem(it) }
        val owner = repository.accounts.value.firstOrNull { it.id == accountId } ?: throw DownloadProblem("下载账号已移除")
        val sourceId = requireNotNull(source.id)
        val serverId = owner.routeServerId ?: owner.serverId
        find(accountId, serverId, item.id, sourceId)?.let { return@withLock it }
        val expected = source.size?.takeIf { it > 0 }
        withContext(Dispatchers.IO) { requireStorage(store.directory, expected ?: 0) }
        val task = OfflineDownload(
            id = UUID.randomUUID().toString(),
            accountId = accountId,
            ownerLabel = listOfNotNull(owner.serverName, owner.displayName).joinToString(" · "),
            serverId = serverId,
            itemId = item.id,
            sourceId = sourceId,
            title = listOfNotNull(item.seriesName?.takeIf { item.type == "Episode" }, item.episodeLabel, item.name)
                .joinToString(" · "),
            version = source.versionLabel(item.mediaSources.indexOf(source).coerceAtLeast(0)),
            container = source.container,
            durationMs = (source.runTimeTicks ?: item.runTimeTicks ?: 0) / 10_000,
            sourceBitrate = source.bitrate,
            streams = (source.mediaStreams.ifEmpty { item.mediaStreams }).filterNot { it.isExternal },
            expectedBytes = expected,
        )
        store.edit { it.copy(downloads = it.downloads + task) }
        queueChanges.trySend(Unit)
        task
    }

    fun existing(accountId: String, itemId: String, sourceId: String): OfflineDownload? {
        val owner = repository.accounts.value.firstOrNull { it.id == accountId } ?: return null
        return find(accountId, owner.routeServerId ?: owner.serverId, itemId, sourceId)
    }

    private fun find(accountId: String, serverId: String?, itemId: String, sourceId: String) =
        state.value.downloads.firstOrNull {
            it.accountId == accountId && it.serverId == serverId && it.itemId == itemId && it.sourceId == sourceId
        }

    suspend fun pause(id: String) = commands.withLock {
        stopTransfer(id)
        store.update(id) {
            if (it.status in unfinished || it.status == DownloadStatus.PAUSED) {
                it.copy(status = DownloadStatus.PAUSED, message = null)
            } else it
        }
        queueChanges.trySend(Unit)
    }

    suspend fun resume(id: String, restart: Boolean) = commands.withLock {
        ready.await()
        val task = state.value.downloads.firstOrNull { it.id == id } ?: return@withLock
        if (task.status !in setOf(DownloadStatus.PAUSED, DownloadStatus.FAILED)) return@withLock
        resolveOwner(task)
        if (task.restartRequired && !restart) throw DownloadProblem("该任务需要重新下载")
        if (restart) {
            withContext(Dispatchers.IO) {
                deleteFile(store.partial(id))
                deleteFile(store.completed(id))
            }
        }
        store.update(id) {
            val queued = it.copy(status = DownloadStatus.QUEUED, message = null, restartRequired = false)
            if (restart) queued.copy(receivedBytes = 0, totalBytes = null, validator = null, expectedBytes = null)
            else queued
        }
        queueChanges.trySend(Unit)
    }

    suspend fun delete(id: String) = commands.withLock {
        ready.await()
        if (state.value.downloads.none { it.id == id }) return@withLock
        stopTransfer(id)
        withContext(Dispatchers.IO) {
            deleteFile(store.partial(id))
            deleteFile(store.completed(id))
        }
        store.edit { it.copy(downloads = it.downloads.filterNot { task -> task.id == id }) }
        queueChanges.trySend(Unit)
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        store.edit { it.copy(wifiOnly = enabled) }
        queueChanges.trySend(Unit)
    }

    fun serviceUnavailable() {
        scope.launch {
            runCatching {
                store.edit { index ->
                    index.copy(downloads = index.downloads.map {
                        if (it.status in waiting) it.copy(status = DownloadStatus.PAUSED, message = "未能启动后台下载，请继续任务")
                        else it
                    })
                }
            }
        }
    }

    suspend fun playback(id: String): Pair<OfflineDownload, File> {
        ready.await()
        val task = state.value.downloads.firstOrNull { it.id == id && it.status == DownloadStatus.COMPLETE }
            ?: throw DownloadProblem("该下载尚未完成")
        val file = store.completed(id)
        if (!withContext(Dispatchers.IO) { file.isFile && file.length() == task.totalBytes }) {
            store.update(id) {
                it.copy(status = DownloadStatus.FAILED, restartRequired = true, message = "本地文件已丢失或不完整")
            }
            throw DownloadProblem("本地文件已丢失或不完整")
        }
        return task to file
    }

    fun savePosition(id: String, position: Long) {
        scope.launch {
            runCatching { store.update(id) { if (it.status == DownloadStatus.COMPLETE) it.copy(positionMs = position) else it } }
        }
    }

    suspend fun runQueue() = queueOwner.withLock {
        ready.await()
        while (true) {
            val next = commands.withLock { state.value.downloads.firstOrNull { it.status in waiting } } ?: return@withLock
            if (requiresWifi()) {
                store.edit { index ->
                    index.copy(downloads = index.downloads.map {
                        if (it.status in waiting) it.copy(status = DownloadStatus.WAITING_WIFI) else it
                    })
                }
                // long：等待 Wi-Fi 期间保留通知，但用系统网络回调唤醒队列，避免每秒轮询耗电。
                awaitWifiOrQueueChange()
                continue
            }
            coroutineScope {
                val job = commands.withLock {
                    if (state.value.downloads.none { it.id == next.id && it.status in waiting }) return@withLock null
                    launch(start = CoroutineStart.LAZY) { runTransfer(next.id) }.also {
                        transfer = next.id to it
                        it.start()
                    }
                }
                job?.join()
                if (transfer?.second === job) transfer = null
            }
        }
    }

    private suspend fun runTransfer(id: String) = coroutineScope {
        val task = state.value.downloads.first { it.id == id }
        val part = store.partial(id)
        val downloadJob = coroutineContext[Job]!!
        val guard = launch {
            while (isActive) {
                if (requiresWifi() || !ownerAvailable(task)) {
                    downloadJob.cancel()
                    break
                }
                delay(500)
            }
        }
        try {
            store.update(id) { it.copy(status = DownloadStatus.DOWNLOADING, message = null) }
            val session = resolveOwner(task)
            // long：每次续传都确认原账号仍可访问所选版本，避免服务器在版本下架后返回默认文件。
            val item = try {
                api.item(session, task.itemId, fields = "MediaSources,CanDownload", bounded = true)
            } catch (error: EmbyException) {
                throw DownloadProblem(when (error.code) {
                    401, 403 -> "下载被拒绝，请检查 Emby 账号和下载权限"
                    404 -> "Emby 上的原文件已不存在"
                    else -> "无法核对原文件（HTTP ${error.code}）"
                })
            }
            val source = item.mediaSources.firstOrNull { it.id == task.sourceId }
                ?: throw DownloadProblem("Emby 上的这个版本已不存在")
            item.offlineEligibility(source)?.let { throw DownloadProblem(it) }
            val currentSize = source.size?.takeIf { it > 0 }
            val current = task.copy(expectedBytes = currentSize ?: task.expectedBytes)
            if (task.totalBytes != null && currentSize != null && task.totalBytes != currentSize) {
                throw DownloadProblem("源文件大小有变化，请重新下载", restartRequired = true)
            }
            val request = api.originalDownloadRequest(session, task.itemId, task.sourceId)
            downloadFile(client, request, part, store.completed(id), current, onHeaders = { headers ->
                store.update(id) { it.copy(
                    totalBytes = headers.total,
                    expectedBytes = current.expectedBytes,
                    validator = headers.validator,
                    streams = (source.mediaStreams.ifEmpty { item.mediaStreams }).filterNot { stream -> stream.isExternal },
                ) }
            }, onProgress = { received ->
                store.update(id, durable = false) { it.copy(receivedBytes = received) }
            })
            withContext(NonCancellable) {
                // long：文件改名已与下载校验同处 IO 成功路径，状态提交不可取消以保证列表及时显示完成。
                store.update(id) { it.copy(status = DownloadStatus.COMPLETE, receivedBytes = it.totalBytes ?: 0) }
            }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                val progress = withContext(Dispatchers.IO) { part.length() }
                val committed = completedFileIsValid(id)
                store.update(id) {
                    when {
                        it.status !in unfinished -> it
                        committed -> it.copy(status = DownloadStatus.COMPLETE, receivedBytes = it.totalBytes ?: progress,
                            message = null, restartRequired = false)
                        !ownerAvailable(task) -> it.copy(status = DownloadStatus.FAILED, receivedBytes = progress, message = "下载账号已变更")
                        requiresWifi() -> it.copy(status = DownloadStatus.WAITING_WIFI, receivedBytes = progress)
                        else -> it.copy(status = DownloadStatus.PAUSED, receivedBytes = progress, message = "下载已中断，可继续")
                    }
                }
            }
            throw cancelled
        } catch (error: Exception) {
            val problem = error as? DownloadProblem
            val progress = withContext(Dispatchers.IO) { part.length() }
            val noSpace = withContext(Dispatchers.IO) { store.directory.usableSpace < 1024 * 1024 }
            val committed = completedFileIsValid(id)
            store.update(id) {
                if (committed) it.copy(status = DownloadStatus.COMPLETE, receivedBytes = it.totalBytes ?: progress,
                    message = null, restartRequired = false)
                else it.copy(
                    status = DownloadStatus.FAILED,
                    receivedBytes = progress,
                    message = problem?.message ?: if (noSpace) "设备存储空间不足" else "下载中断，请检查网络后重试",
                    restartRequired = problem?.restartRequired == true,
                )
            }
        } finally {
            guard.cancel()
        }
    }

    private suspend fun completedFileIsValid(id: String): Boolean {
        val total = state.value.downloads.firstOrNull { it.id == id }?.totalBytes
        return withContext(Dispatchers.IO) { completedFileMatches(store.completed(id), total) }
    }

    private fun requiresWifi(): Boolean {
        if (!state.value.wifiOnly) return false
        val network = connectivity?.activeNetwork ?: return true
        return connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true
    }

    private suspend fun awaitWifiOrQueueChange() {
        val manager = connectivity ?: run {
            queueChanges.receive()
            return
        }
        coroutineScope {
            val wake = CompletableDeferred<Unit>()
            val queueWake = launch { queueChanges.receive(); wake.complete(Unit) }
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    if (manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                        wake.complete(Unit)
                    }
                }

                override fun onCapabilitiesChanged(network: android.net.Network, capabilities: NetworkCapabilities) {
                    if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) wake.complete(Unit)
                }
            }
            manager.registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), callback,
            )
            try {
                // long：注册后立即复核当前网络，覆盖检查与注册之间 Wi-Fi 刚好连上的竞态。
                if (requiresWifi()) wake.await()
            } finally {
                queueWake.cancel()
                runCatching { manager.unregisterNetworkCallback(callback) }
            }
        }
    }

    private fun ownerAvailable(task: OfflineDownload): Boolean = ownerFor(task) != null

    private fun ownerFor(task: OfflineDownload) = repository.accounts.value.firstOrNull {
        it.id == task.accountId && it.token.isNotBlank() &&
            (task.serverId == null || (it.routeServerId ?: it.serverId) == task.serverId)
    }

    private fun resolveOwner(task: OfflineDownload): Session = ownerFor(task)?.let { owner ->
        repository.session.value?.takeIf { repository.currentAccountId() == owner.id } ?: owner.toSession()
    } ?: throw DownloadProblem("原下载账号不可用，请在服务器中重新登录")

    private suspend fun stopTransfer(id: String) {
        transfer?.takeIf { it.first == id }?.second?.cancelAndJoin()
    }

    private fun deleteFile(file: File) {
        if (file.exists() && !file.delete()) throw DownloadProblem("无法删除本地文件")
    }

    private companion object {
        val waiting = setOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_WIFI)
        val unfinished = waiting + DownloadStatus.DOWNLOADING
    }
}
