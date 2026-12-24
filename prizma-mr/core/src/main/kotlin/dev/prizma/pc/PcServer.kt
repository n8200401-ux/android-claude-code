package dev.prizma.pc

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread

/** Что пришло с компьютера. Вызывается из рабочих потоков. */
interface PcListener {
    /** Компьютеров на связи: ноль значит, что последний отключился. */
    fun online(count: Int) {}

    /** Команда со страницы: клавиша, ссылка, размер экрана. */
    fun command(name: String, value: String) {}

    /** Кусок видео. Возвращается, когда готов принять следующий. */
    fun frame(kind: Int, data: ByteArray) {}

    /** Экран больше не показывают. */
    fun stopped() {}

    /** Файл полностью принят и лежит в [file]. */
    fun file(name: String, file: File) {}
}

/**
 * Телефон сам отдаёт страницу, которую открывают на компьютере в той же сети. Через неё приходят экран, клавиши,
 * ссылки и файлы. Устанавливать на компьютер ничего не нужно.
 */
class PcServer(private val page: ByteArray, tls: SSLContext, private val inbox: File, private val listener: PcListener, http: Int = 8080, https: Int = 8443) : Closeable {
    /** Без кода страница бесполезна: в сети бывают и чужие. */
    @Volatile var code = newCode(); private set
    private val plain = listen(http)
    private val safe = listen(https)
    private val sockets = Collections.synchronizedSet(HashSet<Socket>())
    private val factory = tls.socketFactory
    private val controls = AtomicInteger()
    private val misses = AtomicInteger()
    @Volatile private var closed = false
    @Volatile private var video: Ws? = null
    val port get() = plain.localPort
    val securePort get() = safe.localPort

    private fun listen(p: Int) = ServerSocket().apply {
        reuseAddress = true
        try { bind(InetSocketAddress(p)) } catch (_: IOException) { bind(InetSocketAddress(0)) }
    }

    init {
        accept(plain) { serve(it, false) }
        accept(safe) { serve(factory.createSocket(it, it.inetAddress.hostAddress, it.port, true).also { s -> (s as javax.net.ssl.SSLSocket).useClientMode = false }, true) }
    }

    private fun accept(s: ServerSocket, block: (Socket) -> Unit) = thread(isDaemon = true, name = "pc-accept") {
        while (!closed) {
            val c = try { s.accept() } catch (_: IOException) { if (closed) break else continue }
            if (sockets.size >= MAX_CLIENTS) { c.close(); continue }
            sockets += c
            thread(isDaemon = true, name = "pc-client") {
                try { c.tcpNoDelay = true; c.soTimeout = 30_000; block(c) } catch (_: Exception) {} finally { sockets -= c; try { c.close() } catch (_: IOException) {} }
            }
        }
    }

    private class Request(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>)

    private fun serve(s: Socket, secure: Boolean) {
        val input = DataInputStream(BufferedInputStream(s.getInputStream(), 1 shl 16))
        val out = s.getOutputStream()
        while (!closed) {
            val r = request(input) ?: return
            if (!secure) {
                val host = (r.headers["host"] ?: "").substringBeforeLast(':').ifEmpty { s.localAddress.hostAddress }
                respond(out, "302 Found", "text/plain", ByteArray(0), "Location: https://$host:$securePort/\r\nConnection: close\r\n")
                return
            }
            when {
                r.path == "/" && r.method == "GET" -> respond(out, "200 OK", "text/html; charset=utf-8", page)
                r.path == "/ws" -> { socket(s, r, input, out); return }
                r.path == "/file" && r.method == "POST" -> if (!upload(r, input, out)) return
                else -> respond(out, "404 Not Found", "text/plain", ByteArray(0))
            }
        }
    }

