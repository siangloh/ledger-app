package com.siangloh.ledger.sync

import android.content.Context
import android.util.Log
import androidx.work.*
import com.siangloh.ledger.NetworkHelper
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.entities.NotificationLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "LedgerSyncWorker"
        private const val WORK_NAME = "ledger_background_sync"
        private const val PERIODIC_WORK_NAME = "ledger_periodic_sync"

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

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!NetworkHelper.canSyncNow(applicationContext)) {
            Log.i(TAG, "Cannot sync now (waiting for WiFi or network condition). Retrying later.")
            return@withContext Result.retry()
        }

        Log.i(TAG, "Starting background sync...")
        try {
            com.siangloh.ledger.data.TursoCloudClient.syncAllFromTurso(applicationContext)
        } catch (e: Exception) {
            Log.w(TAG, "syncAllFromTurso skipped/failed during background sync: ${e.message}")
        }
        try {
            com.siangloh.ledger.data.LocalLedgerRepository.checkAndGenerateDueRecurring(applicationContext)
        } catch (e: Exception) {
            Log.w(TAG, "checkAndGenerateDueRecurring failed during background sync: ${e.message}")
        }
        val db = AppDatabase.getInstance(applicationContext)

        try {
            // 0. 启动时重置上次异常中断或超时遗留的 syncing 状态通知，避免永久卡死
            val staleSyncing = db.pendingNotificationDao().getAllNotifications()
                .filter { it.sync_status == "syncing" }
            if (staleSyncing.isNotEmpty()) {
                Log.w(TAG, "Resetting ${staleSyncing.size} stale syncing notifications back to pending.")
                staleSyncing.forEach { db.pendingNotificationDao().markAsPending(it.id) }
            }

            // 1. 同步离线记账交易记录（待同步与失败重试）
            val pendingTxs = db.pendingTransactionDao().getSyncableTransactions()
            if (pendingTxs.isNotEmpty()) {
                Log.i(TAG, "Syncing ${pendingTxs.size} pending/failed transactions...")
                val latch = CountDownLatch(1)
                NetworkHelper.syncPendingTransactionsDetailed(pendingTxs, applicationContext) { success, syncedIds, failedMap ->
                    kotlinx.coroutines.runBlocking {
                        if (syncedIds.isNotEmpty()) {
                            db.pendingTransactionDao().markAsSynced(syncedIds)
                            db.pendingTransactionDao().deleteSynced()
                            com.siangloh.ledger.data.NativeLedgerApi.invalidateCache()
                            try {
                                val intent = android.content.Intent("com.siangloh.ledger.SYNC_COMPLETED")
                                intent.setPackage(applicationContext.packageName)
                                applicationContext.sendBroadcast(intent)
                            } catch (e: Exception) {
                                Log.d(TAG, "Failed to broadcast SYNC_COMPLETED: ${e.message}")
                            }
                        }
                        failedMap.forEach { (fid, ferr) ->
                            db.pendingTransactionDao().markAsFailed(fid, ferr)
                        }
                    }
                    latch.countDown()
                }
                latch.await(30, TimeUnit.SECONDS)
            }

            // 2. 同步离线缓存的未发通知
            val pendingNotifs = db.pendingNotificationDao().getPendingNotifications()
            if (pendingNotifs.isNotEmpty()) {
                Log.i(TAG, "Retrying ${pendingNotifs.size} pending notifications...")
                for (notif in pendingNotifs) {
                    db.pendingNotificationDao().markAsSyncing(notif.id)
                    val latch = CountDownLatch(1)
                    NetworkHelper.postNotificationAsync(notif.rawText, applicationContext, packageName = notif.packageName,
                        notificationEventId = notif.eventId.ifBlank {
                            val device = android.provider.Settings.Secure.getString(applicationContext.contentResolver, android.provider.Settings.Secure.ANDROID_ID)
                            java.util.UUID.nameUUIDFromBytes((device + ":" + notif.id + ":" + notif.timestamp + ":" + notif.rawText).toByteArray(Charsets.UTF_8)).toString()
                        }) { success, msg, verdict ->
                        kotlinx.coroutines.runBlocking {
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
                            db.cachedCategoryDao().clearAll()
                            db.cachedCategoryDao().insertAll(categories)
                            sp.edit().putLong("last_cat_fetch_time", nowTime).apply()
                        }
                    }
                    catLatch.countDown()
                }
                catLatch.await(10, TimeUnit.SECONDS)
            }

            Log.i(TAG, "Background sync completed successfully.")
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Background sync failed: ${e.message}", e)
            Result.retry()
        }
    }
}
