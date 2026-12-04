package com.airshare.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.viewpager2.widget.ViewPager2
import com.airshare.app.R
import com.airshare.app.network.ApiClient
import com.airshare.app.storage.TransferHistoryManager
import com.google.android.material.tabs.TabLayoutMediator

class MainActivity : AppCompatActivity() {

    private lateinit var viewPager: ViewPager2
    private val REQUEST_PERMISSIONS = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        ApiClient.init(applicationContext)

        viewPager = findViewById(R.id.viewPager)
        val tabLayout = findViewById<com.google.android.material.tabs.TabLayout>(R.id.tabLayout)

        val adapter = MainPagerAdapter(this)
        adapter.addFragment(SendFragment.newInstance(), getString(R.string.send_files))
        adapter.addFragment(ReceiveFragment.newInstance(), getString(R.string.receive_files))
        adapter.addFragment(HistoryFragment.newInstance(), getString(R.string.history))
        adapter.addFragment(SettingsFragment.newInstance(), getString(R.string.settings))
        viewPager.adapter = adapter

        TabLayoutMediator(tabLayout, viewPager) { tab, position ->
            tab.text = when (position) {
                0 -> getString(R.string.send_files)
                1 -> getString(R.string.receive_files)
                2 -> getString(R.string.history)
                3 -> getString(R.string.settings)
                else -> ""
            }
        }.attach()

        checkPermissions()

        // Handle share intent from other apps
        handleShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent) {
        val action = intent.action
        val type = intent.type

        if (Intent.ACTION_SEND == action && type != null) {
            if (type.startsWith("image/") || type.startsWith("video/") || type.startsWith("audio/") || type.startsWith("application/") || type.startsWith("text/")) {
                handleSendFile(intent)
            }
        } else if (Intent.ACTION_SEND_MULTIPLE == action && type != null) {
            handleSendMultipleFiles(intent)
        }
    }

    private fun handleSendFile(intent: Intent) {
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        uri?.let {
            val sendFragment = supportFragmentManager.findFragmentByTag("f0") as? SendFragment
            sendFragment?.handleSharedFile(it)
            viewPager.currentItem = 0 // Switch to Send tab
        }
    }

    private fun handleSendMultipleFiles(intent: Intent) {
        val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
        uris?.let { uriList ->
            val sendFragment = supportFragmentManager.findFragmentByTag("f0") as? SendFragment
            uriList.forEach { uri ->
                sendFragment?.handleSharedFile(uri)
            }
            viewPager.currentItem = 0 // Switch to Send tab
        }
    }

    private fun checkPermissions() {

    private fun checkPermissions() {
        val permissions = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.CAMERA)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.READ_MEDIA_IMAGES)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (permissions.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, permissions.toTypedArray(), REQUEST_PERMISSIONS)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_pair -> {
                startActivity(Intent(this, PairingActivity::class.java))
                true
            }
            R.id.action_disconnect -> {
                ApiClient.clearToken()
                Toast.makeText(this, "Disconnected", Toast.LENGTH_SHORT).show()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSIONS) {
            val denied = permissions.filterIndexed { i, _ ->
                grantResults[i] != PackageManager.PERMISSION_GRANTED
            }
            if (denied.isNotEmpty()) {
                Toast.makeText(
                    this,
                    "Permissions denied: ${denied.joinToString(",")}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
