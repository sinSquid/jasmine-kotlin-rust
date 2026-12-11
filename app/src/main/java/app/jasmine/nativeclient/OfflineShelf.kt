package app.jasmine.nativeclient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun OfflineShelf(
    store: OfflineStore,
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
    var removal by remember(account) { mutableStateOf<List<DownloadEntry>>(emptyList()) }
    var deleting by remember(account) { mutableStateOf(false) }
    var failed by remember(account) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val canAct = !busy && !deleting

    if (removal.isNotEmpty()) {
        val removing = removal
        val wholeBook = removing.size > 1 || removing.single().chapterTitle == removing.single().albumTitle
        JasmineDialog(
            title = if (wholeBook) "删除离线漫画？" else "删除离线章节？",
            onDismissRequest = { if (!deleting) removal = emptyList() },
            content = {
                Text(
                    if (wholeBook) "所选漫画的 ${removing.size} 章将从离线书架移除。"
                    else "「${removing.single().chapterTitle}」将从离线书架移除。",
                )
                if (failed) Text("删除失败，请重试。", color = colors.error)
            },
            actions = {
                TextButton(onClick = { removal = emptyList() }, enabled = !deleting) { Text("取消") }
                Button(
                    onClick = {
                        deleting = true
                        failed = false
                        scope.launch {
                            try {
                                delete(removing.map { it.key })
                                removal = emptyList()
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
        contentPadding = PaddingValues(start = jasmineGutter, end = jasmineGutter, top = 12.dp, bottom = 12.dp + bottomPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(books, key = { it.first().key.album }) { chapters ->
            val book = chapters.first()
            val downloaded = chapters.count { it.state == "ready" }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(book.albumTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("已下载 $downloaded / ${chapters.size} 章", color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(enabled = canAct, onClick = { failed = false; removal = chapters }) { Text("删除漫画") }
                }
                for (chapter in chapters) {
                    val stateLabel = when (chapter.state) {
                        "ready" -> "已下载"
                        "failed" -> "下载失败"
                        "account" -> "请切回任务所属账号或线路"
                        "running" -> "下载中"
                        else -> "等待下载"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            if (chapters.size > 1 || chapter.chapterTitle != book.albumTitle) {
                                Text(chapter.chapterTitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(stateLabel, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                        }
                        if (chapter.state == "ready") {
                            TextButton(enabled = canAct, onClick = { open(chapter) }) { Text("离线阅读") }
                        } else if (chapter.state in setOf("failed", "account", "queued")) {
                            TextButton(enabled = canAct, onClick = { retry(chapter.key) }) { Text("重试下载") }
                        }
                        TextButton(enabled = canAct, onClick = { failed = false; removal = listOf(chapter) }) {
                            Text("删除章节")
                        }
                    }
                }
                HorizontalDivider(color = colors.outlineVariant)
            }
        }
    }
}
