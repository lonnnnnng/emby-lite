package com.yellowgm.emby.data.offline

import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException

internal class OfflineIndexStore(val directory: File, private val json: Json, scope: CoroutineScope) {
    private val index = AtomicFile(File(directory, "index.json"))
    private val lock = Mutex()
    private val _state = MutableStateFlow(OfflineIndex())
    val state = _state.asStateFlow()

    val ready = scope.async(Dispatchers.IO) {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建下载目录" }
        val saved = try {
            json.decodeFromString(OfflineIndex.serializer(), index.readFully().decodeToString())
        } catch (_: FileNotFoundException) {
            OfflineIndex()
        }
        val recovered = saved.copy(downloads = saved.downloads.map(::recover))
        if (saved != recovered) write(recovered)
        _state.value = recovered
    }

    // long：媒体文件使用任务 UUID，原始文件名只用于展示信息，不能决定本机路径。
    fun partial(id: String): File = File(directory, "${safeId(id)}.part")
    fun completed(id: String): File = File(directory, "${safeId(id)}.media")

    private fun safeId(id: String): String {
        require(java.util.UUID.fromString(id).toString() == id)
        return id
    }

    suspend fun edit(durable: Boolean = true, transform: (OfflineIndex) -> OfflineIndex) {
        ready.await()
        withContext(Dispatchers.IO) {
            lock.withLock {
                val updated = transform(_state.value)
                if (updated == _state.value) return@withLock
                if (durable) write(updated)
                _state.value = updated
            }
        }
    }

    suspend fun update(id: String, durable: Boolean = true, transform: (OfflineDownload) -> OfflineDownload) =
        edit(durable) { index ->
            index.copy(downloads = index.downloads.map { if (it.id == id) transform(it) else it })
        }

    private fun recover(task: OfflineDownload): OfflineDownload {
        val size = partial(task.id).length()
        val final = completed(task.id)
        // long：文件先原子改名再提交索引。两步之间退出也能恢复已经完整写入的文件。
        if (final.isFile && task.totalBytes != null && task.totalBytes > 0 && final.length() == task.totalBytes) {
            return task.copy(status = DownloadStatus.COMPLETE, receivedBytes = final.length(), message = null, restartRequired = false)
        }
        return when (task.status) {
            DownloadStatus.COMPLETE -> task.copy(
                status = DownloadStatus.FAILED, receivedBytes = size, message = "本地文件已丢失或不完整", restartRequired = true,
            )
            DownloadStatus.QUEUED, DownloadStatus.WAITING_WIFI, DownloadStatus.DOWNLOADING -> task.copy(
                status = DownloadStatus.PAUSED, receivedBytes = size, message = "下载已中断，可继续",
            )
            else -> task.copy(receivedBytes = size)
        }
    }

    private fun write(state: OfflineIndex) {
        val bytes = json.encodeToString(OfflineIndex.serializer(), state).encodeToByteArray()
        val output = index.startWrite()
        try {
            output.write(bytes)
            index.finishWrite(output)
        } catch (error: Exception) {
            index.failWrite(output)
            throw error
        }
    }
}
