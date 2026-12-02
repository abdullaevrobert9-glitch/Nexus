package com.nikeboss.messenger.knox

import com.google.gson.Gson
import com.nikeboss.messenger.BASE_URL
import com.nikeboss.messenger.createApi
import com.nikeboss.messenger.jsonBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Сетевые команды KNOX. Вызывать только не с главного потока. out(kind, text): KnoxSession.SYS/OUT/ERR. */
object KnoxOps {
    private const val SYS = KnoxSession.SYS
    private const val ERR = KnoxSession.ERR

    private fun auth(t: String) = "Bearer $t"

    private fun <T> problem(r: retrofit2.Response<T>): String {
        val raw = try { r.errorBody()?.string() } catch (e: Exception) { null }
        val msg = try { JSONObject(raw ?: "").optString("error") } catch (e: Exception) { "" }
        return msg.ifEmpty { "код ${r.code()}" }
    }

    private fun fail(out: (Int, String) -> Unit, e: Exception) = out(ERR, "Нет связи: ${e.message ?: "ошибка сети"}")

    fun ping(url: String, out: (Int, String) -> Unit) {
        try {
            val c = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
            val t0 = System.currentTimeMillis()
            c.newCall(Request.Builder().url(url.trimEnd('/') + "/health").build()).execute().use { r ->
                val ms = System.currentTimeMillis() - t0
                if (r.isSuccessful) out(SYS, "✓ $url отвечает за $ms мс: ${r.body?.string()?.take(120)}")
                else out(ERR, "✗ $url ответил кодом ${r.code}")
            }
        } catch (e: Exception) { out(ERR, "✗ $url недоступен: ${e.message}") }
    }

    fun newChat(token: String, arg: String, out: (Int, String) -> Unit) {
        val words = arg.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val priv = words.lastOrNull()?.lowercase() == "private"
        val name = (if (priv) words.dropLast(1) else words).joinToString(" ")
        if (name.isEmpty()) { out(ERR, "Использование: /chat new <название> [private]"); return }
        try {
            val r = createApi().createChannel(auth(token), jsonBody("name" to name, "description" to "", "icon" to "◆", "is_private" to (if (priv) 1 else 0))).execute()
            val c = r.body()?.channel
            if (r.isSuccessful && c != null) {
                out(SYS, "✓ Чат «${c.name}» создан, id ${c.id}" + (if (c.isPrivate == 1 && c.inviteCode != null) ", код входа ${c.inviteCode}" else "") + ". Он появится в списке после обновления мессенджера.")
            } else out(ERR, "Не создан: " + problem(r))
        } catch (e: Exception) { fail(out, e) }
    }

    fun joinChat(token: String, code: String, out: (Int, String) -> Unit) {
        if (code.isBlank()) { out(ERR, "Использование: /chat join <код>"); return }
        try {
            val r = createApi().joinChannel(auth(token), jsonBody("code" to code.trim())).execute()
            if (r.isSuccessful && r.body()?.ok == true) out(SYS, "✓ Вы в чате id ${r.body()?.channelId}") else out(ERR, "Не вышло: " + problem(r))
        } catch (e: Exception) { fail(out, e) }
    }

    fun deleteChat(token: String, idText: String, out: (Int, String) -> Unit) {
        val id = idText.trim().toIntOrNull()
        if (id == null) { out(ERR, "Использование: /chat delete <id>"); return }
        try {
            val r = createApi().deleteChannel(auth(token), id).execute()
            if (r.isSuccessful) out(SYS, "✓ Чат $id удалён") else out(ERR, "Не удалён: " + problem(r))
        } catch (e: Exception) { fail(out, e) }
    }

    fun dialogs(token: String, out: (Int, String) -> Unit) {
        try {
            val r = createApi().getDialogs(auth(token)).execute()
            val list = r.body()?.dialogs.orEmpty()
            if (!r.isSuccessful) { out(ERR, problem(r)); return }
            if (list.isEmpty()) out(SYS, "Диалогов нет.")
            list.forEach { out(SYS, "#${it.id}  @${it.user.username}  (id ${it.user.id})  ${it.lastText.orEmpty().take(40)}") }
        } catch (e: Exception) { fail(out, e) }
    }

    fun openDm(token: String, idText: String, out: (Int, String) -> Unit) {
        val uid = idText.trim().removePrefix("@").toIntOrNull()
        if (uid == null) { out(ERR, "Использование: /dm <id пользователя> (узнать id: /find @логин)"); return }
        try {
            val r = createApi().openDialog(auth(token), jsonBody("user_id" to uid)).execute()
            val d = r.body()?.dialog
            if (r.isSuccessful && d != null) out(SYS, "✓ Диалог #${d.id} с @${d.user.username} открыт") else out(ERR, "Не открыт: " + problem(r))
        } catch (e: Exception) { fail(out, e) }
    }

    fun find(token: String, q: String, out: (Int, String) -> Unit) {
        if (q.isBlank()) { out(ERR, "Использование: /find <id | название канала | код>"); return }
        try {
            val api = createApi()
            val u = if (q.trim().all { it.isDigit() }) api.findUser(q.trim()).execute().body() else null
            if (u != null) out(SYS, "Пользователь: ${Gson().toJson(u).take(300)}")
            val ch = api.findChannels(auth(token), q.trim(), null).execute().body()?.channels.orEmpty()
            ch.forEach { out(SYS, "Канал #${it.id} «${it.name}»" + (if (it.isPrivate == 1) " (приватный)" else "")) }
            if (u == null && ch.isEmpty()) out(SYS, "Ничего не найдено.")
        } catch (e: Exception) { fail(out, e) }
    }

    /** Выгрузка переписок в JSON. what: "" = все личные диалоги, "channel <id>" = канал. Возвращает JSON или null. */
    fun export(token: String, what: String, out: (Int, String) -> Unit): String? {
        try {
            val api = createApi()
            val root = LinkedHashMap<String, Any?>()
            root["exported_at"] = System.currentTimeMillis()
            root["server"] = BASE_URL
            val w = what.trim().split(" ")
            if (w[0].lowercase() == "channel") {
                val id = w.getOrNull(1)?.toIntOrNull()
                if (id == null) { out(ERR, "Использование: /export channel <id>"); return null }
                root["channel_id"] = id
                root["messages"] = api.getChannelMessages(id).execute().body()?.messages.orEmpty()
            } else {
                val ds = api.getDialogs(auth(token)).execute().body()?.dialogs.orEmpty()
                root["dialogs"] = ds.map { d ->
                    mapOf("id" to d.id, "with" to d.user.username,
                        "messages" to api.getDialogMessages(auth(token), d.id).execute().body()?.messages.orEmpty())
                }
            }
            return Gson().toJson(root)
        } catch (e: Exception) { fail(out, e); return null }
    }
}
