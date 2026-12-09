package com.alveare.satellite.web

import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.widget.Toast
import com.alveare.satellite.BuildConfig
import com.alveare.satellite.MainActivity
import com.alveare.satellite.pairing.PairingStore
import java.io.File

/**
 * `window.AlveareNative` nella web UI. Ogni metodo risponde solo se la pagina corrente è quella del PC abbinato:
 * un link esterno non arriva mai qui (si apre nel browser), ma il controllo resta come seconda difesa.
 */
class NativeBridge(private val activity: WebActivity, private val paired: PairingStore.Paired) {
    @Volatile var currentPageTrusted = false

    @JavascriptInterface fun version(): String = BuildConfig.VERSION_NAME

    /** Token del dispositivo, ottenuto con l'abbinamento. La web UI lo usa al posto di quello del browser. */
    @JavascriptInterface fun token(): String? = if (currentPageTrusted) paired.token else null

    /** Apre l'assistente vocale nativo (parola di attivazione e ascolto in background). */
    @JavascriptInterface fun openVoice() {
        if (!currentPageTrusted) return
        activity.runOnUiThread { activity.startActivity(Intent(activity, MainActivity::class.java)) }
    }

    /** Dimentica il PC e torna all'abbinamento. */
    @JavascriptInterface fun forget() {
        if (!currentPageTrusted) return
        activity.runOnUiThread { activity.forget(null) }
    }

    /** I download `blob:` non funzionano nella WebView: la pagina passa il contenuto e lo salviamo in Download. */
    @JavascriptInterface fun saveFile(name: String, mime: String, base64: String): Boolean {
        if (!currentPageTrusted) return false
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "alveare" }
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safe)
                    put(MediaStore.Downloads.MIME_TYPE, mime.ifBlank { "application/octet-stream" })
                }
                val uri = activity.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
                activity.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
            } else {
                val dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return false
                File(dir, safe).writeBytes(bytes)
            }
            activity.runOnUiThread { Toast.makeText(activity, "Salvato in Download: $safe", Toast.LENGTH_SHORT).show() }
            true
        } catch (e: Exception) {
            false
        }
    }

    companion object { const val NAME = "AlveareNative" }
}
