package com.kevinxu.rimlight.ui.align

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.align.Alignment.Found
import com.kevinxu.rimlight.align.Alignment.Unsure
import com.kevinxu.rimlight.align.Doubt
import com.kevinxu.rimlight.align.LOUDNESS_RATE
import com.kevinxu.rimlight.data.align.Adjustments
import com.kevinxu.rimlight.data.align.AlignState
import com.kevinxu.rimlight.data.align.AlignWork
import com.kevinxu.rimlight.data.align.Busy
import com.kevinxu.rimlight.data.align.ChosenFile
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.theme.Mai
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Music
import top.yukonga.miuix.kmp.icon.extended.Play
import kotlin.math.abs
import kotlin.math.roundToInt

/** Farthest the music can be moved by hand, in milliseconds. */
private const val FARTHEST = 500f

/** Puts clean music under a video someone has taken of the cabinet. */
@Composable
fun AlignScreen() {
    val work = LocalAppGraph.current.align ?: return SubPage("音画对齐") { item { EmptyNote("这台设备上还不能用") } }
    val state by work.state.collectAsStateWithLifecycle()
    AlignPage(state, work)
}

@Composable
private fun AlignPage(state: AlignState, work: AlignWork) {
    val pickVideo = work.rememberPicker(isVideo = true)
    val pickMusic = work.rememberPicker(isVideo = false)
    val start = work.rememberStarter()
    val files: LazyListScope.() -> Unit = {
        item(key = "files") {
            Block(Modifier.padding(top = 8.dp)) {
                FileLine(state.video, "手元视频", "机台上拍的，声音会用来对齐", MiuixIcons.Play, pickVideo)
                Tracks(state, Modifier.padding(horizontal = 18.dp))
                FileLine(state.music, "干净音乐", "同一首歌的音频文件", MiuixIcons.Music, pickMusic)
            }
        }
        if (state.result !is Found) item(key = "start") { Start(state, onAlign = { start(work::align) }, onCancel = work::cancel) }
    }
    val found = state.result as? Found
    val outcome: LazyListScope.() -> Unit = {
        if (found != null) {
            item(key = "time") { Time(found.seconds, state.adjustments, work::adjust) }
            item(key = "volumes") { Volumes(state.adjustments, work::adjust) }
            item(key = "save") { Save(state, work) { start(work::save) } }
        }
    }
    if (isWide() && found != null) {
        SubPageFrame("音画对齐") {
            Row(Modifier.fillMaxWidth().weight(1f).padding(pagePadding(BoardWidth))) {
                Column(Modifier.weight(1f).fillMaxHeight().padding(bottom = subPageBottom())) { Preview(state, work, Modifier.weight(1f)) }
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(bottom = subPageBottom())) {
                    files()
                    outcome()
                }
            }
        }
    } else {
        SubPage("音画对齐", maxWidth = FormWidth) {
            files()
            if (found != null) item(key = "preview") {
                Preview(state, work, Modifier.height(LocalWindowInfo.current.containerDpSize.height * 0.42f))
            }
            outcome()
        }
    }
}

@Composable
private fun FileLine(file: ChosenFile?, title: String, hint: String, icon: ImageVector, onPick: () -> Unit) {
    val p = Mai.palette
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onPick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val picture = file?.picture
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(p.fill), contentAlignment = Alignment.Center) {
            if (picture != null) Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = if (file == null) p.sub else p.ink)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row { FlexText(file?.name ?: title, 16.sp, p.ink, FontWeight.Medium) }
            Text(if (file == null) hint else listOfNotNull(title.takeIf { file.name != null }, file.details).joinToString(" · "), fontSize = 13.sp, color = p.sub, modifier = Modifier.padding(top = 3.dp))
        }
        InsetLabel(if (file == null) "选择" else "更换")
    }
}

/**
 * Both sounds on one scale of time, the video above and the music below. The marks are as tall as it is loud once that
 * is known, and the music moves to its place when that has been found.
 */
