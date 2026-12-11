package app.jasmine.nativeclient

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.fillMaxHeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private class ChapterOpening(val targetId: Long, val open: suspend () -> Unit)

@Composable
internal fun AlbumScreen(
    album: Album,
    gateway: ReaderGateway,
    enabled: Boolean,
    account: AccountSession?,
    onResume: (suspend () -> Unit)?,
    onChapter: suspend (ChapterLink) -> Unit,
    onPostingChanged: (Boolean) -> Unit,
    onDownload: (List<ChapterLink>) -> Unit,
    onFavorite: () -> Unit,
    onMove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember(album.id) { mutableStateOf(false) }
    var canExpand by remember(album.id) { mutableStateOf(false) }
    var comments by rememberSaveable(album.id) { mutableStateOf(false) }
    var chapterPage by rememberSaveable(album.id) { mutableStateOf(1) }
    var commentPage by rememberSaveable(album.id) { mutableStateOf(1) }
    var newestFirst by rememberSaveable(album.id) { mutableStateOf(false) }
    var selectedIds by rememberSaveable(album.id) { mutableStateOf(longArrayOf()) }
    val selectedIdSet = remember(selectedIds) { selectedIds.toSet() }
    val selectedChapters = remember(album.chapters, selectedIdSet) { album.chapters.filter { it.id in selectedIdSet } }
    val firstChapter = album.chapters.firstOrNull()
    val chapterPageSize = 30
    var commentPageSize by rememberSaveable(album.id) { mutableStateOf(10) }
    var commentPageCount by rememberSaveable(album.id) { mutableStateOf(1) }
    var posting by remember(album.id) { mutableStateOf(false) }
    val tabsIndex = if (album.description.isBlank()) 1 else 2
    val totalPages = pageCountFor(album.chapters.size, chapterPageSize)
    val page = chapterPage.coerceIn(1, totalPages)
    val start = (page - 1) * chapterPageSize
    val end = minOf(album.chapters.size, start + chapterPageSize)
    val chapters = if (newestFirst) album.chapters.asReversed().subList(start, end) else album.chapters.subList(start, end)
    val chapterListState = rememberLazyListState()
    val padding = PaddingValues(start = jasmineGutter, end = jasmineGutter, top = 8.dp, bottom = 14.dp)
    val scope = rememberCoroutineScope()
    var pendingChapter by remember(album.id) { mutableStateOf<ChapterOpening?>(null) }
    var retryChapter by remember(album.id) { mutableStateOf<ChapterOpening?>(null) }
    var chapterJob by remember(album.id) { mutableStateOf<Job?>(null) }

    fun requestChapter(request: ChapterOpening) {
        if (!enabled || pendingChapter?.targetId == request.targetId) return
        chapterJob?.cancel()
        pendingChapter = request
        retryChapter = null
        chapterJob = scope.launch {
            try {
                request.open()
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                if (pendingChapter === request) retryChapter = request
            } finally {
                if (pendingChapter === request) pendingChapter = null
            }
        }
    }

    fun openChapter(chapter: ChapterLink) =
        requestChapter(ChapterOpening(chapter.id) { onChapter(chapter) })

    val overview: LazyListScope.() -> Unit = {
        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                    BookCover(album.id, gateway, Modifier.width(104.dp).height(146.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Text(
                                album.title, Modifier.weight(1f),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            val favorite = album.favorite
                            if (account != null && favorite != null) {
                                IconButton(
                                    onClick = onFavorite,
                                    enabled = enabled,
                                    modifier = Modifier.semantics {
                                        contentDescription = if (favorite) "取消收藏" else "加入收藏"
                                    },
                                ) {
                                    JasmineIcon(
                                        if (favorite) JasmineGlyph.FavoriteFilled else JasmineGlyph.Favorite,
                                        color = when {
                                            !enabled -> colors.onSurface.copy(alpha = 0.38f)
                                            favorite -> colors.primary
                                            else -> colors.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        }
                        if (album.authors.isNotEmpty()) Text(album.authors.joinToString("、"), color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                        if (album.tags.isNotEmpty()) Text(album.tags.joinToString(" · "), color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (account != null && album.favorite == true) {
                            TextButton(enabled = enabled, onClick = onMove) { Text("移动收藏") }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { firstChapter?.let(::openChapter) },
                        enabled = enabled && firstChapter != null && pendingChapter?.targetId != firstChapter.id,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer,
                        ),
                    ) {
                        Text("从零开始")
                    }
                    Button(
                        onClick = { onResume?.let { requestChapter(ChapterOpening(0L, it)) } },
                        enabled = enabled && onResume != null && pendingChapter?.targetId != 0L,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("继续阅读")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        onClick = { onDownload(album.chapters) },
                        enabled = enabled && album.chapters.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                    ) { Text("下载本书") }
                    TextButton(
                        onClick = { onDownload(selectedChapters) },
                        enabled = enabled && selectedChapters.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (selectedChapters.isEmpty()) "批量下载" else "批量下载 (${selectedChapters.size})")
                    }
                }
            }
        }
        if (album.description.isNotBlank()) item {
            Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("简介", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(album.description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!expanded) canExpand = it.hasVisualOverflow })
                if (canExpand || expanded) {
                    TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起" else "展开简介") }
                }
            }
        }
        item(key = "detail-tabs") {
            Column {
                Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JasmineTab("章节 ${album.chapters.size}", !comments, onClick = { comments = false }, enabled = !posting)
                    JasmineTab("评论", comments, onClick = {
                        chapterJob?.cancel()
                        pendingChapter = null
                        comments = true
                    })
                }
                HorizontalDivider(color = colors.outlineVariant)
            }
        }
    }
    if (comments) {
        Discussion(
            gateway, album.id, account,
            page = commentPage, pageSize = commentPageSize, totalPages = commentPageCount,
            onPage = { commentPage = it },
            onPageInfo = { size, total -> commentPageSize = size; commentPageCount = total },
            onPostingChanged = { posting = it; onPostingChanged(it) },
            tabsIndex = tabsIndex, overview = overview,
        )
        return
    }
    Column(Modifier.fillMaxHeight()) {
        BoxWithConstraints(Modifier.weight(1f)) {
            LazyColumn(
                state = chapterListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                overview()
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        if (chapters.isNotEmpty()) {
                            val first = if (newestFirst) album.chapters.size - start else start + 1
                            val last = if (newestFirst) album.chapters.size - end + 1 else end
                            Text("第 $first–$last 话", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                        } else Text("暂无章节", color = colors.onSurfaceVariant)
                        TextButton(onClick = {
                            newestFirst = !newestFirst
                            chapterPage = 1
                            scope.launch { chapterListState.scrollToItem(0) }
                        }, enabled = chapters.isNotEmpty()) { Text(if (newestFirst) "倒序" else "正序") }
                    }
                }
                items(chapters) { chapter ->
                    Column {
                        ListItem(
                            modifier = Modifier.clickable(
                                enabled = enabled && pendingChapter?.targetId != chapter.id,
                            ) { openChapter(chapter) },
                            colors = ListItemDefaults.colors(containerColor = colors.background),
                            headlineContent = { Text(chapter.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            leadingContent = {
                                Checkbox(
                                    checked = chapter.id in selectedIdSet,
                                    enabled = enabled,
                                    onCheckedChange = { checked ->
                                        selectedIds = if (checked) selectedIds + chapter.id
                                            else selectedIds.filterNot { it == chapter.id }.toLongArray()
                                    },
                                    modifier = Modifier.semantics { contentDescription = "选择 ${chapter.title}" },
                                )
                            },
                            trailingContent = {
                                IconButton(
                                    enabled = enabled,
                                    onClick = { onDownload(listOf(chapter)) },
                                    modifier = Modifier.semantics { contentDescription = "下载章节" },
                                ) {
                                    JasmineIcon(
                                        JasmineGlyph.Download,
                                        color = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f),
                                    )
                                }
                            },
                        )
                        HorizontalDivider(color = colors.outlineVariant)
                    }
                }
            }
            val retry = retryChapter
            if (pendingChapter != null || retry != null) {
                val layout = chapterListState.layoutInfo
                val chapterHeader = layout.visibleItemsInfo.firstOrNull { it.index == tabsIndex + 1 }
                val headerBottom = chapterHeader?.let { it.offset + it.size - layout.viewportStartOffset } ?: 0
                val top = with(LocalDensity.current) { headerBottom.coerceAtLeast(0).toDp() }
                    .coerceAtMost((maxHeight - 48.dp).coerceAtLeast(0.dp))
                Box(Modifier.matchParentSize().padding(top = top), contentAlignment = Alignment.Center) {
                    if (pendingChapter != null) JasmineRetryLoading()
                    else if (retry != null) JasmineRetryButton("章节", enabled = enabled) { requestChapter(retry) }
                }
            }
        }
        DetailPagination(page, totalPages, enabled = enabled, onPage = {
            chapterPage = it
            if (chapterListState.firstVisibleItemIndex > tabsIndex) {
                scope.launch { chapterListState.scrollToItem(tabsIndex) }
            }
        })
    }
}
