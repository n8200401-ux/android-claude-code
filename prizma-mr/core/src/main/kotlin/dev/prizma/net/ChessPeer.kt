package dev.prizma.net

import dev.prizma.chess.Game
import dev.prizma.chess.Move
import dev.prizma.chess.Outcome
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import java.io.Closeable
import java.util.Locale

/** Где голова и руки соперника и какую фигуру он несёт. Всё в системе доски, длины в долях её стороны. */
data class Presence(
    val head: Pose?,
    val hands: List<Vec3> = emptyList(),
    val dragFrom: Int = -1,
    val dragAt: Vec3 = Vec3.ZERO,
) {
    fun encode() = listOf(
        head?.let { "${v(it.pos)},${n(it.rot.x)},${n(it.rot.y)},${n(it.rot.z)},${n(it.rot.w)}" } ?: "",
        hands.take(2).joinToString(";") { v(it) },
        if (dragFrom >= 0) "$dragFrom,${v(dragAt)}" else "",
    ).joinToString("|")

    companion object {
        private fun n(f: Float) = String.format(Locale.ROOT, "%.3f", f)
        private fun v(p: Vec3) = "${n(p.x)},${n(p.y)},${n(p.z)}"

        fun decode(s: String): Presence? = try {
            val p = s.split('|')
            fun nums(t: String) = t.split(',').map { it.toFloat().also { f -> require(f.isFinite() && f in -50f..50f) } }
            val h = p[0].takeIf { it.isNotEmpty() }?.let(::nums)
            val d = p[2].takeIf { it.isNotEmpty() }?.let(::nums)
            Presence(
                h?.let { Pose(Quat(it[3], it[4], it[5], it[6]).normalized(), Vec3(it[0], it[1], it[2])) },
                p[1].split(';').filter { it.isNotEmpty() }.take(2).map { t -> nums(t).let { Vec3(it[0], it[1], it[2]) } },
                d?.get(0)?.toInt()?.takeIf { it in 0..63 } ?: -1,
                d?.let { Vec3(it[1], it[2], it[3]) } ?: Vec3.ZERO,
            )
        } catch (_: Exception) {
            null
        }
    }
}

enum class Offer { NONE, DRAW, UNDO, REMATCH }

/**
 * Партия на двух телефонах. Каждый раз отправляется вся партия целиком, а не отдельный ход, поэтому потеря
 * сообщений, повторы и обрыв связи ничего не ломают: после переподключения стороны сходятся сами.
 */
