package com.example.kmpdemo.platform.ble

/** SMP IO Capability，取值与 Core Spec Vol 3 Part H 一致。 */
enum class IoCapability(val code: Int) {
    DISPLAY_ONLY(0x00),
    DISPLAY_YES_NO(0x01),
    KEYBOARD_ONLY(0x02),
    NO_INPUT_NO_OUTPUT(0x03),
    KEYBOARD_DISPLAY(0x04),
}

enum class AssociationModel(val label: String, val providesMitm: Boolean) {
    JUST_WORKS("Just Works", false),
    PASSKEY_ENTRY("Passkey Entry", true),
    NUMERIC_COMPARISON("Numeric Comparison", true),
    OUT_OF_BAND("Out of Band", true),
}

data class PairingFields(
    val io: IoCapability,
    val oob: Boolean,
    val mitm: Boolean,
    val secureConnections: Boolean,
    val bonding: Boolean,
)

data class PairingDecision(
    val secureConnections: Boolean,
    val model: AssociationModel,
    val accepted: Boolean,
) {
    fun describe(): String {
        val generation = if (secureConnections) {
            "LE Secure Connections，LTK 由 P-256 ECDH 派生"
        } else {
            "Legacy Pairing，用 TK 派生 STK"
        }
        val mitm = if (accepted && model.providesMitm) "提供 MITM" else if (accepted) "不提供 MITM" else "不满足 MITM"
        return "$generation · ${model.label} · $mitm"
    }
}

/**
 * 关联模型选择。表与 Core Spec Vol 3 Part H 2.3.5.1 一致，
 * 并与 Linux `net/bluetooth/smp.c` 的 gen_method / sc_method 对齐。
 * Legacy 要双方都带 OOB 才走 Out of Band；LE Secure Connections 任一方带 OOB 即可。
 * 否则任一方要求 MITM 才查 IO 表，查表结果仍是 Just Works 则配对失败。
 */
object PairingMethod {
    private val justWorks = AssociationModel.JUST_WORKS
    private val passkey = AssociationModel.PASSKEY_ENTRY
    private val numeric = AssociationModel.NUMERIC_COMPARISON

    // 行是发起方，列是响应方：DisplayOnly, DisplayYesNo, KeyboardOnly, NoInputNoOutput, KeyboardDisplay
    private val legacy = listOf(
        listOf(justWorks, justWorks, passkey, justWorks, passkey),
        listOf(justWorks, justWorks, passkey, justWorks, passkey),
        listOf(passkey, passkey, passkey, justWorks, passkey),
        listOf(justWorks, justWorks, justWorks, justWorks, justWorks),
        listOf(passkey, passkey, passkey, justWorks, passkey),
    )

    private val secure = listOf(
        listOf(justWorks, justWorks, passkey, justWorks, passkey),
        listOf(justWorks, numeric, passkey, justWorks, numeric),
        listOf(passkey, passkey, passkey, justWorks, passkey),
        listOf(justWorks, justWorks, justWorks, justWorks, justWorks),
        listOf(passkey, numeric, passkey, justWorks, numeric),
    )

    fun select(initiator: PairingFields, responder: PairingFields): PairingDecision {
        val secureConnections = initiator.secureConnections && responder.secureConnections
        val oob = if (secureConnections) initiator.oob || responder.oob else initiator.oob && responder.oob
        val model = when {
            oob -> AssociationModel.OUT_OF_BAND
            !initiator.mitm && !responder.mitm -> AssociationModel.JUST_WORKS
            else -> {
                val table = if (secureConnections) secure else legacy
                table[initiator.io.code][responder.io.code]
            }
        }
        val mitmRequested = initiator.mitm || responder.mitm
        return PairingDecision(
            secureConnections = secureConnections,
            model = model,
            accepted = !mitmRequested || model.providesMitm,
        )
    }

    fun authReq(fields: PairingFields): Int {
        var value = if (fields.bonding) 0x01 else 0x00
        if (fields.mitm) value = value or 0x04
        if (fields.secureConnections) value = value or 0x08
        return value
    }

    /** Pairing Request / Response：opcode + IO + OOB + AuthReq + MaxKeySize + InitKeyDist + RespKeyDist。 */
    fun pairingPdu(opcode: Int, fields: PairingFields, maxKeySize: Int = 16): ByteArray {
        require(opcode == 0x01 || opcode == 0x02)
        require(maxKeySize in 7..16)
        val keys = if (fields.bonding) 0x02 or 0x04 else 0x00
        return byteArrayOf(
            opcode.toByte(),
            fields.io.code.toByte(),
            (if (fields.oob) 0x01 else 0x00).toByte(),
            authReq(fields).toByte(),
            maxKeySize.toByte(),
            keys.toByte(),
            keys.toByte(),
        )
    }
}
