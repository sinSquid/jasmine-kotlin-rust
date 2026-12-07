package app.jasmine.nativeclient

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException

private val daylight = lightColorScheme(
    primary = Color(0xFF31577C), onPrimary = Color.White,
    primaryContainer = Color(0xFFE7EEF6), onPrimaryContainer = Color(0xFF172C42),
    secondary = Color(0xFF4D5F75), secondaryContainer = Color(0xFFE7EDF4),
    onSecondaryContainer = Color(0xFF26364D),
    background = Color(0xFFF8FAFD), onBackground = Color(0xFF172439),
    surface = Color(0xFFFCFDFF), onSurface = Color(0xFF172439),
    surfaceVariant = Color(0xFFE9EDF5), onSurfaceVariant = Color(0xFF465973),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF5F7FB),
    surfaceContainer = Color(0xFFEEF2F8), surfaceContainerHigh = Color(0xFFE9EDF5),
    surfaceContainerHighest = Color(0xFFE3E9F3), outline = Color(0xFF697B94),
    outlineVariant = Color(0xFFD9E2EE),
)

private val night = darkColorScheme(
    primary = Color(0xFFAAC8E8), onPrimary = Color(0xFF142D46),
    primaryContainer = Color(0xFF20364C), onPrimaryContainer = Color(0xFFEAF0FF),
    secondary = Color(0xFFAAB9D2), secondaryContainer = Color(0xFF243449),
    onSecondaryContainer = Color(0xFFDCE7FA),
    background = Color(0xFF0B1220), onBackground = Color(0xFFEAF0FF),
    surface = Color(0xFF142035), onSurface = Color(0xFFEAF0FF),
    surfaceVariant = Color(0xFF25354D), onSurfaceVariant = Color(0xFFAAB9D2),
    surfaceContainerLowest = Color(0xFF0E1728), surfaceContainerLow = Color(0xFF111B2C),
    surfaceContainer = Color(0xFF172338), surfaceContainerHigh = Color(0xFF1C2A40),
    surfaceContainerHighest = Color(0xFF25354D), outline = Color(0xFF8799B6),
    outlineVariant = Color(0xFF344761),
)

internal val jasmineGutter = 18.dp

private val jasmineTypography = Typography().let { type ->
    type.copy(
        headlineLarge = type.headlineLarge.copy(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold),
        headlineSmall = type.headlineSmall.copy(fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = type.titleLarge.copy(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = type.titleMedium.copy(fontWeight = FontWeight.Medium),
    )
}

@Composable
internal fun JasmineTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) night else daylight, typography = jasmineTypography, content = content)
}

internal val canBlurBackdrop: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
internal fun jasmineTextFieldColors() = MaterialTheme.colorScheme.let { colors ->
    val fill = if (colors.surface.luminance() < 0.5f) colors.surfaceContainerHigh else colors.surfaceContainerLowest
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = fill,
        unfocusedContainerColor = fill,
        disabledContainerColor = fill,
        errorContainerColor = fill,
    )
}

