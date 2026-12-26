package com.kevinxu.rimlight.ui.scores

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.local.Best50Style
import com.kevinxu.rimlight.data.model.BestOf
import com.kevinxu.rimlight.platform.PictureExporter
import com.kevinxu.rimlight.platform.rememberPictureExporter
import com.kevinxu.rimlight.ui.components.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** How long to wait for the next picture; the jackets of brand-new songs come from a slow server. */
private const val COVER_PATIENCE_MS = 20_000L

private enum class Action { Save, Share }

/** Shows the picture before it leaves the app, and saves or shares it. Opens with the best [first]. */
@Composable
fun Best50PictureScreen(first: BestOf) {
    val graph = LocalAppGraph.current
    val library by graph.songs.library.collectAsStateWithLifecycle()
    val player by graph.player.player.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    var of by rememberSaveable { mutableStateOf(first) }
    val bests = BestOf.entries.associateWith { rememberBest50(it) }
    val best = bests.getValue(of)

    SubPageFrame("${of.label} 图片") {
        val data = player?.data
        val songs = library
        if (data == null || songs == null || best == null) {
            EmptyNote("还没有成绩", message = "在主页下拉同步一次。")
            return@SubPageFrame
        }
        val style = settings.best50Style
        val date = isoDate(data.syncedAt)
        val sheets = BestOf.entries.flatMap { one -> Best50Style.entries.map { one to it } }.associateWith { rememberSheet() }
        val sheet = sheets.getValue(of to style)
        val parts = remember(best, songs) { PictureLooks + (best.old + best.new).mapNotNull { songs.byId[it.songId]?.id } }
        val exporting = rememberExporting("Rimlight-${of.label}-$date-${best.total}")

        val preview = @Composable { modifier: Modifier ->
            AnimatedContent(
                targetState = of to style,
                modifier = modifier.clearAndSetSemantics { contentDescription = "${of.label} 图片预览，${style.label}" },
                transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(260)) },
                contentAlignment = Alignment.TopCenter,
                label = "best50Style",
            ) { shown ->
                val own = sheets.getValue(shown)
                val content = bests.getValue(shown.first) ?: return@AnimatedContent
                Best50Picture(shown.second, shown.first, date, content, { songs.byId[it] }, own.layer, { own.settled += it }, Modifier.clip(RoundedCornerShape(10.dp)))
            }
        }
        val kinds = @Composable { modifier: Modifier ->
            Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BestOf.entries.forEach { one -> Choice(one.label, one == of, { of = one }, Modifier.weight(1f)) }
            }
        }
        val styles = @Composable { modifier: Modifier ->
            Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Best50Style.entries.forEach { one ->
                    Choice(one.label, one == style, { graph.settings.update { it.copy(best50Style = one) } }, Modifier.weight(1f))
                }
            }
        }
        val save = @Composable { modifier: Modifier ->
            PrimaryButton("保存到相册", { exporting.run(Action.Save, sheet, parts) }, modifier, busy = exporting.running == Action.Save)
        }
        val share = @Composable { modifier: Modifier ->
            QuietButton("分享", { exporting.run(Action.Share, sheet, parts) }, modifier, busy = exporting.running == Action.Share)
        }

        if (isWide()) {
            Row(Modifier.fillMaxWidth().weight(1f).padding(pagePadding(BoardWidth)).padding(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                preview(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = subPageBottom()))
                Column(Modifier.width(220.dp).fillMaxHeight().padding(bottom = subPageBottom()), Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
                    kinds(Modifier)
                    styles(Modifier.padding(bottom = 6.dp))
                    save(Modifier.fillMaxWidth())
                    share(Modifier.fillMaxWidth())
                }
            }
        } else {
            Row(Modifier.padding(horizontal = PageMargin).padding(top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                kinds(Modifier.weight(1f))
                styles(Modifier.weight(1f))
            }
            // All of it at once, down to the last line.
            preview(Modifier.weight(1f).fillMaxWidth().padding(horizontal = PageMargin))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 12.dp, bottom = subPageBottom() - 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                save(Modifier.weight(1f))
                share(Modifier.weight(1f))
            }
        }
    }
}

/** One picture: [layer] has it at full size, [settled] are the parts of it that no longer have to be waited for. */
@Stable
private class PictureSheet(val layer: GraphicsLayer) {
    val settled = mutableStateSetOf<Any>()

    /** With [parts] on it, or as many of them as there are once no more come in. */
    suspend fun finished(parts: Set<Any>): ImageBitmap {
        while (!settled.containsAll(parts)) {
            val before = settled.size
            withTimeoutOrNull(COVER_PATIENCE_MS) { snapshotFlow { settled.size }.first { it > before } } ?: break
        }
        delay(300) // the last jacket is still fading in
        return layer.toImageBitmap()
    }
}

@Composable
private fun rememberSheet(): PictureSheet {
    val layer = rememberGraphicsLayer()
    return remember(layer) { PictureSheet(layer) }
}

/** Hands the picture over, one at a time. */
@Stable
private class Exporting(private val name: String, private val exporter: PictureExporter, private val toaster: Toaster, private val scope: CoroutineScope) {
    var running by mutableStateOf<Action?>(null)
        private set

    fun run(action: Action, sheet: PictureSheet, parts: Set<Any>) {
        if (running != null) return
        running = action
        scope.launch {
            try {
                val picture = sheet.finished(parts)
                val missing = (parts - sheet.settled).size
                when (action) {
                    Action.Save -> toaster.show(
                        when {
                            !exporter.save(picture, name) -> "没有保存成功，请检查相册权限"
                            missing > 0 -> "已保存，但有 $missing 张图没加载出来"
                            else -> "已保存到相册"
                        },
                    )
                    Action.Share -> if (!exporter.share(picture, name)) toaster.show("图片生成失败")
                }
            } finally {
                running = null
            }
        }
    }
}

@Composable
private fun rememberExporting(name: String): Exporting {
    val exporter = rememberPictureExporter()
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    return remember(name, exporter, toaster) { Exporting(name, exporter, toaster, scope) }
}

private fun isoDate(epochMillis: Long): String =
    Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault()).date.toString()
