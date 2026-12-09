package com.siangloh.ledger.data

import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.ui.theme.SharedThemeStateHolder
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SavingsAndReportTest {

    @Test
    fun savingsGoalStore_crudDepositWithdrawClampAndProgress() {
        SavingsGoalStore.clear()
        try {
            assertTrue(SavingsGoalStore.getAll().isEmpty())

            val emergency = SavingsGoal(
                id = "goal-emg",
                name = "  应急基金 ",
                targetAmount = 10000.0,
                currentAmount = 2500.556,
                emoji = "🛡️",
                deadline = "2027-06-30",
                createdAt = "2026-12-01"
            )
            SavingsGoalStore.upsert(emergency)
            val loaded = SavingsGoalStore.getAll()
            assertEquals(1, loaded.size)
            assertEquals("应急基金", loaded.first().name)
            assertEquals(2500.56, loaded.first().currentAmount)
            assertEquals("🛡️", loaded.first().emoji)

            // Upsert updates existing goal in place
            SavingsGoalStore.upsert(loaded.first().copy(targetAmount = 5000.0))
            assertEquals(1, SavingsGoalStore.getAll().size)
            assertEquals(5000.0, SavingsGoalStore.getAll().first().targetAmount)

            // Deposit increases currentAmount
            val afterDeposit = SavingsGoalStore.adjustAmount("goal-emg", 1499.44)
            assertNotNull(afterDeposit)
            assertEquals(4000.0, afterDeposit.currentAmount)
            val prog80 = SavingsGoalStore.progress(afterDeposit)
            assertTrue(abs(prog80.ratio - 0.8) < 0.0001)
            assertEquals(1000.0, prog80.remaining)
            assertFalse(prog80.isCompleted)

            // Deposit past target marks completed with 0 remaining
            val afterComplete = SavingsGoalStore.adjustAmount("goal-emg", 1500.0)
            assertNotNull(afterComplete)
            assertEquals(5500.0, afterComplete.currentAmount)
            val progDone = SavingsGoalStore.progress(afterComplete)
            assertTrue(progDone.isCompleted)
            assertEquals(0.0, progDone.remaining)
            assertTrue(progDone.ratio > 1.0)

            // Withdraw clamps cleanly at 0.0 (never negative)
            val afterOverWithdraw = SavingsGoalStore.adjustAmount("goal-emg", -99999.0)
            assertNotNull(afterOverWithdraw)
            assertEquals(0.0, afterOverWithdraw.currentAmount)
            val progZero = SavingsGoalStore.progress(afterOverWithdraw)
            assertFalse(progZero.isCompleted)
            assertEquals(5000.0, progZero.remaining)
            assertEquals(0.0, progZero.ratio)

            // Unknown id returns null
            assertNull(SavingsGoalStore.adjustAmount("non-existent", 100.0))

            // Delete removes goal
            SavingsGoalStore.delete("goal-emg")
            assertTrue(SavingsGoalStore.getAll().isEmpty())
        } finally {
            SavingsGoalStore.clear()
        }
    }

    @Test
    fun financialReportBuilder_monthModeMathFromSavingsMoMAndTop5() {
        val txs = listOf(
            // Previous month (2026-10) expenses = 1000.0
            LocalTransaction(id = 1, date = "2026-10-05", type = "expense", category = "餐饮", amount = 600.0),
            LocalTransaction(id = 2, date = "2026-10-12", type = "expense", category = "交通", amount = 400.0),
            // Current month (2026-11)
            LocalTransaction(id = 3, date = "2026-11-01", type = "income", category = "工资", amount = 5000.0),
            LocalTransaction(id = 4, date = "2026-11-02", type = "savings", category = "应急基金", amount = 1200.0),
            // Expense from savings (200) -> reduces net savings from 1200 to 1000
            LocalTransaction(
                id = 5,
                date = "2026-11-03",
                type = "expense",
                category = "旅行",
                amount = 200.0,
                tags = SharedLedgerEngine.SAVINGS_DEDUCT_TAG
            ),
            // 5 more expense categories (6 total, Top 5 should drop the smallest "医疗" 50)
            LocalTransaction(id = 6, date = "2026-11-04", type = "expense", category = "餐饮", amount = 500.0),
            LocalTransaction(id = 7, date = "2026-11-05", type = "expense", category = "房租", amount = 400.0),
            LocalTransaction(id = 8, date = "2026-11-06", type = "expense", category = "交通", amount = 150.0),
            LocalTransaction(id = 9, date = "2026-11-07", type = "expense", category = "购物", amount = 100.0),
            LocalTransaction(id = 10, date = "2026-11-08", type = "expense", category = "医疗", amount = 50.0),
            // Internal transfer should not affect income/expense/savings
            LocalTransaction(id = 11, date = "2026-11-09", type = "transfer", category = "内部转账", amount = 800.0)
        )

        val report = FinancialReportBuilder.build(txs, yearMonth = "2026-11", mode = "month")
        assertEquals("2026-11", report.periodLabel)
        assertEquals("month", report.mode)
        assertEquals(5000.0, report.income)
        // Total expense = 200 + 500 + 400 + 150 + 100 + 50 = 1400.0
        assertEquals(1400.0, report.expense)
        assertEquals(200.0, report.fromSavingsExpense)
        // Net savings = 1200 - 200 = 1000.0
        assertEquals(1000.0, report.savings)
        // Net balance = 5000 - 1400 - 1000 = 2600.0
        assertEquals(2600.0, report.netBalance)
        // Savings rate = (5000 - 1400) / 5000 * 100 = 72.0%
        assertEquals(72.0, report.savingsRate)
        assertEquals("master_saver", report.personaKey)
        assertEquals(9, report.txCount)
        // MoM: (1400 - 1000) / 1000 * 100 = +40.0%
        assertEquals(1000.0, report.prevExpense)
        assertEquals(40.0, report.expenseDeltaPct)
        // Top 5 categories sorted descending
        assertEquals(5, report.topCategories.size)
        assertEquals("餐饮", report.topCategories[0].category)
        assertEquals(500.0, report.topCategories[0].amount)
        assertEquals("房租", report.topCategories[1].category)
        assertEquals("旅行", report.topCategories[2].category)
        assertEquals("交通", report.topCategories[3].category)
        assertEquals("购物", report.topCategories[4].category)
        assertFalse(report.topCategories.any { it.category == "医疗" })
    }

    @Test
    fun financialReportBuilder_yearModePersonasAndExports() {
        val txs = listOf(
            LocalTransaction(id = 1, date = "2025-05-10", type = "expense", category = "餐饮", amount = 2000.0),
            LocalTransaction(id = 2, date = "2026-01-15", type = "income", category = "工资", amount = 4000.0),
            LocalTransaction(id = 3, date = "2026-06-20", type = "expense", category = "餐饮 & 咖啡", amount = 3000.0)
        )

        val yearReport = FinancialReportBuilder.build(txs, yearMonth = "2026-11", mode = "year")
        assertEquals("2026", yearReport.periodLabel)
        assertEquals("year", yearReport.mode)
        assertEquals(4000.0, yearReport.income)
        assertEquals(3000.0, yearReport.expense)
        // Savings rate = (4000 - 3000) / 4000 = 25% -> wealth_builder
        assertEquals(25.0, yearReport.savingsRate)
        assertEquals("wealth_builder", yearReport.personaKey)
        // YoY: (3000 - 2000) / 2000 = +50.0%
        assertEquals(50.0, yearReport.expenseDeltaPct)

        // Empty period -> fresh_start & null delta
        val emptyReport = FinancialReportBuilder.build(emptyList(), yearMonth = "2026-11", mode = "month")
        assertEquals("fresh_start", emptyReport.personaKey)
        assertNull(emptyReport.expenseDeltaPct)

        // Shareable text output (zh / en / ms)
        val zhText = FinancialReportBuilder.formatShareableText(yearReport, "zh")
        assertTrue(zhText.contains("2026 年度财务报告"))
        assertTrue(zhText.contains("财富筑梦者"))
        assertTrue(zhText.contains("RM 4,000.00"))

        val enText = FinancialReportBuilder.formatShareableText(yearReport, "en")
        assertTrue(enText.contains("Annual Financial Report (2026)"))
        assertTrue(enText.contains("Wealth Builder"))

        val msText = FinancialReportBuilder.formatShareableText(yearReport, "ms")
        assertTrue(msText.contains("Laporan Kewangan Tahunan (2026)"))
        assertTrue(msText.contains("Pembina Kekayaan"))

        // Printable HTML output with @media print & HTML-escaped category
        val html = FinancialReportBuilder.formatPrintableHtml(yearReport, "en")
        assertTrue(html.contains("<!DOCTYPE html>"))
        assertTrue(html.contains("@media print"))
        assertTrue(html.contains("餐饮 &amp; 咖啡"))
    }

    @Test
    fun syncHardening_deduplicateTransactionsAndSyncStateStoreRoundTrip() {
        val existing = listOf(
            LocalTransaction(
                id = 1L,
                date = "2026-11-10",
                type = "expense",
                category = "餐饮",
                amount = 18.50,
                note = "Lunch",
                createdAt = 1000L,
                updatedAt = 1000L
            ),
            LocalTransaction(
                id = 2L,
                date = "2026-11-11",
                type = "income",
                category = "工资",
                amount = 3500.0,
                note = "Nov salary",
                accountId = 1,
                createdAt = 2000L,
                updatedAt = 2500L
            ),
            // Legitimate same-day transaction with identical amount/category/empty note but different createdAt
            LocalTransaction(
                id = 3L,
                date = "2026-11-12",
                type = "expense",
                category = "餐饮",
                amount = 10.0,
                note = "",
                accountId = 1,
                createdAt = 4000L,
                updatedAt = 4000L
            ),
            LocalTransaction(
                id = 4L,
                date = "2026-11-12",
                type = "expense",
                category = "餐饮",
                amount = 10.0,
                note = "",
                accountId = 1,
                createdAt = 4500L,
                updatedAt = 4500L
            )
        )

        val incoming = listOf(
            // Duplicate of id=1 with newer updatedAt & different casing/spacing in note
            LocalTransaction(
                id = 101L,
                date = "2026-11-10",
                type = "EXPENSE",
                category = " 餐饮 ",
                amount = 18.501,
                note = "  lunch ",
                tags = "work",
                createdAt = 1000L,
                updatedAt = 5000L
            ),
            // Duplicate of id=2 (same createdAt & accountId) with older updatedAt -> should keep existing id=2
            LocalTransaction(
                id = 102L,
                date = "2026-11-11",
                type = "income",
                category = "工资",
                amount = 3500.0,
                note = "Nov salary",
                accountId = 1,
                createdAt = 2000L,
                updatedAt = 2100L
            ),
            // Brand new transaction
            LocalTransaction(
                id = 103L,
                date = "2026-11-12",
                type = "expense",
                category = "交通",
                amount = 12.0,
                note = "Grab",
                createdAt = 3000L,
                updatedAt = 3000L
            )
        )

        val merged = SyncHardening.deduplicateTransactions(existing, incoming)
        assertEquals(5, merged.size)
        val lunch = merged.first { it.date == "2026-11-10" }
        assertEquals(101L, lunch.id)
        assertEquals("work", lunch.tags)
        val salary = merged.first { it.date == "2026-11-11" }
        assertEquals(2L, salary.id)
        assertTrue(merged.any { it.id == 3L })
        assertTrue(merged.any { it.id == 4L })
        assertTrue(merged.any { it.id == 103L && it.category == "交通" })

        // SyncStateStore round-trip
        SyncStateStore.clear()
        try {
            val initial = SyncStateStore.getState()
            assertEquals("", initial.lastSyncTime)
            assertFalse(initial.lastSyncSuccess)

            SyncStateStore.recordSync(
                lastSyncTime = "2026-11-15 14:30",
                lastSyncSummary = "已同步 3 笔账单记录",
                lastSyncSuccess = true
            )
            val saved = SyncStateStore.getState()
            assertEquals("2026-11-15 14:30", saved.lastSyncTime)
            assertEquals("已同步 3 笔账单记录", saved.lastSyncSummary)
            assertTrue(saved.lastSyncSuccess)

            SyncStateStore.clear()
            assertFalse(SyncStateStore.getState().lastSyncSuccess)
        } finally {
            SyncStateStore.clear()
        }
    }

    @Test
    fun sharedThemeStateHolder_roundTripAndInvalidFallback() {
        SharedThemeStateHolder.clear()
        try {
            assertEquals(SharedThemeStateHolder.MODE_SYSTEM, SharedThemeStateHolder.themeMode.value)

            SharedThemeStateHolder.setThemeMode("light")
            assertEquals("light", SharedThemeStateHolder.themeMode.value)
            SharedThemeStateHolder.refresh()
            assertEquals("light", SharedThemeStateHolder.themeMode.value)

            SharedThemeStateHolder.setThemeMode("  DARK ")
            assertEquals("dark", SharedThemeStateHolder.themeMode.value)
            SharedThemeStateHolder.refresh()
            assertEquals("dark", SharedThemeStateHolder.themeMode.value)

            SharedThemeStateHolder.setThemeMode("system")
            assertEquals("system", SharedThemeStateHolder.themeMode.value)
            SharedThemeStateHolder.refresh()
            assertEquals("system", SharedThemeStateHolder.themeMode.value)

            // Invalid / blank values safely fall back to "system"
            SharedThemeStateHolder.setThemeMode("amoled-neon")
            assertEquals("system", SharedThemeStateHolder.themeMode.value)
            SharedThemeStateHolder.setThemeMode("   ")
            assertEquals("system", SharedThemeStateHolder.themeMode.value)
            assertEquals("system", SharedThemeStateHolder.normalizeMode(null))
        } finally {
            SharedThemeStateHolder.clear()
        }
    }

    @Test
    fun savingsGoalStore_mergeRemoteGoalsAndSyncJsonRoundTrip() {
        SavingsGoalStore.clear()
        try {
            val localEmergency = SavingsGoal(
                id = "goal-emg",
                name = "Emergency Fund",
                targetAmount = 10000.0,
                currentAmount = 3000.0,
                emoji = "🛡️",
                deadline = "2027-06-30",
                createdAt = "2026-10-01"
            )
            val localTrip = SavingsGoal(
                id = "goal-trip",
                name = "Japan Trip",
                targetAmount = 6000.0,
                currentAmount = 1200.0,
                emoji = "🎯",
                deadline = "",
                createdAt = "2026-11-05"
            )
            SavingsGoalStore.upsert(localEmergency)
            SavingsGoalStore.upsert(localTrip)

            val remote = listOf(
                // Matches by ID with higher currentAmount
                SavingsGoal(
                    id = "goal-emg",
                    name = "Emergency Fund",
                    targetAmount = 12000.0,
                    currentAmount = 4500.25,
                    emoji = "🛡️",
                    deadline = "2027-06-30",
                    createdAt = "2026-10-01"
                ),
                // Matches localTrip by trimmed case-insensitive name with different ID & richer metadata
                SavingsGoal(
                    id = "remote-trip-99",
                    name = "  japan trip ",
                    targetAmount = 6000.0,
                    currentAmount = 2100.0,
                    emoji = "✈️",
                    deadline = "2027-04-01",
                    createdAt = "2026-10-20"
                ),
                // Brand new remote goal
                SavingsGoal(
                    id = "goal-laptop",
                    name = "New Laptop",
                    targetAmount = 5500.0,
                    currentAmount = 800.0,
                    emoji = "📱",
                    deadline = "2027-01-15",
                    createdAt = "2026-11-10"
                ),
                // Duplicate inside remote payload with higher progress
                SavingsGoal(
                    id = "goal-laptop-dup",
                    name = "new laptop",
                    targetAmount = 5500.0,
                    currentAmount = 950.0,
                    emoji = "📱",
                    deadline = "2027-01-15",
                    createdAt = "2026-11-12"
                ),
                // Blank name should be skipped cleanly
                SavingsGoal(id = "goal-blank", name = "   ", targetAmount = 100.0, currentAmount = 10.0)
            )

            val mergedFirst = SavingsGoalStore.mergeRemoteGoals(remote)
            assertEquals(3, mergedFirst.size)

            val emg = mergedFirst.first { it.id == "goal-emg" }
            assertEquals(12000.0, emg.targetAmount)
            assertEquals(4500.25, emg.currentAmount)

            val trip = mergedFirst.first { it.id == "goal-trip" }
            assertEquals(2100.0, trip.currentAmount)
            assertEquals("✈️", trip.emoji)
            assertEquals("2027-04-01", trip.deadline)
            assertEquals("2026-10-20", trip.createdAt)

            val laptop = mergedFirst.first { it.name == "New Laptop" }
            assertEquals("goal-laptop", laptop.id)
            assertEquals(950.0, laptop.currentAmount)

            // Idempotency: merging the same remote list again yields identical persisted state
            val mergedSecond = SavingsGoalStore.mergeRemoteGoals(remote)
            assertEquals(mergedFirst, mergedSecond)
            assertEquals(mergedFirst, SavingsGoalStore.getAll())

            // exportSyncJson -> parseRemoteGoalsJson round-trip
            val exportedJson = SavingsGoalStore.exportSyncJson()
            val parsedRoundTrip = SavingsGoalStore.parseRemoteGoalsJson(exportedJson)
            assertEquals(mergedFirst, parsedRoundTrip)

            // Raw JSON array + snake_case compatibility
            val snakeCaseArray = """
                [
                  {
                    "id": "cloud-1",
                    "name": "House Downpayment",
                    "target_amount": 50000.5,
                    "current_amount": 12500.75,
                    "emoji": "🏠",
                    "deadline": "2029-12-31",
                    "created_at": "2026-09-01"
                  }
                ]
            """.trimIndent()
            val parsedSnake = SavingsGoalStore.parseRemoteGoalsJson(snakeCaseArray)
            assertEquals(1, parsedSnake.size)
            assertEquals("House Downpayment", parsedSnake[0].name)
            assertEquals(50000.5, parsedSnake[0].targetAmount)
            assertEquals(12500.75, parsedSnake[0].currentAmount)
            assertEquals("2026-09-01", parsedSnake[0].createdAt)

            // Blank / malformed JSON safely returns empty list
            assertTrue(SavingsGoalStore.parseRemoteGoalsJson("   ").isEmpty())
            assertTrue(SavingsGoalStore.parseRemoteGoalsJson("{not valid json").isEmpty())

            // LedgerBackupCore round-trip preserves savings goals
            val backupJson = LedgerBackupCore.buildBackupJson(
                accounts = emptyList(),
                categories = emptyList(),
                transactions = emptyList(),
                exportedAt = "2026-12-06T12:00:00",
                savingsGoals = mergedFirst
            )
            val restoredBackup = LedgerBackupCore.parseBackupJson(backupJson)
            assertEquals(mergedFirst, restoredBackup.savingsGoals)
            // Full backup JSON can also be parsed directly by parseRemoteGoalsJson
            assertEquals(mergedFirst, SavingsGoalStore.parseRemoteGoalsJson(backupJson))
        } finally {
            SavingsGoalStore.clear()
        }
    }

    @Test
    fun savingsDeductTag_withAndWithoutGoalNameAndExtraction() {
        // Without goalName (backwards-compatible default)
        val generalOnly = SharedLedgerEngine.withSavingsDeductTag("work, #travel", enabled = true)
        assertEquals("work,#travel,动用储蓄", generalOnly)
        assertTrue(SharedLedgerEngine.isFromSavings(generalOnly))
        assertNull(SharedLedgerEngine.extractSavingsGoalName(generalOnly))

        // With specific goalName (trims surrounding whitespace, preserves other tags)
        val withGoal = SharedLedgerEngine.withSavingsDeductTag("work, #travel", enabled = true, goalName = "  日本旅行  ")
        assertEquals("work,#travel,动用储蓄,储蓄目标:日本旅行", withGoal)
        assertTrue(SharedLedgerEngine.isFromSavings(withGoal))
        assertEquals("日本旅行", SharedLedgerEngine.extractSavingsGoalName(withGoal))

        // Replacing old 储蓄目标:* with a new goalName
        val switchedGoal = SharedLedgerEngine.withSavingsDeductTag(withGoal, enabled = true, goalName = "应急基金")
        assertEquals("work,#travel,动用储蓄,储蓄目标:应急基金", switchedGoal)
        assertEquals("应急基金", SharedLedgerEngine.extractSavingsGoalName(switchedGoal))

        // Switching back to general savings (goalName = null or blank) strips previous 储蓄目标:*
        val backToGeneralNull = SharedLedgerEngine.withSavingsDeductTag(switchedGoal, enabled = true, goalName = null)
        assertEquals("work,#travel,动用储蓄", backToGeneralNull)
        assertNull(SharedLedgerEngine.extractSavingsGoalName(backToGeneralNull))

        val backToGeneralBlank = SharedLedgerEngine.withSavingsDeductTag(switchedGoal, enabled = true, goalName = "   ")
        assertEquals("work,#travel,动用储蓄", backToGeneralBlank)
        assertNull(SharedLedgerEngine.extractSavingsGoalName(backToGeneralBlank))

        // Disabling removes both SAVINGS_DEDUCT_TAG and 储蓄目标:* while preserving other tags
        val disabled = SharedLedgerEngine.withSavingsDeductTag(switchedGoal, enabled = false)
        assertEquals("work,#travel", disabled)
        assertFalse(SharedLedgerEngine.isFromSavings(disabled))
        assertNull(SharedLedgerEngine.extractSavingsGoalName(disabled))

        // Disabling even if goalName is passed still strips both
        val disabledWithGoalArg = SharedLedgerEngine.withSavingsDeductTag(
            "from_savings, #储蓄目标:旧目标, dining",
            enabled = false,
            goalName = "Ignored"
        )
        assertEquals("dining", disabledWithGoalArg)
        assertFalse(SharedLedgerEngine.isFromSavings(disabledWithGoalArg))
        assertNull(SharedLedgerEngine.extractSavingsGoalName(disabledWithGoalArg))

        // extractSavingsGoalName edge cases
        assertNull(SharedLedgerEngine.extractSavingsGoalName(""))
        assertNull(SharedLedgerEngine.extractSavingsGoalName("   "))
        assertNull(SharedLedgerEngine.extractSavingsGoalName("work, 动用储蓄"))
        assertNull(SharedLedgerEngine.extractSavingsGoalName("储蓄目标:   "))
        assertEquals("Emergency Fund", SharedLedgerEngine.extractSavingsGoalName(" #储蓄目标: Emergency Fund , 动用储蓄 "))
    }

    @Test
    fun fixedSavingsTag_extractionMutuallyExclusiveAndCleanup() {
        assertNull(SharedLedgerEngine.extractFixedSavingsName(null))
        assertNull(SharedLedgerEngine.extractFixedSavingsName(""))
        assertNull(SharedLedgerEngine.extractFixedSavingsName("动用储蓄, 固定储蓄:   "))
        assertEquals(
            "定期存款 - 基金定投",
            SharedLedgerEngine.extractFixedSavingsName("动用储蓄, 固定储蓄:定期存款 - 基金定投")
        )
        assertEquals(
            "应急基金",
            SharedLedgerEngine.extractFixedSavingsName("#固定储蓄： 应急基金 , 动用储蓄")
        )

        val withFixed = SharedLedgerEngine.withSavingsDeductTag(
            tags = "travel",
            enabled = true,
            fixedSavingsName = " 定期存款 - 基金定投 "
        )
        assertEquals("travel,动用储蓄,固定储蓄:定期存款 - 基金定投", withFixed)
        assertTrue(SharedLedgerEngine.isFromSavings(withFixed))
        assertEquals("定期存款 - 基金定投", SharedLedgerEngine.extractFixedSavingsName(withFixed))
        assertNull(SharedLedgerEngine.extractSavingsGoalName(withFixed))

        // Switching from fixed savings to savings goal strips 固定储蓄:*
        val switchedToGoal = SharedLedgerEngine.withSavingsDeductTag(
            tags = withFixed,
            enabled = true,
            goalName = "旅行基金"
        )
        assertEquals("travel,动用储蓄,储蓄目标:旅行基金", switchedToGoal)
        assertEquals("旅行基金", SharedLedgerEngine.extractSavingsGoalName(switchedToGoal))
        assertNull(SharedLedgerEngine.extractFixedSavingsName(switchedToGoal))

        // Switching from goal back to fixed savings strips 储蓄目标:*
        val switchedBackToFixed = SharedLedgerEngine.withSavingsDeductTag(
            tags = switchedToGoal,
            enabled = true,
            fixedSavingsName = "应急基金"
        )
        assertEquals("travel,动用储蓄,固定储蓄:应急基金", switchedBackToFixed)
        assertNull(SharedLedgerEngine.extractSavingsGoalName(switchedBackToFixed))
        assertEquals("应急基金", SharedLedgerEngine.extractFixedSavingsName(switchedBackToFixed))

        // Disabling removes both 动用储蓄 and 固定储蓄:*
        val disabled = SharedLedgerEngine.withSavingsDeductTag(switchedBackToFixed, enabled = false)
        assertEquals("travel", disabled)
        assertFalse(SharedLedgerEngine.isFromSavings(disabled))
        assertNull(SharedLedgerEngine.extractFixedSavingsName(disabled))
    }

    @Test
    fun computeFixedSavingsBalances_matchesDepositsAndDeductionsAccurately() {
        val rules = listOf(
            RecurringBill(
                id = "fs_short",
                title = "",
                amount = 300.0,
                type = "savings",
                category = "应急基金",
                accountId = 1,
                dayOfMonth = 1,
                enabled = true
            ),
            RecurringBill(
                id = "fs_long",
                title = "医疗备用",
                amount = 500.0,
                type = "savings",
                category = "应急基金",
                accountId = 1,
                dayOfMonth = 5,
                enabled = true
            ),
            RecurringBill(
                id = "fs_generic",
                title = "",
                amount = 200.0,
                type = "savings",
                category = "储蓄",
                accountId = 1,
                dayOfMonth = 10,
                enabled = true
            ),
            RecurringBill(
                id = "fs_disabled",
                title = "旧计划",
                amount = 100.0,
                type = "savings",
                category = "定期存款",
                accountId = 1,
                dayOfMonth = 15,
                enabled = false
            ),
            RecurringBill(
                id = "bill_expense",
                title = "房租",
                amount = 1200.0,
                type = "expense",
                category = "账单",
                accountId = 1,
                dayOfMonth = 1,
                enabled = true
            )
        )

        val txs = listOf(
            // Longest name match: should go to "应急基金 - 医疗备用", NOT "应急基金"
            LocalTransaction(
                id = 1,
                date = "2026-11-05",
                type = "savings",
                category = "应急基金",
                amount = 500.0,
                note = "每月 应急基金 - 医疗备用 转入"
            ),
            // Exact tag match for "应急基金"
            LocalTransaction(
                id = 2,
                date = "2026-11-01",
                type = "savings",
                category = "应急基金",
                amount = 300.0,
                note = "自动存钱",
                tags = "#fixed_savings,固定储蓄:应急基金"
            ),
            // Generic name "储蓄" without #fixed_savings tag should NOT match arbitrary note
            LocalTransaction(
                id = 3,
                date = "2026-11-10",
                type = "savings",
                category = "储蓄",
                amount = 999.0,
                note = "普通储蓄记录"
            ),
            // Generic name "储蓄" WITH #fixed_savings tag + note match SHOULD match
            LocalTransaction(
                id = 4,
                date = "2026-11-11",
                type = "savings",
                category = "储蓄",
                amount = 200.0,
                note = "每月储蓄",
                tags = "#fixed_savings"
            ),
            // Deduction from "应急基金 - 医疗备用"
            LocalTransaction(
                id = 5,
                date = "2026-11-12",
                type = "expense",
                category = "医疗",
                amount = 120.5,
                note = "看病",
                tags = "动用储蓄,固定储蓄:应急基金 - 医疗备用"
            ),
            // Expense with 固定储蓄 tag but WITHOUT 动用储蓄 should NOT deduct
            LocalTransaction(
                id = 6,
                date = "2026-11-13",
                type = "expense",
                category = "医疗",
                amount = 50.0,
                tags = "固定储蓄:应急基金 - 医疗备用"
            )
        )

        val activeBalances = SharedLedgerEngine.computeFixedSavingsBalances(rules, txs)
        assertEquals(3, activeBalances.size)

        val shortItem = activeBalances.first { it.id == "fs_short" }
        assertEquals("应急基金", shortItem.name)
        assertEquals(300.0, shortItem.deposited)
        assertEquals(0.0, shortItem.deducted)
        assertEquals(300.0, shortItem.availableBalance)

        val longItem = activeBalances.first { it.id == "fs_long" }
        assertEquals("应急基金 - 医疗备用", longItem.name)
        assertEquals(500.0, longItem.deposited)
        assertEquals(120.5, longItem.deducted)
        assertEquals(379.5, longItem.availableBalance)

        val genericItem = activeBalances.first { it.id == "fs_generic" }
        assertEquals("储蓄", genericItem.name)
        assertEquals(200.0, genericItem.deposited)
        assertEquals(0.0, genericItem.deducted)
        assertEquals(200.0, genericItem.availableBalance)

        val allWithDisabled = SharedLedgerEngine.computeFixedSavingsBalances(rules, txs, includeDisabled = true)
        assertEquals(4, allWithDisabled.size)
        assertEquals("定期存款 - 旧计划", allWithDisabled.first { it.id == "fs_disabled" }.name)
    }

    @Test
    fun fixedSavings_explicitTagPriorityCategorySuffixAndCommaSanitization() {
        val commaRule = RecurringBill(
            id = "fs_comma",
            title = "日本, 欧洲",
            amount = 600.0,
            type = "savings",
            category = "旅游, 基金",
            accountId = 1,
            dayOfMonth = 1,
            enabled = true
        )
        val sanitizedName = SharedLedgerEngine.fixedSavingsDisplayName(commaRule.category, commaRule.title)
        assertEquals("旅游 基金 - 日本 欧洲", sanitizedName)

        val rules = listOf(
            RecurringBill(
                id = "fs_short",
                title = "",
                amount = 300.0,
                type = "savings",
                category = "应急基金",
                accountId = 1,
                dayOfMonth = 1,
                enabled = true
            ),
            RecurringBill(
                id = "fs_long",
                title = "医疗备用",
                amount = 500.0,
                type = "savings",
                category = "应急基金",
                accountId = 1,
                dayOfMonth = 5,
                enabled = true
            ),
            commaRule
        )

        val depositTagForComma = "#fixed_savings,${SharedLedgerEngine.TAG_FIXED_SAVINGS_PREFIX}$sanitizedName"
        val deductTagForComma = SharedLedgerEngine.withSavingsDeductTag(
            tags = "",
            enabled = true,
            fixedSavingsName = sanitizedName
        )
        assertEquals(sanitizedName, SharedLedgerEngine.extractFixedSavingsName(depositTagForComma))
        assertEquals(sanitizedName, SharedLedgerEngine.extractFixedSavingsName(deductTagForComma))

        val txs = listOf(
            // Explicit tag for shorter rule must win even when note contains longer rule's full name
            LocalTransaction(
                id = 10,
                date = "2026-11-01",
                type = "savings",
                category = "应急基金",
                amount = 400.0,
                note = "应急基金 - 医疗备用 转存",
                tags = "#fixed_savings,固定储蓄:应急基金"
            ),
            // Fallback category + note suffix match for longer rule (note only has suffix "医疗备用")
            LocalTransaction(
                id = 11,
                date = "2026-11-05",
                type = "savings",
                category = "应急基金",
                amount = 250.0,
                note = "医疗备用",
                tags = "#fixed_savings"
            ),
            // Fallback tx.category match for non-generic rule without noteSuffix
            LocalTransaction(
                id = 12,
                date = "2026-11-06",
                type = "savings",
                category = "应急基金",
                amount = 150.0,
                note = "手动补存"
            ),
            // Comma-sanitized deposit & deduction
            LocalTransaction(
                id = 13,
                date = "2026-11-07",
                type = "savings",
                category = commaRule.category,
                amount = 600.0,
                note = commaRule.title,
                tags = depositTagForComma
            ),
            LocalTransaction(
                id = 14,
                date = "2026-11-08",
                type = "expense",
                category = "旅行",
                amount = 180.0,
                note = "机票",
                tags = deductTagForComma
            )
        )

        val balances = SharedLedgerEngine.computeFixedSavingsBalances(rules, txs)
        val shortItem = balances.first { it.id == "fs_short" }
        assertEquals(550.0, shortItem.deposited)
        assertEquals(0.0, shortItem.deducted)
        assertEquals(550.0, shortItem.availableBalance)

        val longItem = balances.first { it.id == "fs_long" }
        assertEquals(250.0, longItem.deposited)
        assertEquals(0.0, longItem.deducted)
        assertEquals(250.0, longItem.availableBalance)

        val commaItem = balances.first { it.id == "fs_comma" }
        assertEquals("旅游 基金 - 日本 欧洲", commaItem.name)
        assertEquals(600.0, commaItem.deposited)
        assertEquals(180.0, commaItem.deducted)
        assertEquals(420.0, commaItem.availableBalance)
    }
}
