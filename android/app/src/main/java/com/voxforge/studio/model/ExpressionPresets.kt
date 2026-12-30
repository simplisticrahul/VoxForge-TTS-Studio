package com.voxforge.studio.model

data class ExpressionPreset(
    val name: String,
    val label: String,
    val description: String,
    val pitchShiftSemitones: Float = 0f,
    val speed: Float = 1f,
    val pitchContour: String = "flat",
    val pitchRangeSemitones: Float = 0f,
    val volumeDb: Float = 0f,
    val warmth: Float = 0f,
    val brightness: Float = 0f,
    val compression: Float = 0.25f,
    val breathiness: Float = 0f,
    val grit: Float = 0f,
    val tremolo: Float = 0f,
    val whisper: Boolean = false,
    val reverb: String = "studio",
    val reverbMix: Float = 0.06f,
    val defaultPauseAfterMs: Int = 350,
    val azureStyle: String? = null,
    val openaiInstruction: String = "",
    val elevenLabsStability: Float = 0.5f,
    val elevenLabsStyle: Float = 0.35f,
)

object ExpressionCatalog {
    val PRESETS: List<ExpressionPreset> = listOf(
        ExpressionPreset(
            name = "neutral", label = "Neutral",
            description = "Balanced, clean studio delivery.",
            pitchRangeSemitones = 0.2f, reverbMix = 0.05f, azureStyle = "general",
            openaiInstruction = "Speak naturally with clear, balanced pacing.",
            elevenLabsStability = 0.6f, elevenLabsStyle = 0.1f,
        ),
        ExpressionPreset(
            name = "storyteller", label = "Storyteller",
            description = "Warm, engaging audiobook narration.",
            pitchShiftSemitones = -0.35f, speed = 0.94f, pitchContour = "dramatic_arc",
            pitchRangeSemitones = 1.4f, warmth = 0.35f, brightness = 0.15f,
            compression = 0.38f, reverb = "room", reverbMix = 0.10f, defaultPauseAfterMs = 480,
            azureStyle = "narration-professional",
            openaiInstruction = "Read like a captivating audiobook narrator with vivid warmth.",
            elevenLabsStability = 0.45f, elevenLabsStyle = 0.48f,
        ),
        ExpressionPreset(
            name = "happy", label = "Happy",
            description = "Upbeat, smiling vocal tone.",
            pitchShiftSemitones = 1.4f, speed = 1.07f, pitchContour = "wave",
            pitchRangeSemitones = 1.8f, volumeDb = 1f, warmth = 0.1f, brightness = 0.48f,
            compression = 0.35f, reverbMix = 0.07f, azureStyle = "cheerful",
            openaiInstruction = "Speak warmly and cheerfully with a smile in your voice.",
            elevenLabsStability = 0.42f, elevenLabsStyle = 0.55f,
        ),
        ExpressionPreset(
            name = "excited", label = "Excited",
            description = "High-energy, enthusiastic peaks.",
            pitchShiftSemitones = 2.3f, speed = 1.15f, pitchContour = "exclamation",
            pitchRangeSemitones = 2.6f, volumeDb = 2.2f, brightness = 0.65f,
            compression = 0.52f, grit = 0.08f, reverb = "room", reverbMix = 0.08f,
            defaultPauseAfterMs = 260, azureStyle = "excited",
            openaiInstruction = "Speak with electric enthusiasm and bright momentum.",
            elevenLabsStability = 0.30f, elevenLabsStyle = 0.78f,
        ),
        ExpressionPreset(
            name = "sad", label = "Sad",
            description = "Soft, slow, melancholic cadence.",
            pitchShiftSemitones = -1.7f, speed = 0.86f, pitchContour = "soothing_fall",
            pitchRangeSemitones = 0.95f, volumeDb = -2f, warmth = 0.25f, brightness = -0.45f,
            breathiness = 0.18f, tremolo = 0.16f, reverb = "room", reverbMix = 0.14f,
            defaultPauseAfterMs = 650, azureStyle = "sad",
            openaiInstruction = "Speak softly and sorrowfully with gentle falling cadence.",
            elevenLabsStability = 0.38f, elevenLabsStyle = 0.50f,
        ),
        ExpressionPreset(
            name = "angry", label = "Angry",
            description = "Forceful, sharp, gritty delivery.",
            pitchShiftSemitones = -0.8f, speed = 1.10f, pitchContour = "exclamation",
            pitchRangeSemitones = 2.1f, volumeDb = 3.2f, warmth = 0.3f, brightness = 0.45f,
            compression = 0.72f, grit = 0.42f, reverbMix = 0.05f, defaultPauseAfterMs = 280,
            azureStyle = "angry",
            openaiInstruction = "Speak with controlled fury, sharp diction, and urgency.",
            elevenLabsStability = 0.28f, elevenLabsStyle = 0.82f,
        ),
        ExpressionPreset(
            name = "calm", label = "Calm",
            description = "Slow, soothing wellness tone.",
            pitchShiftSemitones = -0.9f, speed = 0.84f, pitchContour = "soothing_fall",
            pitchRangeSemitones = 0.65f, volumeDb = -1.2f, warmth = 0.48f, brightness = -0.2f,
            breathiness = 0.14f, reverb = "room", reverbMix = 0.15f, defaultPauseAfterMs = 700,
            azureStyle = "calm",
            openaiInstruction = "Speak slowly, gently, and peacefully.",
            elevenLabsStability = 0.72f, elevenLabsStyle = 0.20f,
        ),
        ExpressionPreset(
            name = "whisper", label = "Whisper",
            description = "Intimate breathy whispered voice.",
            pitchShiftSemitones = 0.2f, speed = 0.88f, pitchContour = "soothing_fall",
            pitchRangeSemitones = 0.45f, volumeDb = -3.0f, warmth = -0.55f, brightness = 0.35f,
            compression = 0.48f, breathiness = 0.85f, whisper = true, reverb = "dry",
            reverbMix = 0.04f, defaultPauseAfterMs = 420, azureStyle = "whispering",
            openaiInstruction = "Whisper closely and intimately, soft and airy.",
            elevenLabsStability = 0.40f, elevenLabsStyle = 0.40f,
        ),
        ExpressionPreset(
            name = "dramatic", label = "Dramatic",
            description = "Deep cinematic trailer presence.",
            pitchShiftSemitones = -1.6f, speed = 0.87f, pitchContour = "dramatic_arc",
            pitchRangeSemitones = 1.9f, volumeDb = 1.8f, warmth = 0.65f, brightness = 0.28f,
            compression = 0.62f, grit = 0.12f, reverb = "hall", reverbMix = 0.18f,
            defaultPauseAfterMs = 650, azureStyle = "newscast-formal",
            openaiInstruction = "Deliver with theatrical weight and cinematic gravitas.",
            elevenLabsStability = 0.38f, elevenLabsStyle = 0.72f,
        ),
        ExpressionPreset(
            name = "suspenseful", label = "Suspenseful",
            description = "Tense, hushed thriller delivery.",
            pitchShiftSemitones = -1.1f, speed = 0.82f, pitchContour = "tense_rise",
            pitchRangeSemitones = 1.5f, volumeDb = -1.0f, warmth = 0.28f, brightness = 0.1f,
            compression = 0.44f, breathiness = 0.32f, tremolo = 0.08f, reverb = "hall",
            reverbMix = 0.14f, defaultPauseAfterMs = 720, azureStyle = "unfriendly",
            openaiInstruction = "Speak in a hushed, taut, suspenseful voice.",
            elevenLabsStability = 0.36f, elevenLabsStyle = 0.60f,
        ),
        ExpressionPreset(
            name = "fearful", label = "Fearful",
            description = "Anxious, trembling delivery.",
            pitchShiftSemitones = 1.5f, speed = 1.12f, pitchContour = "tense_rise",
            pitchRangeSemitones = 2.2f, warmth = -0.3f, brightness = 0.35f,
            compression = 0.42f, breathiness = 0.38f, tremolo = 0.42f, reverb = "room",
            reverbMix = 0.10f, defaultPauseAfterMs = 300, azureStyle = "terrified",
            openaiInstruction = "Speak with trembling anxiety and urgent fear.",
            elevenLabsStability = 0.25f, elevenLabsStyle = 0.72f,
        ),
        ExpressionPreset(
            name = "authoritative", label = "Authoritative",
            description = "Confident documentary narration.",
            pitchShiftSemitones = -1.3f, speed = 0.93f, pitchContour = "falling",
            pitchRangeSemitones = 0.85f, volumeDb = 1.5f, warmth = 0.52f, brightness = 0.32f,
            compression = 0.55f, reverbMix = 0.06f, defaultPauseAfterMs = 480,
            azureStyle = "newscast-formal",
            openaiInstruction = "Speak with commanding authority and crisp poise.",
            elevenLabsStability = 0.68f, elevenLabsStyle = 0.35f,
        ),
        ExpressionPreset(
            name = "sarcastic", label = "Sarcastic",
            description = "Dry, wry undulating intonation.",
            pitchShiftSemitones = 0.4f, speed = 0.92f, pitchContour = "wave",
            pitchRangeSemitones = 2.5f, brightness = 0.3f, compression = 0.4f,
            reverb = "dry", reverbMix = 0.04f, defaultPauseAfterMs = 450,
            azureStyle = "disgruntled",
            openaiInstruction = "Deliver with dry wit and wry sarcastic emphasis.",
            elevenLabsStability = 0.33f, elevenLabsStyle = 0.68f,
        ),
        ExpressionPreset(
            name = "tender", label = "Tender",
            description = "Warm, heartfelt, intimate tone.",
            pitchShiftSemitones = -0.4f, speed = 0.89f, pitchContour = "soothing_fall",
            pitchRangeSemitones = 1.0f, volumeDb = -1.5f, warmth = 0.55f, brightness = 0.08f,
            breathiness = 0.26f, reverb = "room", reverbMix = 0.12f, defaultPauseAfterMs = 520,
            azureStyle = "affectionate",
            openaiInstruction = "Speak tenderly with gentle warmth and closeness.",
            elevenLabsStability = 0.52f, elevenLabsStyle = 0.45f,
        ),
        ExpressionPreset(
            name = "urgent", label = "Urgent",
            description = "Fast, crisp breaking-alert pace.",
            pitchShiftSemitones = 0.9f, speed = 1.22f, pitchContour = "rising",
            pitchRangeSemitones = 1.6f, volumeDb = 2.0f, brightness = 0.52f,
            compression = 0.68f, grit = 0.12f, reverb = "dry", reverbMix = 0.03f,
            defaultPauseAfterMs = 180, azureStyle = "newscast",
            openaiInstruction = "Speak urgently and crisply like a critical alert.",
            elevenLabsStability = 0.45f, elevenLabsStyle = 0.62f,
        ),
        ExpressionPreset(
            name = "broadcast", label = "Broadcast",
            description = "Polished radio/podcast host polish.",
            pitchShiftSemitones = -0.6f, speed = 1.02f, pitchContour = "dramatic_arc",
            pitchRangeSemitones = 1.2f, volumeDb = 1.8f, warmth = 0.58f, brightness = 0.42f,
            compression = 0.72f, reverb = "dry", reverbMix = 0.03f, defaultPauseAfterMs = 340,
            azureStyle = "narration-relaxed",
            openaiInstruction = "Speak like a polished podcast or radio host.",
            elevenLabsStability = 0.55f, elevenLabsStyle = 0.40f,
        ),
        ExpressionPreset(
            name = "robotic", label = "Synthetic",
            description = "Detached, flat AI/sci-fi voice.",
            pitchShiftSemitones = -0.5f, speed = 0.97f, pitchContour = "flat",
            pitchRangeSemitones = 0f, warmth = -0.35f, brightness = 0.55f,
            compression = 0.65f, grit = 0.18f, reverbMix = 0.12f, defaultPauseAfterMs = 320,
            azureStyle = "assistant",
            openaiInstruction = "Speak with precise, calm synthetic detachment.",
            elevenLabsStability = 0.95f, elevenLabsStyle = 0.0f,
        ),
        ExpressionPreset(
            name = "inquisitive", label = "Inquisitive",
            description = "Curious lifted question cadence.",
            pitchShiftSemitones = 0.7f, speed = 1.01f, pitchContour = "question",
            pitchRangeSemitones = 2.2f, brightness = 0.25f, compression = 0.3f,
            reverbMix = 0.06f, defaultPauseAfterMs = 460, azureStyle = "chat",
            openaiInstruction = "Speak curiously with a lifted inquisitive inflection.",
            elevenLabsStability = 0.48f, elevenLabsStyle = 0.45f,
        ),
    )

