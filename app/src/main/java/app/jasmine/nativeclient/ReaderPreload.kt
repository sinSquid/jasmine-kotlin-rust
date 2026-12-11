package app.jasmine.nativeclient

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal data class ReaderPreload(val ahead: Int = 0, val behind: Int = 0) {
    val enabled get() = ahead != 0 || behind != 0

    fun encode(): String = JSONObject().put("ahead", ahead).put("behind", behind).toString()

    fun pagesAround(visible: IntRange, pageCount: Int, forward: Boolean): List<Int> {
        val after = if (forward) ahead else behind
        val before = if (forward) behind else ahead
        val later = (visible.last + 1)..minOf(visible.last + after, pageCount - 1)
        val earlier = (visible.first - 1) downTo maxOf(0, visible.first - before)
        return if (forward) later.toList() + earlier else earlier.toList() + later
    }

    companion object {
        const val key = "reader_preload"
        val aheadOptions = listOf(0, 1, 3, 5, 9)
        val behindOptions = listOf(0, 3, 5, 8, 12, 15)

        fun decode(raw: String?): ReaderPreload = runCatching {
            val json = JSONObject(raw ?: "{}")
            ReaderPreload(
                json.optInt("ahead").takeIf { it in aheadOptions } ?: 0,
                json.optInt("behind").takeIf { it in behindOptions } ?: 0,
            )
        }.getOrDefault(ReaderPreload())
    }
}

@Composable
internal fun ReaderPreloadSettings(preload: ReaderPreload, enabled: Boolean, onChange: (ReaderPreload) -> Unit) {
    SettingsGroup("图片预加载") {
        PreloadSelect("前方（M）", ReaderPreload.aheadOptions, preload.ahead, enabled) {
            if (it != preload.ahead) onChange(preload.copy(ahead = it))
        }
        PreloadSelect("反方向（N）", ReaderPreload.behindOptions, preload.behind, enabled) {
            if (it != preload.behind) onChange(preload.copy(behind = it))
        }
    }
}

@Composable
private fun PreloadSelect(label: String, options: List<Int>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        JasmineSelect(options.map { it to if (it == 0) "0 张（关闭）" else "$it 张" },
            selected, enabled = enabled, onSelect = onSelect)
    }
}
