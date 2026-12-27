package com.kevinxu.rimlight.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.kevinxu.rimlight.scan.Picture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Photos with more pixels are read at half their size, which still is more than enough for a page. */
private const val MOST_PIXELS = 16_000_000

@Composable
actual fun rememberPhotoSource(): PhotoSource? {
    val context = LocalContext.current.applicationContext
    val answer = remember { arrayOfNulls<CompletableDeferred<Uri?>>(1) }
    val file = remember { File(context.cacheDir, "photos/page.jpg") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { isTaken ->
        answer[0]?.complete(if (isTaken) Uri.fromFile(file) else null)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { answer[0]?.complete(it) }
    return remember(camera, gallery) {
        object : PhotoSource {
            override suspend fun take(): Picture? {
                withContext(Dispatchers.IO) { file.parentFile?.mkdirs() }
                return try {
                    ask { camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", file)) }
                } finally {
                    // It is of no use to anyone afterwards.
                    withContext(Dispatchers.IO) { file.delete() }
                }
            }

            override suspend fun choose(): Picture? = ask { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

            private suspend fun ask(launch: () -> Unit): Picture? {
                val photo = CompletableDeferred<Uri?>()
                answer[0] = photo
                try {
                    launch()
                } catch (_: ActivityNotFoundException) {
                    return null
                }
                return photo.await()?.let { withContext(Dispatchers.IO) { read(context, it) } }
            }
        }
    }
}

/** Upright, whichever way the phone was held. */
private fun read(context: Context, uri: Uri): Picture? {
    fun <T> open(use: (java.io.InputStream) -> T): T? = context.contentResolver.openInputStream(uri)?.use(use)
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth <= 0) return null
    var sample = 1
    while (options.outWidth.toLong() / sample * (options.outHeight / sample) > MOST_PIXELS) sample *= 2
    val bitmap = open {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        })
    } ?: return null
    val orientation = runCatching {
        open { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

    val width = bitmap.width
    val height = bitmap.height
    val isTurned = orientation >= ExifInterface.ORIENTATION_TRANSPOSE
    val picture = if (isTurned) Picture(height, width) else Picture(width, height)
    val row = IntArray(width)
    for (y in 0 until height) {
        bitmap.getPixels(row, 0, width, 0, y, width, 1)
        // Where the row begins in the picture, and how far apart its pixels are there.
        val (start, step) = when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> (y + 1) * width - 1 to -1
            ExifInterface.ORIENTATION_ROTATE_180 -> (height - y) * width - 1 to -1
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> (height - 1 - y) * width to 1
            ExifInterface.ORIENTATION_TRANSPOSE -> y to height
            ExifInterface.ORIENTATION_ROTATE_90 -> height - 1 - y to height
            ExifInterface.ORIENTATION_TRANSVERSE -> width * height - 1 - y to -height
            ExifInterface.ORIENTATION_ROTATE_270 -> (width - 1) * height + y to -height
            else -> y * width to 1
        }
        for (x in 0 until width) picture.pixels[start + x * step] = row[x]
    }
    bitmap.recycle()
    return picture
}

actual fun Picture.toImageBitmap(): ImageBitmap =
    Bitmap.createBitmap(IntArray(pixels.size) { pixels[it] or (0xFF shl 24) }, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
