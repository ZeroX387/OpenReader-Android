package com.openreader

import android.content.*
import android.media.*
import android.os.*
import android.speech.tts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale

internal fun nextSpeech(text: String, offset: Int): TextRange? {
    var start = offset.coerceIn(0, text.length)
    while (start < text.length && text[start].isWhitespace()) start++
    if (start == text.length) return null
    var end = start
    var space = start
    while (end < text.length && end - start < 320) {
        val c = text[end++]
        if (c in ".?!。！？\n") return TextRange(start, end)
        if (c.isWhitespace()) space = end
    }
    if (end < text.length && space > start) end = space
    if (text[end - 1].isHighSurrogate() && end < text.length) end--
    return TextRange(start, end)
}

internal class Narrator(context: Context, private val text: String, private val mark: (Int, Int) -> Unit) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("openreader", 0)
    private val handler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var disposed = false
    private var token = 0L
    private var cursor = 0
    private val audio = app.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ if (it < 0) pause() }, handler).build()
    var voices by mutableStateOf(emptyList<Voice>())
    var selected by mutableStateOf<Voice?>(null)
    var speed by mutableFloatStateOf(prefs.getFloat("speechRate", 1f))
    var highlight by mutableStateOf<TextRange?>(null)
    @Volatile internal var generatedAudio = false
    var playing by mutableStateOf(false)
    var ready by mutableStateOf(false)
    var failed by mutableStateOf(false)

    fun prepare() {
        if (tts != null) return
        handler.postDelayed({ if (!disposed && !ready) ready = true }, 12000)
        tts = TextToSpeech(app) { status ->
            handler.post {
                val engine = tts ?: return@post
                if (disposed) return@post
                if (status == TextToSpeech.SUCCESS) {
                    voices = engine.voices.orEmpty().filter { !it.isNetworkConnectionRequired &&
                        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                        .sortedBy { it.locale.toLanguageTag() + it.name }
                    selected = voices.firstOrNull { it.name == prefs.getString("speechVoice", "") }
                        ?: voices.firstOrNull { it.locale.language == Locale.getDefault().language }
                        ?: voices.firstOrNull()
                    engine.setAudioAttributes(attributes)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String) = Unit
                        override fun onAudioAvailable(id: String, audio: ByteArray) {
                            if (BuildConfig.DEBUG && !generatedAudio && audio.any { it.toInt() != 0 }) generatedAudio = true
                        }
                        override fun onDone(id: String) { handler.post {
                            if (playing && id == token.toString()) speak(highlight?.end ?: cursor)
                        } }
                        override fun onError(id: String) { handler.post {
                            if (playing && id == token.toString()) fail()
                        } }
                        override fun onRangeStart(id: String, start: Int, end: Int, frame: Int) {
                            handler.post {
                                if (playing && id == token.toString()) {
                                    val block = highlight ?: return@post
                                    if (start in 0 until block.end - block.start) {
                                        cursor = block.start + start
                                        mark(cursor, block.end)
                                    }
                                }
                            }
                        }
                    })
                }
                ready = true
            }
        }
    }

    fun play(position: Int) {
        val engine = tts ?: return
        val voice = selected ?: return
        if (disposed || playing) return
        generatedAudio = false
        failed = false
        if (voice.isNetworkConnectionRequired || engine.setVoice(voice) != TextToSpeech.SUCCESS ||
            engine.voice?.name != voice.name || engine.voice?.isNetworkConnectionRequired != false ||
            engine.setSpeechRate(speed) != TextToSpeech.SUCCESS) return fail()
        SpeechService.active?.takeIf { it !== this }?.stop()
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return fail()
        prefs.edit().putString("speechVoice", voice.name).putFloat("speechRate", speed).apply()
        SpeechService.active = this
        playing = true
        try {
            app.startForegroundService(Intent(app, SpeechService::class.java))
        } catch (_: RuntimeException) { return fail() }
        speak(if (highlight == null) position else cursor)
    }

    private fun speak(position: Int) {
        val part = nextSpeech(text, position) ?: return stop()
        cursor = part.start
        highlight = part
        mark(cursor, part.end)
        val options = Bundle().apply { putString(TextToSpeech.Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS, "true") }
        if (tts?.speak(text.substring(part.start, part.end), TextToSpeech.QUEUE_FLUSH,
                options, (++token).toString()) != TextToSpeech.SUCCESS) fail()
    }

    private fun fail() { stop(); failed = true }
    fun pause() {
        token++
        if (playing) {
            playing = false
            tts?.stop()
            audio.abandonAudioFocusRequest(focus)
        }
        if (SpeechService.active === this) {
            SpeechService.active = null
            app.stopService(Intent(app, SpeechService::class.java))
        }
    }
    fun stop() { pause(); highlight = null }
    fun dispose() { disposed = true; stop(); tts?.shutdown(); tts = null }
}

@Composable
internal fun rememberNarrator(text: String, key: String, mark: (Int, Int) -> Unit): Narrator {
    val context = LocalContext.current
    val update by rememberUpdatedState(mark)
    val narrator = remember(key, text) { Narrator(context, text) { a, b -> update(a, b) } }
    DisposableEffect(narrator) { onDispose { narrator.dispose() } }
    return narrator
}

@Composable
internal fun SpeechMenu(n: Narrator, position: Int, close: () -> Unit) {
    LaunchedEffect(n) { n.prepare() }
    var choosing by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = close, title = { Text(uiString(R.string.listen)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!n.ready) Text(uiString(R.string.rc_loading))
                else if (n.voices.isEmpty()) Text(uiString(R.string.voice_missing))
                else {
                    if (n.failed) Text(uiString(R.string.speech_error))
                    Text(uiString(R.string.offline_voice))
                    TextButton(enabled = !n.playing, onClick = { choosing = !choosing }) {
                        Text(n.selected?.let { it.locale.displayName + " · " + it.name }.orEmpty())
                    }
                    if (choosing) n.voices.forEach { v ->
                        TextButton(onClick = { n.selected = v; choosing = false }) {
                            Text(v.locale.displayName + " · " + v.name)
                        }
                    }
                    Text(uiString(R.string.rate) + " " + String.format("%.1f×", n.speed))
                    Slider(n.speed, { n.speed = it }, enabled = !n.playing, valueRange = 0.5f..2f, steps = 14)
                    if (n.highlight != null) TextButton(onClick = { n.stop(); close() }) {
                        Text(uiString(R.string.speech_stop))
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(uiString(R.string.ui_close)) } },
        confirmButton = {
            if (n.selected != null) TextButton(onClick = {
                if (n.playing) n.pause() else { n.play(position); if (n.playing) close() }
            }) { Text(uiString(if (n.playing) R.string.speech_pause else if (n.highlight != null)
                R.string.speech_resume else R.string.listen)) }
        })
}
