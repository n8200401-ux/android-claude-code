package dev.prizma.chess

import kotlin.math.abs

enum class Outcome(val text: String) {
    PLAYING(""),
    WHITE_MATE("Мат. Победили белые"),
    BLACK_MATE("Мат. Победили чёрные"),
    STALEMATE("Пат. Ничья"),
    MATERIAL("Ничья: не хватает фигур для мата"),
    FIFTY("Ничья по правилу 50 ходов"),
    REPETITION("Ничья: позиция повторилась трижды"),
    WHITE_RESIGNED("Белые сдались"),
    BLACK_RESIGNED("Чёрные сдались"),
    AGREED("Ничья по согласию"),
    WHITE_TIME("Время белых вышло"),
    BLACK_TIME("Время чёрных вышло"),
}

/** Партия: ходы, запись, счёт повторений и итог. */
class Game {
    var board = Board(); private set
    val moves = ArrayList<Move>()
    val notation = ArrayList<String>()

    /** Съеденные фигуры по порядку, со знаком стороны. */
    val captured = ArrayList<Int>()
    var outcome = Outcome.PLAYING; private set
    private val seen = HashMap<String, Int>()

    init {
        seen[board.key()] = 1
    }

    val over get() = outcome != Outcome.PLAYING

    fun play(m: Move): Boolean {
        if (over || !board.isLegal(m)) return false
        val san = san(m)
        val cap = if (board.cells[m.to] != 0) board.cells[m.to] else if (board.isCapture(m)) -board.turn * Piece.PAWN else 0
        if (cap != 0) captured += cap
        board.make(m)
        moves += m
        val k = board.key()
        val times = (seen[k] ?: 0) + 1
        seen[k] = times
        val replies = board.legalMoves()
        val check = board.inCheck()
        outcome = when {
            replies.isEmpty() && check -> if (board.turn < 0) Outcome.WHITE_MATE else Outcome.BLACK_MATE
            replies.isEmpty() -> Outcome.STALEMATE
            board.insufficientMaterial() -> Outcome.MATERIAL
            times >= 3 -> Outcome.REPETITION
            board.halfmoves >= 100 -> Outcome.FIFTY
            else -> Outcome.PLAYING
        }
        notation += san + if (check) (if (replies.isEmpty()) "#" else "+") else ""
        return true
    }

    fun finish(o: Outcome) {
        if (!over) outcome = o
    }

    /** Возврат хода: партия проигрывается заново без последних [n] ходов. */
    fun undo(n: Int) {
        val keep = moves.dropLast(n)
        load(keep)
    }

    fun load(list: List<Move>): Boolean {
        board = Board()
        moves.clear(); notation.clear(); captured.clear(); seen.clear()
        outcome = Outcome.PLAYING
        seen[board.key()] = 1
        return list.all { play(it) }
    }

    private fun san(m: Move): String {
        val p = abs(board.cells[m.from])
        if (p == Piece.KING && abs(m.to - m.from) == 2) return if (m.to > m.from) "O-O" else "O-O-O"
        val take = board.isCapture(m)
        val sb = StringBuilder()
        if (p == Piece.PAWN) {
            if (take) sb.append('a' + m.from % 8)
        } else {
            sb.append(Piece.LETTERS[p])
            val same = board.legalMoves().filter { it.to == m.to && it.from != m.from && abs(board.cells[it.from]) == p }
            if (same.isNotEmpty()) {
                if (same.none { it.from % 8 == m.from % 8 }) sb.append('a' + m.from % 8)
                else if (same.none { it.from / 8 == m.from / 8 }) sb.append('1' + m.from / 8)
                else sb.append(squareName(m.from))
            }
        }
        if (take) sb.append('x')
        sb.append(squareName(m.to))
        if (m.promotion != 0) sb.append('=').append(Piece.LETTERS[m.promotion])
        return sb.toString()
    }
}

/** Соперник-компьютер: перебор с отсечением, поиском взятий и лимитом времени. */
class Bot(private val level: Int, private val random: kotlin.random.Random = kotlin.random.Random.Default) {
    private var deadline = 0L
    private var nodes = 0
    @Volatile var cancelled = false

    private class Timeout : RuntimeException(null, null, false, false)

