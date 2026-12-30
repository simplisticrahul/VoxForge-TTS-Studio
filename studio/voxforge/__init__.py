"""VoxForge: Universal JSON-driven expressive TTS audio generator."""

from .renderer import RenderOutput, render_script, render_single_segment_preview
from .schema import NarrationScript, export_json_schema, repair_and_parse_script

__all__ = [
    "NarrationScript",
    "RenderOutput",
    "export_json_schema",
    "render_script",
    "render_single_segment_preview",
    "repair_and_parse_script",
]
__version__ = "1.0.0"
