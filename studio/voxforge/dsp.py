"""Studio-grade DSP Expression, Prosody, Effects & Mastering Pipeline for VoxForge.

Transforms *any* TTS engine output using:
- Rubberband R3 (`-3 --formant`) pitch shifting, independent formant shifting,
  time stretching, continuous pitch contours (`--pitchmap`), and continuous
  tempo contours (`--timemap`).
- Acoustic expression textures: breathiness / whisper transformation, vocal grit
  (soft asymmetric saturation), emotional tremolo/quiver, emphasis swells,
  telephone/radio band-shaping, and subtle synthesized breath cues.
- Parametric EQ, de-esser, soft-knee compressor, stereo algorithmic reverb,
  constant-power panning, and procedural ambience beds with sidechain ducking.
- EBU R128 loudness normalization (via ffmpeg loudnorm) & true-peak limiting.
"""

from __future__ import annotations

import math
import os
import shutil
import subprocess
import tempfile
from dataclasses import dataclass
from typing import Any

import numpy as np
import soundfile as sf
from scipy import signal

from .expressions import ExpressionPreset


def db_to_lin(db: float) -> float:
    return float(10.0 ** (db / 20.0))


def lin_to_db(lin: float) -> float:
    return float(20.0 * math.log10(max(lin, 1e-8)))


def resample_audio(audio: np.ndarray, src_sr: int, dst_sr: int) -> np.ndarray:
    """High-quality polyphase resampling for 1D mono or 2D stereo float32 audio."""
    if src_sr == dst_sr or len(audio) == 0:
        return np.ascontiguousarray(audio, dtype=np.float32)
    gcd = math.gcd(int(src_sr), int(dst_sr))
    up = int(dst_sr) // gcd
    down = int(src_sr) // gcd
    if audio.ndim == 1:
        y = signal.resample_poly(audio.astype(np.float64), up, down)
    else:
        y = np.stack(
            [signal.resample_poly(audio[:, ch].astype(np.float64), up, down) for ch in range(audio.shape[1])],
            axis=1,
        )
    return np.ascontiguousarray(y, dtype=np.float32)


def remove_dc_and_sub(audio: np.ndarray, sr: int, cutoff_hz: float = 48.0) -> np.ndarray:
    """Remove DC offset and sub-bass rumble cleanly with zero-phase highpass."""
    if len(audio) < 64:
        return audio
    sos = signal.butter(2, cutoff_hz / (sr * 0.5), btype="highpass", output="sos")
    return signal.sosfiltfilt(sos, audio.astype(np.float64)).astype(np.float32)


def trim_silence(
    audio: np.ndarray,
    sr: int,
    threshold_db: float = -46.0,
    pad_ms: float = 45.0,
) -> np.ndarray:
    """Trim leading/trailing silence while preserving gentle breath tails."""
    if len(audio) < int(sr * 0.05):
        return audio
    mono = audio if audio.ndim == 1 else np.mean(audio, axis=1)
    win = max(1, int(sr * 0.015))
    energy = np.convolve(mono.astype(np.float64) ** 2, np.ones(win) / win, mode="same")
    rms = np.sqrt(np.maximum(energy, 1e-12))
    peak = float(np.max(rms))
    if peak < 1e-6:
        return audio
    thresh = max(db_to_lin(threshold_db), peak * 0.012)
    active = np.where(rms >= thresh)[0]
    if len(active) == 0:
        return audio
    pad = int(sr * pad_ms / 1000.0)
    start = max(0, int(active[0]) - pad)
    end = min(len(audio), int(active[-1]) + pad)
    return np.ascontiguousarray(audio[start:end], dtype=np.float32)


