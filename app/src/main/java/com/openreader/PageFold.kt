package com.openreader

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlin.math.abs
import kotlin.math.sin
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.util.VelocityTracker

internal class Pull(val target: Int) {
    var fraction by mutableFloatStateOf(0f)
    var returning by mutableStateOf(false)
}

internal fun completePull(fraction: Float, velocityWidths: Float): Boolean =
    fraction >= 0.08f && velocityWidths > -0.8f &&
        (fraction >= 0.40f || velocityWidths >= 0.95f)

internal suspend fun PointerInputScope.trackPage(
    page: Int, count: Int, animate: Boolean,
    preview: (Pull?) -> Unit, commit: (Int, Float) -> Unit
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
            if (change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis)
                change.consume()
        } ?: return@awaitEachGesture
        val direction = if (first.position.x < down.position.x) 1 else -1
        val target = page + direction
        val width = size.width.coerceAtLeast(1).toFloat()
        val live = animate && ValueAnimator.areAnimatorsEnabled()
        val pull = Pull(target)
        val valid = target in 0 until count
        preview(if (valid && live) pull else null)
        var point = first
        var released = false
        while (true) {
            tracker.addPosition(point.uptimeMillis, point.position)
            pull.fraction = ((down.position.x - point.position.x) * direction / width).coerceIn(0f, 1f)
            if (!point.pressed) {
                released = true
                break
            }
            val event = awaitPointerEvent()
            val next = event.changes.singleOrNull() ?: break
            if (next.id != down.id || next.isConsumed) break
            next.consume()
            point = next
        }
        val velocity = -direction * tracker.calculateVelocity().x / width
        if (released && valid && completePull(pull.fraction, velocity)) {
            preview(null)
            commit(target, if (live) pull.fraction else 0f)
        } else if (valid && live) pull.returning = true
    }
}

// During a pull the persisted page is still the front sheet. Only release
// transfers ownership to the destination. Discarded gestures never navigate.
@Composable
internal fun PageFold(page: Int, origin: Int?, turn: Int, enabled: Boolean, paper: Color,
                      pull: Pull?, start: Float, clear: (Pull) -> Unit, render: @Composable (Int) -> Unit) {
    if (pull != null) {
        Box(Modifier.clearAndSetSemantics { }) { render(pull.target) }
        val rebound = remember(pull) { Animatable(0f) }
        if (pull.returning) LaunchedEffect(pull) {
            rebound.snapTo(pull.fraction)
            rebound.animateTo(0f, tween(165))
            clear(pull)
        }
        Sheet(pull.target > page, paper, {
            if (pull.returning && rebound.isRunning) rebound.value else pull.fraction
        }) { render(page) }
        return
    }
    render(page)
    if (origin == null || !enabled || origin == page || !ValueAnimator.areAnimatorsEnabled()) return
    val progress = remember(turn) { Animatable(start) }
    var done by remember(turn) { mutableStateOf(false) }
    LaunchedEffect(turn) {
        progress.animateTo(1f, tween(((1f - start) * 340).toInt().coerceAtLeast(1)))
        done = true
    }
    if (!done) Sheet(turn > 0, paper, { progress.value }) { render(origin) }
}

@Composable
private fun Sheet(forward: Boolean, paper: Color, fraction: () -> Float, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().clearAndSetSemantics { }.drawWithContent {
        val t = fraction()
        if (t < 1f) {
            val curl = sin(Math.PI * t).toFloat()
            val w = size.width
            val h = size.height
            val x = if (forward) w * (1 - t) else w * t
            val bend = w * 0.085f * curl * if (forward) 1f else -1f
            val edge = if (forward) 0f else w
            val sheet = Path().apply {
                moveTo(edge, 0f)
                lineTo(x + bend, 0f)
                quadraticBezierTo(x, h * 0.7f, x - bend, h)
                lineTo(edge, h)
                close()
            }
            clipPath(sheet) { this@drawWithContent.drawContent() }
            if (curl > 0.001f) {
                val shade = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.20f),
                    paper, Color.Black.copy(alpha = 0.14f), Color.Transparent), x - abs(bend), x + abs(bend))
                val fold = Path().apply {
                    moveTo(x + bend, 0f)
                    quadraticBezierTo(x, h * 0.7f, x - bend, h)
                    lineTo(x + bend, h)
                    close()
                }
                clipPath(fold) {
                    drawRect(paper)
                    drawRect(shade, Offset(x - abs(bend), 0f), Size(2 * abs(bend), h))
                }
            }
        }
    }.background(paper)) {
        content()
    }
}
