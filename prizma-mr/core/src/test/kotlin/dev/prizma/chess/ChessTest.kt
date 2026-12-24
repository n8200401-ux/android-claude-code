package dev.prizma.chess

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ChessTest {
    private fun perft(b: Board, d: Int): Long {
        if (d == 0) return 1
        val moves = b.legalMoves()
        if (d == 1) return moves.size.toLong()
        var n = 0L
        for (m in moves) { b.make(m); n += perft(b, d - 1); b.unmake() }
        return n
    }

    // Общеизвестные контрольные числа: chessprogramming.org/Perft_Results
    @Test
    fun `число ходов из начальной позиции`() = assertEquals(197_281, perft(Board(), 4))

    @Test
    fun `рокировки, связки и превращения`() =
        assertEquals(97_862, perft(Board.fromFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"), 3))

    @Test
    fun `взятие на проходе и вскрытый шах`() =
        assertEquals(43_238, perft(Board.fromFen("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1"), 4))

    @Test
    fun `превращение с шахом и рокировка под боем`() =
        assertEquals(9_467, perft(Board.fromFen("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1"), 3))

    @Test
    fun `ход конём с шахом`() =
        assertEquals(62_379, perft(Board.fromFen("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8"), 3))

    @Test
    fun `отмена хода возвращает позицию до знака`() {
        val r = Random(5)
        repeat(40) {
            val b = Board()
            val fens = ArrayList<String>()
            for (n in 0 until 120) {
                val m = b.legalMoves().randomOrNull(r) ?: break
                fens += b.fen()
                b.make(m)
            }
            while (fens.isNotEmpty()) { b.unmake(); assertEquals(fens.removeAt(fens.size - 1), b.fen()) }
        }
    }

    private fun game(moves: String) = Game().also { g -> moves.split(' ').forEach { assertTrue(g.play(assertNotNull(Move.parse(it))), it) } }

    @Test
    fun `детский мат и запись партии`() {
        val g = game("e2e4 e7e5 f1c4 b8c6 d1h5 g8f6 h5f7")
        assertEquals(Outcome.WHITE_MATE, g.outcome)
        assertEquals("e4 e5 Bc4 Nc6 Qh5 Nf6 Qxf7#", g.notation.joinToString(" "))
        assertEquals(listOf(-Piece.PAWN), g.captured)
        assertFalse(g.play(Move.parse("e8f7")!!))
    }

    @Test
    fun `троекратное повторение`() {
        val g = game("g1f3 g8f6 f3g1 f6g8 g1f3 g8f6 f3g1 f6g8")
        assertEquals(Outcome.REPETITION, g.outcome)
    }

    @Test
    fun `пат и нехватка фигур`() {
        assertTrue(Board.fromFen("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1").run { legalMoves().isEmpty() && !inCheck() })
        assertTrue(Board.fromFen("8/8/4k3/8/8/2B1K3/8/8 w - - 0 1").insufficientMaterial())
        assertFalse(Board.fromFen("8/8/4k3/7p/8/4K3/8/8 w - - 0 1").insufficientMaterial())
    }

    @Test
    fun `рокировка, взятие на проходе и возврат хода`() {
        val g = game("e2e4 a7a6 e4e5 d7d5 e5d6 g8f6 g1f3 e7d6 f1e2 a6a5 e1g1")
        assertEquals("O-O", g.notation.last())
        assertEquals("exd6", g.notation[4])
        assertEquals(Piece.ROOK, g.board.cells[square("f1")])
        val before = game("e2e4 a7a6 e4e5 d7d5 e5d6").board.fen()
        g.undo(6)
        assertEquals(before, g.board.fen())
        assertEquals(1, g.captured.size)
    }

    @Test
    fun `в записи различаются одинаковые фигуры`() {
        val b = game("g1f3 a7a6 d2d3 a6a5 c1f4 a5a4 b1d2")
        assertEquals("Nbd2", b.notation.last())
    }

    @Test
    fun `разбор ходов отвергает мусор`() {
        for (s in listOf("", "e2", "e2e9", "i1a1", "e7e8k", "e2e4 ")) assertEquals(null, Move.parse(s), s)
        assertEquals("e7e8q", Move.parse("e7e8q").toString())
    }

    @Test
    fun `бот находит мат в один и в два хода и не отдаёт ферзя`() {
        assertEquals("a1a8", Bot(2).choose(Board.fromFen("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1")).toString())
        val b = Board.fromFen("kbK5/pp6/1P6/8/8/8/8/R7 w - - 0 1")
        assertEquals("a1a6", Bot(2).choose(b, 8000).toString())
        val hanging = Board.fromFen("rnb1kbnr/pppp1ppp/8/4p1q1/3PP3/8/PPP2PPP/RNBQKBNR w KQkq - 1 3")
        assertEquals("c1g5", Bot(1, Random(1)).choose(hanging).toString())
    }

    @Test
    fun `сильный бот обыгрывает новичка`() {
        val g = Game()
        val strong = Bot(2, Random(1))
        val weak = Bot(0, Random(2))
        while (!g.over && g.moves.size < 160) g.play((if (g.board.turn > 0) strong else weak).choose(g.board, 60)!!)
        val material = g.board.cells.sumOf { p -> (if (p > 0) 1 else -1) * intArrayOf(0, 1, 3, 3, 5, 9, 0)[kotlin.math.abs(p)] }
        assertTrue(g.outcome == Outcome.WHITE_MATE || material >= 9, "${g.outcome}, материал $material, ${g.notation}")
    }

    @Test
    fun `бот всегда ходит по правилам на всех уровнях`() {
        val r = Random(9)
        for (level in Bot.LEVELS.indices) {
            val b = Board()
            repeat(10) { b.legalMoves().randomOrNull(r)?.let(b::make) }
            repeat(4) { val m = Bot(level, r).choose(b, 150) ?: return@repeat; assertTrue(b.isLegal(m)); b.make(m) }
        }
    }
}
