package app.jasmine.nativeclient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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

internal class AccountSession private constructor(val uid: Long, val username: String, val payload: JSONObject) {
    fun encode(): String = payload.toString()

    companion object {
        const val key = "account"

        fun decode(raw: String?): AccountSession? = raw?.let {
            runCatching {
                val json = JSONObject(it)
                val uid = json.getLong("uid")
                val username = json.getString("username")
                if (uid <= 0 || username.isBlank() || json.getString("cookies").isBlank()) null
                else AccountSession(uid, username, json)
            }.getOrNull()
        }
    }
}

@Composable
internal fun AccountDialog(
    session: AccountSession?,
    onClose: () -> Unit,
    login: suspend (String, String) -> Unit,
    logout: suspend () -> Unit,
    checkIn: suspend () -> String,
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var switching by remember { mutableStateOf(session == null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun request(action: suspend () -> Unit) {
        busy = true
        failed = false
        scope.launch {
            try {
                action()
                password = ""
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    Dialog(onDismissRequest = { if (!busy) onClose() }) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (switching) "登录 JM 账号" else "JM 账号", style = MaterialTheme.typography.titleLarge)
                if (switching) {
                    OutlinedTextField(username, { username = it }, label = { Text("用户名") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(password, { password = it }, label = { Text("密码") }, singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    Button(enabled = !busy && username.isNotBlank() && password.isNotEmpty(), onClick = { request { login(username, password) } }) {
                        Text(if (busy) "登录中…" else "登录")
                    }
                } else if (session != null) {
                    Text(session.username)
                    Row {
                        TextButton(enabled = !busy, onClick = { switching = true }) { Text("切换账号") }
                        TextButton(enabled = !busy, onClick = { request { logout() } }) { Text("退出账号") }
                    }
                    TextButton(enabled = !busy, onClick = { request { status = checkIn() } }) { Text("账号签到") }
                    if (status.isNotBlank()) Text(status)
                }
                if (failed) Text("账号操作失败，请核对凭据或网络。", color = MaterialTheme.colorScheme.error)
                TextButton(enabled = !busy, onClick = onClose) { Text("关闭") }
            }
        }
    }
}
