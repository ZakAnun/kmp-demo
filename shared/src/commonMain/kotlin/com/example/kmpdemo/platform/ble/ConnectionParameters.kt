package com.example.kmpdemo.platform.ble

/**
 * LL 连接参数，单位与 Core Spec Vol 6 Part B 4.5 一致：
 * interval 以 1.25 ms 计，supervision timeout 以 10 ms 计。
 */
data class ConnectionParameters(
    val intervalUnits: Int,
    val latency: Int,
    val supervisionTimeoutUnits: Int,
) {
    val intervalMs: Double get() = intervalUnits * 1.25
    val supervisionTimeoutMs: Int get() = supervisionTimeoutUnits * 10

    fun validate(): ConnectionCheck {
        if (intervalUnits !in 0x0006..0x0C80) {
            return ConnectionCheck(false, "interval 必须在 6..3200（7.5 ms..4 s）")
        }
        if (latency !in 0x0000..0x01F3) {
            return ConnectionCheck(false, "latency 必须在 0..499")
        }
        if (supervisionTimeoutUnits !in 0x000A..0x0C80) {
            return ConnectionCheck(false, "timeout 必须在 10..3200（100 ms..32 s）")
        }
        // timeoutMs > (1 + latency) * intervalMs * 2
        // 化成整数：4 * timeoutUnits > (1 + latency) * intervalUnits
        val lhs = 4L * supervisionTimeoutUnits
        val rhs = (1L + latency) * intervalUnits
        if (lhs <= rhs) {
            return ConnectionCheck(
                false,
                "timeout 必须大于 (1 + latency) × interval × 2",
            )
        }
        return ConnectionCheck(true, "interval ${intervalMs} ms，latency $latency，timeout ${supervisionTimeoutMs} ms")
    }
}

data class ConnectionCheck(val accepted: Boolean, val reason: String)
