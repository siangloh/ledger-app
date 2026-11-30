package com.siangloh.ledger.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SharedDeepLinkBusTest {
    @Test
    fun emitAndConsumeUpdatesPendingRouteAtomically() {
        SharedDeepLinkBus.consume()
        assertNull(SharedDeepLinkBus.pendingRoute.value)

        SharedDeepLinkBus.emit("  smart-paste  ")
        assertEquals("smart-paste", SharedDeepLinkBus.pendingRoute.value)
        assertEquals("smart-paste", SharedDeepLinkBus.consume())
        assertNull(SharedDeepLinkBus.pendingRoute.value)
        assertNull(SharedDeepLinkBus.consume())
    }

    @Test
    fun blankRouteIsIgnored() {
        SharedDeepLinkBus.consume()
        SharedDeepLinkBus.emit("   ")
        assertNull(SharedDeepLinkBus.pendingRoute.value)
    }
}
