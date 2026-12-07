package app.jasmine.nativeclient

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.material3.FilterChip
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun AlbumScreen(
    album: Album,
    gateway: ReaderGateway,
    enabled: Boolean,
    account: AccountSession?,
    onChapter: (ChapterLink) -> Unit,
    onPostingChanged: (Boolean) -> Unit,
    onDownload: (List<ChapterLink>) -> Unit,
    onFavorite: () -> Unit,
    onMove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val featureText = colors.onSurface
    val featureAccent = colors.primary
    var expanded by remember(album.id) { mutableStateOf(false) }
    var canExpand by remember(album.id) { mutableStateOf(false) }
    var comments by rememberSaveable(album.id) { mutableStateOf(false) }
    var chapterPage by rememberSaveable(album.id) { mutableStateOf(1) }
    var commentPage by rememberSaveable(album.id) { mutableStateOf(1) }
    var newestFirst by rememberSaveable(album.id) { mutableStateOf(false) }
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
    val padding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 14.dp)
    val scope = rememberCoroutineScope()
    val overview: LazyListScope.() -> Unit = {
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = colors.surface, contentColor = featureText) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        BookCover(album.id, gateway, Modifier.width(110.dp).height(154.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(album.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            if (album.authors.isNotEmpty()) Text(album.authors.joinToString("、"), color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium)
                            if (album.tags.isNotEmpty()) Text(album.tags.joinToString(" · "), color = featureAccent,
                                style = MaterialTheme.typography.labelMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { album.chapters.firstOrNull()?.let(onChapter) },
                            enabled = enabled && album.chapters.isNotEmpty(), modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = featureAccent, contentColor = colors.onPrimary)) {
                            Text("开始阅读")
                        }
                        OutlinedButton(onClick = { onDownload(album.chapters) }, enabled = enabled && album.chapters.isNotEmpty(),
                            modifier = Modifier.weight(1f), border = BorderStroke(1.dp, colors.outlineVariant),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = featureText)) { Text("下载本书") }
                    }
                    if (account != null && album.favorite != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val actions = ButtonDefaults.textButtonColors(contentColor = featureAccent)
                            TextButton(enabled = enabled, onClick = onFavorite, colors = actions) { Text(if (album.favorite) "取消收藏" else "加入收藏") }
                            if (album.favorite) TextButton(enabled = enabled, onClick = onMove, colors = actions) { Text("移动收藏") }
                        }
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !comments, enabled = !posting, onClick = { comments = false }, label = { Text("章节 ${album.chapters.size}") })
                FilterChip(selected = comments, onClick = { comments = true }, label = { Text("评论") })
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
        LazyColumn(
            state = chapterListState,
            modifier = Modifier.weight(1f),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(5.dp),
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
                Surface(shape = RoundedCornerShape(10.dp), color = colors.surface) {
                    ListItem(
                        modifier = Modifier.clickable(enabled = enabled) { onChapter(chapter) },
                        colors = ListItemDefaults.colors(containerColor = colors.surface),
                        headlineContent = { Text(chapter.title) },
                        trailingContent = {
                            TextButton(enabled = enabled, onClick = { onDownload(listOf(chapter)) }) { Text("下载章节") }
                        },
                    )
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
