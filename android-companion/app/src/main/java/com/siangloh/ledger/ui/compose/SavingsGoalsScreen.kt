package com.siangloh.ledger.ui.compose

import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.R
import com.siangloh.ledger.data.AndroidSavingsGoal
import com.siangloh.ledger.data.AndroidSavingsGoalStore
import com.siangloh.ledger.data.LocalLedgerRepository
import com.siangloh.ledger.data.NativeLedgerApi
import com.siangloh.ledger.ui.compose.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val SAVINGS_GOALS_TAG = "SavingsGoalsScreen"

private val GOAL_EMOJI_OPTIONS = listOf("🎯", "🛡️", "✈️", "🏠", "🚗", "💻", "🎓", "💍", "🎁", "🏦")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavingsGoalsScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var goals by remember { mutableStateOf<List<AndroidSavingsGoal>>(emptyList()) }
    var defaultAccountId by remember { mutableStateOf<Int?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingGoal by remember { mutableStateOf<AndroidSavingsGoal?>(null) }
    var depositingGoal by remember { mutableStateOf<AndroidSavingsGoal?>(null) }
    var withdrawingGoal by remember { mutableStateOf<AndroidSavingsGoal?>(null) }
    var deletingGoal by remember { mutableStateOf<AndroidSavingsGoal?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    suspend fun reloadGoals() {
        goals = withContext(Dispatchers.IO) {
            AndroidSavingsGoalStore.getGoals(context)
        }
    }

    fun triggerBackgroundGoalSync() {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                AndroidSavingsGoalStore.syncWithServer(context)
            }
            res.onSuccess { synced ->
                goals = synced
            }.onFailure { err ->
                Log.w(SAVINGS_GOALS_TAG, "Background savings goals sync failed: ${err.message}", err)
            }
        }
    }

    LaunchedEffect(Unit) {
        reloadGoals()
        triggerBackgroundGoalSync()
        defaultAccountId = withContext(Dispatchers.IO) {
            try {
                NativeLedgerApi.getAccounts(context).getOrNull()?.accounts
                    ?.firstOrNull { it.type != "credit_card" }?.id
            } catch (e: Exception) {
                Log.w(SAVINGS_GOALS_TAG, "Failed to load default account for savings goals: ${e.message}", e)
                null
            }
        }
    }

    val (totalSaved, totalTarget, completedCount) = remember(goals) {
        Triple(
            goals.sumOf { it.currentAmount },
            goals.sumOf { it.targetAmount },
            goals.count { it.isCompleted }
        )
    }
    val overallProgress = remember(totalSaved, totalTarget) {
        if (totalTarget > 0.0) (totalSaved / totalTarget).toFloat().coerceIn(0f, 1f) else 0f
    }

    val ledgerColors = LocalLedgerColors.current

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.savings_goals_title),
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
                    actions = {
                        IconButton(onClick = { showAddDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = stringResource(R.string.savings_goals_add_btn),
                                tint = MaterialTheme.colorScheme.primary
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp)
        ) {
            // Overall Summary Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = ledgerColors.brandSolid)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.savings_goals_total_saved_label),
                                fontSize = 13.sp,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Color.White.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.savings_goals_summary_count_fmt,
                                        completedCount,
                                        goals.size
                                    ),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "RM ${String.format(Locale.US, "%,.2f", totalSaved)}",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        LinearProgressIndicator(
                            progress = { overallProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.25f)
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.savings_goals_total_target_fmt,
                                    String.format(Locale.US, "%,.2f", totalTarget)
                                ),
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                            Text(
                                text = String.format(Locale.US, "%.0f%%", overallProgress * 100f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            if (goals.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Savings,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = stringResource(R.string.savings_goals_empty_title),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.savings_goals_empty_desc),
                                fontSize = 13.sp,
                                color = ledgerColors.textMuted
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            Button(
                                onClick = { showAddDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ledgerColors.brandSolid,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.savings_goals_add_first_btn))
                            }
                        }
                    }
                }
            } else {
                items(goals, key = { it.id }) { goal ->
                    SavingsGoalCard(
                        goal = goal,
                        onDeposit = { depositingGoal = goal },
                        onWithdraw = { withdrawingGoal = goal },
                        onEdit = { editingGoal = goal },
                        onDelete = { deletingGoal = goal }
                    )
                }
            }
        }
    }

    // Add / Edit Dialog
    if (showAddDialog || editingGoal != null) {
        SavingsGoalEditorDialog(
            existingGoal = editingGoal,
            onDismiss = {
                showAddDialog = false
                editingGoal = null
            },
            onSave = { name, targetAmount, currentAmount, emoji, deadline ->
                val target = editingGoal
                scope.launch {
                    withContext(Dispatchers.IO) {
                        if (target == null) {
                            AndroidSavingsGoalStore.addGoal(
                                context = context,
                                name = name,
                                targetAmount = targetAmount,
                                currentAmount = currentAmount,
                                emoji = emoji,
                                deadline = deadline
                            )
                        } else {
                            AndroidSavingsGoalStore.updateGoal(
                                context = context,
                                goal = target.copy(
                                    name = name,
                                    targetAmount = targetAmount,
                                    currentAmount = currentAmount,
                                    emoji = emoji,
                                    deadline = deadline
                                )
                            )
                        }
                    }
                    reloadGoals()
                    triggerBackgroundGoalSync()
                    showAddDialog = false
                    editingGoal = null
                    Toast.makeText(
                        context,
                        context.getString(R.string.savings_goals_saved_toast),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    // Deposit Dialog
    depositingGoal?.let { goal ->
        SavingsGoalAdjustDialog(
            goal = goal,
            isDeposit = true,
            isSubmitting = isSubmitting,
            onDismiss = { if (!isSubmitting) depositingGoal = null },
            onConfirm = { amount, note, recordTransaction ->
                isSubmitting = true
                scope.launch {
                    try {
                        if (recordTransaction) {
                            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                            val txNote = note.ifBlank { "${goal.name} · ${context.getString(R.string.savings_goals_deposit_btn)}" }
                            val txRes = NativeLedgerApi.addTransaction(
                                context = context,
                                type = "savings",
                                amount = amount,
                                category = "储蓄",
                                date = today,
                                note = txNote,
                                tags = "储蓄目标",
                                accountId = defaultAccountId
                            )
                            if (txRes.isFailure) {
                                val err = txRes.exceptionOrNull()
                                Log.w(SAVINGS_GOALS_TAG, "Failed to record savings deposit transaction: ${err?.message}", err)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.common_failed),
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@launch
                            }
                        }
                        withContext(Dispatchers.IO) {
                            AndroidSavingsGoalStore.adjustAmount(context, goal.id, amount)
                        }
                        reloadGoals()
                        triggerBackgroundGoalSync()
                        depositingGoal = null
                        Toast.makeText(
                            context,
                            context.getString(
                                R.string.savings_goals_deposit_success_fmt,
                                String.format(Locale.US, "%.2f", amount)
                            ),
                            Toast.LENGTH_SHORT
                        ).show()
                    } catch (e: Exception) {
                        Log.w(SAVINGS_GOALS_TAG, "Deposit failed for goal=${goal.id}: ${e.message}", e)
                        Toast.makeText(
                            context,
                            context.getString(R.string.common_failed),
                            Toast.LENGTH_SHORT
                        ).show()
                    } finally {
                        isSubmitting = false
                    }
                }
            }
        )
    }

    // Withdraw Dialog
    withdrawingGoal?.let { goal ->
        SavingsGoalAdjustDialog(
            goal = goal,
            isDeposit = false,
            isSubmitting = isSubmitting,
            onDismiss = { if (!isSubmitting) withdrawingGoal = null },
            onConfirm = { amount, note, recordTransaction ->
                val actualWithdraw = amount.coerceAtMost(goal.currentAmount)
                if (actualWithdraw <= 0.0) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.savings_goals_withdraw_exceeds),
                        Toast.LENGTH_SHORT
                    ).show()
                    return@SavingsGoalAdjustDialog
                }
                isSubmitting = true
                scope.launch {
                    try {
                        if (recordTransaction) {
                            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                            val txNote = note.ifBlank { "${goal.name} · ${context.getString(R.string.savings_goals_withdraw_btn)}" }
                            val txRes = NativeLedgerApi.addTransaction(
                                context = context,
                                type = "expense",
                                amount = actualWithdraw,
                                category = "其他",
                                date = today,
                                note = txNote,
                                tags = LocalLedgerRepository.TAG_FROM_SAVINGS,
                                accountId = defaultAccountId
                            )
                            if (txRes.isFailure) {
                                val err = txRes.exceptionOrNull()
                                Log.w(SAVINGS_GOALS_TAG, "Failed to record savings withdraw transaction: ${err?.message}", err)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.common_failed),
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@launch
                            }
                        }
                        withContext(Dispatchers.IO) {
                            AndroidSavingsGoalStore.adjustAmount(context, goal.id, -actualWithdraw)
                        }
                        reloadGoals()
                        triggerBackgroundGoalSync()
                        withdrawingGoal = null
                        Toast.makeText(
                            context,
                            context.getString(
                                R.string.savings_goals_withdraw_success_fmt,
                                String.format(Locale.US, "%.2f", actualWithdraw)
                            ),
                            Toast.LENGTH_SHORT
                        ).show()
                    } catch (e: Exception) {
                        Log.w(SAVINGS_GOALS_TAG, "Withdraw failed for goal=${goal.id}: ${e.message}", e)
                        Toast.makeText(
                            context,
                            context.getString(R.string.common_failed),
                            Toast.LENGTH_SHORT
                        ).show()
                    } finally {
                        isSubmitting = false
                    }
                }
            }
        )
    }

    // Delete Confirmation Dialog
    deletingGoal?.let { goal ->
        AlertDialog(
            onDismissRequest = { deletingGoal = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.savings_goals_delete_title),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.savings_goals_delete_msg_fmt, goal.name),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                AndroidSavingsGoalStore.deleteGoal(context, goal.id)
                            }
                            reloadGoals()
                            triggerBackgroundGoalSync()
                            deletingGoal = null
                            Toast.makeText(
                                context,
                                context.getString(R.string.savings_goals_deleted_toast),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingGoal = null }) {
                    Text(
                        stringResource(R.string.common_cancel),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )
    }
}

