package com.siangloh.ledger.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.siangloh.ledger.core.format.formatMoney
import com.siangloh.ledger.data.SplitBillCalculator
import com.siangloh.ledger.data.SplitItem
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.PlatformReceiptScanner
import com.siangloh.ledger.platform.readPlatformClipboardText
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedMotion
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.theme.LocalLedgerExtraColors

private const val ME_PARTICIPANT_KEY = "me"

/**
 * Optional host-provided image picker hook that delivers receipt image bytes for
 * [PlatformReceiptScanner.recognizeTextFromImageBytes].
 */
val LocalReceiptImagePicker =
    staticCompositionLocalOf<(((ByteArray) -> Unit) -> Unit)?> { null }

private data class SplitBillUiStrings(
    val title: String,
    val subtitle: String,
    val scanReceipt: String,
    val scanningReceipt: String,
    val pasteReceipt: String,
    val pastePlaceholder: String,
    val pasteFromClipboard: String,
    val extractItems: String,
    val clipboardEmpty: String,
    val scannedItemsFmt: String,
    val noItemsDetected: String,
    val scanFailed: String,
    val participantsTitle: String,
    val meLabel: String,
    val addFriendPlaceholder: String,
    val addFriendBtn: String,
    val itemsTitle: String,
    val itemNamePlaceholder: String,
    val itemAmountPlaceholder: String,
    val addItemBtn: String,
    val emptyItemsHint: String,
    val splitEquallyLabel: String,
    val chargesTitle: String,
    val serviceCharge10: String,
    val sst6: String,
    val breakdownTitle: String,
    val subtotalLabel: String,
    val serviceChargeLabel: String,
    val sstLabel: String,
    val grandTotalLabel: String,
    val logMyShareFmt: String,
    val notePrefixFmt: String,
    val defaultNote: String,
    val enterValidItem: String
)

