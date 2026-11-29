package com.siangloh.ledger.data

import com.siangloh.ledger.core.json.JSONObject
import com.siangloh.ledger.core.prefs.PlatformContextHolder
import com.siangloh.ledger.core.prefs.PlatformPrefs
import kotlin.math.round

enum class BudgetLevel {
    OK,
    WARNING,
    EXCEEDED
}

data class BudgetProgress(
    val spent: Double,
    val limit: Double,
    val ratio: Double,
    val remaining: Double,
    val level: BudgetLevel
)

object BudgetStore {
    private const val PREFS_NAME = "ledger_budget_prefs"
    private const val KEY_BUDGET_JSON = "budget_config_json"
    private const val FIELD_MONTHLY_BUDGET = "monthlyBudget"
    private const val FIELD_CATEGORY_BUDGETS = "categoryBudgets"

    private val memoryFallback = mutableMapOf<String, String>()
    private val prefs: PlatformPrefs by lazy { PlatformPrefs(PREFS_NAME) }

    fun getMonthlyBudget(): Double {
        val root = loadRootJson()
        val raw = root.optDouble(FIELD_MONTHLY_BUDGET, 0.0)
        return if (raw.isFinite() && raw > 0.0) roundCents(raw) else 0.0
    }

    fun setMonthlyBudget(amount: Double) {
        val sanitized = if (amount.isFinite() && amount > 0.0) roundCents(amount) else 0.0
        val root = loadRootJson()
        root.put(FIELD_MONTHLY_BUDGET, sanitized)
        saveRootJson(root)
    }

    fun getCategoryBudgets(): Map<String, Double> {
        val root = loadRootJson()
        val catObj = root.optJSONObject(FIELD_CATEGORY_BUDGETS) ?: return emptyMap()
        val result = LinkedHashMap<String, Double>()
        val keys = catObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = catObj.optDouble(key, 0.0)
            if (key.isNotBlank() && value.isFinite() && value > 0.0) {
                result[key] = roundCents(value)
            }
        }
        return result
    }

    fun setCategoryBudget(category: String, amount: Double) {
        val cleanCategory = category.trim()
        if (cleanCategory.isBlank()) return
        val root = loadRootJson()
        val catObj = root.optJSONObject(FIELD_CATEGORY_BUDGETS) ?: JSONObject()
        if (!amount.isFinite() || amount <= 0.0) {
            catObj.remove(cleanCategory)
        } else {
            catObj.put(cleanCategory, roundCents(amount))
        }
        root.put(FIELD_CATEGORY_BUDGETS, catObj)
        saveRootJson(root)
    }

    fun removeCategoryBudget(category: String) {
        val cleanCategory = category.trim()
        if (cleanCategory.isBlank()) return
        val root = loadRootJson()
        val catObj = root.optJSONObject(FIELD_CATEGORY_BUDGETS) ?: return
        catObj.remove(cleanCategory)
        root.put(FIELD_CATEGORY_BUDGETS, catObj)
        saveRootJson(root)
    }

    fun clear() {
        writeRaw(KEY_BUDGET_JSON, null)
    }

    fun evaluateBudget(spent: Double, limit: Double): BudgetProgress {
        val safeSpent = if (spent.isFinite() && spent > 0.0) roundCents(spent) else 0.0
        val safeLimit = if (limit.isFinite() && limit > 0.0) roundCents(limit) else 0.0
        if (safeLimit <= 0.0) {
            return BudgetProgress(
                spent = safeSpent,
                limit = 0.0,
                ratio = 0.0,
                remaining = 0.0,
                level = BudgetLevel.OK
            )
        }
        val ratio = safeSpent / safeLimit
        val remaining = roundCents(safeLimit - safeSpent)
        val level = when {
            ratio >= 1.0 -> BudgetLevel.EXCEEDED
            ratio >= 0.8 -> BudgetLevel.WARNING
            else -> BudgetLevel.OK
        }
        return BudgetProgress(
            spent = safeSpent,
            limit = safeLimit,
            ratio = ratio,
            remaining = remaining,
            level = level
        )
    }

    private fun loadRootJson(): JSONObject {
        val raw = readRaw(KEY_BUDGET_JSON)?.trim()
        if (raw.isNullOrEmpty()) return JSONObject()
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            println("BudgetStore: failed to parse budget config: ${e.message}")
            JSONObject()
        }
    }

    private fun saveRootJson(root: JSONObject) {
        writeRaw(KEY_BUDGET_JSON, root.toString())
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
