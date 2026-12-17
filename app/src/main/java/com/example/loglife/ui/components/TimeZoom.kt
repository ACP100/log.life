package com.example.loglife.ui.components

import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.example.loglife.ui.history.HistoryPeriod
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Where one step of the time zoom lands. */
sealed interface ZoomStop {
    data object Today : ZoomStop
    data class Period(val period: HistoryPeriod, val anchor: LocalDate) : ZoomStop
}

/**
 * One zoom step from the Today screen ([period] null) or a History period.
 * Out: Today → Week → Month → Year. In walks back down; a day that is today lands
 * on the Today screen. Null at either end.
 */
fun zoomStep(period: HistoryPeriod?, anchor: LocalDate, today: LocalDate, out: Boolean): ZoomStop? {
    if (period == null) return if (out) ZoomStop.Period(HistoryPeriod.WEEK, today) else null
    val next = HistoryPeriod.entries.getOrNull(period.ordinal + if (out) 1 else -1) ?: return null
    return if (next == HistoryPeriod.DAY && anchor == today) ZoomStop.Today else ZoomStop.Period(next, anchor)
}

/** Zoom depth for transitions: Today and Day are 0, Year is 3. */
fun zoomDepth(period: HistoryPeriod?): Int = period?.ordinal ?: 0

/** Zooming out shrinks the old view and brings the new one in from larger; in is the reverse. */
fun zoomTransition(from: Int?, to: Int?): ContentTransform {
    if (from == null || to == null || from == to) return fadeIn(tween(220)) togetherWith fadeOut(tween(160))
    val out = to > from
    return (scaleIn(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow), initialScale = if (out) 1.2f else 0.8f) +
        fadeIn(tween(260))) togetherWith
        (scaleOut(tween(260), targetScale = if (out) 0.8f else 1.2f) + fadeOut(tween(200)))
}

/**
 * Two-finger pinch over [content]: the content follows the pinch a little, and past a
 * threshold [onZoom] is called (out = fingers closing). [onZoom] returns false at the
 * end of the scale, and the content springs back. One-finger gestures pass straight through.
 */
@Composable
fun PinchZoomBox(
    enabled: Boolean,
    onZoom: (out: Boolean) -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val zoom by rememberUpdatedState(onZoom)
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(enabled) {
        if (!enabled) scale.snapTo(1f)
    }
    Box(
        modifier
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var total = 1f
                    var pinching = false
                    var completed = false
                    var snapJob: Job? = null
                    var latestTarget = 1f
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (!pinching && event.changes.count { it.pressed } >= 2) pinching = true
                            if (pinching) {
                                total *= event.calculateZoom()
                                // Once pinching, the gesture is ours until every finger lifts, so lists don't jump.
                                event.changes.forEach { it.consume() }
                                latestTarget = (1f + (total - 1f) * 0.35f).coerceIn(0.85f, 1.15f)
                                if (snapJob?.isActive != true) {
                                    snapJob = scope.launch { scale.snapTo(latestTarget) }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        completed = true
                        if (pinching) {
                            snapJob?.cancel()
                            val committed = when {
                                total < ZOOM_OUT_AT -> zoom(true)
                                total > ZOOM_IN_AT -> zoom(false)
                                else -> false
                            }
                            if (committed) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            // A committed zoom hands off to the screen transition; otherwise bounce back.
                            scope.launch {
                                if (committed) scale.snapTo(1f)
                                else scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium))
                            }
                        }
                    } finally {
                        snapJob?.cancel()
                        if (!completed && pinching) {
                            scope.launch { scale.snapTo(1f) }
                        }
                    }
                }
            }
            // Screen readers can't pinch: the same steps as actions.
            .semantics {
                if (enabled) customActions = listOf(
                    CustomAccessibilityAction("Zoom out in time") { zoom(true) },
                    CustomAccessibilityAction("Zoom in in time") { zoom(false) }
                )
            }
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
    ) { content() }
}

private const val ZOOM_OUT_AT = 0.8f
private const val ZOOM_IN_AT = 1.25f