@Composable
internal fun JasmineGlass(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape,
    dialog: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val tint = colors.surface
    val center = if (dialog && dark) 0.88f else 0.90f
    val edge = if (dialog) 0.75f else center
    val highlight = if (dark) colors.outlineVariant else Color.White
    Surface(
        modifier = modifier,
        shape = shape,
        color = if (canBlurBackdrop) Color.Transparent else tint,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        if (canBlurBackdrop) {
            Box(Modifier.drawWithCache {
                val rim = (14.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(0.25f)
                val fill = Brush.verticalGradient(
                    0f to tint.copy(alpha = edge),
                    rim to tint.copy(alpha = center),
                    (1f - rim) to tint.copy(alpha = center),
                    1f to tint.copy(alpha = edge),
                )
                val sheen = Brush.verticalGradient(
                    0f to highlight.copy(alpha = 0.24f),
                    rim to highlight.copy(alpha = 0f),
                )
                onDrawBehind {
                    drawRect(fill)
                    drawRect(sheen)
                }
            }) { content() }
        } else {
            content()
        }
    }
}

@Composable
internal fun JasmineLoadingOverlay() {
    Box(
        Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.12f))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        JasmineGlass(shape = RoundedCornerShape(18.dp), dialog = true) {
            Row(
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = 22.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Text("加载中…", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

internal enum class JasmineGlyph {
    Discover, Library, History, Settings, Search, Book, Back, Next, Play, Account, Network, CheckIn, Close,
    Favorite, FavoriteFilled, Download,
}

internal enum class MainTab(val label: String, val icon: JasmineGlyph) {
    Discover("发现", JasmineGlyph.Discover), Library("书架", JasmineGlyph.Library),
    History("历史", JasmineGlyph.History), Settings("设置", JasmineGlyph.Settings),
}

@Composable
internal fun JasmineIcon(glyph: JasmineGlyph, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    Canvas(modifier.size(24.dp)) {
        val scale = size.minDimension / 24f
        val stroke = Stroke(1.65f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun point(x: Float, y: Float) = Offset(x * scale, y * scale)
        fun shape(vararg pairs: Pair<Float, Float>, closed: Boolean = false) {
            val path = Path().apply {
                moveTo(pairs.first().first * scale, pairs.first().second * scale)
                for ((x, y) in pairs.drop(1)) lineTo(x * scale, y * scale)
                if (closed) close()
            }
            drawPath(path, color, style = stroke)
        }
        fun circle(x: Float, y: Float, radius: Float) = drawCircle(color, radius * scale, point(x, y), style = stroke)
        fun box(x: Float, y: Float, w: Float, h: Float, r: Float = 2f) = drawRoundRect(color, point(x, y), Size(w * scale, h * scale), CornerRadius(r * scale), style = stroke)
        when (glyph) {
            JasmineGlyph.Discover -> { circle(12f, 12f, 9f); shape(15.8f to 8.2f, 13.6f to 13.6f, 8.2f to 15.8f, 10.4f to 10.4f, closed = true) }
            JasmineGlyph.Library -> { box(4f, 4f, 5f, 16f, 1f); box(10.5f, 4f, 4.5f, 16f, 1f); shape(16.8f to 5f, 20.3f to 19.5f) }
            JasmineGlyph.History -> { circle(12f, 12f, 9f); shape(12f to 7f, 12f to 12f, 15.6f to 14.5f) }
            JasmineGlyph.Settings -> {
                shape(4f to 6f, 20f to 6f); shape(4f to 12f, 20f to 12f); shape(4f to 18f, 20f to 18f)
                drawCircle(color, 2f * scale, point(9f, 6f)); drawCircle(color, 2f * scale, point(15f, 12f)); drawCircle(color, 2f * scale, point(10f, 18f))
            }
            JasmineGlyph.Search -> { circle(10.5f, 10.5f, 6.2f); shape(15.2f to 15.2f, 20f to 20f) }
            JasmineGlyph.Book -> { box(5f, 3.5f, 14f, 17f); shape(9f to 4f, 9f to 20f); shape(12f to 8.5f, 16f to 8.5f) }
            JasmineGlyph.Back -> { shape(14f to 5f, 7f to 12f, 14f to 19f); shape(7f to 12f, 21f to 12f) }
            JasmineGlyph.Next -> shape(9f to 6f, 15f to 12f, 9f to 18f)
            JasmineGlyph.Close -> {
                shape(6f to 6f, 18f to 18f)
                shape(18f to 6f, 6f to 18f)
            }
            JasmineGlyph.Play -> shape(8f to 5f, 19f to 12f, 8f to 19f, closed = true)
            JasmineGlyph.Favorite, JasmineGlyph.FavoriteFilled -> {
                val heart = Path().apply {
                    moveTo(12f * scale, 20f * scale)
                    cubicTo(9f * scale, 17.5f * scale, 3.5f * scale, 13.5f * scale, 3.5f * scale, 9f * scale)
                    cubicTo(3.5f * scale, 4.5f * scale, 9f * scale, 3f * scale, 12f * scale, 7.5f * scale)
                    cubicTo(15f * scale, 3f * scale, 20.5f * scale, 4.5f * scale, 20.5f * scale, 9f * scale)
                    cubicTo(20.5f * scale, 13.5f * scale, 15f * scale, 17.5f * scale, 12f * scale, 20f * scale)
                    close()
                }
                if (glyph == JasmineGlyph.FavoriteFilled) drawPath(heart, color)
                else drawPath(heart, color, style = stroke)
            }
            JasmineGlyph.Download -> {
                shape(12f to 3.5f, 12f to 14.5f)
                shape(8f to 10.5f, 12f to 14.5f, 16f to 10.5f)
                shape(4.5f to 15f, 4.5f to 20f, 19.5f to 20f, 19.5f to 15f)
            }
            JasmineGlyph.Account -> { circle(12f, 7.7f, 3.4f); box(5f, 13.5f, 14f, 6.5f, 3f) }
            JasmineGlyph.Network -> { shape(4f to 17f, 4f to 19f); shape(9f to 13f, 9f to 19f); shape(14f to 9f, 14f to 19f); shape(19f to 5f, 19f to 19f) }
            JasmineGlyph.CheckIn -> {
                box(3.5f, 5f, 17f, 15.5f)
                shape(7.5f to 3f, 7.5f to 7f)
                shape(16.5f to 3f, 16.5f to 7f)
                shape(4f to 9f, 20f to 9f)
                shape(8f to 14.5f, 11f to 17f, 16f to 12.5f)
            }
        }
    }
}

@Composable
internal fun MainNavigation(selected: MainTab, enabled: Boolean, onSelect: (MainTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface.copy(alpha = 0.94f)) {
        Column {
            HorizontalDivider(Modifier.padding(horizontal = jasmineGutter), color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 6.dp)) {
                for (tab in MainTab.entries) {
                    val active = selected == tab
                    val color = if (active) colors.primary else colors.onSurfaceVariant
                    Column(
                        Modifier.weight(1f).heightIn(min = 52.dp)
                            .selectable(active, enabled = enabled, role = Role.Tab) { onSelect(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    ) {
                        Box(
                            Modifier.width(46.dp).height(26.dp)
                                .background(
                                    if (active) colors.primary else Color.Transparent,
                                    RoundedCornerShape(13.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            JasmineIcon(
                                tab.icon,
                                Modifier.size(20.dp),
                                color = if (active) colors.onPrimary else color,
                            )
                        }
                        Text(tab.label, color = color, style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

@Composable
internal fun JasmineTab(label: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.heightIn(min = 48.dp).selectable(selected, enabled = enabled, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, Modifier.padding(horizontal = 10.dp), maxLines = 1,
            color = if (selected) colors.primary else colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        if (selected) Box(Modifier.align(Alignment.BottomCenter).width(21.dp).height(2.dp)
            .background(colors.primary, RoundedCornerShape(1.dp)))
    }
}

@Composable
internal fun DiscoverSearchButton(onSearch: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.size(48.dp).clip(shape).semantics(mergeDescendants = true) { contentDescription = "搜索" }
            .clickable(role = Role.Button, onClick = onSearch),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(36.dp).background(colors.surface, shape).border(1.dp, colors.outlineVariant, shape),
            contentAlignment = Alignment.Center,
        ) {
            JasmineIcon(JasmineGlyph.Search, Modifier.size(20.dp), color = colors.primary)
        }
    }
}

@Composable
internal fun BackIcon(onBack: () -> Unit) {
    IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = "返回" }) {
        JasmineIcon(JasmineGlyph.Back, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun DetailHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BackIcon(onBack)
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun BookCover(albumId: Long, gateway: ReaderGateway, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val image = produceState<Bitmap?>(null, albumId, gateway) {
        value = null
        value = try { gateway.cover(albumId) }
        catch (canceled: CancellationException) { throw canceled }
        catch (_: Exception) { null }
    }.value
    val shape = RoundedCornerShape(14.dp)
    if (image == null) {
        val placeholder = remember(colors.surfaceContainerHigh, colors.primaryContainer) {
            Brush.linearGradient(listOf(colors.surfaceContainerHigh, colors.primaryContainer))
        }
        Box(modifier.background(placeholder, shape), contentAlignment = Alignment.Center) {
            JasmineIcon(JasmineGlyph.Book, color = colors.primary)
        }
    } else {
        Image(image.asImageBitmap(), contentDescription = null, modifier = modifier.clip(shape), contentScale = ContentScale.Crop)
    }
}

@Composable
internal fun SettingsRow(title: String, detail: String, icon: JasmineGlyph, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(), color = Color.Transparent) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            JasmineIcon(icon, Modifier.size(22.dp), color = colors.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            JasmineIcon(JasmineGlyph.Next, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.padding(start = 12.dp).semantics { heading() },
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        Surface(shape = RoundedCornerShape(14.dp), color = colors.surface) {
            Column { content() }
        }
    }
}
