# On-Device Assistant Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在 `SharedFeatureScreen` 上用可拖拽图标打开对话，由已打进安装包的端侧模型把一句话变成当前系统的命令和参数；只有本地模型可用且这次需要推理时，才让 DeepSeek 补一次同一份命令。

**Architecture:** `commonMain` 只放命令契约、解析、路由和界面状态。Android 用 LiteRT-LM Kotlin SDK 加载打包进应用的 `.litertlm`，不手写 JNI。iOS 由 Swift Package `LiteRTLM` 持有引擎，经宿主桥把原文交回共享层，不链进 KMP 静态 framework。权重在构建前下载到本机 `models/`，再打进安装包；运行时不下载。

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, kotlinx.serialization, Ktor 3.0.3, LiteRT-LM Android `com.google.ai.edge.litertlm:litertlm-android:0.18.0`, ML Kit `com.google.mlkit:genai-prompt:1.0.0`（仅 API 26+）, iOS Swift Package `https://github.com/google-ai-edge/LiteRT-LM` from `0.12.0`, DeepSeek `https://api.deepseek.com/chat/completions` model `deepseek-flash`.

## Global Constraints

- 共享页是 `shared/src/commonMain/kotlin/com/example/kmpdemo/ui/SharedFeatureScreen.kt`，顶栏标题保持「GitHub 公共动态 + KMP/CMP」。
- 结果契约只有 `command` + `parameters`。Android 的 `command` 是 Intent action；iOS 的 `command` 是 URL，或固定字符串 `share`。
- 不把 FunctionGemma 的函数名翻译成另一个 Intent。函数名原样成为 `command`。
- 模型阶梯固定为：系统模型，然后 Gemma 3 1B，然后 FunctionGemma 270M。内存里只初始化一档。
- 标准档文件：`models/gemma3-1b-it-int4.litertlm`，584417280 字节，文件头 `LITERTLM`。官方仓库 `litert-community/Gemma3-1B-IT` 无许可令牌时返回 401。当前文件来自该仓库的同名公开副本 `aoiandroid/cription-agent-models`。
- 低内存档文件：`models/mobile-actions_q8_ekv1024.litertlm`，284426240 字节，文件头 `LITERTLM`。来源是公开的 `litert-community/functiongemma-mobile-actions_q8_ekv1024.litertlm`。不用带 `Google_Tensor` 的 NPU 文件。
- 这两份文件已经在本机 `models/`。权重不进 Git。公开下载地址不需要 `HF_TOKEN`。
- 权重目录 `models/` 不进 Git。运行时不发起模型下载。首次启动只允许把 Android assets 解包到 `filesDir`。
- 一档可用必须同时满足：文件大小在接受范围内，CPU 上 `Engine.initialize()` 成功，固定探针 `把内容测试分享出去` 解析出非空 `command`。GPU 失败则退回同一文件的 CPU。
- 两档都不可用时不调用云端。本地结果已是合法命令时不调用云端。需要推理或无法解析时，云端只调用一次。
- 云端是 `POST https://api.deepseek.com/chat/completions`，模型 `deepseek-flash`，`Authorization: Bearer`。请求设置 `response_format.type=json_object`，`thinking.type=disabled`，让正文直接是命令 JSON。密钥来自本机 `local.properties` 的 `deepseek.apiKey`，经 BuildConfig / 不入库的 xcconfig 注入。这个地址在无代理网络下返回认证错误 JSON，不依赖 VPN。
- 用户确认后才执行。`resolveActivity` 失败或 iOS 打不开 URL 时，留下原命令和文案「当前系统无法执行」。
- 拖拽阈值是 8dp。超过阈值算拖拽，否则算点击。图标只在 `SharedFeatureScreen` 内拖，不申请系统悬浮窗。
- 工程 `minSdk` 保持 24，iOS 部署目标保持 15.3。ML Kit 与 Apple Foundation Models 在运行时判断系统版本，版本不够则该档 `prepare` 返回 false。
- 测试命令使用 `./gradlew :shared:testDebugUnitTest --tests <全类名>`。

---

### Task 1: 命令解析

**Files:**
- Create: `shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/OsCommand.kt`
- Create: `shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/CommandParsers.kt`
- Test: `shared/src/commonTest/kotlin/com/example/kmpdemo/assistant/CommandParsersTest.kt`

