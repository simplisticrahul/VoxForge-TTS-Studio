"""LLM System Prompt generator so *any* AI model can emit ready-to-render VoxForge JSON."""

from __future__ import annotations

import json
from typing import Any

from .engines import EngineRegistry, get_registry
from .expressions import (
    EXPRESSION_PRESETS,
    VALID_EQ_PROFILES,
    VALID_PITCH_CONTOURS,
    VALID_REVERB_PRESETS,
    VALID_SPEED_CONTOURS,
)


def build_llm_prompt(
    topic: str = "",
    style: str = "cinematic audiobook",
    speakers: int = 2,
    target_engine: str = "kokoro",
    duration_hint: str = "60 seconds",
    language: str = "en-US",
    include_ambience: bool = True,
    registry: EngineRegistry | None = None,
) -> dict[str, Any]:
    """Generate a tailored copy-paste prompt for ChatGPT, Claude, Gemini, Llama, etc."""
    reg = registry or get_registry()
    voices = reg.list_voices(engine_id=target_engine if target_engine != "auto" else None, language=language if language != "auto" else None)
    sample_voices = [f"{v.id} ({v.gender}, {v.language})" for v in voices[:14]]
    if not sample_voices:
        sample_voices = ["af_heart", "am_adam", "bf_emma", "bm_george", "af_bella", "am_fenrir"]

    expr_lines = [
        f"- `{p.name}`: {p.description}" for p in EXPRESSION_PRESETS.values()
    ]

    user_topic_block = (
        f"Topic / Script Request:\n{topic.strip()}\n"
        if topic.strip()
        else "Topic / Script Request:\n[INSERT YOUR STORY, TOPIC, DIALOGUE, OR SCRIPT IDEA HERE]\n"
    )

    system_prompt = f"""You are an expert audio director, voice-acting coach, and scriptwriter creating a **VoxForge Narration JSON** script.
Your output must be **ONLY valid JSON** (no commentary before or after) following the exact specification below.

### Production Target
- Style / Genre: {style}
- Language: {language}
- Target Duration: ~{duration_hint}
- Number of Speakers: {speakers}
- Preferred TTS Engine: `{target_engine}` (also supports `auto`, `kokoro`, `edge`, `espeak`, `piper`, `openai`, `elevenlabs`, `azure`, `google`, `chatterbox`, `custom_http`)
- Suggested Voices for `{target_engine}`: {", ".join(sample_voices)}
- Ambience Bed: {"Include a matching preset (`warm_room`, `rain`, `vinyl`, `cinematic_drone`, `wind`, `cafe_hum`, or `none`)." if include_ambience else "Set ambience preset to `none`."}

### Available Expression Presets (works on ANY TTS engine!)
{chr(10).join(expr_lines)}

### Prosody & Variation Rules
1. Use **expressive variation** across lines so the narration feels genuinely acted — vary `expression`, `intensity` (`0.4`–`1.3`), `pitch_shift_semitones` (`-4.0` to `+4.0` subtle acting shifts), `formant_shift_semitones` (`-2.0` to `+2.0` for character age/size differentiation), `speed` (`0.78`–`1.28`), and `pause_after_ms` (`180`–`1200`).
2. `pitch_contour`: one of `{", ".join(VALID_PITCH_CONTOURS)}` (`auto` infers `?`, `!`, `...`).
3. `speed_contour`: one of `{", ".join(VALID_SPEED_CONTOURS)}`.
4. `vocal_cue`: optional subtle breath cue (`none`, `inhale`, `exhale`, `sigh`, `gasp`, `soft_breath`) with `cue_position` (`before` or `after`).
5. `emphasis`: array of 1–3 key words/phrases in the segment to stress subtly.
6. `effects`: optional object with `reverb` (`{", ".join(VALID_REVERB_PRESETS)}`), `reverb_mix` (`0.0`–`0.6`), `eq` (`{", ".join(VALID_EQ_PROFILES)}`), `warmth` (`-1`..`1`), `brightness` (`-1`..`1`), `breathiness` (`0`..`1`), `grit` (`0`..`1`), `tremolo` (`0`..`1`), `whisper` (bool), `telephone` (bool), `radio` (bool), `pan` (`-1` left .. `+1` right).
7. `direction`: short free-form acting direction string (automatically sent to instruction-capable engines like OpenAI `gpt-4o-mini-tts` and Azure/ElevenLabs).
8. Keep each segment to 1–3 crisp spoken sentences for natural breathing, accurate subtitles, and rich emotional pacing.

### Required JSON Shape
```json
{{
  "schema_version": "1.0",
  "title": "Short Title",
  "description": "One-sentence summary",
  "language": "{language}",
  "defaults": {{
    "engine": "{target_engine}",
    "voice": "{voices[0].id if voices else 'af_heart'}",
    "expression": "storyteller",
    "intensity": 0.85,
    "speed": 1.0,
    "pitch_shift_semitones": 0.0,
    "formant_shift_semitones": 0.0,
    "pause_after_ms": 420
  }},
  "cast": {{
    "narrator": {{
      "name": "Narrator",
      "engine": "{target_engine}",
      "voice": "{voices[0].id if voices else 'af_heart'}",
      "base_pitch_shift": -0.4,
      "base_formant_shift": -0.2,
      "base_speed": 0.96,
      "base_expression": "storyteller",
      "eq_profile": "studio",
      "reverb_preset": "room",
      "default_pan": 0.0
    }}
  }},
  "ambience": {{
    "preset": "{"cinematic_drone" if include_ambience else "none"}",
    "volume_db": -26.0,
    "ducking_db": -7.0,
    "fade_in_ms": 900,
    "fade_out_ms": 1800
  }},
  "mastering": {{
    "sample_rate": 44100,
    "channels": 2,
    "format": "wav",
    "target_lufs": -16.0,
    "true_peak_db": -1.0,
    "normalize_loudness": true,
    "generate_subtitles": true
  }},
  "segments": [
    {{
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
      "effects": {{
        "reverb": "room",
        "reverb_mix": 0.12
      }},
      "direction": "Open quietly with cinematic intrigue."
    }}
  ]
}}
```

{user_topic_block}
Return ONLY the JSON object."""

    return {
        "prompt": system_prompt,
        "recommended_voices": sample_voices,
        "expressions": list(EXPRESSION_PRESETS.keys()),
    }
