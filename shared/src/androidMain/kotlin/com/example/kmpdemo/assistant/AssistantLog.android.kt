package com.example.kmpdemo.assistant

import android.util.Log

internal actual fun logAssistantReply(source: String, text: String) {
    val body = text.ifEmpty { "<empty>" }
    val chunkSize = 3000
    val parts = (body.length + chunkSize - 1) / chunkSize
    var start = 0
    var part = 1
    while (start < body.length) {
        val end = minOf(start + chunkSize, body.length)
        val header = if (parts == 1) source else "$source ($part/$parts)"
        Log.i("AssistantModel", "$header\n${body.substring(start, end)}")
        start = end
        part += 1
    }
}
