package com.siangloh.ledger.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.shared.resources.Res
import com.siangloh.ledger.shared.resources.logo_cimb
import com.siangloh.ledger.shared.resources.logo_duitnow
import com.siangloh.ledger.shared.resources.logo_grab
import com.siangloh.ledger.shared.resources.logo_hlb
import com.siangloh.ledger.shared.resources.logo_mae
import com.siangloh.ledger.shared.resources.logo_maybank
import com.siangloh.ledger.shared.resources.logo_public_bank
import com.siangloh.ledger.shared.resources.logo_rhb
import com.siangloh.ledger.shared.resources.logo_shopee
import com.siangloh.ledger.shared.resources.logo_tng
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.theme.LocalLedgerExtraColors
import com.siangloh.ledger.ui.theme.Slate100
import com.siangloh.ledger.ui.theme.Slate200
import com.siangloh.ledger.ui.theme.Slate600
import com.siangloh.ledger.ui.theme.Slate700
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

data class SharedBrandBadgeStyle(
    val key: String,
    val label: String,
    val containerColor: Color,
    val contentColor: Color,
    val borderColor: Color,
    val logoRes: DrawableResource? = null,
    val fallbackIcon: ImageVector? = null
)

object SharedSourceBrandHelper {

    fun normalizeChannelKey(
        channel: String?,
        accountName: String? = null,
        note: String = ""
    ): String? {
        val candidates = listOfNotNull(
            channel?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
            accountName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
            note.trim().lowercase().takeIf { it.isNotEmpty() }
        )
        for (c in candidates) {
            when {
                c.contains("apple pay") || c.contains("applepay") -> return "apple_pay"
                c == "mae" || (c.contains("mae") && !c.contains("maybank")) -> return "mae"
                c == "maybank" || c.contains("maybank") || c.contains("mae") || c.contains("m2u") -> return "maybank"
                c == "tng" || c.contains("touch 'n go") || c.contains("touch n go") || c.contains("touchngo") || c.contains("tng") || c.contains("paydirect") -> return "tng"
                c == "public_bank" || c.contains("public bank") || c.contains("publicbank") || c.contains("mypb") || c.contains("pbb") -> return "public_bank"
                c.contains("grab") -> return "grab"
                c.contains("shopee") -> return "shopee"
                c.contains("cimb") -> return "cimb"
                c.contains("duitnow") -> return "duitnow"
                c == "rhb" || c.contains("rhb ") || c.endsWith(" rhb") -> return "rhb"
                c.contains("hong leong") || c.contains("hongleong") || c == "hlb" || c.startsWith("hlb ") || c.contains(" hlb") -> return "hlb"
                c.contains("moomoo") || c.contains("futu") -> return "moomoo"
                c == "gxbank" || c.contains("gxbank") || c.contains("gx bank") || c.contains("gxcard") || c.contains("gx card") -> return "gxbank"
                c == "boost_bank" || c.contains("boost bank") || c.contains("boostbank") || c == "boost" || c.contains("boost ") || c.endsWith(" boost") -> return "boost_bank"
                c == "aeon_bank" || c.contains("aeon bank") || c.contains("aeonbank") || c == "aeon" -> return "aeon_bank"
                c == "wise" || c.startsWith("wise ") || c.contains(" wise ") || c.endsWith(" wise") || c.contains("transferwise") -> return "wise"
                c == "bigpay" || c.contains("bigpay") || c.contains("big pay") -> return "bigpay"
                c.contains("setel") -> return "setel"
                c.contains("alipay") || c.contains("支付宝") -> return "alipay"
                c.contains("wechat") || c.contains("微信") || c.contains("weixin") -> return "wechat"
                c.contains("youtrip") -> return "youtrip"
                c.contains("revolut") -> return "revolut"
                c.contains("paypal") -> return "paypal"
                c == "dbs" || c.startsWith("dbs ") || c.contains(" dbs ") || c.endsWith(" dbs") || c.contains("posb") -> return "dbs"
                c.contains("truemoney") -> return "truemoney"
                c.contains("line pay") || c.contains("linepay") -> return "linepay"
                c.contains("paypay") -> return "paypay"
            }
        }
        return null
    }

    fun logoResourceForKey(key: String?): DrawableResource? = when (key) {
        "maybank" -> Res.drawable.logo_maybank
        "mae" -> Res.drawable.logo_mae
        "tng" -> Res.drawable.logo_tng
        "public_bank" -> Res.drawable.logo_public_bank
        "grab" -> Res.drawable.logo_grab
        "shopee" -> Res.drawable.logo_shopee
        "cimb" -> Res.drawable.logo_cimb
        "duitnow" -> Res.drawable.logo_duitnow
        "rhb" -> Res.drawable.logo_rhb
        "hlb" -> Res.drawable.logo_hlb
        else -> null
    }

