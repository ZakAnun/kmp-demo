package com.example.kmpdemo.assistant

enum class ModelTier { System, Gemma1B, FunctionGemma }

sealed interface PrepareResult {
    data class Ready(val tier: ModelTier) : PrepareResult
    data object Unavailable : PrepareResult
}

sealed interface TurnSource {
    data object Catalog : TurnSource
    data class Local(val tier: ModelTier) : TurnSource
    data object Cloud : TurnSource
}

sealed interface TurnResult {
    data class Proposed(val command: OsCommand, val source: TurnSource) : TurnResult
    data class Confirmed(val command: OsCommand) : TurnResult
    data class Failed(val message: String, val command: OsCommand? = null) : TurnResult
    data class Reply(val text: String) : TurnResult
    data class Clarify(val known: String, val question: String) : TurnResult
    data object Unavailable : TurnResult
}

enum class PointerAction { Tap, Drag }

fun classifyPointer(distancePx: Float, thresholdPx: Float): PointerAction =
    if (distancePx >= thresholdPx) PointerAction.Drag else PointerAction.Tap

internal fun iconOffset(stored: Float, max: Float, margin: Float): Float {
    val raw = if (stored.isNaN()) max - margin else stored
    return raw.coerceIn(0f, max)
}

data class ChatLine(
    val fromUser: Boolean,
    val text: String,
)

data class AssistantUiState(
    val prepare: PrepareResult? = null,
    val conversationOpen: Boolean = false,
    val draft: String = "",
    val lines: List<ChatLine> = emptyList(),
    val activity: List<String> = emptyList(),
    val turn: TurnResult? = null,
    val iconX: Float = Float.NaN,
    val iconY: Float = Float.NaN,
) {
    val inputEnabled: Boolean get() = prepare is PrepareResult.Ready
}

sealed interface AssistantEvent {
    data object IconTap : AssistantEvent
    data class IconMoved(val x: Float, val y: Float) : AssistantEvent
    data object CloseConversation : AssistantEvent
    data class DraftChanged(val text: String) : AssistantEvent
    data class Sent(val text: String) : AssistantEvent
    data class Noted(val text: String) : AssistantEvent
    data class Prepared(val result: PrepareResult) : AssistantEvent
    data class TurnArrived(val result: TurnResult) : AssistantEvent
}

fun reduceAssistant(state: AssistantUiState, event: AssistantEvent): AssistantUiState =
    when (event) {
        AssistantEvent.IconTap -> state.copy(conversationOpen = true)
        is AssistantEvent.IconMoved -> state.copy(iconX = event.x, iconY = event.y)
        AssistantEvent.CloseConversation ->
            state.copy(
                conversationOpen = false,
                draft = "",
                lines = emptyList(),
                activity = emptyList(),
                turn = null,
            )
        is AssistantEvent.DraftChanged -> state.copy(draft = event.text)
        is AssistantEvent.Sent -> state.copy(
            draft = "",
            activity = emptyList(),
            turn = null,
            lines = state.lines + ChatLine(fromUser = true, text = event.text),
        )
        is AssistantEvent.Noted -> state.copy(activity = state.activity + event.text)
        is AssistantEvent.Prepared -> state.copy(prepare = event.result)
        is AssistantEvent.TurnArrived -> state.copy(
            turn = event.result,
            activity = emptyList(),
            lines = event.result.chatText()?.let { text ->
                state.lines + ChatLine(fromUser = false, text = text)
            } ?: state.lines,
        )
    }

internal fun TurnResult.chatText(): String? = when (this) {
    is TurnResult.Reply -> text
    is TurnResult.Clarify -> if (known.isBlank()) question else "$known\n$question"
    is TurnResult.Proposed -> "准备执行：${commandSummary(command)}"
    is TurnResult.Failed -> {
        val label = (command?.parameters?.get("label") as? CommandParameter.Text)?.value
        if (label.isNullOrBlank()) message else "$label\n$message"
    }
    is TurnResult.Confirmed -> "已执行 ${commandLabel(command)}"
    TurnResult.Unavailable -> "本地模型不可用"
}
