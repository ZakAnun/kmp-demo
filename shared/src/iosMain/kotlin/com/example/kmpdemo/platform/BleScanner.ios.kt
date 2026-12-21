package com.example.kmpdemo.platform

import com.example.kmpdemo.platform.ble.BleSighting
import com.example.kmpdemo.platform.ble.CompanyId
import com.example.kmpdemo.platform.ble.LeControllerProbe
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreBluetooth.CBAdvertisementDataLocalNameKey
import platform.CoreBluetooth.CBAdvertisementDataManufacturerDataKey
import platform.CoreBluetooth.CBAdvertisementDataServiceUUIDsKey
import platform.CoreBluetooth.CBCentralManager
import platform.CoreBluetooth.CBCentralManagerDelegateProtocol
import platform.CoreBluetooth.CBManagerStatePoweredOff
import platform.CoreBluetooth.CBManagerStatePoweredOn
import platform.CoreBluetooth.CBManagerStateUnauthorized
import platform.CoreBluetooth.CBManagerStateUnsupported
import platform.CoreBluetooth.CBPeripheral
import platform.CoreBluetooth.CBUUID
import platform.Foundation.NSData
import platform.Foundation.NSNumber
import platform.darwin.NSObject

actual class BleScanner {
    actual suspend fun readSummary(): BluetoothSummary = withContext(Dispatchers.Default) {
        // iOS 不对外暴露「已配对 BLE 设备」列表。周围设备走 probeLeController 的 CoreBluetooth 扫描。
        BluetoothSummary(
            adapterSupported = true,
            isBluetoothOn = true,
            pairedDeviceCount = 0,
            firstPairedName = null,
            note = "平台：iOS 不提供系统配对列表，周围 BLE 设备由 CoreBluetooth 扫描",
        )
    }

    actual suspend fun probeLeController(): LeControllerProbe = withContext(Dispatchers.Main) {
        val sightings = LinkedHashMap<String, BleSighting>()
        val stateReady = CompletableDeferred<Unit>()
        var supported: Boolean? = null
        var poweredOn: Boolean? = null
        var note = "控制器状态尚未就绪"
        fun finishState() {
            if (!stateReady.isCompleted) stateReady.complete(Unit)
        }
        val delegate = object : NSObject(), CBCentralManagerDelegateProtocol {
            override fun centralManagerDidUpdateState(central: CBCentralManager) {
                when (central.state) {
                    CBManagerStatePoweredOn -> {
                        supported = true
                        poweredOn = true
                        note = "CoreBluetooth 已打开"
                        finishState()
                    }
                    CBManagerStatePoweredOff -> {
                        supported = true
                        poweredOn = false
                        note = "蓝牙已关闭"
                        finishState()
                    }
                    CBManagerStateUnauthorized -> {
                        supported = true
                        poweredOn = false
                        note = "系统没有授予蓝牙权限"
                        finishState()
                    }
                    CBManagerStateUnsupported -> {
                        supported = false
                        poweredOn = false
                        note = "设备不支持 BLE"
                        finishState()
                    }
                    else -> note = "控制器正在复位或状态未知"
                }
            }

            override fun centralManager(
                central: CBCentralManager,
                didDiscoverPeripheral: CBPeripheral,
                advertisementData: Map<Any?, *>,
                RSSI: NSNumber,
            ) {
                if (sightings.size >= 12) return
                val id = didDiscoverPeripheral.identifier.UUIDString
                val name = advertisementData[CBAdvertisementDataLocalNameKey] as? String
                    ?: didDiscoverPeripheral.name
                val uuids = (advertisementData[CBAdvertisementDataServiceUUIDsKey] as? List<*>)
                    ?.mapNotNull { (it as? CBUUID)?.UUIDString }
                    .orEmpty()
                val company = (advertisementData[CBAdvertisementDataManufacturerDataKey] as? NSData)
                    ?.companyId()
                sightings[id] = BleSighting(
                    name = name,
                    address = id,
                    rssi = RSSI.intValue,
                    serviceUuids = uuids,
                    manufacturer = company?.let { CompanyId.name(it) },
                    summary = buildString {
                        name?.let { append(it) }
                        if (uuids.isNotEmpty()) {
                            if (isNotEmpty()) append(" · ")
                            append(uuids.joinToString(","))
                        }
                    },
                )
            }
        }
        val manager = CBCentralManager(delegate = delegate, queue = null)
        try {
            if (withTimeoutOrNull(15_000) { stateReady.await() } == null && !stateReady.isCompleted) {
                note = "等待蓝牙状态超时"
            }
            if (poweredOn == true) {
                manager.scanForPeripheralsWithServices(null, null)
                note = "CoreBluetooth 正在扫描"
                delay(1_200)
            }
        } finally {
            manager.stopScan()
        }
        // delegate 在系统侧是弱引用，扫描结束前必须仍被这份局部变量持有。
        check(manager.delegate === delegate)
        LeControllerProbe(
            supported = supported,
            poweredOn = poweredOn,
            features = listOf("CoreBluetooth"),
            sightings = sightings.values.toList(),
            note = if (sightings.isEmpty()) note else "CoreBluetooth 扫描 1.2 秒，听到 ${sightings.size} 个广播",
        )
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.companyId(): Int? {
    val count = length.toInt()
    if (count < 2 || bytes == null) return null
    val raw = bytes!!.readBytes(2)
    return (raw[0].toInt() and 0xFF) or ((raw[1].toInt() and 0xFF) shl 8)
}
