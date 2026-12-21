package com.yellowgm.emby.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.List
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yellowgm.emby.ui.common.LoadingArtwork
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.MediaStream
import com.yellowgm.emby.data.versionLabel
import com.yellowgm.emby.ui.common.PosterCard
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val sectionGutter = 16.dp
private val sectionShape = RoundedCornerShape(12.dp)
private val addedAtFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm")

@Composable
internal fun DetailGallerySection(images: List<EmbyRepository.DetailGalleryImage>, onOpen: (Int) -> Unit) {
    DetailShelf("相册") {
        items(images.size) { index ->
            val image = images[index]
            val ink = MaterialTheme.colorScheme.onBackground
            Box(
                Modifier
                    .width(if (image.portrait) 86.dp else 226.dp)
                    .height(127.dp)
                    .clip(sectionShape)
                    .background(ink.copy(alpha = 0.07f))
                    .border(1.dp, ink.copy(alpha = 0.12f), sectionShape)
                    .clickable(role = Role.Button) { onOpen(index) },
            ) {
                LoadingArtwork(
                    model = image.url,
                    contentDescription = "查看相册图片",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
internal fun DetailSimilarSection(items: List<EmbyItem>, repository: EmbyRepository, onOpen: (EmbyItem) -> Unit) {
    DetailShelf("更多类似") {
        items(items, key = { it.id }) { entry ->
            PosterCard(
                item = entry,
                posterUrl = repository.posterUrl(entry, maxHeight = 400),
                width = 112.dp,
                catalog = true,
                onClick = { onOpen(entry) },
            )
        }
    }
}

@Composable
internal fun DetailCollectionsSection(items: List<EmbyItem>, repository: EmbyRepository, onOpen: (EmbyItem) -> Unit) {
    DetailShelf("所属合集") {
        items(items, key = { it.id }) { collection ->
            PosterCard(
                item = collection,
                posterUrl = repository.posterUrl(collection, maxHeight = 400),
                width = 112.dp,
                catalog = true,
                onClick = { onOpen(collection) },
            )
        }
    }
}

@Composable
internal fun DetailStudiosSection(studios: List<String>) {
    DetailShelf("工作室") {
        items(studios, key = { it }) { studio ->
            DetailTag {
                Text(studio, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun DetailLinksSection(links: List<DetailExternalLink>, onOpen: (DetailExternalLink) -> Unit) {
    DetailShelf("外部链接") {
        items(links, key = { it.name to it.url }) { link ->
            DetailTag(modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) { onOpen(link) }) {
                // long：用简短的站点标识加强辨识，按钮语义仍由完整站点名称提供。
                val badge = when (link.name.lowercase(Locale.ROOT)) {
                    "imdb" -> "IMDb" to Color(0xFFE9BA45)
                    "tmdb", "themoviedb" -> "TM" to Color(0xFF77D9BE)
                    "tvdb", "thetvdb" -> "TV" to Color(0xFF94D6AB)
                    "trakt" -> "TR" to Color(0xFFFF9EA8)
                    else -> null
                }
                if (badge != null) {
                    Text(
                        badge.first,
                        modifier = Modifier
                            .clearAndSetSemantics { }
                            .background(badge.second, RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp),
                        color = Color(0xFF172023),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(link.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("↗", Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun DetailMediaSection(item: EmbyItem, target: EmbyItem, sources: List<MediaSource>) {
    val colors = MaterialTheme.colorScheme
    // long：同一条目可能有多个媒体版本，按片源 ID 去重后全部展示，避免把 Hills 中的版本信息压缩成一个选中项。
    val visibleSources = remember(sources) {
        sources.withIndex().distinctBy { indexed ->
            indexed.value.id?.takeIf { it.isNotBlank() } ?: "source-${indexed.index}"
        }.map { it.value }
    }
    if (visibleSources.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        DetailSectionHeading("媒体信息")
        Column(Modifier.fillMaxWidth().padding(horizontal = sectionGutter)) {
            Text(
                listOfNotNull(target.name, target.episodeLabel).joinToString(" "),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onBackground,
            )
        }
        visibleSources.forEachIndexed { sourceIndex, source ->
            val video = source.mediaStreams.firstOrNull { it.type.equals("Video", true) }
            val audio = source.mediaStreams.filter { it.type.equals("Audio", true) }
            val subtitles = source.mediaStreams.filter { it.type.equals("Subtitle", true) }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = sectionGutter),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    source.versionLabel(sourceIndex),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground,
                )
                val summary = listOfNotNull(
                    source.container?.uppercase(Locale.ROOT),
                    source.size?.takeIf { it > 0 }?.let(::mediaFileSizeLabel),
                    source.runTimeTicks?.takeIf { it > 0 }?.let(::playbackPositionLabel),
                    (target.dateCreated ?: item.dateCreated)?.takeIf(String::isNotBlank)?.let { date ->
                        // long：新增时间按手机时区显示，服务器没有给出时区时保留它原有的时间。
                        runCatching { OffsetDateTime.parse(date).atZoneSameInstant(ZoneId.systemDefault()).format(addedAtFormatter) }
                            .getOrElse { date.replace('T', ' ').take(16).replace('-', '/') }
                    },
                ).joinToString(" · ")
                if (summary.isNotBlank()) {
                    Text(summary, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // long：窄屏仍给长字段留出一整张卡的宽度，横滑可以查看当前版本的全部轨道。
                    val cardWidth = ((maxWidth - sectionGutter) * .52f).coerceIn(194.dp, 258.dp)
                    Row(
                        Modifier
                            .horizontalScroll(rememberScrollState())
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MediaTrackCard("视频", video, source, Modifier.width(cardWidth).fillMaxHeight())
                        audio.forEachIndexed { index, stream ->
                            val title = if (audio.size == 1) "音频" else "音频 ${index + 1}"
                            MediaTrackCard(title, stream, source, Modifier.width(cardWidth).fillMaxHeight())
                        }
                        subtitles.forEachIndexed { index, stream ->
                            val title = if (subtitles.size == 1) "字幕" else "字幕 ${index + 1}"
                            MediaTrackCard(title, stream, source, Modifier.width(cardWidth).fillMaxHeight())
                        }
                    }
                }
            }
            if (sourceIndex < visibleSources.lastIndex) {
                androidx.compose.material3.HorizontalDivider(
                    Modifier.padding(horizontal = sectionGutter, vertical = 5.dp),
                    color = colors.onSurface.copy(alpha = 0.10f),
                )
            }
        }
    }
}

@Composable
private fun DetailShelf(title: String, content: LazyListScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        DetailSectionHeading(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = sectionGutter),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
private fun DetailSectionHeading(title: String) {
    Text(
        title,
        Modifier.padding(start = sectionGutter, end = sectionGutter, top = 15.dp),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

@Composable
private fun DetailTag(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val ink = MaterialTheme.colorScheme.onBackground
    Surface(
        modifier = modifier.widthIn(max = 300.dp),
        shape = CircleShape,
        color = ink.copy(alpha = 0.07f),
        contentColor = ink,
        border = BorderStroke(1.dp, ink.copy(alpha = 0.10f)),
    ) {
        Row(
            Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

@Composable
private fun MediaTrackCard(title: String, stream: MediaStream?, source: MediaSource, modifier: Modifier) {
    val fields = remember(stream, source) { mediaStreamFields(stream, source) }
    val colors = MaterialTheme.colorScheme
    val ink = colors.onBackground
    Surface(
        modifier = modifier,
        shape = sectionShape,
        color = ink.copy(alpha = 0.06f),
        contentColor = ink,
        border = BorderStroke(1.dp, ink.copy(alpha = 0.13f)),
    ) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val icon = when (stream?.type) {
                    "Video" -> Icons.Outlined.PlayArrow
                    "Subtitle" -> Icons.Outlined.List
                    else -> Icons.Outlined.Info
                }
                Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp), tint = ink)
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (stream?.isDefault == true) {
                    Row(
                        modifier = Modifier
                            .background(ink.copy(alpha = 0.09f), CircleShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(12.dp))
                        Text("默认", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            fields.forEach { field ->
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = colors.onSurfaceVariant)) { append(field.label); append("  ") }
                        append(field.value.orEmpty())
                    },
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 15.sp),
                )
            }
        }
    }
}
