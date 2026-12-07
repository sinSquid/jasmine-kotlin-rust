package app.jasmine.nativeclient

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun OfflineShelf(
    store: OfflineStore,
    account: Long,
    busy: Boolean,
    transfer: OfflineTransfer,
    gateway: ReaderGateway,
    open: (DownloadEntry) -> Unit,
    retry: (DownloadKey) -> Unit,
) {
    val entries by produceState(emptyList<DownloadEntry>(), store, account) {
        OfflineStore.changes.collect { value = withContext(Dispatchers.IO) { store.list(account) } }
    }
    var exporting by remember { mutableStateOf<DownloadEntry?>(null) }
    var target by remember { mutableStateOf<Pair<DownloadEntry?, ExportFormat>?>(null) }
    var transferBusy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun perform(action: suspend () -> Unit) {
        if (transferBusy) return
        transferBusy = true
        status = "处理中…"
        scope.launch {
            try { action(); status = "操作完成" }
            catch (canceled: CancellationException) { throw canceled }
            catch (_: Exception) { status = "文件操作失败，请检查格式和存储空间。" }
            finally { transferBusy = false }
        }
    }
    val importZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform { transfer.importZip(uri, account) }
    }
    val importFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) perform { transfer.importFolder(uri, account) }
    }
    val exportFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val entry = target?.first
        target = null
        if (uri != null && entry != null) perform { transfer.export(entry, ExportFormat.Original, uri) }
    }
    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val request = target
        target = null
        if (uri != null && request != null) perform {
            if (request.second == ExportFormat.Xlsx) transfer.exportFavorites(gateway, uri)
            else request.first?.let { transfer.export(it, request.second, uri) }
        }
    }
    exporting?.let { entry ->
        JasmineDialog(onDismissRequest = { exporting = null }, title = "选择导出格式",
            scrollable = true, content = {
                Column {
                    ExportFormat.entries.filter { it != ExportFormat.Xlsx }.forEach { format ->
                        TextButton(onClick = {
                            target = entry to format
                            exporting = null
                            if (format == ExportFormat.Original) exportFolder.launch(null)
                            else exportFile.launch("${safeFileName(entry.chapterTitle)}.${format.suffix}")
                        }) { Text(format.label) }
                    }
                }
            }, actions = { TextButton(onClick = { exporting = null }) { Text("取消") } })
    }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = jasmineGutter - 8.dp)) {
        TextButton(enabled = !transferBusy, onClick = {
            importZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "application/vnd.comicbook+zip"))
        }) { Text("导入 ZIP/CBZ") }
        TextButton(enabled = !transferBusy, onClick = { importFolder.launch(null) }) { Text("导入图片目录") }
        if (account > 0) TextButton(enabled = !transferBusy, onClick = {
            target = null to ExportFormat.Xlsx
            exportFile.launch("收藏.xlsx")
        }) { Text("导出收藏") }
    }
    if (status.isNotEmpty()) Text(status, Modifier.padding(horizontal = 20.dp), color = colors.primary)
    if (entries.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            JasmineIcon(JasmineGlyph.Library, color = colors.primary)
            Text("暂无离线书籍", style = MaterialTheme.typography.titleMedium)
            Text("可以从作品详情下载，或导入本地文件。", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(entries, key = { it.key.workName }) { entry ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(10.dp), color = colors.surfaceContainerLow) {
                            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                JasmineIcon(JasmineGlyph.Book, color = colors.primary)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(entry.albumTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (entry.chapterTitle != entry.albumTitle) Text(entry.chapterTitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    val stateLabel = when (entry.state) {
                            "ready" -> "已下载"
                            "failed" -> "下载失败"
                            "account" -> "请切回任务所属账号或线路"
                            "running" -> "下载中"
                            else -> "等待下载"
                    }
                    val pages = if (entry.total > 0) " ${entry.done}/${entry.total} 页" else ""
                    if (entry.state == "running" && entry.total > 0) {
                        LinearProgressIndicator(progress = { (entry.done.toFloat() / entry.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stateLabel + pages, color = if (entry.state == "ready") colors.primary else colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        if (entry.state == "ready") {
                            TextButton(enabled = !busy, onClick = { open(entry) }) { Text("离线阅读") }
                            TextButton(enabled = !transferBusy, onClick = { exporting = entry }) { Text("导出") }
                        } else if (entry.state in setOf("failed", "account", "queued")) {
                            TextButton(enabled = !busy, onClick = { retry(entry.key) }) { Text("重试下载") }
                        }
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                }
        }
    }
}

private fun safeFileName(value: String): String = value.map { if (it in "\\/:*?\"<>|" || it.isISOControl()) '_' else it }
    .joinToString("").take(80).ifBlank { "漫画" }
