package com.kevinxu.rimlight.ui.tools

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kevinxu.rimlight.data.model.Chart
import com.kevinxu.rimlight.data.model.Difficulty
import com.kevinxu.rimlight.data.model.GameVersion
import com.kevinxu.rimlight.data.model.Goal
import com.kevinxu.rimlight.data.model.LevelLabels
import com.kevinxu.rimlight.data.model.PickSource
import com.kevinxu.rimlight.data.model.PlateSet
import com.kevinxu.rimlight.data.model.Record
import com.kevinxu.rimlight.data.model.Song
import com.kevinxu.rimlight.data.local.AppSettings
import com.kevinxu.rimlight.data.repository.PlayerState
import com.kevinxu.rimlight.data.repository.SongLibrary
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.theme.Mai
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import top.yukonga.miuix.kmp.basic.Text

/** One chart of a progress grid. */
@Immutable
data class ProgressEntry(val song: Song, val chart: Chart, val record: Record?)

/** What the progress pages stamp on a jacket. [scale] is the width of the stamp relative to the jacket. */
enum class ProgressMark(val label: String, internal val scale: Float) {
    Grade("评级", 0.94f),
    Combo("FC / AP", 0.52f),
    Sync("FS / FDX", 0.52f),
    ;

    /** Null when there is nothing to stamp: no record, or a record without this achievement. */
    internal fun iconOf(record: Record?): DrawableResource? = when (this) {
        Grade -> record?.rank?.icon
        Combo -> record?.comboIcon
        Sync -> record?.syncIcon
    }
}

/** Versions shown on the version progress page: the last ones picked, or the newest with songs. */
fun selectedPlates(settings: AppSettings, library: SongLibrary?): PlateSet {
    PlateSet.of(settings.lastVersionQuery)?.let { return it }
    val present = library?.songs.orEmpty().mapTo(mutableSetOf()) { it.version }
    return PlateSet.of(GameVersion.entries.lastOrNull { it.title in present } ?: GameVersion.entries.last())
}

fun selectedLevel(settings: AppSettings): String = settings.lastLevelQuery.takeIf { it in LevelLabels } ?: "13+"

fun versionEntries(library: SongLibrary?, player: PlayerState?, versions: List<GameVersion>, difficulty: Difficulty): List<ProgressEntry> =
    library?.songs.orEmpty()
        .filter { !it.isUtage && GameVersion.of(it.version) in versions }
        .mapNotNull { song -> song.chart(difficulty)?.let { ProgressEntry(song, it, player?.record(song.id, it.index)) } }
        .sortedByDescending { it.chart.ds }

/** All the charts that count for the plates of [set]. */
fun plateEntries(library: SongLibrary?, player: PlayerState?, set: PlateSet): List<ProgressEntry> =
    library?.songs.orEmpty()
        .filter { GameVersion.of(it.version) in set.versions }
        .flatMap { song ->
            song.charts.filter { set.isCounted(song, it) }.map { ProgressEntry(song, it, player?.record(song.id, it.index)) }
        }

fun levelEntries(library: SongLibrary?, player: PlayerState?, level: String): List<ProgressEntry> =
    library?.songs.orEmpty()
        .filter { !it.isUtage }
        .flatMap { song ->
            song.charts.filter { it.level == level }.map { ProgressEntry(song, it, player?.record(song.id, it.index)) }
        }
        .sortedByDescending { it.chart.ds }

/** All the charts [PickSource.goal] is about, met or not. */
internal fun PickSource.entries(library: SongLibrary?, player: PlayerState?): List<ProgressEntry> = when (this) {
    is PickSource.OfPlate -> plateEntries(library, player, set).filter { it.chart.difficulty == difficulty }
    is PickSource.OfLevel -> levelEntries(library, player, level)
}

/** How many of [entries] are played and how many have each of the results that matter. */
@Composable
fun Milestones(entries: List<ProgressEntry>, onOpen: (Goal) -> Unit) {
    val total = entries.size
    val goals = remember(entries) { LEVEL_GOALS.map { goal -> goal to entries.count { goal.isMetBy(it.record) } } }
    Block(Modifier.padding(top = 14.dp)) {
        if (isWide()) {
            Row(Modifier.fillMaxWidth().padding(PaneMargin), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                goals.forEach { (goal, count) ->
                    Column(Modifier.weight(1f).clickableNoRipple { onOpen(goal) }) {
                        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            MilestoneName(goal, Modifier.weight(1f))
                            MilestoneCount(count, total)
                        }
                        MilestoneGauge(count, total)
                    }
                }
            }
        } else {
            Column(Modifier.padding(vertical = 8.dp)) {
                goals.forEach { (goal, count) ->
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(goal) }.height(40.dp).padding(horizontal = PaneMargin),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MilestoneName(goal, Modifier.width(56.dp))
                        MilestoneGauge(count, total, Modifier.weight(1f))
                        Box(Modifier.width(88.dp).padding(end = 8.dp), contentAlignment = Alignment.CenterEnd) { MilestoneCount(count, total) }
                        Chevron()
                    }
                }
            }
        }
    }
}

