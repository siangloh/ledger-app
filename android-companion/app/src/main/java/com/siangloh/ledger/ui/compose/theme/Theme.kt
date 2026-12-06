package com.siangloh.ledger.ui.compose.theme

import android.content.Context
import android.util.Log
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
    onSurfaceVariant = Slate700,
    surfaceTint = Color.Transparent,
    surfaceContainer = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White,
    outline = Slate200,
    error = ExpenseRed,
    onError = Color.White
)

val DarkColorScheme = darkColorScheme(
    primary = Teal300,
    onPrimary = Teal900,
    primaryContainer = Teal800,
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
    error = Color(0xFFF87171),
    onError = DarkBgSlate
)

@Composable
fun ledgerInputColors(
    containerColor: Color = MaterialTheme.colorScheme.surface
) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    focusedContainerColor = containerColor,
    unfocusedContainerColor = containerColor,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedPlaceholderColor = Slate400,
    unfocusedPlaceholderColor = Slate400,
    cursorColor = MaterialTheme.colorScheme.primary
)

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

    MaterialTheme(
        colorScheme = if (useDarkTheme) DarkColorScheme else LightColorScheme,
        content = content
    )
}
