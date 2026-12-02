package com.nikeboss.messenger

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.gson.Gson
import com.nikeboss.messenger.data.AppDatabase
import com.nikeboss.messenger.data.Channel
import com.nikeboss.messenger.knox.KnoxLaunchButton
import com.nikeboss.messenger.network.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.util.concurrent.TimeUnit

val BgDark = Color(0xFF060608)
val BgCard = Color(0xFF0E0A0D)
val TextDim = Color(0xFF8A7A80)
val OkGreen = Color(0xFF22A55B)
val ErrRed = Color(0xFFE5484D)
val BASE_URL: String get() = AppSettings.serverUrl()

data class AppColors(val bg: Color, val card: Color, val text: Color, val dim: Color, val accent: Color, val isLight: Boolean)

fun getColors(theme: String, dir: File? = null): AppColors = when (theme) {
    "custom" -> if (dir != null) customColors(dir) else getColors("neon")
    "light" -> AppColors(Color(0xFFF4F5F9), Color.White, Color(0xFF1B1E25), Color(0xFF6B7280), Color(0xFF2F6BFF), true)
    "dark" -> AppColors(Color(0xFF101216), Color(0xFF1A1D23), Color(0xFFECEFF4), Color(0xFF8B93A1), Color(0xFF4C8DFF), false)
    "cyber" -> AppColors(Color(0xFF0A0F0A), Color(0xFF0D1A0D), Color(0xFFE0FFE0), Color(0xFF5A8A5A), Color(0xFF00FF41), false)
    "blood" -> AppColors(Color(0xFF0F0505), Color(0xFF1A0A0A), Color(0xFFFFE0E0), Color(0xFF8A5A5A), Color(0xFFB01212), false)
    else -> AppColors(BgDark, BgCard, Color(0xFFF0E8EA), TextDim, Color(0xFFFF1F3D), false)
}

private val sharedApi: ApiService by lazy {
    val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor(RetryInterceptor())
        .build()
    Retrofit.Builder()
        .baseUrl(BASE_URL)
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(ApiService::class.java)
}

fun createApi(): ApiService = sharedApi

fun jsonBody(vararg pairs: Pair<String, Any>) =
    Gson().toJson(mapOf(*pairs)).toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppSettings.init(filesDir)
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val errorFile = File(filesDir, "last_crash.txt")
                errorFile.writeText("Время: ${System.currentTimeMillis()}\n\n${throwable.stackTraceToString()}")
            } catch (e: Exception) { }
            defaultHandler?.uncaughtException(thread, throwable)
        }
        setContent { NikeBossApp() }
    }

    override fun onResume() {
        super.onResume()
        ThemeBus.bump()
    }
}

@Composable
fun NikeBossApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("NikeBossSettings", Context.MODE_PRIVATE) }
    var token by remember { mutableStateOf(prefs.getString("token", null)) }
    var username by remember { mutableStateOf(prefs.getString("username", "") ?: "") }
    var theme by remember { mutableStateOf(ThemeBus.readTheme(context.filesDir, prefs.getString("theme", "neon") ?: "neon")) }
    val resumeTick = ThemeBus.tick
    LaunchedEffect(resumeTick) {
        val t = withContext(Dispatchers.IO) { ThemeBus.readTheme(context.filesDir, theme) }
        if (t != theme) theme = t
        if (withContext(Dispatchers.IO) { AppSettings.consumeLogout(context.filesDir) }) {
            token = null; username = ""
            prefs.edit().remove("token").remove("username").apply()
        }
    }
    val colors = if (theme == "custom") remember(theme, resumeTick) { customColors(context.filesDir) } else getColors(theme)

    var crashLog by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        crashLog = withContext(Dispatchers.IO) {
            val errorFile = File(context.filesDir, "last_crash.txt")
            if (errorFile.exists()) errorFile.readText() else null
        }
    }

    val scheme = if (colors.isLight) {
        lightColorScheme(primary = colors.accent, onPrimary = Color.White, background = colors.bg, onBackground = colors.text, surface = colors.card, onSurface = colors.text, onSurfaceVariant = colors.dim, outline = colors.dim)
    } else {
        darkColorScheme(primary = colors.accent, onPrimary = Color.White, background = colors.bg, onBackground = colors.text, surface = colors.card, onSurface = colors.text, onSurfaceVariant = colors.dim, outline = colors.dim)
    }

    MaterialTheme(colorScheme = scheme) {
        val log = crashLog
        val t = token
        when {
            log != null -> CrashScreen(colors, log) { File(context.filesDir, "last_crash.txt").delete(); crashLog = null }
            t == null -> LoginScreen(colors) { tk, un ->
                token = tk; username = un
                prefs.edit().putString("token", tk).putString("username", un).apply()
            }
            else -> MainScreen(t, username, colors, theme, { nt -> 
                theme = nt
                prefs.edit().putString("theme", nt).apply()
                ThemeBus.writeTheme(context.filesDir, nt)
            }) {
                token = null; username = ""
                prefs.edit().remove("token").remove("username").apply()
            }
        }
    }
}

