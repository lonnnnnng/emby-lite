package com.yellowgm.emby.ui.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.ui.common.LoadingIndicator
import com.yellowgm.emby.R
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.ServerDiscovery
import com.yellowgm.emby.data.StoredAccount
import com.yellowgm.emby.ui.accounts.ConnectionErrors
import com.yellowgm.emby.ui.accounts.ServerConnectionFields
import com.yellowgm.emby.ui.accounts.serverAddress
import com.yellowgm.emby.ui.accounts.splitServerAddress
import com.yellowgm.emby.ui.accounts.validateServerConnection
import com.yellowgm.emby.ui.common.userMessage
import com.yellowgm.emby.ui.theme.AppTextStyles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(repository: EmbyRepository) {
    val accounts by repository.accounts.collectAsStateWithLifecycle()
    val busy by repository.busy.collectAsStateWithLifecycle()
    val authError by repository.authError.collectAsStateWithLifecycle()
    val accountRecoveryAvailable by repository.accountRecoveryAvailable.collectAsStateWithLifecycle()
    var showForm by remember { mutableStateOf(accounts.isEmpty()) }
    var server by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var fields by remember { mutableStateOf(ConnectionErrors()) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var diagnosis by remember { mutableStateOf<String?>(null) }
    var diagnosing by remember { mutableStateOf(false) }
    var discovered by remember { mutableStateOf<List<ServerDiscovery.DiscoveredServer>>(emptyList()) }
    var discoveryMessage by remember { mutableStateOf<String?>(null) }
    var discovering by remember { mutableStateOf(false) }
    var confirmRecovery by remember { mutableStateOf(false) }
    var routeAccount by remember { mutableStateOf<StoredAccount?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val connecting = busy || submitting

    LaunchedEffect(accounts) { if (accounts.isEmpty()) showForm = true }

    fun clearError() {
        error = null
        diagnosis = null
        repository.clearAuthError()
    }

    fun submit() {
        if (connecting) return
        fields = validateServerConnection(server, port, username, password)
        if (!fields.isEmpty) return
        focus.clearFocus()
        clearError()
        submitting = true
        scope.launch {
            try {
                repository.login(serverAddress(server, port, ""), username, password)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.userMessage()
            } finally {
                submitting = false
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(48.dp))
                Spacer(Modifier.width(10.dp))
                Text("Emby Lite", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(28.dp))
            Text(
                if (showForm) "连接媒体库" else "欢迎回来",
                style = AppTextStyles.loginHeadline,
                color = colors.onBackground,
            )
            Spacer(Modifier.height(8.dp))
            Text(if (showForm) "登录你的 Emby 服务器" else "选择已保存的账号，继续观看", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!showForm && accounts.isNotEmpty()) {
                AccountPicker(accounts, connecting, authError, accountRecoveryAvailable,
                    onRecoverAccounts = { confirmRecovery = true },
                    onPick = { scope.launch { repository.switchTo(it.id) } },
                    onPickRoute = { routeAccount = it },
                    onAddAnother = {
                        clearError()
                        server = ""
                        port = ""
                        username = ""
                        password = ""
                        fields = ConnectionErrors()
                        showForm = true
                    })
                routeAccount?.let { account ->
                    AlertDialog(
                        onDismissRequest = { routeAccount = null },
                        title = { Text("选择线路 · ${account.displayName}") },
                        text = {
                            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                                (listOf(null to "主线路") + account.routes.map { it.id to it.name }).forEach { (id, label) ->
                                    TextButton(enabled = !connecting, onClick = {
                                        routeAccount = null
                                        scope.launch { repository.selectRoute(account.id, id) }
                                    }) { Text(label) }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { routeAccount = null }) { Text("关闭") } },
                    )
                }
            } else {
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.padding(20.dp)) {
                        ServerConnectionFields(
                            server, { server = it; fields = fields.copy(address = null); clearError() },
                            port, { port = it; fields = fields.copy(port = null); clearError() },
                            username, { username = it; fields = fields.copy(username = null); clearError() },
                            password, { password = it; fields = fields.copy(password = null); clearError() },
                            fields, !connecting, ::submit,
                        )
                        val visibleError = error ?: authError
                        if (visibleError != null) {
                            Text(visibleError, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error)
                            if (accountRecoveryAvailable) TextButton(onClick = { confirmRecovery = true }, enabled = !connecting) {
                                Text("清除损坏的本机账号并重新登录")
                            }
                            if (diagnosis != null) {
                                Text(diagnosis.orEmpty(), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else TextButton(enabled = !connecting && !diagnosing, onClick = {
                                val address = runCatching { serverAddress(server, port, "") }.getOrElse {
                                    fields = validateServerConnection(server, port, username, password)
                                    return@TextButton
                                }
                                diagnosing = true
                                scope.launch {
                                    try {
                                        diagnosis = repository.diagnose(address)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        diagnosis = failure.userMessage()
                                    } finally {
                                        diagnosing = false
                                    }
                                }
                            }) { Text(if (diagnosing) "正在诊断…" else "诊断连接") }
                        }
                        Spacer(Modifier.height(24.dp))
                        Button(
                            onClick = ::submit,
                            enabled = !connecting,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        ) {
                            if (connecting) {
                                LoadingIndicator(size = 18.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(if (connecting) "正在连接…" else "登录", style = AppTextStyles.controlLabel)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                TextButton(enabled = !connecting && !discovering, modifier = Modifier.align(Alignment.CenterHorizontally), onClick = {
                    focus.clearFocus()
                    discovering = true
                    discoveryMessage = null
                    scope.launch {
                        try {
                            discovered = repository.discoverServers()
                            if (discovered.isEmpty()) discoveryMessage = "未发现服务器，可手动填写地址连接"
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            discoveryMessage = failure.userMessage()
                        } finally {
                            discovering = false
                        }
                    }
                }) { Text(if (discovering) "正在搜索局域网…" else "搜索局域网服务器") }
                discoveryMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
                discovered.forEach { entry ->
                    TextButton(enabled = !connecting, onClick = {
                        val input = splitServerAddress(entry.address)
                        server = input.address
                        port = input.port
                        fields = fields.copy(address = null, port = null)
                        clearError()
                    }) { Text("${entry.name} · ${entry.address}", style = MaterialTheme.typography.bodyMedium) }
                }
                if (accounts.isNotEmpty()) TextButton(enabled = !connecting,
                    modifier = Modifier.align(Alignment.CenterHorizontally), onClick = {
                        clearError()
                        showForm = false
                    }) { Text("返回账号列表") }
            }
        }
    }

    if (confirmRecovery) {
        AlertDialog(
            onDismissRequest = { confirmRecovery = false },
            title = { Text("清除本机账号？") },
            text = { Text("这只会移除本机保存的账号和登录凭据，服务器数据与播放设置不会改变。清除后需要重新输入账号登录。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRecovery = false
                    scope.launch { repository.recoverLocalAccounts() }
                }) { Text("清除并重新登录") }
            },
            dismissButton = { TextButton(onClick = { confirmRecovery = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun AccountPicker(
    accounts: List<StoredAccount>,
    busy: Boolean,
    authError: String?,
    accountRecoveryAvailable: Boolean,
    onRecoverAccounts: () -> Unit,
    onPick: (StoredAccount) -> Unit,
    onPickRoute: (StoredAccount) -> Unit,
    onAddAnother: () -> Unit,
) {
    Text(
        "选择一个账号登录",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(12.dp))

    if (authError != null) {
        Text(
            text = authError,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(bottom = 8.dp),
            textAlign = TextAlign.Center,
        )
        if (accountRecoveryAvailable) {
            TextButton(onClick = onRecoverAccounts) {
                Text("清除损坏的本机账号并重新登录")
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        accounts.forEach { account ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable(enabled = !busy, onClick = { onPick(account) })
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = account.displayName.take(1).uppercase().ifBlank { "?" },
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
                    LoadingIndicator(size = 16.dp)
                } else if (account.routes.isNotEmpty()) {
                    // long：启动线路全部失败时仍能在账号选择页切换已保存线路。
                    TextButton(onClick = { onPickRoute(account) }) { Text("选线") }
                } else {
                    Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 20.sp)
                }
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    Button(
        onClick = onAddAnother,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(14.dp)),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        enabled = !busy,
    ) {
        Text("+ 添加新服务器 / 账号", style = AppTextStyles.controlLabel)
    }
}
