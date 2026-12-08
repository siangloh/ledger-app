package com.siangloh.ledger.data

import com.siangloh.ledger.core.format.todayDateString
import com.siangloh.ledger.core.json.JSONArray
import com.siangloh.ledger.core.json.JSONObject
import com.siangloh.ledger.core.prefs.PlatformContextHolder
import com.siangloh.ledger.core.prefs.PlatformPrefs
import com.siangloh.ledger.data.entities.LocalTransaction
import kotlinx.datetime.Clock
import kotlin.math.round

data class TripRecord(
    val id: String,
    val name: String,
    val emoji: String = "✈️",
    val budget: Double = 0.0,
    val startDate: String = "",
    val endDate: String = "",
    val currency: String = "MYR",
    val exchangeRate: Double = 1.0,
    val isActive: Boolean = false,
    val createdAt: String = ""
)

data class TripCategoryItem(
    val category: String,
    val amount: Double,
    val ratio: Double
)

data class TripSummary(
    val trip: TripRecord,
    val totalSpent: Double,
    val txCount: Int,
    val remainingBudget: Double,
    val budgetRatio: Double,
    val categoryBreakdown: List<TripCategoryItem>,
    val transactions: List<LocalTransaction>
)

object TripModeStore {
    const val TRIP_TAG_PREFIX = "行程:"

    private const val PREFS_NAME = "ledger_trips_prefs"
    private const val KEY_TRIPS_JSON = "trips_json"

    private val memoryFallback = mutableMapOf<String, String>()
    private val prefs: PlatformPrefs by lazy { PlatformPrefs(PREFS_NAME) }

    val supportedCurrencies: List<String> = listOf("MYR", "SGD", "THB", "JPY", "USD", "CNY", "TWD", "EUR")

    fun defaultExchangeRateToMyr(currency: String): Double = when (currency.trim().uppercase()) {
        "MYR" -> 1.0
        "SGD" -> 3.30
        "THB" -> 0.13
        "JPY" -> 0.029
        "USD" -> 4.45
        "CNY" -> 0.61
        "TWD" -> 0.135
        "EUR" -> 4.80
        else -> 1.0
    }

