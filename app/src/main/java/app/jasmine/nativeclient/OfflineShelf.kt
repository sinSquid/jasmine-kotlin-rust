package app.jasmine.nativeclient

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class OfflineRemoval(val entries: List<DownloadEntry>, val entireBook: Boolean)

@Composable
internal fun OfflineShelf(
    store: OfflineStore,
    gateway: ReaderGateway,
    account: Long,
    busy: Boolean,
    open: (DownloadEntry) -> Unit,
    openDetails: (Long) -> Unit,
    retry: (DownloadKey) -> Unit,
    delete: suspend (List<DownloadKey>) -> Unit,
    bottomPadding: Dp,
    openingChapter: DownloadKey? = null,
) {
    val entries by produceState(emptyList<DownloadEntry>(), store, account) {
        OfflineStore.changes.collect { value = withContext(Dispatchers.IO) { store.list(account) } }
    }
    // TODO: Restore the shelf import and export entries when file transfers are requested again.
    val books = remember(entries) { entries.groupBy { it.key.album }.values.toList() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var expandedBooks by rememberSaveable(account) { mutableStateOf(longArrayOf()) }
    val viewConfiguration = LocalViewConfiguration.current
    val coverViewConfiguration = remember(viewConfiguration) {
        object : ViewConfiguration by viewConfiguration {
            // Keep the narrow cover's hit area out of the surrounding gaps.
            override val minimumTouchTargetSize = DpSize.Zero
        }
    }
    var removal by remember(account) { mutableStateOf<OfflineRemoval?>(null) }
    var deleting by remember(account) { mutableStateOf(false) }
    var failed by remember(account) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val iconColors = LocalActionIconColors.current
    val canAct = !busy && !deleting

    removal?.let { removing ->
        val entriesToDelete = removing.entries
        val title = if (removing.entireBook) entriesToDelete.first().albumTitle else entriesToDelete.single().chapterTitle
        JasmineDialog(
            title = if (removing.entireBook) "删除离线漫画？" else "删除离线章节？",
            onDismissRequest = { removal = null },
            dismissEnabled = !deleting,
            content = {
                Text(if (removing.entireBook) "删除「$title」的全部 ${entriesToDelete.size} 个离线章节。"
                    else "「$title」将从离线书架移除。")
                if (failed) Text("删除失败，请重试。", color = colors.error)
            },
            actions = { dismiss ->
                TextButton(onClick = dismiss, enabled = !deleting) { Text("取消") }
                Button(
                    onClick = {
                        deleting = true
                        failed = false
                        scope.launch {
                            try {
                                delete(entriesToDelete.map { it.key })
                                if (removing.entireBook) {
                                    expandedBooks = expandedBooks.filterNot { it == entriesToDelete.first().key.album }.toLongArray()
                                }
                                removal = null
                            } catch (canceled: CancellationException) {
                                throw canceled
                            } catch (_: Exception) {
                                failed = true
                            } finally {
                                deleting = false
                            }
                        }
                    },
                    enabled = !deleting,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                ) { JasmineActionLabel("确认删除", deleting, "正在删除离线章节") }
            },
        )
    }

    if (entries.isEmpty()) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = jasmineGutter, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            JasmineIcon(JasmineGlyph.Library, color = colors.primary)
            Text("暂无离线书籍", style = MaterialTheme.typography.titleMedium)
            Text("可以从作品详情下载。", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = jasmineGutter, end = jasmineGutter, top = 8.dp, bottom = 12.dp + bottomPadding),
        verticalArrangement = Arrangement.Top,
    ) {
        for (chapters in books) {
            val book = chapters.first()
            val albumId = book.key.album
            val expanded = albumId in expandedBooks
            val downloaded = chapters.count { it.state == "ready" }
            item(key = "book:$albumId") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        JasmineIcon(JasmineGlyph.Next, Modifier.size(16.dp).rotate(if (expanded) 90f else 0f),
                            color = colors.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        CompositionLocalProvider(LocalViewConfiguration provides coverViewConfiguration) {
                            Box(Modifier.size(CoverFormat.Small.width, CoverFormat.Small.height)
                                .clickable(enabled = canAct, role = Role.Button) { openDetails(albumId) }
                                .semantics { contentDescription = "查看 ${book.albumTitle} 详情" }) {
                                BookCover(albumId, gateway, Modifier.matchParentSize(), format = CoverFormat.Small, size = IntSize(160, 204))
                            }
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(
                            Modifier.weight(1f).heightIn(min = 50.dp)
                                .clickable(role = Role.Button, onClickLabel = if (expanded) "收起章节" else "展开章节") {
                                    expandedBooks = if (expanded) expandedBooks.filterNot { it == albumId }.toLongArray()
                                    else expandedBooks + albumId
                                }.semantics { stateDescription = if (expanded) "已展开" else "已折叠" },
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(book.albumTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("已下载 $downloaded / ${chapters.size} 章", color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    ShelfIconButton(JasmineGlyph.BookTrash, "删除漫画 ${book.albumTitle}", canAct, iconColors.delete) {
                        failed = false
                        removal = OfflineRemoval(chapters, entireBook = true)
                    }
                }
            }
            if (expanded) items(chapters, key = { "chapter:${it.key.album}:${it.key.chapter}" }) { chapter ->
                val (icon, description) = when (chapter.state) {
                    "ready" -> JasmineGlyph.Check to "已下载"
                    "failed" -> JasmineGlyph.Warning to "下载失败"
                    "account" -> JasmineGlyph.Lock to "账号或线路不匹配"
                    "running" -> JasmineGlyph.Download to "下载中"
                    else -> JasmineGlyph.Clock to "等待下载"
                }
                Row(Modifier.fillMaxWidth().padding(start = 24.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(18.dp, 20.dp).semantics {
                        contentDescription = if (chapter.state == "running" && chapter.total > 0)
                            "已下载 ${chapter.downloadedPages} / ${chapter.total} 页" else description
                    }, contentAlignment = Alignment.TopCenter) {
                        JasmineIcon(icon, Modifier.size(18.dp), color = when (chapter.state) {
                            "ready" -> iconColors.read
                            "failed" -> androidx.compose.ui.graphics.Color(0xFFBE672D)
                            else -> colors.onSurfaceVariant
                        })
                        if (chapter.state == "running" && chapter.total > 0) LinearProgressIndicator(
                            progress = { (chapter.downloadedPages.toFloat() / chapter.total).coerceIn(0f, 1f) },
                            modifier = Modifier.align(Alignment.BottomCenter).width(18.dp).height(2.dp),
                            drawStopIndicator = {},
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(chapter.chapterTitle, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium)
                    if (chapter.state == "ready") {
                        if (openingChapter == chapter.key && loadingHasWaited(150)) {
                            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                JasmineLoadingLine("正在准备离线阅读", delayMillis = 0)
                            }
                        } else {
                            ShelfIconButton(JasmineGlyph.Play, "离线阅读 ${chapter.chapterTitle}", canAct, iconColors.read) { open(chapter) }
                        }
                    } else if (chapter.state == "failed") {
                        ShelfIconButton(JasmineGlyph.Refresh, "重试下载 ${chapter.chapterTitle}", canAct, iconColors.download) { retry(chapter.key) }
                    } else if (chapter.state == "account") {
                        ShelfIconButton(JasmineGlyph.Play, "恢复下载 ${chapter.chapterTitle}", canAct) { retry(chapter.key) }
                    } else {
                        Spacer(Modifier.width(48.dp))
                    }
                    ShelfIconButton(JasmineGlyph.Trash, "删除章节 ${chapter.chapterTitle}", canAct, iconColors.delete) {
                        failed = false
                        removal = OfflineRemoval(listOf(chapter), entireBook = false)
                    }
                }
                HorizontalDivider(Modifier.padding(start = 24.dp), color = colors.outlineVariant.copy(alpha = 0.45f))
            }
            item(key = "divider:$albumId") { HorizontalDivider(color = colors.outlineVariant) }
        }
    }
}
