package com.siangloh.ledger.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.core.format.formatMoney
import com.siangloh.ledger.core.format.todayDateString
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.SavingsGoal
import com.siangloh.ledger.data.SavingsGoalStore
import com.siangloh.ledger.data.SharedLedgerEngine
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.PlatformBackHandler
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedAnimatedAmountText
import com.siangloh.ledger.ui.components.rememberAnimatedProgress
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.theme.ExpenseRed
import com.siangloh.ledger.ui.theme.LocalLedgerExtraColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

private val GoalEmojiOptions = listOf("🎯", "🏠", "✈️", "🚗", "💍", "📱", "🎓", "🛡️", "🏦", "🎁")

private data class SavingsGoalsCopy(
    val pageTitle: String,
    val totalSavedLabel: String,
    val totalTargetFmt: String,
    val goalCountFmt: String,
    val addGoalBtn: String,
    val emptyTitle: String,
    val emptySubtitle: String,
    val savedOfFmt: String,
    val remainingFmt: String,
    val completedBadge: String,
    val deadlineFmt: String,
    val depositBtn: String,
    val withdrawBtn: String,
    val depositDialogTitleFmt: String,
    val withdrawDialogTitleFmt: String,
    val depositAmountLabel: String,
    val withdrawAmountLabel: String,
    val depositRecordSwitch: String,
    val withdrawRecordSwitch: String,
    val depositNotePrefix: String,
    val withdrawNotePrefix: String,
    val depositSuccessFmt: String,
    val withdrawSuccessFmt: String,
    val addGoalDialogTitle: String,
    val editGoalDialogTitle: String,
    val goalNameLabel: String,
    val goalTargetLabel: String,
    val goalInitialLabel: String,
    val goalEmojiLabel: String,
    val goalDeadlineLabel: String,
    val enterGoalName: String,
    val enterValidTarget: String,
    val invalidDeadline: String,
    val goalSavedToast: String,
    val deleteGoalTitle: String,
    val deleteGoalConfirmFmt: String,
    val goalDeletedToast: String
)

