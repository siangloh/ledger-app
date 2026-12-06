package com.siangloh.ledger.data

import com.siangloh.ledger.core.format.daysInMonth
import com.siangloh.ledger.core.format.formatMoney
import com.siangloh.ledger.core.format.shiftMonth
import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.ui.i18n.SharedStrings
import kotlin.math.abs
import kotlin.math.round

data class CategoryBreakdownItem(
    val category: String,
    val amount: Double,
    val ratio: Double
)

data class FinancialReportData(
    val periodLabel: String,
    val mode: String,
    val income: Double,
    val expense: Double,
    val savings: Double,
    val fromSavingsExpense: Double,
    val netBalance: Double,
    val savingsRate: Double,
    val txCount: Int,
    val dailyAvgExpense: Double,
    val prevExpense: Double,
    val expenseDeltaPct: Double?,
    val topCategories: List<CategoryBreakdownItem>,
    val personaKey: String
)

object FinancialReportBuilder {

    fun build(
        transactions: List<LocalTransaction>,
        yearMonth: String,
        mode: String = "month"
    ): FinancialReportData {
        val normalizedMode = if (mode.trim().lowercase() == "year") "year" else "month"
        val cleanYearMonth = yearMonth.trim().ifBlank { "2026-01" }
        val targetYear = cleanYearMonth.substringBefore('-').ifBlank { "2026" }
        val periodLabel = if (normalizedMode == "year") targetYear else cleanYearMonth

        val currentTxs = if (normalizedMode == "year") {
            transactions.filter { it.date.startsWith(targetYear) }
        } else {
            transactions.filter { it.date.startsWith(cleanYearMonth) }
        }

        val prevPrefix = if (normalizedMode == "year") {
            val yearInt = targetYear.toIntOrNull() ?: 2026
            (yearInt - 1).coerceAtLeast(1).toString().padStart(4, '0')
        } else {
            shiftMonth(cleanYearMonth, -1)
        }
        val prevTxs = transactions.filter { it.date.startsWith(prevPrefix) }

        var totalIncome = 0.0
        var totalExpense = 0.0
        var totalSavings = 0.0
        var fromSavingsExpense = 0.0
        val categoryTotals = LinkedHashMap<String, Double>()

        for (tx in currentTxs) {
            val amt = if (tx.amount.isFinite()) tx.amount else 0.0
            when (tx.type) {
                "income" -> totalIncome += amt
                "expense" -> {
                    totalExpense += amt
                    if (SharedLedgerEngine.isFromSavings(tx.tags)) {
                        fromSavingsExpense += amt
                        totalSavings -= amt
                    }
                    val cat = SharedLedgerEngine.cleanCategoryName(tx.category)
                    categoryTotals[cat] = (categoryTotals[cat] ?: 0.0) + amt
                }
                "savings" -> totalSavings += amt
                "transfer" -> Unit
            }
        }

        var prevExpenseRaw = 0.0
        for (tx in prevTxs) {
            if (tx.type == "expense" && tx.amount.isFinite()) {
                prevExpenseRaw += tx.amount
            }
        }

        val roundedIncome = roundCents(totalIncome)
        val roundedExpense = roundCents(totalExpense)
        val roundedSavings = roundCents(totalSavings)
        val roundedFromSavings = roundCents(fromSavingsExpense)
        val netBalance = roundCents(roundedIncome - roundedExpense - roundedSavings)
        val roundedPrevExpense = roundCents(prevExpenseRaw)

        val savingsRate = if (roundedIncome > 0.0) {
            roundCents(((roundedIncome - roundedExpense) / roundedIncome) * 100.0)
        } else {
            0.0
        }

        val periodDays = if (normalizedMode == "year") {
            val y = targetYear.toIntOrNull() ?: 2026
            if (isLeapYear(y)) 366 else 365
        } else {
            daysInMonth(cleanYearMonth).coerceAtLeast(1)
        }
        val dailyAvgExpense = roundCents(roundedExpense / periodDays)

        val expenseDeltaPct = if (roundedPrevExpense > 0.0) {
            roundCents(((roundedExpense - roundedPrevExpense) / roundedPrevExpense) * 100.0)
        } else {
            null
        }

        val topCategories = categoryTotals.entries
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .take(5)
            .map { (cat, rawAmt) ->
                val amt = roundCents(rawAmt)
                val ratio = if (roundedExpense > 0.0) amt / roundedExpense else 0.0
                CategoryBreakdownItem(category = cat, amount = amt, ratio = ratio)
            }

        val personaKey = resolvePersonaKey(
            txCount = currentTxs.size,
            income = roundedIncome,
            savingsRate = savingsRate
        )

        return FinancialReportData(
            periodLabel = periodLabel,
            mode = normalizedMode,
            income = roundedIncome,
            expense = roundedExpense,
            savings = roundedSavings,
            fromSavingsExpense = roundedFromSavings,
            netBalance = netBalance,
            savingsRate = savingsRate,
            txCount = currentTxs.size,
            dailyAvgExpense = dailyAvgExpense,
            prevExpense = roundedPrevExpense,
            expenseDeltaPct = expenseDeltaPct,
            topCategories = topCategories,
            personaKey = personaKey
        )
    }

