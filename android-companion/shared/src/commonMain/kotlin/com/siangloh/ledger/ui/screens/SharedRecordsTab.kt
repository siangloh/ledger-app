package com.siangloh.ledger.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.core.format.currentMonthString
import com.siangloh.ledger.core.format.formatMoney
import com.siangloh.ledger.core.format.shiftMonth
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.SharedLedgerEngine
import com.siangloh.ledger.data.entities.LocalAccount
import com.siangloh.ledger.data.entities.LocalCategory
import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.PlatformBackHandler
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedBrandLogoOrNull
import com.siangloh.ledger.ui.components.SharedCategoryBadge
import com.siangloh.ledger.ui.components.SharedSourceBrandBadge
import com.siangloh.ledger.ui.components.SharedMonthSwitcher
import com.siangloh.ledger.ui.components.SharedSegmentedTabs
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.theme.ExpenseRed
import com.siangloh.ledger.ui.theme.IncomeGreen
import com.siangloh.ledger.ui.theme.PrimaryTeal
import com.siangloh.ledger.ui.theme.Slate200
import com.siangloh.ledger.ui.theme.Slate400
import com.siangloh.ledger.ui.theme.Slate50
import com.siangloh.ledger.ui.theme.Slate500
import com.siangloh.ledger.ui.theme.Slate600
import com.siangloh.ledger.ui.theme.Slate900
import com.siangloh.ledger.ui.theme.Teal50
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

