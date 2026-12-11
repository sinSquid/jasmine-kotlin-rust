package app.jasmine.nativeclient

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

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
            var loginStatus by remember { mutableStateOf(LoginStatus.SignedOut) }
            var showNetwork by remember { mutableStateOf(false) }
            var showAccount by remember { mutableStateOf(false) }
            var reauthenticateFavorites by remember { mutableStateOf(false) }
            var reopenFavorites by remember { mutableStateOf(false) }
            var display by remember { mutableStateOf(DisplaySettings()) }
            var preload by remember { mutableStateOf(ReaderPreload()) }
            var showDisplay by remember { mutableStateOf(false) }
            var readerVisible by remember { mutableStateOf(false) }
            var splash by remember { mutableStateOf<Bitmap?>(null) }
            val accountScope = rememberCoroutineScope()

            suspend fun validateLogin(reader: ReaderGateway, checkedAccount: AccountSession) {
                val result = try {
                    reader.validateSession()
                    LoginStatus.Authenticated
                } catch (canceled: CancellationException) {
                    throw canceled
                } catch (failure: ApiFailure) {
                    if (failure.loginRejected) LoginStatus.Expired else LoginStatus.Unverified
                } catch (_: Exception) {
                    LoginStatus.Unverified
                }
                if (account === checkedAccount && loginStatus == LoginStatus.Checking) loginStatus = result
            }

            LaunchedEffect(Unit) {
                display = DisplaySettings.decode(preferences.load(DisplaySettings.key))
                preload = ReaderPreload.decode(preferences.load(ReaderPreload.key))
                splash = display.startupImage?.let { loadStartupImage(it) }
                if (splash != null) delay(220)
                val network = NetworkSettings.decode(preferences.load(NetworkSettings.key))
                val cachedAccount = AccountSession.decode(preferences.load(AccountSession.key))
                account = cachedAccount
                loginStatus = if (cachedAccount == null) LoginStatus.SignedOut else LoginStatus.Checking
                settings = network
                if (cachedAccount != null) validateLogin(gateway(network, cachedAccount), cachedAccount)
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
                            if (bitmap == null) JasmineLoadingLine("正在启动", width = 44.dp)
                            else Image(bitmap.asImageBitmap(), contentDescription = "启动图", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        }
                    } else {
                        val currentAccount = account
                        val reader = remember(saved, currentAccount) { gateway(saved, currentAccount) }
                        val downloads = remember(saved) { OfflineDownloads(this, offlineStore, saved, fixtureApi, fixtureImages) }
                        key(reader) {
                            DisposableEffect(reader) { onDispose { reader.releaseCovers() } }
                            ReaderScreen(reader, progress, offlineStore, downloads, display, volume,
                                preload = preload, onPreloadChanged = { preload = it },
                                setVolumeReads = { volumeReads = it }, onReadingChanged = { readerVisible = it },
                                insets = insets, account = currentAccount, loginStatus = loginStatus,
                                preferences = preferences, lifecycle = lifecycle,
                                onNetworkSettings = { showNetwork = true },
                                onAccount = {
                                    if (loginStatus == LoginStatus.Unverified && currentAccount != null) {
                                        loginStatus = LoginStatus.Checking
                                        accountScope.launch { validateLogin(reader, currentAccount) }
                                    } else {
                                        reauthenticateFavorites = false
                                        showAccount = true
                                    }
                                },
                                onSessionExpired = {
                                    if (account === currentAccount && currentAccount != null) loginStatus = LoginStatus.Expired
                                },
                                onSessionValidated = {
                                    if (account === currentAccount && loginStatus == LoginStatus.Unverified) {
                                        loginStatus = LoginStatus.Authenticated
                                    }
                                },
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
                                loginStatus = LoginStatus.SignedOut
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
                            loginStatus = LoginStatus.Authenticated
                            showAccount = false
                        }, logout = {
                            preferences.save(AccountSession.key, null)
                            account = null
                            loginStatus = LoginStatus.SignedOut
                            showAccount = false
                        }, reauthenticate = reauthenticateFavorites || loginStatus == LoginStatus.Expired)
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
    preload: ReaderPreload, onPreloadChanged: (ReaderPreload) -> Unit,
    onReadingChanged: (Boolean) -> Unit, insets: PaddingValues, account: AccountSession?, loginStatus: LoginStatus,
    preferences: PrivatePreferences,
    lifecycle: Lifecycle, onNetworkSettings: () -> Unit,
    onAccount: () -> Unit, onSessionExpired: () -> Unit, onSessionValidated: () -> Unit,
    onReauthenticateFavorites: () -> Unit, reopenFavorites: Boolean,
    onFavoritesReopened: () -> Unit, onDisplaySettings: () -> Unit) {
    var album by remember { mutableStateOf<Album?>(null) }
    var chapter by remember { mutableStateOf<Chapter?>(null) }
    var preparedFirstPage by remember { mutableStateOf<Pair<Any, ReaderPage>?>(null) }
    var chapterId by remember { mutableLongStateOf(0) }
    var startPage by remember { mutableIntStateOf(0) }
    var recent by remember { mutableStateOf<ReadingPosition?>(null) }
    var albumPosition by remember { mutableStateOf<ReadingPosition?>(null) }
    var chapterOpenedAt by remember { mutableStateOf(0L) }
    var job by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showBusy by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(if (reopenFavorites) MainTab.Library else MainTab.Discover) }
    val checkIn = rememberDailyCheckIn(gateway, account.takeIf { loginStatus == LoginStatus.Authenticated },
        preferences, lifecycle, tab == MainTab.Settings)
    var showFavorites by remember { mutableStateOf(reopenFavorites) }
    var manageFolders by remember { mutableStateOf(false) }
    var openingFavorite by remember { mutableStateOf<Long?>(null) }
    var offline by remember { mutableStateOf<Pair<DownloadEntry, OfflineChapter>?>(null) }
    var moveFolders by remember { mutableStateOf<Pair<Long, List<Pair<Long, String>>>?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var postingComment by remember { mutableStateOf(false) }
    val albumUiState = rememberSaveableStateHolder()
    val offlineShelfUiState = rememberSaveableStateHolder()
    val handleVolume = (chapter != null || offline != null) && display.volumeKeys
    DisposableEffect(handleVolume) {
        setVolumeReads(handleVolume)
        onDispose { setVolumeReads(false) }
    }
    val scope = rememberCoroutineScope()
    val toast = remember { JasmineToastState() }
    val favoriteRequests = remember(gateway) { mutableSetOf<Long>() }
    val recentFavoriteTaps = remember(gateway) { mutableMapOf<Long, Long>() }
    var favoritesNeedRefresh by remember(gateway) { mutableStateOf(false) }
    val catalog = remember(gateway, scope) {
        CatalogState(gateway, scope, onError = { toast.show(it, ToastTone.Failure) }) { search ->
            progress.searched(account?.uid, search)
        }
    }
    val favorites = remember(gateway, scope) {
        CatalogState(gateway, scope, CatalogQuery.Favorites(), onError = { toast.show(it, ToastTone.Failure) }) {}
    }
    LaunchedEffect(favorites) {
        if (showFavorites) {
            favorites.fetch()
            onFavoritesReopened()
        }
    }
    LaunchedEffect(favorites.loginRequired) {
        if (favorites.loginRequired) onSessionExpired()
    }
    LaunchedEffect(tab, showFavorites, album?.id, offline, favoritesNeedRefresh) {
        if (tab == MainTab.Library && showFavorites && album == null && offline == null && favoritesNeedRefresh) {
            favoritesNeedRefresh = false
            favorites.submit(favorites.query)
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
    LaunchedEffect(chapter, offline) {
        val prepared = preparedFirstPage
        if (prepared != null && prepared.first !== (offline?.second ?: chapter)) preparedFirstPage = null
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
            delay(150)
            showBusy = true
        }
    }

    fun load(onFailure: (() -> Unit)? = null, action: suspend () -> Unit) {
        val previous = job
        if (previous?.isActive == true) return
        busy = true
        job = scope.launch {
            try {
                action()
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                if (onFailure == null) toast.show("加载失败，请重试", ToastTone.Failure) else onFailure()
            } finally {
                busy = false
                openingFavorite = null
            }
        }
    }

    fun toggleFavorite(albumId: Long) {
        if (loginStatus == LoginStatus.Expired || loginStatus == LoginStatus.Checking) {
            if (loginStatus == LoginStatus.Expired) toast.show("登录已失效，请重新登录")
            return
        }
        val now = SystemClock.elapsedRealtime()
        recentFavoriteTaps.entries.removeAll { now - it.value >= 400L }
        if (albumId in recentFavoriteTaps || !favoriteRequests.add(albumId)) return
        recentFavoriteTaps[albumId] = now
        scope.launch {
            try {
                val favorite = gateway.toggleFavorite(albumId)
                album?.takeIf { it.id == albumId }?.let { album = it.copy(favorite = favorite) }
                favoritesNeedRefresh = true
                onSessionValidated()
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (failure: ApiFailure) {
                if (failure.loginRejected) onSessionExpired()
                val message = when {
                    failure.loginRejected -> "登录已失效，请重新登录"
                    failure.rateLimited -> "收藏操作过于频繁，请稍后再试"
                    failure.kind == "timeout" -> "收藏请求超时，请核对收藏状态"
                    failure.kind == "connection" || failure.kind == "network" -> "收藏失败，API 线路连接异常"
                    failure.kind == "response" -> "收藏接口返回异常"
                    failure.kind == "http" && failure.code != null && failure.code in 500L..599L -> "收藏服务暂不可用"
                    else -> failure.code?.let { "收藏失败（错误码 $it）" } ?: "收藏失败，请重试"
                }
                toast.show(message, ToastTone.Failure)
            } catch (_: Exception) {
                toast.show("收藏失败，请重试", ToastTone.Failure)
            } finally {
                favoriteRequests.remove(albumId)
            }
        }
    }

    fun submitDownload(action: suspend () -> Unit) {
        load(
            onFailure = { toast.show("加入下载队列失败，请重试", ToastTone.Failure) },
        ) {
            action()
            toast.show("已加入下载队列", ToastTone.Success)
        }
    }

    fun back() {
        if (postingComment) return
        job?.cancel()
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

    suspend fun openReadingPosition(saved: ReadingPosition, openedAlbum: Album? = null) {
        chapterOpenedAt = SystemClock.elapsedRealtime()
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
            coroutineContext.ensureActive()
            album = loadedAlbum
            chapterId = saved.chapterId
            startPage = saved.page
            chapter = loadedChapter
        }
    }

    fun resume(saved: ReadingPosition) = load { openReadingPosition(saved) }

    fun openWork(id: Long, beforeOpen: () -> Unit = {}) = load {
        val item = gateway.album(id)
        progress.viewed(account?.uid, item)
        beforeOpen()
        album = item
    }

    suspend fun openChapter(work: Album, target: ChapterLink, firstPageWidth: Int? = null) {
        val openedAt = SystemClock.elapsedRealtime()
        val loaded = gateway.chapter(work.id, target.id)
        val firstPage = firstPageWidth?.let { gateway.page(loaded, 0, it) }
        coroutineContext.ensureActive()
        preparedFirstPage = firstPage?.let { loaded to it }
        chapterOpenedAt = openedAt
        chapterId = target.id
        startPage = 0
        chapter = loaded
    }

    moveFolders?.let { (albumId, folders) -> FavoriteMoveDialog(folders, { moveFolders = null }) { folder ->
        moveFolders = null
        load {
            gateway.manageFolder("move", folder = folder, album = albumId)
            favorites.submit(favorites.query)
            toast.show("已移动收藏", ToastTone.Success)
        }
    } }
    if (manageFolders) FavoriteFolderManager(favorites.folders, { manageFolders = false }, favorites::manageFolder)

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
    val loadingVisible = busy && showBusy && openingFavorite == null
    val discoverUnderStatusBar = overview && tab == MainTab.Discover
    val topInset = insets.calculateTopPadding()
    val bottomInset = insets.calculateBottomPadding()
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    var navigationHeight by remember(bottomInset, density) { mutableStateOf(mainNavigationRowHeight + 1.dp + bottomInset) }
    val navigationGlass = rememberNavigationGlassBackdrop()
    val modalBlur = LocalJasmineModalBackdrop.current?.radius ?: 0.dp
    val screen: @Composable () -> Unit = {
        val blurRadius = maxOf(modalBlur, if (loadingVisible) 18.dp else 0.dp)
        val blur = if (canBlurBackdrop && blurRadius > 0.dp) Modifier.blur(blurRadius) else Modifier
        val pageInsets = if (reading) Modifier else Modifier.padding(
            start = insets.calculateStartPadding(direction), top = if (discoverUnderStatusBar) 0.dp else topInset,
            end = insets.calculateEndPadding(direction),
        )
        Box(Modifier.fillMaxSize().then(pageInsets).then(blur)) {
            val contentBottom = when {
                reading -> Modifier
                overview -> navigationBackdrop(navigationHeight, navigationGlass)
                else -> Modifier.padding(bottom = bottomInset)
            }
            Column(Modifier.fillMaxSize().then(contentBottom)) {
                if (!overview && !reading) BackIcon(::back)
                when {
                    downloadedChapter != null -> {
                        val (entry, local) = downloadedChapter
                        val siblings by produceState(emptyList<DownloadEntry>(), entry.key.account, entry.key.album) {
                            value = try {
                                withContext(Dispatchers.IO) {
                                    offlineStore.list(entry.key.account)
                                        .filter { it.key.album == entry.key.album && it.state == "ready" }
                                }
                            } catch (_: SQLiteException) {
                                emptyList()
                            }
                        }
                        val chapters = remember(siblings) {
                            siblings.map { ChapterLink(it.key.chapter, it.chapterTitle) }
                        }
                        ChapterPages(local, local.title, local.files.size, chapterOpenedAt, startPage, display, volume,
                            onBack = ::back, onSettings = onDisplaySettings,
                            chapters = chapters, currentChapterId = entry.key.chapter, canSwitch = !busy,
                            onChapter = { target, width ->
                                val next = siblings.first { it.key.chapter == target.id }
                                val openedAt = SystemClock.elapsedRealtime()
                                val loaded = withContext(Dispatchers.IO) { offlineStore.open(next) }
                                val firstPage = ReaderGateway.offlinePage(loaded.files.first(), width)
                                coroutineContext.ensureActive()
                                preparedFirstPage = loaded to firstPage
                                chapterOpenedAt = openedAt
                                startPage = 0
                                offline = next to loaded
                            },
                            loadPage = { index, width ->
                                val prepared = preparedFirstPage?.takeIf { index == 0 && it.first === local }
                                prepared?.second ?: ReaderGateway.offlinePage(local.files[index], width)
                            }, pageSize = { index -> local.files[index].let { IntSize(it.width, it.height) } }) { page ->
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
                                    BookCover(saved.albumId, gateway, Modifier.width(40.dp).height(52.dp), size = IntSize(160, 210))
                                    Text(saved.albumTitle, Modifier.weight(1f), maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                    Text("第 ${saved.page + 1} 页", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = jasmineGutter - 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            JasmineTab("离线书架", !showFavorites, onClick = { showFavorites = false })
                            JasmineTab("收藏", showFavorites, onClick = {
                                if (account == null) onAccount()
                                else if (loginStatus == LoginStatus.Expired) onReauthenticateFavorites()
                                else if (loginStatus != LoginStatus.Checking) {
                                    showFavorites = true
                                    if (favorites.items.isEmpty() && !favoritesNeedRefresh) favorites.fetch()
                                }
                            })
                            if (showFavorites) {
                                Spacer(Modifier.weight(1f))
                                ShelfIconButton(JasmineGlyph.FolderManage, "管理收藏夹", !busy && !favorites.loginRequired) {
                                    manageFolders = true
                                }
                            }
                        }
                        HorizontalDivider(Modifier.padding(horizontal = jasmineGutter), color = MaterialTheme.colorScheme.outlineVariant)
                        if (showFavorites) {
                            CatalogScreen(favorites, gateway, canOpen = !busy, bottomPadding = navigationHeight,
                                openingAlbum = openingFavorite, onOpen = { id, beforeOpen ->
                                    if (!busy) {
                                        openingFavorite = id
                                        openWork(id, beforeOpen)
                                    }
                                },
                                onReauthenticate = onReauthenticateFavorites)
                        } else {
                            val shelfAccount = account?.uid ?: 0L
                            offlineShelfUiState.SaveableStateProvider(shelfAccount) {
                                OfflineShelf(offlineStore, gateway, shelfAccount, busy, open = { entry ->
                                    load {
                                        val local = withContext(Dispatchers.IO) { offlineStore.open(entry) }
                                        val saved = progress.recent(account?.uid)
                                        startPage = saved?.takeIf { it.albumId == entry.key.album && it.chapterId == entry.key.chapter }?.page ?: 0
                                        chapterOpenedAt = SystemClock.elapsedRealtime()
                                        offline = entry to local
                                    }
                                }, openDetails = { openWork(it) },
                                    retry = { key -> submitDownload { downloads.retry(key) } }, delete = downloads::delete,
                                    bottomPadding = navigationHeight)
                            }
                        }
                    }
                    overview && tab == MainTab.History -> {
                        HistoryScreen(progress, account?.uid, onAlbum = { openWork(it) }, onSearch = { entry ->
                            catalog.submit(CatalogQuery.Search(entry.query, entry.field, entry.order))
                            tab = MainTab.Discover
                        }, onResume = ::resume, bottomPadding = navigationHeight)
                    }
                    selectedChapter != null && selectedAlbum != null -> {
                        ChapterPages(selectedChapter, selectedChapter.title,
                            selectedChapter.pageCount, chapterOpenedAt, startPage, display, volume,
                            onBack = ::back, onSettings = onDisplaySettings,
                            chapters = selectedAlbum.chapters, currentChapterId = selectedChapterId, canSwitch = !busy,
                            onChapter = { target, width -> openChapter(selectedAlbum, target, width) },
                            loadPage = { pageIndex, width ->
                                val prepared = preparedFirstPage?.takeIf { pageIndex == 0 && it.first === selectedChapter }
                                prepared?.second ?: gateway.page(selectedChapter, pageIndex, width)
                            }, preload = preload, preloadPage = { index -> gateway.preloadPage(selectedChapter, index) }) { page ->
                            try {
                                progress.save(account?.uid, ReadingPosition(selectedAlbum.id, selectedAlbum.title, selectedChapterId, page))
                            } catch (error: SQLiteException) {
                                Log.w("JasmineReader", "Unable to save reading progress", error)
                            }
                        }
                    }
                    selectedAlbum != null -> albumUiState.SaveableStateProvider(selectedAlbum.id) {
                        val saved = albumPosition?.takeIf { position ->
                            position.albumId == selectedAlbum.id && selectedAlbum.chapters.any { it.id == position.chapterId }
                        }
                        AlbumScreen(selectedAlbum, gateway, enabled = !busy, account = account,
                        onResume = saved?.let { position -> { openReadingPosition(position, selectedAlbum) } },
                        onPostingChanged = { postingComment = it },
                        onChapter = { openChapter(selectedAlbum, it) }, onDownload = { chapters ->
                            submitDownload { downloads.enqueue(account?.uid, selectedAlbum, chapters) }
                        }, onFavorite = { toggleFavorite(selectedAlbum.id) }, onMove = {
                            load { moveFolders = selectedAlbum.id to gateway.catalog(CatalogQuery.Favorites(), 1).folders }
                        }, onSearchTerm = { term, field ->
                            albumUiState.removeState(selectedAlbum.id)
                            album = null
                            tab = MainTab.Discover
                            catalog.submit(CatalogQuery.Search(term.trim().take(200), field, catalog.query.order))
                        })
                    }
                    tab == MainTab.Settings -> {
                        LazyColumn(contentPadding = PaddingValues(start = jasmineGutter, end = jasmineGutter,
                            top = 6.dp, bottom = 6.dp + navigationHeight),
                            verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            item {
                                SettingsGroup("账号") {
                                    val detail = when (loginStatus) {
                                        LoginStatus.Unverified -> listOfNotNull(account?.username, "点击重试").joinToString(" · ")
                                        LoginStatus.SignedOut -> "管理收藏"
                                        else -> account?.username.orEmpty()
                                    }
                                    SettingsRow(loginStatus.label, detail, JasmineGlyph.Account,
                                        !busy && loginStatus != LoginStatus.Checking,
                                        waiting = "正在验证登录".takeIf { loginStatus == LoginStatus.Checking },
                                        onClick = onAccount)
                                    HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                    DailyCheckInCard(checkIn)
                                }
                            }
                            item {
                                SettingsGroup("应用") {
                                    SettingsRow("网络设置", "API 与图源线路、阅读缓存", JasmineGlyph.Network, !busy, onClick = onNetworkSettings)
                                    HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                    SettingsRow("应用与阅读设置", "主题、阅读模式与音量键", JasmineGlyph.Settings, !busy, onClick = onDisplaySettings)
                                }
                            }
                            item {
                                ReaderPreloadSettings(preload, enabled = !busy) { selected ->
                                    load(onFailure = { toast.show("预加载设置保存失败", ToastTone.Failure) }) {
                                        preferences.save(ReaderPreload.key, selected.encode())
                                        onPreloadChanged(selected)
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        CatalogScreen(catalog, gateway, canOpen = !busy, bottomPadding = navigationHeight,
                            statusBarInset = topInset, onSearch = { searchOpen = true }, onOpen = ::openWork)
                    }
                }
            }
            if (overview) MainNavigation(
                tab, enabled = !busy, bottomInset = bottomInset, backdrop = navigationGlass,
                modifier = Modifier.align(Alignment.BottomCenter),
                onSizeChanged = { navigationHeight = with(density) { it.height.toDp() } },
            ) { selected ->
                tab = selected
            }
        }
    }
    val content: @Composable () -> Unit = {
        Box {
            screen()
            if (loadingVisible) JasmineLoadingOverlay()
            JasmineToastHost(toast)
        }
    }
    if (reading) JasmineTheme(true) { Surface(color = MaterialTheme.colorScheme.background, content = content) }
    else content()

    DiscoverSearch(searchOpen, progress, account?.uid, catalog.query as? CatalogQuery.Search,
        directory = catalog.directory, directoryFailed = catalog.directoryFailed, directoryLoading = catalog.directoryLoading,
        onRetryDirectory = catalog::refreshDirectory,
        onDismiss = { searchOpen = false }, onSearch = {
            catalog.submit(it)
            searchOpen = false
        })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChapterPages(source: Any, title: String, pageCount: Int, openedAt: Long, startPage: Int,
    display: DisplaySettings, volume: SharedFlow<Int>, onBack: () -> Unit, onSettings: () -> Unit,
    chapters: List<ChapterLink>, currentChapterId: Long, canSwitch: Boolean, onChapter: suspend (ChapterLink, Int) -> Unit,
    loadPage: suspend (Int, Int) -> ReaderPage, pageSize: ((Int) -> IntSize?)? = null,
    preload: ReaderPreload = ReaderPreload(),
    preloadPage: (suspend (Int) -> Unit)? = null,
    onPosition: suspend (Int) -> Unit) {
    val firstFrame = remember(source) { AtomicBoolean(false) }
    val initialPage = remember(source) { startPage.coerceIn(0, pageCount - 1) }
    var visiblePage by remember(source) { mutableIntStateOf(initialPage) }
    var zoom by remember(source, display.layout, display.direction) { mutableStateOf<ReaderZoom?>(null) }
    var showControls by remember { mutableStateOf(false) }
    var showChapters by remember(source) { mutableStateOf(false) }
    var viewportOrigin by remember { mutableStateOf(Offset.Zero) }
    var stripZoom by remember(source, display.layout, display.direction) { mutableFloatStateOf(1f) }
    var panX by remember(source, display.layout, display.direction) { mutableFloatStateOf(0f) }
    val knownSizes = remember(source) { mutableStateMapOf<Int, IntSize>() }
    val preloadActive = preload.enabled && preloadPage != null
    var hasDrawnPage by remember(source) { mutableStateOf(false) }
    var preloadWindow by remember(source, display.layout, display.direction) { mutableStateOf<IntRange?>(null) }
    val controlInsets = WindowInsets.systemBarsIgnoringVisibility
        .union(WindowInsets.displayCutout).union(WindowInsets.systemGestures)
    val density = LocalDensity.current
    val edgeTop = controlInsets.getTop(density)
    val edgeBottom = controlInsets.getBottom(density)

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
    LaunchedEffect(source, preload, preloadActive) {
        val fetchPage = preloadPage ?: return@LaunchedEffect
        if (!preload.enabled) return@LaunchedEffect
        val prepared = mutableSetOf<Int>()
        snapshotFlow {
            val window = preloadWindow
            if (hasDrawnPage && !showChapters && window != null) preload.pagesAround(window, pageCount)
            else emptyList()
        }.collectLatest { candidates ->
            for (page in candidates) {
                if (page in prepared) continue
                try {
                    fetchPage(page)
                    prepared.add(page)
                } catch (canceled: CancellationException) {
                    throw canceled
                } catch (_: Exception) {
                    // Visible pages can still load or retry through their own request.
                }
            }
        }
    }
    val toggleControls: (Offset, IntSize) -> Unit = { anchor, viewport ->
        if (anchor.x in viewport.width * 0.2f..viewport.width * 0.8f &&
            anchor.y >= edgeTop && anchor.y < viewport.height - edgeBottom) showControls = !showControls
    }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onGloballyPositioned { viewportOrigin = it.positionInRoot() }
            .pointerInput(source, edgeTop, edgeBottom) {
                detectTapGestures { toggleControls(it, size) }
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

        val cell: @Composable (Int, Modifier, Boolean, Boolean, Boolean) -> Unit = { index, modifier, fitWindow, visible, primary ->
            PageCell(source, index, (widthPx / batch).coerceAtLeast(1), loadPage, modifier,
                fitWindow, stripZoom, panX, allowPinch = !zoomable, primaryFeedback = primary,
                knownSize = knownSizes[index] ?: pageSize?.invoke(index),
                onSizeKnown = { knownSizes[index] = it },
                onTap = { toggleControls(it - viewportOrigin, viewport) },
                onShowControls = { showControls = !showControls },
                onZoom = { page, origin, scale, anchor, pan, factor ->
                    zoomPage(page, index, origin, scale, anchor, pan, factor)
                },
                onDraw = {
                    if (preloadActive && visible && !hasDrawnPage) hasDrawnPage = true
                    if (BuildConfig.DEBUG && index == initialPage && firstFrame.compareAndSet(false, true)) {
                        Log.d("JasmineReader", "First page drawn in ${SystemClock.elapsedRealtime() - openedAt} ms")
                    }
                })
        }
        key(source, display.layout, display.direction) {
            val pageAtEntry = remember { visiblePage.coerceIn(0, pageCount - 1) }
            if (pagerMode) {
                val groupCount = (pageCount + batch - 1) / batch
                val pages = rememberPagerState(initialPage = pageAtEntry / batch) { groupCount }
                LaunchedEffect(showChapters) { if (showChapters) pages.stopScroll() }
                if (preloadActive) {
                    LaunchedEffect(pages, batch, pageCount) {
                        snapshotFlow { pages.currentPage }.collect { group ->
                            val first = group * batch
                            preloadWindow = first until minOf(first + batch, pageCount)
                        }
                    }
                }
                LaunchedEffect(pages) {
                    snapshotFlow { pages.settledPage }.collect { group ->
                        reportPosition(if (visiblePage / batch == group) visiblePage else group * batch)
                    }
                }
                LaunchedEffect(source, pages, volume) {
                    volume.collect { delta ->
                        if (showChapters) return@collect
                        zoom = null
                        pages.scrollToPage((pages.currentPage + delta).coerceIn(0, groupCount - 1))
                    }
                }
                val group: @Composable (Int) -> Unit = { index ->
                    Row(Modifier.fillMaxSize()) {
                        val groupPages = (index * batch until minOf((index + 1) * batch, pageCount)).toList()
                        val visible = pages.currentPage == index
                        for (page in if (reverse) groupPages.reversed() else groupPages) {
                            cell(page, Modifier.weight(1f).fillMaxHeight(), true, visible, visible && page == index * batch)
                        }
                    }
                }
                if (vertical) VerticalPager(pages, Modifier.fillMaxSize(), userScrollEnabled = zoom == null) { group(it) }
                else HorizontalPager(pages, Modifier.fillMaxSize(), reverseLayout = reverse, userScrollEnabled = zoom == null) { group(it) }
            } else {
                val position = rememberLazyListState(initialFirstVisibleItemIndex = pageAtEntry)
                val visiblePages by remember(position) {
                    derivedStateOf {
                        val items = position.layoutInfo.visibleItemsInfo
                        (items.firstOrNull()?.index ?: pageAtEntry)..(items.lastOrNull()?.index ?: pageAtEntry)
                    }
                }
                if (preloadActive) {
                    LaunchedEffect(position) {
                        snapshotFlow {
                            val items = position.layoutInfo.visibleItemsInfo
                            (items.minOfOrNull { it.index } ?: pageAtEntry)..(items.maxOfOrNull { it.index } ?: pageAtEntry)
                        }.collect { preloadWindow = it }
                    }
                }
                LaunchedEffect(showChapters) { if (showChapters) position.stopScroll() }
                LaunchedEffect(position) {
                    snapshotFlow { position.firstVisibleItemIndex.coerceAtMost(pageCount - 1) }.collect {
                        reportPosition(it)
                    }
                }
                LaunchedEffect(source, position, volume) {
                    volume.collect { delta ->
                        if (showChapters) return@collect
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
                            cell(index, sizeModifier, false, index in visiblePages, index == visiblePages.first)
                        }
                    }
                } else {
                    val pageWidth = maxWidth
                    LazyRow(state = position, reverseLayout = reverse, modifier = strip.fillMaxSize(), userScrollEnabled = zoom == null) {
                        items(pageCount) { index ->
                            cell(index, Modifier.width(pageWidth).fillMaxHeight(), true,
                                index in visiblePages, index == visiblePages.first)
                        }
                    }
                }
            }
        }
        zoom?.let { active ->
            ZoomedReaderPage(active, Modifier.matchParentSize().semantics {
                contentDescription = "第 ${active.index + 1} 页，已放大"
                onClick("切换阅读工具栏") { showControls = !showControls; true }
            }, onTap = { toggleControls(it, viewport) }, onReset = { zoom = null })
        }
        if (showControls) {
            JasmineGlass(Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)) {
                Row(Modifier.fillMaxWidth()
                    .windowInsetsPadding(controlInsets.only(WindowInsetsSides.Horizontal))
                    .heightIn(min = 40.dp).padding(end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.height(40.dp), contentAlignment = Alignment.Center) {
                        BackIcon { if (zoom != null || stripZoom > 1f) readerBack() else onBack() }
                    }
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            JasmineGlass(Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)) {
                Row(Modifier.fillMaxWidth()
                    .windowInsetsPadding(controlInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        enabled = canSwitch && chapters.isNotEmpty(),
                        onClick = { showChapters = true },
                    ) {
                        JasmineIcon(JasmineGlyph.ChapterList, Modifier.semantics { contentDescription = "章节列表" })
                    }
                    Text("${visiblePage + 1} / $pageCount", Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center)
                    IconButton(onClick = onSettings) {
                        JasmineIcon(JasmineGlyph.Settings, Modifier.semantics { contentDescription = "阅读设置" })
                    }
                }
            }
        }
        if (showChapters) {
            ReaderChapterSheet(chapters, currentChapterId, maxHeight * 0.60f, onDismiss = { showChapters = false }) { target ->
                onChapter(target, (widthPx / batch).coerceAtLeast(1))
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ReaderChapterSheet(
    chapters: List<ChapterLink>, currentChapterId: Long, sheetHeight: Dp,
    onDismiss: () -> Unit, onChapter: suspend (ChapterLink) -> Unit,
) {
    val currentIndex = remember(chapters, currentChapterId) {
        chapters.indexOfFirst { it.id == currentChapterId }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState(currentIndex)
    var query by remember { mutableStateOf("") }
    var loadingId by remember { mutableStateOf<Long?>(null) }
    var failedId by remember { mutableStateOf<Long?>(null) }
    var switchJob by remember { mutableStateOf<Job?>(null) }
    val toast = remember { JasmineToastState() }
    val found = remember(chapters, query) { filterReaderChapters(chapters, query) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    val chapterShape = RoundedCornerShape(8.dp)
    val chapterFill = remember(colors) {
        Brush.verticalGradient(
            0f to colors.onSurface.copy(alpha = 0.13f),
            0.15f to colors.surfaceContainerHighest.copy(alpha = 0.49f),
            1f to colors.surfaceContainerHigh.copy(alpha = 0.26f),
        )
    }
    val currentFill = remember(colors) {
        Brush.verticalGradient(
            0f to colors.primary.copy(alpha = 0.24f),
            0.15f to colors.primaryContainer.copy(alpha = 0.72f),
            1f to colors.primaryContainer.copy(alpha = 0.45f),
        )
    }
    LaunchedEffect(query, currentIndex) {
        if (found.isNotEmpty()) listState.scrollToItem(if (query.isBlank()) currentIndex else 0)
    }

    fun select(item: ChapterLink, dismiss: () -> Unit) {
        if (loadingId != null) return
        if (item.id == currentChapterId) {
            dismiss()
            return
        }
        keyboard?.hide()
        failedId = null
        loadingId = item.id
        switchJob = scope.launch {
            try {
                onChapter(item)
                onDismiss()
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                failedId = item.id
                toast.show("切章失败，已保留原页", ToastTone.Failure)
            } finally {
                loadingId = null
            }
        }
    }

    JasmineModal(
        onDismissRequest = {
            switchJob?.cancel()
            onDismiss()
        },
        layout = ModalLayout(
            width = ModalSize.Fraction(1f), height = ModalSize.Fixed(sheetHeight),
            maxWidth = null, maxHeight = null, position = ModalPosition.Bottom,
        ),
        glass = ModalGlassStyle(scrimOpacity = 0.32f),
        draggable = true,
        onStartHide = { switchJob?.cancel() },
        overlay = { JasmineToastHost(toast, abovePanel = true) },
    ) { dismiss ->
    Column(Modifier.fillMaxSize().padding(horizontal = jasmineGutter)) {
        BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
        if (chapters.size > 30) {
            ChapterSearchField(
                value = query,
                onValueChange = { query = it },
                enabled = loadingId == null,
            )
        }
        if (found.isEmpty()) {
            Text("未找到章节", Modifier.padding(vertical = 16.dp), color = colors.onSurfaceVariant)
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f).selectableGroup(),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(found) { item ->
                    val current = item.id == currentChapterId
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clip(chapterShape)
                            .background(if (current) currentFill else chapterFill)
                            .border(
                                1.dp,
                                if (current) colors.primary.copy(alpha = 0.75f) else colors.outlineVariant,
                                chapterShape,
                            )
                            .selectable(selected = current, enabled = loadingId == null,
                                role = Role.Button, onClick = { select(item, dismiss) })
                            .padding(start = 12.dp, end = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(item.title, Modifier.weight(1f).padding(vertical = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            when (item.id) {
                                loadingId -> JasmineLoadingLine("正在打开${item.title}", 24.dp)
                                failedId -> JasmineRetryIcon("重试切章：${item.title}") { select(item, dismiss) }
                                currentChapterId -> Surface(shape = RoundedCornerShape(50), color = colors.primaryContainer) {
                                    Text("当前", Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        color = colors.onPrimaryContainer, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun ChapterSearchField(value: String, onValueChange: (String) -> Unit, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    val textStyle = MaterialTheme.typography.bodyMedium
    var focused by remember { mutableStateOf(false) }
    val outline = if (focused && enabled) Modifier.border(1.dp, colors.primary, shape) else Modifier
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        textStyle = textStyle.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).height(48.dp)
            .clip(shape)
            .background(colors.surfaceContainerHigh.copy(alpha = 0.88f))
            .then(outline)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = "搜索章节" },
        decorationBox = { input ->
            Row(
                Modifier.fillMaxSize().padding(start = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                JasmineIcon(JasmineGlyph.Search, Modifier.size(18.dp), color = colors.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(end = if (value.isEmpty()) 12.dp else 0.dp)) {
                    if (value.isEmpty()) {
                        Text("输入话数或标题", color = colors.onSurfaceVariant, style = textStyle, maxLines = 1)
                    }
                    input()
                }
                if (value.isNotEmpty()) {
                    IconButton(enabled = enabled, onClick = { onValueChange("") },
                        modifier = Modifier.semantics { contentDescription = "清空章节搜索" }) {
                        JasmineIcon(JasmineGlyph.Close, Modifier.size(18.dp), color = colors.onSurfaceVariant)
                    }
                }
            }
        },
    )
}

private val chapterNumberQuery = Regex("""(?:第\s*)?(\d+(?:\.\d+)?)\s*[话話章回]?""")
private val chapterNumberInTitle = Regex("""(?:第\s*)?(\d+(?:\.\d+)?)\s*[话話章回]""")

private fun filterReaderChapters(chapters: List<ChapterLink>, query: String): List<ChapterLink> {
    val text = query.trim()
    if (text.isEmpty()) return chapters
    val number = chapterNumberQuery.matchEntire(text)?.groupValues?.get(1)?.toBigDecimalOrNull()
    if (number == null) return chapters.filter { it.title.contains(text, ignoreCase = true) }
    return chapters.filter { chapter ->
        val title = chapter.title.trim()
        val labelledNumber = chapterNumberInTitle.find(title)?.groupValues?.get(1) ?: title
        labelledNumber.toBigDecimalOrNull()?.compareTo(number) == 0
    }
}

private const val readerLoadingDelayMillis = 300L

private sealed interface PageDisplay {
    data object Loading : PageDisplay
    data object Failed : PageDisplay
    data class Ready(val page: ReaderPage, val animateIn: Boolean) : PageDisplay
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
    primaryFeedback: Boolean,
    knownSize: IntSize?,
    onSizeKnown: (IntSize) -> Unit,
    onTap: (Offset) -> Unit,
    onShowControls: () -> Unit,
    onZoom: (ReaderPage, Offset, Float, Offset, Offset, Float) -> Unit,
    onDraw: () -> Unit,
) {
    var attempt by remember(source, index) { mutableIntStateOf(0) }
    val latestPrimaryFeedback by rememberUpdatedState(primaryFeedback)
    val latestSizeKnown by rememberUpdatedState(onSizeKnown)
    val state by produceState<PageDisplay>(PageDisplay.Loading, source, index, widthPx, attempt) {
        value = PageDisplay.Loading
        value = try {
            val started = SystemClock.elapsedRealtime()
            val page = loadPage(index, widthPx)
            latestSizeKnown(IntSize(page.width, page.height))
            PageDisplay.Ready(page, latestPrimaryFeedback && SystemClock.elapsedRealtime() - started >= readerLoadingDelayMillis)
        } catch (canceled: CancellationException) {
            throw canceled
        } catch (_: Exception) {
            PageDisplay.Failed
        }
    }
    val aspectPlaceholder = knownSize?.takeIf { it.width > 0 && it.height > 0 }
    val slot = if (fitWindow) Modifier.fillMaxSize() else Modifier.fillMaxWidth().then(
        if (aspectPlaceholder == null) Modifier.height(260.dp)
        else Modifier.aspectRatio(aspectPlaceholder.width.toFloat() / aspectPlaceholder.height / zoom),
    )
    val showLoading = if (primaryFeedback && state == PageDisplay.Loading) loadingHasWaited(readerLoadingDelayMillis) else false
    Box(modifier) {
        when (val item = state) {
            PageDisplay.Loading -> Box(slot)
            PageDisplay.Failed -> Box(slot, contentAlignment = Alignment.Center) {
                JasmineRetryIcon("重试第 ${index + 1} 页") { attempt++ }
            }
            is PageDisplay.Ready -> {
                val page = item.page
                val aspect = page.width.toFloat() / page.height
                val base = if (fitWindow) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(aspect / zoom)
                val opacity = remember(page, item.animateIn) { Animatable(if (item.animateIn) 0f else 1f) }
                LaunchedEffect(opacity) {
                    if (item.animateIn) opacity.animateTo(1f, tween(150))
                }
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
                            alpha = opacity.value
                            if (fitWindow) { scaleX = zoom; scaleY = zoom }
                            translationX = panX
                        }.drawWithContent {
                            drawContent()
                            if (opacity.value > 0f) onDraw()
                        },
                    )
                }
            }
        }
        AnimatedVisibility(showLoading, Modifier.matchParentSize(),
            enter = fadeIn(tween(100)), exit = fadeOut(tween(120))) {
            JasmineImageLoading("正在加载第 ${index + 1} 页")
        }
    }
}