class ChessPeer(
    private val link: Link,
    val isHost: Boolean,
    private val myName: String,
    hostWhite: Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
) : Closeable {
    private val lock = Any()
    val game = Game()

    /** Номер партии и номер правки (растёт при возврате хода). Большая пара всегда главнее. */
    private var round = 1
    private var revision = 0
    private var hostSide = if (hostWhite) 1 else -1
    private var myOffer = Offer.NONE
    private var offerAt = 0
    private val session = java.util.UUID.randomUUID().toString().take(8)
    private var peerSession: String? = null

    @Volatile var peerName: String? = null; private set
    @Volatile var theirOffer = Offer.NONE; private set
    @Volatile var presence: Presence? = null; private set
    @Volatile private var heardAt = 0L
    @Volatile private var presenceAt = 0L
    private var sentAt = 0L
    private var closed = false

    /** Растёт при каждом изменении партии. */
    @Volatile var version = 0; private set

    val mySide get() = synchronized(lock) { if (isHost) hostSide else -hostSide }
    val myTurn get() = synchronized(lock) { !game.over && peerName != null && game.board.turn == (if (isHost) hostSide else -hostSide) }
    val linkUp get() = link.connected
    val peerOnline get() = peerName != null && clock() - heardAt < QUIET_MS
    val offered get() = synchronized(lock) { myOffer }

    init {
        link.onMessage = ::receive
    }

    fun <T> read(block: (Game) -> T): T = synchronized(lock) { block(game) }

    fun play(m: Move): Boolean {
        synchronized(lock) {
            if (!myTurn || !game.play(m)) return false
            changed()
        }
        push()
        return true
    }

    fun resign() {
        synchronized(lock) {
            if (game.over || peerName == null) return
            game.finish(if (mySide > 0) Outcome.WHITE_RESIGNED else Outcome.BLACK_RESIGNED)
            changed()
        }
        push()
    }

    /** Предложить или, если соперник уже предложил то же самое, согласиться. */
    fun offer(o: Offer) {
        synchronized(lock) {
            if (!allowed(o)) return
            if (theirOffer == o) accept(o) else { myOffer = o; offerAt = game.moves.size; version++ }
        }
        push()
    }

    fun decline() {
        synchronized(lock) { theirOffer = Offer.NONE; declined = declineKey(); version++ }
        push()
    }

    private var declined = ""
    private var lastOfferKey = ""
    private fun declineKey() = lastOfferKey

    private fun allowed(o: Offer) = peerName != null && when (o) {
        Offer.DRAW -> !game.over
        Offer.UNDO -> game.moves.isNotEmpty() && !game.over
        Offer.REMATCH -> game.over
        Offer.NONE -> true
    }

    private fun accept(o: Offer) {
        when (o) {
            Offer.DRAW -> game.finish(Outcome.AGREED)
            Offer.UNDO -> {
                // Просивший возвращает свой последний ход, а если на него уже ответили, то и ответ.
                game.undo(if (game.board.turn == mySide) 1 else 2)
                revision++
            }
            Offer.REMATCH -> {
                round++
                revision = 0
                hostSide = -hostSide
                game.load(emptyList())
            }
            Offer.NONE -> {}
        }
        changed()
    }

    private fun changed() {
        myOffer = Offer.NONE
        theirOffer = Offer.NONE
        version++
    }

    /** Вызывать несколько раз в секунду: повторяет состояние и следит за связью. */
    fun tick(mine: Presence? = null) {
        val now = clock()
        if (now - sentAt > (if (peerOnline) 1500 else 700)) push()
        if (mine != null && peerOnline) {
            val t = "P|" + mine.encode()
            if (link is MultiLink) link.sendLight(t) else link.send(t)
        }
        if (presence != null && now - presenceAt > 2500) presence = null
    }

    private fun push() {
        sentAt = clock()
        link.send(state())
    }

    private fun state() = synchronized(lock) {
        listOf(
            "S", session, myName.replace('|', ' ').take(24), round, revision, if (hostSide > 0) "w" else "b",
            game.outcome.name, "${myOffer.name}:$offerAt", game.moves.joinToString(" "), peerSession ?: "",
        ).joinToString("|")
    }

    private fun receive(text: String) {
        if (closed) return
        if (text.startsWith("P|")) {
            if (peerSession == null) return
            Presence.decode(text.substring(2))?.let { presence = it; presenceAt = clock(); heardAt = clock() }
            return
        }
        val p = text.split('|')
        if (p.size < 10 || p[0] != "S") return
        val answer = synchronized(lock) { merge(p) }
        if (answer) push()
    }

    /** Возвращает true, если у нас партия новее и соперника стоит обновить сразу. */
    private fun merge(p: List<String>): Boolean {
        val from = p[1]
        val known = peerSession
        // За доской двое. Третий с тем же кодом игру не перехватит, пока второй на связи.
        if (known != null && known != from && clock() - heardAt < QUIET_MS) return false
        val first = known != from
        if (first) { peerSession = from; version++ }
        heardAt = clock()
        if (peerName != p[2]) { peerName = p[2]; version++ }
        val r = p[3].toIntOrNull() ?: return false
        val v = p[4].toIntOrNull() ?: return false
        val side = if (p[5] == "w") 1 else -1
        val outcome = Outcome.entries.firstOrNull { it.name == p[6] } ?: return false
        val moves = p[8].split(' ').filter { it.isNotEmpty() }.map { Move.parse(it) ?: return false }

        if (first && r == round && v == revision && game.moves.isEmpty() && moves.isEmpty() && !isHost) hostSide = side
        val order = compareValuesBy(r to v, round to revision, { it.first }, { it.second })
        when {
            order > 0 -> {
                if (!Game().load(moves)) return false
                round = r
                revision = v
                hostSide = side
                game.load(moves)
                changed()
            }
            order < 0 -> return true
            !isHost && side != hostSide && game.moves.size <= moves.size -> { hostSide = side; version++ }
        }
        if (moves.size > game.moves.size && moves.subList(0, game.moves.size) == game.moves) {
            for (m in moves.drop(game.moves.size)) if (!game.play(m)) return false
            changed()
        }
        if (outcome != Outcome.PLAYING && !game.over && moves.size == game.moves.size) {
            val theirs = if (isHost) -hostSide else hostSide
            val fair = when (outcome) {
                Outcome.WHITE_RESIGNED -> theirs > 0
                Outcome.BLACK_RESIGNED -> theirs < 0
                Outcome.AGREED -> true
                else -> false
            }
            if (fair) { game.finish(outcome); changed() }
        }
        readOffer(p[7])
        return moves.size < game.moves.size || (game.over && outcome == Outcome.PLAYING)
    }

    private fun readOffer(s: String) {
        val o = Offer.entries.firstOrNull { it.name == s.substringBefore(':') } ?: Offer.NONE
        val at = s.substringAfter(':').toIntOrNull() ?: 0
        val key = "$s/$round/$revision"
        val live = o != Offer.NONE && allowed(o) && (at == game.moves.size || o == Offer.REMATCH)
        if (o == Offer.NONE) { declined = "" }
        lastOfferKey = key
        val next = if (live && key != declined) o else Offer.NONE
        // Оба попросили одно и то же одновременно: договорились. Решает хозяин, чтобы не сделать это дважды.
        if (next != Offer.NONE && next == myOffer && isHost) { accept(next); return }
        if (theirOffer != next) { theirOffer = next; version++ }
    }

    override fun close() {
        closed = true
        link.close()
    }

    companion object {
        const val QUIET_MS = 7000L
    }
}
