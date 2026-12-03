package com.airshare.app.models

data class PairingData(
    val pin: String,
    val expiresAt: Long,
    val serverUrl: String,
    val qrCode: String,
    val addresses: List<AddressInfo>
) {
    data class AddressInfo(val name: String, val address: String)
}
