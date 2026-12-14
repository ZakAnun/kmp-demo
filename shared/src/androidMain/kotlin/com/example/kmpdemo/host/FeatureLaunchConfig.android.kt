package com.example.kmpdemo.host

import android.content.Intent
import com.example.kmpdemo.ui.SharedFeatureActivity

/** 从 Intent extras 解析 [FeatureLaunchConfig]（Android legacy 入口）。 */
fun readFeatureLaunchConfig(intent: Intent): FeatureLaunchConfig =
    FeatureLaunchConfig(
        shopId = intent.getStringExtra(SharedFeatureActivity.EXTRA_SHOP_ID) ?: DEFAULT_SHOP_ID,
        userId = intent.getStringExtra(SharedFeatureActivity.EXTRA_USER_ID),
    )

fun Intent.putFeatureLaunchConfig(config: FeatureLaunchConfig): Intent =
    apply {
        putExtra(SharedFeatureActivity.EXTRA_SHOP_ID, config.shopId)
        putExtra(SharedFeatureActivity.EXTRA_USER_ID, config.userId)
    }

/** Android Intent legacy 路径的默认 shopId。 */
const val DEFAULT_SHOP_ID = "unknown-shop"
