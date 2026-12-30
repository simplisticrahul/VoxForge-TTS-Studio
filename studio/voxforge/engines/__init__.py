"""Engine registry and auto-resolution for VoxForge."""

from __future__ import annotations

from typing import Any

from .base import TTSEngine, VoiceInfo
from .cloud_engines import (
    AzureTTSEngine,
    ChatterboxEngine,
    CustomHTTPEngine,
    ElevenLabsEngine,
    GoogleCloudTTSEngine,
    OpenAITTSEngine,
)
from .edge_engine import EdgeTTSEngine
from .espeak_engine import EspeakEngine, PiperEngine
from .kokoro_engine import KokoroEngine


class EngineRegistry:
    """Central registry holding all built-in and dynamically added TTS engines."""

    def __init__(self) -> None:
        self._engines: dict[str, TTSEngine] = {}
        self.register(KokoroEngine())
        self.register(EdgeTTSEngine())
        self.register(EspeakEngine())
        self.register(PiperEngine())
        self.register(OpenAITTSEngine())
        self.register(ElevenLabsEngine())
        self.register(AzureTTSEngine())
        self.register(GoogleCloudTTSEngine())
        self.register(ChatterboxEngine())
        self.register(CustomHTTPEngine())

    def register(self, engine: TTSEngine) -> None:
        self._engines[engine.id] = engine

    def get(self, engine_id: str) -> TTSEngine | None:
        return self._engines.get(engine_id.strip().lower())

    def configure_custom_http(self, config: dict[str, Any]) -> dict[str, Any]:
        engine = self._engines["custom_http"]
        assert isinstance(engine, CustomHTTPEngine)
        engine.configure(config)
        return engine.info()

    def list_engines(self) -> list[dict[str, Any]]:
        return [engine.info() for engine in self._engines.values()]

    def list_voices(self, engine_id: str | None = None, language: str | None = None) -> list[VoiceInfo]:
        if engine_id and engine_id.lower() != "all":
            eng = self.get(engine_id)
            if not eng:
                return []
            return eng.list_voices(language=language)
        results: list[VoiceInfo] = []
        for eng in self._engines.values():
            ok, _ = eng.is_available()
            if ok:
                results.extend(eng.list_voices(language=language))
        return results

    def resolve(self, engine_id: str | None) -> tuple[TTSEngine, list[str]]:
        """Resolve requested engine ID (or 'auto') to an available TTSEngine."""
        warnings: list[str] = []
        req = (engine_id or "auto").strip().lower()

        if req != "auto":
            eng = self.get(req)
            if eng is not None:
                ok, reason = eng.is_available()
                if ok:
                    return eng, warnings
                warnings.append(f"Engine '{req}' unavailable ({reason}); falling back automatically.")
            else:
                warnings.append(f"Unknown engine '{req}'; falling back automatically.")

        # Priority order: Kokoro local neural -> Edge neural -> Piper -> eSpeak-NG offline
        for fallback_id in ("kokoro", "edge", "piper", "espeak"):
            cand = self._engines.get(fallback_id)
            if cand is not None:
                ok, _ = cand.is_available()
                if ok:
                    if req not in ("auto", fallback_id):
                        warnings.append(f"Using fallback engine '{fallback_id}'.")
                    return cand, warnings

        raise RuntimeError("No TTS engine is available. Install kokoro-onnx, edge-tts, or espeak-ng.")


_DEFAULT_REGISTRY: EngineRegistry | None = None


def get_registry() -> EngineRegistry:
    global _DEFAULT_REGISTRY
    if _DEFAULT_REGISTRY is None:
        _DEFAULT_REGISTRY = EngineRegistry()
    return _DEFAULT_REGISTRY
