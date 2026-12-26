package com.kevinxu.rimlight.ui.tools

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.model.Rank
import com.kevinxu.rimlight.data.model.Rating
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.scores.rememberBest50
import com.kevinxu.rimlight.ui.theme.Mai
import top.yukonga.miuix.kmp.basic.Text

/** What is worked out before anything has been typed, so that the page shows what it does. */
private const val SAMPLE_DS = 13.7
private const val SAMPLE_ACHIEVEMENT = 100.5
private const val SAMPLE_TARGET = 15000

private val GoalRanks = listOf(Rank.SSSP, Rank.SSS, Rank.SSP, Rank.SS, Rank.SP, Rank.S)

@Composable
fun RatingCalculatorScreen() {
    val graph = LocalAppGraph.current
    val library by graph.songs.library.collectAsStateWithLifecycle()
    val current = rememberBest50()?.total?.takeIf { it > 0 }
    val currentVersions = remember(library) {
        library?.songs.orEmpty().filter { it.isNew && !it.isUtage }.map { it.version }.distinct().sorted().joinToString("、")
    }

    var ds by rememberSaveable { mutableStateOf("") }
    var achievement by rememberSaveable { mutableStateOf("") }
    var allPerfect by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf("") }

    val dsValue = ds.toDoubleOrNull() ?: SAMPLE_DS
    val achievementValue = achievement.toDoubleOrNull() ?: SAMPLE_ACHIEVEMENT
    // The next hundred is what a player looks forward to.
    val sampleTarget = current?.let { (it / 100 + 1) * 100 } ?: SAMPLE_TARGET
    val targetValue = target.toIntOrNull() ?: sampleTarget

    SubPage("Rating 计算", maxWidth = FormWidth) {
        item(key = "single") {
            Column(Modifier.padding(horizontal = PageMargin).padding(top = 12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    NumberField(ds, { ds = it.filterNumeric() }, "定数", formatDs(SAMPLE_DS), Modifier.weight(2f), decimal = true)
                    NumberField(achievement, { achievement = it.filterNumeric() }, "达成率", "$SAMPLE_ACHIEVEMENT", Modifier.weight(3f), decimal = true)
                }
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    CountingNum(Rating.single(dsValue, achievementValue, allPerfect), 76.sp, Modifier.opticalStart(76.sp))
                    Spacer(Modifier.weight(1f))
                    Num(Rank.of(achievementValue).label, 22.sp, Modifier.padding(end = 16.dp))
                    Choice("AP", allPerfect, { allPerfect = !allPerfect })
                }
            }
        }
        item(key = "ranks") {
            Block(Modifier.padding(top = 14.dp)) {
                Ranks(dsValue, Rank.of(achievementValue)) { achievement = formatDecimal(it.minAchievement, 1) }
            }
        }
        item(key = "target") {
            SectionTitle("总分", top = 34.dp)
            Column(Modifier.padding(horizontal = PageMargin)) {
                NumberField(target, { target = it.filter(Char::isDigit).take(5) }, "想到多少", "$sampleTarget")
                if (current != null) {
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(50, 100, 200, 500).forEach { delta ->
                            Choice("+$delta", targetValue == current + delta, { target = (current + delta).toString() })
                        }
                    }
                }
            }
        }
        item(key = "average") { Average(targetValue, current) }
        item(key = "formula") {
            SectionTitle("公式", top = 34.dp)
            Column(Modifier.padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("单曲 = 定数 × 系数 × 达成率，向下取整，AP 再加 1", fontSize = 14.sp, lineHeight = 21.sp, color = Mai.palette.sub)
                Text("总分 = 旧版本 35 首 + 新版本 15 首，$currentVersions 算新版本", fontSize = 14.sp, lineHeight = 21.sp, color = Mai.palette.sub)
            }
        }
    }
}

/** What a chart of [ds] is worth at each rank, the one it is [at] standing out. */
@Composable
private fun Ranks(ds: Double, at: Rank, onSelect: (Rank) -> Unit) {
    val p = Mai.palette
    Column(Modifier.padding(vertical = 6.dp)) {
        GoalRanks.forEach { rank ->
            val color by animateColorAsState(if (rank == at) p.ink else p.sub, tween(160), label = "rank")
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = rank == at, role = Role.Button) { onSelect(rank) }
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Num(rank.label, 16.sp, Modifier.width(64.dp), color = color)
                Num(formatDecimal(rank.minAchievement, 1) + " %", 15.sp, Modifier.weight(1f), color = p.sub)
                RollingNum("${Rating.single(ds, rank.minAchievement)}", 18.sp, color = color)
            }
        }
    }
}

/** What [target] takes from each of the 50 charts, and ways to get there. */
@Composable
private fun Average(target: Int, current: Int?) {
    val p = Mai.palette
    val ways = remember(target) { Rating.targets(target) }
    Column {
        Row(Modifier.padding(horizontal = PageMargin).padding(top = 14.dp), verticalAlignment = Alignment.Bottom) {
            CountingNum((target + 49) / 50, 46.sp, Modifier.opticalStart(46.sp))
            Text("平均每首", fontSize = 14.sp, color = p.sub, modifier = Modifier.weight(1f).padding(start = 8.dp, bottom = 9.dp))
            if (current != null) Text("现在 ${formatDecimal(current / 50.0, 1)}", fontSize = 14.sp, color = p.sub, modifier = Modifier.padding(bottom = 9.dp))
        }
        if (ways.isEmpty()) {
            val most = Rating.single(MAX_DS, Rank.SSSP.minAchievement) * 50
            Text(
                if (target > 0) "50 首 ${formatDs(MAX_DS)} 全部 SSS+ 是 $most，再高只能靠 AP" else "填一个想到的总分",
                fontSize = 14.sp,
                color = p.sub,
                modifier = Modifier.padding(horizontal = PageMargin).padding(top = 6.dp),
            )
            return@Column
        }
        BlockTitle("每首打成其中一种就够", top = 14.dp)
        Block {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                ways.forEach { way ->
                    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Num(formatDs(way.ds), 18.sp, Modifier.width(64.dp))
                        Achievement(way.achievement, 15.sp, Modifier.weight(1f), color = p.sub)
                        Num(Rank.of(way.achievement).label, 16.sp)
                    }
                }
            }
        }
    }
}

private const val MAX_DS = 15.0

private fun String.filterNumeric(): String {
    var dot = false
    return buildString {
        for (c in this@filterNumeric) {
            if (c.isDigit()) append(c) else if (c == '.' && !dot) { dot = true; append(c) }
        }
    }.take(8)
}
