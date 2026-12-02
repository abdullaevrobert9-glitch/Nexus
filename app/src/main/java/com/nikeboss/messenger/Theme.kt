package com.nikeboss.messenger

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.nikeboss.messenger.knox.ConfigStore
import java.io.File

/** Мост между процессами: KNOX пишет theme.txt, мессенджер читает при возврате на экран. */
object ThemeBus {
    var tick by mutableStateOf(0)
    fun bump() { tick++ }

    fun readTheme(dir: File, fallback: String): String = try {
        val f = File(dir, "theme.txt")
        if (f.exists()) f.readText().trim().ifEmpty { fallback } else fallback
    } catch (e: Exception) { fallback }

    fun writeTheme(dir: File, name: String) {
        try { File(dir, "theme.txt").writeText(name) } catch (e: Exception) { }
    }
}

private fun hex(s: String, def: Int): Color = try {
    Color(android.graphics.Color.parseColor(s))
} catch (e: Exception) { Color(def) }

/** Тема "custom" строится из конфига KNOX (/config). */
fun customColors(dir: File): AppColors {
    val c = try { ConfigStore.load(dir).colors } catch (e: Exception) { null }
    val bg = hex(c?.bg ?: "#07090F", 0xFF07090F.toInt())
    val card = hex(c?.surface ?: "#121724", 0xFF121724.toInt())
    val text = hex(c?.text ?: "#E8F1FF", 0xFFE8F1FF.toInt())
    val dim = hex(c?.dim ?: "#7C89A8", 0xFF7C89A8.toInt())
    val accent = hex(c?.accent ?: "#00F0FF", 0xFF00F0FF.toInt())
    val light = (bg.red * 0.299f + bg.green * 0.587f + bg.blue * 0.114f) > 0.6f
    return AppColors(bg, card, text, dim, accent, light)
}

const val DEFAULT_URL = "https://nexus-messenger.duckdns.org"

/** Настройки, общие для мессенджера и KNOX (разные процессы => обмен через файлы). */
object AppSettings {
    @Volatile private var dir: File? = null
    fun init(d: File) { dir = d }

    fun serverUrl(): String {
        val d = dir ?: return DEFAULT_URL
        return try {
            val f = File(d, "server.txt")
            if (f.exists()) f.readText().trim().trimEnd('/').ifEmpty { DEFAULT_URL } else DEFAULT_URL
        } catch (e: Exception) { DEFAULT_URL }
    }

    fun setServer(d: File, url: String) { try { File(d, "server.txt").writeText(url.trim().trimEnd('/')) } catch (e: Exception) { } }

    /** Сброс внешнего вида и сервера. Вход в аккаунт не трогает. */
    fun resetAll(d: File) {
        try { File(d, "server.txt").delete() } catch (e: Exception) { }
        try { File(d, "nexus_config.json").delete() } catch (e: Exception) { }
        ThemeBus.writeTheme(d, "neon")
    }

    fun requestLogout(d: File) { try { File(d, "logout.flag").writeText("1") } catch (e: Exception) { } }
    fun consumeLogout(d: File): Boolean = try {
        val f = File(d, "logout.flag"); if (f.exists()) { f.delete(); true } else false
    } catch (e: Exception) { false }
}
