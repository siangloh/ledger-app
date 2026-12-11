package com.siangloh.ledger.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.core.format.currentMonthString
import com.siangloh.ledger.core.format.formatMoney
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.BudgetLevel
import com.siangloh.ledger.data.BudgetStore
import com.siangloh.ledger.data.SharedLedgerEngine
import com.siangloh.ledger.data.entities.LocalCategory
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.PlatformBackHandler
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedCategoryBadge
import com.siangloh.ledger.ui.components.SharedMotion
import com.siangloh.ledger.ui.components.SharedSegmentedTabs
import com.siangloh.ledger.ui.components.rememberAnimatedProgress
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.theme.LocalLedgerExtraColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class CategoryBudgetCopy(
    val pageTitle: String,
    val overallTitle: String,
    val overallSubtitle: String,
    val setLimit: String,
    val editLimit: String,
    val monthlyLimitLabel: String,
    val optionalLimitPlaceholder: String,
    val addCategoryHeader: String,
    val spentThisMonthFmt: String,
    val limitFmt: String,
    val noLimitSet: String,
    val overallDialogTitle: String,
    val categoryDialogTitleFmt: String,
    val categoryNamePlaceholder: String,
    val addCategoryBtn: String,
    val cannotDeleteLastCategory: String
)

private fun categoryBudgetCopyFor(lang: String): CategoryBudgetCopy = when (lang) {
    "en" -> CategoryBudgetCopy(
        pageTitle = "Categories & Monthly Limits",
        overallTitle = "Monthly Overall Limit",
        overallSubtitle = "Track total spending across all categories",
        setLimit = "Set Limit",
        editLimit = "Edit Limit",
        monthlyLimitLabel = "Monthly Limit (RM)",
        optionalLimitPlaceholder = "Monthly limit RM (optional)",
        addCategoryHeader = "Add Custom Category",
        spentThisMonthFmt = "Spent RM %s",
        limitFmt = "Limit RM %s",
        noLimitSet = "No monthly limit",
        overallDialogTitle = "Set Monthly Overall Limit",
        categoryDialogTitleFmt = "%s · Monthly Limit",
        categoryNamePlaceholder = "Category name",
        addCategoryBtn = "Add",
        cannotDeleteLastCategory = "Keep at least one category"
    )
    "ms" -> CategoryBudgetCopy(
        pageTitle = "Kategori & Had Bulanan",
        overallTitle = "Had Belanja Bulanan",
        overallSubtitle = "Pantau jumlah perbelanjaan semua kategori",
        setLimit = "Tetapkan Had",
        editLimit = "Ubah Had",
        monthlyLimitLabel = "Had Bulanan (RM)",
        optionalLimitPlaceholder = "Had bulanan RM (pilihan)",
        addCategoryHeader = "Tambah Kategori Tersuai",
        spentThisMonthFmt = "Belanja RM %s",
        limitFmt = "Had RM %s",
        noLimitSet = "Tiada had bulanan",
        overallDialogTitle = "Tetapkan Had Belanja Bulanan",
        categoryDialogTitleFmt = "%s · Had Bulanan",
        categoryNamePlaceholder = "Nama kategori",
        addCategoryBtn = "Tambah",
        cannotDeleteLastCategory = "Simpan sekurang-kurangnya satu kategori"
    )
    else -> CategoryBudgetCopy(
        pageTitle = "分类与月度限额",
        overallTitle = "月度总预算限额",
        overallSubtitle = "统一掌控本月所有分类的总支出上限",
        setLimit = "设限额",
        editLimit = "改限额",
        monthlyLimitLabel = "月度限额 (RM)",
        optionalLimitPlaceholder = "月度限额 RM（选填）",
        addCategoryHeader = "添加自定义分类",
        spentThisMonthFmt = "本月已花 RM %s",
        limitFmt = "限额 RM %s",
        noLimitSet = "未设月度限额",
        overallDialogTitle = "设置月度总预算限额",
        categoryDialogTitleFmt = "%s · 月度限额",
        categoryNamePlaceholder = "分类名称",
        addCategoryBtn = "添加",
        cannotDeleteLastCategory = "至少需要保留一个分类"
    )
}

