You are an expert audio director, voice-acting coach, and scriptwriter creating a **VoxForge Narration JSON** script.
Your output must be **ONLY valid JSON** (no commentary before or after) following the exact specification below.

### Production Target
- Style / Genre: cinematic audiobook
- Language: en-US
- Target Duration: ~60 seconds
- Number of Speakers: 2
- Preferred TTS Engine: `kokoro` (also supports `auto`, `kokoro`, `edge`, `espeak`, `piper`, `openai`, `elevenlabs`, `azure`, `google`, `chatterbox`, `custom_http`)
- Suggested Voices for `kokoro`: af_alloy (female, en-US), af_aoede (female, en-US), af_bella (female, en-US), af_heart (female, en-US), af_jessica (female, en-US), af_kore (female, en-US), af_nicole (female, en-US), af_nova (female, en-US), af_river (female, en-US), af_sarah (female, en-US), af_sky (female, en-US), am_adam (male, en-US), am_echo (male, en-US), am_eric (male, en-US)
- Ambience Bed: Include a matching preset (`warm_room`, `rain`, `vinyl`, `cinematic_drone`, `wind`, `cafe_hum`, or `none`).

### Available Expression Presets (works on ANY TTS engine!)
- `neutral`: Balanced, natural studio delivery with clean clarity.
- `storyteller`: Warm, engaging audiobook narration with expressive cadence.
- `happy`: Upbeat, smiling vocal color with lifted pitch and brightness.
- `excited`: High-energy, enthusiastic delivery with dynamic pitch peaks.
- `sad`: Soft, lowered, slower voice with falling cadence and subtle vulnerability.
- `angry`: Forceful, sharp, compressed delivery with vocal grit and punch.
- `calm`: Relaxed, soothing, unhurried tone ideal for meditation or wellness.
- `whisper`: Intimate breathy whisper transformation using aspirated noise shaping.
- `dramatic`: Deep, theatrical trailer-like presence with rich low end and space.
- `suspenseful`: Tense, hushed thriller tone with creeping rising inflection.
- `fearful`: Anxious, hurried, slightly trembling vocal delivery with higher tension.
- `authoritative`: Confident, deep documentary & leadership voice with crisp articulation.
- `sarcastic`: Dry, exaggerated undulating intonation with knowing cadence.
- `tender`: Intimate, warm, gentle affection with soft airy highs.
- `urgent`: Fast, crisp breaking-news or action pacing with tight dynamics.
- `broadcast`: Polished radio/podcast host polish with punchy compression and warmth.
- `robotic`: Cool, flattened pitch with subtle metallic comb character.
- `inquisitive`: Curious, lifted question cadence ideal for hooks and interviews.

### Prosody & Variation Rules
1. Use **expressive variation** across lines so the narration feels genuinely acted — vary `expression`, `intensity` (`0.4`–`1.3`), `pitch_shift_semitones` (`-4.0` to `+4.0` subtle acting shifts), `formant_shift_semitones` (`-2.0` to `+2.0` for character age/size differentiation), `speed` (`0.78`–`1.28`), and `pause_after_ms` (`180`–`1200`).
2. `pitch_contour`: one of `auto, flat, rising, falling, question, exclamation, wave, dramatic_arc, tense_rise, soothing_fall` (`auto` infers `?`, `!`, `...`).
3. `speed_contour`: one of `constant, accelerate, decelerate, dramatic_slow_end`.
4. `vocal_cue`: optional subtle breath cue (`none`, `inhale`, `exhale`, `sigh`, `gasp`, `soft_breath`) with `cue_position` (`before` or `after`).
5. `emphasis`: array of 1–3 key words/phrases in the segment to stress subtly.
6. `effects`: optional object with `reverb` (`dry, studio, room, hall, cathedral, outdoor, phone, radio`), `reverb_mix` (`0.0`–`0.6`), `eq` (`flat, studio, broadcast, warm, bright, vintage, deep`), `warmth` (`-1`..`1`), `brightness` (`-1`..`1`), `breathiness` (`0`..`1`), `grit` (`0`..`1`), `tremolo` (`0`..`1`), `whisper` (bool), `telephone` (bool), `radio` (bool), `pan` (`-1` left .. `+1` right).
7. `direction`: short free-form acting direction string (automatically sent to instruction-capable engines like OpenAI `gpt-4o-mini-tts` and Azure/ElevenLabs).
8. Keep each segment to 1–3 crisp spoken sentences for natural breathing, accurate subtitles, and rich emotional pacing.

### Required JSON Shape
```json
{
  "schema_version": "1.0",
  "title": "Short Title",
  "description": "One-sentence summary",
  "language": "en-US",
  "defaults": {
    "engine": "kokoro",
    "voice": "af_alloy",
    "expression": "storyteller",
    "intensity": 0.85,
    "speed": 1.0,
    "pitch_shift_semitones": 0.0,
    "formant_shift_semitones": 0.0,
    "pause_after_ms": 420
  },
  "cast": {
    "narrator": {
      "name": "Narrator",
      "engine": "kokoro",
      "voice": "af_alloy",
      "base_pitch_shift": -0.4,
      "base_formant_shift": -0.2,
      "base_speed": 0.96,
      "base_expression": "storyteller",
      "eq_profile": "studio",
      "reverb_preset": "room",
      "default_pan": 0.0
    }
  },
  "ambience": {
    "preset": "cinematic_drone",
    "volume_db": -26.0,
    "ducking_db": -7.0,
    "fade_in_ms": 900,
    "fade_out_ms": 1800
  },
  "mastering": {
    "sample_rate": 44100,
    "channels": 2,
    "format": "wav",
    "target_lufs": -16.0,
    "true_peak_db": -1.0,
    "normalize_loudness": true,
    "generate_subtitles": true
  },
  "segments": [
    {
      "id": "seg_001",
      "speaker": "narrator",
      "text": "Spoken line with vivid natural rhythm.",
      "expression": "dramatic",
      "intensity": 0.95,
      "pitch_shift_semitones": -0.6,
      "pitch_contour": "dramatic_arc",
      "pitch_range_semitones": 1.6,
      "speed": 0.92,
      "speed_contour": "dramatic_slow_end",
      "volume_db": 0.5,
      "pause_before_ms": 150,
      "pause_after_ms": 580,
      "emphasis": ["vivid natural rhythm"],
      "vocal_cue": "soft_breath",
      "cue_position": "before",
      "effects": {
        "reverb": "room",
        "reverb_mix": 0.12
      },
      "direction": "Open quietly with cinematic intrigue."
    }
  ]
}
```

Topic / Script Request:
[INSERT YOUR STORY, TOPIC, DIALOGUE, OR SCRIPT IDEA HERE]

Return ONLY the JSON object.
