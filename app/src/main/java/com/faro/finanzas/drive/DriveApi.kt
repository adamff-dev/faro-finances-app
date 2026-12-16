package com.faro.finanzas.drive

import com.faro.finanzas.backup.BackupCodec
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

data class DriveFile(
    val id: String,
    val name: String,
    val modifiedTime: String?,
    val size: Long?,
)

data class DownloadedBackup(
    val bytes: ByteArray,
    val modifiedTime: String?,
    val size: Long?,
)

/** Builds RFC 2387 multipart/related bodies used by Drive's multipart upload endpoint. */
object DriveMultipart {
    fun build(
        metadataJson: String,
        mediaBytes: ByteArray,
        boundary: String = "faro_${UUID.randomUUID()}",
    ): Pair<String, ByteArray> {
        val header = "--$boundary\r\n" +
            "Content-Type: application/json; charset=UTF-8\r\n\r\n" +
            metadataJson +
            "\r\n--$boundary\r\n" +
            "Content-Type: application/json; charset=UTF-8\r\n\r\n"
        val footer = "\r\n--$boundary--\r\n"
        val output = ByteArrayOutputStream(header.length + mediaBytes.size + footer.length)
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(mediaBytes)
        output.write(footer.toByteArray(Charsets.UTF_8))
        return boundary to output.toByteArray()
    }
}

/** Tiny Google Drive v3 REST client (only the endpoints Faro needs). */
class DriveApi(
    private val http: OkHttpClient = defaultClient(),
    private val filesUrl: HttpUrl = "https://www.googleapis.com/drive/v3/files".toHttpUrl(),
    private val uploadUrl: HttpUrl = "https://www.googleapis.com/upload/drive/v3/files".toHttpUrl(),
    private val userInfoUrl: HttpUrl = "https://www.googleapis.com/oauth2/v3/userinfo".toHttpUrl(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Serializable
    private data class FileDto(
        val id: String = "",
        val name: String = "",
        val modifiedTime: String? = null,
        val size: String? = null,
    )

    @Serializable
    private data class FileListDto(val files: List<FileDto> = emptyList())

    suspend fun findBackupFile(token: String): DriveFile? = withContext(Dispatchers.IO) {
        findBackupFileBlocking(token)
    }

    suspend fun uploadBackup(token: String, bytes: ByteArray): DriveFile = withContext(Dispatchers.IO) {
        val existing = findBackupFileBlocking(token)
        if (existing != null) {
            try {
                uploadBlocking(token, existing, bytes)
            } catch (e: DriveApiException) {
                if (e.httpCode == 404) uploadBlocking(token, null, bytes) else throw e
            }
        } else {
            uploadBlocking(token, null, bytes)
        }
    }

    suspend fun downloadLatestBackup(token: String): DownloadedBackup? = withContext(Dispatchers.IO) {
        val file = findBackupFileBlocking(token) ?: return@withContext null
        val url = filesUrl.newBuilder()
            .addPathSegment(file.id)
            .addQueryParameter("alt", "media")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw errorFrom(response)
            val body = response.body ?: throw DriveApiException(500, "Google Drive devolvió una respuesta vacía.")
            val bytes = readLimited(body.byteStream())
            DownloadedBackup(bytes = bytes, modifiedTime = file.modifiedTime, size = file.size)
        }
    }

    suspend fun fetchEmail(token: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(userInfoUrl)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .get()
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val text = response.body?.string().orEmpty()
                json.parseToJsonElement(text).jsonObject["email"]?.jsonPrimitive?.contentOrNull
            }
        }.getOrNull()
    }

    private fun findBackupFileBlocking(token: String): DriveFile? {
        val url = filesUrl.newBuilder()
            .addQueryParameter("q", "name = '$BACKUP_FILE_NAME' and trashed = false")
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("fields", "files(id,name,modifiedTime,size)")
            .addQueryParameter("orderBy", "modifiedTime desc")
            .addQueryParameter("pageSize", "10")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .get()
            .build()
        val bodyText = executeJson(request)
        val list = try {
            json.decodeFromString<FileListDto>(bodyText)
        } catch (e: Exception) {
            throw DriveApiException(500, "Google Drive devolvió una respuesta inesperada.")
        }
        return list.files.firstOrNull()?.toDriveFile()
    }

    private fun uploadBlocking(token: String, existing: DriveFile?, bytes: ByteArray): DriveFile {
        val metadata = buildJsonObject {
            put("name", BACKUP_FILE_NAME)
            if (existing == null) {
                put("mimeType", "application/json")
            }
        }
        val (boundary, body) = DriveMultipart.build(json.encodeToString(JsonObject.serializer(), metadata), bytes)
        val urlBuilder = uploadUrl.newBuilder()
            .addQueryParameter("uploadType", "multipart")
            .addQueryParameter("fields", "id,name,modifiedTime,size")
        if (existing != null) urlBuilder.addPathSegment(existing.id)
        val mediaType = "multipart/related; boundary=$boundary".toMediaType()
        val requestBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
        if (existing != null) {
            requestBuilder.patch(body.toRequestBody(mediaType))
        } else {
            requestBuilder.post(body.toRequestBody(mediaType))
        }
        val bodyText = executeJson(requestBuilder.build())
        val file = try {
            json.decodeFromString<FileDto>(bodyText)
        } catch (e: Exception) {
            throw DriveApiException(500, "Google Drive devolvió una respuesta inesperada.")
        }
        if (file.id.isBlank()) throw DriveApiException(500, "Google Drive no devolvió el archivo creado.")
        return file.toDriveFile()
    }

    private fun executeJson(request: Request): String {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw errorFrom(response)
            return response.body?.string().orEmpty()
        }
    }

    private fun errorFrom(response: Response): IOException {
        val code = response.code
        val bodyText = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
        if (code == 401) return DriveUnauthorizedException()
        val message = runCatching {
            json.parseToJsonElement(bodyText).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        return DriveApiException(code, message ?: "Error de Google Drive ($code).")
    }

    private fun readLimited(stream: java.io.InputStream): ByteArray {
        stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > BackupCodec.MAX_BACKUP_BYTES) {
                    throw DriveApiException(413, "La copia en Google Drive es demasiado grande.")
                }
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }
    }

    private fun FileDto.toDriveFile(): DriveFile = DriveFile(
        id = id,
        name = name,
        modifiedTime = modifiedTime,
        size = size?.toLongOrNull(),
    )

    companion object {
        const val BACKUP_FILE_NAME = "Faro-backup.json"

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .writeTimeout(40, TimeUnit.SECONDS)
            .build()
    }
}
