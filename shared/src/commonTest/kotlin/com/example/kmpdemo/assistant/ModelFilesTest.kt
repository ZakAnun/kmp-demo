package com.example.kmpdemo.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelFilesTest {
    @Test
    fun gemmaSizeWindowAcceptsCardSize() {
        assertTrue(modelFileAccepted(BUNDLED_GEMMA_1B, 584_000_000))
    }

    @Test
    fun gemmaRejectsTinyFile() {
        assertFalse(modelFileAccepted(BUNDLED_GEMMA_1B, 1024))
    }

    @Test
    fun functionGemmaRejectsNpuSizedStandIn() {
        assertFalse(modelFileAccepted(BUNDLED_FUNCTION_GEMMA, 50_000_000))
    }

    @Test
    fun functionGemmaAcceptsMobileActionsSize() {
        assertTrue(modelFileAccepted(BUNDLED_FUNCTION_GEMMA, 289_000_000))
    }

    @Test
    fun iosShareIsNotAUrl() {
        assertEquals(IosExecution.Share, classifyIosCommand(OsCommand("share")))
    }

    @Test
    fun iosUrlStaysUrl() {
        assertEquals(IosExecution.OpenUrl("https://example.com"), classifyIosCommand(OsCommand("https://example.com")))
    }

    @Test
    fun iosCalendarUrlOpensCalendar() {
        assertEquals(IosExecution.OpenUrl("calshow://"), classifyIosCommand(OsCommand("calshow://")))
    }

    @Test
    fun iosBlankIsRejected() {
        assertEquals(IosExecution.Rejected, classifyIosCommand(OsCommand(" ")))
    }
}