@Composable
private fun Tracks(state: AlignState, modifier: Modifier = Modifier) {
    val ink = Mai.palette.ink
    val color = lightColor()
    val found = state.result as? Found
    val offset by animateFloatAsState(found?.let { it.seconds.toFloat() + state.adjustments.nudge / 1000f } ?: 0f, tween(900, easing = FastOutSlowInEasing), label = "offset")
    val isFound by animateFloatAsState(if (found != null) 1f else 0f, tween(900), label = "found")
    val video = rememberTrack(state.video)
    val music = rememberTrack(state.music)
    // Needs little room as long as there is nothing to see of the sounds.
    val height by animateDpAsState(if (state.video?.loudness.isNullOrEmpty() && state.music?.loudness.isNullOrEmpty()) 28.dp else 80.dp, tween(700, easing = FastOutSlowInEasing), label = "tracks")
    Canvas(modifier.fillMaxWidth().height(height)) {
        val thin = 2.dp.toPx()
        val count = (size.width / (thin * 2)).toInt().coerceAtLeast(2)
        val step = (size.width - thin) / (count - 1)
        // Where there is no file yet, the other one says how long the scale is.
        val videoEnd = video.seconds.takeIf { it > 0 } ?: music.seconds
        val musicEnd = music.seconds.takeIf { it > 0 } ?: video.seconds
        val from = minOf(0f, offset)
        val part = (maxOf(videoEnd, offset + musicEnd) - from) / count
        val half = size.height / 2 - 1.5.dp.toPx()
        for (i in 0 until count) {
            val at = from + part * i
            val isBoth = at + part > maxOf(0f, offset) && at < minOf(videoEnd, offset + musicEnd)
            fun mark(track: Track, tall: Float, tint: Color, isAbove: Boolean) {
                val long = (half * tall).coerceAtLeast(thin)
                val alpha = if (track.isEmpty) 0.15f else if (tall == 0f) 0.12f else if (isBoth) 1f else 1f - 0.7f * isFound
                drawRoundRect(
                    tint.copy(alpha = tint.alpha * alpha),
                    topLeft = Offset(i * step, if (isAbove) half - long else size.height - half),
                    size = Size(thin, long),
                    cornerRadius = CornerRadius(thin / 2),
                )
            }
            mark(video, video.heightAt(at, part), ink, isAbove = true)
            mark(music, music.heightAt(at - offset, part), if (music.isEmpty) ink else color, isAbove = false)
        }
    }
}

/** What the scale shows of a file. [grown] goes from 0 to 1 when its loudness gets known. */
private class Track(val file: ChosenFile?, grown: State<Float>) {
    private val grown by grown
    val isEmpty get() = file == null
    val seconds = (file?.durationMs ?: 0) / 1000f

    /** From 0 to 1 for the [length] of time that begins [at] this second. Nothing before and after the sound. */
    fun heightAt(at: Float, length: Float): Float {
        if (file == null) return FLAT
        if (at + length / 2 < 0 || at + length / 2 > seconds) return 0f
        val loudness = file.loudness.ifEmpty { return FLAT }
        val first = (at * LOUDNESS_RATE).toInt().coerceIn(loudness.indices)
        val last = ((at + length) * LOUDNESS_RATE).toInt().coerceIn(first, loudness.lastIndex)
        var sum = 0f
        for (i in first..last) sum += loudness[i]
        return lerp(FLAT, 0.12f + 0.88f * sum / (last - first + 1), grown)
    }

    private companion object {
        const val FLAT = 0.45f
    }
}

@Composable
private fun rememberTrack(file: ChosenFile?): Track {
    val grown = animateFloatAsState(if (file?.loudness.isNullOrEmpty()) 0f else 1f, tween(700, easing = FastOutSlowInEasing), label = "loudness")
    return remember(file, grown) { Track(file, grown) }
}

