package com.voxforge.studio.model

object LlmPromptBuilder {
    fun build(
        topic: String,
        style: String = "cinematic audiobook",
        language: String = "en-US",
        speakers: Int = 2,
        engine: String = "android_tts",
        includeAmbience: Boolean = true,
    ): String {
        val exprList = ExpressionCatalog.PRESETS.joinToString("\n") { "- `${it.name}`: ${it.description}" }
        val topicLine = if (topic.isBlank()) "[INSERT YOUR STORY, TOPIC, OR SCRIPT HERE]" else topic.trim()
        return """
You are an audio director and voice-acting coach creating a **VoxForge Narration JSON** script.
Return **ONLY valid JSON** (no commentary before or after).

### Target
- Style: $style
- Language: $language
- Speakers: $speakers
- Engine: `$engine` (supports `android_tts`, `openai`, `elevenlabs`, `azure`, `google`, `voxforge_server`, `custom_http`)
- Ambience: ${if (includeAmbience) "Choose one of `warm_room`, `rain`, `vinyl`, `cinematic_drone`, `wind`, `cafe_hum`, or `none`." else "Set `none`."}

### Expression Presets (works on ANY voice!)
$exprList

### Controls per Segment
- `expression`: preset name from above
- `intensity`: `0.0` to `1.5` (default `0.9`)
- `pitch_shift_semitones`: `-12.0` to `+12.0` (subtle shifts like `-1.5` to `+2.0` sound natural)
- `pitch_contour`: ${ExpressionCatalog.PITCH_CONTOURS.joinToString(", ")}
- `speed`: `0.5` to `2.0` (e.g. `0.88` dramatic, `1.15` urgent)
- `pause_before_ms` / `pause_after_ms`: milliseconds of silence
- `vocal_cue`: ${ExpressionCatalog.VOCAL_CUES.joinToString(", ")} (`cue_position`: `before` or `after`)
- Inline text tags: `[pause:400]` inserts silence; `*word*` adds subtle emphasis
- `effects`: `{ "reverb": "room|hall|cathedral|dry|studio|radio", "whisper": false, "telephone": false, "radio": false, "pan": -1.0..1.0 }`

### Required JSON Shape
```json
{
  "schema_version": "1.0",
  "title": "Short Title",
  "language": "$language",
  "defaults": { "engine": "$engine", "voice": "auto", "pause_after_ms": 420 },
  "cast": {
    "narrator": { "name": "Narrator", "engine": "$engine", "voice": "auto", "base_pitch_shift": -0.4, "base_speed": 0.96, "default_pan": 0.0 }
  },
  "ambience": { "preset": "${if (includeAmbience) "rain" else "none"}", "volume_db": -25, "ducking_db": -7 },
  "mastering": { "sample_rate": 24000, "channels": 2, "true_peak_db": -1.0, "generate_subtitles": true },
  "segments": [
    {
      "id": "seg_001",
      "speaker": "narrator",
      "text": "Spoken line with natural rhythm.",
      "expression": "dramatic",
      "intensity": 0.95,
      "pitch_shift_semitones": -0.5,
      "pitch_contour": "dramatic_arc",
      "speed": 0.92,
      "pause_after_ms": 580,
      "vocal_cue": "soft_breath",
      "effects": { "reverb": "room" },
      "direction": "Open softly with cinematic weight."
    }
  ]
}
```

Topic / Script Request:
$topicLine

Return ONLY the JSON object.
        """.trimIndent()
    }
}

object SampleTemplates {
    data class Template(val id: String, val title: String, val json: String)

