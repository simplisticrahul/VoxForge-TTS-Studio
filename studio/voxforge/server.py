"""FastAPI backend server for VoxForge TTS Studio."""

from __future__ import annotations

import json
import os
from pathlib import Path
from typing import Any

from fastapi import FastAPI, HTTPException, Query
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse, PlainTextResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field

from .engines import get_registry
from .expressions import (
    VALID_EQ_PROFILES,
    VALID_PITCH_CONTOURS,
    VALID_REVERB_PRESETS,
    VALID_SPEED_CONTOURS,
    list_expressions,
)
from .llm_prompt import build_llm_prompt
from .renderer import render_script, render_single_segment_preview
from .schema import export_json_schema, repair_and_parse_script

PROJECT_ROOT = Path(__file__).resolve().parents[1]
STATIC_DIR = PROJECT_ROOT / "static"
EXAMPLES_DIR = PROJECT_ROOT / "examples"
OUTPUTS_DIR = PROJECT_ROOT / "outputs"
OUTPUTS_DIR.mkdir(parents=True, exist_ok=True)

app = FastAPI(
    title="VoxForge TTS Studio",
    description="Universal JSON-driven expressive TTS audio generator supporting any TTS engine, pitch/formant shifting, contours, speed curves, effects, and broadcast mastering.",
    version="1.0.0",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)


class ValidateRequest(BaseModel):
    raw_json: str | dict[str, Any]


class RenderRequest(BaseModel):
    raw_json: str | dict[str, Any]


class PreviewRequest(BaseModel):
    raw_json: str | dict[str, Any]
    segment_index: int = Field(ge=0)


class LLMPromptRequest(BaseModel):
    topic: str = ""
    style: str = "cinematic audiobook"
    speakers: int = Field(default=2, ge=1, le=8)
    target_engine: str = "kokoro"
    duration_hint: str = "60 seconds"
    language: str = "en-US"
    include_ambience: bool = True


class CustomHTTPConfig(BaseModel):
    url: str
    method: str = "POST"
    headers: dict[str, str] = Field(default_factory=dict)
    body_template: dict[str, Any] | None = None
    json_audio_key: str = "audio"
    voices: list[str] = Field(default_factory=lambda: ["default"])


class EngineEnvKeyRequest(BaseModel):
    env_var: str
    value: str


_ALLOWED_ENV_VARS = {
    "OPENAI_API_KEY",
    "OPENAI_BASE_URL",
    "OPENAI_TTS_MODEL",
    "ELEVENLABS_API_KEY",
    "AZURE_SPEECH_KEY",
    "AZURE_SPEECH_REGION",
    "GOOGLE_TTS_API_KEY",
    "CHATTERBOX_URL",
    "LOCAL_TTS_URL",
    "CUSTOM_TTS_URL",
}

_MEDIA_TYPES = {
    "wav": "audio/wav",
    "mp3": "audio/mpeg",
    "flac": "audio/flac",
    "ogg": "audio/ogg",
}


def _find_job_file(job_id: str, extensions: tuple[str, ...]) -> Path | None:
    if not job_id.replace("_", "").isalnum():
        return None
    job_dir = OUTPUTS_DIR / job_id
    if not job_dir.exists():
        return None
    for ext in extensions:
        matches = sorted(job_dir.glob(f"*.{ext}"))
        if matches:
            return matches[0]
    return None


@app.get("/api/health")
def health() -> dict[str, Any]:
    reg = get_registry()
    available = [e["id"] for e in reg.list_engines() if e["available"]]
    return {"status": "ok", "available_engines": available}


@app.get("/api/meta")
def meta() -> dict[str, Any]:
    reg = get_registry()
    return {
        "engines": reg.list_engines(),
        "expressions": list_expressions(),
        "pitch_contours": list(VALID_PITCH_CONTOURS),
        "speed_contours": list(VALID_SPEED_CONTOURS),
        "reverb_presets": list(VALID_REVERB_PRESETS),
        "eq_profiles": list(VALID_EQ_PROFILES),
        "ambience_presets": [
            "none",
            "warm_room",
            "rain",
            "vinyl",
            "cinematic_drone",
            "wind",
            "cafe_hum",
        ],
        "vocal_cues": ["none", "soft_breath", "inhale", "exhale", "sigh", "gasp"],
    }


@app.get("/api/engines")
def list_engines() -> dict[str, Any]:
    return {"engines": get_registry().list_engines()}


@app.get("/api/voices")
def list_voices(
    engine: str | None = Query(default=None),
    language: str | None = Query(default=None),
) -> dict[str, Any]:
    voices = get_registry().list_voices(engine_id=engine, language=language)
    return {"voices": [v.to_dict() for v in voices]}


@app.post("/api/engines/custom-http")
def configure_custom_http(cfg: CustomHTTPConfig) -> dict[str, Any]:
    info = get_registry().configure_custom_http(cfg.model_dump())
    return {"engine": info}


@app.post("/api/engines/configure-key")
def configure_engine_env(req: EngineEnvKeyRequest) -> dict[str, Any]:
    key = req.env_var.strip().upper()
    if key not in _ALLOWED_ENV_VARS:
        raise HTTPException(status_code=400, detail=f"Unsupported environment key: {key}")
    val = req.value.strip()
    if val:
        os.environ[key] = val
    else:
        os.environ.pop(key, None)
    return {"ok": True, "engines": get_registry().list_engines()}


