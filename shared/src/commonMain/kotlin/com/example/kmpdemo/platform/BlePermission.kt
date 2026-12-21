package com.example.kmpdemo.platform

import androidx.compose.runtime.Composable

/** 进入页面时向系统要 BLE 扫描所需的运行时权限。iOS 在创建 CBCentralManager 时才会弹窗。 */
@Composable
expect fun EnsureBleScanPermission()
