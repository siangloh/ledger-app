package com.siangloh.ledger.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.core.format.todayDateString
import com.siangloh.ledger.core.prefs.PlatformPrefs
import com.siangloh.ledger.data.RecurringBillStore
import com.siangloh.ledger.data.SharedLedgerEngine
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.PlatformToastBus
import com.siangloh.ledger.platform.SharedDeepLinkBus
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedAppLockOverlay
import com.siangloh.ledger.ui.components.SharedMotion
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.screens.SharedAddTab
import com.siangloh.ledger.ui.screens.SharedAnalyticsAccountsTab
import com.siangloh.ledger.ui.screens.SharedMoreTab
import com.siangloh.ledger.ui.screens.SharedOverviewTab
import com.siangloh.ledger.ui.screens.SharedRecordsTab
import com.siangloh.ledger.ui.theme.LedgerSharedTheme
import com.siangloh.ledger.ui.theme.LocalLedgerExtraColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

private const val SECURITY_PREFS_NAME = "ledger_security_prefs"
private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"

private enum class SharedToastKind {
    SUCCESS,
    ERROR,
    INFO
}

private data class SharedToastStyle(
    val icon: ImageVector,
    val accentColor: Color,
    val badgeContainer: Color,
    val borderColor: Color
)

private val TOAST_ERROR_KEYWORDS = listOf(
    "失败", "错误", "无效", "无法",
    "fail", "error", "invalid",
    "gagal", "ralat", "❌"
)

private val TOAST_SUCCESS_KEYWORDS = listOf(
    "成功", "已保存", "已更新", "已删除", "已恢复", "已同步", "已记录", "已存入", "已动用",
    "已核对", "已为",
    "saved", "updated", "deleted", "restored", "synced", "recorded", "added tag",
    "berjaya", "dipulihkan", "dikemas kini", "dipadamkan", "disegerakkan",
    "✓", "✅"
)

private fun classifySharedToast(message: String): SharedToastKind {
    val lower = message.lowercase()
    return when {
        TOAST_ERROR_KEYWORDS.any { lower.contains(it) } -> SharedToastKind.ERROR
        TOAST_SUCCESS_KEYWORDS.any { lower.contains(it) } -> SharedToastKind.SUCCESS
        else -> SharedToastKind.INFO
    }
}

private fun cleanSharedToastMessage(message: String): String {
    val stripped = message
        .trimStart()
        .removePrefix("✓ ")
        .removePrefix("✅ ")
        .removePrefix("❌ ")
        .removePrefix("✓")
        .removePrefix("✅")
        .removePrefix("❌")
        .trim()
    return stripped.ifEmpty { message.trim() }
}

private data class SharedNavTab(
    val index: Int,
    val icon: ImageVector,
    val labelZh: String,
    val labelEn: String,
    val labelMs: String
) {
    fun label(lang: String): String = when (lang) {
        "en" -> labelEn
        "ms" -> labelMs
        else -> labelZh
    }
}

private val SHARED_NAV_TABS = listOf(
    SharedNavTab(0, Icons.Rounded.Home, "概览", "Overview", "Ringkasan"),
    SharedNavTab(1, Icons.AutoMirrored.Rounded.ReceiptLong, "账单", "Records", "Rekod"),
    SharedNavTab(2, Icons.Rounded.AddCircle, "记账", "Add", "Catat"),
    SharedNavTab(3, Icons.Rounded.PieChart, "分析", "Analytics", "Analisis"),
    SharedNavTab(4, Icons.Rounded.Tune, "更多", "More", "Lagi")
)

