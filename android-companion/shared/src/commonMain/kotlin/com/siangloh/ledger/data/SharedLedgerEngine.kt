package com.siangloh.ledger.data

import com.siangloh.ledger.core.format.daysInMonth
import com.siangloh.ledger.core.format.shiftMonth
import com.siangloh.ledger.core.prefs.PlatformContextHolder
import com.siangloh.ledger.core.prefs.PlatformPrefs
import com.siangloh.ledger.data.entities.LocalAccount
import com.siangloh.ledger.data.entities.LocalCategory
import com.siangloh.ledger.data.entities.LocalTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.round

data class SharedOverviewStats(
    val period: String,
    val yearMonth: String,
    val income: Double,
    val expense: Double,
    val savings: Double,
    val netBalance: Double,
    val recentTransactions: List<LocalTransaction>
)

data class SharedAccountItem(
    val account: LocalAccount,
    val monthlyIn: Double,
    val monthlyOut: Double
)

data class SharedAccountsSummary(
    val totalAssets: Double,
    val totalLiabilities: Double,
    val netWorth: Double,
    val items: List<SharedAccountItem>
)

data class FixedSavingsBalance(
    val id: String,
    val name: String,
    val category: String,
    val monthlyAmount: Double,
    val deposited: Double,
    val deducted: Double,
    val availableBalance: Double
)

object SharedLedgerEngine {
    const val SAVINGS_DEDUCT_TAG = "动用储蓄"
    const val SAVINGS_GOAL_TAG_PREFIX = "储蓄目标:"
    const val TAG_FIXED_SAVINGS_PREFIX = "固定储蓄:"
    private const val TAG_FIXED_SAVINGS_PREFIX_FULLWIDTH = "固定储蓄："
    private val GENERIC_FIXED_SAVINGS_NAMES = setOf("储蓄", "savings", "simpanan")
    private const val ENGINE_PREFS_NAME = "shared_ledger_engine"
    private const val KEY_SEEDED_DEFAULT_ACCOUNTS_V2 = "seeded_default_accounts_v2"

    private val initMutex = Mutex()
    private val writeMutex = Mutex()
    private val categoryJsonRegex = Regex("""['"]?(?:category|name)['"]?\s*:\s*['"]([^'"}]+)['"]""")

    fun isFromSavings(tags: String): Boolean {
        if (tags.isBlank()) return false
        return tags.split(',').any { raw ->
            val token = raw.trim().removePrefix("#").trim()
            token.equals(SAVINGS_DEDUCT_TAG, ignoreCase = true) ||
                token.equals("from_savings", ignoreCase = true)
        }
    }

    private fun isSavingsGoalTag(raw: String): Boolean {
        val token = raw.trim().removePrefix("#").trim()
        return token.startsWith(SAVINGS_GOAL_TAG_PREFIX)
    }

    private fun isFixedSavingsTag(raw: String): Boolean {
        val token = raw.trim().removePrefix("#").trim()
        return token.startsWith(TAG_FIXED_SAVINGS_PREFIX) ||
            token.startsWith(TAG_FIXED_SAVINGS_PREFIX_FULLWIDTH)
    }

    fun extractSavingsGoalName(tags: String): String? {
        if (tags.isBlank()) return null
        for (raw in tags.split(',')) {
            val token = raw.trim().removePrefix("#").trim()
            if (token.startsWith(SAVINGS_GOAL_TAG_PREFIX)) {
                val name = token.removePrefix(SAVINGS_GOAL_TAG_PREFIX).trim()
                if (name.isNotEmpty()) return name
            }
        }
        return null
    }

    fun extractFixedSavingsName(tags: String?): String? {
        if (tags.isNullOrBlank()) return null
        for (raw in tags.split(',')) {
            val token = raw.trim().removePrefix("#").trim()
            val name = when {
                token.startsWith(TAG_FIXED_SAVINGS_PREFIX) ->
                    token.removePrefix(TAG_FIXED_SAVINGS_PREFIX).trim()
                token.startsWith(TAG_FIXED_SAVINGS_PREFIX_FULLWIDTH) ->
                    token.removePrefix(TAG_FIXED_SAVINGS_PREFIX_FULLWIDTH).trim()
                else -> null
            }
            if (!name.isNullOrEmpty()) return name
        }
        return null
    }

