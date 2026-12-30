"""Kokoro-82M v1.0 local neural TTS engine (ONNX, 24kHz, 54 voices + voice blending)."""

from __future__ import annotations

import os
import re
import threading
from pathlib import Path
from typing import Any

import numpy as np

from .base import SynthesisRequest, SynthesisResult, TTSEngine, VoiceInfo

_LANG_MAP = {
    "a": "en-US",
    "b": "en-GB",
    "e": "es-ES",
    "f": "fr-FR",
    "h": "hi-IN",
    "i": "it-IT",
    "j": "ja-JP",
    "p": "pt-BR",
    "z": "zh-CN",
}

_KOKORO_LANG_CODES = {
    "en-us": "en-us",
    "en-gb": "en-gb",
    "en": "en-us",
    "es": "es",
    "es-es": "es",
    "fr": "fr-fr",
    "fr-fr": "fr-fr",
    "hi": "hi",
    "hi-in": "hi",
    "it": "it",
    "it-it": "it",
    "ja": "ja",
    "ja-jp": "ja",
    "pt": "pt-br",
    "pt-br": "pt-br",
    "zh": "cmn",
    "zh-cn": "cmn",
}

_FEATURED_DESCRIPTIONS = {
    "af_heart": "Signature warm, expressive American female voice.",
    "af_bella": "Bright, clear, engaging American female narrator.",
    "af_nova": "Modern, crisp American female commercial voice.",
    "af_nicole": "Soft, intimate, close-mic American female voice.",
    "af_aoede": "Smooth, articulate American female storyteller.",
    "af_sky": "Airy, youthful American female voice.",
    "am_adam": "Rich, grounded American male narrator.",
    "am_michael": "Clear, professional American male broadcast voice.",
    "am_fenrir": "Deep, cinematic American male dramatic voice.",
    "am_onyx": "Velvety, low-register American male voice.",
    "am_puck": "Lively, playful, energetic American male voice.",
    "am_echo": "Smooth, balanced American male voice.",
    "bf_emma": "Refined British female documentary voice.",
    "bf_isabella": "Warm, literary British female audiobook voice.",
    "bm_george": "Classic authoritative British male narrator.",
    "bm_daniel": "Crisp, articulate British male host voice.",
    "bm_fable": "Expressive British male storyteller voice.",
    "hf_alpha": "Natural Hindi female neural voice.",
    "hm_omega": "Natural Hindi male neural voice.",
}


def _default_model_dir() -> Path:
    env_dir = os.environ.get("VOXFORGE_KOKORO_DIR")
    if env_dir:
        return Path(env_dir)
    # Package root is voxforge/voxforge/engines -> go up 3 levels to /home/antigravity/voxforge
    return Path(__file__).resolve().parents[2] / "models" / "kokoro"


