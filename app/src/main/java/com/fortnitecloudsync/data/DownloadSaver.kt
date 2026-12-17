package com.fortnitecloudsync.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException

/**
 * Saves downloaded files to the public Downloads/FortniteCloudSync folder so the
 * user can actually find, open, and share them (the app-private external dir is
 * hidden by the Files app on Android 11+).
 *
 * On Android 8 to 10 a public Downloads write needs WRITE_EXTERNAL_STORAGE, a
 * dangerous permission the app never asks for. A save there uses public Downloads
 * only when that permission is already granted; otherwise it writes to the app's
 * own external Download folder, which needs no permission and still shows in a
 * file manager on those versions. Android 11 and newer use MediaStore and need
 * no storage permission.
 */
object DownloadSaver {

    private const val SUBDIR = "FortniteCloudSync"

    /** The legacy permission that allows a public Downloads write on Android 8 to 10. */
    const val LEGACY_PERMISSION = Manifest.permission.WRITE_EXTERNAL_STORAGE

    /** True when a save on this phone needs the legacy storage permission first. */
    fun needsStoragePermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !hasLegacyPermission(context)

    /** Returns a friendly location string on success, e.g. "Downloads/FortniteCloudSync/<name>". */
    fun save(context: Context, filename: String, bytes: ByteArray): Result<String> = runCatching {
        val where = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, filename, bytes)
            "Downloads/$SUBDIR/$filename"
        } else {
            saveViaLegacy(context, filename, bytes)
        }
        where
    }

    private fun hasLegacyPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveViaMediaStore(context: Context, filename: String, bytes: ByteArray) {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val relativePath = Environment.DIRECTORY_DOWNLOADS + "/" + SUBDIR

        // Replace an existing same-named file so re-downloads don't pile up duplicates.
        resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
            arrayOf(filename, "$relativePath/"),
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                resolver.delete(ContentUris.withAppendedId(collection, id), null, null)
            }
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("Could not create Downloads entry")
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IllegalStateException("Could not open output stream")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun saveViaLegacy(context: Context, filename: String, bytes: ByteArray): String {
        if (hasLegacyPermission(context)) {
            try {
                val publicDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    SUBDIR
                )
                if (publicDir.mkdirs() || publicDir.isDirectory) {
                    File(publicDir, filename).writeBytes(bytes)
                    return "Downloads/$SUBDIR/$filename"
                }
            } catch (_: IOException) {
                // The public folder was refused even with the permission. Fall through
                // to the app's own Download folder, which needs no permission.
            } catch (_: SecurityException) {
                // Same fallback when the storage provider denies the write.
            }
        }
        val external = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        val appDir = File(external ?: File(context.filesDir, "Download"), SUBDIR)
        if (!appDir.mkdirs() && !appDir.isDirectory) {
            throw IOException("Could not create the Downloads folder")
        }
        File(appDir, filename).writeBytes(bytes)
        return if (external != null) {
            "Android/data/${context.packageName}/files/Download/$SUBDIR/$filename"
        } else {
            "App files/Download/$SUBDIR/$filename"
        }
    }
}
