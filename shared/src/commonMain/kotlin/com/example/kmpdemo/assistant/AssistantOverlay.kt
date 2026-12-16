package com.example.kmpdemo.assistant

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.TextFieldValue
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
import kotlinx.coroutines.yield

@Composable
fun AssistantOverlay() {
    val ui = remember { mutableStateOf(AssistantUiState()) }
    val router = remember { createAssistantRouter() }
    val scope = rememberCoroutineScope()
    val turns = remember { InFlightTurns() }
    var submitting by remember { mutableStateOf(false) }

    fun dropInFlight() {
        turns.invalidate()
    }

    var dispatch: (AssistantEvent) -> Unit = {}

    fun startTurn(body: suspend (ticket: Int) -> AssistantEvent?) {
        val ticket = turns.open() ?: return
        submitting = true
        val job = scope.launch {
            try {
                val event = body(ticket)
                if (event != null && turns.isCurrent(ticket)) {
                    dispatch(event)
                }
            } finally {
                turns.finish()
                submitting = false
            }
        }
        turns.job = job
    }

    dispatch = fun(event: AssistantEvent) {
        if (event == AssistantEvent.CloseConversation) {
            dropInFlight()
            router.resetDialog()
        }
        val next = reduceAssistant(ui.value, event)
        ui.value = next
    }

    DisposableEffect(Unit) {
        onDispose { turns.invalidate() }
    }

    LaunchedEffect(Unit) {
        val prepared = try {
            withContext(Dispatchers.Default) {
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
        val margin = with(density) { 16.dp.toPx() }
        val threshold = with(density) { 8.dp.toPx() }
        val maxX = (parent.width - iconPx).coerceAtLeast(0f)
        val maxY = (parent.height - iconPx).coerceAtLeast(0f)
        val shownX = if (parent.width == 0) 0f else iconOffset(state.iconX, maxX, margin)
        val shownY = if (parent.height == 0) 0f else iconOffset(state.iconY, maxY, margin)

        FloatingActionButton(
            onClick = {},
            modifier = Modifier
                .offset { IntOffset(shownX.roundToInt(), shownY.roundToInt()) }
                .size(56.dp)
                .pointerInput(threshold, maxX, maxY, margin) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        down.consume()
                        val originX = iconOffset(ui.value.iconX, maxX, margin)
                        val originY = iconOffset(ui.value.iconY, maxY, margin)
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
                onConfirm = { proposed ->
                    if (submitting) return@ConversationLayer
                    startTurn { ticket ->
                        AssistantEvent.TurnArrived(
                            executeWhenRecognized(
                                proposed,
                                isCurrent = { turns.isCurrent(ticket) },
                                note = {
                                    withContext(Dispatchers.Main) {
                                        if (turns.isCurrent(ticket)) {
                                            dispatch(AssistantEvent.Noted("正在交给系统执行"))
                                            yield()
                                        }
                                    }
                                },
                                execute = { command ->
                                    withContext(Dispatchers.Default) {
                                        executeConfirmedCommand(command)
                                    }
                                },
                            ),
                        )
                    }
                },
                onSubmit = { draft ->
                    if (submitting) return@ConversationLayer
                    if (!ui.value.inputEnabled || draft.isBlank()) return@ConversationLayer
                    dispatch(AssistantEvent.Sent(draft))
                    startTurn { ticket ->
                        val result = try {
                            withContext(Dispatchers.Default) {
                                router.interpret(draft) { step ->
                                    withContext(Dispatchers.Main) {
                                        if (turns.isCurrent(ticket)) {
                                            dispatch(AssistantEvent.Noted(step))
                                            yield()
                                        }
                                    }
                                }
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
    onConfirm: (TurnResult.Proposed) -> Unit,
    onSubmit: (String) -> Unit,
) {
    val status = when (val prepare = state.prepare) {
        null -> "正在加载端侧模型"
        PrepareResult.Unavailable -> "本地模型不可用"
        is PrepareResult.Ready -> prepare.tier.displayName()
    }
    val keyboard = LocalSoftwareKeyboardController.current
    var field by remember(state.conversationOpen) { mutableStateOf(TextFieldValue(state.draft)) }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            event.changes.forEach { change ->
                                if (!change.isConsumed) change.consume()
                            }
                        }
                    }
                }
                .padding(16.dp),
        ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(status, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onEvent(AssistantEvent.CloseConversation) }) {
                        Text("关闭")
                    }
                }
                Spacer(Modifier.height(12.dp))
                val transcript = rememberScrollState()
                LaunchedEffect(state.lines.size, state.activity.lastOrNull()) {
                    transcript.scrollTo(transcript.maxValue)
                }
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(transcript),
                ) {
                    state.lines.forEach { line ->
                        val speaker = if (line.fromUser) "我" else "助手"
                        Text("$speaker：${line.text}")
                        Spacer(Modifier.height(8.dp))
                    }
                    val proposal = state.turn as? TurnResult.Proposed
                    if (proposal != null) {
                        Button(
                            onClick = { onConfirm(proposal) },
                            enabled = !submitting,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("确认执行")
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    state.activity.forEach { step ->
                        Text(
                            step,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp),
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
                OutlinedTextField(
                    value = field,
                    onValueChange = { updated ->
                        field = updated
                        onEvent(AssistantEvent.DraftChanged(updated.text))
                    },
                    enabled = state.inputEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focus ->
                            if (focus.isFocused) keyboard?.show()
                        },
                    placeholder = { Text("输入指令") },
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        val text = field.text.trim()
                        if (!state.inputEnabled || text.isBlank() || submitting) return@Button
                        field = TextFieldValue("")
                        onSubmit(text)
                    },
                    enabled = state.inputEnabled && field.text.isNotBlank() && !submitting,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("发送")
                }
            }
    }
}

internal class InFlightTurns {
    private var current: Int = 0
    var job: Job? = null
    var busy: Boolean = false
        private set

    fun open(): Int? {
        if (busy) return null
        busy = true
        current += 1
        return current
    }

    fun invalidate() {
        current += 1
        job?.cancel()
        job = null
    }

    fun finish() {
        busy = false
        job = null
    }

    fun isCurrent(ticket: Int): Boolean = ticket == current
}

private fun ModelTier.displayName(): String = when (this) {
    ModelTier.System -> "System"
    ModelTier.Gemma1B -> "Gemma 3 1B"
    ModelTier.FunctionGemma -> "FunctionGemma"
}

internal suspend fun executeWhenRecognized(
    result: TurnResult,
    isCurrent: () -> Boolean,
    note: suspend () -> Unit,
    execute: suspend (OsCommand) -> String?,
): TurnResult {
    val proposed = result as? TurnResult.Proposed ?: return result
    if (!isCurrent()) return result
    note()
    if (!isCurrent()) return result
    val failure = try {
        execute(proposed.command)
    } catch (error: Throwable) {
        if (error is CancellationException) throw error
        error.message?.takeIf { it.isNotBlank() } ?: "当前系统无法执行"
    }
    if (!isCurrent()) return result
    return if (failure != null) {
        TurnResult.Failed(failure, proposed.command)
    } else {
        TurnResult.Confirmed(proposed.command)
    }
}
