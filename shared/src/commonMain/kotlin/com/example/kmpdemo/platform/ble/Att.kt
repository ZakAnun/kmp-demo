package com.example.kmpdemo.platform.ble

object AttOpcode {
    const val ERROR_RSP = 0x01
    const val EXCHANGE_MTU_REQ = 0x02
    const val EXCHANGE_MTU_RSP = 0x03
    const val FIND_INFORMATION_REQ = 0x04
    const val FIND_INFORMATION_RSP = 0x05
    const val READ_BY_TYPE_REQ = 0x08
    const val READ_BY_TYPE_RSP = 0x09
    const val READ_REQ = 0x0A
    const val READ_RSP = 0x0B
    const val READ_BLOB_REQ = 0x0C
    const val READ_BLOB_RSP = 0x0D
    const val READ_BY_GROUP_TYPE_REQ = 0x10
    const val READ_BY_GROUP_TYPE_RSP = 0x11
    const val WRITE_REQ = 0x12
    const val WRITE_RSP = 0x13
    const val NOTIFICATION = 0x1B
    const val INDICATION = 0x1D
    const val CONFIRMATION = 0x1E
    const val WRITE_CMD = 0x52
}

object AttError {
    const val INVALID_HANDLE = 0x01
    const val READ_NOT_PERMITTED = 0x02
    const val WRITE_NOT_PERMITTED = 0x03
    const val INVALID_PDU = 0x04
    const val INSUFFICIENT_AUTHENTICATION = 0x05
    const val REQUEST_NOT_SUPPORTED = 0x06
    const val INVALID_OFFSET = 0x07
    const val INSUFFICIENT_AUTHORIZATION = 0x08
    const val PREPARE_QUEUE_FULL = 0x09
    const val ATTRIBUTE_NOT_FOUND = 0x0A
    const val ATTRIBUTE_NOT_LONG = 0x0B
    const val INSUFFICIENT_ENCRYPTION_KEY_SIZE = 0x0C
    const val INVALID_ATTRIBUTE_VALUE_LENGTH = 0x0D
    const val UNLIKELY_ERROR = 0x0E
    const val INSUFFICIENT_ENCRYPTION = 0x0F
    const val UNSUPPORTED_GROUP_TYPE = 0x10
    const val INSUFFICIENT_RESOURCES = 0x11
    const val DATABASE_OUT_OF_SYNC = 0x12
    const val VALUE_NOT_ALLOWED = 0x13
    const val WRITE_REQUEST_REJECTED = 0xFC
    const val CCCD_IMPROPERLY_CONFIGURED = 0xFD
    const val PROCEDURE_ALREADY_IN_PROGRESS = 0xFE
    const val OUT_OF_RANGE = 0xFF

    /** Core Spec Vol 3 Part F 加上 CSS 的 Common Profile Error。 */
    val catalog: List<AssignedNumber> = listOf(
        AssignedNumber(INVALID_HANDLE, "Invalid Handle"),
        AssignedNumber(READ_NOT_PERMITTED, "Read Not Permitted"),
        AssignedNumber(WRITE_NOT_PERMITTED, "Write Not Permitted"),
        AssignedNumber(INVALID_PDU, "Invalid PDU"),
        AssignedNumber(INSUFFICIENT_AUTHENTICATION, "Insufficient Authentication"),
        AssignedNumber(REQUEST_NOT_SUPPORTED, "Request Not Supported"),
        AssignedNumber(INVALID_OFFSET, "Invalid Offset"),
        AssignedNumber(INSUFFICIENT_AUTHORIZATION, "Insufficient Authorization"),
        AssignedNumber(PREPARE_QUEUE_FULL, "Prepare Queue Full"),
        AssignedNumber(ATTRIBUTE_NOT_FOUND, "Attribute Not Found"),
        AssignedNumber(ATTRIBUTE_NOT_LONG, "Attribute Not Long"),
        AssignedNumber(INSUFFICIENT_ENCRYPTION_KEY_SIZE, "Insufficient Encryption Key Size"),
        AssignedNumber(INVALID_ATTRIBUTE_VALUE_LENGTH, "Invalid Attribute Value Length"),
        AssignedNumber(UNLIKELY_ERROR, "Unlikely Error"),
        AssignedNumber(INSUFFICIENT_ENCRYPTION, "Insufficient Encryption"),
        AssignedNumber(UNSUPPORTED_GROUP_TYPE, "Unsupported Group Type"),
        AssignedNumber(INSUFFICIENT_RESOURCES, "Insufficient Resources"),
        AssignedNumber(DATABASE_OUT_OF_SYNC, "Database Out Of Sync"),
        AssignedNumber(VALUE_NOT_ALLOWED, "Value Not Allowed"),
        AssignedNumber(WRITE_REQUEST_REJECTED, "Write Request Rejected"),
        AssignedNumber(CCCD_IMPROPERLY_CONFIGURED, "CCCD Improperly Configured"),
        AssignedNumber(PROCEDURE_ALREADY_IN_PROGRESS, "Procedure Already in Progress"),
        AssignedNumber(OUT_OF_RANGE, "Out of Range"),
    )

