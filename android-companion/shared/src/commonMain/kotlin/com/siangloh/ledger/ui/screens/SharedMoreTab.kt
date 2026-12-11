package com.siangloh.ledger.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.siangloh.ledger.core.format.formatMoney
import com.siangloh.ledger.core.format.todayDateString
import com.siangloh.ledger.core.prefs.PlatformPrefs
import com.siangloh.ledger.data.AppDatabase
import com.siangloh.ledger.data.BackupPayload
import com.siangloh.ledger.data.FixedSavingsBalance
import com.siangloh.ledger.data.LedgerBackupCore
import com.siangloh.ledger.data.RecurringBill
import com.siangloh.ledger.data.RecurringBillStore
import com.siangloh.ledger.data.SharedLedgerEngine
import com.siangloh.ledger.data.SyncHardening
import com.siangloh.ledger.data.SyncStateStore
import com.siangloh.ledger.data.TripModeStore
import com.siangloh.ledger.platform.LocaleStateHolder
import com.siangloh.ledger.platform.PlatformBiometricAuth
import com.siangloh.ledger.platform.PlatformCapabilities
import com.siangloh.ledger.platform.openSystemShortcutsApp
import com.siangloh.ledger.platform.pickPlatformTextFile
import com.siangloh.ledger.platform.sharePlatformTextFile
import com.siangloh.ledger.platform.showPlatformToast
import com.siangloh.ledger.ui.components.SharedMotion
import com.siangloh.ledger.ui.components.SharedSegmentedTabs
import com.siangloh.ledger.ui.i18n.LedgerUiStrings
import com.siangloh.ledger.ui.i18n.SharedStrings
import com.siangloh.ledger.ui.theme.ExpenseRed
import com.siangloh.ledger.ui.theme.LocalLedgerExtraColors
import com.siangloh.ledger.ui.theme.SharedThemeStateHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

private const val SECURITY_PREFS_NAME = "ledger_security_prefs"
private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"

private val LanguageCodes = listOf("zh", "en", "ms")
private val LanguageLabels = listOf("中文", "English", "Melayu")
private val ThemeModeCodes = listOf(
    SharedThemeStateHolder.MODE_SYSTEM,
    SharedThemeStateHolder.MODE_LIGHT,
    SharedThemeStateHolder.MODE_DARK
)

private enum class MoreSubPage {
    MAIN,
    CATEGORIES,
    SAVINGS_GOALS,
    TRIPS,
    REPORT
}

private data class ExportDialogInfo(
    val title: String,
    val summary: String,
    val detail: String
)

private data class MoreExtraCopy(
    val appearanceTitle: String,
    val appearanceSubtitle: String,
    val themeOptions: List<String>,
    val themeSwitchedFmt: String,
    val savingsGoalsTitle: String,
    val savingsGoalsSubtitle: String,
    val tripsTitle: String,
    val tripsSubtitle: String,
    val tripsActiveSubtitleFmt: String,
    val reportTitle: String,
    val reportSubtitle: String,
    val syncStatusTitle: String,
    val syncedBadge: String,
    val notSyncedBadge: String,
    val lastSyncFmt: String,
    val neverSyncedHint: String,
    val syncNowBtn: String,
    val syncingBtn: String,
    val syncDoneFmt: String,
    val syncFailedToast: String
)

