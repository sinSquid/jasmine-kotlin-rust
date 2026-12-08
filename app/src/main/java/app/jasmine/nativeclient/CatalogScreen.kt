package app.jasmine.nativeclient

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import androidx.compose.runtime.LaunchedEffect

internal data class CatalogItem(val id: Long, val title: String, val author: String)
internal data class CatalogPage(val items: List<CatalogItem>, val total: Long?, val folders: List<Pair<Long, String>>)
internal data class CatalogDirectory(
    val categories: List<Pair<String, String>>,
    val blocks: List<Pair<String, List<String>>>,
)

internal sealed interface CatalogQuery {
    val order: String
    fun payload(): JSONObject

    data class Browse(val category: String = "", val period: String = "a", override val order: String = "mr") : CatalogQuery {
        override fun payload(): JSONObject = JSONObject().put("kind", "browse").put("category", category).put("period", period)
    }

    data class Search(val query: String, val field: Int, override val order: String) : CatalogQuery {
        override fun payload(): JSONObject = JSONObject().put("kind", "search").put("query", query).put("field", field)
    }

    data class Favorites(val folder: Long = 0, override val order: String = "mr") : CatalogQuery {
        override fun payload(): JSONObject = JSONObject().put("kind", "favorites").put("folder", folder)
    }

    data class Weekly(val category: String, val topic: String, override val order: String = "mr") : CatalogQuery {
        override fun payload(): JSONObject = JSONObject().put("kind", "weekly").put("category", category).put("topic", topic)
    }
}

internal class CatalogState(private val gateway: ReaderGateway, private val scope: CoroutineScope,
    initialQuery: CatalogQuery = CatalogQuery.Browse(),
    private val onSearch: suspend (CatalogQuery.Search) -> Unit) {
    var query by mutableStateOf(initialQuery)
        private set
    var browseQuery = initialQuery as? CatalogQuery.Browse ?: CatalogQuery.Browse()
        private set
    var directory by mutableStateOf<CatalogDirectory?>(null)
        private set
    var directoryFailed by mutableStateOf(false)
        private set
    private var directoryLoading = false
    val gridState = LazyGridState()
    private val loadedItems = mutableStateListOf<CatalogItem>()
    private val loadedIds = mutableSetOf<Long>()
    val items: List<CatalogItem> get() = loadedItems
    var folders by mutableStateOf<List<Pair<Long, String>>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var loginRequired by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(true)
        private set
    private var page = 1
    private var received = 0L
    private var generation = 0
    private var job: Job? = null

    suspend fun weeklyOptions() = gateway.weekly()

    fun refreshDirectory() {
        if (directoryLoading) return
        directoryLoading = true
        directoryFailed = false
        scope.launch {
            try {
                val loaded = gateway.catalogDirectory()
                directory = loaded
                val fallback = loaded.categories.firstOrNull()?.first
                if (fallback != null && loaded.categories.none { it.first == browseQuery.category }) {
                    val next = browseQuery.copy(category = fallback)
                    if (query is CatalogQuery.Browse) submit(next)
                    else browseQuery = next
                }
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                directoryFailed = true
            } finally {
                directoryLoading = false
            }
        }
    }

    suspend fun manageFolder(operation: String, folder: Long?, name: String?) {
        gateway.manageFolder(operation, folder, name)
        submit(CatalogQuery.Favorites())
    }

    fun submit(filter: CatalogQuery) {
        generation++
        job?.cancel()
        query = filter
        if (filter is CatalogQuery.Browse) browseQuery = filter
        gridState.requestScrollToItem(0)
        loadedItems.clear()
        loadedIds.clear()
        page = 1
        received = 0
        hasMore = true
        loading = false
        fetch()
    }

    fun fetch() {
        if (loading || !hasMore) return
        val requestGeneration = generation
        val request = query
        val requestedPage = page
        loading = true
        failed = false
        loginRequired = false
        job = scope.launch {
            try {
                val result = gateway.catalog(request, requestedPage)
                if (generation != requestGeneration) return@launch
                val newItems = result.items.filter { loadedIds.add(it.id) }
                loadedItems.addAll(newItems)
                if (request is CatalogQuery.Favorites && requestedPage == 1) folders = result.folders
                received += result.items.size
                val hasNewItems = newItems.isNotEmpty() || request is CatalogQuery.Favorites
                hasMore = result.items.isNotEmpty() && hasNewItems &&
                    (result.total == null || received < result.total)
                page++
                if (requestedPage == 1 && request is CatalogQuery.Search) onSearch(request)
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: FavoriteLoginRequired) {
                if (generation == requestGeneration) {
                    loginRequired = true
                    failed = true
                }
            } catch (_: Exception) {
                if (generation == requestGeneration) failed = true
            } finally {
                if (generation == requestGeneration) loading = false
            }
        }
    }
}

