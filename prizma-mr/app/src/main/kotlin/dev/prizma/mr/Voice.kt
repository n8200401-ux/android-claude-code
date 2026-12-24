package dev.prizma.mr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Речь в текст через распознаватель, встроенный в телефон. Главный поток. */
class Voice(private val activity: MrActivity) {
    private var engine: SpeechRecognizer? = null
    private var once = true
    private var partial: (String) -> Unit = {}
    private var state: (Boolean) -> Unit = {}
    private var done: (String) -> Unit = {}
    private var failures = 0
    var active = false; private set

    /** [once]: одна фраза. Иначе слушает, пока не остановят. */
    fun listen(once: Boolean, partial: (String) -> Unit = {}, state: (Boolean) -> Unit = {}, done: (String) -> Unit) {
        stop()
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) { activity.stage.toast("В телефоне нет распознавания речи.\nПоставь приложение Google"); return }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            activity.stage.toast("Разреши микрофон на экране телефона")
            activity.ask(arrayOf(Manifest.permission.RECORD_AUDIO)) { ok -> if (ok) listen(once, partial, state, done) }
            return
        }
        this.once = once; this.partial = partial; this.state = state; this.done = done
        failures = 0
        active = true
        state(true)
        begin()
        if (once) activity.stage.toast("Говори", 1.5f)
    }

    fun stop() {
        engine?.destroy()
        engine = null
        if (!active) return
        active = false
        state(false)
    }

    private fun begin() {
        if (!active) return
        val e = engine ?: SpeechRecognizer.createSpeechRecognizer(activity).also { it.setRecognitionListener(listener); engine = it }
        e.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, activity.prefs.speech)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, activity.packageName),
        )
    }

    private fun again(ms: Long) { if (active) activity.stage.main.postDelayed(::begin, ms) }

    private val listener = object : RecognitionListener {
        private fun best(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        override fun onPartialResults(b: Bundle?) { if (active) best(b).takeIf { it.isNotBlank() }?.let(partial) }

        override fun onResults(b: Bundle?) {
            if (!active) return
            failures = 0
            best(b).takeIf { it.isNotBlank() }?.let(done)
            if (once) stop() else again(80)
        }

        override fun onError(code: Int) {
            if (!active) return
            val quiet = code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            if (quiet && !once) { again(120); return }
            // Распознаватель бывает занят прошлой фразой: пересоздаём его и пробуем ещё.
            if (!quiet && ++failures <= 3 && code != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { engine?.destroy(); engine = null; again(400); return }
            activity.stage.toast(
                when (code) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Ничего не расслышал"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> "Распознаванию речи нужен интернет"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет доступа к микрофону"
                    else -> "Распознавание речи не отвечает"
                },
            )
            stop()
        }

        override fun onReadyForSpeech(b: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(t: Int, b: Bundle?) {}
    }
}
