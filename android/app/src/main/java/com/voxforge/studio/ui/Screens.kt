package com.voxforge.studio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

@Composable
fun StudioScreen(
    rawJson: String,
    script: NarrationScript,
    statusMessage: String,
    statusIsError: Boolean,
    isRendering: Boolean,
    renderProgress: String,
    hasVoxForgeServer: Boolean,
    onRawJsonChange: (String) -> Unit,
    onValidateAndRepair: () -> Unit,
    onLoadTemplate: (SampleTemplates.Template) -> Unit,
    onUpdateScript: (NarrationScript) -> Unit,
    onPreviewSegment: (NarrationSegment) -> Unit,
    onRenderLocal: () -> Unit,
    onRenderRemoteServer: () -> Unit,
    onPasteFromClipboard: () -> Unit,
    onCopyJson: () -> Unit,
) {
    var mode by remember { mutableStateOf("timeline") } // "timeline" | "json" | "master"
    var expandedIdx by remember { mutableStateOf(0) }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        // Template strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Templates:", fontSize = 11.sp, color = VoxColors.TextMuted)
            SampleTemplates.ALL.forEach { t ->
                PillChip(label = t.title, selected = false, onClick = { onLoadTemplate(t) })
            }
        }

        // Mode switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(VoxColors.Input, RoundedCornerShape(8.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf("timeline" to "Timeline (${script.segments.size})", "json" to "JSON Prompt", "master" to "Ambience")
                .forEach { (id, label) ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(
                                if (mode == id) VoxColors.Elevated else Color.Transparent,
                                RoundedCornerShape(6.dp),
                            )
                            .clickable { mode = id }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            fontSize = 12.sp,
                            fontWeight = if (mode == id) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (mode == id) VoxColors.TextPrimary else VoxColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
        }

        Spacer(Modifier.height(6.dp))

        // Compact status banner
        Text(
            text = statusMessage,
            fontSize = 11.sp,
            color = if (statusIsError) VoxColors.Danger else VoxColors.Ready,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
        )

        if (isRendering) {
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = VoxColors.Amber,
                trackColor = VoxColors.Elevated,
            )
            Text(renderProgress, fontSize = 11.sp, color = VoxColors.Amber, modifier = Modifier.padding(top = 3.dp))
        }

        Spacer(Modifier.height(6.dp))

        // Main pane
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (mode) {
                "json" -> Column(modifier = Modifier.fillMaxSize()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        PillChip("Paste LLM JSON", selected = false, onClick = onPasteFromClipboard)
                        PillChip("Validate & Repair", selected = true, onClick = onValidateAndRepair)
                        PillChip("Copy JSON", selected = false, onClick = onCopyJson)
                    }
                    DarkField(
                        label = "LLM Narration JSON (markdown fences & shorthand auto-repaired)",
                        value = rawJson,
                        onValueChange = onRawJsonChange,
                        singleLine = false,
                        minLines = 14,
                        mono = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                "master" -> Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SectionCard {
                        Text("Script Info", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        DarkField("Title", script.title, { onUpdateScript(script.copy(title = it)) })
                        Spacer(Modifier.height(8.dp))
                        DarkField("Language (e.g. en-US, en-IN, hi-IN)", script.language, { onUpdateScript(script.copy(language = it)) })
                        Spacer(Modifier.height(8.dp))
                        ChipStrip(
                            title = "Default Engine",
                            options = listOf("android_tts", "openai", "elevenlabs", "azure", "google", "custom_http"),
                            selected = script.defaultEngine,
                            onSelect = { onUpdateScript(script.copy(defaultEngine = it)) },
                        )
                    }
                    SectionCard {
                        Text("Ambience & Sidechain Ducking", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        ChipStrip(
                            title = "Procedural Bed",
                            options = ExpressionCatalog.AMBIENCE_PRESETS,
                            selected = script.ambience.preset,
                            onSelect = { onUpdateScript(script.copy(ambience = script.ambience.copy(preset = it))) },
                        )
                        Spacer(Modifier.height(8.dp))
                        SliderControl(
                            label = "Bed Level",
                            readout = "${script.ambience.volumeDb.toInt()} dB",
                            value = script.ambience.volumeDb,
                            range = -46f..-8f,
                            onValueChange = { onUpdateScript(script.copy(ambience = script.ambience.copy(volumeDb = it))) },
                        )
                        SliderControl(
                            label = "Speech Ducking",
                            readout = "${script.ambience.duckingDb.toInt()} dB",
                            value = script.ambience.duckingDb,
                            range = -20f..0f,
                            onValueChange = { onUpdateScript(script.copy(ambience = script.ambience.copy(duckingDb = it))) },
                        )
                    }
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text("Generate SRT Subtitles", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.TextPrimary)
                                Text("Exports synced .srt alongside stereo WAV", fontSize = 11.sp, color = VoxColors.TextMuted)
                            }
                            Switch(
                                checked = script.mastering.generateSubtitles,
                                onCheckedChange = {
                                    onUpdateScript(script.copy(mastering = script.mastering.copy(generateSubtitles = it)))
                                },
                                colors = SwitchDefaults.colors(checkedTrackColor = VoxColors.Amber),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(script.segments) { idx, seg ->
                        val isOpen = expandedIdx == idx
                        SegmentDirectorCard(
                            index = idx,
                            segment = seg,
                            expanded = isOpen,
                            onToggle = { expandedIdx = if (isOpen) -1 else idx },
                            onChange = { updated ->
                                val list = script.segments.toMutableList()
                                list[idx] = updated
                                onUpdateScript(script.copy(segments = list))
                            },
                            onPreview = { onPreviewSegment(seg) },
                            onDelete = {
                                if (script.segments.size > 1) {
                                    val list = script.segments.toMutableList().also { it.removeAt(idx) }
                                    onUpdateScript(script.copy(segments = list))
                                }
                            },
                        )
                    }
                    item {
                        OutlinedButton(
                            onClick = {
                                val next = NarrationSegment(
                                    id = "seg_${(script.segments.size + 1).toString().padStart(3, '0')}",
                                    speaker = script.cast.keys.firstOrNull() ?: "narrator",
                                    text = "Add your next expressive line here.",
                                    expression = "storyteller",
                                )
                                onUpdateScript(script.copy(segments = script.segments + next))
                                expandedIdx = script.segments.size
                            },
                            border = BorderStroke(1.dp, VoxColors.BorderStrong),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        ) {
                            Text("+ Add Narration Line", color = VoxColors.TextPrimary, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        // Action Render Row
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onRenderLocal,
                enabled = !isRendering,
                colors = ButtonDefaults.buttonColors(containerColor = VoxColors.Amber, contentColor = Color(0xFF15120D)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).height(46.dp),
            ) {
                Text(if (isRendering) "Rendering…" else "Render Audio", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            if (hasVoxForgeServer) {
                OutlinedButton(
                    onClick = onRenderRemoteServer,
                    enabled = !isRendering,
                    border = BorderStroke(1.dp, VoxColors.Amber),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(46.dp),
                ) {
                    Text("Server Render", color = VoxColors.Amber, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                }
            }
        }
    }
}

@Composable
private fun SegmentDirectorCard(
    index: Int,
    segment: NarrationSegment,
    expanded: Boolean,
    onToggle: () -> Unit,
    onChange: (NarrationSegment) -> Unit,
    onPreview: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = VoxColors.Surface,
        border = BorderStroke(1.dp, if (expanded) VoxColors.Amber.copy(alpha = 0.55f) else VoxColors.Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    (index + 1).toString().padStart(2, '0'),
                    fontSize = 11.sp,
                    color = VoxColors.TextMuted,
                    fontFamily = FontFamily.Monospace,
                )
                Box(
                    modifier = Modifier
                        .background(VoxColors.AmberSoft, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(segment.speaker, fontSize = 10.5.sp, color = VoxColors.Amber, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .background(VoxColors.Elevated, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(segment.expression, fontSize = 10.5.sp, color = VoxColors.TextPrimary)
                }
                Text(
                    segment.text,
                    fontSize = 12.sp,
                    color = VoxColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "▶",
                    fontSize = 13.sp,
                    color = VoxColors.Amber,
                    modifier = Modifier.clickable(onClick = onPreview).padding(4.dp),
                )
            }

            if (expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x28000000))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DarkField(
                        label = "Narration Text (supports [pause:400] & *emphasis*)",
                        value = segment.text,
                        onValueChange = { onChange(segment.copy(text = it)) },
                        singleLine = false,
                        minLines = 2,
                    )
                    ChipStrip(
                        title = "Expression Preset",
                        options = ExpressionCatalog.PRESETS.map { it.name },
                        selected = segment.expression,
                        onSelect = { onChange(segment.copy(expression = it)) },
                    )
                    SliderControl(
                        label = "Expression Intensity",
                        readout = "${(segment.intensity * 100).toInt()}%",
                        value = segment.intensity,
                        range = 0f..1.5f,
                        onValueChange = { onChange(segment.copy(intensity = it)) },
                    )
                    SliderControl(
                        label = "Pitch Shift",
                        readout = "${if (segment.pitchShiftSemitones >= 0) "+" else ""}${"%.1f".format(segment.pitchShiftSemitones)} st",
                        value = segment.pitchShiftSemitones,
                        range = -12f..12f,
                        onValueChange = { onChange(segment.copy(pitchShiftSemitones = it)) },
                    )
                    SliderControl(
                        label = "Speed",
                        readout = "${"%.2f".format(segment.speed)}x",
                        value = segment.speed,
                        range = 0.5f..2.0f,
                        onValueChange = { onChange(segment.copy(speed = it)) },
                    )
                    SliderControl(
                        label = "Stereo Pan",
                        readout = when {
                            segment.effects.pan < -0.05f -> "L${(-segment.effects.pan * 100).toInt()}"
                            segment.effects.pan > 0.05f -> "R${(segment.effects.pan * 100).toInt()}"
                            else -> "C"
                        },
                        value = segment.effects.pan,
                        range = -1f..1f,
                        onValueChange = { onChange(segment.copy(effects = segment.effects.copy(pan = it))) },
                    )
                    ChipStrip(
                        title = "Pitch Contour",
                        options = ExpressionCatalog.PITCH_CONTOURS,
                        selected = segment.pitchContour,
                        onSelect = { onChange(segment.copy(pitchContour = it)) },
                    )
                    ChipStrip(
                        title = "Vocal Cue",
                        options = ExpressionCatalog.VOCAL_CUES,
                        selected = segment.vocalCue,
                        onSelect = { onChange(segment.copy(vocalCue = it)) },
                    )
                    ChipStrip(
                        title = "Reverb Space",
                        options = ExpressionCatalog.REVERB_PRESETS,
                        selected = segment.effects.reverb ?: "studio",
                        onSelect = { onChange(segment.copy(effects = segment.effects.copy(reverb = it))) },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PillChip(
                            label = "Whisper",
                            selected = segment.effects.whisper == true,
                            onClick = { onChange(segment.copy(effects = segment.effects.copy(whisper = segment.effects.whisper != true))) },
                        )
                        PillChip(
                            label = "Radio",
                            selected = segment.effects.radio,
                            onClick = { onChange(segment.copy(effects = segment.effects.copy(radio = !segment.effects.radio))) },
                        )
                        PillChip(
                            label = "Phone",
                            selected = segment.effects.telephone,
                            onClick = { onChange(segment.copy(effects = segment.effects.copy(telephone = !segment.effects.telephone))) },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onPreview,
                            colors = ButtonDefaults.buttonColors(containerColor = VoxColors.Elevated, contentColor = VoxColors.Amber),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("▶ Audition Line", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = onDelete,
                            border = BorderStroke(1.dp, VoxColors.Danger.copy(alpha = 0.5f)),
                        ) {
                            Text("Delete", color = VoxColors.Danger, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PromptScreen(
    onCopyPrompt: (String) -> Unit,
    onPasteJsonIntoStudio: () -> Unit,
) {
    var topic by remember { mutableStateOf("") }
    var style by remember { mutableStateOf("cinematic audiobook") }
    var language by remember { mutableStateOf("en-US") }
    var engine by remember { mutableStateOf("android_tts") }
    var speakers by remember { mutableStateOf("2") }
    var includeAmbience by remember { mutableStateOf(true) }
    val generated = remember(topic, style, language, engine, speakers, includeAmbience) {
        LlmPromptBuilder.build(
            topic = topic,
            style = style,
            language = language,
            speakers = speakers.toIntOrNull()?.coerceIn(1, 8) ?: 2,
            engine = engine,
            includeAmbience = includeAmbience,
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Universal LLM Prompt", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.TextPrimary)
        Text(
            "Copy this prompt into ChatGPT, Claude, Gemini, or any AI. Paste the JSON it returns straight into Studio.",
            fontSize = 12.5.sp,
            color = VoxColors.TextSecondary,
        )
        SectionCard {
            DarkField("Story / Narration Idea", topic, { topic = it }, placeholder = "e.g. A 40s sci-fi thriller trailer in heavy rain...", singleLine = false, minLines = 3)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DarkField("Style", style, { style = it }, modifier = Modifier.weight(1f))
                DarkField("Language", language, { language = it }, modifier = Modifier.width(105.dp))
            }
            Spacer(Modifier.height(8.dp))
            ChipStrip(
                title = "Target Engine",
                options = listOf("android_tts", "openai", "elevenlabs", "azure", "google", "voxforge_server"),
                selected = engine,
                onSelect = { engine = it },
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Include Ambience Bed", fontSize = 12.5.sp, color = VoxColors.TextPrimary)
                Switch(
                    checked = includeAmbience,
                    onCheckedChange = { includeAmbience = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = VoxColors.Amber),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { onCopyPrompt(generated) },
                colors = ButtonDefaults.buttonColors(containerColor = VoxColors.Amber, contentColor = Color(0xFF15120D)),
                modifier = Modifier.weight(1f),
            ) {
                Text("Copy Prompt for Any AI", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = onPasteJsonIntoStudio,
                border = BorderStroke(1.dp, VoxColors.BorderStrong),
            ) {
                Text("Paste JSON →", color = VoxColors.TextPrimary, fontSize = 12.sp)
            }
        }
        SectionCard {
            Text("Preview", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Amber)
            Spacer(Modifier.height(6.dp))
            Text(generated, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, color = VoxColors.TextSecondary, lineHeight = 14.5.sp)
        }
    }
}

@Composable
fun EnginesScreen(
    config: EngineConfig,
    installedEngines: List<DeviceTtsEngine>,
    deviceVoices: List<DeviceVoiceInfo>,
    onSaveConfig: (EngineConfig) -> Unit,
    onRefreshDeviceVoices: (String) -> Unit,
) {
    var draft by remember(config) { mutableStateOf(config) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("TTS Engines & Voices", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.TextPrimary)
        Text(
            "Use ANY installed Android TTS engine offline (Google, Samsung, eSpeak, Sherpa-ONNX) or connect cloud/remote engines. VoxForge applies pitch, speed, and expression DSP to all of them.",
            fontSize = 12.sp,
            color = VoxColors.TextSecondary,
        )

        SectionCard {
            Text("On-Device Android TTS Engines (${installedEngines.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Ready)
            Spacer(Modifier.height(6.dp))
            if (installedEngines.isEmpty()) {
                Text("Tap refresh to scan device TTS engines.", fontSize = 11.5.sp, color = VoxColors.TextMuted)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    installedEngines.forEach { e ->
                        PillChip(
                            label = "${e.label} (${e.packageName.substringAfterLast('.')})",
                            selected = draft.systemTtsPackage == e.packageName,
                            onClick = {
                                draft = draft.copy(systemTtsPackage = e.packageName)
                                onRefreshDeviceVoices(e.packageName)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { onRefreshDeviceVoices(draft.systemTtsPackage) },
                border = BorderStroke(1.dp, VoxColors.BorderStrong),
            ) {
                Text("Scan Voices (${deviceVoices.size} found)", color = VoxColors.TextPrimary, fontSize = 12.sp)
            }
            if (deviceVoices.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    deviceVoices.take(8).joinToString(" · ") { "${it.localeTag}: ${it.name}" },
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = VoxColors.TextMuted,
                )
            }
        }

        SectionCard {
            Text("Remote VoxForge Python Server (Optional)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Amber)
            Text("Connect to your desktop VoxForge server for Kokoro-82M voice blending, Edge Neural 309 voices, and Rubberband R3.", fontSize = 11.sp, color = VoxColors.TextMuted)
            Spacer(Modifier.height(6.dp))
            DarkField("Server URL", draft.voxforgeServerUrl, { draft = draft.copy(voxforgeServerUrl = it) }, placeholder = "http://192.168.1.50:8765")
        }

        SectionCard {
            Text("OpenAI / Compatible API", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.TextPrimary)
            Spacer(Modifier.height(6.dp))
            DarkField("API Key", draft.openaiApiKey, { draft = draft.copy(openaiApiKey = it) }, placeholder = "sk-...")
            Spacer(Modifier.height(6.dp))
            DarkField("Base URL", draft.openaiBaseUrl, { draft = draft.copy(openaiBaseUrl = it) })
            Spacer(Modifier.height(6.dp))
            DarkField("Model", draft.openaiModel, { draft = draft.copy(openaiModel = it) })
        }

        SectionCard {
            Text("ElevenLabs / Azure / Google Cloud", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.TextPrimary)
            Spacer(Modifier.height(6.dp))
            DarkField("ElevenLabs API Key", draft.elevenLabsApiKey, { draft = draft.copy(elevenLabsApiKey = it) })
            Spacer(Modifier.height(6.dp))
            DarkField("Azure Speech Key", draft.azureSpeechKey, { draft = draft.copy(azureSpeechKey = it) })
            Spacer(Modifier.height(6.dp))
            DarkField("Azure Region", draft.azureSpeechRegion, { draft = draft.copy(azureSpeechRegion = it) })
            Spacer(Modifier.height(6.dp))
            DarkField("Google Cloud TTS Key", draft.googleTtsApiKey, { draft = draft.copy(googleTtsApiKey = it) })
        }

        SectionCard {
            Text("Universal Custom HTTP TTS", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.TextPrimary)
            Spacer(Modifier.height(6.dp))
            DarkField("Endpoint URL", draft.customHttpUrl, { draft = draft.copy(customHttpUrl = it) }, placeholder = "http://192.168.1.50:5000/tts")
            Spacer(Modifier.height(6.dp))
            DarkField("JSON Body Template", draft.customHttpBodyTemplate, { draft = draft.copy(customHttpBodyTemplate = it) }, singleLine = false, minLines = 3, mono = true)
        }

        Button(
            onClick = { onSaveConfig(draft) },
            colors = ButtonDefaults.buttonColors(containerColor = VoxColors.Amber, contentColor = Color(0xFF15120D)),
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(10.dp),
        ) {
            Text("Save Engine Settings", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun ExportsScreen(
    exports: List<RenderedExport>,
    activeExportId: String?,
    onPlay: (RenderedExport) -> Unit,
    onShareAudio: (RenderedExport) -> Unit,
    onShareSrt: (RenderedExport) -> Unit,
    onDelete: (RenderedExport) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Text("Rendered Exports", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.TextPrimary)
        Text("Mastered stereo WAV & synced SRT files saved on device.", fontSize = 12.sp, color = VoxColors.TextSecondary)
        Spacer(Modifier.height(10.dp))
        if (exports.isEmpty()) {
            SectionCard {
                Text("No narrations rendered yet. Switch to Studio and tap Render Audio.", fontSize = 13.sp, color = VoxColors.TextMuted)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(exports) { _, exp ->
                    val active = exp.id == activeExportId
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = VoxColors.Surface,
                        border = BorderStroke(1.dp, if (active) VoxColors.Amber else VoxColors.Border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(exp.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${exp.segmentCount} lines · ${formatSec(exp.durationSec)} · Stereo WAV", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = VoxColors.TextMuted)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PillChip("▶ Play", selected = active, onClick = { onPlay(exp) })
                                PillChip("Share WAV", selected = false, onClick = { onShareAudio(exp) })
                                if (exp.srtPath != null) {
                                    PillChip("Share SRT", selected = false, onClick = { onShareSrt(exp) })
                                }
                                PillChip("Delete", selected = false, onClick = { onDelete(exp) })
                            }
                        }
                    }
                }
            }
        }
    }
}
