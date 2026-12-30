"""Tests for VoxForge narration JSON schema, LLM output auto-repair, and expression resolution."""

from __future__ import annotations

import pytest

from voxforge.expressions import EXPRESSION_PRESETS, resolve_expression
from voxforge.schema import export_json_schema, repair_and_parse_script


def test_repair_markdown_fenced_messy_llm_json() -> None:
    raw = """
    Here is your narration script!
    ```json
    {
      “title”: “Storm Signal”,
      // trailing comment and aliases
      "characters": {
        "host": "af_heart",
      },
      "narration": [
        {
          "character": "host",
          "content": "Wait a second!",
          "emotion": "thrilled",
          "pitch": "+12%",
          "rate": "115%",
          "pause_after": 0.6,
          "effects": ["room", "radio"],
        },
        "And suddenly, silence fell.",
      ],
    }
    ```
    Hope that helps!
    """
    script, warnings = repair_and_parse_script(raw)
    assert script.title == "Storm Signal"
    assert "host" in script.cast
    assert len(script.segments) == 2
    assert script.segments[0].speaker == "host"
    assert script.segments[0].expression == "excited"  # alias 'thrilled'
    assert script.segments[0].pitch_shift_semitones > 1.5
    assert script.segments[0].speed == pytest.approx(1.15, abs=0.01)
    assert script.segments[0].pause_after_ms == 600
    assert script.segments[0].effects.reverb == "room"
    assert script.segments[0].effects.radio is True
    assert script.segments[1].text == "And suddenly, silence fell."
    assert len(warnings) >= 5


def test_pitch_and_speed_notation_parsing() -> None:
    script, _ = repair_and_parse_script(
        {
            "title": "Notations",
            "segments": [
                {"text": "Deep voice.", "pitch": "deep", "rate": "slow"},
                {"text": "Shift st.", "pitch": "-2.5st", "speed": "1.25x"},
                {"text": "Shift Hz.", "pitch": "+40Hz", "pause": "450ms"},
            ],
        }
    )
    assert script.segments[0].pitch_shift_semitones == pytest.approx(-2.5)
    assert script.segments[0].speed == pytest.approx(0.85)
    assert script.segments[1].pitch_shift_semitones == pytest.approx(-2.5)
    assert script.segments[1].speed == pytest.approx(1.25)
    assert script.segments[2].pitch_shift_semitones > 3.0
    assert script.segments[2].pause_after_ms == 450


def test_all_expression_presets_and_aliases() -> None:
    assert len(EXPRESSION_PRESETS) >= 16
    preset, warn = resolve_expression("melancholic")
    assert preset.name == "sad" and warn is None
    fallback, warn2 = resolve_expression("nonexistent_mood_xyz")
    assert fallback.name == "neutral" and warn2 is not None


def test_schema_export() -> None:
    schema = export_json_schema()
    assert schema["title"] == "NarrationScript"
    assert "segments" in schema["properties"]
    assert "cast" in schema["properties"]
    assert "ambience" in schema["properties"]
    assert "mastering" in schema["properties"]
