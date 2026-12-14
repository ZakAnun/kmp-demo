package com.example.kmpdemo.assistant

sealed interface IosExecution {
    data object Share : IosExecution
    data class OpenUrl(val url: String) : IosExecution
    data object Rejected : IosExecution
}

fun classifyIosCommand(command: OsCommand): IosExecution {
    val value = command.command.trim()
    return when {
        value.isEmpty() -> IosExecution.Rejected
        value == "share" -> IosExecution.Share
        value.startsWith("http://") || value.startsWith("https://") -> IosExecution.OpenUrl(value)
        else -> IosExecution.Rejected
    }
}
