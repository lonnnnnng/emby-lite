package com.yellowgm.emby.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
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
    val endpoint = account?.serverUrl?.toHttpUrlOrNull()
    val origin = endpoint?.resolve("/")?.newBuilder()?.port(if (endpoint.isHttps) 443 else 80)?.build()
    var address by remember { mutableStateOf(origin?.toString()?.trimEnd('/').orEmpty()) }
    var port by remember { mutableStateOf(endpoint?.port?.takeIf { it != origin?.port }?.toString().orEmpty()) }
    var path by remember { mutableStateOf(endpoint?.encodedPath?.trim('/').orEmpty()) }
    var probe by remember { mutableStateOf<EmbyRepository.ServerProbe?>(null) }
    var alias by remember { mutableStateOf(account?.alias.orEmpty()) }
    var username by remember { mutableStateOf(account?.userName.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val adding = account == null
    val credentials = probe != null || !adding

    fun submit() {
        if (busy) return
        if (credentials && username.isBlank()) {
            error = "请输入用户名"
            return
        }
        focus.clearFocus()
        error = null
        busy = true
        scope.launch {
            try {
                val checked = probe ?: repository.probeServer(serverAddress(address, port, path))
                if (adding && probe == null) {
                    probe = checked
                    alias = checked.info.serverName.orEmpty()
                } else {
                    val pass = password.ifEmpty {
                        account?.password?.takeIf { account.serverUrl == checked.url && account.userName == username.trim() }.orEmpty()
                    }
                    repository.saveLogin(checked, username, pass, alias, account?.id)
                    onClose()
                }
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
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(if (!adding) "编辑服务器" else if (credentials) "登录服务器" else "连接服务器") },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (credentials) {
                    OutlinedTextField(alias, { alias = it }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("显示名称") }, singleLine = true)
                }
                if (!credentials || !adding) {
                    OutlinedTextField(address, { address = it; error = null }, Modifier.fillMaxWidth(),
                        enabled = !busy, label = { Text("服务器地址") }, placeholder = { Text("http://192.168.1.100") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(port, { port = it; error = null }, Modifier.weight(0.8f),
                            enabled = !busy, label = { Text("端口") }, placeholder = { Text("8096") },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(path, { path = it; error = null }, Modifier.weight(1.2f),
                            enabled = !busy, label = { Text("路径（可选）") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    }
                }
                if (credentials) {
                    OutlinedTextField(username, { username = it; error = null }, Modifier.fillMaxWidth(),
                        enabled = !busy, label = { Text("用户名") }, singleLine = true)
                    ServerPasswordField(password, { password = it; error = null }, "密码", !busy)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        dismissButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    if (adding && probe != null) {
                        probe = null
                        password = ""
                        error = null
                    } else onClose()
                },
            ) { Text(if (adding && probe != null) "上一步" else "取消") }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = ::submit) {
                Text(if (!adding) "保存" else if (credentials) "登录" else "连接")
            }
        },
    )
}

@Composable
internal fun ServerPasswordField(value: String, onChange: (String) -> Unit, label: String, enabled: Boolean) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), enabled = enabled,
        label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = { TextButton(enabled = enabled, onClick = { visible = !visible }) { Text(if (visible) "隐藏" else "显示") } },
    )
}
