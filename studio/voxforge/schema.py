"""Pydantic v2 JSON Narration Schema & forgiving LLM output normalizer.

Designed so *any* LLM (Gemini, ChatGPT, Claude, Llama, DeepSeek, etc.) can
emit a single rich JSON prompt describing speakers, engines, voices, emotions,
pitch shifts, formant shifts, speed curves, pauses, emphasis, vocal cues,
acoustic effects, ambience, and mastering settings.
"""

from __future__ import annotations

import json
import re
from typing import Any, Literal
from pydantic import BaseModel, Field, field_validator, model_validator

from .expressions import (
    EXPRESSION_PRESETS,
    VALID_EQ_PROFILES,
    VALID_PITCH_CONTOURS,
    VALID_REVERB_PRESETS,
    VALID_SPEED_CONTOURS,
    resolve_expression,
)

OutputFormat = Literal["wav", "mp3", "flac", "ogg"]
PitchContour = Literal[
    "auto",
    "flat",
    "rising",
    "falling",
    "question",
    "exclamation",
    "wave",
    "dramatic_arc",
    "tense_rise",
    "soothing_fall",
]
SpeedContour = Literal["constant", "accelerate", "decelerate", "dramatic_slow_end"]
VocalCue = Literal["none", "inhale", "exhale", "sigh", "gasp", "soft_breath"]
CuePosition = Literal["before", "after"]
AmbiencePreset = Literal[
    "none",
    "warm_room",
    "rain",
    "vinyl",
    "cinematic_drone",
    "wind",
    "cafe_hum",
]


class ExpressionOverrides(BaseModel):
    """Fine-grained numeric overrides layered over the chosen expression preset."""

    pitch_shift_semitones: float | None = Field(default=None, ge=-12.0, le=12.0)
    formant_shift_semitones: float | None = Field(default=None, ge=-6.0, le=6.0)
    speed: float | None = Field(default=None, ge=0.45, le=2.5)
    pitch_contour: PitchContour | None = None
    pitch_range_semitones: float | None = Field(default=None, ge=0.0, le=6.0)
    speed_contour: SpeedContour | None = None
    volume_db: float | None = Field(default=None, ge=-24.0, le=12.0)
    warmth: float | None = Field(default=None, ge=-1.0, le=1.0)
    brightness: float | None = Field(default=None, ge=-1.0, le=1.0)
    compression: float | None = Field(default=None, ge=0.0, le=1.0)
    breathiness: float | None = Field(default=None, ge=0.0, le=1.0)
    grit: float | None = Field(default=None, ge=0.0, le=1.0)
    tremolo: float | None = Field(default=None, ge=0.0, le=1.0)
    whisper: bool | None = None
    reverb: str | None = None
    reverb_mix: float | None = Field(default=None, ge=0.0, le=0.85)


class EffectsConfig(BaseModel):
    """Per-segment acoustic effects applied after TTS synthesis."""

    reverb: str | None = Field(
        default=None,
        description=f"Acoustic space preset: {', '.join(VALID_REVERB_PRESETS)}",
    )
    reverb_mix: float | None = Field(default=None, ge=0.0, le=0.85)
    eq: str | None = Field(
        default=None,
        description=f"EQ curve preset: {', '.join(VALID_EQ_PROFILES)}",
    )
    warmth: float | None = Field(default=None, ge=-1.0, le=1.0)
    brightness: float | None = Field(default=None, ge=-1.0, le=1.0)
    breathiness: float | None = Field(default=None, ge=0.0, le=1.0)
    grit: float | None = Field(default=None, ge=0.0, le=1.0)
    tremolo: float | None = Field(default=None, ge=0.0, le=1.0)
    whisper: bool | None = None
    telephone: bool = False
    radio: bool = False
    pan: float = Field(default=0.0, ge=-1.0, le=1.0)

    @field_validator("reverb")
    @classmethod
    def validate_reverb(cls, value: str | None) -> str | None:
        if value is None:
            return None
        v = value.strip().lower()
        return v if v in VALID_REVERB_PRESETS else "studio"

    @field_validator("eq")
    @classmethod
    def validate_eq(cls, value: str | None) -> str | None:
        if value is None:
            return None
        v = value.strip().lower()
        return v if v in VALID_EQ_PROFILES else "studio"


