package app.jasmine.nativeclient

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val fields = listOf(0 to "关键词", 1 to "作品", 2 to "作者", 3 to "标签", 4 to "角色")

@Composable
internal fun DiscoverSearch(
    progress: ReadingProgress,
    account: Long?,
    current: CatalogQuery.Search?,
    directory: CatalogDirectory?,
    directoryFailed: Boolean,
    onRetryDirectory: () -> Unit,
    onDismiss: () -> Unit,
    onSearch: (CatalogQuery.Search) -> Unit,
) {
    var input by remember { mutableStateOf(current?.query.orEmpty()) }
    var field by remember { mutableStateOf(current?.field ?: 0) }
    var order by remember { mutableStateOf(current?.order ?: "mr") }
    var history by remember { mutableStateOf(emptyList<SearchEntry>()) }
    var historyError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(progress, account) {
        try {
            history = progress.recentSearches(account)
        } catch (canceled: CancellationException) {
            throw canceled
        } catch (_: Exception) {
            historyError = true
        }
    }

    fun submit() {
        val query = input.trim()
        if (query.isNotEmpty()) onSearch(CatalogQuery.Search(query, field, order))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.Center) {
            val scrim = if (colors.background.luminance() < 0.5f) 0.24f else 0.14f
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = scrim))
                .clickable(onClick = onDismiss).clearAndSetSemantics {})
            JasmineDialogPanel(
                modifier = Modifier.fillMaxWidth(0.9f).fillMaxHeight(0.8f),
                frosted = true,
            ) {
                Column(Modifier.padding(horizontal = jasmineGutter)) {
                    IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                        JasmineIcon(JasmineGlyph.Close, Modifier.semantics { contentDescription = "关闭搜索" })
                    }
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it.take(200) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("搜作品名或标签") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = jasmineTextFieldColors(),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submit() }),
                            trailingIcon = {
                                Button(
                                    onClick = ::submit, enabled = input.isNotBlank(),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.padding(end = 6.dp),
                                ) { Text("搜索") }
                            },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CatalogMenu(fields, field) { field = it }
                            CatalogMenu(catalogOrders, order) { order = it }
                        }
                        if (history.isNotEmpty() || historyError) {
                            HorizontalDivider(color = colors.outlineVariant)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("搜索历史", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                                if (history.isNotEmpty()) TextButton(onClick = {
                                    scope.launch {
                                        try {
                                            progress.clearSearches(account)
                                            history = emptyList()
                                            historyError = false
                                        } catch (canceled: CancellationException) {
                                            throw canceled
                                        } catch (_: Exception) {
                                            historyError = true
                                        }
                                    }
                                }) { Text("清空") }
                            }
                            if (historyError) Text("搜索历史无法读取或清空", color = colors.error)
                            if (history.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (entry in history) AssistChip(
                                    onClick = { onSearch(CatalogQuery.Search(entry.query, entry.field, entry.order)) },
                                    shape = RoundedCornerShape(8.dp),
                                    colors = AssistChipDefaults.assistChipColors(containerColor = colors.surfaceContainerLow),
                                    border = null,
                                    label = { Text(entry.query, maxLines = 1) },
                                )
                            }
                        }
                        HorizontalDivider(color = colors.outlineVariant)
                        Text("板块", style = MaterialTheme.typography.titleMedium)
                        when {
                            directoryFailed -> TextButton(onClick = onRetryDirectory) { Text("板块加载失败，重试") }
                            directory == null -> Text("正在加载板块…", color = colors.onSurfaceVariant)
                            directory.blocks.isEmpty() -> Text("暂无板块", color = colors.onSurfaceVariant)
                        }
                        for ((group, tags) in directory?.blocks.orEmpty()) {
                            Text(group, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (tag in tags) AssistChip(
                                    onClick = { onSearch(CatalogQuery.Search(tag, field = 0, order = order)) },
                                    shape = RoundedCornerShape(8.dp),
                                    label = { Text(tag) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
