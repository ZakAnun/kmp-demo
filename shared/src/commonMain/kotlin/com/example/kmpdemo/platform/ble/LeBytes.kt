package com.example.kmpdemo.platform.ble

internal fun hex4(value: Int): String = (value and 0xFFFF).toString(16).uppercase().padStart(4, '0')

internal fun hexByte(value: Int): String = (value and 0xFF).toString(16).uppercase().padStart(2, '0')

internal class LeWriter {
    private val out = ArrayList<Byte>()

    fun u8(value: Int) {
        out += (value and 0xFF).toByte()
    }

    fun u16(value: Int) {
        u8(value)
        u8(value shr 8)
    }

    fun bytes(value: ByteArray) {
        value.forEach { out += it }
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}

internal class LeReader(private val data: ByteArray) {
    var offset: Int = 0
        private set

    fun remaining(): Int = data.size - offset

    fun u8(): Int {
        check(remaining() >= 1) { "BLE 字段被截断" }
        return data[offset++].toInt() and 0xFF
    }

    fun u16(): Int = u8() or (u8() shl 8)

    fun bytes(count: Int): ByteArray {
        check(count >= 0 && remaining() >= count) { "BLE 字段被截断" }
        return data.copyOfRange(offset, offset + count).also { offset += count }
    }

    fun rest(): ByteArray = bytes(remaining())
}
