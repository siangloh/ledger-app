package com.siangloh.ledger.ui.compose.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.R
import com.siangloh.ledger.ui.compose.theme.LocalLedgerColors
import com.siangloh.ledger.ui.compose.theme.Slate300
import com.siangloh.ledger.ui.compose.theme.Slate700

/**
 * 渠道品牌与来源徽标辅助工具与组件。
 * 针对 Maybank、Public Bank、Touch 'n Go、Grab、Shopee、CIMB 等金融/支付渠道展示专属官方高精矢量 Logo，
 * 彻底替换传统的单一颜色圆点，极大提升辨识度与现代质感。
 */
object SourceBrandBadgeHelper {

    data class BrandBadgeConfig(
        val label: String,
        val emoji: String,
        val containerColor: Color,
        val contentColor: Color,
        val borderColor: Color,
        @DrawableRes val iconRes: Int? = null
    )

    fun normalizeChannel(rawChannel: String?, note: String = ""): String? {
        val c = (rawChannel ?: "").trim().lowercase()
        val n = note.trim().lowercase()

        // 1. 先匹配明确的渠道参数
        val directMatch = when {
            c == "maybank" || c.contains("mae") || c.contains("m2u") -> "maybank"
            c == "tng" || c.contains("touch") || c.contains("ewallet") -> "tng"
            c == "public_bank" || c.contains("public") || c.contains("mypb") || c.contains("pbb") -> "public_bank"
            c == "grab" || c.contains("grab") -> "grab"
            c == "shopee" || c.contains("shopee") -> "shopee"
            c == "cimb" || c.contains("cimb") -> "cimb"
            c == "duitnow" || c.contains("duitnow") -> "duitnow"
            c == "rhb" || c.contains("rhb") -> "rhb"
            c == "hlb" || c.contains("hong leong") || c.contains("hongleong") -> "hlb"
            c == "moomoo" || c.contains("moomoo") || c.contains("futu") -> "moomoo"
            c == "gxbank" || c.contains("gxbank") || c.contains("gx bank") -> "gxbank"
            c == "boost_bank" || c == "boost" || c.contains("boost") -> "boost_bank"
            c == "aeon_bank" || c == "aeon" || c.contains("aeon") -> "aeon_bank"
            c == "wise" || c.contains("wise") || c.contains("transferwise") -> "wise"
            c == "bigpay" || c.contains("bigpay") -> "bigpay"
            c == "setel" || c.contains("setel") -> "setel"
            c == "alipay" || c.contains("alipay") || c.contains("支付宝") -> "alipay"
            c == "wechat" || c.contains("wechat") || c.contains("微信") || c.contains("weixin") -> "wechat"
            c == "youtrip" || c.contains("youtrip") -> "youtrip"
            c == "revolut" || c.contains("revolut") -> "revolut"
            c == "paypal" || c.contains("paypal") -> "paypal"
            c == "dbs" || c.contains("dbs") || c.contains("posb") -> "dbs"
            c == "truemoney" || c.contains("truemoney") -> "truemoney"
            c == "linepay" || c.contains("line pay") || c.contains("linepay") -> "linepay"
            c == "paypay" || c.contains("paypay") -> "paypay"
            c.contains("bank") || c.contains("card") || c.contains("sms") -> "bank_card"
            c.isNotEmpty() && c != "generic" && c != "notification" -> c
            else -> null
        }
        if (directMatch != null) return directMatch

        // 2. 若渠道未指定或为通用通知，根据备注关键字推断银行/钱包品牌
        if (n.isNotEmpty()) {
            val inferred = when {
                n.contains("maybank") || n.contains("mae") || n.contains("m2u") -> "maybank"
                n.contains("tng") || n.contains("touchngo") || n.contains("touch n go") || n.contains("touch 'n go") || n.contains("toll payment") || n.contains("paydirect") || n.contains("ewallet") -> "tng"
                n.contains("public bank") || n.contains("mypb") || n.contains("pbb") || n.contains("publicbank") -> "public_bank"
                n.contains("grab") || n.contains("grabpay") -> "grab"
                n.contains("shopee") || n.contains("shopeepay") -> "shopee"
                n.contains("cimb") -> "cimb"
                n.contains("duitnow") -> "duitnow"
                n.contains("rhb") -> "rhb"
                n.contains("hong leong") || n.contains("hongleong") || n.contains("hlb") -> "hlb"
                n.contains("moomoo") || n.contains("futu") -> "moomoo"
                n.contains("gxbank") || n.contains("gx bank") -> "gxbank"
                n.contains("boost") -> "boost_bank"
                n.contains("aeon") -> "aeon_bank"
                n.contains("wise") || n.contains("transferwise") -> "wise"
                n.contains("bigpay") -> "bigpay"
                n.contains("setel") -> "setel"
                n.contains("alipay") || n.contains("支付宝") -> "alipay"
                n.contains("wechat") || n.contains("微信") || n.contains("weixin") -> "wechat"
                n.contains("youtrip") -> "youtrip"
                n.contains("revolut") -> "revolut"
                n.contains("paypal") -> "paypal"
                n.contains("dbs") || n.contains("posb") -> "dbs"
                n.contains("truemoney") -> "truemoney"
                n.contains("line pay") || n.contains("linepay") -> "linepay"
                n.contains("paypay") -> "paypay"
                else -> null
            }
            if (inferred != null) return inferred
        }

        return if (c == "generic" || c == "notification") "generic" else null
    }

