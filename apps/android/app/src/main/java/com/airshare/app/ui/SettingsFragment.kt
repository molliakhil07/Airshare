package com.airshare.app.ui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.preference.PreferenceManager
import com.airshare.app.R
import com.airshare.app.databinding.FragmentSettingsBinding
import com.airshare.app.network.ApiClient

class SettingsFragment : Fragment() {

    private lateinit var binding: FragmentSettingsBinding
    private lateinit var sharedPrefs: SharedPreferences

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        sharedPrefs = PreferenceManager.getDefaultSharedPreferences(requireContext())

        setupUI()
        loadSettings()
    }

    private fun setupUI() {
        // Disconnect button
        binding.btnDisconnect.setOnClickListener {
            disconnect()
        }

        // Storage location
        binding.btnStorageLocation.setOnClickListener {
            openStorageSettings()
        }

        // Clear history
        binding.btnClearHistory.setOnClickListener {
            clearHistory()
        }

        // Open port in firewall (for Windows host)
        binding.btnFirewall.setOnClickListener {
            showFirewallInfo()
        }
    }

    private fun loadSettings() {
        val serverUrl = ApiClient.getServerUrl() ?: "Not set"
        binding.txtServerUrl.text = "Server: $serverUrl"

        val isPaired = ApiClient.isAuthenticated()
        binding.txtPairStatus.text = if (isPaired) "Paired ✓" else "Not paired"
        binding.txtPairStatus.setTextColor(
            if (isPaired) 0xFF22C55E.toInt() else 0xFFEF4444.toInt()
        )

        // Check if we have a download directory set
        val downloadDir = sharedPrefs.getString("download_directory", "")
        binding.txtDownloadDir.text = if (downloadDir.isNotEmpty()) downloadDir else "Default (external cache)"
    }

    private fun disconnect() {
        ApiClient.clearToken()
        binding.txtPairStatus.text = "Not paired"
        binding.txtPairStatus.setTextColor(0xFFEF4444.toInt())
        Toast.makeText(requireContext(), "Disconnected from PC", Toast.LENGTH_SHORT).show()
    }

    private fun openStorageSettings() {
        // Show info about where files are saved
        val downloadDir = requireContext().externalCacheDir?.absolutePath ?: "Not available"
        Toast.makeText(
            requireContext(),
            "Files are saved to: $downloadDir",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun clearHistory() {
        // TODO: Implement history clearing
        Toast.makeText(requireContext(), "History cleared", Toast.LENGTH_SHORT).show()
    }

    private fun showFirewallInfo() {
        Toast.makeText(
            requireContext(),
            "On Windows PC: Allow port 3456 in Windows Defender Firewall for AirShare to work",
            Toast.LENGTH_LONG
        ).show()
    }

    companion object {
        fun newInstance(): SettingsFragment = SettingsFragment()
    }
}