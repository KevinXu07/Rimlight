package com.kevinxu.rimlight.ui.contest

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.contest.Contest
import com.kevinxu.rimlight.data.contest.DecideBy
import com.kevinxu.rimlight.data.contest.Match
import com.kevinxu.rimlight.data.contest.Result
import com.kevinxu.rimlight.data.contest.SongSource
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.navigation.Route
import com.kevinxu.rimlight.ui.theme.Mai
import top.yukonga.miuix.kmp.basic.Text

/** One match: who plays, what is played, what came out, and the decision. */
@Composable
fun ContestMatchScreen(id: String) {
    val graph = LocalAppGraph.current
    val navigator = LocalNavigator.current
    val editor = rememberContestEditor()
    val state by graph.contest.contest.collectAsStateWithLifecycle()
    val contest = state ?: return SubPage("对局") {}
    val event = contest.event
    val match = event?.bracket?.matches?.firstOrNull { it.id == id }
    val a = match?.a?.player
    val b = match?.b?.player
    if (event == null || match == null || a == null || b == null) return SubPage("对局") { item { EmptyNote("这场对局已经不在了") } }

    val rule = event.format.rule(match.kind)
    val songs = event.songsOf(match)
    // Which place a song is being chosen for.
    var choosing by remember { mutableStateOf<Int?>(null) }
    var isDeciding by remember { mutableStateOf(false) }
    var isUndoing by remember { mutableStateOf(false) }
    val inPool = remember(contest.pool, rule) { contest.pool.filter { it.level == rule.level } }

    /** Whose turn it is to choose the song at [index]. */
    fun chooser(index: Int): Int? = if (rule.source != SongSource.Picks) null else listOf(a, b).getOrNull(index)

    fun isDrawn(index: Int) = when (rule.source) {
        SongSource.Library, SongSource.Pool -> true
        SongSource.Picks -> chooser(index) == null
        SongSource.Machine, SongSource.Host -> false
    }

    SubPage(
        match.label,
        dialogs = {
            val index = choosing
            val picker = index?.let(::chooser)
            // The two only choose from what the host has prepared, unless that is nothing.
            val fromPool = rule.source == SongSource.Picks && inPool.isNotEmpty()
            SongSheet(
                index != null,
                rule.level,
                { choosing = null },
                only = if (fromPool) { song -> inPool.any { it.songId == song.id } } else null,
                onlyChart = if (fromPool) { song, chart -> inPool.any { it.songId == song.id && it.difficulty == chart.index } } else null,
            ) { song, chart ->
                choosing = null
                if (index != null && chart != null) editor.change { withSong(match, index, song.pick(chart, picker)) }
            }
            DecideSheet(contest, match, isDeciding, { isDeciding = false }) { result ->
                editor.change({ isDeciding = false; navigator.pop() }) { withResult(match, result.winner, result.scoreA, result.scoreB) }
            }
            Question(isUndoing, "撤销这场的判定？", "由它决定的下一场对阵会重新等待，那一场已经选好的歌也会清掉。", { isUndoing = false }) {
                QuietButton("取消", { isUndoing = false }, Modifier.weight(1f))
                PrimaryButton("撤销", { isUndoing = false; editor.change { withoutResult(match) } }, Modifier.weight(1f))
            }
        },
    ) {
        item(key = "sides") { Sides(contest, match) }
        item(key = "songs") {
            BlockTitle("曲目 · ${rule.label}", top = 24.dp)
            Block {
                Column(Modifier.padding(vertical = 6.dp)) {
                    songs.forEachIndexed { index, song ->
                        val action = when {
                            isDrawn(index) -> "抽取"
                            rule.source == SongSource.Machine -> "记下"
                            else -> "选择"
                        }
                        val settle = { if (isDrawn(index)) navigator.push(Route.ContestDraw(match.id, index)) else choosing = index }
                        SongLine(
                            song?.songId,
                            song?.title ?: "第 ${index + 1} 首",
                            onClick = if (match.isReady) settle else null,
                            margin = 14.dp,
                            trailing = {
                                if (match.isReady && song == null) InsetLabel(action)
                                else if (match.isReady && song != null) RemoveButton("去掉 ${song.title}") { editor.change { withSong(match, index, null) } }
                            },
                        ) {
                            if (song != null) ChartMarks(song)
                            val by = song?.by ?: chooser(index)
                            if (by != null) FlexText("${contest.nameOf(by)} 选", 13.sp, Mai.palette.sub)
                            else if (song == null) FlexText(rule.source.label, 13.sp, Mai.palette.sub)
                        }
                    }
                }
            }
        }
        for (player in listOf(a, b)) {
            val played = event.playedIn(match, player)
            item(key = "played $player") {
                BlockTitle("成绩 · ${contest.nameOf(player)}", top = 24.dp)
                Block {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        played.forEach { one ->
                            PlayedLine(one, margin = 14.dp, onRemove = { editor.change { withoutScore(one.id) } }.takeIf { match.isReady })
                        }
                        if (match.isReady && played.size < songs.size) {
                            LineItem(if (played.isEmpty()) "录入成绩" else "录入其余的", onClick = { navigator.push(Route.ContestEntry(match = match.id, player = player)) }) { Chevron() }
                        } else if (played.isEmpty()) {
                            LineItem("没有录入", titleColor = Mai.palette.sub)
                        }
                    }
                }
            }
        }
        item(key = "decide") {
            val button = Modifier.padding(horizontal = PageMargin).padding(top = 26.dp).fillMaxWidth()
            when {
                match.isReady -> PrimaryButton("判定胜负", { isDeciding = true }, button)
                contest.canUndo(match) -> QuietButton("撤销判定", { isUndoing = true }, button)
                else -> Note("后面的对局已经有结果了，要改这一场，先撤销那些。", Modifier.padding(top = 26.dp))
            }
        }
    }
}

