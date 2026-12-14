package com.example.kmpdemo.assistant

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val deepSeekJson = Json { ignoreUnknownKeys = true }

fun deepSeekRequestBody(utterance: String, os: DeviceOs): String {
    val osName = if (os == DeviceOs.Android) "Android" else "iOS"
    val instruction = """
        你是${osName}命令生成器。只输出一个 JSON 对象，不要 Markdown。
        形状固定为 {"needsReasoning":false,"command":"...","parameters":{}}。
        Android 的 command 必须是 Intent action。iOS 的 command 必须是 URL，或字符串 share。
        parameters 的值只能是字符串、数字或布尔值。
        用户的话：$utterance
    """.trimIndent()
    return """{"model":"deepseek-flash","messages":[{"role":"system","content":${jsonString(instruction)}}],"response_format":{"type":"json_object"},"thinking":{"type":"disabled"},"stream":false}"""
}

fun parseDeepSeekResponse(payload: String): OsCommand? {
    val root = runCatching { deepSeekJson.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return null
    val text = root["choices"]?.jsonArray?.firstOrNull()
        ?.jsonObject?.get("message")?.jsonObject
        ?.get("content")?.jsonPrimitive?.contentOrNull
        ?: return null
    return (parseGemmaCommand(text) as? LocalInterpret.CommandReady)?.command
}

class DeepSeekCommandClient(
    private val http: HttpClient,
    private val apiKey: () -> String?,
) : CloudReasoner {
    override suspend fun complete(utterance: String, os: DeviceOs): OsCommand? {
        val key = apiKey() ?: return null
        val response = http.post("https://api.deepseek.com/chat/completions") {
            header("Authorization", "Bearer $key")
            contentType(ContentType.Application.Json)
            setBody(deepSeekRequestBody(utterance, os))
        }
        return parseDeepSeekResponse(response.bodyAsText())
    }
}

private fun jsonString(value: String): String =
    buildString {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                else -> append(ch)
            }
        }
        append('"')
    }
