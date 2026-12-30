# VoxForge Android — Expressive JSON-Driven TTS Studio

Native Kotlin + Jetpack Compose Android app for generating high-quality, expressive narration audio from JSON prompts produced by any LLM (ChatGPT, Claude, Gemini, Llama, etc.).

## Features
- **Works Offline with ANY Installed Android TTS Engine** (Google Speech Services, Samsung TTS, eSpeak-NG, Sherpa-ONNX, RHVoice, etc.) via `android.speech.tts.TextToSpeech` + `<queries>` engine discovery.
- **Direct Cloud & Custom Engine Adapters** — OpenAI (`gpt-4o-mini-tts` w/ native `instructions` or compatible Base URL), ElevenLabs (`pcm_24000`), Azure AI Speech (SSML `<mstts:express-as>`), Google Cloud TTS, Universal Custom HTTP REST, plus optional **Remote VoxForge Python Server** rendering (Kokoro-82M voice blending + Edge Neural 309 voices + Rubberband R3!).
- **Pure-Kotlin Studio DSP Expression Engine** (`VoxForgeDsp.kt`, zero NDK needed):
  - 18 vocal expression presets scaled by `intensity` (`0.0`–`1.5`).
  - WSOLA phase-coherent time stretching (`0.45x`–`2.5x`) + independent pitch shifting (`-12` to `+12` st) + dynamic pitch contours (`auto`, `rising`, `falling`, `question`, `exclamation`, `wave`, `dramatic_arc`, `tense_rise`, `soothing_fall`).
  - Whisper / breathiness transform, grit saturation, emotional tremolo, EQ warmth/brightness, soft-knee compressor, telephone & radio FX, stereo algorithmic reverb, constant-power panning, synthesized breath/sigh/gasp cues, and procedural ambience beds (`warm_room`, `rain`, `vinyl`, `cinematic_drone`, `wind`, `cafe_hum`) with sidechain ducking.
- **Forgiving LLM JSON Auto-Repair** — strips markdown fences, smart quotes, comments, trailing commas, and converts shorthand keys/units (`emotion`, `rate: "115%"`, `pitch: "+12%"`).
- **Built-in LLM Prompt Builder, Waveform Player & Share Sheet** — copy prompts for any AI, audition single lines, scrub waveforms, and share mastered Stereo **WAV** + synced **SRT** subtitles via Android `FileProvider`.

## Build APK & Run Tests

```bash
cd /home/antigravity/voxforge-android
gradle testDebugUnitTest assembleDebug
```

Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`
