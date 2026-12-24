package dev.prizma.chess

/** Фигуры: 1 пешка, 2 конь, 3 слон, 4 ладья, 5 ферзь, 6 король. Белые со знаком плюс, чёрные с минусом. */
object Piece {
    const val PAWN = 1
    const val KNIGHT = 2
    const val BISHOP = 3
    const val ROOK = 4
    const val QUEEN = 5
    const val KING = 6
    const val LETTERS = " PNBRQK"
}

/** Клетка 0..63: a1 = 0, h1 = 7, a8 = 56. */
fun square(name: String): Int = (name[0] - 'a') + (name[1] - '1') * 8
fun squareName(s: Int): String = "${'a' + s % 8}${'1' + s / 8}"

data class Move(val from: Int, val to: Int, val promotion: Int = 0) {
    override fun toString() = squareName(from) + squareName(to) + if (promotion != 0) Piece.LETTERS[promotion].lowercase() else ""

    companion object {
        fun parse(s: String): Move? {
            if (!Regex("[a-h][1-8][a-h][1-8][nbrq]?").matches(s)) return null
            return Move(square(s.substring(0, 2)), square(s.substring(2, 4)), if (s.length == 5) Piece.LETTERS.indexOf(s[4].uppercaseChar()) else 0)
        }
    }
}

