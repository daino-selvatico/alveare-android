package com.alveare.satellite.pairing

import com.google.gson.Gson
import com.google.gson.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.net.ssl.SSLHandshakeException

/** Scambia il codice del QR con un token, parlando solo col certificato indicato nel QR. */
object PairingClient {
    sealed class Result {
        data class Ok(val paired: PairingStore.Paired) : Result()
        data class Error(val message: String) : Result()
    }

    fun claim(link: PairingLink, deviceName: String): Result {
        val fp = link.fingerprint ?: return Result.Error("Il QR non contiene l'impronta del certificato. Aggiorna alveare sul PC e genera un nuovo codice.")
        val body = JsonObject().apply { addProperty("code", link.code); addProperty("device_name", deviceName) }
        val req = Request.Builder().url("${link.origin}/api/v1/pairing/claim")
            .post(Gson().toJson(body).toRequestBody("application/json".toMediaType())).build()
        return try {
            CertPin.client(fp).newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val json = try { Gson().fromJson(text, JsonObject::class.java) } catch (e: Exception) { null }
                if (!resp.isSuccessful) {
                    val detail = json?.get("detail")?.takeIf { it.isJsonPrimitive }?.asString
                    return Result.Error(detail ?: "Il PC ha risposto ${resp.code}.")
                }
                val token = json?.get("token")?.asString ?: return Result.Error("Risposta del PC non valida.")
                Result.Ok(PairingStore.Paired(link.origin, fp, token, json.get("id")?.asString ?: "", json.get("role")?.asString ?: "user"))
            }
        } catch (e: SSLHandshakeException) {
            if (generateSequence<Throwable>(e) { it.cause }.any { it is CertPin.CertificateMismatch })
                Result.Error("Il certificato del PC non coincide con quello del QR. Genera un nuovo QR dal PC.")
            else Result.Error("Connessione sicura non riuscita: ${e.message}")
        } catch (e: Exception) {
            Result.Error("PC non raggiungibile a ${link.origin}. Telefono e PC sono sulla stessa rete (o sulla VPN)?")
        }
    }
}
