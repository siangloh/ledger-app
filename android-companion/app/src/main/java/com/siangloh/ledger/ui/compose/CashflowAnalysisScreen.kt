@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.siangloh.ledger.ui.compose

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.siangloh.ledger.R
import com.siangloh.ledger.util.AppLanguageManager
import com.siangloh.ledger.data.CashflowRepository
import com.siangloh.ledger.data.LocalFinancialAdvisor
import com.siangloh.ledger.data.AccountRecord
import com.siangloh.ledger.data.BudgetOverviewRecord
import com.siangloh.ledger.data.LocalLedgerRepository
import androidx.compose.ui.unit.IntOffset
import com.siangloh.ledger.ui.compose.components.AnimatedAmountText
import com.siangloh.ledger.ui.compose.components.AiFinancialAdvisorCard
import com.siangloh.ledger.ui.compose.components.LedgerMotion
import com.siangloh.ledger.ui.compose.components.rememberAnimatedProgress
import com.siangloh.ledger.ui.compose.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import com.siangloh.ledger.ui.compose.components.AppToastManager

// =========================================================================
// 工具函数
// =========================================================================
private const val TRANSFER_LABEL = "转账"

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
private fun JSONObject.rows(key: String): List<JSONObject> = optJSONArray(key)?.objects() ?: emptyList()
private fun formatMoney(currency: String, value: Double): String =
    currency + " " + DecimalFormat("#,##0.00").format(value)
private fun formatPct(value: Double?): String =
    if (value == null) "—" else DecimalFormat("0.0").format(value) + "%"

private fun reportTime(raw: String, locale: Locale): String = try {
    val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC")
    }
    val time = parser.parse(raw.take(19))
    if (time == null) "—" else java.text.DateFormat.getDateTimeInstance(
        java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, locale
    ).format(time)
} catch (error: java.text.ParseException) {
    android.util.Log.w("Cashflow", "Invalid report timestamp", error)
    "—"
}

private fun shiftMonth(month: String, delta: Int): String {
    val ymFormat = SimpleDateFormat("yyyy-MM", Locale.US)
    val c = Calendar.getInstance().apply {
        time = ymFormat.parse(month)!!
        add(Calendar.MONTH, delta)
    }
    return ymFormat.format(c.time)
}

private fun shiftDays(dateStr: String, deltaDays: Int): String {
    return try {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance().apply { time = sdf.parse(dateStr)!! }
        cal.add(Calendar.DAY_OF_YEAR, deltaDays)
        sdf.format(cal.time)
    } catch (_: Exception) {
        dateStr
    }
}

private fun pctChange(cur: Double, prev: Double?): Double? =
    if (prev == null || prev <= 0.0) null else (cur - prev) / prev * 100.0

/** 当月返回今天是几号，否则 null */
private fun todayDayIfCurrent(month: String): Int? {
    val now = Calendar.getInstance()
    val cur = SimpleDateFormat("yyyy-MM", Locale.US).format(now.time)
    return if (cur == month) now.get(Calendar.DAY_OF_MONTH) else null
}

private fun daysInMonth(month: String): Int = try {
    Calendar.getInstance().apply { time = SimpleDateFormat("yyyy-MM", Locale.US).parse(month)!! }
        .getActualMaximum(Calendar.DAY_OF_MONTH)
} catch (e: Exception) { 30 }

/** 每日支出（不含转账），下标 0 = 1 号 */
private fun dailyExpense(data: JSONObject, month: String): DoubleArray {
    val arr = DoubleArray(daysInMonth(month))
    data.rows("transactions").forEach { tx ->
        if (tx.optString("type") != "expense" || tx.optString("category") == TRANSFER_LABEL) return@forEach
        val date = tx.optString("date")
        if (date.length < 10 || !date.startsWith(month)) return@forEach
        val d = date.substring(8, 10).toIntOrNull() ?: return@forEach
        if (d in 1..arr.size) arr[d - 1] += tx.optDouble("amount", 0.0)
    }
    return arr
}

private fun transferAmount(data: JSONObject): Double =
    data.rows("expense_categories")
        .filter { it.optString("label") == TRANSFER_LABEL }
        .sumOf { it.optDouble("amount", 0.0) }

private fun prevCategoryAmounts(prev: JSONObject?): Map<String, Double> =
    prev?.rows("expense_categories")?.associate { it.optString("label") to it.optDouble("amount", 0.0) } ?: emptyMap()

// =========================================================================
// 色彩与数据结构
// =========================================================================
private val ExpenseColor = PrimaryTeal
private val ReservedColor = Color(0xFFD97706)
private val AvailableColor = Color(0xFF10B981)
private val DangerColor = Color(0xFFDC2626)

private val ChartPalette = listOf(
    PrimaryTeal, Color(0xFFF97316), Color(0xFF6366F1), Color(0xFF0EA5E9),
    Color(0xFFD946EF), Color(0xFFF43F5E), Color(0xFF84CC16), Color(0xFFD97706),
    Color(0xFF10B981), Color(0xFF8B5CF6), Color(0xFF14B8A6), Color(0xFF64748B)
)

data class DonutSliceData(
    val label: String,
    val amount: Double,
    val percent: Double,
    val color: Color,
    val iconEmoji: String = "",
    val transactionIds: List<Int> = emptyList(),
    val key: String = "",
    val incomePercent: Double? = null,
    val iconType: String = "expense"
)

enum class CashflowDashboardTab { OVERVIEW, EXPENSE, CALENDAR, INCOME, SAVINGS, BILLS }

private data class TxSelection(val title: String, val ids: List<Int>)

@Composable
private fun expenseSlices(data: JSONObject, includeTransfer: Boolean): List<DonutSliceData> {
    val context = LocalContext.current
    val unknown = stringResource(R.string.cf_unknown)
    val rows = data.rows("expense_categories")
        .filter { includeTransfer || it.optString("label") != TRANSFER_LABEL }
        .sortedByDescending { it.optDouble("amount", 0.0) }
    val total = rows.sumOf { it.optDouble("amount", 0.0).coerceAtLeast(0.0) }
    return rows.mapIndexed { idx, group ->
        val raw = group.optString("label")
        val blank = raw.isBlank() || raw == "null"
        val amt = group.optDouble("amount", 0.0)
        DonutSliceData(
            label = if (blank) unknown else CategoryUiHelper.getLocalizedCategoryName(context, raw),
            amount = amt,
            percent = if (total > 0) amt / total * 100.0 else 0.0,
            color = ChartPalette[idx % ChartPalette.size],
            iconEmoji = "",
            transactionIds = group.optJSONArray("transaction_ids")
                ?.let { arr -> (0 until arr.length()).map { arr.getInt(it) } } ?: emptyList(),
            key = raw,
            incomePercent = if (group.isNull("income_percent")) null else group.optDouble("income_percent"),
            iconType = "expense"
        )
    }
}

@Composable
private fun expensePlatformSlices(data: JSONObject): List<DonutSliceData> {
    val unknown = stringResource(R.string.cf_unknown)
    val rows = data.rows("expense_platforms").sortedByDescending { it.optDouble("amount", 0.0) }
    val total = rows.sumOf { it.optDouble("amount", 0.0).coerceAtLeast(0.0) }
    return rows.mapIndexed { idx, group ->
        val raw = group.optString("label")
        val amt = group.optDouble("amount", 0.0)
        val pct = if (total > 0) amt / total * 100.0 else 0.0
        DonutSliceData(
            label = if (raw.isBlank() || raw == "null") unknown else raw,
            amount = amt,
            percent = pct,
            color = ChartPalette[idx % ChartPalette.size],
            iconEmoji = "",
            transactionIds = group.optJSONArray("transaction_ids")
                ?.let { arr -> (0 until arr.length()).map { arr.getInt(it) } } ?: emptyList(),
            key = raw,
            incomePercent = if (group.isNull("income_percent")) null else group.optDouble("income_percent"),
            iconType = "platform"
        )
    }
}

@Composable
private fun incomeSlices(data: JSONObject): List<DonutSliceData> {
    val context = LocalContext.current
    val unknown = stringResource(R.string.cf_unknown)
    return data.rows("income_platforms").sortedByDescending { it.optDouble("amount", 0.0) }.mapIndexed { idx, group ->
        val raw = group.optString("label")
        val pct = if (group.has("income_percent")) group.optDouble("income_percent", 0.0) else group.optDouble("total_percent", 0.0)
        DonutSliceData(
            label = if (raw.isBlank() || raw == "null") unknown else CategoryUiHelper.getLocalizedCategoryName(context, raw),
            amount = group.optDouble("amount", 0.0),
            percent = pct,
            color = ChartPalette[idx % ChartPalette.size],
            iconEmoji = "",
            transactionIds = group.optJSONArray("transaction_ids")
                ?.let { arr -> (0 until arr.length()).map { arr.getInt(it) } } ?: emptyList(),
            key = raw,
            iconType = "income"
        )
    }
}

@Composable
private fun savingsSlices(data: JSONObject): List<DonutSliceData> {
    val context = LocalContext.current
    val unknown = stringResource(R.string.cf_regular_savings)
    val rows = data.rows("savings_categories").sortedByDescending { it.optDouble("amount", 0.0) }
    val total = rows.sumOf { it.optDouble("amount", 0.0).coerceAtLeast(0.0) }
    return rows.mapIndexed { idx, group ->
        val raw = group.optString("label")
        val amt = group.optDouble("amount", 0.0)
        DonutSliceData(
            label = if (raw.isBlank() || raw == "null") unknown else CategoryUiHelper.getLocalizedCategoryName(context, raw),
            amount = amt,
            percent = if (total > 0) amt / total * 100.0 else 0.0,
            color = ChartPalette[idx % ChartPalette.size],
            iconEmoji = "",
            transactionIds = group.optJSONArray("transaction_ids")
                ?.let { arr -> (0 until arr.length()).map { arr.getInt(it) } } ?: emptyList(),
            key = raw,
            incomePercent = if (group.isNull("income_percent")) null else group.optDouble("income_percent"),
            iconType = "savings"
        )
    }
}

@Composable
private fun savingsPlatformSlices(data: JSONObject): List<DonutSliceData> {
    val unknown = stringResource(R.string.cf_unspecified_account)
    val rows = data.rows("savings_platforms").sortedByDescending { it.optDouble("amount", 0.0) }
    val total = rows.sumOf { it.optDouble("amount", 0.0).coerceAtLeast(0.0) }
    return rows.mapIndexed { idx, group ->
        val raw = group.optString("label")
        val amt = group.optDouble("amount", 0.0)
        DonutSliceData(
            label = if (raw.isBlank() || raw == "null") unknown else raw,
            amount = amt,
            percent = if (total > 0) amt / total * 100.0 else 0.0,
            color = ChartPalette[idx % ChartPalette.size],
            iconEmoji = "",
            transactionIds = group.optJSONArray("transaction_ids")
                ?.let { arr -> (0 until arr.length()).map { arr.getInt(it) } } ?: emptyList(),
            key = raw,
            incomePercent = if (group.isNull("income_percent")) null else group.optDouble("income_percent"),
            iconType = "platform"
        )
    }
}

private data class PlatformFlowItem(
    val platform: String,
    val inflow: Double,
    val outflow: Double,
    val net: Double,
    val inTxIds: List<Int>,
    val outTxIds: List<Int>
)

