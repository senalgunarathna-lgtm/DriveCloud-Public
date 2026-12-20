package com.drivecloud.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Room for a few screens of thumbnails. Too little, and scrolling back fetches and decodes everything again
private val previewCache = object : LruCache<String, Bitmap>(
    (Runtime.getRuntime().maxMemory() / 1024 / 5).toInt().coerceIn(24 * 1024, 96 * 1024)
) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
}

private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "dng")
private val videoExtensions = setOf("mp4", "mov", "m4v", "mkv", "avi")

fun isPdf(name: String): Boolean = name.endsWith(".pdf", ignoreCase = true)

fun isImage(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in imageExtensions

fun isVideo(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in videoExtensions

fun previewCacheKb(): Int = previewCache.size()

fun clearPreviewCache() = previewCache.evictAll()

/** Turns a photo the way the camera held it, using the rotation tag stored in the file. */
internal fun upright(bitmap: Bitmap, bytes: ByteArray): Bitmap {
    val orientation = runCatching {
        ExifInterface(ByteArrayInputStream(bytes))
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val degrees = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> return bitmap
    }
    val matrix = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

@Composable
fun rememberRemoteImage(
    key: String,
    sample: Int = 1,
    load: suspend () -> ByteArray?
): ImageBitmap? {
    var bitmap by remember(key) { mutableStateOf<ImageBitmap?>(previewCache.get(key)?.asImageBitmap()) }

    LaunchedEffect(key) {
        if (bitmap == null) {
            // The picture, and whether trying again could help: a dropped connection can, but a
            // file with no picture to show (the computer answered, with nothing) never will
            suspend fun fetch(): Pair<Bitmap?, Boolean> = withContext(Dispatchers.IO) {
                previewCache.get(key)?.let { return@withContext it to false }
                val bytes = load() ?: return@withContext null to true
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    ?.let { upright(it, bytes) }
                if (picture != null) previewCache.put(key, picture)
                picture to false
            }
            for (wait in longArrayOf(0, 1_500, 5_000)) {
                kotlinx.coroutines.delay(wait)
                val (picture, retry) = fetch()
                bitmap = picture?.asImageBitmap()
                if (bitmap != null || !retry) break
            }
        }
    }
    return bitmap
}