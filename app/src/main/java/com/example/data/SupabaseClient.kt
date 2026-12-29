package com.example.data

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class UserBackup(
    val user: User,
    val investments: List<UserInvestment>,
    val transactions: List<InvestmentTransaction>,
    val portfolioHistory: List<PortfolioHistory>,
    val supportMessages: List<SupportMessage>? = emptyList()
)

@JsonClass(generateAdapter = true)
data class AppUpdateInfo(
    val version: String,
    val fileName: String,
    val fileSize: Long,
    val base64Data: String,
    val uploadedAt: Long
)

@JsonClass(generateAdapter = true)
data class SupabaseRow(
    val key: String,
    val value: String
)

class SupabaseClient {
    private val client = OkHttpClient.Builder()
        .callTimeout(15, TimeUnit.SECONDS)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()
    private val moshi = try {
        Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    } catch (e: Throwable) {
        Moshi.Builder().build()
    }
    val backupAdapter = moshi.adapter(UserBackup::class.java)
    private val rowListAdapter = moshi.adapter<List<SupabaseRow>>(
        com.squareup.moshi.Types.newParameterizedType(List::class.java, SupabaseRow::class.java)
    )
    private val rowAdapter = moshi.adapter(SupabaseRow::class.java)

    companion object {
        const val TABLE_NAME = "zelox_cloud_sync"
    }

