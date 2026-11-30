package com.siangloh.ledger.data

import com.siangloh.ledger.data.entities.LocalAccount
import com.siangloh.ledger.data.entities.LocalCategory
import com.siangloh.ledger.data.entities.LocalTransaction
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupRestoreFlowTest {

    @Test
    fun exportThenParse_preservesAllBackupEntitiesAndMetadata() {
        val accounts = listOf(
            LocalAccount(
                id = 1,
                name = "Maybank Savings",
                type = "bank",
                balance = 12500.50,
                creditLimit = 0.0,
                currency = "RM",
                orderNum = 0
            ),
            LocalAccount(
                id = 2,
                name = "Visa Credit",
                type = "credit_card",
                balance = -420.80,
                creditLimit = 8000.0,
                currency = "RM",
                orderNum = 1
            )
        )
        val categories = listOf(
            LocalCategory(id = 1, name = "餐饮", type = "expense", icon = "restaurant", color = "#ef4444", orderNum = 0),
            LocalCategory(id = 2, name = "交通", type = "expense", icon = "directions_car", color = "#3b82f6", orderNum = 1),
            LocalCategory(id = 3, name = "工资", type = "income", icon = "payments", color = "#10b981", orderNum = 2)
        )
        val transactions = listOf(
            LocalTransaction(
                id = 1001L,
                date = "2026-11-29",
                time = "08:45:00",
                type = "expense",
                category = "餐饮",
                amount = 18.50,
                note = "Kopi O & Roti Bakar",
                tags = "breakfast,work",
                accountId = 2,
                toAccountId = null,
                source = "auto_notification",
                channel = "Maybank",
                createdAt = 1_764_377_100_000L,
                updatedAt = 1_764_377_100_000L
            ),
            LocalTransaction(
                id = 1002L,
                date = "2026-11-29",
                time = "18:30:00",
                type = "transfer",
                category = "还款",
                amount = 420.80,
                note = "Card repayment",
                tags = "",
                accountId = 1,
                toAccountId = 2,
                source = "manual",
                channel = null,
                createdAt = 1_764_412_200_000L,
                updatedAt = 1_764_412_200_000L
            )
        )

        val exportedJson = LedgerBackupCore.buildBackupJson(
            accounts = accounts,
            categories = categories,
            transactions = transactions,
            exportedAt = "2026-11-29T20:00:00"
        )
        val restored = LedgerBackupCore.parseBackupJson(exportedJson)

        assertEquals(LedgerBackupCore.CURRENT_SCHEMA_VERSION, restored.schemaVersion)
        assertEquals("2026-11-29T20:00:00", restored.exportedAt)
        assertEquals(2, restored.accounts.size)
        assertEquals("Maybank Savings", restored.accounts[0].name)
        assertTrue(abs(restored.accounts[1].creditLimit - 8000.0) < 0.001)
        assertEquals(3, restored.categories.size)
        assertEquals("工资", restored.categories[2].name)
        assertEquals(2, restored.transactions.size)

        val tx0 = restored.transactions[0]
        assertEquals(1001L, tx0.id)
        assertEquals("Kopi O & Roti Bakar", tx0.note)
        assertEquals(2, tx0.accountId)
        assertNull(tx0.toAccountId)
        assertEquals("Maybank", tx0.channel)

        val tx1 = restored.transactions[1]
        assertEquals(1002L, tx1.id)
        assertEquals("transfer", tx1.type)
        assertEquals(1, tx1.accountId)
        assertEquals(2, tx1.toAccountId)
        assertNull(tx1.channel)
    }

    @Test
    fun parseBackupJson_skipsBlankDateTransactionsAndAllowsMissingCategories() {
        val raw = """
            {
              "schema_version": 1,
              "exported_at": "2026-11-29T10:00:00",
              "accounts": [
                {"id": 1, "name": "Cash", "type": "cash", "balance": 50.0, "currency": "RM", "orderNum": 0}
              ],
              "transactions": [
                {"id": 10, "date": "", "type": "expense", "category": "餐饮", "amount": 12.0},
                {"id": 11, "date": "2026-11-29", "time": "12:00:00", "type": "expense", "category": "餐饮", "amount": 15.0, "accountId": 1}
              ]
            }
        """.trimIndent()

        val parsed = LedgerBackupCore.parseBackupJson(raw)
        assertEquals(1, parsed.accounts.size)
        assertTrue(parsed.categories.isEmpty())
        assertEquals(1, parsed.transactions.size)
        assertEquals(11L, parsed.transactions[0].id)
        assertEquals("2026-11-29", parsed.transactions[0].date)
    }

    @Test
    fun parseBackupJson_rejectsMalformedAndUnsupportedPayloads() {
        assertFailsWith<IllegalArgumentException> {
            LedgerBackupCore.parseBackupJson("")
        }
        assertFailsWith<IllegalArgumentException> {
            LedgerBackupCore.parseBackupJson("   \n\t  ")
        }
        assertFailsWith<Exception> {
            LedgerBackupCore.parseBackupJson("{not valid json")
        }
        assertFailsWith<Exception> {
            LedgerBackupCore.parseBackupJson("[1, 2, 3]")
        }
        assertFailsWith<IllegalArgumentException> {
            LedgerBackupCore.parseBackupJson("""{"schema_version": 0, "accounts": [], "transactions": []}""")
        }
        assertFailsWith<IllegalArgumentException> {
            LedgerBackupCore.parseBackupJson("""{"schema_version": 1, "accounts": []}""")
        }
        assertFailsWith<IllegalArgumentException> {
            LedgerBackupCore.parseBackupJson("""{"schema_version": 1, "transactions": []}""")
        }
        assertFailsWith<IllegalArgumentException> {
            LedgerBackupCore.parseBackupJson("""{"schema_version": 99, "accounts": [], "transactions": []}""")
        }
        assertFailsWith<IllegalArgumentException> {
            LedgerBackupCore.parseBackupJson(
                """{"schema_version": 1, "accounts": [{"id": 1, "name": "Cash", "type": "cash", "balance": "NaN"}], "transactions": []}"""
            )
        }
        assertFailsWith<IllegalArgumentException> {
            LedgerBackupCore.parseBackupJson(
                """{"schema_version": 1, "accounts": [], "transactions": [{"id": 1, "date": "2026-11-29", "amount": "Infinity"}]}"""
            )
        }
    }

    @Test
    fun exportThenParse_preservesBudgetsAndRecurringBillsAndHandlesLegacyMissingFields() {
        val bills = listOf(
            RecurringBill(
                id = "rent-1",
                title = "房租",
                amount = 1500.0,
                type = "expense",
                category = "账单",
                accountId = 1,
                dayOfMonth = 5,
                enabled = true,
                lastPostedMonth = "2026-11"
            )
        )
        val json = LedgerBackupCore.buildBackupJson(
            accounts = listOf(LocalAccount(id = 1, name = "Maybank", type = "savings", balance = 5000.0)),
            categories = emptyList(),
            transactions = listOf(
                LocalTransaction(
                    id = 1L,
                    date = "2026-11-29",
                    type = "expense",
                    category = "餐饮",
                    amount = 20.0,
                    accountId = 0, // non-positive should parse back as null
                    toAccountId = -1
                )
            ),
            exportedAt = "2026-11-29T20:00:00",
            monthlyBudget = 3000.0,
            categoryBudgets = mapOf("餐饮" to 900.0, "交通" to 400.0),
            recurringBills = bills
        )

        val parsed = LedgerBackupCore.parseBackupJson(json)
        assertEquals(3000.0, parsed.monthlyBudget)
        assertEquals(mapOf("餐饮" to 900.0, "交通" to 400.0), parsed.categoryBudgets)
        assertEquals(1, parsed.recurringBills?.size)
        assertEquals("rent-1", parsed.recurringBills?.first()?.id)
        assertEquals(1500.0, parsed.recurringBills?.first()?.amount)
        assertNull(parsed.transactions[0].accountId)
        assertNull(parsed.transactions[0].toAccountId)

        // Backwards-compatible with older backup JSON lacking budgets & recurring bills
        val legacyJson = """
            {
              "schema_version": 1,
              "exported_at": "2026-01-01T00:00:00",
              "accounts": [],
              "transactions": []
            }
        """.trimIndent()
        val legacyParsed = LedgerBackupCore.parseBackupJson(legacyJson)
        assertNull(legacyParsed.monthlyBudget)
        assertNull(legacyParsed.categoryBudgets)
        assertNull(legacyParsed.recurringBills)
    }

    @Test
    fun csvEscape_neutralizesFormulaInjectionPrefixes() {
        assertEquals("'=SUM(A1:A10)", LedgerBackupCore.csvEscape("=SUM(A1:A10)"))
        assertEquals("'+cmd|' /C calc'!A0", LedgerBackupCore.csvEscape("+cmd|' /C calc'!A0"))
        assertEquals("'-1+1", LedgerBackupCore.csvEscape("-1+1"))
        assertEquals("'@SUM(1+1)", LedgerBackupCore.csvEscape("@SUM(1+1)"))
        assertEquals("\"'=1,2\"", LedgerBackupCore.csvEscape("=1,2"))
        assertEquals("Normal note", LedgerBackupCore.csvEscape("Normal note"))
    }
}
