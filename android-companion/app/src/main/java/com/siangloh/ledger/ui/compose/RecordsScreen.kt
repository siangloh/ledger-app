package com.siangloh.ledger.ui.compose

import android.app.DatePickerDialog
import android.content.Context
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.R
import com.siangloh.ledger.NetworkHelper
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.LocalDataStore
import com.siangloh.ledger.data.LocalLedgerRepository
import com.siangloh.ledger.data.NativeLedgerApi
import com.siangloh.ledger.data.TransactionRecord
import com.siangloh.ledger.data.SavedFilterRecord
import com.siangloh.ledger.data.AccountRecord
import com.siangloh.ledger.data.FixedSavingsRecord
import com.siangloh.ledger.data.AndroidSavingsGoal
import com.siangloh.ledger.data.AndroidSavingsGoalStore
import com.siangloh.ledger.data.AndroidTripStore
import com.siangloh.ledger.data.entities.PendingTransaction
import com.siangloh.ledger.sync.SyncWorker
import com.siangloh.ledger.ui.compose.components.BrandIcon
import com.siangloh.ledger.ui.compose.components.RecordsSkeletonList
import com.siangloh.ledger.ui.compose.components.SourceBrandBadge
import com.siangloh.ledger.ui.compose.components.SourceBrandBadgeHelper
import com.siangloh.ledger.ui.compose.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import com.siangloh.ledger.ui.compose.components.AppToastManager
import com.siangloh.ledger.ui.compose.components.LedgerMotion

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun RecordsScreen(
    onNavigateToAdd: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedType by rememberSaveable { mutableStateOf("all") } // 'all', 'expense', 'income', 'transfer'
    var selectedMonth by rememberSaveable {
        mutableStateOf(SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date()))
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var debouncedSearchQuery by rememberSaveable { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var currentPage by remember { mutableStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var transactions by remember { mutableStateOf<List<TransactionRecord>>(emptyList()) }
    var hasLoadedOnce by remember { mutableStateOf(false) }
    var undoRestoreVersion by remember { mutableIntStateOf(0) }
    var monthSlideDir by remember { mutableIntStateOf(1) }
    var pendingTransactions by remember { mutableStateOf<List<PendingTransaction>>(emptyList()) }
    var isSyncingPending by remember { mutableStateOf(false) }
    var totalCount by remember { mutableStateOf(0) }
    var editingTx by remember { mutableStateOf<TransactionRecord?>(null) }
    var showDeleteConfirm by remember { mutableStateOf<TransactionRecord?>(null) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    // 长按多选与批量编辑状态
    var selectedTxIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val isSelectionMode = selectedTxIds.isNotEmpty()
    var showBatchCategoryDialog by remember { mutableStateOf(false) }
    var showBatchAccountDialog by remember { mutableStateOf(false) }
    var showBatchDateDialog by remember { mutableStateOf(false) }
    var showBatchTagDialog by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var isBatchRunning by remember { mutableStateOf(false) }

    BackHandler(enabled = isSelectionMode) {
        selectedTxIds = emptySet()
    }

    // 当流水列表被后台同步或筛选重置时，自动剔除已不在当前列表中的选中项，避免误删隐藏页记录
    LaunchedEffect(transactions) {
        if (selectedTxIds.isNotEmpty()) {
            val ids = transactions.map { it.id }.toSet()
            val pruned = selectedTxIds.filter { it in ids }.toSet()
            if (pruned.size != selectedTxIds.size) {
                selectedTxIds = pruned
            }
        }
    }

    // 筛选预设与多维度高级筛选状态
    var savedFilters by remember { mutableStateOf<List<SavedFilterRecord>>(emptyList()) }
    var activeFilterId by rememberSaveable { mutableStateOf<Int?>(null) }
    var filterCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var filterAccountId by rememberSaveable { mutableStateOf<Int?>(null) }
    var filterMinAmount by rememberSaveable { mutableStateOf<Double?>(null) }
    var filterMaxAmount by rememberSaveable { mutableStateOf<Double?>(null) }
    var filterStartDate by rememberSaveable { mutableStateOf<String?>(null) }
    var filterEndDate by rememberSaveable { mutableStateOf<String?>(null) }
    var filterSource by rememberSaveable { mutableStateOf<String?>(null) }
    var filterChannel by rememberSaveable { mutableStateOf<String?>(null) }
    var showAdvancedFilterSheet by remember { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var availableCategories by remember { mutableStateOf<List<String>>(emptyList()) }
    var availableCategoryTypes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var availableAccounts by remember { mutableStateOf<List<AccountRecord>>(emptyList()) }

    fun loadFilterOptions() {
        scope.launch {
            NativeLedgerApi.getSavedFilters(context).onSuccess {
                savedFilters = it
            }
            NativeLedgerApi.getCategories(context).onSuccess { catRes ->
                val all = (catRes.expenses.map { it.name } + catRes.incomes.map { it.name } + catRes.savings.map { it.name }).distinct()
                availableCategories = all
                availableCategoryTypes = buildMap {
                    catRes.expenses.forEach { put(it.name, "expense") }
                    catRes.incomes.forEach { putIfAbsent(it.name, "income") }
                    catRes.savings.forEach { putIfAbsent(it.name, "savings") }
                }
            }
            NativeLedgerApi.getAccounts(context).onSuccess { accRes ->
                availableAccounts = accRes.accounts
            }
        }
    }

    LaunchedEffect(Unit) {
        loadFilterOptions()
    }

    // 搜索 300ms 防抖，空内容即时响应，避免每次击键都向服务器发起高频无效请求
    LaunchedEffect(searchQuery) {
        if (searchQuery.isBlank()) {
            debouncedSearchQuery = ""
        } else {
            kotlinx.coroutines.delay(300)
            debouncedSearchQuery = searchQuery
        }
    }

    fun loadPending() {
        scope.launch {
            try {
                val db = AppDatabase.getInstance(context)
                val list = withContext(Dispatchers.IO) {
                    db.pendingTransactionDao().getAllLocalTransactions()
                }
                pendingTransactions = list
            } catch (e: Exception) {
                Log.d("RecordsScreen", "Failed to load pending transactions: ${e.message}", e)
            }
        }
    }


    fun prefetchAdjacentMonths(monthStr: String, type: String) {
        scope.launch(Dispatchers.IO) {
            try {
                val prevMonth = shiftMonthString(monthStr, -1)
                val nextMonth = shiftMonthString(monthStr, 1)
                for (targetMonth in listOf(prevMonth, nextMonth)) {
                    val existingCache = LocalDataStore.getRecords(context, targetMonth, type, "", 1)
                    if (existingCache.isNullOrBlank()) {
                        NativeLedgerApi.getTransactions(
                            context = context,
                            type = type,
                            month = targetMonth,
                            page = 1,
                            limit = 50
                        )
                    }
                }
            } catch (e: Exception) {
                Log.d("RecordsScreen", "Prefetch adjacent months failed: ${e.message}", e)
            }
        }
    }

    fun loadData(resetPage: Boolean = true, forceRefresh: Boolean = false) {
        val targetPage = if (resetPage) 1 else (currentPage + 1)
        val effMonth = if (filterStartDate.isNullOrBlank() && filterEndDate.isNullOrBlank()) selectedMonth else null
        val todayMonthStr = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())
        val isFutureMonth = effMonth != null && effMonth > todayMonthStr

        // 1. 未来空月份：0ms 秒开呈现空流水占位，绝不请求网络（除非用户强制刷新）
        if (isFutureMonth) {
            transactions = emptyList()
            totalCount = 0
            hasMore = false
            hasLoadedOnce = true
            isLoading = false
            loadPending()
            if (!forceRefresh) return
        }

        if (resetPage) {
            if (!hasLoadedOnce) {
                isLoading = true
            }
            loadPending()
        } else {
            isLoadingMore = true
        }
        loadJob?.cancel()
        loadJob = scope.launch {
            if (resetPage) {
                val isSimpleMonthQuery = targetPage == 1 && effMonth != null && filterCategory == null && filterAccountId == null && filterMinAmount == null && filterMaxAmount == null && filterSource == null && filterChannel == null
                val cachedPage = if (isSimpleMonthQuery) {
                    withContext(Dispatchers.IO) {
                        val cachedJson = LocalDataStore.getRecords(context, effMonth, selectedType, debouncedSearchQuery, 1)
                        if (!cachedJson.isNullOrBlank()) {
                            try {
                                NativeLedgerApi.parseTransactionsPageJson(JSONObject(cachedJson))
                            } catch (e: Exception) {
                                Log.w("RecordsScreen", "Failed to parse cached records snapshot", e)
                                null
                            }
                        } else null
                    }
                } else null

                if (cachedPage != null) {
                    transactions = cachedPage.items
                    totalCount = cachedPage.totalCount
                    hasMore = cachedPage.hasMore
                    hasLoadedOnce = true
                    isLoading = false
                    // 核心：若非强制刷新，只要本地有快照（或在 5 分钟新鲜期内），直接消费本地存储，严禁发起网络请求！
                    if (!forceRefresh) {
                        return@launch
                    }
                } else if (!hasLoadedOnce) {
                    transactions = emptyList()
                    isLoading = true
                }
            }
            val res = NativeLedgerApi.getTransactions(
                context = context,
                type = selectedType,
                month = effMonth,
                category = filterCategory,
                search = debouncedSearchQuery,
                accountId = filterAccountId,
                startDate = filterStartDate,
                endDate = filterEndDate,
                minAmount = filterMinAmount,
                maxAmount = filterMaxAmount,
                source = filterSource,
                channel = filterChannel,
                page = targetPage,
                limit = 50,
                forceRefresh = forceRefresh
            )
            hasLoadedOnce = true
            isLoading = false
            isLoadingMore = false
            res.onSuccess { page ->
                currentPage = targetPage
                if (resetPage) {
                    transactions = page.items
                    if (targetPage == 1 && effMonth != null && filterStartDate.isNullOrBlank() && filterEndDate.isNullOrBlank()) {
                        prefetchAdjacentMonths(effMonth, selectedType)
                    }
                } else {
                    val existingIds = transactions.map { it.id }.toSet()
                    val newItems = page.items.filter { it.id !in existingIds }
                    transactions = transactions + newItems
                }
                totalCount = page.totalCount
                hasMore = page.hasMore
            }.onFailure { err ->
                if (err !is kotlinx.coroutines.CancellationException) {
                    if (!isFutureMonth) {
                        AppToastManager.show(context.getString(R.string.records_load_failed_fmt, err.message ?: ""))
                    }
                }
            }
        }
    }

    // 监听后台定期全量同步广播 (DATA_SYNCED) 与同步队列完成广播 (SYNC_COMPLETED)，实时静默刷新离线队列与流水明细
    DisposableEffect(selectedMonth, selectedType, debouncedSearchQuery) {
        val filter = android.content.IntentFilter().apply {
            addAction("com.siangloh.ledger.SYNC_COMPLETED")
            addAction("com.siangloh.ledger.DATA_SYNCED")
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
                loadPending()
                loadFilterOptions()
                loadData(resetPage = true, forceRefresh = true)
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
            } catch (e: Exception) {
                Log.d("RecordsScreen", "Sync receiver already unregistered: ${e.message}", e)
            }
        }
    }

    fun applySavedFilter(sf: SavedFilterRecord) {
        try {
            val json = JSONObject(sf.criteriaJson)
            activeFilterId = sf.id
            if (json.has("type")) {
                selectedType = json.optString("type", "all")
            }
            if (json.has("category")) {
                val cat = json.optString("category")
                filterCategory = if (cat.isNotBlank() && cat != "all" && cat != "全部") cat else null
            } else {
                filterCategory = null
            }
            if (json.has("account_id")) {
                val aid = json.optInt("account_id")
                filterAccountId = if (aid > 0) aid else null
            } else {
                filterAccountId = null
            }
            if (json.has("min_amount")) {
                val min = json.optDouble("min_amount")
                filterMinAmount = if (!min.isNaN() && min >= 0) min else null
            } else {
                filterMinAmount = null
            }
            if (json.has("max_amount")) {
                val max = json.optDouble("max_amount")
                filterMaxAmount = if (!max.isNaN() && max > 0) max else null
            } else {
                filterMaxAmount = null
            }
            if (json.has("source")) {
                val src = json.optString("source")
                filterSource = if (src.isNotBlank() && src != "all") src else null
            } else {
                filterSource = null
            }
            if (json.has("channel")) {
                val ch = json.optString("channel")
                filterChannel = if (ch.isNotBlank() && ch != "all") ch else null
            } else {
                filterChannel = null
            }
            if (json.has("q")) {
                searchQuery = json.optString("q")
            } else if (json.has("search")) {
                searchQuery = json.optString("search")
            }
            if (json.has("date_range")) {
                val dr = json.optString("date_range")
                if (dr == "this_month") {
                    selectedMonth = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())
                    filterStartDate = null
                    filterEndDate = null
                } else if (dr == "last_month") {
                    val cal = Calendar.getInstance()
                    cal.add(Calendar.MONTH, -1)
                    selectedMonth = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(cal.time)
                    filterStartDate = null
                    filterEndDate = null
                }
            }
        } catch (e: Exception) {
            Log.d("RecordsScreen", "Failed to apply saved filter criteria: ${e.message}", e)
        }
    }

    LaunchedEffect(selectedType, selectedMonth, debouncedSearchQuery, filterCategory, filterAccountId, filterMinAmount, filterMaxAmount, filterStartDate, filterEndDate, filterSource, filterChannel) {
        selectedTxIds = emptySet()
        loadData(resetPage = true)
    }


    suspend fun adjustSavingsGoalsForTransactions(
        records: List<TransactionRecord>,
        isRestore: Boolean
    ) {
        val goalLinked = records.mapNotNull { tx ->
            if (tx.type != "expense" || tx.amount <= 0.0 || !LocalLedgerRepository.isFromSavings(tx.tags)) {
                return@mapNotNull null
            }
            val goalName = LocalLedgerRepository.extractSavingsGoalName(tx.tags) ?: return@mapNotNull null
            goalName to tx.amount
        }
        if (goalLinked.isEmpty()) return

        withContext(Dispatchers.IO) {
            try {
                val goals = AndroidSavingsGoalStore.getGoals(context)
                var changed = false
                for ((goalName, amount) in goalLinked) {
                    val matchedGoal = goals.firstOrNull { it.name.equals(goalName, ignoreCase = true) }
                    if (matchedGoal != null) {
                        val delta = if (isRestore) -amount else amount
                        AndroidSavingsGoalStore.adjustAmount(context, matchedGoal.id, delta)
                        changed = true
                    }
                }
                if (changed) {
                    AndroidSavingsGoalStore.syncWithServer(context)
                }
            } catch (e: Exception) {
                Log.w(
                    "RecordsScreen",
                    "Failed to ${if (isRestore) "re-deduct" else "refund"} savings goal(s): ${e.message}",
                    e
                )
            }
        }
    }

    fun performSingleDelete(
        toDelete: TransactionRecord,
        onComplete: () -> Unit = {},
        onFailure: () -> Unit = {}
    ) {
        scope.launch {
            val res = try {
                NativeLedgerApi.deleteTransaction(context, toDelete.id)
            } finally {
                onComplete()
            }
            res.onSuccess {
                adjustSavingsGoalsForTransactions(listOf(toDelete), isRestore = false)
                loadFilterOptions()
                loadData()
                val noteOrCat = toDelete.note.ifBlank { toDelete.category }
                val locNoteOrCat = CategoryUiHelper.getLocalizedNote(context, noteOrCat)
                    .ifBlank { CategoryUiHelper.getLocalizedCategoryName(context, noteOrCat) }
                val snackResult = snackbarHostState.showSnackbar(
                    message = context.getString(R.string.records_tx_deleted_fmt, locNoteOrCat),
                    actionLabel = context.getString(R.string.notif_action_undo),
                    duration = SnackbarDuration.Long
                )
                if (snackResult == SnackbarResult.ActionPerformed) {
                    val restoreRes = NativeLedgerApi.restoreTransaction(context, toDelete)
                    if (restoreRes.isSuccess) {
                        adjustSavingsGoalsForTransactions(listOf(toDelete), isRestore = true)
                        undoRestoreVersion++
                        AppToastManager.show(context.getString(R.string.records_tx_restored))
                        loadFilterOptions()
                        loadData()
                    } else {
                        val err = restoreRes.exceptionOrNull()
                        Log.w("RecordsScreen", "restoreTransaction failed: ${err?.message}", err)
                        AppToastManager.show(context.getString(R.string.records_tx_restore_failed_fmt, err?.message ?: ""))
                    }
                }
            }.onFailure { err ->
                Log.w("RecordsScreen", "deleteTransaction failed: ${err.message}", err)
                onFailure()
                AppToastManager.show("${context.getString(R.string.common_failed)}: ${err.message}")
            }
        }
    }

    val ledgerColors = LocalLedgerColors.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    actionColor = if (ledgerColors.isDark) Teal700 else Emerald400,
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        bottomBar = {
            AnimatedVisibility(
                visible = isSelectionMode,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (ledgerColors.isDark) MaterialTheme.colorScheme.surfaceContainerHighest else Slate900,
                    border = if (ledgerColors.isDark) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    if (isBatchRunning) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RecordsBatchActionButton(
                                icon = Icons.Default.Category,
                                label = stringResource(R.string.records_batch_change_category),
                                tint = Color.White,
                                onClick = {
                                    val hasCategorizable = transactions.any { it.id in selectedTxIds && it.type != "transfer" }
                                    if (!hasCategorizable) {
                                        AppToastManager.show(context.getString(R.string.records_empty))
                                    } else {
                                        showBatchCategoryDialog = true
                                    }
                                }
                            )
                            RecordsBatchActionButton(
                                icon = Icons.Default.AccountBalanceWallet,
                                label = stringResource(R.string.records_batch_change_account),
                                tint = Color.White,
                                onClick = { showBatchAccountDialog = true }
                            )
                            RecordsBatchActionButton(
                                icon = Icons.Default.CalendarToday,
                                label = stringResource(R.string.records_batch_change_date),
                                tint = Color.White,
                                onClick = { showBatchDateDialog = true }
                            )
                            RecordsBatchActionButton(
                                icon = Icons.Default.Label,
                                label = stringResource(R.string.records_batch_add_tag),
                                tint = Color.White,
                                onClick = { showBatchTagDialog = true }
                            )
                            RecordsBatchActionButton(
                                icon = Icons.Default.Delete,
                                label = stringResource(R.string.records_batch_delete),
                                tint = Color(0xFFFB7185),
                                onClick = { showBatchDeleteConfirm = true }
                            )
                        }
                    }
                }
            }
        },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                // 顶部标题与快速记账（多选模式下切换为批量选择顶栏）
                AnimatedContent(
                    targetState = isSelectionMode,
                    transitionSpec = {
                        (fadeIn(tween(LedgerMotion.DurationFast)) +
                            slideInVertically(tween(LedgerMotion.DurationStandard, easing = LedgerMotion.StandardEasing)) {
                                if (targetState) -it / 3 else it / 3
                            }).togetherWith(
                            fadeOut(tween(LedgerMotion.DurationExitFast)) +
                                slideOutVertically(tween(LedgerMotion.DurationExitStandard, easing = LedgerMotion.StandardEasing)) {
                                    if (targetState) it / 3 else -it / 3
                                }
                        )
                    },
                    label = "recordsTopHeader"
                ) { selectionActive ->
                    if (selectionActive) {
                        val visibleIds = remember(transactions) { transactions.map { it.id }.toSet() }
                        val allSelected = visibleIds.isNotEmpty() && visibleIds.all { it in selectedTxIds }
                        val selectedTotalAmount = remember(transactions, selectedTxIds) {
                            transactions.filter { it.id in selectedTxIds }.sumOf { it.amount }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                IconButton(
                                    onClick = { selectedTxIds = emptySet() },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.common_cancel),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        R.string.records_batch_selected_with_total_fmt,
                                        selectedTxIds.size,
                                        String.format(Locale.US, "%.2f", selectedTotalAmount)
                                    ),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = {
                                    selectedTxIds = if (allSelected) emptySet() else visibleIds
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        if (allSelected) R.string.records_batch_deselect_all
                                        else R.string.records_batch_select_all
                                    ),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.records_title),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            IconButton(
                                onClick = onNavigateToAdd,
                                modifier = Modifier
                                    .size(36.dp)
                                    .background(ledgerColors.brandSolid, CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = stringResource(R.string.nav_add),
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 月份切换控件
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            monthSlideDir = -1
                            selectedMonth = shiftMonthString(selectedMonth, -1)
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ChevronLeft,
                            contentDescription = stringResource(R.string.prev_month),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        AnimatedContent(
                            targetState = selectedMonth,
                            transitionSpec = {
                                LedgerMotion.periodLabelTransition(monthSlideDir)
                            },
                            label = "recordsMonthSlide"
                        ) { targetMonth ->
                            Text(
                                text = formatDisplayMonth(targetMonth, context),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            monthSlideDir = 1
                            selectedMonth = shiftMonthString(selectedMonth, 1)
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = stringResource(R.string.next_month),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 搜索输入框与高级筛选按钮
                val activeFilterCount = (if (filterCategory != null) 1 else 0) +
                        (if (filterAccountId != null) 1 else 0) +
                        (if (filterMinAmount != null || filterMaxAmount != null) 1 else 0) +
                        (if (filterStartDate != null || filterEndDate != null) 1 else 0) +
                        (if (filterSource != null) 1 else 0) +
                        (if (filterChannel != null) 1 else 0)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.search_records_placeholder), fontSize = 13.sp, color = ledgerColors.textMuted) },
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null, tint = ledgerColors.textMuted, modifier = Modifier.size(18.dp))
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(20.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_cancel), tint = ledgerColors.textMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
                        colors = ledgerInputColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    )

                    Box {
                        IconButton(
                            onClick = { showAdvancedFilterSheet = true },
                            modifier = Modifier
                                .size(48.dp)
                                .background(if (activeFilterCount > 0) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                        ) {
                            Icon(
                                imageVector = Icons.Default.FilterList,
                                contentDescription = stringResource(R.string.filter_btn),
                                tint = if (activeFilterCount > 0) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        if (activeFilterCount > 0) {
                            Surface(
                                shape = CircleShape,
                                color = Rose500,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 2.dp, y = (-2).dp)
                                    .size(18.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = activeFilterCount.toString(),
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 快捷预设芯片滚动栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isAllPreset = activeFilterId == null && activeFilterCount == 0 && selectedType == "all" && debouncedSearchQuery.isEmpty()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isAllPreset) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .height(30.dp)
                            .clickable {
                                activeFilterId = null
                                filterCategory = null
                                filterAccountId = null
                                filterMinAmount = null
                                filterMaxAmount = null
                                filterStartDate = null
                                filterEndDate = null
                                filterSource = null
                                filterChannel = null
                                selectedType = "all"
                                searchQuery = ""
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Text(
                                text = stringResource(R.string.filter_all),
                                fontSize = 12.sp,
                                fontWeight = if (isAllPreset) FontWeight.Bold else FontWeight.Medium,
                                color = if (isAllPreset) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    savedFilters.filter { it.isPinned }.forEach { sf ->
                        val isSelected = activeFilterId == sf.id
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .height(30.dp)
                                .clickable {
                                    if (isSelected) {
                                        activeFilterId = null
                                        filterCategory = null
                                        filterAccountId = null
                                        filterMinAmount = null
                                        filterMaxAmount = null
                                        filterStartDate = null
                                        filterEndDate = null
                                        filterSource = null
                                        filterChannel = null
                                        selectedType = "all"
                                    } else {
                                        applySavedFilter(sf)
                                    }
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp)
                            ) {
                                Text("📌", fontSize = 10.sp)
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = sf.name,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // 存为预设按钮
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .height(30.dp)
                            .clickable { showSavePresetDialog = true }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = stringResource(R.string.filter_save_as_preset),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 类型切换分段胶囊栏（带弹性滑动指示器动画）
                val types = listOf(
                    "all" to stringResource(R.string.type_all),
                    "expense" to stringResource(R.string.type_expense),
                    "income" to stringResource(R.string.type_income),
                    "transfer" to stringResource(R.string.type_transfer)
                )
                val selectedTypeIdx = types.indexOfFirst { it.first == selectedType }.coerceAtLeast(0)
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp))
                        .padding(3.dp)
                ) {
                    val tabWidth = maxWidth / types.size
                    val indicatorOffset by animateDpAsState(
                        targetValue = tabWidth * selectedTypeIdx,
                        animationSpec = LedgerMotion.PillSpring,
                        label = "recordsTypeIndicatorOffset"
                    )
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = ledgerColors.brandSolid,
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .width(tabWidth)
                            .fillMaxHeight()
                            .offset(x = indicatorOffset)
                    ) {}

                    Row(modifier = Modifier.fillMaxSize()) {
                        types.forEach { (typeKey, typeLabel) ->
                            val isSelected = selectedType == typeKey
                            val labelColor by animateColorAsState(
                                targetValue = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                animationSpec = tween(180),
                                label = "recordsTypeTextColor"
                            )
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(11.dp))
                                    .clickable { selectedType = typeKey }
                            ) {
                                Text(
                                    text = typeLabel,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = labelColor,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // 激活的过滤项微标签 (可一键移除)
                if (filterCategory != null || filterAccountId != null || filterMinAmount != null || filterMaxAmount != null || filterSource != null || filterChannel != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        filterSource?.let { src ->
                            val srcLabel = when (src) {
                                "notification" -> stringResource(R.string.source_label_notification)
                                "manual" -> stringResource(R.string.source_label_manual)
                                "import" -> stringResource(R.string.source_label_import)
                                "api" -> stringResource(R.string.source_label_api)
                                "nlp" -> stringResource(R.string.source_label_nlp)
                                "recurring" -> stringResource(R.string.source_label_recurring)
                                "split_bill" -> stringResource(R.string.source_label_split_bill)
                                "reconciliation" -> stringResource(R.string.source_label_reconciliation)
                                "unknown" -> stringResource(R.string.source_label_unknown)
                                else -> src
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.clickable {
                                    filterSource = null
                                    filterChannel = null
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(stringResource(R.string.records_source_prefix, srcLabel), fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                        filterChannel?.let { ch ->
                            val chLabel = when (ch) {
                                "maybank" -> "Maybank"
                                "tng" -> "Touch 'n Go"
                                "grab" -> "Grab"
                                "public_bank" -> "Public Bank"
                                "gxbank" -> "GXBank"
                                "moomoo" -> "Moomoo"
                                "shopee" -> "ShopeePay"
                                "bank_card" -> stringResource(R.string.records_channel_bank_card)
                                "generic" -> stringResource(R.string.records_channel_generic)
                                else -> ch
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.clickable { filterChannel = null }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(stringResource(R.string.records_channel_prefix, chLabel), fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                        filterCategory?.let { cat ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.clickable { filterCategory = null }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(stringResource(R.string.records_category_prefix, CategoryUiHelper.getLocalizedCategoryName(context, cat)), fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                        filterAccountId?.let { aid ->
                            val rawAccName = availableAccounts.find { it.id == aid }?.name ?: "#$aid"
                            val accName = CategoryUiHelper.getLocalizedAccountName(context, rawAccName)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.clickable { filterAccountId = null }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(stringResource(R.string.records_account_prefix, accName), fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                        if (filterMinAmount != null || filterMaxAmount != null) {
                            val amtRange = (filterMinAmount?.let { "≥$it" } ?: "") +
                                    (if (filterMinAmount != null && filterMaxAmount != null) " ~ " else "") +
                                    (filterMaxAmount?.let { "≤$it" } ?: "")
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.clickable {
                                    filterMinAmount = null
                                    filterMaxAmount = null
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(stringResource(R.string.records_amount_prefix, amtRange), fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                    }
                }

            }
        }
    ) { paddingVals ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingVals)
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (!hasLoadedOnce && isLoading && transactions.isEmpty() && pendingTransactions.isEmpty()) {
                RecordsSkeletonList()
            } else if (transactions.isEmpty() && pendingTransactions.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = androidx.compose.material.icons.Icons.Rounded.Inbox,
                                contentDescription = null,
                                tint = ledgerColors.textMuted,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.records_empty_title),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.records_empty_desc),
                        fontSize = 12.sp,
                        color = ledgerColors.textMuted,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onNavigateToAdd,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ledgerColors.brandSolid,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.records_add_tx_btn), fontSize = 13.sp)
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (pendingTransactions.isNotEmpty()) {
                        item(key = "pending_header") {
                            val failedCount = pendingTransactions.count { it.sync_status == "failed" }
                            val pendingCount = pendingTransactions.count { it.sync_status == "pending" }
                            val localCount = pendingTransactions.count { it.sync_status == "local_only" }
                            val hasFailures = failedCount > 0

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (hasFailures) ledgerColors.expenseBg else ledgerColors.warningBg,
                                border = BorderStroke(1.dp, if (hasFailures) ledgerColors.expenseBorder else ledgerColors.warningBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = if (hasFailures) androidx.compose.material.icons.Icons.Rounded.WarningAmber else androidx.compose.material.icons.Icons.Rounded.CloudUpload,
                                                contentDescription = null,
                                                tint = if (hasFailures) ledgerColors.expense else ledgerColors.warning,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column {
                                                val anomalyText = stringResource(R.string.records_sync_anomaly_fmt, failedCount, pendingCount)
                                                val localText = if (localCount > 0) stringResource(R.string.records_offline_local_fmt, localCount) else ""
                                                val offlineText = stringResource(R.string.records_offline_queue_fmt, pendingCount, localText)
                                                Text(
                                                    text = if (hasFailures) anomalyText else offlineText,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (hasFailures) ledgerColors.expense else ledgerColors.warning
                                                )
                                                Text(
                                                    text = if (hasFailures) stringResource(R.string.records_sync_anomaly_hint) else stringResource(R.string.records_offline_queue_hint),
                                                    fontSize = 11.sp,
                                                    color = ledgerColors.textMuted
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Button(
                                            onClick = {
                                                isSyncingPending = true
                                                scope.launch {
                                                    val db = AppDatabase.getInstance(context)
                                                    withContext(Dispatchers.IO) {
                                                        db.pendingTransactionDao().resetAllFailedToPending()
                                                    }
                                                    val syncable = withContext(Dispatchers.IO) {
                                                        db.pendingTransactionDao().getSyncableTransactions()
                                                    }
                                                    NetworkHelper.syncPendingTransactionsDetailed(syncable, context) { success, syncedIds, failedErrors ->
                                                        scope.launch {
                                                            withContext(Dispatchers.IO) {
                                                                if (syncedIds.isNotEmpty()) {
                                                                    db.pendingTransactionDao().markAsSynced(syncedIds)
                                                                    db.pendingTransactionDao().deleteSynced()
                                                                }
                                                                failedErrors.forEach { (fid, ferr) ->
                                                                    db.pendingTransactionDao().markAsFailed(fid, ferr)
                                                                }
                                                            }
                                                            isSyncingPending = false
                                                            loadPending()
                                                            loadData(resetPage = true)
                                                        }
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (hasFailures) Rose500 else Amber600,
                                                contentColor = Color.White
                                            ),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            modifier = Modifier.height(48.dp),
                                            enabled = !isSyncingPending
                                        ) {
                                            if (isSyncingPending) {
                                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp))
                                            } else {
                                                Text(
                                                    text = if (hasFailures) stringResource(R.string.sync_retry_btn) else stringResource(R.string.records_sync_now),
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))

                                    pendingTransactions.forEach { pt ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, if (pt.sync_status == "failed") ledgerColors.expenseBorder else MaterialTheme.colorScheme.outline),
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            val statusBadgeBg = when (pt.sync_status) {
                                                                "failed" -> ledgerColors.expenseBg
                                                                "local_only" -> MaterialTheme.colorScheme.surfaceVariant
                                                                else -> ledgerColors.warningBg
                                                            }
                                                            val statusBadgeFg = when (pt.sync_status) {
                                                                "failed" -> ledgerColors.expense
                                                                "local_only" -> MaterialTheme.colorScheme.onSurfaceVariant
                                                                else -> ledgerColors.warning
                                                            }
                                                            val statusBadgeText = when (pt.sync_status) {
                                                                "failed" -> stringResource(R.string.sync_status_failed)
                                                                "local_only" -> stringResource(R.string.sync_status_local_only)
                                                                else -> stringResource(R.string.sync_status_pending)
                                                            }
                                                            Surface(
                                                                shape = RoundedCornerShape(4.dp),
                                                                color = statusBadgeBg,
                                                                modifier = Modifier.padding(end = 6.dp)
                                                            ) {
                                                                Text(
                                                                    text = statusBadgeText,
                                                                    fontSize = 10.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = statusBadgeFg,
                                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                                                )
                                                            }
                                                            Text(
                                                                text = "${CategoryUiHelper.getLocalizedCategoryName(context, pt.category)} · ${pt.note.ifBlank { stringResource(R.string.common_offline) }}",
                                                                fontSize = 13.sp,
                                                                fontWeight = FontWeight.Medium,
                                                                color = MaterialTheme.colorScheme.onSurface,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                        Spacer(modifier = Modifier.height(2.dp))
                                                        Text(
                                                            text = "${pt.date} · ${stringResource(R.string.sync_status_local_only)}",
                                                            fontSize = 11.sp,
                                                            color = ledgerColors.textMuted
                                                        )
                                                    }
                                                    Text(
                                                        text = "${if (pt.type == "expense") "-" else "+"}RM ${String.format(Locale.US, "%.2f", pt.amount)}",
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (pt.type == "expense") MaterialTheme.colorScheme.onSurface else ledgerColors.income
                                                    )
                                                }

                                                if (pt.sync_status == "failed") {
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = stringResource(R.string.sync_failed_reason, pt.sync_error ?: stringResource(R.string.network_error_cached_simple)),
                                                            fontSize = 11.sp,
                                                            color = ledgerColors.expense,
                                                            modifier = Modifier.weight(1f),
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        OutlinedButton(
                                                            onClick = {
                                                                scope.launch {
                                                                    val db = AppDatabase.getInstance(context)
                                                                    withContext(Dispatchers.IO) {
                                                                        db.pendingTransactionDao().resetToPending(pt.id)
                                                                    }
                                                                    NetworkHelper.syncPendingTransactionsDetailed(listOf(pt), context) { success, syncedIds, failedErrors ->
                                                                        scope.launch {
                                                                            withContext(Dispatchers.IO) {
                                                                                if (syncedIds.isNotEmpty()) {
                                                                                    db.pendingTransactionDao().markAsSynced(syncedIds)
                                                                                    db.pendingTransactionDao().deleteSynced()
                                                                                }
                                                                                failedErrors.forEach { (fid, ferr) ->
                                                                                    db.pendingTransactionDao().markAsFailed(fid, ferr)
                                                                                }
                                                                            }
                                                                            loadPending()
                                                                            loadData(resetPage = true)
                                                                        }
                                                                    }
                                                                }
                                                            },
                                                            border = BorderStroke(1.dp, ledgerColors.expenseBorder),
                                                            modifier = Modifier.height(48.dp),
                                                            contentPadding = PaddingValues(horizontal = 8.dp)
                                                        ) {
                                                            Text(stringResource(R.string.common_retry), fontSize = 11.sp, color = ledgerColors.expense)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    items(transactions, key = { it.id }) { tx ->
                        val isSelected = tx.id in selectedTxIds
                        Box(modifier = Modifier.animateItemPlacement()) {
                            key(tx.id, undoRestoreVersion) {
                                val currentTx by rememberUpdatedState(tx)
                                var isDeleting by remember { mutableStateOf(false) }
                                val dismissState = rememberSwipeToDismissBoxState(
                                    confirmValueChange = { value ->
                                        if (!isSelectionMode && value == SwipeToDismissBoxValue.EndToStart && !isDeleting) {
                                            isDeleting = true
                                            performSingleDelete(
                                                toDelete = currentTx,
                                                onComplete = { isDeleting = false },
                                                onFailure = {
                                                    scope.launch {
                                                        loadData(resetPage = true, forceRefresh = true)
                                                    }
                                                }
                                            )
                                        }
                                        false
                                    }
                                )
                                SwipeToDismissBox(
                                    state = dismissState,
                                    enableDismissFromStartToEnd = false,
                                    enableDismissFromEndToStart = !isSelectionMode && !isDeleting,
                                    backgroundContent = {
                                        val bgColor by animateColorAsState(
                                            targetValue = if (dismissState.targetValue == SwipeToDismissBoxValue.EndToStart) {
                                                Rose500
                                            } else {
                                                Rose500.copy(alpha = 0.85f)
                                            },
                                            label = "swipeDeleteBg"
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(bgColor)
                                                .padding(horizontal = 20.dp),
                                            contentAlignment = Alignment.CenterEnd
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Delete,
                                                    contentDescription = stringResource(R.string.delete_tx_btn),
                                                    tint = Color.White,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Text(
                                                    text = stringResource(R.string.records_batch_delete),
                                                    color = Color.White,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    },
                                    content = {
                                        TransactionCard(
                                            tx = currentTx,
                                            isSelectionMode = isSelectionMode,
                                            isSelected = isSelected,
                                            onClick = {
                                                if (isSelectionMode) {
                                                    selectedTxIds = if (isSelected) selectedTxIds - currentTx.id else selectedTxIds + currentTx.id
                                                } else {
                                                    editingTx = currentTx
                                                }
                                            },
                                            onLongClick = {
                                                selectedTxIds = if (isSelected) selectedTxIds - currentTx.id else selectedTxIds + currentTx.id
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }
                    if (hasMore) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isLoadingMore) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = MaterialTheme.colorScheme.primary)
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            loadData(resetPage = false)
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                                        modifier = Modifier.fillMaxWidth().height(42.dp)
                                    ) {
                                        Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.records_load_more_fmt, transactions.size, totalCount), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    } else if (transactions.isNotEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.records_total_fmt, totalCount),
                                    fontSize = 12.sp,
                                    color = ledgerColors.textMuted
                                )
                            }
                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(60.dp))
                    }
                }
            }
        }
    }

    // 编辑弹窗
    editingTx?.let { tx ->
        EditTransactionBottomSheet(
            tx = tx,
            availableAccounts = availableAccounts,
            onDismiss = { editingTx = null },
            onSaveSuccess = {
                editingTx = null
                loadData()
            },
            onDeleteClick = {
                val toDelete = tx
                editingTx = null
                showDeleteConfirm = toDelete
            }
        )
    }

    // 删除二次确认弹窗
    showDeleteConfirm?.let { tx ->
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = null },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = { Text(stringResource(R.string.delete_tx_title), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface) },
            text = { Text(stringResource(R.string.delete_tx_confirm_msg, String.format(Locale.US, "%.2f", tx.amount), CategoryUiHelper.getLocalizedNote(context, tx.note).ifBlank { "-" }), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = tx
                        showDeleteConfirm = null
                        editingTx = null
                        performSingleDelete(toDelete)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Rose500, contentColor = Color.White)
                ) {
                    Text(stringResource(R.string.delete_tx_btn), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = null }) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // 批量修改分类弹窗
    if (showBatchCategoryDialog && isSelectionMode) {
        val categorizableTxs = remember(transactions, selectedTxIds) {
            transactions.filter { it.id in selectedTxIds && it.type != "transfer" }
        }
        val catList = remember(availableCategories) {
            availableCategories.ifEmpty {
                listOf("餐饮", "交通", "购物", "杂货", "居家", "娱乐", "医疗", "通讯", "人情", "其他")
            }
        }
        AlertDialog(
            onDismissRequest = { if (!isBatchRunning) showBatchCategoryDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(
                    stringResource(R.string.records_batch_category_title),
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.records_batch_category_desc_fmt, categorizableTxs.size),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        catList.forEach { cat ->
                            val locCat = CategoryUiHelper.getLocalizedCategoryName(context, cat)
                            val catType = availableCategoryTypes[cat] ?: "expense"
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isBatchRunning) {
                                        showBatchCategoryDialog = false
                                        isBatchRunning = true
                                        scope.launch {
                                            val res = NativeLedgerApi.batchUpdateCategory(
                                                context = context,
                                                txIds = categorizableTxs.map { it.id },
                                                newCategory = cat
                                            )
                                            isBatchRunning = false
                                            selectedTxIds = emptySet()
                                            res.onSuccess { updated ->
                                                if (updated > 0) {
                                                    loadData(resetPage = true, forceRefresh = true)
                                                    AppToastManager.show(context.getString(R.string.records_batch_updated_cat_fmt, updated, locCat))
                                                } else {
                                                    AppToastManager.show(context.getString(R.string.records_empty))
                                                }
                                            }.onFailure { err ->
                                                Log.w("RecordsScreen", "batchUpdateCategory failed: ${err.message}", err)
                                                AppToastManager.show(context.getString(R.string.records_tx_update_failed_fmt, err.message ?: ""))
                                            }
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CategoryIconBadge(category = cat, type = catType, size = 30.dp, iconSize = 15.dp)
                                    Text(locCat, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    enabled = !isBatchRunning,
                    onClick = { showBatchCategoryDialog = false }
                ) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // 批量修改账户弹窗
    if (showBatchAccountDialog && isSelectionMode) {
        val selectedTxs = remember(transactions, selectedTxIds) {
            transactions.filter { it.id in selectedTxIds }
        }
        AlertDialog(
            onDismissRequest = { if (!isBatchRunning) showBatchAccountDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(
                    stringResource(R.string.records_batch_account_title),
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.records_batch_account_desc_fmt, selectedTxs.size),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableAccounts.forEach { acc ->
                            val locAcc = CategoryUiHelper.getLocalizedAccountName(context, acc.name)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isBatchRunning) {
                                        showBatchAccountDialog = false
                                        isBatchRunning = true
                                        scope.launch {
                                            val res = NativeLedgerApi.batchUpdateAccount(
                                                context = context,
                                                txIds = selectedTxs.map { it.id },
                                                newAccountId = acc.id
                                            )
                                            isBatchRunning = false
                                            selectedTxIds = emptySet()
                                            res.onSuccess { updated ->
                                                if (updated > 0) {
                                                    loadFilterOptions()
                                                    loadData(resetPage = true, forceRefresh = true)
                                                    AppToastManager.show(context.getString(R.string.records_batch_updated_acc_fmt, updated, locAcc))
                                                } else {
                                                    AppToastManager.show(context.getString(R.string.records_empty))
                                                }
                                            }.onFailure { err ->
                                                Log.w("RecordsScreen", "batchUpdateAccount failed: ${err.message}", err)
                                                AppToastManager.show(context.getString(R.string.records_tx_update_failed_fmt, err.message ?: ""))
                                            }
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(locAcc, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        "RM ${String.format(Locale.US, "%.2f", acc.balance)}",
                                        fontSize = 12.sp,
                                        color = ledgerColors.textMuted
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    enabled = !isBatchRunning,
                    onClick = { showBatchAccountDialog = false }
                ) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // 批量删除确认弹窗
    if (showBatchDeleteConfirm && isSelectionMode) {
        val targetIds = selectedTxIds.toList()
        val snapshotRecords = remember(transactions, selectedTxIds) {
            transactions.filter { it.id in selectedTxIds }
        }
        AlertDialog(
            onDismissRequest = { if (!isBatchRunning) showBatchDeleteConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(
                    stringResource(R.string.records_batch_delete_title),
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    stringResource(R.string.records_batch_delete_desc_fmt, targetIds.size),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    enabled = !isBatchRunning,
                    onClick = {
                        showBatchDeleteConfirm = false
                        isBatchRunning = true
                        scope.launch {
                            val res = NativeLedgerApi.batchDeleteTransactions(context, targetIds)
                            isBatchRunning = false
                            selectedTxIds = emptySet()
                            res.onSuccess { deleted ->
                                if (deleted > 0) {
                                    adjustSavingsGoalsForTransactions(snapshotRecords, isRestore = false)
                                    loadFilterOptions()
                                    loadData(resetPage = true, forceRefresh = true)
                                    val snackResult = snackbarHostState.showSnackbar(
                                        message = context.getString(R.string.records_batch_deleted_fmt, deleted),
                                        actionLabel = context.getString(R.string.notif_action_undo),
                                        duration = SnackbarDuration.Long
                                    )
                                    if (snackResult == SnackbarResult.ActionPerformed && snapshotRecords.isNotEmpty()) {
                                        val restoreRes = NativeLedgerApi.batchRestoreTransactions(context, snapshotRecords)
                                        restoreRes.onSuccess { restored ->
                                            adjustSavingsGoalsForTransactions(snapshotRecords, isRestore = true)
                                            undoRestoreVersion++
                                            loadFilterOptions()
                                            loadData(resetPage = true, forceRefresh = true)
                                            AppToastManager.show(context.getString(R.string.records_batch_restored_fmt, restored))
                                        }.onFailure { err ->
                                            Log.w("RecordsScreen", "batchRestoreTransactions failed: ${err.message}", err)
                                            AppToastManager.show(context.getString(R.string.records_tx_restore_failed_fmt, err.message ?: ""))
                                        }
                                    }
                                } else {
                                    AppToastManager.show(context.getString(R.string.records_empty))
                                }
                            }.onFailure { err ->
                                Log.w("RecordsScreen", "batchDeleteTransactions failed: ${err.message}", err)
                                AppToastManager.show("${context.getString(R.string.common_failed)}: ${err.message ?: ""}")
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Rose500, contentColor = Color.White)
                ) {
                    Text(stringResource(R.string.records_batch_delete_confirm), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isBatchRunning,
                    onClick = { showBatchDeleteConfirm = false }
                ) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // 批量修改日期弹窗
    if (showBatchDateDialog && isSelectionMode) {
        val targetIds = selectedTxIds.toList()
        val sdf = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
        val todayStr = remember { sdf.format(Date()) }
        val yesterdayStr = remember {
            Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.let { sdf.format(it.time) }
        }
        var dateInput by remember { mutableStateOf(todayStr) }

        fun openBatchDatePicker() {
            val cal = Calendar.getInstance()
            try {
                val parsed = sdf.parse(dateInput.trim())
                if (parsed != null) cal.time = parsed
            } catch (e: Exception) {
                Log.d("RecordsScreen", "Batch date picker fallback to today: ${e.message}")
            }
            DatePickerDialog(
                context,
                { _, year, month, dayOfMonth ->
                    val chosen = Calendar.getInstance().apply { set(year, month, dayOfMonth) }
                    dateInput = sdf.format(chosen.time)
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
            ).show()
        }

        AlertDialog(
            onDismissRequest = { if (!isBatchRunning) showBatchDateDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(
                    stringResource(R.string.records_batch_date_title),
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.records_batch_date_desc_fmt, targetIds.size),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isToday = dateInput.trim() == todayStr
                        val isYesterday = dateInput.trim() == yesterdayStr
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isToday) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { dateInput = todayStr }
                        ) {
                            Text(
                                text = stringResource(R.string.records_batch_date_today),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isToday) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isYesterday) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { dateInput = yesterdayStr }
                        ) {
                            Text(
                                text = stringResource(R.string.records_batch_date_yesterday),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isYesterday) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            border = BorderStroke(1.dp, ledgerColors.savingsBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { openBatchDatePicker() }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CalendarMonth,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.add_tx_pick_date),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = dateInput,
                        onValueChange = { dateInput = it },
                        label = { Text(stringResource(R.string.records_edit_date_label), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        placeholder = { Text("YYYY-MM-DD", fontSize = 12.sp, color = ledgerColors.textMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
                        colors = ledgerInputColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !isBatchRunning,
                    onClick = {
                        val cleanDate = dateInput.trim()
                        if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(cleanDate)) {
                            AppToastManager.show(context.getString(R.string.records_batch_date_invalid))
                            return@Button
                        }
                        showBatchDateDialog = false
                        isBatchRunning = true
                        scope.launch {
                            val res = NativeLedgerApi.batchUpdateDate(context, targetIds, cleanDate)
                            isBatchRunning = false
                            selectedTxIds = emptySet()
                            res.onSuccess { updated ->
                                if (updated > 0) {
                                    loadData(resetPage = true, forceRefresh = true)
                                    AppToastManager.show(context.getString(R.string.records_batch_updated_date_fmt, updated, cleanDate))
                                } else {
                                    AppToastManager.show(context.getString(R.string.records_empty))
                                }
                            }.onFailure { err ->
                                Log.w("RecordsScreen", "batchUpdateDate failed: ${err.message}", err)
                                AppToastManager.show("${context.getString(R.string.common_failed)}: ${err.message ?: ""}")
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White)
                ) {
                    Text(stringResource(R.string.common_confirm), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isBatchRunning,
                    onClick = { showBatchDateDialog = false }
                ) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // 批量添加标签弹窗
    if (showBatchTagDialog && isSelectionMode) {
        val targetIds = selectedTxIds.toList()
        var tagInput by remember { mutableStateOf("") }
        val quickTags = remember {
            listOf(
                LocalLedgerRepository.TAG_FROM_SAVINGS,
                "可报销",
                "AA分摊",
                "固定支出",
                "网购",
                "旅行"
            )
        }
        AlertDialog(
            onDismissRequest = { if (!isBatchRunning) showBatchTagDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(
                    stringResource(R.string.records_batch_tag_title),
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.records_batch_tag_desc_fmt, targetIds.size),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = tagInput,
                        onValueChange = { tagInput = it },
                        label = { Text(stringResource(R.string.records_edit_tags_label), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        placeholder = { Text(stringResource(R.string.records_batch_tag_placeholder), fontSize = 12.sp, color = ledgerColors.textMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
                        colors = ledgerInputColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    )
                    Text(
                        text = stringResource(R.string.records_batch_tag_quick_label),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ledgerColors.textMuted
                    )
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickTags.forEach { presetTag ->
                            val isPicked = tagInput.trim().equals(presetTag, ignoreCase = true)
                            val chipLabel = if (presetTag == LocalLedgerRepository.TAG_FROM_SAVINGS) {
                                stringResource(R.string.tx_from_savings_badge)
                            } else {
                                presetTag
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isPicked) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                                border = if (isPicked) null else BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { tagInput = presetTag }
                            ) {
                                Text(
                                    text = chipLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isPicked) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isBatchRunning && tagInput.trim().isNotEmpty(),
                    onClick = {
                        val cleanTag = tagInput.trim()
                        showBatchTagDialog = false
                        isBatchRunning = true
                        scope.launch {
                            val res = NativeLedgerApi.batchUpdateTags(context, targetIds, cleanTag)
                            isBatchRunning = false
                            selectedTxIds = emptySet()
                            res.onSuccess { updated ->
                                if (updated > 0) {
                                    loadData(resetPage = true, forceRefresh = true)
                                    AppToastManager.show(context.getString(R.string.records_batch_updated_tag_fmt, updated, cleanTag))
                                } else {
                                    AppToastManager.show(context.getString(R.string.records_empty))
                                }
                            }.onFailure { err ->
                                Log.w("RecordsScreen", "batchUpdateTags failed: ${err.message}", err)
                                AppToastManager.show("${context.getString(R.string.common_failed)}: ${err.message ?: ""}")
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White)
                ) {
                    Text(stringResource(R.string.common_confirm), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isBatchRunning,
                    onClick = { showBatchTagDialog = false }
                ) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // 高级筛选底部抽屉
    if (showAdvancedFilterSheet) {
        AdvancedFilterBottomSheet(
            currentType = selectedType,
            currentCategory = filterCategory,
            currentAccountId = filterAccountId,
            currentMinAmount = filterMinAmount,
            currentMaxAmount = filterMaxAmount,
            currentSource = filterSource,
            currentChannel = filterChannel,
            availableCategories = availableCategories,
            availableAccounts = availableAccounts,
            onDismiss = { showAdvancedFilterSheet = false },
            onSaveAsPresetClick = {
                showAdvancedFilterSheet = false
                showSavePresetDialog = true
            },
            onApply = { newType, newCat, newAid, newMin, newMax, newSrc, newChan ->
                selectedType = newType
                filterCategory = newCat
                filterAccountId = newAid
                filterMinAmount = newMin
                filterMaxAmount = newMax
                filterSource = newSrc
                filterChannel = newChan
                activeFilterId = null
                showAdvancedFilterSheet = false
            }
        )
    }

    // 保存为预设弹窗
    if (showSavePresetDialog) {
        SavePresetDialog(
            onDismiss = { showSavePresetDialog = false },
            onConfirm = { name, isPinned ->
                val criteria = JSONObject().apply {
                    put("type", selectedType)
                    filterCategory?.let { put("category", it) }
                    filterAccountId?.let { put("account_id", it) }
                    filterMinAmount?.let { put("min_amount", it) }
                    filterMaxAmount?.let { put("max_amount", it) }
                    filterSource?.let { put("source", it) }
                    filterChannel?.let { put("channel", it) }
                    if (searchQuery.isNotBlank()) put("q", searchQuery.trim())
                    put("date_range", "this_month")
                }
                scope.launch {
                    val res = NativeLedgerApi.createSavedFilter(context, name, criteria, isPinned)
                    showSavePresetDialog = false
                    res.onSuccess { created ->
                        AppToastManager.show(context.getString(R.string.filter_save_preset_success))
                        loadFilterOptions()
                        activeFilterId = created.id
                    }.onFailure { err ->
                        AppToastManager.show("${context.getString(R.string.common_failed)}: ${err.message}")
                    }
                }
            }
        )
    }
}


@Composable
private fun RecordsBatchActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TransactionCard(
    tx: TransactionRecord,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val ledgerColors = LocalLedgerColors.current
    val isDark = ledgerColors.isDark

    val amountColor = when (tx.type) {
        "income" -> ledgerColors.income
        "transfer" -> ledgerColors.info
        else -> MaterialTheme.colorScheme.onSurface
    }

    val amountPrefix = remember(tx.type) {
        when (tx.type) {
            "income" -> "+"
            "transfer" -> ""
            else -> "-"
        }
    }

    val localizedCat = remember(tx.category, context) { CategoryUiHelper.getLocalizedCategoryName(context, tx.category) }
    val localizedNote = remember(tx.note, context) { CategoryUiHelper.getLocalizedNote(context, tx.note) }
    val merchantTitle = remember(localizedNote, localizedCat) {
        localizedNote.ifBlank { localizedCat }.replace('\n', ' ').trim()
    }

    val normChannel = remember(tx.channel, tx.note) { SourceBrandBadgeHelper.normalizeChannel(tx.channel, tx.note) }
    val hasAccount = remember(tx.accountName) {
        tx.accountName.isNotBlank() && tx.accountName != "未指定" && tx.accountName != "未指定账户"
    }

    val badgeCfg = remember(hasAccount, tx.accountName, normChannel, tx.channel, tx.note, isDark) {
        if (hasAccount) {
            SourceBrandBadgeHelper.getAccountBrandConfig(tx.accountName, tx.channel, tx.note, isDark = isDark)
        } else if (normChannel != null && normChannel != "generic") {
            SourceBrandBadgeHelper.getAccountBrandConfig(normChannel.uppercase(), normChannel, tx.note, isDark = isDark)
        } else {
            null
        }
    }

    val displayAccountName = remember(badgeCfg, hasAccount, tx.accountName, context) {
        if (hasAccount) CategoryUiHelper.getLocalizedAccountName(context, tx.accountName)
        else badgeCfg?.let { CategoryUiHelper.getLocalizedAccountName(context, it.label) } ?: ""
    }

    val isAuto = remember(tx.tags) {
        tx.tags.contains("自动记账") || tx.tags.contains("自动") || tx.tags.lowercase().contains("auto")
    }
    val isFromSavings = remember(tx.type, tx.tags) {
        tx.type == "expense" && LocalLedgerRepository.isFromSavings(tx.tags)
    }
    val savingsGoalName = remember(tx.tags, isFromSavings) {
        if (isFromSavings) LocalLedgerRepository.extractSavingsGoalName(tx.tags) else null
    }
    val fixedSavingsName = remember(tx.tags, isFromSavings) {
        if (isFromSavings) LocalLedgerRepository.extractFixedSavingsName(tx.tags) else null
    }
    val tripName = remember(tx.tags) {
        AndroidTripStore.extractTripName(tx.tags)
    }
    val displayTag = remember(tx.tags, isFromSavings, tripName, context) {
        val withoutSavings = if (isFromSavings) LocalLedgerRepository.withFromSavingsTag(tx.tags, false) else tx.tags
        val raw = if (!tripName.isNullOrBlank()) AndroidTripStore.withTripTag(withoutSavings, null) else withoutSavings
        if (raw.isNotBlank()) CategoryUiHelper.getLocalizedTagName(context, raw) else ""
    }

    val formattedAmount = remember(tx.amount) {
        String.format(Locale.US, "%.2f", tx.amount)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surface,
        shadowElevation = 0.5.dp,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = isSelectionMode,
                enter = expandHorizontally(tween(LedgerMotion.DurationStandard, easing = LedgerMotion.StandardEasing)) +
                    fadeIn(tween(LedgerMotion.DurationFast)),
                exit = shrinkHorizontally(tween(LedgerMotion.DurationExitStandard, easing = LedgerMotion.StandardEasing)) +
                    fadeOut(tween(LedgerMotion.DurationExitFast))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else ledgerColors.textMuted,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
            }

            // 1. 矢量分类图标徽章 (42.dp)
            CategoryIconBadge(
                category = tx.category,
                type = tx.type,
                size = 42.dp,
                iconSize = 21.dp
            )

            Spacer(modifier = Modifier.width(12.dp))

            // 2. 中间主要区域：商户名称 + 标签微胶囊栏 (自适应占据剩余宽度)
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = merchantTitle,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(5.dp))

                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // (1) 分类微胶囊
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = localizedCat,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    // (2) 智能账户与渠道徽标 (自动去重合并，绝不重复显示 TNG + Touch 'n Go)
                    if (badgeCfg != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = badgeCfg.containerColor,
                            border = if (badgeCfg.borderColor != Color.Transparent) BorderStroke(0.6.dp, badgeCfg.borderColor) else null
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                BrandIcon(
                                    config = badgeCfg,
                                    modifier = Modifier.size(13.dp),
                                    accountId = tx.accountId,
                                    accountName = tx.accountName.ifBlank { null }
                                )
                                Spacer(modifier = Modifier.width(3.5.dp))
                                Text(
                                    text = displayAccountName,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = badgeCfg.contentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // (2.5) 动用储蓄微胶囊
                    if (isFromSavings) {
                        val fromSavingsLabel = stringResource(R.string.tx_from_savings_badge)
                        val sourceName = fixedSavingsName?.takeIf { it.isNotBlank() }
                            ?: savingsGoalName?.takeIf { it.isNotBlank() }
                        val fromSavingsBadgeText = if (sourceName != null) {
                            "$fromSavingsLabel · $sourceName"
                        } else {
                            fromSavingsLabel
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = ledgerColors.savingsBg,
                            border = BorderStroke(0.6.dp, ledgerColors.savingsBorder)
                        ) {
                            Text(
                                text = fromSavingsBadgeText,
                                fontSize = 10.sp,
                                color = ledgerColors.savings,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }

                    // (2.6) 旅行账本行程微胶囊
                    if (!tripName.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = ledgerColors.infoBg,
                            border = BorderStroke(0.6.dp, ledgerColors.infoBorder)
                        ) {
                            Text(
                                text = "✈️ $tripName",
                                fontSize = 10.sp,
                                color = ledgerColors.info,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }

                    // (3) 业务标签 / 自动记账标识
                    if (displayTag.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isAuto) ledgerColors.incomeBg else ledgerColors.savingsBg,
                            border = BorderStroke(0.6.dp, if (isAuto) ledgerColors.incomeBorder else ledgerColors.savingsBorder)
                        ) {
                            Text(
                                text = displayTag,
                                fontSize = 10.sp,
                                color = if (isAuto) ledgerColors.income else MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    } else if (tx.isEdited) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = ledgerColors.warningBg,
                            border = BorderStroke(0.6.dp, ledgerColors.warningBorder)
                        ) {
                            Text(
                                text = stringResource(R.string.status_edited_badge),
                                fontSize = 10.sp,
                                color = ledgerColors.warning,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            // 3. 右侧：金额在上，日期在下，布局稳定清晰居右对齐
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (tx.type == "transfer") {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = ledgerColors.infoBg,
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.type_transfer),
                                fontSize = 10.sp,
                                color = ledgerColors.info,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = "$amountPrefix MYR $formattedAmount",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = amountColor,
                        maxLines = 1
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                // 日期清晰展示在金额下方，整齐划一
                Text(
                    text = tx.date,
                    fontSize = 11.sp,
                    color = ledgerColors.textMuted,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditTransactionBottomSheet(
    tx: TransactionRecord,
    availableAccounts: List<AccountRecord> = emptyList(),
    onDismiss: () -> Unit,
    onSaveSuccess: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var amountStr by remember { mutableStateOf(String.format(Locale.US, "%.2f", tx.amount)) }
    var category by remember { mutableStateOf(tx.category) }
    var dateStr by remember { mutableStateOf(tx.date) }
    var selectedAccountId by remember { mutableStateOf<Int?>(tx.accountId) }
    var selectedToAccountId by remember { mutableStateOf<Int?>(tx.toAccountId) }
    var rawNotificationText by remember { mutableStateOf<String?>(null) }
    var showRawNotificationDialog by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf(CategoryUiHelper.getLocalizedNote(context, tx.note)) }
    var tags by remember { mutableStateOf(CategoryUiHelper.getLocalizedTagName(context, tx.tags)) }
    val initialIsFromSavings = remember(tx.id) { tx.type == "expense" && LocalLedgerRepository.isFromSavings(tx.tags) }
    val initialGoalName = remember(tx.id) { LocalLedgerRepository.extractSavingsGoalName(tx.tags) }
    val initialFixedSavingsName = remember(tx.id) { LocalLedgerRepository.extractFixedSavingsName(tx.tags) }
    var isFromSavings by remember { mutableStateOf(LocalLedgerRepository.isFromSavings(tx.tags)) }
    var savingsGoals by remember { mutableStateOf<List<AndroidSavingsGoal>>(emptyList()) }
    var selectedSavingsGoalId by remember { mutableStateOf<String?>(null) }
    var fixedSavingsList by remember { mutableStateOf<List<FixedSavingsRecord>>(emptyList()) }
    var selectedFixedSavingsName by remember { mutableStateOf(if (initialIsFromSavings) initialFixedSavingsName else null) }
    var txType by remember { mutableStateOf(tx.type) }
    var isSaving by remember { mutableStateOf(false) }
    var accountsList by remember { mutableStateOf(availableAccounts) }
    var expenseCategories by remember { mutableStateOf<List<com.siangloh.ledger.data.CategoryRecord>>(emptyList()) }
    var incomeCategories by remember { mutableStateOf<List<com.siangloh.ledger.data.CategoryRecord>>(emptyList()) }
    var savingsCategories by remember { mutableStateOf<List<com.siangloh.ledger.data.CategoryRecord>>(emptyList()) }
    var showCustomCategoryDialog by remember { mutableStateOf(false) }
    var customCategoryInput by remember { mutableStateOf("") }
    var showRebateDialog by remember { mutableStateOf(false) }
    var isLoadingExpenses by remember { mutableStateOf(false) }
    var recentExpenses by remember { mutableStateOf<List<TransactionRecord>>(emptyList()) }
    var isOffsetting by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(Unit) {
        val loadedGoals = withContext(Dispatchers.IO) {
            try {
                AndroidSavingsGoalStore.getGoals(context)
            } catch (e: Exception) {
                Log.w("RecordsScreen", "Failed to load savings goals in edit sheet: ${e.message}", e)
                emptyList()
            }
        }
        savingsGoals = loadedGoals
        val loadedFixedSavings = withContext(Dispatchers.IO) {
            try {
                LocalLedgerRepository.getFixedSavingsWithBalances(context)
            } catch (e: Exception) {
                Log.w("RecordsScreen", "Failed to load fixed savings in edit sheet: ${e.message}", e)
                emptyList()
            }
        }
        fixedSavingsList = loadedFixedSavings
        if (initialFixedSavingsName != null && isFromSavings) {
            selectedFixedSavingsName = loadedFixedSavings.firstOrNull {
                it.name.equals(initialFixedSavingsName, ignoreCase = true)
            }?.name ?: initialFixedSavingsName
            selectedSavingsGoalId = null
        } else if (initialGoalName != null) {
            selectedSavingsGoalId = loadedGoals.firstOrNull {
                it.name.equals(initialGoalName, ignoreCase = true)
            }?.id
            selectedFixedSavingsName = null
        }
        if (accountsList.isEmpty()) {
            NativeLedgerApi.getAccounts(context).onSuccess {
                accountsList = it.accounts
            }
        }
        NativeLedgerApi.getCategories(context).onSuccess { catGroup ->
            expenseCategories = catGroup.expenses
            incomeCategories = catGroup.incomes
            savingsCategories = catGroup.savings
        }
        if (tx.source == "auto_notification") {
            rawNotificationText = NativeLedgerApi.findMatchingNotificationRawText(context, tx.amount)
        }
    }

    LaunchedEffect(txType, accountsList) {
        if (txType == "transfer" && selectedToAccountId == null && accountsList.size >= 2) {
            selectedToAccountId = accountsList.firstOrNull { it.id != selectedAccountId }?.id
        }
    }

    LaunchedEffect(txType) {
        if (txType == "transfer") {
            category = "内部划转"
        }
    }

    // 日历弹窗选择器：点击日期卡片唤出原生日历
    fun showDatePicker() {
        val cal = Calendar.getInstance()
        try {
            val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).parse(dateStr)
            if (parsed != null) cal.time = parsed
        } catch (e: Exception) {
            Log.d("RecordsScreen", "Failed to parse dateStr '$dateStr' for DatePicker: ${e.message}", e)
        }

        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                val chosenCal = Calendar.getInstance().apply {
                    set(year, month, dayOfMonth)
                }
                dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(chosenCal.time)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    val ledgerColors = LocalLedgerColors.current
    val isDark = ledgerColors.isDark
    val fieldColors = ledgerInputColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.edit_tx_title), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                IconButton(onClick = onDeleteClick) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.delete_tx_btn), tint = ledgerColors.expense)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 交易类型切换 (支出 / 收入 / 转账)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val types = listOf(
                    "expense" to stringResource(R.string.type_expense),
                    "income" to stringResource(R.string.type_income),
                    "transfer" to stringResource(R.string.type_transfer)
                )
                types.forEach { (typeKey, typeLabel) ->
                    val isSelected = txType == typeKey
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { txType = typeKey }
                    ) {
                        Text(
                            text = typeLabel,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }
            }

            // 当为收入记录时，提供「抵扣支出 (回扣/AA还款)」快捷入口
            if (tx.type == "income") {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        showRebateDialog = true
                        isLoadingExpenses = true
                        scope.launch {
                            NativeLedgerApi.getRecentExpenses(context, 20)
                                .onSuccess { recentExpenses = it }
                                .onFailure {
                                    AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                }
                            isLoadingExpenses = false
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.ReceiptLong,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.records_rebate_btn),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 金额输入
            OutlinedTextField(
                value = amountStr,
                onValueChange = { amountStr = it },
                label = { Text(stringResource(R.string.records_edit_amount_label), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.fillMaxWidth(),
                colors = fieldColors
            )

            Spacer(modifier = Modifier.height(12.dp))

            // 类别与日期 (点击日期唤出原生日历弹窗)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val localizedCat = CategoryUiHelper.getLocalizedCategoryName(context, category)
                val catIconSpec = CategoryUiHelper.getCategoryIconSpec(category, txType, isDark = isDark)

                // 类别选择卡片：展示本地化图标与分类名称，点击唤出自定义输入
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .clickable {
                            if (txType != "transfer") {
                                customCategoryInput = localizedCat
                                showCustomCategoryDialog = true
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.Center) {
                            Text(stringResource(R.string.records_edit_category_label), fontSize = 10.sp, color = ledgerColors.textMuted)
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = catIconSpec.icon,
                                    contentDescription = null,
                                    tint = catIconSpec.tint,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = localizedCat.ifBlank { stringResource(R.string.uncategorized_status) },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (txType != "transfer") {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = stringResource(R.string.common_edit),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // 日期选择卡片：展示日期并附带日历图标，点击唤出原生日历
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .clickable { showDatePicker() }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.Center) {
                            Text(stringResource(R.string.records_edit_date_label), fontSize = 10.sp, color = ledgerColors.textMuted)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = dateStr.ifBlank { stringResource(R.string.add_tx_pick_date) },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = stringResource(R.string.add_tx_pick_date),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // 快速分类胶囊选择条 (非转账模式下，基于应用语言动态本地化)
            if (txType != "transfer") {
                val currentCats = when (txType) {
                    "income" -> if (incomeCategories.isNotEmpty()) incomeCategories else listOf("工资", "兼职", "奖金", "投资", "其他").map { com.siangloh.ledger.data.CategoryRecord(0, it, txType) }
                    "savings" -> if (savingsCategories.isNotEmpty()) savingsCategories else listOf("定期存款", "应急基金", "投资理财", "心愿基金").map { com.siangloh.ledger.data.CategoryRecord(0, it, txType) }
                    else -> if (expenseCategories.isNotEmpty()) expenseCategories else listOf("餐饮", "交通", "杂货", "账单", "购物", "娱乐", "医疗", "其他").map { com.siangloh.ledger.data.CategoryRecord(0, it, txType) }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    currentCats.forEach { cat ->
                        val isSelected = category == cat.name ||
                            CategoryUiHelper.getLocalizedCategoryName(context, category) == CategoryUiHelper.getLocalizedCategoryName(context, cat.name)
                        val chipIconSpec = CategoryUiHelper.getCategoryIconSpec(cat.name, txType, isDark = isDark)
                        val locName = CategoryUiHelper.getLocalizedCategoryName(context, cat.name)

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (isSelected) null else BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.clickable { category = cat.name }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = chipIconSpec.icon,
                                    contentDescription = null,
                                    tint = if (isSelected) Color.White else chipIconSpec.tint,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = locName,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // 自定义输入分类项
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.clickable {
                            customCategoryInput = ""
                            showCustomCategoryDialog = true
                        }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(stringResource(R.string.common_add), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            if (showCustomCategoryDialog) {
                AlertDialog(
                    onDismissRequest = { showCustomCategoryDialog = false },
                    title = { Text(stringResource(R.string.records_edit_category_label), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) },
                    text = {
                        OutlinedTextField(
                            value = customCategoryInput,
                            onValueChange = { customCategoryInput = it },
                            placeholder = { Text(stringResource(R.string.tools_custom_category_placeholder)) },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                val trimmed = customCategoryInput.trim()
                                if (trimmed.isNotBlank()) {
                                    category = trimmed
                                }
                                showCustomCategoryDialog = false
                            }
                        ) {
                            Text(stringResource(R.string.common_confirm), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showCustomCategoryDialog = false }) {
                            Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surface
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 资金账户选择 (Transaction From / 交易支付来源)
            Text(
                text = stringResource(R.string.records_edit_account_label),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 1. 未指定选项
                val isNoneSelected = selectedAccountId == null
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isNoneSelected) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                    border = if (isNoneSelected) null else BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.clickable { selectedAccountId = null }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.records_edit_unspecified),
                            fontSize = 12.sp,
                            fontWeight = if (isNoneSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isNoneSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 2. 各账户选项 (Touch 'n Go, Maybank, 现金 等)
                accountsList.forEach { acc ->
                    val isSelected = selectedAccountId == acc.id
                    val badgeCfg = SourceBrandBadgeHelper.getAccountBrandConfig(acc.name, null, isDark = isDark)
                    val chipBg = if (isSelected) ledgerColors.brandSolid else badgeCfg.containerColor
                    val chipFg = if (isSelected) Color.White else badgeCfg.contentColor
                    val chipBorder = if (isSelected) null else BorderStroke(0.8.dp, if (badgeCfg.borderColor != Color.Transparent) badgeCfg.borderColor else MaterialTheme.colorScheme.outline)

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = chipBg,
                        border = chipBorder,
                        modifier = Modifier.clickable { selectedAccountId = acc.id }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            BrandIcon(
                                config = badgeCfg,
                                modifier = Modifier.size(15.dp),
                                accountId = acc.id,
                                accountName = acc.name
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = CategoryUiHelper.getLocalizedAccountName(context, acc.name),
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = chipFg
                            )
                        }
                    }
                }
            }

            if (txType == "transfer" && accountsList.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.records_edit_to_account_label),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    accountsList.forEach { acc ->
                        val isSelected = selectedToAccountId == acc.id
                        val badgeCfg = SourceBrandBadgeHelper.getAccountBrandConfig(acc.name, null, isDark = isDark)
                        val chipBg = if (isSelected) ledgerColors.brandSolid else badgeCfg.containerColor
                        val chipFg = if (isSelected) Color.White else badgeCfg.contentColor
                        val chipBorder = if (isSelected) null else BorderStroke(0.8.dp, if (badgeCfg.borderColor != Color.Transparent) badgeCfg.borderColor else MaterialTheme.colorScheme.outline)

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = chipBg,
                            border = chipBorder,
                            modifier = Modifier.clickable { selectedToAccountId = acc.id }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                BrandIcon(
                                    config = badgeCfg,
                                    modifier = Modifier.size(15.dp),
                                    accountId = acc.id,
                                    accountName = acc.name
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = CategoryUiHelper.getLocalizedAccountName(context, acc.name),
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = chipFg
                                )
                            }
                        }
                    }
                }
            }

            if (!rawNotificationText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showRawNotificationDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Notifications,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.records_view_raw_notification),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 商户 / 备注
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(stringResource(R.string.records_edit_note_label), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.fillMaxWidth(),
                colors = fieldColors
            )

            Spacer(modifier = Modifier.height(10.dp))

            // 标签
            OutlinedTextField(
                value = tags,
                onValueChange = {
                    tags = it
                    isFromSavings = LocalLedgerRepository.isFromSavings(it)
                    val parsedFixedName = LocalLedgerRepository.extractFixedSavingsName(it)
                    val parsedGoalName = LocalLedgerRepository.extractSavingsGoalName(it)
                    if (isFromSavings && parsedFixedName != null) {
                        selectedFixedSavingsName = fixedSavingsList.firstOrNull { fs ->
                            fs.name.equals(parsedFixedName, ignoreCase = true)
                        }?.name ?: parsedFixedName
                        selectedSavingsGoalId = null
                    } else if (isFromSavings && parsedGoalName != null) {
                        selectedSavingsGoalId = savingsGoals.firstOrNull { g -> g.name.equals(parsedGoalName, ignoreCase = true) }?.id
                        selectedFixedSavingsName = null
                    } else {
                        selectedSavingsGoalId = null
                        selectedFixedSavingsName = null
                    }
                },
                label = { Text(stringResource(R.string.records_edit_tags_label), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.fillMaxWidth(),
                colors = fieldColors
            )

            // 支出动用储蓄开关与储蓄目标选择（仅在支出类型下显示）
            if (txType == "expense") {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isFromSavings) ledgerColors.savingsBg else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, if (isFromSavings) ledgerColors.savingsBorder else MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    val next = !isFromSavings
                                    isFromSavings = next
                                    if (!next) {
                                        selectedSavingsGoalId = null
                                        selectedFixedSavingsName = null
                                    }
                                    val chosenFixedName = if (next) selectedFixedSavingsName else null
                                    val chosenGoalName = if (next && chosenFixedName == null) {
                                        savingsGoals.firstOrNull { it.id == selectedSavingsGoalId }?.name
                                    } else {
                                        null
                                    }
                                    tags = LocalLedgerRepository.withFromSavingsTag(tags, next, chosenGoalName, chosenFixedName)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Savings,
                                    contentDescription = null,
                                    tint = if (isFromSavings) ledgerColors.savings else ledgerColors.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.tx_from_savings_label),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.tx_from_savings_subtitle),
                                        fontSize = 11.sp,
                                        color = ledgerColors.textMuted,
                                        lineHeight = 14.sp
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = isFromSavings,
                                onCheckedChange = { checked ->
                                    isFromSavings = checked
                                    if (!checked) {
                                        selectedSavingsGoalId = null
                                        selectedFixedSavingsName = null
                                    }
                                    val chosenFixedName = if (checked) selectedFixedSavingsName else null
                                    val chosenGoalName = if (checked && chosenFixedName == null) {
                                        savingsGoals.firstOrNull { it.id == selectedSavingsGoalId }?.name
                                    } else {
                                        null
                                    }
                                    tags = LocalLedgerRepository.withFromSavingsTag(tags, checked, chosenGoalName, chosenFixedName)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = ledgerColors.brandSolid,
                                    uncheckedThumbColor = MaterialTheme.colorScheme.surface,
                                    uncheckedTrackColor = MaterialTheme.colorScheme.outline
                                )
                            )
                        }

                        AnimatedVisibility(
                            visible = isFromSavings,
                            enter = LedgerMotion.expandEnter(),
                            exit = LedgerMotion.expandExit()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                            ) {
                                HorizontalDivider(
                                    color = ledgerColors.savingsBorder.copy(alpha = 0.6f),
                                    thickness = 1.dp,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                                Text(
                                    text = stringResource(R.string.tx_savings_goal_select_label),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ledgerColors.savings
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    item(key = "edit_general_savings") {
                                        SavingsGoalSelectorChip(
                                            label = stringResource(R.string.tx_savings_goal_general),
                                            isSelected = selectedSavingsGoalId == null && selectedFixedSavingsName == null,
                                            onClick = {
                                                selectedSavingsGoalId = null
                                                selectedFixedSavingsName = null
                                                tags = LocalLedgerRepository.withFromSavingsTag(tags, true, null, null)
                                            }
                                        )
                                    }
                                    items(savingsGoals, key = { it.id }) { goal ->
                                        val amountFormatted = String.format(Locale.US, "%,.2f", goal.currentAmount)
                                        SavingsGoalSelectorChip(
                                            label = "${goal.emoji} ${goal.name} · RM $amountFormatted",
                                            isSelected = selectedSavingsGoalId == goal.id && selectedFixedSavingsName == null,
                                            onClick = {
                                                selectedSavingsGoalId = goal.id
                                                selectedFixedSavingsName = null
                                                tags = LocalLedgerRepository.withFromSavingsTag(tags, true, goal.name, null)
                                            }
                                        )
                                    }
                                    items(fixedSavingsList, key = { "edit_fixed_savings_${it.id}_${it.name}" }) { fs ->
                                        val balanceFormatted = String.format(Locale.US, "%,.2f", fs.availableBalance)
                                        SavingsGoalSelectorChip(
                                            label = "🏦 ${fs.name} · RM $balanceFormatted",
                                            isSelected = selectedFixedSavingsName?.equals(fs.name, ignoreCase = true) == true,
                                            onClick = {
                                                selectedFixedSavingsName = fs.name
                                                selectedSavingsGoalId = null
                                                tags = LocalLedgerRepository.withFromSavingsTag(tags, true, null, fs.name)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // 保存按钮
            Button(
                onClick = {
                    val amt = amountStr.toDoubleOrNull() ?: 0.0
                    if (amt <= 0) {
                        AppToastManager.show(context.getString(R.string.records_edit_amount_invalid))
                        return@Button
                    }
                    if (txType == "transfer" && selectedAccountId != null && selectedToAccountId != null && selectedAccountId == selectedToAccountId) {
                        AppToastManager.show(context.getString(R.string.records_edit_transfer_same_account_err))
                        return@Button
                    }
                    val selectedGoal = savingsGoals.firstOrNull { it.id == selectedSavingsGoalId }
                    val activeFixedSavingsName = selectedFixedSavingsName?.takeIf { it.isNotBlank() }
                    val finalTags = if (txType == "expense") {
                        LocalLedgerRepository.withFromSavingsTag(
                            tags,
                            isFromSavings,
                            goalName = if (isFromSavings && activeFixedSavingsName == null) selectedGoal?.name else null,
                            fixedSavingsName = if (isFromSavings) activeFixedSavingsName else null
                        )
                    } else {
                        LocalLedgerRepository.withFromSavingsTag(tags.trim(), false, null, null)
                    }
                    isSaving = true
                    scope.launch {
                        val res = NativeLedgerApi.updateTransaction(
                            context = context,
                            txId = tx.id,
                            type = txType,
                            amount = amt,
                            category = category,
                            date = dateStr,
                            note = note,
                            tags = finalTags,
                            accountId = selectedAccountId,
                            toAccountId = if (txType == "transfer") selectedToAccountId else null
                        )
                        res.onSuccess {
                            val oldGoal = if (initialIsFromSavings && initialGoalName != null) {
                                savingsGoals.firstOrNull { it.name.equals(initialGoalName, ignoreCase = true) }
                            } else {
                                null
                            }
                            val newGoal = if (txType == "expense" && isFromSavings && activeFixedSavingsName == null) selectedGoal else null
                            if (oldGoal != null || newGoal != null) {
                                withContext(Dispatchers.IO) {
                                    try {
                                        var changed = false
                                        if (oldGoal != null && newGoal != null && oldGoal.id == newGoal.id) {
                                            val delta = tx.amount - amt
                                            if (delta != 0.0) {
                                                AndroidSavingsGoalStore.adjustAmount(context, newGoal.id, delta)
                                                changed = true
                                            }
                                        } else {
                                            if (oldGoal != null) {
                                                AndroidSavingsGoalStore.adjustAmount(context, oldGoal.id, tx.amount)
                                                changed = true
                                            }
                                            if (newGoal != null) {
                                                AndroidSavingsGoalStore.adjustAmount(context, newGoal.id, -amt)
                                                changed = true
                                            }
                                        }
                                        if (changed) {
                                            AndroidSavingsGoalStore.syncWithServer(context)
                                        }
                                    } catch (e: Exception) {
                                        Log.w("RecordsScreen", "Failed to adjust/sync savings goal on edit: ${e.message}", e)
                                    }
                                }
                            }
                            isSaving = false
                            AppToastManager.show(context.getString(R.string.records_tx_update_success))
                            onSaveSuccess()
                        }.onFailure {
                            isSaving = false
                            AppToastManager.show(context.getString(R.string.records_tx_update_failed_fmt, it.message ?: ""))
                        }
                    }
                },
                enabled = !isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                } else {
                    Text(stringResource(R.string.edit_save), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showRawNotificationDialog && !rawNotificationText.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = { showRawNotificationDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.records_raw_notification_title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = rawNotificationText ?: "",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showRawNotificationDialog = false }) {
                    Text(stringResource(R.string.common_confirm), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // 选择目标支出进行抵扣/回扣弹窗
    if (showRebateDialog) {
        val incomeAmtStr = "RM ${String.format(Locale.getDefault(), "%.2f", tx.amount)}"
        AlertDialog(
            onDismissRequest = { if (!isOffsetting) showRebateDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.records_rebate_dialog_title),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.records_rebate_dialog_desc, incomeAmtStr),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    when {
                        isLoadingExpenses -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                            }
                        }
                        recentExpenses.isEmpty() -> {
                            Text(
                                text = stringResource(R.string.records_rebate_empty),
                                fontSize = 13.sp,
                                color = ledgerColors.textMuted,
                                modifier = Modifier.padding(vertical = 16.dp)
                            )
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 320.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(recentExpenses, key = { it.id }) { exp ->
                                    val afterAmt = kotlin.math.max(0.0, exp.amount - tx.amount)
                                    val catTitle = CategoryUiHelper.getLocalizedCategoryName(context, exp.category)
                                    val expNote = CategoryUiHelper.getLocalizedNote(context, exp.note).ifBlank { catTitle }
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !isOffsetting) {
                                                isOffsetting = true
                                                scope.launch {
                                                    NativeLedgerApi.offsetExpenseWithIncome(context, tx.id, exp.id)
                                                        .onSuccess { msg ->
                                                            AppToastManager.show(msg, isLong = true)
                                                            showRebateDialog = false
                                                            onSaveSuccess()
                                                        }
                                                        .onFailure { err ->
                                                            AppToastManager.show("${context.getString(R.string.common_failed)}: ${err.message}")
                                                        }
                                                    isOffsetting = false
                                                }
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                CategoryIconBadge(
                                                    category = exp.category,
                                                    type = exp.type,
                                                    size = 34.dp,
                                                    iconSize = 18.dp
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Column {
                                                    Text(
                                                        text = expNote,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "$catTitle · ${exp.date}",
                                                        fontSize = 11.sp,
                                                        color = ledgerColors.textMuted
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    text = "RM ${String.format(Locale.getDefault(), "%.2f", exp.amount)}",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = "→ RM ${String.format(Locale.getDefault(), "%.2f", afterAmt)}",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { showRebateDialog = false },
                    enabled = !isOffsetting
                ) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}

fun shiftMonthString(monthStr: String, delta: Int): String {
    return try {
        val parts = monthStr.split("-")
        var y = parts[0].toInt()
        var m = parts[1].toInt() + delta
        while (m > 12) {
            m -= 12
            y += 1
        }
        while (m < 1) {
            m += 12
            y -= 1
        }
        String.format(Locale.US, "%04d-%02d", y, m)
    } catch (e: Exception) {
        Log.d("RecordsScreen", "Failed to shift month '$monthStr': ${e.message}", e)
        monthStr
    }
}

fun formatDisplayMonth(monthStr: String, context: Context? = null): String {
    return try {
        val parts = monthStr.split("-")
        val y = parts[0].toInt()
        val m = parts[1].toInt()
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, y)
            set(Calendar.MONTH, m - 1)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val lang = if (context != null) com.siangloh.ledger.util.AppLanguageManager.getLanguage(context) else "zh"
        com.siangloh.ledger.util.AppLanguageManager.formatMonth(cal, lang)
    } catch (e: Exception) {
        Log.d("RecordsScreen", "Failed to format display month '$monthStr': ${e.message}", e)
        monthStr
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedFilterBottomSheet(
    currentType: String,
    currentCategory: String?,
    currentAccountId: Int?,
    currentMinAmount: Double?,
    currentMaxAmount: Double?,
    currentSource: String? = null,
    currentChannel: String? = null,
    availableCategories: List<String>,
    availableAccounts: List<AccountRecord>,
    onDismiss: () -> Unit,
    onSaveAsPresetClick: () -> Unit,
    onApply: (type: String, category: String?, accountId: Int?, minAmount: Double?, maxAmount: Double?, source: String?, channel: String?) -> Unit
) {
    val context = LocalContext.current
    val ledgerColors = LocalLedgerColors.current
    var tempType by remember { mutableStateOf(currentType) }
    var tempCategory by remember { mutableStateOf(currentCategory) }
    var tempAccountId by remember { mutableStateOf(currentAccountId) }
    var tempSource by remember { mutableStateOf(currentSource) }
    var tempChannel by remember { mutableStateOf(currentChannel) }
    var minAmountStr by remember { mutableStateOf(currentMinAmount?.let { String.format(Locale.US, "%.2f", it) } ?: "") }
    var maxAmountStr by remember { mutableStateOf(currentMaxAmount?.let { String.format(Locale.US, "%.2f", it) } ?: "") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.filter_btn),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(
                    onClick = {
                        tempType = "all"
                        tempCategory = null
                        tempAccountId = null
                        tempSource = null
                        tempChannel = null
                        minAmountStr = ""
                        maxAmountStr = ""
                    }
                ) {
                    Text(stringResource(R.string.filter_reset_btn), color = ledgerColors.textMuted, fontSize = 13.sp)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 交易类型
            Text(stringResource(R.string.filter_type_label), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(
                    "all" to stringResource(R.string.records_type_all),
                    "expense" to stringResource(R.string.type_expense),
                    "income" to stringResource(R.string.type_income),
                    "transfer" to stringResource(R.string.records_type_transfer)
                ).forEach { (tKey, tLabel) ->
                    val isSel = tempType == tKey
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSel) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { tempType = tKey }
                    ) {
                        Text(
                            text = tLabel,
                            fontSize = 12.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 记录来源筛选
            Text(stringResource(R.string.filter_source_label), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val isAllSrc = tempSource == null
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isAllSrc) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.clickable {
                        tempSource = null
                        tempChannel = null
                    }
                ) {
                    Text(
                        text = stringResource(R.string.filter_all),
                        fontSize = 12.sp,
                        fontWeight = if (isAllSrc) FontWeight.Bold else FontWeight.Medium,
                        color = if (isAllSrc) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                val sources = listOf(
                    "notification" to stringResource(R.string.source_label_notification),
                    "manual" to stringResource(R.string.source_label_manual),
                    "import" to stringResource(R.string.source_label_import),
                    "api" to stringResource(R.string.source_label_api),
                    "nlp" to stringResource(R.string.source_label_nlp),
                    "recurring" to stringResource(R.string.source_label_recurring),
                    "split_bill" to stringResource(R.string.source_label_split_bill),
                    "reconciliation" to stringResource(R.string.source_label_reconciliation),
                    "unknown" to stringResource(R.string.source_label_unknown)
                )
                sources.forEach { (srcKey, srcLabel) ->
                    val isSel = tempSource == srcKey
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSel) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable {
                            if (isSel) {
                                tempSource = null
                                tempChannel = null
                            } else {
                                tempSource = srcKey
                                if (srcKey != "notification") tempChannel = null
                            }
                        }
                    ) {
                        Text(
                            text = srcLabel,
                            fontSize = 12.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // 当选择“手机通知”来源时，联动展示通知渠道二级筛选
            if (tempSource == "notification") {
                Spacer(modifier = Modifier.height(12.dp))
                Text(stringResource(R.string.filter_channel_label), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isAllChan = tempChannel == null
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isAllChan) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable { tempChannel = null }
                    ) {
                        Text(
                            text = stringResource(R.string.records_all_channels),
                            fontSize = 11.sp,
                            fontWeight = if (isAllChan) FontWeight.Bold else FontWeight.Medium,
                            color = if (isAllChan) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    val channels = listOf(
                        "maybank" to "Maybank",
                        "tng" to "Touch 'n Go",
                        "grab" to "Grab",
                        "public_bank" to "Public Bank",
                        "gxbank" to "GXBank",
                        "moomoo" to "Moomoo",
                        "shopee" to "ShopeePay",
                        "bank_card" to stringResource(R.string.records_channel_bank_card),
                        "generic" to stringResource(R.string.records_channel_generic)
                    )
                    channels.forEach { (chanKey, chanLabel) ->
                        val isSel = tempChannel == chanKey
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { tempChannel = if (isSel) null else chanKey }
                        ) {
                            Text(
                                text = chanLabel,
                                fontSize = 11.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 金额区间
            Text(stringResource(R.string.filter_amount_range), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = minAmountStr,
                    onValueChange = { minAmountStr = it },
                    placeholder = { Text(stringResource(R.string.filter_min_amount_hint), fontSize = 12.sp, color = ledgerColors.textMuted) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
                    colors = ledgerInputColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                )
                Text("~", color = ledgerColors.textMuted, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = maxAmountStr,
                    onValueChange = { maxAmountStr = it },
                    placeholder = { Text(stringResource(R.string.filter_max_amount_hint), fontSize = 12.sp, color = ledgerColors.textMuted) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
                    colors = ledgerInputColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 账户筛选
            if (availableAccounts.isNotEmpty()) {
                Text(stringResource(R.string.filter_account_label), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isAllAcc = tempAccountId == null
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isAllAcc) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable { tempAccountId = null }
                    ) {
                        Text(
                            text = stringResource(R.string.filter_all),
                            fontSize = 12.sp,
                            fontWeight = if (isAllAcc) FontWeight.Bold else FontWeight.Medium,
                            color = if (isAllAcc) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    availableAccounts.forEach { acc ->
                        val isSel = tempAccountId == acc.id
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { tempAccountId = if (isSel) null else acc.id }
                        ) {
                            Text(
                                text = acc.name,
                                fontSize = 12.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // 分类筛选
            if (availableCategories.isNotEmpty()) {
                Text(stringResource(R.string.filter_category_label), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isAllCat = tempCategory == null
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isAllCat) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable { tempCategory = null }
                    ) {
                        Text(
                            text = stringResource(R.string.filter_all),
                            fontSize = 12.sp,
                            fontWeight = if (isAllCat) FontWeight.Bold else FontWeight.Medium,
                            color = if (isAllCat) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    availableCategories.forEach { cat ->
                        val isSel = tempCategory == cat
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { tempCategory = if (isSel) null else cat }
                        ) {
                            Text(
                                text = CategoryUiHelper.getLocalizedCategoryName(context, cat),
                                fontSize = 12.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }

            // 底部操作按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSaveAsPresetClick,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(stringResource(R.string.filter_save_as_preset), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                }
                Button(
                    onClick = {
                        val min = minAmountStr.toDoubleOrNull()
                        val max = maxAmountStr.toDoubleOrNull()
                        onApply(tempType, tempCategory, tempAccountId, min, max, tempSource, tempChannel)
                    },
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White)
                ) {
                    Text(stringResource(R.string.filter_apply_btn), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun SavePresetDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, isPinned: Boolean) -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    var name by remember { mutableStateOf("") }
    var isPinned by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = { Text(stringResource(R.string.filter_save_as_preset), fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.filter_preset_name_label), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text(stringResource(R.string.filter_preset_name_hint), fontSize = 13.sp, color = ledgerColors.textMuted) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
                    colors = ledgerInputColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { isPinned = !isPinned }
                ) {
                    Checkbox(
                        checked = isPinned,
                        onCheckedChange = { isPinned = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = ledgerColors.brandSolid,
                            checkmarkColor = Color.White
                        )
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.filter_pin_quick_bar), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onConfirm(name.trim(), isPinned)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                enabled = name.isNotBlank()
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

