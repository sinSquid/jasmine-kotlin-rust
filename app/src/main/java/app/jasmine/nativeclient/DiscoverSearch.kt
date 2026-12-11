package app.jasmine.nativeclient

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val fields = listOf(0 to "关键词", 1 to "作品", 2 to "作者", 3 to "标签", 4 to "角色")

@Composable
private fun SearchSubmitButton(enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val start = if (dark) Color(0xFF293D54) else Color(0xFFE4EEF8)
    val end = if (dark) Color(0xFF3C3453) else Color(0xFFEDE5F7)
    val strength = if (enabled) 0.90f else 0.32f
    val shade = if (pressed) 0.14f else 0f
    val alpha = if (enabled) 0.86f else 0.68f
    val fill = Brush.linearGradient(
        listOf(
            lerp(lerp(colors.surface, start, strength), Color.Black, shade).copy(alpha = alpha),
            lerp(lerp(colors.surface, end, strength), Color.Black, shade).copy(alpha = alpha),
        ),
    )
    val shape = RoundedCornerShape(8.dp)
    val glint = Color.White.copy(alpha = if (!enabled) 0.14f else if (dark) 0.22f else 0.70f)
    Box(
        Modifier.padding(end = 6.dp).heightIn(min = 48.dp)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(62.dp, 34.dp).clip(shape).background(fill)
                .border(1.dp, colors.outlineVariant.copy(alpha = if (enabled) 0.78f else 0.40f), shape)
                .drawWithCache {
                    val inset = 6.dp.toPx()
                    val y = 1.dp.toPx()
                    onDrawBehind {
                        drawLine(glint, Offset(inset, y), Offset(size.width - inset, y), strokeWidth = y)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text("搜索", style = MaterialTheme.typography.labelLarge,
                color = if (enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.60f))
        }
    }
}

@Composable
private fun SearchInput(value: String, onValueChange: (String) -> Unit, onSubmit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    val labelInset = with(LocalDensity.current) { MaterialTheme.typography.bodySmall.lineHeight.toDp() / 2 }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.surfaceContainerLow.copy(alpha = 0.56f),
        unfocusedContainerColor = colors.surfaceContainerLow.copy(alpha = 0.34f),
        focusedBorderColor = lerp(colors.outlineVariant, colors.primary, 0.18f).copy(alpha = 0.80f),
        unfocusedBorderColor = colors.outlineVariant.copy(alpha = 0.64f),
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
            .padding(top = labelInset).heightIn(min = 48.dp),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        interactionSource = interaction,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        decorationBox = { text ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = value,
                innerTextField = text,
                enabled = true,
                singleLine = true,
                visualTransformation = VisualTransformation.None,
                interactionSource = interaction,
                label = { Text("搜作品名或标签") },
                trailingIcon = { SearchSubmitButton(enabled = value.isNotBlank(), onClick = onSubmit) },
                colors = fieldColors,
                contentPadding = PaddingValues(start = 12.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
                container = {
                    OutlinedTextFieldDefaults.Container(
                        enabled = true,
                        isError = false,
                        interactionSource = interaction,
                        colors = fieldColors,
                        shape = shape,
                        focusedBorderThickness = 1.dp,
                        unfocusedBorderThickness = 1.dp,
                    )
                },
            )
        },
    )
}

@Composable
internal fun DiscoverSearch(
    visible: Boolean,
    progress: ReadingProgress,
    account: Long?,
    current: CatalogQuery.Search?,
    directory: CatalogDirectory?,
    directoryFailed: Boolean,
    directoryLoading: Boolean,
    onRetryDirectory: () -> Unit,
    onDismiss: () -> Unit,
    onSearch: (CatalogQuery.Search) -> Unit,
) {
    JasmineModal(
        onDismissRequest = onDismiss,
        visible = visible,
        layout = ModalLayout(
            width = ModalSize.Fraction(0.90f), height = ModalSize.Fraction(0.72f),
            maxWidth = null, maxHeight = null, viewport = ModalViewport.Window,
        ),
        glass = ModalGlassStyle(fillOpacity = 0.55f),
    ) {
        DiscoverSearchContent(progress, account, current, directory, directoryFailed, directoryLoading, onRetryDirectory, onSearch)
    }
}

