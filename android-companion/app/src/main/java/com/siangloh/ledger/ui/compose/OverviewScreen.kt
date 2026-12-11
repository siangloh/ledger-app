package com.siangloh.ledger.ui.compose

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.R
import com.siangloh.ledger.NetworkHelper
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.LocalLedgerRepository
import com.siangloh.ledger.data.NativeLedgerApi
import com.siangloh.ledger.ui.compose.components.OverviewSkeletonScreen
import com.siangloh.ledger.ui.compose.components.SpendingHeroCardSkeleton
import com.siangloh.ledger.ui.compose.components.SpendingTrendSkeleton
import com.siangloh.ledger.ui.compose.components.RecentTransactionsSkeleton
import com.siangloh.ledger.ui.compose.theme.*
import com.siangloh.ledger.ui.overlay.InstantReviewManager
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import com.siangloh.ledger.ui.compose.components.SourceBrandBadge
import com.siangloh.ledger.ui.compose.components.AnimatedAmountText
import com.siangloh.ledger.ui.compose.components.AppToastManager
import com.siangloh.ledger.ui.compose.components.LedgerMotion
import com.siangloh.ledger.ui.compose.components.rememberAnimatedProgress

@Immutable
data class TransactionItem(
    val id: Long,
    val date: String,
    val type: String,
    val category: String,
    val amount: Double,
    val note: String,
    val source: String,
    val channel: String? = null,
    val badgeText: String = "",
    val badgeEmoji: String = "",
    val badgeColor: String = "",
    val isEdited: Boolean = false,
    val isOfflineLocal: Boolean = false
)

@Immutable
data class SparklinePoint(
    val date: String,
    val amount: Double
)

@Immutable
data class UncategorizedItem(
    val id: Long,
    val date: String,
    val amount: Double,
    val note: String,
    val category: String,
    val isPendingOnHold: Boolean = false,
    val sourceType: String = if (isPendingOnHold) "pending" else "transaction",
    val reviewReason: String = "unclear_category",
    val onHoldReason: String = "",
    val suspectedDuplicateId: Long? = null,
    val suspectedDuplicateNote: String? = null,
    val suspectedDuplicateAmount: Double? = null,
    val suspectedDuplicateCategory: String? = null,
    val suspectedDuplicateDate: String? = null
)

@Immutable
data class OverviewData(
    val totalSpending: Double = 0.0,
    val expenseAmount: Double = 0.0,
    val transferAmount: Double = 0.0,
    val incomeAmount: Double = 0.0,
    val savingsAmount: Double = 0.0,
    val netSavings: Double = 0.0,
    val uncategorizedCount: Int = 0,
    val uncategorizedAmount: Double = 0.0,
    val uncategorizedItems: List<UncategorizedItem> = emptyList(),
    val categories: List<String> = emptyList(),
    val sparkline: List<SparklinePoint> = emptyList(),
    val recentTransactions: List<TransactionItem> = emptyList(),
    val lastActiveTime: String = "刚刚",
    val isListening: Boolean = true,
    val isOfflineCache: Boolean = false
)

fun formatFriendlyTime(rawIso: String, context: Context? = null): String {
    if (rawIso.isBlank() || rawIso == "无近期记录" || rawIso == "离线本地缓存" || rawIso == "守护中" || rawIso == "刚刚") {
        if (context != null) {
            return when (rawIso) {
                "守护中" -> context.getString(R.string.sync_status_guarding)
                "离线本地缓存" -> context.getString(R.string.sync_status_offline)
                "刚刚" -> context.getString(R.string.sync_status_just_now)
                else -> rawIso.ifBlank { context.getString(R.string.sync_status_just_now) }
            }
        }
        return rawIso.ifBlank { "刚刚" }
    }
    return try {
        val cleanStr = rawIso.replace('T', ' ').substringBefore('.')
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val date = sdf.parse(cleanStr) ?: return rawIso
        val diffMs = System.currentTimeMillis() - date.time
        val diffMinutes = diffMs / (60 * 1000)
        when {
            diffMinutes < 1 -> context?.getString(R.string.sync_status_just_now) ?: "刚刚"
            diffMinutes < 60 -> context?.getString(R.string.sync_status_mins_ago, diffMinutes) ?: "${diffMinutes}分钟前"
            else -> {
                val cal = Calendar.getInstance().apply { time = date }
                val nowCal = Calendar.getInstance()
                val isToday = cal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
                              cal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
                if (isToday) {
                    val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
                    context?.getString(R.string.sync_today_fmt, timeStr) ?: "今天 $timeStr"
                } else {
                    val pattern = if (Locale.getDefault().language == "zh") "M月d日 HH:mm" else "MMM d, HH:mm"
                    SimpleDateFormat(pattern, Locale.getDefault()).format(date)
                }
            }
        }
    } catch (_: Exception) {
        rawIso
    }
}

