"""End-to-end VoxForge narration rendering orchestrator."""

from __future__ import annotations

import json
import os
import re
import time
import uuid
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Any, Callable

import numpy as np
import soundfile as sf

from .dsp import (
    apply_compressor,
    apply_emphasis_swells,
    apply_eq,
    apply_fades,
    apply_grit,
    apply_rubberband_prosody,
    apply_stereo_pan,
    apply_stereo_reverb,
    apply_telephone_or_radio,
    apply_tremolo,
    apply_whisper_and_breathiness,
    compute_waveform_peaks,
    db_to_lin,
    export_audio_file,
    generate_ambience,
    master_audio,
    mix_ambience_with_ducking,
    remove_dc_and_sub,
    resample_audio,
    resolve_segment_dsp_params,
    synthesize_vocal_cue,
    trim_silence,
)
from .engines import EngineRegistry, get_registry
from .engines.base import SynthesisRequest
from .expressions import resolve_expression
from .schema import CharacterVoice, NarrationScript, NarrationSegment, repair_and_parse_script


@dataclass
class SegmentRenderInfo:
    id: str
    speaker: str
    text: str
    engine: str
    voice: str
    expression: str
    intensity: float
    applied_pitch_st: float
    applied_formant_st: float
    applied_speed: float
    pitch_contour: str
    speed_contour: str
    start_s: float
    end_s: float
    duration_s: float
    reverb: str
    warnings: list[str] = field(default_factory=list)


@dataclass
class RenderOutput:
    job_id: str
    title: str
    output_path: str
    format: str
    srt_path: str | None
    vtt_path: str | None
    manifest_path: str | None
    srt_content: str
    vtt_content: str
    stats: dict[str, float]
    waveform: list[float]
    segments: list[SegmentRenderInfo]
    warnings: list[str]
    render_time_s: float

    def to_api_dict(self) -> dict[str, Any]:
        return {
            "job_id": self.job_id,
            "title": self.title,
            "format": self.format,
            "audio_url": f"/api/jobs/{self.job_id}/audio",
            "srt_url": f"/api/jobs/{self.job_id}/srt" if self.srt_path else None,
            "vtt_url": f"/api/jobs/{self.job_id}/vtt" if self.vtt_path else None,
            "manifest_url": f"/api/jobs/{self.job_id}/manifest" if self.manifest_path else None,
            "stats": self.stats,
            "waveform": self.waveform,
            "segments": [asdict(s) for s in self.segments],
            "warnings": self.warnings,
            "render_time_s": round(self.render_time_s, 3),
        }


def _format_ts_srt(seconds: float) -> str:
    ms_total = max(0, int(round(seconds * 1000)))
    h = ms_total // 3_600_000
    m = (ms_total % 3_600_000) // 60_000
    s = (ms_total % 60_000) // 1000
    ms = ms_total % 1000
    return f"{h:02d}:{m:02d}:{s:02d},{ms:03d}"


def _format_ts_vtt(seconds: float) -> str:
    return _format_ts_srt(seconds).replace(",", ".")


def build_subtitles(segments: list[SegmentRenderInfo]) -> tuple[str, str]:
    """Build exact SRT and WebVTT subtitles synchronized with rendered segment timestamps."""
    srt_lines: list[str] = []
    vtt_lines: list[str] = ["WEBVTT", ""]
    for idx, seg in enumerate(segments, start=1):
        clean_text = re.sub(r"\s+", " ", re.sub(r"\[pause:\d+\]", " ", seg.text)).strip()
        prefix = f"[{seg.speaker}] " if len({s.speaker for s in segments}) > 1 else ""
        srt_lines.append(str(idx))
        srt_lines.append(f"{_format_ts_srt(seg.start_s)} --> {_format_ts_srt(seg.end_s)}")
        srt_lines.append(f"{prefix}{clean_text}")
        srt_lines.append("")

        vtt_lines.append(str(idx))
        vtt_lines.append(f"{_format_ts_vtt(seg.start_s)} --> {_format_ts_vtt(seg.end_s)}")
        vtt_lines.append(f"{prefix}{clean_text}")
        vtt_lines.append("")

    return "\n".join(srt_lines).strip() + "\n", "\n".join(vtt_lines).strip() + "\n"


