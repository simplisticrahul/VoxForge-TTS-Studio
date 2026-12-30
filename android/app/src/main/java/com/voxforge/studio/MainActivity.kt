package com.voxforge.studio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.voxforge.studio.data.SettingsStore
import com.voxforge.studio.engine.AndroidSystemTtsEngine
import com.voxforge.studio.engine.CloudAndCustomTtsClient
import com.voxforge.studio.engine.DeviceTtsEngine
import com.voxforge.studio.engine.DeviceVoiceInfo
import com.voxforge.studio.engine.NarrationRenderer
import com.voxforge.studio.model.NarrationSegment
import com.voxforge.studio.model.RenderedExport
import com.voxforge.studio.model.SampleTemplates
import com.voxforge.studio.model.ScriptParser
import com.voxforge.studio.ui.AiPromptScreen
import com.voxforge.studio.ui.CleanTextField
import com.voxforge.studio.ui.CreateScreen
import com.voxforge.studio.ui.LineEditorSheet
import com.voxforge.studio.ui.SavedScreen
import com.voxforge.studio.ui.VoicesScreen
import com.voxforge.studio.ui.VoxColors
import com.voxforge.studio.ui.VoxForgeTheme
import com.voxforge.studio.ui.VoxIcons
import com.voxforge.studio.ui.WaveformBar
import com.voxforge.studio.ui.formatSec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {
    private lateinit var androidTts: AndroidSystemTtsEngine
    private lateinit var renderer: NarrationRenderer
    private lateinit var store: SettingsStore
    private var mediaPlayer: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidTts = AndroidSystemTtsEngine(this)
        renderer = NarrationRenderer(this, androidTts)
        store = SettingsStore(this)

        setContent {
            VoxForgeTheme {
                val scope = rememberCoroutineScope()
                var activeTab by remember { mutableStateOf("create") }
                var engineConfig by remember { mutableStateOf(store.loadConfig()) }
                var exports by remember { mutableStateOf(store.loadExports()) }

                var script by remember { mutableStateOf(SampleTemplates.ALL.first().script) }
                var editingIndex by remember { mutableIntStateOf(-1) }
                var showPasteDialog by remember { mutableStateOf(false) }
                var pasteDraft by remember { mutableStateOf("") }

                var isRendering by remember { mutableStateOf(false) }
                var renderProgress by remember { mutableStateOf("") }

                var installedEngines by remember { mutableStateOf<List<DeviceTtsEngine>>(emptyList()) }
                var deviceVoices by remember { mutableStateOf<List<DeviceVoiceInfo>>(emptyList()) }

                var activeExport by remember { mutableStateOf<RenderedExport?>(null) }
                var activeWaveform by remember { mutableStateOf<List<Float>>(emptyList()) }
                var isPlaying by remember { mutableStateOf(false) }
                var playProgress by remember { mutableFloatStateOf(0f) }

                fun toast(msg: String) = Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()

                fun playExport(exp: RenderedExport, peaks: List<Float> = emptyList()) {
                    try {
                        mediaPlayer?.release()
                        val mp = MediaPlayer().apply {
                            setDataSource(exp.wavPath)
                            prepare()
                            setOnCompletionListener {
                                isPlaying = false
                                playProgress = 1f
                            }
                            start()
                        }
                        mediaPlayer = mp
                        activeExport = exp
                        if (peaks.isNotEmpty()) activeWaveform = peaks
                        isPlaying = true
                        playProgress = 0f
                    } catch (e: Exception) {
                        toast("Couldn't play audio: ${e.message}")
                    }
                }

                fun importTextOrJson(raw: String): Boolean = runCatching {
                    val res = ScriptParser.parseAndRepair(raw)
                    script = res.script
                    activeTab = "create"
                    toast("Loaded ${res.script.segments.size} line${if (res.script.segments.size == 1) "" else "s"}!")
                    true
                }.getOrElse { exc ->
                    toast(exc.message ?: "Could not read that text.")
                    false
                }

                LaunchedEffect(Unit) {
                    installedEngines = androidTts.listInstalledEngines()
                    deviceVoices = androidTts.listVoices(engineConfig.systemTtsPackage)
                }

                LaunchedEffect(isPlaying) {
                    while (isPlaying) {
                        val mp = mediaPlayer
                        if (mp != null && mp.duration > 0) {
                            playProgress = mp.currentPosition.toFloat() / mp.duration
                        }
                        delay(120)
                    }
                }

                DisposableEffect(Unit) {
                    onDispose {
                        mediaPlayer?.release()
                        mediaPlayer = null
                    }
                }

                if (editingIndex in script.segments.indices) {
                    LineEditorSheet(
                        segment = script.segments[editingIndex],
                        onDismiss = { editingIndex = -1 },
                        onSave = { updated ->
                            val list = script.segments.toMutableList()
                            list[editingIndex] = updated
                            script = script.copy(segments = list)
                            editingIndex = -1
                        },
                        onTestLine = { draft ->
                            if (!isRendering) {
                                scope.launch {
                                    isRendering = true
                                    renderProgress = "Testing line…"
                                    runCatching { renderer.previewSegment(script, draft, engineConfig) }
                                        .onSuccess { res -> playExport(res.export, res.waveform) }
                                        .onFailure { toast("Preview failed: ${it.message}") }
                                    isRendering = false
                                }
                            }
                        },
                    )
                }

                if (showPasteDialog) {
                    AlertDialog(
                        onDismissRequest = { showPasteDialog = false },
                        containerColor = VoxColors.Card,
                        title = { Text("Paste AI Script", fontWeight = FontWeight.Bold, color = VoxColors.Text) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Paste the JSON reply from ChatGPT, Gemini, or Claude — or even plain lines like \"Maya: Hello!\"",
                                    fontSize = 13.sp,
                                    color = VoxColors.Subtext,
                                )
                                CleanTextField(
                                    label = "",
                                    value = pasteDraft,
                                    onValueChange = { pasteDraft = it },
                                    singleLine = false,
                                    minLines = 5,
                                    placeholder = "{ \"title\": \"...\", \"lines\": [ ... ] }",
                                )
                                TextButton(
                                    onClick = {
                                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val clip = cm.primaryClip?.getItemAt(0)?.text?.toString()
                                        if (!clip.isNullOrBlank()) pasteDraft = clip
                                        else toast("Clipboard is empty.")
                                    },
                                ) {
                                    Text("Paste from clipboard", color = VoxColors.Primary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    if (importTextOrJson(pasteDraft)) {
                                        pasteDraft = ""
                                        showPasteDialog = false
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = VoxColors.Primary, contentColor = Color.White),
                            ) { Text("Load Script") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showPasteDialog = false }) {
                                Text("Cancel", color = VoxColors.Subtext)
                            }
                        },
                    )
                }

                Scaffold(
                    containerColor = VoxColors.Bg,
                    topBar = {
                        Surface(color = VoxColors.Card, shadowElevation = 0.5.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(VoxColors.Primary),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(VoxIcons.Mic, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                    Text("VoxForge", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = VoxColors.Text)
                                }
                                Text(
                                    if (deviceVoices.isEmpty()) "Offline Ready" else "${deviceVoices.size} voices",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = VoxColors.Green,
                                )
                            }
                        }
                    },
                    bottomBar = {
                        Column(modifier = Modifier.fillMaxWidth().background(VoxColors.Card)) {
                            // Clean floating player bar
                            activeExport?.let { exp ->
                                Surface(
                                    color = VoxColors.Card,
                                    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                                    border = BorderStroke(1.dp, VoxColors.Border),
                                    shadowElevation = 4.dp,
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(CircleShape)
                                                    .background(VoxColors.Primary)
                                                    .clickable {
                                                        val mp = mediaPlayer
                                                        if (mp == null) playExport(exp)
                                                        else if (mp.isPlaying) { mp.pause(); isPlaying = false }
                                                        else { mp.start(); isPlaying = true }
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    if (isPlaying) VoxIcons.Pause else VoxIcons.Play,
                                                    contentDescription = "Play or pause",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(exp.title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${formatSec(playProgress * exp.durationSec)} / ${formatSec(exp.durationSec)}", fontSize = 11.5.sp, color = VoxColors.Muted)
                                            }
                                            IconButton(onClick = { shareFile(exp.wavPath, "audio/wav") }) {
                                                Icon(VoxIcons.Share, contentDescription = "Share audio", tint = VoxColors.Primary, modifier = Modifier.size(19.dp))
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        WaveformBar(
                                            peaks = activeWaveform,
                                            progress = playProgress,
                                            onSeek = { frac ->
                                                mediaPlayer?.let { mp ->
                                                    if (mp.duration > 0) {
                                                        mp.seekTo((frac * mp.duration).toInt())
                                                        playProgress = frac
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            } ?: HorizontalDivider(color = VoxColors.Border)

                            // Clean 4-tab icon bottom bar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(64.dp)
                                    .padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.SpaceAround,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                listOf(
                                    Triple("create", "Create", VoxIcons.Create),
                                    Triple("prompt", "AI Prompt", VoxIcons.Spark),
                                    Triple("saved", "Saved", VoxIcons.Folder),
                                    Triple("voices", "Voices", VoxIcons.Mic),
                                ).forEach { (id, label, icon) ->
                                    val selected = activeTab == id
                                    val tint = if (selected) VoxColors.Primary else VoxColors.Muted
                                    Column(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { activeTab = id }
                                            .padding(horizontal = 16.dp, vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(21.dp))
                                        Text(
                                            label,
                                            fontSize = 11.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = tint,
                                        )
                                    }
                                }
                            }
                        }
                    },
                ) { padding ->
                    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                        when (activeTab) {
                            "create" -> CreateScreen(
                                script = script,
                                isRendering = isRendering,
                                renderProgress = renderProgress,
                                hasRemoteServer = engineConfig.voxforgeServerUrl.isNotBlank(),
                                onLoadSample = { tmpl ->
                                    script = tmpl.script
                                    toast("Loaded ${tmpl.title}")
                                },
                                onEditLine = { idx -> editingIndex = idx },
                                onPreviewLine = { seg ->
                                    if (!isRendering) {
                                        scope.launch {
                                            isRendering = true
                                            renderProgress = "Testing line…"
                                            runCatching { renderer.previewSegment(script, seg, engineConfig) }
                                                .onSuccess { res -> playExport(res.export, res.waveform) }
                                                .onFailure { toast("Preview failed: ${it.message}") }
                                            isRendering = false
                                        }
                                    }
                                },
                                onDeleteLine = { idx ->
                                    if (script.segments.size <= 1) {
                                        toast("Keep at least 1 line.")
                                    } else {
                                        val list = script.segments.toMutableList().also { it.removeAt(idx) }
                                        script = script.copy(segments = list)
                                    }
                                },
                                onAddLine = {
                                    val newLine = NarrationSegment(
                                        id = "l${script.segments.size + 1}",
                                        speaker = script.cast.keys.firstOrNull() ?: "Narrator",
                                        text = "New line — tap to edit.",
                                        expression = "storyteller",
                                    )
                                    script = script.copy(segments = script.segments + newLine)
                                    editingIndex = script.segments.lastIndex
                                },
                                onOpenPasteDialog = {
                                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    pasteDraft = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                                    showPasteDialog = true
                                },
                                onChangeTitle = { script = script.copy(title = it) },
                                onChangeBackground = { bg -> script = script.copy(ambience = script.ambience.copy(preset = bg)) },
                                onGenerate = {
                                    scope.launch {
                                        isRendering = true
                                        renderProgress = "Starting…"
                                        runCatching {
                                            renderer.renderScript(script, engineConfig) { idx, total, msg ->
                                                renderProgress = "Generating line $idx of $total…"
                                            }
                                        }.onSuccess { res ->
                                            val updated = listOf(res.export) + exports
                                            exports = updated
                                            store.saveExports(updated)
                                            playExport(res.export, res.waveform)
                                            toast("Audio ready!")
                                        }.onFailure { exc ->
                                            toast("Error: ${exc.message}")
                                        }
                                        isRendering = false
                                    }
                                },
                                onGenerateOnServer = {
                                    scope.launch {
                                        isRendering = true
                                        renderProgress = "Sending to PC server…"
                                        runCatching {
                                            val jsonStr = ScriptParser.toSimpleJson(script)
                                            val (bytes, srt) = CloudAndCustomTtsClient.renderViaVoxForgeServer(jsonStr, engineConfig.voxforgeServerUrl)
                                            val dir = File(filesDir, "exports").apply { mkdirs() }
                                            val id = UUID.randomUUID().toString().take(8)
                                            val wavFile = File(dir, "server_$id.wav").also { it.writeBytes(bytes) }
                                            val srtFile = srt?.let { File(dir, "server_$id.srt").also { f -> f.writeText(it) } }
                                            RenderedExport(id, script.title, wavFile.absolutePath, srtFile?.absolutePath, 0f, script.segments.size, System.currentTimeMillis())
                                        }.onSuccess { exp ->
                                            val updated = listOf(exp) + exports
                                            exports = updated
                                            store.saveExports(updated)
                                            playExport(exp)
                                            toast("Server audio ready!")
                                        }.onFailure { toast("Server error: ${it.message}") }
                                        isRendering = false
                                    }
                                },
                            )

                            "prompt" -> AiPromptScreen(
                                onCopyPrompt = { text ->
                                    copyToClipboard("VoxForge AI Prompt", text)
                                    toast("Copied! Paste into ChatGPT, Gemini, or Claude.")
                                },
                                onPasteReply = {
                                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clip = cm.primaryClip?.getItemAt(0)?.text?.toString()
                                    if (!clip.isNullOrBlank()) {
                                        importTextOrJson(clip)
                                    } else {
                                        showPasteDialog = true
                                    }
                                },
                            )

                            "saved" -> SavedScreen(
                                exports = exports,
                                activeId = activeExport?.id,
                                isPlaying = isPlaying,
                                onPlay = { exp ->
                                    if (activeExport?.id == exp.id && mediaPlayer != null) {
                                        val mp = mediaPlayer!!
                                        if (mp.isPlaying) { mp.pause(); isPlaying = false }
                                        else { mp.start(); isPlaying = true }
                                    } else {
                                        playExport(exp)
                                    }
                                },
                                onShareWav = { exp -> shareFile(exp.wavPath, "audio/wav") },
                                onShareSrt = { exp -> exp.srtPath?.let { shareFile(it, "text/plain") } },
                                onDelete = { exp ->
                                    File(exp.wavPath).delete()
                                    exp.srtPath?.let { File(it).delete() }
                                    val updated = exports.filterNot { it.id == exp.id }
                                    exports = updated
                                    store.saveExports(updated)
                                    if (activeExport?.id == exp.id) {
                                        mediaPlayer?.release()
                                        mediaPlayer = null
                                        activeExport = null
                                        isPlaying = false
                                    }
                                },
                            )

                            "voices" -> VoicesScreen(
                                config = engineConfig,
                                installedEngines = installedEngines,
                                deviceVoices = deviceVoices,
                                onSave = { cfg ->
                                    engineConfig = cfg
                                    store.saveConfig(cfg)
                                    toast("Saved!")
                                },
                                onRefresh = { pkg ->
                                    scope.launch {
                                        installedEngines = androidTts.listInstalledEngines()
                                        deviceVoices = androidTts.listVoices(pkg)
                                        toast("Found ${deviceVoices.size} voice(s)")
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun shareFile(path: String, mime: String) {
        val file = File(path)
        if (!file.exists()) {
            Toast.makeText(this, "File not found.", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share audio"))
    }

    override fun onDestroy() {
        mediaPlayer?.release()
        androidTts.release()
        super.onDestroy()
    }
}
