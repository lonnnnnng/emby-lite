package com.yellowgm.emby.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.PersonInfo
import com.yellowgm.emby.ui.common.LoadingArtwork
import java.util.Locale

private val PlaybackInfoSurface = Color(0xFF191C22)
private val PlaybackInfoPrimary = Color(0xFFF4F5F7)
private val PlaybackInfoSecondary = Color(0xFFB6BBC4)
private val PlaybackInfoAccent = Color(0xFFFFC857)

internal fun playbackInfoTitle(item: EmbyItem): String =
    if (item.type == "Episode") item.seriesName?.takeIf(String::isNotBlank) ?: item.name else item.name

internal fun playbackInfoEpisodeLabel(item: EmbyItem): String? {
    if (item.type != "Episode") return null
    val season = item.parentIndexNumber ?: return item.name
    val number = item.indexNumber ?: return item.name
    return "S$season:E$number · ${item.name}"
}

internal fun playbackInfoDate(item: EmbyItem): String? =
    item.premiereDate?.substringBefore('T')?.takeIf(String::isNotBlank)?.replace('-', '/')

internal fun playbackInfoActors(item: EmbyItem): List<PersonInfo> {
    val distinctPeople = item.people.distinctBy { it.id to it.name }
    val cast = distinctPeople.filter { it.type.equals("Actor", ignoreCase = true) }
    return cast.ifEmpty { distinctPeople }
}

@Composable
internal fun PlaybackItemInfoDialog(item: EmbyItem, repository: EmbyRepository, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val dialogWidth = (maxWidth - 32.dp).coerceAtMost(520.dp)
            Surface(
                modifier = Modifier.width(dialogWidth).heightIn(max = maxHeight - 40.dp),
                shape = RoundedCornerShape(14.dp),
                color = PlaybackInfoSurface,
                tonalElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .width(104.dp)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(7.dp)),
                        ) {
                            LoadingArtwork(
                                model = repository.previewImageUrl(item, maxHeight = 300),
                                contentDescription = playbackInfoTitle(item),
                                modifier = Modifier.matchParentSize(),
                                contentScale = ContentScale.Crop,
                            ) {
                                Box(
                                    Modifier.matchParentSize().background(Color(0xFF30343C)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(playbackInfoTitle(item).take(1), color = PlaybackInfoSecondary)
                                }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = playbackInfoTitle(item),
                                color = PlaybackInfoPrimary,
                                fontSize = 16.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            playbackInfoEpisodeLabel(item)?.let { label ->
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    label,
                                    color = PlaybackInfoSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "关闭", tint = PlaybackInfoSecondary)
                        }
                    }

                    val date = playbackInfoDate(item)
                    if (item.communityRating != null || date != null) {
                        Row(
                            modifier = Modifier.padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            item.communityRating?.let { rating ->
                                Icon(
                                    Icons.Filled.Star,
                                    contentDescription = null,
                                    tint = PlaybackInfoAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(String.format(Locale.US, "%.1f", rating), color = PlaybackInfoSecondary, fontSize = 11.sp)
                            }
                            date?.let { Text(it, color = PlaybackInfoSecondary, fontSize = 11.sp) }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = item.overview?.takeIf(String::isNotBlank) ?: "暂无剧情简介",
                        color = PlaybackInfoPrimary,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )

                    val actors = playbackInfoActors(item)
                    Spacer(Modifier.height(14.dp))
                    Text("演职人员", color = PlaybackInfoPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    if (actors.isEmpty()) {
                        Text("暂无演职人员信息", color = PlaybackInfoSecondary, fontSize = 12.sp)
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            actors.take(24).forEach { person ->
                                Column(
                                    modifier = Modifier.width(66.dp),
                                    horizontalAlignment = Alignment.Start,
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(0.76f)
                                            .clip(RoundedCornerShape(7.dp)),
                                    ) {
                                        val avatar = person.id?.let {
                                            repository.personImageUrl(it, person.primaryImageTag, maxHeight = 220, maxWidth = 150)
                                        }
                                        LoadingArtwork(
                                            model = avatar,
                                            contentDescription = person.name,
                                            modifier = Modifier.matchParentSize(),
                                            contentScale = ContentScale.Crop,
                                        ) {
                                            Box(
                                                Modifier.matchParentSize().background(Color(0xFF30343C)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(person.name?.take(1) ?: "?", color = PlaybackInfoSecondary)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        person.name.orEmpty(),
                                        color = PlaybackInfoPrimary,
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    person.role?.takeIf(String::isNotBlank)?.let { role ->
                                        Text(
                                            role,
                                            color = PlaybackInfoSecondary,
                                            fontSize = 10.sp,
                                            lineHeight = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
