package com.yellowgm.emby.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.ui.theme.AppTextStyles
import kotlin.math.absoluteValue

private val artPalettes = listOf(
    listOf(Color(0xFF4A4E54), Color(0xFF22262B)),
    listOf(Color(0xFF42474D), Color(0xFF1C2228)),
    listOf(Color(0xFF50545A), Color(0xFF252A30)),
    listOf(Color(0xFF3C4248), Color(0xFF1A1F25)),
    listOf(Color(0xFF484B50), Color(0xFF24272D)),
    listOf(Color(0xFF3F444A), Color(0xFF1D2228)),
)

private fun palette(key: String): List<Color> {
    if (key.isEmpty()) return artPalettes[0]
    return artPalettes[(key.hashCode().toLong().absoluteValue % artPalettes.size).toInt()]
}

private fun typeLabel(item: EmbyItem): String? = when {
    item.type == "Series" || item.type == "Season" -> "剧集"
    item.type == "Movie" -> "电影"
    item.type == "Episode" -> item.episodeLabel
    item.type == "Audio" -> "音频"
    item.type == "BoxSet" -> "合集"
    item.isFolder || item.type == "CollectionFolder" || item.type == "Folder" -> "文件夹"
    else -> null
}

/** Fallback artwork: a tinted gradient with the title initials, used when the server has no poster. */
@Composable
fun ArtPlaceholder(item: EmbyItem, modifier: Modifier = Modifier, fontSize: androidx.compose.ui.unit.TextUnit = 26.sp) {
    Box(
        modifier = modifier.background(Brush.linearGradient(palette(item.id))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = item.name.take(1).ifBlank { "E" },
            color = Color.White.copy(alpha = 0.82f),
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun PosterFallback() {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(4.dp)
    Box(Modifier.fillMaxSize().background(colors.surface), contentAlignment = Alignment.Center) {
        Box(Modifier.size(26.dp, 21.dp).border(1.5.dp, colors.onSurfaceVariant, shape),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
    }
}

/** Decode the bitmap at the size it is drawn, not at the source resolution. */
@Composable
private fun rememberSizedImage(url: String, width: Int, height: Int): coil3.request.ImageRequest {
    val context = LocalContext.current
    return androidx.compose.runtime.remember(url, width, height) {
        coil3.request.ImageRequest.Builder(context)
            .data(url)
            .size(width, height)
            .build()
    }
}

@Composable
fun PosterCard(
    item: EmbyItem,
    posterUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 118.dp,
    catalog: Boolean = false,
    showRating: Boolean = false,
    hideUnplayedCount: Boolean = false,
    qualityLabel: String? = null,
) {
    val fraction = progressFraction(item)
    val artShape = RoundedCornerShape(if (catalog) 12.dp else 10.dp)
    Column(
        modifier = modifier
            .width(width)
            // long：海报卡片作为整体可点击时显式暴露按钮角色和目标名称，读屏用户能辨认点击行为。
            .clickable(role = Role.Button, onClickLabel = "打开 ${item.name}", onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.68f)
                .clip(artShape),
        ) {
            LoadingArtwork(
                model = posterUrl?.let { rememberSizedImage(it, 360, 540) },
                contentDescription = item.name,
                modifier = Modifier.fillMaxSize(),
            ) { PosterFallback() }
            if (!catalog) Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0.55f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.55f),
                        ),
                    ),
            )
            if (!catalog) typeLabel(item)?.let { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .padding(8.dp)
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (catalog) {
                val count = item.userData?.unplayedItemCount ?: 0
                val badge = when {
                    count > 0 && !hideUnplayedCount -> count.toString()
                    item.userData?.played == true -> "✓"
                    else -> null
                }
                if (badge != null) {
                    Text(
                        badge,
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                            .clip(CircleShape).background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                } else if (item.type == "Folder" || item.type == "CollectionFolder") {
                    Text(
                        "文件夹",
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                            .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }
            }
            if (showRating) item.communityRating?.takeIf { it > 0 }?.let { rating ->
                Text(
                    "★ %.1f".format(rating),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(Color.Black.copy(alpha = .72f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp),
                    color = if (catalog) Color.White else MaterialTheme.colorScheme.secondary,
                    trackColor = Color.White.copy(alpha = 0.2f),
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = item.name,
            style = AppTextStyles.cardTitle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val subtitle = item.seriesName ?: item.productionYear?.let {
            if (catalog && item.type == "Series" && item.status.equals("Continuing", ignoreCase = true)) "$it–现在" else "$it"
        }
        if (!subtitle.isNullOrBlank() && subtitle != item.name) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (qualityLabel != null) {
            Text(qualityLabel, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun MediaCover(item: EmbyItem, url: String?, modifier: Modifier, alignment: Alignment = Alignment.Center) {
    LoadingArtwork(url, null, modifier, alignment = alignment) {
        ArtPlaceholder(item, Modifier.fillMaxSize())
    }
}

// long：首页和聚合页都先进入详情，续播卡只标进度和季集，避免让人误以为点封面会立即播放。
@Composable
internal fun WatchCard(item: EmbyItem, imageUrl: String?, onOpenDetail: () -> Unit) {
    val progress = progressFraction(item)
    Column(
        Modifier.width(184.dp).clickable(role = Role.Button, onClickLabel = "查看详情") {
            onOpenDetail()
        },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
            MediaCover(item, imageUrl, Modifier.fillMaxSize())
            if (progress != null) {
                Text(
                    "${(progress * 100).toInt()}%",
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.7f), CircleShape)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Color.White, style = MaterialTheme.typography.labelSmall,
                )
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                    color = Color.White, trackColor = Color.Black.copy(alpha = 0.35f),
                )
            }
        }
        Text(
            item.seriesName?.takeIf { it.isNotBlank() } ?: item.name, Modifier.padding(top = 5.dp),
            style = AppTextStyles.cardTitle, color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val subtitle = if (item.seriesName.isNullOrBlank()) {
            remainingLabel(item) ?: item.productionYear?.toString()
        } else {
            listOfNotNull(item.episodeLabel, item.name).joinToString(" · ")
        }
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = AppTextStyles.sectionTitle,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

// long：尚未完成的数据请求统一显示圆形等待动画，避免聚合分段与全屏加载采用相反的进度样式。
@Composable
fun LoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(size),
            color = color,
            strokeWidth = if (size < 24.dp) 2.dp else 3.dp,
        )
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    LoadingIndicator(modifier.fillMaxSize().heightIn(min = 240.dp))
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                style = AppTextStyles.supporting,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(14.dp))
            Button(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = AppTextStyles.supporting,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** long：所有分页列表共用同一页脚，避免圆环、错误重试和“加载更多”在不同页面变成不同样式。 */
@Composable
fun PagingFooter(
    loading: Boolean,
    error: String?,
    loadedCount: Int,
    totalCount: Int,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> LoadingIndicator(size = 24.dp)
            error != null -> Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onRetry) { Text("重试") }
            }
            else -> TextButton(onClick = onLoadMore) {
                Text(if (totalCount > 0) "加载更多 · $loadedCount/$totalCount" else "加载更多")
            }
        }
    }
}
