package com.siangloh.ledger.ui.compose

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.siangloh.ledger.R
import com.siangloh.ledger.NetworkHelper
import com.siangloh.ledger.data.*
import com.siangloh.ledger.sync.SyncStatus
import com.siangloh.ledger.sync.SyncStatusHelper
import com.siangloh.ledger.sync.SyncWorker
import com.siangloh.ledger.ui.AppSelectionActivity
import com.siangloh.ledger.ui.NotificationLogActivity
import com.siangloh.ledger.ui.compose.components.MoreToolsSkeletonScreen
import com.siangloh.ledger.ui.compose.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreToolsScreen(
    onScanReceipt: () -> Unit = {},
    onNavigateToAdd: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onLogout: () -> Unit = {},
    onOpenWebUrl: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var toolsSummary by remember { mutableStateOf<ToolsSummary?>(null) }
    var toolsError by remember { mutableStateOf<String?>(null) }
    var localAccounts by remember { mutableStateOf<List<AccountRecord>>(emptyList()) }
    var pendingItems by remember { mutableStateOf<List<UncategorizedItem>>(emptyList()) }
    var pendingError by remember { mutableStateOf<String?>(null) }
    var categorizingItem by remember { mutableStateOf<UncategorizedItem?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var isPendingLoading by remember { mutableStateOf(true) }
    var userCategories by remember { mutableStateOf<List<String>>(emptyList()) }
    var userIncomeCategories by remember { mutableStateOf<List<String>>(emptyList()) }
    var isSyncing by remember { mutableStateOf(false) }
    var syncStatus by remember { mutableStateOf(SyncStatus(0L, true, "")) }
    var savingsGoalCount by remember { mutableIntStateOf(0) }
    var activeTrip by remember { mutableStateOf<AndroidTrip?>(null) }
    var tripCount by remember { mutableIntStateOf(0) }

    // Settings & Permissions states
    var isListeningEnabled by remember {
        mutableStateOf(NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName))
    }
    var isIgnoringBatteryOptimizations by remember {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        mutableStateOf(pm?.isIgnoringBatteryOptimizations(context.packageName) == true)
    }
    var canDrawOverlays by remember {
        mutableStateOf(Settings.canDrawOverlays(context))
    }

    // Server Config Dialog State
    var showServerConfigDialog by remember { mutableStateOf(false) }
    var currentServerUrl by remember { mutableStateOf(NetworkHelper.getServerUrl(context)) }
    var currentApiKey by remember { mutableStateOf(NetworkHelper.getApiKey(context)) }
    var showCategoryRulesDialog by remember { mutableStateOf(false) }
    var activeSubPage by remember { mutableStateOf<String?>(null) } // "subscription", "installment", "budget", "recycle_bin"


    fun refreshAll() {
        if (toolsSummary == null) isLoading = true
        isPendingLoading = true
        toolsError = null
        pendingError = null
        scope.launch {
            val localSnap = withContext(Dispatchers.IO) {
                val cachedTools = if (toolsSummary == null) {
                    LocalDataStore.getTools(context)?.let {
                        try {
                            NativeLedgerApi.parseToolsSummaryJson(JSONObject(it))
                        } catch (e: Exception) {
                            Log.d("MoreToolsScreen", "Failed to parse cached tools summary: ${e.message}", e)
                            null
                        }
                    }
                } else null
                val status = SyncStatusHelper.getStatus(context)
                val goalCount = AndroidSavingsGoalStore.getGoals(context).size
                val loadedTrips = AndroidTripStore.getTrips(context)
                Pair(Triple(cachedTools, status, goalCount), loadedTrips)
            }
            if (toolsSummary == null && localSnap.first.first != null) {
                toolsSummary = localSnap.first.first
            }
            syncStatus = localSnap.first.second
            savingsGoalCount = localSnap.first.third
            activeTrip = localSnap.second.firstOrNull { it.isActive }
            tripCount = localSnap.second.size

            // 0. Load User Categories
            try {
                NativeLedgerApi.getCategories(context).onSuccess { catRes ->
                    val names = catRes.expenses.map { it.name }.filter { it.isNotBlank() }
                    if (names.isNotEmpty()) userCategories = names
                    val incNames = catRes.incomes.map { it.name }.filter { it.isNotBlank() }
                    if (incNames.isNotEmpty()) userIncomeCategories = incNames
                }
            } catch (e: Exception) {
                Log.d("MoreToolsScreen", "Failed to load user categories: ${e.message}", e)
            }

            // 1. Load Tools (Subscriptions & Installments)
            val toolsRes = NativeLedgerApi.getToolsSummary(context)
            toolsRes.onSuccess {
                toolsSummary = it
                toolsError = null
            }.onFailure {
                toolsError = it.message ?: context.getString(R.string.tools_error_load_subs_inst)
            }

            LocalLedgerRepository.getAccountsSummary(context).onSuccess {
                localAccounts = it.accounts
            }

            // 2. Load Pending Transactions from Overview API
            try {
                val serverUrl = NetworkHelper.getServerUrl(context).trimEnd('/')
                val apiKey = NetworkHelper.getApiKey(context)
                val username = NetworkHelper.getUsername(context)
                val urlStr = "$serverUrl/api/native/overview?period=month" +
                        if (username.isNotEmpty()) "&username=${URLEncoder.encode(username, "UTF-8")}" else ""

                val result = withContext(Dispatchers.IO) {
                    try {
                        val conn = URL(urlStr).openConnection() as HttpURLConnection
                        conn.requestMethod = "GET"
                        if (apiKey.isNotEmpty()) conn.setRequestProperty("X-API-KEY", apiKey)
                        conn.connectTimeout = 8000
                        conn.readTimeout = 8000
                        if (conn.responseCode in 200..299) {
                            conn.inputStream.bufferedReader().use { it.readText() }
                        } else null
                    } catch (e: Exception) {
                        Log.d("MoreToolsScreen", "Failed to fetch overview pending items: ${e.message}", e)
                        null
                    }
                }

                if (result != null) {
                    val json = JSONObject(result)
                    val uncatArr = json.optJSONArray("uncategorized_items")
                    val list = mutableListOf<UncategorizedItem>()
                    if (uncatArr != null) {
                        for (i in 0 until uncatArr.length()) {
                            val item = uncatArr.getJSONObject(i)
                            val isPending = item.optBoolean("is_pending_on_hold", false)
                            val srcType = item.optString("source_type", if (isPending) "pending" else "transaction")
                            val reviewReason = item.optString("review_reason", if (isPending) "on_hold_transfer" else "unclear_category")
                            val onHoldReason = item.optString("on_hold_reason", "")
                            val dupObj = item.optJSONObject("suspected_duplicate")
                            val dupId = if (item.has("suspected_duplicate_id") && !item.isNull("suspected_duplicate_id")) item.optLong("suspected_duplicate_id") else null
                            list.add(
                                UncategorizedItem(
                                    id = item.optLong("id"),
                                    date = item.optString("date"),
                                    amount = item.optDouble("amount"),
                                    note = item.optString("note"),
                                    category = item.optString("category"),
                                    isPendingOnHold = isPending,
                                    sourceType = srcType,
                                    reviewReason = reviewReason,
                                    onHoldReason = onHoldReason,
                                    suspectedDuplicateId = dupId,
                                    suspectedDuplicateNote = dupObj?.optString("note"),
                                    suspectedDuplicateAmount = if (dupObj != null && dupObj.has("amount")) dupObj.optDouble("amount") else null,
                                    suspectedDuplicateCategory = dupObj?.optString("category"),
                                    suspectedDuplicateDate = dupObj?.optString("date")
                                )
                            )
                        }
                    }
                    pendingItems = list
                    pendingError = null
                } else {
                    pendingError = context.getString(R.string.tools_error_fetch_pending_failed)
                }
            } catch (e: Exception) {
                pendingError = e.message ?: context.getString(R.string.tools_error_fetch_pending_exception)
            }

            isPendingLoading = false
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        refreshAll()
    }

    LaunchedEffect(isSyncing) {
        if (!isSyncing) return@LaunchedEffect
        val deadlineMs = System.currentTimeMillis() + 15_000L
        delay(2_000L)
        while (isSyncing && System.currentTimeMillis() < deadlineMs) {
            val workFinishedOrIdle = withContext(Dispatchers.IO) {
                try {
                    val infos = WorkManager.getInstance(context)
                        .getWorkInfosForUniqueWork("ledger_background_sync")
                        .get()
                    val hasActiveWork = infos.any {
                        it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
                    }
                    !SyncWorker.isSyncRunning.get() && !hasActiveWork
                } catch (e: Exception) {
                    Log.d("MoreToolsScreen", "Failed to query sync WorkManager state: ${e.message}", e)
                    false
                }
            }
            if (workFinishedOrIdle) {
                syncStatus = withContext(Dispatchers.IO) { SyncStatusHelper.getStatus(context) }
                isSyncing = false
                return@LaunchedEffect
            }
            delay(1_500L)
        }
        if (isSyncing) {
            syncStatus = withContext(Dispatchers.IO) { SyncStatusHelper.getStatus(context) }
            isSyncing = false
        }
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                isSyncing = false
                scope.launch {
                    syncStatus = withContext(Dispatchers.IO) { SyncStatusHelper.getStatus(context) }
                }
            }
        }
        val filter = IntentFilter("com.siangloh.ledger.SYNC_COMPLETED")
        try {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (e: Exception) {
            Log.w("MoreToolsScreen", "Failed to register SYNC_COMPLETED receiver: ${e.message}", e)
        }
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (e: Exception) {
                Log.d("MoreToolsScreen", "SYNC_COMPLETED receiver already unregistered: ${e.message}")
            }
        }
    }

    BackHandler(enabled = activeSubPage != null) {
        activeSubPage = null
        refreshAll()
    }

    AnimatedContent(
        targetState = activeSubPage,
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it } +
                    fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { -it / 4 } +
                        fadeOut(tween(180)))
            } else {
                (slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { -it / 4 } +
                    fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { it } +
                        fadeOut(tween(180)))
            }
        },
        label = "subPageSlide"
    ) { page ->
        when (page) {
            "subscription" -> {
                SubscriptionManagementPage(
                    subscriptions = toolsSummary?.subscriptions ?: emptyList(),
                    fixedSavings = toolsSummary?.fixedSavings ?: emptyList(),
                    fixedIncomes = toolsSummary?.fixedIncomes ?: emptyList(),
                    userCategories = userCategories,
                    userIncomeCategories = userIncomeCategories,
                    accounts = localAccounts,
                    onBack = {
                        activeSubPage = null
                        refreshAll()
                    },
                    onRefresh = { refreshAll() }
                )
            }
            "installment" -> {
                InstallmentManagementPage(
                    installments = toolsSummary?.installments ?: emptyList(),
                    onBack = {
                        activeSubPage = null
                        refreshAll()
                    },
                    onRefresh = { refreshAll() }
                )
            }
            "budget" -> {
                BudgetManagementPage(
                    onBack = {
                        activeSubPage = null
                        refreshAll()
                    }
                )
            }
            "widget_customization" -> {
                WidgetCustomizationPage(
                    onBack = {
                        activeSubPage = null
                        refreshAll()
                    }
                )
            }
            "recycle_bin" -> {
                RecycleBinPage(
                    onBack = {
                        activeSubPage = null
                        refreshAll()
                    }
                )
            }
            "accounts" -> {
                AccountsScreen(
                    onBack = {
                        activeSubPage = null
                        refreshAll()
                    }
                )
            }
            "savings_goals" -> {
                SavingsGoalsScreen(
                    onBack = {
                        activeSubPage = null
                        refreshAll()
                    }
                )
            }
            "financial_report" -> {
                FinancialReportScreen(
                    onBack = {
                        activeSubPage = null
                        refreshAll()
                    }
                )
            }
            "trips" -> {
                TripsScreen(
                    onBack = {
                        activeSubPage = null
                        refreshAll()
                    }
                )
            }
            else -> {
                val ledgerColors = LocalLedgerColors.current
                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.tools_title),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.tools_subtitle),
                            fontSize = 12.sp,
                            color = ledgerColors.textMuted
                        )
                    }

                    val syncLabel = if (isSyncing) {
                        stringResource(R.string.sync_status_syncing)
                    } else {
                        SyncStatusHelper.formatStatusLabel(context, syncStatus)
                    }
                    val syncFailed = !syncStatus.lastSyncSuccess && syncStatus.lastSyncTimestamp > 0L
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (syncFailed) ledgerColors.warningBg else MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(
                            1.dp,
                            if (syncFailed) ledgerColors.warningBorder else ledgerColors.savingsBorder
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable {
                                isSyncing = true
                                SyncWorker.enqueueSync(context)
                                Toast.makeText(context, context.getString(R.string.tools_sync_triggered), Toast.LENGTH_SHORT).show()
                                refreshAll()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (syncStatus.lastSyncTimestamp > 0L && syncStatus.lastSyncSuccess && !isSyncing) {
                                    Icons.Rounded.CloudDone
                                } else {
                                    Icons.Default.Sync
                                },
                                contentDescription = stringResource(R.string.tools_sync_action),
                                tint = if (syncFailed) ledgerColors.warning else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = syncLabel,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (syncFailed) ledgerColors.warning else MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        if (isLoading && toolsSummary == null && pendingItems.isEmpty()) {
            MoreToolsSkeletonScreen(modifier = Modifier.padding(paddingValues))
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item { Spacer(modifier = Modifier.height(4.dp)) }


            // 1. 待整理收件箱 (仅在确实有待确认项目时显示，避免无本地服务时展示干扰报错框)
            if (pendingItems.isNotEmpty()) {
                item {
                    PendingInboxCard(
                        pendingCount = pendingItems.size,
                        pendingItems = pendingItems,
                        errorMessage = pendingError,
                        isLoading = isPendingLoading,
                        onRetry = { refreshAll() },
                        onItemAction = { id, action ->
                            scope.launch {
                                val res = NativeLedgerApi.handlePendingAction(context, id, action)
                                res.onSuccess {
                                    Toast.makeText(context, context.getString(R.string.common_success), Toast.LENGTH_SHORT).show()
                                    refreshAll()
                                }.onFailure {
                                    Toast.makeText(context, "${context.getString(R.string.common_failed)}: ${it.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onCategorizeItem = { item ->
                            categorizingItem = item
                        }
                    )
                }
            }

            // 2. 💰 财务管理 (2x2 紧凑四宫格)
            item {
                MoreSectionHeader(stringResource(R.string.more_section_finance))
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FinanceBentoTile(
                            icon = Icons.Default.AccountBalanceWallet,
                            title = stringResource(R.string.tools_accounts_title),
                            subtitle = "${localAccounts.size} ${stringResource(R.string.nav_accounts)}",
                            modifier = Modifier.weight(1f),
                            onClick = { activeSubPage = "accounts" }
                        )
                        FinanceBentoTile(
                            icon = Icons.Default.Savings,
                            title = stringResource(R.string.budget_title),
                            subtitle = stringResource(R.string.budget_subtitle_short),
                            modifier = Modifier.weight(1f),
                            onClick = { activeSubPage = "budget" }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val subCount = toolsSummary?.subscriptions?.size ?: 0
                        val instCount = toolsSummary?.installments?.size ?: 0
                        FinanceBentoTile(
                            icon = Icons.Default.Autorenew,
                            title = stringResource(R.string.tools_subscriptions_title),
                            subtitle = "$subCount ${stringResource(R.string.common_items_unit)}",
                            modifier = Modifier.weight(1f),
                            onClick = { activeSubPage = "subscription" }
                        )
                        FinanceBentoTile(
                            icon = Icons.Default.CreditCard,
                            title = stringResource(R.string.installments_card_title),
                            subtitle = "$instCount ${stringResource(R.string.common_items_unit)}",
                            modifier = Modifier.weight(1f),
                            onClick = { activeSubPage = "installment" }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FinanceBentoTile(
                            icon = Icons.Rounded.Flag,
                            title = stringResource(R.string.savings_goals_title),
                            subtitle = if (savingsGoalCount == 1) {
                                stringResource(R.string.savings_goals_count_one_fmt, savingsGoalCount)
                            } else {
                                stringResource(R.string.savings_goals_count_short_fmt, savingsGoalCount)
                            },
                            modifier = Modifier.weight(1f),
                            onClick = { activeSubPage = "savings_goals" }
                        )
                        FinanceBentoTile(
                            icon = Icons.Rounded.Assessment,
                            title = stringResource(R.string.report_card_title),
                            subtitle = stringResource(R.string.report_card_subtitle),
                            modifier = Modifier.weight(1f),
                            onClick = { activeSubPage = "financial_report" }
                        )
                    }
                    val tripSubtitle = when {
                        activeTrip != null -> stringResource(
                            R.string.trip_mode_active_short_fmt,
                            "${activeTrip!!.emoji} ${activeTrip!!.name}"
                        )
                        tripCount == 1 -> stringResource(R.string.trip_mode_count_one_fmt, tripCount)
                        tripCount > 1 -> stringResource(R.string.trip_mode_count_fmt, tripCount)
                        else -> stringResource(R.string.trip_mode_subtitle)
                    }
                    FinanceBentoTile(
                        icon = Icons.Rounded.FlightTakeoff,
                        title = stringResource(R.string.trip_mode_title),
                        subtitle = tripSubtitle,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { activeSubPage = "trips" }
                    )
                }
            }

            // 3. 🛠️ 实用工具 (合并成一张带分隔线的紧凑列表卡)
            item {
                MoreSectionHeader(stringResource(R.string.more_section_tools))
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        UtilitiesRow(
                            icon = Icons.Default.CameraAlt,
                            title = stringResource(R.string.tools_ocr_title),
                            subtitle = stringResource(R.string.tools_ocr_camera_desc),
                            onClick = onScanReceipt
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp, modifier = Modifier.padding(horizontal = 16.dp))
                        UtilitiesRow(
                            icon = Icons.Default.DashboardCustomize,
                            title = stringResource(R.string.tools_widget_customization),
                            subtitle = stringResource(R.string.tools_widget_customization_desc),
                            onClick = { activeSubPage = "widget_customization" }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp, modifier = Modifier.padding(horizontal = 16.dp))
                        UtilitiesRow(
                            icon = Icons.Default.DeleteOutline,
                            title = stringResource(R.string.tools_recycle_bin),
                            subtitle = stringResource(R.string.tools_recycle_bin_desc),
                            onClick = { activeSubPage = "recycle_bin" }
                        )
                    }
                }
            }

            // 4. ⚙️ 自动化与系统设置
            item {
                MoreSectionHeader(stringResource(R.string.more_section_system))
                Spacer(modifier = Modifier.height(8.dp))
                AutomationSettingsCard(
                    isListening = isListeningEnabled,
                    isBatteryOptimized = isIgnoringBatteryOptimizations,
                    canDrawOverlays = canDrawOverlays,
                    onManageListener = {
                        startActivitySafely(
                            context,
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                            Intent(Settings.ACTION_SETTINGS)
                        )
                    },
                    onManageBattery = {
                        startActivitySafely(
                            context,
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    },
                    onManageOverlay = {
                        startActivitySafely(
                            context,
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ),
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                        )
                    },
                    onOpenAppSelection = {
                        startActivitySafely(context, Intent(context, AppSelectionActivity::class.java))
                    },
                    onOpenLogs = {
                        startActivitySafely(context, Intent(context, NotificationLogActivity::class.java))
                    }
                )
            }

            // 5. 隐私与数据安全 (Privacy App Lock + Backup/Restore + CSV Export)
            item {
                com.siangloh.ledger.ui.compose.components.SecurityAndBackupCard()
            }

            // 5.5. 外观主题设置 (Appearance Theme Settings)
            item {
                val currentThemeMode by ThemePreferenceStore.mode.collectAsState()
                LaunchedEffect(context) {
                    ThemePreferenceStore.ensureLoaded(context)
                }
                AppearanceSettingsCard(
                    currentMode = currentThemeMode,
                    onSelectMode = { newMode ->
                        ThemePreferenceStore.setMode(context, newMode)
                    }
                )
            }

            // 6. 界面语言设置 (Language Settings)
            item {
                val currentLang = com.siangloh.ledger.util.AppLanguageManager.getLanguage(context)
                LanguageSettingsCard(
                    currentLang = currentLang,
                    onSelectLanguage = { newLang ->
                        com.siangloh.ledger.util.AppLanguageManager.setLanguage(context, newLang)
                    }
                )
            }

            // 6. 当前账户与退出登录 (Account & Logout)
            item {
                val currentUsername = com.siangloh.ledger.data.AuthManager.getCurrentUsername(context).ifBlank {
                    NetworkHelper.getUsername(context).ifBlank { stringResource(R.string.nav_not_logged_in) }
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AccountCircle,
                                    contentDescription = stringResource(R.string.tools_user_icon_desc),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.tools_current_account),
                                    fontSize = 11.sp,
                                    color = ledgerColors.textMuted
                                )
                                Text(
                                    text = currentUsername,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onLogout,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ledgerColors.expense.copy(alpha = 0.5f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = ledgerColors.expense
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                contentDescription = stringResource(R.string.tools_logout),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.tools_logout),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Ledger Mobile v${com.siangloh.ledger.BuildConfig.VERSION_NAME} (Build ${com.siangloh.ledger.BuildConfig.VERSION_CODE})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = ledgerColors.textMuted
                    )
                    Text(
                        text = stringResource(R.string.tools_footer_desc),
                        fontSize = 11.sp,
                        color = ledgerColors.textSubtle
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}
}
}
}

    if (showServerConfigDialog) {
        ServerConfigDialog(
            initialUrl = currentServerUrl,
            initialKey = currentApiKey,
            initialWifiOnly = NetworkHelper.isWifiOnlySync(context),
            onDismiss = { showServerConfigDialog = false },
            onSave = { newUrl, newKey, newWifiOnly ->
                NetworkHelper.setServerUrl(context, newUrl)
                NetworkHelper.setApiKey(context, newKey)
                NetworkHelper.setWifiOnlySync(context, newWifiOnly)
                com.siangloh.ledger.sync.SyncWorker.enqueueSync(context)
                currentServerUrl = newUrl
                currentApiKey = newKey
                showServerConfigDialog = false
                Toast.makeText(context, context.getString(R.string.tools_config_saved_toast), Toast.LENGTH_SHORT).show()
                refreshAll()
            }
        )
    }

    if (showCategoryRulesDialog) {
        CategoryRulesDialog(
            onDismiss = { showCategoryRulesDialog = false }
        )
    }


    categorizingItem?.let { item ->
        QuickCategorizeDialog(
            item = item,
            userCategories = userCategories,
            onDismiss = { categorizingItem = null },
            onConfirmCategory = { cat ->
                scope.launch {
                    val res = NativeLedgerApi.quickCategorize(context, item.id, cat)
                    res.onSuccess {
                        Toast.makeText(context, context.getString(R.string.tools_categorized_fmt, CategoryUiHelper.getLocalizedCategoryName(context, cat)), Toast.LENGTH_SHORT).show()
                        categorizingItem = null
                        refreshAll()
                    }.onFailure {
                        Toast.makeText(context, "${context.getString(R.string.common_failed)}: ${it.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }
}

// -----------------------------------------------------------------------------
// Component: 待整理收件箱 (Pending Review Card)
// -----------------------------------------------------------------------------
@Composable
fun PendingInboxCard(
    pendingCount: Int,
    pendingItems: List<UncategorizedItem>,
    errorMessage: String? = null,
    isLoading: Boolean = false,
    onRetry: () -> Unit = {},
    onItemAction: (Long, String) -> Unit,
    onCategorizeItem: (UncategorizedItem) -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    var expanded by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }

    val hasError = errorMessage != null
    val cardBg = when {
        hasError -> ledgerColors.expenseBg
        pendingCount > 0 -> ledgerColors.warningBg
        else -> MaterialTheme.colorScheme.surface
    }
    val cardBorder = when {
        hasError -> ledgerColors.expenseBorder
        pendingCount > 0 -> ledgerColors.warningBorder
        else -> MaterialTheme.colorScheme.outline
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(1.dp, cardBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    hasError -> ledgerColors.expense.copy(alpha = if (ledgerColors.isDark) 0.22f else 0.14f)
                                    pendingCount > 0 -> Amber500
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                imageVector = when {
                                    hasError -> Icons.Rounded.ErrorOutline
                                    pendingCount > 0 -> Icons.Default.Inbox
                                    else -> Icons.Default.CheckCircle
                                },
                                contentDescription = null,
                                tint = when {
                                    hasError -> ledgerColors.expense
                                    pendingCount > 0 -> Color.White
                                    else -> MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.tools_inbox_title),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isLoading) stringResource(R.string.tools_inbox_syncing)
                                   else if (errorMessage != null) "${stringResource(R.string.records_load_error_prefix).trimEnd()} $errorMessage"
                                   else if (pendingCount > 0) stringResource(R.string.tools_inbox_has_items_fmt, pendingCount)
                                   else stringResource(R.string.tools_inbox_zero),
                            fontSize = 12.sp,
                            color = if (errorMessage != null) ledgerColors.expense else if (pendingCount > 0) ledgerColors.warning else ledgerColors.textMuted
                        )
                    }
                }

                if (errorMessage != null) {
                    TextButton(onClick = onRetry) {
                        Text(stringResource(R.string.tools_retry), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                } else if (pendingCount > 0) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(
                            text = if (expanded) stringResource(R.string.tools_collapse) else stringResource(R.string.tools_view_count_fmt, pendingCount),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ledgerColors.warning
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded && pendingCount > 0) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val displayedList = if (showAll) pendingItems else pendingItems.take(5)
                    displayedList.forEach { item ->
                        val isPending = item.sourceType == "pending" || item.isPendingOnHold
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            val rawBadgeText = when {
                                                item.reviewReason == "suspected_duplicate" || item.suspectedDuplicateId != null -> stringResource(R.string.tools_reason_suspected_dup)
                                                item.reviewReason == "unmatched_account" -> stringResource(R.string.tools_reason_unmatched_acc)
                                                isPending -> stringResource(R.string.tools_reason_pending_transfer)
                                                else -> stringResource(R.string.tools_reason_unclassified)
                                            }
                                            val badgeText = rawBadgeText.replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), "")
                                            val badgeIcon = when {
                                                item.reviewReason == "suspected_duplicate" || item.suspectedDuplicateId != null -> Icons.Rounded.WarningAmber
                                                item.reviewReason == "unmatched_account" -> Icons.Rounded.AccountBalance
                                                isPending -> Icons.Rounded.SwapHoriz
                                                else -> Icons.Rounded.HelpOutline
                                            }
                                            val badgeBg = when {
                                                item.reviewReason == "suspected_duplicate" || item.suspectedDuplicateId != null -> ledgerColors.warningBg
                                                item.reviewReason == "unmatched_account" -> ledgerColors.infoBg
                                                isPending -> ledgerColors.warningBg
                                                else -> ledgerColors.expenseBg
                                            }
                                            val badgeFg = when {
                                                item.reviewReason == "suspected_duplicate" || item.suspectedDuplicateId != null -> ledgerColors.warning
                                                item.reviewReason == "unmatched_account" -> ledgerColors.info
                                                isPending -> ledgerColors.warning
                                                else -> ledgerColors.expense
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = badgeBg,
                                                modifier = Modifier.padding(end = 6.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = badgeIcon,
                                                        contentDescription = null,
                                                        tint = badgeFg,
                                                        modifier = Modifier.size(11.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(3.dp))
                                                    Text(
                                                        text = badgeText,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = badgeFg
                                                    )
                                                }
                                            }
                                            Text(
                                                text = item.note.ifBlank { if (isPending) stringResource(R.string.tools_default_transfer_note) else stringResource(R.string.tools_default_captured_note) },
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "${item.date} · ${item.category.ifBlank { if (isPending) stringResource(R.string.type_transfer) else stringResource(R.string.uncategorized_status) }}",
                                            fontSize = 12.sp,
                                            color = ledgerColors.textMuted
                                        )
                                    }
                                    Text(
                                        text = String.format(Locale.getDefault(), "-RM %.2f", item.amount),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ledgerColors.expense
                                    )
                                }

                                if (item.suspectedDuplicateId != null || item.reviewReason == "suspected_duplicate") {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = stringResource(R.string.tools_pending_ref_record_fmt, item.suspectedDuplicateId ?: 0, item.suspectedDuplicateNote ?: stringResource(R.string.records_badge_manual)),
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isPending) {
                                        if (item.reviewReason == "suspected_duplicate" || item.suspectedDuplicateId != null) {
                                            OutlinedButton(
                                                onClick = { onItemAction(item.id, "mark-not-duplicate") },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier.height(48.dp)
                                            ) {
                                                Text(stringResource(R.string.tools_mark_not_duplicate), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Button(
                                                onClick = { onItemAction(item.id, "merge") },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(8.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                                                modifier = Modifier.height(48.dp)
                                            ) {
                                                Text(stringResource(R.string.tools_merge_duplicate), fontSize = 12.sp, color = Color.White)
                                            }
                                        } else {
                                            OutlinedButton(
                                                onClick = { onItemAction(item.id, "ignore") },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier.height(48.dp)
                                            ) {
                                                Text(stringResource(R.string.tools_self_transfer), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                            OutlinedButton(
                                                onClick = { onItemAction(item.id, "transfer") },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier.height(48.dp)
                                            ) {
                                                Text(stringResource(R.string.tools_internal_transfer), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Button(
                                                onClick = { onItemAction(item.id, "confirm") },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(8.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                                                modifier = Modifier.height(48.dp)
                                            ) {
                                                Text(stringResource(R.string.tools_record_as_expense), fontSize = 12.sp, color = Color.White)
                                            }
                                        }
                                    } else {
                                        Button(
                                            onClick = { onCategorizeItem(item) },
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(stringResource(R.string.tools_go_categorize), fontSize = 12.sp, color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (pendingItems.size > 5) {
                        TextButton(
                            onClick = { showAll = !showAll },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(
                                text = if (showAll) stringResource(R.string.tools_collapse_top5) else stringResource(R.string.tools_expand_all_fmt, pendingItems.size),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Component: 拍小票 AI 识别 Banner
// -----------------------------------------------------------------------------
@Composable
fun ReceiptOcrBannerCard(
    onScanReceipt: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = ledgerColors.infoBg),
        border = BorderStroke(1.dp, ledgerColors.infoBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(ledgerColors.brandSolid),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = stringResource(R.string.tools_ocr_camera_desc),
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = stringResource(R.string.tools_ocr_title),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.tools_ocr_desc),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Button(
                onClick = onScanReceipt,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(stringResource(R.string.tools_ocr_btn), fontSize = 13.sp, color = Color.White)
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Component: 订阅与周期记账
// -----------------------------------------------------------------------------
@Composable
fun SubscriptionsCard(
    subscriptions: List<SubscriptionRecord>,
    totalMonthly: Double,
    totalMonthlySavings: Double = 0.0,
    totalMonthlyIncome: Double = 0.0,
    errorMessage: String? = null,
    onRetry: () -> Unit = {},
    onOpenManage: () -> Unit = {}
) {
    val ledgerColors = LocalLedgerColors.current
    var expanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showMatchDialog by remember { mutableStateOf(false) }
    var isLoadingMatches by remember { mutableStateOf(false) }
    var matchRecords by remember { mutableStateOf<List<TransactionMatchRecord>>(emptyList()) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenManage() },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Repeat,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.tools_subscriptions_title),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (errorMessage != null) "${stringResource(R.string.records_load_error_prefix).trimEnd()} $errorMessage"
                                   else stringResource(R.string.tools_subs_summary_fmt, String.format(Locale.getDefault(), "%.2f", totalMonthly), String.format(Locale.getDefault(), "%.2f", totalMonthlySavings), String.format(Locale.getDefault(), "%.2f", totalMonthlyIncome)),
                            fontSize = 12.sp,
                            color = if (errorMessage != null) ledgerColors.expense else ledgerColors.textMuted
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenManage) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.tools_add_subscription_desc),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (subscriptions.isNotEmpty()) {
                        IconButton(onClick = { expanded = !expanded }) {
                            Icon(
                                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = ledgerColors.textMuted
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = expanded && subscriptions.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    subscriptions.forEach { sub ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp))
                                .clickable { onOpenManage() }
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sub.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.tools_sub_next_billing_fmt, sub.nextBillingDate, CategoryUiHelper.getLocalizedCategoryName(context, sub.category)),
                                    fontSize = 11.sp,
                                    color = ledgerColors.textMuted
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = String.format(Locale.getDefault(), "RM %.2f", sub.cost),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.tools_click_to_manage),
                                    fontSize = 10.sp,
                                    color = ledgerColors.textSubtle
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Button(
                        onClick = {
                            isLoadingMatches = true
                            showMatchDialog = true
                            scope.launch {
                                val res = NativeLedgerApi.getSubscriptionMatches(context)
                                isLoadingMatches = false
                                matchRecords = res.getOrDefault(emptyList())
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(38.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(14.dp), tint = Color.White)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.tools_smart_match_btn), fontSize = 12.sp, color = Color.White)
                    }
                }
            }
        }
    }

    if (showMatchDialog) {
        AlertDialog(
            onDismissRequest = { showMatchDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.tools_smart_match_title), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                }
            },
            text = {
                if (isLoadingMatches) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                } else if (matchRecords.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircleOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = stringResource(R.string.tools_smart_match_empty).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), ""),
                            fontSize = 13.sp,
                            color = ledgerColors.textMuted,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(matchRecords) { match ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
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
                                                imageVector = Icons.Rounded.CalendarMonth,
                                                contentDescription = null,
                                                tint = ledgerColors.textMuted,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "${match.txDate} · ${match.txNote.ifEmpty { stringResource(R.string.type_expense) }}",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = "- RM ${String.format(Locale.getDefault(), "%.2f", match.txAmount)}",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = ledgerColors.expense
                                        )
                                    }

                                    if (match.matchedSubId != null) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        if (match.matchedSubTargetToCancel) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = ledgerColors.expenseBg,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.WarningAmber,
                                                        contentDescription = null,
                                                        tint = ledgerColors.expense,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = stringResource(R.string.tools_smart_match_warning).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), ""),
                                                        fontSize = 11.sp,
                                                        color = ledgerColors.expense,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                }
                                            }
                                        } else {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Rounded.AutoAwesome,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = stringResource(R.string.tools_match_sub_fmt, match.matchedSubName ?: "", match.matchedSubNextBilling ?: "-").replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), ""),
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(6.dp))
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    val res = NativeLedgerApi.applySubscriptionMatch(context, match.matchedSubId, match.txId)
                                                    if (res.isSuccess) {
                                                        Toast.makeText(context, context.getString(R.string.tools_postpone_sub_success), Toast.LENGTH_SHORT).show()
                                                        matchRecords = matchRecords.filter { it.txId != match.txId }
                                                    } else {
                                                        Toast.makeText(context, context.getString(R.string.tools_operation_failed_fmt, res.exceptionOrNull()?.message ?: ""), Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth().height(32.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(stringResource(R.string.tools_postpone_sub_btn), fontSize = 11.sp, color = Color.White)
                                        }
                                    } else if (match.matchedInstId != null) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = stringResource(R.string.tools_match_inst_fmt, match.matchedInstTitle ?: "", match.matchedInstNextPeriod ?: 0, match.matchedInstTenure ?: 0),
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    val res = NativeLedgerApi.applyInstallmentMatch(context, match.matchedInstId, match.txId)
                                                    if (res.isSuccess) {
                                                        Toast.makeText(context, context.getString(R.string.tools_advance_inst_success), Toast.LENGTH_SHORT).show()
                                                        matchRecords = matchRecords.filter { it.txId != match.txId }
                                                    } else {
                                                        Toast.makeText(context, context.getString(R.string.tools_operation_failed_fmt, res.exceptionOrNull()?.message ?: ""), Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth().height(32.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(stringResource(R.string.tools_record_inst_paid_btn), fontSize = 11.sp, color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMatchDialog = false }) {
                    Text(stringResource(R.string.tools_close_btn), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

// -----------------------------------------------------------------------------
// Component: 分期与债务追踪
// -----------------------------------------------------------------------------
@Composable
fun InstallmentsCard(
    installments: List<InstallmentRecord>,
    totalRemaining: Double,
    errorMessage: String? = null,
    onRetry: () -> Unit = {},
    onOpenManage: () -> Unit = {}
) {
    val ledgerColors = LocalLedgerColors.current
    var expanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenManage() },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(ledgerColors.warningBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.DateRange,
                            contentDescription = null,
                            tint = ledgerColors.warning,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.tools_inst_title),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (errorMessage != null) "${stringResource(R.string.records_load_error_prefix).trimEnd()} $errorMessage"
                                   else stringResource(R.string.tools_inst_summary_fmt, String.format(Locale.getDefault(), "%.2f", totalRemaining), installments.size),
                            fontSize = 12.sp,
                            color = if (errorMessage != null) ledgerColors.expense else ledgerColors.textMuted
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenManage) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.tools_add_installment_desc),
                            tint = ledgerColors.warning
                        )
                    }
                    if (installments.isNotEmpty()) {
                        IconButton(onClick = { expanded = !expanded }) {
                            Icon(
                                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = ledgerColors.textMuted
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = expanded && installments.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    installments.forEach { inst ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp))
                                .clickable { onOpenManage() }
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = inst.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.tools_inst_item_progress_fmt, inst.paidPeriods, inst.tenureMonths, String.format(Locale.getDefault(), "%.2f", inst.monthlyAmount)),
                                    fontSize = 11.sp,
                                    color = ledgerColors.textMuted
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = String.format(Locale.getDefault(), "RM %.2f", inst.remainingAmount),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ledgerColors.expense
                                )
                                Text(
                                    text = stringResource(R.string.tools_click_to_edit_inst),
                                    fontSize = 10.sp,
                                    color = ledgerColors.textSubtle
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}




// -----------------------------------------------------------------------------
// Component: 自动化与设备权限卡片
// -----------------------------------------------------------------------------
@Composable
fun AutomationSettingsCard(
    isListening: Boolean,
    isBatteryOptimized: Boolean,
    canDrawOverlays: Boolean,
    onManageListener: () -> Unit,
    onManageBattery: () -> Unit,
    onManageOverlay: () -> Unit,
    onOpenAppSelection: () -> Unit,
    onOpenLogs: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.tools_guardian_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.tools_guardian_subtitle),
                fontSize = 12.sp,
                color = ledgerColors.textMuted
            )

            Spacer(modifier = Modifier.height(14.dp))

            // 1. 通知监听服务
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (isListening) ledgerColors.income else ledgerColors.expense)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.tools_listener_service),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isListening) stringResource(R.string.tools_listener_running) else stringResource(R.string.tools_listener_disabled),
                            fontSize = 11.sp,
                            color = if (isListening) ledgerColors.income else ledgerColors.expense
                        )
                    }
                }
                TextButton(onClick = onManageListener) {
                    Text(stringResource(R.string.tools_setting_btn), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

            // 2. 电池优化白名单
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.tools_battery_whitelist),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isBatteryOptimized) stringResource(R.string.tools_battery_exempted) else stringResource(R.string.tools_battery_not_exempted),
                        fontSize = 11.sp,
                        color = if (isBatteryOptimized) ledgerColors.income else ledgerColors.warning
                    )
                }
                TextButton(onClick = onManageBattery) {
                    Text(stringResource(R.string.tools_optimize_btn), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

            // 3. 悬浮窗快速确认
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.tools_overlay_popup),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (canDrawOverlays) stringResource(R.string.tools_overlay_enabled) else stringResource(R.string.tools_overlay_disabled),
                        fontSize = 11.sp,
                        color = if (canDrawOverlays) ledgerColors.income else ledgerColors.textMuted
                    )
                }
                TextButton(onClick = onManageOverlay) {
                    Text(stringResource(R.string.tools_permission_btn), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

            // 4. 快捷入口：监控应用与抓取日志
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenAppSelection,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Icon(imageVector = Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.tools_monitored_apps), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = onOpenLogs,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Icon(imageVector = Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.tools_capture_logs), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Component: 服务器连接配置卡片
// -----------------------------------------------------------------------------
@Composable
fun ServerSettingsCard(
    serverUrl: String,
    apiKey: String,
    onEditConfig: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.tools_server_conn),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = serverUrl.ifBlank { stringResource(R.string.tools_not_configured) },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = onEditConfig,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(stringResource(R.string.tools_edit_btn), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "API Key: " + if (apiKey.isNotEmpty()) "${apiKey.take(4)}••••••••" else stringResource(R.string.tools_not_set),
                fontSize = 11.sp,
                color = ledgerColors.textSubtle
            )
        }
    }
}

