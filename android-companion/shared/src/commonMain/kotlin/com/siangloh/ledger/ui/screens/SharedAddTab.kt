package com.siangloh.ledger.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.core.format.formatMoney
import com.siangloh.ledger.core.format.todayDateString
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.FixedSavingsBalance
import com.siangloh.ledger.data.SavingsGoal
import com.siangloh.ledger.data.SavingsGoalStore
import com.siangloh.ledger.data.SharedLedgerEngine
import com.siangloh.ledger.data.TripModeStore
import com.siangloh.ledger.data.TripRecord
import com.siangloh.ledger.data.entities.LocalAccount
import com.siangloh.ledger.data.entities.LocalCategory
import com.siangloh.ledger.parser.SmartPasteHelper
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.readPlatformClipboardText
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedBrandLogoOrNull
import com.siangloh.ledger.ui.components.SharedCategoryBadge
import com.siangloh.ledger.ui.components.SharedMotion
import com.siangloh.ledger.ui.components.SharedSegmentedTabs
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.theme.ExpenseRed
import com.siangloh.ledger.ui.theme.IncomeGreen
import com.siangloh.ledger.ui.theme.LocalLedgerExtraColors
import com.siangloh.ledger.ui.theme.Slate600
import com.siangloh.ledger.ui.theme.Slate800
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

private val TypeKeys = listOf("expense", "income", "savings", "transfer")
private val QuickAddAmounts = listOf(10, 50, 100)