    fun withSavingsDeductTag(
        tags: String,
        enabled: Boolean,
        goalName: String? = null,
        fixedSavingsName: String? = null
    ): String {
        val cleaned = tags.split(',')
            .map { it.trim() }
            .filter {
                it.isNotEmpty() &&
                    !isFromSavings(it) &&
                    !isSavingsGoalTag(it) &&
                    !isFixedSavingsTag(it)
            }
            .toMutableList()
        if (enabled) {
            cleaned.add(SAVINGS_DEDUCT_TAG)
            val trimmedGoal = goalName?.replace(',', ' ')?.replace(Regex("\\s+"), " ")?.trim()
            val trimmedFixed = fixedSavingsName?.replace(',', ' ')?.replace(Regex("\\s+"), " ")?.trim()
            if (!trimmedGoal.isNullOrBlank()) {
                cleaned.add("$SAVINGS_GOAL_TAG_PREFIX$trimmedGoal")
            } else if (!trimmedFixed.isNullOrBlank()) {
                cleaned.add("$TAG_FIXED_SAVINGS_PREFIX$trimmedFixed")
            }
        }
        return cleaned.joinToString(",")
    }

    fun fixedSavingsDisplayName(category: String, note: String): String {
        val cleanCat = cleanCategoryName(category).replace(',', ' ').replace(Regex("\\s+"), " ").trim()
        val cleanNote = note.replace(',', ' ').replace(Regex("\\s+"), " ").trim()
        return if (cleanNote.isBlank()) cleanCat else "$cleanCat - $cleanNote"
    }

    private data class FixedSavingsRuleCandidate(
        val rule: RecurringBill,
        val name: String,
        val category: String,
        val noteSuffix: String,
        val isGeneric: Boolean
    )

    fun computeFixedSavingsBalances(
        recurringRules: List<RecurringBill>,
        transactions: List<LocalTransaction>,
        includeDisabled: Boolean = false
    ): List<FixedSavingsBalance> {
        val targetRules = recurringRules.filter { bill ->
            bill.type.equals("savings", ignoreCase = true) && (includeDisabled || bill.enabled)
        }
        if (targetRules.isEmpty()) return emptyList()

        val candidates = targetRules.map { rule ->
            val cleanCat = cleanCategoryName(rule.category).replace(',', ' ').replace(Regex("\\s+"), " ").trim()
            val cleanNote = rule.title.replace(',', ' ').replace(Regex("\\s+"), " ").trim()
            val name = fixedSavingsDisplayName(rule.category, rule.title)
            FixedSavingsRuleCandidate(
                rule = rule,
                name = name,
                category = cleanCat,
                noteSuffix = cleanNote,
                isGeneric = name.lowercase() in GENERIC_FIXED_SAVINGS_NAMES
            )
        }
        val candidatesByLongestName = candidates.sortedByDescending { it.name.length }

        val depositedById = mutableMapOf<String, Double>()
        val deductedById = mutableMapOf<String, Double>()

        for (tx in transactions) {
            when (tx.type) {
                "savings" -> {
                    val txFixedName = extractFixedSavingsName(tx.tags)
                    val explicitMatched = if (txFixedName != null) {
                        candidatesByLongestName.firstOrNull { cand ->
                            txFixedName.equals(cand.name, ignoreCase = true)
                        }
                    } else {
                        null
                    }
                    val matched = explicitMatched ?: run {
                        val hasFixedTag = tx.tags.contains("#fixed_savings", ignoreCase = true)
                        val txNote = tx.note.replace(',', ' ').replace(Regex("\\s+"), " ").trim()
                        val txCat = cleanCategoryName(tx.category).replace(',', ' ').replace(Regex("\\s+"), " ").trim()
                        val txDisplay = fixedSavingsDisplayName(tx.category, tx.note)
                        candidatesByLongestName.firstOrNull { cand ->
                            val allowMatch = hasFixedTag || !cand.isGeneric
                            if (!allowMatch) {
                                false
                            } else {
                                txNote.contains(cand.name, ignoreCase = true) ||
                                    txDisplay.equals(cand.name, ignoreCase = true) ||
                                    (cand.noteSuffix.isNotEmpty() &&
                                        txCat.equals(cand.category, ignoreCase = true) &&
                                        txNote.contains(cand.noteSuffix, ignoreCase = true)) ||
                                    (cand.noteSuffix.isEmpty() && txCat.equals(cand.name, ignoreCase = true))
                            }
                        }
                    }
                    if (matched != null) {
                        depositedById[matched.rule.id] = (depositedById[matched.rule.id] ?: 0.0) + tx.amount
                    }
                }
                "expense" -> {
                    if (isFromSavings(tx.tags)) {
                        val txFixedName = extractFixedSavingsName(tx.tags)
                        if (txFixedName != null) {
                            val matched = candidatesByLongestName.firstOrNull { cand ->
                                cand.name.equals(txFixedName, ignoreCase = true)
                            }
                            if (matched != null) {
                                deductedById[matched.rule.id] = (deductedById[matched.rule.id] ?: 0.0) + tx.amount
                            }
                        }
                    }
                }
            }
        }

        return candidates.map { cand ->
            val deposited = roundCents(depositedById[cand.rule.id] ?: 0.0)
            val deducted = roundCents(deductedById[cand.rule.id] ?: 0.0)
            val available = roundCents(deposited - deducted)
            FixedSavingsBalance(
                id = cand.rule.id,
                name = cand.name,
                category = cleanCategoryName(cand.rule.category),
                monthlyAmount = roundCents(cand.rule.amount),
                deposited = deposited,
                deducted = deducted,
                availableBalance = available
            )
        }
    }