    private fun brandBadge(
        key: String,
        label: String,
        isDark: Boolean,
        lightContainer: Color,
        lightContent: Color,
        lightBorder: Color,
        darkAccent: Color,
        logoRes: DrawableResource? = null,
        fallbackIcon: ImageVector? = null
    ): SharedBrandBadgeStyle = SharedBrandBadgeStyle(
        key = key,
        label = label,
        containerColor = if (isDark) darkAccent.copy(alpha = 0.18f) else lightContainer,
        contentColor = if (isDark) darkAccent else lightContent,
        borderColor = if (isDark) darkAccent.copy(alpha = 0.35f) else lightBorder,
        logoRes = logoRes,
        fallbackIcon = fallbackIcon
    )

    fun resolveBadgeStyle(
        channel: String?,
        accountName: String?,
        source: String,
        note: String,
        lang: String,
        isDark: Boolean = false
    ): SharedBrandBadgeStyle? {
        val key = normalizeChannelKey(channel = channel, accountName = accountName, note = note)
        when (key) {
            "maybank" -> return brandBadge(
                key = "maybank",
                label = "Maybank",
                isDark = isDark,
                lightContainer = Color(0xFFFEF9C3),
                lightContent = Color(0xFF854D0E),
                lightBorder = Color(0xFFFDE047),
                darkAccent = Color(0xFFFACC15),
                logoRes = Res.drawable.logo_maybank
            )
            "mae" -> return brandBadge(
                key = "mae",
                label = "MAE",
                isDark = isDark,
                lightContainer = Color(0xFFFEF9C3),
                lightContent = Color(0xFF854D0E),
                lightBorder = Color(0xFFFDE047),
                darkAccent = Color(0xFFFACC15),
                logoRes = Res.drawable.logo_mae
            )
            "tng" -> return brandBadge(
                key = "tng",
                label = "TNG",
                isDark = isDark,
                lightContainer = Color(0xFFE0F2FE),
                lightContent = Color(0xFF0369A1),
                lightBorder = Color(0xFFBAE6FD),
                darkAccent = Color(0xFF38BDF8),
                logoRes = Res.drawable.logo_tng
            )
            "public_bank" -> return brandBadge(
                key = "public_bank",
                label = "PB",
                isDark = isDark,
                lightContainer = Color(0xFFFEE2E2),
                lightContent = Color(0xFFB91C1C),
                lightBorder = Color(0xFFFECACA),
                darkAccent = Color(0xFFF87171),
                logoRes = Res.drawable.logo_public_bank
            )
            "grab" -> return brandBadge(
                key = "grab",
                label = "Grab",
                isDark = isDark,
                lightContainer = Color(0xFFDCFCE7),
                lightContent = Color(0xFF15803D),
                lightBorder = Color(0xFFBBF7D0),
                darkAccent = Color(0xFF4ADE80),
                logoRes = Res.drawable.logo_grab
            )
            "shopee" -> return brandBadge(
                key = "shopee",
                label = "Shopee",
                isDark = isDark,
                lightContainer = Color(0xFFFFEDD5),
                lightContent = Color(0xFFC2410C),
                lightBorder = Color(0xFFFED7AA),
                darkAccent = Color(0xFFFB923C),
                logoRes = Res.drawable.logo_shopee
            )
            "cimb" -> return brandBadge(
                key = "cimb",
                label = "CIMB",
                isDark = isDark,
                lightContainer = Color(0xFFFFE4E6),
                lightContent = Color(0xFFBE123C),
                lightBorder = Color(0xFFFECDD3),
                darkAccent = Color(0xFFFB7185),
                logoRes = Res.drawable.logo_cimb
            )
            "moomoo" -> return brandBadge(
                key = "moomoo",
                label = "Moomoo",
                isDark = isDark,
                lightContainer = Color(0xFFFFF7ED),
                lightContent = Color(0xFFEA580C),
                lightBorder = Color(0xFFFED7AA),
                darkAccent = Color(0xFFFB923C),
                logoRes = null,
                fallbackIcon = Icons.AutoMirrored.Rounded.TrendingUp
            )
            "gxbank" -> return brandBadge(
                key = "gxbank",
                label = "GXBank",
                isDark = isDark,
                lightContainer = Color(0xFFF3E8FF),
                lightContent = Color(0xFF7C3AED),
                lightBorder = Color(0xFFDDD6FE),
                darkAccent = Color(0xFFA78BFA),
                fallbackIcon = Icons.Rounded.AccountBalance
            )
            "boost_bank" -> return brandBadge(
                key = "boost_bank",
                label = "Boost",
                isDark = isDark,
                lightContainer = Color(0xFFFEE2E2),
                lightContent = Color(0xFFDC2626),
                lightBorder = Color(0xFFFECACA),
                darkAccent = Color(0xFFF87171),
                fallbackIcon = Icons.Rounded.AccountBalance
            )
            "aeon_bank" -> return brandBadge(
                key = "aeon_bank",
                label = "AEON",
                isDark = isDark,
                lightContainer = Color(0xFFFCE7F3),
                lightContent = Color(0xFFBE185D),
                lightBorder = Color(0xFFFBCFE8),
                darkAccent = Color(0xFFF472B6),
                fallbackIcon = Icons.Rounded.AccountBalance
            )
            "wise" -> return brandBadge(
                key = "wise",
                label = "Wise",
                isDark = isDark,
                lightContainer = Color(0xFFECFCCB),
                lightContent = Color(0xFF3F6212),
                lightBorder = Color(0xFFBEF264),
                darkAccent = Color(0xFFA3E635),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "bigpay" -> return brandBadge(
                key = "bigpay",
                label = "BigPay",
                isDark = isDark,
                lightContainer = Color(0xFFDBEAFE),
                lightContent = Color(0xFF1D4ED8),
                lightBorder = Color(0xFFBFDBFE),
                darkAccent = Color(0xFF60A5FA),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "alipay" -> return brandBadge(
                key = "alipay",
                label = "Alipay",
                isDark = isDark,
                lightContainer = Color(0xFFEFF6FF),
                lightContent = Color(0xFF1677FF),
                lightBorder = Color(0xFFBFDBFE),
                darkAccent = Color(0xFF60A5FA),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "wechat" -> return brandBadge(
                key = "wechat",
                label = "WeChat Pay",
                isDark = isDark,
                lightContainer = Color(0xFFECFDF5),
                lightContent = Color(0xFF07C160),
                lightBorder = Color(0xFFA7F3D0),
                darkAccent = Color(0xFF34D399),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "youtrip" -> return brandBadge(
                key = "youtrip",
                label = "YouTrip",
                isDark = isDark,
                lightContainer = Color(0xFFF5F3FF),
                lightContent = Color(0xFF6D28D9),
                lightBorder = Color(0xFFDDD6FE),
                darkAccent = Color(0xFFA78BFA),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "revolut" -> return brandBadge(
                key = "revolut",
                label = "Revolut",
                isDark = isDark,
                lightContainer = Color(0xFFF1F5F9),
                lightContent = Color(0xFF0F172A),
                lightBorder = Color(0xFFCBD5E1),
                darkAccent = Color(0xFFE2E8F0),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "paypal" -> return brandBadge(
                key = "paypal",
                label = "PayPal",
                isDark = isDark,
                lightContainer = Color(0xFFEFF6FF),
                lightContent = Color(0xFF003087),
                lightBorder = Color(0xFFBFDBFE),
                darkAccent = Color(0xFF93C5FD),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "dbs" -> return brandBadge(
                key = "dbs",
                label = "DBS",
                isDark = isDark,
                lightContainer = Color(0xFFFEF2F2),
                lightContent = Color(0xFFDC2626),
                lightBorder = Color(0xFFFECACA),
                darkAccent = Color(0xFFF87171),
                fallbackIcon = Icons.Rounded.AccountBalance
            )
            "truemoney" -> return brandBadge(
                key = "truemoney",
                label = "TrueMoney",
                isDark = isDark,
                lightContainer = Color(0xFFFFF7ED),
                lightContent = Color(0xFFEA580C),
                lightBorder = Color(0xFFFED7AA),
                darkAccent = Color(0xFFFB923C),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "linepay" -> return brandBadge(
                key = "linepay",
                label = "LINE Pay",
                isDark = isDark,
                lightContainer = Color(0xFFECFDF5),
                lightContent = Color(0xFF06C755),
                lightBorder = Color(0xFFA7F3D0),
                darkAccent = Color(0xFF4ADE80),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "paypay" -> return brandBadge(
                key = "paypay",
                label = "PayPay",
                isDark = isDark,
                lightContainer = Color(0xFFFFF1F2),
                lightContent = Color(0xFFE11D48),
                lightBorder = Color(0xFFFECDD3),
                darkAccent = Color(0xFFFB7185),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "duitnow" -> return brandBadge(
                key = "duitnow",
                label = "DuitNow",
                isDark = isDark,
                lightContainer = Color(0xFFFCE7F3),
                lightContent = Color(0xFFBE185D),
                lightBorder = Color(0xFFFBCFE8),
                darkAccent = Color(0xFFF472B6),
                logoRes = Res.drawable.logo_duitnow
            )
            "rhb" -> return brandBadge(
                key = "rhb",
                label = "RHB",
                isDark = isDark,
                lightContainer = Color(0xFFEFF6FF),
                lightContent = Color(0xFF1D4ED8),
                lightBorder = Color(0xFFBFDBFE),
                darkAccent = Color(0xFF60A5FA),
                logoRes = Res.drawable.logo_rhb
            )
            "hlb" -> return brandBadge(
                key = "hlb",
                label = "HLB",
                isDark = isDark,
                lightContainer = Color(0xFFFEF2F2),
                lightContent = Color(0xFFB91C1C),
                lightBorder = Color(0xFFFECACA),
                darkAccent = Color(0xFFF87171),
                logoRes = Res.drawable.logo_hlb
            )
            "setel" -> return brandBadge(
                key = "setel",
                label = "Setel",
                isDark = isDark,
                lightContainer = Color(0xFFCCFBF1),
                lightContent = Color(0xFF0F766E),
                lightBorder = Color(0xFF99F6E4),
                darkAccent = Color(0xFF2DD4BF),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "apple_pay" -> return SharedBrandBadgeStyle(
                key = "apple_pay",
                label = "Apple Pay",
                containerColor = if (isDark) Slate700 else Color(0xFFF1F5F9),
                contentColor = if (isDark) Slate100 else Color(0xFF0F172A),
                borderColor = if (isDark) Slate600 else Color(0xFFCBD5E1),
                fallbackIcon = Icons.Rounded.CreditCard
            )
        }

        val cleanAccount = accountName?.trim().orEmpty()
        if (cleanAccount.isNotEmpty()) {
            val accLower = cleanAccount.lowercase()
            val icon = when {
                accLower.contains("现金") || accLower.contains("cash") || accLower.contains("tunai") -> Icons.Rounded.Payments
                accLower.contains("信用") || accLower.contains("card") || accLower.contains("kad") -> Icons.Rounded.CreditCard
                else -> Icons.Rounded.AccountBalanceWallet
            }
            return SharedBrandBadgeStyle(
                key = "account",
                label = SharedStrings.localizeAccountName(cleanAccount, lang),
                containerColor = if (isDark) Slate700 else Color(0xFFF1F5F9),
                contentColor = if (isDark) Slate200 else Color(0xFF475569),
                borderColor = if (isDark) Slate600 else Color(0xFFE2E8F0),
                fallbackIcon = icon
            )
        }

        val cleanChannel = channel?.trim().orEmpty()
        if (cleanChannel.isNotEmpty() && !cleanChannel.equals("generic", ignoreCase = true)) {
            return brandBadge(
                key = "channel",
                label = cleanChannel,
                isDark = isDark,
                lightContainer = Color(0xFFEEF2FF),
                lightContent = Color(0xFF4338CA),
                lightBorder = Color(0xFFE0E7FF),
                darkAccent = Color(0xFF818CF8),
                fallbackIcon = Icons.Rounded.CreditCard
            )
        }

        if (source.equals("recurring", ignoreCase = true)) {
            val recurringLabel = when (lang) {
                "en" -> "Recurring"
                "ms" -> "Berulang"
                else -> "定期"
            }
            return brandBadge(
                key = "recurring",
                label = recurringLabel,
                isDark = isDark,
                lightContainer = Color(0xFFCCFBF1),
                lightContent = Color(0xFF0F766E),
                lightBorder = Color(0xFF99F6E4),
                darkAccent = Color(0xFF2DD4BF),
                fallbackIcon = Icons.Rounded.Repeat
            )
        }

        return null
    }
}

@Composable
fun SharedSourceBrandBadge(
    channel: String?,
    accountName: String?,
    source: String,
    note: String,
    lang: String,
    modifier: Modifier = Modifier
) {
    val isDark = LocalLedgerExtraColors.current.isDark
    val style = remember(channel, accountName, source, note, lang, isDark) {
        SharedSourceBrandHelper.resolveBadgeStyle(
            channel = channel,
            accountName = accountName,
            source = source,
            note = note,
            lang = lang,
            isDark = isDark
        )
    } ?: return

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = style.containerColor,
        border = BorderStroke(1.dp, style.borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (style.logoRes != null) {
                Image(
                    painter = painterResource(style.logoRes),
                    contentDescription = style.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(13.dp)
                        .clip(CircleShape)
                )
            } else if (style.fallbackIcon != null) {
                Icon(
                    imageVector = style.fallbackIcon,
                    contentDescription = style.label,
                    tint = style.contentColor,
                    modifier = Modifier.size(12.dp)
                )
            }
            if (style.logoRes != null || style.fallbackIcon != null) {
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = style.label,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = style.contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SharedBrandLogoOrNull(
    accountName: String?,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier
): Boolean {
    val key = remember(accountName) {
        SharedSourceBrandHelper.normalizeChannelKey(channel = null, accountName = accountName)
    }
    val logoRes = remember(key) { SharedSourceBrandHelper.logoResourceForKey(key) } ?: return false
    Image(
        painter = painterResource(logoRes),
        contentDescription = accountName,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
    )
    return true
}
