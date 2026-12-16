package com.example.kmpdemo.assistant

data class OsCommand(
    val command: String,
    val parameters: Map<String, CommandParameter> = emptyMap(),
)

sealed interface CommandParameter {
    data class Text(val value: String) : CommandParameter
    data class Number(val value: Double) : CommandParameter
    data class Bool(val value: Boolean) : CommandParameter
}

sealed interface LocalInterpret {
    data class CommandReady(val command: OsCommand) : LocalInterpret
    data object NeedsReasoning : LocalInterpret
    data class Unparseable(val raw: String) : LocalInterpret
}
