package com.example.report

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale

/** الصوت: تعرّف على الكلام (SpeechRecognizer) ونطق (TextToSpeech) من أندرويد نفسه، من غير مفاتيح. */
object Voice {
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var sr: SpeechRecognizer? = null
    var listening = false
        private set

    private val urls = Regex("https?://\\S+")
    private val noise = Regex("[\\p{So}*#`_>~|\\[\\]]")
    private val spaces = Regex("\\s+")

    // ---------- النطق ----------
    fun initTts(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val t = tts
                var r = t?.setLanguage(Locale("ar", "EG")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (r < TextToSpeech.LANG_AVAILABLE) {
                    r = t?.setLanguage(Locale("ar")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                }
                ttsReady = r >= TextToSpeech.LANG_AVAILABLE
                Report.step(if (ttsReady) "🔊 النطق العربي جاهز (نتيجة=$r)" else "⚠ مفيش صوت عربي مثبّت (نتيجة=$r)")
            } else {
                ttsReady = false
                Report.step("❌ محرك النطق ما اشتغلش (status=$status)")
            }
        }
    }

    fun cleanForSpeech(s: String): String =
        s.replace(urls, "").replace(noise, " ").replace(spaces, " ").trim()

    fun speak(text: String) {
        val clean = cleanForSpeech(text)
        if (clean.isBlank()) return
        val t = tts
        if (t == null || !ttsReady) {
            Report.step("⚠ مش هنطق: الصوت العربي مش جاهز")
            return
        }
        val chunk = clean.take(minOf(3500, TextToSpeech.getMaxSpeechInputLength()))
        Report.step("🔊 بنطق ${chunk.length} حرف")
        t.speak(chunk, TextToSpeech.QUEUE_FLUSH, null, "zill")
    }

    fun isSpeaking(): Boolean = tts?.isSpeaking == true

    fun stopSpeaking() {
        tts?.stop()
    }

    fun shutdown() {
        cancel()
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
    }

    // ---------- التعرّف على الكلام ----------
    private fun errName(code: Int): String = when (code) {
        1 -> "NETWORK_TIMEOUT"
        2 -> "NETWORK"
        3 -> "AUDIO"
        4 -> "SERVER"
        5 -> "CLIENT"
        6 -> "SPEECH_TIMEOUT (ما سمعتش كلام)"
        7 -> "NO_MATCH (ما فهمتش)"
        8 -> "RECOGNIZER_BUSY"
        9 -> "INSUFFICIENT_PERMISSIONS"
        10 -> "TOO_MANY_REQUESTS"
        11 -> "SERVER_DISCONNECTED"
        12 -> "LANGUAGE_NOT_SUPPORTED"
        13 -> "LANGUAGE_UNAVAILABLE"
        else -> "UNKNOWN"
    }

    private fun destroyLater(r: SpeechRecognizer) {
        Handler(Looper.getMainLooper()).post {
            try { r.destroy() } catch (_: Throwable) {}
            if (sr === r) sr = null
        }
    }

    fun cancel() {
        val r = sr ?: return
        listening = false
        try { r.cancel() } catch (_: Throwable) {}
        destroyLater(r)
    }

    /** لازم تتنادى من الثريد الرئيسي. */
    fun startListening(ctx: Context, onPartial: (String) -> Unit, onFinal: (String) -> Unit, onEnd: () -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            Report.step("❌ مفيش خدمة تعرّف على الكلام على الجهاز")
            onEnd()
            return
        }
        cancel()
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        sr = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { Report.step("🎤 سامعك...") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onError(error: Int) {
                listening = false
                Report.step("🎤 خطأ تعرّف: ${errName(error)} ($error)")
                destroyLater(r)
                onEnd()
            }

            override fun onResults(results: Bundle?) {
                listening = false
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                Report.step("🎤 سمعت: $t")
                destroyLater(r)
                if (t.isNotBlank()) onFinal(t)
                onEnd()
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                if (t.isNotBlank()) onPartial(t)
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        listening = true
        r.startListening(i)
    }
}
