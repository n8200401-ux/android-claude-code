package dev.prizma.mr

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log

/** Проигрывает готовую песню и говорит, какое место сейчас звучит: по нему летят кубики. */
class Tune(private val pcm: ShortArray, private val rate: Int, private val volume: Float) {
    private var track: AudioTrack? = null
    @Volatile private var stopped = false
    @Volatile private var paused = false

    /** Секунды от начала или -1, если звука нет и время надо считать самим. */
    val position: Float get() = try { track?.playbackHeadPosition?.let { it.toFloat() / rate } ?: -1f } catch (_: IllegalStateException) { -1f }

    fun start() {
        Thread({
            try {
                val size = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(size).build()
                t.setVolume(volume)
                t.play()
                track = t
                var at = 0
                while (!stopped && at < pcm.size) {
                    if (paused) { t.pause(); while (paused && !stopped) Thread.sleep(40); if (!stopped) t.play() }
                    val n = t.write(pcm, at, minOf(1024, pcm.size - at))
                    if (n < 0) break
                    at += n
                }
                if (!stopped) Thread.sleep(400)
                track = null
                t.release()
            } catch (e: Exception) {
                Log.w("Prizma", "музыка", e)
            }
        }, "tune").start()
    }

    fun pause(on: Boolean) { paused = on }
    fun stop() { stopped = true }
}
