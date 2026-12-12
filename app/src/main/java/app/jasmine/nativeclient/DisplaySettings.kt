package app.jasmine.nativeclient

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

internal enum class ReaderLayout(val label: String) {
    Scroll("连续滚动"), Gallery("单页画廊"), Spread("双页画廊"), ZoomScroll("自由缩放滚动"),
}

internal enum class ReaderDirection(val label: String) {
    Vertical("从上往下"), LeftToRight("从左往右"), RightToLeft("从右往左"),
}

internal enum class AppTheme(val label: String) { Auto("跟随系统"), Light("浅色"), Dark("深色") }

internal data class DisplaySettings(
    val theme: AppTheme = AppTheme.Auto,
    val layout: ReaderLayout = ReaderLayout.Scroll,
    val direction: ReaderDirection = ReaderDirection.Vertical,
    val volumeKeys: Boolean = false,
    val startupImage: String? = null,
) {
    fun encode(): String = JSONObject().put("theme", theme.name).put("layout", layout.name)
        .put("direction", direction.name).put("volume", volumeKeys).put("startup", startupImage).toString()

    companion object {
        const val key = "display"
        fun decode(raw: String?): DisplaySettings = runCatching {
            val json = JSONObject(raw ?: "{}")
            DisplaySettings(
                AppTheme.entries.firstOrNull { it.name == json.optString("theme") } ?: AppTheme.Auto,
                ReaderLayout.entries.firstOrNull { it.name == json.optString("layout") } ?: ReaderLayout.Scroll,
                ReaderDirection.entries.firstOrNull { it.name == json.optString("direction") } ?: ReaderDirection.Vertical,
                json.optBoolean("volume"), json.optString("startup").takeIf { it.isNotBlank() },
            )
        }.getOrDefault(DisplaySettings())
    }
}

@Composable
internal fun DisplaySettingsDialog(saved: DisplaySettings, inReader: Boolean, close: () -> Unit,
    save: suspend (DisplaySettings) -> Unit,
) {
    var option by remember { mutableStateOf(saved) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val granted = runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.isSuccess
            if (granted) option = option.copy(startupImage = uri.toString()) else failed = true
        }
    }
    JasmineDialog(
        title = "应用与阅读设置",
        onDismissRequest = close,
        inWindow = inReader,
        dismissEnabled = !busy,
        scrollable = true,
        actions = { dismiss ->
            TextButton(enabled = !busy, onClick = dismiss) { Text("关闭") }
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try { save(option) }
                    catch (canceled: CancellationException) { throw canceled }
                    catch (_: Exception) { failed = true }
                    finally { busy = false }
                }
            }) { JasmineActionLabel("保存", busy, "正在保存阅读设置") }
        },
    ) {
        Text("主题")
        JasmineSelect(AppTheme.entries.map { it to it.label }, option.theme) { option = option.copy(theme = it) }
        Text("阅读模式")
        JasmineSelect(ReaderLayout.entries.map { it to it.label }, option.layout) { option = option.copy(layout = it) }
        Text("阅读方向")
        JasmineSelect(ReaderDirection.entries.map { it to it.label }, option.direction) { option = option.copy(direction = it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("音量键翻页", Modifier.weight(1f))
            Switch(option.volumeKeys, onCheckedChange = { option = option.copy(volumeKeys = it) })
        }
        Row {
            TextButton(enabled = !busy, onClick = { imagePicker.launch(arrayOf("image/*")) }) { Text("选择启动图") }
            if (option.startupImage != null) TextButton(enabled = !busy, onClick = { option = option.copy(startupImage = null) }) { Text("移除启动图") }
        }
        if (failed) Text("设置保存失败，请重试。", color = MaterialTheme.colorScheme.error)
    }
}
