package com.sdev.chatassistant.data

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Saves a creation into the phone's gallery (Pictures/AI Chat or Movies/AI Chat). No permission needed on Android 10+. */
object Saver {
    private val http = OkHttpClient()

    suspend fun save(context: Context, url: String, video: Boolean) = withContext(Dispatchers.IO) {
        val name = "ai_chat_${System.currentTimeMillis()}." + if (video) "mp4" else "jpg"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/AI Chat")
            }
        }
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val target = context.contentResolver.insert(collection, values) ?: error("Can't save")
        http.newCall(Request.Builder().url(url).build()).execute().use { res ->
            if (!res.isSuccessful) error("Download failed (${res.code})")
            context.contentResolver.openOutputStream(target).use { out -> res.body!!.byteStream().copyTo(out!!) }
        }
    }
}
