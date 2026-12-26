package com.kevinxu.rimlight.ui.scores

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kevinxu.rimlight.data.local.Best50Style
import com.kevinxu.rimlight.data.model.Best50
import com.kevinxu.rimlight.data.model.BestOf
import com.kevinxu.rimlight.data.model.Look
import com.kevinxu.rimlight.data.model.Record
import com.kevinxu.rimlight.data.model.Song
import com.kevinxu.rimlight.resources.Res
import com.kevinxu.rimlight.resources.app_icon
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.home.PlayerHeader
import com.kevinxu.rimlight.ui.home.boardLight
import com.kevinxu.rimlight.ui.theme.Mai
import com.kevinxu.rimlight.ui.theme.OnGlow
import org.jetbrains.compose.resources.imageResource
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.roundToInt

private const val COLUMNS = 5
private val PictureWidth = 1116.dp

/** The picture comes out the same on every device: these densities, not the screen's, decide its pixels. */
private val PictureDensity = Density(2f, fontScale = 1f)

/** What the picture loads besides the jackets. */
internal val PictureLooks = setOf(Look.Board, Look.Plate, Look.Avatar)

/**
 * The best 50 as one picture, shown as large as it fits and recorded at full size into [layer].
 * [onSettled] reports each part that no longer has to be waited for: songs by their id, and the [PictureLooks].
 */
@Composable
internal fun Best50Picture(
    style: Best50Style,
    of: BestOf,
    date: String,
    best: Best50,
    song: (Int) -> Song?,
    layer: GraphicsLayer,
    onSettled: (part: Any) -> Unit,
    modifier: Modifier = Modifier,
) {
    val light = boardLight()
    Layout(
        modifier = modifier,
        content = {
            // Numbers do not count up in a picture.
            CompositionLocalProvider(LocalDensity provides PictureDensity, LocalCurtain provides Curtain(isDown = true)) {
                Box(
                    Modifier.width(PictureWidth).drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    },
                ) {
                    Backdrop(light, Modifier.matchParentSize())
                    OnGlow {
                        when (style) {
                            Best50Style.Banner -> Banner(of, date, best, song, onSettled)
                            Best50Style.Screen -> Screen(of, date, best, song, onSettled)
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val sheet = measurables.single().measure(Constraints())
        val across = constraints.maxWidth / sheet.width.toFloat()
        val scale = if (constraints.hasBoundedHeight) minOf(across, constraints.maxHeight / sheet.height.toFloat()) else across
        layout((sheet.width * scale).roundToInt(), (sheet.height * scale).roundToInt()) {
            sheet.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/** The light of the board like behind the main pages, but it reaches all the way down. */
@Composable
private fun Backdrop(light: Light, modifier: Modifier) {
    val dark = Mai.palette.dark
    val page = lerp(if (dark) Mai.palette.page else Color(0xFFF1F2F4), light.color, if (dark) 0.05f else 0.07f)
    Canvas(modifier.background(page)) {
        val glow = light.glow ?: return@Canvas
        val all = IntSize(size.width.roundToInt(), size.height.roundToInt())
        drawImage(glow, dstSize = all, alpha = 0.5f, filterQuality = FilterQuality.High)
        drawRect(Brush.verticalGradient(0f to page.copy(alpha = 0.05f), 0.45f to page.copy(alpha = 0.3f), 1f to page.copy(alpha = 0.85f)))
    }
}

/** Says where the picture comes from. */
@Composable
private fun Watermark(modifier: Modifier) {
    Row(modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
        Image(imageResource(Res.drawable.app_icon), null, Modifier.size(32.dp), filterQuality = FilterQuality.High)
        Text("Generated by Rimlight", fontSize = 19.sp, color = Mai.palette.sub, modifier = Modifier.padding(start = 11.dp))
    }
}

@Composable
private fun Date(date: String, modifier: Modifier = Modifier) = Num(date, 19.sp, modifier, color = Mai.palette.sub)

/** The records in their rows, [cell] by cell. */
@Composable
private fun Cells(records: List<Record>, gap: Dp, top: Dp, cell: @Composable (Record) -> Unit) {
    records.chunked(COLUMNS).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(top = top), horizontalArrangement = Arrangement.spacedBy(gap)) {
            repeat(COLUMNS) { column -> Box(Modifier.weight(1f)) { row.getOrNull(column)?.let { cell(it) } } }
        }
    }
}

/** The jacket, or a gray place for a song that is not in the library. */
@Composable
private fun Jacket(record: Record, song: Song?, radius: Dp, modifier: Modifier, onSettled: (Int) -> Unit) {
    if (song != null) {
        SongCover(song, modifier, radius = radius, onSettled = { onSettled(record.songId) })
    } else {
        Box(modifier.clip(RoundedCornerShape(radius)).background(Mai.palette.fill))
    }
}

/*
 * Banner: the upper screen runs into the page, and every song has its jacket for a background.
 */

/** Where the plate starts on the upper screen, so that the songs are in line with it. */
private val BannerMargin = 26.dp

@Composable
private fun Banner(of: BestOf, date: String, best: Best50, song: (Int) -> Song?, onSettled: (Any) -> Unit) {
    Box {
        PlayerHeader(
            Modifier.fillMaxWidth().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                drawContent()
                val fade = Brush.verticalGradient(0.5f to Color.Black, 0.97f to Color.Transparent, endY = size.height)
                // Past the edge, or a line of the board stays there when the picture is scaled down.
                drawRect(fade, size = size.copy(height = size.height + 4.dp.toPx()), blendMode = BlendMode.DstIn)
            },
            moving = false,
            onSettled = onSettled,
        )
        Column(Modifier.padding(horizontal = BannerMargin).padding(top = 420.dp)) {
            BannerTitle("旧版本", best.oldTotal) {
                // The upper screen has the rating of the player, which this is not.
                if (of != BestOf.All) Num("${of.label}  ${best.total}", 26.sp, Modifier.padding(end = 18.dp, bottom = 3.dp))
                Date(date, Modifier.padding(bottom = 6.dp))
            }
            Cells(best.old, gap = 12.dp, top = 12.dp) { BannerCell(it, song(it.songId), onSettled) }
            Spacer(Modifier.height(32.dp))
            BannerTitle("新版本", best.newTotal)
            Cells(best.new, gap = 12.dp, top = 12.dp) { BannerCell(it, song(it.songId), onSettled) }
            Watermark(Modifier.padding(top = 26.dp, bottom = 24.dp))
        }
    }
}

@Composable
private fun BannerTitle(title: String, total: Int, end: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink, modifier = Modifier.padding(bottom = 3.dp))
        Num("$total", 34.sp, Modifier.padding(start = 14.dp).weight(1f))
        end()
    }
}

@Composable
private fun BannerCell(record: Record, song: Song?, onSettled: (Int) -> Unit) {
    Box(Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF2A2C31))) {
        Jacket(record, song, 0.dp, Modifier.fillMaxSize(), onSettled)
        // White is to be read on any jacket.
        val shade = Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.82f), 0.6f to Color.Black.copy(alpha = 0.62f), 1f to Color.Black.copy(alpha = 0.22f))
        Box(Modifier.fillMaxSize().background(shade))
        Box(Modifier.fillMaxHeight().width(6.dp).background(Mai.tone(record.difficulty).block))
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 8.dp, top = 11.dp, bottom = 9.dp), Arrangement.SpaceBetween) {
            Row { FlexText(song?.title ?: record.title, 15.sp, Color.White, FontWeight.SemiBold) }
            Achievement(record.achievements, 23.sp, color = Color.White)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Num(formatDs(record.ds), 16.sp, color = Color.White.copy(alpha = 0.75f))
                Num("${record.rating}", 20.sp, Modifier.padding(start = 9.dp).weight(1f), color = Color.White)
                Marks(record, 25.dp)
            }
        }
    }
}

