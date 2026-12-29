package com.prem.callarchive.data.drive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class DriveFile(val id: String, val name: String)

@Serializable
private data class DriveFileListResponse(
    val files: List<DriveFile> = emptyList(),
    val nextPageToken: String? = null
)

@Serializable
private data class DriveCreateMetadata(
    val name: String,
    val parents: List<String>
)

@Singleton
class DriveApi @Inject constructor(
    private val http: OkHttpClient
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun list(token: String): List<DriveFile> = withContext(Dispatchers.IO) {
        val result = ArrayList<DriveFile>()
        var pageToken: String? = null
        do {
            val url = buildString {
                append("https://www.googleapis.com/drive/v3/files")
                append("?spaces=appDataFolder&fields=nextPageToken,files(id,name)&pageSize=100")
                if (!pageToken.isNullOrBlank()) append("&pageToken=$pageToken")
            }
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Drive list failed: ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val parsed = json.decodeFromString<DriveFileListResponse>(body)
                result.addAll(parsed.files)
                pageToken = parsed.nextPageToken
            }
        } while (!pageToken.isNullOrBlank())
        result
    }

    suspend fun download(token: String, id: String): ByteArray = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$id?alt=media")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Drive download failed: ${resp.code}")
            resp.body?.bytes() ?: ByteArray(0)
        }
    }

    suspend fun create(token: String, name: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val metaJson = json.encodeToString(
            DriveCreateMetadata.serializer(),
            DriveCreateMetadata(name = name, parents = listOf("appDataFolder"))
        )
        val body = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metaJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addPart(bytes.toRequestBody("application/gzip".toMediaType()))
            .build()
        val req = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name")
            .header("Authorization", "Bearer $token")
            .post(body)
            .build()
        http.newCall(req).execute().use { resp ->
            val respText = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                android.util.Log.e("DriveApi", "create failed ${resp.code}: $respText")
                throw IOException("Drive create failed: ${resp.code} $respText")
            }
            val created = json.decodeFromString<DriveFile>(respText)
            created.id
        }
    }

    suspend fun update(token: String, id: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media")
            .header("Authorization", "Bearer $token")
            .patch(bytes.toRequestBody("application/gzip".toMediaType()))
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Drive update failed: ${resp.code}")
        }
    }
}
