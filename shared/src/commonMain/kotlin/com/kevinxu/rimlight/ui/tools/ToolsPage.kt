package com.kevinxu.rimlight.ui.tools

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.model.GOAL_SIZE
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.navigation.Route
import com.kevinxu.rimlight.ui.scores.rememberBest50
import top.yukonga.miuix.kmp.utils.overScrollVertical
import kotlin.math.roundToInt

/** Everything to do with a chart or a score that is not about looking one up. */
@Composable
fun ToolsPage(color: Color, bottomInset: Dp) {
    val navigator = LocalNavigator.current
    val settings by LocalAppGraph.current.settings.settings.collectAsStateWithLifecycle()
    val signedIn = settings.token != null
    val calculators = @Composable {
        SideBySide(
            first = { Pane({ navigator.push(Route.RatingCalculator) }, it) { PaneHeading("Rating 计算", "单曲得分、目标反推") } },
            second = { Pane({ navigator.push(Route.FinaleConverter) }, it) { PaneHeading("FiNALE 换算", "旧框成绩换达成率") } },
        )
    }
    val aligns = LocalAppGraph.current.align != null
    val gatherings = @Composable {
        if (aligns) SideBySide(first = { AlignPane(it) }, second = { ContestPane(it) }) else ContestPane(Modifier.fillMaxWidth())
    }
    val pickers = @Composable {
        SideBySide(first = { RandomPickPane("按条件抽一首", it) }, second = { Picture(it) })
    }
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().fadingTop().overScrollVertical(),
        contentPadding = pagePadding(BoardWidth, bottomInset + 20.dp),
    ) {
        item(key = "title") { PageTitle("工具") }
        item(key = "tools") {
            val board = Modifier.padding(horizontal = PageMargin).fillMaxWidth()
            when {
                !signedIn -> Column(board, verticalArrangement = Arrangement.spacedBy(PaneGap)) {
                    RandomPickPane("指定难度和流派，抽一首来打", Modifier.fillMaxWidth(), across = true)
                    gatherings()
                    calculators()
                }
                isWide() -> Row(board.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(PaneGap)) {
                    Suggested(color, Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PaneGap)) {
                        pickers()
                        gatherings()
                        calculators()
                    }
                }
                else -> Column(board, verticalArrangement = Arrangement.spacedBy(PaneGap)) {
                    Suggested(color, Modifier.fillMaxWidth())
                    pickers()
                    gatherings()
                    calculators()
                }
            }
        }
    }
}

/** Shows the first few charts right away; their jackets say more than a description would. */
@Composable
private fun Suggested(color: Color, modifier: Modifier) {
    val navigator = LocalNavigator.current
    val plans by LocalAppGraph.current.plans.collectAsStateWithLifecycle()
    val charts = plans?.played?.charts?.take(GOAL_SIZE)
    Pane({ navigator.push(Route.Suggestions) }, modifier) {
        if (charts?.isEmpty() == true) {
            PaneHeading("推分建议", "按你的成绩挑谱面")
            return@Pane
        }
        Column {
            PaneHeading("推分建议", "打成这 ${charts?.size ?: GOAL_SIZE} 首，总分到")
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.Bottom) {
                val after = plans?.played?.totalAfter ?: 0
                CountingNum(after, 34.sp, Modifier.weight(1f).opticalStart(34.sp))
                plans?.let { Num("+${after - it.total}", 20.sp, Modifier.padding(bottom = 4.dp), color = color) }
            }
        }
        JacketRow(charts?.map { it.song }, GOAL_SIZE, Modifier.padding(top = 12.dp))
    }
}

/** Says what it is busy with, since that goes on when the page is left. */
@Composable
private fun AlignPane(modifier: Modifier) {
    val navigator = LocalNavigator.current
    val busy = LocalAppGraph.current.align?.run { state.collectAsStateWithLifecycle().value.busy }
    Pane({ navigator.push(Route.Align) }, modifier) { PaneHeading("音画对齐", busy?.let { "正在${it.label}" } ?: "手元配上干净的音乐") }
}

/** Tells how far the contest is, if there is one. */
@Composable
private fun ContestPane(modifier: Modifier) {
    val navigator = LocalNavigator.current
    val contest by LocalAppGraph.current.contest.contest.collectAsStateWithLifecycle()
    val event = contest?.event
    val bracket = event?.bracket
    val note = when {
        event == null -> "排名、赛制、拍照录成绩"
        bracket == null -> "刷分赛进行中"
        bracket.isOver -> "冠军 ${contest?.nameOf(bracket.places.first().second)}"
        else -> "${bracket.matches.count { it.isReady }} 场可以打"
    }
    Pane({ navigator.push(Route.Contest) }, modifier) { PaneHeading("比赛", note) }
}

/** With the best 50 as small as they are on the picture. */
@Composable
private fun Picture(modifier: Modifier) {
    val navigator = LocalNavigator.current
    val library by LocalAppGraph.current.songs.library.collectAsStateWithLifecycle()
    val best = rememberBest50()
    val songs = remember(best, library) {
        best?.run { (old + new).sortedByDescending { it.rating }.mapNotNull { library?.byId?.get(it.songId) } }.orEmpty()
    }
    Pane({ navigator.push(Route.Best50Picture()) }, modifier) {
        PaneHeading("成绩图片", "B50 或 AP50")
        BoxWithConstraints(Modifier.padding(top = 14.dp).fillMaxWidth().height(SampleHeight), contentAlignment = Alignment.BottomStart) {
            val gap = 3.dp
            val cell = (SampleHeight - gap * 2) / 3
            val columns = ((maxWidth + gap) / (cell + gap)).roundToInt().coerceAtLeast(1)
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                songs.take(columns * 3).chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        repeat(columns) { i ->
                            val slot = Modifier.weight(1f).height(cell)
                            row.getOrNull(i)?.let { SongCover(it, slot, radius = 3.dp) } ?: Spacer(slot)
                        }
                    }
                }
            }
        }
    }
}