@Composable
private fun PlatformCashflowCard(
    data: JSONObject,
    currency: String,
    onItemClick: (TxSelection) -> Unit
) {
    val incRows = data.rows("income_platforms")
    val expRows = data.rows("expense_platforms")
    val allNames = (incRows.map { it.optString("label") } + expRows.map { it.optString("label") })
        .filter { it.isNotBlank() && it != "null" }
        .distinct()

    if (allNames.isEmpty()) return

    val incMap = incRows.associateBy { it.optString("label") }
    val expMap = expRows.associateBy { it.optString("label") }

    val items = allNames.map { name ->
        val incObj = incMap[name]
        val expObj = expMap[name]
        val inflow = incObj?.optDouble("amount", 0.0) ?: 0.0
        val outflow = expObj?.optDouble("amount", 0.0) ?: 0.0
        val inIds = incObj?.optJSONArray("transaction_ids")?.let { arr -> (0 until arr.length()).map { arr.getInt(it) } } ?: emptyList()
        val outIds = expObj?.optJSONArray("transaction_ids")?.let { arr -> (0 until arr.length()).map { arr.getInt(it) } } ?: emptyList()
        PlatformFlowItem(
            platform = name,
            inflow = inflow,
            outflow = outflow,
            net = inflow - outflow,
            inTxIds = inIds,
            outTxIds = outIds
        )
    }.sortedByDescending { it.inflow + it.outflow }

    val ledgerColors = LocalLedgerColors.current

    SectionCard(
        title = stringResource(R.string.cf_platform_summary),
        trailing = stringResource(R.string.cf_platform_count, items.size)
    ) {
        Text(stringResource(R.string.cf_platform_summary_hint), fontSize = 12.sp, color = ledgerColors.textMuted)
        items.forEach { item ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        onItemClick(TxSelection(item.platform, item.inTxIds + item.outTxIds))
                    },
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                            val brandCfg = com.siangloh.ledger.ui.compose.components.SourceBrandBadgeHelper.getAccountBrandConfig(item.platform, null, isDark = ledgerColors.isDark)
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                com.siangloh.ledger.ui.compose.components.BrandIcon(
                                    config = brandCfg,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(item.platform, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val netSign = if (item.net >= 0) "+" else ""
                                Text(
                                    stringResource(R.string.cf_net_flow) + ": " + netSign + formatMoney(currency, item.net),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (item.net >= 0) ledgerColors.income else ledgerColors.expense
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.cf_money_in), fontSize = 11.sp, color = ledgerColors.textMuted)
                                Text("+" + formatMoney(currency, item.inflow), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ledgerColors.income)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.cf_money_out), fontSize = 11.sp, color = ledgerColors.textMuted)
                                Text("-" + formatMoney(currency, item.outflow), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ledgerColors.expense)
                            }
                        }
                        Spacer(Modifier.width(2.dp))
                        Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = ledgerColors.textMuted)
                    }

                    val totalFlow = item.inflow + item.outflow
                    if (totalFlow > 0) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            if (item.inflow > 0) {
                                Box(
                                    Modifier
                                        .weight((item.inflow / totalFlow).toFloat().coerceAtLeast(0.01f))
                                        .fillMaxHeight()
                                        .background(ledgerColors.income)
                                )
                            }
                            if (item.outflow > 0) {
                                Box(
                                    Modifier
                                        .weight((item.outflow / totalFlow).toFloat().coerceAtLeast(0.01f))
                                        .fillMaxHeight()
                                        .background(ledgerColors.expense)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 通用小组件
// =========================================================================
@Composable
private fun cfFilterChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surface,
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.primary,
    selectedLeadingIconColor = MaterialTheme.colorScheme.primary
)

@Composable
private fun cfFilterChipBorder(selected: Boolean) = FilterChipDefaults.filterChipBorder(
    enabled = true,
    selected = selected,
    borderColor = MaterialTheme.colorScheme.outline,
    selectedBorderColor = MaterialTheme.colorScheme.primary,
    borderWidth = 1.dp
)

@Composable
private fun BarTrack(
    fraction: Float,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
    track: Color = MaterialTheme.colorScheme.surfaceVariant
) {
    val animatedFraction = rememberAnimatedProgress(fraction, label = "cfProgressBar")
    Box(
        modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2)).background(track)
    ) {
        Box(
            Modifier.fillMaxWidth(animatedFraction).fillMaxHeight()
                .clip(RoundedCornerShape(height / 2)).background(color)
        )
    }
}

/** 涨跌文字：↑12.3% / ↓5% */
@Composable
private fun DeltaText(
    change: Double?,
    upIsBad: Boolean,
    suffix: String = "",
    fontSize: TextUnit = 11.sp,
    onDark: Boolean = false
) {
    if (change == null) return
    val ledgerColors = LocalLedgerColors.current
    val flat = kotlin.math.abs(change) < 0.5
    val up = change > 0
    val bad = if (up) upIsBad else !upIsBad
    val color = when {
        flat -> ledgerColors.textMuted
        bad -> if (onDark) Color(0xFFFCA5A5) else ledgerColors.expense
        else -> if (onDark) Color(0xFF6EE7B7) else ledgerColors.income
    }
    val arrow = if (flat) "→" else if (up) "↑" else "↓"
    Text(
        arrow + DecimalFormat("0.#").format(kotlin.math.abs(change)) + "%" + suffix,
        color = color, fontSize = fontSize, fontWeight = FontWeight.SemiBold
    )
}

/** 收入分配条：支出 / 待付 / 可用 */
@Composable
private fun AllocationBar(
    income: Double, expense: Double, reserved: Double, available: Double,
    modifier: Modifier = Modifier, barHeight: Dp = 14.dp, track: Color = MaterialTheme.colorScheme.surfaceVariant
) {
    val e = expense.coerceAtLeast(0.0)
    val r = reserved.coerceAtLeast(0.0)
    val a = available.coerceAtLeast(0.0)
    val denom = maxOf(income, e + r)
    val isOver = available < 0 && income > 0
    val rawBase = if (denom > 0 && isOver) (minOf(income, e + r) / denom).toFloat() else 0f
    val rawOver = if (denom > 0 && isOver) ((e + r - income).coerceAtLeast(0.0) / denom).toFloat() else 0f
    val rawExp = if (denom > 0 && !isOver) (e / denom).toFloat() else 0f
    val rawRes = if (denom > 0 && !isOver) (r / denom).toFloat() else 0f
    val rawAvail = if (denom > 0 && !isOver) (a / denom).toFloat() else 0f

    val animBase = rememberAnimatedProgress(rawBase, label = "allocBase")
    val animOver = rememberAnimatedProgress(rawOver, label = "allocOver")
    val animExp = rememberAnimatedProgress(rawExp, label = "allocExp")
    val animRes = rememberAnimatedProgress(rawRes, label = "allocRes")
    val animAvail = rememberAnimatedProgress(rawAvail, label = "allocAvail")

    Row(
        modifier.fillMaxWidth().height(barHeight).clip(RoundedCornerShape(barHeight / 2)).background(track)
    ) {
        if (denom > 0) {
            if (isOver) {
                if (animBase > 0.001f) {
                    Box(Modifier.weight(animBase).fillMaxHeight().background(ExpenseColor))
                }
                if (animOver > 0.001f) {
                    Box(Modifier.weight(animOver).fillMaxHeight().background(DangerColor))
                }
                val rest = (1f - animBase - animOver).coerceAtLeast(0f)
                if (rest > 0.001f) Spacer(Modifier.weight(rest))
            } else {
                if (animExp > 0.001f) Box(Modifier.weight(animExp).fillMaxHeight().background(ExpenseColor))
                if (animRes > 0.001f) Box(Modifier.weight(animRes).fillMaxHeight().background(ReservedColor))
                if (animAvail > 0.001f) Box(Modifier.weight(animAvail).fillMaxHeight().background(AvailableColor))
                val rest = (1f - animExp - animRes - animAvail).coerceAtLeast(0f)
                if (rest > 0.001f) Spacer(Modifier.weight(rest))
            }
        }
    }
}

/** 账单进度：已付(绿) + 待付(橙) + 剩余(灰)，没付款时也能看到橙色待付 */
@Composable
private fun BillSegmentBar(paid: Double, pending: Double, planned: Double, height: Dp = 10.dp) {
    val ledgerColors = LocalLedgerColors.current
    val p = paid.coerceAtLeast(0.0)
    val q = pending.coerceAtLeast(0.0)
    val denom = maxOf(planned, p + q)
    val animPaid = rememberAnimatedProgress(if (denom > 0) (p / denom).toFloat() else 0f, label = "billPaid")
    val animPending = rememberAnimatedProgress(if (denom > 0) (q / denom).toFloat() else 0f, label = "billPending")
    Row(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (denom > 0) {
            if (animPaid > 0.001f) Box(Modifier.weight(animPaid).fillMaxHeight().background(ledgerColors.income))
            if (animPending > 0.001f) Box(Modifier.weight(animPending).fillMaxHeight().background(ledgerColors.warning))
            val rest = (1f - animPaid - animPending).coerceAtLeast(0f)
            if (rest > 0.001f) Spacer(Modifier.weight(rest))
        }
    }
}

@Composable
private fun LegendDot(
    color: Color,
    label: String,
    value: String,
    labelColor: Color = LocalLedgerColors.current.textMuted,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, modifier = Modifier.weight(1f), fontSize = 12.sp, color = labelColor)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

@Composable
private fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    onTrailingClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                if (trailing != null) {
                    if (onTrailingClick != null) {
                        TextButton(onClick = onTrailingClick, contentPadding = PaddingValues(0.dp)) {
                            Text(trailing, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    } else Text(trailing, fontSize = 13.sp, color = ledgerColors.textMuted)
                }
            }
            content()
        }
    }
}

