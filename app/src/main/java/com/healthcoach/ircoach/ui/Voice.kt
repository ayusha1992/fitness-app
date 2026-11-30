package com.healthcoach.ircoach.ui

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** Text-to-speech for the coach. Exposes [speaking] so the avatar can animate while she talks. */
class Voice(context: Context) {
    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking
    private var ready = false
    private var pending: String? = null
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val t = tts ?: return@TextToSpeech
            if (status == TextToSpeech.SUCCESS) {
                // Prefer the phone's language, then English (India), then default.
                val ok = listOf(Locale.getDefault(), Locale("en", "IN"), Locale.US).firstOrNull {
                    t.setLanguage(it) >= TextToSpeech.LANG_AVAILABLE
                }
                if (ok != null) {
                    t.setSpeechRate(0.97f)
                    t.setPitch(1.08f)
                    ready = true
                    pending?.let { speak(it) }
                    pending = null
                }
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { _speaking.value = true }
            override fun onDone(id: String?) { _speaking.value = false }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { _speaking.value = false }
            override fun onStop(id: String?, interrupted: Boolean) { _speaking.value = false }
        })
    }

    fun speak(text: String) {
        val clean = spoken(text)
        if (clean.isBlank()) return
        if (!ready) { pending = text; return }
        // TextToSpeech has an input cap (~4000 chars); long replies are cut at a sentence boundary.
        tts?.speak(clean.take(3900), TextToSpeech.QUEUE_FLUSH, null, "coach")
    }

    fun stop() { tts?.stop(); _speaking.value = false }
    fun shutdown() { tts?.stop(); tts?.shutdown(); tts = null }

    companion object {
        private val EMOJI = Regex("[\\p{So}\\p{Cs}\\u200d\\ufe0f]")

        /** Strips markdown and emoji and turns list bullets into pauses so the reply sounds natural. */
        fun spoken(text: String): String = text
            .replace("*", "")
            .replace(EMOJI, "")
            .replace(Regex("(?m)^\\s*[-•]\\s*"), "")
            .replace(Regex("\\n{2,}"), ". ")
            .replace("\n", ", ")
            .replace("kcal", "calories")
            .replace(Regex("(\\d)\\s?g\\b"), "$1 grams")
            .replace(Regex("(\\d)\\s?ml\\b"), "$1 millilitres")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
