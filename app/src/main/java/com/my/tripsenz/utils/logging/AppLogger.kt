package com.my.tripsenz.utils.logging

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.*

object AppLogger {

    private const val LOG_TAG = "Tripsenz"
    private const val LOG_FILE_NAME = "tripsenz_logs.txt"

    fun log(context: Context, message: String) {
        Log.d(LOG_TAG, message)

        try {
            val resolver = context.contentResolver

            // Query if file already exists in Downloads
            val existingFileUri = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME}=?",
                arrayOf(LOG_FILE_NAME),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID))
                    MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY).buildUpon()
                        .appendPath(id.toString()).build()
                } else null
            }

            val fileUri = existingFileUri ?: run {
                // Create new file in Downloads if not exists
                val contentValues = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, LOG_FILE_NAME)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, "Download/")
                }

                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
            }

            if (fileUri == null) {
                Log.e(LOG_TAG, "Unable to create log file")
                return
            }

            val timestamp =
                SimpleDateFormat("dd-MM-yyyy HH:mm:ss", Locale.getDefault()).format(Date())

            resolver.openOutputStream(fileUri, "wa")?.use { outputStream ->
                outputStream.write("$timestamp : $message\n".toByteArray())
            }

        } catch (e: Exception) {
            Log.e(LOG_TAG, "File Logging Error: ${e.message}")
        }
    }
}