class CharacterVoice(BaseModel):
    """Named speaker / character voice definition."""

    name: str | None = None
    description: str | None = None
    engine: str = Field(
        default="auto",
        description="TTS engine ID (auto, kokoro, edge, espeak, piper, openai, elevenlabs, azure, google, chatterbox, custom_http)",
    )
    voice: str = Field(
        default="auto",
        description="Engine-specific voice ID (or 'auto' for engine default).",
    )
    language: str | None = None
    base_pitch_shift: float = Field(default=0.0, ge=-12.0, le=12.0)
    base_formant_shift: float = Field(default=0.0, ge=-6.0, le=6.0)
    base_speed: float = Field(default=1.0, ge=0.45, le=2.5)
    base_expression: str = "neutral"
    eq_profile: str = "studio"
    reverb_preset: str = "studio"
    default_pan: float = Field(default=0.0, ge=-1.0, le=1.0)
    engine_params: dict[str, Any] = Field(default_factory=dict)


class SegmentDefaults(BaseModel):
    """Global defaults inherited by all segments unless overridden."""

    engine: str = "kokoro"
    voice: str = "af_heart"
    expression: str = "neutral"
    intensity: float = Field(default=0.80, ge=0.0, le=1.5)
    speed: float = Field(default=1.0, ge=0.45, le=2.5)
    pitch_shift_semitones: float = Field(default=0.0, ge=-12.0, le=12.0)
    formant_shift_semitones: float = Field(default=0.0, ge=-6.0, le=6.0)
    pause_after_ms: int = Field(default=350, ge=0, le=10000)


class BackgroundAmbience(BaseModel):
    """Optional procedural ambience bed or external audio file mixed beneath narration."""

    preset: AmbiencePreset = "none"
    file_path: str | None = None
    volume_db: float = Field(default=-24.0, ge=-48.0, le=0.0)
    ducking_db: float = Field(
        default=-6.0,
        ge=-24.0,
        le=0.0,
        description="How much to duck ambience while speech is active.",
    )
    fade_in_ms: int = Field(default=800, ge=0, le=10000)
    fade_out_ms: int = Field(default=1500, ge=0, le=15000)


class MasteringConfig(BaseModel):
    """Final mix and broadcast mastering settings."""

    sample_rate: Literal[24000, 44100, 48000] = 44100
    channels: Literal[1, 2] = 2
    format: OutputFormat = "wav"
    bitrate: Literal["128k", "192k", "256k", "320k"] = "256k"
    target_lufs: float = Field(default=-16.0, ge=-28.0, le=-9.0)
    true_peak_db: float = Field(default=-1.0, ge=-6.0, le=-0.1)
    normalize_loudness: bool = True
    trim_segment_silence: bool = True
    crossfade_ms: int = Field(default=25, ge=0, le=500)
    de_ess: bool = True
    master_eq: bool = True
    generate_subtitles: bool = True
    leading_silence_ms: int = Field(default=180, ge=0, le=5000)
    trailing_silence_ms: int = Field(default=420, ge=0, le=10000)


class NarrationSegment(BaseModel):
    """Single narrated line/beat with full expressive and acoustic direction."""

    id: str = Field(default="", description="Unique segment identifier.")
    speaker: str = Field(default="narrator", description="Speaker ID from cast.")
    text: str = Field(..., min_length=1, description="Text to narrate.")
    engine: str | None = None
    voice: str | None = None
    language: str | None = None
    expression: str = Field(
        default="neutral",
        description=f"Expression preset: {', '.join(EXPRESSION_PRESETS.keys())}",
    )
    intensity: float = Field(
        default=0.80,
        ge=0.0,
        le=1.5,
        description="Strength of expression shaping (0 = neutral, 1.0 = full, 1.5 = exaggerated).",
    )
    expression_overrides: ExpressionOverrides | None = None
    pitch_shift_semitones: float = Field(default=0.0, ge=-12.0, le=12.0)
    formant_shift_semitones: float = Field(default=0.0, ge=-6.0, le=6.0)
    pitch_contour: PitchContour = "auto"
    pitch_range_semitones: float | None = Field(default=None, ge=0.0, le=6.0)
    speed: float = Field(default=1.0, ge=0.45, le=2.5)
    speed_contour: SpeedContour | None = None
    volume_db: float = Field(default=0.0, ge=-24.0, le=12.0)
    pause_before_ms: int = Field(default=0, ge=0, le=10000)
    pause_after_ms: int | None = Field(default=None, ge=0, le=10000)
    crossfade_ms: int | None = Field(default=None, ge=0, le=500)
    emphasis: list[str] = Field(
        default_factory=list,
        description="Words or short phrases to stress subtly via energy/presence shaping.",
    )
    vocal_cue: VocalCue = "none"
    cue_position: CuePosition = "before"
    effects: EffectsConfig = Field(default_factory=EffectsConfig)
    direction: str | None = Field(
        default=None,
        description="Free-form acting direction passed to instruction-capable TTS engines.",
    )
    engine_params: dict[str, Any] = Field(default_factory=dict)
    metadata: dict[str, Any] = Field(default_factory=dict)