def _split_inline_pauses(text: str) -> list[tuple[str, int]]:
    """Split inline `[pause:350]` tags into (chunk_text, trailing_pause_ms) pairs."""
    parts = re.split(r"(\[pause:\d+\])", text, flags=re.IGNORECASE)
    chunks: list[tuple[str, int]] = []
    current_text = ""
    for part in parts:
        m = re.match(r"\[pause:(\d+)\]", part, flags=re.IGNORECASE)
        if m:
            pause_ms = max(0, min(10000, int(m.group(1))))
            if current_text.strip():
                chunks.append((current_text.strip(), pause_ms))
                current_text = ""
            elif chunks:
                prev_t, prev_p = chunks[-1]
                chunks[-1] = (prev_t, min(10000, prev_p + pause_ms))
        else:
            current_text += part
    if current_text.strip():
        chunks.append((current_text.strip(), 0))
    return chunks or [(text.strip(), 0)]


def _sanitize_text_for_tts(text: str) -> str:
    """Clean markdown emphasis markers while keeping natural punctuation."""
    t = re.sub(r"\*([^*]+)\*", r"\1", text)
    t = re.sub(r"_([^_]+)_", r"\1", t)
    return re.sub(r"\s+", " ", t).strip()


def _infer_emphasis_from_markdown(text: str, explicit: list[str]) -> list[str]:
    found = list(explicit)
    for m in re.finditer(r"\*([^*]+)\*", text):
        phrase = m.group(1).strip()
        if phrase and phrase not in found:
            found.append(phrase)
    return found


