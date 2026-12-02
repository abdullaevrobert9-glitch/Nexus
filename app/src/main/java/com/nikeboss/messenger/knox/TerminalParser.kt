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
    data class Local(val name: String, val arg: String) : TermCommand()
    data class Unknown(val name: String) : TermCommand()
}

object TerminalParser {
    val APP_THEMES = listOf("light", "dark", "neon", "cyber", "blood", "custom")
    private val THEME_ALIASES = mapOf("cyberpunk" to "cyber", "blood_moon" to "blood")
    val LOCAL = setOf("/server", "/reset", "/logout", "/chat", "/chats", "/dm", "/find", "/export", "/ping", "/version")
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
            name in LOCAL -> TermCommand.Local(name, arg)
            name in REMOTE -> TermCommand.Remote(line)
            else -> TermCommand.Unknown(name)
        }
    }

    val HELP: List<String> = listOf(
        "Nexus KNOX — команды (в KNOX ты хозяин своего мессенджера):",
        "── Nova и сервер ──",
        "/nova_status      состояние Nova и цепочки нейросетей",
        "/security_audit   проверка безопасности аккаунта",
        "/guardian on|off  защита от незнакомых контактов",
        "/scan <текст>     проверить сообщение на опасность",
        "/reply [текст]    варианты ответа (Smart Compose)",
        "/move_db          резервная копия базы (админ сервера)",
        "/move_db <url> [токен]  копия + отправка на твой сервер",
        "/backups          список копий на сервере (админ)",
        "── Свой сервер ──",
        "/server           показать адрес сервера",
        "/server set <url> сменить сервер (после перезапуска мессенджера)",
        "/server test [url] проверить доступность",
        "/server reset     вернуть сервер по умолчанию",
        "── Чаты ──",
        "/chats            список личных диалогов",
        "/chat new <название> [private]  создать чат",
        "/chat join <код>  войти по коду",
        "/chat delete <id> удалить свой чат",
        "/dm <id>          открыть диалог с пользователем",
        "/find <запрос>    найти пользователя (id) или канал",
        "/export [channel <id>]  выгрузить переписки в JSON (в буфер обмена)",
        "── Вид и настройки ──",
        "/set_theme [имя]  тема мессенджера: " + APP_THEMES.joinToString(", "),
        "/config show|export|import <json>|set <ключ> <знач>|preset <имя>|reset",
        "/reset theme|config|server|all  сброс (all = всё, кроме аккаунта)",
        "/logout           выйти из аккаунта в мессенджере",
        "── Прочее ──",
        "/whoami /ping /version /reconnect /clear /exit",
        "Любой текст без / уходит Nova как обычное сообщение."
    )
}