    suspend fun getFixedSavingsBalances(
        db: AppDatabase = AppDatabase.getInstance(),
        includeDisabled: Boolean = false
    ): List<FixedSavingsBalance> = withContext(Dispatchers.IO) {
        val rules = RecurringBillStore.getAll()
        val txs = db.localTransactionDao().getAll()
        computeFixedSavingsBalances(rules, txs, includeDisabled = includeDisabled)
    }

    fun appendTag(existingTags: String, tagToAdd: String): String {
        val cleanTag = tagToAdd.trim()
        if (cleanTag.isBlank()) return existingTags.trim()
        val tokens = existingTags.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (tokens.any { it.equals(cleanTag, ignoreCase = true) }) {
            return tokens.joinToString(",")
        }
        return (tokens + cleanTag).joinToString(",")
    }

    private val _dataChangeEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    val dataChangeEvents: SharedFlow<Unit> = _dataChangeEvents.asSharedFlow()

    fun notifyDataChanged() {
        _dataChangeEvents.tryEmit(Unit)
    }

    fun defaultAccounts(): List<LocalAccount> = listOf(
        LocalAccount(name = "现金", type = "cash", balance = 0.0, orderNum = 1),
        LocalAccount(name = "Touch 'n Go", type = "e_wallet", balance = 0.0, orderNum = 2),
        LocalAccount(name = "Maybank / MAE", type = "savings", balance = 0.0, orderNum = 3),
        LocalAccount(name = "Public Bank", type = "savings", balance = 0.0, orderNum = 4),
        LocalAccount(name = "CIMB Bank", type = "savings", balance = 0.0, orderNum = 5),
        LocalAccount(name = "GrabPay", type = "e_wallet", balance = 0.0, orderNum = 6),
        LocalAccount(name = "信用卡", type = "credit_card", balance = 0.0, creditLimit = 5000.0, orderNum = 7),
        LocalAccount(name = "Moomoo", type = "investment", balance = 0.0, orderNum = 8),
        LocalAccount(name = "GXBank", type = "savings", balance = 0.0, orderNum = 9)
    )

    fun defaultCategories(): List<LocalCategory> = listOf(
        // Expense categories
        LocalCategory(name = "餐饮", type = "expense", icon = "🍔", color = "#fb923c", orderNum = 1),
        LocalCategory(name = "交通", type = "expense", icon = "🚗", color = "#38bdf8", orderNum = 2),
        LocalCategory(name = "杂货", type = "expense", icon = "🛒", color = "#34d399", orderNum = 3),
        LocalCategory(name = "购物", type = "expense", icon = "🛍️", color = "#f472b6", orderNum = 4),
        LocalCategory(name = "账单", type = "expense", icon = "💡", color = "#818cf8", orderNum = 5),
        LocalCategory(name = "娱乐", type = "expense", icon = "🎮", color = "#a78bfa", orderNum = 6),
        LocalCategory(name = "医疗", type = "expense", icon = "💊", color = "#f87171", orderNum = 7),
        LocalCategory(name = "其他", type = "expense", icon = "🏷️", color = "#94a3b8", orderNum = 8),
        // Income categories
        LocalCategory(name = "工资", type = "income", icon = "💰", color = "#10b981", orderNum = 9),
        LocalCategory(name = "兼职", type = "income", icon = "💼", color = "#06b6d4", orderNum = 10),
        LocalCategory(name = "理财", type = "income", icon = "📈", color = "#6366f1", orderNum = 11),
        LocalCategory(name = "其他收入", type = "income", icon = "🏷️", color = "#64748b", orderNum = 12),
        // Savings categories
        LocalCategory(name = "定期存款", type = "savings", icon = "🏦", color = "#0f766e", orderNum = 13),
        LocalCategory(name = "应急基金", type = "savings", icon = "🛡️", color = "#059669", orderNum = 14),
        LocalCategory(name = "心愿基金", type = "savings", icon = "⭐", color = "#d97706", orderNum = 15),
        LocalCategory(name = "投资储蓄", type = "savings", icon = "📈", color = "#0284c7", orderNum = 16)
    )

