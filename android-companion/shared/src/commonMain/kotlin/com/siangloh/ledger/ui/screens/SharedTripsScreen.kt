package com.siangloh.ledger.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.core.format.formatMoney
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.SharedLedgerEngine
import com.siangloh.ledger.data.TripModeStore
import com.siangloh.ledger.data.TripRecord
import com.siangloh.ledger.data.TripSummary
import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.PlatformBackHandler
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedCategoryBadge
import com.siangloh.ledger.ui.components.SharedMotion
import com.siangloh.ledger.ui.components.rememberAnimatedProgress
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.theme.ExpenseRed
import com.siangloh.ledger.ui.theme.LocalLedgerExtraColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

private val TripEmojiOptions = listOf("✈️", "🏖️", "🏔️", "🍜", "🚗", "🛍️")

private data class TripsCopy(
    val pageTitle: String,
    val newTripBtn: String,
    val activeBannerLabel: String,
    val activeBannerHint: String,
    val endTripBtn: String,
    val startTripBtn: String,
    val activeBadge: String,
    val emptyTitle: String,
    val emptySubtitle: String,
    val spentLabel: String,
    val totalTripSpendLabel: String,
    val budgetOfFmt: String,
    val budgetRemainingFmt: String,
    val budgetOverspentFmt: String,
    val noBudgetSet: String,
    val recordCountFmt: String,
    val categoryBreakdownTitle: String,
    val transactionsTitle: String,
    val noTripTransactions: String,
    val addDialogTitle: String,
    val editDialogTitle: String,
    val tripNameLabel: String,
    val tripNamePlaceholder: String,
    val tripEmojiLabel: String,
    val tripBudgetLabel: String,
    val startDateLabel: String,
    val endDateLabel: String,
    val currencyLabel: String,
    val exchangeRateLabelFmt: String,
    val setActiveSwitchLabel: String,
    val enterTripName: String,
    val invalidDateMsg: String,
    val invalidRateMsg: String,
    val tripSavedToast: String,
    val tripStartedToastFmt: String,
    val tripEndedToast: String,
    val deleteTripTitle: String,
    val deleteTripConfirmFmt: String,
    val tripDeletedToast: String
)