    fun choose(source: Board, timeMs: Long = LEVELS[level].timeMs): Move? {
        val b = source.copy()
        val root = b.legalMoves()
        if (root.size <= 1) return root.firstOrNull()
        val cfg = LEVELS[level]
        deadline = System.nanoTime() + timeMs * 1_000_000
        nodes = 0
        var best = root.shuffled(random).sortedByDescending { order(b, it) }.map { it to 0 }
        for (depth in 1..cfg.depth) {
            try {
                var alpha = -INF
                val scored = ArrayList<Pair<Move, Int>>()
                for ((m, _) in best) {
                    b.make(m)
                    // С разбросом нужны честные оценки всех ходов, поэтому окно не сужается.
                    val s = try { -search(b, depth - 1, -INF, if (cfg.noise > 0) INF else -alpha, 1) } finally { b.unmake() }
                    scored += m to s
                    alpha = maxOf(alpha, s)
                }
                best = scored.sortedByDescending { it.second }
                if (alpha > MATE - 100) break
            } catch (_: Timeout) {
                break
            }
        }
        if (cfg.noise == 0) return best[0].first
        return best.maxByOrNull { it.second + random.nextInt(cfg.noise) }!!.first
    }

    private fun search(b: Board, depth: Int, alphaIn: Int, beta: Int, ply: Int): Int {
        tick()
        if (b.halfmoves >= 100 || b.insufficientMaterial()) return 0
        val check = b.inCheck()
        if (depth <= 0 && !check) return quiet(b, alphaIn, beta)
        val moves = b.legalMoves()
        if (moves.isEmpty()) return if (check) -MATE + ply else 0
        if (ply > 24) return eval(b)
        var alpha = alphaIn
        for (m in moves.sortedByDescending { order(b, it) }) {
            b.make(m)
            val s = try { -search(b, depth - 1, -beta, -alpha, ply + 1) } finally { b.unmake() }
            if (s >= beta) return s
            if (s > alpha) alpha = s
        }
        return alpha
    }

    private fun quiet(b: Board, alphaIn: Int, beta: Int): Int {
        tick()
        val stand = eval(b)
        if (stand >= beta) return stand
        var alpha = maxOf(alphaIn, stand)
        for (m in b.legalMoves(true).sortedByDescending { order(b, it) }) {
            b.make(m)
            val s = try { -quiet(b, -beta, -alpha) } finally { b.unmake() }
            if (s >= beta) return s
            if (s > alpha) alpha = s
        }
        return alpha
    }

    private fun tick() {
        if (cancelled || (++nodes and 255 == 0 && System.nanoTime() > deadline)) throw Timeout()
    }

    private fun order(b: Board, m: Move): Int {
        val victim = VALUE[abs(b.cells[m.to])]
        return (if (victim > 0) 10 * victim - VALUE[abs(b.cells[m.from])] + 10_000 else 0) + VALUE[m.promotion]
    }

    private fun eval(b: Board): Int {
        var score = 0
        var heavy = 0
        for (s in 0..63) heavy += when (abs(b.cells[s])) { Piece.QUEEN -> 4; Piece.ROOK -> 2; Piece.KNIGHT, Piece.BISHOP -> 1; else -> 0 }
        val endgame = heavy <= 8
        for (s in 0..63) {
            val p = b.cells[s]
            if (p == 0) continue
            val side = if (p > 0) 1 else -1
            val r = if (side > 0) s / 8 else 7 - s / 8
            val f = s % 8
            val centre = 6 - (abs(2 * f - 7) + abs(2 * r - 7)) / 2
            score += side * (VALUE[abs(p)] + when (abs(p)) {
                Piece.PAWN -> r * r * (if (endgame) 3 else 1) + (if (f in 2..5 && r in 2..4) 12 else 0)
                Piece.KNIGHT -> centre * 7 - (if (r == 0) 12 else 0)
                Piece.BISHOP -> centre * 4 - (if (r == 0) 12 else 0)
                Piece.ROOK -> if (r == 6) 18 else if (f in 3..4) 8 else 0
                Piece.QUEEN -> centre * 2
                else -> if (endgame) centre * 8 else (if (r == 0) 20 else -20 * r) + (if (f <= 2 || f == 6) 18 else 0)
            })
        }
        return score * b.turn
    }

    class Level(val title: String, val depth: Int, val noise: Int, val timeMs: Long)

    companion object {
        val LEVELS = listOf(
            Level("Новичок", 1, 160, 600),
            Level("Любитель", 2, 45, 1200),
            Level("Сильный", 4, 0, 2500),
            Level("Мастер", 12, 0, 5000),
        )
        private const val INF = 1_000_000
        private const val MATE = 100_000
        private val VALUE = intArrayOf(0, 100, 320, 330, 500, 950, 0)
    }
}