private fun moreExtraCopyFor(lang: String): MoreExtraCopy = when (lang) {
    "en" -> MoreExtraCopy(
        appearanceTitle = "Appearance",
        appearanceSubtitle = "Choose light, dark, or match your device setting",
        themeOptions = listOf("System", "Light", "Dark"),
        themeSwitchedFmt = "Appearance set to %s",
        savingsGoalsTitle = "Savings Goals",
        savingsGoalsSubtitle = "Set target jars for emergency funds, travel, or milestones",
        tripsTitle = "Trip Mode",
        tripsSubtitle = "Track trip budgets, spending breakdown, and foreign currencies",
        tripsActiveSubtitleFmt = "Active: %s",
        reportTitle = "Financial Report",
        reportSubtitle = "Monthly & annual cashflow insights, exportable reports & summaries",
        syncStatusTitle = "Data Sync Status",
        syncedBadge = "Synced",
        notSyncedBadge = "Not synced",
        lastSyncFmt = "Last updated: %s",
        neverSyncedHint = "Tap Sync Now to verify and refresh your records",
        syncNowBtn = "Sync Now",
        syncingBtn = "Syncing...",
        syncDoneFmt = "Synced %d records",
        syncFailedToast = "Unable to sync right now. Please try again."
    )
    "ms" -> MoreExtraCopy(
        appearanceTitle = "Tema",
        appearanceSubtitle = "Pilih mod cerah, gelap atau ikut tetapan peranti",
        themeOptions = listOf("Sistem", "Cerah", "Gelap"),
        themeSwitchedFmt = "Tema ditukar kepada %s",
        savingsGoalsTitle = "Matlamat Simpanan",
        savingsGoalsSubtitle = "Tetapkan tabung sasaran untuk dana kecemasan atau impian",
        tripsTitle = "Mod Percutian",
        tripsSubtitle = "Jejak bajet percutian, pecahan kategori dan mata wang asing",
        tripsActiveSubtitleFmt = "Aktif: %s",
        reportTitle = "Laporan Kewangan",
        reportSubtitle = "Ringkasan bulanan & tahunan, boleh dieksport sebagai laporan",
        syncStatusTitle = "Status Penyegerakan Data",
        syncedBadge = "Disegerakkan",
        notSyncedBadge = "Belum disegerakkan",
        lastSyncFmt = "Kemas kini terakhir: %s",
        neverSyncedHint = "Ketik Segerak Sekarang untuk mengesahkan dan menyegar rekod anda",
        syncNowBtn = "Segerak Sekarang",
        syncingBtn = "Menyegerak...",
        syncDoneFmt = "Disemak & disegerakkan %d rekod",
        syncFailedToast = "Gagal menyegerak buat masa ini. Sila cuba lagi."
    )
    else -> MoreExtraCopy(
        appearanceTitle = "外观主题",
        appearanceSubtitle = "自定义浅色、深色或跟随系统外观",
        themeOptions = listOf("跟随系统", "浅色", "深色"),
        themeSwitchedFmt = "已切换为%s外观",
        savingsGoalsTitle = "储蓄目标罐",
        savingsGoalsSubtitle = "为应急基金、旅行或心愿计划设定专项储蓄目标",
        tripsTitle = "旅行账本",
        tripsSubtitle = "独立追踪旅行预算、分类支出与外币自动换算",
        tripsActiveSubtitleFmt = "进行中：%s",
        reportTitle = "月度与年度财务报告",
        reportSubtitle = "生成收支画像与分类汇总，支持导出报告与分享摘要",
        syncStatusTitle = "数据同步状态",
        syncedBadge = "已同步",
        notSyncedBadge = "未同步",
        lastSyncFmt = "最近同步：%s",
        neverSyncedHint = "点击下方按钮可立即核对并刷新账本数据",
        syncNowBtn = "立即同步",
        syncingBtn = "同步中...",
        syncDoneFmt = "已核对并同步 %d 笔记录",
        syncFailedToast = "同步失败，请稍后重试"
    )
}

private fun formatCurrentSyncTimestamp(): String {
    val dt = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    val y = dt.year.toString().padStart(4, '0')
    val mo = dt.monthNumber.toString().padStart(2, '0')
    val d = dt.dayOfMonth.toString().padStart(2, '0')
    val h = dt.hour.toString().padStart(2, '0')
    val mi = dt.minute.toString().padStart(2, '0')
    return "$y-$mo-$d $h:$mi"
}

