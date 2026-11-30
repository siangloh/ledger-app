package com.siangloh.ledger.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.core.format.currentMonthString
import com.siangloh.ledger.core.format.formatMoney
import com.siangloh.ledger.core.format.shiftMonth
import com.siangloh.ledger.data.BudgetLevel
import com.siangloh.ledger.data.BudgetStore
import com.siangloh.ledger.data.SharedAccountsSummary
import com.siangloh.ledger.data.SharedLedgerEngine
import com.siangloh.ledger.data.SharedOverviewStats
import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedCategoryBadge
import com.siangloh.ledger.ui.components.SharedSourceBrandBadge
import com.siangloh.ledger.ui.components.SharedMonthSwitcher
import com.siangloh.ledger.ui.i18n.LedgerUiStrings
import com.siangloh.ledger.ui.i18n.SharedStrings
import kotlinx.coroutines.CancellationException
import kotlin.math.abs
import kotlin.math.roundToInt
import com.siangloh.ledger.ui.theme.ExpenseRed
import com.siangloh.ledger.ui.theme.IncomeGreen
import com.siangloh.ledger.ui.theme.PrimaryTeal
import com.siangloh.ledger.ui.theme.Slate100
import com.siangloh.ledger.ui.theme.Slate200
import com.siangloh.ledger.ui.theme.Slate400
import com.siangloh.ledger.ui.theme.Slate50
import com.siangloh.ledger.ui.theme.Slate500
import com.siangloh.ledger.ui.theme.Slate600
import com.siangloh.ledger.ui.theme.Slate900
import com.siangloh.ledger.ui.theme.Teal50

