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
            parseGoalsArray(JSONArray(raw), requireId = true)
        } catch (e: Exception) {
            println("SavingsGoalStore: failed to parse savings goals: ${e.message}")
            emptyList()
        }
    }

    fun upsert(goal: SavingsGoal) {
        val cleanName = goal.name.replace(',', ' ').replace(Regex("\\s+"), " ").trim()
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

    /**
     * Idempotently merges remote savings goals into local storage by matching `id` or
     * trimmed case-insensitive `name`, persisting and returning the merged list.
     */
    fun mergeRemoteGoals(remote: List<SavingsGoal>): List<SavingsGoal> {
        val merged = getAll().toMutableList()
        for (incoming in remote) {
            val cleanName = incoming.name.replace(',', ' ').replace(Regex("\\s+"), " ").trim()
            if (cleanName.isBlank()) continue
            val cleanId = incoming.id.trim()
            val safeTarget = if (incoming.targetAmount.isFinite() && incoming.targetAmount > 0.0) {
                roundCents(incoming.targetAmount)
            } else {
                0.0
            }
            val safeCurrent = if (incoming.currentAmount.isFinite() && incoming.currentAmount > 0.0) {
                roundCents(incoming.currentAmount)
            } else {
                0.0
            }
            val cleanEmoji = incoming.emoji.trim().ifBlank { "🎯" }
            val cleanDeadline = incoming.deadline.trim()
            val cleanCreatedAt = incoming.createdAt.trim()
            val normalizedNameKey = cleanName.lowercase()

            val matchIndex = merged.indexOfFirst { existing ->
                (cleanId.isNotBlank() && existing.id == cleanId) ||
                    existing.name.trim().lowercase() == normalizedNameKey
            }

            if (matchIndex >= 0) {
                val existing = merged[matchIndex]
                merged[matchIndex] = existing.copy(
                    targetAmount = maxOf(existing.targetAmount, safeTarget),
                    currentAmount = maxOf(existing.currentAmount, safeCurrent),
                    emoji = if (existing.emoji.isBlank() || existing.emoji == "🎯") cleanEmoji else existing.emoji,
                    deadline = existing.deadline.ifBlank { cleanDeadline },
                    createdAt = when {
                        existing.createdAt.isBlank() -> cleanCreatedAt.ifBlank { todayDateString() }
                        cleanCreatedAt.isBlank() -> existing.createdAt
                        else -> minOf(existing.createdAt, cleanCreatedAt)
                    }
                )
            } else {
                val resolvedId = cleanId.ifBlank {
                    "goal_${Clock.System.now().toEpochMilliseconds()}_${merged.size + 1}"
                }
                merged.add(
                    SavingsGoal(
                        id = resolvedId,
                        name = cleanName,
                        targetAmount = safeTarget,
                        currentAmount = safeCurrent,
                        emoji = cleanEmoji,
                        deadline = cleanDeadline,
                        createdAt = cleanCreatedAt.ifBlank { todayDateString() }
                    )
                )
            }
        }
        saveAll(merged)
        return merged
    }

    fun exportSyncJson(goals: List<SavingsGoal> = getAll()): String {
        val root = JSONObject()
            .put("schema_version", 1)
            .put("savings_goals", toJsonArray(goals))
        return root.toString()
    }

    fun parseRemoteGoalsJson(json: String): List<SavingsGoal> {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) return emptyList()
        return try {
            if (trimmed.startsWith("[")) {
                parseGoalsArray(JSONArray(trimmed), requireId = false)
            } else {
                val root = JSONObject(trimmed)
                val arr = root.optJSONArray("savings_goals") ?: root.optJSONArray("goals")
                    ?: return emptyList()
                parseGoalsArray(arr, requireId = false)
            }
        } catch (e: Exception) {
            println("SavingsGoalStore: failed to parse remote savings goals JSON: ${e.message}")
            emptyList()
        }
    }

    internal fun toJsonArray(goals: List<SavingsGoal>): JSONArray {
        val arr = JSONArray()
        for (goal in goals) {
            val obj = JSONObject()
                .put("id", goal.id)
                .put("name", goal.name)
                .put("targetAmount", if (goal.targetAmount.isFinite() && goal.targetAmount > 0.0) roundCents(goal.targetAmount) else 0.0)
                .put("currentAmount", if (goal.currentAmount.isFinite() && goal.currentAmount > 0.0) roundCents(goal.currentAmount) else 0.0)
                .put("emoji", goal.emoji.trim().ifBlank { "🎯" })
                .put("deadline", goal.deadline.trim())
                .put("createdAt", goal.createdAt.trim())
            arr.put(obj)
        }
        return arr
    }

    internal fun parseGoalsArray(arr: JSONArray, requireId: Boolean = false): List<SavingsGoal> {
        val result = ArrayList<SavingsGoal>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val name = obj.optString("name", "").trim()
            if (name.isBlank() || (requireId && id.isBlank())) continue
            val rawTarget = if (obj.has("targetAmount")) {
                obj.optDouble("targetAmount", 0.0)
            } else {
                obj.optDouble("target_amount", 0.0)
            }
            val rawCurrent = if (obj.has("currentAmount")) {
                obj.optDouble("currentAmount", 0.0)
            } else {
                obj.optDouble("current_amount", 0.0)
            }
            val safeTarget = if (rawTarget.isFinite() && rawTarget > 0.0) roundCents(rawTarget) else 0.0
            val safeCurrent = if (rawCurrent.isFinite() && rawCurrent > 0.0) roundCents(rawCurrent) else 0.0
            val createdAt = obj.optString("createdAt", "").trim().ifBlank {
                obj.optString("created_at", "").trim()
            }
            result.add(
                SavingsGoal(
                    id = id,
                    name = name,
                    targetAmount = safeTarget,
                    currentAmount = safeCurrent,
                    emoji = obj.optString("emoji", "🎯").trim().ifBlank { "🎯" },
                    deadline = obj.optString("deadline", "").trim(),
                    createdAt = createdAt
                )
            )
        }
        return result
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
        writeRaw(KEY_GOALS_JSON, toJsonArray(goals).toString())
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
