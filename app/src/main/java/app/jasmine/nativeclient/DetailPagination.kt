package app.jasmine.nativeclient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal fun pageCountFor(items: Int, pageSize: Int): Int =
    if (items > 0) (items - 1) / pageSize + 1 else 1

@Composable
internal fun DetailPagination(page: Int, total: Int, onPage: (Int) -> Unit, enabled: Boolean = true) {
    var selecting by remember { mutableStateOf(false) }
    JasmineGlass(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { onPage(page - 1) }, enabled = enabled && page > 1) { Text("上一页") }
            OutlinedButton(onClick = { selecting = true }, enabled = enabled && total > 1) { Text("第 $page / $total 页") }
            TextButton(onClick = { onPage(page + 1) }, enabled = enabled && page < total) { Text("下一页") }
        }
    }
    if (selecting) {
        JasmineDialog(
            onDismissRequest = { selecting = false },
            title = "选择页码",
            content = { dismiss ->
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(78.dp),
                    modifier = Modifier.heightIn(max = 320.dp),
                ) {
                    items(total) { index ->
                        val target = index + 1
                        TextButton(
                            enabled = target != page,
                            onClick = { dismiss(); onPage(target) },
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) { Text("${target} 页") }
                    }
                }
            },
            actions = { TextButton(onClick = { selecting = false }) { Text("关闭") } },
        )
    }
}
