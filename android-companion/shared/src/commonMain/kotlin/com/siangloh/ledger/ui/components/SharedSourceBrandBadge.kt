package com.siangloh.ledger.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.ui.i18n.SharedStrings

data class SharedBrandBadgeStyle(
    val key: String,
    val label: String,
    val containerColor: Color,
    val contentColor: Color,
    val borderColor: Color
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
                borderColor = Color(0xFFFDE047)
            )
            "tng" -> return SharedBrandBadgeStyle(
                key = "tng",
                label = "TNG",
                containerColor = Color(0xFFE0F2FE),
                contentColor = Color(0xFF0369A1),
                borderColor = Color(0xFFBAE6FD)
            )
            "public_bank" -> return SharedBrandBadgeStyle(
                key = "public_bank",
                label = "PB",
                containerColor = Color(0xFFFEE2E2),
                contentColor = Color(0xFFB91C1C),
                borderColor = Color(0xFFFECACA)
            )
            "grab" -> return SharedBrandBadgeStyle(
                key = "grab",
                label = "Grab",
                containerColor = Color(0xFFDCFCE7),
                contentColor = Color(0xFF15803D),
                borderColor = Color(0xFFBBF7D0)
            )
            "shopee" -> return SharedBrandBadgeStyle(
                key = "shopee",
                label = "Shopee",
                containerColor = Color(0xFFFFEDD5),
                contentColor = Color(0xFFC2410C),
                borderColor = Color(0xFFFED7AA)
            )
            "cimb" -> return SharedBrandBadgeStyle(
                key = "cimb",
                label = "CIMB",
                containerColor = Color(0xFFFFE4E6),
                contentColor = Color(0xFFBE123C),
                borderColor = Color(0xFFFECDD3)
            )
            "duitnow" -> return SharedBrandBadgeStyle(
                key = "duitnow",
                label = "DuitNow",
                containerColor = Color(0xFFFCE7F3),
                contentColor = Color(0xFFBE185D),
                borderColor = Color(0xFFFBCFE8)
            )
            "rhb" -> return SharedBrandBadgeStyle(
                key = "rhb",
                label = "RHB",
                containerColor = Color(0xFFEFF6FF),
                contentColor = Color(0xFF1D4ED8),
                borderColor = Color(0xFFBFDBFE)
            )
            "hlb" -> return SharedBrandBadgeStyle(
                key = "hlb",
                label = "HLB",
                containerColor = Color(0xFFFEF2F2),
                contentColor = Color(0xFFB91C1C),
                borderColor = Color(0xFFFECACA)
            )
            "setel" -> return SharedBrandBadgeStyle(
                key = "setel",
                label = "Setel",
                containerColor = Color(0xFFCCFBF1),
                contentColor = Color(0xFF0F766E),
                borderColor = Color(0xFF99F6E4)
            )
            "apple_pay" -> return SharedBrandBadgeStyle(
                key = "apple_pay",
                label = "Apple Pay",
                containerColor = Color(0xFFF1F5F9),
                contentColor = Color(0xFF0F172A),
                borderColor = Color(0xFFCBD5E1)
            )
        }

        val cleanAccount = accountName?.trim().orEmpty()
        if (cleanAccount.isNotEmpty()) {
            return SharedBrandBadgeStyle(
                key = "account",
                label = SharedStrings.localizeAccountName(cleanAccount, lang),
                containerColor = Color(0xFFF1F5F9),
                contentColor = Color(0xFF475569),
                borderColor = Color(0xFFE2E8F0)
            )
        }

        val cleanChannel = channel?.trim().orEmpty()
        if (cleanChannel.isNotEmpty() && !cleanChannel.equals("generic", ignoreCase = true)) {
            return SharedBrandBadgeStyle(
                key = "channel",
                label = cleanChannel,
                containerColor = Color(0xFFEEF2FF),
                contentColor = Color(0xFF4338CA),
                borderColor = Color(0xFFE0E7FF)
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
                borderColor = Color(0xFF99F6E4)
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
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(style.contentColor)
            )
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