fun onAccent(accent: Color): Color =
    if ((accent.red * 0.299f + accent.green * 0.587f + accent.blue * 0.114f) > 0.6f) Color(0xFF05070C) else Color.White

@Composable
fun NexusMark(size: Int, accent: Color, dim: Color, tagline: String? = null) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size((size / 3).dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width((size / 3).dp))
            Text("NEXUS", fontSize = size.sp, fontWeight = FontWeight.Black, color = accent, letterSpacing = (size / 6).sp)
        }
        if (tagline != null) {
            Spacer(Modifier.height(4.dp))
            Text(tagline, color = dim, fontSize = 12.sp, letterSpacing = 2.sp)
        }
    }
}

@Composable
fun GridBackdrop(accent: Color) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val gridSize = 40.dp.toPx(); val color = accent.copy(alpha = 0.05f)
        var x = 0f; while (x < size.width) { drawLine(color, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx()); x += gridSize }
        var y = 0f; while (y < size.height) { drawLine(color, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()); y += gridSize }
    }
}

@Composable
fun GradientTitle(text: String, size: Int, accent: Color) {
    Text(text, fontSize = size.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
        style = MaterialTheme.typography.headlineLarge.copy(brush = Brush.horizontalGradient(listOf(accent, accent.copy(alpha = 0.6f)))))
}

@Composable
fun LoginScreen(colors: AppColors, onLoginSuccess: (String, String) -> Unit) {
    val accent = colors.accent
    var isRegister by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }
    val api = remember { createApi() }

    fun submit() {
        val u = username.trim()
        if (u.isBlank() || password.isBlank()) { errorText = "Заполни логин и пароль"; return }
        isLoading = true; errorText = ""
        val body = jsonBody("username" to u, "password" to password, "nickname" to u)
        val call = if (isRegister) api.register(body) else api.login(body)

        call.enqueue(object : Callback<AuthResponse> {
            override fun onResponse(call: Call<AuthResponse>, response: Response<AuthResponse>) {
                isLoading = false
                val tk = response.body()?.token
                val un = response.body()?.user?.username
                if (response.isSuccessful && response.body()?.ok == true && tk != null && un != null) {
                    onLoginSuccess(tk, un)
                } else {
                    val errorBody = response.errorBody()?.string()
                    errorText = friendlyError(response.code(), response.body()?.error ?: errorBody)
                }
            }
            override fun onFailure(call: Call<AuthResponse>, t: Throwable) {
                isLoading = false; errorText = friendlyNetError(t)
            }
        })
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bg), contentAlignment = Alignment.Center) {
        GridBackdrop(accent)
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            NexusMark(40, accent, colors.dim, "ЗАЩИЩЁННЫЙ МЕССЕНДЖЕР")
            Spacer(Modifier.height(6.dp))
            Text("Nova AI · KNOX · свой сервер", color = colors.dim, fontSize = 12.sp)
            Spacer(Modifier.height(28.dp))
            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(colors.card.copy(alpha = 0.92f))
                .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(24.dp)).padding(20.dp)) {
            Text(if (isRegister) "Создать аккаунт" else "Вход", color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))

            OutlinedTextField(value = username, onValueChange = { username = it.take(32) }, label = { Text("Логин") },
                singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accent), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { newText -> password = newText.take(100).replace("\n", "") },
                label = { Text("Пароль") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (!isLoading) submit() }),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accent),
                modifier = Modifier.fillMaxWidth()
            )

            if (errorText.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(errorText, color = ErrRed, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }

            Spacer(Modifier.height(24.dp))
            Button(onClick = { submit() }, enabled = !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                if (isLoading) CircularProgressIndicator(color = onAccent(accent), strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                else Text(if (isRegister) "Зарегистрироваться" else "Войти", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = onAccent(accent))
            }
            }
            Spacer(Modifier.height(20.dp))
            Text(text = if (isRegister) "Уже есть аккаунт? Войти" else "Нет аккаунта? Зарегистрироваться",
                color = accent, fontSize = 14.sp, modifier = Modifier.clickable { isRegister = !isRegister; errorText = "" }.padding(8.dp))
        }
    }
}

