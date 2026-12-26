package com.kevinxu.rimlight.ui.scores

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.model.DayOfGains
import com.kevinxu.rimlight.data.model.Gains
import com.kevinxu.rimlight.data.model.Improvement
import com.kevinxu.rimlight.data.model.Record
import com.kevinxu.rimlight.data.model.Song
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.navigation.Route
import com.kevinxu.rimlight.ui.songs.constantLabel
import com.kevinxu.rimlight.ui.theme.Mai
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn
import org.jetbrains.compose.resources.painterResource
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.utils.overScrollVertical
import kotlin.time.Clock
import kotlin.time.Instant

/** What got better, day by day. */
@Composable
fun ChangesScreen() {
    val graph = LocalAppGraph.current
    val navigator = LocalNavigator.current
    val library by graph.songs.library.collectAsStateWithLifecycle()
    val player by graph.player.player.collectAsStateWithLifecycle()
    val history by graph.player.history.collectAsStateWithLifecycle()
    val days = remember(history) { history?.days().orEmpty() }

    SubPageFrame("成绩变化") {
        LazyVerticalGrid(
            columns = GridCells.Fixed(rowColumns()),
            modifier = Modifier.fillMaxWidth().weight(1f).overScrollVertical(),
            contentPadding = pagePadding(bottom = subPageBottom()),
        ) {
            fun line(key: String, content: @Composable () -> Unit) = item(key, span = { GridItemSpan(maxLineSpan) }) { content() }

            val since = history?.since ?: return@LazyVerticalGrid line("empty") { EmptyNote("还没有成绩", message = "在主页下拉同步一次。") }
            val began = Instant.fromEpochMilliseconds(since).toLocalDateTime(TimeZone.currentSystemDefault()).date
            if (days.isEmpty()) {
                line("empty") { EmptyNote("还没有变化", message = "从${dayLabel(began)}开始记录。打完歌同步一次，刷新了哪些成绩会列在这里。") }
                return@LazyVerticalGrid
            }
            days.forEachIndexed { index, day ->
                line("day ${day.date}") { DayTitle(day, Modifier.padding(top = if (index == 0) 8.dp else 28.dp)) }
                items(day.improvements, key = { "${day.date} ${it.after.songId}-${it.after.levelIndex}" }, contentType = { "chart" }) { one ->
                    val (id, level) = one.after.chart
                    ImprovementRow(one, library?.byId?.get(id), player?.record(id, level)) { navigator.push(Route.SongDetail(id, level)) }
                }
            }
            line("since") {
                Text(
                    "从${dayLabel(began)}开始记录，日期是同步的那天",
                    fontSize = 13.sp,
                    color = Mai.palette.sub,
                    modifier = Modifier.padding(horizontal = PageMargin).padding(top = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun DayTitle(day: DayOfGains, modifier: Modifier) {
    val p = Mai.palette
    Row(modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(dayLabel(day.date), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = p.ink)
            Text("刷新 ${day.improvements.size} 首，总分 ${day.total}", fontSize = 13.sp, color = p.sub, modifier = Modifier.padding(top = 2.dp))
        }
        if (day.gain > 0) Num("+${day.gain}", 30.sp, Modifier.padding(start = 12.dp))
    }
}

/** [record] is the score of today, for what the library does not know about the chart. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImprovementRow(improvement: Improvement, song: Song?, record: Record?, onClick: () -> Unit) {
    val p = Mai.palette
    val chart = song?.charts?.firstOrNull { it.index == improvement.after.levelIndex }
    val ds = chart?.ds ?: record?.ds ?: 0.0
    val now = improvement.after.toRecord(ds)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = PageMargin, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (song != null) SongCover(song, Modifier.size(52.dp)) else Box(Modifier.size(52.dp).background(p.fill))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row { FlexText(song?.title ?: record?.title.orEmpty(), 15.sp, p.ink, FontWeight.SemiBold) }
            Spacer(Modifier.height(5.dp))
            // What it was better by moves below where large text leaves no room for it.
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DifficultyTag(chart?.constantLabel ?: formatDs(ds), now.difficulty)
                Achievement(now.achievements, 15.sp)
                when {
                    improvement.before == null -> Text("第一次打", fontSize = 12.sp, color = p.sub, maxLines = 1)
                    improvement.achievements > 0 -> Num("+${formatDecimal(improvement.achievements, 4)}", 12.sp, color = p.sub)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (improvement.gain > 0) Num("+${improvement.gain}", 22.sp)
            NewMarks(improvement, now)
        }
    }
}

/** Only the marks that were not there before, or a better DX score where that is all there is. */
@Composable
private fun NewMarks(improvement: Improvement, now: Record) {
    val badges = listOfNotNull(now.comboIcon.takeIf { improvement.isComboNew }, now.syncIcon.takeIf { improvement.isSyncNew })
    if (improvement.isRankNew || badges.isNotEmpty()) {
        val names = listOfNotNull(
            now.rank.label.takeIf { improvement.isRankNew },
            now.comboLabel.takeIf { improvement.isComboNew },
            now.syncLabel.takeIf { improvement.isSyncNew },
        )
        Row(Modifier.clearAndSetSemantics { contentDescription = names.joinToString(" ") }, verticalAlignment = Alignment.CenterVertically) {
            if (improvement.isRankNew) RankMark(now.rank, 20.dp)
            badges.forEach { Image(painterResource(it), contentDescription = null, modifier = Modifier.size(20.dp)) }
        }
    } else if (improvement.achievements <= 0 && improvement.dxScore > 0) {
        Text("DX 分数 +${improvement.dxScore}", fontSize = 12.sp, color = Mai.palette.sub, maxLines = 1)
    }
}

/** The day as one would call it today. */
internal fun dayLabel(date: LocalDate, today: LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())): String = when {
    date == today -> "今天"
    date == today.minus(1, DateTimeUnit.DAY) -> "昨天"
    date.year == today.year -> "${date.month.ordinal + 1}月${date.day}日"
    else -> "${date.year}年${date.month.ordinal + 1}月${date.day}日"
}

/** A sync in a few words. */
internal fun Gains?.inWords(): String = when {
    this == null -> "已同步，没有新成绩"
    gain > 0 -> "刷新 ${improvements.size} 首，总分 +$gain"
    else -> "刷新 ${improvements.size} 首"
}
