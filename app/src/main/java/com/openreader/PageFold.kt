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
import androidx.compose.ui.graphics.layer.drawLayer
import kotlin.math.abs
import kotlin.math.sin

// Only two reusable display lists. A cancelled animation never commits a page turn.
@Composable
internal fun Modifier.pageFold(turn: Int, enabled: Boolean, paper: Color): Modifier {
    if (!enabled || !ValueAnimator.areAnimatorsEnabled()) return this
    val first = rememberGraphicsLayer()
    val second = rememberGraphicsLayer()
    val baseline = remember { abs(turn) }
    val forward = turn > 0
    val front = if (turn % 2 == 0) first else second
    val back = if (front === first) second else first
    val progress = remember(turn) { Animatable(if (abs(turn) == baseline) 1f else 0f) }
    LaunchedEffect(turn) {
        if (progress.value < 1f) progress.animateTo(1f, tween(340))
    }
    return drawWithContent {
        front.record { this@drawWithContent.drawContent() }
        drawLayer(front)
        val t = progress.value
        if (t < 1f && back.size.width > 0) {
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
            clipPath(sheet) { drawLayer(back) }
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
    }
}
