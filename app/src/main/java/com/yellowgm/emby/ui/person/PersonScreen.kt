package com.yellowgm.emby.ui.person

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.BitmapImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.UserItemData
import com.yellowgm.emby.ui.common.ArtworkPageBackground
import com.yellowgm.emby.ui.common.EmptyState
import com.yellowgm.emby.ui.common.ErrorState
import com.yellowgm.emby.ui.common.LoadingArtwork
import com.yellowgm.emby.ui.common.LoadingState
import com.yellowgm.emby.ui.common.PosterCard
import com.yellowgm.emby.ui.common.artworkBackdrop
import com.yellowgm.emby.ui.common.sampleArtworkTone
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.random.Random

private enum class PersonWorkSort(val label: String) {
    TITLE_ASC("标题 ↑"),
    TITLE_DESC("标题 ↓"),
    YEAR_DESC("年份 ↓"),
    YEAR_ASC("年份 ↑"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonScreen(
    repository: EmbyRepository,
    personId: String,
    personName: String,
    primaryImageTag: String? = null,
    onBack: () -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
) {
    var person by remember(personId) { mutableStateOf<EmbyItem?>(null) }
    var works by remember(personId) { mutableStateOf<List<PersonWorkSection>>(emptyList()) }
    var personLoading by remember(personId) { mutableStateOf(true) }
    var worksLoading by remember(personId) { mutableStateOf(true) }
    var personError by remember(personId) { mutableStateOf<String?>(null) }
    var worksError by remember(personId) { mutableStateOf<String?>(null) }
    var retry by remember(personId) { mutableIntStateOf(0) }
    var selectedSection by remember(personId) { mutableStateOf<String?>(null) }
    var favoriteBusy by remember(personId) { mutableStateOf(false) }
    var profileBitmap by remember(personId) { mutableStateOf<Bitmap?>(null) }
    var artworkTone by remember(personId) { mutableStateOf<Color?>(null) }
    val session by repository.session.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val sections = works
    val links = remember(person?.externalUrls, person?.providerIds) {
        person?.let { personExternalLinks(it.externalUrls, it.providerIds) }.orEmpty()
    }
    val portraitUrl = repository.personImageUrl(
        personId,
        person?.primaryImageTag ?: primaryImageTag,
        maxHeight = 400,
        maxWidth = 300,
        quality = 90,
    )
    val portraitRequest = remember(context, portraitUrl) {
        portraitUrl?.let {
            // long：背景取色需要读取头像像素，固定软解码和目标尺寸避免硬件位图进入软件画布。
            ImageRequest.Builder(context).data(it).size(300, 400).allowHardware(false).build()
        }
    }
    val backdrop = artworkBackdrop(artworkTone)

    LaunchedEffect(personId, session?.token, retry) {
        personLoading = true
        personError = null
        try {
            person = repository.personDetails(personId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            personError = failure.userMessage()
        } finally {
            personLoading = false
        }
    }
    LaunchedEffect(personId, session?.token, retry) {
        worksLoading = true
        worksError = null
        try {
            val result = repository.personItems(personId)
            works = personWorkSections(
                movies = result.movies.items,
                series = result.series.items,
                episodes = result.episodes.items,
            )
            worksError = listOfNotNull(
                result.movies.failure?.let { "电影：${it.userMessage()}" },
                result.series.failure?.let { "剧：${it.userMessage()}" },
                result.episodes.failure?.let { "集：${it.userMessage()}" },
            ).takeIf { it.isNotEmpty() }?.joinToString("；")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            worksError = failure.userMessage()
        } finally {
            worksLoading = false
        }
    }
    LaunchedEffect(portraitUrl) {
        profileBitmap = null
        artworkTone = null
    }
    LaunchedEffect(profileBitmap) {
        val bitmap = profileBitmap ?: return@LaunchedEffect
        artworkTone = withContext(Dispatchers.Default) { sampleArtworkTone(bitmap) }
    }

    BackHandler(enabled = selectedSection != null) { selectedSection = null }

    var moreExpanded by remember(personId, selectedSection) { mutableStateOf(false) }
    var sort by remember(selectedSection) { mutableStateOf(PersonWorkSort.TITLE_ASC) }
    var sortExpanded by remember(selectedSection) { mutableStateOf(false) }
    var filtersExpanded by remember(selectedSection) { mutableStateOf(false) }
    var compactGrid by remember(selectedSection) { mutableStateOf(false) }
    var favoritesOnly by remember(selectedSection) { mutableStateOf(false) }
    var unplayedOnly by remember(selectedSection) { mutableStateOf(false) }
    var shuffleGeneration by remember(selectedSection) { mutableIntStateOf(0) }

    val selectedWorks = remember(sections, selectedSection) {
        if (selectedSection == "全部作品") sections.flatMap { it.items }
        else sections.firstOrNull { it.title == selectedSection }?.items.orEmpty()
    }
    val filteredWorks = remember(selectedWorks, favoritesOnly, unplayedOnly) {
        selectedWorks.filter { item ->
            (!favoritesOnly || item.userData?.isFavorite == true) &&
                (!unplayedOnly || item.userData?.played != true)
        }
    }
    val sortedWorks = remember(filteredWorks, sort, shuffleGeneration) {
        val sorted = when (sort) {
            PersonWorkSort.TITLE_ASC -> filteredWorks.sortedBy { it.name.lowercase(Locale.ROOT) }
            PersonWorkSort.TITLE_DESC -> filteredWorks.sortedByDescending { it.name.lowercase(Locale.ROOT) }
            PersonWorkSort.YEAR_DESC -> filteredWorks.sortedWith(
                compareByDescending<EmbyItem> { it.productionYear ?: 0 }.thenBy { it.name.lowercase(Locale.ROOT) },
            )
            PersonWorkSort.YEAR_ASC -> filteredWorks.sortedWith(
                compareBy<EmbyItem> { it.productionYear ?: Int.MAX_VALUE }.thenBy { it.name.lowercase(Locale.ROOT) },
            )
        }
        if (shuffleGeneration == 0) sorted else sorted.shuffled(Random(shuffleGeneration))
    }

    fun toggleFavorite() {
        val current = person ?: return
        if (favoriteBusy) return
        val oldData = current.userData ?: UserItemData()
        val target = !oldData.isFavorite
        favoriteBusy = true
        person = current.copy(userData = oldData.copy(isFavorite = target))
        scope.launch {
            try {
                repository.setFavorite(personId, target)
                snackbar.showSnackbar(if (target) "已收藏人物" else "已取消收藏")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // long：收藏请求失败时回滚人物自身的状态，避免资料页和服务器收藏列表不一致。
                person = person?.copy(userData = oldData)
                snackbar.showSnackbar("收藏操作失败：${failure.userMessage()}")
            } finally {
                favoriteBusy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(backdrop.brush)) {
        ArtworkPageBackground(portraitUrl)
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = {
                        selectedSection?.let {
                            Text(personName.ifBlank { "人物作品" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { if (selectedSection != null) selectedSection = null else onBack() }) {
                            Icon(Icons.Filled.ArrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onBackground)
                        }
                    },
                    actions = {
                        if (selectedSection == null) {
                            IconButton(onClick = ::toggleFavorite, enabled = person != null && !favoriteBusy) {
                                Box(
                                    Modifier.size(38.dp).clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = .72f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        if (person?.userData?.isFavorite == true) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                        contentDescription = if (person?.userData?.isFavorite == true) "取消收藏" else "收藏人物",
                                        tint = if (person?.userData?.isFavorite == true) Color(0xFFEF4444)
                                        else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            Box {
                                IconButton(onClick = { moreExpanded = true }) {
                                    Box(
                                        Modifier.size(38.dp).clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surface.copy(alpha = .72f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Filled.MoreVert, contentDescription = "更多", tint = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                                DropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                                    DropdownMenuItem(
                                        text = { Text("查看全部作品") },
                                        enabled = sections.isNotEmpty(),
                                        onClick = { moreExpanded = false; selectedSection = "全部作品" },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("复制人物名称") },
                                        onClick = {
                                            moreExpanded = false
                                            clipboard.setText(AnnotatedString(personName))
                                            scope.launch { snackbar.showSnackbar("已复制人物名称") }
                                        },
                                    )
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            },
        ) { padding ->
            if (selectedSection == null) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "person-profile") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            Row(verticalAlignment = Alignment.Top) {
                                Box(
                                    Modifier.width(86.dp).height(128.dp).clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                ) {
                                    LoadingArtwork(
                                        model = portraitRequest,
                                        contentDescription = personName,
                                        modifier = Modifier.fillMaxSize(),
                                        onSuccess = { profileBitmap = (it.result.image as? BitmapImage)?.bitmap },
                                    ) {
                                        Text(
                                            personName.take(1),
                                            modifier = Modifier.align(Alignment.Center),
                                            style = MaterialTheme.typography.headlineMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f).padding(top = 8.dp)) {
                                    Text(
                                        person?.name?.takeIf(String::isNotBlank) ?: personName,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    person?.let { personBirthLine(it) }?.let { birth ->
                                        Text(
                                            birth,
                                            modifier = Modifier.padding(top = 6.dp),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (personLoading && person == null) {
                                        Text("正在读取人物资料…", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            person?.overview?.takeIf(String::isNotBlank)?.let { overview ->
                                Text(
                                    overview,
                                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            if (personError != null) {
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "人物资料加载失败 · $personError",
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    TextButton(onClick = { retry++ }) { Text("重试") }
                                }
                            }
                        }
                    }
                    sections.forEach { section ->
                        item(key = "section-${section.title}") {
                            PersonWorkSectionRow(
                                section = section,
                                repository = repository,
                                onOpenSection = { selectedSection = section.title },
                                onOpenDetail = onOpenDetail,
                            )
                        }
                    }
                    if (worksLoading && sections.isEmpty()) {
                        item(key = "person-works-loading") { LoadingState(Modifier.fillMaxWidth().height(112.dp)) }
                    } else if (sections.isEmpty() && worksError != null) {
                        item(key = "person-works-error") {
                            ErrorState(worksError!!, onRetry = { retry++ }, modifier = Modifier.fillMaxWidth())
                        }
                    } else if (!worksLoading && sections.isEmpty()) {
                        item(key = "person-works-empty") { EmptyState("暂无相关作品", Modifier.fillMaxWidth().height(100.dp)) }
                    }
                    if (!worksLoading && sections.isNotEmpty() && worksError != null) {
                        item(key = "person-works-partial-error") {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "部分作品类型加载失败：$worksError",
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(onClick = { retry++ }) { Text("重试") }
                            }
                        }
                    }
                    if (links.isNotEmpty()) {
                        item(key = "person-links") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "外部链接",
                                    Modifier.padding(horizontal = 16.dp),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    links.forEach { link ->
                                        FilterChip(
                                            selected = false,
                                            onClick = { uriHandler.openUri(link.url) },
                                            label = { Text(link.name) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                PersonWorksGrid(
                    items = sortedWorks,
                    repository = repository,
                    sort = sort,
                    sortExpanded = sortExpanded,
                    onToggleSort = { sortExpanded = !sortExpanded },
                    onSortSelected = { sort = it; sortExpanded = false },
                    filtersExpanded = filtersExpanded,
                    onToggleFilters = { filtersExpanded = !filtersExpanded },
                    favoritesOnly = favoritesOnly,
                    onFavoritesOnlyChange = { favoritesOnly = it },
                    unplayedOnly = unplayedOnly,
                    onUnplayedOnlyChange = { unplayedOnly = it },
                    compactGrid = compactGrid,
                    onToggleGrid = { compactGrid = !compactGrid },
                    onShuffle = { shuffleGeneration++ },
                    onOpenDetail = onOpenDetail,
                    modifier = Modifier.fillMaxSize().padding(padding),
                )
            }
        }
    }
}

@Composable
private fun PersonWorkSectionRow(
    section: PersonWorkSection,
    repository: EmbyRepository,
    onOpenSection: () -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpenSection).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                section.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(" ›", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(section.items.take(12), key = { "${section.title}-${it.id}" }) { item ->
                PosterCard(
                    item = item,
                    posterUrl = repository.posterUrl(item),
                    onClick = { onOpenDetail(item) },
                    width = 116.dp,
                    catalog = true,
                )
            }
        }
    }
}

@Composable
private fun PersonWorksGrid(
    items: List<EmbyItem>,
    repository: EmbyRepository,
    sort: PersonWorkSort,
    sortExpanded: Boolean,
    onToggleSort: () -> Unit,
    onSortSelected: (PersonWorkSort) -> Unit,
    filtersExpanded: Boolean,
    onToggleFilters: () -> Unit,
    favoritesOnly: Boolean,
    onFavoritesOnlyChange: (Boolean) -> Unit,
    unplayedOnly: Boolean,
    onUnplayedOnlyChange: (Boolean) -> Unit,
    compactGrid: Boolean,
    onToggleGrid: () -> Unit,
    onShuffle: () -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (compactGrid) 110.dp else 150.dp),
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    TextButton(onClick = onToggleSort, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        PersonToolbarGlyph("sort", "排序")
                        Text(" ${sort.label}", style = MaterialTheme.typography.labelMedium)
                    }
                    DropdownMenu(expanded = sortExpanded, onDismissRequest = { onSortSelected(sort) }) {
                        PersonWorkSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                onClick = { onSortSelected(option) },
                            )
                        }
                    }
                }
                Box {
                    IconButton(onClick = onToggleGrid, modifier = Modifier.size(36.dp)) {
                        PersonToolbarGlyph("grid", if (compactGrid) "放大海报" else "缩小海报")
                    }
                }
                Box {
                    IconButton(onClick = onToggleFilters, modifier = Modifier.size(36.dp)) {
                        PersonToolbarGlyph("filter", "筛选作品")
                    }
                    DropdownMenu(expanded = filtersExpanded, onDismissRequest = onToggleFilters) {
                        DropdownMenuItem(
                            text = { Text("仅收藏") },
                            leadingIcon = { Checkbox(checked = favoritesOnly, onCheckedChange = onFavoritesOnlyChange) },
                            onClick = { onFavoritesOnlyChange(!favoritesOnly) },
                        )
                        DropdownMenuItem(
                            text = { Text("未观看") },
                            leadingIcon = { Checkbox(checked = unplayedOnly, onCheckedChange = onUnplayedOnlyChange) },
                            onClick = { onUnplayedOnlyChange(!unplayedOnly) },
                        )
                    }
                }
                IconButton(onClick = onShuffle, modifier = Modifier.size(36.dp)) {
                    PersonToolbarGlyph("shuffle", "随机排序")
                }
                Text(
                    "${items.size} 项目",
                    Modifier.padding(start = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (items.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState("没有符合条件的作品", Modifier.fillMaxWidth().height(160.dp))
            }
        } else {
            items(items, key = { it.id }) { item ->
                PosterCard(
                    item = item,
                    posterUrl = repository.posterUrl(item),
                    onClick = { onOpenDetail(item) },
                    width = if (compactGrid) 110.dp else 150.dp,
                    catalog = true,
                )
            }
        }
    }
}

@Composable
private fun PersonToolbarGlyph(kind: String, label: String) {
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(19.dp).semantics { contentDescription = label }) {
        val unit = size.minDimension / 20f
        val strokeWidth = 1.7f * unit
        val line = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun path(block: Path.() -> Unit) = Path().apply(block)
        when (kind) {
            "sort" -> {
                drawPath(path {
                    moveTo(5f * unit, 15f * unit); lineTo(5f * unit, 4f * unit)
                    moveTo(2.5f * unit, 7f * unit); lineTo(5f * unit, 4f * unit); lineTo(7.5f * unit, 7f * unit)
                    moveTo(15f * unit, 4f * unit); lineTo(15f * unit, 16f * unit)
                    moveTo(12.5f * unit, 13f * unit); lineTo(15f * unit, 16f * unit); lineTo(17.5f * unit, 13f * unit)
                }, color, style = line)
            }
            "grid" -> {
                listOf(Offset(2f, 2f), Offset(11f, 2f), Offset(2f, 11f), Offset(11f, 11f)).forEach { point ->
                    drawRect(
                        color = color,
                        topLeft = Offset(point.x * unit, point.y * unit),
                        size = Size(7f * unit, 7f * unit),
                        style = line,
                    )
                }
            }
            "filter" -> drawPath(path {
                moveTo(2f * unit, 3f * unit); lineTo(18f * unit, 3f * unit)
                lineTo(11.5f * unit, 10f * unit); lineTo(11.5f * unit, 17f * unit)
                lineTo(8.5f * unit, 15f * unit); lineTo(8.5f * unit, 10f * unit); close()
            }, color, style = line)
            "shuffle" -> drawPath(path {
                moveTo(2f * unit, 5f * unit); lineTo(6f * unit, 5f * unit); lineTo(14f * unit, 15f * unit)
                lineTo(18f * unit, 15f * unit)
                moveTo(14.5f * unit, 12f * unit); lineTo(18f * unit, 15f * unit); lineTo(14.5f * unit, 18f * unit)
                moveTo(2f * unit, 15f * unit); lineTo(6f * unit, 15f * unit); lineTo(14f * unit, 5f * unit)
                lineTo(18f * unit, 5f * unit)
                moveTo(14.5f * unit, 2f * unit); lineTo(18f * unit, 5f * unit); lineTo(14.5f * unit, 8f * unit)
            }, color, style = line)
        }
    }
}
