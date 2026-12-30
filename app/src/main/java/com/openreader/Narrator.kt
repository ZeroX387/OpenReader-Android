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
        if (c == '\n') return TextRange(start, end)
        if (c in ".?!。！？…") {
            if (c == '.' && end < text.length) {
                val previous = text.getOrNull(end - 2)
                if (previous?.isDigit() == true && text[end].isDigit()) continue
                if (previous?.isUpperCase() == true && text.getOrNull(end - 3)?.isLetter() != true &&
                    text[end].isWhitespace() && text[end] != '\n') continue
            }
            while (end < text.length && end - start < 320 && text[end] in ".?!。！？…»”\\\"") end++
            return TextRange(start, end)
        }
        if (c.isWhitespace()) space = end
    }
    if (end < text.length && space > start) end = space
    if (text[end - 1].isHighSurrogate() && end < text.length) end--
    return TextRange(start, end)
}

internal fun dialogueAt(text: String, position: Int): Boolean {
    var i = position
    while (i > 0 && text[i-1] != '\n' && position-i < 2048) i--
    if (i > 0 && text[i-1] != '\n') return false
    while (i < position && text[i] in " \t") i++
    return text.getOrNull(i) in listOf('—','–') && text.getOrNull(i+1)?.isWhitespace() == true
}

