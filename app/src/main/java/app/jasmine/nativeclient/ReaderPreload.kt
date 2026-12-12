package app.jasmine.nativeclient

import androidx.compose.foundation.layout.heightIn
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

internal data class ReaderPreload(val previous: Int = 0, val next: Int = 0) {
    val enabled get() = previous != 0 || next != 0

    // Preserve existing values for the first and second settings respectively.
    fun encode(): String = JSONObject().put("ahead", previous).put("behind", next).toString()

    fun pagesAround(visible: IntRange, pageCount: Int, forward: Boolean = true): List<Int> {
        val earlier = (visible.first - 1) downTo maxOf(0, visible.first - previous)
        val later = (visible.last + 1)..minOf(visible.last + next, pageCount - 1)
        return if (forward) later.toList() + earlier else earlier.toList() + later
    }

    companion object {
        const val key = "reader_preload"
        val previousOptions = listOf(0, 1, 3, 5, 9)
        val nextOptions = listOf(0, 3, 5, 8, 12, 15)

        fun decode(raw: String?): ReaderPreload = runCatching {
            val json = JSONObject(raw ?: "{}")
            ReaderPreload(
                previous = json.optInt("ahead").takeIf { it in previousOptions } ?: 0,
                next = json.optInt("behind").takeIf { it in nextOptions } ?: 0,
            )
        }.getOrDefault(ReaderPreload())
    }
}

internal enum class NumberSetting { Previous, Next, Downloads }

@Composable
internal fun SettingsNumberSelect(label: String, options: List<Int>, selected: Int, enabled: Boolean,
    unit: String, saving: Boolean, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (saving) JasmineLoadingLine("正在保存$label")
        JasmineSelect(options.map { it to if (it == 0) "关闭" else "$it $unit" },
            selected, plain = true, enabled = enabled && !saving, spacing = JasmineSelectSpacing.Compact) {
            if (it != selected) onSelect(it)
        }
    }
}
