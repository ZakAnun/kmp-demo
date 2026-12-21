package com.example.kmpdemo.platform.ble

enum class LeAddressType(val code: Int, val label: String) {
    PUBLIC(0x00, "Public"),
    RANDOM(0x01, "Random"),
    PUBLIC_IDENTITY(0x02, "Public Identity"),
    RANDOM_IDENTITY(0x03, "Random Identity"),
    ;

    companion object {
        fun fromCode(code: Int): LeAddressType =
            entries.firstOrNull { it.code == code } ?: error("未知地址类型 $code")
    }
}

/** HCI LE Connection Complete（Event 0x3E / Subevent 0x01）。 */
data class HciLeConnectionComplete(
    val status: Int,
    val connectionHandle: Int,
    val central: Boolean,
    val peerAddressType: LeAddressType,
    val peerAddress: ByteArray,
    val parameters: ConnectionParameters,
    val centralClockAccuracy: Int,
)

object HciLe {
    const val EVENT_LE_META = 0x3E
    const val SUBEVENT_CONNECTION_COMPLETE = 0x01

    fun connectionComplete(event: HciLeConnectionComplete): ByteArray {
        require(event.peerAddress.size == 6) { "对端地址必须是 6 字节" }
        require(event.connectionHandle in 0..0x0EFF) { "连接句柄必须落在 12 bit 内" }
        val writer = LeWriter()
        writer.u8(EVENT_LE_META)
        writer.u8(19)
        writer.u8(SUBEVENT_CONNECTION_COMPLETE)
        writer.u8(event.status)
        writer.u16(event.connectionHandle)
        writer.u8(if (event.central) 0 else 1)
        writer.u8(event.peerAddressType.code)
        writer.bytes(event.peerAddress)
        writer.u16(event.parameters.intervalUnits)
        writer.u16(event.parameters.latency)
        writer.u16(event.parameters.supervisionTimeoutUnits)
        writer.u8(event.centralClockAccuracy)
        return writer.toByteArray()
    }

    fun parseConnectionComplete(bytes: ByteArray): HciLeConnectionComplete {
        val reader = LeReader(bytes)
        val code = reader.u8()
        val length = reader.u8()
        require(code == EVENT_LE_META && length == 19) { "不是 LE Connection Complete" }
        require(reader.u8() == SUBEVENT_CONNECTION_COMPLETE) { "子事件不是 Connection Complete" }
        val status = reader.u8()
        val handle = reader.u16() and 0x0FFF
        val central = reader.u8() == 0
        val addressType = LeAddressType.fromCode(reader.u8())
        val address = reader.bytes(6)
        val parameters = ConnectionParameters(reader.u16(), reader.u16(), reader.u16())
        val accuracy = reader.u8()
        return HciLeConnectionComplete(status, handle, central, addressType, address, parameters, accuracy)
    }
}

/** L2CAP Basic Header：Length + CID，后面是上层 PDU。 */
data class L2capFrame(val cid: Int, val payload: ByteArray)

object L2cap {
    const val CID_ATT = 0x0004
    const val CID_LE_SIGNALING = 0x0005
    const val CID_SMP = 0x0006

    fun frame(cid: Int, payload: ByteArray): ByteArray {
        val writer = LeWriter()
        writer.u16(payload.size)
        writer.u16(cid)
        writer.bytes(payload)
        return writer.toByteArray()
    }

    fun parse(bytes: ByteArray): L2capFrame {
        val reader = LeReader(bytes)
        val length = reader.u16()
        val cid = reader.u16()
        val payload = reader.bytes(length)
        return L2capFrame(cid, payload)
    }

    fun cidName(cid: Int): String = when (cid) {
        CID_ATT -> "ATT"
        CID_LE_SIGNALING -> "LE Signaling"
        CID_SMP -> "SMP"
        else -> "CID 0x${hex4(cid)}"
    }
}