@Composable
fun SharedOverviewTab(
    dataRevision: Int,
    onNavigateToAdd: () -> Unit,
    onNavigateToRecords: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val currentLang by LocaleStateHolder.language.collectAsState()
    val s = remember(currentLang) { SharedStrings.forLanguage(currentLang) }
    var selectedMonth by remember { mutableStateOf(currentMonthString()) }
    var slideDir by remember { mutableStateOf(0) }
    var overviewStats by remember {
        mutableStateOf(
            SharedOverviewStats(
                period = "month",
                yearMonth = selectedMonth,
                income = 0.0,
                expense = 0.0,
                savings = 0.0,
                netBalance = 0.0,
                recentTransactions = emptyList()
            )
        )
    }
    var accountsSummary by remember {
        mutableStateOf(
            SharedAccountsSummary(
                totalAssets = 0.0,
                totalLiabilities = 0.0,
                netWorth = 0.0,
                items = emptyList()
            )
        )
    }

    var monthlyBudget by remember { mutableDoubleStateOf(BudgetStore.getMonthlyBudget()) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var budgetInputText by remember { mutableStateOf("") }

    LaunchedEffect(selectedMonth, dataRevision) {
        try {
            SharedLedgerEngine.initDefaultsIfNeeded()
            val loadedStats = SharedLedgerEngine.getOverviewStats(selectedMonth)
            val loadedAccounts = SharedLedgerEngine.getAccountsSummary(selectedMonth)
            overviewStats = loadedStats
            accountsSummary = loadedAccounts
            monthlyBudget = BudgetStore.getMonthlyBudget()
        } catch (e: CancellationException) {
            throw e
        } catch (err: Throwable) {
            println("SharedOverviewTab load error: ${err.message}")
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Slate50)
            .testTag("overview_root"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = s.overviewTitle,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Slate900
                )

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Slate200)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountBalanceWallet,
                            contentDescription = null,
                            tint = PrimaryTeal,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${s.netWorth} ${formatSignedRm(accountsSummary.netWorth)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Slate900,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        item {
            SharedMonthSwitcher(
                yearMonth = selectedMonth,
                slideDir = slideDir,
                onPrev = {
                    slideDir = -1
                    selectedMonth = shiftMonth(selectedMonth, -1)
                },
                onNext = {
                    slideDir = 1
                    selectedMonth = shiftMonth(selectedMonth, 1)
                }
            )
        }

        item {
            OverviewHeroCard(stats = overviewStats, lang = currentLang, s = s)
        }

        item {
            OverviewMonthlyBudgetCard(
                monthExpense = overviewStats.expense,
                monthlyBudget = monthlyBudget,
                s = s,
                onEditClick = {
                    budgetInputText = if (monthlyBudget > 0.0) {
                        formatMoney(monthlyBudget, decimals = 2, grouping = false)
                    } else {
                        ""
                    }
                    showBudgetDialog = true
                }
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = s.recentTransactions,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Slate900
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(onClick = onNavigateToRecords) {
                        Text(
                            text = s.viewAll,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PrimaryTeal
                        )
                    }

                    Surface(
                        onClick = onNavigateToAdd,
                        shape = CircleShape,
                        color = PrimaryTeal,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("overview_btn_add")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = s.addTransaction,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        if (overviewStats.recentTransactions.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Slate200)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Teal50,
                            modifier = Modifier.size(54.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
                                    contentDescription = null,
                                    tint = PrimaryTeal,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = s.noTransactionsYet,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Slate900
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = SharedStrings.format1(s.recordFirstEntryFmt, selectedMonth),
                            fontSize = 13.sp,
                            color = Slate500
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = onNavigateToAdd,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PrimaryTeal,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = s.addTransaction,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        } else {
            items(
                items = overviewStats.recentTransactions,
                key = { it.id }
            ) { tx ->
                val accName = accountsSummary.items.firstOrNull { it.account.id == tx.accountId }?.account?.name
                OverviewTransactionRow(tx = tx, accountName = accName, lang = currentLang)
            }
        }

        item {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showBudgetDialog) {
        AlertDialog(
            onDismissRequest = { showBudgetDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = s.editBudgetTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Slate900
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = budgetInputText,
                        onValueChange = { budgetInputText = it },
                        label = { Text(s.budgetLimitLabel) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryTeal,
                            unfocusedBorderColor = Slate200,
                            focusedLabelColor = PrimaryTeal
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (monthlyBudget > 0.0) {
                        TextButton(
                            onClick = {
                                BudgetStore.setMonthlyBudget(0.0)
                                monthlyBudget = 0.0
                                showBudgetDialog = false
                                onDataChanged()
                                showPlatformToast(s.budgetCleared)
                            }
                        ) {
                            Text(
                                text = s.clearBudget,
                                color = ExpenseRed,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = budgetInputText.trim().toDoubleOrNull()
                        if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
                            showPlatformToast(s.enterAmountGtZero)
                            return@Button
                        }
                        BudgetStore.setMonthlyBudget(parsed)
                        monthlyBudget = BudgetStore.getMonthlyBudget()
                        showBudgetDialog = false
                        onDataChanged()
                        showPlatformToast(s.budgetUpdated)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PrimaryTeal,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(s.save, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBudgetDialog = false }) {
                    Text(s.cancel, color = Slate600)
                }
            }
        )
    }
}

private val BudgetAmber = Color(0xFFF59E0B)

private fun formatSignedRm(amount: Double): String =
    if (amount < 0.0) "-RM ${formatMoney(abs(amount))}" else "RM ${formatMoney(amount)}"

@Composable
private fun OverviewMonthlyBudgetCard(
    monthExpense: Double,
    monthlyBudget: Double,
    s: LedgerUiStrings,
    onEditClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onEditClick)
            .testTag("overview_budget_card"),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Slate200)
    ) {
        if (monthlyBudget <= 0.0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Teal50),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Savings,
                            contentDescription = null,
                            tint = PrimaryTeal,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = s.monthlyBudgetTitle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Slate900
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Teal50,
                    border = BorderStroke(1.dp, PrimaryTeal.copy(alpha = 0.25f))
                ) {
                    Text(
                        text = s.setMonthlyBudgetBtn,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PrimaryTeal,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        } else {
            val progress = remember(monthExpense, monthlyBudget) {
                BudgetStore.evaluateBudget(monthExpense, monthlyBudget)
            }
            val barColor = when (progress.level) {
                BudgetLevel.EXCEEDED -> ExpenseRed
                BudgetLevel.WARNING -> BudgetAmber
                BudgetLevel.OK -> PrimaryTeal
            }
            val statusText = if (progress.remaining >= 0.0) {
                SharedStrings.format1(s.budgetRemainingFmt, formatMoney(progress.remaining))
            } else {
                SharedStrings.format1(s.budgetOverspentFmt, formatMoney(abs(progress.remaining)))
            }
            val pct = (progress.ratio * 100.0).roundToInt().coerceAtLeast(0)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = s.monthlyBudgetTitle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Slate900
                        )
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = Slate400,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = statusText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = barColor
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Slate100)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.ratio.toFloat().coerceIn(0f, 1f))
                            .height(8.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(barColor)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = SharedStrings.format2(
                            s.budgetSpentOfFmt,
                            formatMoney(progress.spent),
                            formatMoney(progress.limit)
                        ),
                        fontSize = 12.sp,
                        color = Slate500
                    )
                    Text(
                        text = "$pct%",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = barColor
                    )
                }
            }
        }
    }
}