**Interfaces:**
- Consumes: 无
- Produces: `OsCommand`, `CommandParameter`, `LocalInterpret`, `parseGemmaCommand`, `parseFunctionCall`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class CommandParsersTest {
    @Test
    fun gemmaJsonBecomesCommand() {
        val raw = """
            {"needsReasoning":false,"command":"android.intent.action.SEND","parameters":{"android.intent.extra.TEXT":"你好"}}
        """.trimIndent()
        val parsed = parseGemmaCommand(raw)
        val ready = assertIs<LocalInterpret.CommandReady>(parsed)
        assertEquals("android.intent.action.SEND", ready.command.command)
        assertEquals(
            CommandParameter.Text("你好"),
            ready.command.parameters["android.intent.extra.TEXT"],
        )
    }

    @Test
    fun gemmaNeedsReasoningIgnoresCommand() {
        val raw = """{"needsReasoning":true,"command":"share","parameters":{}}"""
        assertEquals(LocalInterpret.NeedsReasoning, parseGemmaCommand(raw))
    }

    @Test
    fun gemmaEmptyCommandIsUnparseable() {
        assertIs<LocalInterpret.Unparseable>(
            parseGemmaCommand("""{"needsReasoning":false,"command":"","parameters":{}}"""),
        )
    }

    @Test
    fun gemmaNumberAndBoolParameters() {
        val raw = """
            {"needsReasoning":false,"command":"android.intent.action.SET_ALARM","parameters":{"android.intent.extra.alarm.HOUR":7,"android.intent.extra.alarm.SKIP_UI":true}}
        """.trimIndent()
        val ready = assertIs<LocalInterpret.CommandReady>(parseGemmaCommand(raw))
        assertEquals(CommandParameter.Number(7.0), ready.command.parameters["android.intent.extra.alarm.HOUR"])
        assertEquals(CommandParameter.Bool(true), ready.command.parameters["android.intent.extra.alarm.SKIP_UI"])
    }

    @Test
    fun functionNameBecomesCommand() {
        val raw = """{"name":"share","arguments":{"text":"测试"}}"""
        val ready = assertIs<LocalInterpret.CommandReady>(parseFunctionCall(raw))
        assertEquals("share", ready.command.command)
        assertEquals(CommandParameter.Text("测试"), ready.command.parameters["text"])
    }

    @Test
    fun blankFunctionNameNeedsReasoning() {
        assertEquals(
            LocalInterpret.NeedsReasoning,
            parseFunctionCall("""{"name":"","arguments":{}}"""),
        )
    }

    @Test
    fun malformedJsonIsUnparseable() {
        assertIs<LocalInterpret.Unparseable>(parseGemmaCommand("不是 json"))
        assertIs<LocalInterpret.Unparseable>(parseFunctionCall("{"))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.CommandParsersTest`

Expected: FAIL，编译错误 `Unresolved reference 'parseGemmaCommand'`。

- [ ] **Step 3: Write minimal implementation**

`OsCommand.kt`：

```kotlin
package com.example.kmpdemo.assistant

data class OsCommand(
    val command: String,
    val parameters: Map<String, CommandParameter> = emptyMap(),
)

sealed interface CommandParameter {
    data class Text(val value: String) : CommandParameter
    data class Number(val value: Double) : CommandParameter
    data class Bool(val value: Boolean) : CommandParameter
}

sealed interface LocalInterpret {
    data class CommandReady(val command: OsCommand) : LocalInterpret
    data object NeedsReasoning : LocalInterpret
    data class Unparseable(val raw: String) : LocalInterpret
}
```

`CommandParsers.kt`：

```kotlin
package com.example.kmpdemo.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val json = Json { ignoreUnknownKeys = true }

fun parseGemmaCommand(raw: String): LocalInterpret {
    val obj = raw.toJsonObject() ?: return LocalInterpret.Unparseable(raw)
    val needsReasoning = obj.boolean("needsReasoning") == true
    if (needsReasoning) return LocalInterpret.NeedsReasoning
    val command = obj.string("command").orEmpty()
    if (command.isBlank()) return LocalInterpret.Unparseable(raw)
    return LocalInterpret.CommandReady(OsCommand(command, obj.parameters("parameters")))
}

fun parseFunctionCall(raw: String): LocalInterpret {
    val obj = raw.toJsonObject() ?: return LocalInterpret.Unparseable(raw)
    val name = obj.string("name").orEmpty()
    if (name.isBlank()) return LocalInterpret.NeedsReasoning
    return LocalInterpret.CommandReady(OsCommand(name, obj.parameters("arguments")))
}

private fun String.toJsonObject(): JsonObject? =
    runCatching { json.parseToJsonElement(this).jsonObject }.getOrNull()

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.boolean(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.parameters(key: String): Map<String, CommandParameter> {
    val obj = this[key] as? JsonObject ?: return emptyMap()
    return obj.mapValues { (_, value) ->
        val primitive = value as? JsonPrimitive ?: return@mapValues CommandParameter.Text(value.toString())
        when {
            primitive.booleanOrNull != null -> CommandParameter.Bool(primitive.booleanOrNull == true)
            primitive.doubleOrNull != null && primitive.contentOrNull?.toDoubleOrNull() != null &&
                primitive.contentOrNull?.toIntOrNull() == null && primitive.contentOrNull?.contains('.') == true ->
                CommandParameter.Number(primitive.doubleOrNull ?: 0.0)
            primitive.doubleOrNull != null && primitive.isString.not() ->
                CommandParameter.Number(primitive.doubleOrNull ?: 0.0)
            else -> CommandParameter.Text(primitive.content)
        }
    }
}
```

修正数字判断，避免把字符串 `"7"` 当成数字。把 `parameters()` 换成：

```kotlin
private fun JsonObject.parameters(key: String): Map<String, CommandParameter> {
    val obj = this[key] as? JsonObject ?: return emptyMap()
    return obj.mapValues { (_, value) ->
        val primitive = value as? JsonPrimitive
            ?: return@mapValues CommandParameter.Text(value.toString())
        if (primitive.isString) return@mapValues CommandParameter.Text(primitive.content)
        primitive.booleanOrNull?.let { return@mapValues CommandParameter.Bool(it) }
        primitive.doubleOrNull?.let { return@mapValues CommandParameter.Number(it) }
        CommandParameter.Text(primitive.content)
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.CommandParsersTest`

Expected: PASS，7 tests。

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/example/kmpdemo/assistant shared/src/commonTest/kotlin/com/example/kmpdemo/assistant/CommandParsersTest.kt
git commit -m "$(cat <<'EOF'
Add parsers for on-device command JSON.

EOF
)"
```

### Task 2: 拖拽阈值和对话状态

**Files:**
- Create: `shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/AssistantUi.kt`
- Test: `shared/src/commonTest/kotlin/com/example/kmpdemo/assistant/AssistantUiTest.kt`

**Interfaces:**
- Consumes: `OsCommand`, `PrepareResult` 在本任务内定义；`TurnResult` 在本任务内定义
- Produces: `classifyPointer`, `PointerAction`, `AssistantUiState`, `AssistantEvent`, `reduceAssistant`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AssistantUiTest {
    @Test
    fun movementWithinThresholdIsTap() {
        assertEquals(PointerAction.Tap, classifyPointer(distancePx = 7.9f, thresholdPx = 8f))
    }

    @Test
    fun movementBeyondThresholdIsDrag() {
        assertEquals(PointerAction.Drag, classifyPointer(distancePx = 8f, thresholdPx = 8f))
    }

    @Test
    fun tapOpensConversationWhilePreparing() {
        val next = reduceAssistant(AssistantUiState(), AssistantEvent.IconTap)
        assertTrue(next.conversationOpen)
        assertFalse(next.inputEnabled)
    }

    @Test
    fun readyModelEnablesInput() {
        val next = reduceAssistant(
            AssistantUiState(conversationOpen = true),
            AssistantEvent.Prepared(PrepareResult.Ready(ModelTier.Gemma1B)),
        )
        assertTrue(next.inputEnabled)
        assertEquals(ModelTier.Gemma1B, (next.prepare as PrepareResult.Ready).tier)
    }

    @Test
    fun unavailableKeepsInputDisabled() {
        val next = reduceAssistant(
            AssistantUiState(conversationOpen = true),
            AssistantEvent.Prepared(PrepareResult.Unavailable),
        )
        assertFalse(next.inputEnabled)
    }

    @Test
    fun confirmMarksProposedCommand() {
        val command = OsCommand("share", mapOf("text" to CommandParameter.Text("a")))
        val start = AssistantUiState(
            conversationOpen = true,
            prepare = PrepareResult.Ready(ModelTier.Gemma1B),
            turn = TurnResult.Proposed(command, TurnSource.Local(ModelTier.Gemma1B)),
        )
        val next = reduceAssistant(start, AssistantEvent.Confirm)
        assertEquals(command, assertIs<TurnResult.Confirmed>(next.turn).command)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.AssistantUiTest`

Expected: FAIL，`Unresolved reference 'classifyPointer'`。

- [ ] **Step 3: Write minimal implementation**

```kotlin
package com.example.kmpdemo.assistant

enum class ModelTier { System, Gemma1B, FunctionGemma }

sealed interface PrepareResult {
    data class Ready(val tier: ModelTier) : PrepareResult
    data object Unavailable : PrepareResult
}

sealed interface TurnSource {
    data class Local(val tier: ModelTier) : TurnSource
    data object Cloud : TurnSource
}

sealed interface TurnResult {
    data class Proposed(val command: OsCommand, val source: TurnSource) : TurnResult
    data class Confirmed(val command: OsCommand) : TurnResult
    data class Failed(val message: String) : TurnResult
    data object Unavailable : TurnResult
}

enum class PointerAction { Tap, Drag }

fun classifyPointer(distancePx: Float, thresholdPx: Float): PointerAction =
    if (distancePx >= thresholdPx) PointerAction.Drag else PointerAction.Tap

data class AssistantUiState(
    val prepare: PrepareResult? = null,
    val conversationOpen: Boolean = false,
    val draft: String = "",
    val turn: TurnResult? = null,
    val iconX: Float = 24f,
    val iconY: Float = 240f,
) {
    val inputEnabled: Boolean get() = prepare is PrepareResult.Ready
}

sealed interface AssistantEvent {
    data object IconTap : AssistantEvent
    data class IconMoved(val x: Float, val y: Float) : AssistantEvent
    data object CloseConversation : AssistantEvent
    data class DraftChanged(val text: String) : AssistantEvent
    data class Prepared(val result: PrepareResult) : AssistantEvent
    data class TurnArrived(val result: TurnResult) : AssistantEvent
    data object Confirm : AssistantEvent
}

fun reduceAssistant(state: AssistantUiState, event: AssistantEvent): AssistantUiState =
    when (event) {
        AssistantEvent.IconTap -> state.copy(conversationOpen = true)
        is AssistantEvent.IconMoved -> state.copy(iconX = event.x, iconY = event.y)
        AssistantEvent.CloseConversation -> state.copy(conversationOpen = false, draft = "", turn = null)
        is AssistantEvent.DraftChanged -> state.copy(draft = event.text)
        is AssistantEvent.Prepared -> state.copy(prepare = event.result)
        is AssistantEvent.TurnArrived -> state.copy(turn = event.result)
        AssistantEvent.Confirm -> {
            val proposed = state.turn as? TurnResult.Proposed ?: return state
            state.copy(turn = TurnResult.Confirmed(proposed.command))
        }
    }
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.AssistantUiTest`

Expected: PASS。

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/AssistantUi.kt shared/src/commonTest/kotlin/com/example/kmpdemo/assistant/AssistantUiTest.kt
git commit -m "$(cat <<'EOF'
Add assistant drag threshold and conversation state.

EOF
)"
```

### Task 3: 模型阶梯路由

**Files:**
- Create: `shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/CommandRouter.kt`
- Test: `shared/src/commonTest/kotlin/com/example/kmpdemo/assistant/CommandRouterTest.kt`

**Interfaces:**
- Consumes: `LocalInterpret`, `OsCommand`, `ModelTier`, `PrepareResult`, `TurnResult`, `TurnSource`
- Produces: `OnDeviceModel`, `CloudReasoner`, `DeviceOs`, `CommandRouter`, `CommandRouter.prepare`, `CommandRouter.interpret`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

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
```

测试文件顶部补上 fakes 和 `runTest`。`shared` 已依赖 `kotlinx-coroutines-core`，测试里使用 `kotlinx.coroutines.test.runTest`。若该类不在 core 工件中，把 `kotlinx-coroutines-test` 加到 `commonTest`：`implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")`。

```kotlin
private class FakeModel(
    override val tier: ModelTier,
    private val ready: Boolean,
    private val interpret: LocalInterpret,
) : OnDeviceModel {
    var prepareCalls = 0
    override suspend fun prepare(): Boolean {
        prepareCalls += 1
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
```

每个 `@Test` 函数体以 `kotlinx.coroutines.test.runTest { ... }` 包住。上面的 `= runTest` 改成这个调用。

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.CommandRouterTest`

Expected: FAIL，`Unresolved reference 'CommandRouter'`。

- [ ] **Step 3: Write minimal implementation**

```kotlin
package com.example.kmpdemo.assistant

enum class DeviceOs { Android, Ios }

interface OnDeviceModel {
    val tier: ModelTier
    suspend fun prepare(): Boolean
    suspend fun interpret(utterance: String): LocalInterpret
}

interface CloudReasoner {
    suspend fun complete(utterance: String, os: DeviceOs): OsCommand?
}

class CommandRouter(
    private val modelsInOrder: List<OnDeviceModel>,
    private val cloud: CloudReasoner,
    private val os: DeviceOs,
) {
    private var active: OnDeviceModel? = null

    suspend fun prepare(): PrepareResult {
        active = null
        for (model in modelsInOrder) {
            if (model.prepare()) {
                active = model
                return PrepareResult.Ready(model.tier)
            }
        }
        return PrepareResult.Unavailable
    }

    suspend fun interpret(utterance: String): TurnResult {
        val model = active ?: return TurnResult.Unavailable
        return when (val local = model.interpret(utterance)) {
            is LocalInterpret.CommandReady ->
                TurnResult.Proposed(local.command, TurnSource.Local(model.tier))
            LocalInterpret.NeedsReasoning, is LocalInterpret.Unparseable -> completeWithCloud(utterance)
        }
    }

    private suspend fun completeWithCloud(utterance: String): TurnResult {
        val command = cloud.complete(utterance, os)
            ?: return TurnResult.Failed("云端没有返回可执行命令")
        if (command.command.isBlank()) return TurnResult.Failed("云端没有返回可执行命令")
        return TurnResult.Proposed(command, TurnSource.Cloud)
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.CommandRouterTest`

Expected: PASS，6 tests。

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/CommandRouter.kt shared/src/commonTest/kotlin/com/example/kmpdemo/assistant/CommandRouterTest.kt shared/build.gradle.kts gradle/libs.versions.toml
git commit -m "$(cat <<'EOF'
Route assistant turns through one local model before the cloud.

EOF
)"
```

### Task 4: DeepSeek 请求与响应

**Files:**
- Create: `shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/DeepSeekCommandClient.kt`
- Test: `shared/src/commonTest/kotlin/com/example/kmpdemo/assistant/DeepSeekCommandClientTest.kt`

**Interfaces:**
- Consumes: `OsCommand`, `DeviceOs`, `parseGemmaCommand`
- Produces: `deepSeekRequestBody`, `parseDeepSeekResponse`, `DeepSeekCommandClient`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeepSeekCommandClientTest {
    @Test
    fun requestUsesDeepSeekFlashAndJsonObject() {
        val body = deepSeekRequestBody("设一个闹钟", DeviceOs.Android)
        assertTrue(body.contains("deepseek-flash"))
        assertTrue(body.contains("json_object"))
        assertTrue(body.contains("设一个闹钟"))
        assertTrue(body.contains("Android"))
        assertTrue(body.contains("\"type\":\"disabled\""))
    }

    @Test
    fun responseContentParsesToCommand() {
        val payload = """
            {"choices":[{"message":{"content":"{\"needsReasoning\":false,\"command\":\"share\",\"parameters\":{\"text\":\"hi\"}}"}}]}
        """.trimIndent()
        val command = parseDeepSeekResponse(payload)
        assertEquals("share", command?.command)
        assertEquals(CommandParameter.Text("hi"), command?.parameters?.get("text"))
    }

    @Test
    fun emptyChoicesReturnNull() {
        assertNull(parseDeepSeekResponse("""{"choices":[]}"""))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.DeepSeekCommandClientTest`

Expected: FAIL，`Unresolved reference 'deepSeekRequestBody'`。

- [ ] **Step 3: Write minimal implementation**

```kotlin
package com.example.kmpdemo.assistant

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val deepSeekJson = Json { ignoreUnknownKeys = true }

fun deepSeekRequestBody(utterance: String, os: DeviceOs): String {
    val osName = if (os == DeviceOs.Android) "Android" else "iOS"
    val instruction = """
        你是${osName}命令生成器。只输出一个 JSON 对象，不要 Markdown。
        形状固定为 {"needsReasoning":false,"command":"...","parameters":{}}。
        Android 的 command 必须是 Intent action。iOS 的 command 必须是 URL，或字符串 share。
        parameters 的值只能是字符串、数字或布尔值。
        用户的话：$utterance
    """.trimIndent()
    return """{"model":"deepseek-flash","messages":[{"role":"system","content":${jsonString(instruction)}}],"response_format":{"type":"json_object"},"thinking":{"type":"disabled"},"stream":false}"""
}

fun parseDeepSeekResponse(payload: String): OsCommand? {
    val root = runCatching { deepSeekJson.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return null
    val text = root["choices"]?.jsonArray?.firstOrNull()
        ?.jsonObject?.get("message")?.jsonObject
        ?.get("content")?.jsonPrimitive?.contentOrNull
        ?: return null
    return (parseGemmaCommand(text) as? LocalInterpret.CommandReady)?.command
}

class DeepSeekCommandClient(
    private val http: HttpClient,
    private val apiKey: () -> String?,
) : CloudReasoner {
    override suspend fun complete(utterance: String, os: DeviceOs): OsCommand? {
        val key = apiKey() ?: return null
        val response = http.post("https://api.deepseek.com/chat/completions") {
            header("Authorization", "Bearer $key")
            contentType(ContentType.Application.Json)
            setBody(deepSeekRequestBody(utterance, os))
        }
        return parseDeepSeekResponse(response.bodyAsText())
    }
}

private fun jsonString(value: String): String =
    buildString {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                else -> append(ch)
            }
        }
        append('"')
    }
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.DeepSeekCommandClientTest`

Expected: PASS。

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/DeepSeekCommandClient.kt shared/src/commonTest/kotlin/com/example/kmpdemo/assistant/DeepSeekCommandClientTest.kt
git commit -m "$(cat <<'EOF'
Build DeepSeek command requests from the same OS command schema.

EOF
)"
```

### Task 5: 构建前下载权重

**Files:**
- Create: `scripts/fetch-on-device-models.sh`
- Create: `shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/ModelFiles.kt`
- Test: `shared/src/commonTest/kotlin/com/example/kmpdemo/assistant/ModelFilesTest.kt`
- Modify: `.gitignore`

**Interfaces:**
- Consumes: Global Constraints 里的文件名和字节范围
- Produces: `ModelFileSpec`, `modelFileAccepted`, `BUNDLED_GEMMA_1B`, `BUNDLED_FUNCTION_GEMMA`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelFilesTest {
    @Test
    fun gemmaSizeWindowAcceptsCardSize() {
        assertTrue(modelFileAccepted(BUNDLED_GEMMA_1B, 584_000_000))
    }

    @Test
    fun gemmaRejectsTinyFile() {
        assertFalse(modelFileAccepted(BUNDLED_GEMMA_1B, 1024))
    }

    @Test
    fun functionGemmaRejectsNpuSizedStandIn() {
        assertFalse(modelFileAccepted(BUNDLED_FUNCTION_GEMMA, 50_000_000))
    }

    @Test
    fun functionGemmaAcceptsMobileActionsSize() {
        assertTrue(modelFileAccepted(BUNDLED_FUNCTION_GEMMA, 289_000_000))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.ModelFilesTest`

Expected: FAIL，`Unresolved reference 'modelFileAccepted'`。

- [ ] **Step 3: Write minimal implementation**

```kotlin
package com.example.kmpdemo.assistant

data class ModelFileSpec(
    val fileName: String,
    val minBytes: Long,
    val maxBytes: Long,
)

val BUNDLED_GEMMA_1B = ModelFileSpec(
    fileName = "gemma3-1b-it-int4.litertlm",
    minBytes = 560_000_000,
    maxBytes = 620_000_000,
)

val BUNDLED_FUNCTION_GEMMA = ModelFileSpec(
    fileName = "mobile-actions_q8_ekv1024.litertlm",
    minBytes = 250_000_000,
    maxBytes = 340_000_000,
)

fun modelFileAccepted(spec: ModelFileSpec, sizeBytes: Long): Boolean =
    sizeBytes in spec.minBytes..spec.maxBytes
```

`scripts/fetch-on-device-models.sh`：

```bash
#!/bin/sh
set -eu
root=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
dest="$root/models"
mkdir -p "$dest"
fetch() {
  name="$1"
  url="$2"
  min="$3"
  max="$4"
  out="$dest/$name"
  curl -fL --retry 3 -o "$out" "$url"
  size=$(wc -c < "$out" | tr -d ' ')
  if [ "$size" -lt "$min" ] || [ "$size" -gt "$max" ]; then
    echo "$name size $size is outside $min..$max" >&2
    exit 1
  fi
}
fetch gemma3-1b-it-int4.litertlm \
  "https://huggingface.co/aoiandroid/cription-agent-models/resolve/main/gemma3-1b-it-int4.litertlm" \
  560000000 620000000
fetch mobile-actions_q8_ekv1024.litertlm \
  "https://huggingface.co/litert-community/functiongemma-mobile-actions_q8_ekv1024.litertlm/resolve/main/mobile-actions_q8_ekv1024.litertlm" \
  250000000 340000000
```

`.gitignore` 追加：

```
models/*.litertlm
```

`chmod +x scripts/fetch-on-device-models.sh`。不要在这个任务里执行下载。

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.ModelFilesTest`

Expected: PASS。再跑 `sh -n scripts/fetch-on-device-models.sh`，Expected: 无输出，退出码 0。

- [ ] **Step 5: Commit**

```bash
git add scripts/fetch-on-device-models.sh shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/ModelFiles.kt shared/src/commonTest/kotlin/com/example/kmpdemo/assistant/ModelFilesTest.kt .gitignore
git commit -m "$(cat <<'EOF'
Fetch on-device models before the build instead of at runtime.

EOF
)"
```

### Task 6: Android 解包、执行和 LiteRT 准备

**Files:**
- Create: `shared/src/androidMain/kotlin/com/example/kmpdemo/assistant/AndroidCommandExecutor.kt`
- Create: `shared/src/androidMain/kotlin/com/example/kmpdemo/assistant/AndroidOnDeviceModels.kt`
- Modify: `gradle/libs.versions.toml`
- Modify: `shared/build.gradle.kts`
- Modify: `androidApp/build.gradle.kts`
- Modify: `androidApp/src/main/AndroidManifest.xml`（若已有 `<application>`，只追加两条 `uses-native-library`）
- Test: `shared/src/androidUnitTest/kotlin/com/example/kmpdemo/assistant/AndroidCommandExecutorTest.kt`

**Interfaces:**
- Consumes: `OsCommand`, `CommandParameter`, `BUNDLED_GEMMA_1B`, `BUNDLED_FUNCTION_GEMMA`, `modelFileAccepted`, `OnDeviceModel`, `parseGemmaCommand`, `parseFunctionCall`
- Produces: `executeAndroidCommand`, `unpackBundledModel`, `GemmaOnDeviceModel`, `FunctionGemmaOnDeviceModel`, `MlKitSystemModel`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.example.kmpdemo.assistant

import android.content.Intent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.robolectric.RobolectricTestRunner
import org.junit.runner.RunWith

@RunWith(RobolectricTestRunner::class)
class AndroidCommandExecutorTest {
    @Test
    fun sendIntentCarriesTextExtra() {
        val command = OsCommand(
            "android.intent.action.SEND",
            mapOf("android.intent.extra.TEXT" to CommandParameter.Text("你好")),
        )
        val intent = command.toAndroidIntent()
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("你好", intent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("text/plain", intent.type)
    }

    @Test
    fun alarmHourIsIntExtra() {
        val command = OsCommand(
            "android.intent.action.SET_ALARM",
            mapOf("android.intent.extra.alarm.HOUR" to CommandParameter.Number(7.0)),
        )
        val intent = command.toAndroidIntent()
        assertEquals(7, intent.getIntExtra("android.intent.extra.alarm.HOUR", -1))
    }

    @Test
    fun blankCommandReturnsNull() {
        assertNull(OsCommand("").toAndroidIntentOrNull())
    }
}
```

现有 Android 测试没有 Robolectric。不要引入 Robolectric。把测试改成不启动 Android 框架的纯映射，放在 `commonTest` 不可行，因为 `Intent` 是 Android 类。改为在 `androidUnitTest` 里只测一个不依赖 `Intent` 的打包函数，真正的 `Intent` 组装用 `android.content.Intent` 且 `testOptions.unitTests.isReturnDefaultValues = true` 已经打开。`Intent` 在 unit test 里会返回默认值，`getStringExtra` 可能是 null。所以测试只断言我们自己的 `AndroidIntentSpec`：

```kotlin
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
    fun blankActionIsNull() {
        assertNull(OsCommand("  ").toIntentSpec())
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.AndroidCommandExecutorTest`

Expected: FAIL，`Unresolved reference 'toIntentSpec'`。

- [ ] **Step 3: Write minimal implementation**

`AndroidCommandExecutor.kt`：

```kotlin
package com.example.kmpdemo.assistant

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
    return try {
        context.startActivity(intent)
        null
    } catch (_: ActivityNotFoundException) {
        "当前系统无法执行"
    }
}
```

`AndroidOnDeviceModels.kt` 里的准备流程：

```kotlin
package com.example.kmpdemo.assistant

import android.content.Context
import android.os.Build
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.mlkit.genai.prompt.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import java.io.File

fun unpackBundledModel(context: Context, spec: ModelFileSpec): File? {
    val out = File(context.filesDir, spec.fileName)
    if (!modelFileAccepted(spec, out.length())) {
        context.assets.open(spec.fileName).use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        }
    }
    return out.takeIf { modelFileAccepted(spec, it.length()) }
}

internal class LiteRtModel(
    override val tier: ModelTier,
    private val context: Context,
    private val spec: ModelFileSpec,
    private val parse: (String) -> LocalInterpret,
) : OnDeviceModel {
    private var engine: Engine? = null

    override suspend fun prepare(): Boolean {
        val file = unpackBundledModel(context, spec) ?: return false
        val created = Engine(
            EngineConfig(
                modelPath = file.absolutePath,
                backend = Backend.CPU(),
                cacheDir = context.cacheDir.absolutePath,
            ),
        )
        val initialized = runCatching { created.initialize() }.isSuccess
        if (!initialized) {
            created.close()
            return false
        }
        engine = created
        val probe = interpret(PROBE_UTTERANCE)
        val ready = probe is LocalInterpret.CommandReady && probe.command.command.isNotBlank()
        if (!ready) {
            created.close()
            engine = null
        }
        return ready
    }

    override suspend fun interpret(utterance: String): LocalInterpret {
        val current = engine ?: return LocalInterpret.Unparseable("")
        val raw = runCatching {
            current.createConversation().use { conversation ->
                conversation.sendMessage(utterance).toString()
            }
        }.getOrElse { return LocalInterpret.Unparseable(it.message.orEmpty()) }
        return parse(raw)
    }
}

class GemmaOnDeviceModel(context: Context) : OnDeviceModel by LiteRtModel(
    ModelTier.Gemma1B,
    context,
    BUNDLED_GEMMA_1B,
    ::parseGemmaCommand,
)

class FunctionGemmaOnDeviceModel(context: Context) : OnDeviceModel by LiteRtModel(
    ModelTier.FunctionGemma,
    context,
    BUNDLED_FUNCTION_GEMMA,
    ::parseFunctionCall,
)

class MlKitSystemModel : OnDeviceModel {
    override val tier = ModelTier.System
    private var client: com.google.mlkit.genai.prompt.GenerativeModel? = null

    override suspend fun prepare(): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val model = Generation.getClient()
        val status = model.checkStatus()
        if (status != FeatureStatus.AVAILABLE) return false
        client = model
        return interpret(PROBE_UTTERANCE) is LocalInterpret.CommandReady
    }

    override suspend fun interpret(utterance: String): LocalInterpret {
        val model = client ?: return LocalInterpret.Unparseable("")
        val text = runCatching { model.generateContent(utterance).candidates.first().text }.getOrNull()
            ?: return LocalInterpret.Unparseable("")
        return parseGemmaCommand(text)
    }
}

const val PROBE_UTTERANCE = "把内容测试分享出去"
```

`sendMessage` 在 LiteRT-LM 0.18.0 返回 `Message`。`interpret` 使用该对象的 `toString()`。若编译器显示文本在别的属性上，只改这一处取值，解析函数仍然是构造时传入的 `parse`。

`libs.versions.toml` 增加：

```toml
litertlm = "0.18.0"
mlkit-genai-prompt = "1.0.0"
```

```toml
litertlm-android = { module = "com.google.ai.edge.litertlm:litertlm-android", version.ref = "litertlm" }
mlkit-genai-prompt = { module = "com.google.mlkit:genai-prompt", version.ref = "mlkit-genai-prompt" }
```

`shared/build.gradle.kts` 的 `androidMain.dependencies` 增加这两条 `implementation`。`android` 块增加：

```kotlin
sourceSets.getByName("main").assets.srcDir(rootProject.layout.projectDirectory.dir("models"))
```

只把两个 `.litertlm` 打进 assets。在 `android.packaging` 不压缩 litertlm：

```kotlin
androidResources {
    noCompress += "litertlm"
}
```

`AndroidManifest.xml` 的 `<application>` 内：

```xml
<uses-native-library android:name="libvndksupport.so" android:required="false"/>
<uses-native-library android:name="libOpenCL.so" android:required="false"/>
```

ML Kit 依赖如果把合并后的 minSdk 抬到 26，在 `androidApp/src/main/AndroidManifest.xml` 的 `<manifest>` 上加 `xmlns:tools="http://schemas.android.com/tools"` 和：

```xml
<uses-sdk tools:overrideLibrary="com.google.mlkit.genai.prompt" />
```

不要修改 `minSdk = 24`。

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.AndroidCommandExecutorTest`

Expected: PASS。没有 `models/*.litertlm` 时不要跑设备安装。

- [ ] **Step 5: Commit**

```bash
git add gradle/libs.versions.toml shared/build.gradle.kts shared/src/androidMain/kotlin/com/example/kmpdemo/assistant shared/src/androidUnitTest/kotlin/com/example/kmpdemo/assistant androidApp/src/main/AndroidManifest.xml
git commit -m "$(cat <<'EOF'
Load bundled LiteRT models on Android and map commands to intents.

EOF
)"
```

### Task 7: iOS 引擎桥和系统模型

**Files:**
- Create: `shared/src/iosMain/kotlin/com/example/kmpdemo/assistant/IosAssistantBridge.kt`
- Create: `iosApp/iosApp/AssistantEngine.swift`
- Create: `iosHost/iosApp/AssistantEngine.swift`
- Modify: `iosApp/iosApp/ContentView.swift`
- Modify: `iosHost/iosApp/ContentView.swift`

**Interfaces:**
- Consumes: `OnDeviceModel`, `parseGemmaCommand`, `parseFunctionCall`, `BUNDLED_GEMMA_1B`, `BUNDLED_FUNCTION_GEMMA`, `PROBE_UTTERANCE`
- Produces: `installIosAssistantEngine`, `IosGemmaModel`, `IosFunctionGemmaModel`, `IosSystemModel`

- [ ] **Step 1: Write the failing test**

把桥的选择逻辑放进 common，已有测试不能覆盖 Swift。在 `ModelFilesTest.kt` 追加一个纯函数测试，约束 iOS 命令执行分类：

```kotlin
@Test
fun iosShareIsNotAUrl() {
    assertEquals(IosExecution.Share, classifyIosCommand(OsCommand("share")))
}

@Test
fun iosUrlStaysUrl() {
    assertEquals(IosExecution.OpenUrl("https://example.com"), classifyIosCommand(OsCommand("https://example.com")))
}

@Test
fun iosBlankIsRejected() {
    assertEquals(IosExecution.Rejected, classifyIosCommand(OsCommand(" ")))
}
```

`IosExecution` 放在 `shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/IosExecution.kt`。

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.ModelFilesTest`

Expected: FAIL，`Unresolved reference 'classifyIosCommand'`。

- [ ] **Step 3: Write minimal implementation**

```kotlin
package com.example.kmpdemo.assistant

sealed interface IosExecution {
    data object Share : IosExecution
    data class OpenUrl(val url: String) : IosExecution
    data object Rejected : IosExecution
}

fun classifyIosCommand(command: OsCommand): IosExecution {
    val value = command.command.trim()
    return when {
        value.isEmpty() -> IosExecution.Rejected
        value == "share" -> IosExecution.Share
        value.startsWith("http://") || value.startsWith("https://") -> IosExecution.OpenUrl(value)
        else -> IosExecution.Rejected
    }
}
```

`IosAssistantBridge.kt`：

```kotlin
package com.example.kmpdemo.assistant

interface IosAssistantEngine {
    fun prepare(fileName: String): Boolean
    fun complete(utterance: String): String
    fun systemAvailable(): Boolean
    fun systemComplete(utterance: String): String
    fun execute(command: String, text: String): String
}

private var engine: IosAssistantEngine? = null

fun installIosAssistantEngine(value: IosAssistantEngine) {
    engine = value
}

fun clearIosAssistantEngine() {
    engine = null
}

class IosBundledModel(
    override val tier: ModelTier,
    private val fileName: String,
    private val parse: (String) -> LocalInterpret,
) : OnDeviceModel {
    override suspend fun prepare(): Boolean {
        val current = engine ?: return false
        if (!current.prepare(fileName)) return false
        return interpret(PROBE_UTTERANCE) is LocalInterpret.CommandReady
    }

    override suspend fun interpret(utterance: String): LocalInterpret {
        val current = engine ?: return LocalInterpret.Unparseable("")
        return parse(current.complete(utterance))
    }
}

class IosSystemModel : OnDeviceModel {
    override val tier = ModelTier.System
    override suspend fun prepare(): Boolean {
        val current = engine ?: return false
        if (!current.systemAvailable()) return false
        return interpret(PROBE_UTTERANCE) is LocalInterpret.CommandReady
    }
    override suspend fun interpret(utterance: String): LocalInterpret {
        val current = engine ?: return LocalInterpret.Unparseable("")
        return parseGemmaCommand(current.systemComplete(utterance))
    }
}
```

`AssistantEngine.swift`（两个 iOS 工程各放一份相同文件）。在 Xcode 里把该文件加进对应 target，并把 Swift Package `https://github.com/google-ai-edge/LiteRT-LM` from `0.12.0` 的产品 `LiteRTLM` 加到该 target。Build Phase「Copy Bundle Resources」加入 `models/gemma3-1b-it-int4.litertlm` 和 `models/mobile-actions_q8_ekv1024.litertlm`。

```swift
import Foundation
import UIKit
import Shared
import LiteRTLM

final class BundledAssistantEngine: NSObject, IosAssistantEngine {
    private var engine: Engine?

    func prepare(fileName: String) -> Bool {
        guard let path = Bundle.main.path(forResource: (fileName as NSString).deletingPathExtension, ofType: "litertlm") else {
            return false
        }
        do {
            let config = try EngineConfig(modelPath: path, backend: .cpu(), cacheDir: NSTemporaryDirectory())
            let created = Engine(engineConfig: config)
            try awaitInitialize(created)
            engine = created
            return true
        } catch {
            return false
        }
    }

    func complete(utterance: String) -> String {
        guard let engine else { return "" }
        do {
            let conversation = try awaitCreate(engine)
            let response = try awaitSend(conversation, utterance)
            return response
        } catch {
            return ""
        }
    }

    func systemAvailable() -> Bool {
        if #available(iOS 26.0, *) {
            return SystemLanguageModel.default.isAvailable
        }
        return false
    }

    func systemComplete(utterance: String) -> String {
        if #available(iOS 26.0, *), SystemLanguageModel.default.isAvailable {
            return awaitSystem(utterance)
        }
        return ""
    }

    func execute(command: String, text: String) -> String {
        let kind = IosExecutionKt.classifyIosCommand(command: OsCommand(command: command, parameters: [:]))
        if kind is IosExecutionShare {
            return presentShare(text: text) ? "" : "当前系统无法执行"
        }
        if let open = kind as? IosExecutionOpenUrl {
            guard let destination = URL(string: open.url) else { return "当前系统无法执行" }
            UIApplication.shared.open(destination)
            return ""
        }
        return "当前系统无法执行"
    }

    private func presentShare(text: String) -> Bool {
        let controller = UIActivityViewController(activityItems: [text], applicationActivities: nil)
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene,
              let root = scene.windows.first?.rootViewController else {
            return false
        }
        root.present(controller, animated: true)
        return true
    }
}
```

Swift 桥协议由 Kotlin/Native 导出后，方法名以生成的 `IosAssistantEngine` 为准。`awaitInitialize`、`awaitCreate`、`awaitSend`、`awaitSystem` 用 `Task` 同步等 LiteRT 的 `async` 方法，避免把 async 直接标进 Kotlin 接口。Foundation Models 使用 `LanguageModelSession().respond(to:)`。部署目标保持 15.3，`SystemLanguageModel` 必须放在 `if #available(iOS 26.0, *)` 里。

`ContentView.swift` 的 `init` 里，在 `installHostContext` 之后调用：

```swift
IosAssistantBridgeKt.installIosAssistantEngine(value: BundledAssistantEngine())
```

`onDisappear` / `onDismiss` 里调用 `IosAssistantBridgeKt.clearIosAssistantEngine()`。

`execute` 已在 `IosAssistantEngine` 上。Swift 调用 `IosExecutionKt.classifyIosCommand`。`Share` 用当前窗口的 `UIActivityViewController` 分享 `text`；`OpenUrl` 用 `UIApplication.shared.open`；`Rejected` 返回「当前系统无法执行」。成功返回空字符串。Kotlin 导出的参数名以生成头文件为准，Swift 侧按该头文件实现协议，不要另起一套方法名。

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.ModelFilesTest`

Expected: PASS。Swift 文件要能被对应 target 编译；没有模型文件时，`prepare` 返回 false，不在这个任务里跑模拟器。

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/IosExecution.kt shared/src/commonTest/kotlin/com/example/kmpdemo/assistant/ModelFilesTest.kt shared/src/iosMain/kotlin/com/example/kmpdemo/assistant iosApp/iosApp iosHost/iosApp
git commit -m "$(cat <<'EOF'
Bridge iOS LiteRT and system models back into the shared router.

EOF
)"
```

### Task 8: 共享页图标、对话层和宿主密钥

**Files:**
- Create: `shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/AssistantOverlay.kt`
- Modify: `shared/src/commonMain/kotlin/com/example/kmpdemo/ui/SharedFeatureScreen.kt`
- Modify: `androidApp/build.gradle.kts`
- Modify: `androidApp/src/main/kotlin/com/example/kmpdemo/MainActivity.kt`
- Modify: `androidHost/build.gradle.kts`
- Modify: `androidHost/src/main/kotlin/com/example/kmpdemo/host/HostActivity.kt`
- Modify: `shared/src/androidMain/kotlin/com/example/kmpdemo/ui/SharedFeatureActivity.kt`
- Modify: `iosApp/iosApp/ContentView.swift`
- Modify: `iosHost/iosApp/ContentView.swift`

**Interfaces:**
- Consumes: `AssistantUiState`, `reduceAssistant`, `CommandRouter`, `DeepSeekCommandClient`, `MlKitSystemModel`, `GemmaOnDeviceModel`, `FunctionGemmaOnDeviceModel`, `IosSystemModel`, `IosBundledModel`, `executeAndroidCommand`
- Produces: `AssistantOverlay`, `CloudAccess`

- [ ] **Step 1: Write the failing test**

在 `AssistantUiTest` 追加：

```kotlin
@Test
fun closeConversationClearsDraftAndTurn() {
    val start = AssistantUiState(
        conversationOpen = true,
        draft = "你好",
        turn = TurnResult.Failed("x"),
        prepare = PrepareResult.Ready(ModelTier.Gemma1B),
    )
    val next = reduceAssistant(start, AssistantEvent.CloseConversation)
    assertEquals(false, next.conversationOpen)
    assertEquals("", next.draft)
    assertEquals(null, next.turn)
    assertEquals(PrepareResult.Ready(ModelTier.Gemma1B), next.prepare)
}
```

- [ ] **Step 2: Run test to verify it fails**

如果 Task 2 的 `CloseConversation` 已经清 draft 和 turn，这个测试会直接 PASS。那就把断言改成尚未实现的行为：关闭对话保留 `prepare`，这个行为 Task 2 已实现，则此测试作为回归，先跑一遍确认 PASS，再改 UI。不要为了让它失败而删掉已通过的 reducer。

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.AssistantUiTest`

Expected: PASS，包含新用例。

- [ ] **Step 3: Write minimal implementation**

`CloudAccess.kt` 放在 `shared/src/commonMain/kotlin/com/example/kmpdemo/assistant/CloudAccess.kt`：

```kotlin
package com.example.kmpdemo.assistant

object CloudAccess {
    private var apiKey: String? = null
    fun install(apiKey: String) { this.apiKey = apiKey }
    fun current(): String? = apiKey?.takeIf { it.isNotBlank() }
    fun clear() { apiKey = null }
}
```

`AssistantOverlay.kt` 用 `Box` 叠在页面上。图标是 56.dp 的 `FloatingActionButton`，`offset` 使用 `state.iconX` / `state.iconY`。`pointerInput` 里累计位移，松手时调用 `classifyPointer`。阈值是 `with(density) { 8.dp.toPx() }`。拖拽时把坐标限制在父布局尺寸减去 56.dp。点击派发 `AssistantEvent.IconTap`。

对话层是全屏 `Surface`。未 `PrepareResult.Ready` 时显示「本地模型不可用」或「正在加载端侧模型」，`OutlinedTextField` 的 `enabled` 绑定 `state.inputEnabled`。Ready 时显示档位名。提交调用 `router.interpret(state.draft)`，结果派发 `TurnArrived`。`TurnResult.Proposed` 显示 command、parameters 和来源，按钮「确认执行」派发 `Confirm`。`Confirm` 之后：

- Android：`executeAndroidCommand`，非 null 的返回值派发 `TurnResult.Failed`。
- iOS：调用桥的 `execute`。

`LaunchedEffect(Unit)` 里 `router.prepare()` 后派发 `Prepared`。路由器按平台组装：

```kotlin
fun createAssistantRouter(os: DeviceOs, androidContext: Any? = null): CommandRouter
```

不要用 `Any`。改成 `expect fun createAssistantRouter(): CommandRouter`。

`androidMain` actual 使用 `android.app.Application` 的 `applicationContext`，模型顺序是 `MlKitSystemModel()`、`GemmaOnDeviceModel(context)`、`FunctionGemmaOnDeviceModel(context)`，云端是 `DeepSeekCommandClient(createAppHttpClient(), CloudAccess::current)`。

`iosMain` actual 顺序是 `IosSystemModel()`、`IosBundledModel(ModelTier.Gemma1B, BUNDLED_GEMMA_1B.fileName, ::parseGemmaCommand)`、`IosBundledModel(ModelTier.FunctionGemma, BUNDLED_FUNCTION_GEMMA.fileName, ::parseFunctionCall)`，同一个 `DeepSeekCommandClient`。

`SharedFeatureScreen` 的 `Scaffold` 内容外包一层 `Box`，原 `LazyColumn` 保持不动，`AssistantOverlay()` 作为后一个子节点。

Android 的 `local.properties` 读取放在 `androidApp/build.gradle.kts`：

```kotlin
import java.util.Properties
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
android {
    buildFeatures { buildConfig = true }
    defaultConfig {
        buildConfigField(
            "String",
            "DEEPSEEK_API_KEY",
            "\"${localProperties.getProperty("deepseek.apiKey", "")}\"",
        )
    }
}
```

`MainActivity.onCreate` 里 `CloudAccess.install(BuildConfig.DEEPSEEK_API_KEY)`。`androidHost` 同样从它自己的 `local.properties` 生成 `BuildConfig.DEEPSEEK_API_KEY`，在 `HostActivity` 打开共享页之前 install。`SharedFeatureActivity` 不读取密钥；密钥由打开它的宿主先 install。

iOS 两个 `ContentView.init` 读取 `Bundle.main.object(forInfoDictionaryKey: "DEEPSEEK_API_KEY") as? String`，非空则 `CloudAccess.shared.install(apiKey:)`。Info.plist 的值来自不入库的 `Config.xcconfig`：`DEEPSEEK_API_KEY=`。没有这个 key 时安装空字符串，云端调用返回 null，界面显示「云端没有返回可执行命令」。

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :shared:testDebugUnitTest --tests com.example.kmpdemo.assistant.*`

Expected: PASS。`SharedFeatureScreen` 仍显示原有 GitHub 动态、蓝牙摘要和店铺信息。

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/example/kmpdemo/assistant shared/src/commonMain/kotlin/com/example/kmpdemo/ui/SharedFeatureScreen.kt shared/src/androidMain/kotlin/com/example/kmpdemo/assistant shared/src/iosMain/kotlin/com/example/kmpdemo/assistant androidApp androidHost iosApp/iosApp/ContentView.swift iosHost/iosApp/ContentView.swift
git commit -m "$(cat <<'EOF'
Open the on-device assistant from a draggable icon on the shared screen.

EOF
)"
```

## Self-Review

- 规格里的共享页、拖拽图标、构建前下载、两档 `.litertlm`、系统模型优先、CPU 初始化、探针、路由次数、确认后执行、iOS `share` / URL、密钥不入库，分别落在 Task 2、5、6、7、3、4、8。
- 运行时没有模型下载请求。Android 只有 assets 到 `filesDir` 的本地复制。
- `CommandRouter.interpret` 在 `active == null` 时返回 `Unavailable` 且不调用 `CloudReasoner`。
- 类型名在各任务中保持为 `OsCommand`、`LocalInterpret`、`OnDeviceModel`、`CommandRouter`、`PrepareResult`、`TurnResult`。
