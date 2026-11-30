package com.siangloh.ledger.data

import com.siangloh.ledger.data.entities.LocalTransaction
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PowerFeaturesTest {

    private fun <T> runSuspendSync(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(object : Continuation<T> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(res: Result<T>) {
                result = res
            }
        })
        return checkNotNull(result) { "Suspend block did not complete synchronously" }.getOrThrow()
    }

    @Test
    fun budgetStore_monthlyAndCategoryCrudRoundTrip() {
        BudgetStore.clear()
        try {
            assertEquals(0.0, BudgetStore.getMonthlyBudget())
            assertTrue(BudgetStore.getCategoryBudgets().isEmpty())

            BudgetStore.setMonthlyBudget(2500.556)
            assertEquals(2500.56, BudgetStore.getMonthlyBudget())

            BudgetStore.setCategoryBudget("  餐饮 ", 800.0)
            BudgetStore.setCategoryBudget("交通", 350.25)
            val cats = BudgetStore.getCategoryBudgets()
            assertEquals(2, cats.size)
            assertEquals(800.0, cats["餐饮"])
            assertEquals(350.25, cats["交通"])

            // Update existing category
            BudgetStore.setCategoryBudget("餐饮", 900.0)
            assertEquals(900.0, BudgetStore.getCategoryBudgets()["餐饮"])

            // Non-positive amount removes category budget
            BudgetStore.setCategoryBudget("交通", 0.0)
            assertEquals(1, BudgetStore.getCategoryBudgets().size)
            assertFalse(BudgetStore.getCategoryBudgets().containsKey("交通"))

            // Explicit remove
            BudgetStore.removeCategoryBudget("餐饮")
            assertTrue(BudgetStore.getCategoryBudgets().isEmpty())

            // Non-positive monthly budget resets to 0.0 (unset)
            BudgetStore.setMonthlyBudget(-10.0)
            assertEquals(0.0, BudgetStore.getMonthlyBudget())
        } finally {
            BudgetStore.clear()
        }
    }

    @Test
    fun budgetStore_evaluateBudgetClassifiesOkWarningAndExceeded() {
        val unset = BudgetStore.evaluateBudget(spent = 450.0, limit = 0.0)
        assertEquals(BudgetLevel.OK, unset.level)
        assertEquals(0.0, unset.ratio)
        assertEquals(0.0, unset.remaining)

        val ok = BudgetStore.evaluateBudget(spent = 500.0, limit = 1000.0)
        assertEquals(BudgetLevel.OK, ok.level)
        assertTrue(abs(ok.ratio - 0.5) < 0.0001)
        assertEquals(500.0, ok.remaining)

        val warnBoundary = BudgetStore.evaluateBudget(spent = 800.0, limit = 1000.0)
        assertEquals(BudgetLevel.WARNING, warnBoundary.level)
        assertTrue(abs(warnBoundary.ratio - 0.8) < 0.0001)
        assertEquals(200.0, warnBoundary.remaining)

        val exceededBoundary = BudgetStore.evaluateBudget(spent = 1000.0, limit = 1000.0)
        assertEquals(BudgetLevel.EXCEEDED, exceededBoundary.level)
        assertTrue(abs(exceededBoundary.ratio - 1.0) < 0.0001)
        assertEquals(0.0, exceededBoundary.remaining)

        val exceededOver = BudgetStore.evaluateBudget(spent = 1250.55, limit = 1000.0)
        assertEquals(BudgetLevel.EXCEEDED, exceededOver.level)
        assertTrue(abs(exceededOver.ratio - 1.25055) < 0.0001)
        assertEquals(-250.55, exceededOver.remaining)
    }

    @Test
    fun recurringBillStore_crudAndToggle() {
        RecurringBillStore.clear()
        try {
            assertTrue(RecurringBillStore.getAll().isEmpty())

            val rent = RecurringBill(
                id = "rent-1",
                title = "房租",
                amount = 1200.0,
                type = "expense",
                category = "账单",
                accountId = 3,
                dayOfMonth = 1
            )
            val netflix = RecurringBill(
                id = "sub-1",
                title = "Netflix",
                amount = 55.0,
                type = "expense",
                category = "娱乐",
                accountId = 7,
                dayOfMonth = 15
            )
            RecurringBillStore.upsert(rent)
            RecurringBillStore.upsert(netflix)
            assertEquals(2, RecurringBillStore.getAll().size)

            // Upsert updates in place
            RecurringBillStore.upsert(rent.copy(amount = 1350.0))
            val updatedRent = RecurringBillStore.getAll().first { it.id == "rent-1" }
            assertEquals(1350.0, updatedRent.amount)

            // Toggle enabled
            RecurringBillStore.toggleEnabled("sub-1", false)
            assertFalse(RecurringBillStore.getAll().first { it.id == "sub-1" }.enabled)
            RecurringBillStore.toggleEnabled("sub-1", true)
            assertTrue(RecurringBillStore.getAll().first { it.id == "sub-1" }.enabled)

            // Delete
            RecurringBillStore.delete("rent-1")
            assertEquals(1, RecurringBillStore.getAll().size)
            assertEquals("sub-1", RecurringBillStore.getAll().first().id)
        } finally {
            RecurringBillStore.clear()
        }
    }

    @Test
    fun recurringBillStore_processDueBillsIsIdempotentAndHandlesMonthEnd() {
        RecurringBillStore.clear()
        try {
            RecurringBillStore.upsert(
                RecurringBill(
                    id = "bill-due",
                    title = "房租",
                    amount = 1200.0,
                    type = "expense",
                    category = "账单",
                    accountId = 3,
                    dayOfMonth = 5
                )
            )
            RecurringBillStore.upsert(
                RecurringBill(
                    id = "bill-future",
                    title = "网费",
                    amount = 129.0,
                    type = "expense",
                    category = "账单",
                    accountId = 3,
                    dayOfMonth = 25
                )
            )
            RecurringBillStore.upsert(
                RecurringBill(
                    id = "bill-disabled",
                    title = "旧会员",
                    amount = 30.0,
                    type = "expense",
                    category = "娱乐",
                    accountId = 2,
                    dayOfMonth = 1,
                    enabled = false
                )
            )
            RecurringBillStore.upsert(
                RecurringBill(
                    id = "bill-month-end",
                    title = "月底账单",
                    amount = 88.0,
                    type = "expense",
                    category = "账单",
                    accountId = 3,
                    dayOfMonth = 31
                )
            )

            val posted = mutableListOf<Pair<String, String>>()

            // First call on 2026-11-10: only bill-due (day 5) should post
            val firstCount = runSuspendSync {
                RecurringBillStore.processDueBills("2026-11-10") { bill, postDate ->
                    posted.add(bill.id to postDate)
                }
            }
            assertEquals(1, firstCount)
            assertEquals(listOf("bill-due" to "2026-11-10"), posted)
            assertEquals("2026-11", RecurringBillStore.getAll().first { it.id == "bill-due" }.lastPostedMonth)

            // Idempotency: calling again on 2026-11-10 posts 0
            val secondCount = runSuspendSync {
                RecurringBillStore.processDueBills("2026-11-10") { bill, postDate ->
                    posted.add(bill.id to postDate)
                }
            }
            assertEquals(0, secondCount)
            assertEquals(1, posted.size)

            // Later in same month (2026-11-30): bill-future (25) and bill-month-end (clamped 31->30) post; bill-due does NOT re-post
            val endOfNovCount = runSuspendSync {
                RecurringBillStore.processDueBills("2026-11-30") { bill, postDate ->
                    posted.add(bill.id to postDate)
                }
            }
            assertEquals(2, endOfNovCount)
            assertEquals(
                listOf("bill-due" to "2026-11-10", "bill-future" to "2026-11-30", "bill-month-end" to "2026-11-30"),
                posted
            )

            // Next month (2026-12-05): bill-due posts again
            val decCount = runSuspendSync {
                RecurringBillStore.processDueBills("2026-12-05") { bill, postDate ->
                    posted.add(bill.id to postDate)
                }
            }
            assertEquals(1, decCount)
            assertEquals("2026-12", RecurringBillStore.getAll().first { it.id == "bill-due" }.lastPostedMonth)

            // Earlier month (clock skew / backdated 2026-02-28) must NOT re-post bills already posted in later months
            val backdatedCount = runSuspendSync {
                RecurringBillStore.processDueBills("2026-02-28") { bill, postDate ->
                    posted.add(bill.id to postDate)
                }
            }
            assertEquals(0, backdatedCount)

            // Short month Feb 2027-02-28: dayOfMonth=31 clamps to 28 and all 3 enabled bills post
            val febCount = runSuspendSync {
                RecurringBillStore.processDueBills("2027-02-28") { bill, postDate ->
                    posted.add(bill.id to postDate)
                }
            }
            assertEquals(3, febCount)

            // Invalid calendar date (e.g. Feb 30, Apr 31) never crashes and posts 0
            assertEquals(
                0,
                runSuspendSync {
                    RecurringBillStore.processDueBills("2027-02-30") { bill, postDate ->
                        posted.add(bill.id to postDate)
                    }
                }
            )
            assertEquals(
                0,
                runSuspendSync {
                    RecurringBillStore.processDueBills("2027-04-31") { bill, postDate ->
                        posted.add(bill.id to postDate)
                    }
                }
            )

            // Malformed date never crashes and posts 0
            val badDateCount = runSuspendSync {
                RecurringBillStore.processDueBills("not-a-date") { bill, postDate ->
                    posted.add(bill.id to postDate)
                }
            }
            assertEquals(0, badDateCount)
        } finally {
            RecurringBillStore.clear()
        }
    }

    @Test
    fun recurringBillStore_validatesFieldsAndPreservesConcurrentMutations() {
        RecurringBillStore.clear()
        try {
            RecurringBillStore.upsert(
                RecurringBill(
                    id = "bill-1",
                    title = "Valid Bill",
                    amount = 100.0,
                    type = "expense",
                    category = "账单",
                    accountId = 0, // invalid <= 0 should normalize to null
                    dayOfMonth = 1
                )
            )
            RecurringBillStore.upsert(
                RecurringBill(
                    id = "bill-nan",
                    title = "NaN Bill",
                    amount = Double.NaN,
                    type = "expense",
                    category = "账单",
                    accountId = -5,
                    dayOfMonth = 1
                )
            )
            val saved1 = RecurringBillStore.getAll().first { it.id == "bill-1" }
            assertEquals(null, saved1.accountId)
            val savedNan = RecurringBillStore.getAll().first { it.id == "bill-nan" }
            assertEquals(0.0, savedNan.amount)
            assertEquals(null, savedNan.accountId)

            val count = runSuspendSync {
                RecurringBillStore.processDueBills("2026-11-10") { bill, _ ->
                    // Simulate a concurrent upsert during posting; must NOT be clobbered by saveAll
                    if (bill.id == "bill-1") {
                        RecurringBillStore.upsert(
                            RecurringBill(
                                id = "bill-added-concurrently",
                                title = "Added Mid-Run",
                                amount = 50.0,
                                type = "expense",
                                category = "账单",
                                accountId = 2,
                                dayOfMonth = 20
                            )
                        )
                    }
                }
            }
            assertEquals(1, count)
            val allAfter = RecurringBillStore.getAll()
            assertTrue(allAfter.any { it.id == "bill-added-concurrently" && it.accountId == 2 })
            assertEquals("2026-11", allAfter.first { it.id == "bill-1" }.lastPostedMonth)
        } finally {
            RecurringBillStore.clear()
        }
    }

    @Test
    fun sharedLedgerEngine_creditCardPositiveBalanceCountsInAssetsAndNetWorth() {
        val accounts = listOf(
            com.siangloh.ledger.data.entities.LocalAccount(id = 1, name = "Cash", type = "cash", balance = 1000.0),
            com.siangloh.ledger.data.entities.LocalAccount(id = 2, name = "CC Debt", type = "credit_card", balance = -300.0, creditLimit = 5000.0),
            com.siangloh.ledger.data.entities.LocalAccount(id = 3, name = "CC Overpaid", type = "credit_card", balance = 150.0, creditLimit = 5000.0)
        )
        val summary = SharedLedgerEngine.computeAccountsSummary(accounts, emptyList(), "2026-11")
        assertEquals(1150.0, summary.totalAssets)
        assertEquals(300.0, summary.totalLiabilities)
        assertEquals(850.0, summary.netWorth)
    }

    @Test
    fun sharedLedgerEngine_notifyDataChangedEmitsWithoutSuspending() {
        // extraBufferCapacity = 16 ensures tryEmit succeeds even with no active collectors
        SharedLedgerEngine.notifyDataChanged()
        assertTrue(SharedLedgerEngine.dataChangeEvents.replayCache.isEmpty())
    }

    @Test
    fun sharedLedgerEngine_updateTransactionDeltasReverseOldAndApplyNew() {
        val originalExpense = LocalTransaction(
            id = 10L,
            date = "2026-11-15",
            type = "expense",
            category = "餐饮",
            amount = 50.0,
            accountId = 1
        )

        // Same account, amount increased from 50 to 80 -> net -30 on acc 1
        assertEquals(
            mapOf(1 to -30.0),
            SharedLedgerEngine.computeUpdateAccountDeltas(
                oldTx = originalExpense,
                newType = "expense",
                newAmount = 80.0,
                newAccountId = 1
            )
        )

        // Account changed from 1 to 2, same amount -> acc 1 +50, acc 2 -50
        assertEquals(
            mapOf(1 to 50.0, 2 to -50.0),
            SharedLedgerEngine.computeUpdateAccountDeltas(
                oldTx = originalExpense,
                newType = "expense",
                newAmount = 50.0,
                newAccountId = 2
            )
        )

        // Type flipped from expense 50 to income 50 on same account -> net +100
        assertEquals(
            mapOf(1 to 100.0),
            SharedLedgerEngine.computeUpdateAccountDeltas(
                oldTx = originalExpense,
                newType = "income",
                newAmount = 50.0,
                newAccountId = 1
            )
        )

        // Metadata-only edit (same type, amount, account) -> no balance delta
        assertTrue(
            SharedLedgerEngine.computeUpdateAccountDeltas(
                oldTx = originalExpense,
                newType = "expense",
                newAmount = 50.0,
                newAccountId = 1
            ).isEmpty()
        )

        // Transfer (1 -> 2, 200) edited to expense (1, 150) -> acc 1 +50, acc 2 -200
        val originalTransfer = LocalTransaction(
            id = 11L,
            date = "2026-11-16",
            type = "transfer",
            category = "转账",
            amount = 200.0,
            accountId = 1,
            toAccountId = 2
        )
        assertEquals(
            mapOf(1 to 50.0, 2 to -200.0),
            SharedLedgerEngine.computeUpdateAccountDeltas(
                oldTx = originalTransfer,
                newType = "expense",
                newAmount = 150.0,
                newAccountId = 1,
                newToAccountId = null
            )
        )
    }

    @Test
    fun sharedLedgerEngine_accountAndCategoryBuildersValidateAndNormalize() {
        val acc = SharedLedgerEngine.buildNewAccount(
            name = "  HSBC Visa  ",
            type = "CREDIT_CARD",
            balance = -120.456,
            creditLimit = 8000.0,
            orderNum = 8
        )
        assertEquals("HSBC Visa", acc.name)
        assertEquals("credit_card", acc.type)
        assertEquals(-120.46, acc.balance)
        assertEquals(8000.0, acc.creditLimit)
        assertEquals(8, acc.orderNum)

        val negativeLimitAcc = SharedLedgerEngine.buildNewAccount(
            name = "钱包",
            type = "cash",
            balance = 50.0,
            creditLimit = -100.0
        )
        assertEquals(0.0, negativeLimitAcc.creditLimit)

        assertFailsWith<IllegalArgumentException> {
            SharedLedgerEngine.buildNewAccount(name = "   ", type = "cash", balance = 0.0)
        }

        val cat = SharedLedgerEngine.buildNewCategory(
            name = "  宠物  ",
            type = "EXPENSE",
            orderNum = 17
        )
        assertEquals("宠物", cat.name)
        assertEquals("expense", cat.type)
        assertEquals(17, cat.orderNum)

        assertFailsWith<IllegalArgumentException> {
            SharedLedgerEngine.buildNewCategory(name = "", type = "expense")
        }
    }
}
