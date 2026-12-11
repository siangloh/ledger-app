package com.siangloh.ledger.ui.compose

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.R
import com.siangloh.ledger.data.BudgetItemRecord
import com.siangloh.ledger.data.BudgetOverviewRecord
import com.siangloh.ledger.data.NativeLedgerApi
import com.siangloh.ledger.ui.compose.theme.*
import kotlinx.coroutines.launch
import java.util.Locale
import com.siangloh.ledger.ui.compose.components.AnimatedAmountText
import com.siangloh.ledger.ui.compose.components.AppToastManager
import com.siangloh.ledger.ui.compose.components.rememberAnimatedProgress

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetManagementPage(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current

    var overview by remember { mutableStateOf<BudgetOverviewRecord?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var showSetOverallDialog by remember { mutableStateOf(false) }
    var editingCategoryBudget by remember { mutableStateOf<BudgetItemRecord?>(null) }
    var showAddCategoryBudgetDialog by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    fun loadBudget() {
        if (overview == null) isLoading = true
        errorMessage = null
        scope.launch {
            val res = NativeLedgerApi.getBudgetOverview(context)
            isLoading = false
            res.onSuccess {
                overview = it
            }.onFailure {
                errorMessage = it.message ?: context.getString(R.string.budget_load_error)
            }
        }
    }

    LaunchedEffect(Unit) {
        loadBudget()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.budget_title),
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
                    IconButton(onClick = { showAddCategoryBudgetDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.budget_add_category_btn),
                            tint = colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colorScheme.surface)
            )
        },
        containerColor = colorScheme.background
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(36.dp),
                        color = colorScheme.primary,
                        strokeWidth = 3.dp
                    )
                }
            } else if (errorMessage != null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(text = errorMessage ?: "", color = ledgerColors.expense, fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { loadBudget() },
                        colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(stringResource(R.string.common_retry), color = Color.White)
                    }
                }
            } else {
                val data = overview
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // 1. 月度总预算专区
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                            border = BorderStroke(1.dp, colorScheme.outline),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f, fill = false),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = stringResource(R.string.budget_overall_title),
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (data != null && data.overall.isSet) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            val badgeBg = when (data.overall.level) {
                                                "over", "danger" -> ledgerColors.expenseBg
                                                "warn", "warning", "reached" -> ledgerColors.warningBg
                                                else -> colorScheme.primaryContainer
                                            }
                                            val badgeColor = when (data.overall.level) {
                                                "over", "danger" -> ledgerColors.expense
                                                "warn", "warning", "reached" -> ledgerColors.warning
                                                else -> colorScheme.primary
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .background(badgeBg, RoundedCornerShape(10.dp))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = String.format(Locale.getDefault(), "%.2f%%", data.overall.pct),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = badgeColor
                                                )
                                            }
                                            if (data.overall.level == "over" || data.overall.level == "danger") {
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = ledgerColors.expenseBg
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.budget_status_over),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = ledgerColors.expense,
                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                    )
                                                }
                                            } else if (data.overall.level == "reached") {
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = ledgerColors.warningBg
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.budget_status_reached),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = ledgerColors.warning,
                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                    )
                                                }
                                            } else if (data.overall.level == "warn" || data.overall.level == "warning") {
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = ledgerColors.warningBg
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.budget_status_warn),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = ledgerColors.warning,
                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(8.dp))

                                    TextButton(
                                        onClick = { showSetOverallDialog = true },
                                        modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                                    ) {
                                        Text(
                                            text = if (data != null && data.overall.isExplicit) stringResource(R.string.budget_edit_overall_btn)
                                                   else stringResource(R.string.budget_set_overall_btn),
                                            color = colorScheme.primary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            maxLines = 1
                                        )
                                    }
                                }

                                if (data != null && data.overall.isSet) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        Row(verticalAlignment = Alignment.Bottom) {
                                            AnimatedAmountText(
                                                amount = data.overall.spent,
                                                currency = "RM",
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = colorScheme.onSurface
                                            )
                                            Text(
                                                text = " / ",
                                                fontSize = 12.sp,
                                                color = colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(bottom = 1.dp)
                                            )
                                            AnimatedAmountText(
                                                amount = data.overall.limit,
                                                currency = "RM",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(bottom = 1.dp)
                                            )
                                        }
                                        if (data.overall.remaining < 0) {
                                            Text(
                                                text = stringResource(
                                                    R.string.budget_overspent_format,
                                                    String.format(Locale.getDefault(), "RM %.2f", -data.overall.remaining)
                                                ),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = ledgerColors.expense
                                            )
                                        } else {
                                            Text(
                                                text = stringResource(
                                                    R.string.budget_remaining_format,
                                                    String.format(Locale.getDefault(), "RM %.2f", data.overall.remaining)
                                                ),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = colorScheme.primary
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))
                                    val progressPct = ((data.overall.pct) / 100.0).toFloat().coerceIn(0f, 1f)
                                    val animatedProgressPct = rememberAnimatedProgress(progressPct, label = "budgetOverallProgress")
                                    val barColor = when (data.overall.level) {
                                        "over" -> ledgerColors.expense
                                        "warn", "reached" -> ledgerColors.warning
                                        else -> colorScheme.primary
                                    }
                                    LinearProgressIndicator(
                                        progress = { animatedProgressPct },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                        color = barColor,
                                        trackColor = colorScheme.outlineVariant
                                    )

                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .background(colorScheme.primaryContainer, RoundedCornerShape(6.dp))
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    R.string.budget_daily_allowance_format,
                                                    String.format(Locale.getDefault(), "RM %.2f", data.overall.dailyAllowance)
                                                ),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colorScheme.primary
                                            )
                                        }

                                        Spacer(modifier = Modifier.width(8.dp))

                                        Text(
                                            text = stringResource(
                                                R.string.budget_cycle_days_format,
                                                data.billingCycle.remainingDays
                                            ),
                                            fontSize = 11.sp,
                                            color = ledgerColors.textSubtle
                                        )
                                    }
                                } else {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = stringResource(R.string.budget_no_budget) + stringResource(R.string.budget_no_budget_desc),
                                        fontSize = 12.sp,
                                        color = ledgerColors.textSubtle
                                    )
                                }
                            }
                        }
                    }

                    // 2. 分类预算列表
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.budget_categories_title_fmt, data?.categories?.size ?: 0),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface
                            )
                            TextButton(
                                onClick = { showAddCategoryBudgetDialog = true },
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.budget_add_category_btn), color = colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }

                    val catList = (data?.categories ?: emptyList()).distinctBy { it.category }
                    if (catList.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.budget_no_categories_hint),
                                    fontSize = 12.sp,
                                    color = ledgerColors.textSubtle,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        items(catList, key = { it.category }) { cat ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editingCategoryBudget = cat },
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                                border = BorderStroke(1.dp, colorScheme.outline)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .background(
                                                        try {
                                                            Color(android.graphics.Color.parseColor(cat.color))
                                                        } catch (_: Exception) {
                                                            colorScheme.primary
                                                        },
                                                        CircleShape
                                                    )
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = CategoryUiHelper.getLocalizedCategoryName(context, cat.category),
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colorScheme.onSurface
                                            )
                                            if (cat.level == "over") {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = ledgerColors.expenseBg
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.budget_status_over),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = ledgerColors.expense,
                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                    )
                                                }
                                            } else if (cat.level == "reached") {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = ledgerColors.warningBg
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.budget_status_reached),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = ledgerColors.warning,
                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                    )
                                                }
                                            } else if (cat.level == "warn") {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = ledgerColors.warningBg
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.budget_status_warn),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = ledgerColors.warning,
                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                        }

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = String.format(Locale.getDefault(), "%.2f%%", cat.pct),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = when (cat.level) {
                                                    "over" -> ledgerColors.expense
                                                    "warn", "reached" -> ledgerColors.warning
                                                    else -> colorScheme.primary
                                                }
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            IconButton(
                                                onClick = { editingCategoryBudget = cat },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = stringResource(R.string.common_edit),
                                                    tint = ledgerColors.textSubtle,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = stringResource(R.string.budget_spent_limit_fmt, String.format(Locale.getDefault(), "%.2f", cat.spent), String.format(Locale.getDefault(), "%.2f", cat.limit)),
                                            fontSize = 11.sp,
                                            color = ledgerColors.textMuted
                                        )
                                        if (cat.remaining < 0) {
                                            Text(
                                                text = stringResource(R.string.budget_overspent_format, String.format(Locale.getDefault(), "RM %.2f", -cat.remaining)),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = ledgerColors.expense
                                            )
                                        } else {
                                            Text(
                                                text = stringResource(R.string.budget_remaining_format, String.format(Locale.getDefault(), "RM %.2f", cat.remaining)),
                                                fontSize = 11.sp,
                                                color = ledgerColors.textMuted
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))
                                    val catPct = (cat.pct / 100.0).toFloat().coerceIn(0f, 1f)
                                    val animatedCatPct = rememberAnimatedProgress(catPct, label = "budgetCatProgress_${cat.category}")
                                    val cBarColor = when (cat.level) {
                                        "over" -> ledgerColors.expense
                                        "warn", "reached" -> ledgerColors.warning
                                        else -> colorScheme.primary
                                    }
                                    LinearProgressIndicator(
                                        progress = { animatedCatPct },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp)),
                                        color = cBarColor,
                                        trackColor = colorScheme.outlineVariant
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    // Sub-dialog 1: 设置月度总预算
    if (showSetOverallDialog) {
        var limitInput by remember {
            mutableStateOf(
                if (overview != null && overview!!.overall.isExplicit && overview!!.overall.limit > 0)
                    String.format(Locale.getDefault(), "%.2f", overview!!.overall.limit)
                else ""
            )
        }
        AlertDialog(
            onDismissRequest = { showSetOverallDialog = false },
            containerColor = colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.budget_set_dialog_title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.budget_overall_dialog_tip),
                        fontSize = 13.sp,
                        color = ledgerColors.textMuted
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = limitInput,
                        onValueChange = { limitInput = it },
                        label = { Text(stringResource(R.string.budget_overall_limit_label)) },
                        placeholder = { Text(stringResource(R.string.budget_amount_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val num = limitInput.toDoubleOrNull() ?: 0.0
                        isSubmitting = true
                        scope.launch {
                            val res = NativeLedgerApi.saveOverallBudget(context, num)
                            isSubmitting = false
                            res.onSuccess {
                                AppToastManager.show(context.getString(R.string.budget_overall_set_success))
                                showSetOverallDialog = false
                                loadBudget()
                            }.onFailure {
                                AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                            }
                        }
                    },
                    enabled = !isSubmitting,
                    colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.budget_save_btn), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSetOverallDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.budget_cancel_btn), color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // Sub-dialog 2: 编辑/删除已有分类预算
    editingCategoryBudget?.let { cat ->
        var catLimitInput by remember {
            mutableStateOf(String.format(Locale.getDefault(), "%.2f", cat.limit))
        }
        AlertDialog(
            onDismissRequest = { editingCategoryBudget = null },
            containerColor = colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.budget_set_cat_dialog_title, cat.category),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.budget_cat_dialog_tip_fmt, CategoryUiHelper.getLocalizedCategoryName(context, cat.category)),
                        fontSize = 13.sp,
                        color = ledgerColors.textMuted
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = catLimitInput,
                        onValueChange = { catLimitInput = it },
                        label = { Text(stringResource(R.string.budget_limit_myr_label)) },
                        placeholder = { Text(stringResource(R.string.budget_amount_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            isSubmitting = true
                            scope.launch {
                                val res = NativeLedgerApi.deleteCategoryBudget(context, cat.category)
                                isSubmitting = false
                                res.onSuccess {
                                    AppToastManager.show(context.getString(R.string.budget_cat_cleared_toast))
                                    editingCategoryBudget = null
                                    loadBudget()
                                }.onFailure {
                                    AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                }
                            }
                        },
                        enabled = !isSubmitting,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(stringResource(R.string.budget_delete_btn), color = ledgerColors.expense)
                    }

                    Button(
                        onClick = {
                            val num = catLimitInput.toDoubleOrNull() ?: 0.0
                            isSubmitting = true
                            scope.launch {
                                val res = NativeLedgerApi.saveCategoryBudget(context, cat.category, num)
                                isSubmitting = false
                                res.onSuccess {
                                    AppToastManager.show(context.getString(R.string.budget_cat_saved_toast))
                                    editingCategoryBudget = null
                                    loadBudget()
                                }.onFailure {
                                    AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                }
                            }
                        },
                        enabled = !isSubmitting,
                        colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(stringResource(R.string.budget_save_btn), color = Color.White)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { editingCategoryBudget = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.budget_cancel_btn), color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // Sub-dialog 3: 新增分类预算
    if (showAddCategoryBudgetDialog) {
        var newCatName by remember { mutableStateOf("") }
        var newCatLimit by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddCategoryBudgetDialog = false },
            containerColor = colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.budget_add_category_btn),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.budget_cat_dialog_hint),
                        fontSize = 13.sp,
                        color = ledgerColors.textMuted
                    )
                    OutlinedTextField(
                        value = newCatName,
                        onValueChange = { newCatName = it },
                        label = { Text(stringResource(R.string.budget_cat_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )
                    OutlinedTextField(
                        value = newCatLimit,
                        onValueChange = { newCatLimit = it },
                        label = { Text(stringResource(R.string.budget_monthly_limit_label)) },
                        placeholder = { Text(stringResource(R.string.budget_monthly_limit_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newCatName.trim()
                        val num = newCatLimit.toDoubleOrNull() ?: 0.0
                        if (name.isEmpty() || num <= 0.0) {
                            AppToastManager.show(context.getString(R.string.budget_cat_input_invalid))
                            return@Button
                        }
                        isSubmitting = true
                        scope.launch {
                            val res = NativeLedgerApi.saveCategoryBudget(context, name, num)
                            isSubmitting = false
                            res.onSuccess {
                                AppToastManager.show(context.getString(R.string.budget_cat_set_success_fmt, CategoryUiHelper.getLocalizedCategoryName(context, name)))
                                showAddCategoryBudgetDialog = false
                                loadBudget()
                            }.onFailure {
                                AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                            }
                        }
                    },
                    enabled = !isSubmitting,
                    colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.budget_save_btn), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAddCategoryBudgetDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.budget_cancel_btn), color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}
