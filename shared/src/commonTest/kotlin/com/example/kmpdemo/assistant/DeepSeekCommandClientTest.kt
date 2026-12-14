package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeepSeekCommandClientTest {
    @Test
    fun requestUsesDeepSeekFlashAndJsonObject() {
        val body = deepSeekRequestBody("设一个闹钟", DeviceOs.Android)
        assertTrue(body.contains("deepseek-flash"))
        assertTrue(body.contains("json_object"))
        assertTrue(body.contains("设一个闹钟"))
        assertTrue(body.contains("Android"))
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
}
