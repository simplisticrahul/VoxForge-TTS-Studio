package com.voxforge.studio.model

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln

/**
 * Forgiving parser supporting BOTH:
 * 1) The simple LLM format: { "title", "background", "lines": [{ "voice", "mood", "text", "pitch", "speed", "pause", "fx" }] }
 * 2) Full VoxForge studio JSON ({ "cast", "ambience", "mastering", "segments": [...] })
 * 3) Plain dialogue text fallback ("Alex: Hey!\nSam: Hello!") so pasting ANY script just works!
 */
object ScriptParser {

    data class ParseResult(
        val script: NarrationScript,
        val warnings: List<String>,
    )

    fun parseAndRepair(rawInput: String): ParseResult {
        val warnings = mutableListOf<String>()
        var text = rawInput.trim().removePrefix("\uFEFF")
        require(text.isNotBlank()) { "Nothing to import — paste text or JSON first." }

        // Extract JSON block from markdown code fences if present
        val fenceRegex = Regex("```(?:json|jsonc)?\\s*(.*?)```", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val fenceMatch = fenceRegex.find(text)
        if (fenceMatch != null) {
            text = fenceMatch.groupValues[1].trim()
            warnings.add("Extracted JSON from markdown block.")
        } else if (!text.startsWith("{")) {
            val first = text.indexOf('{')
            val last = text.lastIndexOf('}')
            if (first >= 0 && last > first) {
                text = text.substring(first, last + 1)
                warnings.add("Trimmed extra text around JSON.")
            } else {
                // Friendly plain-text fallback ("Speaker: Line" or regular paragraphs!)
                return parsePlainText(text)
            }
        }

        // Normalize curly/smart quotes, comments, trailing commas
        text = text
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace('\u2018', '\'')
            .replace('\u2019', '\'')
        text = Regex("(?<!:)//[^\\n\"]*$", RegexOption.MULTILINE).replace(text, "")
        text = Regex(",\\s*([}\\]])").replace(text, "$1")

        val root = try {
            JSONObject(text)
        } catch (_: Exception) {
            return parsePlainText(rawInput.trim())
        }

        val title = root.optString("title", "My Narration").ifBlank { "My Narration" }
        val description = root.optString("description", "")
        val language = root.optString("language", "en-US").ifBlank { "en-US" }

        val defaultsObj = root.optJSONObject("defaults")
        val defaultEngine = defaultsObj?.optString("engine")?.takeIf { it.isNotBlank() } ?: "android_tts"
        val defaultVoice = defaultsObj?.optString("voice")?.takeIf { it.isNotBlank() } ?: "auto"
        val defaultPause = defaultsObj?.optInt("pause_after_ms", 380) ?: 380

        val castObj = root.optJSONObject("cast")
            ?: root.optJSONObject("voices")
            ?: root.optJSONObject("speakers")
            ?: root.optJSONObject("characters")
        val cast = linkedMapOf<String, CharacterVoice>()
        castObj?.keys()?.forEach { cid ->
            when (val rawVal = castObj.opt(cid)) {
                is String -> cast[cid] = CharacterVoice(name = cid.replaceFirstChar { it.uppercase() }, engine = defaultEngine, voice = rawVal)
                is JSONObject -> {
                    val expr = rawVal.optString("base_expression")
                        .ifBlank { rawVal.optString("expression") }
                        .ifBlank { rawVal.optString("mood") }
                        .ifBlank { rawVal.optString("emotion") }
                        .ifBlank { "neutral" }
                    cast[cid] = CharacterVoice(
                        name = rawVal.optString("name", cid.replaceFirstChar { it.uppercase() }),
                        engine = rawVal.optString("engine", defaultEngine).ifBlank { defaultEngine },
                        voice = rawVal.optString("voice", defaultVoice).ifBlank { defaultVoice },
                        language = rawVal.optString("language").takeIf { it.isNotBlank() },
                        basePitchShift = when {
                            rawVal.has("base_pitch_shift") -> parsePitch(rawVal.opt("base_pitch_shift"), warnings, cid)
                            rawVal.has("pitch") -> parsePitch(rawVal.opt("pitch"), warnings, cid)
                            else -> 0f
                        },
                        baseSpeed = when {
                            rawVal.has("base_speed") -> parseSpeed(rawVal.opt("base_speed"), warnings, cid)
                            rawVal.has("speed") -> parseSpeed(rawVal.opt("speed"), warnings, cid)
                            rawVal.has("rate") -> parseSpeed(rawVal.opt("rate"), warnings, cid)
                            else -> 1f
                        },
                        baseExpression = ExpressionCatalog.resolve(expr).first.name,
                        reverbPreset = rawVal.optString("reverb_preset", "studio").ifBlank { "studio" },
                        defaultPan = rawVal.optDouble("default_pan", 0.0).toFloat().coerceIn(-1f, 1f),
                    )
                }
            }
        }

        // Parse ambience / simple "background" alias
        val ambRaw = root.opt("ambience") ?: root.opt("background") ?: root.opt("background_music")
        val ambience = when (ambRaw) {
            is String -> AmbienceConfig(preset = mapAmbienceAlias(ambRaw))
            is JSONObject -> AmbienceConfig(
                preset = mapAmbienceAlias(ambRaw.optString("preset", "none")),
                volumeDb = ambRaw.optDouble("volume_db", -25.0).toFloat().coerceIn(-48f, -4f),
                duckingDb = ambRaw.optDouble("ducking_db", -6.0).toFloat().coerceIn(-24f, 0f),
                fadeInMs = ambRaw.optInt("fade_in_ms", 700).coerceIn(0, 8000),
                fadeOutMs = ambRaw.optInt("fade_out_ms", 1400).coerceIn(0, 10000),
            )
            else -> AmbienceConfig()
        }

        val mastObj = root.optJSONObject("mastering")
        val mastering = MasteringConfig(
            sampleRate = when (mastObj?.optInt("sample_rate", 24000)) {
                44100 -> 44100
                48000 -> 48000
                else -> 24000
            },
            channels = if (mastObj?.optInt("channels", 2) == 1) 1 else 2,
            normalizePeakDb = mastObj?.optDouble("true_peak_db", -1.0)?.toFloat()?.coerceIn(-6f, -0.2f) ?: -1.0f,
            generateSubtitles = mastObj?.optBoolean("generate_subtitles", true) ?: true,
        )

        var segArray = root.optJSONArray("lines")
            ?: root.optJSONArray("segments")
            ?: root.optJSONArray("narration")
            ?: root.optJSONArray("script")
            ?: root.optJSONArray("dialogue")
            ?: root.optJSONArray("beats")
        if (segArray == null && root.has("text")) {
            segArray = JSONArray().put(JSONObject().put("text", root.optString("text")))
        }
        require(segArray != null && segArray.length() > 0) {
            "Add at least one line in \"lines\"."
        }

        val segments = mutableListOf<NarrationSegment>()
        for (i in 0 until segArray.length()) {
            val ctx = "Line ${i + 1}"
            val item = segArray.opt(i)
            if (item is String) {
                val t = item.trim()
                if (t.isNotEmpty()) {
                    segments.add(NarrationSegment(id = "l${i + 1}", speaker = "Narrator", text = t))
                }
                continue
            }
            if (item !is JSONObject) continue
            val segText = item.optString("text")
                .ifBlank { item.optString("content") }
                .ifBlank { item.optString("line") }
                .trim()
            if (segText.isBlank()) continue

            val speaker = item.optString("speaker")
                .ifBlank { item.optString("voice_name") }
                .ifBlank { item.optString("character") }
                .ifBlank {
                    // In the simple format, "voice" is the character label (like "Maya" or "Narrator")
                    // unless it looks like an engine voice ID with underscores/hyphens.
                    val v = item.optString("voice")
                    if (v.isNotBlank() && !v.contains('_') && !v.contains('-')) v else "Narrator"
                }

            val exprRaw = listOf("mood", "expression", "emotion", "tone", "style")
                .firstNotNullOfOrNull { k -> item.optString(k).takeIf { it.isNotBlank() } }
            val (preset, exprWarn) = ExpressionCatalog.resolve(exprRaw)
            if (exprWarn != null) warnings.add("$ctx: $exprWarn")

            val pitch = when {
                item.has("pitch_shift_semitones") -> parsePitch(item.opt("pitch_shift_semitones"), warnings, ctx)
                item.has("pitch_shift") -> parsePitch(item.opt("pitch_shift"), warnings, ctx)
                item.has("pitch") -> parsePitch(item.opt("pitch"), warnings, ctx)
                else -> 0f
            }
            val speed = when {
                item.has("speed") -> parseSpeed(item.opt("speed"), warnings, ctx)
                item.has("rate") -> parseSpeed(item.opt("rate"), warnings, ctx)
                item.has("tempo") -> parseSpeed(item.opt("tempo"), warnings, ctx)
                else -> 1f
            }
            val pauseBefore = parsePauseMs(item.opt("pause_before_ms") ?: item.opt("pause_before"), item.has("pause_before_ms"), warnings, ctx) ?: 0
            val pauseAfter = when {
                item.has("pause_after_ms") -> parsePauseMs(item.opt("pause_after_ms"), true, warnings, ctx)
                item.has("pause_after") -> parsePauseMs(item.opt("pause_after"), false, warnings, ctx)
                item.has("pause") -> parsePauseMs(item.opt("pause"), false, warnings, ctx)
                else -> null
            }

            val contour = item.optString("pitch_contour", "auto")
                .trim().lowercase().replace(" ", "_").replace("-", "_")
                .let { if (it in ExpressionCatalog.PITCH_CONTOURS) it else "auto" }

            val rawFx = item.opt("effects") ?: item.opt("fx")
            val (fx, cueFromFx) = parseEffects(rawFx, warnings, ctx)
            val explicitCue = item.optString("vocal_cue", "none").lowercase().let {
                if (it in ExpressionCatalog.VOCAL_CUES) it else "none"
            }

            val rawVoiceField = item.optString("voice").takeIf { it.isNotBlank() && (it.contains('_') || it.contains('-')) }

            segments.add(
                NarrationSegment(
                    id = item.optString("id").ifBlank { "l${i + 1}" },
                    speaker = speaker,
                    text = segText,
                    engine = item.optString("engine").takeIf { it.isNotBlank() },
                    voice = rawVoiceField,
                    language = item.optString("language").takeIf { it.isNotBlank() },
                    expression = preset.name,
                    intensity = item.optDouble("intensity", 0.9).toFloat().coerceIn(0f, 1.5f),
                    pitchShiftSemitones = pitch,
                    pitchContour = contour,
                    pitchRangeSemitones = if (item.has("pitch_range_semitones")) {
                        item.optDouble("pitch_range_semitones").toFloat().coerceIn(0f, 6f)
                    } else null,
                    speed = speed,
                    volumeDb = (if (item.has("volume_db")) item.optDouble("volume_db", 0.0) else item.optDouble("gain_db", 0.0))
                        .toFloat().coerceIn(-24f, 12f),
                    pauseBeforeMs = pauseBefore,
                    pauseAfterMs = pauseAfter,
                    vocalCue = if (explicitCue != "none") explicitCue else cueFromFx,
                    cuePosition = if (item.optString("cue_position", "before").lowercase() == "after") "after" else "before",
                    effects = fx,
                    direction = item.optString("direction").takeIf { it.isNotBlank() },
                )
            )
        }
        require(segments.isNotEmpty()) { "No spoken lines found." }

        // Automatically create subtle cast pitch variety if speakers were invented in simple JSON
        val autoCast = cast.toMutableMap()
        val distinctSpeakers = segments.map { it.speaker }.distinct()
        if (autoCast.isEmpty() && distinctSpeakers.size > 1) {
            val offsets = listOf(0f, 1.8f, -1.6f, 0.8f, -0.8f)
            distinctSpeakers.forEachIndexed { idx, sp ->
                autoCast[sp] = CharacterVoice(
                    name = sp,
                    basePitchShift = offsets[idx % offsets.size],
                    defaultPan = when (idx % 3) {
                        1 -> -0.22f
                        2 -> 0.22f
                        else -> 0f
                    },
                )
            }
        }

        return ParseResult(
            script = NarrationScript(
                title = title,
                description = description,
                language = language,
                defaultEngine = defaultEngine,
                defaultVoice = defaultVoice,
                defaultPauseAfterMs = defaultPause,
                cast = autoCast,
                ambience = ambience,
                mastering = mastering,
                segments = segments,
            ),
            warnings = warnings,
        )
    }

    private fun parsePlainText(raw: String): ParseResult {
        val lines = raw.lines().map { it.trim() }.filter { it.isNotBlank() }
        require(lines.isNotEmpty()) { "Nothing to import." }
        val segments = lines.mapIndexed { idx, line ->
            val colon = Regex("^([A-Za-z][A-Za-z0-9 ]{0,18}):\\s+(.+)$").matchEntire(line)
            if (colon != null) {
                NarrationSegment(
                    id = "l${idx + 1}",
                    speaker = colon.groupValues[1].trim(),
                    text = colon.groupValues[2].trim(),
                    expression = "storyteller",
                )
            } else {
                NarrationSegment(
                    id = "l${idx + 1}",
                    speaker = "Narrator",
                    text = line,
                    expression = "storyteller",
                )
            }
        }
        return ParseResult(
            script = NarrationScript(title = "Quick Script", segments = segments),
            warnings = listOf("Imported plain text as ${segments.size} line(s)."),
        )
    }

    private fun mapAmbienceAlias(raw: String): String = when (raw.trim().lowercase()) {
        "room", "warm_room", "studio" -> "warm_room"
        "rain", "storm" -> "rain"
        "drone", "cinematic_drone", "music", "pad" -> "cinematic_drone"
        "wind", "breeze" -> "wind"
        "vinyl", "lofi" -> "vinyl"
        "cafe", "cafe_hum" -> "cafe_hum"
        else -> "none"
    }

    private fun parseEffects(raw: Any?, warnings: MutableList<String>, ctx: String): Pair<SegmentEffects, String> {
        if (raw is String) {
            return when (raw.trim().lowercase()) {
                "room" -> SegmentEffects(reverb = "room") to "none"
                "hall" -> SegmentEffects(reverb = "hall") to "none"
                "cathedral" -> SegmentEffects(reverb = "cathedral") to "none"
                "dry" -> SegmentEffects(reverb = "dry") to "none"
                "whisper" -> SegmentEffects(whisper = true, reverb = "dry") to "none"
                "phone", "telephone" -> SegmentEffects(telephone = true) to "none"
                "radio" -> SegmentEffects(radio = true) to "none"
                "breath", "soft_breath" -> SegmentEffects() to "soft_breath"
                "sigh" -> SegmentEffects() to "sigh"
                "inhale" -> SegmentEffects() to "inhale"
                "exhale" -> SegmentEffects() to "exhale"
                "gasp" -> SegmentEffects() to "gasp"
                else -> SegmentEffects() to "none"
            }
        }
        if (raw is JSONArray) {
            var rev: String? = null
            var whisper: Boolean? = null
            var phone = false
            var radio = false
            var cue = "none"
            for (i in 0 until raw.length()) {
                when (val s = raw.optString(i).trim().lowercase()) {
                    "whisper" -> whisper = true
                    "phone", "telephone" -> phone = true
                    "radio" -> radio = true
                    "breath", "soft_breath" -> cue = "soft_breath"
                    "sigh", "inhale", "exhale", "gasp" -> cue = s
                    in ExpressionCatalog.REVERB_PRESETS -> rev = s
                }
            }
            warnings.add("$ctx: converted fx list.")
            return SegmentEffects(reverb = rev, whisper = whisper, telephone = phone, radio = radio) to cue
        }
        if (raw is JSONObject) {
            return SegmentEffects(
                reverb = raw.optString("reverb").takeIf { it.isNotBlank() && it in ExpressionCatalog.REVERB_PRESETS },
                reverbMix = if (raw.has("reverb_mix")) raw.optDouble("reverb_mix").toFloat().coerceIn(0f, 0.85f) else null,
                warmth = if (raw.has("warmth")) raw.optDouble("warmth").toFloat().coerceIn(-1f, 1f) else null,
                brightness = if (raw.has("brightness")) raw.optDouble("brightness").toFloat().coerceIn(-1f, 1f) else null,
                breathiness = if (raw.has("breathiness")) raw.optDouble("breathiness").toFloat().coerceIn(0f, 1f) else null,
                grit = if (raw.has("grit")) raw.optDouble("grit").toFloat().coerceIn(0f, 1f) else null,
                tremolo = if (raw.has("tremolo")) raw.optDouble("tremolo").toFloat().coerceIn(0f, 1f) else null,
                whisper = if (raw.has("whisper")) raw.optBoolean("whisper") else null,
                telephone = raw.optBoolean("telephone", false),
                radio = raw.optBoolean("radio", false),
                pan = raw.optDouble("pan", 0.0).toFloat().coerceIn(-1f, 1f),
            ) to "none"
        }
        return SegmentEffects() to "none"
    }

    internal fun parsePitch(value: Any?, warnings: MutableList<String>, ctx: String): Float {
        if (value == null || value === JSONObject.NULL) return 0f
        if (value is Number) return value.toFloat().coerceIn(-12f, 12f)
        val s = value.toString().trim().lowercase()
        val named = mapOf(
            "very low" to -4f, "deep" to -2.5f, "low" to -1.8f,
            "normal" to 0f, "neutral" to 0f, "high" to 1.8f, "very high" to 3.5f,
        )
        named[s]?.let { return it }
        Regex("^([+-]?\\d+(?:\\.\\d+)?)\\s*(?:st|semitones?|semi)?$").matchEntire(s)?.let {
            return it.groupValues[1].toFloat().coerceIn(-12f, 12f)
        }
        Regex("^([+-]?\\d+(?:\\.\\d+)?)\\s*%$").matchEntire(s)?.let {
            val pct = it.groupValues[1].toDouble()
            val ratio = (1.0 + pct / 100.0).coerceIn(0.25, 4.0)
            val st = (12.0 * (ln(ratio) / ln(2.0))).toFloat().coerceIn(-12f, 12f)
            warnings.add("$ctx: pitch '$value' → ${"%.1f".format(st)}st.")
            return st
        }
        return 0f
    }

    internal fun parseSpeed(value: Any?, warnings: MutableList<String>, ctx: String): Float {
        if (value == null || value === JSONObject.NULL) return 1f
        if (value is Number) return value.toFloat().coerceIn(0.45f, 2.5f)
        val s = value.toString().trim().lowercase().removeSuffix("x")
        val named = mapOf(
            "very slow" to 0.72f, "slow" to 0.85f, "normal" to 1f,
            "fast" to 1.2f, "very fast" to 1.38f,
        )
        named[s]?.let { return it }
        Regex("^([+-]?\\d+(?:\\.\\d+)?)\\s*%$").matchEntire(s)?.let {
            val rawNum = it.groupValues[1]
            val pct = rawNum.toDouble()
            val mult = if (rawNum.startsWith("+") || rawNum.startsWith("-")) 1.0 + pct / 100.0 else pct / 100.0
            val clamped = mult.toFloat().coerceIn(0.45f, 2.5f)
            warnings.add("$ctx: speed '$value' → ${"%.2f".format(clamped)}x.")
            return clamped
        }
        return s.toFloatOrNull()?.coerceIn(0.45f, 2.5f) ?: 1f
    }

    private fun parsePauseMs(value: Any?, isMsKey: Boolean, warnings: MutableList<String>, ctx: String): Int? {
        if (value == null || value === JSONObject.NULL) return null
        if (value is Number) {
            val d = value.toDouble()
            if (!isMsKey && d > 0 && d <= 10.0) {
                return (d * 1000).toInt().coerceIn(0, 10000)
            }
            return d.toInt().coerceIn(0, 10000)
        }
        val s = value.toString().trim().lowercase()
        Regex("^(\\d+(?:\\.\\d+)?)\\s*ms$").matchEntire(s)?.let { return it.groupValues[1].toFloat().toInt().coerceIn(0, 10000) }
        Regex("^(\\d+(?:\\.\\d+)?)\\s*s(?:ec(?:onds?)?)?$").matchEntire(s)?.let { return (it.groupValues[1].toFloat() * 1000).toInt().coerceIn(0, 10000) }
        return null
    }

    /** Serializes into the clean, human-readable SIMPLE JSON format! */
    fun toSimpleJson(script: NarrationScript): String {
        val root = JSONObject()
        root.put("title", script.title)
        root.put("background", when (script.ambience.preset) {
            "warm_room" -> "room"
            "cinematic_drone" -> "drone"
            else -> script.ambience.preset
        })
        val arr = JSONArray()
        script.segments.forEach { s ->
            val o = JSONObject()
                .put("voice", s.speaker)
                .put("mood", s.expression)
                .put("text", s.text)
            if (kotlin.math.abs(s.pitchShiftSemitones) > 0.05f) {
                o.put("pitch", kotlin.math.round(s.pitchShiftSemitones * 10f) / 10.0)
            }
            if (kotlin.math.abs(s.speed - 1f) > 0.02f) {
                o.put("speed", kotlin.math.round(s.speed * 100f) / 100.0)
            }
            if (s.pauseAfterMs != null && s.pauseAfterMs != 380) {
                o.put("pause", s.pauseAfterMs)
            }
            val fx = when {
                s.effects.telephone -> "phone"
                s.effects.radio -> "radio"
                s.effects.reverb in listOf("room", "hall", "cathedral") -> s.effects.reverb
                s.vocalCue != "none" -> s.vocalCue
                else -> null
            }
            if (fx != null) o.put("fx", fx)
            arr.put(o)
        }
        root.put("lines", arr)
        return root.toString(2)
    }

    fun toJson(script: NarrationScript): String = toSimpleJson(script)
}