def apply_fades(audio: np.ndarray, sr: int, fade_in_ms: float = 8.0, fade_out_ms: float = 16.0) -> np.ndarray:
    """Apply smooth raised-cosine fades to prevent clicks."""
    out = audio.copy()
    n = len(out)
    fi = min(n // 2, max(0, int(sr * fade_in_ms / 1000.0)))
    fo = min(n // 2, max(0, int(sr * fade_out_ms / 1000.0)))
    if fi > 1:
        ramp = 0.5 * (1.0 - np.cos(np.linspace(0, math.pi, fi, dtype=np.float32)))
        out[:fi] *= ramp if out.ndim == 1 else ramp[:, None]
    if fo > 1:
        ramp = 0.5 * (1.0 + np.cos(np.linspace(0, math.pi, fo, dtype=np.float32)))
        out[-fo:] *= ramp if out.ndim == 1 else ramp[:, None]
    return out


def detect_auto_contour(text: str, preset_contour: str) -> str:
    """Infer natural prosodic contour from punctuation if contour is 'auto'."""
    t = text.strip()
    if t.endswith("?"):
        return "question"
    if t.endswith("!"):
        return "exclamation"
    if t.endswith("...") or t.endswith("\u2026"):
        return "tense_rise" if preset_contour in ("tense_rise", "suspenseful") else "soothing_fall"
    return preset_contour


def _contour_curve(contour: str, num_points: int, range_st: float) -> np.ndarray:
    """Return smooth relative pitch offset curve (in semitones) over [0..1]."""
    x = np.linspace(0.0, 1.0, num_points, dtype=np.float64)
    if contour == "flat" or range_st <= 0.02:
        return np.zeros(num_points, dtype=np.float64)
    if contour == "rising":
        return range_st * (-0.35 + 1.05 * (x ** 1.3))
    if contour == "falling":
        return range_st * (0.40 - 0.95 * (x ** 1.2))
    if contour == "question":
        # Dip slightly mid-sentence then rise crisply on the final clause
        return range_st * (-0.25 * np.sin(math.pi * x) + 1.0 * np.clip((x - 0.55) / 0.45, 0.0, 1.0) ** 1.6)
    if contour == "exclamation":
        # Strong energetic burst early-mid with confident landing
        return range_st * (0.85 * np.sin(math.pi * (x ** 0.78)) - 0.25 * (x ** 2))
    if contour == "wave":
        # Expressive smiling/playful/sarcastic cadence
        return range_st * (0.55 * np.sin(2.5 * math.pi * x) + 0.18 * np.cos(math.pi * x))
    if contour == "dramatic_arc":
        # Classic storytelling arch: gentle lift, expressive crest, grounded resolve
        return range_st * (0.65 * np.sin(math.pi * x) - 0.22 * np.clip((x - 0.65) / 0.35, 0.0, 1.0))
    if contour == "tense_rise":
        # Creeping suspense lift toward the tail
        return range_st * (-0.20 + 0.95 * (x ** 2.1))
    if contour == "soothing_fall":
        # Soft gentle descent into calm close
        return range_st * (0.30 * np.cos(0.5 * math.pi * x) - 0.55 * (x ** 1.4))
    return np.zeros(num_points, dtype=np.float64)


def _write_pitchmap(path: str, n_samples: int, contour: str, range_st: float) -> None:
    points = 24
    curve = _contour_curve(contour, points, range_st)
    frames = np.linspace(0, max(1, n_samples - 1), points, dtype=np.int64)
    lines = [f"{int(f)} {float(offset):.4f}" for f, offset in zip(frames, curve)]
    with open(path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + "\n")


def _write_timemap(path: str, n_samples: int, speed_ratio: float, speed_contour: str) -> None:
    """Create Rubberband source->target keyframe map for dynamic tempo curves."""
    points = 16
    u = np.linspace(0.0, 1.0, points, dtype=np.float64)
    if speed_contour == "accelerate":
        # Slightly slower start -> faster end
        local_tempo = np.linspace(0.84, 1.18, points)
    elif speed_contour == "decelerate":
        # Faster start -> slower end
        local_tempo = np.linspace(1.16, 0.80, points)
    elif speed_contour == "dramatic_slow_end":
        # Normal body, deliberate slowdown across final 35%
        local_tempo = np.where(u < 0.65, 1.04, 1.04 - 0.36 * ((u - 0.65) / 0.35))
    else:
        local_tempo = np.ones(points)

    # Integrate local stretch (1 / tempo) to get monotonically increasing target frames
    local_stretch = 1.0 / np.clip(local_tempo, 0.5, 2.0)
    du = np.diff(u)
    avg_stretch = 0.5 * (local_stretch[:-1] + local_stretch[1:])
    cum = np.concatenate([[0.0], np.cumsum(du * avg_stretch)])
    cum /= max(cum[-1], 1e-8)

    total_target = max(16, int(round(n_samples / max(0.35, min(3.0, speed_ratio)))))
    src_frames = np.linspace(0, n_samples, points, dtype=np.int64)
    dst_frames = np.round(cum * total_target).astype(np.int64)
    # Guarantee strict monotonicity
    for i in range(1, len(dst_frames)):
        if dst_frames[i] <= dst_frames[i - 1]:
            dst_frames[i] = dst_frames[i - 1] + 1

    with open(path, "w", encoding="utf-8") as fh:
        for sf_idx, df_idx in zip(src_frames, dst_frames):
            fh.write(f"{int(sf_idx)} {int(df_idx)}\n")


def apply_rubberband_prosody(
    audio: np.ndarray,
    sr: int,
    pitch_shift_st: float = 0.0,
    formant_shift_st: float = 0.0,
    speed: float = 1.0,
    pitch_contour: str = "flat",
    pitch_range_st: float = 0.0,
    speed_contour: str = "constant",
) -> tuple[np.ndarray, list[str]]:
    """Apply formant-preserving pitch shift, independent formant shift, speed, and contours.

    Uses Rubberband Library v3 (`-3 -F`) with `--pitchmap` and `--timemap`.
    Falls back cleanly to ffmpeg/scipy if rubberband is not installed.
    """
    warnings: list[str] = []
    need_pitch = abs(pitch_shift_st) >= 0.04
    need_formant = abs(formant_shift_st) >= 0.05
    need_speed = abs(speed - 1.0) >= 0.015
    need_pcurve = pitch_contour != "flat" and pitch_range_st >= 0.12
    need_scurve = speed_contour != "constant"

    if not (need_pitch or need_formant or need_speed or need_pcurve or need_scurve):
        return audio, warnings

    if shutil.which("rubberband") is None:
        warnings.append("rubberband CLI not found; falling back to ffmpeg pitch/tempo approximation.")
        return _ffmpeg_pitch_speed_fallback(audio, sr, pitch_shift_st, speed), warnings

    work_audio = np.ascontiguousarray(audio, dtype=np.float32)
    work_sr = sr

    # Step 1: Independent formant shift via gentle virtual-SR shift compensated by Rubberband pitch/time.
    # Shifting sample rate up by 2^(f/12) moves formants *up* while also speeding up & raising pitch;
    # Rubberband then shifts pitch back by -f and stretches time back by 2^(f/12).
    effective_pitch = pitch_shift_st
    effective_speed = speed
    if need_formant:
        f_ratio = float(2.0 ** (formant_shift_st / 12.0))
        shifted_sr = int(round(sr * f_ratio))
        work_audio = resample_audio(work_audio, shifted_sr, sr)
        effective_pitch -= formant_shift_st
        effective_speed *= f_ratio

    with tempfile.TemporaryDirectory(prefix="voxforge_rb_") as tmpdir:
        in_path = os.path.join(tmpdir, "in.wav")
        mid_path = os.path.join(tmpdir, "mid.wav")
        out_path = os.path.join(tmpdir, "out.wav")
        sf.write(in_path, work_audio, work_sr, subtype="FLOAT")

        # Main static stretch/pitch/formant-preserve pass using R3 Finer engine
        cmd = ["rubberband", "-3", "-F", "-q"]
        if abs(effective_pitch) >= 0.04:
            cmd.extend(["-p", f"{effective_pitch:.4f}"])
        if need_scurve:
            timemap_path = os.path.join(tmpdir, "time.map")
            _write_timemap(timemap_path, len(work_audio), effective_speed, speed_contour)
            cmd.extend(["-t", f"{1.0 / max(0.35, min(3.0, effective_speed)):.5f}", "-M", timemap_path])
        elif abs(effective_speed - 1.0) >= 0.015:
            cmd.extend(["-T", f"{max(0.35, min(3.0, effective_speed)):.5f}"])

        target_after_pass1 = mid_path if need_pcurve else out_path
        cmd.extend([in_path, target_after_pass1])

        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=90)
        if proc.returncode != 0:
            warnings.append(f"Rubberband pass 1 error: {proc.stderr.strip()}")
            return _ffmpeg_pitch_speed_fallback(audio, sr, pitch_shift_st, speed), warnings

        if need_pcurve:
            mid_audio, mid_sr = sf.read(mid_path, dtype="float32", always_2d=False)
            pitchmap_path = os.path.join(tmpdir, "pitch.map")
            _write_pitchmap(pitchmap_path, len(mid_audio), pitch_contour, pitch_range_st)
            cmd2 = [
                "rubberband",
                "-3",
                "-F",
                "-q",
                "--pitchmap",
                pitchmap_path,
                mid_path,
                out_path,
            ]
            proc2 = subprocess.run(cmd2, capture_output=True, text=True, timeout=90)
            if proc2.returncode != 0:
                warnings.append(f"Rubberband pitchmap error (kept static shift): {proc2.stderr.strip()}")
                out_audio = mid_audio
            else:
                out_audio, _ = sf.read(out_path, dtype="float32", always_2d=False)
        else:
            out_audio, _ = sf.read(out_path, dtype="float32", always_2d=False)

    if out_audio.ndim == 2:
        out_audio = np.mean(out_audio, axis=1)
    return np.ascontiguousarray(out_audio, dtype=np.float32), warnings


def _ffmpeg_pitch_speed_fallback(audio: np.ndarray, sr: int, pitch_st: float, speed: float) -> np.ndarray:
    """Fallback pitch+speed filter via ffmpeg if rubberband CLI is absent."""
    pitch_ratio = float(2.0 ** (pitch_st / 12.0))
    tempo = max(0.5, min(2.0, speed / pitch_ratio))
    filt = f"asetrate={int(round(sr * pitch_ratio))},aresample={sr},atempo={tempo:.4f}"
    with tempfile.TemporaryDirectory(prefix="voxforge_ff_") as tmpdir:
        in_p = os.path.join(tmpdir, "in.wav")
        out_p = os.path.join(tmpdir, "out.wav")
        sf.write(in_p, audio, sr, subtype="FLOAT")
        proc = subprocess.run(
            ["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-i", in_p, "-af", filt, out_p],
            capture_output=True,
            text=True,
            timeout=60,
        )
        if proc.returncode != 0:
            return audio
        y, _ = sf.read(out_p, dtype="float32", always_2d=False)
        return np.ascontiguousarray(y, dtype=np.float32)


def _biquad_shelf(sr: int, freq: float, gain_db: float, shelf_type: str = "low", slope: float = 0.85) -> tuple[np.ndarray, np.ndarray]:
    """Compute RBJ cookbook low-shelf or high-shelf filter coefficients."""
    A = 10.0 ** (gain_db / 40.0)
    w0 = 2.0 * math.pi * max(20.0, min(sr * 0.48, freq)) / sr
    cos_w0 = math.cos(w0)
    sin_w0 = math.sin(w0)
    alpha = sin_w0 / 2.0 * math.sqrt(max(0.01, (A + 1.0 / A) * (1.0 / slope - 1.0) + 2.0))
    two_sqrt_a_alpha = 2.0 * math.sqrt(A) * alpha
    if shelf_type == "low":
        b0 = A * ((A + 1) - (A - 1) * cos_w0 + two_sqrt_a_alpha)
        b1 = 2 * A * ((A - 1) - (A + 1) * cos_w0)
        b2 = A * ((A + 1) - (A - 1) * cos_w0 - two_sqrt_a_alpha)
        a0 = (A + 1) + (A - 1) * cos_w0 + two_sqrt_a_alpha
        a1 = -2 * ((A - 1) + (A + 1) * cos_w0)
        a2 = (A + 1) + (A - 1) * cos_w0 - two_sqrt_a_alpha
    else:
        b0 = A * ((A + 1) + (A - 1) * cos_w0 + two_sqrt_a_alpha)
        b1 = -2 * A * ((A - 1) + (A + 1) * cos_w0)
        b2 = A * ((A + 1) + (A - 1) * cos_w0 - two_sqrt_a_alpha)
        a0 = (A + 1) - (A - 1) * cos_w0 + two_sqrt_a_alpha
        a1 = 2 * ((A - 1) - (A + 1) * cos_w0)
        a2 = (A + 1) - (A - 1) * cos_w0 - two_sqrt_a_alpha
    return np.array([b0 / a0, b1 / a0, b2 / a0]), np.array([1.0, a1 / a0, a2 / a0])


def _biquad_peak(sr: int, freq: float, gain_db: float, q: float = 1.0) -> tuple[np.ndarray, np.ndarray]:
    """Compute RBJ peaking EQ filter coefficients."""
    A = 10.0 ** (gain_db / 40.0)
    w0 = 2.0 * math.pi * max(20.0, min(sr * 0.48, freq)) / sr
    alpha = math.sin(w0) / (2.0 * max(0.1, q))
    cos_w0 = math.cos(w0)
    b0 = 1.0 + alpha * A
    b1 = -2.0 * cos_w0
    b2 = 1.0 - alpha * A
    a0 = 1.0 + alpha / A
    a1 = -2.0 * cos_w0
    a2 = 1.0 - alpha / A
    return np.array([b0 / a0, b1 / a0, b2 / a0]), np.array([1.0, a1 / a0, a2 / a0])


def _apply_biquad(audio: np.ndarray, b: np.ndarray, a: np.ndarray) -> np.ndarray:
    return signal.lfilter(b, a, audio.astype(np.float64)).astype(np.float32)


def apply_eq(audio: np.ndarray, sr: int, profile: str = "studio", warmth: float = 0.0, brightness: float = 0.0) -> np.ndarray:
    """Apply vocal EQ profile plus continuous warmth and brightness tilts."""
    y = audio.astype(np.float32)
    profile_curves = {
        "flat": [],
        "studio": [(180, 1.2, "low"), (3200, 1.4, "peak"), (8500, 1.5, "high")],
        "broadcast": [(130, 3.0, "low"), (420, -1.8, "peak"), (2800, 2.2, "peak"), (7500, 2.4, "high")],
        "warm": [(240, 2.8, "low"), (4200, -1.6, "high")],
        "bright": [(220, -1.0, "low"), (3500, 2.2, "peak"), (7000, 2.6, "high")],
        "vintage": [(220, -3.5, "low"), (1400, 3.2, "peak"), (4500, -4.5, "high")],
        "deep": [(140, 4.2, "low"), (280, 1.5, "peak"), (3400, 1.0, "peak")],
    }
    for freq, gain_db, kind in profile_curves.get(profile, profile_curves["studio"]):
        if kind == "low":
            b, a = _biquad_shelf(sr, freq, gain_db, "low")
        elif kind == "high":
            b, a = _biquad_shelf(sr, freq, gain_db, "high")
        else:
            b, a = _biquad_peak(sr, freq, gain_db, q=1.1)
        y = _apply_biquad(y, b, a)

    if abs(warmth) > 0.02:
        b, a = _biquad_shelf(sr, 230.0, warmth * 5.0, "low")
        y = _apply_biquad(y, b, a)
    if abs(brightness) > 0.02:
        b, a = _biquad_shelf(sr, 4200.0, brightness * 5.0, "high")
        y = _apply_biquad(y, b, a)
    return y


def apply_whisper_and_breathiness(
    audio: np.ndarray,
    sr: int,
    breathiness: float = 0.0,
    whisper: bool = False,
    seed: int = 42,
) -> np.ndarray:
    """Blend envelope-followed aspirated noise for airy delivery or full whisper conversion."""
    if breathiness <= 0.02 and not whisper:
        return audio

    rng = np.random.default_rng(seed)
    y = audio.astype(np.float64)
    n = len(y)
    if n < 64:
        return audio

    # Extract smooth syllabic amplitude envelope
    rect = np.abs(y)
    win = max(1, int(sr * 0.012))
    env = np.convolve(rect, np.hanning(win * 2 + 1) / np.sum(np.hanning(win * 2 + 1)), mode="same")
    env_norm = env / max(float(np.max(env)), 1e-6)

    # Shape pink-ish aspirated noise through vocal presence band (700 Hz - 7500 Hz)
    white = rng.standard_normal(n)
    b_asp, a_asp = signal.butter(2, [650.0 / (sr * 0.5), min(0.95, 7200.0 / (sr * 0.5))], btype="bandpass")
    noise = signal.lfilter(b_asp, a_asp, white)
    # Soft spectral modulation by high-band speech energy so consonants stay crisp!
    b_hi, a_hi = signal.butter(2, min(0.92, 1200.0 / (sr * 0.5)), btype="highpass")
    hi_voice = signal.lfilter(b_hi, a_hi, y)
    asp = noise * (env_norm ** 0.78) * 0.24
    # Normalize aspiration RMS relative to voice RMS
    voice_rms = float(np.sqrt(np.mean(y ** 2))) + 1e-8
    asp_rms = float(np.sqrt(np.mean(asp ** 2))) + 1e-8
    asp = asp * (voice_rms / asp_rms)

    if whisper:
        # Attenuate fundamental pitch voicing and blend articulated consonant band + aspiration
        b_hp, a_hp = signal.butter(3, 520.0 / (sr * 0.5), btype="highpass")
        devoiced = signal.lfilter(b_hp, a_hp, y)
        # Subtle ring-whitening removes tonal harmonic buzz while preserving formants
        blend_w = min(1.0, max(0.45, breathiness))
        out = (1.0 - 0.72 * blend_w) * devoiced + 0.30 * hi_voice + (0.68 * blend_w) * asp
        out_rms = float(np.sqrt(np.mean(out ** 2))) + 1e-8
        out *= (voice_rms / out_rms) * 0.85
        return out.astype(np.float32)

    mix = float(np.clip(breathiness * 0.28, 0.0, 0.36))
    return ((1.0 - mix * 0.35) * y + mix * asp).astype(np.float32)


def apply_grit(audio: np.ndarray, sr: int, grit: float = 0.0) -> np.ndarray:
    """Apply subtle upper-mid asymmetric soft saturation for intensity/anger."""
    if grit <= 0.02:
        return audio
    y = audio.astype(np.float64)
    drive = 1.0 + grit * 4.5
    sat = np.tanh(y * drive + 0.08 * grit) / math.tanh(drive)
    # Focus harmonic grit above 280 Hz to keep low end clean
    b, a = signal.butter(2, 280.0 / (sr * 0.5), btype="highpass")
    sat_hp = signal.lfilter(b, a, sat)
    mix = float(np.clip(grit * 0.55, 0.0, 0.65))
    return ((1.0 - mix * 0.45) * y + mix * sat_hp).astype(np.float32)


def apply_tremolo(audio: np.ndarray, sr: int, tremolo: float = 0.0) -> np.ndarray:
    """Apply subtle emotional vocal quiver / trembling (5.6 Hz organic modulation)."""
    if tremolo <= 0.02:
        return audio
    t = np.arange(len(audio), dtype=np.float64) / float(sr)
    # Slightly irregular dual-sine modulation feels human, not mechanical
    lfo = 0.65 * np.sin(2.0 * math.pi * 5.6 * t) + 0.35 * np.sin(2.0 * math.pi * 7.3 * t + 1.1)
    depth = float(np.clip(tremolo * 0.26, 0.0, 0.30))
    return (audio.astype(np.float64) * (1.0 + depth * lfo)).astype(np.float32)


def apply_telephone_or_radio(audio: np.ndarray, sr: int, telephone: bool = False, radio: bool = False) -> np.ndarray:
    """Authentic telephone handset or FM radio coloration."""
    y = audio.astype(np.float64)
    if telephone:
        sos = signal.butter(4, [340.0 / (sr * 0.5), min(0.95, 3200.0 / (sr * 0.5))], btype="bandpass", output="sos")
        y = signal.sosfiltfilt(sos, y)
        y = np.tanh(y * 1.9) * 0.72
        return y.astype(np.float32)
    if radio:
        sos = signal.butter(3, [95.0 / (sr * 0.5), min(0.95, 9200.0 / (sr * 0.5))], btype="bandpass", output="sos")
        y = signal.sosfiltfilt(sos, y)
        y = apply_eq(y.astype(np.float32), sr, profile="broadcast")
        return apply_compressor(y, sr, amount=0.72)
    return audio


def apply_de_esser(audio: np.ndarray, sr: int, amount: float = 0.45) -> np.ndarray:
    """Gentle dynamic sibilance control in the 5.5–9 kHz band."""
    if sr < 20000 or amount <= 0.01 or len(audio) < 128:
        return audio
    y = audio.astype(np.float64)
    sos = signal.butter(2, [5400.0 / (sr * 0.5), min(0.95, 9200.0 / (sr * 0.5))], btype="bandpass", output="sos")
    sib = signal.sosfiltfilt(sos, y)
    win = max(1, int(sr * 0.008))
    env = np.sqrt(np.convolve(sib ** 2, np.ones(win) / win, mode="same") + 1e-10)
    thresh = max(0.02, float(np.percentile(env, 90)) * 0.75)
    over = np.maximum(0.0, env - thresh)
    gain_red = np.clip((over / (thresh + 1e-8)) * amount * 0.55, 0.0, 0.60)
    return (y - sib * gain_red).astype(np.float32)


def apply_compressor(audio: np.ndarray, sr: int, amount: float = 0.35) -> np.ndarray:
    """Smooth soft-knee vocal compressor with automatic makeup gain."""
    if amount <= 0.02 or len(audio) < 64:
        return audio
    y = audio.astype(np.float64)
    rms_in = float(np.sqrt(np.mean(y ** 2))) + 1e-8
    thresh_db = -14.0 - amount * 12.0
    ratio = 1.6 + amount * 3.4
    env = np.abs(y)
    # Fast RMS smoothing (~18ms)
    win = max(1, int(sr * 0.018))
    smooth = np.sqrt(np.convolve(env ** 2, np.ones(win) / win, mode="same") + 1e-12)
    env_db = 20.0 * np.log10(smooth)
    over_db = np.maximum(0.0, env_db - thresh_db)
    gain_db = -over_db * (1.0 - 1.0 / ratio)
    compressed = y * (10.0 ** (gain_db / 20.0))
    rms_out = float(np.sqrt(np.mean(compressed ** 2))) + 1e-8
    # Gentle makeup gain preserving relative dynamics
    makeup = min(3.0, (rms_in / rms_out) * (1.0 + amount * 0.20))
    return np.clip(compressed * makeup, -1.0, 1.0).astype(np.float32)


def apply_emphasis_swells(audio: np.ndarray, sr: int, text: str, emphasis_words: list[str]) -> np.ndarray:
    """Apply subtle energy/presence emphasis around character-position estimates of emphasized words."""
    if not emphasis_words or len(audio) < int(sr * 0.15):
        return audio
    lower_text = text.lower()
    total_chars = max(1, len(lower_text))
    env = np.ones(len(audio), dtype=np.float32)
    for phrase in emphasis_words:
        p = phrase.strip().lower()
        if not p:
            continue
        start_c = lower_text.find(p)
        if start_c == -1:
            continue
        end_c = start_c + len(p)
        i0 = int((start_c / total_chars) * len(audio))
        i1 = int((end_c / total_chars) * len(audio))
        pad = int(sr * 0.04)
        s0 = max(0, i0 - pad)
        s1 = min(len(audio), max(i0 + int(sr * 0.06), i1 + pad))
        width = max(4, s1 - s0)
        bump = 0.24 * np.sin(np.linspace(0.0, math.pi, width, dtype=np.float32))
        env[s0:s1] = np.maximum(env[s0:s1], 1.0 + bump)
    return (audio * env).astype(np.float32)


def apply_stereo_reverb(
    mono: np.ndarray,
    sr: int,
    preset: str = "studio",
    mix: float | None = None,
) -> np.ndarray:
    """Lush synthetic stereo room/hall impulse convolution reverb (zero external IRs)."""
    specs = {
        "dry": (0.0, 0.0),
        "studio": (0.28, 0.05),
        "room": (0.58, 0.11),
        "hall": (1.45, 0.20),
        "cathedral": (2.85, 0.30),
        "outdoor": (0.42, 0.07),
        "phone": (0.0, 0.0),
        "radio": (0.22, 0.04),
    }
    rt60, default_mix = specs.get(preset, specs["studio"])
    wet_mix = default_mix if mix is None else float(np.clip(mix, 0.0, 0.85))
    x = mono.astype(np.float32)
    if wet_mix <= 0.005 or rt60 <= 0.05:
        return np.stack([x, x], axis=1)

    ir_len = min(int(sr * min(rt60, 3.0)), int(sr * 3.0))
    t = np.arange(ir_len, dtype=np.float64) / float(sr)
    decay = np.exp(-6.9 * t / rt60)

    rng = np.random.default_rng(1337 + len(preset) * 97)
    ir_l = rng.standard_normal(ir_len) * decay
    ir_r = rng.standard_normal(ir_len) * decay

    # Subtle pre-delay for vocal clarity so direct speech stays up front
    pre = int(sr * (0.012 if preset == "studio" else 0.022))
    ir_l[:pre] = 0.0
    ir_r[:pre] = 0.0

    # Early reflection taps for physical room realism
    for delay_ms, gain in ((9, 0.55), (17, 0.38), (28, 0.26), (41, 0.18)):
        idx = int(sr * delay_ms / 1000.0)
        if idx < ir_len:
            ir_l[idx] += gain
            if idx + 11 < ir_len:
                ir_r[idx + 11] += gain * 0.92

    # Warm high-frequency damping so tail sounds silky, not fizzy
    cutoff = 4800.0 if preset in ("studio", "room") else 3400.0
    b_lp, a_lp = signal.butter(2, min(0.92, cutoff / (sr * 0.5)), btype="lowpass")
    ir_l = signal.lfilter(b_lp, a_lp, ir_l)
    ir_r = signal.lfilter(b_lp, a_lp, ir_r)

    norm = max(float(np.sqrt(np.sum(ir_l ** 2))), 1e-6)
    ir_l /= norm
    ir_r /= norm

    wet_l = signal.fftconvolve(x, ir_l, mode="full")[: len(x)]
    wet_r = signal.fftconvolve(x, ir_r, mode="full")[: len(x)]

    out_l = (1.0 - wet_mix * 0.35) * x + wet_mix * wet_l
    out_r = (1.0 - wet_mix * 0.35) * x + wet_mix * wet_r
    return np.stack([out_l, out_r], axis=1).astype(np.float32)


def apply_stereo_pan(stereo: np.ndarray, pan: float = 0.0) -> np.ndarray:
    """Constant-power stereo panning (-1 left to +1 right)."""
    p = float(np.clip(pan, -1.0, 1.0))
    if abs(p) < 0.01:
        return stereo
    angle = (p + 1.0) * math.pi / 4.0
    left_g = math.cos(angle) * math.sqrt(2.0)
    right_g = math.sin(angle) * math.sqrt(2.0)
    out = stereo.copy()
    out[:, 0] *= float(min(1.3, left_g))
    out[:, 1] *= float(min(1.3, right_g))
    return out


def synthesize_vocal_cue(cue: str, sr: int, seed: int = 11) -> np.ndarray:
    """Synthesize subtle organic breath/sigh/gasp audio cues for expressive transitions."""
    if not cue or cue == "none":
        return np.zeros(0, dtype=np.float32)
    rng = np.random.default_rng(seed)
    specs = {
        "soft_breath": (0.24, 900, 3600, 0.045),
        "inhale": (0.34, 800, 4200, 0.075),
        "exhale": (0.48, 520, 2600, 0.068),
        "sigh": (0.72, 420, 2100, 0.082),
        "gasp": (0.22, 1100, 5200, 0.115),
    }
    dur, lo, hi, amp = specs.get(cue, specs["soft_breath"])
    n = int(sr * dur)
    noise = rng.standard_normal(n)
    b, a = signal.butter(2, [lo / (sr * 0.5), min(0.95, hi / (sr * 0.5))], btype="bandpass")
    shaped = signal.lfilter(b, a, noise)
    t = np.linspace(0.0, 1.0, n)
    if cue in ("inhale", "gasp"):
        env = np.sin(math.pi * (t ** 0.72)) ** 1.4
    elif cue == "sigh":
        env = np.sin(math.pi * (t ** 0.45)) * np.exp(-1.5 * t)
    else:
        env = np.sin(math.pi * t) ** 1.6
    out = shaped * env
    peak = float(np.max(np.abs(out))) + 1e-8
    return (out / peak * amp).astype(np.float32)


def generate_ambience(preset: str, n_samples: int, sr: int, seed: int = 77) -> np.ndarray:
    """Generate procedural stereo ambience beds with zero external audio files."""
    if preset == "none" or n_samples <= 0:
        return np.zeros((n_samples, 2), dtype=np.float32)
    rng = np.random.default_rng(seed)

    def _pink(length: int) -> np.ndarray:
        w = rng.standard_normal(length)
        b = [0.049922035, -0.095993537, 0.050612699, -0.004408786]
        a = [1.0, -2.494956002, 2.017265875, -0.522189400]
        return signal.lfilter(b, a, w)

    if preset == "warm_room":
        l = _pink(n_samples)
        r = _pink(n_samples)
        sos = signal.butter(2, 340.0 / (sr * 0.5), btype="lowpass", output="sos")
        bed = np.stack([signal.sosfiltfilt(sos, l), signal.sosfiltfilt(sos, r)], axis=1)
        bed = bed / (np.std(bed) + 1e-8) * 0.10
    elif preset == "rain":
        l = _pink(n_samples)
        r = _pink(n_samples)
        sos = signal.butter(2, [380.0 / (sr * 0.5), min(0.95, 5800.0 / (sr * 0.5))], btype="bandpass", output="sos")
        bed = np.stack([signal.sosfiltfilt(sos, l), signal.sosfiltfilt(sos, r)], axis=1)
        t = np.linspace(0, n_samples / sr, n_samples)
        mod = 0.85 + 0.15 * np.sin(2.0 * math.pi * 0.18 * t)
        bed = (bed * mod[:, None]) / (np.std(bed) + 1e-8) * 0.14
    elif preset == "vinyl":
        l = _pink(n_samples)
        r = _pink(n_samples)
        sos = signal.butter(2, 1600.0 / (sr * 0.5), btype="lowpass", output="sos")
        bed = np.stack([signal.sosfiltfilt(sos, l), signal.sosfiltfilt(sos, r)], axis=1) * 0.08
        # Gentle sparse crackle pops
        pop_idx = rng.choice(n_samples, size=max(1, int(n_samples / sr * 5.5)), replace=False)
        bed[pop_idx, 0] += rng.uniform(0.08, 0.25, size=len(pop_idx))
        bed[pop_idx, 1] += rng.uniform(0.05, 0.22, size=len(pop_idx))
        bed = bed / (np.max(np.abs(bed)) + 1e-8) * 0.28
    elif preset == "cinematic_drone":
        t = np.arange(n_samples, dtype=np.float64) / float(sr)
        # Warm detuned fifth pad (A1=55Hz, E2=82.4Hz, A2=110Hz) with slow breathing swell
        lfo = 0.72 + 0.28 * np.sin(2.0 * math.pi * 0.09 * t)
        l = (
            0.48 * np.sin(2.0 * math.pi * 55.0 * t)
            + 0.30 * np.sin(2.0 * math.pi * 82.41 * t + 0.2)
            + 0.20 * np.sin(2.0 * math.pi * 110.2 * t + 0.8)
            + 0.10 * _pink(n_samples) * 0.4
        ) * lfo
        r = (
            0.48 * np.sin(2.0 * math.pi * 55.08 * t + 0.4)
            + 0.30 * np.sin(2.0 * math.pi * 82.32 * t + 1.1)
            + 0.20 * np.sin(2.0 * math.pi * 109.8 * t + 0.3)
            + 0.10 * _pink(n_samples) * 0.4
        ) * lfo
        sos = signal.butter(2, 420.0 / (sr * 0.5), btype="lowpass", output="sos")
        bed = np.stack([signal.sosfiltfilt(sos, l), signal.sosfiltfilt(sos, r)], axis=1)
        bed = bed / (np.std(bed) + 1e-8) * 0.18
    elif preset == "wind":
        l = _pink(n_samples)
        r = _pink(n_samples)
        t = np.arange(n_samples, dtype=np.float64) / float(sr)
        gust = 0.45 + 0.55 * (0.5 + 0.5 * np.sin(2.0 * math.pi * 0.14 * t + 0.5)) ** 1.8
        sos = signal.butter(2, [180.0 / (sr * 0.5), 1100.0 / (sr * 0.5)], btype="bandpass", output="sos")
        bed = np.stack([signal.sosfiltfilt(sos, l), signal.sosfiltfilt(sos, r)], axis=1) * gust[:, None]
        bed = bed / (np.std(bed) + 1e-8) * 0.14
    elif preset == "cafe_hum":
        l = _pink(n_samples)
        r = _pink(n_samples)
        sos = signal.butter(2, [140.0 / (sr * 0.5), 980.0 / (sr * 0.5)], btype="bandpass", output="sos")
        bed = np.stack([signal.sosfiltfilt(sos, l), signal.sosfiltfilt(sos, r)], axis=1)
        t = np.arange(n_samples, dtype=np.float64) / float(sr)
        murmur = 0.78 + 0.22 * np.sin(2.0 * math.pi * 0.45 * t) * np.sin(2.0 * math.pi * 1.15 * t)
        bed = (bed * murmur[:, None]) / (np.std(bed) + 1e-8) * 0.12
    else:
        return np.zeros((n_samples, 2), dtype=np.float32)

    return np.ascontiguousarray(np.clip(bed, -1.0, 1.0), dtype=np.float32)


def mix_ambience_with_ducking(
    speech: np.ndarray,
    ambience: np.ndarray,
    sr: int,
    volume_db: float = -24.0,
    ducking_db: float = -6.0,
    fade_in_ms: int = 800,
    fade_out_ms: int = 1500,
) -> np.ndarray:
    """Mix stereo ambience bed beneath speech with smooth sidechain ducking."""
    n = len(speech)
    if len(ambience) < n:
        reps = int(math.ceil(n / max(1, len(ambience))))
        amb = np.tile(ambience, (reps, 1))[:n].copy()
    else:
        amb = ambience[:n].copy()

    # Smooth fade in/out on ambience
    fi = min(n // 2, int(sr * fade_in_ms / 1000.0))
    fo = min(n // 2, int(sr * fade_out_ms / 1000.0))
    if fi > 1:
        amb[:fi] *= np.linspace(0.0, 1.0, fi, dtype=np.float32)[:, None]
    if fo > 1:
        amb[-fo:] *= np.linspace(1.0, 0.0, fo, dtype=np.float32)[:, None]

    # Sidechain envelope from speech
    mono = np.mean(np.abs(speech), axis=1) if speech.ndim == 2 else np.abs(speech)
    win = max(1, int(sr * 0.18))
    env = np.convolve(mono, np.ones(win) / win, mode="same")
    speech_active = np.clip((env - 0.015) / 0.055, 0.0, 1.0).astype(np.float32)

    base_gain = db_to_lin(volume_db)
    duck_lin = db_to_lin(ducking_db)
    gain_curve = base_gain * (1.0 - speech_active * (1.0 - duck_lin))
    return (speech + amb * gain_curve[:, None]).astype(np.float32)


def master_audio(
    audio: np.ndarray,
    sr: int,
    target_lufs: float = -16.0,
    true_peak_db: float = -1.0,
    normalize_loudness: bool = True,
    master_eq: bool = True,
    de_ess: bool = True,
) -> tuple[np.ndarray, dict[str, float]]:
    """Final studio mastering: gentle master EQ, de-ess, EBU R128 loudness norm & true-peak limiter."""
    y = audio.astype(np.float32)
    if y.ndim == 1:
        y = np.stack([y, y], axis=1)

    if master_eq:
        y[:, 0] = apply_eq(y[:, 0], sr, "flat", warmth=0.08, brightness=0.10)
        y[:, 1] = apply_eq(y[:, 1], sr, "flat", warmth=0.08, brightness=0.10)
    if de_ess:
        y[:, 0] = apply_de_esser(y[:, 0], sr, amount=0.32)
        y[:, 1] = apply_de_esser(y[:, 1], sr, amount=0.32)

    if normalize_loudness and shutil.which("ffmpeg"):
        with tempfile.TemporaryDirectory(prefix="voxforge_master_") as tmpdir:
            in_p = os.path.join(tmpdir, "in.wav")
            out_p = os.path.join(tmpdir, "out.wav")
            sf.write(in_p, y, sr, subtype="FLOAT")
            filt = f"loudnorm=I={target_lufs:.1f}:TP={true_peak_db:.1f}:LRA=11"
            proc = subprocess.run(
                ["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-i", in_p, "-af", filt, "-ar", str(sr), out_p],
                capture_output=True,
                text=True,
                timeout=90,
            )
            if proc.returncode == 0 and os.path.exists(out_p):
                norm_y, _ = sf.read(out_p, dtype="float32", always_2d=True)
                y = norm_y

    # Safety soft limiter so true peak never clips
    ceiling = db_to_lin(true_peak_db)
    peak = float(np.max(np.abs(y))) if len(y) else 0.0
    if peak > ceiling and peak > 1e-8:
        y = y * (ceiling / peak)

    rms = float(np.sqrt(np.mean(y ** 2))) if len(y) else 0.0
    final_peak = float(np.max(np.abs(y))) if len(y) else 0.0
    stats = {
        "duration_s": round(len(y) / float(sr), 3),
        "sample_rate": float(sr),
        "channels": float(y.shape[1]),
        "peak_db": round(lin_to_db(final_peak), 2),
        "rms_db": round(lin_to_db(rms), 2),
        "approx_lufs": round(lin_to_db(rms) - 0.69, 2),
    }
    return np.ascontiguousarray(y, dtype=np.float32), stats


def compute_waveform_peaks(audio: np.ndarray, bars: int = 160) -> list[float]:
    """Compute normalized amplitude envelope peaks for UI waveform rendering."""
    if len(audio) == 0:
        return [0.0] * bars
    mono = np.mean(np.abs(audio), axis=1) if audio.ndim == 2 else np.abs(audio)
    chunks = np.array_split(mono, bars)
    peaks = [float(np.max(c)) if len(c) else 0.0 for c in chunks]
    max_p = max(peaks) if peaks else 1.0
    if max_p < 1e-6:
        return [0.0] * bars
    return [round(p / max_p, 4) for p in peaks]


@dataclass
class ResolvedExpressionParams:
    preset_name: str
    pitch_shift_st: float
    formant_shift_st: float
    speed: float
    pitch_contour: str
    pitch_range_st: float
    speed_contour: str
    volume_db: float
    warmth: float
    brightness: float
    compression: float
    breathiness: float
    grit: float
    tremolo: float
    whisper: bool
    reverb: str
    reverb_mix: float
    eq_profile: str
    telephone: bool
    radio: bool
    pan: float


def resolve_segment_dsp_params(
    preset: ExpressionPreset,
    intensity: float,
    cast_pitch_st: float,
    cast_formant_st: float,
    cast_speed: float,
    cast_eq: str,
    cast_reverb: str,
    cast_pan: float,
    seg_pitch_st: float,
    seg_formant_st: float,
    seg_speed: float,
    seg_pitch_contour: str,
    seg_pitch_range_st: float | None,
    seg_speed_contour: str | None,
    seg_volume_db: float,
    overrides: Any | None,
    effects: Any | None,
    text: str,
) -> ResolvedExpressionParams:
    """Combine preset (scaled by intensity), cast baseline, segment controls, and overrides."""
    scale = float(np.clip(intensity, 0.0, 1.5))

    def _ov(attr: str, default: Any) -> Any:
        if overrides is not None and getattr(overrides, attr, None) is not None:
            return getattr(overrides, attr)
        return default

    p_shift = _ov("pitch_shift_semitones", preset.pitch_shift_semitones * scale)
    f_shift = _ov("formant_shift_semitones", preset.formant_shift_semitones * scale)
    p_speed = _ov("speed", 1.0 + (preset.speed - 1.0) * scale)
    p_contour = _ov("pitch_contour", preset.pitch_contour)
    p_range = _ov("pitch_range_semitones", preset.pitch_range_semitones * scale)
    s_contour = _ov("speed_contour", preset.speed_contour)
    vol_db = _ov("volume_db", preset.volume_db * scale)
    warmth = _ov("warmth", preset.warmth * min(scale, 1.25))
    bright = _ov("brightness", preset.brightness * min(scale, 1.25))
    comp = _ov("compression", preset.compression)
    breath = _ov("breathiness", preset.breathiness * min(scale, 1.2))
    grit = _ov("grit", preset.grit * min(scale, 1.3))
    tremolo = _ov("tremolo", preset.tremolo * min(scale, 1.3))
    whisper = _ov("whisper", preset.whisper if scale >= 0.3 else False)
    reverb = _ov("reverb", preset.reverb or cast_reverb)
    reverb_mix = _ov("reverb_mix", preset.reverb_mix)

    eq_profile = cast_eq or "studio"
    telephone = False
    radio = False
    pan = cast_pan

    if effects is not None:
        if effects.reverb is not None:
            reverb = effects.reverb
        if effects.reverb_mix is not None:
            reverb_mix = effects.reverb_mix
        if effects.eq is not None:
            eq_profile = effects.eq
        if effects.warmth is not None:
            warmth = effects.warmth
        if effects.brightness is not None:
            bright = effects.brightness
        if effects.breathiness is not None:
            breath = effects.breathiness
        if effects.grit is not None:
            grit = effects.grit
        if effects.tremolo is not None:
            tremolo = effects.tremolo
        if effects.whisper is not None:
            whisper = effects.whisper
        telephone = bool(effects.telephone)
        radio = bool(effects.radio)
        if abs(effects.pan) > 0.001:
            pan = effects.pan

    final_contour = detect_auto_contour(text, p_contour) if seg_pitch_contour == "auto" else seg_pitch_contour
    final_speed_contour = seg_speed_contour if seg_speed_contour else s_contour
    final_pitch_range = seg_pitch_range_st if seg_pitch_range_st is not None else p_range

    total_pitch = float(np.clip(cast_pitch_st + p_shift + seg_pitch_st, -12.0, 12.0))
    total_formant = float(np.clip(cast_formant_st + f_shift + seg_formant_st, -6.0, 6.0))
    total_speed = float(np.clip(cast_speed * p_speed * seg_speed, 0.45, 2.5))

    return ResolvedExpressionParams(
        preset_name=preset.name,
        pitch_shift_st=round(total_pitch, 3),
        formant_shift_st=round(total_formant, 3),
        speed=round(total_speed, 4),
        pitch_contour=final_contour,
        pitch_range_st=round(float(np.clip(final_pitch_range, 0.0, 6.0)), 3),
        speed_contour=final_speed_contour,
        volume_db=round(float(np.clip(vol_db + seg_volume_db, -24.0, 12.0)), 2),
        warmth=float(np.clip(warmth, -1.0, 1.0)),
        brightness=float(np.clip(bright, -1.0, 1.0)),
        compression=float(np.clip(comp, 0.0, 1.0)),
        breathiness=float(np.clip(breath, 0.0, 1.0)),
        grit=float(np.clip(grit, 0.0, 1.0)),
        tremolo=float(np.clip(tremolo, 0.0, 1.0)),
        whisper=bool(whisper),
        reverb=reverb,
        reverb_mix=float(np.clip(reverb_mix, 0.0, 0.85)),
        eq_profile=eq_profile,
        telephone=telephone,
        radio=radio,
        pan=float(np.clip(pan, -1.0, 1.0)),
    )


def export_audio_file(audio: np.ndarray, sr: int, output_path: str, fmt: str = "wav", bitrate: str = "256k") -> None:
    """Export final float32 stereo/mono audio to wav, flac, mp3, or ogg."""
    fmt_low = fmt.lower().lstrip(".")
    os.makedirs(os.path.dirname(os.path.abspath(output_path)), exist_ok=True)
    if fmt_low == "wav":
        sf.write(output_path, audio, sr, subtype="PCM_24")
        return
    if fmt_low == "flac":
        sf.write(output_path, audio, sr, format="FLAC", subtype="PCM_24")
        return
    # Encode MP3 / OGG via ffmpeg for highest quality
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
        tmp_wav = tmp.name
    try:
        sf.write(tmp_wav, audio, sr, subtype="FLOAT")
        cmd = ["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-i", tmp_wav]
        if fmt_low == "mp3":
            cmd.extend(["-c:a", "libmp3lame", "-b:a", bitrate])
        elif fmt_low == "ogg":
            cmd.extend(["-c:a", "libvorbis", "-b:a", bitrate])
        cmd.append(output_path)
        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=90)
        if proc.returncode != 0:
            raise RuntimeError(f"ffmpeg export to {fmt_low} failed: {proc.stderr.strip()}")
    finally:
        if os.path.exists(tmp_wav):
            try:
                os.unlink(tmp_wav)
            except OSError:
                pass
