package com.example.kmpdemo.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val json = Json { ignoreUnknownKeys = true }

fun parseGemmaCommand(raw: String): LocalInterpret {
    val obj = raw.toJsonObject() ?: return LocalInterpret.Unparseable(raw)
    val needsReasoning = obj.boolean("needsReasoning") == true
    if (needsReasoning) return LocalInterpret.NeedsReasoning
    val command = obj.string("command").orEmpty()
    if (command.isBlank()) return LocalInterpret.Unparseable(raw)
    return LocalInterpret.CommandReady(OsCommand(command, obj.parameters("parameters")))
}

fun parseFunctionCall(raw: String): LocalInterpret {
    val obj = raw.toJsonObject() ?: return LocalInterpret.Unparseable(raw)
    val name = obj.string("name").orEmpty()
    if (name.isBlank()) return LocalInterpret.NeedsReasoning
    return LocalInterpret.CommandReady(OsCommand(name, obj.parameters("arguments")))
}

private fun String.toJsonObject(): JsonObject? =
    runCatching { json.parseToJsonElement(this).jsonObject }.getOrNull()

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.boolean(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.parameters(key: String): Map<String, CommandParameter> {
    val obj = this[key] as? JsonObject ?: return emptyMap()
    return obj.mapValues { (_, value) ->
        val primitive = value as? JsonPrimitive
            ?: return@mapValues CommandParameter.Text(value.toString())
        if (primitive.isString) return@mapValues CommandParameter.Text(primitive.content)
        primitive.booleanOrNull?.let { return@mapValues CommandParameter.Bool(it) }
        primitive.doubleOrNull?.let { return@mapValues CommandParameter.Number(it) }
        CommandParameter.Text(primitive.content)
    }
}
