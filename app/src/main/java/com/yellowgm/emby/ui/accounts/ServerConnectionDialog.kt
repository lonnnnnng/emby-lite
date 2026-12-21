package com.yellowgm.emby.ui.accounts

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yellowgm.emby.ui.common.LoadingIndicator
import com.yellowgm.emby.data.EmbyApi
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.StoredAccount
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun serverAddress(address: String, port: String, path: String): String {
    val cleaned = address.trim()
    require(cleaned.isNotEmpty()) { "请输入服务器地址" }
    require("://" !in cleaned || cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true)) {
        "请输入 HTTP 或 HTTPS 地址"
    }
    val endpoint = EmbyApi.normalizeBase(cleaned).toHttpUrlOrNull()
    require(endpoint != null && endpoint.username.isEmpty() && endpoint.password.isEmpty() &&
        endpoint.query == null && endpoint.fragment == null) { "服务器地址无效，请填写主机名或 IP" }
    val builder = endpoint.newBuilder()
    if (port.isNotBlank()) {
        val number = port.trim().toIntOrNull()
        require(number != null && number in 1..65535) { "端口须为 1–65535" }
        builder.port(number)
    }
    if (path.isNotBlank()) {
        val prefix = path.trim()
        require('?' !in prefix && '#' !in prefix && "://" !in prefix) { "请输入有效的服务器路径" }
        // long：独立路径栏覆盖地址中的路径，粘贴完整 URL 时也可留空直接连接。
        builder.encodedPath("/" + prefix.trim('/'))
    }
    return builder.build().toString().trimEnd('/')
}

@Composable
internal fun ServerConnectionDialog(repository: EmbyRepository, account: StoredAccount? = null, onClose: () -> Unit) {
    val initial = remember(account?.id) { splitServerAddress(account?.serverUrl.orEmpty()) }
    var address by remember(account?.id) { mutableStateOf(initial.address) }
    var port by remember(account?.id) { mutableStateOf(initial.port) }
    var alias by remember(account?.id) { mutableStateOf(account?.alias.orEmpty()) }
    var username by remember(account?.id) { mutableStateOf(account?.userName.orEmpty()) }
    // long：编辑直接使用已保存的凭据，用户可显式查看或清空，避免空输入被悄悄替换回旧密码。
    var password by remember(account?.id) { mutableStateOf(account?.password.orEmpty()) }
    var fields by remember { mutableStateOf(ConnectionErrors()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    fun submit() {
        if (busy) return
        fields = validateServerConnection(address, port, username, password, requirePassword = false)
        if (!fields.isEmpty) return
        focus.clearFocus()
        error = null
        busy = true
        scope.launch {
            try {
                val probe = repository.probeServer(serverAddress(address, port, ""))
                repository.saveLogin(probe, username, password, alias.takeIf { account != null }, account?.id)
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

    Dialog(onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 16.dp).imePadding(),
            shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.heightIn(max = 720.dp).padding(24.dp)) {
                Text(if (account == null) "添加服务器" else "编辑服务器", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(20.dp))
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ServerConnectionFields(
                        address, { address = it; fields = fields.copy(address = null); error = null },
                        port, { port = it; fields = fields.copy(port = null); error = null },
                        username, { username = it; fields = fields.copy(username = null); error = null },
                        password, { password = it; fields = fields.copy(password = null); error = null },
                        fields, !busy, ::submit,
                    )
                    if (account != null) ConnectionTextField(alias, { alias = it }, "显示名称（可选）", !busy)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                }
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, androidx.compose.ui.Alignment.End)) {
                    TextButton(onClick = onClose, enabled = !busy) { Text("取消") }
                    Button(onClick = ::submit, enabled = !busy, shape = RoundedCornerShape(12.dp)) {
                        if (busy) {
                            LoadingIndicator(size = 16.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (busy) "正在连接…" else if (account == null) "连接" else "保存")
                    }
                }
            }
        }
    }
}
