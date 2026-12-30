package com.voxforge.studio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object VoxColors {
    val Chassis = Color(0xFF0F1012)
    val Surface = Color(0xFF16181C)
    val Elevated = Color(0xFF1D2025)
    val Input = Color(0xFF101215)
    val Border = Color(0x18FFF8EB)
    val BorderStrong = Color(0x2EFFF8EB)
    val TextPrimary = Color(0xFFF2EDE3)
    val TextSecondary = Color(0xFFA19C92)
    val TextMuted = Color(0xFF6C6860)
    val Amber = Color(0xFFE59A3C)
    val AmberSoft = Color(0x24E59A3C)
    val Ready = Color(0xFF52B788)
    val ReadySoft = Color(0x2252B788)
    val Danger = Color(0xFFD96B6B)
}

private val VoxColorScheme = darkColorScheme(
    primary = VoxColors.Amber,
    onPrimary = Color(0xFF15120D),
    secondary = VoxColors.Ready,
    background = VoxColors.Chassis,
    onBackground = VoxColors.TextPrimary,
    surface = VoxColors.Surface,
    onSurface = VoxColors.TextPrimary,
    surfaceVariant = VoxColors.Elevated,
    onSurfaceVariant = VoxColors.TextSecondary,
    error = VoxColors.Danger,
)

@Composable
fun VoxForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VoxColorScheme,
        content = content,
    )
}
