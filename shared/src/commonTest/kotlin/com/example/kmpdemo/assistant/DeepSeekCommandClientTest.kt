package com.example.kmpdemo.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeepSeekCommandClientTest {
    @Test
    fun requestUsesDeepSeekFlashWithoutForcingJson() {
        val body = deepSeekRequestBody("设一个闹钟", DeviceOs.Android)
        assertTrue(body.contains("deepseek-flash"))
        assertTrue(!body.contains("json_object"))
        assertTrue(body.contains("设一个闹钟"))
        assertTrue(body.contains("Android"))
        assertTrue(body.contains("不要输出 JSON"))
        assertTrue(body.contains("\"type\":\"disabled\""))
    }

    @Test
    fun responseContentParsesToCommand() {
        val payload = """
            {"choices":[{"message":{"content":"{\"needsReasoning\":false,\"command\":\"share\",\"parameters\":{\"text\":\"hi\"}}"}}]}
        """.trimIndent()
        val command = parseDeepSeekResponse(payload)
        assertEquals("share", command?.command)
        assertEquals(CommandParameter.Text("hi"), command?.parameters?.get("text"))
    }

    @Test
    fun emptyChoicesReturnNull() {
        assertNull(parseDeepSeekResponse("""{"choices":[]}"""))
    }

    @Test
    fun utteranceWithQuotesAndControlsStaysValidJson() {
        val utterance = "say \"hi\" \\ path\n\r\t\u0001"
        val body = deepSeekRequestBody(utterance, DeviceOs.Android)
        val root = Json.parseToJsonElement(body).jsonObject
        assertEquals("deepseek-flash", root["model"]?.jsonPrimitive?.content)
        val content = root["messages"]!!.jsonArray.first().jsonObject["content"]!!.jsonPrimitive.content
        assertTrue(content.contains(utterance))
    }

    @Test
    fun proseContentBecomesReply() {
        val payload = """{"choices":[{"message":{"content":"今天适合散步。"}}]}"""
        val reply = assertIs<CloudAnswer.Reply>(readDeepSeekAnswer(payload))
        assertEquals("今天适合散步。", reply.text)
    }

    @Test
    fun unexpectedJsonShapesReturnNull() {
        assertNull(parseDeepSeekResponse("""{"choices":{}}"""))
        assertNull(
            parseDeepSeekResponse(
                """{"choices":[{"message":{"content":{"nested":true}}}]}""",
            ),
        )
    }
}
