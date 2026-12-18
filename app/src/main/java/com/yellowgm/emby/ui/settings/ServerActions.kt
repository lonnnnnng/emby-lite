package com.yellowgm.emby.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.ui.common.MediaCover
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.LibraryCounts
import com.yellowgm.emby.data.StoredAccount
import com.yellowgm.emby.ui.accounts.ServerConnectionDialog
import com.yellowgm.emby.ui.accounts.ServerPasswordField
import com.yellowgm.emby.ui.common.HillsDivider
import com.yellowgm.emby.ui.common.HillsToggleRow
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class ServerAction(val title: String, val icon: ImageVector) {
    ROUTES("服务器线路", Icons.Filled.Share),
    ICON("修改图标", Icons.Filled.Face),
    ALIAS("修改备注", Icons.Filled.Create),
    PRIVACY("从聚合隐藏", Icons.Filled.Lock),
    COUNTS("媒体库统计", Icons.Filled.Info),
    HISTORY("观看记录", Icons.Filled.DateRange),
    PLAYBACK("播放选项", Icons.Filled.Settings),
    PASSWORD("修改密码", Icons.Filled.Lock),
    EDIT("编辑服务器", Icons.Filled.Edit),
    REMOVE("移除账号", Icons.Filled.Delete),
}

@Composable
internal fun ServerActionDialog(
    repository: EmbyRepository,
    account: StoredAccount,
    action: ServerAction,
    onOpenDetail: (EmbyItem) -> Unit,
    onClose: () -> Unit,
) {
    when (action) {
        ServerAction.EDIT -> ServerConnectionDialog(repository, account, onClose)
        ServerAction.COUNTS -> ServerCountsDialog(repository, account.id, onClose)
        ServerAction.HISTORY -> ServerHistoryDialog(repository, account.id, onOpenDetail, onClose)
        ServerAction.ICON, ServerAction.ALIAS, ServerAction.PRIVACY, ServerAction.PLAYBACK, ServerAction.PASSWORD ->
            ServerEditActionDialog(repository, account, action, onClose)
        ServerAction.REMOVE, ServerAction.ROUTES -> Unit
    }
}

@Composable
private fun ServerEditActionDialog(
    repository: EmbyRepository,
    account: StoredAccount,
    action: ServerAction,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf(if (action == ServerAction.ICON) account.iconUrl.orEmpty() else account.alias) }
    var oldPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var allowDirectLink by remember { mutableStateOf(account.allowStrmDirectLink) }
    var disablePreload by remember { mutableStateOf(account.disableEpisodePreload) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val title = if (action == ServerAction.PRIVACY && account.hiddenFromAggregate) "恢复聚合显示" else action.title

    fun save() {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                when (action) {
                    ServerAction.ALIAS -> repository.renameAccount(account.id, value)
                    ServerAction.ICON -> {
                        val input = value.trim().takeIf(String::isNotEmpty)
                        val url = input?.toHttpUrlOrNull()
                        require(input == null || (url != null && url.username.isEmpty() && url.password.isEmpty())) {
                            "请输入 HTTP 或 HTTPS 图片地址"
                        }
                        repository.updateServerPreferences(account.id) { it.copy(iconUrl = url?.toString()) }
                    }
                    ServerAction.PRIVACY -> repository.updateServerPreferences(account.id) {
                        it.copy(hiddenFromAggregate = !account.hiddenFromAggregate)
                    }
                    ServerAction.PLAYBACK -> repository.updateServerPreferences(account.id) {
                        it.copy(allowStrmDirectLink = allowDirectLink, disableEpisodePreload = disablePreload)
                    }
                    ServerAction.PASSWORD -> {
                        require(newPassword.isNotBlank()) { "请输入新密码" }
                        require(newPassword == confirmPassword) { "两次输入的新密码不一致" }
                        repository.changeServerPassword(account.id, oldPassword, newPassword)
                    }
                    else -> return@launch
                }
                onClose()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.userMessage()
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() }, title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (action) {
                    ServerAction.ALIAS, ServerAction.ICON -> OutlinedTextField(
                        value, { value = it; error = null }, enabled = !busy, singleLine = true,
                        label = { Text(if (action == ServerAction.ALIAS) "备注名" else "图片地址") },
                        supportingText = { Text(if (action == ServerAction.ALIAS) "留空使用服务器名称" else "留空恢复默认图标") },
                    )
                    ServerAction.PRIVACY -> Text(if (account.hiddenFromAggregate) {
                        "在聚合视界恢复显示此账号的媒体库、收藏和续播。"
                    } else {
                        "从聚合视界隐藏此账号的媒体库、收藏和续播。仍可从服务器页单独打开。"
                    })
                    ServerAction.PLAYBACK -> {
                        HillsToggleRow("STRM 直链播放", allowDirectLink) { if (!busy) allowDirectLink = it }
                        HillsDivider()
                        HillsToggleRow("禁用下一集预加载", disablePreload, "仅对当前服务器账号生效") {
                            if (!busy) disablePreload = it
                        }
                    }
                    ServerAction.PASSWORD -> {
                        ServerPasswordField(oldPassword, { oldPassword = it }, "旧密码", !busy)
                        ServerPasswordField(newPassword, { newPassword = it }, "新密码", !busy)
                        ServerPasswordField(confirmPassword, { confirmPassword = it }, "确认新密码", !busy)
                    }
                    else -> Unit
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("取消") } },
        confirmButton = { Button(enabled = !busy, onClick = ::save) { Text("确定") } },
    )
}

