package dev.prizma.pc

import java.io.File

/** Страница для компьютера без телефона: складывает пришедшее видео в папку. Аргументы: папка, порт, порт HTTPS, сколько раз упростить видео. */
fun main(a: Array<String>) {
    val dir = File(a[0]).also { it.mkdirs() }
    val out = File(dir, "video.bin").outputStream()
    var n = 0
    var soft = a.getOrNull(3)?.toInt() ?: 0
    lateinit var s: PcServer
    s = PcServer(File("app/src/main/assets/pc.html").readBytes(), Identity.context(File(dir, "id.p12")), File(dir, "in"), object : PcListener {
        override fun online(count: Int) = println("online $count")
        override fun command(name: String, value: String) { println("$name=$value"); if (name == "size") n = 0 }
        override fun frame(kind: Int, data: ByteArray) {
            if (n < 5 || n % 30 == 0) println("frame $n kind=$kind ${data.size}")
            n++
            // Четвёртый аргумент: сколько раз попросить способ попроще.
            if (n == 40 && soft > 0) { soft--; s.ask("soft") }
            if (kind == PcServer.JPEG) File(dir, "last.jpg").writeBytes(data)
            out.write(java.nio.ByteBuffer.allocate(5).put(kind.toByte()).putInt(data.size).array()); out.write(data); out.flush()
        }
        override fun stopped() = println("stopped")
        override fun file(name: String, file: File) = println("file $name ${file.length()}")
    }, a[1].toInt(), a[2].toInt())
    println("code ${s.code}")
    Thread.currentThread().join()
}
