package dev.prizma.net

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/**
 * Канал до второго игрока. Сообщения могут теряться и приходить дважды: этим занимается уровень выше.
 * Обратные вызовы приходят из рабочих потоков.
 */
interface Link : Closeable {
    var onMessage: (String) -> Unit
    val connected: Boolean
    fun send(text: String)
}

object RoomCode {
    /** Без похожих знаков: 0/O, 1/I/L. */
    const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val LENGTH = 8

    fun create(random: SecureRandom = SecureRandom()) = String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })

    /** Приводит введённое к виду кода или возвращает null. Русские буквы, похожие на латинские, прощаются. */
    fun clean(input: String): String? {
        val s = input.uppercase().map { TWINS[it] ?: it }.filter { it.isLetterOrDigit() }.joinToString("")
        return s.takeIf { it.length == LENGTH && it.all { c -> c in ALPHABET } }
    }

    private val TWINS = mapOf('А' to 'A', 'В' to 'B', 'С' to 'C', 'Е' to 'E', 'Н' to 'H', 'К' to 'K', 'М' to 'M', 'Р' to 'P', 'Т' to 'T', 'Х' to 'X', 'У' to 'Y')
}

/** Шифрует сообщения ключом из кода комнаты, чтобы чужой сервер видел только адреса и объём. */
class Seal(code: String) {
    private val secret = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        .generateSecret(PBEKeySpec(code.toCharArray(), "prizma-mr/1".toByteArray(), 60_000, 512)).encoded
    private val key = SecretKeySpec(secret, 0, 32, "AES")
    private val random = SecureRandom()

    /** Имя комнаты на сервере. По нему код не восстановить. */
    val room: String = MessageDigest.getInstance("SHA-256").digest(secret.copyOfRange(32, 64)).take(12).joinToString("") { "%02x".format(it) }

    fun seal(text: String): ByteArray {
        val iv = ByteArray(12).also(random::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        return iv + c.doFinal(text.toByteArray())
    }

    fun open(data: ByteArray): String? = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, 12))
        String(c.doFinal(data, 12, data.size - 12))
    } catch (_: Exception) {
        null
    }
}

/** Общая часть: очередь отправки и автоматическое переподключение. */
abstract class SocketLink(private val label: String) : Link {
    @Volatile override var onMessage: (String) -> Unit = {}
    @Volatile override var connected = false; protected set
    @Volatile protected var closed = false
    @Volatile private var socket: Socket? = null
    protected val queue = ArrayBlockingQueue<String>(64)

    protected abstract fun open(): Socket
    protected abstract fun greet(input: DataInputStream, output: DataOutputStream)
    protected abstract fun write(output: DataOutputStream, text: String)
    protected abstract fun read(input: DataInputStream): String?
    protected open fun idle(output: DataOutputStream) {}
    protected open val quietLimitMs = 45_000

    protected fun start() {
        thread(isDaemon = true, name = "$label-link") {
            var pause = 500L
            while (!closed) {
                val began = System.nanoTime()
                try { session() } catch (_: Exception) {}
                connected = false
                if ((System.nanoTime() - began) > 10_000_000_000L) pause = 500L
                if (!closed) try { Thread.sleep(pause) } catch (_: InterruptedException) {}
                pause = (pause * 2).coerceAtMost(8000)
            }
        }
    }

    private fun session() {
        val s = open()
        socket = s
        if (closed) { s.close(); return }
        s.use {
            s.tcpNoDelay = true
            s.soTimeout = quietLimitMs
            val input = DataInputStream(BufferedInputStream(s.getInputStream()))
            val output = DataOutputStream(s.getOutputStream().buffered())
            greet(input, output)
            queue.clear()
            connected = true
            val writer = thread(isDaemon = true, name = "$label-send") {
                try {
                    while (!closed && !s.isClosed) {
                        val m = queue.poll(5, TimeUnit.SECONDS)
                        if (m != null) write(output, m) else idle(output)
                        if (queue.isEmpty()) output.flush()
                    }
                } catch (_: Exception) {
                    s.close()
                }
            }
            try {
                while (!closed) read(input)?.let { onMessage(it) }
            } finally {
                s.close()
                writer.interrupt()
            }
        }
    }