class NarrationScript(BaseModel):
    """Complete JSON narration specification generated by any LLM or user."""

    schema_version: str = "1.0"
    title: str = "Untitled Narration"
    description: str = ""
    language: str = "en-US"
    defaults: SegmentDefaults = Field(default_factory=SegmentDefaults)
    cast: dict[str, CharacterVoice] = Field(default_factory=dict)
    ambience: BackgroundAmbience = Field(default_factory=BackgroundAmbience)
    mastering: MasteringConfig = Field(default_factory=MasteringConfig)
    segments: list[NarrationSegment] = Field(..., min_length=1)
    metadata: dict[str, Any] = Field(default_factory=dict)

    @model_validator(mode="after")
    def populate_ids_and_defaults(self) -> "NarrationScript":
        for idx, seg in enumerate(self.segments, start=1):
            if not seg.id:
                seg.id = f"seg_{idx:03d}"
        if "narrator" not in self.cast and any(s.speaker == "narrator" for s in self.segments):
            self.cast["narrator"] = CharacterVoice(
                name="Narrator",
                engine=self.defaults.engine,
                voice=self.defaults.voice,
                base_expression=self.defaults.expression,
                base_speed=self.defaults.speed,
                base_pitch_shift=self.defaults.pitch_shift_semitones,
                base_formant_shift=self.defaults.formant_shift_semitones,
            )
        return self


def _extract_json_block(raw: str) -> tuple[str, list[str]]:
    """Strip markdown fences or surrounding LLM commentary around JSON."""
    warnings: list[str] = []
    text = raw.strip()
    if text.startswith("\ufeff"):
        text = text.lstrip("\ufeff")

    # Prefer fenced ```json ... ``` blocks if present
    fence_match = re.search(r"```(?:json|jsonc)?\s*(.*?)```", text, flags=re.DOTALL | re.IGNORECASE)
    if fence_match:
        text = fence_match.group(1).strip()
        warnings.append("Extracted JSON payload from markdown code fence.")
    elif not text.startswith("{"):
        first = text.find("{")
        last = text.rfind("}")
        if first != -1 and last != -1 and last > first:
            text = text[first : last + 1]
            warnings.append("Trimmed surrounding prose outside JSON object.")

    return text, warnings


def _clean_json_text(text: str) -> tuple[str, list[str]]:
    """Repair minor LLM JSON quirks: smart quotes, comments, trailing commas."""
    warnings: list[str] = []
    original = text

    replacements = {
        "\u201c": '"',
        "\u201d": '"',
        "\u2018": "'",
        "\u2019": "'",
    }
    for src, dst in replacements.items():
        if src in text:
            text = text.replace(src, dst)
    if text != original:
        warnings.append("Replaced curly/smart quotes with standard ASCII quotes.")

    # Strip // comments outside quoted strings safely
    no_comments = re.sub(r'(?<!:)//[^\n"]*$', "", text, flags=re.MULTILINE)
    if no_comments != text:
        text = no_comments
        warnings.append("Removed single-line // comments.")

    # Remove trailing commas before } or ]
    no_trailing = re.sub(r",\s*([}\]])", r"\1", text)
    if no_trailing != text:
        text = no_trailing
        warnings.append("Removed trailing commas.")

    return text, warnings


