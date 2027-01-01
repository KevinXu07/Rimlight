package com.kevinxu.rimlight.ui.tools

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.model.Difficulty
import com.kevinxu.rimlight.data.model.Goal
import com.kevinxu.rimlight.data.model.PickSource
import com.kevinxu.rimlight.data.model.PlateSet
import com.kevinxu.rimlight.data.model.Rank
import com.kevinxu.rimlight.data.model.Record
import com.kevinxu.rimlight.resources.Res
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.navigation.Route
import com.kevinxu.rimlight.ui.theme.Mai
import org.jetbrains.compose.resources.painterResource
import top.yukonga.miuix.kmp.basic.Text

/*
 * The name plates of a version, each lit as far as it is earned, and behind each what is left of it.
 */

/** [counted] are all the charts that count for the plates of [set]. */
@Composable
internal fun Plates(set: PlateSet, counted: List<ProgressEntry>, onOpen: (Goal) -> Unit) {
    val goals = remember(set, counted) { set.goals.map { goal -> goal to counted.count { goal.isMetBy(it.record) } } }
    Block(Modifier.padding(top = 14.dp)) {
        Spacer(Modifier.height(8.dp))
        goals.chunked(if (isWide()) 2 else 1).forEach { row ->
            Row(if (isWide()) Modifier.padding(horizontal = PaneMargin / 2) else Modifier) {
                row.forEach { (goal, count) ->
                    Column(
                        Modifier.weight(1f).clickable(role = Role.Button) { onOpen(goal) }
                            .padding(horizontal = if (isWide()) PaneMargin / 2 else PaneMargin, vertical = 8.dp),
                    ) {
                        Row(Modifier.padding(bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                FlexText(if (set.names.isEmpty()) goal.plate else set.titles(goal).joinToString("、"), 16.sp, Mai.palette.ink, FontWeight.Bold)
                                Text(goal.requirement, fontSize = 13.sp, color = Mai.palette.sub, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                            }
                            Box(Modifier.padding(horizontal = 8.dp)) { MilestoneCount(count, counted.size) }
                            Chevron()
                        }
                        PlateBar(set.pictures(goal).firstOrNull(), count, counted.size)
                    }
                }
                if (isWide() && row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

private const val PLATE_RATIO = 720f / 116f

private val Gray = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** The plate itself as a bar: in color as far as it is earned, and only a shade of it for the rest. */
@Composable
private fun PlateBar(picture: Int?, count: Int, total: Int, modifier: Modifier = Modifier) {
    val fraction = if (total == 0) 0f else count / total.toFloat()
    if (picture == null) return Ruler(fraction, lightColor(), modifier)
    val lit by grownTo(fraction, 900)
    Box(modifier.fillMaxWidth().aspectRatio(PLATE_RATIO).clip(RoundedCornerShape(8.dp)).background(Mai.palette.fill)) {
        val image = remember(picture) { Res.getUri("files/plates/$picture.webp") }
        AsyncImage(image, null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.32f }, colorFilter = Gray, contentScale = ContentScale.Crop)
        AsyncImage(
            image,
            null,
            Modifier.fillMaxSize().drawWithContent {
                val edge = size.width * lit
                clipRect(right = edge) { this@drawWithContent.drawContent() }
                if (lit > 0f && lit < 1f) {
                    val line = 2.dp.toPx()
                    drawRect(Color.White, Offset((edge - line).coerceAtLeast(0f), 0f), Size(line, size.height))
                }
            },
            contentScale = ContentScale.Crop,
        )
    }
}

/** What is left of one plate. */
@Composable
fun PlateScreen(set: PlateSet, goal: Goal) {
    val graph = LocalAppGraph.current
    val library by graph.songs.library.collectAsStateWithLifecycle()
    val player by graph.player.player.collectAsStateWithLifecycle()
    val counted = remember(library, player, set) { plateEntries(library, player, set) }
    val left = remember(counted, goal) { counted.filterNot { goal.isMetBy(it.record) }.groupBy { it.chart.difficulty } }
    val difficulties = remember(counted) { Difficulty.standard.filter { d -> counted.any { it.chart.difficulty == d } } }
    val notCounted = remember(library, set) {
        library?.songs.orEmpty().count { it.version in set.versions.map { v -> v.title } && !it.isUtage && !set.isSongCounted(it) }
    }

    var picked by rememberSaveable { mutableStateOf<Difficulty?>(null) }
    // The hardest one with something left, but Re:MASTER only when it is the last.
    val difficulty = picked
        ?: difficulties.lastOrNull { it <= Difficulty.MASTER && it in left }
        ?: difficulties.lastOrNull { it in left }
        ?: Difficulty.MASTER

    val total = left.values.sumOf { it.size }
    LeftPage(
        title = set.titles(goal).joinToString("、"),
        source = PickSource.OfPlate(set, goal, difficulty),
        left = left[difficulty].orEmpty(),
        plates = {
            set.pictures(goal).ifEmpty { listOf(null) }.forEach { picture ->
                PlateBar(picture, counted.size - total, counted.size)
            }
        },
        count = {
            LeftCount(total, counted.size)
            Text(set.terms(goal), fontSize = 13.sp, lineHeight = 19.sp, color = Mai.palette.sub, modifier = Modifier.padding(top = 4.dp))
        },
        tabs = {
            DifficultyTabs(
                tabs = difficulties.map { DifficultyTab(it, "${left[it].orEmpty().size}") },
                selected = difficulties.indexOf(difficulty),
                onSelect = { picked = difficulties[it] },
                modifier = Modifier.padding(top = 18.dp),
            )
        },
        done = if (total > 0) "${difficulty.label} 已经全部达成" else "条件已经全部达成",
        note = if (notCounted > 0) "另有 $notCounted 首歌属于${if (set.versions.size > 1) "这些" else "这个"}版本，但不算进牌子。" else null,
    )
}

private val PlateGap = 10.dp

private fun PlateSet.terms(goal: Goal): String {
    val each = if (goal == Goal.Clear) "每张达到 ${goal.requirement}" else "每张都要 ${goal.requirement}"
    return if (this == PlateSet.UpToFinale) "BASIC 到 MASTER，以及一部分 Re:MASTER，$each" else "BASIC 到 MASTER，$each"
}

/** What is left of one level. */
@Composable
fun LevelScreen(level: String, goal: Goal) {
    val graph = LocalAppGraph.current
    val library by graph.songs.library.collectAsStateWithLifecycle()
    val player by graph.player.player.collectAsStateWithLifecycle()
    val entries = remember(library, player, level) { levelEntries(library, player, level) }
    val left = remember(entries, goal) { entries.filterNot { goal.isMetBy(it.record) } }
    LeftPage(
        title = if (goal == Goal.Played) "$level 没玩过的" else "$level ${goal.requirement}",
        source = PickSource.OfLevel(level, goal),
        left = left,
        plates = { PlateBar(null, entries.size - left.size, entries.size) },
        count = { LeftCount(left.size, entries.size) },
        done = if (goal == Goal.Played) "全部玩过了" else "全部达成",
    )
}

@Composable
private fun LeftCount(left: Int, total: Int) {
    val p = Mai.palette
    Row(verticalAlignment = Alignment.Bottom) {
        Text("还差", fontSize = 15.sp, color = p.ink, modifier = Modifier.padding(bottom = 6.dp))
        CountingNum(left, 38.sp, Modifier.padding(horizontal = 6.dp))
        Text("张", fontSize = 15.sp, color = p.ink, modifier = Modifier.padding(bottom = 6.dp))
        Spacer(Modifier.weight(1f))
        Box(Modifier.padding(bottom = 5.dp)) { MilestoneCount(total - left, total) }
    }
}

/** Page of charts that lack something, those that lack the least first. */
@Composable
private fun LeftPage(
    title: String,
    /** What [left] is left of. */
    source: PickSource,
    left: List<ProgressEntry>,
    plates: @Composable ColumnScope.() -> Unit,
    count: @Composable ColumnScope.() -> Unit,
    done: String,
    tabs: @Composable () -> Unit = {},
    note: String? = null,
) {
    val navigator = LocalNavigator.current
    val goal = source.goal
    val stages = remember(left, goal) { stages(left, goal) }
    val columns = leftColumns()
    val wide = isWide()
    SubPage(
        title,
        maxWidth = Dp.Infinity,
        actions = {
            if (left.isNotEmpty()) {
                SmallButton({ navigator.push(Route.RandomPick(source)) }) { Text("抽一首", fontSize = 14.sp, color = Mai.palette.ink) }
                Spacer(Modifier.width(10.dp))
            }
        },
    ) {
        item(key = "header") {
            Column(Modifier.padding(top = 8.dp)) {
                Block {
                    if (wide) {
                        Row(Modifier.padding(PaneMargin), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), Arrangement.spacedBy(PlateGap), content = plates)
                            Column(Modifier.weight(1f), content = count)
                        }
                    } else {
                        Column(Modifier.padding(horizontal = PaneMargin).padding(top = 16.dp, bottom = 14.dp)) {
                            Column(Modifier.padding(bottom = PlateGap), Arrangement.spacedBy(PlateGap), content = plates)
                            count()
                        }
                    }
                }
                tabs()
            }
        }
        if (stages.isEmpty()) {
            item(key = "done") { Text(done, fontSize = 15.sp, color = Mai.palette.ink, modifier = Modifier.padding(horizontal = PageMargin).padding(top = 28.dp)) }
        }
        stages.forEach { stage -> stageGroup(stage, goal, columns) { navigator.push(Route.SongDetail(it.song.id, it.chart.index)) } }
        if (note != null) {
            item(key = "note") {
                Text(note, fontSize = 13.sp, lineHeight = 19.sp, color = Mai.palette.sub, modifier = Modifier.padding(horizontal = PageMargin).padding(top = 24.dp))
            }
        }
    }
}

/** Charts that are equally far from the goal. */
@Immutable
internal data class Stage(val label: String, val entries: List<ProgressEntry>)

/** Puts together what has come equally far, the closest first; what has not been played comes last, the easiest first. */
internal fun stages(left: List<ProgressEntry>, goal: Goal): List<Stage> {
    val (played, unplayed) = left.partition { it.record != null }
    val stages = played.sortedByDescending { it.record!!.achievements }
        .groupBy { goal.stageOf(it.record!!) }
        .map { (stage, entries) -> stage to entries }
        .sortedBy { it.first.first }
        .map { (stage, entries) -> Stage(stage.second, entries) }
    return if (unplayed.isEmpty()) stages else stages + Stage("没玩过", unplayed.sortedBy { it.chart.ds })
}

/** Place and name of the last step before the goal that has been taken. */
private fun Goal.stageOf(record: Record): Pair<Int, String> = when (this) {
    Goal.Sss, Goal.FullCombo -> if (record.rank <= Rank.S) record.rank.ordinal to record.rank.label else Rank.S.ordinal + 1 to "S 以下"
    Goal.AllPerfect -> when (record.fc) {
        "fcp" -> 0 to "FC+"
        "fc" -> 1 to "FC"
        else -> 2 to "没有 FC"
    }
    Goal.FullSyncDx -> when (record.fs) {
        "fsp" -> 0 to "FS+"
        "fs" -> 1 to "FS"
        else -> 2 to "没有 FS"
    }
    Goal.Played, Goal.Clear -> 0 to "不到 80%"
}

private val LeftGap = 8.dp

@Composable
private fun leftColumns(): Int = ((pageWidth() - PageMargin * 2 + LeftGap) / (100.dp + LeftGap)).toInt().coerceAtLeast(4)

private fun LazyListScope.stageGroup(stage: Stage, goal: Goal, columns: Int, onOpen: (ProgressEntry) -> Unit) {
    item(key = "${stage.label}-title", contentType = "title") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 24.dp, bottom = 10.dp).heightIn(min = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StageMark(stage, goal)
            Spacer(Modifier.weight(1f))
            Num("${stage.entries.size}", 15.sp, color = Mai.palette.sub)
        }
    }
    stage.entries.chunked(columns).forEachIndexed { index, row ->
        item(key = "${stage.label}-$index", contentType = "row") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(LeftGap),
            ) {
                row.forEach { entry -> LeftTile(entry, goal, Modifier.weight(1f)) { onOpen(entry) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The picture the game has for the step, or its name if there is none. */
@Composable
private fun StageMark(stage: Stage, goal: Goal) {
    val record = stage.entries.first().record
    val badge = when (goal) {
        Goal.AllPerfect -> record?.comboIcon
        Goal.FullSyncDx -> record?.syncIcon
        else -> null
    }
    when {
        // Its rim is empty.
        badge != null -> Image(painterResource(badge), contentDescription = stage.label, modifier = Modifier.offset(x = (-3).dp).size(34.dp))
        record != null && record.rank.label == stage.label -> RankMark(record.rank, 28.dp)
        else -> Text(stage.label, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink)
    }
}

@Composable
private fun LeftTile(entry: ProgressEntry, goal: Goal, modifier: Modifier, onClick: () -> Unit) {
    val record = entry.record
    val state = when {
        record == null -> null
        goal == Goal.Sss -> "差 ${formatDecimal((Rank.SSS.minAchievement - record.achievements).coerceAtLeast(0.01), 2)}%"
        else -> "${formatDecimal(record.achievements, 2)}%"
    }
    Column(
        modifier.clickableNoRipple(onClick).clearAndSetSemantics {
            contentDescription = "${entry.song.title} ${entry.chart.difficulty.label} ${formatDs(entry.chart.ds)} ${state ?: "没玩过"}"
        },
    ) {
        Box {
            SongCover(entry.song, Modifier.fillMaxWidth().aspectRatio(1f), radius = 8.dp)
            DifficultyTag(formatDs(entry.chart.ds), entry.chart.difficulty, Modifier.align(Alignment.BottomStart).padding(4.dp))
        }
        if (state != null) Num(state, 13.sp, Modifier.padding(top = 4.dp))
    }
}