private fun splitBillStrings(lang: String): SplitBillUiStrings = when (lang) {
    "en" -> SplitBillUiStrings(
        title = "Split Bill",
        subtitle = "Scan or enter items to calculate each person's share",
        scanReceipt = "Scan Receipt",
        scanningReceipt = "Scanning...",
        pasteReceipt = "Paste Text",
        pastePlaceholder = "e.g.\nNasi Lemak 12.50\nTeh Tarik RM 3.50",
        pasteFromClipboard = "From Clipboard",
        extractItems = "Extract Items",
        clipboardEmpty = "Clipboard is empty",
        scannedItemsFmt = "Added %d items from receipt",
        noItemsDetected = "No items found. You can add them manually below.",
        scanFailed = "Could not read this receipt. Please try again or enter items manually.",
        participantsTitle = "Participants",
        meLabel = "Me",
        addFriendPlaceholder = "Add friend name",
        addFriendBtn = "Add",
        itemsTitle = "Bill Items",
        itemNamePlaceholder = "Item name (e.g. Nasi Lemak)",
        itemAmountPlaceholder = "RM",
        addItemBtn = "Add",
        emptyItemsHint = "Scan a receipt or add items above to start splitting.",
        splitEquallyLabel = "Split Equally",
        chargesTitle = "Taxes & Charges",
        serviceCharge10 = "Service 10%",
        sst6 = "SST 6%",
        breakdownTitle = "Per-Person Breakdown",
        subtotalLabel = "Subtotal",
        serviceChargeLabel = "Service (10%)",
        sstLabel = "SST (6%)",
        grandTotalLabel = "Grand Total",
        logMyShareFmt = "Log My Share (RM %s)",
        notePrefixFmt = "Split Bill (%d pax)",
        defaultNote = "Split Bill",
        enterValidItem = "Please enter an item name and amount greater than 0"
    )

    "ms" -> SplitBillUiStrings(
        title = "Kongsi Bil",
        subtitle = "Imbas resit atau masukkan item untuk kira bahagian setiap orang",
        scanReceipt = "Imbas Resit",
        scanningReceipt = "Mengimbas...",
        pasteReceipt = "Tampal Teks",
        pastePlaceholder = "cth.\nNasi Lemak 12.50\nTeh Tarik RM 3.50",
        pasteFromClipboard = "Dari Papan Klip",
        extractItems = "Keluarkan Item",
        clipboardEmpty = "Papan klip kosong",
        scannedItemsFmt = "Ditambah %d item daripada resit",
        noItemsDetected = "Tiada item dikesan. Anda boleh tambah secara manual di bawah.",
        scanFailed = "Resit tidak dapat dibaca. Sila cuba lagi atau masukkan secara manual.",
        participantsTitle = "Peserta",
        meLabel = "Saya",
        addFriendPlaceholder = "Nama rakan",
        addFriendBtn = "Tambah",
        itemsTitle = "Senarai Item",
        itemNamePlaceholder = "Nama item (cth. Nasi Lemak)",
        itemAmountPlaceholder = "RM",
        addItemBtn = "Tambah",
        emptyItemsHint = "Imbas resit atau tambah item di atas untuk mula membahagi bil.",
        splitEquallyLabel = "Bahagi Sama Rata",
        chargesTitle = "Cukai & Caj",
        serviceCharge10 = "Caj Servis 10%",
        sst6 = "SST 6%",
        breakdownTitle = "Pecahan Setiap Orang",
        subtotalLabel = "Subjumlah",
        serviceChargeLabel = "Caj Servis (10%)",
        sstLabel = "SST (6%)",
        grandTotalLabel = "Jumlah Besar",
        logMyShareFmt = "Catat Bahagian Saya (RM %s)",
        notePrefixFmt = "Kongsi Bil (%d orang)",
        defaultNote = "Kongsi Bil",
        enterValidItem = "Sila masukkan nama item dan jumlah melebihi 0"
    )

    else -> SplitBillUiStrings(
        title = "AA 分账",
        subtitle = "扫描小票或输入消费明细，自动计算每人应付金额",
        scanReceipt = "扫描小票",
        scanningReceipt = "识别中...",
        pasteReceipt = "粘贴文字",
        pastePlaceholder = "例如：\nNasi Lemak 12.50\nTeh Tarik RM 3.50",
        pasteFromClipboard = "从剪贴板粘贴",
        extractItems = "识别明细",
        clipboardEmpty = "剪贴板暂无内容",
        scannedItemsFmt = "已从账单添加 %d 项消费明细",
        noItemsDetected = "未识别出消费明细，您可以在下方手动添加。",
        scanFailed = "未能识别此小票，请重试或手动输入明细。",
        participantsTitle = "参与人",
        meLabel = "我",
        addFriendPlaceholder = "添加好友昵称",
        addFriendBtn = "添加",
        itemsTitle = "消费明细",
        itemNamePlaceholder = "菜品或项目名称",
        itemAmountPlaceholder = "金额",
        addItemBtn = "添加",
        emptyItemsHint = "扫描小票或添加消费明细后，即可自动计算 AA 份额。",
        splitEquallyLabel = "全员均摊",
        chargesTitle = "税费与服务费",
        serviceCharge10 = "服务费 10%",
        sst6 = "SST 6%",
        breakdownTitle = "每人应付明细",
        subtotalLabel = "小计",
        serviceChargeLabel = "服务费 (10%)",
        sstLabel = "SST (6%)",
        grandTotalLabel = "应付总计",
        logMyShareFmt = "记录我的份额 (RM %s)",
        notePrefixFmt = "AA 分账 (%d人)",
        defaultNote = "AA 分账",
        enterValidItem = "请输入项目名称和大于 0 的金额"
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SharedSplitBillDialog(
    onDismiss: () -> Unit,
    onLogMyShare: (amount: Double, note: String) -> Unit,
    onPickReceiptImage: (((ByteArray) -> Unit) -> Unit)? = LocalReceiptImagePicker.current
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    val currentLang by LocaleStateHolder.language.collectAsState()
    val s = remember(currentLang) { splitBillStrings(currentLang) }
    val focusManager = LocalFocusManager.current
    val scrollState = rememberScrollState()
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colorScheme.primary,
        unfocusedBorderColor = colorScheme.outline,
        focusedTextColor = colorScheme.onSurface,
        unfocusedTextColor = colorScheme.onSurface,
        cursorColor = colorScheme.primary
    )

    var friends by remember { mutableStateOf<List<String>>(emptyList()) }
    var newFriendName by remember { mutableStateOf("") }

    var items by remember { mutableStateOf<List<SplitItem>>(emptyList()) }
    var nextItemSeq by remember { mutableIntStateOf(1) }
    var newItemName by remember { mutableStateOf("") }
    var newItemAmount by remember { mutableStateOf("") }

    var includeServiceCharge by remember { mutableStateOf(false) }
    var includeSst by remember { mutableStateOf(false) }

    var isScanning by remember { mutableStateOf(false) }
    var showPastePanel by remember { mutableStateOf(false) }
    var rawReceiptText by remember { mutableStateOf("") }

    val meKey = ME_PARTICIPANT_KEY
    val participants = remember(friends) {
        listOf(meKey) + friends
    }

    val calculation = remember(items, participants, includeServiceCharge, includeSst) {
        SplitBillCalculator.calculate(
            items = items,
            participants = participants,
            serviceChargePercent = if (includeServiceCharge) 10.0 else 0.0,
            sstPercent = if (includeSst) 6.0 else 0.0
        )
    }

    val myShare = calculation.perPerson[meKey] ?: 0.0

    fun appendExtractedItems(rawText: String) {
        val extracted = SplitBillCalculator.extractItemsFromReceiptText(rawText)
        if (extracted.isEmpty()) {
            showPlatformToast(s.noItemsDetected)
            return
        }
        val mapped = extracted.map { item ->
            val id = "item_${nextItemSeq++}"
            item.copy(id = id)
        }
        items = items + mapped
        showPlatformToast(SharedStrings.format1(s.scannedItemsFmt, mapped.size))
    }

    fun addManualItem() {
        val cleanName = newItemName.trim()
        val parsedAmount = newItemAmount.trim().toDoubleOrNull()
        if (cleanName.isEmpty() || parsedAmount == null || parsedAmount <= 0.0) {
            showPlatformToast(s.enterValidItem)
            return
        }
        val item = SplitItem(
            id = "item_${nextItemSeq++}",
            name = cleanName,
            amount = parsedAmount,
            assignedTo = emptySet()
        )
        items = items + item
        newItemName = ""
        newItemAmount = ""
        focusManager.clearFocus()
    }

    fun addFriend() {
        val clean = newFriendName.trim()
        if (clean.isEmpty()) return
        if (clean.equals(meKey, ignoreCase = true) ||
            clean.equals(s.meLabel, ignoreCase = true) ||
            friends.any { it.equals(clean, ignoreCase = true) }
        ) {
            newFriendName = ""
            return
        }
        friends = friends + clean
        newFriendName = ""
        focusManager.clearFocus()
    }

    fun buildSummaryNote(): String {
        val prefix = if (participants.size > 1) {
            SharedStrings.format1(s.notePrefixFmt, participants.size)
        } else {
            s.defaultNote
        }
        val previewItems = items.take(3).joinToString(", ") { it.name }
        return if (previewItems.isNotBlank()) "$prefix: $previewItems" else prefix
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .heightIn(max = 760.dp)
                .testTag("split_bill_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = colorScheme.background,
            border = BorderStroke(1.dp, colorScheme.outline),
            shadowElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Surface(
                    color = colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 12.dp),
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
                                Icon(
                                    imageVector = Icons.Rounded.ReceiptLong,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = s.title,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.onSurface
                                )
                                Text(
                                    text = s.subtitle,
                                    fontSize = 12.sp,
                                    color = extraColors.subtleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("split_bill_close")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close",
                                tint = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                HorizontalDivider(color = colorScheme.outline)

                // Scrollable body
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Receipt Scan / Paste Action Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colorScheme.primaryContainer,
                            border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .testTag("split_bill_btn_scan")
                                .clickable(enabled = !isScanning) {
                                    focusManager.clearFocus()
                                    if (onPickReceiptImage != null) {
                                        onPickReceiptImage { imageBytes ->
                                            isScanning = true
                                            PlatformReceiptScanner.recognizeTextFromImageBytes(imageBytes) { result ->
                                                isScanning = false
                                                result.onSuccess { lines ->
                                                    appendExtractedItems(lines.joinToString("\n"))
                                                }.onFailure { err ->
                                                    println("SharedSplitBillDialog receipt scan failed: ${err.message}")
                                                    showPlatformToast(s.scanFailed)
                                                }
                                            }
                                        }
                                    } else {
                                        showPastePanel = !showPastePanel
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                if (isScanning) {
                                    CircularProgressIndicator(
                                        color = colorScheme.primary,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.DocumentScanner,
                                        contentDescription = null,
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isScanning) s.scanningReceipt else s.scanReceipt,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.primary
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colorScheme.surface,
                            border = BorderStroke(1.dp, colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .testTag("split_bill_btn_paste")
                                .clickable {
                                    focusManager.clearFocus()
                                    showPastePanel = !showPastePanel
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = null,
                                    tint = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = s.pasteReceipt,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Expandable Receipt Text Import Panel
                    AnimatedVisibility(
                        visible = showPastePanel,
                        enter = SharedMotion.expandEnter(),
                        exit = SharedMotion.expandExit()
                    ) {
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
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = rawReceiptText,
                                    onValueChange = { rawReceiptText = it },
                                    placeholder = { Text(s.pastePlaceholder, fontSize = 12.sp, color = extraColors.subtleText) },
                                    minLines = 3,
                                    maxLines = 6,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = colorScheme.surfaceVariant,
                                        border = BorderStroke(1.dp, colorScheme.outline),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                val clip = readPlatformClipboardText()
                                                if (clip.isNullOrBlank()) {
                                                    showPlatformToast(s.clipboardEmpty)
                                                } else {
                                                    rawReceiptText = clip
                                                }
                                            }
                                    ) {
                                        Text(
                                            text = s.pasteFromClipboard,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = extraColors.heroTealContainer,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                focusManager.clearFocus()
                                                appendExtractedItems(rawReceiptText)
                                                rawReceiptText = ""
                                                showPastePanel = false
                                            }
                                    ) {
                                        Text(
                                            text = s.extractItems,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = extraColors.onHeroTeal,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Participants Card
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
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Group,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = s.participantsTitle,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // "Me" chip (always present)
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = colorScheme.primaryContainer,
                                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.35f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Person,
                                            contentDescription = null,
                                            tint = colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = s.meLabel,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.primary
                                        )
                                    }
                                }

                                // Friend chips
                                friends.forEach { friend ->
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = extraColors.pillSurface,
                                        border = BorderStroke(1.dp, colorScheme.outline)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = friend,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = colorScheme.onSurfaceVariant
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Remove $friend",
                                                tint = extraColors.subtleText,
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clip(CircleShape)
                                                    .clickable {
                                                        friends = friends.filterNot { it == friend }
                                                        items = items.map { item ->
                                                            if (friend in item.assignedTo) {
                                                                item.copy(assignedTo = item.assignedTo - friend)
                                                            } else {
                                                                item
                                                            }
                                                        }
                                                    }
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = newFriendName,
                                    onValueChange = { if (it.length <= 24) newFriendName = it },
                                    placeholder = { Text(s.addFriendPlaceholder, fontSize = 13.sp, color = extraColors.subtleText) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { addFriend() }),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = colorScheme.primaryContainer,
                                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.25f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { addFriend() }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = null,
                                            tint = colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = s.addFriendBtn,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bill Items Card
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
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = s.itemsTitle,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurfaceVariant
                            )

                            // Quick-add item row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = newItemName,
                                    onValueChange = { if (it.length <= 48) newItemName = it },
                                    placeholder = { Text(s.itemNamePlaceholder, fontSize = 12.sp, color = extraColors.subtleText) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.weight(1.3f)
                                )
                                OutlinedTextField(
                                    value = newItemAmount,
                                    onValueChange = { raw ->
                                        val sanitized = sanitizeSplitAmountInput(raw)
                                        if (sanitized != null) {
                                            newItemAmount = sanitized
                                        }
                                    },
                                    placeholder = { Text(s.itemAmountPlaceholder, fontSize = 12.sp, color = extraColors.subtleText) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { addManualItem() }),
                                    textStyle = TextStyle(fontFeatureSettings = "tnum"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.weight(0.95f)
                                )
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = extraColors.heroTealContainer,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .testTag("split_bill_btn_add_item")
                                        .clickable { addManualItem() }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = s.addItemBtn,
                                            tint = extraColors.onHeroTeal,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }

                            if (items.isEmpty()) {
                                Text(
                                    text = s.emptyItemsHint,
                                    fontSize = 12.sp,
                                    color = extraColors.subtleText,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items.forEach { item ->
                                        SplitItemRow(
                                            item = item,
                                            participants = participants,
                                            meKey = meKey,
                                            meLabel = s.meLabel,
                                            splitEquallyLabel = s.splitEquallyLabel,
                                            onToggleAssignee = { person ->
                                                items = items.map { existing ->
                                                    if (existing.id != item.id) {
                                                        existing
                                                    } else {
                                                        val updated = if (person in existing.assignedTo) {
                                                            existing.assignedTo - person
                                                        } else {
                                                            existing.assignedTo + person
                                                        }
                                                        existing.copy(assignedTo = updated)
                                                    }
                                                }
                                            },
                                            onSelectAll = {
                                                items = items.map { existing ->
                                                    if (existing.id == item.id) {
                                                        existing.copy(assignedTo = emptySet())
                                                    } else {
                                                        existing
                                                    }
                                                }
                                            },
                                            onDelete = {
                                                items = items.filterNot { it.id == item.id }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Malaysian Taxes & Charges Card (Service 10% + SST 6%)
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
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = s.chargesTitle,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ChargeToggleChip(
                                    label = s.serviceCharge10,
                                    selected = includeServiceCharge,
                                    onClick = { includeServiceCharge = !includeServiceCharge },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("split_bill_toggle_service")
                                )
                                ChargeToggleChip(
                                    label = s.sst6,
                                    selected = includeSst,
                                    onClick = { includeSst = !includeSst },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("split_bill_toggle_sst")
                                )
                            }
                        }
                    }

                    // Live Per-Person RM Breakdown Card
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
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = s.breakdownTitle,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurfaceVariant
                            )

                            BreakdownSummaryRow(
                                label = s.subtotalLabel,
                                value = "RM ${formatMoney(calculation.subtotal)}",
                                isMuted = true
                            )
                            if (calculation.serviceCharge > 0.0) {
                                BreakdownSummaryRow(
                                    label = s.serviceChargeLabel,
                                    value = "RM ${formatMoney(calculation.serviceCharge)}",
                                    isMuted = true
                                )
                            }
                            if (calculation.sst > 0.0) {
                                BreakdownSummaryRow(
                                    label = s.sstLabel,
                                    value = "RM ${formatMoney(calculation.sst)}",
                                    isMuted = true
                                )
                            }
                            BreakdownSummaryRow(
                                label = s.grandTotalLabel,
                                value = "RM ${formatMoney(calculation.grandTotal)}",
                                isMuted = false
                            )

                            HorizontalDivider(
                                color = colorScheme.outline,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )

                            calculation.perPerson.forEach { (person, share) ->
                                val isMe = person == meKey
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isMe) colorScheme.primaryContainer else colorScheme.background,
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (isMe) colorScheme.primary.copy(alpha = 0.3f) else colorScheme.outline
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Person,
                                                contentDescription = null,
                                                tint = if (isMe) colorScheme.primary else extraColors.subtleText,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = if (isMe) s.meLabel else person,
                                                fontSize = 14.sp,
                                                fontWeight = if (isMe) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isMe) colorScheme.primary else colorScheme.onSurface
                                            )
                                        }
                                        Text(
                                            text = "RM ${formatMoney(share)}",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isMe) colorScheme.primary else colorScheme.onSurface,
                                            style = TextStyle(fontFeatureSettings = "tnum")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Sticky Primary Action Bar
                HorizontalDivider(color = colorScheme.outline)
                Surface(
                    color = colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = {
                            if (myShare > 0.0) {
                                onLogMyShare(myShare, buildSummaryNote())
                            }
                        },
                        enabled = myShare > 0.0,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = extraColors.heroTealContainer,
                            contentColor = extraColors.onHeroTeal,
                            disabledContainerColor = colorScheme.surfaceVariant,
                            disabledContentColor = extraColors.subtleText
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .height(50.dp)
                            .testTag("split_bill_btn_log_my_share")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = SharedStrings.format1(s.logMyShareFmt, formatMoney(myShare)),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SplitItemRow(
    item: SplitItem,
    participants: List<String>,
    meKey: String,
    meLabel: String,
    splitEquallyLabel: String,
    onToggleAssignee: (String) -> Unit,
    onSelectAll: () -> Unit,
    onDelete: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colorScheme.background,
        border = BorderStroke(1.dp, colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = item.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "RM ${formatMoney(item.amount)}",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete item",
                        tint = extraColors.expense.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (participants.size > 1) {
                val isEqualAll = item.assignedTo.isEmpty()
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssigneeMiniChip(
                        label = splitEquallyLabel,
                        selected = isEqualAll,
                        onClick = onSelectAll
                    )
                    participants.forEach { person ->
                        val selected = person in item.assignedTo
                        AssigneeMiniChip(
                            label = if (person == meKey) meLabel else person,
                            selected = selected,
                            onClick = { onToggleAssignee(person) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AssigneeMiniChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) colorScheme.primaryContainer else colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) colorScheme.primary else colorScheme.outline
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) colorScheme.primary else colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ChargeToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colorScheme.primaryContainer else colorScheme.surfaceVariant,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) colorScheme.primary else colorScheme.outline
        ),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) colorScheme.primary else colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BreakdownSummaryRow(
    label: String,
    value: String,
    isMuted: Boolean
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = if (isMuted) 13.sp else 14.sp,
            fontWeight = if (isMuted) FontWeight.Normal else FontWeight.Bold,
            color = if (isMuted) extraColors.subtleText else colorScheme.onSurface
        )
        Text(
            text = value,
            fontSize = if (isMuted) 13.sp else 15.sp,
            fontWeight = if (isMuted) FontWeight.Medium else FontWeight.Bold,
            color = if (isMuted) colorScheme.onSurfaceVariant else colorScheme.onSurface,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

private fun sanitizeSplitAmountInput(raw: String): String? {
    if (raw.isEmpty()) return ""
    var seenDot = false
    var decimals = 0
    val sb = StringBuilder(raw.length)
    for (ch in raw) {
        when {
            ch.isDigit() -> {
                if (seenDot) {
                    if (decimals >= 2) return null
                    decimals++
                }
                sb.append(ch)
            }
            ch == '.' && !seenDot -> {
                seenDot = true
                if (sb.isEmpty()) sb.append('0')
                sb.append('.')
            }
            else -> return null
        }
    }
    return if (sb.length <= 12) sb.toString() else null
}