class KokoroEngine(TTSEngine):
    id = "kokoro"
    name = "Kokoro-82M Neural (Local)"
    description = "Studio-quality 24kHz open-weight neural TTS running 100% locally via ONNX with 54 voices & voice blending (e.g. '0.6*af_heart+0.4*af_bella')."
    mode = "local"
    supports_native_expression = False
    supports_voice_blending = True
    default_voice = "af_heart"

    def __init__(self, model_dir: Path | None = None) -> None:
        self.model_dir = model_dir or _default_model_dir()
        self.model_path = self.model_dir / "kokoro-v1.0.onnx"
        self.voices_path = self.model_dir / "voices-v1.0.bin"
        self._instance: Any = None
        self._lock = threading.Lock()
        self._voices_cache: list[str] | None = None

    def is_available(self) -> tuple[bool, str]:
        try:
            import kokoro_onnx  # noqa: F401
        except ImportError:
            return False, "Package 'kokoro-onnx' is not installed."
        if not self.model_path.exists() or not self.voices_path.exists():
            return (
                False,
                f"Model files missing in {self.model_dir} (needs kokoro-v1.0.onnx & voices-v1.0.bin).",
            )
        return True, f"Ready (local ONNX model at {self.model_dir.name}/)."

    def _get_kokoro(self) -> Any:
        if self._instance is None:
            with self._lock:
                if self._instance is None:
                    import kokoro_onnx
                    self._instance = kokoro_onnx.Kokoro(
                        str(self.model_path),
                        str(self.voices_path),
                    )
                    self._voices_cache = sorted(self._instance.get_voices())
        return self._instance

    def _infer_voice_info(self, vid: str) -> VoiceInfo:
        prefix = vid[:2] if len(vid) >= 2 else "af"
        lang = _LANG_MAP.get(prefix[0], "en-US")
        gender = "female" if len(prefix) > 1 and prefix[1] == "f" else "male"
        pretty = vid.split("_", 1)[-1].replace("_", " ").title()
        desc = _FEATURED_DESCRIPTIONS.get(vid, f"Kokoro-82M {lang} {gender} neural voice.")
        tags = [lang, gender, "neural", "offline"]
        if vid in _FEATURED_DESCRIPTIONS:
            tags.append("featured")
        return VoiceInfo(
            id=vid,
            name=f"{pretty} ({lang})",
            language=lang,
            gender=gender,
            engine=self.id,
            description=desc,
            tags=tags,
        )

    def list_voices(self, language: str | None = None) -> list[VoiceInfo]:
        ok, _ = self.is_available()
        if not ok:
            return []
        try:
            kokoro = self._get_kokoro()
            vids = self._voices_cache or sorted(kokoro.get_voices())
        except Exception:
            return []
        infos = [self._infer_voice_info(v) for v in vids]
        if language:
            lang_low = language.lower().split("-")[0]
            infos = [v for v in infos if v.language.lower().startswith(lang_low)]
        return infos

    def _resolve_voice_or_blend(self, kokoro: Any, voice_spec: str) -> tuple[Any, str, list[str]]:
        warnings: list[str] = []
        raw = (voice_spec or self.default_voice).strip()
        if raw.lower() == "auto":
            raw = self.default_voice
        available = set(self._voices_cache or kokoro.get_voices())

        # Support voice blending syntax: "0.7*af_heart+0.3*af_bella" or "af_heart+am_adam"
        if "+" in raw:
            parts = [p.strip() for p in raw.split("+") if p.strip()]
            blended = None
            total_w = 0.0
            used: list[str] = []
            for part in parts:
                match = re.match(r"^(?:(\d+(?:\.\d+)?)\s*\*\s*)?([a-zA-Z0-9_]+)$", part)
                if not match:
                    continue
                weight = float(match.group(1)) if match.group(1) else 1.0
                vid = match.group(2)
                if vid not in available:
                    warnings.append(f"Blend voice '{vid}' not found in Kokoro, skipped.")
                    continue
                emb = np.asarray(kokoro.get_voice_style(vid), dtype=np.float32)
                blended = emb * weight if blended is None else blended + emb * weight
                total_w += weight
                used.append(f"{weight:g}*{vid}")
            if blended is not None and total_w > 0:
                return (blended / total_w).astype(np.float32), "+".join(used), warnings

        if raw not in available:
            warnings.append(f"Kokoro voice '{raw}' not found, falling back to '{self.default_voice}'.")
            raw = self.default_voice if self.default_voice in available else next(iter(available))
        return raw, raw, warnings

    def _resolve_lang_code(self, voice_spec: str, language: str | None) -> str:
        if language:
            key = language.strip().lower()
            if key in _KOKORO_LANG_CODES:
                return _KOKORO_LANG_CODES[key]
            short = key.split("-")[0]
            if short in _KOKORO_LANG_CODES:
                return _KOKORO_LANG_CODES[short]
        # Infer from voice prefix
        first_vid = voice_spec.split("+")[0].split("*")[-1].strip()
        if first_vid:
            mapped = _LANG_MAP.get(first_vid[0], "en-US").lower()
            return _KOKORO_LANG_CODES.get(mapped, "en-us")
        return "en-us"

    def synthesize(self, request: SynthesisRequest) -> SynthesisResult:
        ok, status = self.is_available()
        if not ok:
            raise RuntimeError(f"Kokoro engine unavailable: {status}")

        kokoro = self._get_kokoro()
        voice_arg, resolved_voice, warnings = self._resolve_voice_or_blend(kokoro, request.voice)
        lang_code = self._resolve_lang_code(resolved_voice, request.language)

        # Keep Kokoro's internal speed within its sweet spot (0.7 - 1.35) so phrasing stays natural;
        # our DSP Rubberband R3 layer handles any extreme speed delta cleanly.
        native_speed = float(np.clip(request.speed, 0.72, 1.35))
        sentence_pause = float(request.engine_params.get("sentence_pause", 0.22))
        clause_pause = float(request.engine_params.get("clause_pause", 0.10))

        with self._lock:
            audio, sr = kokoro.create(
                request.text,
                voice=voice_arg,
                speed=native_speed,
                lang=lang_code,
                trim=True,
                sentence_pause=sentence_pause,
                clause_pause=clause_pause,
            )

        audio_arr = np.asarray(audio, dtype=np.float32)
        if audio_arr.ndim == 2:
            audio_arr = np.mean(audio_arr, axis=1, dtype=np.float32)

        return SynthesisResult(
            audio=np.ascontiguousarray(audio_arr, dtype=np.float32),
            sample_rate=int(sr),
            engine=self.id,
            voice=resolved_voice,
            applied_speed=native_speed,
            applied_pitch_semitones=0.0,
            native_expression_applied=False,
            warnings=warnings,
        )
