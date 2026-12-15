package com.example.kmpdemo.assistant

import kotlin.coroutines.cancellation.CancellationException

enum class DeviceOs { Android, Ios }

interface OnDeviceModel {
    val tier: ModelTier
    suspend fun prepare(): Boolean
    suspend fun interpret(utterance: String): LocalInterpret
}

interface CloudReasoner {
    suspend fun complete(utterance: String, os: DeviceOs): OsCommand?
}

class CommandRouter(
    private val modelsInOrder: List<OnDeviceModel>,
    private val cloud: CloudReasoner,
    private val os: DeviceOs,
) {
    private var active: OnDeviceModel? = null

    suspend fun prepare(): PrepareResult {
        active = null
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

    suspend fun interpret(utterance: String): TurnResult {
        val model = active ?: return TurnResult.Unavailable
        return when (val local = model.interpret(utterance)) {
            is LocalInterpret.CommandReady ->
                TurnResult.Proposed(local.command, TurnSource.Local(model.tier))
            LocalInterpret.NeedsReasoning, is LocalInterpret.Unparseable -> completeWithCloud(utterance)
        }
    }

    private suspend fun completeWithCloud(utterance: String): TurnResult {
        val command = cloud.complete(utterance, os)
            ?: return TurnResult.Failed("云端没有返回可执行命令")
        if (command.command.isBlank()) return TurnResult.Failed("云端没有返回可执行命令")
        return TurnResult.Proposed(command, TurnSource.Cloud)
    }
}
