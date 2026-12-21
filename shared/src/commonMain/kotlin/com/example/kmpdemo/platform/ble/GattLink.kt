package com.example.kmpdemo.platform.ble

object GattUuid {
    const val PRIMARY_SERVICE = 0x2800
    const val SECONDARY_SERVICE = 0x2801
    const val INCLUDE = 0x2802
    const val CHARACTERISTIC = 0x2803
    const val CCCD = 0x2902
    const val GAP = 0x1800
    const val GATT = 0x1801
    const val DEVICE_NAME = 0x2A00
    const val APPEARANCE = 0x2A01
    const val ALERT_LEVEL = 0x2A06
    const val SERIAL_NUMBER = 0x2A25
    const val BATTERY_SERVICE = 0x180F
    const val BATTERY_LEVEL = 0x2A19
}

object GattProperty {
    const val BROADCAST = 0x01
    const val READ = 0x02
    const val WRITE_WITHOUT_RESPONSE = 0x04
    const val WRITE = 0x08
    const val NOTIFY = 0x10
    const val INDICATE = 0x20
    const val AUTHENTICATED_SIGNED_WRITES = 0x40
    const val EXTENDED_PROPERTIES = 0x80
}

object AttPermission {
    const val READ = 0x01
    const val WRITE = 0x02
}

object CccdValue {
    const val NOTIFICATION = 0x0001
    const val INDICATION = 0x0002
}

/**
 * 规范里的 GATT 客户端过程。`implemented` 表示这条演示链路真正执行了它。
 * Prepare Write、Reliable Write、Signed Write 需要队列或 CSRK，这里只列入目录。
 */
data class GattProcedure(val name: String, val implemented: Boolean)

object GattProcedures {
    val all: List<GattProcedure> = listOf(
        GattProcedure("Exchange MTU", true),
        GattProcedure("Discover All Primary Services", true),
        GattProcedure("Discover Primary Service by Service UUID", false),
        GattProcedure("Find Included Services", false),
        GattProcedure("Discover All Characteristics of a Service", true),
        GattProcedure("Discover Characteristics by UUID", false),
        GattProcedure("Discover All Characteristic Descriptors", true),
        GattProcedure("Read Characteristic Value", true),
        GattProcedure("Read Using Characteristic UUID", false),
        GattProcedure("Read Long Characteristic Values", true),
        GattProcedure("Read Multiple Characteristic Values", false),
        GattProcedure("Write Without Response", true),
        GattProcedure("Signed Write Without Response", false),
        GattProcedure("Write Characteristic Value", true),
        GattProcedure("Write Long Characteristic Values", false),
        GattProcedure("Reliable Writes", false),
        GattProcedure("Notifications", true),
        GattProcedure("Indications", true),
        GattProcedure("Read Characteristic Descriptors", true),
        GattProcedure("Write Characteristic Descriptors", true),
    )
}

class GattAttribute(
    val handle: Int,
    val type: Int,
    var value: ByteArray,
    val permissions: Int,
)

