"""Cloud & Custom HTTP TTS adapters: OpenAI, ElevenLabs, Azure SSML, Google Cloud, Chatterbox/XTTS, and Universal REST."""

from __future__ import annotations

import base64
import json
import os
import xml.sax.saxutils as xml_escape
from typing import Any

import httpx

from .base import SynthesisRequest, SynthesisResult, TTSEngine, VoiceInfo, decode_audio_bytes


class OpenAITTSEngine(TTSEngine):
    id = "openai"
    name = "OpenAI TTS / Compatible API"
    description = "Supports OpenAI gpt-4o-mini-tts (native acting instructions!), tts-1-hd, and any OpenAI-compatible server via OPENAI_BASE_URL (Kokoro-FastAPI, LocalAI, AllTalk, vLLM)."
    mode = "cloud"
    supports_native_expression = True
    requires_api_key = "OPENAI_API_KEY"
    default_voice = "coral"

    def _base_url(self) -> str:
        return os.environ.get("OPENAI_BASE_URL", "https://api.openai.com/v1").rstrip("/")

    def is_available(self) -> tuple[bool, str]:
        if os.environ.get("OPENAI_API_KEY"):
            return True, f"Configured ({self._base_url()})."
        if os.environ.get("OPENAI_BASE_URL"):
            return True, f"Custom OpenAI-compatible endpoint ({self._base_url()})."
        return False, "Set OPENAI_API_KEY (or OPENAI_BASE_URL for local compatible servers)."

    def list_voices(self, language: str | None = None) -> list[VoiceInfo]:
        voices = [
            "alloy", "ash", "ballad", "coral", "echo", "fable",
            "nova", "onyx", "sage", "shimmer", "verse",
        ]
        return [
            VoiceInfo(v, v.title(), "multilingual", "neutral", self.id, "OpenAI expressive neural voice.", ["native-expression"])
            for v in voices
        ]

    def synthesize(self, request: SynthesisRequest) -> SynthesisResult:
        ok, status = self.is_available()
        if not ok:
            raise RuntimeError(f"OpenAI TTS unavailable: {status}")

        api_key = os.environ.get("OPENAI_API_KEY", "not-required")
        model = str(request.engine_params.get("model") or os.environ.get("OPENAI_TTS_MODEL") or "gpt-4o-mini-tts")
        voice = request.voice if request.voice and request.voice != "auto" else self.default_voice
        native_speed = max(0.25, min(4.0, request.speed))

        payload: dict[str, Any] = {
            "model": model,
            "voice": voice,
            "input": request.text,
            "response_format": "wav",
            "speed": native_speed,
        }
        instruction = request.direction or (request.expression.openai_instruction if request.expression else "")
        if instruction and "mini-tts" in model:
            payload["instructions"] = instruction

        headers = {"Authorization": f"Bearer {api_key}", "Content-Type": "application/json"}
        with httpx.Client(timeout=60.0) as client:
            resp = client.post(f"{self._base_url()}/audio/speech", headers=headers, json=payload)
            if resp.status_code >= 400:
                raise RuntimeError(f"OpenAI TTS HTTP {resp.status_code}: {resp.text[:300]}")
            audio, sr = decode_audio_bytes(resp.content, suffix=".wav")
        return SynthesisResult(
            audio=audio,
            sample_rate=sr,
            engine=self.id,
            voice=voice,
            applied_speed=native_speed,
            native_expression_applied=bool(payload.get("instructions")),
        )