private fun tripsCopyFor(lang: String): TripsCopy = when (lang) {
    "en" -> TripsCopy(
        pageTitle = "Trip Mode",
        newTripBtn = "New Trip",
        activeBannerLabel = "Active Trip",
        activeBannerHint = "New expenses are automatically grouped into this trip",
        endTripBtn = "End Trip",
        startTripBtn = "Activate",
        activeBadge = "Active",
        emptyTitle = "No trips yet",
        emptySubtitle = "Create a travel pocket to track trip spending, budgets, and foreign currencies.",
        spentLabel = "Spent",
        totalTripSpendLabel = "Total Trip Spend",
        budgetOfFmt = "RM %s / RM %s",
        budgetRemainingFmt = "RM %s left",
        budgetOverspentFmt = "Over by RM %s",
        noBudgetSet = "No budget limit",
        recordCountFmt = "%d record(s)",
        categoryBreakdownTitle = "Category Breakdown",
        transactionsTitle = "Trip Expenses",
        noTripTransactions = "No expenses recorded for this trip yet.",
        addDialogTitle = "New Trip",
        editDialogTitle = "Edit Trip",
        tripNameLabel = "Trip Name",
        tripNamePlaceholder = "e.g. Bangkok Weekend, Tokyo 2026",
        tripEmojiLabel = "Icon",
        tripBudgetLabel = "Budget (MYR, Optional)",
        startDateLabel = "Start Date (Optional)",
        endDateLabel = "End Date (Optional)",
        currencyLabel = "Travel Currency",
        exchangeRateLabelFmt = "Rate: 1 %s = ? MYR",
        setActiveSwitchLabel = "Set as active trip",
        enterTripName = "Please enter a trip name",
        invalidDateMsg = "Please use YYYY-MM-DD format for dates",
        invalidRateMsg = "Please enter an exchange rate greater than 0",
        tripSavedToast = "Trip saved",
        tripStartedToastFmt = "Trip Mode active: %s",
        tripEndedToast = "Trip ended",
        deleteTripTitle = "Delete Trip",
        deleteTripConfirmFmt = "Delete \"%s\"? Past ledger transactions will be kept.",
        tripDeletedToast = "Trip deleted"
    )
    "ms" -> TripsCopy(
        pageTitle = "Mod Percutian",
        newTripBtn = "Percutian Baharu",
        activeBannerLabel = "Percutian Aktif",
        activeBannerHint = "Perbelanjaan baharu direkodkan secara automatik ke percutian ini",
        endTripBtn = "Tamat",
        startTripBtn = "Aktifkan",
        activeBadge = "Aktif",
        emptyTitle = "Tiada percutian lagi",
        emptySubtitle = "Cipta buku percutian untuk jejak perbelanjaan, bajet dan tukaran mata wang asing.",
        spentLabel = "Dibelanja",
        totalTripSpendLabel = "Jumlah Belanja Percutian",
        budgetOfFmt = "RM %s / RM %s",
        budgetRemainingFmt = "Baki RM %s",
        budgetOverspentFmt = "Melebihi RM %s",
        noBudgetSet = "Tiada had bajet",
        recordCountFmt = "%d rekod",
        categoryBreakdownTitle = "Pecahan Kategori",
        transactionsTitle = "Perbelanjaan Percutian",
        noTripTransactions = "Belum ada perbelanjaan untuk percutian ini.",
        addDialogTitle = "Percutian Baharu",
        editDialogTitle = "Sunting Percutian",
        tripNameLabel = "Nama Percutian",
        tripNamePlaceholder = "cth. Percutian Bangkok, Tokyo 2026",
        tripEmojiLabel = "Ikon",
        tripBudgetLabel = "Bajet (MYR, Pilihan)",
        startDateLabel = "Tarikh Mula (Pilihan)",
        endDateLabel = "Tarikh Tamat (Pilihan)",
        currencyLabel = "Mata Wang Percutian",
        exchangeRateLabelFmt = "Kadar: 1 %s = ? MYR",
        setActiveSwitchLabel = "Tetapkan sebagai percutian aktif",
        enterTripName = "Sila masukkan nama percutian",
        invalidDateMsg = "Sila gunakan format YYYY-MM-DD untuk tarikh",
        invalidRateMsg = "Sila masukkan kadar tukaran lebih daripada 0",
        tripSavedToast = "Percutian disimpan",
        tripStartedToastFmt = "Mod Percutian aktif: %s",
        tripEndedToast = "Percutian ditamatkan",
        deleteTripTitle = "Padam Percutian",
        deleteTripConfirmFmt = "Padam \"%s\"? Rekod transaksi lepas akan dikekalkan.",
        tripDeletedToast = "Percutian dipadamkan"
    )
    else -> TripsCopy(
        pageTitle = "旅行账本",
        newTripBtn = "新建行程",
        activeBannerLabel = "进行中的行程",
        activeBannerHint = "新记录的支出将自动归入当前行程",
        endTripBtn = "结束行程",
        startTripBtn = "开启行程",
        activeBadge = "进行中",
        emptyTitle = "暂无旅行行程",
        emptySubtitle = "创建专属旅行账本，自动汇总行程花费、预算进度与外币换算。",
        spentLabel = "累计支出",
        totalTripSpendLabel = "行程总支出",
        budgetOfFmt = "已用 RM %s / RM %s",
        budgetRemainingFmt = "剩余 RM %s",
        budgetOverspentFmt = "超支 RM %s",
        noBudgetSet = "未设预算",
        recordCountFmt = "共 %d 笔支出",
        categoryBreakdownTitle = "消费分类占比",
        transactionsTitle = "行程消费明细",
        noTripTransactions = "此行程暂未记录消费支出。",
        addDialogTitle = "新建行程",
        editDialogTitle = "编辑行程",
        tripNameLabel = "行程名称",
        tripNamePlaceholder = "例如：曼谷周末游、东京赏樱",
        tripEmojiLabel = "选择图标",
        tripBudgetLabel = "行程预算 (RM，选填)",
        startDateLabel = "开始日期（选填）",
        endDateLabel = "结束日期（选填）",
        currencyLabel = "消费币种",
        exchangeRateLabelFmt = "参考汇率：1 %s = ? MYR",
        setActiveSwitchLabel = "立即开启此行程",
        enterTripName = "请输入行程名称",
        invalidDateMsg = "日期格式请使用 YYYY-MM-DD",
        invalidRateMsg = "请输入大于 0 的汇率",
        tripSavedToast = "行程已保存",
        tripStartedToastFmt = "已开启行程：%s",
        tripEndedToast = "行程已结束",
        deleteTripTitle = "删除行程",
        deleteTripConfirmFmt = "确定删除「%s」吗？历史账单记录将会保留。",
        tripDeletedToast = "行程已删除"
    )
}