    fun name(code: Int): String = catalog.firstOrNull { it.id == code }?.name ?: "0x${hexByte(code)}"
}

data class GroupRecord(val start: Int, val end: Int, val uuid: Int)

data class TypeRecord(val handle: Int, val value: ByteArray) {
    override fun equals(other: Any?): Boolean =
        other is TypeRecord && handle == other.handle && value.contentEquals(other.value)

    override fun hashCode(): Int = 31 * handle + value.contentHashCode()
}

data class HandleAndType(val handle: Int, val type: Int)

sealed class AttPdu {
    data class Error(val requestOpcode: Int, val handle: Int, val code: Int) : AttPdu()
    data class ExchangeMtuRequest(val clientRxMtu: Int) : AttPdu()
    data class ExchangeMtuResponse(val serverRxMtu: Int) : AttPdu()
    data class FindInformationRequest(val start: Int, val end: Int) : AttPdu()
    data class FindInformationResponse(val pairs: List<HandleAndType>) : AttPdu()
    data class ReadByTypeRequest(val start: Int, val end: Int, val type: Int) : AttPdu()
    data class ReadByTypeResponse(val records: List<TypeRecord>) : AttPdu()
    data class ReadRequest(val handle: Int) : AttPdu()
    data class ReadResponse(val value: ByteArray) : AttPdu()
    data class ReadBlobRequest(val handle: Int, val offset: Int) : AttPdu()
    data class ReadBlobResponse(val value: ByteArray) : AttPdu()
    data class ReadByGroupTypeRequest(val start: Int, val end: Int, val groupType: Int) : AttPdu()
    data class ReadByGroupTypeResponse(val records: List<GroupRecord>) : AttPdu()
    data class WriteRequest(val handle: Int, val value: ByteArray) : AttPdu()
    data object WriteResponse : AttPdu()
    data class WriteCommand(val handle: Int, val value: ByteArray) : AttPdu()
    data class Notification(val handle: Int, val value: ByteArray) : AttPdu()
    data class Indication(val handle: Int, val value: ByteArray) : AttPdu()
    data object Confirmation : AttPdu()
}

object AttCodec {
    const val DEFAULT_MTU = 23

    fun encode(pdu: AttPdu): ByteArray {
        val writer = LeWriter()
        when (pdu) {
            is AttPdu.Error -> {
                writer.u8(AttOpcode.ERROR_RSP)
                writer.u8(pdu.requestOpcode)
                writer.u16(pdu.handle)
                writer.u8(pdu.code)
            }
            is AttPdu.ExchangeMtuRequest -> {
                writer.u8(AttOpcode.EXCHANGE_MTU_REQ)
                writer.u16(pdu.clientRxMtu)
            }
            is AttPdu.ExchangeMtuResponse -> {
                writer.u8(AttOpcode.EXCHANGE_MTU_RSP)
                writer.u16(pdu.serverRxMtu)
            }
            is AttPdu.FindInformationRequest -> {
                writer.u8(AttOpcode.FIND_INFORMATION_REQ)
                writer.u16(pdu.start)
                writer.u16(pdu.end)
            }
            is AttPdu.FindInformationResponse -> {
                writer.u8(AttOpcode.FIND_INFORMATION_RSP)
                writer.u8(0x01)
                pdu.pairs.forEach {
                    writer.u16(it.handle)
                    writer.u16(it.type)
                }
            }
            is AttPdu.ReadByTypeRequest -> {
                writer.u8(AttOpcode.READ_BY_TYPE_REQ)
                writer.u16(pdu.start)
                writer.u16(pdu.end)
                writer.u16(pdu.type)
            }
            is AttPdu.ReadByTypeResponse -> {
                writer.u8(AttOpcode.READ_BY_TYPE_RSP)
                val length = 2 + (pdu.records.firstOrNull()?.value?.size ?: 0)
                writer.u8(length)
                pdu.records.forEach {
                    writer.u16(it.handle)
                    writer.bytes(it.value)
                }
            }
            is AttPdu.ReadRequest -> {
                writer.u8(AttOpcode.READ_REQ)
                writer.u16(pdu.handle)
            }
            is AttPdu.ReadResponse -> {
                writer.u8(AttOpcode.READ_RSP)
                writer.bytes(pdu.value)
            }
            is AttPdu.ReadBlobRequest -> {
                writer.u8(AttOpcode.READ_BLOB_REQ)
                writer.u16(pdu.handle)
                writer.u16(pdu.offset)
            }
            is AttPdu.ReadBlobResponse -> {
                writer.u8(AttOpcode.READ_BLOB_RSP)
                writer.bytes(pdu.value)
            }
            is AttPdu.ReadByGroupTypeRequest -> {
                writer.u8(AttOpcode.READ_BY_GROUP_TYPE_REQ)
                writer.u16(pdu.start)
                writer.u16(pdu.end)
                writer.u16(pdu.groupType)
            }
            is AttPdu.ReadByGroupTypeResponse -> {
                writer.u8(AttOpcode.READ_BY_GROUP_TYPE_RSP)
                writer.u8(6)
                pdu.records.forEach {
                    writer.u16(it.start)
                    writer.u16(it.end)
                    writer.u16(it.uuid)
                }
            }
            is AttPdu.WriteRequest -> {
                writer.u8(AttOpcode.WRITE_REQ)
                writer.u16(pdu.handle)
                writer.bytes(pdu.value)
            }
            AttPdu.WriteResponse -> writer.u8(AttOpcode.WRITE_RSP)
            is AttPdu.WriteCommand -> {
                writer.u8(AttOpcode.WRITE_CMD)
                writer.u16(pdu.handle)
                writer.bytes(pdu.value)
            }
            is AttPdu.Notification -> {
                writer.u8(AttOpcode.NOTIFICATION)
                writer.u16(pdu.handle)
                writer.bytes(pdu.value)
            }
            is AttPdu.Indication -> {
                writer.u8(AttOpcode.INDICATION)
                writer.u16(pdu.handle)
                writer.bytes(pdu.value)
            }
            AttPdu.Confirmation -> writer.u8(AttOpcode.CONFIRMATION)
        }
        return writer.toByteArray()
    }

