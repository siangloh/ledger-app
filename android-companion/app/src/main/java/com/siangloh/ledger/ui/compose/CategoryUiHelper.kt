package com.siangloh.ledger.ui.compose

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.siangloh.ledger.R
import com.siangloh.ledger.ui.compose.theme.*

data class CategoryIconSpec(
    val icon: ImageVector,
    val tint: Color,
    val bg: Color
)

@Composable
fun CategoryIconBadge(
    category: String,
    type: String = "expense",
    size: Dp = 36.dp,
    iconSize: Dp = 19.dp,
    selected: Boolean = false
) {
    val ledgerColors = LocalLedgerColors.current
    val spec = if (type == "account") {
        CategoryUiHelper.getAccountTypeIconSpec(category, isDark = ledgerColors.isDark)
    } else {
        CategoryUiHelper.getCategoryIconSpec(category, type, isDark = ledgerColors.isDark)
    }
    Surface(
        shape = CircleShape,
        color = if (selected) ledgerColors.brandSolid else spec.bg,
        modifier = Modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                tint = if (selected) Color.White else spec.tint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

object CategoryUiHelper {
    private val REGEX_CATEGORY_JSON = Regex("""['"]?category['"]?\s*:\s*['"]([^'"}]+)['"]""")
    private val REGEX_TAG_TOKENS = Regex("(?<=\\s)|(?=\\s)|(?<=,)|(?=,)")
    private val REGEX_REFUND = Regex("""\[(?:已扣减退款|已扣減退款|Refund deducted|Ditolak bayaran balik)\s+([^\]]+)\]""", RegexOption.IGNORE_CASE)
    private val REGEX_OFFSET = Regex("""\[(?:收到还款冲减|收到還款衝減|收到还款冲抵|收到還款沖抵|Offset by repayment|Diimbangi bayaran balik)\s+([^\]]+)\]""", RegexOption.IGNORE_CASE)
    private val REGEX_MIRROR = Regex("""\[(?:镜像互转对齐|鏡像互轉對齊|Mirror transfer aligned|Pindahan cermin diselaraskan)\]""", RegexOption.IGNORE_CASE)
    private val REGEX_DIGIT = Regex("""\d+""")

    fun cleanCategoryName(raw: String?): String {
        if (raw == null) return "其他"
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed == "null") return "其他"
        if (!trimmed.contains("{") && !trimmed.contains(":") && !trimmed.startsWith("\"") && !trimmed.startsWith("'")) {
            return trimmed
        }
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            try {
                val obj = org.json.JSONObject(trimmed)
                val extracted = obj.optString("category").takeIf { it.isNotBlank() && it != "null" }
                    ?: obj.optString("name").takeIf { it.isNotBlank() && it != "null" }
                if (!extracted.isNullOrBlank()) return cleanCategoryName(extracted)
            } catch (_: Exception) {}
        }
        if (trimmed.contains("category")) {
            val match = REGEX_CATEGORY_JSON.find(trimmed)
            if (match != null) {
                val extracted = match.groupValues[1].trim()
                if (extracted.isNotBlank()) return cleanCategoryName(extracted)
            }
        }
        return trimmed.removeSurrounding("\"").removeSurrounding("'").trim().ifBlank { "其他" }
    }

    fun getCategoryEmoji(category: String, type: String = "expense"): String {
        val clean = cleanCategoryName(category).trim().lowercase()
        if (clean.contains("内部") || clean.contains("划转") || clean.contains("自转") || clean.contains("转账") || clean.contains("transfer") || clean.contains("pindahan")) return "🔄"
        if (type == "savings") {
            return when {
                clean.contains("定期") || clean.contains("存款") || clean.contains("fixed") || clean.contains("deposit") -> "🏦"
                clean.contains("应急") || clean.contains("备用") || clean.contains("emergency") -> "🛡️"
                clean.contains("投资") || clean.contains("理财") || clean.contains("基金") || clean.contains("股票") || clean.contains("invest") -> "📈"
                clean.contains("车") || clean.contains("car") -> "🚗"
                clean.contains("房") || clean.contains("house") || clean.contains("home") -> "🏠"
                clean.contains("心愿") || clean.contains("愿望") || clean.contains("wish") || clean.contains("dream") -> "⭐"
                clean.contains("教育") || clean.contains("学费") || clean.contains("edu") -> "🎓"
                clean.contains("退休") || clean.contains("养老") || clean.contains("retire") -> "🌴"
                clean.contains("黄金") || clean.contains("gold") -> "🪙"
                else -> "💰"
            }
        }
        if (type == "income") {
            return when {
                clean.contains("工资") || clean.contains("薪水") || clean.contains("salary") || clean.contains("gaji") -> "💰"
                clean.contains("奖金") || clean.contains("分红") || clean.contains("bonus") -> "🧧"
                clean.contains("投资") || clean.contains("利息") || clean.contains("invest") || clean.contains("pelaburan") -> "📈"
                clean.contains("兼职") || clean.contains("副业") || clean.contains("part-time") || clean.contains("sampingan") -> "💼"
                clean.contains("退款") || clean.contains("报销") || clean.contains("返现") || clean.contains("回扣") ||
                    clean.contains("refund") || clean.contains("rebate") || clean.contains("cashback") || clean.contains("reimburse") -> "🧾"
                else -> "💵"
            }
        }
        return when {
            clean.contains("餐") || clean.contains("外卖") || clean.contains("美食") || clean.contains("早餐") || clean.contains("午餐") || clean.contains("晚餐") ||
                clean.contains("food") || clean.contains("makan") || clean.contains("dining") -> "🍔"
            clean.contains("交通") || clean.contains("打车") || clean.contains("油费") || clean.contains("停车") || clean.contains("grab") ||
                clean.contains("transport") || clean.contains("pengangkutan") -> "🚗"
            clean.contains("杂货") || clean.contains("超市") || clean.contains("生活") || clean.contains("grocer") || clean.contains("runcit") -> "🛒"
            clean.contains("通讯") || clean.contains("通信") || clean.contains("话费") || clean.contains("网费") || clean.contains("宽带") ||
                clean.contains("telecom") || clean.contains("telekomunikasi") -> "📱"
            clean.contains("账单") || clean.contains("水费") || clean.contains("电费") ||
                clean.contains("bill") || clean.contains("bil") || clean.contains("utilit") -> "💡"
            clean.contains("购") || clean.contains("衣服") || clean.contains("鞋") || clean.contains("shop") || clean.contains("beli") -> "🛍️"
            clean.contains("娱乐") || clean.contains("电影") || clean.contains("游戏") || clean.contains("聚会") ||
                clean.contains("game") || clean.contains("entertain") || clean.contains("hiburan") -> "🎮"
            clean.contains("医疗") || clean.contains("看病") || clean.contains("药") || clean.contains("保健") ||
                clean.contains("health") || clean.contains("medic") || clean.contains("perubatan") -> "💊"
            clean.contains("住") || clean.contains("房租") || clean.contains("物业") || clean.contains("rent") || clean.contains("sewa") || clean.contains("housing") -> "🏠"
            clean.contains("教") || clean.contains("学") || clean.contains("书") || clean.contains("edu") || clean.contains("pendidikan") -> "📚"
            clean.contains("宠") || clean.contains("pet") -> "🐱"
            clean.contains("旅") || clean.contains("酒店") || clean.contains("机票") || clean.contains("travel") || clean.contains("melancong") || clean.contains("cuti") -> "✈️"
            clean.contains("储蓄") || clean.contains("理财") || clean.contains("saving") || clean.contains("simpanan") -> "🏦"
            else -> "🏷️"
        }
    }

    private fun tonalIconSpec(
        icon: ImageVector,
        lightTint: Color,
        lightBg: Color,
        darkTint: Color,
        isDark: Boolean,
        darkBg: Color = darkTint.copy(alpha = 0.18f)
    ): CategoryIconSpec = if (isDark) {
        CategoryIconSpec(icon, darkTint, darkBg)
    } else {
        CategoryIconSpec(icon, lightTint, lightBg)
    }

    fun getCategoryIconSpec(
        category: String,
        type: String = "expense",
        isDark: Boolean = false
    ): CategoryIconSpec {
        val clean = cleanCategoryName(category).trim().lowercase()
        val darkNeutralBg = Color(0xFF263348)
        if (clean.contains("内部") || clean.contains("划转") || clean.contains("自转") || clean.contains("转账") || clean.contains("transfer") || clean.contains("pindahan")) {
            return tonalIconSpec(Icons.Rounded.SwapHoriz, Slate700, Slate100, Slate300, isDark, darkNeutralBg)
        }
        if (type == "savings") {
            return when {
                clean.contains("定期") || clean.contains("存款") || clean.contains("fixed") || clean.contains("deposit") ->
                    tonalIconSpec(Icons.Rounded.AccountBalance, PrimaryTeal, Teal50, Teal300, isDark)
                clean.contains("应急") || clean.contains("备用") || clean.contains("emergency") ->
                    tonalIconSpec(Icons.Rounded.Shield, Emerald700, Emerald50, Emerald400, isDark)
                clean.contains("投资") || clean.contains("理财") || clean.contains("基金") || clean.contains("股票") || clean.contains("invest") ->
                    tonalIconSpec(Icons.AutoMirrored.Rounded.ShowChart, Sky600, Sky50, Sky400, isDark)
                clean.contains("车") || clean.contains("car") ->
                    tonalIconSpec(Icons.Rounded.DirectionsCar, Sky600, Sky50, Sky400, isDark)
                clean.contains("房") || clean.contains("house") || clean.contains("home") ->
                    tonalIconSpec(Icons.Rounded.Home, Teal700, Teal50, Teal300, isDark)
                clean.contains("心愿") || clean.contains("愿望") || clean.contains("wish") || clean.contains("dream") ->
                    tonalIconSpec(Icons.Rounded.Star, Amber700, Amber50, Color(0xFFFBBF24), isDark)
                clean.contains("教育") || clean.contains("学费") || clean.contains("edu") ->
                    tonalIconSpec(Icons.Rounded.School, Sky700, Sky50, Sky400, isDark)
                clean.contains("退休") || clean.contains("养老") || clean.contains("retire") ->
                    tonalIconSpec(Icons.Rounded.BeachAccess, Color(0xFFEA580C), Color(0xFFFFF7ED), Color(0xFFFB923C), isDark)
                clean.contains("黄金") || clean.contains("gold") ->
                    tonalIconSpec(Icons.Rounded.MonetizationOn, Amber700, Amber50, Color(0xFFFBBF24), isDark)
                else ->
                    tonalIconSpec(Icons.Rounded.Savings, PrimaryTeal, Teal50, Teal300, isDark)
            }
        }
        if (type == "income") {
            return when {
                clean.contains("工资") || clean.contains("薪水") || clean.contains("salary") || clean.contains("gaji") ->
                    tonalIconSpec(Icons.Rounded.AccountBalanceWallet, IncomeGreen, Emerald50, Emerald400, isDark)
                clean.contains("奖金") || clean.contains("分红") || clean.contains("bonus") ->
                    tonalIconSpec(Icons.Rounded.CardGiftcard, Amber700, Amber50, Color(0xFFFBBF24), isDark)
                clean.contains("投资") || clean.contains("利息") || clean.contains("invest") || clean.contains("pelaburan") ->
                    tonalIconSpec(Icons.AutoMirrored.Rounded.TrendingUp, PrimaryTeal, Teal50, Teal300, isDark)
                clean.contains("兼职") || clean.contains("副业") || clean.contains("part-time") || clean.contains("sampingan") ->
                    tonalIconSpec(Icons.Rounded.Work, Sky600, Sky50, Sky400, isDark)
                clean.contains("退款") || clean.contains("报销") || clean.contains("返现") || clean.contains("回扣") ||
                    clean.contains("refund") || clean.contains("rebate") || clean.contains("cashback") || clean.contains("reimburse") ->
                    tonalIconSpec(Icons.Rounded.Receipt, PrimaryTeal, Teal50, Teal300, isDark)
                else ->
                    tonalIconSpec(Icons.Rounded.Payments, IncomeGreen, Emerald50, Emerald400, isDark)
            }
        }
        return when {
            clean.contains("餐") || clean.contains("外卖") || clean.contains("美食") || clean.contains("早餐") || clean.contains("午餐") || clean.contains("晚餐") ||
                clean.contains("food") || clean.contains("makan") || clean.contains("dining") ->
                tonalIconSpec(Icons.Rounded.Restaurant, Color(0xFFEA580C), Color(0xFFFFF7ED), Color(0xFFFB923C), isDark)
            clean.contains("交通") || clean.contains("打车") || clean.contains("油费") || clean.contains("停车") || clean.contains("grab") ||
                clean.contains("transport") || clean.contains("pengangkutan") ->
                tonalIconSpec(Icons.Rounded.DirectionsCar, Sky600, Sky50, Sky400, isDark)
            clean.contains("杂货") || clean.contains("超市") || clean.contains("生活") || clean.contains("grocer") || clean.contains("runcit") ->
                tonalIconSpec(Icons.Rounded.ShoppingCart, Emerald700, Emerald50, Emerald400, isDark)
            clean.contains("通讯") || clean.contains("通信") || clean.contains("话费") || clean.contains("网费") || clean.contains("宽带") ||
                clean.contains("telecom") || clean.contains("telekomunikasi") || clean.contains("phone") || clean.contains("mobile") || clean.contains("internet") || clean.contains("wifi") ->
                tonalIconSpec(Icons.Rounded.PhoneIphone, Color(0xFF4F46E5), Color(0xFFEEF2FF), Color(0xFF818CF8), isDark)
            clean.contains("账单") || clean.contains("水费") || clean.contains("电费") ||
                clean.contains("bill") || clean.contains("bil") || clean.contains("utilit") ->
                tonalIconSpec(Icons.Rounded.Bolt, Amber700, Amber50, Color(0xFFFBBF24), isDark)
            clean.contains("购") || clean.contains("衣服") || clean.contains("鞋") || clean.contains("shop") || clean.contains("beli") ->
                tonalIconSpec(Icons.Rounded.ShoppingBag, Rose600, Rose50, Color(0xFFFB7185), isDark)
            clean.contains("娱乐") || clean.contains("电影") || clean.contains("游戏") || clean.contains("聚会") ||
                clean.contains("game") || clean.contains("entertain") || clean.contains("hiburan") ->
                tonalIconSpec(Icons.Rounded.SportsEsports, Color(0xFF7C3AED), Color(0xFFF5F3FF), Color(0xFFA78BFA), isDark)
            clean.contains("医疗") || clean.contains("看病") || clean.contains("药") || clean.contains("保健") ||
                clean.contains("health") || clean.contains("medic") || clean.contains("perubatan") ->
                tonalIconSpec(Icons.Rounded.MedicalServices, ExpenseRed, Rose50, Color(0xFFF87171), isDark)
            clean.contains("住") || clean.contains("房租") || clean.contains("物业") || clean.contains("rent") || clean.contains("sewa") || clean.contains("housing") ->
                tonalIconSpec(Icons.Rounded.Home, Teal700, Teal50, Teal300, isDark)
            clean.contains("教") || clean.contains("学") || clean.contains("书") || clean.contains("edu") || clean.contains("pendidikan") ->
                tonalIconSpec(Icons.Rounded.School, Sky700, Sky50, Sky400, isDark)
            clean.contains("宠") || clean.contains("pet") ->
                tonalIconSpec(Icons.Rounded.Pets, Amber700, Amber50, Color(0xFFFBBF24), isDark)
            clean.contains("旅") || clean.contains("酒店") || clean.contains("机票") || clean.contains("travel") || clean.contains("melancong") || clean.contains("cuti") ->
                tonalIconSpec(Icons.Rounded.Flight, Sky600, Sky50, Sky400, isDark)
            clean.contains("储蓄") || clean.contains("理财") || clean.contains("saving") || clean.contains("simpanan") ->
                tonalIconSpec(Icons.Rounded.Savings, PrimaryTeal, Teal50, Teal300, isDark)
            else ->
                tonalIconSpec(Icons.Rounded.Category, Slate600, Slate100, Slate300, isDark, darkNeutralBg)
        }
    }

    fun getCategoryColor(category: String, isDark: Boolean = false): Color {
        val clean = cleanCategoryName(category).trim().lowercase()
        return when {
            clean.contains("餐") || clean.contains("food") || clean.contains("makan") -> if (isDark) Color(0xFFFB923C) else Color(0xFFF97316)
            clean.contains("交通") || clean.contains("transport") || clean.contains("pengangkutan") -> if (isDark) Sky400 else Sky500
            clean.contains("杂货") || clean.contains("grocer") || clean.contains("runcit") -> if (isDark) Emerald400 else Emerald500
            clean.contains("通讯") || clean.contains("通信") || clean.contains("telecom") || clean.contains("telekomunikasi") -> if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5)
            clean.contains("房租") || clean.contains("rent") || clean.contains("sewa") -> if (isDark) Teal300 else Teal700
            clean.contains("账单") || clean.contains("bill") || clean.contains("bil") -> if (isDark) Color(0xFFFBBF24) else Amber500
            clean.contains("购") || clean.contains("shop") || clean.contains("beli") -> if (isDark) Color(0xFFFB7185) else Rose500
            clean.contains("娱乐") || clean.contains("entertain") || clean.contains("hiburan") -> if (isDark) Sky400 else Sky500
            clean.contains("医疗") || clean.contains("health") || clean.contains("perubatan") -> if (isDark) Color(0xFFF87171) else Color(0xFFEF4444)
            clean.contains("内部") || clean.contains("划转") || clean.contains("自转") || clean.contains("转账") || clean.contains("转") || clean.contains("transfer") || clean.contains("pindahan") -> if (isDark) Slate400 else Slate600
            else -> if (isDark) Slate400 else Slate500
        }
    }

    fun getAccountTypeIcon(type: String): String {
        return when (type.lowercase()) {
            "savings" -> "🏦"
            "current" -> "🏛️"
            "credit_card" -> "💳"
            "e_wallet" -> "📱"
            "investment" -> "📈"
            "cash" -> "💵"
            else -> "📂"
        }
    }

    fun getAccountTypeIconSpec(type: String, isDark: Boolean = false): CategoryIconSpec {
        val darkNeutralBg = Color(0xFF263348)
        return when (type.lowercase()) {
            "savings" -> tonalIconSpec(Icons.Rounded.Savings, PrimaryTeal, Teal50, Teal300, isDark)
            "current" -> tonalIconSpec(Icons.Rounded.AccountBalance, Sky600, Sky50, Sky400, isDark)
            "credit_card" -> tonalIconSpec(Icons.Rounded.CreditCard, Color(0xFF4F46E5), Color(0xFFEEF2FF), Color(0xFF818CF8), isDark)
            "e_wallet" -> tonalIconSpec(Icons.Rounded.AccountBalanceWallet, Emerald700, Emerald50, Emerald400, isDark)
            "investment" -> tonalIconSpec(Icons.AutoMirrored.Rounded.TrendingUp, Amber700, Amber50, Color(0xFFFBBF24), isDark)
            "cash" -> tonalIconSpec(Icons.Rounded.Payments, IncomeGreen, Emerald50, Emerald400, isDark)
            else -> tonalIconSpec(Icons.Rounded.AccountBalanceWallet, Slate600, Slate100, Slate300, isDark, darkNeutralBg)
        }
    }

    fun getAccountTypeName(type: String): String {
        return when (type.lowercase()) {
            "savings" -> "储蓄账户"
            "current" -> "往来账户"
            "credit_card" -> "信用卡"
            "e_wallet" -> "电子钱包"
            "investment" -> "投资理财"
            "cash" -> "现金钱包"
            else -> "其他账户"
        }
    }

    fun getAccountTypeName(context: Context, type: String): String {
        return when (type.lowercase()) {
            "savings" -> context.getString(R.string.account_type_savings)
            "current" -> context.getString(R.string.account_type_current)
            "credit_card" -> context.getString(R.string.account_type_credit_card)
            "e_wallet" -> context.getString(R.string.account_type_e_wallet)
            "investment" -> context.getString(R.string.account_type_investment)
            "cash" -> context.getString(R.string.account_type_cash)
            else -> context.getString(R.string.account_type_other)
        }
    }

    fun getLocalizedCategoryName(context: Context, category: String): String {
        val cleanCat = cleanCategoryName(category)
        val clean = cleanCat.trim().lowercase()
        return when {
            clean.contains("餐") || clean.contains("food") || clean.contains("makan") || clean.contains("dining") -> context.getString(R.string.category_dining)
            clean.contains("交通") || clean.contains("transport") || clean.contains("pengangkutan") -> context.getString(R.string.category_transport)
            clean.contains("买菜") || clean.contains("杂货") || clean.contains("grocer") || clean.contains("runcit") -> context.getString(R.string.category_groceries)
            clean.contains("通讯") || clean.contains("通信") || clean.contains("telecom") || clean.contains("telekomunikasi") -> context.getString(R.string.category_telecom)
            clean.contains("账单") || clean.contains("bill") || clean.contains("bil") || clean.contains("utilit") -> context.getString(R.string.category_bills)
            clean.contains("购") || clean.contains("shop") || clean.contains("beli") -> context.getString(R.string.category_shopping)
            clean.contains("娱乐") || clean.contains("entertain") || clean.contains("hiburan") || clean.contains("game") -> context.getString(R.string.category_entertainment)
            clean.contains("医疗") || clean.contains("medic") || clean.contains("health") || clean.contains("perubatan") -> context.getString(R.string.category_medical)
            clean.contains("房租") || clean.contains("rent") || clean.contains("sewa") -> context.getString(R.string.category_rent)
            clean.contains("住") || clean.contains("house") || clean.contains("housing") -> context.getString(R.string.category_housing)
            clean.contains("教") || clean.contains("edu") || clean.contains("pendidikan") -> context.getString(R.string.category_education)
            clean.contains("宠") || clean.contains("pet") -> context.getString(R.string.category_pets)
            clean.contains("旅") || clean.contains("travel") || clean.contains("cuti") -> context.getString(R.string.category_travel)
            clean.contains("工资") || clean.contains("salary") || clean.contains("gaji") -> context.getString(R.string.category_salary)
            clean.contains("兼职") || clean.contains("副业") || clean.contains("sampingan") -> context.getString(R.string.category_side_income)
            clean.contains("奖金") || clean.contains("bonus") -> context.getString(R.string.category_bonus)
            clean.contains("定期") || clean.contains("fixed deposit") -> context.getString(R.string.category_fixed_deposit)
            clean.contains("应急") || clean.contains("emergency") -> context.getString(R.string.category_emergency_fund)
            clean.contains("心愿") || clean.contains("wish") -> context.getString(R.string.category_wish_fund)
            clean.contains("投资") || clean.contains("invest") || clean.contains("pelaburan") -> context.getString(R.string.category_investments)
            clean.contains("转账") || clean.contains("转") || clean.contains("内部") || clean.contains("划转") || clean.contains("transfer") || clean.contains("pindahan") -> context.getString(R.string.category_transfer)
            clean.contains("其他") || clean.contains("other") || clean.contains("lain") -> context.getString(R.string.category_other)
            clean.contains("未分类") || clean.contains("待分类") || clean.contains("uncategorized") || clean.isBlank() -> context.getString(R.string.uncategorized_status)
            else -> cleanCat
        }
    }

    
    fun getLocalizedAccountName(context: Context, rawName: String?): String {
        if (rawName == null) return ""
        val trimmed = rawName.trim()
        if (trimmed.isBlank()) return ""
        val lower = trimmed.lowercase()
        return when {
            trimmed == "现金" || trimmed == "现金钱包" || lower == "cash" || lower == "cash wallet" || lower == "tunai" || lower == "dompet tunai" ->
                context.getString(R.string.account_type_cash)
            trimmed == "信用卡" || lower == "credit card" || lower == "kad kredit" ->
                context.getString(R.string.account_type_credit_card)
            trimmed == "未指定" || trimmed == "未指定账户" || lower == "unspecified" || lower == "tidak ditentukan" ->
                context.getString(R.string.records_edit_unspecified)
            trimmed == "内部划转" || trimmed == "自转" || trimmed == "转账" || lower == "internal transfer" || lower == "pindahan dalaman" ->
                context.getString(R.string.category_transfer)
            trimmed == "储蓄账户" || lower == "savings" || lower == "simpanan" ->
                context.getString(R.string.account_type_savings)
            trimmed == "往来账户" || lower == "current account" || lower == "akaun semasa" ->
                context.getString(R.string.account_type_current)
            trimmed == "电子钱包" || lower == "e-wallet" || lower == "ewallet" ->
                context.getString(R.string.account_type_e_wallet)
            trimmed == "投资理财" || lower == "investment" || lower == "pelaburan" ->
                context.getString(R.string.account_type_investment)
            else -> trimmed
        }
    }

    fun getLocalizedTagName(context: Context, rawTag: String): String {
        if (rawTag.isBlank()) return rawTag
        if (!rawTag.contains("自动") && !rawTag.contains("手动") && !rawTag.contains("auto", ignoreCase = true) && !rawTag.contains("manual", ignoreCase = true) && !rawTag.contains("transfer", ignoreCase = true) && !rawTag.contains("转账")) {
            return rawTag
        }
        val tokens = rawTag.split(REGEX_TAG_TOKENS)
        return tokens.joinToString("") { token ->
            val trimmed = token.trim()
            if (trimmed.isEmpty() || token == ",") return@joinToString token
            val isHash = trimmed.startsWith("#")
            val clean = trimmed.removePrefix("#").trim().lowercase()
            val loc = when {
                clean == "自动记账" || clean == "自动" || clean == "auto" || clean == "auto track" || clean == "auto rekod" -> context.getString(R.string.badge_auto)
                clean == "手动记账" || clean == "手动" || clean == "manual" || clean == "manual rekod" -> context.getString(R.string.badge_manual)
                clean == "小票" || clean == "ocr" || clean == "receipt" || clean == "resit" -> context.getString(R.string.source_label_import)
                clean == "转账" || clean == "transfer" || clean == "pindahan" -> context.getString(R.string.type_transfer)
                else -> trimmed.removePrefix("#")
            }
            if (isHash) "#$loc" else loc
        }
    }

    fun getLocalizedNote(context: Context, rawNote: String): String {
        if (rawNote.isBlank()) return rawNote
        val lang = com.siangloh.ledger.util.AppLanguageManager.getLanguage(context)
        var result = rawNote.trim()

        // 0. 本地兜底备注多语言转换 (按用户自定义语言显示)
        when {
            result == "本地消费" || result == "日常消费" -> result = when (lang) {
                "en" -> "Local Spending"
                "ms" -> "Perbelanjaan Tempatan"
                else -> result
            }
            result == "本地入账" -> result = when (lang) {
                "en" -> "Local Income"
                "ms" -> "Pendapatan Tempatan"
                else -> result
            }
            result.endsWith(" 消费") -> {
                val ch = result.removeSuffix(" 消费").trim()
                result = when (lang) {
                    "en" -> "$ch Payment"
                    "ms" -> "Bayaran $ch"
                    else -> result
                }
            }
            result.endsWith("支出") -> {
                val ch = result.removeSuffix("支出").trim()
                result = when (lang) {
                    "en" -> "$ch Payment"
                    "ms" -> "Bayaran $ch"
                    else -> result
                }
            }
            result.endsWith(" 入账") -> {
                val ch = result.removeSuffix(" 入账").trim()
                result = when (lang) {
                    "en" -> "$ch Transfer In"
                    "ms" -> "Terima daripada $ch"
                    else -> result
                }
            }
            result.startsWith("转账给 ") -> {
                val target = result.removePrefix("转账给 ").trim()
                result = when (lang) {
                    "en" -> "Transfer to $target"
                    "ms" -> "Pindah ke $target"
                    else -> result
                }
            }
            result.startsWith("收到 ") && result.endsWith(" 转账") -> {
                val sender = result.removePrefix("收到 ").removeSuffix(" 转账").trim()
                result = when (lang) {
                    "en" -> "Received from $sender"
                    "ms" -> "Terima daripada $sender"
                    else -> result
                }
            }
        }

        if (!result.contains("[")) return result

        // 1. 退款扣减标签: [已扣减退款 RM 29.30] -> [Refund deducted RM 29.30]
        if (result.contains("退款", ignoreCase = true) || result.contains("refund", ignoreCase = true) || result.contains("bayaran balik", ignoreCase = true)) {
            result = REGEX_REFUND.replace(result) { match ->
                val amt = match.groupValues[1]
                "[" + context.getString(R.string.tag_refund_deducted, amt) + "]"
            }
        }

        // 2. 还款冲减/冲抵标签
        if (result.contains("还款", ignoreCase = true) || result.contains("repayment", ignoreCase = true) || result.contains("diimbangi", ignoreCase = true)) {
            result = REGEX_OFFSET.replace(result) { match ->
                val amt = match.groupValues[1]
                "[" + context.getString(R.string.tag_repayment_offset, amt) + "]"
            }
        }

        // 3. 镜像互转对齐
        if (result.contains("镜像", ignoreCase = true) || result.contains("mirror", ignoreCase = true) || result.contains("cermin", ignoreCase = true)) {
            result = REGEX_MIRROR.replace(result) {
                "[" + context.getString(R.string.tag_mirror_pair) + "]"
            }
        }

        return result
    }

    fun formatBillingCycle(context: Context, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        val digitMatch = REGEX_DIGIT.find(trimmed)
        val dayNum = digitMatch?.value?.toIntOrNull()
        val lang = com.siangloh.ledger.util.AppLanguageManager.getLanguage(context)

        if (trimmed.contains("最后") || trimmed.contains("月底") || trimmed.lowercase().contains("last")) {
            return when (lang) {
                "en" -> "Last day of month"
                "ms" -> "Hari terakhir setiap bulan"
                else -> "每月最后一天"
            }
        }

        if (dayNum != null) {
            return when (lang) {
                "en" -> {
                    val suffix = when {
                        dayNum in 11..13 -> "th"
                        dayNum % 10 == 1 -> "st"
                        dayNum % 10 == 2 -> "nd"
                        dayNum % 10 == 3 -> "rd"
                        else -> "th"
                    }
                    "Day ${dayNum}${suffix} of month"
                }
                "ms" -> "Hari ke-$dayNum setiap bulan"
                else -> "每月${dayNum}号"
            }
        }
        return trimmed
    }
}
