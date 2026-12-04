package com.airshare.app.storage

import android.content.Context
import com.airshare.app.models.TransferItem
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.lang.reflect.Type

object TransferHistoryManager {

    private const val PREFS_NAME = "airshare_history"
    private const val KEY_HISTORY = "transfer_history"
    private const val MAX_HISTORY_ITEMS = 100

    private val gson = Gson()
    private val historyType: Type = object : TypeToken<List<TransferItem>>() {}.type

    fun addToHistory(context: Context, item: TransferItem) {
        val history = getHistory(context)

        // Remove any existing entry with the same ID
        val filtered = history.filter { it.id != item.id }

        // Add new item at the beginning
        filtered.add(0, item.copy(createdAt = java.time.Instant.now().toString()))

        // Limit history size
        val limited = filtered.take(MAX_HISTORY_ITEMS)

        saveHistory(context, limited)
    }

    fun getHistory(context: Context): List<TransferItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_HISTORY, null)

        return if (json != null) {
            try {
                gson.fromJson(json, historyType) ?: emptyList()
            } catch (e: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }
    }

    fun clearHistory(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    private fun saveHistory(context: Context, history: List<TransferItem>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = gson.toJson(history)
        prefs.edit().putString(KEY_HISTORY, json).apply()
    }
}