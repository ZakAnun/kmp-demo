package com.example.kmpdemo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.example.kmpdemo.assistant.CloudAccess
import com.example.kmpdemo.host.FeatureEntry
import com.example.kmpdemo.host.FeatureLaunchConfig
import com.example.kmpdemo.host.SimpleHostContext
import com.example.kmpdemo.ui.SharedFeatureHostContent
import com.example.kmpdemo.ui.SharedFeatureScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CloudAccess.install(BuildConfig.DEEPSEEK_API_KEY)
        FeatureEntry.attach(FeatureLaunchConfig(shopId = "sample-shop-001", userId = "sample-user"))
        setContent {
            SharedFeatureHostContent {
                SharedFeatureScreen()
            }
        }
    }

    override fun onDestroy() {
        FeatureEntry.clear()
        super.onDestroy()
    }
}
