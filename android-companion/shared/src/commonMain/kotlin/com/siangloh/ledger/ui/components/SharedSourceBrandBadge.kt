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
                c.contains("hong leong") || c.contains("hongleong") || c == "hlb" -> return "hlb"
                c.contains("setel") -> return "setel"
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

    fun resolveBadgeStyle(
        channel: String?,
        accountName: String?,
        source: String,
        note: String,
        lang: String
    ): SharedBrandBadgeStyle? {
        val key = normalizeChannelKey(channel = channel, accountName = accountName, note = note)
        when (key) {
            "maybank" -> return SharedBrandBadgeStyle(
                key = "maybank",
                label = "Maybank",
                containerColor = Color(0xFFFEF9C3),
                contentColor = Color(0xFF854D0E),
                borderColor = Color(0xFFFDE047),
                logoRes = Res.drawable.logo_maybank
            )
            "mae" -> return SharedBrandBadgeStyle(
                key = "mae",
                label = "MAE",
                containerColor = Color(0xFFFEF9C3),
                contentColor = Color(0xFF854D0E),
                borderColor = Color(0xFFFDE047),
                logoRes = Res.drawable.logo_mae
            )
            "tng" -> return SharedBrandBadgeStyle(
                key = "tng",
                label = "TNG",
                containerColor = Color(0xFFE0F2FE),
                contentColor = Color(0xFF0369A1),
                borderColor = Color(0xFFBAE6FD),
                logoRes = Res.drawable.logo_tng
            )
            "public_bank" -> return SharedBrandBadgeStyle(
                key = "public_bank",
                label = "PB",
                containerColor = Color(0xFFFEE2E2),
                contentColor = Color(0xFFB91C1C),
                borderColor = Color(0xFFFECACA),
                logoRes = Res.drawable.logo_public_bank
            )
            "grab" -> return SharedBrandBadgeStyle(
                key = "grab",
                label = "Grab",
                containerColor = Color(0xFFDCFCE7),
                contentColor = Color(0xFF15803D),
                borderColor = Color(0xFFBBF7D0),
                logoRes = Res.drawable.logo_grab
            )
            "shopee" -> return SharedBrandBadgeStyle(
                key = "shopee",
                label = "Shopee",
                containerColor = Color(0xFFFFEDD5),
                contentColor = Color(0xFFC2410C),
                borderColor = Color(0xFFFED7AA),
                logoRes = Res.drawable.logo_shopee
            )
            "cimb" -> return SharedBrandBadgeStyle(
                key = "cimb",
                label = "CIMB",
                containerColor = Color(0xFFFFE4E6),
                contentColor = Color(0xFFBE123C),
                borderColor = Color(0xFFFECDD3),
                logoRes = Res.drawable.logo_cimb
            )
            "duitnow" -> return SharedBrandBadgeStyle(
                key = "duitnow",
                label = "DuitNow",
                containerColor = Color(0xFFFCE7F3),
                contentColor = Color(0xFFBE185D),
                borderColor = Color(0xFFFBCFE8),
                logoRes = Res.drawable.logo_duitnow
            )
            "rhb" -> return SharedBrandBadgeStyle(
                key = "rhb",
                label = "RHB",
                containerColor = Color(0xFFEFF6FF),
                contentColor = Color(0xFF1D4ED8),
                borderColor = Color(0xFFBFDBFE),
                logoRes = Res.drawable.logo_rhb
            )
            "hlb" -> return SharedBrandBadgeStyle(
                key = "hlb",
                label = "HLB",
                containerColor = Color(0xFFFEF2F2),
                contentColor = Color(0xFFB91C1C),
                borderColor = Color(0xFFFECACA),
                logoRes = Res.drawable.logo_hlb
            )
            "setel" -> return SharedBrandBadgeStyle(
                key = "setel",
                label = "Setel",
                containerColor = Color(0xFFCCFBF1),
                contentColor = Color(0xFF0F766E),
                borderColor = Color(0xFF99F6E4),
                fallbackIcon = Icons.Rounded.AccountBalanceWallet
            )
            "apple_pay" -> return SharedBrandBadgeStyle(
                key = "apple_pay",
                label = "Apple Pay",
                containerColor = Color(0xFFF1F5F9),
                contentColor = Color(0xFF0F172A),
                borderColor = Color(0xFFCBD5E1),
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
                containerColor = Color(0xFFF1F5F9),
                contentColor = Color(0xFF475569),
                borderColor = Color(0xFFE2E8F0),
                fallbackIcon = icon
            )
        }

        val cleanChannel = channel?.trim().orEmpty()
        if (cleanChannel.isNotEmpty() && !cleanChannel.equals("generic", ignoreCase = true)) {
            return SharedBrandBadgeStyle(
                key = "channel",
                label = cleanChannel,
                containerColor = Color(0xFFEEF2FF),
                contentColor = Color(0xFF4338CA),
                borderColor = Color(0xFFE0E7FF),
                fallbackIcon = Icons.Rounded.CreditCard
            )
        }

        if (source.equals("recurring", ignoreCase = true)) {
            val recurringLabel = when (lang) {
                "en" -> "Recurring"
                "ms" -> "Berulang"
                else -> "定期"
            }
            return SharedBrandBadgeStyle(
                key = "recurring",
                label = recurringLabel,
                containerColor = Color(0xFFCCFBF1),
                contentColor = Color(0xFF0F766E),
                borderColor = Color(0xFF99F6E4),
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
    val style = remember(channel, accountName, source, note, lang) {
        SharedSourceBrandHelper.resolveBadgeStyle(
            channel = channel,
            accountName = accountName,
            source = source,
            note = note,
            lang = lang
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
            Spacer(modifier = Modifier.width(4.dp))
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
