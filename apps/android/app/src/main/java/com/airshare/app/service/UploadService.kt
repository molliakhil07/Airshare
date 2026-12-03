package com.airshare.app.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.airshare.app.R
import com.airshare.app.models.TransferItem
import com.airshare.app.network.ApiClient
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.Executors

class UploadService : Service() {

    private const val FOREGROUND_ID = 1001
    private const val CHANNEL_ID = "airshare_uploads"
    private const val CHANNEL_NAME = "AirShare Uploads"

    private val binder = LocalBinder()
    private val uploadJobs = mutableMapOf<String, UploadJob>()
    private val executor = Executors.newFixedThreadPool(3)
    private val handler = Handler(Looper.getMainLooper())
    private var callback: ((TransferItem) -> Unit)? = null

    inner class LocalBinder : Binder() {
        fun getService(): UploadService = this@UploadService
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_NOT_STICKY
    }

    fun setCallback(cb: (TransferItem) -> Unit) {
        callback = cb
    }

    fun startUpload(file: File, transferId: String, chunkSize: Int = 8 * 1024 * 1024) {
        if (uploadJobs.containsKey(transferId)) return

        val job = UploadJob(file, transferId, chunkSize)
        uploadJobs[transferId] = job

        executor.execute {
            try {
                runUpload(job)
            } finally {
                uploadJobs.remove(transferId)
                updateForegroundNotification()
            }
        }
    }

    fun cancelUpload(transferId: String) {
        val job = uploadJobs[transferId]
        job?.cancel()
        postUpdate(
            TransferItem(
                id = transferId,
                fileName = job?.fileName ?: "",
                fileSize = job?.fileSize ?: 0,
                status = TransferItem.TransferStatus.CANCELLED,
                direction = TransferItem.TransferDirection.UPLOAD
            )
        )
    }

    fun cancelAll() {
        uploadJobs.values.forEach { it.cancel() }
        uploadJobs.clear()
        notificationManager().cancel(FOREGROUND_ID)
    }

    fun isUploading(transferId: String): Boolean = uploadJobs.containsKey(transferId)

    private fun runUpload(job: UploadJob) {
        val file = job.file
        val fileName = file.name
        val fileSize = file.length()
        val mimeType = getMimeType(fileName)

        postUpdate(
            TransferItem(
                id = job.transferId,
                fileName = fileName,
                fileSize = fileSize,
                status = TransferItem.TransferStatus.UPLOADING,
                direction = TransferItem.TransferDirection.UPLOAD
            )
        )

        // Step 1: Create transfer
        val createResponse = ApiClient.createTransfer(fileName, fileSize, mimeType).await()
        if (!createResponse.success) {
            postUpdate(
                TransferItem(
                    id = job.transferId,
                    fileName = fileName,
                    fileSize = fileSize,
                    status = TransferItem.TransferStatus.FAILED,
                    error = createResponse.error ?: "Failed to create transfer",
                    direction = TransferItem.TransferDirection.UPLOAD
                )
            )
            return
        }

        val data = createResponse.data ?: return
        val totalChunks = data["totalChunks"] as? Int ?: 0
        val chunkSize = data["chunkSize"] as? Int ?: chunkSize

        // Step 2: Upload chunks
        val fis = FileInputStream(file)
        var chunkIndex = 0
        val buffer = ByteArray(chunkSize)
        var bytesUploaded = 0L
        var speedSamples = mutableListOf<Double>()
        var lastTime = System.currentTimeMillis()
        var lastBytes = 0L

        try {
            while (chunkIndex < totalChunks && !job.isCancelled) {
                if (job.isPaused) {
                    Thread.sleep(100)
                    continue
                }

                val bytesRead = fis.read(buffer)
                if (bytesRead == -1) break

                val chunkData = if (bytesRead < chunkSize) {
                    buffer.copyOfRange(0, bytesRead)
                } else {
                    buffer
                }

                val response = ApiClient.uploadChunk(job.transferId, chunkIndex, chunkData).await()

                if (!response.success) {
                    // Retry up to 3 times
                    var retried = false
                    for (attempt in 1..3) {
                        if (job.isCancelled) break
                        Thread.sleep(1000 * attempt)
                        val retryResponse = ApiClient.uploadChunk(job.transferId, chunkIndex, chunkData).await()
                        if (retryResponse.success) {
                            retried = true
                            break
                        }
                    }
                    if (!retried) {
                        postUpdate(
                            TransferItem(
                                id = job.transferId,
                                fileName = fileName,
                                fileSize = fileSize,
                                status = TransferItem.TransferStatus.FAILED,
                                error = response.error ?: "Upload failed at chunk $chunkIndex",
                                progress = (bytesUploaded.toDouble() / fileSize * 100).toFloat(),
                                bytesTransferred = bytesUploaded,
                                direction = TransferItem.TransferDirection.UPLOAD
                            )
                        )
                        return
                    }
                }

                bytesUploaded += bytesRead
                chunkIndex++

                val now = System.currentTimeMillis()
                val elapsed = (now - lastTime) / 1000.0
                if (elapsed > 0) {
                    val speed = (bytesUploaded - lastBytes).toDouble() / elapsed
                    speedSamples.add(speed)
                    if (speedSamples.size > 10) speedSamples.removeAt(0)
                    lastTime = now
                    lastBytes = bytesUploaded
                }

                val avgSpeed = if (speedSamples.isNotEmpty()) speedSamples.average() else 0.0
                val progress = (bytesUploaded.toDouble() / fileSize * 100).toFloat()
                val eta = if (avgSpeed > 0) ((fileSize - bytesUploaded) / avgSpeed).toLong() else 0L

                postUpdate(
                    TransferItem(
                        id = job.transferId,
                        fileName = fileName,
                        fileSize = fileSize,
                        status = TransferItem.TransferStatus.UPLOADING,
                        progress = progress,
                        bytesTransferred = bytesUploaded,
                        speed = avgSpeed,
                        etaSeconds = eta,
                        direction = TransferItem.TransferDirection.UPLOAD
                    )
                )

                updateForegroundNotification(progress, avgSpeed, eta, fileName)
            }

            if (job.isCancelled) {
                postUpdate(
                    TransferItem(
                        id = job.transferId,
                        fileName = fileName,
                        fileSize = fileSize,
                        status = TransferItem.TransferStatus.CANCELLED,
                        progress = (bytesUploaded.toDouble() / fileSize * 100).toFloat(),
                        bytesTransferred = bytesUploaded,
                        direction = TransferItem.TransferDirection.UPLOAD
                    )
                )
                return
            }

            // Step 3: Finalize
            postUpdate(
                TransferItem(
                    id = job.transferId,
                    fileName = fileName,
                    fileSize = fileSize,
                    status = TransferItem.TransferStatus.UPLOADING,
                    progress = 100f,
                    bytesTransferred = bytesUploaded,
                    speed = 0.0,
                    etaSeconds = 0,
                    direction = TransferItem.TransferDirection.UPLOAD
                )
            )

            val finalizeResponse = ApiClient.finalizeTransfer(job.transferId).await()
            if (finalizeResponse.success) {
                postUpdate(
                    TransferItem(
                        id = job.transferId,
                        fileName = fileName,
                        fileSize = fileSize,
                        status = TransferItem.TransferStatus.COMPLETED,
                        progress = 100f,
                        bytesTransferred = bytesUploaded,
                        speed = 0.0,
                        etaSeconds = 0,
                        direction = TransferItem.TransferDirection.UPLOAD
                    )
                )
            } else {
                postUpdate(
                    TransferItem(
                        id = job.transferId,
                        fileName = fileName,
                        fileSize = fileSize,
                        status = TransferItem.TransferStatus.FAILED,
                        error = finalizeResponse.error ?: "Finalize failed",
                        progress = (bytesUploaded.toDouble() / fileSize * 100).toFloat(),
                        bytesTransferred = bytesUploaded,
                        direction = TransferItem.TransferDirection.UPLOAD
                    )
                )
            }
        } catch (e: Exception) {
            postUpdate(
                TransferItem(
                    id = job.transferId,
                    fileName = fileName,
                    fileSize = fileSize,
                    status = TransferItem.TransferStatus.FAILED,
                    error = e.message ?: "Upload failed",
                    direction = TransferItem.TransferDirection.UPLOAD
                )
            )
        } finally {
            fis.close()
        }
    }

