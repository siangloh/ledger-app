package com.siangloh.ledger.parser

import com.siangloh.ledger.data.entities.LocalAccount

/**
 * Pure-Kotlin helper for zero-setup clipboard smart-paste transaction detection.
 * Reuses [LocalNotificationParser] so bank/e-wallet extraction and anti-promo rules
 * stay 100% consistent across Android notifications, iOS Shortcuts, and Smart Paste.
 */
object SmartPasteHelper {

    fun parseClipboardTransaction(rawText: String?): LocalParsedResult? {
        val trimmed = rawText?.trim().orEmpty()
        if (trimmed.isBlank()) return null

        val parsed = LocalNotificationParser.parse(trimmed) ?: return null
        if (parsed.isPromo || parsed.isInternalTransfer || parsed.amount <= 0.0) {
            return null
        }
        return parsed
    }

    fun matchAccountIdForChannel(
        channel: String,
        accounts: List<LocalAccount>
    ): Int? {
        if (channel.isBlank() || accounts.isEmpty()) return null
        val lower = channel.lowercase()
        val keywords = when {
            lower.contains("touch") || lower.contains("tng") -> listOf("tng", "touch")
            lower.contains("grab") -> listOf("grab")
            lower.contains("shopee") -> listOf("shopee", "shopeepay")
            lower.contains("maybank") || lower.contains("mae") -> listOf("maybank", "mae", "m2u")
            lower.contains("public bank") || lower.contains("public_bank") || lower.contains("mypb") || lower.contains("pbb") -> listOf("public", "pbb", "mypb")
            lower.contains("cimb") -> listOf("cimb")
            lower.contains("rhb") -> listOf("rhb")
            lower.contains("hong leong") || lower.contains("hlb") -> listOf("hong leong", "hlb")
            lower.contains("moomoo") || lower.contains("futu") -> listOf("moomoo", "futu")
            lower.contains("gxbank") || lower.contains("gx bank") || lower.contains("gxcard") || lower.contains("gx card") -> listOf("gxbank", "gx bank")
            lower.contains("boost") -> listOf("boost")
            lower.contains("aeon") -> listOf("aeon")
            lower.contains("wise") || lower.contains("transferwise") -> listOf("wise", "transferwise")
            lower.contains("bigpay") || lower.contains("big pay") -> listOf("bigpay", "big pay")
            lower.contains("setel") -> listOf("setel")
            lower.contains("alipay") || lower.contains("支付宝") -> listOf("alipay", "支付宝")
            lower.contains("wechat") || lower.contains("微信") || lower.contains("weixin") -> listOf("wechat", "微信")
            lower.contains("youtrip") -> listOf("youtrip")
            lower.contains("revolut") -> listOf("revolut")
            lower.contains("paypal") -> listOf("paypal")
            lower.contains("dbs") || lower.contains("posb") -> listOf("dbs", "posb")
            lower.contains("truemoney") || lower.contains("true money") -> listOf("truemoney", "true money")
            lower.contains("line pay") || lower.contains("linepay") -> listOf("line pay", "linepay")
            lower.contains("paypay") -> listOf("paypay")
            else -> emptyList()
        }
        if (keywords.isEmpty()) return null
        return accounts.firstOrNull { acc ->
            val nameLower = acc.name.lowercase()
            keywords.any { kw -> nameLower.contains(kw) }
        }?.id
    }
}
