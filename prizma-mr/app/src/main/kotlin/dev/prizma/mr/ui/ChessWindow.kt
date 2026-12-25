package dev.prizma.mr.ui

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.prizma.chess.Bot
import dev.prizma.mr.R
import dev.prizma.mr.scene.ChessScene
import dev.prizma.mr.scene.ChessSession
import dev.prizma.mr.scene.ChessText
import dev.prizma.net.Offer
import kotlin.math.abs
import kotlin.random.Random

/** Шахматы: выбор соперника, а во время игры табло и кнопки. Сама доска стоит на столе отдельно. */
class ChessWindow(desk: Desk) : AppWindow(desk, "Шахматы", 1120, 760, 0.72f, dist = 1.2f) {
    private enum class Page { START, BOT, FRIEND, JOIN, GAME }
    private var page = Page.START
    private lateinit var body: FrameLayout
    private val lobby get() = desk.lobby
    private var current by desk::chess
    private var together by desk::together
    private var side = 0
    private var shownVersion = -1
    private var shownStatus = ""
    private var nearby: LinearLayout? = null
    private lateinit var status: TextView
    private lateinit var notes: TextView
    private lateinit var lost: TextView
    private lateinit var actions: LinearLayout
    private lateinit var code: FrameLayout

    override fun build(ui: Ui): View {
        body = FrameLayout(ui.context).apply { setBackgroundColor(Skin.INK) }
        lobby.onChange = { fillNearby() }
        if (current != null) page = Page.GAME
        fill()
        stage.main.postDelayed(::watch, 200)
        return body
    }

    private fun go(p: Page) { page = p; desk.keyboard.hide(); if (p == Page.FRIEND) lobby.search() else lobby.stopSearch(); fill() }

    private fun pickSide() = when (side) { 0 -> 1; 1 -> -1; else -> if (Random.nextBoolean()) 1 else -1 }

    private fun begin(s: ChessSession) {
        current = s
        stage.gl {
            val old = stage.scene(ChessScene::class.java)
            if (old != null) { old.session.close(); old.session = s } else stage.scenes += ChessScene(stage, s)
        }
        // Табло уезжает вбок, чтобы не заслонять доску.
        panel.place(dev.prizma.core.Layout.inFront(stage.head, -34f, 1.25f, -0.02f, tilt = stage.tilt))
        s.reply()
        go(Page.GAME)
    }