    private fun tonalBadge(
        label: String,
        emoji: String,
        lightBg: Color,
        lightFg: Color,
        lightBorder: Color,
        darkFg: Color,
        isDark: Boolean,
        @DrawableRes iconRes: Int? = null,
        darkBg: Color = darkFg.copy(alpha = 0.16f),
        darkBorder: Color = darkFg.copy(alpha = 0.35f)
    ): BrandBadgeConfig = if (isDark) {
        BrandBadgeConfig(label, emoji, darkBg, darkFg, darkBorder, iconRes)
    } else {
        BrandBadgeConfig(label, emoji, lightBg, lightFg, lightBorder, iconRes)
    }

    @Composable
    fun getBadgeConfig(
        source: String,
        channel: String?,
        note: String = "",
        fallbackBadgeText: String = "",
        fallbackBadgeEmoji: String = "",
        fallbackBadgeColor: String = ""
    ): BrandBadgeConfig {
        val normChannel = normalizeChannel(channel, note)
        val normSource = source.trim().lowercase()
        val colorScheme = MaterialTheme.colorScheme
        val ledgerColors = LocalLedgerColors.current
        val isDark = ledgerColors.isDark

        // 1. 若为明确的金融/电子钱包渠道，优先呈现高辨识度专属官方真实品牌 Logo 照片
        when (normChannel) {
            "maybank" -> return tonalBadge(
                label = "Maybank",
                emoji = "🟡",
                lightBg = Color(0xFFFEF9C3),
                lightFg = Color(0xFF854D0E),
                lightBorder = Color(0xFFFDE047),
                darkFg = Color(0xFFFDE047),
                isDark = isDark,
                iconRes = R.drawable.logo_maybank
            )
            "tng" -> return tonalBadge(
                label = "TNG",
                emoji = "🔵",
                lightBg = Color(0xFFE0F2FE),
                lightFg = Color(0xFF0369A1),
                lightBorder = Color(0xFFBAE6FD),
                darkFg = Color(0xFF7DD3FC),
                isDark = isDark,
                iconRes = R.drawable.logo_tng
            )
            "public_bank" -> return tonalBadge(
                label = "PB",
                emoji = "🔴",
                lightBg = Color(0xFFFEE2E2),
                lightFg = Color(0xFFB91C1C),
                lightBorder = Color(0xFFFECACA),
                darkFg = Color(0xFFFCA5A5),
                isDark = isDark,
                iconRes = R.drawable.logo_public_bank
            )
            "grab" -> return tonalBadge(
                label = "Grab",
                emoji = "🟢",
                lightBg = Color(0xFFDCFCE7),
                lightFg = Color(0xFF15803D),
                lightBorder = Color(0xFFBBF7D0),
                darkFg = Color(0xFF86EFAC),
                isDark = isDark,
                iconRes = R.drawable.logo_grab
            )
            "shopee" -> return tonalBadge(
                label = "Shopee",
                emoji = "🟠",
                lightBg = Color(0xFFFFEDD5),
                lightFg = Color(0xFFC2410C),
                lightBorder = Color(0xFFFED7AA),
                darkFg = Color(0xFFFDBA74),
                isDark = isDark,
                iconRes = R.drawable.logo_shopee
            )
            "cimb" -> return tonalBadge(
                label = "CIMB",
                emoji = "🔴",
                lightBg = Color(0xFFFFE4E6),
                lightFg = Color(0xFFBE123C),
                lightBorder = Color(0xFFFECDD3),
                darkFg = Color(0xFFFDA4AF),
                isDark = isDark,
                iconRes = R.drawable.logo_cimb
            )
            "duitnow" -> return tonalBadge(
                label = "DuitNow",
                emoji = "🌸",
                lightBg = Color(0xFFFCE7F3),
                lightFg = Color(0xFFBE185D),
                lightBorder = Color(0xFFFBCFE8),
                darkFg = Color(0xFFF9A8D4),
                isDark = isDark,
                iconRes = R.drawable.logo_duitnow
            )
            "rhb" -> return tonalBadge(
                label = "RHB",
                emoji = "🔵",
                lightBg = Color(0xFFEFF6FF),
                lightFg = Color(0xFF1D4ED8),
                lightBorder = Color(0xFFBFDBFE),
                darkFg = Color(0xFF93C5FD),
                isDark = isDark,
                iconRes = R.drawable.logo_rhb
            )
            "hlb" -> return tonalBadge(
                label = "HLB",
                emoji = "🔴",
                lightBg = Color(0xFFFEF2F2),
                lightFg = Color(0xFFB91C1C),
                lightBorder = Color(0xFFFECACA),
                darkFg = Color(0xFFFCA5A5),
                isDark = isDark,
                iconRes = R.drawable.logo_hlb
            )
            "moomoo" -> return tonalBadge(
                label = "Moomoo",
                emoji = "🟠",
                lightBg = Color(0xFFFFF7ED),
                lightFg = Color(0xFFEA580C),
                lightBorder = Color(0xFFFED7AA),
                darkFg = Color(0xFFFB923C),
                isDark = isDark,
                iconRes = R.drawable.ic_brand_moomoo
            )
            "gxbank" -> return tonalBadge(
                label = "GXBank",
                emoji = "🟣",
                lightBg = Color(0xFFF5F3FF),
                lightFg = Color(0xFF7C3AED),
                lightBorder = Color(0xFFDDD6FE),
                darkFg = Color(0xFFC4B5FD),
                isDark = isDark,
                iconRes = R.drawable.ic_brand_gxbank
            )
            "boost_bank" -> return tonalBadge(
                label = "Boost",
                emoji = "🔴",
                lightBg = Color(0xFFFEF2F2),
                lightFg = Color(0xFFDC2626),
                lightBorder = Color(0xFFFECACA),
                darkFg = Color(0xFFFCA5A5),
                isDark = isDark
            )
            "aeon_bank" -> return tonalBadge(
                label = "AEON Bank",
                emoji = "🩷",
                lightBg = Color(0xFFFDF2F8),
                lightFg = Color(0xFFBE185D),
                lightBorder = Color(0xFFFBCFE8),
                darkFg = Color(0xFFF9A8D4),
                isDark = isDark
            )
            "wise" -> return tonalBadge(
                label = "Wise",
                emoji = "🟢",
                lightBg = Color(0xFFECFCCB),
                lightFg = Color(0xFF3F6212),
                lightBorder = Color(0xFFD9F99D),
                darkFg = Color(0xFFBEF264),
                isDark = isDark
            )
            "bigpay" -> return tonalBadge(
                label = "BigPay",
                emoji = "🔵",
                lightBg = Color(0xFFEFF6FF),
                lightFg = Color(0xFF1D4ED8),
                lightBorder = Color(0xFFBFDBFE),
                darkFg = Color(0xFF93C5FD),
                isDark = isDark
            )
            "setel" -> return tonalBadge(
                label = "Setel",
                emoji = "🩵",
                lightBg = Color(0xFFECFEFF),
                lightFg = Color(0xFF0E7490),
                lightBorder = Color(0xFFA5F3FC),
                darkFg = Color(0xFF67E8F9),
                isDark = isDark
            )
            "alipay" -> return tonalBadge(
                label = "Alipay",
                emoji = "🔵",
                lightBg = Color(0xFFEFF6FF),
                lightFg = Color(0xFF1677FF),
                lightBorder = Color(0xFFBFDBFE),
                darkFg = Color(0xFF60A5FA),
                isDark = isDark
            )
            "wechat" -> return tonalBadge(
                label = "WeChat Pay",
                emoji = "🟢",
                lightBg = Color(0xFFECFDF5),
                lightFg = Color(0xFF07C160),
                lightBorder = Color(0xFFA7F3D0),
                darkFg = Color(0xFF34D399),
                isDark = isDark
            )
            "youtrip" -> return tonalBadge(
                label = "YouTrip",
                emoji = "🟣",
                lightBg = Color(0xFFF5F3FF),
                lightFg = Color(0xFF6D28D9),
                lightBorder = Color(0xFFDDD6FE),
                darkFg = Color(0xFFC4B5FD),
                isDark = isDark
            )
            "revolut" -> return tonalBadge(
                label = "Revolut",
                emoji = "⚫",
                lightBg = Color(0xFFF1F5F9),
                lightFg = Color(0xFF0F172A),
                lightBorder = Color(0xFFCBD5E1),
                darkFg = Color(0xFFE2E8F0),
                isDark = isDark
            )
            "paypal" -> return tonalBadge(
                label = "PayPal",
                emoji = "🔵",
                lightBg = Color(0xFFEFF6FF),
                lightFg = Color(0xFF003087),
                lightBorder = Color(0xFFBFDBFE),
                darkFg = Color(0xFF93C5FD),
                isDark = isDark
            )
            "dbs" -> return tonalBadge(
                label = "DBS",
                emoji = "🔴",
                lightBg = Color(0xFFFEF2F2),
                lightFg = Color(0xFFDC2626),
                lightBorder = Color(0xFFFECACA),
                darkFg = Color(0xFFFCA5A5),
                isDark = isDark
            )
            "truemoney" -> return tonalBadge(
                label = "TrueMoney",
                emoji = "🟠",
                lightBg = Color(0xFFFFF7ED),
                lightFg = Color(0xFFEA580C),
                lightBorder = Color(0xFFFED7AA),
                darkFg = Color(0xFFFB923C),
                isDark = isDark
            )
            "linepay" -> return tonalBadge(
                label = "LINE Pay",
                emoji = "🟢",
                lightBg = Color(0xFFECFDF5),
                lightFg = Color(0xFF06C755),
                lightBorder = Color(0xFFA7F3D0),
                darkFg = Color(0xFF4ADE80),
                isDark = isDark
            )
            "paypay" -> return tonalBadge(
                label = "PayPay",
                emoji = "🔴",
                lightBg = Color(0xFFFFF1F2),
                lightFg = Color(0xFFE11D48),
                lightBorder = Color(0xFFFECDD3),
                darkFg = Color(0xFFFB7185),
                isDark = isDark
            )
            "bank_card" -> return tonalBadge(
                label = stringResource(R.string.source_label_notification),
                emoji = "💳",
                lightBg = Color(0xFFEEF2FF),
                lightFg = Color(0xFF4338CA),
                lightBorder = Color(0xFFE0E7FF),
                darkFg = Color(0xFFA5B4FC),
                isDark = isDark,
                iconRes = R.drawable.ic_brand_card
            )
        }

        // 2. 根据来源进行多语言本地化映射
        return when (normSource) {
            "notification", "auto_track", "auto_track_confirmed", "auto_notification", "auto" -> BrandBadgeConfig(
                label = stringResource(R.string.source_label_notification),
                emoji = "📱",
                containerColor = colorScheme.primaryContainer,
                contentColor = colorScheme.primary,
                borderColor = ledgerColors.savingsBorder
            )
            "manual" -> BrandBadgeConfig(
                label = stringResource(R.string.source_label_manual),
                emoji = "✍️",
                containerColor = colorScheme.surfaceVariant,
                contentColor = colorScheme.onSurfaceVariant,
                borderColor = colorScheme.outline
            )
            "import" -> BrandBadgeConfig(
                label = stringResource(R.string.source_label_import),
                emoji = "📁",
                containerColor = ledgerColors.warningBg,
                contentColor = ledgerColors.warning,
                borderColor = ledgerColors.warningBorder
            )
            "api" -> tonalBadge(
                label = stringResource(R.string.source_label_api),
                emoji = "⚙️",
                lightBg = Color(0xFFEEF2FF),
                lightFg = Color(0xFF4F46E5),
                lightBorder = Color(0xFFE0E7FF),
                darkFg = Color(0xFFA5B4FC),
                isDark = isDark
            )
            "nlp" -> tonalBadge(
                label = stringResource(R.string.source_label_nlp),
                emoji = "🤖",
                lightBg = Color(0xFFF5F3FF),
                lightFg = Color(0xFF7C3AED),
                lightBorder = Color(0xFFEDE9FE),
                darkFg = Color(0xFFC4B5FD),
                isDark = isDark
            )
            "recurring" -> BrandBadgeConfig(
                label = stringResource(R.string.source_label_recurring),
                emoji = "🔁",
                containerColor = ledgerColors.infoBg,
                contentColor = ledgerColors.info,
                borderColor = ledgerColors.infoBorder
            )
            "split_bill" -> tonalBadge(
                label = stringResource(R.string.source_label_split_bill),
                emoji = "👥",
                lightBg = Color(0xFFFDF2F8),
                lightFg = Color(0xFFDB2777),
                lightBorder = Color(0xFFFCE7F3),
                darkFg = Color(0xFFF9A8D4),
                isDark = isDark
            )
            "reconciliation" -> BrandBadgeConfig(
                label = stringResource(R.string.source_label_reconciliation),
                emoji = "⚖️",
                containerColor = ledgerColors.incomeBg,
                contentColor = ledgerColors.income,
                borderColor = ledgerColors.incomeBorder
            )
            else -> {
                val label = when {
                    fallbackBadgeText.contains("自动") || fallbackBadgeText.lowercase().contains("auto") -> stringResource(R.string.badge_auto)
                    fallbackBadgeText.contains("手动") || fallbackBadgeText.lowercase().contains("manual") -> stringResource(R.string.badge_manual)
                    fallbackBadgeText.contains("转账") || fallbackBadgeText.lowercase().contains("transfer") -> stringResource(R.string.category_transfer)
                    fallbackBadgeText.isNotBlank() -> fallbackBadgeText
                    else -> stringResource(R.string.source_label_unknown)
                }
                val emoji = fallbackBadgeEmoji.ifBlank { "❓" }
                BrandBadgeConfig(
                    label = label,
                    emoji = emoji,
                    containerColor = colorScheme.surfaceContainerLow,
                    contentColor = ledgerColors.textMuted,
                    borderColor = colorScheme.outline
                )
            }
        }
    }