@app.get("/api/schema")
def get_schema() -> dict[str, Any]:
    return export_json_schema()


@app.get("/api/templates")
def list_templates() -> dict[str, Any]:
    templates: list[dict[str, Any]] = []
    if EXAMPLES_DIR.exists():
        for path in sorted(EXAMPLES_DIR.glob("*.json")):
            try:
                data = json.loads(path.read_text(encoding="utf-8"))
                templates.append(
                    {
                        "id": path.stem,
                        "title": data.get("title", path.stem),
                        "description": data.get("description", ""),
                        "segments_count": len(data.get("segments", [])),
                        "script": data,
                    }
                )
            except Exception:
                continue
    return {"templates": templates}


@app.post("/api/validate")
def validate_script(req: ValidateRequest) -> dict[str, Any]:
    try:
        script, warnings = repair_and_parse_script(req.raw_json)
        return {
            "valid": True,
            "warnings": warnings,
            "script": script.model_dump(),
        }
    except Exception as exc:
        return JSONResponse(
            status_code=400,
            content={"valid": False, "error": str(exc)},
        )


@app.post("/api/llm-prompt")
def generate_prompt(req: LLMPromptRequest) -> dict[str, Any]:
    return build_llm_prompt(
        topic=req.topic,
        style=req.style,
        speakers=req.speakers,
        target_engine=req.target_engine,
        duration_hint=req.duration_hint,
        language=req.language,
        include_ambience=req.include_ambience,
        registry=get_registry(),
    )


@app.post("/api/render")
def render(req: RenderRequest) -> dict[str, Any]:
    try:
        result = render_script(req.raw_json, output_dir=OUTPUTS_DIR, registry=get_registry())
        return result.to_api_dict()
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(status_code=500, detail=f"Render failed: {exc}") from exc


@app.post("/api/preview")
def preview_segment(req: PreviewRequest) -> dict[str, Any]:
    try:
        result = render_single_segment_preview(
            req.raw_json,
            segment_index=req.segment_index,
            output_dir=OUTPUTS_DIR,
            registry=get_registry(),
        )
        return result.to_api_dict()
    except (ValueError, IndexError) as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(status_code=500, detail=f"Preview failed: {exc}") from exc


@app.get("/api/jobs/{job_id}/audio")
def download_audio(job_id: str) -> FileResponse:
    path = _find_job_file(job_id, ("wav", "mp3", "flac", "ogg"))
    if not path:
        raise HTTPException(status_code=404, detail="Rendered audio not found.")
    ext = path.suffix.lstrip(".").lower()
    return FileResponse(path, media_type=_MEDIA_TYPES.get(ext, "audio/wav"), filename=path.name)


@app.get("/api/jobs/{job_id}/srt")
def download_srt(job_id: str) -> PlainTextResponse:
    path = _find_job_file(job_id, ("srt",))
    if not path:
        raise HTTPException(status_code=404, detail="SRT subtitle not found.")
    return PlainTextResponse(path.read_text(encoding="utf-8"), media_type="text/plain; charset=utf-8")


@app.get("/api/jobs/{job_id}/vtt")
def download_vtt(job_id: str) -> PlainTextResponse:
    path = _find_job_file(job_id, ("vtt",))
    if not path:
        raise HTTPException(status_code=404, detail="VTT subtitle not found.")
    return PlainTextResponse(path.read_text(encoding="utf-8"), media_type="text/vtt; charset=utf-8")


@app.get("/api/jobs/{job_id}/manifest")
def download_manifest(job_id: str) -> JSONResponse:
    path = OUTPUTS_DIR / job_id / "manifest.json"
    if not path.exists():
        raise HTTPException(status_code=404, detail="Manifest not found.")
    return JSONResponse(json.loads(path.read_text(encoding="utf-8")))


@app.get("/api/history")
def render_history() -> dict[str, Any]:
    items: list[dict[str, Any]] = []
    if OUTPUTS_DIR.exists():
        manifests = sorted(
            OUTPUTS_DIR.glob("*/manifest.json"),
            key=lambda p: p.stat().st_mtime,
            reverse=True,
        )
        for m in manifests[:15]:
            if m.parent.name.startswith("prev_"):
                continue
            try:
                data = json.loads(m.read_text(encoding="utf-8"))
                items.append(
                    {
                        "job_id": data.get("job_id", m.parent.name),
                        "title": data.get("title", "Untitled"),
                        "format": data.get("format", "wav"),
                        "duration_s": data.get("stats", {}).get("duration_s", 0),
                        "segments_count": len(data.get("segments", [])),
                        "audio_url": f"/api/jobs/{data.get('job_id', m.parent.name)}/audio",
                        "srt_url": f"/api/jobs/{data.get('job_id', m.parent.name)}/srt",
                    }
                )
            except Exception:
                continue
    return {"history": items}


if STATIC_DIR.exists():
    app.mount("/static", StaticFiles(directory=str(STATIC_DIR)), name="static")


@app.get("/")
def index() -> FileResponse:
    index_path = STATIC_DIR / "index.html"
    if not index_path.exists():
        raise HTTPException(status_code=404, detail="Studio UI not built yet.")
    return FileResponse(index_path)
