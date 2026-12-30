package com.voxforge.studio

import com.voxforge.studio.audio.AudioBuffer
import com.voxforge.studio.audio.VoxForgeDsp
import com.voxforge.studio.audio.WavCodec
import com.voxforge.studio.model.ExpressionCatalog
import com.voxforge.studio.model.SampleTemplates
import com.voxforge.studio.model.ScriptParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class VoxForgeAndroidTest {

    @Test
    fun parseSimpleJsonAndPlainDialogue() {
        val simple = """
            ```json
            {
              "title": "Short Story",
              "background": "rain",
              "lines": [
                { "voice": "Narrator", "mood": "story", "text": "Rain tapped on the glass." },
                { "voice": "Maya", "mood": "whisper", "text": "Did you hear that?", "pitch": 1.2, "speed": 0.92, "fx": "room" }
              ]
            }
            ```
        """.trimIndent()
        val res = ScriptParser.parseAndRepair(simple)
        assertEquals("Short Story", res.script.title)
        assertEquals("rain", res.script.ambience.preset)
        assertEquals(2, res.script.segments.size)
        assertEquals("storyteller", res.script.segments[0].expression)
        assertEquals("Maya", res.script.segments[1].speaker)
        assertEquals("room", res.script.segments[1].effects.reverb)

        val plain = """
            Alex: Hey there!
            Sam: Welcome back to the show.
        """.trimIndent()
        val plainRes = ScriptParser.parseAndRepair(plain)
        assertEquals(2, plainRes.script.segments.size)
        assertEquals("Alex", plainRes.script.segments[0].speaker)
        assertEquals("Sam", plainRes.script.segments[1].speaker)
    }

    @Test
    fun parseAndRepairLegacyRichLlmJson() {
        val raw = """
            Sure! Here is your script:
            ```json
            {
              “title”: “Night Signal”,
              // shorthand keys & trailing commas
              "characters": { "host": "auto", },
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
                "Then darkness returned.",
              ],
            }
            ```
        """.trimIndent()

        val result = ScriptParser.parseAndRepair(raw)
        val s = result.script
        assertEquals("Night Signal", s.title)
        assertTrue(s.cast.containsKey("host"))
        assertEquals(2, s.segments.size)
        assertEquals("excited", s.segments[0].expression)
        assertTrue(s.segments[0].pitchShiftSemitones > 1.5f)
        assertEquals(1.15f, s.segments[0].speed, 0.02f)
        assertEquals(600, s.segments[0].pauseAfterMs)
        assertEquals("room", s.segments[0].effects.reverb)
        assertTrue(s.segments[0].effects.radio)
    }

    @Test
    fun dspPitchContourWhisperReverbAndWavRoundTrip() {
        val sr = 24000
        val n = sr
        val voice = FloatArray(n) { i ->
            val t = i.toDouble() / sr
            val env = sin(PI * i / n).toFloat()
            ((0.5 * sin(2 * PI * 220.0 * t) + 0.25 * sin(2 * PI * 440.0 * t)) * env).toFloat()
        }
        val (preset, err) = ExpressionCatalog.resolve("dramatic")
        assertTrue(err == null)

        val stereo = VoxForgeDsp.processSegment(
            raw = AudioBuffer(voice, sr),
            targetSr = sr,
            preset = preset,
            intensity = 1.0f,
            castPitchSt = -0.5f,
            castSpeed = 1.0f,
            segPitchSt = -1.0f,
            segSpeed = 1.15f,
            segContour = "dramatic_arc",
            segPitchRange = 1.5f,
            segVolumeDb = 0f,
            segReverb = "hall",
            segReverbMix = 0.2f,
            whisperOverride = false,
            breathinessOverride = null,
            gritOverride = null,
            tremoloOverride = null,
            warmthOverride = null,
            brightnessOverride = null,
            telephone = false,
            radio = false,
            pan = -0.4f,
            vocalCue = "soft_breath",
            cuePosition = "before",
            text = "Across the silent canyon!",
            seed = 7L,
        )
        assertTrue(stereo.frameCount > sr / 2)
        val amb = VoxForgeDsp.generateAmbience("rain", stereo.frameCount, sr)
        val mixed = VoxForgeDsp.mixAmbienceWithDucking(stereo, amb, -24f, -6f, 100, 100)
        val mastered = VoxForgeDsp.masterNormalizeAndLimit(mixed, -1.0f)

        val wavBytes = WavCodec.encodeStereo(mastered)
        assertTrue(wavBytes.size > 44)
        val decoded = WavCodec.decodeBytes(wavBytes)
        assertEquals(sr, decoded.sampleRate)
        assertEquals(mastered.frameCount, decoded.samples.size)
        assertTrue(mastered.left.all { it.isFinite() && abs(it) <= 1.0f })

        val roundTrip = ScriptParser.toSimpleJson(SampleTemplates.ALL.first().script)
        assertEquals(SampleTemplates.ALL.first().script.segments.size, ScriptParser.parseAndRepair(roundTrip).script.segments.size)
    }
}
