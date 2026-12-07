package app.jasmine.nativeclient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

internal enum class NetworkRoute(val title: String, val defaultOrigin: String, val initialHosts: List<String>) {
    Api("API", "https://www.cdngwc.net", listOf(
        "www.cdnutc.cc", "www.cdnbtd.cc", "www.cdngwc.net", "www.cdngwc.club",
    )),
    Images("图源", "https://cdn-msp.jmdanjonproxy.vip", listOf(
        "cdn-msp.jmdanjonproxy.vip", "cdn-msp2.jmdanjonproxy.vip", "cdn-msp3.jmdanjonproxy.vip",
        "cdn-msp12.jmdanjonproxy.xyz", "cdn-msp.jmapiproxy1.cc", "cdn-msp.jmapiproxy3.cc",
        "cdn-msp2.jmapiproxy1.cc", "cdn-msp2.jmapiproxy3.cc", "cdn-msp3.jmapiproxy3.cc",
        "tencent.jmdanjonproxy.xyz",
    ));

    val key: String get() = name.lowercase(Locale.ROOT)
}

internal data class NetworkSettings(val api: String = "", val images: String = "", val proxy: String = "") {
    fun encode(): String = JSONObject().put("api", api).put("images", images).put("proxy", proxy).toString()

    fun origin(route: NetworkRoute): String = when (route) {
        NetworkRoute.Api -> api
        NetworkRoute.Images -> images
    }.ifEmpty { route.defaultOrigin }

    fun withOrigin(route: NetworkRoute, origin: String): NetworkSettings {
        val override = origin.takeUnless { it == route.defaultOrigin }.orEmpty()
        return when (route) {
            NetworkRoute.Api -> copy(api = override)
            NetworkRoute.Images -> copy(images = override)
        }
    }

    fun validated(): NetworkSettings? {
        val checkedApi = if (api.isBlank()) "" else httpsOrigin(api) ?: return null
        val checkedImages = if (images.isBlank()) "" else httpsOrigin(images) ?: return null
        val checkedProxy = proxy.trim()
        if (!validProxy(checkedProxy)) return null
        return NetworkSettings(checkedApi, checkedImages, checkedProxy)
    }

    companion object {
        const val key = "network"

        fun decode(raw: String?): NetworkSettings = runCatching {
            val json = JSONObject(raw ?: "{}")
            NetworkSettings(json.optString("api"), json.optString("images"), json.optString("proxy"))
                .validated() ?: NetworkSettings()
        }.getOrDefault(NetworkSettings())

        fun apiOrigin(raw: String?): String = raw?.let(::httpsOrigin) ?: NetworkRoute.Api.defaultOrigin
    }
}

private fun httpsOrigin(input: String): String? = runCatching {
    val text = input.trim()
    if (text.isEmpty() || text.length > 320) return null
    val uri = URI(if ("://" in text) text else "https://$text")
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.host == null || uri.userInfo != null ||
        uri.query != null || uri.fragment != null || uri.path !in listOf("", "/") ||
        (uri.port != -1 && uri.port !in 1..65535)
    ) return null
    val port = if (uri.port == 443) -1 else uri.port
    URI("https", null, uri.host.lowercase(Locale.ROOT), port, null, null, null).toString()
}.getOrNull()

private fun validProxy(text: String): Boolean = text.isEmpty() || runCatching {
    val uri = URI(text)
    uri.scheme in setOf("http", "https", "socks5", "socks5h") && uri.host != null &&
        (uri.port == -1 || uri.port in 1..65535) && uri.query == null && uri.fragment == null &&
        (uri.path.isEmpty() || uri.path == "/")
}.getOrDefault(false)