@Composable
private fun DiscoverSearchContent(
    progress: ReadingProgress,
    account: Long?,
    current: CatalogQuery.Search?,
    directory: CatalogDirectory?,
    directoryFailed: Boolean,
    directoryLoading: Boolean,
    onRetryDirectory: () -> Unit,
    onSearch: (CatalogQuery.Search) -> Unit,
) {
    var input by remember(current) { mutableStateOf(current?.query.orEmpty()) }
    var field by remember(current) { mutableStateOf(current?.field ?: 0) }
    var order by remember(current) { mutableStateOf(current?.order ?: "mr") }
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

    Column(Modifier.padding(start = jasmineGutter, top = 16.dp, end = jasmineGutter)) {
        SearchInput(input, { input = it.take(200) }, ::submit)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            JasmineSelect(fields, field, plain = true) { field = it }
            JasmineSelect(catalogOrders, order, plain = true) { order = it }
        }
        BoxWithConstraints(Modifier.weight(1f).padding(top = 8.dp)) {
            val density = LocalDensity.current
            var headingHeight by remember { mutableIntStateOf(0) }
            val blocksHeight = (maxHeight - with(density) { headingHeight.toDp() } - 16.dp).coerceAtLeast(48.dp)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                Column(
                    Modifier.onSizeChanged { headingHeight = it.height }.padding(bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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
                }
                SearchBlocks(directory, directoryFailed, directoryLoading, blocksHeight, onRetryDirectory) { tag ->
                    onSearch(CatalogQuery.Search(tag, field = 0, order = order))
                }
            }
        }
    }
}

@Composable
private fun SearchBlocks(
    directory: CatalogDirectory?,
    failed: Boolean,
    loading: Boolean,
    availableHeight: Dp,
    onRetry: () -> Unit,
    onTag: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val groups = directory?.blocks.orEmpty()
    if (groups.isEmpty()) {
        Box(Modifier.fillMaxWidth().heightIn(min = availableHeight), contentAlignment = Alignment.Center) {
            when {
                failed -> JasmineRetryButton("板块", onRetry = onRetry)
                loading || directory == null -> SearchTagSkeleton(Modifier.fillMaxWidth().height(availableHeight))
                else -> Text("暂无板块", color = colors.onSurfaceVariant)
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((group, tags) in groups) {
                Column {
                    Text(group, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (tag in tags) {
                            Text(
                                tag,
                                Modifier.heightIn(min = 36.dp)
                                    .clickable(interactionSource = null, indication = null, role = Role.Button) { onTag(tag) }
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                    .wrapContentHeight(),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            if (failed || loading) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (failed) JasmineRetryButton("板块", onRetry = onRetry)
                    else JasmineLoadingLine("正在刷新分类")
                }
            }
        }
    }
}


@Composable
private fun SearchTagSkeleton(modifier: Modifier) {
    JasmineLoadingSurface("正在加载搜索分类", modifier) { brush ->
        val rowHeight = 36.dp.toPx()
        clipRect {
            for (row in 0 until 6) {
                val y = row * rowHeight
                if (y >= size.height) break
                var x = 0f
                val count = if (row % 3 == 0) 1 else 5
                for (column in 0 until count) {
                    val width = (if (count == 1) 64 else 20 + (row + column) % 3 * 10).dp.toPx()
                    if (x + width > size.width) break
                    drawRoundRect(brush, Offset(x, y + 12.dp.toPx()), Size(width, 9.dp.toPx()), CornerRadius(4.dp.toPx()))
                    x += width + 16.dp.toPx()
                }
            }
        }
    }
}
