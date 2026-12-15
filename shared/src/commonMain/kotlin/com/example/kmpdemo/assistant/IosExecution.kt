package com.example.kmpdemo.assistant

sealed interface IosExecution {
    data object Share : IosExecution
    data class OpenUrl(val url: String) : IosExecution
    data class CalendarEditor(
        val mode: String,
        val title: String,
        val content: String,
        val notes: String,
        val startMillis: Long,
        val endMillis: Long,
    ) : IosExecution
    data object Rejected : IosExecution
}

fun classifyIosCommand(command: OsCommand): IosExecution {
    val value = command.command.trim()
    return when {
        value.isEmpty() -> IosExecution.Rejected
        value == "share" -> IosExecution.Share
        calendarEditorOf(value) != null -> calendarEditorOf(value)!!
        iosUrl(value) -> IosExecution.OpenUrl(value)
        else -> IosExecution.Rejected
    }
}

internal fun calendarEditorOf(value: String): IosExecution.CalendarEditor? {
    val raw = value.trim()
    if (!raw.startsWith("kmp-calendar://")) return null
    val rest = raw.removePrefix("kmp-calendar://")
    val mode = rest.substringBefore("?").ifBlank { return null }
    val fields = rest.substringAfter("?", "")
        .split("&")
        .mapNotNull { part ->
            val key = part.substringBefore("=")
            if (key.isEmpty()) null else key to urlDecode(part.substringAfter("=", ""))
        }
        .toMap()
    val start = fields["start"]?.toLongOrNull() ?: return null
    val end = fields["end"]?.toLongOrNull() ?: (start + 3_600_000L)
    return IosExecution.CalendarEditor(
        mode = mode,
        title = fields["title"].orEmpty(),
        content = fields["content"].orEmpty(),
        notes = fields["notes"].orEmpty(),
        startMillis = start,
        endMillis = end,
    )
}

private fun urlDecode(value: String): String {
    val bytes = ArrayList<Byte>()
    var index = 0
    while (index < value.length) {
        val ch = value[index]
        if (ch == '%' && index + 2 < value.length) {
            val byte = value.substring(index + 1, index + 3).toIntOrNull(16)
            if (byte != null) {
                bytes += byte.toByte()
                index += 3
                continue
            }
        }
        ch.toString().encodeToByteArray().forEach { bytes += it }
        index += 1
    }
    return bytes.toByteArray().decodeToString()
}

private fun iosUrl(value: String): Boolean {
    val lower = value.lowercase()
    return lower.startsWith("http://") ||
        lower.startsWith("https://") ||
        lower.startsWith("calshow:") ||
        lower.startsWith("tel:") ||
        lower.startsWith("sms:") ||
        lower.startsWith("mailto:") ||
        lower.startsWith("message://") ||
        lower.startsWith("maps://") ||
        lower.startsWith("photos-redirect://") ||
        lower.startsWith("app-prefs:")
}
