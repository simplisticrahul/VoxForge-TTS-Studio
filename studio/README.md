# VoxForge — Universal JSON-Driven Expressive TTS Studio

VoxForge is a high-quality, multi-engine text-to-speech audio generator where **any LLM** (ChatGPT, Claude, Gemini, Llama, DeepSeek, etc.) can direct full multi-character narrations—complete with **expressions, pitch shifts, formant shifts, dynamic pitch/speed contours, whispers, breath cues, stereo panning, acoustic spaces, procedural ambience beds, and broadcast mastering**—from a single JSON prompt.

## Highlights

- **Works with ANY TTS Engine** (10 pluggable adapters):
  - **Kokoro-82M v1.0 (Local Neural, ready out-of-the-box)** — 54 studio-grade 24 kHz voices across 9 languages (including English US/UK, Hindi, Japanese, French, Spanish, Italian, Portuguese, Mandarin) plus **neural voice blending** (`"0.65*bm_george+0.35*am_fenrir"`).
  - **Edge Neural TTS (309 Voices)** — Microsoft neural voices spanning 70+ languages (`en-US`, `en-IN`, `hi-IN`, etc.).
  - **eSpeak-NG (Offline Fallback)** — guaranteed offline formant synthesizer.
  - **Piper ONNX (Local)** — drop `.onnx` voice models into `models/piper/`.
  - **OpenAI TTS / Compatible API** — `gpt-4o-mini-tts` (native acting `instructions`), `tts-1-hd`, or any local OpenAI-compatible server via `OPENAI_BASE_URL` (Kokoro-FastAPI, LocalAI, AllTalk, vLLM).
  - **ElevenLabs API** — native `stability`, `style`, and `speed` mapped from expressions.
  - **Azure AI Speech** — native SSML `<mstts:express-as style="..." styledegree="...">`.
  - **Google Cloud TTS** — Chirp / Journey / Neural2 / WaveNet.
  - **Chatterbox / XTTS-v2 / F5-TTS / Bark Server** — via `CHATTERBOX_URL` / `LOCAL_TTS_URL`.
  - **Universal Custom HTTP REST TTS** — plug in *any* REST TTS endpoint using a JSON template (`{text}`, `{voice}`, `{speed}`, `{pitch_semitones}`, `{expression}`, `{direction}`, `{language}`).
- **Expression on ANY Voice (Even Neutral TTS!)**:
  - 18 finely tuned presets (`neutral`, `storyteller`, `happy`, `excited`, `sad`, `angry`, `calm`, `whisper`, `dramatic`, `suspenseful`, `fearful`, `authoritative`, `sarcastic`, `tender`, `urgent`, `broadcast`, `robotic`, `inquisitive`) scaled by `intensity` (`0.0`–`1.5`).
  - **Rubberband Library v3 (R3 Finer Engine, `-3 -F`)**: formant-preserving pitch shifting (`-12` to `+12` st), **independent formant shifting** (`-6` to `+6` st for age/character voice sculpting), speed/time stretching (`0.45x` to `2.5x`), sample-accurate **dynamic pitch contours** (`--pitchmap`: `rising`, `falling`, `question`, `exclamation`, `wave`, `dramatic_arc`, `tense_rise`, `soothing_fall`, `auto`), and **dynamic speed contours** (`--timemap`: `accelerate`, `decelerate`, `dramatic_slow_end`).
  - **Vocal textures & cues**: aspirated **whisper / breathiness** conversion, **grit** saturation, emotional **tremolo/quiver**, inline `[pause:400]` tags, `*emphasis*` swells, synthesized **breath/sigh/gasp** cues, **telephone** & **radio** FX, **stereo algorithmic reverb**, constant-power **stereo panning**, and procedural **ambience beds** (`warm_room`, `rain`, `vinyl`, `cinematic_drone`, `wind`, `cafe_hum`) with **sidechain ducking**.
  - **Mastering**: EBU R128 loudness normalization (`ffmpeg loudnorm`), gentle de-essing, master EQ, true-peak ceiling, lossless **WAV (24-bit) / FLAC / MP3 / OGG** export, plus frame-accurate **SRT & VTT subtitles** and JSON manifest.
- **Forgiving LLM JSON Auto-Repair**:
  - Accepts markdown-fenced responses (` ```json ... ``` `), leading/trailing prose, smart quotes, `//` comments, trailing commas, and common shorthand aliases (`narration` → `segments`, `emotion` → `expression`, `rate` → `speed`, `pitch: "+12%"` / `"deep"` / `"-2st"` → semitones).
- **Web Studio UI + CLI + REST API**:
  - Split-pane console with bidirectional JSON editor & visual Segment Timeline, single-line auditioning, interactive canvas waveform player, built-in LLM Prompt Generator, Engine/Voice manager, and Render History.

## Quick Start

```bash
cd /home/antigravity/voxforge

# Check installed engines & voices
python3 -m voxforge engines
python3 -m voxforge voices --engine kokoro

# Generate a tailored copy-paste prompt for ChatGPT, Claude, Gemini, etc.
python3 -m voxforge prompt --topic "A 45s sci-fi thriller opening" --style "cinematic audiobook" --speakers 2

# Validate & auto-repair any LLM JSON response
python3 -m voxforge validate examples/dramatic_audiobook.json

# Render a JSON script to mastered stereo WAV + SRT + VTT + manifest
python3 -m voxforge render examples/dramatic_audiobook.json -o outputs

# Launch the interactive Web Studio UI
python3 -m voxforge serve --port 8765
```

## Example JSON Structure

See ready-to-render scripts in [`examples/`](examples/):
- `examples/dramatic_audiobook.json` — multi-character thriller with voice blending, whisper, shortwave radio FX, breath cues, and rain ducking
- `examples/showcase_expressions.json` — 7 distinct emotions applied to the exact same single TTS voice
- `examples/podcast_dialogue.json` — two-host stereo podcast with left/right panning and warm room tone
- `examples/multilingual_mix.json` — English + Hindi neural narration

Canonical JSON Schema (Draft 2020-12) is exported to [`schemas/narration.schema.json`](schemas/narration.schema.json) and a reusable prompt is saved in [`schemas/llm_system_prompt.md`](schemas/llm_system_prompt.md).

## Running Tests

```bash
python3 -m pytest -v
```
