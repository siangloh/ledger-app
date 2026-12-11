package com.siangloh.ledger.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SharedSourceBrandBadgeTest {

    @Test
    fun resolvesMajorMalaysianChannelsAndApplePay() {
        assertEquals("Maybank", SharedSourceBrandHelper.resolveBadgeStyle("Maybank", null, "ios_shortcut_bank_sms", "", "zh")?.label)
        assertEquals("TNG", SharedSourceBrandHelper.resolveBadgeStyle("Touch 'n Go", null, "smart_paste", "", "zh")?.label)
        assertEquals("PB", SharedSourceBrandHelper.resolveBadgeStyle("Public Bank", null, "ios_shortcut_bank_sms", "", "en")?.label)
        assertEquals("Grab", SharedSourceBrandHelper.resolveBadgeStyle("Grab", null, "ios_shortcut_bank_sms", "", "ms")?.label)
        assertEquals("CIMB", SharedSourceBrandHelper.resolveBadgeStyle("CIMB", null, "ios_shortcut_bank_sms", "", "zh")?.label)
        assertEquals("GXBank", SharedSourceBrandHelper.resolveBadgeStyle("GXBank", null, "ios_shortcut_bank_sms", "", "zh")?.label)
        assertEquals("Boost", SharedSourceBrandHelper.resolveBadgeStyle("Boost Bank", null, "ios_shortcut_bank_sms", "", "en")?.label)
        assertEquals("AEON", SharedSourceBrandHelper.resolveBadgeStyle("AEON Bank", null, "ios_shortcut_bank_sms", "", "en")?.label)
        assertEquals("Wise", SharedSourceBrandHelper.resolveBadgeStyle("Wise", null, "ios_shortcut_bank_sms", "", "en")?.label)
        assertEquals("BigPay", SharedSourceBrandHelper.resolveBadgeStyle("BigPay", null, "ios_shortcut_bank_sms", "", "en")?.label)
        assertEquals("Setel", SharedSourceBrandHelper.resolveBadgeStyle("Setel", null, "ios_shortcut_bank_sms", "", "en")?.label)
        assertEquals("Apple Pay", SharedSourceBrandHelper.resolveBadgeStyle("Apple Pay", "信用卡", "ios_shortcut_apple_pay", "Starbucks", "zh")?.label)
    }

    @Test
    fun resolvesBrandFromAccountNameWhenChannelBlank() {
        val tng = SharedSourceBrandHelper.resolveBadgeStyle(null, "Touch 'n Go", "manual", "", "zh")
        assertNotNull(tng)
        assertEquals("TNG", tng.label)

        val cashEn = SharedSourceBrandHelper.resolveBadgeStyle(null, "现金", "manual", "", "en")
        assertNotNull(cashEn)
        assertEquals("Cash", cashEn.label)
    }

    @Test
    fun resolvesRecurringFallbackOrNullWhenEmpty() {
        val recurring = SharedSourceBrandHelper.resolveBadgeStyle(null, null, "recurring", "Netflix", "zh")
        assertNotNull(recurring)
        assertEquals("定期", recurring.label)

        assertNull(SharedSourceBrandHelper.resolveBadgeStyle(null, null, "manual", "Lunch", "en"))
    }
}
