package dev.prizma.net

import dev.prizma.chess.Bot
import dev.prizma.chess.Move
import dev.prizma.chess.Outcome
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Пара каналов в памяти, которые теряют и повторяют сообщения. */
private class Lossy(private val r: Random, private val loss: Double) {
    inner class End : Link {
        lateinit var other: End
        override var onMessage: (String) -> Unit = {}
        override var connected = true
        val inbox = ArrayDeque<String>()
        override fun send(text: String) {
            if (!connected || !other.connected || r.nextDouble() < loss) return
            other.inbox += text
            if (r.nextDouble() < 0.1) other.inbox += text
        }
        override fun close() { connected = false }
    }

    val a = End()
    val b = End()

    init { a.other = b; b.other = a }

    fun deliver() {
        while (a.inbox.isNotEmpty() || b.inbox.isNotEmpty()) {
            a.inbox.removeFirstOrNull()?.let { a.onMessage(it) }
            b.inbox.removeFirstOrNull()?.let { b.onMessage(it) }
        }
    }
}

/** Крошечный сервер MQTT: ровно то, чем пользуется приложение. */
class MiniBroker : Closeable {
    private val server = ServerSocket(0)
    val port get() = server.localPort
    private val subs = ConcurrentHashMap<Socket, Pair<String, DataOutputStream>>()
    val seen = CopyOnWriteArrayList<ByteArray>()
    @Volatile var topics = setOf<String>()

    init {
        thread(isDaemon = true) {
            while (true) {
                val s = try { server.accept() } catch (_: Exception) { return@thread }
                thread(isDaemon = true) { try { serve(s) } catch (_: Exception) {} finally { subs.remove(s); s.close() } }
            }
        }
    }

    private fun serve(s: Socket) {
        val i = DataInputStream(s.getInputStream())
        val o = DataOutputStream(s.getOutputStream().buffered())
        while (true) {
            val (t, b) = Mqtt.read(i)
            synchronized(o) {
                when (t and 0xF0) {
                    0x10 -> { check(String(b, 2, 4) == "MQTT" && b[6].toInt() == 4); Mqtt.write(o, 0x20, byteArrayOf(0, 0)) }
                    0x80 -> {
                        val n = b[2] * 256 + b[3]
                        subs[s] = String(b, 4, n) to o
                        Mqtt.write(o, 0x90, byteArrayOf(b[0], b[1], 0))
                    }
                    0xC0 -> Mqtt.write(o, 0xD0, byteArrayOf())
                    else -> {}
                }
                o.flush()
            }
            if (t and 0xF0 == 0x30) {
                val topic = String(b, 2, b[0] * 256 + b[1])
                topics = topics + topic
                seen += b.copyOfRange(2 + topic.length, b.size)
                for ((want, out) in subs.values) if (want == topic) synchronized(out) { Mqtt.write(out, 0x30, b); out.flush() }
            }
        }
    }

    fun dropAll() = subs.keys.forEach { it.close() }
    override fun close() { server.close(); dropAll() }
}

class NetTest {
    private var now = 1_000_000L

    private fun await(what: String, ms: Long = 9000, check: () -> Boolean) {
        val end = System.nanoTime() + ms * 1_000_000
        while (!check()) {
            assertTrue(System.nanoTime() < end, "не дождались: $what")
            Thread.sleep(10)
        }
    }

    private fun pair(loss: Double = 0.0, seed: Int = 1): Triple<ChessPeer, ChessPeer, Lossy> {
        val l = Lossy(Random(seed), loss)
        return Triple(ChessPeer(l.a, true, "Хозяин", true) { now }, ChessPeer(l.b, false, "Гость", true) { now }, l)
    }

    private fun Triple<ChessPeer, ChessPeer, Lossy>.run(steps: Int = 1) = repeat(steps) {
        now += 400
        first.tick(); second.tick(); third.deliver()
    }

    private fun Triple<ChessPeer, ChessPeer, Lossy>.go(s: String) {
        for (m in s.split(' ')) {
            val mover = if (first.myTurn) first else second
            assertTrue(mover.play(Move.parse(m)!!), m)
            run(3)
        }
    }

    @Test
    fun `партия доигрывается, даже если теряется половина сообщений`() {
        val t = pair(loss = 0.5, seed = 4)
        t.run(20)
        val bot = Bot(0, Random(3))
        var guard = 0
        while (!t.first.game.over && t.first.game.moves.size < 80 && guard++ < 4000) {
            for (p in listOf(t.first, t.second)) if (p.myTurn) p.play(bot.choose(p.game.board, 5)!!)
            t.run()
        }
        t.run(20)
        assertTrue(t.first.game.moves.size >= 40, "${t.first.game.moves.size}")
        assertEquals(t.first.game.moves, t.second.game.moves)
        assertEquals(t.first.game.board.fen(), t.second.game.board.fen())
        assertEquals("Гость", t.first.peerName)
    }

