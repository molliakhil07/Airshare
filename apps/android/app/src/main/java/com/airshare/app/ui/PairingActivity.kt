package com.airshare.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.airshare.app.R
import com.airshare.app.databinding.ActivityPairingBinding
import com.airshare.app.models.PairingData
import com.airshare.app.network.ApiClient
import com.google.zxing.integration.android.IntentIntegrator
import com.google.zxing.integration.android.IntentResult
import java.util.concurrent.Executors

class PairingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPairingBinding
    private val handler = Handler(Looper.getMainLooper())
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPairingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnScanQr.setOnClickListener {
            checkCameraPermissionAndScan()
        }

        binding.btnEnterPin.setOnClickListener {
            val pin = binding.etPin.text.toString().trim()
            if (pin.isNotEmpty()) {
                verifyPin(pin)
            } else {
                Toast.makeText(this, "Please enter a PIN", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnDisconnect.setOnClickListener {
            disconnect()
        }

        updateUI()
    }

    private fun checkCameraPermissionAndScan() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startQRScan()
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 1003)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1003 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startQRScan()
        } else {
            Toast.makeText(this, "Camera permission required for QR scanning", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startQRScan() {
        val integrator = IntentIntegrator(this)
        integrator.setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
        integrator.setPrompt("Scan AirShare pairing QR code")
        integrator.setCameraId(0)
        integrator.setBeepEnabled(true)
        integrator.setBarcodeImageEnabled(true)
        integrator.initiateScan()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data)
        if (result != null) {
            val contents = result.contents
            if (contents != null) {
                parseQRCode(contents)
            } else {
                Toast.makeText(this, "Scan cancelled", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun parseQRCode(qrData: String) {
        try {
            // The QR code contains JSON: {url: "http://ip:3456", type: "airbridge-pair"}
            val gson = com.google.gson.Gson()
            val type = com.google.gson.reflect.TypeToken.getParameterized(Map::class.java, String::class.java, Any::class.java)!!.type
            val map = gson.fromJson(qrData, type) as? Map<String, Any>
            val url = map?.get("url") as? String
            if (url != null) {
                ApiClient.setServerUrl(url)
                binding.etServerUrl.setText(url)
                Toast.makeText(this, "Server URL set: $url", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            // Maybe it's just a URL
            if (qrData.startsWith("http")) {
                ApiClient.setServerUrl(qrData)
                binding.etServerUrl.setText(qrData)
                Toast.makeText(this, "Server URL set: $qrData", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Invalid QR code", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun verifyPin(pin: String) {
        val deviceName = android.os.Build.MODEL
        binding.btnEnterPin.isEnabled = false
        binding.btnEnterPin.text = "Verifying…"

        executor.execute {
            val response = ApiClient.verifyPin(pin, deviceName)
            handler.post {
                binding.btnEnterPin.isEnabled = true
                binding.btnEnterPin.text = "Verify PIN"
                if (response.success) {
                    val data = response.data ?: emptyMap()
                    val token = data["token"] as? String
                    val sessionId = data["sessionId"] as? String
                    if (token != null) {
                        ApiClient.setToken(token)
                        Toast.makeText(this, "Paired successfully!", Toast.LENGTH_SHORT).show()
                        updateUI()
                        finish()
                    } else {
                        Toast.makeText(this, "Pairing failed - no token", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(this, response.error ?: "Pairing failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun disconnect() {
        executor.execute {
            ApiClient.disconnect()
            handler.post {
                ApiClient.clearToken()
                updateUI()
                Toast.makeText(this, "Disconnected", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun updateUI() {
        val isPaired = ApiClient.isAuthenticated()

        binding.btnScanQr.visibility = if (isPaired) View.GONE else View.VISIBLE
        binding.btnEnterPin.visibility = if (isPaired) View.GONE else View.VISIBLE
        binding.etPin.visibility = if (isPaired) View.GONE else View.VISIBLE
        binding.etServerUrl.visibility = if (isPaired) View.GONE else View.VISIBLE

        binding.statusText.text = if (isPaired) "Paired with PC" else "Not paired"
        binding.statusText.setTextColor(
            if (isPaired) android.graphics.Color.GREEN else android.graphics.Color.RED
        )
    }

    companion object {
        fun newInstance(): PairingActivity = PairingActivity()
    }
}
