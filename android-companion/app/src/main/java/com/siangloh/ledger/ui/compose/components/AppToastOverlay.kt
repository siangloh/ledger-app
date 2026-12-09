package com.siangloh.ledger.ui.compose.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.siangloh.ledger.ui.compose.theme.LocalLedgerColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

enum class AppToastType {
    SUCCESS,
    ERROR,
    INFO
}

data class AppToastMessage(
    val id: Long,
    val text: String,
    val type: AppToastType,
    val durationMs: Long
)

object AppToastManager {
    private const val SHORT_DURATION_MS = 2400L
    private const val LONG_DURATION_MS = 3400L

    private val idGenerator = AtomicLong(0L)
    private val _currentToast = MutableStateFlow<AppToastMessage?>(null)
    val currentToast: StateFlow<AppToastMessage?> = _currentToast.asStateFlow()

    private val errorKeywords = listOf(
        "失败", "错误", "无效", "无法", "不能为空", "请输入",
        "fail", "error", "invalid", "unable", "please enter",
        "gagal", "ralat", "tidak sah", "sila masukkan",
        "❌"
    )

    private val successKeywords = listOf(
        "成功", "已保存", "已更新", "已删除", "已恢复", "已同步",
        "已记录", "已添加", "已存入", "已动用", "已开启", "已关闭",
        "已清除", "已归类",
        "saved", "updated", "deleted", "restored", "synced",
        "recorded", "added", "deposited", "withdrew", "enabled",
        "disabled", "cleared",
        "berjaya", "disimpan", "dikemas kini", "dipadam", "dipulihkan",
        "✓", "✅"
    )

    private val leadingPrefixRegex = Regex("^(?:✓|✅|❌|⚠️)\\s*")

    fun show(
        message: String,
        type: AppToastType? = null,
        isLong: Boolean = false
    ) {
        val trimmed = message.trim()
        if (trimmed.isEmpty()) return

        val resolvedType = type ?: classify(trimmed)
        val cleanedText = trimmed.replaceFirst(leadingPrefixRegex, "").trim().ifEmpty { trimmed }
        val durationMs = if (isLong) LONG_DURATION_MS else SHORT_DURATION_MS

        _currentToast.value = AppToastMessage(
            id = idGenerator.incrementAndGet(),
            text = cleanedText,
            type = resolvedType,
            durationMs = durationMs
        )
    }

    fun success(message: String, isLong: Boolean = false) {
        show(message = message, type = AppToastType.SUCCESS, isLong = isLong)
    }

    fun error(message: String, isLong: Boolean = false) {
        show(message = message, type = AppToastType.ERROR, isLong = isLong)
    }

    fun info(message: String, isLong: Boolean = false) {
        show(message = message, type = AppToastType.INFO, isLong = isLong)
    }

    fun dismiss() {
        _currentToast.value = null
    }

    internal fun dismissIfCurrent(id: Long) {
        val current = _currentToast.value
        if (current != null && current.id == id) {
            _currentToast.value = null
        }
    }

    private fun classify(message: String): AppToastType {
        val lower = message.lowercase()
        if (errorKeywords.any { lower.contains(it) }) {
            return AppToastType.ERROR
        }
        if (successKeywords.any { lower.contains(it) }) {
            return AppToastType.SUCCESS
        }
        return AppToastType.INFO
    }
}

@Composable
fun AppToastHost(modifier: Modifier = Modifier) {
    val toast by AppToastManager.currentToast.collectAsState()
    var lastToast by remember { mutableStateOf<AppToastMessage?>(null) }
    if (toast != null) {
        lastToast = toast
    }

    LaunchedEffect(toast?.id) {
        val active = toast ?: return@LaunchedEffect
        delay(active.durationMs)
        AppToastManager.dismissIfCurrent(active.id)
    }

    val colorScheme = MaterialTheme.colorScheme
    val ledgerColors = LocalLedgerColors.current
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = toast != null

    if (visibleState.currentState || visibleState.targetState) {
        Box(modifier = modifier) {
            Popup(
                alignment = Alignment.TopCenter,
                properties = PopupProperties(
                    focusable = false,
                    clippingEnabled = false
                )
            ) {
                Box(
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(top = 10.dp, start = 20.dp, end = 20.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    AnimatedVisibility(
                        visibleState = visibleState,
                        enter = slideInVertically(
                            animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
                            initialOffsetY = { -it - 40 }
                        ) + fadeIn(animationSpec = tween(durationMillis = 180)),
                        exit = slideOutVertically(
                            animationSpec = tween(durationMillis = 200),
                            targetOffsetY = { -it - 40 }
                        ) + fadeOut(animationSpec = tween(durationMillis = 160))
                    ) {
                        val displayToast = lastToast ?: return@AnimatedVisibility
                        val (accentColor, accentBg, icon) = when (displayToast.type) {
                            AppToastType.SUCCESS -> Triple(
                                ledgerColors.income,
                                ledgerColors.incomeBg,
                                Icons.Rounded.CheckCircle
                            )
                            AppToastType.ERROR -> Triple(
                                ledgerColors.expense,
                                ledgerColors.expenseBg,
                                Icons.Rounded.ErrorOutline
                            )
                            AppToastType.INFO -> Triple(
                                ledgerColors.info,
                                ledgerColors.infoBg,
                                Icons.Rounded.Info
                            )
                        }

                        Surface(
                            onClick = { AppToastManager.dismiss() },
                            shape = RoundedCornerShape(24.dp),
                            color = if (ledgerColors.isDark) Color(0xFF1E293B) else colorScheme.surface,
                            shadowElevation = 10.dp,
                            border = BorderStroke(
                                width = 1.dp,
                                color = accentColor.copy(alpha = if (ledgerColors.isDark) 0.45f else 0.25f)
                            ),
                            modifier = Modifier.widthIn(max = 420.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(accentBg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = accentColor,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = displayToast.text,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