class GattDatabase(
    private val attributes: List<GattAttribute>,
    val serverRxMtu: Int = 185,
) {
    var clientRxMtu: Int = AttCodec.DEFAULT_MTU
        private set

    val attMtu: Int get() = minOf(clientRxMtu, serverRxMtu).coerceAtLeast(AttCodec.DEFAULT_MTU)

    fun handle(request: ByteArray): ByteArray? {
        if (request.isEmpty()) return null
        val opcode = request[0].toInt() and 0xFF
        val pdu = try {
            AttCodec.decode(request)
        } catch (_: IllegalArgumentException) {
            return error(opcode, 0x0000, AttError.INVALID_PDU)
        } catch (_: IllegalStateException) {
            return error(opcode, 0x0000, AttError.INVALID_PDU)
        }
        val response = when (pdu) {
            is AttPdu.ExchangeMtuRequest -> exchangeMtu(pdu)
            is AttPdu.ReadByGroupTypeRequest -> readByGroupType(pdu)
            is AttPdu.ReadByTypeRequest -> readByType(pdu)
            is AttPdu.FindInformationRequest -> findInformation(pdu)
            is AttPdu.ReadRequest -> read(pdu.handle, 0, blob = false)
            is AttPdu.ReadBlobRequest -> read(pdu.handle, pdu.offset, blob = true)
            is AttPdu.WriteRequest -> write(pdu.handle, pdu.value, command = false)
                ?: AttPdu.Error(AttOpcode.WRITE_REQ, pdu.handle, AttError.UNLIKELY_ERROR)
            is AttPdu.WriteCommand -> return write(pdu.handle, pdu.value, command = true)?.let { AttCodec.encode(it) }
            is AttPdu.Confirmation -> return null
            else -> AttPdu.Error(opcode, 0x0000, AttError.REQUEST_NOT_SUPPORTED)
        }
        return AttCodec.encode(response)
    }

    fun notify(valueHandle: Int): ByteArray? = emit(valueHandle, indicate = false)

    fun indicate(valueHandle: Int): ByteArray? = emit(valueHandle, indicate = true)

    private fun exchangeMtu(request: AttPdu.ExchangeMtuRequest): AttPdu {
        if (request.clientRxMtu < AttCodec.DEFAULT_MTU) {
            return AttPdu.Error(AttOpcode.EXCHANGE_MTU_REQ, 0x0000, AttError.REQUEST_NOT_SUPPORTED)
        }
        clientRxMtu = request.clientRxMtu
        return AttPdu.ExchangeMtuResponse(serverRxMtu)
    }

    private fun readByGroupType(request: AttPdu.ReadByGroupTypeRequest): AttPdu {
        if (invalidHandleRange(request.start, request.end)) {
            return AttPdu.Error(AttOpcode.READ_BY_GROUP_TYPE_REQ, request.start, AttError.INVALID_HANDLE)
        }
        if (request.groupType != GattUuid.PRIMARY_SERVICE && request.groupType != GattUuid.SECONDARY_SERVICE) {
            return AttPdu.Error(AttOpcode.READ_BY_GROUP_TYPE_REQ, request.start, AttError.UNSUPPORTED_GROUP_TYPE)
        }
        val groups = attributes.filter { it.type == request.groupType && it.handle in request.start..request.end }
        if (groups.isEmpty()) {
            return AttPdu.Error(AttOpcode.READ_BY_GROUP_TYPE_REQ, request.start, AttError.ATTRIBUTE_NOT_FOUND)
        }
        if (6 > attMtu - 2) {
            return AttPdu.Error(AttOpcode.READ_BY_GROUP_TYPE_REQ, groups.first().handle, AttError.INSUFFICIENT_RESOURCES)
        }
        val maxRecords = (attMtu - 2) / 6
        val records = groups.take(maxRecords).map { attribute ->
            val uuid = u16(attribute.value, 0)
            GroupRecord(attribute.handle, groupEnd(attribute.handle), uuid)
        }
        return AttPdu.ReadByGroupTypeResponse(records)
    }

    private fun readByType(request: AttPdu.ReadByTypeRequest): AttPdu {
        if (invalidHandleRange(request.start, request.end)) {
            return AttPdu.Error(AttOpcode.READ_BY_TYPE_REQ, request.start, AttError.INVALID_HANDLE)
        }
        val matches = attributes.filter { it.type == request.type && it.handle in request.start..request.end }
        if (matches.isEmpty()) {
            return AttPdu.Error(AttOpcode.READ_BY_TYPE_REQ, request.start, AttError.ATTRIBUTE_NOT_FOUND)
        }
        val selected = mutableListOf<GattAttribute>()
        for (attribute in matches) {
            if (!canRead(attribute)) {
                if (selected.isEmpty()) {
                    return AttPdu.Error(AttOpcode.READ_BY_TYPE_REQ, attribute.handle, AttError.READ_NOT_PERMITTED)
                }
                break
            }
            if (selected.isNotEmpty() && attribute.value.size != selected.first().value.size) break
            val recordLength = 2 + attribute.value.size
            if (recordLength > attMtu - 2) {
                if (selected.isEmpty()) {
                    return AttPdu.Error(AttOpcode.READ_BY_TYPE_REQ, attribute.handle, AttError.INSUFFICIENT_RESOURCES)
                }
                break
            }
            val maxRecords = (attMtu - 2) / recordLength
            if (selected.size >= maxRecords) break
            selected += attribute
        }
        return AttPdu.ReadByTypeResponse(selected.map { TypeRecord(it.handle, it.value.copyOf()) })
    }

    private fun findInformation(request: AttPdu.FindInformationRequest): AttPdu {
        if (invalidHandleRange(request.start, request.end)) {
            return AttPdu.Error(AttOpcode.FIND_INFORMATION_REQ, request.start, AttError.INVALID_HANDLE)
        }
        val matches = attributes.filter { it.handle in request.start..request.end }
        if (matches.isEmpty()) {
            return AttPdu.Error(AttOpcode.FIND_INFORMATION_REQ, request.start, AttError.ATTRIBUTE_NOT_FOUND)
        }
        if (4 > attMtu - 2) {
            return AttPdu.Error(AttOpcode.FIND_INFORMATION_REQ, matches.first().handle, AttError.INSUFFICIENT_RESOURCES)
        }
        val maxPairs = (attMtu - 2) / 4
        val pairs = matches.take(maxPairs).map { HandleAndType(it.handle, it.type) }
        return AttPdu.FindInformationResponse(pairs)
    }

    private fun read(handle: Int, offset: Int, blob: Boolean): AttPdu {
        val opcode = if (blob) AttOpcode.READ_BLOB_REQ else AttOpcode.READ_REQ
        val attribute = attributes.firstOrNull { it.handle == handle }
            ?: return AttPdu.Error(opcode, handle, AttError.INVALID_HANDLE)
        if ((attribute.permissions and AttPermission.READ) == 0) {
            return AttPdu.Error(opcode, handle, AttError.READ_NOT_PERMITTED)
        }
        val declaration = declarationForValue(handle)
        if (declaration != null && (declaration.value[0].toInt() and GattProperty.READ) == 0) {
            return AttPdu.Error(opcode, handle, AttError.READ_NOT_PERMITTED)
        }
        if (blob && attribute.value.size <= attMtu - 1) {
            return AttPdu.Error(opcode, handle, AttError.ATTRIBUTE_NOT_LONG)
        }
        if (offset > attribute.value.size) {
            return AttPdu.Error(opcode, handle, AttError.INVALID_OFFSET)
        }
        val slice = attribute.value.copyOfRange(offset, attribute.value.size).let { tail ->
            val max = attMtu - 1
            if (tail.size > max) tail.copyOf(max) else tail
        }
        return if (blob) AttPdu.ReadBlobResponse(slice) else AttPdu.ReadResponse(slice)
    }

    private fun write(handle: Int, value: ByteArray, command: Boolean): AttPdu? {
        val opcode = if (command) AttOpcode.WRITE_CMD else AttOpcode.WRITE_REQ
        fun fail(code: Int): AttPdu? = if (command) null else AttPdu.Error(opcode, handle, code)
        val attribute = attributes.firstOrNull { it.handle == handle } ?: return fail(AttError.INVALID_HANDLE)
        if ((attribute.permissions and AttPermission.WRITE) == 0) return fail(AttError.WRITE_NOT_PERMITTED)
        val declaration = declarationForValue(handle)
        if (declaration != null) {
            val properties = declaration.value[0].toInt() and 0xFF
            val needed = if (command) GattProperty.WRITE_WITHOUT_RESPONSE else GattProperty.WRITE
            if ((properties and needed) == 0) return fail(AttError.WRITE_NOT_PERMITTED)
        }
        if (attribute.type == GattUuid.CCCD) {
            if (value.size != 2) return fail(AttError.INVALID_ATTRIBUTE_VALUE_LENGTH)
            val bits = u16(value, 0)
            val owner = ownerDeclaration(handle)
            val properties = owner?.value?.firstOrNull()?.toInt()?.and(0xFF) ?: 0
            val notify = (bits and CccdValue.NOTIFICATION) != 0
            val indicate = (bits and CccdValue.INDICATION) != 0
            val reservedBits = bits and 0xFFFC
            if (reservedBits != 0 ||
                (notify && (properties and GattProperty.NOTIFY) == 0) ||
                (indicate && (properties and GattProperty.INDICATE) == 0)
            ) {
                return fail(AttError.CCCD_IMPROPERLY_CONFIGURED)
            }
        }
        attribute.value = value.copyOf()
        return if (command) null else AttPdu.WriteResponse
    }

    private fun emit(valueHandle: Int, indicate: Boolean): ByteArray? {
        val declaration = declarationForValue(valueHandle) ?: return null
        val properties = declaration.value[0].toInt() and 0xFF
        val neededProperty = if (indicate) GattProperty.INDICATE else GattProperty.NOTIFY
        val neededBit = if (indicate) CccdValue.INDICATION else CccdValue.NOTIFICATION
        if ((properties and neededProperty) == 0) return null
        val cccd = cccdFor(valueHandle) ?: return null
        if ((u16(cccd.value, 0) and neededBit) == 0) return null
        val attribute = attributes.first { it.handle == valueHandle }
        val pdu = if (indicate) {
            AttPdu.Indication(valueHandle, attribute.value.copyOf())
        } else {
            AttPdu.Notification(valueHandle, attribute.value.copyOf())
        }
        return AttCodec.encode(pdu)
    }

    private fun groupEnd(serviceHandle: Int): Int {
        val next = attributes.firstOrNull {
            it.handle > serviceHandle &&
                (it.type == GattUuid.PRIMARY_SERVICE || it.type == GattUuid.SECONDARY_SERVICE)
        }
        return (next?.handle?.minus(1)) ?: attributes.last().handle
    }

    private fun canRead(attribute: GattAttribute): Boolean {
        if ((attribute.permissions and AttPermission.READ) == 0) return false
        val declaration = declarationForValue(attribute.handle) ?: return true
        return (declaration.value[0].toInt() and GattProperty.READ) != 0
    }

    private fun invalidHandleRange(start: Int, end: Int): Boolean = start == 0 || start > end

    private fun declarationForValue(valueHandle: Int): GattAttribute? =
        attributes.firstOrNull { it.type == GattUuid.CHARACTERISTIC && characteristicValueHandle(it) == valueHandle }

    private fun ownerDeclaration(handle: Int): GattAttribute? {
        val index = attributes.indexOfFirst { it.handle == handle }
        if (index < 0) return null
        for (cursor in index - 1 downTo 0) {
            val attribute = attributes[cursor]
            if (attribute.type == GattUuid.PRIMARY_SERVICE || attribute.type == GattUuid.SECONDARY_SERVICE) return null
            if (attribute.type == GattUuid.CHARACTERISTIC) return attribute
        }
        return null
    }

    private fun cccdFor(valueHandle: Int): GattAttribute? {
        val index = attributes.indexOfFirst { it.handle == valueHandle }
        if (index < 0) return null
        for (cursor in index + 1 until attributes.size) {
            val attribute = attributes[cursor]
            if (
                attribute.type == GattUuid.CHARACTERISTIC ||
                attribute.type == GattUuid.PRIMARY_SERVICE ||
                attribute.type == GattUuid.SECONDARY_SERVICE
            ) {
                return null
            }
            if (attribute.type == GattUuid.CCCD) return attribute
        }
        return null
    }

    private fun error(opcode: Int, handle: Int, code: Int): ByteArray =
        AttCodec.encode(AttPdu.Error(opcode, handle, code))
}