fun parseOverviewJson(result: String, isListeningActual: Boolean, isOfflineCache: Boolean): OverviewData {
    return try {
        if (result.isBlank()) {
            return OverviewData(isListening = isListeningActual, isOfflineCache = isOfflineCache)
        }
        val json = JSONObject(result)
        val totalSpendingRaw = if (json.isNull("total_spending")) 0.0 else json.optDouble("total_spending", 0.0)
        val totalSpending = if (totalSpendingRaw.isNaN() || totalSpendingRaw.isInfinite()) 0.0 else totalSpendingRaw

        val expenseAmountRaw = if (json.isNull("expense_amount")) 0.0 else json.optDouble("expense_amount", 0.0)
        val expenseAmount = if (expenseAmountRaw.isNaN() || expenseAmountRaw.isInfinite()) 0.0 else expenseAmountRaw

        val incomeRaw = if (json.isNull("income")) 0.0 else json.optDouble("income", 0.0)
        val incomeAmount = if (incomeRaw.isNaN() || incomeRaw.isInfinite()) 0.0 else incomeRaw

        val savingsRaw = if (json.isNull("savings")) {
            if (json.isNull("total_savings")) {
                if (json.isNull("savings_amount")) 0.0 else json.optDouble("savings_amount", 0.0)
            } else json.optDouble("total_savings", 0.0)
        } else json.optDouble("savings", 0.0)
        val savingsAmount = if (savingsRaw.isNaN() || savingsRaw.isInfinite()) 0.0 else savingsRaw

        val fallbackNet = incomeAmount - totalSpending - savingsAmount
        val netRaw = if (json.isNull("net")) {
            if (json.isNull("balance")) fallbackNet else json.optDouble("balance", fallbackNet)
        } else json.optDouble("net", fallbackNet)
        val netSavings = if (netRaw.isNaN() || netRaw.isInfinite()) fallbackNet else netRaw

        val transferAmountRaw = if (json.isNull("transfer_amount")) 0.0 else json.optDouble("transfer_amount", 0.0)
        val transferAmount = if (transferAmountRaw.isNaN() || transferAmountRaw.isInfinite()) 0.0 else transferAmountRaw

        val uncategorizedCount = if (json.isNull("uncategorized_count")) 0 else json.optInt("uncategorized_count", 0)

        val uncategorizedAmountRaw = if (json.isNull("uncategorized_amount")) 0.0 else json.optDouble("uncategorized_amount", 0.0)
        val uncategorizedAmount = if (uncategorizedAmountRaw.isNaN() || uncategorizedAmountRaw.isInfinite()) 0.0 else uncategorizedAmountRaw

        val sparkArray = json.optJSONArray("sparkline")
        val sparkList = mutableListOf<SparklinePoint>()
        if (sparkArray != null) {
            for (i in 0 until sparkArray.length()) {
                try {
                    val item = sparkArray.optJSONObject(i) ?: continue
                    val amtRaw = if (item.isNull("amount")) 0.0 else item.optDouble("amount", 0.0)
                    val amt = if (amtRaw.isNaN() || amtRaw.isInfinite()) 0.0 else amtRaw
                    val d = item.optString("date", "")
                    if (d.isNotBlank() && d != "null") {
                        sparkList.add(SparklinePoint(date = d, amount = amt))
                    }
                } catch (_: Exception) {}
            }
        }

        val txArray = json.optJSONArray("recent_transactions")
        val txList = mutableListOf<TransactionItem>()
        if (txArray != null) {
            for (i in 0 until txArray.length()) {
                try {
                    val item = txArray.optJSONObject(i) ?: continue
                    val amtRaw = if (item.isNull("amount")) 0.0 else item.optDouble("amount", 0.0)
                    val amt = if (amtRaw.isNaN() || amtRaw.isInfinite()) 0.0 else amtRaw
                    val ch = item.optString("channel").takeIf { it.isNotBlank() && it != "null" }
                    txList.add(
                        TransactionItem(
                            id = item.optLong("id", 0L),
                            date = item.optString("date", "").takeIf { it != "null" } ?: "",
                            type = item.optString("type", "expense").takeIf { it != "null" } ?: "expense",
                            category = CategoryUiHelper.cleanCategoryName(item.optString("category", "其他")),
                            amount = amt,
                            note = item.optString("note", "").takeIf { it != "null" } ?: "",
                            source = item.optString("source", "unknown").takeIf { it != "null" } ?: "unknown",
                            channel = ch,
                            badgeText = item.optString("badge_text", ""),
                            badgeEmoji = item.optString("badge_emoji", ""),
                            badgeColor = item.optString("badge_color", ""),
                            isEdited = item.optBoolean("is_edited", false)
                        )
                    )
                } catch (_: Exception) {}
            }
        }

        val listeningObj = json.optJSONObject("listening_status")
        val lastActive = listeningObj?.optString("last_active_time")?.takeIf { it.isNotBlank() && it != "null" } ?: "今天"

        val uncatArray = json.optJSONArray("uncategorized_items")
        val uncatList = mutableListOf<UncategorizedItem>()
        if (uncatArray != null) {
            for (i in 0 until uncatArray.length()) {
                try {
                    val item = uncatArray.optJSONObject(i) ?: continue
                    val isPending = item.optBoolean("is_pending_on_hold", false)
                    val srcType = item.optString("source_type", if (isPending) "pending" else "transaction").takeIf { it != "null" } ?: "transaction"
                    val reviewReason = item.optString("review_reason", if (isPending) "on_hold_transfer" else "unclear_category").takeIf { it != "null" } ?: "unclear_category"
                    val onHoldReason = item.optString("on_hold_reason", "").takeIf { it != "null" } ?: ""
                    val dupObj = item.optJSONObject("suspected_duplicate")
                    val dupId = if (item.has("suspected_duplicate_id") && !item.isNull("suspected_duplicate_id")) item.optLong("suspected_duplicate_id") else null
                    val amtRaw = if (item.isNull("amount")) 0.0 else item.optDouble("amount", 0.0)
                    val amt = if (amtRaw.isNaN() || amtRaw.isInfinite()) 0.0 else amtRaw

                    val dupAmt = if (dupObj != null && dupObj.has("amount") && !dupObj.isNull("amount")) {
                        val dRaw = dupObj.optDouble("amount", 0.0)
                        if (dRaw.isNaN() || dRaw.isInfinite()) null else dRaw
                    } else null

                    uncatList.add(
                        UncategorizedItem(
                            id = item.optLong("id", 0L),
                            date = item.optString("date", "").takeIf { it != "null" } ?: "",
                            amount = amt,
                            note = item.optString("note", "").takeIf { it != "null" } ?: "",
                            category = CategoryUiHelper.cleanCategoryName(item.optString("category", "待分类")),
                            isPendingOnHold = isPending,
                            sourceType = srcType,
                            reviewReason = reviewReason,
                            onHoldReason = onHoldReason,
                            suspectedDuplicateId = dupId,
                            suspectedDuplicateNote = dupObj?.optString("note")?.takeIf { it != "null" },
                            suspectedDuplicateAmount = dupAmt,
                            suspectedDuplicateCategory = dupObj?.optString("category")?.takeIf { it != "null" },
                            suspectedDuplicateDate = dupObj?.optString("date")?.takeIf { it != "null" }
                        )
                    )
                } catch (_: Exception) {}
            }
        }

        val catArray = json.optJSONArray("categories")
        val catList = mutableListOf<String>()
        if (catArray != null) {
            for (i in 0 until catArray.length()) {
                try {
                    val obj = catArray.optJSONObject(i)
                    val rawName = if (obj != null) {
                        obj.optString("category").takeIf { it.isNotBlank() && it != "null" }
                            ?: obj.optString("name").takeIf { it.isNotBlank() && it != "null" }
                    } else {
                        val c = catArray.optString(i)
                        c.takeIf { it.isNotBlank() && it != "null" }
                    }
                    if (!rawName.isNullOrBlank()) {
                        val cleaned = CategoryUiHelper.cleanCategoryName(rawName)
                        if (cleaned.isNotBlank()) catList.add(cleaned)
                    }
                } catch (_: Exception) {}
            }
        }

        OverviewData(
            totalSpending = totalSpending,
            expenseAmount = expenseAmount,
            transferAmount = transferAmount,
            incomeAmount = incomeAmount,
            savingsAmount = savingsAmount,
            netSavings = netSavings,
            uncategorizedCount = uncategorizedCount,
            uncategorizedAmount = uncategorizedAmount,
            uncategorizedItems = uncatList,
            categories = catList,
            sparkline = sparkList,
            recentTransactions = txList,
            lastActiveTime = lastActive,
            isListening = isListeningActual,
            isOfflineCache = isOfflineCache
        )
    } catch (_: Exception) {
        OverviewData(
            lastActiveTime = "刚刚",
            isListening = isListeningActual,
            isOfflineCache = isOfflineCache
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    showBottomBar: Boolean = false,
    isActive: Boolean = true,
    overviewRevision: Int = 0,
    onNavigateToRecords: () -> Unit = {},
    onNavigateToAdd: () -> Unit = {},
    onScanReceipt: () -> Unit = {},
    onOpenSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var period by remember { mutableStateOf("month") } // "month", "3m", "year"
    val calendar = remember { Calendar.getInstance() }
    var userSelectedMonthManually by remember { mutableStateOf(false) }
    var currentMonthStr by remember {
        mutableStateOf(SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(calendar.time))
    }
    val currentLang = com.siangloh.ledger.util.AppLanguageManager.getLanguage(context)
    val displayRangeLabel = remember(period, currentMonthStr, currentLang) {
        when (period) {
            "month" -> com.siangloh.ledger.util.AppLanguageManager.formatMonth(calendar, currentLang)
            "3m" -> com.siangloh.ledger.util.AppLanguageManager.format3mRange(calendar, currentLang)
            "year" -> com.siangloh.ledger.util.AppLanguageManager.formatYearRange(calendar, currentLang)
            else -> currentMonthStr
        }
    }

    var isListeningActual by remember {
        mutableStateOf(NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName))
    }

    val initialCache = remember(period, currentMonthStr) {
        val username = NetworkHelper.getUsername(context)
        val cached = com.siangloh.ledger.data.LocalDataStore.getOverview(context, username, period, currentMonthStr)
        if (!cached.isNullOrBlank()) {
            try {
                val jObj = JSONObject(cached)
                if (jObj.optString("period", "month") == period) {
                    parseOverviewJson(cached, isListeningActual, isOfflineCache = true)
                } else null
            } catch (_: Exception) { null }
        } else null
    }
    var overviewData by remember { mutableStateOf(initialCache ?: OverviewData()) }
    var hasLoadedOnce by remember { mutableStateOf(initialCache != null) }
    var isLoading by remember { mutableStateOf(initialCache == null) }
    var monthSlideDir by remember { mutableIntStateOf(1) }
    var hasNetworkError by remember { mutableStateOf(false) }
    var networkErrorMessage by remember { mutableStateOf("") }

    // Quick Categorize & Uncategorized List Sheet States
    var showCategorizeDialog by remember { mutableStateOf(false) }
    var showUncategorizedSheet by remember { mutableStateOf(false) }
    var selectedTxForCategorize by remember { mutableStateOf<TransactionItem?>(null) }

    // Real-time revision state to refresh CashflowSummaryCard whenever data changes locally
    var localRevision by remember { mutableIntStateOf(0) }

    // Trend Sparkline Date Filter State
    var selectedSparklineDate by remember { mutableStateOf<String?>(null) }
    var dateTransactions by remember { mutableStateOf<List<TransactionItem>?>(null) }
    var isLoadingDateTxs by remember { mutableStateOf(false) }

    LaunchedEffect(selectedSparklineDate) {
        val selDate = selectedSparklineDate
        if (selDate == null) {
            dateTransactions = null
            isLoadingDateTxs = false
        } else {
            val localMatches = overviewData.recentTransactions.filter { it.date.startsWith(selDate) }
            dateTransactions = localMatches
            isLoadingDateTxs = true
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val (queryStart, queryEnd) = if (selDate.length == 7) {
                        val cal = Calendar.getInstance().apply {
                            val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
                            time = sdf.parse(selDate) ?: Date()
                        }
                        val lastDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                        Pair("$selDate-01", String.format(Locale.getDefault(), "%s-%02d", selDate, lastDay))
                    } else {
                        Pair(selDate, selDate)
                    }
                    val res = LocalLedgerRepository.getTransactionsPage(
                        context = context,
                        startDate = queryStart,
                        endDate = queryEnd,
                        limit = 50
                    )
                    withContext(Dispatchers.Main) {
                        isLoadingDateTxs = false
                        res.onSuccess { page ->
                            val items = page.items.map { tx ->
                                TransactionItem(
                                    id = tx.id.toLong(),
                                    date = tx.date,
                                    type = tx.type,
                                    category = CategoryUiHelper.cleanCategoryName(tx.category),
                                    amount = tx.amount,
                                    note = tx.note ?: "",
                                    source = tx.source,
                                    channel = tx.channel,
                                    badgeText = if (tx.source == "auto_notification") context.getString(R.string.badge_auto) else context.getString(R.string.badge_manual),
                                    badgeColor = if (tx.source == "auto_notification") "#0d9488" else "#64748b"
                                )
                            }
                            dateTransactions = items
                        }
                    }
                } catch (_: Exception) {
                    withContext(Dispatchers.Main) {
                        isLoadingDateTxs = false
                    }
                }
            }
        }
    }

    fun prefetchAdjacentOverview(targetMonth: String, currentPeriod: String) {
        if (currentPeriod != "month") return
        coroutineScope.launch(Dispatchers.IO) {
            try {
                val username = NetworkHelper.getUsername(context)
                val serverUrl = NetworkHelper.getServerUrl(context)
                val prevM = shiftMonthString(targetMonth, -1)
                val nextM = shiftMonthString(targetMonth, 1)

                for (adjMonth in listOf(prevM, nextM)) {
                    val existing = com.siangloh.ledger.data.LocalDataStore.getOverview(context, username, currentPeriod, adjMonth)
                    if (existing.isNullOrBlank()) {
                        val adjJson = com.siangloh.ledger.data.LocalLedgerRepository.getOverviewJson(context, adjMonth).getOrNull()?.toString()
                        if (adjJson != null) {
                            com.siangloh.ledger.data.LocalDataStore.saveOverview(context, username, currentPeriod, adjMonth, adjJson)
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun refreshData(forceRefresh: Boolean = false) {
        val username = NetworkHelper.getUsername(context)
        val todayMonthStr = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())
        val isFutureMonth = period == "month" && currentMonthStr > todayMonthStr

        if (isFutureMonth) {
            overviewData = OverviewData(lastActiveTime = "刚刚", isListening = isListeningActual)
            hasLoadedOnce = true
            isLoading = false
            hasNetworkError = false
            networkErrorMessage = ""
            if (!forceRefresh) return
        }

        val cachedJson = com.siangloh.ledger.data.LocalDataStore.getOverview(context, username, period, currentMonthStr)
        val isFresh = com.siangloh.ledger.data.LocalDataStore.isOverviewFresh(context, username, period, currentMonthStr)

        if (!cachedJson.isNullOrBlank()) {
            try {
                val jObj = JSONObject(cachedJson)
                val cachedPeriod = jObj.optString("period", "month")
                if (cachedPeriod == period) {
                    overviewData = parseOverviewJson(cachedJson, isListeningActual, isOfflineCache = !isFresh)
                    hasLoadedOnce = true
                    isLoading = false
                    hasNetworkError = false
                    networkErrorMessage = ""
                    if (!forceRefresh && isFresh) return
                }
            } catch (_: Exception) {
                if (!hasLoadedOnce) isLoading = true
            }
        } else if (!hasLoadedOnce) {
            isLoading = true
        }

        coroutineScope.launch {
            try {
                if (forceRefresh) {
                    withContext(Dispatchers.IO) {
                        try {
                            com.siangloh.ledger.data.LocalLedgerRepository.checkAndGenerateDueRecurring(context)
                        } catch (_: Exception) {}
                    }
                }
                val yr = calendar.get(Calendar.YEAR)
                val result = withContext(Dispatchers.IO) {
                    com.siangloh.ledger.data.LocalLedgerRepository.getOverviewJson(
                        context = context,
                        month = currentMonthStr,
                        period = period,
                        year = yr
                    ).getOrNull()?.toString()
                }

                if (result != null) {
                    try {
                        com.siangloh.ledger.data.LocalDataStore.saveOverview(context, username, period, currentMonthStr, result)
                    } catch (_: Exception) {}
                    val parsed = withContext(Dispatchers.Default) {
                        parseOverviewJson(result, isListeningActual, isOfflineCache = false)
                    }
                    overviewData = parsed
                    hasNetworkError = false
                    networkErrorMessage = ""
                    // 异步双向预取相邻月份（上一月与下一月），提前预热缓存，彻底消除后续切月 delay
                    if (period == "month") {
                        prefetchAdjacentOverview(currentMonthStr, period)
                    }
                } else {
                    val cachedJsonRetry = com.siangloh.ledger.data.LocalDataStore.getOverview(context, username, period, currentMonthStr)
                    if (!cachedJsonRetry.isNullOrBlank()) {
                        val parsed = withContext(Dispatchers.Default) {
                            parseOverviewJson(cachedJsonRetry, isListeningActual, isOfflineCache = true)
                        }
                        overviewData = parsed
                        hasNetworkError = true
                        networkErrorMessage = context.getString(R.string.network_blocked_cached)
                    } else if (isFutureMonth) {
                        overviewData = OverviewData(lastActiveTime = context.getString(R.string.sync_status_just_now), isListening = isListeningActual)
                        hasNetworkError = false
                        networkErrorMessage = ""
                    } else {
                        hasNetworkError = true
                        // 无网络且无缓存：回退至本地 Room 未同步队列
                        val db = AppDatabase.getInstance(context)
                        val offlineTxs = withContext(Dispatchers.IO) {
                            db.pendingTransactionDao().getPendingTransactions()
                        }
                        val txList = offlineTxs.map {
                            TransactionItem(
                                id = it.id,
                                date = it.date,
                                type = it.type,
                                category = it.category,
                                amount = it.amount,
                                note = it.note,
                                source = it.source,
                                isOfflineLocal = true
                            )
                        }
                        val total = txList.sumOf { it.amount }
                        overviewData = OverviewData(
                            totalSpending = total,
                            expenseAmount = total,
                            recentTransactions = txList,
                            lastActiveTime = context.getString(R.string.sync_status_offline),
                            isListening = isListeningActual,
                            isOfflineCache = true
                        )
                        networkErrorMessage = context.getString(R.string.network_offline_no_cache)
                    }
                }
            } catch (e: Exception) {
                if (isFutureMonth) {
                    overviewData = OverviewData(lastActiveTime = context.getString(R.string.sync_status_just_now), isListening = isListeningActual)
                    hasNetworkError = false
                } else {
                    hasNetworkError = true
                    val cachedJsonRetry = com.siangloh.ledger.data.LocalDataStore.getOverview(context, username, period, currentMonthStr)
                    if (!cachedJsonRetry.isNullOrBlank()) {
                        val parsed = withContext(Dispatchers.Default) {
                            parseOverviewJson(cachedJsonRetry, isListeningActual, isOfflineCache = true)
                        }
                        overviewData = parsed
                        networkErrorMessage = context.getString(R.string.network_error_cached_simple)
                    }
                }
            } finally {
                hasLoadedOnce = true
                isLoading = false
            }
        }
    }

    LaunchedEffect(period, currentMonthStr) {
        refreshData(forceRefresh = false)
    }

    LaunchedEffect(isActive, overviewRevision) {
        if (isActive) {
            if (!userSelectedMonthManually) {
                val realNowMonth = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())
                if (currentMonthStr != realNowMonth) {
                    calendar.time = Date()
                    currentMonthStr = realNowMonth
                }
            }
            refreshData(forceRefresh = true)
        }
    }

    // U5: 在 ON_RESUME 生命周期动态感知并实时刷新权限与概览数据（支持在其他 Tab 删改交易后切回概览实时生效）
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isListeningActual = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
                localRevision++
                refreshData(forceRefresh = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 监听后台定期全量同步广播 (DATA_SYNCED) 与同步队列完成广播 (SYNC_COMPLETED)，静默从本地存储更新 UI
    DisposableEffect(period, currentMonthStr) {
        val filter = android.content.IntentFilter().apply {
            addAction("com.siangloh.ledger.DATA_SYNCED")
            addAction("com.siangloh.ledger.SYNC_COMPLETED")
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
                localRevision++
                refreshData(forceRefresh = true)
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: Exception) {}
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current

    Scaffold(
        containerColor = colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                NativeBottomBar(
                    onHome = { refreshData() },
                    onAdd = onNavigateToAdd,
                    onScan = onScanReceipt,
                    onRecords = onNavigateToRecords
                )
            }
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.nav_overview), modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = colorScheme.onSurface)
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.overview_open_settings), tint = colorScheme.onSurfaceVariant)
                    }
                }
            }

            if (hasNetworkError) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ledgerColors.warningBg,
                        border = BorderStroke(1.dp, ledgerColors.warningBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { refreshData(forceRefresh = true) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.network_error_cached),
                                color = ledgerColors.warning,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.network_retry),
                                tint = ledgerColors.warning,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            item {
                // 2. Period Filter Segmented Control & Month Navigation (Two-row responsive design with >=48dp touch targets)
                PeriodSelector(
                    period = period,
                    rangeLabel = displayRangeLabel,
                    slideDirection = monthSlideDir,
                    onPeriodChanged = { newPeriod ->
                        if (period != newPeriod) {
                            val periodOrder = mapOf("day" to 0, "week" to 1, "month" to 2, "3m" to 3, "year" to 4)
                            val oldIdx = periodOrder[period] ?: 2
                            val newIdx = periodOrder[newPeriod] ?: 2
                            monthSlideDir = if (newIdx >= oldIdx) 1 else -1
                            period = newPeriod
                            selectedSparklineDate = null
                            refreshData(forceRefresh = true)
                        }
                    },
                    onPrevMonth = {
                        monthSlideDir = -1
                        userSelectedMonthManually = true
                        when (period) {
                            "month" -> calendar.add(Calendar.MONTH, -1)
                            "3m" -> calendar.add(Calendar.MONTH, -3)
                            "year" -> calendar.add(Calendar.YEAR, -1)
                        }
                        currentMonthStr = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(calendar.time)
                        selectedSparklineDate = null
                        refreshData(forceRefresh = true)
                    },
                    onNextMonth = {
                        monthSlideDir = 1
                        userSelectedMonthManually = true
                        when (period) {
                            "month" -> calendar.add(Calendar.MONTH, 1)
                            "3m" -> calendar.add(Calendar.MONTH, 3)
                            "year" -> calendar.add(Calendar.YEAR, 1)
                        }
                        currentMonthStr = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(calendar.time)
                        selectedSparklineDate = null
                        refreshData(forceRefresh = true)
                    }
                )
            }

            // 3. 内容区局部动态数据：仅在首次冷启动尚未加载过任何数据时展示浅色骨架屏，切月/切Tab绝不闪骨架！
            if (!hasLoadedOnce && isLoading) {
                item {
                    SpendingHeroCardSkeleton()
                }
                item {
                    SpendingTrendSkeleton()
                }
                item {
                    RecentTransactionsSkeleton()
                }
            } else {
                item {
                    UnifiedOverviewHeroCard(
                        period = period,
                        rangeLabel = displayRangeLabel,
                        income = overviewData.incomeAmount,
                        expense = overviewData.totalSpending,
                        savings = overviewData.savingsAmount,
                        net = overviewData.netSavings
                    )
                }

                if (overviewData.uncategorizedCount > 0) {
                    item {
                        // 4. Inbox Zero Banner (U3: 点击唤出待整理与待确认转账全量面板)
                        UncategorizedInboxBanner(
                            count = overviewData.uncategorizedCount,
                            amount = overviewData.uncategorizedAmount,
                            onClick = {
                                showUncategorizedSheet = true
                            }
                        )
                    }
                }

                if (overviewData.sparkline.isNotEmpty()) {
                    item {
                        // 5. Spending Trend Sparkline
                        SpendingTrendSection(
                            sparkline = overviewData.sparkline,
                            total = overviewData.totalSpending,
                            selectedDate = selectedSparklineDate,
                            onDateSelected = { date ->
                                selectedSparklineDate = date
                            }
                        )
                    }
                }

                item {
                    // 6. Recent Transactions Section Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (selectedSparklineDate != null) stringResource(R.string.sparkline_date_detail_fmt, selectedSparklineDate!!) else stringResource(R.string.recent_transactions),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface
                            )
                            if (selectedSparklineDate != null) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = colorScheme.primaryContainer,
                                    modifier = Modifier.clickable {
                                        selectedSparklineDate = null
                                    }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.filter_all),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colorScheme.primary
                                        )
                                        Spacer(Modifier.width(2.dp))
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.cancel_filter),
                                            tint = colorScheme.primary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onNavigateToRecords() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.view_all_records),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.primary
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = colorScheme.primary
                            )
                        }
                    }
                }

                // 7. Recent Transactions List Items (若点击折线图指定日期，则联动呈现当日明细)
                val displayList = if (selectedSparklineDate != null) {
                    dateTransactions ?: overviewData.recentTransactions.filter { it.date.startsWith(selectedSparklineDate!!) }
                } else {
                    overviewData.recentTransactions.take(10)
                }

                if (displayList.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isLoading || isLoadingDateTxs) stringResource(R.string.loading)
                                       else if (selectedSparklineDate != null) stringResource(R.string.no_transactions_for_date)
                                       else stringResource(R.string.no_transactions_yet),
                                color = ledgerColors.textMuted,
                                fontSize = 14.sp
                            )
                        }
                    }
                } else {
                    itemsIndexed(displayList, key = { idx, tx ->
                        if (tx.id > 0) "${tx.isOfflineLocal}_${tx.id}" else "local_${idx}_${tx.date}_${tx.amount}"
                    }) { _, tx ->
                        TransactionCardItem(
                            tx = tx,
                            onClick = {
                                selectedTxForCategorize = tx
                                showCategorizeDialog = true
                            }
                        )
                    }
                }

                if (displayList.isNotEmpty()) {
                    item {
                        OutlinedButton(
                            onClick = onNavigateToRecords,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.35f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.ReceiptLong,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (selectedSparklineDate != null) stringResource(R.string.go_to_detail_page) else stringResource(R.string.view_all_records_detail),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.primary
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // U3: Uncategorized Items Review Bottom Sheet
    if (showUncategorizedSheet) {
        val displayItems = if (overviewData.uncategorizedItems.isNotEmpty()) {
            overviewData.uncategorizedItems
        } else {
            overviewData.recentTransactions.filter {
                it.category in listOf("其他", "未分类", "待分类", "")
            }.map {
                UncategorizedItem(
                    id = it.id,
                    date = it.date,
                    amount = it.amount,
                    note = it.note,
                    category = it.category,
                    isPendingOnHold = false,
                    sourceType = "transaction"
                )
            }
        }

        UncategorizedReviewBottomSheet(
            items = displayItems,
            onDismiss = { showUncategorizedSheet = false },
            onSelectForCategorize = { tx ->
                showUncategorizedSheet = false
                selectedTxForCategorize = tx
                showCategorizeDialog = true
            },
            onResolvePending = { pendingId, action ->
                coroutineScope.launch {
                    val serverUrl = NetworkHelper.getServerUrl(context)
                    val apiKey = NetworkHelper.getApiKey(context)
                    val username = NetworkHelper.getUsername(context)
                    var isSuccess = false
                    var msg = ""

                    withContext(Dispatchers.IO) {
                        try {
                            val url = URL("$serverUrl/api/pending-transactions/$pendingId/$action")
                            val conn = url.openConnection() as HttpURLConnection
                            conn.connectTimeout = 6000
                            conn.readTimeout = 6000
                            conn.requestMethod = "POST"
                            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                            if (apiKey.isNotEmpty()) conn.setRequestProperty("X-API-KEY", apiKey)
                            conn.doOutput = true
                            val payload = JSONObject().apply {
                                if (apiKey.isNotEmpty()) put("key", apiKey)
                                if (username.isNotEmpty()) put("username", username)
                            }.toString()
                            conn.outputStream.bufferedWriter().use { it.write(payload) }
                            if (conn.responseCode in 200..299) {
                                val respStr = conn.inputStream.bufferedReader().use { it.readText() }
                                val respJson = JSONObject(respStr)
                                isSuccess = respJson.optBoolean("ok", false)
                                msg = respJson.optString("message", "操作完成")
                            } else {
                                msg = "HTTP ${conn.responseCode}"
                            }
                            conn.disconnect()
                        } catch (e: Exception) {
                            msg = e.message ?: "网络异常"
                        }
                    }

                    if (isSuccess) {
                        AppToastManager.show(msg)
                        refreshData(forceRefresh = true)
                    } else {
                        AppToastManager.show("操作失败: $msg")
                    }
                }
            }
        )
    }

    // Quick Categorize Dialog
    if (showCategorizeDialog && selectedTxForCategorize != null) {
        val tx = selectedTxForCategorize!!
        QuickCategoryBottomSheet(
            transaction = tx,
            availableCategories = overviewData.categories,
            onDismiss = {
                showCategorizeDialog = false
                selectedTxForCategorize = null
            },
            onConfirmCategory = { newCategory ->
                showCategorizeDialog = false
                selectedTxForCategorize = null
                coroutineScope.launch {
                    val res = com.siangloh.ledger.data.LocalLedgerRepository.updateTransactionCategory(context, tx.id, newCategory)
                    res.onSuccess {
                        val locCat = CategoryUiHelper.getLocalizedCategoryName(context, newCategory)
                        AppToastManager.show(context.getString(R.string.tools_categorized_fmt, locCat))
                        refreshData(forceRefresh = true)
                    }.onFailure { e ->
                        AppToastManager.show(context.getString(R.string.tools_operation_failed_fmt, e.message ?: ""), isLong = true)
                    }
                }
            }
        )
    }
}

@Composable
fun PeriodSelector(
    period: String,
    rangeLabel: String,
    slideDirection: Int = 1,
    onPeriodChanged: (String) -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Row 1: 3 equal-width Segmented Tabs [ 月度 / Monthly / Bulanan ] [ 近3个月 / Last 3 months / 3 bulan terkini ] [ 年度 / Yearly / Tahunan ]
        val tabs = listOf(
            "month" to stringResource(R.string.period_monthly),
            "3m" to stringResource(R.string.period_3m),
            "year" to stringResource(R.string.period_yearly)
        )
        val selectedPeriodIdx = tabs.indexOfFirst { it.first == period }.coerceAtLeast(0)
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
            ) {
                val tabWidth = maxWidth / tabs.size
                val indicatorOffset by animateDpAsState(
                    targetValue = tabWidth * selectedPeriodIdx,
                    animationSpec = LedgerMotion.PillSpring,
                    label = "periodTabIndicatorOffset"
                )
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = colorScheme.surface,
                    shadowElevation = 1.5.dp,
                    modifier = Modifier
                        .width(tabWidth)
                        .fillMaxHeight()
                        .offset(x = indicatorOffset)
                ) {}

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEach { (key, label) ->
                        val isSelected = period == key
                        val labelColor by animateColorAsState(
                            targetValue = if (isSelected) colorScheme.primary else colorScheme.onSurfaceVariant,
                            animationSpec = tween(200),
                            label = "periodTabLabelColor"
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(9.dp))
                                .clickable { onPeriodChanged(key) }
                                .padding(horizontal = 4.dp)
                        ) {
                            Text(
                                text = label,
                                color = labelColor,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Row 2: Independent date range row (min-height 48dp, touch targets >= 48dp)
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = colorScheme.surface,
            border = BorderStroke(1.dp, colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onPrevMonth,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ChevronLeft,
                        contentDescription = stringResource(R.string.prev_month),
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
                AnimatedContent(
                    targetState = period to rangeLabel,
                    transitionSpec = {
                        LedgerMotion.periodLabelTransition(slideDirection)
                    },
                    label = "overviewRangeSlide"
                ) { (targetPeriod, targetLabel) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (targetPeriod != "month") {
                            Icon(
                                imageVector = if (targetPeriod == "3m") Icons.Default.DateRange else Icons.Default.CalendarToday,
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = targetLabel,
                            color = colorScheme.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                IconButton(
                    onClick = onNextMonth,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = stringResource(R.string.next_month),
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun UnifiedOverviewHeroCard(
    period: String,
    rangeLabel: String,
    income: Double,
    expense: Double,
    savings: Double = 0.0,
    net: Double,
    onOpenDetail: (() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current
    val isPositive = net >= 0
    val expensePct = if (income > 0) (expense / income * 100.0).coerceIn(0.0, 100.0) else (if (expense > 0) 100.0 else 0.0)
    val savingsPct = if (income > 0) (savings / income * 100.0).coerceIn(0.0, 100.0) else 0.0
    val expenseBarColor = ledgerColors.brandSolid
    val savingsBarColor = ledgerColors.warning
    val availableBarColor = ledgerColors.income
    val dangerBarColor = ledgerColors.expense

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onOpenDetail != null) Modifier.clickable(onClick = onOpenDetail) else Modifier),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
        border = BorderStroke(1.dp, colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when (period) {
                        "month" -> stringResource(R.string.overview_detail_title_fmt, rangeLabel)
                        "3m" -> stringResource(R.string.overview_3m_title_fmt, rangeLabel)
                        "year" -> stringResource(R.string.overview_year_title_fmt, rangeLabel)
                        else -> stringResource(R.string.overview_general_title_fmt, rangeLabel)
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = colorScheme.onSurface
                )
                if (onOpenDetail != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.view_cashflow_detail),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.primary
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            Text(
                text = when (period) {
                    "year" -> if (savings > 0) stringResource(R.string.overview_year_net_sub_savings) else stringResource(R.string.overview_year_net_sub)
                    "3m" -> if (savings > 0) stringResource(R.string.overview_3m_net_sub_savings) else stringResource(R.string.overview_3m_net_sub)
                    else -> if (savings > 0) stringResource(R.string.overview_month_net_sub_savings) else stringResource(R.string.overview_month_net_sub)
                },
                fontSize = 12.sp,
                color = ledgerColors.textMuted
            )

            AnimatedAmountText(
                amount = net,
                currency = "RM",
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (isPositive) colorScheme.primary else ledgerColors.expense
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.total_actual_income),
                        fontSize = 11.5.sp,
                        color = ledgerColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    AnimatedAmountText(
                        amount = income,
                        currency = "RM",
                        prefix = "+",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.total_actual_expense),
                        fontSize = 11.5.sp,
                        color = ledgerColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    AnimatedAmountText(
                        amount = expense,
                        currency = "RM",
                        prefix = "-",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface
                    )
                }
                if (savings > 0) {
                    Column(
                        modifier = Modifier
                            .weight(1.1f)
                            .padding(end = 4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.savings_deposited),
                            fontSize = 11.5.sp,
                            color = ledgerColors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        AnimatedAmountText(
                            amount = savings,
                            currency = "RM",
                            prefix = "-",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = savingsBarColor
                        )
                    }
                }
            }

            if (income > 0 || expense > 0 || savings > 0) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(expenseBarColor)
                            )
                            Text(
                                stringResource(R.string.used_amount_fmt, String.format(Locale.getDefault(), "%,.2f", expense)),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        if (savings > 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(savingsBarColor)
                                )
                                Text(
                                    stringResource(R.string.savings_amount_fmt, String.format(Locale.getDefault(), "%,.2f", savings)),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = savingsBarColor,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (isPositive) availableBarColor else dangerBarColor)
                            )
                            Text(
                                if (isPositive) stringResource(R.string.net_surplus_fmt, String.format(Locale.getDefault(), "%,.2f", net))
                                else stringResource(R.string.net_deficit_fmt, String.format(Locale.getDefault(), "%,.2f", Math.abs(net))),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isPositive) availableBarColor else dangerBarColor,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // Progress bar
                    val rawExpFraction = if (income > 0) (expense / income).coerceIn(0.0, 1.0).toFloat() else 0f
                    val rawSavFraction = if (income > 0) (savings / income).coerceIn(0.0, 1.0).toFloat() else 0f
                    val rawAvailFraction = if (income > 0 && isPositive) (net / income).coerceIn(0.0, 1.0).toFloat() else 0f
                    val animatedExp = rememberAnimatedProgress(rawExpFraction, label = "overviewExpFraction")
                    val animatedSav = rememberAnimatedProgress(rawSavFraction, label = "overviewSavFraction")
                    val animatedAvail = rememberAnimatedProgress(rawAvailFraction, label = "overviewAvailFraction")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(colorScheme.surfaceVariant)
                    ) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            if (income > 0) {
                                if (animatedExp > 0.001f) {
                                    Box(
                                        modifier = Modifier
                                            .weight(animatedExp)
                                            .fillMaxHeight()
                                            .background(expenseBarColor)
                                    )
                                }
                                if (animatedSav > 0.001f) {
                                    Box(
                                        modifier = Modifier
                                            .weight(animatedSav)
                                            .fillMaxHeight()
                                            .background(savingsBarColor)
                                    )
                                }
                                if (animatedAvail > 0.001f) {
                                    Box(
                                        modifier = Modifier
                                            .weight(animatedAvail)
                                            .fillMaxHeight()
                                            .background(availableBarColor)
                                    )
                                }
                                val remainder = (1f - animatedExp - animatedSav - animatedAvail).coerceAtLeast(0f)
                                if (remainder > 0.001f) {
                                    Spacer(modifier = Modifier.weight(remainder))
                                }
                            } else if (expense > 0 || savings > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(dangerBarColor)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (savings > 0) {
                                stringResource(
                                    R.string.overview_stat_breakdown_fmt,
                                    String.format(Locale.getDefault(), "%.1f", expensePct),
                                    String.format(Locale.getDefault(), "%.1f", savingsPct)
                                )
                            } else {
                                stringResource(
                                    R.string.overview_stat_expense_only_fmt,
                                    String.format(Locale.getDefault(), "%.1f", expensePct)
                                )
                            },
                            fontSize = 11.sp,
                            color = ledgerColors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        val rateLabel = (if (isPositive) {
                            stringResource(R.string.overview_surplus_rate)
                        } else {
                            stringResource(R.string.overview_deficit_rate)
                        }).trim()
                        val ratePct = if (income > 0) {
                            "${String.format(Locale.getDefault(), "%.1f", Math.abs(net / income * 100.0))}%"
                        } else {
                            "100.0%"
                        }
                        Text(
                            text = "$rateLabel $ratePct",
                            fontSize = 11.sp,
                            color = if (isPositive) availableBarColor else dangerBarColor,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SpendingHeroCard(
    totalSpending: Double,
    expenseAmount: Double,
    transferAmount: Double
) {
    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
        border = BorderStroke(1.dp, colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.spending_title),
                    color = ledgerColors.textMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
                Text(
                    text = stringResource(R.string.spending_subtitle_clean),
                    color = ledgerColors.textMuted,
                    fontSize = 11.sp
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "RM ${String.format(Locale.US, "%,.2f", totalSpending)}",
                color = colorScheme.onSurface,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Sub-metrics pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(ledgerColors.income)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "${stringResource(R.string.expense_label)}: RM ${String.format(Locale.US, "%,.2f", expenseAmount)}",
                        color = colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(ledgerColors.info)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "${stringResource(R.string.transfer_label)}: RM ${String.format(Locale.US, "%,.2f", transferAmount)}",
                        color = colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
fun UncategorizedInboxBanner(
    count: Int,
    amount: Double,
    onClick: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ledgerColors.warningBg,
        border = BorderStroke(1.dp, ledgerColors.warningBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(WarningAmber),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = androidx.compose.material.icons.Icons.Rounded.LocalOffer,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = stringResource(R.string.uncategorized_banner_count, count),
                        color = ledgerColors.warning,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.uncategorized_total_fmt, "RM ${String.format(Locale.US, "%,.2f", amount)}"),
                        color = ledgerColors.warning.copy(alpha = 0.85f),
                        fontSize = 11.sp
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = WarningAmber
            ) {
                Text(
                    text = stringResource(R.string.uncategorized_action_go),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
fun SpendingTrendSection(
    sparkline: List<SparklinePoint>,
    total: Double,
    selectedDate: String? = null,
    onDateSelected: (String?) -> Unit = {}
) {
    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current
    val sparklineColor = colorScheme.primary
    val sparklineRingColor = colorScheme.surface
    var selectedIndex by remember(selectedDate, sparkline) {
        mutableStateOf(
            selectedDate?.let { d ->
                sparkline.indexOfFirst { it.date == d }.takeIf { it >= 0 }
            }
        )
    }
    val activePoint = selectedIndex?.let { if (it in sparkline.indices) sparkline[it] else null }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
        border = BorderStroke(1.dp, colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.trend_title),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    )
                    if (activePoint != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = colorScheme.primaryContainer
                        ) {
                            Text(
                                text = activePoint.date,
                                fontSize = 11.sp,
                                color = colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = if (activePoint != null) {
                        "RM ${String.format(Locale.US, "%,.2f", activePoint.amount)}"
                    } else {
                        stringResource(R.string.trend_total_fmt, "RM ${String.format(Locale.US, "%,.2f", total)}")
                    },
                    fontSize = if (activePoint != null) 14.sp else 12.sp,
                    fontWeight = if (activePoint != null) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = if (activePoint != null) colorScheme.primary else colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Native Canvas Sparkline with interactive touch / long-press inspection
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .pointerInput(sparkline) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                if (sparkline.size >= 2) {
                                    val step = size.width / (sparkline.size - 1)
                                    val idx = ((offset.x + step / 2) / step).toInt().coerceIn(0, sparkline.size - 1)
                                    selectedIndex = idx
                                    onDateSelected(sparkline.getOrNull(idx)?.date)
                                }
                            },
                            onDrag = { change, _ ->
                                if (sparkline.size >= 2) {
                                    val step = size.width / (sparkline.size - 1)
                                    val idx = ((change.position.x + step / 2) / step).toInt().coerceIn(0, sparkline.size - 1)
                                    if (selectedIndex != idx) {
                                        selectedIndex = idx
                                        onDateSelected(sparkline.getOrNull(idx)?.date)
                                    }
                                }
                            },
                            onDragEnd = {},
                            onDragCancel = {
                                selectedIndex = null
                                onDateSelected(null)
                            }
                        )
                    }
                    .pointerInput(sparkline) {
                        detectTapGestures(
                            onTap = { offset ->
                                if (sparkline.size >= 2) {
                                    val step = size.width / (sparkline.size - 1)
                                    val idx = ((offset.x + step / 2) / step).toInt().coerceIn(0, sparkline.size - 1)
                                    val newIdx = if (selectedIndex == idx) null else idx
                                    selectedIndex = newIdx
                                    onDateSelected(newIdx?.let { sparkline.getOrNull(it)?.date })
                                }
                            },
                            onLongPress = { offset ->
                                if (sparkline.size >= 2) {
                                    val step = size.width / (sparkline.size - 1)
                                    val idx = ((offset.x + step / 2) / step).toInt().coerceIn(0, sparkline.size - 1)
                                    selectedIndex = idx
                                    onDateSelected(sparkline.getOrNull(idx)?.date)
                                }
                            }
                        )
                    }
            ) {
                if (sparkline.size < 2) return@Canvas
                val maxAmt = sparkline.maxOfOrNull { it.amount }?.takeIf { it > 0 } ?: 100.0
                val w = size.width
                val h = size.height

                val points = sparkline.mapIndexed { idx, pt ->
                    val x = idx * (w / (sparkline.size - 1))
                    val y = h - ((pt.amount / maxAmt) * (h * 0.82f)).toFloat() - 4.dp.toPx()
                    Offset(x, y)
                }

                val path = Path().apply {
                    moveTo(points[0].x, points[0].y)
                    for (i in 0 until points.size - 1) {
                        val p0 = points[i]
                        val p1 = points[i + 1]
                        val cx = (p0.x + p1.x) / 2
                        cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                    }
                }

                // Fill gradient underneath curve
                val fillPath = Path().apply {
                    addPath(path)
                    lineTo(points.last().x, h)
                    lineTo(points.first().x, h)
                    close()
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(sparklineColor.copy(alpha = 0.25f), Color.Transparent)
                    )
                )

                // Line stroke
                drawPath(
                    path = path,
                    color = sparklineColor,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // Draw inspection indicator if point selected
                selectedIndex?.let { idx ->
                    if (idx in points.indices) {
                        val pt = points[idx]

                        // 1. Vertical Gradient Glow Beam (微光光柱)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, sparklineColor.copy(alpha = 0.16f), Color.Transparent),
                                startX = pt.x - 14.dp.toPx(),
                                endX = pt.x + 14.dp.toPx()
                            ),
                            topLeft = Offset(pt.x - 14.dp.toPx(), 0f),
                            size = Size(28.dp.toPx(), h)
                        )

                        // 2. Vertical needle guideline
                        drawLine(
                            brush = Brush.verticalGradient(
                                colors = listOf(sparklineColor.copy(alpha = 0.85f), sparklineColor.copy(alpha = 0.25f)),
                                startY = 0f,
                                endY = h
                            ),
                            start = Offset(pt.x, 0f),
                            end = Offset(pt.x, h),
                            strokeWidth = 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                        )

                        // 3. Multi-layer Radial Gradient Halo (径向微光光晕)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    sparklineColor.copy(alpha = 0.45f),
                                    sparklineColor.copy(alpha = 0.12f),
                                    Color.Transparent
                                ),
                                center = pt,
                                radius = 20.dp.toPx()
                            ),
                            radius = 20.dp.toPx(),
                            center = pt
                        )

                        // Outer surface ring
                        drawCircle(
                            color = sparklineRingColor,
                            radius = 6.5.dp.toPx(),
                            center = pt
                        )

                        // Solid accent core
                        drawCircle(
                            color = sparklineColor,
                            radius = 4.5.dp.toPx(),
                            center = pt
                        )

                        // Inner surface pinpoint
                        drawCircle(
                            color = sparklineRingColor,
                            radius = 1.8.dp.toPx(),
                            center = pt
                        )
                    }
                }
            }

            if (activePoint != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.sparkline_filtered_date_fmt, activePoint.date),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.sparkline_click_to_clear),
                        fontSize = 11.sp,
                        color = ledgerColors.textMuted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable {
                                selectedIndex = null
                                onDateSelected(null)
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun TransactionCardItem(
    tx: TransactionItem,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current
    val localizedCategory = CategoryUiHelper.getLocalizedCategoryName(context, tx.category)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colorScheme.surface,
        border = BorderStroke(1.dp, colorScheme.outline.copy(alpha = 0.6f)),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                CategoryIconBadge(
                    category = tx.category,
                    type = tx.type,
                    size = 42.dp,
                    iconSize = 21.dp
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tx.note.ifBlank { localizedCategory },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // 1. 来源与渠道专属 Brand Badge (Maybank / TNG / PB / Grab / 手动 等)
                        SourceBrandBadge(
                            source = tx.source,
                            channel = tx.channel,
                            note = tx.note,
                            isEdited = tx.isEdited,
                            fallbackBadgeText = tx.badgeText,
                            fallbackBadgeEmoji = tx.badgeEmoji,
                            fallbackBadgeColor = tx.badgeColor
                        )

                        // 2. 分类微胶囊
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = localizedCategory,
                                color = colorScheme.onSurfaceVariant,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "${if (tx.type == "income") "+" else "-"}MYR ${String.format(Locale.US, "%,.2f", tx.amount)}",
                    color = if (tx.type == "income") ledgerColors.income else colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = tx.date,
                    color = ledgerColors.textMuted,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun NativeBottomBar(
    onHome: () -> Unit,
    onAdd: () -> Unit,
    onScan: () -> Unit,
    onRecords: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = colorScheme.surface,
        shadowElevation = 16.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(vertical = 6.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomNavItem(
                icon = Icons.Default.Dashboard,
                label = stringResource(R.string.nav_overview),
                tint = colorScheme.primary,
                selected = true,
                onClick = onHome,
                modifier = Modifier.weight(1f)
            )

            BottomNavItem(
                icon = Icons.Default.AddCircle,
                label = stringResource(R.string.nav_add),
                tint = colorScheme.onSurfaceVariant,
                selected = false,
                onClick = onAdd,
                modifier = Modifier.weight(1f)
            )

            BottomNavItem(
                icon = Icons.Default.CameraAlt,
                label = stringResource(R.string.nav_scan_receipt),
                tint = colorScheme.onSurfaceVariant,
                selected = false,
                onClick = onScan,
                modifier = Modifier.weight(1f)
            )

            BottomNavItem(
                icon = Icons.Default.ReceiptLong,
                label = stringResource(R.string.nav_records),
                tint = colorScheme.onSurfaceVariant,
                selected = false,
                onClick = onRecords,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun BottomNavItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = tint,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickCategoryBottomSheet(
    transaction: TransactionItem,
    availableCategories: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onConfirmCategory: (String) -> Unit
) {
    val context = LocalContext.current
    val initialCleanCat = CategoryUiHelper.cleanCategoryName(transaction.category)
    var selectedCat by remember { mutableStateOf(initialCleanCat.ifBlank { "餐饮" }) }

    val allCategories = remember(availableCategories, transaction.category) {
        val list = mutableListOf<String>()
        val cleanAvail = availableCategories
            .map { CategoryUiHelper.cleanCategoryName(it) }
            .filter { it.isNotBlank() && it != "null" }
        if (cleanAvail.isNotEmpty()) {
            list.addAll(cleanAvail)
        } else {
            list.addAll(InstantReviewManager.COMMON_CATEGORIES.map { it.first })
        }
        val cleanTx = CategoryUiHelper.cleanCategoryName(transaction.category)
        if (cleanTx.isNotBlank() && !list.contains(cleanTx)) {
            list.add(cleanTx)
        }
        if (!list.contains("其他")) {
            list.add("其他")
        }
        list.distinct()
    }

    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                text = stringResource(R.string.category_dialog_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${transaction.note.ifBlank { stringResource(R.string.unknown_merchant) }} · RM ${String.format("%.2f", transaction.amount)}",
                fontSize = 13.sp,
                color = colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Category Grid
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                allCategories.chunked(4).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { catName ->
                            val isSelected = catName == selectedCat
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) colorScheme.primaryContainer else colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) colorScheme.primary else colorScheme.outline
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { selectedCat = catName }
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    CategoryIconBadge(
                                        category = catName,
                                        size = 34.dp,
                                        iconSize = 18.dp,
                                        selected = isSelected
                                    )
                                    Spacer(modifier = Modifier.height(5.dp))
                                    Text(
                                        text = CategoryUiHelper.getLocalizedCategoryName(context, catName),
                                        fontSize = 11.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) colorScheme.primary else colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (rowItems.size < 4) {
                            repeat(4 - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = { onConfirmCategory(selectedCat) },
                colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(stringResource(R.string.btn_save_category), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

// =============================================================================
// U3: 待整理全量列表与待确认转账审查抽屉 (Uncategorized Review Bottom Sheet)
// =============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UncategorizedReviewBottomSheet(
    items: List<UncategorizedItem>,
    onDismiss: () -> Unit,
    onSelectForCategorize: (TransactionItem) -> Unit,
    onResolvePending: (Long, String) -> Unit // pendingId, action ("confirm" | "ignore" | "transfer")
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.uncategorized_sheet_title, items.size),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.uncategorized_sheet_desc),
                        fontSize = 12.sp,
                        color = ledgerColors.textMuted
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (items.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircleOutline,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = stringResource(R.string.uncategorized_inbox_zero).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), ""),
                        color = ledgerColors.textMuted,
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items, key = { "${it.sourceType}_${it.id}" }) { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        if (item.reviewReason == "suspected_duplicate" || item.suspectedDuplicateId != null) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = ledgerColors.warningBg,
                                                border = BorderStroke(1.dp, ledgerColors.warningBorder),
                                                modifier = Modifier.padding(bottom = 4.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ledgerColors.warning, modifier = Modifier.size(12.dp))
                                                    Spacer(modifier = Modifier.width(3.dp))
                                                    Text(
                                                        text = stringResource(R.string.pending_reason_duplicate).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), ""),
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = ledgerColors.warning
                                                    )
                                                }
                                            }
                                        } else if (item.reviewReason == "unmatched_account") {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = ledgerColors.infoBg,
                                                border = BorderStroke(1.dp, ledgerColors.infoBorder),
                                                modifier = Modifier.padding(bottom = 4.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Icon(Icons.Rounded.AccountBalance, contentDescription = null, tint = ledgerColors.info, modifier = Modifier.size(12.dp))
                                                    Spacer(modifier = Modifier.width(3.dp))
                                                    Text(
                                                        text = stringResource(R.string.pending_reason_account).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), ""),
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = ledgerColors.info
                                                    )
                                                }
                                            }
                                        }

                                        Text(
                                            text = item.note.ifBlank { if (item.isPendingOnHold) stringResource(R.string.pending_hold_title) else stringResource(R.string.unnamed_expense) },
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "${item.date} · ${if (item.isPendingOnHold) stringResource(R.string.pending_transfer_status) else CategoryUiHelper.getLocalizedCategoryName(context, item.category)}",
                                            fontSize = 12.sp,
                                            color = if (item.isPendingOnHold) ledgerColors.warning else ledgerColors.textMuted
                                        )
                                    }
                                    Text(
                                        text = "RM ${String.format(Locale.US, "%,.2f", item.amount)}",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = if (item.isPendingOnHold) ledgerColors.warning else ledgerColors.expense
                                    )
                                }

                                if (item.suspectedDuplicateId != null || item.reviewReason == "suspected_duplicate") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = colorScheme.surfaceVariant,
                                        border = BorderStroke(1.dp, colorScheme.outline),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(8.dp)) {
                                            val dupAmtStr = item.suspectedDuplicateAmount?.let { String.format(Locale.US, "%.2f", it) } ?: String.format(Locale.US, "%.2f", item.amount)
                                            val dupNoteStr = item.suspectedDuplicateNote?.ifBlank { "交易" } ?: "交易"
                                            Text(
                                                text = stringResource(R.string.pending_ref_tx, item.suspectedDuplicateId ?: 0L, dupNoteStr, dupAmtStr),
                                                fontSize = 11.sp,
                                                color = colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                if (item.isPendingOnHold || item.sourceType == "pending") {
                                    if (item.reviewReason == "suspected_duplicate" || item.suspectedDuplicateId != null) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Button(
                                                onClick = { onResolvePending(item.id, "merge") },
                                                modifier = Modifier.weight(1f).height(42.dp),
                                                shape = RoundedCornerShape(10.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid),
                                                contentPadding = PaddingValues(horizontal = 6.dp)
                                            ) {
                                                Icon(Icons.Rounded.Merge, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(stringResource(R.string.pending_btn_merge).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), ""), fontSize = 12.sp, color = Color.White)
                                            }
                                            OutlinedButton(
                                                onClick = { onResolvePending(item.id, "mark-not-duplicate") },
                                                modifier = Modifier.weight(1f).height(42.dp),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 6.dp)
                                            ) {
                                                Icon(Icons.Rounded.Check, contentDescription = null, tint = colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(stringResource(R.string.pending_btn_not_duplicate).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), ""), fontSize = 12.sp, color = colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    } else {
                                        Row(
                                            verticalAlignment = Alignment.Top,
                                            modifier = Modifier.padding(bottom = 8.dp)
                                        ) {
                                            Icon(Icons.Rounded.Info, contentDescription = null, tint = ledgerColors.textMuted, modifier = Modifier.size(14.dp).padding(top = 1.dp))
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = stringResource(R.string.pending_hold_help).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), ""),
                                                fontSize = 11.sp,
                                                color = ledgerColors.textMuted,
                                                lineHeight = 15.sp
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Button(
                                                onClick = { onResolvePending(item.id, "confirm") },
                                                modifier = Modifier.weight(1f).height(48.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = IncomeGreen),
                                                contentPadding = PaddingValues(horizontal = 4.dp)
                                            ) {
                                                Text(stringResource(R.string.btn_record_expense), fontSize = 12.sp, color = Color.White)
                                            }
                                            OutlinedButton(
                                                onClick = { onResolvePending(item.id, "ignore") },
                                                modifier = Modifier.weight(1f).height(48.dp),
                                                contentPadding = PaddingValues(horizontal = 4.dp)
                                            ) {
                                                Text(stringResource(R.string.btn_self_transfer), fontSize = 12.sp, color = colorScheme.onSurfaceVariant)
                                            }
                                            OutlinedButton(
                                                onClick = { onResolvePending(item.id, "transfer") },
                                                modifier = Modifier.weight(1f).height(48.dp),
                                                contentPadding = PaddingValues(horizontal = 4.dp)
                                            ) {
                                                Text(stringResource(R.string.btn_internal_allocate), fontSize = 12.sp, color = colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            onSelectForCategorize(
                                                TransactionItem(
                                                    id = item.id,
                                                    date = item.date,
                                                    type = "expense",
                                                    category = item.category,
                                                    amount = item.amount,
                                                    note = item.note,
                                                    source = "inbox_review"
                                                )
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth().height(42.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid),
                                        contentPadding = PaddingValues(0.dp)
                                    ) {
                                        Icon(Icons.Rounded.Category, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.btn_select_category).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), ""), fontSize = 13.sp, color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