    fun getAll(): List<TripRecord> {
        val raw = readRaw(KEY_TRIPS_JSON)?.trim()
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            parseTripsArray(JSONArray(raw))
        } catch (e: Exception) {
            println("TripModeStore: failed to parse trips: ${e.message}")
            emptyList()
        }
    }

    fun getActiveTrip(): TripRecord? = getAll().firstOrNull { it.isActive }

    fun upsert(trip: TripRecord) {
        val cleanName = trip.name.replace(',', ' ').replace(Regex("\\s+"), " ").trim()
        if (cleanName.isBlank()) return

        val current = getAll().toMutableList()
        val normalizedId = trip.id.trim().ifBlank {
            "trip_${Clock.System.now().toEpochMilliseconds()}_${current.size + 1}"
        }
        val safeBudget = if (trip.budget.isFinite() && trip.budget > 0.0) {
            roundCents(trip.budget)
        } else {
            0.0
        }
        val cleanCurrency = trip.currency.trim().uppercase().ifBlank { "MYR" }
        val safeRate = if (cleanCurrency == "MYR") {
            1.0
        } else if (trip.exchangeRate.isFinite() && trip.exchangeRate > 0.0) {
            trip.exchangeRate
        } else {
            defaultExchangeRateToMyr(cleanCurrency)
        }

        val normalized = trip.copy(
            id = normalizedId,
            name = cleanName,
            emoji = trip.emoji.trim().ifBlank { "✈️" },
            budget = safeBudget,
            startDate = trip.startDate.trim(),
            endDate = trip.endDate.trim(),
            currency = cleanCurrency,
            exchangeRate = safeRate,
            createdAt = trip.createdAt.trim().ifBlank { todayDateString() }
        )

        val existingIndex = current.indexOfFirst { it.id == normalized.id }
        if (normalized.isActive) {
            for (i in current.indices) {
                if (current[i].isActive && current[i].id != normalized.id) {
                    current[i] = current[i].copy(isActive = false)
                }
            }
        }
        if (existingIndex >= 0) {
            current[existingIndex] = normalized
        } else {
            current.add(normalized)
        }
        saveAll(current)
    }

    fun setActiveTrip(id: String?) {
        val trimmedId = id?.trim()?.takeIf { it.isNotEmpty() }
        val current = getAll()
        if (current.isEmpty()) return
        val updated = current.map { trip ->
            trip.copy(isActive = trimmedId != null && trip.id == trimmedId)
        }
        saveAll(updated)
    }

    fun delete(id: String) {
        val trimmedId = id.trim()
        if (trimmedId.isBlank()) return
        val updated = getAll().filterNot { it.id == trimmedId }
        saveAll(updated)
    }

    fun clear() {
        writeRaw(KEY_TRIPS_JSON, null)
    }

    private fun isTripTag(raw: String): Boolean {
        val token = raw.trim().removePrefix("#").trim()
        return token.startsWith(TRIP_TAG_PREFIX)
    }

    fun extractTripName(tags: String): String? {
        if (tags.isBlank()) return null
        for (raw in tags.split(',')) {
            val token = raw.trim().removePrefix("#").trim()
            if (token.startsWith(TRIP_TAG_PREFIX)) {
                val name = token.removePrefix(TRIP_TAG_PREFIX).trim()
                if (name.isNotEmpty()) return name
            }
        }
        return null
    }

    fun withTripTag(tags: String, tripName: String?): String {
        val cleaned = tags.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !isTripTag(it) }
            .toMutableList()
        val trimmedTrip = tripName?.replace(',', ' ')?.replace(Regex("\\s+"), " ")?.trim()
        if (!trimmedTrip.isNullOrBlank()) {
            cleaned.add("$TRIP_TAG_PREFIX$trimmedTrip")
        }
        return cleaned.joinToString(",")
    }

    fun convertForeignToMyr(foreignAmount: Double, exchangeRate: Double): Double {
        if (!foreignAmount.isFinite() || !exchangeRate.isFinite()) return 0.0
        if (foreignAmount <= 0.0 || exchangeRate <= 0.0) return 0.0
        val converted = foreignAmount * exchangeRate
        if (!converted.isFinite()) return 0.0
        return roundCents(converted)
    }

    fun buildSummary(trip: TripRecord, allTransactions: List<LocalTransaction>): TripSummary {
        val targetName = trip.name.trim()
        val matchedExpenses = if (targetName.isBlank()) {
            emptyList()
        } else {
            allTransactions
                .filter { tx ->
                    tx.type == "expense" &&
                        extractTripName(tx.tags)?.equals(targetName, ignoreCase = true) == true
                }
                .sortedWith(compareByDescending<LocalTransaction> { it.date }.thenByDescending { it.id })
        }

        val totalSpent = roundCents(
            matchedExpenses.sumOf { tx ->
                if (tx.amount.isFinite() && tx.amount > 0.0) tx.amount else 0.0
            }
        )
        val safeBudget = if (trip.budget.isFinite() && trip.budget > 0.0) roundCents(trip.budget) else 0.0
        val remainingBudget = if (safeBudget > 0.0) {
            roundCents((safeBudget - totalSpent).coerceAtLeast(0.0))
        } else {
            0.0
        }
        val budgetRatio = if (safeBudget > 0.0) totalSpent / safeBudget else 0.0

        val categoryTotals = linkedMapOf<String, Double>()
        for (tx in matchedExpenses) {
            val safeAmt = if (tx.amount.isFinite() && tx.amount > 0.0) tx.amount else 0.0
            val cat = SharedLedgerEngine.cleanCategoryName(tx.category).ifBlank { "其他" }
            categoryTotals[cat] = (categoryTotals[cat] ?: 0.0) + safeAmt
        }

        val breakdown = categoryTotals.entries
            .map { (cat, sum) ->
                val rounded = roundCents(sum)
                val ratio = if (totalSpent > 0.0) rounded / totalSpent else 0.0
                TripCategoryItem(category = cat, amount = rounded, ratio = ratio)
            }
            .sortedWith(compareByDescending<TripCategoryItem> { it.amount }.thenBy { it.category })

        return TripSummary(
            trip = trip,
            totalSpent = totalSpent,
            txCount = matchedExpenses.size,
            remainingBudget = remainingBudget,
            budgetRatio = budgetRatio,
            categoryBreakdown = breakdown,
            transactions = matchedExpenses
        )
    }

    private fun toJsonArray(trips: List<TripRecord>): JSONArray {
        val arr = JSONArray()
        for (trip in trips) {
            val obj = JSONObject()
                .put("id", trip.id)
                .put("name", trip.name)
                .put("emoji", trip.emoji.trim().ifBlank { "✈️" })
                .put("budget", if (trip.budget.isFinite() && trip.budget > 0.0) roundCents(trip.budget) else 0.0)
                .put("startDate", trip.startDate.trim())
                .put("endDate", trip.endDate.trim())
                .put("currency", trip.currency.trim().uppercase().ifBlank { "MYR" })
                .put("exchangeRate", if (trip.exchangeRate.isFinite() && trip.exchangeRate > 0.0) trip.exchangeRate else 1.0)
                .put("isActive", trip.isActive)
                .put("createdAt", trip.createdAt.trim())
            arr.put(obj)
        }
        return arr
    }

    private fun parseTripsArray(arr: JSONArray): List<TripRecord> {
        val result = ArrayList<TripRecord>(arr.length())
        var activeSeen = false
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val name = obj.optString("name", "").trim()
            if (id.isBlank() || name.isBlank()) continue
            val rawBudget = obj.optDouble("budget", 0.0)
            val safeBudget = if (rawBudget.isFinite() && rawBudget > 0.0) roundCents(rawBudget) else 0.0
            val currency = obj.optString("currency", "MYR").trim().uppercase().ifBlank { "MYR" }
            val rawRate = obj.optDouble("exchangeRate", 1.0)
            val safeRate = if (currency == "MYR") {
                1.0
            } else if (rawRate.isFinite() && rawRate > 0.0) {
                rawRate
            } else {
                defaultExchangeRateToMyr(currency)
            }
            val rawActive = obj.optBoolean("isActive", false)
            val effectiveActive = rawActive && !activeSeen
            if (effectiveActive) activeSeen = true

            result.add(
                TripRecord(
                    id = id,
                    name = name,
                    emoji = obj.optString("emoji", "✈️").trim().ifBlank { "✈️" },
                    budget = safeBudget,
                    startDate = obj.optString("startDate", "").trim(),
                    endDate = obj.optString("endDate", "").trim(),
                    currency = currency,
                    exchangeRate = safeRate,
                    isActive = effectiveActive,
                    createdAt = obj.optString("createdAt", "").trim()
                )
            )
        }
        return result
    }

    private fun saveAll(trips: List<TripRecord>) {
        writeRaw(KEY_TRIPS_JSON, toJsonArray(trips).toString())
    }

    private fun readRaw(key: String): String? {
        if (PlatformContextHolder.isInitialized) {
            try {
                return prefs.getString(key, null)
            } catch (e: Exception) {
                println("TripModeStore: failed to read preference '$key': ${e.message}")
            }
        }
        return memoryFallback[key]
    }

    private fun writeRaw(key: String, value: String?) {
        if (PlatformContextHolder.isInitialized) {
            try {
                if (value == null) prefs.remove(key) else prefs.putString(key, value)
                return
            } catch (e: Exception) {
                println("TripModeStore: failed to write preference '$key': ${e.message}")
            }
        }
        if (value == null) memoryFallback.remove(key) else memoryFallback[key] = value
    }

    private fun roundCents(value: Double): Double {
        val rounded = round(value * 100.0) / 100.0
        return if (rounded == 0.0) 0.0 else rounded
    }
}
