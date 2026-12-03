package com.airshare.app.service

import android.app.DownloadManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.FileProvider
import com.airshare.app.models.SharedFile
import com.airshare.app.network.ApiClient
import com.airshare.app.util.runBlockingAwait
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCancellableCoroutine

class DownloadService : Service() {

    private const val CHANNEL_ID = "airshare_downloads"
    private const val CHANNEL_NAME = "AirShare Downloads"

    private val binder = LocalBinder()
    private val downloadManager: DownloadManager? by lazy {
        getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    }
    private val handler = Handler(Looper.getMainLooper())
    private var callback: ((String, DownloadStatus) -> Unit)? = null
    private val executor = Executors.newSingleThreadExecutor()

    // Track active downloads: downloadId -> shareId
    private val activeDownloads = mutableMapOf<Long, String>()

    inner class LocalBinder : Binder() {
        fun getService(): DownloadService = this@DownloadService
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        registerReceiver()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(receiver)
        } catch (e: Exception) {
            // Already unregistered
        }
        super.onDestroy()
    }

    fun setCallback(cb: (String, DownloadStatus) -> Unit) {
        callback = cb
    }

    data class DownloadStatus(
        val status: Status,
        val progress: Float = 0f,
        val totalBytes: Long = 0,
        val downloadedBytes: Long = 0
    ) {
        enum class Status { QUEUED, RUNNING, PAUSED, COMPLETED, FAILED, CANCELLED }
    }

    fun downloadFile(share: SharedFile, destinationDir: File): Long {
        val url = ApiClient.getDownloadUrl(share.id)

        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(share.fileName)
            .setDescription("Downloading via AirShare")
            .setMimeType(share.mimeType)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(File(destinationDir, share.fileName)))
            .allowScanningByMediaScanner()
            .setAllowedOverRoaming(false)

        val downloadId = downloadManager?.enqueue(request) ?: -1
        if (downloadId != -1L) {
            activeDownloads[downloadId] = share.id
            callback?.invoke(share.id, DownloadStatus(DownloadStatus.Status.QUEUED))
        }
        return downloadId
    }

    fun cancelDownload(downloadId: Long) {
        downloadManager?.remove(downloadId)
        activeDownloads.remove(downloadId)
    }

    fun cancelAll() {
        activeDownloads.keys.forEach { downloadManager?.remove(it) }
        activeDownloads.clear()
    }

    fun getShareId(downloadId: Long): String? = activeDownloads[downloadId]

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action
            if (action == DownloadManager.ACTION_DOWNLOAD_COMPLETE) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                val shareId = activeDownloads.remove(id)
                callback?.invoke(shareId ?: "", DownloadStatus(
                    DownloadStatus.Status.COMPLETED,
                    progress = 100f
                ))
            } else if (action == DownloadManager.ACTION_NOTIFICATION_CLICKED) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_NOTIFICATION_CLICK_DOWNLOAD_IDS, -1)
                val shareId = activeDownloads[id]
                // Could open the downloaded file
            }
        }
    }

    private fun registerReceiver() {
        val filter = IntentFilter()
        filter.addAction(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        filter.addAction(DownloadManager.ACTION_NOTIFICATION_CLICKED)
        registerReceiver(receiver, filter)
    }

    companion object {
        fun startService(context: Context) {
            context.startService(Intent(context, DownloadService::class.java))
        }
    }
}
