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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.voxforge.studio.ui.EnginesScreen
import com.voxforge.studio.ui.ExportsScreen
import com.voxforge.studio.ui.PromptScreen
import com.voxforge.studio.ui.StudioScreen
import com.voxforge.studio.ui.VoxColors
import com.voxforge.studio.ui.VoxForgeTheme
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
                var activeTab by remember { mutableStateOf("studio") }
                var engineConfig by remember { mutableStateOf(store.loadConfig()) }
                var exports by remember { mutableStateOf(store.loadExports()) }

                val initialTemplate = SampleTemplates.ALL.first()
                var rawJson by remember { mutableStateOf(initialTemplate.json) }
                var script by remember { mutableStateOf(ScriptParser.parseAndRepair(initialTemplate.json).script) }
                var statusMsg by remember { mutableStateOf("Ready — ${script.segments.size} lines loaded.") }
                var statusErr by remember { mutableStateOf(false) }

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
                        toast("Playback failed: ${e.message}")
                    }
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

                fun validateCurrent(): Boolean = runCatching {
                    val res = ScriptParser.parseAndRepair(rawJson)
                    script = res.script
                    rawJson = ScriptParser.toJson(res.script)
                    statusErr = false
                    statusMsg = if (res.warnings.isNotEmpty()) {
                        "Auto-repaired ${res.warnings.size} quirk(s): ${res.warnings.first()}"
                    } else {
                        "Valid JSON · ${res.script.segments.size} line(s)"
                    }
                    true
                }.getOrElse { exc ->
                    statusErr = true
                    statusMsg = "Invalid JSON: ${exc.message}"
                    toast(statusMsg)
                    false
                }

                Scaffold(
                    containerColor = VoxColors.Chassis,
                    topBar = {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(VoxColors.Surface)
                                .border(width = 1.dp, color = VoxColors.Border)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text("VoxForge Studio", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = VoxColors.TextPrimary)
                                Text("JSON-Driven Expressive TTS", fontSize = 11.sp, color = VoxColors.TextMuted)
                            }
                            Text(
                                "${deviceVoices.size} device voices",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = VoxColors.Amber,
                            )
                        }
                    },
                    bottomBar = {
                        Column(modifier = Modifier.fillMaxWidth().background(VoxColors.Surface)) {
                            // Persistent mini transport dock
                            activeExport?.let { exp ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, VoxColors.BorderStrong)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(VoxColors.Amber)
                                                .clickable {
                                                    val mp = mediaPlayer
                                                    if (mp == null) playExport(exp)
                                                    else if (mp.isPlaying) { mp.pause(); isPlaying = false }
                                                    else { mp.start(); isPlaying = true }
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(if (isPlaying) "❚❚" else "▶", color = Color(0xFF15120D), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(exp.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = VoxColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${formatSec(playProgress * exp.durationSec)} / ${formatSec(exp.durationSec)}",
                                                fontSize = 10.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = VoxColors.TextSecondary,
                                            )
                                        }
                                        Text(
                                            "Share",
                                            fontSize = 11.5.sp,
                                            color = VoxColors.Amber,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.clickable { shareFile(exp.wavPath, "audio/wav") }.padding(6.dp),
                                        )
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

                            // 4-tab Bottom Nav
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.SpaceAround,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                listOf(
                                    "studio" to "Studio",
                                    "prompt" to "LLM Prompt",
                                    "engines" to "Engines",
                                    "exports" to "Exports (${exports.size})",
                                ).forEach { (id, label) ->
                                    val sel = activeTab == id
                                    Column(
                                        modifier = Modifier
                                            .clickable { activeTab = id }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = if (sel) 22.dp else 0.dp, height = 2.dp)
                                                .background(VoxColors.Amber),
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            label,
                                            fontSize = 11.5.sp,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                            color = if (sel) VoxColors.Amber else VoxColors.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    },
                ) { padding ->
                    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                        when (activeTab) {
                            "studio" -> StudioScreen(
                                rawJson = rawJson,
                                script = script,
                                statusMessage = statusMsg,
                                statusIsError = statusErr,
                                isRendering = isRendering,
                                renderProgress = renderProgress,
                                hasVoxForgeServer = engineConfig.voxforgeServerUrl.isNotBlank(),
                                onRawJsonChange = { rawJson = it },
                                onValidateAndRepair = { validateCurrent() },
                                onLoadTemplate = { tmpl ->
                                    rawJson = tmpl.json
                                    validateCurrent()
                                    toast("Loaded ${tmpl.title}")
                                },
                                onUpdateScript = { updated ->
                                    script = updated
                                    rawJson = ScriptParser.toJson(updated)
                                    statusErr = false
                                    statusMsg = "Updated · ${updated.segments.size} line(s)"
                                },
                                onPreviewSegment = { seg: NarrationSegment ->
                                    if (!isRendering) {
                                        scope.launch {
                                            isRendering = true
                                            renderProgress = "Auditioning ${seg.expression}…"
                                            runCatching { renderer.previewSegment(script, seg, engineConfig) }
                                                .onSuccess { res ->
                                                    playExport(res.export, res.waveform)
                                                    statusErr = false
                                                    statusMsg = "Preview ready (${formatSec(res.export.durationSec)})"
                                                }
                                                .onFailure { exc ->
                                                    statusErr = true
                                                    statusMsg = "Preview failed: ${exc.message}"
                                                    toast(statusMsg)
                                                }
                                            isRendering = false
                                        }
                                    }
                                },
                                onRenderLocal = {
                                    if (!validateCurrent()) return@StudioScreen
                                    scope.launch {
                                        isRendering = true
                                        renderProgress = "Starting synthesis…"
                                        runCatching {
                                            renderer.renderScript(script, engineConfig) { idx, total, msg ->
                                                renderProgress = "[$idx/$total] $msg"
                                            }
                                        }.onSuccess { res ->
                                            val updated = listOf(res.export) + exports
                                            exports = updated
                                            store.saveExports(updated)
                                            playExport(res.export, res.waveform)
                                            statusErr = false
                                            statusMsg = "Rendered ${formatSec(res.export.durationSec)}" +
                                                if (res.warnings.isNotEmpty()) " (${res.warnings.size} notice)" else ""
                                            toast("Render complete!")
                                        }.onFailure { exc ->
                                            statusErr = true
                                            statusMsg = "Render error: ${exc.message}"
                                            toast(statusMsg)
                                        }
                                        isRendering = false
                                    }
                                },
                                onRenderRemoteServer = {
                                    if (!validateCurrent()) return@StudioScreen
                                    scope.launch {
                                        isRendering = true
                                        renderProgress = "Rendering on VoxForge Server…"
                                        runCatching {
                                            val (bytes, srt) = CloudAndCustomTtsClient.renderViaVoxForgeServer(rawJson, engineConfig.voxforgeServerUrl)
                                            val dir = File(filesDir, "exports").apply { mkdirs() }
                                            val id = UUID.randomUUID().toString().take(8)
                                            val wavFile = File(dir, "server_$id.wav").also { it.writeBytes(bytes) }
                                            val srtFile = srt?.let { File(dir, "server_$id.srt").also { f -> f.writeText(it) } }
                                            RenderedExport(id, "${script.title} (Server)", wavFile.absolutePath, srtFile?.absolutePath, 0f, script.segments.size, System.currentTimeMillis())
                                        }.onSuccess { exp ->
                                            val updated = listOf(exp) + exports
                                            exports = updated
                                            store.saveExports(updated)
                                            playExport(exp)
                                            statusErr = false
                                            statusMsg = "Server render complete!"
                                        }.onFailure { exc ->
                                            statusErr = true
                                            statusMsg = "Server error: ${exc.message}"
                                            toast(statusMsg)
                                        }
                                        isRendering = false
                                    }
                                },
                                onPasteFromClipboard = {
                                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clip = cm.primaryClip?.getItemAt(0)?.text?.toString()
                                    if (!clip.isNullOrBlank()) {
                                        rawJson = clip
                                        validateCurrent()
                                    } else {
                                        toast("Clipboard is empty.")
                                    }
                                },
                                onCopyJson = {
                                    copyToClipboard("VoxForge JSON", rawJson)
                                    toast("Copied JSON to clipboard.")
                                },
                            )

                            "prompt" -> PromptScreen(
                                onCopyPrompt = { text ->
                                    copyToClipboard("VoxForge LLM Prompt", text)
                                    toast("Prompt copied! Paste into ChatGPT, Claude, or Gemini.")
                                },
                                onPasteJsonIntoStudio = {
                                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clip = cm.primaryClip?.getItemAt(0)?.text?.toString()
                                    if (!clip.isNullOrBlank()) {
                                        rawJson = clip
                                        validateCurrent()
                                        activeTab = "studio"
                                    } else {
                                        toast("Copy the LLM's JSON reply first.")
                                    }
                                },
                            )

                            "engines" -> EnginesScreen(
                                config = engineConfig,
                                installedEngines = installedEngines,
                                deviceVoices = deviceVoices,
                                onSaveConfig = { cfg ->
                                    engineConfig = cfg
                                    store.saveConfig(cfg)
                                    toast("Engine settings saved.")
                                },
                                onRefreshDeviceVoices = { pkg ->
                                    scope.launch {
                                        installedEngines = androidTts.listInstalledEngines()
                                        deviceVoices = androidTts.listVoices(pkg)
                                        toast("Found ${deviceVoices.size} voice(s).")
                                    }
                                },
                            )

                            "exports" -> ExportsScreen(
                                exports = exports,
                                activeExportId = activeExport?.id,
                                onPlay = { exp -> playExport(exp) },
                                onShareAudio = { exp -> shareFile(exp.wavPath, "audio/wav") },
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
        startActivity(Intent.createChooser(intent, "Share VoxForge export"))
    }

    override fun onDestroy() {
        mediaPlayer?.release()
        androidTts.release()
        super.onDestroy()
    }
}
