package com.example.kmpdemo.assistant

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

data class AndroidIntentSpec(
    val action: String,
    val type: String?,
    val strings: Map<String, String>,
    val ints: Map<String, Int>,
    val bools: Map<String, Boolean>,
)

fun OsCommand.toIntentSpec(): AndroidIntentSpec? {
    val action = command.trim()
    if (action.isEmpty()) return null
    val strings = linkedMapOf<String, String>()
    val ints = linkedMapOf<String, Int>()
    val bools = linkedMapOf<String, Boolean>()
    parameters.forEach { (key, value) ->
        when (value) {
            is CommandParameter.Text -> strings[key] = value.value
            is CommandParameter.Bool -> bools[key] = value.value
            is CommandParameter.Number -> {
                val whole = value.value.toInt()
                if (whole.toDouble() == value.value) ints[key] = whole else strings[key] = value.value.toString()
            }
        }
    }
    val type = if (action == Intent.ACTION_SEND) "text/plain" else null
    return AndroidIntentSpec(action, type, strings, ints, bools)
}

fun executeAndroidCommand(context: Context, command: OsCommand): String? {
    val spec = command.toIntentSpec() ?: return "当前系统无法执行"
    val intent = Intent(spec.action).apply {
        spec.type?.let { type = it }
        spec.strings.forEach { (key, value) -> putExtra(key, value) }
        spec.ints.forEach { (key, value) -> putExtra(key, value) }
        spec.bools.forEach { (key, value) -> putExtra(key, value) }
    }
    val resolved = intent.resolveActivity(context.packageManager) != null
    if (!resolved) return "当前系统无法执行"
    if (context !is Activity) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return try {
        context.startActivity(intent)
        null
    } catch (_: ActivityNotFoundException) {
        "当前系统无法执行"
    }
}
