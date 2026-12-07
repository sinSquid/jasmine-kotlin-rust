package app.jasmine.nativeclient

import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

private data class Tile(val source: IntRect, val image: ImageBitmap)

@Composable
internal fun ZoomPage(page: ReaderPage, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(12.dp)) {
                var viewport by remember { mutableStateOf(IntSize.Zero) }
                var zoom by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                val fit = min(viewport.width.toFloat() / page.width, viewport.height.toFloat() / page.height)
                val scale = fit * zoom
                val center = Offset(viewport.width / 2f, viewport.height / 2f)
                val topLeft = center + offset - Offset(page.width * scale / 2, page.height * scale / 2)

                fun transform(anchor: Offset, pan: Offset, factor: Float) {
                    val next = (zoom * factor).coerceIn(1f, 8f)
                    val shift = anchor - center
                    val adjusted = (offset - shift) * (next / zoom) + shift + pan
                    val edgeX = ((page.width * fit * next - viewport.width) / 2).coerceAtLeast(0f)
                    val edgeY = ((page.height * fit * next - viewport.height) / 2).coerceAtLeast(0f)
                    offset = Offset(adjusted.x.coerceIn(-edgeX, edgeX), adjusted.y.coerceIn(-edgeY, edgeY))
                    zoom = next
                }

                val crop = if (zoom > 1f && scale > 0f) IntRect(
                    floor(-topLeft.x / scale).toInt().coerceIn(0, page.width),
                    floor(-topLeft.y / scale).toInt().coerceIn(0, page.height),
                    ceil((viewport.width - topLeft.x) / scale).toInt().coerceIn(0, page.width),
                    ceil((viewport.height - topLeft.y) / scale).toInt().coerceIn(0, page.height),
                ) else null
                val tile by produceState<Tile?>(null, page.file, crop) {
                    if (crop == null || crop.width <= 0 || crop.height <= 0) {
                        value = null
                    } else {
                        delay(130)
                        value = decodeTile(page.file, crop)
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onClose) { Text("关闭") }
                    Row {
                        TextButton(enabled = zoom < 8f, onClick = { transform(center, Offset.Zero, 2f) }) { Text("放大") }
                        TextButton(enabled = zoom > 1f, onClick = {
                            zoom = 1f
                            offset = Offset.Zero
                        }) { Text("还原") }
                    }
                }
                val preview = remember(page.bitmap) { page.bitmap.asImageBitmap() }
                Canvas(
                    Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { viewport = it }
                        .pointerInput(page.file, viewport) {
                            detectTransformGestures { anchor, pan, multiplier, _ ->
                                transform(anchor, pan, multiplier)
                            }
                        },
                ) {
                    if (scale > 0f) {
                        scaledImage(preview, topLeft, page.width * scale, page.height * scale)
                        val region = tile
                        if (zoom > 1f && region != null) {
                            val source = region.source
                            scaledImage(
                                region.image,
                                topLeft + Offset(source.left * scale, source.top * scale),
                                source.width * scale,
                                source.height * scale,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.scaledImage(image: ImageBitmap, origin: Offset, width: Float, height: Float) {
    drawImage(
        image,
        dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
        dstSize = IntSize(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1)),
    )
}

@Suppress("DEPRECATION")
private suspend fun decodeTile(file: File, crop: IntRect): Tile? = withContext(Dispatchers.IO) {
    try {
        val decoder = BitmapRegionDecoder.newInstance(file.absolutePath, false) ?: return@withContext null
        try {
            var sample = 1
            while (crop.width / sample > 2048 || crop.height / sample > 2048 ||
                (crop.width / sample).toLong() * (crop.height / sample) > 2_097_152
            ) sample *= 2
            val bitmap = decoder.decodeRegion(
                Rect(crop.left, crop.top, crop.right, crop.bottom),
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return@withContext null
            if (BuildConfig.DEBUG) Log.d("JasmineReader", "Tile ready ${bitmap.width} × ${bitmap.height}")
            Tile(crop, bitmap.asImageBitmap())
        } finally {
            decoder.recycle()
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
