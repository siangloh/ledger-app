package com.siangloh.ledger.sync

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.*
import com.siangloh.ledger.NetworkHelper
import com.siangloh.ledger.R
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.entities.NotificationLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class SyncStatus(
    val lastSyncTimestamp: Long,
    val lastSyncSuccess: Boolean,
    val lastSyncMessage: String
)

object SyncStatusHelper {
    private const val TAG = "SyncStatusHelper"
    private const val PREFS_NAME = "ledger_sync_prefs"
    private const val KEY_LAST_SYNC_TS = "last_sync_timestamp"
    private const val KEY_LAST_SYNC_SUCCESS = "last_sync_success"
    private const val KEY_LAST_SYNC_MESSAGE = "last_sync_message"

    fun getStatus(context: Context): SyncStatus {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return SyncStatus(
            lastSyncTimestamp = sp.getLong(KEY_LAST_SYNC_TS, 0L),
            lastSyncSuccess = sp.getBoolean(KEY_LAST_SYNC_SUCCESS, true),
            lastSyncMessage = sp.getString(KEY_LAST_SYNC_MESSAGE, "") ?: ""
        )
    }

    fun recordStatus(context: Context, success: Boolean, message: String = "") {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_SYNC_TS, System.currentTimeMillis())
                .putBoolean(KEY_LAST_SYNC_SUCCESS, success)
                .putString(KEY_LAST_SYNC_MESSAGE, message)
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist sync status: ${e.message}", e)
        }
    }

    fun formatStatusLabel(context: Context, status: SyncStatus = getStatus(context)): String {
        if (status.lastSyncTimestamp <= 0L) {
            return context.getString(R.string.sync_status_never)
        }
        if (!status.lastSyncSuccess) {
            return context.getString(R.string.sync_status_retry_needed)
        }
        val elapsedMs = (System.currentTimeMillis() - status.lastSyncTimestamp).coerceAtLeast(0L)
        val minutes = elapsedMs / 60_000L
        return when {
            minutes < 1L -> context.getString(R.string.sync_status_synced_just_now)
            minutes < 60L -> context.getString(R.string.sync_status_minutes_ago_fmt, minutes.toInt())
            minutes < 24L * 60L -> context.getString(R.string.sync_status_hours_ago_fmt, (minutes / 60L).toInt())
            else -> {
                val formatted = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                    .format(Date(status.lastSyncTimestamp))
                context.getString(R.string.sync_status_date_fmt, formatted)
            }
        }
    }
}

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "LedgerSyncWorker"
        private const val WORK_NAME = "ledger_background_sync"
        private const val PERIODIC_WORK_NAME = "ledger_periodic_sync"

        val isSyncRunning = AtomicBoolean(false)
        private val notifRetryMap = java.util.concurrent.ConcurrentHashMap<Long, Int>()

        fun enqueuePeriodicSync(context: Context) {
            val wifiOnly = NetworkHelper.isWifiOnlySync(context)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()

            val periodicRequest = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                periodicRequest
            )
        }

        fun enqueueSync(context: Context) {
            val wifiOnly = NetworkHelper.isWifiOnlySync(context)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()

            val syncRequest = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.KEEP,
                syncRequest
            )
        }
    }

    private fun sendSyncCompletedBroadcast() {
        try {
            val intent = Intent("com.siangloh.ledger.SYNC_COMPLETED")
            intent.setPackage(applicationContext.packageName)
            applicationContext.sendBroadcast(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to broadcast SYNC_COMPLETED: ${e.message}", e)
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!NetworkHelper.canSyncNow(applicationContext)) {
            Log.i(TAG, "Cannot sync now (waiting for WiFi or network condition). Retrying later.")
            sendSyncCompletedBroadcast()
            return@withContext Result.retry()
        }

        if (!isSyncRunning.compareAndSet(false, true)) {
            Log.i(TAG, "Sync is already running; skipping overlapping sync invocation.")
            return@withContext Result.success()
        }

        try {
            Log.i(TAG, "Starting background sync...")
            var cloudSyncOk = true
            var statusNote = ""

            try {
                val cloudRes = com.siangloh.ledger.data.TursoCloudClient.syncAllFromTurso(applicationContext)
                cloudRes.onFailure { err ->
                    cloudSyncOk = false
                    statusNote = err.message ?: "cloud_sync_failed"
                    Log.w(TAG, "syncAllFromTurso failed during background sync: ${err.message}", err)
                }
            } catch (e: Exception) {
                cloudSyncOk = false
                statusNote = e.message ?: "cloud_sync_exception"
                Log.w(TAG, "syncAllFromTurso skipped/failed during background sync: ${e.message}", e)
            }

            try {
                com.siangloh.ledger.data.LocalLedgerRepository.checkAndGenerateDueRecurring(applicationContext)
            } catch (e: Exception) {
                Log.w(TAG, "checkAndGenerateDueRecurring failed during background sync: ${e.message}", e)
            }

            try {
                val goalsRes = com.siangloh.ledger.data.AndroidSavingsGoalStore.syncWithServer(applicationContext)
                goalsRes.onFailure { err ->
                    Log.w(TAG, "Savings goals sync failed during background sync: ${err.message}", err)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Savings goals sync skipped/failed during background sync: ${e.message}", e)
            }

            val db = AppDatabase.getInstance(applicationContext)

            // 0. 启动时重置上次异常中断或超时遗留的 syncing 状态通知与卡滞的待同步交易，避免永久卡死
            try {
                val staleSyncing = db.pendingNotificationDao().getAllNotifications()
                    .filter { it.sync_status == "syncing" }
                if (staleSyncing.isNotEmpty()) {
                    Log.w(TAG, "Resetting ${staleSyncing.size} stale syncing notifications back to pending.")
                    staleSyncing.forEach { db.pendingNotificationDao().markAsPending(it.id) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to recover stale syncing notifications: ${e.message}", e)
            }

            try {
                val failedTxCount = db.pendingTransactionDao().getFailedCount()
                if (failedTxCount > 0) {
                    Log.w(TAG, "Recovering $failedTxCount failed pending_transactions back to pending.")
                    db.pendingTransactionDao().resetAllFailedToPending()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to recover stuck pending_transactions: ${e.message}", e)
            }

            // 1. 同步离线记账交易记录（待同步与失败重试）
            var pendingTxFailed = false
            val pendingTxs = db.pendingTransactionDao().getSyncableTransactions()
            if (pendingTxs.isNotEmpty()) {
                Log.i(TAG, "Syncing ${pendingTxs.size} pending/failed transactions...")
                val latch = CountDownLatch(1)
                NetworkHelper.syncPendingTransactionsDetailed(pendingTxs, applicationContext) { success, syncedIds, failedMap ->
                    kotlinx.coroutines.runBlocking {
                        try {
                            if (syncedIds.isNotEmpty()) {
                                db.pendingTransactionDao().markAsSynced(syncedIds)
                                db.pendingTransactionDao().deleteSynced()
                                com.siangloh.ledger.data.NativeLedgerApi.invalidateCache()
                            }
                            if (failedMap.isNotEmpty() || !success) {
                                pendingTxFailed = true
                            }
                            failedMap.forEach { (fid, ferr) ->
                                db.pendingTransactionDao().markAsFailed(fid, ferr)
                            }
                        } catch (e: Exception) {
                            pendingTxFailed = true
                            Log.w(TAG, "Error updating pending transaction sync state: ${e.message}", e)
                        }
                    }
                    latch.countDown()
                }
                val completed = latch.await(30, TimeUnit.SECONDS)
                if (!completed) {
                    pendingTxFailed = true
                    Log.w(TAG, "Syncing ${pendingTxs.size} pending transactions timed out after 30s.")
                }
            }

            // 2. 同步离线缓存的未发通知
            val pendingNotifs = db.pendingNotificationDao().getPendingNotifications()
            if (pendingNotifs.isNotEmpty()) {
                Log.i(TAG, "Retrying ${pendingNotifs.size} pending notifications...")
                for (notif in pendingNotifs) {
                    db.pendingNotificationDao().markAsSyncing(notif.id)
                    val latch = CountDownLatch(1)
                    NetworkHelper.postNotificationAsync(
                        notif.rawText,
                        applicationContext,
                        packageName = notif.packageName,
                        notificationEventId = notif.eventId.ifBlank {
                            val device = android.provider.Settings.Secure.getString(
                                applicationContext.contentResolver,
                                android.provider.Settings.Secure.ANDROID_ID
                            )
                            java.util.UUID.nameUUIDFromBytes(
                                (device + ":" + notif.id + ":" + notif.timestamp + ":" + notif.rawText)
                                    .toByteArray(Charsets.UTF_8)
                            ).toString()
                        }
                    ) { success, _, verdict ->
                        kotlinx.coroutines.runBlocking {
                            try {
                                if (success || verdict == "rejected_promo" || verdict == "duplicate_ignored" || verdict == "on_hold" || verdict == "ignored_internal_transfer") {
                                    db.pendingNotificationDao().delete(notif.id)
                                    notifRetryMap.remove(notif.id)
                                    val finalOutcome = when (verdict) {
                                        "rejected_promo" -> "synced_rejected_promo"
                                        "duplicate_ignored" -> "synced_duplicate_ignored"
                                        "on_hold" -> "synced_on_hold"
                                        "ignored_internal_transfer" -> "synced_internal_transfer"
                                        else -> "synced_success"
                                    }
                                    val updatedRows = db.notificationLogDao().updateQueuedLog(
                                        rawText = notif.rawText,
                                        verdict = verdict,
                                        outcome = finalOutcome
                                    )
                                    if (updatedRows <= 0) {
                                        db.notificationLogDao().insert(
                                            NotificationLog(
                                                sourcePackage = notif.packageName,
                                                rawText = notif.rawText,
                                                matchedPhase1 = true,
                                                sentToBackend = true,
                                                backendVerdict = verdict,
                                                outcome = finalOutcome
                                            )
                                        )
                                    }
                                } else {
                                    val retries = notifRetryMap.getOrDefault(notif.id, 0) + 1
                                    notifRetryMap[notif.id] = retries
                                    if (retries >= 3) {
                                        Log.w(TAG, "Notification ${notif.id} failed $retries times, removing from pending queue.")
                                        db.pendingNotificationDao().delete(notif.id)
                                        notifRetryMap.remove(notif.id)
                                    } else {
                                        db.pendingNotificationDao().markAsPending(notif.id)
                                    }
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Error handling pending notification ${notif.id}: ${e.message}", e)
                                db.pendingNotificationDao().markAsPending(notif.id)
                            }
                            Unit
                        }
                        latch.countDown()
                    }
                    val completed = latch.await(35, TimeUnit.SECONDS)
                    if (!completed) {
                        Log.w(TAG, "Syncing pending notification ${notif.id} timed out after 35s; resetting to pending.")
                        db.pendingNotificationDao().markAsPending(notif.id)
                    }
                }
            }

            // 3. 拉取并刷新分类列表（省电优化：若本地已有分类缓存，且距上次刷新不足 24 小时，跳过网络请求）
            val sp = applicationContext.getSharedPreferences("ledger_sync_prefs", Context.MODE_PRIVATE)
            val lastCatFetch = sp.getLong("last_cat_fetch_time", 0L)
            val nowTime = System.currentTimeMillis()
            val existingCats = db.cachedCategoryDao().getAllCategories()
            if (existingCats.isEmpty() || (nowTime - lastCatFetch > 24 * 60 * 60 * 1000L)) {
                val catLatch = CountDownLatch(1)
                NetworkHelper.fetchCategories { success, categories ->
                    if (success && categories.isNotEmpty()) {
                        kotlinx.coroutines.runBlocking {
                            try {
                                db.cachedCategoryDao().clearAll()
                                db.cachedCategoryDao().insertAll(categories)
                                sp.edit().putLong("last_cat_fetch_time", nowTime).apply()
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to cache fetched categories: ${e.message}", e)
                            }
                        }
                    }
                    catLatch.countDown()
                }
                val catDone = catLatch.await(10, TimeUnit.SECONDS)
                if (!catDone) {
                    Log.w(TAG, "Fetching categories timed out after 10s.")
                }
            }

            val overallSuccess = cloudSyncOk && !pendingTxFailed
            SyncStatusHelper.recordStatus(
                context = applicationContext,
                success = overallSuccess,
                message = if (overallSuccess) "ok" else statusNote.ifBlank { "retry" }
            )

            Log.i(TAG, "Background sync finished (overallSuccess=$overallSuccess).")
            if (overallSuccess) Result.success() else Result.retry()
        } catch (e: Exception) {
            Log.w(TAG, "Background sync failed: ${e.message}", e)
            SyncStatusHelper.recordStatus(
                context = applicationContext,
                success = false,
                message = e.message ?: "error"
            )
            Result.retry()
        } finally {
            isSyncRunning.set(false)
            sendSyncCompletedBroadcast()
        }
    }
}
