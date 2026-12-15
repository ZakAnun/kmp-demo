package com.example.kmpdemo.assistant

import com.example.kmpdemo.feed.createAppHttpClient

actual fun createAssistantRouter(): CommandRouter =
    CommandRouter(
        modelsInOrder = listOf(
            IosSystemModel(),
            IosGemmaModel(),
            IosFunctionGemmaModel(),
        ),
        cloud = DeepSeekCommandClient(createAppHttpClient(), CloudAccess::current),
        os = DeviceOs.Ios,
        canExecute = ::commandIsExecutable,
    )

internal actual fun commandIsExecutable(command: OsCommand): Boolean =
    classifyIosCommand(command) !is IosExecution.Rejected

internal actual fun executeConfirmedCommand(command: OsCommand): String? {
    val text = iosPayloadText(command)
    return executeInstalledIosCommand(command.command, text).takeIf { it.isNotBlank() }
}

private val displayOnlyKeys = setOf("label", "mime", "data", "category")

private fun iosPayloadText(command: OsCommand): String =
    (command.parameters["text"] as? CommandParameter.Text)?.value
        ?: command.parameters.entries.firstNotNullOfOrNull { (key, value) ->
            if (key in displayOnlyKeys) null else (value as? CommandParameter.Text)?.value
        }
        ?: ""
