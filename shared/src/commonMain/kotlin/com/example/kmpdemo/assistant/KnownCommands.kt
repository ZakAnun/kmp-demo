package com.example.kmpdemo.assistant

internal enum class SystemAction {
    OpenCalendar,
    CreateAppointment,
    OpenUrl,
    WebSearch,
    OpenBrowser,
    Share,
    Dial,
    SendSms,
    SendEmail,
    SetAlarm,
    ShowAlarms,
    SetTimer,
    TakePhoto,
    OpenPhotos,
    OpenMaps,
    OpenSettings,
}

private data class Cue(
    val action: SystemAction,
    val verbs: List<String>,
    val objects: List<String>,
)

private val aliases = listOf(
    SystemAction.CreateAppointment to listOf(
        "make an appointment", "make appointment", "book an appointment", "book appointment",
        "schedule an appointment", "schedule appointment", "预约", "约时间", "安排日程",
    ),
    SystemAction.OpenCalendar to listOf("open_calendar", "open calendar", "open the calendar", "launch calendar", "打开日历", "开启日历", "打开日历应用"),
    SystemAction.OpenUrl to listOf("open_url", "open url", "打开网页"),
    SystemAction.WebSearch to listOf("web_search", "search the web", "浏览器搜索", "打开浏览器搜索", "用浏览器搜索"),
    SystemAction.OpenBrowser to listOf("open_browser", "open browser", "open the browser", "打开浏览器", "启动浏览器"),
    SystemAction.Share to listOf("share", "分享"),
    SystemAction.Dial to listOf("dial", "打电话", "拨号", "拨打电话"),
    SystemAction.SendSms to listOf("send_sms", "发短信", "发送短信"),
    SystemAction.SendEmail to listOf("send_email", "发邮件", "发送邮件"),
    SystemAction.SetAlarm to listOf("set_alarm", "设闹钟", "定闹钟", "设置闹钟"),
    SystemAction.ShowAlarms to listOf("show_alarms", "查看闹钟", "打开闹钟"),
    SystemAction.SetTimer to listOf("set_timer", "设倒计时", "开始倒计时"),
    SystemAction.TakePhoto to listOf("take_photo", "拍照", "照相", "open camera", "打开相机"),
    SystemAction.OpenPhotos to listOf("open_photos", "打开相册", "open photos", "打开图库"),
    SystemAction.OpenMaps to listOf("open_maps", "打开地图", "open maps"),
    SystemAction.OpenSettings to listOf("open_settings", "打开设置", "open settings"),
)

private val cues = listOf(
    Cue(SystemAction.SetAlarm, listOf("编辑", "修改", "edit"), listOf("alarm", "闹钟")),
    Cue(SystemAction.CreateAppointment, listOf("编辑", "修改", "edit", "新建", "创建"), listOf("appointment", "meeting", "日程", "约会", "预约", "日历", "calendar")),
    Cue(SystemAction.SendSms, listOf("编辑", "修改", "查看", "打开"), listOf("短信", "sms")),
    Cue(SystemAction.SendEmail, listOf("编辑", "修改", "查看", "打开"), listOf("邮件", "email", "mail")),
    Cue(SystemAction.SetAlarm, listOf("set", "create", "设", "定"), listOf("alarm", "闹钟")),
    Cue(SystemAction.ShowAlarms, listOf("show", "view", "open", "查看", "打开"), listOf("alarm", "alarms", "闹钟")),
    Cue(SystemAction.SetTimer, listOf("set", "start", "设", "开始", "定"), listOf("timer", "倒计时", "计时")),
    Cue(SystemAction.SendEmail, listOf("email", "mail", "send", "发", "写"), listOf("email", "mail", "邮件")),
    Cue(SystemAction.SendSms, listOf("sms", "text", "send", "发"), listOf("短信", "sms")),
    Cue(SystemAction.Dial, listOf("dial", "call", "打电话", "拨打", "拨号", "呼叫"), emptyList()),
    Cue(SystemAction.Share, listOf("share", "分享"), emptyList()),
    Cue(SystemAction.TakePhoto, listOf("take", "拍", "open", "打开"), listOf("photo", "picture", "camera", "拍照", "照相", "相机")),
    Cue(SystemAction.OpenPhotos, listOf("open", "view", "show", "打开", "查看"), listOf("photos", "gallery", "album", "相册", "图库")),
    Cue(SystemAction.OpenMaps, listOf("open", "show", "打开", "查看", "导航"), listOf("map", "maps", "地图")),
    Cue(
        SystemAction.WebSearch,
        listOf("搜索", "搜", "search", "google"),
        listOf("浏览器", "browser", "web", "网上", "website", "网站", "百度", "baidu", "必应", "bing", "搜狗", "sogou", "duckduckgo", "雅虎", "yahoo", "yandex", "神马"),
    ),
    Cue(SystemAction.OpenBrowser, listOf("打开", "启动", "open", "launch"), listOf("浏览器", "browser")),
    Cue(SystemAction.OpenSettings, listOf("open", "打开"), listOf("settings", "设置")),
    Cue(SystemAction.CreateAppointment, listOf("make", "book", "schedule", "预约", "安排", "约"), listOf("appointment", "meeting", "日程", "约会", "预约")),
    Cue(SystemAction.OpenCalendar, listOf("open", "launch", "start", "show", "打开", "开启", "查看"), listOf("calendar", "日历")),
)

