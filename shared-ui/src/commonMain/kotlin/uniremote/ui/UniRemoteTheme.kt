package uniremote.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Palette monocromatica: un solo accento discreto. */
object UniColors {
    val Ink = Color(0xFF0E0E10)
    val Surface = Color(0xFF18181C)
    val SurfaceHigh = Color(0xFF202026)
    val SurfacePressed = Color(0xFF2A2A32)
    val Outline = Color(0xFF2A2A31)
    val TextPrimary = Color(0xFFF4F4F5)
    val TextSecondary = Color(0xFFA1A1AA)
    val TextMuted = Color(0xFF71717A)
    val Accent = Color(0xFF7AB8FF)
    val Error = Color(0xFFF3B0B0)
}

private val UniColorScheme = darkColorScheme(
    primary = UniColors.Accent,
    onPrimary = UniColors.Ink,
    primaryContainer = UniColors.SurfaceHigh,
    onPrimaryContainer = UniColors.Accent,
    secondary = UniColors.TextSecondary,
    onSecondary = UniColors.Ink,
    background = UniColors.Ink,
    onBackground = UniColors.TextPrimary,
    surface = UniColors.Surface,
    onSurface = UniColors.TextPrimary,
    surfaceVariant = UniColors.SurfaceHigh,
    onSurfaceVariant = UniColors.TextSecondary,
    outline = UniColors.Outline,
    outlineVariant = UniColors.Outline,
    error = UniColors.Error,
    onError = UniColors.Ink,
)

@Composable
fun UniRemoteTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = UniColorScheme, content = content)
}
