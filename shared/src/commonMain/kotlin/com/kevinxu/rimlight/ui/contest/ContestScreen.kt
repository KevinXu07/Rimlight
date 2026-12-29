package com.kevinxu.rimlight.ui.contest

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.contest.Bracket
import com.kevinxu.rimlight.data.contest.Contest
import com.kevinxu.rimlight.data.contest.DecideBy
import com.kevinxu.rimlight.data.contest.Event
import com.kevinxu.rimlight.data.contest.Match
import com.kevinxu.rimlight.data.contest.Played
import com.kevinxu.rimlight.data.contest.Position
import com.kevinxu.rimlight.data.contest.QualifyBy
import com.kevinxu.rimlight.data.contest.Seat
import com.kevinxu.rimlight.data.contest.Section
import com.kevinxu.rimlight.data.contest.Standing
import com.kevinxu.rimlight.data.model.ChartType
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.navigation.Route
import com.kevinxu.rimlight.ui.theme.Mai
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The contest as it stands: a ranking in between events, the qualifier, or the matches. */
@Composable
fun ContestScreen() {
    val editor = rememberContestEditor()
    val state by LocalAppGraph.current.contest.contest.collectAsStateWithLifecycle()
    val contest = state
    var isEnding by remember { mutableStateOf(false) }
    // Whose songs are being looked at, and which of them those are.
    var shown by remember { mutableStateOf<Position?>(null) }
    var round by rememberSaveable { mutableIntStateOf(1) }

    SubPage(
        "比赛",
        actions = { if (contest?.event != null) TextAction("结束比赛", { isEnding = true }, Modifier.padding(end = 10.dp)) },
        dialogs = {
            Question(isEnding, "结束这场比赛？", "对阵、选曲和这场比赛里录入的成绩都会清掉，选手和曲池会留着。", { isEnding = false }) {
                QuietButton("取消", { isEnding = false }, Modifier.weight(1f))
                PrimaryButton("结束", { isEnding = false; editor.change { withoutEvent() } }, Modifier.weight(1f))
            }
            PlayedSheet(contest, shown, onDismiss = { shown = null }) { played ->
                editor.change { withoutScore(played.id) }
                shown = null
            }
        },
    ) {
        val event = contest?.event
        val bracket = event?.bracket
        when {
            contest == null -> Unit
            bracket != null -> mainStage(contest, event, bracket)
            event != null -> qualifier(contest, event) { shown = it }
            else -> between(contest, round, { round = it }) { shown = it }
        }
    }
}

private fun LazyListScope.between(contest: Contest, round: Int, onRound: (Int) -> Unit, onShow: (Position) -> Unit) {
    item(key = "begin") {
        val navigator = LocalNavigator.current
        Block(Modifier.padding(top = 12.dp)) {
            PlayersItem(contest)
            PoolItem(contest)
            LineItem("开始一场比赛", note = "刷分赛、淘汰赛、小组赛、瑞士轮", onClick = { navigator.push(Route.ContestSetup) }) { Chevron() }
        }
    }
    if (contest.players.isEmpty()) return
    val last = maxOf(contest.played.maxOfOrNull { it.round } ?: 0, round)
    item(key = "ranking") {
        val navigator = LocalNavigator.current
        SectionTitle("成绩排名", top = 32.dp)
        ChoiceFlow(Modifier.padding(horizontal = PageMargin)) {
            for (one in 1..last) Choice("第 $one 轮", one == round, { onRound(one) })
            // Another one only makes sense after something has been played.
            if (contest.played.any { it.round == last }) Choice("+", false, { onRound(last + 1) })
        }
        PrimaryButton("录入成绩", { navigator.push(Route.ContestEntry(round)) }, Modifier.padding(horizontal = PageMargin).padding(top = 14.dp, bottom = 8.dp).fillMaxWidth())
    }
    val ranking = contest.ranking(round)
    if (ranking.isEmpty()) item(key = "none") { Note("这一轮还没有成绩。拍下机台的比赛成绩页，或者手动填写。", Modifier.padding(top = 16.dp)) }
    ranking(contest, ranking, onShow)
}