    fun cleanCategoryName(raw: String?): String {
        if (raw == null) return "其他"
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed == "null") return "其他"
        if (!trimmed.contains("{") && !trimmed.contains(":") && !trimmed.startsWith("\"") && !trimmed.startsWith("'")) {
            return trimmed
        }
        val match = categoryJsonRegex.find(trimmed)
        if (match != null) {
            val extracted = match.groupValues[1].trim()
            if (extracted.isNotBlank() && extracted != "null") {
                return extracted
            }
        }
        return trimmed.removeSurrounding("\"").removeSurrounding("'").trim().ifBlank { "其他" }
    }

    fun computeOverviewStats(
        transactions: List<LocalTransaction>,
        yearMonth: String,
        period: String = "month",
        recentLimit: Int = 20
    ): SharedOverviewStats {
        val filtered = filterTransactionsByPeriod(transactions, yearMonth, period)
        var totalIncome = 0.0
        var totalExpense = 0.0
        var totalSavings = 0.0

        for (tx in filtered) {
            when (tx.type) {
                "income" -> totalIncome += tx.amount
                "expense" -> {
                    totalExpense += tx.amount
                    if (isFromSavings(tx.tags)) {
                        totalSavings -= tx.amount
                    }
                }
                "savings" -> totalSavings += tx.amount
                "transfer" -> Unit // Internal transfers do not count as income, expense, or savings
            }
        }

        val roundedIncome = roundCents(totalIncome)
        val roundedExpense = roundCents(totalExpense)
        val roundedSavings = roundCents(totalSavings)
        val netBalance = roundCents(roundedIncome - roundedExpense - roundedSavings)

        return SharedOverviewStats(
            period = period,
            yearMonth = yearMonth,
            income = roundedIncome,
            expense = roundedExpense,
            savings = roundedSavings,
            netBalance = netBalance,
            recentTransactions = filtered.take(recentLimit)
        )
    }

    fun computeAccountsSummary(
        accounts: List<LocalAccount>,
        transactions: List<LocalTransaction>,
        yearMonth: String
    ): SharedAccountsSummary {
        val monthTxs = if (yearMonth.isBlank()) {
            transactions
        } else {
            transactions.filter { it.date.startsWith(yearMonth) }
        }

        val items = accounts.map { acc ->
            var inAmt = 0.0
            var outAmt = 0.0
            for (tx in monthTxs) {
                // Exclude internal transfers (type == "transfer") from monthly cashflow In/Out
                if (tx.accountId == acc.id) {
                    when (tx.type) {
                        "income" -> inAmt += tx.amount
                        "expense" -> outAmt += tx.amount
                    }
                }
            }
            SharedAccountItem(
                account = acc,
                monthlyIn = roundCents(inAmt),
                monthlyOut = roundCents(outAmt)
            )
        }

        var assets = 0.0
        var liabilities = 0.0
        for (acc in accounts) {
            if (acc.type == "credit_card") {
                if (acc.balance < 0.0) {
                    liabilities += -acc.balance
                } else if (acc.balance > 0.0) {
                    assets += acc.balance
                }
            } else {
                if (acc.balance >= 0.0) {
                    assets += acc.balance
                } else {
                    liabilities += -acc.balance
                }
            }
        }

        val roundedAssets = roundCents(assets)
        val roundedLiabilities = roundCents(liabilities)
        val netWorth = roundCents(roundedAssets - roundedLiabilities)

        return SharedAccountsSummary(
            totalAssets = roundedAssets,
            totalLiabilities = roundedLiabilities,
            netWorth = netWorth,
            items = items
        )
    }

    fun computeAccountDeltas(
        type: String,
        amount: Double,
        accountId: Int?,
        toAccountId: Int?
    ): Map<Int, Double> {
        if (amount == 0.0) return emptyMap()
        val deltas = LinkedHashMap<Int, Double>()
        when (type) {
            "income" -> {
                if (accountId != null) {
                    deltas[accountId] = roundCents(amount)
                }
            }
            "expense" -> {
                if (accountId != null) {
                    deltas[accountId] = roundCents(-amount)
                }
            }
            "savings" -> {
                if (accountId != null) {
                    deltas[accountId] = roundCents((deltas[accountId] ?: 0.0) - amount)
                }
                if (toAccountId != null) {
                    val updated = roundCents((deltas[toAccountId] ?: 0.0) + amount)
                    if (updated == 0.0) deltas.remove(toAccountId) else deltas[toAccountId] = updated
                }
            }
            "transfer" -> {
                if (accountId != null) {
                    deltas[accountId] = roundCents((deltas[accountId] ?: 0.0) - amount)
                }
                if (toAccountId != null) {
                    val updated = roundCents((deltas[toAccountId] ?: 0.0) + amount)
                    if (updated == 0.0) deltas.remove(toAccountId) else deltas[toAccountId] = updated
                }
            }
            else -> {
                if (accountId != null) {
                    deltas[accountId] = roundCents(-amount)
                }
            }
        }
        return deltas
    }

    fun computeUpdateAccountDeltas(
        oldTx: LocalTransaction,
        newType: String,
        newAmount: Double,
        newAccountId: Int?,
        newToAccountId: Int? = null
    ): Map<Int, Double> {
        val oldDeltas = computeAccountDeltas(
            type = oldTx.type,
            amount = oldTx.amount,
            accountId = oldTx.accountId,
            toAccountId = oldTx.toAccountId
        )
        val newDeltas = computeAccountDeltas(
            type = newType,
            amount = newAmount,
            accountId = newAccountId,
            toAccountId = newToAccountId
        )
        val combined = LinkedHashMap<Int, Double>()
        for ((accId, delta) in oldDeltas) {
            combined[accId] = roundCents((combined[accId] ?: 0.0) - delta)
        }
        for ((accId, delta) in newDeltas) {
            combined[accId] = roundCents((combined[accId] ?: 0.0) + delta)
        }
        return combined.filterValues { it != 0.0 }
    }

    fun buildNewAccount(
        name: String,
        type: String,
        balance: Double,
        creditLimit: Double = 0.0,
        orderNum: Int = 0
    ): LocalAccount {
        val trimmedName = name.trim()
        require(trimmedName.isNotBlank()) { "Account name cannot be blank" }
        val normalizedType = type.trim().lowercase().ifBlank { "other" }
        val safeBalance = if (balance.isFinite()) roundCents(balance) else 0.0
        val safeLimit = if (creditLimit.isFinite() && creditLimit > 0.0) roundCents(creditLimit) else 0.0
        return LocalAccount(
            name = trimmedName,
            type = normalizedType,
            balance = safeBalance,
            creditLimit = safeLimit,
            orderNum = orderNum
        )
    }

    fun buildNewCategory(
        name: String,
        type: String,
        icon: String = "🏷️",
        color: String = "#94a3b8",
        orderNum: Int = 0
    ): LocalCategory {
        val trimmedName = name.trim()
        require(trimmedName.isNotBlank()) { "Category name cannot be blank" }
        val normalizedType = type.trim().lowercase().ifBlank { "expense" }
        return LocalCategory(
            name = trimmedName,
            type = normalizedType,
            icon = icon.ifBlank { "🏷️" },
            color = color.ifBlank { "#94a3b8" },
            orderNum = orderNum
        )
    }

    suspend fun initDefaultsIfNeeded(db: AppDatabase = AppDatabase.getInstance()) = withContext(Dispatchers.IO) {
        initMutex.withLock {
            val enginePrefs = if (PlatformContextHolder.isInitialized) PlatformPrefs(ENGINE_PREFS_NAME) else null
            val accountDao = db.localAccountDao()
            val existingAccounts = accountDao.getAll()
            if (existingAccounts.isEmpty()) {
                accountDao.insertAll(defaultAccounts())
                enginePrefs?.putBoolean(KEY_SEEDED_DEFAULT_ACCOUNTS_V2, true)
            } else if (enginePrefs?.getBoolean(KEY_SEEDED_DEFAULT_ACCOUNTS_V2, false) != true) {
                var nextOrder = (existingAccounts.maxOfOrNull { it.orderNum } ?: 6) + 1
                val hasPublicBank = existingAccounts.any { it.name.trim().equals("Public Bank", ignoreCase = true) }
                if (!hasPublicBank) {
                    accountDao.insert(
                        LocalAccount(name = "Public Bank", type = "savings", balance = 0.0, orderNum = nextOrder++)
                    )
                }
                val hasMoomoo = existingAccounts.any { it.name.trim().contains("Moomoo", ignoreCase = true) }
                if (!hasMoomoo) {
                    accountDao.insert(
                        LocalAccount(name = "Moomoo", type = "investment", balance = 0.0, orderNum = nextOrder++)
                    )
                }
                val hasGxBank = existingAccounts.any {
                    it.name.trim().contains("GXBank", ignoreCase = true) ||
                        it.name.trim().contains("GX Bank", ignoreCase = true)
                }
                if (!hasGxBank) {
                    accountDao.insert(
                        LocalAccount(name = "GXBank", type = "savings", balance = 0.0, orderNum = nextOrder++)
                    )
                }
                enginePrefs?.putBoolean(KEY_SEEDED_DEFAULT_ACCOUNTS_V2, true)
            }

            val categoryDao = db.localCategoryDao()
            val existingCategories = categoryDao.getAll()
            if (existingCategories.isEmpty()) {
                categoryDao.insertAll(defaultCategories())
            } else {
                val seenCats = mutableSetOf<String>()
                for (cat in existingCategories) {
                    val clean = cleanCategoryName(cat.name)
                    if (!seenCats.add("${clean}_${cat.type}")) {
                        categoryDao.deleteById(cat.id)
                    } else if (clean != cat.name) {
                        categoryDao.deleteById(cat.id)
                        categoryDao.insert(cat.copy(id = 0, name = clean))
                    }
                }
                val hasSavingsCats = existingCategories.any { it.type == "savings" }
                if (!hasSavingsCats) {
                    val maxOrder = existingCategories.maxOfOrNull { it.orderNum } ?: 12
                    val savingsDefaults = defaultCategories()
                        .filter { it.type == "savings" }
                        .mapIndexed { idx, cat -> cat.copy(orderNum = maxOrder + 1 + idx) }
                    categoryDao.insertAll(savingsDefaults)
                }
            }
        }
    }

    suspend fun getOverviewStats(
        yearMonth: String,
        db: AppDatabase = AppDatabase.getInstance(),
        period: String = "month"
    ): SharedOverviewStats = withContext(Dispatchers.IO) {
        val txDao = db.localTransactionDao()
        val txList = when (period) {
            "3m" -> {
                val startMonth = shiftMonth(yearMonth, -2)
                val lastDay = daysInMonth(yearMonth).toString().padStart(2, '0')
                txDao.getByDateRange("$startMonth-01", "$yearMonth-$lastDay")
            }
            "year" -> {
                val targetYear = yearMonth.substringBefore('-')
                txDao.getByYear("$targetYear%")
            }
            else -> {
                txDao.getByMonth("$yearMonth%")
            }
        }
        computeOverviewStats(transactions = txList, yearMonth = yearMonth, period = period)
    }

    suspend fun getAccountsSummary(
        yearMonth: String,
        db: AppDatabase = AppDatabase.getInstance()
    ): SharedAccountsSummary = withContext(Dispatchers.IO) {
        val accounts = db.localAccountDao().getAll()
        val monthTxs = db.localTransactionDao().getByMonth("$yearMonth%")
        computeAccountsSummary(accounts = accounts, transactions = monthTxs, yearMonth = yearMonth)
    }

    suspend fun recordTransaction(
        date: String,
        time: String = "",
        type: String,
        category: String,
        amount: Double,
        note: String = "",
        tags: String = "",
        accountId: Int? = null,
        toAccountId: Int? = null,
        source: String = "manual",
        channel: String? = null,
        db: AppDatabase = AppDatabase.getInstance()
    ): Long = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val nowMillis = Clock.System.now().toEpochMilliseconds()
            val effectiveTime = time.ifBlank { currentTimeHms() }
            val cleanCat = cleanCategoryName(category)
            val tx = LocalTransaction(
                date = date,
                time = effectiveTime,
                type = type,
                category = cleanCat,
                amount = amount,
                note = note,
                tags = tags,
                accountId = accountId,
                toAccountId = toAccountId,
                source = source,
                channel = channel,
                createdAt = nowMillis,
                updatedAt = nowMillis
            )

            val insertedId = db.localTransactionDao().insert(tx)
            val deltas = computeAccountDeltas(
                type = type,
                amount = amount,
                accountId = accountId,
                toAccountId = toAccountId
            )
            val accountDao = db.localAccountDao()
            for ((accId, delta) in deltas) {
                accountDao.updateBalance(accId, delta)
            }
            notifyDataChanged()
            insertedId
        }
    }

    suspend fun deleteTransaction(
        id: Long,
        db: AppDatabase = AppDatabase.getInstance()
    ): Boolean = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val txDao = db.localTransactionDao()
            val existing = txDao.getById(id) ?: return@withLock false
            val deltas = computeAccountDeltas(
                type = existing.type,
                amount = existing.amount,
                accountId = existing.accountId,
                toAccountId = existing.toAccountId
            )
            val accountDao = db.localAccountDao()
            for ((accId, delta) in deltas) {
                accountDao.updateBalance(accId, roundCents(-delta))
            }
            txDao.deleteById(id)
            notifyDataChanged()
            true
        }
    }

    suspend fun updateTransaction(
        txId: Long,
        newAmount: Double,
        newType: String,
        newCategory: String,
        newDate: String,
        newNote: String,
        newAccountId: Int?,
        newToAccountId: Int? = null,
        newTags: String? = null,
        db: AppDatabase = AppDatabase.getInstance()
    ): Boolean = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val txDao = db.localTransactionDao()
            val existing = txDao.getById(txId) ?: return@withLock false
            val normalizedType = newType.trim().lowercase().ifBlank { existing.type }
            val effectiveToAccountId = when (normalizedType) {
                "transfer", "savings" -> newToAccountId ?: if (existing.type == normalizedType) existing.toAccountId else null
                else -> null
            }
            val roundedAmount = if (newAmount.isFinite()) roundCents(newAmount) else existing.amount
            val cleanCat = cleanCategoryName(newCategory)
            val netDeltas = computeUpdateAccountDeltas(
                oldTx = existing,
                newType = normalizedType,
                newAmount = roundedAmount,
                newAccountId = newAccountId,
                newToAccountId = effectiveToAccountId
            )
            val updatedTx = existing.copy(
                amount = roundedAmount,
                type = normalizedType,
                category = cleanCat,
                date = newDate.trim().ifBlank { existing.date },
                note = newNote,
                tags = newTags ?: existing.tags,
                accountId = newAccountId,
                toAccountId = effectiveToAccountId,
                updatedAt = Clock.System.now().toEpochMilliseconds()
            )
            txDao.update(updatedTx)
            val accountDao = db.localAccountDao()
            for ((accId, delta) in netDeltas) {
                accountDao.updateBalance(accId, delta)
            }
            notifyDataChanged()
            true
        }
    }

    suspend fun batchUpdateCategory(
        txIds: Collection<Long>,
        newCategory: String,
        db: AppDatabase = AppDatabase.getInstance()
    ): Int = withContext(Dispatchers.IO) {
        if (txIds.isEmpty()) return@withContext 0
        val cleanCat = cleanCategoryName(newCategory)
        writeMutex.withLock {
            val txDao = db.localTransactionDao()
            val nowMs = Clock.System.now().toEpochMilliseconds()
            var count = 0
            for (id in txIds.distinct()) {
                val existing = txDao.getById(id) ?: continue
                if (existing.type == "transfer") continue
                txDao.update(existing.copy(category = cleanCat, updatedAt = nowMs))
                count++
            }
            if (count > 0) notifyDataChanged()
            count
        }
    }

    suspend fun batchUpdateAccount(
        txIds: Collection<Long>,
        newAccountId: Int,
        db: AppDatabase = AppDatabase.getInstance()
    ): Int = withContext(Dispatchers.IO) {
        if (txIds.isEmpty()) return@withContext 0
        writeMutex.withLock {
            val txDao = db.localTransactionDao()
            val accountDao = db.localAccountDao()
            val nowMs = Clock.System.now().toEpochMilliseconds()
            var count = 0
            for (id in txIds.distinct()) {
                val existing = txDao.getById(id) ?: continue
                if (existing.accountId == newAccountId) continue
                if ((existing.type == "transfer" || existing.type == "savings") && existing.toAccountId == newAccountId) {
                    continue
                }
                val netDeltas = computeUpdateAccountDeltas(
                    oldTx = existing,
                    newType = existing.type,
                    newAmount = existing.amount,
                    newAccountId = newAccountId,
                    newToAccountId = existing.toAccountId
                )
                txDao.update(existing.copy(accountId = newAccountId, updatedAt = nowMs))
                for ((accId, delta) in netDeltas) {
                    accountDao.updateBalance(accId, delta)
                }
                count++
            }
            if (count > 0) notifyDataChanged()
            count
        }
    }

    suspend fun batchDeleteTransactions(
        txIds: Collection<Long>,
        db: AppDatabase = AppDatabase.getInstance()
    ): Int = withContext(Dispatchers.IO) {
        if (txIds.isEmpty()) return@withContext 0
        writeMutex.withLock {
            val txDao = db.localTransactionDao()
            val accountDao = db.localAccountDao()
            var count = 0
            for (id in txIds.distinct()) {
                val existing = txDao.getById(id) ?: continue
                val deltas = computeAccountDeltas(
                    type = existing.type,
                    amount = existing.amount,
                    accountId = existing.accountId,
                    toAccountId = existing.toAccountId
                )
                for ((accId, delta) in deltas) {
                    accountDao.updateBalance(accId, roundCents(-delta))
                }
                txDao.deleteById(id)
                count++
            }
            if (count > 0) notifyDataChanged()
            count
        }
    }

    suspend fun batchRestoreTransactions(
        txs: List<LocalTransaction>,
        db: AppDatabase = AppDatabase.getInstance()
    ): Int = withContext(Dispatchers.IO) {
        if (txs.isEmpty()) return@withContext 0
        writeMutex.withLock {
            val txDao = db.localTransactionDao()
            val accountDao = db.localAccountDao()
            var count = 0
            for (tx in txs) {
                txDao.insert(tx)
                val deltas = computeAccountDeltas(
                    type = tx.type,
                    amount = tx.amount,
                    accountId = tx.accountId,
                    toAccountId = tx.toAccountId
                )
                for ((accId, delta) in deltas) {
                    accountDao.updateBalance(accId, delta)
                }
                count++
            }
            if (count > 0) notifyDataChanged()
            count
        }
    }

    suspend fun batchUpdateDate(
        txIds: List<Long>,
        newDate: String,
        db: AppDatabase = AppDatabase.getInstance()
    ): Int = withContext(Dispatchers.IO) {
        val cleanDate = newDate.trim()
        if (txIds.isEmpty() || cleanDate.isBlank()) return@withContext 0
        writeMutex.withLock {
            val txDao = db.localTransactionDao()
            val nowMs = Clock.System.now().toEpochMilliseconds()
            var count = 0
            for (id in txIds.distinct()) {
                val existing = txDao.getById(id) ?: continue
                if (existing.date == cleanDate) continue
                txDao.update(existing.copy(date = cleanDate, updatedAt = nowMs))
                count++
            }
            if (count > 0) notifyDataChanged()
            count
        }
    }

    suspend fun batchUpdateTags(
        txIds: List<Long>,
        tagToAdd: String,
        db: AppDatabase = AppDatabase.getInstance()
    ): Int = withContext(Dispatchers.IO) {
        val cleanTag = tagToAdd.trim()
        if (txIds.isEmpty() || cleanTag.isBlank()) return@withContext 0
        writeMutex.withLock {
            val txDao = db.localTransactionDao()
            val nowMs = Clock.System.now().toEpochMilliseconds()
            var count = 0
            for (id in txIds.distinct()) {
                val existing = txDao.getById(id) ?: continue
                val updatedTags = appendTag(existing.tags, cleanTag)
                if (updatedTags == existing.tags) continue
                txDao.update(existing.copy(tags = updatedTags, updatedAt = nowMs))
                count++
            }
            if (count > 0) notifyDataChanged()
            count
        }
    }

    suspend fun createAccount(
        name: String,
        type: String,
        balance: Double,
        creditLimit: Double = 0.0,
        db: AppDatabase = AppDatabase.getInstance()
    ): LocalAccount = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val accountDao = db.localAccountDao()
            val existingAccounts = accountDao.getAll()
            val nextOrder = (existingAccounts.maxOfOrNull { it.orderNum } ?: 0) + 1
            val account = buildNewAccount(
                name = name,
                type = type,
                balance = balance,
                creditLimit = creditLimit,
                orderNum = nextOrder
            )
            if (existingAccounts.any { it.name.trim().equals(account.name, ignoreCase = true) }) {
                throw IllegalArgumentException("Account with name '${account.name}' already exists")
            }
            val insertedId = accountDao.insert(account).toInt()
            notifyDataChanged()
            account.copy(id = insertedId)
        }
    }

    suspend fun adjustAccountBalance(
        accountId: Int,
        newBalance: Double,
        db: AppDatabase = AppDatabase.getInstance()
    ): Boolean = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            if (!newBalance.isFinite()) return@withLock false
            val accountDao = db.localAccountDao()
            val existing = accountDao.getById(accountId) ?: return@withLock false
            accountDao.update(existing.copy(balance = roundCents(newBalance)))
            notifyDataChanged()
            true
        }
    }

    suspend fun deleteAccount(
        accountId: Int,
        db: AppDatabase = AppDatabase.getInstance()
    ) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            db.localAccountDao().deleteById(accountId)
            notifyDataChanged()
        }
    }

    suspend fun createCategory(
        name: String,
        type: String,
        icon: String = "🏷️",
        color: String = "#94a3b8",
        db: AppDatabase = AppDatabase.getInstance()
    ): LocalCategory = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val categoryDao = db.localCategoryDao()
            val existingCategories = categoryDao.getAll()
            val nextOrder = (existingCategories.maxOfOrNull { it.orderNum } ?: 0) + 1
            val category = buildNewCategory(
                name = name,
                type = type,
                icon = icon,
                color = color,
                orderNum = nextOrder
            )
            if (existingCategories.any {
                    it.name.trim().equals(category.name, ignoreCase = true) &&
                        it.type.trim().equals(category.type, ignoreCase = true)
                }
            ) {
                throw IllegalArgumentException("Category '${category.name}' (${category.type}) already exists")
            }
            val insertedId = categoryDao.insert(category).toInt()
            notifyDataChanged()
            category.copy(id = insertedId)
        }
    }

    suspend fun deleteCategory(
        categoryId: Int,
        db: AppDatabase = AppDatabase.getInstance()
    ) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            db.localCategoryDao().deleteById(categoryId)
            notifyDataChanged()
        }
    }

    private fun filterTransactionsByPeriod(
        transactions: List<LocalTransaction>,
        yearMonth: String,
        period: String
    ): List<LocalTransaction> {
        if (yearMonth.isBlank()) return transactions
        return when (period) {
            "3m" -> {
                val startMonth = shiftMonth(yearMonth, -2)
                val lastDay = daysInMonth(yearMonth).toString().padStart(2, '0')
                val startDate = "$startMonth-01"
                val endDate = "$yearMonth-$lastDay"
                transactions.filter { it.date >= startDate && it.date <= endDate }
            }
            "year" -> {
                val yearPrefix = yearMonth.substringBefore('-')
                transactions.filter { it.date.startsWith(yearPrefix) }
            }
            else -> {
                transactions.filter { it.date.startsWith(yearMonth) }
            }
        }
    }

    private fun currentTimeHms(): String {
        val dt = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        val h = dt.hour.toString().padStart(2, '0')
        val m = dt.minute.toString().padStart(2, '0')
        val s = dt.second.toString().padStart(2, '0')
        return "$h:$m:$s"
    }

    private fun roundCents(value: Double): Double {
        val rounded = round(value * 100.0) / 100.0
        return if (rounded == 0.0) 0.0 else rounded
    }
}
