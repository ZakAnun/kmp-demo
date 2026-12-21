package com.example.kmpdemo.platform.ble

/** LE 物理层。信道编号见 Core Spec Vol 6 Part B 1.4。 */
enum class LePhy(val label: String, val bitsPerSecond: Int) {
    LE_1M("LE 1M", 1_000_000),
    LE_2M("LE 2M", 2_000_000),
    LE_CODED_S2("LE Coded S=2", 500_000),
    LE_CODED_S8("LE Coded S=8", 125_000),
}

object LeChannels {
    val advertisingIndexes: List<Int> = listOf(37, 38, 39)

    /** Channel Index → RF Channel。广播 37/38/39 对应 RF 0/12/39。 */
    fun rfChannel(channelIndex: Int): Int = when (channelIndex) {
        37 -> 0
        38 -> 12
        39 -> 39
        in 0..10 -> channelIndex + 1
        in 11..36 -> channelIndex + 2
        else -> error("信道索引必须是 0..39")
    }

    fun frequencyMhz(channelIndex: Int): Int = 2402 + rfChannel(channelIndex) * 2

    fun describeAdvertising(): String = advertisingIndexes.joinToString("，") { index ->
        "$index → ${frequencyMhz(index)} MHz"
    }
}
