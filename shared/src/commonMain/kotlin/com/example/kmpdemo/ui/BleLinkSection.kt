package com.example.kmpdemo.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.kmpdemo.platform.ble.BleAssignedNumbers
import com.example.kmpdemo.platform.ble.BleLinkReport
import com.example.kmpdemo.platform.ble.GattProcedures
import com.example.kmpdemo.platform.ble.PublicBleStacks

fun LazyListScope.bleLinkItems(
    report: BleLinkReport?,
    catalogOpen: Boolean,
    onToggleCatalog: () -> Unit,
) {
    item(key = "ble-link") {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            ),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("BLE 链路", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                if (report == null) {
                    Text("正在走 PHY → GATT", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(
                        "MTU ${report.negotiatedMtu} · 电量 ${report.batteryLevel}% · ${report.services.joinToString("、")}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    report.steps.forEach { step ->
                        Text(step.node, style = MaterialTheme.typography.labelMedium)
                        Text(step.title, style = MaterialTheme.typography.bodySmall)
                        Text(step.detail, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(4.dp))
                    }
                    report.probe.sightings.take(4).forEach { sighting ->
                        val title = sighting.name ?: sighting.address ?: "未命名"
                        val rssi = sighting.rssi?.let { " $it dBm" }.orEmpty()
                        Text("· $title$rssi", style = MaterialTheme.typography.bodySmall)
                        val extra = listOfNotNull(
                            sighting.manufacturer,
                            sighting.serviceUuids.takeIf { it.isNotEmpty() }?.joinToString(","),
                            sighting.summary.takeIf { it.isNotBlank() && it != sighting.name },
                        ).joinToString(" · ")
                        if (extra.isNotBlank()) {
                            Text(extra, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Text(
                        "GATT 过程 ${GattProcedures.all.count { it.implemented }}/${GattProcedures.all.size} 已执行",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        "公开目录：服务 ${BleAssignedNumbers.services.size} · 特征 ${BleAssignedNumbers.characteristics.size} · 描述符 ${BleAssignedNumbers.descriptors.size} · AD ${BleAssignedNumbers.adTypes.size} · 协议栈 ${PublicBleStacks.all.size}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    TextButton(onClick = onToggleCatalog) {
                        Text(if (catalogOpen) "收起公开目录" else "展开公开目录")
                    }
                }
            }
        }
    }
    if (catalogOpen && report != null) {
        item(key = "ble-procedures") {
            Text("GATT 客户端过程", style = MaterialTheme.typography.titleSmall)
        }
        items(GattProcedures.all, key = { "proc-${it.name}" }) { procedure ->
            Text(
                "${if (procedure.implemented) "已执行" else "仅列入"}  ${procedure.name}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        item(key = "ble-stacks-title") {
            Text("公开协议栈", style = MaterialTheme.typography.titleSmall)
        }
        items(PublicBleStacks.all, key = { "stack-${it.name}" }) { stack ->
            Text("${stack.name} · ${stack.where}", style = MaterialTheme.typography.bodySmall)
        }
        catalogGroup("服务", "svc", BleAssignedNumbers.services)
        catalogGroup("特征", "chr", BleAssignedNumbers.characteristics)
        catalogGroup("描述符", "dsc", BleAssignedNumbers.descriptors)
        catalogGroup("广播数据类型", "ad", BleAssignedNumbers.adTypes)
    }
}

private fun LazyListScope.catalogGroup(
    title: String,
    prefix: String,
    items: List<com.example.kmpdemo.platform.ble.AssignedNumber>,
) {
    item(key = "$prefix-title") {
        Text(title, style = MaterialTheme.typography.titleSmall)
    }
    items(items, key = { "$prefix-${it.id}" }) { number ->
        Text(
            "0x${number.id.toString(16).uppercase().padStart(4, '0')}  ${number.name}",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
