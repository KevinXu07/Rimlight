package com.kevinxu.rimlight.data.align

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleStartEffect
import com.kevinxu.rimlight.align.Alignment
import com.kevinxu.rimlight.align.Clip
import com.kevinxu.rimlight.align.DecodedSound
import com.kevinxu.rimlight.align.MediaProblem
import com.kevinxu.rimlight.align.Soundtrack
import com.kevinxu.rimlight.align.align
import com.kevinxu.rimlight.align.decodeSound
import com.kevinxu.rimlight.align.forAnalysis
import com.kevinxu.rimlight.align.loudness
import com.kevinxu.rimlight.align.memoryFor
import com.kevinxu.rimlight.align.writeVideo
import com.kevinxu.rimlight.platform.AndroidPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "Align"

/** How long the clip is. Enough for a few bars, and done in no time. */
private const val CLIP_US = 20_000_000L

/** Sliders give new values faster than clips can be made of them. */
private const val SETTLE_MS = 350L

actual fun createAlignWork(scope: CoroutineScope): AlignWork? = AndroidAlignWork(AndroidPlatform.context, scope)

/** How the last piece of work has ended, for those who were not looking. */
internal class Ending(val title: String, val text: String, val video: Uri? = null)

/** All changes happen on the main thread. */
internal class AndroidAlignWork(private val context: Context, private val scope: CoroutineScope) : AlignWork {
    private val _state = MutableStateFlow(AlignState())
    override val state: StateFlow<AlignState> = _state.asStateFlow()

    var ending: Ending? = null
        private set
    var isWatched = false
        private set

    private val folder = File(context.cacheDir, "align")
    private var videoUri: Uri? = null
    private var musicUri: Uri? = null
    private var saved: Uri? = null
    private var sounds: Pair<DecodedSound, DecodedSound>? = null
    private var job: Job? = null
    private var clipJob: Job? = null
    private var clips = 0

    init {
        // Whatever is left over from the last time is of no use without what was in memory.
        folder.deleteRecursively()
    }

    private fun choose(uri: Uri, isVideo: Boolean) = scope.launch(Dispatchers.Main.immediate) {
        halt()
        if (isVideo) videoUri = uri else musicUri = uri
        saved = null
        val file = withContext(Dispatchers.IO) { describe(context, uri, isVideo) }
        _state.update {
            AlignState(video = if (isVideo) file else it.video, music = if (isVideo) it.music else file)
        }
    }

    /** Stops everything, and gives back the room that the decoded sounds take up. */
    private suspend fun halt() {
        job?.cancelAndJoin()
        clipJob?.cancelAndJoin()
        sounds?.run { first.close(); second.close() }
        sounds = null
        withContext(Dispatchers.IO) { folder.deleteRecursively() }
    }

    override fun align() = work("音画对齐") {
        val video = videoUri ?: return@work null
        val music = musicUri ?: return@work null
        clipJob?.cancelAndJoin()
        _state.update { it.copy(result = null, clip = null, isSaved = false, adjustments = it.adjustments.copy(nudge = 0)) }
        val (own, added) = sounds ?: decode(video, music).also { sounds = it }
        busy("比对声音")
        // Once memory runs out in the middle of it, there is no way back.
        val free = Runtime.getRuntime().run { maxMemory() - totalMemory() + freeMemory() }
        if (free < memoryFor(own, added)) throw MediaProblem("视频太长，内存不够。剪短一些再试")
        val (heard, played) = withContext(Dispatchers.Default) { own.forAnalysis() to added.forAnalysis() }
        val (loudVideo, loudMusic) = withContext(Dispatchers.Default) { loudness(heard) to loudness(played) }
        _state.update { it.copy(video = it.video?.copy(loudness = loudVideo), music = it.music?.copy(loudness = loudMusic)) }
        val result = withContext(Dispatchers.Default) { align(heard, played) }
        _state.update { it.copy(result = result) }
        if (result is Alignment.Found) makeClip(delayMs = 0)
        when (result) {
            is Alignment.Found -> Ending("对齐好了", "回到应用试听，然后保存")
            is Alignment.Unsure -> Ending("无法可靠对齐", "回到应用看原因")
        }
    }

    private suspend fun decode(video: Uri, music: Uri): Pair<DecodedSound, DecodedSound> = coroutineScope {
        val done = FloatArray(2)
        fun report(which: Int): (Float) -> Unit = { done[which] = it; busy("读取声音", done.sum() / 2) }
        report(0)(0f)
        val own = async { decodeSound(context, video, File(folder, "video.pcm"), report(0)) }
        val added = async { decodeSound(context, music, File(folder, "music.pcm"), report(1)) }
        own.await() to added.await()
    }

