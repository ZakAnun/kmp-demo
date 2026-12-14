package com.example.kmpdemo.host

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FeatureEntryTest {
    @AfterTest
    fun tearDown() {
        FeatureEntry.clear()
    }

    @Test
    fun attachConfigExposesShopId() {
        val config = FeatureLaunchConfig(shopId = "s1", userId = "u1")
        FeatureEntry.attach(config)
        assertEquals("s1", SharedFeatureRuntime.requireHostContext().shopId)
        assertEquals(config, SharedFeatureRuntime.requireHostContext().launchConfig)
    }

    @Test
    fun clearRemovesContext() {
        FeatureEntry.attach(FeatureLaunchConfig("a", null))
        FeatureEntry.clear()
        assertNull(SharedFeatureRuntime.currentHostContext())
    }
}