/** The button, how far the work is, or why there is no result. */
@Composable
private fun Start(state: AlignState, onAlign: () -> Unit, onCancel: () -> Unit) {
    val p = Mai.palette
    Column(Modifier.padding(horizontal = PageMargin).padding(top = 16.dp)) {
        val busy = state.busy
        val result = state.result
        when {
            busy != null -> Working(busy, onCancel)
            state.video == null || state.music == null -> Text(
                "两个都选好以后，会找出音乐在视频里的准确位置，再合成一个声音干净的视频。画面不会重新压缩。",
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = p.sub,
            )
            result == null -> PrimaryButton("开始对齐", onAlign, Modifier.fillMaxWidth())
            result is Unsure -> {
                Text("无法可靠对齐", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = p.ink)
                Text(result.doubt.reason, fontSize = 15.sp, lineHeight = 22.sp, color = p.sub, modifier = Modifier.padding(top = 6.dp))
            }
        }
        state.problem?.let { Problem(it) }
    }
}

@Composable
private fun Problem(text: String) = Text(text, fontSize = 14.sp, lineHeight = 21.sp, color = Mai.palette.alert, modifier = Modifier.padding(top = 10.dp))

private val Doubt.reason: String
    get() = when (this) {
        Doubt.Weak -> "视频里几乎听不出这首歌。确认选的是同一首、同一个版本，或者换一段音乐更清楚的视频。"
        Doubt.Unconfirmed -> "找到一个可能的位置，但没有别的证据能佐证，所以没有采用。"
        Doubt.Ambiguous -> "有好几个位置听起来一样像，分不出是哪一个。换一段更长的视频会更容易。"
        Doubt.TooShort -> "视频和音乐重叠的部分太短了。"
        Doubt.OneMoment -> "只有很短的一小段对得上，可能是巧合。"
    }

@Composable
private fun Working(busy: Busy, onCancel: () -> Unit) {
    val p = Mai.palette
    Row(Modifier.heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(busy.label, fontSize = 15.sp, color = p.ink, modifier = Modifier.weight(1f))
                if (busy.progress != null) Num("${(busy.progress * 100).roundToInt()}%", 15.sp, color = p.sub) else Ring(18.dp)
            }
            if (busy.progress != null) Ruler(busy.progress, lightColor(), Modifier.padding(top = 10.dp), isLive = true)
        }
        SmallButton(onCancel) { Text("取消", fontSize = 14.sp, color = p.ink) }
    }
}

/** A short part of the video as it is going to sound, and which part that is. */
@Composable
private fun Preview(state: AlignState, work: AlignWork, modifier: Modifier) {
    var isPlaying by remember { mutableStateOf(false) }
    val p = Mai.palette
    Column(Modifier.padding(horizontal = PageMargin).padding(top = 18.dp)) {
        Box(
            modifier.fillMaxWidth().clip(PaneShape).background(Color.Black)
                .clickable(enabled = state.clip != null, role = Role.Button) { isPlaying = !isPlaying }
                .semantics { contentDescription = if (isPlaying) "暂停试听" else "播放试听" },
            contentAlignment = Alignment.Center,
        ) {
            val clip = state.clip
            if (clip == null) Ring(26.dp, Color.White) else {
                work.Player(clip, isPlaying, Modifier.fillMaxSize())
                if (!isPlaying) PlaySign()
            }
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("试听位置", fontSize = 14.sp, color = p.sub, modifier = Modifier.weight(1f))
            Num(timeLabel((state.clipAt * (state.video?.durationMs ?: 0)).toLong()), 15.sp, color = p.sub)
        }
        ValuePicker(state.clipAt, work::moveClip, 0f..1f, "试听位置") { timeLabel((it * (state.video?.durationMs ?: 0)).toLong()) }
    }
}

@Composable
private fun PlaySign() {
    Box(
        Modifier.size(60.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(22.dp)) {
            // Moved a little to the right, where the eye expects the middle of a triangle.
            val path = Path().apply {
                moveTo(size.width * 0.16f, 0f)
                lineTo(size.width, size.height / 2)
                lineTo(size.width * 0.16f, size.height)
                close()
            }
            drawPath(path, Color.White, style = Fill)
        }
    }
}