@Composable
private fun PlayersItem(contest: Contest) {
    val navigator = LocalNavigator.current
    LineItem("选手", note = if (contest.players.isEmpty()) "先把参加的人加进来" else null, onClick = { navigator.push(Route.ContestPlayers) }) {
        Counted(contest.players.size)
    }
}

/** Leads to the pools. Says what is in them, unless something is [missing]. */
@Composable
internal fun PoolItem(contest: Contest, missing: String? = null) {
    val navigator = LocalNavigator.current
    val pools = contest.pools
    val there = when (pools.size) {
        0 -> "正赛从里面抽歌或选歌，可以不用"
        1 -> "${pools.single().songs.size} 首"
        else -> pools.joinToString("　") { "${it.name} × ${it.songs.size}" }
    }
    LineItem("曲池", note = missing ?: there, onClick = { navigator.push(Route.ContestPools) }) { Chevron() }
}

@Composable
private fun Counted(count: Int) = Row(verticalAlignment = Alignment.CenterVertically) {
    if (count > 0) Num("$count", 17.sp, Modifier.padding(end = 8.dp), color = Mai.palette.sub)
    Chevron()
}

private fun LazyListScope.qualifier(contest: Contest, event: Event, onShow: (Position) -> Unit) {
    val ranking = contest.qualifierRanking()
    item(key = "time") {
        val left = event.end?.let { it - rememberNow() }
        Column(Modifier.padding(horizontal = PageMargin).padding(top = 12.dp)) {
            Text(if (left != null && left.isPositive()) "刷分赛还剩" else "刷分赛", fontSize = 14.sp, color = Mai.palette.sub)
            val text = if (left != null && left.isPositive()) left.label() else "已经截止"
            Text(text, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink, modifier = Modifier.padding(top = 2.dp))
        }
    }
    item(key = "songs") {
        val navigator = LocalNavigator.current
        Block(Modifier.padding(top = 14.dp)) {
            Column(Modifier.padding(vertical = 6.dp)) {
                event.designated.forEach { song ->
                    SongLine(song.songId, song.title, { navigator.push(Route.SongDetail(song.songId)) }, margin = 14.dp) {
                        Num(song.level, 14.sp)
                        TypeMark(if (song.isDx) ChartType.DX else ChartType.SD)
                    }
                }
            }
        }
        Note(event.format.qualifyBy.note, Modifier.padding(top = 10.dp))
    }
    item(key = "do") {
        val navigator = LocalNavigator.current
        val editor = rememberContestEditor()
        var isAsking by remember { mutableStateOf(false) }
        val complete = ranking.count { it.isComplete }
        Row(Modifier.padding(horizontal = PageMargin).padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton("开始正赛", { isAsking = true }, Modifier.weight(1f))
            PrimaryButton("录入成绩", { navigator.push(Route.ContestEntry()) }, Modifier.weight(1f))
        }
        val count = event.format.mainCount(complete)
        val summary = event.format.problem(complete) ?: buildString {
            append("$complete 人打完了全部指定曲，前 $count 名进正赛。之后不能再录入刷分赛成绩。")
        }
        Question(isAsking, "开始正赛？", summary, { isAsking = false }) {
            QuietButton("取消", { isAsking = false }, Modifier.weight(1f))
            if (event.format.problem(complete) == null) {
                PrimaryButton("开始", { isAsking = false; editor.change { withMainStage() } }, Modifier.weight(1f))
            }
        }
    }
    // It takes days, so there will be more of both.
    item(key = "more") {
        Block(Modifier.padding(top = 20.dp)) {
            PlayersItem(contest)
            PoolItem(contest)
        }
    }
    item(key = "ranking") { SectionTitle("刷分赛排名", trailing = "${ranking.count { it.isComplete }}/${contest.players.size}") }
    ranking(contest, ranking, onShow, cut = event.format.mainSize, songs = event.designated.size)
}

