package com.kevinxu.rimlight.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.uikit.LocalUIViewController
import com.kevinxu.rimlight.scan.Picture
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreGraphics.kCGInterpolationHigh
import platform.Foundation.NSData
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCurrent
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UIGraphicsPopContext
import platform.UIKit.UIGraphicsPushContext
import platform.UIKit.UIImage
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIPresentationController
import platform.UIKit.UIViewController
import platform.UIKit.presentationController
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Photos with more pixels are read smaller, which still is more than enough for a page. */
private const val MOST_PIXELS = 16_000_000.0

@Composable
actual fun rememberPhotoSource(): PhotoSource? {
    val host = LocalUIViewController.current
    return remember(host) { IosPhotoSource(host) }
}

private class IosPhotoSource(private val host: UIViewController) : PhotoSource {
    /** Kept here since the pickers do not hold on to it themselves. */
    private var asked: Any? = null

    /** After a second tap, which must not take the place of the first. */
    private val isAsking: Boolean get() = host.presentedViewController != null

    override val hasCamera: Boolean
        get() = UIImagePickerController.isSourceTypeAvailable(UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera)

    override suspend fun take(): Picture? {
        if (!mayUseCamera()) throw PhotoProblem("没有相机权限，可以在系统设置里打开")
        if (isAsking) return null
        val answer = CameraAnswer()
        val camera = UIImagePickerController().apply {
            sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
            modalPresentationStyle = UIModalPresentationFullScreen
            delegate = answer
        }
        asked = answer
        host.presentViewController(camera, animated = true, completion = null)
        return answer.photo.await()?.let { withContext(Dispatchers.Default) { it.toPicture() } }
    }

    override suspend fun choose(): Picture? {
        if (isAsking) return null
        val answer = LibraryAnswer()
        val configuration = PHPickerConfiguration().apply {
            filter = PHPickerFilter.imagesFilter
            selectionLimit = 1
            preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCurrent
        }
        val library = PHPickerViewController(configuration).apply { delegate = answer }
        asked = answer
        host.presentViewController(library, animated = true, completion = null)
        library.presentationController?.delegate = answer
        val chosen = answer.photo.await() ?: return null
        val data = suspendCancellableCoroutine<NSData?> { done ->
            chosen.itemProvider.loadDataRepresentationForTypeIdentifier("public.image") { data, _ -> done.resume(data) }
        }
        return withContext(Dispatchers.Default) { checkNotNull(data?.let { UIImage.imageWithData(it) }) { "Unreadable photo" }.toPicture() }
    }

    /** Asks the first time. The camera would only show black without it. */
    private suspend fun mayUseCamera(): Boolean = when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
        AVAuthorizationStatusAuthorized -> true
        AVAuthorizationStatusNotDetermined -> suspendCancellableCoroutine { done ->
            AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { done.resume(it) }
        }
        else -> false
    }
}

private class CameraAnswer : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
    val photo = CompletableDeferred<UIImage?>()

    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        photo.complete(didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage)
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        picker.dismissViewControllerAnimated(true, completion = null)
        photo.complete(null)
    }
}

private class LibraryAnswer : NSObject(), PHPickerViewControllerDelegateProtocol, UIAdaptivePresentationControllerDelegateProtocol {
    val photo = CompletableDeferred<PHPickerResult?>()

    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        photo.complete(didFinishPicking.firstOrNull() as? PHPickerResult)
    }

    /** Swiped away. */
    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) {
        photo.complete(null)
    }
}

/** Upright, whichever way the phone was held, and in the colors the page is looked for in. */
@OptIn(ExperimentalForeignApi::class)
private fun UIImage.toPicture(): Picture {
    val (fullWidth, fullHeight) = size.useContents { width * scale to height * scale }
    val share = minOf(1.0, sqrt(MOST_PIXELS / (fullWidth * fullHeight)))
    val picture = Picture((fullWidth * share).roundToInt(), (fullHeight * share).roundToInt())
    val colors = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
    picture.pixels.usePinned { pixels ->
        val context = checkNotNull(
            CGBitmapContextCreate(
                data = pixels.addressOf(0),
                width = picture.width.toULong(),
                height = picture.height.toULong(),
                bitsPerComponent = 8u,
                bytesPerRow = picture.width.toULong() * 4u,
                space = colors,
                bitmapInfo = CGImageAlphaInfo.kCGImageAlphaNoneSkipFirst.value or kCGBitmapByteOrder32Little,
            ),
        )
        CGContextSetInterpolationQuality(context, kCGInterpolationHigh)
        // UIKit draws from the top left on, Core Graphics from the bottom left.
        CGContextTranslateCTM(context, 0.0, picture.height.toDouble())
        CGContextScaleCTM(context, 1.0, -1.0)
        UIGraphicsPushContext(context)
        drawInRect(CGRectMake(0.0, 0.0, picture.width.toDouble(), picture.height.toDouble()))
        UIGraphicsPopContext()
        CGContextRelease(context)
    }
    CGColorSpaceRelease(colors)
    return picture
}

actual fun Picture.toImageBitmap(): ImageBitmap {
    // What is above the colors may be anything, and Skia takes it for see-through.
    val bytes = ByteArray(pixels.size * 4) { ((pixels[it / 4] or (0xFF shl 24)) shr 8 * (it % 4)).toByte() }
    return Image.makeRaster(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), bytes, width * 4).toComposeImageBitmap()
}
