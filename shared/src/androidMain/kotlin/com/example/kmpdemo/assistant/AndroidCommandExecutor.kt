package com.example.kmpdemo.assistant

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

data class AndroidIntentSpec(
    val action: String,
    val type: String?,
    val strings: Map<String, String>,
    val ints: Map<String, Int>,
    val bools: Map<String, Boolean>,
    val categories: List<String> = emptyList(),
    val data: String? = null,
    val longs: Map<String, Long> = emptyMap(),
)

fun OsCommand.toIntentSpec(): AndroidIntentSpec? {
    val action = command.trim()
    if (action.isEmpty()) return null
    val strings = linkedMapOf<String, String>()
    val ints = linkedMapOf<String, Int>()
    val bools = linkedMapOf<String, Boolean>()
    val longs = linkedMapOf<String, Long>()
    val categories = mutableListOf<String>()
    var data: String? = null
    var mime: String? = null
    parameters.forEach { (key, value) ->
        if (key == "label") return@forEach
        if (key == "mime" && value is CommandParameter.Text) {
            mime = value.value
            return@forEach
        }
        if (key == "data" && value is CommandParameter.Text) {
            data = value.value
            return@forEach
        }
        if (key == "category" && value is CommandParameter.Text) {
            categories += value.value
            return@forEach
        }
        when (value) {
            is CommandParameter.Text -> strings[key] = value.value
            is CommandParameter.Bool -> bools[key] = value.value
            is CommandParameter.Number -> {
                val whole = value.value.toLong()
                if (whole.toDouble() != value.value) {
                    strings[key] = value.value.toString()
                } else if (whole in Int.MIN_VALUE..Int.MAX_VALUE) {
                    ints[key] = whole.toInt()
                } else {
                    longs[key] = whole
                }
            }
        }
    }
    val type = mime ?: if (action == Intent.ACTION_SEND) "text/plain" else null
    return AndroidIntentSpec(action, type, strings, ints, bools, categories, data, longs)
}

fun androidCommandIsResolvable(context: Context, command: OsCommand): Boolean {
    val spec = command.toIntentSpec() ?: return false
    return intentFor(spec).resolveActivity(context.packageManager) != null
}

fun executeAndroidCommand(context: Context, command: OsCommand): String? {
    val spec = command.toIntentSpec() ?: return "当前系统无法执行"
    if (!androidCommandIsResolvable(context, command)) return "当前系统无法执行"
    val intent = intentFor(spec).apply {
        spec.strings.forEach { (key, value) -> putExtra(key, value) }
        spec.ints.forEach { (key, value) -> putExtra(key, value) }
        spec.longs.forEach { (key, value) -> putExtra(key, value) }
        spec.bools.forEach { (key, value) -> putExtra(key, value) }
    }
    val launch = if (spec.action == Intent.ACTION_SEND) Intent.createChooser(intent, null) else intent
    if (context !is Activity) {
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return try {
        context.startActivity(launch)
        null
    } catch (_: ActivityNotFoundException) {
        "当前系统无法执行"
    } catch (error: RuntimeException) {
        error.message?.takeIf { it.isNotBlank() } ?: "当前系统无法执行"
    }
}

private fun intentFor(spec: AndroidIntentSpec): Intent =
    Intent(spec.action).apply {
        spec.categories.forEach { addCategory(it) }
        when {
            spec.data != null && spec.type != null -> setDataAndType(Uri.parse(spec.data), spec.type)
            spec.data != null -> data = Uri.parse(spec.data)
            spec.type != null -> type = spec.type
        }
    }
