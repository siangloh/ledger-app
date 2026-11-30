package com.siangloh.ledger.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SplitBillCalculatorTest {

    @Test
    fun equalSplitWhenAssignedToIsEmpty() {
        val items = listOf(
            SplitItem(id = "1", name = "Nasi Lemak", amount = 12.50, assignedTo = emptySet()),
            SplitItem(id = "2", name = "Teh Tarik", amount = 3.50, assignedTo = emptySet())
        )
        val result = SplitBillCalculator.calculate(
            items = items,
            participants = listOf("Me", "Alice")
        )

        assertEquals(16.00, result.subtotal)
        assertEquals(0.00, result.serviceCharge)
        assertEquals(0.00, result.sst)
        assertEquals(16.00, result.grandTotal)
        assertEquals(8.00, result.perPerson["Me"])
        assertEquals(8.00, result.perPerson["Alice"])
    }

    @Test
    fun equalSplitThreeWayRoundsCleanlyToTwoDecimals() {
        val items = listOf(
            SplitItem(id = "1", name = "Shared Platter", amount = 10.00, assignedTo = emptySet())
        )
        val result = SplitBillCalculator.calculate(
            items = items,
            participants = listOf("Me", "Alice", "Bob")
        )

        assertEquals(10.00, result.subtotal)
        assertEquals(10.00, result.grandTotal)
        assertEquals(3.34, result.perPerson["Me"])
        assertEquals(3.33, result.perPerson["Alice"])
        assertEquals(3.33, result.perPerson["Bob"])
        val sumCents = result.perPerson.values.sumOf { kotlin.math.round(it * 100.0).toLong() }
        assertEquals(1000L, sumCents)
    }

    @Test
    fun largestRemainderMethodGuaranteesExactCentSumWithTaxes() {
        val items = listOf(
            SplitItem(id = "1", name = "Dish A", amount = 17.35, assignedTo = setOf("Me")),
            SplitItem(id = "2", name = "Dish B", amount = 23.40, assignedTo = setOf("Alice")),
            SplitItem(id = "3", name = "Shared", amount = 10.00, assignedTo = emptySet())
        )
        val result = SplitBillCalculator.calculate(
            items = items,
            participants = listOf("Me", "Alice", "Bob"),
            serviceChargePercent = 10.0,
            sstPercent = 6.0
        )

        val expectedCents = kotlin.math.round(result.grandTotal * 100.0).toLong()
        val actualSumCents = result.perPerson.values.sumOf { kotlin.math.round(it * 100.0).toLong() }
        assertEquals(expectedCents, actualSumCents)
    }

    @Test
    fun perPersonItemAssignmentAndSharedMix() {
        val items = listOf(
            SplitItem(id = "1", name = "Chicken Chop", amount = 22.00, assignedTo = setOf("Me")),
            SplitItem(id = "2", name = "Fish & Chips", amount = 26.00, assignedTo = setOf("Alice")),
            SplitItem(id = "3", name = "Fries", amount = 12.00, assignedTo = emptySet()),
            SplitItem(id = "4", name = "Pitcher", amount = 18.00, assignedTo = setOf("Me", "Bob"))
        )
        val result = SplitBillCalculator.calculate(
            items = items,
            participants = listOf("Me", "Alice", "Bob")
        )

        assertEquals(78.00, result.subtotal)
        assertEquals(78.00, result.grandTotal)
        // Me: 22 + 4 (fries/3) + 9 (pitcher/2) = 35.00
        // Alice: 26 + 4 (fries/3) = 30.00
        // Bob: 4 (fries/3) + 9 (pitcher/2) = 13.00
        assertEquals(35.00, result.perPerson["Me"])
        assertEquals(30.00, result.perPerson["Alice"])
        assertEquals(13.00, result.perPerson["Bob"])
    }

    @Test
    fun malaysianServiceCharge10AndSst6Math() {
        val items = listOf(
            SplitItem(id = "1", name = "Steak", amount = 60.00, assignedTo = setOf("Me")),
            SplitItem(id = "2", name = "Pasta", amount = 40.00, assignedTo = setOf("Alice"))
        )
        val result = SplitBillCalculator.calculate(
            items = items,
            participants = listOf("Me", "Alice"),
            serviceChargePercent = 10.0,
            sstPercent = 6.0
        )

        assertEquals(100.00, result.subtotal)
        assertEquals(10.00, result.serviceCharge)
        assertEquals(6.00, result.sst)
        assertEquals(116.00, result.grandTotal)
        // Proportional: Me = 60% of 116 = 69.60, Alice = 40% of 116 = 46.40
        assertEquals(69.60, result.perPerson["Me"])
        assertEquals(46.40, result.perPerson["Alice"])
    }

    @Test
    fun extractItemsFromMalaysianReceiptTextSkipsSummaryAndPaymentLines() {
        val receipt = """
            KOPITIAM SENTRAL SDN BHD
            Date: 29/11/2026 12:30 PM
            Nasi Lemak 12.50
            Teh Tarik RM 3.50
            2x Roti Canai 4.00
            Subtotal 20.00
            Service Charge 10% 2.00
            SST 6% 1.20
            Total 23.20
            Cash 30.00
            Change 6.80
        """.trimIndent()

        val items = SplitBillCalculator.extractItemsFromReceiptText(receipt)

        assertEquals(3, items.size)
        assertEquals("Nasi Lemak", items[0].name)
        assertEquals(12.50, items[0].amount)
        assertTrue(items[0].assignedTo.isEmpty())

        assertEquals("Teh Tarik", items[1].name)
        assertEquals(3.50, items[1].amount)

        assertEquals("2x Roti Canai", items[2].name)
        assertEquals(4.00, items[2].amount)
    }

    @Test
    fun emptyParticipantsAndEmptyReceiptHandledCleanly() {
        val calc = SplitBillCalculator.calculate(
            items = listOf(SplitItem("1", "Coffee", 10.0)),
            participants = emptyList(),
            serviceChargePercent = 10.0,
            sstPercent = 6.0
        )
        assertEquals(0.0, calc.subtotal)
        assertEquals(0.0, calc.grandTotal)
        assertTrue(calc.perPerson.isEmpty())

        assertTrue(SplitBillCalculator.extractItemsFromReceiptText("   \n  ").isEmpty())
    }
}
