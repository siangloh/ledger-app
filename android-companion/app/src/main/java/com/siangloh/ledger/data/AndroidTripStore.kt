package com.siangloh.ledger.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToLong

data class AndroidTrip(
    val id: String,
    val name: String,
    val emoji: String = "✈️",
    val budget: Double = 0.0,
    val startDate: String = "",
    val endDate: String = "",
    val currency: String = "MYR",
    val exchangeRate: Double = 1.0,
    val isActive: Boolean = false
)

object AndroidTripStore {
    private const val TAG = "AndroidTripStore"
    private const val PREFS_NAME = "ledger_trips_prefs"
    private const val KEY_TRIPS_JSON = "trips_json"

    const val TAG_TRIP_PREFIX = "行程:"
    private const val TAG_TRIP_PREFIX_FULLWIDTH = "行程："

    val SUPPORTED_CURRENCIES: List<String> = listOf(
        "MYR", "SGD", "THB", "JPY", "USD", "CNY", "TWD", "EUR"
    )

    val DEFAULT_EXCHANGE_RATES: Map<String, Double> = mapOf(
        "MYR" to 1.0,
        "SGD" to 3.30,
        "THB" to 0.13,
        "JPY" to 0.030,
        "USD" to 4.45,
        "CNY" to 0.62,
        "TWD" to 0.14,
        "EUR" to 4.80
    )

    fun defaultRateForCurrency(currency: String): Double {
        return DEFAULT_EXCHANGE_RATES[currency.trim().uppercase(Locale.ROOT)] ?: 1.0
    }

    private fun roundCurrency(value: Double): Double {
        if (!value.isFinite()) return 0.0
        return (value * 100.0).roundToLong() / 100.0
    }

