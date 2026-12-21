package com.example.kmpdemo.platform

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import com.example.kmpdemo.platform.ble.AdvertisingData
import com.example.kmpdemo.platform.ble.BleAssignedNumbers
import com.example.kmpdemo.platform.ble.BleSighting
import com.example.kmpdemo.platform.ble.CompanyId
import com.example.kmpdemo.platform.ble.LeControllerProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private fun applicationContext(): Context? =
    try {
        val clazz = Class.forName("android.app.ActivityThread")
        val method = clazz.getMethod("currentApplication")
        method.invoke(null) as Context
    } catch (_: Exception) {
        null
    }

actual class BleScanner {
    actual suspend fun readSummary(): BluetoothSummary = withContext(Dispatchers.Default) {
        val ctx = applicationContext() ?: return@withContext BluetoothSummary(
            adapterSupported = false,
            isBluetoothOn = false,
            pairedDeviceCount = 0,
            firstPairedName = null,
            note = "无法获取 ApplicationContext，宿主请注入 Context 后再读蓝牙",
        )

        val adapter =
            (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
            ?: return@withContext BluetoothSummary(
                adapterSupported = false,
                isBluetoothOn = false,
                pairedDeviceCount = 0,
                firstPairedName = null,
                note = "设备不支持蓝牙",
            )

        if (!adapter.isEnabled) {
            return@withContext BluetoothSummary(
                adapterSupported = true,
                isBluetoothOn = false,
                pairedDeviceCount = 0,
                firstPairedName = null,
                note = "请在系统设置中打开蓝牙后重试",
            )
        }

        return@withContext try {
            val paired = adapter.bondedDevices ?: emptySet()
            val first = paired.firstOrNull()
            BluetoothSummary(
                adapterSupported = true,
                isBluetoothOn = true,
                pairedDeviceCount = paired.size,
                firstPairedName = first?.name?.takeIf { it.isNotBlank() } ?: first?.address,
                note = "平台：Android 已配对设备（bondedDevices）",
            )
        } catch (se: SecurityException) {
            BluetoothSummary(
                adapterSupported = true,
                isBluetoothOn = true,
                pairedDeviceCount = 0,
                firstPairedName = null,
                note = "Android 12+ 需要 BLUETOOTH_CONNECT 权限后才能读取配对列表（${se.message}）",
            )
        }
    }

    actual suspend fun probeLeController(): LeControllerProbe = withContext(Dispatchers.Default) {
        val ctx = applicationContext() ?: return@withContext LeControllerProbe.failed(
            "无法获取 ApplicationContext，宿主请注入 Context 后再扫描",
        )
        val adapter = try {
            (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        } catch (se: SecurityException) {
            return@withContext LeControllerProbe.failed("读取蓝牙适配器被拒绝（${se.message}）")
        } ?: return@withContext LeControllerProbe(
            supported = false,
            poweredOn = false,
            features = emptyList(),
            sightings = emptyList(),
            note = "设备不支持蓝牙",
        )
        val features = leFeatures(adapter)
        val enabled = try {
            adapter.isEnabled
        } catch (se: SecurityException) {
            return@withContext LeControllerProbe(
                supported = true,
                poweredOn = null,
                features = features,
                sightings = emptyList(),
                note = "读取蓝牙开关需要 BLUETOOTH_CONNECT（${se.message}）",
            )
        }
        if (!enabled) {
            return@withContext LeControllerProbe(
                supported = true,
                poweredOn = false,
                features = features,
                sightings = emptyList(),
                note = "蓝牙未打开，链路演练仍可用，扫描要等系统蓝牙开启",
            )
        }
        val scanner = try {
            adapter.bluetoothLeScanner
        } catch (se: SecurityException) {
            return@withContext LeControllerProbe(
                supported = true,
                poweredOn = true,
                features = features,
                sightings = emptyList(),
                note = "没有 BLUETOOTH_SCAN 权限（${se.message}）",
            )
        } ?: return@withContext LeControllerProbe(
            supported = false,
            poweredOn = true,
            features = features,
            sightings = emptyList(),
            note = "这个适配器没有 BLE Scanner",
        )
        try {
            val outcome = scan(scanner)
            LeControllerProbe(
                supported = true,
                poweredOn = true,
                features = features,
                sightings = outcome.sightings,
                note = outcome.failure
                    ?: if (outcome.sightings.isEmpty()) "已扫描 1.2 秒，没有听到广播" else "Android LE 扫描 1.2 秒",
            )
        } catch (se: SecurityException) {
            LeControllerProbe(
                supported = true,
                poweredOn = true,
                features = features,
                sightings = emptyList(),
                note = "扫描被拒绝。Android 12+ 需要 BLUETOOTH_SCAN，更早版本还需要定位权限（${se.message}）",
            )
        }
    }
}

private fun leFeatures(adapter: BluetoothAdapter): List<String> {
    val features = mutableListOf<String>()
    try {
        if (adapter.bluetoothLeScanner != null) features += "LE"
        if (adapter.isMultipleAdvertisementSupported) features += "Multi-Advertising"
        if (adapter.isOffloadedFilteringSupported) features += "Offloaded Filtering"
        if (adapter.isOffloadedScanBatchingSupported) features += "Offloaded Scan Batching"
        if (Build.VERSION.SDK_INT >= 26) {
            if (adapter.isLe2MPhySupported) features += "LE 2M PHY"
            if (adapter.isLeCodedPhySupported) features += "LE Coded PHY"
            if (adapter.isLeExtendedAdvertisingSupported) features += "Extended Advertising"
            if (adapter.isLePeriodicAdvertisingSupported) features += "Periodic Advertising"
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            adapter.isLeAudioSupported == BluetoothStatusCodes.FEATURE_SUPPORTED
        ) {
            features += "LE Audio"
        }
    } catch (_: SecurityException) {
        features += "特性读取被权限拦住"
    }
    return features
}

private data class ScanOutcome(val sightings: List<BleSighting>, val failure: String?)

private suspend fun scan(scanner: android.bluetooth.le.BluetoothLeScanner): ScanOutcome {
    val found = LinkedHashMap<String, BleSighting>()
    val lock = Any()
    var failure: String? = null
    val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val address = try {
                result.device?.address
            } catch (_: SecurityException) {
                null
            } ?: return
            val record = result.scanRecord
            val parsed = record?.bytes?.let { AdvertisingData.parse(it) }
            val name = record?.deviceName ?: try {
                result.device?.name
            } catch (_: SecurityException) {
                null
            }
            val company = parsed?.manufacturerCompanyId()
            val sighting = BleSighting(
                name = name,
                address = address,
                rssi = result.rssi,
                serviceUuids = parsed?.serviceUuids16()?.map { uuid ->
                    BleAssignedNumbers.service(uuid) ?: uuid.toString(16).uppercase()
                }.orEmpty(),
                manufacturer = company?.let { CompanyId.name(it) },
                summary = parsed?.summary().orEmpty(),
            )
            synchronized(lock) {
                if (found.size < 12) found[address] = sighting
            }
        }

        override fun onScanFailed(errorCode: Int) {
            synchronized(lock) {
                failure = scanFailure(errorCode)
            }
        }
    }
    val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
    scanner.startScan(null, settings, callback)
    try {
        delay(1_200)
    } finally {
        try {
            scanner.stopScan(callback)
        } catch (_: SecurityException) {
        }
    }
    return synchronized(lock) { ScanOutcome(found.values.toList(), failure) }
}

private fun scanFailure(code: Int): String = when (code) {
    ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "扫描已经在进行"
    ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "扫描注册失败"
    ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> "扫描内部错误"
    ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "设备不支持这次扫描"
    ScanCallback.SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES -> "扫描硬件资源不足"
    ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY -> "扫描太频繁"
    else -> "扫描失败（$code）"
}
