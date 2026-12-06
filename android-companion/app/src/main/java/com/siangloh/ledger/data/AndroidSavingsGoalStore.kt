package com.siangloh.ledger.data

import android.content.Context
import android.util.Log
import com.siangloh.ledger.NetworkHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToLong

data class AndroidSavingsGoal(
    val id: String,
    val name: String,
    val targetAmount: Double,
    val currentAmount: Double,
    val emoji: String = "🎯",
    val deadline: String = "",
    val updatedAt: String = ""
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
        if (!value.isFinite()) return 0.0
        return (value * 100.0).roundToLong() / 100.0
    }

    private fun nowIsoUtc(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    private fun normalizeName(name: String): String {
        return name.trim().lowercase(Locale.ROOT)
    }

    private fun normalizeGoal(goal: AndroidSavingsGoal): AndroidSavingsGoal {
        return goal.copy(
            id = goal.id.trim().ifBlank { UUID.randomUUID().toString() },
            name = goal.name.trim(),
            targetAmount = roundCurrency(max(0.0, if (goal.targetAmount.isFinite()) goal.targetAmount else 0.0)),
            currentAmount = roundCurrency(max(0.0, if (goal.currentAmount.isFinite()) goal.currentAmount else 0.0)),
            emoji = goal.emoji.trim().ifBlank { "🎯" },
            deadline = goal.deadline.trim(),
            updatedAt = goal.updatedAt.trim()
        )
    }

    private fun parseGoalJson(obj: JSONObject): AndroidSavingsGoal? {
        val rawId = obj.opt("id")?.toString()?.trim().orEmpty()
        val id = rawId.ifBlank { UUID.randomUUID().toString() }
        val name = obj.optString("name", "").trim()
        if (name.isEmpty()) return null
        val rawTarget = obj.optDouble("target_amount", 0.0)
        val rawCurrent = obj.optDouble("current_amount", 0.0)
        val target = max(0.0, if (rawTarget.isFinite()) rawTarget else 0.0)
        val current = max(0.0, if (rawCurrent.isFinite()) rawCurrent else 0.0)
        val emoji = obj.optString("emoji", "🎯").trim().ifBlank { "🎯" }
        val deadline = obj.optString("deadline", "").trim()
        val updatedAt = obj.optString("updated_at", "").trim()
        return AndroidSavingsGoal(
            id = id,
            name = name,
            targetAmount = roundCurrency(target),
            currentAmount = roundCurrency(current),
            emoji = emoji,
            deadline = deadline,
            updatedAt = updatedAt
        )
    }

    fun getGoals(context: Context): List<AndroidSavingsGoal> {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_GOALS_JSON, "[]") ?: "[]"
        val result = mutableListOf<AndroidSavingsGoal>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseGoalJson(obj)?.let { result.add(it) }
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
                val normalized = normalizeGoal(goal)
                arr.put(
                    JSONObject().apply {
                        put("id", normalized.id)
                        put("name", normalized.name)
                        put("target_amount", normalized.targetAmount)
                        put("current_amount", normalized.currentAmount)
                        put("emoji", normalized.emoji)
                        put("deadline", normalized.deadline)
                        if (normalized.updatedAt.isNotEmpty()) {
                            put("updated_at", normalized.updatedAt)
                        }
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
        val goal = normalizeGoal(
            AndroidSavingsGoal(
                id = UUID.randomUUID().toString(),
                name = name,
                targetAmount = targetAmount,
                currentAmount = currentAmount,
                emoji = emoji,
                deadline = deadline,
                updatedAt = nowIsoUtc()
            )
        )
        val updated = getGoals(context).toMutableList().apply { add(0, goal) }
        saveGoals(context, updated)
        return goal
    }

    fun updateGoal(context: Context, goal: AndroidSavingsGoal): List<AndroidSavingsGoal> {
        val normalized = normalizeGoal(goal.copy(updatedAt = nowIsoUtc()))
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
        val now = nowIsoUtc()
        val updated = currentList.map { goal ->
            if (goal.id == id) {
                val nextAmount = roundCurrency(max(0.0, goal.currentAmount + delta))
                val nextGoal = goal.copy(currentAmount = nextAmount, updatedAt = now)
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

    /**
     * Idempotently merges [remoteGoals] with locally persisted savings goals by `id`
     * or normalized `name`, preserving newer/updated entries without duplicating goals.
     */
    fun mergeRemoteGoals(
        context: Context,
        remoteGoals: List<AndroidSavingsGoal>
    ): List<AndroidSavingsGoal> {
        val localGoals = getGoals(context)
        val merged = mutableListOf<AndroidSavingsGoal>()
        val indexById = HashMap<String, Int>()
        val indexByName = HashMap<String, Int>()

        fun putEntry(goal: AndroidSavingsGoal) {
            val idx = merged.size
            merged.add(goal)
            indexById[goal.id] = idx
            val norm = normalizeName(goal.name)
            if (norm.isNotEmpty()) {
                indexByName[norm] = idx
            }
        }

        fun replaceEntry(idx: Int, next: AndroidSavingsGoal) {
            val prev = merged[idx]
            if (prev.id != next.id) {
                indexById.remove(prev.id)
            }
            val prevNorm = normalizeName(prev.name)
            val nextNorm = normalizeName(next.name)
            if (prevNorm != nextNorm) {
                indexByName.remove(prevNorm)
            }
            merged[idx] = next
            indexById[next.id] = idx
            if (nextNorm.isNotEmpty()) {
                indexByName[nextNorm] = idx
            }
        }

        // Seed with deduplicated local goals
        for (rawLocal in localGoals) {
            val local = normalizeGoal(rawLocal)
            if (local.name.isEmpty()) continue
            val existingIdx = indexById[local.id] ?: indexByName[normalizeName(local.name)]
            if (existingIdx == null) {
                putEntry(local)
            } else {
                val existing = merged[existingIdx]
                if (local.updatedAt.isNotEmpty() && local.updatedAt > existing.updatedAt) {
                    replaceEntry(existingIdx, local)
                }
            }
        }

        // Merge incoming remote goals
        for (rawRemote in remoteGoals) {
            val remote = normalizeGoal(rawRemote)
            if (remote.name.isEmpty()) continue
            val normName = normalizeName(remote.name)
            val existingIdx = indexById[remote.id] ?: indexByName[normName]
            if (existingIdx == null) {
                putEntry(remote)
            } else {
                val existing = merged[existingIdx]
                val localIsNewer = existing.updatedAt.isNotEmpty() &&
                    remote.updatedAt.isNotEmpty() &&
                    existing.updatedAt > remote.updatedAt

                val resolved = if (localIsNewer) {
                    // Preserve newer local values while adopting authoritative server ID if local used a UUID
                    val preferredId = if (remote.id.toLongOrNull() != null && existing.id.toLongOrNull() == null) {
                        remote.id
                    } else {
                        existing.id
                    }
                    existing.copy(id = preferredId)
                } else {
                    remote
                }
                replaceEntry(existingIdx, resolved)
            }
        }

        saveGoals(context, merged)
        return merged
    }

    /**
     * Synchronizes local savings goals with `/api/savings-goals/sync` using the
     * configured server URL and API key. Gracefully skips when offline or unconfigured.
     */
    fun syncWithServer(context: Context): Result<List<AndroidSavingsGoal>> {
        val baseUrl = NetworkHelper.getServerUrl(context).trim().trimEnd('/')
        if (baseUrl.isEmpty()) {
            Log.d(TAG, "Skipping savings goals sync: server URL is not configured.")
            return Result.success(getGoals(context))
        }
        if (!NetworkHelper.canSyncNow(context)) {
            Log.d(TAG, "Skipping savings goals sync: offline or restricted by network policy.")
            return Result.success(getGoals(context))
        }

        var conn: HttpURLConnection? = null
        return try {
            val username = NetworkHelper.getUsername(context)
            val encodedUser = if (username.isNotEmpty()) {
                try {
                    URLEncoder.encode(username, "UTF-8")
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to encode username for savings goals sync: ${e.message}")
                    ""
                }
            } else {
                ""
            }
            val fullUrl = if (encodedUser.isNotEmpty()) {
                "$baseUrl/api/savings-goals/sync?username=$encodedUser"
            } else {
                "$baseUrl/api/savings-goals/sync"
            }

            val localGoals = getGoals(context)
            val payloadGoals = JSONArray()
            for (goal in localGoals) {
                val normalized = normalizeGoal(goal)
                if (normalized.name.isEmpty() || normalized.targetAmount <= 0.0) continue
                payloadGoals.put(
                    JSONObject().apply {
                        val numericId = normalized.id.toLongOrNull()
                        if (numericId != null) {
                            put("id", numericId)
                        }
                        put("name", normalized.name)
                        put("target_amount", normalized.targetAmount)
                        put("current_amount", normalized.currentAmount)
                        put("emoji", normalized.emoji)
                        put("deadline", normalized.deadline)
                        if (normalized.updatedAt.isNotEmpty()) {
                            put("updated_at", normalized.updatedAt)
                        }
                    }
                )
            }
            val bodyJson = JSONObject().put("goals", payloadGoals).toString()

            val url = URL(fullUrl)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("User-Agent", "LedgerAppCompanion/1.0 (Android; Dalvik)")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                val apiKey = NetworkHelper.getApiKey(context)
                if (apiKey.isNotEmpty()) {
                    setRequestProperty("X-API-KEY", apiKey)
                }
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(bodyJson)
                writer.flush()
            }

            val statusCode = conn.responseCode
            val responseText = try {
                val stream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
                stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read savings goals sync response body: ${e.message}")
                ""
            }

            if (statusCode !in 200..299) {
                Log.w(TAG, "Savings goals sync failed with HTTP $statusCode: $responseText")
                return Result.failure(IllegalStateException("HTTP $statusCode"))
            }

            val respObj = JSONObject(responseText)
            if (!respObj.optBoolean("ok", false)) {
                val msg = respObj.optString("message", "sync_failed")
                Log.w(TAG, "Savings goals sync returned ok=false: $msg")
                return Result.failure(IllegalStateException(msg))
            }

            val remoteList = mutableListOf<AndroidSavingsGoal>()
            val goalsArr = respObj.optJSONArray("goals")
            if (goalsArr != null) {
                for (i in 0 until goalsArr.length()) {
                    val obj = goalsArr.optJSONObject(i) ?: continue
                    parseGoalJson(obj)?.let { remoteList.add(it) }
                }
            }

            val merged = mergeRemoteGoals(context, remoteList)
            Log.d(TAG, "Savings goals synced successfully (${merged.size} goals).")
            Result.success(merged)
        } catch (e: Exception) {
            Log.w(TAG, "Savings goals cloud sync failed: ${e.message}", e)
            Result.failure(e)
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
                Log.d(TAG, "Error disconnecting savings goals sync connection: ${e.message}")
            }
        }
    }
}