    private fun fill(): Unit = with(ui) {
        body.removeAllViews()
        nearby = null
        val sides = { chips(listOf("Белые", "Чёрные", "Случайно"), side) { side = it } }
        val back = { round(R.drawable.ic_back) { go(Page.START) } }
        val view = when (page) {
            Page.START -> page(
                title("Шахматы на твоём столе"),
                card(R.drawable.ic_robot, "Против телефона", "Четыре уровня: от новичка до мастера") { go(Page.BOT) },
                card(R.drawable.ic_people, "С другом", "Два телефона: рядом по Wi-Fi или через интернет") { go(Page.FRIEND) },
                card(R.drawable.ic_phone, "Вдвоём на одном телефоне", "Ходите по очереди") { begin(ChessSession(stage, ChessSession.Mode.SAME, 1)) },
                gap = 12,
            ).also { p -> if (prefs.savedGame.isNotEmpty()) p.addView(card(R.drawable.ic_reload, "Продолжить прошлую партию", "") { ChessSession.restore(stage)?.let(::begin) ?: run { prefs.savedGame = ""; go(Page.START) } }) }
            Page.BOT -> page(
                row(back(), title("Против телефона"), gap = 14),
                text("Уровень", 15, Skin.MUTED), chips(Bot.LEVELS.map { it.title }, prefs.botLevel) { prefs.botLevel = it },
                text("Твои фигуры", 15, Skin.MUTED), sides(),
                row(button("Играть", R.drawable.ic_play, primary = true) { begin(ChessSession(stage, ChessSession.Mode.BOT, pickSide(), prefs.botLevel)) }),
            )
            Page.FRIEND -> {
                val list = col(gap = 10)
                nearby = list
                page(
                    row(back(), title("С другом"), gap = 14),
                    row(sides(), space(), button("Создать партию", R.drawable.ic_plus, primary = true) { begin(lobby.host(pickSide() > 0)) }),
                    row(button("Войти по коду", R.drawable.ic_link) { go(Page.JOIN) }, button("Навести на код друга", R.drawable.ic_scan) { close(); desk.single { ScanWindow(desk) } }),
                    text("Партии рядом, в той же сети Wi-Fi", 15, Skin.MUTED), list, gap = 13,
                ).also { fillNearby() }
            }
            Page.JOIN -> {
                val field = Field(ui, this@ChessWindow, "Код из 8 знаков", "", 12) { enter(it) }
                page(
                    row(round(R.drawable.ic_back) { go(Page.FRIEND) }, title("Код партии"), gap = 14),
                    text("Его видит тот, кто создал партию. Большие и маленькие буквы не различаются.", 15, Skin.MUTED),
                    field, row(button("Войти", R.drawable.ic_enter, primary = true) { enter(field.value) }),
                ).also { it.post { field.edit() } }
            }
            Page.GAME -> gamePage()
        }
        body.addView(view, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        shownVersion = -1
        shownStatus = ""
        refresh()
    }

    fun join(code: String) = enter(code)
    private fun enter(code: String) { val s = lobby.join(code); if (s == null) stage.toast("В коде 8 букв и цифр. Проверь ещё раз") else begin(s) }

    private fun Ui.card(icon: Int, a: String, b: String, block: () -> Unit) = row(icon(icon, 30, Skin.AMBER), words(a, b).weight(), gap = 16) { background = states(Skin.CARD, Skin.CARD_HOT, 18); pad(18, 13) }.tap(block)

    private fun fillNearby() {
        val list = nearby ?: return
        with(ui) {
            list.removeAllViews()
            for (f in lobby.found.take(3)) list.addView(card(R.drawable.ic_wifi, f.name.substringBeforeLast('~'), "Нажми, чтобы сесть за доску") { begin(lobby.join(f)) })
            if (lobby.found.isEmpty()) list.addView(text("Пока никого. Пусть друг нажмёт «Создать партию».", 15, Skin.MUTED))
        }
    }

    private fun Ui.gamePage(): View {
        status = text("", 25, bold = true, lines = 2)
        notes = text("", 16, Skin.MUTED, lines = 5)
        lost = text("", 22, Skin.TEXT, lines = 2)
        actions = col(gap = 10)
        code = FrameLayout(context)
        val scene = { f: (ChessScene) -> Unit -> stage.gl { stage.scene(ChessScene::class.java)?.let(f) } }
        return page(
            row(col(status, notes, lost, gap = 10).weight(), code, gap = 16), View(context).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 1f) }, actions,
            row(
                button("", R.drawable.ic_minus) { scene { it.size = (it.size * 0.88f).coerceAtLeast(0.2f) } },
                button("", R.drawable.ic_plus) { scene { it.size = (it.size * 1.12f).coerceAtMost(1.6f) } },
                button("Ко мне", R.drawable.ic_center) { scene { it.placeAgain(stage.head) } },
                space(),
                button("Закончить", R.drawable.ic_trash, color = Skin.RED) { finish() }, gap = 10,
            ), gap = 10,
        )
    }

    private fun finish() {
        current = null
        lobby.stopAnnounce()
        desk.stopScene(ChessScene::class.java)
        go(Page.START)
    }

    private fun refresh() {
        val s = current ?: return
        if (page != Page.GAME) return
        val st = ChessText.status(s)
        val peer = s.peer
        val key = "$st/${peer?.theirOffer}/${peer?.offered}/${peer?.peerName}/$together"
        if (s.version == shownVersion && key == shownStatus) return
        shownVersion = s.version
        shownStatus = key
        status.text = st
        s.read { g ->
            notes.text = if (g.notation.isEmpty()) (if (peer != null && peer.peerName == null && s.code.isNotEmpty()) "Код для друга:  ${s.code.chunked(4).joinToString(" ")}\nИли пусть наведёт свой Сканер на картинку справа. В одной сети Wi-Fi он увидит партию и без кода" else "Бери фигуру щипком или касанием. Доску двигают за рамку")
            else g.notation.chunked(2).mapIndexed { i, m -> "${i + 1}. ${m.joinToString(" ")}" }.takeLast(4).joinToString("   ")
            val v = ChessText.material(g)
            val mineTaken = g.captured.filter { it * s.side < 0 }.sortedBy { -abs(it) }.joinToString("") { ChessText.SIGN[abs(it)].toString() }
            lost.text = if (g.captured.isEmpty()) "" else mineTaken + (if (v * s.side > 0) "  +${abs(v)}" else "")
        }
        // Пока друга нет, на табло висит код: он наводит на него свой телефон.
        val waiting = peer != null && peer.peerName == null && s.code.isNotEmpty() && s.side != 0
        if (waiting != (code.childCount > 0)) { code.removeAllViews(); if (waiting) code.addView(ui.qr(dev.prizma.scan.Codes.chess(s.code), 220)) }
        with(ui) {
            actions.removeAllViews()
            val over = s.read { it.over }
            val o = peer?.theirOffer ?: Offer.NONE
            if (o != Offer.NONE) {
                val what = when (o) { Offer.DRAW -> "ничью"; Offer.UNDO -> "вернуть ход"; else -> "сыграть ещё раз" }
                actions.addView(row(text("${peer?.peerName} предлагает $what", 16, Skin.AMBER, bold = true).weight(), button("Да", primary = true) { s.offer(o) }, button("Нет") { s.decline() }))
            }
            val r = row(gap = 10)
            if (over) r.addView(button(if (peer?.offered == Offer.REMATCH) "Жду ответа" else "Ещё раз", R.drawable.ic_reload, primary = true) { s.again() })
            else if (peer == null || peer.peerName != null) {
                r.addView(button(if (peer?.offered == Offer.UNDO) "Жду ответа" else "Вернуть ход", R.drawable.ic_undo) { s.undo() })
                if (peer != null) r.addView(button(if (peer.offered == Offer.DRAW) "Жду ответа" else "Ничья") { s.offer(Offer.DRAW) })
                r.addView(button("Сдаться", R.drawable.ic_flag) { s.resign() })
            }
            if (peer != null) {
                r.addView(button(if (together) "Метка: да" else "Мы рядом") {
                    together = !together
                    stage.gl { stage.scene(ChessScene::class.java)?.let { it.together = together; it.byMarker = together } }
                    if (together) stage.toast("Положите между собой печатную метку и посмотрите на неё оба:\nдоска встанет на неё у каждого. Без метки просто двигайте доску за рамку", 8f)
                    refresh()
                })
            }
            actions.addView(r)
        }
    }

    /** Ход соперника должен появиться на табло сразу, а не через секунду. */
    private fun watch() { if (this in desk.windows) { refresh(); stage.main.postDelayed(::watch, 200) } }

    override fun closed() { lobby.stopSearch(); lobby.onChange = {} }
}
