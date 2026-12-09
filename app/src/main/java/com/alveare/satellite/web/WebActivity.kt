package com.alveare.satellite.web

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.View
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.alveare.satellite.BuildConfig
import com.alveare.satellite.databinding.ActivityWebBinding
import com.alveare.satellite.pairing.CertPin
import com.alveare.satellite.pairing.PairActivity
import com.alveare.satellite.pairing.PairingStore

/**
 * L'app è la web UI di alveare servita dal PC abbinato. Il nativo resta solo dove serve: certificato
 * (pinning), microfono, file, assistente vocale in background (vedi [NativeBridge]).
 */
class WebActivity : AppCompatActivity() {
    private lateinit var binding: ActivityWebBinding
    private lateinit var paired: PairingStore.Paired
    private var pendingPermission: PermissionRequest? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val req = pendingPermission ?: return@registerForActivityResult
        pendingPermission = null
        if (ok) req.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) else req.deny()
    }

    private val pickFiles = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        fileCallback?.onReceiveValue(uris.toTypedArray())
        fileCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = PairingStore(this).get()
        if (p == null) {
            startActivity(Intent(this, PairActivity::class.java)); finish(); return
        }
        paired = p
        binding = ActivityWebBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        val web = binding.web
        web.setBackgroundColor(Color.TRANSPARENT)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            userAgentString = "$userAgentString AlveareApp/${BuildConfig.VERSION_NAME}"
        }
        val bridge = NativeBridge(this, paired)
        web.addJavascriptInterface(bridge, NativeBridge.NAME)
        web.webViewClient = Client(bridge)
        web.webChromeClient = Chrome()
        binding.retry.setOnClickListener { showError(null); web.reload() }
        binding.repair.setOnClickListener { forget(null) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        })
        if (savedInstanceState != null) web.restoreState(savedInstanceState) else web.loadUrl("${paired.origin}/")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::binding.isInitialized) binding.web.saveState(outState)
    }

    fun forget(reason: String?) {
        PairingStore(this).clear()
        binding.web.clearCache(false)
        startActivity(Intent(this, PairActivity::class.java).apply { reason?.let { putExtra(PairActivity.EXTRA_REASON, it) } })
        finish()
    }

    private fun showError(msg: String?) {
        binding.errorPanel.visibility = if (msg == null) View.GONE else View.VISIBLE
        binding.errorText.text = msg.orEmpty()
    }

    private fun isPaired(url: String?): Boolean {
        val u = url?.let { Uri.parse(it) } ?: return false
        val port = if (u.port == -1) "" else ":${u.port}"
        return "${u.scheme}://${u.host?.let { if (it.contains(':')) "[$it]" else it }}$port" == paired.origin
    }

    private inner class Client(private val bridge: NativeBridge) : WebViewClient() {
        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            bridge.currentPageTrusted = isPaired(url)
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            val cert = CertPin.fromWebView(error.certificate)
            if (isPaired(error.url) && cert != null && CertPin.matches(cert, paired.fingerprint)) {
                handler.proceed()
            } else {
                handler.cancel()
                if (isPaired(error.url)) runOnUiThread {
                    forget("Il certificato del PC è cambiato. Per sicurezza abbina di nuovo il telefono con un QR nuovo.")
                }
            }
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (isPaired(request.url.toString())) return false
            try { startActivity(Intent(Intent.ACTION_VIEW, request.url)) } catch (e: Exception) { /* nessuna app */ }
            return true
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) showError("Il PC non risponde (${error.description}). Telefono e PC sono sulla stessa rete o sulla VPN?")
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (isPaired(url)) showError(null)
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            val onlyAudio = request.resources.all { it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }
            if (!onlyAudio || !isPaired(request.origin.toString())) { request.deny(); return }
            runOnUiThread {
                if (ContextCompat.checkSelfPermission(this@WebActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                } else {
                    pendingPermission?.deny()
                    pendingPermission = request
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = callback
            val type = params.acceptTypes.firstOrNull { it.isNotBlank() }?.substringBefore(',') ?: "*/*"
            try { pickFiles.launch(type) } catch (e: Exception) {
                fileCallback = null; callback.onReceiveValue(null)
                Toast.makeText(this@WebActivity, "Nessuna app per scegliere i file", Toast.LENGTH_SHORT).show()
            }
            return true
        }
    }
}
