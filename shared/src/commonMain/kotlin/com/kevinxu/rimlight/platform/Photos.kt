package com.kevinxu.rimlight.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.kevinxu.rimlight.scan.Picture

/** Where photos come from. Both return null if there is none after all. */
interface PhotoSource {
    suspend fun take(): Picture?

    suspend fun choose(): Picture?
}

/** Null where the app cannot read photos. */
@Composable
expect fun rememberPhotoSource(): PhotoSource?

expect fun Picture.toImageBitmap(): ImageBitmap