internal sealed interface CommandGrounding {
    val action: SystemAction

    data class Ready(
        override val action: SystemAction,
        val command: OsCommand,
    ) : CommandGrounding

    data class Clarify(
        override val action: SystemAction,
        val known: String,
        val question: String,
    ) : CommandGrounding
}

internal fun resolveSystemCommand(
    command: OsCommand,
    os: DeviceOs,
    utterance: String = command.command,
): OsCommand? = (groundSystemCommand(command, os, utterance) as? CommandGrounding.Ready)?.command

internal fun groundSystemCommand(
    command: OsCommand,
    os: DeviceOs,
    utterance: String = command.command,
): CommandGrounding? {
    val fromCommand = recognize(command.command)
    val fromUtterance = recognize(utterance)
    val action = when {
        fromUtterance == SystemAction.OpenMaps -> fromUtterance
        fromUtterance == SystemAction.WebSearch -> SystemAction.WebSearch
        else -> fromCommand ?: fromUtterance
    } ?: return null
    val spoken = utterance.trim()
    val text = listOf(utterance, command.command)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .joinToString("\n")
    missingSlot(action, text, command.parameters, spoken)?.let { gap ->
        return CommandGrounding.Clarify(action, gap.known, gap.question)
    }
    val built = build(action, command, os, text, spoken) ?: return null
    return CommandGrounding.Ready(action, built)
}

internal fun acceptsFreeText(action: SystemAction): Boolean = action == SystemAction.WebSearch

internal fun looksLikeSlotFill(text: String): Boolean {
    val key = text.trim()
    if (key.isEmpty()) return false
    if (Regex("""(\d{4})[.\-/](\d{1,2})[.\-/](\d{1,2})""").containsMatchIn(key)) return true
    if (Regex("""(\d{1,2})\s*[:：]\s*(\d{1,2})""").containsMatchIn(key)) return true
    if (Regex("""\d{1,2}\s*点""").containsMatchIn(key)) return true
    if (phoneOf(key) != null || emailOf(key) != null || urlOf(key) != null) return true
    if (Regex("""\d+\s*(秒|分钟|seconds|second|sec)""").containsMatchIn(key)) return true
    val digits = key.count { it.isDigit() }
    val fillers = key.count { it.isWhitespace() || it == '+' || it == '-' }
    return digits >= 3 && digits + fillers == key.length
}

internal fun commandSummary(command: OsCommand): String {
    val title = displayLabel(command)
    if (!title.isNullOrBlank()) return title
    return spokenFromCommand(command)
}

internal fun commandLabel(command: OsCommand): String =
    displayLabel(command) ?: command.command

private fun displayLabel(command: OsCommand): String? =
    (command.parameters["label"] as? CommandParameter.Text)?.value
        ?: (command.parameters["title"] as? CommandParameter.Text)?.value

private fun recognize(raw: String): SystemAction? {
    val key = raw.trim().trimEnd('.', '。', '!', '！', '?', '？').lowercase()
    if (key.isEmpty() || isNegated(key)) return null
    aliases.firstOrNull { (_, names) -> key in names }?.let { return it.first }
    if (looksLikeMaps(key)) return SystemAction.OpenMaps
    if (looksLikeWebSearch(key)) return SystemAction.WebSearch
    if (isQuestion(key)) return null
    if (looksLikeCommand(key)) {
        aliases
            .flatMap { (action, names) -> names.map { action to it } }
            .filter { (_, name) -> name.length >= 8 && key.contains(name) }
            .maxByOrNull { it.second.length }
            ?.let { return it.first }
        cues.firstOrNull { matches(key, it) }?.let { return it.action }
    }
    if (urlOf(key) != null && (key.startsWith("http://") || key.startsWith("https://") || looksLikeCommand(key))) {
        return SystemAction.OpenUrl
    }
    return null
}

