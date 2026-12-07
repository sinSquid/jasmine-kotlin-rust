package app.jasmine.nativeclient

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val tagGroups = listOf(
    "题材" to listOf("动作", "冒险", "奇幻", "日常", "悬疑", "科幻", "校园"),
    "语言" to listOf("中文", "英文", "日语", "韩语"),
)
private val fields = listOf(0 to "关键词", 1 to "作品", 2 to "作者", 3 to "标签", 4 to "角色")

@Composable
internal fun DiscoverSearch(
    progress: ReadingProgress,
    account: Long?,
    current: CatalogQuery.Search?,
    onDismiss: () -> Unit,
    onSearch: (CatalogQuery) -> Unit,
) {
    var input by remember { mutableStateOf(current?.query.orEmpty()) }
    var field by remember { mutableStateOf(current?.field ?: 0) }
    var order by remember { mutableStateOf(current?.order ?: "mr") }
    var history by remember { mutableStateOf(emptyList<SearchEntry>()) }
    var loadingHistory by remember { mutableStateOf(true) }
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
        } finally {
            loadingHistory = false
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
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.24f))
                .clickable(onClick = onDismiss).clearAndSetSemantics {})
            Surface(
                modifier = Modifier.fillMaxWidth(0.9f).fillMaxHeight(0.8f),
                color = colors.surface.copy(alpha = 0.86f),
                shape = RoundedCornerShape(21.dp),
            ) {
                BoxWithConstraints {
                    val topHeight = maxHeight * 0.4f
                    Column {
                        Column(
                            Modifier.fillMaxWidth().height(topHeight).verticalScroll(rememberScrollState()).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("搜索作品", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                TextButton(onClick = onDismiss) { Text("关闭") }
                            }
                            OutlinedTextField(
                                value = input,
                                onValueChange = { input = it.take(200) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("搜作品名或标签") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { submit() }),
                                trailingIcon = { TextButton(onClick = ::submit, enabled = input.isNotBlank()) { Text("搜索") } },
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CatalogMenu(fields, field) { field = it }
                                CatalogMenu(catalogOrders, order) { order = it }
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("搜索历史", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                                if (history.isNotEmpty()) TextButton(onClick = {
                                    scope.launch {
                                        try {
                                            progress.clearSearches(account)
                                            history = emptyList()
                                        } catch (canceled: CancellationException) {
                                            throw canceled
                                        } catch (_: Exception) {
                                            historyError = true
                                        }
                                    }
                                }) { Text("清空") }
                            }
                            if (historyError) Text("搜索历史无法读取或清空", color = colors.error)
                            else if (!loadingHistory && history.isEmpty()) Text("暂无搜索历史", color = colors.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (entry in history) AssistChip(
                                    onClick = { onSearch(CatalogQuery.Search(entry.query, entry.field, entry.order)) },
                                    label = { Text(entry.query, maxLines = 1) },
                                )
                            }
                        }
                        HorizontalDivider()
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp)) {
                            Text("板块", style = MaterialTheme.typography.titleMedium)
                            Text("作品类型", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for ((id, label) in catalogCategories) AssistChip(
                                    onClick = { onSearch(CatalogQuery.Browse(category = id)) },
                                    label = { Text(label) },
                                )
                            }
                            for ((group, tags) in tagGroups) {
                                Text(group, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (tag in tags) AssistChip(
                                        onClick = { onSearch(CatalogQuery.Search(tag, field = 3, order = order)) },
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
}
