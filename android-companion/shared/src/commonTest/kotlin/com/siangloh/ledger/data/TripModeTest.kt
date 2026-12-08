package com.siangloh.ledger.data

import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.ui.i18n.SharedStrings
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TripModeTest {

    @Test
    fun tripModeStore_crudAndSingleActiveTripEnforcement() {
        TripModeStore.clear()
        try {
            assertTrue(TripModeStore.getAll().isEmpty())
            assertNull(TripModeStore.getActiveTrip())

            // Blank name is ignored
            TripModeStore.upsert(TripRecord(id = "blank", name = "   "))
            assertTrue(TripModeStore.getAll().isEmpty())

            // Create first active trip
            TripModeStore.upsert(
                TripRecord(
                    id = "trip-bkk",
                    name = "  Bangkok Weekend ",
                    emoji = "🍜",
                    budget = 1500.556,
                    startDate = "2026-12-10",
                    endDate = "2026-12-13",
                    currency = "thb",
                    exchangeRate = 0.13,
                    isActive = true,
                    createdAt = "2026-12-01"
                )
            )
            val afterFirst = TripModeStore.getAll()
            assertEquals(1, afterFirst.size)
            assertEquals("Bangkok Weekend", afterFirst[0].name)
            assertEquals(1500.56, afterFirst[0].budget)
            assertEquals("THB", afterFirst[0].currency)
            assertEquals(0.13, afterFirst[0].exchangeRate)
            assertTrue(afterFirst[0].isActive)
            assertEquals("trip-bkk", TripModeStore.getActiveTrip()?.id)

            // Upsert second active trip automatically deactivates the first
            TripModeStore.upsert(
                TripRecord(
                    id = "trip-tokyo",
                    name = "Tokyo 2026",
                    emoji = "✈️",
                    budget = 5000.0,
                    currency = "JPY",
                    exchangeRate = 0.029,
                    isActive = true,
                    createdAt = "2026-12-02"
                )
            )
            val allTwo = TripModeStore.getAll()
            assertEquals(2, allTwo.size)
            assertEquals(1, allTwo.count { it.isActive })
            assertEquals("trip-tokyo", TripModeStore.getActiveTrip()?.id)
            assertFalse(allTwo.first { it.id == "trip-bkk" }.isActive)

            // Switch active trip via setActiveTrip
            TripModeStore.setActiveTrip("trip-bkk")
            assertEquals("trip-bkk", TripModeStore.getActiveTrip()?.id)
            assertEquals(1, TripModeStore.getAll().count { it.isActive })

            // Deactivate all via setActiveTrip(null)
            TripModeStore.setActiveTrip(null)
            assertNull(TripModeStore.getActiveTrip())
            assertEquals(0, TripModeStore.getAll().count { it.isActive })

            // Update existing trip in place
            TripModeStore.upsert(
                allTwo.first { it.id == "trip-bkk" }.copy(budget = 2000.0, isActive = false)
            )
            assertEquals(2, TripModeStore.getAll().size)
            assertEquals(2000.0, TripModeStore.getAll().first { it.id == "trip-bkk" }.budget)

            // Delete removes only target trip
            TripModeStore.delete("trip-bkk")
            val remaining = TripModeStore.getAll()
            assertEquals(1, remaining.size)
            assertEquals("trip-tokyo", remaining[0].id)
        } finally {
            TripModeStore.clear()
        }
    }

    @Test
    fun tripTags_withTripTagAndExtractTripNamePreserveSavingsAndOtherTags() {
        val baseTags = "work, ${SharedLedgerEngine.SAVINGS_DEDUCT_TAG}, ${SharedLedgerEngine.SAVINGS_GOAL_TAG_PREFIX}旅行基金"

        // Append trip tag while preserving existing tags
        val tagged = TripModeStore.withTripTag(baseTags, "  Bangkok Weekend  ")
        assertEquals("work,动用储蓄,储蓄目标:旅行基金,行程:Bangkok Weekend", tagged)
        assertEquals("Bangkok Weekend", TripModeStore.extractTripName(tagged))
        assertTrue(SharedLedgerEngine.isFromSavings(tagged))
        assertEquals("旅行基金", SharedLedgerEngine.extractSavingsGoalName(tagged))

        // Replace prior trip tag with a new trip name
        val switched = TripModeStore.withTripTag(tagged, "Tokyo 2026")
        assertEquals("work,动用储蓄,储蓄目标:旅行基金,行程:Tokyo 2026", switched)
        assertEquals("Tokyo 2026", TripModeStore.extractTripName(switched))
        assertTrue(SharedLedgerEngine.isFromSavings(switched))
        assertEquals("旅行基金", SharedLedgerEngine.extractSavingsGoalName(switched))

        // Remove trip tag with null or blank while preserving all other tags
        val strippedNull = TripModeStore.withTripTag(switched, null)
        assertEquals("work,动用储蓄,储蓄目标:旅行基金", strippedNull)
        assertNull(TripModeStore.extractTripName(strippedNull))
        assertTrue(SharedLedgerEngine.isFromSavings(strippedNull))

        val strippedBlank = TripModeStore.withTripTag(switched, "   ")
        assertEquals("work,动用储蓄,储蓄目标:旅行基金", strippedBlank)
        assertNull(TripModeStore.extractTripName(strippedBlank))

        // Edge cases for extractTripName
        assertNull(TripModeStore.extractTripName(""))
        assertNull(TripModeStore.extractTripName("   "))
        assertNull(TripModeStore.extractTripName("work, 动用储蓄"))
        assertNull(TripModeStore.extractTripName("行程:   "))
        assertEquals("Penang", TripModeStore.extractTripName(" #行程: Penang , 动用储蓄 "))
    }

    @Test
    fun convertForeignToMyr_roundsCleanlyAndGuardsInvalidInputs() {
        assertEquals(130.0, TripModeStore.convertForeignToMyr(1000.0, 0.13))
        assertEquals(10.15, TripModeStore.convertForeignToMyr(350.0, 0.029))
        assertEquals(33.0, TripModeStore.convertForeignToMyr(10.0, 3.30))
        assertEquals(13.56, TripModeStore.convertForeignToMyr(100.0, 0.13556))

        // Non-finite / zero / negative safely return 0.0
        assertEquals(0.0, TripModeStore.convertForeignToMyr(0.0, 3.30))
        assertEquals(0.0, TripModeStore.convertForeignToMyr(-50.0, 3.30))
        assertEquals(0.0, TripModeStore.convertForeignToMyr(100.0, 0.0))
        assertEquals(0.0, TripModeStore.convertForeignToMyr(100.0, -1.5))
        assertEquals(0.0, TripModeStore.convertForeignToMyr(Double.NaN, 3.30))
        assertEquals(0.0, TripModeStore.convertForeignToMyr(100.0, Double.POSITIVE_INFINITY))
        assertEquals(0.0, TripModeStore.convertForeignToMyr(Double.NEGATIVE_INFINITY, 3.30))
    }

    @Test
    fun buildSummary_filtersByTripAndExpenseAndComputesBreakdownAndBudget() {
        val trip = TripRecord(
            id = "trip-bkk",
            name = "Bangkok",
            emoji = "🍜",
            budget = 1000.0,
            currency = "THB",
            exchangeRate = 0.13,
            isActive = true
        )
        val txs = listOf(
            LocalTransaction(id = 1, date = "2026-12-10", type = "expense", category = "餐饮", amount = 300.0, tags = "行程:Bangkok"),
            LocalTransaction(id = 2, date = "2026-12-11", type = "expense", category = "餐饮", amount = 200.0, tags = "动用储蓄,行程:bangkok"),
            LocalTransaction(id = 3, date = "2026-12-11", type = "expense", category = "交通", amount = 250.0, tags = "#行程:Bangkok"),
            LocalTransaction(id = 4, date = "2026-12-12", type = "expense", category = "购物", amount = 50.0, tags = "行程:Bangkok"),
            // Non-expense tagged with same trip should be ignored for spend/breakdown
            LocalTransaction(id = 5, date = "2026-12-12", type = "income", category = "其他收入", amount = 500.0, tags = "行程:Bangkok"),
            LocalTransaction(id = 6, date = "2026-12-12", type = "transfer", category = "内部转账", amount = 400.0, tags = "行程:Bangkok"),
            // Different trip should be ignored
            LocalTransaction(id = 7, date = "2026-12-12", type = "expense", category = "餐饮", amount = 999.0, tags = "行程:Tokyo")
        )

        val summary = TripModeStore.buildSummary(trip, txs)
        assertEquals(800.0, summary.totalSpent)
        assertEquals(4, summary.txCount)
        assertEquals(4, summary.transactions.size)
        assertEquals(200.0, summary.remainingBudget)
        assertTrue(abs(summary.budgetRatio - 0.8) < 0.0001)

        // Category breakdown sorted descending: 餐饮 500 (62.5%), 交通 250 (31.25%), 购物 50 (6.25%)
        assertEquals(3, summary.categoryBreakdown.size)
        assertEquals("餐饮", summary.categoryBreakdown[0].category)
        assertEquals(500.0, summary.categoryBreakdown[0].amount)
        assertTrue(abs(summary.categoryBreakdown[0].ratio - 0.625) < 0.0001)

        assertEquals("交通", summary.categoryBreakdown[1].category)
        assertEquals(250.0, summary.categoryBreakdown[1].amount)
        assertTrue(abs(summary.categoryBreakdown[1].ratio - 0.3125) < 0.0001)

        assertEquals("购物", summary.categoryBreakdown[2].category)
        assertEquals(50.0, summary.categoryBreakdown[2].amount)
        assertTrue(abs(summary.categoryBreakdown[2].ratio - 0.0625) < 0.0001)

        // Over-budget clamps remainingBudget to 0.0 while preserving ratio > 1.0
        val smallBudgetTrip = trip.copy(budget = 400.0)
        val overSummary = TripModeStore.buildSummary(smallBudgetTrip, txs)
        assertEquals(0.0, overSummary.remainingBudget)
        assertTrue(abs(overSummary.budgetRatio - 2.0) < 0.0001)

        // Zero budget yields 0.0 remaining and 0.0 ratio
        val noBudgetTrip = trip.copy(budget = 0.0)
        val noBudgetSummary = TripModeStore.buildSummary(noBudgetTrip, txs)
        assertEquals(0.0, noBudgetSummary.remainingBudget)
        assertEquals(0.0, noBudgetSummary.budgetRatio)
    }

    @Test
    fun categoryLocalization_rentAndTelecomTrilingual() {
        assertEquals("房租", SharedStrings.localizeCategory("房租", "zh"))
        assertEquals("Rent", SharedStrings.localizeCategory("房租", "en"))
        assertEquals("Sewa", SharedStrings.localizeCategory("房租", "ms"))

        assertEquals("通讯", SharedStrings.localizeCategory("通讯", "zh"))
        assertEquals("Telecom", SharedStrings.localizeCategory("通讯", "en"))
        assertEquals("Telekomunikasi", SharedStrings.localizeCategory("通讯", "ms"))
    }
}