    val ALL: List<Template> = listOf(
        Template(
            id = "blackridge",
            title = "Blackridge Thriller",
            json = """
{
  "schema_version": "1.0",
  "title": "The Last Signal at Blackridge",
  "language": "en-US",
  "defaults": { "engine": "android_tts", "voice": "auto", "pause_after_ms": 460 },
  "cast": {
    "narrator": { "name": "Narrator", "engine": "android_tts", "voice": "auto", "base_pitch_shift": -0.6, "base_speed": 0.95, "base_expression": "dramatic", "reverb_preset": "room", "default_pan": 0.0 },
    "maya": { "name": "Maya", "engine": "android_tts", "voice": "auto", "base_pitch_shift": 1.6, "base_speed": 1.03, "base_expression": "neutral", "reverb_preset": "studio", "default_pan": -0.25 },
    "radio": { "name": "Shortwave", "engine": "android_tts", "voice": "auto", "base_pitch_shift": -1.4, "base_speed": 1.0, "base_expression": "urgent", "reverb_preset": "radio", "default_pan": 0.35 }
  },
  "ambience": { "preset": "rain", "volume_db": -26, "ducking_db": -8 },
  "mastering": { "sample_rate": 24000, "channels": 2, "true_peak_db": -1.0, "generate_subtitles": true },
  "segments": [
    { "id": "seg_001", "speaker": "narrator", "text": "At three fourteen in the morning, the dead relay tower above Blackridge flickered back to life.", "expression": "dramatic", "intensity": 0.95, "pitch_contour": "dramatic_arc", "speed": 0.93, "pause_after_ms": 600, "vocal_cue": "soft_breath", "effects": { "reverb": "hall" } },
    { "id": "seg_002", "speaker": "maya", "text": "Wait... did you hear that? [pause:420] That frequency was shut down twenty years ago!", "expression": "suspenseful", "intensity": 0.92, "pitch_contour": "question", "speed": 1.0, "pause_after_ms": 400, "vocal_cue": "inhale" },
    { "id": "seg_003", "speaker": "radio", "text": "Do not answer the beacon. Seal the doors right now.", "expression": "urgent", "intensity": 0.95, "pitch_contour": "tense_rise", "speed": 1.06, "pause_after_ms": 540, "effects": { "radio": true, "grit": 0.28, "pan": 0.38 } },
    { "id": "seg_004", "speaker": "maya", "text": "Someone is still up there in the storm.", "expression": "whisper", "intensity": 0.95, "speed": 0.92, "pause_after_ms": 620, "vocal_cue": "exhale", "cue_position": "after", "effects": { "whisper": true, "reverb": "dry" } },
    { "id": "seg_005", "speaker": "narrator", "text": "And far below the ridge, the iron gate began to open... all on its own.", "expression": "dramatic", "intensity": 1.05, "pitch_shift_semitones": -0.8, "pitch_contour": "soothing_fall", "speed": 0.88, "effects": { "reverb": "cathedral" } }
  ]
}
            """.trimIndent(),
        ),
        Template(
            id = "expressions",
            title = "Expression Showcase",
            json = """
{
  "schema_version": "1.0",
  "title": "Single Voice Expression Showcase",
  "language": "en-US",
  "defaults": { "engine": "android_tts", "voice": "auto", "pause_after_ms": 480 },
  "cast": {
    "actor": { "name": "Single Voice", "engine": "android_tts", "voice": "auto" }
  },
  "ambience": { "preset": "none" },
  "mastering": { "sample_rate": 24000, "channels": 2, "true_peak_db": -1.0, "generate_subtitles": true },
  "segments": [
    { "id": "e1", "speaker": "actor", "text": "One voice, transformed completely by JSON expression controls.", "expression": "neutral", "intensity": 0.8 },
    { "id": "e2", "speaker": "actor", "text": "We actually pulled it off! Every single line sounds alive!", "expression": "excited", "intensity": 1.05 },
    { "id": "e3", "speaker": "actor", "text": "Lean in close, nobody else is supposed to hear this secret.", "expression": "whisper", "intensity": 1.0, "vocal_cue": "soft_breath" },
    { "id": "e4", "speaker": "actor", "text": "Across ten thousand years of silence, one signal survived.", "expression": "dramatic", "intensity": 1.05, "pitch_shift_semitones": -0.8 },
    { "id": "e5", "speaker": "actor", "text": "I waited by the harbor until the last lantern faded away.", "expression": "sad", "intensity": 0.95, "vocal_cue": "sigh", "cue_position": "after" },
    { "id": "e6", "speaker": "actor", "text": "You had one chance to tell the truth, and you threw it away!", "expression": "angry", "intensity": 1.05 },
    { "id": "e7", "speaker": "actor", "text": "Please tell me you locked that door before coming inside?", "expression": "fearful", "intensity": 0.95, "pitch_contour": "question" }
  ]
}
            """.trimIndent(),
        ),
        Template(
            id = "hindi_mix",
            title = "English + Hindi",
            json = """
{
  "schema_version": "1.0",
  "title": "Echoes Across Worlds",
  "language": "en-IN",
  "defaults": { "engine": "android_tts", "voice": "auto", "pause_after_ms": 500 },
  "cast": {
    "guide": { "name": "Guide", "engine": "android_tts", "voice": "auto", "language": "en-IN", "base_expression": "storyteller" },
    "meera": { "name": "Meera", "engine": "android_tts", "voice": "auto", "language": "hi-IN", "base_pitch_shift": 1.2, "base_expression": "tender" }
  },
  "ambience": { "preset": "cinematic_drone", "volume_db": -26, "ducking_db": -6 },
  "mastering": { "sample_rate": 24000, "channels": 2, "true_peak_db": -1.0, "generate_subtitles": true },
  "segments": [
    { "id": "m1", "speaker": "guide", "text": "Every story carries a different melody in the language it breathes in.", "expression": "storyteller", "intensity": 0.9, "speed": 0.94 },
    { "id": "m2", "speaker": "meera", "text": "नमस्ते! हर भाषा की अपनी एक खूबसूरती होती है, और आवाज़ से ही कहानी में जान आती है।", "language": "hi-IN", "expression": "tender", "intensity": 0.88, "speed": 0.96 },
    { "id": "m3", "speaker": "guide", "text": "Together, pitch, speed, and expression turn words into cinema.", "expression": "dramatic", "intensity": 0.95, "speed": 0.92 }
  ]
}
            """.trimIndent(),
        ),
    )
}