@Composable
fun DialogRow(d: DialogData, colors: AppColors, onClick: () -> Unit) {
    val accent = colors.accent
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.card).border(1.dp, accent.copy(alpha = 0.12f), RoundedCornerShape(18.dp)).clickable { onClick() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            if (d.user.avatarUrl != null) AsyncImage(model = d.user.avatarUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape))
            else Text(d.user.avatar ?: "👤", fontSize = 24.sp)
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(d.user.nickname, color = colors.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(d.lastText?.takeIf { it.isNotEmpty() } ?: ("@" + d.user.username), color = colors.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ChannelRow(channel: Channel, colors: AppColors, onClick: () -> Unit) {
    val accent = colors.accent
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.card).border(1.dp, accent.copy(alpha = 0.12f), RoundedCornerShape(18.dp)).clickable { onClick() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Text(channel.icon, fontSize = 20.sp)
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(channel.name, color = colors.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(channel.description, color = colors.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun EmptyHint(colors: AppColors, text: String) {
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = colors.dim, fontSize = 14.sp)
    }
}

@Composable
fun MainScreen(token: String, username: String, colors: AppColors, theme: String, onThemeChange: (String) -> Unit, onLogout: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.getDatabase(context) }
    val accent = colors.accent
    var selectedChannel by remember { mutableStateOf<Channel?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var showCreateChannel by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    val channels by db.channelDao().getAllChannels().collectAsState(initial = emptyList())
    val tabs = listOf("Основное", "Боты", "Каналы", "Новое", "Избранное")
    val api = remember { createApi() }
    val authHeader = "Bearer $token"
    var dmDialog by remember { mutableStateOf<DialogData?>(null) }
    var dialogs by remember { mutableStateOf<List<DialogData>>(emptyList()) }

    fun reloadDialogs() {
        api.getDialogs(authHeader).enqueue(object : Callback<DialogsResponse> {
            override fun onResponse(call: Call<DialogsResponse>, response: Response<DialogsResponse>) {
                val list = response.body()?.dialogs
                if (response.isSuccessful && list != null) dialogs = list
            }
            override fun onFailure(call: Call<DialogsResponse>, t: Throwable) { }
        })
    }

    LaunchedEffect(dmDialog) { if (dmDialog == null) reloadDialogs() }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val existing = db.channelDao().getAllChannels().first()
            if (existing.none { it.name == "Общий" }) db.channelDao().insertChannel(Channel(name = "Общий", description = "Главный канал NikeBoss"))
        }
    }

    BackHandler(enabled = showSettings || selectedChannel != null || dmDialog != null) {
        when { showSettings -> showSettings = false; dmDialog != null -> dmDialog = null; else -> selectedChannel = null }
    }

    val chosen = selectedChannel
    val openedDm = dmDialog
    if (showSettings) {
        SettingsScreen(token, colors, theme, onThemeChange, onBack = { showSettings = false }, onLogout = onLogout)
    } else if (openedDm != null) {
        DmScreen(dialog = openedDm, token = token, colors = colors, accentColor = accent, onBack = { dmDialog = null })
    } else if (chosen != null) {
        ChatScreen(channel = chosen, colors = colors, accentColor = accent, token = token, currentUsername = username, onBack = { selectedChannel = null })
    } else {
        Box(modifier = Modifier.fillMaxSize().background(colors.bg)) {
            GridBackdrop(accent)
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                Row(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    NexusMark(24, accent, colors.dim)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(modifier = Modifier.size(42.dp).clip(CircleShape).background(colors.card).border(1.dp, accent.copy(alpha = 0.3f), CircleShape).clickable { showFind = true }, contentAlignment = Alignment.Center) { Text("🔍", fontSize = 18.sp) }
                        Box(modifier = Modifier.size(42.dp).clip(CircleShape).background(colors.card).border(1.dp, accent.copy(alpha = 0.3f), CircleShape).clickable { showSettings = true }, contentAlignment = Alignment.Center) { Text("⚙️", fontSize = 18.sp) }
                    }
                }
                LazyRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tabs.size) { index ->
                        val isSelected = selectedTab == index
                        Box(modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (isSelected) accent.copy(alpha = 0.18f) else Color.Transparent).border(1.dp, if (isSelected) accent else colors.dim.copy(alpha = 0.25f), RoundedCornerShape(20.dp)).clickable { selectedTab = index }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(tabs[index], color = if (isSelected) accent else colors.dim, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        Box(modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(colors.card).clickable { showCreateChannel = true }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text("+", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                LazyColumn(modifier = Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (selectedTab) {
                        0, 2 -> {
                            if (channels.isEmpty()) item { EmptyHint(colors, "Каналов пока нет. Создай свой кнопкой ＋ или найди через 🔍") }
                            items(channels, key = { it.id }) { channel -> ChannelRow(channel, colors) { selectedChannel = channel } }
                        }
                        4 -> {
                            if (dialogs.isEmpty()) item { EmptyHint(colors, "Пока нет диалогов. Найди человека по ID через 🔍") }
                            items(dialogs) { d -> DialogRow(d, colors) { dmDialog = d } }
                        }
                        else -> item { EmptyHint(colors, "Здесь скоро что-то появится 🚀") }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { showHelp = true }, colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent), border = BorderStroke(1.dp, accent), shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).height(40.dp), contentPadding = PaddingValues(0.dp)) { Text("📚 Справочник", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    KnoxLaunchButton(accent, Modifier.weight(1f).height(40.dp))
                    Button(onClick = { showCreateChannel = true }, colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent), border = BorderStroke(1.dp, OkGreen), shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).height(40.dp), contentPadding = PaddingValues(0.dp)) { Text("＋ Создать", color = OkGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }

    if (showHelp) {
        AlertDialog(onDismissRequest = { showHelp = false }, containerColor = colors.card, title = { Text("Справочник", color = colors.accent) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("🔍 Поиск — люди по ID или @логину, каналы по названию или коду, сообщения по тексту.", color = colors.text, fontSize = 14.sp)
                    Text("＋ Создать — свой канал, публичный или приватный (вход по 6-значному коду).", color = colors.text, fontSize = 14.sp)
                    Text("⚙️ Настройки — тема, фото профиля, имя и пароль.", color = colors.text, fontSize = 14.sp)
                    Text("Избранное — твои личные диалоги.", color = colors.text, fontSize = 14.sp)
                }
            },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text("Понятно", color = colors.accent) } }
        )
    }

    if (showFind) {
        SmartSearchDialog(colors, token, onDismiss = { showFind = false }, onOpenDialog = { d -> showFind = false; selectedTab = 4; dmDialog = d }, onJoined = { c ->
            scope.launch(Dispatchers.IO) { try { db.channelDao().insertChannel(Channel(id = c.id, name = c.name, description = c.description, icon = c.icon ?: "◆", isPrivate = c.isPrivate, inviteCode = c.inviteCode)) } catch (e: Exception) { } }
        })
    }

    if (showCreateChannel) {
        CreateChannelDialog(colors, token, onDismiss = { showCreateChannel = false }, onCreated = { newChan ->
            showCreateChannel = false
            scope.launch(Dispatchers.IO) { db.channelDao().insertChannel(Channel(id = newChan.id, name = newChan.name, description = newChan.description, icon = newChan.icon ?: "◆", isPrivate = newChan.isPrivate, inviteCode = newChan.inviteCode)) }
        })
    }
}

@Composable
fun CreateChannelDialog(colors: AppColors, token: String, onDismiss: () -> Unit, onCreated: (ChannelResponse) -> Unit) {
    val api = remember { createApi() }
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var adminUsername by remember { mutableStateOf("") }
    var isPrivate by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val fieldColors = OutlinedTextFieldDefaults.colors(focusedBorderColor = colors.accent)

    AlertDialog(
        onDismissRequest = onDismiss, containerColor = colors.card, title = { Text("Создать канал", color = colors.accent) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Описание") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(value = adminUsername, onValueChange = { adminUsername = it }, label = { Text("Назначить админа (@username)") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { isPrivate = !isPrivate }) {
                    Checkbox(checked = isPrivate, onCheckedChange = { isPrivate = it }, colors = CheckboxDefaults.colors(checkedColor = colors.accent))
                    Text("Приватный (по 6-значному коду)", color = colors.text, fontSize = 14.sp)
                }
                if (error.isNotEmpty()) Text(error, color = ErrRed, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = !loading && name.isNotBlank(), onClick = {
                loading = true; error = ""
                val admin = adminUsername.trim().removePrefix("@")
                api.createChannel("Bearer $token", jsonBody("name" to name.trim(), "description" to desc.trim(), "icon" to "◆", "is_private" to if (isPrivate) 1 else 0)).enqueue(object : Callback<CreateChannelResponse> {
                    override fun onResponse(call: Call<CreateChannelResponse>, response: Response<CreateChannelResponse>) {
                        loading = false
                        val c = response.body()?.channel
                        if (response.isSuccessful && c != null) {
                            if (admin.isNotBlank()) api.addChannelAdmin("Bearer $token", c.id, jsonBody("username" to admin)).enqueue(object : Callback<SimpleResponse> {
                                override fun onResponse(call: Call<SimpleResponse>, response: Response<SimpleResponse>) { }
                                override fun onFailure(call: Call<SimpleResponse>, t: Throwable) { }
                            })
                            onCreated(c)
                        } else { error = "Ошибка создания канала" }
                    }
                    override fun onFailure(call: Call<CreateChannelResponse>, t: Throwable) { loading = false; error = "Ошибка сети" }
                })
            }) { Text(if (loading) "…" else "Создать", color = colors.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = colors.dim) } }
    )
}

@Composable
fun SectionCard(colors: AppColors, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.card).border(1.dp, colors.accent.copy(alpha = 0.12f), RoundedCornerShape(20.dp)).padding(16.dp), content = content)
}

