package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class CommandRouterTest {
    @Test
    fun systemReadySkipsLaterModels() = runTest {
        val system = FakeModel(ModelTier.System, ready = true, interpret = LocalInterpret.NeedsReasoning)
        val gemma = FakeModel(ModelTier.Gemma1B, ready = true, interpret = LocalInterpret.NeedsReasoning)
        val router = router(system, gemma, FakeModel(ModelTier.FunctionGemma, ready = true, interpret = LocalInterpret.NeedsReasoning))
        assertEquals(PrepareResult.Ready(ModelTier.System), router.prepare())
        assertEquals(0, gemma.prepareCalls)
    }

    @Test
    fun prepareExceptionFallsToNextModelWithoutCloud() = runTest {
        val cloud = FakeCloud()
        val failed = FakeModel(
            ModelTier.System,
            ready = true,
            interpret = LocalInterpret.NeedsReasoning,
            prepareError = IllegalStateException("tier failed"),
        )
        val ready = FakeModel(
            ModelTier.Gemma1B,
            ready = true,
            interpret = LocalInterpret.CommandReady(OsCommand("share")),
        )
        val router = router(
            failed,
            ready,
            FakeModel(ModelTier.FunctionGemma, true, LocalInterpret.NeedsReasoning),
            cloud,
        )
        assertEquals(PrepareResult.Ready(ModelTier.Gemma1B), router.prepare())
        assertEquals(1, ready.prepareCalls)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun gemmaProbeFailureFallsToFunctionGemma() = runTest {
        val gemma = FakeModel(ModelTier.Gemma1B, ready = false, interpret = LocalInterpret.NeedsReasoning)
        val small = FakeModel(ModelTier.FunctionGemma, ready = true, interpret = LocalInterpret.CommandReady(OsCommand("share")))
        val router = router(FakeModel(ModelTier.System, ready = false, interpret = LocalInterpret.NeedsReasoning), gemma, small)
        assertEquals(PrepareResult.Ready(ModelTier.FunctionGemma), router.prepare())
    }

    @Test
    fun bothLocalFailuresDoNotCallCloud() = runTest {
        val cloud = FakeCloud()
        val router = router(
            FakeModel(ModelTier.System, false, LocalInterpret.NeedsReasoning),
            FakeModel(ModelTier.Gemma1B, false, LocalInterpret.NeedsReasoning),
            FakeModel(ModelTier.FunctionGemma, false, LocalInterpret.NeedsReasoning),
            cloud,
        )
        assertEquals(PrepareResult.Unavailable, router.prepare())
        val settings = assertIs<TurnResult.Proposed>(router.interpret("打开设置"))
        assertEquals(TurnSource.Catalog, settings.source)
        assertEquals("android.settings.SETTINGS", settings.command.command)
        assertEquals(TurnResult.Unavailable, router.interpret("你好"))
        assertEquals(0, cloud.calls)
    }

    @Test
    fun validLocalCommandDoesNotCallCloud() = runTest {
        val cloud = FakeCloud()
        val router = readyRouter(LocalInterpret.CommandReady(OsCommand("share")), cloud)
        val turn = router.interpret("分享")
        val proposed = assertIs<TurnResult.Proposed>(turn)
        assertEquals("android.intent.action.SEND", proposed.command.command)
        assertEquals(TurnSource.Catalog, proposed.source)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun unavailableCloudSkipsOnlineReasoning() = runTest {
        val cloud = FakeCloud(available = false)
        val router = readyRouter(LocalInterpret.NeedsReasoning, cloud)
        val failed = assertIs<TurnResult.Failed>(router.interpret("帮我写一首诗"))
        assertEquals("没有在线推理", failed.message)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun needsReasoningCallsCloudOnce() = runTest {
        val cloud = FakeCloud(OsCommand("https://example.com"))
        val router = readyRouter(LocalInterpret.NeedsReasoning, cloud)
        val proposed = assertIs<TurnResult.Proposed>(router.interpret("帮我推理"))
        assertEquals(TurnSource.Cloud, proposed.source)
        assertEquals(1, cloud.calls)
    }

    @Test
    fun proseReplyStaysLocal() = runTest {
        val cloud = FakeCloud(null)
        val router = readyRouter(LocalInterpret.Unparseable("今天适合散步。"), cloud)
        val reply = assertIs<TurnResult.Reply>(router.interpret("今天天气怎么样"))
        assertEquals("今天适合散步。", reply.text)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun dialogSendsCommandPromptAndCloudKeepsOriginalUtterance() = runTest {
        val cloud = FakeCloud(OsCommand("share"))
        val gemma = FakeModel(ModelTier.Gemma1B, ready = true, interpret = LocalInterpret.NeedsReasoning)
        val router = router(
            FakeModel(ModelTier.System, false, LocalInterpret.NeedsReasoning),
            gemma,
            FakeModel(ModelTier.FunctionGemma, false, LocalInterpret.NeedsReasoning),
            cloud,
        )
        router.prepare()
        router.interpret("帮我写一首诗")
        assertTrue(gemma.lastUtterance.startsWith("用户是在聊天"))
        assertTrue(gemma.lastUtterance.endsWith("帮我写一首诗"))
        assertEquals("帮我写一首诗", cloud.lastUtterance)
    }

    @Test
    fun nonExecutableCommandIsNotProposed() = runTest {
        val command = OsCommand(
            "What's your favorite color?",
            mapOf("favoriteColor" to CommandParameter.Text("blue")),
        )
        val cloud = FakeCloud()
        val router = readyRouter(LocalInterpret.CommandReady(command), cloud) { false }
        val reply = assertIs<TurnResult.Reply>(router.interpret("随便说说"))
        assertEquals("What's your favorite color?\nfavoriteColor: blue", reply.text)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun openCalendarBecomesExecutableWithoutAskingTheModel() = runTest {
        val gemma = FakeModel(ModelTier.Gemma1B, ready = true, interpret = LocalInterpret.Unparseable("Sure."))
        val cloud = FakeCloud()
        val router = router(
            FakeModel(ModelTier.System, false, LocalInterpret.NeedsReasoning),
            gemma,
            FakeModel(ModelTier.FunctionGemma, false, LocalInterpret.NeedsReasoning),
            cloud,
        )
        router.prepare()
        val proposed = assertIs<TurnResult.Proposed>(router.interpret("help me open the calendar."))
        assertEquals("android.intent.action.MAIN", proposed.command.command)
        assertEquals(
            "android.intent.category.APP_CALENDAR",
            (proposed.command.parameters["category"] as CommandParameter.Text).value,
        )
        assertEquals("", gemma.lastUtterance)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun modelCalendarPhraseIsNormalizedBeforePropose() = runTest {
        val router = readyRouter(LocalInterpret.CommandReady(OsCommand("open calendar")), FakeCloud())
        val proposed = assertIs<TurnResult.Proposed>(router.interpret("please"))
        assertEquals("android.intent.action.MAIN", proposed.command.command)
        assertEquals("打开日历", commandSummary(proposed.command))
    }

    @Test
    fun systemPhrasesResolveOnBothPlatforms() {
        val dial = resolveSystemCommand(OsCommand("dial 10086"), DeviceOs.Android)
        assertEquals("android.intent.action.DIAL", dial?.command)
        assertEquals("tel:10086", (dial?.parameters?.get("data") as CommandParameter.Text).value)
        assertEquals("tel:10086", resolveSystemCommand(OsCommand("call 10086"), DeviceOs.Ios)?.command)
        assertEquals("https://example.com", resolveSystemCommand(OsCommand("打开 https://example.com"), DeviceOs.Ios)?.command)
        assertEquals("calshow://", resolveSystemCommand(OsCommand("打开日历"), DeviceOs.Ios)?.command)
        assertEquals("maps://", resolveSystemCommand(OsCommand("打开地图"), DeviceOs.Ios)?.command)
        assertNull(resolveSystemCommand(OsCommand("今天天气怎么样"), DeviceOs.Android))
        assertNull(resolveSystemCommand(OsCommand("What's your favorite color?"), DeviceOs.Android))
        val appointment = resolveSystemCommand(
            OsCommand("make appointment"),
            DeviceOs.Android,
            "help me make an appointment at 2026.12.15 16:00",
        )
        assertEquals("android.intent.action.INSERT", appointment?.command)
        assertEquals("预约 2026-12-15 16:00", commandSummary(appointment!!))
        assertEquals("km做了预约", (appointment.parameters["title"] as CommandParameter.Text).value)
        assertEquals("km做了内容\nkm做了备注", (appointment.parameters["description"] as CommandParameter.Text).value)
        assertEquals("km做了备注", (appointment.parameters["notes"] as CommandParameter.Text).value)
        val iosAppointment = resolveSystemCommand(
            OsCommand("help me make an appointment at 2026.12.15 16:00"),
            DeviceOs.Ios,
        )
        val editor = assertIs<IosExecution.CalendarEditor>(classifyIosCommand(iosAppointment!!))
        assertEquals("create", editor.mode)
        assertEquals("km做了预约", editor.title)
        assertEquals("km做了内容", editor.content)
        assertEquals("km做了备注", editor.notes)
        assertEquals("预约 2026-12-15 16:00", commandSummary(iosAppointment))
        val titled = resolveSystemCommand(
            OsCommand("make an appointment at 2026.12.15 16:00 title dentist"),
            DeviceOs.Android,
        )
        assertEquals("dentist", (titled?.parameters?.get("title") as CommandParameter.Text).value)
        assertEquals("android.intent.action.EDIT", resolveSystemCommand(OsCommand("编辑预约 2026.12.15 16:00"), DeviceOs.Android)?.command)
        assertEquals("calshow://", resolveSystemCommand(OsCommand("查看日历"), DeviceOs.Ios)?.command)
        val fromModel = resolveSystemCommand(
            OsCommand(
                "open_calendar",
                mapOf(
                    "year" to CommandParameter.Number(2026.0),
                    "month" to CommandParameter.Number(12.0),
                    "day" to CommandParameter.Number(15.0),
                    "hour" to CommandParameter.Number(16.0),
                    "minute" to CommandParameter.Number(0.0),
                ),
            ),
            DeviceOs.Android,
            "2026.12.15 16:00",
        )
        assertEquals("android.intent.action.INSERT", fromModel?.command)
        assertEquals("calshow://", resolveSystemCommand(OsCommand("open_calendar"), DeviceOs.Ios, "查看日历")?.command)
        val alarm = resolveSystemCommand(OsCommand("设闹钟 7:30"), DeviceOs.Android)
        assertEquals("km做了闹钟", (alarm?.parameters?.get("android.intent.extra.alarm.MESSAGE") as CommandParameter.Text).value)
    }

    @Test
    fun browserSearchOpensResultsAndCanAskForTheQuery() = runTest {
        val searched = resolveSystemCommand(OsCommand("打开浏览器搜索今天的天气"), DeviceOs.Android)
        assertEquals("android.intent.action.VIEW", searched?.command)
        assertEquals("必应搜索 今天的天气", commandSummary(searched!!))
        assertTrue((searched.parameters["data"] as CommandParameter.Text).value.startsWith("https://www.bing.com/search?q="))
        val ios = resolveSystemCommand(OsCommand("open the browser and search for hotels"), DeviceOs.Ios)
        assertEquals("https://www4.bing.com/search?q=hotels", ios?.command)
        assertEquals(
            "android.intent.category.APP_BROWSER",
            (resolveSystemCommand(OsCommand("打开浏览器"), DeviceOs.Android)?.parameters?.get("category") as CommandParameter.Text).value,
        )
        val gemma = countingGemma(LocalInterpret.Unparseable("unused"))
        val commandRouter = routerWith(gemma)
        val ask = assertIs<TurnResult.Clarify>(commandRouter.interpret("打开浏览器搜索"))
        assertEquals("搜索什么？", ask.question)
        val proposed = assertIs<TurnResult.Proposed>(commandRouter.interpret("今天的天气"))
        assertEquals("必应搜索 今天的天气", commandSummary(proposed.command))
        assertEquals(0, gemma.interpretCalls)
    }

    @Test
    fun baiduInformationRequestSearchesTheSubject() = runTest {
        val utterance = "I need to known luckin coffee give me more information through out baidu website"
        val searched = resolveSystemCommand(OsCommand(utterance), DeviceOs.Android)
        assertEquals("百度搜索 luckin coffee", commandSummary(searched!!))
        assertEquals(
            "https://www.baidu.com/s?wd=luckin%20coffee",
            (searched.parameters["data"] as CommandParameter.Text).value,
        )
        val ios = resolveSystemCommand(OsCommand("在百度搜索瑞幸咖啡"), DeviceOs.Ios)
        assertTrue(ios?.command?.startsWith("https://www.baidu.com/s?wd=") == true)
        assertEquals("百度搜索 瑞幸咖啡", commandSummary(ios!!))
        val gemma = countingGemma(LocalInterpret.CommandReady(OsCommand("打开网页")))
        val commandRouter = routerWith(gemma)
        val proposed = assertIs<TurnResult.Proposed>(commandRouter.interpret(utterance))
        assertEquals("百度搜索 luckin coffee", commandSummary(proposed.command))
        assertEquals(0, gemma.interpretCalls)
    }

    @Test
    fun namedSearchSitesOpenThatSite() = runTest {
        val bing = resolveSystemCommand(OsCommand("search bing for luckin coffee"), DeviceOs.Ios)
        assertEquals("https://www4.bing.com/search?q=luckin%20coffee", bing?.command)
        assertEquals("必应搜索 luckin coffee", commandSummary(bing!!))
        val sogou = resolveSystemCommand(OsCommand("在搜狗搜索瑞幸咖啡"), DeviceOs.Android)
        assertEquals("搜狗搜索 瑞幸咖啡", commandSummary(sogou!!))
        assertTrue((sogou.parameters["data"] as CommandParameter.Text).value.startsWith("https://www.sogou.com/web?query="))
        val duck = resolveSystemCommand(OsCommand("search duckduckgo for hotels"), DeviceOs.Ios)
        assertEquals("https://duckduckgo.com/?q=hotels", duck?.command)
        assertEquals(
            "https://www.bing.com/search?q=",
            (resolveSystemCommand(OsCommand("打开浏览器搜索今天的天气"), DeviceOs.Android)?.parameters?.get("data") as CommandParameter.Text)
                .value.take("https://www.bing.com/search?q=".length),
        )
    }

    @Test
    fun priceQuestionBecomesBingSearchWithAConfirmableCommand() = runTest {
        val shown = "show me how much a cup of luckin coffee"
        val gemma = countingGemma(LocalInterpret.CommandReady(OsCommand("查看闹钟")))
        val commandRouter = routerWith(gemma)
        val proposed = assertIs<TurnResult.Proposed>(commandRouter.interpret(shown))
        assertEquals("必应搜索 how much a cup of luckin coffee", commandSummary(proposed.command))
        assertEquals(
            "https://www.bing.com/search?q=how%20much%20a%20cup%20of%20luckin%20coffee",
            (proposed.command.parameters["data"] as CommandParameter.Text).value,
        )
        assertEquals(0, gemma.interpretCalls)
        val searched = assertIs<TurnResult.Proposed>(
            commandRouter.interpret("search how much a cup of luckin coffee"),
        )
        assertEquals("必应搜索 how much a cup of luckin coffee", commandSummary(searched.command))
        assertEquals("android.intent.action.SHOW_ALARMS", resolveSystemCommand(OsCommand("show alarms"), DeviceOs.Android)?.command)
        assertEquals(0, gemma.interpretCalls)
    }

    @Test
    fun mapsStayMapsAndNamedEnginesKeepTheQuery() = runTest {
        val gemma = countingGemma(LocalInterpret.CommandReady(OsCommand("web_search")))
        val commandRouter = routerWith(gemma)
        val maps = assertIs<TurnResult.Proposed>(commandRouter.interpret("google maps"))
        assertEquals("geo:0,0", (maps.command.parameters["data"] as CommandParameter.Text).value)
        val ask = assertIs<TurnResult.Clarify>(commandRouter.interpret("search"))
        assertEquals("搜索什么？", ask.question)
        assertEquals(0, gemma.interpretCalls)
        val google = resolveSystemCommand(OsCommand("search google for hotels"), DeviceOs.Android)
        assertEquals("Google搜索 hotels", commandSummary(google!!))
        assertEquals("https://www.google.com/search?q=hotels", (google.parameters["data"] as CommandParameter.Text).value)
        val yahoo = resolveSystemCommand(OsCommand("search yahoo for hotels"), DeviceOs.Ios)
        assertEquals("https://search.yahoo.com/search?p=hotels", yahoo?.command)
        val yandex = resolveSystemCommand(OsCommand("search yandex for hotels"), DeviceOs.Ios)
        assertEquals("https://yandex.com/search/?text=hotels", yandex?.command)
        val papers = resolveSystemCommand(OsCommand("search research papers"), DeviceOs.Ios)
        assertEquals("https://www4.bing.com/search?q=research%20papers", papers?.command)
        val tubing = resolveSystemCommand(OsCommand("search for tubing"), DeviceOs.Ios)
        assertEquals("https://www4.bing.com/search?q=tubing", tubing?.command)
        val so = resolveSystemCommand(OsCommand("360搜索瑞幸咖啡"), DeviceOs.Android)
        assertEquals("360搜索 瑞幸咖啡", commandSummary(so!!))
        assertTrue((so.parameters["data"] as CommandParameter.Text).value.startsWith("https://www.so.com/s?q="))
        val shenma = resolveSystemCommand(OsCommand("神马搜索天气"), DeviceOs.Android)
        assertEquals("神马搜索 天气", commandSummary(shenma!!))
        assertTrue((shenma.parameters["data"] as CommandParameter.Text).value.startsWith("https://m.sm.cn/s?q="))
    }

    @Test
    fun completeAppointmentStillProposesImmediately() = runTest {
        val gemma = countingGemma(LocalInterpret.Unparseable("unused"))
        val commandRouter = routerWith(gemma)
        val proposed = assertIs<TurnResult.Proposed>(
            commandRouter.interpret("help me make an appointment at 2026.12.15 16:00"),
        )
        assertEquals("android.intent.action.INSERT", proposed.command.command)
        assertEquals("预约 2026-12-15 16:00", commandSummary(proposed.command))
        assertEquals(0, gemma.interpretCalls)
    }

    @Test
    fun incompleteAppointmentKeepsExtractedIntentAndAsksForTheRest() = runTest {
        val gemma = countingGemma(LocalInterpret.Unparseable("unused"))
        val commandRouter = routerWith(gemma)
        val ask = assertIs<TurnResult.Clarify>(commandRouter.interpret("help me make an appointment"))
        assertEquals("预约", ask.known)
        assertTrue(ask.question.contains("2026.12.15"))
        val dated = assertIs<TurnResult.Clarify>(commandRouter.interpret("2026.12.15"))
        assertEquals("预约 2026-12-15", dated.known)
        assertTrue(dated.question.contains("16:00"))
        val proposed = assertIs<TurnResult.Proposed>(commandRouter.interpret("16:00"))
        assertEquals("预约 2026-12-15 16:00", commandSummary(proposed.command))
        assertEquals(0, gemma.interpretCalls)
    }

    @Test
    fun modelLabelWithoutSlotsStartsAFollowUp() = runTest {
        val gemma = countingGemma(LocalInterpret.CommandReady(OsCommand("make appointment")))
        val commandRouter = routerWith(gemma)
        val ask = assertIs<TurnResult.Clarify>(commandRouter.interpret("please schedule something"))
        assertEquals("预约", ask.known)
        assertEquals(1, gemma.interpretCalls)
        val proposed = assertIs<TurnResult.Proposed>(commandRouter.interpret("2026.12.15 16:00"))
        assertEquals("预约 2026-12-15 16:00", commandSummary(proposed.command))
        assertEquals(1, gemma.interpretCalls)
    }

    @Test
    fun missingPhoneIsAskedThenDialed() = runTest {
        val gemma = countingGemma(LocalInterpret.Unparseable("unused"))
        val commandRouter = routerWith(gemma)
        val ask = assertIs<TurnResult.Clarify>(commandRouter.interpret("打电话"))
        assertEquals("拨打电话", ask.known)
        val proposed = assertIs<TurnResult.Proposed>(commandRouter.interpret("10086"))
        assertEquals("android.intent.action.DIAL", proposed.command.command)
        assertEquals("tel:10086", (proposed.command.parameters["data"] as CommandParameter.Text).value)
        assertEquals(0, gemma.interpretCalls)
    }

    @Test
    fun unrelatedReplyDropsThePendingFrame() = runTest {
        val gemma = countingGemma(LocalInterpret.Unparseable("今天晴"))
        val commandRouter = routerWith(gemma)
        assertIs<TurnResult.Clarify>(commandRouter.interpret("help me make an appointment"))
        val reply = assertIs<TurnResult.Reply>(commandRouter.interpret("今天天气怎么样"))
        assertEquals("今天晴", reply.text)
        assertIs<TurnResult.Reply>(commandRouter.interpret("10086"))
        assertEquals(2, gemma.interpretCalls)
    }

    @Test
    fun resetDialogDropsThePendingFrame() = runTest {
        val gemma = countingGemma(LocalInterpret.Unparseable("今天晴"))
        val commandRouter = routerWith(gemma)
        assertIs<TurnResult.Clarify>(commandRouter.interpret("打电话"))
        commandRouter.resetDialog()
        assertIs<TurnResult.Reply>(commandRouter.interpret("10086"))
    }

    @Test
    fun aDifferentCommandReplacesThePendingFrame() = runTest {
        val gemma = countingGemma(LocalInterpret.Unparseable("unused"))
        val commandRouter = routerWith(gemma)
        assertIs<TurnResult.Clarify>(commandRouter.interpret("打电话"))
        val proposed = assertIs<TurnResult.Proposed>(commandRouter.interpret("打开设置"))
        assertEquals("android.settings.SETTINGS", proposed.command.command)
    }

    @Test
    fun unsupportedUtteranceReportsWorkThenReturnsTheModelReply() = runTest {
        val gemma = countingGemma(LocalInterpret.Unparseable("我不会做咖啡"))
        val commandRouter = routerWith(gemma)
        val steps = mutableListOf<String>()
        val reply = assertIs<TurnResult.Reply>(commandRouter.interpret("做一杯咖啡") { steps += it })
        assertEquals("我不会做咖啡", reply.text)
        assertEquals(listOf("对照系统命令", "交给本地模型", "读取模型回复"), steps)
        assertEquals(1, gemma.interpretCalls)
    }

    @Test
    fun knownCommandSkipsTheModelAfterNamingTheMatch() = runTest {
        val gemma = countingGemma(LocalInterpret.Unparseable("unused"))
        val commandRouter = routerWith(gemma)
        val steps = mutableListOf<String>()
        val proposed = assertIs<TurnResult.Proposed>(commandRouter.interpret("打开设置") { steps += it })
        assertEquals("android.settings.SETTINGS", proposed.command.command)
        assertEquals(listOf("对照系统命令", "识别为系统命令"), steps)
        assertEquals(0, gemma.interpretCalls)
    }

    @Test
    fun nonExecutableCloudCommandIsNotProposed() = runTest {
        val command = OsCommand("not-a-command")
        val cloud = FakeCloud(command)
        val router = readyRouter(LocalInterpret.NeedsReasoning, cloud) { false }
        val reply = assertIs<TurnResult.Reply>(router.interpret("帮我"))
        assertEquals("not-a-command", reply.text)
        assertEquals(1, cloud.calls)
    }
}

private class FakeModel(
    override val tier: ModelTier,
    private val ready: Boolean,
    private val interpret: LocalInterpret,
    private val prepareError: Throwable? = null,
) : OnDeviceModel {
    var prepareCalls = 0
    var interpretCalls = 0
    var lastUtterance = ""
    override suspend fun prepare(): Boolean {
        prepareCalls += 1
        prepareError?.let { throw it }
        return ready
    }
    override suspend fun interpret(utterance: String): LocalInterpret {
        interpretCalls += 1
        lastUtterance = utterance
        return interpret
    }
}

private class FakeCloud(
    private val command: OsCommand? = null,
    private val available: Boolean = true,
) : CloudReasoner {
    var calls = 0
    var lastUtterance = ""
    override fun available(): Boolean = available
    override suspend fun complete(utterance: String, os: DeviceOs): CloudAnswer? {
        calls += 1
        lastUtterance = utterance
        return command?.let { CloudAnswer.Command(it) }
    }
}

private fun router(
    system: OnDeviceModel,
    gemma: OnDeviceModel,
    small: OnDeviceModel,
    cloud: CloudReasoner = FakeCloud(),
    canExecute: (OsCommand) -> Boolean = { true },
) = CommandRouter(listOf(system, gemma, small), cloud, DeviceOs.Android, canExecute)

private suspend fun routerWith(gemma: FakeModel): CommandRouter {
    val commandRouter = router(
        FakeModel(ModelTier.System, false, LocalInterpret.NeedsReasoning),
        gemma,
        FakeModel(ModelTier.FunctionGemma, false, LocalInterpret.NeedsReasoning),
    )
    commandRouter.prepare()
    return commandRouter
}

private fun countingGemma(interpret: LocalInterpret) =
    FakeModel(ModelTier.Gemma1B, ready = true, interpret = interpret)

private suspend fun readyRouter(
    interpret: LocalInterpret,
    cloud: CloudReasoner,
    canExecute: (OsCommand) -> Boolean = { true },
): CommandRouter {
    val router = router(
        FakeModel(ModelTier.System, false, interpret),
        FakeModel(ModelTier.Gemma1B, true, interpret),
        FakeModel(ModelTier.FunctionGemma, true, interpret),
        cloud,
        canExecute,
    )
    router.prepare()
    return router
}
