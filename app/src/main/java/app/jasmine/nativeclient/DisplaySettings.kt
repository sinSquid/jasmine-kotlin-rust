package app.jasmine.nativeclient

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
    val startupImage: String? = null,
) {
    fun encode(): String = JSONObject().put("theme", theme.name).put("layout", layout.name)
        .put("direction", direction.name).put("startup", startupImage).toString()

    companion object {
        const val key = "display"
        fun decode(raw: String?): DisplaySettings = runCatching {
            val json = JSONObject(raw ?: "{}")
            DisplaySettings(
                AppTheme.entries.firstOrNull { it.name == json.optString("theme") } ?: AppTheme.Auto,
                ReaderLayout.entries.firstOrNull { it.name == json.optString("layout") } ?: ReaderLayout.Scroll,
                ReaderDirection.entries.firstOrNull { it.name == json.optString("direction") } ?: ReaderDirection.Vertical,
                json.optString("startup").takeIf { it.isNotBlank() },
            )
        }.getOrDefault(DisplaySettings())
    }
}

@Composable
internal fun DisplaySettingsDialog(saved: DisplaySettings, inReader: Boolean, close: () -> Unit,
    save: suspend (DisplaySettings) -> Unit,
) {
    var option by remember { mutableStateOf(saved) }
    val toast = remember { JasmineToastState() }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    JasmineDialog(
        title = "应用与阅读设置",
        onDismissRequest = close,
        inWindow = inReader,
        settingsWidth = true,
        toast = toast,
        dismissEnabled = !busy,
        scrollable = true,
        actions = { dismiss ->
            TextButton(enabled = !busy, onClick = dismiss) { Text("关闭") }
            SettingsGlassButton("保存", busy, "正在保存阅读设置", !busy, Modifier.width(80.dp), onClick = {
                busy = true
                scope.launch {
                    try { save(option) }
                    catch (canceled: CancellationException) { throw canceled }
                    catch (_: Exception) { toast.show("设置保存失败，请重试", ToastTone.Failure) }
                    finally { busy = false }
                }
            })
        },
    ) {
        PreferenceSelect("主题", AppTheme.entries.map { it to it.label }, option.theme, !busy) { option = option.copy(theme = it) }
        PreferenceSelect("阅读模式", ReaderLayout.entries.map { it to it.label }, option.layout, !busy) { option = option.copy(layout = it) }
        PreferenceSelect("阅读方向", ReaderDirection.entries.map { it to it.label }, option.direction, !busy) { option = option.copy(direction = it) }
        if (option.startupImage != null) {
            TextButton(enabled = !busy, onClick = { option = option.copy(startupImage = null) }) { Text("移除启动图") }
        }
    }
}


@Composable
private fun <T> PreferenceSelect(title: String, options: List<Pair<T, String>>, value: T, enabled: Boolean, choose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    JasmineSelect(options, value, enabled = enabled, expanded = open, onExpandedChange = { open = it },
        anchor = { current, canOpen, toggle ->
            val colors = MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .background(if (open) colors.surfaceContainerHigh else colors.surfaceContainerLow, MaterialTheme.shapes.small)
                .clickable(enabled = canOpen, onClick = toggle)
                .semantics { stateDescription = if (open) "已展开" else "已收起" }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, Modifier.weight(1f))
                Text(current, style = MaterialTheme.typography.bodyMedium)
                SettingsExpandArrow(open)
            }
        }, onSelect = choose)
}