def _parse_pitch_value(value: Any, warnings: list[str], ctx: str) -> float:
    """Convert numeric or string pitch notations ('+2st', '-15%', 'high', '+4Hz') to semitones."""
    if value is None:
        return 0.0
    if isinstance(value, (int, float)):
        return max(-12.0, min(12.0, float(value)))
    if isinstance(value, str):
        s = value.strip().lower()
        named = {
            "very low": -4.0,
            "very_low": -4.0,
            "deep": -2.5,
            "low": -1.8,
            "slightly low": -0.8,
            "normal": 0.0,
            "neutral": 0.0,
            "default": 0.0,
            "medium": 0.0,
            "slightly high": 0.8,
            "high": 1.8,
            "very high": 3.5,
            "very_high": 3.5,
        }
        if s in named:
            warnings.append(f"{ctx}: converted pitch label '{value}' to {named[s]:+.1f} semitones.")
            return named[s]
        st_match = re.match(r"^([+-]?\d+(?:\.\d+)?)\s*(?:st|semitones?|semi)?$", s)
        if st_match:
            val = float(st_match.group(1))
            return max(-12.0, min(12.0, val))
        pct_match = re.match(r"^([+-]?\d+(?:\.\d+)?)\s*%$", s)
        if pct_match:
            pct = float(pct_match.group(1))
            # Convert percentage frequency change roughly to semitones: 12 * log2(1 + pct/100)
            import math
            ratio = max(0.25, min(4.0, 1.0 + pct / 100.0))
            st = round(12.0 * math.log2(ratio), 2)
            warnings.append(f"{ctx}: converted pitch '{value}' to {st:+.2f} semitones.")
            return max(-12.0, min(12.0, st))
        hz_match = re.match(r"^([+-]?\d+(?:\.\d+)?)\s*hz$", s)
        if hz_match:
            hz = float(hz_match.group(1))
            # Approximate around 160 Hz nominal vocal F0
            import math
            ratio = max(0.25, min(4.0, (160.0 + hz) / 160.0))
            st = round(12.0 * math.log2(ratio), 2)
            warnings.append(f"{ctx}: approximated pitch '{value}' as {st:+.2f} semitones.")
            return max(-12.0, min(12.0, st))
    warnings.append(f"{ctx}: unrecognized pitch '{value}', using 0.0 semitones.")
    return 0.0


def _parse_speed_value(value: Any, warnings: list[str], ctx: str) -> float:
    """Convert numeric, percentage ('+15%'), or label ('slow', 'fast') speed to multiplier."""
    if value is None:
        return 1.0
    if isinstance(value, (int, float)):
        return max(0.45, min(2.5, float(value)))
    if isinstance(value, str):
        s = value.strip().lower().rstrip("x")
        named = {
            "very slow": 0.72,
            "very_slow": 0.72,
            "slow": 0.85,
            "slightly slow": 0.92,
            "normal": 1.0,
            "medium": 1.0,
            "default": 1.0,
            "slightly fast": 1.08,
            "fast": 1.2,
            "brisk": 1.15,
            "very fast": 1.38,
            "very_fast": 1.38,
        }
        if s in named:
            warnings.append(f"{ctx}: converted speed label '{value}' to {named[s]:.2f}x.")
            return named[s]
        pct_match = re.match(r"^([+-]?\d+(?:\.\d+)?)\s*%$", s)
        if pct_match:
            raw_num = pct_match.group(1)
            pct = float(raw_num)
            if raw_num.startswith(("+", "-")):
                val = max(0.45, min(2.5, round(1.0 + pct / 100.0, 3)))
            else:
                val = max(0.45, min(2.5, round(pct / 100.0, 3)))
            warnings.append(f"{ctx}: converted speed '{value}' to {val:.2f}x.")
            return val
        try:
            val = float(s)
            return max(0.45, min(2.5, val))
        except ValueError:
            pass
    warnings.append(f"{ctx}: unrecognized speed '{value}', using 1.0x.")
    return 1.0


def _parse_pause_ms(value: Any, key_name: str, warnings: list[str], ctx: str) -> int | None:
    if value is None:
        return None
    if isinstance(value, str):
        s = value.strip().lower()
        ms_match = re.match(r"^(\d+(?:\.\d+)?)\s*ms$", s)
        if ms_match:
            return int(max(0, min(10000, float(ms_match.group(1)))))
        s_match = re.match(r"^(\d+(?:\.\d+)?)\s*s(?:ec(?:onds?)?)?$", s)
        if s_match:
            ms = int(max(0, min(10000, float(s_match.group(1)) * 1000)))
            warnings.append(f"{ctx}: converted '{value}' to {ms} ms.")
            return ms
        try:
            value = float(s)
        except ValueError:
            return None
    if isinstance(value, (int, float)):
        num = float(value)
        if not key_name.endswith("_ms") and 0 < num <= 10.0:
            ms = int(round(num * 1000))
            warnings.append(f"{ctx}: interpreted {key_name}={num} as {ms} ms.")
            return ms
        return int(max(0, min(10000, round(num))))
    return None