class ElevenLabsEngine(TTSEngine):
    id = "elevenlabs"
    name = "ElevenLabs Expressive API"
    description = "Premium emotional voice synthesis with native stability, similarity, and style controls mapped from VoxForge expressions."
    mode = "cloud"
    supports_native_expression = True
    requires_api_key = "ELEVENLABS_API_KEY"
    default_voice = "21m00Tcm4TlvDq8ikWAM"

    def is_available(self) -> tuple[bool, str]:
        if os.environ.get("ELEVENLABS_API_KEY"):
            return True, "Configured (ELEVENLABS_API_KEY set)."
        return False, "Set ELEVENLABS_API_KEY to enable ElevenLabs."

    def list_voices(self, language: str | None = None) -> list[VoiceInfo]:
        return [
            VoiceInfo("21m00Tcm4TlvDq8ikWAM", "Rachel", "en-US", "female", self.id, "Calm narration voice.", ["native-expression"]),
            VoiceInfo("EXAVITQu4vr4xnSDxMaL", "Sarah", "en-US", "female", self.id, "Soft, articulate female voice.", ["native-expression"]),
            VoiceInfo("JBFqnCBsd6RMkjVDRZzb", "George", "en-GB", "male", self.id, "Warm British storyteller.", ["native-expression"]),
            VoiceInfo("nPczCjzI2devNBz1zQrb", "Brian", "en-US", "male", self.id, "Deep cinematic narrator.", ["native-expression"]),
        ]

    def synthesize(self, request: SynthesisRequest) -> SynthesisResult:
        api_key = os.environ.get("ELEVENLABS_API_KEY")
        if not api_key:
            raise RuntimeError("ELEVENLABS_API_KEY is not set.")

        voice = request.voice if request.voice and request.voice != "auto" else self.default_voice
        model_id = str(request.engine_params.get("model_id", "eleven_multilingual_v2"))
        expr = request.expression
        stability = float(request.engine_params.get("stability", expr.elevenlabs_stability if expr else 0.5))
        style = float(request.engine_params.get("style", (expr.elevenlabs_style * min(request.intensity, 1.2)) if expr else 0.25))
        native_speed = max(0.7, min(1.2, request.speed))

        payload = {
            "text": request.text,
            "model_id": model_id,
            "voice_settings": {
                "stability": max(0.0, min(1.0, stability)),
                "similarity_boost": float(request.engine_params.get("similarity_boost", 0.78)),
                "style": max(0.0, min(1.0, style)),
                "use_speaker_boost": True,
                "speed": native_speed,
            },
        }
        headers = {"xi-api-key": api_key, "Content-Type": "application/json", "Accept": "audio/mpeg"}
        with httpx.Client(timeout=60.0) as client:
            resp = client.post(
                f"https://api.elevenlabs.io/v1/text-to-speech/{voice}",
                headers=headers,
                json=payload,
            )
            if resp.status_code >= 400:
                raise RuntimeError(f"ElevenLabs HTTP {resp.status_code}: {resp.text[:300]}")
            audio, sr = decode_audio_bytes(resp.content, suffix=".mp3")
        return SynthesisResult(
            audio=audio,
            sample_rate=sr,
            engine=self.id,
            voice=voice,
            applied_speed=native_speed,
            native_expression_applied=True,
        )


class AzureTTSEngine(TTSEngine):
    id = "azure"
    name = "Azure AI Speech (SSML Styles)"
    description = "Enterprise neural voices with native SSML <mstts:express-as> emotion styles and styledegree."
    mode = "cloud"
    supports_native_expression = True
    requires_api_key = "AZURE_SPEECH_KEY"
    default_voice = "en-US-AriaNeural"

    def is_available(self) -> tuple[bool, str]:
        if os.environ.get("AZURE_SPEECH_KEY") and os.environ.get("AZURE_SPEECH_REGION"):
            return True, f"Configured (region: {os.environ['AZURE_SPEECH_REGION']})."
        return False, "Set AZURE_SPEECH_KEY and AZURE_SPEECH_REGION."

    def list_voices(self, language: str | None = None) -> list[VoiceInfo]:
        return [
            VoiceInfo("en-US-AriaNeural", "Aria (SSML Expressive)", "en-US", "female", self.id, "Supports cheerful, sad, angry, whispering, excited, etc.", ["native-expression"]),
            VoiceInfo("en-US-DavisNeural", "Davis (SSML Expressive)", "en-US", "male", self.id, "Supports shouting, whispering, angry, excited, sad.", ["native-expression"]),
            VoiceInfo("en-US-JennyNeural", "Jenny (SSML Expressive)", "en-US", "female", self.id, "Versatile narration & assistant voice.", ["native-expression"]),
        ]

    def synthesize(self, request: SynthesisRequest) -> SynthesisResult:
        key = os.environ.get("AZURE_SPEECH_KEY")
        region = os.environ.get("AZURE_SPEECH_REGION")
        if not key or not region:
            raise RuntimeError("AZURE_SPEECH_KEY and AZURE_SPEECH_REGION must be set.")

        voice = request.voice if request.voice and request.voice != "auto" else self.default_voice
        lang = request.language or "en-US"
        style = request.expression.azure_style if request.expression else None
        style_degree = max(0.01, min(2.0, request.intensity * 1.15))
        escaped_text = xml_escape.escape(request.text)
        inner = escaped_text
        if style and style != "general":
            inner = f'<mstts:express-as style="{style}" styledegree="{style_degree:.2f}">{escaped_text}</mstts:express-as>'

        ssml = (
            f'<speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" '
            f'xmlns:mstts="https://www.w3.org/2001/mstts" xml:lang="{lang}">'
            f'<voice name="{voice}">{inner}</voice></speak>'
        )
        headers = {
            "Ocp-Apim-Subscription-Key": key,
            "Content-Type": "application/ssml+xml",
            "X-Microsoft-OutputFormat": "riff-24khz-16bit-mono-pcm",
        }
        url = f"https://{region}.tts.speech.microsoft.com/cognitiveservices/v1"
        with httpx.Client(timeout=60.0) as client:
            resp = client.post(url, headers=headers, content=ssml.encode("utf-8"))
            if resp.status_code >= 400:
                raise RuntimeError(f"Azure Speech HTTP {resp.status_code}: {resp.text[:300]}")
            audio, sr = decode_audio_bytes(resp.content, suffix=".wav")
        return SynthesisResult(
            audio=audio,
            sample_rate=sr,
            engine=self.id,
            voice=voice,
            native_expression_applied=bool(style and style != "general"),
        )


