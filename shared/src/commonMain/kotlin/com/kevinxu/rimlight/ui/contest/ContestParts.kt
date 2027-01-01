package com.kevinxu.rimlight.ui.contest

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.contest.Contest
import com.kevinxu.rimlight.data.contest.ContestStore
import com.kevinxu.rimlight.data.contest.Played
import com.kevinxu.rimlight.data.contest.SongPick
import com.kevinxu.rimlight.data.model.Chart
import com.kevinxu.rimlight.data.model.ChartType
import com.kevinxu.rimlight.data.model.Difficulty
import com.kevinxu.rimlight.data.model.Song
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.songs.searchKey
import com.kevinxu.rimlight.ui.theme.Mai
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close

/** Changes the contest, or says why that is not possible. */
@Stable
internal class ContestEditor(private val store: ContestStore, private val scope: CoroutineScope, private val toaster: Toaster) {

    /** Goes on also after the page has been left. [then] is only called if it has worked. */
    fun change(then: () -> Unit = {}, change: Contest.() -> Contest) {
        scope.launch(Dispatchers.Main) {
            val problem = store.change(change)
            if (problem == null) then() else toaster.show(problem)
        }
    }
}

@Composable
internal fun rememberContestEditor(): ContestEditor {
    val graph = LocalAppGraph.current
    val toaster = LocalToaster.current
    return remember(graph, toaster) { ContestEditor(graph.contest, graph.scope, toaster) }
}

/** A rate in ten thousandths of a percent, which can be that of several songs together. */
@Composable
internal fun Rate(units: Int, size: TextUnit, modifier: Modifier = Modifier, color: Color = Mai.palette.ink) =
    Achievement(units / 10_000.0, size, modifier, color)

/** What a rate looks like while it is being typed. */
internal fun rateText(units: Int): String = "${units / 10_000}.${(units % 10_000).toString().padStart(4, '0')}"

/** The opposite. Null unless it is a number with at most four decimals. */
internal fun rateUnits(text: String): Int? {
    val whole = text.substringBefore('.')
    val decimals = text.substringAfter('.', "")
    if (whole.isEmpty() || whole.length > 4 || decimals.length > 4) return null
    return (whole + decimals.padEnd(4, '0')).toIntOrNull()
}

internal fun String.onlyRate(): String {
    val text = filter { it.isDigit() || it == '.' }
    val dot = text.indexOf('.')
    return (if (dot < 0) text else text.take(dot + 1) + text.drop(dot + 1).filter { it != '.' }.take(4)).take(9)
}

internal fun Song.pick(chart: Chart, by: Int? = null) = SongPick(id, shownTitle, type == ChartType.DX, chart.index, chart.level, chart.ds, by)

/** One song has a title of nothing but a space. */
internal val Song.shownTitle: String get() = title.ifBlank { aliases.firstOrNull().orEmpty().ifBlank { "（无题）" } }

/** Charts that a match can be about, of one [level] or of any. */
internal fun Song.chartsAt(level: String?): List<Chart> =
    if (isUtage) emptyList() else charts.filter { (level == null || it.level == level) && it.difficulty >= Difficulty.EXPERT }

/** The jacket of a song that might no longer be in the library. */
@Composable
internal fun Jacket(songId: Int?, size: Dp) {
    val library by LocalAppGraph.current.songs.library.collectAsStateWithLifecycle()
    val song = songId?.let { library?.byId?.get(it) }
    if (song != null) SongCover(song, Modifier.size(size)) else Box(Modifier.size(size).clip(RoundedCornerShape(6.dp)).background(Mai.palette.ink.copy(alpha = 0.06f)))
}

/** A song with something below its title and something at the end. */
@Composable
internal fun SongLine(
    songId: Int?,
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    margin: Dp = PageMargin,
    trailing: @Composable (() -> Unit)? = null,
    below: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = margin, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Jacket(songId, 46.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row { FlexText(title, 15.sp, if (songId == null) Mai.palette.sub else Mai.palette.ink, FontWeight.Medium) }
            Row(
                Modifier.padding(top = 5.dp).heightIn(min = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = below,
            )
        }
        trailing?.invoke()
    }
}

@Composable
internal fun RowScope.ChartMarks(pick: SongPick) {
    DifficultyTag(formatDs(pick.ds), Difficulty.fromLevelIndex(pick.difficulty))
    TypeMark(if (pick.isDx) ChartType.DX else ChartType.SD)
}

