package com.yellowgm.emby.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.ui.common.ServerIcon
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.ui.accounts.ServerConnectionDialog
import com.yellowgm.emby.data.ServerRoute
import com.yellowgm.emby.data.Session
import com.yellowgm.emby.data.StoredAccount
import com.yellowgm.emby.data.iconImageUrl
import com.yellowgm.emby.ui.common.HillsTopBar
import com.yellowgm.emby.ui.common.HillsToggleRow
import com.yellowgm.emby.ui.common.LoadingIndicator
import com.yellowgm.emby.ui.common.userMessage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun StoredAccount.isActiveFor(session: Session?): Boolean =
    session != null && userId == session.userId && effectiveUrl == session.serverUrl

internal fun StoredAccount.serverAddressLabel(): String {
    val address = serverUrl.toHttpUrlOrNull() ?: return serverUrl
    val defaultPort = if (address.isHttps) 443 else 80
    val path = address.encodedPath.trimEnd('/')
    return buildString {
        append(address.host)
        if (address.port != defaultPort) append(":${address.port}")
        if (path.isNotEmpty()) append(path)
    }
}

internal fun StoredAccount.serverDisplayName(): String {
    alias.takeIf(String::isNotBlank)?.let { return it }
    val serverName = serverName?.takeIf(String::isNotBlank)
    // long：多台 Emby 默认都叫“Emby”，卡片主标题改用地址主机名，避免只能看副标题辨认。
    return if (serverName == null || serverName.equals("Emby", ignoreCase = true)) serverAddressLabel()
    else serverName
}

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
    val startupFallbackAccount by repository.startupFallbackAccount.collectAsStateWithLifecycle()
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
            columns = GridCells.Adaptive(220.dp),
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
                    account = account, iconUrl = account.iconImageUrl(), active = account.isActiveFor(session), busy = busy,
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
        if (busy) LoadingIndicator(Modifier.padding(padding).fillMaxWidth().height(56.dp))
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
        val probeResults = remember(account.id) { mutableStateMapOf<String?, EmbyRepository.RouteProbe>() }
        val pendingProbes = remember(account.id) { mutableStateListOf<String?>() }
        val enabled = !busy && routeAction == null
        fun test(ids: List<String?>) {
            if (pendingProbes.isNotEmpty()) return
            pendingProbes.addAll(ids)
            scope.launch {
                try {
                    // long：分开显示每条线路的结果，测速请求完成后仍保留原本的播放线路。
                    coroutineScope {
                        ids.map { id -> async { probeResults[id] = repository.testRoute(account.id, id) } }.awaitAll()
                    }
                } finally {
                    pendingProbes.removeAll(ids.toSet())
                }
            }
        }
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
                    scope.launch {
                        routeAction = "delete"
                        routeError = null
                        try {
                            repository.removeRoute(account.id, route.id)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            routeError = error.userMessage()
                        } finally {
                            routeAction = null
                        }
                    }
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
                    HillsToggleRow("启动故障转移", account.routeFailoverEnabled, "启动时按顺序连接首条可用线路") {
                        if (enabled) scope.launch { repository.setRouteFailover(account.id, it) }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("线路顺序", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        TextButton(enabled = enabled && pendingProbes.isEmpty(), onClick = { test(listOf(null) + account.routes.map { it.id }) }) {
                            Text("全部测速")
                        }
                    }
                    if (startupFallbackAccount == account.id && account.isActiveFor(session)) {
                        Text("启动时已切换到可用的备用线路", color = MaterialTheme.colorScheme.secondary,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    RouteStatusRow("主线路", account.serverUrl, account.isActiveFor(session) && session?.serverUrl == account.serverUrl,
                        enabled, null in pendingProbes, probeResults[null], { test(listOf(null)) }, { select(null) })
                    Spacer(Modifier.height(8.dp))
                    if (routeError != null) {
                        Text(routeError.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.height(6.dp))
                    }
                    account.routes.forEachIndexed { index, route ->
                        HorizontalDivider(Modifier.padding(vertical = 5.dp))
                        RouteStatusRow("${index + 2}. ${route.name}", route.url,
                            account.isActiveFor(session) && session?.serverUrl == route.url,
                            enabled, route.id in pendingProbes, probeResults[route.id], { test(listOf(route.id)) }, { select(route.id) })
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            if (account.routes.size > 1) {
                                TextButton(enabled = enabled && index > 0, onClick = { scope.launch { repository.moveRoute(account.id, route.id, -1) } }) { Text("上移") }
                                TextButton(enabled = enabled && index < account.routes.lastIndex, onClick = { scope.launch { repository.moveRoute(account.id, route.id, 1) } }) { Text("下移") }
                            }
                            TextButton(enabled = enabled, onClick = { deleteRoute = route }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (routeAction != null) {
                        LoadingIndicator(Modifier.fillMaxWidth().height(56.dp))
                        Text(
                            when (routeAction) {
                                "switch" -> "正在验证并切换线路…"
                                "delete" -> "正在删除线路…"
                                else -> "正在验证并添加线路…"
                            },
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
                TextButton(enabled = enabled, onClick = {
                    if (newRouteUrl.isNotBlank()) {
                        scope.launch {
                            routeAction = "add"
                            try {
                                repository.addRoute(account.id, newRouteName, newRouteUrl)
                                routeError = null
                                newRouteName = ""
                                newRouteUrl = ""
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
private fun RouteStatusRow(
    label: String,
    address: String,
    active: Boolean,
    enabled: Boolean,
    testing: Boolean,
    result: EmbyRepository.RouteProbe?,
    onTest: () -> Unit,
    onSwitch: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(address, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val status = when {
                testing -> "测速中…"
                result?.latencyMs != null -> "${result.latencyMs} ms"
                else -> result?.message
            }
            if (status != null) Text(status, style = MaterialTheme.typography.labelSmall,
                color = if (!testing && result?.message != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
        }
        TextButton(enabled = enabled && !testing, onClick = onTest) { Text("测速") }
        if (active) Text("使用中", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
        else TextButton(enabled = enabled, onClick = onSwitch) { Text("切换") }
    }
}

@Composable
private fun ServerTile(
    account: StoredAccount, iconUrl: String?, active: Boolean, busy: Boolean, onOpen: () -> Unit,
    onAction: (ServerAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().height(88.dp).clip(RoundedCornerShape(14.dp))
            .background(if (active) colors.surfaceContainerHigh else colors.surface)
            .combinedClickable(
                enabled = !busy, role = Role.Button, onClickLabel = if (active) "连接详情" else "切换账号",
                onLongClickLabel = "服务器操作", onLongClick = { expanded = true }, onClick = onOpen,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant),
                contentAlignment = Alignment.Center) {
                ServerIcon(iconUrl, Modifier.fillMaxSize().padding(4.dp))
                if (active) {
                    Icon(Icons.Filled.Check, "当前账号", Modifier.align(Alignment.BottomEnd).size(13.dp)
                        .background(colors.surfaceContainerHigh, CircleShape), colors.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val title = account.serverDisplayName()
                Text(title, style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // long：默认名按地址展示时补账号名，自定义或具名服务器则用地址区分同名连接。
                    val subtitle = if (title == account.serverAddressLabel()) account.displayName
                    else account.serverAddressLabel()
                    Text(subtitle, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(lastUseLabel(account.lastUsedAt), style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant)
                }
            }
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            ServerAction.entries.forEach { action ->
                if (action == ServerAction.COUNTS || action == ServerAction.PASSWORD || action == ServerAction.REMOVE) {
                    HorizontalDivider()
                }
                val tint = if (action == ServerAction.REMOVE) colors.error else colors.onSurface
                val label = if (action == ServerAction.PRIVACY && account.hiddenFromAggregate) "取消私密" else action.title
                DropdownMenuItem(
                    text = { Text(label, color = tint) },
                    leadingIcon = { Icon(action.icon, null, tint = tint) },
                    onClick = { expanded = false; onAction(action) },
                )
            }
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