@Composable
fun SharedAddTab(
    dataRevision: Int,
    onSaved: () -> Unit,
    autoSmartPasteToken: Int = 0,
    onAutoSmartPasteConsumed: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val currentLang by LocaleStateHolder.language.collectAsState()
    val s = remember(currentLang) { SharedStrings.forLanguage(currentLang) }
    val typeLabels = remember(s) { listOf(s.expense, s.income, s.savings, s.transfer) }

    var selectedTypeIndex by remember { mutableIntStateOf(0) }
    val txType = TypeKeys[selectedTypeIndex]

    var amountText by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf(todayDateString()) }
    var noteText by remember { mutableStateOf("") }
    var payFromSavings by remember { mutableStateOf(false) }
    var savingsGoals by remember { mutableStateOf<List<SavingsGoal>>(emptyList()) }
    var selectedSavingsGoalId by remember { mutableStateOf<String?>(null) }
    var fixedSavingsBalances by remember { mutableStateOf<List<FixedSavingsBalance>>(emptyList()) }
    var selectedFixedSavingsName by remember { mutableStateOf<String?>(null) }
    var activeTrip by remember { mutableStateOf<TripRecord?>(null) }
    var includeInTrip by remember { mutableStateOf(true) }
    var foreignAmountText by remember { mutableStateOf("") }
    var detectedChannel by remember { mutableStateOf<String?>(null) }

    var accounts by remember { mutableStateOf<List<LocalAccount>>(emptyList()) }
    var categories by remember { mutableStateOf<List<LocalCategory>>(emptyList()) }
    var selectedAccountId by remember { mutableStateOf<Int?>(null) }
    var selectedToAccountId by remember { mutableStateOf<Int?>(null) }
    var isAmountFocused by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit, dataRevision) {
        try {
            val (loadedGoals, loadedTrip, loadedFixedSavings) = withContext(Dispatchers.IO) {
                Triple(
                    SavingsGoalStore.getAll(),
                    TripModeStore.getActiveTrip(),
                    SharedLedgerEngine.getFixedSavingsBalances()
                )
            }
            savingsGoals = loadedGoals
            fixedSavingsBalances = loadedFixedSavings
            if (selectedSavingsGoalId != null && loadedGoals.none { it.id == selectedSavingsGoalId }) {
                selectedSavingsGoalId = null
            }
            if (selectedFixedSavingsName != null &&
                loadedFixedSavings.none { it.name.equals(selectedFixedSavingsName, ignoreCase = true) }
            ) {
                selectedFixedSavingsName = null
            }
            if (loadedTrip?.id != activeTrip?.id) {
                includeInTrip = true
                foreignAmountText = ""
            }
            activeTrip = loadedTrip
        } catch (e: CancellationException) {
            throw e
        } catch (err: Throwable) {
            println("SharedAddTab savings/trip load error: ${err.message}")
        }
    }

    LaunchedEffect(dataRevision) {
        try {
            SharedLedgerEngine.initDefaultsIfNeeded()
            val loadedAccounts = AppDatabase.getInstance().localAccountDao().getAll()
            accounts = loadedAccounts
            if (selectedAccountId == null || loadedAccounts.none { it.id == selectedAccountId }) {
                selectedAccountId = loadedAccounts.firstOrNull()?.id
            }
            if (txType == "transfer") {
                if (selectedToAccountId == null || loadedAccounts.none { it.id == selectedToAccountId }) {
                    selectedToAccountId = loadedAccounts.firstOrNull { it.id != selectedAccountId }?.id
                        ?: loadedAccounts.firstOrNull()?.id
                }
            } else if (txType == "savings") {
                if (selectedToAccountId != null && loadedAccounts.none { it.id == selectedToAccountId }) {
                    selectedToAccountId = null
                }
            } else if (selectedToAccountId == null || loadedAccounts.none { it.id == selectedToAccountId }) {
                selectedToAccountId = loadedAccounts.firstOrNull { it.id != selectedAccountId }?.id
                    ?: loadedAccounts.firstOrNull()?.id
            }
        } catch (e: CancellationException) {
            throw e
        } catch (err: Throwable) {
            println("SharedAddTab accounts load error: ${err.message}")
        }
    }

    LaunchedEffect(txType) {
        if (txType != "expense") {
            payFromSavings = false
            foreignAmountText = ""
        }
        selectedSavingsGoalId = null
        selectedFixedSavingsName = null
        if (txType == "savings") {
            selectedToAccountId = null
        } else if (txType == "transfer" && (selectedToAccountId == null || selectedToAccountId == selectedAccountId)) {
            selectedToAccountId = accounts.firstOrNull { it.id != selectedAccountId }?.id
                ?: accounts.firstOrNull()?.id
        }
    }

    LaunchedEffect(txType, dataRevision) {
        try {
            if (txType == "transfer") {
                categories = emptyList()
                selectedCategory = "内部转账"
            } else {
                SharedLedgerEngine.initDefaultsIfNeeded()
                val loaded = AppDatabase.getInstance().localCategoryDao().getByType(txType)
                categories = loaded
                if (loaded.none { it.name == selectedCategory }) {
                    selectedCategory = loaded.firstOrNull()?.name ?: ""
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (err: Throwable) {
            println("SharedAddTab categories load error: ${err.message}")
        }
    }

    fun triggerSmartPaste() {
        focusManager.clearFocus()
        val clipText = readPlatformClipboardText()
        if (clipText.isNullOrBlank()) {
            showPlatformToast(s.smartPasteEmpty)
            return
        }
        val parsed = SmartPasteHelper.parseClipboardTransaction(clipText)
        if (parsed == null) {
            showPlatformToast(s.smartPasteNoMatch)
            return
        }
        val targetTypeIdx = TypeKeys.indexOf(parsed.type).takeIf { it >= 0 } ?: 0
        selectedTypeIndex = targetTypeIdx
        amountText = formatMoney(parsed.amount, decimals = 2, grouping = false)
        foreignAmountText = ""
        selectedCategory = parsed.category
        if (parsed.date.isNotBlank()) {
            dateText = parsed.date
        }
        if (parsed.note.isNotBlank()) {
            noteText = parsed.note
        }
        detectedChannel = parsed.channel.takeIf { it.isNotBlank() }
        SmartPasteHelper.matchAccountIdForChannel(parsed.channel, accounts)?.let { matchedId ->
            selectedAccountId = matchedId
        }
        val catLabel = SharedStrings.localizeCategory(parsed.category, currentLang)
        showPlatformToast(
            SharedStrings.format2(
                s.smartPasteFilledFmt,
                catLabel,
                formatMoney(parsed.amount, decimals = 2, grouping = true)
            )
        )
    }

    var lastHandledToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(autoSmartPasteToken) {
        if (autoSmartPasteToken == 0) {
            lastHandledToken = 0
            return@LaunchedEffect
        }
        if (autoSmartPasteToken > 0 && autoSmartPasteToken != lastHandledToken) {
            lastHandledToken = autoSmartPasteToken
            if (accounts.isEmpty()) {
                runCatching {
                    SharedLedgerEngine.initDefaultsIfNeeded()
                    accounts = AppDatabase.getInstance().localAccountDao().getAll()
                }.onFailure {
                    if (it is CancellationException) throw it
                    println("SharedAddTab smart paste accounts preload error: ${it.message}")
                }
            }
            triggerSmartPaste()
            onAutoSmartPasteConsumed()
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current

    val accentColor by animateColorAsState(
        targetValue = when (txType) {
            "expense" -> extraColors.expense
            "income" -> extraColors.income
            "savings" -> colorScheme.primary
            else -> colorScheme.onSurface
        },
        animationSpec = tween(220),
        label = "addAccentColor"
    )
    val accentSolidColor by animateColorAsState(
        targetValue = when (txType) {
            "expense" -> ExpenseRed
            "income" -> IncomeGreen
            "savings" -> extraColors.heroTealContainer
            else -> if (extraColors.isDark) Slate600 else Slate800
        },
        animationSpec = tween(220),
        label = "addAccentSolidColor"
    )
    val accentSoftBg by animateColorAsState(
        targetValue = when (txType) {
            "expense" -> extraColors.expenseContainer
            "income" -> extraColors.incomeContainer
            "savings" -> colorScheme.primaryContainer
            else -> extraColors.pillSurface
        },
        animationSpec = tween(220),
        label = "addAccentSoftBg"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .testTag("add_root")
            .pointerInput(Unit) {
                detectTapGestures(onTap = { focusManager.clearFocus() })
            }
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
        // Header + Zero-Setup Smart Paste Action
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = s.newTransactionTitle,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onBackground
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colorScheme.primaryContainer,
                border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .testTag("add_btn_smart_paste")
                    .clickable { triggerSmartPaste() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = s.smartPasteButton,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.primary
                    )
                }
            }
        }

        // 4-way spring-sliding type selector
        SharedSegmentedTabs(
            options = typeLabels,
            selectedIndex = selectedTypeIndex,
            onSelect = { selectedTypeIndex = it },
            activePillColor = accentSolidColor,
            activeTextColor = Color.White,
            itemTestTagPrefix = "add_type"
        )

        // Active Trip Mode compact banner (expense only)
        val currentActiveTrip = activeTrip
        AnimatedVisibility(
            visible = txType == "expense" && currentActiveTrip != null,
            enter = SharedMotion.expandEnter(),
            exit = SharedMotion.expandExit()
        ) {
            val trip = currentActiveTrip ?: return@AnimatedVisibility
            val tripAutoLabel = when (currentLang) {
                "en" -> "Auto-tagged to trip"
                "ms" -> "Ditag automatik ke percutian"
                else -> "自动归入行程"
            }
            val tripExcludedLabel = when (currentLang) {
                "en" -> "Excluded from this trip"
                "ms" -> "Tidak dimasukkan ke percutian ini"
                else -> "本次支出不归入行程"
            }
            val foreignPlaceholder = when (currentLang) {
                "en" -> "Enter ${trip.currency} amount"
                "ms" -> "Masukkan jumlah ${trip.currency}"
                else -> "输入 ${trip.currency} 金额自动换算 MYR"
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_trip_banner"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (includeInTrip) colorScheme.primaryContainer else colorScheme.surface
                ),
                border = BorderStroke(
                    width = if (includeInTrip) 1.5.dp else 1.dp,
                    color = if (includeInTrip) colorScheme.primary.copy(alpha = 0.45f) else colorScheme.outline
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(text = trip.emoji, fontSize = 20.sp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${trip.name} · ${if (includeInTrip) tripAutoLabel else tripExcludedLabel}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (includeInTrip) colorScheme.onPrimaryContainer else colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (includeInTrip && trip.currency != "MYR" && trip.exchangeRate > 0.0) {
                                Text(
                                    text = "1 ${trip.currency} ≈ RM ${trip.exchangeRate}",
                                    fontSize = 11.sp,
                                    color = extraColors.subtleText
                                )
                            }
                        }
                        Switch(
                            checked = includeInTrip,
                            onCheckedChange = { enabled ->
                                includeInTrip = enabled
                                if (!enabled) foreignAmountText = ""
                            },
                            modifier = Modifier.testTag("add_switch_trip_mode"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = colorScheme.onPrimary,
                                checkedTrackColor = colorScheme.primary,
                                uncheckedThumbColor = colorScheme.surface,
                                uncheckedTrackColor = colorScheme.surfaceVariant,
                                uncheckedBorderColor = colorScheme.outline
                            )
                        )
                    }

                    AnimatedVisibility(
                        visible = includeInTrip && trip.currency != "MYR" && trip.exchangeRate > 0.0,
                        enter = SharedMotion.expandEnter(),
                        exit = SharedMotion.expandExit()
                    ) {
                        OutlinedTextField(
                            value = foreignAmountText,
                            onValueChange = { raw ->
                                val sanitized = sanitizeDecimalInput(raw)
                                if (sanitized != null) {
                                    foreignAmountText = sanitized
                                    val foreignVal = sanitized.toDoubleOrNull()
                                    if (foreignVal != null && foreignVal > 0.0) {
                                        val convertedMyr = TripModeStore.convertForeignToMyr(
                                            foreignAmount = foreignVal,
                                            exchangeRate = trip.exchangeRate
                                        )
                                        amountText = formatMoney(convertedMyr, decimals = 2, grouping = false)
                                    } else {
                                        amountText = ""
                                    }
                                }
                            },
                            prefix = {
                                Text(
                                    text = "${trip.currency} ",
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.primary
                                )
                            },
                            placeholder = {
                                Text(
                                    text = foreignPlaceholder,
                                    fontSize = 12.sp,
                                    color = extraColors.subtleText
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = colorScheme.surface,
                                unfocusedContainerColor = colorScheme.surface,
                                focusedBorderColor = colorScheme.primary,
                                unfocusedBorderColor = colorScheme.outline,
                                focusedTextColor = colorScheme.onSurface,
                                unfocusedTextColor = colorScheme.onSurface,
                                cursorColor = colorScheme.primary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("add_trip_foreign_amount")
                        )
                    }
                }
            }
        }

        // Amount input card + quick-add chips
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
                    text = s.amountLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = extraColors.subtleText
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "RM",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (amountText.isEmpty()) {
                            Text(
                                text = "0.00",
                                fontSize = 34.sp,
                                fontWeight = FontWeight.Bold,
                                color = extraColors.subtleText,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                        BasicTextField(
                            value = amountText,
                            onValueChange = { raw ->
                                val sanitized = sanitizeDecimalInput(raw)
                                if (sanitized != null) {
                                    amountText = sanitized
                                    foreignAmountText = ""
                                }
                            },
                            singleLine = true,
                            cursorBrush = SolidColor(accentColor),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                            textStyle = TextStyle(
                                fontSize = 34.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface,
                                fontFeatureSettings = "tnum"
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { isAmountFocused = it.isFocused }
                        )
                    }
                    if (amountText.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                amountText = ""
                                foreignAmountText = ""
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear amount",
                                tint = extraColors.subtleText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Quick-add chips + keyboard-dismiss Done chip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QuickAddAmounts.forEach { increment ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = accentSoftBg,
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .testTag("add_quick_$increment")
                                .clickable {
                                    val current = amountText.toDoubleOrNull() ?: 0.0
                                    val updated = current + increment
                                    amountText = formatMoney(updated, decimals = 2, grouping = false)
                                    foreignAmountText = ""
                                }
                        ) {
                            Text(
                                text = "+$increment",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = accentColor,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }
                    if (isAmountFocused) {
                        Spacer(Modifier.weight(1f))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = extraColors.pillSurface,
                            border = BorderStroke(1.dp, colorScheme.outline),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { focusManager.clearFocus() }
                        ) {
                            Text(
                                text = s.done,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }

        // Category grid (hidden for internal transfers)
        AnimatedVisibility(
            visible = txType != "transfer",
            enter = SharedMotion.expandEnter(),
            exit = SharedMotion.expandExit()
        ) {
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
                        text = s.categoryLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = extraColors.subtleText
                    )

                    val rows = remember(categories) { categories.chunked(4) }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        rows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { cat ->
                                    val isSelected = cat.name == selectedCategory
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (isSelected) accentSoftBg else colorScheme.surfaceContainerLow)
                                            .border(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) accentColor else colorScheme.outline,
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                            .clickable { selectedCategory = cat.name }
                                            .padding(vertical = 10.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        SharedCategoryBadge(
                                            category = cat.name,
                                            type = txType,
                                            size = 38.dp
                                        )
                                        Text(
                                            text = SharedStrings.localizeCategory(cat.name, currentLang),
                                            fontSize = 11.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) accentColor else colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                                repeat(4 - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = txType == "transfer",
            enter = SharedMotion.expandEnter(),
            exit = SharedMotion.expandExit()
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                border = BorderStroke(1.dp, colorScheme.outline),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(extraColors.pillSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = s.internalTransferTitle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = s.internalTransferDesc,
                            fontSize = 12.sp,
                            color = extraColors.subtleText
                        )
                    }
                }
            }
        }

        // Account selector card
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
                    .padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val primaryAccountLabel = when (txType) {
                    "transfer", "savings" -> s.fromAccountLabel
                    "income" -> s.depositToLabel
                    else -> s.paidWithLabel
                }
                Text(
                    text = primaryAccountLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = extraColors.subtleText,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                AccountChipRow(
                    accounts = accounts,
                    selectedId = selectedAccountId,
                    lang = currentLang,
                    accentColor = accentColor,
                    accentSoftBg = accentSoftBg,
                    onSelect = { selectedAccountId = it }
                )

                AnimatedVisibility(
                    visible = txType == "transfer" || txType == "savings",
                    enter = SharedMotion.expandEnter(),
                    exit = SharedMotion.expandExit()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = if (txType == "transfer") s.toAccountLabel else s.destinationAccountOptional,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = extraColors.subtleText,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        AccountChipRow(
                            accounts = accounts,
                            selectedId = selectedToAccountId,
                            lang = currentLang,
                            accentColor = accentColor,
                            accentSoftBg = accentSoftBg,
                            onSelect = { id ->
                                selectedToAccountId = if (txType == "savings" && selectedToAccountId == id) null else id
                            }
                        )
                    }
                }
            }
        }

        // Pay from Savings toggle + goal selector (expense only)
        AnimatedVisibility(
            visible = txType == "expense",
            enter = SharedMotion.expandEnter(),
            exit = SharedMotion.expandExit()
        ) {
            val fromSavingsTitle = when (currentLang) {
                "en" -> "Pay from Savings"
                "ms" -> "Tolak daripada Simpanan"
                else -> "从储蓄中扣除"
            }
            val fromSavingsSubtitle = when (currentLang) {
                "en" -> "Spend from saved funds without reducing monthly balance"
                "ms" -> "Dibelanjakan daripada simpanan tanpa mengurangkan baki bulanan"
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
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = if (payFromSavings) colorScheme.primaryContainer else colorScheme.surface),
                border = BorderStroke(
                    width = if (payFromSavings) 1.5.dp else 1.dp,
                    color = if (payFromSavings) colorScheme.primary.copy(alpha = 0.45f) else colorScheme.outline
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = !payFromSavings
                                payFromSavings = next
                                if (!next) {
                                    selectedSavingsGoalId = null
                                    selectedFixedSavingsName = null
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (payFromSavings) colorScheme.primary.copy(alpha = 0.16f) else extraColors.pillSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Savings,
                                contentDescription = null,
                                tint = if (payFromSavings) colorScheme.primary else extraColors.subtleText,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = fromSavingsTitle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (payFromSavings) colorScheme.onPrimaryContainer else colorScheme.onSurface
                            )
                            Text(
                                text = fromSavingsSubtitle,
                                fontSize = 11.sp,
                                color = extraColors.subtleText
                            )
                        }
                        Switch(
                            checked = payFromSavings,
                            onCheckedChange = { enabled ->
                                payFromSavings = enabled
                                if (!enabled) {
                                    selectedSavingsGoalId = null
                                    selectedFixedSavingsName = null
                                }
                            },
                            modifier = Modifier.testTag("add_switch_from_savings"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = colorScheme.onPrimary,
                                checkedTrackColor = colorScheme.primary,
                                uncheckedThumbColor = colorScheme.surface,
                                uncheckedTrackColor = colorScheme.surfaceVariant,
                                uncheckedBorderColor = colorScheme.outline
                            )
                        )
                    }

                    AnimatedVisibility(
                        visible = payFromSavings,
                        enter = SharedMotion.expandEnter(),
                        exit = SharedMotion.expandExit()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = selectSavingsTitle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            SavingsGoalChipRow(
                                goals = savingsGoals,
                                selectedGoalId = selectedSavingsGoalId,
                                defaultOptionLabel = generalSavingsLabel,
                                onSelect = {
                                    selectedSavingsGoalId = it
                                    if (it != null) selectedFixedSavingsName = null
                                },
                                fixedSavings = fixedSavingsBalances,
                                selectedFixedSavingsName = selectedFixedSavingsName,
                                onSelectFixedSavings = {
                                    selectedFixedSavingsName = it
                                    if (it != null) selectedSavingsGoalId = null
                                }
                            )
                        }
                    }
                }
            }
        }

        // Optional Deposit to Savings Goal selector (savings only)
        AnimatedVisibility(
            visible = txType == "savings" && savingsGoals.isNotEmpty(),
            enter = SharedMotion.expandEnter(),
            exit = SharedMotion.expandExit()
        ) {
            val depositGoalTitle = when (currentLang) {
                "en" -> "Deposit to Goal (Optional)"
                "ms" -> "Simpan ke Matlamat (Pilihan)"
                else -> "存入目标 (可选)"
            }
            val noneLabel = when (currentLang) {
                "en" -> "None"
                "ms" -> "Tiada"
                else -> "不指定"
            }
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
                        .padding(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = depositGoalTitle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = extraColors.subtleText,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    SavingsGoalChipRow(
                        goals = savingsGoals,
                        selectedGoalId = selectedSavingsGoalId,
                        defaultOptionLabel = noneLabel,
                        onSelect = { selectedSavingsGoalId = it }
                    )
                }
            }
        }

        // Date & Note card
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = dateText,
                        onValueChange = { if (it.length <= 10) dateText = it },
                        label = { Text(s.dateLabel) },
                        placeholder = { Text("YYYY-MM-DD") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.CalendarToday,
                                contentDescription = null,
                                tint = extraColors.subtleText,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accentColor,
                            unfocusedBorderColor = colorScheme.outline,
                            focusedLabelColor = accentColor,
                            unfocusedLabelColor = extraColors.subtleText,
                            focusedTextColor = colorScheme.onSurface,
                            unfocusedTextColor = colorScheme.onSurface
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = extraColors.pillSurface,
                        border = BorderStroke(1.dp, colorScheme.outline),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { dateText = todayDateString() }
                    ) {
                        Text(
                            text = s.todayLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(s.noteLabel) },
                    placeholder = { Text(s.notePlaceholder) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = extraColors.subtleText,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accentColor,
                        unfocusedBorderColor = colorScheme.outline,
                        focusedLabelColor = accentColor,
                        unfocusedLabelColor = extraColors.subtleText,
                        focusedTextColor = colorScheme.onSurface,
                        unfocusedTextColor = colorScheme.onSurface
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        }

        // Sticky Save button bar (always visible & hittable without scrolling)
        Surface(
            color = colorScheme.surface,
            border = BorderStroke(1.dp, colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = {
                    focusManager.clearFocus()
                    val parsedAmount = amountText.toDoubleOrNull()
                    if (parsedAmount == null || !parsedAmount.isFinite() || parsedAmount <= 0.0) {
                        showPlatformToast(s.enterAmountGtZero)
                        return@Button
                    }
                    if (txType == "transfer") {
                        if (selectedAccountId == null || selectedToAccountId == null) {
                            showPlatformToast(s.selectBothAccounts)
                            return@Button
                        }
                        if (selectedAccountId == selectedToAccountId) {
                            showPlatformToast(s.accountsMustDiffer)
                            return@Button
                        }
                    } else if (txType == "savings" && selectedToAccountId != null && selectedAccountId == selectedToAccountId) {
                        showPlatformToast(s.accountsMustDiffer)
                        return@Button
                    }
                    val cleanDate = dateText.trim().ifBlank { todayDateString() }
                    if (runCatching { LocalDate.parse(cleanDate) }.isFailure) {
                        showPlatformToast(s.invalidDateFormat)
                        return@Button
                    }
                    val effectiveCategory = if (txType == "transfer") {
                        "内部转账"
                    } else {
                        selectedCategory.ifBlank { categories.firstOrNull()?.name ?: "其他" }
                    }

                    val selectedGoal = if (selectedFixedSavingsName == null) {
                        savingsGoals.firstOrNull { it.id == selectedSavingsGoalId }
                    } else {
                        null
                    }
                    val selectedFixedName = if (txType == "expense" && payFromSavings && selectedGoal == null) {
                        selectedFixedSavingsName?.trim()?.takeIf { it.isNotEmpty() }
                    } else {
                        null
                    }
                    val baseTags = if (txType == "expense" && payFromSavings) {
                        SharedLedgerEngine.withSavingsDeductTag(
                            tags = "",
                            enabled = true,
                            goalName = selectedGoal?.name,
                            fixedSavingsName = selectedFixedName
                        )
                    } else {
                        ""
                    }
                    val tripForSave = if (txType == "expense" && includeInTrip) activeTrip else null
                    val effectiveTags = TripModeStore.withTripTag(baseTags, tripForSave?.name)
                    val foreignVal = foreignAmountText.trim().toDoubleOrNull()
                    val rawNote = noteText.trim()
                    val effectiveNote = if (
                        tripForSave != null &&
                        tripForSave.currency != "MYR" &&
                        foreignVal != null &&
                        foreignVal > 0.0
                    ) {
                        val formattedForeign = formatMoney(foreignVal, decimals = 2, grouping = false)
                            .trimEnd('0')
                            .trimEnd('.')
                        val foreignBadge = "[${tripForSave.currency} $formattedForeign]"
                        when {
                            rawNote.contains(foreignBadge) -> rawNote
                            rawNote.isBlank() -> foreignBadge
                            else -> "$rawNote $foreignBadge"
                        }
                    } else {
                        rawNote
                    }
                    val shouldDeductGoal = txType == "expense" && payFromSavings && selectedGoal != null && selectedFixedName == null
                    val shouldDepositGoal = txType == "savings" && selectedGoal != null

                    isSaving = true
                    scope.launch {
                        try {
                            SharedLedgerEngine.recordTransaction(
                                date = cleanDate,
                                type = txType,
                                category = effectiveCategory,
                                amount = parsedAmount,
                                note = effectiveNote,
                                tags = effectiveTags,
                                accountId = selectedAccountId,
                                toAccountId = if (txType == "transfer" || txType == "savings") selectedToAccountId else null,
                                source = if (detectedChannel != null) "smart_paste" else "manual",
                                channel = detectedChannel
                            )
                            if (shouldDeductGoal && selectedGoal != null) {
                                withContext(Dispatchers.IO) {
                                    SavingsGoalStore.adjustAmount(selectedGoal.id, -parsedAmount)
                                }
                                savingsGoals = withContext(Dispatchers.IO) { SavingsGoalStore.getAll() }
                            } else if (shouldDepositGoal && selectedGoal != null) {
                                withContext(Dispatchers.IO) {
                                    SavingsGoalStore.adjustAmount(selectedGoal.id, parsedAmount)
                                }
                                savingsGoals = withContext(Dispatchers.IO) { SavingsGoalStore.getAll() }
                            }
                            amountText = ""
                            foreignAmountText = ""
                            noteText = ""
                            payFromSavings = false
                            selectedSavingsGoalId = null
                            selectedFixedSavingsName = null
                            detectedChannel = null
                            showPlatformToast(SharedStrings.format1(s.savedAmountFmt, formatMoney(parsedAmount)))
                            onSaved()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            println("SharedAddTab save error: ${e.message}")
                            showPlatformToast(s.saveFailed)
                        } finally {
                            isSaving = false
                        }
                    }
                },
                enabled = !isSaving,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentSolidColor,
                    contentColor = Color.White,
                    disabledContainerColor = colorScheme.surfaceVariant,
                    disabledContentColor = extraColors.subtleText
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .height(50.dp)
                    .testTag("add_btn_save")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = SharedStrings.format1(s.saveTypeFmt, typeLabels[selectedTypeIndex]),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
internal fun SavingsGoalChipRow(
    goals: List<SavingsGoal>,
    selectedGoalId: String?,
    defaultOptionLabel: String,
    onSelect: (String?) -> Unit,
    contentHorizontalPadding: androidx.compose.ui.unit.Dp = 16.dp,
    fixedSavings: List<FixedSavingsBalance> = emptyList(),
    selectedFixedSavingsName: String? = null,
    onSelectFixedSavings: ((String?) -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = contentHorizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "__general_savings__") {
            val isSelected = selectedGoalId == null && selectedFixedSavingsName == null
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isSelected) extraColors.heroTealContainer else colorScheme.surface,
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) extraColors.heroTealContainer else colorScheme.outline
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .testTag("savings_goal_chip_general")
                    .clickable {
                        onSelect(null)
                        onSelectFixedSavings?.invoke(null)
                    }
            ) {
                Text(
                    text = defaultOptionLabel,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) extraColors.onHeroTeal else colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
        items(goals, key = { "goal_${it.id}" }) { goal ->
            val isSelected = goal.id == selectedGoalId && selectedFixedSavingsName == null
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isSelected) extraColors.heroTealContainer else colorScheme.surface,
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) extraColors.heroTealContainer else colorScheme.outline
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .testTag("savings_goal_chip_${goal.id}")
                    .clickable {
                        onSelectFixedSavings?.invoke(null)
                        onSelect(goal.id)
                    }
            ) {
                Text(
                    text = "${goal.emoji} ${goal.name} · RM ${formatMoney(goal.currentAmount)}",
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) extraColors.onHeroTeal else colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
        if (onSelectFixedSavings != null) {
            items(fixedSavings, key = { "fixed_${it.id}" }) { fs ->
                val isSelected = selectedFixedSavingsName != null &&
                    selectedFixedSavingsName.equals(fs.name, ignoreCase = true)
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isSelected) extraColors.heroTealContainer else colorScheme.surface,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) extraColors.heroTealContainer else colorScheme.outline
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .testTag("fixed_savings_chip_${fs.id}")
                        .clickable {
                            onSelect(null)
                            onSelectFixedSavings(fs.name)
                        }
                ) {
                    Text(
                        text = "🏦 ${fs.name} · RM ${formatMoney(fs.availableBalance)}",
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) extraColors.onHeroTeal else colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
            val orphanFixedName = selectedFixedSavingsName?.trim()?.takeIf { name ->
                name.isNotEmpty() && fixedSavings.none { it.name.equals(name, ignoreCase = true) }
            }
            if (orphanFixedName != null) {
                item(key = "__fixed_orphan__") {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = extraColors.heroTealContainer,
                        border = BorderStroke(
                            width = 1.5.dp,
                            color = extraColors.heroTealContainer
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .testTag("fixed_savings_chip_orphan")
                            .clickable {
                                onSelect(null)
                                onSelectFixedSavings(orphanFixedName)
                            }
                    ) {
                        Text(
                            text = "🏦 $orphanFixedName",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = extraColors.onHeroTeal,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountChipRow(
    accounts: List<LocalAccount>,
    selectedId: Int?,
    lang: String,
    accentColor: Color,
    accentSoftBg: Color,
    onSelect: (Int) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(accounts, key = { it.id }) { acc ->
            val isSelected = acc.id == selectedId
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) accentSoftBg else colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) accentColor else colorScheme.outline
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(acc.id) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!SharedBrandLogoOrNull(accountName = acc.name, size = 18.dp)) {
                        Icon(
                            imageVector = accountTypeIcon(acc.type),
                            contentDescription = null,
                            tint = if (isSelected) accentColor else extraColors.subtleText,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = SharedStrings.localizeAccountName(acc.name, lang),
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) accentColor else colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun accountTypeIcon(type: String): ImageVector = when (type) {
    "e_wallet", "ewallet" -> Icons.Rounded.AccountBalanceWallet
    "savings", "bank" -> Icons.Rounded.AccountBalance
    "credit_card" -> Icons.Rounded.CreditCard
    "cash" -> Icons.Rounded.Payments
    "investment" -> Icons.AutoMirrored.Rounded.TrendingUp
    else -> Icons.Rounded.Savings
}

private fun sanitizeDecimalInput(raw: String): String? {
    if (raw.isEmpty()) return ""
    var dotSeen = false
    var fracCount = 0
    val sb = StringBuilder(raw.length)
    for (ch in raw) {
        when {
            ch.isDigit() -> {
                if (dotSeen) {
                    if (fracCount >= 2) return null
                    fracCount++
                }
                sb.append(ch)
            }
            ch == '.' -> {
                if (dotSeen) return null
                dotSeen = true
                if (sb.isEmpty()) sb.append('0')
                sb.append('.')
            }
            else -> return null
        }
    }
    return sb.toString()
}