internal data class RouteDirectory(
    val api: List<String> = emptyList(),
    val images: List<String> = emptyList(),
    val customApi: List<String> = emptyList(),
    val customImages: List<String> = emptyList(),
) {
    fun official(route: NetworkRoute): List<String> {
        val discovered = if (route == NetworkRoute.Api) api else images
        return discovered.ifEmpty { route.initialHosts.map { "https://$it" } }
    }

    fun custom(route: NetworkRoute): List<String> = if (route == NetworkRoute.Api) customApi else customImages

    fun withCustom(route: NetworkRoute, hosts: List<String>): RouteDirectory =
        if (route == NetworkRoute.Api) copy(customApi = hosts) else copy(customImages = hosts)

    fun encode(): String = JSONObject()
        .put("api", JSONArray(api))
        .put("images", JSONArray(images))
        .put("customApi", JSONArray(customApi))
        .put("customImages", JSONArray(customImages))
        .toString()

    companion object {
        const val key = "network_routes"

        fun decode(raw: String?, saved: NetworkSettings): RouteDirectory {
            if (raw == null) {
                val initial = RouteDirectory()
                val api = saved.origin(NetworkRoute.Api)
                val images = saved.origin(NetworkRoute.Images)
                return initial.copy(
                    customApi = listOf(api).filterNot(initial.official(NetworkRoute.Api)::contains),
                    customImages = listOf(images).filterNot(initial.official(NetworkRoute.Images)::contains),
                )
            }
            return runCatching {
                val value = JSONObject(raw)
                RouteDirectory(value.origins("api"), value.origins("images"),
                    value.origins("customApi"), value.origins("customImages"))
            }.getOrDefault(RouteDirectory())
        }
    }
}

internal data class RouteRefresh(val api: List<String>, val images: List<String>) {
    companion object {
        fun decode(value: JSONObject) = RouteRefresh(value.origins("api"), value.origins("images"))
    }
}

private fun JSONObject.origins(key: String): List<String> {
    val values = optJSONArray(key) ?: return emptyList()
    return (0 until values.length()).mapNotNull { httpsOrigin(values.optString(it, "")) }.distinct()
}