/** [cut] is how many go on, and [songs] how many have to be played. */
private fun LazyListScope.ranking(contest: Contest, ranking: List<Position>, onShow: (Position) -> Unit, cut: Int = 0, songs: Int = 0) {
    items(ranking, key = { "player ${it.player}" }) { one ->
        val p = Mai.palette
        val isIn = one.isComplete && (cut == 0 || one.place <= cut)
        Row(
            Modifier.fillMaxWidth().clickable(enabled = one.songs.isNotEmpty(), role = Role.Button) { onShow(one) }
                .heightIn(min = 60.dp).padding(horizontal = PageMargin, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Num(if (one.isComplete) "${one.place}" else "–", 22.sp, Modifier.width(40.dp), color = if (isIn) p.ink else p.faint)
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Row { FlexText(contest.nameOf(one.player), 16.sp, if (one.songs.isEmpty()) p.sub else p.ink, FontWeight.Medium) }
                val note = if (one.isComplete) "${one.songs.size} 首 · DX ${one.dx}" else "打了 ${one.songs.size}/$songs 首"
                Text(note, fontSize = 13.sp, color = p.sub, modifier = Modifier.padding(top = 2.dp))
            }
            if (one.songs.isNotEmpty()) Rate(one.rate, 18.sp, color = if (isIn) p.ink else p.sub)
        }
    }
}