/*
 * Screen: the whole upper screen, and below it the songs on two sheets of glass.
 */

private val ScreenMargin = 36.dp

@Composable
private fun Screen(of: BestOf, date: String, best: Best50, song: (Int) -> Song?, onSettled: (Any) -> Unit) {
    Column(Modifier.padding(horizontal = ScreenMargin).padding(top = ScreenMargin)) {
        PlayerHeader(Modifier.fillMaxWidth().clip(PaneShape), moving = false, onSettled = onSettled)
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(top = 26.dp, bottom = 22.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(if (of == BestOf.All) "Rating" else of.label, fontSize = 20.sp, color = Mai.palette.sub)
                Num("${best.total}", 84.sp, Modifier.opticalStart(84.sp))
            }
            Date(date, Modifier.padding(bottom = 13.dp))
        }
        ScreenHalf("旧版本", best.oldTotal, best.old, song, onSettled)
        Spacer(Modifier.height(18.dp))
        ScreenHalf("新版本", best.newTotal, best.new, song, onSettled)
        Watermark(Modifier.padding(vertical = 26.dp))
    }
}

@Composable
private fun ScreenHalf(title: String, total: Int, records: List<Record>, song: (Int) -> Song?, onSettled: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().glass().padding(horizontal = 22.dp).padding(top = 20.dp, bottom = 26.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink, modifier = Modifier.weight(1f))
            Num("$total", 28.sp)
        }
        Cells(records, gap = 12.dp, top = 18.dp) { ScreenCell(it, song(it.songId), onSettled) }
    }
}

@Composable
private fun ScreenCell(record: Record, song: Song?, onSettled: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box {
            Jacket(record, song, 9.dp, Modifier.size(78.dp), onSettled)
            DifficultyTag(formatDs(record.ds), record.difficulty, Modifier.align(Alignment.BottomStart).padding(5.dp))
        }
        Column(Modifier.padding(start = 9.dp).weight(1f)) {
            Row { FlexText(song?.title ?: record.title, 14.sp, Mai.palette.ink, FontWeight.SemiBold) }
            Achievement(record.achievements, 17.sp, Modifier.padding(top = 4.dp, bottom = 3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Num("${record.rating}", 16.sp, Modifier.padding(end = 3.dp), color = Mai.palette.sub)
                Marks(record, 19.dp)
            }
        }
    }
}
