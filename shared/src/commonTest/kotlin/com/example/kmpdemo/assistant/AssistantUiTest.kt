package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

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
    fun confirmMarksProposedCommand() {
        val command = OsCommand("share", mapOf("text" to CommandParameter.Text("a")))
        val start = AssistantUiState(
            conversationOpen = true,
            prepare = PrepareResult.Ready(ModelTier.Gemma1B),
            turn = TurnResult.Proposed(command, TurnSource.Local(ModelTier.Gemma1B)),
        )
        val next = reduceAssistant(start, AssistantEvent.Confirm)
        assertEquals(command, assertIs<TurnResult.Confirmed>(next.turn).command)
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
        assertEquals(null, next.turn)
        assertEquals(PrepareResult.Ready(ModelTier.Gemma1B), next.prepare)
    }
}
