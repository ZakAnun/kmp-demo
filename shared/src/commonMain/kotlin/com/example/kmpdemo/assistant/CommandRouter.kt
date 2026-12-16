package com.example.kmpdemo.assistant

import kotlin.coroutines.cancellation.CancellationException

enum class DeviceOs { Android, Ios }

interface OnDeviceModel {
    val tier: ModelTier
    suspend fun prepare(): Boolean
    suspend fun interpret(utterance: String): LocalInterpret
}

sealed interface CloudAnswer {
    data class Command(val command: OsCommand) : CloudAnswer
    data class Reply(val text: String) : CloudAnswer
}

interface CloudReasoner {
    fun available(): Boolean = true
    suspend fun complete(utterance: String, os: DeviceOs): CloudAnswer?
}

class CommandRouter(
    private val modelsInOrder: List<OnDeviceModel>,
    private val cloud: CloudReasoner,
    private val os: DeviceOs,
    private val canExecute: (OsCommand) -> Boolean = { true },
) {
    private var active: OnDeviceModel? = null
    private var frame: ActiveFrame? = null

    fun resetDialog() {
        frame = null
    }

    suspend fun prepare(): PrepareResult {
        active = null
        frame = null
        for (model in modelsInOrder) {
            val ready = try {
                model.prepare()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            }
            if (ready) {
                active = model
                return PrepareResult.Ready(model.tier)
            }
        }
        return PrepareResult.Unavailable
    }

    suspend fun interpret(utterance: String, onStep: suspend (String) -> Unit = {}): TurnResult {
        val trimmed = utterance.trim()
        if (trimmed.isEmpty()) return TurnResult.Failed("本地模型没有返回内容")
        continueFrame(trimmed, onStep)?.let { return it }
        return startTurn(trimmed, onStep)
    }

    private suspend fun continueFrame(
        trimmed: String,
        onStep: suspend (String) -> Unit,
    ): TurnResult? {
        val pending = frame ?: return null
        val alone = groundSystemCommand(OsCommand(trimmed), os, trimmed)
        if (alone is CommandGrounding.Ready) {
            frame = null
            onStep("识别为系统命令")
            return applyGrounding(alone, OsCommand(trimmed), trimmed, TurnSource.Catalog)
        }
        if (alone is CommandGrounding.Clarify && alone.action != pending.action) {
            frame = null
            onStep("识别为系统命令")
            return applyGrounding(alone, OsCommand(trimmed), trimmed, TurnSource.Catalog)
        }
        if (alone == null && !looksLikeSlotFill(trimmed) && !acceptsFreeText(pending.action)) {
            frame = null
            return null
        }
        onStep("补全刚才的命令")
        val mergedText = pending.accumulated + "\n" + trimmed
        val merged = groundSystemCommand(pending.command, os, mergedText) ?: run {
            frame = null
            return null
        }
        return applyGrounding(merged, pending.command, mergedText, TurnSource.Catalog)
    }

    private suspend fun startTurn(
        trimmed: String,
        onStep: suspend (String) -> Unit,
    ): TurnResult {
        onStep("对照系统命令")
        val direct = groundSystemCommand(OsCommand(trimmed), os, trimmed)
        if (direct != null) {
            onStep("识别为系统命令")
            return applyGrounding(direct, OsCommand(trimmed), trimmed, TurnSource.Catalog)
        }
        val model = active ?: return TurnResult.Unavailable
        onStep("交给本地模型")
        return when (val local = model.interpret(commandInstruction(trimmed, os))) {
            is LocalInterpret.CommandReady -> {
                onStep("整理模型给出的命令")
                val grounded = groundSystemCommand(local.command, os, trimmed)
                if (grounded != null) {
                    applyGrounding(grounded, local.command, trimmed, TurnSource.Local(model.tier))
                } else {
                    propose(local.command, TurnSource.Local(model.tier), trimmed)
                }
            }
            LocalInterpret.NeedsReasoning -> {
                if (!cloud.available()) return TurnResult.Failed("没有在线推理")
                onStep("转云端推理")
                completeWithCloud(trimmed)
            }
            is LocalInterpret.Unparseable -> {
                onStep("读取模型回复")
                speak(local.raw)
            }
        }
    }

    private fun speak(raw: String): TurnResult {
        val text = raw.trim()
        if (text.isEmpty()) return TurnResult.Failed("本地模型没有返回内容")
        return TurnResult.Reply(text)
    }

    private suspend fun completeWithCloud(utterance: String): TurnResult {
        return when (val answer = cloud.complete(utterance, os)) {
            null -> TurnResult.Failed("云端没有返回可执行命令")
            is CloudAnswer.Reply -> TurnResult.Reply(answer.text)
            is CloudAnswer.Command -> {
                if (answer.command.command.isBlank()) {
                    TurnResult.Failed("云端没有返回可执行命令")
                } else {
                    val grounded = groundSystemCommand(answer.command, os, utterance)
                    if (grounded != null) {
                        applyGrounding(grounded, answer.command, utterance, TurnSource.Cloud)
                    } else {
                        propose(answer.command, TurnSource.Cloud, utterance)
                    }
                }
            }
        }
    }

    private fun applyGrounding(
        grounding: CommandGrounding,
        seed: OsCommand,
        accumulated: String,
        source: TurnSource,
    ): TurnResult = when (grounding) {
        is CommandGrounding.Ready -> {
            frame = null
            if (!canExecute(grounding.command)) {
                TurnResult.Failed("当前系统无法执行", grounding.command)
            } else {
                TurnResult.Proposed(grounding.command, source)
            }
        }
        is CommandGrounding.Clarify -> {
            frame = ActiveFrame(grounding.action, seed, accumulated)
            TurnResult.Clarify(grounding.known, grounding.question)
        }
    }

    private fun propose(command: OsCommand, source: TurnSource, utterance: String): TurnResult {
        frame = null
        val resolved = resolveSystemCommand(command, os, utterance)
        if (resolved != null) {
            if (!canExecute(resolved)) return TurnResult.Failed("当前系统无法执行", resolved)
            return TurnResult.Proposed(resolved, source)
        }
        if (!canExecute(command)) return TurnResult.Reply(spokenFromCommand(command))
        return TurnResult.Proposed(command, source)
    }
}

private data class ActiveFrame(
    val action: SystemAction,
    val command: OsCommand,
    val accumulated: String,
)

internal fun spokenFromCommand(command: OsCommand): String {
    val details = command.parameters.map { (key, value) ->
        val shown = when (value) {
            is CommandParameter.Text -> value.value
            is CommandParameter.Number -> value.value.toString()
            is CommandParameter.Bool -> value.value.toString()
        }
        "$key: $shown"
    }
    return (listOf(command.command.trim()) + details)
        .filter { it.isNotBlank() }
        .joinToString("\n")
}