private fun build(
    action: SystemAction,
    source: OsCommand,
    os: DeviceOs,
    utterance: String,
    spoken: String = utterance,
): OsCommand? {
    val text = utterance
    val params = source.parameters
    return when (action) {
        SystemAction.CreateAppointment -> createAppointment(text, params, os, spoken)
        SystemAction.OpenCalendar -> {
            val explicit = explicitDestination(spoken)
            if (explicit == Destination.View || dateTimeOf(text, params) == null) {
                openCalendarHome(os)
            } else {
                createAppointment(text, params, os, spoken)
            }
        }
        SystemAction.OpenUrl -> {
            val url = textParam(params, listOf("url", "link")) ?: urlOf(text) ?: return null
            platform(os, title = "打开 $url", androidAction = "android.intent.action.VIEW", data = url, ios = url)
        }
        SystemAction.WebSearch -> {
            val query = searchQuery(text, params) ?: return null
            val site = searchEngineOf(text, params) ?: defaultSearchSite
            val url = site.urlFor(os, urlEncode(query))
            platform(
                os,
                title = "${site.label}搜索 $query",
                androidAction = "android.intent.action.VIEW",
                data = url,
                ios = url,
            )
        }
        SystemAction.OpenBrowser -> platform(
            os,
            title = "打开浏览器",
            androidAction = "android.intent.action.MAIN",
            category = "android.intent.category.APP_BROWSER",
            ios = "https://www.google.com",
        )
        SystemAction.Share -> {
            val body = textParam(params, listOf("text", "body", "message", "content")) ?: remainder(text, listOf("help me", "please", "分享", "share"))
            val title = if (body.isBlank()) "分享" else "分享 $body"
            if (os == DeviceOs.Android) {
                titled("android.intent.action.SEND", title, textExtra("android.intent.extra.TEXT", body))
            } else {
                titled("share", title, textExtra("text", body))
            }
        }
        SystemAction.Dial -> {
            val number = textParam(params, listOf("number", "phone", "tel")) ?: phoneOf(text)
            val title = if (number.isNullOrBlank()) "拨打电话" else "拨打 $number"
            val data = number?.let { "tel:$it" }
            if (os == DeviceOs.Android) {
                titled("android.intent.action.DIAL", title, data?.let { mapOf("data" to CommandParameter.Text(it)) }.orEmpty())
            } else {
                titled(data ?: "tel:", title)
            }
        }
        SystemAction.SendSms -> {
            if (destinationOf(SystemAction.SendSms, spoken) == Destination.View) {
                return platform(
                    os,
                    title = "查看短信",
                    androidAction = "android.intent.action.MAIN",
                    category = "android.intent.category.APP_MESSAGING",
                    ios = "sms:",
                )
            }
            val number = textParam(params, listOf("number", "phone", "tel")) ?: phoneOf(text)
            val written = textParam(params, listOf("text", "body", "message"))
                ?: fieldOf(text, emptyMap(), emptyList(), listOf("内容", "content"))
                ?: remainder(text, listOf("发短信给", "发送短信", "发短信", "send sms", "sms", "编辑短信", "修改短信"))
            val body = kmRecord("短信", withoutToken(written, number))
            val title = if (number.isNullOrBlank()) "发送短信" else "发短信给 $number"
            if (os == DeviceOs.Android) {
                val data = "smsto:${number.orEmpty()}"
                titled(
                    "android.intent.action.SENDTO",
                    title,
                    mapOf("data" to CommandParameter.Text(data)) + textExtra("sms_body", body),
                )
            } else {
                val url = buildString {
                    append("sms:")
                    append(number.orEmpty())
                    if (body.isNotBlank()) append("&body=").append(urlEncode(body))
                }
                titled(url, title)
            }
        }
        SystemAction.SendEmail -> {
            if (destinationOf(SystemAction.SendEmail, spoken) == Destination.View) {
                return platform(
                    os,
                    title = "查看邮件",
                    androidAction = "android.intent.action.MAIN",
                    category = "android.intent.category.APP_EMAIL",
                    ios = "message://",
                )
            }
            val address = textParam(params, listOf("address", "email", "to")) ?: emailOf(text)
            val subject = kmRecord("邮件", textParam(params, listOf("subject")) ?: fieldOf(text, emptyMap(), emptyList(), listOf("标题", "title", "subject")))
            val body = kmRecord("内容", textParam(params, listOf("text", "body", "message")) ?: fieldOf(text, emptyMap(), emptyList(), listOf("内容", "content", "description")))
            val title = if (address.isNullOrBlank()) "发送邮件" else "发邮件给 $address"
            if (os == DeviceOs.Android) {
                titled(
                    "android.intent.action.SENDTO",
                    title,
                    mapOf("data" to CommandParameter.Text("mailto:${address.orEmpty()}")) +
                        textExtra("android.intent.extra.SUBJECT", subject) +
                        textExtra("android.intent.extra.TEXT", body),
                )
            } else {
                val url = buildString {
                    append("mailto:")
                    append(address.orEmpty())
                    val query = listOfNotNull(
                        subject?.let { "subject=${urlEncode(it)}" },
                        body?.let { "body=${urlEncode(it)}" },
                    )
                    if (query.isNotEmpty()) append("?").append(query.joinToString("&"))
                }
                titled(url, title)
            }
        }
        SystemAction.SetAlarm -> {
            if (destinationOf(SystemAction.SetAlarm, spoken) == Destination.View) {
                return showAlarms(os)
            }
            val clock = clockOf(text, params)
            val message = kmRecord("闹钟", textParam(params, listOf("message", "text")) ?: fieldOf(text, emptyMap(), emptyList(), listOf("内容", "标题", "title", "message")))
            val title = clock?.let { (hour, minute) -> "闹钟 $hour:${minute.toString().padStart(2, '0')}" } ?: "设闹钟"
            if (os == DeviceOs.Ios) return titled("set_alarm", title)
            val extras = linkedMapOf<String, CommandParameter>()
            clock?.let { (hour, minute) ->
                extras["android.intent.extra.alarm.HOUR"] = CommandParameter.Number(hour.toDouble())
                extras["android.intent.extra.alarm.MINUTES"] = CommandParameter.Number(minute.toDouble())
            }
            extras["android.intent.extra.alarm.MESSAGE"] = CommandParameter.Text(message)
            titled("android.intent.action.SET_ALARM", title, extras)
        }
        SystemAction.ShowAlarms -> {
            val destination = destinationOf(SystemAction.ShowAlarms, spoken)
            if (destination == Destination.Create || destination == Destination.Edit) {
                build(SystemAction.SetAlarm, source, os, text)
            } else {
                showAlarms(os)
            }
        }
        SystemAction.SetTimer -> {
            val seconds = secondsOf(text, params)
            val title = seconds?.let { "倒计时 ${it} 秒" } ?: "倒计时"
            if (os == DeviceOs.Ios) return titled("set_timer", title)
            val extras = seconds?.let { mapOf("android.intent.extra.alarm.LENGTH" to CommandParameter.Number(it.toDouble())) }.orEmpty()
            titled("android.intent.action.SET_TIMER", title, extras)
        }
        SystemAction.TakePhoto -> if (os == DeviceOs.Ios) {
            titled("take_photo", "拍照")
        } else {
            titled("android.media.action.IMAGE_CAPTURE", "拍照")
        }
        SystemAction.OpenPhotos -> platform(
            os,
            title = "打开相册",
            androidAction = "android.intent.action.MAIN",
            category = "android.intent.category.APP_GALLERY",
            ios = "photos-redirect://",
        )
        SystemAction.OpenMaps -> {
            val query = textParam(params, listOf("query", "q")) ?: remainder(
                text,
                listOf("打开地图", "open google maps", "google maps", "open maps", "open map", "谷歌地图", "地图", "导航", "maps", "map"),
            )
            val title = if (query.isBlank()) "打开地图" else "打开地图 $query"
            val encoded = urlEncode(query)
            if (os == DeviceOs.Android) {
                val data = if (query.isBlank()) "geo:0,0" else "geo:0,0?q=$encoded"
                titled("android.intent.action.VIEW", title, mapOf("data" to CommandParameter.Text(data)))
            } else {
                titled(if (query.isBlank()) "maps://" else "maps://?q=$encoded", title)
            }
        }
        SystemAction.OpenSettings -> platform(
            os,
            title = "打开设置",
            androidAction = "android.settings.SETTINGS",
            ios = "App-Prefs:root=General",
        )
    }
}