    private fun request(input: InputStream): Request? {
        val first = line(input) ?: return null
        val parts = first.split(' ')
        if (parts.size < 3) return null
        val headers = HashMap<String, String>()
        while (true) {
            val l = line(input) ?: return null
            if (l.isEmpty()) break
            if (headers.size > 100) return null
            headers[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim()
        }
        val q = parts[1].substringAfter('?', "").split('&').filter { '=' in it }.associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        return Request(parts[0], parts[1].substringBefore('?'), q, headers)
    }

    private fun line(i: InputStream): String? {
        val b = StringBuilder()
        while (true) {
            val c = i.read()
            if (c < 0) return null
            if (c == '\n'.code) return b.toString().trimEnd('\r')
            if (b.length > 8000) throw IOException("слишком длинная строка")
            b.append(c.toChar())
        }
    }

    private fun respond(o: OutputStream, status: String, type: String, body: ByteArray, extra: String = "") {
        o.write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\n$extra\r\n".toByteArray())
        o.write(body)
        o.flush()
    }

    /** После десяти промахов код меняется: перебрать его не выйдет. */
    private fun allowed(r: Request): Boolean {
        val given = r.query["code"].orEmpty().trim()
        if (MessageDigest.isEqual(given.toByteArray(), code.toByteArray())) { misses.set(0); return true }
        Thread.sleep(400)
        if (misses.incrementAndGet() >= 10) { misses.set(0); code = newCode(); listener.command("code", code) }
        return false
    }

    private fun upload(r: Request, input: InputStream, out: OutputStream): Boolean {
        val size = r.headers["content-length"]?.toLongOrNull() ?: -1
        if (!allowed(r) || size < 0) { respond(out, "403 Forbidden", "text/plain", ByteArray(0), "Connection: close\r\n"); return false }
        inbox.mkdirs()
        if (inbox.usableSpace - size < SPARE) { respond(out, "507 Insufficient Storage", "text/plain", ByteArray(0), "Connection: close\r\n"); return false }
        val name = safeName(r.query["name"].orEmpty())
        val part = File.createTempFile("part", ".part", inbox)
        try {
            part.outputStream().use { o ->
                val b = ByteArray(1 shl 16)
                var left = size
                while (left > 0) { val n = input.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (n < 0) throw EOFException(); o.write(b, 0, n); left -= n }
            }
            val to = File(inbox, name)
            to.delete()
            if (!part.renameTo(to)) throw IOException("не переименовать")
            respond(out, "200 OK", "text/plain", "ok".toByteArray())
            listener.file(name, to)
            return true
        } finally {
            part.delete()
        }
    }

    /** Соединение с [send] из любого потока. */
    private class Ws(val socket: Socket, private val out: OutputStream) {
        fun send(text: String) = write(1, text.toByteArray())

        @Synchronized fun write(op: Int, data: ByteArray) {
            val head = if (data.size < 126) byteArrayOf((0x80 or op).toByte(), data.size.toByte()) else byteArrayOf((0x80 or op).toByte(), 126, (data.size shr 8).toByte(), data.size.toByte())
            out.write(head); out.write(data); out.flush()
        }
    }

    private fun socket(s: Socket, r: Request, input: DataInputStream, out: OutputStream) {
        val key = r.headers["sec-websocket-key"] ?: return respond(out, "400 Bad Request", "text/plain", ByteArray(0))
        val accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
        out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
        out.flush()
        val ws = Ws(s, out)
        // Отказ уходит уже по WebSocket: иначе страница не отличит неверный код от пропавшей сети.
        if (!allowed(r)) { ws.write(8, byteArrayOf((4001 shr 8).toByte(), 4001.toByte())); return }
        val film = r.query["kind"] == "video"
        // Страница подаёт голос каждые пять секунд.
        s.soTimeout = 20_000
        if (film) { video?.let { try { it.socket.close() } catch (_: IOException) {} }; video = ws } else listener.online(controls.incrementAndGet())
        try {
            ws.send("hello")
            read(input, ws, film)
        } finally {
            if (film) { if (video === ws) { video = null; listener.stopped() } } else listener.online(controls.decrementAndGet())
        }
    }

    private fun read(input: DataInputStream, ws: Ws, film: Boolean) {
        var kept = ByteArray(0)
        var keptOp = 0
        while (!closed) {
            val a = input.readUnsignedByte()
            val b = input.readUnsignedByte()
            var n = (b and 0x7F).toLong()
            if (n == 126L) n = input.readUnsignedShort().toLong() else if (n == 127L) n = input.readLong()
            if (n < 0 || n + kept.size > MAX_MESSAGE || b and 0x80 == 0) throw IOException("плохой кадр")
            val mask = ByteArray(4).also(input::readFully)
            val d = ByteArray(n.toInt())
            input.readFully(d)
            for (i in d.indices) d[i] = (d[i].toInt() xor mask[i and 3].toInt()).toByte()
            when (val op = a and 0x0F) {
                8 -> return
                9 -> { ws.write(10, d); continue }
                10 -> continue
                0 -> kept += d
                else -> { keptOp = op; kept = d }
            }
            if (a and 0x80 == 0) continue
            val m = kept
            kept = ByteArray(0)
            if (keptOp == 1) {
                val t = String(m)
                val name = t.substringBefore(' ')
                if (name != "ping") listener.command(name, t.substringAfter(' ', "")) else ws.send("pong")
            } else if (film && m.size > 1) {
                listener.frame(m[0].toInt(), m.copyOfRange(1, m.size))
                ws.send("ok")
            }
        }
    }

    /** Просьба к странице: «key» прислать полный кадр, «jpeg» перейти на простые картинки, «stop» закончить. */
    fun ask(what: String) { val v = video ?: return; thread(isDaemon = true) { try { v.send(what) } catch (_: IOException) {} } }

    override fun close() {
        closed = true
        plain.close(); safe.close()
        for (s in synchronized(sockets) { sockets.toList() }) try { s.close() } catch (_: IOException) {}
    }

    companion object {
        const val JPEG = 0
        const val H264_KEY = 1
        const val H264 = 2
        const val VP8_KEY = 3
        const val VP8 = 4
        private const val MAX_CLIENTS = 24
        private const val MAX_MESSAGE = 24L shl 20
        private const val SPARE = 200L shl 20

        private fun newCode() = SecureRandom().let { r -> String(CharArray(4) { '0' + r.nextInt(10) }) }

        /** Только имя, без папок и служебных знаков. */
        fun safeName(s: String): String = s.substringAfterLast('/').substringAfterLast('\\').map { if (it.isLetterOrDigit() || it in " .,-_()[]№!+") it else '_' }.joinToString("").trim().trimStart('.').takeLast(120).ifEmpty { "файл" }

        /** Адрес телефона в домашней сети. */
        fun address(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .sortedBy { n -> listOf("wlan", "ap", "swlan", "eth", "rndis", "usb").indexOfFirst { n.name.startsWith(it) }.let { if (it < 0) 99 else it } }
                .firstNotNullOfOrNull { n -> n.inetAddresses.toList().firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress }
        } catch (_: IOException) { null }

        /** Настройки видео из первого полного кадра H.264: декодеру нужны они отдельно. Каждая часть с заголовком 0,0,0,1. */
        fun h264Setup(d: ByteArray): Pair<ByteArray, ByteArray>? {
            val marks = ArrayList<Int>()
            var i = 0
            while (i + 3 < d.size) { if (d[i].toInt() == 0 && d[i + 1].toInt() == 0 && d[i + 2].toInt() == 1) { marks += i + 3; i += 3 } else i++ }
            fun unit(type: Int): ByteArray? {
                val k = marks.indexOfFirst { d[it].toInt() and 0x1F == type }
                if (k < 0) return null
                var end = if (k + 1 < marks.size) marks[k + 1] - 3 else d.size
                while (end > marks[k] && d[end - 1].toInt() == 0) end--
                return byteArrayOf(0, 0, 0, 1) + d.copyOfRange(marks[k], end)
            }
            return (unit(7) ?: return null) to (unit(8) ?: return null)
        }
    }
}
