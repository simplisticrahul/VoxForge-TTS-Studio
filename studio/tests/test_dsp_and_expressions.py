"""Tests for VoxForge DSP expression transforms, Rubberband R3 prosody, mastering & ambience."""

from __future__ import annotations

import math

import numpy as np

from voxforge.dsp import (
    apply_compressor,
    apply_eq,
    apply_grit,
    apply_rubberband_prosody,
    apply_stereo_pan,
    apply_stereo_reverb,
    apply_telephone_or_radio,
    apply_tremolo,
    apply_whisper_and_breathiness,
    compute_waveform_peaks,
    generate_ambience,
    master_audio,
    mix_ambience_with_ducking,
    synthesize_vocal_cue,
)


def _synth_test_voice(sr: int = 24000, dur: float = 1.2, f0: float = 220.0) -> np.ndarray:
    t = np.arange(int(sr * dur), dtype=np.float32) / sr
    # Harmonic-rich pseudo-vocal waveform with natural amplitude envelope
    sig = (
        0.5 * np.sin(2 * math.pi * f0 * t)
        + 0.28 * np.sin(2 * math.pi * 2 * f0 * t)
        + 0.14 * np.sin(2 * math.pi * 3 * f0 * t)
    )
    env = np.sin(math.pi * t / dur) ** 0.4
    return (sig * env * 0.65).astype(np.float32)


def test_rubberband_pitch_formant_speed_and_contours() -> None:
    sr = 24000
    x = _synth_test_voice(sr=sr, dur=1.2)
    y, warnings = apply_rubberband_prosody(
        x,
        sr,
        pitch_shift_st=3.0,
        formant_shift_st=-1.0,
        speed=1.25,
        pitch_contour="dramatic_arc",
        pitch_range_st=1.5,
        speed_contour="dramatic_slow_end",
    )
    assert not warnings, f"Unexpected warnings: {warnings}"
    assert y.ndim == 1
    assert np.isfinite(y).all()
    assert len(y) > sr * 0.6 and len(y) < sr * 1.4
    assert float(np.max(np.abs(y))) > 0.05


def test_whisper_grit_tremolo_effects() -> None:
    sr = 24000
    x = _synth_test_voice(sr=sr, dur=0.8)
    w = apply_whisper_and_breathiness(x, sr, breathiness=0.85, whisper=True)
    g = apply_grit(x, sr, grit=0.5)
    tr = apply_tremolo(x, sr, tremolo=0.5)
    ph = apply_telephone_or_radio(x, sr, telephone=True)
    eq = apply_eq(x, sr, profile="broadcast", warmth=0.4, brightness=0.3)
    cp = apply_compressor(x, sr, amount=0.6)
    for arr in (w, g, tr, ph, eq, cp):
        assert len(arr) == len(x)
        assert np.isfinite(arr).all()
        assert float(np.max(np.abs(arr))) > 0.05


def test_reverb_pan_ambience_cue_and_mastering() -> None:
    sr = 44100
    x = _synth_test_voice(sr=sr, dur=1.0)
    st = apply_stereo_reverb(x, sr, preset="hall", mix=0.22)
    assert st.shape == (len(x), 2)
    panned = apply_stereo_pan(st, pan=-0.6)
    assert np.mean(np.abs(panned[:, 0])) > np.mean(np.abs(panned[:, 1]))

    cue = synthesize_vocal_cue("sigh", sr)
    assert len(cue) > sr * 0.4

    amb = generate_ambience("cinematic_drone", len(st), sr)
    mixed = mix_ambience_with_ducking(st, amb, sr, volume_db=-24.0, ducking_db=-8.0)
    mastered, stats = master_audio(mixed, sr, target_lufs=-16.0, true_peak_db=-1.0)
    assert mastered.shape[1] == 2
    assert stats["peak_db"] <= -0.95
    assert stats["duration_s"] > 0.9

    peaks = compute_waveform_peaks(mastered, bars=64)
    assert len(peaks) == 64
    assert max(peaks) == 1.0
