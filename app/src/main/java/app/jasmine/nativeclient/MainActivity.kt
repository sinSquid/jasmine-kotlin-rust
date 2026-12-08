package app.jasmine.nativeclient

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.draw.blur
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    private val volume = MutableSharedFlow<Int>(extraBufferCapacity = 2)
    private var volumeReads = false

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (volumeReads && (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                volume.tryEmit(if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val preferences = PrivatePreferences(this)
        val readerCache = ReaderCache(cacheDir.resolve("reader"))
        val progress = ReadingProgress(this)
        val offlineStore = OfflineStore(this)
        val fixtureApi = if (BuildConfig.DEBUG) intent.getStringExtra("jasmine_fixture_api") else null
        val fixtureImages = if (BuildConfig.DEBUG) intent.getStringExtra("jasmine_fixture_images") else null

        fun gateway(settings: NetworkSettings, session: AccountSession? = null, useFixtures: Boolean = true) = ReaderGateway(
            readerCache,
            fixtureApi.takeIf { useFixtures } ?: settings.api.ifEmpty { null },
            fixtureImages.takeIf { useFixtures } ?: settings.images.ifEmpty { null },
            settings.proxy.takeIf { it.isNotEmpty() },
            session,
        )
        setContent {
            var settings by remember { mutableStateOf<NetworkSettings?>(null) }
            var account by remember { mutableStateOf<AccountSession?>(null) }
            var showNetwork by remember { mutableStateOf(false) }
            var showAccount by remember { mutableStateOf(false) }
            var reauthenticateFavorites by remember { mutableStateOf(false) }
            var reopenFavorites by remember { mutableStateOf(false) }
            var display by remember { mutableStateOf(DisplaySettings()) }
            var showDisplay by remember { mutableStateOf(false) }
            var readerVisible by remember { mutableStateOf(false) }
            var splash by remember { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(Unit) {
                display = DisplaySettings.decode(preferences.load(DisplaySettings.key))
                splash = display.startupImage?.let { loadStartupImage(it) }
                if (splash != null) delay(220)
                val network = NetworkSettings.decode(preferences.load(NetworkSettings.key))
                account = AccountSession.decode(preferences.load(AccountSession.key))
                settings = network
            }
            val dark = when (display.theme) {
                AppTheme.Auto -> isSystemInDarkTheme()
                AppTheme.Light -> false
                AppTheme.Dark -> true
            }
            SideEffect {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = !dark && !readerVisible
                bars.isAppearanceLightNavigationBars = !dark && !readerVisible
            }
            LaunchedEffect(readerVisible) {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                if (readerVisible) {
                    bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    bars.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    bars.show(WindowInsetsCompat.Type.systemBars())
                }
            }
            JasmineTheme(dark) {
                Scaffold { insets ->
                    val saved = settings
                    if (saved == null) {
                        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.Center) {
                            val bitmap = splash
                            if (bitmap == null) CircularProgressIndicator()
                            else Image(bitmap.asImageBitmap(), contentDescription = "启动图", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        }
                    } else {
                        val reader = remember(saved, account) { gateway(saved, account) }
                        val downloads = remember(saved) { OfflineDownloads(this, offlineStore, saved, fixtureApi, fixtureImages) }
                        key(reader) {
                            ReaderScreen(reader, progress, offlineStore, downloads, display, volume,
                                setVolumeReads = { volumeReads = it }, onReadingChanged = { readerVisible = it },
                                modifier = Modifier.padding(insets), account = account, preferences = preferences, lifecycle = lifecycle,
                                settingsDialogOpen = showNetwork || showAccount || showDisplay,
                                onNetworkSettings = { showNetwork = true },
                                onAccount = { reauthenticateFavorites = false; showAccount = true },
                                onReauthenticateFavorites = { reauthenticateFavorites = true; showAccount = true },
                                reopenFavorites = reopenFavorites,
                                onFavoritesReopened = { reopenFavorites = false },
                                onDisplaySettings = { showDisplay = true })
                        }
                        if (showDisplay) DisplaySettingsDialog(display, { showDisplay = false }) {
                            preferences.save(DisplaySettings.key, it.encode())
                            display = it
                            showDisplay = false
                        }
                        if (showNetwork) NetworkDialog(
                            saved = saved,
                            onClose = { showNetwork = false },
                            loadDirectory = { RouteDirectory.decode(preferences.load(RouteDirectory.key), saved) },
                            saveDirectory = { preferences.save(RouteDirectory.key, it.encode()) },
                            refresh = { gateway(it, useFixtures = false).refreshRoutes() },
                            probe = { network, route -> gateway(network, useFixtures = false).probeRoute(route) },
                            clearCache = readerCache::clear,
                        ) {
                            val changedApi = saved.origin(NetworkRoute.Api) != it.origin(NetworkRoute.Api)
                            if (changedApi) {
                                preferences.saveAll(NetworkSettings.key to it.encode(), AccountSession.key to null)
                                account = null
                            } else {
                                preferences.save(NetworkSettings.key, it.encode())
                            }
                            settings = it
                            showNetwork = false
                        }
                        if (showAccount) AccountDialog(account, { showAccount = false }, login = { username, password ->
                            val session = reader.login(username, password)
                            preferences.save(AccountSession.key, session.encode())
                            reopenFavorites = reauthenticateFavorites
                            account = session
                            showAccount = false
                        }, logout = {
                            preferences.save(AccountSession.key, null)
                            account = null
                            showAccount = false
                        }, reauthenticate = reauthenticateFavorites)
                    }
                }
            }
        }
    }

    private suspend fun loadStartupImage(raw: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(raw)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / sample > 1536 || bounds.outHeight / sample > 2048) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull()
    }
}

@Composable
private fun ReaderScreen(gateway: ReaderGateway, progress: ReadingProgress, offlineStore: OfflineStore, downloads: OfflineDownloads,
    display: DisplaySettings, volume: SharedFlow<Int>, setVolumeReads: (Boolean) -> Unit,
    onReadingChanged: (Boolean) -> Unit, modifier: Modifier, account: AccountSession?, preferences: PrivatePreferences,
    lifecycle: Lifecycle, settingsDialogOpen: Boolean, onNetworkSettings: () -> Unit,
    onAccount: () -> Unit, onReauthenticateFavorites: () -> Unit, reopenFavorites: Boolean,
    onFavoritesReopened: () -> Unit, onDisplaySettings: () -> Unit) {
    var album by remember { mutableStateOf<Album?>(null) }
    var chapter by remember { mutableStateOf<Chapter?>(null) }
    var chapterId by remember { mutableLongStateOf(0) }
    var startPage by remember { mutableIntStateOf(0) }
    var recent by remember { mutableStateOf<ReadingPosition?>(null) }
    var albumPosition by remember { mutableStateOf<ReadingPosition?>(null) }
    var chapterOpenedAt by remember { mutableStateOf(0L) }
    var job by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showBusy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(if (reopenFavorites) MainTab.Library else MainTab.Discover) }
    val checkIn = rememberDailyCheckIn(gateway, account, preferences, lifecycle, tab == MainTab.Settings)
    var showFavorites by remember { mutableStateOf(reopenFavorites) }
    var offline by remember { mutableStateOf<Pair<DownloadEntry, OfflineChapter>?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var moveFolders by remember { mutableStateOf<Pair<Long, List<Pair<Long, String>>>?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var postingComment by remember { mutableStateOf(false) }
    val albumUiState = rememberSaveableStateHolder()
    val handleVolume = (chapter != null || offline != null) && display.volumeKeys
    DisposableEffect(handleVolume) {
        setVolumeReads(handleVolume)
        onDispose { setVolumeReads(false) }
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val catalog = remember(gateway, scope) {
        CatalogState(gateway, scope) { search -> progress.searched(account?.uid, search) }
    }
    val favorites = remember(gateway, scope) { CatalogState(gateway, scope, CatalogQuery.Favorites()) {} }
    LaunchedEffect(favorites) {
        if (showFavorites) {
            favorites.fetch()
            onFavoritesReopened()
        }
    }
    LaunchedEffect(catalog) { catalog.fetch() }
    LaunchedEffect(catalog, tab) {
        if (tab == MainTab.Discover) catalog.refreshDirectory()
    }
    LaunchedEffect(chapter, offline, tab, account?.uid) {
        if (chapter == null && offline == null && tab == MainTab.Library) recent = try {
            progress.recent(account?.uid)
        } catch (_: SQLiteException) { null }
    }
    LaunchedEffect(album?.id, chapter, offline, account?.uid) {
        val currentAlbum = album
        if (currentAlbum != null && chapter == null && offline == null) {
            albumPosition = try {
                progress.forAlbum(account?.uid, currentAlbum.id)
            } catch (_: SQLiteException) { null }
        }
    }
    LaunchedEffect(busy) {
        showBusy = false
        if (busy) {
            delay(140)
            showBusy = true
        }
    }

    fun load(onFailure: (() -> Unit)? = null, action: suspend () -> Unit) {
        val previous = job
        if (previous?.isActive == true) return
        failed = false
        notice = null
        busy = true
        job = scope.launch {
            try {
                action()
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                if (onFailure == null) failed = true else onFailure()
            } finally {
                busy = false
            }
        }
    }

    fun submitDownload(action: suspend () -> Unit) {
        load(
            onFailure = { Toast.makeText(context, "加入下载队列失败，请重试", Toast.LENGTH_SHORT).show() },
        ) {
            action()
            Toast.makeText(context, "已加入下载队列", Toast.LENGTH_SHORT).show()
        }
    }

    fun back() {
        if (postingComment) return
        job?.cancel()
        failed = false
        when {
            offline != null -> offline = null
            chapter != null -> chapter = null
            album != null && !busy -> {
                album?.let { albumUiState.removeState(it.id) }
                album = null
            }
            !busy -> tab = MainTab.Discover
        }
    }

    fun resume(saved: ReadingPosition, openedAlbum: Album? = null) {
        chapterOpenedAt = SystemClock.elapsedRealtime()
        load {
            val downloaded = withContext(Dispatchers.IO) {
                offlineStore.list(account?.uid ?: 0L)
                    .firstOrNull { it.key.album == saved.albumId && it.key.chapter == saved.chapterId && it.state == "ready" }
                    ?.let { it to offlineStore.open(it) }
            }
            if (downloaded != null) {
                if (openedAlbum == null) {
                    tab = MainTab.Library
                    showFavorites = false
                }
                startPage = saved.page
                offline = downloaded
            } else {
                val loadedAlbum = openedAlbum ?: gateway.album(saved.albumId)
                val loadedChapter = gateway.chapter(saved.albumId, saved.chapterId)
                album = loadedAlbum
                chapterId = saved.chapterId
                startPage = saved.page
                chapter = loadedChapter
            }
        }
    }

    fun openWork(id: Long) = load {
        val item = gateway.album(id)
        progress.viewed(account?.uid, item)
        album = item
    }

    moveFolders?.let { (albumId, folders) -> FavoriteMoveDialog(folders, { moveFolders = null }) { folder ->
        moveFolders = null
        load {
            gateway.manageFolder("move", folder = folder, album = albumId)
            favorites.submit(favorites.query)
            notice = "已移动收藏"
        }
    } }

    BackHandler(chapter != null || album != null || offline != null || tab != MainTab.Discover || busy, onBack = ::back)
    val selectedChapter = chapter
    val selectedAlbum = album
    val selectedChapterId = chapterId
    val downloadedChapter = offline
    val overview = selectedAlbum == null && downloadedChapter == null
    val reading = selectedChapter != null || downloadedChapter != null
    DisposableEffect(reading) {
        onReadingChanged(reading)
        onDispose { onReadingChanged(false) }
    }
    val loadingVisible = busy && showBusy
    val screen: @Composable () -> Unit = {
        val blur = if (canBlurBackdrop && (loadingVisible || searchOpen || settingsDialogOpen)) Modifier.blur(18.dp) else Modifier
        Column(modifier.fillMaxSize().then(blur)) {
            Column(Modifier.weight(1f).fillMaxWidth()) {
                if (!overview && !reading) DetailHeader("作品详情", ::back)
                if (failed) Text("加载失败，请重试", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                notice?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.primary) }
                when {
                    downloadedChapter != null -> {
                        val (entry, local) = downloadedChapter
                        ChapterPages(local, local.title, local.files.size, chapterOpenedAt, startPage, display, volume,
                            onBack = ::back, onSettings = onDisplaySettings,
                            loadPage = { index, width -> ReaderGateway.offlinePage(local.files[index], width) }) { page ->
                            progress.save(account?.uid, ReadingPosition(entry.key.album, entry.albumTitle, entry.key.chapter, page))
                        }
                    }
                    overview && tab == MainTab.Library -> {
                        recent?.let { saved ->
                            val colors = MaterialTheme.colorScheme
                            Surface(onClick = { resume(saved) }, enabled = !busy,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = jasmineGutter, vertical = 6.dp),
                                shape = RoundedCornerShape(12.dp), color = colors.surfaceContainerLow,
                                contentColor = colors.onSurface) {
                                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    JasmineIcon(JasmineGlyph.Play, color = colors.primary)
                                    Column(Modifier.weight(1f)) {
                                        Text("继续阅读", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                        Text(saved.albumTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                    }
                                    Text("第 ${saved.page + 1} 页", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        Row(Modifier.selectableGroup().padding(horizontal = jasmineGutter - 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            JasmineTab("离线书架", !showFavorites, onClick = { showFavorites = false })
                            JasmineTab("收藏", showFavorites, onClick = {
                                if (account == null) onAccount()
                                else {
                                    showFavorites = true
                                    if (favorites.items.isEmpty()) favorites.fetch()
                                }
                            })
                        }
                        HorizontalDivider(Modifier.padding(horizontal = jasmineGutter), color = MaterialTheme.colorScheme.outlineVariant)
                        if (showFavorites) {
                            CatalogScreen(favorites, gateway, canOpen = !busy, onOpen = ::openWork,
                                onReauthenticate = onReauthenticateFavorites)
                        } else {
                            OfflineShelf(offlineStore, account?.uid ?: 0L, busy, open = { entry ->
                                load {
                                    val local = withContext(Dispatchers.IO) { offlineStore.open(entry) }
                                    val saved = progress.recent(account?.uid)
                                    startPage = saved?.takeIf { it.albumId == entry.key.album && it.chapterId == entry.key.chapter }?.page ?: 0
                                    chapterOpenedAt = SystemClock.elapsedRealtime()
                                    offline = entry to local
                                }
                            }, retry = { key -> submitDownload { downloads.retry(key) } }, delete = downloads::delete)
                        }
                    }
                    overview && tab == MainTab.History -> {
                        HistoryScreen(progress, account?.uid, onAlbum = ::openWork, onSearch = { entry ->
                            catalog.submit(CatalogQuery.Search(entry.query, entry.field, entry.order))
                            tab = MainTab.Discover
                        }, onResume = ::resume)
                    }
                    selectedChapter != null && selectedAlbum != null -> ChapterPages(selectedChapter, selectedChapter.title,
                        selectedChapter.pageCount, chapterOpenedAt, startPage, display, volume,
                        onBack = ::back, onSettings = onDisplaySettings,
                        loadPage = { index, width -> gateway.page(selectedChapter, index, width) }) { page ->
                        try {
                            progress.save(account?.uid, ReadingPosition(selectedAlbum.id, selectedAlbum.title, selectedChapterId, page))
                        } catch (error: SQLiteException) {
                            Log.w("JasmineReader", "Unable to save reading progress", error)
                        }
                    }
                    selectedAlbum != null -> albumUiState.SaveableStateProvider(selectedAlbum.id) {
                        val saved = albumPosition?.takeIf { position ->
                            position.albumId == selectedAlbum.id && selectedAlbum.chapters.any { it.id == position.chapterId }
                        }
                        AlbumScreen(selectedAlbum, gateway, enabled = !busy, account = account,
                        onResume = saved?.let { position -> { resume(position, selectedAlbum) } },
                        onPostingChanged = { postingComment = it },
                        onChapter = { item ->
                            chapterOpenedAt = SystemClock.elapsedRealtime()
                            load {
                                val loaded = gateway.chapter(selectedAlbum.id, item.id)
                                chapterId = item.id
                                startPage = 0
                                chapter = loaded
                            }
                        }, onDownload = { chapters ->
                            submitDownload { downloads.enqueue(account?.uid, selectedAlbum, chapters) }
                        }, onFavorite = {
                            load {
                                album = selectedAlbum.copy(favorite = gateway.toggleFavorite(selectedAlbum.id))
                                favorites.submit(favorites.query)
                            }
                        }, onMove = {
                            load { moveFolders = selectedAlbum.id to gateway.catalog(CatalogQuery.Favorites(), 1).folders }
                        })
                    }
                    tab == MainTab.Settings -> {
                        LazyColumn(contentPadding = PaddingValues(horizontal = jasmineGutter, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            item {
                                SettingsGroup("账号") {
                                    SettingsRow(if (account == null) "登录账号" else "账号", account?.username ?: "管理收藏",
                                        JasmineGlyph.Account, !busy, onAccount)
                                    HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                    DailyCheckInCard(checkIn)
                                }
                            }
                            item {
                                SettingsGroup("应用") {
                                    SettingsRow("网络设置", "API 与图源线路、阅读缓存", JasmineGlyph.Network, !busy, onNetworkSettings)
                                    HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                    SettingsRow("应用与阅读设置", "主题、阅读模式与音量键", JasmineGlyph.Settings, !busy, onDisplaySettings)
                                }
                            }
                        }
                    }
                    else -> {
                        CatalogScreen(catalog, gateway, canOpen = !busy,
                            onSearch = { searchOpen = true }, onOpen = ::openWork)
                    }
                }
            }
            if (overview) MainNavigation(tab, enabled = !busy) { selected ->
                failed = false
                notice = null
                tab = selected
            }
        }
    }
    val content: @Composable () -> Unit = {
        Box {
            screen()
            if (loadingVisible) JasmineLoadingOverlay()
        }
    }
    if (reading) JasmineTheme(true) { Surface(color = MaterialTheme.colorScheme.background, content = content) }
    else content()

    if (searchOpen) {
        DiscoverSearch(progress, account?.uid, catalog.query as? CatalogQuery.Search,
            directory = catalog.directory, directoryFailed = catalog.directoryFailed,
            onRetryDirectory = catalog::refreshDirectory,
            onDismiss = { searchOpen = false }, onSearch = {
                catalog.submit(it)
                searchOpen = false
            })
    }
}

@Composable
private fun ChapterPages(source: Any, title: String, pageCount: Int, openedAt: Long, startPage: Int,
    display: DisplaySettings, volume: SharedFlow<Int>, onBack: () -> Unit, onSettings: () -> Unit,
    loadPage: suspend (Int, Int) -> ReaderPage, onPosition: suspend (Int) -> Unit) {
    val firstFrame = remember(source) { AtomicBoolean(false) }
    val initialPage = remember(source) { startPage.coerceIn(0, pageCount - 1) }
    var visiblePage by remember(source) { mutableIntStateOf(initialPage) }
    var zoom by remember(source, display.layout, display.direction) { mutableStateOf<ReaderZoom?>(null) }
    var showControls by remember(source) { mutableStateOf(false) }
    var viewportOrigin by remember { mutableStateOf(Offset.Zero) }
    var stripZoom by remember(source, display.layout, display.direction) { mutableFloatStateOf(1f) }
    var panX by remember(source, display.layout, display.direction) { mutableFloatStateOf(0f) }

    fun readerBack() {
        when {
            zoom != null -> zoom = null
            stripZoom > 1f -> { stripZoom = 1f; panX = 0f }
            showControls -> showControls = false
            else -> onBack()
        }
    }
    BackHandler(onBack = ::readerBack)
    suspend fun reportPosition(index: Int) {
        visiblePage = index
        onPosition(index)
    }
    val toggleControls: (Offset, Int) -> Unit = { anchor, width ->
        if (anchor.x in width * 0.2f..width * 0.8f) showControls = !showControls
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().onGloballyPositioned { viewportOrigin = it.positionInRoot() }
            .pointerInput(source) {
                detectTapGestures { toggleControls(it, size.width) }
            },
    ) {
        val widthPx = with(LocalDensity.current) { maxWidth.roundToPx().coerceAtLeast(1) }
        val vertical = display.direction == ReaderDirection.Vertical
        val reverse = display.direction == ReaderDirection.RightToLeft
        val batch = if (display.layout == ReaderLayout.Spread) 2 else 1
        val pagerMode = display.layout == ReaderLayout.Gallery || display.layout == ReaderLayout.Spread
        val viewport = with(LocalDensity.current) { IntSize(maxWidth.roundToPx(), maxHeight.roundToPx()) }
        LaunchedEffect(viewport) { if (zoom?.viewport != viewport) zoom = null }

        fun zoomPage(page: ReaderPage, index: Int, origin: Offset, scale: Float,
            anchor: Offset, pan: Offset, factor: Float) {
            if (viewport.width <= 0 || viewport.height <= 0) return
            val active = zoom?.takeIf { it.index == index }
                ?: ReaderZoom(page, index, viewport, scale, origin - viewportOrigin)
            zoom = active.takeIf { it.apply(anchor - viewportOrigin, pan, factor) }
        }
        val zoomable = display.layout == ReaderLayout.ZoomScroll
        val transformation = rememberTransformableState { zoomChange, pan, _ ->
            stripZoom = (stripZoom * zoomChange).coerceIn(1f, 3f)
            val limit = widthPx * (stripZoom - 1f) / 2f
            panX = (panX + pan.x).coerceIn(-limit, limit)
        }
        val strip = if (zoomable) Modifier.transformable(transformation, canPan = { delta ->
            stripZoom > 1f && kotlin.math.abs(delta.x) > kotlin.math.abs(delta.y)
        }) else Modifier

        val cell: @Composable (Int, Modifier, Boolean) -> Unit = { index, modifier, fitWindow ->
            PageCell(source, index, (widthPx / batch).coerceAtLeast(1), loadPage, modifier,
                fitWindow, stripZoom, panX, allowPinch = !zoomable,
                onTap = { toggleControls(it - viewportOrigin, viewport.width) },
                onShowControls = { showControls = !showControls },
                onZoom = { page, origin, scale, anchor, pan, factor ->
                    zoomPage(page, index, origin, scale, anchor, pan, factor)
                },
                onDraw = {
                    if (BuildConfig.DEBUG && index == initialPage && firstFrame.compareAndSet(false, true)) {
                        Log.d("JasmineReader", "First page drawn in ${SystemClock.elapsedRealtime() - openedAt} ms")
                    }
                })
        }
        key(display.layout, display.direction) {
            val pageAtEntry = remember { visiblePage.coerceIn(0, pageCount - 1) }
            if (pagerMode) {
                val groupCount = (pageCount + batch - 1) / batch
                val pages = rememberPagerState(initialPage = pageAtEntry / batch) { groupCount }
                LaunchedEffect(source, pages) { snapshotFlow { pages.settledPage }.collect { reportPosition(it * batch) } }
                LaunchedEffect(source, pages, volume) {
                    volume.collect { delta ->
                        zoom = null
                        pages.scrollToPage((pages.currentPage + delta).coerceIn(0, groupCount - 1))
                    }
                }
                val group: @Composable (Int) -> Unit = { index ->
                    Row(Modifier.fillMaxSize()) {
                        val groupPages = (index * batch until minOf((index + 1) * batch, pageCount)).toList()
                        for (page in if (reverse) groupPages.reversed() else groupPages) {
                            cell(page, Modifier.weight(1f).fillMaxHeight(), true)
                        }
                    }
                }
                if (vertical) VerticalPager(pages, Modifier.fillMaxSize(), userScrollEnabled = zoom == null) { group(it) }
                else HorizontalPager(pages, Modifier.fillMaxSize(), reverseLayout = reverse, userScrollEnabled = zoom == null) { group(it) }
            } else {
                val position = rememberLazyListState(initialFirstVisibleItemIndex = pageAtEntry)
                LaunchedEffect(source, position) { snapshotFlow { position.firstVisibleItemIndex.coerceAtMost(pageCount - 1) }.collect { reportPosition(it) } }
                LaunchedEffect(source, position, volume) {
                    volume.collect { delta ->
                        zoom = null
                        position.scrollToItem((position.firstVisibleItemIndex + delta).coerceIn(0, pageCount - 1))
                    }
                }
                if (vertical) {
                    var lastPageHeight by remember(source, widthPx) { mutableIntStateOf(0) }
                    val bottomPadding = with(LocalDensity.current) { (maxHeight.roundToPx() - lastPageHeight).coerceAtLeast(0).toDp() }
                    LazyColumn(state = position, contentPadding = PaddingValues(bottom = bottomPadding),
                        modifier = strip, userScrollEnabled = zoom == null) {
                        items(pageCount) { index ->
                            val sizeModifier = if (index == pageCount - 1) Modifier.onSizeChanged { lastPageHeight = it.height } else Modifier
                            cell(index, sizeModifier, false)
                        }
                    }
                } else {
                    val pageWidth = maxWidth
                    LazyRow(state = position, reverseLayout = reverse, modifier = strip.fillMaxSize(), userScrollEnabled = zoom == null) {
                        items(pageCount) { index -> cell(index, Modifier.width(pageWidth).fillMaxHeight(), true) }
                    }
                }
            }
        }
        zoom?.let { active ->
            ZoomedReaderPage(active, Modifier.matchParentSize().semantics {
                contentDescription = "第 ${active.index + 1} 页，已放大"
                onClick("切换阅读工具栏") { showControls = !showControls; true }
            }, onTap = { toggleControls(it, viewport.width) }, onReset = { zoom = null })
        }
        if (showControls) {
            val colors = MaterialTheme.colorScheme
            JasmineGlass(Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    BackIcon { if (zoom != null || stripZoom > 1f) readerBack() else onBack() }
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            JasmineGlass(Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("${visiblePage + 1} / $pageCount", Modifier.weight(1f),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                    IconButton(onClick = onSettings) {
                        JasmineIcon(JasmineGlyph.Settings, Modifier.semantics { contentDescription = "阅读设置" })
                    }
                }
            }
        }
    }
}

private sealed interface PageDisplay {
    data object Loading : PageDisplay
    data object Failed : PageDisplay
    data class Ready(val page: ReaderPage) : PageDisplay
}

@Composable
private fun PageCell(
    source: Any,
    index: Int,
    widthPx: Int,
    loadPage: suspend (Int, Int) -> ReaderPage,
    modifier: Modifier,
    fitWindow: Boolean,
    zoom: Float,
    panX: Float,
    allowPinch: Boolean,
    onTap: (Offset) -> Unit,
    onShowControls: () -> Unit,
    onZoom: (ReaderPage, Offset, Float, Offset, Offset, Float) -> Unit,
    onDraw: () -> Unit,
) {
    var attempt by remember(source, index) { mutableIntStateOf(0) }
    val state by produceState<PageDisplay>(PageDisplay.Loading, source, index, widthPx, attempt) {
        value = PageDisplay.Loading
        value = try {
            PageDisplay.Ready(loadPage(index, widthPx))
        } catch (canceled: CancellationException) {
            throw canceled
        } catch (_: Exception) {
            PageDisplay.Failed
        }
    }
    when (val item = state) {
        PageDisplay.Loading -> Box(if (fitWindow) modifier else modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        PageDisplay.Failed -> Box(if (fitWindow) modifier else modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
            TextButton(onClick = { attempt++ }) { Text("第 ${index + 1} 页加载失败，重试") }
        }
        is PageDisplay.Ready -> {
            val page = item.page
            val aspect = page.width.toFloat() / page.height
            val base = if (fitWindow) modifier else modifier.fillMaxWidth().aspectRatio(aspect / zoom)
            var coordinates by remember(page) { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
            val latestTap by rememberUpdatedState(onTap)
            val latestZoom by rememberUpdatedState(onZoom)
            val latestScale by rememberUpdatedState(zoom)
            val latestPan by rememberUpdatedState(panX)

            fun changeZoom(anchor: Offset, pan: Offset, factor: Float) {
                val layout = coordinates?.takeIf { it.isAttached } ?: return
                val size = layout.size
                if (size.width == 0 || size.height == 0) return
                val fitWidth = size.width.toFloat() / page.width
                val scale = (if (fitWindow) minOf(fitWidth, size.height.toFloat() / page.height) else fitWidth) * latestScale
                val position = layout.positionInRoot()
                val origin = position + Offset(
                    (size.width - page.width * scale) / 2f + latestPan,
                    (size.height - page.height * scale) / 2f,
                )
                latestZoom(page, origin, scale, position + anchor, pan, factor)
            }

            val pinch = if (allowPinch) Modifier.readerPinch(page, ::changeZoom) else Modifier
            BoxWithConstraints(
                base.clipToBounds().onGloballyPositioned { coordinates = it }
                    .then(pinch).pointerInput(page, fitWindow) {
                        detectTapGestures(
                            onTap = { anchor -> coordinates?.takeIf { it.isAttached }?.let { latestTap(it.positionInRoot() + anchor) } },
                            onDoubleTap = { anchor -> changeZoom(anchor, Offset.Zero, 2f) },
                        )
                    }.semantics { onClick("切换阅读工具栏") { onShowControls(); true } },
                contentAlignment = Alignment.Center,
            ) {
                val imageModifier = if (fitWindow) Modifier.fillMaxSize() else Modifier.requiredWidth(maxWidth * zoom).fillMaxHeight()
                Image(
                    bitmap = page.bitmap.asImageBitmap(),
                    contentDescription = "第 ${index + 1} 页，漫画图片",
                    contentScale = if (fitWindow) ContentScale.Fit else ContentScale.FillBounds,
                    modifier = imageModifier.graphicsLayer {
                        if (fitWindow) { scaleX = zoom; scaleY = zoom }
                        translationX = panX
                    }.drawWithContent { drawContent(); onDraw() },
                )
            }
        }
    }
}