private enum class Destination { Create, View, Edit }

private fun createAppointment(
    text: String,
    params: Map<String, CommandParameter>,
    os: DeviceOs,
    spoken: String = text,
): OsCommand {
    val destination = destinationOf(SystemAction.CreateAppointment, spoken)
    val whenAt = dateTimeOf(text, params)
    if (destination == Destination.View || whenAt == null) return openCalendarHome(os)
    val title = kmRecord("预约", fieldOf(text, params, listOf("title", "subject"), listOf("标题", "title", "subject")))
    val content = kmRecord("内容", fieldOf(text, params, listOf("description", "content", "body"), listOf("内容", "content", "description")))
    val notes = kmRecord("备注", fieldOf(text, params, listOf("notes", "note"), listOf("备注", "notes", "note")))
    val label = buildString {
        append("预约 ${whenAt.year}-${two(whenAt.month)}-${two(whenAt.day)} ${whenAt.hour}:${two(whenAt.minute)}")
        fieldOf(text, params, listOf("title", "subject"), listOf("标题", "title", "subject"))?.let { append(" · ").append(it) }
    }
    val millis = localEpochMillis(whenAt.year, whenAt.month, whenAt.day, whenAt.hour, whenAt.minute)
    val end = millis + 3_600_000L
    val editing = destination == Destination.Edit
    if (os == DeviceOs.Ios) {
        return titled(calendarLink(if (editing) "edit" else "create", title, content, notes, millis, end), label)
    }
    return titled(
        if (editing) "android.intent.action.EDIT" else "android.intent.action.INSERT",
        label,
        mapOf(
            "data" to CommandParameter.Text("content://com.android.calendar/events"),
            "mime" to CommandParameter.Text(if (editing) "vnd.android.cursor.item/event" else "vnd.android.cursor.dir/event"),
            "beginTime" to CommandParameter.Number(millis.toDouble()),
            "endTime" to CommandParameter.Number(end.toDouble()),
            "title" to CommandParameter.Text(title),
            "description" to CommandParameter.Text(
                listOf(content, notes).filter { it.isNotBlank() }.distinct().joinToString("\n"),
            ),
            "notes" to CommandParameter.Text(notes),
        ),
    )
}

private fun openCalendarHome(os: DeviceOs): OsCommand = platform(
    os,
    title = "打开日历",
    androidAction = "android.intent.action.MAIN",
    category = "android.intent.category.APP_CALENDAR",
    ios = "calshow://",
)

private fun showAlarms(os: DeviceOs): OsCommand = if (os == DeviceOs.Ios) {
    titled("show_alarms", "查看闹钟")
} else {
    titled("android.intent.action.SHOW_ALARMS", "查看闹钟")
}

private fun calendarLink(
    mode: String,
    title: String,
    content: String,
    notes: String,
    start: Long,
    end: Long,
): String = buildString {
    append("kmp-calendar://")
    append(mode)
    append("?title=").append(urlEncode(title))
    append("&content=").append(urlEncode(content))
    append("&notes=").append(urlEncode(notes))
    append("&start=").append(start)
    append("&end=").append(end)
}

