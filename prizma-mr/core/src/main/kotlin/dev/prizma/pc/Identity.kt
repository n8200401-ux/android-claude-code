package dev.prizma.pc

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * Личный сертификат телефона. Браузер отдаёт экран компьютера только странице по HTTPS, а подписать сертификат
 * для домашнего адреса некому, поэтому телефон подписывает его сам. Браузер один раз предупредит об этом.
 */
object Identity {
    private const val NAME = "prizma"
    private val PASS = "prizma".toCharArray()
    private const val DAYS = 390L

    /** Ключ лежит в закрытой папке приложения, чтобы браузеру не пришлось предупреждать при каждом запуске. */
    fun context(file: File?): SSLContext {
        val store = file?.let(::load) ?: create().also { s -> file?.outputStream()?.use { s.store(it, PASS) } }
        val k = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        k.init(store, PASS)
        return SSLContext.getInstance("TLS").apply { init(k.keyManagers, null, null) }
    }

    private fun load(f: File): KeyStore? = try {
        KeyStore.getInstance("PKCS12").apply { f.inputStream().use { load(it, PASS) } }
            .takeIf { (it.getCertificate(NAME) as X509Certificate).notAfter.time - System.currentTimeMillis() > 20 * 86_400_000L }
    } catch (_: Exception) {
        null
    }

    fun create(now: Long = System.currentTimeMillis()): KeyStore {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val who = seq(set(seq(oid(0x55, 0x04, 0x03), tlv(0x0C, "Prizma MR".toByteArray()))))
        // Подпись ECDSA с SHA-256.
        val how = seq(oid(0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x04, 0x03, 0x02))
        val body = seq(
            tlv(0xA0, number(BigInteger.valueOf(2))), number(BigInteger(63, SecureRandom()).setBit(62)), how, who,
            seq(date(now - 86_400_000L), date(now + DAYS * 86_400_000L)), who, pair.public.encoded,
            // Имя сервера: браузеры не смотрят на CN.
            tlv(0xA3, seq(seq(oid(0x55, 0x1D, 0x11), tlv(0x04, seq(tlv(0x82, "prizma.local".toByteArray())))))),
        )
        val sign = Signature.getInstance("SHA256withECDSA").apply { initSign(pair.private); update(body) }.sign()
        val der = seq(body, how, tlv(0x03, byteArrayOf(0) + sign))
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der))
        return KeyStore.getInstance("PKCS12").apply { load(null, null); setKeyEntry(NAME, pair.private, PASS, arrayOf(cert)) }
    }

    private fun tlv(tag: Int, vararg parts: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        val n = parts.sumOf { it.size }
        o.write(tag)
        when {
            n < 0x80 -> o.write(n)
            n < 0x100 -> { o.write(0x81); o.write(n) }
            else -> { o.write(0x82); o.write(n shr 8); o.write(n and 0xFF) }
        }
        parts.forEach(o::write)
        return o.toByteArray()
    }

    private fun seq(vararg parts: ByteArray) = tlv(0x30, *parts)
    private fun set(vararg parts: ByteArray) = tlv(0x31, *parts)
    private fun oid(vararg b: Int) = tlv(0x06, ByteArray(b.size) { b[it].toByte() })
    private fun number(n: BigInteger) = tlv(0x02, n.toByteArray())
    private fun date(ms: Long) = tlv(0x17, SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms)).toByteArray())
}
