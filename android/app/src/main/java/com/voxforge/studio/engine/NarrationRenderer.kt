package com.voxforge.studio.engine

import android.content.Context
import com.voxforge.studio.audio.AudioBuffer
import com.voxforge.studio.audio.StereoBuffer
import com.voxforge.studio.audio.VoxForgeDsp
import com.voxforge.studio.audio.WavCodec
import com.voxforge.studio.model.CharacterVoice
import com.voxforge.studio.model.ExpressionCatalog
import com.voxforge.studio.model.NarrationScript
import com.voxforge.studio.model.NarrationSegment
import com.voxforge.studio.model.EngineConfig
import com.voxforge.studio.model.RenderedExport
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

data class RenderResult(
    val export: RenderedExport,
    val waveform: List<Float>,
    val srtContent: String?,
    val warnings: List<String>,
)

class NarrationRenderer(
    private val context: Context,
    private val androidTts: AndroidSystemTtsEngine,
) {
    private fun splitInlinePauses(text: String): List<Pair<String, Int>> {
        val regex = Regex("\\[pause:(\\d+)]", RegexOption.IGNORE_CASE)
        val out = mutableListOf<Pair<String, Int>>()
        var lastEnd = 0
        for (m in regex.findAll(text)) {
            val chunk = text.substring(lastEnd, m.range.first).trim()
            val pauseMs = m.groupValues[1].toIntOrNull()?.coerceIn(0, 10000) ?: 0
            if (chunk.isNotEmpty()) {
                out.add(chunk to pauseMs)
            } else if (out.isNotEmpty()) {
                val prev = out.removeAt(out.lastIndex)
                out.add(prev.first to (prev.second + pauseMs).coerceAtMost(10000))
            }
            lastEnd = m.range.last + 1
        }
        val tail = text.substring(lastEnd).trim()
        if (tail.isNotEmpty()) out.add(tail to 0)
        return out.ifEmpty { listOf(text.trim() to 0) }
    }

    private fun formatSrtTime(seconds: Float): String {
        val totalMs = (seconds.coerceAtLeast(0f) * 1000f).roundToInt()
        val h = totalMs / 3_600_000
        val m = (totalMs % 3_600_000) / 60_000
        val s = (totalMs % 60_000) / 1000
        val ms = totalMs % 1000
        return "%02d:%02d:%02d,%03d".format(h, m, s, ms)
    }

    private suspend fun synthesizeChunk(
        text: String,
        engineId: String,
        voice: String,
        language: String,
        presetName: String,
        intensity: Float,
        speed: Float,
        pitchSt: Float,
        direction: String?,
        config: EngineConfig,
        warnings: MutableList<String>,
    ): AudioBuffer {
        val cleanText = text.replace(Regex("\\*([^*]+)\\*"), "$1").replace(Regex("\\s+"), " ").trim()
        val (preset, _) = ExpressionCatalog.resolve(presetName)
        return try {
            when (engineId.lowercase()) {
                "openai" -> CloudAndCustomTtsClient.synthesizeOpenAi(cleanText, voice, preset, direction, config)
                "elevenlabs" -> CloudAndCustomTtsClient.synthesizeElevenLabs(cleanText, voice, preset, intensity, config)
                "azure" -> CloudAndCustomTtsClient.synthesizeAzure(cleanText, voice, language, preset, intensity, config)
                "google" -> CloudAndCustomTtsClient.synthesizeGoogleCloud(cleanText, voice, language, config)
                "custom_http" -> CloudAndCustomTtsClient.synthesizeCustomHttp(cleanText, voice, language, speed, pitchSt, presetName, config)
                else -> androidTts.synthesizeToAudio(cleanText, voice, language, config.systemTtsPackage)
            }
        } catch (exc: Exception) {
            if (engineId.lowercase() != "android_tts") {
                warnings.add("Engine '$engineId' failed (${exc.message}); fell back to Android System TTS.")
                androidTts.synthesizeToAudio(cleanText, null, language, config.systemTtsPackage)
            } else {
                throw exc
            }
        }
    }

    suspend fun renderScript(
        script: NarrationScript,
        config: EngineConfig,
        onProgress: (Int, Int, String) -> Unit = { _, _, _ -> },
    ): RenderResult {
        val warnings = mutableListOf<String>()
        val sr = script.mastering.sampleRate
        val leadFrames = (sr * 0.14f).toInt()
        val leftChunks = mutableListOf(FloatArray(leadFrames))
        val rightChunks = mutableListOf(FloatArray(leadFrames))
        var cursorFrames = leadFrames

        val srtEntries = mutableListOf<Triple<Float, Float, String>>()
        val multiSpeaker = script.segments.map { it.speaker }.toSet().size > 1

        script.segments.forEachIndexed { idx, seg ->
            onProgress(idx + 1, script.segments.size, "Line ${idx + 1}/${script.segments.size} (${seg.speaker} · ${seg.expression})")

            val castVoice = script.cast[seg.speaker] ?: CharacterVoice(
                name = seg.speaker,
                engine = script.defaultEngine,
                voice = script.defaultVoice,
            )
            val engineId = seg.engine ?: castVoice.engine.ifBlank { config.defaultEngine }
            val voice = seg.voice ?: castVoice.voice
            val lang = seg.language ?: castVoice.language ?: script.language
            val (preset, exprWarn) = ExpressionCatalog.resolve(seg.expression)
            if (exprWarn != null) warnings.add(exprWarn)

            if (seg.pauseBeforeMs > 0) {
                val pFrames = (sr * seg.pauseBeforeMs / 1000f).toInt()
                leftChunks.add(FloatArray(pFrames))
                rightChunks.add(FloatArray(pFrames))
                cursorFrames += pFrames
            }

            val parts = splitInlinePauses(seg.text)
            val rawSamples = mutableListOf<Float>()
            for ((chunkText, pauseMs) in parts) {
                val buf = synthesizeChunk(
                    text = chunkText,
                    engineId = engineId,
                    voice = voice,
                    language = lang,
                    presetName = preset.name,
                    intensity = seg.intensity,
                    speed = seg.speed * castVoice.baseSpeed,
                    pitchSt = seg.pitchShiftSemitones + castVoice.basePitchShift,
                    direction = seg.direction,
                    config = config,
                    warnings = warnings,
                )
                val resampled = VoxForgeDsp.resample(buf.samples, buf.sampleRate, sr)
                rawSamples.addAll(resampled.toList())
                if (pauseMs > 0) {
                    val gap = (sr * pauseMs / 1000f).toInt()
                    repeat(gap) { rawSamples.add(0f) }
                }
            }

            val stereo = VoxForgeDsp.processSegment(
                raw = AudioBuffer(rawSamples.toFloatArray(), sr),
                targetSr = sr,
                preset = preset,
                intensity = seg.intensity,
                castPitchSt = castVoice.basePitchShift,
                castSpeed = castVoice.baseSpeed,
                segPitchSt = seg.pitchShiftSemitones,
                segSpeed = seg.speed,
                segContour = seg.pitchContour,
                segPitchRange = seg.pitchRangeSemitones,
                segVolumeDb = seg.volumeDb,
                segReverb = seg.effects.reverb ?: castVoice.reverbPreset,
                segReverbMix = seg.effects.reverbMix,
                whisperOverride = seg.effects.whisper,
                breathinessOverride = seg.effects.breathiness,
                gritOverride = seg.effects.grit,
                tremoloOverride = seg.effects.tremolo,
                warmthOverride = seg.effects.warmth,
                brightnessOverride = seg.effects.brightness,
                telephone = seg.effects.telephone,
                radio = seg.effects.radio,
                pan = if (kotlin.math.abs(seg.effects.pan) > 0.01f) seg.effects.pan else castVoice.defaultPan,
                vocalCue = seg.vocalCue,
                cuePosition = seg.cuePosition,
                text = seg.text,
                seed = 1000L + idx * 71L,
            )

            val startSec = cursorFrames.toFloat() / sr
            leftChunks.add(stereo.left)
            rightChunks.add(stereo.right)
            cursorFrames += stereo.frameCount
            val endSec = cursorFrames.toFloat() / sr

            val cleanSub = seg.text.replace(Regex("\\[pause:\\d+]", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\s+"), " ").trim()
            val label = if (multiSpeaker) "[${seg.speaker}] $cleanSub" else cleanSub
            srtEntries.add(Triple(startSec, endSec, label))

            val pauseAfter = seg.pauseAfterMs ?: if (script.defaultPauseAfterMs == 380) preset.defaultPauseAfterMs else script.defaultPauseAfterMs
            if (idx < script.segments.lastIndex && pauseAfter > 0) {
                val pFrames = (sr * pauseAfter / 1000f).toInt()
                leftChunks.add(FloatArray(pFrames))
                rightChunks.add(FloatArray(pFrames))
                cursorFrames += pFrames
            }
        }

        val tailFrames = (sr * 0.35f).toInt()
        leftChunks.add(FloatArray(tailFrames))
        rightChunks.add(FloatArray(tailFrames))
        cursorFrames += tailFrames

        val mergedL = FloatArray(cursorFrames)
        val mergedR = FloatArray(cursorFrames)
        var pos = 0
        for (i in leftChunks.indices) {
            leftChunks[i].copyInto(mergedL, pos)
            rightChunks[i].copyInto(mergedR, pos)
            pos += leftChunks[i].size
        }

        var mixed = StereoBuffer(mergedL, mergedR, sr)
        if (script.ambience.preset != "none") {
            onProgress(script.segments.size, script.segments.size, "Mixing ${script.ambience.preset} ambience & mastering…")
            val bed = VoxForgeDsp.generateAmbience(script.ambience.preset, mixed.frameCount, sr)
            mixed = VoxForgeDsp.mixAmbienceWithDucking(
                speech = mixed,
                ambience = bed,
                volumeDb = script.ambience.volumeDb,
                duckingDb = script.ambience.duckingDb,
                fadeInMs = script.ambience.fadeInMs,
                fadeOutMs = script.ambience.fadeOutMs,
            )
        }

        val mastered = VoxForgeDsp.masterNormalizeAndLimit(mixed, script.mastering.normalizePeakDb)
        val peaks = VoxForgeDsp.computeWaveformPeaks(mastered, bars = 88)

        val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
        val id = UUID.randomUUID().toString().take(8)
        val slug = script.title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(32).ifBlank { "narration" }
        val wavFile = File(exportsDir, "${slug}_$id.wav")
        WavCodec.encodeStereoToFile(mastered, wavFile)

        val srtContent = buildString {
            srtEntries.forEachIndexed { i, (s, e, t) ->
                appendLine(i + 1)
                appendLine("${formatSrtTime(s)} --> ${formatSrtTime(e)}")
                appendLine(t)
                appendLine()
            }
        }
        val srtFile = if (script.mastering.generateSubtitles) {
            File(exportsDir, "${slug}_$id.srt").also { it.writeText(srtContent) }
        } else null

        val export = RenderedExport(
            id = id,
            title = script.title,
            wavPath = wavFile.absolutePath,
            srtPath = srtFile?.absolutePath,
            durationSec = mastered.durationSec,
            segmentCount = script.segments.size,
            createdAtMs = System.currentTimeMillis(),
        )
        return RenderResult(export, peaks, srtContent, warnings)
    }

    suspend fun previewSegment(
        script: NarrationScript,
        segment: NarrationSegment,
        config: EngineConfig,
    ): RenderResult {
        val single = script.copy(
            title = "Preview · ${segment.expression}",
            ambience = script.ambience.copy(preset = "none"),
            segments = listOf(segment.copy(pauseBeforeMs = 0, pauseAfterMs = 0)),
        )
        return renderScript(single, config)
    }
}
