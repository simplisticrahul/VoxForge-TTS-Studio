"""Simple, foolproof LLM prompt generator for VoxForge (works with ANY AI)."""

from __future__ import annotations

from typing import Any

from .engines import EngineRegistry, get_registry
from .expressions import EXPRESSION_PRESETS


def build_llm_prompt(
    topic: str = "",
    style: str = "story",
    speakers: int = 2,
    target_engine: str = "kokoro",
    duration_hint: str = "30 seconds",
    language: str = "English",
    include_ambience: bool = True,
    registry: EngineRegistry | None = None,
) -> dict[str, Any]:
    """Generate a short, clean prompt that any LLM turns into valid VoxForge JSON."""
    idea = topic.strip() or "[WRITE YOUR IDEA HERE]"
    bg_rule = '"background": none, rain, room, drone, or wind' if include_ambience else '"background": "none"'

    prompt = f"""Write a {style} script in {language} (~{duration_hint}) with {speakers} voice(s).
Reply with ONLY valid JSON in this exact simple format (no extra text):

{{
  "title": "Short title",
  "background": "{"rain" if include_ambience else "none"}",
  "lines": [
    {{ "voice": "Narrator", "mood": "dramatic", "text": "Your first line here." }},
    {{ "voice": "Alex", "mood": "happy", "text": "A second line!", "pitch": 1, "speed": 1.05 }}
  ]
}}

Rules:
- {bg_rule}
- "mood": neutral, story, happy, excited, sad, angry, calm, whisper, dramatic, scared, serious, warm
- "pitch" (optional): -4 to +4 (negative = deeper, positive = higher)
- "speed" (optional): 0.8 to 1.25 (default 1.0)
- "pause" (optional): silence after line in ms (e.g. 400)
- "fx" (optional): none, room, hall, phone, radio, or breath

Topic: {idea}"""

    reg = registry or get_registry()
    voices = reg.list_voices(engine_id=target_engine if target_engine != "auto" else None)
    return {
        "prompt": prompt,
        "recommended_voices": [v.id for v in voices[:10]],
        "expressions": list(EXPRESSION_PRESETS.keys()),
    }
