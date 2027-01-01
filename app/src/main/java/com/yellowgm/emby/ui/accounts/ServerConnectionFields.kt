package com.yellowgm.emby.ui.accounts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.data.EmbyApi
import com.yellowgm.emby.ui.theme.AppTextStyles
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class ConnectionErrors(
    val address: String? = null,
    val port: String? = null,
    val username: String? = null,
    val password: String? = null,
) {
    val isEmpty: Boolean get() = address == null && port == null && username == null && password == null
}

internal fun validateServerConnection(
    address: String, port: String, username: String, password: String, requirePassword: Boolean = true,
): ConnectionErrors = ConnectionErrors(
    address = runCatching { serverAddress(address, "", "") }.exceptionOrNull()?.message,
    port = if (port.isNotBlank() && port.trim().toIntOrNull()?.let { it in 1..65535 } != true) {
        "端口须为 1–65535"
    } else null,
    username = if (username.isBlank()) "请输入账号" else null,
    password = if (requirePassword && password.isBlank()) "请输入密码" else null,
)

// long：提示逻辑复用正式地址解析，自动推断出的本机 HTTP 也会明确显示风险。
internal fun usesUnencryptedHttp(address: String, port: String): Boolean =
    runCatching { serverAddress(address, port, "").startsWith("http://", ignoreCase = true) }.getOrDefault(false)

internal data class ServerAddressInput(val address: String, val port: String)

internal fun splitServerAddress(value: String): ServerAddressInput {
    val endpoint = EmbyApi.normalizeBase(value).toHttpUrlOrNull() ?: return ServerAddressInput(value, "")
    val defaultPort = if (endpoint.isHttps) 443 else 80
    // long：拆开端口时保留协议和代理路径，编辑旧账号或选择发现结果不会丢失 HTTPS 与子目录。
    return ServerAddressInput(
        endpoint.newBuilder().port(defaultPort).build().toString().trimEnd('/'),
        endpoint.port.takeIf { it != defaultPort }?.toString().orEmpty(),
    )
}

@Composable
internal fun ServerConnectionFields(
    address: String,
    onAddressChange: (String) -> Unit,
    port: String,
    onPortChange: (String) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    errors: ConnectionErrors,
    enabled: Boolean,
    onSubmit: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ConnectionTextField(address, onAddressChange, "IP / 域名", enabled = enabled,
            placeholder = "192.168.1.100 或 https://emby.example.com", error = errors.address,
            keyboardType = KeyboardType.Uri)
        ConnectionTextField(port, onPortChange, "端口", enabled = enabled,
            placeholder = "自动", error = errors.port, keyboardType = KeyboardType.Number)
        ConnectionTextField(username, onUsernameChange, "账号", enabled = enabled, error = errors.username)
        ServerPasswordField(password, onPasswordChange, "密码", enabled, errors.password, onSubmit)
        Text("支持完整 URL 与代理路径，端口留空时使用地址中的端口或协议默认值。",
            style = AppTextStyles.supporting, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (usesUnencryptedHttp(address, port)) {
            // long：HTTP 会明文传输登录信息和访问令牌，连接表单在提交前提醒用户检查网络可信度。
            Text(
                "HTTP 不会加密账号密码和访问令牌。仅在可信局域网使用，公网服务器请启用 HTTPS。",
                style = AppTextStyles.supporting,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
internal fun ConnectionTextField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    placeholder: String? = null,
    error: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(label) }, placeholder = placeholder?.let { { Text(it, maxLines = 1) } },
        isError = error != null, supportingText = error?.let { { Text(it, style = AppTextStyles.supporting) } },
        shape = RoundedCornerShape(12.dp), textStyle = MaterialTheme.typography.bodyLarge,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }, onDone = { onDone() }),
        visualTransformation = visualTransformation, trailingIcon = trailingIcon,
    )
}

@Composable
internal fun ServerPasswordField(
    value: String, onChange: (String) -> Unit, label: String, enabled: Boolean,
    error: String? = null, onSubmit: (() -> Unit)? = null,
) {
    // long：密码仅在当前表单内显式查看，退出表单后恢复掩码，不将显隐状态写入持久存储。
    var visible by remember { mutableStateOf(false) }
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    ConnectionTextField(value, onChange, label, enabled, error = error,
        keyboardType = KeyboardType.Password, imeAction = if (onSubmit == null) ImeAction.Next else ImeAction.Done,
        onDone = { onSubmit?.invoke() },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }, enabled = enabled,
                modifier = Modifier.semantics { contentDescription = if (visible) "隐藏密码" else "显示密码" }) {
                Canvas(Modifier.size(22.dp)) {
                    val eye = Path().apply {
                        moveTo(size.width * .06f, center.y)
                        quadraticTo(center.x, -size.height * .06f, size.width * .94f, center.y)
                        quadraticTo(center.x, size.height * 1.06f, size.width * .06f, center.y)
                        close()
                    }
                    drawPath(eye, tint, style = Stroke(1.5.dp.toPx()))
                    drawCircle(tint, size.width * .13f, style = Stroke(1.5.dp.toPx()))
                    if (visible) drawLine(tint, Offset(size.width * .12f, size.height * .12f),
                        Offset(size.width * .88f, size.height * .88f), 1.5.dp.toPx(), StrokeCap.Round)
                }
            }
        },
    )
}
