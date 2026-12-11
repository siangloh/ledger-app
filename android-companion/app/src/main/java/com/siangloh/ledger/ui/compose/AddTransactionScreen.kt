package com.siangloh.ledger.ui.compose

import android.app.DatePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.R
import com.siangloh.ledger.NetworkHelper
import com.siangloh.ledger.data.AccountRecord
import com.siangloh.ledger.data.AndroidSavingsGoal
import com.siangloh.ledger.data.AndroidSavingsGoalStore
import com.siangloh.ledger.data.AndroidTrip
import com.siangloh.ledger.data.AndroidTripStore
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.CategoryRecord
import com.siangloh.ledger.data.FixedSavingsRecord
import com.siangloh.ledger.data.LocalLedgerRepository
import com.siangloh.ledger.data.NativeLedgerApi
import com.siangloh.ledger.data.ServerValidationException
import com.siangloh.ledger.data.entities.PendingTransaction
import com.siangloh.ledger.sync.SyncWorker
import com.siangloh.ledger.ui.compose.components.BrandIcon
import com.siangloh.ledger.ui.compose.components.LedgerExpandChevron
import com.siangloh.ledger.ui.compose.components.LedgerMotion
import com.siangloh.ledger.ui.compose.components.SourceBrandBadgeHelper
import com.siangloh.ledger.ui.compose.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.*
import com.siangloh.ledger.ui.compose.components.AppToastManager

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTransactionScreen(
    openSplitBillToken: Int = 0,
    onFinished: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 采用 TransactionDraftHolder 保持跨 Tab、查账返回与屏幕旋转时的草稿稳定
    val draft = TransactionDraftHolder

    var accounts by remember { mutableStateOf<List<AccountRecord>>(emptyList()) }
    var expenseCategories by remember { mutableStateOf<List<CategoryRecord>>(emptyList()) }
    var incomeCategories by remember { mutableStateOf<List<CategoryRecord>>(emptyList()) }
    var savingsCategories by remember { mutableStateOf<List<CategoryRecord>>(emptyList()) }
    var savingsGoals by remember { mutableStateOf<List<AndroidSavingsGoal>>(emptyList()) }
    var fixedSavingsList by remember { mutableStateOf<List<FixedSavingsRecord>>(emptyList()) }
    var activeTrip by remember { mutableStateOf<AndroidTrip?>(null) }
    var includeInTrip by remember { mutableStateOf(true) }
    var foreignAmountText by remember { mutableStateOf("") }
    var showAllCategories by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var addMode by rememberSaveable { mutableIntStateOf(if (openSplitBillToken > 0) 1 else 0) } // 0 = Manual Add, 1 = Split Bill
    var lastHandledSplitBillToken by rememberSaveable { mutableIntStateOf(openSplitBillToken) }
    var syncRefreshToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(openSplitBillToken) {
        if (openSplitBillToken > lastHandledSplitBillToken) {
            lastHandledSplitBillToken = openSplitBillToken
            addMode = 1
        }
    }

    LaunchedEffect(Unit) {
        draft.ensureInitialized(context)
        scope.launch {
            savingsGoals = withContext(Dispatchers.IO) {
                try {
                    AndroidSavingsGoalStore.getGoals(context)
                } catch (e: Exception) {
                    Log.w("AddTransactionScreen", "Failed to load savings goals: ${e.message}", e)
                    emptyList()
                }
            }
            fixedSavingsList = withContext(Dispatchers.IO) {
                try {
                    LocalLedgerRepository.getFixedSavingsWithBalances(context)
                } catch (e: Exception) {
                    Log.w("AddTransactionScreen", "Failed to load fixed savings: ${e.message}", e)
                    emptyList()
                }
            }
            activeTrip = withContext(Dispatchers.IO) {
                try {
                    AndroidTripStore.getActiveTrip(context)
                } catch (e: Exception) {
                    Log.w("AddTransactionScreen", "Failed to load active trip: ${e.message}", e)
                    null
                }
            }
            if (draft.selectedSavingsGoalId != null && savingsGoals.none { it.id == draft.selectedSavingsGoalId }) {
                draft.selectedSavingsGoalId = null
            }
            if (draft.selectedFixedSavingsName != null && fixedSavingsList.none { it.name.equals(draft.selectedFixedSavingsName, ignoreCase = true) }) {
                draft.selectedFixedSavingsName = null
            }

            NativeLedgerApi.getAccounts(context).onSuccess {
                accounts = it.accounts
                val defId = it.defaultAccountId
                if (draft.selectedAccountId == null && it.accounts.isNotEmpty()) {
                    draft.selectedAccountId = if (defId != null && it.accounts.any { a -> a.id == defId }) {
                        defId
                    } else {
                        it.accounts.first().id
                    }
                }
                if (it.defaultGroup != null && draft.incomeGroup == "main") {
                    draft.incomeGroup = it.defaultGroup
                }
                if (draft.selectedToAccountId == null && it.accounts.size > 1) {
                    val remaining = it.accounts.filter { a -> a.id != draft.selectedAccountId }
                    if (remaining.isNotEmpty()) {
                        draft.selectedToAccountId = remaining.first().id
                    }
                }
            }

            NativeLedgerApi.getCategories(context).onSuccess { catGroup ->
                expenseCategories = catGroup.expenses
                incomeCategories = catGroup.incomes
                savingsCategories = catGroup.savings
                if (draft.txType == "expense" && catGroup.expenses.isNotEmpty() && catGroup.expenses.none { it.name == draft.selectedCategory }) {
                    draft.selectedCategory = catGroup.expenses.first().name
                }
            }
        }
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                syncRefreshToken++
            }
        }
        val filter = IntentFilter("com.siangloh.ledger.DATA_SYNCED")
        try {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (e: Exception) {
            Log.w("AddTransactionScreen", "Failed to register DATA_SYNCED receiver: ${e.message}", e)
        }
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (e: Exception) {
                Log.d("AddTransactionScreen", "DATA_SYNCED receiver already unregistered: ${e.message}")
            }
        }
    }

    LaunchedEffect(syncRefreshToken) {
        if (syncRefreshToken > 0) {
            savingsGoals = withContext(Dispatchers.IO) {
                try {
                    AndroidSavingsGoalStore.getGoals(context)
                } catch (e: Exception) {
                    Log.w("AddTransactionScreen", "Failed to reload savings goals: ${e.message}", e)
                    savingsGoals
                }
            }
            fixedSavingsList = withContext(Dispatchers.IO) {
                try {
                    LocalLedgerRepository.getFixedSavingsWithBalances(context)
                } catch (e: Exception) {
                    Log.w("AddTransactionScreen", "Failed to reload fixed savings: ${e.message}", e)
                    fixedSavingsList
                }
            }
            if (draft.selectedSavingsGoalId != null && savingsGoals.none { it.id == draft.selectedSavingsGoalId }) {
                draft.selectedSavingsGoalId = null
            }
            if (draft.selectedFixedSavingsName != null && fixedSavingsList.none { it.name.equals(draft.selectedFixedSavingsName, ignoreCase = true) }) {
                draft.selectedFixedSavingsName = null
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            draft.persist(context)
        }
    }

    LaunchedEffect(draft.txType) {
        when (draft.txType) {
            "expense" -> {
                if (expenseCategories.isNotEmpty() && expenseCategories.none { it.name == draft.selectedCategory }) {
                    draft.selectedCategory = expenseCategories.first().name
                }
            }
            "income" -> {
                if (incomeCategories.isNotEmpty() && incomeCategories.none { it.name == draft.selectedCategory }) {
                    draft.selectedCategory = incomeCategories.first().name
                }
            }
            "savings" -> {
                if (savingsCategories.isNotEmpty() && savingsCategories.none { it.name == draft.selectedCategory }) {
                    draft.selectedCategory = savingsCategories.first().name
                } else if (savingsCategories.isEmpty()) {
                    draft.selectedCategory = "定期存款"
                }
            }
            "transfer" -> {
                draft.selectedCategory = "内部划转"
            }
        }
    }

    // 日期选择器逻辑：点击日期卡片即弹出原生日历弹窗
    fun showDatePicker() {
        val cal = Calendar.getInstance()
        try {
            val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).parse(draft.dateStr)
            if (parsed != null) cal.time = parsed
        } catch (e: Exception) {
            Log.d("AddTransactionScreen", "Fallback to current date for draft.dateStr=${draft.dateStr}", e)
        }

        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                val chosenCal = Calendar.getInstance().apply {
                    set(year, month, dayOfMonth)
                }
                draft.dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(chosenCal.time)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current

    val activeAccentColor = when (draft.txType) {
        "income" -> ledgerColors.income
        "transfer" -> colorScheme.onSurfaceVariant
        "savings" -> ledgerColors.savings
        else -> ledgerColors.expense
    }
    val activeAccentSubtle = when (draft.txType) {
        "income" -> ledgerColors.incomeBg
        "transfer" -> colorScheme.surfaceVariant
        "savings" -> ledgerColors.savingsBg
        else -> ledgerColors.expenseBg
    }

    Scaffold(
        containerColor = colorScheme.background,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colorScheme.surface)
                    .statusBarsPadding()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.add_title),
                            fontSize = 21.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colorScheme.onSurface,
                            letterSpacing = (-0.3).sp
                        )
                        if (addMode == 0 && (draft.amountText.isNotBlank() || draft.note.isNotBlank() || draft.tags.isNotBlank())) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable {
                                        draft.clear(context)
                                        foreignAmountText = ""
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.RestartAlt,
                                        contentDescription = null,
                                        tint = ledgerColors.textMuted,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.clear_draft),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    // 顶部双页签切换 (记一笔 | 拍照 AA 分账) —— 带弹性滑动胶囊指示器动画
                    val manualLabel = stringResource(R.string.add_tab_manual).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), "")
                    val splitLabel = stringResource(R.string.add_tab_split).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), "")
                    val modeTabs = listOf(
                        Triple(0, Icons.Default.EditNote, manualLabel),
                        Triple(1, Icons.AutoMirrored.Filled.ReceiptLong, splitLabel)
                    )
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .background(colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                            .padding(3.dp)
                    ) {
                        val modeTabWidth = maxWidth / modeTabs.size
                        val modeIndicatorOffset by animateDpAsState(
                            targetValue = modeTabWidth * addMode,
                            animationSpec = spring(
                                dampingRatio = 0.82f,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "modeTabIndicatorOffset"
                        )
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = colorScheme.surface,
                            shadowElevation = 1.5.dp,
                            modifier = Modifier
                                .width(modeTabWidth)
                                .fillMaxHeight()
                                .offset(x = modeIndicatorOffset)
                        ) {}

                        Row(modifier = Modifier.fillMaxSize()) {
                            modeTabs.forEach { (idx, icon, label) ->
                                val selected = addMode == idx
                                val iconTint by animateColorAsState(
                                    targetValue = if (selected) colorScheme.primary else ledgerColors.textMuted,
                                    animationSpec = tween(200),
                                    label = "modeTabIconColor"
                                )
                                val textColor by animateColorAsState(
                                    targetValue = if (selected) colorScheme.primary else colorScheme.onSurfaceVariant,
                                    animationSpec = tween(200),
                                    label = "modeTabTextColor"
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(9.dp))
                                        .clickable { addMode = idx }
                                        .padding(horizontal = 6.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = iconTint,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = label,
                                            fontSize = 13.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = textColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 四向语义分段器 (支出 / 收入 / 储蓄 / 内部划转) —— 仅保留胶囊滑块动画，不触发布局高度伸缩重排
                    if (addMode == 0) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val transferSolidColor = if (ledgerColors.isDark) Slate600 else Slate700
                        val types = listOf(
                            Triple("expense", stringResource(R.string.add_expense), ExpenseRed),
                            Triple("income", stringResource(R.string.add_income), IncomeGreen),
                            Triple("savings", stringResource(R.string.add_savings), ledgerColors.brandSolid),
                            Triple("transfer", stringResource(R.string.add_transfer), transferSolidColor)
                        )
                        val selectedTypeIdx = types.indexOfFirst { it.first == draft.txType }.coerceAtLeast(0)
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                                .background(colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                                .padding(3.dp)
                        ) {
                            val typeTabWidth = maxWidth / types.size
                            val typeIndicatorOffset by animateDpAsState(
                                targetValue = typeTabWidth * selectedTypeIdx,
                                animationSpec = spring(
                                    dampingRatio = 0.82f,
                                    stiffness = Spring.StiffnessMediumLow
                                ),
                                label = "txTypeIndicatorOffset"
                            )
                            val typePillColor by animateColorAsState(
                                targetValue = types[selectedTypeIdx].third,
                                animationSpec = tween(220),
                                label = "txTypePillColor"
                            )
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = typePillColor,
                                shadowElevation = 1.dp,
                                modifier = Modifier
                                    .width(typeTabWidth)
                                    .fillMaxHeight()
                                    .offset(x = typeIndicatorOffset)
                            ) {}

                            Row(modifier = Modifier.fillMaxSize()) {
                                types.forEach { (typeKey, label, _) ->
                                    val isSelected = draft.txType == typeKey
                                    val labelColor by animateColorAsState(
                                        targetValue = if (isSelected) Color.White else colorScheme.onSurfaceVariant,
                                        animationSpec = tween(180),
                                        label = "txTypeTextColor"
                                    )
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(9.dp))
                                            .clickable {
                                                draft.txType = typeKey
                                                if (typeKey != "expense") {
                                                    foreignAmountText = ""
                                                }
                                            }
                                            .padding(horizontal = 2.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = labelColor,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = colorScheme.outline, thickness = 1.dp)
            }
        },
        bottomBar = {
            if (addMode == 0) {
            val saveBtnColor by animateColorAsState(
                targetValue = when (draft.txType) {
                    "income" -> IncomeGreen
                    "transfer" -> if (ledgerColors.isDark) Slate600 else Slate800
                    "savings" -> ledgerColors.brandSolid
                    else -> ledgerColors.brandSolid
                },
                animationSpec = tween(220),
                label = "saveBtnColor"
            )
            // 底部常驻保存操作区：键盘弹出时自动跟随，绝对不遮挡最后一个输入字段
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colorScheme.surface)
                    .imePadding()
                    .navigationBarsPadding(),
                shadowElevation = 8.dp,
                color = colorScheme.surface
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Button(
                        onClick = {
                            val amt = draft.amountText.toDoubleOrNull() ?: 0.0
                            if (amt <= 0) {
                                AppToastManager.show("请输入大于 0 的有效金额")
                                return@Button
                            }
                            if (draft.txType == "transfer" && draft.selectedAccountId != null && draft.selectedAccountId == draft.selectedToAccountId) {
                                AppToastManager.error("转出账户与转入账户不能相同")
                                return@Button
                            }

                            isSaving = true
                            val txTypeSnapshot = draft.txType
                            val isFromSavingsSnapshot = draft.isFromSavings
                            val selectedGoalSnapshot = savingsGoals.firstOrNull { it.id == draft.selectedSavingsGoalId }
                            val selectedFixedSavingsSnapshot = draft.selectedFixedSavingsName?.takeIf { it.isNotBlank() }
                            val activeTripSnapshot = activeTrip
                            val includeInTripSnapshot = includeInTrip
                            val foreignAmtSnapshot = foreignAmountText.trim().toDoubleOrNull()
                            val baseTags = if (txTypeSnapshot == "expense") {
                                LocalLedgerRepository.withFromSavingsTag(
                                    draft.tags,
                                    isFromSavingsSnapshot,
                                    goalName = if (isFromSavingsSnapshot && selectedFixedSavingsSnapshot == null) selectedGoalSnapshot?.name else null,
                                    fixedSavingsName = if (isFromSavingsSnapshot) selectedFixedSavingsSnapshot else null
                                )
                            } else {
                                draft.tags.trim()
                            }
                            val finalTags = if (txTypeSnapshot == "expense" && activeTripSnapshot != null) {
                                AndroidTripStore.withTripTag(
                                    baseTags,
                                    if (includeInTripSnapshot) activeTripSnapshot.name else null
                                )
                            } else {
                                baseTags
                            }
                            val fxTagSuffix = if (
                                txTypeSnapshot == "expense" &&
                                includeInTripSnapshot &&
                                activeTripSnapshot != null &&
                                activeTripSnapshot.currency != "MYR" &&
                                foreignAmtSnapshot != null &&
                                foreignAmtSnapshot > 0.0
                            ) {
                                val fxFormatted = String.format(Locale.US, "%.2f", foreignAmtSnapshot)
                                    .trimEnd('0')
                                    .trimEnd('.')
                                "[${activeTripSnapshot.currency} $fxFormatted]"
                            } else {
                                ""
                            }
                            val baseNoteTrimmed = draft.note.trim()
                            val finalNoteOnline = if (fxTagSuffix.isNotEmpty() && !baseNoteTrimmed.contains(fxTagSuffix)) {
                                if (baseNoteTrimmed.isNotEmpty()) "$baseNoteTrimmed $fxTagSuffix" else fxTagSuffix
                            } else {
                                draft.note
                            }
                            scope.launch {
                                suspend fun applySavingsGoalBalanceChange() {
                                    if (txTypeSnapshot == "expense" && selectedFixedSavingsSnapshot != null) return
                                    val goal = selectedGoalSnapshot ?: return
                                    val delta = when {
                                        txTypeSnapshot == "expense" && isFromSavingsSnapshot -> -amt
                                        txTypeSnapshot == "savings" -> amt
                                        else -> 0.0
                                    }
                                    if (delta == 0.0) return
                                    withContext(Dispatchers.IO) {
                                        try {
                                            AndroidSavingsGoalStore.adjustAmount(context, goal.id, delta)
                                            AndroidSavingsGoalStore.syncWithServer(context)
                                        } catch (e: Exception) {
                                            Log.w("AddTransactionScreen", "Failed to adjust/sync savings goal ${goal.id}: ${e.message}", e)
                                        }
                                    }
                                }

                                val canUploadOnline = NetworkHelper.canSyncNow(context)
                                if (!canUploadOnline) {
                                    // 处于无网络或等待 WiFi 的离线状态：零延迟（0ms）直接存入本地 Room，不阻塞等待网络超时
                                    try {
                                        withContext(Dispatchers.IO) {
                                            val db = AppDatabase.getInstance(context)
                                            val fallbackNote = draft.note.trim().ifBlank {
                                                if (draft.txType == "transfer") "内部转账" else draft.selectedCategory
                                            }
                                            val rawNote = if (fxTagSuffix.isNotEmpty() && !fallbackNote.contains(fxTagSuffix)) {
                                                "$fallbackNote $fxTagSuffix"
                                            } else {
                                                fallbackNote
                                            }
                                            db.pendingTransactionDao().insert(
                                                PendingTransaction(
                                                    date = draft.dateStr,
                                                    type = draft.txType,
                                                    group_name = if (draft.txType == "income") draft.incomeGroup else "personal",
                                                    category = draft.selectedCategory,
                                                    amount = amt,
                                                    note = rawNote,
                                                    source = "offline_manual",
                                                    sync_status = "pending",
                                                    account_id = draft.selectedAccountId?.toLong(),
                                                    to_account_id = draft.selectedToAccountId?.toLong(),
                                                    tags = finalTags
                                                )
                                            )
                                        }
                                        applySavingsGoalBalanceChange()
                                        SyncWorker.enqueueSync(context)
                                        val wifiOnly = NetworkHelper.isWifiOnlySync(context)
                                        val tip = if (wifiOnly) {
                                            "💾 已保存至本地！连上 WiFi 后将自动上传同步到云端。"
                                        } else {
                                            "💾 当前离线，已保存至本地！连上网络后将自动上传同步到云端。"
                                        }
                                        AppToastManager.show(tip, isLong = true)
                                        draft.clear(context)
                                        foreignAmountText = ""
                                        isSaving = false
                                        onFinished()
                                    } catch (localErr: Exception) {
                                        Log.w("AddTransactionScreen", "Offline transaction save failed: ${localErr.message}", localErr)
                                        isSaving = false
                                        AppToastManager.show("本地保存失败：${localErr.message}", isLong = true)
                                    }
                                    return@launch
                                }

                                // 允许在线提交状态：直接提交至云端数据库
                                val res = NativeLedgerApi.addTransaction(
                                    context = context,
                                    type = draft.txType,
                                    amount = amt,
                                    category = draft.selectedCategory,
                                    date = draft.dateStr,
                                    note = finalNoteOnline,
                                    tags = finalTags,
                                    accountId = draft.selectedAccountId,
                                    toAccountId = if (draft.txType == "transfer") draft.selectedToAccountId else null,
                                    groupName = if (draft.txType == "income") draft.incomeGroup else null
                                )
                                res.onSuccess {
                                    applySavingsGoalBalanceChange()
                                    isSaving = false
                                    AppToastManager.show(context.getString(R.string.add_success))
                                    draft.clear(context)
                                    foreignAmountText = ""
                                    onFinished()
                                }.onFailure { err ->
                                    isSaving = false
                                    if (err is ServerValidationException) {
                                        // 服务端业务拒绝（如账户无效、余额不足、未登录等），明确提示用户，不伪称断网
                                        AppToastManager.error("⚠️ 提交未通过：${err.message}", isLong = true)
                                    } else if (!NetworkHelper.isOnline(context) || err is IOException || err.message?.contains("Unable to resolve host") == true) {
                                        // 真实的离线状态或网络突发波动：安全存入本地 Room 离线表，等待联网自动同步
                                        try {
                                            withContext(Dispatchers.IO) {
                                                val db = AppDatabase.getInstance(context)
                                                val fallbackNote = draft.note.trim().ifBlank {
                                                    if (draft.txType == "transfer") "内部转账" else draft.selectedCategory
                                                }
                                                val rawNote = if (fxTagSuffix.isNotEmpty() && !fallbackNote.contains(fxTagSuffix)) {
                                                    "$fallbackNote $fxTagSuffix"
                                                } else {
                                                    fallbackNote
                                                }
                                                db.pendingTransactionDao().insert(
                                                    PendingTransaction(
                                                        date = draft.dateStr,
                                                        type = draft.txType,
                                                        group_name = if (draft.txType == "income") draft.incomeGroup else "personal",
                                                        category = draft.selectedCategory,
                                                        amount = amt,
                                                        note = rawNote,
                                                        source = "offline_manual",
                                                        sync_status = "pending",
                                                        account_id = draft.selectedAccountId?.toLong(),
                                                        to_account_id = draft.selectedToAccountId?.toLong(),
                                                        tags = finalTags
                                                    )
                                                )
                                            }
                                            applySavingsGoalBalanceChange()
                                            SyncWorker.enqueueSync(context)
                                            AppToastManager.show(context.getString(R.string.add_offline_saved), isLong = true)
                                            draft.clear(context)
                                            foreignAmountText = ""
                                            onFinished()
                                        } catch (localDbErr: Exception) {
                                            Log.w("AddTransactionScreen", "Fallback offline save failed: ${localDbErr.message}", localDbErr)
                                            AppToastManager.show("离线保存失败：${localDbErr.message}", isLong = true)
                                        }
                                    } else {
                                        AppToastManager.show("记账失败：${err.message}", isLong = true)
                                    }
                                }
                            }
                        },
                        enabled = !isSaving,
                        shape = RoundedCornerShape(14.dp),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = saveBtnColor,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            val parsedAmt = draft.amountText.toDoubleOrNull() ?: 0.0
                            val baseLabel = if (draft.txType == "transfer") stringResource(R.string.add_save_transfer) else stringResource(R.string.add_save)
                            val btnText = if (parsedAmt > 0.0) {
                                "$baseLabel · RM ${String.format(Locale.US, "%.2f", parsedAmt)}"
                            } else {
                                baseLabel
                            }
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(19.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = btnText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            }
        }
    ) { paddingVals ->
        if (addMode == 1) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingVals)
                    .background(colorScheme.background)
                    .padding(16.dp)
            ) {
                SplitBillTabContent(
                    onRecordTotalPaid = { totalAmt, merchantNote ->
                        draft.txType = "expense"
                        draft.amountText = String.format(Locale.US, "%.2f", totalAmt)
                        foreignAmountText = ""
                        draft.note = merchantNote
                        addMode = 0
                    }
                )
            }
        } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingVals)
                .background(colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Hero 金额录入卡片 (大字号 Tabular Numbers + 币种徽章 + 快捷加额胶囊)
            val amountTextColor = when (draft.txType) {
                "income" -> ledgerColors.income
                "transfer" -> colorScheme.onSurface
                "savings" -> ledgerColors.savings
                else -> colorScheme.onSurface
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colorScheme.surface,
                shadowElevation = 1.dp,
                border = BorderStroke(1.dp, colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.amount_label),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ledgerColors.textMuted
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = activeAccentSubtle
                        ) {
                            Text(
                                text = "MYR",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = activeAccentColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "RM",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = activeAccentColor.copy(alpha = 0.85f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        OutlinedTextField(
                            value = draft.amountText,
                            onValueChange = {
                                if (it.isEmpty() || it.matches(Regex("""^\d*\.?\d{0,2}$"""))) {
                                    draft.amountText = it
                                    foreignAmountText = ""
                                }
                            },
                            placeholder = {
                                Text(
                                    text = "0.00",
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ledgerColors.textSubtle,
                                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            trailingIcon = if (draft.amountText.isNotEmpty()) {
                                {
                                    IconButton(
                                        onClick = {
                                            draft.amountText = ""
                                            foreignAmountText = ""
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Cancel,
                                            contentDescription = null,
                                            tint = ledgerColors.textMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            } else null,
                            textStyle = LocalTextStyle.current.copy(
                                fontSize = 32.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFeatureSettings = "tnum",
                                color = amountTextColor
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = amountTextColor,
                                unfocusedTextColor = amountTextColor,
                                cursorColor = colorScheme.primary,
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HorizontalDivider(
                        color = colorScheme.outlineVariant,
                        thickness = 1.dp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )

                    // 常用金额微调胶囊
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("10", "20", "50", "100").forEach { quickAmt ->
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, colorScheme.outline),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable {
                                        val current = draft.amountText.toDoubleOrNull() ?: 0.0
                                        draft.amountText = String.format(Locale.US, "%.2f", current + quickAmt.toDouble())
                                        foreignAmountText = ""
                                    }
                            ) {
                                Text(
                                    text = "+$quickAmt",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 2. 分类选择 (只在非 transfer 时显示；支持常用收起，避免数十个全量平铺挡住保存)
            if (draft.txType != "transfer") {
                val currentCats = when (draft.txType) {
                    "income" -> incomeCategories
                    "savings" -> savingsCategories
                    else -> expenseCategories
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colorScheme.surface,
                    shadowElevation = 1.dp,
                    border = BorderStroke(1.dp, colorScheme.outline),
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
                            Text(
                                text = stringResource(R.string.add_category),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface
                            )
                            if (currentCats.size > 8) {
                                val rawMoreLabel = if (showAllCategories) {
                                    stringResource(R.string.collapse_categories)
                                } else {
                                    stringResource(R.string.add_more_categories_fmt, currentCats.size)
                                }
                                val cleanMoreLabel = rawMoreLabel.replace(Regex("[▾▴▼▲]+$"), "").trim()
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { showAllCategories = !showAllCategories }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = cleanMoreLabel,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colorScheme.primary
                                    )
                                    LedgerExpandChevron(
                                        expanded = showAllCategories,
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))

                        val fallbackCats = when (draft.txType) {
                            "income" -> listOf("工资", "兼职", "奖金", "投资", "其他")
                            "savings" -> listOf("定期存款", "应急基金", "投资理财", "心愿基金")
                            else -> listOf("餐饮", "交通", "杂货", "账单", "购物", "娱乐", "医疗", "其他")
                        }.map { CategoryRecord(0, it, draft.txType) }

                        val allCats = if (currentCats.isNotEmpty()) currentCats else fallbackCats
                        val displayCats = if (showAllCategories) allCats else allCats.take(8)

                        val chunked = displayCats.chunked(4)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            chunked.forEach { rowCats ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowCats.forEach { cat ->
                                        val isSelected = draft.selectedCategory == cat.name
                                        val iconSpec = CategoryUiHelper.getCategoryIconSpec(
                                            category = cat.name,
                                            type = draft.txType,
                                            isDark = ledgerColors.isDark
                                        )
                                        val localizedCatLabel = CategoryUiHelper.getLocalizedCategoryName(
                                            context,
                                            CategoryUiHelper.cleanCategoryName(cat.name)
                                        )
                                        val tintBg = if (isSelected) colorScheme.primaryContainer else colorScheme.surfaceContainerLow
                                        val borderStroke = BorderStroke(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) colorScheme.primary else colorScheme.outline
                                        )

                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = tintBg,
                                            border = borderStroke,
                                            shadowElevation = if (isSelected) 1.dp else 0.dp,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(84.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .clickable { draft.selectedCategory = cat.name }
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(vertical = 6.dp, horizontal = 6.dp)
                                            ) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = if (isSelected) ledgerColors.brandSolid else iconSpec.bg,
                                                    modifier = Modifier.size(34.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = iconSpec.icon,
                                                            contentDescription = null,
                                                            tint = if (isSelected) Color.White else iconSpec.tint,
                                                            modifier = Modifier.size(19.dp)
                                                        )
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(5.dp))
                                                Text(
                                                    text = localizedCatLabel,
                                                    fontSize = 10.5.sp,
                                                    lineHeight = 13.sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelected) colorScheme.primary else colorScheme.onSurfaceVariant,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }
                                    if (rowCats.size < 4) {
                                        for (i in 0 until (4 - rowCats.size)) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }

                        // 收入专属分组 (主业 / 副业)
                        if (draft.txType == "income") {
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = stringResource(R.string.income_group),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val groups = listOf("main" to stringResource(R.string.income_main), "side" to stringResource(R.string.income_side))
                                groups.forEach { (grpKey, grpLabel) ->
                                    val isGrpSelected = draft.incomeGroup == grpKey
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isGrpSelected) ledgerColors.incomeBg else colorScheme.surfaceContainerLow,
                                        border = BorderStroke(
                                            width = if (isGrpSelected) 1.5.dp else 1.dp,
                                            color = if (isGrpSelected) ledgerColors.income else colorScheme.outline
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { draft.incomeGroup = grpKey }
                                    ) {
                                        Text(
                                            text = grpLabel,
                                            fontSize = 12.sp,
                                            fontWeight = if (isGrpSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isGrpSelected) ledgerColors.income else colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. 结算账户选择卡片 (带品牌图标与实时余额参考)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colorScheme.surface,
                shadowElevation = 1.dp,
                border = BorderStroke(1.dp, colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = if (draft.txType == "transfer") stringResource(R.string.add_account_from) else stringResource(R.string.add_account_settlement),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    if (accounts.isEmpty()) {
                        Text(stringResource(R.string.add_no_accounts_configured), fontSize = 12.sp, color = ledgerColors.textMuted)
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            accounts.forEach { acc ->
                                val isSelected = draft.selectedAccountId == acc.id
                                AccountChipPill(
                                    account = acc,
                                    isSelected = isSelected,
                                    onClick = { draft.selectedAccountId = acc.id }
                                )
                            }
                        }
                    }

                    // 如果是账户互转，展示方向指示与转入账户
                    if (draft.txType == "transfer") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f), color = colorScheme.outline)
                            Surface(
                                shape = CircleShape,
                                color = colorScheme.primaryContainer,
                                border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.35f)),
                                modifier = Modifier.padding(horizontal = 10.dp).size(26.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.ArrowDownward,
                                        contentDescription = null,
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                            HorizontalDivider(modifier = Modifier.weight(1f), color = colorScheme.outline)
                        }
                        Text(
                            text = stringResource(R.string.add_account_to),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            accounts.forEach { acc ->
                                val isSelected = draft.selectedToAccountId == acc.id
                                AccountChipPill(
                                    account = acc,
                                    isSelected = isSelected,
                                    onClick = { draft.selectedToAccountId = acc.id }
                                )
                            }
                        }
                    }
                }
            }

            // 3.4 旅行账本模式卡片（存在进行中行程时自动展示，支持一键排除与外币换算）
            val currentActiveTrip = activeTrip
            if (draft.txType == "expense" && currentActiveTrip != null) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (includeInTrip) ledgerColors.infoBg else colorScheme.surface,
                    shadowElevation = 1.dp,
                    border = BorderStroke(
                        1.dp,
                        if (includeInTrip) ledgerColors.infoBorder else colorScheme.outline
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { includeInTrip = !includeInTrip }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (includeInTrip) colorScheme.surface else colorScheme.surfaceVariant,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(text = currentActiveTrip.emoji, fontSize = 17.sp)
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${currentActiveTrip.emoji} ${currentActiveTrip.name}",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(R.string.trip_add_include_desc),
                                        fontSize = 11.5.sp,
                                        color = ledgerColors.textMuted,
                                        lineHeight = 15.sp
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = includeInTrip,
                                onCheckedChange = { includeInTrip = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = ledgerColors.brandSolid,
                                    uncheckedThumbColor = colorScheme.surface,
                                    uncheckedTrackColor = colorScheme.outline
                                )
                            )
                        }

                        AnimatedVisibility(
                            visible = includeInTrip && currentActiveTrip.currency != "MYR" && currentActiveTrip.exchangeRate > 0.0,
                            enter = LedgerMotion.expandEnter(),
                            exit = LedgerMotion.expandExit()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                            ) {
                                HorizontalDivider(
                                    color = ledgerColors.infoBorder.copy(alpha = 0.6f),
                                    thickness = 1.dp,
                                    modifier = Modifier.padding(bottom = 10.dp)
                                )
                                OutlinedTextField(
                                    value = foreignAmountText,
                                    onValueChange = { input ->
                                        if (input.isEmpty() || input.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                                            foreignAmountText = input
                                            val parsed = input.toDoubleOrNull()
                                            if (parsed != null && parsed > 0.0) {
                                                val converted = AndroidTripStore.convertForeignToMyr(
                                                    parsed,
                                                    currentActiveTrip.exchangeRate
                                                )
                                                draft.amountText = String.format(Locale.US, "%.2f", converted)
                                            } else {
                                                draft.amountText = ""
                                            }
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(
                                                R.string.trip_fx_input_label_fmt,
                                                currentActiveTrip.currency
                                            ),
                                            fontSize = 12.sp
                                        )
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                    textStyle = LocalTextStyle.current.copy(fontSize = 13.5.sp),
                                    colors = ledgerInputColors(containerColor = colorScheme.surface)
                                )
                                Spacer(modifier = Modifier.height(5.dp))
                                val rateStr = String.format(Locale.US, "%.4f", currentActiveTrip.exchangeRate)
                                    .trimEnd('0')
                                    .trimEnd('.')
                                Text(
                                    text = stringResource(
                                        R.string.trip_fx_rate_hint_fmt,
                                        currentActiveTrip.currency,
                                        rateStr
                                    ),
                                    fontSize = 11.sp,
                                    color = ledgerColors.info,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            // 3.5 支出动用储蓄开关与储蓄目标选择
            if (draft.txType == "expense") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (draft.isFromSavings) ledgerColors.savingsBg else colorScheme.surface,
                    shadowElevation = 1.dp,
                    border = BorderStroke(1.dp, if (draft.isFromSavings) ledgerColors.savingsBorder else colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable {
                                    val next = !draft.isFromSavings
                                    draft.isFromSavings = next
                                    if (!next) {
                                        draft.selectedSavingsGoalId = null
                                        draft.selectedFixedSavingsName = null
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (draft.isFromSavings) colorScheme.primaryContainer else colorScheme.surfaceVariant,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Savings,
                                            contentDescription = null,
                                            tint = if (draft.isFromSavings) ledgerColors.savings else ledgerColors.textMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.tx_from_savings_label),
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(R.string.tx_from_savings_subtitle),
                                        fontSize = 11.5.sp,
                                        color = ledgerColors.textMuted,
                                        lineHeight = 15.sp
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = draft.isFromSavings,
                                onCheckedChange = { checked ->
                                    draft.isFromSavings = checked
                                    if (!checked) {
                                        draft.selectedSavingsGoalId = null
                                        draft.selectedFixedSavingsName = null
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = ledgerColors.brandSolid,
                                    uncheckedThumbColor = colorScheme.surface,
                                    uncheckedTrackColor = colorScheme.outline
                                )
                            )
                        }

                        AnimatedVisibility(
                            visible = draft.isFromSavings,
                            enter = LedgerMotion.expandEnter(),
                            exit = LedgerMotion.expandExit()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                            ) {
                                HorizontalDivider(
                                    color = ledgerColors.savingsBorder.copy(alpha = 0.6f),
                                    thickness = 1.dp,
                                    modifier = Modifier.padding(bottom = 10.dp)
                                )
                                Text(
                                    text = stringResource(R.string.tx_savings_goal_select_label),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ledgerColors.savings
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    item(key = "general_savings") {
                                        SavingsGoalSelectorChip(
                                            label = stringResource(R.string.tx_savings_goal_general),
                                            isSelected = draft.selectedSavingsGoalId == null && draft.selectedFixedSavingsName == null,
                                            onClick = {
                                                draft.selectedSavingsGoalId = null
                                                draft.selectedFixedSavingsName = null
                                            }
                                        )
                                    }
                                    items(savingsGoals, key = { it.id }) { goal ->
                                        val amountFormatted = String.format(Locale.US, "%,.2f", goal.currentAmount)
                                        SavingsGoalSelectorChip(
                                            label = "${goal.emoji} ${goal.name} · RM $amountFormatted",
                                            isSelected = draft.selectedSavingsGoalId == goal.id && draft.selectedFixedSavingsName == null,
                                            onClick = {
                                                draft.selectedSavingsGoalId = goal.id
                                                draft.selectedFixedSavingsName = null
                                            }
                                        )
                                    }
                                    items(fixedSavingsList, key = { "fixed_savings_${it.id}_${it.name}" }) { fs ->
                                        val balanceFormatted = String.format(Locale.US, "%,.2f", fs.availableBalance)
                                        SavingsGoalSelectorChip(
                                            label = "🏦 ${fs.name} · RM $balanceFormatted",
                                            isSelected = draft.selectedFixedSavingsName?.equals(fs.name, ignoreCase = true) == true,
                                            onClick = {
                                                draft.selectedFixedSavingsName = fs.name
                                                draft.selectedSavingsGoalId = null
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (draft.txType == "savings" && savingsGoals.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colorScheme.surface,
                    shadowElevation = 1.dp,
                    border = BorderStroke(1.dp, colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Savings,
                                contentDescription = null,
                                tint = ledgerColors.savings,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = stringResource(R.string.tx_deposit_goal_select_label),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item(key = "unspecified_goal") {
                                SavingsGoalSelectorChip(
                                    label = stringResource(R.string.tx_deposit_goal_unspecified),
                                    isSelected = draft.selectedSavingsGoalId == null,
                                    onClick = { draft.selectedSavingsGoalId = null }
                                )
                            }
                            items(savingsGoals, key = { it.id }) { goal ->
                                val amountFormatted = String.format(Locale.US, "%,.2f", goal.currentAmount)
                                SavingsGoalSelectorChip(
                                    label = "${goal.emoji} ${goal.name} · RM $amountFormatted",
                                    isSelected = draft.selectedSavingsGoalId == goal.id,
                                    onClick = { draft.selectedSavingsGoalId = goal.id }
                                )
                            }
                        }
                    }
                }
            }

            // 4. 补充信息（折叠式卡片，折叠态也直观展示已选日期，支持平滑展开）
            val hasDetails = draft.note.isNotBlank() || draft.tags.isNotBlank() || draft.isDetailsExpanded
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colorScheme.surface,
                shadowElevation = 1.dp,
                border = BorderStroke(1.dp, colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { draft.isDetailsExpanded = !draft.isDetailsExpanded }
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.add_extra_details_title),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface
                            )
                            if (!hasDetails) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colorScheme.surfaceVariant,
                                    modifier = Modifier.clickable { showDatePicker() }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CalendarMonth,
                                            contentDescription = null,
                                            tint = colorScheme.primary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = draft.dateStr,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val detailsToggleRaw = if (hasDetails) stringResource(R.string.collapse_categories) else stringResource(R.string.expand_details)
                            Text(
                                text = detailsToggleRaw.replace(Regex("[▾▴▼▲]+$"), "").trim(),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.primary
                            )
                            LedgerExpandChevron(
                                expanded = hasDetails,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = hasDetails,
                        enter = LedgerMotion.expandEnter(),
                        exit = LedgerMotion.expandExit()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Spacer(modifier = Modifier.height(12.dp))

                            OutlinedTextField(
                                value = draft.note,
                                onValueChange = { draft.note = it },
                                label = { Text(stringResource(R.string.add_tx_note_label), fontSize = 12.sp) },
                                placeholder = { Text(stringResource(R.string.add_tx_note_placeholder), fontSize = 12.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                                textStyle = LocalTextStyle.current.copy(fontSize = 13.5.sp),
                                colors = ledgerInputColors(containerColor = colorScheme.surfaceContainerLow)
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            OutlinedTextField(
                                value = draft.tags,
                                onValueChange = { draft.tags = it },
                                label = { Text(stringResource(R.string.add_tx_tags_label), fontSize = 12.sp) },
                                placeholder = { Text(stringResource(R.string.add_tx_tags_placeholder), fontSize = 12.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                                textStyle = LocalTextStyle.current.copy(fontSize = 13.5.sp),
                                colors = ledgerInputColors(containerColor = colorScheme.surfaceContainerLow)
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            // 日期选择卡片：展示日期并附带日历图标，点击唤出原生日历
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, colorScheme.outline),
                                color = colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { showDatePicker() }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(stringResource(R.string.add_tx_date_label), fontSize = 10.5.sp, color = ledgerColors.textMuted)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = draft.dateStr,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.onSurface,
                                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = colorScheme.primaryContainer,
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Default.CalendarMonth,
                                                contentDescription = stringResource(R.string.add_tx_pick_date),
                                                tint = colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
        }
    }
}

@Composable
private fun AccountChipPill(
    account: AccountRecord,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current
    val badgeCfg = SourceBrandBadgeHelper.getAccountBrandConfig(account.name, null, isDark = ledgerColors.isDark)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) ledgerColors.brandSolid else colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) ledgerColors.brandSolid else colorScheme.outline
        ),
        shadowElevation = if (isSelected) 1.5.dp else 0.dp,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            BrandIcon(
                config = badgeCfg,
                modifier = Modifier.size(18.dp),
                accountId = account.id,
                accountName = account.name
            )
            Spacer(modifier = Modifier.width(7.dp))
            Column {
                Text(
                    text = account.name,
                    fontSize = 12.5.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isSelected) Color.White else colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = "${account.currency.ifBlank { "RM" }} ${String.format(Locale.US, "%,.2f", account.balance)}",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isSelected) Color.White.copy(alpha = 0.85f) else ledgerColors.textMuted,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1
                )
            }
            if (isSelected) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
internal fun SavingsGoalSelectorChip(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) ledgerColors.brandSolid else colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) ledgerColors.brandSolid else colorScheme.outline
        ),
        shadowElevation = if (isSelected) 1.dp else 0.dp,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) Color.White else colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
            )
            if (isSelected) {
                Spacer(modifier = Modifier.width(5.dp))
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}
