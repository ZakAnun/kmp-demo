package com.example.kmpdemo.platform.ble

enum class BleStackRole {
    CONTROLLER,
    HOST,
    APP_API,
}

data class PublicBleStack(
    val name: String,
    val roles: Set<BleStackRole>,
    val where: String,
)

/**
 * 公开可对照的 BLE 实现。控制器固件多数在芯片里，不把闭源 SoftDevice 算进这份名单。
 */
object PublicBleStacks {
    val all: List<PublicBleStack> = listOf(
        PublicBleStack("Linux kernel Bluetooth + BlueZ", setOf(BleStackRole.HOST), "Linux HCI / L2CAP / ATT / GATT / SMP"),
        PublicBleStack("Zephyr Bluetooth", setOf(BleStackRole.CONTROLLER, BleStackRole.HOST), "Zephyr，host 与 controller 可拆开"),
        PublicBleStack("Apache NimBLE", setOf(BleStackRole.CONTROLLER, BleStackRole.HOST), "Mynewt；ESP-IDF 也移植了这份 host"),
        PublicBleStack("BTstack", setOf(BleStackRole.HOST), "BlueKitchen 嵌入式 host"),
        PublicBleStack("Android Fluoride", setOf(BleStackRole.HOST, BleStackRole.APP_API), "AOSP；应用 API 是 android.bluetooth.le"),
        PublicBleStack("ESP-IDF Bluedroid", setOf(BleStackRole.HOST), "从 Bluedroid 移植的 ESP32 host"),
        PublicBleStack("Apple CoreBluetooth", setOf(BleStackRole.APP_API), "iOS / macOS Central 与 Peripheral"),
        PublicBleStack("Windows WinRT Bluetooth LE", setOf(BleStackRole.APP_API), "Windows.Devices.Bluetooth"),
        PublicBleStack("Web Bluetooth", setOf(BleStackRole.APP_API), "浏览器 GATT Client"),
        PublicBleStack("Qt Bluetooth", setOf(BleStackRole.APP_API), "Qt Connectivity"),
        PublicBleStack("bleak", setOf(BleStackRole.APP_API), "Python GATT Client"),
        PublicBleStack("btleplug", setOf(BleStackRole.APP_API), "Rust 跨平台 GATT Client"),
        PublicBleStack("bluer", setOf(BleStackRole.APP_API), "Rust，走 BlueZ"),
        PublicBleStack("noble", setOf(BleStackRole.APP_API), "Node.js Central（@abandonware/noble）"),
        PublicBleStack("bleno", setOf(BleStackRole.APP_API), "Node.js Peripheral"),
        PublicBleStack("go-ble/ble", setOf(BleStackRole.HOST, BleStackRole.APP_API), "Go，在 HCI 之上做 ATT/GATT"),
        PublicBleStack("TinyGo bluetooth", setOf(BleStackRole.APP_API), "微控制器上接到上述协议栈的 API"),
    )
}
