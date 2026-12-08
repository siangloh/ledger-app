package com.siangloh.ledger.ui.compose

import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.R
import com.siangloh.ledger.data.AndroidTrip
import com.siangloh.ledger.data.AndroidTripStore
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.entities.LocalTransaction
import com.siangloh.ledger.ui.compose.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

private const val TRIPS_SCREEN_TAG = "TripsScreen"

private val TRIP_EMOJI_OPTIONS = listOf("✈️", "🏖️", "🏔️", "🍜", "🚗", "🛍️")

private data class TripStats(
    val totalSpent: Double,
    val transactions: List<LocalTransaction>,
    val categoryBreakdown: List<TripCategorySlice>
)

private data class TripCategorySlice(
    val category: String,
    val amount: Double,
    val ratio: Float,
    val count: Int
)

private fun computeTripStats(
    trip: AndroidTrip,
    allTransactions: List<LocalTransaction>
): TripStats {
    val matched = allTransactions
        .filter { tx ->
            tx.type == "expense" &&
                AndroidTripStore.extractTripName(tx.tags)?.equals(trip.name, ignoreCase = true) == true
        }
        .sortedWith(compareByDescending<LocalTransaction> { it.date }.thenByDescending { it.id })

    val total = matched.sumOf { it.amount }
    val catTotals = LinkedHashMap<String, Pair<Double, Int>>()
    for (tx in matched) {
        val cleanCat = CategoryUiHelper.cleanCategoryName(tx.category)
        val prev = catTotals[cleanCat]
        catTotals[cleanCat] = if (prev == null) {
            tx.amount to 1
        } else {
            (prev.first + tx.amount) to (prev.second + 1)
        }
    }

    val breakdown = catTotals.entries
        .sortedByDescending { it.value.first }
        .map { (cat, pair) ->
            TripCategorySlice(
                category = cat,
                amount = pair.first,
                ratio = if (total > 0.0) (pair.first / total).toFloat().coerceIn(0f, 1f) else 0f,
                count = pair.second
            )
        }

    return TripStats(
        totalSpent = total,
        transactions = matched,
        categoryBreakdown = breakdown
    )
}

private fun formatTripDateRange(startDate: String, endDate: String): String {
    val start = startDate.trim()
    val end = endDate.trim()
    return when {
        start.isNotEmpty() && end.isNotEmpty() -> "$start ~ $end"
        start.isNotEmpty() -> start
        end.isNotEmpty() -> end
        else -> ""
    }
}

