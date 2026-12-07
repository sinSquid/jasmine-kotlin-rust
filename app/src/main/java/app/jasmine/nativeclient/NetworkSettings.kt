package app.jasmine.nativeclient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URI

internal class NetworkSettings(val api: String = "", val images: String = "", val proxy: String = "") {
    fun encode(): String = JSONObject().put("api", api).put("images", images).put("proxy", proxy).toString()

    fun validated(): NetworkSettings? {
        val trimmed = NetworkSettings(api.trim(), images.trim(), proxy.trim())
        if (!validOrigin(trimmed.api) || !validOrigin(trimmed.images) || !validProxy(trimmed.proxy)) return null
        return trimmed
    }

    private fun validOrigin(text: String): Boolean = text.isEmpty() || runCatching {
        val uri = URI(text)
        uri.scheme == "https" && uri.host != null && uri.userInfo == null && uri.query == null &&
            uri.fragment == null && (uri.path.isEmpty() || uri.path == "/")
    }.getOrDefault(false)

    private fun validProxy(text: String): Boolean = text.isEmpty() || runCatching {
        val uri = URI(text)
        uri.scheme in setOf("http", "https", "socks5", "socks5h") && uri.host != null &&
            (uri.port == -1 || uri.port in 1..65535) && uri.query == null && uri.fragment == null &&
            (uri.path.isEmpty() || uri.path == "/")
    }.getOrDefault(false)

    companion object {
        const val key = "network"

        fun decode(raw: String?): NetworkSettings = runCatching {
            val json = JSONObject(raw ?: "{}")
            NetworkSettings(json.optString("api"), json.optString("images"), json.optString("proxy"))
                .validated() ?: NetworkSettings()
        }.getOrDefault(NetworkSettings())
    }
}

@Composable
internal fun NetworkDialog(
    saved: NetworkSettings,
    onClose: () -> Unit,
    probe: suspend (NetworkSettings) -> JSONObject,
    clearCache: suspend () -> Unit,
    onSave: suspend (NetworkSettings) -> Unit,
) {
    var api by remember { mutableStateOf(saved.api) }
    var images by remember { mutableStateOf(saved.images) }
    var proxy by remember { mutableStateOf(saved.proxy) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun runOperation(action: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                action()
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                status = "操作失败，请重试。"
            } finally {
                busy = false
            }
        }
    }

    fun useSettings(action: suspend (NetworkSettings) -> Unit) {
        val candidate = NetworkSettings(api, images, proxy).validated()
        if (candidate == null) {
            status = "请输入有效的 HTTPS 线路或代理地址。"
            return
        }
        runOperation { action(candidate) }
    }

    Dialog(onDismissRequest = { if (!busy) onClose() }) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("网络设置", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(api, { api = it }, modifier = Modifier.fillMaxWidth(), label = { Text("API 线路") }, singleLine = true, enabled = !busy)
                OutlinedTextField(images, { images = it }, modifier = Modifier.fillMaxWidth(), label = { Text("CDN 线路") }, singleLine = true, enabled = !busy)
                OutlinedTextField(proxy, { proxy = it }, modifier = Modifier.fillMaxWidth(), label = { Text("代理地址") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !busy)
                Text("线路留空使用默认地址，代理留空时直连。")
                TextButton(enabled = !busy, onClick = {
                    runOperation {
                        clearCache()
                        status = "已清理阅读缓存。"
                    }
                }) { Text("清理阅读缓存") }
                if (status.isNotEmpty()) Text(status)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = !busy, onClick = onClose) { Text("关闭") }
                    TextButton(enabled = !busy, onClick = { useSettings { candidate ->
                        status = "探测中…"
                        val result = probe(candidate)
                        status = listOf("API" to "api", "CDN" to "image").joinToString("\n") { (label, key) ->
                            val route = result.optJSONObject(key)
                            if (route == null) "$label 连接失败" else "$label ${route.getLong("milliseconds")} ms（HTTP ${route.getInt("status")}）"
                        }
                    } }) { Text("探测") }
                    Button(enabled = !busy, onClick = { useSettings { onSave(it) } }) { Text("保存") }
                }
            }
        }
    }
}