/** 排行行：图标 + 名称 + 金额 + 占比 + 较上月 + 进度条 */
@Composable
private fun RankedBarRow(
    slice: DonutSliceData,
    currency: String,
    maxAmount: Double,
    change: Double? = null,
    selected: Boolean = false,
    showIncomeShare: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val ledgerColors = LocalLedgerColors.current
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (slice.iconType == "platform") {
                    val brandCfg = com.siangloh.ledger.ui.compose.components.SourceBrandBadgeHelper.getAccountBrandConfig(slice.key.ifBlank { slice.label }, null, isDark = ledgerColors.isDark)
                    Box(Modifier.size(34.dp).clip(CircleShape).background(slice.color.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                        com.siangloh.ledger.ui.compose.components.BrandIcon(
                            config = brandCfg,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                } else {
                    CategoryIconBadge(
                        category = slice.key.ifBlank { slice.label },
                        type = slice.iconType,
                        size = 34.dp,
                        iconSize = 18.dp
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        slice.label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(formatPct(slice.percent), fontSize = 11.sp, color = ledgerColors.textMuted)
                        DeltaText(change, upIsBad = true, suffix = stringResource(R.string.cfu_vs_month), fontSize = 10.sp, onDark = false)
                    }
                }
                Text(formatMoney(currency, slice.amount), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                if (onClick != null) {
                    Spacer(Modifier.width(2.dp))
                    Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = ledgerColors.textMuted)
                }
            }
            if (showIncomeShare) Text(stringResource(R.string.cfd_income_share, formatPct(slice.incomePercent)), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BarTrack(if (maxAmount > 0) (slice.amount / maxAmount).toFloat() else 0f, slice.color, height = 6.dp, track = MaterialTheme.colorScheme.surfaceVariant)
        }
    }
}

// =========================================================================
// 环形图
// =========================================================================
@Composable
private fun CashflowDonutChart(
    slices: List<DonutSliceData>,
    centerTitle: String,
    centerValue: String,
    centerSubtitle: String? = null,
    modifier: Modifier = Modifier,
    chartSize: Dp = 190.dp,
    strokeWidth: Dp = 26.dp,
    selectedSliceIndex: Int? = null,
    onSelectSlice: ((Int?) -> Unit)? = null
) {
    val totalAmount = slices.sumOf { it.amount.coerceAtLeast(0.0) }
    val selSlice = selectedSliceIndex?.let { slices.getOrNull(it) }
    val emptyTrackColor = MaterialTheme.colorScheme.surfaceVariant
    val ledgerColors = LocalLedgerColors.current

    fun findSliceAt(pos: Offset, sizePx: Size): Int? {
        if (totalAmount <= 0.0 || slices.isEmpty()) return null
        val cx = sizePx.width / 2f
        val cy = sizePx.height / 2f
        val dx = pos.x - cx
        val dy = pos.y - cy
        val r = kotlin.math.sqrt(dx * dx + dy * dy)
        val outerR = sizePx.minDimension / 2f
        val strokePx = (strokeWidth.value * (sizePx.minDimension / chartSize.value)).coerceAtLeast(10f)
        val innerR = outerR - strokePx * 1.6f
        // Tapping inside center resets selection
        if (r < innerR * 0.45f) return null

        val angleDeg = (Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f + 360f) % 360f
        var currentAngle = 0f
        slices.forEachIndexed { idx, s ->
            val sweep = ((s.amount.coerceAtLeast(0.0) / totalAmount) * 360.0).toFloat()
            if (sweep > 0f) {
                if (angleDeg >= currentAngle && angleDeg < currentAngle + sweep) {
                    return idx
                }
                currentAngle += sweep
            }
        }
        return null
    }

    val sweepProgress = remember { Animatable(0f) }
    LaunchedEffect(slices, totalAmount) {
        sweepProgress.snapTo(0f)
        sweepProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(450, easing = FastOutSlowInEasing)
        )
    }

    Box(
        modifier
            .size(chartSize)
            .pointerInput(slices, totalAmount) {
                detectTapGestures(
                    onTap = { offset ->
                        val hit = findSliceAt(offset, Size(size.width.toFloat(), size.height.toFloat()))
                        onSelectSlice?.invoke(if (hit == selectedSliceIndex) null else hit)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize().padding(strokeWidth / 2 + 4.dp)) {
            val strokePx = strokeWidth.toPx()
            val canvasSize = size.minDimension
            val arcSize = Size(canvasSize, canvasSize)
            val topLeft = Offset((size.width - canvasSize) / 2f, (size.height - canvasSize) / 2f)
            val center = Offset(size.width / 2f, size.height / 2f)

            // Dynamic radial glow bloom in center when probed
            selSlice?.let { sel ->
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            sel.color.copy(alpha = 0.18f),
                            sel.color.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = canvasSize * 0.46f
                    ),
                    radius = canvasSize * 0.46f,
                    center = center
                )
            }

            if (totalAmount <= 0.0 || slices.isEmpty()) {
                drawArc(emptyTrackColor, 0f, 360f, false, topLeft, arcSize, style = Stroke(width = strokePx))
            } else {
                var currentAngle = -90f
                val gap = if (slices.count { it.amount > 0 } > 1) 2.5f else 0f
                val progress = sweepProgress.value
                slices.forEachIndexed { index, slice ->
                    val sweep = ((slice.amount.coerceAtLeast(0.0) / totalAmount) * 360.0).toFloat() * progress
                    if (sweep > 0f) {
                        val isSel = selectedSliceIndex == index
                        val dim = selectedSliceIndex != null && !isSel
                        val effectiveGap = minOf(gap, sweep * 0.4f)
                        val drawSweep = (sweep - effectiveGap).coerceAtLeast(0f)

                        val midAngleDeg = currentAngle + effectiveGap / 2f + drawSweep / 2f
                        val midAngleRad = Math.toRadians(midAngleDeg.toDouble())
                        val popOffset = if (isSel) {
                            val popDist = 5.dp.toPx()
                            Offset(
                                (kotlin.math.cos(midAngleRad) * popDist).toFloat(),
                                (kotlin.math.sin(midAngleRad) * popDist).toFloat()
                            )
                        } else Offset.Zero

                        val sliceTopLeft = topLeft + popOffset

                        if (drawSweep > 0.1f) {
                            if (isSel) {
                                // Clean radial halo behind popped-out slice (strictly Butt cap to maintain crisp sector boundaries)
                                drawArc(
                                    color = slice.color.copy(alpha = 0.22f),
                                    startAngle = currentAngle + effectiveGap / 2f,
                                    sweepAngle = drawSweep,
                                    useCenter = false,
                                    topLeft = sliceTopLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokePx + 6.dp.toPx(), cap = StrokeCap.Butt)
                                )
                            }

                            drawArc(
                                color = slice.color.copy(alpha = if (dim) 0.40f else 1f),
                                startAngle = currentAngle + effectiveGap / 2f,
                                sweepAngle = drawSweep,
                                useCenter = false,
                                topLeft = sliceTopLeft,
                                size = arcSize,
                                style = Stroke(
                                    width = if (isSel) strokePx * 1.06f else strokePx,
                                    cap = StrokeCap.Butt
                                )
                            )
                        }
                        currentAngle += sweep
                    }
                }
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(strokeWidth + 8.dp)
        ) {
            Text(centerTitle, fontSize = 11.sp, color = ledgerColors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(centerValue, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!centerSubtitle.isNullOrBlank()) {
                Text(
                    centerSubtitle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = selSlice?.color ?: MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            }
        }
    }
}

// =========================================================================
// 概览页嵌入卡片 (OverviewScreen 使用)
// =========================================================================
@Composable
fun CashflowSummaryCard(month: String, revision: Int = 0, onOpen: () -> Unit) {
    val context = LocalContext.current
    val ledgerColors = LocalLedgerColors.current
    var result by remember(month) { mutableStateOf(CashflowRepository.getCached(context, month)) }
    var failed by remember(month) { mutableStateOf(false) }
    LaunchedEffect(month, revision) {
        result = CashflowRepository.getCached(context, month)
        failed = false
        try { result = CashflowRepository.load(context, month, forceRefresh = true) }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            android.util.Log.w("Cashflow", "Summary unavailable", error)
            failed = result == null
        }
    }
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.cfd_summary_title) + " · " + formatDisplayMonth(month, context), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            val report = result
            if (report == null) {
                Text(stringResource(if (failed) R.string.cf_error else R.string.cf_loading), color = ledgerColors.textMuted)
            } else {
                val data = report.data
                val currency = data.optString("currency")
                val income = data.optDouble("income")
                val expense = data.optDouble("expense")
                val reserved = data.optDouble("reserved")
                val available = data.optDouble("available")
                Text(stringResource(R.string.cf_available), fontSize = 12.sp, color = ledgerColors.textMuted)
                Text(formatMoney(currency, available), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold,
                    color = if (available < 0) ledgerColors.expense else MaterialTheme.colorScheme.primary)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.cf_income), fontSize = 12.sp, color = ledgerColors.textMuted)
                        Text(formatMoney(currency, income), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.cf_expense), fontSize = 12.sp, color = ledgerColors.textMuted)
                        Text(formatMoney(currency, expense), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                if (reserved > 0) {
                    LegendDot(ledgerColors.warning, stringResource(R.string.cf_reserved), formatMoney(currency, reserved))
                }
                if (income > 0 || expense > 0) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(ExpenseColor))
                                Text(stringResource(R.string.cf_used_prefix) + formatMoney(currency, expense), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(if (available < 0) ledgerColors.expense else ledgerColors.income))
                                Text((if (available < 0) stringResource(R.string.cf_deficit_prefix) else stringResource(R.string.cf_remaining_prefix)) + formatMoney(currency, available),
                                    fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (available < 0) ledgerColors.expense else ledgerColors.income)
                            }
                        }
                        AllocationBar(income, expense, reserved, available, track = MaterialTheme.colorScheme.surfaceVariant, barHeight = 14.dp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.cf_expended_prefix) + formatPct(data.optDouble("expense_percent")), fontSize = 11.sp, color = ledgerColors.textMuted)
                            if (reserved > 0) {
                                Text(stringResource(R.string.cf_reserved_prefix) + formatPct(data.optDouble("reserve_percent")), fontSize = 11.sp, color = ledgerColors.textMuted)
                            }
                            Text((if (available < 0) stringResource(R.string.cf_deficit_prefix) else stringResource(R.string.cf_available_prefix)) + formatPct(data.optDouble("available_percent")),
                                fontSize = 11.sp, color = if (available < 0) ledgerColors.expense else ledgerColors.income, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else Text(stringResource(R.string.cf_no_ratio), fontSize = 11.sp, color = ledgerColors.textMuted)
                Text(stringResource(R.string.cfd_estimate_note), fontSize = 11.sp, color = ledgerColors.textMuted)
                if (report.cached) Text(stringResource(R.string.cf_cached), fontSize = 11.sp, color = ledgerColors.warning)
            }
            Text(stringResource(R.string.cf_open), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** 每日支出柱状图（可点击 / 拖动查看某天） */
@Composable
private fun DailySpendingCard(daily: DoubleArray, currency: String, todayDay: Int?) {
    val ledgerColors = LocalLedgerColors.current
    val total = daily.sum()
    var sel by remember(total) { mutableStateOf<Int?>(null) }
    val maxV = daily.maxOrNull() ?: 0.0
    val maxDay = if (maxV > 0) daily.indexOfFirst { it == maxV } + 1 else null
    val elapsed = todayDay ?: daily.size
    val avg = if (elapsed > 0) total / elapsed else 0.0
    val primary = MaterialTheme.colorScheme.primary
    val peak = Color(0xFFF97316)
    val future = MaterialTheme.colorScheme.surfaceVariant

    SectionCard(
        title = stringResource(R.string.cfu_daily),
        trailing = sel?.let { stringResource(R.string.cfu_day, it + 1) + " " + formatMoney(currency, daily[it]) } ?: maxDay?.let { stringResource(R.string.cfu_peak_day, it) }
    ) {
        if (total <= 0) {
            Text(stringResource(R.string.cf_empty), fontSize = 13.sp, color = ledgerColors.textMuted)
            return@SectionCard
        }
        val n = daily.size
        val barGrowth = remember { Animatable(0f) }
        LaunchedEffect(daily, total) {
            barGrowth.snapTo(0f)
            barGrowth.animateTo(
                targetValue = 1f,
                animationSpec = tween(LedgerMotion.DurationBar, easing = FastOutSlowInEasing)
            )
        }
        Canvas(
            Modifier.fillMaxWidth().height(120.dp)
                .pointerInput(daily) {
                    detectTapGestures { off ->
                        val idx = (off.x / (size.width / n)).toInt().coerceIn(0, n - 1)
                        sel = if (sel == idx) null else idx
                    }
                }
        ) {
            val slot = size.width / n
            val barW = slot * 0.62f
            val usable = size.height - 4.dp.toPx()
            val growth = barGrowth.value
            for (i in 0 until n) {
                val v = daily[i]
                val h = if (maxV > 0) (v / maxV * usable).toFloat() * growth else 0f
                val isFuture = todayDay != null && i + 1 > todayDay
                val isSel = sel == i
                val color = when {
                    isSel -> primary
                    v > 0 && v == maxV -> peak
                    isFuture -> future
                    v > 0 -> primary.copy(alpha = 0.55f)
                    else -> future
                }
                val barH = if (v > 0) h.coerceAtLeast(3.dp.toPx()) else 2.dp.toPx()
                val barTop = size.height - barH
                val barLeft = i * slot + (slot - barW) / 2f

                if (isSel) {
                    // Vertical soft glow beam behind selected bar
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(primary.copy(alpha = 0.20f), primary.copy(alpha = 0.04f), Color.Transparent)
                        ),
                        topLeft = Offset(i * slot, 0f),
                        size = Size(slot, size.height),
                        cornerRadius = CornerRadius(4.dp.toPx())
                    )
                    // Halo glow around the bar head
                    drawCircle(
                        color = primary.copy(alpha = 0.35f),
                        radius = barW * 0.75f,
                        center = Offset(barLeft + barW / 2f, barTop)
                    )
                }

                drawRoundRect(
                    color = color,
                    topLeft = Offset(barLeft, barTop),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(3.dp.toPx())
                )
            }
            // 日均线
            if (avg > 0) {
                val y = size.height - (avg / maxV * usable).toFloat()
                drawLine(
                    color = peak, start = Offset(0f, y), end = Offset(size.width, y),
                    strokeWidth = 1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(1, 8, 15, 22, n).forEach { Text(stringResource(R.string.cfu_day, it), fontSize = 10.sp, color = ledgerColors.textMuted) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.cfu_avg_label, formatMoney(currency, avg)), fontSize = 11.sp, color = peak, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.cfu_active_days, daily.count { it > 0 }), fontSize = 11.sp, color = ledgerColors.textMuted)
        }
    }
}