private fun explicitDestination(text: String): Destination? {
    val key = text.lowercase()
    val edit = hasAny(key, listOf("编辑", "修改", "edit", "update"))
    val view = hasAny(key, listOf("查看", "打开", "看看", "open", "show", "view", "launch"))
    val create = hasAny(key, listOf("新建", "创建", "添加", "make", "book", "schedule", "create", "设", "定", "发", "写"))
    if (edit) return Destination.Edit
    if (view && !create) return Destination.View
    if (create) return Destination.Create
    return null
}

private fun destinationOf(action: SystemAction, text: String): Destination {
    explicitDestination(text)?.let { return it }
    return when (action) {
        SystemAction.CreateAppointment,
        SystemAction.SetAlarm,
        SystemAction.SetTimer,
        SystemAction.SendSms,
        SystemAction.SendEmail,
        SystemAction.TakePhoto,
        SystemAction.Share,
        SystemAction.Dial,
        -> Destination.Create
        else -> Destination.View
    }
}

private fun hasAny(text: String, tokens: List<String>): Boolean = tokens.any { hasCue(text, it) }

private fun kmRecord(kind: String, provided: String?): String {
    val value = provided?.trim().orEmpty()
    if (value.isNotEmpty()) return value
    return "km做了$kind"
}

private fun fieldOf(
    text: String,
    params: Map<String, CommandParameter>,
    keys: List<String>,
    labels: List<String>,
): String? = textParam(params, keys) ?: labeledValue(text, labels)

private fun labeledValue(text: String, labels: List<String>): String? {
    val lower = text.lowercase()
    val marks = listOf("标题", "title", "subject", "内容", "content", "description", "备注", "notes", "note")
        .mapNotNull { label ->
            val index = lower.indexOf(label.lowercase())
            if (index < 0) null else index to label.length
        }
        .sortedBy { it.first }
    val hit = marks.firstOrNull { (index, _) ->
        labels.any { label -> lower.startsWith(label.lowercase(), index) }
    } ?: return null
    val next = marks.firstOrNull { it.first > hit.first }?.first ?: text.length
    return text.substring(hit.first + hit.second, next)
        .trim()
        .trimStart(':', '：', ' ')
        .trim()
        .trimEnd('，', ',', '。', ' ')
        .takeIf { it.isNotEmpty() }
}

private fun withoutToken(text: String, token: String?): String {
    if (token.isNullOrBlank()) return text.trim()
    return text.replace(token, " ").replace(Regex("\\s+"), " ").trim()
}

private fun two(value: Int): String = value.toString().padStart(2, '0')

private data class CivilDateTime(
    val year: Int,
    val month: Int,
    val day: Int,
    val hour: Int,
    val minute: Int,
)

private data class SlotGap(val known: String, val question: String)

private fun missingSlot(
    action: SystemAction,
    text: String,
    params: Map<String, CommandParameter>,
    spoken: String = text,
): SlotGap? = when (action) {
    SystemAction.CreateAppointment ->
        if (destinationOf(SystemAction.CreateAppointment, spoken) == Destination.View) {
            null
        } else {
            appointmentGap(text, params)
        }
    SystemAction.OpenUrl ->
        if (textParam(params, listOf("url", "link")) == null && urlOf(text) == null) {
            SlotGap("打开网页", "打开哪个网址？")
        } else {
            null
        }
    SystemAction.WebSearch ->
        if (searchQuery(text, params) == null) SlotGap("搜索", "搜索什么？") else null
    SystemAction.Dial ->
        if (textParam(params, listOf("number", "phone", "tel")) == null && phoneOf(text) == null) {
            SlotGap("拨打电话", "拨打哪个号码？")
        } else {
            null
        }
    SystemAction.SendSms ->
        if (destinationOf(SystemAction.SendSms, spoken) == Destination.View) {
            null
        } else if (textParam(params, listOf("number", "phone", "tel")) == null && phoneOf(text) == null) {
            SlotGap("发送短信", "发给哪个号码？")
        } else {
            null
        }
    SystemAction.SendEmail ->
        if (destinationOf(SystemAction.SendEmail, spoken) == Destination.View) {
            null
        } else if (textParam(params, listOf("address", "email", "to")) == null && emailOf(text) == null) {
            SlotGap("发送邮件", "发给哪个邮箱？")
        } else {
            null
        }
    SystemAction.SetAlarm ->
        if (destinationOf(SystemAction.SetAlarm, spoken) == Destination.View) {
            null
        } else if (clockOf(text, params) == null) {
            SlotGap("设闹钟", "闹钟设在几点？例如 7:30")
        } else {
            null
        }
    SystemAction.SetTimer ->
        if (secondsOf(text, params) == null) SlotGap("倒计时", "倒计时多久？例如 30 秒") else null
    else -> null
}

