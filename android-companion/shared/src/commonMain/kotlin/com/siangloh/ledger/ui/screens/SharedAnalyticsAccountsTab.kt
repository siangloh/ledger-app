package com.siangloh.ledger.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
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
import com.siangloh.ledger.data.BudgetLevel
import com.siangloh.ledger.data.BudgetStore
import com.siangloh.ledger.data.SharedAccountItem
import com.siangloh.ledger.data.SharedAccountsSummary
import com.siangloh.ledger.data.SharedLedgerEngine
import com.siangloh.ledger.data.SharedOverviewStats
import com.siangloh.ledger.data.entities.LocalAccount
import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedAnimatedAmountText
import com.siangloh.ledger.ui.components.SharedBrandLogoOrNull
import com.siangloh.ledger.ui.components.SharedCategoryBadge
import com.siangloh.ledger.ui.components.SharedMonthSwitcher
import com.siangloh.ledger.ui.components.SharedMotion
import com.siangloh.ledger.ui.components.SharedSegmentedTabs
import com.siangloh.ledger.ui.components.SharedSourceBrandHelper
import com.siangloh.ledger.ui.components.rememberAnimatedProgress
import com.siangloh.ledger.ui.i18n.LedgerUiStrings
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.theme.ExpenseRed
import com.siangloh.ledger.ui.theme.LocalLedgerExtraColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val DonutPalette = listOf(
    Color(0xFF0F766E),
    Color(0xFFDC2626),
    Color(0xFFD97706),
    Color(0xFF2563EB),
    Color(0xFF7C3AED),
    Color(0xFFDB2777),
    Color(0xFF059669),
    Color(0xFF64748B)
)

private data class CategorySlice(
    val category: String,
    val amount: Double,
    val ratio: Float,
    val color: Color
)

private data class AccountGroupDef(
    val typeKey: String,
    val label: String,
    val icon: ImageVector
)

private val AccountGroups = listOf(
    AccountGroupDef("e_wallet", "E-Wallet", Icons.Rounded.AccountBalanceWallet),
    AccountGroupDef("savings", "Bank", Icons.Rounded.AccountBalance),
    AccountGroupDef("credit_card", "Credit Card", Icons.Rounded.CreditCard),
    AccountGroupDef("cash", "Cash", Icons.Rounded.Payments),
    AccountGroupDef("investment", "Investment", Icons.AutoMirrored.Rounded.TrendingUp),
    AccountGroupDef("other", "Other", Icons.Rounded.Savings)
)

private data class PopularInstitutionPreset(
    val name: String,
    val type: String,
    val brandKey: String
)

private val PopularInstitutions = listOf(
    PopularInstitutionPreset("GXBank", "savings", "gxbank"),
    PopularInstitutionPreset("Moomoo", "investment", "moomoo"),
    PopularInstitutionPreset("Maybank / MAE", "savings", "maybank"),
    PopularInstitutionPreset("Public Bank", "savings", "public_bank"),
    PopularInstitutionPreset("Touch 'n Go", "e_wallet", "tng"),
    PopularInstitutionPreset("CIMB Bank", "savings", "cimb"),
    PopularInstitutionPreset("HLB", "savings", "hlb"),
    PopularInstitutionPreset("RHB", "savings", "rhb"),
    PopularInstitutionPreset("Boost Bank", "savings", "boost_bank"),
    PopularInstitutionPreset("AEON Bank", "savings", "aeon_bank"),
    PopularInstitutionPreset("Wise", "e_wallet", "wise"),
    PopularInstitutionPreset("BigPay", "e_wallet", "bigpay"),
    PopularInstitutionPreset("GrabPay", "e_wallet", "grab"),
    PopularInstitutionPreset("ShopeePay", "e_wallet", "shopee"),
    PopularInstitutionPreset("Setel", "e_wallet", "setel"),
    PopularInstitutionPreset("Alipay", "e_wallet", "alipay"),
    PopularInstitutionPreset("WeChat Pay", "e_wallet", "wechat"),
    PopularInstitutionPreset("YouTrip", "e_wallet", "youtrip"),
    PopularInstitutionPreset("Revolut", "e_wallet", "revolut"),
    PopularInstitutionPreset("PayPal", "e_wallet", "paypal"),
    PopularInstitutionPreset("DBS", "savings", "dbs"),
    PopularInstitutionPreset("TrueMoney", "e_wallet", "truemoney"),
    PopularInstitutionPreset("LINE Pay", "e_wallet", "linepay"),
    PopularInstitutionPreset("PayPay", "e_wallet", "paypay")
)

