package com.example.kmpdemo.platform.ble

/** 传统广播 PDU 类型。Core Spec Vol 6 Part B 2.3。 */
object LegacyPduType {
    const val ADV_IND = 0x00
    const val ADV_DIRECT_IND = 0x01
    const val ADV_NONCONN_IND = 0x02
    const val SCAN_REQ = 0x03
    const val SCAN_RSP = 0x04
    const val CONNECT_IND = 0x05
    const val ADV_SCAN_IND = 0x06

    fun name(type: Int): String = when (type) {
        ADV_IND -> "ADV_IND"
        ADV_DIRECT_IND -> "ADV_DIRECT_IND"
        ADV_NONCONN_IND -> "ADV_NONCONN_IND"
        SCAN_REQ -> "SCAN_REQ"
        SCAN_RSP -> "SCAN_RSP"
        CONNECT_IND -> "CONNECT_IND"
        ADV_SCAN_IND -> "ADV_SCAN_IND"
        else -> "PDU 0x${hexByte(type)}"
    }
}

data class LegacyHeader(
    val pduType: Int,
    val payloadLength: Int,
    val txAddRandom: Boolean,
    val rxAddRandom: Boolean,
    val channelSelection2: Boolean,
)

data class ConnectInd(
    val header: LegacyHeader,
    val initiatorAddress: ByteArray,
    val advertiserAddress: ByteArray,
    val accessAddress: ByteArray,
    val crcInit: ByteArray,
    val winSize: Int,
    val winOffset: Int,
    val parameters: ConnectionParameters,
    val channelMap: ByteArray,
    val hop: Int,
    val sleepClockAccuracy: Int,
)

data class AdvInd(
    val header: LegacyHeader,
    val advertiserAddress: ByteArray,
    val advertisingData: ByteArray,
)

object LinkLayerPdu {
    fun header(
        pduType: Int,
        payloadLength: Int,
        txAddRandom: Boolean = false,
        rxAddRandom: Boolean = false,
        channelSelection2: Boolean = false,
    ): ByteArray {
        require(payloadLength in 0..255) { "LL payload 长度非法" }
        var first = pduType and 0x0F
        if (channelSelection2) first = first or 0x20
        if (txAddRandom) first = first or 0x40
        if (rxAddRandom) first = first or 0x80
        return byteArrayOf(first.toByte(), (payloadLength and 0xFF).toByte())
    }

    fun parseHeader(bytes: ByteArray): LegacyHeader {
        require(bytes.size >= 2) { "LL 头不足 2 字节" }
        val first = bytes[0].toInt() and 0xFF
        return LegacyHeader(
            pduType = first and 0x0F,
            payloadLength = bytes[1].toInt() and 0xFF,
            txAddRandom = (first and 0x40) != 0,
            rxAddRandom = (first and 0x80) != 0,
            channelSelection2 = (first and 0x20) != 0,
        )
    }

    fun advInd(advertiserAddress: ByteArray, advertisingData: ByteArray, addressRandom: Boolean = false): ByteArray {
        require(advertiserAddress.size == 6) { "AdvA 必须是 6 字节" }
        require(advertisingData.size <= AdvertisingData.LEGACY_PAYLOAD_MAX) { "传统广播数据最多 31 字节" }
        val writer = LeWriter()
        writer.bytes(header(LegacyPduType.ADV_IND, 6 + advertisingData.size, txAddRandom = addressRandom))
        writer.bytes(advertiserAddress)
        writer.bytes(advertisingData)
        return writer.toByteArray()
    }

    fun parseAdvInd(bytes: ByteArray): AdvInd {
        val header = parseHeader(bytes)
        require(header.pduType == LegacyPduType.ADV_IND) { "不是 ADV_IND" }
        val reader = LeReader(bytes.copyOfRange(2, bytes.size))
        val address = reader.bytes(6)
        val data = reader.rest()
        require(data.size == header.payloadLength - 6) { "ADV_IND 长度与头不一致" }
        return AdvInd(header, address, data)
    }

    fun connectInd(
        initiatorAddress: ByteArray,
        advertiserAddress: ByteArray,
        accessAddress: ByteArray,
        crcInit: ByteArray,
        winSize: Int,
        winOffset: Int,
        parameters: ConnectionParameters,
        channelMap: ByteArray,
        hop: Int,
        sleepClockAccuracy: Int,
        initiatorRandom: Boolean = false,
        advertiserRandom: Boolean = false,
    ): ByteArray {
        require(initiatorAddress.size == 6 && advertiserAddress.size == 6) { "地址必须是 6 字节" }
        require(accessAddress.size == 4) { "Access Address 必须是 4 字节" }
        require(crcInit.size == 3) { "CRCInit 必须是 3 字节" }
        require(channelMap.size == 5) { "Channel Map 必须是 5 字节" }
        require(hop in 5..16) { "Hop 必须在 5..16" }
        require(sleepClockAccuracy in 0..7) { "SCA 必须在 0..7" }
        val writer = LeWriter()
        writer.bytes(
            header(
                LegacyPduType.CONNECT_IND,
                payloadLength = 34,
                txAddRandom = initiatorRandom,
                rxAddRandom = advertiserRandom,
            ),
        )
        writer.bytes(initiatorAddress)
        writer.bytes(advertiserAddress)
        writer.bytes(accessAddress)
        writer.bytes(crcInit)
        writer.u8(winSize)
        writer.u16(winOffset)
        writer.u16(parameters.intervalUnits)
        writer.u16(parameters.latency)
        writer.u16(parameters.supervisionTimeoutUnits)
        writer.bytes(channelMap)
        writer.u8((hop and 0x1F) or ((sleepClockAccuracy and 0x07) shl 5))
        return writer.toByteArray()
    }

    fun parseConnectInd(bytes: ByteArray): ConnectInd {
        val header = parseHeader(bytes)
        require(header.pduType == LegacyPduType.CONNECT_IND) { "不是 CONNECT_IND" }
        require(header.payloadLength == 34 && bytes.size >= 36) { "CONNECT_IND 载荷必须是 34 字节" }
        val reader = LeReader(bytes.copyOfRange(2, 36))
        val initiator = reader.bytes(6)
        val advertiser = reader.bytes(6)
        val accessAddress = reader.bytes(4)
        val crcInit = reader.bytes(3)
        val winSize = reader.u8()
        val winOffset = reader.u16()
        val parameters = ConnectionParameters(reader.u16(), reader.u16(), reader.u16())
        val channelMap = reader.bytes(5)
        val hopSca = reader.u8()
        return ConnectInd(
            header = header,
            initiatorAddress = initiator,
            advertiserAddress = advertiser,
            accessAddress = accessAddress,
            crcInit = crcInit,
            winSize = winSize,
            winOffset = winOffset,
            parameters = parameters,
            channelMap = channelMap,
            hop = hopSca and 0x1F,
            sleepClockAccuracy = (hopSca shr 5) and 0x07,
        )
    }
}
