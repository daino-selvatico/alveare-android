package com.alveare.satellite.pairing

import android.content.Context

/** PC abbinato: indirizzo, impronta del certificato e token. Escluso dai backup (vedi manifest). */
class PairingStore(context: Context) {
    private val prefs = context.getSharedPreferences("alveare_pairing", Context.MODE_PRIVATE)

    data class Paired(val origin: String, val fingerprint: String, val token: String, val tokenId: String, val role: String)

    fun get(): Paired? {
        val origin = prefs.getString("origin", null) ?: return null
        val fp = prefs.getString("fp", null) ?: return null
        val token = prefs.getString("token", null) ?: return null
        return Paired(origin, fp, token, prefs.getString("token_id", "") ?: "", prefs.getString("role", "user") ?: "user")
    }

    fun save(p: Paired) {
        prefs.edit().putString("origin", p.origin).putString("fp", p.fingerprint).putString("token", p.token)
            .putString("token_id", p.tokenId).putString("role", p.role).apply()
    }

    fun clear() = prefs.edit().clear().apply()

    /** Indirizzo del WebSocket Live per il servizio vocale nativo. */
    fun liveUrl(): String? = get()?.let { it.origin.replaceFirst("https://", "wss://") + "/ws/live" }
}
