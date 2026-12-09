package com.example.studio

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Zero-permission poster persistence, MediaStore gallery export, and Share Intent helper.
 * Never requires READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE, or READ_MEDIA_IMAGES.
 */
object PosterExportHelper {

    private const val POSTER_DIR = "charmyar_media/posters"
    private const val MAX_CACHED_POSTERS = 12

    fun getPostersDir(context: Context): File {
        val dir = File(context.filesDir, POSTER_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * Saves a bitmap to app-private internal storage and prunes old poster files.
     */
    fun savePosterToInternalFile(
        context: Context,
        bitmap: Bitmap,
        filePrefix: String = "poster"
    ): File {
        val dir = getPostersDir(context)
        val file = File(dir, "${filePrefix}_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            out.flush()
        }
        pruneOldPosters(dir)
        return file
    }

    /**
     * Exports a bitmap to the system gallery via MediaStore (API 29+) without any storage permission.
     * On API 24-28 falls back to app-private storage + Share Intent recommendation.
     */
    fun exportToGalleryMediaStore(
        context: Context,
        bitmap: Bitmap,
        displayNamePrefix: String = "CharmYar_Poster"
    ): Result<String> {
        return runCatching {
            val fileName = "${displayNamePrefix}_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CharmYar")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("خطا در ایجاد فایل در گالری")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 96, out)) {
                            error("خطا در فشرده‌سازی تصویر پوستر")
                        }
                        out.flush()
                    } ?: error("دسترسی به جریان خروجی گالری ممکن نشد")
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    throw e
                }
                "پوستر در گالری (Pictures/CharmYar/$fileName) ذخیره شد."
            } else {
                val internalFile = savePosterToInternalFile(context, bitmap, displayNamePrefix)
                "پوستر در حافظه داخلی ذخیره شد (${internalFile.name}). برای انتقال به گالری از دکمه اشتراک‌گذاری استفاده کنید."
            }
        }
    }

    /**
     * Shares a poster bitmap via Android Share Sheet using FileProvider (zero permissions).
     */
    fun sharePosterBitmap(
        context: Context,
        bitmap: Bitmap,
        caption: String = ""
    ): Result<Unit> {
        return runCatching {
            val file = savePosterToInternalFile(context, bitmap, "share_poster")
            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, file)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, contentUri)
                if (caption.isNotBlank()) {
                    putExtra(Intent.EXTRA_TEXT, caption)
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "اشتراک‌گذاری پوستر چرم‌یار").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    /**
     * Decodes a picked photo Uri (from zero-permission Android Photo Picker) downsampled safely.
     */
    fun decodeBitmapFromUri(context: Context, uri: Uri, maxDimPx: Int = 1400): Bitmap? {
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            var inSampleSize = 1
            val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
            while (maxSide / inSampleSize > maxDimPx) {
                inSampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        }.getOrNull()
    }

    private fun pruneOldPosters(dir: File) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        if (files.size > MAX_CACHED_POSTERS) {
            files.drop(MAX_CACHED_POSTERS).forEach { it.delete() }
        }
    }
}
