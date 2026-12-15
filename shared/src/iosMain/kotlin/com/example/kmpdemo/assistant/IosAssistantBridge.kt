package com.example.kmpdemo.assistant

interface IosAssistantEngine {
    fun prepare(fileName: String): Boolean
    fun prepareCpu(fileName: String): Boolean
    fun liveBackend(): String
    fun complete(utterance: String): String
    fun systemAvailable(): Boolean
    fun systemComplete(utterance: String): String
    fun execute(command: String, text: String): String
    fun bundledFileBytes(fileName: String): Long
    fun releasePrepared()
}

private const val LIVE_BACKEND_GPU = "gpu"

private var engine: IosAssistantEngine? = null

fun installIosAssistantEngine(value: IosAssistantEngine) {
    engine = value
}

fun installIosAssistantEngineIfEmpty(value: IosAssistantEngine) {
    if (engine == null) {
        engine = value
    }
}

fun clearIosAssistantEngine() {
    engine = null
}

internal fun executeInstalledIosCommand(command: String, text: String): String {
    val current = engine ?: return "当前系统无法执行"
    return current.execute(command, text)
}

class IosBundledModel(
    override val tier: ModelTier,
    private val fileName: String,
    private val parse: (String) -> LocalInterpret,
) : OnDeviceModel {
    override suspend fun prepare(): Boolean {
        val current = engine ?: return false
        val spec = when (fileName) {
            BUNDLED_GEMMA_1B.fileName -> BUNDLED_GEMMA_1B
            BUNDLED_FUNCTION_GEMMA.fileName -> BUNDLED_FUNCTION_GEMMA
            else -> return false
        }
        if (!modelFileAccepted(spec, current.bundledFileBytes(fileName))) return false
        if (!current.prepare(fileName)) return false
        if (interpret(PROBE_UTTERANCE) is LocalInterpret.CommandReady) return true
        if (current.liveBackend() == LIVE_BACKEND_GPU) {
            current.releasePrepared()
            if (!current.prepareCpu(fileName)) return false
            if (interpret(PROBE_UTTERANCE) is LocalInterpret.CommandReady) return true
        }
        current.releasePrepared()
        return false
    }

    override suspend fun interpret(utterance: String): LocalInterpret {
        val current = engine ?: return LocalInterpret.Unparseable("")
        return parse(current.complete(utterance))
    }
}

class IosSystemModel : OnDeviceModel {
    override val tier = ModelTier.System
    override suspend fun prepare(): Boolean {
        val current = engine ?: return false
        if (!current.systemAvailable()) return false
        return interpret(PROBE_UTTERANCE) is LocalInterpret.CommandReady
    }
    override suspend fun interpret(utterance: String): LocalInterpret {
        val current = engine ?: return LocalInterpret.Unparseable("")
        return parseGemmaCommand(current.systemComplete(utterance))
    }
}

class IosGemmaModel : OnDeviceModel by IosBundledModel(
    ModelTier.Gemma1B,
    BUNDLED_GEMMA_1B.fileName,
    ::parseGemmaCommand,
)

class IosFunctionGemmaModel : OnDeviceModel by IosBundledModel(
    ModelTier.FunctionGemma,
    BUNDLED_FUNCTION_GEMMA.fileName,
    ::parseFunctionCall,
)
