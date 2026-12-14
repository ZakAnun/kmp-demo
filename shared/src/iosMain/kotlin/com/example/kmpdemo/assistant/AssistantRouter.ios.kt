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
    )

internal actual fun executeConfirmedCommand(command: OsCommand): String? {
    val text = (command.parameters["text"] as? CommandParameter.Text)?.value
        ?: command.parameters.values.firstNotNullOfOrNull { (it as? CommandParameter.Text)?.value }
        ?: ""
    return executeInstalledIosCommand(command.command, text).takeIf { it.isNotBlank() }
}
