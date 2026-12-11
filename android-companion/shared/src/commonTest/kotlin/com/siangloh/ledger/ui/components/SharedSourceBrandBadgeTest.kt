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
    fun resolvesBrokerAndInternationalWalletsWithIconsAndDarkMode() {
        val moomooLight = SharedSourceBrandHelper.resolveBadgeStyle("Moomoo", null, "manual", "", "en", isDark = false)
        assertNotNull(moomooLight)
        assertEquals("Moomoo", moomooLight.label)
        assertNotNull(moomooLight.fallbackIcon)

        val moomooDark = SharedSourceBrandHelper.resolveBadgeStyle("Moomoo", null, "manual", "", "en", isDark = true)
        assertNotNull(moomooDark)
        assertEquals("Moomoo", moomooDark.label)
        assertNotNull(moomooDark.fallbackIcon)

        assertEquals("Alipay", SharedSourceBrandHelper.resolveBadgeStyle("Alipay", null, "manual", "", "en")?.label)
        assertEquals("WeChat Pay", SharedSourceBrandHelper.resolveBadgeStyle("WeChat Pay", null, "manual", "", "en")?.label)
        assertEquals("YouTrip", SharedSourceBrandHelper.resolveBadgeStyle("YouTrip", null, "manual", "", "en")?.label)
        assertEquals("Revolut", SharedSourceBrandHelper.resolveBadgeStyle("Revolut", null, "manual", "", "en", isDark = true)?.label)
        assertEquals("PayPal", SharedSourceBrandHelper.resolveBadgeStyle("PayPal", null, "manual", "", "en")?.label)
        assertEquals("DBS", SharedSourceBrandHelper.resolveBadgeStyle("DBS", null, "manual", "", "en")?.label)
        assertEquals("TrueMoney", SharedSourceBrandHelper.resolveBadgeStyle("TrueMoney", null, "manual", "", "en")?.label)
        assertEquals("LINE Pay", SharedSourceBrandHelper.resolveBadgeStyle("LINE Pay", null, "manual", "", "en")?.label)
        assertEquals("PayPay", SharedSourceBrandHelper.resolveBadgeStyle("PayPay", null, "manual", "", "en")?.label)
        assertEquals("HLB", SharedSourceBrandHelper.resolveBadgeStyle(null, "HLB Savings", "manual", "", "en")?.label)
    }

    @Test
    fun doesNotFalsePositiveOnAeonRetailMerchants() {
        assertNull(SharedSourceBrandHelper.resolveBadgeStyle(null, null, "manual", "AEON Mall", "en"))
        assertNull(SharedSourceBrandHelper.resolveBadgeStyle(null, null, "manual", "AEON Big groceries", "en"))
        assertNull(SharedSourceBrandHelper.resolveBadgeStyle(null, null, "manual", "AEON Wellness", "en"))
        assertEquals("AEON", SharedSourceBrandHelper.resolveBadgeStyle(null, "AEON Bank", "manual", "", "en")?.label)
        assertEquals("AEON", SharedSourceBrandHelper.resolveBadgeStyle("aeon_bank", null, "manual", "", "en")?.label)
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