private fun formatRateTrimmed(rate: Double): String {
    val formatted = String.format(Locale.US, "%.4f", rate)
    return formatted.trimEnd('0').trimEnd('.')
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripsScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ledgerColors = LocalLedgerColors.current

    var trips by remember { mutableStateOf<List<AndroidTrip>>(emptyList()) }
    var allTransactions by remember { mutableStateOf<List<LocalTransaction>>(emptyList()) }
    var selectedTripId by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingTrip by remember { mutableStateOf<AndroidTrip?>(null) }
    var deletingTrip by remember { mutableStateOf<AndroidTrip?>(null) }

    suspend fun reloadData() {
        val loaded = withContext(Dispatchers.IO) {
            val loadedTrips = AndroidTripStore.getTrips(context)
            val loadedTxs = try {
                AppDatabase.getInstance(context).localTransactionDao().getAll()
            } catch (e: Exception) {
                Log.w(TRIPS_SCREEN_TAG, "Failed to load transactions for trips: ${e.message}", e)
                emptyList()
            }
            loadedTrips to loadedTxs
        }
        trips = loaded.first
        allTransactions = loaded.second
    }

    LaunchedEffect(Unit) {
        reloadData()
    }

    val selectedTrip = remember(trips, selectedTripId) {
        selectedTripId?.let { id -> trips.firstOrNull { it.id == id } }
    }
    val activeTrip = remember(trips) {
        trips.firstOrNull { it.isActive }
    }
    val statsByTripId = remember(trips, allTransactions) {
        trips.associate { trip -> trip.id to computeTripStats(trip, allTransactions) }
    }

    BackHandler {
        if (selectedTrip != null) {
            selectedTripId = null
        } else {
            onBack()
        }
    }

    if (selectedTrip != null) {
        val stats = statsByTripId[selectedTrip.id] ?: TripStats(0.0, emptyList(), emptyList())
        TripPocketDetailView(
            trip = selectedTrip,
            stats = stats,
            onBack = { selectedTripId = null },
            onEdit = { editingTrip = selectedTrip },
            onToggleActive = {
                scope.launch {
                    val nextActiveId = if (selectedTrip.isActive) null else selectedTrip.id
                    trips = withContext(Dispatchers.IO) {
                        AndroidTripStore.setActiveTrip(context, nextActiveId)
                    }
                    val toastMsg = if (nextActiveId == null) {
                        context.getString(R.string.trip_ended_toast)
                    } else {
                        context.getString(R.string.trip_activated_toast_fmt, selectedTrip.name)
                    }
                    Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                }
            }
        )
    } else {
        Scaffold(
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.trip_mode_title),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.common_back),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = { showAddDialog = true }) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = stringResource(R.string.trip_add_btn),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            },
            floatingActionButton = {
                FloatingActionButton(
                    onClick = { showAddDialog = true },
                    containerColor = ledgerColors.brandSolid,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.trip_add_btn)
                    )
                }
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { paddingValues ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 14.dp, bottom = 84.dp)
            ) {
                if (activeTrip != null) {
                    val activeStats = statsByTripId[activeTrip.id] ?: TripStats(0.0, emptyList(), emptyList())
                    item(key = "active_banner") {
                        ActiveTripBanner(
                            trip = activeTrip,
                            totalSpent = activeStats.totalSpent,
                            recordCount = activeStats.transactions.size,
                            onOpen = { selectedTripId = activeTrip.id },
                            onEndTrip = {
                                scope.launch {
                                    trips = withContext(Dispatchers.IO) {
                                        AndroidTripStore.setActiveTrip(context, null)
                                    }
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.trip_ended_toast),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                    }
                }

                if (trips.isEmpty()) {
                    item(key = "empty_state") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(56.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.FlightTakeoff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = stringResource(R.string.trip_empty_title),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.trip_empty_desc),
                                    fontSize = 13.sp,
                                    color = ledgerColors.textMuted,
                                    lineHeight = 19.sp
                                )
                                Spacer(modifier = Modifier.height(18.dp))
                                Button(
                                    onClick = { showAddDialog = true },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ledgerColors.brandSolid,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.trip_add_first_btn),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                } else {
                    items(trips, key = { it.id }) { trip ->
                        val stats = statsByTripId[trip.id] ?: TripStats(0.0, emptyList(), emptyList())
                        TripListCard(
                            trip = trip,
                            totalSpent = stats.totalSpent,
                            recordCount = stats.transactions.size,
                            onClick = { selectedTripId = trip.id },
                            onToggleActive = {
                                scope.launch {
                                    val nextActiveId = if (trip.isActive) null else trip.id
                                    trips = withContext(Dispatchers.IO) {
                                        AndroidTripStore.setActiveTrip(context, nextActiveId)
                                    }
                                    val toastMsg = if (nextActiveId == null) {
                                        context.getString(R.string.trip_ended_toast)
                                    } else {
                                        context.getString(R.string.trip_activated_toast_fmt, trip.name)
                                    }
                                    Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            onEdit = { editingTrip = trip },
                            onDelete = { deletingTrip = trip }
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        TripEditorDialog(
            initialTrip = null,
            defaultSetActive = activeTrip == null,
            onDismiss = { showAddDialog = false },
            onSave = { newTrip ->
                scope.launch {
                    trips = withContext(Dispatchers.IO) {
                        AndroidTripStore.upsertTrip(context, newTrip)
                    }
                    showAddDialog = false
                    Toast.makeText(
                        context,
                        context.getString(R.string.trip_saved_toast),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    editingTrip?.let { target ->
        TripEditorDialog(
            initialTrip = target,
            defaultSetActive = target.isActive,
            onDismiss = { editingTrip = null },
            onSave = { updatedTrip ->
                scope.launch {
                    val (updatedTrips, updatedTxs) = withContext(Dispatchers.IO) {
                        val savedTrips = AndroidTripStore.upsertTrip(context, updatedTrip)
                        val savedTrip = savedTrips.firstOrNull { it.id == updatedTrip.id }
                        val oldName = target.name.trim()
                        val newName = (savedTrip?.name ?: updatedTrip.name).trim()
                        val dao = AppDatabase.getInstance(context).localTransactionDao()
                        val currentTxs = try {
                            dao.getAll()
                        } catch (e: Exception) {
                            Log.w(TRIPS_SCREEN_TAG, "Failed to read transactions for trip rename migration: ${e.message}", e)
                            emptyList()
                        }
                        val migratedTxs = if (oldName.isNotEmpty() && newName.isNotEmpty() && oldName != newName) {
                            val nowMs = System.currentTimeMillis()
                            currentTxs.map { tx ->
                                val matchedTripName = AndroidTripStore.extractTripName(tx.tags)
                                if (matchedTripName != null && matchedTripName.equals(oldName, ignoreCase = true)) {
                                    val newTags = AndroidTripStore.withTripTag(tx.tags, newName)
                                    val updatedTx = tx.copy(tags = newTags, updatedAt = nowMs)
                                    try {
                                        dao.update(updatedTx)
                                        updatedTx
                                    } catch (e: Exception) {
                                        Log.w(TRIPS_SCREEN_TAG, "Failed to migrate trip tag for tx ${tx.id}: ${e.message}", e)
                                        tx
                                    }
                                } else {
                                    tx
                                }
                            }
                        } else {
                            currentTxs
                        }
                        savedTrips to migratedTxs
                    }
                    trips = updatedTrips
                    allTransactions = updatedTxs
                    editingTrip = null
                    Toast.makeText(
                        context,
                        context.getString(R.string.trip_saved_toast),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    deletingTrip?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingTrip = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.trip_delete_title),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.trip_delete_msg_fmt, target.name),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            trips = withContext(Dispatchers.IO) {
                                AndroidTripStore.deleteTrip(context, target.id)
                            }
                            if (selectedTripId == target.id) {
                                selectedTripId = null
                            }
                            deletingTrip = null
                            Toast.makeText(
                                context,
                                context.getString(R.string.trip_deleted_toast),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ledgerColors.expense,
                        contentColor = Color.White
                    )
                ) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingTrip = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

@Composable
private fun ActiveTripBanner(
    trip: AndroidTrip,
    totalSpent: Double,
    recordCount: Int,
    onOpen: () -> Unit,
    onEndTrip: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { onOpen() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = ledgerColors.brandSolid)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.White.copy(alpha = 0.18f)
                ) {
                    Text(
                        text = stringResource(R.string.trip_active_banner_label),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                OutlinedButton(
                    onClick = onEndTrip,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.StopCircle,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.trip_end_btn),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "${trip.emoji} ${trip.name}",
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = "RM ${String.format(Locale.US, "%,.2f", totalSpent)}",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
                val countLabel = if (recordCount == 1) {
                    stringResource(R.string.trip_record_count_one_fmt, recordCount)
                } else {
                    stringResource(R.string.trip_record_count_fmt, recordCount)
                }
                Text(
                    text = countLabel,
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }
        }
    }
}

@Composable
private fun TripListCard(
    trip: AndroidTrip,
    totalSpent: Double,
    recordCount: Int,
    onClick: () -> Unit,
    onToggleActive: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val ledgerColors = LocalLedgerColors.current
    val dateRange = remember(trip.startDate, trip.endDate) {
        formatTripDateRange(trip.startDate, trip.endDate)
    }
    val hasBudget = trip.budget > 0.0
    val progress = if (hasBudget) (totalSpent / trip.budget).toFloat().coerceIn(0f, 1f) else 0f
    val isOverBudget = hasBudget && totalSpent > trip.budget
    val barColor = when {
        isOverBudget -> ledgerColors.expense
        hasBudget && progress >= 0.8f -> ledgerColors.warning
        else -> ledgerColors.brandSolid
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (trip.isActive) 1.5.dp else 1.dp,
            color = if (trip.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(text = trip.emoji, fontSize = 20.sp)
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = trip.name,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (trip.isActive) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = ledgerColors.incomeBg,
                                    border = BorderStroke(0.6.dp, ledgerColors.incomeBorder)
                                ) {
                                    Text(
                                        text = stringResource(R.string.trip_active_badge),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ledgerColors.income,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        if (dateRange.isNotEmpty() || trip.currency != "MYR") {
                            Spacer(modifier = Modifier.height(3.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (dateRange.isNotEmpty()) {
                                    Text(
                                        text = dateRange,
                                        fontSize = 11.5.sp,
                                        color = ledgerColors.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                }
                                if (trip.currency != "MYR") {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = ledgerColors.infoBg,
                                        border = BorderStroke(0.6.dp, ledgerColors.infoBorder)
                                    ) {
                                        Text(
                                            text = "${trip.currency} · 1=${formatRateTrimmed(trip.exchangeRate)}",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = ledgerColors.info,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = "RM ${String.format(Locale.US, "%,.2f", totalSpent)}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val countLabel = if (recordCount == 1) {
                    stringResource(R.string.trip_record_count_one_fmt, recordCount)
                } else {
                    stringResource(R.string.trip_record_count_fmt, recordCount)
                }
                Text(
                    text = countLabel,
                    fontSize = 12.sp,
                    color = ledgerColors.textMuted
                )
            }

            if (hasBudget) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = barColor,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Spacer(modifier = Modifier.height(5.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(
                            R.string.trip_budget_progress_fmt,
                            String.format(Locale.US, "%,.2f", trip.budget)
                        ),
                        fontSize = 11.5.sp,
                        color = ledgerColors.textMuted
                    )
                    val diff = trip.budget - totalSpent
                    Text(
                        text = if (diff >= 0.0) {
                            stringResource(
                                R.string.trip_budget_remaining_fmt,
                                String.format(Locale.US, "%,.2f", diff)
                            )
                        } else {
                            stringResource(
                                R.string.trip_budget_over_fmt,
                                String.format(Locale.US, "%,.2f", abs(diff))
                            )
                        },
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (diff >= 0.0) ledgerColors.textMuted else ledgerColors.expense
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onToggleActive,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (trip.isActive) ledgerColors.warningBorder else MaterialTheme.colorScheme.primary
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (trip.isActive) ledgerColors.warning else MaterialTheme.colorScheme.primary
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = if (trip.isActive) Icons.Rounded.StopCircle else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(
                            if (trip.isActive) R.string.trip_end_btn else R.string.trip_activate_btn
                        ),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.common_edit),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = stringResource(R.string.common_delete),
                            tint = ledgerColors.expense,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripPocketDetailView(
    trip: AndroidTrip,
    stats: TripStats,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onToggleActive: () -> Unit
) {
    val context = LocalContext.current
    val ledgerColors = LocalLedgerColors.current
    val dateRange = remember(trip.startDate, trip.endDate) {
        formatTripDateRange(trip.startDate, trip.endDate)
    }
    val hasBudget = trip.budget > 0.0
    val budgetProgress = if (hasBudget) (stats.totalSpent / trip.budget).toFloat().coerceIn(0f, 1f) else 0f

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = "${trip.emoji} ${trip.name}",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.common_back),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = onEdit) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = stringResource(R.string.common_edit),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp)
        ) {
            // Hero Summary Card
            item(key = "hero") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = ledgerColors.brandSolid)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.trip_total_spend_label),
                                fontSize = 13.sp,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                            val countText = if (stats.transactions.size == 1) {
                                stringResource(R.string.trip_record_count_one_fmt, stats.transactions.size)
                            } else {
                                stringResource(R.string.trip_record_count_fmt, stats.transactions.size)
                            }
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Color.White.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = countText,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "RM ${String.format(Locale.US, "%,.2f", stats.totalSpent)}",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )

                        if (trip.currency != "MYR" && trip.exchangeRate > 0.0) {
                            val foreignApprox = stats.totalSpent / trip.exchangeRate
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "≈ ${trip.currency} ${String.format(Locale.US, "%,.2f", foreignApprox)}  (1 ${trip.currency} = RM ${formatRateTrimmed(trip.exchangeRate)})",
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }

                        if (dateRange.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = dateRange,
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.8f)
                            )
                        }

                        if (hasBudget) {
                            Spacer(modifier = Modifier.height(12.dp))
                            LinearProgressIndicator(
                                progress = { budgetProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = Color.White,
                                trackColor = Color.White.copy(alpha = 0.25f)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.trip_budget_progress_fmt,
                                        String.format(Locale.US, "%,.2f", trip.budget)
                                    ),
                                    fontSize = 12.sp,
                                    color = Color.White.copy(alpha = 0.88f)
                                )
                                val diff = trip.budget - stats.totalSpent
                                Text(
                                    text = if (diff >= 0.0) {
                                        stringResource(
                                            R.string.trip_budget_remaining_fmt,
                                            String.format(Locale.US, "%,.2f", diff)
                                        )
                                    } else {
                                        stringResource(
                                            R.string.trip_budget_over_fmt,
                                            String.format(Locale.US, "%,.2f", abs(diff))
                                        )
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onToggleActive,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(
                                imageVector = if (trip.isActive) Icons.Rounded.StopCircle else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = stringResource(
                                    if (trip.isActive) R.string.trip_end_btn else R.string.trip_activate_btn
                                ),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Category Breakdown Card
            if (stats.categoryBreakdown.isNotEmpty()) {
                item(key = "category_breakdown") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.trip_category_breakdown_title),
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            stats.categoryBreakdown.forEach { slice ->
                                val localizedName = CategoryUiHelper.getLocalizedCategoryName(context, slice.category)
                                val sliceColor = CategoryUiHelper.getCategoryColor(slice.category, isDark = ledgerColors.isDark)
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                            CategoryIconBadge(
                                                category = slice.category,
                                                type = "expense",
                                                size = 30.dp,
                                                iconSize = 16.dp
                                            )
                                            Text(
                                                text = localizedName,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = "RM ${String.format(Locale.US, "%,.2f", slice.amount)}",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = String.format(Locale.US, "%.0f%%", slice.ratio * 100f),
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = ledgerColors.textMuted
                                            )
                                        }
                                    }
                                    LinearProgressIndicator(
                                        progress = { slice.ratio },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp)),
                                        color = sliceColor,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Trip Expenses List Header
            item(key = "tx_header") {
                Text(
                    text = stringResource(R.string.trip_transactions_title),
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (stats.transactions.isEmpty()) {
                item(key = "tx_empty") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = stringResource(R.string.trip_transactions_empty),
                            fontSize = 13.sp,
                            color = ledgerColors.textMuted,
                            lineHeight = 19.sp,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(stats.transactions, key = { it.id }) { tx ->
                    val localizedCat = remember(tx.category, context) {
                        CategoryUiHelper.getLocalizedCategoryName(context, tx.category)
                    }
                    val localizedNote = remember(tx.note, context) {
                        CategoryUiHelper.getLocalizedNote(context, tx.note)
                    }
                    val titleText = localizedNote.ifBlank { localizedCat }.replace('\n', ' ').trim()

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CategoryIconBadge(
                                category = tx.category,
                                type = tx.type,
                                size = 38.dp,
                                iconSize = 19.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = titleText,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "$localizedCat · ${tx.date}",
                                    fontSize = 11.5.sp,
                                    color = ledgerColors.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "-RM ${String.format(Locale.US, "%.2f", tx.amount)}",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TripEditorDialog(
    initialTrip: AndroidTrip?,
    defaultSetActive: Boolean,
    onDismiss: () -> Unit,
    onSave: (AndroidTrip) -> Unit
) {
    val context = LocalContext.current
    val ledgerColors = LocalLedgerColors.current

    var name by remember { mutableStateOf(initialTrip?.name ?: "") }
    var emoji by remember { mutableStateOf(initialTrip?.emoji ?: "✈️") }
    var budgetText by remember {
        mutableStateOf(
            if (initialTrip != null && initialTrip.budget > 0.0) {
                String.format(Locale.US, "%.2f", initialTrip.budget)
            } else {
                ""
            }
        )
    }
    var startDate by remember { mutableStateOf(initialTrip?.startDate ?: "") }
    var endDate by remember { mutableStateOf(initialTrip?.endDate ?: "") }
    var currency by remember { mutableStateOf(initialTrip?.currency ?: "MYR") }
    var exchangeRateText by remember {
        mutableStateOf(
            if (initialTrip != null && initialTrip.currency != "MYR") {
                formatRateTrimmed(initialTrip.exchangeRate)
            } else {
                "1.0"
            }
        )
    }
    var setActive by remember { mutableStateOf(initialTrip?.isActive ?: defaultSetActive) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(
                    if (initialTrip == null) R.string.trip_dialog_add_title else R.string.trip_dialog_edit_title
                ),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Emoji Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TRIP_EMOJI_OPTIONS.forEach { option ->
                        val selected = emoji == option
                        Surface(
                            shape = CircleShape,
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .clickable { emoji = option }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(text = option, fontSize = 19.sp)
                            }
                        }
                    }
                }

                // Trip Name
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.trip_name_label), fontSize = 12.sp) },
                    placeholder = { Text(stringResource(R.string.trip_name_placeholder), fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ledgerInputColors()
                )

                // Optional Budget
                OutlinedTextField(
                    value = budgetText,
                    onValueChange = { input ->
                        if (input.isEmpty() || input.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                            budgetText = input
                        }
                    },
                    label = { Text(stringResource(R.string.trip_budget_label), fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ledgerInputColors()
                )

                // Optional Start / End Dates
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = startDate,
                        onValueChange = { startDate = it },
                        label = { Text(stringResource(R.string.trip_start_date_label), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text(stringResource(R.string.trip_date_placeholder), fontSize = 11.5.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        colors = ledgerInputColors()
                    )
                    OutlinedTextField(
                        value = endDate,
                        onValueChange = { endDate = it },
                        label = { Text(stringResource(R.string.trip_end_date_label), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text(stringResource(R.string.trip_date_placeholder), fontSize = 11.5.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        colors = ledgerInputColors()
                    )
                }

                // Currency Chips
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.trip_currency_label),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AndroidTripStore.SUPPORTED_CURRENCIES.forEach { code ->
                            val selected = currency == code
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) ledgerColors.brandSolid else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) ledgerColors.brandSolid else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (currency != code) {
                                            currency = code
                                            exchangeRateText = formatRateTrimmed(
                                                AndroidTripStore.defaultRateForCurrency(code)
                                            )
                                        }
                                    }
                            ) {
                                Text(
                                    text = code,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // Editable Exchange Rate when currency != MYR
                if (currency != "MYR") {
                    OutlinedTextField(
                        value = exchangeRateText,
                        onValueChange = { input ->
                            if (input.isEmpty() || input.matches(Regex("^\\d*\\.?\\d{0,6}$"))) {
                                exchangeRateText = input
                            }
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.trip_exchange_rate_label_fmt, currency),
                                fontSize = 12.sp
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ledgerInputColors()
                    )
                }

                // Set as active switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.trip_set_active_label),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = setActive,
                        onCheckedChange = { setActive = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = ledgerColors.brandSolid,
                            uncheckedThumbColor = MaterialTheme.colorScheme.surface,
                            uncheckedTrackColor = MaterialTheme.colorScheme.outline
                        )
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim()
                    if (cleanName.isEmpty()) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.trip_invalid_name),
                            Toast.LENGTH_SHORT
                        ).show()
                        return@Button
                    }
                    val parsedBudget = budgetText.trim().toDoubleOrNull()?.takeIf { it >= 0.0 } ?: 0.0
                    val parsedRate = if (currency == "MYR") {
                        1.0
                    } else {
                        exchangeRateText.trim().toDoubleOrNull() ?: 0.0
                    }
                    if (currency != "MYR" && parsedRate <= 0.0) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.trip_invalid_rate),
                            Toast.LENGTH_SHORT
                        ).show()
                        return@Button
                    }
                    onSave(
                        AndroidTrip(
                            id = initialTrip?.id ?: UUID.randomUUID().toString(),
                            name = cleanName,
                            emoji = emoji,
                            budget = parsedBudget,
                            startDate = startDate.trim(),
                            endDate = endDate.trim(),
                            currency = currency,
                            exchangeRate = parsedRate,
                            isActive = setActive
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = ledgerColors.brandSolid,
                    contentColor = Color.White
                )
            ) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}