    fun personaLabel(personaKey: String, lang: String): String = when (lang) {
        "en" -> when (personaKey) {
            "fresh_start" -> "Fresh Start"
            "master_saver" -> "Master Saver"
            "wealth_builder" -> "Wealth Builder"
            "balanced" -> "Balanced Planner"
            "break_even" -> "Break-Even"
            else -> "Active Explorer"
        }
        "ms" -> when (personaKey) {
            "fresh_start" -> "Permulaan Baharu"
            "master_saver" -> "Pakar Simpanan"
            "wealth_builder" -> "Pembina Kekayaan"
            "balanced" -> "Perancang Seimbang"
            "break_even" -> "Pulang Modal"
            else -> "Peneroka Aktif"
        }
        else -> when (personaKey) {
            "fresh_start" -> "崭新起点"
            "master_saver" -> "储蓄大师"
            "wealth_builder" -> "财富筑梦者"
            "balanced" -> "稳健平衡派"
            "break_even" -> "收支平衡型"
            else -> "生活探索家"
        }
    }

    fun formatShareableText(report: FinancialReportData, lang: String): String {
        val isYear = report.mode == "year"
        val title = when (lang) {
            "en" -> if (isYear) "Annual Financial Report (${report.periodLabel})" else "Monthly Financial Report (${report.periodLabel})"
            "ms" -> if (isYear) "Laporan Kewangan Tahunan (${report.periodLabel})" else "Laporan Kewangan Bulanan (${report.periodLabel})"
            else -> if (isYear) "${report.periodLabel} 年度财务报告" else "${report.periodLabel} 月度财务报告"
        }
        val persona = personaLabel(report.personaKey, lang)
        val deltaText = formatDeltaLabel(report.expenseDeltaPct, isYear, lang)

        return buildString {
            appendLine(title)
            appendLine("===============================")
            when (lang) {
                "en" -> {
                    appendLine("Financial Profile: $persona")
                    appendLine("Net Balance: RM ${formatMoney(report.netBalance)}")
                    appendLine("Total Income: RM ${formatMoney(report.income)}")
                    appendLine("Total Expense: RM ${formatMoney(report.expense)}")
                    appendLine("Net Savings: RM ${formatMoney(report.savings)}")
                    if (report.fromSavingsExpense > 0.0) {
                        appendLine("Spent from Savings: RM ${formatMoney(report.fromSavingsExpense)}")
                    }
                    appendLine("Savings Rate: ${formatMoney(report.savingsRate, decimals = 1, grouping = false)}%")
                    appendLine("Daily Avg Expense: RM ${formatMoney(report.dailyAvgExpense)}")
                    appendLine("Transactions: ${report.txCount}")
                    if (deltaText != null) {
                        appendLine("Spending Comparison: $deltaText")
                    }
                    if (report.topCategories.isNotEmpty()) {
                        appendLine()
                        appendLine("Top Expense Categories:")
                        report.topCategories.forEachIndexed { idx, item ->
                            val catName = SharedStrings.localizeCategory(item.category, lang)
                            val pct = formatMoney(item.ratio * 100.0, decimals = 1, grouping = false)
                            appendLine("${idx + 1}. $catName — RM ${formatMoney(item.amount)} ($pct%)")
                        }
                    }
                }
                "ms" -> {
                    appendLine("Profil Kewangan: $persona")
                    appendLine("Baki Bersih: RM ${formatMoney(report.netBalance)}")
                    appendLine("Jumlah Pendapatan: RM ${formatMoney(report.income)}")
                    appendLine("Jumlah Perbelanjaan: RM ${formatMoney(report.expense)}")
                    appendLine("Simpanan Bersih: RM ${formatMoney(report.savings)}")
                    if (report.fromSavingsExpense > 0.0) {
                        appendLine("Belanja daripada Simpanan: RM ${formatMoney(report.fromSavingsExpense)}")
                    }
                    appendLine("Kadar Simpanan: ${formatMoney(report.savingsRate, decimals = 1, grouping = false)}%")
                    appendLine("Purata Belanja Harian: RM ${formatMoney(report.dailyAvgExpense)}")
                    appendLine("Bilangan Transaksi: ${report.txCount}")
                    if (deltaText != null) {
                        appendLine("Perbandingan Belanja: $deltaText")
                    }
                    if (report.topCategories.isNotEmpty()) {
                        appendLine()
                        appendLine("Kategori Perbelanjaan Utama:")
                        report.topCategories.forEachIndexed { idx, item ->
                            val catName = SharedStrings.localizeCategory(item.category, lang)
                            val pct = formatMoney(item.ratio * 100.0, decimals = 1, grouping = false)
                            appendLine("${idx + 1}. $catName — RM ${formatMoney(item.amount)} ($pct%)")
                        }
                    }
                }
                else -> {
                    appendLine("财务画像：$persona")
                    appendLine("净结余：RM ${formatMoney(report.netBalance)}")
                    appendLine("总收入：RM ${formatMoney(report.income)}")
                    appendLine("总支出：RM ${formatMoney(report.expense)}")
                    appendLine("净储蓄：RM ${formatMoney(report.savings)}")
                    if (report.fromSavingsExpense > 0.0) {
                        appendLine("动用储蓄支出：RM ${formatMoney(report.fromSavingsExpense)}")
                    }
                    appendLine("储蓄率：${formatMoney(report.savingsRate, decimals = 1, grouping = false)}%")
                    appendLine("日均支出：RM ${formatMoney(report.dailyAvgExpense)}")
                    appendLine("账单笔数：${report.txCount} 笔")
                    if (deltaText != null) {
                        appendLine("支出对比：$deltaText")
                    }
                    if (report.topCategories.isNotEmpty()) {
                        appendLine()
                        appendLine("支出前五分类：")
                        report.topCategories.forEachIndexed { idx, item ->
                            val catName = SharedStrings.localizeCategory(item.category, lang)
                            val pct = formatMoney(item.ratio * 100.0, decimals = 1, grouping = false)
                            appendLine("${idx + 1}. $catName — RM ${formatMoney(item.amount)} ($pct%)")
                        }
                    }
                }
            }
        }.trimEnd()
    }

