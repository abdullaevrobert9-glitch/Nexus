package com.nikeboss.messenger.knox

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Nexus KNOX: терминал в изолированном процессе (:knox, см. манифест).
 *  - вход только после подтверждения PIN/пароля/отпечатка устройства; без блокировки экрана вход закрыт;
 *  - снимки экрана запрещены (FLAG_SECURE);
 *  - при сворачивании, выходе или блокировке экрана сеанс закрывается, а процесс завершается (нулевой фоновый расход).
 */
class KnoxActivity : ComponentActivity() {
    private var locking = false
    private var session: KnoxSession? = null
    private var unlocked by mutableStateOf(false)
    private var fatal by mutableStateOf<String?>(null)

    private val confirm = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        locking = false
        if (r.resultCode == RESULT_OK) unlocked = true else shutdown()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.nikeboss.messenger.AppSettings.init(filesDir)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val err = fatal
            when {
                err != null -> MessageScreen(err) { shutdown() }
                !unlocked -> MessageScreen("Подтвердите личность для входа в KNOX…", null)
                else -> TerminalScreen(this)
            }
        }
        requestUnlock()
    }

    private fun requestUnlock() {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!km.isDeviceSecure) {
            fatal = "Для входа в KNOX включите блокировку экрана (PIN, пароль или отпечаток) в настройках телефона."
            return
        }
        @Suppress("DEPRECATION")
        val intent: Intent? = km.createConfirmDeviceCredentialIntent("Nexus KNOX", "Подтвердите личность для входа в терминал")
        if (intent == null) {
            fatal = "Не удалось запросить подтверждение. Проверьте блокировку экрана."
            return
        }
        locking = true
        confirm.launch(intent)
    }

    fun createSession(onLine: (Int, String) -> Unit): KnoxSession? {
        val token = getSharedPreferences("NikeBossSettings", Context.MODE_PRIVATE).getString("token", null) ?: return null
        val s = KnoxSession(token, onLine)
        session = s
        return s
    }

    fun currentToken(): String =
        getSharedPreferences("NikeBossSettings", Context.MODE_PRIVATE).getString("token", null) ?: ""

    fun currentUsername(): String =
        getSharedPreferences("NikeBossSettings", Context.MODE_PRIVATE).getString("username", "") ?: ""

    fun closeKnox() = shutdown()

    private fun shutdown() {
        session?.close()
        session = null
        finishAndRemoveTask()
    }

    override fun onStop() {
        super.onStop()
        if (!locking && !isChangingConfigurations) shutdown()
    }

    override fun onDestroy() {
        session?.close()
        super.onDestroy()
        // Физически завершаем процесс :knox, чтобы после закрытия ничего не оставалось в фоне.
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}

private fun col(hex: String): Color = Color(android.graphics.Color.parseColor(hex))

@Composable
private fun MessageScreen(text: String, onClose: (() -> Unit)?) {
    val c = NexusColors()
    Column(
        modifier = Modifier.fillMaxSize().background(col(c.bg)).padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("NEXUS KNOX", color = col(c.accent), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Spacer(Modifier.height(12.dp))
        Text(text, color = col(c.text), fontFamily = FontFamily.Monospace, fontSize = 14.sp)
        if (onClose != null) {
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onClose,
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                border = BorderStroke(1.dp, col(c.accent)),
                shape = RoundedCornerShape(12.dp)
            ) { Text("Закрыть", color = col(c.accent), fontFamily = FontFamily.Monospace) }
        }
    }
}