@Composable
private fun ServerCountsDialog(repository: EmbyRepository, accountId: String, onClose: () -> Unit) {
    var counts by remember { mutableStateOf<LibraryCounts?>(null) }
    var versions by remember { mutableStateOf<LibraryCounts?>(null) }
    var versionsError by remember { mutableStateOf<String?>(null) }
    var loadingVersions by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(accountId, retry) {
        error = null
        try {
            counts = repository.serverLibraryCounts(accountId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.userMessage()
        }
    }
    AlertDialog(
        onDismissRequest = onClose, title = { Text("媒体库统计") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val data = counts
                when {
                    error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    data == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    else -> {
                        listOf(
                            Triple("电影", data.movies, versions?.movies),
                            Triple("剧集", data.series, versions?.series),
                            Triple("单集", data.episodes, versions?.episodes),
                        ).forEach { (label, count, withVersions) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label)
                                Text(if (withVersions == null) "$count" else "$count · 含版本 $withVersions")
                            }
                        }
                        if (loadingVersions) LinearProgressIndicator(Modifier.fillMaxWidth())
                        versionsError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (versions == null && !loadingVersions) TextButton(onClick = {
                            scope.launch {
                                loadingVersions = true
                                versionsError = null
                                try {
                                    versions = repository.serverVersionCounts(accountId, data.series)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    versionsError = failure.userMessage()
                                } finally {
                                    loadingVersions = false
                                }
                            }
                        }) { Text("统计多个版本") }
                    }
                }
            }
        },
        dismissButton = { if (error != null) TextButton(onClick = { retry++ }) { Text("重试") } },
        confirmButton = { TextButton(onClick = onClose) { Text("关闭") } },
    )
}

@Composable
private fun ServerHistoryDialog(
    repository: EmbyRepository,
    accountId: String,
    onOpenDetail: (EmbyItem) -> Unit,
    onClose: () -> Unit,
) {
    var entries by remember { mutableStateOf<List<EmbyItem>>(emptyList()) }
    var pageOffset by remember { mutableIntStateOf(0) }
    var nextOffset by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var opening by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val formatter = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm") }
    LaunchedEffect(accountId, pageOffset, retry) {
        loading = true
        error = null
        try {
            val result = repository.serverWatchHistory(accountId, pageOffset)
            val added = result.items.filter { it.id.isNotBlank() && entries.none { existing -> existing.id == it.id } }
            entries = entries + added.distinctBy(EmbyItem::id)
            nextOffset = pageOffset + result.items.size
            hasMore = added.isNotEmpty() && nextOffset < result.totalRecordCount
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.userMessage()
        } finally {
            loading = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!opening) onClose() }, title = { Text("观看记录") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(entries, key = EmbyItem::id) { entry ->
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !opening) {
                            scope.launch {
                                opening = true
                                try {
                                    if (repository.activateForOpen(accountId)) {
                                        onClose()
                                        onOpenDetail(entry)
                                    } else error = "无法打开此账号的媒体，请检查连接或重新登录"
                                } finally {
                                    opening = false
                                }
                            }
                        }.padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MediaCover(entry, repository.posterUrl(entry, maxHeight = 120, accountId = accountId),
                            Modifier.size(width = 42.dp, height = 60.dp))
                        Column(Modifier.weight(1f)) {
                            Text(entry.seriesName ?: entry.name, style = MaterialTheme.typography.bodyLarge)
                            if (entry.seriesName != null) Text(
                                listOfNotNull(entry.episodeLabel, entry.name).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            entry.userData?.lastPlayedDate?.let { stored ->
                                val date = runCatching { OffsetDateTime.parse(stored).atZoneSameInstant(ZoneId.systemDefault()).format(formatter) }.getOrNull()
                                if (date != null) Text(date, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                item {
                    when {
                        loading || opening -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        error != null -> {
                            Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = { retry++ }) { Text("重试") }
                        }
                        entries.isEmpty() -> Text("暂无观看记录")
                        hasMore -> TextButton(onClick = { pageOffset = nextOffset }) { Text("加载更多") }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !opening, onClick = onClose) { Text("关闭") } },
    )
}
