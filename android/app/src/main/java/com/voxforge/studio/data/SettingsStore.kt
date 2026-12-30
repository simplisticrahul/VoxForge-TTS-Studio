package com.voxforge.studio.data

import android.content.Context
import com.voxforge.studio.model.EngineConfig
import com.voxforge.studio.model.RenderedExport
import org.json.JSONArray
import org.json.JSONObject

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("voxforge_prefs", Context.MODE_PRIVATE)

    fun loadConfig(): EngineConfig = EngineConfig(
        defaultEngine = prefs.getString("defaultEngine", "android_tts") ?: "android_tts",
        systemTtsPackage = prefs.getString("systemTtsPackage", "") ?: "",
        openaiApiKey = prefs.getString("openaiApiKey", "") ?: "",
        openaiBaseUrl = prefs.getString("openaiBaseUrl", "https://api.openai.com/v1") ?: "https://api.openai.com/v1",
        openaiModel = prefs.getString("openaiModel", "gpt-4o-mini-tts") ?: "gpt-4o-mini-tts",
        elevenLabsApiKey = prefs.getString("elevenLabsApiKey", "") ?: "",
        azureSpeechKey = prefs.getString("azureSpeechKey", "") ?: "",
        azureSpeechRegion = prefs.getString("azureSpeechRegion", "eastus") ?: "eastus",
        googleTtsApiKey = prefs.getString("googleTtsApiKey", "") ?: "",
        voxforgeServerUrl = prefs.getString("voxforgeServerUrl", "") ?: "",
        customHttpUrl = prefs.getString("customHttpUrl", "") ?: "",
        customHttpBodyTemplate = prefs.getString(
            "customHttpBodyTemplate",
            """{"text":"{text}","voice":"{voice}","speed":{speed},"pitch_semitones":{pitch_semitones},"expression":"{expression}","language":"{language}"}""",
        ) ?: "",
    )

    fun saveConfig(cfg: EngineConfig) {
        prefs.edit()
            .putString("defaultEngine", cfg.defaultEngine)
            .putString("systemTtsPackage", cfg.systemTtsPackage)
            .putString("openaiApiKey", cfg.openaiApiKey)
            .putString("openaiBaseUrl", cfg.openaiBaseUrl)
            .putString("openaiModel", cfg.openaiModel)
            .putString("elevenLabsApiKey", cfg.elevenLabsApiKey)
            .putString("azureSpeechKey", cfg.azureSpeechKey)
            .putString("azureSpeechRegion", cfg.azureSpeechRegion)
            .putString("googleTtsApiKey", cfg.googleTtsApiKey)
            .putString("voxforgeServerUrl", cfg.voxforgeServerUrl)
            .putString("customHttpUrl", cfg.customHttpUrl)
            .putString("customHttpBodyTemplate", cfg.customHttpBodyTemplate)
            .apply()
    }

    fun loadExports(): List<RenderedExport> {
        val raw = prefs.getString("exports", "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        RenderedExport(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            wavPath = o.getString("wavPath"),
                            srtPath = o.optString("srtPath").takeIf { it.isNotBlank() && it != "null" },
                            durationSec = o.optDouble("durationSec", 0.0).toFloat(),
                            segmentCount = o.optInt("segmentCount", 1),
                            createdAtMs = o.optLong("createdAtMs", 0L),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveExports(items: List<RenderedExport>) {
        val arr = JSONArray()
        items.take(40).forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("title", e.title)
                    .put("wavPath", e.wavPath)
                    .put("srtPath", e.srtPath ?: "")
                    .put("durationSec", e.durationSec.toDouble())
                    .put("segmentCount", e.segmentCount)
                    .put("createdAtMs", e.createdAtMs)
            )
        }
        prefs.edit().putString("exports", arr.toString()).apply()
    }
}
