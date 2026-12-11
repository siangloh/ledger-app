package com.siangloh.ledger.parser

import com.siangloh.ledger.data.entities.LocalAccount
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SmartPasteHelperTest {

    @Test
    fun parsesTouchNGoPaymentMessage() {
        val result = SmartPasteHelper.parseClipboardTransaction(
            "Touch 'n Go eWallet: You have paid RM 18.50 to ZUS Coffee."
        )
        assertNotNull(result)
        assertEquals(18.50, result.amount, 0.001)
        assertEquals("expense", result.type)
        assertEquals("餐饮", result.category)
        assertEquals("Touch 'n Go", result.channel)
    }

    @Test
    fun parsesMaybankIncomeMessage() {
        val result = SmartPasteHelper.parseClipboardTransaction(
            "Maybank2u: You have received RM 250.00 from JOHN DOE via DuitNow."
        )
        assertNotNull(result)
        assertEquals(250.00, result.amount, 0.001)
        assertEquals("income", result.type)
        assertEquals("Maybank", result.channel)
    }

    @Test
    fun ignoresPromotionalAndOtpMessages() {
        assertNull(SmartPasteHelper.parseClipboardTransaction("Get up to RM 88 cashback when you spend RM 50!"))
        assertNull(SmartPasteHelper.parseClipboardTransaction("Your Maybank TAC OTP code is 123456 for RM 100.00"))
        assertNull(SmartPasteHelper.parseClipboardTransaction(""))
        assertNull(SmartPasteHelper.parseClipboardTransaction(null))
    }

    @Test
    fun matchesAccountIdByChannelName() {
        val accounts = listOf(
            LocalAccount(id = 1, name = "现金", type = "cash", balance = 100.0),
            LocalAccount(id = 2, name = "GrabPay eWallet", type = "e_wallet", balance = 80.0),
            LocalAccount(id = 3, name = "TNG eWallet", type = "ewallet", balance = 50.0),
            LocalAccount(id = 4, name = "Maybank MAE", type = "bank", balance = 1000.0),
            LocalAccount(id = 5, name = "ShopeePay", type = "e_wallet", balance = 40.0),
            LocalAccount(id = 6, name = "GXBank", type = "savings", balance = 500.0),
            LocalAccount(id = 7, name = "Boost Bank", type = "savings", balance = 200.0),
            LocalAccount(id = 8, name = "AEON Bank", type = "savings", balance = 150.0),
            LocalAccount(id = 9, name = "Wise", type = "e_wallet", balance = 300.0),
            LocalAccount(id = 10, name = "BigPay", type = "e_wallet", balance = 120.0),
            LocalAccount(id = 11, name = "Setel", type = "e_wallet", balance = 60.0),
            LocalAccount(id = 12, name = "Moomoo", type = "investment", balance = 2000.0),
            LocalAccount(id = 13, name = "Alipay", type = "e_wallet", balance = 100.0),
            LocalAccount(id = 14, name = "WeChat Pay", type = "e_wallet", balance = 90.0),
            LocalAccount(id = 15, name = "YouTrip", type = "e_wallet", balance = 150.0),
            LocalAccount(id = 16, name = "Revolut", type = "e_wallet", balance = 250.0),
            LocalAccount(id = 17, name = "PayPal", type = "e_wallet", balance = 180.0),
            LocalAccount(id = 18, name = "DBS", type = "savings", balance = 800.0),
            LocalAccount(id = 19, name = "Public Bank", type = "savings", balance = 600.0),
            LocalAccount(id = 20, name = "TrueMoney", type = "e_wallet", balance = 75.0)
        )
        assertEquals(3, SmartPasteHelper.matchAccountIdForChannel("Touch 'n Go", accounts))
        assertEquals(2, SmartPasteHelper.matchAccountIdForChannel("Grab", accounts))
        assertEquals(4, SmartPasteHelper.matchAccountIdForChannel("Maybank", accounts))
        assertEquals(5, SmartPasteHelper.matchAccountIdForChannel("ShopeePay", accounts))
        assertEquals(6, SmartPasteHelper.matchAccountIdForChannel("GXBank", accounts))
        assertEquals(6, SmartPasteHelper.matchAccountIdForChannel("GX Card", accounts))
        assertEquals(7, SmartPasteHelper.matchAccountIdForChannel("Boost Bank", accounts))
        assertEquals(8, SmartPasteHelper.matchAccountIdForChannel("AEON Bank", accounts))
        assertEquals(9, SmartPasteHelper.matchAccountIdForChannel("Wise", accounts))
        assertEquals(9, SmartPasteHelper.matchAccountIdForChannel("TransferWise", accounts))
        assertEquals(10, SmartPasteHelper.matchAccountIdForChannel("BigPay", accounts))
        assertEquals(11, SmartPasteHelper.matchAccountIdForChannel("Setel", accounts))
        assertEquals(12, SmartPasteHelper.matchAccountIdForChannel("Moomoo", accounts))
        assertEquals(13, SmartPasteHelper.matchAccountIdForChannel("Alipay", accounts))
        assertEquals(14, SmartPasteHelper.matchAccountIdForChannel("WeChat Pay", accounts))
        assertEquals(15, SmartPasteHelper.matchAccountIdForChannel("YouTrip", accounts))
        assertEquals(16, SmartPasteHelper.matchAccountIdForChannel("Revolut", accounts))
        assertEquals(17, SmartPasteHelper.matchAccountIdForChannel("PayPal", accounts))
        assertEquals(18, SmartPasteHelper.matchAccountIdForChannel("DBS", accounts))
        assertEquals(19, SmartPasteHelper.matchAccountIdForChannel("public_bank", accounts))
        assertEquals(19, SmartPasteHelper.matchAccountIdForChannel("MyPB", accounts))
        assertEquals(20, SmartPasteHelper.matchAccountIdForChannel("True Money", accounts))
        assertNull(SmartPasteHelper.matchAccountIdForChannel("银行/卡", accounts))
    }

    @Test
    fun parsesNewDigitalBankAndWalletNotificationsWithChannel() {
        val gx = SmartPasteHelper.parseClipboardTransaction(
            "GXBank: You have paid RM 25.00 to ZUS Coffee."
        )
        assertNotNull(gx)
        assertEquals("GXBank", gx.channel)
        assertEquals(25.0, gx.amount, 0.001)
    }
}
