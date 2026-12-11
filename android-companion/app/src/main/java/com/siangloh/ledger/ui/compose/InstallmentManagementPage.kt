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
import androidx.compose.material.icons.filled.DateRange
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.R
import com.siangloh.ledger.data.InstallmentRecord
import com.siangloh.ledger.data.NativeLedgerApi
import com.siangloh.ledger.ui.compose.theme.*
import kotlinx.coroutines.launch
import java.util.Locale
import com.siangloh.ledger.ui.compose.components.AppToastManager
import com.siangloh.ledger.ui.compose.components.rememberAnimatedProgress

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstallmentManagementPage(
    installments: List<InstallmentRecord>,
    onBack: () -> Unit,
    onRefresh: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current
    var editingInst by remember { mutableStateOf<InstallmentRecord?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.inst_title),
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
                    IconButton(onClick = { showAddDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.common_add),
                            tint = ledgerColors.warning
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colorScheme.surface)
            )
        },
        containerColor = colorScheme.background
    ) { paddingValues ->
        val totalRemaining = installments.sumOf { it.remainingAmount }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 总览 Card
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
                            Text(text = stringResource(R.string.inst_total_remaining_label), fontSize = 13.sp, color = colorScheme.onSurfaceVariant)
                            Text(
                                text = stringResource(R.string.inst_count_fmt, installments.size),
                                fontSize = 11.sp,
                                color = ledgerColors.textSubtle
                            )
                        }
                        Text(
                            text = String.format(Locale.getDefault(), "RM %.2f", totalRemaining),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = ledgerColors.expense
                        )
                    }
                }
            }

            if (installments.isEmpty()) {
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
                                .background(ledgerColors.warningBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.DateRange,
                                contentDescription = null,
                                tint = ledgerColors.warning,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.inst_empty_title),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.inst_empty_desc),
                            fontSize = 12.sp,
                            color = ledgerColors.textMuted,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = { showAddDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = WarningAmber, contentColor = Color.White),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.inst_add_first_btn))
                        }
                    }
                }
            } else {
                items(installments) { inst ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingInst = inst },
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                        border = BorderStroke(1.dp, colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(text = inst.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colorScheme.onSurface)
                                Text(
                                    text = String.format(Locale.getDefault(), "RM %.2f", inst.remainingAmount),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ledgerColors.expense
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.inst_progress_fmt, inst.paidPeriods, inst.tenureMonths, String.format(Locale.getDefault(), "%.2f", inst.monthlyAmount)),
                                    fontSize = 11.sp,
                                    color = ledgerColors.textMuted
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                isSubmitting = true
                                                val res = NativeLedgerApi.payInstallmentPeriod(context, inst.id)
                                                isSubmitting = false
                                                res.onSuccess {
                                                    AppToastManager.show(context.getString(R.string.inst_checkin_success))
                                                    onRefresh()
                                                }.onFailure {
                                                    AppToastManager.show(it.message ?: context.getString(R.string.inst_checkin_fail))
                                                }
                                            }
                                        },
                                        enabled = inst.paidPeriods < inst.tenureMonths && !isSubmitting
                                    ) {
                                        Text(stringResource(R.string.inst_checkin_btn), fontSize = 12.sp, color = colorScheme.primary, fontWeight = FontWeight.Bold)
                                    }
                                    IconButton(onClick = { editingInst = inst }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.common_edit), tint = ledgerColors.textSubtle, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            val progressPct = if (inst.tenureMonths > 0) (inst.paidPeriods.toFloat() / inst.tenureMonths.toFloat()).coerceIn(0f, 1f) else 0f
                            val animatedProgressPct = rememberAnimatedProgress(progressPct, label = "instProgress_${inst.id}")
                            LinearProgressIndicator(
                                progress = { animatedProgressPct },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = if (progressPct >= 1f) ledgerColors.income else ledgerColors.warning,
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

    // 新增/编辑分期子弹窗
    val activeInst = editingInst
    if (showAddDialog || activeInst != null) {
        var titleInput by remember { mutableStateOf(activeInst?.title ?: "") }
        var totalAmountInput by remember { mutableStateOf(if (activeInst != null) String.format(Locale.getDefault(), "%.2f", activeInst.totalAmount) else "") }
        var tenureInput by remember { mutableStateOf(activeInst?.tenureMonths?.toString() ?: "12") }
        var paidInput by remember { mutableStateOf(activeInst?.paidPeriods?.toString() ?: "0") }
        var monthlyInput by remember { mutableStateOf(if (activeInst != null) String.format(Locale.getDefault(), "%.2f", activeInst.monthlyAmount) else "") }

        AlertDialog(
            onDismissRequest = {
                showAddDialog = false
                editingInst = null
            },
            containerColor = colorScheme.surface,
            title = {
                Text(
                    text = if (activeInst != null) stringResource(R.string.inst_dialog_edit_title) else stringResource(R.string.inst_dialog_add_title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text(stringResource(R.string.inst_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )
                    OutlinedTextField(
                        value = totalAmountInput,
                        onValueChange = { totalAmountInput = it },
                        label = { Text(stringResource(R.string.inst_total_amount_label)) },
                        placeholder = { Text("0.00") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = tenureInput,
                            onValueChange = { tenureInput = it },
                            label = { Text(stringResource(R.string.inst_tenure_label)) },
                            placeholder = { Text("12") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                            colors = ledgerInputColors()
                        )
                        OutlinedTextField(
                            value = paidInput,
                            onValueChange = { paidInput = it },
                            label = { Text(stringResource(R.string.inst_paid_periods_label)) },
                            placeholder = { Text("0") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                            colors = ledgerInputColors()
                        )
                    }
                    OutlinedTextField(
                        value = monthlyInput,
                        onValueChange = { monthlyInput = it },
                        label = { Text(stringResource(R.string.inst_monthly_amount_label)) },
                        placeholder = { Text(stringResource(R.string.inst_optional_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = colorScheme.onSurface),
                        colors = ledgerInputColors()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (activeInst != null) {
                        TextButton(
                            onClick = {
                                isSubmitting = true
                                scope.launch {
                                    val res = NativeLedgerApi.deleteInstallment(context, activeInst.id)
                                    isSubmitting = false
                                    res.onSuccess {
                                        AppToastManager.show(context.getString(R.string.inst_deleted_toast))
                                        editingInst = null
                                        onRefresh()
                                    }.onFailure {
                                        AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                    }
                                }
                            },
                            enabled = !isSubmitting,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text(stringResource(R.string.common_delete), color = ledgerColors.expense)
                        }
                    }

                    Button(
                        onClick = {
                            val t = titleInput.trim()
                            val tot = totalAmountInput.toDoubleOrNull() ?: 0.0
                            val ten = tenureInput.toIntOrNull() ?: 12
                            val pd = paidInput.toIntOrNull() ?: 0
                            val mo = monthlyInput.toDoubleOrNull()
                            if (t.isEmpty() || tot <= 0.0 || ten <= 0) {
                                AppToastManager.show(context.getString(R.string.inst_input_valid_error))
                                return@Button
                            }
                            isSubmitting = true
                            scope.launch {
                                val res = NativeLedgerApi.saveInstallment(
                                    context = context,
                                    id = activeInst?.id,
                                    title = t,
                                    totalAmount = tot,
                                    tenureMonths = ten,
                                    paidPeriods = pd,
                                    monthlyAmount = mo
                                )
                                isSubmitting = false
                                res.onSuccess {
                                    AppToastManager.show(context.getString(R.string.inst_saved_toast))
                                    showAddDialog = false
                                    editingInst = null
                                    onRefresh()
                                }.onFailure {
                                    AppToastManager.show("${context.getString(R.string.common_failed)}: ${it.message}")
                                }
                            }
                        },
                        enabled = !isSubmitting,
                        colors = ButtonDefaults.buttonColors(containerColor = WarningAmber, contentColor = Color.White),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(stringResource(R.string.common_save), color = Color.White)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showAddDialog = false
                        editingInst = null
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.common_cancel), color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}
