package com.siangloh.ledger.data

import android.content.Context
import android.util.Log
import com.siangloh.ledger.data.entities.LocalAccount
import com.siangloh.ledger.data.entities.LocalCategory
import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.parser.LocalParsedResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import com.siangloh.ledger.NetworkHelper
import java.text.SimpleDateFormat
import java.util.*

object LocalLedgerRepository {
    private const val TAG = "LocalLedgerRepository"
    const val TAG_FROM_SAVINGS = "动用储蓄"
    const val TAG_SAVINGS_GOAL_PREFIX = "储蓄目标:"
    const val TAG_FIXED_SAVINGS_PREFIX = "固定储蓄:"
    private val GENERIC_FIXED_SAVINGS_NAMES = setOf("储蓄", "savings", "simpanan")
    private val initMutex = Mutex()
    private val cloudSyncScope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())

    fun isFromSavings(tags: String): Boolean {
        if (tags.isBlank()) return false
        val lower = tags.lowercase(Locale.ROOT)
        return lower.contains(TAG_FROM_SAVINGS) || lower.contains("from_savings")
    }

    fun extractSavingsGoalName(tags: String): String? {
        if (tags.isBlank()) return null
        return tags.split(',', '，')
            .asSequence()
            .map { it.trim().removePrefix("#").trim() }
            .firstNotNullOfOrNull { token ->
                when {
                    token.startsWith(TAG_SAVINGS_GOAL_PREFIX) ->
                        token.removePrefix(TAG_SAVINGS_GOAL_PREFIX).trim().takeIf { it.isNotEmpty() }
                    token.startsWith("储蓄目标：") ->
                        token.removePrefix("储蓄目标：").trim().takeIf { it.isNotEmpty() }
                    else -> null
                }
            }
    }

    fun extractFixedSavingsName(tags: String?): String? {
        if (tags.isNullOrBlank()) return null
        return tags.split(',', '，')
            .asSequence()
            .map { it.trim().removePrefix("#").trim() }
            .firstNotNullOfOrNull { token ->
                when {
                    token.startsWith(TAG_FIXED_SAVINGS_PREFIX) ->
                        token.removePrefix(TAG_FIXED_SAVINGS_PREFIX).trim().takeIf { it.isNotEmpty() }
                    token.startsWith("固定储蓄：") ->
                        token.removePrefix("固定储蓄：").trim().takeIf { it.isNotEmpty() }
                    else -> null
                }
            }
    }

    fun withFromSavingsTag(
        tags: String,
        enabled: Boolean,
        goalName: String? = null,
        fixedSavingsName: String? = null
    ): String {
        val tokens = tags.split(',', '，')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot {
                val stripped = it.removePrefix("#").trim()
                val norm = stripped.lowercase(Locale.ROOT)
                norm == TAG_FROM_SAVINGS ||
                    norm == "from_savings" ||
                    stripped.startsWith(TAG_SAVINGS_GOAL_PREFIX) ||
                    stripped.startsWith("储蓄目标：") ||
                    stripped.startsWith(TAG_FIXED_SAVINGS_PREFIX) ||
                    stripped.startsWith("固定储蓄：")
            }
            .toMutableList()
        if (enabled) {
            tokens.add(TAG_FROM_SAVINGS)
            val cleanFixed = fixedSavingsName?.trim().orEmpty()
            val cleanGoal = goalName?.trim().orEmpty()
            if (cleanFixed.isNotEmpty()) {
                tokens.add("$TAG_FIXED_SAVINGS_PREFIX$cleanFixed")
            } else if (cleanGoal.isNotEmpty()) {
                tokens.add("$TAG_SAVINGS_GOAL_PREFIX$cleanGoal")
            }
        }
        return tokens.joinToString(", ")
    }

    fun appendTag(existingTags: String, tagToAdd: String): String {
        val cleanTag = tagToAdd.trim().trim(',', '，').trim()
        if (cleanTag.isEmpty()) return existingTags.trim()
        val tokens = existingTags.split(',', '，')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        val targetNorm = cleanTag.removePrefix("#").lowercase(Locale.ROOT)
        val alreadyExists = tokens.any { it.removePrefix("#").lowercase(Locale.ROOT) == targetNorm }
        if (!alreadyExists) {
            tokens.add(cleanTag)
        }
        return tokens.joinToString(", ")
    }

    suspend fun initDefaultsIfNeeded(context: Context) = withContext(Dispatchers.IO) {
        initMutex.withLock {
            try {
                val db = AppDatabase.getInstance(context)
                val prefs = context.getSharedPreferences("ledger_repo_prefs", Context.MODE_PRIVATE)
                val existingAccounts = db.localAccountDao().getAll()
                if (existingAccounts.isEmpty()) {
                    val defaults = listOf(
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
                    db.localAccountDao().insertAll(defaults)
                    prefs.edit().putBoolean("seeded_moomoo_gxbank_v1", true).apply()
                } else {
                    val seenNames = mutableSetOf<String>()
                    for (acc in existingAccounts) {
                        val normName = acc.name.trim().lowercase(Locale.ROOT)
                        if (!seenNames.add(normName)) {
                            db.localAccountDao().deleteById(acc.id)
                        }
                    }
                    if (!prefs.getBoolean("seeded_moomoo_gxbank_v1", false)) {
                        var nextOrder = (existingAccounts.maxOfOrNull { it.orderNum } ?: 6) + 1
                        val hasPublicBank = existingAccounts.any { it.name.equals("Public Bank", ignoreCase = true) }
                        if (!hasPublicBank) {
                            db.localAccountDao().insert(
                                LocalAccount(name = "Public Bank", type = "savings", balance = 0.0, orderNum = nextOrder++)
                            )
                        }
                        val hasMoomoo = existingAccounts.any { it.name.contains("Moomoo", ignoreCase = true) }
                        if (!hasMoomoo) {
                            db.localAccountDao().insert(
                                LocalAccount(name = "Moomoo", type = "investment", balance = 0.0, orderNum = nextOrder++)
                            )
                        }
                        val hasGxBank = existingAccounts.any {
                            it.name.contains("GXBank", ignoreCase = true) || it.name.contains("GX Bank", ignoreCase = true)
                        }
                        if (!hasGxBank) {
                            db.localAccountDao().insert(
                                LocalAccount(name = "GXBank", type = "savings", balance = 0.0, orderNum = nextOrder++)
                            )
                        }
                        prefs.edit().putBoolean("seeded_moomoo_gxbank_v1", true).apply()
                    }
                }

                val existingCategories = db.localCategoryDao().getAll()
                if (existingCategories.isEmpty()) {
                    val defaults = listOf(
                        LocalCategory(name = "餐饮", type = "expense", icon = "🍔", color = "#fb923c", orderNum = 1),
                        LocalCategory(name = "交通", type = "expense", icon = "🚗", color = "#38bdf8", orderNum = 2),
                        LocalCategory(name = "杂货", type = "expense", icon = "🛒", color = "#34d399", orderNum = 3),
                        LocalCategory(name = "购物", type = "expense", icon = "🛍️", color = "#f472b6", orderNum = 4),
                        LocalCategory(name = "账单", type = "expense", icon = "💡", color = "#818cf8", orderNum = 5),
                        LocalCategory(name = "娱乐", type = "expense", icon = "🎮", color = "#a78bfa", orderNum = 6),
                        LocalCategory(name = "医疗", type = "expense", icon = "💊", color = "#f87171", orderNum = 7),
                        LocalCategory(name = "其他", type = "expense", icon = "🏷️", color = "#94a3b8", orderNum = 8),
                        LocalCategory(name = "工资", type = "income", icon = "💰", color = "#10b981", orderNum = 9),
                        LocalCategory(name = "兼职", type = "income", icon = "💼", color = "#06b6d4", orderNum = 10),
                        LocalCategory(name = "理财", type = "income", icon = "📈", color = "#6366f1", orderNum = 11),
                        LocalCategory(name = "其他收入", type = "income", icon = "🏷️", color = "#64748b", orderNum = 12)
                    )
                    db.localCategoryDao().insertAll(defaults)
                } else {
                    val seenCats = mutableSetOf<String>()
                    for (cat in existingCategories) {
                        val clean = com.siangloh.ledger.ui.compose.CategoryUiHelper.cleanCategoryName(cat.name)
                        if (!seenCats.add("${clean}_${cat.type}")) {
                            db.localCategoryDao().deleteById(cat.id)
                        } else if (clean != cat.name) {
                            db.localCategoryDao().deleteById(cat.id)
                            db.localCategoryDao().insert(cat.copy(id = 0, name = clean))
                        }
                    }
                }

                // Self-healing: 修复以往存入 local_transactions 中的畸形/JSON 字符串分类
                try {
                    val allTxs = db.localTransactionDao().getAll()
                    for (tx in allTxs) {
                        if (tx.category.contains("{") || tx.category.contains("category") || tx.category.contains("'") || tx.category.contains("\"")) {
                            val cleanCat = com.siangloh.ledger.ui.compose.CategoryUiHelper.cleanCategoryName(tx.category)
                            if (cleanCat != tx.category) {
                                db.localTransactionDao().updateCategory(tx.id, cleanCat)
                            }
                        }
                    }
                } catch (_: Exception) {}

                // 自动将以往积攒在本地离线表里的待处理通知解析并补录进 local_transactions
                val pendingNotifs = db.pendingNotificationDao().getAllNotifications()
                if (pendingNotifs.isNotEmpty()) {
                    Log.i(TAG, "Importing ${pendingNotifs.size} pending notifications into local ledger...")
                    for (p in pendingNotifs) {
                        val parsed = com.siangloh.ledger.parser.LocalNotificationParser.parse(p.rawText, p.packageName)
                        if (parsed != null && parsed.amount > 0 && !parsed.isPromo && !parsed.isInternalTransfer) {
                            internalRecordNotification(context, db, parsed)
                        }
                        db.pendingNotificationDao().delete(p.id)
                    }
                }

                // 迁移以往从服务器缓存保存在本地 SharedPreferences 里的历史交易记录到 local_transactions (仅首次迁移一次)
                val spMigration = context.getSharedPreferences("ledger_migration_flags", Context.MODE_PRIVATE)
                val alreadyMigrated = spMigration.getBoolean("historical_cache_migrated_v1", false)
                if (!alreadyMigrated) {
                    try {
                        val spRecords = context.getSharedPreferences("ledger_records_cache", Context.MODE_PRIVATE)
                        val allEntries = spRecords.all
                        if (allEntries.isNotEmpty()) {
                            val existingTx = db.localTransactionDao().getAll()
                            val existingKeys = existingTx.map { "${it.date}_${it.type}_${it.amount}_${it.note}" }.toMutableSet()
                            val toInsert = mutableListOf<LocalTransaction>()

                            for ((key, value) in allEntries) {
                                if (key.startsWith("ts_")) continue
                                val jsonStr = value as? String ?: continue
                                try {
                                    val root = JSONObject(jsonStr)
                                    val itemsArr = root.optJSONArray("items") ?: continue
                                    for (i in 0 until itemsArr.length()) {
                                        val it = itemsArr.optJSONObject(i) ?: continue
                                        val d = it.optString("date", "")
                                        val t = it.optString("type", "expense")
                                        val amt = it.optDouble("amount", 0.0)
                                        val note = it.optString("note", "")
                                        val cat = it.optString("category", "其他")
                                        val channel = it.optString("channel").takeIf { ch -> ch.isNotBlank() && ch != "null" }
                                        val src = it.optString("source", "manual")
                                        val dedupeKey = "${d}_${t}_${amt}_${note}"
                                        if (amt > 0 && d.isNotBlank() && !existingKeys.contains(dedupeKey)) {
                                            existingKeys.add(dedupeKey)
                                            toInsert.add(
                                                LocalTransaction(
                                                    date = d,
                                                    time = it.optString("time", "12:00:00"),
                                                    type = t,
                                                    category = cat,
                                                    amount = amt,
                                                    note = note,
                                                    tags = it.optString("tags", ""),
                                                    accountId = it.optInt("accountId", 0).takeIf { a -> a > 0 },
                                                    source = src,
                                                    channel = channel,
                                                    createdAt = System.currentTimeMillis(),
                                                    updatedAt = System.currentTimeMillis()
                                                )
                                            )
                                        }
                                    }
                                } catch (_: Exception) {}
                            }
                            if (toInsert.isNotEmpty()) {
                                Log.i(TAG, "Migrated ${toInsert.size} historical cached transactions into local_transactions!")
                                db.localTransactionDao().insertAll(toInsert)

                                // 自动补充历史遗留分类
                                val allCats = db.localCategoryDao().getAll().map { it.name }.toMutableSet()
                                val newCats = toInsert.map { it.category }.distinct().filter { it.isNotBlank() && !allCats.contains(it) }
                                if (newCats.isNotEmpty()) {
                                    val newCatEntities = newCats.mapIndexed { idx, name ->
                                        LocalCategory(name = name, type = "expense", icon = "🏷️", color = "#94a3b8", orderNum = 20 + idx)
                                    }
                                    db.localCategoryDao().insertAll(newCatEntities)
                                }
                            }
                            // 迁移完成后清空旧缓存并标记已完成迁移，防止删除记录后被重新还原
                            spRecords.edit().clear().apply()
                        }
                        spMigration.edit().putBoolean("historical_cache_migrated_v1", true).apply()
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to migrate historical cache: ${e.message}")
                    }

                    // 自动修复与补全本地流水中缺失 account_id 的渠道交易
                    try {
                        val nullAccountTxs = db.localTransactionDao().getAll().filter { it.accountId == null }
                        if (nullAccountTxs.isNotEmpty()) {
                            val allAccounts = db.localAccountDao().getAll()
                            for (tx in nullAccountTxs) {
                                val fallback = resolveAccountFallback(tx.channel, tx.note, allAccounts)
                                if (fallback != null) {
                                    db.localTransactionDao().update(
                                        tx.copy(accountId = fallback.id, updatedAt = System.currentTimeMillis())
                                    )
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to backfill missing account_id in local_transactions: ${e.message}")
                    }
                }
                Unit
            } catch (e: Exception) {
                Log.w(TAG, "Failed to initialize default accounts/categories: ${e.message}")
            }
        }
    }

    fun resolveAccountFallback(
        channel: String?,
        note: String?,
        accounts: Collection<LocalAccount>
    ): LocalAccount? {
        fun matchText(text: String): LocalAccount? {
            if (text.isBlank()) return null
            return when {
                text.contains("touch") || text.contains("tng") ->
                    accounts.find { it.name.contains("Touch", ignoreCase = true) || it.name.contains("tng", ignoreCase = true) }
                        ?: accounts.find { it.type == "e_wallet" }
                text.contains("grab") ->
                    accounts.find { it.name.contains("Grab", ignoreCase = true) }
                text.contains("maybank") || text.contains("mae") || text.contains("m2u") ->
                    accounts.find { it.name.contains("Maybank", ignoreCase = true) || it.name.contains("mae", ignoreCase = true) }
                text.contains("cimb") ->
                    accounts.find { it.name.contains("CIMB", ignoreCase = true) }
                text.contains("public") || text.contains("pbb") || text.contains("mypb") ->
                    accounts.find { it.name.contains("Public", ignoreCase = true) }
                text.contains("shopee") ->
                    accounts.find { it.name.contains("Shopee", ignoreCase = true) }
                text.contains("rhb") ->
                    accounts.find { it.name.contains("RHB", ignoreCase = true) }
                text.contains("hong leong") || text.contains("hlb") ->
                    accounts.find { it.name.contains("Hong Leong", ignoreCase = true) || it.name.contains("HLB", ignoreCase = true) }
                text.contains("gxbank") || text.contains("gx bank") ->
                    accounts.find { it.name.contains("GXBank", ignoreCase = true) || it.name.contains("GX Bank", ignoreCase = true) }
                text.contains("boost") ->
                    accounts.find { it.name.contains("Boost", ignoreCase = true) }
                text.contains("aeon") ->
                    accounts.find { it.name.contains("AEON", ignoreCase = true) }
                text.contains("wise") || text.contains("transferwise") ->
                    accounts.find { it.name.contains("Wise", ignoreCase = true) }
                text.contains("bigpay") ->
                    accounts.find { it.name.contains("BigPay", ignoreCase = true) }
                text.contains("setel") ->
                    accounts.find { it.name.contains("Setel", ignoreCase = true) }
                text.contains("alipay") || text.contains("支付宝") ->
                    accounts.find { it.name.contains("Alipay", ignoreCase = true) || it.name.contains("支付宝", ignoreCase = true) }
                text.contains("wechat") || text.contains("微信") || text.contains("weixin") ->
                    accounts.find { it.name.contains("WeChat", ignoreCase = true) || it.name.contains("微信", ignoreCase = true) }
                text.contains("youtrip") ->
                    accounts.find { it.name.contains("YouTrip", ignoreCase = true) }
                text.contains("revolut") ->
                    accounts.find { it.name.contains("Revolut", ignoreCase = true) }
                text.contains("paypal") ->
                    accounts.find { it.name.contains("PayPal", ignoreCase = true) }
                text.contains("dbs") || text.contains("posb") ->
                    accounts.find { it.name.contains("DBS", ignoreCase = true) || it.name.contains("POSB", ignoreCase = true) }
                text.contains("truemoney") ->
                    accounts.find { it.name.contains("TrueMoney", ignoreCase = true) }
                text.contains("line pay") || text.contains("linepay") ->
                    accounts.find { it.name.contains("LINE Pay", ignoreCase = true) || it.name.contains("LinePay", ignoreCase = true) }
                text.contains("paypay") ->
                    accounts.find { it.name.contains("PayPay", ignoreCase = true) }
                text.contains("moomoo") || text.contains("futu") ->
                    accounts.find { it.name.contains("Moomoo", ignoreCase = true) }
                        ?: accounts.find { it.type == "investment" }
                text.contains("credit") || text.contains("信用卡") || text.contains("card") ->
                    accounts.find { it.type == "credit_card" || it.name.contains("信用卡", ignoreCase = true) }
                else -> null
            }
        }
        val ch = (channel ?: "").lowercase(Locale.ROOT)
        val nt = (note ?: "").lowercase(Locale.ROOT)
        return matchText(ch) ?: matchText(nt)
    }

    fun isMemorizableMerchant(rawMerchant: String): Boolean {
        val m = rawMerchant.trim()
        if (m.length < 2) return false
        val lower = m.lowercase(Locale.US)
        val blockedExact = setOf("本地消费", "本地入账", "日常消费", "本地商户", "转账", "local spending", "local income")
        if (lower in blockedExact) return false
        val blockedPrefixes = listOf("转账给 ", "收到 ", "transfer to ", "received from ")
        if (blockedPrefixes.any { lower.startsWith(it) }) return false
        val blockedSuffixes = listOf(" 消费", " 入账", "支出")
        if (blockedSuffixes.any { m.endsWith(it) }) return false
        return true
    }

    fun saveMerchantCategoryRule(context: Context, rawMerchant: String, category: String) {
        if (!isMemorizableMerchant(rawMerchant)) return
        val cleanCat = com.siangloh.ledger.ui.compose.CategoryUiHelper.cleanCategoryName(category)
        if (cleanCat.isBlank() || cleanCat == "其他" || cleanCat == "转账") return
        val key = rawMerchant.trim().lowercase(Locale.US)
        context.getSharedPreferences("merchant_category_memory", Context.MODE_PRIVATE)
            .edit()
            .putString(key, cleanCat)
            .apply()
    }

    fun lookupMerchantCategoryRule(context: Context, rawMerchant: String): String? {
        if (!isMemorizableMerchant(rawMerchant)) return null
        val key = rawMerchant.trim().lowercase(Locale.US)
        return context.getSharedPreferences("merchant_category_memory", Context.MODE_PRIVATE)
            .getString(key, null)
            ?.takeIf { it.isNotBlank() }
    }

    private suspend fun internalRecordNotification(context: Context, db: AppDatabase, parsed: LocalParsedResult): Long {
        val accounts = db.localAccountDao().getAll()
        val matchedAccount = resolveAccountFallback(parsed.channel, parsed.merchant, accounts) ?: accounts.firstOrNull()
        val effectiveCategory = if (parsed.type == "expense") {
            lookupMerchantCategoryRule(context, parsed.merchant) ?: parsed.category
        } else {
            parsed.category
        }

        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val tx = LocalTransaction(
            date = parsed.date,
            time = timeStr,
            type = parsed.type,
            category = effectiveCategory,
            amount = parsed.amount,
            note = parsed.merchant,
            tags = "自动记账",
            accountId = matchedAccount?.id,
            source = "auto_notification",
            channel = parsed.channel,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )

        val id = db.localTransactionDao().insert(tx)

        if (matchedAccount != null) {
            val delta = if (parsed.type == "income") parsed.amount else -parsed.amount
            db.localAccountDao().updateBalance(matchedAccount.id, delta)
        }

        val appCtx = context.applicationContext
        cloudSyncScope.launch {
            TursoCloudClient.insertTransaction(appCtx, tx.copy(id = id))
        }
        notifyDataChanged(context)
        return id
    }

    fun notifyDataChanged(context: Context) {
        try {
            LocalDataStore.clearOverviewCache(context)
            CashflowRepository.invalidate(context)
            NativeLedgerApi.invalidateCache()
            val intent = android.content.Intent("com.siangloh.ledger.DATA_SYNCED").setPackage(context.packageName)
            context.sendBroadcast(intent)
            com.siangloh.ledger.widget.LedgerAppWidgetProvider.notifyDataChanged(context)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to notify data changed: ${e.message}")
        }
    }

    suspend fun recordNotificationTransaction(context: Context, parsed: LocalParsedResult): Long = withContext(Dispatchers.IO) {
        initDefaultsIfNeeded(context)
        val db = AppDatabase.getInstance(context)
        internalRecordNotification(context, db, parsed)
    }

    suspend fun createTransaction(
        context: Context,
        date: String,
        type: String,
        category: String,
        amount: Double,
        note: String,
        tags: String = "",
        accountId: Int? = null,
        toAccountId: Int? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            initDefaultsIfNeeded(context)
            val db = AppDatabase.getInstance(context)
            val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

            val tx = LocalTransaction(
                date = date,
                time = timeStr,
                type = type,
                category = category,
                amount = amount,
                note = note,
                tags = tags,
                accountId = accountId,
                toAccountId = toAccountId,
                source = "manual",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )

            val id = db.localTransactionDao().insert(tx)

            if (accountId != null) {
                val delta = if (type == "income") amount else -amount
                db.localAccountDao().updateBalance(accountId, delta)
            }
            if (type == "transfer" && toAccountId != null) {
                db.localAccountDao().updateBalance(toAccountId, amount)
            }

            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.insertTransaction(appCtx, tx.copy(id = id))
            }
            notifyDataChanged(context)
            Result.success(id)
        } catch (e: Exception) {
            Log.e(TAG, "createTransaction failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun updateTransaction(
        context: Context,
        id: Long,
        date: String,
        type: String,
        category: String,
        amount: Double,
        note: String,
        tags: String = "",
        accountId: Int? = null,
        toAccountId: Int? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val old = db.localTransactionDao().getById(id) ?: return@withContext Result.failure(Exception("交易不存在"))

            // 1. 恢复旧余额
            old.accountId?.let { oldAccountId ->
                val oldRevert = if (old.type == "income") -old.amount else old.amount
                db.localAccountDao().updateBalance(oldAccountId, oldRevert)
            }
            if (old.type == "transfer") {
                old.toAccountId?.let { oldToAccountId ->
                    db.localAccountDao().updateBalance(oldToAccountId, -old.amount)
                }
            }

            // 2. 更新交易
            val updated = old.copy(
                date = date,
                type = type,
                category = category,
                amount = amount,
                note = note,
                tags = tags,
                accountId = accountId,
                toAccountId = toAccountId,
                updatedAt = System.currentTimeMillis()
            )
            db.localTransactionDao().update(updated)
            if (type == "expense" && old.category != category) {
                saveMerchantCategoryRule(context, note, category)
            }

            // 3. 应用新余额
            if (accountId != null) {
                val newDelta = if (type == "income") amount else -amount
                db.localAccountDao().updateBalance(accountId, newDelta)
            }
            if (type == "transfer" && toAccountId != null) {
                db.localAccountDao().updateBalance(toAccountId, amount)
            }

            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.updateTransaction(appCtx, updated)
            }
            notifyDataChanged(context)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "updateTransaction failed for id=$id: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun deleteTransaction(context: Context, id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val old = db.localTransactionDao().getById(id)

            if (old != null) {
                // Save to local recycle bin before deleting
                try {
                    val sp = context.getSharedPreferences("local_recycle_bin_prefs", Context.MODE_PRIVATE)
                    val existing = sp.getString("trash_items", "[]") ?: "[]"
                    val trashArr = JSONArray(existing)
                    trashArr.put(JSONObject().apply {
                        put("id", old.id)
                        put("date", old.date)
                        put("time", old.time)
                        put("type", old.type)
                        put("category", old.category)
                        put("amount", old.amount)
                        put("note", old.note)
                        put("tags", old.tags)
                        put("account_id", old.accountId ?: 0)
                        put("source", old.source)
                        put("deleted_at", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date()))
                    })
                    sp.edit().putString("trash_items", trashArr.toString()).apply()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to save deleted tx id=$id to recycle bin: ${e.message}", e)
                }

                old.accountId?.let { oldAccountId ->
                    val revert = if (old.type == "income") -old.amount else old.amount
                    db.localAccountDao().updateBalance(oldAccountId, revert)
                }
                if (old.type == "transfer") {
                    old.toAccountId?.let { oldToAccountId ->
                        db.localAccountDao().updateBalance(oldToAccountId, -old.amount)
                    }
                }
                db.localTransactionDao().deleteById(id)
            }

            try {
                db.pendingTransactionDao().deleteById(id)
            } catch (e: Exception) {
                Log.d(TAG, "No pending tx to delete for id=$id: ${e.message}")
            }

            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.deleteTransaction(appCtx, id, permanent = false)
            }
            notifyDataChanged(context)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "deleteTransaction failed for id=$id: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量修改分类（仅更新 category，严禁修改 accountId 或账户余额；跳过内部转账记录）。
     * 全部完成后仅触发一次 invalidateCache 与 notifyDataChanged。
     */
    suspend fun batchUpdateCategory(
        context: Context,
        txIds: List<Long>,
        newCategory: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            if (txIds.isEmpty()) return@withContext Result.success(0)
            val db = AppDatabase.getInstance(context)
            val cleanCat = com.siangloh.ledger.ui.compose.CategoryUiHelper.cleanCategoryName(newCategory)
            val updatedIds = mutableListOf<Long>()

            for (id in txIds.distinct()) {
                val old = db.localTransactionDao().getById(id) ?: continue
                if (old.type == "transfer") continue
                db.localTransactionDao().updateCategory(id, cleanCat)
                if (old.type == "expense" && old.category != cleanCat) {
                    saveMerchantCategoryRule(context, old.note, cleanCat)
                }
                updatedIds.add(id)
            }

            if (updatedIds.isNotEmpty()) {
                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    for (id in updatedIds) {
                        TursoCloudClient.updateTransactionCategory(appCtx, id, cleanCat)
                    }
                }
                notifyDataChanged(context)
            }
            Result.success(updatedIds.size)
        } catch (e: Exception) {
            Log.w(TAG, "batchUpdateCategory failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量修改账户并重算新旧账户余额（跳过已是目标账户或转入账户等于目标账户的转账）。
     * 全部完成后仅触发一次 invalidateCache 与 notifyDataChanged。
     */
    suspend fun batchUpdateAccount(
        context: Context,
        txIds: List<Long>,
        newAccountId: Int
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            if (txIds.isEmpty()) return@withContext Result.success(0)
            val db = AppDatabase.getInstance(context)
            val updatedTxs = mutableListOf<LocalTransaction>()
            val now = System.currentTimeMillis()

            for (id in txIds.distinct()) {
                val old = db.localTransactionDao().getById(id) ?: continue
                if (old.accountId == newAccountId) continue
                if (old.type == "transfer" && old.toAccountId == newAccountId) continue

                // 1. 恢复旧账户余额（仅当 DB 中实际存在旧 accountId 时）
                old.accountId?.let { oldAccountId ->
                    val oldRevert = if (old.type == "income") -old.amount else old.amount
                    db.localAccountDao().updateBalance(oldAccountId, oldRevert)
                }

                // 2. 更新记录的账户归属
                val updated = old.copy(
                    accountId = newAccountId,
                    updatedAt = now
                )
                db.localTransactionDao().update(updated)

                // 3. 应用新账户余额
                val newDelta = if (old.type == "income") old.amount else -old.amount
                db.localAccountDao().updateBalance(newAccountId, newDelta)

                updatedTxs.add(updated)
            }

            if (updatedTxs.isNotEmpty()) {
                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    for (tx in updatedTxs) {
                        TursoCloudClient.updateTransaction(appCtx, tx)
                    }
                }
                notifyDataChanged(context)
            }
            Result.success(updatedTxs.size)
        } catch (e: Exception) {
            Log.w(TAG, "batchUpdateAccount failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量删除交易记录并恢复对应账户余额（同时写入本地回收站）。
     * 全部完成后仅触发一次 invalidateCache 与 notifyDataChanged。
     */
    suspend fun batchDeleteTransactions(
        context: Context,
        txIds: List<Long>
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            if (txIds.isEmpty()) return@withContext Result.success(0)
            val db = AppDatabase.getInstance(context)
            val deletedEntities = mutableListOf<LocalTransaction>()
            val deletedIds = mutableListOf<Long>()

            for (id in txIds.distinct()) {
                val old = db.localTransactionDao().getById(id)
                if (old != null) {
                    deletedEntities.add(old)
                    old.accountId?.let { oldAccountId ->
                        val revert = if (old.type == "income") -old.amount else old.amount
                        db.localAccountDao().updateBalance(oldAccountId, revert)
                    }
                    if (old.type == "transfer") {
                        old.toAccountId?.let { oldToAccountId ->
                            db.localAccountDao().updateBalance(oldToAccountId, -old.amount)
                        }
                    }
                    db.localTransactionDao().deleteById(id)
                    deletedIds.add(id)
                }

                try {
                    db.pendingTransactionDao().deleteById(id)
                } catch (e: Exception) {
                    Log.d(TAG, "No pending tx to delete for id=$id: ${e.message}")
                }
            }

            if (deletedEntities.isNotEmpty()) {
                try {
                    val sp = context.getSharedPreferences("local_recycle_bin_prefs", Context.MODE_PRIVATE)
                    val existing = sp.getString("trash_items", "[]") ?: "[]"
                    val trashArr = JSONArray(existing)
                    val deletedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
                    for (old in deletedEntities) {
                        trashArr.put(JSONObject().apply {
                            put("id", old.id)
                            put("date", old.date)
                            put("time", old.time)
                            put("type", old.type)
                            put("category", old.category)
                            put("amount", old.amount)
                            put("note", old.note)
                            put("tags", old.tags)
                            put("account_id", old.accountId ?: 0)
                            put("source", old.source)
                            put("deleted_at", deletedAt)
                        })
                    }
                    sp.edit().putString("trash_items", trashArr.toString()).apply()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to save batch deleted txs to recycle bin: ${e.message}", e)
                }
            }

            if (deletedIds.isNotEmpty()) {
                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    for (id in deletedIds) {
                        TursoCloudClient.deleteTransaction(appCtx, id, permanent = false)
                    }
                }
                notifyDataChanged(context)
            }
            Result.success(deletedIds.size)
        } catch (e: Exception) {
            Log.w(TAG, "batchDeleteTransactions failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量撤销删除：重新写入交易记录并重算账户余额，同步清理本地回收站。
     * 全部完成后仅触发一次 notifyDataChanged。
     */
    suspend fun batchRestoreTransactions(
        context: Context,
        records: List<TransactionRecord>
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            if (records.isEmpty()) return@withContext Result.success(0)
            val db = AppDatabase.getInstance(context)
            val restoredEntities = mutableListOf<LocalTransaction>()
            val restoredIdSet = mutableSetOf<Long>()

            for (record in records.distinctBy { it.id }) {
                val entity = LocalTransaction(
                    id = record.id,
                    date = record.date,
                    time = "",
                    type = record.type,
                    category = record.category,
                    amount = record.amount,
                    note = record.note,
                    tags = record.tags,
                    accountId = record.accountId,
                    toAccountId = record.toAccountId,
                    source = record.source,
                    channel = record.channel
                )
                db.localTransactionDao().insert(entity)
                record.accountId?.let { accId ->
                    val delta = if (record.type == "income") record.amount else -record.amount
                    db.localAccountDao().updateBalance(accId, delta)
                }
                if (record.type == "transfer") {
                    record.toAccountId?.let { toAccId ->
                        db.localAccountDao().updateBalance(toAccId, record.amount)
                    }
                }
                restoredEntities.add(entity)
                restoredIdSet.add(record.id)
            }

            if (restoredIdSet.isNotEmpty()) {
                try {
                    val sp = context.getSharedPreferences("local_recycle_bin_prefs", Context.MODE_PRIVATE)
                    val existing = sp.getString("trash_items", "[]") ?: "[]"
                    val trashArr = JSONArray(existing)
                    val remaining = JSONArray()
                    for (i in 0 until trashArr.length()) {
                        val obj = trashArr.optJSONObject(i) ?: continue
                        if (obj.optLong("id", -1L) !in restoredIdSet) {
                            remaining.put(obj)
                        }
                    }
                    sp.edit().putString("trash_items", remaining.toString()).apply()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to prune restored txs from recycle bin: ${e.message}", e)
                }

                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    for (entity in restoredEntities) {
                        TursoCloudClient.restoreTransaction(appCtx, entity)
                    }
                }
                notifyDataChanged(context)
            }
            Result.success(restoredEntities.size)
        } catch (e: Exception) {
            Log.w(TAG, "batchRestoreTransactions failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量修改日期（全部完成后仅触发一次 notifyDataChanged）。
     */
    suspend fun batchUpdateDate(
        context: Context,
        txIds: List<Long>,
        newDate: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val cleanDate = newDate.trim()
            if (txIds.isEmpty() || cleanDate.isBlank()) return@withContext Result.success(0)
            val db = AppDatabase.getInstance(context)
            val updatedTxs = mutableListOf<LocalTransaction>()
            val now = System.currentTimeMillis()

            for (id in txIds.distinct()) {
                val old = db.localTransactionDao().getById(id) ?: continue
                if (old.date == cleanDate) continue
                val updated = old.copy(
                    date = cleanDate,
                    updatedAt = now
                )
                db.localTransactionDao().update(updated)
                updatedTxs.add(updated)
            }

            if (updatedTxs.isNotEmpty()) {
                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    for (tx in updatedTxs) {
                        TursoCloudClient.updateTransaction(appCtx, tx)
                    }
                }
                notifyDataChanged(context)
            }
            Result.success(updatedTxs.size)
        } catch (e: Exception) {
            Log.w(TAG, "batchUpdateDate failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量追加标签（逗号分隔且自动去重，全部完成后仅触发一次 notifyDataChanged）。
     */
    suspend fun batchUpdateTags(
        context: Context,
        txIds: List<Long>,
        tagToAdd: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val cleanTag = tagToAdd.trim()
            if (txIds.isEmpty() || cleanTag.isBlank()) return@withContext Result.success(0)
            val db = AppDatabase.getInstance(context)
            val updatedTxs = mutableListOf<LocalTransaction>()
            val now = System.currentTimeMillis()

            for (id in txIds.distinct()) {
                val old = db.localTransactionDao().getById(id) ?: continue
                val mergedTags = appendTag(old.tags, cleanTag)
                if (mergedTags == old.tags) continue
                val updated = old.copy(
                    tags = mergedTags,
                    updatedAt = now
                )
                db.localTransactionDao().update(updated)
                updatedTxs.add(updated)
            }

            if (updatedTxs.isNotEmpty()) {
                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    for (tx in updatedTxs) {
                        TursoCloudClient.updateTransaction(appCtx, tx)
                    }
                }
                notifyDataChanged(context)
            }
            Result.success(updatedTxs.size)
        } catch (e: Exception) {
            Log.w(TAG, "batchUpdateTags failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 获取近期支出记录，供收入/回扣/朋友还款进行手动抵扣选择
     */
    suspend fun getRecentExpenses(context: Context, limit: Int = 20): Result<List<TransactionRecord>> = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val accountsMap = db.localAccountDao().getAll().associateBy { it.id }
            val expenses = db.localTransactionDao().getAll()
                .filter { it.type == "expense" }
                .take(limit)
                .map { tx ->
                    val acc = tx.accountId?.let { accountsMap[it] }
                        ?: resolveAccountFallback(tx.channel, tx.note, accountsMap.values)
                    TransactionRecord(
                        id = tx.id,
                        date = tx.date,
                        type = tx.type,
                        category = tx.category,
                        amount = tx.amount,
                        note = tx.note,
                        tags = tx.tags,
                        accountId = tx.accountId ?: acc?.id,
                        accountName = acc?.name ?: "默认账户",
                        accountType = acc?.type ?: "savings",
                        source = tx.source,
                        channel = tx.channel,
                        sourceLabel = if (tx.source == "auto_notification") "自动记账" else "手动记账",
                        channelLabel = tx.channel,
                        toAccountId = tx.toAccountId
                    )
                }
            Result.success(expenses)
        } catch (e: Exception) {
            Log.e(TAG, "getRecentExpenses failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Pure calculation helper for Rebate/Offset: deducts offsetAmount from expenseAmount (clamped at 0.00)
     * and appends the rebate tag cleanly to existingNote.
     */
    fun computeRebateOffset(
        expenseAmount: Double,
        offsetAmount: Double,
        existingNote: String,
        tag: String
    ): Pair<Double, String> {
        val newAmt = kotlin.math.max(0.0, kotlin.math.round((expenseAmount - offsetAmount) * 100.0) / 100.0)
        val oldNote = existingNote.trim()
        val newNote = if (oldNote.isNotEmpty()) "$oldNote $tag" else tag
        return newAmt to newNote
    }

    suspend fun findMatchingNotificationRawText(context: Context, amount: Double): String? = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val logs = db.notificationLogDao().getRecentLogs()
            val formatted = String.format(Locale.US, "%.2f", amount)
            val plain = if (amount % 1.0 == 0.0) amount.toInt().toString() else formatted
            logs.firstOrNull { log ->
                log.rawText.contains(formatted) || (plain != formatted && log.rawText.contains("RM$plain"))
            }?.rawText
        } catch (e: Exception) {
            Log.w(TAG, "findMatchingNotificationRawText failed: ${e.message}")
            null
        }
    }

    /**
     * 将一笔收入（如朋友 AA 转账、TNG 退款/回扣）手动抵扣到指定的历史支出中：
     * 扣减目标支出金额并追加抵扣备注，同时移除该笔虚增收入记录。
     */
    suspend fun offsetExpenseWithIncome(
        context: Context,
        incomeTxId: Long,
        targetExpenseId: Long
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val incomeTx = db.localTransactionDao().getById(incomeTxId)
                ?: return@withContext Result.failure(Exception("未找到该笔收入记录"))
            if (incomeTx.type != "income") {
                return@withContext Result.failure(Exception("仅支持将收入记录用于抵扣支出"))
            }

            val targetExpense = db.localTransactionDao().getById(targetExpenseId)
                ?: return@withContext Result.failure(Exception("未找到目标支出记录"))
            if (targetExpense.type != "expense") {
                return@withContext Result.failure(Exception("目标记录必须是支出类型"))
            }

            val offsetAmt = incomeTx.amount
            val amtStr = "RM ${String.format(Locale.getDefault(), "%.2f", offsetAmt)}"
            val lang = com.siangloh.ledger.util.AppLanguageManager.getLanguage(context)
            val appCtx = com.siangloh.ledger.util.AppLanguageManager.wrapContext(context.applicationContext, lang)
            val tag = appCtx.getString(com.siangloh.ledger.R.string.records_rebate_tag_fmt, amtStr)
            val (newAmt, newNote) = computeRebateOffset(targetExpense.amount, offsetAmt, targetExpense.note, tag)
            val newAmtStr = "RM ${String.format(Locale.getDefault(), "%.2f", newAmt)}"

            val updatedExpense = targetExpense.copy(
                amount = newAmt,
                note = newNote,
                updatedAt = System.currentTimeMillis()
            )
            db.localTransactionDao().update(updatedExpense)
            db.localTransactionDao().deleteById(incomeTxId)

            cloudSyncScope.launch {
                TursoCloudClient.updateTransaction(appCtx, updatedExpense)
                TursoCloudClient.deleteTransaction(appCtx, incomeTxId, permanent = true)
            }
            notifyDataChanged(context)

            val catDisplay = com.siangloh.ledger.ui.compose.CategoryUiHelper.getLocalizedCategoryName(appCtx, targetExpense.category)
            val msg = appCtx.getString(com.siangloh.ledger.R.string.records_rebate_success_fmt, catDisplay, amtStr, newAmtStr)
            Result.success(msg)
        } catch (e: Exception) {
            Log.e(TAG, "offsetExpenseWithIncome failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun restoreTransaction(context: Context, record: TransactionRecord): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val entity = LocalTransaction(
                id = record.id,
                date = record.date,
                time = "",
                type = record.type,
                category = record.category,
                amount = record.amount,
                note = record.note,
                tags = record.tags,
                accountId = record.accountId,
                source = record.source,
                channel = record.channel
            )
            db.localTransactionDao().insert(entity)
            if (record.accountId != null) {
                val delta = if (record.type == "income") record.amount else -record.amount
                db.localAccountDao().updateBalance(record.accountId, delta)
            }
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.restoreTransaction(appCtx, entity)
            }
            notifyDataChanged(context)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "restoreTransaction failed for id=${record.id}: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun updateTransactionCategory(context: Context, id: Long, category: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val cleanCat = com.siangloh.ledger.ui.compose.CategoryUiHelper.cleanCategoryName(category)
            val old = db.localTransactionDao().getById(id)
            db.localTransactionDao().updateCategory(id, cleanCat)
            if (old != null && old.type == "expense") {
                saveMerchantCategoryRule(context, old.note, cleanCat)
            }
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.updateTransactionCategory(appCtx, id, cleanCat)
            }
            notifyDataChanged(context)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "updateTransactionCategory failed for id=$id: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun getAccountsSummary(context: Context): Result<AccountsSummary> = withContext(Dispatchers.IO) {
        try {
            initDefaultsIfNeeded(context)
            val db = AppDatabase.getInstance(context)
            val localAccs = db.localAccountDao().getAll()
            val allTxs = db.localTransactionDao().getAll()
            val currentMonthPrefix = java.text.SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(java.util.Date())
            val thisMonthTxs = allTxs.filter { it.date.startsWith(currentMonthPrefix) }

            val accountRecords = localAccs.map { a ->
                val unreconciled = allTxs.count {
                    (it.accountId == a.id || it.toAccountId == a.id) && !it.tags.contains("#reconciled")
                }
                // 本月收支仅统计真实收入与真实支出，排除内部互转 (type == "transfer")，避免左口袋转右口袋误显示为支出/收入
                val inAmt = thisMonthTxs.filter {
                    it.accountId == a.id && it.type == "income"
                }.sumOf { it.amount }
                val outAmt = thisMonthTxs.filter {
                    it.accountId == a.id && it.type == "expense"
                }.sumOf { it.amount }

                AccountRecord(
                    id = a.id,
                    name = a.name,
                    type = a.type,
                    balance = a.balance,
                    creditLimit = a.creditLimit,
                    currency = a.currency,
                    statementDay = null,
                    dueDay = null,
                    unreconciledCount = unreconciled,
                    monthlyInflow = inAmt,
                    monthlyOutflow = outAmt
                )
            }

            var assets = 0.0
            var liabilities = 0.0

            accountRecords.forEach { a ->
                if (a.type == "credit_card") {
                    if (a.balance < 0) liabilities += -a.balance
                } else {
                    if (a.balance >= 0) assets += a.balance else liabilities += -a.balance
                }
            }

            val summary = AccountsSummary(
                totalAssets = assets,
                totalLiabilities = liabilities,
                netWorth = assets - liabilities,
                accounts = accountRecords,
                defaultAccountId = accountRecords.firstOrNull()?.id
            )
            Result.success(summary)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getCategoriesResult(context: Context): Result<CategoriesResult> = withContext(Dispatchers.IO) {
        try {
            initDefaultsIfNeeded(context)
            val db = AppDatabase.getInstance(context)
            val all = db.localCategoryDao().getAll()

            val expenses = all.filter { it.type == "expense" }.map { CategoryRecord(it.id, it.name, it.type) }
            val incomes = all.filter { it.type == "income" }.map { CategoryRecord(it.id, it.name, it.type) }
            val savings = all.filter { it.type == "savings" }.map { CategoryRecord(it.id, it.name, it.type) }

            Result.success(CategoriesResult(expenses, incomes, savings))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getTransactionsPage(
        context: Context,
        month: String? = null,
        type: String? = null,
        category: String? = null,
        search: String? = null,
        accountId: Int? = null,
        startDate: String? = null,
        endDate: String? = null,
        minAmount: Double? = null,
        maxAmount: Double? = null,
        source: String? = null,
        channel: String? = null,
        page: Int = 1,
        limit: Int = 30
    ): Result<TransactionsPage> = withContext(Dispatchers.IO) {
        try {
            initDefaultsIfNeeded(context)
            val db = AppDatabase.getInstance(context)
            val accountsMap = db.localAccountDao().getAll().associateBy { it.id }

            var list = if (!month.isNullOrBlank()) {
                db.localTransactionDao().getByMonth("$month%")
            } else {
                db.localTransactionDao().getAll()
            }

            if (!type.isNullOrBlank() && type != "all") {
                list = list.filter { it.type == type }
            }

            if (!category.isNullOrBlank() && category != "全部" && category != "all") {
                list = list.filter { it.category == category }
            }

            if (accountId != null) {
                list = list.filter { it.accountId == accountId || it.toAccountId == accountId }
            }

            if (!startDate.isNullOrBlank()) {
                list = list.filter { it.date >= startDate }
            }

            if (!endDate.isNullOrBlank()) {
                list = list.filter { it.date <= endDate }
            }

            if (minAmount != null) {
                list = list.filter { it.amount >= minAmount }
            }

            if (maxAmount != null) {
                list = list.filter { it.amount <= maxAmount }
            }

            if (!source.isNullOrBlank() && source != "all") {
                list = list.filter { it.source == source || it.source.contains(source) }
            }

            if (!channel.isNullOrBlank() && channel != "all") {
                list = list.filter { it.channel == channel }
            }

            if (!search.isNullOrBlank()) {
                val q = search.trim().lowercase(Locale.ROOT)
                list = list.filter {
                    it.note.lowercase(Locale.ROOT).contains(q) ||
                    it.category.lowercase(Locale.ROOT).contains(q) ||
                    it.tags.lowercase(Locale.ROOT).contains(q)
                }
            }

            val totalCount = list.size
            val offset = (page - 1) * limit
            val paged = if (offset < list.size) {
                list.subList(offset, Math.min(offset + limit, list.size))
            } else {
                emptyList()
            }

            val items = paged.map { tx ->
                val acc = tx.accountId?.let { accountsMap[it] }
                    ?: resolveAccountFallback(tx.channel, tx.note, accountsMap.values)
                TransactionRecord(
                    id = tx.id,
                    date = tx.date,
                    type = tx.type,
                    category = tx.category,
                    amount = tx.amount,
                    note = tx.note,
                    tags = tx.tags,
                    accountId = tx.accountId ?: acc?.id,
                    accountName = acc?.name ?: "默认账户",
                    accountType = acc?.type ?: "savings",
                    source = tx.source,
                    channel = tx.channel,
                    sourceLabel = if (tx.source == "auto_notification") "自动记账" else "手动记账",
                    channelLabel = tx.channel,
                    toAccountId = tx.toAccountId
                )
            }

            Result.success(
                TransactionsPage(
                    items = items,
                    totalCount = totalCount,
                    page = page,
                    limit = limit,
                    hasMore = (offset + limit) < totalCount
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun shiftMonthStringHelper(monthStr: String, delta: Int): String {
        return try {
            val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
            val date = sdf.parse(monthStr) ?: return monthStr
            val cal = Calendar.getInstance().apply { time = date }
            cal.add(Calendar.MONTH, delta)
            sdf.format(cal.time)
        } catch (_: Exception) {
            monthStr
        }
    }

    suspend fun getOverviewJson(
        context: Context,
        month: String? = null,
        period: String = "month",
        year: Int? = null
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            initDefaultsIfNeeded(context)
            val currentMonth = month ?: SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())
            val db = AppDatabase.getInstance(context)

            val targetYear = year ?: (currentMonth.substringBefore('-').toIntOrNull() ?: Calendar.getInstance().get(Calendar.YEAR))
            val txList = when (period) {
                "3m" -> {
                    val endMonth = currentMonth
                    val startMonth = shiftMonthStringHelper(endMonth, -2)
                    val startDate = "$startMonth-01"
                    val cal = Calendar.getInstance().apply {
                        val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
                        time = sdf.parse(endMonth) ?: Date()
                    }
                    val lastDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                    val endDate = String.format(Locale.getDefault(), "%s-%02d", endMonth, lastDay)
                    db.localTransactionDao().getByDateRange(startDate, endDate)
                }
                "year" -> {
                    db.localTransactionDao().getByYear("$targetYear%")
                }
                else -> {
                    db.localTransactionDao().getByMonth("$currentMonth%")
                }
            }
            val accounts = db.localAccountDao().getAll()

            var totalExp = 0.0
            var totalInc = 0.0
            var totalSavings = 0.0
            var totalTransfer = 0.0
            val catExpMap = mutableMapOf<String, Double>()
            val trendExpMap = mutableMapOf<String, Double>()

            if (period == "year") {
                for (m in 1..12) {
                    val mKey = String.format(Locale.getDefault(), "%04d-%02d", targetYear, m)
                    trendExpMap[mKey] = 0.0
                }
            }

            txList.forEach { tx ->
                if (tx.type == "expense") {
                    totalExp += tx.amount
                    if (isFromSavings(tx.tags)) {
                        totalSavings -= tx.amount
                    }
                    catExpMap[tx.category] = (catExpMap[tx.category] ?: 0.0) + tx.amount
                    val trendKey = if (period == "year") {
                        if (tx.date.length >= 7) tx.date.substring(0, 7) else tx.date
                    } else {
                        tx.date
                    }
                    trendExpMap[trendKey] = (trendExpMap[trendKey] ?: 0.0) + tx.amount
                } else if (tx.type == "income") {
                    totalInc += tx.amount
                } else if (tx.type == "savings") {
                    totalSavings += tx.amount
                } else if (tx.type == "transfer") {
                    totalTransfer += tx.amount
                }
            }

            // Web 端对齐：实际结余扣除支出与储蓄资金池存入 (balance = total_income - total_expense - total_savings)
            val net = totalInc - totalExp - totalSavings

            val topCatsArray = JSONArray()
            catExpMap.entries.sortedByDescending { it.value }.take(8).forEach { (cat, amt) ->
                val cleanCat = com.siangloh.ledger.ui.compose.CategoryUiHelper.cleanCategoryName(cat)
                val pct = if (totalExp > 0) (amt / totalExp * 100).toInt() else 0
                topCatsArray.put(JSONObject().apply {
                    put("category", cleanCat)
                    put("amount", amt)
                    put("percentage", pct)
                })
            }

            val allExpenseCats = db.localCategoryDao().getAll()
                .filter { it.type == "expense" }
                .map { com.siangloh.ledger.ui.compose.CategoryUiHelper.cleanCategoryName(it.name) }
                .filter { it.isNotBlank() }
            val catNamesArray = JSONArray()
            if (allExpenseCats.isNotEmpty()) {
                allExpenseCats.distinct().forEach { catNamesArray.put(it) }
            } else {
                listOf("餐饮", "交通", "杂货", "账单", "购物", "娱乐", "医疗", "其他").forEach { catNamesArray.put(it) }
            }

            val sparklineArray = JSONArray()
            trendExpMap.entries.sortedBy { it.key }.forEach { (date, amt) ->
                sparklineArray.put(JSONObject().apply {
                    put("date", date)
                    put("amount", amt)
                })
            }

            val recentArray = JSONArray()
            txList.take(20).forEach { tx ->
                val cleanCat = com.siangloh.ledger.ui.compose.CategoryUiHelper.cleanCategoryName(tx.category)
                recentArray.put(JSONObject().apply {
                    put("id", tx.id)
                    put("date", tx.date)
                    put("type", tx.type)
                    put("category", cleanCat)
                    put("amount", tx.amount)
                    put("note", tx.note)
                    put("channel", tx.channel ?: "")
                    put("source", tx.source)
                    put("badge_text", if (tx.source == "auto_notification") "自动记账" else "手动记账")
                    put("badge_color", if (tx.source == "auto_notification") "#0d9488" else "#64748b")
                })
            }

            var totalNetWorth = 0.0
            accounts.forEach {
                totalNetWorth += if (it.type == "credit_card") it.balance else it.balance
            }

            val listeningStatus = JSONObject().apply {
                put("last_active_time", "刚刚")
            }

            val json = JSONObject().apply {
                put("ok", true)
                put("period", period)
                put("month", currentMonth)
                put("currency", "RM")
                put("income", totalInc)
                put("expense", totalExp)
                put("total_spending", totalExp)
                put("expense_amount", totalExp)
                put("savings", totalSavings)
                put("total_savings", totalSavings)
                put("savings_amount", totalSavings)
                put("transfer_amount", totalTransfer)
                put("uncategorized_count", 0)
                put("uncategorized_amount", 0.0)
                put("net", net)
                put("balance", net)
                put("net_worth", totalNetWorth)
                put("categories", catNamesArray)
                put("category_breakdown", topCatsArray)
                put("top_categories", topCatsArray)
                put("sparkline", sparklineArray)
                put("recent_transactions", recentArray)
                put("listening_status", listeningStatus)
                put("transaction_count", txList.size)
            }

            Result.success(json)
        } catch (e: Exception) {
            Log.e(TAG, "getOverviewJson error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun addOrUpdateAccount(
        context: Context,
        id: Int? = null,
        name: String,
        type: String,
        balance: Double? = null,
        creditLimit: Double = 0.0,
        currency: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val savedAcc: LocalAccount?
            if (id != null && id > 0) {
                val acc = db.localAccountDao().getById(id)
                if (acc != null) {
                    val updated = acc.copy(
                        name = name,
                        type = type,
                        balance = balance ?: acc.balance,
                        creditLimit = creditLimit,
                        currency = currency ?: acc.currency
                    )
                    db.localAccountDao().update(updated)
                    savedAcc = updated
                } else {
                    savedAcc = null
                }
            } else {
                val newAcc = LocalAccount(
                    name = name,
                    type = type,
                    balance = balance ?: 0.0,
                    creditLimit = creditLimit,
                    currency = currency ?: "MYR"
                )
                val newId = db.localAccountDao().insert(newAcc).toInt()
                savedAcc = newAcc.copy(id = newId)
            }
            if (savedAcc != null) {
                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    TursoCloudClient.upsertAccount(appCtx, savedAcc)
                }
            }
            NativeLedgerApi.invalidateCache()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getAccountReconciliation(context: Context, accountId: Int): Result<AccountReconciliationData> = withContext(Dispatchers.IO) {
        try {
            initDefaultsIfNeeded(context)
            val db = AppDatabase.getInstance(context)
            val acc = db.localAccountDao().getById(accountId) ?: return@withContext Result.failure(Exception("账户未找到"))
            val txs = db.localTransactionDao().getByAccountId(accountId)

            val txItems = txs.map { tx ->
                ReconcileTxItem(
                    id = tx.id.toInt(),
                    date = tx.date,
                    type = tx.type,
                    category = tx.category,
                    amount = tx.amount,
                    note = tx.note,
                    isReconciled = tx.tags.contains("#reconciled")
                )
            }

            val unreconciledCount = txItems.count { !it.isReconciled }

            val data = AccountReconciliationData(
                accountId = acc.id,
                accountName = acc.name,
                accountType = acc.type,
                currency = acc.currency,
                systemBalance = acc.balance,
                unreconciledCount = unreconciledCount,
                transactions = txItems,
                history = emptyList()
            )
            Result.success(data)
        } catch (e: Exception) {
            Log.e(TAG, "getAccountReconciliation error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun reconcileAccount(
        context: Context,
        accountId: Int,
        statementBalance: Double,
        autoAdjust: Boolean,
        note: String
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val acc = db.localAccountDao().getById(accountId) ?: return@withContext Result.failure(Exception("账户未找到"))

            val diff = statementBalance - acc.balance
            if (autoAdjust && kotlin.math.abs(diff) >= 0.005) {
                val now = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                val timeNow = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                val adjType = if (diff > 0) "income" else "expense"
                val adjAmount = kotlin.math.abs(diff)
                val adjCategory = "平账调整"
                val adjNote = if (note.isNotBlank()) "对账平账: $note" else "对账差额平账"

                val adjTx = LocalTransaction(
                    date = now,
                    time = timeNow,
                    type = adjType,
                    category = adjCategory,
                    amount = adjAmount,
                    note = adjNote,
                    tags = "#reconciled #calibration",
                    accountId = accountId,
                    source = "reconciliation"
                )
                val newTxId = db.localTransactionDao().insert(adjTx)
                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    TursoCloudClient.insertTransaction(appCtx, adjTx.copy(id = newTxId))
                }
            }

            // Mark all existing transactions for this account as reconciled
            val txs = db.localTransactionDao().getByAccountId(accountId)
            for (t in txs) {
                if (!t.tags.contains("#reconciled")) {
                    val updatedTags = if (t.tags.isBlank()) "#reconciled" else "${t.tags.trim()} #reconciled"
                    db.localTransactionDao().update(t.copy(tags = updatedTags, updatedAt = System.currentTimeMillis()))
                }
            }

            // Update account balance to statement balance
            val updatedAcc = acc.copy(balance = statementBalance)
            db.localAccountDao().update(updatedAcc)
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.upsertAccount(appCtx, updatedAcc)
            }
            NativeLedgerApi.invalidateCache()

            val json = JSONObject().apply {
                put("ok", true)
                put("final_balance", statementBalance)
                put("message", "对账成功")
            }
            Result.success(json)
        } catch (e: Exception) {
            Log.e(TAG, "reconcileAccount error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun toggleTransactionReconciled(
        context: Context,
        txId: Int,
        isReconciled: Boolean
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val tx = db.localTransactionDao().getById(txId.toLong())
            if (tx != null) {
                val newTags = if (isReconciled) {
                    if (!tx.tags.contains("#reconciled")) "${tx.tags.trim()} #reconciled".trim() else tx.tags
                } else {
                    tx.tags.replace("#reconciled", "").trim()
                }
                db.localTransactionDao().update(tx.copy(tags = newTags, updatedAt = System.currentTimeMillis()))
            }
            Result.success(JSONObject().put("ok", true))
        } catch (e: Exception) {
            Log.e(TAG, "toggleTransactionReconciled error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun getToolsSummary(context: Context): Result<ToolsSummary> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val subsJson = sp.getString("subscriptions_json", null)
            val instJson = sp.getString("installments_json", null)

            val db = AppDatabase.getInstance(context)
            val accountsMap = try {
                db.localAccountDao().getAll().associate { it.id to it.name }
            } catch (_: Exception) {
                emptyMap()
            }

            val subscriptions = mutableListOf<SubscriptionRecord>()
            if (!subsJson.isNullOrBlank()) {
                val arr = JSONArray(subsJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val accId = if (obj.has("account_id") && !obj.isNull("account_id")) obj.optInt("account_id") else null
                    val accName = if (obj.has("account_name") && !obj.isNull("account_name")) obj.optString("account_name").takeIf { it != "null" && it.isNotBlank() } else null
                    subscriptions.add(
                        SubscriptionRecord(
                            id = obj.optInt("id", i + 1),
                            name = obj.optString("name", "周期订阅"),
                            category = obj.optString("category", "账单"),
                            cost = obj.optDouble("cost", 0.0),
                            currency = obj.optString("currency", "MYR"),
                            nextBillingDate = obj.optString("next_billing_date", "每月1号"),
                            autoRenew = obj.optBoolean("auto_renew", true),
                            accountId = accId,
                            accountName = accName ?: (accId?.let { accountsMap[it] })
                        )
                    )
                }
            } else {
                val defaults = listOf(
                    SubscriptionRecord(1, "Netflix 会员", "娱乐", 44.90, "MYR", "每月15号", true),
                    SubscriptionRecord(2, "Spotify 音乐", "娱乐", 15.90, "MYR", "每月20号", true),
                    SubscriptionRecord(3, "iCloud 存储", "日常", 11.90, "MYR", "每月1号", true),
                    SubscriptionRecord(4, "家庭宽带 Unifi", "账单", 139.00, "MYR", "每月10号", true),
                    SubscriptionRecord(5, "TNB 电费账单", "账单", 120.00, "MYR", "每月25号", true)
                )
                subscriptions.addAll(defaults)
                val arr = JSONArray()
                defaults.forEach { sub ->
                    arr.put(JSONObject().apply {
                        put("id", sub.id)
                        put("name", sub.name)
                        put("category", sub.category)
                        put("cost", sub.cost)
                        put("currency", sub.currency)
                        put("next_billing_date", sub.nextBillingDate)
                        put("auto_renew", sub.autoRenew)
                    })
                }
                sp.edit().putString("subscriptions_json", arr.toString()).apply()
            }

            val installments = mutableListOf<InstallmentRecord>()
            if (!instJson.isNullOrBlank()) {
                val arr = JSONArray(instJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    installments.add(
                        InstallmentRecord(
                            id = obj.optInt("id", i + 1),
                            title = obj.optString("title", "分期付款"),
                            totalAmount = obj.optDouble("total_amount", 0.0),
                            tenureMonths = obj.optInt("tenure_months", 12),
                            paidPeriods = obj.optInt("paid_periods", 0),
                            monthlyAmount = obj.optDouble("monthly_amount", 0.0),
                            remainingAmount = obj.optDouble("remaining_amount", 0.0)
                        )
                    )
                }
            } else {
                val defaults = listOf(
                    InstallmentRecord(1, "0% 免息电子产品分期", 3600.0, 12, 4, 300.0, 2400.0)
                )
                installments.addAll(defaults)
                val arr = JSONArray()
                defaults.forEach { inst ->
                    arr.put(JSONObject().apply {
                        put("id", inst.id)
                        put("title", inst.title)
                        put("total_amount", inst.totalAmount)
                        put("tenure_months", inst.tenureMonths)
                        put("paid_periods", inst.paidPeriods)
                        put("monthly_amount", inst.monthlyAmount)
                        put("remaining_amount", inst.remainingAmount)
                    })
                }
                sp.edit().putString("installments_json", arr.toString()).apply()
            }

            val incomesJson = sp.getString("fixed_incomes_json", null)
            val fixedIncomes = mutableListOf<FixedIncomeRecord>()
            if (!incomesJson.isNullOrBlank()) {
                val arr = JSONArray(incomesJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val accId = if (obj.has("account_id") && !obj.isNull("account_id")) obj.optInt("account_id") else null
                    val accName = if (obj.has("account_name") && !obj.isNull("account_name")) obj.optString("account_name").takeIf { it != "null" && it.isNotBlank() } else null
                    fixedIncomes.add(
                        FixedIncomeRecord(
                            id = obj.optInt("id", i + 1),
                            name = obj.optString("name", "固定收入"),
                            category = obj.optString("category", "工资"),
                            amount = obj.optDouble("amount", 0.0),
                            currency = obj.optString("currency", "MYR"),
                            arrivalDay = obj.optString("arrival_day", "每月25号"),
                            isActive = obj.optBoolean("is_active", true),
                            accountId = accId,
                            accountName = accName ?: (accId?.let { accountsMap[it] })
                        )
                    )
                }
            } else {
                val defaults = listOf(
                    FixedIncomeRecord(1, "全职月薪", "工资", 5000.0, "MYR", "每月25号", true)
                )
                fixedIncomes.addAll(defaults)
                val arr = JSONArray()
                defaults.forEach { inc ->
                    arr.put(JSONObject().apply {
                        put("id", inc.id)
                        put("name", inc.name)
                        put("category", inc.category)
                        put("amount", inc.amount)
                        put("currency", inc.currency)
                        put("arrival_day", inc.arrivalDay)
                        put("is_active", inc.isActive)
                    })
                }
                sp.edit().putString("fixed_incomes_json", arr.toString()).apply()
            }

            val savingsJson = sp.getString("fixed_savings_json", null)
            val fixedSavings = mutableListOf<FixedSavingsRecord>()
            if (!savingsJson.isNullOrBlank()) {
                val arr = JSONArray(savingsJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val accId = if (obj.has("account_id") && !obj.isNull("account_id")) obj.optInt("account_id") else null
                    val accName = if (obj.has("account_name") && !obj.isNull("account_name")) obj.optString("account_name").takeIf { it != "null" && it.isNotBlank() } else null
                    fixedSavings.add(
                        FixedSavingsRecord(
                            id = obj.optInt("id", i + 1),
                            name = obj.optString("name", "固定储蓄"),
                            category = obj.optString("category", "定期存款"),
                            amount = obj.optDouble("amount", 0.0),
                            currency = obj.optString("currency", "MYR"),
                            arrivalDay = obj.optString("arrival_day", "每月1号"),
                            isActive = obj.optBoolean("is_active", true),
                            accountId = accId,
                            accountName = accName ?: (accId?.let { accountsMap[it] })
                        )
                    )
                }
            }

            val enrichedFixedSavings = computeFixedSavingsBalances(context, fixedSavings)

            val totalMonthly = subscriptions.sumOf { it.cost }
            val totalRemaining = installments.sumOf { it.remainingAmount }
            val totalMonthlyIncome = fixedIncomes.filter { it.isActive }.sumOf { it.amount }
            val totalMonthlySavings = enrichedFixedSavings.filter { it.isActive }.sumOf { it.amount }

            Result.success(
                ToolsSummary(
                    subscriptions = subscriptions,
                    totalMonthlySub = totalMonthly,
                    installments = installments,
                    totalRemainingInst = totalRemaining,
                    fixedIncomes = fixedIncomes,
                    totalMonthlyIncome = totalMonthlyIncome,
                    fixedSavings = enrichedFixedSavings,
                    totalMonthlySavings = totalMonthlySavings
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "getToolsSummary error: ${e.message}", e)
            Result.failure(e)
        }
    }

    private data class FixedSavingsCandidate(
        val record: FixedSavingsRecord,
        val trimmedName: String,
        val trimmedCategory: String,
        val noteSuffix: String
    )

    private data class FixedSavingsTxView(
        val type: String,
        val category: String,
        val amount: Double,
        val note: String,
        val tags: String
    )

    private fun extractFixedSavingsNoteSuffix(name: String, category: String): String {
        val trimmedName = name.trim()
        val trimmedCat = category.trim()
        if (trimmedCat.isNotEmpty()) {
            val prefix = "$trimmedCat - "
            if (trimmedName.startsWith(prefix, ignoreCase = true)) {
                return trimmedName.substring(prefix.length).trim()
            }
        }
        val sepIdx = trimmedName.indexOf(" - ")
        if (sepIdx >= 0) {
            return trimmedName.substring(sepIdx + 3).trim()
        }
        return ""
    }

    suspend fun computeFixedSavingsBalances(
        context: Context,
        records: List<FixedSavingsRecord>
    ): List<FixedSavingsRecord> = withContext(Dispatchers.IO) {
        if (records.isEmpty()) return@withContext records
        val db = AppDatabase.getInstance(context)
        val localTxs = try {
            db.localTransactionDao().getAll()
        } catch (e: Exception) {
            Log.w(TAG, "computeFixedSavingsBalances failed to read local transactions: ${e.message}", e)
            return@withContext records
        }
        val pendingTxs = try {
            db.pendingTransactionDao().getAllLocalTransactions()
        } catch (e: Exception) {
            Log.w(TAG, "computeFixedSavingsBalances failed to read pending transactions: ${e.message}", e)
            emptyList()
        }

        val allTxViews = ArrayList<FixedSavingsTxView>(localTxs.size + pendingTxs.size)
        for (tx in localTxs) {
            allTxViews.add(FixedSavingsTxView(tx.type, tx.category, tx.amount, tx.note, tx.tags))
        }
        for (ptx in pendingTxs) {
            allTxViews.add(FixedSavingsTxView(ptx.type, ptx.category, ptx.amount, ptx.note, ptx.tags))
        }

        val allCandidates = records
            .filter { it.name.trim().isNotEmpty() }
            .map { rec ->
                FixedSavingsCandidate(
                    record = rec,
                    trimmedName = rec.name.trim(),
                    trimmedCategory = rec.category.trim(),
                    noteSuffix = extractFixedSavingsNoteSuffix(rec.name, rec.category)
                )
            }
            .sortedWith(
                compareByDescending<FixedSavingsCandidate> { it.record.isActive }
                    .thenByDescending { it.trimmedName.length }
            )
        val activeCandidates = allCandidates.filter { it.record.isActive }

        val depositedById = HashMap<Int, Double>()
        val deductedById = HashMap<Int, Double>()

        fun matchByExplicitTag(taggedName: String): FixedSavingsRecord? {
            return activeCandidates.firstOrNull {
                it.trimmedName.equals(taggedName, ignoreCase = true) ||
                    (it.noteSuffix.isNotEmpty() && it.noteSuffix.equals(taggedName, ignoreCase = true))
            }?.record ?: allCandidates.firstOrNull {
                it.trimmedName.equals(taggedName, ignoreCase = true) ||
                    (it.noteSuffix.isNotEmpty() && it.noteSuffix.equals(taggedName, ignoreCase = true))
            }?.record
        }

        for (tx in allTxViews) {
            if (tx.amount <= 0.0) continue
            val txNoteTrimmed = tx.note.trim()
            val txCategoryTrimmed = tx.category.trim()
            when (tx.type) {
                "savings" -> {
                    val taggedName = extractFixedSavingsName(tx.tags)
                    val matched = (if (taggedName != null) matchByExplicitTag(taggedName) else null)
                        ?: run {
                            if (tx.tags.contains("#fixed_savings", ignoreCase = true)) {
                                activeCandidates.firstOrNull { cand ->
                                    tx.note.contains(cand.trimmedName, ignoreCase = true) ||
                                        (cand.noteSuffix.isNotEmpty() && tx.note.contains(cand.noteSuffix, ignoreCase = true)) ||
                                        (cand.trimmedCategory.isNotEmpty() &&
                                            txCategoryTrimmed.equals(cand.trimmedCategory, ignoreCase = true) &&
                                            (cand.noteSuffix.isEmpty() || tx.note.contains(cand.noteSuffix, ignoreCase = true)))
                                }?.record
                            } else {
                                null
                            }
                        }
                        ?: activeCandidates.firstOrNull { cand ->
                            val nameMatch = cand.trimmedName.lowercase(Locale.ROOT) !in GENERIC_FIXED_SAVINGS_NAMES &&
                                tx.note.contains(cand.trimmedName, ignoreCase = true)
                            val suffixMatch = cand.noteSuffix.isNotEmpty() &&
                                cand.noteSuffix.lowercase(Locale.ROOT) !in GENERIC_FIXED_SAVINGS_NAMES &&
                                tx.note.contains(cand.noteSuffix, ignoreCase = true)
                            nameMatch || suffixMatch
                        }?.record
                        ?: activeCandidates.firstOrNull { cand ->
                            cand.trimmedCategory.isNotEmpty() &&
                                txCategoryTrimmed.equals(cand.trimmedCategory, ignoreCase = true) &&
                                if (cand.noteSuffix.isNotEmpty()) {
                                    tx.note.contains(cand.noteSuffix, ignoreCase = true)
                                } else {
                                    tx.note.contains(cand.trimmedName, ignoreCase = true) ||
                                        (cand.trimmedName.equals(cand.trimmedCategory, ignoreCase = true) &&
                                            cand.trimmedCategory.lowercase(Locale.ROOT) !in GENERIC_FIXED_SAVINGS_NAMES &&
                                            (txNoteTrimmed.isEmpty() || txNoteTrimmed.equals(cand.trimmedCategory, ignoreCase = true)))
                                }
                        }?.record
                    if (matched != null) {
                        depositedById[matched.id] = (depositedById[matched.id] ?: 0.0) + tx.amount
                    }
                }
                "expense" -> {
                    if (isFromSavings(tx.tags)) {
                        val fsName = extractFixedSavingsName(tx.tags)
                        if (fsName != null) {
                            val matched = matchByExplicitTag(fsName)
                            if (matched != null) {
                                deductedById[matched.id] = (deductedById[matched.id] ?: 0.0) + tx.amount
                            }
                        }
                    }
                }
            }
        }

        records.map { rec ->
            val deposited = depositedById[rec.id] ?: 0.0
            val deducted = deductedById[rec.id] ?: 0.0
            rec.copy(
                depositedAmount = deposited,
                deductedAmount = deducted,
                availableBalance = deposited - deducted
            )
        }
    }

    suspend fun getFixedSavingsWithBalances(context: Context): List<FixedSavingsRecord> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val savingsJson = sp.getString("fixed_savings_json", null)
            if (savingsJson.isNullOrBlank()) return@withContext emptyList()
            val arr = JSONArray(savingsJson)
            val list = mutableListOf<FixedSavingsRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val isActive = obj.optBoolean("is_active", true)
                if (!isActive) continue
                val accId = if (obj.has("account_id") && !obj.isNull("account_id")) obj.optInt("account_id") else null
                val accName = if (obj.has("account_name") && !obj.isNull("account_name")) {
                    obj.optString("account_name").takeIf { it != "null" && it.isNotBlank() }
                } else {
                    null
                }
                list.add(
                    FixedSavingsRecord(
                        id = obj.optInt("id", i + 1),
                        name = obj.optString("name", "固定储蓄"),
                        category = obj.optString("category", "定期存款"),
                        amount = obj.optDouble("amount", 0.0),
                        currency = obj.optString("currency", "MYR"),
                        arrivalDay = obj.optString("arrival_day", "每月1号"),
                        isActive = true,
                        accountId = accId,
                        accountName = accName
                    )
                )
            }
            computeFixedSavingsBalances(context, list)
        } catch (e: Exception) {
            Log.w(TAG, "getFixedSavingsWithBalances error: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun getSubscriptionMatches(context: Context): Result<List<TransactionMatchRecord>> = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val txs = db.localTransactionDao().getAll().take(50)
            val tools = getToolsSummary(context).getOrNull()
            val subs = tools?.subscriptions ?: emptyList()

            val matches = mutableListOf<TransactionMatchRecord>()
            for (sub in subs) {
                val matchedTx = txs.firstOrNull {
                    it.type == "expense" &&
                    (kotlin.math.abs(it.amount - sub.cost) < 1.0 || it.note.contains(sub.name, ignoreCase = true))
                }
                matches.add(
                    TransactionMatchRecord(
                        txId = matchedTx?.id ?: 0L,
                        txDate = matchedTx?.date ?: "",
                        txAmount = matchedTx?.amount ?: sub.cost,
                        txCategory = matchedTx?.category ?: sub.category,
                        txNote = matchedTx?.note ?: sub.name,
                        matchedSubId = sub.id,
                        matchedSubName = sub.name,
                        matchedSubCost = sub.cost,
                        matchedSubNextBilling = sub.nextBillingDate
                    )
                )
            }
            Result.success(matches)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun applySubscriptionMatch(context: Context, subId: Int, txId: Long?): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            if (txId != null) {
                val db = AppDatabase.getInstance(context)
                val tx = db.localTransactionDao().getById(txId)
                if (tx != null && !tx.tags.contains("#subscription")) {
                    val newTags = if (tx.tags.isBlank()) "#subscription" else "${tx.tags.trim()} #subscription"
                    db.localTransactionDao().update(tx.copy(tags = newTags, updatedAt = System.currentTimeMillis()))
                }
            }
            Result.success(true)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveSubscription(
        context: Context,
        id: Int?,
        name: String,
        category: String,
        cost: Double,
        currency: String = "MYR",
        nextBillingDate: String = "每月1号",
        autoRenew: Boolean = true,
        accountId: Int? = null,
        accountName: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val subJson = sp.getString("subscriptions_json", null)
            val arr = if (!subJson.isNullOrBlank()) JSONArray(subJson) else JSONArray()
            val list = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                list.add(arr.getJSONObject(i))
            }

            if (id != null && id > 0) {
                val idx = list.indexOfFirst { it.optInt("id") == id }
                val updated = JSONObject().apply {
                    put("id", id)
                    put("name", name)
                    put("category", category)
                    put("cost", cost)
                    put("currency", currency)
                    put("next_billing_date", nextBillingDate)
                    put("auto_renew", autoRenew)
                    if (accountId != null) put("account_id", accountId) else remove("account_id")
                    if (accountName != null) put("account_name", accountName) else remove("account_name")
                }
                if (idx >= 0) {
                    list[idx] = updated
                } else {
                    list.add(updated)
                }
            } else {
                val maxId = list.maxOfOrNull { it.optInt("id", 0) } ?: 0
                val newItem = JSONObject().apply {
                    put("id", maxId + 1)
                    put("name", name)
                    put("category", category)
                    put("cost", cost)
                    put("currency", currency)
                    put("next_billing_date", nextBillingDate)
                    put("auto_renew", autoRenew)
                    if (accountId != null) put("account_id", accountId)
                    if (accountName != null) put("account_name", accountName)
                }
                list.add(newItem)
            }

            val newArr = JSONArray()
            list.forEach { newArr.put(it) }
            sp.edit().putString("subscriptions_json", newArr.toString()).apply()
            val dayNum = Regex("""\d+""").find(nextBillingDate)?.value?.toIntOrNull()?.coerceIn(1, 31) ?: 1
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.saveRecurringRule(appCtx, id, "expense", category, amount = cost, dayOfMonth = dayNum, note = name, isActive = autoRenew, accountId = accountId)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "saveSubscription error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun deleteSubscription(context: Context, id: Int): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val subJson = sp.getString("subscriptions_json", null)
            val arr = if (!subJson.isNullOrBlank()) JSONArray(subJson) else JSONArray()
            val newArr = JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (obj.optInt("id") != id) {
                    newArr.put(obj)
                }
            }
            sp.edit().putString("subscriptions_json", newArr.toString()).apply()
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.deleteRecurringRule(appCtx, id)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "deleteSubscription error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun saveFixedIncome(
        context: Context,
        id: Int?,
        name: String,
        category: String,
        amount: Double,
        currency: String = "MYR",
        arrivalDay: String = "每月25号",
        isActive: Boolean = true,
        accountId: Int? = null,
        accountName: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val json = sp.getString("fixed_incomes_json", null)
            val arr = if (!json.isNullOrBlank()) JSONArray(json) else JSONArray()
            val list = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                list.add(arr.getJSONObject(i))
            }

            if (id != null && id > 0) {
                val idx = list.indexOfFirst { it.optInt("id") == id }
                val updated = JSONObject().apply {
                    put("id", id)
                    put("name", name)
                    put("category", category)
                    put("amount", amount)
                    put("currency", currency)
                    put("arrival_day", arrivalDay)
                    put("is_active", isActive)
                    if (accountId != null) put("account_id", accountId) else remove("account_id")
                    if (accountName != null) put("account_name", accountName) else remove("account_name")
                }
                if (idx >= 0) {
                    list[idx] = updated
                } else {
                    list.add(updated)
                }
            } else {
                val maxId = list.maxOfOrNull { it.optInt("id", 0) } ?: 0
                val newItem = JSONObject().apply {
                    put("id", maxId + 1)
                    put("name", name)
                    put("category", category)
                    put("amount", amount)
                    put("currency", currency)
                    put("arrival_day", arrivalDay)
                    put("is_active", isActive)
                    if (accountId != null) put("account_id", accountId)
                    if (accountName != null) put("account_name", accountName)
                }
                list.add(newItem)
            }

            val newArr = JSONArray()
            list.forEach { newArr.put(it) }
            sp.edit().putString("fixed_incomes_json", newArr.toString()).apply()
            val dayNum = Regex("""\d+""").find(arrivalDay)?.value?.toIntOrNull()?.coerceIn(1, 31) ?: 25
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.saveRecurringRule(appCtx, id, "income", category, amount = amount, dayOfMonth = dayNum, note = name, isActive = isActive, accountId = accountId)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "saveFixedIncome error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun syncToolsFromOnline(context: Context): Result<ToolsSummary> = withContext(Dispatchers.IO) {
        try {
            val serverUrl = NetworkHelper.getServerUrl(context)
            if (serverUrl.isBlank()) {
                TursoCloudClient.syncAllFromTurso(context)
                return@withContext getToolsSummary(context)
            }
            val apiKey = NetworkHelper.getApiKey(context)
            val url = java.net.URL(serverUrl.trimEnd('/') + "/api/native/tools-summary")
            val conn = url.openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            if (apiKey.isNotBlank()) conn.setRequestProperty("X-API-KEY", apiKey)
            val code = conn.responseCode
            if (code !in 200..299) {
                TursoCloudClient.syncAllFromTurso(context)
                return@withContext getToolsSummary(context)
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            if (!json.optBoolean("ok", false)) {
                TursoCloudClient.syncAllFromTurso(context)
                return@withContext getToolsSummary(context)
            }

            val db = AppDatabase.getInstance(context)
            val localAccs = db.localAccountDao().getAll()

            val onlineSubs = json.optJSONArray("subscriptions") ?: JSONArray()
            val onlineIncomes = json.optJSONArray("fixed_incomes") ?: JSONArray()
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)

            val subsArr = JSONArray()
            for (i in 0 until onlineSubs.length()) {
                val obj = onlineSubs.getJSONObject(i)
                val accName = obj.optString("account_name", "")
                val matchedAcc = if (accName.isNotBlank()) {
                    localAccs.firstOrNull { it.name.equals(accName, ignoreCase = true) || it.name.contains(accName, ignoreCase = true) || accName.contains(it.name, ignoreCase = true) }
                } else null

                val subItem = JSONObject().apply {
                    put("id", obj.optInt("id", i + 1))
                    put("name", obj.optString("name"))
                    put("category", obj.optString("category"))
                    put("cost", obj.optDouble("cost", 0.0))
                    put("currency", obj.optString("currency", "MYR"))
                    put("next_billing_date", obj.optString("next_billing_date", "每月1号"))
                    put("auto_renew", obj.optBoolean("auto_renew", true))
                    if (matchedAcc != null) {
                        put("account_id", matchedAcc.id)
                        put("account_name", matchedAcc.name)
                    } else if (obj.has("account_id") && !obj.isNull("account_id")) {
                        put("account_id", obj.optInt("account_id"))
                        put("account_name", obj.optString("account_name"))
                    }
                }
                subsArr.put(subItem)
            }
            sp.edit().putString("subscriptions_json", subsArr.toString()).apply()

            val incsArr = JSONArray()
            for (i in 0 until onlineIncomes.length()) {
                val obj = onlineIncomes.getJSONObject(i)
                val accName = obj.optString("account_name", "")
                val matchedAcc = if (accName.isNotBlank()) {
                    localAccs.firstOrNull { it.name.equals(accName, ignoreCase = true) || it.name.contains(accName, ignoreCase = true) || accName.contains(it.name, ignoreCase = true) }
                } else null

                val incItem = JSONObject().apply {
                    put("id", obj.optInt("id", i + 1))
                    put("name", obj.optString("name"))
                    put("category", obj.optString("category"))
                    put("amount", obj.optDouble("amount", 0.0))
                    put("currency", obj.optString("currency", "MYR"))
                    put("arrival_day", obj.optString("arrival_day", "每月1号"))
                    put("is_active", obj.optBoolean("is_active", true))
                    if (matchedAcc != null) {
                        put("account_id", matchedAcc.id)
                        put("account_name", matchedAcc.name)
                    } else if (obj.has("account_id") && !obj.isNull("account_id")) {
                        put("account_id", obj.optInt("account_id"))
                        put("account_name", obj.optString("account_name"))
                    }
                }
                incsArr.put(incItem)
            }
            sp.edit().putString("fixed_incomes_json", incsArr.toString()).apply()

            val onlineSavings = json.optJSONArray("fixed_savings") ?: JSONArray()
            val savsArr = JSONArray()
            for (i in 0 until onlineSavings.length()) {
                val obj = onlineSavings.getJSONObject(i)
                val accName = obj.optString("account_name", "")
                val matchedAcc = if (accName.isNotBlank()) {
                    localAccs.firstOrNull { it.name.equals(accName, ignoreCase = true) || it.name.contains(accName, ignoreCase = true) || accName.contains(it.name, ignoreCase = true) }
                } else null

                val savItem = JSONObject().apply {
                    put("id", obj.optInt("id", i + 1))
                    put("name", obj.optString("name"))
                    put("category", obj.optString("category"))
                    put("amount", obj.optDouble("amount", 0.0))
                    put("currency", obj.optString("currency", "MYR"))
                    put("arrival_day", obj.optString("arrival_day", "每月1号"))
                    put("is_active", obj.optBoolean("is_active", true))
                    if (matchedAcc != null) {
                        put("account_id", matchedAcc.id)
                        put("account_name", matchedAcc.name)
                    } else if (obj.has("account_id") && !obj.isNull("account_id")) {
                        put("account_id", obj.optInt("account_id"))
                        put("account_name", obj.optString("account_name"))
                    }
                }
                savsArr.put(savItem)
            }
            sp.edit().putString("fixed_savings_json", savsArr.toString()).apply()

            getToolsSummary(context)
        } catch (e: Exception) {
            Log.e(TAG, "syncToolsFromOnline error, falling back to Turso: ${e.message}", e)
            TursoCloudClient.syncAllFromTurso(context)
            getToolsSummary(context)
        }
    }

    suspend fun deleteFixedIncome(context: Context, id: Int): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val json = sp.getString("fixed_incomes_json", null)
            val arr = if (!json.isNullOrBlank()) JSONArray(json) else JSONArray()
            val newArr = JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (obj.optInt("id") != id) {
                    newArr.put(obj)
                }
            }
            sp.edit().putString("fixed_incomes_json", newArr.toString()).apply()
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.deleteRecurringRule(appCtx, id)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "deleteFixedIncome error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun saveFixedSavings(
        context: Context,
        id: Int?,
        name: String,
        category: String,
        amount: Double,
        currency: String = "MYR",
        arrivalDay: String = "每月1号",
        isActive: Boolean = true,
        accountId: Int? = null,
        accountName: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val json = sp.getString("fixed_savings_json", null)
            val arr = if (!json.isNullOrBlank()) JSONArray(json) else JSONArray()
            val list = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                list.add(arr.getJSONObject(i))
            }

            if (id != null && id > 0) {
                val idx = list.indexOfFirst { it.optInt("id") == id }
                val updated = JSONObject().apply {
                    put("id", id)
                    put("name", name)
                    put("category", category)
                    put("amount", amount)
                    put("currency", currency)
                    put("arrival_day", arrivalDay)
                    put("is_active", isActive)
                    if (accountId != null) put("account_id", accountId) else remove("account_id")
                    if (accountName != null) put("account_name", accountName) else remove("account_name")
                }
                if (idx >= 0) {
                    list[idx] = updated
                } else {
                    list.add(updated)
                }
            } else {
                val maxId = list.maxOfOrNull { it.optInt("id", 0) } ?: 0
                val newItem = JSONObject().apply {
                    put("id", maxId + 1)
                    put("name", name)
                    put("category", category)
                    put("amount", amount)
                    put("currency", currency)
                    put("arrival_day", arrivalDay)
                    put("is_active", isActive)
                    if (accountId != null) put("account_id", accountId)
                    if (accountName != null) put("account_name", accountName)
                }
                list.add(newItem)
            }

            val newArr = JSONArray()
            list.forEach { newArr.put(it) }
            sp.edit().putString("fixed_savings_json", newArr.toString()).apply()
            val dayNum = Regex("""\d+""").find(arrivalDay)?.value?.toIntOrNull()?.coerceIn(1, 31) ?: 1
            val trimmedCat = category.trim()
            var tursoNote = name.trim()
            if (trimmedCat.isNotEmpty()) {
                val catPrefix = "$trimmedCat - "
                while (tursoNote.startsWith(catPrefix, ignoreCase = true)) {
                    tursoNote = tursoNote.substring(catPrefix.length).trim()
                }
                if (tursoNote.equals(trimmedCat, ignoreCase = true)) {
                    tursoNote = ""
                }
            }
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.saveRecurringRule(appCtx, id, "savings", category, amount = amount, dayOfMonth = dayNum, note = tursoNote, isActive = isActive, accountId = accountId)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "saveFixedSavings error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun deleteFixedSavings(context: Context, id: Int): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val json = sp.getString("fixed_savings_json", null)
            val arr = if (!json.isNullOrBlank()) JSONArray(json) else JSONArray()
            val newArr = JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (obj.optInt("id") != id) {
                    newArr.put(obj)
                }
            }
            sp.edit().putString("fixed_savings_json", newArr.toString()).apply()
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.deleteRecurringRule(appCtx, id)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "deleteFixedSavings error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun saveInstallment(
        context: Context,
        id: Int?,
        title: String,
        totalAmount: Double,
        tenureMonths: Int,
        paidPeriods: Int,
        monthlyAmount: Double? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val instJson = sp.getString("installments_json", null)
            val arr = if (!instJson.isNullOrBlank()) JSONArray(instJson) else JSONArray()
            val list = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                list.add(arr.getJSONObject(i))
            }

            val calculatedMonthly = if (monthlyAmount != null && monthlyAmount > 0) monthlyAmount
                                    else if (tenureMonths > 0) totalAmount / tenureMonths
                                    else 0.0
            val remainingPeriods = Math.max(0, tenureMonths - paidPeriods)
            val remaining = remainingPeriods * calculatedMonthly

            if (id != null && id > 0) {
                val idx = list.indexOfFirst { it.optInt("id") == id }
                val updated = JSONObject().apply {
                    put("id", id)
                    put("title", title)
                    put("total_amount", totalAmount)
                    put("tenure_months", tenureMonths)
                    put("paid_periods", paidPeriods)
                    put("monthly_amount", calculatedMonthly)
                    put("remaining_amount", remaining)
                }
                if (idx >= 0) {
                    list[idx] = updated
                } else {
                    list.add(updated)
                }
            } else {
                val maxId = list.maxOfOrNull { it.optInt("id", 0) } ?: 0
                val newItem = JSONObject().apply {
                    put("id", maxId + 1)
                    put("title", title)
                    put("total_amount", totalAmount)
                    put("tenure_months", tenureMonths)
                    put("paid_periods", paidPeriods)
                    put("monthly_amount", calculatedMonthly)
                    put("remaining_amount", remaining)
                }
                list.add(newItem)
            }

            val newArr = JSONArray()
            list.forEach { newArr.put(it) }
            sp.edit().putString("installments_json", newArr.toString()).apply()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "saveInstallment error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun payInstallmentPeriod(context: Context, id: Int): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val instJson = sp.getString("installments_json", null)
            val arr = if (!instJson.isNullOrBlank()) JSONArray(instJson) else JSONArray()
            val newArr = JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (obj.optInt("id") == id) {
                    val tenure = obj.optInt("tenure_months", 12)
                    val paid = obj.optInt("paid_periods", 0)
                    val newPaid = Math.min(tenure, paid + 1)
                    val monthly = obj.optDouble("monthly_amount", 0.0)
                    val remaining = Math.max(0.0, (tenure - newPaid) * monthly)
                    obj.put("paid_periods", newPaid)
                    obj.put("remaining_amount", remaining)
                }
                newArr.put(obj)
            }
            sp.edit().putString("installments_json", newArr.toString()).apply()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "payInstallmentPeriod error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun deleteInstallment(context: Context, id: Int): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val instJson = sp.getString("installments_json", null)
            val arr = if (!instJson.isNullOrBlank()) JSONArray(instJson) else JSONArray()
            val newArr = JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (obj.optInt("id") != id) {
                    newArr.put(obj)
                }
            }
            sp.edit().putString("installments_json", newArr.toString()).apply()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "deleteInstallment error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun applyInstallmentMatch(context: Context, instId: Int, txId: Long?): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            if (txId != null) {
                val db = AppDatabase.getInstance(context)
                val tx = db.localTransactionDao().getById(txId)
                if (tx != null && !tx.tags.contains("#installment")) {
                    val newTags = if (tx.tags.isBlank()) "#installment" else "${tx.tags.trim()} #installment"
                    db.localTransactionDao().update(tx.copy(tags = newTags, updatedAt = System.currentTimeMillis()))
                }
            }
            Result.success(true)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 周期性固定收支与固定储蓄到期自动入账守护引擎
     * 智能判定到期日期、防止当月重复入账，自动生成本地流水并同步至云端。
     */
    suspend fun checkAndGenerateDueRecurring(context: Context): Int = withContext(Dispatchers.IO) {
        var count = 0
        try {
            val db = AppDatabase.getInstance(context)
            val cal = Calendar.getInstance()
            val todayDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
            val currentMonth = todayDate.substring(0, 7)
            val currentDay = cal.get(Calendar.DAY_OF_MONTH)
            val maxDayOfMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)

            val spTools = context.getSharedPreferences("local_tools_prefs", Context.MODE_PRIVATE)
            val spStatus = context.getSharedPreferences("local_recurring_status", Context.MODE_PRIVATE)

            val lang = com.siangloh.ledger.util.AppLanguageManager.getLanguage(context)
            val autoExpenseTag = when (lang) {
                com.siangloh.ledger.util.AppLanguageManager.LANG_EN -> "(Auto)"
                com.siangloh.ledger.util.AppLanguageManager.LANG_MS -> "(Automatik)"
                else -> "(自动入账)"
            }
            val autoSavingsTag = when (lang) {
                com.siangloh.ledger.util.AppLanguageManager.LANG_EN -> "(Auto-saved)"
                com.siangloh.ledger.util.AppLanguageManager.LANG_MS -> "(Simpanan Automatik)"
                else -> "(自动存入)"
            }
            val defaultSubName = when (lang) {
                com.siangloh.ledger.util.AppLanguageManager.LANG_EN -> "Recurring Expense"
                com.siangloh.ledger.util.AppLanguageManager.LANG_MS -> "Perbelanjaan Berkala"
                else -> "周期支出"
            }
            val defaultSubCat = when (lang) {
                com.siangloh.ledger.util.AppLanguageManager.LANG_EN -> "Bills"
                com.siangloh.ledger.util.AppLanguageManager.LANG_MS -> "Bil"
                else -> "账单"
            }
            val defaultIncName = when (lang) {
                com.siangloh.ledger.util.AppLanguageManager.LANG_EN -> "Fixed Income"
                com.siangloh.ledger.util.AppLanguageManager.LANG_MS -> "Pendapatan Tetap"
                else -> "固定收入"
            }
            val defaultIncCat = when (lang) {
                com.siangloh.ledger.util.AppLanguageManager.LANG_EN -> "Salary"
                com.siangloh.ledger.util.AppLanguageManager.LANG_MS -> "Gaji"
                else -> "薪资"
            }
            val defaultSavName = when (lang) {
                com.siangloh.ledger.util.AppLanguageManager.LANG_EN -> "Fixed Savings"
                com.siangloh.ledger.util.AppLanguageManager.LANG_MS -> "Simpanan Tetap"
                else -> "固定储蓄"
            }
            val defaultSavCat = when (lang) {
                com.siangloh.ledger.util.AppLanguageManager.LANG_EN -> "Savings"
                com.siangloh.ledger.util.AppLanguageManager.LANG_MS -> "Simpanan"
                else -> "常规储蓄"
            }

            val thisMonthTxs = db.localTransactionDao().getByMonth("$currentMonth%")

            // 1. 固定支出 (Subscriptions / 周期账单)
            val subJson = spTools.getString("subscriptions_json", null)
            if (!subJson.isNullOrBlank()) {
                val subsArr = JSONArray(subJson)
                for (i in 0 until subsArr.length()) {
                    val sub = subsArr.optJSONObject(i) ?: continue
                    val id = sub.optInt("id", 0)
                    val autoRenew = sub.optBoolean("auto_renew", true)
                    if (!autoRenew || id <= 0) continue

                    val nextDate = sub.optString("next_billing_date", "1")
                    val scheduledDay = (Regex("""\d+""").find(nextDate)?.value?.toIntOrNull() ?: 1).coerceIn(1, maxDayOfMonth)

                    if (currentDay >= scheduledDay) {
                        val key = "sub_${id}_$currentMonth"
                        if (!spStatus.contains(key)) {
                            val name = sub.optString("name", defaultSubName)
                            val cat = sub.optString("category", defaultSubCat)
                            val cost = sub.optDouble("cost", 0.0)
                            val accId = sub.optInt("account_id").takeIf { it > 0 }

                            // 检查当月是否已有该笔支出（避免重复记账）
                            val alreadyExists = thisMonthTxs.any { tx ->
                                tx.type == "expense" && (
                                    (tx.tags.contains("#subscription") && tx.note.contains(name)) ||
                                    (kotlin.math.abs(tx.amount - cost) < 0.01 && tx.category.equals(cat, ignoreCase = true) && tx.note.contains(name))
                                )
                            }
                            if (alreadyExists) {
                                spStatus.edit().putString(key, "existing_found").apply()
                            } else if (cost > 0.0) {
                                val txDate = String.format(Locale.US, "%s-%02d", currentMonth, scheduledDay)
                                createTransaction(
                                    context = context,
                                    date = txDate,
                                    type = "expense",
                                    category = cat,
                                    amount = cost,
                                    note = "$name $autoExpenseTag",
                                    tags = "#subscription",
                                    accountId = accId
                                )
                                spStatus.edit().putString(key, "generated_${System.currentTimeMillis()}").apply()
                                count++
                            }
                        }
                    }
                }
            }

            // 2. 固定收入 (Salary / 薪资工资)
            val incomeJson = spTools.getString("fixed_incomes_json", null)
            if (!incomeJson.isNullOrBlank()) {
                val incArr = JSONArray(incomeJson)
                for (i in 0 until incArr.length()) {
                    val inc = incArr.optJSONObject(i) ?: continue
                    val id = inc.optInt("id", 0)
                    val isActive = inc.optBoolean("is_active", true)
                    if (!isActive || id <= 0) continue

                    val arrDayStr = inc.optString("arrival_day", "25")
                    val scheduledDay = (Regex("""\d+""").find(arrDayStr)?.value?.toIntOrNull() ?: 25).coerceIn(1, maxDayOfMonth)

                    if (currentDay >= scheduledDay) {
                        val key = "inc_${id}_$currentMonth"
                        if (!spStatus.contains(key)) {
                            val name = inc.optString("name", defaultIncName)
                            val cat = inc.optString("category", defaultIncCat)
                            val amt = inc.optDouble("amount", 0.0)
                            val accId = inc.optInt("account_id").takeIf { it > 0 }

                            val alreadyExists = thisMonthTxs.any { tx ->
                                tx.type == "income" && (
                                    (tx.tags.contains("#fixed_income") && tx.note.contains(name)) ||
                                    (kotlin.math.abs(tx.amount - amt) < 0.01 && tx.category.equals(cat, ignoreCase = true) && tx.note.contains(name))
                                )
                            }
                            if (alreadyExists) {
                                spStatus.edit().putString(key, "existing_found").apply()
                            } else if (amt > 0.0) {
                                val txDate = String.format(Locale.US, "%s-%02d", currentMonth, scheduledDay)
                                createTransaction(
                                    context = context,
                                    date = txDate,
                                    type = "income",
                                    category = cat,
                                    amount = amt,
                                    note = "$name $autoExpenseTag",
                                    tags = "#fixed_income",
                                    accountId = accId
                                )
                                spStatus.edit().putString(key, "generated_${System.currentTimeMillis()}").apply()
                                count++
                            }
                        }
                    }
                }
            }

            // 3. 固定储蓄 (Fixed Savings Plan)
            val savingsJson = spTools.getString("fixed_savings_json", null)
            if (!savingsJson.isNullOrBlank()) {
                val savArr = JSONArray(savingsJson)
                for (i in 0 until savArr.length()) {
                    val sav = savArr.optJSONObject(i) ?: continue
                    val id = sav.optInt("id", 0)
                    val isActive = sav.optBoolean("is_active", true)
                    if (!isActive || id <= 0) continue

                    val arrDayStr = sav.optString("arrival_day", "1")
                    val scheduledDay = (Regex("""\d+""").find(arrDayStr)?.value?.toIntOrNull() ?: 1).coerceIn(1, maxDayOfMonth)

                    if (currentDay >= scheduledDay) {
                        val key = "sav_${id}_$currentMonth"
                        if (!spStatus.contains(key)) {
                            val name = sav.optString("name", defaultSavName)
                            val cat = sav.optString("category", defaultSavCat)
                            val amt = sav.optDouble("amount", 0.0)
                            val accId = sav.optInt("account_id").takeIf { it > 0 }

                            val alreadyExists = thisMonthTxs.any { tx ->
                                tx.type == "savings" && (
                                    (tx.tags.contains("#fixed_savings") && tx.note.contains(name)) ||
                                    (kotlin.math.abs(tx.amount - amt) < 0.01 && tx.note.contains(name))
                                )
                            }
                            if (alreadyExists) {
                                spStatus.edit().putString(key, "existing_found").apply()
                            } else if (amt > 0.0) {
                                val txDate = String.format(Locale.US, "%s-%02d", currentMonth, scheduledDay)
                                createTransaction(
                                    context = context,
                                    date = txDate,
                                    type = "savings",
                                    category = cat,
                                    amount = amt,
                                    note = "$name $autoSavingsTag",
                                    tags = "#fixed_savings, ${TAG_FIXED_SAVINGS_PREFIX}${name.trim()}",
                                    accountId = accId
                                )
                                spStatus.edit().putString(key, "generated_${System.currentTimeMillis()}").apply()
                                count++
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "checkAndGenerateDueRecurring error: ${e.message}", e)
        }
        if (count > 0) {
            try {
                NativeLedgerApi.invalidateCache()
            } catch (_: Exception) {}
        }
        count
    }

    suspend fun getBudgetOverview(context: Context, month: String? = null): Result<BudgetOverviewRecord> = withContext(Dispatchers.IO) {
        try {
            initDefaultsIfNeeded(context)
            val db = AppDatabase.getInstance(context)
            val targetMonth = if (!month.isNullOrBlank()) month else SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())

            val cal = Calendar.getInstance()
            val totalDays = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
            val passedDays = cal.get(Calendar.DAY_OF_MONTH)
            val remainingDays = Math.max(0, totalDays - passedDays)

            val sp = context.getSharedPreferences("local_budget_prefs", Context.MODE_PRIVATE)
            val overallLimit = sp.getFloat("overall_limit", 3000f).toDouble()
            val isExplicit = sp.getBoolean("overall_explicit", true)
            val isSet = sp.getBoolean("overall_set", true)
            val startDay = sp.getInt("start_day", 1)

            val txList = db.localTransactionDao().getByMonth("$targetMonth%")
            var totalSpent = 0.0
            val catSpentMap = mutableMapOf<String, Double>()

            for (tx in txList) {
                if (tx.type == "expense") {
                    totalSpent += tx.amount
                    catSpentMap[tx.category] = (catSpentMap[tx.category] ?: 0.0) + tx.amount
                }
            }

            val remaining = kotlin.math.round((overallLimit - totalSpent) * 100.0) / 100.0
            val pct = if (overallLimit > 0) kotlin.math.round(totalSpent / overallLimit * 10000.0) / 100.0 else 0.0
            val diff = kotlin.math.round((totalSpent - overallLimit) * 100.0) / 100.0
            val level = when {
                overallLimit <= 0.0 -> "safe"
                diff > 0.0 || pct > 100.0 -> "over"
                diff == 0.0 || pct == 100.0 -> "reached"
                pct >= 80.0 -> "warn"
                else -> "safe"
            }
            val allowance = if (remainingDays > 0 && remaining > 0) remaining / remainingDays else 0.0

            val cycle = BillingCycleRecord(
                startDate = "$targetMonth-01",
                endDate = String.format(Locale.getDefault(), "%s-%02d", targetMonth, totalDays),
                label = "$targetMonth 账单周期",
                startDay = startDay,
                totalDays = totalDays,
                passedDays = passedDays,
                remainingDays = remainingDays
            )

            val overall = OverallBudgetRecord(
                limit = overallLimit,
                spent = totalSpent,
                remaining = remaining,
                pct = pct,
                level = level,
                dailyAllowance = allowance,
                isExplicit = isExplicit,
                isSet = isSet
            )

            val categories = db.localCategoryDao().getAll().filter { it.type == "expense" }
            val catItems = mutableListOf<BudgetItemRecord>()
            var overCount = 0
            var warnCount = 0
            var okCount = 0

            for (c in categories) {
                val spent = catSpentMap[c.name] ?: 0.0
                val catLimit = sp.getFloat("cat_limit_${c.name}", 0f).toDouble()
                val catPct = if (catLimit > 0) kotlin.math.round(spent / catLimit * 10000.0) / 100.0 else 0.0
                val catDiff = kotlin.math.round((spent - catLimit) * 100.0) / 100.0
                val catLevel = when {
                    catLimit <= 0.0 -> "ok"
                    catDiff > 0.0 || catPct > 100.0 -> { overCount++; "over" }
                    catDiff == 0.0 || catPct == 100.0 -> { "reached" }
                    catPct >= 80.0 -> { warnCount++; "warn" }
                    else -> { okCount++; "ok" }
                }

                catItems.add(
                    BudgetItemRecord(
                        category = c.name,
                        limit = catLimit,
                        spent = spent,
                        remaining = if (catLimit > 0.0) kotlin.math.round((catLimit - spent) * 100.0) / 100.0 else 0.0,
                        pct = catPct,
                        level = catLevel,
                        color = c.color ?: "#0F766E"
                    )
                )
            }

            Result.success(
                BudgetOverviewRecord(
                    month = targetMonth,
                    billingCycle = cycle,
                    overall = overall,
                    categories = catItems,
                    totalCategoriesBudgeted = catItems.count { it.limit > 0 },
                    overCount = overCount,
                    warnCount = warnCount,
                    okCount = okCount
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "getBudgetOverview error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun saveOverallBudget(context: Context, limit: Double, billingCycleStartDay: Int = 1): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            context.getSharedPreferences("local_budget_prefs", Context.MODE_PRIVATE)
                .edit()
                .putFloat("overall_limit", limit.toFloat())
                .putInt("start_day", billingCycleStartDay)
                .putBoolean("overall_set", true)
                .putBoolean("overall_explicit", true)
                .apply()
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.saveBudget(appCtx, "__OVERALL__", limit, billingCycleStartDay)
            }
            Result.success(JSONObject().put("ok", true).put("message", "总预算保存成功"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveCategoryBudget(context: Context, category: String, limit: Double): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            context.getSharedPreferences("local_budget_prefs", Context.MODE_PRIVATE)
                .edit()
                .putFloat("cat_limit_$category", limit.toFloat())
                .apply()
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.saveBudget(appCtx, category, limit)
            }
            Result.success(JSONObject().put("ok", true).put("message", "分类预算保存成功"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteCategoryBudget(context: Context, category: String): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            context.getSharedPreferences("local_budget_prefs", Context.MODE_PRIVATE)
                .edit()
                .remove("cat_limit_$category")
                .apply()
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.saveBudget(appCtx, category, 0.0)
            }
            Result.success(JSONObject().put("ok", true).put("message", "分类预算已删除"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getCategoryRules(
        context: Context,
        search: String? = null,
        page: Int = 1,
        limit: Int = 50
    ): Result<List<CategoryRuleRecord>> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_category_rules_prefs", Context.MODE_PRIVATE)
            val jsonStr = sp.getString("rules_json", null)
            val list = mutableListOf<CategoryRuleRecord>()
            if (!jsonStr.isNullOrBlank()) {
                val arr = JSONArray(jsonStr)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val pattern = obj.optString("merchant_pattern", "")
                    val category = obj.optString("category", "其他")
                    val matchType = obj.optString("match_type", "contains")
                    val applyCount = obj.optInt("apply_count", 0)
                    val isActive = obj.optBoolean("is_active", true)
                    val createdAt = obj.optString("created_at", "")
                    val updatedAt = obj.optString("updated_at", "")
                    if (search.isNullOrBlank() || pattern.contains(search, ignoreCase = true) || category.contains(search, ignoreCase = true)) {
                        list.add(
                            CategoryRuleRecord(
                                merchantPattern = pattern,
                                category = category,
                                matchType = matchType,
                                applyCount = applyCount,
                                isActive = isActive,
                                createdAt = createdAt,
                                updatedAt = updatedAt
                            )
                        )
                    }
                }
            } else {
                val defaults = listOf(
                    CategoryRuleRecord("tng", "交通", "contains", 5, true, "2026-10-01", "2026-10-01"),
                    CategoryRuleRecord("grab", "交通", "contains", 3, true, "2026-10-01", "2026-10-01"),
                    CategoryRuleRecord("shopee", "购物", "contains", 4, true, "2026-10-01", "2026-10-01"),
                    CategoryRuleRecord("lazada", "购物", "contains", 2, true, "2026-10-01", "2026-10-01"),
                    CategoryRuleRecord("mcdonald", "餐饮", "contains", 6, true, "2026-10-01", "2026-10-01"),
                    CategoryRuleRecord("kfc", "餐饮", "contains", 3, true, "2026-10-01", "2026-10-01")
                )
                list.addAll(defaults)
                saveCategoryRulesList(context, defaults)
            }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun saveCategoryRulesList(context: Context, rules: List<CategoryRuleRecord>) {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(JSONObject().apply {
                put("merchant_pattern", r.merchantPattern)
                put("category", r.category)
                put("match_type", r.matchType)
                put("is_active", r.isActive)
                put("apply_count", r.applyCount)
                put("created_at", r.createdAt ?: "")
                put("updated_at", r.updatedAt ?: "")
            })
        }
        context.getSharedPreferences("local_category_rules_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("rules_json", arr.toString())
            .apply()
    }

    suspend fun saveCategoryRule(
        context: Context,
        pattern: String,
        category: String,
        matchType: String = "contains",
        isActive: Boolean = true
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            val rules = getCategoryRules(context).getOrNull()?.toMutableList() ?: mutableListOf()
            val existingIdx = rules.indexOfFirst { it.merchantPattern.equals(pattern, ignoreCase = true) }
            val now = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
            if (existingIdx >= 0) {
                val old = rules[existingIdx]
                rules[existingIdx] = old.copy(category = category, matchType = matchType, isActive = isActive, updatedAt = now)
            } else {
                rules.add(CategoryRuleRecord(pattern, category, matchType, 0, isActive, now, now))
            }
            saveCategoryRulesList(context, rules)
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.saveCategoryRule(appCtx, pattern, category, matchType, isActive)
            }
            Result.success(JSONObject().put("ok", true).put("message", "规则已保存"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteCategoryRule(context: Context, pattern: String): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            val rules = getCategoryRules(context).getOrNull()?.toMutableList() ?: mutableListOf()
            rules.removeAll { it.merchantPattern.equals(pattern, ignoreCase = true) }
            saveCategoryRulesList(context, rules)
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.deleteCategoryRule(appCtx, pattern)
            }
            Result.success(JSONObject().put("ok", true).put("message", "规则已删除"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun toggleCategoryRule(context: Context, pattern: String): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            val rules = getCategoryRules(context).getOrNull()?.toMutableList() ?: mutableListOf()
            val idx = rules.indexOfFirst { it.merchantPattern.equals(pattern, ignoreCase = true) }
            if (idx >= 0) {
                val old = rules[idx]
                val updated = old.copy(isActive = !old.isActive)
                rules[idx] = updated
                saveCategoryRulesList(context, rules)
                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    TursoCloudClient.saveCategoryRule(appCtx, updated.merchantPattern, updated.category, updated.matchType, updated.isActive)
                }
            }
            Result.success(JSONObject().put("ok", true).put("message", "状态已切换"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun applyCategoryRuleHistory(
        context: Context,
        pattern: String,
        category: String,
        matchType: String = "contains",
        onlyUncategorized: Boolean = true
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            var updatedCount = 0
            val updatedTxIds = mutableListOf<Long>()
            val db = AppDatabase.getInstance(context)
            val txs = db.localTransactionDao().getAll()
            for (tx in txs) {
                val matches = if (matchType == "exact") tx.note.equals(pattern, ignoreCase = true)
                              else tx.note.contains(pattern, ignoreCase = true)
                if (matches && (!onlyUncategorized || tx.category == "其他" || tx.category == "未分类" || tx.category.isBlank())) {
                    db.localTransactionDao().update(tx.copy(category = category, updatedAt = System.currentTimeMillis()))
                    updatedTxIds.add(tx.id)
                    updatedCount++
                }
            }
            if (updatedTxIds.isNotEmpty()) {
                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    updatedTxIds.forEach { id -> TursoCloudClient.updateTransactionCategory(appCtx, id, category) }
                }
            }
            NativeLedgerApi.invalidateCache()
            Result.success(JSONObject().put("ok", true).put("updated_count", updatedCount).put("message", "已对 $updatedCount 条历史流水生效"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun applyAllCategoryRulesHistory(
        context: Context,
        onlyUncategorized: Boolean = true
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            val rules = getCategoryRules(context).getOrNull()?.filter { it.isActive } ?: emptyList()
            var totalUpdated = 0
            val updatedPairs = mutableListOf<Pair<Long, String>>()
            val db = AppDatabase.getInstance(context)
            val txs = db.localTransactionDao().getAll()
            for (rule in rules) {
                for (tx in txs) {
                    val matches = if (rule.matchType == "exact") tx.note.equals(rule.merchantPattern, ignoreCase = true)
                                  else tx.note.contains(rule.merchantPattern, ignoreCase = true)
                    if (matches && (!onlyUncategorized || tx.category == "其他" || tx.category == "未分类" || tx.category.isBlank())) {
                        db.localTransactionDao().update(tx.copy(category = rule.category, updatedAt = System.currentTimeMillis()))
                        updatedPairs.add(tx.id to rule.category)
                        totalUpdated++
                    }
                }
            }
            if (updatedPairs.isNotEmpty()) {
                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    updatedPairs.forEach { (id, cat) -> TursoCloudClient.updateTransactionCategory(appCtx, id, cat) }
                }
            }
            NativeLedgerApi.invalidateCache()
            Result.success(JSONObject().put("ok", true).put("updated_count", totalUpdated).put("message", "全量规则应用成功，更新 $totalUpdated 笔历史记录"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getRecycleBinItems(context: Context): List<JSONObject> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_recycle_bin_prefs", Context.MODE_PRIVATE)
            val jsonStr = sp.getString("trash_items", "[]") ?: "[]"
            val arr = JSONArray(jsonStr)
            val list = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                list.add(arr.getJSONObject(i))
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun restoreRecycleBinItem(context: Context, id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_recycle_bin_prefs", Context.MODE_PRIVATE)
            val jsonStr = sp.getString("trash_items", "[]") ?: "[]"
            val arr = JSONArray(jsonStr)
            var target: JSONObject? = null
            val newArr = JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                if (item.optLong("id") == id) {
                    target = item
                } else {
                    newArr.put(item)
                }
            }
            sp.edit().putString("trash_items", newArr.toString()).apply()

            if (target != null) {
                val db = AppDatabase.getInstance(context)
                val tx = LocalTransaction(
                    id = target.optLong("id"),
                    date = target.optString("date"),
                    time = target.optString("time", "12:00:00"),
                    type = target.optString("type", "expense"),
                    category = target.optString("category", "其他"),
                    amount = target.optDouble("amount", 0.0),
                    note = target.optString("note", ""),
                    tags = target.optString("tags", ""),
                    accountId = if (target.has("account_id")) target.optInt("account_id") else null,
                    source = target.optString("source", "manual")
                )
                db.localTransactionDao().insert(tx)
                tx.accountId?.let { accId ->
                    val delta = if (tx.type == "income") tx.amount else -tx.amount
                    db.localAccountDao().updateBalance(accId, delta)
                }
                val appCtx = context.applicationContext
                cloudSyncScope.launch {
                    TursoCloudClient.restoreTransaction(appCtx, tx)
                }
                notifyDataChanged(context)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun permanentDeleteRecycleBinItem(context: Context, id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sp = context.getSharedPreferences("local_recycle_bin_prefs", Context.MODE_PRIVATE)
            val jsonStr = sp.getString("trash_items", "[]") ?: "[]"
            val arr = JSONArray(jsonStr)
            val newArr = JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                if (item.optLong("id") != id) {
                    newArr.put(item)
                }
            }
            sp.edit().putString("trash_items", newArr.toString()).apply()
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.deleteTransaction(appCtx, id, permanent = true)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun emptyRecycleBin(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            context.getSharedPreferences("local_recycle_bin_prefs", Context.MODE_PRIVATE)
                .edit().clear().apply()
            val appCtx = context.applicationContext
            cloudSyncScope.launch {
                TursoCloudClient.emptyRecycleBin(appCtx)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