    override fun send(text: String) {
        if (!connected) return
        // Новое важнее старого: при забитой очереди выбрасывается самое давнее.
        while (!queue.offer(text)) queue.poll()
    }

    override fun close() {
        closed = true
        connected = false
        try { socket?.close() } catch (_: IOException) {}
    }
}

private object Frames {
    const val LIMIT = 64 * 1024

    fun write(o: DataOutputStream, b: ByteArray) {
        o.writeInt(b.size)
        o.write(b)
    }

    fun read(i: DataInputStream): ByteArray {
        val n = i.readInt()
        if (n !in 0..LIMIT) throw IOException("кадр $n")
        return ByteArray(n).also(i::readFully)
    }
}

/** Прямое соединение в одной сети Wi-Fi. Хозяин ждёт гостя, гость подключается сам. */
class LanGuest(private val host: String, private val port: Int) : SocketLink("lan-guest") {
    override val quietLimitMs = 8000

    init { start() }

    override fun open(): Socket {
        val s = Socket()
        s.connect(InetSocketAddress(host, port), 4000)
        return s
    }
    override fun greet(input: DataInputStream, output: DataOutputStream) = LanWire.greet(input, output)
    override fun write(output: DataOutputStream, text: String) = Frames.write(output, text.toByteArray())
    override fun read(input: DataInputStream) = String(Frames.read(input))
}

class LanHost(port: Int = 0) : SocketLink("lan-host") {
    private val server = ServerSocket(port)
    val port: Int = server.localPort
    override val quietLimitMs = 8000

    init { start() }

    override fun open(): Socket = server.accept()
    override fun greet(input: DataInputStream, output: DataOutputStream) = LanWire.greet(input, output)
    override fun write(output: DataOutputStream, text: String) = Frames.write(output, text.toByteArray())
    override fun read(input: DataInputStream) = String(Frames.read(input))

    override fun close() {
        super.close()
        try { server.close() } catch (_: IOException) {}
    }
}

private object LanWire {
    private val MAGIC = "PRIZMA1\n".toByteArray()

    fun greet(input: DataInputStream, output: DataOutputStream) {
        output.write(MAGIC)
        output.flush()
        val got = ByteArray(MAGIC.size)
        input.readFully(got)
        if (!got.contentEquals(MAGIC)) throw IOException("чужой протокол")
    }
}

data class Broker(val host: String, val port: Int, val tls: Boolean = true) {
    companion object {
        /** Публичные тестовые серверы MQTT. Работу без перерывов они не обещают, поэтому их два. */
        val PUBLIC = listOf(Broker("broker.emqx.io", 8883), Broker("broker.hivemq.com", 8883))
    }
}

/** Комната через сервер MQTT 3.1.1. Подходит любым двум телефонам с интернетом, настраивать роутер не нужно. */
class MqttLink(private val broker: Broker, private val seal: Seal, host: Boolean) : SocketLink("mqtt") {
    private val mine = "prizma/1/${seal.room}/${if (host) "h" else "g"}"
    private val theirs = "prizma/1/${seal.room}/${if (host) "g" else "h"}"
    private val clientId = "pz" + SecureRandom().let { r -> ByteArray(9).also(r::nextBytes) }.joinToString("") { "%02x".format(it) }
    private var lastWrite = 0L
    override val quietLimitMs = 40_000

    init { start() }