/** Позиция с полными правилами. Ходы применяются на месте и отменяются, поэтому перебор не создаёт мусора. */
class Board private constructor(
    val cells: IntArray,
    /** 1 ход белых, -1 ход чёрных. */
    var turn: Int,
    private var castling: Int,
    /** Клетка, которую пешка только что перескочила, или -1. */
    var enPassant: Int,
    var halfmoves: Int,
    var fullmoves: Int,
) {
    constructor() : this(IntArray(64), 1, 15, -1, 0, 1) {
        val back = intArrayOf(4, 2, 3, 5, 6, 3, 2, 4)
        for (f in 0..7) {
            cells[f] = back[f]
            cells[8 + f] = Piece.PAWN
            cells[48 + f] = -Piece.PAWN
            cells[56 + f] = -back[f]
        }
    }

    private class Undo(val move: Move, val moved: Int, val captured: Int, val capturedAt: Int, val castling: Int, val enPassant: Int, val halfmoves: Int)

    private val history = ArrayList<Undo>()

    fun copy() = Board(cells.copyOf(), turn, castling, enPassant, halfmoves, fullmoves)

    fun kingSquare(side: Int): Int {
        for (i in 0..63) if (cells[i] == Piece.KING * side) return i
        return -1
    }

    fun attacked(sq: Int, by: Int): Boolean {
        val f = sq and 7
        val r = sq shr 3
        val pr = r - by
        if (pr in 0..7) {
            if (f > 0 && cells[pr * 8 + f - 1] == Piece.PAWN * by) return true
            if (f < 7 && cells[pr * 8 + f + 1] == Piece.PAWN * by) return true
        }
        for (d in KNIGHT_STEPS) if (at(f + d[0], r + d[1]) == Piece.KNIGHT * by) return true
        for (d in KING_STEPS) if (at(f + d[0], r + d[1]) == Piece.KING * by) return true
        for ((i, d) in KING_STEPS.withIndex()) {
            val straight = i < 4
            var x = f + d[0]
            var y = r + d[1]
            while (x in 0..7 && y in 0..7) {
                val p = cells[y * 8 + x] * by
                if (p != 0) {
                    if (p == Piece.QUEEN || p == (if (straight) Piece.ROOK else Piece.BISHOP)) return true
                    break
                }
                x += d[0]
                y += d[1]
            }
        }
        return false
    }

    fun inCheck(side: Int = turn): Boolean = kingSquare(side).let { it >= 0 && attacked(it, -side) }

    fun legalMoves(capturesOnly: Boolean = false): List<Move> {
        val side = turn
        return pseudoMoves(capturesOnly).filter {
            make(it)
            val ok = !inCheck(side)
            unmake()
            ok
        }
    }

    fun legalFrom(sq: Int) = legalMoves().filter { it.from == sq }
    fun isLegal(m: Move) = m in legalMoves()
    fun isCapture(m: Move) = cells[m.to] != 0 || (m.to == enPassant && kotlin.math.abs(cells[m.from]) == Piece.PAWN)

    private fun pseudoMoves(capturesOnly: Boolean): List<Move> {
        val out = ArrayList<Move>(48)
        for (s in 0..63) {
            val p = cells[s] * turn
            if (p <= 0) continue
            val f = s and 7
            val r = s shr 3
            when (p) {
                Piece.PAWN -> pawn(s, f, r, capturesOnly, out)
                Piece.KNIGHT -> steps(s, f, r, KNIGHT_STEPS, capturesOnly, out)
                Piece.KING -> {
                    steps(s, f, r, KING_STEPS, capturesOnly, out)
                    if (!capturesOnly) castle(s, out)
                }
                Piece.BISHOP -> slide(s, f, r, 4, 8, capturesOnly, out)
                Piece.ROOK -> slide(s, f, r, 0, 4, capturesOnly, out)
                Piece.QUEEN -> slide(s, f, r, 0, 8, capturesOnly, out)
            }
        }
        return out
    }

    private fun pawn(s: Int, f: Int, r: Int, capturesOnly: Boolean, out: MutableList<Move>) {
        val nr = r + turn
        if (nr !in 0..7) return
        val last = nr == 0 || nr == 7
        fun add(to: Int) {
            if (last) for (p in Piece.QUEEN downTo Piece.KNIGHT) out += Move(s, to, p) else out += Move(s, to)
        }
        val one = nr * 8 + f
        if (cells[one] == 0 && (!capturesOnly || last)) {
            add(one)
            if (r == (if (turn > 0) 1 else 6) && cells[one + 8 * turn] == 0) out += Move(s, one + 8 * turn)
        }
        for (df in intArrayOf(-1, 1)) {
            if (f + df !in 0..7) continue
            val to = one + df
            if (cells[to] * turn < 0 || to == enPassant) add(to)
        }
    }

    private fun steps(s: Int, f: Int, r: Int, d: Array<IntArray>, capturesOnly: Boolean, out: MutableList<Move>) {
        for (q in d) {
            val x = f + q[0]
            val y = r + q[1]
            if (x !in 0..7 || y !in 0..7) continue
            val t = cells[y * 8 + x] * turn
            if (t < 0 || (t == 0 && !capturesOnly)) out += Move(s, y * 8 + x)
        }
    }

    private fun slide(s: Int, f: Int, r: Int, a: Int, b: Int, capturesOnly: Boolean, out: MutableList<Move>) {
        for (i in a until b) {
            val d = KING_STEPS[i]
            var x = f + d[0]
            var y = r + d[1]
            while (x in 0..7 && y in 0..7) {
                val t = cells[y * 8 + x] * turn
                if (t > 0) break
                if (t < 0 || !capturesOnly) out += Move(s, y * 8 + x)
                if (t < 0) break
                x += d[0]
                y += d[1]
            }
        }
    }

    private fun castle(s: Int, out: MutableList<Move>) {
        val white = turn > 0
        val home = if (white) 4 else 60
        if (s != home || attacked(home, -turn)) return
        if (castling and (if (white) 1 else 4) != 0 && cells[home + 1] == 0 && cells[home + 2] == 0 && !attacked(home + 1, -turn)) {
            out += Move(home, home + 2)
        }
        if (castling and (if (white) 2 else 8) != 0 && cells[home - 1] == 0 && cells[home - 2] == 0 && cells[home - 3] == 0 && !attacked(home - 1, -turn)) {
            out += Move(home, home - 2)
        }
    }

    fun make(m: Move) {
        val p = cells[m.from]
        val kind = p * turn
        var capAt = m.to
        if (kind == Piece.PAWN && m.to == enPassant) capAt = m.to - 8 * turn
        val cap = cells[capAt]
        history += Undo(m, p, cap, capAt, castling, enPassant, halfmoves)
        cells[capAt] = 0
        cells[m.from] = 0
        cells[m.to] = if (m.promotion != 0) m.promotion * turn else p
        if (kind == Piece.KING && kotlin.math.abs(m.to - m.from) == 2) {
            val short = m.to > m.from
            val rf = if (short) m.from + 3 else m.from - 4
            cells[if (short) m.from + 1 else m.from - 1] = cells[rf]
            cells[rf] = 0
        }
        enPassant = if (kind == Piece.PAWN && kotlin.math.abs(m.to - m.from) == 16) (m.from + m.to) / 2 else -1
        castling = castling and mask(m.from) and mask(m.to)
        halfmoves = if (kind == Piece.PAWN || cap != 0) 0 else halfmoves + 1
        if (turn < 0) fullmoves++
        turn = -turn
    }

    fun unmake() {
        val u = history.removeAt(history.size - 1)
        turn = -turn
        if (turn < 0) fullmoves--
        val m = u.move
        cells[m.to] = 0
        cells[m.from] = u.moved
        cells[u.capturedAt] = u.captured
        if (u.moved * turn == Piece.KING && kotlin.math.abs(m.to - m.from) == 2) {
            val short = m.to > m.from
            val mid = if (short) m.from + 1 else m.from - 1
            cells[if (short) m.from + 3 else m.from - 4] = cells[mid]
            cells[mid] = 0
        }
        castling = u.castling
        enPassant = u.enPassant
        halfmoves = u.halfmoves
    }

    /** Нехватка фигур для мата: король против короля, лёгкая фигура, однопольные слоны. */
    fun insufficientMaterial(): Boolean {
        var knights = 0
        val bishops = intArrayOf(0, 0)
        for (s in 0..63) when (kotlin.math.abs(cells[s])) {
            0, Piece.KING -> {}
            Piece.KNIGHT -> knights++
            Piece.BISHOP -> bishops[(s + s / 8) and 1]++
            else -> return false
        }
        val b = bishops[0] + bishops[1]
        return knights + b <= 1 || (knights == 0 && (bishops[0] == 0 || bishops[1] == 0))
    }

    /** Ключ для троекратного повторения. Взятие на проходе учитывается, только если оно действительно возможно. */
    fun key(): String {
        val ep = if (enPassant >= 0 && legalMoves(true).any { it.to == enPassant && cells[it.from] * turn == Piece.PAWN }) enPassant else -1
        return fenCells() + " " + (if (turn > 0) "w" else "b") + " " + castling + " " + ep
    }

    private fun fenCells() = (7 downTo 0).joinToString("/") { r ->
        val sb = StringBuilder()
        var gap = 0
        for (f in 0..7) {
            val p = cells[r * 8 + f]
            if (p == 0) { gap++; continue }
            if (gap > 0) { sb.append(gap); gap = 0 }
            val c = Piece.LETTERS[kotlin.math.abs(p)]
            sb.append(if (p > 0) c else c.lowercaseChar())
        }
        if (gap > 0) sb.append(gap)
        sb
    }

    fun fen(): String {
        val c = buildString {
            if (castling and 1 != 0) append('K')
            if (castling and 2 != 0) append('Q')
            if (castling and 4 != 0) append('k')
            if (castling and 8 != 0) append('q')
        }.ifEmpty { "-" }
        return "${fenCells()} ${if (turn > 0) 'w' else 'b'} $c ${if (enPassant >= 0) squareName(enPassant) else "-"} $halfmoves $fullmoves"
    }

    private fun at(x: Int, y: Int) = if (x in 0..7 && y in 0..7) cells[y * 8 + x] else 0

    companion object {
        private val KNIGHT_STEPS = arrayOf(intArrayOf(1, 2), intArrayOf(2, 1), intArrayOf(2, -1), intArrayOf(1, -2), intArrayOf(-1, -2), intArrayOf(-2, -1), intArrayOf(-2, 1), intArrayOf(-1, 2))
        private val KING_STEPS = arrayOf(intArrayOf(0, 1), intArrayOf(1, 0), intArrayOf(0, -1), intArrayOf(-1, 0), intArrayOf(1, 1), intArrayOf(1, -1), intArrayOf(-1, -1), intArrayOf(-1, 1))

        private fun mask(s: Int) = when (s) {
            0 -> 13; 7 -> 14; 4 -> 12
            56 -> 7; 63 -> 11; 60 -> 3
            else -> 15
        }

        fun fromFen(fen: String): Board {
            val p = fen.trim().split(' ')
            val cells = IntArray(64)
            p[0].split('/').forEachIndexed { i, row ->
                var f = 0
                for (c in row) if (c.isDigit()) f += c - '0' else {
                    cells[(7 - i) * 8 + f] = Piece.LETTERS.indexOf(c.uppercaseChar()) * (if (c.isUpperCase()) 1 else -1)
                    f++
                }
            }
            var castling = 0
            for (c in p[2]) castling = castling or when (c) { 'K' -> 1; 'Q' -> 2; 'k' -> 4; 'q' -> 8; else -> 0 }
            return Board(cells, if (p[1] == "w") 1 else -1, castling, if (p[3] == "-") -1 else square(p[3]), p.getOrNull(4)?.toInt() ?: 0, p.getOrNull(5)?.toInt() ?: 1)
        }
    }
}
