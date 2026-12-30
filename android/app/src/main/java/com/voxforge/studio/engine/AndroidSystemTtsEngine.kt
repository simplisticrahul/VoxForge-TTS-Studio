package com.voxforge.studio.engine

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.voxforge.studio.audio.AudioBuffer
import com.voxforge.studio.audio.WavCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class DeviceTtsEngine(val packageName: String, val label: String)
data class DeviceVoiceInfo(val name: String, val localeTag: String, val quality: Int)

class AndroidSystemTtsEngine(private val context: Context) {
    private val mutex = Mutex()
    private var tts: TextToSpeech? = null
    private var boundPackage: String = ""

    fun listInstalledEngines(): List<DeviceTtsEngine> {
        var probe: TextToSpeech? = null
        return try {
            probe = TextToSpeech(context.applicationContext) {}
            probe.engines.map { DeviceTtsEngine(it.name, it.label.ifBlank { it.name }) }
        } catch (_: Exception) {
            emptyList()
        } finally {
            try { probe?.shutdown() } catch (_: Exception) {}
        }
    }

    private suspend fun ensureInitialized(enginePackage: String): TextToSpeech = mutex.withLock {
        val existing = tts
        if (existing != null && boundPackage == enginePackage) return existing
        try { existing?.shutdown() } catch (_: Exception) {}
        tts = null

        val instance = withTimeout(12_000L) {
            suspendCancellableCoroutine<TextToSpeech> { cont ->
                var created: TextToSpeech? = null
                val listener = TextToSpeech.OnInitListener { status ->
                    val inst = created
                    if (status == TextToSpeech.SUCCESS && inst != null) {
                        if (cont.isActive) cont.resume(inst)
                    } else {
                        if (cont.isActive) {
                            cont.resumeWithException(IllegalStateException("Android TTS init failed (status=$status)."))
                        }
                    }
                }
                created = if (enginePackage.isNotBlank()) {
                    TextToSpeech(context.applicationContext, listener, enginePackage)
                } else {
                    TextToSpeech(context.applicationContext, listener)
                }
            }
        }
        tts = instance
        boundPackage = enginePackage
        return instance
    }

    suspend fun listVoices(enginePackage: String = ""): List<DeviceVoiceInfo> = withContext(Dispatchers.Main) {
        runCatching {
            val engine = ensureInitialized(enginePackage)
            (engine.voices ?: emptySet())
                .sortedWith(compareBy<Voice> { it.locale.toLanguageTag() }.thenByDescending { it.quality })
                .map { DeviceVoiceInfo(it.name, it.locale.toLanguageTag(), it.quality) }
        }.getOrDefault(emptyList())
    }

    suspend fun synthesizeToAudio(
        text: String,
        voiceName: String?,
        languageTag: String?,
        enginePackage: String = "",
    ): AudioBuffer = withContext(Dispatchers.Main) {
        val engine = ensureInitialized(enginePackage)
        // Always synthesize neutral speed/pitch on the device engine; VoxForgeDsp applies
        // exact pitch shift, dynamic contours, speed, and expression shaping cleanly.
        engine.setPitch(1.0f)
        engine.setSpeechRate(1.0f)

        val voices = engine.voices ?: emptySet()
        val chosenVoice = if (!voiceName.isNullOrBlank() && voiceName != "auto") {
            voices.firstOrNull { it.name.equals(voiceName, ignoreCase = true) }
        } else null

        if (chosenVoice != null) {
            engine.voice = chosenVoice
        } else if (!languageTag.isNullOrBlank()) {
            val locale = Locale.forLanguageTag(languageTag)
            engine.language = locale
        } else {
            engine.language = Locale.US
        }

        val cacheDir = File(context.cacheDir, "audio").apply { mkdirs() }
        val outFile = File(cacheDir, "tts_${UUID.randomUUID()}.wav")
        val uttId = UUID.randomUUID().toString()

        try {
            withTimeout(45_000L) {
                suspendCancellableCoroutine<Unit> { cont ->
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == uttId && cont.isActive) cont.resume(Unit)
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId == uttId && cont.isActive) {
                                cont.resumeWithException(RuntimeException("Android TTS synthesis failed."))
                            }
                        }
                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId == uttId && cont.isActive) {
                                cont.resumeWithException(RuntimeException("Android TTS synthesis error ($errorCode)."))
                            }
                        }
                    })
                    val result = engine.synthesizeToFile(text, null, outFile, uttId)
                    if (result != TextToSpeech.SUCCESS && cont.isActive) {
                        cont.resumeWithException(RuntimeException("synthesizeToFile returned error ($result)."))
                    }
                }
            }
            withContext(Dispatchers.IO) {
                WavCodec.decodeFile(outFile)
            }
        } finally {
            outFile.delete()
        }
    }

    fun release() {
        try { tts?.shutdown() } catch (_: Exception) {}
        tts = null
    }
}
