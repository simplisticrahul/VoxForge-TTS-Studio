package com.voxforge.studio.engine

import android.util.Base64
import com.voxforge.studio.audio.AudioBuffer
import com.voxforge.studio.audio.WavCodec
import com.voxforge.studio.model.EngineConfig
import com.voxforge.studio.model.ExpressionPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

object CloudAndCustomTtsClient {
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val SSML_MEDIA = "application/ssml+xml; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun synthesizeOpenAi(
        text: String,
        voice: String,
        preset: ExpressionPreset,
        direction: String?,
        config: EngineConfig,
    ): AudioBuffer = withContext(Dispatchers.IO) {
        val baseUrl = config.openaiBaseUrl.trim().trimEnd('/').ifBlank { "https://api.openai.com/v1" }
        val apiKey = config.openaiApiKey.trim().ifBlank { "not-required" }
        val model = config.openaiModel.trim().ifBlank { "gpt-4o-mini-tts" }
        val chosenVoice = if (voice.isBlank() || voice == "auto") "coral" else voice

        val payload = JSONObject()
            .put("model", model)
            .put("voice", chosenVoice)
            .put("input", text)
            .put("response_format", "wav")
        val instr = direction?.takeIf { it.isNotBlank() } ?: preset.openaiInstruction
        if (instr.isNotBlank() && model.contains("mini-tts")) {
            payload.put("instructions", instr)
        }

        val req = Request.Builder()
            .url("$baseUrl/audio/speech")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        client.newCall(req).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) {
                throw RuntimeException("OpenAI TTS HTTP ${resp.code}: ${bytes.decodeToString().take(240)}")
            }
            WavCodec.decodeBytes(bytes)
        }
    }

    suspend fun synthesizeElevenLabs(
        text: String,
        voice: String,
        preset: ExpressionPreset,
        intensity: Float,
        config: EngineConfig,
    ): AudioBuffer = withContext(Dispatchers.IO) {
        val key = config.elevenLabsApiKey.trim()
        require(key.isNotBlank()) { "ElevenLabs API key is not configured." }
        val voiceId = if (voice.isBlank() || voice == "auto") "21m00Tcm4TlvDq8ikWAM" else voice

        val payload = JSONObject()
            .put("text", text)
            .put("model_id", "eleven_multilingual_v2")
            .put(
                "voice_settings",
                JSONObject()
                    .put("stability", preset.elevenLabsStability.toDouble())
                    .put("similarity_boost", 0.78)
                    .put("style", (preset.elevenLabsStyle * intensity.coerceIn(0f, 1.2f)).coerceIn(0f, 1f).toDouble())
                    .put("use_speaker_boost", true)
            )

        // Request raw 16-bit PCM 24kHz directly — no MP3 decoder required on Android!
        val req = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/$voiceId?output_format=pcm_24000")
            .addHeader("xi-api-key", key)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        client.newCall(req).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) {
                throw RuntimeException("ElevenLabs HTTP ${resp.code}: ${bytes.decodeToString().take(240)}")
            }
            val frames = bytes.size / 2
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val mono = FloatArray(frames) { buf.getShort(it * 2) / 32768f }
            AudioBuffer(mono, 24000)
        }
    }

    suspend fun synthesizeAzure(
        text: String,
        voice: String,
        language: String,
        preset: ExpressionPreset,
        intensity: Float,
        config: EngineConfig,
    ): AudioBuffer = withContext(Dispatchers.IO) {
        val key = config.azureSpeechKey.trim()
        val region = config.azureSpeechRegion.trim().ifBlank { "eastus" }
        require(key.isNotBlank()) { "Azure Speech key is not configured." }
        val chosenVoice = if (voice.isBlank() || voice == "auto") "en-US-AriaNeural" else voice
        val esc = text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        val style = preset.azureStyle
        val degree = (intensity * 1.15f).coerceIn(0.1f, 2.0f)
        val inner = if (!style.isNullOrBlank() && style != "general") {
            """<mstts:express-as style="$style" styledegree="${"%.2f".format(degree)}">$esc</mstts:express-as>"""
        } else esc

        val ssml = """
            <speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis"
                   xmlns:mstts="https://www.w3.org/2001/mstts" xml:lang="$language">
              <voice name="$chosenVoice">$inner</voice>
            </speak>
        """.trimIndent()

        val req = Request.Builder()
            .url("https://$region.tts.speech.microsoft.com/cognitiveservices/v1")
            .addHeader("Ocp-Apim-Subscription-Key", key)
            .addHeader("X-Microsoft-OutputFormat", "riff-24khz-16bit-mono-pcm")
            .post(ssml.toRequestBody(SSML_MEDIA))
            .build()

        client.newCall(req).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) {
                throw RuntimeException("Azure Speech HTTP ${resp.code}: ${bytes.decodeToString().take(240)}")
            }
            WavCodec.decodeBytes(bytes)
        }
    }

    suspend fun synthesizeGoogleCloud(
        text: String,
        voice: String,
        language: String,
        config: EngineConfig,
    ): AudioBuffer = withContext(Dispatchers.IO) {
        val key = config.googleTtsApiKey.trim()
        require(key.isNotBlank()) { "Google Cloud TTS API key is not configured." }
        val chosenVoice = if (voice.isBlank() || voice == "auto") "en-US-Neural2-F" else voice
        val lang = if (chosenVoice.contains("-")) chosenVoice.split("-").take(2).joinToString("-") else language

        val payload = JSONObject()
            .put("input", JSONObject().put("text", text))
            .put("voice", JSONObject().put("languageCode", lang).put("name", chosenVoice))
            .put("audioConfig", JSONObject().put("audioEncoding", "LINEAR16").put("sampleRateHertz", 24000))

        val req = Request.Builder()
            .url("https://texttospeech.googleapis.com/v1/text:synthesize?key=$key")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        client.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw RuntimeException("Google TTS HTTP ${resp.code}: ${bodyStr.take(240)}")
            }
            val b64 = JSONObject(bodyStr).getString("audioContent")
            WavCodec.decodeBytes(Base64.decode(b64, Base64.DEFAULT))
        }
    }

    suspend fun synthesizeCustomHttp(
        text: String,
        voice: String,
        language: String,
        speed: Float,
        pitchSt: Float,
        expression: String,
        config: EngineConfig,
    ): AudioBuffer = withContext(Dispatchers.IO) {
        val url = config.customHttpUrl.trim()
        require(url.isNotBlank()) { "Custom HTTP TTS endpoint URL is not configured." }
        val safeText = JSONObject.quote(text).drop(1).dropLast(1)
        val bodyStr = config.customHttpBodyTemplate
            .replace("{text}", safeText)
            .replace("{voice}", voice)
            .replace("{language}", language)
            .replace("{speed}", "%.3f".format(speed))
            .replace("{pitch_semitones}", "%.2f".format(pitchSt))
            .replace("{expression}", expression)

        val req = Request.Builder()
            .url(url)
            .post(bodyStr.toRequestBody(JSON_MEDIA))
            .build()

        client.newCall(req).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) {
                throw RuntimeException("Custom TTS HTTP ${resp.code}: ${bytes.decodeToString().take(240)}")
            }
            val ct = resp.header("Content-Type").orEmpty()
            if (ct.contains("application/json")) {
                val b64 = JSONObject(bytes.decodeToString()).getString("audio")
                WavCodec.decodeBytes(Base64.decode(b64, Base64.DEFAULT))
            } else {
                WavCodec.decodeBytes(bytes)
            }
        }
    }

    /**
     * Optional remote render using a running VoxForge Python Server (Kokoro-82M voice blending +
     * Edge Neural 309 voices + Rubberband R3!).
     */
    suspend fun renderViaVoxForgeServer(rawJson: String, serverUrl: String): Pair<ByteArray, String?> =
        withContext(Dispatchers.IO) {
            val base = serverUrl.trim().trimEnd('/')
            require(base.isNotBlank()) { "VoxForge server URL is not configured." }
            val payload = JSONObject().put("raw_json", rawJson)
            val renderReq = Request.Builder()
                .url("$base/api/render")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            val meta = client.newCall(renderReq).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw RuntimeException("VoxForge Server HTTP ${resp.code}: ${txt.take(260)}")
                }
                JSONObject(txt)
            }
            val audioPath = meta.getString("audio_url")
            val audioBytes = client.newCall(Request.Builder().url("$base$audioPath").get().build())
                .execute().use { r ->
                    if (!r.isSuccessful) throw RuntimeException("Audio download HTTP ${r.code}")
                    r.body?.bytes() ?: ByteArray(0)
                }
            val srtText = meta.optString("srt_url").takeIf { it.isNotBlank() && it != "null" }?.let { srtPath ->
                client.newCall(Request.Builder().url("$base$srtPath").get().build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.string() else null
                }
            }
            audioBytes to srtText
        }
}
