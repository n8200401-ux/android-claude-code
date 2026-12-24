package dev.prizma.book

import java.io.ByteArrayInputStream
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

class Paragraph(val text: String, val head: Boolean)

/** Глава или кусок длинного текста без глав. */
class Chapter(val title: String, val paragraphs: List<Paragraph>) { val length = paragraphs.sumOf { it.text.length } }

/** Книга из файла txt, fb2, fb2.zip или epub. Картинки и оформление отбрасываются, остаётся текст. */
class Book(val title: String, val author: String, val chapters: List<Chapter>) {
    val length = chapters.sumOf { it.length }.coerceAtLeast(1)

    /** Какая часть книги прочитана к началу главы [c] плюс [chars] знаков. */
    fun progress(c: Int, chars: Int) = (chapters.take(c).sumOf { it.length } + chars).toFloat() / length

    companion object {
        /** Больше не разбирается: телефону не хватит памяти. */
        const val MAX = 40_000_000
        private const val PIECE = 24_000

        fun read(name: String, data: ByteArray): Book {
            require(data.isNotEmpty()) { "пустой файл" }
            val plain = name.substringAfterLast('/').replace(Regex("\\.(fb2\\.zip|fb2|epub|txt|html?|zip)$", RegexOption.IGNORE_CASE), "")
            val b = if (data.size > 4 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte()) {
                val files = unzip(data)
                val inner = files.keys.firstOrNull { it.endsWith(".fb2", true) } ?: files.keys.firstOrNull { it.endsWith(".txt", true) }
                if (files.containsKey("META-INF/container.xml") || files.keys.any { it.endsWith(".opf") }) epub(files, plain) else if (inner != null) read(inner, files[inner]!!) else error("в архиве нет книги")
            } else {
                val s = decode(data)
                if ("<FictionBook" in s.take(4000)) fb2(s, plain) else if (Regex("<html", RegexOption.IGNORE_CASE).containsMatchIn(s.take(2000))) Book(plain, "", cut(markup(s, "body"), plain)) else txt(s, plain)
            }
            require(b.chapters.isNotEmpty()) { "в файле нет текста" }
            return b
        }

        private fun unzip(data: ByteArray): Map<String, ByteArray> {
            val out = LinkedHashMap<String, ByteArray>()
            var total = 0
            ZipInputStream(ByteArrayInputStream(data)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    // Картинки и шрифты не нужны.
                    if (e.isDirectory || !Regex("\\.(xml|opf|x?html?|fb2|txt|ncx)$", RegexOption.IGNORE_CASE).containsMatchIn(e.name)) continue
                    val buf = java.io.ByteArrayOutputStream()
                    val part = ByteArray(16384)
                    while (true) { val n = z.read(part); if (n < 0) break; total += n; require(total < MAX) { "книга слишком большая" }; buf.write(part, 0, n) }
                    out[e.name] = buf.toByteArray()
                }
            }
            return out
        }

