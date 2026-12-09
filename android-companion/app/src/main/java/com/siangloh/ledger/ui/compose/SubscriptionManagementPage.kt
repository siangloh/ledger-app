package com.siangloh.ledger.ui.compose

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.verticalScroll
import com.siangloh.ledger.R
import androidx.compose.foundation.ExperimentalFoundationApi
import com.siangloh.ledger.data.AccountRecord
import com.siangloh.ledger.data.FixedIncomeRecord
import com.siangloh.ledger.data.FixedSavingsRecord
import com.siangloh.ledger.data.LocalLedgerRepository
import com.siangloh.ledger.data.NativeLedgerApi
import com.siangloh.ledger.data.SubscriptionRecord
import com.siangloh.ledger.ui.compose.theme.*
import kotlinx.coroutines.launch
import java.util.Locale
import com.siangloh.ledger.ui.compose.components.AppToastManager

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SubscriptionManagementPage(
    subscriptions: List<SubscriptionRecord>,
    fixedSavings: List<FixedSavingsRecord> = emptyList(),
    fixedIncomes: List<FixedIncomeRecord> = emptyList(),
    userCategories: List<String> = emptyList(),
    userIncomeCategories: List<String> = emptyList(),
    accounts: List<AccountRecord> = emptyList(),
    onBack: () -> Unit,
    onRefresh: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    var localAccounts by remember { mutableStateOf(accounts) }
    var isSyncing by remember { mutableStateOf(false) }

    var localExpenseCategories by remember {
        mutableStateOf(userCategories.ifEmpty { listOf("餐饮", "交通", "杂货", "账单", "房租", "购物", "娱乐", "医疗", "其他") })
    }
    var localIncomeCategories by remember {
        mutableStateOf(userIncomeCategories.ifEmpty { listOf("工资", "兼职", "副业", "租金", "投资", "奖金", "分红", "报销", "其他") })
    }

    LaunchedEffect(userCategories, userIncomeCategories) {
        if (userCategories.isNotEmpty()) localExpenseCategories = userCategories
        if (userIncomeCategories.isNotEmpty()) localIncomeCategories = userIncomeCategories
        NativeLedgerApi.getCategories(context).onSuccess { res ->
            val expNames = res.expenses.map { it.name }.filter { it.isNotBlank() }
            if (expNames.isNotEmpty()) localExpenseCategories = expNames
            val incNames = res.incomes.map { it.name }.filter { it.isNotBlank() }
            if (incNames.isNotEmpty()) localIncomeCategories = incNames
        }
    }

    LaunchedEffect(accounts) {
        if (accounts.isNotEmpty()) {
            localAccounts = accounts
        } else {
            LocalLedgerRepository.getAccountsSummary(context).onSuccess {
                localAccounts = it.accounts
            }
        }
    }

    var editingSub by remember { mutableStateOf<SubscriptionRecord?>(null) }
    var showAddSubDialog by remember { mutableStateOf(false) }

    var editingSavings by remember { mutableStateOf<FixedSavingsRecord?>(null) }
    var showAddSavingsDialog by remember { mutableStateOf(false) }

    var editingIncome by remember { mutableStateOf<FixedIncomeRecord?>(null) }
    var showAddIncomeDialog by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var recordingSavingIds by remember { mutableStateOf<Set<Int>>(emptySet()) }

    BackHandler { onBack() }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = when (pagerState.currentPage) {
                                0 -> stringResource(R.string.sub_tab_expense)
                                1 -> stringResource(R.string.sub_tab_savings)
                                else -> stringResource(R.string.sub_tab_income)
                            },
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.common_back),
                                tint = colorScheme.onSurface
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    isSyncing = true
                                    val syncRes = NativeLedgerApi.syncToolsFromOnline(context)
                                    isSyncing = false
                                    syncRes.onSuccess {
                                        AppToastManager.show(context.getString(R.string.sub_sync_success))
                                        LocalLedgerRepository.getAccountsSummary(context).onSuccess { localAccounts = it.accounts }
                                        onRefresh()
                                    }.onFailure {
                                        AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                    }
                                }
                            },
                            enabled = !isSyncing
                        ) {
                            Icon(
                                imageVector = Icons.Default.Sync,
                                contentDescription = stringResource(R.string.sub_sync_btn_desc),
                                tint = when (pagerState.currentPage) {
                                    0 -> colorScheme.primary
                                    1 -> ledgerColors.info
                                    else -> ledgerColors.income
                                }
                            )
                        }
                        IconButton(onClick = {
                            when (pagerState.currentPage) {
                                0 -> showAddSubDialog = true
                                1 -> showAddSavingsDialog = true
                                else -> showAddIncomeDialog = true
                            }
                        }) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = stringResource(R.string.common_add),
                                tint = when (pagerState.currentPage) {
                                    0 -> colorScheme.primary
                                    1 -> ledgerColors.info
                                    else -> ledgerColors.income
                                }
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = colorScheme.surface)
                )

                TabRow(
                    selectedTabIndex = pagerState.currentPage,
                    containerColor = colorScheme.surface,
                    contentColor = when (pagerState.currentPage) {
                        0 -> colorScheme.primary
                        1 -> ledgerColors.info
                        else -> ledgerColors.income
                    },
                    divider = { HorizontalDivider(color = colorScheme.outline) }
                ) {
                    Tab(
                        selected = pagerState.currentPage == 0,
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(0)
                            }
                        },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Repeat, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.sub_tab_expense_count_fmt, subscriptions.size), fontWeight = if (pagerState.currentPage == 0) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    )
                    Tab(
                        selected = pagerState.currentPage == 1,
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(1)
                            }
                        },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Savings, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.sub_tab_savings_count_fmt, fixedSavings.size), fontWeight = if (pagerState.currentPage == 1) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    )
                    Tab(
                        selected = pagerState.currentPage == 2,
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(2)
                            }
                        },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.sub_tab_income_count_fmt, fixedIncomes.size), fontWeight = if (pagerState.currentPage == 2) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    )
                }
            }
        },
        containerColor = colorScheme.background
    ) { paddingValues ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) { page ->
            if (page == 0) {
                // 固定支出列表
                val totalCost = subscriptions.sumOf { it.cost }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colorScheme.surface,
                        border = BorderStroke(1.dp, colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(text = stringResource(R.string.sub_expense_overview), fontSize = 13.sp, color = colorScheme.onSurfaceVariant)
                                Text(
                                    text = stringResource(R.string.sub_expense_count_fmt, subscriptions.size),
                                    fontSize = 11.sp,
                                    color = ledgerColors.textSubtle
                                )
                            }
                            Text(
                                text = stringResource(R.string.sub_amount_monthly_fmt, String.format(Locale.getDefault(), "%.2f", totalCost)),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.primary
                            )
                        }
                    }
                }

                if (subscriptions.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Repeat,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.sub_empty_expense_title),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.sub_empty_expense_desc),
                                fontSize = 12.sp,
                                color = ledgerColors.textMuted,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { showAddSubDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.sub_add_first_expense))
                            }
                        }
                    }
                } else {
                    items(subscriptions) { sub ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingSub = sub },
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                            border = BorderStroke(1.dp, colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(text = sub.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colorScheme.onSurface)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = stringResource(R.string.sub_item_cat_date_fmt, CategoryUiHelper.getLocalizedCategoryName(context, sub.category), CategoryUiHelper.formatBillingCycle(context, sub.nextBillingDate)),
                                            fontSize = 11.sp,
                                            color = ledgerColors.textMuted
                                        )
                                    }
                                    Text(
                                        text = String.format(Locale.getDefault(), "RM %.2f", sub.cost),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.onSurface
                                    )
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                HorizontalDivider(color = colorScheme.outlineVariant)
                                Spacer(modifier = Modifier.height(8.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (!sub.accountName.isNullOrBlank()) colorScheme.primaryContainer else colorScheme.surfaceVariant
                                    ) {
                                        val accText = sub.accountName ?: stringResource(R.string.sub_unbound_account)
                                        val icon = when {
                                            accText.contains("Touch") || accText.contains("TNG") -> "📱 "
                                            accText.contains("卡") || accText.contains("Credit", ignoreCase = true) || accText.contains("Debit", ignoreCase = true) || accText.contains("Card", ignoreCase = true) || accText.contains("Kad", ignoreCase = true) -> "💳 "
                                            accText.contains("现金") || accText.contains("Cash", ignoreCase = true) || accText.contains("Tunai", ignoreCase = true) -> "💵 "
                                            else -> "🏦 "
                                        }
                                        Text(
                                            text = if (!sub.accountName.isNullOrBlank()) "$icon$accText" else stringResource(R.string.sub_unbound_account),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (!sub.accountName.isNullOrBlank()) colorScheme.primary else ledgerColors.textMuted,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    val res = NativeLedgerApi.recordSubscriptionAsTransaction(context, sub)
                                                    res.onSuccess {
                                                        AppToastManager.show(context.getString(R.string.sub_quick_record_success_fmt, sub.name))
                                                        onRefresh()
                                                    }.onFailure {
                                                        AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                                    }
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                            modifier = Modifier.height(30.dp),
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.5f))
                                        ) {
                                            Icon(Icons.Default.Check, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.sub_quick_record_btn), fontSize = 11.sp, color = colorScheme.primary, fontWeight = FontWeight.Bold)
                                        }

                                        Spacer(modifier = Modifier.width(6.dp))
                                        IconButton(onClick = { editingSub = sub }, modifier = Modifier.size(30.dp)) {
                                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.common_edit), tint = ledgerColors.textSubtle, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            } else if (page == 1) {
                // 固定储蓄列表
                val totalSavings = fixedSavings.filter { it.isActive }.sumOf { it.amount }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colorScheme.surface,
                        border = BorderStroke(1.dp, colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(text = stringResource(R.string.sub_savings_overview), fontSize = 13.sp, color = colorScheme.onSurfaceVariant)
                                Text(
                                    text = stringResource(R.string.sub_savings_count_fmt, fixedSavings.size),
                                    fontSize = 11.sp,
                                    color = ledgerColors.textSubtle
                                )
                            }
                            Text(
                                text = stringResource(R.string.sub_amount_monthly_fmt, String.format(Locale.getDefault(), "%.2f", totalSavings)),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = ledgerColors.info
                            )
                        }
                    }
                }

                if (fixedSavings.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(ledgerColors.infoBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Savings,
                                    contentDescription = null,
                                    tint = ledgerColors.info,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.sub_empty_savings_title),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.sub_empty_savings_desc),
                                fontSize = 12.sp,
                                color = ledgerColors.textMuted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 4.dp, start = 32.dp, end = 32.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { showAddSavingsDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = Sky700, contentColor = Color.White),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.sub_add_first_savings), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    items(fixedSavings) { saving ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                            border = BorderStroke(1.dp, colorScheme.outline)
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
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(ledgerColors.infoBg),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Savings,
                                                contentDescription = null,
                                                tint = ledgerColors.info,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column {
                                            Text(
                                                text = saving.name,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.sub_saving_item_fmt, CategoryUiHelper.formatBillingCycle(context, saving.arrivalDay), CategoryUiHelper.getLocalizedCategoryName(context, saving.category)),
                                                fontSize = 11.sp,
                                                color = ledgerColors.textMuted
                                            )
                                        }
                                    }

                                    Text(
                                        text = String.format(Locale.getDefault(), "RM %.2f", saving.amount),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ledgerColors.info
                                    )
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = ledgerColors.savingsBg.copy(alpha = 0.65f),
                                    border = BorderStroke(0.6.dp, ledgerColors.savingsBorder.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.sub_savings_available_balance_label),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = ledgerColors.savings
                                            )
                                            if (saving.depositedAmount > 0.0 || saving.deductedAmount > 0.0) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.sub_savings_balance_breakdown_fmt,
                                                        String.format(Locale.US, "%,.2f", saving.depositedAmount),
                                                        String.format(Locale.US, "%,.2f", saving.deductedAmount)
                                                    ),
                                                    fontSize = 10.5.sp,
                                                    color = ledgerColors.textMuted
                                                )
                                            }
                                        }
                                        Text(
                                            text = String.format(Locale.US, "RM %,.2f", saving.availableBalance),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (saving.availableBalance < 0.0) ledgerColors.expense else ledgerColors.savings
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                HorizontalDivider(color = colorScheme.outlineVariant)
                                Spacer(modifier = Modifier.height(8.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val accText = saving.accountName ?: stringResource(R.string.sub_unbound_account)
                                    val icon = when {
                                        accText.contains("Touch") || accText.contains("TNG") -> "📱 "
                                        accText.contains("卡") || accText.contains("Credit", ignoreCase = true) || accText.contains("Debit", ignoreCase = true) || accText.contains("Card", ignoreCase = true) || accText.contains("Kad", ignoreCase = true) -> "💳 "
                                        accText.contains("现金") || accText.contains("Cash", ignoreCase = true) || accText.contains("Tunai", ignoreCase = true) -> "💵 "
                                        else -> "🏦 "
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (!saving.accountName.isNullOrBlank()) ledgerColors.infoBg else colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = if (!saving.accountName.isNullOrBlank()) "$icon$accText" else stringResource(R.string.sub_unbound_account),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (!saving.accountName.isNullOrBlank()) ledgerColors.info else ledgerColors.textMuted,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (saving.isActive) ledgerColors.infoBg else colorScheme.surfaceVariant
                                        ) {
                                            Text(
                                                text = if (saving.isActive) stringResource(R.string.sub_status_active) else stringResource(R.string.sub_status_paused),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (saving.isActive) ledgerColors.info else ledgerColors.textMuted,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }

                                        Spacer(modifier = Modifier.width(6.dp))

                                        val isRecording = saving.id in recordingSavingIds
                                        OutlinedButton(
                                            enabled = !isRecording,
                                            onClick = {
                                                if (saving.id in recordingSavingIds) return@OutlinedButton
                                                recordingSavingIds = recordingSavingIds + saving.id
                                                scope.launch {
                                                    try {
                                                        val res = NativeLedgerApi.recordFixedSavingsAsTransaction(context, saving)
                                                        res.onSuccess {
                                                            AppToastManager.show(context.getString(R.string.sub_quick_deposit_success_fmt, saving.name))
                                                            onRefresh()
                                                        }.onFailure {
                                                            AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                                        }
                                                    } finally {
                                                        recordingSavingIds = recordingSavingIds - saving.id
                                                    }
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                            modifier = Modifier.height(30.dp),
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, ledgerColors.info.copy(alpha = if (isRecording) 0.25f else 0.5f))
                                        ) {
                                            if (isRecording) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(12.dp),
                                                    strokeWidth = 1.5.dp,
                                                    color = ledgerColors.info
                                                )
                                            } else {
                                                Icon(Icons.Default.Check, contentDescription = null, tint = ledgerColors.info, modifier = Modifier.size(14.dp))
                                            }
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                stringResource(R.string.sub_quick_deposit_btn),
                                                fontSize = 11.sp,
                                                color = ledgerColors.info.copy(alpha = if (isRecording) 0.6f else 1f),
                                                fontWeight = FontWeight.Bold
                                            )
                                        }

                                        Spacer(modifier = Modifier.width(6.dp))
                                        IconButton(onClick = { editingSavings = saving }, modifier = Modifier.size(30.dp)) {
                                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.common_edit), tint = ledgerColors.textSubtle, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            } else {
                // 固定收入列表
                val totalIncome = fixedIncomes.filter { it.isActive }.sumOf { it.amount }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colorScheme.surface,
                        border = BorderStroke(1.dp, colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(text = stringResource(R.string.sub_income_overview), fontSize = 13.sp, color = colorScheme.onSurfaceVariant)
                                Text(
                                    text = stringResource(R.string.sub_income_count_fmt, fixedIncomes.size),
                                    fontSize = 11.sp,
                                    color = ledgerColors.textSubtle
                                )
                            }
                            Text(
                                text = stringResource(R.string.sub_income_monthly_fmt, String.format(Locale.getDefault(), "%.2f", totalIncome)),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = ledgerColors.income
                            )
                        }
                    }
                }

                if (fixedIncomes.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(ledgerColors.incomeBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AccountBalanceWallet,
                                    contentDescription = null,
                                    tint = ledgerColors.income,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.sub_empty_income_title),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.sub_empty_income_desc),
                                fontSize = 12.sp,
                                color = ledgerColors.textMuted,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { showAddIncomeDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = IncomeGreen, contentColor = Color.White),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.sub_add_first_income))
                            }
                        }
                    }
                } else {
                    items(fixedIncomes) { income ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingIncome = income },
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                            border = BorderStroke(1.dp, colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            ) {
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
                                                .background(ledgerColors.incomeBg),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.AccountBalanceWallet,
                                                contentDescription = null,
                                                tint = ledgerColors.income,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column {
                                            Text(
                                                text = income.name,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.sub_saving_item_fmt, CategoryUiHelper.formatBillingCycle(context, income.arrivalDay), CategoryUiHelper.getLocalizedCategoryName(context, income.category)),
                                                fontSize = 11.sp,
                                                color = ledgerColors.textMuted
                                            )
                                        }
                                    }

                                    Text(
                                        text = String.format(Locale.getDefault(), "+RM %.2f", income.amount),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ledgerColors.income
                                    )
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                HorizontalDivider(color = colorScheme.outlineVariant)
                                Spacer(modifier = Modifier.height(8.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (income.isActive) ledgerColors.incomeBg else colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = if (income.isActive) stringResource(R.string.sub_status_active) else stringResource(R.string.sub_status_paused),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (income.isActive) ledgerColors.income else ledgerColors.textMuted,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    val res = NativeLedgerApi.recordFixedIncomeAsTransaction(context, income)
                                                    res.onSuccess {
                                                        AppToastManager.show(context.getString(R.string.sub_quick_income_success_fmt, income.name))
                                                        onRefresh()
                                                    }.onFailure {
                                                        AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                                    }
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                            modifier = Modifier.height(30.dp),
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, ledgerColors.income.copy(alpha = 0.5f))
                                        ) {
                                            Icon(Icons.Default.Check, contentDescription = null, tint = ledgerColors.income, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.sub_quick_record_btn), fontSize = 11.sp, color = ledgerColors.income, fontWeight = FontWeight.Bold)
                                        }

                                        Spacer(modifier = Modifier.width(6.dp))
                                        IconButton(onClick = { editingIncome = income }, modifier = Modifier.size(30.dp)) {
                                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.common_edit), tint = ledgerColors.textSubtle, modifier = Modifier.size(16.dp))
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
}

    // 新增/编辑订阅子弹窗
    val activeSub = editingSub
    if (showAddSubDialog || activeSub != null) {
        var nameInput by remember(activeSub) { mutableStateOf(activeSub?.name ?: "") }
        var costInput by remember(activeSub) { mutableStateOf(if (activeSub != null) String.format(Locale.getDefault(), "%.2f", activeSub.cost) else "") }
        var categoryInput by remember(activeSub) { mutableStateOf(activeSub?.category ?: if (userCategories.isNotEmpty()) userCategories.first() else "日常") }
        var dateInput by remember(activeSub) { mutableStateOf(activeSub?.nextBillingDate ?: "每月1号") }
        var selectedAccountId by remember(activeSub) { mutableStateOf(activeSub?.accountId) }
        var selectedAccountName by remember(activeSub) { mutableStateOf(activeSub?.accountName) }
        var showDayPicker by remember(activeSub) { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = {
                showAddSubDialog = false
                editingSub = null
            },
            containerColor = colorScheme.surface,
            tonalElevation = 0.dp,
            title = {
                Text(
                    text = if (activeSub != null) stringResource(R.string.sub_dialog_edit_expense) else stringResource(R.string.sub_dialog_add_expense),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text(stringResource(R.string.sub_name_expense_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )
                    OutlinedTextField(
                        value = costInput,
                        onValueChange = { costInput = it },
                        label = { Text(stringResource(R.string.sub_amount_expense_label)) },
                        placeholder = { Text("0.00") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )
                    OutlinedTextField(
                        value = categoryInput,
                        onValueChange = { categoryInput = it },
                        label = { Text(stringResource(R.string.sub_cat_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )

                    // 支出分类快捷点选
                    Column {
                        Text(stringResource(R.string.sub_quick_cat_label), fontSize = 12.sp, color = colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val options = (localExpenseCategories + listOf("订阅", "房租", "账单", "通讯", "其他")).distinct()
                            options.forEach { opt ->
                                val sel = categoryInput == opt
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (sel) ledgerColors.brandSolid else colorScheme.surfaceVariant,
                                    modifier = Modifier.clickable { categoryInput = opt }
                                ) {
                                    Text(
                                        text = CategoryUiHelper.getLocalizedCategoryName(context, opt),
                                        fontSize = 11.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                        color = if (sel) Color.White else colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 扣款/支付账户选择
                    Column {
                        Text(stringResource(R.string.sub_account_label), fontSize = 12.sp, color = colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val noneSelected = selectedAccountId == null && selectedAccountName == null
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (noneSelected) ledgerColors.brandSolid else colorScheme.surfaceVariant,
                                modifier = Modifier.clickable {
                                    selectedAccountId = null
                                    selectedAccountName = null
                                }
                            ) {
                                Text(
                                    text = stringResource(R.string.sub_unbound_account),
                                    fontSize = 11.sp,
                                    fontWeight = if (noneSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (noneSelected) Color.White else colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            localAccounts.forEach { acc ->
                                val sel = selectedAccountId == acc.id || (selectedAccountId == null && selectedAccountName == acc.name)
                                val icon = when {
                                    acc.name.contains("Touch") || acc.name.contains("TNG") -> "📱 "
                                    acc.name.contains("卡") || acc.name.contains("Credit", ignoreCase = true) || acc.name.contains("Debit", ignoreCase = true) || acc.name.contains("Card", ignoreCase = true) || acc.name.contains("Kad", ignoreCase = true) -> "💳 "
                                    acc.name.contains("现金") || acc.name.contains("Cash", ignoreCase = true) || acc.name.contains("Tunai", ignoreCase = true) -> "💵 "
                                    else -> "🏦 "
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (sel) ledgerColors.brandSolid else colorScheme.surfaceVariant,
                                    modifier = Modifier.clickable {
                                        selectedAccountId = acc.id
                                        selectedAccountName = acc.name
                                    }
                                ) {
                                    Text(
                                        text = "$icon${acc.name}",
                                        fontSize = 11.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                        color = if (sel) Color.White else colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = dateInput,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.sub_billing_cycle_label)) },
                            trailingIcon = {
                                IconButton(onClick = { showDayPicker = true }) {
                                    Icon(
                                        imageVector = Icons.Default.CalendarToday,
                                        contentDescription = stringResource(R.string.sub_pick_billing_date_desc),
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                            colors = ledgerInputColors()
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showDayPicker = true }
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (activeSub != null) {
                        TextButton(
                            onClick = {
                                isSubmitting = true
                                scope.launch {
                                    NativeLedgerApi.deleteSubscription(context, activeSub.id)
                                    isSubmitting = false
                                    editingSub = null
                                    AppToastManager.show(context.getString(R.string.sub_deleted_toast))
                                    onRefresh()
                                }
                            },
                            enabled = !isSubmitting
                        ) {
                            Text(stringResource(R.string.common_delete), color = ledgerColors.expense)
                        }
                    }
                    Button(
                        onClick = {
                            val name = nameInput.trim()
                            val cost = costInput.toDoubleOrNull() ?: 0.0
                            if (name.isEmpty() || cost <= 0.0) {
                                AppToastManager.show(context.getString(R.string.sub_input_valid_name_amount))
                                return@Button
                            }
                            isSubmitting = true
                            scope.launch {
                                val res = NativeLedgerApi.saveSubscription(
                                    context = context,
                                    id = activeSub?.id,
                                    name = name,
                                    category = categoryInput.trim().ifEmpty { "日常" },
                                    cost = cost,
                                    currency = "MYR",
                                    nextBillingDate = dateInput.trim().ifEmpty { "每月1号" },
                                    autoRenew = true,
                                    accountId = selectedAccountId,
                                    accountName = selectedAccountName
                                )
                                isSubmitting = false
                                res.onSuccess {
                                    showAddSubDialog = false
                                    editingSub = null
                                    AppToastManager.show(context.getString(R.string.sub_saved_toast))
                                    onRefresh()
                                }.onFailure {
                                    AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                        shape = RoundedCornerShape(8.dp),
                        enabled = !isSubmitting
                    ) {
                        Text(stringResource(R.string.common_save))
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showAddSubDialog = false
                        editingSub = null
                    }
                ) {
                    Text(stringResource(R.string.common_cancel), color = colorScheme.onSurfaceVariant)
                }
            }
        )

        if (showDayPicker) {
            MonthlyDayPickerDialog(
                title = stringResource(R.string.sub_pick_monthly_day_title),
                currentValue = dateInput,
                accentColor = colorScheme.primary,
                onDaySelected = { selected ->
                    dateInput = selected
                    showDayPicker = false
                },
                onDismissRequest = { showDayPicker = false }
            )
        }
    }

    // 新增/编辑固定收入子弹窗
    val activeIncome = editingIncome
    if (showAddIncomeDialog || activeIncome != null) {
        var nameInput by remember(activeIncome) { mutableStateOf(activeIncome?.name ?: "") }
        var amountInput by remember(activeIncome) { mutableStateOf(if (activeIncome != null) String.format(Locale.getDefault(), "%.2f", activeIncome.amount) else "") }
        var categoryInput by remember(activeIncome) { mutableStateOf(activeIncome?.category ?: "工资") }
        var dayInput by remember(activeIncome) { mutableStateOf(activeIncome?.arrivalDay ?: "每月25号") }
        var isActiveInput by remember(activeIncome) { mutableStateOf(activeIncome?.isActive ?: true) }
        var selectedAccountId by remember(activeIncome) { mutableStateOf(activeIncome?.accountId) }
        var selectedAccountName by remember(activeIncome) { mutableStateOf(activeIncome?.accountName) }
        var showDayPicker by remember(activeIncome) { mutableStateOf(false) }


        AlertDialog(
            onDismissRequest = {
                showAddIncomeDialog = false
                editingIncome = null
            },
            containerColor = colorScheme.surface,
            tonalElevation = 0.dp,
            title = {
                Text(
                    text = if (activeIncome != null) stringResource(R.string.sub_dialog_edit_income) else stringResource(R.string.sub_dialog_add_income),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text(stringResource(R.string.sub_income_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )
                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text(stringResource(R.string.sub_income_amount_label)) },
                        placeholder = { Text("0.00") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )

                    OutlinedTextField(
                        value = categoryInput,
                        onValueChange = { categoryInput = it },
                        label = { Text(stringResource(R.string.sub_income_cat_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )

                    // 收入分类快捷点选
                    Column {
                        Text(stringResource(R.string.sub_income_quick_cat), fontSize = 12.sp, color = colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val options = (localIncomeCategories + listOf("工资", "兼职", "副业", "租金", "投资", "奖金", "分红", "报销", "其他")).distinct()
                            options.forEach { opt ->
                                val sel = categoryInput == opt
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (sel) IncomeGreen else colorScheme.surfaceVariant,
                                    modifier = Modifier.clickable { categoryInput = opt }
                                ) {
                                    Text(
                                        text = CategoryUiHelper.getLocalizedCategoryName(context, opt),
                                        fontSize = 11.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                        color = if (sel) Color.White else colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 入账/收款账户选择
                    Column {
                        Text(stringResource(R.string.sub_income_account_label), fontSize = 12.sp, color = colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val noneSelected = selectedAccountId == null && selectedAccountName == null
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (noneSelected) IncomeGreen else colorScheme.surfaceVariant,
                                modifier = Modifier.clickable {
                                    selectedAccountId = null
                                    selectedAccountName = null
                                }
                            ) {
                                Text(
                                    text = stringResource(R.string.sub_unbound_account),
                                    fontSize = 11.sp,
                                    fontWeight = if (noneSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (noneSelected) Color.White else colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            localAccounts.forEach { acc ->
                                val sel = selectedAccountId == acc.id || (selectedAccountId == null && selectedAccountName == acc.name)
                                val icon = when {
                                    acc.name.contains("Touch") || acc.name.contains("TNG") -> "📱 "
                                    acc.name.contains("卡") || acc.name.contains("Credit", ignoreCase = true) || acc.name.contains("Debit", ignoreCase = true) || acc.name.contains("Card", ignoreCase = true) || acc.name.contains("Kad", ignoreCase = true) -> "💳 "
                                    acc.name.contains("现金") || acc.name.contains("Cash", ignoreCase = true) || acc.name.contains("Tunai", ignoreCase = true) -> "💵 "
                                    else -> "🏦 "
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (sel) IncomeGreen else colorScheme.surfaceVariant,
                                    modifier = Modifier.clickable {
                                        selectedAccountId = acc.id
                                        selectedAccountName = acc.name
                                    }
                                ) {
                                    Text(
                                        text = "$icon${acc.name}",
                                        fontSize = 11.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                        color = if (sel) Color.White else colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = dayInput,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.sub_income_cycle_label)) },
                            trailingIcon = {
                                IconButton(onClick = { showDayPicker = true }) {
                                    Icon(
                                        imageVector = Icons.Default.CalendarToday,
                                        contentDescription = stringResource(R.string.sub_income_pick_date_desc),
                                        tint = ledgerColors.income,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                            colors = ledgerInputColors()
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showDayPicker = true }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = isActiveInput,
                            onCheckedChange = { isActiveInput = it },
                            colors = CheckboxDefaults.colors(checkedColor = IncomeGreen)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.sub_plan_active_switch), fontSize = 13.sp, color = colorScheme.onSurface)
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (activeIncome != null) {
                        TextButton(
                            onClick = {
                                isSubmitting = true
                                scope.launch {
                                    NativeLedgerApi.deleteFixedIncome(context, activeIncome.id)
                                    isSubmitting = false
                                    editingIncome = null
                                    AppToastManager.show(context.getString(R.string.sub_income_deleted_toast))
                                    onRefresh()
                                }
                            },
                            enabled = !isSubmitting
                        ) {
                            Text(stringResource(R.string.common_delete), color = ledgerColors.expense)
                        }
                    }
                    Button(
                        onClick = {
                            val name = nameInput.trim()
                            val amount = amountInput.toDoubleOrNull() ?: 0.0
                            if (name.isEmpty() || amount <= 0.0) {
                                AppToastManager.show(context.getString(R.string.sub_input_valid_name_amount))
                                return@Button
                            }
                            isSubmitting = true
                            scope.launch {
                                val res = NativeLedgerApi.saveFixedIncome(
                                    context = context,
                                    id = activeIncome?.id,
                                    name = name,
                                    category = categoryInput.trim().ifEmpty { "工资" },
                                    amount = amount,
                                    currency = "MYR",
                                    arrivalDay = dayInput.trim().ifEmpty { "每月25号" },
                                    isActive = isActiveInput,
                                    accountId = selectedAccountId,
                                    accountName = selectedAccountName
                                )
                                isSubmitting = false
                                res.onSuccess {
                                    showAddIncomeDialog = false
                                    editingIncome = null
                                    AppToastManager.show(context.getString(R.string.sub_income_saved_toast))
                                    onRefresh()
                                }.onFailure {
                                    AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IncomeGreen, contentColor = Color.White),
                        shape = RoundedCornerShape(8.dp),
                        enabled = !isSubmitting
                    ) {
                        Text(stringResource(R.string.common_save))
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showAddIncomeDialog = false
                        editingIncome = null
                    }
                ) {
                    Text(stringResource(R.string.common_cancel), color = colorScheme.onSurfaceVariant)
                }
            }
        )

        if (showDayPicker) {
            MonthlyDayPickerDialog(
                title = stringResource(R.string.sub_pick_monthly_day_income_title),
                currentValue = dayInput,
                accentColor = ledgerColors.income,
                onDaySelected = { selected ->
                    dayInput = selected
                    showDayPicker = false
                },
                onDismissRequest = { showDayPicker = false }
            )
        }
    }

    // 新增/编辑固定储蓄子弹窗
    val activeSaving = editingSavings
    if (showAddSavingsDialog || activeSaving != null) {
        var nameInput by remember(activeSaving) { mutableStateOf(activeSaving?.name ?: "") }
        var amountInput by remember(activeSaving) { mutableStateOf(if (activeSaving != null) String.format(Locale.getDefault(), "%.2f", activeSaving.amount) else "") }
        var categoryInput by remember(activeSaving) { mutableStateOf(activeSaving?.category ?: "定期存款") }
        var dayInput by remember(activeSaving) { mutableStateOf(activeSaving?.arrivalDay ?: "每月1号") }
        var selectedAccountId by remember(activeSaving) { mutableStateOf(activeSaving?.accountId) }
        var selectedAccountName by remember(activeSaving) { mutableStateOf(activeSaving?.accountName) }
        var isActiveInput by remember(activeSaving) { mutableStateOf(activeSaving?.isActive ?: true) }
        var showDayPicker by remember(activeSaving) { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = {
                showAddSavingsDialog = false
                editingSavings = null
            },
            containerColor = colorScheme.surface,
            tonalElevation = 0.dp,
            title = {
                Text(
                    text = if (activeSaving != null) stringResource(R.string.sub_dialog_edit_savings) else stringResource(R.string.sub_dialog_add_savings),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text(stringResource(R.string.sub_savings_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )
                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text(stringResource(R.string.sub_savings_amount_label)) },
                        placeholder = { Text("0.00") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )

                    OutlinedTextField(
                        value = categoryInput,
                        onValueChange = { categoryInput = it },
                        label = { Text(stringResource(R.string.sub_savings_cat_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )

                    // 储蓄分类快捷点选
                    Column {
                        Text(stringResource(R.string.sub_savings_quick_cat), fontSize = 12.sp, color = colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val options = listOf("定期存款", "应急基金", "投资理财", "心愿基金", "买房基金", "教育金", "退休金", "黄金储蓄", "其他")
                            options.forEach { opt ->
                                val sel = categoryInput == opt
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (sel) Sky700 else colorScheme.surfaceVariant,
                                    modifier = Modifier.clickable { categoryInput = opt }
                                ) {
                                    Text(
                                        text = CategoryUiHelper.getLocalizedCategoryName(context, opt),
                                        fontSize = 11.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                        color = if (sel) Color.White else colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 存入账户选择
                    Column {
                        Text(stringResource(R.string.sub_savings_account_label), fontSize = 12.sp, color = colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val noneSelected = selectedAccountId == null && selectedAccountName == null
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (noneSelected) Sky700 else colorScheme.surfaceVariant,
                                modifier = Modifier.clickable {
                                    selectedAccountId = null
                                    selectedAccountName = null
                                }
                            ) {
                                Text(
                                    text = stringResource(R.string.sub_unbound_account),
                                    fontSize = 11.sp,
                                    fontWeight = if (noneSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (noneSelected) Color.White else colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            localAccounts.forEach { acc ->
                                val sel = selectedAccountId == acc.id || (selectedAccountId == null && selectedAccountName == acc.name)
                                val icon = when {
                                    acc.type.equals("savings", ignoreCase = true) -> "🏦 "
                                    acc.type.equals("investment", ignoreCase = true) -> "📈 "
                                    acc.name.contains("Touch") || acc.name.contains("TNG") -> "📱 "
                                    else -> "💳 "
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (sel) Sky700 else colorScheme.surfaceVariant,
                                    modifier = Modifier.clickable {
                                        selectedAccountId = acc.id
                                        selectedAccountName = acc.name
                                    }
                                ) {
                                    Text(
                                        text = "$icon${acc.name}",
                                        fontSize = 11.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                        color = if (sel) Color.White else colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = dayInput,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.sub_savings_cycle_label)) },
                            trailingIcon = {
                                IconButton(onClick = { showDayPicker = true }) {
                                    Icon(
                                        imageVector = Icons.Default.CalendarToday,
                                        contentDescription = stringResource(R.string.sub_savings_pick_date_desc),
                                        tint = ledgerColors.info,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                            colors = ledgerInputColors()
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showDayPicker = true }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = isActiveInput,
                            onCheckedChange = { isActiveInput = it },
                            colors = CheckboxDefaults.colors(checkedColor = Sky700)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.sub_plan_active_switch), fontSize = 13.sp, color = colorScheme.onSurface)
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (activeSaving != null) {
                        TextButton(
                            onClick = {
                                isSubmitting = true
                                scope.launch {
                                    NativeLedgerApi.deleteFixedSavings(context, activeSaving.id)
                                    isSubmitting = false
                                    editingSavings = null
                                    AppToastManager.show(context.getString(R.string.sub_savings_deleted_toast))
                                    onRefresh()
                                }
                            },
                            enabled = !isSubmitting
                        ) {
                            Text(stringResource(R.string.common_delete), color = ledgerColors.expense)
                        }
                    }
                    Button(
                        onClick = {
                            val name = nameInput.trim()
                            val amount = amountInput.toDoubleOrNull() ?: 0.0
                            if (name.isEmpty() || amount <= 0.0) {
                                AppToastManager.show(context.getString(R.string.sub_input_valid_name_amount))
                                return@Button
                            }
                            isSubmitting = true
                            scope.launch {
                                val res = NativeLedgerApi.saveFixedSavings(
                                    context = context,
                                    id = activeSaving?.id,
                                    name = name,
                                    category = categoryInput.trim().ifEmpty { "定期存款" },
                                    amount = amount,
                                    currency = "MYR",
                                    arrivalDay = dayInput.trim().ifEmpty { "每月1号" },
                                    isActive = isActiveInput,
                                    accountId = selectedAccountId,
                                    accountName = selectedAccountName
                                )
                                isSubmitting = false
                                res.onSuccess {
                                    showAddSavingsDialog = false
                                    editingSavings = null
                                    AppToastManager.show(context.getString(R.string.sub_savings_saved_toast))
                                    onRefresh()
                                }.onFailure {
                                    AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Sky700, contentColor = Color.White),
                        shape = RoundedCornerShape(8.dp),
                        enabled = !isSubmitting
                    ) {
                        Text(stringResource(R.string.common_save))
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showAddSavingsDialog = false
                        editingSavings = null
                    }
                ) {
                    Text(stringResource(R.string.common_cancel), color = colorScheme.onSurfaceVariant)
                }
            }
        )

        if (showDayPicker) {
            MonthlyDayPickerDialog(
                title = stringResource(R.string.sub_pick_monthly_day_savings_title),
                currentValue = dayInput,
                accentColor = ledgerColors.info,
                onDaySelected = { selected ->
                    dayInput = selected
                    showDayPicker = false
                },
                onDismissRequest = { showDayPicker = false }
            )
        }
    }
}

/**
 * 主题自适应每月周期日期选择弹窗 (1 ~ 31 号 + 月末)
 */
@Composable
fun MonthlyDayPickerDialog(
    title: String = stringResource(R.string.sub_cycle_dialog_default_title),
    currentValue: String,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onDaySelected: (String) -> Unit,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current
    val onAccentColor = if (ledgerColors.isDark) colorScheme.background else Color.White
    val initialDayNum = remember(currentValue) {
        if (currentValue.contains("底") || currentValue.contains("末") || currentValue.contains("end", ignoreCase = true) || currentValue.contains("akhir", ignoreCase = true)) {
            -1
        } else {
            Regex("\\d+").find(currentValue)?.value?.toIntOrNull() ?: 1
        }
    }

    var selectedDay by remember { mutableStateOf(initialDayNum) }

    val quickOptions = listOf(
        1 to stringResource(R.string.sub_day_fmt, 1),
        5 to stringResource(R.string.sub_day_fmt, 5),
        10 to stringResource(R.string.sub_day_fmt, 10),
        15 to stringResource(R.string.sub_day_fmt, 15),
        20 to stringResource(R.string.sub_day_fmt, 20),
        25 to stringResource(R.string.sub_day_fmt, 25),
        -1 to stringResource(R.string.sub_day_end_of_month)
    )

    AlertDialog(
        onDismissRequest = onDismissRequest,
        containerColor = colorScheme.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(20.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarToday,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.sub_cycle_dialog_hint),
                        fontSize = 11.sp,
                        color = ledgerColors.textMuted
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 快捷推荐标签
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.sub_quick_recommendation),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickOptions.forEach { (day, label) ->
                            val isSel = selectedDay == day
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSel) accentColor else colorScheme.surfaceVariant,
                                modifier = Modifier.clickable {
                                    selectedDay = day
                                    val formatted = if (day == -1) context.getString(R.string.sub_day_end_of_month) else context.getString(R.string.sub_day_fmt, day)
                                    onDaySelected(formatted)
                                }
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSel) onAccentColor else colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = colorScheme.outline, thickness = 0.8.dp)

                // 1 ~ 31 号 日历网格
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.sub_all_days_label),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (selectedDay == -1) stringResource(R.string.sub_current_day_end_of_month) else stringResource(R.string.sub_current_day_fmt, selectedDay),
                            fontSize = 11.sp,
                            color = accentColor,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // 7 列日历网格
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (row in 0..4) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                for (col in 0..6) {
                                    val day = row * 7 + col + 1
                                    if (day <= 31) {
                                        val isSel = selectedDay == day
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (isSel) accentColor else colorScheme.surfaceVariant)
                                                .clickable {
                                                    selectedDay = day
                                                    onDaySelected(context.getString(R.string.sub_day_fmt, day))
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "$day",
                                                fontSize = 13.sp,
                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSel) onAccentColor else colorScheme.onSurface
                                            )
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.size(36.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val formatted = if (selectedDay == -1) context.getString(R.string.sub_day_end_of_month) else context.getString(R.string.sub_day_fmt, selectedDay)
                    onDaySelected(formatted)
                },
                colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = onAccentColor),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(stringResource(R.string.common_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(R.string.common_cancel), color = colorScheme.onSurfaceVariant)
            }
        }
    )
}