private fun savingsGoalsCopyFor(lang: String): SavingsGoalsCopy = when (lang) {
    "en" -> SavingsGoalsCopy(
        pageTitle = "Savings Goals",
        totalSavedLabel = "Total Saved",
        totalTargetFmt = "Target RM %s",
        goalCountFmt = "%d active goal(s)",
        addGoalBtn = "New Goal",
        emptyTitle = "No savings goals yet",
        emptySubtitle = "Create a goal for your emergency fund, travel, or big purchase.",
        savedOfFmt = "RM %s / RM %s",
        remainingFmt = "RM %s to go",
        completedBadge = "Reached",
        deadlineFmt = "By %s",
        depositBtn = "Deposit",
        withdrawBtn = "Withdraw",
        depositDialogTitleFmt = "Deposit to %s",
        withdrawDialogTitleFmt = "Withdraw from %s",
        depositAmountLabel = "Deposit Amount (RM)",
        withdrawAmountLabel = "Withdraw Amount (RM)",
        depositRecordSwitch = "Also record in monthly savings",
        withdrawRecordSwitch = "Also record as expense from savings",
        depositNotePrefix = "Savings deposit: ",
        withdrawNotePrefix = "Savings withdrawal: ",
        depositSuccessFmt = "Deposited RM %s",
        withdrawSuccessFmt = "Withdrew RM %s",
        addGoalDialogTitle = "New Savings Goal",
        editGoalDialogTitle = "Edit Savings Goal",
        goalNameLabel = "Goal Name",
        goalTargetLabel = "Target Amount (RM)",
        goalInitialLabel = "Already Saved (RM)",
        goalEmojiLabel = "Icon",
        goalDeadlineLabel = "Target Date (Optional, YYYY-MM-DD)",
        enterGoalName = "Please enter a goal name",
        enterValidTarget = "Please enter a target amount greater than 0",
        invalidDeadline = "Please use YYYY-MM-DD format for the target date",
        goalSavedToast = "Savings goal saved",
        deleteGoalTitle = "Delete Savings Goal",
        deleteGoalConfirmFmt = "Delete \"%s\"? Past ledger transactions will be kept.",
        goalDeletedToast = "Savings goal deleted"
    )
    "ms" -> SavingsGoalsCopy(
        pageTitle = "Matlamat Simpanan",
        totalSavedLabel = "Jumlah Disimpan",
        totalTargetFmt = "Sasaran RM %s",
        goalCountFmt = "%d matlamat aktif",
        addGoalBtn = "Matlamat Baharu",
        emptyTitle = "Tiada matlamat simpanan lagi",
        emptySubtitle = "Cipta matlamat untuk dana kecemasan, percutian atau pembelian impian.",
        savedOfFmt = "RM %s / RM %s",
        remainingFmt = "Baki RM %s",
        completedBadge = "Tercapai",
        deadlineFmt = "Sebelum %s",
        depositBtn = "Simpan",
        withdrawBtn = "Keluarkan",
        depositDialogTitleFmt = "Simpan ke %s",
        withdrawDialogTitleFmt = "Keluarkan daripada %s",
        depositAmountLabel = "Jumlah Simpanan (RM)",
        withdrawAmountLabel = "Jumlah Pengeluaran (RM)",
        depositRecordSwitch = "Rekod juga dalam simpanan bulanan",
        withdrawRecordSwitch = "Rekod juga sebagai belanja daripada simpanan",
        depositNotePrefix = "Simpanan matlamat: ",
        withdrawNotePrefix = "Pengeluaran matlamat: ",
        depositSuccessFmt = "Disimpan RM %s",
        withdrawSuccessFmt = "Dikeluarkan RM %s",
        addGoalDialogTitle = "Matlamat Simpanan Baharu",
        editGoalDialogTitle = "Sunting Matlamat Simpanan",
        goalNameLabel = "Nama Matlamat",
        goalTargetLabel = "Jumlah Sasaran (RM)",
        goalInitialLabel = "Telah Disimpan (RM)",
        goalEmojiLabel = "Ikon",
        goalDeadlineLabel = "Tarikh Sasaran (Pilihan, YYYY-MM-DD)",
        enterGoalName = "Sila masukkan nama matlamat",
        enterValidTarget = "Sila masukkan jumlah sasaran lebih daripada 0",
        invalidDeadline = "Sila gunakan format YYYY-MM-DD untuk tarikh sasaran",
        goalSavedToast = "Matlamat simpanan disimpan",
        deleteGoalTitle = "Padam Matlamat Simpanan",
        deleteGoalConfirmFmt = "Padam \"%s\"? Rekod transaksi lepas akan dikekalkan.",
        goalDeletedToast = "Matlamat simpanan dipadamkan"
    )
    else -> SavingsGoalsCopy(
        pageTitle = "储蓄目标罐",
        totalSavedLabel = "累计已存",
        totalTargetFmt = "总目标 RM %s",
        goalCountFmt = "共 %d 个专项目标",
        addGoalBtn = "新建目标",
        emptyTitle = "暂无储蓄目标",
        emptySubtitle = "为应急基金、旅行计划或心愿清单创建一个专属储蓄罐吧。",
        savedOfFmt = "已存 RM %s / 目标 RM %s",
        remainingFmt = "还差 RM %s",
        completedBadge = "已达成",
        deadlineFmt = "目标日期 %s",
        depositBtn = "存入",
        withdrawBtn = "动用",
        depositDialogTitleFmt = "存入「%s」",
        withdrawDialogTitleFmt = "动用「%s」",
        depositAmountLabel = "存入金额 (RM)",
        withdrawAmountLabel = "动用金额 (RM)",
        depositRecordSwitch = "同时记入本月储蓄账单",
        withdrawRecordSwitch = "同时记为动用储蓄支出",
        depositNotePrefix = "专项储蓄存入：",
        withdrawNotePrefix = "动用专项储蓄：",
        depositSuccessFmt = "已存入 RM %s",
        withdrawSuccessFmt = "已动用 RM %s",
        addGoalDialogTitle = "新建储蓄目标",
        editGoalDialogTitle = "编辑储蓄目标",
        goalNameLabel = "目标名称",
        goalTargetLabel = "目标金额 (RM)",
        goalInitialLabel = "已存金额 (RM)",
        goalEmojiLabel = "选择图标",
        goalDeadlineLabel = "目标日期（选填，YYYY-MM-DD）",
        enterGoalName = "请输入目标名称",
        enterValidTarget = "请输入大于 0 的目标金额",
        invalidDeadline = "目标日期格式请使用 YYYY-MM-DD",
        goalSavedToast = "储蓄目标已保存",
        deleteGoalTitle = "删除储蓄目标",
        deleteGoalConfirmFmt = "确定删除「%s」吗？历史账单记录将会保留。",
        goalDeletedToast = "储蓄目标已删除"
    )
}

