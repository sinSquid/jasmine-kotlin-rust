package app.jasmine.nativeclient

import android.text.Html
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URI

private data class CommentLine(val id: Long?, val user: String, val username: String, val avatar: String, val text: String, val depth: Int, val spoiler: Boolean)
private const val websiteVerificationMessage = "网页线路要求浏览器验证。请使用可直接登录的官方网页线路。"

@Composable
internal fun Discussion(gateway: ReaderGateway, album: Long, account: AccountSession?, close: () -> Unit) {
    var rows by remember(album) { mutableStateOf<List<CommentLine>>(emptyList()) }
    var page by remember(album) { mutableIntStateOf(1) }
    var attempt by remember(album) { mutableIntStateOf(0) }
    var count by remember(album) { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(true) }
    var draft by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf<CommentLine?>(null) }
    var website by remember { mutableStateOf("https://18comic.vip") }
    var username by remember { mutableStateOf(account?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var webSession by remember { mutableStateOf<JSONObject?>(null) }
    var login by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var postStatus by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun sendComment() {
        val session = webSession
        if (session == null) { login = true; return }
        sending = true
        postStatus = ""
        scope.launch {
            try {
                gateway.publishComment(website.trim(), session, album, draft, reply?.id, reply?.username.orEmpty())
                draft = ""
                reply = null
                rows = emptyList()
                count = 0
                page = 1
                attempt++
                postStatus = "已提交评论"
            } catch (canceled: CancellationException) { throw canceled }
            catch (_: WebsiteVerificationRequired) { postStatus = websiteVerificationMessage; webSession = null }
            catch (_: Exception) { postStatus = "提交失败，请检查网页线路或重新登录。"; webSession = null }
            finally { sending = false }
        }
    }
    LaunchedEffect(gateway, album, page, attempt) {
        loading = true
        failed = false
        try {
            val data = gateway.comments(album, page)
            val list = data.optJSONArray("list")
            val number = list?.length() ?: 0
            rows = rows + buildList {
                for (index in 0 until number) list?.optJSONObject(index)?.let { addComments(it, this, 0) }
            }
            count += number
            val total = data.optString("total").toIntOrNull()
            more = number > 0 && (total == null || count < total)
        } catch (canceled: CancellationException) {
            throw canceled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    Dialog(onDismissRequest = close) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("评论", style = MaterialTheme.typography.titleLarge)
                LazyColumn(Modifier.heightIn(max = if (account != null) 320.dp else 500.dp)) {
                    items(rows) { comment ->
                        var visible by remember(comment) { mutableStateOf(!comment.spoiler) }
                        Column(Modifier.padding(start = (comment.depth * 12).dp, top = 8.dp, bottom = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val avatar by produceState<Bitmap?>(null, gateway, comment.avatar) {
                                    if (comment.avatar.isNotBlank()) {
                                        value = try { gateway.avatar(comment.avatar) }
                                        catch (canceled: CancellationException) { throw canceled }
                                        catch (_: Exception) { null }
                                    }
                                }
                                avatar?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(32.dp)) }
                                if (comment.user.isNotBlank()) Text(comment.user, style = MaterialTheme.typography.labelLarge)
                            }
                            if (visible) Text(comment.text) else TextButton(onClick = { visible = true }) { Text("显示剧透") }
                            if (account != null && comment.id != null) TextButton(onClick = { reply = comment }) { Text("回复") }
                        }
                    }
                    item {
                        when {
                            loading -> CircularProgressIndicator(Modifier.padding(12.dp))
                            failed -> TextButton(onClick = { attempt++ }) { Text("评论加载失败，重试") }
                            rows.isEmpty() -> Text("暂无评论")
                            more -> TextButton(onClick = { page++ }) { Text("加载更多评论") }
                        }
                    }
                }
                if (account != null) {
                    reply?.let { item -> TextButton(onClick = { reply = null }) { Text("回复 ${item.user} · 取消") } }
                    OutlinedTextField(draft, { draft = it.take(3000) }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("评论内容") }, minLines = 1, maxLines = 3, enabled = !sending)
                    Button(enabled = !sending && draft.isNotBlank(), onClick = ::sendComment) { Text("提交评论") }
                }
                if (postStatus.isNotEmpty()) Text(postStatus)
                TextButton(onClick = close) { Text("关闭") }
            }
        }
    }
    if (login) Dialog(onDismissRequest = { if (!sending) login = false }) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("登录网页端发表评论", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(website, { website = it }, label = { Text("网页线路 HTTPS 地址") }, singleLine = true)
                OutlinedTextField(username, { username = it }, label = { Text("用户名") }, singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text("密码") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (postStatus.isNotEmpty()) Text(postStatus)
                Row {
                    TextButton(enabled = !sending, onClick = { login = false; password = "" }) { Text("取消") }
                    Button(enabled = !sending && username.isNotBlank() && password.isNotEmpty(), onClick = {
                        val valid = runCatching { URI(website.trim()).let { it.scheme == "https" && it.host != null && it.userInfo == null } }.getOrDefault(false)
                        if (!valid) { postStatus = "请输入 HTTPS 网页线路"; return@Button }
                        sending = true
                        scope.launch {
                            try {
                                webSession = gateway.discussionLogin(website.trim(), username, password)
                                login = false
                                postStatus = "网页端已登录，可以提交评论。"
                            } catch (canceled: CancellationException) { throw canceled }
                            catch (_: WebsiteVerificationRequired) { postStatus = websiteVerificationMessage }
                            catch (_: Exception) { postStatus = "网页登录失败，请检查线路或账号。" }
                            finally { sending = false; password = "" }
                        }
                    }) { Text("登录网页端") }
                }
            }
        }
    }
}

private fun addComments(item: JSONObject, rows: MutableList<CommentLine>, depth: Int) {
    if (depth > 5) return
    val rawText = item.optString("content", "")
    rows += CommentLine(item.optString("CID").toLongOrNull(), item.optString("nickname").ifBlank { item.optString("username") }, item.optString("username"), item.optString("photo"),
        Html.fromHtml(rawText, Html.FROM_HTML_MODE_LEGACY).toString().trim(), depth,
        item.optString("spoiler") == "2" || item.optBoolean("is_spoiler"))
    val replies = item.optJSONArray("replys") ?: return
    for (index in 0 until replies.length()) replies.optJSONObject(index)?.let { addComments(it, rows, depth + 1) }
}