private fun timeLabel(ms: Long): String = "${ms / 60_000}:${(ms / 1000 % 60).toString().padStart(2, '0')}"

/** Where the music begins, which can be corrected by ear. */
@Composable
private fun Time(found: Double, adjustments: Adjustments, onChange: ((Adjustments) -> Adjustments) -> Unit) {
    val p = Mai.palette
    val seconds = found + adjustments.nudge / 1000.0
    val move = { by: Int -> onChange { it.copy(nudge = (it.nudge + by).coerceIn(-FARTHEST.toInt(), FARTHEST.toInt())) } }
    val signed = { ms: Int -> if (ms > 0) "+$ms ms" else "$ms ms" }
    Block(Modifier.padding(top = 18.dp)) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Text(if (seconds >= 0) "音乐从视频的这一秒开始" else "音乐开头裁掉的秒数", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.sub)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { RollingNum(formatDecimal(abs(seconds), 3), 42.sp, Modifier.opticalStart(42.sp), color = lightColor()) }
                SmallButton({ move(-5) }, Modifier.semantics { contentDescription = "音乐提前 5 毫秒" }) { Num("−5", 14.sp) }
                SmallButton({ move(5) }, Modifier.semantics { contentDescription = "音乐推后 5 毫秒" }) { Num("+5", 14.sp) }
            }
            ValuePicker(
                adjustments.nudge.toFloat(),
                // Finer than anyone could hear or hit. The buttons are for the rest.
                { ms -> onChange { it.copy(nudge = (ms / 5).roundToInt() * 5) } },
                -FARTHEST..FARTHEST,
                "时间微调",
                from = 0f,
            ) { signed(it.roundToInt()) }
            Row {
                Text("音乐偏早就往 +，偏晚就往 −", fontSize = 13.sp, color = p.sub, modifier = Modifier.weight(1f))
                Num(signed(adjustments.nudge), 13.sp, color = p.sub)
            }
        }
    }
}

@Composable
private fun Volumes(adjustments: Adjustments, onChange: ((Adjustments) -> Adjustments) -> Unit) {
    Block(Modifier.padding(top = PaneGap)) {
        Column(Modifier.padding(horizontal = 18.dp).padding(top = 16.dp, bottom = 8.dp)) {
            Volume("视频原声", adjustments.originalVolume) { volume -> onChange { it.copy(originalVolume = volume) } }
            Volume("音乐", adjustments.musicVolume, Modifier.padding(top = 6.dp)) { volume -> onChange { it.copy(musicVolume = volume) } }
        }
    }
}

@Composable
private fun Volume(label: String, percent: Int, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 15.sp, color = Mai.palette.ink, modifier = Modifier.weight(1f))
        Num("$percent%", 16.sp)
    }
    ValuePicker(percent.toFloat(), { onChange((it / 5).roundToInt() * 5) }, 0f..200f, "$label 音量") { "${it.roundToInt()}%" }
}

@Composable
private fun Save(state: AlignState, work: AlignWork, onSave: () -> Unit) {
    Column(Modifier.padding(horizontal = PageMargin).padding(top = 20.dp)) {
        if (!state.isSaved) {
            if (state.busy != null) Working(state.busy, work::cancel) else PrimaryButton("保存视频", onSave, Modifier.fillMaxWidth())
            state.problem?.let { Problem(it) }
            return@Column
        }
        Text("已保存到相册的 Rimlight 里", fontSize = 15.sp, color = Mai.palette.ink)
        if (state.isClipped) {
            Text(
                "两个声音加起来太响，最响的地方失真了。调低一点再保存会更好。",
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = Mai.palette.alert,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton("分享", work::share, Modifier.weight(1f))
            PrimaryButton("打开", work::open, Modifier.weight(1f))
        }
        state.problem?.let { Problem(it) }
    }
}