@Composable
fun SharedSavingsGoalsScreen(
    dataRevision: Int,
    onDataChanged: () -> Unit,
    onBack: () -> Unit
) {
    PlatformBackHandler(enabled = true, onBack = onBack)

    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    val currentLang by LocaleStateHolder.language.collectAsState()
    val s = remember(currentLang) { SharedStrings.forLanguage(currentLang) }
    val copy = remember(currentLang) { savingsGoalsCopyFor(currentLang) }

    var reloadTick by remember { mutableIntStateOf(0) }
    var goals by remember { mutableStateOf<List<SavingsGoal>>(emptyList()) }
    var defaultAccountId by remember { mutableStateOf<Int?>(null) }

    var showEditorDialog by remember { mutableStateOf(false) }
    var editingGoal by remember { mutableStateOf<SavingsGoal?>(null) }
    var depositTarget by remember { mutableStateOf<SavingsGoal?>(null) }
    var withdrawTarget by remember { mutableStateOf<SavingsGoal?>(null) }
    var deleteTarget by remember { mutableStateOf<SavingsGoal?>(null) }

    LaunchedEffect(dataRevision, reloadTick) {
        try {
            val (loadedGoals, resolvedAccId) = withContext(Dispatchers.IO) {
                val g = SavingsGoalStore.getAll()
                val allAccounts = AppDatabase.getInstance().localAccountDao().getAll()
                val accId = allAccounts.firstOrNull { it.type != "credit_card" }?.id
                    ?: allAccounts.firstOrNull()?.id
                g to accId
            }
            goals = loadedGoals
            defaultAccountId = resolvedAccId
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("SharedSavingsGoalsScreen load error: ${e.message}")
        }
    }

    val totalSaved = remember(goals) { goals.sumOf { it.currentAmount } }
    val totalTarget = remember(goals) { goals.sumOf { it.targetAmount } }
    val overallRatio = remember(totalSaved, totalTarget) {
        if (totalTarget > 0.0) (totalSaved / totalTarget).coerceIn(0.0, 1.0) else 0.0
    }
    val overallPct = remember(overallRatio) {
        formatMoney(overallRatio * 100.0, decimals = 0, grouping = false)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .testTag("savings_goals_screen")
    ) {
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
                        modifier = Modifier.testTag("savings_goals_back")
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
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.3f)),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .testTag("savings_goals_add_btn")
                            .clickable {
                                editingGoal = null
                                showEditorDialog = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = copy.addGoalBtn,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.primary
                            )
                        }
                    }
                }
                HorizontalDivider(color = colorScheme.outline)
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Summary Card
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
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = copy.totalSavedLabel,
                                fontSize = 13.sp,
                                color = extraColors.onHeroTeal.copy(alpha = 0.85f),
                                fontWeight = FontWeight.Medium
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = extraColors.onHeroTeal.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = "$overallPct%",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = extraColors.onHeroTeal,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                        }

                        SharedAnimatedAmountText(
                            text = "RM ${formatMoney(totalSaved)}",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = extraColors.onHeroTeal
                        )

                        val animatedOverallRatio = rememberAnimatedProgress(
                            target = overallRatio.toFloat(),
                            label = "savings_overall_progress"
                        )
                        LinearProgressIndicator(
                            progress = { animatedOverallRatio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = extraColors.onHeroTeal,
                            trackColor = extraColors.onHeroTeal.copy(alpha = 0.25f),
                            strokeCap = StrokeCap.Round
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = SharedStrings.format1(copy.totalTargetFmt, formatMoney(totalTarget)),
                                fontSize = 12.sp,
                                color = extraColors.onHeroTeal.copy(alpha = 0.9f)
                            )
                            Text(
                                text = SharedStrings.format1(copy.goalCountFmt, goals.size),
                                fontSize = 12.sp,
                                color = extraColors.onHeroTeal.copy(alpha = 0.9f)
                            )
                        }
                    }
                }
            }

            if (goals.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                        border = BorderStroke(1.dp, colorScheme.outline),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Savings,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Text(
                                text = copy.emptyTitle,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface
                            )
                            Text(
                                text = copy.emptySubtitle,
                                fontSize = 13.sp,
                                color = extraColors.subtleText
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = {
                                    editingGoal = null
                                    showEditorDialog = true
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = extraColors.heroTealContainer,
                                    contentColor = extraColors.onHeroTeal
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(copy.addGoalBtn, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else {
                items(goals, key = { it.id }) { goal ->
                    val prog = SavingsGoalStore.progress(goal)
                    val pctText = if (prog.isCompleted) {
                        copy.completedBadge
                    } else {
                        "${formatMoney(prog.ratio * 100.0, decimals = 0, grouping = false)}%"
                    }
                    val accentColor = if (prog.isCompleted) extraColors.income else colorScheme.primary
                    val badgeBg = if (prog.isCompleted) extraColors.incomeContainer else colorScheme.primaryContainer

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                        border = BorderStroke(1.dp, colorScheme.outline),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(badgeBg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(text = goal.emoji, fontSize = 20.sp)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = goal.name,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (goal.deadline.isNotBlank()) {
                                        Text(
                                            text = SharedStrings.format1(copy.deadlineFmt, goal.deadline),
                                            fontSize = 11.sp,
                                            color = extraColors.subtleText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = badgeBg
                                ) {
                                    Text(
                                        text = pctText,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = accentColor,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        editingGoal = goal
                                        showEditorDialog = true
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = null,
                                        tint = extraColors.subtleText,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { deleteTarget = goal },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = s.delete,
                                        tint = extraColors.subtleText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            val animatedGoalRatio = rememberAnimatedProgress(
                                target = prog.ratio.toFloat(),
                                label = "savings_goal_${goal.id}"
                            )
                            LinearProgressIndicator(
                                progress = { animatedGoalRatio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = accentColor,
                                trackColor = colorScheme.surfaceVariant,
                                strokeCap = StrokeCap.Round
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = SharedStrings.format2(
                                        copy.savedOfFmt,
                                        formatMoney(goal.currentAmount),
                                        formatMoney(goal.targetAmount)
                                    ),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (prog.isCompleted) {
                                        copy.completedBadge
                                    } else {
                                        SharedStrings.format1(copy.remainingFmt, formatMoney(prog.remaining))
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (prog.isCompleted) extraColors.income else extraColors.subtleText
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { depositTarget = goal },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = extraColors.heroTealContainer,
                                        contentColor = extraColors.onHeroTeal
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = copy.depositBtn,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                OutlinedButton(
                                    onClick = { withdrawTarget = goal },
                                    enabled = goal.currentAmount > 0.0,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, colorScheme.outline),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colorScheme.onSurfaceVariant),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = copy.withdrawBtn,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (showEditorDialog) {
        GoalEditorDialog(
            initialGoal = editingGoal,
            copy = copy,
            cancelLabel = s.cancel,
            saveLabel = s.save,
            onDismiss = { showEditorDialog = false },
            onSave = { goalToSave ->
                SavingsGoalStore.upsert(goalToSave)
                showEditorDialog = false
                reloadTick++
                onDataChanged()
                showPlatformToast(copy.goalSavedToast)
            }
        )
    }

    val activeDeposit = depositTarget
    if (activeDeposit != null) {
        GoalTransferDialog(
            title = SharedStrings.format1(copy.depositDialogTitleFmt, activeDeposit.name),
            amountLabel = copy.depositAmountLabel,
            switchLabel = copy.depositRecordSwitch,
            noteLabel = s.noteLabel,
            confirmLabel = copy.depositBtn,
            cancelLabel = s.cancel,
            confirmColor = extraColors.heroTealContainer,
            accentColor = colorScheme.primary,
            invalidAmountMsg = s.enterAmountGtZero,
            onDismiss = { depositTarget = null },
            onConfirm = { amount, note, recordInLedger ->
                depositTarget = null
                if (recordInLedger) {
                    scope.launch {
                        try {
                            SharedLedgerEngine.recordTransaction(
                                date = todayDateString(),
                                type = "savings",
                                category = activeDeposit.name,
                                amount = amount,
                                note = note.ifBlank { "${copy.depositNotePrefix}${activeDeposit.name}" },
                                accountId = defaultAccountId,
                                source = "savings_goal"
                            )
                            SavingsGoalStore.adjustAmount(activeDeposit.id, amount)
                            reloadTick++
                            onDataChanged()
                            showPlatformToast(
                                SharedStrings.format1(copy.depositSuccessFmt, formatMoney(amount))
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            println("SavingsGoal deposit ledger record failed: ${e.message}")
                            showPlatformToast(s.saveFailed)
                        }
                    }
                } else {
                    SavingsGoalStore.adjustAmount(activeDeposit.id, amount)
                    reloadTick++
                    onDataChanged()
                    showPlatformToast(
                        SharedStrings.format1(copy.depositSuccessFmt, formatMoney(amount))
                    )
                }
            }
        )
    }

    val activeWithdraw = withdrawTarget
    if (activeWithdraw != null) {
        GoalTransferDialog(
            title = SharedStrings.format1(copy.withdrawDialogTitleFmt, activeWithdraw.name),
            amountLabel = copy.withdrawAmountLabel,
            switchLabel = copy.withdrawRecordSwitch,
            noteLabel = s.noteLabel,
            confirmLabel = copy.withdrawBtn,
            cancelLabel = s.cancel,
            confirmColor = ExpenseRed,
            accentColor = extraColors.expense,
            invalidAmountMsg = s.enterAmountGtZero,
            onDismiss = { withdrawTarget = null },
            onConfirm = { amount, note, recordInLedger ->
                val actualWithdraw = amount.coerceAtMost(activeWithdraw.currentAmount)
                withdrawTarget = null
                if (actualWithdraw > 0.0) {
                    if (recordInLedger) {
                        scope.launch {
                            try {
                                SharedLedgerEngine.recordTransaction(
                                    date = todayDateString(),
                                    type = "expense",
                                    category = activeWithdraw.name,
                                    amount = actualWithdraw,
                                    tags = SharedLedgerEngine.SAVINGS_DEDUCT_TAG,
                                    note = note.ifBlank { "${copy.withdrawNotePrefix}${activeWithdraw.name}" },
                                    accountId = defaultAccountId,
                                    source = "savings_goal"
                                )
                                SavingsGoalStore.adjustAmount(activeWithdraw.id, -actualWithdraw)
                                reloadTick++
                                onDataChanged()
                                showPlatformToast(
                                    SharedStrings.format1(copy.withdrawSuccessFmt, formatMoney(actualWithdraw))
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("SavingsGoal withdraw ledger record failed: ${e.message}")
                                showPlatformToast(s.saveFailed)
                            }
                        }
                    } else {
                        SavingsGoalStore.adjustAmount(activeWithdraw.id, -actualWithdraw)
                        reloadTick++
                        onDataChanged()
                        showPlatformToast(
                            SharedStrings.format1(copy.withdrawSuccessFmt, formatMoney(actualWithdraw))
                        )
                    }
                }
            }
        )
    }

    val pendingDelete = deleteTarget
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = colorScheme.surface,
            title = {
                Text(
                    text = copy.deleteGoalTitle,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = SharedStrings.format1(copy.deleteGoalConfirmFmt, pendingDelete.name),
                    fontSize = 14.sp,
                    color = colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        SavingsGoalStore.delete(pendingDelete.id)
                        deleteTarget = null
                        reloadTick++
                        onDataChanged()
                        showPlatformToast(copy.goalDeletedToast)
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ExpenseRed,
                        contentColor = Color.White
                    )
                ) {
                    Text(s.delete, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}

@Composable
private fun GoalEditorDialog(
    initialGoal: SavingsGoal?,
    copy: SavingsGoalsCopy,
    cancelLabel: String,
    saveLabel: String,
    onDismiss: () -> Unit,
    onSave: (SavingsGoal) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    var name by remember(initialGoal) { mutableStateOf(initialGoal?.name ?: "") }
    var targetInput by remember(initialGoal) {
        mutableStateOf(
            if (initialGoal != null && initialGoal.targetAmount > 0.0) {
                formatMoney(initialGoal.targetAmount, decimals = 2, grouping = false)
            } else {
                ""
            }
        )
    }
    var currentInput by remember(initialGoal) {
        mutableStateOf(
            if (initialGoal != null && initialGoal.currentAmount > 0.0) {
                formatMoney(initialGoal.currentAmount, decimals = 2, grouping = false)
            } else {
                ""
            }
        )
    }
    var selectedEmoji by remember(initialGoal) { mutableStateOf(initialGoal?.emoji ?: "🎯") }
    var deadline by remember(initialGoal) { mutableStateOf(initialGoal?.deadline ?: "") }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colorScheme.primary,
        unfocusedBorderColor = colorScheme.outline,
        focusedLabelColor = colorScheme.primary,
        unfocusedLabelColor = extraColors.subtleText,
        focusedTextColor = colorScheme.onSurface,
        unfocusedTextColor = colorScheme.onSurface,
        cursorColor = colorScheme.primary
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colorScheme.surface,
        title = {
            Text(
                text = if (initialGoal == null) copy.addGoalDialogTitle else copy.editGoalDialogTitle,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = copy.goalEmojiLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GoalEmojiOptions.forEach { emoji ->
                        val selected = emoji == selectedEmoji
                        Surface(
                            shape = CircleShape,
                            color = if (selected) colorScheme.primaryContainer else colorScheme.surfaceVariant,
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) colorScheme.primary else colorScheme.outline
                            ),
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable { selectedEmoji = emoji }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(text = emoji, fontSize = 18.sp)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(copy.goalNameLabel) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = targetInput,
                    onValueChange = { targetInput = it },
                    label = { Text(copy.goalTargetLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = currentInput,
                    onValueChange = { currentInput = it },
                    label = { Text(copy.goalInitialLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = deadline,
                    onValueChange = { deadline = it },
                    label = { Text(copy.goalDeadlineLabel) },
                    placeholder = { Text("2026-12-31", color = extraColors.subtleText) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim()
                    if (cleanName.isBlank()) {
                        showPlatformToast(copy.enterGoalName)
                        return@Button
                    }
                    val target = targetInput.trim().toDoubleOrNull()
                    if (target == null || !target.isFinite() || target <= 0.0) {
                        showPlatformToast(copy.enterValidTarget)
                        return@Button
                    }
                    val current = currentInput.trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    val cleanDeadline = deadline.trim()
                    if (cleanDeadline.isNotEmpty()) {
                        val parsedDate = try {
                            LocalDate.parse(cleanDeadline)
                        } catch (e: Exception) {
                            println("SavingsGoal invalid deadline '$cleanDeadline': ${e.message}")
                            null
                        }
                        if (parsedDate == null) {
                            showPlatformToast(copy.invalidDeadline)
                            return@Button
                        }
                    }
                    onSave(
                        SavingsGoal(
                            id = initialGoal?.id ?: "",
                            name = cleanName,
                            targetAmount = target,
                            currentAmount = current,
                            emoji = selectedEmoji,
                            deadline = cleanDeadline,
                            createdAt = initialGoal?.createdAt ?: todayDateString()
                        )
                    )
                },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extraColors.heroTealContainer,
                    contentColor = extraColors.onHeroTeal
                )
            ) {
                Text(saveLabel, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(cancelLabel, color = colorScheme.onSurfaceVariant)
            }
        }
    )
}

@Composable
private fun GoalTransferDialog(
    title: String,
    amountLabel: String,
    switchLabel: String,
    noteLabel: String,
    confirmLabel: String,
    cancelLabel: String,
    confirmColor: Color,
    accentColor: Color = confirmColor,
    invalidAmountMsg: String,
    onDismiss: () -> Unit,
    onConfirm: (amount: Double, note: String, recordInLedger: Boolean) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    var amountInput by remember { mutableStateOf("") }
    var noteInput by remember { mutableStateOf("") }
    var recordInLedger by remember { mutableStateOf(true) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = accentColor,
        unfocusedBorderColor = colorScheme.outline,
        focusedLabelColor = accentColor,
        unfocusedLabelColor = extraColors.subtleText,
        focusedTextColor = colorScheme.onSurface,
        unfocusedTextColor = colorScheme.onSurface,
        cursorColor = accentColor
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colorScheme.surface,
        title = {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text(amountLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text(noteLabel) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = switchLabel,
                        fontSize = 13.sp,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Switch(
                        checked = recordInLedger,
                        onCheckedChange = { recordInLedger = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colorScheme.onPrimary,
                            checkedTrackColor = colorScheme.primary,
                            uncheckedThumbColor = colorScheme.onSurfaceVariant,
                            uncheckedTrackColor = colorScheme.surfaceVariant,
                            uncheckedBorderColor = colorScheme.outline
                        )
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = amountInput.trim().toDoubleOrNull()
                    if (amount == null || !amount.isFinite() || amount <= 0.0) {
                        showPlatformToast(invalidAmountMsg)
                        return@Button
                    }
                    onConfirm(amount, noteInput.trim(), recordInLedger)
                },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = confirmColor,
                    contentColor = Color.White
                )
            ) {
                Text(confirmLabel, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(cancelLabel, color = colorScheme.onSurfaceVariant)
            }
        }
    )
}