@Composable
fun SharedRecordsTab(
    dataRevision: Int,
    onDataChanged: () -> Unit,
    onNavigateToAdd: () -> Unit
) {
    val currentLang by LocaleStateHolder.language.collectAsState()
    val s = remember(currentLang) { SharedStrings.forLanguage(currentLang) }
    val filterOptions = remember(s) {
        listOf(s.filterAll, s.filterExpense, s.filterIncome, s.filterTransfer, s.savings)
    }

    var selectedMonth by remember { mutableStateOf(currentMonthString()) }
    var slideDir by remember { mutableStateOf(0) }
    var selectedFilterIndex by remember { mutableStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var monthTransactions by remember { mutableStateOf<List<LocalTransaction>>(emptyList()) }
    var accounts by remember { mutableStateOf<List<LocalAccount>>(emptyList()) }
    var categories by remember { mutableStateOf<List<LocalCategory>>(emptyList()) }
    var pendingDeleteTx by remember { mutableStateOf<LocalTransaction?>(null) }
    var editingTx by remember { mutableStateOf<LocalTransaction?>(null) }
    var editAmount by remember { mutableStateOf("") }
    var editCategory by remember { mutableStateOf("") }
    var editDate by remember { mutableStateOf("") }
    var editAccountId by remember { mutableStateOf<Int?>(null) }
    var editNote by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showBatchCategoryDialog by remember { mutableStateOf(false) }
    var showBatchAccountDialog by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var isBatchRunning by remember { mutableStateOf(false) }
    val isSelectionMode = selectedIds.isNotEmpty()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current

    PlatformBackHandler(enabled = isSelectionMode) {
        selectedIds = emptySet()
    }

    LaunchedEffect(selectedMonth, selectedFilterIndex, searchQuery) {
        selectedIds = emptySet()
    }

    LaunchedEffect(selectedMonth, dataRevision) {
        try {
            val (loaded, loadedAccounts, loadedCategories) = withContext(Dispatchers.IO) {
                val db = AppDatabase.getInstance()
                Triple(
                    db.localTransactionDao().getByMonth("$selectedMonth%"),
                    db.localAccountDao().getAll(),
                    db.localCategoryDao().getAll()
                )
            }
            monthTransactions = loaded
            accounts = loadedAccounts
            categories = loadedCategories
        } catch (e: CancellationException) {
            throw e
        } catch (err: Throwable) {
            println("SharedRecordsTab load error: ${err.message}")
        }
    }

    val filteredTransactions = remember(monthTransactions, selectedFilterIndex, searchQuery, currentLang) {
        val query = searchQuery.trim().lowercase()
        monthTransactions.filter { tx ->
            val matchesType = when (selectedFilterIndex) {
                1 -> tx.type == "expense"
                2 -> tx.type == "income"
                3 -> tx.type == "transfer"
                4 -> tx.type == "savings"
                else -> true
            }
            if (!matchesType) return@filter false
            if (query.isEmpty()) return@filter true

            val cleanCatRaw = SharedLedgerEngine.cleanCategoryName(tx.category)
            val cleanCat = cleanCatRaw.lowercase()
            val localizedCat = SharedStrings.localizeCategory(cleanCatRaw, currentLang).lowercase()
            cleanCat.contains(query) ||
                localizedCat.contains(query) ||
                tx.note.lowercase().contains(query) ||
                tx.tags.lowercase().contains(query) ||
                tx.date.lowercase().contains(query) ||
                formatMoney(tx.amount).lowercase().contains(query)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Slate50)
            .testTag("records_root")
            .pointerInput(Unit) {
                detectTapGestures(onTap = { focusManager.clearFocus() })
            }
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isSelectionMode) {
            val allVisibleIds = filteredTransactions.map { it.id }.toSet()
            val isAllSelected = allVisibleIds.isNotEmpty() && selectedIds.containsAll(allVisibleIds)
            val selectedTitle = when (currentLang) {
                "en" -> "${selectedIds.size} selected"
                "ms" -> "${selectedIds.size} dipilih"
                else -> "已选 ${selectedIds.size} 笔"
            }
            val selectAllLabel = when (currentLang) {
                "en" -> if (isAllSelected) "Deselect All" else "Select All"
                "ms" -> if (isAllSelected) "Nyahpilih Semua" else "Pilih Semua"
                else -> if (isAllSelected) "取消全选" else "全选"
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("records_selection_bar"),
                shape = RoundedCornerShape(14.dp),
                color = Teal50,
                border = BorderStroke(1.dp, PrimaryTeal.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = { selectedIds = emptySet() },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = s.cancel,
                                tint = Slate900,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = selectedTitle,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Slate900
                        )
                    }
                    TextButton(
                        onClick = {
                            selectedIds = if (isAllSelected) emptySet() else allVisibleIds
                        }
                    ) {
                        Text(
                            text = selectAllLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PrimaryTeal
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = s.recordsTitle,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Slate900
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Teal50
                    ) {
                        Text(
                            text = "${filteredTransactions.size}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = PrimaryTeal,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }

                Surface(
                    onClick = onNavigateToAdd,
                    shape = CircleShape,
                    color = PrimaryTeal,
                    modifier = Modifier.size(36.dp)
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

        SharedSegmentedTabs(
            options = filterOptions,
            selectedIndex = selectedFilterIndex,
            onSelect = { selectedFilterIndex = it },
            itemTestTagPrefix = "records_filter"
        )

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("records_search_input"),
            placeholder = {
                Text(
                    text = s.searchPlaceholder,
                    fontSize = 14.sp,
                    color = Slate400
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = Slate400,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = Slate500,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                focusedBorderColor = PrimaryTeal,
                unfocusedBorderColor = Slate200,
                focusedTextColor = Slate900,
                unfocusedTextColor = Slate900,
                cursorColor = PrimaryTeal
            )
        )

        if (filteredTransactions.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Slate200)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 34.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Teal50,
                            modifier = Modifier.size(52.dp)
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
                            text = s.noMatchingRecords,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Slate900
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (searchQuery.isNotBlank()) {
                                s.tryDifferentFilter
                            } else {
                                SharedStrings.format1(s.noRecordsForMonthFmt, selectedMonth)
                            },
                            fontSize = 13.sp,
                            color = Slate500
                        )
                        if (searchQuery.isBlank() && selectedFilterIndex == 0) {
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
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = filteredTransactions,
                    key = { it.id }
                ) { tx ->
                    val accName = accounts.firstOrNull { it.id == tx.accountId }?.name
                    val isSelected = tx.id in selectedIds
                    RecordTransactionCard(
                        tx = tx,
                        accountName = accName,
                        lang = currentLang,
                        deleteLabel = s.deleteTransactionTitle,
                        isSelectionMode = isSelectionMode,
                        isSelected = isSelected,
                        onClick = {
                            if (isSelectionMode) {
                                selectedIds = if (isSelected) selectedIds - tx.id else selectedIds + tx.id
                            } else {
                                editingTx = tx
                                editAmount = formatMoney(tx.amount, decimals = 2, grouping = false)
                                editCategory = SharedLedgerEngine.cleanCategoryName(tx.category)
                                editDate = tx.date
                                editAccountId = tx.accountId
                                editNote = tx.note
                            }
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            selectedIds = if (isSelected) selectedIds - tx.id else selectedIds + tx.id
                        },
                        onRequestDelete = { pendingDeleteTx = tx }
                    )
                }
            }
        }

        if (isSelectionMode) {
            val batchCatLabel = when (currentLang) {
                "en" -> "Category"
                "ms" -> "Kategori"
                else -> "改分类"
            }
            val batchAccLabel = when (currentLang) {
                "en" -> "Account"
                "ms" -> "Akaun"
                else -> "改账户"
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("records_batch_bar"),
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                border = BorderStroke(1.dp, Slate200),
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BatchActionButton(
                        icon = Icons.Rounded.Category,
                        label = batchCatLabel,
                        tint = PrimaryTeal,
                        enabled = !isBatchRunning,
                        onClick = {
                            val selectedTxs = monthTransactions.filter { it.id in selectedIds }
                            val categorizable = selectedTxs.filter { it.type != "transfer" }
                            if (categorizable.isEmpty()) {
                                val msg = when (currentLang) {
                                    "en" -> "Transfers cannot change category"
                                    "ms" -> "Pindahan tidak boleh tukar kategori"
                                    else -> "转账记录不支持修改分类"
                                }
                                showPlatformToast(msg)
                            } else {
                                showBatchCategoryDialog = true
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    BatchActionButton(
                        icon = Icons.Rounded.AccountBalanceWallet,
                        label = batchAccLabel,
                        tint = PrimaryTeal,
                        enabled = !isBatchRunning,
                        onClick = { showBatchAccountDialog = true },
                        modifier = Modifier.weight(1f)
                    )
                    BatchActionButton(
                        icon = Icons.Rounded.DeleteOutline,
                        label = s.delete,
                        tint = ExpenseRed,
                        enabled = !isBatchRunning,
                        onClick = { showBatchDeleteConfirm = true },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    val txToEdit = editingTx
    if (txToEdit != null) {
        val typeCategories = remember(categories, txToEdit.id, txToEdit.type) {
            val matching = categories.filter { it.type == txToEdit.type }.map { it.name }
            if (editCategory.isNotBlank() && editCategory !in matching) {
                listOf(editCategory) + matching
            } else {
                matching
            }
        }
        AlertDialog(
            onDismissRequest = { editingTx = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = s.editTransactionTitle,
                    fontWeight = FontWeight.Bold,
                    color = Slate900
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
                        value = editAmount,
                        onValueChange = { editAmount = it },
                        label = { Text("${s.amountLabel} (RM)") },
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

                    if (txToEdit.type != "transfer") {
                        Text(
                            text = s.categoryLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Slate600
                        )
                        if (typeCategories.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                typeCategories.forEach { catName ->
                                    val selected = editCategory == catName
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (selected) PrimaryTeal else Color.White,
                                        border = BorderStroke(1.dp, if (selected) PrimaryTeal else Slate200),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable { editCategory = catName }
                                    ) {
                                        Text(
                                            text = SharedStrings.localizeCategory(catName, currentLang),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) Color.White else Slate600,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = editCategory,
                                onValueChange = { editCategory = it },
                                label = { Text(s.categoryLabel) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = PrimaryTeal,
                                    unfocusedBorderColor = Slate200,
                                    focusedLabelColor = PrimaryTeal
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    OutlinedTextField(
                        value = editDate,
                        onValueChange = { editDate = it },
                        label = { Text(s.dateLabel) },
                        placeholder = { Text("YYYY-MM-DD", color = Slate400) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryTeal,
                            unfocusedBorderColor = Slate200,
                            focusedLabelColor = PrimaryTeal
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (accounts.isNotEmpty()) {
                        Text(
                            text = s.accountLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Slate600
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            accounts.forEach { acc ->
                                val selected = editAccountId == acc.id
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (selected) PrimaryTeal else Color.White,
                                    border = BorderStroke(1.dp, if (selected) PrimaryTeal else Slate200),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { editAccountId = acc.id }
                                ) {
                                    Text(
                                        text = SharedStrings.localizeAccountName(acc.name, currentLang),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) Color.White else Slate600,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = editNote,
                        onValueChange = { editNote = it },
                        label = { Text(s.noteLabel) },
                        placeholder = { Text(s.notePlaceholder, color = Slate400) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryTeal,
                            unfocusedBorderColor = Slate200,
                            focusedLabelColor = PrimaryTeal
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsedAmount = editAmount.trim().toDoubleOrNull()
                        if (parsedAmount == null || !parsedAmount.isFinite() || parsedAmount <= 0.0) {
                            showPlatformToast(s.enterAmountGtZero)
                            return@Button
                        }
                        val trimmedDate = editDate.trim()
                        if (runCatching { LocalDate.parse(trimmedDate) }.isFailure) {
                            showPlatformToast(s.invalidDateFormat)
                            return@Button
                        }
                        val target = txToEdit
                        if ((target.type == "transfer" || target.type == "savings") &&
                            target.toAccountId != null &&
                            editAccountId == target.toAccountId
                        ) {
                            showPlatformToast(s.accountsMustDiffer)
                            return@Button
                        }
                        editingTx = null
                        scope.launch {
                            try {
                                val updated = SharedLedgerEngine.updateTransaction(
                                    txId = target.id,
                                    newAmount = parsedAmount,
                                    newType = target.type,
                                    newCategory = editCategory.ifBlank { target.category },
                                    newDate = trimmedDate,
                                    newNote = editNote.trim(),
                                    newAccountId = editAccountId,
                                    newToAccountId = target.toAccountId
                                )
                                if (updated) {
                                    showPlatformToast(s.transactionUpdated)
                                    onDataChanged()
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Update transaction failed: ${e.message}")
                                showPlatformToast(s.saveFailed)
                            }
                        }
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
                TextButton(onClick = { editingTx = null }) {
                    Text(s.cancel, color = Slate600)
                }
            }
        )
    }

    val txToDelete = pendingDeleteTx
    if (txToDelete != null) {
        val cleanCat = SharedLedgerEngine.cleanCategoryName(txToDelete.category)
        val displayCat = SharedStrings.localizeCategory(cleanCat, currentLang)
        AlertDialog(
            onDismissRequest = { pendingDeleteTx = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = s.deleteTransactionTitle,
                    fontWeight = FontWeight.Bold,
                    color = Slate900
                )
            },
            text = {
                Text(
                    text = SharedStrings.format3(
                        s.deleteTransactionConfirmFmt,
                        displayCat,
                        formatMoney(txToDelete.amount),
                        txToDelete.date
                    ),
                    color = Slate600,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targetId = txToDelete.id
                        pendingDeleteTx = null
                        scope.launch {
                            try {
                                val deleted = SharedLedgerEngine.deleteTransaction(targetId)
                                if (deleted) {
                                    showPlatformToast(s.transactionDeleted)
                                    onDataChanged()
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Delete transaction failed: ${e.message}")
                                showPlatformToast(s.saveFailed)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ExpenseRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(s.delete, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTx = null }) {
                    Text(s.cancel, color = Slate600)
                }
            }
        )
    }

    // Batch Change Category Dialog
    if (showBatchCategoryDialog) {
        val categorizable = remember(monthTransactions, selectedIds) {
            monthTransactions.filter { it.id in selectedIds && it.type != "transfer" }
        }
        val selectedTypes = remember(categorizable) {
            categorizable.map { it.type }.toSet()
        }
        val candidateCats = remember(categories, selectedTypes) {
            categories.filter { it.type in selectedTypes }.ifEmpty { categories }
        }
        val dialogTitle = when (currentLang) {
            "en" -> "Change Category (${categorizable.size})"
            "ms" -> "Tukar Kategori (${categorizable.size})"
            else -> "批量修改分类（已选 ${categorizable.size} 笔）"
        }
        AlertDialog(
            onDismissRequest = { if (!isBatchRunning) showBatchCategoryDialog = false },
            containerColor = Color.White,
            title = { Text(dialogTitle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Slate900) },
            text = {
                LazyColumn(
                    modifier = Modifier.height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(candidateCats, key = { it.id }) { cat ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !isBatchRunning) {
                                    val ids = categorizable.map { it.id }.toSet()
                                    if (ids.isEmpty()) {
                                        showBatchCategoryDialog = false
                                        return@clickable
                                    }
                                    isBatchRunning = true
                                    scope.launch {
                                        try {
                                            val updated = SharedLedgerEngine.batchUpdateCategory(ids, cat.name)
                                            showBatchCategoryDialog = false
                                            selectedIds = emptySet()
                                            onDataChanged()
                                            val msg = when (currentLang) {
                                                "en" -> "Updated category for $updated records"
                                                "ms" -> "Kategori dikemas kini untuk $updated rekod"
                                                else -> "已批量更新 $updated 笔账单分类"
                                            }
                                            showPlatformToast(msg)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            println("Batch update category error: ${e.message}")
                                            showPlatformToast(s.saveFailed)
                                        } finally {
                                            isBatchRunning = false
                                        }
                                    }
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = Slate50,
                            border = BorderStroke(1.dp, Slate200)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SharedCategoryBadge(category = cat.name, type = cat.type, size = 30.dp)
                                Text(
                                    text = SharedStrings.localizeCategory(cat.name, currentLang),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Slate900
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    enabled = !isBatchRunning,
                    onClick = { showBatchCategoryDialog = false }
                ) {
                    Text(s.cancel, color = Slate600)
                }
            }
        )
    }

    // Batch Change Account Dialog
    if (showBatchAccountDialog) {
        val dialogTitle = when (currentLang) {
            "en" -> "Change Account (${selectedIds.size})"
            "ms" -> "Tukar Akaun (${selectedIds.size})"
            else -> "批量修改账户（已选 ${selectedIds.size} 笔）"
        }
        AlertDialog(
            onDismissRequest = { if (!isBatchRunning) showBatchAccountDialog = false },
            containerColor = Color.White,
            title = { Text(dialogTitle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Slate900) },
            text = {
                LazyColumn(
                    modifier = Modifier.height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(accounts, key = { it.id }) { acc ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !isBatchRunning) {
                                    val ids = selectedIds
                                    isBatchRunning = true
                                    scope.launch {
                                        try {
                                            val updated = SharedLedgerEngine.batchUpdateAccount(ids, acc.id)
                                            showBatchAccountDialog = false
                                            selectedIds = emptySet()
                                            if (updated > 0) {
                                                onDataChanged()
                                            }
                                            val msg = if (updated == 0) {
                                                when (currentLang) {
                                                    "en" -> "Selected records are already in this account"
                                                    "ms" -> "Rekod dipilih sudah berada dalam akaun ini"
                                                    else -> "所选记录已在该账户下，无需更改"
                                                }
                                            } else {
                                                when (currentLang) {
                                                    "en" -> "Updated account for $updated records"
                                                    "ms" -> "Akaun dikemas kini untuk $updated rekod"
                                                    else -> "已批量更新 $updated 笔账单账户"
                                                }
                                            }
                                            showPlatformToast(msg)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            println("Batch update account error: ${e.message}")
                                            showPlatformToast(s.saveFailed)
                                        } finally {
                                            isBatchRunning = false
                                        }
                                    }
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = Slate50,
                            border = BorderStroke(1.dp, Slate200)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (!SharedBrandLogoOrNull(accountName = acc.name, size = 24.dp)) {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountBalanceWallet,
                                        contentDescription = null,
                                        tint = PrimaryTeal,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Text(
                                    text = SharedStrings.localizeAccountName(acc.name, currentLang),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Slate900
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    enabled = !isBatchRunning,
                    onClick = { showBatchAccountDialog = false }
                ) {
                    Text(s.cancel, color = Slate600)
                }
            }
        )
    }

    // Batch Delete Confirmation Dialog
    if (showBatchDeleteConfirm) {
        val confirmTitle = when (currentLang) {
            "en" -> "Delete ${selectedIds.size} Transactions"
            "ms" -> "Padam ${selectedIds.size} Transaksi"
            else -> "批量删除 ${selectedIds.size} 笔账单"
        }
        val confirmBody = when (currentLang) {
            "en" -> "Delete the selected ${selectedIds.size} transactions? Account balances will be restored automatically."
            "ms" -> "Padam ${selectedIds.size} transaksi yang dipilih? Baki akaun akan dipulihkan secara automatik."
            else -> "确定删除已选的 ${selectedIds.size} 笔账单吗？相关账户余额将同步恢复。"
        }
        AlertDialog(
            onDismissRequest = { if (!isBatchRunning) showBatchDeleteConfirm = false },
            containerColor = Color.White,
            title = { Text(confirmTitle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Slate900) },
            text = { Text(confirmBody, fontSize = 14.sp, color = Slate600) },
            confirmButton = {
                Button(
                    enabled = !isBatchRunning,
                    onClick = {
                        val ids = selectedIds
                        isBatchRunning = true
                        scope.launch {
                            try {
                                val deleted = SharedLedgerEngine.batchDeleteTransactions(ids)
                                showBatchDeleteConfirm = false
                                selectedIds = emptySet()
                                onDataChanged()
                                val msg = when (currentLang) {
                                    "en" -> "Deleted $deleted records"
                                    "ms" -> "$deleted rekod dipadamkan"
                                    else -> "已删除 $deleted 笔账单"
                                }
                                showPlatformToast(msg)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Batch delete error: ${e.message}")
                                showPlatformToast(s.saveFailed)
                            } finally {
                                isBatchRunning = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ExpenseRed, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(s.delete, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isBatchRunning,
                    onClick = { showBatchDeleteConfirm = false }
                ) {
                    Text(s.cancel, color = Slate600)
                }
            }
        )
    }
}

@Composable
private fun BatchActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) tint else Slate400,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) tint else Slate400,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordTransactionCard(
    tx: LocalTransaction,
    accountName: String?,
    lang: String,
    deleteLabel: String,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onRequestDelete: () -> Unit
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
    val dateLabel = if (tx.time.length >= 5) "${tx.date} ${tx.time.take(5)}" else tx.date
    val subtitle = if (tx.note.isNotBlank()) "${tx.note.trim()} · $dateLabel" else dateLabel

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(16.dp),
        color = if (isSelected) Teal50 else Color.White,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) PrimaryTeal else Slate200)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = if (isSelectionMode) 14.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isSelected) PrimaryTeal else Slate400,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }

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

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = "${amountPrefix}RM ${formatMoney(tx.amount)}",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = amountColor,
                maxLines = 1
            )

            if (!isSelectionMode) {
                IconButton(onClick = onRequestDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = deleteLabel,
                        tint = Slate400,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
