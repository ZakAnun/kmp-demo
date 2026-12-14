package com.example.kmpdemo.assistant

data class ModelFileSpec(
    val fileName: String,
    val minBytes: Long,
    val maxBytes: Long,
)

val BUNDLED_GEMMA_1B = ModelFileSpec(
    fileName = "gemma3-1b-it-int4.litertlm",
    minBytes = 560_000_000,
    maxBytes = 620_000_000,
)

val BUNDLED_FUNCTION_GEMMA = ModelFileSpec(
    fileName = "mobile-actions_q8_ekv1024.litertlm",
    minBytes = 250_000_000,
    maxBytes = 340_000_000,
)

fun modelFileAccepted(spec: ModelFileSpec, sizeBytes: Long): Boolean =
    sizeBytes in spec.minBytes..spec.maxBytes

const val PROBE_UTTERANCE = "把内容测试分享出去"
