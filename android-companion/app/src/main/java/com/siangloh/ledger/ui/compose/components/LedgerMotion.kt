package com.siangloh.ledger.ui.compose.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp

/**
 * Fintech-grade unified motion tokens and reusable transition helpers.
 */
object LedgerMotion {
    const val DurationFast = 160
    const val DurationStandard = 220
    const val DurationMedium = 280
    const val DurationBar = 420
    const val DurationExitFast = 140
    const val DurationExitStandard = 180

    val StandardEasing = FastOutSlowInEasing

    val PillSpring = spring<Dp>(
        dampingRatio = 0.82f,
        stiffness = Spring.StiffnessMediumLow
    )

    val BarTween = tween<Float>(
        durationMillis = DurationBar,
        easing = FastOutSlowInEasing
    )

    fun periodLabelTransition(direction: Int): ContentTransform {
        val dir = if (direction >= 0) 1 else -1
        return (slideInHorizontally(tween(DurationStandard, easing = StandardEasing)) { dir * it / 3 } +
            fadeIn(tween(DurationExitStandard)))
            .togetherWith(
                slideOutHorizontally(tween(DurationExitStandard, easing = StandardEasing)) { -dir * it / 3 } +
                    fadeOut(tween(DurationExitFast))
            )
    }

    fun expandEnter(): EnterTransition =
        expandVertically(tween(240, easing = StandardEasing)) + fadeIn(tween(200))

    fun expandExit(): ExitTransition =
        shrinkVertically(tween(DurationExitStandard, easing = StandardEasing)) + fadeOut(tween(DurationExitFast))

    fun pageTransition(forward: Boolean): ContentTransform =
        (slideInHorizontally(tween(300, easing = StandardEasing)) { if (forward) it else -it } +
            fadeIn(tween(DurationStandard)))
            .togetherWith(
                slideOutHorizontally(tween(300, easing = StandardEasing)) { if (forward) -it / 4 else it / 4 } +
                    fadeOut(tween(DurationExitStandard))
            )
}

@Composable
fun rememberAnimatedProgress(
    target: Float,
    label: String = "progress"
): Float {
    val safeTarget = if (target.isNaN() || target.isInfinite()) 0f else target.coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = safeTarget,
        animationSpec = LedgerMotion.BarTween,
        label = label
    )
    return animated
}

@Composable
fun LedgerExpandChevron(
    expanded: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(LedgerMotion.DurationStandard, easing = LedgerMotion.StandardEasing),
        label = "expandChevronRotation"
    )
    Icon(
        imageVector = Icons.Rounded.KeyboardArrowDown,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.graphicsLayer { rotationZ = rotation }
    )
}
