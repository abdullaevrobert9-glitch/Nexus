package com.nikeboss.messenger.knox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nikeboss.messenger.BASE_URL
import com.nikeboss.messenger.createApi
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Сеанс терминала: один WebSocket к серверу, команды уходят в чат Nova, ответы Nova приходят обратно.
 * Живёт только пока открыт KNOX: close() обрывает сокет и останавливает потоки сети.
 */
class KnoxSession(
    private val token: String,
    private val onLine: (Int, String) -> Unit
) {
    companion object {
        const val SYS = 0
        const val IN = 1
        const val OUT = 2
        const val ERR = 3
    }

    var connected by mutableStateOf(false)
        private set

    @Volatile private var ws: WebSocket? = null
    @Volatile private var closed = false
    private var dialogId = -1

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private fun isNova(username: String) = username == "nova" || username == "nova_ai"

    /** Вызывать не с главного потока. */
    fun connect() {
        if (closed) return
        try {
            if (dialogId < 0) {
                val resp = createApi().getDialogs("Bearer $token").execute()
                val nova = resp.body()?.dialogs.orEmpty().firstOrNull { isNova(it.user.username) }
                if (nova == null) {
                    onLine(ERR, "Чат Nova не найден. Откройте список сообщений в мессенджере и повторите /reconnect.")
                    return
                }
                dialogId = nova.id
            }
        } catch (e: Exception) {
            onLine(ERR, "Нет связи с сервером. /reconnect")
            return
        }
        val url = BASE_URL.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/ws"
        ws = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "auth").put("token", token).put("channel_id", 0).toString())
                connected = true
                onLine(SYS, "Соединение установлено. /help — список команд.")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val m = try { JSONObject(text) } catch (e: Exception) { return }
                if (m.optString("type") == "private" && m.optInt("dialog_id") == dialogId && isNova(m.optString("username"))) {
                    onLine(IN, m.optString("text"))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connected = false
                if (!closed) onLine(ERR, "Соединение закрыто. /reconnect")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connected = false
                if (!closed) onLine(ERR, "Соединение потеряно. /reconnect")
            }
        })
    }

    fun reconnect() {
        ws?.cancel()
        ws = null
        connected = false
        connect()
    }

    fun send(text: String): Boolean {
        val w = ws
        if (!connected || w == null || dialogId < 0) return false
        return w.send(JSONObject().put("type", "dm").put("dialog_id", dialogId).put("text", text.take(2000)).toString())
    }

    fun close() {
        closed = true
        connected = false
        ws?.cancel()
        ws = null
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}
