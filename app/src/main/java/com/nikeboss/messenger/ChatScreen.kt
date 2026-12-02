package com.nikeboss.messenger

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.nikeboss.messenger.data.Channel
import com.nikeboss.messenger.network.ChannelInfo
import com.nikeboss.messenger.network.ChannelInfoResponse
import com.nikeboss.messenger.network.FindResponse
import com.nikeboss.messenger.network.SimpleResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ChatMsg(
    val id: Int = 0,
    val text: String,
    val username: String,
    val nickname: String,
    val avatar: String? = null,
    val avatarUrl: String? = null,
    val replyToId: Int? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val msgType: String = "text",
    val fileUrl: String? = null,
    val fileName: String? = null
)

fun formatTime(timestamp: Long): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    channel: Channel,
    colors: AppColors,
    accentColor: Color,
    token: String,
    currentUsername: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val api = remember { createApi() }
    val bearer = "Bearer $token"
    val serverChannelId = if (channel.name == "Общий") 1 else channel.id
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val messages = remember { mutableStateListOf<ChatMsg>() }
    var inputText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("подключение…") }
    var replyingTo by remember { mutableStateOf<ChatMsg?>(null) }
    var showChannelInfo by remember { mutableStateOf(false) }
    var lastMessageId by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        val history = withContext(Dispatchers.IO) {
            runCatching { api.getChannelMessages(serverChannelId).execute().body()?.messages }.getOrNull()
        }
        if (history != null) {
            messages.addAll(history.map { it.toChatMsg() })
            lastMessageId = history.maxOfOrNull { it.id } ?: 0
            status = ""
        } else {
            status = "нет сети"
        }

        while (true) {
            delay(2000)
            val fresh = withContext(Dispatchers.IO) {
                runCatching { api.getChannelMessages(serverChannelId).execute().body()?.messages }.getOrNull()
            }
            if (fresh != null) {
                val added = fresh.filter { m -> m.id > lastMessageId && messages.none { it.id == m.id } }
                added.forEach { messages.add(it.toChatMsg()) }
                lastMessageId = maxOf(lastMessageId, fresh.maxOfOrNull { it.id } ?: 0)
                if (status == "нет сети") status = ""
            } else {
                status = "нет сети"
            }
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.size - 1)
    }

    fun postMessage(text: String, type: String, fileUrl: String?, fileName: String?) {
        val pairs = mutableListOf<Pair<String, Any>>("text" to text, "msg_type" to type)
        if (fileUrl != null) pairs.add("file_url" to fileUrl)
        if (fileName != null) pairs.add("file_name" to fileName)
        val replyId = replyingTo?.id ?: 0
        if (replyId != 0) pairs.add("reply_to_id" to replyId)
        api.sendMessage(serverChannelId, bearer, jsonBody(*pairs.toTypedArray())).enqueue(object : Callback<Unit> {
            override fun onResponse(call: Call<Unit>, response: Response<Unit>) {
                if (response.isSuccessful) {
                    inputText = ""
                    replyingTo = null
                } else {
                    status = "Ошибка отправки"
                }
            }
            override fun onFailure(call: Call<Unit>, t: Throwable) {
                status = "Ошибка сети: ${t.message}"
            }
        })
    }

    fun send() {
        val text = inputText.trim()
        if (text.isEmpty()) return
        postMessage(text, "text", null, null)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            status = "загрузка файла…"
            scope.launch {
                val res = uploadAttachment(context, bearer, uri)
                if (res != null && res.ok && res.url != null) {
                    postMessage(inputText.trim(), res.type ?: "file", res.url, res.name)
                    status = ""
                } else {
                    status = "не удалось загрузить файл"
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bg)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gridSize = 40.dp.toPx(); val color = accentColor.copy(alpha = 0.05f)
            var x = 0f; while (x < size.width) { drawLine(color, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx()); x += gridSize }
            var y = 0f; while (y < size.height) { drawLine(color, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()); y += gridSize }
        }

        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("←", fontSize = 24.sp, color = accentColor, modifier = Modifier.clickable { onBack() }.padding(end = 12.dp))
                Box(modifier = Modifier.size(40.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Text(channel.icon, fontSize = 20.sp)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(channel.name, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (status.isNotEmpty()) Text(status, color = colors.dim, fontSize = 12.sp) else Text("онлайн", color = OkGreen, fontSize = 12.sp)
                }
                Text("⋮", fontSize = 24.sp, color = accentColor, modifier = Modifier.clickable { showChannelInfo = true }.padding(8.dp))
            }

            LazyColumn(state = listState, modifier = Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(messages) { msg ->
                    val own = currentUsername.isNotEmpty() && msg.username == currentUsername
                    val replyMsg = if (msg.replyToId != null) messages.find { it.id == msg.replyToId } else null

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (own) Arrangement.End else Arrangement.Start,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        if (!own) {
                            Box(modifier = Modifier.size(28.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                                if (!msg.avatarUrl.isNullOrEmpty()) AsyncImage(model = msg.avatarUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape))
                                else Text(msg.avatar ?: "👤", fontSize = 14.sp)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                        }

                        Column(horizontalAlignment = if (own) Alignment.End else Alignment.Start) {
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 280.dp)
                                    .background(
                                        brush = if (own) Brush.horizontalGradient(listOf(accentColor.copy(alpha = 0.3f), accentColor.copy(alpha = 0.1f))) else Brush.horizontalGradient(listOf(colors.card, colors.card)),
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .border(1.dp, if (own) accentColor else colors.dim.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
                                    .combinedClickable(
                                        onClick = { },
                                        onLongClick = { replyingTo = msg }
                                    )
                                    .padding(12.dp)
                            ) {
                                Column {
                                    if (replyMsg != null) {
                                        Box(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp).background(colors.bg.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(6.dp)) {
                                            Column {
                                                Text(replyMsg.nickname, color = accentColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                Text(if (replyMsg.text.isNotEmpty()) replyMsg.text else "📎 Вложение", color = colors.dim, fontSize = 12.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                    if (!own) Text(msg.nickname, color = accentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
                                    MsgBody(msg, colors, accentColor)
                                }
                            }
                            Text(text = formatTime(msg.timestamp), color = colors.dim, fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp))
                        }
                    }
                }
            }

            if (replyingTo != null) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).background(colors.card, RoundedCornerShape(8.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ответ на ${replyingTo?.nickname}", color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(replyingTo?.text?.ifEmpty { "📎 Вложение" } ?: "", color = colors.dim, fontSize = 12.sp, maxLines = 1)
                    }
                    Text("✕", color = colors.dim, modifier = Modifier.clickable { replyingTo = null }.padding(start = 8.dp))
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

    if (showChannelInfo) {
        ChannelInfoDialog(
            channelId = serverChannelId,
            token = token,
            colors = colors,
            accentColor = accentColor,
            onDismiss = { showChannelInfo = false },
            onDeleted = { onBack() }
        )
    }
}

@Composable
fun ChannelInfoDialog(
    channelId: Int,
    token: String,
    colors: AppColors,
    accentColor: Color,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit
) {
    val api = remember { createApi() }
    var info by remember { mutableStateOf<ChannelInfo?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var isOwner by remember { mutableStateOf(false) }

    LaunchedEffect(channelId) {
        api.getChannelInfo("Bearer $token", channelId).enqueue(object : Callback<ChannelInfoResponse> {
            override fun onResponse(call: Call<ChannelInfoResponse>, response: Response<ChannelInfoResponse>) {
                loading = false
                val ch = response.body()?.channel
                if (response.isSuccessful && ch != null) {
                    info = ch
                    name = ch.name
                    desc = ch.description
                    api.getMe("Bearer $token").enqueue(object : Callback<FindResponse> {
                        override fun onResponse(call: Call<FindResponse>, res: Response<FindResponse>) {
                            isOwner = res.body()?.user?.id == ch.ownerId
                        }
                        override fun onFailure(call: Call<FindResponse>, t: Throwable) {}
                    })
                } else { error = "Ошибка загрузки" }
            }
            override fun onFailure(call: Call<ChannelInfoResponse>, t: Throwable) { loading = false; error = "Сеть: ${t.message}" }
        })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = { Text("Управление каналом", color = accentColor) },
        text = {
            if (loading) {
                CircularProgressIndicator(color = accentColor)
            } else if (info != null) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                            Text(info!!.icon ?: "◆", fontSize = 24.sp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(info!!.name, color = colors.text, fontWeight = FontWeight.Bold)
                            Text("${info!!.membersCount} подписчиков", color = colors.dim, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    if (isOwner) {
                        Text("Настройки (владелец)", color = accentColor, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor), modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Описание") }, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor), modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            api.updateChannel("Bearer $token", channelId, jsonBody("name" to name, "description" to desc)).enqueue(object : Callback<SimpleResponse> {
                                override fun onResponse(call: Call<SimpleResponse>, response: Response<SimpleResponse>) {
                                    if (response.isSuccessful) onDismiss()
                                }
                                override fun onFailure(call: Call<SimpleResponse>, t: Throwable) {}
                            })
                        }, colors = ButtonDefaults.buttonColors(containerColor = accentColor), modifier = Modifier.fillMaxWidth()) { Text("Сохранить", color = Color.White) }

                        if (info!!.inviteCode != null) {
                            Spacer(Modifier.height(8.dp))
                            Text("Код приглашения: ${info!!.inviteCode}", color = accentColor, fontWeight = FontWeight.Bold)
                        }

                        Spacer(Modifier.height(16.dp))
                        Button(onClick = {
                            api.deleteChannel("Bearer $token", channelId).enqueue(object : Callback<SimpleResponse> {
                                override fun onResponse(call: Call<SimpleResponse>, response: Response<SimpleResponse>) {
                                    if (response.isSuccessful) onDeleted()
                                }
                                override fun onFailure(call: Call<SimpleResponse>, t: Throwable) {}
                            })
                        }, colors = ButtonDefaults.buttonColors(containerColor = ErrRed), modifier = Modifier.fillMaxWidth()) { Text("Удалить канал", color = Color.White) }
                    } else {
                        Text("Ты не владелец. Только чтение.", color = colors.dim)
                    }
                }
            } else {
                Text(error, color = ErrRed)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть", color = accentColor) } }
    )
}