def _render_segment_waveform(
    script: NarrationScript,
    seg: NarrationSegment,
    registry: EngineRegistry,
    target_sr: int,
    seed_idx: int = 1,
) -> tuple[np.ndarray, SegmentRenderInfo]:
    warnings: list[str] = []
    cast_voice = script.cast.get(seg.speaker)
    if cast_voice is None:
        cast_voice = CharacterVoice(
            name=seg.speaker.title(),
            engine=script.defaults.engine,
            voice=script.defaults.voice,
            base_expression=script.defaults.expression,
            base_speed=script.defaults.speed,
            base_pitch_shift=script.defaults.pitch_shift_semitones,
            base_formant_shift=script.defaults.formant_shift_semitones,
        )

    req_engine_id = seg.engine or cast_voice.engine or script.defaults.engine
    engine, eng_warnings = registry.resolve(req_engine_id)
    warnings.extend(eng_warnings)

    req_voice = seg.voice or cast_voice.voice or script.defaults.voice
    if not req_voice or req_voice == "auto" or (engine.id != (req_engine_id or engine.id) and req_engine_id not in ("auto", None)):
        # If engine fell back to a different backend, pick that engine's safe default voice
        if eng_warnings:
            req_voice = engine.default_voice
        elif req_voice == "auto":
            req_voice = engine.default_voice

    expr_name = seg.expression or cast_voice.base_expression or script.defaults.expression
    preset, expr_warn = resolve_expression(expr_name)
    if expr_warn:
        warnings.append(expr_warn)

    effective_intensity = seg.intensity if seg.intensity is not None else script.defaults.intensity
    dsp = resolve_segment_dsp_params(
        preset=preset,
        intensity=effective_intensity,
        cast_pitch_st=cast_voice.base_pitch_shift,
        cast_formant_st=cast_voice.base_formant_shift,
        cast_speed=cast_voice.base_speed,
        cast_eq=cast_voice.eq_profile,
        cast_reverb=cast_voice.reverb_preset,
        cast_pan=cast_voice.default_pan,
        seg_pitch_st=seg.pitch_shift_semitones,
        seg_formant_st=seg.formant_shift_semitones,
        seg_speed=seg.speed,
        seg_pitch_contour=seg.pitch_contour,
        seg_pitch_range_st=seg.pitch_range_semitones,
        seg_speed_contour=seg.speed_contour,
        seg_volume_db=seg.volume_db,
        overrides=seg.expression_overrides,
        effects=seg.effects,
        text=seg.text,
    )

    merged_engine_params = {**cast_voice.engine_params, **seg.engine_params}
    language = seg.language or cast_voice.language or script.language or "en-US"
    emphasis_list = _infer_emphasis_from_markdown(seg.text, seg.emphasis)
    chunks = _split_inline_pauses(seg.text)

    # Synthesize each chunk (respecting inline [pause:ms] tags cleanly)
    mono_parts: list[np.ndarray] = []
    resolved_voice_name = req_voice
    residual_pitch_st = dsp.pitch_shift_st
    residual_speed = dsp.speed

    for c_idx, (chunk_text, trailing_pause_ms) in enumerate(chunks):
        spoken = _sanitize_text_for_tts(chunk_text)
        if not spoken:
            continue
        req = SynthesisRequest(
            text=spoken,
            voice=req_voice,
            language=language,
            speed=dsp.speed,
            pitch_shift_semitones=dsp.pitch_shift_st,
            expression=preset,
            intensity=effective_intensity,
            direction=seg.direction,
            sample_rate=target_sr,
            engine_params=merged_engine_params,
        )
        try:
            res = engine.synthesize(req)
        except Exception as exc:
            # Automatic fallback to local offline engine if a cloud engine errors (e.g. network drop)
            if engine.id != "espeak":
                fb_engine = registry.get("kokoro") if engine.id != "kokoro" else registry.get("espeak")
                if fb_engine and fb_engine.is_available()[0]:
                    warnings.append(f"Engine '{engine.id}' failed ({exc}); fell back to '{fb_engine.id}'.")
                    engine = fb_engine
                    req.voice = fb_engine.default_voice
                    res = fb_engine.synthesize(req)
                else:
                    raise
            else:
                raise

        warnings.extend(res.warnings)
        resolved_voice_name = res.voice
        chunk_audio = resample_audio(res.audio, res.sample_rate, target_sr)
        chunk_audio = remove_dc_and_sub(chunk_audio, target_sr)
        if script.mastering.trim_segment_silence:
            chunk_audio = trim_silence(chunk_audio, target_sr)

        # Compute remaining prosody deltas so we NEVER double-apply pitch or speed!
        residual_pitch_st = dsp.pitch_shift_st - res.applied_pitch_semitones
        residual_speed = dsp.speed / max(0.35, res.applied_speed)

        chunk_audio, rb_warnings = apply_rubberband_prosody(
            chunk_audio,
            target_sr,
            pitch_shift_st=residual_pitch_st,
            formant_shift_st=dsp.formant_shift_st,
            speed=residual_speed,
            pitch_contour=dsp.pitch_contour if len(chunks) == 1 or c_idx == len(chunks) - 1 else "flat",
            pitch_range_st=dsp.pitch_range_st,
            speed_contour=dsp.speed_contour if len(chunks) == 1 or c_idx == len(chunks) - 1 else "constant",
        )
        warnings.extend(rb_warnings)

        # Emphasis swell
        if emphasis_list:
            chunk_audio = apply_emphasis_swells(chunk_audio, target_sr, spoken, emphasis_list)

        mono_parts.append(chunk_audio)
        if trailing_pause_ms > 0:
            mono_parts.append(np.zeros(int(target_sr * trailing_pause_ms / 1000.0), dtype=np.float32))

    if not mono_parts:
        mono = np.zeros(int(target_sr * 0.1), dtype=np.float32)
    else:
        mono = np.concatenate(mono_parts).astype(np.float32)

    # Expressive acoustic textures
    mono = apply_whisper_and_breathiness(
        mono,
        target_sr,
        breathiness=dsp.breathiness,
        whisper=dsp.whisper,
        seed=100 + seed_idx * 17,
    )
    mono = apply_grit(mono, target_sr, grit=dsp.grit)
    mono = apply_tremolo(mono, target_sr, tremolo=dsp.tremolo)
    mono = apply_telephone_or_radio(mono, target_sr, telephone=dsp.telephone, radio=dsp.radio)
    mono = apply_eq(mono, target_sr, profile=dsp.eq_profile, warmth=dsp.warmth, brightness=dsp.brightness)
    mono = apply_compressor(mono, target_sr, amount=dsp.compression)

    # Layer subtle synthesized breath/sigh/gasp cue
    if seg.vocal_cue and seg.vocal_cue != "none":
        cue_audio = synthesize_vocal_cue(seg.vocal_cue, target_sr, seed=500 + seed_idx * 31)
        gap = np.zeros(int(target_sr * 0.065), dtype=np.float32)
        if seg.cue_position == "after":
            mono = np.concatenate([mono, gap, cue_audio])
        else:
            mono = np.concatenate([cue_audio, gap, mono])

    # Segment gain & anti-click fades
    if abs(dsp.volume_db) > 0.02:
        mono = mono * db_to_lin(dsp.volume_db)
    # Prevent extreme hot segments before stereo mixing
    seg_peak = float(np.max(np.abs(mono))) if len(mono) else 0.0
    if seg_peak > 0.96:
        mono = mono * (0.96 / seg_peak)
    mono = apply_fades(mono, target_sr, fade_in_ms=8.0, fade_out_ms=18.0)

    # Stereo reverb & constant-power pan
    stereo = apply_stereo_reverb(mono, target_sr, preset=dsp.reverb, mix=dsp.reverb_mix)
    stereo = apply_stereo_pan(stereo, pan=dsp.pan)

    dur = len(stereo) / float(target_sr)
    info = SegmentRenderInfo(
        id=seg.id,
        speaker=seg.speaker,
        text=seg.text,
        engine=engine.id,
        voice=resolved_voice_name,
        expression=dsp.preset_name,
        intensity=round(effective_intensity, 2),
        applied_pitch_st=dsp.pitch_shift_st,
        applied_formant_st=dsp.formant_shift_st,
        applied_speed=dsp.speed,
        pitch_contour=dsp.pitch_contour,
        speed_contour=dsp.speed_contour,
        start_s=0.0,
        end_s=round(dur, 3),
        duration_s=round(dur, 3),
        reverb=dsp.reverb,
        warnings=warnings,
    )
    return stereo, info