data class DiscoveredService(val start: Int, val end: Int, val uuid: Int) {
    val name: String get() = BleAssignedNumbers.service(uuid) ?: hex4(uuid)
}

data class DiscoveredCharacteristic(
    val declarationHandle: Int,
    val valueHandle: Int,
    val properties: Int,
    val uuid: Int,
    val end: Int,
) {
    val name: String get() = BleAssignedNumbers.characteristic(uuid) ?: hex4(uuid)
}

class GattClient(private val server: GattDatabase) {
    val attMtu: Int get() = server.attMtu

    fun exchangeMtu(clientRxMtu: Int): Int {
        val response = transact(AttPdu.ExchangeMtuRequest(clientRxMtu)) as AttPdu.ExchangeMtuResponse
        return minOf(clientRxMtu, response.serverRxMtu)
    }

    fun discoverPrimaryServices(): List<DiscoveredService> {
        val found = mutableListOf<DiscoveredService>()
        var start = 0x0001
        while (start <= 0xFFFF) {
            val raw = server.handle(AttCodec.encode(AttPdu.ReadByGroupTypeRequest(start, 0xFFFF, GattUuid.PRIMARY_SERVICE)))
                ?: error("Discover All Primary Services 没有响应")
            when (val pdu = AttCodec.decode(raw)) {
                is AttPdu.Error -> {
                    if (pdu.code == AttError.ATTRIBUTE_NOT_FOUND) break
                    throw AttException(pdu.requestOpcode, pdu.handle, pdu.code)
                }
                is AttPdu.ReadByGroupTypeResponse -> {
                    pdu.records.forEach { found += DiscoveredService(it.start, it.end, it.uuid) }
                    val next = pdu.records.last().end + 1
                    if (next <= start) break
                    start = next
                }
                else -> error("Discover All Primary Services 收到意外 PDU")
            }
        }
        return found
    }