@Composable
fun SharedAnalyticsAccountsTab(
    dataRevision: Int,
    onDataChanged: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val currentLang by LocaleStateHolder.language.collectAsState()
    val s = remember(currentLang) { SharedStrings.forLanguage(currentLang) }
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current

    var selectedSubTab by remember { mutableIntStateOf(0) }
    var selectedMonth by remember { mutableStateOf(currentMonthString()) }
    var slideDir by remember { mutableIntStateOf(0) }
    var hideBalances by remember { mutableStateOf(false) }

    var stats by remember { mutableStateOf<SharedOverviewStats?>(null) }
    var monthTxs by remember { mutableStateOf<List<LocalTransaction>>(emptyList()) }
    var accountsSummary by remember { mutableStateOf<SharedAccountsSummary?>(null) }
    var categoryBudgets by remember { mutableStateOf<Map<String, Double>>(BudgetStore.getCategoryBudgets()) }

    var editingAccount by remember { mutableStateOf<LocalAccount?>(null) }
    var editBalanceText by remember { mutableStateOf("") }
    var pendingDeleteAccount by remember { mutableStateOf<LocalAccount?>(null) }

    var showAddAccountDialog by remember { mutableStateOf(false) }
    var newAccountName by remember { mutableStateOf("") }
    var newAccountType by remember { mutableStateOf("cash") }
    var newAccountBalance by remember { mutableStateOf("") }

    var editingBudgetCategory by remember { mutableStateOf<String?>(null) }
    var categoryBudgetInput by remember { mutableStateOf("") }

    LaunchedEffect(selectedMonth, dataRevision) {
        try {
            val (loadedStats, loadedTxs, loadedAccounts) = withContext(Dispatchers.IO) {
                SharedLedgerEngine.initDefaultsIfNeeded()
                val db = AppDatabase.getInstance()
                Triple(
                    SharedLedgerEngine.getOverviewStats(selectedMonth, db),
                    db.localTransactionDao().getByMonth("$selectedMonth%"),
                    SharedLedgerEngine.getAccountsSummary(selectedMonth, db)
                )
            }
            stats = loadedStats
            monthTxs = loadedTxs
            accountsSummary = loadedAccounts
            categoryBudgets = BudgetStore.getCategoryBudgets()
        } catch (e: CancellationException) {
            throw e
        } catch (err: Throwable) {
            println("SharedAnalyticsAccountsTab load error: ${err.message}")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .testTag("analytics_root")
            .pointerInput(Unit) {
                detectTapGestures(onTap = { focusManager.clearFocus() })
            }
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SharedSegmentedTabs(
            options = listOf(s.cashflowTab, s.accountsTab),
            selectedIndex = selectedSubTab,
            onSelect = { selectedSubTab = it },
            itemTestTagPrefix = "analytics_subtab"
        )

        Crossfade(
            targetState = selectedSubTab,
            animationSpec = tween(SharedMotion.DurationStandard),
            label = "analytics_subtab"
        ) { subTab ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (subTab == 0) {
                    CashflowSection(
                        selectedMonth = selectedMonth,
                        slideDir = slideDir,
                        onPrevMonth = {
                            slideDir = -1
                            selectedMonth = shiftMonth(selectedMonth, -1)
                        },
                        onNextMonth = {
                            slideDir = 1
                            selectedMonth = shiftMonth(selectedMonth, 1)
                        },
                        stats = stats,
                        monthTransactions = monthTxs,
                        categoryBudgets = categoryBudgets,
                        onTapCategory = { cat ->
                            editingBudgetCategory = cat
                            val existing = categoryBudgets[cat] ?: 0.0
                            categoryBudgetInput = if (existing > 0.0) {
                                formatMoney(existing, decimals = 2, grouping = false)
                            } else {
                                ""
                            }
                        },
                        lang = currentLang,
                        s = s
                    )
                } else {
                    AccountsSection(
                        summary = accountsSummary,
                        hideBalances = hideBalances,
                        onToggleHide = { hideBalances = !hideBalances },
                        onTapAddAccount = {
                            newAccountName = ""
                            newAccountType = "cash"
                            newAccountBalance = ""
                            showAddAccountDialog = true
                        },
                        onTapAccount = { acc ->
                            editingAccount = acc
                            editBalanceText = formatMoney(acc.balance, decimals = 2, grouping = false)
                        },
                        lang = currentLang,
                        s = s
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }

    val targetAccount = editingAccount
    if (targetAccount != null) {
        AlertDialog(
            onDismissRequest = { editingAccount = null },
            containerColor = colorScheme.surface,
            title = {
                Text(
                    text = s.adjustBalanceTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column(
                    modifier = Modifier.pointerInput(Unit) {
                        detectTapGestures(onTap = { focusManager.clearFocus() })
                    },
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = SharedStrings.localizeAccountName(targetAccount.name, currentLang),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurfaceVariant
                    )
                    val isEditNegative = editBalanceText.trim().startsWith("-")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isEditNegative) extraColors.expenseContainer else colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (isEditNegative) extraColors.expense.copy(alpha = 0.4f) else colorScheme.outline
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .testTag("adjust_balance_sign_toggle")
                                .clickable {
                                    val trimmed = editBalanceText.trim()
                                    editBalanceText = if (trimmed.startsWith("-")) {
                                        trimmed.removePrefix("-")
                                    } else {
                                        "-$trimmed"
                                    }
                                }
                        ) {
                            Text(
                                text = "+/-",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isEditNegative) extraColors.expense else colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)
                            )
                        }
                        OutlinedTextField(
                            value = editBalanceText,
                            onValueChange = { editBalanceText = it },
                            label = { Text(s.currentBalanceLabel) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colorScheme.primary,
                                unfocusedBorderColor = colorScheme.outline,
                                focusedLabelColor = colorScheme.primary,
                                unfocusedLabelColor = colorScheme.onSurfaceVariant,
                                focusedTextColor = colorScheme.onSurface,
                                unfocusedTextColor = colorScheme.onSurface
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    TextButton(
                        onClick = {
                            val totalAccounts = accountsSummary?.items?.size ?: 0
                            if (totalAccounts <= 1) {
                                showPlatformToast(s.cannotDeleteLastAccount)
                            } else {
                                editingAccount = null
                                pendingDeleteAccount = targetAccount
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = extraColors.expense,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = s.delete,
                            color = extraColors.expense,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = editBalanceText.trim().toDoubleOrNull()
                        if (parsed == null || !parsed.isFinite()) {
                            showPlatformToast(s.enterValidNumber)
                            return@Button
                        }
                        scope.launch {
                            try {
                                val updated = SharedLedgerEngine.adjustAccountBalance(
                                    accountId = targetAccount.id,
                                    newBalance = parsed
                                )
                                if (updated) {
                                    editingAccount = null
                                    showPlatformToast(s.balanceUpdated)
                                    onDataChanged()
                                } else {
                                    showPlatformToast(s.balanceUpdateFailed)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Update account balance failed: ${e.message}")
                                showPlatformToast(s.balanceUpdateFailed)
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
                TextButton(onClick = { editingAccount = null }) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    val accToDelete = pendingDeleteAccount
    if (accToDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteAccount = null },
            containerColor = colorScheme.surface,
            title = {
                Text(
                    text = s.delete,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = SharedStrings.format1(
                        s.deleteAccountConfirmFmt,
                        SharedStrings.localizeAccountName(accToDelete.name, currentLang)
                    ),
                    fontSize = 14.sp,
                    color = colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val totalAccounts = accountsSummary?.items?.size ?: 0
                        if (totalAccounts <= 1) {
                            pendingDeleteAccount = null
                            showPlatformToast(s.cannotDeleteLastAccount)
                            return@Button
                        }
                        val targetId = accToDelete.id
                        pendingDeleteAccount = null
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    SharedLedgerEngine.deleteAccount(targetId)
                                }
                                showPlatformToast(s.accountDeleted)
                                onDataChanged()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Delete account failed: ${e.message}")
                                showPlatformToast(s.balanceUpdateFailed)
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
                TextButton(onClick = { pendingDeleteAccount = null }) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showAddAccountDialog) {
        val isEn = currentLang == "en"
        val isMs = currentLang == "ms"
        val popularInstitutionsLabel = when {
            isEn -> "Popular Banks / Wallets / Brokers"
            isMs -> "Bank / E-Dompet / Broker Popular"
            else -> "热门银行 / 钱包 / 券商"
        }
        val accountTypeOptions = listOf(
            "cash" to s.groupCash,
            "savings" to s.groupBank,
            "e_wallet" to s.groupEWallet,
            "credit_card" to s.groupCreditCard,
            "investment" to s.groupInvestment
        )
        AlertDialog(
            onDismissRequest = { showAddAccountDialog = false },
            containerColor = colorScheme.surface,
            title = {
                Text(
                    text = s.addAccountTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = popularInstitutionsLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurfaceVariant
                    )
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(PopularInstitutions, key = { it.name }) { preset ->
                            val badgeStyle = remember(preset.brandKey, preset.name, currentLang, extraColors.isDark) {
                                SharedSourceBrandHelper.resolveBadgeStyle(
                                    channel = preset.brandKey,
                                    accountName = preset.name,
                                    source = "manual",
                                    note = "",
                                    lang = currentLang,
                                    isDark = extraColors.isDark
                                )
                            }
                            val isSelected = newAccountName.trim().equals(preset.name, ignoreCase = true)
                            val accentColor = badgeStyle?.contentColor ?: colorScheme.primary
                            val chipBg = if (isSelected) {
                                badgeStyle?.containerColor ?: colorScheme.primaryContainer
                            } else {
                                badgeStyle?.containerColor?.let { base ->
                                    base.copy(alpha = if (extraColors.isDark) base.alpha * 0.55f else 0.5f)
                                } ?: colorScheme.surfaceVariant
                            }
                            val chipBorder = if (isSelected) {
                                accentColor
                            } else {
                                badgeStyle?.borderColor ?: colorScheme.outline
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = chipBg,
                                border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, chipBorder),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        newAccountName = preset.name
                                        newAccountType = preset.type
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (!SharedBrandLogoOrNull(accountName = preset.name, size = 16.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(accentColor)
                                        )
                                    }
                                    Text(
                                        text = preset.name,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = accentColor,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newAccountName,
                        onValueChange = { if (it.length <= 32) newAccountName = it },
                        label = { Text(s.accountNameLabel) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colorScheme.primary,
                            unfocusedBorderColor = colorScheme.outline,
                            focusedLabelColor = colorScheme.primary,
                            unfocusedLabelColor = colorScheme.onSurfaceVariant,
                            focusedTextColor = colorScheme.onSurface,
                            unfocusedTextColor = colorScheme.onSurface
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = s.accountTypeLabel,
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
                        accountTypeOptions.forEach { (typeKey, label) ->
                            val selected = newAccountType == typeKey
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) extraColors.heroTealContainer else colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) extraColors.heroTealContainer else colorScheme.outline
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { newAccountType = typeKey }
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) extraColors.onHeroTeal else colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    val isNewNegative = newAccountBalance.trim().startsWith("-")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isNewNegative) extraColors.expenseContainer else colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (isNewNegative) extraColors.expense.copy(alpha = 0.4f) else colorScheme.outline
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .testTag("new_account_sign_toggle")
                                .clickable {
                                    val trimmed = newAccountBalance.trim()
                                    newAccountBalance = if (trimmed.startsWith("-")) {
                                        trimmed.removePrefix("-")
                                    } else {
                                        "-$trimmed"
                                    }
                                }
                        ) {
                            Text(
                                text = "+/-",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isNewNegative) extraColors.expense else colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)
                            )
                        }
                        OutlinedTextField(
                            value = newAccountBalance,
                            onValueChange = { newAccountBalance = it },
                            label = { Text(s.initialBalanceLabel) },
                            placeholder = { Text("0.00", color = extraColors.subtleText) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colorScheme.primary,
                                unfocusedBorderColor = colorScheme.outline,
                                focusedLabelColor = colorScheme.primary,
                                unfocusedLabelColor = colorScheme.onSurfaceVariant,
                                focusedTextColor = colorScheme.onSurface,
                                unfocusedTextColor = colorScheme.onSurface
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmedName = newAccountName.trim()
                        if (trimmedName.isBlank()) {
                            showPlatformToast(s.enterAccountName)
                            return@Button
                        }
                        val parsedBalance = if (newAccountBalance.isBlank()) {
                            0.0
                        } else {
                            newAccountBalance.trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: run {
                                showPlatformToast(s.enterValidNumber)
                                return@Button
                            }
                        }
                        showAddAccountDialog = false
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    SharedLedgerEngine.createAccount(
                                        name = trimmedName,
                                        type = newAccountType,
                                        balance = parsedBalance
                                    )
                                }
                                showPlatformToast(s.accountCreated)
                                onDataChanged()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Create account failed: ${e.message}")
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
                TextButton(onClick = { showAddAccountDialog = false }) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    val budgetCat = editingBudgetCategory
    if (budgetCat != null) {
        val displayCat = SharedStrings.localizeCategory(budgetCat, currentLang)
        val existingLimit = categoryBudgets[budgetCat] ?: 0.0
        AlertDialog(
            onDismissRequest = { editingBudgetCategory = null },
            containerColor = colorScheme.surface,
            title = {
                Text(
                    text = SharedStrings.format1(s.categoryBudgetTitleFmt, displayCat),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = categoryBudgetInput,
                        onValueChange = { categoryBudgetInput = it },
                        label = { Text(s.budgetLimitLabel) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colorScheme.primary,
                            unfocusedBorderColor = colorScheme.outline,
                            focusedLabelColor = colorScheme.primary,
                            unfocusedLabelColor = colorScheme.onSurfaceVariant,
                            focusedTextColor = colorScheme.onSurface,
                            unfocusedTextColor = colorScheme.onSurface
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (existingLimit > 0.0) {
                        TextButton(
                            onClick = {
                                BudgetStore.removeCategoryBudget(budgetCat)
                                categoryBudgets = BudgetStore.getCategoryBudgets()
                                editingBudgetCategory = null
                                onDataChanged()
                                showPlatformToast(s.budgetCleared)
                            }
                        ) {
                            Text(
                                text = s.clearBudget,
                                color = extraColors.expense,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = categoryBudgetInput.trim().toDoubleOrNull()
                        if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
                            showPlatformToast(s.enterAmountGtZero)
                            return@Button
                        }
                        BudgetStore.setCategoryBudget(budgetCat, parsed)
                        categoryBudgets = BudgetStore.getCategoryBudgets()
                        editingBudgetCategory = null
                        onDataChanged()
                        showPlatformToast(s.budgetUpdated)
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
                TextButton(onClick = { editingBudgetCategory = null }) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}

@Composable
private fun CashflowSection(
    selectedMonth: String,
    slideDir: Int,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    stats: SharedOverviewStats?,
    monthTransactions: List<LocalTransaction>,
    categoryBudgets: Map<String, Double>,
    onTapCategory: (String) -> Unit,
    lang: String,
    s: LedgerUiStrings
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current

    SharedMonthSwitcher(
        yearMonth = selectedMonth,
        slideDir = slideDir,
        onPrev = onPrevMonth,
        onNext = onNextMonth
    )

    val income = stats?.income ?: 0.0
    val expense = stats?.expense ?: 0.0
    val savings = stats?.savings ?: 0.0
    val netBalance = stats?.netBalance ?: 0.0

    // Summary Card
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
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = s.netBalance,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = extraColors.subtleText
                )
                SharedAnimatedAmountText(
                    text = "RM ${formatMoney(netBalance)}",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (netBalance >= 0.0) colorScheme.onSurface else extraColors.expense,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }

            HorizontalDivider(color = colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CashflowMetricTile(
                    label = s.income,
                    amount = income,
                    color = extraColors.income,
                    bg = extraColors.incomeContainer,
                    modifier = Modifier.weight(1f)
                )
                CashflowMetricTile(
                    label = s.expense,
                    amount = expense,
                    color = extraColors.expense,
                    bg = extraColors.expenseContainer,
                    modifier = Modifier.weight(1f)
                )
                CashflowMetricTile(
                    label = s.savings,
                    amount = savings,
                    color = colorScheme.primary,
                    bg = colorScheme.primaryContainer,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    // Expense Category Breakdown & Donut Chart
    val slices = remember(monthTransactions) {
        val grouped = LinkedHashMap<String, Double>()
        for (tx in monthTransactions) {
            if (tx.type == "expense" && tx.amount > 0.0) {
                val cat = SharedLedgerEngine.cleanCategoryName(tx.category)
                grouped[cat] = (grouped[cat] ?: 0.0) + tx.amount
            }
        }
        val sorted = grouped.entries.sortedByDescending { it.value }
        val total = sorted.sumOf { it.value }
        if (total <= 0.0) {
            emptyList()
        } else {
            sorted.mapIndexed { index, entry ->
                CategorySlice(
                    category = entry.key,
                    amount = entry.value,
                    ratio = (entry.value / total).toFloat().coerceIn(0f, 1f),
                    color = DonutPalette[index % DonutPalette.size]
                )
            }
        }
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
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s.expenseBreakdown,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
                if (slices.isNotEmpty()) {
                    Text(
                        text = s.tapToSetBudget,
                        fontSize = 11.sp,
                        color = extraColors.subtleText
                    )
                }
            }

            if (slices.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PieChart,
                        contentDescription = null,
                        tint = extraColors.subtleText,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = s.noExpensesThisMonth,
                        fontSize = 13.sp,
                        color = extraColors.subtleText
                    )
                }
            } else {
                val totalExpense = slices.sumOf { it.amount }
                var donutPlayed by remember(selectedMonth, totalExpense) { mutableStateOf(false) }
                LaunchedEffect(selectedMonth, totalExpense) {
                    donutPlayed = true
                }
                val sweepProgress by animateFloatAsState(
                    targetValue = if (donutPlayed) 1f else 0f,
                    animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
                    label = "donut_sweep"
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(168.dp)) {
                        val strokeWidth = 26.dp.toPx()
                        val diameter = size.minDimension - strokeWidth
                        val topLeft = Offset(
                            (size.width - diameter) / 2f,
                            (size.height - diameter) / 2f
                        )
                        val arcSize = Size(diameter, diameter)
                        var startAngle = -90f
                        slices.forEach { slice ->
                            val sweep = (slice.ratio * 360f).coerceAtLeast(1.5f) * sweepProgress
                            if (sweep > 0f) {
                                drawArc(
                                    color = slice.color,
                                    startAngle = startAngle,
                                    sweepAngle = sweep,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                                )
                            }
                            startAngle += slice.ratio * 360f * sweepProgress
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = s.totalExpense,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = extraColors.subtleText
                        )
                        SharedAnimatedAmountText(
                            text = "RM ${formatMoney(totalExpense)}",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }

                HorizontalDivider(color = colorScheme.outlineVariant)

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    slices.forEach { slice ->
                        val pct = (slice.ratio * 100f).roundToInt()
                        val catLimit = categoryBudgets[slice.category] ?: 0.0
                        val catBudgetProgress = if (catLimit > 0.0) {
                            BudgetStore.evaluateBudget(slice.amount, catLimit)
                        } else {
                            null
                        }
                        val barColor = when (catBudgetProgress?.level) {
                            BudgetLevel.EXCEEDED -> extraColors.expense
                            BudgetLevel.WARNING -> extraColors.warning
                            BudgetLevel.OK -> colorScheme.primary
                            null -> slice.color
                        }
                        val barRatio = if (catBudgetProgress != null) {
                            catBudgetProgress.ratio.toFloat().coerceIn(0.02f, 1f)
                        } else {
                            slice.ratio.coerceAtLeast(0.02f)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onTapCategory(slice.category) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SharedCategoryBadge(
                                category = slice.category,
                                type = "expense",
                                size = 36.dp
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(slice.color)
                                        )
                                        Text(
                                            text = SharedStrings.localizeCategory(slice.category, lang),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Text(
                                            text = "$pct%",
                                            fontSize = 12.sp,
                                            color = extraColors.subtleText,
                                            maxLines = 1,
                                            style = TextStyle(fontFeatureSettings = "tnum")
                                        )
                                    }
                                    Text(
                                        text = if (catLimit > 0.0) {
                                            "RM ${formatMoney(slice.amount)} / RM ${formatMoney(catLimit, decimals = 0)}"
                                        } else {
                                            "RM ${formatMoney(slice.amount)}"
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (catBudgetProgress?.level == BudgetLevel.EXCEEDED) {
                                            extraColors.expense
                                        } else {
                                            colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        style = TextStyle(fontFeatureSettings = "tnum")
                                    )
                                }
                                val animatedBarRatio = rememberAnimatedProgress(
                                    target = barRatio,
                                    label = "analytics_bar_${slice.category}"
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(colorScheme.surfaceVariant)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(animatedBarRatio)
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(barColor)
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

@Composable
private fun CashflowMetricTile(
    label: String,
    amount: Double,
    color: Color,
    bg: Color,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        SharedAnimatedAmountText(
            text = "RM ${formatMoney(amount)}",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
private fun AccountsSection(
    summary: SharedAccountsSummary?,
    hideBalances: Boolean,
    onToggleHide: () -> Unit,
    onTapAddAccount: () -> Unit,
    onTapAccount: (LocalAccount) -> Unit,
    lang: String,
    s: LedgerUiStrings
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current

    val netWorth = summary?.netWorth ?: 0.0
    val assets = summary?.totalAssets ?: 0.0
    val liabilities = summary?.totalLiabilities ?: 0.0
    val items = summary?.items ?: emptyList()

    // Net Worth Hero Card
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
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s.netWorth,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = extraColors.subtleText
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onTapAddAccount)
                            .testTag("accounts_btn_add")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = s.addAccountBtn,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.primary
                            )
                        }
                    }
                    IconButton(
                        onClick = onToggleHide,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("accounts_toggle_hide")
                    ) {
                        Icon(
                            imageVector = if (hideBalances) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = extraColors.subtleText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            SharedAnimatedAmountText(
                text = if (hideBalances) "RM ••••••" else "RM ${formatMoney(netWorth)}",
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = if (!hideBalances && netWorth < 0.0) extraColors.expense else colorScheme.onSurface,
                style = TextStyle(fontFeatureSettings = "tnum")
            )

            HorizontalDivider(color = colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.totalAssets,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = extraColors.subtleText
                    )
                    SharedAnimatedAmountText(
                        text = if (hideBalances) "RM ••••" else "RM ${formatMoney(assets)}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = extraColors.income,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.totalLiabilities,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = extraColors.subtleText
                    )
                    SharedAnimatedAmountText(
                        text = if (hideBalances) "RM ••••" else "RM ${formatMoney(liabilities)}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (liabilities > 0.0) extraColors.expense else colorScheme.onSurfaceVariant,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
        }
    }

    val knownKeys = setOf("e_wallet", "ewallet", "savings", "bank", "credit_card", "cash", "investment")
    AccountGroups.forEach { group ->
        val groupItems = when (group.typeKey) {
            "other" -> items.filter { it.account.type !in knownKeys }
            "e_wallet" -> items.filter { it.account.type == "e_wallet" || it.account.type == "ewallet" }
            "savings" -> items.filter { it.account.type == "savings" || it.account.type == "bank" }
            else -> items.filter { it.account.type == group.typeKey }
        }
        val groupLabel = when (group.typeKey) {
            "e_wallet" -> s.groupEWallet
            "savings" -> s.groupBank
            "credit_card" -> s.groupCreditCard
            "cash" -> s.groupCash
            "investment" -> s.groupInvestment
            else -> s.groupOther
        }
        if (groupItems.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                ) {
                    Icon(
                        imageVector = group.icon,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = groupLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurfaceVariant
                    )
                }

                groupItems.forEach { item ->
                    AccountItemCard(
                        item = item,
                        icon = group.icon,
                        hideBalances = hideBalances,
                        lang = lang,
                        s = s,
                        onClick = { onTapAccount(item.account) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountItemCard(
    item: SharedAccountItem,
    icon: ImageVector,
    hideBalances: Boolean,
    lang: String,
    s: LedgerUiStrings,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    val acc = item.account
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
        border = BorderStroke(1.dp, colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!SharedBrandLogoOrNull(accountName = acc.name, size = 38.dp)) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = SharedStrings.localizeAccountName(acc.name, lang),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = extraColors.subtleText,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = s.tapToAdjust,
                                fontSize = 11.sp,
                                color = extraColors.subtleText
                            )
                        }
                    }
                }

                SharedAnimatedAmountText(
                    text = if (hideBalances) "RM ••••" else "RM ${formatMoney(acc.balance)}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (!hideBalances && acc.balance < 0.0) extraColors.expense else colorScheme.onSurface,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = extraColors.incomeContainer
                ) {
                    Text(
                        text = if (hideBalances) {
                            "${s.inShort} ••••"
                        } else {
                            "${s.inShort} +RM ${formatMoney(item.monthlyIn)}"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = extraColors.income,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = extraColors.expenseContainer
                ) {
                    Text(
                        text = if (hideBalances) {
                            "${s.outShort} ••••"
                        } else {
                            "${s.outShort} -RM ${formatMoney(item.monthlyOut)}"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = extraColors.expense,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                if (acc.type == "credit_card" && acc.creditLimit > 0.0) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = extraColors.pillSurface
                    ) {
                        Text(
                            text = if (hideBalances) {
                                "${s.limitShort} ••••"
                            } else {
                                "${s.limitShort} RM ${formatMoney(acc.creditLimit, decimals = 0)}"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = extraColors.warning,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