@Composable
fun SharedCategoryBudgetPage(
    dataRevision: Int,
    onDataChanged: () -> Unit,
    onBack: () -> Unit
) {
    PlatformBackHandler(enabled = true, onBack = onBack)

    val scope = rememberCoroutineScope()
    val currentLang by LocaleStateHolder.language.collectAsState()
    val s = remember(currentLang) { SharedStrings.forLanguage(currentLang) }
    val copy = remember(currentLang) { categoryBudgetCopyFor(currentLang) }
    val currentMonth = remember { currentMonthString() }

    var selectedTypeIdx by remember { mutableIntStateOf(0) }
    val activeType = if (selectedTypeIdx == 0) "expense" else "income"

    var categories by remember { mutableStateOf<List<LocalCategory>>(emptyList()) }
    var monthExpense by remember { mutableDoubleStateOf(0.0) }
    var spentByCategory by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var overallBudget by remember { mutableDoubleStateOf(BudgetStore.getMonthlyBudget()) }
    var categoryBudgets by remember { mutableStateOf(BudgetStore.getCategoryBudgets()) }

    var newCategoryName by remember { mutableStateOf("") }
    var newCategoryLimit by remember { mutableStateOf("") }

    var showOverallLimitDialog by remember { mutableStateOf(false) }
    var overallLimitInput by remember { mutableStateOf("") }

    var editingLimitCategory by remember { mutableStateOf<String?>(null) }
    var categoryLimitInput by remember { mutableStateOf("") }

    var localReload by remember { mutableIntStateOf(0) }

    LaunchedEffect(activeType, dataRevision, localReload) {
        try {
            val (loadedCategories, loadedExpense, loadedSpent) = withContext(Dispatchers.IO) {
                SharedLedgerEngine.initDefaultsIfNeeded()
                val db = AppDatabase.getInstance()
                val cats = db.localCategoryDao().getByType(activeType)
                val stats = SharedLedgerEngine.getOverviewStats(currentMonth, db)
                val monthTxs = db.localTransactionDao().getByMonth("$currentMonth%")
                    .filter { it.type == "expense" }
                val byCategory = monthTxs
                    .groupBy { SharedLedgerEngine.cleanCategoryName(it.category) }
                    .mapValues { (_, list) -> list.sumOf { it.amount } }
                Triple(cats, stats.expense, byCategory)
            }
            categories = loadedCategories
            monthExpense = loadedExpense
            spentByCategory = loadedSpent
            overallBudget = BudgetStore.getMonthlyBudget()
            categoryBudgets = BudgetStore.getCategoryBudgets()
        } catch (e: CancellationException) {
            throw e
        } catch (err: Throwable) {
            println("SharedCategoryBudgetPage load error: ${err.message}")
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    val inputFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colorScheme.primary,
        unfocusedBorderColor = colorScheme.outline,
        focusedLabelColor = colorScheme.primary,
        unfocusedLabelColor = colorScheme.onSurfaceVariant,
        focusedTextColor = colorScheme.onSurface,
        unfocusedTextColor = colorScheme.onSurface,
        cursorColor = colorScheme.primary
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .testTag("category_budget_page")
    ) {
        // Full-page top bar (matching Android BudgetManagementPage)
        Surface(
            color = colorScheme.surface,
            shadowElevation = 0.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("category_budget_back")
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
            // 1. Overall Monthly Budget Limit Card
            item {
                val overallProgress = if (overallBudget > 0.0) {
                    BudgetStore.evaluateBudget(monthExpense, overallBudget)
                } else {
                    null
                }
                val barColor = when (overallProgress?.level) {
                    BudgetLevel.EXCEEDED -> extraColors.expense
                    BudgetLevel.WARNING -> extraColors.warning
                    else -> colorScheme.primary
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
                            .padding(16.dp),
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
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Savings,
                                        contentDescription = null,
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = copy.overallTitle,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.onSurface
                                    )
                                    Text(
                                        text = copy.overallSubtitle,
                                        fontSize = 12.sp,
                                        color = extraColors.subtleText
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = colorScheme.primaryContainer,
                                border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.3f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        overallLimitInput = if (overallBudget > 0.0) {
                                            formatMoney(overallBudget, decimals = 2, grouping = false)
                                        } else {
                                            ""
                                        }
                                        showOverallLimitDialog = true
                                    }
                            ) {
                                Text(
                                    text = if (overallBudget > 0.0) copy.editLimit else copy.setLimit,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }

                        if (overallProgress != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = SharedStrings.format1(copy.spentThisMonthFmt, formatMoney(monthExpense)),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = SharedStrings.format1(copy.limitFmt, formatMoney(overallBudget)),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = barColor
                                )
                            }
                            val animatedOverallRatio = rememberAnimatedProgress(
                                target = overallProgress.ratio.toFloat(),
                                label = "cat_budget_overall"
                            )
                            LinearProgressIndicator(
                                progress = { animatedOverallRatio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = barColor,
                                trackColor = extraColors.pillSurface,
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }
            }

            // 2. Expense / Income Segmented Tabs + Add Custom Category Card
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
                        SharedSegmentedTabs(
                            options = listOf(s.expense, s.income),
                            selectedIndex = selectedTypeIdx,
                            onSelect = { selectedTypeIdx = it },
                            itemTestTagPrefix = "cat_page_type"
                        )

                        Text(
                            text = copy.addCategoryHeader,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = newCategoryName,
                                onValueChange = { newCategoryName = it },
                                placeholder = { Text(copy.categoryNamePlaceholder, fontSize = 13.sp, color = extraColors.subtleText) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = inputFieldColors,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val trimmed = newCategoryName.trim()
                                    if (trimmed.isEmpty()) {
                                        showPlatformToast(s.enterCategoryName)
                                        return@Button
                                    }
                                    val trimmedLimit = newCategoryLimit.trim()
                                    val limitVal = if (activeType == "expense" && trimmedLimit.isNotEmpty()) {
                                        val parsed = trimmedLimit.toDoubleOrNull()
                                        if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
                                            showPlatformToast(s.enterAmountGtZero)
                                            return@Button
                                        }
                                        parsed
                                    } else {
                                        null
                                    }
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                SharedLedgerEngine.createCategory(trimmed, activeType)
                                            }
                                            if (activeType == "expense" && limitVal != null) {
                                                BudgetStore.setCategoryBudget(trimmed, limitVal)
                                            }
                                            newCategoryName = ""
                                            newCategoryLimit = ""
                                            localReload++
                                            onDataChanged()
                                            showPlatformToast(s.categoryAdded)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            println("Create category failed: ${e.message}")
                                            showPlatformToast(s.saveFailed)
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = extraColors.heroTealContainer,
                                    contentColor = extraColors.onHeroTeal
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(copy.addCategoryBtn, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        AnimatedVisibility(
                            visible = activeType == "expense",
                            enter = SharedMotion.expandEnter(),
                            exit = SharedMotion.expandExit()
                        ) {
                            OutlinedTextField(
                                value = newCategoryLimit,
                                onValueChange = { newCategoryLimit = it },
                                placeholder = { Text(copy.optionalLimitPlaceholder, fontSize = 13.sp, color = extraColors.subtleText) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                shape = RoundedCornerShape(12.dp),
                                colors = inputFieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // 3. Full Scrollable Category & Monthly Limit List
            items(categories, key = { it.id }) { cat ->
                val spent = spentByCategory[cat.name] ?: 0.0
                val limit = categoryBudgets[cat.name] ?: 0.0
                val progress = if (activeType == "expense" && limit > 0.0) {
                    BudgetStore.evaluateBudget(spent, limit)
                } else {
                    null
                }
                val barColor = when (progress?.level) {
                    BudgetLevel.EXCEEDED -> extraColors.expense
                    BudgetLevel.WARNING -> extraColors.warning
                    else -> colorScheme.primary
                }
                val pillBg = when (progress?.level) {
                    BudgetLevel.EXCEEDED -> extraColors.expenseContainer
                    BudgetLevel.WARNING -> extraColors.warningContainer
                    else -> if (limit > 0.0) colorScheme.primaryContainer else extraColors.pillSurface
                }
                val pillFg = when (progress?.level) {
                    BudgetLevel.EXCEEDED -> extraColors.expense
                    BudgetLevel.WARNING -> extraColors.warning
                    else -> if (limit > 0.0) colorScheme.primary else colorScheme.onSurfaceVariant
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem(),
                    shape = RoundedCornerShape(16.dp),
                    color = colorScheme.surface,
                    border = BorderStroke(1.dp, colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SharedCategoryBadge(
                                category = cat.name,
                                type = cat.type,
                                size = 38.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = SharedStrings.localizeCategory(cat.name, currentLang),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (activeType == "expense") {
                                    Text(
                                        text = if (limit > 0.0) {
                                            "${SharedStrings.format1(copy.spentThisMonthFmt, formatMoney(spent))} · ${SharedStrings.format1(copy.limitFmt, formatMoney(limit))}"
                                        } else {
                                            copy.noLimitSet
                                        },
                                        fontSize = 11.sp,
                                        color = extraColors.subtleText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (activeType == "expense") {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = pillBg,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable {
                                            editingLimitCategory = cat.name
                                            categoryLimitInput = if (limit > 0.0) {
                                                formatMoney(limit, decimals = 2, grouping = false)
                                            } else {
                                                ""
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = null,
                                            tint = pillFg,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = if (limit > 0.0) copy.editLimit else copy.setLimit,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = pillFg
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = {
                                    if (categories.size <= 1) {
                                        showPlatformToast(copy.cannotDeleteLastCategory)
                                        return@IconButton
                                    }
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                SharedLedgerEngine.deleteCategory(cat.id)
                                            }
                                            BudgetStore.removeCategoryBudget(cat.name)
                                            localReload++
                                            onDataChanged()
                                            showPlatformToast(s.categoryDeleted)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            println("Delete category failed: ${e.message}")
                                            showPlatformToast(s.saveFailed)
                                        }
                                    }
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = s.delete,
                                    tint = extraColors.subtleText,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        if (progress != null) {
                            val animatedCatRatio = rememberAnimatedProgress(
                                target = progress.ratio.toFloat(),
                                label = "cat_budget_${cat.id}"
                            )
                            LinearProgressIndicator(
                                progress = { animatedCatRatio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = barColor,
                                trackColor = extraColors.pillSurface,
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    // Overall monthly limit editor dialog
    if (showOverallLimitDialog) {
        AlertDialog(
            onDismissRequest = { showOverallLimitDialog = false },
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            textContentColor = colorScheme.onSurfaceVariant,
            title = {
                Text(
                    text = copy.overallDialogTitle,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = overallLimitInput,
                        onValueChange = { overallLimitInput = it },
                        label = { Text(copy.monthlyLimitLabel) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        colors = inputFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (overallBudget > 0.0) {
                        TextButton(
                            onClick = {
                                BudgetStore.setMonthlyBudget(0.0)
                                overallBudget = 0.0
                                showOverallLimitDialog = false
                                onDataChanged()
                                showPlatformToast(s.budgetCleared)
                            }
                        ) {
                            Text(s.clearBudget, color = extraColors.expense, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val v = overallLimitInput.trim().toDoubleOrNull()
                        if (v == null || v <= 0.0) {
                            showPlatformToast(s.enterAmountGtZero)
                            return@Button
                        }
                        BudgetStore.setMonthlyBudget(v)
                        overallBudget = BudgetStore.getMonthlyBudget()
                        showOverallLimitDialog = false
                        onDataChanged()
                        showPlatformToast(s.budgetUpdated)
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extraColors.heroTealContainer,
                        contentColor = extraColors.onHeroTeal
                    )
                ) {
                    Text(s.save, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showOverallLimitDialog = false }) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // Per-category monthly limit editor dialog
    val targetCat = editingLimitCategory
    if (targetCat != null) {
        val currentLimit = categoryBudgets[targetCat] ?: 0.0
        val localizedCat = SharedStrings.localizeCategory(targetCat, currentLang)
        AlertDialog(
            onDismissRequest = { editingLimitCategory = null },
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            textContentColor = colorScheme.onSurfaceVariant,
            title = {
                Text(
                    text = SharedStrings.format1(copy.categoryDialogTitleFmt, localizedCat),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = categoryLimitInput,
                        onValueChange = { categoryLimitInput = it },
                        label = { Text(copy.monthlyLimitLabel) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        colors = inputFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (currentLimit > 0.0) {
                        TextButton(
                            onClick = {
                                BudgetStore.removeCategoryBudget(targetCat)
                                categoryBudgets = BudgetStore.getCategoryBudgets()
                                editingLimitCategory = null
                                onDataChanged()
                                showPlatformToast(s.budgetCleared)
                            }
                        ) {
                            Text(s.clearBudget, color = extraColors.expense, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val v = categoryLimitInput.trim().toDoubleOrNull()
                        if (v == null || v <= 0.0) {
                            showPlatformToast(s.enterAmountGtZero)
                            return@Button
                        }
                        BudgetStore.setCategoryBudget(targetCat, v)
                        categoryBudgets = BudgetStore.getCategoryBudgets()
                        editingLimitCategory = null
                        onDataChanged()
                        showPlatformToast(s.budgetUpdated)
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extraColors.heroTealContainer,
                        contentColor = extraColors.onHeroTeal
                    )
                ) {
                    Text(s.save, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingLimitCategory = null }) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}
