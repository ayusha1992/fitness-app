package com.healthcoach.ircoach.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.healthcoach.ircoach.MainActivity
import com.healthcoach.ircoach.coach.CoachEngine
import com.healthcoach.ircoach.coach.CoachException
import com.healthcoach.ircoach.data.ChatMessage
import com.healthcoach.ircoach.data.Db
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val db = Db.get(app)
    private val engine = CoachEngine(app)
    private val settings = com.healthcoach.ircoach.data.Settings(app)
    private val voice = Voice(app)
    /** True while the coach is talking; drives the avatar animation. */
    val speaking: StateFlow<Boolean> = voice.speaking
    private val _voiceOn = MutableStateFlow(settings.voiceReplies)
    val voiceOn: StateFlow<Boolean> = _voiceOn

    fun toggleVoice() {
        _voiceOn.value = !_voiceOn.value
        settings.voiceReplies = _voiceOn.value
        if (!_voiceOn.value) voice.stop()
    }
    fun stopTalking() = voice.stop()
    fun speakLast() { _messages.value.lastOrNull { it.role == "assistant" }?.let { voice.speak(it.text) } }

    override fun onCleared() { voice.shutdown() }

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages
    private val _weights = MutableStateFlow<List<Pair<LocalDate, Double>>>(emptyList())
    val weights: StateFlow<List<Pair<LocalDate, Double>>> = _weights
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _options = MutableStateFlow<List<String>>(emptyList())
    /** Quick-reply buttons for the current checklist question (empty when none). */
    val options: StateFlow<List<String>> = _options
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    init {
        viewModelScope.launch { withContext(Dispatchers.IO) { engine.startIntakeIfNew() }; reload() }
        reload()
        viewModelScope.launch { MainActivity.refresh.collect { reload() } }
    }

    fun reload() =
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                _messages.value = db.allMessages()
                _weights.value = db.recentWeights(90)
                _options.value = engine.pendingOptions()
            }
        }

    fun clearError() { _error.value = null }

    fun send(text: String) = run { engine.onText(text.trim()) }

    fun sendPhoto(uri: Uri, caption: String) = run {
        val ctx = getApplication<Application>()
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (w, h) = info.size.width to info.size.height
            val scale = MAX_SIDE.toFloat() / maxOf(w, h)
            if (scale < 1f) d.setTargetSize((w * scale).toInt(), (h * scale).toInt())
        }
        val jpeg = ByteArrayOutputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it); it.toByteArray() }
        val dir = File(ctx.filesDir, "photos").apply { mkdirs() }
        val file = File(dir, "meal_${System.currentTimeMillis()}.jpg").apply { writeBytes(jpeg) }
        engine.onPhoto(jpeg, file.absolutePath, caption.trim())
    }

    /** A lab report as a PDF (first pages rendered to images) or a photo. */
    fun sendReport(uri: Uri, caption: String) = run {
        val ctx = getApplication<Application>()
        val mime = ctx.contentResolver.getType(uri) ?: ""
        val bitmaps: List<Bitmap> = if (mime == "application/pdf" || uri.toString().endsWith(".pdf", true)) renderPdf(ctx, uri)
        else listOf(ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = MAX_SIDE.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1f) d.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
        })
        if (bitmaps.isEmpty()) throw CoachException("Couldn't open that file. Try a PDF or a clear photo.")
        val dir = File(ctx.filesDir, "photos").apply { mkdirs() }
        val jpegs = bitmaps.map { b -> ByteArrayOutputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it); it.toByteArray() } }
        val stamp = System.currentTimeMillis()
        val paths = jpegs.mapIndexed { i, j -> File(dir, "report_${stamp}_$i.jpg").apply { writeBytes(j) }.absolutePath }
        engine.onReport(jpegs, paths, caption.trim())
    }

    private fun renderPdf(ctx: Application, uri: Uri): List<Bitmap> {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return emptyList()
        return pfd.use { fd ->
            android.graphics.pdf.PdfRenderer(fd).use { r ->
                (0 until minOf(r.pageCount, MAX_REPORT_PAGES)).map { i ->
                    r.openPage(i).use { page ->
                        val w = 1400
                        val h = (w.toFloat() * page.height / page.width).toInt()
                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        }
    }

    fun startIntake() = viewModelScope.launch {
        withContext(Dispatchers.IO) { engine.startIntake() }
        reload()
    }

    private fun run(block: () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        voice.stop()
        val lastId = _messages.value.lastOrNull()?.id
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: CoachException) {
                _error.value = e.message
            } catch (e: Exception) {
                _error.value = "Something went wrong: ${e.message}"
            } finally {
                _busy.value = false
                reload().join()
                if (_voiceOn.value) {
                    val fresh = _messages.value.filter { it.id > (lastId ?: 0L) && it.role == "assistant" }
                    if (fresh.isNotEmpty()) voice.speak(fresh.joinToString(". ") { it.text })
                }
            }
        }
    }

    fun clearChat() = viewModelScope.launch {
        withContext(Dispatchers.IO) { db.clearChat() }
        reload()
    }

    companion object {
        private const val MAX_SIDE = 1600
        private const val MAX_REPORT_PAGES = 4
        fun thumbnail(path: String): Bitmap? = runCatching {
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            BitmapFactory.decodeFile(path, opts)
        }.getOrNull()
    }
}
