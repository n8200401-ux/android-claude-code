package dev.prizma.book

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BookTest {
    private fun zip(vararg f: Pair<String, String>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> for ((n, t) in f) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } } }.toByteArray()

    private val fb2 = """<?xml version="1.0" encoding="windows-1251"?><FictionBook><description><title-info><author><first-name>Иван</first-name><last-name>Петров</last-name></author><book-title>Лес &amp; море</book-title></title-info></description>
        <body><title><p>Лес</p><p>и море</p></title><section><title><p>Глава первая</p></title><p>Было <emphasis>тихо</emphasis>.</p><empty-line/><p>Потом нет&hellip;</p></section>
        <section><title><p>Глава вторая</p></title><p>Конец.</p></section></body><body name="notes"><section><p>Сноска</p></section></body><binary id="a">AAAA</binary></FictionBook>"""

    @Test
    fun `fb2 делится на главы, сноски и картинки отброшены`() {
        for (b in listOf(Book.read("book.fb2", fb2.toByteArray(Charset.forName("windows-1251"))), Book.read("book.fb2.zip", zip("x.fb2" to fb2.replace("windows-1251", "utf-8"))))) {
            assertEquals("Лес & море", b.title)
            assertEquals("Иван Петров", b.author)
            assertEquals(listOf("Лес", "Глава вторая"), b.chapters.map { it.title })
            assertEquals(listOf("Лес", "и море", "Глава первая", "Было тихо.", "Потом нет…"), b.chapters[0].paragraphs.map { it.text })
            assertTrue(b.chapters[0].paragraphs[2].head && !b.chapters[0].paragraphs[3].head)
        }
    }

    @Test
    fun `epub читается по порядку из описания, а не из архива`() {
        val b = Book.read("k.epub", zip(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="x"/></rootfiles></container>""",
            "OEBPS/content.opf" to """<package><metadata><dc:title>Книга</dc:title><dc:creator id="a">Автор</dc:creator></metadata><manifest><item id="b" href="text/two%20x.xhtml"/><item href="text/one.xhtml" id="a"/></manifest><spine><itemref idref="a"/><itemref idref="b"/></spine></package>""",
            "OEBPS/text/two x.xhtml" to "<html><head><title>нет</title><style>p{}</style></head><body><h1>Вторая</h1><p>Два&nbsp;слова</p></body></html>",
            "OEBPS/text/one.xhtml" to "<html><head><title>нет</title></head><body><h1>Первая</h1><p>Один<br/>два</p><script>if (a<b) x()</script></body></html>",
        ))
        assertEquals("Книга", b.title); assertEquals("Автор", b.author)
        assertEquals(listOf("Первая", "Вторая"), b.chapters.map { it.title })
        assertEquals(listOf("Первая", "Один", "два"), b.chapters[0].paragraphs.map { it.text })
        assertEquals("Два слова", b.chapters[1].paragraphs[1].text)
    }

    @Test
    fun `старые кодировки угадываются`() {
        val s = "Глава 1\nСтояла поздняя осень. Дождь стучал по крыше, и спать не хотелось.\n\nСовсем."
        for (c in listOf("UTF-8", "windows-1251", "KOI8-R", "UTF-16")) assertEquals(listOf("Глава 1", "Стояла поздняя осень. Дождь стучал по крыше, и спать не хотелось.", "Совсем."), Book.read("a.txt", s.toByteArray(Charset.forName(c))).chapters.flatMap { it.paragraphs }.map { it.text }, c)
    }

    @Test
    fun `текст с обрезанными строками склеивается в абзацы`() {
        val line = "слово слово слово слово слово слово слово слово слово слово"
        val s = (0 until 30).joinToString("\n") { "    Начало $line\n$line\n$line перенос-\nный конец" }
        val p = Book.read("a.txt", s.toByteArray()).chapters.flatMap { it.paragraphs }
        assertEquals(30, p.size)
        assertTrue(p[0].text.startsWith("Начало слово") && p[0].text.endsWith("переносный конец"))
    }

    @Test
    fun `длинная книга режется на куски, прогресс растёт до единицы`() {
        val b = Book.read("a.txt", (0 until 4000).joinToString("\n") { "Абзац номер $it. " + "Много слов подряд. ".repeat(12) }.toByteArray())
        assertTrue(b.chapters.size > 20 && b.chapters.all { it.length < 30_000 })
        assertEquals(0f, b.progress(0, 0))
        assertEquals(1f, b.progress(b.chapters.size, 0), 1e-4f)
        assertEquals(4000, b.chapters.sumOf { it.paragraphs.size })
    }

    @Test
    fun `мусор не роняет приложение`() {
        assertFailsWith<Exception> { Book.read("a.txt", ByteArray(0)) }
        assertFailsWith<Exception> { Book.read("a.epub", zip("картинка.png" to "x")) }
        Book.markup("<p>не закрыт <b>тег <", null)
        Book.markup("<p", null); Book.markup("<!-- a", null); Book.markup("&#xFFFFFFF; &#0; &zzz;", null)
    }
}