// -----------------------------------------------------------------------------
// -----------------------------------------------------------------------------
// Component: 全功能账本大厅直达与高级功能矩阵
// -----------------------------------------------------------------------------
@Composable
fun FullLedgerFeaturesCard(
    onOpenFullLedger: () -> Unit,
    onOpenFeature: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = ledgerColors.incomeBg),
        border = BorderStroke(1.dp, ledgerColors.incomeBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Emerald600),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Dashboard,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.tools_grand_hall_title),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.tools_grand_hall_desc),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onOpenFullLedger,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Emerald600, contentColor = Color.White)
            ) {
                Icon(Icons.Default.AccountBalance, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.tools_enter_grand_hall), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(stringResource(R.string.tools_quick_shortcuts), fontSize = 11.sp, color = ledgerColors.textMuted, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.height(6.dp))

            val quickLinks = listOf(
                Triple(stringResource(R.string.quick_subscriptions), "/subscriptions", MaterialTheme.colorScheme.primary),
                Triple(stringResource(R.string.quick_liabilities), "/liabilities", ledgerColors.expense),
                Triple(stringResource(R.string.quick_insights), "/categories/insights", MaterialTheme.colorScheme.primary),
                Triple(stringResource(R.string.quick_categories), "/categories", ledgerColors.warning),
                Triple(stringResource(R.string.quick_import), "/import", MaterialTheme.colorScheme.onSurfaceVariant),
                Triple(stringResource(R.string.quick_user_binding), "settings", ledgerColors.income)
            )

            val chunked = quickLinks.chunked(3)
            chunked.forEach { rowLinks ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rowLinks.forEach { (label, route, color) ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    if (route == "settings") onOpenSettings() else onOpenFeature(route)
                                }
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = color,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Component: 外观主题选择卡片 (Appearance / Dark Mode Settings)
// -----------------------------------------------------------------------------
@Composable
fun AppearanceSettingsCard(
    currentMode: String,
    onSelectMode: (String) -> Unit
) {
    val options = listOf(
        ThemePreferenceStore.MODE_SYSTEM to stringResource(R.string.appearance_mode_system),
        ThemePreferenceStore.MODE_LIGHT to stringResource(R.string.appearance_mode_light),
        ThemePreferenceStore.MODE_DARK to stringResource(R.string.appearance_mode_dark)
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DarkMode,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.appearance_settings_title),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    options.forEach { (modeKey, label) ->
                        val isSelected = currentMode == modeKey
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .clickable { onSelectMode(modeKey) }
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Component: 界面语言选择卡片 (Language Settings)
// -----------------------------------------------------------------------------
@Composable
fun LanguageSettingsCard(
    currentLang: String,
    onSelectLanguage: (String) -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    var showDialog by remember { mutableStateOf(false) }
    val langLabel = when (currentLang) {
        "en" -> "English"
        "ms" -> "Bahasa Melayu"
        else -> "中文 (简体)"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(
                            text = stringResource(R.string.language_settings_title),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = langLabel,
                            fontSize = 12.sp,
                            color = ledgerColors.textMuted
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                OutlinedButton(
                    onClick = { showDialog = true },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Text(
                        text = stringResource(R.string.language_switch_btn),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }

    if (showDialog) {
        val langs = listOf(
            "zh" to stringResource(R.string.lang_zh),
            "en" to stringResource(R.string.lang_en),
            "ms" to stringResource(R.string.lang_ms)
        )
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.language_select_dialog_title),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    langs.forEach { (code, name) ->
                        val isSelected = code == currentLang
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showDialog = false
                                    onSelectLanguage(code)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = name,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text(text = stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}

// -----------------------------------------------------------------------------
// Component: 快速归类弹窗 (Quick Categorize)
// -----------------------------------------------------------------------------
@Composable
fun QuickCategorizeDialog(
    item: UncategorizedItem,
    userCategories: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onConfirmCategory: (String) -> Unit
) {
    val context = LocalContext.current
    val ledgerColors = LocalLedgerColors.current
    var customCategory by remember { mutableStateOf("") }
    val displayCategories = remember(userCategories) {
        val cleanList = userCategories.map { CategoryUiHelper.cleanCategoryName(it) }.filter { it.isNotBlank() }
        if (cleanList.isNotEmpty()) {
            cleanList
        } else {
            listOf("餐饮", "交通", "杂货", "账单", "购物", "娱乐", "医疗", "居家", "数码", "理财", "教育", "其他")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text(stringResource(R.string.tools_pick_category_title), fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${item.note.ifBlank { stringResource(R.string.tools_unnamed_expense) }} · RM ${String.format(Locale.getDefault(), "%.2f", item.amount)}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // 自定义分类输入框
                OutlinedTextField(
                    value = customCategory,
                    onValueChange = { customCategory = it },
                    placeholder = { Text(stringResource(R.string.tools_custom_category_placeholder), fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    colors = ledgerInputColors(),
                    trailingIcon = {
                        if (customCategory.isNotBlank()) {
                            IconButton(onClick = { onConfirmCategory(CategoryUiHelper.cleanCategoryName(customCategory)) }) {
                                Icon(Icons.Default.Check, contentDescription = stringResource(R.string.common_confirm), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    },
                    singleLine = true
                )

                val chunked = displayCategories.chunked(3)
                chunked.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        row.forEach { catName ->
                            val iconSpec = CategoryUiHelper.getCategoryIconSpec(catName, isDark = ledgerColors.isDark)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onConfirmCategory(catName) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = iconSpec.icon,
                                        contentDescription = null,
                                        tint = iconSpec.tint,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = CategoryUiHelper.getLocalizedCategoryName(context, catName),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        repeat(3 - row.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (customCategory.isNotBlank()) {
                Button(
                    onClick = { onConfirmCategory(customCategory.trim()) },
                    colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(stringResource(R.string.tools_use_custom_category_fmt, customCategory.trim()))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

// -----------------------------------------------------------------------------
// Dialog: 修改服务器与 API Key
// -----------------------------------------------------------------------------
@Composable
fun ServerConfigDialog(
    initialUrl: String,
    initialKey: String,
    initialWifiOnly: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean) -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    var url by remember { mutableStateOf(initialUrl) }
    var key by remember { mutableStateOf(initialKey) }
    var wifiOnly by remember { mutableStateOf(initialWifiOnly) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Text(stringResource(R.string.tools_config_title), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.tools_server_url_label)) },
                    placeholder = { Text(stringResource(R.string.tools_server_url_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ledgerInputColors()
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text(stringResource(R.string.tools_api_key_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ledgerInputColors()
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { wifiOnly = !wifiOnly }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.tools_wifi_only_title), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            Text(stringResource(R.string.tools_wifi_only_desc), fontSize = 11.sp, color = ledgerColors.textMuted)
                        }
                        Switch(
                            checked = wifiOnly,
                            onCheckedChange = { wifiOnly = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ledgerColors.brandSolid
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(url.trim(), key.trim(), wifiOnly)
                },
                colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White)
            ) {
                Text(stringResource(R.string.tools_save_config), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

// -----------------------------------------------------------------------------
// Component: 回收站管理卡片 (Recycle Bin Card)
// -----------------------------------------------------------------------------
@Composable
fun RecycleBinCard(
    onOpenRecycleBin: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(ledgerColors.expenseBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = stringResource(R.string.tools_recycle_bin),
                        tint = ledgerColors.expense,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = stringResource(R.string.tools_recycle_bin),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.tools_recycle_bin_desc),
                        fontSize = 12.sp,
                        color = ledgerColors.textMuted
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenRecycleBin,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.tools_view_btn),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Dialog: 回收站详情与恢复/彻底销毁 (Recycle Bin Dialog)
// -----------------------------------------------------------------------------
@Composable
fun RecycleBinDialog(
    onDismiss: () -> Unit
) {
    RecycleBinPage(onBack = onDismiss)
}

@Composable
fun CategoryRulesCard(
    onOpenCategoryRules: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenCategoryRules() }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Category,
                        contentDescription = stringResource(R.string.tools_category_rules),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = stringResource(R.string.tools_category_rules),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.tools_category_rules_desc),
                        fontSize = 12.sp,
                        color = ledgerColors.textMuted
                    )
                }
            }
            IconButton(
                onClick = onOpenCategoryRules,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = ledgerColors.textSubtle,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun CategoryRulesDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ledgerColors = LocalLedgerColors.current
    var rules by remember { mutableStateOf<List<CategoryRuleRecord>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var ruleToDelete by remember { mutableStateOf<CategoryRuleRecord?>(null) }
    var showApplyAllConfirm by remember { mutableStateOf(false) }
    var isOperating by remember { mutableStateOf(false) }

    fun loadRules() {
        isLoading = true
        errorMessage = null
        scope.launch {
            val res = NativeLedgerApi.getCategoryRules(context, search = searchQuery.ifBlank { null })
            isLoading = false
            res.onSuccess {
                rules = it
            }.onFailure {
                errorMessage = it.message ?: context.getString(R.string.tools_rules_load_failed)
            }
        }
    }

    LaunchedEffect(searchQuery) {
        loadRules()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Category,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.tools_category_rules),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.category_rules_add_btn),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 280.dp, max = 520.dp)
            ) {
                // 搜索输入框
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(R.string.tools_search_rules_placeholder), fontSize = 13.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    singleLine = true,
                    colors = ledgerInputColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.tools_rules_count_fmt, rules.size),
                        fontSize = 12.sp,
                        color = ledgerColors.textMuted,
                        fontWeight = FontWeight.Medium
                    )
                    TextButton(
                        onClick = { showApplyAllConfirm = true },
                        enabled = !isOperating && rules.isNotEmpty(),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(
                            text = "⚡ " + stringResource(R.string.category_rules_apply_all_btn),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))

                if (isLoading) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                } else if (errorMessage != null) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(text = errorMessage ?: "", color = ledgerColors.expense, fontSize = 13.sp)
                    }
                } else if (rules.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = stringResource(R.string.category_rules_empty_title), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(text = stringResource(R.string.category_rules_empty_desc), fontSize = 12.sp, color = ledgerColors.textSubtle)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(rules) { r ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = r.merchantPattern,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            val typeLabel = when (r.matchType) {
                                                "exact" -> stringResource(R.string.tools_rule_type_exact)
                                                "regex" -> stringResource(R.string.tools_rule_type_regex)
                                                else -> stringResource(R.string.tools_rule_type_contains)
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .background(ledgerColors.infoBg, RoundedCornerShape(4.dp))
                                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                            ) {
                                                Text(text = typeLabel, fontSize = 10.sp, color = ledgerColors.info, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "→ ${r.category}",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(R.string.tools_rule_hit_count_fmt, r.applyCount),
                                                fontSize = 11.sp,
                                                color = ledgerColors.textSubtle
                                            )
                                        }
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        // 追溯历史按钮
                                        IconButton(
                                            onClick = {
                                                scope.launch {
                                                    isOperating = true
                                                    val res = NativeLedgerApi.applyCategoryRuleHistory(
                                                        context = context,
                                                        pattern = r.merchantPattern,
                                                        category = r.category,
                                                        matchType = r.matchType,
                                                        onlyUncategorized = true
                                                    )
                                                    isOperating = false
                                                    res.onSuccess { json ->
                                                        val count = json.optInt("count", 0)
                                                        Toast.makeText(context, context.getString(R.string.tools_rule_retrace_success_fmt, count), Toast.LENGTH_SHORT).show()
                                                        loadRules()
                                                    }.onFailure {
                                                        Toast.makeText(context, "${context.getString(R.string.common_failed)}: ${it.message}", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.FlashOn,
                                                contentDescription = stringResource(R.string.tools_rule_retrace_btn),
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }

                                        // 删除按钮
                                        IconButton(
                                            onClick = { ruleToDelete = r },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteOutline,
                                                contentDescription = stringResource(R.string.tools_rule_delete_btn),
                                                tint = ledgerColors.expense,
                                                modifier = Modifier.size(20.dp)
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
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(text = stringResource(R.string.common_close), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )

    // 新增规则弹窗
    if (showAddDialog) {
        var patternInput by remember { mutableStateOf("") }
        var categoryInput by remember { mutableStateOf("") }
        var matchTypeInput by remember { mutableStateOf("contains") }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(text = stringResource(R.string.tools_rule_add_title), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = patternInput,
                        onValueChange = { patternInput = it },
                        label = { Text(stringResource(R.string.tools_rule_pattern_label)) },
                        placeholder = { Text(stringResource(R.string.tools_rule_pattern_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        colors = ledgerInputColors()
                    )
                    OutlinedTextField(
                        value = categoryInput,
                        onValueChange = { categoryInput = it },
                        label = { Text(stringResource(R.string.tools_rule_target_cat_label)) },
                        placeholder = { Text(stringResource(R.string.tools_rule_target_cat_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        colors = ledgerInputColors()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("contains" to stringResource(R.string.tools_rule_match_contains), "exact" to stringResource(R.string.tools_rule_match_exact)).forEach { (type, label) ->
                            val selected = matchTypeInput == type
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                                    .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                                    .clickable { matchTypeInput = type }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val p = patternInput.trim()
                        val c = categoryInput.trim()
                        if (p.isNotEmpty() && c.isNotEmpty()) {
                            scope.launch {
                                val res = NativeLedgerApi.saveCategoryRule(
                                    context = context,
                                    pattern = p,
                                    category = c,
                                    matchType = matchTypeInput,
                                    isActive = true
                                )
                                res.onSuccess {
                                    Toast.makeText(context, context.getString(R.string.tools_rule_saved), Toast.LENGTH_SHORT).show()
                                    showAddDialog = false
                                    loadRules()
                                }.onFailure {
                                    Toast.makeText(context, "${context.getString(R.string.common_failed)}: ${it.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.common_save), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAddDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // 删除确认弹窗
    ruleToDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { ruleToDelete = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(text = stringResource(R.string.tools_rule_delete_confirm_title), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) },
            text = { Text(stringResource(R.string.tools_rule_delete_confirm_msg_fmt, r.merchantPattern), color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            val res = NativeLedgerApi.deleteCategoryRule(context, r.merchantPattern)
                            ruleToDelete = null
                            res.onSuccess {
                                Toast.makeText(context, context.getString(R.string.tools_rule_deleted), Toast.LENGTH_SHORT).show()
                                loadRules()
                            }.onFailure {
                                Toast.makeText(context, "${context.getString(R.string.common_failed)}: ${it.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { ruleToDelete = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // 全量重筛确认弹窗
    if (showApplyAllConfirm) {
        AlertDialog(
            onDismissRequest = { showApplyAllConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(text = stringResource(R.string.tools_rule_rescreen_title), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) },
            text = { Text(stringResource(R.string.tools_rule_rescreen_msg), color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = {
                Button(
                    onClick = {
                        showApplyAllConfirm = false
                        scope.launch {
                            isOperating = true
                            val res = NativeLedgerApi.applyAllCategoryRulesHistory(context, onlyUncategorized = true)
                            isOperating = false
                            res.onSuccess { json ->
                                val count = json.optInt("count", 0)
                                Toast.makeText(context, context.getString(R.string.tools_rule_rescreen_success_fmt, count), Toast.LENGTH_SHORT).show()
                                loadRules()
                            }.onFailure {
                                Toast.makeText(context, "${context.getString(R.string.common_failed)}: ${it.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.tools_rule_rescreen_confirm_btn), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showApplyAllConfirm = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.common_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}


// -----------------------------------------------------------------------------
// Component: 预算规划与控制中心 (Budget Management Card)
// -----------------------------------------------------------------------------
@Composable
fun BudgetManagementCard(
    onOpenBudget: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenBudget),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Savings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.budget_title),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.budget_subtitle),
                    fontSize = 12.sp,
                    color = ledgerColors.textMuted
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = ledgerColors.textSubtle,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

// -----------------------------------------------------------------------------
// Component: 账户与资产管理 (Accounts & Balances Card)
// -----------------------------------------------------------------------------
@Composable
fun AccountsToolCard(
    onOpenAccounts: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenAccounts),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.AccountBalanceWallet,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.tools_accounts_title),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.tools_accounts_desc),
                    fontSize = 12.sp,
                    color = ledgerColors.textMuted
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = ledgerColors.textSubtle,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

// -----------------------------------------------------------------------------
// Component: 桌面微组件定制与实时预览 (Widget Customization Card)
// -----------------------------------------------------------------------------
@Composable
fun WidgetCustomizationCard(
    onOpenWidgetCustomization: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenWidgetCustomization),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.DashboardCustomize,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.tools_widget_customization),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.tools_widget_customization_desc),
                    fontSize = 12.sp,
                    color = ledgerColors.textMuted
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = ledgerColors.textSubtle,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}


// -----------------------------------------------------------------------------
// Dialog: 预算规划与管理中心 (Budget Management Dialog)
// -----------------------------------------------------------------------------
@Composable
fun BudgetManagementDialog(
    onDismiss: () -> Unit
) {
    BudgetManagementPage(onBack = onDismiss)
}

@Composable
private fun MoreSectionHeader(title: String) {
    val cleanTitle = title.replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), "")
    val sectionIcon = when {
        title.contains("💰") -> androidx.compose.material.icons.Icons.Rounded.AccountBalanceWallet
        title.contains("🛠") -> androidx.compose.material.icons.Icons.Rounded.Build
        title.contains("⚙") -> androidx.compose.material.icons.Icons.Rounded.Tune
        else -> null
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(horizontal = 2.dp)
    ) {
        if (sectionIcon != null) {
            Icon(
                imageVector = sectionIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
        }
        Text(
            text = cleanTitle,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun FinanceBentoTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column {
                Text(
                    text = title,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = ledgerColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun UtilitiesRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                color = ledgerColors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = ledgerColors.textSubtle,
            modifier = Modifier.size(16.dp)
        )
    }
}

// -----------------------------------------------------------------------------
// Dialog: 周期记账与订阅管理中心 (Subscription Management Dialog)
// -----------------------------------------------------------------------------
@Composable
fun SubscriptionManagementDialog(
    subscriptions: List<SubscriptionRecord>,
    fixedIncomes: List<FixedIncomeRecord> = emptyList(),
    userCategories: List<String>,
    onDismiss: () -> Unit
) {
    SubscriptionManagementPage(
        subscriptions = subscriptions,
        fixedIncomes = fixedIncomes,
        userCategories = userCategories,
        onBack = onDismiss
    )
}

// -----------------------------------------------------------------------------
// Dialog: 分期付款与债务管理中心 (Installment Management Dialog)
// -----------------------------------------------------------------------------
@Composable
fun InstallmentManagementDialog(
    installments: List<InstallmentRecord>,
    onDismiss: () -> Unit
) {
    InstallmentManagementPage(
        installments = installments,
        onBack = onDismiss
    )
}

private tailrec fun findActivity(context: Context?): android.app.Activity? {
    return when (context) {
        null -> null
        is android.app.Activity -> context
        is android.content.ContextWrapper -> findActivity(context.baseContext)
        else -> null
    }
}

private fun startActivitySafely(
    context: Context,
    primaryIntent: Intent,
    fallbackIntent: Intent? = null
) {
    val activity = findActivity(context)
    try {
        if (activity != null) {
            activity.startActivity(primaryIntent)
        } else {
            primaryIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(primaryIntent)
        }
    } catch (e: Exception) {
        Log.d("MoreToolsScreen", "Primary intent failed, trying fallback: ${e.message}", e)
        if (fallbackIntent != null) {
            try {
                if (activity != null) {
                    activity.startActivity(fallbackIntent)
                } else {
                    fallbackIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(fallbackIntent)
                }
            } catch (fallbackErr: Exception) {
                Log.d("MoreToolsScreen", "Fallback intent failed: ${fallbackErr.message}", fallbackErr)
            }
        }
    }
}
