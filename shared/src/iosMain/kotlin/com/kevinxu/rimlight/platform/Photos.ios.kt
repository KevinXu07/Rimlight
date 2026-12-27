package com.kevinxu.rimlight.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.kevinxu.rimlight.scan.Picture
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

@Composable
actual fun rememberPhotoSource(): PhotoSource? = null

actual fun Picture.toImageBitmap(): ImageBitmap {
    val bytes = ByteArray(pixels.size * 4) { (pixels[it / 4] shr 8 * (it % 4)).toByte() }
    return Image.makeRaster(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), bytes, width * 4).toComposeImageBitmap()
}
