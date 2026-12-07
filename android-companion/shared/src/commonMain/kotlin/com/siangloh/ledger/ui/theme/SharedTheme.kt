package com.siangloh.ledger.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.siangloh.ledger.core.prefs.PlatformContextHolder
import com.siangloh.ledger.core.prefs.PlatformPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

val PrimaryTeal = Color(0xFF0F766E)
val PrimaryTealDark = Color(0xFF2DD4BF)
val Teal50 = Color(0xFFF0FDFA)
val Teal900 = Color(0xFF134E4A)
val Teal100 = Color(0xFFCCFBF1)
val Slate50 = Color(0xFFF8FAFC)
val Slate100 = Color(0xFFF1F5F9)
val Slate200 = Color(0xFFE2E8F0)
val Slate300 = Color(0xFFCBD5E1)
val Slate400 = Color(0xFF94A3B8)
val Slate500 = Color(0xFF64748B)
val Slate600 = Color(0xFF475569)
val Slate700 = Color(0xFF334155)
val Slate800 = Color(0xFF1E293B)
val Slate900 = Color(0xFF0F172A)
val Slate950 = Color(0xFF020617)
val ExpenseRed = Color(0xFFDC2626)
val ExpenseRedDark = Color(0xFFF87171)
val Rose50 = Color(0xFFFFF1F2)
val Rose950 = Color(0xFF450A0A)
val Rose200 = Color(0xFFFECACA)
val IncomeGreen = Color(0xFF059669)
val Emerald50 = Color(0xFFECFDF5)
val WarningAmber = Color(0xFFD97706)

object SharedThemeStateHolder {
    const val MODE_SYSTEM = "system"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"

    private const val PREFS_NAME = "ledger_theme_prefs"
    private const val KEY_THEME_MODE = "theme_mode"

    private val memoryFallback = mutableMapOf<String, String>()
    private val prefs: PlatformPrefs by lazy { PlatformPrefs(PREFS_NAME) }

    private val _themeMode = MutableStateFlow(readStoredMode())
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    fun setThemeMode(mode: String) {
        val normalized = normalizeMode(mode)
        writeRaw(KEY_THEME_MODE, normalized)
        _themeMode.value = normalized
    }

    fun refresh() {
        _themeMode.value = readStoredMode()
    }

    fun clear() {
        writeRaw(KEY_THEME_MODE, null)
        _themeMode.value = MODE_SYSTEM
    }

    fun normalizeMode(mode: String?): String = when (mode?.trim()?.lowercase()) {
        MODE_LIGHT -> MODE_LIGHT
        MODE_DARK -> MODE_DARK
        MODE_SYSTEM -> MODE_SYSTEM
        else -> MODE_SYSTEM
    }

    private fun readStoredMode(): String {
        val raw = readRaw(KEY_THEME_MODE)
        return normalizeMode(raw)
    }

    private fun readRaw(key: String): String? {
        if (PlatformContextHolder.isInitialized) {
            try {
                return prefs.getString(key, null)
            } catch (e: Exception) {
                println("SharedThemeStateHolder: failed to read theme preference: ${e.message}")
            }
        }
        return memoryFallback[key]
    }

    private fun writeRaw(key: String, value: String?) {
        if (PlatformContextHolder.isInitialized) {
            try {
                if (value == null) prefs.remove(key) else prefs.putString(key, value)
                return
            } catch (e: Exception) {
                println("SharedThemeStateHolder: failed to write theme preference: ${e.message}")
            }
        }
        if (value == null) memoryFallback.remove(key) else memoryFallback[key] = value
    }
}

private val LedgerSharedLightColorScheme = lightColorScheme(
    primary = PrimaryTeal,
    onPrimary = Color.White,
    primaryContainer = Teal50,
    onPrimaryContainer = Slate900,
    secondary = Slate600,
    onSecondary = Color.White,
    secondaryContainer = Slate100,
    onSecondaryContainer = Slate800,
    background = Slate50,
    onBackground = Slate900,
    surface = Color.White,
    onSurface = Slate900,
    surfaceVariant = Slate100,
    onSurfaceVariant = Slate700,
    surfaceTint = Color.Transparent,
    surfaceContainer = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White,
    outline = Slate200,
    outlineVariant = Slate100,
    inverseSurface = Slate900,
    inverseOnSurface = Color.White,
    error = ExpenseRed,
    onError = Color.White,
    errorContainer = Rose50,
    onErrorContainer = ExpenseRed
)

val LedgerDarkColorScheme = darkColorScheme(
    primary = PrimaryTealDark,
    onPrimary = Slate900,
    primaryContainer = Teal900,
    onPrimaryContainer = Teal100,
    secondary = Slate400,
    onSecondary = Slate900,
    secondaryContainer = Slate700,
    onSecondaryContainer = Slate100,
    background = Slate900,
    onBackground = Slate50,
    surface = Slate800,
    onSurface = Slate50,
    surfaceVariant = Slate700,
    onSurfaceVariant = Slate300,
    surfaceTint = Color.Transparent,
    surfaceContainer = Slate800,
    surfaceContainerLow = Slate900,
    surfaceContainerLowest = Slate950,
    surfaceContainerHigh = Slate700,
    surfaceContainerHighest = Slate600,
    outline = Slate600,
    outlineVariant = Slate700,
    inverseSurface = Slate700,
    inverseOnSurface = Slate50,
    error = ExpenseRedDark,
    onError = Slate900,
    errorContainer = Rose950,
    onErrorContainer = Rose200
)

@Immutable
data class LedgerExtraColors(
    val isDark: Boolean,
    val income: Color,
    val incomeContainer: Color,
    val expense: Color,
    val expenseContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val heroTealContainer: Color,
    val onHeroTeal: Color,
    val subtleText: Color,
    val pillSurface: Color
)

private val LightLedgerExtraColors = LedgerExtraColors(
    isDark = false,
    income = IncomeGreen,
    incomeContainer = Emerald50,
    expense = ExpenseRed,
    expenseContainer = Rose50,
    warning = WarningAmber,
    warningContainer = Color(0xFFFEF3C7),
    heroTealContainer = PrimaryTeal,
    onHeroTeal = Color.White,
    subtleText = Slate500,
    pillSurface = Slate100
)

private val DarkLedgerExtraColors = LedgerExtraColors(
    isDark = true,
    income = Color(0xFF34D399),
    incomeContainer = Color(0xFF064E3B),
    expense = ExpenseRedDark,
    expenseContainer = Rose950,
    warning = Color(0xFFFBBF24),
    warningContainer = Color(0xFF451A03),
    heroTealContainer = Color(0xFF115E59),
    onHeroTeal = Color.White,
    subtleText = Slate400,
    pillSurface = Slate700
)

val LocalLedgerExtraColors = staticCompositionLocalOf { LightLedgerExtraColors }

@Composable
fun LedgerSharedTheme(
    themeMode: String? = null,
    content: @Composable () -> Unit
) {
    val storedThemeMode by SharedThemeStateHolder.themeMode.collectAsState()
    val resolvedMode = SharedThemeStateHolder.normalizeMode(themeMode ?: storedThemeMode)
    val darkTheme = when (resolvedMode) {
        SharedThemeStateHolder.MODE_DARK -> true
        SharedThemeStateHolder.MODE_LIGHT -> false
        else -> isSystemInDarkTheme()
    }
    val extraColors = if (darkTheme) DarkLedgerExtraColors else LightLedgerExtraColors
    CompositionLocalProvider(LocalLedgerExtraColors provides extraColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) LedgerDarkColorScheme else LedgerSharedLightColorScheme,
            content = content
        )
    }
}
