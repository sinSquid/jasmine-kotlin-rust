package app.jasmine.nativeclient

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun HistoryScreen(progress: ReadingProgress, account: Long?, onAlbum: (Long) -> Unit,
    onSearch: (SearchEntry) -> Unit, onResume: (ReadingPosition) -> Unit, bottomPadding: Dp) {
    var revision by remember { mutableIntStateOf(0) }
    var clear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snapshot by produceState(HistorySnapshot(emptyList(), emptyList(), emptyList()), revision, account) {
        value = progress.history(account)
    }
    val colors = MaterialTheme.colorScheme
    val hasHistory = snapshot.positions.isNotEmpty() || snapshot.albums.isNotEmpty() || snapshot.searches.isNotEmpty()
    LazyColumn(contentPadding = PaddingValues(start = jasmineGutter, end = jasmineGutter,
        top = 6.dp, bottom = 6.dp + bottomPadding)) {
        if (!hasHistory) {
            item {
                Text("暂无历史记录", Modifier.padding(vertical = 24.dp),
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { clear = true }) { Text("清空历史与阅读进度") }
                }
            }
        }
        if (snapshot.positions.isNotEmpty()) item { HistorySection("阅读进度") }
        items(snapshot.positions, key = { "position-${it.albumId}" }) { item ->
            HistoryRow("${item.albumTitle} · 第 ${item.page + 1} 页", "删除进度", { onResume(item) }) {
                scope.launch { progress.deletePosition(account, item.albumId); revision++ }
            }
        }
        if (snapshot.albums.isNotEmpty()) item { HistorySection("浏览历史") }
        items(snapshot.albums, key = { "album-${it.id}" }) { item ->
            HistoryRow(item.title, "删除", { onAlbum(item.id) }) {
                scope.launch { progress.deleteAlbum(account, item.id); revision++ }
            }
        }
        if (snapshot.searches.isNotEmpty()) item { HistorySection("搜索历史") }
        items(snapshot.searches) { item ->
            HistoryRow(item.query, "删除", { onSearch(item) }) {
                scope.launch { progress.deleteSearch(account, item); revision++ }
            }
        }
    }
    if (clear) JasmineDialog(
        title = "清空历史和阅读进度？",
        onDismissRequest = { clear = false },
        actions = {
            TextButton(onClick = { clear = false }) { Text("取消") }
            Button(
                onClick = { clear = false; scope.launch { progress.clearHistory(account); revision++ } },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text("清空") }
        },
    )
}

@Composable
private fun HistorySection(title: String) {
    Text(title, Modifier.padding(top = 16.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun HistoryRow(title: String, action: String, onOpen: () -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClick = onOpen),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        }
        TextButton(onClick = onDelete) { Text(action, color = colors.onSurfaceVariant) }
    }
    HorizontalDivider(color = colors.outlineVariant)
}
