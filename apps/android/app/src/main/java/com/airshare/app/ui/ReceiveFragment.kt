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
import com.airshare.app.network.ApiClient
import com.airshare.app.service.DownloadService
import java.io.File
import java.util.concurrent.Executors

class ReceiveFragment : Fragment() {

    private lateinit var binding: FragmentReceiveBinding
    private lateinit var sharesAdapter: SharesAdapter
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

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

        setupRecyclerView()

        // Bind to download service
        val intent = Intent(requireContext(), DownloadService::class.java)
        requireContext().bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        requireContext().startService(intent)

        loadShares()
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
            val response = ApiClient.listShares().await()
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
                    } else {
                        Toast.makeText(requireContext(), "Failed to start download", Toast.LENGTH_SHORT).show()
                    }
                }
            } else {
                handler.post {
                    Toast.makeText(requireContext(), "Download service not available", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    companion object {
        fun newInstance(): ReceiveFragment = ReceiveFragment()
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
                txtSize.text = formatBytes(item.fileSize)
                btnDownload.setOnClickListener { onDownload(item) }
            }
        }
    }

    private fun formatBytes(bytes: Long): String {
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