class GoogleCloudTTSEngine(TTSEngine):
    id = "google"
    name = "Google Cloud TTS (Chirp / Neural2)"
    description = "Google Cloud Text-to-Speech API via GOOGLE_TTS_API_KEY supporting Journey, Chirp, Neural2, and WaveNet voices."
    mode = "cloud"
    supports_native_expression = False
    requires_api_key = "GOOGLE_TTS_API_KEY"
    default_voice = "en-US-Neural2-F"

    def is_available(self) -> tuple[bool, str]:
        if os.environ.get("GOOGLE_TTS_API_KEY"):
            return True, "Configured (GOOGLE_TTS_API_KEY set)."
        return False, "Set GOOGLE_TTS_API_KEY to enable Google Cloud TTS."

    def list_voices(self, language: str | None = None) -> list[VoiceInfo]:
        return [
            VoiceInfo("en-US-Neural2-F", "Neural2-F (en-US)", "en-US", "female", self.id, "Clear US female Neural2 voice."),
            VoiceInfo("en-US-Neural2-D", "Neural2-D (en-US)", "en-US", "male", self.id, "Authoritative US male Neural2 voice."),
            VoiceInfo("en-US-Journey-F", "Journey-F (en-US)", "en-US", "female", self.id, "Expressive conversational voice."),
            VoiceInfo("hi-IN-Neural2-A", "Neural2-A (hi-IN)", "hi-IN", "female", self.id, "Hindi female Neural2 voice."),
        ]

    def synthesize(self, request: SynthesisRequest) -> SynthesisResult:
        api_key = os.environ.get("GOOGLE_TTS_API_KEY")
        if not api_key:
            raise RuntimeError("GOOGLE_TTS_API_KEY is not set.")

        voice = request.voice if request.voice and request.voice != "auto" else self.default_voice
        lang = "-".join(voice.split("-")[:2]) if "-" in voice else (request.language or "en-US")
        payload = {
            "input": {"text": request.text},
            "voice": {"languageCode": lang, "name": voice},
            "audioConfig": {"audioEncoding": "LINEAR16", "sampleRateHertz": 24000},
        }
        with httpx.Client(timeout=60.0) as client:
            resp = client.post(
                f"https://texttospeech.googleapis.com/v1/text:synthesize?key={api_key}",
                json=payload,
            )
            if resp.status_code >= 400:
                raise RuntimeError(f"Google TTS HTTP {resp.status_code}: {resp.text[:300]}")
            data = resp.json()
            raw = base64.b64decode(data["audioContent"])
            audio, sr = decode_audio_bytes(raw, suffix=".wav")
        return SynthesisResult(audio=audio, sample_rate=sr, engine=self.id, voice=voice)


class ChatterboxEngine(TTSEngine):
    id = "chatterbox"
    name = "Local Expressive Server (Chatterbox / XTTS / F5)"
    description = "Connects to any self-hosted expressive TTS server (Chatterbox, Coqui XTTS-v2, F5-TTS, Bark, Fish Speech) via LOCAL_TTS_URL."
    mode = "hybrid"
    supports_native_expression = True
    default_voice = "default"

    def _url(self) -> str | None:
        return os.environ.get("CHATTERBOX_URL") or os.environ.get("LOCAL_TTS_URL")

    def is_available(self) -> tuple[bool, str]:
        url = self._url()
        if url:
            return True, f"Configured ({url})."
        return False, "Set CHATTERBOX_URL or LOCAL_TTS_URL to connect Chatterbox/XTTS-v2/F5-TTS/Bark."

    def list_voices(self, language: str | None = None) -> list[VoiceInfo]:
        return [VoiceInfo("default", "Default Reference Voice", "multilingual", "neutral", self.id, "Uses target server's default or cloned reference voice.")]

    def synthesize(self, request: SynthesisRequest) -> SynthesisResult:
        url = self._url()
        if not url:
            raise RuntimeError("CHATTERBOX_URL / LOCAL_TTS_URL is not configured.")
        exaggeration = max(0.25, min(2.0, 0.5 + 0.5 * request.intensity))
        payload = {
            "text": request.text,
            "voice": request.voice,
            "language": request.language,
            "exaggeration": exaggeration,
            "expression": request.expression.name if request.expression else "neutral",
            "speed": request.speed,
            **request.engine_params,
        }
        with httpx.Client(timeout=120.0) as client:
            resp = client.post(url, json=payload)
            if resp.status_code >= 400:
                raise RuntimeError(f"Local TTS server HTTP {resp.status_code}: {resp.text[:300]}")
            audio, sr = decode_audio_bytes(resp.content, suffix=".wav")
        return SynthesisResult(
            audio=audio,
            sample_rate=sr,
            engine=self.id,
            voice=request.voice,
            native_expression_applied=True,
        )


