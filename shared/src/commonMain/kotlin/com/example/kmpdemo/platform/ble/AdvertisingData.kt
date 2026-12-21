package com.example.kmpdemo.platform.ble

/** GAP 广播数据里的 Flags（AD type 0x01）。 */
object AdFlags {
    const val LE_LIMITED_DISCOVERABLE = 0x01
    const val LE_GENERAL_DISCOVERABLE = 0x02
    const val BR_EDR_NOT_SUPPORTED = 0x04
    const val SIMULTANEOUS_CONTROLLER = 0x08
    const val SIMULTANEOUS_HOST = 0x10
}

data class AdStructure(val type: Int, val value: ByteArray) {
    val typeName: String
        get() = BleAssignedNumbers.adType(type) ?: "AD 0x${hexByte(type)}"

    override fun equals(other: Any?): Boolean =
        other is AdStructure && type == other.type && value.contentEquals(other.value)

    override fun hashCode(): Int = 31 * type + value.contentHashCode()
}

data class AdParse(
    val structures: List<AdStructure>,
    /** 长度字段越过剩余字节时记下，已解析的结构仍然保留。 */
    val error: String?,
) {
    fun localName(): String? = structures.firstOrNull { it.type == 0x09 || it.type == 0x08 }
        ?.value
        ?.decodeToString()

    fun serviceUuids16(): List<Int> = structures.flatMap { structure ->
        if (structure.type == 0x02 || structure.type == 0x03) structure.uuids(2) else emptyList()
    }

    fun manufacturerCompanyId(): Int? = structures.firstOrNull { it.type == 0xFF && it.value.size >= 2 }
        ?.let { (it.value[0].toInt() and 0xFF) or ((it.value[1].toInt() and 0xFF) shl 8) }

    fun summary(): String = structures.joinToString(" · ") { it.brief() }
}

object AdvertisingData {
    const val LEGACY_PAYLOAD_MAX = 31

    fun flags(bits: Int): AdStructure = AdStructure(0x01, byteArrayOf((bits and 0xFF).toByte()))

    fun completeLocalName(name: String): AdStructure =
        AdStructure(0x09, name.encodeToByteArray())

    fun complete16BitServices(vararg uuids: Int): AdStructure {
        val writer = LeWriter()
        uuids.forEach { writer.u16(it) }
        return AdStructure(0x03, writer.toByteArray())
    }

    fun manufacturer(companyId: Int, payload: ByteArray = byteArrayOf()): AdStructure {
        val writer = LeWriter()
        writer.u16(companyId)
        writer.bytes(payload)
        return AdStructure(0xFF, writer.toByteArray())
    }

    fun build(structures: List<AdStructure>): ByteArray {
        val writer = LeWriter()
        structures.forEach { structure ->
            val length = 1 + structure.value.size
            require(length <= 255) { "AD 结构超过 255 字节" }
            writer.u8(length)
            writer.u8(structure.type)
            writer.bytes(structure.value)
        }
        return writer.toByteArray()
    }

    fun parse(bytes: ByteArray): AdParse {
        val found = mutableListOf<AdStructure>()
        var index = 0
        while (index < bytes.size) {
            val length = bytes[index].toInt() and 0xFF
            if (length == 0) break
            if (index + length >= bytes.size) {
                return AdParse(found, "AD 长度 $length 越过剩余 ${bytes.size - index - 1} 字节")
            }
            val type = bytes[index + 1].toInt() and 0xFF
            val value = bytes.copyOfRange(index + 2, index + 1 + length)
            found += AdStructure(type, value)
            index += 1 + length
        }
        return AdParse(found, null)
    }
}

private fun AdStructure.uuids(width: Int): List<Int> {
    if (width != 2 || value.size % 2 != 0) return emptyList()
    val reader = LeReader(value)
    return List(value.size / 2) { reader.u16() }
}

private fun AdStructure.brief(): String = when (type) {
    0x01 -> "Flags ${flagNames(value.firstOrNull()?.toInt()?.and(0xFF) ?: 0)}"
    0x08, 0x09 -> "名称 ${value.decodeToString()}"
    0x02, 0x03 -> "服务 " + uuids(2).joinToString(",") { uuid ->
        BleAssignedNumbers.service(uuid) ?: hex4(uuid)
    }
    0x0A -> "Tx ${value.firstOrNull()?.toInt() ?: 0} dBm"
    0xFF -> {
        val company = if (value.size >= 2) {
            (value[0].toInt() and 0xFF) or ((value[1].toInt() and 0xFF) shl 8)
        } else {
            null
        }
        "厂商 " + (company?.let { CompanyId.name(it) } ?: "数据")
    }
    else -> typeName
}

private fun flagNames(bits: Int): String {
    val names = mutableListOf<String>()
    if ((bits and AdFlags.LE_LIMITED_DISCOVERABLE) != 0) names += "Limited"
    if ((bits and AdFlags.LE_GENERAL_DISCOVERABLE) != 0) names += "General"
    if ((bits and AdFlags.BR_EDR_NOT_SUPPORTED) != 0) names += "仅 LE"
    if ((bits and AdFlags.SIMULTANEOUS_CONTROLLER) != 0) names += "Controller 双模"
    if ((bits and AdFlags.SIMULTANEOUS_HOST) != 0) names += "Host 双模"
    return if (names.isEmpty()) "0x${hexByte(bits)}" else names.joinToString("/")
}

/** 广播里最常见、公开分配且稳定的 Company ID。未知 ID 保留十六进制。 */
object CompanyId {
    private val names = mapOf(
        0x0006 to "Microsoft",
        0x004C to "Apple",
        0x0059 to "Nordic Semiconductor",
        0x0075 to "Samsung Electronics",
        0x00E0 to "Google",
    )

    fun name(id: Int): String = names[id] ?: "0x${hex4(id)}"
}
