package com.example.kmpdemo.assistant

enum class ModelTier { System, Gemma1B, FunctionGemma }

sealed interface PrepareResult {
    data class Ready(val tier: ModelTier) : PrepareResult
    data object Unavailable : PrepareResult
}

sealed interface TurnSource {
    data class Local(val tier: ModelTier) : TurnSource
    data object Cloud : TurnSource
}

sealed interface TurnResult {
    data class Proposed(val command: OsCommand, val source: TurnSource) : TurnResult
    data class Confirmed(val command: OsCommand) : TurnResult
    data class Failed(val message: String) : TurnResult
    data object Unavailable : TurnResult
}

enum class PointerAction { Tap, Drag }

fun classifyPointer(distancePx: Float, thresholdPx: Float): PointerAction =
    if (distancePx >= thresholdPx) PointerAction.Drag else PointerAction.Tap

data class AssistantUiState(
    val prepare: PrepareResult? = null,
    val conversationOpen: Boolean = false,
    val draft: String = "",
    val turn: TurnResult? = null,
    val iconX: Float = 24f,
    val iconY: Float = 240f,
) {
    val inputEnabled: Boolean get() = prepare is PrepareResult.Ready
}

sealed interface AssistantEvent {
    data object IconTap : AssistantEvent
    data class IconMoved(val x: Float, val y: Float) : AssistantEvent
    data object CloseConversation : AssistantEvent
    data class DraftChanged(val text: String) : AssistantEvent
    data class Prepared(val result: PrepareResult) : AssistantEvent
    data class TurnArrived(val result: TurnResult) : AssistantEvent
    data object Confirm : AssistantEvent
}

fun reduceAssistant(state: AssistantUiState, event: AssistantEvent): AssistantUiState =
    when (event) {
        AssistantEvent.IconTap -> state.copy(conversationOpen = true)
        is AssistantEvent.IconMoved -> state.copy(iconX = event.x, iconY = event.y)
        AssistantEvent.CloseConversation -> state.copy(conversationOpen = false, draft = "", turn = null)
        is AssistantEvent.DraftChanged -> state.copy(draft = event.text)
        is AssistantEvent.Prepared -> state.copy(prepare = event.result)
        is AssistantEvent.TurnArrived -> state.copy(turn = event.result)
        AssistantEvent.Confirm -> {
            val proposed = state.turn as? TurnResult.Proposed ?: return state
            state.copy(turn = TurnResult.Confirmed(proposed.command))
        }
    }
