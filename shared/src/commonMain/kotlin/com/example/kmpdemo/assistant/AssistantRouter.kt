package com.example.kmpdemo.assistant

expect fun createAssistantRouter(): CommandRouter

internal expect fun executeConfirmedCommand(command: OsCommand): String?

internal expect fun commandIsExecutable(command: OsCommand): Boolean
