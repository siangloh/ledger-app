package com.siangloh.ledger.ui.compose.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object ThemePreferenceStore {
    private const val TAG = "ThemePreferenceStore"
    private const val PREFS_NAME = "ledger_theme_prefs"
    private const val KEY_THEME_MODE = "theme_mode"

    const val MODE_SYSTEM = "system"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"

    private val validModes = setOf(MODE_SYSTEM, MODE_LIGHT, MODE_DARK)

    private val _mode = MutableStateFlow(MODE_SYSTEM)
    val mode: StateFlow<String> = _mode.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            try {
                val saved = context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_THEME_MODE, MODE_SYSTEM)
                    ?.trim()
                    ?.lowercase()
                _mode.value = if (saved in validModes) saved!! else MODE_SYSTEM
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load theme preference: ${e.message}", e)
                _mode.value = MODE_SYSTEM
            } finally {
                loaded = true
            }
        }
    }

    fun getMode(context: Context): String {
        ensureLoaded(context)
        return _mode.value
    }

    fun setMode(context: Context, newMode: String) {
        val normalized = newMode.trim().lowercase().takeIf { it in validModes } ?: MODE_SYSTEM
        _mode.value = normalized
        loaded = true
        try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_THEME_MODE, normalized)
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist theme preference '$normalized': ${e.message}", e)
        }
    }
}

private val DarkBgSlate = Color(0xFF0F172A)
private val DarkSurfaceSlate = Color(0xFF1E293B)
private val DarkSurfaceLow = Color(0xFF172033)
private val DarkSurfaceHigh = Color(0xFF263348)

@Immutable
data class LedgerExtendedColors(
    val isDark: Boolean,
    val textMuted: Color,
    val textSubtle: Color,
    val brandSolid: Color,
    val income: Color,
    val incomeBg: Color,
    val incomeBorder: Color,
    val expense: Color,
    val expenseBg: Color,
    val expenseBorder: Color,
    val warning: Color,
    val warningBg: Color,
    val warningBorder: Color,
    val info: Color,
    val infoBg: Color,
    val infoBorder: Color,
    val savings: Color,
    val savingsBg: Color,
    val savingsBorder: Color,
    val shimmerBase: Color,
    val shimmerHighlight: Color
)

val LightLedgerExtendedColors = LedgerExtendedColors(
    isDark = false,
    textMuted = Slate500,
    textSubtle = Slate400,
    brandSolid = Teal700,
    income = IncomeGreen,
    incomeBg = Emerald50,
    incomeBorder = Emerald200,
    expense = ExpenseRed,
    expenseBg = Rose50,
    expenseBorder = Rose200,
    warning = WarningAmber,
    warningBg = Amber50,
    warningBorder = Amber200,
    info = Sky700,
    infoBg = Sky50,
    infoBorder = Sky200,
    savings = Teal700,
    savingsBg = Teal50,
    savingsBorder = Teal100,
    shimmerBase = Slate100,
    shimmerHighlight = Slate50
)

val DarkLedgerExtendedColors = LedgerExtendedColors(
    isDark = true,
    textMuted = Slate400,
    textSubtle = Slate500,
    brandSolid = Teal600,
    income = Emerald400,
    incomeBg = Color(0xFF10B981).copy(alpha = 0.18f),
    incomeBorder = Color(0xFF34D399).copy(alpha = 0.35f),
    expense = Color(0xFFF87171),
    expenseBg = Color(0xFFEF4444).copy(alpha = 0.18f),
    expenseBorder = Color(0xFFF87171).copy(alpha = 0.35f),
    warning = Color(0xFFFBBF24),
    warningBg = Color(0xFFF59E0B).copy(alpha = 0.18f),
    warningBorder = Color(0xFFFBBF24).copy(alpha = 0.35f),
    info = Sky400,
    infoBg = Color(0xFF0EA5E9).copy(alpha = 0.18f),
    infoBorder = Color(0xFF38BDF8).copy(alpha = 0.35f),
    savings = Teal300,
    savingsBg = Color(0xFF14B8A6).copy(alpha = 0.18f),
    savingsBorder = Color(0xFF5EEAD4).copy(alpha = 0.35f),
    shimmerBase = Color(0xFF1E293B),
    shimmerHighlight = Color(0xFF334155)
)