// =========================================================================
// 每日消费日历卡片 (Monthly Spending Calendar)
// =========================================================================
@Composable
private fun MonthlyDailyCalendarCard(
    month: String,
    data: JSONObject,
    currency: String,
    todayDay: Int?,
    selectedDay: Int?,
    onSelectDay: (Int?) -> Unit,
    onItemClick: ((TxSelection) -> Unit)? = null,
    rangeStartDate: String? = null,
    rangeEndDate: String? = null
) {
    val context = LocalContext.current
    val ledgerColors = LocalLedgerColors.current
    val cleanMonth = remember(month) {
        if (month.length >= 7) month.substring(0, 7) else SimpleDateFormat("yyyy-MM", Locale.US).format(java.util.Date())
    }
    val ymFormat = remember { SimpleDateFormat("yyyy-MM", Locale.US) }
    val cal = remember(cleanMonth) {
        Calendar.getInstance().apply {
            time = try { ymFormat.parse(cleanMonth)!! } catch (_: Exception) { java.util.Date() }
            set(Calendar.DAY_OF_MONTH, 1)
        }
    }
    val daysInMonth = remember(cleanMonth) { cal.getActualMaximum(Calendar.DAY_OF_MONTH) }
    val firstDayOfWeek = remember(cleanMonth) { cal.get(Calendar.DAY_OF_WEEK) }
    val leadingOffset = remember(cleanMonth) { (firstDayOfWeek - Calendar.MONDAY + 7) % 7 }

    val dayExpenses = remember(data, cleanMonth, daysInMonth, rangeStartDate, rangeEndDate) {
        val sum = DoubleArray(daysInMonth + 1)
        val txs = mutableMapOf<Int, MutableList<JSONObject>>()
        data.rows("transactions").forEach { tx ->
            if (tx.optString("type") == "expense" && tx.optString("category") != TRANSFER_LABEL) {
                val date = tx.optString("date")
                if (date.startsWith(cleanMonth) && date.length >= 10) {
                    val d = date.substring(8, 10).toIntOrNull()
                    if (d != null && d in 1..daysInMonth) {
                        val isOutOfRange = (rangeStartDate != null && date < rangeStartDate) || (rangeEndDate != null && date > rangeEndDate)
                        if (!isOutOfRange) {
                            val amt = tx.optDouble("amount", 0.0)
                            sum[d] += amt
                            txs.getOrPut(d) { mutableListOf() }.add(tx)
                        }
                    }
                }
            }
        }
        Pair(sum, txs)
    }
    val dailySum = dayExpenses.first
    val dayTxsMap = dayExpenses.second

    val totalExpense = remember(dailySum) { dailySum.sum() }
    val maxExpenseAmt = remember(dailySum) { dailySum.maxOrNull() ?: 0.0 }
    val maxExpenseDay = remember(dailySum, maxExpenseAmt) {
        if (maxExpenseAmt > 0) (1..daysInMonth).maxByOrNull { dailySum[it] } else null
    }
    val zeroDays = remember(dailySum, daysInMonth, cleanMonth, rangeStartDate, rangeEndDate) {
        (1..daysInMonth).count { d ->
            val curDate = String.format(Locale.US, "%s-%02d", cleanMonth, d)
            val inRange = (rangeStartDate == null || curDate >= rangeStartDate) && (rangeEndDate == null || curDate <= rangeEndDate)
            inRange && dailySum[d] == 0.0
        }
    }
    val elapsedDays = remember(daysInMonth, cleanMonth, rangeStartDate, rangeEndDate, todayDay) {
        (1..daysInMonth).count { d ->
            val curDate = String.format(Locale.US, "%s-%02d", cleanMonth, d)
            val inRange = (rangeStartDate == null || curDate >= rangeStartDate) && (rangeEndDate == null || curDate <= rangeEndDate)
            val notFuture = (todayDay == null || d <= todayDay)
            inRange && notFuture
        }.coerceAtLeast(1)
    }
    val dailyAvg = if (elapsedDays > 0) totalExpense / elapsedDays else 0.0

    val weekdays = listOf(
        stringResource(R.string.cal_mon),
        stringResource(R.string.cal_tue),
        stringResource(R.string.cal_wed),
        stringResource(R.string.cal_thu),
        stringResource(R.string.cal_fri),
        stringResource(R.string.cal_sat),
        stringResource(R.string.cal_sun)
    )

    SectionCard(
        title = stringResource(R.string.cf_calendar_title) + " · " + formatDisplayMonth(cleanMonth, context),
        trailing = formatMoney(currency, totalExpense)
    ) {
        Text(
            text = stringResource(R.string.cf_calendar_subtitle),
            fontSize = 12.sp,
            color = ledgerColors.textMuted
        )

        // 星期表头
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            weekdays.forEachIndexed { idx, dayName ->
                Text(
                    text = dayName,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (idx >= 5) ledgerColors.textMuted else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 日历网格
        val totalCells = leadingOffset + daysInMonth
        val rowCount = (totalCells + 6) / 7

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (r in 0 until rowCount) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (c in 0..6) {
                        val cellIndex = r * 7 + c
                        val dayNum = cellIndex - leadingOffset + 1
                        if (dayNum !in 1..daysInMonth) {
                            Spacer(Modifier.weight(1f))
                        } else {
                            val curDateStr = String.format(Locale.US, "%s-%02d", cleanMonth, dayNum)
                            val isOutOfRange = (rangeStartDate != null && curDateStr < rangeStartDate) || (rangeEndDate != null && curDateStr > rangeEndDate)
                            val amt = dailySum[dayNum]
                            val isToday = (todayDay == dayNum)
                            val isSelected = (selectedDay == dayNum)
                            val isMax = (maxExpenseDay == dayNum && amt > 0)

                            val cellBg = when {
                                isOutOfRange -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                isSelected -> ledgerColors.brandSolid
                                isToday -> MaterialTheme.colorScheme.primaryContainer
                                amt > 0 -> if (isMax && amt >= 30.0) {
                                    if (ledgerColors.isDark) ledgerColors.expense.copy(alpha = 0.28f) else Color(0xFFFEE2E2)
                                } else {
                                    ledgerColors.expenseBg
                                }
                                else -> MaterialTheme.colorScheme.surface
                            }
                            val cellBorder = when {
                                isOutOfRange -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                                isSelected -> BorderStroke(1.5.dp, ledgerColors.brandSolid)
                                isToday -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                amt > 0 -> BorderStroke(1.dp, ledgerColors.expenseBorder)
                                else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            }

                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isOutOfRange) { onSelectDay(if (isSelected) null else dayNum) },
                                shape = RoundedCornerShape(8.dp),
                                color = cellBg,
                                border = cellBorder
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 1.dp, vertical = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = "$dayNum",
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isOutOfRange) ledgerColors.textSubtle else if (isSelected) Color.White else if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (isOutOfRange) {
                                        Text("-", fontSize = 9.sp, color = ledgerColors.textSubtle)
                                    } else if (amt > 0) {
                                        val amtStr = String.format(Locale.US, "%.2f", amt)
                                        Text(
                                            text = amtStr,
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = if (isSelected) Color.White else ledgerColors.expense
                                        )
                                    } else {
                                        if (isToday) {
                                            Text(
                                                text = stringResource(R.string.cal_today),
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        } else {
                                            Text("·", fontSize = 10.sp, color = ledgerColors.textSubtle)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 月度每日统计栏
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(stringResource(R.string.cf_calendar_daily_avg), fontSize = 11.sp, color = ledgerColors.textMuted)
                Text(formatMoney(currency, dailyAvg), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            if (maxExpenseDay != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.cf_calendar_peak_day), fontSize = 11.sp, color = ledgerColors.textMuted)
                    Text(stringResource(R.string.cfu_day, maxExpenseDay) + " · " + formatMoney(currency, maxExpenseAmt), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ledgerColors.expense)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(stringResource(R.string.cf_calendar_zero_days), fontSize = 11.sp, color = ledgerColors.textMuted)
                Text(stringResource(R.string.cf_calendar_zero_days_count, zeroDays), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ledgerColors.income)
            }
        }

        // 选中某天展开当日明细卡片
        if (selectedDay != null) {
            val dateStr = String.format(Locale.US, "%s-%02d", cleanMonth, selectedDay)
            val txs = dayTxsMap[selectedDay] ?: emptyList()
            val dayTotal = dailySum[selectedDay]

            Surface(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Text(
                                text = stringResource(R.string.cf_calendar_day_detail_title, dateStr),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "-" + formatMoney(currency, dayTotal),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = ledgerColors.expense
                            )
                            IconButton(
                                onClick = { onSelectDay(null) },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close), tint = ledgerColors.textMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    if (txs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.cf_calendar_no_expense_day),
                            fontSize = 12.sp,
                            color = ledgerColors.textMuted,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        txs.forEach { tx ->
                            val rawCat = tx.optString("category").ifBlank { stringResource(R.string.cf_unknown) }
                            val cat = CategoryUiHelper.getLocalizedCategoryName(context, rawCat)
                            val note = tx.optString("note").ifBlank { cat }
                            val amt = tx.optDouble("amount", 0.0)
                            val acc = tx.optString("account_name").ifBlank { tx.optString("channel") }

                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .then(if (onItemClick != null) Modifier.clickable {
                                        onItemClick(TxSelection(note, listOf(tx.optInt("id"))))
                                    } else Modifier),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        CategoryIconBadge(
                                            category = cat,
                                            type = "expense",
                                            size = 30.dp,
                                            iconSize = 16.dp
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(note, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(cat, fontSize = 10.sp, color = ledgerColors.textMuted)
                                                if (acc.isNotBlank()) {
                                                    Text("· $acc", fontSize = 10.sp, color = ledgerColors.textSubtle)
                                                }
                                            }
                                        }
                                    }
                                    Text(
                                        text = "-" + formatMoney(currency, amt),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ledgerColors.expense
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 支出 / 收入 Tab
// =========================================================================
@Composable
private fun BreakdownCard(
    title: String,
    totalLabel: String,
    currency: String,
    slices: List<DonutSliceData>,
    unitLabel: String,
    showIncomeShare: Boolean = false,
    prevMap: Map<String, Double> = emptyMap(),
    headerExtra: (@Composable ColumnScope.() -> Unit)? = null,
    activeSelectionTitle: String? = null,
    onItemClick: (TxSelection) -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    var selectedIndex by remember(title, slices) { mutableStateOf<Int?>(null) }

    LaunchedEffect(activeSelectionTitle) {
        if (activeSelectionTitle == null) {
            if (selectedIndex != null) {
                selectedIndex = null
            }
        } else {
            val matchingIdx = slices.indexOfFirst { it.label == activeSelectionTitle }
            if (matchingIdx >= 0 && selectedIndex != matchingIdx) {
                selectedIndex = matchingIdx
            }
        }
    }
    val total = slices.sumOf { it.amount.coerceAtLeast(0.0) }
    SectionCard(title = title, trailing = totalLabel + " " + formatMoney(currency, total)) {
        headerExtra?.invoke(this)
        if (slices.isEmpty()) {
            Text(stringResource(R.string.cf_empty), style = MaterialTheme.typography.bodyMedium, color = ledgerColors.textMuted)
            return@SectionCard
        }

        // 常驻在顶部展示占比图，无需用户额外点击展开
        val active = selectedIndex?.let { slices.getOrNull(it) }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            CashflowDonutChart(
                slices = slices,
                centerTitle = active?.label ?: totalLabel,
                centerValue = formatMoney(currency, active?.amount ?: total),
                centerSubtitle = active?.let { formatPct(it.percent) } ?: "${slices.size} $unitLabel",
                chartSize = 210.dp,
                strokeWidth = 26.dp,
                selectedSliceIndex = selectedIndex,
                onSelectSlice = { newIdx -> selectedIndex = newIdx }
            )
        }

        Text(stringResource(if (showIncomeShare) R.string.cfd_expense_basis else R.string.cfd_income_basis), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.cfu_tap_details), fontSize = 12.sp, color = ledgerColors.textMuted)
        val maxAmt = slices.maxOf { it.amount }
        slices.forEachIndexed { idx, s ->
            RankedBarRow(
                slice = s, currency = currency, maxAmount = maxAmt,
                change = pctChange(s.amount, prevMap[s.key]),
                selected = selectedIndex == idx,
                showIncomeShare = showIncomeShare,
                onClick = {
                    if (s.transactionIds.isNotEmpty()) {
                        selectedIndex = idx
                        onItemClick(TxSelection(s.label, s.transactionIds))
                    } else {
                        selectedIndex = if (selectedIndex == idx) null else idx
                    }
                }
            )
        }
    }
}

// =========================================================================
// 账单 Tab
// =========================================================================
@Composable
private fun BillProgressHero(data: JSONObject) {
    val ledgerColors = LocalLedgerColors.current
    val currency = data.optString("currency")
    val planned = data.optDouble("planned", 0.0)
    val paid = data.optDouble("paid", 0.0)
    val pending = data.optDouble("reserved", 0.0)
    val percent = data.optDouble("payment_percent", 0.0)
    SectionCard(title = stringResource(R.string.cf_fixed)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { 1f }, modifier = Modifier.fillMaxSize(), strokeWidth = 10.dp, color = MaterialTheme.colorScheme.surfaceVariant, trackColor = Color.Transparent, strokeCap = StrokeCap.Round)
                CircularProgressIndicator(progress = { (percent / 100.0).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxSize(), strokeWidth = 10.dp, color = MaterialTheme.colorScheme.primary, trackColor = Color.Transparent, strokeCap = StrokeCap.Round)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(formatPct(percent), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.cf_fixed_progress), fontSize = 9.sp, color = ledgerColors.textMuted)
                }
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BillStatLine(stringResource(R.string.cf_planned), formatMoney(currency, planned), MaterialTheme.colorScheme.onSurface)
                BillStatLine(stringResource(R.string.cf_paid), formatMoney(currency, paid), ledgerColors.income)
                BillStatLine(stringResource(R.string.cf_pending), formatMoney(currency, pending), ledgerColors.warning)
            }
        }
        BillSegmentBar(paid, pending, planned)
    }
}

@Composable
private fun BillStatLine(label: String, value: String, color: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.sp, color = LocalLedgerColors.current.textMuted)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun BillRow(bill: JSONObject, currency: String, overdue: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val ledgerColors = LocalLedgerColors.current
    val amount = bill.optDouble("amount", 0.0)
    val paid = bill.optDouble("paid", 0.0)
    val pending = bill.optDouble("pending", 0.0)
    val isPaid = pending <= 0.0
    val accent = when { overdue -> ledgerColors.expense; isPaid -> ledgerColors.income; else -> ledgerColors.warning }
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled) { onClick() },
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(bill.optString("title"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.cfu_due) + bill.optString("due_date"), fontSize = 11.sp, color = if (overdue) ledgerColors.expense else ledgerColors.textMuted)
                        val accName = bill.optString("account_name")
                        if (accName.isNotBlank() && accName != "null") {
                            Text("· $accName", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatMoney(currency, amount), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(accent.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                        Text(
                            when { overdue -> stringResource(R.string.cf_overdue); isPaid -> stringResource(R.string.cf_paid); else -> stringResource(R.string.cf_pending) },
                            fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent
                        )
                    }
                }
            }
            BarTrack(if (amount > 0) (paid / amount).toFloat() else 0f, accent, height = 6.dp, track = MaterialTheme.colorScheme.surfaceVariant)
            if (!isPaid) {
                Text(
                    if (paid <= 0) stringResource(R.string.cfu_awaiting) + formatMoney(currency, pending)
                    else stringResource(R.string.cfu_paid) + formatMoney(currency, paid) + stringResource(R.string.cfu_pending) + formatMoney(currency, pending),
                    fontSize = 11.sp, color = ledgerColors.textMuted
                )
            }
        }
    }
}

