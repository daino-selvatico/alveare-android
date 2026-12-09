package com.alveare.satellite.pairing

import android.net.http.SslCertificate
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Pinning del certificato autofirmato di alveare: ci si fida solo del certificato la cui impronta SHA-256
 * coincide con quella ricevuta nel QR. Sostituisce il vecchio "fidati di tutto".
 */
object CertPin {
    fun fingerprint(der: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(der).joinToString(":") { "%02X".format(it) }

    fun matches(cert: X509Certificate, pinned: String): Boolean = fingerprint(cert.encoded) == pinned

    /** Il certificato che la WebView passa a onReceivedSslError, come X509 (funziona anche prima di Android 10). */
    fun fromWebView(cert: SslCertificate): X509Certificate? {
        val bytes = SslCertificate.saveState(cert)?.getByteArray("x509-certificate") ?: return null
        return try {
            CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate
        } catch (e: Exception) {
            null
        }
    }

    class PinnedTrustManager(private val pinned: String) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
            throw CertificateException("non usato")

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val leaf = chain?.firstOrNull() ?: throw CertificateException("nessun certificato")
            if (!matches(leaf, pinned)) throw CertificateMismatch(fingerprint(leaf.encoded))
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    class CertificateMismatch(val seen: String) : CertificateException("il certificato del PC è cambiato")

    /** Client HTTP che parla solo col PC abbinato. Il nome host non conta: conta l'impronta del certificato. */
    fun client(pinned: String, readTimeoutS: Long = 15): OkHttpClient {
        val tm = PinnedTrustManager(pinned)
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }
        return OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(readTimeoutS, TimeUnit.SECONDS)
            .sslSocketFactory(ctx.socketFactory, tm)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

}