private fun appointmentGap(text: String, params: Map<String, CommandParameter>): SlotGap? {
    if (dateTimeOf(text, params) != null) return null
    val date = dateLabel(text, params)
    val clock = clockOf(text, params)
    val known = when {
        date != null -> "预约 $date"
        clock != null -> "预约 ${clock.first}:${two(clock.second)}"
        else -> "预约"
    }
    val question = when {
        date != null -> "几点？例如 16:00"
        clock != null -> "哪一天？例如 2026.12.15"
        else -> "要预约哪一天、几点？例如 2026.12.15 16:00"
    }
    return SlotGap(known, question)
}

private fun dateTimeOf(text: String, params: Map<String, CommandParameter>): CivilDateTime? {
    val date = Regex("""(\d{4})[.\-/](\d{1,2})[.\-/](\d{1,2})""").find(text)
    val time = Regex("""(\d{1,2})\s*[:：]\s*(\d{2})""").find(text)
    val year = numberParam(params, listOf("year")) ?: date?.groupValues?.get(1)?.toIntOrNull()
    val month = numberParam(params, listOf("month")) ?: date?.groupValues?.get(2)?.toIntOrNull()
    val day = numberParam(params, listOf("day")) ?: date?.groupValues?.get(3)?.toIntOrNull()
    val hour = numberParam(params, listOf("hour")) ?: time?.groupValues?.get(1)?.toIntOrNull()
    if (year == null || month == null || day == null || hour == null) return null
    val minute = numberParam(params, listOf("minute", "minutes"))
        ?: time?.groupValues?.get(2)?.toIntOrNull()
        ?: 0
    return civil(year, month, day, hour, minute)
}

private fun dateLabel(text: String, params: Map<String, CommandParameter>): String? {
    val date = Regex("""(\d{4})[.\-/](\d{1,2})[.\-/](\d{1,2})""").find(text)
    val year = numberParam(params, listOf("year")) ?: date?.groupValues?.get(1)?.toIntOrNull() ?: return null
    val month = numberParam(params, listOf("month")) ?: date?.groupValues?.get(2)?.toIntOrNull() ?: return null
    val day = numberParam(params, listOf("day")) ?: date?.groupValues?.get(3)?.toIntOrNull() ?: return null
    if (year !in 1970..2100 || month !in 1..12 || day !in 1..31) return null
    return "$year-${two(month)}-${two(day)}"
}

private fun civil(year: Int, month: Int, day: Int, hour: Int, minute: Int): CivilDateTime? {
    if (year !in 1970..2100 || month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59) return null
    return CivilDateTime(year, month, day, hour, minute)
}

private fun platform(
    os: DeviceOs,
    title: String,
    androidAction: String,
    ios: String,
    category: String? = null,
    data: String? = null,
): OsCommand {
    if (os == DeviceOs.Ios) return titled(ios, title)
    val extras = linkedMapOf<String, CommandParameter>()
    category?.let { extras["category"] = CommandParameter.Text(it) }
    data?.let { extras["data"] = CommandParameter.Text(it) }
    return titled(androidAction, title, extras)
}

private fun titled(
    command: String,
    title: String,
    extras: Map<String, CommandParameter> = emptyMap(),
): OsCommand = OsCommand(command, extras + ("label" to CommandParameter.Text(title)))

private fun textExtra(key: String, value: String?): Map<String, CommandParameter> =
    value?.takeIf { it.isNotBlank() }?.let { mapOf(key to CommandParameter.Text(it)) }.orEmpty()

private fun matches(text: String, cue: Cue): Boolean {
    if (cue.verbs.none { hasCue(text, it) }) return false
    if (cue.objects.isEmpty()) return true
    return cue.objects.any { hasCue(text, it) }
}

private fun hasCue(text: String, token: String): Boolean {
    if (token.isEmpty()) return false
    if (token.any { it.code > 127 }) return text.contains(token)
    return Regex("(?:^|[^a-z0-9])${Regex.escape(token)}(?:[^a-z0-9]|$)").containsMatchIn(text)
}

private fun looksLikeCommand(text: String): Boolean =
    text.length <= 80 ||
        text.startsWith("please") ||
        text.startsWith("help") ||
        text.startsWith("can you") ||
        text.startsWith("帮我") ||
        text.startsWith("请")

private fun isQuestion(text: String): Boolean =
    text.startsWith("how") || text.startsWith("what") || text.startsWith("why") ||
        text.startsWith("怎么") || text.startsWith("如何") || text.startsWith("为什么")

private fun isNegated(text: String): Boolean =
    text.contains("不要") || text.contains("别打开") || text.contains("别发") ||
        text.contains("don't") || text.contains("do not")

private fun textParam(params: Map<String, CommandParameter>, keys: List<String>): String? =
    keys.firstNotNullOfOrNull { key ->
        when (val value = params[key]) {
            is CommandParameter.Text -> value.value.trim().takeIf { it.isNotEmpty() }
            is CommandParameter.Number -> value.value.toString()
            else -> null
        }
    }

private fun numberParam(params: Map<String, CommandParameter>, keys: List<String>): Int? =
    keys.firstNotNullOfOrNull { key ->
        when (val value = params[key]) {
            is CommandParameter.Number -> value.value.toInt()
            is CommandParameter.Text -> value.value.toIntOrNull()
            else -> null
        }
    }

