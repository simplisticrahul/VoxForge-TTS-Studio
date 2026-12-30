"""Microsoft Edge Neural TTS engine adapter (309 neural voices across 70+ languages)."""

from __future__ import annotations

import asyncio
import concurrent.futures
import threading
from typing import Any

from .base import SynthesisRequest, SynthesisResult, TTSEngine, VoiceInfo, decode_audio_bytes

_CURATED_EDGE_VOICES = [
    VoiceInfo("en-US-AriaNeural", "Aria (en-US)", "en-US", "female", "edge", "Expressive flagship US neural voice.", ["featured", "neural"]),
    VoiceInfo("en-US-AndrewMultilingualNeural", "Andrew Multilingual (en-US)", "en-US", "male", "edge", "Warm, natural US male storyteller.", ["featured", "multilingual"]),
    VoiceInfo("en-US-AvaMultilingualNeural", "Ava Multilingual (en-US)", "en-US", "female", "edge", "Ultra-natural expressive US female voice.", ["featured", "multilingual"]),
    VoiceInfo("en-US-BrianMultilingualNeural", "Brian Multilingual (en-US)", "en-US", "male", "edge", "Rich, approachable US male host voice.", ["featured", "multilingual"]),
    VoiceInfo("en-US-ChristopherNeural", "Christopher (en-US)", "en-US", "male", "edge", "Authoritative US male documentary voice.", ["neural", "narration"]),
    VoiceInfo("en-US-GuyNeural", "Guy (en-US)", "en-US", "male", "edge", "Dynamic US male broadcast voice.", ["neural"]),
    VoiceInfo("en-GB-SoniaNeural", "Sonia (en-GB)", "en-GB", "female", "edge", "Crisp British female neural voice.", ["neural"]),
    VoiceInfo("en-GB-RyanNeural", "Ryan (en-GB)", "en-GB", "male", "edge", "Warm British male narrator voice.", ["neural"]),
    VoiceInfo("en-IN-NeerjaExpressiveNeural", "Neerja Expressive (en-IN)", "en-IN", "female", "edge", "Expressive Indian English female voice.", ["featured", "indian"]),
    VoiceInfo("en-IN-PrabhatNeural", "Prabhat (en-IN)", "en-IN", "male", "edge", "Clear Indian English male voice.", ["indian", "neural"]),
    VoiceInfo("hi-IN-SwaraNeural", "Swara (hi-IN)", "hi-IN", "female", "edge", "Natural Hindi female neural voice.", ["hindi", "neural"]),
    VoiceInfo("hi-IN-MadhurNeural", "Madhur (hi-IN)", "hi-IN", "male", "edge", "Warm Hindi male neural voice.", ["hindi", "neural"]),
    VoiceInfo("es-ES-ElviraNeural", "Elvira (es-ES)", "es-ES", "female", "edge", "Natural Spanish female voice.", ["neural"]),
    VoiceInfo("fr-FR-DeniseNeural", "Denise (fr-FR)", "fr-FR", "female", "edge", "Natural French female voice.", ["neural"]),
    VoiceInfo("ja-JP-NanamiNeural", "Nanami (ja-JP)", "ja-JP", "female", "edge", "Natural Japanese female voice.", ["neural"]),
    VoiceInfo("de-DE-KatjaNeural", "Katja (de-DE)", "de-DE", "female", "edge", "Natural German female voice.", ["neural"]),
]


def _run_async(coro: Any) -> Any:
    """Safely execute an async coroutine whether or not an event loop is running."""
    try:
        asyncio.get_running_loop()
    except RuntimeError:
        return asyncio.run(coro)
    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
        return pool.submit(asyncio.run, coro).result(timeout=60)


class EdgeTTSEngine(TTSEngine):
    id = "edge"
    name = "Edge Neural TTS (309 Voices)"
    description = "Free high-quality Microsoft neural voices spanning 70+ languages (including en-US, en-GB, en-IN, hi-IN, ja-JP, fr-FR, es-ES)."
    mode = "cloud"
    supports_native_expression = False
    default_voice = "en-US-AvaMultilingualNeural"

    def __init__(self) -> None:
        self._voices_cache: list[VoiceInfo] | None = None
        self._lock = threading.Lock()

    def is_available(self) -> tuple[bool, str]:
        try:
            import edge_tts  # noqa: F401
        except ImportError:
            return False, "Package 'edge-tts' is not installed."
        return True, "Ready (requires internet access for synthesis)."

    def list_voices(self, language: str | None = None) -> list[VoiceInfo]:
        ok, _ = self.is_available()
        if not ok:
            return []
        if self._voices_cache is None:
            with self._lock:
                if self._voices_cache is None:
                    try:
                        import edge_tts
                        raw = _run_async(edge_tts.list_voices())
                        parsed: list[VoiceInfo] = []
                        for v in raw:
                            short = v.get("ShortName", "")
                            locale = v.get("Locale", "en-US")
                            gender = str(v.get("Gender", "neutral")).lower()
                            friendly = short.split("-")[-1].replace("Neural", "")
                            parsed.append(
                                VoiceInfo(
                                    id=short,
                                    name=f"{friendly} ({locale})",
                                    language=locale,
                                    gender=gender,
                                    engine=self.id,
                                    description=f"Microsoft Neural {locale} {gender} voice.",
                                    tags=["neural", locale],
                                )
                            )
                        self._voices_cache = parsed
                    except Exception:
                        self._voices_cache = list(_CURATED_EDGE_VOICES)

        voices = self._voices_cache or _CURATED_EDGE_VOICES
        if language:
            lang_low = language.lower().split("-")[0]
            voices = [v for v in voices if v.language.lower().startswith(lang_low)]
        return voices

    def synthesize(self, request: SynthesisRequest) -> SynthesisResult:
        ok, status = self.is_available()
        if not ok:
            raise RuntimeError(f"Edge TTS unavailable: {status}")

        import edge_tts

        voice = (request.voice or self.default_voice).strip()
        if voice.lower() == "auto":
            voice = self.default_voice

        # Apply modest native rate via Edge's prosody when within [-35%, +45%]
        # and let Rubberband R3 handle pitch shift + contours + extreme speeds
        # without introducing Microsoft SSML pitch artifacts.
        speed_pct = int(round((max(0.65, min(1.45, request.speed)) - 1.0) * 100))
        rate_str = f"{speed_pct:+d}%"
        applied_speed = 1.0 + speed_pct / 100.0

        async def _synth() -> bytes:
            communicate = edge_tts.Communicate(
                text=request.text,
                voice=voice,
                rate=rate_str,
                volume="+0%",
                pitch="+0Hz",
            )
            chunks = bytearray()
            async for chunk in communicate.stream():
                if chunk.get("type") == "audio":
                    chunks.extend(chunk["data"])
            return bytes(chunks)

        mp3_bytes = _run_async(_synth())
        audio, sr = decode_audio_bytes(mp3_bytes, suffix=".mp3")
        return SynthesisResult(
            audio=audio,
            sample_rate=sr,
            engine=self.id,
            voice=voice,
            applied_speed=applied_speed,
            applied_pitch_semitones=0.0,
            native_expression_applied=False,
        )
