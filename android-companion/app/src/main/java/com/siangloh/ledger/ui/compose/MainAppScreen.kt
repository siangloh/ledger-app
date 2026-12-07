package com.siangloh.ledger.ui.compose

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.siangloh.ledger.R
import com.siangloh.ledger.ui.compose.theme.*

data class NavItem(
    val title: String,
    val icon: ImageVector,
    val isPrimaryAction: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(
    initialTab: Int = 0,
    openCashflowToken: Int = 0,
    openSplitBillToken: Int = 0,
    onScanReceipt: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onLogout: () -> Unit = {},
    onOpenWebUrl: (String) -> Unit = {}
) {
    var selectedTab by rememberSaveable {
        mutableIntStateOf(
            when {
                openCashflowToken > 0 -> 3
                openSplitBillToken > 0 -> 2
                else -> initialTab
            }
        )
    }
    var lastHandledCashflowToken by rememberSaveable { mutableIntStateOf(openCashflowToken) }
    var lastHandledSplitBillToken by rememberSaveable { mutableIntStateOf(openSplitBillToken) }
    val currentMonthStr = remember { java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).format(java.util.Date()) }
    var cashflowMonth by rememberSaveable { mutableStateOf(currentMonthStr) }
    var cashflowStartDate by rememberSaveable { mutableStateOf<String?>(null) }
    var cashflowEndDate by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(openCashflowToken) {
        if (openCashflowToken > lastHandledCashflowToken) {
            lastHandledCashflowToken = openCashflowToken
            cashflowMonth = currentMonthStr
            cashflowStartDate = null
            cashflowEndDate = null
            selectedTab = 3
        }
    }

    LaunchedEffect(openSplitBillToken) {
        if (openSplitBillToken > lastHandledSplitBillToken) {
            lastHandledSplitBillToken = openSplitBillToken
            selectedTab = 2
        }
    }
    var cashflowRevision by remember { mutableIntStateOf(0) }
    var overviewRevision by remember { mutableIntStateOf(0) }
    var showBudgetDialog by rememberSaveable { mutableStateOf(false) }
    val saveableStateHolder = rememberSaveableStateHolder()

    BackHandler(enabled = selectedTab != 0) { selectedTab = 0 }

    val navItems = listOf(
        NavItem(stringResource(R.string.nav_overview), Icons.Default.Dashboard),
        NavItem(stringResource(R.string.nav_records), Icons.AutoMirrored.Filled.ReceiptLong),
        NavItem(stringResource(R.string.nav_add), Icons.Default.AddCircle, isPrimaryAction = true),
        NavItem(stringResource(R.string.nav_analytics), Icons.Default.BarChart),
        NavItem(stringResource(R.string.nav_more), Icons.Default.Widgets)
    )

    Scaffold(
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline
                )
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    tonalElevation = 0.dp
                ) {
                    navItems.forEachIndexed { index, item ->
                        val isSelected = selectedTab == index

                        NavigationBarItem(
                            selected = isSelected,
                            onClick = {
                                if (index == 0 && selectedTab != 0) {
                                    overviewRevision++
                                }
                                if (index == 3 && selectedTab != 3) {
                                    cashflowRevision++
                                }
                                selectedTab = index
                            },
                            icon = {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.title,
                                    modifier = Modifier.size(24.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = item.title,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = paddingValues.calculateBottomPadding())
                .clipToBounds()
        ) {
            AnimatedContent(
                targetState = selectedTab,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val forward = targetState > initialState
                    (slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { if (forward) it else -it } +
                        fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { if (forward) -it / 4 else it / 4 } +
                            fadeOut(tween(180)))
                },
                label = "mainPageSlide"
            ) { page ->
                saveableStateHolder.SaveableStateProvider(page) {
                    when (page) {
                        0 -> {
                            OverviewScreen(
                                showBottomBar = false,
                                isActive = (selectedTab == 0),
                                overviewRevision = overviewRevision,
                                onNavigateToRecords = { selectedTab = 1 },
                                onNavigateToAdd = { selectedTab = 2 },
                                onScanReceipt = onScanReceipt,
                                onOpenSettings = onOpenSettings
                            )
                        }
                        1 -> {
                            RecordsScreen(
                                onNavigateToAdd = { selectedTab = 2 }
                            )
                        }
                        2 -> {
                            AddTransactionScreen(
                                openSplitBillToken = openSplitBillToken,
                                onFinished = {
                                    selectedTab = 1
                                }
                            )
                        }
                        3 -> {
                            key(cashflowMonth, cashflowStartDate, cashflowEndDate) {
                                CashflowAnalysisScreen(
                                    initialMonth = cashflowMonth,
                                    initialStartDate = cashflowStartDate,
                                    initialEndDate = cashflowEndDate,
                                    showBackButton = false,
                                    onBack = { selectedTab = 0 }
                                )
                            }
                        }
                        4 -> {
                            MoreToolsScreen(
                                onScanReceipt = onScanReceipt,
                                onNavigateToAdd = { selectedTab = 2 },
                                onOpenSettings = onOpenSettings,
                                onLogout = onLogout,
                                onOpenWebUrl = onOpenWebUrl
                            )
                        }
                    }
                }
            }
            if (showBudgetDialog) {
                BudgetManagementDialog(
                    onDismiss = {
                        showBudgetDialog = false
                        overviewRevision++
                    }
                )
            }
        }
    }
}
