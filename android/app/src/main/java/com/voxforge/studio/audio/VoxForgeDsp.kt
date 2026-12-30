package com.voxforge.studio.audio

import com.voxforge.studio.model.ExpressionPreset
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin Studio DSP Expression, Prosody & Mastering Engine for Android.
 * Works on ANY TTS engine output with zero NDK/C++ dependencies:
 * - WSOLA phase-coherent time stretching + pitch shifting + dynamic pitch contours
 * - Biquad shelf/peak/bandpass EQ, whisper/breathiness transform, grit, tremolo
 * - Soft-knee compressor, stereo algorithmic Schroeder reverb, constant-power pan
 * - Synthesized breath/sigh/gasp cues & procedural ambience beds with sidechain ducking
 */
object VoxForgeDsp {

    fun dbToLin(db: Float): Float = 10.0.pow((db / 20.0)).toFloat()

    fun linToDb(lin: Float): Float = (20.0 * log10(max(lin.toDouble(), 1e-7))).toFloat()

    fun resample(input: FloatArray, srcSr: Int, dstSr: Int): FloatArray {
        if (srcSr == dstSr || input.isEmpty()) return input
        val ratio = srcSr.toDouble() / dstSr.toDouble()
        val outLen = max(1, (input.size / ratio).roundToInt())
        val out = FloatArray(outLen)
        val last = input.size - 1
        for (i in 0 until outLen) {
            val pos = i * ratio
            val idx = pos.toInt().coerceIn(0, last)
            val frac = (pos - idx).toFloat()
            val s0 = input[idx]
            val s1 = input[min(last, idx + 1)]
            out[i] = s0 + (s1 - s0) * frac
        }
        return out
    }

    fun trimSilence(input: FloatArray, sr: Int, thresholdDb: Float = -44f, padMs: Float = 40f): FloatArray {
        if (input.size < sr / 15) return input
        var peak = 0f
        for (v in input) if (abs(v) > peak) peak = abs(v)
        if (peak < 1e-5f) return input
        val thresh = max(dbToLin(thresholdDb), peak * 0.015f)
        val win = max(1, (sr * 0.012f).toInt())
        var start = 0
        var end = input.size - 1
        while (start < input.size - win) {
            var sum = 0f
            for (j in 0 until win) sum += abs(input[start + j])
            if (sum / win >= thresh) break
            start += win / 2
        }
        while (end > start + win) {
            var sum = 0f
            for (j in 0 until win) sum += abs(input[end - j])
            if (sum / win >= thresh) break
            end -= win / 2
        }
        val pad = (sr * padMs / 1000f).toInt()
        val s = (start - pad).coerceAtLeast(0)
        val e = (end + pad).coerceAtMost(input.size)
        return if (e - s > win) input.copyOfRange(s, e) else input
    }

