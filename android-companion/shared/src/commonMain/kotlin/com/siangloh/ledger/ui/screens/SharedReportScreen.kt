package com.siangloh.ledger.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.core.format.currentMonthString
import com.siangloh.ledger.core.format.formatMoney
import com.siangloh.ledger.core.format.shiftMonth
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.FinancialReportBuilder
import com.siangloh.ledger.data.FinancialReportData
import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.PlatformBackHandler
import com.siangloh.ledger.platform.sharePlatformTextFile
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedSegmentedTabs
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.theme.LocalLedgerExtraColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.math.abs

private data class ReportScreenCopy(
    val pageTitle: String,
    val monthTab: String,
    val yearTab: String,
    val netBalance: String,
    val income: String,
    val expense: String,
    val savings: String,
    val savingsRate: String,
    val dailyAvgExpense: String,
    val txCountLabel: String,
    val fromSavingsNoteFmt: String,
    val momPrefix: String,
    val yoyPrefix: String,
    val topCategoriesTitle: String,
    val noExpenseData: String,
    val exportHtmlBtn: String,
    val shareTextBtn: String,
    val exportReadyToast: String,
    val exportFailedToast: String
)

private fun reportScreenCopyFor(lang: String): ReportScreenCopy = when (lang) {
    "en" -> ReportScreenCopy(
        pageTitle = "Financial Report",
        monthTab = "Monthly",
        yearTab = "Annual",
        netBalance = "Net Balance",
        income = "Income",
        expense = "Expense",
        savings = "Net Savings",
        savingsRate = "Savings Rate",
        dailyAvgExpense = "Daily Avg",
        txCountLabel = "Records",
        fromSavingsNoteFmt = "Includes RM %s spent from savings",
        momPrefix = "MoM",
        yoyPrefix = "YoY",
        topCategoriesTitle = "Top 5 Expense Categories",
        noExpenseData = "No expenses recorded for this period.",
        exportHtmlBtn = "Export Report",
        shareTextBtn = "Share Summary",
        exportReadyToast = "Financial report ready to share",
        exportFailedToast = "Unable to export report right now"
    )
    "ms" -> ReportScreenCopy(
        pageTitle = "Laporan Kewangan",
        monthTab = "Bulanan",
        yearTab = "Tahunan",
        netBalance = "Baki Bersih",
        income = "Pendapatan",
        expense = "Perbelanjaan",
        savings = "Simpanan Bersih",
        savingsRate = "Kadar Simpanan",
        dailyAvgExpense = "Purata Harian",
        txCountLabel = "Transaksi",
        fromSavingsNoteFmt = "Termasuk RM %s dibelanja daripada simpanan",
        momPrefix = "Bulanan",
        yoyPrefix = "Tahunan",
        topCategoriesTitle = "5 Kategori Perbelanjaan Utama",
        noExpenseData = "Tiada perbelanjaan direkodkan untuk tempoh ini.",
        exportHtmlBtn = "Eksport Laporan",
        shareTextBtn = "Kongsi Ringkasan",
        exportReadyToast = "Laporan kewangan sedia dikongsi",
        exportFailedToast = "Gagal mengeksport laporan buat masa ini"
    )
    else -> ReportScreenCopy(
        pageTitle = "财务报告",
        monthTab = "月度报告",
        yearTab = "年度报告",
        netBalance = "净结余",
        income = "总收入",
        expense = "总支出",
        savings = "净储蓄",
        savingsRate = "储蓄率",
        dailyAvgExpense = "日均支出",
        txCountLabel = "账单笔数",
        fromSavingsNoteFmt = "含动用储蓄支出 RM %s",
        momPrefix = "环比",
        yoyPrefix = "同比",
        topCategoriesTitle = "支出结构 Top 5",
        noExpenseData = "本周期暂无支出记录。",
        exportHtmlBtn = "导出报告",
        shareTextBtn = "分享文字摘要",
        exportReadyToast = "财务报告已生成",
        exportFailedToast = "导出报告失败，请稍后重试"
    )
}

