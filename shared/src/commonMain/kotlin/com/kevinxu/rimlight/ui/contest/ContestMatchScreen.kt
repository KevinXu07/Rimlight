package com.kevinxu.rimlight.ui.contest

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    val inPool = remember(contest.pools, rule) { contest.songsFor(rule) }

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
            SongSheet(index != null, { choosing = null }, rule.level, isChart = true, from = inPool.takeIf { rule.source == SongSource.Picks && it.isNotEmpty() }) { song, chart ->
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
            BlockTitle(contest.describe(rule), top = 24.dp)
            Block {
                Column(Modifier.padding(vertical = 8.dp)) {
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
                            margin = 18.dp,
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
        item(key = "played") {
            val place = Modifier.padding(horizontal = PageMargin).padding(top = PaneGap)
            // Half the width does not hold a rate in large type.
            if (LocalDensity.current.fontScale > 1.3f) {
                Column(place, verticalArrangement = Arrangement.spacedBy(PaneGap)) {
                    Scores(contest, match, a, b, Modifier.fillMaxWidth())
                    Scores(contest, match, b, a, Modifier.fillMaxWidth())
                }
            } else {
                SideBySide(place, first = { Scores(contest, match, a, b, it) }, second = { Scores(contest, match, b, a, it) })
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

/** The two facing each other, with the result, or with how things stand by the scores so far. */
@Composable
private fun Sides(contest: Contest, match: Match) {
    val shown = match.result ?: contest.outcome(match)
    Column(Modifier.padding(horizontal = PageMargin).padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Side(contest, match, match.a.player, shown, shown?.scoreA, Alignment.Start)
            Num("VS", 17.sp, Modifier.padding(horizontal = 14.dp), color = Mai.palette.sub)
            Side(contest, match, match.b.player, shown, shown?.scoreB, Alignment.End)
        }
        if (match.result == null && shown != null) {
            val note = if (shown.winner == 0) "按录入的成绩，两人完全打平" else "按录入的成绩，${contest.nameOf(shown.winner)} 领先"
            Text(note, fontSize = 14.sp, color = Mai.palette.sub, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
private fun RowScope.Side(contest: Contest, match: Match, player: Int?, shown: Result?, score: Int?, side: Alignment.Horizontal) {
    val p = Mai.palette
    val isBehind = match.result != null && match.result.winner != player
    Column(Modifier.weight(1f), horizontalAlignment = side) {
        FitText(contest.nameOf(player), 26.sp, if (isBehind) p.sub else p.ink)
        if (score != null) {
            val color = if (shown?.winner == player) p.ink else p.sub
            val by = contest.event?.format?.decideBy ?: DecideBy.Total
            Box(Modifier.padding(top = 6.dp)) { if (by == DecideBy.Total) Rate(score, 20.sp, color = color) else Num("$score", 34.sp, color = color) }
        }
    }
}

/** What one of the two has played, next to the [other]. */
@Composable
private fun Scores(contest: Contest, match: Match, player: Int, other: Int, modifier: Modifier) {
    val p = Mai.palette
    val navigator = LocalNavigator.current
    val editor = rememberContestEditor()
    val event = contest.event ?: return
    val played = event.playedIn(match, player)
    val against = event.playedIn(match, other)
    Column(modifier.glass().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Column {
            Row { FlexText(contest.nameOf(player), 13.sp, p.sub, FontWeight.Bold) }
            if (played.isEmpty() && !match.isReady) Text("没有录入", fontSize = 14.sp, color = p.sub, modifier = Modifier.padding(top = 8.dp))
            played.forEach { one ->
                val isBetter = against.none { it.songId == one.songId && it.rate > one.rate }
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row { FlexText(one.title, 13.sp, p.sub) }
                        Rate(one.rate, 18.sp, Modifier.padding(top = 2.dp), color = if (isBetter) p.ink else p.sub)
                        Num("DX ${one.dx}", 12.sp, Modifier.padding(top = 2.dp), color = p.sub)
                    }
                    if (match.isReady) RemoveButton("删除 ${contest.nameOf(player)} 的 ${one.title}", Modifier.offset(x = 10.dp)) { editor.change { withoutScore(one.id) } }
                }
            }
        }
        if (match.isReady && played.size < event.songsOf(match).size) {
            Box(
                Modifier.padding(top = 14.dp).fillMaxWidth().height(42.dp).clip(RoundedCornerShape(8.dp)).background(p.ink.copy(alpha = 0.08f))
                    .clickable(role = Role.Button) { navigator.push(Route.ContestEntry(match = match.id, player = player)) }
                    .semantics { contentDescription = "录入 ${contest.nameOf(player)} 的成绩" },
                contentAlignment = Alignment.Center,
            ) { Text(if (played.isEmpty()) "录入成绩" else "录入其余的", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = p.ink) }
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
        Column(Modifier.fillMaxWidth().sheetBottom()) {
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
