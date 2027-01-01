package com.kevinxu.rimlight.ui.contest

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
        Column(Modifier.padding(horizontal = PageMargin).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(PaneGap)) {
            SideBySide(first = { PlayersPane(contest, it) }, second = { PoolPane(contest, it) })
            StartPane()
        }
    }
    if (contest.players.isEmpty()) return
    val last = maxOf(contest.played.maxOfOrNull { it.round } ?: 0, round)
    item(key = "rounds") {
        val navigator = LocalNavigator.current
        SectionTitle("成绩排名")
        ChoiceFlow(Modifier.padding(horizontal = PageMargin)) {
            for (one in 1..last) Choice("第 $one 轮", one == round, { onRound(one) })
            // Another one only makes sense after something has been played.
            if (contest.played.any { it.round == last }) Choice("+", false, { onRound(last + 1) })
        }
        PrimaryButton("录入成绩", { navigator.push(Route.ContestEntry(round)) }, Modifier.padding(horizontal = PageMargin).padding(top = 14.dp).fillMaxWidth())
    }
    val ranking = contest.ranking(round)
    item(key = "ranking") {
        if (ranking.isEmpty()) Note("这一轮还没有成绩。拍下机台的比赛成绩页，或者手动填写。", Modifier.padding(top = 16.dp))
        else Ranking(contest, ranking, onShow, Modifier.padding(top = PaneGap))
    }
}

@Composable
private fun PlayersPane(contest: Contest, modifier: Modifier) {
    val navigator = LocalNavigator.current
    val names = contest.players
    Pane({ navigator.push(Route.ContestPlayers) }, modifier) {
        PaneHeading("选手", if (names.isEmpty()) "先把参加的人加进来" else null)
        if (names.isEmpty()) return@Pane
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Bottom) {
            CountingNum(names.size, 40.sp, Modifier.opticalStart(40.sp))
            Text("人", fontSize = 14.sp, color = Mai.palette.sub, modifier = Modifier.padding(start = 5.dp, bottom = 7.dp))
        }
    }
}