@Composable
fun ThemeChip(modifier: Modifier, label: String, selected: Boolean, colors: AppColors, onClick: () -> Unit) {
    val accent = colors.accent
    Box(modifier = modifier.clip(RoundedCornerShape(12.dp)).background(if (selected) accent.copy(alpha = 0.2f) else Color.Transparent).border(1.dp, if (selected) accent else colors.dim.copy(alpha = 0.4f), RoundedCornerShape(12.dp)).clickable { onClick() }.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (selected) accent else colors.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SettingsScreen(token: String, colors: AppColors, theme: String, onThemeChange: (String) -> Unit, onBack: () -> Unit, onLogout: () -> Unit) {
    val api = remember { createApi() }
    val auth = "Bearer $token"
    val accent = colors.accent
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var userId by remember { mutableIntStateOf(0) }
    var nickname by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var avatar by remember { mutableStateOf("👤") }
    var avatarUrl by remember { mutableStateOf<String?>(null) }
    var oldPass by remember { mutableStateOf("") }
    var newPass by remember { mutableStateOf("") }
    var profileMsg by remember { mutableStateOf("") }
    var passMsg by remember { mutableStateOf("") }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val resetCtx = LocalContext.current
    val fieldColors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accent)
    val themes = listOf("light" to "☀️ Светлая", "dark" to "🌙 Тёмная", "neon" to "⚡ Неон", "cyber" to "🟢 Киберпанк", "blood" to "🩸 Кровавая луна", "custom" to "🎛 Свои цвета")
    val avatars = listOf("😎", "🔥", "👑", "🐺", "🦊", "🐱", "🚀", "💀", "⚡", "🎧", "🌙", "👾")

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            profileMsg = "Загрузка фото..."
            scope.launch {
                val file = withContext(Dispatchers.IO) {
                    try {
                        val f = File(context.cacheDir, "avatar.jpg")
                        context.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { output -> input.copyTo(output) } }
                        f
                    } catch (e: Exception) { null }
                }
                if (file == null) { profileMsg = "Не удалось прочитать файл"; return@launch }
                val requestFile = file.asRequestBody("image/jpeg".toMediaTypeOrNull())
                val body = MultipartBody.Part.createFormData("file", file.name, requestFile)
                api.uploadAvatar(auth, body).enqueue(object : Callback<UploadResponse> {
                    override fun onResponse(call: Call<UploadResponse>, response: Response<UploadResponse>) {
                        if (response.isSuccessful && response.body()?.ok == true) { avatarUrl = response.body()?.avatarUrl; profileMsg = "✓ Фото обновлено!" }
                        else { profileMsg = "Ошибка загрузки фото" }
                    }
                    override fun onFailure(call: Call<UploadResponse>, t: Throwable) { profileMsg = "Ошибка сети: ${t.message}" }
                })
            }
        }
    }

    LaunchedEffect(Unit) {
        api.getMe(auth).enqueue(object : Callback<FindResponse> {
            override fun onResponse(call: Call<FindResponse>, response: Response<FindResponse>) {
                val u = response.body()?.user
                if (response.isSuccessful && u != null) { 
                    userId = u.id; nickname = u.nickname; username = u.username; avatar = u.avatar ?: "👤"; avatarUrl = u.avatarUrl 
                }
                else { profileMsg = "Ошибка профиля" }
            }
            override fun onFailure(call: Call<FindResponse>, t: Throwable) { profileMsg = "Ошибка сети: ${t.message}" }
        })
    }

    if (showResetConfirm) {
        AlertDialog(onDismissRequest = { showResetConfirm = false }, containerColor = colors.card, title = { Text("Сбросить настройки?", color = colors.accent) },
            text = { Text("Тема станет «Неон», цвета KNOX и адрес сервера вернутся к заводским. Адрес сервера применится после перезапуска приложения.", color = colors.text, fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = { AppSettings.resetAll(resetCtx.filesDir); onThemeChange("neon"); showResetConfirm = false }) { Text("Сбросить", color = ErrRed) } },
            dismissButton = { TextButton(onClick = { showResetConfirm = false }) { Text("Отмена", color = colors.dim) } })
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bg)) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).imePadding().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("←", fontSize = 24.sp, color = accent, modifier = Modifier.clickable { onBack() }.padding(end = 16.dp))
                Text("Настройки", color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            }
            Spacer(modifier = Modifier.height(16.dp))
            SectionCard(colors) {
                Text("ТЕМА", color = colors.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text("Тему можно менять и из KNOX: /set_theme custom", color = colors.dim, fontSize = 11.sp)
                Spacer(modifier = Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { themes.take(3).forEach { (key, label) -> ThemeChip(Modifier.weight(1f), label, theme == key, colors) { onThemeChange(key) } } }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { themes.drop(3).forEach { (key, label) -> ThemeChip(Modifier.weight(1f), label, theme == key, colors) { onThemeChange(key) } }; Spacer(modifier = Modifier.weight(1f)) }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            SectionCard(colors) {
                Text("СБРОС", color = colors.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text("Вернёт тему, цвета KNOX и адрес сервера к заводским. Аккаунт и чаты не затронуты.", color = colors.dim, fontSize = 11.sp)
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = { showResetConfirm = true }, colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent), border = BorderStroke(1.dp, ErrRed), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) { Text("Сбросить настройки", color = ErrRed) }
            }
            Spacer(modifier = Modifier.height(16.dp))
            SectionCard(colors) {
                Text("ПРОФИЛЬ", color = colors.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(72.dp).clip(CircleShape).background(accent.copy(alpha = 0.15f)).border(2.dp, accent, CircleShape).clickable { launcher.launch("image/*") }, contentAlignment = Alignment.Center) {
                        if (avatarUrl != null) AsyncImage(model = avatarUrl, contentDescription = "Avatar", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape))
                        else Text(avatar, fontSize = 36.sp)
                        Box(modifier = Modifier.size(24.dp).align(Alignment.BottomEnd).background(colors.card, CircleShape).border(1.dp, accent, CircleShape), contentAlignment = Alignment.Center) { Text("📷", fontSize = 12.sp) }
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column { 
                        Text(nickname, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("@$username", color = colors.dim, fontSize = 14.sp)
                        Text("ID: $userId", color = accent, fontSize = 12.sp) 
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text("Или выбери эмодзи", color = colors.dim, fontSize = 12.sp)
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(avatars) { e ->
                        val sel = avatarUrl == null && avatar == e
                        Box(modifier = Modifier.size(44.dp).clip(CircleShape).border(if (sel) 2.dp else 1.dp, if (sel) accent else colors.dim.copy(alpha = 0.4f), CircleShape).clickable { avatar = e; avatarUrl = null }, contentAlignment = Alignment.Center) { Text(e, fontSize = 22.sp) }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(value = nickname, onValueChange = { nickname = it.take(32) }, label = { Text("Имя") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(value = username, onValueChange = { username = it.take(32) }, label = { Text("Логин") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = {
                    profileMsg = ""
                    api.updateProfile(auth, jsonBody("nickname" to nickname.trim(), "username" to username.trim(), "avatar" to avatar)).enqueue(object : Callback<FindResponse> {
                        override fun onResponse(call: Call<FindResponse>, response: Response<FindResponse>) {
                            val u = response.body()?.user
                            if (response.isSuccessful && u != null) { 
                                nickname = u.nickname; username = u.username; avatar = u.avatar ?: avatar
                                userId = u.id
                                // Обновляем SharedPreferences
                                val prefs = context.getSharedPreferences("NikeBossSettings", Context.MODE_PRIVATE)
                                prefs.edit().putString("username", u.username).apply()
                                profileMsg = "✓ Сохранено" 
                            }
                            else { profileMsg = "Ошибка сохранения" }
                        }
                        override fun onFailure(call: Call<FindResponse>, t: Throwable) { profileMsg = "Ошибка сети: ${t.message}" }
                    })
                }, colors = ButtonDefaults.buttonColors(containerColor = accent), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Сохранить профиль", color = Color.White) }
                if (profileMsg.isNotEmpty()) { Spacer(modifier = Modifier.height(8.dp)); Text(profileMsg, color = if (profileMsg.startsWith("✓")) OkGreen else ErrRed, fontSize = 14.sp) }
            }
            Spacer(modifier = Modifier.height(16.dp))
            SectionCard(colors) {
                Text("ПАРОЛЬ", color = colors.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(value = oldPass, onValueChange = { oldPass = it.take(100).replace("\n", "") }, label = { Text("Текущий пароль") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), colors = fieldColors, modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(value = newPass, onValueChange = { newPass = it.take(100).replace("\n", "") }, label = { Text("Новый пароль") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), colors = fieldColors, modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = {
                    if (oldPass.isBlank() || newPass.length < 6) { passMsg = "Новый пароль — минимум 6 символов"; return@Button }
                    passMsg = ""
                    api.changePassword(auth, jsonBody("old_password" to oldPass, "new_password" to newPass)).enqueue(object : Callback<SimpleResponse> {
                        override fun onResponse(call: Call<SimpleResponse>, response: Response<SimpleResponse>) {
                            if (response.isSuccessful && response.body()?.ok == true) { passMsg = "✓ Пароль изменён"; oldPass = ""; newPass = "" }
                            else { passMsg = "Ошибка смены пароля" }
                        }
                        override fun onFailure(call: Call<SimpleResponse>, t: Throwable) { passMsg = "Ошибка сети: ${t.message}" }
                    })
                }, colors = ButtonDefaults.buttonColors(containerColor = accent), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Сменить пароль", color = Color.White) }
                if (passMsg.isNotEmpty()) { Spacer(modifier = Modifier.height(8.dp)); Text(passMsg, color = if (passMsg.startsWith("✓")) OkGreen else ErrRed, fontSize = 14.sp) }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = { showLogoutConfirm = true }, colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent), border = BorderStroke(1.dp, ErrRed), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Выйти из аккаунта", color = ErrRed) }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showLogoutConfirm) {
        AlertDialog(onDismissRequest = { showLogoutConfirm = false }, containerColor = colors.card, title = { Text("Выйти?", color = colors.accent) },
            text = { Text("Ты точно хочешь выйти из аккаунта?", color = colors.text) },
            confirmButton = { TextButton(onClick = { showLogoutConfirm = false; onLogout() }) { Text("Выйти", color = ErrRed) } },
            dismissButton = { TextButton(onClick = { showLogoutConfirm = false }) { Text("Отмена", color = colors.dim) } })
    }
}

@Composable
fun SmartSearchDialog(colors: AppColors, token: String, onDismiss: () -> Unit, onOpenDialog: (DialogData) -> Unit, onJoined: (ChannelResponse) -> Unit = {}) {
    val api = remember { createApi() }
    val bearer = "Bearer $token"
    var selectedType by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var foundUser by remember { mutableStateOf<UserData?>(null) }
    var foundChannels by remember { mutableStateOf<List<ChannelResponse>>(emptyList()) }
    var foundMessages by remember { mutableStateOf<List<SearchMessageData>>(emptyList()) }
    val types = listOf("Люди", "Каналы", "Сообщения")

    fun clearResults() { error = ""; info = ""; searched = false; foundUser = null; foundChannels = emptyList(); foundMessages = emptyList() }

    fun doSearch() {
        val q = query.trim()
        if (q.isBlank()) return
        loading = true; clearResults(); searched = true
        when (selectedType) {
            0 -> api.findUser(q.removePrefix("@")).enqueue(object : Callback<FindResponse> {
                override fun onResponse(call: Call<FindResponse>, response: Response<FindResponse>) {
                    loading = false
                    if (response.isSuccessful) foundUser = response.body()?.user else error = "Ошибка поиска"
                }
                override fun onFailure(call: Call<FindResponse>, t: Throwable) { loading = false; error = t.message ?: "Ошибка сети" }
            })
            1 -> api.findChannels(bearer, q, q).enqueue(object : Callback<ChannelsResponse> {
                override fun onResponse(call: Call<ChannelsResponse>, response: Response<ChannelsResponse>) {
                    loading = false
                    if (response.isSuccessful) foundChannels = response.body()?.channels ?: emptyList() else error = "Ошибка поиска"
                }
                override fun onFailure(call: Call<ChannelsResponse>, t: Throwable) { loading = false; error = t.message ?: "Ошибка сети" }
            })
            else -> api.findMessages(bearer, q).enqueue(object : Callback<SearchMessagesResponse> {
                override fun onResponse(call: Call<SearchMessagesResponse>, response: Response<SearchMessagesResponse>) {
                    loading = false
                    if (response.isSuccessful) foundMessages = response.body()?.messages ?: emptyList() else error = "Ошибка поиска"
                }
                override fun onFailure(call: Call<SearchMessagesResponse>, t: Throwable) { loading = false; error = t.message ?: "Ошибка сети" }
            })
        }
    }

    AlertDialog(onDismissRequest = onDismiss, containerColor = colors.card, title = { Text("Умный поиск", color = colors.accent) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    types.forEachIndexed { index, title ->
                        val isSel = selectedType == index
                        Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (isSel) colors.accent.copy(alpha = 0.2f) else Color.Transparent).border(1.dp, if (isSel) colors.accent else colors.dim.copy(alpha = 0.3f), RoundedCornerShape(8.dp)).clickable { selectedType = index; query = ""; clearResults() }.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(title, color = if (isSel) colors.accent else colors.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(value = query, onValueChange = { query = it },
                    label = { Text(when (selectedType) { 1 -> "Название или 6-значный код"; 0 -> "ID пользователя или @username"; else -> "Текст сообщения" }) },
                    singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = colors.accent), modifier = Modifier.fillMaxWidth())
                if (error.isNotEmpty()) Text(error, color = ErrRed, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                if (info.isNotEmpty()) Text(info, color = OkGreen, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                Spacer(modifier = Modifier.height(8.dp))
                if (loading) { CircularProgressIndicator(color = colors.accent, modifier = Modifier.align(Alignment.CenterHorizontally).padding(16.dp)) }
                else {
                    foundUser?.let { u ->
                        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bg).clickable {
                            loading = true
                            api.openDialog(bearer, jsonBody("user_id" to u.id)).enqueue(object : Callback<DialogResponse> {
                                override fun onResponse(call: Call<DialogResponse>, response: Response<DialogResponse>) {
                                    loading = false
                                    val d = response.body()?.dialog
                                    if (response.isSuccessful && d != null) onOpenDialog(d) else error = "Ошибка открытия диалога"
                                }
                                override fun onFailure(call: Call<DialogResponse>, t: Throwable) { loading = false; error = "Ошибка сети" }
                            })
                        }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(40.dp).clip(CircleShape).background(colors.accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                                if (u.avatarUrl != null) AsyncImage(model = u.avatarUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape)) else Text(u.avatar ?: "👤", fontSize = 24.sp)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column { Text(u.nickname, color = colors.text); Text("@" + u.username, color = colors.dim, fontSize = 12.sp) }
                        }
                    }
                    foundChannels.forEach { chan ->
                        Row(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(12.dp)).background(colors.bg).clickable {
                            loading = true; error = ""; info = ""
                            api.joinChannel(bearer, jsonBody("code" to (chan.inviteCode ?: query.trim()), "channel_id" to chan.id)).enqueue(object : Callback<JoinResponse> {
                                override fun onResponse(call: Call<JoinResponse>, response: Response<JoinResponse>) {
                                    loading = false
                                    if (response.isSuccessful && response.body()?.ok == true) { info = "Вход выполнен: ${chan.name}"; onJoined(chan) }
                                    else { error = "Ошибка входа" }
                                }
                                override fun onFailure(call: Call<JoinResponse>, t: Throwable) { loading = false; error = "Ошибка сети" }
                            })
                        }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(chan.icon ?: "◆", fontSize = 24.sp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) { Text(chan.name, color = colors.text, fontWeight = FontWeight.Bold); Text(chan.description, color = colors.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            if (chan.inviteCode != null) Text("Код: ${chan.inviteCode}", color = colors.accent, fontSize = 12.sp)
                        }
                    }
                    foundMessages.forEach { msg ->
                        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(12.dp)).background(colors.bg).padding(10.dp)) {
                            Text("${msg.nickname} в ${msg.channelName}", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text(msg.text, color = colors.text, fontSize = 14.sp)
                        }
                    }
                    if (searched && error.isEmpty() && foundUser == null && foundChannels.isEmpty() && foundMessages.isEmpty()) Text("Ничего не найдено", color = colors.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = { TextButton(enabled = !loading, onClick = { doSearch() }) { Text("Искать", color = colors.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть", color = colors.dim) } })
}
