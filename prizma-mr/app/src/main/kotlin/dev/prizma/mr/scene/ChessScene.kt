package dev.prizma.mr.scene

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import dev.prizma.chess.Move
import dev.prizma.chess.Piece
import dev.prizma.core.Pose
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.distance
import dev.prizma.core.lerp
import dev.prizma.mr.Sounds
import dev.prizma.mr.Stage
import dev.prizma.mr.gl.Eye
import dev.prizma.mr.gl.Gl
import dev.prizma.mr.gl.Mesh
import dev.prizma.mr.gl.Painter
import dev.prizma.mr.gl.Style
import dev.prizma.mr.gl.model
import dev.prizma.mr.gl.upload
import dev.prizma.mr.track.Anchor
import dev.prizma.net.Presence
import dev.prizma.scene.ChessShapes
import dev.prizma.scene.ChessTable
import kotlin.math.abs
import kotlin.random.Random

/** Доска на столе с фигурами, тенями и соперником напротив. */
class ChessScene(stage: Stage, @Volatile var session: ChessSession) : Scene(stage) {
    private val prefs = stage.prefs
    internal val table: ChessTable
    private val pieces = arrayOfNulls<Mesh>(7)
    private val boardTexture = Gl.bitmapTexture(paintBoard())
    private var anchor: Anchor? = null
    private var seen = -1
    private var shown: ChessSession? = null
    private var moves = 0
    private var lastMove: Move? = null
    private var check = -1
    private var turn = 1
    private var moving = false
    private var sentAt = 0L
    private var side = session.side

    /** Подсвечивать, куда можно пойти. */
    @Volatile var hints = true

    /** Соперник сидит в той же комнате: рисовать его голову незачем. */
    @Volatile var together = false

    /** Ставить доску туда, где лежит печатная метка. */
    @Volatile var byMarker = false
    @Volatile var size = prefs.boardSize

    // Соперник, сглаженный между редкими сообщениями.
    private var foeHead: Pose? = null
    private val foeHands = arrayOfNulls<Vec3>(2)
    private var foeAlpha = 0f

    init {
        for (k in 1..6) pieces[k] = ChessShapes.piece(k).upload()
        table = ChessTable(ChessTable.place(stage.head, side, stage.tracker?.surfaces.orEmpty(), size), size)
    }

    fun placeAgain(head: Pose) {
        table.pose = ChessTable.place(head, side, stage.tracker?.surfaces.orEmpty(), table.size)
        hold()
    }

    override val focus get() = table.pose.pos
    override fun recenter(head: Pose) { if (!byMarker || stage.tracker?.marker == null) placeAgain(head) }

    private fun hold() {
        anchor?.release()
        anchor = stage.tracker?.anchor(table.pose)
    }

    override fun update(t: Tick) {
        val s = session
        if (s !== shown) { shown = s; seen = -1; moves = 0; table.tokens.clear(); foeHead = null }
        if (table.size != size) table.size = size
        if (s.side != side) { side = s.side; if (!byMarker) table.pose = table.pose.let { Pose(it.rot * HALF, it.pos) }; hold() }

        val v = s.version
        if (v != seen) {
            seen = v
            s.read { g ->
                table.sync(g.board)
                ChessText.sound(g, moves)?.let { stage.sounds.play(it, 0.8f) }
                moves = g.moves.size
                lastMove = g.moves.lastOrNull()
                check = if (g.board.inCheck()) g.board.kingSquare(g.board.turn) else -1
                turn = g.board.turn
            }
        }

        val mark = if (byMarker) stage.tracker?.marker else null
        if (mark != null) {
            // Метка общая, поэтому доска у обоих стоит в одном месте. Белые со стороны нижнего края метки.
            table.pose = Pose(Quat.slerp(table.pose.rot, mark.rot, 0.2f), lerp(table.pose.pos, mark.pos, 0.2f))
        } else if (!table.movingBoard) anchor?.pose?.let { table.pose = it }

        val m = table.step(t.free(), s.legal(), t.head, side, t.surfaces)
        if (moving && !table.movingBoard) hold()
        moving = table.movingBoard
        if (m != null) s.play(m)

        for (p in t.free()) {
            val aim = when {
                table.hover >= 0 && p.pinch == null -> table.pose.transform(table.squareCenter(table.hover))
                table.hover >= 0 -> table.pose.transform(table.squareCenter(table.hover))
                table.hoverFrame || table.movingBoard -> boardPoint(p.ray)
                else -> null
            }
            if (aim != null && !p.blocked) { t.aims[p.id] = aim; t.taken += p.id }
        }

        foe(t, s)
        repeat(table.animate(t.dt).coerceAtMost(2)) { stage.sounds.play(if (it == 0) Sounds.Id.KNOCK else Sounds.Id.TAKE, 0.8f, 0.92f + Random.nextFloat() * 0.16f) }
    }

