package com.example.kmpdemo.platform

import com.example.kmpdemo.platform.ble.LeControllerProbe

/**
 * 平台蓝牙（expect/actual）。
 * [readSummary] 仍是经典蓝牙配对列表；[probeLeController] 走 BLE Central 扫描。
 */
expect class BleScanner() {
    suspend fun readSummary(): BluetoothSummary
    suspend fun probeLeController(): LeControllerProbe
}