/** The two, with the result, or with how things stand by the scores so far. */
@Composable
private fun Sides(contest: Contest, match: Match) {
    val p = Mai.palette
    val by = contest.event?.format?.decideBy ?: DecideBy.Total
    val shown = match.result ?: contest.outcome(match)
    Column(Modifier.padding(horizontal = PageMargin).padding(top = 12.dp)) {
        listOf(match.a.player to shown?.scoreA, match.b.player to shown?.scoreB).forEachIndexed { i, (player, score) ->
            val isBehind = match.result != null && match.result.winner != player
            Row(Modifier.fillMaxWidth().padding(top = if (i == 0) 0.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    contest.nameOf(player),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isBehind) p.sub else p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                if (score != null) {
                    if (by == DecideBy.Total) Rate(score, 22.sp, color = if (isBehind) p.sub else p.ink) else Num("$score", 26.sp, color = if (isBehind) p.sub else p.ink)
                }
            }
        }
        if (match.result == null && shown != null) {
            val note = if (shown.winner == 0) "按录入的成绩，两人完全打平" else "按录入的成绩，${contest.nameOf(shown.winner)} 领先"
            Text(note, fontSize = 14.sp, color = p.sub, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** The host has the last word, but finds what follows from the scores filled in. */
@Composable
private fun DecideSheet(contest: Contest, match: Match, show: Boolean, onDismiss: () -> Unit, onDecide: (Result) -> Unit) {
    val a = match.a.player ?: return
    val b = match.b.player ?: return
    val toaster = LocalToaster.current
    val isTotal = (contest.event?.format?.decideBy ?: DecideBy.Total) == DecideBy.Total
    val outcome = remember(show, contest) { contest.outcome(match) }
    var winner by remember(show) { mutableStateOf(outcome?.winner?.takeIf { it != 0 }) }
    fun text(score: Int?) = score?.let { if (isTotal) rateText(it) else "$it" }.orEmpty()
    var scoreA by remember(show) { mutableStateOf(text(outcome?.scoreA)) }
    var scoreB by remember(show) { mutableStateOf(text(outcome?.scoreB)) }
    fun units(text: String) = if (isTotal) rateUnits(text) else text.toIntOrNull()
    fun clean(text: String) = if (isTotal) text.onlyRate() else text.filter(Char::isDigit).take(1)

    fun decide() {
        val first = units(scoreA)
        val second = units(scoreB)
        val won = winner
        when {
            won == null -> toaster.show("请选择胜者")
            first == null || second == null -> toaster.show("请填写双方的成绩")
            else -> onDecide(Result(a, b, won, first, second))
        }
    }

    Sheet(show, onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = subPageBottom())) {
            Text("谁赢了", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink)
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (player in listOf(a, b)) WinnerTile(contest.nameOf(player), winner == player, Modifier.weight(1f)) { winner = player }
            }
            Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                val label = if (isTotal) "总达成率" else "胜出曲数"
                val empty = if (isTotal) "0.0000" else "0"
                NumberField(scoreA, { scoreA = clean(it) }, label, empty, Modifier.weight(1f), size = 24.sp, decimal = isTotal)
                NumberField(scoreB, { scoreB = clean(it) }, label, empty, Modifier.weight(1f), size = 24.sp, decimal = isTotal)
            }
            PrimaryButton("确定", ::decide, Modifier.padding(top = 22.dp).fillMaxWidth())
        }
    }
}

@Composable
private fun WinnerTile(name: String, isSelected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = Mai.palette
    val fill by animateColorAsState(if (isSelected) p.ink else p.fill, label = "winnerFill")
    Box(
        modifier.height(64.dp).clip(RoundedCornerShape(10.dp)).background(fill).selectable(isSelected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (isSelected) p.page else p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
