package com.alveare.satellite.pairing

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.alveare.satellite.databinding.ActivityPairBinding
import com.alveare.satellite.web.WebActivity
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Primo avvio (o certificato cambiato): abbina il telefono al PC con il QR mostrato dalla web UI. */
class PairActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPairBinding

    private val scan = registerForActivityResult(ScanContract()) { result ->
        result.contents?.let { binding.linkInput.setText(it); pair(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPairBinding.inflate(layoutInflater)
        setContentView(binding.root)
        intent.getStringExtra(EXTRA_REASON)?.let { showError(it) }
        binding.scanButton.setOnClickListener {
            scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false)
                .setOrientationLocked(false).setPrompt("Inquadra il QR in Impostazioni → Abbina un dispositivo"))
        }
        binding.pairButton.setOnClickListener { pair(binding.linkInput.text?.toString().orEmpty()) }
    }

    private fun pair(text: String) {
        val link = PairingLink.parse(text)
        if (link == null) {
            showError("Questo non è un link di abbinamento di alveare. Sul PC apri Impostazioni → Abbina un dispositivo.")
            return
        }
        busy(true)
        lifecycleScope.launch {
            val name = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            val result = withContext(Dispatchers.IO) { PairingClient.claim(link, name) }
            busy(false)
            when (result) {
                is PairingClient.Result.Ok -> {
                    PairingStore(this@PairActivity).save(result.paired)
                    startActivity(Intent(this@PairActivity, WebActivity::class.java))
                    finish()
                }
                is PairingClient.Result.Error -> showError(result.message)
            }
        }
    }

    private fun busy(on: Boolean) {
        binding.progress.visibility = if (on) View.VISIBLE else View.GONE
        binding.scanButton.isEnabled = !on
        binding.pairButton.isEnabled = !on
        if (on) binding.errorText.visibility = View.GONE
    }

    private fun showError(msg: String) {
        binding.errorText.text = msg
        binding.errorText.visibility = View.VISIBLE
    }

    companion object {
        const val EXTRA_REASON = "reason"
    }
}