    private val BY_NAME: Map<String, ExpressionPreset> = PRESETS.associateBy { it.name }

    private val ALIASES: Map<String, String> = mapOf(
        "normal" to "neutral", "default" to "neutral", "plain" to "neutral",
        "cheerful" to "happy", "joyful" to "happy", "upbeat" to "happy", "smiling" to "happy",
        "thrilled" to "excited", "energetic" to "excited", "hype" to "excited", "enthusiastic" to "excited",
        "melancholic" to "sad", "somber" to "sad", "sorrow" to "sad", "sorrowful" to "sad", "crying" to "sad",
        "furious" to "angry", "mad" to "angry", "rage" to "angry", "intense" to "angry",
        "soothing" to "calm", "peaceful" to "calm", "relaxed" to "calm", "gentle" to "calm",
        "whispering" to "whisper", "hushed" to "whisper", "secret" to "whisper", "asmr" to "whisper",
        "cinematic" to "dramatic", "epic" to "dramatic", "trailer" to "dramatic", "theatrical" to "dramatic",
        "narrator" to "storyteller", "story" to "storyteller", "audiobook" to "storyteller", "narration" to "storyteller",
        "tense" to "suspenseful", "mystery" to "suspenseful", "mysterious" to "suspenseful", "eerie" to "suspenseful",
        "scared" to "fearful", "terrified" to "fearful", "anxious" to "fearful", "nervous" to "fearful",
        "serious" to "authoritative", "documentary" to "authoritative", "formal" to "authoritative", "confident" to "authoritative",
        "ironic" to "sarcastic", "wry" to "sarcastic", "mocking" to "sarcastic",
        "warm" to "tender", "affectionate" to "tender", "loving" to "tender", "intimate" to "tender",
        "fast" to "urgent", "breaking" to "urgent", "alert" to "urgent", "action" to "urgent",
        "podcast" to "broadcast", "radio" to "broadcast", "commercial" to "broadcast", "host" to "broadcast",
        "robot" to "robotic", "ai" to "robotic", "android" to "robotic", "scifi" to "robotic",
        "curious" to "inquisitive", "question" to "inquisitive", "wonder" to "inquisitive",
    )

