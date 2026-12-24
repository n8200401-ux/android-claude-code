package dev.prizma.mr

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import dev.prizma.audio.Ambient

/** Играет звуки природы, пока хоть один из них включён. Поток живёт только в это время. */
class Ambience(private val prefs: Prefs) {
    private val mix = Ambient(RATE)
    private var thread: Thread? = null
    @Volatile private var paused = false

    /** Чем заняты громкости: окно звуков ставит свои, мир за дверью добавляет свой. */
    private val chosen = FloatArray(Ambient.Kind.entries.size)
    private val world = FloatArray(Ambient.Kind.entries.size)

    fun level(k: Ambient.Kind) = chosen[k.ordinal]
    fun set(k: Ambient.Kind, v: Float) { chosen[k.ordinal] = v; apply() }
    fun world(k: Ambient.Kind?, v: Float) { world.fill(0f); if (k != null) world[k.ordinal] = v; apply() }
    fun stop() { chosen.fill(0f); world.fill(0f); apply() }
    fun pause() { paused = true }
    fun resume() { paused = false; apply() }

    @Synchronized
    private fun apply() {
        for (i in chosen.indices) mix.level[i] = maxOf(chosen[i], if (prefs.sounds) world[i] else 0f)
        if (paused || mix.silent || thread != null) return
        thread = Thread(::run, "ambience").also { it.start() }
    }

    private fun run() {
        try {
            val size = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(8192)
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(size * 2).build()
            val b = ShortArray(2048)
            t.play()
            while (!paused && !mix.silent) { mix.fill(b); if (t.write(b, 0, b.size) < 0) break }
            t.release()
        } catch (e: Exception) {
            Log.w("Prizma", "звуки природы", e)
        }
        synchronized(this) { thread = null }
        // Пока поток закрывался, могли включить новый звук.
        if (!paused && !mix.silent) apply()
    }

    private companion object { const val RATE = 44100 }
}
