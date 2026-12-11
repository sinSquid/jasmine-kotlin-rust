package app.jasmine.nativeclient

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
    retry: (DownloadKey) -> Unit,
    delete: suspend (List<DownloadKey>) -> Unit,
    bottomPadding: Dp,
) {
    val entries by produceState(emptyList<DownloadEntry>(), store, account) {
        OfflineStore.changes.collect { value = withContext(Dispatchers.IO) { store.list(account) } }
    }
    // TODO: Restore the shelf import and export entries when file transfers are requested again.
    val books = remember(entries) { entries.groupBy { it.key.album }.values.toList() }
    val scope = rememberCoroutineScope()
    var expandedBooks by remember(account) { mutableStateOf(emptySet<Long>()) }
    var removal by remember(account) { mutableStateOf<OfflineRemoval?>(null) }
    var deleting by remember(account) { mutableStateOf(false) }
    var failed by remember(account) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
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
                                if (removing.entireBook) expandedBooks = expandedBooks - entriesToDelete.first().key.album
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
                ) { Text(if (deleting) "删除中" else "确认删除") }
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
        contentPadding = PaddingValues(start = jasmineGutter, end = jasmineGutter, top = 8.dp, bottom = 12.dp + bottomPadding),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (chapters in books) {
            val book = chapters.first()
            val albumId = book.key.album
            val expanded = albumId in expandedBooks
            val downloaded = chapters.count { it.state == "ready" }
            item(key = "book:$albumId") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = if (expanded) "收起章节" else "展开章节") {
                            expandedBooks = if (expanded) expandedBooks - albumId else expandedBooks + albumId
                        }.semantics { stateDescription = if (expanded) "已展开" else "已折叠" }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        JasmineIcon(JasmineGlyph.Next, Modifier.size(16.dp).rotate(if (expanded) 90f else 0f),
                            color = colors.onSurfaceVariant)
                        BookCover(albumId, gateway, Modifier.size(38.dp, 50.dp), size = IntSize(150, 200))
                        Column(Modifier.weight(1f)) {
                            Text(book.albumTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("已下载 $downloaded / ${chapters.size} 章", color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    ShelfIconButton(JasmineGlyph.BookTrash, "删除漫画 ${book.albumTitle}", canAct) {
                        failed = false
                        removal = OfflineRemoval(chapters, entireBook = true)
                    }
                }
            }
            if (expanded) items(chapters, key = { "chapter:${it.key.album}:${it.key.chapter}" }) { chapter ->
                val stateLabel = when (chapter.state) {
                    "ready" -> "已下载"
                    "failed" -> "下载失败"
                    "account" -> "请切回任务所属账号或线路"
                    "running" -> "下载中"
                    else -> "等待下载"
                }
                Row(Modifier.fillMaxWidth().padding(start = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                        Text(chapter.chapterTitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium)
                        Text(stateLabel, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    }
                    if (chapter.state == "ready") {
                        ShelfIconButton(JasmineGlyph.ReadOffline, "离线阅读 ${chapter.chapterTitle}", canAct) { open(chapter) }
                    } else if (chapter.state in setOf("failed", "account", "queued")) {
                        TextButton(enabled = canAct, onClick = { retry(chapter.key) }) { Text("重试下载") }
                    }
                    ShelfIconButton(JasmineGlyph.Trash, "删除章节 ${chapter.chapterTitle}", canAct) {
                        failed = false
                        removal = OfflineRemoval(listOf(chapter), entireBook = false)
                    }
                }
            }
            item(key = "divider:$albumId") { HorizontalDivider(color = colors.outlineVariant) }
        }
    }
}
