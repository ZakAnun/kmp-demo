package com.example.kmpdemo.assistant

import android.app.Application
import android.content.Context
import com.example.kmpdemo.feed.createAppHttpClient

actual fun createAssistantRouter(): CommandRouter {
    val context = applicationContext()
    return CommandRouter(
        modelsInOrder = listOf(
            MlKitSystemModel(),
            GemmaOnDeviceModel(context),
            FunctionGemmaOnDeviceModel(context),
        ),
        cloud = DeepSeekCommandClient(createAppHttpClient(), CloudAccess::current),
        os = DeviceOs.Android,
        canExecute = ::commandIsExecutable,
    )
}

internal actual fun commandIsExecutable(command: OsCommand): Boolean =
    androidCommandIsResolvable(applicationContext(), command)

internal actual fun executeConfirmedCommand(command: OsCommand): String? =
    executeAndroidCommand(applicationContext(), command)

private fun applicationContext(): Context {
    val clazz = Class.forName("android.app.ActivityThread")
    val app = clazz.getMethod("currentApplication").invoke(null) as Application
    return app.applicationContext
}
