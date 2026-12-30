package com.voxforge.studio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sin

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = VoxColors.Surface,
        border = BorderStroke(1.dp, VoxColors.Border),
    ) {
        Column(modifier = Modifier.padding(14.dp), content = content)
    }
}

@Composable
fun PillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) VoxColors.AmberSoft else VoxColors.Input
    val border = if (selected) VoxColors.Amber else VoxColors.Border
    val fg = if (selected) VoxColors.Amber else VoxColors.TextSecondary
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
fun ChipStrip(
    title: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(title, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = VoxColors.TextSecondary)
        Spacer(Modifier.height(5.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { opt ->
                PillChip(
                    label = opt.replace("_", " "),
                    selected = opt == selected,
                    onClick = { onSelect(opt) },
                )
            }
        }
    }
}

@Composable
fun SliderControl(
    label: String,
    readout: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, fontSize = 11.sp, color = VoxColors.TextSecondary, fontWeight = FontWeight.Medium)
            Text(readout, fontSize = 11.sp, color = VoxColors.Amber, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = VoxColors.Amber,
                activeTrackColor = VoxColors.Amber,
                inactiveTrackColor = VoxColors.Elevated,
            ),
            modifier = Modifier.height(28.dp),
        )
    }
}

@Composable
fun DarkField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
    mono: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(label, fontSize = 11.sp, color = VoxColors.TextSecondary, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = if (placeholder.isNotBlank()) {
                { Text(placeholder, color = VoxColors.TextMuted, fontSize = 12.sp) }
            } else null,
            singleLine = singleLine,
            minLines = minLines,
            textStyle = TextStyle(
                color = VoxColors.TextPrimary,
                fontSize = if (mono) 11.5.sp else 13.sp,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                lineHeight = if (mono) 16.sp else 18.sp,
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = VoxColors.Input,
                unfocusedContainerColor = VoxColors.Input,
                focusedBorderColor = VoxColors.Amber,
                unfocusedBorderColor = VoxColors.Border,
                cursorColor = VoxColors.Amber,
            ),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun WaveformBar(
    peaks: List<Float>,
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(VoxColors.Input)
            .border(1.dp, VoxColors.Border, RoundedCornerShape(6.dp))
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (size.width > 0) {
                        onSeek((offset.x / size.width).coerceIn(0f, 1f))
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 4.dp, vertical = 4.dp)) {
            val count = if (peaks.isNotEmpty()) peaks.size else 64
            val gap = 2.dp.toPx()
            val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(1.5f)
            val mid = size.height / 2f
            for (i in 0 until count) {
                val p = if (peaks.isNotEmpty()) peaks[i] else (0.12f + 0.06f * sin(i * 0.35)).toFloat()
                val h = (p * size.height).coerceAtLeast(2.dp.toPx())
                val x = i * (barW + gap)
                val played = i.toFloat() / count <= progress
                val color = if (peaks.isEmpty()) Color(0x18F2EDE3)
                else if (played) VoxColors.Amber else Color(0x40F2EDE3)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, mid - h / 2f),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(1.dp.toPx()),
                )
            }
            if (peaks.isNotEmpty() && progress > 0f) {
                val px = (progress * size.width).coerceIn(0f, size.width - 2f)
                drawRect(
                    color = Color(0xFFF4C27F),
                    topLeft = Offset(px, 0f),
                    size = Size(2.dp.toPx(), size.height),
                )
            }
        }
    }
}

fun formatSec(sec: Float): String {
    val s = sec.coerceAtLeast(0f)
    val mins = (s / 60).toInt()
    val rem = s - mins * 60
    return "%02d:%04.1f".format(mins, rem)
}