/** The songs somebody is ranked by. */
@Composable
private fun PlayedSheet(contest: Contest?, shown: Position?, onDismiss: () -> Unit, onRemove: (Played) -> Unit) {
    // Stays while the sheet moves out.
    var latest by remember { mutableStateOf(shown) }
    if (shown != null) latest = shown
    val isCredit = contest?.event?.format?.qualifyBy == QualifyBy.BestCredit
    Sheet(shown != null, onDismiss) {
        val position = latest ?: return@Sheet
        Column(Modifier.fillMaxWidth().sheetBottom()) {
            Text(contest?.nameOf(position.player).orEmpty(), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink)
            Row(Modifier.padding(top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Rate(position.rate, 15.sp, color = Mai.palette.sub)
                Num("DX ${position.dx}", 15.sp, color = Mai.palette.sub)
            }
            position.songs.forEach { PlayedLine(it, margin = 0.dp) { onRemove(it) } }
            if (isCredit) Text("删掉一首，同一局的都会删掉", fontSize = 13.sp, color = Mai.palette.sub, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

private fun LazyListScope.mainStage(contest: Contest, event: Event, bracket: Bracket) {
    if (bracket.isOver) {
        item(key = "places") { Places(contest, bracket) }
    }
    val open = bracket.matches.filter { it.isReady }
    if (open.isNotEmpty()) {
        item(key = "open") { SectionTitle("现在可以打", top = 14.dp, trailing = "${open.size}") }
        items(open, key = { "open ${it.id}" }) { MatchBlock(contest, it) }
    }
    if (bracket.groupTables.isNotEmpty()) {
        item(key = "groups") {
            SectionTitle("小组积分")
            bracket.groupTables.forEachIndexed { group, table ->
                BlockTitle("${Bracket.nameOf(group)} 组", top = if (group == 0) 0.dp else 18.dp)
                Table(contest, table, event.format.perGroup)
            }
        }
    }
    val swiss = bracket.swissTable()
    if (swiss.isNotEmpty()) {
        item(key = "swiss") {
            SectionTitle("瑞士轮积分")
            Table(contest, swiss, event.format.swissCut)
        }
    }
    Section.entries.reversed().forEach { section ->
        // What comes next is of more interest than what was at first. Nobody has to see the matches that never were.
        val matches = bracket.matches.filter { it.section == section && !it.isReady && !(it.isBye && it.winner == null) }
        if (matches.isEmpty()) return@forEach
        item(key = "section $section") { SectionTitle(section.label) }
        items(matches.sortedByDescending { it.round }, key = { "match ${it.id}" }) { MatchBlock(contest, it) }
    }
    if (!bracket.isOver && event.format.usedKinds.any { event.format.rule(it).source.usesPool }) {
        val missing = event.format.usedKinds.firstNotNullOfOrNull { kind -> contest.lackOf(event.format.rule(kind))?.let { "${kind.label}：$it" } }
        item(key = "pool") { Block(Modifier.padding(top = 20.dp)) { PoolItem(contest, missing) } }
    }
    item(key = "format") { Note(event.format.summary, Modifier.padding(top = 28.dp)) }
}

@Composable
private fun Places(contest: Contest, bracket: Bracket) {
    val p = Mai.palette
    // Those of the junior bracket have longer names.
    val width = if (bracket.places.all { it.first.length == 2 }) 56.dp else 96.dp
    Column(Modifier.padding(horizontal = PageMargin).padding(top = 12.dp)) {
        bracket.places.forEachIndexed { i, (place, player) ->
            Row(Modifier.padding(top = if (i == 0) 0.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(place, fontSize = 14.sp, color = p.sub, modifier = Modifier.width(width))
                FlexText(contest.nameOf(player), if (i == 0) 34.sp else 20.sp, p.ink, FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun Table(contest: Contest, table: List<Standing>, cut: Int) {
    val p = Mai.palette
    Block {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            table.forEachIndexed { i, one ->
                val color = if (cut == 0 || i < cut) p.ink else p.sub
                Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Num("${i + 1}", 16.sp, Modifier.width(30.dp), color = color)
                    Text(contest.nameOf(one.player), fontSize = 15.sp, color = color, maxLines = 1, modifier = Modifier.weight(1f))
                    Text("${one.points} 胜 ${one.losses} 负", fontSize = 14.sp, color = p.sub)
                }
            }
        }
    }
}

@Composable
private fun MatchBlock(contest: Contest, match: Match) {
    val navigator = LocalNavigator.current
    val p = Mai.palette
    Block(Modifier.padding(bottom = 8.dp)) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(enabled = match.isReady || match.result != null, role = Role.Button) { navigator.push(Route.ContestMatch(match.id)) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(match.label, fontSize = 13.sp, color = p.sub)
                SideLine(contest, match, match.a, match.result?.scoreA, Modifier.padding(top = 6.dp))
                SideLine(contest, match, match.b, match.result?.scoreB, Modifier.padding(top = 4.dp))
            }
            if (match.isReady) Chevron(Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
private fun SideLine(contest: Contest, match: Match, seat: Seat, score: Int?, modifier: Modifier) {
    val p = Mai.palette
    val hasLost = match.result != null && match.winner != seat.player
    Row(modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        val weight = if (match.result != null && !hasLost) FontWeight.Bold else FontWeight.Medium
        Box(Modifier.weight(1f)) {
            Row { FlexText(contest.nameOf(seat), 16.sp, if (seat.player == null) p.faint else if (hasLost) p.sub else p.ink, weight) }
        }
        if (score != null) MatchScore(score, contest.event?.format?.decideBy ?: DecideBy.Total, if (hasLost) p.sub else p.ink)
    }
}

@Composable
internal fun MatchScore(score: Int, by: DecideBy, color: Color) =
    if (by == DecideBy.Total) Rate(score, 15.sp, color = color) else Num("$score", 17.sp, color = color)

internal fun Contest.nameOf(seat: Seat): String = when (seat) {
    Seat.Open -> "待定"
    Seat.Empty -> "轮空"
    else -> nameOf(seat.player)
}

/** The time, often enough for a countdown in minutes. */
@Composable
private fun rememberNow(): Instant {
    val now by produceState(Clock.System.now()) {
        while (true) {
            delay(20.seconds)
            value = Clock.System.now()
        }
    }
    return now
}

private fun Duration.label(): String = toComponents { days, hours, minutes, _, _ ->
    when {
        days > 0 -> "$days 天 $hours 小时"
        hours > 0 -> "$hours 小时 $minutes 分"
        else -> "${minutes.coerceAtLeast(1)} 分钟"
    }
}
