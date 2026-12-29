package dev.oalabs.isik.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** OA Labs tasarım sisteminin renkleri. */
object Oa {
    val Bg = Color(0xFF0D0F16)
    val Bg2 = Color(0xFF11131C)
    val Surface = Color(0xFF151824)
    val Surface2 = Color(0xFF1C2030)
    val Line = Color(0xFF1E2232)
    val Border = Color(0xFF262B3D)
    val Border2 = Color(0xFF2A2F43)
    val Text = Color(0xFFEEEAE2)
    val Text2 = Color(0xFFB7BACA)
    val Muted = Color(0xFF9EA2B3)
    val Faint = Color(0xFF7E8296)
    val Amber = Color(0xFFF2A541)
    val AmberInk = Color(0xFF14110A)
    val Green = Color(0xFF5BC48C)
    val Danger = Color(0xFFF08A7E)
    val SoonInk = Color(0xFF7CC88A)
    val SoonBorder = Color(0xFF3E5A46)
}

@Composable
fun OaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Oa.Amber,
            onPrimary = Oa.AmberInk,
            background = Oa.Bg,
            onBackground = Oa.Text,
            surface = Oa.Surface,
            onSurface = Oa.Text,
            surfaceVariant = Oa.Surface2,
            onSurfaceVariant = Oa.Text2,
            outline = Oa.Border2,
            error = Oa.Danger,
        ),
        content = content,
    )
}
