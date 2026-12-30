package com.voxforge.studio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object VoxColors {
    val Bg = Color(0xFFF6F8FB)
    val Card = Color(0xFFFFFFFF)
    val Soft = Color(0xFFF1F4F9)
    val Border = Color(0xFFE5EAF2)
    val Text = Color(0xFF111827)
    val Subtext = Color(0xFF5A6577)
    val Muted = Color(0xFF8C96A6)
    val Primary = Color(0xFF2563EB)
    val PrimaryDark = Color(0xFF1D4ED8)
    val PrimarySoft = Color(0xFFEFF6FF)
    val Green = Color(0xFF16A34A)
    val GreenSoft = Color(0xFFECFDF3)
    val Danger = Color(0xFFDC2626)
    val DangerSoft = Color(0xFFFEF2F2)

    fun moodBadgeColors(mood: String): Pair<Color, Color> = when (mood.lowercase()) {
        "happy", "excited" -> Color(0xFFFEF3C7) to Color(0xFFB45309)
        "sad", "calm", "tender" -> Color(0xFFECFDF5) to Color(0xFF047857)
        "angry", "urgent" -> Color(0xFFFEE2E2) to Color(0xFFB91C1C)
        "whisper", "suspenseful", "fearful" -> Color(0xFFF1F5F9) to Color(0xFF334155)
        "dramatic", "storyteller", "authoritative" -> Color(0xFFEFF6FF) to Color(0xFF1D4ED8)
        else -> Color(0xFFF1F5F9) to Color(0xFF475569)
    }

    fun avatarColor(name: String): Color {
        val palette = listOf(
            Color(0xFF2563EB),
            Color(0xFF0D9488),
            Color(0xFFD97706),
            Color(0xFFDC2626),
            Color(0xFF4F46E5),
            Color(0xFF059669),
        )
        return palette[(name.hashCode().let { if (it < 0) -it else it }) % palette.size]
    }
}

private val VoxLightScheme = lightColorScheme(
    primary = VoxColors.Primary,
    onPrimary = Color.White,
    secondary = VoxColors.Green,
    background = VoxColors.Bg,
    onBackground = VoxColors.Text,
    surface = VoxColors.Card,
    onSurface = VoxColors.Text,
    surfaceVariant = VoxColors.Soft,
    onSurfaceVariant = VoxColors.Subtext,
    error = VoxColors.Danger,
)

@Composable
fun VoxForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VoxLightScheme,
        content = content,
    )
}
