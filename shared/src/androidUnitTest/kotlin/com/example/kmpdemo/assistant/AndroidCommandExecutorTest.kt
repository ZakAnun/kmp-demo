package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AndroidCommandExecutorTest {
    @Test
    fun sendCarriesTextExtra() {
        val spec = OsCommand(
            "android.intent.action.SEND",
            mapOf("android.intent.extra.TEXT" to CommandParameter.Text("你好")),
        ).toIntentSpec()
        assertEquals("android.intent.action.SEND", spec?.action)
        assertEquals("text/plain", spec?.type)
        assertEquals("你好", spec?.strings?.get("android.intent.extra.TEXT"))
    }

    @Test
    fun numberBecomesIntWhenWhole() {
        val spec = OsCommand(
            "android.intent.action.SET_ALARM",
            mapOf("android.intent.extra.alarm.HOUR" to CommandParameter.Number(7.0)),
        ).toIntentSpec()
        assertEquals(7, spec?.ints?.get("android.intent.extra.alarm.HOUR"))
    }

    @Test
    fun calendarCategoryIsNotAnExtra() {
        val spec = OsCommand(
            "android.intent.action.MAIN",
            mapOf("category" to CommandParameter.Text("android.intent.category.APP_CALENDAR")),
        ).toIntentSpec()
        assertEquals(listOf("android.intent.category.APP_CALENDAR"), spec?.categories)
        assertEquals(null, spec?.strings?.get("category"))
    }

    @Test
    fun blankActionIsNull() {
        assertNull(OsCommand("  ").toIntentSpec())
    }
}
