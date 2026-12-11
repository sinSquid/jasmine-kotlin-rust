package app.jasmine.nativeclient

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

internal class DiscoverWeeklyState(private val gateway: ReaderGateway, private val scope: CoroutineScope) {
    var isOpen by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var weeks by mutableStateOf(emptyList<Pair<String, String>>())
        private set
    var topics by mutableStateOf(emptyList<Pair<String, String>>())
        private set
    var week by mutableStateOf("")
        private set
    var topic by mutableStateOf("")
        private set
    var catalog by mutableStateOf<CatalogState?>(null)
        private set

    fun open() {
        isOpen = true
        if (catalog == null) loadOptions()
    }

    fun close() {
        isOpen = false
    }

    fun loadOptions() {
        if (loading) return
        loading = true
        failed = false
        scope.launch {
            try {
                val options = gateway.weekly()
                weeks = weekPairs(options, "categories", "time")
                topics = weekPairs(options, "type", "title")
                val firstWeek = weeks.firstOrNull()
                val firstTopic = topics.firstOrNull()
                if (firstWeek != null && firstTopic != null) {
                    week = firstWeek.first
                    topic = firstTopic.first
                    catalog = CatalogState(gateway, scope, CatalogQuery.Weekly(week, topic)) {}.also { it.fetch() }
                }
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                failed = true
            } finally {
                loading = false
            }
        }
    }

    fun selectWeek(value: String) {
        if (week == value) return
        week = value
        catalog?.submit(CatalogQuery.Weekly(week, topic))
    }

    fun selectTopic(value: String) {
        if (topic == value) return
        topic = value
        catalog?.submit(CatalogQuery.Weekly(week, topic))
    }
}

private fun weekPairs(data: JSONObject, key: String, label: String): List<Pair<String, String>> {
    val items = data.optJSONArray(key) ?: return emptyList()
    return List(items.length()) { index ->
        val item = items.getJSONObject(index)
        val id = item.getString("id")
        val title = item.optString(label, id)
        val displayTitle = if (key == "type" && id == "hanman" && (item.isNull(label) || title.isBlank())) {
            "韩漫"
        } else {
            title
        }
        id to displayTitle
    }.distinctBy { it.first }
}

@Composable
internal fun DiscoverControlIcon(icon: JasmineGlyph, description: String, active: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp).semantics { contentDescription = description }) {
        Box(
            Modifier.size(36.dp).background(
                if (active) colors.primaryContainer else colors.surfaceContainerLow,
                RoundedCornerShape(10.dp),
            ),
            contentAlignment = Alignment.Center,
        ) {
            JasmineIcon(icon, Modifier.size(20.dp), color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun DiscoverGlassPanel(modifier: Modifier, shape: RoundedCornerShape, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    JasmineGlass(
        modifier, shape, dialog = true,
        tint = lerp(colors.surface, colors.primary, 0.08f),
        gradientEnd = colors.surfaceContainerHigh,
        content = content,
    )
}

private val discoverOptionMinHeight = 48.dp

@Composable
private fun DiscoverOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = discoverOptionMinHeight)
            .background(
                if (selected) colors.primaryContainer.copy(alpha = 0.70f) else Color.Transparent,
                RoundedCornerShape(10.dp),
            )
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (selected) JasmineIcon(JasmineGlyph.Check, Modifier.size(18.dp), color = colors.primary)
    }
}

@Composable
internal fun DiscoverFilterMenu(
    icon: JasmineGlyph,
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val current = options.firstOrNull { it.first == selected }?.second.orEmpty()
    DiscoverOptionsMenu(options, selected, expanded, onDismiss, onSelect) {
        DiscoverControlIcon(icon, "$label，$current", active = expanded, onClick = onOpen)
    }
}

@Composable
private fun DiscoverOptionsMenu(
    options: List<Pair<String, String>>,
    selected: String,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    width: Dp = 168.dp,
    maxVisibleRows: Int? = null,
    anchor: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box {
        anchor()
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            containerColor = Color.Transparent,
            shape = shape,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            DiscoverGlassPanel(Modifier.width(width), shape) {
                val viewport = if (maxVisibleRows == null) Modifier else {
                    Modifier.heightIn(max = discoverOptionMinHeight * maxVisibleRows)
                        .verticalScroll(rememberScrollState())
                }
                Column(Modifier.padding(6.dp).then(viewport).selectableGroup()) {
                    for ((value, title) in options) {
                        DiscoverOption(title, value == selected) {
                            onDismiss()
                            if (value != selected) onSelect(value)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DiscoverWeeklyPanel(
    state: DiscoverWeeklyState,
    shown: MutableTransitionState<Boolean>,
    gateway: ReaderGateway,
    canOpen: Boolean,
    onOpen: (Long, () -> Unit) -> Unit,
) {
    val scrimAlpha by animateFloatAsState(if (shown.targetState) 0.12f else 0f, tween(180), label = "Weekly scrim")
    Dialog(onDismissRequest = state::close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.matchParentSize().background(Color.Black.copy(alpha = scrimAlpha))
                    .clickable(interactionSource = null, indication = null, onClick = state::close)
                    .semantics { contentDescription = "关闭每周必看" },
            )
            Box(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).clipToBounds(),
                contentAlignment = AbsoluteAlignment.BottomRight,
            ) {
                AnimatedVisibility(
                    visibleState = shown,
                    modifier = Modifier.fillMaxWidth(0.9f).fillMaxHeight(0.9f),
                    enter = slideInHorizontally(tween(240)) { it },
                    exit = slideOutHorizontally(tween(200)) { it },
                ) {
                    DiscoverGlassPanel(
                        Modifier.fillMaxSize(),
                        RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
                    ) {
                        val catalog = state.catalog
                        if (catalog == null) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                when {
                                    state.failed -> JasmineRetryButton("筛选条件", onRetry = state::loadOptions)
                                    state.loading -> JasmineRetryLoading()
                                    else -> Text("暂无专题")
                                }
                            }
                        } else {
                            Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
                                DiscoverWeeklySelect("期次", state.weeks, state.week, state::selectWeek)
                                DiscoverWeeklySelect("类型", state.topics, state.topic, state::selectTopic)
                                CatalogGrid(
                                    state = catalog, gateway = gateway, canOpen = canOpen && state.isOpen,
                                    columns = GridCells.Fixed(3), autoLoad = true, horizontalPadding = 0.dp,
                                    modifier = Modifier.weight(1f).padding(top = 6.dp), onOpen = onOpen,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverWeeklySelect(label: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }?.second.orEmpty()
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.width(48.dp), style = MaterialTheme.typography.labelLarge)
        BoxWithConstraints(Modifier.weight(1f)) {
            DiscoverOptionsMenu(options, selected, expanded, { expanded = false }, onSelect, width = maxWidth, maxVisibleRows = 6) {
                OutlinedButton(
                    onClick = { expanded = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = "$label，$current" },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Text(current, Modifier.weight(1f).padding(end = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    JasmineIcon(JasmineGlyph.Next, Modifier.size(16.dp).rotate(90f))
                }
            }
        }
    }
}
