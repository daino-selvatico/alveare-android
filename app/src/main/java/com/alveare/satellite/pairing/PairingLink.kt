package com.alveare.satellite.pairing

import java.net.URI

/**
 * Contenuto del QR di abbinamento mostrato dalla web UI (Impostazioni → Abbina un dispositivo):
 * `https://host:8443/#/settings?code=ABCD2345&fp=AA:BB:...`.
 * Codice e impronta stanno dopo `#`, quindi non viaggiano mai verso il server con la richiesta della pagina.
 */
data class PairingLink(val origin: String, val code: String, val fingerprint: String?) {
    companion object {
        private val FP = Regex("^([0-9A-F]{2}:){31}[0-9A-F]{2}$")

        /** Restituisce null se il testo non è un link di abbinamento valido. */
        fun parse(text: String): PairingLink? {
            val uri = try { URI(text.trim()) } catch (e: Exception) { return null }
            if (uri.scheme?.lowercase() != "https" || uri.host.isNullOrBlank()) return null
            val fragment = uri.rawFragment ?: return null
            val query = fragment.substringAfter('?', "")
            if (query.isEmpty()) return null
            val params = query.split('&').mapNotNull {
                val k = it.substringBefore('=')
                val v = it.substringAfter('=', "")
                if (k.isEmpty()) null else k to java.net.URLDecoder.decode(v, "UTF-8")
            }.toMap()
            val code = params["code"]?.trim()?.uppercase()?.replace("-", "")
            if (code.isNullOrEmpty()) return null
            val fp = params["fp"]?.let { normalizeFingerprint(it) }
            if (params["fp"] != null && fp == null) return null
            return PairingLink(originOf(uri), code, fp)
        }

        fun originOf(uri: URI): String {
            val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
            val host = if (uri.host.contains(':') && !uri.host.startsWith("[")) "[${uri.host}]" else uri.host
            return "https://$host$port"
        }

        /** Formato del server (`auth.cert_fingerprint`): SHA-256 del DER, esadecimale maiuscolo separato da `:`. */
        fun normalizeFingerprint(raw: String): String? {
            val hex = raw.uppercase().filter { it in "0123456789ABCDEF" }
            if (hex.length != 64) return null
            val fp = hex.chunked(2).joinToString(":")
            return if (FP.matches(fp)) fp else null
        }
    }
}