    override fun save() = work("保存视频") {
        val video = videoUri ?: return@work null
        val (own, _) = sounds ?: return@work null
        val soundtrack = soundtrack() ?: return@work null
        val adjustments = state.value.adjustments
        if (Build.VERSION.SDK_INT < 29) throw MediaProblem("保存视频需要 Android 10 或更新的系统")
        busy("写入视频", 0f)
        val uri = withContext(Dispatchers.IO) {
            saveVideo(context, state.value.let { it.video?.name ?: it.music?.name } ?: "Rimlight") { file ->
                writeVideo(context, video, soundtrack, own.startUs, file.fileDescriptor) { busy("写入视频", it) }
            }
        }
        saved = uri
        _state.update {
            // Someone might have gone on trying things in the meantime.
            if (it.adjustments == adjustments) it.copy(isSaved = true, isClipped = soundtrack.peak > 1f) else it
        }
        Ending("视频保存好了", "在相册的 Rimlight 里", uri)
    }

    private fun soundtrack(): Soundtrack? {
        val (own, added) = sounds ?: return null
        val found = state.value.result as? Alignment.Found ?: return null
        return state.value.adjustments.run { Soundtrack(own, added, found.seconds + nudge / 1000.0, originalVolume / 100f, musicVolume / 100f) }
    }

    /** One thing at a time. */
    private fun work(name: String, block: suspend () -> Ending?) {
        if (job?.isActive == true) return
        ending = null
        _state.update { it.copy(busy = Busy(name), problem = null) }
        job = scope.launch(Dispatchers.Main.immediate) {
            try {
                ending = block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, name, e)
                val problem = when (e) {
                    is MediaProblem -> e.message!!
                    else -> "${name}失败（${e.message ?: e::class.java.simpleName}）"
                }
                _state.update { it.copy(problem = problem) }
                ending = Ending("${name}没有完成", problem)
            } finally {
                _state.update { it.copy(busy = null) }
            }
        }
        AlignService.start(context)
    }

    private fun busy(label: String, progress: Float? = null) = _state.update { it.copy(busy = Busy(label, progress)) }

    override fun cancel() {
        job?.cancel()
    }

    override fun adjust(change: (Adjustments) -> Adjustments) {
        _state.update { it.copy(adjustments = change(it.adjustments), isSaved = false, isClipped = false) }
        makeClip(SETTLE_MS)
    }

    override fun moveClip(to: Float) {
        _state.update { it.copy(clipAt = to) }
        makeClip(SETTLE_MS)
    }

    private fun makeClip(delayMs: Long) {
        val last = clipJob
        clipJob = scope.launch(Dispatchers.Main.immediate) {
            last?.cancelAndJoin()
            delay(delayMs)
            val video = videoUri ?: return@launch
            val own = sounds?.first ?: return@launch
            val soundtrack = soundtrack() ?: return@launch
            // Not right at the end, where there would be nothing left to play.
            val from = (state.value.clipAt * (state.value.video!!.durationMs * 1000 - CLIP_US).coerceAtLeast(0)).toLong()
            val file = File(folder, "clip${++clips}.mp4")
            try {
                withContext(Dispatchers.IO) {
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE).use {
                        writeVideo(context, video, soundtrack, own.startUs, it.fileDescriptor, Clip(from, CLIP_US))
                    }
                }
            } catch (e: Exception) {
                file.delete()
                if (e is CancellationException) throw e
                // It can still be saved, so this is not the end.
                Log.w(TAG, "clip", e)
                _state.update { it.copy(clip = null) }
                return@launch
            }
            val old = state.value.clip
            _state.update { it.copy(clip = file.path) }
            // Whoever is playing it has it open, so it only disappears once that is over.
            old?.let { File(it).delete() }
        }
    }

    override fun open() = send(Intent.ACTION_VIEW) { setDataAndType(it, "video/mp4") }

    override fun share() = send(Intent.ACTION_SEND) { setType("video/mp4").putExtra(Intent.EXTRA_STREAM, it) }

    private fun send(action: String, about: Intent.(Uri) -> Unit) {
        val intent = Intent(action).apply { about(saved ?: return) }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val shown = if (action == Intent.ACTION_SEND) Intent.createChooser(intent, null) else intent
        try {
            context.startActivity(shown.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            _state.update { it.copy(problem = "没有可以打开视频的应用") }
        }
    }

    @Composable
    override fun rememberPicker(isVideo: Boolean): () -> Unit {
        val onPicked = { uri: Uri? -> if (uri != null) choose(uri, isVideo) }
        val videos = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), onPicked)
        // The system's photo picker has no music.
        val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), onPicked)
        return remember(videos, documents) {
            {
                try {
                    if (isVideo) videos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    else documents.launch(arrayOf("audio/*", "application/ogg"))
                } catch (_: ActivityNotFoundException) {
                    _state.update { it.copy(problem = "设备上没有可以选文件的应用") }
                }
            }
        }
    }

    @Composable
    override fun rememberStarter(): (() -> Unit) -> Unit {
        LifecycleStartEffect(Unit) {
            isWatched = true
            onStopOrDispose { isWatched = false }
        }
        val next = remember { arrayOfNulls<() -> Unit>(1) }
        // Without the permission it works as well, only that nothing is to be seen of it from outside.
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { next[0]?.invoke() }
        return remember(launcher) {
            { action ->
                if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) action()
                else {
                    next[0] = action
                    launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    @Composable
    override fun Player(clip: String, isPlaying: Boolean, modifier: Modifier) = ClipPlayer(clip, isPlaying, modifier)
}
