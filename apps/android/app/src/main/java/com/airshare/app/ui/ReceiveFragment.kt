package com.airshare.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.airshare.app.R
import com.airshare.app.databinding.FragmentReceiveBinding
import com.airshare.app.models.SharedFile
import com.airshare.app.models.TransferItem
import com.airshare.app.network.ApiClient
import com.airshare.app.service.DownloadService
import com.airshare.app.storage.TransferHistoryManager
import java.io.File
import java.util.concurrent.Executors

class ReceiveFragment : Fragment() {

    private lateinit var binding: FragmentReceiveBinding
    private lateinit var sharesAdapter: SharesAdapter
    private val handler = Handler(Looper.getMainLooper())
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()

    private var downloadService: DownloadService? = null
    private var serviceBound = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            val binder = service as DownloadService.LocalBinder
            downloadService = binder.getService()
            serviceBound = true
            downloadService?.setCallback { shareId, status ->
                handler.post {
                    Toast.makeText(requireContext(),
                        "Download ${shareId}: ${status.status}",
                        Toast.LENGTH_SHORT).show()
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            downloadService = null
            serviceBound = false
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentReceiveBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnRefresh.setOnClickListener { loadShares() }
        binding.btnClearShares.setOnClickListener { clearAllShares() }

        setupRecyclerView()

        // Bind to download service
        val intent = Intent(requireContext(), DownloadService::class.java)
        requireContext().bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        requireContext().startService(intent)

        loadShares()
    }

    private fun clearAllShares() {
        if (!ApiClient.isAuthenticated()) {
            Toast.makeText(requireContext(), "Please pair with PC first", Toast.LENGTH_SHORT).show()
            return
        }

        binding.btnClearShares.isEnabled = false
        executor.execute {
            val response = ApiClient.clearAllShares()
            handler.post {
                binding.btnClearShares.isEnabled = true
                if (response.success) {
                    sharesAdapter.submitList(emptyList())
                    binding.recyclerView.visibility = View.GONE
                    binding.txtEmpty.visibility = View.VISIBLE
                    Toast.makeText(requireContext(), "All shares cleared", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(requireContext(), response.error ?: "Failed to clear shares", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        if (serviceBound) {
            requireContext().unbindService(serviceConnection)
            serviceBound = false
        }
    }

    private fun setupRecyclerView() {
        sharesAdapter = SharesAdapter { share ->
            startDownload(share)
        }
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = sharesAdapter
    }

    private fun loadShares() {
        binding.btnRefresh.isEnabled = false
        binding.txtEmpty.visibility = android.view.View.GONE
        binding.recyclerView.visibility = android.view.View.GONE

        executor.execute {
            val response = ApiClient.listShares()
            handler.post {
                binding.btnRefresh.isEnabled = true
                if (response.success) {
                    val shares = response.data ?: emptyList()
                    sharesAdapter.submitList(shares)
                    binding.recyclerView.visibility = if (shares.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
                    binding.txtEmpty.visibility = if (shares.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
                } else {
                    Toast.makeText(requireContext(), response.error ?: "Failed to load shares", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun startDownload(share: SharedFile) {
        if (!ApiClient.isAuthenticated()) {
            Toast.makeText(requireContext(), "Please pair with PC first", Toast.LENGTH_SHORT).show()
            return
        }

        val downloadDir = requireContext().externalCacheDir
        if (downloadDir == null) {
            Toast.makeText(requireContext(), "Storage not available", Toast.LENGTH_SHORT).show()
            return
        }

        // Create transfer item for history tracking
        val transferItem = TransferItem(
            id = share.id,
            fileName = share.fileName,
            fileSize = share.fileSize,
            status = TransferItem.TransferStatus.DOWNLOADING,
            direction = TransferItem.TransferDirection.DOWNLOAD,
            progress = 0f,
            createdAt = java.time.Instant.now().toString()
        )

        // Start service if not already running
        val intent = Intent(requireContext(), DownloadService::class.java)
        requireContext().startService(intent)

        executor.execute {
            val service = downloadService
            if (service != null) {
                val downloadId = service.downloadFile(share, downloadDir)
                handler.post {
                    if (downloadId != -1L) {
                        Toast.makeText(requireContext(), "Downloading ${share.fileName}", Toast.LENGTH_SHORT).show()
                        // Update callback to track completion
                        service.setCallback { shareId, status ->
                            handler.post {
                                when (status.status) {
                                    DownloadService.DownloadStatus.Status.COMPLETED -> {
                                        val completedItem = transferItem.copy(
                                            status = TransferItem.TransferStatus.COMPLETED,
                                            progress = 100f
                                        )
                                        TransferHistoryManager.addToHistory(requireContext(), completedItem)
                                    }
                                    DownloadService.DownloadStatus.Status.FAILED -> {
                                        val failedItem = transferItem.copy(
                                            status = TransferItem.TransferStatus.FAILED,
                                            error = "Download failed"
                                        )
                                        TransferHistoryManager.addToHistory(requireContext(), failedItem)
                                    }
                                    DownloadService.DownloadStatus.Status.CANCELLED -> {
                                        val cancelledItem = transferItem.copy(
                                            status = TransferItem.TransferStatus.CANCELLED
                                        )
                                        TransferHistoryManager.addToHistory(requireContext(), cancelledItem)
                                    }
                                }
                            }
                        }
                    } else {
                        Toast.makeText(requireContext(), "Failed to start download", Toast.LENGTH_SHORT).show()
                        val failedItem = transferItem.copy(
                            status = TransferItem.TransferStatus.FAILED,
                            error = "Failed to start download"
                        )
                        TransferHistoryManager.addToHistory(requireContext(), failedItem)
                    }
                }
            } else {
                handler.post {
                    Toast.makeText(requireContext(), "Download service not available", Toast.LENGTH_SHORT).show()
                    val failedItem = transferItem.copy(
                        status = TransferItem.TransferStatus.FAILED,
                        error = "Download service not available"
                    )
                    TransferHistoryManager.addToHistory(requireContext(), failedItem)
                }
            }
        }
    }

    companion object {
        fun newInstance(): ReceiveFragment = ReceiveFragment()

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
    }

    private class SharesAdapter(private val onDownload: (SharedFile) -> Unit) :
        RecyclerView.Adapter<SharesAdapter.ViewHolder>() {

        private val items = mutableListOf<SharedFile>()

        fun submitList(list: List<SharedFile>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_share, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(itemView: android.view.View) : RecyclerView.ViewHolder(itemView) {
            private val txtName: TextView = itemView.findViewById(R.id.txtFileName)
            private val txtSize: TextView = itemView.findViewById(R.id.txtFileSize)
            private val btnDownload: Button = itemView.findViewById(R.id.btnDownload)

            fun bind(item: SharedFile) {
                txtName.text = item.fileName
                txtSize.text = ReceiveFragment.formatBytes(item.fileSize)
                btnDownload.setOnClickListener { onDownload(item) }
            }
        }
    }
}