    fun discoverCharacteristics(service: DiscoveredService): List<DiscoveredCharacteristic> {
        val declarations = mutableListOf<TypeRecord>()
        var start = service.start
        while (start <= service.end) {
            val raw = server.handle(
                AttCodec.encode(AttPdu.ReadByTypeRequest(start, service.end, GattUuid.CHARACTERISTIC)),
            ) ?: error("Discover Characteristics 没有响应")
            when (val pdu = AttCodec.decode(raw)) {
                is AttPdu.Error -> {
                    if (pdu.code == AttError.ATTRIBUTE_NOT_FOUND) break
                    throw AttException(pdu.requestOpcode, pdu.handle, pdu.code)
                }
                is AttPdu.ReadByTypeResponse -> {
                    declarations += pdu.records
                    val next = pdu.records.last().handle + 1
                    if (next <= start) break
                    start = next
                }
                else -> error("Discover Characteristics 收到意外 PDU")
            }
        }
        return declarations.mapIndexed { index, record ->
            val valueHandle = u16(record.value, 1)
            val uuid = u16(record.value, 3)
            val nextDeclaration = declarations.getOrNull(index + 1)?.handle
            val end = (nextDeclaration?.minus(1) ?: service.end).coerceAtMost(service.end)
            DiscoveredCharacteristic(
                declarationHandle = record.handle,
                valueHandle = valueHandle,
                properties = record.value[0].toInt() and 0xFF,
                uuid = uuid,
                end = end,
            )
        }
    }

