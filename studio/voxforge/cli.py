"""Command-line interface for VoxForge TTS Studio."""

from __future__ import annotations

import json
import sys
from pathlib import Path

import click

from .engines import get_registry
from .expressions import list_expressions
from .llm_prompt import build_llm_prompt
from .renderer import render_script
from .schema import export_json_schema, repair_and_parse_script


@click.group()
def main() -> None:
    """VoxForge: Universal JSON-driven expressive TTS audio generator."""


@main.command()
@click.argument("input_json", type=click.Path(exists=True, path_type=Path))
@click.option("-o", "--output-dir", type=click.Path(path_type=Path), default=Path("outputs"), help="Directory to write rendered audio, subtitles & manifest.")
@click.option("--job-id", type=str, default=None, help="Optional custom output folder name.")
def render(input_json: Path, output_dir: Path, job_id: str | None) -> None:
    """Render an LLM-generated JSON narration script to mastered audio."""
    raw = input_json.read_text(encoding="utf-8")

    def _progress(i: int, total: int, msg: str) -> None:
        click.echo(f"  [{i}/{total}] {msg}")

    click.echo(f"Rendering {input_json}...")
    res = render_script(raw, output_dir=output_dir, job_id=job_id, progress_cb=_progress)
    click.echo(f"\nDone in {res.render_time_s:.2f}s!")
    click.echo(f"  Audio:    {res.output_path}")
    if res.srt_path:
        click.echo(f"  SRT:      {res.srt_path}")
    if res.vtt_path:
        click.echo(f"  VTT:      {res.vtt_path}")
    click.echo(f"  Duration: {res.stats['duration_s']:.2f}s | Peak: {res.stats['peak_db']} dB | Approx LUFS: {res.stats['approx_lufs']}")
    if res.warnings:
        click.echo(f"  Warnings ({len(res.warnings)}):")
        for w in res.warnings[:8]:
            click.echo(f"    - {w}")


@main.command()
@click.argument("input_json", type=click.Path(exists=True, path_type=Path))
@click.option("--write-repaired", type=click.Path(path_type=Path), default=None, help="Write normalized JSON to this file.")
def validate(input_json: Path, write_repaired: Path | None) -> None:
    """Validate and auto-repair a JSON narration script."""
    raw = input_json.read_text(encoding="utf-8")
    try:
        script, warnings = repair_and_parse_script(raw)
    except Exception as exc:
        click.echo(f"INVALID: {exc}", err=True)
        sys.exit(1)
    click.echo(f"VALID: '{script.title}' ({len(script.segments)} segments, {len(script.cast)} cast voices)")
    for w in warnings:
        click.echo(f"  [repair] {w}")
    if write_repaired:
        write_repaired.write_text(json.dumps(script.model_dump(), indent=2), encoding="utf-8")
        click.echo(f"Wrote normalized JSON to {write_repaired}")


@main.command()
@click.option("--engine", default="all", help="Filter voices by engine ID.")
@click.option("--language", default=None, help="Filter voices by language code (e.g. en, hi).")
def voices(engine: str, language: str | None) -> None:
    """List available TTS voices."""
    vs = get_registry().list_voices(engine_id=engine, language=language)
    for v in vs:
        click.echo(f"{v.engine:10s}  {v.id:34s}  {v.language:8s}  {v.gender:8s}  {v.description}")
    click.echo(f"\nTotal: {len(vs)} voices")


@main.command()
def engines() -> None:
    """Show all supported TTS engines and their readiness status."""
    for e in get_registry().list_engines():
        mark = "READY" if e["available"] else "SETUP"
        click.echo(f"[{mark}] {e['id']:12s}  {e['name']}  —  {e['status']}")


@main.command()
def expressions() -> None:
    """List all built-in expressive vocal presets."""
    for p in list_expressions():
        click.echo(f"{p['name']:15s}  pitch={p['pitch_shift_semitones']:+.2f}st  speed={p['speed']:.2f}x  contour={p['pitch_contour']:14s}  {p['description']}")


@main.command()
@click.option("--topic", default="", help="Topic or story idea to include.")
@click.option("--style", default="cinematic audiobook", help="Genre/style.")
@click.option("--speakers", default=2, type=int, help="Number of speakers.")
@click.option("--engine", default="kokoro", help="Preferred TTS engine.")
@click.option("--language", default="en-US", help="Target language.")
@click.option("--duration", default="60 seconds", help="Target duration hint.")
def prompt(topic: str, style: str, speakers: int, engine: str, language: str, duration: str) -> None:
    """Print a ready-to-paste system prompt for any LLM."""
    data = build_llm_prompt(
        topic=topic,
        style=style,
        speakers=speakers,
        target_engine=engine,
        language=language,
        duration_hint=duration,
    )
    click.echo(data["prompt"])


@main.command()
@click.option("-o", "--out", type=click.Path(path_type=Path), default=None, help="Output schema JSON file path.")
def schema(out: Path | None) -> None:
    """Export canonical JSON Schema (Draft 2020-12) for structured LLM outputs."""
    payload = json.dumps(export_json_schema(), indent=2)
    if out:
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(payload, encoding="utf-8")
        click.echo(f"Exported schema to {out}")
    else:
        click.echo(payload)


@main.command()
@click.option("--host", default="127.0.0.1", show_default=True)
@click.option("--port", default=8765, type=int, show_default=True)
def serve(host: str, port: int) -> None:
    """Launch the VoxForge Web Studio server."""
    import uvicorn
    click.echo(f"Starting VoxForge TTS Studio at http://{host}:{port}")
    uvicorn.run("voxforge.server:app", host=host, port=port, reload=False)