internal val catalogOrders = listOf("mr" to "最新", "mv" to "最多浏览", "mp" to "最多图片", "tf" to "最多点赞")
private val periods = listOf("a" to "不限时间", "t" to "日榜", "w" to "周榜", "m" to "月榜")

@Composable
internal fun CatalogScreen(state: CatalogState, gateway: ReaderGateway, canOpen: Boolean,
    onSearch: (() -> Unit)? = null, onReauthenticate: (() -> Unit)? = null, onOpen: (Long) -> Unit) {
    var showWeek by remember { mutableStateOf(state.query is CatalogQuery.Weekly) }
    var weekOptions by remember { mutableStateOf<JSONObject?>(null) }
    var weeklyError by remember { mutableStateOf(false) }
    var weekAttempt by remember { mutableStateOf(0) }
    var manageFolders by remember { mutableStateOf(false) }
    if (manageFolders) FavoriteFolderManager(state.folders, { manageFolders = false }, state::manageFolder)
    val search = state.query as? CatalogQuery.Search
    val browse = state.browseQuery
    val favorites = state.query as? CatalogQuery.Favorites
    val autoLoad = onSearch != null
    val pagingScroll = remember(state, state.query) {
        object : NestedScrollConnection {
            private var scrolledForward = false

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    scrolledForward = available.y < 0f
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val shouldCheck = scrolledForward
                scrolledForward = false
                if (shouldCheck && state.items.isNotEmpty() && !state.failed) {
                    val lastVisible = state.gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index }
                    if (lastVisible != null && lastVisible >= state.items.size - 8) state.fetch()
                }
                return Velocity.Zero
            }
        }
    }
    LaunchedEffect(state.query) { if (state.query !is CatalogQuery.Weekly) showWeek = false }
    LaunchedEffect(showWeek, weekAttempt) {
        if (showWeek && weekOptions == null) {
            weeklyError = false
            try { weekOptions = state.weeklyOptions() }
            catch (canceled: CancellationException) { throw canceled }
            catch (_: Exception) { weeklyError = true }
        }
    }
    val weeklyCategory = weekOptions?.let { weekPairs(it, "categories", "time") }.orEmpty()
    val weeklyTopics = weekOptions?.let { weekPairs(it, "type", "title") }.orEmpty()
    LaunchedEffect(showWeek, weekOptions, state.query) {
        if (showWeek && state.query is CatalogQuery.Browse && weeklyCategory.isNotEmpty() && weeklyTopics.isNotEmpty()) {
            state.submit(CatalogQuery.Weekly(weeklyCategory.first().first, weeklyTopics.last().first))
        }
    }

    Column {
        if (favorites == null && onSearch != null) {
            Row(
                Modifier.fillMaxWidth().padding(end = jasmineGutter - 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState())
                        .selectableGroup().padding(start = jasmineGutter - 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for ((value, title) in state.directory?.categories.orEmpty()) {
                        JasmineTab(
                            label = title, selected = !showWeek && search == null && browse.category == value,
                            onClick = {
                                showWeek = false
                                state.submit(browse.copy(category = value))
                            },
                        )
                    }
                    if (state.directoryFailed) {
                        TextButton(onClick = state::refreshDirectory) { Text("分类加载失败，重试") }
                    } else if (state.directory == null) {
                        Text("正在加载分类…", Modifier.padding(start = 10.dp))
                    } else if (state.directory?.categories.isNullOrEmpty()) {
                        Text("暂无分类", Modifier.padding(start = 10.dp))
                    }
                }
                DiscoverSearchButton(onSearch)
            }
            HorizontalDivider(Modifier.padding(horizontal = jasmineGutter), color = MaterialTheme.colorScheme.outlineVariant)
        }

        if (showWeek && state.query !is CatalogQuery.Search && favorites == null) {
            val weekly = state.query as? CatalogQuery.Weekly
            if (weekly == null || weeklyCategory.isEmpty() || weeklyTopics.isEmpty()) {
                if (weeklyError) TextButton(onClick = { weekAttempt++ }) { Text("专题加载失败，重试") }
                else if (weekOptions == null) CircularProgressIndicator(Modifier.padding(16.dp))
                else if (weeklyCategory.isEmpty() || weeklyTopics.isEmpty()) Text("暂无专题")
                return@Column
            }
            Row(Modifier.padding(horizontal = 12.dp)) {
                CatalogMenu(weeklyCategory, weekly.category) { state.submit(weekly.copy(category = it)) }
                CatalogMenu(weeklyTopics, weekly.topic) { state.submit(weekly.copy(topic = it)) }
            }
        } else if (favorites != null) {
            val options = (listOf(0L to "全部收藏") + state.folders).distinctBy { it.first }
            Row(Modifier.padding(horizontal = 12.dp)) {
                CatalogMenu(options, favorites.folder) { state.submit(favorites.copy(folder = it)) }
                TextButton(onClick = { manageFolders = true }) { Text("管理收藏夹") }
            }
        } else if (search != null) {
            TextButton(onClick = { showWeek = false; state.submit(browse) }) { Text("清除搜索 · ${search.query}") }
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = jasmineGutter - 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CatalogMenu(periods, browse.period) { state.submit(browse.copy(period = it)) }
                if (browse.period == "a") CatalogMenu(catalogOrders, browse.order) { state.submit(browse.copy(order = it)) }
                TextButton(onClick = {
                    showWeek = true
                    if (weeklyCategory.isNotEmpty() && weeklyTopics.isNotEmpty()) {
                        state.submit(CatalogQuery.Weekly(weeklyCategory.first().first, weeklyTopics.last().first))
                    }
                }) { Text("每周必看") }
            }
        }

        val gridModifier = Modifier.weight(1f).fillMaxWidth()
        LazyVerticalGrid(
            columns = if (onSearch != null) GridCells.Fixed(4) else GridCells.Adaptive(128.dp),
            state = state.gridState,
            modifier = if (autoLoad) gridModifier.nestedScroll(pagingScroll) else gridModifier,
            contentPadding = PaddingValues(start = jasmineGutter, end = jasmineGutter, top = 4.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(state.items, key = CatalogItem::id, contentType = { "cover" }) { item ->
                Card(onClick = { onOpen(item.id) }, enabled = canOpen, shape = RoundedCornerShape(9.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background)) {
                    BookCover(item.id, gateway, Modifier.fillMaxWidth().aspectRatio(0.79f))
                    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 3.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (item.author.isNotBlank()) Text(item.author, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (state.loading || state.failed || state.items.isEmpty() || (!autoLoad && state.hasMore)) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(12.dp), contentAlignment = Alignment.Center) {
                        when {
                            state.loading -> CircularProgressIndicator()
                            state.loginRequired && onReauthenticate != null -> {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("收藏需要重新登录", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    TextButton(onClick = onReauthenticate) { Text("重新登录") }
                                }
                            }
                            state.failed -> TextButton(onClick = state::fetch) { Text("列表加载失败，重试") }
                            state.items.isEmpty() -> Text("暂无结果", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else -> TextButton(onClick = state::fetch) { Text("加载下一页") }
                        }
                    }
                }
            }
        }
    }
}

private fun weekPairs(data: JSONObject, key: String, label: String): List<Pair<String, String>> {
    val items = data.optJSONArray(key) ?: return emptyList()
    return List(items.length()) { index ->
        items.getJSONObject(index).let { it.getString("id") to it.optString(label, it.getString("id")) }
    }.distinctBy { it.first }
}

@Composable
internal fun <T> CatalogMenu(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text((options.firstOrNull { it.first == selected } ?: options.first()).second) }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            for ((value, label) in options) {
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    expanded = false
                    onSelect(value)
                })
            }
        }
    }
}
