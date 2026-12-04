package com.airshare.app.network

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.airshare.app.models.ApiResponse
import com.airshare.app.models.PairingData
import com.airshare.app.models.SharedFile
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

object ApiClient {
    private const val TAG = "AirShareApi"
    private const val PREFS_NAME = "airshare_prefs"
    private const val KEY_TOKEN = "airbridge_token"
    private const val KEY_SERVER_URL = "server_url"

    private val gson = Gson()
    private var httpClient: OkHttpClient? = null
    var baseUrl: String? = null
    private var authToken: String? = null

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        baseUrl = prefs.getString(KEY_SERVER_URL, null)
        authToken = prefs.getString(KEY_TOKEN, null)

        val builder = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)
            .writeTimeout(300, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(LoggingInterceptor())
            .addInterceptor { chain ->
                val request = chain.request()
                val builder = request.newBuilder()
                authToken?.let { token ->
                    builder.header("Authorization", "Bearer $token")
                }
                builder.header("Accept", "application/json")
                builder.header("Content-Type", "application/json")
                chain.proceed(builder.build())
            }

        httpClient = builder.build()
    }

    fun setServerUrl(url: String) {
        baseUrl = url
    }

    fun setToken(token: String) {
        authToken = token
    }

    fun clearToken() {
        authToken = null
    }

    fun getToken(): String? = authToken

    fun isAuthenticated(): Boolean {
        val token = authToken
        return token != null && token.isNotEmpty()
    }

    private fun getClient(): OkHttpClient = httpClient
        ?: throw IllegalStateException("ApiClient not initialized. Call init() first.")

    private fun buildUrl(path: String): String {
        val url = baseUrl ?: throw IllegalStateException("Server URL not set")
        return "$url/api$path"
    }

    private fun <T> executeSync(
        method: String,
        path: String,
        body: RequestBody?,
        type: TypeToken<T>
    ): ApiResponse<T> {
        return try {
            val requestBuilder = Request.Builder()
                .url(buildUrl(path))
                .method(method, body)

            val request = requestBuilder.build()
            val response = getClient().newCall(request).execute()

            val responseBody = response.body?.string() ?: ""
            if (response.isSuccessful) {
                val parsed = gson.fromJson(responseBody, type)
                ApiResponse(success = true, data = parsed)
            } else {
                ApiResponse(success = false, error = "HTTP ${response.code}", code = response.code.toString())
            }
        } catch (e: IOException) {
            ApiResponse(success = false, error = e.message ?: "Network error")
        } catch (e: Exception) {
            ApiResponse(success = false, error = e.message ?: "Unknown error")
        }
    }

    // Pairing
    fun generatePairingPin(): ApiResponse<PairingData> {
        val body = "".toRequestBody("application/json".toMediaType())
        return executeSync("POST", "/pair/generate", body, object : TypeToken<PairingData>() {})
    }

    fun verifyPin(pin: String, deviceName: String): ApiResponse<Map<String, Any>> {
        val json = gson.toJson(mapOf("pin" to pin, "deviceName" to deviceName))
        val body = json.toRequestBody("application/json".toMediaType())
        return executeSync("POST", "/pair/verify", body, object : TypeToken<Map<String, Any>>() {})
    }

    fun disconnect(): ApiResponse<Map<String, Any>> {
        return executeSync("DELETE", "/pair/disconnect", null, object : TypeToken<Map<String, Any>>() {})
    }

    // Shares (PC → Android downloads)
    fun listShares(): ApiResponse<List<SharedFile>> {
        return executeSync("GET", "/shares", null, object : TypeToken<List<SharedFile>>() {})
    }

    fun removeShare(shareId: String): ApiResponse<Map<String, Any>> {
        return executeSync("DELETE", "/shares/$shareId", null, object : TypeToken<Map<String, Any>>() {})
    }

    fun clearAllShares(): ApiResponse<Map<String, Any>> {
        return executeSync("DELETE", "/shares", null, object : TypeToken<Map<String, Any>>() {})
    }

    fun getDownloadUrl(shareId: String): String {
        val token = authToken ?: ""
        return "${buildUrl("/shares/$shareId/download")}?token=$token"
    }

    // Transfers (Android → PC uploads)
    fun createTransfer(fileName: String, fileSize: Long, mimeType: String): ApiResponse<Map<String, Any>> {
        val json = gson.toJson(mapOf(
            "fileName" to fileName,
            "fileSize" to fileSize,
            "mimeType" to mimeType,
            "chunkSize" to 8 * 1024 * 1024
        ))
        val body = json.toRequestBody("application/json".toMediaType())
        return executeSync("POST", "/transfers", body, object : TypeToken<Map<String, Any>>() {})
    }

    fun uploadChunk(transferId: String, chunkIndex: Int, data: ByteArray): ApiResponse<Map<String, Any>> {
        val body = data.toRequestBody("application/octet-stream".toMediaType())
        return executeSync("PUT", "/transfers/$transferId/chunks/$chunkIndex", body, object : TypeToken<Map<String, Any>>() {})
    }

    fun getTransferStatus(transferId: String): ApiResponse<Map<String, Any>> {
        return executeSync("GET", "/transfers/$transferId/status", null, object : TypeToken<Map<String, Any>>() {})
    }

    fun finalizeTransfer(transferId: String): ApiResponse<Map<String, Any>> {
        return executeSync("POST", "/transfers/$transferId/finalize", null, object : TypeToken<Map<String, Any>>() {})
    }

    fun cancelTransfer(transferId: String): ApiResponse<Map<String, Any>> {
        return executeSync("DELETE", "/transfers/$transferId", null, object : TypeToken<Map<String, Any>>() {})
    }

    private class LoggingInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            Log.d(TAG, "Request: ${request.method} ${request.url}")
            return chain.proceed(request)
        }
    }
}