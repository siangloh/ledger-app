package com.siangloh.ledger.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToLong

data class AndroidSavingsGoal(
    val id: String,
    val name: String,
    val targetAmount: Double,
    val currentAmount: Double,
    val emoji: String = "🎯",
    val deadline: String = ""
) {
    val progress: Float
        get() = if (targetAmount <= 0.0) 0f else (currentAmount / targetAmount).toFloat().coerceIn(0f, 1f)

    val remainingAmount: Double
        get() = max(0.0, targetAmount - currentAmount)

    val isCompleted: Boolean
        get() = targetAmount > 0.0 && currentAmount >= targetAmount
}

object AndroidSavingsGoalStore {
    private const val TAG = "AndroidSavingsGoalStore"
    private const val PREFS_NAME = "ledger_savings_goals_prefs"
    private const val KEY_GOALS_JSON = "goals_json"

    private fun roundCurrency(value: Double): Double {
        return (value * 100.0).roundToLong() / 100.0
    }

    fun getGoals(context: Context): List<AndroidSavingsGoal> {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_GOALS_JSON, "[]") ?: "[]"
        val result = mutableListOf<AndroidSavingsGoal>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString() }
                val name = obj.optString("name", "").trim()
                if (name.isEmpty()) continue
                val target = max(0.0, obj.optDouble("target_amount", 0.0))
                val current = max(0.0, obj.optDouble("current_amount", 0.0))
                val emoji = obj.optString("emoji", "🎯").ifBlank { "🎯" }
                val deadline = obj.optString("deadline", "").trim()
                result.add(
                    AndroidSavingsGoal(
                        id = id,
                        name = name,
                        targetAmount = roundCurrency(target),
                        currentAmount = roundCurrency(current),
                        emoji = emoji,
                        deadline = deadline
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse savings goals JSON: ${e.message}", e)
        }
        return result
    }

    fun saveGoals(context: Context, goals: List<AndroidSavingsGoal>) {
        try {
            val arr = JSONArray()
            for (goal in goals) {
                arr.put(
                    JSONObject().apply {
                        put("id", goal.id)
                        put("name", goal.name.trim())
                        put("target_amount", roundCurrency(max(0.0, goal.targetAmount)))
                        put("current_amount", roundCurrency(max(0.0, goal.currentAmount)))
                        put("emoji", goal.emoji.ifBlank { "🎯" })
                        put("deadline", goal.deadline.trim())
                    }
                )
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_GOALS_JSON, arr.toString())
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save savings goals JSON: ${e.message}", e)
        }
    }

    fun addGoal(
        context: Context,
        name: String,
        targetAmount: Double,
        currentAmount: Double = 0.0,
        emoji: String = "🎯",
        deadline: String = ""
    ): AndroidSavingsGoal {
        val goal = AndroidSavingsGoal(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            targetAmount = roundCurrency(max(0.0, targetAmount)),
            currentAmount = roundCurrency(max(0.0, currentAmount)),
            emoji = emoji.ifBlank { "🎯" },
            deadline = deadline.trim()
        )
        val updated = getGoals(context).toMutableList().apply { add(0, goal) }
        saveGoals(context, updated)
        return goal
    }

    fun updateGoal(context: Context, goal: AndroidSavingsGoal): List<AndroidSavingsGoal> {
        val normalized = goal.copy(
            name = goal.name.trim(),
            targetAmount = roundCurrency(max(0.0, goal.targetAmount)),
            currentAmount = roundCurrency(max(0.0, goal.currentAmount)),
            emoji = goal.emoji.ifBlank { "🎯" },
            deadline = goal.deadline.trim()
        )
        val updated = getGoals(context).map { existing ->
            if (existing.id == normalized.id) normalized else existing
        }
        saveGoals(context, updated)
        return updated
    }

    fun deleteGoal(context: Context, id: String): List<AndroidSavingsGoal> {
        val updated = getGoals(context).filterNot { it.id == id }
        saveGoals(context, updated)
        return updated
    }

    fun adjustAmount(context: Context, id: String, delta: Double): AndroidSavingsGoal? {
        val currentList = getGoals(context)
        var modifiedGoal: AndroidSavingsGoal? = null
        val updated = currentList.map { goal ->
            if (goal.id == id) {
                val nextAmount = roundCurrency(max(0.0, goal.currentAmount + delta))
                val nextGoal = goal.copy(currentAmount = nextAmount)
                modifiedGoal = nextGoal
                nextGoal
            } else {
                goal
            }
        }
        if (modifiedGoal != null) {
            saveGoals(context, updated)
        }
        return modifiedGoal
    }
}
