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
fun CleanCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(16.dp),
        color = VoxColors.Card,
        border = BorderStroke(1.dp, VoxColors.Border),
        shadowElevation = 0.5.dp,
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun CleanChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) VoxColors.Primary else VoxColors.Soft
    val fg = if (selected) Color.White else VoxColors.Subtext
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
fun CleanChipRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (id, label) ->
            CleanChip(label = label, selected = id == selected, onClick = { onSelect(id) })
        }
    }
}

@Composable
fun FriendlySlider(
    title: String,
    leftLabel: String,
    rightLabel: String,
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
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text)
            Text(readout, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Primary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = VoxColors.Primary,
                activeTrackColor = VoxColors.Primary,
                inactiveTrackColor = VoxColors.Border,
            ),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(leftLabel, fontSize = 11.5.sp, color = VoxColors.Muted)
            Text(rightLabel, fontSize = 11.5.sp, color = VoxColors.Muted)
        }
    }
}

@Composable
fun CleanTextField(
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
        if (label.isNotBlank()) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text)
            Spacer(Modifier.height(6.dp))
        }
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = if (placeholder.isNotBlank()) {
                { Text(placeholder, color = VoxColors.Muted, fontSize = 14.sp) }
            } else null,
            singleLine = singleLine,
            minLines = minLines,
            textStyle = TextStyle(
                color = VoxColors.Text,
                fontSize = if (mono) 12.5.sp else 15.sp,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                lineHeight = if (mono) 18.sp else 21.sp,
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = VoxColors.Soft,
                unfocusedContainerColor = VoxColors.Soft,
                focusedBorderColor = VoxColors.Primary,
                unfocusedBorderColor = Color.Transparent,
                cursorColor = VoxColors.Primary,
            ),
            shape = RoundedCornerShape(12.dp),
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
            .height(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(VoxColors.Soft)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (size.width > 0) onSeek((offset.x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 6.dp, vertical = 4.dp)) {
            val count = if (peaks.isNotEmpty()) peaks.size else 56
            val gap = 2.dp.toPx()
            val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(1.8f)
            val mid = size.height / 2f
            for (i in 0 until count) {
                val p = if (peaks.isNotEmpty()) peaks[i] else (0.18f + 0.08f * sin(i * 0.4)).toFloat()
                val h = (p * size.height).coerceAtLeast(2.dp.toPx())
                val x = i * (barW + gap)
                val played = i.toFloat() / count <= progress
                val color = if (peaks.isEmpty()) Color(0xFFD5DCE6)
                else if (played) VoxColors.Primary else Color(0xFFCBD5E1)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, mid - h / 2f),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }
    }
}

fun formatSec(sec: Float): String {
    val s = sec.coerceAtLeast(0f)
    val mins = (s / 60).toInt()
    val rem = (s - mins * 60).toInt()
    return "%d:%02d".format(mins, rem)
}