private val LEVEL_GOALS = listOf(Goal.Played, Goal.Sss, Goal.FullCombo, Goal.AllPerfect, Goal.FullSyncDx)

@Composable
private fun MilestoneName(goal: Goal, modifier: Modifier) {
    Text(goal.requirement, fontSize = 15.sp, color = Mai.palette.ink, maxLines = 1, modifier = modifier)
}

/** [count] out of [total]. */
@Composable
internal fun MilestoneCount(count: Int, total: Int) {
    Row(Modifier.shrinkToFit(), verticalAlignment = Alignment.CenterVertically) {
        Num("$count", 17.sp)
        Num(" / $total", 13.sp, color = Mai.palette.sub)
    }
}

@Composable
private fun MilestoneGauge(count: Int, total: Int, modifier: Modifier = Modifier) {
    Gauge(if (total == 0) 0f else count / total.toFloat(), Mai.palette.ink, modifier)
}

private val TileGap = 5.dp

/** Jackets in one row of a progress grid: five on a phone, and more where they would get larger than that. */
@Composable
fun tileColumns(): Int = ((pageWidth() - PageMargin * 2 + TileGap) / (84.dp + TileGap)).toInt().coerceAtLeast(5)

/** Adds a titled group of jackets, each stamped with what [mark] says about its record. */
fun LazyListScope.progressGroup(
    key: String,
    title: String,
    entries: List<ProgressEntry>,
    columns: Int,
    mark: ProgressMark,
    onOpen: (ProgressEntry) -> Unit,
) {
    item(key = "$key-title", contentType = "title") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 24.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Num(title, 24.sp, Modifier.weight(1f))
            Num("${entries.count { mark.iconOf(it.record) != null }} / ${entries.size}", 14.sp, color = Mai.palette.sub)
        }
    }
    entries.chunked(columns).forEachIndexed { rowIndex, row ->
        item(key = "$key-$rowIndex", contentType = "row") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(bottom = TileGap),
                horizontalArrangement = Arrangement.spacedBy(TileGap),
            ) {
                row.forEach { entry -> ProgressTile(entry, mark, Modifier.weight(1f)) { onOpen(entry) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Switches what is stamped on the jackets. */
@Composable
fun MarkPicker(selected: ProgressMark, modifier: Modifier = Modifier, onSelect: (ProgressMark) -> Unit) {
    Row(
        modifier.widthIn(max = 400.dp).fillMaxWidth().padding(horizontal = PageMargin),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ProgressMark.entries.forEach { mark -> Choice(mark.label, mark == selected, { onSelect(mark) }, Modifier.weight(1f)) }
    }
}

/** Jacket framed in its difficulty color. One that has the mark is shaded under it; the bright ones are left to do. */
@Composable
private fun ProgressTile(entry: ProgressEntry, mark: ProgressMark, modifier: Modifier, onClick: () -> Unit) {
    val record = entry.record
    val icon = mark.iconOf(record)
    val shade by animateFloatAsState(if (icon != null) 0.45f else 0f, tween(220), label = "tileShade")
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier.aspectRatio(1f).clickableNoRipple(onClick).clearAndSetSemantics {
            val result = record?.let { listOfNotNull(it.rank.label, it.comboLabel, it.syncLabel).joinToString(" ") }
            contentDescription = "${entry.song.title} ${entry.chart.difficulty.label} ${result ?: "未游玩"}"
        },
        contentAlignment = Alignment.Center,
    ) {
        SongCover(entry.song, Modifier.fillMaxSize(), radius = 6.dp)
        Box(
            Modifier.fillMaxSize()
                .drawBehind { drawOutline(shape.createOutline(size, layoutDirection, this), Color.Black, alpha = shade) }
                .border(2.dp, Mai.tone(entry.chart.difficulty).block, shape),
        )
        AnimatedContent(
            targetState = icon,
            transitionSpec = { (fadeIn(tween(200)) + scaleIn(tween(240), initialScale = 1.35f)) togetherWith fadeOut(tween(120)) },
            contentAlignment = Alignment.Center,
            label = "tileMark",
        ) { shown ->
            if (shown != null) Image(painterResource(shown), contentDescription = null, modifier = Modifier.fillMaxSize(mark.scale))
        }
    }
}
