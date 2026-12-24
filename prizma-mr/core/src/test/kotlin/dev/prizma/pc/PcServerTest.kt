package dev.prizma.pc

import java.io.DataInputStream
import java.io.File
import java.net.Socket
import java.nio.file.Files
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PcServerTest {
    private val dir = Files.createTempDirectory("pc").toFile()
    private val log = CopyOnWriteArrayList<String>()
    private val frames = CopyOnWriteArrayList<Pair<Int, ByteArray>>()
    private val server = PcServer("<h1>страница</h1>".toByteArray(), Identity.context(File(dir, "id.p12")), File(dir, "in"), object : PcListener {
        override fun online(count: Int) { log += "online $count" }
        override fun command(name: String, value: String) { log += "$name=$value" }
        override fun frame(kind: Int, data: ByteArray) { frames += kind to data }
        override fun stopped() { log += "stopped" }
        override fun file(name: String, file: File) { log += "file $name ${file.length()}" }
    }, 0, 0)

    @AfterTest fun end() { server.close(); dir.deleteRecursively() }

    private fun tls(): Socket {
        val all = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
            override fun checkServerTrusted(c: Array<X509Certificate>, a: String) { c[0].checkValidity(); c[0].verify(c[0].publicKey) }
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        return SSLContext.getInstance("TLS").apply { init(null, arrayOf(all), null) }.socketFactory.createSocket("127.0.0.1", server.securePort).also { it.soTimeout = 5000 }
    }

    private fun Socket.ask(head: String, body: ByteArray = ByteArray(0)): String {
        getOutputStream().apply { write((head.trimIndent().replace("\n", "\r\n") + "\r\n\r\n").toByteArray()); write(body); flush() }
        val i = getInputStream(); val b = StringBuilder()
        while (!b.endsWith("\r\n\r\n")) { val c = i.read(); if (c < 0) break; b.append(c.toChar()) }
        val n = Regex("Content-Length: (\\d+)").find(b)?.groupValues?.get(1)?.toInt() ?: 0
        return b.toString() + String(ByteArray(n).also { DataInputStream(i).readFully(it) })
    }

    private inner class Client(kind: String = "", code: String = server.code) {
        val s = tls()
        val i = DataInputStream(s.getInputStream())
        val hello = s.ask("GET /ws?code=$code&kind=$kind HTTP/1.1\nHost: x\nUpgrade: websocket\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==")
        fun send(op: Int, d: ByteArray, fin: Boolean = true) {
            val o = s.getOutputStream()
            o.write(if (fin) 0x80 or op else op)
            when { d.size < 126 -> o.write(0x80 or d.size); d.size < 65536 -> { o.write(0xFE); o.write(d.size shr 8); o.write(d.size and 255) }; else -> { o.write(0xFF); o.write(java.nio.ByteBuffer.allocate(8).putLong(d.size.toLong()).array()) } }
            val m = byteArrayOf(7, 99, -5, 41); o.write(m)
            o.write(ByteArray(d.size) { (d[it].toInt() xor m[it and 3].toInt()).toByte() }); o.flush()
        }
        fun read(): Pair<Int, ByteArray> { val op = i.readUnsignedByte() and 15; var n = i.readUnsignedByte(); if (n == 126) n = i.readUnsignedShort(); return op to ByteArray(n).also(i::readFully) }
        fun text() = String(read().second)
    }

    private fun wait(what: String, ok: () -> Boolean) { val t = System.nanoTime(); while (!ok()) { assertTrue(System.nanoTime() - t < 5e9, "не дождались: $what, есть $log"); Thread.sleep(5) } }

    @Test
    fun `обычный адрес ведёт на защищённый, а там страница`() {
        val r = Socket("127.0.0.1", server.port).use { it.ask("GET / HTTP/1.1\nHost: 192.168.1.7:${server.port}") }
        assertTrue("Location: https://192.168.1.7:${server.securePort}/" in r, r)
        tls().use { assertTrue("страница".toByteArray().size.toString().isNotEmpty() && it.ask("GET / HTTP/1.1\nHost: x").startsWith("HTTP/1.1 200 OK")); assertTrue("404" in it.ask("GET /../secret HTTP/1.1\nHost: x")) }
    }

    @Test
    fun `команды и видео доходят целыми, даже по кускам`() {
        val c = Client()
        assertTrue("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=" in c.hello, c.hello)
        assertEquals("hello", c.text())
        c.send(1, "text Ж 1".toByteArray()); c.send(1, "ping".toByteArray())
        assertEquals("pong", c.text())
        wait("команда") { "text=Ж 1" in log }
        val v = Client("video")
        assertEquals("hello", v.text())
        val big = ByteArray(200_000) { (it * 31).toByte() }.also { it[0] = PcServer.JPEG.toByte() }
        v.send(2, big); assertEquals("ok", v.text())
        v.send(2, big.copyOf(1000), fin = false); v.send(9, "эй".toByteArray()); v.send(0, big.copyOfRange(1000, big.size))
        assertEquals(10, v.read().first); assertEquals("ok", v.text())
        assertEquals(2, frames.size)
        for (f in frames) { assertEquals(PcServer.JPEG, f.first); assertContentEquals(big.copyOfRange(1, big.size), f.second) }
        server.ask("key"); assertEquals("key", v.text())
        v.s.close(); wait("конец видео") { "stopped" in log }
        c.s.close(); wait("отключение") { "online 0" in log }
    }

    @Test
    fun `без кода ничего нельзя, а подбор меняет код`() {
        val was = server.code
        val c = Client(code = "нет")
        val (op, d) = c.read()
        assertEquals(8, op); assertEquals(4001, (d[0].toInt() and 255 shl 8) or (d[1].toInt() and 255))
        val r = tls().use { it.ask("POST /file?code=1&name=a.txt HTTP/1.1\nHost: x\nContent-Length: 3", "abc".toByteArray()) }
        assertTrue("403" in r)
        assertTrue(File(dir, "in").listFiles().isNullOrEmpty())
        repeat(8) { Client(code = "нет").s.close() }
        wait("новый код") { log.any { it.startsWith("code=") } }
        assertNotEquals(was, server.code)
        assertTrue(log.none { it.startsWith("online") })
    }

    @Test
    fun `файл приходит под безопасным именем`() {
        val data = ByteArray(300_000) { (it % 251).toByte() }
        val r = tls().use { it.ask("POST /file?code=${server.code}&name=${java.net.URLEncoder.encode("../../Война и мир.fb2", "UTF-8")} HTTP/1.1\nHost: x\nContent-Length: ${data.size}", data) }
        assertTrue("200" in r)
        wait("файл") { "file Война и мир.fb2 300000" in log }
        assertContentEquals(data, File(dir, "in/Война и мир.fb2").readBytes())
        assertEquals("файл", PcServer.safeName("../..")); assertEquals("a_b.txt", PcServer.safeName("C:\\x\\a:b.txt"))
    }

    @Test
    fun `сертификат переживает перезапуск`() {
        fun cert() = java.security.KeyStore.getInstance("PKCS12").apply { File(dir, "id.p12").inputStream().use { load(it, "prizma".toCharArray()) } }.getCertificate("prizma")
        val a = cert(); Identity.context(File(dir, "id.p12")); assertEquals(a, cert())
        File(dir, "id.p12").writeText("мусор"); Identity.context(File(dir, "id.p12")); assertNotEquals(a, cert())
    }

    @Test
    fun `настройки H264 находятся в первом кадре`() {
        val d = byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 3, 0, 0, 0, 1, 0x68, 9, 0, 0, 1, 0x65, 7, 7)
        val (sps, pps) = assertNotNull(PcServer.h264Setup(d))
        assertContentEquals(byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 3), sps); assertContentEquals(byteArrayOf(0, 0, 0, 1, 0x68, 9), pps)
        assertNull(PcServer.h264Setup(byteArrayOf(0, 0, 1, 0x65, 1)))
    }
}
