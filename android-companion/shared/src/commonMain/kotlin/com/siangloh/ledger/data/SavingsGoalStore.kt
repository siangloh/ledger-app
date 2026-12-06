package com.siangloh.ledger.data

import com.siangloh.ledger.core.format.todayDateString
import com.siangloh.ledger.core.json.JSONArray
import com.siangloh.ledger.core.json.JSONObject
import com.siangloh.ledger.core.prefs.PlatformContextHolder
import com.siangloh.ledger.core.prefs.PlatformPrefs
import kotlinx.datetime.Clock
import kotlin.math.round

data class SavingsGoal(
    val id: String,
    val name: String,
    val targetAmount: Double,
    val currentAmount: Double,
    val emoji: String = "🎯",
    val deadline: String = "",
    val createdAt: String = ""
)

data class SavingsGoalProgress(
    val ratio: Double,
    val remaining: Double,
    val isCompleted: Boolean
)

object SavingsGoalStore {
    private const val PREFS_NAME = "ledger_savings_goals_prefs"
    private const val KEY_GOALS_JSON = "savings_goals_json"

    private val memoryFallback = mutableMapOf<String, String>()
    private val prefs: PlatformPrefs by lazy { PlatformPrefs(PREFS_NAME) }

    fun getAll(): List<SavingsGoal> {
        val raw = readRaw(KEY_GOALS_JSON)?.trim()
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = ArrayList<SavingsGoal>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val name = obj.optString("name", "").trim()
                if (id.isBlank() || name.isBlank()) continue
                val rawTarget = obj.optDouble("targetAmount", 0.0)
                val rawCurrent = obj.optDouble("currentAmount", 0.0)
                val safeTarget = if (rawTarget.isFinite() && rawTarget > 0.0) roundCents(rawTarget) else 0.0
                val safeCurrent = if (rawCurrent.isFinite() && rawCurrent > 0.0) roundCents(rawCurrent) else 0.0
                result.add(
                    SavingsGoal(
                        id = id,
                        name = name,
                        targetAmount = safeTarget,
                        currentAmount = safeCurrent,
                        emoji = obj.optString("emoji", "🎯").trim().ifBlank { "🎯" },
                        deadline = obj.optString("deadline", "").trim(),
                        createdAt = obj.optString("createdAt", "").trim()
                    )
                )
            }
            result
        } catch (e: Exception) {
            println("SavingsGoalStore: failed to parse savings goals: ${e.message}")
            emptyList()
        }
    }

    fun upsert(goal: SavingsGoal) {
        val cleanName = goal.name.trim()
        if (cleanName.isBlank()) return
        val current = getAll().toMutableList()
        val normalizedId = goal.id.trim().ifBlank {
            "goal_${Clock.System.now().toEpochMilliseconds()}_${current.size + 1}"
        }
        val safeTarget = if (goal.targetAmount.isFinite() && goal.targetAmount > 0.0) {
            roundCents(goal.targetAmount)
        } else {
            0.0
        }
        val safeCurrent = if (goal.currentAmount.isFinite() && goal.currentAmount > 0.0) {
            roundCents(goal.currentAmount)
        } else {
            0.0
        }
        val normalized = goal.copy(
            id = normalizedId,
            name = cleanName,
            targetAmount = safeTarget,
            currentAmount = safeCurrent,
            emoji = goal.emoji.trim().ifBlank { "🎯" },
            deadline = goal.deadline.trim(),
            createdAt = goal.createdAt.trim().ifBlank { todayDateString() }
        )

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

    fun adjustAmount(id: String, delta: Double): SavingsGoal? {
        val trimmedId = id.trim()
        if (trimmedId.isBlank() || !delta.isFinite()) return null
        val current = getAll().toMutableList()
        val idx = current.indexOfFirst { it.id == trimmedId }
        if (idx < 0) return null
        val target = current[idx]
        val updatedAmount = roundCents((target.currentAmount + delta).coerceAtLeast(0.0))
        val updatedGoal = target.copy(currentAmount = updatedAmount)
        current[idx] = updatedGoal
        saveAll(current)
        return updatedGoal
    }

    fun clear() {
        writeRaw(KEY_GOALS_JSON, null)
    }

    fun progress(goal: SavingsGoal): SavingsGoalProgress {
        val safeTarget = if (goal.targetAmount.isFinite() && goal.targetAmount > 0.0) {
            roundCents(goal.targetAmount)
        } else {
            0.0
        }
        val safeCurrent = if (goal.currentAmount.isFinite() && goal.currentAmount > 0.0) {
            roundCents(goal.currentAmount)
        } else {
            0.0
        }
        if (safeTarget <= 0.0) {
            return SavingsGoalProgress(
                ratio = if (safeCurrent > 0.0) 1.0 else 0.0,
                remaining = 0.0,
                isCompleted = safeCurrent > 0.0
            )
        }
        val ratio = safeCurrent / safeTarget
        val remaining = roundCents((safeTarget - safeCurrent).coerceAtLeast(0.0))
        return SavingsGoalProgress(
            ratio = ratio,
            remaining = remaining,
            isCompleted = safeCurrent >= safeTarget
        )
    }

    private fun saveAll(goals: List<SavingsGoal>) {
        val arr = JSONArray()
        for (goal in goals) {
            val obj = JSONObject()
                .put("id", goal.id)
                .put("name", goal.name)
                .put("targetAmount", goal.targetAmount)
                .put("currentAmount", goal.currentAmount)
                .put("emoji", goal.emoji)
                .put("deadline", goal.deadline)
                .put("createdAt", goal.createdAt)
            arr.put(obj)
        }
        writeRaw(KEY_GOALS_JSON, arr.toString())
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