    /**
     * 针对账户名称与渠道进行智能合并与品牌化识别，
     * 避免因同时显示渠道徽标与账户名称而导致诸如 "TNG" 与 "Touch 'n Go" 重复展示的问题。
     */
    fun getAccountBrandConfig(
        accountName: String,
        channel: String?,
        note: String = "",
        isDark: Boolean = false
    ): BrandBadgeConfig {
        val normCh = normalizeChannel(channel, note)
        val accLower = accountName.trim().lowercase()
        val darkNeutralBg = Color(0xFF263348)

        val matchedBrand = when {
            accLower.contains("tng") || accLower.contains("touch") || normCh == "tng" -> "tng"
            accLower.contains("maybank") || accLower.contains("mae") || accLower.contains("m2u") || normCh == "maybank" -> "maybank"
            accLower.contains("public") || accLower.contains("pb") || normCh == "public_bank" -> "public_bank"
            accLower.contains("grab") || normCh == "grab" -> "grab"
            accLower.contains("shopee") || normCh == "shopee" -> "shopee"
            accLower.contains("cimb") || normCh == "cimb" -> "cimb"
            accLower.contains("duitnow") || normCh == "duitnow" -> "duitnow"
            accLower.contains("rhb") || normCh == "rhb" -> "rhb"
            accLower.contains("hong leong") || accLower.contains("hongleong") || accLower.contains("hlb") || normCh == "hlb" -> "hlb"
            accLower.contains("moomoo") || accLower.contains("futu") || normCh == "moomoo" -> "moomoo"
            accLower.contains("gxbank") || accLower.contains("gx bank") || normCh == "gxbank" -> "gxbank"
            accLower.contains("boost") || normCh == "boost_bank" -> "boost_bank"
            accLower.contains("aeon") || normCh == "aeon_bank" -> "aeon_bank"
            accLower.contains("wise") || accLower.contains("transferwise") || normCh == "wise" -> "wise"
            accLower.contains("bigpay") || normCh == "bigpay" -> "bigpay"
            accLower.contains("setel") || normCh == "setel" -> "setel"
            accLower.contains("alipay") || accLower.contains("支付宝") || normCh == "alipay" -> "alipay"
            accLower.contains("wechat") || accLower.contains("微信") || accLower.contains("weixin") || normCh == "wechat" -> "wechat"
            accLower.contains("youtrip") || normCh == "youtrip" -> "youtrip"
            accLower.contains("revolut") || normCh == "revolut" -> "revolut"
            accLower.contains("paypal") || normCh == "paypal" -> "paypal"
            accLower.contains("dbs") || accLower.contains("posb") || normCh == "dbs" -> "dbs"
            accLower.contains("truemoney") || normCh == "truemoney" -> "truemoney"
            accLower.contains("line pay") || accLower.contains("linepay") || normCh == "linepay" -> "linepay"
            accLower.contains("paypay") || normCh == "paypay" -> "paypay"
            accLower.contains("cash") || accLower.contains("现金") -> "cash"
            accLower.contains("card") || accLower.contains("卡") || accLower.contains("credit") -> "card"
            else -> null
        }

        return when (matchedBrand) {
            "tng" -> tonalBadge(
                label = accountName.ifBlank { "TNG" },
                emoji = "🔵",
                lightBg = Color(0xFFF0F9FF),
                lightFg = Color(0xFF0369A1),
                lightBorder = Color(0xFFBAE6FD),
                darkFg = Color(0xFF7DD3FC),
                isDark = isDark,
                iconRes = R.drawable.logo_tng
            )
            "maybank" -> tonalBadge(
                label = accountName.ifBlank { "Maybank" },
                emoji = "🟡",
                lightBg = Color(0xFFFEFCE8),
                lightFg = Color(0xFF854D0E),
                lightBorder = Color(0xFFFEF08A),
                darkFg = Color(0xFFFDE047),
                isDark = isDark,
                iconRes = if (accLower.contains("mae") && !accLower.contains("maybank")) R.drawable.logo_mae else R.drawable.logo_maybank
            )
            "public_bank" -> tonalBadge(
                label = accountName.ifBlank { "PB" },
                emoji = "🔴",
                lightBg = Color(0xFFFEF2F2),
                lightFg = Color(0xFFB91C1C),
                lightBorder = Color(0xFFFECACA),
                darkFg = Color(0xFFFCA5A5),
                isDark = isDark,
                iconRes = R.drawable.logo_public_bank
            )
            "grab" -> tonalBadge(
                label = accountName.ifBlank { "Grab" },
                emoji = "🟢",
                lightBg = Color(0xFFF0FDF4),
                lightFg = Color(0xFF15803D),
                lightBorder = Color(0xFFBBF7D0),
                darkFg = Color(0xFF86EFAC),
                isDark = isDark,
                iconRes = R.drawable.logo_grab
            )
            "shopee" -> tonalBadge(
                label = accountName.ifBlank { "Shopee" },
                emoji = "🟠",
                lightBg = Color(0xFFFFF7ED),
                lightFg = Color(0xFFC2410C),
                lightBorder = Color(0xFFFED7AA),
                darkFg = Color(0xFFFDBA74),
                isDark = isDark,
                iconRes = R.drawable.logo_shopee
            )
            "cimb" -> tonalBadge(
                label = accountName.ifBlank { "CIMB" },
                emoji = "🔴",
                lightBg = Color(0xFFFFF1F2),
                lightFg = Color(0xFFBE123C),
                lightBorder = Color(0xFFFECDD3),
                darkFg = Color(0xFFFDA4AF),
                isDark = isDark,
                iconRes = R.drawable.logo_cimb
            )
            "duitnow" -> tonalBadge(
                label = accountName.ifBlank { "DuitNow" },
                emoji = "🌸",
                lightBg = Color(0xFFFCE7F3),
                lightFg = Color(0xFFBE185D),
                lightBorder = Color(0xFFFBCFE8),
                darkFg = Color(0xFFF9A8D4),
                isDark = isDark,
                iconRes = R.drawable.logo_duitnow
            )
            "rhb" -> tonalBadge(
                label = accountName.ifBlank { "RHB" },
                emoji = "🔵",
                lightBg = Color(0xFFEFF6FF),
                lightFg = Color(0xFF1D4ED8),
                lightBorder = Color(0xFFBFDBFE),
                darkFg = Color(0xFF93C5FD),
                isDark = isDark,
                iconRes = R.drawable.logo_rhb
            )
            "hlb" -> tonalBadge(
                label = accountName.ifBlank { "HLB" },
                emoji = "🔴",
                lightBg = Color(0xFFFEF2F2),
                lightFg = Color(0xFFB91C1C),
                lightBorder = Color(0xFFFECACA),
                darkFg = Color(0xFFFCA5A5),
                isDark = isDark,
                iconRes = R.drawable.logo_hlb
            )
            "moomoo" -> tonalBadge(
                label = accountName.ifBlank { "Moomoo" },
                emoji = "🟠",
                lightBg = Color(0xFFFFF7ED),
                lightFg = Color(0xFFEA580C),
                lightBorder = Color(0xFFFED7AA),
                darkFg = Color(0xFFFB923C),
                isDark = isDark,
                iconRes = R.drawable.ic_brand_moomoo
            )
            "gxbank" -> tonalBadge(
                label = accountName.ifBlank { "GXBank" },
                emoji = "🟣",
                lightBg = Color(0xFFF5F3FF),
                lightFg = Color(0xFF7C3AED),
                lightBorder = Color(0xFFDDD6FE),
                darkFg = Color(0xFFC4B5FD),
                isDark = isDark,
                iconRes = R.drawable.ic_brand_gxbank
            )
            "boost_bank" -> tonalBadge(
                label = accountName.ifBlank { "Boost" },
                emoji = "🔴",
                lightBg = Color(0xFFFEF2F2),
                lightFg = Color(0xFFDC2626),
                lightBorder = Color(0xFFFECACA),
                darkFg = Color(0xFFFCA5A5),
                isDark = isDark
            )
            "aeon_bank" -> tonalBadge(
                label = accountName.ifBlank { "AEON Bank" },
                emoji = "🩷",
                lightBg = Color(0xFFFDF2F8),
                lightFg = Color(0xFFBE185D),
                lightBorder = Color(0xFFFBCFE8),
                darkFg = Color(0xFFF9A8D4),
                isDark = isDark
            )
            "wise" -> tonalBadge(
                label = accountName.ifBlank { "Wise" },
                emoji = "🟢",
                lightBg = Color(0xFFECFCCB),
                lightFg = Color(0xFF3F6212),
                lightBorder = Color(0xFFD9F99D),
                darkFg = Color(0xFFBEF264),
                isDark = isDark
            )
            "bigpay" -> tonalBadge(
                label = accountName.ifBlank { "BigPay" },
                emoji = "🔵",
                lightBg = Color(0xFFEFF6FF),
                lightFg = Color(0xFF1D4ED8),
                lightBorder = Color(0xFFBFDBFE),
                darkFg = Color(0xFF93C5FD),
                isDark = isDark
            )
            "setel" -> tonalBadge(
                label = accountName.ifBlank { "Setel" },
                emoji = "🩵",
                lightBg = Color(0xFFECFEFF),
                lightFg = Color(0xFF0E7490),
                lightBorder = Color(0xFFA5F3FC),
                darkFg = Color(0xFF67E8F9),
                isDark = isDark
            )
            "alipay" -> tonalBadge(
                label = accountName.ifBlank { "Alipay" },
                emoji = "🔵",
                lightBg = Color(0xFFEFF6FF),
                lightFg = Color(0xFF1677FF),
                lightBorder = Color(0xFFBFDBFE),
                darkFg = Color(0xFF60A5FA),
                isDark = isDark
            )
            "wechat" -> tonalBadge(
                label = accountName.ifBlank { "WeChat Pay" },
                emoji = "🟢",
                lightBg = Color(0xFFECFDF5),
                lightFg = Color(0xFF07C160),
                lightBorder = Color(0xFFA7F3D0),
                darkFg = Color(0xFF34D399),
                isDark = isDark
            )
            "youtrip" -> tonalBadge(
                label = accountName.ifBlank { "YouTrip" },
                emoji = "🟣",
                lightBg = Color(0xFFF5F3FF),
                lightFg = Color(0xFF6D28D9),
                lightBorder = Color(0xFFDDD6FE),
                darkFg = Color(0xFFC4B5FD),
                isDark = isDark
            )
            "revolut" -> tonalBadge(
                label = accountName.ifBlank { "Revolut" },
                emoji = "⚫",
                lightBg = Color(0xFFF1F5F9),
                lightFg = Color(0xFF0F172A),
                lightBorder = Color(0xFFCBD5E1),
                darkFg = Color(0xFFE2E8F0),
                isDark = isDark
            )
            "paypal" -> tonalBadge(
                label = accountName.ifBlank { "PayPal" },
                emoji = "🔵",
                lightBg = Color(0xFFEFF6FF),
                lightFg = Color(0xFF003087),
                lightBorder = Color(0xFFBFDBFE),
                darkFg = Color(0xFF93C5FD),
                isDark = isDark
            )
            "dbs" -> tonalBadge(
                label = accountName.ifBlank { "DBS" },
                emoji = "🔴",
                lightBg = Color(0xFFFEF2F2),
                lightFg = Color(0xFFDC2626),
                lightBorder = Color(0xFFFECACA),
                darkFg = Color(0xFFFCA5A5),
                isDark = isDark
            )
            "truemoney" -> tonalBadge(
                label = accountName.ifBlank { "TrueMoney" },
                emoji = "🟠",
                lightBg = Color(0xFFFFF7ED),
                lightFg = Color(0xFFEA580C),
                lightBorder = Color(0xFFFED7AA),
                darkFg = Color(0xFFFB923C),
                isDark = isDark
            )
            "linepay" -> tonalBadge(
                label = accountName.ifBlank { "LINE Pay" },
                emoji = "🟢",
                lightBg = Color(0xFFECFDF5),
                lightFg = Color(0xFF06C755),
                lightBorder = Color(0xFFA7F3D0),
                darkFg = Color(0xFF4ADE80),
                isDark = isDark
            )
            "paypay" -> tonalBadge(
                label = accountName.ifBlank { "PayPay" },
                emoji = "🔴",
                lightBg = Color(0xFFFFF1F2),
                lightFg = Color(0xFFE11D48),
                lightBorder = Color(0xFFFECDD3),
                darkFg = Color(0xFFFB7185),
                isDark = isDark
            )
            "cash" -> tonalBadge(
                label = accountName.ifBlank { "现金" },
                emoji = "💵",
                lightBg = Color(0xFFECFDF5),
                lightFg = Color(0xFF047857),
                lightBorder = Color(0xFFA7F3D0),
                darkFg = Color(0xFF34D399),
                isDark = isDark,
                iconRes = R.drawable.ic_brand_cash
            )
            "card" -> tonalBadge(
                label = accountName.ifBlank { "银行卡" },
                emoji = "💳",
                lightBg = Color(0xFFF1F5F9),
                lightFg = Color(0xFF334155),
                lightBorder = Color(0xFFCBD5E1),
                darkFg = Slate300,
                isDark = isDark,
                iconRes = R.drawable.ic_brand_card,
                darkBg = darkNeutralBg,
                darkBorder = Slate700
            )
            else -> tonalBadge(
                label = accountName,
                emoji = "",
                lightBg = Color(0xFFF1F5F9),
                lightFg = Color(0xFF475569),
                lightBorder = Color.Transparent,
                darkFg = Slate300,
                isDark = isDark,
                darkBg = darkNeutralBg,
                darkBorder = Color.Transparent
            )
        }
    }
}

