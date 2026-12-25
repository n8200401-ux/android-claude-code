package dev.prizma.mr.scene

import android.util.Log
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Альбом: каждый рисунок лежит в памяти телефона отдельным файлом. Вызывается из одного потока, пишет в другом. */
class Album(private val dir: File) {
    private val pages = dir.listFiles().orEmpty().filter { it.name.endsWith(END) }.sortedBy { it.name }.toMutableList()

    /** Открытый лист. null: новый, ещё пустой. */
    private var page: File? = pages.lastOrNull()

    val count get() = pages.size + if (page == null) 1 else 0
    val number get() = if (page == null) count else pages.indexOf(page) + 1

    fun read(): String {
        val f = page ?: return ""
        // Через ту же очередь: сначала закончится запись этого листа.
        return try { io.submit(Callable { f.readText() }).get() } catch (e: Exception) { Log.w("Prizma", "рисунок", e); "" }
    }

    /** Пустой лист не хранится. */
    fun write(text: String) {
        if (text.isEmpty()) {
            val f = page ?: return
            pages -= f; page = null
            io.execute { f.delete() }
            return
        }
        val f = page ?: File(dir, "%014d".format(java.util.Locale.ROOT, maxOf(System.currentTimeMillis(), (pages.lastOrNull()?.name?.removeSuffix(END)?.toLongOrNull() ?: 0) + 1)) + END).also { pages += it; page = it }
        io.execute { try { dir.mkdirs(); f.writeText(text) } catch (e: java.io.IOException) { Log.w("Prizma", "рисунок", e) } }
    }

    fun turn(d: Int) {
        if (pages.isEmpty()) return
        val i = pages.indexOf(page)
        page = if (i < 0) (if (d < 0) pages.last() else pages.first()) else pages[Math.floorMod(i + d, pages.size)]
    }

    fun fresh() { page = null }

    private companion object {
        const val END = ".sketch"
        val io = Executors.newSingleThreadExecutor()
    }
}
