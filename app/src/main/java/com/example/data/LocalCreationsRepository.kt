package com.example.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.model.CreationItem
import com.google.firebase.Timestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

class LocalCreationsRepository(private val context: Context) {
    private val mediaDir: File by lazy {
        File(context.filesDir, "janu_creations").apply { mkdirs() }
    }
    private val guestIndexFile: File by lazy {
        File(mediaDir, "guest_creations.json")
    }

    private val _guestCreations = MutableStateFlow<List<CreationItem>>(emptyList())

    init {
        _guestCreations.value = loadGuestCreationsFromDisk()
    }

    fun observeGuestCreations(): Flow<List<CreationItem>> = _guestCreations.asStateFlow()

    fun getMediaFile(fileName: String): File? {
        if (fileName.isBlank()) return null
        val file = File(mediaDir, fileName)
        return if (file.exists()) file else null
    }

    fun getShareUri(fileName: String): Uri? {
        val file = getMediaFile(fileName) ?: return null
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    suspend fun saveBitmapToLocalFile(bitmap: Bitmap, prefix: String): String =
        withContext(Dispatchers.IO) {
            val fileName = "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.png"
            val outFile = File(mediaDir, fileName)
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            fileName
        }

    suspend fun copyVideoToLocalFile(sourceMp4: File, prefix: String = "video"): String =
        withContext(Dispatchers.IO) {
            val fileName = "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.mp4"
            val outFile = File(mediaDir, fileName)
            sourceMp4.copyTo(outFile, overwrite = true)
            fileName
        }

    suspend fun exportImageToGallery(bitmap: Bitmap, displayName: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = displayName.replace(Regex("[^a-zA-Z0-9_\\- ]"), "").ifBlank { "JanuDesign" }
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "${safeName}_${System.currentTimeMillis()}.png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/JanuAIStudio")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Unable to create MediaStore image entry")
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } ?: error("Unable to open MediaStore output stream")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                uri
            }
        }

    suspend fun exportVideoToGallery(videoFile: File, displayName: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = displayName.replace(Regex("[^a-zA-Z0-9_\\- ]"), "").ifBlank { "JanuVideoAd" }
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "${safeName}_${System.currentTimeMillis()}.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/JanuAIStudio")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Unable to create MediaStore video entry")
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(videoFile).use { input ->
                        input.copyTo(out)
                    }
                } ?: error("Unable to open MediaStore video stream")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                uri
            }
        }

    suspend fun saveGuestCreation(item: CreationItem): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val id = item.id.ifBlank { "local_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}" }
            val now = Timestamp.now()
            val saved = item.copy(id = id, userId = "guest", createdAt = now, updatedAt = now)
            val updated = listOf(saved) + _guestCreations.value.filterNot { it.id == id }
            persistGuestCreations(updated)
            _guestCreations.value = updated
            id
        }
    }

    suspend fun renameGuestCreation(creationId: String, newTitle: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val updated = _guestCreations.value.map {
                    if (it.id == creationId) it.copy(title = newTitle, updatedAt = Timestamp.now()) else it
                }
                persistGuestCreations(updated)
                _guestCreations.value = updated
            }
        }

    suspend fun deleteGuestCreation(creationId: String, localFileName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                deleteMediaFile(localFileName)
                val updated = _guestCreations.value.filterNot { it.id == creationId }
                persistGuestCreations(updated)
                _guestCreations.value = updated
            }
        }

    fun deleteMediaFile(localFileName: String) {
        if (localFileName.isNotBlank()) {
            File(mediaDir, localFileName).delete()
        }
    }

    private fun loadGuestCreationsFromDisk(): List<CreationItem> {
        if (!guestIndexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(guestIndexFile.readText())
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val millis = obj.optLong("createdAtMillis", System.currentTimeMillis())
                val ts = Timestamp(millis / 1000, ((millis % 1000) * 1_000_000).toInt())
                CreationItem(
                    id = obj.optString("id"),
                    userId = "guest",
                    title = obj.optString("title"),
                    category = obj.optString("category", "POSTER"),
                    businessName = obj.optString("businessName"),
                    description = obj.optString("description"),
                    promptUsed = obj.optString("promptUsed"),
                    language = obj.optString("language", "en"),
                    aspectRatio = obj.optString("aspectRatio", "3:4"),
                    localFileName = obj.optString("localFileName"),
                    textContent = obj.optString("textContent"),
                    hasMedia = obj.optBoolean("hasMedia", false),
                    createdAt = ts,
                    updatedAt = ts
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistGuestCreations(items: List<CreationItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("category", item.category)
                    put("businessName", item.businessName)
                    put("description", item.description)
                    put("promptUsed", item.promptUsed)
                    put("language", item.language)
                    put("aspectRatio", item.aspectRatio)
                    put("localFileName", item.localFileName)
                    put("textContent", item.textContent)
                    put("hasMedia", item.hasMedia)
                    put("createdAtMillis", (item.createdAt ?: Timestamp.now()).toDate().time)
                }
            )
        }
        guestIndexFile.writeText(arr.toString())
    }
}
