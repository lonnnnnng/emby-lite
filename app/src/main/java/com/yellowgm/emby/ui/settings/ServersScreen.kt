package com.yellowgm.emby.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.ui.common.LoadingArtwork
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.ui.accounts.ServerConnectionDialog
import com.yellowgm.emby.data.ServerRoute
import com.yellowgm.emby.data.Session
import com.yellowgm.emby.data.StoredAccount
import com.yellowgm.emby.ui.common.HillsTopBar
import com.yellowgm.emby.ui.common.userMessage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun StoredAccount.isActiveFor(session: Session?): Boolean =
    session != null && userId == session.userId && effectiveUrl == session.serverUrl

internal fun lastUseLabel(at: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    if (at <= 0) return "尚未使用"
    val date = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    return when (date) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> if (date.year == today.year) "${date.monthValue} 月 ${date.dayOfMonth} 日" else date.toString()
    }
}

@Composable
internal fun ServersScreen(
    repository: EmbyRepository,
    onOpenDetail: (EmbyItem) -> Unit,
    onOpenHistory: (String) -> Unit,
) {
    val session by repository.session.collectAsStateWithLifecycle()
    val accounts by repository.accounts.collectAsStateWithLifecycle()
    val busy by repository.busy.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var removeTarget by remember { mutableStateOf<StoredAccount?>(null) }
    var addServer by remember { mutableStateOf(false) }
    var selectedAction by remember { mutableStateOf<Pair<String, ServerAction>?>(null) }
    var routeId by remember { mutableStateOf<String?>(null) }
    var deleteRoute by remember { mutableStateOf<ServerRoute?>(null) }
    var newRouteName by remember { mutableStateOf("") }
    var newRouteUrl by remember { mutableStateOf("") }
    var routeError by remember { mutableStateOf<String?>(null) }
    var routeAction by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var signOut by remember { mutableStateOf(false) }
    val messages = remember { SnackbarHostState() }

    Scaffold(
        topBar = {
            HillsTopBar("服务器") {
                IconButton(onClick = { addServer = true }, enabled = !busy) { Icon(Icons.Filled.Add, "连接服务器") }
                Box {
                    IconButton(onClick = { more = true }, enabled = !busy) {
                        Icon(Icons.Filled.MoreVert, "更多")
                    }
                    DropdownMenu(more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(text = { Text("连接详情") }, onClick = { more = false; details = true })
                        DropdownMenuItem(text = { Text("退出当前账号", color = MaterialTheme.colorScheme.error) },
                            onClick = { more = false; signOut = true })
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(messages, Modifier.padding(bottom = 80.dp)) },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(144.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (accounts.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("还没有连接的服务器", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(accounts, key = { it.id }) { account ->
                ServerTile(
                    account = account, active = account.isActiveFor(session), busy = busy,
                    onOpen = {
                        if (account.isActiveFor(session)) details = true
                        else scope.launch {
                            if (!repository.activateForOpen(account.id)) messages.showSnackbar("无法切换到此账号，请检查连接或重新登录")
                        }
                    },
                    onAction = { action ->
                        when (action) {
                            ServerAction.ROUTES -> {
                                routeId = account.id
                                newRouteName = ""
                                newRouteUrl = ""
                                routeError = null
                                routeAction = null
                                repository.clearAuthError()
                            }
                            ServerAction.REMOVE -> removeTarget = account
                            ServerAction.HISTORY -> onOpenHistory(account.id)
                            else -> selectedAction = account.id to action
                        }
                    },
                )
            }
        }
        if (busy) LinearProgressIndicator(Modifier.padding(padding).fillMaxWidth())
    }

    if (details) session?.let {
        ConnectionInfo(repository, it, onClose = { details = false })
    }
    if (signOut) {
        AlertDialog(
            onDismissRequest = { signOut = false }, title = { Text("退出当前账号？") },
            text = { Text("已保存的账号和线路将保留在本机。") },
            confirmButton = { TextButton(onClick = { signOut = false; scope.launch { repository.signOut() } }) {
                Text("退出", color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton(onClick = { signOut = false }) { Text("取消") } },
        )
    }

    if (addServer) ServerConnectionDialog(repository, onClose = { addServer = false })
    selectedAction?.let { (accountId, action) ->
        accounts.firstOrNull { it.id == accountId }?.let { account ->
            ServerActionDialog(repository, account, action, onClose = { selectedAction = null })
        }
    }

    // long：线路切换、删除都会更新账号快照，弹窗始终从最新列表读取选中状态。
    accounts.firstOrNull { it.id == routeId }?.let { account ->
        fun select(id: String?) {
            scope.launch {
                routeAction = "switch"
                routeError = null
                repository.clearAuthError()
                try {
                    repository.selectRoute(account.id, id)
                    routeError = repository.authError.value
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    routeError = error.userMessage()
                } finally {
                    routeAction = null
                }
            }
        }
        deleteRoute?.let { route ->
            AlertDialog(
                onDismissRequest = { deleteRoute = null }, title = { Text("删除线路？") },
                text = { Text(route.name) },
                confirmButton = { TextButton(onClick = {
                    scope.launch { repository.removeRoute(account.id, route.id) }
                    deleteRoute = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
                dismissButton = { TextButton(onClick = { deleteRoute = null }) { Text("取消") } },
            )
        }
        AlertDialog(
            onDismissRequest = { routeId = null },
            title = { Text("线路管理 · ${account.displayName}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).imePadding()) {
                    Text("主线路", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            account.serverUrl,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (account.activeRouteId == null) {
                            Text("使用中", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
                        } else {
                            TextButton(enabled = !busy, onClick = { select(null) }) {
                                Text("切换", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (routeError != null) {
                        Text(routeError.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.height(6.dp))
                    }
                    account.routes.forEach { route ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(route.name, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    route.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (account.activeRouteId == route.id) {
                                Text("使用中", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
                            } else {
                                TextButton(enabled = !busy, onClick = { select(route.id) }) {
                                    Text("切换", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            IconButton(enabled = !busy, onClick = { deleteRoute = route }) {
                                Icon(Icons.Filled.Delete, "删除线路", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (routeAction != null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            if (routeAction == "switch") "正在验证并切换线路…" else "正在验证并添加线路…",
                            modifier = Modifier.padding(top = 6.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedTextField(
                        value = newRouteName,
                        onValueChange = { newRouteName = it },
                        label = { Text("线路名称（可选）") },
                        singleLine = true,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = newRouteUrl,
                        onValueChange = { newRouteUrl = it },
                        label = { Text("备用地址") },
                        placeholder = { Text("192.168.1.2:8096") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    if (newRouteUrl.isNotBlank()) {
                        scope.launch {
                            routeAction = "add"
                            try {
                                repository.addRoute(account.id, newRouteName, newRouteUrl)
                                routeError = null
                                newRouteName = ""
                                newRouteUrl = ""
                                routeId = null
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                routeError = error.userMessage()
                            } finally {
                                routeAction = null
                            }
                        }
                    }
                    else routeError = "请填写备用地址"
                }) { Text("添加") }
            },
            dismissButton = {
                TextButton(onClick = { routeId = null }) { Text("关闭") }
            },
        )
    }

    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("移除账号") },
            text = {
                Text("从本机移除「${target.alias.ifBlank { target.serverName ?: target.userName }} · ${target.userName}」？\n${target.serverUrl}\n服务器上的数据将保留。")
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { repository.removeAccount(target.id) }
                    removeTarget = null
                }) { Text("移除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun ServerTile(
    account: StoredAccount, active: Boolean, busy: Boolean, onOpen: () -> Unit,
    onAction: (ServerAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (active) colors.surfaceContainerHigh else colors.surface)
            .combinedClickable(
                enabled = !busy, role = Role.Button, onClickLabel = if (active) "连接详情" else "切换账号",
                onLongClickLabel = "服务器操作", onLongClick = { expanded = true }, onClick = onOpen,
            )
            .padding(start = 12.dp, end = 4.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(colors.surfaceVariant),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp), colors.onSurfaceVariant)
                account.iconUrl?.let { LoadingArtwork(it, null, Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(8.dp))
            val title = account.alias.ifBlank { account.serverName.orEmpty().ifBlank { account.userName } }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box {
                IconButton(enabled = !busy, onClick = { expanded = true }) {
                    Icon(Icons.Filled.MoreVert, "服务器操作", Modifier.size(19.dp))
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    ServerAction.entries.forEach { action ->
                        if (action == ServerAction.COUNTS || action == ServerAction.PASSWORD || action == ServerAction.REMOVE) {
                            HorizontalDivider()
                        }
                        val tint = if (action == ServerAction.REMOVE) colors.error else colors.onSurface
                        val label = if (action == ServerAction.PRIVACY && account.hiddenFromAggregate) "恢复聚合显示" else action.title
                        DropdownMenuItem(
                            text = { Text(label, color = tint) },
                            leadingIcon = { Icon(action.icon, null, tint = tint) },
                            onClick = { expanded = false; onAction(action) },
                        )
                    }
                }
            }
        }
        Text(account.userName, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodySmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
        Row(Modifier.padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(lastUseLabel(account.lastUsedAt), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant)
            if (account.hiddenFromAggregate) Icon(Icons.Filled.Lock, "已从聚合隐藏", Modifier.size(14.dp))
            if (active) Icon(Icons.Filled.Check, "当前账号", Modifier.size(16.dp))
        }
    }
}

@Composable
private fun ConnectionInfo(repository: EmbyRepository, session: Session, onClose: () -> Unit) {
    var status by remember { mutableStateOf<EmbyRepository.ServerStatus?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(session.serverUrl, session.userId, retry) {
        // long：打开连接详情才检测当前线路，浏览账号列表无需等待网络。
        status = null
        status = repository.refreshServerInfo()
    }
    AlertDialog(
        onDismissRequest = onClose, title = { Text("连接详情") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                InfoRow("服务器", session.serverName ?: "-")
                InfoRow("Emby 版本", session.serverVersion ?: "-")
                InfoRow("服务器 ID", session.serverId ?: "-")
                InfoRow("地址", session.serverUrl)
                InfoRow("账号", session.userName)
                InfoRow("连接状态", when (status?.reachable) {
                    true -> "已连接 · ${status?.latencyMs} ms"
                    false -> "连接失败"
                    null -> "检测中…"
                })
            }
        },
        dismissButton = { TextButton(onClick = { retry++ }, enabled = status != null) { Text("重新检测") } },
        confirmButton = { TextButton(onClick = onClose) { Text("关闭") } },
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
