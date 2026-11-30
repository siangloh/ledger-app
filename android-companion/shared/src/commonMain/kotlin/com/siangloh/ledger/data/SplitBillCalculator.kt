package com.siangloh.ledger.data

import com.siangloh.ledger.parser.ReceiptTextParser
import kotlin.math.floor
import kotlin.math.round

data class SplitItem(
    val id: String,
    val name: String,
    val amount: Double,
    val assignedTo: Set<String> = emptySet()
)

data class SplitBillResult(
    val subtotal: Double,
    val serviceCharge: Double,
    val sst: Double,
    val grandTotal: Double,
    val perPerson: Map<String, Double>
)

object SplitBillCalculator {

    private val EXTRA_SKIP_KEYWORDS = listOf(
        "subtotal", "sub-total", "sub total", "total", "grand total", "net total", "nett total",
        "service charge", "svc chg", "svc charge", "service tax", "sst", "gst", "tax",
        "rounding", "round adj", "discount", "voucher", "promo", "rebate",
        "cash", "change", "baki", "tunai", "visa", "mastercard", "duitnow", "tng", "grabpay",
        "小计", "总计", "合计", "服务费", "消费税", "税费", "现金", "找零", "实付", "应付"
    )

    private val SIMPLE_LINE_REGEX = Regex(
        """^(.+?)\s+(?:RM|MYR|\$)?\s*([0-9]{1,3}(?:,[0-9]{3})*\.[0-9]{2}|[0-9]{1,5}[.,][0-9]{2})\s*$""",
        setOf(RegexOption.IGNORE_CASE)
    )

    /**
     * Calculates an AA split bill breakdown with optional Malaysian Service Charge (%) and SST (%).
     *
     * - Items with empty [SplitItem.assignedTo] (or assignees not in [participants]) are split
     *   equally across all [participants].
     * - Service charge and SST are applied on [subtotal] and distributed proportionally to each
     *   participant's item subtotal share.
     * - All monetary outputs are rounded cleanly to 2 decimal places.
     */
    fun calculate(
        items: List<SplitItem>,
        participants: List<String>,
        serviceChargePercent: Double = 0.0,
        sstPercent: Double = 0.0
    ): SplitBillResult {
        val cleanParticipants = participants
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (cleanParticipants.isEmpty()) {
            return SplitBillResult(
                subtotal = 0.0,
                serviceCharge = 0.0,
                sst = 0.0,
                grandTotal = 0.0,
                perPerson = emptyMap()
            )
        }

        val participantSet = cleanParticipants.toSet()
        val rawPerPersonSubtotal = LinkedHashMap<String, Double>(cleanParticipants.size).apply {
            cleanParticipants.forEach { put(it, 0.0) }
        }

        var rawSubtotal = 0.0
        for (item in items) {
            if (!item.amount.isFinite() || item.amount <= 0.0) continue
            rawSubtotal += item.amount
            val validAssignees = item.assignedTo
                .map { it.trim() }
                .filter { it in participantSet }
                .distinct()
            val shareHolders = if (validAssignees.isEmpty()) cleanParticipants else validAssignees
            val share = item.amount / shareHolders.size
            for (person in shareHolders) {
                rawPerPersonSubtotal[person] = (rawPerPersonSubtotal[person] ?: 0.0) + share
            }
        }

        val safeSvcPct = if (serviceChargePercent.isFinite() && serviceChargePercent > 0.0) {
            serviceChargePercent
        } else {
            0.0
        }
        val safeSstPct = if (sstPercent.isFinite() && sstPercent > 0.0) {
            sstPercent
        } else {
            0.0
        }

        val subtotal = round2(rawSubtotal)
        val serviceCharge = round2(rawSubtotal * (safeSvcPct / 100.0))
        val sst = round2(rawSubtotal * (safeSstPct / 100.0))
        val grandTotal = round2(subtotal + serviceCharge + sst)

        val grandTotalCents = round(grandTotal * 100.0).toLong()
        val rawCents = DoubleArray(cleanParticipants.size)
        val floorCents = LongArray(cleanParticipants.size)
        val remainders = DoubleArray(cleanParticipants.size)
        var sumFloorCents = 0L

        for (i in cleanParticipants.indices) {
            val person = cleanParticipants[i]
            val personSub = rawPerPersonSubtotal[person] ?: 0.0
            val ratio = if (rawSubtotal > 0.0) personSub / rawSubtotal else 0.0
            val personTotal = personSub + (serviceCharge * ratio) + (sst * ratio)
            val exactCents = personTotal * 100.0
            val floored = floor(exactCents).toLong()
            rawCents[i] = exactCents
            floorCents[i] = floored
            remainders[i] = exactCents - floored.toDouble()
            sumFloorCents += floored
        }

        val diffCents = (grandTotalCents - sumFloorCents).toInt()
        if (diffCents > 0) {
            val order = cleanParticipants.indices.sortedWith(
                compareByDescending<Int> { remainders[it] }.thenBy { it }
            )
            for (k in 0 until minOf(diffCents, order.size)) {
                floorCents[order[k]] += 1L
            }
        } else if (diffCents < 0) {
            val order = cleanParticipants.indices
                .filter { floorCents[it] > 0L }
                .sortedWith(compareBy<Int> { remainders[it] }.thenByDescending { it })
            for (k in 0 until minOf(-diffCents, order.size)) {
                floorCents[order[k]] -= 1L
            }
        }

        val perPerson = LinkedHashMap<String, Double>(cleanParticipants.size)
        for (i in cleanParticipants.indices) {
            perPerson[cleanParticipants[i]] = round2(floorCents[i] / 100.0)
        }

        return SplitBillResult(
            subtotal = subtotal,
            serviceCharge = serviceCharge,
            sst = sst,
            grandTotal = grandTotal,
            perPerson = perPerson
        )
    }