    @Test
    fun `чужим цветом и не в свой ход ходить нельзя`() {
        val t = pair()
        assertFalse(t.first.play(Move.parse("e2e4")!!), "соперника ещё нет")
        t.run(3)
        assertFalse(t.second.play(Move.parse("e7e5")!!))
        assertTrue(t.first.play(Move.parse("e2e4")!!))
        assertFalse(t.first.play(Move.parse("d2d4")!!))
    }

    @Test
    fun `после обрыва стороны сходятся сами`() {
        val t = pair()
        t.run(3)
        t.go("e2e4 e7e5")
        t.third.a.connected = false
        assertTrue(t.first.play(Move.parse("g1f3")!!))
        t.run(30)
        assertFalse(t.second.peerOnline)
        assertEquals(2, t.second.game.moves.size)
        t.third.a.connected = true
        t.run(5)
        assertEquals(3, t.second.game.moves.size)
        assertTrue(t.second.peerOnline)
    }

    @Test
    fun `возврат хода по согласию`() {
        val t = pair()
        t.run(3)
        t.go("e2e4 e7e5 d1h5")
        t.first.offer(Offer.UNDO)
        t.run(2)
        assertEquals(Offer.UNDO, t.second.theirOffer)
        t.second.offer(Offer.UNDO)
        t.run(4)
        assertEquals(listOf("e2e4", "e7e5"), t.first.game.moves.map { it.toString() })
        assertEquals(t.first.game.moves, t.second.game.moves)
        assertEquals(Offer.NONE, t.first.offered)
        assertTrue(t.first.myTurn)
        t.go("d2d4 e5d4")
        assertEquals(4, t.second.game.moves.size)
    }

    @Test
    fun `ничья, отказ от ничьей и реванш со сменой цвета`() {
        val t = pair()
        t.run(3)
        t.go("e2e4")
        t.first.offer(Offer.DRAW)
        t.run(2)
        t.second.decline()
        t.run(3)
        assertEquals(Offer.NONE, t.second.theirOffer, "отклонённое предложение не всплывает снова")
        t.go("e7e5")
        t.second.offer(Offer.DRAW)
        t.run(2)
        t.first.offer(Offer.DRAW)
        t.run(3)
        assertEquals(Outcome.AGREED, t.first.game.outcome)
        assertEquals(Outcome.AGREED, t.second.game.outcome)
        t.second.offer(Offer.REMATCH)
        t.run(2)
        t.first.offer(Offer.REMATCH)
        t.run(4)
        assertEquals(-1, t.first.mySide)
        assertEquals(1, t.second.mySide)
        assertTrue(t.first.game.moves.isEmpty() && t.second.game.moves.isEmpty())
        assertTrue(t.second.myTurn)
        t.go("d2d4 d7d5")
        assertEquals(t.first.game.moves, t.second.game.moves)
    }

    @Test
    fun `одновременные просьбы о реванше дают одну новую партию`() {
        val t = pair()
        t.run(3)
        t.go("f2f3 e7e5 g2g4 d8h4")
        assertEquals(Outcome.BLACK_MATE, t.second.game.outcome)
        t.first.offer(Offer.REMATCH)
        t.second.offer(Offer.REMATCH)
        t.run(5)
        assertEquals(-1, t.first.mySide)
        assertEquals(1, t.second.mySide)
        assertFalse(t.first.game.over || t.second.game.over)
    }

    @Test
    fun `сдача доходит, а сдать за соперника нельзя`() {
        val t = pair()
        t.run(3)
        t.go("e2e4")
        t.third.b.onMessage("S|x|Гость|1|0|w|BLACK_RESIGNED|NONE:0|e2e4|")
        assertFalse(t.second.game.over)
        t.second.resign()
        t.run(3)
        assertEquals(Outcome.BLACK_RESIGNED, t.first.game.outcome)
    }

