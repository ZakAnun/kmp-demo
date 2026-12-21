package com.example.kmpdemo.platform.ble

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BleLinkTest {
    @Test
    fun advertisingChannelsUseTheSpecFrequencies() {
        assertEquals(2402, LeChannels.frequencyMhz(37))
        assertEquals(2426, LeChannels.frequencyMhz(38))
        assertEquals(2480, LeChannels.frequencyMhz(39))
        assertEquals(2404, LeChannels.frequencyMhz(0))
        assertEquals(0, LeChannels.rfChannel(37))
        assertEquals(12, LeChannels.rfChannel(38))
    }

    @Test
    fun advertisingDataRoundTripsFlagsNameServicesAndManufacturer() {
        val bytes = AdvertisingData.build(
            listOf(
                AdvertisingData.flags(AdFlags.LE_GENERAL_DISCOVERABLE or AdFlags.BR_EDR_NOT_SUPPORTED),
                AdvertisingData.completeLocalName("kmp-demo"),
                AdvertisingData.complete16BitServices(0x180F),
                AdvertisingData.manufacturer(0x004C, byteArrayOf(0x02)),
            ),
        )
        val parsed = AdvertisingData.parse(bytes)
        assertNull(parsed.error)
        assertEquals("kmp-demo", parsed.localName())
        assertEquals(listOf(0x180F), parsed.serviceUuids16())
        assertEquals(0x004C, parsed.manufacturerCompanyId())
        assertTrue(parsed.summary().contains("Battery Service"))
        assertTrue(bytes.size <= AdvertisingData.LEGACY_PAYLOAD_MAX)
    }

    @Test
    fun truncatedAdvertisingDataKeepsThePrefix() {
        val parsed = AdvertisingData.parse(byteArrayOf(0x05, 0x09, 0x41))
        assertTrue(parsed.structures.isEmpty())
        assertTrue(parsed.error?.contains("越过") == true)
    }

    @Test
    fun connectionParametersRejectATimeoutThatCannotCoverLatency() {
        val accepted = ConnectionParameters(24, 0, 72).validate()
        assertTrue(accepted.accepted)
        val rejected = ConnectionParameters(3200, 4, 3200).validate()
        assertFalse(rejected.accepted)
    }

    @Test
    fun connectIndRoundTripsTheLinkLayerFields() {
        val parameters = ConnectionParameters(24, 0, 72)
        val map = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x1F)
        val pdu = LinkLayerPdu.connectInd(
            initiatorAddress = byteArrayOf(1, 2, 3, 4, 5, 6),
            advertiserAddress = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66),
            accessAddress = byteArrayOf(0xDE.toByte(), 0x56, 0x34, 0x12),
            crcInit = byteArrayOf(0x55, 0x55, 0x55),
            winSize = 1,
            winOffset = 2,
            parameters = parameters,
            channelMap = map,
            hop = 8,
            sleepClockAccuracy = 0,
            initiatorRandom = true,
        )
        val parsed = LinkLayerPdu.parseConnectInd(pdu)
        assertEquals(LegacyPduType.CONNECT_IND, parsed.header.pduType)
        assertTrue(parsed.header.txAddRandom)
        assertEquals(8, parsed.hop)
        assertEquals(0, parsed.sleepClockAccuracy)
        assertEquals(parameters, parsed.parameters)
        assertContentEquals(map, parsed.channelMap)
    }

    @Test
    fun hciAndL2capWrapTheNegotiatedConnection() {
        val parameters = ConnectionParameters(24, 0, 72)
        val event = HciLe.connectionComplete(
            HciLeConnectionComplete(
                status = 0,
                connectionHandle = 0x0001,
                central = true,
                peerAddressType = LeAddressType.PUBLIC,
                peerAddress = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66),
                parameters = parameters,
                centralClockAccuracy = 0,
            ),
        )
        val parsed = HciLe.parseConnectionComplete(event)
        assertEquals(0x0001, parsed.connectionHandle)
        assertTrue(parsed.central)
        val frame = L2cap.parse(L2cap.frame(L2cap.CID_ATT, byteArrayOf(0x02, 0xB9.toByte(), 0x00)))
        assertEquals(L2cap.CID_ATT, frame.cid)
        assertEquals(3, frame.payload.size)
    }

    @Test
    fun gattClientDiscoversReadsNotifiesAndRejectsIllegalWrites() {
        val server = sampleBatteryPeripheral(73)
        val client = GattClient(server)
        assertEquals(185, client.exchangeMtu(185))
        val services = client.discoverPrimaryServices()
        assertEquals(listOf(GattUuid.GAP, GattUuid.BATTERY_SERVICE), services.map { it.uuid })
        val battery = services.last()
        val level = client.discoverCharacteristics(battery).single()
        assertEquals(GattUuid.BATTERY_LEVEL, level.uuid)
        val cccd = client.discoverDescriptors(level).single()
        assertEquals(GattUuid.CCCD, cccd.type)
        assertEquals(73, client.read(level.valueHandle).single().toInt())
        val denied = assertFailsWith<AttException> {
            client.write(level.valueHandle, byteArrayOf(1))
        }
        assertEquals(AttError.WRITE_NOT_PERMITTED, denied.code)
        val cccdDenied = assertFailsWith<AttException> {
            client.write(cccd.handle, byteArrayOf(0x02, 0x00))
        }
        assertEquals(AttError.CCCD_IMPROPERLY_CONFIGURED, cccdDenied.code)
        client.write(cccd.handle, byteArrayOf(0x01, 0x00))
        val notification = AttCodec.decode(server.notify(level.valueHandle)!!) as AttPdu.Notification
        assertEquals(level.valueHandle, notification.handle)
        assertEquals(73, notification.value.single().toInt())
    }

    @Test
    fun longReadUsesReadBlobAfterTheFirstMtuChunk() {
        val payload = ByteArray(40) { it.toByte() }
        val server = gattDatabase(serverRxMtu = AttCodec.DEFAULT_MTU) {
            primaryService(GattUuid.GAP) {
                characteristic(GattUuid.DEVICE_NAME, GattProperty.READ, payload)
            }
        }
        val value = GattClient(server).read(3)
        assertContentEquals(payload, value)
    }

    @Test
    fun secureConnectionsSelectNumericComparisonAndLegacyJustWorksDoesNotSatisfyMitm() {
        val keyboard = PairingFields(
            io = IoCapability.KEYBOARD_DISPLAY,
            oob = false,
            mitm = true,
            secureConnections = true,
            bonding = true,
        )
        val display = keyboard.copy(io = IoCapability.DISPLAY_YES_NO)
        val secure = PairingMethod.select(keyboard, display)
        assertEquals(AssociationModel.NUMERIC_COMPARISON, secure.model)
        assertTrue(secure.secureConnections)
        assertTrue(secure.accepted)
        val legacy = PairingMethod.select(
            keyboard.copy(secureConnections = false, io = IoCapability.DISPLAY_YES_NO),
            display.copy(secureConnections = false, io = IoCapability.DISPLAY_YES_NO),
        )
        assertEquals(AssociationModel.JUST_WORKS, legacy.model)
        assertFalse(legacy.accepted)
        val oob = PairingMethod.select(keyboard.copy(oob = true, mitm = false), display.copy(oob = true, mitm = false))
        assertEquals(AssociationModel.OUT_OF_BAND, oob.model)
        val oneSidedSecure = PairingMethod.select(
            keyboard.copy(oob = true, mitm = false),
            display.copy(oob = false, mitm = false),
        )
        assertEquals(AssociationModel.OUT_OF_BAND, oneSidedSecure.model)
        val oneSidedLegacy = PairingMethod.select(
            keyboard.copy(secureConnections = false, oob = true, mitm = false),
            display.copy(secureConnections = false, oob = false, mitm = false),
        )
        assertNotEquals(AssociationModel.OUT_OF_BAND, oneSidedLegacy.model)
        val pdu = PairingMethod.pairingPdu(0x01, keyboard)
        assertEquals(0x01, pdu[0].toInt())
        assertEquals(0x0D, pdu[3].toInt() and 0xFF)
    }

    @Test
    fun practiceWalksEveryNodeAndTheCatalogMatchesAssignedNumbers() {
        val report = runBleLinkPractice()
        assertEquals(
            listOf("PHY", "Link Layer", "HCI", "L2CAP", "ATT", "SMP", "GATT", "GAP"),
            report.steps.map { it.node },
        )
        assertEquals(73, report.batteryLevel)
        assertEquals(185, report.negotiatedMtu)
        assertTrue(report.pairing.contains("Numeric Comparison"))
        assertTrue(report.services.contains("Battery Service"))
        assertEquals("Battery Service", BleAssignedNumbers.service(0x180F))
        assertEquals("Battery Level", BleAssignedNumbers.characteristic(0x2A19))
        assertEquals("Client Characteristic Configuration", BleAssignedNumbers.descriptor(0x2902))
        assertEquals("Flags", BleAssignedNumbers.adType(0x01))
        assertEquals("Cookware Service", BleAssignedNumbers.service(0x185D))
        assertEquals("Voice Assistant Service", BleAssignedNumbers.service(0x185E))
        assertTrue(BleAssignedNumbers.services.size >= 70)
        assertTrue(BleAssignedNumbers.characteristics.size >= 200)
        assertTrue(BleAssignedNumbers.descriptors.size >= 20)
        assertTrue(BleAssignedNumbers.adTypes.size >= 40)
        assertTrue(GattProcedures.all.count { it.implemented } >= 12)
        assertTrue(PublicBleStacks.all.any { it.name.contains("CoreBluetooth") })
        assertTrue(PublicBleStacks.all.any { it.name.contains("Fluoride") })
        assertTrue(report.steps.first { it.node == "GATT" }.detail.contains("长读 200"))
    }

    @Test
    fun attRejectsShortMtuAndAZeroStartHandle() {
        val server = sampleBatteryPeripheral()
        val mtu = AttCodec.decode(server.handle(AttCodec.encode(AttPdu.ExchangeMtuRequest(22)))!!) as AttPdu.Error
        assertEquals(AttOpcode.EXCHANGE_MTU_REQ, mtu.requestOpcode)
        assertEquals(0x0000, mtu.handle)
        assertEquals(AttError.REQUEST_NOT_SUPPORTED, mtu.code)
        listOf(
            AttPdu.ReadByTypeRequest(0, 0x0005, GattUuid.CHARACTERISTIC),
            AttPdu.ReadByGroupTypeRequest(0, 0xFFFF, GattUuid.PRIMARY_SERVICE),
            AttPdu.FindInformationRequest(0, 0x0005),
        ).forEach { request ->
            val error = AttCodec.decode(server.handle(AttCodec.encode(request))!!) as AttPdu.Error
            assertEquals(AttError.INVALID_HANDLE, error.code)
        }
    }

    @Test
    fun readByTypeStopsAtTheFirstDifferentLength() {
        val server = gattDatabase {
            primaryService(GattUuid.GAP) {
                characteristic(GattUuid.DEVICE_NAME, GattProperty.READ, byteArrayOf(0x01))
                characteristic(GattUuid.DEVICE_NAME, GattProperty.READ, byteArrayOf(0x02, 0x03))
            }
        }
        val first = AttCodec.decode(
            server.handle(AttCodec.encode(AttPdu.ReadByTypeRequest(0x0001, 0xFFFF, GattUuid.DEVICE_NAME)))!!,
        ) as AttPdu.ReadByTypeResponse
        assertEquals(1, first.records.size)
        assertEquals(1, first.records.single().value.size)
        val nextStart = first.records.single().handle + 1
        val second = AttCodec.decode(
            server.handle(AttCodec.encode(AttPdu.ReadByTypeRequest(nextStart, 0xFFFF, GattUuid.DEVICE_NAME)))!!,
        ) as AttPdu.ReadByTypeResponse
        assertEquals(2, second.records.single().value.size)
    }

    @Test
    fun readByTypeDoesNotExceedTheMtu() {
        val server = gattDatabase {
            primaryService(GattUuid.GAP) {
                characteristic(GattUuid.DEVICE_NAME, GattProperty.READ, ByteArray(20) { 0x41 })
            }
        }
        val raw = server.handle(AttCodec.encode(AttPdu.ReadByTypeRequest(0x0001, 0xFFFF, GattUuid.DEVICE_NAME)))!!
        assertTrue(raw.size <= AttCodec.DEFAULT_MTU)
        val error = AttCodec.decode(raw) as AttPdu.Error
        assertEquals(AttError.INSUFFICIENT_RESOURCES, error.code)
    }

    @Test
    fun readBlobOfAShortValueIsAttributeNotLongAndTheClientKeepsTheFirstRead() {
        val value = ByteArray(AttCodec.DEFAULT_MTU - 1) { 0x41 }
        val server = gattDatabase {
            primaryService(GattUuid.GAP) {
                characteristic(GattUuid.DEVICE_NAME, GattProperty.READ, value)
            }
        }
        val blob = AttCodec.decode(server.handle(AttCodec.encode(AttPdu.ReadBlobRequest(0x0003, value.size)))!!) as AttPdu.Error
        assertEquals(AttError.ATTRIBUTE_NOT_LONG, blob.code)
        assertContentEquals(value, GattClient(server).read(0x0003))
    }

    @Test
    fun primaryServiceEndsBeforeTheNextSecondaryService() {
        val client = GattClient(
            gattDatabase {
                primaryService(GattUuid.GAP) {
                    characteristic(GattUuid.DEVICE_NAME, GattProperty.READ, "a".encodeToByteArray())
                }
                secondaryService(GattUuid.GATT) {
                    characteristic(GattUuid.APPEARANCE, GattProperty.READ, byteArrayOf(0, 0))
                }
            },
        )
        val primary = client.discoverPrimaryServices().single()
        assertEquals(GattUuid.GAP, primary.uuid)
        assertEquals(3, primary.end)
    }
}
