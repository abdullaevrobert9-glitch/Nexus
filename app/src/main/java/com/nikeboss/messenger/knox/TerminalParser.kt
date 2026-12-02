package com.nikeboss.messenger.knox

/** Разбор строки терминала Nexus KNOX. Чистый Kotlin: без Android, покрыт тестами. */
sealed class TermCommand {
    object Empty : TermCommand()
    object Help : TermCommand()
    object Clear : TermCommand()
    object Exit : TermCommand()
    object Whoami : TermCommand()
    object Reconnect : TermCommand()
    data class SetTheme(val name: String?) : TermCommand()
    data class Config(val action: String, val arg: String) : TermCommand()
    /** Уходит на сервер в чат Nova: команды /nova_status, /security_audit, /move_db, ... и обычный текст. */
    data class Remote(val line: String) : TermCommand()
    data class Unknown(val name: String) : TermCommand()
}

object TerminalParser {
    val APP_THEMES = listOf("light", "dark", "neon", "cyber", "blood")
    private val THEME_ALIASES = mapOf("cyberpunk" to "cyber", "blood_moon" to "blood")
    private val REMOTE = setOf("/nova_status", "/security_audit", "/move_db", "/scan", "/reply", "/guardian")

    fun normalizeTheme(raw: String): String? {
        val t = raw.trim().lowercase()
        val n = THEME_ALIASES[t] ?: t
        return if (n in APP_THEMES) n else null
    }

    fun parse(input: String): TermCommand {
        val line = input.trim()
        if (line.isEmpty()) return TermCommand.Empty
        if (!line.startsWith("/")) return TermCommand.Remote(line)
        val name = line.substringBefore(' ').lowercase()
        val arg = line.substringAfter(' ', "").trim()
        return when {
            name == "/help" || name == "/?" -> TermCommand.Help
            name == "/clear" -> TermCommand.Clear
            name == "/exit" || name == "/quit" || name == "/close" -> TermCommand.Exit
            name == "/whoami" -> TermCommand.Whoami
            name == "/reconnect" -> TermCommand.Reconnect
            name == "/set_theme" -> TermCommand.SetTheme(arg.ifEmpty { null })
            name == "/config" -> TermCommand.Config(arg.substringBefore(' ').lowercase(), arg.substringAfter(' ', "").trim())
            name in REMOTE -> TermCommand.Remote(line)
            else -> TermCommand.Unknown(name)
        }
    }

    val HELP: List<String> = listOf(
        "Nexus KNOX — команды:",
        "/nova_status      состояние Nova",
        "/security_audit   проверка безопасности аккаунта",
        "/guardian on|off  защита от незнакомых контактов",
        "/scan <текст>     проверить сообщение на опасность",
        "/reply [текст]    варианты ответа (Smart Compose)",
        "/move_db          резервная копия базы (админ сервера)",
        "/set_theme [имя]  тема мессенджера: " + APP_THEMES.joinToString(", "),
        "/config show|export|import <json>|set <ключ> <знач>|preset <имя>|reset",
        "/whoami /reconnect /clear /exit",
        "Любой текст без / уходит Nova как обычное сообщение."
    )
}
