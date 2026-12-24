package dev.prizma.mr.scene

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import dev.prizma.chess.Bot
import dev.prizma.chess.Game
import dev.prizma.chess.Move
import dev.prizma.chess.Outcome
import dev.prizma.chess.Piece
import dev.prizma.mr.Prefs
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.net.Broker
import dev.prizma.net.ChessPeer
import dev.prizma.net.LanGuest
import dev.prizma.net.LanHost
import dev.prizma.net.Link
import dev.prizma.net.MqttLink
import dev.prizma.net.MultiLink
import dev.prizma.net.Offer
import dev.prizma.net.Presence
import dev.prizma.net.RoomCode
import dev.prizma.net.Seal
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Партия: с компьютером, вдвоём на одном телефоне или на двух. Вызывать можно из любого потока. */
class ChessSession(private val stage: Stage, val mode: Mode, private var mySide: Int, val botLevel: Int = 0, val peer: ChessPeer? = null, val code: String = "") {
    enum class Mode { BOT, SAME, NET }

    private val lock = Any()
    private val solo = Game()
    @Volatile private var soloVersion = 1
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile var thinking = false; private set
    private var bot: Bot? = null
    @Volatile private var closed = false

    val version get() = peer?.version ?: soloVersion
    fun <T> read(block: (Game) -> T): T = peer?.read(block) ?: synchronized(lock) { block(solo) }

    /** За какую сторону сидит человек. Вдвоём за одним телефоном доска не крутится. */
    val side get() = peer?.mySide ?: if (mode == Mode.SAME) 1 else mySide

    private var legalFor = -1
    private var legalList: List<Move> = emptyList()

    /** Ходы, которые человек может сделать прямо сейчас. */
    @Synchronized
    fun legal(): List<Move> {
        val v = version
        if (v != legalFor) {
            legalFor = v
            legalList = read { g -> if (g.over || !mine(g)) emptyList() else g.board.legalMoves() }
        }
        return legalList
    }

    private fun mine(g: Game) = when (mode) {
        Mode.BOT -> g.board.turn == mySide
        Mode.SAME -> true
        Mode.NET -> peer!!.myTurn
    }

    fun play(m: Move) {
        if (peer != null) { thread { peer.play(m) }; return }
        synchronized(lock) { if (!solo.play(m)) return; soloVersion++ }
        save()
        reply()
    }

    /** Компьютер думает в стороне от рендера. */
    fun reply() {
        if (mode != Mode.BOT || closed) return
        val board = synchronized(lock) { if (solo.over || solo.board.turn == mySide) return else solo.board.copy() }
        val started = soloVersion
        thinking = true
        worker.execute {
            val t0 = System.currentTimeMillis()
            val b = Bot(botLevel).also { bot = it }
            val m = try { b.choose(board) } catch (e: Exception) { Log.e("Prizma", "бот", e); board.legalMoves().firstOrNull() }
            // Мгновенный ответ выглядит неестественно и не даёт рассмотреть свой ход.
            val left = 650 - (System.currentTimeMillis() - t0)
            if (left > 0) Thread.sleep(left)
            synchronized(lock) { if (!closed && soloVersion == started && m != null) { solo.play(m); soloVersion++ } }
            thinking = false
            save()
        }
    }

    fun undo() {
        if (peer != null) { thread { peer.offer(Offer.UNDO) }; return }
        bot?.cancelled = true
        synchronized(lock) {
            val n = if (mode == Mode.BOT && solo.board.turn == mySide) 2 else 1
            if (solo.moves.size < n) return
            solo.undo(n)
            soloVersion++
        }
        thinking = false
        save()
        reply()
    }

    fun resign() {
        if (peer != null) { thread { peer.resign() }; return }
        synchronized(lock) { solo.finish(if ((if (mode == Mode.SAME) solo.board.turn else mySide) > 0) Outcome.WHITE_RESIGNED else Outcome.BLACK_RESIGNED); soloVersion++ }
        save()
    }

    /** Новая партия, стороны меняются. */
    fun again() {
        if (peer != null) { thread { peer.offer(Offer.REMATCH) }; return }
        bot?.cancelled = true
        synchronized(lock) { solo.load(emptyList()); if (mode == Mode.BOT) mySide = -mySide; soloVersion++ }
        thinking = false
        save()
        reply()
    }

    fun offer(o: Offer) = peer?.let { p -> thread { p.offer(o) } }
    fun decline() = peer?.let { p -> thread { p.decline() } }

    private fun save() {
        if (peer != null) return
        stage.prefs.savedGame = synchronized(lock) { if (solo.over || solo.moves.isEmpty()) "" else "${mode.name} $mySide $botLevel ${solo.moves.joinToString(" ")}" }
    }

    fun close() {
        closed = true
        bot?.cancelled = true
        worker.shutdown()
        peer?.let { p -> thread { p.close() } }
    }

    companion object {
        /** Продолжение прошлой партии. */
        fun restore(stage: Stage): ChessSession? {
            val p = stage.prefs.savedGame.split(' ')
            if (p.size < 4) return null
            val moves = p.drop(3).map { Move.parse(it) ?: return null }
            val s = ChessSession(stage, Mode.entries.firstOrNull { it.name == p[0] } ?: return null, p[1].toIntOrNull() ?: 1, (p[2].toIntOrNull() ?: 0).coerceIn(Bot.LEVELS.indices))
            if (!s.solo.load(moves)) return null
            s.reply()
            return s
        }
    }
}

