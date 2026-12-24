package dev.prizma.scene

import dev.prizma.chess.Board
import dev.prizma.chess.Game
import dev.prizma.chess.Move
import dev.prizma.chess.Piece
import dev.prizma.chess.square
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Ray
import dev.prizma.core.Surface
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChessTableTest {
    private val head = Pose(Quat.axisAngle(Vec3.RIGHT, -0.6f), Vec3(0f, 0f, 0f))
    private val table = ChessTable(Pose(Quat.IDENTITY, Vec3(0f, -0.42f, -0.6f)), 0.45f)
    private val game = Game()

    init { table.sync(game.board) }

    private fun ray(local: Vec3, from: Vec3 = head.pos) = Ray(from, (table.pose.transform(local) - from).normalized())
    private fun at(s: String, y: Float = 0f) = table.squareCenter(square(s), y)

    private fun step(vararg p: ScenePointer, side: Int = 1, surfaces: List<Surface> = emptyList()): Move? {
        val m = table.step(p.toList(), if (game.board.turn == side) game.board.legalMoves() else emptyList(), head, side, surfaces)
        table.animate(0.016f)
        return m
    }

    private fun far(s: String, press: Boolean) = ScenePointer(1, ray(at(s)), press)

    private fun pinch(local: Vec3, press: Boolean) =
        ScenePointer(1, ray(local), press, pinch = table.pose.transform(local))

    @Test
    fun `клетки и координаты взаимно обратны, белые ближе к своему игроку`() {
        for (s in 0..63) table.squareCenter(s).let { assertEquals(s, table.squareAt(it.x, it.z)) }
        assertEquals(-1, table.squareAt(table.cell * 4.2f, 0f))
        assertTrue(at("e1").z > at("e8").z && at("a1").x < at("h1").x)
        assertEquals(32, table.tokens.size)
    }

    @Test
    fun `ход перетаскиванием лучом или пальцем по экрану`() {
        assertNull(step(far("e2", false)))
        assertEquals(square("e2"), table.hover)
        step(far("e2", true))
        assertEquals(2, table.targets.size)
        repeat(20) { step(far("e4", true)) }
        assertTrue(assertNotNull(table.held).pos.y > 0f, "фигура приподнята")
        assertEquals("e2e4", step(far("e4", false)).toString())
    }

    @Test
    fun `ход двумя касаниями`() {
        step(far("g1", true)); step(far("g1", false))
        assertEquals(square("g1"), table.selected)
        step(far("f3", false))
        assertEquals("g1f3", step(far("f3", true)).toString())
        assertNull(step(far("f3", false)))
    }

    @Test
    fun `ход рукой вплотную, как настоящей фигурой`() {
        val top = table.cell * 0.8f
        step(pinch(at("b1", top) + Vec3(0.008f, 0f, 0.006f), false))
        step(pinch(at("b1", top) + Vec3(0.008f, 0f, 0.006f), true))
        assertEquals(Piece.KNIGHT, table.held?.piece)
        val before = table.held!!.pos
        assertTrue(distance(before, table.squareCenter(square("b1"))) < 0.01f, "в момент захвата не прыгает")
        repeat(15) { step(pinch(at("c3", 0.15f), true)) }
        assertTrue(table.held!!.pos.y > 0.08f)
        repeat(15) { step(pinch(at("c3", top), true)) }
        assertEquals("b1c3", step(pinch(at("c3", top), false)).toString())
    }

    @Test
    fun `невозможный ход возвращает фигуру на место`() {
        step(far("e2", true))
        repeat(20) { step(far("e6", true)) }
        assertNull(step(far("e6", false)))
        repeat(60) { step() }
        val t = table.tokens.single { it.square == square("e2") }
        assertTrue(distance(t.pos, at("e2")) < 1e-4f)
        assertEquals(-1, table.selected)
    }

    @Test
    fun `чужие фигуры и чужой ход недоступны`() {
        step(far("e7", true))
        assertNull(table.held)
        step(far("e7", false))
        assertNull(step(far("e2", true), side = -1))
        assertNull(table.held)
    }

    @Test
    fun `рука пропала из кадра, фигура вернулась`() {
        step(far("d2", true))
        repeat(10) { step(far("d4", true)) }
        step()
        assertNull(table.held)
        repeat(60) { step() }
        assertTrue(distance(table.tokens.single { it.square == square("d2") }.pos, at("d2")) < 1e-4f)
    }

    @Test
    fun `взятие уносит фигуру к краю, возврат ставит обратно`() {
        for (m in listOf("e2e4", "d7d5", "e4d5")) game.play(Move.parse(m)!!)
        table.sync(game.board)
        repeat(60) { table.animate(0.016f) }
        assertEquals(32, table.tokens.size)
        val eaten = table.tokens.single { it.square < 0 }
        assertEquals(-Piece.PAWN, eaten.piece)
        assertTrue(abs(eaten.pos.x) > table.size / 2)
        game.undo(1)
        table.sync(game.board)
        repeat(60) { table.animate(0.016f) }
        assertEquals(square("d5"), eaten.square)
        assertTrue(distance(eaten.pos, at("d5")) < 1e-4f)
    }

    @Test
    fun `рокировка двигает обе фигуры, новая партия собирает доску`() {
        for (m in listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5", "e1g1")) game.play(Move.parse(m)!!)
        table.sync(game.board)
        repeat(60) { table.animate(0.016f) }
        assertEquals(Piece.KING, table.tokens.single { it.square == square("g1") }.piece)
        assertEquals(Piece.ROOK, table.tokens.single { it.square == square("f1") }.piece)
        table.sync(Board())
        repeat(60) { table.animate(0.016f) }
        assertEquals(32, table.tokens.size)
        assertEquals((0..15).toSet() + (48..63), table.tokens.map { it.square }.toSet())
        for (t in table.tokens) assertTrue(distance(t.pos, table.squareCenter(t.square)) < 1e-4f)
    }

    @Test
    fun `превращение спрашивает фигуру`() {
        val b = Board.fromFen("8/P6k/8/8/8/8/8/K7 w - - 0 1")
        val t = ChessTable(table.pose, 0.45f)
        t.sync(b)
        fun go(p: ScenePointer) = t.step(listOf(p), b.legalMoves(), head, 1, emptyList()).also { t.animate(0.016f) }
        go(far("a7", true)); go(far("a7", false))
        assertNull(go(far("a8", true)))
        assertNotNull(t.promotion)
        go(far("a8", false))
        val knight = Ray(head.pos, (t.pose.transform(t.promotionSpot(3) + Vec3.UP * 0.03f) - head.pos).normalized())
        go(ScenePointer(1, knight, false))
        assertEquals(3, t.promotionHover)
        assertEquals("a7a8n", go(ScenePointer(1, knight, true)).toString())
        b.make(Move.parse("a7a8n")!!)
        t.sync(b)
        assertEquals(3, t.tokens.size)
        assertEquals(Piece.KNIGHT, t.tokens.single { it.square == square("a8") }.piece)
    }

    @Test
    fun `доску можно перетащить за рамку на другой стол`() {
        val square = floatArrayOf(-0.6f, -0.4f, 0.6f, -0.4f, 0.6f, 0.4f, -0.6f, 0.4f)
        val desk = Surface(Pose(Quat.IDENTITY, Vec3(1.2f, -0.6f, -0.9f)), square)
        val rim = Vec3(0f, 0f, table.size / 2 - 0.004f)
        step(ScenePointer(1, ray(rim), false))
        assertTrue(table.hoverFrame)
        step(ScenePointer(1, ray(rim), true))
        assertTrue(table.movingBoard)
        val to = Ray(head.pos, (Vec3(1.2f, -0.6f, -0.9f) - head.pos).normalized())
        repeat(80) { step(ScenePointer(1, to, true), surfaces = listOf(desk)) }
        assertEquals(-0.6f, table.pose.pos.y, 0.01f)
        assertTrue(table.pose.pos.x > 0.9f, "${table.pose.pos}")
        assertEquals(1f, table.pose.rotate(Vec3.UP).y, 1e-3f)
        val toMe = Vec3(-table.pose.pos.x, 0f, -table.pose.pos.z).normalized()
        assertTrue((table.pose.rotate(Vec3(0f, 0f, 1f)) dot toMe) > 0.95f, "своя сторона повёрнута к игроку")
    }

    @Test
    fun `доска встаёт на найденный стол, без него висит на уровне стола`() {
        val sq = floatArrayOf(-0.5f, -0.3f, 0.5f, -0.3f, 0.5f, 0.3f, -0.5f, 0.3f)
        val desk = Surface(Pose(Quat.IDENTITY, Vec3(0.2f, -0.5f, -0.8f)), sq)
        val floor = Surface(Pose(Quat.IDENTITY, Vec3(0f, -1.5f, 0f)), FloatArray(8) { sq[it] * 8 })
        val p = ChessTable.place(head, 1, listOf(floor, desk), 0.45f)
        assertEquals(-0.5f, p.pos.y, 1e-3f)
        assertEquals(-0.42f, ChessTable.place(head, 1, listOf(floor), 0.45f).pos.y, 1e-3f)
        val black = ChessTable.place(head, -1, emptyList(), 0.45f)
        assertTrue(black.rotate(Vec3(0f, 0f, 1f)).z < -0.9f, "чёрные сидят со своей стороны")
    }

    @Test
    fun `изменение размера не теряет фигуры`() {
        table.size = 0.7f
        for (t in table.tokens) assertTrue(distance(t.pos, table.squareCenter(t.square)) < 1e-4f)
    }

    @Test
    fun `фигура в руке соперника движется вживую и возвращается`() {
        table.remoteDrag = square("e7") to Vec3(0.1f, 0.1f, 0f)
        repeat(60) { table.animate(0.016f) }
        val t = table.tokens.single { it.square == square("e7") }
        assertTrue(distance(t.pos, Vec3(0.1f, 0.1f, 0f)) < 0.01f)
        table.remoteDrag = null
        repeat(60) { table.animate(0.016f) }
        assertTrue(distance(t.pos, at("e7")) < 1e-4f)
    }

    @Test
    fun `доска целиком встаёт на стол, даже если стол дальше обычного места`() {
        val head = Pose(Quat.IDENTITY, Vec3(0f, 0f, 0f))
        val desk = Surface(Pose(Quat.IDENTITY, Vec3(0.1f, -0.45f, -0.95f)), floatArrayOf(-0.7f, -0.45f, 0.7f, -0.45f, 0.7f, 0.45f, -0.7f, 0.45f))
        val p = ChessTable.place(head, 1, listOf(desk), 0.42f)
        for (sx in listOf(-0.21f, 0.21f)) for (sz in listOf(-0.21f, 0.21f)) assertNotNull(desk.heightAt(p.transform(Vec3(sx, 0f, sz))), "угол $sx $sz висит в воздухе: $p")
        assertEquals(-0.45f, p.pos.y, 1e-3f)
        assertTrue(p.pos.z > -0.85f, "слишком далеко: $p")
    }
}
