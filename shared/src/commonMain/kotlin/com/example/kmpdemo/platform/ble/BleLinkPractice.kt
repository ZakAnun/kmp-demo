package com.example.kmpdemo.platform.ble

data class BleLinkStep(
    val node: String,
    val title: String,
    val detail: String,
)

data class BleLinkReport(
    val steps: List<BleLinkStep>,
    val services: List<String>,
    val batteryLevel: Int,
    val negotiatedMtu: Int,
    val pairing: String,
    val notificationHandle: Int,
    val advertisementBytes: Int,
    val probe: LeControllerProbe,
)

/**
 * 把一次 BLE 连接真正跑过控制器、主机和 GATT。
 * 广播、建链、HCI、L2CAP、ATT、SMP 都在内存里编解码；GATT 对端是 [sampleBatteryPeripheral]。
 * [probe] 是本机控制器扫到的广播，挂在 GAP 这一步。
 */
fun runBleLinkPractice(probe: LeControllerProbe = LeControllerProbe.notScanned()): BleLinkReport {
    val advertisement = AdvertisingData.build(
        listOf(
            AdvertisingData.flags(AdFlags.LE_GENERAL_DISCOVERABLE or AdFlags.BR_EDR_NOT_SUPPORTED),
            AdvertisingData.completeLocalName("kmp-demo"),
            AdvertisingData.complete16BitServices(GattUuid.BATTERY_SERVICE),
        ),
    )
    val parsedAd = AdvertisingData.parse(advertisement)
    val advertiser = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66)
    val advPdu = LinkLayerPdu.advInd(advertiser, advertisement)
    val adv = LinkLayerPdu.parseAdvInd(advPdu)

    val parameters = ConnectionParameters(intervalUnits = 24, latency = 0, supervisionTimeoutUnits = 72)
    val checked = parameters.validate()
    check(checked.accepted) { checked.reason }
    val connectPdu = LinkLayerPdu.connectInd(
        initiatorAddress = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06),
        advertiserAddress = advertiser,
        accessAddress = byteArrayOf(0xDE.toByte(), 0x56, 0x34, 0x12),
        crcInit = byteArrayOf(0x55, 0x55, 0x55),
        winSize = 1,
        winOffset = 0,
        parameters = parameters,
        channelMap = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x1F),
        hop = 8,
        sleepClockAccuracy = 0,
    )
    val connect = LinkLayerPdu.parseConnectInd(connectPdu)

    val hci = HciLe.connectionComplete(
        HciLeConnectionComplete(
            status = 0,
            connectionHandle = 0x0001,
            central = true,
            peerAddressType = LeAddressType.PUBLIC,
            peerAddress = advertiser,
            parameters = connect.parameters,
            centralClockAccuracy = 0,
        ),
    )
    val hciEvent = HciLe.parseConnectionComplete(hci)

    val server = sampleBatteryPeripheral(level = 73)
    val client = GattClient(server)
    val mtuRequest = AttCodec.encode(AttPdu.ExchangeMtuRequest(185))
    val l2capFrame = L2cap.parse(L2cap.frame(L2cap.CID_ATT, mtuRequest))
    val mtu = client.exchangeMtu(185)
    val services = client.discoverPrimaryServices()
    val battery = services.first { it.uuid == GattUuid.BATTERY_SERVICE }
    val characteristics = client.discoverCharacteristics(battery)
    val level = characteristics.first { it.uuid == GattUuid.BATTERY_LEVEL }
    val descriptors = client.discoverDescriptors(level)
    val cccd = descriptors.first { it.type == GattUuid.CCCD }
    val levelBytes = client.read(level.valueHandle)
    client.write(cccd.handle, byteArrayOf(0x01, 0x00))
    val cccdValue = client.read(cccd.handle)
    val notification = AttCodec.decode(server.notify(level.valueHandle) ?: error("CCCD 已打开但没有 Notification"))
    val gap = services.first { it.uuid == GattUuid.GAP }
    val gapCharacteristics = client.discoverCharacteristics(gap)
    val serial = gapCharacteristics.first { it.uuid == GattUuid.SERIAL_NUMBER }
    val serialBytes = client.read(serial.valueHandle)
    val alert = gapCharacteristics.first { it.uuid == GattUuid.ALERT_LEVEL }
    client.write(alert.valueHandle, byteArrayOf(0x01))
    client.writeWithoutResponse(alert.valueHandle, byteArrayOf(0x00))
    val alertCccd = client.discoverDescriptors(alert).first { it.type == GattUuid.CCCD }
    client.write(alertCccd.handle, byteArrayOf(0x02, 0x00))
    val indication = AttCodec.decode(server.indicate(alert.valueHandle) ?: error("CCCD 已打开但没有 Indication"))
    check(indication is AttPdu.Indication)
    check(server.handle(AttCodec.encode(AttPdu.Confirmation)) == null)

    val initiator = PairingFields(
        io = IoCapability.KEYBOARD_DISPLAY,
        oob = false,
        mitm = true,
        secureConnections = true,
        bonding = true,
    )
    val responder = initiator.copy(io = IoCapability.DISPLAY_YES_NO)
    val decision = PairingMethod.select(initiator, responder)
    val pairingRequest = PairingMethod.pairingPdu(0x01, initiator)

    val scanLine = buildString {
        append(probe.note)
        if (probe.features.isNotEmpty()) append("。能力：").append(probe.features.joinToString("、"))
        if (probe.sightings.isNotEmpty()) append("。听到 ").append(probe.sightings.size).append(" 个广播")
    }

    val steps = listOf(
        BleLinkStep(
            "PHY",
            "物理信道",
            "${LePhy.LE_1M.label} ${LePhy.LE_1M.bitsPerSecond / 1000} kbps。广播信道 ${LeChannels.describeAdvertising()}",
        ),
        BleLinkStep(
            "Link Layer",
            "${LegacyPduType.name(adv.header.pduType)} → ${LegacyPduType.name(connect.header.pduType)}",
            "广播 ${adv.advertisingData.size} 字节；Hop ${connect.hop}，${checked.reason}",
        ),
        BleLinkStep(
            "HCI",
            "LE Connection Complete",
            "句柄 0x${hex4(hciEvent.connectionHandle)}，角色 ${if (hciEvent.central) "Central" else "Peripheral"}，${hciEvent.peerAddressType.label}",
        ),
        BleLinkStep(
            "L2CAP",
            "固定信道",
            "${L2cap.cidName(l2capFrame.cid)} CID 0x${hex4(l2capFrame.cid)}，承载 ${l2capFrame.payload.size} 字节 ATT；SMP 在 CID 0x${hex4(L2cap.CID_SMP)}",
        ),
        BleLinkStep(
            "ATT",
            "Exchange MTU",
            "Client Rx 185 / Server Rx ${server.serverRxMtu} → ATT_MTU $mtu（默认 ${AttCodec.DEFAULT_MTU}）",
        ),
        BleLinkStep(
            "SMP",
            "配对方法",
            "${decision.describe()}。Pairing Request ${pairingRequest.size} 字节，AuthReq 0x${hexByte(pairingRequest[3].toInt())}",
        ),
        BleLinkStep(
            "GATT",
            "发现、读取、通知",
            services.joinToString("、") { it.name } +
                "。${level.name}=${levelBytes[0].toInt() and 0xFF}% ，CCCD 读回 0x${hex4(cccdValue[0].toInt() and 0xFF)} 后收到 Notification" +
                "。长读 ${serialBytes.size} 字节，Write / Write Command 写过 Alert Level，Indication 已确认",
        ),
        BleLinkStep(
            "GAP",
            "广播数据与本机扫描",
            (parsedAd.summary().ifBlank { "无 AD" }) + "。$scanLine",
        ),
    )
    val notificationHandle = (notification as AttPdu.Notification).handle
    return BleLinkReport(
        steps = steps,
        services = services.map { it.name },
        batteryLevel = levelBytes[0].toInt() and 0xFF,
        negotiatedMtu = mtu,
        pairing = decision.describe(),
        notificationHandle = notificationHandle,
        advertisementBytes = advertisement.size,
        probe = probe,
    )
}
