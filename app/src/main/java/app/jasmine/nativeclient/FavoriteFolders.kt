package app.jasmine.nativeclient

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun FavoriteFolderManager(
    folders: List<Pair<Long, String>>, close: () -> Unit,
    update: suspend (String, Long?, String?) -> Unit,
) {
    var editing by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var removing by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun act(operation: String, id: Long?, text: String?) {
        busy = true
        failed = false
        scope.launch {
            try { update(operation, id, text); editing = null; removing = null; close() }
            catch (canceled: CancellationException) { throw canceled }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }

    val edit = editing
    val remove = removing
    when {
        edit != null -> {
            val (id, _) = edit
            val cancel = { editing = null; failed = false }
            JasmineDialog(
                title = if (id == 0L) "新建收藏夹" else "重命名收藏夹",
                onDismissRequest = { if (!busy) cancel() },
                scrollable = true,
                actions = {
                    TextButton(enabled = !busy, onClick = cancel) { Text("取消") }
                    Button(enabled = !busy && name.isNotBlank(), onClick = {
                        if (id == 0L) act("add", null, name.trim()) else act("rename", id, name.trim())
                    }) { Text("保存") }
                },
            ) {
                OutlinedTextField(name, { name = it.take(120) }, label = { Text("收藏夹名称") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
                if (failed) Text("收藏夹操作失败", color = MaterialTheme.colorScheme.error)
            }
        }
        remove != null -> {
            val (id, label) = remove
            val cancel = { removing = null; failed = false }
            JasmineDialog(
                title = "删除「$label」？",
                onDismissRequest = { if (!busy) cancel() },
                actions = {
                    TextButton(enabled = !busy, onClick = cancel) { Text("取消") }
                    Button(
                        enabled = !busy,
                        onClick = { act("delete", id, null) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError),
                    ) { Text("确认删除") }
                },
                content = if (failed) ({ Text("收藏夹操作失败", color = MaterialTheme.colorScheme.error) }) else null,
            )
        }
        else -> JasmineDialog(
            title = "管理收藏夹",
            onDismissRequest = close,
            actions = { TextButton(onClick = close) { Text("关闭") } },
        ) {
            TextButton(onClick = { editing = 0L to ""; name = "" }) { Text("新建收藏夹") }
            LazyColumn(Modifier.heightIn(max = 300.dp)) {
                items(folders.filter { it.first > 0 }, key = { it.first }) { folder ->
                    Row {
                        Text(folder.second, Modifier.weight(1f))
                        TextButton(onClick = { editing = folder; name = folder.second }) { Text("改名") }
                        TextButton(onClick = { removing = folder }) { Text("删除") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FavoriteMoveDialog(folders: List<Pair<Long, String>>, close: () -> Unit, move: (Long) -> Unit) {
    JasmineDialog(
        title = "移动到收藏夹",
        onDismissRequest = close,
        actions = { TextButton(onClick = close) { Text("取消") } },
    ) {
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items((listOf(0L to "默认收藏夹") + folders).distinctBy { it.first }) { (folder, name) ->
                TextButton(onClick = { move(folder) }) { Text(name) }
            }
        }
    }
}
