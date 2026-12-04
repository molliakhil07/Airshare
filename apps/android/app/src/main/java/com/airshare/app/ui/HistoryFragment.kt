package com.airshare.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.airshare.app.R
import com.airshare.app.databinding.FragmentHistoryBinding
import com.airshare.app.models.TransferItem
import com.airshare.app.storage.TransferHistoryManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryFragment : Fragment() {

    private lateinit var binding: FragmentHistoryBinding
    private lateinit var adapter: HistoryAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        loadHistory()

        binding.swipeRefresh.setOnRefreshListener {
            loadHistory()
        }
    }

    private fun setupRecyclerView() {
        adapter = HistoryAdapter()
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = adapter
    }

    private fun loadHistory() {
        binding.swipeRefresh.isRefreshing = true
        val history = TransferHistoryManager.getHistory(requireContext())
        binding.swipeRefresh.isRefreshing = false

        adapter.submitList(history)

        binding.txtEmpty.visibility = if (history.isEmpty()) View.VISIBLE else View.GONE
        binding.recyclerView.visibility = if (history.isEmpty()) View.GONE else View.VISIBLE
    }

    companion object {
        fun newInstance(): HistoryFragment = HistoryFragment()
    }

    private class HistoryAdapter : RecyclerView.Adapter<HistoryAdapter.ViewHolder>() {

        private val items = mutableListOf<TransferItem>()

        fun submitList(list: List<TransferItem>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_history, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val txtName: TextView = itemView.findViewById(R.id.txtFileName)
            private val txtSize: TextView = itemView.findViewById(R.id.txtFileSize)
            private val txtStatus: TextView = itemView.findViewById(R.id.txtStatus)
            private val txtDate: TextView = itemView.findViewById(R.id.txtDate)
            private val iconView: TextView = itemView.findViewById(R.id.txtIcon)

            fun bind(item: TransferItem) {
                txtName.text = item.fileName
                txtSize.text = formatBytes(item.fileSize)

                val statusText = when (item.status) {
                    TransferItem.TransferStatus.COMPLETED -> "Completed"
                    TransferItem.TransferStatus.FAILED -> "Failed"
                    TransferItem.TransferStatus.CANCELLED -> "Cancelled"
                    else -> item.status.name
                }
                txtStatus.text = statusText

                txtStatus.setTextColor(
                    when (item.status) {
                        TransferItem.TransferStatus.COMPLETED -> 0xFF22C55E.toInt() // green
                        TransferItem.TransferStatus.FAILED -> 0xFFEF4444.toInt() // red
                        TransferItem.TransferStatus.CANCELLED -> 0xFFF59E0B.toInt() // amber
                        else -> 0xFF94A3B8.toInt() // gray
                    }
                )

                // Format date
                val dateStr = if (item.createdAt.isNotEmpty()) {
                    try {
                        val inputFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.getDefault())
                        val outputFormat = SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault())
                        val date = inputFormat.parse(item.createdAt)
                        outputFormat.format(date)
                    } catch (e: Exception) {
                        item.createdAt
                    }
                } else {
                    "Unknown date"
                }
                txtDate.text = dateStr

                // Set icon based on direction
                iconView.text = if (item.direction == TransferItem.TransferDirection.UPLOAD) "⬆" else "⬇"
                iconView.setTextColor(
                    if (item.direction == TransferItem.TransferDirection.UPLOAD)
                        0xFFF97316.toInt() // orange
                    else
                        0xFF22C55E.toInt() // green
                )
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