@Composable
private fun PoolPane(contest: Contest, modifier: Modifier) {
    val navigator = LocalNavigator.current
    val library by LocalAppGraph.current.songs.library.collectAsStateWithLifecycle()
    val pools = contest.pools
    val songs = remember(pools, library) {
        library?.run { pools.flatMap { it.songs }.sortedByDescending { it.ds }.mapNotNull { byId[it.songId] }.distinct().take(3) }
    }
    val count = pools.sumOf { it.songs.size }
    val note = when {
        pools.isEmpty() -> "正赛从里面抽歌或选歌，可以不用"
        pools.size == 1 -> "$count 首"
        else -> "${pools.size} 个，共 $count 首"
    }
    Pane({ navigator.push(Route.ContestPools) }, modifier) {
        PaneHeading("曲池", note)
        if (count > 0) JacketRow(songs, 3, Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun StartPane() {
    val navigator = LocalNavigator.current
    Pane({ navigator.push(Route.ContestSetup) }) {
        PaneHeading("开始一场比赛", "刷分赛、淘汰赛、小组赛、瑞士轮")
        BracketFigure(lightColor(), Modifier.padding(top = 16.dp))
    }
}

/** The way eight players take to the final from both sides, and in [color] that of the one who wins. */
@Composable
private fun BracketFigure(color: Color, modifier: Modifier = Modifier) {
    val line = Mai.palette.ink.copy(alpha = 0.2f)
    Canvas(modifier.fillMaxWidth().height(58.dp)) {
        val stroke = 2.dp.toPx()
        // Three rounds on each side, and the final between them.
        val step = size.width / 7
        fun y(round: Int, match: Int) = (match + 0.5f) * size.height / (4 shr round)
        fun Path.way(round: Int, match: Int, isLeft: Boolean) {
            fun x(steps: Float) = if (isLeft) steps * step else size.width - steps * step
            moveTo(x(round.toFloat()), y(round, match))
            lineTo(x(round + 1f), y(round, match))
            if (round < 2) lineTo(x(round + 1f), y(round + 1, match / 2))
        }
        val pen = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // In one go, as the lines would show through each other where they meet.
        drawPath(Path().apply { for (isLeft in listOf(true, false)) for (round in 0..2) for (match in 0 until (4 shr round)) way(round, match, isLeft) }, line, style = pen)
        drawPath(Path().apply { for (round in 0..2) way(round, 2 shr round, isLeft = true) }, color, style = pen)
        drawCircle(color, 6.dp.toPx(), center)
    }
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
    item(key = "time") { TimeLeft(event) }
    item(key = "songs") {
        val navigator = LocalNavigator.current
        Block(Modifier.padding(top = 18.dp)) {
            Column(Modifier.padding(vertical = 8.dp)) {
                event.designated.forEach { song ->
                    SongLine(song.songId, song.title, { navigator.push(Route.SongDetail(song.songId)) }, margin = 18.dp) {
                        Num(song.level, 14.sp)
                        TypeMark(if (song.isDx) ChartType.DX else ChartType.SD)
                    }
                }
                Text(event.format.qualifyBy.note, fontSize = 13.sp, color = Mai.palette.sub, modifier = Modifier.padding(horizontal = 18.dp).padding(top = 4.dp, bottom = 8.dp))
            }
        }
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
    item(key = "ranking") {
        SectionTitle("刷分赛排名", trailing = "${ranking.count { it.isComplete }}/${contest.players.size}")
        if (ranking.isNotEmpty()) Ranking(contest, ranking, onShow, cut = event.format.mainSize, songs = event.designated.size)
    }
    // It takes days, so there will be more of both.
    item(key = "more") {
        Block(Modifier.padding(top = 24.dp)) {
            PlayersItem(contest)
            PoolItem(contest)
        }
    }
}

/** How long the qualifier still goes on, as time and as a part of all of it. */
@Composable
private fun TimeLeft(event: Event) {
    val now = rememberNow()
    val left = event.end?.let { it - now }
    val isOpen = left != null && left.isPositive()
    Column(Modifier.padding(horizontal = PageMargin).padding(top = 8.dp)) {
        Text(if (isOpen) "刷分赛还剩" else "刷分赛", fontSize = 14.sp, color = Mai.palette.sub)
        if (!isOpen) {
            Text("已经截止", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink, modifier = Modifier.padding(top = 2.dp))
            return@Column
        }
        Row(verticalAlignment = Alignment.Bottom) {
            left.parts().forEachIndexed { i, (number, unit) ->
                RollingNum(number, 46.sp, if (i == 0) Modifier.opticalStart(46.sp) else Modifier.padding(start = 10.dp))
                Text(unit, fontSize = 15.sp, color = Mai.palette.sub, modifier = Modifier.padding(start = 5.dp, bottom = 9.dp))
            }
        }
        val all = event.start?.let { event.end - it }
        if (all != null && all.isPositive()) Ruler((1 - left / all).toFloat().coerceIn(0f, 1f), lightColor(), Modifier.padding(top = 10.dp))
    }
}

/** [cut] is how many go on, and [songs] how many have to be played. */
@Composable
private fun Ranking(contest: Contest, ranking: List<Position>, onShow: (Position) -> Unit, modifier: Modifier = Modifier, cut: Int = 0, songs: Int = 0) {
    val p = Mai.palette
    fun isIn(one: Position) = one.isComplete && (cut == 0 || one.place <= cut)
    Block(modifier) {
        Column(Modifier.padding(vertical = 6.dp)) {
            ranking.forEachIndexed { i, one ->
                if (i > 0 && cut > 0 && isIn(ranking[i - 1]) && !isIn(one)) Cut("前 $cut 名进正赛")
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = one.songs.isNotEmpty(), role = Role.Button) { onShow(one) }
                        .heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val color = if (one.isComplete && one.place == 1) lightColor() else if (isIn(one)) p.ink else p.faint
                    Num(if (one.isComplete) "${one.place}" else "–", 24.sp, Modifier.width(38.dp), color = color)
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Row { FlexText(contest.nameOf(one.player), 16.sp, if (one.songs.isEmpty()) p.sub else p.ink, FontWeight.Medium) }
                        val note = if (one.isComplete) "${one.songs.size} 首 · DX ${one.dx}" else "打了 ${one.songs.size}/$songs 首"
                        Text(note, fontSize = 13.sp, color = p.sub, modifier = Modifier.padding(top = 2.dp))
                    }
                    if (one.songs.isNotEmpty()) Rate(one.rate, 18.sp, color = if (isIn(one)) p.ink else p.sub)
                }
            }
        }
    }
}

/** Where a table is cut in two: whoever is above goes on. */
@Composable
private fun Cut(text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        val color = lightColor()
        Box(Modifier.weight(1f).height(1.5.dp).background(color.copy(alpha = 0.45f)))
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = color)
        Box(Modifier.weight(1f).height(1.5.dp).background(color.copy(alpha = 0.45f)))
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
    item(key = "head") { if (bracket.isOver) Places(contest, bracket) else Progress(event, bracket) }
    val open = bracket.matches.filter { it.isReady }
    if (open.isNotEmpty()) {
        item(key = "open") { SectionTitle("现在可以打", trailing = "${open.size}") }
        items(open, key = { "open ${it.id}" }) { OpenMatch(contest, event, it) }
    }
    if (bracket.groupTables.isNotEmpty()) {
        item(key = "groups") {
            SectionTitle("小组积分")
            Column(verticalArrangement = Arrangement.spacedBy(PaneGap)) {
                bracket.groupTables.forEachIndexed { group, table -> Table(contest, table, event.format.perGroup, "${Bracket.nameOf(group)} 组") }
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
        // A single match has the same name as its section.
        val isNamed = matches.any { it.label != section.label }
        item(key = "section $section") { if (isNamed) SectionTitle(section.label) else Spacer(Modifier.height(PaneGap)) }
        val rounds = matches.groupBy { it.round }.entries.sortedByDescending { it.key }
        items(rounds, key = { "round $section ${it.key}" }) { (_, round) -> Round(contest, round) }
    }
    if (!bracket.isOver && event.format.usedKinds.any { event.format.rule(it).source.usesPool }) {
        val missing = event.format.usedKinds.firstNotNullOfOrNull { kind -> contest.lackOf(event.format.rule(kind))?.let { "${kind.label}：$it" } }
        item(key = "pool") { Block(Modifier.padding(top = 24.dp)) { PoolItem(contest, missing) } }
    }
    item(key = "format") { Note(event.format.summary, Modifier.padding(top = 28.dp)) }
}

/** How much of the current part of the event has been played. */
@Composable
private fun Progress(event: Event, bracket: Bracket) {
    val p = Mai.palette
    val real = bracket.matches.filterNot { it.isBye }
    // Swiss rounds are drawn one after the other, and the knockout that follows only once they are over.
    val current = real.filter { it.section == Section.Groups }.takeIf { all -> all.any { !it.isOver } }
        ?: real.filter { it.section == Section.Swiss }.let { all -> all.filter { it.round == all.last().round }.takeIf { round -> round.any { !it.isOver } } }
        ?: real.filterNot { it.section == Section.Groups || it.section == Section.Swiss }
    val label = when (current.firstOrNull()?.section) {
        Section.Groups -> "小组赛打完"
        Section.Swiss -> "瑞士轮第 ${current.first().round}/${event.format.swissRounds} 轮打完"
        else -> "淘汰赛打完"
    }
    val done = current.count { it.isOver }
    Column(Modifier.padding(horizontal = PageMargin).padding(top = 8.dp)) {
        Text(label, fontSize = 14.sp, color = p.sub)
        Row(verticalAlignment = Alignment.Bottom) {
            RollingNum("$done", 46.sp, Modifier.opticalStart(46.sp))
            Num("/${current.size}", 24.sp, Modifier.padding(start = 3.dp, bottom = 5.dp), color = p.sub)
            Text("场", fontSize = 15.sp, color = p.sub, modifier = Modifier.padding(start = 5.dp, bottom = 9.dp))
        }
        Ruler(done / current.size.coerceAtLeast(1).toFloat(), lightColor(), Modifier.padding(top = 10.dp))
    }
}

/** The winner, and below those who came next. */
@Composable
private fun Places(contest: Contest, bracket: Bracket) {
    val p = Mai.palette
    val first = bracket.places.first()
    Column(Modifier.padding(horizontal = PageMargin).padding(top = 8.dp)) {
        Text(first.first, fontSize = 14.sp, color = p.sub)
        Text(contest.nameOf(first.second), fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold, color = p.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    val rest = bracket.places.drop(1)
    if (rest.isEmpty()) return
    // Those of the junior bracket have longer names.
    val width = if (rest.all { it.first.length == 2 }) 56.dp else 96.dp
    Block(Modifier.padding(top = 16.dp)) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
            rest.forEach { (place, player) ->
                Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(place, fontSize = 14.sp, color = p.sub, modifier = Modifier.width(width))
                    FlexText(contest.nameOf(player), 18.sp, p.ink, FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun Table(contest: Contest, table: List<Standing>, cut: Int, title: String? = null) {
    val p = Mai.palette
    Block {
        Column(Modifier.padding(vertical = 8.dp)) {
            if (title != null) Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.sub, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
            table.forEachIndexed { i, one ->
                if (cut in 1..i && i == cut) Cut("前 $cut 名晋级")
                val color = if (cut == 0 || i < cut) p.ink else p.sub
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Num("${i + 1}", 17.sp, Modifier.width(30.dp), color = color)
                    Row(Modifier.weight(1f).padding(end = 12.dp)) { FlexText(contest.nameOf(one.player), 15.sp, color, FontWeight.Medium) }
                    Text("${one.points} 胜 ${one.losses} 负", fontSize = 14.sp, color = p.sub)
                }
            }
        }
    }
}

/** A match that can be played, the two facing each other, with the songs settled so far. */
@Composable
private fun OpenMatch(contest: Contest, event: Event, match: Match) {
    val navigator = LocalNavigator.current
    val p = Mai.palette
    val songs = event.songsOf(match)
    Pane({ navigator.push(Route.ContestMatch(match.id)) }, Modifier.padding(horizontal = PageMargin).padding(bottom = PaneGap)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(match.label, fontSize = 13.sp, color = p.sub, modifier = Modifier.weight(1f))
            Chevron()
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { FitText(contest.nameOf(match.a), 20.sp, p.ink) }
            Num("VS", 15.sp, Modifier.padding(horizontal = 12.dp), color = lightColor())
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { FitText(contest.nameOf(match.b), 20.sp, p.ink) }
        }
        if (songs.any { it != null }) {
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { songs.forEach { Jacket(it?.songId, 44.dp) } }
        }
    }
}

/** The matches of one round, one below the other. */
@Composable
private fun Round(contest: Contest, matches: List<Match>) {
    val navigator = LocalNavigator.current
    Block(Modifier.padding(bottom = PaneGap)) {
        Column(Modifier.padding(vertical = 8.dp)) {
            matches.forEach { match ->
                // Nothing to tell yet but that it is going to be.
                if (match.a.player == null && match.b.player == null) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(match.label, fontSize = 15.sp, color = Mai.palette.ink, modifier = Modifier.weight(1f))
                        Text("待定", fontSize = 15.sp, color = Mai.palette.faint)
                    }
                    return@forEach
                }
                Column(
                    Modifier.fillMaxWidth()
                        .clickable(enabled = match.result != null, role = Role.Button) { navigator.push(Route.ContestMatch(match.id)) }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Text(match.label, fontSize = 13.sp, color = Mai.palette.sub)
                    SideLine(contest, match, match.a, match.result?.scoreA, Modifier.padding(top = 5.dp))
                    SideLine(contest, match, match.b, match.result?.scoreB, Modifier.padding(top = 3.dp))
                }
            }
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

/** The two largest units there are any of, as numbers with their names. */
private fun Duration.parts(): List<Pair<String, String>> = toComponents { days, hours, minutes, _, _ ->
    when {
        days > 0 -> listOf("$days" to "天", "$hours" to "小时")
        hours > 0 -> listOf("$hours" to "小时", "$minutes" to "分")
        else -> listOf("${minutes.coerceAtLeast(1)}" to "分钟")
    }
}