private data class SearchSite(
    val label: String,
    val aliases: List<String>,
    val resultUrl: (String) -> String,
    val iosResultUrl: ((String) -> String)? = null,
) {
    fun urlFor(os: DeviceOs, encodedQuery: String): String =
        if (os == DeviceOs.Ios) iosResultUrl?.invoke(encodedQuery) ?: resultUrl(encodedQuery) else resultUrl(encodedQuery)
}

private val defaultSearchSite = SearchSite(
    "必应",
    listOf("必应", "bing"),
    { "https://www.bing.com/search?q=$it" },
    // 本机 DNS 把 www.bing.com 和 cn.bing.com 都指到 china.bing123.com，Safari 会在这两个名字之间跳满 20 次。
    // www4.bing.com 证书仍覆盖 *.bing.com，并且在这条网络上直接返回搜索页。
    iosResultUrl = { "https://www4.bing.com/search?q=$it" },
)

private val searchSites = listOf(
    defaultSearchSite,
    SearchSite("百度", listOf("百度", "baidu"), { "https://www.baidu.com/s?wd=$it" }),
    SearchSite("DuckDuckGo", listOf("duckduckgo", "duck duck go"), { "https://duckduckgo.com/?q=$it" }),
    SearchSite("搜狗", listOf("搜狗", "sogou"), { "https://www.sogou.com/web?query=$it" }),
    SearchSite("360", listOf("360搜索", "360 search", "so.com"), { "https://www.so.com/s?q=$it" }),
    SearchSite("雅虎", listOf("雅虎", "yahoo"), { "https://search.yahoo.com/search?p=$it" }),
    SearchSite("Yandex", listOf("yandex"), { "https://yandex.com/search/?text=$it" }),
    SearchSite("神马", listOf("神马", "sm.cn"), { "https://m.sm.cn/s?q=$it" }),
    SearchSite("Google", listOf("谷歌", "google"), { "https://www.google.com/search?q=$it" }),
)

private fun searchEngineOf(text: String, params: Map<String, CommandParameter> = emptyMap()): SearchSite? {
    val named = textParam(params, listOf("engine", "site"))?.lowercase()
    if (named != null) {
        searchSites.firstOrNull { site -> site.aliases.any { it.equals(named, ignoreCase = true) } }?.let { return it }
    }
    val lower = text.lowercase()
    return searchSites
        .flatMap { site -> site.aliases.map { alias -> site to alias } }
        .filter { (_, alias) -> hasCue(lower, alias) }
        .minByOrNull { (_, alias) -> lower.indexOf(alias.lowercase()).let { if (it < 0) Int.MAX_VALUE else it } }
        ?.first
}

private fun looksLikeWebSearch(text: String): Boolean {
    if (urlOf(text) != null) return false
    if (hasAny(text, listOf("地图", "map", "maps")) && !hasCue(text, "搜索") && !hasCue(text, "search")) return false
    if (matchesSystemCue(text) && !hasExplicitSearchVerb(text)) return false
    val engine = searchEngineOf(text)
    if (engine != null && (hasSearchIntent(text) || searchQuery(text, emptyMap()) != null)) return true
    if (hasExplicitSearchVerb(text)) return true
    if (isInformationLookup(text) && searchQuery(text, emptyMap()) != null) return true
    val searching = hasAny(text, listOf("搜索", "搜一下", "search", "google"))
    if (!searching) return false
    return hasAny(text, searchSites.flatMap { it.aliases } + listOf("浏览器", "browser", "web", "网上", "website", "网站")) ||
        text.contains("search for") ||
        hasCue(text, "google")
}

private fun looksLikeMaps(text: String): Boolean {
    if (hasExplicitSearchVerb(text)) return false
    return hasAny(text, listOf("google maps", "google map", "谷歌地图", "地图")) || text == "maps" || text == "map"
}

private fun matchesSystemCue(text: String): Boolean =
    cues.any { cue ->
        cue.action != SystemAction.WebSearch &&
            cue.action != SystemAction.OpenBrowser &&
            matches(text, cue)
    }

private fun hasExplicitSearchVerb(text: String): Boolean =
    hasAny(text, listOf("搜索", "搜一下", "search")) || text.contains("look up")

private fun isInformationLookup(text: String): Boolean =
    text.contains("how much") ||
        text.contains("how many") ||
        text.contains("how long") ||
        text.contains("what is the price") ||
        text.contains("what's the price") ||
        text.startsWith("show me") ||
        text.startsWith("tell me") ||
        hasAny(text, listOf("多少钱", "多少", "价格"))

private fun hasSearchIntent(text: String): Boolean =
    hasAny(text, listOf("搜索", "搜一下", "search", "information", "info", "website", "网站", "网页", "资料")) ||
        text.contains("look up") ||
        hasCue(text, "know") ||
        hasCue(text, "known")

private val statedSubject = Regex(
    """(?:know|known)\s+(.+?)\s+give me(?:\s+more information)?""",
    RegexOption.IGNORE_CASE,
)

private fun searchQuery(text: String, params: Map<String, CommandParameter>): String? {
    textParam(params, listOf("query", "q", "search", "wd"))?.let { return it }
    statedSubject.find(text)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { return cleanQuery(it) }
    val rest = remainder(text, searchNoise)
    return rest.takeIf { it.isNotBlank() && it.lowercase() !in searchLeftovers }
}