    /**
     * WSOLA (Waveform Similarity Overlap-Add) time-stretching without pitch change.
     * Speed > 1.0 makes audio faster (shorter); Speed < 1.0 makes audio slower (longer).
     */
    fun timeStretchWsola(input: FloatArray, sr: Int, speed: Float): FloatArray {
        val sp = speed.coerceIn(0.45f, 2.5f)
        if (abs(sp - 1f) < 0.018f || input.size < sr / 10) return input

        val winSize = max(256, (sr * 0.032f).toInt() and 0x7FFFFFFE)
        val synHop = winSize / 2
        val anaHop = synHop * sp
        val tol = max(64, winSize / 4)
        val hann = FloatArray(winSize) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (winSize - 1)))).toFloat()
        }

        val outLen = max(winSize, (input.size / sp).toInt() + winSize)
        val output = FloatArray(outLen)
        val weight = FloatArray(outLen)

        var outPos = 0
        var anaPos = 0.0
        var prevBestEnd = 0

        while (outPos + winSize < outLen && anaPos.toInt() + winSize < input.size) {
            val expected = anaPos.toInt()
            var bestStart = expected
            if (outPos > 0) {
                val searchMin = (expected - tol).coerceAtLeast(0)
                val searchMax = (expected + tol).coerceAtMost(input.size - winSize)
                var bestCorr = -1e30f
                val step = max(2, sr / 6000)
                var cand = searchMin
                while (cand <= searchMax) {
                    var corr = 0f
                    var j = 0
                    while (j < synHop) {
                        val refIdx = prevBestEnd + j
                        if (refIdx < input.size && cand + j < input.size) {
                            corr += input[refIdx] * input[cand + j]
                        }
                        j += step
                    }
                    if (corr > bestCorr) {
                        bestCorr = corr
                        bestStart = cand
                    }
                    cand += step
                }
            }
            for (j in 0 until winSize) {
                val w = hann[j]
                output[outPos + j] += input[bestStart + j] * w
                weight[outPos + j] += w
            }
            prevBestEnd = (bestStart + synHop).coerceAtMost(input.size - synHop)
            outPos += synHop
            anaPos += anaHop
        }

        val finalLen = (outPos + synHop).coerceAtMost(output.size)
        val res = FloatArray(finalLen)
        for (i in 0 until finalLen) {
            res[i] = if (weight[i] > 1e-4f) output[i] / weight[i] else output[i]
        }
        return res
    }

    /**
     * Detect punctuation-based contour if contour == "auto".
     */
    fun detectAutoContour(text: String, presetContour: String): String {
        val t = text.trim()
        return when {
            t.endsWith("?") -> "question"
            t.endsWith("!") -> "exclamation"
            t.endsWith("...") || t.endsWith("\u2026") ->
                if (presetContour == "tense_rise") "tense_rise" else "soothing_fall"
            else -> presetContour
        }
    }

    private fun contourOffsetSt(contour: String, u: Float, rangeSt: Float): Float {
        if (contour == "flat" || rangeSt <= 0.03f) return 0f
        val x = u.coerceIn(0f, 1f).toDouble()
        val norm = when (contour) {
            "rising" -> -0.35 + 1.05 * x.pow(1.3)
            "falling" -> 0.40 - 0.95 * x.pow(1.2)
            "question" -> -0.22 * sin(PI * x) + ((x - 0.55) / 0.45).coerceIn(0.0, 1.0).pow(1.5)
            "exclamation" -> 0.85 * sin(PI * x.pow(0.78)) - 0.25 * x * x
            "wave" -> 0.55 * sin(2.5 * PI * x) + 0.18 * cos(PI * x)
            "dramatic_arc" -> 0.65 * sin(PI * x) - 0.22 * ((x - 0.65) / 0.35).coerceIn(0.0, 1.0)
            "tense_rise" -> -0.20 + 0.95 * x.pow(2.0)
            "soothing_fall" -> 0.30 * cos(0.5 * PI * x) - 0.55 * x.pow(1.4)
            else -> 0.0
        }
        return (norm * rangeSt).toFloat()
    }

    /**
     * Combined pitch shift, dynamic pitch contour, and independent speed control.
     * Strategy: stretch time to target * pitchRatio, then resample with dynamic contour step!
     */
    fun applyPitchContourAndSpeed(
        input: FloatArray,
        sr: Int,
        pitchShiftSt: Float,
        speed: Float,
        contour: String,
        pitchRangeSt: Float,
    ): FloatArray {
        val needPitch = abs(pitchShiftSt) >= 0.05f
        val needContour = contour != "flat" && pitchRangeSt >= 0.12f
        val needSpeed = abs(speed - 1f) >= 0.02f
        if (!needPitch && !needContour && !needSpeed) return input

        val basePitchRatio = 2.0.pow(pitchShiftSt.toDouble() / 12.0).toFloat()
        // Time-stretch so resampling by basePitchRatio lands at the exact desired speed
        val wsolaSpeed = (speed / basePitchRatio).coerceIn(0.45f, 2.5f)
        val stretched = timeStretchWsola(input, sr, wsolaSpeed)
        if (!needPitch && !needContour) return stretched

        // Integrate contour ratios to estimate final length
        val outEstimate = max(1, (stretched.size / basePitchRatio).toInt())
        val out = FloatArray(outEstimate)
        var readPos = 0.0
        val maxRead = (stretched.size - 2).coerceAtLeast(1)
        var written = 0

        for (i in 0 until outEstimate) {
            val idx = readPos.toInt()
            if (idx >= maxRead) break
            val frac = (readPos - idx).toFloat()
            out[i] = stretched[idx] + (stretched[idx + 1] - stretched[idx]) * frac
            val u = i.toFloat() / max(1, outEstimate - 1)
            val instSt = if (needContour) pitchShiftSt + contourOffsetSt(contour, u, pitchRangeSt) else pitchShiftSt
            val step = 2.0.pow(instSt.toDouble() / 12.0)
            readPos += step
            written++
        }
        return if (written in 1 until out.size) out.copyOfRange(0, written) else out
    }

    private fun applyBiquad(input: FloatArray, b0: Double, b1: Double, b2: Double, a1: Double, a2: Double): FloatArray {
        val out = FloatArray(input.size)
        var x1 = 0.0
        var x2 = 0.0
        var y1 = 0.0
        var y2 = 0.0
        for (i in input.indices) {
            val x0 = input[i].toDouble()
            val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            out[i] = y0.toFloat()
            x2 = x1; x1 = x0
            y2 = y1; y1 = y0
        }
        return out
    }

    fun applyShelf(input: FloatArray, sr: Int, freq: Float, gainDb: Float, isLow: Boolean): FloatArray {
        if (abs(gainDb) < 0.1f) return input
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freq.coerceIn(30f, sr * 0.45f) / sr
        val cosW = cos(w0)
        val sinW = sin(w0)
        val alpha = sinW / 2.0 * sqrt(2.0)
        val tsa = 2.0 * sqrt(a) * alpha
        val b0: Double; val b1: Double; val b2: Double
        val a0: Double; val a1: Double; val a2: Double
        if (isLow) {
            b0 = a * ((a + 1) - (a - 1) * cosW + tsa)
            b1 = 2 * a * ((a - 1) - (a + 1) * cosW)
            b2 = a * ((a + 1) - (a - 1) * cosW - tsa)
            a0 = (a + 1) + (a - 1) * cosW + tsa
            a1 = -2 * ((a - 1) + (a + 1) * cosW)
            a2 = (a + 1) + (a - 1) * cosW - tsa
        } else {
            b0 = a * ((a + 1) + (a - 1) * cosW + tsa)
            b1 = -2 * a * ((a - 1) + (a + 1) * cosW)
            b2 = a * ((a + 1) + (a - 1) * cosW - tsa)
            a0 = (a + 1) - (a - 1) * cosW + tsa
            a1 = 2 * ((a - 1) - (a + 1) * cosW)
            a2 = (a + 1) - (a - 1) * cosW - tsa
        }
        return applyBiquad(input, b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }

    fun applyBandpass(input: FloatArray, sr: Int, centerFreq: Float, q: Float = 0.8f): FloatArray {
        val w0 = 2.0 * PI * centerFreq.coerceIn(60f, sr * 0.45f) / sr
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.1f))
        val cosW = cos(w0)
        val a0 = 1.0 + alpha
        return applyBiquad(input, alpha / a0, 0.0, -alpha / a0, (-2.0 * cosW) / a0, (1.0 - alpha) / a0)
    }

    fun applyHighpass(input: FloatArray, sr: Int, cutoffFreq: Float): FloatArray {
        val w0 = 2.0 * PI * cutoffFreq.coerceIn(30f, sr * 0.45f) / sr
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * 0.707)
        val a0 = 1.0 + alpha
        val b0 = (1.0 + cosW) / 2.0
        val b1 = -(1.0 + cosW)
        return applyBiquad(input, b0 / a0, b1 / a0, b0 / a0, (-2.0 * cosW) / a0, (1.0 - alpha) / a0)
    }

    fun applyLowpass(input: FloatArray, sr: Int, cutoffFreq: Float): FloatArray {
        val w0 = 2.0 * PI * cutoffFreq.coerceIn(80f, sr * 0.45f) / sr
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * 0.707)
        val a0 = 1.0 + alpha
        val b0 = (1.0 - cosW) / 2.0
        val b1 = 1.0 - cosW
        return applyBiquad(input, b0 / a0, b1 / a0, b0 / a0, (-2.0 * cosW) / a0, (1.0 - alpha) / a0)
    }

    fun applyWhisperAndBreathiness(input: FloatArray, sr: Int, breathiness: Float, whisper: Boolean, seed: Long = 42L): FloatArray {
        if (breathiness <= 0.03f && !whisper) return input
        val rng = Random(seed)
        val noise = FloatArray(input.size) { (rng.nextGaussian() * 0.3).toFloat() }
        val shapedNoise = applyBandpass(noise, sr, 2400f, q = 0.65f)
        val hpVoice = applyHighpass(input, sr, if (whisper) 620f else 120f)

        var rmsIn = 0.0
        for (v in input) rmsIn += v * v
        rmsIn = sqrt(rmsIn / max(1, input.size)) + 1e-6

        var env = 0f
        val attack = 1f - exp(-1f / (sr * 0.006f))
        val release = 1f - exp(-1f / (sr * 0.025f))
        val out = FloatArray(input.size)
        val blend = if (whisper) breathiness.coerceIn(0.55f, 1f) else (breathiness * 0.32f).coerceIn(0f, 0.4f)

        for (i in input.indices) {
            val rect = abs(input[i])
            env += if (rect > env) (rect - env) * attack else (rect - env) * release
            val asp = shapedNoise[i] * (env / rmsIn.toFloat()).coerceIn(0f, 3.5f) * 0.45f
            out[i] = if (whisper) {
                hpVoice[i] * (1f - 0.68f * blend) + asp * blend * 1.15f
            } else {
                input[i] * (1f - blend * 0.3f) + asp * blend
            }
        }
        return out
    }

    fun applyGrit(input: FloatArray, grit: Float): FloatArray {
        if (grit <= 0.03f) return input
        val drive = 1.0 + grit * 4.2
        val norm = tanh(drive)
        val mix = (grit * 0.55f).coerceIn(0f, 0.65f)
        return FloatArray(input.size) { i ->
            val sat = (tanh(input[i] * drive + 0.06 * grit) / norm).toFloat()
            input[i] * (1f - mix * 0.4f) + sat * mix * 0.75f
        }
    }

    fun applyTremolo(input: FloatArray, sr: Int, tremolo: Float): FloatArray {
        if (tremolo <= 0.03f) return input
        val depth = (tremolo * 0.25f).coerceIn(0f, 0.30f)
        return FloatArray(input.size) { i ->
            val t = i.toDouble() / sr
            val lfo = 0.65 * sin(2.0 * PI * 5.6 * t) + 0.35 * sin(2.0 * PI * 7.3 * t + 1.0)
            input[i] * (1f + depth * lfo.toFloat())
        }
    }

    fun applyCompressor(input: FloatArray, sr: Int, amount: Float): FloatArray {
        if (amount <= 0.03f || input.isEmpty()) return input
        val threshLin = dbToLin(-14f - amount * 11f)
        val ratio = 1.6f + amount * 3.0f
        val rel = 1f - exp(-1f / (sr * 0.06f))
        var env = 0f
        val out = FloatArray(input.size)
        var rmsIn = 0.0
        var rmsOut = 0.0
        for (i in input.indices) {
            val x = input[i]
            rmsIn += x * x
            val ax = abs(x)
            env = if (ax > env) ax else env + (ax - env) * rel
            val gain = if (env > threshLin) {
                (threshLin / env).pow(1f - 1f / ratio)
            } else 1f
            val y = x * gain
            out[i] = y
            rmsOut += y * y
        }
        val makeup = (sqrt(rmsIn / max(1, input.size) + 1e-9) / sqrt(rmsOut / max(1, input.size) + 1e-9))
            .toFloat().coerceIn(0.8f, 2.6f)
        for (i in out.indices) out[i] = (out[i] * makeup).coerceIn(-1f, 1f)
        return out
    }

    fun applyTelephoneOrRadio(input: FloatArray, sr: Int, telephone: Boolean, radio: Boolean): FloatArray {
        if (telephone) {
            val bp = applyBandpass(input, sr, 1300f, q = 0.52f)
            return FloatArray(bp.size) { i -> (tanh(bp[i] * 2.1) * 0.72).toFloat() }
        }
        if (radio) {
            var y = applyHighpass(input, sr, 140f)
            y = applyShelf(y, sr, 2400f, 3.2f, isLow = false)
            return applyCompressor(y, sr, 0.72f)
        }
        return input
    }

    fun applyEmphasisSwells(input: FloatArray, text: String): FloatArray {
        val regex = Regex("\\*([^*]+)\\*")
        val matches = regex.findAll(text).toList()
        if (matches.isEmpty() || input.isEmpty()) return input
        val total = max(1, text.length).toFloat()
        val out = input.copyOf()
        for (m in matches) {
            val i0 = ((m.range.first / total) * input.size).toInt().coerceIn(0, input.size - 1)
            val i1 = ((m.range.last / total) * input.size).toInt().coerceIn(i0 + 1, input.size)
            val len = max(1, i1 - i0)
            for (k in 0 until len) {
                val bump = 1f + 0.25f * sin(PI * k / len).toFloat()
                out[i0 + k] *= bump
            }
        }
        return out
    }

    fun applyFades(input: FloatArray, sr: Int, fadeInMs: Float = 8f, fadeOutMs: Float = 16f): FloatArray {
        val out = input.copyOf()
        val fi = min(out.size / 2, (sr * fadeInMs / 1000f).toInt())
        val fo = min(out.size / 2, (sr * fadeOutMs / 1000f).toInt())
        for (i in 0 until fi) {
            out[i] *= (0.5 * (1.0 - cos(PI * i / fi))).toFloat()
        }
        for (i in 0 until fo) {
            out[out.size - 1 - i] *= (0.5 * (1.0 - cos(PI * i / fo))).toFloat()
        }
        return out
    }

    /**
     * Lush lightweight stereo Schroeder comb reverb with constant-power panning.
     */
    fun toStereoReverbAndPan(mono: FloatArray, sr: Int, reverbPreset: String, mixOverride: Float?, pan: Float): StereoBuffer {
        val (decay, defaultMix) = when (reverbPreset) {
            "dry", "phone" -> 0f to 0f
            "studio" -> 0.28f to 0.06f
            "room" -> 0.52f to 0.12f
            "hall" -> 0.72f to 0.20f
            "cathedral" -> 0.84f to 0.30f
            "outdoor" -> 0.35f to 0.07f
            "radio" -> 0.22f to 0.04f
            else -> 0.28f to 0.06f
        }
        val wetMix = (mixOverride ?: defaultMix).coerceIn(0f, 0.75f)
        val n = mono.size
        val left = FloatArray(n)
        val right = FloatArray(n)

        if (wetMix <= 0.005f || decay <= 0.05f) {
            mono.copyInto(left)
            mono.copyInto(right)
        } else {
            val scale = sr / 24000f
            val d1 = max(32, (719 * scale).toInt())
            val d2 = max(32, (997 * scale).toInt())
            val d3 = max(32, (1327 * scale).toInt())
            val d4 = max(32, (1693 * scale).toInt())
            val cL1 = FloatArray(d1); val cL2 = FloatArray(d2)
            val cR1 = FloatArray(d3); val cR2 = FloatArray(d4)
            var p1 = 0; var p2 = 0; var p3 = 0; var p4 = 0
            var lpL = 0f; var lpR = 0f
            val damp = 0.35f

            for (i in 0 until n) {
                val x = mono[i]
                val wL1 = cL1[p1]; val wL2 = cL2[p2]
                lpL = wL1 * (1f - damp) + lpL * damp
                cL1[p1] = x + lpL * decay
                cL2[p2] = x + wL2 * (decay * 0.9f)
                if (++p1 >= d1) p1 = 0
                if (++p2 >= d2) p2 = 0

                val wR1 = cR1[p3]; val wR2 = cR2[p4]
                lpR = wR1 * (1f - damp) + lpR * damp
                cR1[p3] = x + lpR * decay
                cR2[p4] = x + wR2 * (decay * 0.9f)
                if (++p3 >= d3) p3 = 0
                if (++p4 >= d4) p4 = 0

                val wetL = (wL1 + wL2) * 0.45f
                val wetR = (wR1 + wR2) * 0.45f
                left[i] = x * (1f - wetMix * 0.25f) + wetL * wetMix
                right[i] = x * (1f - wetMix * 0.25f) + wetR * wetMix
            }
        }

        // Constant-power panning
        val p = pan.coerceIn(-1f, 1f)
        if (abs(p) > 0.01f) {
            val angle = (p + 1.0) * PI / 4.0
            val lG = (cos(angle) * sqrt(2.0)).toFloat().coerceAtMost(1.3f)
            val rG = (sin(angle) * sqrt(2.0)).toFloat().coerceAtMost(1.3f)
            for (i in 0 until n) {
                left[i] *= lG
                right[i] *= rG
            }
        }
        return StereoBuffer(left, right, sr)
    }

    fun synthesizeVocalCue(cue: String, sr: Int, seed: Long = 99L): FloatArray {
        if (cue == "none" || cue.isBlank()) return FloatArray(0)
        val (dur, freq, amp) = when (cue) {
            "inhale" -> Triple(0.32f, 2100f, 0.08f)
            "exhale" -> Triple(0.45f, 1400f, 0.07f)
            "sigh" -> Triple(0.68f, 1150f, 0.085f)
            "gasp" -> Triple(0.22f, 2600f, 0.12f)
            else -> Triple(0.24f, 1800f, 0.05f)
        }
        val n = (sr * dur).toInt()
        val rng = Random(seed)
        val white = FloatArray(n) { rng.nextGaussian().toFloat() }
        val filtered = applyBandpass(white, sr, freq, q = 0.6f)
        var peak = 1e-6f
        for (i in 0 until n) {
            val t = i.toFloat() / max(1, n - 1)
            val env = if (cue == "sigh") sin(PI * t.pow(0.5f)).toFloat() * exp(-1.5f * t) else sin(PI * t).toFloat().pow(1.4f)
            filtered[i] *= env
            if (abs(filtered[i]) > peak) peak = abs(filtered[i])
        }
        for (i in 0 until n) filtered[i] = filtered[i] / peak * amp
        return filtered
    }

    fun generateAmbience(preset: String, frames: Int, sr: Int, seed: Long = 77L): StereoBuffer {
        if (preset == "none" || frames <= 0) {
            return StereoBuffer(FloatArray(frames), FloatArray(frames), sr)
        }
        val rng = Random(seed)
        fun pinkNoise(n: Int): FloatArray {
            val out = FloatArray(n)
            var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
            for (i in 0 until n) {
                val w = rng.nextGaussian()
                b0 = 0.997 * b0 + w * 0.029
                b1 = 0.985 * b1 + w * 0.032
                b2 = 0.950 * b2 + w * 0.048
                out[i] = (b0 + b1 + b2 + w * 0.015).toFloat()
            }
            return out
        }

        val left: FloatArray
        val right: FloatArray
        when (preset) {
            "warm_room" -> {
                left = applyLowpass(pinkNoise(frames), sr, 360f)
                right = applyLowpass(pinkNoise(frames), sr, 360f)
            }
            "rain" -> {
                left = applyBandpass(pinkNoise(frames), sr, 1800f, q = 0.45f)
                right = applyBandpass(pinkNoise(frames), sr, 2050f, q = 0.45f)
            }
            "vinyl" -> {
                left = applyLowpass(pinkNoise(frames), sr, 1400f)
                right = applyLowpass(pinkNoise(frames), sr, 1400f)
                val pops = max(1, (frames / sr * 5))
                repeat(pops) {
                    val idx = rng.nextInt(frames)
                    left[idx] += 0.35f + rng.nextFloat() * 0.4f
                    right[idx] += 0.25f + rng.nextFloat() * 0.35f
                }
            }
            "cinematic_drone" -> {
                left = FloatArray(frames)
                right = FloatArray(frames)
                for (i in 0 until frames) {
                    val t = i.toDouble() / sr
                    val swell = 0.72 + 0.28 * sin(2.0 * PI * 0.09 * t)
                    left[i] = ((0.5 * sin(2 * PI * 55.0 * t) + 0.3 * sin(2 * PI * 82.4 * t) + 0.2 * sin(2 * PI * 110.2 * t)) * swell).toFloat()
                    right[i] = ((0.5 * sin(2 * PI * 55.08 * t + 0.4) + 0.3 * sin(2 * PI * 82.3 * t + 1.0) + 0.2 * sin(2 * PI * 109.8 * t)) * swell).toFloat()
                }
            }
            "wind" -> {
                val l0 = applyBandpass(pinkNoise(frames), sr, 420f, q = 0.7f)
                val r0 = applyBandpass(pinkNoise(frames), sr, 460f, q = 0.7f)
                left = FloatArray(frames) { i ->
                    val g = 0.45f + 0.55f * (0.5f + 0.5f * sin(2.0 * PI * 0.14 * i / sr).toFloat())
                    l0[i] * g
                }
                right = FloatArray(frames) { i ->
                    val g = 0.45f + 0.55f * (0.5f + 0.5f * sin(2.0 * PI * 0.14 * i / sr + 0.6).toFloat())
                    r0[i] * g
                }
            }
            "cafe_hum" -> {
                left = applyBandpass(pinkNoise(frames), sr, 500f, q = 0.6f)
                right = applyBandpass(pinkNoise(frames), sr, 540f, q = 0.6f)
            }
            else -> return StereoBuffer(FloatArray(frames), FloatArray(frames), sr)
        }

        // Normalize bed RMS to ~0.16
        var sq = 0.0
        for (v in left) sq += v * v
        val rms = sqrt(sq / max(1, frames)) + 1e-6
        val norm = (0.16 / rms).toFloat()
        for (i in 0 until frames) {
            left[i] = (left[i] * norm).coerceIn(-1f, 1f)
            right[i] = (right[i] * norm).coerceIn(-1f, 1f)
        }
        return StereoBuffer(left, right, sr)
    }

    fun mixAmbienceWithDucking(
        speech: StereoBuffer,
        ambience: StereoBuffer,
        volumeDb: Float,
        duckingDb: Float,
        fadeInMs: Int,
        fadeOutMs: Int,
    ): StereoBuffer {
        val n = speech.frameCount
        val baseG = dbToLin(volumeDb)
        val duckG = dbToLin(duckingDb)
        val sr = speech.sampleRate
        val fi = min(n / 2, (sr * fadeInMs / 1000f).toInt())
        val fo = min(n / 2, (sr * fadeOutMs / 1000f).toInt())
        val rel = 1f - exp(-1f / (sr * 0.14f))
        var env = 0f
        val outL = FloatArray(n)
        val outR = FloatArray(n)
        for (i in 0 until n) {
            val spMag = (abs(speech.left[i]) + abs(speech.right[i])) * 0.5f
            env = if (spMag > env) env + (spMag - env) * 0.02f else env + (spMag - env) * rel
            val active = ((env - 0.015f) / 0.055f).coerceIn(0f, 1f)
            var fade = 1f
            if (i < fi && fi > 0) fade *= i.toFloat() / fi
            if (i > n - fo && fo > 0) fade *= (n - i).toFloat() / fo
            val g = baseG * (1f - active * (1f - duckG)) * fade
            outL[i] = speech.left[i] + ambience.left[i % ambience.frameCount] * g
            outR[i] = speech.right[i] + ambience.right[i % ambience.frameCount] * g
        }
        return StereoBuffer(outL, outR, sr)
    }

    fun masterNormalizeAndLimit(buffer: StereoBuffer, peakDb: Float = -1.0f): StereoBuffer {
        val n = buffer.frameCount
        if (n == 0) return buffer
        var sq = 0.0
        var peak = 0f
        for (i in 0 until n) {
            val m = max(abs(buffer.left[i]), abs(buffer.right[i]))
            if (m > peak) peak = m
            sq += (buffer.left[i] * buffer.left[i] + buffer.right[i] * buffer.right[i]) * 0.5
        }
        if (peak < 1e-6f) return buffer
        val rms = sqrt(sq / n).toFloat()
        val ceiling = dbToLin(peakDb)
        // Target comfortable broadcast RMS (~ -17 dBFS) clamped by true peak ceiling
        val desiredGain = (dbToLin(-17f) / rms).coerceIn(0.4f, 4.0f)
        val gain = min(desiredGain, ceiling / peak)
        val outL = FloatArray(n) { (buffer.left[it] * gain).coerceIn(-ceiling, ceiling) }
        val outR = FloatArray(n) { (buffer.right[it] * gain).coerceIn(-ceiling, ceiling) }
        return StereoBuffer(outL, outR, buffer.sampleRate)
    }

    fun computeWaveformPeaks(buffer: StereoBuffer, bars: Int = 96): List<Float> {
        if (buffer.frameCount == 0) return List(bars) { 0f }
        val chunk = max(1, buffer.frameCount / bars)
        val raw = FloatArray(bars)
        var maxP = 1e-5f
        for (b in 0 until bars) {
            val s = b * chunk
            val e = min(buffer.frameCount, s + chunk)
            var p = 0f
            for (i in s until e) {
                val m = max(abs(buffer.left[i]), abs(buffer.right[i]))
                if (m > p) p = m
            }
            raw[b] = p
            if (p > maxP) maxP = p
        }
        return raw.map { (it / maxP).coerceIn(0f, 1f) }
    }

    fun processSegment(
        raw: AudioBuffer,
        targetSr: Int,
        preset: ExpressionPreset,
        intensity: Float,
        castPitchSt: Float,
        castSpeed: Float,
        segPitchSt: Float,
        segSpeed: Float,
        segContour: String,
        segPitchRange: Float?,
        segVolumeDb: Float,
        segReverb: String?,
        segReverbMix: Float?,
        whisperOverride: Boolean?,
        breathinessOverride: Float?,
        gritOverride: Float?,
        tremoloOverride: Float?,
        warmthOverride: Float?,
        brightnessOverride: Float?,
        telephone: Boolean,
        radio: Boolean,
        pan: Float,
        vocalCue: String,
        cuePosition: String,
        text: String,
        seed: Long,
    ): StereoBuffer {
        val scale = intensity.coerceIn(0f, 1.5f)
        val resampled = resample(raw.samples, raw.sampleRate, targetSr)
        var mono = trimSilence(resampled, targetSr)

        val totalPitch = (castPitchSt + preset.pitchShiftSemitones * scale + segPitchSt).coerceIn(-12f, 12f)
        val totalSpeed = (castSpeed * (1f + (preset.speed - 1f) * scale) * segSpeed).coerceIn(0.45f, 2.5f)
        val contour = if (segContour == "auto") detectAutoContour(text, preset.pitchContour) else segContour
        val pitchRange = segPitchRange ?: (preset.pitchRangeSemitones * scale)

        mono = applyPitchContourAndSpeed(mono, targetSr, totalPitch, totalSpeed, contour, pitchRange)
        mono = applyEmphasisSwells(mono, text)

        val breath = breathinessOverride ?: (preset.breathiness * scale.coerceAtMost(1.2f))
        val whisper = whisperOverride ?: (preset.whisper && scale >= 0.3f)
        val grit = gritOverride ?: (preset.grit * scale.coerceAtMost(1.3f))
        val tremolo = tremoloOverride ?: (preset.tremolo * scale.coerceAtMost(1.3f))
        val warmth = warmthOverride ?: (preset.warmth * scale.coerceAtMost(1.25f))
        val bright = brightnessOverride ?: (preset.brightness * scale.coerceAtMost(1.25f))

        mono = applyWhisperAndBreathiness(mono, targetSr, breath, whisper, seed)
        mono = applyGrit(mono, grit)
        mono = applyTremolo(mono, targetSr, tremolo)
        mono = applyTelephoneOrRadio(mono, targetSr, telephone, radio)
        mono = applyShelf(mono, targetSr, 230f, warmth * 4.5f, isLow = true)
        mono = applyShelf(mono, targetSr, 4200f, bright * 4.5f, isLow = false)
        mono = applyCompressor(mono, targetSr, preset.compression)

        val cueAudio = synthesizeVocalCue(vocalCue, targetSr, seed + 33)
        if (cueAudio.isNotEmpty()) {
            val gap = FloatArray((targetSr * 0.06f).toInt())
            mono = if (cuePosition == "after") {
                mono + gap + cueAudio
            } else {
                cueAudio + gap + mono
            }
        }

        val gain = dbToLin((preset.volumeDb * scale + segVolumeDb).coerceIn(-24f, 12f))
        if (abs(gain - 1f) > 0.02f) {
            for (i in mono.indices) mono[i] = (mono[i] * gain).coerceIn(-0.98f, 0.98f)
        }
        mono = applyFades(mono, targetSr)

        return toStereoReverbAndPan(
            mono = mono,
            sr = targetSr,
            reverbPreset = segReverb ?: preset.reverb,
            mixOverride = segReverbMix ?: preset.reverbMix,
            pan = pan,
        )
    }
}
