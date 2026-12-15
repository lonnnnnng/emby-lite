package com.yellowgm.emby.ui.aggregate

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.ui.common.EmptyState
import com.yellowgm.emby.ui.common.ErrorState
import com.yellowgm.emby.ui.common.LoadingState
import com.yellowgm.emby.ui.common.PosterCard
import com.yellowgm.emby.ui.common.SectionHeader
import com.yellowgm.emby.ui.common.WatchCard
import com.yellowgm.emby.ui.common.userMessage

/**
 * Cross-server view: merges continue-watching, recent additions and favorites from
 * every saved account into one feed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AggregateScreen(
    repository: EmbyRepository,
    onBack: () -> Unit,
    onOpenItem: (accountId: String, item: EmbyItem) -> Unit,
) {
    val accounts by repository.accounts.collectAsStateWithLifecycle()
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var resume by remember { mutableStateOf<List<EmbyRepository.AggregatedItem>>(emptyList()) }
    var recent by remember { mutableStateOf<List<EmbyRepository.AggregatedItem>>(emptyList()) }
    var favorites by remember { mutableStateOf<List<EmbyRepository.AggregatedItem>>(emptyList()) }
    var reloadKey by remember { mutableStateOf(0) }

    // long：账号数量不变时也可能换了服务器或线路，聚合结果和图片必须随来源一起更新。
    LaunchedEffect(reloadKey, accounts) {
        loading = true
        error = null
        runCatching {
            Triple(
                repository.aggregateResume(),
                repository.aggregateRecent(),
                repository.aggregateFavorites(),
            )
        }.onSuccess { (r, rec, fav) ->
            resume = r
            recent = rec
            favorites = fav
            loading = false
        }.onFailure {
            error = it.userMessage()
            loading = false
        }
    }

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
                title = {
                    Column {
                        Text("聚合视界", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${accounts.size} 个账号 · 跨服务器汇总",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                loading -> LoadingState(label = "正在汇总各服务器…")
                error != null -> ErrorState(error!!, onRetry = { reloadKey++ })
                resume.isEmpty() && recent.isEmpty() && favorites.isEmpty() -> EmptyState(
                    "还没有可汇总的内容。先在多个服务器上播放或收藏一些内容。",
                )
                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        // long: 底部胶囊覆盖在聚合流之上，预留滚动尾部空间供最后一张卡完整操作。
                        .padding(bottom = 112.dp),
                ) {
                    if (resume.isNotEmpty()) {
                        SectionHeader(title = "继续观看 · 全部服务器")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(resume, key = { it.accountId + it.item.id }) { entry ->
                                Column(modifier = Modifier.width(184.dp)) {
                                    WatchCard(
                                        item = entry.item,
                                        imageUrl = repository.previewImageUrl(entry.item, accountId = entry.accountId),
                                        onOpenDetail = { onOpenItem(entry.accountId, entry.item) },
                                    )
                                    ServerBadge(entry.serverName)
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                    }

                    if (favorites.isNotEmpty()) {
                        SectionHeader(title = "收藏 · 全部服务器")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(favorites, key = { it.accountId + it.item.id }) { entry ->
                                Column {
                                    PosterCard(
                                        item = entry.item,
                                        posterUrl = repository.posterUrl(entry.item, accountId = entry.accountId),
                                        onClick = { onOpenItem(entry.accountId, entry.item) },
                                    )
                                    ServerBadge(entry.serverName)
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                    }

                    if (recent.isNotEmpty()) {
                        SectionHeader(title = "最近添加 · 全部服务器")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(recent, key = { it.accountId + it.item.id }) { entry ->
                                Column {
                                    PosterCard(
                                        item = entry.item,
                                        posterUrl = repository.posterUrl(entry.item, accountId = entry.accountId),
                                        onClick = { onOpenItem(entry.accountId, entry.item) },
                                    )
                                    ServerBadge(entry.serverName)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerBadge(name: String) {
    Text(
        text = name,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .padding(top = 4.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
