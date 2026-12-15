@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.example.kmpdemo.assistant

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AssistantOverlay() {
    val ui = remember { mutableStateOf(AssistantUiState()) }
    val router = remember { createAssistantRouter() }
    val scope = rememberCoroutineScope()
    val turns = remember { InFlightTurns() }
    var submitting by remember { mutableStateOf(false) }

    fun dropInFlight() {
        turns.invalidate()
        submitting = false
    }

    var dispatch: (AssistantEvent) -> Unit = {}

    fun startTurn(body: suspend () -> AssistantEvent?) {
        if (submitting) return
        val ticket = turns.open()
        submitting = true
        val job = scope.launch {
            try {
                val event = body()
                if (event != null && turns.isCurrent(ticket)) {
                    dispatch(event)
                }
            } finally {
                if (turns.isCurrent(ticket)) {
                    submitting = false
                    turns.job = null
                }
            }
        }
        turns.job = job
    }

    dispatch = fun(event: AssistantEvent) {
        if (event == AssistantEvent.CloseConversation) {
            dropInFlight()
        }
        if (event == AssistantEvent.Confirm && submitting) return
        val next = reduceAssistant(ui.value, event)
        ui.value = next
        if (event == AssistantEvent.Confirm) {
            val confirmed = next.turn as? TurnResult.Confirmed ?: return
            startTurn {
                val failure = try {
                    withContext(Dispatchers.IO) {
                        executeConfirmedCommand(confirmed.command)
                    }
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    error.message?.takeIf { it.isNotBlank() } ?: "当前系统无法执行"
                }
                failure?.let { AssistantEvent.TurnArrived(TurnResult.Failed(it)) }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { turns.invalidate() }
    }

    LaunchedEffect(Unit) {
        val prepared = try {
            withContext(Dispatchers.IO) {
                router.prepare()
            }
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            PrepareResult.Unavailable
        }
        dispatch(AssistantEvent.Prepared(prepared))
    }

    val state = ui.value
    var parent by remember { mutableStateOf(IntSize.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { parent = it },
    ) {
        val density = LocalDensity.current
        val iconPx = with(density) { 56.dp.toPx() }
        val threshold = with(density) { 8.dp.toPx() }
        val maxX = (parent.width - iconPx).coerceAtLeast(0f)
        val maxY = (parent.height - iconPx).coerceAtLeast(0f)
        val shownX = if (parent.width == 0) state.iconX else state.iconX.coerceIn(0f, maxX)
        val shownY = if (parent.height == 0) state.iconY else state.iconY.coerceIn(0f, maxY)

        FloatingActionButton(
            onClick = {},
            modifier = Modifier
                .offset { IntOffset(shownX.roundToInt(), shownY.roundToInt()) }
                .size(56.dp)
                .pointerInput(threshold, maxX, maxY) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        down.consume()
                        val originX = ui.value.iconX
                        val originY = ui.value.iconY
                        var total = Offset.Zero
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val delta = change.positionChange()
                            if (delta != Offset.Zero) {
                                change.consume()
                                total += delta
                                if (classifyPointer(total.getDistance(), threshold) == PointerAction.Drag) {
                                    dispatch(
                                        AssistantEvent.IconMoved(
                                            x = (originX + total.x).coerceIn(0f, maxX),
                                            y = (originY + total.y).coerceIn(0f, maxY),
                                        ),
                                    )
                                }
                            }
                            if (!change.pressed) {
                                if (classifyPointer(total.getDistance(), threshold) == PointerAction.Tap) {
                                    dispatch(AssistantEvent.IconTap)
                                }
                                break
                            }
                        }
                    }
                },
        ) {
            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "助手")
        }

        if (state.conversationOpen) {
            ConversationLayer(
                state = state,
                submitting = submitting,
                onEvent = dispatch,
                onSubmit = {
                    if (submitting) return@ConversationLayer
                    val draft = ui.value.draft
                    if (!ui.value.inputEnabled || draft.isBlank()) return@ConversationLayer
                    startTurn {
                        val result = try {
                            withContext(Dispatchers.IO) {
                                router.interpret(draft)
                            }
                        } catch (error: Throwable) {
                            if (error is CancellationException) throw error
                            TurnResult.Failed(error.message?.takeIf { it.isNotBlank() } ?: "云端没有返回可执行命令")
                        }
                        AssistantEvent.TurnArrived(result)
                    }
                },
            )
        }
    }
}

@Composable
private fun ConversationLayer(
    state: AssistantUiState,
    submitting: Boolean,
    onEvent: (AssistantEvent) -> Unit,
    onSubmit: () -> Unit,
) {
    val status = when (val prepare = state.prepare) {
        null -> "正在加载端侧模型"
        PrepareResult.Unavailable -> "本地模型不可用"
        is PrepareResult.Ready -> prepare.tier.displayName()
    }
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .matchParentSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                                if (event.changes.none { it.pressed }) break
                            }
                        }
                    },
            )
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(status, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onEvent(AssistantEvent.CloseConversation) }) {
                        Text("关闭")
                    }
                }
                Spacer(Modifier.height(12.dp))
                Column(Modifier.weight(1f)) {
                    when (val turn = state.turn) {
                        is TurnResult.Proposed -> {
                            Text(turn.command.command, style = MaterialTheme.typography.titleSmall)
                            turn.command.parameters.forEach { (key, value) ->
                                Text("$key: ${value.displayValue()}")
                            }
                            Text(turn.source.displayName(), style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { onEvent(AssistantEvent.Confirm) }) {
                                Text("确认执行")
                            }
                        }
                        is TurnResult.Failed -> Text(turn.message, color = MaterialTheme.colorScheme.error)
                        is TurnResult.Confirmed -> Text("已确认 ${turn.command.command}")
                        TurnResult.Unavailable -> Text("本地模型不可用")
                        null -> Unit
                    }
                }
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = { onEvent(AssistantEvent.DraftChanged(it)) },
                    enabled = state.inputEnabled,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("输入指令") },
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onSubmit,
                    enabled = state.inputEnabled && state.draft.isNotBlank() && !submitting,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("发送")
                }
            }
        }
    }
}

private class InFlightTurns {
    var current: Int = 0
    var job: Job? = null

    fun open(): Int {
        current += 1
        return current
    }

    fun invalidate() {
        current += 1
        job?.cancel()
        job = null
    }

    fun isCurrent(ticket: Int): Boolean = ticket == current
}

private fun ModelTier.displayName(): String = when (this) {
    ModelTier.System -> "System"
    ModelTier.Gemma1B -> "Gemma 3 1B"
    ModelTier.FunctionGemma -> "FunctionGemma"
}

private fun TurnSource.displayName(): String = when (this) {
    is TurnSource.Local -> "本地 ${tier.displayName()}"
    TurnSource.Cloud -> "云端"
}

private fun CommandParameter.displayValue(): String = when (this) {
    is CommandParameter.Text -> value
    is CommandParameter.Number -> value.toString()
    is CommandParameter.Bool -> value.toString()
}
