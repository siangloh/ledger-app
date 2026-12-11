package com.siangloh.ledger.ui.components

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit

/**
 * Shared fintech-grade motion tokens & transitions for Compose Multiplatform (Android & iOS).
 */
object SharedMotion {
    const val DurationFast = 160
    const val DurationStandard = 220
    const val DurationMedium = 280
    const val DurationBar = 420
    const val DurationExitFast = 140
    const val DurationExitStandard = 180

    val StandardEasing = FastOutSlowInEasing

    val PillSpring = spring<Dp>(
        dampingRatio = Spring.DampingRatioNoBouncy,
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
}

@Composable
fun rememberAnimatedProgress(
    target: Float,
    label: String = "progress"
): Float {
    val animated by animateFloatAsState(
        targetValue = target.coerceIn(0f, 1f),
        animationSpec = SharedMotion.BarTween,
        label = label
    )
    return animated
}

@Composable
fun SharedAnimatedAmountText(
    text: String,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    modifier: Modifier = Modifier,
    maxLines: Int = 1
) {
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 4 })
                .togetherWith(fadeOut(tween(140)) + slideOutVertically(tween(140)) { -it / 4 })
        },
        modifier = modifier,
        label = "shared_animated_amount"
    ) { targetText ->
        Text(
            text = targetText,
            style = style,
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}
