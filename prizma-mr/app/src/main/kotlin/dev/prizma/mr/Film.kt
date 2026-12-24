package dev.prizma.mr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import android.view.Surface
import dev.prizma.pc.PcServer
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/**
 * Превращает куски видео с компьютера в картинку на [surface]. Кадры подаются из одного потока.
 * Ошибка в [push] значит, что этот способ сжатия телефон не осилил.
 */
class Film(private val surface: Surface, private val w: Int, private val h: Int, private val mode: String) {
    private var codec: MediaCodec? = null
    private var drain: Thread? = null
    @Volatile private var closed = false
    @Volatile private var broken: Exception? = null
    private var pts = 0L
    private var bitmap: Bitmap? = null
    /** Пока нет полного кадра, остальные бесполезны. */
    private var started = false
    @Volatile var shown = 0; private set

    fun push(kind: Int, d: ByteArray) {
        if (closed) return
        broken?.let { throw it }
        if (kind == PcServer.JPEG) return picture(d)
        val key = kind == PcServer.H264_KEY || kind == PcServer.VP8_KEY
        if (!started && !key) return
        if (codec == null) open(if (kind <= PcServer.H264) MediaFormat.MIMETYPE_VIDEO_AVC else MediaFormat.MIMETYPE_VIDEO_VP8, d)
        started = true
        val c = codec!!
        val i = c.dequeueInputBuffer(500_000)
        check(i >= 0) { "декодер не принимает кадры" }
        val b = c.getInputBuffer(i)!!
        check(b.capacity() >= d.size) { "кадр больше буфера" }
        b.clear(); b.put(d)
        pts += 33_333
        c.queueInputBuffer(i, 0, d.size, pts, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
    }

    private fun open(mime: String, first: ByteArray) {
        // Лишнюю просьбу часть декодеров встречает отказом, поэтому второй раз прошу только самое нужное.
        val c = try { decoder(mime, first, true) } catch (e: Exception) { Log.w("Prizma", "декодер, вторая попытка", e); decoder(mime, first, false) }
        codec = c
        drain = thread(name = "film", isDaemon = true) {
            val info = MediaCodec.BufferInfo()
            try {
                while (!closed) {
                    var i = c.dequeueOutputBuffer(info, 50_000)
                    if (i < 0) continue
                    // Если накопилось несколько кадров, показывается только самый новый: задержка важнее плавности.
                    while (true) { val n = c.dequeueOutputBuffer(info, 0); if (n < 0) break; c.releaseOutputBuffer(i, false); i = n }
                    c.releaseOutputBuffer(i, true)
                    shown++
                }
            } catch (e: Exception) { if (!closed) { Log.w("Prizma", "видео с компьютера", e); broken = e } }
        }
    }

    private fun decoder(mime: String, first: ByteArray, tuned: Boolean): MediaCodec {
        val f = MediaFormat.createVideoFormat(mime, w, h)
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(w * h, 1 shl 20))
        if (mime == MediaFormat.MIMETYPE_VIDEO_AVC) PcServer.h264Setup(first)?.let { (sps, pps) -> f.setByteBuffer("csd-0", ByteBuffer.wrap(sps)); f.setByteBuffer("csd-1", ByteBuffer.wrap(pps)) }
        val c = MediaCodec.createDecoderByType(mime)
        try {
            if (tuned) {
                f.setInteger(MediaFormat.KEY_PRIORITY, 0)
                if (Build.VERSION.SDK_INT >= 30 && c.codecInfo.getCapabilitiesForType(mime).isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
            c.configure(f, surface, null, 0); c.start()
        } catch (e: Exception) { c.release(); throw e }
        return c
    }

    private fun picture(d: ByteArray) {
        val o = BitmapFactory.Options().apply { inMutable = true; inBitmap = bitmap }
        val b = try { BitmapFactory.decodeByteArray(d, 0, d.size, o) } catch (_: IllegalArgumentException) { bitmap = null; BitmapFactory.decodeByteArray(d, 0, d.size) } ?: return
        bitmap = b
        val c = surface.lockHardwareCanvas()
        try { c.drawBitmap(b, null, Rect(0, 0, w, h), null) } finally { surface.unlockCanvasAndPost(c) }
        shown++
    }

    fun close() {
        closed = true
        drain?.join(300)
        codec?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
        codec = null
    }
}
