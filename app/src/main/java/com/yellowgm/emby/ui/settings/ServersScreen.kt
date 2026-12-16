package com.yellowgm.emby.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.yellowgm.emby.data.EmbyRepository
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
internal fun ServersScreen(repository: EmbyRepository, onAddAccount: () -> Unit) {
    val session by repository.session.collectAsStateWithLifecycle()
    val accounts by repository.accounts.collectAsStateWithLifecycle()
    val busy by repository.busy.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var removeTarget by remember { mutableStateOf<StoredAccount?>(null) }
    var renameTarget by remember { mutableStateOf<StoredAccount?>(null) }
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
                IconButton(onClick = onAddAccount, enabled = !busy) { Icon(Icons.Filled.Add, "连接服务器") }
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
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (accounts.isEmpty()) {
                item { Text("还没有连接的服务器", color = MaterialTheme.colorScheme.onSurfaceVariant) }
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
                    onRename = { renameTarget = account }, onRemove = { removeTarget = account },
                    onRoutes = {
                        routeId = account.id
                        newRouteName = ""
                        newRouteUrl = ""
                        routeError = null
                        routeAction = null
                        repository.clearAuthError()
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

    renameTarget?.let { target ->
        var draft by remember(target.id) { mutableStateOf(target.alias) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("设置备注名") },
            text = {
                Column {
                    Text(
                        "只影响本机列表显示，不会修改服务器上的用户名。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        singleLine = true,
                        label = { Text("备注名") },
                        placeholder = { Text(target.userName) },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { repository.renameAccount(target.id, draft) }
                    renameTarget = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("取消") }
            },
        )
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
                Text("从本机移除「${target.userName} · ${target.serverName ?: target.serverUrl}」？服务器上的数据不受影响。")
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
    onRename: () -> Unit, onRoutes: () -> Unit, onRemove: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surface)
            .clickable(enabled = !busy, role = Role.Button, onClickLabel = if (active) "连接详情" else "切换账号", onClick = onOpen)
            .heightIn(min = 90.dp).padding(start = 12.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                account.serverName?.takeIf { it.isNotBlank() } ?: account.effectiveUrl.substringAfter("://"),
                Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Box {
                IconButton(enabled = !busy, onClick = { expanded = true }) {
                    Icon(Icons.Filled.MoreVert, "账号操作", Modifier.size(19.dp))
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(text = { Text(if (active) "连接详情" else "切换账号") }, onClick = { expanded = false; onOpen() })
                    DropdownMenuItem(text = { Text("设置备注名") }, onClick = { expanded = false; onRename() })
                    DropdownMenuItem(text = { Text("管理线路") }, onClick = { expanded = false; onRoutes() })
                    DropdownMenuItem(text = { Text("移除账号", color = colors.error) }, onClick = { expanded = false; onRemove() })
                }
            }
        }
        Row(
            Modifier.padding(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(account.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
            Text(lastUseLabel(account.lastUsedAt), style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant)
            if (active) Icon(Icons.Filled.Check, "当前", Modifier.size(16.dp))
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