/** A song somebody has played, with its result. */
@Composable
internal fun PlayedLine(played: Played, margin: Dp = PageMargin, onRemove: (() -> Unit)?) {
    SongLine(played.songId, played.title, null, margin = margin, trailing = onRemove?.let { { RemoveButton("删除 ${played.title}", onClick = it) } }) {
        Rate(played.rate, 14.sp)
        Num("DX ${played.dx}", 13.sp, color = Mai.palette.sub)
    }
}

@Composable
internal fun RemoveButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(MiuixIcons.Close, contentDescription = label, modifier = Modifier.size(18.dp), tint = Mai.palette.sub)
    }
}

/** A number that goes up and down in steps. */
@Composable
internal fun StepItem(title: String, value: String, less: (() -> Unit)?, more: (() -> Unit)?, note: String? = null) {
    LineItem(title, note = note) { Steps(title, value, less, more) }
}

@Composable
internal fun Steps(title: String, value: String, less: (() -> Unit)?, more: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton("−", "减少$title", less)
        Box(Modifier.widthIn(min = 64.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) { RollingNum(value, 17.sp) }
        StepButton("+", "增加$title", more)
    }
}

@Composable
private fun StepButton(sign: String, label: String, onClick: (() -> Unit)?) {
    val p = Mai.palette
    Box(
        Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(p.ink.copy(alpha = if (onClick == null) 0.03f else 0.08f))
            .clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke() }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Text(sign, fontSize = 18.sp, color = if (onClick == null) p.faint else p.ink) }
}

/** Quiet lines that explain something. */
@Composable
internal fun Note(text: String, modifier: Modifier = Modifier, color: Color = Mai.palette.sub) {
    Text(text, fontSize = 14.sp, lineHeight = 21.sp, color = color, modifier = modifier.padding(horizontal = PageMargin))
}

/**
 * Finds a song, or one of its charts if [isChart], which are those of a [level] or, if there is something to choose [from],
 * exactly these. [only] leaves out all other songs.
 */
@Composable
internal fun SongSheet(
    show: Boolean,
    onDismiss: () -> Unit,
    level: String? = null,
    isChart: Boolean = level != null,
    from: List<SongPick>? = null,
    /** What to look for at first. */
    initial: String = "",
    only: ((Song) -> Boolean)? = null,
    onPick: (Song, Chart?) -> Unit,
) = Sheet(show, onDismiss) {
    val library by LocalAppGraph.current.songs.library.collectAsStateWithLifecycle()
    var query by remember(show) { mutableStateOf(initial) }
    val found = remember(library, query, level, isChart, from, only) {
        val key = query.searchKey()
        val places = from?.groupBy({ it.songId }, { it.difficulty })
        fun charts(song: Song) = if (places == null) song.chartsAt(level) else song.charts.filter { it.index in places[song.id].orEmpty() }
        library?.songs.orEmpty().asSequence()
            .filter { !it.isUtage && (only == null || only(it)) }
            .mapNotNull { song ->
                val title = song.title.searchKey()
                val rank = when {
                    title == key -> 0
                    title.startsWith(key) -> 1
                    key in title -> 2
                    song.aliases.any { key in it.searchKey() } -> 3
                    else -> return@mapNotNull null
                }
                song to rank
            }
            .flatMap { (song, rank) -> if (!isChart) sequenceOf(Triple(song, null, rank)) else charts(song).asSequence().map { Triple(song, it, rank) } }
            .sortedBy { it.third }
            .take(60).toList()
    }
    Column(Modifier.height(LocalWindowInfo.current.containerDpSize.height * 0.68f)) {
        TextInput(query, { query = it }, if (level == null) "曲名或别名" else "$level 的曲名或别名", Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp), contentPadding = PaddingValues(bottom = subPageBottom())) {
            if (found.isEmpty()) item { Text("没有找到", fontSize = 15.sp, color = Mai.palette.sub, modifier = Modifier.padding(vertical = 20.dp)) }
            items(found, key = { "${it.first.id}-${it.second?.index}" }) { (song, chart) ->
                SongLine(song.id, song.shownTitle, { onPick(song, chart) }, margin = 0.dp) {
                    if (chart != null) DifficultyTag(formatDs(chart.ds), chart.difficulty)
                    TypeMark(song.type)
                    FlexText(song.artist, 13.sp, Mai.palette.sub)
                }
            }
        }
    }
}