/** Поиск соперника: по Wi-Fi без кода и через интернет по коду. */
class ChessLobby(private val stage: Stage) {
    class Found(val name: String, val host: String, val port: Int)

    private val prefs: Prefs get() = stage.prefs
    private val nsd = stage.activity.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val multicast = (stage.activity.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("prizma").apply { setReferenceCounted(false) }
    @Volatile var found: List<Found> = emptyList(); private set
    var onChange: () -> Unit = {}
    private var searching: NsdManager.DiscoveryListener? = null
    private var announcing: NsdManager.RegistrationListener? = null
    private val me = java.util.UUID.randomUUID().toString().take(4)

    internal var port = 0; private set

    val name get() = prefs.playerName.ifBlank { "Игрок" }

    fun host(white: Boolean): ChessSession {
        val code = RoomCode.create()
        val lan = try { LanHost() } catch (_: java.io.IOException) { null }
        port = lan?.port ?: 0
        if (lan != null) announce(lan.port)
        val seal = Seal(code)
        val links: List<Link> = listOfNotNull(lan) + Broker.PUBLIC.map { MqttLink(it, seal, true) }
        return ChessSession(stage, ChessSession.Mode.NET, 0, peer = ChessPeer(MultiLink(links), true, name, white), code = code)
    }

    fun join(code: String): ChessSession? {
        val c = RoomCode.clean(code) ?: return null
        val seal = Seal(c)
        return ChessSession(stage, ChessSession.Mode.NET, 0, peer = ChessPeer(MultiLink(Broker.PUBLIC.map { MqttLink(it, seal, false) }), false, name, true), code = c)
    }

    fun join(f: Found) = ChessSession(stage, ChessSession.Mode.NET, 0, peer = ChessPeer(LanGuest(f.host, f.port), false, name, true))

    private fun announce(port: Int) {
        stopAnnounce()
        val info = NsdServiceInfo().apply { serviceName = "$name~$me"; serviceType = TYPE; setPort(port) }
        val l = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { Log.w("Prizma", "NSD: не объявился, $e") }
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
        }
        announcing = l
        try { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) } catch (e: Exception) { Log.w("Prizma", "NSD", e); announcing = null }
    }

    fun stopAnnounce() { announcing?.let { try { nsd.unregisterService(it) } catch (_: IllegalArgumentException) {} }; announcing = null }

    fun search() {
        if (searching != null) return
        multicast.acquire()
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(t: String, e: Int) { Log.w("Prizma", "NSD: поиск не начался, $e"); searching = null }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onServiceFound(i: NsdServiceInfo) { if (!i.serviceName.contains("~$me")) resolve(i, 3) }
            override fun onServiceLost(i: NsdServiceInfo) { found = found.filter { it.name != i.serviceName }; stage.ui { onChange() } }
        }
        searching = l
        try { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) } catch (e: Exception) { Log.w("Prizma", "NSD", e); searching = null }
    }

    /** Android уточняет адреса по одному и отвечает «занято», если спросить сразу про двоих. */
    @Suppress("DEPRECATION")
    private fun resolve(i: NsdServiceInfo, tries: Int) {
        nsd.resolveService(i, object : NsdManager.ResolveListener {
            override fun onResolveFailed(s: NsdServiceInfo, e: Int) { if (tries > 0) stage.main.postDelayed({ if (searching != null) resolve(i, tries - 1) }, 700) }
            override fun onServiceResolved(s: NsdServiceInfo) {
                val h = s.host?.hostAddress ?: return
                found = found.filter { it.name != s.serviceName } + Found(s.serviceName, h, s.port)
                stage.ui { onChange() }
            }
        })
    }

    fun stopSearch() {
        searching?.let { try { nsd.stopServiceDiscovery(it) } catch (_: IllegalArgumentException) {} }
        searching = null
        found = emptyList()
        if (multicast.isHeld) multicast.release()
    }

    fun close() { stopSearch(); stopAnnounce() }

    private companion object { const val TYPE = "_prizmachess._tcp." }
}

object ChessText {
    fun status(s: ChessSession): String = s.read { g ->
        val p = s.peer
        when {
            g.over -> g.outcome.text
            p != null && p.peerName == null -> if (p.isHost) "Жду соперника" else "Подключаюсь"
            p != null && !p.peerOnline -> "${p.peerName} не на связи. Партия сохранится"
            else -> {
                val check = if (g.board.inCheck()) "Шах! " else ""
                check + when {
                    s.mode == ChessSession.Mode.SAME -> if (g.board.turn > 0) "Ход белых" else "Ход чёрных"
                    g.board.turn == s.side -> "Твой ход"
                    p != null -> "Ходит ${p.peerName}"
                    else -> "Телефон думает"
                }
            }
        }
    }

    fun sound(g: Game, was: Int): Sounds.Id? = when {
        g.moves.size <= was -> null
        g.over || g.board.inCheck() -> Sounds.Id.ALERT
        else -> null
    }

    val VALUE = intArrayOf(0, 1, 3, 3, 5, 9, 0)
    fun material(g: Game) = g.captured.sumOf { -VALUE[kotlin.math.abs(it)] * (if (it > 0) 1 else -1) }
    val SIGN = charArrayOf(' ', '♟', '♞', '♝', '♜', '♛', '♚').also { check(it.size == Piece.KING + 1) }
}
