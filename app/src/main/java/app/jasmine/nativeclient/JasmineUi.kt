package app.jasmine.nativeclient

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

private val daylight = lightColorScheme(
    primary = Color(0xFF145D4C), onPrimary = Color.White,
    primaryContainer = Color(0xFFCCF0B0), onPrimaryContainer = Color(0xFF143B2D),
    secondary = Color(0xFF4B665B), secondaryContainer = Color(0xFFE1EBE5),
    background = Color(0xFFFAF9F4), onBackground = Color(0xFF152722),
    surface = Color(0xFFFFFEF9), onSurface = Color(0xFF172822),
    surfaceVariant = Color(0xFFE4EBE5), onSurfaceVariant = Color(0xFF4A6058),
    surfaceContainer = Color(0xFFEEF2EC), surfaceContainerHigh = Color(0xFFE7EEE8),
    surfaceContainerLow = Color(0xFFF0F4EE), outlineVariant = Color(0xFFD4E0D9),
)

private val night = darkColorScheme(
    primary = Color(0xFFD2F570), onPrimary = Color(0xFF202905),
    primaryContainer = Color(0xFF333E21), onPrimaryContainer = Color(0xFFE5FBB7),
    secondary = Color(0xFFA9C8B8), secondaryContainer = Color(0xFF2D443A),
    background = Color(0xFF101116), onBackground = Color(0xFFFAFAFA),
    surface = Color(0xFF1C1E26), onSurface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFF2C2E37), onSurfaceVariant = Color(0xFFAEB0BC),
    surfaceContainer = Color(0xFF1C1E26), surfaceContainerHigh = Color(0xFF242631),
    surfaceContainerLow = Color(0xFF171921), outlineVariant = Color(0xFF2C2E37),
)

@Composable
internal fun JasmineTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) night else daylight, content = content)
}

internal enum class JasmineGlyph { Discover, Library, History, Settings, Search, Book, Back, Next, Play, Account, Network }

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
            JasmineGlyph.Play -> shape(8f to 5f, 19f to 12f, 8f to 19f, closed = true)
            JasmineGlyph.Account -> { circle(12f, 7.7f, 3.4f); box(5f, 13.5f, 14f, 6.5f, 3f) }
            JasmineGlyph.Network -> { shape(4f to 17f, 4f to 19f); shape(9f to 13f, 9f to 19f); shape(14f to 9f, 14f to 19f); shape(19f to 5f, 19f to 19f) }
        }
    }
}

@Composable
internal fun MainNavigation(selected: MainTab, enabled: Boolean, onSelect: (MainTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    NavigationBar(containerColor = colors.surface, tonalElevation = 0.dp, windowInsets = WindowInsets(0, 0, 0, 0)) {
        for (tab in MainTab.entries) {
            val active = selected == tab
            NavigationBarItem(
                selected = active,
                enabled = enabled,
                onClick = { onSelect(tab) },
                icon = { JasmineIcon(tab.icon, color = if (active) colors.primary else colors.onSurfaceVariant) },
                label = { Text(tab.label) },
                colors = NavigationBarItemDefaults.colors(indicatorColor = colors.primaryContainer),
            )
        }
    }
}

@Composable
internal fun ScreenHeading(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
        style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun DiscoverHeader(onSearch: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("Jasmine", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        TextButton(onClick = onSearch) {
            JasmineIcon(JasmineGlyph.Search, Modifier.size(18.dp))
            Text("搜索", Modifier.padding(start = 4.dp))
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
    val image by produceState<Bitmap?>(null, albumId, gateway) {
        value = null
        value = try { gateway.cover(albumId) }
        catch (canceled: CancellationException) { throw canceled }
        catch (_: Exception) { null }
    }
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(
        listOf(colors.surfaceContainerHigh, colors.primaryContainer))), contentAlignment = Alignment.Center) {
        val bitmap = image
        if (bitmap == null) JasmineIcon(JasmineGlyph.Book, color = colors.primary)
        else Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
internal fun SettingsRow(title: String, detail: String, icon: JasmineGlyph, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp), color = colors.surface) {
        Row(Modifier.heightIn(min = 76.dp).padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(colors.primaryContainer), contentAlignment = Alignment.Center) {
                JasmineIcon(icon, color = colors.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            JasmineIcon(JasmineGlyph.Next, color = colors.onSurfaceVariant)
        }
    }
}
