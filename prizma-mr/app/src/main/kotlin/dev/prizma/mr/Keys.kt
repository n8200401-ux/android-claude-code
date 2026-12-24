package dev.prizma.mr

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import dev.prizma.audio.Melody
import dev.prizma.audio.Timbre
import dev.prizma.audio.Voices

/** Живой инструмент: ноты звучат сразу, как только их ударили. Сам умеет играть мелодию по кругу. */
class Keys(private val sound: Boolean) {
    val voices = Voices(RATE)
    @Volatile var timbre = Timbre.PIANO
    @Volatile private var open = true
    @Volatile private var seen = 0L
    @Volatile private var song: Melody? = null
    @Volatile private var at = 0f
    private var next = 0
    private var thread: Thread? = null

    fun start() = apply {
        if (!sound) return@apply
        seen = SystemClock.elapsedRealtime()
        thread = Thread(::run, "keys").also { it.priority = Thread.MAX_PRIORITY; it.start() }
    }

    /** Сцену рисуют: если вызовы прекратились, приложение свернули, и музыке пора замолчать. */
    fun alive() { seen = SystemClock.elapsedRealtime() }
    fun play(m: Melody?) { song = null; at = 0f; next = 0; song = m }
    fun strike(midi: Int, volume: Float = 1f) { if (sound) voices.strike(midi, volume, timbre) }
    fun damp(midi: Int) = voices.damp(midi)
    fun stop() { open = false }

    /** Шкатулка: мелодия и тихий голос октавой ниже на сильных долях. */
    private fun advance(dt: Float) {
        val m = song ?: return
        while (next < m.notes.size && m.notes[next].at <= at) {
            val n = m.notes[next++]
            voices.strike(n.midi + 12, 0.55f, Timbre.BOX)
            val beat = n.at * m.bpm / 60
            if (beat % 2f < 0.05f) voices.strike(n.midi, 0.22f, Timbre.BOX)
        }
        at += dt
        if (at > m.seconds + 1.5f) { at = 0f; next = 0 }
    }

    private fun run() {
        try {
            val size = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(1024)
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(size).setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
            val b = ShortArray(192)
            var playing = false
            while (open) {
                val here = SystemClock.elapsedRealtime() - seen < 400
                // Пока играть нечего, звуковая карта спит.
                if (!here || song == null && voices.silent) { if (playing) { t.pause(); playing = false }; Thread.sleep(4); continue }
                if (!playing) { t.play(); playing = true }
                advance(b.size.toFloat() / RATE)
                voices.fill(b)
                if (t.write(b, 0, b.size) < 0) break
            }
            t.release()
        } catch (e: Exception) { Log.w("Prizma", "инструмент", e) }
    }

    private companion object { const val RATE = 44100 }
}
