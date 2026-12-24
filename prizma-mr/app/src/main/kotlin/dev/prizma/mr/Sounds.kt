package dev.prizma.mr

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread
import dev.prizma.core.Synth

/** Короткие звуки. Играют в своём потоке, чтобы рендер никогда не ждал звуковую карту. */
class Sounds(private val prefs: Prefs) {
    enum class Id { TICK, KNOCK, TAKE, POP, BOUNCE, CHIME, ALERT, ZAP, BOOM, MEOW, PURR }

    private val thread = HandlerThread("sounds").also { it.start() }
    private val handler = Handler(thread.looper)
    private val tracks = HashMap<Id, Array<AudioTrack>>()
    private val next = IntArray(Id.entries.size)

    init {
        handler.post {
            for (id in Id.entries) try {
                val pcm = when (id) {
                    Id.TICK -> Synth.tick()
                    Id.KNOCK -> Synth.knock()
                    Id.TAKE -> Synth.knock(true)
                    Id.POP -> Synth.pop()
                    Id.BOUNCE -> Synth.bounce()
                    Id.CHIME -> Synth.chime()
                    Id.ALERT -> Synth.alert()
                    Id.ZAP -> Synth.zap()
                    Id.BOOM -> Synth.boom()
                    Id.MEOW -> Synth.meow()
                    Id.PURR -> Synth.purr()
                }
                tracks[id] = Array(if (id == Id.POP || id == Id.BOUNCE || id == Id.ZAP || id == Id.BOOM) 3 else 2) {
                    AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Synth.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .setBufferSizeInBytes(pcm.size * 2)
                        .build().apply { write(pcm, 0, pcm.size) }
                }
            } catch (_: Exception) {
                // Без звука приложение остаётся полностью рабочим.
            }
        }
    }

    fun play(id: Id, volume: Float = 1f, pitch: Float = 1f) {
        if (!prefs.sounds || volume < 0.02f) return
        handler.post {
            val set = tracks[id] ?: return@post
            val t = set[next[id.ordinal]++ % set.size]
            try {
                if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
                t.reloadStaticData()
                t.setVolume(volume.coerceIn(0f, 1f))
                t.playbackRate = (Synth.RATE * pitch.coerceIn(0.5f, 2f)).toInt()
                t.play()
            } catch (_: IllegalStateException) {
            }
        }
    }

    fun close() {
        handler.post { tracks.values.forEach { a -> a.forEach { it.release() } } }
        thread.quitSafely()
    }
}
