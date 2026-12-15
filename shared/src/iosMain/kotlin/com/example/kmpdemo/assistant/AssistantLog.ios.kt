package com.example.kmpdemo.assistant

internal actual fun logAssistantReply(source: String, text: String) {
    // Kotlin/Native 的 NSLog 不会把字符串桥成 NSString。
    // 之前用 NSLog("%@", kotlinString) 会在格式化时把字符串字节当成对象指针，直接 SIGSEGV。
    // 模型原文改由 Swift 的 AssistantEngine 记录。
    val shown = text.ifEmpty { "<empty>" }
    println("AssistantModel $source\n$shown")
}