    private fun boardPoint(r: dev.prizma.core.Ray): Vec3? {
        val o = table.pose.inverse().transform(r.origin)
        val d = table.pose.rot.inverse().rotate(r.dir)
        if (d.y > -0.02f) return null
        val p = o + d * (-o.y / d.y)
        val lim = table.size
        return if (abs(p.x) < lim && abs(p.z) < lim) table.pose.transform(p) else null
    }

    /** Отправляем своё место за доской, показываем чужое. */
    private fun foe(t: Tick, s: ChessSession) {
        val peer = s.peer ?: run { table.remoteDrag = null; return }
        if (t.timeNs - sentAt > 90_000_000L) {
            sentAt = t.timeNs
            val inv = table.pose.inverse()
            val k = 1 / table.size
            val held = table.held
            val mine = Presence(
                Pose((inv.rot * t.head.rot).normalized(), inv.transform(t.head.pos) * k),
                t.hands.filter { it.active }.map { inv.transform(it.palm) * k },
                held?.square ?: -1, (held?.pos ?: Vec3.ZERO) * k,
            )
            peer.tick(mine)
        }
        val p = peer.presence
        table.remoteDrag = p?.takeIf { it.dragFrom >= 0 }?.let { it.dragFrom to it.dragAt * table.size }
        val a = (t.dt * 9).coerceAtMost(1f)
        foeAlpha = lerp(foeAlpha, if (p?.head != null && !together) 1f else 0f, a)
        p?.head?.let { h -> foeHead = foeHead?.let { Pose(Quat.slerp(it.rot, h.rot, a), lerp(it.pos, h.pos, a)) } ?: h }
        for (i in 0..1) foeHands[i] = p?.hands?.getOrNull(i)?.let { h -> foeHands[i]?.let { lerp(it, h, a) } ?: h }
    }

