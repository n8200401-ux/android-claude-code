package dev.prizma.scan

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR и штрихкоды: чтение с кадра камеры, понимание написанного и рисование своих. */
object Codes {
    /** Прочитанное и где оно на кадре, в пикселях. */
    class Found(val text: String, val product: Boolean, val corners: List<Pair<Float, Float>>)

    sealed interface Meaning {
        class Link(val url: String, val host: String) : Meaning
        class Wifi(val name: String, val password: String) : Meaning
        class Chess(val code: String) : Meaning
        class Product(val number: String) : Meaning
        class Text(val text: String) : Meaning
    }

    /** Один кадр за раз: каждый раз пробуется другой способ, чтобы не греть телефон всеми сразу. */
    class Reader {
        private val reader = MultiFormatReader().apply {
            setHints(mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8", DecodeHintType.POSSIBLE_FORMATS to listOf(
                BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC, BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E, BarcodeFormat.CODE_128, BarcodeFormat.CODE_39)))
        }
        private var turn = ByteArray(0)
        private var step = 0

        fun read(y: ByteArray, w: Int, h: Int): Found? {
            val k = step++
            // Штрихкод читается только вдоль строк, а телефон могут держать прямо: через раз кадр ложится набок.
            val side = k % 2 == 1
            val data = if (side) { if (turn.size != y.size) turn = ByteArray(y.size); for (r in 0 until h) for (c in 0 until w) turn[c * h + h - 1 - r] = y[r * w + c]; turn } else y
            val src = if (side) PlanarYUVLuminanceSource(data, h, w, 0, 0, h, w, false) else PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false)
            // Изредка пробуется белое на чёрном и ровный порог для бликующих экранов.
            val s = if (k % 6 >= 4) src.invert() else src
            val r = try { reader.decodeWithState(BinaryBitmap(if (k % 4 >= 2) GlobalHistogramBinarizer(s) else HybridBinarizer(s))) } catch (_: ReaderException) { return null } finally { reader.reset() }
            val p = r.resultPoints.orEmpty().filterNotNull().map { if (side) it.y to h - 1 - it.x else it.x to it.y }
            val flat = r.barcodeFormat in LINES
            return Found(r.text, r.barcodeFormat in GOODS, if (flat || p.size < 3) p else square(p))
        }

        /** У QR известны три угловых квадрата, четвёртый угол достраивается. */
        private fun square(p: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
            val (a, b, c) = p
            return listOf(a, b, c, a.first + c.first - b.first to a.second + c.second - b.second)
        }
    }

    private val GOODS = setOf(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E)
    private val LINES = GOODS + BarcodeFormat.CODE_128 + BarcodeFormat.CODE_39

    private const val CHESS = "prizma:chess:"
    fun chess(code: String) = CHESS + code

    fun meaning(text: String, product: Boolean): Meaning {
        val t = text.trim()
        if (product && t.all { it.isDigit() }) return Meaning.Product(t)
        if (t.startsWith(CHESS, true)) return Meaning.Chess(t.drop(CHESS.length))
        if (t.startsWith("WIFI:", true)) {
            val f = fields(t.drop(5))
            f["S"]?.let { return Meaning.Wifi(it, f["P"].orEmpty()) }
        }
        val url = if (t.startsWith("www.", true)) "https://$t" else t
        // Открыть предложат только обычный адрес: другие схемы могли бы запустить что угодно.
        val host = Regex("^https?://([^/?#\\s]+)[^\\s]*$", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)
        // В адресе вида банк.ру@чужой.ру настоящий хозяин после собаки.
        if (host != null) return Meaning.Link(url, host.substringAfterLast('@'))
        return Meaning.Text(t)
    }

    /** Поля вида S:имя;P:пароль; со знаком \ перед особыми буквами. */
    private fun fields(s: String): Map<String, String> {
        val out = HashMap<String, String>()
        val b = StringBuilder(); var key: String? = null; var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < s.length -> b.append(s[++i])
                c == ':' && key == null -> { key = b.toString().uppercase(); b.clear() }
                c == ';' -> { key?.let { out[it] = b.toString() }; key = null; b.clear() }
                else -> b.append(c)
            }
            i++
        }
        key?.let { out[it] = b.toString() }
        return out
    }

    /** QR без полей: true это чёрная клетка. */
    fun draw(text: String): Array<BooleanArray> {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.CHARACTER_SET to "UTF-8"))
        return Array(m.height) { y -> BooleanArray(m.width) { x -> m.get(x, y) } }
    }
}