@Composable
fun SharedMoreTab(
    dataRevision: Int,
    onDataChanged: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val securityPrefs = remember { PlatformPrefs(SECURITY_PREFS_NAME) }
    var appLockEnabled by remember(dataRevision) {
        mutableStateOf(securityPrefs.getBoolean(KEY_APP_LOCK_ENABLED, false))
    }

    val currentLang by LocaleStateHolder.language.collectAsState()
    val s = remember(currentLang) { SharedStrings.forLanguage(currentLang) }
    val extraCopy = remember(currentLang) { moreExtraCopyFor(currentLang) }
    val selectedLangIndex = LanguageCodes.indexOf(currentLang).coerceAtLeast(0)
    val currentThemeMode by SharedThemeStateHolder.themeMode.collectAsState()
    val selectedThemeIndex = ThemeModeCodes.indexOf(currentThemeMode).coerceAtLeast(0)
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current

    var isExporting by remember { mutableStateOf(false) }
    var exportDialog by remember { mutableStateOf<ExportDialogInfo?>(null) }
    var pendingRestorePayload by remember { mutableStateOf<BackupPayload?>(null) }
    var showRecurringDialog by remember { mutableStateOf(false) }
    var showSplitBillDialog by remember { mutableStateOf(false) }
    var showCategoriesDialog by remember { mutableStateOf(false) }
    var showSavingsGoalsPage by remember { mutableStateOf(false) }
    var showTripsPage by remember { mutableStateOf(false) }
    var showReportPage by remember { mutableStateOf(false) }
    val activeTrip = remember(dataRevision, showTripsPage) { TripModeStore.getActiveTrip() }
    var syncState by remember(dataRevision) { mutableStateOf(SyncStateStore.getState()) }
    var isSyncing by remember { mutableStateOf(false) }

    val activeSubPage = when {
        showCategoriesDialog -> MoreSubPage.CATEGORIES
        showSavingsGoalsPage -> MoreSubPage.SAVINGS_GOALS
        showTripsPage -> MoreSubPage.TRIPS
        showReportPage -> MoreSubPage.REPORT
        else -> MoreSubPage.MAIN
    }

    Crossfade(
        targetState = activeSubPage,
        animationSpec = tween(SharedMotion.DurationStandard),
        label = "more_subpage"
    ) { subPage ->
        when (subPage) {
            MoreSubPage.CATEGORIES -> SharedCategoryBudgetPage(
                dataRevision = dataRevision,
                onDataChanged = onDataChanged,
                onBack = { showCategoriesDialog = false }
            )
            MoreSubPage.SAVINGS_GOALS -> SharedSavingsGoalsScreen(
                dataRevision = dataRevision,
                onDataChanged = onDataChanged,
                onBack = { showSavingsGoalsPage = false }
            )
            MoreSubPage.TRIPS -> SharedTripsScreen(
                dataRevision = dataRevision,
                onDataChanged = onDataChanged,
                onBack = { showTripsPage = false }
            )
            MoreSubPage.REPORT -> SharedReportScreen(
                dataRevision = dataRevision,
                onBack = { showReportPage = false }
            )
            MoreSubPage.MAIN -> Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background)
            .testTag("more_root")
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = s.settingsTitle,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = colorScheme.onBackground
        )

        // Privacy App Lock Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
            border = BorderStroke(1.dp, colorScheme.outline),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SectionIconBadge(
                    icon = Icons.Rounded.Lock,
                    tint = colorScheme.primary,
                    bg = colorScheme.primaryContainer
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.appLockTitle,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = s.appLockSubtitle,
                        fontSize = 12.sp,
                        color = colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = appLockEnabled,
                    modifier = Modifier.testTag("more_switch_applock"),
                    onCheckedChange = { enable ->
                        if (enable) {
                            if (!PlatformBiometricAuth.isAvailable()) {
                                showPlatformToast(s.biometricUnavailable)
                                return@Switch
                            }
                            PlatformBiometricAuth.authenticate(
                                title = s.enableAppLockTitle,
                                subtitle = s.enableAppLockSubtitle,
                                cancelLabel = s.cancel
                            ) { success, errMsg ->
                                if (success) {
                                    securityPrefs.putBoolean(KEY_APP_LOCK_ENABLED, true)
                                    appLockEnabled = true
                                    showPlatformToast(s.appLockEnabledToast)
                                } else if (!errMsg.isNullOrBlank()) {
                                    showPlatformToast(errMsg)
                                }
                            }
                        } else {
                            securityPrefs.putBoolean(KEY_APP_LOCK_ENABLED, false)
                            appLockEnabled = false
                            showPlatformToast(s.appLockDisabledToast)
                        }
                    },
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

        // Language Card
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionIconBadge(
                        icon = Icons.Rounded.Language,
                        tint = colorScheme.primary,
                        bg = colorScheme.primaryContainer
                    )
                    Column {
                        Text(
                            text = s.languageTitle,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = s.languageSubtitle,
                            fontSize = 12.sp,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }

                SharedSegmentedTabs(
                    options = LanguageLabels,
                    selectedIndex = selectedLangIndex,
                    onSelect = { idx ->
                        val code = LanguageCodes[idx]
                        LocaleStateHolder.setLanguage(code)
                        val updatedStrings = SharedStrings.forLanguage(code)
                        showPlatformToast(SharedStrings.format1(updatedStrings.languageSwitchedFmt, LanguageLabels[idx]))
                    },
                    itemTestTagPrefix = "more_lang"
                )
            }
        }

        // Appearance / Theme Card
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionIconBadge(
                        icon = Icons.Rounded.DarkMode,
                        tint = colorScheme.primary,
                        bg = colorScheme.primaryContainer
                    )
                    Column {
                        Text(
                            text = extraCopy.appearanceTitle,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = extraCopy.appearanceSubtitle,
                            fontSize = 12.sp,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }

                SharedSegmentedTabs(
                    options = extraCopy.themeOptions,
                    selectedIndex = selectedThemeIndex,
                    onSelect = { idx ->
                        val mode = ThemeModeCodes[idx]
                        SharedThemeStateHolder.setThemeMode(mode)
                        showPlatformToast(SharedStrings.format1(extraCopy.themeSwitchedFmt, extraCopy.themeOptions[idx]))
                    },
                    itemTestTagPrefix = "more_theme"
                )
            }
        }

        // Offline Backup & CSV Export Card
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionIconBadge(
                        icon = Icons.Rounded.Download,
                        tint = extraColors.income,
                        bg = extraColors.incomeContainer
                    )
                    Column {
                        Text(
                            text = s.backupExportTitle,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = s.backupExportSubtitle,
                            fontSize = 12.sp,
                            color = extraColors.subtleText
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            if (isExporting) return@Button
                            isExporting = true
                            scope.launch {
                                try {
                                    val result = LedgerBackupCore.exportFromDatabase()
                                    val summaryMsg = SharedStrings.format2(
                                        s.backupSummaryFmt,
                                        result.accountCount,
                                        result.transactionCount
                                    )
                                    val shared = sharePlatformTextFile(
                                        fileName = "ledger-backup.json",
                                        mimeType = "application/json",
                                        content = result.jsonContent
                                    )
                                    showPlatformToast(summaryMsg)
                                    if (!shared) {
                                        exportDialog = ExportDialogInfo(
                                            title = s.backupDialogTitle,
                                            summary = summaryMsg,
                                            detail = SharedStrings.format3(
                                                s.backupDialogDetailFmt,
                                                result.accountCount,
                                                result.categoryCount,
                                                result.transactionCount
                                            )
                                        )
                                    }
                                    onDataChanged()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    println("Backup export error: ${e.message}")
                                    showPlatformToast(s.backupFailed)
                                } finally {
                                    isExporting = false
                                }
                            }
                        },
                        enabled = !isExporting,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = extraColors.heroTealContainer,
                            contentColor = extraColors.onHeroTeal
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("more_btn_backup")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = s.backupButton,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            if (isExporting) return@OutlinedButton
                            isExporting = true
                            scope.launch {
                                try {
                                    val result = LedgerBackupCore.exportCsvFromDatabase()
                                    val summaryMsg = SharedStrings.format1(s.csvSummaryFmt, result.transactionCount)
                                    val shared = sharePlatformTextFile(
                                        fileName = "ledger-transactions.csv",
                                        mimeType = "text/csv",
                                        content = result.csvContent
                                    )
                                    showPlatformToast(summaryMsg)
                                    if (!shared) {
                                        exportDialog = ExportDialogInfo(
                                            title = s.csvDialogTitle,
                                            summary = summaryMsg,
                                            detail = s.csvDialogDetail
                                        )
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    println("CSV export error: ${e.message}")
                                    showPlatformToast(s.csvFailed)
                                } finally {
                                    isExporting = false
                                }
                            }
                        },
                        enabled = !isExporting,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("more_btn_csv")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TableChart,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = s.exportCsvButton,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        if (isExporting) return@OutlinedButton
                        pickPlatformTextFile { rawText ->
                            if (rawText.isNullOrBlank()) return@pickPlatformTextFile
                            try {
                                val payload = LedgerBackupCore.parseBackupJson(rawText)
                                pendingRestorePayload = payload
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Parse backup failed: ${e.message}")
                                showPlatformToast(s.restoreInvalidFile)
                            }
                        }
                    },
                    enabled = !isExporting,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("more_btn_restore")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = s.restoreBackupButton,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Smart Tools Card (Recurring Bills, Split Bill, Custom Categories)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionIconBadge(
                        icon = Icons.Rounded.AutoAwesome,
                        tint = colorScheme.primary,
                        bg = colorScheme.primaryContainer
                    )
                    Column {
                        Text(
                            text = s.smartToolsTitle,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = s.smartToolsSubtitle,
                            fontSize = 12.sp,
                            color = extraColors.subtleText
                        )
                    }
                }

                HorizontalDivider(color = colorScheme.outlineVariant)

                SmartToolActionRow(
                    icon = Icons.Rounded.Repeat,
                    title = s.recurringBillsTitle,
                    subtitle = s.recurringBillsSubtitle,
                    testTag = "more_btn_recurring",
                    onClick = { showRecurringDialog = true }
                )

                HorizontalDivider(color = colorScheme.outlineVariant)

                SmartToolActionRow(
                    icon = Icons.Rounded.Group,
                    title = s.splitBillTitle,
                    subtitle = s.splitBillSubtitle,
                    testTag = "more_btn_split_bill",
                    onClick = { showSplitBillDialog = true }
                )

                HorizontalDivider(color = colorScheme.outlineVariant)

                SmartToolActionRow(
                    icon = Icons.Rounded.Category,
                    title = s.customCategoriesTitle,
                    subtitle = s.customCategoriesSubtitle,
                    testTag = "more_btn_categories",
                    onClick = { showCategoriesDialog = true }
                )

                HorizontalDivider(color = colorScheme.outlineVariant)

                SmartToolActionRow(
                    icon = Icons.Rounded.Savings,
                    title = extraCopy.savingsGoalsTitle,
                    subtitle = extraCopy.savingsGoalsSubtitle,
                    testTag = "more_btn_savings_goals",
                    onClick = { showSavingsGoalsPage = true }
                )

                HorizontalDivider(color = colorScheme.outlineVariant)

                SmartToolActionRow(
                    icon = Icons.Rounded.FlightTakeoff,
                    title = extraCopy.tripsTitle,
                    subtitle = if (activeTrip != null) {
                        SharedStrings.format1(extraCopy.tripsActiveSubtitleFmt, "${activeTrip.emoji} ${activeTrip.name}")
                    } else {
                        extraCopy.tripsSubtitle
                    },
                    testTag = "more_btn_trips",
                    onClick = { showTripsPage = true }
                )

                HorizontalDivider(color = colorScheme.outlineVariant)

                SmartToolActionRow(
                    icon = Icons.Rounded.Assessment,
                    title = extraCopy.reportTitle,
                    subtitle = extraCopy.reportSubtitle,
                    testTag = "more_btn_report",
                    onClick = { showReportPage = true }
                )
            }
        }

        // Data Sync Status Card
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionIconBadge(
                        icon = Icons.Rounded.Sync,
                        tint = if (syncState.lastSyncSuccess) extraColors.income else colorScheme.primary,
                        bg = if (syncState.lastSyncSuccess) extraColors.incomeContainer else colorScheme.primaryContainer
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = extraCopy.syncStatusTitle,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (syncState.lastSyncSuccess) extraColors.incomeContainer else extraColors.pillSurface
                            ) {
                                Text(
                                    text = if (syncState.lastSyncSuccess) extraCopy.syncedBadge else extraCopy.notSyncedBadge,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (syncState.lastSyncSuccess) extraColors.income else colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = if (syncState.lastSyncTime.isNotBlank()) {
                                SharedStrings.format1(extraCopy.lastSyncFmt, syncState.lastSyncTime)
                            } else {
                                extraCopy.neverSyncedHint
                            },
                            fontSize = 12.sp,
                            color = extraColors.subtleText
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        if (isSyncing) return@OutlinedButton
                        isSyncing = true
                        scope.launch {
                            try {
                                val verifiedCount = withContext(Dispatchers.IO) {
                                    val db = AppDatabase.getInstance()
                                    val all = db.localTransactionDao().getAll()
                                    val verified = SyncHardening.deduplicateTransactions(all, emptyList())
                                    verified.size
                                }
                                val nowStr = formatCurrentSyncTimestamp()
                                val summary = SharedStrings.format1(extraCopy.syncDoneFmt, verifiedCount)
                                SyncStateStore.recordSync(
                                    lastSyncTime = nowStr,
                                    lastSyncSummary = summary,
                                    lastSyncSuccess = true
                                )
                                syncState = SyncStateStore.getState()
                                onDataChanged()
                                showPlatformToast(summary)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Sync status refresh failed: ${e.message}")
                                SyncStateStore.recordSync(
                                    lastSyncTime = formatCurrentSyncTimestamp(),
                                    lastSyncSummary = extraCopy.syncFailedToast,
                                    lastSyncSuccess = false
                                )
                                syncState = SyncStateStore.getState()
                                showPlatformToast(extraCopy.syncFailedToast)
                            } finally {
                                isSyncing = false
                            }
                        }
                    },
                    enabled = !isSyncing,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("more_btn_sync_now")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isSyncing) extraCopy.syncingBtn else extraCopy.syncNowBtn,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Platform-specific Auto-Tracking Setup Guide Card
        if (PlatformCapabilities.isIos) {
            IosShortcutsGuideCard(s = s)
        } else {
            AndroidAutoTrackGuideCard(s = s)
        }

        Spacer(Modifier.height(12.dp))
    }
        }
    }

    val info = exportDialog
    if (info != null) {
        AlertDialog(
            onDismissRequest = { exportDialog = null },
            containerColor = colorScheme.surface,
            title = {
                Text(
                    text = info.title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = info.summary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = info.detail,
                        fontSize = 12.sp,
                        color = extraColors.subtleText
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { exportDialog = null },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extraColors.heroTealContainer,
                        contentColor = extraColors.onHeroTeal
                    )
                ) {
                    Text(s.done, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    val restorePayload = pendingRestorePayload
    if (restorePayload != null) {
        AlertDialog(
            onDismissRequest = { pendingRestorePayload = null },
            containerColor = colorScheme.surface,
            title = {
                Text(
                    text = s.restoreConfirmTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = SharedStrings.format3(
                        s.restoreConfirmBodyFmt,
                        restorePayload.accounts.size,
                        restorePayload.categories.size,
                        restorePayload.transactions.size
                    ),
                    fontSize = 14.sp,
                    color = colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targetPayload = restorePayload
                        pendingRestorePayload = null
                        scope.launch {
                            try {
                                LedgerBackupCore.restoreToDatabase(payload = targetPayload)
                                showPlatformToast(
                                    SharedStrings.format1(
                                        s.restoreSuccessFmt,
                                        targetPayload.transactions.size
                                    )
                                )
                                onDataChanged()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                println("Restore backup failed: ${e.message}")
                                showPlatformToast(s.restoreFailed)
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ExpenseRed,
                        contentColor = Color.White
                    )
                ) {
                    Text(s.restoreConfirmBtn, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestorePayload = null }) {
                    Text(s.cancel, color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showRecurringDialog) {
        RecurringBillsDialog(
            lang = currentLang,
            s = s,
            onDataChanged = onDataChanged,
            onDismiss = { showRecurringDialog = false }
        )
    }

    if (showSplitBillDialog) {
        SharedSplitBillDialog(
            onDismiss = { showSplitBillDialog = false },
            onLogMyShare = { amount, note ->
                showSplitBillDialog = false
                scope.launch {
                    try {
                        val (defaultAccountId, resolvedCategory) = withContext(Dispatchers.IO) {
                            val db = AppDatabase.getInstance()
                            val accId = db.localAccountDao().getAll().firstOrNull()?.id
                            val expenseCategories = db.localCategoryDao().getByType("expense")
                            val cat = expenseCategories.firstOrNull { it.name == "餐饮" }?.name
                                ?: expenseCategories.firstOrNull()?.name
                                ?: "餐饮"
                            accId to cat
                        }
                        SharedLedgerEngine.recordTransaction(
                            date = todayDateString(),
                            type = "expense",
                            category = resolvedCategory,
                            amount = amount,
                            note = note,
                            accountId = defaultAccountId,
                            source = "split_bill"
                        )
                        showPlatformToast(
                            SharedStrings.format1(s.savedAmountFmt, formatMoney(amount))
                        )
                        onDataChanged()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        println("Split bill record failed: ${e.message}")
                        showPlatformToast(s.saveFailed)
                    }
                }
            }
        )
    }
}

@Composable
private fun SmartToolActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .testTag(testTag)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = extraColors.subtleText
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = extraColors.subtleText,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun RecurringBillsDialog(
    lang: String,
    s: LedgerUiStrings,
    onDataChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
    val scope = rememberCoroutineScope()
    var bills by remember { mutableStateOf(RecurringBillStore.getAll()) }
    var fixedSavingsById by remember { mutableStateOf<Map<String, FixedSavingsBalance>>(emptyMap()) }
    var showAddForm by remember { mutableStateOf(false) }
    var titleInput by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var categoryInput by remember { mutableStateOf("账单") }
    var dayInput by remember { mutableStateOf("1") }
    val presetCategories = remember { listOf("账单", "餐饮", "交通", "娱乐", "购物", "其他") }

    LaunchedEffect(bills) {
        if (bills.none { it.type.equals("savings", ignoreCase = true) }) {
            fixedSavingsById = emptyMap()
        } else {
            try {
                val txs = withContext(Dispatchers.IO) {
                    AppDatabase.getInstance().localTransactionDao().getAll()
                }
                val balances = SharedLedgerEngine.computeFixedSavingsBalances(
                    recurringRules = bills,
                    transactions = txs,
                    includeDisabled = true
                )
                fixedSavingsById = balances.associateBy { it.id }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("RecurringBillsDialog fixed savings load error: ${e.message}")
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colorScheme.surface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s.recurringBillsTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { showAddForm = !showAddForm }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = s.addRecurringBillBtn,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.primary
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedVisibility(
                    visible = showAddForm,
                    enter = SharedMotion.expandEnter(),
                    exit = SharedMotion.expandExit()
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = titleInput,
                                onValueChange = { if (it.length <= 36) titleInput = it },
                                label = { Text(s.billTitleLabel) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = colorScheme.primary,
                                    unfocusedBorderColor = colorScheme.outline,
                                    focusedLabelColor = colorScheme.primary,
                                    unfocusedLabelColor = colorScheme.onSurfaceVariant,
                                    focusedTextColor = colorScheme.onSurface,
                                    unfocusedTextColor = colorScheme.onSurface
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = amountInput,
                                    onValueChange = { amountInput = it },
                                    label = { Text("${s.amountLabel} (RM)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = colorScheme.primary,
                                        unfocusedBorderColor = colorScheme.outline,
                                        focusedLabelColor = colorScheme.primary,
                                        unfocusedLabelColor = colorScheme.onSurfaceVariant,
                                        focusedTextColor = colorScheme.onSurface,
                                        unfocusedTextColor = colorScheme.onSurface
                                    ),
                                    modifier = Modifier.weight(1.2f)
                                )
                                OutlinedTextField(
                                    value = dayInput,
                                    onValueChange = { if (it.length <= 2) dayInput = it },
                                    label = { Text(s.billDayLabel) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = colorScheme.primary,
                                        unfocusedBorderColor = colorScheme.outline,
                                        focusedLabelColor = colorScheme.primary,
                                        unfocusedLabelColor = colorScheme.onSurfaceVariant,
                                        focusedTextColor = colorScheme.onSurface,
                                        unfocusedTextColor = colorScheme.onSurface
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                presetCategories.forEach { cat ->
                                    val selected = categoryInput == cat
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (selected) extraColors.heroTealContainer else colorScheme.surface,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) extraColors.heroTealContainer else colorScheme.outline
                                        ),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable { categoryInput = cat }
                                    ) {
                                        Text(
                                            text = SharedStrings.localizeCategory(cat, lang),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) extraColors.onHeroTeal else colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                            Button(
                                onClick = {
                                    val cleanTitle = titleInput.trim()
                                    val amt = amountInput.trim().toDoubleOrNull()
                                    val day = dayInput.trim().toIntOrNull()
                                    if (cleanTitle.isBlank() || amt == null || amt <= 0.0 || day == null || day !in 1..31) {
                                        showPlatformToast(s.enterValidBill)
                                        return@Button
                                    }
                                    RecurringBillStore.upsert(
                                        RecurringBill(
                                            id = "",
                                            title = cleanTitle,
                                            amount = amt,
                                            type = "expense",
                                            category = categoryInput,
                                            accountId = null,
                                            dayOfMonth = day,
                                            enabled = true
                                        )
                                    )
                                    bills = RecurringBillStore.getAll()
                                    titleInput = ""
                                    amountInput = ""
                                    dayInput = "1"
                                    showAddForm = false
                                    showPlatformToast(s.recurringSaved)
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                RecurringBillStore.processDueBills(todayDateString())
                                            }
                                            bills = RecurringBillStore.getAll()
                                            onDataChanged()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            println("Process due recurring bills failed: ${e.message}")
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = extraColors.heroTealContainer,
                                    contentColor = extraColors.onHeroTeal
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(s.save, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                if (bills.isEmpty()) {
                    Text(
                        text = s.recurringEmptyHint,
                        fontSize = 13.sp,
                        color = extraColors.subtleText,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    bills.forEach { bill ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bill.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${SharedStrings.localizeCategory(bill.category, lang)} · RM ${formatMoney(bill.amount)} · ${SharedStrings.format1(s.billDayFmt, bill.dayOfMonth)}",
                                        fontSize = 11.sp,
                                        color = extraColors.subtleText
                                    )
                                    val fsBalance = if (bill.type.equals("savings", ignoreCase = true)) {
                                        fixedSavingsById[bill.id]
                                    } else {
                                        null
                                    }
                                    if (fsBalance != null) {
                                        val availText = when (lang) {
                                            "en" -> "Avail. RM ${formatMoney(fsBalance.availableBalance)}"
                                            "ms" -> "Baki RM ${formatMoney(fsBalance.availableBalance)}"
                                            else -> "可用 RM ${formatMoney(fsBalance.availableBalance)}"
                                        }
                                        Text(
                                            text = availText,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (fsBalance.availableBalance < 0.0) colorScheme.error else colorScheme.primary
                                        )
                                        if (fsBalance.deducted > 0.0) {
                                            val breakdownText = when (lang) {
                                                "en" -> "Saved RM ${formatMoney(fsBalance.deposited)} · Used RM ${formatMoney(fsBalance.deducted)}"
                                                "ms" -> "Disimpan RM ${formatMoney(fsBalance.deposited)} · Diguna RM ${formatMoney(fsBalance.deducted)}"
                                                else -> "已存 RM ${formatMoney(fsBalance.deposited)} · 已用 RM ${formatMoney(fsBalance.deducted)}"
                                            }
                                            Text(
                                                text = breakdownText,
                                                fontSize = 10.sp,
                                                color = extraColors.subtleText
                                            )
                                        }
                                    }
                                }
                                Switch(
                                    checked = bill.enabled,
                                    onCheckedChange = { checked ->
                                        RecurringBillStore.toggleEnabled(bill.id, checked)
                                        bills = RecurringBillStore.getAll()
                                        onDataChanged()
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = extraColors.onHeroTeal,
                                        checkedTrackColor = extraColors.heroTealContainer,
                                        uncheckedThumbColor = colorScheme.onSurfaceVariant,
                                        uncheckedTrackColor = colorScheme.surface,
                                        uncheckedBorderColor = colorScheme.outline
                                    )
                                )
                                IconButton(
                                    onClick = {
                                        RecurringBillStore.delete(bill.id)
                                        bills = RecurringBillStore.getAll()
                                        onDataChanged()
                                        showPlatformToast(s.recurringDeleted)
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = s.delete,
                                        tint = extraColors.subtleText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extraColors.heroTealContainer,
                    contentColor = extraColors.onHeroTeal
                )
            ) {
                Text(s.done, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@Composable
private fun IosShortcutsGuideCard(s: LedgerUiStrings) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SectionIconBadge(
                    icon = Icons.Rounded.Bolt,
                    tint = colorScheme.primary,
                    bg = colorScheme.primaryContainer
                )
                Column {
                    Text(
                        text = s.iosShortcutsTitle,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = s.iosShortcutsSubtitle,
                        fontSize = 12.sp,
                        color = extraColors.subtleText
                    )
                }
            }

            HorizontalDivider(color = colorScheme.outlineVariant)

            ShortcutStepItem(
                icon = Icons.Rounded.ContentPaste,
                title = s.iosSmartPasteTitle,
                description = s.iosSmartPasteSteps
            )

            HorizontalDivider(color = colorScheme.outlineVariant)

            ShortcutStepItem(
                icon = Icons.Rounded.CreditCard,
                title = s.iosShortcutApplePayTitle,
                description = s.iosShortcutApplePayDesc
            )

            HorizontalDivider(color = colorScheme.outlineVariant)

            ShortcutStepItem(
                icon = Icons.Rounded.Sms,
                title = s.iosShortcutBankSmsTitle,
                description = s.iosShortcutBankSmsDesc
            )

            Button(
                onClick = {
                    val opened = openSystemShortcutsApp()
                    if (!opened) {
                        showPlatformToast(s.openShortcutsUnavailable)
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extraColors.heroTealContainer,
                    contentColor = extraColors.onHeroTeal
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("more_btn_open_shortcuts")
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = s.openShortcutsButton,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = s.iosShortcutsPrivacyNote,
                        fontSize = 12.sp,
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AndroidAutoTrackGuideCard(s: LedgerUiStrings) {
    val colorScheme = MaterialTheme.colorScheme
    val extraColors = LocalLedgerExtraColors.current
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SectionIconBadge(
                    icon = Icons.Rounded.NotificationsActive,
                    tint = colorScheme.primary,
                    bg = colorScheme.primaryContainer
                )
                Column {
                    Text(
                        text = s.androidAutoTrackTitle,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = s.androidAutoTrackSubtitle,
                        fontSize = 12.sp,
                        color = extraColors.subtleText
                    )
                }
            }

            HorizontalDivider(color = colorScheme.outlineVariant)

            Text(
                text = s.androidAutoTrackSteps,
                fontSize = 12.sp,
                color = colorScheme.onSurfaceVariant,
                lineHeight = 18.sp
            )

            Button(
                onClick = {
                    val opened = openSystemShortcutsApp()
                    if (!opened) {
                        showPlatformToast(s.openNotificationSettingsUnavailable)
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extraColors.heroTealContainer,
                    contentColor = extraColors.onHeroTeal
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("more_btn_open_notif_settings")
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = s.openNotificationSettingsButton,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun ShortcutStepItem(
    icon: ImageVector,
    title: String,
    description: String
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onSurface
            )
            Text(
                text = description,
                fontSize = 12.sp,
                color = colorScheme.onSurfaceVariant,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun SectionIconBadge(
    icon: ImageVector,
    tint: Color,
    bg: Color
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}
