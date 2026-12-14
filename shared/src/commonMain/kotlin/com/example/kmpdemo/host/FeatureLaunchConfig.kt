package com.example.kmpdemo.host

/**
 * 打开共享功能页的**唯一业务入参**（双端对齐）。
 * Android legacy 仅通过 Intent 传递本类型的字段，进入后再 [FeatureEntry.attach]。
 */
data class FeatureLaunchConfig(
    val shopId: String,
    val userId: String?,
)
