package com.example.kmpdemo.assistant

import platform.Foundation.NSCalendar
import platform.Foundation.NSDateComponents

internal actual fun localEpochMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
    val components = NSDateComponents()
    components.year = year.toLong()
    components.month = month.toLong()
    components.day = day.toLong()
    components.hour = hour.toLong()
    components.minute = minute.toLong()
    components.second = 0
    val date = NSCalendar.currentCalendar.dateFromComponents(components) ?: return 0L
    return ((date.timeIntervalSinceReferenceDate + 978_307_200.0) * 1000.0).toLong()
}