@Composable
private fun BillGroup(title: String, bills: List<JSONObject>, currency: String, overdue: Boolean, enabled: Boolean, onBillClick: (JSONObject) -> Unit) {
    if (bills.isEmpty()) return
    SectionCard(title = title + " (${bills.size})") {
        bills.forEach { BillRow(it, currency, overdue, enabled) { onBillClick(it) } }
    }
}

// =========================================================================
// 主屏幕
// =========================================================================
@Composable
fun CashflowAnalysisScreen(
    initialMonth: String,
    initialStartDate: String? = null,
    initialEndDate: String? = null,
    showBackButton: Boolean = true,
    onBack: () -> Unit
) {
    BackHandler(enabled = showBackButton, onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var month by rememberSaveable { mutableStateOf(initialMonth) }
    var isCustomRange by rememberSaveable { mutableStateOf(!initialStartDate.isNullOrBlank() && !initialEndDate.isNullOrBlank()) }
    val todayCal = remember { Calendar.getInstance() }
    val todayStr = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(todayCal.time) }
    val todayCalMonth = remember { SimpleDateFormat("yyyy-MM", Locale.US).format(todayCal.time) }
    var startDate by rememberSaveable { mutableStateOf(initialStartDate ?: "$initialMonth-01") }
    var endDate by rememberSaveable { mutableStateOf(initialEndDate ?: todayStr) }
    var currency by rememberSaveable { mutableStateOf("") }

    val rangeMonths = remember(startDate, endDate, isCustomRange, month) {
        if (isCustomRange) {
            try {
                val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                val ymSdf = SimpleDateFormat("yyyy-MM", Locale.US)
                val startCal = Calendar.getInstance().apply { time = sdf.parse(startDate)!!; set(Calendar.DAY_OF_MONTH, 1) }
                val endCal = Calendar.getInstance().apply { time = sdf.parse(endDate)!!; set(Calendar.DAY_OF_MONTH, 1) }
                val list = mutableListOf<String>()
                val cur = startCal.clone() as Calendar
                while (!cur.after(endCal) && list.size < 36) {
                    list.add(ymSdf.format(cur.time))
                    cur.add(Calendar.MONTH, 1)
                }
                if (list.isEmpty()) listOf(month.take(7)) else list
            } catch (_: Exception) {
                listOf(month.take(7))
            }
        } else {
            listOf(month.take(7))
        }
    }
    var selectedCalendarMonth by rememberSaveable(isCustomRange, startDate, endDate, month) {
        mutableStateOf(rangeMonths.lastOrNull() ?: month.take(7))
    }
    var calendarSlideDir by remember { mutableIntStateOf(1) }
    var refresh by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf(CashflowRepository.getCached(context, initialMonth, currency)) }
    var prevData by remember { mutableStateOf(CashflowRepository.getCached(context, shiftMonth(initialMonth, -1), currency)?.data) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(result == null) }
    var availableAccounts by remember { mutableStateOf<List<AccountRecord>>(emptyList()) }
    LaunchedEffect(refresh) {
        LocalLedgerRepository.getAccountsSummary(context).onSuccess {
            availableAccounts = it.accounts
        }
    }

    // 实时监听流水与数据变动广播 (DATA_SYNCED)，静默重新核算金额与账单进度，无需手动刷新且杜绝全屏重载闪烁
    DisposableEffect(month, currency, isCustomRange, startDate, endDate) {
        val filter = android.content.IntentFilter().apply {
            addAction("com.siangloh.ledger.DATA_SYNCED")
            addAction("com.siangloh.ledger.SYNC_COMPLETED")
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
                refresh++
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
        }
    }
    var budgetOverview by remember { mutableStateOf<BudgetOverviewRecord?>(null) }
    val advisorReport = remember(result?.data, budgetOverview, availableAccounts, refresh) {
        result?.data?.let { data ->
            LocalFinancialAdvisor.analyze(context, data, budgetOverview, availableAccounts)
        }
    }

    var selection by remember { mutableStateOf<TxSelection?>(null) }
    var selectedBill by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var correctedAmount by remember { mutableStateOf("") }
    val detailPages = remember {
        listOf(
            CashflowDashboardTab.EXPENSE,
            CashflowDashboardTab.CALENDAR,
            CashflowDashboardTab.INCOME,
            CashflowDashboardTab.SAVINGS,
            CashflowDashboardTab.BILLS
        )
    }
    var activeDetailTab by rememberSaveable { mutableStateOf(CashflowDashboardTab.EXPENSE) }
    var selectedDay by rememberSaveable { mutableStateOf<Int?>(null) }
    var includeTransfer by rememberSaveable { mutableStateOf(false) }
    var showCharts by rememberSaveable { mutableStateOf(false) }
    var expenseViewMode by rememberSaveable { mutableIntStateOf(0) }
    var savingsViewMode by rememberSaveable { mutableIntStateOf(0) }

    fun pickStartDate() {
        val cal = Calendar.getInstance()
        try {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).parse(startDate)
            if (d != null) cal.time = d
        } catch (_: Exception) {}
        DatePickerDialog(
            context,
            { _, year, m, dayOfMonth ->
                val chosen = String.format(Locale.US, "%04d-%02d-%02d", year, m + 1, dayOfMonth)
                startDate = chosen
                if (startDate > endDate) {
                    endDate = startDate
                }
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    fun pickEndDate() {
        val cal = Calendar.getInstance()
        try {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).parse(endDate)
            if (d != null) cal.time = d
        } catch (_: Exception) {}
        DatePickerDialog(
            context,
            { _, year, m, dayOfMonth ->
                val chosen = String.format(Locale.US, "%04d-%02d-%02d", year, m + 1, dayOfMonth)
                endDate = chosen
                if (endDate < startDate) {
                    startDate = endDate
                }
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    var monthTransitionDir by remember { mutableIntStateOf(1) }

    LaunchedEffect(month, currency, refresh, isCustomRange, startDate, endDate) {
        val sDate = if (isCustomRange) startDate else null
        val eDate = if (isCustomRange) endDate else null
        val cached = CashflowRepository.getCached(context, month, currency, sDate, eDate)
        if (cached != null) {
            result = cached
        }
        val cachedPrev = if (!isCustomRange) CashflowRepository.getCached(context, shiftMonth(month, -1), currency)?.data else null
        if (cachedPrev != null || isCustomRange) {
            prevData = cachedPrev
        }
        loading = true
        failed = false
        selection = null
        try {
            result = CashflowRepository.load(context, month, currency, forceRefresh = true, startDate = sDate, endDate = eDate)
            selectedBill?.let { cur ->
                val bKey = cur.optString("bill_key")
                val refreshed = result?.data?.rows("bills")?.find { it.optString("bill_key") == bKey }
                if (refreshed != null) {
                    selectedBill = refreshed
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            android.util.Log.w("Cashflow", "Analysis unavailable", error)
            failed = true
        } finally {
            loading = false
        }
        if (!isCustomRange && result != null) {
            try {
                prevData = CashflowRepository.load(context, shiftMonth(month, -1), currency).data
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                android.util.Log.w("Cashflow", "Previous month unavailable", error)
            }
        }
        try {
            budgetOverview = LocalLedgerRepository.getBudgetOverview(context, month).getOrNull()
        } catch (e: Exception) {
            android.util.Log.d("Cashflow", "Budget overview unavailable for $month", e)
        }
    }

    fun changeMonth(delta: Int) {
        val newMonth = shiftMonth(month, delta)
        monthTransitionDir = if (delta >= 0) 1 else -1
        val cached = CashflowRepository.getCached(context, newMonth, currency)
        if (cached != null) {
            result = cached
        }
        val cachedPrev = CashflowRepository.getCached(context, shiftMonth(newMonth, -1), currency)?.data
        if (cachedPrev != null) {
            prevData = cachedPrev
        }
        loading = true
        failed = false
        month = newMonth
    }

    fun update(payload: JSONObject) {
        scope.launch {
            busy = true
            try {
                CashflowRepository.update(context, payload.put("month", month))
                selectedBill?.let { curBill ->
                    val billKey = payload.optString("bill_key")
                    if (billKey == curBill.optString("bill_key")) {
                        val newBill = JSONObject(curBill.toString())
                        if (payload.optString("action") == "link_account") {
                            if (payload.has("account_id") && !payload.isNull("account_id")) {
                                newBill.put("account_id", payload.optInt("account_id"))
                                newBill.put("account_name", payload.optString("account_name"))
                            } else {
                                newBill.remove("account_id")
                                newBill.remove("account_name")
                            }
                        }
                        selectedBill = newBill
                    }
                }
                refresh++
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                android.util.Log.w("Cashflow", "Update failed", error)
                AppToastManager.error(context.getString(R.string.cf_error), isLong = true)
            } finally {
                busy = false
            }
        }
    }

    val ledgerColors = LocalLedgerColors.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (showBackButton) ScaffoldDefaults.contentWindowInsets else WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .then(if (!showBackButton) Modifier.statusBarsPadding() else Modifier)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showBackButton) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cf_back), tint = MaterialTheme.colorScheme.onSurface) }
                }
                Text(stringResource(R.string.cfd_details_title), modifier = Modifier.weight(1f).padding(start = if (showBackButton) 4.dp else 8.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            }

            var analyticsMode by rememberSaveable { mutableIntStateOf(0) }
            val cashflowLabel = stringResource(R.string.analytics_tab_cashflow).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), "")
            val advisorLabel = stringResource(R.string.analytics_tab_advisor).replace(Regex("^[\\p{So}\\p{Sk}\\uFE0F\\s]+"), "")
            val analyticsTabs = listOf(
                Triple(0, Icons.Rounded.BarChart, cashflowLabel),
                Triple(1, Icons.Rounded.AutoAwesome, advisorLabel)
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .height(42.dp)
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                ) {
                    val tabWidth = maxWidth / analyticsTabs.size
                    val indicatorOffset by animateDpAsState(
                        targetValue = tabWidth * analyticsMode,
                        animationSpec = LedgerMotion.PillSpring,
                        label = "analyticsModeIndicatorOffset"
                    )
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 1.5.dp,
                        modifier = Modifier
                            .width(tabWidth)
                            .fillMaxHeight()
                            .offset(x = indicatorOffset)
                    ) {}

                    Row(modifier = Modifier.fillMaxSize()) {
                        analyticsTabs.forEach { (idx, tabIcon, label) ->
                            val selected = analyticsMode == idx
                            val iconTint by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primary else ledgerColors.textMuted,
                                animationSpec = tween(200),
                                label = "analyticsTabIconColor"
                            )
                            val textColor by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                animationSpec = tween(200),
                                label = "analyticsTabTextColor"
                            )
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(9.dp))
                                    .clickable { analyticsMode = idx }
                                    .padding(horizontal = 8.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = tabIcon,
                                        contentDescription = null,
                                        tint = iconTint,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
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
            }

            val mainListState = rememberLazyListState()

            fun switchToTab(tab: CashflowDashboardTab) {
                activeDetailTab = tab
            }

            Crossfade(
                targetState = analyticsMode,
                animationSpec = tween(LedgerMotion.DurationStandard),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                label = "analyticsModeCrossfade"
            ) { currentAnalyticsMode ->
            if (currentAnalyticsMode == 0) {
                LazyColumn(
                    state = mainListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)
                ) {
                    // 顶部总览与日期切换（作为统一列表的首项，自然跟随手指 120fps 惯性滑动，绝不卡顿）
                    item(key = "cashflow_header_controls") {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // 模式切换（按月查看 / 自定义区间）
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = !isCustomRange,
                                    onClick = { isCustomRange = false },
                                    label = { Text(stringResource(R.string.view_by_month)) },
                                    colors = cfFilterChipColors(),
                                    border = cfFilterChipBorder(!isCustomRange)
                                )
                                FilterChip(
                                    selected = isCustomRange,
                                    onClick = { isCustomRange = true },
                                    leadingIcon = {
                                        Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text(stringResource(R.string.view_by_custom_range)) },
                                    colors = cfFilterChipColors(),
                                    border = cfFilterChipBorder(isCustomRange)
                                )
                            }

                            Crossfade(
                                targetState = isCustomRange,
                                animationSpec = tween(LedgerMotion.DurationStandard),
                                label = "cashflowDateRangeMode"
                            ) { customRangeActive ->
                            if (!customRangeActive) {
                                Surface(
                                    Modifier.fillMaxWidth().height(42.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Row(Modifier.fillMaxSize().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { changeMonth(-1) }) { Icon(Icons.Default.ChevronLeft, stringResource(R.string.prev_month), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                                        AnimatedContent(
                                            targetState = month,
                                            transitionSpec = {
                                                LedgerMotion.periodLabelTransition(monthTransitionDir)
                                            },
                                            label = "monthLabelSlide"
                                        ) { targetMonth ->
                                            Text(formatDisplayMonth(targetMonth, context), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                        }
                                        IconButton(onClick = { changeMonth(1) }) { Icon(Icons.Default.ChevronRight, stringResource(R.string.next_month), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                                    }
                                }
                            } else {
                                Surface(
                                    Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                modifier = Modifier.weight(1f).clickable { pickStartDate() },
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                            ) {
                                                Row(
                                                    Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(Icons.Default.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                                                    Column {
                                                        Text(stringResource(R.string.start_date), fontSize = 9.sp, color = ledgerColors.textMuted)
                                                        Text(startDate, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                                    }
                                                }
                                            }

                                            Text(stringResource(R.string.to_date), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ledgerColors.textMuted, modifier = Modifier.padding(horizontal = 6.dp))

                                            Surface(
                                                modifier = Modifier.weight(1f).clickable { pickEndDate() },
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                            ) {
                                                Row(
                                                    Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(Icons.Default.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                                                    Column {
                                                        Text(stringResource(R.string.end_date), fontSize = 9.sp, color = ledgerColors.textMuted)
                                                        Text(endDate, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                                    }
                                                }
                                            }
                                        }

                                        // 快捷预设按钮行
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            val presets = listOf(
                                                stringResource(R.string.preset_this_month) to Pair("$initialMonth-01", todayStr),
                                                stringResource(R.string.preset_last_30_days) to Pair(shiftDays(todayStr, -30), todayStr),
                                                stringResource(R.string.preset_year_to_date) to Pair("${todayStr.substringBefore('-')}-01-01", todayStr),
                                                stringResource(R.string.preset_all_history) to Pair("2020-01-01", todayStr)
                                            )
                                            presets.forEach { (label, range) ->
                                                val isCur = startDate == range.first && endDate == range.second
                                                Surface(
                                                    modifier = Modifier.weight(1f).clickable {
                                                        startDate = range.first
                                                        endDate = range.second
                                                    },
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (isCur) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                                    border = if (isCur) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
                                                ) {
                                                    Text(
                                                        text = label,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (isCur) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        textAlign = TextAlign.Center,
                                                        modifier = Modifier.padding(vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            }

                            result?.data?.optJSONArray("currencies")?.let { codes ->
                                if (codes.length() > 1) {
                                    val currencyCodeList = remember(codes) { (0 until codes.length()).map { codes.getString(it) }.distinct() }
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(currencyCodeList, key = { it }) { code ->
                                            val isSelected = code == currency.ifEmpty { result?.data?.optString("currency") ?: "" }
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = {
                                                    val target = code
                                                    val cached = CashflowRepository.getCached(context, month, target)
                                                    result = cached
                                                    prevData = CashflowRepository.getCached(context, shiftMonth(month, -1), target)?.data
                                                    loading = true
                                                    failed = false
                                                    currency = target
                                                },
                                                label = { Text(code) },
                                                colors = cfFilterChipColors(),
                                                border = cfFilterChipBorder(isSelected)
                                            )
                                        }
                                    }
                                }
                            }

                            if (loading && result == null) {
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceVariant)
                            }
                            if (failed) {
                                Surface(shape = RoundedCornerShape(12.dp), color = ledgerColors.expenseBg, border = BorderStroke(1.dp, ledgerColors.expenseBorder), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(stringResource(R.string.cf_error), color = ledgerColors.expense, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.cfu_retry), color = MaterialTheme.colorScheme.primary) }
                                    }
                                }
                            }

                            result?.let { report ->
                                val data = report.data
                                val cur = data.optString("currency")
                                val incAmt = data.optDouble("income", 0.0)
                                val expAmt = data.optDouble("expense", 0.0)
                                val savAmt = data.optDouble("savings", 0.0)
                                val netAmt = if (data.has("net")) data.optDouble("net") else (incAmt - expAmt - savAmt)
                                val reservedAmt = data.optDouble("reserved", 0.0)
                                val availAmt = data.optDouble("available", netAmt - reservedAmt)
                                val isPositive = netAmt >= 0

                                // 突出呈现的总览卡片：总支出、储蓄总额、总收入与净结余
                                Surface(
                                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    shadowElevation = 0.5.dp
                                ) {
                                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (isCustomRange) stringResource(R.string.cf_overview_custom) else stringResource(R.string.cf_overview_month),
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = if (isCustomRange) "$startDate ~ $endDate" else formatDisplayMonth(month, context),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = if (savAmt > 0) stringResource(R.string.cf_net_savings_deducted) else stringResource(R.string.cf_net_balance),
                                                    fontSize = 11.sp,
                                                    color = ledgerColors.textMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                AnimatedAmountText(
                                                    amount = netAmt,
                                                    currency = cur,
                                                    fontSize = 24.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = if (isPositive) MaterialTheme.colorScheme.primary else ledgerColors.expense
                                                )
                                            }
                                            if (reservedAmt > 0) {
                                                Column(horizontalAlignment = Alignment.End) {
                                                    Text(
                                                        text = stringResource(R.string.cf_available),
                                                        fontSize = 11.sp,
                                                        color = ledgerColors.textMuted,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Spacer(Modifier.height(2.dp))
                                                    AnimatedAmountText(
                                                        amount = availAmt,
                                                        currency = cur,
                                                        fontSize = 15.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (availAmt >= 0) MaterialTheme.colorScheme.primary else ledgerColors.expense
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.cf_pending) + " " + formatMoney(cur, reservedAmt),
                                                        fontSize = 10.sp,
                                                        color = ledgerColors.warning
                                                    )
                                                }
                                            }
                                        }

                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Column(
                                                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable {
                                                    switchToTab(CashflowDashboardTab.EXPENSE)
                                                }.padding(vertical = 2.dp)
                                            ) {
                                                Text(stringResource(R.string.cf_total_expense), fontSize = 11.sp, color = ledgerColors.textMuted)
                                                Spacer(Modifier.height(2.dp))
                                                AnimatedAmountText(
                                                    amount = expAmt,
                                                    currency = cur,
                                                    prefix = "-",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = ledgerColors.expense
                                                )
                                            }
                                            Column(
                                                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable {
                                                    switchToTab(CashflowDashboardTab.SAVINGS)
                                                }.padding(vertical = 2.dp)
                                            ) {
                                                Text(stringResource(R.string.cf_total_savings), fontSize = 11.sp, color = ledgerColors.textMuted)
                                                Spacer(Modifier.height(2.dp))
                                                AnimatedAmountText(
                                                    amount = savAmt,
                                                    currency = cur,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = ledgerColors.warning
                                                )
                                            }
                                            Column(
                                                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable {
                                                    switchToTab(CashflowDashboardTab.INCOME)
                                                }.padding(vertical = 2.dp)
                                            ) {
                                                Text(stringResource(R.string.cf_total_income), fontSize = 11.sp, color = ledgerColors.textMuted)
                                                Spacer(Modifier.height(2.dp))
                                                AnimatedAmountText(
                                                    amount = incAmt,
                                                    currency = cur,
                                                    prefix = "+",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 吸顶的 Tab 切换条（平滑吸顶，点击即切，绝不与纵向滑动打架）
                    if (result != null) {
                        stickyHeader(key = "cashflow_sticky_tabs") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.background)
                                    .padding(vertical = 4.dp)
                            ) {
                                val labels = listOf(
                                    R.string.cf_tab_expense,
                                    R.string.cf_tab_calendar,
                                    R.string.cf_tab_income,
                                    R.string.cf_tab_savings,
                                    R.string.cf_tab_bills
                                )
                                val activeIdx = detailPages.indexOf(activeDetailTab).coerceAtLeast(0)
                                BoxWithConstraints(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .padding(3.dp)
                                ) {
                                    val tabWidth = maxWidth / detailPages.size
                                    val indicatorOffset by animateDpAsState(
                                        targetValue = tabWidth * activeIdx,
                                        animationSpec = LedgerMotion.PillSpring,
                                        label = "cashflowStickyTabOffset"
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(9.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        shadowElevation = 1.dp,
                                        modifier = Modifier
                                            .width(tabWidth)
                                            .fillMaxHeight()
                                            .offset(x = indicatorOffset)
                                    ) {}

                                    Row(modifier = Modifier.fillMaxSize()) {
                                        detailPages.forEachIndexed { index, tab ->
                                            val selected = activeDetailTab == tab
                                            val labelColor by animateColorAsState(
                                                targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                animationSpec = tween(180),
                                                label = "cashflowStickyTabColor"
                                            )
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight()
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .selectable(
                                                        selected = selected,
                                                        role = androidx.compose.ui.semantics.Role.Tab,
                                                        onClick = { switchToTab(tab) }
                                                    )
                                                    .padding(horizontal = 2.dp)
                                            ) {
                                                Text(
                                                    text = stringResource(labels.getOrElse(index) { R.string.cf_tab_expense }),
                                                    fontSize = 12.sp,
                                                    color = labelColor,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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
                    }

                    result?.let { report ->
                        val data = report.data
                        val cur = data.optString("currency")
                        val isOnline = !report.cached
                        val prev = prevData?.takeIf { it.optString("currency") == cur && it.optString("month") == shiftMonth(month, -1) }
                        val daily = dailyExpense(data, month)
                        val todayDay = todayDayIfCurrent(month)

                        when (activeDetailTab) {
                            // ================= 支出 =================
                            CashflowDashboardTab.EXPENSE -> {
                                item {
                                    val transfer = transferAmount(data)
                                    val isPlatformMode = expenseViewMode == 1
                                    BreakdownCard(
                                        title = stringResource(R.string.cfd_expense_title),
                                        totalLabel = if (includeTransfer) stringResource(R.string.cf_donut_center_expense) else stringResource(R.string.cfu_consumption),
                                        currency = cur,
                                        slices = if (isPlatformMode) expensePlatformSlices(data) else expenseSlices(data, includeTransfer),
                                        unitLabel = if (isPlatformMode) stringResource(R.string.cfu_platforms) else stringResource(R.string.cfu_categories),
                                        showIncomeShare = true,
                                        prevMap = if (isPlatformMode) emptyMap() else prevCategoryAmounts(prev),
                                        headerExtra = {
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    FilterChip(
                                                        selected = expenseViewMode == 0,
                                                        onClick = { expenseViewMode = 0 },
                                                        label = { Text(stringResource(R.string.cf_by_category)) },
                                                        colors = cfFilterChipColors(),
                                                        border = cfFilterChipBorder(expenseViewMode == 0)
                                                    )
                                                    FilterChip(
                                                        selected = expenseViewMode == 1,
                                                        onClick = { expenseViewMode = 1 },
                                                        label = { Text(stringResource(R.string.cf_by_platform)) },
                                                        colors = cfFilterChipColors(),
                                                        border = cfFilterChipBorder(expenseViewMode == 1)
                                                    )
                                                }
                                                if (!isPlatformMode && transfer > 0) {
                                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                                        Text(
                                                            stringResource(R.string.cfu_transfers) + " " + formatMoney(cur, transfer),
                                                            fontSize = 12.sp, color = ledgerColors.textMuted
                                                        )
                                                        FilterChip(
                                                            selected = includeTransfer,
                                                            onClick = { includeTransfer = !includeTransfer },
                                                            label = { Text(stringResource(R.string.cfu_include_transfers)) },
                                                            colors = cfFilterChipColors(),
                                                            border = cfFilterChipBorder(includeTransfer)
                                                        )
                                                    }
                                                }
                                            }
                                        },
                                        activeSelectionTitle = selection?.title,
                                        onItemClick = { selection = it }
                                    )
                                }
                                if (expenseViewMode == 1) {
                                    item {
                                        PlatformCashflowCard(data, cur, onItemClick = { selection = it })
                                    }
                                }
                                item {
                                    TextButton(onClick = { showCharts = !showCharts }, modifier = Modifier.fillMaxWidth()) {
                                        Text(stringResource(if (showCharts) R.string.cfu_hide_charts else R.string.cfu_show_charts))
                                    }
                                }
                                if (showCharts) item { DailySpendingCard(daily, cur, todayDay) }
                            }

                            // ================= 日历 (CALENDAR) =================
                            CashflowDashboardTab.CALENDAR -> {
                                val activeCalMonth = if (isCustomRange) selectedCalendarMonth else month.take(7)
                                val curIdx = if (isCustomRange) rangeMonths.indexOf(selectedCalendarMonth) else -1
                                val hasPrev = if (isCustomRange) curIdx > 0 else true
                                val hasNext = if (isCustomRange) (curIdx in 0 until rangeMonths.size - 1) else true

                                item {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                IconButton(
                                                    onClick = {
                                                        calendarSlideDir = -1
                                                        if (isCustomRange) {
                                                            if (curIdx > 0) {
                                                                selectedCalendarMonth = rangeMonths[curIdx - 1]
                                                                selectedDay = null
                                                            }
                                                        } else {
                                                            changeMonth(-1)
                                                            selectedDay = null
                                                        }
                                                    },
                                                    enabled = hasPrev,
                                                    modifier = Modifier.size(36.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.ChevronLeft,
                                                        contentDescription = stringResource(R.string.prev_month),
                                                        tint = if (hasPrev) MaterialTheme.colorScheme.primary else ledgerColors.textSubtle
                                                    )
                                                }

                                                AnimatedContent(
                                                    targetState = Triple(activeCalMonth, curIdx, rangeMonths.size),
                                                    transitionSpec = {
                                                        LedgerMotion.periodLabelTransition(calendarSlideDir)
                                                    },
                                                    label = "calendarMonthSlide"
                                                ) { (targetCalMonth, targetIdx, targetSize) ->
                                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                        Text(
                                                            text = formatDisplayMonth(targetCalMonth, context),
                                                            fontSize = 17.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                        if (isCustomRange && targetSize > 1 && targetIdx >= 0) {
                                                            Text(
                                                                text = stringResource(R.string.cal_range_month_progress, targetIdx + 1, targetSize),
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Medium,
                                                                color = ledgerColors.textMuted
                                                            )
                                                        }
                                                    }
                                                }

                                                IconButton(
                                                    onClick = {
                                                        calendarSlideDir = 1
                                                        if (isCustomRange) {
                                                            if (curIdx >= 0 && curIdx < rangeMonths.size - 1) {
                                                                selectedCalendarMonth = rangeMonths[curIdx + 1]
                                                                selectedDay = null
                                                            }
                                                        } else {
                                                            changeMonth(1)
                                                            selectedDay = null
                                                        }
                                                    },
                                                    enabled = hasNext,
                                                    modifier = Modifier.size(36.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.ChevronRight,
                                                        contentDescription = stringResource(R.string.next_month),
                                                        tint = if (hasNext) MaterialTheme.colorScheme.primary else ledgerColors.textSubtle
                                                    )
                                                }
                                            }

                                            if (isCustomRange && rangeMonths.size > 1) {
                                                val monthPillsListState = rememberLazyListState()
                                                LaunchedEffect(selectedCalendarMonth) {
                                                    val idx = rangeMonths.indexOf(selectedCalendarMonth)
                                                    if (idx >= 0) {
                                                        monthPillsListState.animateScrollToItem(idx)
                                                    }
                                                }
                                                LazyRow(
                                                    state = monthPillsListState,
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    items(rangeMonths, key = { it }) { m ->
                                                        val isSel = (m == selectedCalendarMonth)
                                                        Surface(
                                                            shape = RoundedCornerShape(16.dp),
                                                            color = if (isSel) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                                                            border = if (isSel) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                                            modifier = Modifier.clickable {
                                                                selectedCalendarMonth = m
                                                                selectedDay = null
                                                            }
                                                        ) {
                                                            Text(
                                                                text = formatDisplayMonth(m, context),
                                                                fontSize = 12.sp,
                                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                                                color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                item {
                                    val isCurrentMonth = activeCalMonth == todayCalMonth
                                    val passTodayDay = if (isCurrentMonth) todayCal.get(Calendar.DAY_OF_MONTH) else null
                                    MonthlyDailyCalendarCard(
                                        month = activeCalMonth,
                                        data = data,
                                        currency = cur,
                                        todayDay = passTodayDay,
                                        selectedDay = selectedDay,
                                        onSelectDay = { selectedDay = it },
                                        onItemClick = { selection = it },
                                        rangeStartDate = if (isCustomRange) startDate else null,
                                        rangeEndDate = if (isCustomRange) endDate else null
                                    )
                                }
                            }

                            // ================= 收入 =================
                            CashflowDashboardTab.OVERVIEW, CashflowDashboardTab.INCOME -> {
                                item {
                                    BreakdownCard(
                                        title = stringResource(R.string.cfd_income_title),
                                        totalLabel = stringResource(R.string.cf_donut_center_income),
                                        currency = cur,
                                        slices = incomeSlices(data),
                                        unitLabel = stringResource(R.string.cfu_platforms),
                                        headerExtra = {
                                            if (data.rows("income_platforms").any { it.optString("key").isBlank() }) {
                                                Text(stringResource(R.string.cfd_assign_accounts), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        },
                                        activeSelectionTitle = selection?.title,
                                        onItemClick = { selection = it }
                                    )
                                }
                                item {
                                    PlatformCashflowCard(data, cur, onItemClick = { selection = it })
                                }
                            }

                            // ================= 储蓄 =================
                            CashflowDashboardTab.SAVINGS -> {
                                val totalSavingsAmt = data.optDouble("savings", 0.0)
                                val incomeAmt = data.optDouble("income", 0.0)
                                val savingsRate = if (incomeAmt > 0) totalSavingsAmt / incomeAmt * 100.0 else 0.0
                                val hasSavings = totalSavingsAmt > 0 || data.rows("savings_categories").isNotEmpty() || data.rows("savings_platforms").isNotEmpty()

                                if (!hasSavings) {
                                    item {
                                        Surface(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                            shape = RoundedCornerShape(16.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                        ) {
                                            Column(
                                                modifier = Modifier.fillMaxWidth().padding(28.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.primaryContainer,
                                                    modifier = Modifier.size(54.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Savings,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(28.dp)
                                                        )
                                                    }
                                                }
                                                Spacer(Modifier.height(10.dp))
                                                Text(stringResource(R.string.cf_no_savings_in_period), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                                Spacer(Modifier.height(4.dp))
                                                Text(stringResource(R.string.cf_savings_empty_hint), fontSize = 12.sp, color = ledgerColors.textMuted, textAlign = TextAlign.Center)
                                            }
                                        }
                                    }
                                } else {
                                    item {
                                        val isPlatformMode = savingsViewMode == 1
                                        val slices = if (isPlatformMode) savingsPlatformSlices(data) else savingsSlices(data)
                                        BreakdownCard(
                                            title = stringResource(R.string.cf_savings_structure_title),
                                            totalLabel = stringResource(R.string.cf_total_savings),
                                            currency = cur,
                                            slices = slices,
                                            unitLabel = if (isPlatformMode) stringResource(R.string.cf_deposit_account) else stringResource(R.string.cf_savings_category),
                                            showIncomeShare = true,
                                            headerExtra = {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    FilterChip(
                                                        selected = savingsViewMode == 0,
                                                        onClick = { savingsViewMode = 0 },
                                                        label = { Text(stringResource(R.string.cf_by_category)) },
                                                        colors = cfFilterChipColors(),
                                                        border = cfFilterChipBorder(savingsViewMode == 0)
                                                    )
                                                    FilterChip(
                                                        selected = savingsViewMode == 1,
                                                        onClick = { savingsViewMode = 1 },
                                                        label = { Text(stringResource(R.string.cf_by_account)) },
                                                        colors = cfFilterChipColors(),
                                                        border = cfFilterChipBorder(savingsViewMode == 1)
                                                    )
                                                }
                                            },
                                            activeSelectionTitle = selection?.title,
                                            onItemClick = { selection = it }
                                        )
                                    }
                                    item {
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(14.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(stringResource(R.string.cf_savings_rate_label), fontSize = 12.sp, color = ledgerColors.textMuted)
                                                        Spacer(Modifier.height(2.dp))
                                                        Text(
                                                            String.format(Locale.getDefault(), "%.1f%%", savingsRate),
                                                            fontSize = 20.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                    Surface(
                                                        shape = RoundedCornerShape(8.dp),
                                                        color = if (savingsRate >= 20.0) ledgerColors.savingsBg else ledgerColors.warningBg
                                                    ) {
                                                        Text(
                                                            text = when {
                                                                savingsRate >= 40.0 -> stringResource(R.string.cf_savings_grade_excellent)
                                                                savingsRate >= 20.0 -> stringResource(R.string.cf_savings_grade_good)
                                                                savingsRate > 0.0 -> stringResource(R.string.cf_savings_grade_starting)
                                                                else -> stringResource(R.string.cf_savings_grade_pending)
                                                            },
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = if (savingsRate >= 20.0) ledgerColors.savings else ledgerColors.warning,
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                        )
                                                    }
                                                }
                                                val animatedSavingsRate = rememberAnimatedProgress(
                                                    target = (savingsRate / 100.0).toFloat(),
                                                    label = "cfSavingsRateBar"
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(7.dp)
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth(animatedSavingsRate)
                                                            .fillMaxHeight()
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(
                                                                if (savingsRate >= 20.0) ledgerColors.savings
                                                                else ledgerColors.warning
                                                            )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // ================= 账单 =================
                            CashflowDashboardTab.BILLS -> {
                                item {
                                    if (data.optDouble("income") > 0) Text(stringResource(R.string.cfd_fixed_share,
                                        formatPct(data.optDouble("planned") / data.optDouble("income") * 100)), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                                }
                                if (data.optBoolean("schedule_estimated")) item {
                                    Text(stringResource(R.string.cfd_schedule_hint), color = ledgerColors.warning, fontSize = 12.sp)
                                }
                                item { BillProgressHero(data) }

                                val overdue = data.rows("prior_overdue")
                                val bills = data.rows("bills")
                                val unpaid = bills.filter { it.optDouble("pending", 0.0) > 0.0 }
                                val settled = bills.filter { it.optDouble("pending", 0.0) <= 0.0 }
                                val pick: (JSONObject) -> Unit = { bill ->
                                    selectedBill = bill
                                    correctedAmount = bill.optString("amount")
                                }

                                item { BillGroup(stringResource(R.string.cf_prior), overdue, cur, true, !busy, pick) }
                                item { BillGroup(stringResource(R.string.cf_pending), unpaid, cur, false, !busy, pick) }
                                item { BillGroup(stringResource(R.string.cf_paid), settled, cur, false, !busy, pick) }

                                if (bills.isEmpty() && overdue.isEmpty()) {
                                    item {
                                        SectionCard(title = stringResource(R.string.cf_fixed)) {
                                            Text(stringResource(R.string.cf_empty), color = ledgerColors.textMuted)
                                        }
                                    }
                                }

                                val scheduled = data.rows("scheduled_transactions")
                                if (scheduled.isNotEmpty()) {
                                    item {
                                        SectionCard(title = stringResource(R.string.cf_scheduled)) {
                                            scheduled.forEach { tx ->
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(tx.optString("note").ifEmpty { "#" + tx.optInt("id") }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text(tx.optString("date") + " · " + formatMoney(cur, tx.optDouble("amount", 0.0)), fontSize = 11.sp, color = ledgerColors.textMuted)
                                                    }
                                                    FilledTonalButton(
                                                        enabled = isOnline && !busy,
                                                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.primary),
                                                        onClick = { update(JSONObject().put("action", "confirm").put("transaction_id", tx.optInt("id"))) }
                                                    ) { Text(stringResource(R.string.cf_confirm), fontSize = 12.sp) }
                                                }
                                            }
                                        }
                                    }
                                }

                                val confirmed = data.rows("confirmed_transactions")
                                if (confirmed.isNotEmpty()) {
                                    item {
                                        SectionCard(title = stringResource(R.string.cfu_confirmed)) {
                                            confirmed.forEach { tx ->
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text(tx.optString("note").ifEmpty { "#" + tx.optInt("id") }, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    TextButton(
                                                        enabled = isOnline && !busy,
                                                        onClick = { update(JSONObject().put("action", "confirm").put("transaction_id", tx.optInt("id")).put("undo", true)) }
                                                    ) { Text(stringResource(R.string.cf_undo_confirm), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary) }
                                                }
                                            }
                                        }
                                    }
                                }

                                val inactive = data.rows("inactive_bills")
                                if (inactive.isNotEmpty()) {
                                    item {
                                        SectionCard(title = stringResource(R.string.cf_inactive)) {
                                            inactive.forEach { bill ->
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text(bill.optString("title") + " · " + bill.optString("due_date"), fontSize = 13.sp, color = ledgerColors.textMuted, modifier = Modifier.weight(1f))
                                                    TextButton(enabled = isOnline && !busy, onClick = { update(JSONObject().put("action", "bill").put("bill_key", bill.optString("bill_key"))) }) {
                                                        Text(stringResource(R.string.cf_restore), color = MaterialTheme.colorScheme.primary)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    stringResource(R.string.cf_updated) + ": " + reportTime(data.optString("updated_at"), LocalContext.current.resources.configuration.locales[0]),
                                    fontSize = 11.sp, color = ledgerColors.textMuted
                                )
                            }
                        }
                        item { Spacer(Modifier.height(18.dp)) }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)
                ) {
                    if (advisorReport != null) {
                        item {
                            AiFinancialAdvisorCard(
                                report = advisorReport,
                                onRefresh = { refresh++ }
                            )
                        }
                    } else {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                                    Text(
                                        text = stringResource(R.string.analytics_advisor_loading),
                                        fontSize = 13.sp,
                                        color = ledgerColors.textMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    // ---------------- 交易明细 Bottom Sheet ----------------
    selection?.let { sel ->
        val cur = result?.data?.optString("currency") ?: ""
        val txs = result?.data?.rows("transactions")?.filter { it.optInt("id") in sel.ids } ?: emptyList()
        val inTxs = txs.filter { it.optString("type") == "income" }
        val outTxs = txs.filter { it.optString("type") != "income" }
        val inSum = inTxs.sumOf { it.optDouble("amount", 0.0) }
        val outSum = outTxs.sumOf { it.optDouble("amount", 0.0) }
        val net = inSum - outSum
        ModalBottomSheet(onDismissRequest = { selection = null }, containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(sel.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        Text(stringResource(R.string.cfu_tx_count, txs.size), fontSize = 12.sp, color = ledgerColors.textMuted)
                    }
                    if (inSum > 0 && outSum > 0) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                (if (net >= 0) "+" else "") + formatMoney(cur, net),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (net >= 0) ledgerColors.income else ledgerColors.expense
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("+" + formatMoney(cur, inSum), fontSize = 11.sp, color = ledgerColors.income, fontWeight = FontWeight.SemiBold)
                                Text("-" + formatMoney(cur, outSum), fontSize = 11.sp, color = ledgerColors.expense, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else if (inSum > 0) {
                        Text("+" + formatMoney(cur, inSum), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = ledgerColors.income)
                    } else {
                        Text("-" + formatMoney(cur, outSum), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = ledgerColors.expense)
                    }
                }
                if (txs.isEmpty()) {
                    Text(stringResource(R.string.cf_empty), fontSize = 13.sp, color = ledgerColors.textMuted)
                } else {
                    val sortedTxs = remember(txs) { txs.sortedByDescending { it.optDouble("amount", 0.0) } }
                    val maxTx = remember(sortedTxs) { sortedTxs.firstOrNull()?.optDouble("amount", 0.0) ?: 0.0 }
                    LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(sortedTxs, key = { idx, tx ->
                        val id = tx.optLong("id")
                        if (id > 0) "tx_$id" else "idx_${idx}_${tx.optString("date")}_${tx.optDouble("amount")}"
                    }) { _, tx ->
                            val isIncome = tx.optString("type") == "income"
                            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(tx.optString("note").ifEmpty { CategoryUiHelper.getLocalizedCategoryName(context, tx.optString("category")) }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                            Text(tx.optString("date"), fontSize = 11.sp, color = ledgerColors.textMuted)
                                        }
                                        Text(
                                            (if (isIncome) "+" else "-") + formatMoney(cur, tx.optDouble("amount", 0.0)),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isIncome) ledgerColors.income else ledgerColors.expense
                                        )
                                    }
                                    BarTrack(if (maxTx > 0) (tx.optDouble("amount", 0.0) / maxTx).toFloat() else 0f, if (isIncome) ledgerColors.income else ledgerColors.expense, height = 4.dp, track = MaterialTheme.colorScheme.surfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------------- 账单详情 Bottom Sheet ----------------
    selectedBill?.let { bill ->
        val billKey = bill.optString("bill_key")
        val cur = result?.data?.optString("currency") ?: ""
        val amount = bill.optDouble("amount", 0.0)
        val paid = bill.optDouble("paid", 0.0)
        val pending = bill.optDouble("pending", 0.0)

        ModalBottomSheet(onDismissRequest = { if (!busy) selectedBill = null }, containerColor = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(bill.optString("title"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.cfu_due) + bill.optString("due_date"), fontSize = 12.sp, color = ledgerColors.textMuted)
                                val accName = bill.optString("account_name")
                                if (accName.isNotBlank() && accName != "null") {
                                    Text("· $accName", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        Text(formatMoney(cur, amount), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
                    }
                    BillSegmentBar(paid, pending, amount)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.cf_paid) + " " + formatMoney(cur, paid), fontSize = 12.sp, color = ledgerColors.income, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.cf_pending) + " " + formatMoney(cur, pending), fontSize = 12.sp, color = ledgerColors.warning, fontWeight = FontWeight.SemiBold)
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                com.siangloh.ledger.util.CalendarHelper.addBillToCalendar(
                                    context = context,
                                    title = bill.optString("title"),
                                    amount = amount,
                                    currency = cur,
                                    dueDateStr = bill.optString("due_date"),
                                    accountName = bill.optString("account_name").takeIf { it != "null" && it.isNotBlank() }
                                )
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CalendarMonth,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.cf_add_to_calendar),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 扣款/支付账户选择 (Link to Account)
                val currentAccountId = if (bill.has("account_id") && !bill.isNull("account_id")) bill.optInt("account_id").takeIf { it > 0 } else null
                val currentAccountName = if (bill.has("account_name") && !bill.isNull("account_name")) bill.optString("account_name").takeIf { it != "null" && it.isNotBlank() } else null

                SheetSection(stringResource(R.string.sub_account_label)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val noneSelected = currentAccountId == null && currentAccountName == null
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (noneSelected) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable(!busy) {
                                update(
                                    JSONObject()
                                        .put("action", "link_account")
                                        .put("bill_key", billKey)
                                        .put("account_id", JSONObject.NULL)
                                        .put("account_name", JSONObject.NULL)
                                )
                            }
                        ) {
                            Text(
                                text = stringResource(R.string.sub_unbound_account),
                                fontSize = 11.sp,
                                fontWeight = if (noneSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (noneSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        availableAccounts.forEach { acc ->
                            val sel = (currentAccountId != null && currentAccountId == acc.id) ||
                                (currentAccountId == null && currentAccountName == acc.name)
                            val icon = when {
                                acc.name.contains("Touch") || acc.name.contains("TNG") -> "📱 "
                                acc.name.contains("卡") || acc.name.contains("Credit", ignoreCase = true) || acc.name.contains("Debit", ignoreCase = true) || acc.name.contains("Card", ignoreCase = true) || acc.name.contains("Kad", ignoreCase = true) -> "💳 "
                                acc.name.contains("现金") || acc.name.contains("Cash", ignoreCase = true) || acc.name.contains("Tunai", ignoreCase = true) -> "💵 "
                                else -> "🏦 "
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (sel) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable(!busy) {
                                    update(
                                        JSONObject()
                                            .put("action", "link_account")
                                            .put("bill_key", billKey)
                                            .put("account_id", acc.id)
                                            .put("account_name", acc.name)
                                    )
                                }
                            ) {
                                Text(
                                    text = "$icon${acc.name}",
                                    fontSize = 11.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                    color = if (sel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                if (failed) Text(stringResource(R.string.cf_error), color = ledgerColors.expense, fontSize = 13.sp)

                val linked = result?.data?.rows("payment_links")?.filter { it.optString("bill_key") == billKey } ?: emptyList()
                val linkedTxIds = linked.map { it.optLong("transaction_id") }.toSet()

                val allExpenses = (result?.data?.rows("candidate_expenses") ?: emptyList()) +
                    (result?.data?.rows("transactions") ?: emptyList()) +
                    (result?.data?.rows("scheduled_transactions") ?: emptyList())

                if (linked.isNotEmpty()) {
                    SheetSection(stringResource(R.string.cfu_linked)) {
                        linked.forEach { link ->
                            val txId = link.optLong("transaction_id")
                            val tx = allExpenses.find { it.optLong("id") == txId }
                            val labelText = if (tx != null) {
                                "${tx.optString("date")} · ${tx.optString("note").ifEmpty { CategoryUiHelper.getLocalizedCategoryName(context, tx.optString("category")) }}"
                            } else {
                                "#$txId"
                            }
                            val subText = if (tx != null) formatMoney(cur, tx.optDouble("amount", 0.0)) else null
                            SheetActionRow(
                                text = labelText,
                                sub = subText,
                                action = stringResource(R.string.cf_unlink),
                                enabled = !busy
                            ) {
                                update(JSONObject().put("bill_key", billKey).put("transaction_id", txId).put("unlink", true))
                            }
                        }
                    }
                }

                val candidateExpenses = allExpenses
                    .filter { it.optString("type") == "expense" && !linkedTxIds.contains(it.optLong("id")) }
                    .distinctBy { it.optLong("id") }

                if (candidateExpenses.isNotEmpty()) {
                    SheetSection(stringResource(R.string.cf_link)) {
                        candidateExpenses.take(20).forEach { tx ->
                            val txId = tx.optLong("id")
                            SheetActionRow(
                                text = tx.optString("date") + " · " + tx.optString("note").ifEmpty { CategoryUiHelper.getLocalizedCategoryName(context, tx.optString("category")) },
                                sub = formatMoney(cur, tx.optDouble("amount", 0.0)),
                                action = stringResource(R.string.cf_link),
                                enabled = !busy
                            ) {
                                update(JSONObject().put("bill_key", billKey).put("transaction_id", txId))
                            }
                        }
                    }
                }

                val candidateRefunds = (result?.data?.rows("transactions") ?: emptyList()).filter {
                    it.optString("type") == "income" && it.optDouble("amount") > 0 && !linkedTxIds.contains(it.optLong("id"))
                }
                if (candidateRefunds.isNotEmpty()) {
                    SheetSection(stringResource(R.string.cf_refund)) {
                        candidateRefunds.take(20).forEach { tx ->
                            val txId = tx.optLong("id")
                            SheetActionRow(
                                text = tx.optString("date") + " · " + tx.optString("note").ifEmpty { "#$txId" },
                                sub = formatMoney(cur, tx.optDouble("amount", 0.0)),
                                action = stringResource(R.string.cf_link),
                                enabled = !busy
                            ) {
                                update(JSONObject().put("bill_key", billKey).put("transaction_id", txId).put("refund", true))
                            }
                        }
                    }
                }

                SheetSection(stringResource(R.string.cf_edit_amount)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = correctedAmount,
                            onValueChange = { correctedAmount = it },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            colors = ledgerInputColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                        )
                        Button(
                            enabled = !busy && correctedAmount.toDoubleOrNull()?.let { it >= 0 && it.isFinite() } == true,
                            colors = ButtonDefaults.buttonColors(containerColor = ledgerColors.brandSolid, contentColor = Color.White),
                            onClick = { update(JSONObject().put("action", "bill").put("bill_key", billKey).put("amount", correctedAmount)) }
                        ) { Text(stringResource(R.string.cfu_save)) }
                    }
                }

                val others = result?.data?.rows("bills")?.filter { it.optString("bill_key") != billKey } ?: emptyList()
                if (others.isNotEmpty()) {
                    SheetSection(stringResource(R.string.cf_duplicate)) {
                        others.forEach { other ->
                            SheetActionRow(text = other.optString("title") + " · " + other.optString("due_date"), action = stringResource(R.string.cfu_mark), enabled = !busy) {
                                update(JSONObject().put("action", "bill").put("bill_key", billKey).put("duplicate_of", other.optString("bill_key")))
                            }
                        }
                    }
                }

                OutlinedButton(
                    enabled = !busy,
                    onClick = { update(JSONObject().put("action", "bill").put("bill_key", billKey).put("cancelled", true)) },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ledgerColors.expense),
                    border = BorderStroke(1.dp, ledgerColors.expenseBorder),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) { Text(stringResource(R.string.cf_cancel)) }
            }
        }
    }
}

@Composable
private fun SheetSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LocalLedgerColors.current.textMuted)
        content()
    }
}

@Composable
private fun SheetActionRow(text: String, action: String, enabled: Boolean, sub: String? = null, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sub != null) Text(sub, fontSize = 11.sp, color = LocalLedgerColors.current.textMuted)
            }
            TextButton(enabled = enabled, onClick = onClick) { Text(action, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary) }
        }
    }
}