@Composable
fun LedgerSharedApp(runUiSmokeTest: Boolean = false) {
    LedgerSharedTheme {
        var selectedTab by rememberSaveable { mutableIntStateOf(0) }
        var dataRevision by remember { mutableIntStateOf(0) }
        var smartPasteTrigger by remember { mutableIntStateOf(0) }
        var isLocked by remember {
            mutableStateOf(
                runCatching {
                    PlatformPrefs(SECURITY_PREFS_NAME).getBoolean(KEY_APP_LOCK_ENABLED, false)
                }.onFailure {
                    println("LedgerSharedApp read app lock failed: ${it.message}")
                }.getOrDefault(false)
            )
        }
        val currentLang by LocaleStateHolder.language.collectAsState()
        val snackbarHostState = remember { SnackbarHostState() }

        LaunchedEffect(Unit) {
            val posted = runCatching {
                SharedLedgerEngine.initDefaultsIfNeeded()
                RecurringBillStore.processDueBills(todayDateString())
            }.onFailure {
                println("LedgerSharedApp startup init/recurring failed: ${it.message}")
            }.getOrDefault(0)
            dataRevision++
            if (posted > 0) {
                val strings = SharedStrings.forLanguage(LocaleStateHolder.language.value)
                showPlatformToast(SharedStrings.format1(strings.recurringAutoPostedFmt, posted))
            }
        }

        LaunchedEffect(Unit) {
            SharedLedgerEngine.dataChangeEvents.collect {
                dataRevision++
            }
        }

        LaunchedEffect(isLocked) {
            if (isLocked) return@LaunchedEffect
            SharedDeepLinkBus.pendingRoute
                .filterNotNull()
                .collect {
                    val route = SharedDeepLinkBus.consume() ?: return@collect
                    when (route.lowercase()) {
                        "add" -> selectedTab = 2
                        "smart-paste" -> {
                            selectedTab = 2
                            smartPasteTrigger++
                        }
                    }
                }
        }

        if (runUiSmokeTest) {
            LaunchedEffect(Unit) {
                delay(700)
                selectedTab = 1
                delay(600)
                selectedTab = 2
                delay(600)
                selectedTab = 3
                delay(600)
                selectedTab = 4
                delay(600)
                LocaleStateHolder.setLanguage("en")
                showPlatformToast("Language switched to English")
                delay(700)
                LocaleStateHolder.setLanguage("ms")
                showPlatformToast("Bahasa ditukar ke Melayu")
                delay(700)
                LocaleStateHolder.setLanguage("zh")
                showPlatformToast("已切换为中文")
                delay(700)
                selectedTab = 0
            }
        }

        LaunchedEffect(snackbarHostState) {
            PlatformToastBus.messages.collectLatest { message ->
                if (message.isNotBlank()) {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(
                        message = message,
                        duration = SnackbarDuration.Short
                    )
                }
            }
        }

        val colorScheme = MaterialTheme.colorScheme
        val extraColors = LocalLedgerExtraColors.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colorScheme.background)
        ) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = colorScheme.background,
                contentWindowInsets = WindowInsets.statusBars,
                bottomBar = {
                    val rawBottomInset = WindowInsets.navigationBars
                        .asPaddingValues()
                        .calculateBottomPadding()
                    val compactBottomPadding = (rawBottomInset - 14.dp).coerceAtLeast(0.dp)
                    Surface(
                        color = colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(thickness = 1.dp, color = colorScheme.outline)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = compactBottomPadding)
                                    .height(54.dp)
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SHARED_NAV_TABS.forEach { tab ->
                                    val isSelected = selectedTab == tab.index
                                    val label = tab.label(currentLang)
                                    val interactionSource = remember { MutableInteractionSource() }
                                    val pillBg by animateColorAsState(
                                        targetValue = if (isSelected) colorScheme.primaryContainer else Color.Transparent,
                                        animationSpec = tween(SharedMotion.DurationFast),
                                        label = "nav_pill_bg_${tab.index}"
                                    )
                                    val itemTint by animateColorAsState(
                                        targetValue = if (isSelected) colorScheme.primary else colorScheme.onSurfaceVariant,
                                        animationSpec = tween(SharedMotion.DurationFast),
                                        label = "nav_item_tint_${tab.index}"
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .testTag("nav_tab_${tab.index}")
                                            .semantics(mergeDescendants = true) {
                                                role = Role.Tab
                                                selected = isSelected
                                                contentDescription = label
                                            }
                                            .clickable(
                                                interactionSource = interactionSource,
                                                indication = null,
                                                onClick = { selectedTab = tab.index }
                                            ),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(pillBg)
                                                .padding(horizontal = 14.dp, vertical = 3.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = tab.icon,
                                                contentDescription = null,
                                                tint = itemTint,
                                                modifier = Modifier.size(if (tab.index == 2) 23.dp else 21.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = label,
                                            fontSize = 11.sp,
                                            lineHeight = 13.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = itemTint,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    Crossfade(
                        targetState = selectedTab,
                        animationSpec = tween(SharedMotion.DurationStandard),
                        label = "ledger_shared_tab"
                    ) { tabIndex ->
                        when (tabIndex) {
                            0 -> SharedOverviewTab(
                                dataRevision = dataRevision,
                                onNavigateToAdd = { selectedTab = 2 },
                                onNavigateToRecords = { selectedTab = 1 },
                                onDataChanged = { dataRevision++ }
                            )
                            1 -> SharedRecordsTab(
                                dataRevision = dataRevision,
                                onDataChanged = { dataRevision++ },
                                onNavigateToAdd = { selectedTab = 2 }
                            )
                            2 -> SharedAddTab(
                                dataRevision = dataRevision,
                                autoSmartPasteToken = smartPasteTrigger,
                                onAutoSmartPasteConsumed = { smartPasteTrigger = 0 },
                                onSaved = {
                                    dataRevision++
                                    selectedTab = 0
                                }
                            )
                            3 -> SharedAnalyticsAccountsTab(
                                dataRevision = dataRevision,
                                onDataChanged = { dataRevision++ }
                            )
                            else -> SharedMoreTab(
                                dataRevision = dataRevision,
                                onDataChanged = { dataRevision++ }
                            )
                        }
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 10.dp, start = 20.dp, end = 20.dp)
            ) { data ->
                val rawMessage = data.visuals.message
                val toastKind = classifySharedToast(rawMessage)
                val displayMessage = cleanSharedToastMessage(rawMessage)
                val style = when (toastKind) {
                    SharedToastKind.SUCCESS -> SharedToastStyle(
                        icon = Icons.Rounded.CheckCircle,
                        accentColor = extraColors.income,
                        badgeContainer = extraColors.incomeContainer,
                        borderColor = extraColors.income.copy(alpha = if (extraColors.isDark) 0.45f else 0.30f)
                    )
                    SharedToastKind.ERROR -> SharedToastStyle(
                        icon = Icons.Rounded.ErrorOutline,
                        accentColor = extraColors.expense,
                        badgeContainer = extraColors.expenseContainer,
                        borderColor = extraColors.expense.copy(alpha = if (extraColors.isDark) 0.45f else 0.30f)
                    )
                    SharedToastKind.INFO -> SharedToastStyle(
                        icon = Icons.Rounded.Info,
                        accentColor = colorScheme.primary,
                        badgeContainer = colorScheme.primaryContainer,
                        borderColor = colorScheme.primary.copy(alpha = if (extraColors.isDark) 0.45f else 0.28f)
                    )
                }

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        onClick = { data.dismiss() },
                        shape = RoundedCornerShape(24.dp),
                        color = colorScheme.surface,
                        border = BorderStroke(1.dp, style.borderColor),
                        tonalElevation = 0.dp,
                        shadowElevation = 10.dp,
                        modifier = Modifier.widthIn(max = 420.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = 10.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 8.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(style.badgeContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = style.icon,
                                    contentDescription = null,
                                    tint = style.accentColor,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Text(
                                text = displayMessage,
                                color = colorScheme.onSurface,
                                fontSize = 13.5.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isLocked,
                enter = fadeIn(tween(SharedMotion.DurationStandard)),
                exit = fadeOut(tween(SharedMotion.DurationStandard))
            ) {
                SharedAppLockOverlay(
                    onUnlocked = { isLocked = false }
                )
            }
        }
    }
}