@Composable
fun SharedTripsScreen(
    dataRevision: Int,
    onDataChanged: () -> Unit,
    onBack: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    val currentLang by LocaleStateHolder.language.collectAsState()
    val s = remember(currentLang) { SharedStrings.forLanguage(currentLang) }
    val copy = remember(currentLang) { tripsCopyFor(currentLang) }

    var reloadTick by remember { mutableIntStateOf(0) }
    var trips by remember { mutableStateOf<List<TripRecord>>(emptyList()) }
    var allTransactions by remember { mutableStateOf<List<LocalTransaction>>(emptyList()) }
    var selectedTripId by remember { mutableStateOf<String?>(null) }

    var showEditorDialog by remember { mutableStateOf(false) }
    var editingTrip by remember { mutableStateOf<TripRecord?>(null) }
    var deleteTarget by remember { mutableStateOf<TripRecord?>(null) }

    PlatformBackHandler(enabled = true) {
        if (selectedTripId != null) {
            selectedTripId = null
        } else {
            onBack()
        }
    }

    LaunchedEffect(dataRevision, reloadTick) {
        try {
            val (loadedTrips, loadedTxs) = withContext(Dispatchers.IO) {
                val t = TripModeStore.getAll()
                val txs = AppDatabase.getInstance().localTransactionDao().getAll()
                t to txs
            }
            trips = loadedTrips
            allTransactions = loadedTxs
            if (selectedTripId != null && loadedTrips.none { it.id == selectedTripId }) {
                selectedTripId = null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("SharedTripsScreen load error: ${e.message}")
        }
    }

    val summariesById = remember(trips, allTransactions) {
        trips.associate { trip -> trip.id to TripModeStore.buildSummary(trip, allTransactions) }
    }
    val orderedTrips = remember(trips) {
        trips.sortedWith(compareByDescending<TripRecord> { it.isActive }.thenByDescending { it.createdAt })
    }
    val activeTrip = remember(trips) { trips.firstOrNull { it.isActive } }
    val selectedTrip = remember(trips, selectedTripId) {
        selectedTripId?.let { id -> trips.firstOrNull { it.id == id } }
    }

    Crossfade(
        targetState = selectedTrip,
        animationSpec = tween(SharedMotion.DurationStandard),
        label = "trips_list_detail"
    ) { detailTrip ->
    if (detailTrip != null) {
        val summary = summariesById[detailTrip.id] ?: TripModeStore.buildSummary(detailTrip, allTransactions)
        TripPocketDetailView(
            summary = summary,
            copy = copy,
            currentLang = currentLang,
            onBack = { selectedTripId = null },
            onEdit = {
                editingTrip = detailTrip
                showEditorDialog = true
            },
            onToggleActive = {
                if (detailTrip.isActive) {
                    TripModeStore.setActiveTrip(null)
                    showPlatformToast(copy.tripEndedToast)
                } else {
                    TripModeStore.setActiveTrip(detailTrip.id)
                    showPlatformToast(SharedStrings.format1(copy.tripStartedToastFmt, detailTrip.name))
                }
                reloadTick++
                onDataChanged()
            }
        )
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colorScheme.background)
                .testTag("trips_screen")
        ) {
            // Top bar
            Surface(color = colorScheme.surface, shadowElevation = 0.dp) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("trips_back")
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
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colorScheme.primaryContainer,
                            border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.3f)),
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("trips_add_btn")
                                .clickable {
                                    editingTrip = null
                                    showEditorDialog = true
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
                                    text = copy.newTripBtn,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.primary
                                )
                            }
                        }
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
                // Active trip highlight banner
                if (activeTrip != null) {
                    val activeSummary = summariesById[activeTrip.id]
                    item(key = "active_trip_banner") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { selectedTripId = activeTrip.id },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = extraColors.heroTealContainer),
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
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(text = activeTrip.emoji, fontSize = 22.sp)
                                        Column {
                                            Text(
                                                text = copy.activeBannerLabel,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = extraColors.onHeroTeal.copy(alpha = 0.85f)
                                            )
                                            Text(
                                                text = activeTrip.name,
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = extraColors.onHeroTeal,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = extraColors.onHeroTeal.copy(alpha = 0.18f),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .testTag("trips_end_active_btn")
                                            .clickable {
                                                TripModeStore.setActiveTrip(null)
                                                reloadTick++
                                                onDataChanged()
                                                showPlatformToast(copy.tripEndedToast)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Stop,
                                                contentDescription = null,
                                                tint = extraColors.onHeroTeal,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = copy.endTripBtn,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = extraColors.onHeroTeal
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = copy.activeBannerHint,
                                    fontSize = 12.sp,
                                    color = extraColors.onHeroTeal.copy(alpha = 0.85f)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${copy.spentLabel}: RM ${formatMoney(activeSummary?.totalSpent ?: 0.0)}",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = extraColors.onHeroTeal
                                    )
                                    Text(
                                        text = SharedStrings.format1(
                                            copy.recordCountFmt,
                                            activeSummary?.txCount ?: 0
                                        ),
                                        fontSize = 12.sp,
                                        color = extraColors.onHeroTeal.copy(alpha = 0.9f)
                                    )
                                }
                            }
                        }
                    }
                }

                if (orderedTrips.isEmpty()) {
                    item(key = "trips_empty") {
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
                                    .padding(horizontal = 24.dp, vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FlightTakeoff,
                                        contentDescription = null,
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                                Text(
                                    text = copy.emptyTitle,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.onSurface
                                )
                                Text(
                                    text = copy.emptySubtitle,
                                    fontSize = 13.sp,
                                    color = extraColors.subtleText
                                )
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    onClick = {
                                        editingTrip = null
                                        showEditorDialog = true
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = extraColors.heroTealContainer,
                                        contentColor = extraColors.onHeroTeal
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(copy.newTripBtn, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                } else {
                    items(orderedTrips, key = { it.id }) { trip ->
                        val summary = summariesById[trip.id] ?: TripModeStore.buildSummary(trip, allTransactions)
                        TripListCard(
                            trip = trip,
                            summary = summary,
                            copy = copy,
                            deleteContentDesc = s.delete,
                            onOpenDetail = { selectedTripId = trip.id },
                            onToggleActive = {
                                if (trip.isActive) {
                                    TripModeStore.setActiveTrip(null)
                                    showPlatformToast(copy.tripEndedToast)
                                } else {
                                    TripModeStore.setActiveTrip(trip.id)
                                    showPlatformToast(SharedStrings.format1(copy.tripStartedToastFmt, trip.name))
                                }
                                reloadTick++
                                onDataChanged()
                            },
                            onEdit = {
                                editingTrip = trip
                                showEditorDialog = true
                            },
                            onDelete = { deleteTarget = trip },
                            modifier = Modifier.animateItem()
                        )
                    }
                }

                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
    }

    if (showEditorDialog) {
        TripEditorDialog(
            initialTrip = editingTrip,
            hasOtherActiveTrip = activeTrip != null && activeTrip.id != editingTrip?.id,
            copy = copy,
            cancelLabel = s.cancel,
            saveLabel = s.save,
            onDismiss = { showEditorDialog = false },
            onSave = { tripToSave ->
                TripModeStore.upsert(tripToSave)
                showEditorDialog = false
                reloadTick++
                onDataChanged()
                showPlatformToast(copy.tripSavedToast)
            }
        )
    }

    val pendingDelete = deleteTarget
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = colorScheme.surface,
            titleContentColor = colorScheme.onSurface,
            textContentColor = colorScheme.onSurfaceVariant,
            title = {
                Text(
                    text = copy.deleteTripTitle,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = SharedStrings.format1(copy.deleteTripConfirmFmt, pendingDelete.name),
                    fontSize = 14.sp,
                    color = colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        TripModeStore.delete(pendingDelete.id)
                        if (selectedTripId == pendingDelete.id) {
                            selectedTripId = null
                        }
                        deleteTarget = null
                        reloadTick++
                        onDataChanged()
                        showPlatformToast(copy.tripDeletedToast)
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ExpenseRed,
                        contentColor = extraColors.onHeroTeal
                    )
                ) {
                    Text(s.delete, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}

@Composable
private fun TripListCard(
    trip: TripRecord,
    summary: TripSummary,
    copy: TripsCopy,
    deleteContentDesc: String,
    onOpenDetail: () -> Unit,
    onToggleActive: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    val isOverBudget = trip.budget > 0.0 && summary.totalSpent > trip.budget
    val progressColor = when {
        isOverBudget -> extraColors.expense
        trip.budget > 0.0 && summary.budgetRatio >= 0.8 -> extraColors.warning
        else -> colorScheme.primary
    }
    val dateRangeLabel = formatTripDateRange(trip.startDate, trip.endDate)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { onOpenDetail() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
        border = BorderStroke(
            width = if (trip.isActive) 1.5.dp else 1.dp,
            color = if (trip.isActive) colorScheme.primary else colorScheme.outline
        ),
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
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(if (trip.isActive) colorScheme.primaryContainer else extraColors.pillSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = trip.emoji, fontSize = 20.sp)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = trip.name,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (trip.isActive) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = extraColors.incomeContainer
                            ) {
                                Text(
                                    text = copy.activeBadge,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = extraColors.income,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (trip.currency != "MYR") {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = trip.currency,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    if (dateRangeLabel.isNotBlank()) {
                        Text(
                            text = dateRangeLabel,
                            fontSize = 11.sp,
                            color = extraColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        tint = extraColors.subtleText,
                        modifier = Modifier.size(17.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = deleteContentDesc,
                        tint = extraColors.subtleText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (trip.budget > 0.0) {
                val animatedTripRatio = rememberAnimatedProgress(
                    target = summary.budgetRatio.toFloat(),
                    label = "trip_card_budget_${trip.id}"
                )
                LinearProgressIndicator(
                    progress = { animatedTripRatio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = progressColor,
                    trackColor = colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (trip.budget > 0.0) {
                        SharedStrings.format2(
                            copy.budgetOfFmt,
                            formatMoney(summary.totalSpent),
                            formatMoney(trip.budget)
                        )
                    } else {
                        "${copy.spentLabel}: RM ${formatMoney(summary.totalSpent)}"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = when {
                        trip.budget <= 0.0 -> SharedStrings.format1(copy.recordCountFmt, summary.txCount)
                        isOverBudget -> SharedStrings.format1(
                            copy.budgetOverspentFmt,
                            formatMoney(summary.totalSpent - trip.budget)
                        )
                        else -> SharedStrings.format1(
                            copy.budgetRemainingFmt,
                            formatMoney(summary.remainingBudget)
                        )
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isOverBudget) extraColors.expense else extraColors.subtleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                if (trip.isActive) {
                    OutlinedButton(
                        onClick = onToggleActive,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colorScheme.onSurfaceVariant),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(copy.endTripBtn, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Button(
                        onClick = onToggleActive,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.primaryContainer,
                            contentColor = colorScheme.primary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(copy.startTripBtn, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TripPocketDetailView(
    summary: TripSummary,
    copy: TripsCopy,
    currentLang: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onToggleActive: () -> Unit
) {
    val trip = summary.trip
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    val isOverBudget = trip.budget > 0.0 && summary.totalSpent > trip.budget
    val dateRangeLabel = formatTripDateRange(trip.startDate, trip.endDate)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .testTag("trip_detail_screen")
    ) {
        Surface(color = colorScheme.surface, shadowElevation = 0.dp) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("trip_detail_back")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = colorScheme.onSurface
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${trip.emoji} ${trip.name}",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onEdit) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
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
            // Hero Summary Card
            item(key = "trip_hero") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = extraColors.heroTealContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = copy.totalTripSpendLabel,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = extraColors.onHeroTeal.copy(alpha = 0.85f)
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = extraColors.onHeroTeal.copy(alpha = 0.18f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { onToggleActive() }
                            ) {
                                Text(
                                    text = if (trip.isActive) copy.endTripBtn else copy.startTripBtn,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = extraColors.onHeroTeal,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            text = "RM ${formatMoney(summary.totalSpent)}",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = extraColors.onHeroTeal
                        )

                        if (trip.budget > 0.0) {
                            val animatedDetailRatio = rememberAnimatedProgress(
                                target = summary.budgetRatio.toFloat(),
                                label = "trip_detail_budget_${trip.id}"
                            )
                            LinearProgressIndicator(
                                progress = { animatedDetailRatio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = extraColors.onHeroTeal,
                                trackColor = extraColors.onHeroTeal.copy(alpha = 0.25f),
                                strokeCap = StrokeCap.Round
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = SharedStrings.format2(
                                        copy.budgetOfFmt,
                                        formatMoney(summary.totalSpent),
                                        formatMoney(trip.budget)
                                    ),
                                    fontSize = 12.sp,
                                    color = extraColors.onHeroTeal.copy(alpha = 0.9f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (isOverBudget) {
                                        SharedStrings.format1(
                                            copy.budgetOverspentFmt,
                                            formatMoney(summary.totalSpent - trip.budget)
                                        )
                                    } else {
                                        SharedStrings.format1(
                                            copy.budgetRemainingFmt,
                                            formatMoney(summary.remainingBudget)
                                        )
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = extraColors.onHeroTeal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = SharedStrings.format1(copy.recordCountFmt, summary.txCount),
                                fontSize = 12.sp,
                                color = extraColors.onHeroTeal.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val metaRight = buildList {
                                if (dateRangeLabel.isNotBlank()) add(dateRangeLabel)
                                if (trip.currency != "MYR") add("1 ${trip.currency} ≈ RM ${trip.exchangeRate}")
                            }.joinToString(" · ")
                            if (metaRight.isNotBlank()) {
                                Text(
                                    text = metaRight,
                                    fontSize = 11.sp,
                                    color = extraColors.onHeroTeal.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Category Breakdown Card
            if (summary.categoryBreakdown.isNotEmpty()) {
                item(key = "trip_category_breakdown") {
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
                            Text(
                                text = copy.categoryBreakdownTitle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface
                            )
                            summary.categoryBreakdown.forEach { item ->
                                val pctText = formatMoney(item.ratio * 100.0, decimals = 0, grouping = false)
                                val localizedCat = SharedStrings.localizeCategory(item.category, currentLang)
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        SharedCategoryBadge(
                                            category = item.category,
                                            type = "expense",
                                            size = 30.dp
                                        )
                                        Text(
                                            text = localizedCat,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$pctText%",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = extraColors.subtleText
                                        )
                                        Text(
                                            text = "RM ${formatMoney(item.amount)}",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.onSurface
                                        )
                                    }
                                    val animatedCatRatio = rememberAnimatedProgress(
                                        target = item.ratio.toFloat(),
                                        label = "trip_cat_${item.category}"
                                    )
                                    LinearProgressIndicator(
                                        progress = { animatedCatRatio },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(999.dp)),
                                        color = colorScheme.primary,
                                        trackColor = colorScheme.surfaceVariant,
                                        strokeCap = StrokeCap.Round
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Transactions Section Header
            item(key = "trip_tx_header") {
                Text(
                    text = copy.transactionsTitle,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onBackground,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (summary.transactions.isEmpty()) {
                item(key = "trip_tx_empty") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = colorScheme.surface,
                        border = BorderStroke(1.dp, colorScheme.outline)
                    ) {
                        Text(
                            text = copy.noTripTransactions,
                            fontSize = 13.sp,
                            color = extraColors.subtleText,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 22.dp)
                        )
                    }
                }
            } else {
                items(summary.transactions, key = { it.id }) { tx ->
                    val cleanCat = SharedLedgerEngine.cleanCategoryName(tx.category)
                    val localizedCat = SharedStrings.localizeCategory(cleanCat, currentLang)
                    val dateLabel = if (tx.time.length >= 5) "${tx.date} ${tx.time.take(5)}" else tx.date
                    val subtitle = if (tx.note.isNotBlank()) "${tx.note.trim()} · $dateLabel" else dateLabel

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = colorScheme.surface,
                        border = BorderStroke(1.dp, colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SharedCategoryBadge(
                                category = cleanCat,
                                type = tx.type,
                                size = 38.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = localizedCat,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = subtitle,
                                    fontSize = 12.sp,
                                    color = extraColors.subtleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "-RM ${formatMoney(tx.amount)}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = extraColors.expense
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun TripEditorDialog(
    initialTrip: TripRecord?,
    hasOtherActiveTrip: Boolean,
    copy: TripsCopy,
    cancelLabel: String,
    saveLabel: String,
    onDismiss: () -> Unit,
    onSave: (TripRecord) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colorScheme.primary,
        unfocusedBorderColor = colorScheme.outline,
        focusedLabelColor = colorScheme.primary,
        unfocusedLabelColor = colorScheme.onSurfaceVariant,
        focusedTextColor = colorScheme.onSurface,
        unfocusedTextColor = colorScheme.onSurface,
        cursorColor = colorScheme.primary
    )

    var name by remember(initialTrip) { mutableStateOf(initialTrip?.name ?: "") }
    var emoji by remember(initialTrip) { mutableStateOf(initialTrip?.emoji ?: "✈️") }
    var budgetText by remember(initialTrip) {
        mutableStateOf(
            if (initialTrip != null && initialTrip.budget > 0.0) {
                formatMoney(initialTrip.budget, decimals = 2, grouping = false)
            } else {
                ""
            }
        )
    }
    var startDate by remember(initialTrip) { mutableStateOf(initialTrip?.startDate ?: "") }
    var endDate by remember(initialTrip) { mutableStateOf(initialTrip?.endDate ?: "") }
    var currency by remember(initialTrip) { mutableStateOf(initialTrip?.currency ?: "MYR") }
    var rateText by remember(initialTrip) {
        mutableStateOf(
            if (initialTrip != null && initialTrip.currency != "MYR") {
                initialTrip.exchangeRate.toString()
            } else {
                "1.0"
            }
        )
    }
    var isActive by remember(initialTrip, hasOtherActiveTrip) {
        mutableStateOf(initialTrip?.isActive ?: !hasOtherActiveTrip)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colorScheme.surface,
        titleContentColor = colorScheme.onSurface,
        textContentColor = colorScheme.onSurfaceVariant,
        title = {
            Text(
                text = if (initialTrip == null) copy.addDialogTitle else copy.editDialogTitle,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 32) name = it },
                    label = { Text(copy.tripNameLabel) },
                    placeholder = { Text(copy.tripNamePlaceholder, color = extraColors.subtleText) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = copy.tripEmojiLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = extraColors.subtleText
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TripEmojiOptions.forEach { option ->
                            val selected = emoji == option
                            Surface(
                                shape = CircleShape,
                                color = if (selected) colorScheme.primaryContainer else extraColors.pillSurface,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) colorScheme.primary else colorScheme.outline
                                ),
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable { emoji = option }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(text = option, fontSize = 19.sp)
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = budgetText,
                    onValueChange = { raw ->
                        if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                            budgetText = raw
                        }
                    },
                    label = { Text(copy.tripBudgetLabel) },
                    placeholder = { Text("0.00", color = extraColors.subtleText) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = startDate,
                    onValueChange = { if (it.length <= 10) startDate = it },
                    label = { Text(copy.startDateLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text("YYYY-MM-DD", fontSize = 12.sp, color = extraColors.subtleText) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = endDate,
                    onValueChange = { if (it.length <= 10) endDate = it },
                    label = { Text(copy.endDateLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text("YYYY-MM-DD", fontSize = 12.sp, color = extraColors.subtleText) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = copy.currencyLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = extraColors.subtleText
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TripModeStore.supportedCurrencies.forEach { code ->
                            val selected = currency == code
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) colorScheme.primaryContainer else extraColors.pillSurface,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) colorScheme.primary else colorScheme.outline
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        currency = code
                                        rateText = TripModeStore.defaultExchangeRateToMyr(code).toString()
                                    }
                            ) {
                                Text(
                                    text = code,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) colorScheme.primary else colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                if (currency != "MYR") {
                    OutlinedTextField(
                        value = rateText,
                        onValueChange = { raw ->
                            if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,4}$"))) {
                                rateText = raw
                            }
                        },
                        label = { Text(SharedStrings.format1(copy.exchangeRateLabelFmt, currency)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = copy.setActiveSwitchLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = isActive,
                        onCheckedChange = { isActive = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = extraColors.onHeroTeal,
                            checkedTrackColor = extraColors.heroTealContainer,
                            uncheckedThumbColor = colorScheme.onSurfaceVariant,
                            uncheckedTrackColor = colorScheme.surfaceVariant,
                            uncheckedBorderColor = colorScheme.outline
                        )
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.replace(',', ' ').replace(Regex("\\s+"), " ").trim()
                    if (cleanName.isBlank()) {
                        showPlatformToast(copy.enterTripName)
                        return@Button
                    }
                    val cleanStart = startDate.trim()
                    val cleanEnd = endDate.trim()
                    if (cleanStart.isNotBlank() && runCatching { LocalDate.parse(cleanStart) }.isFailure) {
                        showPlatformToast(copy.invalidDateMsg)
                        return@Button
                    }
                    if (cleanEnd.isNotBlank() && runCatching { LocalDate.parse(cleanEnd) }.isFailure) {
                        showPlatformToast(copy.invalidDateMsg)
                        return@Button
                    }
                    val parsedBudget = budgetText.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                    val parsedRate = if (currency == "MYR") {
                        1.0
                    } else {
                        val r = rateText.trim().toDoubleOrNull()
                        if (r == null || !r.isFinite() || r <= 0.0) {
                            showPlatformToast(copy.invalidRateMsg)
                            return@Button
                        }
                        r
                    }
                    onSave(
                        TripRecord(
                            id = initialTrip?.id ?: "",
                            name = cleanName,
                            emoji = emoji,
                            budget = parsedBudget,
                            startDate = cleanStart,
                            endDate = cleanEnd,
                            currency = currency,
                            exchangeRate = parsedRate,
                            isActive = isActive,
                            createdAt = initialTrip?.createdAt ?: ""
                        )
                    )
                },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extraColors.heroTealContainer,
                    contentColor = extraColors.onHeroTeal
                )
            ) {
                Text(saveLabel, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(cancelLabel, color = colorScheme.onSurfaceVariant)
            }
        }
    )
}

private fun formatTripDateRange(startDate: String, endDate: String): String = when {
    startDate.isNotBlank() && endDate.isNotBlank() -> "$startDate → $endDate"
    startDate.isNotBlank() -> startDate
    endDate.isNotBlank() -> endDate
    else -> ""
}
