package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class AssistantUiTest {
    @Test
    fun movementWithinThresholdIsTap() {
        assertEquals(PointerAction.Tap, classifyPointer(distancePx = 7.9f, thresholdPx = 8f))
    }

    @Test
    fun movementBeyondThresholdIsDrag() {
        assertEquals(PointerAction.Drag, classifyPointer(distancePx = 8f, thresholdPx = 8f))
    }

    @Test
    fun unsetIconSitsAtTheBottomEnd() {
        assertEquals(400f, iconOffset(stored = Float.NaN, max = 416f, margin = 16f))
        assertEquals(80f, iconOffset(stored = 80f, max = 416f, margin = 16f))
    }

    @Test
    fun tapOpensConversationWhilePreparing() {
        val next = reduceAssistant(AssistantUiState(), AssistantEvent.IconTap)
        assertTrue(next.conversationOpen)
        assertFalse(next.inputEnabled)
    }

    @Test
    fun readyModelEnablesInput() {
        val next = reduceAssistant(
            AssistantUiState(conversationOpen = true),
            AssistantEvent.Prepared(PrepareResult.Ready(ModelTier.Gemma1B)),
        )
        assertTrue(next.inputEnabled)
        assertEquals(ModelTier.Gemma1B, (next.prepare as PrepareResult.Ready).tier)
    }

    @Test
    fun unavailableKeepsInputDisabled() {
        val next = reduceAssistant(
            AssistantUiState(conversationOpen = true),
            AssistantEvent.Prepared(PrepareResult.Unavailable),
        )
        assertFalse(next.inputEnabled)
    }

    @Test
    fun recognizedCommandIsRecordedAsExecuted() {
        val command = OsCommand("share", mapOf("label" to CommandParameter.Text("分享 a")))
        val next = reduceAssistant(
            AssistantUiState(conversationOpen = true, lines = listOf(ChatLine(fromUser = true, text = "分享"))),
            AssistantEvent.TurnArrived(TurnResult.Confirmed(command)),
        )
        assertEquals(command, assertIs<TurnResult.Confirmed>(next.turn).command)
        assertEquals("已执行 分享 a", next.lines.last().text)
    }

    @Test
    fun closeConversationClearsDraftAndTurn() {
        val start = AssistantUiState(
            conversationOpen = true,
            draft = "你好",
            turn = TurnResult.Failed("x"),
            prepare = PrepareResult.Ready(ModelTier.Gemma1B),
        )
        val next = reduceAssistant(start, AssistantEvent.CloseConversation)
        assertEquals(false, next.conversationOpen)
        assertEquals("", next.draft)
        assertEquals(emptyList(), next.lines)
        assertEquals(null, next.turn)
        assertEquals(PrepareResult.Ready(ModelTier.Gemma1B), next.prepare)
    }

    @Test
    fun failedExecutionKeepsOriginalCommand() {
        val command = OsCommand("android.intent.action.SEND")
        val next = reduceAssistant(
            AssistantUiState(conversationOpen = true),
            AssistantEvent.TurnArrived(TurnResult.Failed("当前系统无法执行", command)),
        )
        val failed = assertIs<TurnResult.Failed>(next.turn)
        assertEquals(command, failed.command)
        assertEquals("当前系统无法执行", failed.message)
    }

    @Test
    fun clarifyShowsExtractedContentWithoutBecomingACommand() {
        val next = reduceAssistant(
            AssistantUiState(conversationOpen = true),
            AssistantEvent.TurnArrived(
                TurnResult.Clarify("预约", "要预约哪一天、几点？例如 2026.12.15 16:00"),
            ),
        )
        assertEquals(
            "预约\n要预约哪一天、几点？例如 2026.12.15 16:00",
            next.lines.single().text,
        )
        assertIs<TurnResult.Clarify>(next.turn)
    }

    @Test
    fun workNotesStayUnderTheMessageUntilTheReplyArrives() {
        val sent = reduceAssistant(
            AssistantUiState(conversationOpen = true),
            AssistantEvent.Sent("做一杯咖啡"),
        )
        val working = reduceAssistant(sent, AssistantEvent.Noted("交给本地模型"))
        assertEquals(listOf("交给本地模型"), working.activity)
        assertEquals(listOf(ChatLine(fromUser = true, text = "做一杯咖啡")), working.lines)
        val answered = reduceAssistant(working, AssistantEvent.TurnArrived(TurnResult.Reply("这个我还做不了")))
        assertEquals(emptyList(), answered.activity)
        assertEquals("这个我还做不了", answered.lines.last().text)
    }

    @Test
    fun executionHidesTheWorkAndShowsTheOutcome() {
        val command = OsCommand("share", mapOf("label" to CommandParameter.Text("分享")))
        val working = AssistantUiState(
            conversationOpen = true,
            lines = listOf(ChatLine(fromUser = true, text = "分享")),
            activity = listOf("正在交给系统执行"),
        )
        val done = reduceAssistant(working, AssistantEvent.TurnArrived(TurnResult.Confirmed(command)))
        assertEquals(emptyList(), done.activity)
        assertEquals("已执行 分享", done.lines.last().text)
    }

    @Test
    fun executionErrorReplacesTheWorkNotesWithTheReply() {
        val command = OsCommand("share")
        val working = AssistantUiState(
            conversationOpen = true,
            lines = listOf(ChatLine(fromUser = true, text = "分享")),
            activity = listOf("正在交给系统执行"),
            turn = TurnResult.Confirmed(command),
        )
        val failed = reduceAssistant(
            working,
            AssistantEvent.TurnArrived(TurnResult.Failed("当前系统无法执行", command)),
        )
        assertEquals(emptyList(), failed.activity)
        assertEquals("当前系统无法执行", failed.lines.last().text)
    }

    @Test
    fun recognizedSearchWaitsForConfirmation() {
        val command = OsCommand(
            "https://www.bing.com/search?q=hotels",
            mapOf("label" to CommandParameter.Text("必应搜索 hotels")),
        )
        val working = AssistantUiState(
            conversationOpen = true,
            lines = listOf(ChatLine(fromUser = true, text = "search hotels")),
            activity = listOf("对照系统命令", "识别为系统命令"),
        )
        val done = reduceAssistant(working, AssistantEvent.TurnArrived(TurnResult.Proposed(command, TurnSource.Catalog)))
        assertEquals(emptyList(), done.activity)
        assertIs<TurnResult.Proposed>(done.turn)
        assertEquals("准备执行：必应搜索 hotels", done.lines.last().text)
        val sent = reduceAssistant(done, AssistantEvent.Sent("算了"))
        assertEquals(null, sent.turn)
    }

    @Test
    fun closedTurnKeepsTheNextSendWaiting() {
        val turns = InFlightTurns()
        val first = turns.open()
        assertTrue(first != null)
        turns.invalidate()
        assertFalse(turns.isCurrent(first!!))
        assertTrue(turns.busy)
        assertNull(turns.open())
        turns.finish()
        assertFalse(turns.busy)
        assertTrue(turns.open() != null)
    }

    @Test
    fun onlyACurrentProposalIsExecuted() = runTest {
        val command = OsCommand("share", mapOf("label" to CommandParameter.Text("分享")))
        var calls = 0
        val done = executeWhenRecognized(
            TurnResult.Proposed(command, TurnSource.Catalog),
            isCurrent = { true },
            note = {},
            execute = {
                calls += 1
                null
            },
        )
        assertIs<TurnResult.Confirmed>(done)
        val skipped = executeWhenRecognized(
            TurnResult.Proposed(command, TurnSource.Catalog),
            isCurrent = { false },
            note = {},
            execute = {
                calls += 1
                null
            },
        )
        assertIs<TurnResult.Proposed>(skipped)
        var current = true
        val closedDuringHandoff = executeWhenRecognized(
            TurnResult.Proposed(command, TurnSource.Catalog),
            isCurrent = { current },
            note = { current = false },
            execute = {
                calls += 1
                null
            },
        )
        assertIs<TurnResult.Proposed>(closedDuringHandoff)
        val question = executeWhenRecognized(
            TurnResult.Clarify("搜索", "搜索什么？"),
            isCurrent = { true },
            note = {},
            execute = {
                calls += 1
                null
            },
        )
        assertIs<TurnResult.Clarify>(question)
        assertEquals(1, calls)
    }

    @Test
    fun sentTextAppearsBeforeTheReply() {
        val sent = reduceAssistant(
            AssistantUiState(conversationOpen = true, draft = "你好"),
            AssistantEvent.Sent("你好"),
        )
        assertEquals("", sent.draft)
        assertEquals(ChatLine(fromUser = true, text = "你好"), sent.lines.single())
        val answered = reduceAssistant(sent, AssistantEvent.TurnArrived(TurnResult.Reply("我在")))
        assertEquals(
            listOf(
                ChatLine(fromUser = true, text = "你好"),
                ChatLine(fromUser = false, text = "我在"),
            ),
            answered.lines,
        )
    }
}
