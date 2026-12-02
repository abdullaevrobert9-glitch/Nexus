package com.nikeboss.messenger

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikeboss.messenger.network.DialogData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

@Composable
fun DmScreen(
    dialog: DialogData,
    token: String,
    colors: AppColors,
    accentColor: Color,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val api = remember { createApi() }
    val bearer = "Bearer $token"
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val messages = remember { mutableStateListOf<ChatMsg>() }
    val socketRef = remember { arrayOfNulls<WebSocket>(1) }
    var inputText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("подключение…") }

    LaunchedEffect(dialog.id, token) {
        val client = OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
        try {
            while (true) {
                val history = withContext(Dispatchers.IO) {
                    runCatching { api.getDialogMessages(bearer, dialog.id).execute().body()?.messages }.getOrNull()
                }
                if (history != null) {
                    messages.clear()
                    messages.addAll(history.map { it.toChatMsg() })
                }

                val closed = CompletableDeferred<Unit>()
                val request = Request.Builder().url(wsUrl()).build()
                socketRef[0] = client.newWebSocket(request, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                        val hello = JSONObject()
                            .put("type", "auth")
                            .put("token", token)
                            .put("channel_id", 0)
                        webSocket.send(hello.toString())
                        scope.launch { status = "" }
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val m = try { JSONObject(text) } catch (e: Exception) { return }
                        if (m.optString("type") == "private" && m.optInt("dialog_id") == dialog.id) {
                            val item = ChatMsg(
                                text = m.optString("text"),
                                username = m.optString("username"),
                                nickname = m.optString("nickname"),
                                avatar = m.optString("avatar", "👤"),
                                avatarUrl = m.optString("avatar_url", ""),
                                msgType = m.optString("msg_type", "text").ifEmpty { "text" },
                                fileUrl = m.optString("file_url", "").ifEmpty { null },
                                fileName = m.optString("file_name", "").ifEmpty { null }
                            )
                            scope.launch { messages.add(item) }
                        }
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        closed.complete(Unit)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
                        closed.complete(Unit)
                    }
                })

                closed.await()
                socketRef[0] = null
                status = "переподключение…"
                delay(3000)
            }
        } finally {
            socketRef[0]?.close(1000, "bye")
            socketRef[0] = null
            client.dispatcher.executorService.shutdown()
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.size - 1)
    }

    fun sendPayload(text: String, type: String, fileUrl: String?, fileName: String?): Boolean {
        val ws = socketRef[0] ?: return false
        val payload = JSONObject()
            .put("type", "dm")
            .put("dialog_id", dialog.id)
            .put("text", text)
            .put("msg_type", type)
            .put("file_url", fileUrl ?: "")
            .put("file_name", fileName ?: "")
            .toString()
        return ws.send(payload)
    }

    fun send() {
        val text = inputText.trim()
        if (text.isEmpty()) return
        if (sendPayload(text, "text", null, null)) {
            inputText = ""
        } else {
            status = "нет соединения, попробуй через секунду"
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            status = "загрузка файла…"
            scope.launch {
                val res = uploadAttachment(context, bearer, uri)
                if (res != null && res.ok && res.url != null) {
                    if (sendPayload(inputText.trim(), res.type ?: "file", res.url, res.name)) {
                        inputText = ""
                        status = ""
                    } else {
                        status = "нет соединения, попробуй через секунду"
                    }
                } else {
                    status = "не удалось загрузить файл"
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bg)) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("←", fontSize = 24.sp, color = accentColor, modifier = Modifier.clickable { onBack() }.padding(end = 16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(dialog.user.nickname, color = accentColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (status.isNotEmpty()) Text(status, color = colors.dim, fontSize = 12.sp)
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages) { msg ->
                    val partner = msg.username == dialog.user.username
                    val mine = !partner
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
                    ) {
                        Box(
                            modifier = Modifier
                                .widthIn(max = 280.dp)
                                .background(
                                    brush = if (mine) Brush.horizontalGradient(listOf(accentColor.copy(alpha = 0.3f), accentColor.copy(alpha = 0.1f)))
                                    else Brush.horizontalGradient(listOf(colors.card, colors.card)),
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .border(1.dp, if (mine) accentColor else colors.dim.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
                                .padding(12.dp)
                        ) {
                            Column {
                                if (partner) Text(msg.nickname, color = accentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
                                MsgBody(msg, colors, accentColor)
                            }
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("📎", fontSize = 26.sp, modifier = Modifier.clickable { picker.launch("*/*") }.padding(end = 8.dp))
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Сообщение...", color = colors.dim) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { send() },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                    modifier = Modifier.size(56.dp),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("➤", fontSize = 20.sp, color = Color.White)
                }
            }
        }
    }
}
