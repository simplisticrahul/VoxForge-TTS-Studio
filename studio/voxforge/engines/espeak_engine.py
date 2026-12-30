"""Offline eSpeak-NG and Piper local neural TTS adapters."""

from __future__ import annotations

import os
import shutil
import subprocess
import tempfile
from pathlib import Path

import numpy as np
import soundfile as sf

from .base import SynthesisRequest, SynthesisResult, TTSEngine, VoiceInfo


class EspeakEngine(TTSEngine):
    id = "espeak"
    name = "eSpeak-NG (Offline Fallback)"
    description = "Zero-dependency local formant synthesizer supporting 100+ languages — always works offline."
    mode = "local"
    supports_native_expression = False
    default_voice = "en-us"

    def is_available(self) -> tuple[bool, str]:
        if shutil.which("espeak-ng"):
            return True, "Ready (espeak-ng binary detected)."
        return False, "Binary 'espeak-ng' not installed."

    def list_voices(self, language: str | None = None) -> list[VoiceInfo]:
        voices = [
            VoiceInfo("en-us", "US English (Standard)", "en-US", "male", self.id, "Classic crisp formant voice."),
            VoiceInfo("en-us+f3", "US English (Female 3)", "en-US", "female", self.id, "Brighter female formant variant."),
            VoiceInfo("en-us+m3", "US English (Deep Male)", "en-US", "male", self.id, "Deeper male formant variant."),
            VoiceInfo("en-gb", "UK English", "en-GB", "male", self.id, "British formant voice."),
            VoiceInfo("en-gb+f2", "UK English (Female)", "en-GB", "female", self.id, "British female formant variant."),
            VoiceInfo("hi", "Hindi (hi-IN)", "hi-IN", "neutral", self.id, "Hindi offline formant voice."),
            VoiceInfo("es", "Spanish", "es-ES", "neutral", self.id, "Spanish offline formant voice."),
            VoiceInfo("fr-fr", "French", "fr-FR", "neutral", self.id, "French offline formant voice."),
            VoiceInfo("de", "German", "de-DE", "neutral", self.id, "German offline formant voice."),
        ]
        if language:
            lang_low = language.lower().split("-")[0]
            voices = [v for v in voices if v.language.lower().startswith(lang_low)]
        return voices

    def synthesize(self, request: SynthesisRequest) -> SynthesisResult:
        ok, status = self.is_available()
        if not ok:
            raise RuntimeError(f"eSpeak-NG unavailable: {status}")

        voice = (request.voice or self.default_voice).strip()
        if voice.lower() == "auto":
            voice = self.default_voice

        # Baseline speed 160 WPM; let DSP apply exact extreme deltas cleanly
        native_speed = float(np.clip(request.speed, 0.65, 1.5))
        wpm = int(round(160 * native_speed))

        with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
            out_path = tmp.name
        try:
            proc = subprocess.run(
                [
                    "espeak-ng",
                    "-v", voice,
                    "-s", str(wpm),
                    "-p", "50",
                    "-w", out_path,
                    request.text,
                ],
                capture_output=True,
                text=True,
                timeout=30,
            )
            if proc.returncode != 0:
                raise RuntimeError(f"espeak-ng failed: {proc.stderr.strip()}")
            audio, sr = sf.read(out_path, dtype="float32", always_2d=False)
            if audio.ndim == 2:
                audio = np.mean(audio, axis=1, dtype=np.float32)
            return SynthesisResult(
                audio=np.ascontiguousarray(audio, dtype=np.float32),
                sample_rate=int(sr),
                engine=self.id,
                voice=voice,
                applied_speed=native_speed,
                applied_pitch_semitones=0.0,
            )
        finally:
            if os.path.exists(out_path):
                try:
                    os.unlink(out_path)
                except OSError:
                    pass


class PiperEngine(TTSEngine):
    id = "piper"
    name = "Piper ONNX (Local)"
    description = "Fast local neural TTS using Piper voice models placed in models/piper/ (or PIPER_MODELS_DIR)."
    mode = "local"
    supports_native_expression = False
    default_voice = "auto"

    def __init__(self) -> None:
        env_dir = os.environ.get("PIPER_MODELS_DIR")
        self.models_dir = Path(env_dir) if env_dir else Path(__file__).resolve().parents[2] / "models" / "piper"

    def _find_models(self) -> list[Path]:
        if not self.models_dir.exists():
            return []
        return sorted(self.models_dir.glob("*.onnx"))

    def is_available(self) -> tuple[bool, str]:
        has_bin = shutil.which("piper") is not None
        if not has_bin:
            try:
                import piper  # noqa: F401
                has_bin = True
            except ImportError:
                pass
        if not has_bin:
            return False, "Install 'piper-tts' (pip install piper-tts) and add .onnx voice models to models/piper/."
        models = self._find_models()
        if not models:
            return False, f"Piper installed, but no .onnx models found in {self.models_dir}."
        return True, f"Ready ({len(models)} local Piper voice model(s))."

    def list_voices(self, language: str | None = None) -> list[VoiceInfo]:
        out: list[VoiceInfo] = []
        for path in self._find_models():
            vid = path.stem
            out.append(
                VoiceInfo(
                    id=vid,
                    name=vid.replace("_", " ").replace("-", " ").title(),
                    language="en-US",
                    engine=self.id,
                    description=f"Local Piper ONNX model: {path.name}",
                    tags=["local", "neural"],
                )
            )
        return out

    def synthesize(self, request: SynthesisRequest) -> SynthesisResult:
        ok, status = self.is_available()
        if not ok:
            raise RuntimeError(f"Piper unavailable: {status}")
        models = self._find_models()
        chosen = next((m for m in models if m.stem == request.voice), models[0])
        native_speed = float(np.clip(request.speed, 0.55, 1.8))
        length_scale = 1.0 / native_speed

        with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
            out_path = tmp.name
        try:
            proc = subprocess.run(
                [
                    "piper",
                    "--model", str(chosen),
                    "--length_scale", f"{length_scale:.3f}",
                    "--output_file", out_path,
                ],
                input=request.text,
                capture_output=True,
                text=True,
                timeout=60,
            )
            if proc.returncode != 0:
                raise RuntimeError(f"piper failed: {proc.stderr.strip()}")
            audio, sr = sf.read(out_path, dtype="float32", always_2d=False)
            if audio.ndim == 2:
                audio = np.mean(audio, axis=1, dtype=np.float32)
            return SynthesisResult(
                audio=np.ascontiguousarray(audio, dtype=np.float32),
                sample_rate=int(sr),
                engine=self.id,
                voice=chosen.stem,
                applied_speed=native_speed,
            )
        finally:
            if os.path.exists(out_path):
                try:
                    os.unlink(out_path)
                except OSError:
                    pass
