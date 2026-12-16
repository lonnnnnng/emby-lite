package com.yellowgm.emby.ui.login

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.R
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.StoredAccount
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(repository: EmbyRepository) {
    val accounts by repository.accounts.collectAsStateWithLifecycle()
    val busy by repository.busy.collectAsStateWithLifecycle()
    val authError by repository.authError.collectAsStateWithLifecycle()
    val accountRecoveryAvailable by repository.accountRecoveryAvailable.collectAsStateWithLifecycle()

    // null = show account picker when saved accounts exist; otherwise the manual form.
    var showForm by remember { mutableStateOf(accounts.isEmpty()) }
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var serverFieldError by remember { mutableStateOf<String?>(null) }
    var usernameFieldError by remember { mutableStateOf<String?>(null) }
    var passwordFieldError by remember { mutableStateOf<String?>(null) }
    var showPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var diagnosis by remember { mutableStateOf<String?>(null) }
    var discovered by remember { mutableStateOf<List<com.yellowgm.emby.data.ServerDiscovery.DiscoveredServer>>(emptyList()) }
    var discovering by remember { mutableStateOf(false) }
    var confirmRecovery by remember { mutableStateOf(false) }

    LaunchedEffect(accounts) {
        if (accounts.isEmpty()) showForm = true
    }

    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    val submit: () -> Unit = {
        focus.clearFocus()
        serverFieldError = if (server.isBlank()) "请输入服务器地址" else null
        usernameFieldError = if (username.isBlank()) "请输入用户名" else null
        passwordFieldError = if (password.isBlank()) "请输入密码" else null
        if (serverFieldError != null || usernameFieldError != null || passwordFieldError != null) {
            error = null
        } else if (!busy) {
            error = null
            scope.launch {
                runCatching { repository.login(server, username, password) }
                    .onFailure { error = it.userMessage() }
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedContainerColor = MaterialTheme.colorScheme.surface,
        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
        focusedTextColor = MaterialTheme.colorScheme.onSurface,
        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
                .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.background))),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp)
                .padding(top = 76.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(76.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text("Emby", color = MaterialTheme.colorScheme.onBackground, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "连接你的媒体库，随时开播",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(30.dp))

            if (!showForm && accounts.isNotEmpty()) {
                AccountPicker(
                    accounts = accounts,
                    busy = busy,
                    authError = authError,
                    accountRecoveryAvailable = accountRecoveryAvailable,
                    onRecoverAccounts = { confirmRecovery = true },
                    onPick = { scope.launch { repository.switchTo(it.id) } },
                    onAddAnother = {
                        repository.clearAuthError()
                        server = ""
                        username = ""
                        password = ""
                        showForm = true
                    },
                )
            } else {
                OutlinedTextField(
                    value = server,
                    onValueChange = {
                        server = it
                        serverFieldError = null
                        error = null
                        diagnosis = null
                        repository.clearAuthError()
                    },
                    label = { Text("服务器地址") },
                    placeholder = { Text("192.168.1.100:8096") },
                    singleLine = true,
                    isError = serverFieldError != null,
                    supportingText = { serverFieldError?.let { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions { focus.moveFocus(FocusDirection.Down) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        enabled = !discovering,
                        onClick = {
                            scope.launch {
                                discovering = true
                                discovered = runCatching { repository.discoverServers() }.getOrDefault(emptyList())
                                discovering = false
                            }
                        },
                    ) {
                        Text(if (discovering) "正在搜索…" else "搜索局域网服务器", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (discovered.isNotEmpty()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        discovered.forEach { entry ->
                            TextButton(
                                onClick = {
                                    server = entry.address
                                        .removePrefix("http://")
                                        .removePrefix("https://")
                                    diagnosis = null
                                },
                            ) {
                                Text("${entry.name} · ${entry.address}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it
                        usernameFieldError = null
                        error = null
                        repository.clearAuthError()
                    },
                    label = { Text("用户名") },
                    singleLine = true,
                    isError = usernameFieldError != null,
                    supportingText = { usernameFieldError?.let { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions { focus.moveFocus(FocusDirection.Down) },
                )
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        passwordFieldError = null
                        error = null
                        repository.clearAuthError()
                    },
                    label = { Text("密码") },
                    singleLine = true,
                    isError = passwordFieldError != null,
                    supportingText = { passwordFieldError?.let { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions { submit() },
                    trailingIcon = {
                        TextButton(onClick = { showPassword = !showPassword }) {
                            Text(
                                if (showPassword) "隐藏" else "显示",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )

                val visibleError = error ?: authError
                if (visibleError != null) {
                    Text(
                        text = visibleError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp),
                        textAlign = TextAlign.Center,
                    )
                    if (accountRecoveryAvailable) {
                        TextButton(
                            onClick = { confirmRecovery = true },
                        ) { Text("清除损坏的本机账号并重新登录") }
                    }
                    if (diagnosis != null) {
                        Text(
                            text = diagnosis.orEmpty(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = 6.dp),
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        TextButton(
                            onClick = {
                                scope.launch { diagnosis = repository.diagnose(server) }
                            },
                        ) {
                            Text("诊断连接", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = submit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(14.dp)),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    enabled = !busy,
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(if (busy) "正在连接…" else "登录", fontSize = 16.sp)
                }

                if (accounts.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = {
                        error = null
                        showForm = false
                    }) {
                        Text("返回账号列表", style = MaterialTheme.typography.labelSmall)
                    }
                }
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
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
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
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp)),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        enabled = !busy,
    ) {
        Text("+ 添加新服务器 / 账号", fontSize = 15.sp)
    }
}