    @Test
    fun `мусор и третий игрок не ломают партию`() {
        val t = pair()
        t.run(3)
        t.go("e2e4 e7e5")
        val before = t.first.game.board.fen()
        for (s in listOf("", "S", "S|||||||||", "P|1,2|", "S|zz|Вор|9|9|w|PLAYING|NONE:0|e2e4|", "S|zz|a|1|0|w|PLAYING|NONE:0|a1a1 b|", "привет", "S|" + "9|".repeat(50))) {
            t.third.a.onMessage(s)
        }
        assertEquals(before, t.first.game.board.fen())
        assertEquals("Гость", t.first.peerName)
        t.go("g1f3")
        assertEquals(3, t.second.game.moves.size)
    }

    @Test
    fun `присутствие соперника кодируется туда и обратно`() {
        val p = Presence(Pose(Quat.axisAngle(Vec3.UP, 1f), Vec3(0.1f, 1.2f, -0.9f)), listOf(Vec3(0f, 0.2f, 0.3f), Vec3(1f, 0f, 0f)), 12, Vec3(0.1f, 0.2f, 0.3f))
        val q = assertNotNull(Presence.decode(p.encode()))
        assertEquals(12, q.dragFrom)
        assertEquals(2, q.hands.size)
        assertEquals(1.2f, q.head!!.pos.y, 1e-3f)
        assertEquals(Presence(null), Presence.decode(Presence(null).encode()))
        for (s in listOf("", "|", "NaN,1,1,0,0,0,1||", "1||", "||99,1,1,1x")) assertNull(Presence.decode(s)?.takeIf { it.head != null || it.dragFrom >= 0 }, s)
        val t = pair()
        t.run(3)
        t.first.tick(p); t.third.deliver()
        assertEquals(12, t.second.presence?.dragFrom)
        t.run(10)
        assertNull(t.second.presence, "устаревшее место не висит вечно")
    }

    @Test
    fun `код комнаты прощает регистр, пробелы и русскую раскладку`() {
        val c = RoomCode.create()
        assertEquals(8, c.length)
        assertEquals("ABCH2345", RoomCode.clean(" авсн-2345 "))
        assertNull(RoomCode.clean("ABC"))
        assertNull(RoomCode.clean("ABCDEFG0"))
        assertNotEquals(RoomCode.create(), c)
    }

    @Test
    fun `по Wi-Fi партия идёт и переживает переподключение гостя`() {
        val hostLink = LanHost()
        val host = ChessPeer(hostLink, true, "A", true)
        val firstLink = LanGuest("127.0.0.1", hostLink.port)
        val guest = ChessPeer(firstLink, false, "B", true)
        thread(isDaemon = true) { while (true) { host.tick(); guest.tick(); Thread.sleep(50) } }
        await("знакомство") { host.peerName == "B" && guest.peerName == "A" }
        assertTrue(host.play(Move.parse("e2e4")!!))
        await("ход белых") { guest.game.moves.size == 1 }
        assertTrue(guest.play(Move.parse("c7c5")!!))
        await("ход чёрных") { host.game.moves.size == 2 }
        host.close(); guest.close()
        assertFalse(hostLink.connected)
    }

    @Test
    fun `через сервер партия идёт, содержимое зашифровано, обрыв не страшен`() {
        MiniBroker().use { broker ->
            val code = "ABCD2345"
            fun link(host: Boolean) = MultiLink(listOf(MqttLink(Broker("127.0.0.1", broker.port, tls = false), Seal(code), host)))
            val host = ChessPeer(link(true), true, "СекретноеИмя", false)
            val guest = ChessPeer(link(false), false, "B", true)
            var run = true
            thread(isDaemon = true) { while (run) { host.tick(Presence(Pose.IDENTITY)); guest.tick(); Thread.sleep(50) } }
            await("знакомство") { host.peerName == "B" && guest.peerName == "СекретноеИмя" }
            await("цвет") { guest.mySide == 1 && host.mySide == -1 }
            assertTrue(guest.play(Move.parse("e2e4")!!))
            await("ход") { host.game.moves.size == 1 }
            await("присутствие") { guest.presence?.head != null }
            broker.dropAll()
            host.play(Move.parse("e7e5")!!)
            await("ход после обрыва") { guest.game.moves.size == 2 }
            assertTrue(broker.seen.none { String(it).contains("Секретное") || String(it).contains("e2e4") })
            assertTrue(broker.topics.none { code in it })
            run = false
            host.close(); guest.close()
        }
    }

    @Test
    fun `чужой код не открывает сообщения`() {
        val s = Seal("ABCD2345")
        val data = s.seal("ход")
        assertEquals("ход", Seal("ABCD2345").open(data))
        assertNull(Seal("ABCD2346").open(data))
        data[20] = (data[20] + 1).toByte()
        assertNull(s.open(data))
        assertNull(s.open(ByteArray(3)))
    }
}
