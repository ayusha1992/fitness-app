package com.healthcoach.ircoach.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.healthcoach.ircoach.BuildConfig
import com.healthcoach.ircoach.coach.Gemini
import com.healthcoach.ircoach.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import android.speech.tts.Voice as TtsVoice

/**
 * Text-to-speech for the coach. Exposes [speaking] so the avatar can animate while she talks.
 *
 * By default it uses Gemini's natural AI voice (same key/relay as the chat, nothing to install).
 * If that's unavailable (offline, no key, quota used up) it falls back to the phone's own
 * text-to-speech, picking its best voice and speaking sentence by sentence.
 */
class Voice(context: Context) {
    private val app = context.applicationContext
    private val settings = Settings(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var player: MediaPlayer? = null
    private val cacheDir = File(app.cacheDir, "speech").apply { mkdirs() }
    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking
    private val _voices = MutableStateFlow<List<TtsVoice>>(emptyList())
    /** Voices available for the coach's language, best first. */
    val voices: StateFlow<List<TtsVoice>> = _voices
    private var ready = false
    private var pending: String? = null
    private var tts: TextToSpeech? = null
    private var active = 0

    init {
        val onInit = TextToSpeech.OnInitListener { status ->
            val t = tts ?: return@OnInitListener
            if (status != TextToSpeech.SUCCESS) return@OnInitListener
            // Prefer the phone's language, then English (India), then US English.
            val locale = listOf(Locale.getDefault(), Locale("en", "IN"), Locale.US).firstOrNull {
                t.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE
            } ?: return@OnInitListener
            t.language = locale
            _voices.value = rank(t.voices.orEmpty(), locale)
            t.setSpeechRate(1.0f)
            t.setPitch(1.0f)
            ready = true
            pending?.let { speakOnDevice(it) }
            pending = null
        }
        tts = runCatching { TextToSpeech(app, onInit, GOOGLE_TTS) }.getOrNull()
            ?: TextToSpeech(app, onInit)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { _speaking.value = true }
            override fun onDone(id: String?) { if (id == lastId()) _speaking.value = false }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { _speaking.value = false }
            override fun onError(id: String?, code: Int) {
                // A network voice can fail offline: fall back to the best on-device voice and carry on.
                if (code == TextToSpeech.ERROR_NETWORK || code == TextToSpeech.ERROR_NETWORK_TIMEOUT) {
                    _voices.value.firstOrNull { !it.isNetworkConnectionRequired }?.let { tts?.voice = it }
                }
                _speaking.value = false
            }
            override fun onStop(id: String?, interrupted: Boolean) { _speaking.value = false }
        })
    }

    private fun lastId() = "coach-$active-last"

    /** Uses the saved voice if it's still installed, otherwise the best available one. */
    fun applyVoice(name: String) {
        val t = tts ?: return
        val pick = _voices.value.firstOrNull { it.name == name } ?: _voices.value.firstOrNull()
        if (pick != null) t.voice = pick
    }

    /** Speaks [text] in Gemini's natural voice, falling back to the phone's voice. */
    fun speak(text: String) {
        val clean = spoken(text)
        if (clean.isBlank()) return
        stop()
        if (!naturalAvailable()) { speakOnDevice(text); return }
        job = scope.launch {
            _speaking.value = true
            val ok = runCatching { playNatural(clean, settings.speechVoice) }.getOrDefault(false)
            if (!isActive) return@launch // stopped, or replaced by a newer message
            if (!ok) speakOnDevice(text) else _speaking.value = false
        }
    }

    private fun naturalAvailable() = settings.naturalVoice && (settings.apiKey.isNotBlank() || BuildConfig.RELAY_URL.isNotBlank())

    /**
     * Fetches speech in chunks (a few sentences each) and plays them back to back, fetching the next
     * chunk while the current one plays. Returns false if nothing could be played.
     */
    private suspend fun playNatural(text: String, voice: String): Boolean {
        val gemini = Gemini(settings.apiKey, settings.model, BuildConfig.RELAY_URL, settings.deviceId)
        val chunks = chunks(text)
        var next = scope.async(Dispatchers.IO) { audioFile(gemini, chunks[0], voice) }
        for (i in chunks.indices) {
            val file = runCatching { next.await() }.getOrNull() ?: return i > 0
            if (i + 1 < chunks.size) next = scope.async(Dispatchers.IO) { audioFile(gemini, chunks[i + 1], voice) }
            play(file)
        }
        return true
    }

    /** WAV for one chunk, cached on disk so repeated messages (and previews) play instantly. */
    private fun audioFile(gemini: Gemini, text: String, voice: String): File {
        val f = File(cacheDir, "${(voice + "|" + text).hashCode().toUInt()}.wav")
        if (f.length() > 0) return f
        f.writeBytes(gemini.speech(text, voice))
        trimCache()
        return f
    }

    private fun trimCache() {
        val files = cacheDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(40).forEach { it.delete() }
    }

    private suspend fun play(file: File) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            val finish = { if (cont.isActive) cont.resume(Unit) }
            mp.setOnCompletionListener { it.release(); if (player === it) player = null; finish() }
            mp.setOnErrorListener { p, _, _ -> p.release(); if (player === p) player = null; finish(); true }
            cont.invokeOnCancellation { runCatching { mp.stop(); mp.release() } }
            runCatching { mp.setDataSource(file.path); mp.prepare(); mp.start() }.onFailure { mp.release(); finish() }
        }
    }

    /** Phone's own text-to-speech (offline fallback). */
    fun speakOnDevice(text: String, voiceName: String = settings.voiceName) {
        val clean = spoken(text)
        if (clean.isBlank()) return
        if (!ready) { pending = text; return }
        val t = tts ?: return
        t.stop()
        applyVoice(voiceName)
        active++
        val parts = sentences(clean)
        parts.forEachIndexed { i, s ->
            val id = if (i == parts.lastIndex) lastId() else "coach-$active-$i"
            t.speak(s, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, Bundle(), id)
            if (i < parts.lastIndex) t.playSilentUtterance(PAUSE_MS, TextToSpeech.QUEUE_ADD, "pause-$active-$i")
        }
    }

    /** Plays a sample of a Gemini voice. */
    fun previewNatural(voice: String) {
        stop()
        job = scope.launch {
            _speaking.value = true
            runCatching { playNatural(SAMPLE, voice) }
            if (isActive) _speaking.value = false
        }
    }

    /** Plays a short sample of a phone voice so the user can pick one they like. */
    fun preview(voiceName: String) {
        stop()
        speakOnDevice(voiceName = voiceName, text = "Hi! I'm your coach. Let's have a lovely, balanced day of eating together.")
    }

    fun stop() {
        job?.cancel(); job = null
        player?.let { runCatching { it.stop(); it.release() } }; player = null
        tts?.stop(); _speaking.value = false
    }
    fun shutdown() { stop(); scope.cancel(); tts?.shutdown(); tts = null }

    companion object {
        private const val GOOGLE_TTS = "com.google.android.tts"
        private const val PAUSE_MS = 180L
        private const val SAMPLE = "Hi! I'm your coach. Let's have a lovely, balanced day of eating together."

        /** Groups sentences into chunks of up to ~350 characters; the first is kept short so speech starts quickly. */
        fun chunks(text: String): List<String> {
            val out = mutableListOf<String>()
            var cur = StringBuilder()
            for (s in sentences(text)) {
                val limit = if (out.isEmpty()) 160 else 350
                if (cur.isNotEmpty() && cur.length + s.length + 1 > limit) { out += cur.toString(); cur = StringBuilder() }
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(s)
            }
            if (cur.isNotEmpty()) out += cur.toString()
            return out
        }
        private val EMOJI = Regex("[\\p{So}\\p{Cs}\\u200d\\ufe0f]")

        /** Best-sounding voices first: same language/region, highest quality, neural, female, low latency. */
        fun rank(all: Collection<TtsVoice>, locale: Locale): List<TtsVoice> = all
            .filter { it.locale.language == locale.language && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            .sortedWith(
                compareByDescending<TtsVoice> { it.locale.country == locale.country }
                    .thenByDescending { it.quality }
                    .thenByDescending { it.isNetworkConnectionRequired } // Google's network voices are the neural ones
                    .thenByDescending { looksFemale(it.name) }
                    .thenBy { it.latency }
                    .thenBy { it.name },
            )

        // Google voice names look like "en-in-x-ena-network"; these ids are the female ones.
        private val FEMALE = Regex("-x-(ena|enc|tpc|sfg|iob|iog|tpf|cxx|ahp)-|female", RegexOption.IGNORE_CASE)
        fun looksFemale(name: String) = FEMALE.containsMatchIn(name)

        /** A friendly label for a voice, e.g. "Voice 2 · English (India) · HD · online". */
        fun label(v: TtsVoice, index: Int): String = buildString {
            append("Voice ${index + 1} · ").append(v.locale.displayName)
            if (v.quality >= TtsVoice.QUALITY_VERY_HIGH) append(" · HD")
            if (v.isNetworkConnectionRequired) append(" · online")
        }

        /** Splits into sentences so the engine phrases each one naturally, merging fragments that are too short. */
        fun sentences(text: String): List<String> {
            val raw = text.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
            val out = mutableListOf<String>()
            for (s in raw) {
                if (out.isNotEmpty() && (out.last().length < 25 || s.length < 12)) out[out.lastIndex] = out.last() + " " + s
                else out += s
            }
            // TextToSpeech has an input cap (~4000 chars) per utterance.
            return out.flatMap { it.chunked(3900) }
        }

        /** Strips markdown and emoji and turns list bullets into pauses so the reply sounds natural. */
        fun spoken(text: String): String = text
            .replace("*", "")
            .replace(EMOJI, "")
            .replace(Regex("(?m)^\\s*[-•]\\s*"), "")
            .replace(Regex("(?m)^\\s*(\\d+)[.)]\\s+"), "$1, ")
            .replace(Regex("([^.!?:,\\s])\\s*\\n+"), "$1. ")
            .replace("\n", " ")
            .replace("kcal", "calories")
            .replace(Regex("(\\d)\\s?g\\b"), "$1 grams")
            .replace(Regex("(\\d)\\s?ml\\b"), "$1 millilitres")
            .replace(Regex("(\\d)\\s?kg\\b"), "$1 kilos")
            .replace(Regex("\\bIR\\b"), "I R")
            .replace(Regex("(\\d)\\s?-\\s?(\\d)"), "$1 to $2")
            .replace("&", " and ")
            .replace(Regex("(?<=[A-Za-z])/(?=[A-Za-z])"), " or ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
