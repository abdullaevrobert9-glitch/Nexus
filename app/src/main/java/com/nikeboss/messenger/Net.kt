package com.nikeboss.messenger

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** Для мобильной сети: повторяет только безопасные GET-запросы при обрыве (2 раза, с паузой). */
class RetryInterceptor(private val retries: Int = 2) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (req.method != "GET") return chain.proceed(req)
        var last: IOException? = null
        for (i in 0..retries) {
            try {
                val r = chain.proceed(req)
                if (r.code < 500 || i == retries) return r
                r.close()
            } catch (e: IOException) {
                last = e
                if (i == retries) throw e
            }
            try { Thread.sleep(600L * (i + 1)) } catch (e: InterruptedException) { throw IOException("interrupted") }
        }
        throw last ?: IOException("network")
    }
}

/** Человеческое сообщение вместо сырого HTML/кода ошибки. */
fun friendlyError(code: Int, serverMsg: String?): String {
    val m = serverMsg?.trim().orEmpty()
    if (m.isNotEmpty() && !m.startsWith("<") && m.length < 140) return m
    return when (code) {
        401, 403 -> "Неверный логин или пароль"
        404 -> "Сервер не нашёлся. Проверь интернет и попробуй ещё раз"
        408, 429 -> "Слишком часто. Подожди пару секунд"
        in 500..599 -> "Сервер временно недоступен. Попробуй через минуту"
        else -> "Не получилось (код $code). Попробуй ещё раз"
    }
}

fun friendlyNetError(t: Throwable): String = when (t) {
    is java.net.SocketTimeoutException -> "Слабая связь: сервер долго отвечает. Повтори"
    is java.net.UnknownHostException -> "Нет интернета"
    else -> "Нет соединения. Проверь сеть"
}
