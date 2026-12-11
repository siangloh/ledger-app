package com.siangloh.ledger.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import com.siangloh.ledger.core.format.shiftDays
import com.siangloh.ledger.core.format.shiftMonth
import com.siangloh.ledger.core.format.todayDateString
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.FixedSavingsBalance
import com.siangloh.ledger.data.SavingsGoal
import com.siangloh.ledger.data.SavingsGoalStore
import com.siangloh.ledger.data.SharedLedgerEngine
import com.siangloh.ledger.data.TripModeStore
import com.siangloh.ledger.data.entities.LocalAccount
import com.siangloh.ledger.data.entities.LocalCategory
import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.PlatformBackHandler
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedBrandLogoOrNull
import com.siangloh.ledger.ui.components.SharedCategoryBadge
import com.siangloh.ledger.ui.components.SharedMotion
import com.siangloh.ledger.ui.components.SharedSourceBrandBadge
import com.siangloh.ledger.ui.components.SharedMonthSwitcher
import com.siangloh.ledger.ui.components.SharedSegmentedTabs
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.theme.ExpenseRed
import com.siangloh.ledger.ui.theme.LocalLedgerExtraColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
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
    var savingsGoals by remember { mutableStateOf<List<SavingsGoal>>(emptyList()) }
    var fixedSavingsBalances by remember { mutableStateOf<List<FixedSavingsBalance>>(emptyList()) }
    var pendingDeleteTx by remember { mutableStateOf<LocalTransaction?>(null) }
    var editingTx by remember { mutableStateOf<LocalTransaction?>(null) }
    var editAmount by remember { mutableStateOf("") }
    var editCategory by remember { mutableStateOf("") }
    var editDate by remember { mutableStateOf("") }
    var editAccountId by remember { mutableStateOf<Int?>(null) }
    var editNote by remember { mutableStateOf("") }
    var editFromSavings by remember { mutableStateOf(false) }
    var editSavingsGoalId by remember { mutableStateOf<String?>(null) }
    var editFixedSavingsName by remember { mutableStateOf<String?>(null) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showBatchCategoryDialog by remember { mutableStateOf(false) }
    var showBatchAccountDialog by remember { mutableStateOf(false) }
    var showBatchDateDialog by remember { mutableStateOf(false) }
    var batchDateInput by remember { mutableStateOf(todayDateString()) }
    var showBatchTagDialog by remember { mutableStateOf(false) }
    var batchTagInput by remember { mutableStateOf("") }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var isBatchRunning by remember { mutableStateOf(false) }
    var undoSnapshot by remember { mutableStateOf<List<LocalTransaction>>(emptyList()) }
    var undoToken by remember { mutableIntStateOf(0) }
    var undoRestoreVersion by remember { mutableIntStateOf(0) }
    val accountsById = remember(accounts) { accounts.associateBy { it.id } }
    val isSelectionMode = selectedIds.isNotEmpty()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(undoToken) {
        if (undoSnapshot.isNotEmpty()) {
            delay(5000L)
            undoSnapshot = emptyList()
        }
    }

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
            val (loadedGoals, loadedFixedSavings) = withContext(Dispatchers.IO) {
                SavingsGoalStore.getAll() to SharedLedgerEngine.getFixedSavingsBalances()
            }
            monthTransactions = loaded
            accounts = loadedAccounts
            categories = loadedCategories
            savingsGoals = loadedGoals
            fixedSavingsBalances = loadedFixedSavings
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

    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    val dialogFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colorScheme.primary,
        unfocusedBorderColor = colorScheme.outline,
        focusedLabelColor = colorScheme.primary,
        unfocusedLabelColor = colorScheme.onSurfaceVariant,
        focusedTextColor = colorScheme.onSurface,
        unfocusedTextColor = colorScheme.onSurface,
        cursorColor = colorScheme.primary
    )

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .testTag("records_root")
            .pointerInput(Unit) {
                detectTapGestures(onTap = { focusManager.clearFocus() })
            }
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AnimatedContent(
            targetState = isSelectionMode,
            transitionSpec = {
                (fadeIn(tween(SharedMotion.DurationFast)) +
                    slideInVertically(tween(SharedMotion.DurationStandard)) { -it / 4 })
                    .togetherWith(
                        fadeOut(tween(SharedMotion.DurationExitFast)) +
                            slideOutVertically(tween(SharedMotion.DurationExitStandard)) { -it / 4 }
                    )
            },
            label = "records_header_mode"
        ) { selectionActive ->
        if (selectionActive) {
            val allVisibleIds = remember(filteredTransactions) {
                filteredTransactions.map { it.id }.toSet()
            }
            val isAllSelected = allVisibleIds.isNotEmpty() && selectedIds.containsAll(allVisibleIds)
            val selectedTotal = remember(filteredTransactions, selectedIds) {
                filteredTransactions.filter { it.id in selectedIds }.sumOf { it.amount }
            }
            val formattedSelectedTotal = formatMoney(selectedTotal)
            val selectedTitle = when (currentLang) {
                "en" -> "${selectedIds.size} selected · RM $formattedSelectedTotal"
                "ms" -> "${selectedIds.size} dipilih · RM $formattedSelectedTotal"
                else -> "已选 ${selectedIds.size} 笔 · RM $formattedSelectedTotal"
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
                color = colorScheme.primaryContainer,
                border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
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
                                tint = colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = selectedTitle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
                            color = colorScheme.primary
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
                        color = colorScheme.onBackground
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "${filteredTransactions.size}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }

                Surface(
                    onClick = onNavigateToAdd,
                    shape = CircleShape,
                    color = extraColors.heroTealContainer,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = s.addTransaction,
                            tint = extraColors.onHeroTeal,
                            modifier = Modifier.size(20.dp)
                        )
                    }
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
                    color = extraColors.subtleText
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = extraColors.subtleText,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = extraColors.subtleText,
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
                focusedContainerColor = colorScheme.surface,
                unfocusedContainerColor = colorScheme.surface,
                focusedBorderColor = colorScheme.primary,
                unfocusedBorderColor = colorScheme.outline,
                focusedTextColor = colorScheme.onSurface,
                unfocusedTextColor = colorScheme.onSurface,
                cursorColor = colorScheme.primary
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
                    color = colorScheme.surface,
                    border = BorderStroke(1.dp, colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 34.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = colorScheme.primaryContainer,
                            modifier = Modifier.size(52.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = s.noMatchingRecords,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (searchQuery.isNotBlank()) {
                                s.tryDifferentFilter
                            } else {
                                SharedStrings.format1(s.noRecordsForMonthFmt, selectedMonth)
                            },
                            fontSize = 13.sp,
                            color = extraColors.subtleText
                        )
                        if (searchQuery.isBlank() && selectedFilterIndex == 0) {
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = onNavigateToAdd,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = extraColors.heroTealContainer,
                                    contentColor = extraColors.onHeroTeal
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
                    val accName = accountsById[tx.accountId]?.name
                    val isSelected = tx.id in selectedIds
                    val onCardClick = {
                        if (isSelectionMode) {
                            selectedIds = if (isSelected) selectedIds - tx.id else selectedIds + tx.id
                        } else {
                            editingTx = tx
                            editAmount = formatMoney(tx.amount, decimals = 2, grouping = false)
                            editCategory = SharedLedgerEngine.cleanCategoryName(tx.category)
                            editDate = tx.date
                            editAccountId = tx.accountId
                            editNote = tx.note
                            editFromSavings = SharedLedgerEngine.isFromSavings(tx.tags)
                            val initialGoalName = SharedLedgerEngine.extractSavingsGoalName(tx.tags)
                            val initialFixedName = SharedLedgerEngine.extractFixedSavingsName(tx.tags)
                            editSavingsGoalId = if (initialGoalName != null) {
                                savingsGoals.firstOrNull { it.name.trim().equals(initialGoalName, ignoreCase = true) }?.id
                            } else {
                                null
                            }
                            editFixedSavingsName = if (editSavingsGoalId == null) initialFixedName else null
                        }
                    }
                    val onCardLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        selectedIds = if (isSelected) selectedIds - tx.id else selectedIds + tx.id
                    }

                    if (!isSelectionMode) {
                        key(tx.id, undoRestoreVersion) {
                            val currentTx by rememberUpdatedState(tx)
                            val currentSaveFailed by rememberUpdatedState(s.saveFailed)
                            var isDeleting by remember { mutableStateOf(false) }
                            val dismissState = rememberSwipeToDismissBoxState(
                                confirmValueChange = { value ->
                                    if (value == SwipeToDismissBoxValue.EndToStart && !isDeleting) {
                                        isDeleting = true
                                        val snapshot = listOf(currentTx)
                                        scope.launch {
                                            try {
                                                val deleted = SharedLedgerEngine.deleteTransaction(currentTx.id)
                                                if (deleted) {
                                                    withContext(Dispatchers.IO) {
                                                        reconcileDeletedTransactionsWithSavingsGoals(snapshot, refund = true)
                                                    }
                                                    undoSnapshot = snapshot
                                                    undoToken++
                                                    onDataChanged()
                                                } else {
                                                    isDeleting = false
                                                }
                                            } catch (e: CancellationException) {
                                                isDeleting = false
                                                throw e
                                            } catch (e: Exception) {
                                                isDeleting = false
                                                println("Swipe delete transaction failed: ${e.message}")
                                                showPlatformToast(currentSaveFailed)
                                            }
                                        }
                                    }
                                    // Never settle in EndToStart synchronously; DB deletion removes the row
                                    // cleanly, while failures or Undo restores always stay in Settled state.
                                    false
                                }
                            )
                            SwipeToDismissBox(
                                state = dismissState,
                                modifier = Modifier.animateItem(),
                                enableDismissFromStartToEnd = false,
                                enableDismissFromEndToStart = true,
                                backgroundContent = {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(ExpenseRed)
                                            .padding(horizontal = 20.dp),
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = s.delete,
                                                tint = Color.White,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Text(
                                                text = s.delete,
                                                color = Color.White,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            ) {
                                RecordTransactionCard(
                                    tx = tx,
                                    accountName = accName,
                                    lang = currentLang,
                                    deleteLabel = s.deleteTransactionTitle,
                                    isSelectionMode = false,
                                    isSelected = false,
                                    onClick = onCardClick,
                                    onLongClick = onCardLongClick,
                                    onRequestDelete = { pendingDeleteTx = tx }
                                )
                            }
                        }
                    } else {
                        RecordTransactionCard(
                            tx = tx,
                            accountName = accName,
                            lang = currentLang,
                            deleteLabel = s.deleteTransactionTitle,
                            isSelectionMode = true,
                            isSelected = isSelected,
                            onClick = onCardClick,
                            onLongClick = onCardLongClick,
                            onRequestDelete = { pendingDeleteTx = tx },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = isSelectionMode,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it / 2 }
        ) {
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
            val batchDateLabel = when (currentLang) {
                "en" -> "Date"
                "ms" -> "Tarikh"
                else -> "改日期"
            }
            val batchTagLabel = when (currentLang) {
                "en" -> "Tag"
                "ms" -> "Tag"
                else -> "改标签"
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("records_batch_bar"),
                shape = RoundedCornerShape(16.dp),
                color = colorScheme.surface,
                border = BorderStroke(1.dp, colorScheme.outline),
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BatchActionButton(
                        icon = Icons.Rounded.Category,
                        label = batchCatLabel,
                        tint = colorScheme.primary,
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
                        tint = colorScheme.primary,
                        enabled = !isBatchRunning,
                        onClick = { showBatchAccountDialog = true },
                        modifier = Modifier.weight(1f)
                    )
                    BatchActionButton(
                        icon = Icons.Rounded.CalendarToday,
                        label = batchDateLabel,
                        tint = colorScheme.primary,
                        enabled = !isBatchRunning,
                        onClick = {
                            batchDateInput = todayDateString()
                            showBatchDateDialog = true
                        },
                        modifier = Modifier.weight(1f)
                    )
                    BatchActionButton(
                        icon = Icons.Rounded.LocalOffer,
                        label = batchTagLabel,
                        tint = colorScheme.primary,
                        enabled = !isBatchRunning,
                        onClick = {
                            batchTagInput = ""
                            showBatchTagDialog = true
                        },
                        modifier = Modifier.weight(1f)
                    )
                    BatchActionButton(
                        icon = Icons.Rounded.DeleteOutline,
                        label = s.delete,
                        tint = extraColors.expense,
                        enabled = !isBatchRunning,
                        onClick = { showBatchDeleteConfirm = true },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    // Bottom floating Undo pill banner (auto-dismisses after 5s)
    AnimatedVisibility(
        visible = undoSnapshot.isNotEmpty(),
        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        val deletedCount = undoSnapshot.size
        val deletedText = when (currentLang) {
            "en" -> if (deletedCount == 1) "Deleted 1 transaction" else "Deleted $deletedCount transactions"
            "ms" -> "$deletedCount transaksi dipadamkan"
            else -> "已删除 $deletedCount 笔账单"
        }
        val undoLabel = when (currentLang) {
            "en" -> "Undo"
            "ms" -> "Batal"
            else -> "撤销"
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("records_undo_banner"),
            shape = RoundedCornerShape(14.dp),
            color = colorScheme.inverseSurface,
            border = if (extraColors.isDark) BorderStroke(1.dp, colorScheme.outline) else null,
            shadowElevation = 6.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = deletedText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.inverseOnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        val toRestore = undoSnapshot
                        undoSnapshot = emptyList()
                        scope.launch {
                            try {
                                val restored = SharedLedgerEngine.batchRestoreTransactions(toRestore)
                                if (restored > 0) {
                                    withContext(Dispatchers.IO) {
                                        reconcileDeletedTransactionsWithSavingsGoals(toRestore, refund = false)
                                    }
                                    undoRestoreVersion++
                                    onDataChanged()
                                    val restoredMsg = when (currentLang) {
                                        "en" -> "Restored $restored transaction(s)"
                                        "ms" -> "$restored transaksi dipulihkan"
                                        else -> "已恢复 $restored 笔账单"
                                    }
                                    showPlatformToast(restoredMsg)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Undo restore failed: ${e.message}")
                                showPlatformToast(s.saveFailed)
                            }
                        }
                    },
                    modifier = Modifier.testTag("records_undo_btn")
                ) {
                    Text(
                        text = undoLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (extraColors.isDark) colorScheme.primary else colorScheme.primaryContainer
                    )
                }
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
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            textContentColor = colorScheme.onSurfaceVariant,
            title = {
                Text(
                    text = s.editTransactionTitle,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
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
                        colors = dialogFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (txToEdit.type != "transfer") {
                        Text(
                            text = s.categoryLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurfaceVariant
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
                                        color = if (selected) extraColors.heroTealContainer else colorScheme.surface,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) extraColors.heroTealContainer else colorScheme.outline
                                        ),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable { editCategory = catName }
                                    ) {
                                        Text(
                                            text = SharedStrings.localizeCategory(catName, currentLang),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) extraColors.onHeroTeal else colorScheme.onSurfaceVariant,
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
                                colors = dialogFieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    OutlinedTextField(
                        value = editDate,
                        onValueChange = { editDate = it },
                        label = { Text(s.dateLabel) },
                        placeholder = { Text("YYYY-MM-DD", color = extraColors.subtleText) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = dialogFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (accounts.isNotEmpty()) {
                        Text(
                            text = s.accountLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurfaceVariant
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
                                    color = if (selected) extraColors.heroTealContainer else colorScheme.surface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) extraColors.heroTealContainer else colorScheme.outline
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { editAccountId = acc.id }
                                ) {
                                    Text(
                                        text = SharedStrings.localizeAccountName(acc.name, currentLang),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) extraColors.onHeroTeal else colorScheme.onSurfaceVariant,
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
                        placeholder = { Text(s.notePlaceholder, color = extraColors.subtleText) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = dialogFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (txToEdit.type == "expense") {
                        val fromSavingsTitle = when (currentLang) {
                            "en" -> "Pay from Savings"
                            "ms" -> "Tolak daripada Simpanan"
                            else -> "从储蓄中扣除"
                        }
                        val fromSavingsSubtitle = when (currentLang) {
                            "en" -> "Does not reduce monthly balance"
                            "ms" -> "Tidak mengurangkan baki bulanan"
                            else -> "从已存金额中支出，不扣减本月结余"
                        }
                        val selectSavingsTitle = when (currentLang) {
                            "en" -> "Select Savings"
                            "ms" -> "Pilih Simpanan"
                            else -> "选择动用的储蓄"
                        }
                        val generalSavingsLabel = when (currentLang) {
                            "en" -> "General Savings"
                            "ms" -> "Simpanan Am"
                            else -> "一般储蓄"
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (editFromSavings) colorScheme.primaryContainer else colorScheme.background,
                            border = BorderStroke(
                                1.dp,
                                if (editFromSavings) colorScheme.primary.copy(alpha = 0.35f) else colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val next = !editFromSavings
                                            editFromSavings = next
                                            if (!next) {
                                                editSavingsGoalId = null
                                                editFixedSavingsName = null
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Savings,
                                        contentDescription = null,
                                        tint = if (editFromSavings) colorScheme.primary else extraColors.subtleText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = fromSavingsTitle,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (editFromSavings) colorScheme.onPrimaryContainer else colorScheme.onSurface
                                        )
                                        Text(
                                            text = fromSavingsSubtitle,
                                            fontSize = 11.sp,
                                            color = extraColors.subtleText
                                        )
                                    }
                                    Switch(
                                        checked = editFromSavings,
                                        onCheckedChange = { enabled ->
                                            editFromSavings = enabled
                                            if (!enabled) {
                                                editSavingsGoalId = null
                                                editFixedSavingsName = null
                                            }
                                        },
                                        modifier = Modifier.testTag("edit_switch_from_savings"),
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = extraColors.onHeroTeal,
                                            checkedTrackColor = extraColors.heroTealContainer,
                                            uncheckedThumbColor = colorScheme.surface,
                                            uncheckedTrackColor = colorScheme.outline,
                                            uncheckedBorderColor = colorScheme.outline
                                        )
                                    )
                                }

                                if (editFromSavings) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = selectSavingsTitle,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 12.dp)
                                        )
                                        SavingsGoalChipRow(
                                            goals = savingsGoals,
                                            selectedGoalId = editSavingsGoalId,
                                            defaultOptionLabel = generalSavingsLabel,
                                            onSelect = {
                                                editSavingsGoalId = it
                                                if (it != null) editFixedSavingsName = null
                                            },
                                            contentHorizontalPadding = 12.dp,
                                            fixedSavings = fixedSavingsBalances,
                                            selectedFixedSavingsName = editFixedSavingsName,
                                            onSelectFixedSavings = {
                                                editFixedSavingsName = it
                                                if (it != null) editSavingsGoalId = null
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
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
                        val nowFromSavings = editFromSavings
                        val newSelectedGoal = if (target.type == "expense" && nowFromSavings && editFixedSavingsName == null) {
                            savingsGoals.firstOrNull { it.id == editSavingsGoalId }
                        } else {
                            null
                        }
                        val newFixedSavingsName = if (target.type == "expense" && nowFromSavings && newSelectedGoal == null) {
                            editFixedSavingsName?.trim()?.takeIf { it.isNotEmpty() }
                        } else {
                            null
                        }
                        val goalsSnapshot = savingsGoals
                        editingTx = null
                        scope.launch {
                            try {
                                val updatedTags = if (target.type == "expense") {
                                    SharedLedgerEngine.withSavingsDeductTag(
                                        tags = target.tags,
                                        enabled = nowFromSavings,
                                        goalName = newSelectedGoal?.name,
                                        fixedSavingsName = newFixedSavingsName
                                    )
                                } else {
                                    target.tags
                                }
                                val updated = SharedLedgerEngine.updateTransaction(
                                    txId = target.id,
                                    newAmount = parsedAmount,
                                    newType = target.type,
                                    newCategory = editCategory.ifBlank { target.category },
                                    newDate = trimmedDate,
                                    newNote = editNote.trim(),
                                    newAccountId = editAccountId,
                                    newToAccountId = target.toAccountId,
                                    newTags = updatedTags
                                )
                                if (updated) {
                                    if (target.type == "expense") {
                                        val wasFromSavings = SharedLedgerEngine.isFromSavings(target.tags)
                                        val oldGoalName = if (wasFromSavings) {
                                            SharedLedgerEngine.extractSavingsGoalName(target.tags)
                                        } else {
                                            null
                                        }
                                        val oldGoal = if (oldGoalName != null) {
                                            goalsSnapshot.firstOrNull { it.name.trim().equals(oldGoalName, ignoreCase = true) }
                                        } else {
                                            null
                                        }
                                        withContext(Dispatchers.IO) {
                                            if (oldGoal != null && newSelectedGoal != null && oldGoal.id == newSelectedGoal.id) {
                                                val delta = target.amount - parsedAmount
                                                if (abs(delta) > 0.0001) {
                                                    SavingsGoalStore.adjustAmount(oldGoal.id, delta)
                                                }
                                            } else {
                                                if (oldGoal != null) {
                                                    SavingsGoalStore.adjustAmount(oldGoal.id, target.amount)
                                                }
                                                if (newSelectedGoal != null) {
                                                    SavingsGoalStore.adjustAmount(newSelectedGoal.id, -parsedAmount)
                                                }
                                            }
                                        }
                                    }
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
                        containerColor = extraColors.heroTealContainer,
                        contentColor = extraColors.onHeroTeal
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(s.save, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTx = null }) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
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
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            textContentColor = colorScheme.onSurfaceVariant,
            title = {
                Text(
                    text = s.deleteTransactionTitle,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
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
                    color = colorScheme.onSurfaceVariant,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = txToDelete
                        pendingDeleteTx = null
                        scope.launch {
                            try {
                                val deleted = SharedLedgerEngine.deleteTransaction(target.id)
                                if (deleted) {
                                    withContext(Dispatchers.IO) {
                                        reconcileDeletedTransactionsWithSavingsGoals(listOf(target), refund = true)
                                    }
                                    undoSnapshot = listOf(target)
                                    undoToken++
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
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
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
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            textContentColor = colorScheme.onSurfaceVariant,
            title = { Text(dialogTitle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colorScheme.onSurface) },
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
                            color = colorScheme.background,
                            border = BorderStroke(1.dp, colorScheme.outline)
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
                                    color = colorScheme.onSurface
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
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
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
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            textContentColor = colorScheme.onSurfaceVariant,
            title = { Text(dialogTitle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colorScheme.onSurface) },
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
                            color = colorScheme.background,
                            border = BorderStroke(1.dp, colorScheme.outline)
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
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Text(
                                    text = SharedStrings.localizeAccountName(acc.name, currentLang),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colorScheme.onSurface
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
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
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
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            textContentColor = colorScheme.onSurfaceVariant,
            title = { Text(confirmTitle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colorScheme.onSurface) },
            text = { Text(confirmBody, fontSize = 14.sp, color = colorScheme.onSurfaceVariant) },
            confirmButton = {
                Button(
                    enabled = !isBatchRunning,
                    onClick = {
                        val ids = selectedIds
                        val snapshot = monthTransactions.filter { it.id in ids }
                        isBatchRunning = true
                        scope.launch {
                            try {
                                val deleted = SharedLedgerEngine.batchDeleteTransactions(ids)
                                showBatchDeleteConfirm = false
                                selectedIds = emptySet()
                                if (deleted > 0) {
                                    withContext(Dispatchers.IO) {
                                        reconcileDeletedTransactionsWithSavingsGoals(snapshot, refund = true)
                                    }
                                    undoSnapshot = snapshot
                                    undoToken++
                                }
                                onDataChanged()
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
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // Batch Change Date Dialog
    if (showBatchDateDialog) {
        val dialogTitle = when (currentLang) {
            "en" -> "Change Date (${selectedIds.size})"
            "ms" -> "Tukar Tarikh (${selectedIds.size})"
            else -> "批量修改日期（已选 ${selectedIds.size} 笔）"
        }
        val yesterdayLabel = when (currentLang) {
            "en" -> "Yesterday"
            "ms" -> "Semalam"
            else -> "昨天"
        }
        val todayStr = remember { todayDateString() }
        val yesterdayStr = remember(todayStr) { shiftDays(todayStr, -1) }
        AlertDialog(
            onDismissRequest = { if (!isBatchRunning) showBatchDateDialog = false },
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            textContentColor = colorScheme.onSurfaceVariant,
            title = { Text(dialogTitle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colorScheme.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = batchDateInput,
                        onValueChange = { if (it.length <= 10) batchDateInput = it },
                        label = { Text(s.dateLabel) },
                        placeholder = { Text("YYYY-MM-DD", color = extraColors.subtleText) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = dialogFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(s.todayLabel to todayStr, yesterdayLabel to yesterdayStr).forEach { (chipLabel, chipDate) ->
                            val selected = batchDateInput.trim() == chipDate
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) colorScheme.primaryContainer else extraColors.pillSurface,
                                border = BorderStroke(1.dp, if (selected) colorScheme.primary else colorScheme.outline),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { batchDateInput = chipDate }
                            ) {
                                Text(
                                    text = chipLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) colorScheme.primary else colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isBatchRunning,
                    onClick = {
                        val trimmedDate = batchDateInput.trim()
                        if (runCatching { LocalDate.parse(trimmedDate) }.isFailure) {
                            showPlatformToast(s.invalidDateFormat)
                            return@Button
                        }
                        val ids = selectedIds.toList()
                        isBatchRunning = true
                        scope.launch {
                            try {
                                val updated = SharedLedgerEngine.batchUpdateDate(ids, trimmedDate)
                                showBatchDateDialog = false
                                selectedIds = emptySet()
                                if (updated > 0) {
                                    onDataChanged()
                                }
                                val msg = when (currentLang) {
                                    "en" -> "Updated date for $updated record(s)"
                                    "ms" -> "Tarikh dikemas kini untuk $updated rekod"
                                    else -> "已批量更新 $updated 笔账单日期"
                                }
                                showPlatformToast(msg)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Batch update date error: ${e.message}")
                                showPlatformToast(s.saveFailed)
                            } finally {
                                isBatchRunning = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extraColors.heroTealContainer,
                        contentColor = extraColors.onHeroTeal
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(s.save, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isBatchRunning,
                    onClick = { showBatchDateDialog = false }
                ) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // Batch Add Tag Dialog
    if (showBatchTagDialog) {
        val dialogTitle = when (currentLang) {
            "en" -> "Add Tag (${selectedIds.size})"
            "ms" -> "Tambah Tag (${selectedIds.size})"
            else -> "批量添加标签（已选 ${selectedIds.size} 笔）"
        }
        val tagFieldLabel = when (currentLang) {
            "en" -> "Tag"
            "ms" -> "Tag"
            else -> "标签名称"
        }
        val tagPlaceholder = when (currentLang) {
            "en" -> "e.g. #Travel, #Reimburse"
            "ms" -> "cth. #Pelancongan, #Tuntutan"
            else -> "如 #报销、#旅行"
        }
        val enterTagMsg = when (currentLang) {
            "en" -> "Please enter a tag"
            "ms" -> "Sila masukkan tag"
            else -> "请输入标签内容"
        }
        val quickTags = remember(currentLang) {
            when (currentLang) {
                "en" -> listOf("#Reimburse", "#Travel", "#Dining", "#Fixed")
                "ms" -> listOf("#Tuntutan", "#Pelancongan", "#Jamuan", "#Tetap")
                else -> listOf("#报销", "#旅行", "#聚餐", "#固定")
            }
        }
        AlertDialog(
            onDismissRequest = { if (!isBatchRunning) showBatchTagDialog = false },
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            textContentColor = colorScheme.onSurfaceVariant,
            title = { Text(dialogTitle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colorScheme.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = batchTagInput,
                        onValueChange = { if (it.length <= 24) batchTagInput = it },
                        label = { Text(tagFieldLabel) },
                        placeholder = { Text(tagPlaceholder, color = extraColors.subtleText) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = dialogFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickTags.forEach { chipTag ->
                            val selected = batchTagInput.trim().equals(chipTag, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) colorScheme.primaryContainer else extraColors.pillSurface,
                                border = BorderStroke(1.dp, if (selected) colorScheme.primary else colorScheme.outline),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { batchTagInput = chipTag }
                            ) {
                                Text(
                                    text = chipTag,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) colorScheme.primary else colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isBatchRunning,
                    onClick = {
                        val cleanTag = batchTagInput.trim()
                        if (cleanTag.isBlank()) {
                            showPlatformToast(enterTagMsg)
                            return@Button
                        }
                        val ids = selectedIds.toList()
                        isBatchRunning = true
                        scope.launch {
                            try {
                                val updated = SharedLedgerEngine.batchUpdateTags(ids, cleanTag)
                                showBatchTagDialog = false
                                selectedIds = emptySet()
                                if (updated > 0) {
                                    onDataChanged()
                                }
                                val msg = when (currentLang) {
                                    "en" -> "Added tag to $updated record(s)"
                                    "ms" -> "Tag ditambah pada $updated rekod"
                                    else -> "已为 $updated 笔账单添加标签"
                                }
                                showPlatformToast(msg)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Batch update tags error: ${e.message}")
                                showPlatformToast(s.saveFailed)
                            } finally {
                                isBatchRunning = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extraColors.heroTealContainer,
                        contentColor = extraColors.onHeroTeal
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(s.save, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isBatchRunning,
                    onClick = { showBatchTagDialog = false }
                ) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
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
    val extraColors = LocalLedgerExtraColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) tint else extraColors.subtleText,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) tint else extraColors.subtleText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun reconcileDeletedTransactionsWithSavingsGoals(
    transactions: List<LocalTransaction>,
    refund: Boolean
) {
    val goalLinked = transactions.filter { tx ->
        tx.type == "expense" &&
            tx.amount > 0.0 &&
            SharedLedgerEngine.isFromSavings(tx.tags) &&
            !SharedLedgerEngine.extractSavingsGoalName(tx.tags).isNullOrBlank()
    }
    if (goalLinked.isEmpty()) return
    val goals = SavingsGoalStore.getAll()
    if (goals.isEmpty()) return
    for (tx in goalLinked) {
        val goalName = SharedLedgerEngine.extractSavingsGoalName(tx.tags) ?: continue
        val matched = goals.firstOrNull { it.name.trim().equals(goalName, ignoreCase = true) } ?: continue
        val delta = if (refund) tx.amount else -tx.amount
        SavingsGoalStore.adjustAmount(matched.id, delta)
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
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
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    val cleanCategory = remember(tx.category) { SharedLedgerEngine.cleanCategoryName(tx.category) }
    val displayCategory = remember(cleanCategory, lang) { SharedStrings.localizeCategory(cleanCategory, lang) }
    val amountPrefix = when (tx.type) {
        "income" -> "+"
        "expense" -> "-"
        else -> ""
    }
    val amountColor = when (tx.type) {
        "income" -> extraColors.income
        "expense" -> extraColors.expense
        "savings" -> colorScheme.primary
        else -> colorScheme.onSurfaceVariant
    }
    val dateLabel = if (tx.time.length >= 5) "${tx.date} ${tx.time.take(5)}" else tx.date
    val subtitle = if (tx.note.isNotBlank()) "${tx.note.trim()} · $dateLabel" else dateLabel

    val cardBg by animateColorAsState(
        targetValue = if (isSelected) colorScheme.primaryContainer else colorScheme.surface,
        animationSpec = tween(SharedMotion.DurationFast),
        label = "record_card_bg"
    )
    val cardBorder by animateColorAsState(
        targetValue = if (isSelected) colorScheme.primary else colorScheme.outline,
        animationSpec = tween(SharedMotion.DurationFast),
        label = "record_card_border"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(16.dp),
        color = cardBg,
        border = BorderStroke(
            if (isSelected) 1.5.dp else 1.dp,
            cardBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = if (isSelectionMode) 14.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = isSelectionMode,
                enter = fadeIn(tween(SharedMotion.DurationFast)) + expandHorizontally(tween(SharedMotion.DurationStandard)),
                exit = fadeOut(tween(SharedMotion.DurationExitFast)) + shrinkHorizontally(tween(SharedMotion.DurationExitStandard))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = if (isSelected) colorScheme.primary else extraColors.subtleText,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
            }

            SharedCategoryBadge(
                category = cleanCategory,
                type = tx.type,
                size = 40.dp
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = displayCategory,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    SharedSourceBrandBadge(
                        channel = tx.channel,
                        accountName = accountName,
                        source = tx.source,
                        note = tx.note,
                        lang = lang
                    )
                    if (tx.type == "expense" && SharedLedgerEngine.isFromSavings(tx.tags)) {
                        val fromSavingsLabel = when (lang) {
                            "en" -> "Savings"
                            "ms" -> "Simpanan"
                            else -> "动用储蓄"
                        }
                        val goalName = SharedLedgerEngine.extractSavingsGoalName(tx.tags)
                        val fixedName = SharedLedgerEngine.extractFixedSavingsName(tx.tags)
                        val sourceName = goalName ?: fixedName
                        val savingsBadgeLabel = if (sourceName != null) "$fromSavingsLabel · $sourceName" else fromSavingsLabel
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colorScheme.primaryContainer,
                            border = BorderStroke(0.75.dp, colorScheme.primary.copy(alpha = 0.3f)),
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text(
                                text = savingsBadgeLabel,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    val tripName = remember(tx.tags) { TripModeStore.extractTripName(tx.tags) }
                    if (tripName != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colorScheme.secondaryContainer,
                            border = BorderStroke(0.75.dp, colorScheme.outline),
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text(
                                text = "✈️ $tripName",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = extraColors.subtleText,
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
                IconButton(
                    onClick = onRequestDelete,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = deleteLabel,
                        tint = extraColors.subtleText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