    override fun draw(p: Painter, eye: Eye) {
        val pose = table.pose
        val size = table.size
        val cell = table.cell
        val thick = size * 0.045f

        // Тень доски на настоящем столе.
        p.blend(true)
        val under = pose.pos - Vec3.UP * thick
        p.shape(Painter.SOFT, Pose(pose.rot * Painter.FLAT, under), size * 1.42f, size * 1.42f, 0x80000000.toInt(), size * 0.2f)
        p.blend(false)
        val body = Pose(pose.rot, pose.transform(Vec3(0f, -thick / 2 - 0.0006f, 0f)))
        p.lit(p.box, body.model(size, thick, size), 0xFF5A3A24.toInt(), 0xFF2E1B10.toInt(), Style.WOOD, 0.4f, bias = 0.25f)

        val sq = Painter.Squares()
        fun bit(s: Int) = if (s in 0..63) 1L shl s else 0L
        lastMove?.let { sq.last = bit(it.from) or bit(it.to) }
        sq.check = bit(check)
        sq.selected = bit(table.selected)
        if (hints) for (m in table.targets) { sq.targets = sq.targets or bit(m.to); if (table.tokens.any { it.square == m.to }) sq.taken = sq.taken or bit(m.to) }
        sq.hover = bit(table.hover)
        p.board(pose, size, boardTexture, sq, if (table.hoverFrame || table.movingBoard) 1f else 0f)

        p.shadowsBegin()
        val n = pose.rotate(Vec3.UP)
        val d = (n dot pose.pos)
        for (t in table.tokens) {
            val base = abs(t.pos.x) <= size / 2 && abs(t.pos.z) <= size / 2
            p.shadow(pieces[abs(t.piece)]!!, piece(t.pos, t.piece), n, if (base) d + 0.0004f else d - thick, 0.34f)
        }
        p.shadowsEnd()
        for (t in table.tokens) {
            // Съеденные стоят на столе рядом, на толщину доски ниже.
            val out = abs(t.pos.x) > size / 2 || abs(t.pos.z) > size / 2
            val at = if (out && t.pos.y < cell * 0.2f) t.pos - Vec3.UP * thick else t.pos
            val hot = t === table.held || (t.square >= 0 && t.square == table.hover && t.piece * turn > 0 && session.legal().isNotEmpty())
            figure(p, at, t.piece, if (hot) 0.22f else 0f, t === table.held)
        }

        table.promotion?.let { m ->
            val sign = if (m.to / 8 == 7) 1 else -1
            for (i in 0..3) {
                val spot = table.promotionSpot(i)
                p.blend(true)
                p.shape(Painter.SOFT, Pose(pose.rot * Painter.FLAT, pose.transform(spot)), cell * 1.3f, cell * 1.3f, if (i == table.promotionHover) Stage.AMBER else 0xA0141A2E.toInt(), cell * 0.4f)
                p.blend(false)
                figure(p, spot, ChessTable.PROMOTIONS[i] * sign, if (i == table.promotionHover) 0.3f else 0f)
            }
        }
        drawFoe(p, eye)
    }

    private fun piece(at: Vec3, piece: Int): FloatArray {
        // Кони смотрят на соперника вполоборота: сзади коня не отличить от слона.
        val rot = (if (piece > 0) table.pose.rot else table.pose.rot * HALF).let { if (abs(piece) == Piece.KNIGHT) it * SIDEWAYS else it }
        return Pose(rot, table.pose.transform(at)).model(table.cell)
    }

    private fun figure(p: Painter, at: Vec3, piece: Int, glow: Float, held: Boolean = false) {
        // Рука на доске всегда выше фигур, и только взятая фигура может быть перед пальцами.
        val white = piece > 0
        p.lit(pieces[abs(piece)]!!, piece(at, piece), if (white) 0xFFEBD8B4.toInt() else 0xFF4A2C1F.toInt(), if (white) 0xFFD2B383.toInt() else 0xFF1E110C.toInt(), Style.WOOD, if (white) 0.55f else 0.8f, emit = glow, bias = if (held) -0.05f else 0.25f)
    }

    /** Соперник: голова в очках и две руки на своих местах. */
    private fun drawFoe(p: Painter, eye: Eye) {
        val h = foeHead ?: return
        if (foeAlpha < 0.03f) return
        fun world(v: Vec3) = table.pose.transform(v * table.size)
        val head = Pose((table.pose.rot * h.rot).normalized(), world(h.pos))
        if (distance(head.pos, eye.pose.pos) < 0.28f) return
        p.blend(true, writeDepth = true)
        val skin = if (side > 0) 0xFF3E4C80.toInt() else 0xFFE9E2D2.toInt()
        // Голова чуть позади камеры телефона, очки перед ней.
        p.lit(p.sphere, Pose(head.rot, head.transform(Vec3(0f, 0.01f, 0.11f))).model(0.082f, 0.108f, 0.095f), skin, gloss = 0.3f, alpha = foeAlpha)
        p.lit(p.box, Pose(head.rot, head.transform(Vec3(0f, 0.015f, 0.025f))).model(0.17f, 0.085f, 0.06f), 0xFF20263F.toInt(), gloss = 0.8f, alpha = foeAlpha)
        p.lit(p.box, Pose(head.rot, head.transform(Vec3(0f, 0.015f, -0.006f))).model(0.15f, 0.06f, 0.004f), Stage.AMBER, emit = 0.5f, alpha = foeAlpha)
        for (a in foeHands) if (a != null) p.lit(p.sphere, Pose(head.rot, world(a)).model(0.034f, 0.026f, 0.044f), skin, gloss = 0.3f, alpha = foeAlpha)
        val name = session.peer?.peerName
        if (!name.isNullOrBlank()) p.label(p.text(name, -1, 0xC0141A2E.toInt(), 44f), Pose(Quat.facing(eye.pose.pos - head.pos), head.pos + Vec3.UP * 0.19f), 0.045f, foeAlpha)
        p.blend(false)
    }