    fun formatPrintableHtml(report: FinancialReportData, lang: String): String {
        val isYear = report.mode == "year"
        val title = when (lang) {
            "en" -> if (isYear) "Annual Financial Report" else "Monthly Financial Report"
            "ms" -> if (isYear) "Laporan Kewangan Tahunan" else "Laporan Kewangan Bulanan"
            else -> if (isYear) "年度财务报告" else "月度财务报告"
        }
        val netLabel = when (lang) {
            "en" -> "Net Balance"
            "ms" -> "Baki Bersih"
            else -> "净结余"
        }
        val incomeLabel = when (lang) {
            "en" -> "Income"
            "ms" -> "Pendapatan"
            else -> "总收入"
        }
        val expenseLabel = when (lang) {
            "en" -> "Expense"
            "ms" -> "Perbelanjaan"
            else -> "总支出"
        }
        val savingsLabel = when (lang) {
            "en" -> "Net Savings"
            "ms" -> "Simpanan Bersih"
            else -> "净储蓄"
        }
        val rateLabel = when (lang) {
            "en" -> "Savings Rate"
            "ms" -> "Kadar Simpanan"
            else -> "储蓄率"
        }
        val dailyLabel = when (lang) {
            "en" -> "Daily Avg Expense"
            "ms" -> "Purata Harian"
            else -> "日均支出"
        }
        val txCountLabel = when (lang) {
            "en" -> "Transactions"
            "ms" -> "Transaksi"
            else -> "账单笔数"
        }
        val topCatHeader = when (lang) {
            "en" -> "Top Expense Categories"
            "ms" -> "Kategori Perbelanjaan Utama"
            else -> "支出结构 Top 5"
        }
        val noCatLabel = when (lang) {
            "en" -> "No expenses recorded in this period."
            "ms" -> "Tiada perbelanjaan direkodkan dalam tempoh ini."
            else -> "本周期暂无支出记录。"
        }
        val persona = personaLabel(report.personaKey, lang)
        val deltaText = formatDeltaLabel(report.expenseDeltaPct, isYear, lang)
        val htmlLang = when (lang) {
            "en" -> "en"
            "ms" -> "ms"
            else -> "zh-Hans"
        }

        val categoryRowsHtml = if (report.topCategories.isEmpty()) {
            "<p class=\"empty\">${escapeHtml(noCatLabel)}</p>"
        } else {
            buildString {
                for (item in report.topCategories) {
                    val catName = SharedStrings.localizeCategory(item.category, lang)
                    val pctNum = (item.ratio * 100.0).coerceIn(0.0, 100.0)
                    val pctStr = formatMoney(pctNum, decimals = 1, grouping = false)
                    append(
                        """
                        <div class="cat-row">
                          <div class="cat-head">
                            <span class="cat-name">${escapeHtml(catName)}</span>
                            <span class="cat-val">RM ${formatMoney(item.amount)} (${pctStr}%)</span>
                          </div>
                          <div class="bar-track"><div class="bar-fill" style="width:${pctStr}%"></div></div>
                        </div>
                        """.trimIndent()
                    )
                    append('\n')
                }
            }
        }

        val deltaBadgeHtml = if (deltaText != null) {
            val cls = if ((report.expenseDeltaPct ?: 0.0) > 0.0) "badge warn" else "badge good"
            "<span class=\"$cls\">${escapeHtml(deltaText)}</span>"
        } else {
            ""
        }

        return """
            <!DOCTYPE html>
            <html lang="$htmlLang">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>${escapeHtml("$title - ${report.periodLabel}")}</title>
              <style>
                * { box-sizing: border-box; }
                body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "PingFang SC", "Helvetica Neue", sans-serif; margin: 0; padding: 24px; background: #f8fafc; color: #0f172a; }
                .sheet { max-width: 720px; margin: 0 auto; background: #ffffff; border: 1px solid #e2e8f0; border-radius: 18px; padding: 28px; }
                .header { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; border-bottom: 1px solid #e2e8f0; padding-bottom: 16px; margin-bottom: 20px; }
                .title { font-size: 22px; font-weight: 800; margin: 0 0 4px; color: #0f172a; }
                .period { font-size: 14px; color: #64748b; margin: 0; }
                .badges { display: flex; flex-wrap: wrap; gap: 8px; justify-content: flex-end; }
                .badge { display: inline-block; padding: 5px 12px; border-radius: 999px; font-size: 12px; font-weight: 700; background: #f0fdfa; color: #0f766e; border: 1px solid #ccfbf1; }
                .badge.good { background: #ecfdf5; color: #059669; border-color: #a7f3d0; }
                .badge.warn { background: #fff1f2; color: #dc2626; border-color: #fecdd3; }
                .hero { background: linear-gradient(135deg, #0f766e, #0d9488); color: #ffffff; border-radius: 14px; padding: 20px; margin-bottom: 18px; }
                .hero-label { font-size: 12px; opacity: 0.85; margin: 0 0 6px; }
                .hero-amount { font-size: 30px; font-weight: 800; margin: 0 0 14px; }
                .grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; }
                .metric { background: rgba(255,255,255,0.14); border-radius: 10px; padding: 10px 12px; }
                .metric-label { font-size: 11px; opacity: 0.85; }
                .metric-val { font-size: 15px; font-weight: 700; margin-top: 4px; }
                .sub-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; margin-bottom: 22px; }
                .sub-card { border: 1px solid #e2e8f0; border-radius: 12px; padding: 12px 14px; background: #f8fafc; }
                .sub-label { font-size: 11px; color: #64748b; }
                .sub-val { font-size: 16px; font-weight: 700; color: #0f172a; margin-top: 4px; }
                .section-title { font-size: 15px; font-weight: 700; margin: 0 0 12px; color: #0f172a; }
                .cat-row { margin-bottom: 12px; }
                .cat-head { display: flex; justify-content: space-between; font-size: 13px; margin-bottom: 5px; }
                .cat-name { font-weight: 600; color: #1e293b; }
                .cat-val { color: #475569; font-weight: 600; }
                .bar-track { height: 8px; background: #f1f5f9; border-radius: 999px; overflow: hidden; }
                .bar-fill { height: 100%; background: #0f766e; border-radius: 999px; }
                .empty { font-size: 13px; color: #64748b; }
                @media print {
                  body { background: #ffffff; padding: 0; }
                  .sheet { border: none; padding: 0; max-width: 100%; }
                  .hero { -webkit-print-color-adjust: exact; print-color-adjust: exact; }
                  .bar-fill { -webkit-print-color-adjust: exact; print-color-adjust: exact; }
                }
              </style>
            </head>
            <body>
              <div class="sheet">
                <div class="header">
                  <div>
                    <h1 class="title">${escapeHtml(title)}</h1>
                    <p class="period">${escapeHtml(report.periodLabel)}</p>
                  </div>
                  <div class="badges">
                    <span class="badge">${escapeHtml(persona)}</span>
                    $deltaBadgeHtml
                  </div>
                </div>
                <div class="hero">
                  <p class="hero-label">${escapeHtml(netLabel)}</p>
                  <p class="hero-amount">RM ${formatMoney(report.netBalance)}</p>
                  <div class="grid">
                    <div class="metric">
                      <div class="metric-label">${escapeHtml(incomeLabel)}</div>
                      <div class="metric-val">RM ${formatMoney(report.income)}</div>
                    </div>
                    <div class="metric">
                      <div class="metric-label">${escapeHtml(expenseLabel)}</div>
                      <div class="metric-val">RM ${formatMoney(report.expense)}</div>
                    </div>
                    <div class="metric">
                      <div class="metric-label">${escapeHtml(savingsLabel)}</div>
                      <div class="metric-val">RM ${formatMoney(report.savings)}</div>
                    </div>
                  </div>
                </div>
                <div class="sub-grid">
                  <div class="sub-card">
                    <div class="sub-label">${escapeHtml(rateLabel)}</div>
                    <div class="sub-val">${formatMoney(report.savingsRate, decimals = 1, grouping = false)}%</div>
                  </div>
                  <div class="sub-card">
                    <div class="sub-label">${escapeHtml(dailyLabel)}</div>
                    <div class="sub-val">RM ${formatMoney(report.dailyAvgExpense)}</div>
                  </div>
                  <div class="sub-card">
                    <div class="sub-label">${escapeHtml(txCountLabel)}</div>
                    <div class="sub-val">${report.txCount}</div>
                  </div>
                </div>
                <h2 class="section-title">${escapeHtml(topCatHeader)}</h2>
                $categoryRowsHtml
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun resolvePersonaKey(txCount: Int, income: Double, savingsRate: Double): String {
        if (txCount <= 0) return "fresh_start"
        if (income <= 0.0) return "explorer"
        return when {
            savingsRate >= 40.0 -> "master_saver"
            savingsRate >= 20.0 -> "wealth_builder"
            savingsRate >= 5.0 -> "balanced"
            savingsRate >= 0.0 -> "break_even"
            else -> "explorer"
        }
    }

    private fun formatDeltaLabel(deltaPct: Double?, isYear: Boolean, lang: String): String? {
        if (deltaPct == null || !deltaPct.isFinite()) return null
        val sign = if (deltaPct > 0.0) "+" else if (deltaPct < 0.0) "-" else ""
        val absStr = formatMoney(abs(deltaPct), decimals = 1, grouping = false)
        return when (lang) {
            "en" -> if (isYear) "YoY $sign$absStr%" else "MoM $sign$absStr%"
            "ms" -> if (isYear) "Tahunan $sign$absStr%" else "Bulanan $sign$absStr%"
            else -> if (isYear) "同比 $sign$absStr%" else "环比 $sign$absStr%"
        }
    }

    private fun isLeapYear(year: Int): Boolean {
        return (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
    }

    private fun escapeHtml(raw: String): String {
        return buildString(raw.length) {
            for (ch in raw) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(ch)
                }
            }
        }
    }

    private fun roundCents(value: Double): Double {
        val rounded = round(value * 100.0) / 100.0
        return if (rounded == 0.0) 0.0 else rounded
    }
}