@Composable
private fun TerminalScreen(host: KnoxActivity) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var cfg by remember { mutableStateOf(ConfigStore.load(ctx.filesDir)) }
    val lines = remember { mutableStateListOf<Pair<Int, String>>() }
    var input by remember { mutableStateOf("") }
    var session by remember { mutableStateOf<KnoxSession?>(null) }
    val listState = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val ui = remember { Handler(Looper.getMainLooper()) }

    fun add(kind: Int, text: String) {
        lines.add(kind to text)
        if (lines.size > 500) lines.removeAt(0)
    }

    fun saveCfg(n: NexusConfig, msg: String) {
        cfg = n
        ConfigStore.save(ctx.filesDir, n)
        add(KnoxSession.SYS, msg)
    }

    fun execute(raw: String) {
        add(KnoxSession.OUT, cfg.prompt + "› " + raw)
        when (val cmd = TerminalParser.parse(raw)) {
            is TermCommand.Empty -> {}
            is TermCommand.Help -> TerminalParser.HELP.forEach { add(KnoxSession.SYS, it) }
            is TermCommand.Clear -> lines.clear()
            is TermCommand.Exit -> host.closeKnox()
            is TermCommand.Whoami -> add(KnoxSession.SYS, "@" + host.currentUsername())
            is TermCommand.Reconnect -> {
                val s = session
                if (s == null) add(KnoxSession.ERR, "Вы не вошли в мессенджер.")
                else scope.launch(Dispatchers.IO) { s.reconnect() }
            }
            is TermCommand.SetTheme -> {
                val n = cmd.name?.let { TerminalParser.normalizeTheme(it) }
                if (n == null) {
                    add(KnoxSession.SYS, "Темы: " + TerminalParser.APP_THEMES.joinToString(", "))
                } else {
                    ctx.getSharedPreferences("NikeBossSettings", Context.MODE_PRIVATE).edit().putString("theme", n).commit()
                    com.nikeboss.messenger.ThemeBus.writeTheme(ctx.filesDir, n)
                    add(KnoxSession.SYS, "Тема «$n» применена. Вернись в мессенджер — она включится сразу.")
                    if (n == "custom") add(KnoxSession.SYS, "«custom» берёт цвета из /config (/config preset, /config set accent #hex).")
                }
            }
            is TermCommand.Config -> when (cmd.action) {
                "", "show" -> add(KnoxSession.SYS, "Конфиг «${cfg.name}»: акцент ${cfg.colors.accent}, шрифт ${cfg.font} ${cfg.textSize}sp, отступ ${cfg.padding}")
                "export" -> {
                    val json = ConfigOps.toJson(cfg)
                    add(KnoxSession.SYS, json)
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("nexus-config", json))
                    add(KnoxSession.SYS, "Скопировано в буфер обмена.")
                }
                "import" -> {
                    val (n, e) = ConfigOps.parse(cmd.arg)
                    if (n == null) add(KnoxSession.ERR, "Импорт: $e") else saveCfg(n, "Конфиг «${n.name}» применён.")
                }
                "set" -> {
                    val (n, e) = ConfigOps.set(cfg, cmd.arg.substringBefore(' '), cmd.arg.substringAfter(' ', ""))
                    if (n == null) add(KnoxSession.ERR, "Ошибка: $e") else saveCfg(n, "Готово.")
                }
                "preset" -> {
                    val p = ConfigOps.PRESETS[cmd.arg.lowercase()]
                    if (p == null) add(KnoxSession.ERR, "Пресеты: " + ConfigOps.PRESETS.keys.joinToString(", "))
                    else saveCfg(p, "Пресет «${p.name}» применён.")
                }
                "reset" -> saveCfg(NexusConfig(), "Настройки сброшены.")
                else -> add(KnoxSession.ERR, "Использование: /config show | export | import <json> | set <ключ> <знач> | preset <имя> | reset")
            }
            is TermCommand.Local -> {
                val tk = host.currentToken()
                val say: (Int, String) -> Unit = { k, t -> ui.post { add(k, t) } }
                val dir = ctx.filesDir
                val a = cmd.arg
                when (cmd.name) {
                    "/version" -> add(KnoxSession.SYS, "Nexus KNOX 0.3 · сервер: " + com.nikeboss.messenger.BASE_URL)
                    "/ping" -> scope.launch(Dispatchers.IO) { KnoxOps.ping(com.nikeboss.messenger.BASE_URL, say) }
                    "/server" -> {
                        val sub = a.substringBefore(' ').lowercase()
                        val rest = a.substringAfter(' ', "").trim()
                        when (sub) {
                            "", "show" -> add(KnoxSession.SYS, "Сервер: " + com.nikeboss.messenger.BASE_URL)
                            "set" -> if (rest.startsWith("http://") || rest.startsWith("https://")) {
                                com.nikeboss.messenger.AppSettings.setServer(dir, rest)
                                add(KnoxSession.SYS, "Сервер сохранён: ${rest.trimEnd('/')}. Полностью перезапусти мессенджер (смахни из недавних), затем войди/зарегистрируйся на новом сервере.")
                            } else add(KnoxSession.ERR, "Адрес должен начинаться с http:// или https://")
                            "test" -> scope.launch(Dispatchers.IO) { KnoxOps.ping(rest.ifEmpty { com.nikeboss.messenger.BASE_URL }, say) }
                            "reset" -> { java.io.File(dir, "server.txt").delete(); add(KnoxSession.SYS, "Сервер по умолчанию: " + com.nikeboss.messenger.DEFAULT_URL + ". Перезапусти мессенджер.") }
                            else -> add(KnoxSession.ERR, "Использование: /server [show|set <url>|test [url]|reset]")
                        }
                    }
                    "/chats" -> scope.launch(Dispatchers.IO) { KnoxOps.dialogs(tk, say) }
                    "/chat" -> {
                        val sub = a.substringBefore(' ').lowercase()
                        val rest = a.substringAfter(' ', "").trim()
                        when (sub) {
                            "new", "create" -> scope.launch(Dispatchers.IO) { KnoxOps.newChat(tk, rest, say) }
                            "join" -> scope.launch(Dispatchers.IO) { KnoxOps.joinChat(tk, rest, say) }
                            "delete", "del" -> scope.launch(Dispatchers.IO) { KnoxOps.deleteChat(tk, rest, say) }
                            else -> add(KnoxSession.ERR, "Использование: /chat new <название> [private] | join <код> | delete <id>")
                        }
                    }
                    "/dm" -> scope.launch(Dispatchers.IO) { KnoxOps.openDm(tk, a, say) }
                    "/find" -> scope.launch(Dispatchers.IO) { KnoxOps.find(tk, a, say) }
                    "/export" -> scope.launch(Dispatchers.IO) {
                        val json = KnoxOps.export(tk, a, say)
                        if (json != null) ui.post {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("nexus-export", json))
                            add(KnoxSession.SYS, "✓ Выгружено ${json.length / 1024} КБ JSON, скопировано в буфер обмена. Для переноса на свой сервер: /move_db <url> <токен>.")
                        }
                    }
                    "/logout" -> {
                        com.nikeboss.messenger.AppSettings.requestLogout(dir)
                        add(KnoxSession.SYS, "Выход запрошен: при возврате в мессенджер аккаунт будет закрыт.")
                    }
                    "/reset" -> when (a.lowercase()) {
                        "theme" -> { com.nikeboss.messenger.ThemeBus.writeTheme(dir, "neon"); add(KnoxSession.SYS, "Тема сброшена («neon»).") }
                        "config" -> { saveCfg(NexusConfig(), "Цвета и вид KNOX сброшены.") }
                        "server" -> { java.io.File(dir, "server.txt").delete(); add(KnoxSession.SYS, "Сервер сброшен. Перезапусти мессенджер.") }
                        "all" -> { com.nikeboss.messenger.AppSettings.resetAll(dir); saveCfg(NexusConfig(), "Всё сброшено: тема, вид KNOX, сервер. Аккаунт остался. Перезапусти мессенджер.") }
                        else -> add(KnoxSession.ERR, "Использование: /reset theme|config|server|all")
                    }
                }
            }
            is TermCommand.Remote -> {
                val s = session
                if (s == null || !s.send(cmd.line)) add(KnoxSession.ERR, "Нет соединения. Команда /reconnect.")
            }
            is TermCommand.Unknown -> add(KnoxSession.ERR, "Неизвестная команда ${cmd.name}. /help")
        }
    }

    LaunchedEffect(Unit) {
        add(KnoxSession.SYS, "Nexus KNOX · изолированный сеанс. При закрытии процесс завершается.")
        val s = host.createSession { kind, text -> ui.post { add(kind, text) } }
        if (s == null) {
            add(KnoxSession.ERR, "Вы не вошли в мессенджер. Войдите и откройте KNOX снова.")
        } else {
            session = s
            withContext(Dispatchers.IO) { s.connect() }
        }
    }

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.animateScrollToItem(lines.size - 1)
    }

    val c = cfg.colors
    val family = if (cfg.font == "mono") FontFamily.Monospace else FontFamily.SansSerif
    val online = session?.connected == true

    Column(modifier = Modifier.fillMaxSize().background(col(c.bg)).padding(cfg.padding.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("NEXUS KNOX", color = col(c.accent), fontFamily = family, fontWeight = FontWeight.Bold, fontSize = (cfg.textSize + 2).sp)
            Spacer(Modifier.weight(1f))
            Text(if (online) "● online" else "○ offline", color = if (online) col(c.accent) else col(c.dim), fontFamily = family, fontSize = (cfg.textSize - 2).sp)
            Spacer(Modifier.padding(horizontal = 6.dp))
            Button(
                onClick = { host.closeKnox() },
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                border = BorderStroke(1.dp, col(c.danger)),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp)
            ) { Text("✕", color = col(c.danger), fontSize = 13.sp) }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), state = listState) {
            items(lines) { (kind, text) ->
                val color = when (kind) {
                    KnoxSession.IN -> col(c.text)
                    KnoxSession.OUT -> col(c.accent)
                    KnoxSession.ERR -> col(c.danger)
                    else -> col(c.dim)
                }
                Text(text, color = color, fontFamily = family, fontSize = cfg.textSize.sp, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(cfg.prompt + "› ", color = col(c.accentAlt), fontFamily = family, fontSize = cfg.textSize.sp)
            BasicTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                textStyle = TextStyle(color = col(c.text), fontFamily = family, fontSize = cfg.textSize.sp),
                cursorBrush = SolidColor(col(c.accent)),
                keyboardOptions = KeyboardOptions(autoCorrect = false, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    val t = input
                    input = ""
                    execute(t)
                }),
                modifier = Modifier.weight(1f).focusRequester(focus)
            )
        }
    }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** Кнопка входа в KNOX для главного экрана мессенджера. */
@Composable
fun KnoxLaunchButton(accent: Color, modifier: Modifier) {
    val ctx = LocalContext.current
    Button(
        onClick = { ctx.startActivity(Intent(ctx, KnoxActivity::class.java)) },
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, accent),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier,
        contentPadding = PaddingValues(0.dp)
    ) { Text("⌨ KNOX", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
}
