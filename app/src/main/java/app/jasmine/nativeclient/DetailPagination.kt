package app.jasmine.nativeclient

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal fun pageCountFor(items: Int, pageSize: Int): Int =
    if (items > 0) (items - 1) / pageSize + 1 else 1

@Composable
internal fun DetailPagedLayout(pagination: @Composable () -> Unit, content: @Composable (Dp) -> Unit) {
    var height by remember { mutableStateOf(64.dp) }
    val density = LocalDensity.current
    val glass = rememberNavigationGlassBackdrop()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(navigationBackdrop(height, glass))) { content(height) }
        Box(Modifier.align(Alignment.BottomCenter).onSizeChanged { height = with(density) { it.height.toDp() } }) {
            pagination()
        }
    }
}

@Composable
internal fun DetailPagination(page: Int, total: Int, onPage: (Int) -> Unit, enabled: Boolean = true) {
    var selecting by remember { mutableStateOf(false) }
    JasmineGlass(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        fillOpacity = 0.60f,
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
        JasmineModal(
            onDismissRequest = { selecting = false },
            layout = ModalLayout(width = ModalSize.Fraction(0.8f), height = ModalSize.Fixed(600.dp),
                maxWidth = null, maxHeight = null, contentPadding = PaddingValues(12.dp)),
        ) { dismiss ->
            LazyVerticalGrid(
                columns = GridCells.Adaptive(78.dp),
                state = rememberLazyGridState(initialFirstVisibleItemIndex = (page - 1).coerceIn(0, total - 1)),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(total) { index ->
                    val target = index + 1
                    val current = target == page
                    TextButton(
                        enabled = enabled,
                        onClick = { dismiss(); if (!current) onPage(target) },
                        colors = ButtonDefaults.textButtonColors(containerColor =
                            if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) {
                        Text("${target} 页", fontWeight = if (current) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}
