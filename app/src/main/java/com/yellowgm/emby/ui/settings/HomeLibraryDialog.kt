package com.yellowgm.emby.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.HomeLibraryLayout
import com.yellowgm.emby.data.Session
import com.yellowgm.emby.ui.common.userMessage
import com.yellowgm.emby.ui.common.LoadingIndicator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal fun HomeLibraryDialog(repository: EmbyRepository, session: Session, accountId: String, onDismiss: () -> Unit) {
    var libraries by remember { mutableStateOf<List<EmbyItem>?>(null) }
    var draft by remember { mutableStateOf(HomeLibraryLayout()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(attempt) {
        try {
            val saved = repository.homeLibraryLayout(accountId).first()
            libraries = repository.views(session)
            draft = saved
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.userMessage()
        }
    }
    val available = libraries
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = !saving, dismissOnClickOutside = !saving),
        title = { Text("首页媒体库") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (available == null && error == null) LoadingIndicator(Modifier.fillMaxWidth().height(56.dp))
                if (available?.isEmpty() == true) Text("这个账号下还没有媒体库")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (available == null && error != null) {
                    TextButton(onClick = { error = null; attempt++ }) { Text("重试") }
                }
                if (!available.isNullOrEmpty()) {
                    val ordered = draft.arrange(available)
                    fun move(from: Int, to: Int) {
                        val ids = ordered.map(EmbyItem::id).toMutableList()
                        ids.add(to, ids.removeAt(from))
                        draft = draft.copy(order = ids)
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 330.dp)) {
                        itemsIndexed(ordered, key = { _, library -> library.id }) { index, library ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                val visible = library.id !in draft.hidden
                                Checkbox(
                                    checked = visible, enabled = !saving,
                                    onCheckedChange = { shown ->
                                        draft = draft.copy(hidden = if (shown) draft.hidden - library.id else draft.hidden + library.id)
                                    },
                                    modifier = Modifier.width(44.dp).semantics { contentDescription = "在首页显示 ${library.name}" },
                                )
                                Text(library.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                IconButton(onClick = { move(index, index - 1) }, enabled = !saving && index > 0,
                                    modifier = Modifier.width(40.dp)) {
                                    Icon(Icons.Outlined.KeyboardArrowUp, "上移 ${library.name}")
                                }
                                IconButton(onClick = { move(index, index + 1) }, enabled = !saving && index < ordered.lastIndex,
                                    modifier = Modifier.width(40.dp)) {
                                    Icon(Icons.Outlined.KeyboardArrowDown, "下移 ${library.name}")
                                }
                            }
                        }
                    }
                    TextButton(onClick = { draft = HomeLibraryLayout() }, enabled = !saving) { Text("恢复默认") }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && available != null,
                onClick = {
                    val ids = available.orEmpty().map(EmbyItem::id).toSet()
                    val layout = if (draft == HomeLibraryLayout()) draft else HomeLibraryLayout(
                        order = draft.arrange(available.orEmpty()).map(EmbyItem::id),
                        hidden = draft.hidden.intersect(ids),
                    )
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            repository.saveHomeLibraryLayout(accountId, layout)
                            onDismiss()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.userMessage()
                        } finally {
                            saving = false
                        }
                    }
                },
            ) { Text(if (saving) "正在保存…" else "保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("取消") } },
    )
}
