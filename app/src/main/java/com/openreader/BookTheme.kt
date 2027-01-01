package com.openreader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

internal val storeInk = androidx.compose.runtime.mutableStateOf(false)
internal val monochrome get() = BuildConfig.EINK || (BuildConfig.STORE && storeInk.value)
internal val gutter = 16.dp
internal val bookGap = 12.dp

private val type = Typography().run {
    copy(headlineMedium = headlineMedium.copy(fontFamily = FontFamily.Serif),
        headlineSmall = headlineSmall.copy(fontFamily = FontFamily.Serif),
        titleLarge = titleLarge.copy(fontFamily = FontFamily.Serif))
}

private val corners get() = if (monochrome) RoundedCornerShape(2.dp) else RoundedCornerShape(12.dp)
private val shapes get() = Shapes(small = corners, medium = corners, large = corners,
    extraLarge = if (monochrome) corners else RoundedCornerShape(20.dp))

internal fun bookColors(dark: Boolean, page: Color? = null): ColorScheme {
    val ink = when {
        monochrome -> if (dark) Color.White else Color.Black
        dark -> Color(0xFFF2F0E7)
        else -> Color(0xFF192E2A)
    }
    val paper = page ?: when {
        monochrome -> if (dark) Color.Black else Color.White
        dark -> Color(0xFF121D1B)
        else -> Color(0xFFF8F6EF)
    }
    val accent = when {
        monochrome -> ink
        dark -> Color(0xFF9ADAC8)
        else -> Color(0xFF12584C)
    }
    val wash = when {
        monochrome -> paper
        dark -> Color(0xFF29483F)
        else -> Color(0xFFDCEBE4)
    }
    val panel = when {
        monochrome || page != null -> paper
        dark -> Color(0xFF1E2E2B)
        else -> Color(0xFFFFFEFA)
    }
    val line = if (monochrome) ink else if (dark) Color(0xFF596A64) else Color(0xFFC7D1CA)
    val muted = if (monochrome) ink else if (dark) Color(0xFFC1CEC6) else Color(0xFF455650)
    val reverse = if (dark) Color.Black else Color.White
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        background = paper, onBackground = ink, surface = paper, onSurface = ink,
        surfaceContainerLowest = panel, surfaceContainerLow = panel, surfaceContainer = panel,
        surfaceContainerHigh = panel, surfaceContainerHighest = panel, surfaceTint = paper,
        surfaceVariant = wash, onSurfaceVariant = muted, outline = muted, outlineVariant = line,
        primary = accent, onPrimary = reverse, primaryContainer = wash, onPrimaryContainer = ink,
        secondary = accent, onSecondary = reverse, secondaryContainer = if (monochrome) ink else wash,
        onSecondaryContainer = if (monochrome) reverse else ink, inversePrimary = paper,
        tertiary = accent, onTertiary = reverse, tertiaryContainer = wash, onTertiaryContainer = ink)
}

@Composable
internal fun BookTheme(colors: ColorScheme, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = type, shapes = shapes, content = content)
}

@Composable
internal fun BookSpine(title: String) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(colors.secondaryContainer)) {
        Spacer(Modifier.padding(start = 6.dp).width(1.dp).fillMaxHeight().background(colors.onSecondaryContainer))
        Text(title.trim().let { it.take(if (it.firstOrNull()?.isHighSurrogate() == true) 2 else 1) }.uppercase(), Modifier.align(Alignment.Center),
            style = MaterialTheme.typography.headlineMedium, color = colors.onSecondaryContainer)
    }
}