@Composable
private fun OverviewHeroCard(
    stats: SharedOverviewStats,
    lang: String,
    s: LedgerUiStrings
) {
    val income = stats.income.coerceAtLeast(0.0)
    val expense = stats.expense.coerceAtLeast(0.0)
    val savings = stats.savings.coerceAtLeast(0.0)
    val net = stats.netBalance
    val isPositive = net >= 0.0
    val absNet = if (net < 0.0) -net else net

    val spentLabel = when (lang) {
        "en" -> "Spent RM ${formatMoney(expense)}"
        "ms" -> "Belanja RM ${formatMoney(expense)}"
        else -> "已花 RM ${formatMoney(expense)}"
    }
    val statusLabel = when (lang) {
        "en" -> if (isPositive) "Left RM ${formatMoney(absNet)}" else "Over RM ${formatMoney(absNet)}"
        "ms" -> if (isPositive) "Baki RM ${formatMoney(absNet)}" else "Defisit RM ${formatMoney(absNet)}"
        else -> if (isPositive) "剩余 RM ${formatMoney(absNet)}" else "超支 RM ${formatMoney(absNet)}"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Slate200)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            Text(
                text = s.netBalance,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Slate500
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = formatSignedRm(stats.netBalance),
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (stats.netBalance < 0.0) ExpenseRed else Slate900,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = Slate100, thickness = 1.dp)
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HeroMetricItem(
                    label = s.income,
                    amount = stats.income,
                    valueColor = IncomeGreen,
                    modifier = Modifier.weight(1f)
                )
                HeroMetricItem(
                    label = s.expense,
                    amount = stats.expense,
                    valueColor = ExpenseRed,
                    modifier = Modifier.weight(1f)
                )
                HeroMetricItem(
                    label = s.savings,
                    amount = stats.savings,
                    valueColor = PrimaryTeal,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Android-parity 3-color spent / savings / remaining progress bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(ExpenseRed)
                    )
                    Text(
                        text = spentLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Slate600
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (isPositive) IncomeGreen else ExpenseRed)
                    )
                    Text(
                        text = statusLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isPositive) IncomeGreen else ExpenseRed
                    )
                }
            }

            Spacer(modifier = Modifier.height(7.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Slate100)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (income > 0.0) {
                        val expW = (expense / income).coerceIn(0.0, 1.0).toFloat()
                        val savW = (savings / income).coerceIn(0.0, 1.0).toFloat()
                        val availW = if (isPositive) (net / income).coerceIn(0.0, 1.0).toFloat() else 0f
                        val sumW = expW + savW + availW
                        if (sumW > 0f) {
                            if (expW > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(expW)
                                        .fillMaxHeight()
                                        .background(ExpenseRed)
                                )
                            }
                            if (savW > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(savW)
                                        .fillMaxHeight()
                                        .background(Color(0xFFD97706))
                                )
                            }
                            if (availW > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(availW)
                                        .fillMaxHeight()
                                        .background(IncomeGreen)
                                )
                            }
                        }
                    } else if (expense > 0.0 || savings > 0.0) {
                        val totalOut = expense + savings
                        val expW = (expense / totalOut).toFloat()
                        val savW = (savings / totalOut).toFloat()
                        if (expW > 0f) {
                            Box(
                                modifier = Modifier
                                    .weight(expW)
                                    .fillMaxHeight()
                                    .background(ExpenseRed)
                            )
                        }
                        if (savW > 0f) {
                            Box(
                                modifier = Modifier
                                    .weight(savW)
                                    .fillMaxHeight()
                                    .background(Color(0xFFD97706))
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMetricItem(
    label: String,
    amount: Double,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = Slate500,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = formatSignedRm(amount),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OverviewTransactionRow(
    tx: LocalTransaction,
    accountName: String?,
    lang: String
) {
    val cleanCategory = remember(tx.category) { SharedLedgerEngine.cleanCategoryName(tx.category) }
    val displayCategory = remember(cleanCategory, lang) { SharedStrings.localizeCategory(cleanCategory, lang) }
    val amountPrefix = when (tx.type) {
        "income" -> "+"
        "expense" -> "-"
        else -> ""
    }
    val amountColor = when (tx.type) {
        "income" -> IncomeGreen
        "expense" -> ExpenseRed
        "savings" -> PrimaryTeal
        else -> Slate600
    }
    val subtitle = buildString {
        if (tx.note.isNotBlank()) {
            append(tx.note.trim())
            append(" · ")
        }
        append(tx.date)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Slate200)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SharedCategoryBadge(
                category = cleanCategory,
                type = tx.type,
                size = 40.dp
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = displayCategory,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Slate900,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    SharedSourceBrandBadge(
                        channel = tx.channel,
                        accountName = accountName,
                        source = tx.source,
                        note = tx.note,
                        lang = lang
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = Slate400,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Text(
                text = "${amountPrefix}RM ${formatMoney(tx.amount)}",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = amountColor,
                maxLines = 1
            )
        }
    }
}
