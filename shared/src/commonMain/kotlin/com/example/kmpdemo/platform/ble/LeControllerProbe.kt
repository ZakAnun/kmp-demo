package com.example.kmpdemo.platform.ble

data class BleSighting(
    val name: String?,
    val address: String?,
    val rssi: Int?,
    val serviceUuids: List<String>,
    val manufacturer: String?,
    val summary: String,
)

data class LeControllerProbe(
    val supported: Boolean?,
    val poweredOn: Boolean?,
    val features: List<String>,
    val sightings: List<BleSighting>,
    val note: String,
) {
    companion object {
        fun notScanned(): LeControllerProbe = LeControllerProbe(
            supported = null,
            poweredOn = null,
            features = emptyList(),
            sightings = emptyList(),
            note = "尚未扫描。点「重读蓝牙」后以 Central 听周围的 ADV_IND",
        )

        fun failed(message: String?): LeControllerProbe = LeControllerProbe(
            supported = null,
            poweredOn = null,
            features = emptyList(),
            sightings = emptyList(),
            note = message ?: "控制器扫描失败",
        )
    }
}