@Composable
internal fun NetworkDialog(
    saved: NetworkSettings,
    onClose: () -> Unit,
    loadDirectory: suspend () -> RouteDirectory,
    saveDirectory: suspend (RouteDirectory) -> Unit,
    refresh: suspend (NetworkSettings) -> RouteRefresh,
    probe: suspend (NetworkSettings, NetworkRoute) -> JSONObject,
    clearCache: suspend () -> Unit,
    onSave: suspend (NetworkSettings) -> Unit,
) {
    var settings by remember { mutableStateOf(saved) }
    var directory by remember { mutableStateOf<RouteDirectory?>(null) }
    var picker by remember { mutableStateOf<NetworkRoute?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { directory = loadDirectory() }

    fun runOperation(action: suspend () -> Unit) {
        if (busy) return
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

    fun validSettings(): NetworkSettings? = settings.validated().also {
        if (it == null) status = "请输入有效的代理地址。"
    }

    val routes = directory
    val selectedRoute = picker
    if (selectedRoute != null && routes != null) {
        RoutePicker(
            route = selectedRoute,
            selected = settings.origin(selectedRoute),
            directory = routes,
            onClose = { picker = null },
            onSelect = {
                settings = settings.withOrigin(selectedRoute, it)
                picker = null
            },
            onCustomChanged = { next ->
                saveDirectory(next)
                directory = next
                val chosen = settings.origin(selectedRoute)
                if (chosen in routes.custom(selectedRoute) && chosen !in next.custom(selectedRoute) &&
                    chosen !in next.official(selectedRoute)
                ) {
                    settings = settings.withOrigin(selectedRoute, selectedRoute.defaultOrigin)
                }
            },
            probe = { origin ->
                val candidate = settings.withOrigin(selectedRoute, origin).validated()
                if (candidate == null) "代理地址无效" else {
                    val result = probe(candidate, selectedRoute)
                    "${result.getLong("milliseconds")} ms（HTTP ${result.getInt("status")}）"
                }
            },
        )
        return
    }

    Dialog(onDismissRequest = { if (!busy) onClose() }) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(
                Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("网络设置", style = MaterialTheme.typography.titleLarge)
                for (route in NetworkRoute.entries) {
                    TextButton(
                        enabled = !busy && routes != null,
                        onClick = { picker = route },
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Text("${route.title}线路")
                            Text(settings.origin(route).removePrefix("https://"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                OutlinedTextField(
                    settings.proxy, { settings = settings.copy(proxy = it) },
                    modifier = Modifier.fillMaxWidth(), label = { Text("代理地址") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !busy,
                )
                Text("代理留空时直连。切换线路后点保存。")
                TextButton(enabled = !busy && routes != null, onClick = {
                    val candidate = validSettings() ?: return@TextButton
                    runOperation {
                        status = "正在更新 API 和图源线路…"
                        val result = refresh(candidate)
                        val previous = checkNotNull(routes)
                        val next = previous.copy(
                            api = result.api.ifEmpty { previous.api },
                            images = result.images.ifEmpty { previous.images },
                        )
                        if (next != routes) saveDirectory(next)
                        directory = next
                        status = listOf("API" to result.api, "图源" to result.images).joinToString("\n") { (name, hosts) ->
                            if (hosts.isEmpty()) "${name}更新失败，保留原列表。"
                            else "${name}已更新，${hosts.size} 条线路。"
                        }
                    }
                }) { Text("更新分流") }
                TextButton(enabled = !busy, onClick = {
                    runOperation {
                        clearCache()
                        status = "已清理阅读缓存。"
                    }
                }) { Text("清理阅读缓存") }
                if (status.isNotEmpty()) Text(status)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = !busy, onClick = onClose) { Text("关闭") }
                    Button(enabled = !busy, onClick = {
                        val candidate = validSettings() ?: return@Button
                    runOperation {
                        if (routes != null && (routes.customApi.isNotEmpty() || routes.customImages.isNotEmpty())) {
                            saveDirectory(routes)
                        }
                        onSave(candidate)
                    }
                    }) { Text("保存") }
                }
            }
        }
    }
}

@Composable
private fun RoutePicker(
    route: NetworkRoute,
    selected: String,
    directory: RouteDirectory,
    onClose: () -> Unit,
    onSelect: (String) -> Unit,
    onCustomChanged: suspend (RouteDirectory) -> Unit,
    probe: suspend (String) -> String,
) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var measuring by remember { mutableStateOf<String?>(null) }
    var measurements by remember { mutableStateOf(emptyMap<String, String>()) }
    val custom = directory.custom(route)
    val official = directory.official(route)
    val hosts = (listOf(selected, route.defaultOrigin) + official + custom).distinct()

    fun changeCustom(hosts: List<String>) {
        editing = true
        scope.launch {
            try {
                onCustomChanged(directory.withCustom(route, hosts))
                input = ""
                status = ""
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                status = "无法保存自定义线路。"
            } finally {
                editing = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!editing) onClose() },
        title = { Text("${route.title}线路") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(hosts, key = { it }) { origin ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                enabled = !editing,
                                onClick = { onSelect(origin) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(origin.removePrefix("https://"))
                                    val note = when {
                                        measuring == origin -> "测速中…"
                                        origin == selected -> "已选 · ${measurements[origin].orEmpty()}".trimEnd(' ', '·')
                                        origin in custom -> "自定义 · ${measurements[origin].orEmpty()}".trimEnd(' ', '·')
                                        else -> measurements[origin].orEmpty()
                                    }
                                    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            TextButton(enabled = measuring == null && !editing, onClick = {
                                measuring = origin
                                scope.launch {
                                    try {
                                        measurements = measurements + (origin to probe(origin))
                                    } catch (canceled: CancellationException) {
                                        throw canceled
                                    } catch (_: Exception) {
                                        measurements = measurements + (origin to "连接失败")
                                    } finally {
                                        measuring = null
                                    }
                                }
                            }) { Text("测速") }
                            if (origin in custom) {
                                TextButton(enabled = !editing, onClick = {
                                    changeCustom(custom - origin)
                                }) { Text("移除") }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    input, { input = it }, modifier = Modifier.fillMaxWidth(), enabled = !editing,
                    singleLine = true, label = { Text("自定义域名") },
                )
                if (status.isNotEmpty()) Text(status)
            }
        },
        dismissButton = { TextButton(enabled = !editing, onClick = onClose) { Text("返回") } },
        confirmButton = {
            TextButton(enabled = !editing && input.isNotBlank(), onClick = {
                val origin = httpsOrigin(input)
                when {
                    origin == null -> status = "请输入有效的 HTTPS 域名。"
                    origin in official || origin == route.defaultOrigin || origin in custom -> status = "此线路已在列表中。"
                    else -> changeCustom(custom + origin)
                }
            }) { Text("添加") }
        },
    )
}