    fun discoverDescriptors(characteristic: DiscoveredCharacteristic): List<HandleAndType> {
        val found = mutableListOf<HandleAndType>()
        var start = characteristic.valueHandle + 1
        while (start <= characteristic.end) {
            val raw = server.handle(AttCodec.encode(AttPdu.FindInformationRequest(start, characteristic.end)))
                ?: error("Discover Descriptors 没有响应")
            when (val pdu = AttCodec.decode(raw)) {
                is AttPdu.Error -> {
                    if (pdu.code == AttError.ATTRIBUTE_NOT_FOUND) break
                    throw AttException(pdu.requestOpcode, pdu.handle, pdu.code)
                }
                is AttPdu.FindInformationResponse -> {
                    found += pdu.pairs
                    val next = pdu.pairs.last().handle + 1
                    if (next <= start) break
                    start = next
                }
                else -> error("Discover Descriptors 收到意外 PDU")
            }
        }
        return found
    }

    fun read(handle: Int): ByteArray {
        val first = transact(AttPdu.ReadRequest(handle)) as AttPdu.ReadResponse
        if (first.value.size < attMtu - 1) return first.value
        val all = first.value.toMutableList()
        var offset = first.value.size
        while (true) {
            val blob = try {
                transact(AttPdu.ReadBlobRequest(handle, offset)) as AttPdu.ReadBlobResponse
            } catch (error: AttException) {
                if (error.code == AttError.ATTRIBUTE_NOT_LONG && all.size == first.value.size) {
                    return all.toByteArray()
                }
                throw error
            }
            if (blob.value.isEmpty()) break
            blob.value.forEach { all += it }
            if (blob.value.size < attMtu - 1) break
            offset += blob.value.size
        }
        return all.toByteArray()
    }

    fun write(handle: Int, value: ByteArray) {
        val response = transact(AttPdu.WriteRequest(handle, value))
        check(response is AttPdu.WriteResponse)
    }

    fun writeWithoutResponse(handle: Int, value: ByteArray) {
        val encoded = AttCodec.encode(AttPdu.WriteCommand(handle, value))
        val response = server.handle(encoded)
        if (response != null) {
            val pdu = AttCodec.decode(response)
            if (pdu is AttPdu.Error) throw AttException(pdu.requestOpcode, pdu.handle, pdu.code)
        }
    }