/**
 * 高辨识度的品牌专属矢量图标/徽标组件。
 * 针对 Maybank、TNG、Public Bank、CIMB、Grab 等优先渲染真实品牌 Logo，而非单调颜色圆点。
 */
@Composable
fun BrandIcon(
    config: SourceBrandBadgeHelper.BrandBadgeConfig,
    modifier: Modifier = Modifier.size(13.dp),
    accountId: Int? = null,
    accountName: String? = null
) {
    val boundAppIcon = rememberBoundAccountAppIcon(
        accountId = accountId,
        accountName = accountName ?: config.label
    )
    if (boundAppIcon != null) {
        Image(
            bitmap = boundAppIcon,
            contentDescription = accountName ?: config.label,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(RoundedCornerShape(4.dp))
        )
    } else if (config.iconRes != null) {
        Image(
            painter = painterResource(id = config.iconRes),
            contentDescription = config.label,
            modifier = modifier
        )
    } else if (config.emoji.isNotBlank()) {
        Text(
            text = config.emoji,
            fontSize = 11.sp
        )
    }
}

/**
 * 来源与渠道品牌 Badge 组件。
 * 紧凑、微型、高辨识度，绝不挤压金额与商户。
 */
@Composable
fun SourceBrandBadge(
    source: String,
    channel: String?,
    note: String = "",
    isEdited: Boolean = false,
    fallbackBadgeText: String = "",
    fallbackBadgeEmoji: String = "",
    fallbackBadgeColor: String = "",
    modifier: Modifier = Modifier
) {
    val config = SourceBrandBadgeHelper.getBadgeConfig(
        source = source,
        channel = channel,
        note = note,
        fallbackBadgeText = fallbackBadgeText,
        fallbackBadgeEmoji = fallbackBadgeEmoji,
        fallbackBadgeColor = fallbackBadgeColor
    )

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = config.containerColor,
        border = BorderStroke(0.5.dp, config.borderColor),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
        ) {
            BrandIcon(config = config, modifier = Modifier.size(12.dp))
            Spacer(modifier = Modifier.width(3.5.dp))
            Text(
                text = config.label,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = config.contentColor
            )
            if (isEdited) {
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = "✎",
                    fontSize = 9.sp,
                    color = config.contentColor.copy(alpha = 0.7f)
                )
            }
        }
    }
}