    private fun sanitizeTripName(raw: String): String {
        return raw.replace(',', ' ')
            .replace('，', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun normalizeTrip(trip: AndroidTrip): AndroidTrip {
        val cleanCurrency = trip.currency.trim().uppercase(Locale.ROOT).ifBlank { "MYR" }
        val cleanRate = when {
            cleanCurrency == "MYR" -> 1.0
            !trip.exchangeRate.isFinite() || trip.exchangeRate <= 0.0 -> defaultRateForCurrency(cleanCurrency)
            else -> trip.exchangeRate
        }
        return trip.copy(
            id = trip.id.trim().ifBlank { UUID.randomUUID().toString() },
            name = sanitizeTripName(trip.name),
            emoji = trip.emoji.trim().ifBlank { "✈️" },
            budget = roundCurrency(max(0.0, if (trip.budget.isFinite()) trip.budget else 0.0)),
            startDate = trip.startDate.trim(),
            endDate = trip.endDate.trim(),
            currency = cleanCurrency,
            exchangeRate = cleanRate
        )
    }

    private fun parseTripJson(obj: JSONObject): AndroidTrip? {
        val rawId = obj.opt("id")?.toString()?.trim().orEmpty()
        val id = rawId.ifBlank { UUID.randomUUID().toString() }
        val name = sanitizeTripName(obj.optString("name", ""))
        if (name.isEmpty()) return null
        val emoji = obj.optString("emoji", "✈️").trim().ifBlank { "✈️" }
        val rawBudget = obj.optDouble("budget", 0.0)
        val budget = roundCurrency(max(0.0, if (rawBudget.isFinite()) rawBudget else 0.0))
        val startDate = obj.optString("start_date", "").trim()
        val endDate = obj.optString("end_date", "").trim()
        val currency = obj.optString("currency", "MYR").trim().uppercase(Locale.ROOT).ifBlank { "MYR" }
        val rawRate = obj.optDouble("exchange_rate", defaultRateForCurrency(currency))
        val exchangeRate = if (currency == "MYR") {
            1.0
        } else if (rawRate.isFinite() && rawRate > 0.0) {
            rawRate
        } else {
            defaultRateForCurrency(currency)
        }
        val isActive = obj.optBoolean("is_active", false)
        return AndroidTrip(
            id = id,
            name = name,
            emoji = emoji,
            budget = budget,
            startDate = startDate,
            endDate = endDate,
            currency = currency,
            exchangeRate = exchangeRate,
            isActive = isActive
        )
    }

    private fun saveTrips(context: Context, trips: List<AndroidTrip>) {
        try {
            val arr = JSONArray()
            var activeSeen = false
            for (raw in trips) {
                val normalized = normalizeTrip(raw)
                if (normalized.name.isEmpty()) continue
                val effectiveActive = if (normalized.isActive && !activeSeen) {
                    activeSeen = true
                    true
                } else {
                    false
                }
                arr.put(
                    JSONObject().apply {
                        put("id", normalized.id)
                        put("name", normalized.name)
                        put("emoji", normalized.emoji)
                        put("budget", normalized.budget)
                        put("start_date", normalized.startDate)
                        put("end_date", normalized.endDate)
                        put("currency", normalized.currency)
                        put("exchange_rate", normalized.exchangeRate)
                        put("is_active", effectiveActive)
                    }
                )
            }
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_TRIPS_JSON, arr.toString())
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save trips JSON: ${e.message}", e)
        }
    }

    fun getTrips(context: Context): List<AndroidTrip> {
        val result = mutableListOf<AndroidTrip>()
        try {
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = sp.getString(KEY_TRIPS_JSON, "[]") ?: "[]"
            val arr = JSONArray(raw)
            var activeSeen = false
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val parsed = parseTripJson(obj) ?: continue
                val effectiveActive = if (parsed.isActive && !activeSeen) {
                    activeSeen = true
                    true
                } else {
                    false
                }
                result.add(if (parsed.isActive == effectiveActive) parsed else parsed.copy(isActive = effectiveActive))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load trips JSON: ${e.message}", e)
        }
        return result
    }

    fun getActiveTrip(context: Context): AndroidTrip? {
        return getTrips(context).firstOrNull { it.isActive }
    }

    fun upsertTrip(context: Context, trip: AndroidTrip): List<AndroidTrip> {
        val normalized = normalizeTrip(trip)
        if (normalized.name.isEmpty()) return getTrips(context)
        val existing = getTrips(context).toMutableList()
        val idx = existing.indexOfFirst { it.id == normalized.id }
        val updated = if (idx >= 0) {
            existing.mapIndexed { i, item ->
                when {
                    i == idx -> normalized
                    normalized.isActive -> item.copy(isActive = false)
                    else -> item
                }
            }
        } else {
            val base = if (normalized.isActive) existing.map { it.copy(isActive = false) } else existing
            listOf(normalized) + base
        }
        saveTrips(context, updated)
        return updated
    }

    fun setActiveTrip(context: Context, tripId: String?): List<AndroidTrip> {
        val targetId = tripId?.trim().orEmpty()
        val updated = getTrips(context).map { trip ->
            trip.copy(isActive = targetId.isNotEmpty() && trip.id == targetId)
        }
        saveTrips(context, updated)
        return updated
    }

    fun deleteTrip(context: Context, tripId: String): List<AndroidTrip> {
        val updated = getTrips(context).filterNot { it.id == tripId }
        saveTrips(context, updated)
        return updated
    }

    fun extractTripName(tags: String): String? {
        if (tags.isBlank()) return null
        return tags.split(',', '，')
            .asSequence()
            .map { it.trim().removePrefix("#").trim() }
            .firstNotNullOfOrNull { token ->
                when {
                    token.startsWith(TAG_TRIP_PREFIX) ->
                        token.removePrefix(TAG_TRIP_PREFIX).trim().takeIf { it.isNotEmpty() }
                    token.startsWith(TAG_TRIP_PREFIX_FULLWIDTH) ->
                        token.removePrefix(TAG_TRIP_PREFIX_FULLWIDTH).trim().takeIf { it.isNotEmpty() }
                    else -> null
                }
            }
    }

    fun withTripTag(tags: String, tripName: String?): String {
        val tokens = tags.split(',', '，')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot {
                val stripped = it.removePrefix("#").trim()
                stripped.startsWith(TAG_TRIP_PREFIX) || stripped.startsWith(TAG_TRIP_PREFIX_FULLWIDTH)
            }
            .toMutableList()
        val cleanTrip = tripName?.let { sanitizeTripName(it) }.orEmpty()
        if (cleanTrip.isNotEmpty()) {
            tokens.add("$TAG_TRIP_PREFIX$cleanTrip")
        }
        return tokens.joinToString(", ")
    }

    fun convertForeignToMyr(foreignAmount: Double, exchangeRate: Double): Double {
        if (!foreignAmount.isFinite() || !exchangeRate.isFinite()) return 0.0
        if (foreignAmount <= 0.0 || exchangeRate <= 0.0) return 0.0
        return roundCurrency(foreignAmount * exchangeRate)
    }
}
