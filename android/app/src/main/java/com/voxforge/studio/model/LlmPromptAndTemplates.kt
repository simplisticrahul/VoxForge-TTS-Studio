package com.voxforge.studio.model

object LlmPromptBuilder {
    fun build(
        topic: String,
        style: String = "Story",
        length: String = "Short (20–30 sec)",
        language: String = "English",
        speakers: Int = 2,
    ): String {
        val idea = if (topic.isBlank()) "[WRITE YOUR IDEA HERE]" else topic.trim()
        val lineCount = when {
            length.startsWith("Long") -> "8 to 12"
            length.startsWith("Medium") -> "5 to 7"
            else -> "3 to 5"
        }
        return """
Write a $style script in $language with $speakers voice(s) and $lineCount short spoken lines.
Reply with ONLY valid JSON in this exact simple format (no extra text):

{
  "title": "Short title",
  "background": "none",
  "lines": [
    { "voice": "Narrator", "mood": "dramatic", "text": "Your first line here." },
    { "voice": "Alex", "mood": "happy", "text": "A second line!", "pitch": 1, "speed": 1.05 }
  ]
}

Rules:
- "background": none, rain, room, drone, or wind
- "mood": neutral, story, happy, excited, sad, angry, calm, whisper, dramatic, scared, serious, warm
- "pitch" (optional): -4 to +4 (negative = deeper, positive = higher)
- "speed" (optional): 0.8 to 1.25 (default 1.0)
- "pause" (optional): silence after line in ms (e.g. 400)
- "fx" (optional): none, room, hall, phone, radio, or breath

Topic: $idea
        """.trimIndent()
    }
}

object SampleTemplates {
    data class Template(val id: String, val title: String, val subtitle: String, val script: NarrationScript)

    val ALL: List<Template> = listOf(
        Template(
            id = "story",
            title = "Mystery Story",
            subtitle = "3 voices + rain",
            script = NarrationScript(
                title = "The Late Call",
                language = "en-US",
                ambience = AmbienceConfig(preset = "rain", volumeDb = -26f, duckingDb = -8f),
                cast = mapOf(
                    "Narrator" to CharacterVoice(name = "Narrator", basePitchShift = -0.8f, baseSpeed = 0.94f, baseExpression = "dramatic"),
                    "Maya" to CharacterVoice(name = "Maya", basePitchShift = 1.5f, baseSpeed = 1.02f, defaultPan = -0.25f),
                    "Caller" to CharacterVoice(name = "Caller", basePitchShift = -1.2f, reverbPreset = "radio", defaultPan = 0.30f),
                ),
                segments = listOf(
                    NarrationSegment(id = "l1", speaker = "Narrator", text = "At midnight, the old radio started glowing again.", expression = "dramatic", intensity = 0.9f, pauseAfterMs = 450, vocalCue = "soft_breath"),
                    NarrationSegment(id = "l2", speaker = "Maya", text = "Wait… did you hear that? Nobody uses this channel.", expression = "suspenseful", intensity = 0.9f, pitchContour = "question", pauseAfterMs = 350),
                    NarrationSegment(id = "l3", speaker = "Caller", text = "Please, lock the front door right now.", expression = "urgent", intensity = 0.95f, effects = SegmentEffects(radio = true, pan = 0.3f), pauseAfterMs = 450),
                    NarrationSegment(id = "l4", speaker = "Maya", text = "Someone is outside in the rain.", expression = "whisper", intensity = 0.95f, effects = SegmentEffects(whisper = true, reverb = "dry")),
                ),
            ),
        ),
        Template(
            id = "moods",
            title = "Mood Demo",
            subtitle = "5 emotions, 1 voice",
            script = NarrationScript(
                title = "One Voice, Five Moods",
                language = "en-US",
                ambience = AmbienceConfig(preset = "none"),
                segments = listOf(
                    NarrationSegment(id = "m1", speaker = "Narrator", text = "Hey! We actually did it, everything works!", expression = "excited", intensity = 1.0f, pauseAfterMs = 450),
                    NarrationSegment(id = "m2", speaker = "Narrator", text = "Lean in close, this is a quiet secret.", expression = "whisper", intensity = 1.0f, effects = SegmentEffects(whisper = true), pauseAfterMs = 450),
                    NarrationSegment(id = "m3", speaker = "Narrator", text = "In the quiet darkness, only one light remained.", expression = "dramatic", intensity = 1.0f, pitchShiftSemitones = -0.8f, pauseAfterMs = 450),
                    NarrationSegment(id = "m4", speaker = "Narrator", text = "I waited all evening, and nobody came back.", expression = "sad", intensity = 0.95f, vocalCue = "sigh", cuePosition = "after", pauseAfterMs = 450),
                    NarrationSegment(id = "m5", speaker = "Narrator", text = "You promised to tell me the truth!", expression = "angry", intensity = 1.0f),
                ),
            ),
        ),
        Template(
            id = "hindi",
            title = "Hindi + English",
            subtitle = "Bilingual calm",
            script = NarrationScript(
                title = "Evening Thoughts",
                language = "en-IN",
                ambience = AmbienceConfig(preset = "warm_room", volumeDb = -28f, duckingDb = -6f),
                cast = mapOf(
                    "Guide" to CharacterVoice(name = "Guide", language = "en-IN", baseExpression = "calm"),
                    "Meera" to CharacterVoice(name = "Meera", language = "hi-IN", basePitchShift = 1.0f, baseExpression = "tender"),
                ),
                segments = listOf(
                    NarrationSegment(id = "h1", speaker = "Guide", text = "Take one slow breath and let the day settle.", expression = "calm", intensity = 0.9f, speed = 0.94f, pauseAfterMs = 500),
                    NarrationSegment(id = "h2", speaker = "Meera", text = "नमस्ते। हर नई सुबह एक नई शुरुआत होती है।", language = "hi-IN", expression = "tender", intensity = 0.9f, speed = 0.95f, pauseAfterMs = 500),
                    NarrationSegment(id = "h3", speaker = "Guide", text = "You are ready for whatever comes next.", expression = "storyteller", intensity = 0.85f),
                ),
            ),
        ),
    )
}
