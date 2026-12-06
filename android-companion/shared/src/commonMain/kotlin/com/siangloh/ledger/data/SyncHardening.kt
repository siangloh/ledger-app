package com.siangloh.ledger.data

import com.siangloh.ledger.core.format.formatMoney
import com.siangloh.ledger.core.json.JSONObject
import com.siangloh.ledger.core.prefs.PlatformContextHolder
import com.siangloh.ledger.core.prefs.PlatformPrefs
import com.siangloh.ledger.data.entities.LocalTransaction

data class SyncState(
    val lastSyncTime: String = "",
    val lastSyncSummary: String = "",
    val lastSyncSuccess: Boolean = false
)

object SyncStateStore {
    private const val PREFS_NAME = "ledger_sync_state_prefs"
    private const val KEY_STATE_JSON = "sync_state_json"

    private val memoryFallback = mutableMapOf<String, String>()
    private val prefs: PlatformPrefs by lazy { PlatformPrefs(PREFS_NAME) }

    fun getState(): SyncState {
        val raw = readRaw(KEY_STATE_JSON)?.trim()
        if (raw.isNullOrEmpty()) return SyncState()
        return try {
            val obj = JSONObject(raw)
            SyncState(
                lastSyncTime = obj.optString("lastSyncTime", "").trim(),
                lastSyncSummary = obj.optString("lastSyncSummary", "").trim(),
                lastSyncSuccess = obj.optBoolean("lastSyncSuccess", false)
            )
        } catch (e: Exception) {
            println("SyncStateStore: failed to parse sync state: ${e.message}")
            SyncState()
        }
    }

    fun recordSync(
        lastSyncTime: String,
        lastSyncSummary: String,
        lastSyncSuccess: Boolean
    ) {
        val obj = JSONObject()
            .put("lastSyncTime", lastSyncTime.trim())
            .put("lastSyncSummary", lastSyncSummary.trim())
            .put("lastSyncSuccess", lastSyncSuccess)
        writeRaw(KEY_STATE_JSON, obj.toString())
    }

    fun clear() {
        writeRaw(KEY_STATE_JSON, null)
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
}

object SyncHardening {

    /**
     * Normalized content fingerprint `(date, type, roundedAmount, category, note)`
     * used to detect duplicate transactions across devices.
     */
    fun fingerprint(tx: LocalTransaction): String {
        val cleanDate = tx.date.trim()
        val cleanType = tx.type.trim().lowercase()
        val safeAmount = if (tx.amount.isFinite()) tx.amount else 0.0
        val roundedAmount = formatMoney(safeAmount, decimals = 2, grouping = false)
        val cleanCategory = SharedLedgerEngine.cleanCategoryName(tx.category).trim().lowercase()
        val cleanNote = tx.note.trim().lowercase()
        return "$cleanDate|$cleanType|$roundedAmount|$cleanCategory|$cleanNote"
    }

    /**
     * Merges [existing] and [incoming] transactions without creating duplicates.
     * Matching records by normalized fingerprint keeps the newer/updated record.
     */
    fun deduplicateTransactions(
        existing: List<LocalTransaction>,
        incoming: List<LocalTransaction>
    ): List<LocalTransaction> {
        val byFingerprint = LinkedHashMap<String, LocalTransaction>(existing.size + incoming.size)

        fun mergeRecord(candidate: LocalTransaction) {
            val key = fingerprint(candidate)
            val current = byFingerprint[key]
            if (current == null) {
                byFingerprint[key] = candidate
            } else if (isNewer(candidate, current)) {
                byFingerprint[key] = candidate
            }
        }

        for (tx in existing) {
            mergeRecord(tx)
        }
        for (tx in incoming) {
            mergeRecord(tx)
        }
        return byFingerprint.values.toList()
    }

    private fun isNewer(candidate: LocalTransaction, current: LocalTransaction): Boolean {
        if (candidate.updatedAt != current.updatedAt) {
            return candidate.updatedAt > current.updatedAt
        }
        if (candidate.createdAt != current.createdAt) {
            return candidate.createdAt > current.createdAt
        }
        return false
    }
}
