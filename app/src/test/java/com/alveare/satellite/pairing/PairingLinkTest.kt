package com.alveare.satellite.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingLinkTest {
    private val fp = "A3:CC:76:F1:67:F9:E9:ED:BA:18:B8:24:DE:A3:39:52:65:48:64:DD:6A:4A:0E:AB:C9:3A:0E:87:AA:C4:86:5C"

    @Test fun parsesQrFromWebUi() {
        val l = PairingLink.parse("https://192.168.1.20:8443/#/settings?code=abcd-2345&fp=" + fp.replace(":", "%3A"))!!
        assertEquals("https://192.168.1.20:8443", l.origin)
        assertEquals("ABCD2345", l.code)
        assertEquals(fp, l.fingerprint)
    }

    @Test fun acceptsFingerprintWithoutColonsOrLowercase() {
        val l = PairingLink.parse("https://pc.local:8443/#/settings?code=X&fp=" + fp.replace(":", "").lowercase())!!
        assertEquals(fp, l.fingerprint)
        assertEquals("https://pc.local:8443", l.origin)
    }

    @Test fun missingFingerprintIsKeptAsNull() {
        assertNull(PairingLink.parse("https://pc:8443/#/settings?code=X")!!.fingerprint)
    }

    @Test fun rejectsBadLinks() {
        assertNull(PairingLink.parse("http://pc:8443/#/settings?code=X&fp="))  // niente https
        assertNull(PairingLink.parse("https://pc:8443/#/settings?fp="))         // niente codice
        assertNull(PairingLink.parse("https://pc:8443/?code=X"))                   // codice fuori dal frammento
        assertNull(PairingLink.parse("https://pc:8443/#/settings?code=X&fp=AB:CD")) // impronta troncata
        assertNull(PairingLink.parse("ciao"))
    }

    @Test fun defaultPortIsDropped() {
        assertEquals("https://pc", PairingLink.parse("https://pc:443/#/settings?code=X")!!.origin)
    }

    /** Stesso formato di runtime/py/auth.py: cert_fingerprint (SHA-256 del DER, AA:BB:..). */
    @Test fun fingerprintMatchesServerFormat() {
        assertEquals(fp, CertPin.fingerprint("alveare".toByteArray()))
    }
}

class CertPinTest {
    private fun selfSigned(): java.security.cert.X509Certificate {
        // Certificato qualsiasi preso dal trust store del JDK: serve solo un X509 vero da confrontare.
        val tmf = javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as java.security.KeyStore?)
        return (tmf.trustManagers.first() as javax.net.ssl.X509TrustManager).acceptedIssuers.first()
    }

    @Test fun pinnedCertificateIsAccepted() {
        val cert = selfSigned()
        CertPin.PinnedTrustManager(CertPin.fingerprint(cert.encoded)).checkServerTrusted(arrayOf(cert), "RSA")
    }

    @Test(expected = CertPin.CertificateMismatch::class)
    fun otherCertificateIsRejected() {
        val cert = selfSigned()
        CertPin.PinnedTrustManager(CertPin.fingerprint("altro".toByteArray())).checkServerTrusted(arrayOf(cert), "RSA")
    }

    @Test(expected = java.security.cert.CertificateException::class)
    fun emptyChainIsRejected() {
        CertPin.PinnedTrustManager(CertPin.fingerprint("x".toByteArray())).checkServerTrusted(arrayOf(), "RSA")
    }
}
