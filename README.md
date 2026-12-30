# VoxForge TTS Studio

Universal, JSON-driven expressive TTS audio generator with **multi-engine support**, **18 emotional expression presets**, **pitch & formant shifting**, **dynamic pitch/speed contours**, **procedural ambience with sidechain ducking**, and **synced SRT/VTT subtitles** — available as both a **Python + Web Studio** and a **Native Android (Kotlin + Jetpack Compose) app**.

## Releases & Android APK

Download **`VoxForge-Studio-v1.0.0-debug.apk`** from the [GitHub Releases](https://github.com/simplisticrahul/VoxForge-TTS-Studio/releases) page to install directly on Android 7.0+ (`minSdk 24`, `targetSdk 35`).

## Repository Layout

- **[`studio/`](studio/)** — Python backend, FastAPI Web Studio UI, CLI, Rubberband R3 DSP engine, 10 pluggable TTS adapters (`kokoro`, `edge`, `espeak`, `piper`, `openai`, `elevenlabs`, `azure`, `google`, `chatterbox`, `custom_http`), JSON Schema (`studio/schemas/narration.schema.json`), and example scripts.
- **[`android/`](android/)** — Native Kotlin + Jetpack Compose Android app with pure-Kotlin WSOLA pitch/speed/contour DSP, on-device Android `TextToSpeech` discovery (Google, Samsung, eSpeak-NG, Sherpa-ONNX, etc.), cloud/custom HTTP adapters, optional Remote VoxForge Server mode, waveform player, LLM Prompt Builder, and `FileProvider` WAV/SRT Share Sheet.

## Quick Start — Web Studio & CLI (`studio/`)

```bash
cd studio
python3 -m pip install -r requirements.txt
# System audio tools (Ubuntu/Debian):
# sudo apt-get install -y ffmpeg espeak-ng rubberband-cli libsndfile1

# Download Kokoro-82M v1.0 ONNX weights (optional for local offline neural TTS):
mkdir -p models/kokoro
curl -L -o models/kokoro/voices-v1.0.bin https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0/voices-v1.0.bin
curl -L -o models/kokoro/kokoro-v1.0.onnx https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0/kokoro-v1.0.onnx

# Launch Web Studio UI
python3 -m voxforge serve --port 8765

# Or render straight from an LLM-generated JSON file
python3 -m voxforge render examples/dramatic_audiobook.json -o outputs
```

## Quick Start — Android App (`android/`)

```bash
cd android
gradle testDebugUnitTest assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk
```
