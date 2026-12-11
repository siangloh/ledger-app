package com.siangloh.ledger.ui.compose

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.TextUtils
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.*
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
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.LocalLedgerRepository
import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.ui.compose.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import com.siangloh.ledger.ui.compose.components.AnimatedAmountText
import com.siangloh.ledger.ui.compose.components.AppToastManager
import com.siangloh.ledger.ui.compose.components.LedgerMotion
import com.siangloh.ledger.ui.compose.components.rememberAnimatedProgress

private const val REPORT_TAG = "FinancialReportScreen"

private tailrec fun Context.findReportActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findReportActivity()
    else -> null
}

private enum class ReportMode { MONTH, YEAR }

private data class CategorySpendItem(
    val category: String,
    val amount: Double,
    val percentage: Double,
    val txCount: Int
)

private data class FinancialReportData(
    val periodLabel: String,
    val totalIncome: Double,
    val totalExpense: Double,
    val totalSavings: Double,
    val netBalance: Double,
    val savingsRate: Double,
    val dailyAverageExpense: Double,
    val transactionCount: Int,
    val prevExpense: Double,
    val prevIncome: Double,
    val expenseChangePct: Double?,
    val incomeChangePct: Double?,
    val topCategories: List<CategorySpendItem>
)

private fun computeFinancialReport(
    allTransactions: List<LocalTransaction>,
    mode: ReportMode,
    year: Int,
    month: Int // 1..12
): FinancialReportData {
    val currentPrefix = if (mode == ReportMode.MONTH) {
        String.format(Locale.US, "%04d-%02d", year, month)
    } else {
        String.format(Locale.US, "%04d", year)
    }

    val (prevYear, prevMonth) = if (mode == ReportMode.MONTH) {
        if (month == 1) (year - 1) to 12 else year to (month - 1)
    } else {
        (year - 1) to month
    }
    val prevPrefix = if (mode == ReportMode.MONTH) {
        String.format(Locale.US, "%04d-%02d", prevYear, prevMonth)
    } else {
        String.format(Locale.US, "%04d", prevYear)
    }

    val currentTxs = allTransactions.filter { it.date.startsWith(currentPrefix) }
    val prevTxs = allTransactions.filter { it.date.startsWith(prevPrefix) }

    var totalIncome = 0.0
    var totalExpense = 0.0
    var totalSavings = 0.0
    var fromSavingsExpense = 0.0
    val catAmountMap = mutableMapOf<String, Double>()
    val catCountMap = mutableMapOf<String, Int>()

    for (tx in currentTxs) {
        when (tx.type) {
            "expense" -> {
                totalExpense += tx.amount
                if (LocalLedgerRepository.isFromSavings(tx.tags)) {
                    totalSavings -= tx.amount
                    fromSavingsExpense += tx.amount
                }
                val cleanCat = CategoryUiHelper.cleanCategoryName(tx.category)
                catAmountMap[cleanCat] = (catAmountMap[cleanCat] ?: 0.0) + tx.amount
                catCountMap[cleanCat] = (catCountMap[cleanCat] ?: 0) + 1
            }
            "income" -> totalIncome += tx.amount
            "savings" -> totalSavings += tx.amount
        }
    }

    var prevIncome = 0.0
    var prevExpense = 0.0
    for (tx in prevTxs) {
        when (tx.type) {
            "expense" -> prevExpense += tx.amount
            "income" -> prevIncome += tx.amount
        }
    }

    val netBalance = totalIncome - totalExpense - totalSavings
    val effectiveExpense = (totalExpense - fromSavingsExpense).coerceAtLeast(0.0)
    val savingsRate = if (totalIncome > 0.0) {
        ((totalIncome - effectiveExpense) / totalIncome) * 100.0
    } else {
        0.0
    }

    val now = Calendar.getInstance()
    val nowYear = now.get(Calendar.YEAR)
    val nowMonth = now.get(Calendar.MONTH) + 1
    val daysCount = when (mode) {
        ReportMode.MONTH -> {
            if (year == nowYear && month == nowMonth) {
                now.get(Calendar.DAY_OF_MONTH).coerceAtLeast(1)
            } else {
                val cal = Calendar.getInstance().apply {
                    set(Calendar.YEAR, year)
                    set(Calendar.MONTH, month - 1)
                    set(Calendar.DAY_OF_MONTH, 1)
                }
                cal.getActualMaximum(Calendar.DAY_OF_MONTH).coerceAtLeast(1)
            }
        }
        ReportMode.YEAR -> {
            if (year == nowYear) {
                now.get(Calendar.DAY_OF_YEAR).coerceAtLeast(1)
            } else {
                val cal = Calendar.getInstance().apply {
                    set(Calendar.YEAR, year)
                    set(Calendar.DAY_OF_YEAR, 1)
                }
                cal.getActualMaximum(Calendar.DAY_OF_YEAR).coerceAtLeast(365)
            }
        }
    }

    val dailyAverageExpense = totalExpense / daysCount.toDouble()
    val expenseChangePct = if (prevExpense > 0.0) ((totalExpense - prevExpense) / prevExpense) * 100.0 else null
    val incomeChangePct = if (prevIncome > 0.0) ((totalIncome - prevIncome) / prevIncome) * 100.0 else null

    val topCategories = catAmountMap.entries
        .sortedByDescending { it.value }
        .take(5)
        .map { (cat, amt) ->
            val pct = if (totalExpense > 0.0) (amt / totalExpense) * 100.0 else 0.0
            CategorySpendItem(
                category = cat,
                amount = amt,
                percentage = pct,
                txCount = catCountMap[cat] ?: 0
            )
        }

    return FinancialReportData(
        periodLabel = currentPrefix,
        totalIncome = totalIncome,
        totalExpense = totalExpense,
        totalSavings = totalSavings,
        netBalance = netBalance,
        savingsRate = savingsRate,
        dailyAverageExpense = dailyAverageExpense,
        transactionCount = currentTxs.size,
        prevExpense = prevExpense,
        prevIncome = prevIncome,
        expenseChangePct = expenseChangePct,
        incomeChangePct = incomeChangePct,
        topCategories = topCategories
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinancialReportScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val now = remember { Calendar.getInstance() }
    var mode by remember { mutableStateOf(ReportMode.MONTH) }
    var selectedYear by remember { mutableStateOf(now.get(Calendar.YEAR)) }
    var selectedMonth by remember { mutableStateOf(now.get(Calendar.MONTH) + 1) }

    var allTransactions by remember { mutableStateOf<List<LocalTransaction>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var activePrintWebView by remember { mutableStateOf<WebView?>(null) }
    var isScreenDisposed by remember { mutableStateOf(false) }
    var periodSlideDir by remember { mutableIntStateOf(1) }

    DisposableEffect(Unit) {
        onDispose {
            isScreenDisposed = true
            activePrintWebView?.stopLoading()
            activePrintWebView?.destroy()
            activePrintWebView = null
        }
    }

    BackHandler { onBack() }

    LaunchedEffect(Unit) {
        isLoading = true
        allTransactions = withContext(Dispatchers.IO) {
            try {
                AppDatabase.getInstance(context).localTransactionDao().getAll()
            } catch (e: Exception) {
                Log.w(REPORT_TAG, "Failed to load transactions for financial report: ${e.message}", e)
                emptyList()
            }
        }
        isLoading = false
    }

    val report = remember(allTransactions, mode, selectedYear, selectedMonth) {
        computeFinancialReport(allTransactions, mode, selectedYear, selectedMonth)
    }

    fun stepPeriod(delta: Int) {
        periodSlideDir = if (delta >= 0) 1 else -1
        if (mode == ReportMode.MONTH) {
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, selectedYear)
                set(Calendar.MONTH, selectedMonth - 1)
                set(Calendar.DAY_OF_MONTH, 1)
                add(Calendar.MONTH, delta)
            }
            selectedYear = cal.get(Calendar.YEAR)
            selectedMonth = cal.get(Calendar.MONTH) + 1
        } else {
            selectedYear += delta
        }
    }

    fun printReportPdf() {
        try {
            val hostActivity = context.findReportActivity()
            if (isScreenDisposed || hostActivity == null || hostActivity.isFinishing || hostActivity.isDestroyed) {
                return
            }
            val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            if (printManager == null) {
                AppToastManager.show(context.getString(R.string.report_print_unavailable))
                return
            }
            // Clean up any previous print WebView before creating a new one
            activePrintWebView?.stopLoading()
            activePrintWebView?.destroy()
            activePrintWebView = null

            val html = buildReportHtml(context, report, mode)
            val jobName = "Ledger_Report_${report.periodLabel}"
            val webView = WebView(context)
            activePrintWebView = webView
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    val currentActivity = context.findReportActivity()
                    if (isScreenDisposed || currentActivity == null || currentActivity.isFinishing || currentActivity.isDestroyed) {
                        view?.stopLoading()
                        view?.destroy()
                        if (activePrintWebView === view) activePrintWebView = null
                        return
                    }
                    try {
                        val adapter = view?.createPrintDocumentAdapter(jobName) ?: return
                        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
                    } catch (e: Exception) {
                        Log.w(REPORT_TAG, "PrintManager failed: ${e.message}", e)
                        view?.stopLoading()
                        view?.destroy()
                        if (activePrintWebView === view) activePrintWebView = null
                        AppToastManager.show(context.getString(R.string.report_print_failed))
                    }
                }
            }
            webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        } catch (e: Exception) {
            Log.w(REPORT_TAG, "Failed to initialize PDF print: ${e.message}", e)
            activePrintWebView?.stopLoading()
            activePrintWebView?.destroy()
            activePrintWebView = null
            AppToastManager.show(context.getString(R.string.report_print_failed))
        }
    }

    fun shareTextSummary() {
        try {
            val summaryText = buildReportTextSummary(context, report, mode)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.report_share_subject_fmt, report.periodLabel))
                putExtra(Intent.EXTRA_TEXT, summaryText)
            }
            context.startActivity(Intent.createChooser(sendIntent, context.getString(R.string.report_share_btn)))
        } catch (e: Exception) {
            Log.w(REPORT_TAG, "Failed to share financial report text: ${e.message}", e)
            AppToastManager.show(context.getString(R.string.common_failed))
        }
    }

    val ledgerColors = LocalLedgerColors.current

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.report_title),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.common_back),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp)
            ) {
                // 1. Segmented Mode Switcher + Period Navigator
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val modeTabs = listOf(
                                ReportMode.MONTH to stringResource(R.string.report_mode_month),
                                ReportMode.YEAR to stringResource(R.string.report_mode_year)
                            )
                            val selectedModeIdx = if (mode == ReportMode.MONTH) 0 else 1
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                            ) {
                                BoxWithConstraints(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(3.dp)
                                ) {
                                    val tabWidth = maxWidth / modeTabs.size
                                    val indicatorOffset by animateDpAsState(
                                        targetValue = tabWidth * selectedModeIdx,
                                        animationSpec = LedgerMotion.PillSpring,
                                        label = "reportModeIndicatorOffset"
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        shadowElevation = 1.dp,
                                        modifier = Modifier
                                            .width(tabWidth)
                                            .fillMaxHeight()
                                            .offset(x = indicatorOffset)
                                    ) {}
                                    Row(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        modeTabs.forEach { (tabMode, label) ->
                                            val isSelected = mode == tabMode
                                            val labelColor by animateColorAsState(
                                                targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                animationSpec = tween(180),
                                                label = "reportModeLabelColor"
                                            )
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        if (mode != tabMode) {
                                                            periodSlideDir = if (tabMode == ReportMode.YEAR) 1 else -1
                                                            mode = tabMode
                                                        }
                                                    }
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 13.sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = labelColor,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { stepPeriod(-1) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronLeft,
                                        contentDescription = stringResource(R.string.report_prev_period),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                AnimatedContent(
                                    targetState = report.periodLabel to report.transactionCount,
                                    transitionSpec = {
                                        LedgerMotion.periodLabelTransition(periodSlideDir)
                                    },
                                    label = "reportPeriodSlide"
                                ) { (targetLabel, targetTxCount) ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = targetLabel,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = stringResource(R.string.report_tx_count_fmt, targetTxCount),
                                            fontSize = 11.5.sp,
                                            color = ledgerColors.textMuted
                                        )
                                    }
                                }
                                IconButton(onClick = { stepPeriod(1) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = stringResource(R.string.report_next_period),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Hero Net Balance & KPI Card
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = ledgerColors.brandSolid)
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(
                                text = stringResource(R.string.report_net_balance_label),
                                fontSize = 12.5.sp,
                                color = Color.White.copy(alpha = 0.82f)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            AnimatedAmountText(
                                amount = report.netBalance,
                                currency = "RM",
                                fontSize = 28.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HeroMetricColumn(
                                    label = stringResource(R.string.report_income_label),
                                    amount = report.totalIncome,
                                    modifier = Modifier.weight(1f)
                                )
                                HeroMetricColumn(
                                    label = stringResource(R.string.report_expense_label),
                                    amount = report.totalExpense,
                                    modifier = Modifier.weight(1f)
                                )
                                HeroMetricColumn(
                                    label = stringResource(R.string.report_savings_label),
                                    amount = report.totalSavings,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // 3. Key Insights (Savings Rate, Daily Avg, MoM / YoY Comparison)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ReportMetricTile(
                            title = stringResource(R.string.report_savings_rate_label),
                            value = String.format(Locale.US, "%.1f%%", report.savingsRate),
                            accent = if (report.savingsRate >= 20.0) ledgerColors.income
                            else if (report.savingsRate >= 0.0) MaterialTheme.colorScheme.primary
                            else ledgerColors.expense,
                            modifier = Modifier.weight(1f)
                        )
                        ReportMetricTile(
                            title = stringResource(R.string.report_daily_avg_label),
                            value = "RM ${String.format(Locale.US, "%,.2f", report.dailyAverageExpense)}",
                            accent = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                item {
                    val compareTitle = stringResource(
                        if (mode == ReportMode.MONTH) R.string.report_mom_compare_title
                        else R.string.report_yoy_compare_title
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = compareTitle,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            ComparisonRow(
                                label = stringResource(R.string.report_expense_label),
                                changePct = report.expenseChangePct,
                                prevAmount = report.prevExpense,
                                positiveIsGood = false
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            ComparisonRow(
                                label = stringResource(R.string.report_income_label),
                                changePct = report.incomeChangePct,
                                prevAmount = report.prevIncome,
                                positiveIsGood = true
                            )
                        }
                    }
                }

                // 4. Top 5 Expense Categories
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.report_top_categories_title),
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            if (report.topCategories.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.report_no_expense_data),
                                    fontSize = 13.sp,
                                    color = ledgerColors.textMuted,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    textAlign = TextAlign.Center
                                )
                            } else {
                                report.topCategories.forEachIndexed { idx, item ->
                                    val localizedCat = CategoryUiHelper.getLocalizedCategoryName(context, item.category)
                                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
                                                        .size(22.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (idx == 0) MaterialTheme.colorScheme.primaryContainer
                                                            else MaterialTheme.colorScheme.surfaceVariant
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = "${idx + 1}",
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (idx == 0) MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = localizedCat,
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "RM ${String.format(Locale.US, "%,.2f", item.amount)} (${String.format(Locale.US, "%.1f%%", item.percentage)})",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                        val animatedCatProgress = rememberAnimatedProgress(
                                            target = (item.percentage / 100.0).toFloat(),
                                            label = "reportCatProgress_$idx"
                                        )
                                        LinearProgressIndicator(
                                            progress = { animatedCatProgress },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(7.dp)
                                                .clip(RoundedCornerShape(4.dp)),
                                            color = if (idx == 0) MaterialTheme.colorScheme.primary else ledgerColors.savings,
                                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. Action Buttons: Print / Save PDF + Share Text Summary
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { printReportPdf() },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ledgerColors.brandSolid,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Print,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.report_print_pdf_btn),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = { shareTextSummary() },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.report_share_btn),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMetricColumn(
    label: String,
    amount: Double,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.78f),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        AnimatedAmountText(
            amount = amount,
            currency = "RM",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
    }
}

@Composable
private fun ReportMetricTile(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                fontSize = 12.sp,
                color = ledgerColors.textMuted
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = accent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ComparisonRow(
    label: String,
    changePct: Double?,
    prevAmount: Double,
    positiveIsGood: Boolean
) {
    val ledgerColors = LocalLedgerColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = label,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(
                    R.string.report_prev_period_amt_fmt,
                    String.format(Locale.US, "%,.2f", prevAmount)
                ),
                fontSize = 11.5.sp,
                color = ledgerColors.textMuted
            )
        }
        if (changePct == null) {
            Text(
                text = "--",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = ledgerColors.textSubtle
            )
        } else {
            val isUp = changePct >= 0.0
            val color = when {
                abs(changePct) < 0.05 -> ledgerColors.textMuted
                (isUp && positiveIsGood) || (!isUp && !positiveIsGood) -> ledgerColors.income
                else -> ledgerColors.expense
            }
            val sign = if (isUp) "+" else ""
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = color.copy(alpha = if (ledgerColors.isDark) 0.18f else 0.1f)
            ) {
                Text(
                    text = "$sign${String.format(Locale.US, "%.1f%%", changePct)}",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = color,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

private fun buildReportTextSummary(
    context: Context,
    report: FinancialReportData,
    mode: ReportMode
): String {
    val sb = StringBuilder()
    val modeLabel = context.getString(
        if (mode == ReportMode.MONTH) R.string.report_mode_month else R.string.report_mode_year
    )
    sb.appendLine("${context.getString(R.string.report_title)} ($modeLabel · ${report.periodLabel})")
    sb.appendLine("------------------------------")
    sb.appendLine("${context.getString(R.string.report_income_label)}: RM ${String.format(Locale.US, "%,.2f", report.totalIncome)}")
    sb.appendLine("${context.getString(R.string.report_expense_label)}: RM ${String.format(Locale.US, "%,.2f", report.totalExpense)}")
    sb.appendLine("${context.getString(R.string.report_savings_label)}: RM ${String.format(Locale.US, "%,.2f", report.totalSavings)}")
    sb.appendLine("${context.getString(R.string.report_net_balance_label)}: RM ${String.format(Locale.US, "%,.2f", report.netBalance)}")
    sb.appendLine("${context.getString(R.string.report_savings_rate_label)}: ${String.format(Locale.US, "%.1f%%", report.savingsRate)}")
    sb.appendLine("${context.getString(R.string.report_daily_avg_label)}: RM ${String.format(Locale.US, "%,.2f", report.dailyAverageExpense)}")
    if (report.topCategories.isNotEmpty()) {
        sb.appendLine()
        sb.appendLine(context.getString(R.string.report_top_categories_title))
        report.topCategories.forEachIndexed { idx, cat ->
            val localized = CategoryUiHelper.getLocalizedCategoryName(context, cat.category)
            sb.appendLine("${idx + 1}. $localized: RM ${String.format(Locale.US, "%,.2f", cat.amount)} (${String.format(Locale.US, "%.1f%%", cat.percentage)})")
        }
    }
    return sb.toString().trimEnd()
}

private fun buildReportHtml(
    context: Context,
    report: FinancialReportData,
    mode: ReportMode
): String {
    val title = TextUtils.htmlEncode(context.getString(R.string.report_title))
    val period = TextUtils.htmlEncode(report.periodLabel)
    val modeLabel = TextUtils.htmlEncode(
        context.getString(if (mode == ReportMode.MONTH) R.string.report_mode_month else R.string.report_mode_year)
    )
    val catRows = if (report.topCategories.isEmpty()) {
        "<tr><td colspan=\"3\" style=\"text-align:center;color:#64748b;\">${TextUtils.htmlEncode(context.getString(R.string.report_no_expense_data))}</td></tr>"
    } else {
        report.topCategories.mapIndexed { idx, item ->
            val name = TextUtils.htmlEncode(CategoryUiHelper.getLocalizedCategoryName(context, item.category))
            val amt = String.format(Locale.US, "RM %,.2f", item.amount)
            val pct = String.format(Locale.US, "%.1f%%", item.percentage)
            "<tr><td>${idx + 1}. $name</td><td style=\"text-align:right;\">$amt</td><td style=\"text-align:right;\">$pct</td></tr>"
        }.joinToString("")
    }

    return """
        <!DOCTYPE html>
        <html>
        <head>
          <meta charset="utf-8" />
          <style>
            body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; color: #1e293b; padding: 24px; }
            .header { border-bottom: 2px solid #0f766e; padding-bottom: 12px; margin-bottom: 20px; }
            .header h1 { margin: 0; font-size: 22px; color: #0f766e; }
            .header p { margin: 4px 0 0; font-size: 13px; color: #64748b; }
            .grid { display: flex; flex-wrap: wrap; gap: 12px; margin-bottom: 20px; }
            .card { flex: 1 1 42%; border: 1px solid #e2e8f0; border-radius: 10px; padding: 12px 14px; background: #f8fafc; }
            .card .label { font-size: 12px; color: #64748b; }
            .card .val { font-size: 18px; font-weight: 700; margin-top: 4px; color: #0f172a; }
            h2 { font-size: 15px; margin: 18px 0 10px; color: #0f172a; }
            table { width: 100%; border-collapse: collapse; }
            th, td { padding: 8px 10px; border-bottom: 1px solid #e2e8f0; font-size: 13px; }
            th { text-align: left; color: #64748b; background: #f8fafc; }
          </style>
        </head>
        <body>
          <div class="header">
            <h1>$title</h1>
            <p>$modeLabel · $period (${report.transactionCount})</p>
          </div>
          <div class="grid">
            <div class="card">
              <div class="label">${TextUtils.htmlEncode(context.getString(R.string.report_income_label))}</div>
              <div class="val">RM ${String.format(Locale.US, "%,.2f", report.totalIncome)}</div>
            </div>
            <div class="card">
              <div class="label">${TextUtils.htmlEncode(context.getString(R.string.report_expense_label))}</div>
              <div class="val">RM ${String.format(Locale.US, "%,.2f", report.totalExpense)}</div>
            </div>
            <div class="card">
              <div class="label">${TextUtils.htmlEncode(context.getString(R.string.report_savings_label))}</div>
              <div class="val">RM ${String.format(Locale.US, "%,.2f", report.totalSavings)}</div>
            </div>
            <div class="card">
              <div class="label">${TextUtils.htmlEncode(context.getString(R.string.report_net_balance_label))}</div>
              <div class="val">RM ${String.format(Locale.US, "%,.2f", report.netBalance)}</div>
            </div>
            <div class="card">
              <div class="label">${TextUtils.htmlEncode(context.getString(R.string.report_savings_rate_label))}</div>
              <div class="val">${String.format(Locale.US, "%.1f%%", report.savingsRate)}</div>
            </div>
            <div class="card">
              <div class="label">${TextUtils.htmlEncode(context.getString(R.string.report_daily_avg_label))}</div>
              <div class="val">RM ${String.format(Locale.US, "%,.2f", report.dailyAverageExpense)}</div>
            </div>
          </div>
          <h2>${TextUtils.htmlEncode(context.getString(R.string.report_top_categories_title))}</h2>
          <table>
            <thead>
              <tr>
                <th>${TextUtils.htmlEncode(context.getString(R.string.records_batch_change_category))}</th>
                <th style="text-align:right;">RM</th>
                <th style="text-align:right;">%</th>
              </tr>
            </thead>
            <tbody>
              $catRows
            </tbody>
          </table>
        </body>
        </html>
    """.trimIndent()
}