    /** Clean, human-friendly 12 moods shown in the simple mobile picker. */
    val SIMPLE_MOODS: List<Pair<String, String>> = listOf(
        "neutral" to "Normal",
        "storyteller" to "Story",
        "happy" to "Happy",
        "excited" to "Excited",
        "sad" to "Sad",
        "angry" to "Angry",
        "calm" to "Calm",
        "whisper" to "Whisper",
        "dramatic" to "Dramatic",
        "fearful" to "Scared",
        "authoritative" to "Serious",
        "tender" to "Warm",
    )

    fun displayLabel(name: String): String {
        val resolved = resolve(name).first.name
        return SIMPLE_MOODS.firstOrNull { it.first == resolved }?.second
            ?: resolve(name).first.label
    }

    val PITCH_CONTOURS = listOf(
        "auto", "flat", "rising", "falling", "question", "exclamation",
        "wave", "dramatic_arc", "tense_rise", "soothing_fall",
    )
    val REVERB_PRESETS = listOf("dry", "studio", "room", "hall", "cathedral", "outdoor", "phone", "radio")
    val AMBIENCE_PRESETS = listOf("none", "warm_room", "rain", "vinyl", "cinematic_drone", "wind", "cafe_hum")
    val VOCAL_CUES = listOf("none", "soft_breath", "inhale", "exhale", "sigh", "gasp")

    fun resolve(name: String?): Pair<ExpressionPreset, String?> {
        if (name.isNullOrBlank()) return BY_NAME.getValue("neutral") to null
        val key = name.trim().lowercase().replace(" ", "_").replace("-", "_")
        BY_NAME[key]?.let { return it to null }
        ALIASES[key]?.let { return BY_NAME.getValue(it) to null }
        val compact = key.replace("_", "")
        BY_NAME[compact]?.let { return it to null }
        ALIASES[compact]?.let { return BY_NAME.getValue(it) to null }
        return BY_NAME.getValue("neutral") to "Unknown mood '$name', used Normal."
    }
}
