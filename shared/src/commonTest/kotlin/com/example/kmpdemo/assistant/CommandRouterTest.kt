package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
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
        assertEquals(TurnResult.Unavailable, router.interpret("你好"))
        assertEquals(0, cloud.calls)
    }

    @Test
    fun validLocalCommandDoesNotCallCloud() = runTest {
        val cloud = FakeCloud()
        val command = OsCommand("share")
        val router = readyRouter(LocalInterpret.CommandReady(command), cloud)
        val turn = router.interpret("分享")
        val proposed = assertIs<TurnResult.Proposed>(turn)
        assertEquals(command, proposed.command)
        assertEquals(TurnSource.Local(ModelTier.Gemma1B), proposed.source)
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
    fun unparseableCallsCloudOnce() = runTest {
        val cloud = FakeCloud(null)
        val router = readyRouter(LocalInterpret.Unparseable("x"), cloud)
        val failed = assertIs<TurnResult.Failed>(router.interpret("坏输出"))
        assertEquals("云端没有返回可执行命令", failed.message)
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
    override suspend fun prepare(): Boolean {
        prepareCalls += 1
        prepareError?.let { throw it }
        return ready
    }
    override suspend fun interpret(utterance: String): LocalInterpret = interpret
}

private class FakeCloud(private val command: OsCommand? = null) : CloudReasoner {
    var calls = 0
    override suspend fun complete(utterance: String, os: DeviceOs): OsCommand? {
        calls += 1
        return command
    }
}

private fun router(
    system: OnDeviceModel,
    gemma: OnDeviceModel,
    small: OnDeviceModel,
    cloud: CloudReasoner = FakeCloud(),
) = CommandRouter(listOf(system, gemma, small), cloud, DeviceOs.Android)

private suspend fun readyRouter(interpret: LocalInterpret, cloud: CloudReasoner): CommandRouter {
    val router = router(
        FakeModel(ModelTier.System, false, interpret),
        FakeModel(ModelTier.Gemma1B, true, interpret),
        FakeModel(ModelTier.FunctionGemma, true, interpret),
        cloud,
    )
    router.prepare()
    return router
}
