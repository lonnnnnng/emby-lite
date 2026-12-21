package com.yellowgm.emby.ui.detail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.data.CrossServerMovie
import com.yellowgm.emby.data.EmbyException
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.isCrossServerSource
import com.yellowgm.emby.ui.aggregate.feedName
import com.yellowgm.emby.ui.common.userMessage
import com.yellowgm.emby.ui.common.LoadingIndicator
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

@Composable
internal fun CrossServerMoviesDialog(
    repository: EmbyRepository,
    item: EmbyItem,
    onOpen: suspend (String, EmbyItem) -> Boolean,
    onDismiss: () -> Unit,
) {
    val accounts by repository.accounts.collectAsStateWithLifecycle()
    val originId = remember { repository.currentAccountId() }
    val origin = accounts.firstOrNull { it.id == originId }
    val sources = origin?.let { account -> accounts.filter { it.isCrossServerSource(account) } }.orEmpty()
    val scope = rememberCoroutineScope()
    val permits = remember { Semaphore(3) }
    var opening by remember { mutableStateOf(false) }
    var openError by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        title = { Text("其他服务器片源") },
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = !opening, dismissOnClickOutside = !opening),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sources.isEmpty()) Text("没有其他可参与聚合的服务器")
                if (opening) LoadingIndicator(Modifier.fillMaxWidth().height(56.dp))
                openError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Column(Modifier.fillMaxWidth().heightIn(max = 350.dp).verticalScroll(rememberScrollState())) {
                    for (source in sources) {
                        key(source.id) {
                            CrossServerSourceResults(
                                name = source.feedName(accounts),
                                enabled = !opening,
                                lookup = {
                                    permits.withPermit { repository.crossServerMovies(requireNotNull(originId), source.id, item) }
                                },
                                onSelect = { movie ->
                                    opening = true
                                    openError = null
                                    scope.launch {
                                        try {
                                            if (onOpen(source.id, movie.item)) onDismiss()
                                            else openError = "无法打开此片源，请检查服务器连接或重新登录"
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            openError = failure.userMessage()
                                        } finally {
                                            opening = false
                                        }
                                    }
                                },
                            )
                            HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = !opening) { Text("关闭") } },
    )
}

@Composable
private fun CrossServerSourceResults(
    name: String,
    enabled: Boolean,
    lookup: suspend () -> List<CrossServerMovie>,
    onSelect: (CrossServerMovie) -> Unit,
) {
    var results by remember { mutableStateOf<List<CrossServerMovie>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        try {
            results = lookup()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // long：重试按来源独立显示故障，避免把连接中断解释为没有匹配片源。
            error = when (failure) {
                is InterruptedIOException -> "连接超时，请重试"
                is IOException -> "无法连接服务器，请重试"
                is EmbyException -> if (failure.code in listOf(401, 403)) "登录已失效或无权访问" else "服务器错误（HTTP ${failure.code}）"
                else -> failure.userMessage()
            }
        }
    }
    Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 6.dp))
    when {
        error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(error.orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { error = null; attempt++ }, enabled = enabled) { Text("重试") }
        }
        results == null -> LoadingIndicator(Modifier.fillMaxWidth().height(56.dp))
        results.isNullOrEmpty() -> Text("未找到片源", style = MaterialTheme.typography.bodyMedium)
        else -> results.orEmpty().forEach { movie ->
            OutlinedButton(
                enabled = enabled,
                onClick = { onSelect(movie) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(listOfNotNull(movie.item.episodeLabel, movie.item.name, movie.item.productionYear).joinToString(" · "))
                    val quality = movie.qualities.joinToString(" / ").ifBlank { "画质未知" }
                    Text(
                        "${if (movie.verified) "资料 ID 已匹配" else "同名候选 · 待确认"} · $quality",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
