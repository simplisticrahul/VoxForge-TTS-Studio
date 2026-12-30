"""Abstract base classes and shared audio helpers for all VoxForge TTS engines."""

from __future__ import annotations

import io
import os
import subprocess
import tempfile
from abc import ABC, abstractmethod
from dataclasses import dataclass, field
from typing import Any

import numpy as np
import soundfile as sf

from ..expressions import ExpressionPreset


@dataclass
class VoiceInfo:
    id: str
    name: str
    language: str
    gender: str = "neutral"
    engine: str = ""
    description: str = ""
    tags: list[str] = field(default_factory=list)

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "name": self.name,
            "language": self.language,
            "gender": self.gender,
            "engine": self.engine,
            "description": self.description,
            "tags": self.tags,
        }


@dataclass
class SynthesisRequest:
    text: str
    voice: str
    language: str = "en-US"
    speed: float = 1.0
    pitch_shift_semitones: float = 0.0
    expression: ExpressionPreset | None = None
    intensity: float = 0.8
    direction: str | None = None
    sample_rate: int = 24000
    engine_params: dict[str, Any] = field(default_factory=dict)


@dataclass
class SynthesisResult:
    audio: np.ndarray          # float32 mono array in [-1, 1]
    sample_rate: int
    engine: str
    voice: str
    applied_speed: float = 1.0             # How much speed the engine already applied
    applied_pitch_semitones: float = 0.0   # How much pitch shift the engine already applied
    native_expression_applied: bool = False
    warnings: list[str] = field(default_factory=list)


def decode_audio_bytes(data: bytes, suffix: str = ".mp3") -> tuple[np.ndarray, int]:
    """Decode arbitrary compressed audio bytes (mp3/wav/ogg/flac/webm) into float32 mono."""
    if not data:
        raise ValueError("TTS engine returned empty audio bytes.")
    # Fast path for WAV/FLAC/OGG supported directly by libsndfile
    try:
        audio, sr = sf.read(io.BytesIO(data), dtype="float32", always_2d=False)
        if audio.ndim == 2:
            audio = np.mean(audio, axis=1, dtype=np.float32)
        return np.ascontiguousarray(audio, dtype=np.float32), int(sr)
    except Exception:
        pass

    # Fallback via ffmpeg for MP3 / AAC / Opus / WebM
    with tempfile.NamedTemporaryFile(suffix=suffix, delete=False) as tmp_in:
        tmp_in.write(data)
        in_path = tmp_in.name
    out_path = in_path + ".decoded.wav"
    try:
        proc = subprocess.run(
            [
                "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
                "-i", in_path,
                "-ac", "1",
                "-c:a", "pcm_f32le",
                out_path,
            ],
            capture_output=True,
            text=True,
            timeout=60,
        )
        if proc.returncode != 0:
            raise RuntimeError(f"ffmpeg failed to decode audio bytes: {proc.stderr.strip()}")
        audio, sr = sf.read(out_path, dtype="float32", always_2d=False)
        if audio.ndim == 2:
            audio = np.mean(audio, axis=1, dtype=np.float32)
        return np.ascontiguousarray(audio, dtype=np.float32), int(sr)
    finally:
        for p in (in_path, out_path):
            try:
                if os.path.exists(p):
                    os.unlink(p)
            except OSError:
                pass


class TTSEngine(ABC):
    """Unified adapter interface implemented by every TTS backend."""

    id: str = "base"
    name: str = "Base Engine"
    description: str = ""
    mode: str = "local"  # "local" | "cloud" | "hybrid" | "custom"
    supports_native_expression: bool = False
    supports_voice_blending: bool = False
    requires_api_key: str | None = None
    default_voice: str = "default"

    @abstractmethod
    def is_available(self) -> tuple[bool, str]:
        """Return (available, human-readable status message)."""

    @abstractmethod
    def list_voices(self, language: str | None = None) -> list[VoiceInfo]:
        """Return available voices for this engine."""

    @abstractmethod
    def synthesize(self, request: SynthesisRequest) -> SynthesisResult:
        """Synthesize text into a mono float32 waveform."""

    def info(self) -> dict[str, Any]:
        available, status = self.is_available()
        return {
            "id": self.id,
            "name": self.name,
            "description": self.description,
            "mode": self.mode,
            "available": available,
            "status": status,
            "supports_native_expression": self.supports_native_expression,
            "supports_voice_blending": self.supports_voice_blending,
            "requires_api_key": self.requires_api_key,
            "default_voice": self.default_voice,
        }