    override fun open(): Socket {
        val plain = Socket()
        plain.connect(InetSocketAddress(broker.host, broker.port), 6000)
        if (!broker.tls) return plain
        val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, broker.host, broker.port, true) as SSLSocket
        s.soTimeout = 8000
        s.startHandshake()
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(broker.host, s.session)) {
            s.close()
            throw IOException("сертификат выдан другому адресу")
        }
        return s
    }

    override fun greet(input: DataInputStream, output: DataOutputStream) {
        packet(output, 0x10, Body().str("MQTT").byte(4).byte(2).short(KEEP_ALIVE).str(clientId))
        output.flush()
        val (type, ack) = Mqtt.read(input)
        if (type != 0x20 || ack.size < 2 || ack[1].toInt() != 0) throw IOException("сервер отказал")
        packet(output, 0x82, Body().short(1).str(theirs).byte(0))
        output.flush()
        val (t2, sub) = Mqtt.read(input)
        if (t2 != 0x90 || sub.last().toInt() and 0x80 != 0) throw IOException("подписка отклонена")
    }

    override fun write(output: DataOutputStream, text: String) {
        packet(output, 0x30, Body().str(mine).raw(seal.seal(text)))
    }

    override fun idle(output: DataOutputStream) {
        if (System.nanoTime() - lastWrite > KEEP_ALIVE * 400_000_000L) packet(output, 0xC0, Body())
    }

    override fun read(input: DataInputStream): String? {
        val (type, body) = Mqtt.read(input)
        if (type and 0xF0 != 0x30 || body.size < 2) return null
        val n = ((body[0].toInt() and 255) shl 8) or (body[1].toInt() and 255)
        val skip = 2 + n + if (type and 0x06 != 0) 2 else 0
        return if (skip > body.size) null else seal.open(body.copyOfRange(skip, body.size))
    }

    private fun packet(o: DataOutputStream, type: Int, body: Body) {
        Mqtt.write(o, type, body.bytes())
        lastWrite = System.nanoTime()
    }

    internal class Body {
        private val b = ByteArrayOutputStream()
        fun byte(v: Int) = apply { b.write(v) }
        fun short(v: Int) = apply { b.write(v shr 8); b.write(v and 255) }
        fun str(s: String) = apply { val x = s.toByteArray(); short(x.size); b.write(x) }
        fun raw(x: ByteArray) = apply { b.write(x) }
        fun bytes(): ByteArray = b.toByteArray()
    }

    private companion object {
        const val KEEP_ALIVE = 25
    }
}

internal object Mqtt {
    fun write(o: DataOutputStream, type: Int, body: ByteArray) {
        o.write(type)
        var n = body.size
        do {
            val d = n and 127
            n = n shr 7
            o.write(if (n > 0) d or 128 else d)
        } while (n > 0)
        o.write(body)
    }

    fun read(i: InputStream): Pair<Int, ByteArray> {
        val type = i.read()
        if (type < 0) throw EOFException()
        var n = 0
        var shift = 0
        while (true) {
            val d = i.read()
            if (d < 0) throw EOFException()
            n = n or ((d and 127) shl shift)
            if (d and 128 == 0) break
            shift += 7
            if (shift > 21) throw IOException("длина пакета")
        }
        if (n > 256 * 1024) throw IOException("пакет $n")
        val b = ByteArray(n)
        DataInputStream(i).readFully(b)
        return type to b
    }
}

/** Несколько каналов сразу: партия идёт, пока жив хотя бы один. */
class MultiLink(private val links: List<Link>) : Link {
    override var onMessage: (String) -> Unit = {}
        set(value) {
            field = value
            for (l in links) l.onMessage = { fresh = l; value(it) }
        }
    @Volatile private var fresh: Link? = null
    override val connected get() = links.any { it.connected }

    override fun send(text: String) = links.forEach { it.send(text) }

    /** Частые неважные сообщения идут только туда, откуда соперник отвечал последним. */
    fun sendLight(text: String) {
        val f = fresh
        if (f != null && f.connected) f.send(text) else links.firstOrNull { it.connected }?.send(text)
    }

    override fun close() = links.forEach { it.close() }
}
