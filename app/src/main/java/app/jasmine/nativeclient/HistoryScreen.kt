package app.jasmine.nativeclient

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun HistoryScreen(progress: ReadingProgress, account: Long?, onAlbum: (Long) -> Unit,
    onSearch: (SearchEntry) -> Unit, onResume: (ReadingPosition) -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    var clear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snapshot by produceState(HistorySnapshot(emptyList(), emptyList(), emptyList()), revision, account) {
        value = progress.history(account)
    }
    TextButton(onClick = { clear = true }, enabled = snapshot.albums.isNotEmpty() || snapshot.searches.isNotEmpty() || snapshot.positions.isNotEmpty()) { Text("清空历史与阅读进度") }
    LazyColumn {
        item { Text("阅读进度", Modifier.padding(12.dp)) }
        items(snapshot.positions, key = { "position-${it.albumId}" }) { item ->
            Row(Modifier.fillMaxWidth()) {
                TextButton(onClick = { onResume(item) }, modifier = Modifier.weight(1f)) { Text("${item.albumTitle} · 第 ${item.page + 1} 页") }
                TextButton(onClick = { scope.launch { progress.deletePosition(account, item.albumId); revision++ } }) { Text("删除进度") }
            }
        }
        item { Text("浏览历史", Modifier.padding(12.dp)) }
        items(snapshot.albums, key = { "album-${it.id}" }) { item ->
            Row(Modifier.fillMaxWidth()) {
                TextButton(onClick = { onAlbum(item.id) }, modifier = Modifier.weight(1f)) { Text(item.title) }
                TextButton(onClick = { scope.launch { progress.deleteAlbum(account, item.id); revision++ } }) { Text("删除") }
            }
        }
        item { Text("搜索历史", Modifier.padding(12.dp)) }
        items(snapshot.searches) { item ->
            Row(Modifier.fillMaxWidth()) {
                TextButton(onClick = { onSearch(item) }, modifier = Modifier.weight(1f)) { Text(item.query) }
                TextButton(onClick = { scope.launch { progress.deleteSearch(account, item); revision++ } }) { Text("删除") }
            }
        }
    }
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("清空历史和阅读进度？") },
        confirmButton = { TextButton(onClick = { clear = false; scope.launch { progress.clearHistory(account); revision++ } }) { Text("清空") } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text("取消") } })
}