    /**
     * Parses common Malaysian receipt text lines (e.g. "Nasi Lemak 12.50", "Teh Tarik RM 3.50")
     * into [SplitItem] entries while skipping summary, tax, service charge, and payment lines.
     */
    fun extractItemsFromReceiptText(rawText: String): List<SplitItem> {
        if (rawText.isBlank()) return emptyList()
        val lines = rawText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return emptyList()

        val parsed = ReceiptTextParser.parseLinesToReceiptResult(lines)
        val fromParser = parsed.items
            .filter { item ->
                item.price > 0.0 &&
                    item.name.isNotBlank() &&
                    !isSummaryOrPaymentLine(item.name)
            }
            .mapIndexed { index, item ->
                SplitItem(
                    id = item.id.ifBlank { "receipt_item_$index" },
                    name = item.name.trim(),
                    amount = round2(item.price),
                    assignedTo = emptySet()
                )
            }

        if (fromParser.isNotEmpty()) {
            return fromParser
        }

        // Fallback for minimal single-line or compact pasted lists
        val fallback = mutableListOf<SplitItem>()
        lines.forEachIndexed { idx, line ->
            if (isSummaryOrPaymentLine(line)) return@forEachIndexed
            val match = SIMPLE_LINE_REGEX.find(line) ?: return@forEachIndexed
            val name = match.groupValues[1].trim()
            if (name.isBlank() || isSummaryOrPaymentLine(name)) return@forEachIndexed
            val amountStr = match.groupValues[2]
                .replace(",", if (match.groupValues[2].contains('.')) "" else ".")
            val amount = amountStr.toDoubleOrNull() ?: return@forEachIndexed
            if (amount > 0.0 && amount < 50000.0) {
                fallback.add(
                    SplitItem(
                        id = "receipt_item_${idx}_${fallback.size}",
                        name = name.take(48),
                        amount = round2(amount),
                        assignedTo = emptySet()
                    )
                )
            }
        }
        return fallback
    }

    private fun isSummaryOrPaymentLine(text: String): Boolean {
        val lower = text.trim().lowercase()
        return EXTRA_SKIP_KEYWORDS.any { keyword ->
            if (keyword.all { it.isLetter() && it.code < 128 }) {
                Regex("""\b${Regex.escape(keyword)}\b""").containsMatchIn(lower)
            } else {
                lower.contains(keyword)
            }
        }
    }

    private fun round2(value: Double): Double {
        if (!value.isFinite()) return 0.0
        val rounded = round(value * 100.0) / 100.0
        return if (rounded == 0.0) 0.0 else rounded
    }
}
