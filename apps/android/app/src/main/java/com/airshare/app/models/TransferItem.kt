package com.airshare.app.models

data class TransferItem(
    val id: String,
    val fileName: String,
    val fileSize: Long,
    val status: TransferStatus = TransferStatus.PENDING,
    val progress: Float = 0f,
    val bytesTransferred: Long = 0,
    val speed: Double = 0.0,
    val etaSeconds: Long = 0,
    val error: String? = null,
    val direction: TransferDirection = TransferDirection.UPLOAD,
    val createdAt: String = ""
) {
    enum class TransferStatus {
        PENDING, UPLOADING, DOWNLOADING, COMPLETED, FAILED, CANCELLED, INTERRUPTED
    }

    enum class TransferDirection {
        UPLOAD, DOWNLOAD
    }
}
