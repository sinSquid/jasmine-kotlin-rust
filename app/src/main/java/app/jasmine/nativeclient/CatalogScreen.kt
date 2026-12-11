package app.jasmine.nativeclient

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random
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
    private val onError: (String) -> Unit = {},
    private val onSearch: suspend (CatalogQuery.Search) -> Unit) {
    var query by mutableStateOf(initialQuery)
        private set
    var browseQuery = initialQuery as? CatalogQuery.Browse ?: CatalogQuery.Browse()
        private set
    var directory by mutableStateOf<CatalogDirectory?>(null)
        private set
    var directoryFailed by mutableStateOf(false)
        private set
    var directoryLoading by mutableStateOf(false)
        private set
    val gridState = LazyGridState()
    val folderListState = LazyListState()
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
    private val inFlightBrowse = mutableMapOf<Pair<CatalogQuery.Browse, Int>, Deferred<Result<CatalogPage>>>()
    private var nextScrollFetchAt = 0L
    private var directoryLoadedAt: Long? = null

    val weekly by lazy { DiscoverWeeklyState(gateway, scope) }

    fun refreshDirectory() {
        if (directoryLoading) return
        if (directoryLoadedAt?.let { SystemClock.elapsedRealtime() - it < 5 * 60_000L } == true) return
        directoryLoading = true
        directoryFailed = false
        scope.launch {
            try {
                val loaded = gateway.catalogDirectory()
                directory = loaded
                directoryLoadedAt = SystemClock.elapsedRealtime()
                val fallback = loaded.categories.firstOrNull()?.first
                if (fallback != null && loaded.categories.none { it.first == browseQuery.category }) {
                    val next = browseQuery.copy(category = fallback)
                    if (query is CatalogQuery.Browse) submit(next)
                    else browseQuery = next
                }
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                if (directory == null) {
                    directoryFailed = true
                    onError("分类加载失败")
                }
            } finally {
                directoryLoading = false
            }
        }
    }

    suspend fun manageFolder(operation: String, folder: Long?, name: String?): Long? {
        gateway.manageFolder(operation, folder, name)
        val current = query as CatalogQuery.Favorites
        when (operation) {
            "delete" -> {
                folders = folders.filterNot { it.first == folder }
                if (current.folder == folder) submit(current.copy(folder = 0L))
            }
            "rename" -> if (name != null) folders = folders.map { if (it.first == folder) it.first to name else it }
            "add" -> {
                val previous = folders.map { it.first }.toSet()
                val refreshed = try {
                    gateway.catalog(current.copy(folder = 0L), 1).folders
                } catch (canceled: CancellationException) {
                    throw canceled
                } catch (_: Exception) {
                    return null
                }
                folders = refreshed
                return refreshed.firstOrNull { it.first > 0 && it.first !in previous && it.second == name }?.first
            }
        }
        return null
    }

    fun submit(filter: CatalogQuery) {
        if (filter is CatalogQuery.Browse && filter == query && loading && page == 1) return
        gateway.releaseCovers(gateway.returnedCovers(this))
        generation++
        job?.cancel()
        query = filter
        if (filter is CatalogQuery.Browse) browseQuery = filter
        gridState.requestScrollToItem(0)
        loadedItems.clear()
        loadedIds.clear()
        page = 1
        received = 0
        nextScrollFetchAt = 0L
        hasMore = true
        loading = false
        fetch()
    }

    private suspend fun browsePage(request: CatalogQuery.Browse, page: Int): CatalogPage {
        val key = request to page
        val call = inFlightBrowse.getOrPut(key) {
            scope.async(start = CoroutineStart.LAZY) {
                try {
                    Result.success(gateway.catalog(request, page))
                } catch (canceled: CancellationException) {
                    throw canceled
                } catch (error: Exception) {
                    Result.failure(error)
                } finally {
                    inFlightBrowse.remove(key)
                }
            }
        }
        return call.await().getOrThrow()
    }

    private suspend fun fetchPage(request: CatalogQuery, page: Int): CatalogPage {
        if (request !is CatalogQuery.Browse) return gateway.catalog(request, page)
        return try {
            browsePage(request, page)
        } catch (failure: ApiFailure) {
            if (!failure.retryable) throw failure
            delay(Random.nextLong(700, 1_201))
            browsePage(request, page)
        }
    }

    fun fetch(fromScroll: Boolean = false) {
        if (loading || !hasMore) return
        val requestGeneration = generation
        val request = query
        val requestedPage = page
        if (fromScroll && request is CatalogQuery.Browse &&
            (SystemClock.elapsedRealtime() < nextScrollFetchAt || gateway.browseOnCooldown())) return
        loading = true
        failed = false
        loginRequired = false
        job = scope.launch {
            try {
                val result = fetchPage(request, requestedPage)
                if (generation != requestGeneration) return@launch
                val newItems = result.items.filter { loadedIds.add(it.id) }
                loadedItems.addAll(newItems)
                if (request is CatalogQuery.Favorites && requestedPage == 1 &&
                    (request.folder == 0L || result.folders.isNotEmpty())) folders = result.folders
                received += result.items.size
                val hasNewItems = newItems.isNotEmpty() || request is CatalogQuery.Favorites
                hasMore = result.items.isNotEmpty() && hasNewItems &&
                    (result.total == null || received < result.total)
                page++
                nextScrollFetchAt = 0L
                if (requestedPage == 1 && request is CatalogQuery.Search) onSearch(request)
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: FavoriteLoginRequired) {
                if (generation == requestGeneration) {
                    loginRequired = true
                    failed = true
                }
            } catch (error: Exception) {
                if (generation == requestGeneration) {
                    failed = true
                    val failure = (error as? ApiFailure).takeIf { request is CatalogQuery.Browse }
                    if (failure?.retryable == true) nextScrollFetchAt = SystemClock.elapsedRealtime() + 2_000L
                    onError(failure?.userMessage ?: "列表加载失败")
                }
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
    onSearch: (() -> Unit)? = null, onReauthenticate: (() -> Unit)? = null, bottomPadding: Dp = 0.dp,
    openingAlbum: Long? = null,
    onOpen: (Long, () -> Unit) -> Unit) {
    val weeklyControls = if (onSearch != null) state.weekly else null
    var filterMenu by remember(state) { mutableStateOf<JasmineGlyph?>(null) }
    val search = state.query as? CatalogQuery.Search
    val browse = state.browseQuery
    val favorites = state.query as? CatalogQuery.Favorites
    if (weeklyControls != null) {
        DiscoverWeeklyPanel(weeklyControls, gateway, canOpen, onOpen)
    }

    val blurBackdrop = canBlurBackdrop && filterMenu != null
    val layout = if (blurBackdrop) Modifier.blur(12.dp) else Modifier
    val controls: @Composable () -> Unit = {
        if (favorites == null && onSearch != null) {
            val categoryScroll = rememberScrollState()
            val background = MaterialTheme.colorScheme.surface
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .padding(start = jasmineGutter, end = jasmineGutter - 6.dp),
                // The search icon's 48 dp target adds 6 dp around its visible button.
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Crossfade(
                    targetState = state.directory == null && !state.directoryFailed,
                    animationSpec = tween(150),
                    modifier = Modifier.weight(1f).drawWithCache {
                        val fadeWidth = 14.dp.toPx().coerceAtMost(size.width)
                        val rtl = layoutDirection == LayoutDirection.Rtl
                        val left = if (rtl) 0f else size.width - fadeWidth
                        val right = left + fadeWidth
                        val tint = background.copy(alpha = 0.93f)
                        val clear = background.copy(alpha = 0f)
                        val fade = Brush.horizontalGradient(
                            colors = if (rtl) listOf(tint, clear) else listOf(clear, tint),
                            startX = left,
                            endX = right,
                        )
                        onDrawWithContent {
                            drawContent()
                            if (categoryScroll.canScrollForward && fadeWidth > 0f) {
                                drawRect(fade, Offset(left, 0f), Size(fadeWidth, size.height))
                            }
                        }
                    },
                    label = "Category loading",
                ) { loading ->
                    if (loading) {
                        DiscoverCategorySkeleton()
                    } else if (state.directoryFailed && state.directory?.categories.isNullOrEmpty()) {
                        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                            JasmineRetryButton("分类", onRetry = state::refreshDirectory)
                        }
                    } else {
                        Row(
                            Modifier.heightIn(min = 48.dp).horizontalScroll(categoryScroll).selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(discoverCategorySpacing),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for ((value, title) in state.directory?.categories.orEmpty()) {
                                key(value) {
                                    val selected = state.query is CatalogQuery.Browse && browse.category == value
                                    DiscoverCategoryTab(categoryId = value, label = title, selected = selected, onClick = {
                                        if (!selected) {
                                            state.submit(browse.copy(category = value))
                                        }
                                    })
                                }
                            }
                            if (state.directoryFailed) {
                                JasmineRetryButton("分类", onRetry = state::refreshDirectory)
                            } else if (state.directoryLoading && !state.directory?.categories.isNullOrEmpty()) {
                                Box(Modifier.heightIn(min = 48.dp).widthIn(min = 60.dp), contentAlignment = Alignment.Center) {
                                    JasmineRetryLoading()
                                }
                            } else if (state.directory?.categories.isNullOrEmpty()) {
                                Text("暂无分类")
                            }
                        }
                    }
                }
                DiscoverSearchButton(onSearch)
            }
            HorizontalDivider(Modifier.padding(horizontal = jasmineGutter), color = MaterialTheme.colorScheme.outlineVariant)
        }

        if (favorites != null) {
            val options = (listOf(0L to "全部收藏") + state.folders).distinctBy { it.first }
            FavoriteFolderTabs(options, favorites.folder, state.folderListState, canOpen) {
                state.submit(favorites.copy(folder = it))
            }
        } else if (search != null) {
            TextButton(onClick = { state.submit(browse) }) { Text("清除搜索 · ${search.query}") }
        } else {
            Row(
                Modifier.fillMaxWidth().height(40.dp).padding(horizontal = jasmineGutter - 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DiscoverFilterMenu(
                    JasmineGlyph.CalendarTime, "时间范围", periods, browse.period,
                    expanded = filterMenu == JasmineGlyph.CalendarTime,
                    onOpen = { filterMenu = JasmineGlyph.CalendarTime },
                    onDismiss = { filterMenu = null },
                ) { state.submit(browse.copy(period = it)) }
                if (browse.period == "a") {
                    DiscoverFilterMenu(
                        JasmineGlyph.SortOrder, "排序方式", catalogOrders, browse.order,
                        expanded = filterMenu == JasmineGlyph.SortOrder,
                        onOpen = { filterMenu = JasmineGlyph.SortOrder },
                        onDismiss = { filterMenu = null },
                    ) { state.submit(browse.copy(order = it)) }
                }
                Spacer(Modifier.weight(1f))
                if (weeklyControls != null) {
                    DiscoverControlIcon(JasmineGlyph.Star, "每周必看", onClick = weeklyControls::open)
                }
            }
        }
    }
    if (onSearch != null && favorites == null) {
        val colors = MaterialTheme.colorScheme
        val dark = colors.surface.luminance() < 0.5f
        var headerHeight by remember { mutableIntStateOf(0) }
        val topPadding = with(LocalDensity.current) { headerHeight.toDp() }
        val capture = if (state.gridState.canScrollBackward) discoverHeaderBackdrop(headerHeight) else Modifier
        Box(layout.fillMaxSize()) {
            CatalogGrid(
                state, gateway, canOpen, columns = GridCells.Fixed(4), autoLoad = true,
                modifier = Modifier.fillMaxSize().then(capture), onReauthenticate = onReauthenticate,
                topPadding = topPadding, bottomPadding = bottomPadding, onOpen = onOpen,
            )
            val tint = if (canBlurBackdrop) colors.surface.copy(alpha = if (dark) 0.80f else 0.76f) else colors.surface
            Surface(
                modifier = Modifier.fillMaxWidth().onSizeChanged { headerHeight = it.height },
                color = tint,
            ) {
                Column {
                    controls()
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.65f))
                }
            }
        }
    } else {
        Column(layout) {
            controls()
            CatalogGrid(
                state, gateway, canOpen, columns = GridCells.Fixed(4), autoLoad = false,
                modifier = Modifier.weight(1f), onReauthenticate = onReauthenticate,
                bottomPadding = bottomPadding, openingAlbum = openingAlbum, onOpen = onOpen,
            )
        }
    }
}

