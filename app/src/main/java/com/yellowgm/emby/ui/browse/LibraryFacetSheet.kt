package com.yellowgm.emby.ui.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.data.LibraryFacet
import com.yellowgm.emby.ui.common.HillsChevron
import com.yellowgm.emby.ui.common.HillsChoiceRow
import com.yellowgm.emby.ui.common.HillsDivider
import com.yellowgm.emby.ui.common.HillsGroup
import com.yellowgm.emby.ui.common.HillsToggleRow
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryFacetSheet(vm: LibraryViewModel, level: LibraryLevel, onDismiss: () -> Unit) {
    val options = remember { mutableStateMapOf<LibraryFacet, List<Pair<String, String>>>() }
    var dimension by remember { mutableStateOf<LibraryFacet?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(dimension, attempt) {
        val facet = dimension ?: return@LaunchedEffect
        error = null
        if (facet in options) return@LaunchedEffect
        try {
            // long：独立读取当前库的分面，单个请求失败时仍可使用其余筛选及媒体列表。
            options[facet] = vm.facetOptions(facet).mapNotNull { item ->
                // long：工作室和类型由 Emby 的稳定 ID 筛选，标签参数则必须使用标签名称。
                val value = if (facet == LibraryFacet.GENRE || facet == LibraryFacet.STUDIO) item.id else item.name
                if (value.isBlank() || item.name.isBlank()) null else value to item.name
            }.distinctBy { it.first }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.userMessage()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        val facet = dimension
        Column(
            Modifier.fillMaxWidth()
                // long：筛选总览在横屏或大字号下可能高于可用区域，允许整页滚动以免底部条件被遮住。
                .then(if (facet == null) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (facet == null) {
                    Text("筛选", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    if (level.hasFilters) TextButton(onClick = vm::clearFilters) { Text("清空筛选") }
                } else {
                    TextButton(onClick = { dimension = null }) { Text("返回筛选") }
                    Text(facet.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    if (level.facets[facet].isNotEmpty()) {
                        TextButton(onClick = { vm.setFacet(facet, emptySet()) }) { Text("清空") }
                    }
                }
            }
            if (facet == null) {
                val watchStates = listOf(null to "全部", "IsResumable" to "继续观看", "IsUnplayed" to "未看", "IsPlayed" to "已看")
                HillsGroup {
                    HillsChoiceRow("播放状态", watchStates.first { it.first == level.filters }.second,
                        watchStates.map { it.second }) { vm.setWatchFilter(watchStates[it].first) }
                    HillsDivider()
                    HillsToggleRow("仅收藏", level.favoriteOnly, onCheckedChange = vm::setFavoriteOnly)
                    LibraryFacet.entries.forEach { entry ->
                        HillsDivider()
                        val chosen = level.facets[entry]
                        val labels = chosen.map { value -> options[entry]?.firstOrNull { it.first == value }?.second }
                        val summary = when {
                            chosen.isEmpty() -> "全部"
                            labels.any { it == null } -> "${chosen.size} 项"
                            else -> labels.filterNotNull().joinToString("、")
                        }
                        Row(
                            Modifier.fillMaxWidth().clickable(role = Role.Button) { dimension = entry }
                                .heightIn(min = 52.dp).padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(entry.title)
                            Text(summary, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            HillsChevron()
                        }
                    }
                }
            } else {
                val selected = level.facets[facet]
                val values = options[facet]
                when {
                    values != null -> if (values.isEmpty()) {
                        Text("当前媒体库没有可选${facet.title}", Modifier.padding(vertical = 20.dp))
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                            items(values, key = { it.first }) { (value, label) ->
                                val checked = value in selected
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .toggleable(checked, role = Role.Checkbox) { enabled ->
                                            vm.setFacet(facet, if (enabled) selected + value else selected - value)
                                        },
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked, onCheckedChange = null)
                                    Text(label)
                                }
                            }
                        }
                    }
                    error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(error.orEmpty(), Modifier.weight(1f))
                        TextButton(onClick = { attempt++ }) { Text("重试") }
                    }
                    else -> Text("正在读取${facet.title}…", Modifier.padding(vertical = 20.dp))
                }
            }
        }
    }
}