        /** Кодировка из заголовка, метки или на глаз: старые русские тексты часто в windows-1251. */
        fun decode(d: ByteArray): String {
            fun at(i: Int) = if (i < d.size) d[i].toInt() and 255 else 0
            if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) return String(d, 3, d.size - 3, Charsets.UTF_8)
            if (at(0) == 0xFF && at(1) == 0xFE) return String(d, 2, d.size - 2, Charsets.UTF_16LE)
            if (at(0) == 0xFE && at(1) == 0xFF) return String(d, 2, d.size - 2, Charsets.UTF_16BE)
            val head = String(d, 0, minOf(300, d.size), Charsets.ISO_8859_1)
            Regex("encoding=[\"']([\\w-]+)[\"']").find(head)?.let { m -> try { return String(d, Charset.forName(m.groupValues[1])) } catch (_: IllegalArgumentException) {} }
            return try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(d)).toString()
            } catch (_: CharacterCodingException) {
                // KOI8-R и windows-1251 отличаются тем, где лежат строчные буквы: их в тексте всегда больше.
                val upper = d.count { (it.toInt() and 255) in 0xE0..0xFF }
                val lower = d.count { (it.toInt() and 255) in 0xC0..0xDF }
                String(d, Charset.forName(if (upper >= lower) "windows-1251" else "KOI8-R"))
            }
        }

        private fun txt(s: String, name: String): Book {
            val lines = s.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            // Файл, где каждая строка обрезана по ширине: абзац начинается с отступа или после пустой строки.
            val long = lines.filter { it.length > 20 }
            val wrapped = long.size > 40 && long.count { it.length in 45..100 } > long.size * 0.8
            val out = ArrayList<Paragraph>()
            val now = StringBuilder()
            fun flush() { val t = clean(now.toString()); if (t.isNotEmpty()) out += Paragraph(t, heading(t)); now.setLength(0) }
            for (l in lines) {
                if (!wrapped) { now.append(l); flush(); continue }
                if (l.isBlank()) { flush(); continue }
                if (l.startsWith("  ") || l.startsWith("\t")) flush()
                if (now.endsWith("-") && l.firstOrNull()?.isLowerCase() == true) now.setLength(now.length - 1) else if (now.isNotEmpty()) now.append(' ')
                now.append(l.trim())
            }
            flush()
            return Book(name, "", cut(out, name))
        }

        private val HEAD = Regex("^(глава|часть|книга|том|chapter|part|пролог|эпилог|prologue|epilogue)(\\s+[\\p{L}\\p{N}]+)?[.:]?(\\s.{0,60})?$", RegexOption.IGNORE_CASE)
        private fun heading(t: String) = t.length < 80 && HEAD.matches(t)

        /** Делит по заголовкам, а сплошной текст режет на куски, чтобы страница считалась мгновенно. */
        private fun cut(all: List<Paragraph>, title: String): List<Chapter> {
            val out = ArrayList<Chapter>()
            var now = ArrayList<Paragraph>()
            var name = title
            var size = 0
            fun flush() { if (now.isNotEmpty()) out += Chapter(name, now); now = ArrayList(); size = 0 }
            for (p in all) {
                if (p.head && now.any { !it.head }) flush()
                if (p.head && now.isEmpty()) name = p.text.take(80)
                if (size > PIECE) flush()
                now += p
                size += p.text.length
            }
            flush()
            return out
        }

        private fun fb2(s: String, name: String): Book {
            // Книга целиком через регулярное выражение не ищется: на телефоне ему не хватает стека.
            val info = s.substringAfter("<title-info>", "").substringBefore("</title-info>").take(20_000)
            fun tag(t: String) = Regex("<$t[^>]*>(.*?)</$t>", RegexOption.DOT_MATCHES_ALL).find(info)?.groupValues?.get(1)?.let { clean(entities(it.replace(Regex("<[^>]+>"), " "))) } ?: ""
            // Сноски лежат в отдельном body с именем notes, в чтении они только мешают.
            val bodies = StringBuilder()
            var at = s.indexOf("<body")
            while (at >= 0) {
                val open = s.indexOf('>', at)
                if (open < 0) break
                val end = s.indexOf("</body>", open).let { if (it < 0) s.length else it }
                if ("notes" !in s.substring(at, open)) bodies.append(s, open + 1, end).append('\n')
                at = s.indexOf("<body", end)
            }
            val title = tag("book-title").ifEmpty { name }
            return Book(title, listOf(tag("first-name"), tag("last-name")).filter { it.isNotEmpty() }.joinToString(" "), cut(markup(bodies.toString(), null), title))
        }

        private fun epub(files: Map<String, ByteArray>, name: String): Book {
            fun attr(t: String, a: String) = Regex("\\b$a\\s*=\\s*[\"']([^\"']*)[\"']").find(t)?.groupValues?.get(1)?.let(::entities)
            val path = files["META-INF/container.xml"]?.let { Regex("<rootfile\\s[^>]*>").find(decode(it))?.value }?.let { attr(it, "full-path") }?.takeIf { it in files } ?: files.keys.first { it.endsWith(".opf") }
            val opf = decode(files[path]!!)
            val base = path.substringBeforeLast('/', "")
            fun meta(t: String) = Regex("<dc:$t[^>]*>(.*?)</dc:$t>", RegexOption.DOT_MATCHES_ALL).find(opf)?.groupValues?.get(1)?.let { clean(entities(it)) } ?: ""
            val items = Regex("<item\\s[^>]*>").findAll(opf).associate { (attr(it.value, "id") ?: "") to (attr(it.value, "href") ?: "") }
            val order = Regex("<itemref\\s[^>]*>").findAll(opf).mapNotNull { attr(it.value, "idref") }.mapNotNull { items[it] }.toList()
            val title = meta("title").ifEmpty { name }
            val out = ArrayList<Chapter>()
            for (href in order) {
                val full = resolve(base, try { URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), "UTF-8") } catch (_: IllegalArgumentException) { href })
                out += cut(markup(decode(files[full] ?: continue), "body"), title)
            }
            return Book(title, meta("creator"), out)
        }

        private fun resolve(base: String, href: String): String {
            val out = ArrayList<String>()
            for (p in (if (base.isEmpty()) href else "$base/$href").split('/')) if (p == "..") out.removeLastOrNull() else if (p != "." && p.isNotEmpty()) out += p
            return out.joinToString("/")
        }

        private val BLOCK = setOf("p", "div", "br", "h1", "h2", "h3", "h4", "h5", "h6", "title", "subtitle", "v", "li", "tr", "section", "text-author", "empty-line", "blockquote", "cite", "stanza")
        private val SKIP = setOf("script", "style", "head", "binary", "svg")

        /** Терпеливый разбор разметки: незакрытые теги и выдуманные сущности его не ломают. */
        internal fun markup(s: String, root: String?): List<Paragraph> {
            val out = ArrayList<Paragraph>()
            val now = StringBuilder()
            var head = 0
            var skip: String? = null
            fun flush() { val t = clean(entities(now.toString())); if (t.isNotEmpty()) out += Paragraph(t, head > 0 && t.length < 200); now.setLength(0) }
            var i = if (root == null) 0 else Regex("<$root[\\s>]", RegexOption.IGNORE_CASE).find(s)?.range?.first ?: 0
            while (i < s.length) {
                val a = s.indexOf('<', i)
                if (skip == null) now.append(s, i, if (a < 0) s.length else a)
                if (a < 0) break
                if (s.startsWith("<!--", a)) { i = s.indexOf("-->", a).let { if (it < 0) s.length else it + 3 }; continue }
                val b = s.indexOf('>', a)
                if (b < 0) break
                val close = s.getOrNull(a + 1) == '/'
                val from = a + if (close) 2 else 1
                var e = from
                while (e < b && (s[e].isLetterOrDigit() || s[e] == '-' || s[e] == ':')) e++
                val t = s.substring(from, e).lowercase()
                if (skip != null) { if (close && t == skip) skip = null }
                else if (t in SKIP && !close && s[b - 1] != '/') skip = t
                else if (t in BLOCK) {
                    // Заголовок fb2 состоит из нескольких <p>: все они заголовки.
                    val h = t == "title" || t == "subtitle" || t.length == 2 && t[0] == 'h' && t[1].isDigit()
                    if (h && close) { flush(); head = (head - 1).coerceAtLeast(0) } else { flush(); if (h && s[b - 1] != '/') head++ }
                }
                i = b + 1
            }
            flush()
            return out
        }

        private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "mdash" to "—", "ndash" to "–", "laquo" to "«", "raquo" to "»", "hellip" to "…", "shy" to "", "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’", "copy" to "©")
        internal fun entities(s: String) = if ('&' !in s) s else Regex("&(#x?[0-9a-fA-F]+|\\w+);").replace(s) { m ->
            val e = m.groupValues[1]
            if (e[0] == '#') (if (e[1] == 'x' || e[1] == 'X') e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull())?.takeIf { it in 1..0x10FFFF }?.let { String(Character.toChars(it)) } ?: "" else NAMED[e] ?: m.value
        }

        private fun clean(s: String) = s.replace("\u00AD", "").replace(Regex("[\\s\u00A0\uFEFF]+"), " ").trim()
    }
}