private val searchLeftovers = setOf("浏览器", "browser", "website", "网站", "打开", "open", "launch", "启动", "开启") +
    searchSites.flatMap { it.aliases }.map { it.lowercase() }.toSet()

private val searchNoise = listOf(
    "打开浏览器并搜索", "打开浏览器搜索", "用浏览器搜索", "在浏览器搜索", "在浏览器里搜索",
    "浏览器搜索", "打开浏览器", "启动浏览器",
    "在百度上搜索", "在百度搜索", "用百度搜索", "百度搜索", "百度一下", "baidu website",
    "在必应上搜索", "在必应搜索", "用必应搜索", "必应搜索", "search bing for",
    "在搜狗上搜索", "在搜狗搜索", "用搜狗搜索", "搜狗搜索", "search sogou for",
    "search duckduckgo for", "search duck duck go for",
    "在雅虎搜索", "雅虎搜索", "search yahoo for", "search google for", "search yandex for",
    "在神马搜索", "神马搜索", "在360搜索", "360搜索",
    "search the web for", "search in the browser for", "search baidu for", "search for", "search the web",
    "open the browser and search for", "open the browser", "open browser",
    "give me more information", "more information", "i need to known", "i need to know", "i need to",
    "show me", "tell me", "search",
    "through out", "throughout", "web search", "website", "网站",
    "搜一下", "搜索一下", "搜索",
) + searchSites.flatMap { it.aliases }

private fun cleanQuery(value: String): String {
    val rest = remainder(value, listOf("baidu", "百度", "website", "网站", "through out", "throughout"))
    return rest.ifBlank { value.trim() }
}

private fun urlOf(text: String): String? =
    Regex("""https?://\S+""").find(text)?.value?.trimEnd('.', '。', ',', '，')

private fun emailOf(text: String): String? =
    Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""").find(text)?.value

private fun phoneOf(text: String): String? {
    val match = Regex("""(?<!\d)(\+?\d[\d\s-]{3,}\d)""").find(text) ?: return null
    val compact = match.groupValues[1].filter { it.isDigit() || it == '+' }
    return compact.takeIf { compact.count { it.isDigit() } >= 5 }
}

private fun clockOf(text: String, params: Map<String, CommandParameter>): Pair<Int, Int>? {
    val fromParams = numberParam(params, listOf("hour"))?.let { hour ->
        hour to (numberParam(params, listOf("minute", "minutes")) ?: 0)
    }
    val found = fromParams ?: Regex("""(\d{1,2})\s*[:：]\s*(\d{1,2})""").find(text)?.let {
        it.groupValues[1].toInt() to it.groupValues[2].toInt()
    } ?: Regex("""(\d{1,2})\s*点\s*(\d{1,2})?""").find(text)?.let {
        it.groupValues[1].toInt() to (it.groupValues[2].toIntOrNull() ?: 0)
    }
    val (hour, minute) = found ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour to minute
}

private fun secondsOf(text: String, params: Map<String, CommandParameter>): Int? {
    numberParam(params, listOf("seconds", "length"))?.let { return it.coerceAtLeast(1) }
    Regex("""(\d+)\s*(秒|seconds|second|sec)\b""").find(text)?.let { return it.groupValues[1].toInt().coerceAtLeast(1) }
    Regex("""(\d+)\s*分钟""").find(text)?.let { return it.groupValues[1].toInt().coerceAtLeast(1) * 60 }
    return null
}

private fun urlEncode(value: String): String = buildString {
    value.encodeToByteArray().forEach { byte ->
        val unsigned = byte.toInt() and 0xFF
        val ascii = unsigned < 128
        val ch = unsigned.toChar()
        if (ascii && (ch.isLetterOrDigit() || ch == '-' || ch == '_' || ch == '.' || ch == '~')) append(ch)
        else append("%").append(unsigned.toString(16).uppercase().padStart(2, '0'))
    }
}

private fun remainder(text: String, tokens: List<String>): String {
    var rest = text.trim()
    listOf("please", "help me", "can you", "帮我", "请", "帮忙").forEach { rest = rest.removePrefix(it).trim() }
    tokens.sortedByDescending { it.length }.forEach { token ->
        rest = stripToken(rest, token)
    }
    rest = rest.replace(Regex("\\s+"), " ").trim()
    rest = rest.replace(Regex("^(?:for|在)\\s+", RegexOption.IGNORE_CASE), "")
    return rest.trim(' ', '，', ',', '。', '.', ':', '：', '给')
}

private fun stripToken(text: String, token: String): String {
    if (token.isEmpty()) return text
    val pattern = if (token.any { it.code > 127 }) {
        Regex(Regex.escape(token), RegexOption.IGNORE_CASE)
    } else {
        Regex("(?:^|[^A-Za-z0-9])${Regex.escape(token)}(?:[^A-Za-z0-9]|$)", RegexOption.IGNORE_CASE)
    }
    return pattern.replace(text) { match ->
        val raw = match.value
        val lead = if (raw.first().isLetterOrDigit()) "" else raw.first().toString()
        val tail = if (raw.last().isLetterOrDigit()) "" else raw.last().toString()
        "$lead $tail"
    }
}
