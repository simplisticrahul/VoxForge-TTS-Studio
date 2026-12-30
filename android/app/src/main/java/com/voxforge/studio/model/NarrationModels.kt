package com.voxforge.studio.model

data class CharacterVoice(
    val name: String = "Narrator",
    val engine: String = "android_tts",
    val voice: String = "auto",
    val language: String? = null,
    val basePitchShift: Float = 0f,
    val baseSpeed: Float = 1f,
    val baseExpression: String = "neutral",
    val reverbPreset: String = "studio",
    val defaultPan: Float = 0f,
)

data class SegmentEffects(
    val reverb: String? = null,
    val reverbMix: Float? = null,
    val warmth: Float? = null,
    val brightness: Float? = null,
    val breathiness: Float? = null,
    val grit: Float? = null,
    val tremolo: Float? = null,
    val whisper: Boolean? = null,
    val telephone: Boolean = false,
    val radio: Boolean = false,
    val pan: Float = 0f,
)

data class NarrationSegment(
    val id: String = "seg_001",
    val speaker: String = "narrator",
    val text: String = "",
    val engine: String? = null,
    val voice: String? = null,
    val language: String? = null,
    val expression: String = "neutral",
    val intensity: Float = 0.85f,
    val pitchShiftSemitones: Float = 0f,
    val pitchContour: String = "auto",
    val pitchRangeSemitones: Float? = null,
    val speed: Float = 1f,
    val volumeDb: Float = 0f,
    val pauseBeforeMs: Int = 0,
    val pauseAfterMs: Int? = null,
    val vocalCue: String = "none",
    val cuePosition: String = "before",
    val effects: SegmentEffects = SegmentEffects(),
    val direction: String? = null,
)

data class AmbienceConfig(
    val preset: String = "none",
    val volumeDb: Float = -25f,
    val duckingDb: Float = -6f,
    val fadeInMs: Int = 700,
    val fadeOutMs: Int = 1400,
)

data class MasteringConfig(
    val sampleRate: Int = 24000,
    val channels: Int = 2,
    val normalizePeakDb: Float = -1.0f,
    val generateSubtitles: Boolean = true,
)

data class NarrationScript(
    val title: String = "Untitled Narration",
    val description: String = "",
    val language: String = "en-US",
    val defaultEngine: String = "android_tts",
    val defaultVoice: String = "auto",
    val defaultPauseAfterMs: Int = 380,
    val cast: Map<String, CharacterVoice> = emptyMap(),
    val ambience: AmbienceConfig = AmbienceConfig(),
    val mastering: MasteringConfig = MasteringConfig(),
    val segments: List<NarrationSegment> = emptyList(),
)

data class EngineConfig(
    val defaultEngine: String = "android_tts",
    val systemTtsPackage: String = "",
    val openaiApiKey: String = "",
    val openaiBaseUrl: String = "https://api.openai.com/v1",
    val openaiModel: String = "gpt-4o-mini-tts",
    val elevenLabsApiKey: String = "",
    val azureSpeechKey: String = "",
    val azureSpeechRegion: String = "eastus",
    val googleTtsApiKey: String = "",
    val voxforgeServerUrl: String = "",
    val customHttpUrl: String = "",
    val customHttpBodyTemplate: String =
        """{"text":"{text}","voice":"{voice}","speed":{speed},"pitch_semitones":{pitch_semitones},"expression":"{expression}","language":"{language}"}""",
)

data class RenderedExport(
    val id: String,
    val title: String,
    val wavPath: String,
    val srtPath: String?,
    val durationSec: Float,
    val segmentCount: Int,
    val createdAtMs: Long,
)
