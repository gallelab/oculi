package org.gallelab.oculi.qa

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import java.util.Locale

sealed interface TtsSpeakResult {
    data class Speaking(val localeTag: String) : TtsSpeakResult
    data class MissingSpanishVoice(val message: String) : TtsSpeakResult
    data class Unavailable(val message: String) : TtsSpeakResult
}

/**
 * 100% offline TextToSpeech wrapper with locale fallback chain:
 * `es-CO` -> `es-US` -> `es` (and `en` when English is requested).
 */
class OfflineTtsHelper(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var initialized = false
    private var initFailed = false
    private var activeLocale: Locale? = null
    private var missingSpanishData = false

    fun warmup() {
        if (tts != null || initFailed) return
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                initialized = true
                selectBestSpanishLocale()
            } else {
                initFailed = true
            }
        }
    }

    private fun selectBestSpanishLocale() {
        val engine = tts ?: return
        val candidates = listOf(
            Locale("es", "CO"),
            Locale("es", "US"),
            Locale("es"),
        )
        for (loc in candidates) {
            val res = engine.isLanguageAvailable(loc)
            if (res >= TextToSpeech.LANG_AVAILABLE) {
                engine.language = loc
                activeLocale = loc
                missingSpanishData = false
                return
            }
        }
        missingSpanishData = true
    }

    fun speak(text: String, language: QaLanguage = QaLanguage.ES): TtsSpeakResult {
        if (text.isBlank()) return TtsSpeakResult.Unavailable("Sin texto para leer.")
        if (tts == null) {
            warmup()
            return TtsSpeakResult.Unavailable("Inicializando motor de voz offline… intenta de nuevo en un segundo.")
        }
        if (initFailed) {
            return TtsSpeakResult.Unavailable("Motor TTS no disponible en este dispositivo.")
        }
        if (!initialized) {
            return TtsSpeakResult.Unavailable("Preparando voz offline…")
        }

        val engine = tts ?: return TtsSpeakResult.Unavailable("TTS no inicializado.")
        if (language == QaLanguage.EN) {
            val enRes = engine.isLanguageAvailable(Locale.US)
            if (enRes >= TextToSpeech.LANG_AVAILABLE) {
                engine.language = Locale.US
                activeLocale = Locale.US
            }
        } else {
            selectBestSpanishLocale()
            if (missingSpanishData) {
                return TtsSpeakResult.MissingSpanishVoice(
                    "Falta el paquete de voz en español offline. Instálalo en Ajustes > Síntesis de voz (es-CO / es-US / es).",
                )
            }
        }

        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS, "false")
        }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, "oculi-tts-${System.currentTimeMillis()}")
        return TtsSpeakResult.Speaking(activeLocale?.toLanguageTag() ?: "es")
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        initialized = false
    }

    companion object {
        fun buildInstallVoiceIntent(): Intent =
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
    }
}