def render_script(
    raw_script: str | dict[str, Any] | NarrationScript,
    output_dir: str | Path,
    registry: EngineRegistry | None = None,
    job_id: str | None = None,
    progress_cb: Callable[[int, int, str], None] | None = None,
) -> RenderOutput:
    """Render an entire JSON narration script to mastered audio + SRT/VTT + manifest."""
    t0 = time.perf_counter()
    reg = registry or get_registry()
    warnings: list[str] = []

    if isinstance(raw_script, NarrationScript):
        script = raw_script
    else:
        script, parse_warnings = repair_and_parse_script(raw_script)
        warnings.extend(parse_warnings)

    jid = job_id or uuid.uuid4().hex[:12]
    out_dir = Path(output_dir) / jid
    out_dir.mkdir(parents=True, exist_ok=True)
    sr = script.mastering.sample_rate

    timeline = np.zeros((int(sr * script.mastering.leading_silence_ms / 1000.0), 2), dtype=np.float32)
    seg_infos: list[SegmentRenderInfo] = []
    total = len(script.segments)

    for idx, seg in enumerate(script.segments, start=1):
        if progress_cb:
            progress_cb(idx, total, f"Rendering {seg.id} ({seg.speaker} / {seg.expression})")

        if seg.pause_before_ms > 0:
            timeline = np.concatenate(
                [timeline, np.zeros((int(sr * seg.pause_before_ms / 1000.0), 2), dtype=np.float32)],
                axis=0,
            )

        stereo, info = _render_segment_waveform(script, seg, reg, sr, seed_idx=idx)
        warnings.extend(info.warnings)

        # Crossfade only when abutting immediately without pause
        start_sample = len(timeline)
        cf_ms = seg.crossfade_ms if seg.crossfade_ms is not None else script.mastering.crossfade_ms
        if idx > 1 and seg.pause_before_ms == 0 and (script.segments[idx - 2].pause_after_ms == 0) and cf_ms > 0:
            cf_n = min(int(sr * cf_ms / 1000.0), len(timeline) // 3, len(stereo) // 3)
            if cf_n > 2:
                fade_out = np.linspace(1.0, 0.0, cf_n, dtype=np.float32)[:, None]
                fade_in = np.linspace(0.0, 1.0, cf_n, dtype=np.float32)[:, None]
                timeline[-cf_n:] = timeline[-cf_n:] * fade_out + stereo[:cf_n] * fade_in
                start_sample = len(timeline) - cf_n
                timeline = np.concatenate([timeline, stereo[cf_n:]], axis=0)
            else:
                timeline = np.concatenate([timeline, stereo], axis=0)
        else:
            timeline = np.concatenate([timeline, stereo], axis=0)

        end_sample = len(timeline)
        info.start_s = round(start_sample / float(sr), 3)
        info.end_s = round(end_sample / float(sr), 3)
        info.duration_s = round((end_sample - start_sample) / float(sr), 3)
        seg_infos.append(info)

        # Pause after segment
        preset, _ = resolve_expression(seg.expression)
        pause_after = seg.pause_after_ms
        if pause_after is None:
            pause_after = preset.default_pause_after_ms if script.defaults.pause_after_ms == 350 else script.defaults.pause_after_ms
        if idx < total and pause_after > 0:
            timeline = np.concatenate(
                [timeline, np.zeros((int(sr * pause_after / 1000.0), 2), dtype=np.float32)],
                axis=0,
            )

    if script.mastering.trailing_silence_ms > 0:
        timeline = np.concatenate(
            [timeline, np.zeros((int(sr * script.mastering.trailing_silence_ms / 1000.0), 2), dtype=np.float32)],
            axis=0,
        )

    # Mix optional procedural ambience or external background file with sidechain ducking
    amb_cfg = script.ambience
    if amb_cfg.file_path and os.path.exists(amb_cfg.file_path):
        try:
            amb_raw, amb_sr = sf.read(amb_cfg.file_path, dtype="float32", always_2d=True)
            if amb_raw.shape[1] == 1:
                amb_raw = np.repeat(amb_raw, 2, axis=1)
            else:
                amb_raw = amb_raw[:, :2]
            amb_bed = resample_audio(amb_raw, amb_sr, sr)
            timeline = mix_ambience_with_ducking(
                timeline,
                amb_bed,
                sr,
                volume_db=amb_cfg.volume_db,
                ducking_db=amb_cfg.ducking_db,
                fade_in_ms=amb_cfg.fade_in_ms,
                fade_out_ms=amb_cfg.fade_out_ms,
            )
        except Exception as exc:
            warnings.append(f"Could not load ambience file '{amb_cfg.file_path}': {exc}")
    elif amb_cfg.preset != "none":
        amb_bed = generate_ambience(amb_cfg.preset, len(timeline), sr)
        timeline = mix_ambience_with_ducking(
            timeline,
            amb_bed,
            sr,
            volume_db=amb_cfg.volume_db,
            ducking_db=amb_cfg.ducking_db,
            fade_in_ms=amb_cfg.fade_in_ms,
            fade_out_ms=amb_cfg.fade_out_ms,
        )

    # Final broadcast mastering
    mastered, stats = master_audio(
        timeline,
        sr,
        target_lufs=script.mastering.target_lufs,
        true_peak_db=script.mastering.true_peak_db,
        normalize_loudness=script.mastering.normalize_loudness,
        master_eq=script.mastering.master_eq,
        de_ess=script.mastering.de_ess,
    )

    if script.mastering.channels == 1:
        export_buf = np.mean(mastered, axis=1, dtype=np.float32)
        stats["channels"] = 1.0
    else:
        export_buf = mastered

    safe_slug = re.sub(r"[^a-zA-Z0-9_-]+", "_", script.title).strip("_").lower()[:40] or "narration"
    fmt = script.mastering.format
    output_path = str(out_dir / f"{safe_slug}.{fmt}")
    export_audio_file(export_buf, sr, output_path, fmt=fmt, bitrate=script.mastering.bitrate)

    srt_content, vtt_content = build_subtitles(seg_infos)
    srt_path: str | None = None
    vtt_path: str | None = None
    if script.mastering.generate_subtitles:
        srt_path = str(out_dir / f"{safe_slug}.srt")
        vtt_path = str(out_dir / f"{safe_slug}.vtt")
        Path(srt_path).write_text(srt_content, encoding="utf-8")
        Path(vtt_path).write_text(vtt_content, encoding="utf-8")

    waveform = compute_waveform_peaks(mastered, bars=160)
    elapsed = time.perf_counter() - t0

    manifest_path = str(out_dir / "manifest.json")
    manifest = {
        "job_id": jid,
        "title": script.title,
        "format": fmt,
        "output_file": os.path.basename(output_path),
        "stats": stats,
        "render_time_s": round(elapsed, 3),
        "warnings": warnings,
        "segments": [asdict(s) for s in seg_infos],
        "script": script.model_dump(),
    }
    Path(manifest_path).write_text(json.dumps(manifest, indent=2), encoding="utf-8")

    return RenderOutput(
        job_id=jid,
        title=script.title,
        output_path=output_path,
        format=fmt,
        srt_path=srt_path,
        vtt_path=vtt_path,
        manifest_path=manifest_path,
        srt_content=srt_content,
        vtt_content=vtt_content,
        stats=stats,
        waveform=waveform,
        segments=seg_infos,
        warnings=warnings,
        render_time_s=elapsed,
    )


def render_single_segment_preview(
    raw_script: str | dict[str, Any] | NarrationScript,
    segment_index: int,
    output_dir: str | Path,
    registry: EngineRegistry | None = None,
) -> RenderOutput:
    """Quickly render a single segment in isolation for auditioning pitch, speed & expression."""
    script = raw_script if isinstance(raw_script, NarrationScript) else repair_and_parse_script(raw_script)[0]
    if segment_index < 0 or segment_index >= len(script.segments):
        raise IndexError(f"Segment index {segment_index} out of range (0..{len(script.segments)-1}).")
    seg = script.segments[segment_index]
    single = script.model_copy(deep=True)
    single.segments = [seg]
    single.ambience.preset = "none"
    single.ambience.file_path = None
    single.mastering.leading_silence_ms = 60
    single.mastering.trailing_silence_ms = 140
    single.mastering.format = "wav"
    return render_script(single, output_dir=output_dir, registry=registry, job_id=f"prev_{uuid.uuid4().hex[:10]}")