val LocalLedgerColors = staticCompositionLocalOf { LightLedgerExtendedColors }

val LightColorScheme = lightColorScheme(
    primary = Teal700,
    onPrimary = Color.White,
    primaryContainer = Teal50,
    onPrimaryContainer = Teal900,
    secondary = Slate600,
    onSecondary = Color.White,
    background = Slate50,
    onBackground = Slate900,
    surface = Color.White,
    onSurface = Slate900,
    surfaceVariant = Slate100,
    onSurfaceVariant = Slate600,
    surfaceTint = Color.Transparent,
    surfaceContainer = Color.White,
    surfaceContainerLow = Slate50,
    surfaceContainerLowest = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White,
    outline = Slate200,
    outlineVariant = Slate100,
    error = ExpenseRed,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = ExpenseRed
)

val DarkColorScheme = darkColorScheme(
    primary = Teal300,
    onPrimary = Teal900,
    primaryContainer = Color(0xFF134E4A),
    onPrimaryContainer = Teal100,
    secondary = Slate400,
    onSecondary = DarkBgSlate,
    background = DarkBgSlate,
    onBackground = Slate50,
    surface = DarkSurfaceSlate,
    onSurface = Slate50,
    surfaceVariant = DarkSurfaceHigh,
    onSurfaceVariant = Slate300,
    surfaceTint = Color.Transparent,
    surfaceContainer = DarkSurfaceSlate,
    surfaceContainerLow = DarkSurfaceLow,
    surfaceContainerLowest = DarkBgSlate,
    surfaceContainerHigh = DarkSurfaceHigh,
    surfaceContainerHighest = Slate700,
    outline = Slate700,
    outlineVariant = DarkSurfaceHigh,
    error = Color(0xFFF87171),
    onError = DarkBgSlate,
    errorContainer = Color(0xFF7F1D1D).copy(alpha = 0.4f),
    onErrorContainer = Color(0xFFFCA5A5)
)

@Composable
fun ledgerInputColors(
    containerColor: Color = MaterialTheme.colorScheme.surface
) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    disabledTextColor = LocalLedgerColors.current.textMuted,
    focusedContainerColor = containerColor,
    unfocusedContainerColor = containerColor,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    disabledBorderColor = MaterialTheme.colorScheme.outlineVariant,
    errorBorderColor = MaterialTheme.colorScheme.error,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledLabelColor = LocalLedgerColors.current.textMuted,
    errorLabelColor = MaterialTheme.colorScheme.error,
    focusedPlaceholderColor = LocalLedgerColors.current.textMuted,
    unfocusedPlaceholderColor = LocalLedgerColors.current.textMuted,
    disabledPlaceholderColor = LocalLedgerColors.current.textSubtle,
    focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
    unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    cursorColor = MaterialTheme.colorScheme.primary,
    errorCursorColor = MaterialTheme.colorScheme.error
)

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
fun LedgerTheme(
    darkTheme: Boolean? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    remember(context) { ThemePreferenceStore.ensureLoaded(context) }
    val themeMode by ThemePreferenceStore.mode.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val useDarkTheme = darkTheme ?: when (themeMode) {
        ThemePreferenceStore.MODE_DARK -> true
        ThemePreferenceStore.MODE_LIGHT -> false
        else -> systemDark
    }

    val colorScheme = if (useDarkTheme) DarkColorScheme else LightColorScheme
    val extendedColors = if (useDarkTheme) DarkLedgerExtendedColors else LightLedgerExtendedColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = colorScheme.surface.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = colorScheme.surface.toArgb()
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !useDarkTheme
            insetsController.isAppearanceLightNavigationBars = !useDarkTheme
        }
    }

    CompositionLocalProvider(LocalLedgerColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
