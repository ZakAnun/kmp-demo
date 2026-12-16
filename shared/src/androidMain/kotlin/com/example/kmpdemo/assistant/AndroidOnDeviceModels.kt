package com.example.kmpdemo.assistant

import android.content.Context
import android.os.Build
import kotlin.coroutines.cancellation.CancellationException
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import java.io.File
import java.io.IOException

fun unpackBundledModel(context: Context, spec: ModelFileSpec): File? {
    val out = File(context.filesDir, spec.fileName)
    if (!modelFileAccepted(spec, out.length())) {
        try {
            context.assets.open(spec.fileName).use { input ->
                out.outputStream().use { output -> input.copyTo(output) }
            }
        } catch (_: IOException) {
            out.delete()
            return null
        }
    }
    return out.takeIf { modelFileAccepted(spec, it.length()) }
}

internal class LiteRtModel(
    override val tier: ModelTier,
    private val context: Context,
    private val spec: ModelFileSpec,
    private val parse: (String) -> LocalInterpret,
) : OnDeviceModel {
    private var engine: Engine? = null

    override suspend fun prepare(): Boolean {
        val file = unpackBundledModel(context, spec) ?: return false
        if (tryBackend(file) { Backend.GPU() }) return true
        return tryBackend(file) { Backend.CPU() }
    }

    private suspend fun tryBackend(file: File, backend: () -> Backend): Boolean {
        var created: Engine? = null
        return try {
            val engineForBackend = Engine(
                EngineConfig(
                    modelPath = file.absolutePath,
                    backend = backend(),
                    cacheDir = context.cacheDir.absolutePath,
                ),
            )
            created = engineForBackend
            engineForBackend.initialize()
            engine = engineForBackend
            val ready = generate(PROBE_UTTERANCE).isNotBlank()
            if (!ready) release(engineForBackend)
            ready
        } catch (error: CancellationException) {
            created?.let { release(it) }
            throw error
        } catch (_: Throwable) {
            created?.let { release(it) }
            false
        }
    }

    private fun release(created: Engine) {
        if (engine === created) engine = null
        runCatching { created.close() }
    }

    override suspend fun interpret(utterance: String): LocalInterpret {
        val raw = try {
            generate(utterance)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            logAssistantReply(tier.name, error.message.orEmpty())
            return LocalInterpret.Unparseable(error.message.orEmpty())
        }
        logAssistantReply(tier.name, raw)
        return parse(raw)
    }

    private suspend fun generate(utterance: String): String {
        val current = engine ?: return ""
        return current.createConversation().use { conversation ->
            conversation.sendMessage(utterance).toString()
        }
    }
}

class GemmaOnDeviceModel(context: Context) : OnDeviceModel by LiteRtModel(
    ModelTier.Gemma1B,
    context,
    BUNDLED_GEMMA_1B,
    ::parseGemmaCommand,
)

class FunctionGemmaOnDeviceModel(context: Context) : OnDeviceModel by LiteRtModel(
    ModelTier.FunctionGemma,
    context,
    BUNDLED_FUNCTION_GEMMA,
    ::parseGemmaCommand,
)

class MlKitSystemModel : OnDeviceModel {
    override val tier = ModelTier.System
    private var client: com.google.mlkit.genai.prompt.GenerativeModel? = null

    override suspend fun prepare(): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val model = Generation.getClient()
        val status = model.checkStatus()
        if (status != FeatureStatus.AVAILABLE) return false
        client = model
        val text = try {
            model.generateContent(PROBE_UTTERANCE).candidates.first().text
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            client = null
            return false
        }
        if (text.isBlank()) {
            client = null
            return false
        }
        return true
    }

    override suspend fun interpret(utterance: String): LocalInterpret {
        val model = client ?: return LocalInterpret.Unparseable("")
        val text = try {
            model.generateContent(utterance).candidates.first().text
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logAssistantReply(tier.name, error.message.orEmpty())
            return LocalInterpret.Unparseable("")
        }
        logAssistantReply(tier.name, text)
        return parseGemmaCommand(text)
    }
}
