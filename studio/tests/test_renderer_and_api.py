"""Integration tests for VoxForge renderer (Kokoro/eSpeak) and FastAPI endpoints."""

from __future__ import annotations

from pathlib import Path

from fastapi.testclient import TestClient

from voxforge.renderer import render_script
from voxforge.server import app


def test_render_end_to_end_offline_kokoro_blend_and_dsp(tmp_path: Path) -> None:
    script = {
        "title": "Integration Check",
        "language": "en-US",
        "defaults": {"engine": "kokoro", "voice": "af_heart", "pause_after_ms": 220},
        "cast": {
            "lead": {
                "engine": "kokoro",
                "voice": "0.6*af_heart+0.4*am_adam",
                "base_pitch_shift": -0.3,
                "default_pan": -0.2,
            }
        },
        "ambience": {"preset": "warm_room", "volume_db": -28.0, "ducking_db": -6.0},
        "mastering": {
            "sample_rate": 44100,
            "channels": 2,
            "format": "wav",
            "normalize_loudness": True,
            "generate_subtitles": True,
        },
        "segments": [
            {
                "id": "t1",
                "speaker": "lead",
                "text": "Testing expressive narration! [pause:180] Can you hear the nuance?",
                "expression": "excited",
                "intensity": 0.9,
                "pitch_contour": "auto",
                "vocal_cue": "soft_breath",
            },
            {
                "id": "t2",
                "speaker": "lead",
                "text": "Now whispering a quiet secret.",
                "expression": "whisper",
                "intensity": 0.95,
                "speed": 0.92,
                "effects": {"whisper": True, "pan": 0.25},
            },
        ],
    }

    res = render_script(script, output_dir=tmp_path)
    assert Path(res.output_path).exists()
    assert Path(res.output_path).stat().st_size > 100_000
    assert res.srt_path and Path(res.srt_path).exists()
    assert res.vtt_path and Path(res.vtt_path).exists()
    assert res.stats["duration_s"] > 2.5
    assert len(res.segments) == 2
    assert res.segments[0].engine == "kokoro"
    assert res.segments[0].pitch_contour == "question"
    assert "WEBVTT" in res.vtt_content


def test_render_mp3_and_espeak_fallback(tmp_path: Path) -> None:
    script = {
        "title": "Fallback MP3 Test",
        "mastering": {"format": "mp3", "channels": 1, "sample_rate": 24000},
        "segments": [
            {
                "text": "Offline formant synthesis with dramatic pitch.",
                "engine": "espeak",
                "voice": "en-us",
                "expression": "dramatic",
                "pitch_shift_semitones": -1.5,
                "speed": 0.92,
            }
        ],
    }
    res = render_script(script, output_dir=tmp_path)
    assert Path(res.output_path).exists()
    assert res.format == "mp3"
    assert res.segments[0].engine == "espeak"


def test_api_endpoints_and_custom_http_registration() -> None:
    client = TestClient(app)
    assert client.get("/api/health").status_code == 200
    meta = client.get("/api/meta").json()
    assert any(e["id"] == "kokoro" and e["available"] for e in meta["engines"])
    assert len(meta["expressions"]) >= 16

    templates = client.get("/api/templates").json()["templates"]
    assert len(templates) >= 3

    prompt_resp = client.post("/api/llm-prompt", json={"topic": "Space mystery", "target_engine": "kokoro"}).json()
    assert "Space mystery" in prompt_resp["prompt"]

    custom_resp = client.post(
        "/api/engines/custom-http",
        json={"url": "https://example.invalid/tts", "voices": ["v1"]},
    )
    assert custom_resp.status_code == 200
    assert custom_resp.json()["engine"]["available"] is True

    # Reset custom http URL so global registry remains clean
    client.post("/api/engines/custom-http", json={"url": ""})

    assert client.get("/").status_code == 200