    private fun transact(request: AttPdu): AttPdu {
        val raw = server.handle(AttCodec.encode(request)) ?: error("ATT 请求没有响应")
        return when (val pdu = AttCodec.decode(raw)) {
            is AttPdu.Error -> throw AttException(pdu.requestOpcode, pdu.handle, pdu.code)
            else -> pdu
        }
    }
}

class GattDatabaseBuilder {
    private val attributes = mutableListOf<GattAttribute>()
    private var nextHandle = 1

    fun primaryService(uuid: Int, block: ServiceScope.() -> Unit) {
        addService(GattUuid.PRIMARY_SERVICE, uuid, block)
    }

    fun secondaryService(uuid: Int, block: ServiceScope.() -> Unit) {
        addService(GattUuid.SECONDARY_SERVICE, uuid, block)
    }

    private fun addService(type: Int, uuid: Int, block: ServiceScope.() -> Unit) {
        attributes += GattAttribute(
            handle = nextHandle++,
            type = type,
            value = u16Bytes(uuid),
            permissions = AttPermission.READ,
        )
        ServiceScope().block()
    }

    fun build(serverRxMtu: Int = 185): GattDatabase = GattDatabase(attributes.toList(), serverRxMtu)

    inner class ServiceScope {
        fun characteristic(
            uuid: Int,
            properties: Int,
            value: ByteArray,
            permissions: Int = AttPermission.READ,
            cccd: Boolean = false,
        ): Int {
            val declarationHandle = nextHandle++
            val valueHandle = nextHandle++
            attributes += GattAttribute(
                handle = declarationHandle,
                type = GattUuid.CHARACTERISTIC,
                value = characteristicDeclaration(properties, valueHandle, uuid),
                permissions = AttPermission.READ,
            )
            attributes += GattAttribute(
                handle = valueHandle,
                type = uuid,
                value = value.copyOf(),
                permissions = permissions,
            )
            if (cccd) {
                attributes += GattAttribute(
                    handle = nextHandle++,
                    type = GattUuid.CCCD,
                    value = u16Bytes(0),
                    permissions = AttPermission.READ or AttPermission.WRITE,
                )
            }
            return valueHandle
        }
    }
}

fun gattDatabase(serverRxMtu: Int = 185, block: GattDatabaseBuilder.() -> Unit): GattDatabase =
    GattDatabaseBuilder().apply(block).build(serverRxMtu)

/** GAP + Battery，Battery Level 可读可通知。这是链路上用来走通发现、读和 CCCD 的外设。 */
fun sampleBatteryPeripheral(level: Int = 73): GattDatabase = gattDatabase {
    primaryService(GattUuid.GAP) {
        characteristic(
            uuid = GattUuid.DEVICE_NAME,
            properties = GattProperty.READ,
            value = "kmp-demo".encodeToByteArray(),
        )
        characteristic(
            uuid = GattUuid.APPEARANCE,
            properties = GattProperty.READ,
            value = u16Bytes(0),
        )
        characteristic(
            uuid = GattUuid.SERIAL_NUMBER,
            properties = GattProperty.READ,
            value = ByteArray(200) { 'A'.code.toByte() },
        )
        characteristic(
            uuid = GattUuid.ALERT_LEVEL,
            properties = GattProperty.WRITE or GattProperty.WRITE_WITHOUT_RESPONSE or GattProperty.INDICATE,
            value = byteArrayOf(0),
            permissions = AttPermission.WRITE,
            cccd = true,
        )
    }
    primaryService(GattUuid.BATTERY_SERVICE) {
        characteristic(
            uuid = GattUuid.BATTERY_LEVEL,
            properties = GattProperty.READ or GattProperty.NOTIFY,
            value = byteArrayOf((level and 0xFF).toByte()),
            cccd = true,
        )
    }
}

private fun characteristicDeclaration(properties: Int, valueHandle: Int, uuid: Int): ByteArray {
    val writer = LeWriter()
    writer.u8(properties)
    writer.u16(valueHandle)
    writer.u16(uuid)
    return writer.toByteArray()
}

private fun characteristicValueHandle(declaration: GattAttribute): Int = u16(declaration.value, 1)

private fun u16(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

private fun u16Bytes(value: Int): ByteArray = byteArrayOf(
    (value and 0xFF).toByte(),
    ((value shr 8) and 0xFF).toByte(),
)