private fun Voice.local() = !isNetworkConnectionRequired &&
    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features.orEmpty()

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

    var engines by mutableStateOf(emptyList<TextToSpeech.EngineInfo>())
    var engineName by mutableStateOf(prefs.getString("speechEngine", "").orEmpty())
    var second by mutableStateOf<Voice?>(null)
    var previewing by mutableStateOf(false)
    private var generation = 0
    private var lastRole: Voice? = null
    private fun key(field: String) = if (engineName.isEmpty()) field else "$field.$engineName"

    fun chooseEngine(name: String) {
        if (playing || disposed || name == engineName) return
        pause()
        generation++
        tts?.shutdown()
        tts = null
        voices = emptyList()
        selected = null
        second = null
        ready = false
        failed = false
        engineName = name
        prefs.edit().putString("speechEngine", name).apply()
        prepare()
    }

    fun chooseVoice(v: Voice, dialogue: Boolean) {
        if (playing || v !in voices) return
        pause()
        if (dialogue) second = if (v == selected) null else v
        else {
            selected = v
            if (second == v || second?.locale?.language != v.locale.language) second = null
        }
        prefs.edit().putString(key("speechVoice"), selected?.name)
            .putString(key("speechSecond"), second?.name).apply()
    }

    fun preview(sample: String, v: Voice) {
        if (disposed || playing || v !in voices || !v.local()) return
        pause()
        val engine = tts ?: return
        failed = false
        if (engine.setVoice(v) != TextToSpeech.SUCCESS || engine.voice?.name != v.name ||
            engine.voice?.local() != true || engine.setSpeechRate(speed) != TextToSpeech.SUCCESS ||
            audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            failed = true
            return
        }
        previewing = true
        val options = Bundle().apply { putString(TextToSpeech.Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS, "true") }
        if (engine.speak(sample, TextToSpeech.QUEUE_FLUSH, options, (++token).toString()) != TextToSpeech.SUCCESS) {
            pause()
            failed = true
        }
    }

    fun prepare() {
        if (tts != null) return
        val request = ++generation
        handler.postDelayed({ if (!disposed && request == generation && !ready) ready = true }, 12000)
        tts = TextToSpeech(app, { status ->
            handler.post {
                val engine = tts ?: return@post
                if (disposed || request != generation) return@post
                engines = engine.engines.orEmpty()
                if (status == TextToSpeech.SUCCESS && (engineName.isBlank() || engines.any { it.name == engineName })) {
                    voices = engine.voices.orEmpty().filter { it.local() }
                        .sortedWith(compareByDescending<Voice> { it.quality }.thenBy { it.name })
                    selected = voices.firstOrNull { it.name == prefs.getString(key("speechVoice"), "") }
                        ?: voices.firstOrNull { it.locale.language == Locale.getDefault().language }
                        ?: voices.firstOrNull()
                    second = voices.firstOrNull { it != selected && it.locale.language == selected?.locale?.language &&
                        it.name == prefs.getString(key("speechSecond"), "") }
                    engine.setAudioAttributes(attributes)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String) = Unit
                        override fun onAudioAvailable(id: String, audio: ByteArray) {
                            if (BuildConfig.DEBUG && !generatedAudio && audio.any { it.toInt() != 0 }) generatedAudio = true
                        }
                        override fun onDone(id: String) { handler.post {
                            if (previewing && id == token.toString()) pause()
                            else if (playing && id == token.toString()) speak(highlight?.end ?: cursor)
                        } }
                        override fun onError(id: String) { handler.post {
                            if (previewing && id == token.toString()) { pause(); failed = true }
                            else if (playing && id == token.toString()) fail()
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
        }, engineName.takeIf { it.isNotEmpty() })
    }

    fun play(position: Int) {
        val engine = tts ?: return
        val voice = selected ?: return
        if (disposed || playing) return
        if (previewing) pause()
        lastRole = voice
        generatedAudio = false
        failed = false
        if (voice !in voices || !voice.local() || engine.setVoice(voice) != TextToSpeech.SUCCESS ||
            engine.voice?.name != voice.name || engine.voice?.local() != true ||
            engine.setSpeechRate(speed) != TextToSpeech.SUCCESS) return fail()
        SpeechService.active?.takeIf { it !== this }?.stop()
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return fail()
        prefs.edit().putString(key("speechVoice"), voice.name).putFloat("speechRate", speed).apply()
        SpeechService.active = this
        playing = true
        try {
            app.startForegroundService(Intent(app, SpeechService::class.java))
        } catch (_: RuntimeException) { return fail() }
        speak(if (highlight == null) position else cursor)
    }

    private fun speak(position: Int) {
        val part = nextSpeech(text, position) ?: return stop()
        val desired = if (second != null && dialogueAt(text,part.start)) second else selected
        if (desired != null && desired != lastRole) {
            val engine = tts ?: return fail()
            if (!desired.local() || engine.setVoice(desired) != TextToSpeech.SUCCESS ||
                engine.voice?.name != desired.name || engine.voice?.local() != true) return fail()
            lastRole = desired
        }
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
        if (playing || previewing) {
            playing = false
            previewing = false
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
    var dialogue by remember { mutableStateOf(false) }
    var engines by remember { mutableStateOf(false) }
    DisposableEffect(n) { onDispose { if (n.previewing) n.pause() } }
    AlertDialog(onDismissRequest = close, title = { Text(uiString(R.string.listen)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(enabled = !n.playing, onClick = { engines = !engines }) {
                    Text(uiString(R.string.tts_engine) + " · " +
                        (n.engines.firstOrNull { it.name == n.engineName }?.label ?: uiString(R.string.nav_system)))
                }
                if (engines && !n.playing) {
                    TextButton({ n.chooseEngine(""); engines = false }) { Text(uiString(R.string.nav_system)) }
                    n.engines.forEach { item ->
                        TextButton({ n.chooseEngine(item.name); engines = false; choosing = false }) { Text(item.label) }
                    }
                }
                if (!n.ready) Text(uiString(R.string.rc_loading))
                else if (n.voices.isEmpty()) Text(uiString(R.string.voice_missing))
                else {
                    if (n.failed) Text(uiString(R.string.speech_error))
                    val uiLanguage = uiResources().configuration.locales[0].language
                    if (n.voices.none { it.locale.language == uiLanguage })
                        Text(uiString(R.string.voice_missing))
                    Text(uiString(R.string.offline_voice))
                    TextButton(enabled = !n.playing, onClick = { dialogue = false; choosing = !choosing }) {
                        Text(n.selected?.let { it.locale.displayName + " · " + it.name }.orEmpty())
                    }
                    val voice = n.selected
                    val options = n.voices.filter { it.locale.language == voice?.locale?.language }
                    if (voice != null && options.size > 1) {
                        TextButton(enabled = !n.playing, onClick = { dialogue = true; choosing = true }) {
                            Text(uiString(R.string.dialogue_voice) + " · " + (n.second ?: voice).name)
                        }
                    }
                    val context = LocalContext.current
                    val sample = remember(voice) {
                        val config = android.content.res.Configuration(context.resources.configuration)
                        config.setLocale(voice?.locale ?: Locale.getDefault())
                        context.createConfigurationContext(config).getString(R.string.tts_sample)
                    }
                    if (choosing && !n.playing) (if (dialogue) options else n.voices).forEach { v ->
                        TextButton(onClick = { n.chooseVoice(v, dialogue); choosing = false }) {
                            Text(v.locale.displayName + " · " + v.name)
                        }
                    }
                    if (!n.playing && voice != null) {
                        TextButton({ if (n.previewing) n.pause() else n.preview(sample, voice) }) {
                            Text(uiString(if (n.previewing) R.string.speech_stop else R.string.voice_test))
                        }
                        n.second?.let { v ->
                            TextButton({ n.preview(sample, v) }) { Text(uiString(R.string.voice_test) + " · " + v.name) }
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
