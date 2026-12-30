package com.voxforge.studio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voxforge.studio.engine.DeviceTtsEngine
import com.voxforge.studio.engine.DeviceVoiceInfo
import com.voxforge.studio.model.EngineConfig
import com.voxforge.studio.model.ExpressionCatalog
import com.voxforge.studio.model.LlmPromptBuilder
import com.voxforge.studio.model.NarrationScript
import com.voxforge.studio.model.NarrationSegment
import com.voxforge.studio.model.RenderedExport
import com.voxforge.studio.model.SampleTemplates

private val BG_OPTIONS = listOf(
    "none" to "None",
    "rain" to "Rain",
    "warm_room" to "Room",
    "cinematic_drone" to "Drone",
    "wind" to "Wind",
)

private val FX_OPTIONS = listOf(
    "none" to "None",
    "room" to "Room",
    "hall" to "Hall",
    "phone" to "Phone",
    "radio" to "Radio",
    "soft_breath" to "Breath",
)

@Composable
fun CreateScreen(
    script: NarrationScript,
    isRendering: Boolean,
    renderProgress: String,
    hasRemoteServer: Boolean,
    onLoadSample: (SampleTemplates.Template) -> Unit,
    onEditLine: (Int) -> Unit,
    onPreviewLine: (NarrationSegment) -> Unit,
    onDeleteLine: (Int) -> Unit,
    onAddLine: () -> Unit,
    onOpenPasteDialog: () -> Unit,
    onChangeTitle: (String) -> Unit,
    onChangeBackground: (String) -> Unit,
    onGenerate: () -> Unit,
    onGenerateOnServer: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VoxColors.Bg)
            .padding(horizontal = 16.dp),
    ) {
        // Quick action pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onOpenPasteDialog,
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = VoxColors.PrimarySoft,
                    contentColor = VoxColors.Primary,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                elevation = ButtonDefaults.buttonElevation(0.dp),
            ) {
                Icon(VoxIcons.Spark, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Paste AI Script", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            SampleTemplates.ALL.forEach { tmpl ->
                CleanChip(
                    label = tmpl.title,
                    selected = false,
                    onClick = { onLoadSample(tmpl) },
                )
            }
        }

        // Clean editable title
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = script.title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = VoxColors.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${script.segments.size} line${if (script.segments.size == 1) "" else "s"} · tap any line to edit mood, pitch & speed",
                    fontSize = 12.5.sp,
                    color = VoxColors.Subtext,
                )
            }
            IconButton(
                onClick = onAddLine,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(VoxColors.Card),
            ) {
                Icon(VoxIcons.Plus, contentDescription = "Add line", tint = VoxColors.Primary, modifier = Modifier.size(20.dp))
            }
        }

        if (isRendering) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = VoxColors.PrimarySoft,
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(renderProgress.ifBlank { "Generating audio…" }, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = VoxColors.PrimaryDark)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)),
                        color = VoxColors.Primary,
                        trackColor = Color.White,
                    )
                }
            }
        }

        // Clean line cards
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            itemsIndexed(script.segments) { idx, seg ->
                val (badgeBg, badgeFg) = VoxColors.moodBadgeColors(seg.expression)
                val avatarCol = VoxColors.avatarColor(seg.speaker)
                val pitchNote = if (kotlin.math.abs(seg.pitchShiftSemitones) > 0.1f) {
                    val sign = if (seg.pitchShiftSemitones > 0) "+" else ""
                    " · Pitch $sign${"%.1f".format(seg.pitchShiftSemitones)}"
                } else ""
                val speedNote = if (kotlin.math.abs(seg.speed - 1f) > 0.03f) {
                    " · ${"%.2f".format(seg.speed)}x"
                } else ""

                CleanCard(onClick = { onEditLine(idx) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(avatarCol.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = seg.speaker.firstOrNull()?.uppercase() ?: "N",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = avatarCol,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    seg.speaker,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = VoxColors.Text,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(badgeBg)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        ExpressionCatalog.displayLabel(seg.expression),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = badgeFg,
                                    )
                                }
                            }
                            if (pitchNote.isNotEmpty() || speedNote.isNotEmpty()) {
                                Text(
                                    (pitchNote + speedNote).removePrefix(" · "),
                                    fontSize = 11.5.sp,
                                    color = VoxColors.Muted,
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(VoxColors.Soft)
                                .clickable { onPreviewLine(seg) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(VoxIcons.Play, contentDescription = "Test line", tint = VoxColors.Primary, modifier = Modifier.size(16.dp))
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable { onDeleteLine(idx) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(VoxIcons.Trash, contentDescription = "Delete line", tint = VoxColors.Muted, modifier = Modifier.size(16.dp))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = seg.text,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        color = VoxColors.Text,
                    )
                }
            }

            item {
                OutlinedButton(
                    onClick = onAddLine,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, VoxColors.Border),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(VoxIcons.Plus, contentDescription = null, tint = VoxColors.Primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add another line", color = VoxColors.Primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Background sound + Generate button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Background", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Subtext)
                CleanChipRow(
                    options = BG_OPTIONS,
                    selected = script.ambience.preset,
                    onSelect = onChangeBackground,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onGenerate,
                    enabled = !isRendering && script.segments.isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = VoxColors.Primary, contentColor = Color.White),
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(VoxIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (isRendering) "Generating…" else "Generate Audio", fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                }
                if (hasRemoteServer) {
                    OutlinedButton(
                        onClick = onGenerateOnServer,
                        enabled = !isRendering && script.segments.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, VoxColors.Primary),
                        modifier = Modifier.height(52.dp),
                    ) {
                        Text("PC Server", color = VoxColors.Primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LineEditorSheet(
    segment: NarrationSegment,
    onDismiss: () -> Unit,
    onSave: (NarrationSegment) -> Unit,
    onTestLine: (NarrationSegment) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(segment) { mutableStateOf(segment) }
    var showMore by remember { mutableStateOf(false) }

    val currentFx = when {
        draft.effects.telephone -> "phone"
        draft.effects.radio -> "radio"
        draft.effects.reverb in listOf("room", "hall") -> draft.effects.reverb ?: "none"
        draft.vocalCue == "soft_breath" -> "soft_breath"
        else -> "none"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = VoxColors.Card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Edit Line", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = VoxColors.Text)

            CleanTextField(
                label = "What should be spoken?",
                value = draft.text,
                onValueChange = { draft = draft.copy(text = it) },
                singleLine = false,
                minLines = 3,
                placeholder = "Type your line here…",
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mood", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExpressionCatalog.SIMPLE_MOODS.forEach { (id, label) ->
                        CleanChip(
                            label = label,
                            selected = draft.expression == id,
                            onClick = { draft = draft.copy(expression = id) },
                        )
                    }
                }
            }

            FriendlySlider(
                title = "Pitch",
                leftLabel = "Deeper",
                rightLabel = "Higher",
                readout = when {
                    draft.pitchShiftSemitones < -0.1f -> "${"%.1f".format(draft.pitchShiftSemitones)}"
                    draft.pitchShiftSemitones > 0.1f -> "+${"%.1f".format(draft.pitchShiftSemitones)}"
                    else -> "Normal"
                },
                value = draft.pitchShiftSemitones,
                range = -6f..6f,
                onValueChange = { draft = draft.copy(pitchShiftSemitones = it) },
            )

            FriendlySlider(
                title = "Speed",
                leftLabel = "Slower",
                rightLabel = "Faster",
                readout = "${"%.2f".format(draft.speed)}x",
                value = draft.speed,
                range = 0.65f..1.5f,
                onValueChange = { draft = draft.copy(speed = it) },
            )

            TextButton(onClick = { showMore = !showMore }, contentPadding = PaddingValues(0.dp)) {
                Text(
                    if (showMore) "Hide extra options" else "More options (speaker, pause, effect)",
                    color = VoxColors.Primary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                )
            }

            if (showMore) {
                CleanTextField(
                    label = "Speaker Name",
                    value = draft.speaker,
                    onValueChange = { draft = draft.copy(speaker = it) },
                    placeholder = "Narrator",
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Voice Effect", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text)
                    CleanChipRow(
                        options = FX_OPTIONS,
                        selected = currentFx,
                        onSelect = { fx ->
                            draft = when (fx) {
                                "phone" -> draft.copy(vocalCue = "none", effects = draft.effects.copy(telephone = true, radio = false, reverb = null))
                                "radio" -> draft.copy(vocalCue = "none", effects = draft.effects.copy(radio = true, telephone = false, reverb = null))
                                "room", "hall" -> draft.copy(vocalCue = "none", effects = draft.effects.copy(reverb = fx, telephone = false, radio = false))
                                "soft_breath" -> draft.copy(vocalCue = "soft_breath", effects = draft.effects.copy(telephone = false, radio = false, reverb = null))
                                else -> draft.copy(vocalCue = "none", effects = draft.effects.copy(telephone = false, radio = false, reverb = null))
                            }
                        },
                    )
                }
                FriendlySlider(
                    title = "Pause After Line",
                    leftLabel = "None",
                    rightLabel = "1.5s",
                    readout = "${draft.pauseAfterMs ?: 380} ms",
                    value = (draft.pauseAfterMs ?: 380).toFloat(),
                    range = 0f..1500f,
                    onValueChange = { draft = draft.copy(pauseAfterMs = it.toInt()) },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onTestLine(draft) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, VoxColors.Border),
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(VoxIcons.Play, contentDescription = null, tint = VoxColors.Primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Test Line", color = VoxColors.Text, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { onSave(draft) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = VoxColors.Primary, contentColor = Color.White),
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Text("Save Line", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun AiPromptScreen(
    onCopyPrompt: (String) -> Unit,
    onPasteReply: () -> Unit,
) {
    var topic by remember { mutableStateOf("") }
    var style by remember { mutableStateOf("Story") }
    var length by remember { mutableStateOf("Short (20–30 sec)") }
    var language by remember { mutableStateOf("English") }
    var speakers by remember { mutableStateOf(2) }

    val prompt = remember(topic, style, length, language, speakers) {
        LlmPromptBuilder.build(topic, style, length, language, speakers)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VoxColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column {
            Text("Create with Any AI", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = VoxColors.Text)
            Spacer(Modifier.height(2.dp))
            Text(
                "Copy a short prompt into ChatGPT, Gemini, or Claude, then paste its answer back.",
                fontSize = 14.sp,
                color = VoxColors.Subtext,
            )
        }

        CleanCard {
            CleanTextField(
                label = "What is your audio about?",
                value = topic,
                onValueChange = { topic = it },
                placeholder = "e.g. A suspenseful 20-second story about a mystery knock at midnight…",
                singleLine = false,
                minLines = 3,
            )
            Spacer(Modifier.height(14.dp))
            Text("Style", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text)
            Spacer(Modifier.height(6.dp))
            CleanChipRow(
                options = listOf("Story" to "Story", "Podcast" to "Podcast", "Reel / Short" to "Reel", "Calm Talk" to "Calm"),
                selected = style,
                onSelect = { style = it },
            )
            Spacer(Modifier.height(14.dp))
            Text("Length", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text)
            Spacer(Modifier.height(6.dp))
            CleanChipRow(
                options = listOf(
                    "Short (20–30 sec)" to "Short",
                    "Medium (45–60 sec)" to "Medium",
                    "Long (1–2 min)" to "Long",
                ),
                selected = length,
                onSelect = { length = it },
            )
            Spacer(Modifier.height(14.dp))
            Text("Voices", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 3).forEach { n ->
                    CleanChip(label = if (n == 1) "1 voice" else "$n voices", selected = speakers == n, onClick = { speakers = n })
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("Language", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text)
            Spacer(Modifier.height(6.dp))
            CleanChipRow(
                options = listOf("English" to "English", "Hindi" to "Hindi", "Hinglish" to "Hinglish", "Spanish" to "Spanish"),
                selected = language,
                onSelect = { language = it },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { onCopyPrompt(prompt) },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = VoxColors.Primary, contentColor = Color.White),
                modifier = Modifier.weight(1f).height(50.dp),
            ) {
                Icon(VoxIcons.Copy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("1. Copy Prompt", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            OutlinedButton(
                onClick = onPasteReply,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, VoxColors.Primary),
                modifier = Modifier.weight(1f).height(50.dp),
            ) {
                Text("2. Paste AI Reply", color = VoxColors.Primary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }

        CleanCard {
            Text("Simple Prompt Preview", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Primary)
            Spacer(Modifier.height(8.dp))
            Text(
                text = prompt,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = VoxColors.Subtext,
                lineHeight = 17.sp,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun SavedScreen(
    exports: List<RenderedExport>,
    activeId: String?,
    isPlaying: Boolean,
    onPlay: (RenderedExport) -> Unit,
    onShareWav: (RenderedExport) -> Unit,
    onShareSrt: (RenderedExport) -> Unit,
    onDelete: (RenderedExport) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VoxColors.Bg)
            .padding(16.dp),
    ) {
        Text("Saved Audio", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = VoxColors.Text)
        Text("Play or share your generated narrations.", fontSize = 14.sp, color = VoxColors.Subtext)
        Spacer(Modifier.height(14.dp))

        if (exports.isEmpty()) {
            CleanCard {
                Text("Nothing saved yet", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Go to Create and tap Generate Audio. Your files will show up here ready to play and share.",
                    fontSize = 14.sp,
                    color = VoxColors.Subtext,
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(exports) { _, exp ->
                    val active = exp.id == activeId
                    CleanCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(if (active) VoxColors.Primary else VoxColors.PrimarySoft)
                                    .clickable { onPlay(exp) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (active && isPlaying) VoxIcons.Pause else VoxIcons.Play,
                                    contentDescription = "Play",
                                    tint = if (active) Color.White else VoxColors.Primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(exp.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${exp.segmentCount} line${if (exp.segmentCount == 1) "" else "s"} · ${formatSec(exp.durationSec)}",
                                    fontSize = 12.5.sp,
                                    color = VoxColors.Muted,
                                )
                            }
                            IconButton(onClick = { onShareWav(exp) }) {
                                Icon(VoxIcons.Share, contentDescription = "Share audio", tint = VoxColors.Primary, modifier = Modifier.size(20.dp))
                            }
                            IconButton(onClick = { onDelete(exp) }) {
                                Icon(VoxIcons.Trash, contentDescription = "Delete", tint = VoxColors.Muted, modifier = Modifier.size(18.dp))
                            }
                        }
                        if (exp.srtPath != null) {
                            Spacer(Modifier.height(4.dp))
                            TextButton(onClick = { onShareSrt(exp) }, contentPadding = PaddingValues(0.dp)) {
                                Text("Share Subtitles (.srt)", fontSize = 12.5.sp, color = VoxColors.Primary, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VoicesScreen(
    config: EngineConfig,
    installedEngines: List<DeviceTtsEngine>,
    deviceVoices: List<DeviceVoiceInfo>,
    onSave: (EngineConfig) -> Unit,
    onRefresh: (String) -> Unit,
) {
    var draft by remember(config) { mutableStateOf(config) }
    var showCloud by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VoxColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column {
            Text("Voices", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = VoxColors.Text)
            Text("Works offline with your phone's voices, or connect cloud TTS.", fontSize = 14.sp, color = VoxColors.Subtext)
        }

        CleanCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Phone Voices (Offline)", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(VoxColors.GreenSoft)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text("Ready", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Green)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("${deviceVoices.size} voice(s) available on this phone.", fontSize = 13.sp, color = VoxColors.Subtext)
            if (installedEngines.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                installedEngines.forEach { e ->
                    val selected = draft.systemTtsPackage == e.packageName
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) VoxColors.PrimarySoft else VoxColors.Soft)
                            .clickable {
                                draft = draft.copy(systemTtsPackage = e.packageName)
                                onRefresh(e.packageName)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(e.label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = if (selected) VoxColors.Primary else VoxColors.Text)
                        if (selected) Text("Selected", fontSize = 12.sp, color = VoxColors.Primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { onRefresh(draft.systemTtsPackage) },
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, VoxColors.Border),
            ) {
                Text("Refresh Voices", color = VoxColors.Text, fontSize = 13.sp)
            }
        }

        CleanCard(onClick = { showCloud = !showCloud }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Connect Cloud or PC Server", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text)
                    Text("Optional: OpenAI, ElevenLabs, Azure, Google, or VoxForge PC", fontSize = 12.5.sp, color = VoxColors.Subtext)
                }
                Text(if (showCloud) "Hide" else "Open", fontSize = 13.sp, color = VoxColors.Primary, fontWeight = FontWeight.SemiBold)
            }
            if (showCloud) {
                Spacer(Modifier.height(14.dp))
                CleanTextField("VoxForge PC Server URL", draft.voxforgeServerUrl, { draft = draft.copy(voxforgeServerUrl = it) }, placeholder = "http://192.168.1.50:8765")
                Spacer(Modifier.height(10.dp))
                CleanTextField("OpenAI API Key", draft.openaiApiKey, { draft = draft.copy(openaiApiKey = it) }, placeholder = "sk-...")
                Spacer(Modifier.height(10.dp))
                CleanTextField("ElevenLabs API Key", draft.elevenLabsApiKey, { draft = draft.copy(elevenLabsApiKey = it) })
                Spacer(Modifier.height(10.dp))
                CleanTextField("Azure Speech Key", draft.azureSpeechKey, { draft = draft.copy(azureSpeechKey = it) })
                Spacer(Modifier.height(10.dp))
                CleanTextField("Azure Region", draft.azureSpeechRegion, { draft = draft.copy(azureSpeechRegion = it) })
                Spacer(Modifier.height(10.dp))
                CleanTextField("Google Cloud TTS Key", draft.googleTtsApiKey, { draft = draft.copy(googleTtsApiKey = it) })
                Spacer(Modifier.height(10.dp))
                CleanTextField("Custom HTTP TTS URL", draft.customHttpUrl, { draft = draft.copy(customHttpUrl = it) }, placeholder = "https://your-server/tts")
            }
        }

        Button(
            onClick = { onSave(draft) },
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = VoxColors.Primary, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().height(50.dp),
        ) {
            Text("Save Settings", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
    }
}