    fun decode(bytes: ByteArray): AttPdu {
        val reader = LeReader(bytes)
        return when (val opcode = reader.u8()) {
            AttOpcode.ERROR_RSP -> AttPdu.Error(reader.u8(), reader.u16(), reader.u8())
            AttOpcode.EXCHANGE_MTU_REQ -> AttPdu.ExchangeMtuRequest(reader.u16())
            AttOpcode.EXCHANGE_MTU_RSP -> AttPdu.ExchangeMtuResponse(reader.u16())
            AttOpcode.FIND_INFORMATION_REQ -> AttPdu.FindInformationRequest(reader.u16(), reader.u16())
            AttOpcode.FIND_INFORMATION_RSP -> {
                require(reader.u8() == 0x01) { "目前只解码 16-bit Find Information" }
                val pairs = mutableListOf<HandleAndType>()
                while (reader.remaining() >= 4) pairs += HandleAndType(reader.u16(), reader.u16())
                AttPdu.FindInformationResponse(pairs)
            }
            AttOpcode.READ_BY_TYPE_REQ -> AttPdu.ReadByTypeRequest(reader.u16(), reader.u16(), reader.u16())
            AttOpcode.READ_BY_TYPE_RSP -> {
                val length = reader.u8()
                require(length > 2) { "Read By Type 记录长度非法" }
                val records = mutableListOf<TypeRecord>()
                while (reader.remaining() >= length) {
                    val handle = reader.u16()
                    records += TypeRecord(handle, reader.bytes(length - 2))
                }
                AttPdu.ReadByTypeResponse(records)
            }
            AttOpcode.READ_REQ -> AttPdu.ReadRequest(reader.u16())
            AttOpcode.READ_RSP -> AttPdu.ReadResponse(reader.rest())
            AttOpcode.READ_BLOB_REQ -> AttPdu.ReadBlobRequest(reader.u16(), reader.u16())
            AttOpcode.READ_BLOB_RSP -> AttPdu.ReadBlobResponse(reader.rest())
            AttOpcode.READ_BY_GROUP_TYPE_REQ ->
                AttPdu.ReadByGroupTypeRequest(reader.u16(), reader.u16(), reader.u16())
            AttOpcode.READ_BY_GROUP_TYPE_RSP -> {
                val length = reader.u8()
                require(length == 6) { "目前只解码 16-bit Read By Group Type" }
                val records = mutableListOf<GroupRecord>()
                while (reader.remaining() >= length) {
                    records += GroupRecord(reader.u16(), reader.u16(), reader.u16())
                }
                AttPdu.ReadByGroupTypeResponse(records)
            }
            AttOpcode.WRITE_REQ -> AttPdu.WriteRequest(reader.u16(), reader.rest())
            AttOpcode.WRITE_RSP -> AttPdu.WriteResponse
            AttOpcode.WRITE_CMD -> AttPdu.WriteCommand(reader.u16(), reader.rest())
            AttOpcode.NOTIFICATION -> AttPdu.Notification(reader.u16(), reader.rest())
            AttOpcode.INDICATION -> AttPdu.Indication(reader.u16(), reader.rest())
            AttOpcode.CONFIRMATION -> AttPdu.Confirmation
            else -> error("未实现的 ATT opcode 0x${hexByte(opcode)}")
        }
    }
}

class AttException(val requestOpcode: Int, val handle: Int, val code: Int) : Exception(
    "ATT ${AttError.name(code)}，handle=0x${hex4(handle)}，opcode=0x${hexByte(requestOpcode)}",
)
