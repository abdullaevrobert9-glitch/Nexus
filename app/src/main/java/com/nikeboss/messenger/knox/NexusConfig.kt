package com.nikeboss.messenger.knox

import com.google.gson.Gson
import com.google.gson.JsonParser
import java.io.File

/** Настройки интерфейса KNOX. Хранятся в JSON-файле, переносятся командами /config export и /config import. */
data class NexusColors(
    val bg: String = "#07090F",
    val surface: String = "#121724",
    val accent: String = "#00F0FF",
    val accentAlt: String = "#FF2BD6",
    val text: String = "#E8F1FF",
    val dim: String = "#7C89A8",
    val warn: String = "#FFC857",
    val danger: String = "#FF4D6D"
)

data class NexusConfig(
    val schema: Int = 1,
    val name: String = "cyber-minimalism",
    val colors: NexusColors = NexusColors(),
    val textSize: Int = 14,
    val padding: Int = 12,
    val font: String = "mono",
    val prompt: String = "knox"
)

object ConfigOps {
    private val gson = Gson()
    private val HEX = Regex("^#[0-9A-Fa-f]{6}$")
    private val FONTS = setOf("mono", "sans")
    private val PROMPT = Regex("^[A-Za-z0-9_\\-]{1,12}$")
    private val COLOR_KEYS = setOf("bg", "surface", "accent", "accentAlt", "text", "dim", "warn", "danger")

    val PRESETS: Map<String, NexusConfig> = mapOf(
        "cyber" to NexusConfig(),
        "matrix" to NexusConfig(name = "matrix", font = "mono", colors = NexusColors(
            bg = "#020503", surface = "#0B160E", accent = "#39FF88", accentAlt = "#B6FF3B",
            text = "#D7FFE4", dim = "#5E8C6C")),
        "amber" to NexusConfig(name = "amber", font = "mono", colors = NexusColors(
            bg = "#0B0804", surface = "#19130A", accent = "#FFB000", accentAlt = "#FF6A3D",
            text = "#FFF1D6", dim = "#9C855C"))
    )

    fun toJson(cfg: NexusConfig): String = gson.toJson(cfg)

    /** Проверка значений; возвращает текст ошибки или null. */
    fun validate(c: NexusConfig): String? {
        if (c.schema != 1) return "неизвестная версия схемы: ${c.schema}"
        val colors = listOf(c.colors.bg, c.colors.surface, c.colors.accent, c.colors.accentAlt,
            c.colors.text, c.colors.dim, c.colors.warn, c.colors.danger)
        if (colors.any { !HEX.matches(it) }) return "цвета должны быть вида #RRGGBB"
        if (c.textSize !in 10..24) return "textSize: от 10 до 24"
        if (c.padding !in 4..32) return "padding: от 4 до 32"
        if (c.font !in FONTS) return "font: mono или sans"
        if (!PROMPT.matches(c.prompt)) return "prompt: 1–12 символов (буквы, цифры, _ и -)"
        if (c.name.length > 40) return "name: не длиннее 40 символов"
        return null
    }

    /** Импорт из JSON. Возвращает конфиг или ошибку. Неуказанные поля берутся по умолчанию. */
    fun parse(json: String): Pair<NexusConfig?, String?> {
        return try {
            if (!JsonParser.parseString(json).isJsonObject) return null to "ожидается JSON-объект"
            val cfg = gson.fromJson(json, NexusConfig::class.java) ?: return null to "пустой JSON"
            val err = validate(cfg)
            if (err != null) null to err else cfg to null
        } catch (e: Exception) {
            null to "некорректный JSON"
        }
    }

    fun set(cfg: NexusConfig, key: String, value: String): Pair<NexusConfig?, String?> {
        val v = value.trim()
        val next = when (key) {
            in COLOR_KEYS -> {
                val c = cfg.colors
                cfg.copy(colors = when (key) {
                    "bg" -> c.copy(bg = v)
                    "surface" -> c.copy(surface = v)
                    "accent" -> c.copy(accent = v)
                    "accentAlt" -> c.copy(accentAlt = v)
                    "text" -> c.copy(text = v)
                    "dim" -> c.copy(dim = v)
                    "warn" -> c.copy(warn = v)
                    else -> c.copy(danger = v)
                })
            }
            "textSize" -> cfg.copy(textSize = v.toIntOrNull() ?: return null to "textSize должен быть числом")
            "padding" -> cfg.copy(padding = v.toIntOrNull() ?: return null to "padding должен быть числом")
            "font" -> cfg.copy(font = v.lowercase())
            "prompt" -> cfg.copy(prompt = v)
            else -> return null to "неизвестный ключ. Доступны: " + (COLOR_KEYS + listOf("textSize", "padding", "font", "prompt")).joinToString(", ")
        }
        val err = validate(next)
        return if (err != null) null to err else next to null
    }
}

/** Файл nexus_config.json во внутреннем хранилище приложения. Повреждённый файл заменяется настройками по умолчанию. */
object ConfigStore {
    private const val FILE = "nexus_config.json"

    fun load(dir: File): NexusConfig = try {
        val f = File(dir, FILE)
        if (!f.exists()) NexusConfig() else ConfigOps.parse(f.readText()).first ?: NexusConfig()
    } catch (e: Exception) {
        NexusConfig()
    }

    fun save(dir: File, cfg: NexusConfig) {
        try { File(dir, FILE).writeText(ConfigOps.toJson(cfg)) } catch (e: Exception) { }
    }
}
