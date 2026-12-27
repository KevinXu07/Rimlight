package com.kevinxu.rimlight.data.align

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.asImageBitmap
import com.kevinxu.rimlight.align.MediaProblem
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** As large as pictures of files are shown. */
private const val PICTURE_PX = 256

/** What there is to say about a file. Everything can be missing. */
internal fun describe(context: Context, uri: Uri, isVideo: Boolean): ChosenFile {
    val name = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()?.takeUnless { it.isOnlyNumber() }
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
        val about = if (isVideo) retriever.size() else retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.let(::firstCredit)
        val picture = if (isVideo) retriever.frame(duration) else retriever.embeddedPicture?.let(::shrunk)
        ChosenFile(name, listOfNotNull(length(duration), about).joinToString(" · "), picture?.asImageBitmap(), duration)
    } catch (_: Exception) {
        // Whether it can be used shows once it is.
        ChosenFile(name, null, null, 0)
    } finally {
        retriever.release()
    }
}

/** Android's picker for videos keeps the real name to itself and gives a number instead, which tells nobody anything. */
private fun String.isOnlyNumber() = substringBeforeLast('.').all { it.isDigit() }

private fun MediaMetadataRetriever.size(): String? {
    val width = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) ?: return null
    val height = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT) ?: return null
    val isTurned = (extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0) % 180 != 0
    return if (isTurned) "$height×$width" else "$width×$height"
}

/** From a little way in, as many videos begin in the dark. */
private fun MediaMetadataRetriever.frame(durationMs: Long): Bitmap? {
    val at = (durationMs * 100).coerceAtMost(3_000_000)
    return if (Build.VERSION.SDK_INT >= 27) getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, PICTURE_PX, PICTURE_PX)
    else getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
}

private fun shrunk(bytes: ByteArray): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    var sample = 1
    while (minOf(options.outWidth, options.outHeight) / (sample * 2) >= PICTURE_PX) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** Music from games often has everybody involved in this field, each after what they did. */
private fun firstCredit(artist: String): String? =
    artist.split('/', '／', ';', '；', '、', ',', '，').firstOrNull { it.isNotBlank() }?.substringAfter('：')?.substringAfter(':')?.trim()?.take(24)?.ifEmpty { null }

private fun length(ms: Long): String? {
    if (ms <= 0) return null
    val seconds = (ms + 500) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

/** Puts what [write] does into the gallery, or nothing if that fails. */
@RequiresApi(29)
internal suspend fun saveVideo(context: Context, source: String, write: suspend (ParcelFileDescriptor) -> Unit): Uri {
    val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "${source.substringBeforeLast('.')}_$time.mp4")
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Rimlight")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: throw MediaProblem("无法在相册中创建文件")
    try {
        (resolver.openFileDescriptor(uri, "rw") ?: throw MediaProblem("无法写入相册中的文件")).use { write(it) }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Throwable) {
        runCatching { resolver.delete(uri, null, null) }
        throw e
    }
    return uri
}
