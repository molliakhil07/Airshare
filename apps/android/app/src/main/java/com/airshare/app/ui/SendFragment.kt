package com.airshare.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.airshare.app.R
import com.airshare.app.databinding.FragmentSendBinding
import com.airshare.app.models.TransferItem
import com.airshare.app.network.ApiClient
import com.airshare.app.storage.TransferHistoryManager
import java.io.File
import java.util.concurrent.Executors

class SendFragment : Fragment() {

    private lateinit var binding: FragmentSendBinding
    private lateinit var uploadAdapter: UploadAdapter
    private val handler = Handler(Looper.getMainLooper())
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()

    private val selectedFiles = mutableListOf<FileItem>()

    // File picker result launcher
    private lateinit var filePickerLauncher: ActivityResultLauncher<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        filePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let { selectSingleFile(it) }
        }
    }

    /** Handle file shared from another app */
    fun handleSharedFile(uri: Uri) {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.READ_MEDIA_IMAGES)
            == PackageManager.PERMISSION_GRANTED
        ) {
            selectSingleFile(uri)
        } else {
            requestPermissions(arrayOf(Manifest.permission.READ_MEDIA_IMAGES), 1003)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentSendBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnSelectFiles.setOnClickListener {
            checkStoragePermissionAndPick()
        }

        binding.btnShare.setOnClickListener {
            startSharing()
        }

        setupRecyclerView()
    }

    private fun checkStoragePermissionAndPick() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.READ_MEDIA_IMAGES)
            == PackageManager.PERMISSION_GRANTED
        ) {
            filePickerLauncher.launch("*/*")
        } else {
            requestPermissions(arrayOf(Manifest.permission.READ_MEDIA_IMAGES), 1002)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1002 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            filePickerLauncher.launch("*/*")
        } else {
            Toast.makeText(requireContext(), "Storage permission required", Toast.LENGTH_SHORT).show()
        }
    }

    private fun selectSingleFile(uri: Uri) {
        try {
            val file = uriToFile(uri)
            if (file != null) {
                addSelectedFile(file)
            } else {
                Toast.makeText(requireContext(), "Failed to select file", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Failed to select file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun uriToFile(uri: Uri): File? {
        return try {
            val fileName = uri.lastPathSegment ?: "file"
            val file = File(requireContext().cacheDir, fileName)
            requireContext().contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            file
        } catch (e: Exception) {
            null
        }
    }

    private fun addSelectedFile(file: File) {
        if (file.length() > 24L * 1024 * 1024 * 1024) {
            Toast.makeText(requireContext(), getString(R.string.file_too_large), Toast.LENGTH_SHORT).show()
            return
        }
        if (selectedFiles.any { it.file.absolutePath == file.absolutePath }) return
        selectedFiles.add(FileItem(file))
        uploadAdapter.submitList(selectedFiles.map { it.toTransferItem() })
        updateShareButton()
    }

    private fun updateShareButton() {
        binding.btnShare.isEnabled = selectedFiles.isNotEmpty()
        binding.txtSelectedCount.text = "${selectedFiles.size} file(s) selected"
    }

    private fun startSharing() {
        if (selectedFiles.isEmpty() || !ApiClient.isAuthenticated()) {
            if (!ApiClient.isAuthenticated()) {
                Toast.makeText(requireContext(), "Please pair with PC first", Toast.LENGTH_SHORT).show()
            }
            return
        }

        binding.btnShare.isEnabled = false

        executor.execute {
            for (fileItem in selectedFiles.toList()) {
                val file = fileItem.file
                val transferId = java.util.UUID.randomUUID().toString()

                val item = TransferItem(
                    id = transferId,
                    fileName = file.name,
                    fileSize = file.length(),
                    status = TransferItem.TransferStatus.UPLOADING,
                    direction = TransferItem.TransferDirection.UPLOAD
                )
                handler.post {
                    uploadAdapter.updateItem(transferId, item)
                }

                try {
                    // Create transfer on server
                    val createResponse = ApiClient.createTransfer(
                        file.name,
                        file.length(),
                        "application/octet-stream"
                    )

                    if (!createResponse.success) {
                        handler.post {
                            uploadAdapter.updateItem(transferId, item.copy(
                                status = TransferItem.TransferStatus.FAILED,
                                error = createResponse.error ?: "Create transfer failed"
                            ))
                        }
                        continue
                    }

                    val data = createResponse.data ?: continue
                    val totalChunks = (data["totalChunks"] as? Int) ?: 1
                    val chunkSize = (data["chunkSize"] as? Int) ?: 8 * 1024 * 1024

                    // Upload chunks
                    var bytesUploaded = 0L
                    var speedSamples = mutableListOf<Double>()
                    var lastTime = System.currentTimeMillis()
                    var lastBytes = 0L
                    var uploadFailed = false

                    java.io.FileInputStream(file).use { fis ->
                        val buffer = ByteArray(chunkSize)
                        var chunkIndex = 0

                        while (chunkIndex < totalChunks) {
                            val bytesRead = fis.read(buffer)
                            if (bytesRead == -1) break

                            val chunkData = if (bytesRead < chunkSize) {
                                buffer.copyOfRange(0, bytesRead)
                            } else buffer

                            val uploadResponse = ApiClient.uploadChunk(transferId, chunkIndex, chunkData)
                            if (!uploadResponse.success) {
                                // Retry up to 3 times
                                var retried = false
                                for (attempt in 1..3) {
                                    Thread.sleep(1000L * attempt)
                                    val retryResp = ApiClient.uploadChunk(transferId, chunkIndex, chunkData)
                                    if (retryResp.success) {
                                        retried = true
                                        break
                                    }
                                }
                                if (!retried) {
                                    uploadFailed = true
                                    break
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
                            val progress = (bytesUploaded.toDouble() / file.length() * 100).toFloat()
                            val eta = if (avgSpeed > 0) ((file.length() - bytesUploaded) / avgSpeed).toInt() else 0

                            handler.post {
                                uploadAdapter.updateItem(transferId, item.copy(
                                    status = TransferItem.TransferStatus.UPLOADING,
                                    progress = progress,
                                    bytesTransferred = bytesUploaded,
                                    speed = avgSpeed,
                                    etaSeconds = eta
                                ))
                            }
                        }
                    }

                    if (uploadFailed) {
                        handler.post {
                            uploadAdapter.updateItem(transferId, item.copy(
                                status = TransferItem.TransferStatus.FAILED,
                                error = "Upload failed after retries"
                            ))
                        }
                        continue
                    }

                    // Finalize
                    handler.post {
                        uploadAdapter.updateItem(transferId, item.copy(
                            status = TransferItem.TransferStatus.UPLOADING,
                            progress = 100f
                        ))
                    }

                    val finalizeResp = ApiClient.finalizeTransfer(transferId)
                    val finalItem = item.copy(
                        status = if (finalizeResp.success) TransferItem.TransferStatus.COMPLETED else TransferItem.TransferStatus.FAILED,
                        progress = 100f,
                        error = if (finalizeResp.success) null else finalizeResp.error,
                        createdAt = java.time.Instant.now().toString()
                    )
                    handler.post {
                        uploadAdapter.updateItem(transferId, finalItem)
                        // Save to history
                        TransferHistoryManager.addToHistory(requireContext(), finalItem)
                    }
                } catch (e: Exception) {
                    val errorItem = item.copy(
                        status = TransferItem.TransferStatus.FAILED,
                        error = e.message ?: "Upload error",
                        createdAt = java.time.Instant.now().toString()
                    )
                    handler.post {
                        uploadAdapter.updateItem(transferId, errorItem)
                        TransferHistoryManager.addToHistory(requireContext(), errorItem)
                    }
                }
            }

            handler.post {
                binding.btnShare.isEnabled = true
                selectedFiles.clear()
                uploadAdapter.submitList(emptyList())
                updateShareButton()
            }
        }
    }

    private fun setupRecyclerView() {
        uploadAdapter = UploadAdapter()
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = uploadAdapter
    }

    private data class FileItem(val file: File) {
        fun toTransferItem(): TransferItem = TransferItem(
            id = file.absolutePath,
            fileName = file.name,
            fileSize = file.length(),
            status = TransferItem.TransferStatus.PENDING,
            direction = TransferItem.TransferDirection.UPLOAD
        )
    }

    private class UploadAdapter : RecyclerView.Adapter<UploadAdapter.ViewHolder>() {

        private val items = mutableListOf<TransferItem>()

        fun submitList(list: List<TransferItem>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        fun updateItem(transferId: String, item: TransferItem) {
            val index = items.indexOfFirst { it.id == transferId }
            if (index >= 0) {
                items[index] = item
                notifyItemChanged(index)
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_transfer, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(itemView: android.view.View) : RecyclerView.ViewHolder(itemView) {
            private val txtName: TextView = itemView.findViewById(R.id.txtFileName)
            private val txtSize: TextView = itemView.findViewById(R.id.txtFileSize)
            private val txtStatus: TextView = itemView.findViewById(R.id.txtStatus)
            private val btnCancel: Button = itemView.findViewById(R.id.btnCancel)
            private val btnRetry: Button = itemView.findViewById(R.id.btnRetry)

            fun bind(item: TransferItem) {
                txtName.text = item.fileName
                txtSize.text = formatBytes(item.fileSize)
                txtStatus.text = when (item.status) {
                    TransferItem.TransferStatus.PENDING -> "Pending"
                    TransferItem.TransferStatus.UPLOADING -> "Uploading ${item.progress.toInt()}%"
                    TransferItem.TransferStatus.COMPLETED -> "Completed"
                    TransferItem.TransferStatus.FAILED -> "Failed: ${item.error ?: ""}"
                    TransferItem.TransferStatus.CANCELLED -> "Cancelled"
                    else -> "Unknown"
                }

                btnCancel.visibility = if (item.status == TransferItem.TransferStatus.UPLOADING) android.view.View.VISIBLE else android.view.View.GONE
                btnRetry.visibility = if (item.status == TransferItem.TransferStatus.FAILED) android.view.View.VISIBLE else android.view.View.GONE

                btnCancel.setOnClickListener {
                    // Cancel via service would go here
                }
                btnRetry.setOnClickListener {
                    // Retry logic
                }
            }
        }
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes < 1024) return "$bytes B"
            val units = arrayOf("KB", "MB", "GB", "TB")
            var size = bytes.toDouble() / 1024
            var unitIndex = 0
            while (size >= 1024 && unitIndex < units.size - 1) {
                size /= 1024
                unitIndex++
            }
            return "%.1f ${units[unitIndex]}".format(size)
        }

        fun newInstance(): SendFragment = SendFragment()
    }
}