class CustomHTTPEngine(TTSEngine):
    id = "custom_http"
    name = "Universal Custom HTTP TTS"
    description = "Integrate literally ANY REST TTS API via URL, headers, and JSON body template with {text}, {voice}, {speed}, {pitch_semitones}, {expression}, {direction}, {language}."
    mode = "custom"
    supports_native_expression = True
    default_voice = "default"

    def __init__(self) -> None:
        self.runtime_config: dict[str, Any] = {}

    def configure(self, config: dict[str, Any]) -> None:
        self.runtime_config = dict(config)

    def _get_url(self) -> str:
        return str(self.runtime_config.get("url") or os.environ.get("CUSTOM_TTS_URL") or "").strip()

    def is_available(self) -> tuple[bool, str]:
        url = self._get_url()
        if url:
            return True, f"Configured ({url})."
        return False, "Configure CUSTOM_TTS_URL or set it in the Engines panel to plug in any HTTP TTS API."

    def list_voices(self, language: str | None = None) -> list[VoiceInfo]:
        voices = self.runtime_config.get("voices") or ["default"]
        return [
            VoiceInfo(str(v), str(v), "multilingual", "neutral", self.id, "Custom HTTP endpoint voice.")
            for v in voices
        ]

    def _render_template(self, obj: Any, ctx: dict[str, Any]) -> Any:
        if isinstance(obj, str):
            # If the entire string is a single placeholder like "{speed}", keep native type
            if obj.startswith("{") and obj.endswith("}") and obj[1:-1] in ctx:
                return ctx[obj[1:-1]]
            return obj.format_map(ctx)
        if isinstance(obj, list):
            return [self._render_template(x, ctx) for x in obj]
        if isinstance(obj, dict):
            return {k: self._render_template(v, ctx) for k, v in obj.items()}
        return obj

    def synthesize(self, request: SynthesisRequest) -> SynthesisResult:
        url = self._get_url()
        if not url:
            raise RuntimeError("Custom HTTP TTS URL is not configured.")

        headers = dict(self.runtime_config.get("headers") or {})
        env_headers = os.environ.get("CUSTOM_TTS_HEADERS_JSON")
        if env_headers:
            headers.update(json.loads(env_headers))

        template = self.runtime_config.get("body_template")
        if not template and os.environ.get("CUSTOM_TTS_BODY_TEMPLATE"):
            template = json.loads(os.environ["CUSTOM_TTS_BODY_TEMPLATE"])
        if not template:
            template = {
                "text": "{text}",
                "voice": "{voice}",
                "speed": "{speed}",
                "pitch_semitones": "{pitch_semitones}",
                "expression": "{expression}",
                "direction": "{direction}",
                "language": "{language}",
            }

        ctx = {
            "text": request.text,
            "voice": request.voice,
            "speed": request.speed,
            "pitch_semitones": request.pitch_shift_semitones,
            "expression": request.expression.name if request.expression else "neutral",
            "direction": request.direction or "",
            "language": request.language,
            "intensity": request.intensity,
        }
        body = self._render_template(template, ctx)
        if isinstance(body, dict) and request.engine_params:
            body.update(request.engine_params)

        method = str(self.runtime_config.get("method", "POST")).upper()
        with httpx.Client(timeout=90.0) as client:
            resp = client.request(method, url, headers=headers, json=body)
            if resp.status_code >= 400:
                raise RuntimeError(f"Custom HTTP TTS returned {resp.status_code}: {resp.text[:300]}")
            audio_bytes = resp.content
            content_type = resp.headers.get("content-type", "")
            if "application/json" in content_type:
                j = resp.json()
                b64_key = self.runtime_config.get("json_audio_key", "audio")
                audio_bytes = base64.b64decode(j[b64_key])
            suffix = ".mp3" if "mpeg" in content_type else ".wav"
            audio, sr = decode_audio_bytes(audio_bytes, suffix=suffix)

        return SynthesisResult(
            audio=audio,
            sample_rate=sr,
            engine=self.id,
            voice=request.voice,
            native_expression_applied=True,
        )
