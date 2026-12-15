package com.yellowgm.emby.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.StoredAccount
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    repository: EmbyRepository,
    onBack: () -> Unit,
    onAddAccount: () -> Unit = {},
) {
    val session by repository.session.collectAsStateWithLifecycle()
    val accounts by repository.accounts.collectAsStateWithLifecycle()
    val autoTranscode by repository.autoTranscode.collectAsStateWithLifecycle()
    val playbackPrefs by repository.playbackPrefs.collectAsStateWithLifecycle()
    var serverStatus by remember { mutableStateOf<EmbyRepository.ServerStatus?>(null) }
    var checking by remember { mutableStateOf(true) }

    LaunchedEffect(session?.serverUrl) {
        if (session == null) return@LaunchedEffect
        checking = true
        serverStatus = runCatching { repository.refreshServerInfo() }.getOrNull()
        checking = false
    }
    val busy by repository.busy.collectAsStateWithLifecycle()
    var removeTarget by remember { mutableStateOf<StoredAccount?>(null) }
    var renameTarget by remember { mutableStateOf<StoredAccount?>(null) }
    var routeTarget by remember { mutableStateOf<StoredAccount?>(null) }
    var newRouteName by remember { mutableStateOf("") }
    var newRouteUrl by remember { mutableStateOf("") }
    var routeError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    BackHandler { onBack() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onBackground)
                    }
                },
                title = { Text("设置", style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text("当前服务器", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                InfoRow("服务器", session?.serverName ?: "-")
                InfoRow("Emby 版本", session?.serverVersion ?: "-")
                InfoRow("服务器 ID", session?.serverId?.let { if (it.length > 16) it.take(16) + "…" else it } ?: "-")
                InfoRow("地址", session?.serverUrl ?: "-")
                InfoRow("账号", session?.userName ?: "-")
                InfoRow(
                    label = "连接状态",
                    value = when {
                        checking -> "检测中…"
                        serverStatus?.reachable == true -> "已连接 · ${serverStatus!!.latencyMs} ms"
                        serverStatus?.reachable == false -> "连接失败"
                        else -> "-"
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        enabled = !checking,
                        onClick = {
                            scope.launch {
                                checking = true
                                serverStatus = runCatching { repository.refreshServerInfo() }.getOrNull()
                                checking = false
                            }
                        },
                    ) {
                        Text("重新检测", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("账号管理", style = MaterialTheme.typography.titleMedium)
                Row {
                    TextButton(onClick = onAddAccount) {
                        Text("+ 添加", style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = { scope.launch { repository.signOut() } }) {
                        Text("退出当前", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                accounts.forEach { account ->
                    AccountRow(
                        account = account,
                        isActive = session != null &&
                            session!!.serverUrl == account.serverUrl &&
                            session!!.userId == account.userId,
                        busy = busy,
                        onSwitch = { scope.launch { repository.switchTo(account.id) } },
                        onRemove = { removeTarget = account },
                        onRename = { renameTarget = account },
                        onRoutes = { routeTarget = account; newRouteName = ""; newRouteUrl = ""; routeError = null; repository.clearAuthError() },
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Text("首页显示", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                var layout by remember { mutableStateOf<EmbyRepository.HomeLayout?>(null) }
                LaunchedEffect(session?.serverUrl, session?.userId) {
                    layout = runCatching { repository.homeLayout() }.getOrNull()
                }
                val current = layout ?: EmbyRepository.HomeLayout()
                fun update(next: EmbyRepository.HomeLayout) {
                    layout = next
                    scope.launch { repository.saveHomeLayout(next) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("继续观看", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = current.showResume,
                        onCheckedChange = { update(current.copy(showResume = it)) },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("接下来看", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = current.showNextUp,
                        onCheckedChange = { update(current.copy(showNextUp = it)) },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("我的媒体库", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = current.showLibraries,
                        onCheckedChange = { update(current.copy(showLibraries = it)) },
                    )
                }
                Text(
                    "布局保存在服务器（DisplayPreferences），换设备也会同步",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(18.dp))
            Text("播放器与手势", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                Text("屏幕方向", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    listOf("跟随视频", "始终横屏", "始终竖屏").forEachIndexed { index, label ->
                        Button(
                            onClick = { scope.launch { repository.updatePlaybackPrefs { it.copy(orientationMode = index) } } },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (playbackPrefs.orientationMode == index) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant,
                            ),
                            shape = RoundedCornerShape(10.dp),
                        ) { Text(label, style = MaterialTheme.typography.labelSmall) }
                    }
                }
                Text("长按倍速", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    listOf(1.5f, 2f, 3f).forEach { factor ->
                        Button(
                            onClick = { scope.launch { repository.updatePlaybackPrefs { it.copy(longPressSpeed = factor) } } },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (playbackPrefs.longPressSpeed == factor) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant,
                            ),
                            shape = RoundedCornerShape(10.dp),
                        ) { Text("${factor}x", style = MaterialTheme.typography.labelSmall) }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("记住上次倍速", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "当前 ${playbackPrefs.lastSpeed}x",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = playbackPrefs.rememberSpeed,
                        onCheckedChange = { enabled ->
                            scope.launch { repository.updatePlaybackPrefs { it.copy(rememberSpeed = enabled) } }
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White),
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Text("流媒体与画质", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                Text("播放策略", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    listOf("自动", "优先直连", "始终转码").forEachIndexed { index, label ->
                        Button(
                            onClick = { scope.launch { repository.updatePlaybackPrefs { it.copy(transcodeMode = index) } } },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (playbackPrefs.transcodeMode == index) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant,
                            ),
                            shape = RoundedCornerShape(10.dp),
                        ) { Text(label, style = MaterialTheme.typography.labelSmall) }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("最大码率", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(
                        text = if (playbackPrefs.maxBitrateMbps == 0) "不限制" else "${playbackPrefs.maxBitrateMbps} Mbps",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(vertical = 6.dp),
                ) {
                    listOf(0, 8, 20, 50, 120, 200).forEach { mbps ->
                        Button(
                            onClick = { scope.launch { repository.updatePlaybackPrefs { it.copy(maxBitrateMbps = mbps) } } },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (playbackPrefs.maxBitrateMbps == mbps) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant,
                            ),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(if (mbps == 0) "不限制" else "$mbps", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Text(
                    "仅影响服务器转码的目标码率，直连原片不受限制",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("画质上限", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    listOf(0, 1080, 720).forEach { height ->
                        Button(
                            onClick = { scope.launch { repository.updatePlaybackPrefs { it.copy(preferredHeight = height) } } },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (playbackPrefs.preferredHeight == height) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant,
                            ),
                            shape = RoundedCornerShape(10.dp),
                        ) { Text(if (height == 0) "原画" else "${height}p", style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text("播放", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("始终转码播放", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "兼容性更好；关闭时优先直连原片",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = autoTranscode,
                        onCheckedChange = { scope.launch { repository.setAutoTranscode(it) } },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White),
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            Text(
                "Emby 1.8.1",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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

    routeTarget?.let { account ->
        AlertDialog(
            onDismissRequest = { routeTarget = null },
            title = { Text("线路管理 · ${account.displayName}") },
            text = {
                Column {
                    Text("主线路", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(account.serverUrl, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        if (account.activeRouteId == null) {
                            Text("使用中", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
                        } else {
                            TextButton(onClick = { scope.launch { repository.selectRoute(account.id, null) } }) {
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
                                Text(route.url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (account.activeRouteId == route.id) {
                                Text("使用中", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
                            } else {
                                TextButton(onClick = { scope.launch { repository.selectRoute(account.id, route.id) } }) {
                                    Text("切换", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            TextButton(onClick = { scope.launch { repository.removeRoute(account.id, route.id) } }) {
                                Text("删", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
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
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newRouteUrl.isNotBlank()) {
                        scope.launch {
                            runCatching { repository.addRoute(account.id, newRouteName, newRouteUrl) }
                                .onSuccess {
                                    routeError = null
                                    newRouteName = ""
                                    newRouteUrl = ""
                                    routeTarget = null
                                }
                                .onFailure { routeError = it.message ?: "线路验证失败" }
                        }
                    }
                    else routeError = "请填写备用地址"
                }) { Text("添加") }
            },
            dismissButton = {
                TextButton(onClick = { routeTarget = null }) { Text("关闭") }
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
private fun AccountRow(
    account: StoredAccount,
    isActive: Boolean,
    busy: Boolean,
    onSwitch: () -> Unit,
    onRemove: () -> Unit,
    onRename: () -> Unit,
    onRoutes: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surface,
            )
            .clickable(enabled = !isActive && !busy, onClick = onSwitch)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = account.userName.take(1).uppercase().ifBlank { "?" },
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = account.displayName,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = listOfNotNull(
                    account.alias.takeIf { it.isNotBlank() }?.let { account.userName },
                    account.serverName,
                    account.serverUrl.replace("http://", "").replace("https://", ""),
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isActive) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = "当前",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "当前",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    Spacer(Modifier.width(4.dp))
                }
                TextButton(onClick = onRename) {
                    Text("备注", style = MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick = onRoutes) {
                    Text("线路", style = MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick = onRemove) {
                    Text("移除", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        content()
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}