@Composable
private fun FavoriteFolderTabs(options: List<Pair<Long, String>>, selected: Long, listState: LazyListState,
    enabled: Boolean, onSelect: (Long) -> Unit,
) {
    LaunchedEffect(selected, options) {
        val index = options.indexOfFirst { it.first == selected }
        if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) listState.scrollToItem(index)
    }
    LazyRow(state = listState, modifier = Modifier.fillMaxWidth().selectableGroup(),
        contentPadding = PaddingValues(horizontal = jasmineGutter), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(options, key = { _, item -> item.first }) { _, (id, label) ->
            val active = id == selected
            Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp, max = 190.dp)
                .selectable(active, interactionSource = null, indication = null, enabled = enabled, role = Role.Tab) {
                    if (!active) onSelect(id)
                }.padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun discoverHeaderBackdrop(headerHeight: Int): Modifier {
    if (!canBlurBackdrop || headerHeight <= 0) return Modifier
    val content = rememberGraphicsLayer()
    val backdrop = rememberGraphicsLayer()
    val background = MaterialTheme.colorScheme.background
    return Modifier.drawWithCache {
        val clipBottom = headerHeight.toFloat().coerceAtMost(size.height)
        val sampleSize = IntSize(size.width.toInt(), minOf(size.height.toInt(), headerHeight + 36.dp.roundToPx()))
        val radius = 18.dp.toPx()
        backdrop.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
        onDrawWithContent {
            if (sampleSize.width <= 0 || sampleSize.height <= 0) {
                drawContent()
            } else {
                content.record {
                    drawRect(background)
                    this@onDrawWithContent.drawContent()
                }
                drawLayer(content)
                backdrop.record(size = sampleSize) { drawLayer(content) }
                clipRect(bottom = clipBottom) { drawLayer(backdrop) }
            }
        }
    }
}

@Composable
internal fun CatalogGrid(
    state: CatalogState, gateway: ReaderGateway, canOpen: Boolean, columns: GridCells,
    autoLoad: Boolean, modifier: Modifier = Modifier, horizontalPadding: Dp = jasmineGutter,
    onReauthenticate: (() -> Unit)? = null, bottomPadding: Dp = 0.dp, topPadding: Dp = 0.dp,
    openingAlbum: Long? = null,
    onOpen: (Long, () -> Unit) -> Unit,
) {
    val empty = state.items.isEmpty()
    val weekly = state.query is CatalogQuery.Weekly
    val discover = autoLoad && !weekly
    val listingAlpha = animateFloatAsState(if (empty) 0f else 1f, tween(150), label = "Catalog reveal")
    if (empty) {
        if (discover && !state.failed && (state.loading || state.hasMore)) {
            if (loadingHasWaited(120)) {
                DiscoverGridSkeleton(modifier, horizontalPadding, topPadding, bottomPadding)
            } else {
                Box(modifier.fillMaxSize())
            }
            return
        }
        Box(modifier.fillMaxWidth().fillMaxHeight().padding(top = topPadding, bottom = bottomPadding), contentAlignment = Alignment.Center) {
            if (discover && state.failed && !state.loginRequired) {
                JasmineRetryIcon("列表加载失败，点击重试") { state.fetch() }
            } else {
                CatalogLoadStatus(state, onReauthenticate)
            }
        }
        return
    }
    val boundCovers = remember(state, state.query) { mutableMapOf<Long, Bitmap>() }
    val returned = remember(state, state.query) { gateway.returnedCovers(state) }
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
                if (shouldCheck && state.items.isNotEmpty()) {
                    val lastVisible = state.gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index }
                    if (lastVisible != null && lastVisible >= state.items.size - 8 && !(weekly && state.failed)) {
                        state.fetch(fromScroll = true)
                    }
                }
                return Velocity.Zero
            }
        }
    }
    // The visible cards have taken their bitmap references by the first completed layout.
    val gridModifier = modifier.fillMaxWidth().graphicsLayer { alpha = listingAlpha.value }
        .onGloballyPositioned { if (returned?.images?.isNotEmpty() == true) gateway.releaseCovers(returned) }
    LazyVerticalGrid(
        columns = columns,
        state = state.gridState,
        modifier = if (autoLoad) gridModifier.nestedScroll(pagingScroll) else gridModifier,
        contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = topPadding + 4.dp, bottom = 18.dp + bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(state.items, key = CatalogItem::id, contentType = { "cover" }) { item ->
            Card(
                modifier = Modifier.clickable(
                    interactionSource = null, indication = null, enabled = canOpen, role = Role.Button,
                ) {
                    onOpen(item.id) {
                        val visibleCovers = mutableMapOf<Long, Bitmap>()
                        for (visible in state.gridState.layoutInfo.visibleItemsInfo) {
                            val id = visible.key as? Long ?: continue
                            boundCovers[id]?.let { visibleCovers[id] = it }
                        }
                        gateway.retainCovers(state, visibleCovers)
                    }
                },
                shape = RoundedCornerShape(9.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
            ) {
                BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(0.79f)) {
                    val onImage: (Bitmap?) -> Unit = remember(state, state.query, item.id) {
                        { bitmap ->
                            if (bitmap == null) boundCovers.remove(item.id)
                            else boundCovers[item.id] = bitmap
                        }
                    }
                    BookCover(
                        item.id, gateway, Modifier.matchParentSize(), fadeIn = true,
                        size = IntSize(constraints.maxWidth, constraints.maxHeight),
                        returnedImage = returned?.images?.get(item.id), onImage = onImage,
                    )
                    if (openingAlbum == item.id && loadingHasWaited(150)) {
                        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center) {
                            JasmineLoadingArc("正在打开${item.title}", 16.dp, delayMillis = 0)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 3.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (item.author.isNotBlank()) Text(item.author, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val retryFooter = state.failed && (!autoLoad || weekly)
        if (state.loading || state.hasMore || retryFooter) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().heightIn(min = 60.dp), contentAlignment = Alignment.Center) {
                    if (discover) {
                        if (state.loading) JasmineLoadingArc("正在加载下一页列表", 16.dp)
                    } else if (state.loading || !autoLoad || retryFooter) {
                        CatalogLoadStatus(state, onReauthenticate)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverGridSkeleton(modifier: Modifier, horizontal: Dp, top: Dp, bottom: Dp) {
    val colors = MaterialTheme.colorScheme
    val pulse = rememberInfiniteTransition(label = "Catalog skeleton").animateFloat(
        initialValue = 0.74f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse), label = "Skeleton opacity",
    )
    val lineHeight = with(LocalDensity.current) { MaterialTheme.typography.labelLarge.lineHeight.toDp() }
    LazyVerticalGrid(
        columns = GridCells.Fixed(4), userScrollEnabled = false,
        modifier = modifier.fillMaxSize().graphicsLayer { alpha = pulse.value }
            .semantics { contentDescription = "正在加载发现列表" },
        contentPadding = PaddingValues(start = horizontal, end = horizontal, top = top + 4.dp, bottom = bottom + 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(12) {
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(0.79f)
                    .background(colors.surfaceContainerHigh, RoundedCornerShape(9.dp)))
                Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 3.dp).height(lineHeight),
                    contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.fillMaxWidth(0.64f).height(8.dp)
                        .background(colors.surfaceContainerHighest, RoundedCornerShape(4.dp)))
                }
            }
        }
    }
}

@Composable
private fun CatalogLoadStatus(state: CatalogState, onReauthenticate: (() -> Unit)?) {
    when {
        state.loading -> JasmineRetryLoading()
        state.loginRequired && onReauthenticate != null -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("收藏需要重新登录", color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onReauthenticate) { Text("重新登录") }
            }
        }
        state.failed -> JasmineRetryButton("列表", onRetry = { state.fetch() })
        state.items.isEmpty() -> Text("暂无结果", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> TextButton(onClick = { state.fetch() }) { Text("加载下一页") }
    }
}