    suspend fun testConnection(url: String, key: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim().removeSuffix("/")
        val requestUrl = "$cleanUrl/rest/v1/$TABLE_NAME?select=key,value&limit=1"
        val request = Request.Builder()
            .url(requestUrl)
            .addHeader("apikey", key.trim())
            .addHeader("Authorization", "Bearer ${key.trim()}")
            .get()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string() ?: ""
                when {
                    response.isSuccessful -> Result.success("CONNECTED")
                    response.code == 404 -> Result.failure(Exception("TABLE_MISSING"))
                    body.contains("PGRST204") || body.contains("Could not find the 'key' column") || body.contains("Could not find the 'value' column") -> {
                        Result.failure(Exception("COLUMN_MISSING: The table 'zelox_cloud_sync' exists in Supabase, but is missing 'key' and 'value' columns. Please run the SQL setup script in Supabase SQL Editor."))
                    }
                    else -> Result.failure(Exception("HTTP Error ${response.code}: $body"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveBackup(url: String, key: String, username: String, backup: UserBackup): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim().removeSuffix("/")
        val jsonValue = backupAdapter.toJson(backup)
        val rowKey = "user_$username"
        val exists = checkRowExists(cleanUrl, key, rowKey)

        val request = if (exists) {
            val updateRow = mapOf("value" to jsonValue)
            val jsonBody = moshi.adapter(Map::class.java).toJson(updateRow)
            val requestBody = jsonBody.toRequestBody("application/json".toMediaType())
            val encodedRowKey = try { java.net.URLEncoder.encode(rowKey, "UTF-8") } catch (e: Exception) { rowKey }
            Request.Builder()
                .url("$cleanUrl/rest/v1/$TABLE_NAME?key=eq.$encodedRowKey")
                .addHeader("apikey", key.trim())
                .addHeader("Authorization", "Bearer ${key.trim()}")
                .addHeader("Content-Type", "application/json")
                .patch(requestBody)
                .build()
        } else {
            val row = SupabaseRow(key = rowKey, value = jsonValue)
            val rowsList = listOf(row)
            val requestBody = rowListAdapter.toJson(rowsList).toRequestBody("application/json".toMediaType())
            Request.Builder()
                .url("$cleanUrl/rest/v1/$TABLE_NAME")
                .addHeader("apikey", key.trim())
                .addHeader("Authorization", "Bearer ${key.trim()}")
                .addHeader("Content-Type", "application/json")
                .post(requestBody)
                .build()
        }

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful || response.code == 201 || response.code == 204) {
                    Result.success(Unit)
                } else {
                    val errBody = response.body?.string() ?: ""
                    val errMsg = if (errBody.isNotBlank()) errBody else response.message
                    Result.failure(Exception("Failed to save cloud backup (HTTP ${response.code}): $errMsg"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadBackup(url: String, key: String, username: String): Result<UserBackup?> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim().removeSuffix("/")
        val rowKey = "user_$username"
        val encodedKey = try { java.net.URLEncoder.encode(rowKey, "UTF-8") } catch (e: Exception) { rowKey }
        val requestUrl = "$cleanUrl/rest/v1/$TABLE_NAME?key=eq.$encodedKey&select=key,value"
        val request = Request.Builder()
            .url(requestUrl)
            .addHeader("apikey", key.trim())
            .addHeader("Authorization", "Bearer ${key.trim()}")
            .get()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Failed to download backup (HTTP ${response.code})"))
                }
                val bodyText = response.body?.string() ?: ""
                val rows = rowListAdapter.fromJson(bodyText) ?: emptyList()
                if (rows.isEmpty()) {
                    return@withContext Result.success(null)
                }
                val matchedRow = rows.first()
                val backup = backupAdapter.fromJson(matchedRow.value)
                Result.success(backup)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteBackup(url: String, key: String, username: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim().removeSuffix("/")
        val rowKey = "user_$username"
        val encodedKey = try { java.net.URLEncoder.encode(rowKey, "UTF-8") } catch (e: Exception) { rowKey }
        val request = Request.Builder()
            .url("$cleanUrl/rest/v1/$TABLE_NAME?key=eq.$encodedKey")
            .addHeader("apikey", key.trim())
            .addHeader("Authorization", "Bearer ${key.trim()}")
            .delete()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful || response.code == 204) {
                    Result.success(Unit)
                } else {
                    Result.failure(Exception("Failed to delete backup from cloud (HTTP ${response.code})"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadAllRows(url: String, key: String): Result<List<SupabaseRow>> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim().removeSuffix("/")
        val requestUrl = "$cleanUrl/rest/v1/$TABLE_NAME?select=key,value"
        val request = Request.Builder()
            .url(requestUrl)
            .addHeader("apikey", key.trim())
            .addHeader("Authorization", "Bearer ${key.trim()}")
            .get()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Failed to download all rows (HTTP ${response.code})"))
                }
                val bodyText = response.body?.string() ?: ""
                val rows = rowListAdapter.fromJson(bodyText) ?: emptyList()
                Result.success(rows)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteBackupByKey(url: String, key: String, rawKey: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim().removeSuffix("/")
        val encodedKey = try { java.net.URLEncoder.encode(rawKey, "UTF-8") } catch (e: Exception) { rawKey }
        val request = Request.Builder()
            .url("$cleanUrl/rest/v1/$TABLE_NAME?key=eq.$encodedKey")
            .addHeader("apikey", key.trim())
            .addHeader("Authorization", "Bearer ${key.trim()}")
            .delete()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful || response.code == 204) {
                    Result.success(Unit)
                } else {
                    Result.failure(Exception("Failed to delete row from cloud (HTTP ${response.code})"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveSharedString(url: String, key: String, identifier: String, value: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim().removeSuffix("/")
        val exists = checkRowExists(cleanUrl, key, identifier)

        val request = if (exists) {
            val updateRow = mapOf("value" to value)
            val jsonBody = moshi.adapter(Map::class.java).toJson(updateRow)
            val requestBody = jsonBody.toRequestBody("application/json".toMediaType())
            val encodedIdentifier = try { java.net.URLEncoder.encode(identifier, "UTF-8") } catch (e: Exception) { identifier }
            Request.Builder()
                .url("$cleanUrl/rest/v1/$TABLE_NAME?key=eq.$encodedIdentifier")
                .addHeader("apikey", key.trim())
                .addHeader("Authorization", "Bearer ${key.trim()}")
                .addHeader("Content-Type", "application/json")
                .patch(requestBody)
                .build()
        } else {
            val row = SupabaseRow(key = identifier, value = value)
            val rowsList = listOf(row)
            val requestBody = rowListAdapter.toJson(rowsList).toRequestBody("application/json".toMediaType())
            Request.Builder()
                .url("$cleanUrl/rest/v1/$TABLE_NAME")
                .addHeader("apikey", key.trim())
                .addHeader("Authorization", "Bearer ${key.trim()}")
                .addHeader("Content-Type", "application/json")
                .post(requestBody)
                .build()
        }

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful || response.code == 201 || response.code == 204) {
                    Result.success(Unit)
                } else {
                    val errBody = response.body?.string() ?: ""
                    val errMsg = if (errBody.isNotBlank()) errBody else response.message
                    Result.failure(Exception("Failed to save shared data (HTTP ${response.code}): $errMsg"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadSharedString(url: String, key: String, identifier: String): Result<String?> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim().removeSuffix("/")
        val encodedIdentifier = try { java.net.URLEncoder.encode(identifier, "UTF-8") } catch (e: Exception) { identifier }
        val requestUrl = "$cleanUrl/rest/v1/$TABLE_NAME?key=eq.$encodedIdentifier&select=key,value"
        val request = Request.Builder()
            .url(requestUrl)
            .addHeader("apikey", key.trim())
            .addHeader("Authorization", "Bearer ${key.trim()}")
            .get()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Failed to download shared data (HTTP ${response.code})"))
                }
                val bodyText = response.body?.string() ?: ""
                val rows = rowListAdapter.fromJson(bodyText) ?: emptyList()
                if (rows.isEmpty()) {
                    return@withContext Result.success(null)
                }
                Result.success(rows.first().value)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun checkRowExists(url: String, key: String, rowKey: String): Boolean {
        val encodedKey = try { java.net.URLEncoder.encode(rowKey, "UTF-8") } catch (e: Exception) { rowKey }
        val requestUrl = "$url/rest/v1/$TABLE_NAME?key=eq.$encodedKey&select=key"
        val request = Request.Builder()
            .url(requestUrl)
            .addHeader("apikey", key.trim())
            .addHeader("Authorization", "Bearer ${key.trim()}")
            .get()
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyText = response.body?.string() ?: ""
                    bodyText.contains(rowKey)
                } else {
                    false
                }
            }
        } catch (e: Exception) {
            false
        }
    }
}