    override fun stop() {
        anchor?.release()
        for (m in pieces) m?.delete()
        Gl.deleteTexture(boardTexture)
        session.close()
        stage.prefs.boardSize = table.size
    }

    private fun paintBoard(): Bitmap {
        val n = 1152
        val c = n / 9f
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val g = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        g.drawColor(0xFF4A2E1C.toInt())
        val r = Random(7)
        fun grain(x: Float, y: Float, w: Float, h: Float, dark: Boolean, along: Boolean) {
            val base = if (dark) intArrayOf(0xFF7C4E30.toInt(), 0xFF6E432A.toInt()) else intArrayOf(0xFFE6C79A.toInt(), 0xFFDDBB8A.toInt())
            p.alpha = 255
            p.shader = LinearGradient(x, y, if (along) x else x + w, if (along) y + h else y, base[0], base[1], Shader.TileMode.CLAMP)
            g.drawRect(x, y, x + w, y + h, p)
            p.shader = null
            g.save()
            g.clipRect(x, y, x + w, y + h)
            repeat(26) {
                p.color = if (dark) 0xFF3E2414.toInt() else 0xFFB48A55.toInt()
                p.alpha = 14 + r.nextInt(34)
                p.strokeWidth = 0.6f + r.nextFloat() * 2.4f
                val o = r.nextFloat()
                val bend = (r.nextFloat() - 0.5f) * 14
                if (along) g.drawLine(x + w * o, y, x + w * o + bend, y + h, p) else g.drawLine(x, y + h * o, x + w, y + h * o + bend, p)
            }
            g.restore()
        }
        grain(0f, 0f, n.toFloat(), c / 2, true, false); grain(0f, n - c / 2, n.toFloat(), c / 2, true, false)
        grain(0f, c / 2, c / 2, n - c, true, true); grain(n - c / 2, c / 2, c / 2, n - c, true, true)
        for (y in 0..7) for (x in 0..7) grain(c / 2 + x * c, c / 2 + y * c, c, c, (x + y) % 2 == 1, r.nextBoolean())
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0xFFE6C79A.toInt()
        g.drawRect(c / 2 - 3, c / 2 - 3, n - c / 2 + 3, n - c / 2 + 3, p)
        p.style = Paint.Style.FILL
        p.textSize = c * 0.27f
        p.typeface = Typeface.create("serif", Typeface.BOLD)
        for (i in 0..7) {
            val letter = ('a' + i).toString()
            val digit = (8 - i).toString()
            val mid = c + i * c
            g.drawText(letter, mid - p.measureText(letter) / 2, n - c * 0.17f, p)
            g.drawText(digit, c * 0.25f - p.measureText(digit) / 2, mid + c * 0.09f, p)
            // Для сидящего напротив подписи повёрнуты к нему.
            g.save(); g.rotate(180f, mid, c * 0.25f); g.drawText(letter, mid - p.measureText(letter) / 2, c * 0.25f + c * 0.09f, p); g.restore()
            g.save(); g.rotate(180f, n - c * 0.25f, mid); g.drawText(digit, n - c * 0.25f - p.measureText(digit) / 2, mid + c * 0.09f, p); g.restore()
        }
        return b
    }

    private companion object {
        val HALF = Quat.axisAngle(Vec3.UP, Math.PI.toFloat())
        val SIDEWAYS = Quat.axisAngle(Vec3.UP, 0.85f)
    }
}
