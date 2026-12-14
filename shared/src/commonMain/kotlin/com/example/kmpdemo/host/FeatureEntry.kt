package com.example.kmpdemo.host

/**
 * 共享功能**唯一正式入口**：向进程内会话槽位注入 [HostContext]。
 *
 * - 宿主在打开 CMP 前调用 [attach]；关闭共享页后 [clear]。
 * - Compose 侧通过 [SharedFeatureHostContent] 将槽位内容写入 [LocalHostContext]（非第二套传参）。
 *
 * @see SharedFeatureRuntime 进程内单槽实现
 * @see LocalHostContext Compose 树内读取
 */
object FeatureEntry {
    fun attach(host: HostContext) {
        SharedFeatureRuntime.install(host)
    }

    fun attach(config: FeatureLaunchConfig) {
        attach(SimpleHostContext(config.shopId, config.userId))
    }

    fun clear() {
        SharedFeatureRuntime.clear()
    }
}

/** 从 [HostContext] 还原启动配置，便于日志与 Nav 对齐。 */
val HostContext.launchConfig: FeatureLaunchConfig
    get() = FeatureLaunchConfig(shopId = shopId, userId = userId)