    private fun postUpdate(item: TransferItem) {
        handler.post { callback?.invoke(item) }
    }

    private fun updateForegroundNotification(
        progress: Float = 0f,
        speed: Double = 0.0,
        eta: Long = 0,
        fileName: String = ""
    ) {
        val nm = notificationManager()
        val channelId = createNotificationChannel(nm)

        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_send)
            .setContentTitle(if (fileName.isNotEmpty()) fileName else "AirShare Upload")
            .setContentText(if (progress > 0) "Uploading ${progress.toInt()}%" else "Preparing upload…")
            .setProgress(100, progress.toInt(), false)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)

        if (speed > 0) {
            val speedStr = formatSpeed(speed)
            builder.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_send,
                    "Cancel",
                    PendingIntent.getBroadcast(this, 0, Intent("CANCEL_UPLOAD"), PendingIntent.FLAG_IMMUTABLE)
                ).build()
            )
        }

        nm.notify(FOREGROUND_ID, builder.build())
        startForeground(FOREGROUND_ID, builder.build())
    }

    fun stopForeground() {
        stopForeground(true)
        notificationManager().cancel(FOREGROUND_ID)
    }

    private fun updateForegroundNotification() {
        if (uploadJobs.isEmpty()) {
            stopForeground()
        } else {
            updateForegroundNotification(0f, 0.0, 0, "")
        }
    }

    private fun notificationManager(): NotificationManagerCompat =
        NotificationManagerCompat.from(this)

    private fun createNotificationChannel(nm: NotificationManagerCompat): String {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(
                CHANNEL_ID, CHANNEL_NAME,
                android.app.NotificationManager.IMPORTANCE_HIGH
            )
            channel.description = "AirShare upload progress notifications"
            nm.createNotificationChannel(channel)
        }
        return CHANNEL_ID
    }

    private fun formatSpeed(bytesPerSecond: Double): String {
        if (bytesPerSecond < 1024) return "${bytesPerSecond.toInt()} B/s"
        if (bytesPerSecond < 1024 * 1024) return "${(bytesPerSecond / 1024).toInt()} KB/s"
        return "${(bytesPerSecond / (1024 * 1024)).toInt()} MB/s"
    }

    private fun getMimeType(fileName: String): String {
        return when (val ext = fileName.substringAfterLast('.').lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "pdf" -> "application/pdf"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "zip" -> "application/zip"
            "apk" -> "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }
    }

    inner class UploadJob(
        val file: File,
        val transferId: String,
        val chunkSize: Int
    ) {
        val fileName: String get() = file.name
        val fileSize: Long get() = file.length()
        var isCancelled: Boolean = false
        var isPaused: Boolean = false

        fun cancel() { isCancelled = true }
        fun pause() { isPaused = true }
        fun resume() { isPaused = false }
    }

    companion object {
        fun startService(context: Context) {
            context.startService(Intent(context, UploadService::class.java))
        }
    }
}
