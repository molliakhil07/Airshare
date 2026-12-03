package com.airshare.app.models

data class SharedFile(
    val id: String,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String,
    val hash: String? = null,
    val createdAt: String = "",
    val downloadCount: Int = 0
)
