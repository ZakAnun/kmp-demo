package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class CommandParsersTest {
    @Test
    fun gemmaJsonBecomesCommand() {
        val raw = """
            {"needsReasoning":false,"command":"android.intent.action.SEND","parameters":{"android.intent.extra.TEXT":"你好"}}
        """.trimIndent()
        val parsed = parseGemmaCommand(raw)
        val ready = assertIs<LocalInterpret.CommandReady>(parsed)
        assertEquals("android.intent.action.SEND", ready.command.command)
        assertEquals(
            CommandParameter.Text("你好"),
            ready.command.parameters["android.intent.extra.TEXT"],
        )
    }

    @Test
    fun gemmaNeedsReasoningIgnoresCommand() {
        val raw = """{"needsReasoning":true,"command":"share","parameters":{}}"""
        assertEquals(LocalInterpret.NeedsReasoning, parseGemmaCommand(raw))
    }

    @Test
    fun gemmaEmptyCommandIsUnparseable() {
        assertIs<LocalInterpret.Unparseable>(
            parseGemmaCommand("""{"needsReasoning":false,"command":"","parameters":{}}"""),
        )
    }

    @Test
    fun gemmaNumberAndBoolParameters() {
        val raw = """
            {"needsReasoning":false,"command":"android.intent.action.SET_ALARM","parameters":{"android.intent.extra.alarm.HOUR":7,"android.intent.extra.alarm.SKIP_UI":true}}
        """.trimIndent()
        val ready = assertIs<LocalInterpret.CommandReady>(parseGemmaCommand(raw))
        assertEquals(CommandParameter.Number(7.0), ready.command.parameters["android.intent.extra.alarm.HOUR"])
        assertEquals(CommandParameter.Bool(true), ready.command.parameters["android.intent.extra.alarm.SKIP_UI"])
    }

    @Test
    fun functionNameBecomesCommand() {
        val raw = """{"name":"share","arguments":{"text":"测试"}}"""
        val ready = assertIs<LocalInterpret.CommandReady>(parseFunctionCall(raw))
        assertEquals("share", ready.command.command)
        assertEquals(CommandParameter.Text("测试"), ready.command.parameters["text"])
    }

    @Test
    fun blankFunctionNameNeedsReasoning() {
        assertEquals(
            LocalInterpret.NeedsReasoning,
            parseFunctionCall("""{"name":"","arguments":{}}"""),
        )
    }

    @Test
    fun malformedJsonIsUnparseable() {
        assertIs<LocalInterpret.Unparseable>(parseGemmaCommand("不是 json"))
        assertIs<LocalInterpret.Unparseable>(parseFunctionCall("{"))
    }

    @Test
    fun proseAroundCommandJsonStillParses() {
        val raw = """好的 {"needsReasoning":false,"command":"share","parameters":{"text":"hi"}} 以上。"""
        val ready = assertIs<LocalInterpret.CommandReady>(parseGemmaCommand(raw))
        assertEquals("share", ready.command.command)
        assertEquals(CommandParameter.Text("hi"), ready.command.parameters["text"])
    }

    @Test
    fun functionCallShapeBecomesCommand() {
        val raw = """{"name":"share","arguments":{"text":"测试"}}"""
        val ready = assertIs<LocalInterpret.CommandReady>(parseGemmaCommand(raw))
        assertEquals("share", ready.command.command)
        assertEquals(CommandParameter.Text("测试"), ready.command.parameters["text"])
    }
}
