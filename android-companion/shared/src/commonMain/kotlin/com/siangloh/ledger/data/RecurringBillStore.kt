package com.siangloh.ledger.data

import com.siangloh.ledger.core.format.daysInMonth
import com.siangloh.ledger.core.json.JSONArray
import com.siangloh.ledger.core.json.JSONObject
import com.siangloh.ledger.core.prefs.PlatformContextHolder
import com.siangloh.ledger.core.prefs.PlatformPrefs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock
import kotlin.math.round

data class RecurringBill(
    val id: String,
    val title: String,
    val amount: Double,
    val type: String,
    val category: String,
    val accountId: Int?,
    val dayOfMonth: Int,
    val enabled: Boolean = true,
    val lastPostedMonth: String = ""
)

object RecurringBillStore {
    private const val PREFS_NAME = "ledger_recurring_prefs"
    private const val KEY_BILLS_JSON = "recurring_bills_json"

    private val memoryFallback = mutableMapOf<String, String>()
    private val prefs: PlatformPrefs by lazy { PlatformPrefs(PREFS_NAME) }
    private val processMutex = Mutex()

    fun getAll(): List<RecurringBill> {
        val raw = readRaw(KEY_BILLS_JSON)?.trim()
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = ArrayList<RecurringBill>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val title = obj.optString("title", "").trim()
                if (id.isBlank() || title.isBlank()) continue
                val rawAmount = obj.optDouble("amount", 0.0)
                val safeAmount = if (rawAmount.isFinite() && rawAmount > 0.0) roundCents(rawAmount) else 0.0
                val accountId = if (obj.isNull("accountId")) null else obj.optInt("accountId", -1).takeIf { it > 0 }
                result.add(
                    RecurringBill(
                        id = id,
                        title = title,
                        amount = safeAmount,
                        type = obj.optString("type", "expense").ifBlank { "expense" },
                        category = SharedLedgerEngine.cleanCategoryName(obj.optString("category", "账单")),
                        accountId = accountId,
                        dayOfMonth = obj.optInt("dayOfMonth", 1).coerceIn(1, 31),
                        enabled = obj.optBoolean("enabled", true),
                        lastPostedMonth = obj.optString("lastPostedMonth", "").trim()
                    )
                )
            }
            result
        } catch (e: Exception) {
            println("RecurringBillStore: failed to parse recurring bills: ${e.message}")
            emptyList()
        }
    }

    fun upsert(bill: RecurringBill) {
        val current = getAll().toMutableList()
        val normalizedId = bill.id.trim().ifBlank {
            "bill_${Clock.System.now().toEpochMilliseconds()}_${current.size + 1}"
        }
        val normalized = bill.copy(
            id = normalizedId,
            title = bill.title.trim(),
            amount = if (bill.amount.isFinite() && bill.amount > 0.0) roundCents(bill.amount) else 0.0,
            type = bill.type.trim().lowercase().ifBlank { "expense" },
            category = SharedLedgerEngine.cleanCategoryName(bill.category),
            accountId = bill.accountId?.takeIf { it > 0 },
            dayOfMonth = bill.dayOfMonth.coerceIn(1, 31),
            lastPostedMonth = bill.lastPostedMonth.trim()
        )
        if (normalized.title.isBlank()) return

        val existingIndex = current.indexOfFirst { it.id == normalized.id }
        if (existingIndex >= 0) {
            current[existingIndex] = normalized
        } else {
            current.add(normalized)
        }
        saveAll(current)
    }

    fun delete(id: String) {
        val trimmedId = id.trim()
        if (trimmedId.isBlank()) return
        val updated = getAll().filterNot { it.id == trimmedId }
        saveAll(updated)
    }

    fun toggleEnabled(id: String, enabled: Boolean) {
        val trimmedId = id.trim()
        if (trimmedId.isBlank()) return
        val updated = getAll().map { bill ->
            if (bill.id == trimmedId) bill.copy(enabled = enabled) else bill
        }
        saveAll(updated)
    }

    fun clear() {
        writeRaw(KEY_BILLS_JSON, null)
    }

    suspend fun processDueBills(todayDate: String): Int =
        processDueBills(todayDate, AppDatabase.getInstance())

    suspend fun processDueBills(todayDate: String, db: AppDatabase): Int =
        processDueBills(todayDate) { bill, postDate ->
            val tags = if (bill.type.equals("savings", ignoreCase = true)) {
                val fixedName = SharedLedgerEngine.fixedSavingsDisplayName(bill.category, bill.title)
                "#fixed_savings,${SharedLedgerEngine.TAG_FIXED_SAVINGS_PREFIX}$fixedName"
            } else {
                ""
            }
            SharedLedgerEngine.recordTransaction(
                date = postDate,
                type = bill.type,
                category = bill.category,
                amount = bill.amount,
                note = bill.title,
                tags = tags,
                accountId = bill.accountId,
                source = "recurring",
                db = db
            )
        }

    suspend fun processDueBills(
        todayDate: String,
        postTransaction: suspend (bill: RecurringBill, postDate: String) -> Unit
    ): Int = processMutex.withLock {
        val parsed = parseDateParts(todayDate) ?: return@withLock 0
        val (currentMonth, todayDay, normalizedDate) = parsed
        val maxDayInMonth = daysInMonth(currentMonth)

        val candidates = getAll()
        if (candidates.isEmpty()) return@withLock 0

        var postedCount = 0
        for (bill in candidates) {
            if (!bill.enabled) continue
            if (!bill.amount.isFinite() || bill.amount <= 0.0) continue
            if (bill.lastPostedMonth.isNotBlank() && bill.lastPostedMonth >= currentMonth) continue

            val effectiveDueDay = bill.dayOfMonth.coerceIn(1, maxDayInMonth)
            if (todayDay >= effectiveDueDay) {
                postTransaction(bill, normalizedDate)
                val freshBills = getAll().toMutableList()
                val idx = freshBills.indexOfFirst { it.id == bill.id }
                if (idx >= 0) {
                    freshBills[idx] = freshBills[idx].copy(lastPostedMonth = currentMonth)
                    saveAll(freshBills)
                }
                postedCount++
            }
        }
        postedCount
    }

    private fun saveAll(bills: List<RecurringBill>) {
        val arr = JSONArray()
        for (bill in bills) {
            val obj = JSONObject()
                .put("id", bill.id)
                .put("title", bill.title)
                .put("amount", bill.amount)
                .put("type", bill.type)
                .put("category", bill.category)
                .put("accountId", bill.accountId ?: JSONObject.NULL_VALUE)
                .put("dayOfMonth", bill.dayOfMonth)
                .put("enabled", bill.enabled)
                .put("lastPostedMonth", bill.lastPostedMonth)
            arr.put(obj)
        }
        writeRaw(KEY_BILLS_JSON, arr.toString())
    }

    private fun parseDateParts(dateStr: String): Triple<String, Int, String>? {
        val parts = dateStr.trim().split("-")
        if (parts.size != 3) return null
        val year = parts[0].toIntOrNull()?.takeIf { it in 1900..9999 } ?: return null
        val month = parts[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val day = parts[2].toIntOrNull()?.takeIf { it in 1..31 } ?: return null
        val yearMonth = "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}"
        if (day > daysInMonth(yearMonth)) return null
        val normalizedDate = "$yearMonth-${day.toString().padStart(2, '0')}"
        return Triple(yearMonth, day, normalizedDate)
    }

    private fun readRaw(key: String): String? {
        return if (PlatformContextHolder.isInitialized) {
            prefs.getString(key, null)
        } else {
            memoryFallback[key]
        }
    }

    private fun writeRaw(key: String, value: String?) {
        if (PlatformContextHolder.isInitialized) {
            if (value == null) prefs.remove(key) else prefs.putString(key, value)
        } else {
            if (value == null) memoryFallback.remove(key) else memoryFallback[key] = value
        }
    }

    private fun roundCents(value: Double): Double {
        val rounded = round(value * 100.0) / 100.0
        return if (rounded == 0.0) 0.0 else rounded
    }
}