@Composable
fun SharedReportScreen(
    dataRevision: Int,
    onBack: () -> Unit
) {
    PlatformBackHandler(enabled = true, onBack = onBack)

    val currentLang by LocaleStateHolder.language.collectAsState()
    val copy = remember(currentLang) { reportScreenCopyFor(currentLang) }

    var modeIndex by remember { mutableIntStateOf(0) }
    val mode = if (modeIndex == 1) "year" else "month"
    var selectedYearMonth by remember { mutableStateOf(currentMonthString()) }
    var allTransactions by remember { mutableStateOf<List<LocalTransaction>>(emptyList()) }

    LaunchedEffect(dataRevision) {
        try {
            allTransactions = withContext(Dispatchers.IO) {
                AppDatabase.getInstance().localTransactionDao().getAll()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("SharedReportScreen load error: ${e.message}")
        }
    }

    val report: FinancialReportData = remember(allTransactions, selectedYearMonth, mode) {
        FinancialReportBuilder.build(
            transactions = allTransactions,
            yearMonth = selectedYearMonth,
            mode = mode
        )
    }

    val personaLabel = remember(report.personaKey, currentLang) {
        FinancialReportBuilder.personaLabel(report.personaKey, currentLang)
    }

    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .testTag("financial_report_screen")
    ) {
        // Top App Bar
        Surface(color = colorScheme.surface, shadowElevation = 0.dp) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("report_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = colorScheme.onSurface
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = copy.pageTitle,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HorizontalDivider(color = colorScheme.outlineVariant)
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Month / Year toggle + Period Switcher
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SharedSegmentedTabs(
                        options = listOf(copy.monthTab, copy.yearTab),
                        selectedIndex = modeIndex,
                        onSelect = { modeIndex = it },
                        itemTestTagPrefix = "report_mode"
                    )

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = colorScheme.surface,
                        border = BorderStroke(1.dp, colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = {
                                    selectedYearMonth = if (mode == "year") {
                                        shiftMonth(selectedYearMonth, -12)
                                    } else {
                                        shiftMonth(selectedYearMonth, -1)
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronLeft,
                                    contentDescription = "Previous period",
                                    tint = colorScheme.onSurfaceVariant
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CalendarMonth,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = report.periodLabel,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.onSurface
                                )
                            }

                            IconButton(
                                onClick = {
                                    selectedYearMonth = if (mode == "year") {
                                        shiftMonth(selectedYearMonth, 12)
                                    } else {
                                        shiftMonth(selectedYearMonth, 1)
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = "Next period",
                                    tint = colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Hero Financial Summary Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = extraColors.heroTealContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = extraColors.onHeroTeal.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = personaLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = extraColors.onHeroTeal,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }

                            val delta = report.expenseDeltaPct
                            if (delta != null) {
                                val sign = if (delta > 0.0) "+" else if (delta < 0.0) "-" else ""
                                val prefix = if (mode == "year") copy.yoyPrefix else copy.momPrefix
                                val badgeBg = if (delta > 0.0) extraColors.expenseContainer else extraColors.incomeContainer
                                val badgeFg = if (delta > 0.0) extraColors.expense else extraColors.income
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = badgeBg
                                ) {
                                    Text(
                                        text = "$prefix $sign${formatMoney(abs(delta), decimals = 1, grouping = false)}%",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = badgeFg,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = copy.netBalance,
                                fontSize = 12.sp,
                                color = extraColors.onHeroTeal.copy(alpha = 0.85f)
                            )
                            Text(
                                text = "RM ${formatMoney(report.netBalance)}",
                                fontSize = 28.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = extraColors.onHeroTeal
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HeroMetricPill(
                                label = copy.income,
                                value = "RM ${formatMoney(report.income)}",
                                modifier = Modifier.weight(1f)
                            )
                            HeroMetricPill(
                                label = copy.expense,
                                value = "RM ${formatMoney(report.expense)}",
                                modifier = Modifier.weight(1f)
                            )
                            HeroMetricPill(
                                label = copy.savings,
                                value = "RM ${formatMoney(report.savings)}",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (report.fromSavingsExpense > 0.0) {
                            Text(
                                text = SharedStrings.format1(
                                    copy.fromSavingsNoteFmt,
                                    formatMoney(report.fromSavingsExpense)
                                ),
                                fontSize = 11.sp,
                                color = extraColors.onHeroTeal.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            // Secondary KPI Row (Savings Rate, Daily Avg, Tx Count)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ReportKpiCard(
                        label = copy.savingsRate,
                        value = "${formatMoney(report.savingsRate, decimals = 1, grouping = false)}%",
                        accent = if (report.savingsRate >= 20.0) extraColors.income else colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    ReportKpiCard(
                        label = copy.dailyAvgExpense,
                        value = "RM ${formatMoney(report.dailyAvgExpense)}",
                        accent = colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    ReportKpiCard(
                        label = copy.txCountLabel,
                        value = report.txCount.toString(),
                        accent = colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Top 5 Expense Categories Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                    border = BorderStroke(1.dp, colorScheme.outline),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = copy.topCategoriesTitle,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface
                        )

                        if (report.topCategories.isEmpty()) {
                            Text(
                                text = copy.noExpenseData,
                                fontSize = 13.sp,
                                color = extraColors.subtleText
                            )
                        } else {
                            report.topCategories.forEach { item ->
                                val localizedName = SharedStrings.localizeCategory(item.category, currentLang)
                                val pctStr = formatMoney(item.ratio * 100.0, decimals = 1, grouping = false)
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = localizedName,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "RM ${formatMoney(item.amount)} ($pctStr%)",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { item.ratio.toFloat().coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(7.dp)
                                            .clip(RoundedCornerShape(999.dp)),
                                        color = colorScheme.primary,
                                        trackColor = extraColors.pillSurface,
                                        strokeCap = StrokeCap.Round
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Export & Share Actions
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            try {
                                val html = FinancialReportBuilder.formatPrintableHtml(report, currentLang)
                                val ok = sharePlatformTextFile(
                                    fileName = "ledger-report-${report.periodLabel}.html",
                                    mimeType = "text/html",
                                    content = html
                                )
                                showPlatformToast(if (ok) copy.exportReadyToast else copy.exportFailedToast)
                            } catch (e: Exception) {
                                println("SharedReportScreen HTML export error: ${e.message}")
                                showPlatformToast(copy.exportFailedToast)
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = extraColors.heroTealContainer,
                            contentColor = extraColors.onHeroTeal
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("report_btn_export_html")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = copy.exportHtmlBtn,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            try {
                                val summaryText = FinancialReportBuilder.formatShareableText(report, currentLang)
                                val ok = sharePlatformTextFile(
                                    fileName = "ledger-summary-${report.periodLabel}.txt",
                                    mimeType = "text/plain",
                                    content = summaryText
                                )
                                showPlatformToast(if (ok) copy.exportReadyToast else copy.exportFailedToast)
                            } catch (e: Exception) {
                                println("SharedReportScreen text share error: ${e.message}")
                                showPlatformToast(copy.exportFailedToast)
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colorScheme.surface,
                            contentColor = colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("report_btn_share_text")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = copy.shareTextBtn,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun HeroMetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val onHero = LocalLedgerExtraColors.current.onHeroTeal
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = onHero.copy(alpha = 0.14f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                fontSize = 11.sp,
                color = onHero.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = onHero,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ReportKpiCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = colorScheme.surface,
        border = BorderStroke(1.dp, colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                fontSize = 11.sp,
                color = extraColors.subtleText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