def _normalize_dict(data: dict[str, Any]) -> tuple[dict[str, Any], list[str]]:
    """Map alternate LLM-generated keys into the canonical VoxForge schema."""
    warnings: list[str] = []
    out = dict(data)

    # Top-level cast aliases
    for alias in ("voices", "speakers", "characters"):
        if alias in out and "cast" not in out:
            out["cast"] = out.pop(alias)
            warnings.append(f"Mapped top-level '{alias}' -> 'cast'.")

    # Top-level segments aliases
    for alias in ("narration", "lines", "script", "dialogue", "beats"):
        if alias in out and "segments" not in out:
            out["segments"] = out.pop(alias)
            warnings.append(f"Mapped top-level '{alias}' -> 'segments'.")

    # Allow single-string narration shortcut
    if "segments" not in out and isinstance(out.get("text"), str):
        out["segments"] = [{"text": out.pop("text")}]
        warnings.append("Wrapped top-level 'text' into a single narration segment.")

    # Normalize ambience if string preset provided
    bg_alias_map = {"room": "warm_room", "drone": "cinematic_drone", "music": "cinematic_drone"}
    if isinstance(out.get("ambience"), str):
        p = out["ambience"].strip().lower()
        out["ambience"] = {"preset": bg_alias_map.get(p, p)}
    for bg_key in ("background", "background_music"):
        if bg_key in out and "ambience" not in out:
            bg = out.pop(bg_key)
            if isinstance(bg, str):
                p = bg.strip().lower()
                out["ambience"] = {"preset": bg_alias_map.get(p, p)}
            else:
                out["ambience"] = bg
            warnings.append(f"Mapped '{bg_key}' -> 'ambience'.")

    # Normalize defaults
    if isinstance(out.get("defaults"), dict):
        d = dict(out["defaults"])
        if "pitch" in d and "pitch_shift_semitones" not in d:
            d["pitch_shift_semitones"] = _parse_pitch_value(d.pop("pitch"), warnings, "defaults")
        if "rate" in d and "speed" not in d:
            d["speed"] = _parse_speed_value(d.pop("rate"), warnings, "defaults")
        elif "speed" in d:
            d["speed"] = _parse_speed_value(d["speed"], warnings, "defaults")
        out["defaults"] = d

    # Normalize cast entries
    if isinstance(out.get("cast"), dict):
        cast_out: dict[str, Any] = {}
        for cid, cval in out["cast"].items():
            if isinstance(cval, str):
                cast_out[cid] = {"name": cid.title(), "voice": cval}
                warnings.append(f"Expanded shorthand cast['{cid}'] string to object.")
                continue
            if not isinstance(cval, dict):
                continue
            c = dict(cval)
            if "pitch" in c and "base_pitch_shift" not in c:
                c["base_pitch_shift"] = _parse_pitch_value(c.pop("pitch"), warnings, f"cast.{cid}")
            if "speed" in c and "base_speed" not in c:
                c["base_speed"] = _parse_speed_value(c.pop("speed"), warnings, f"cast.{cid}")
            elif "rate" in c and "base_speed" not in c:
                c["base_speed"] = _parse_speed_value(c.pop("rate"), warnings, f"cast.{cid}")
            if "expression" in c and "base_expression" not in c:
                c["base_expression"] = c.pop("expression")
            elif "emotion" in c and "base_expression" not in c:
                c["base_expression"] = c.pop("emotion")
            cast_out[cid] = c
        out["cast"] = cast_out

    # Normalize segments
    raw_segments = out.get("segments", [])
    if isinstance(raw_segments, list):
        seg_out: list[dict[str, Any]] = []
        for idx, item in enumerate(raw_segments, start=1):
            ctx = f"segments[{idx}]"
            if isinstance(item, str):
                seg_out.append({"id": f"seg_{idx:03d}", "text": item})
                warnings.append(f"{ctx}: expanded plain string into narration segment.")
                continue
            if not isinstance(item, dict):
                continue
            s = dict(item)
            if "character" in s and "speaker" not in s:
                s["speaker"] = s.pop("character")
            if "content" in s and "text" not in s:
                s["text"] = s.pop("content")
            if "line" in s and "text" not in s:
                s["text"] = s.pop("line")
            for expr_alias in ("emotion", "mood", "tone", "style"):
                if expr_alias in s and "expression" not in s:
                    s["expression"] = s.pop(expr_alias)
                    warnings.append(f"{ctx}: mapped '{expr_alias}' -> 'expression'.")
            if "expression" in s:
                preset, w = resolve_expression(str(s["expression"]))
                if w:
                    warnings.append(f"{ctx}: {w}")
                s["expression"] = preset.name
            for pitch_alias in ("pitch", "pitch_shift", "pitch_semitones"):
                if pitch_alias in s and "pitch_shift_semitones" not in s:
                    s["pitch_shift_semitones"] = _parse_pitch_value(s.pop(pitch_alias), warnings, ctx)
                    break
            else:
                if "pitch_shift_semitones" in s:
                    s["pitch_shift_semitones"] = _parse_pitch_value(s["pitch_shift_semitones"], warnings, ctx)
            for speed_alias in ("rate", "tempo"):
                if speed_alias in s and "speed" not in s:
                    s["speed"] = _parse_speed_value(s.pop(speed_alias), warnings, ctx)
                    break
            else:
                if "speed" in s:
                    s["speed"] = _parse_speed_value(s["speed"], warnings, ctx)
            if "pause_before" in s and "pause_before_ms" not in s:
                val = _parse_pause_ms(s.pop("pause_before"), "pause_before", warnings, ctx)
                if val is not None:
                    s["pause_before_ms"] = val
            if "pause_after" in s and "pause_after_ms" not in s:
                val = _parse_pause_ms(s.pop("pause_after"), "pause_after", warnings, ctx)
                if val is not None:
                    s["pause_after_ms"] = val
            if "pause" in s and "pause_after_ms" not in s:
                val = _parse_pause_ms(s.pop("pause"), "pause", warnings, ctx)
                if val is not None:
                    s["pause_after_ms"] = val
            if "gain_db" in s and "volume_db" not in s:
                s["volume_db"] = s.pop("gain_db")
            if "pitch_contour" in s:
                pc = str(s["pitch_contour"]).strip().lower().replace(" ", "_").replace("-", "_")
                s["pitch_contour"] = pc if pc in VALID_PITCH_CONTOURS else "auto"
            if "speed_contour" in s and s["speed_contour"] is not None:
                sc = str(s["speed_contour"]).strip().lower().replace(" ", "_").replace("-", "_")
                s["speed_contour"] = sc if sc in VALID_SPEED_CONTOURS else "constant"
            if "effects" in s and isinstance(s["effects"], list):
                eff_dict: dict[str, Any] = {}
                for fx in s["effects"]:
                    fx_low = str(fx).strip().lower()
                    if fx_low == "whisper":
                        eff_dict["whisper"] = True
                    elif fx_low in ("phone", "telephone"):
                        eff_dict["telephone"] = True
                    elif fx_low == "radio":
                        eff_dict["radio"] = True
                    elif fx_low in VALID_REVERB_PRESETS:
                        eff_dict["reverb"] = fx_low
                    elif fx_low in VALID_EQ_PROFILES:
                        eff_dict["eq"] = fx_low
                s["effects"] = eff_dict
                warnings.append(f"{ctx}: converted effects list into effects object.")
            seg_out.append(s)
        out["segments"] = seg_out

    return out, warnings


def repair_and_parse_script(raw_input: str | dict[str, Any]) -> tuple[NarrationScript, list[str]]:
    """Parse and repair JSON narration scripts generated by any LLM.

    Accepts either a raw string (even with markdown fences/prose/trailing commas)
    or an already-parsed dict. Returns (validated_script, repair_warnings).
    """
    warnings: list[str] = []
    if isinstance(raw_input, dict):
        data = raw_input
    else:
        extracted, w1 = _extract_json_block(raw_input)
        warnings.extend(w1)
        cleaned, w2 = _clean_json_text(extracted)
        warnings.extend(w2)
        try:
            data = json.loads(cleaned)
        except json.JSONDecodeError as exc:
            raise ValueError(f"Invalid JSON at line {exc.lineno}, column {exc.colno}: {exc.msg}") from exc
        if not isinstance(data, dict):
            raise ValueError("Top-level narration JSON must be an object containing 'segments'.")

    normalized, w3 = _normalize_dict(data)
    warnings.extend(w3)
    script = NarrationScript.model_validate(normalized)
    return script, warnings


def export_json_schema() -> dict[str, Any]:
    """Export canonical JSON Schema (Draft 2020-12 compatible) for LLM structured output."""
    return NarrationScript.model_json_schema()