@Composable
private fun SavingsGoalCard(
    goal: AndroidSavingsGoal,
    onDeposit: () -> Unit,
    onWithdraw: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    val progressColor = if (goal.isCompleted) ledgerColors.income else MaterialTheme.colorScheme.primary

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (goal.isCompleted) ledgerColors.incomeBorder else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (goal.isCompleted) ledgerColors.incomeBg
                            else MaterialTheme.colorScheme.primaryContainer
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = goal.emoji, fontSize = 20.sp)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = goal.name,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (goal.isCompleted) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = ledgerColors.income,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (goal.deadline.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.savings_goals_deadline_fmt, goal.deadline),
                            fontSize = 11.5.sp,
                            color = ledgerColors.textMuted
                        )
                    }
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = stringResource(R.string.common_edit),
                        tint = ledgerColors.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = stringResource(R.string.common_delete),
                        tint = ledgerColors.textSubtle,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = "RM ${String.format(Locale.US, "%,.2f", goal.currentAmount)}",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "/ RM ${String.format(Locale.US, "%,.2f", goal.targetAmount)}",
                    fontSize = 12.5.sp,
                    color = ledgerColors.textMuted,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            LinearProgressIndicator(
                progress = { goal.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = progressColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (goal.isCompleted) {
                        stringResource(R.string.savings_goals_completed_badge)
                    } else {
                        stringResource(
                            R.string.savings_goals_remaining_fmt,
                            String.format(Locale.US, "%,.2f", goal.remainingAmount)
                        )
                    },
                    fontSize = 12.sp,
                    color = if (goal.isCompleted) ledgerColors.income else ledgerColors.textMuted,
                    fontWeight = if (goal.isCompleted) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = String.format(Locale.US, "%.0f%%", goal.progress * 100f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = progressColor,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onDeposit,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ledgerColors.brandSolid,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddCircleOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.savings_goals_deposit_btn),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onWithdraw,
                    enabled = goal.currentAmount > 0.0,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (goal.currentAmount > 0.0) MaterialTheme.colorScheme.outline
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RemoveCircleOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.savings_goals_withdraw_btn),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun SavingsGoalEditorDialog(
    existingGoal: AndroidSavingsGoal?,
    onDismiss: () -> Unit,
    onSave: (name: String, targetAmount: Double, currentAmount: Double, emoji: String, deadline: String) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(existingGoal?.name ?: "") }
    var targetText by remember {
        mutableStateOf(
            if (existingGoal != null && existingGoal.targetAmount > 0.0) {
                String.format(Locale.US, "%.2f", existingGoal.targetAmount)
            } else ""
        )
    }
    var currentText by remember {
        mutableStateOf(
            if (existingGoal != null && existingGoal.currentAmount > 0.0) {
                String.format(Locale.US, "%.2f", existingGoal.currentAmount)
            } else "0"
        )
    }
    var emoji by remember { mutableStateOf(existingGoal?.emoji ?: "🎯") }
    var deadline by remember { mutableStateOf(existingGoal?.deadline ?: "") }

    val ledgerColors = LocalLedgerColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(
                    if (existingGoal == null) R.string.savings_goals_dialog_add_title
                    else R.string.savings_goals_dialog_edit_title
                ),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GOAL_EMOJI_OPTIONS.forEach { option ->
                        val selected = option == emoji
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { emoji = option }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(text = option, fontSize = 18.sp)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.savings_goals_name_label)) },
                    placeholder = { Text(stringResource(R.string.savings_goals_name_placeholder)) },
                    singleLine = true,
                    colors = ledgerInputColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = targetText,
                    onValueChange = { targetText = it },
                    label = { Text(stringResource(R.string.savings_goals_target_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    colors = ledgerInputColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = currentText,
                    onValueChange = { currentText = it },
                    label = { Text(stringResource(R.string.savings_goals_current_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    colors = ledgerInputColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = deadline,
                    onValueChange = { deadline = it },
                    label = { Text(stringResource(R.string.savings_goals_deadline_label)) },
                    placeholder = { Text("2026-12-31") },
                    singleLine = true,
                    colors = ledgerInputColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim()
                    val parsedTarget = targetText.trim().toDoubleOrNull() ?: 0.0
                    val parsedCurrent = (currentText.trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                    val cleanDeadline = deadline.trim()
                    if (cleanName.isEmpty() || parsedTarget <= 0.0) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.savings_goals_invalid_input),
                            Toast.LENGTH_SHORT
                        ).show()
                        return@Button
                    }
                    if (cleanDeadline.isNotEmpty()) {
                        val validDeadline = try {
                            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                                isLenient = false
                            }
                            val parsedDate = sdf.parse(cleanDeadline)
                            parsedDate != null && sdf.format(parsedDate) == cleanDeadline
                        } catch (e: Exception) {
                            Log.d(SAVINGS_GOALS_TAG, "Invalid deadline '$cleanDeadline': ${e.message}")
                            false
                        }
                        if (!validDeadline) {
                            Toast.makeText(
                                context,
                                context.getString(R.string.savings_goals_invalid_input),
                                Toast.LENGTH_SHORT
                            ).show()
                            return@Button
                        }
                    }
                    onSave(cleanName, parsedTarget, parsedCurrent, emoji, cleanDeadline)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = ledgerColors.brandSolid,
                    contentColor = Color.White
                )
            ) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    stringResource(R.string.common_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}

@Composable
private fun SavingsGoalAdjustDialog(
    goal: AndroidSavingsGoal,
    isDeposit: Boolean,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (amount: Double, note: String, recordTransaction: Boolean) -> Unit
) {
    val context = LocalContext.current
    val ledgerColors = LocalLedgerColors.current
    var amountText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var recordTransaction by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = if (isDeposit) {
                    stringResource(R.string.savings_goals_deposit_title_fmt, goal.name)
                } else {
                    stringResource(R.string.savings_goals_withdraw_title_fmt, goal.name)
                },
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(
                        R.string.savings_goals_available_fmt,
                        String.format(Locale.US, "%,.2f", goal.currentAmount)
                    ),
                    fontSize = 12.5.sp,
                    color = ledgerColors.textMuted
                )

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text(stringResource(R.string.savings_goals_amount_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    colors = ledgerInputColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(stringResource(R.string.savings_goals_note_label)) },
                    singleLine = true,
                    colors = ledgerInputColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    if (isDeposit) R.string.savings_goals_record_deposit_tx_label
                                    else R.string.savings_goals_record_withdraw_tx_label
                                ),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(
                                    if (isDeposit) R.string.savings_goals_record_deposit_tx_desc
                                    else R.string.savings_goals_record_withdraw_tx_desc
                                ),
                                fontSize = 11.sp,
                                color = ledgerColors.textMuted
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = recordTransaction,
                            onCheckedChange = { recordTransaction = it },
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
                enabled = !isSubmitting,
                onClick = {
                    val amt = amountText.trim().toDoubleOrNull() ?: 0.0
                    if (amt <= 0.0) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.records_edit_amount_invalid),
                            Toast.LENGTH_SHORT
                        ).show()
                        return@Button
                    }
                    if (!isDeposit && amt > goal.currentAmount) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.savings_goals_withdraw_exceeds),
                            Toast.LENGTH_SHORT
                        ).show()
                        return@Button
                    }
                    onConfirm(amt, noteText.trim(), recordTransaction)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDeposit) ledgerColors.brandSolid else Amber600,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = stringResource(
                        if (isDeposit) R.string.savings_goals_deposit_btn
                        else R.string.savings_goals_withdraw_btn
                    )
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSubmitting) {
                Text(
                    stringResource(R.string.common_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}
