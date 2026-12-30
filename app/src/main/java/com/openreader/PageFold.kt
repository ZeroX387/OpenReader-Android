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

// Keep exactly one outgoing page with its own text layout. A recorded parent
// layer would still refer to the live child's translated text after a turn.
@Composable
internal fun PageFold(page: Int, origin: Int?, turn: Int, enabled: Boolean, paper: Color,
                      render: @Composable (Int) -> Unit) {
    render(page)
    if (origin == null || !enabled || origin == page || !ValueAnimator.areAnimatorsEnabled()) return
    val progress = remember(turn) { Animatable(0f) }
    var done by remember(turn) { mutableStateOf(false) }
    LaunchedEffect(turn) {
        progress.animateTo(1f, tween(340))
        done = true
    }
    if (done) return
    val forward = turn > 0
    Box(Modifier.fillMaxSize().clearAndSetSemantics { }.drawWithContent {
        val t = progress.value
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
        key(origin) { render(origin) }
    }
}
