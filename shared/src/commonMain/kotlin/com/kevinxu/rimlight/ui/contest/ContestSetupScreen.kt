package com.kevinxu.rimlight.ui.contest

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.contest.Contest
import com.kevinxu.rimlight.data.contest.DecideBy
import com.kevinxu.rimlight.data.contest.Designated
import com.kevinxu.rimlight.data.contest.Format
import com.kevinxu.rimlight.data.contest.QualifyBy
import com.kevinxu.rimlight.data.contest.RoundKind
import com.kevinxu.rimlight.data.contest.Seeding
import com.kevinxu.rimlight.data.contest.SongRule
import com.kevinxu.rimlight.data.contest.SongSource
import com.kevinxu.rimlight.data.contest.Stage
import com.kevinxu.rimlight.data.model.ChartType
import com.kevinxu.rimlight.data.model.Song
import com.kevinxu.rimlight.data.remote.AppJson
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.songs.toggle
import com.kevinxu.rimlight.ui.theme.Mai
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

private val SizeChoices = listOf(0, 4, 8, 12, 16, 24, 32)

private inline fun <reified T> jsonSaver() = Saver<T, String>({ AppJson.encodeToString(it) }, { AppJson.decodeFromString(it) })

/** Everything that has to be settled before an event can start. */
@Composable
fun ContestSetupScreen() {
    val graph = LocalAppGraph.current
    val navigator = LocalNavigator.current
    val editor = rememberContestEditor()
    val contest by graph.contest.contest.collectAsStateWithLifecycle()
    val library by graph.songs.library.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    var format by rememberSaveable(stateSaver = jsonSaver()) { mutableStateOf(Format.Presets.first().second) }
    var designated by rememberSaveable(stateSaver = jsonSaver()) { mutableStateOf(listOf<Designated>()) }
    var length by rememberSaveable { mutableIntStateOf(7) }
    // What a sheet is open for.
    var picking by remember { mutableStateOf<String?>(null) }
    var ruling by remember { mutableStateOf<RoundKind?>(null) }

    val players = contest?.players?.size ?: 0
    val isQualifying = format.seeding == Seeding.Qualifier

    fun designate(level: String, song: Song) {
        designated = designated.filter { it.level != level } + Designated(level, song.id, song.shownTitle, song.type == ChartType.DX)
    }

    fun start() {
        val settled = format
        if (isQualifying) {
            val now = Clock.System.now()
            editor.change({ navigator.pop() }) { withQualifier(settled, designated, now, now + length.days) }
        } else {
            editor.change({ navigator.pop() }) { withEvent(settled) }
        }
    }

    SubPage(
        "开始比赛",
        maxWidth = FormWidth,
        dialogs = {
            SongSheet(picking != null, { picking = null }, picking) { song, _ ->
                picking?.let { designate(it, song) }
                picking = null
            }
            RuleSheet(
                ruling,
                format,
                contest ?: Contest(),
                isBig = { it in settings.bigDraws },
                onBig = { kind -> graph.settings.update { it.copy(bigDraws = it.bigDraws.toggle(kind)) } },
            ) { kind, rule ->
                if (kind == null) ruling = null else format = format.copy(rules = format.rules + (kind to rule))
            }
        },
    ) {
        part("预设", top = 10.dp) {
            Format.Presets.forEach { (name, preset) -> Choice(name, format == preset, { format = preset }) }
        }
        part("种子顺序") { Seeding.entries.forEach { one -> Choice(one.label, format.seeding == one, { format = format.copy(seeding = one) }) } }
        if (isQualifying) {
            part("指定曲的等级") {
                Format.Levels.forEach { level ->
                    val chosen = format.qualifierLevels
                    Choice(level, level in chosen, {
                        format = format.copy(qualifierLevels = Format.Levels.filter { if (it == level) it !in chosen else it in chosen })
                    })
                }
            }
            item(key = "designated") {
                val open = format.qualifierLevels.filter { level -> designated.none { it.level == level } }
                if (format.qualifierLevels.isNotEmpty()) Block(Modifier.padding(top = PaneGap)) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        format.qualifierLevels.forEach { level ->
                            val song = designated.firstOrNull { it.level == level }
                            SongLine(song?.songId, song?.title ?: "选择指定曲", { picking = level }, margin = 18.dp) {
                                Num(level, 14.sp)
                                if (song != null) TypeMark(if (song.isDx) ChartType.DX else ChartType.SD)
                            }
                        }
                    }
                }
                if (open.isNotEmpty()) {
                    SmallButton(
                        {
                            open.forEach { level ->
                                library?.songs.orEmpty().filter { song -> song.chartsAt(level).isNotEmpty() && designated.none { it.songId == song.id } }
                                    .randomOrNull()?.let { designate(level, it) }
                            }
                        },
                        Modifier.padding(horizontal = PageMargin).padding(top = PaneGap),
                    ) { Text("其余的随机抽", fontSize = 14.sp, color = Mai.palette.ink) }
                }
            }
            part("计分") { QualifyBy.entries.forEach { one -> Choice(one.label, format.qualifyBy == one, { format = format.copy(qualifyBy = one) }) } }
            item(key = "qualifyBy") { Note(format.qualifyBy.note, Modifier.padding(top = 8.dp)) }
            part("持续") { listOf(3, 7, 14).forEach { Choice("$it 天", length == it, { length = it }) } }
        }

        part("正赛人数") {
            SizeChoices.forEach { size -> Choice(if (size == 0) "全部" else "$size", format.mainSize == size, { format = format.copy(mainSize = size) }) }
        }
        part("赛制") { Stage.entries.forEach { one -> Choice(one.label, format.stage == one, { format = format.copy(stage = one) }) } }
        item(key = "stage") {
            Block(Modifier.padding(top = PaneGap)) { StageItems(format) { format = it } }
        }
        part("一场的胜负看") { DecideBy.entries.forEach { one -> Choice(one.label, format.decideBy == one, { format = format.copy(decideBy = one) }) } }
        item(key = "rules") {
            PartTitle("每场打什么", 24.dp, Modifier.padding(horizontal = PageMargin))
            Block {
                format.usedKinds.forEach { kind ->
                    val rule = format.rule(kind)
                    // There is still time to add some, but nobody should find out only when they are to be drawn.
                    val note = contest?.run { listOfNotNull(describe(rule), lackOf(rule)).joinToString("，") }
                    LineItem(kind.label, note = note, onClick = { ruling = kind }) { Chevron() }
                }
            }
            if (format.usedKinds.any { format.rule(it).source.usesPool }) {
                Block(Modifier.padding(top = PaneGap)) { contest?.let { PoolItem(it) } }
            }
        }
        item(key = "start") {
            // Who gets through the qualifier is only known at its end.
            val problem = if (isQualifying) {
                val open = format.qualifierLevels.filter { level -> designated.none { it.level == level } }
                if (format.qualifierLevels.isEmpty()) format.problem(players) else if (open.isNotEmpty()) "还差 ${open.joinToString("、")} 的指定曲" else null
            } else {
                format.problem(players)
            }
            Note(problem ?: "$players 名选手 · ${format.summary}", Modifier.padding(top = 26.dp))
            PrimaryButton(if (isQualifying) "开始刷分赛" else "开始正赛", ::start, Modifier.padding(horizontal = PageMargin).padding(top = 12.dp).fillMaxWidth())
        }
    }
}

private fun LazyListScope.part(title: String, top: Dp = 24.dp, choices: @Composable () -> Unit) = item(key = title) {
    PartTitle(title, top, Modifier.padding(horizontal = PageMargin))
    ChoiceFlow(Modifier.padding(horizontal = PageMargin)) { choices() }
}

/** What there is to settle about one [Stage] and not about others. */
@Composable
private fun StageItems(format: Format, onChange: (Format) -> Unit) {
    fun step(range: IntRange, value: Int, by: Int, change: (Int) -> Format): (() -> Unit)? = (value + by).takeIf { it in range }?.let { { onChange(change(it)) } }

    if (format.stage == Stage.Groups) {
        StepItem("组数", "${format.groups}", step(2..8, format.groups, -1) { format.copy(groups = it) }, step(2..8, format.groups, 1) { format.copy(groups = it) })
        StepItem(
            "每组晋级",
            "${format.perGroup}",
            step(1..4, format.perGroup, -1) { format.copy(perGroup = it) },
            step(1..4, format.perGroup, 1) { format.copy(perGroup = it) },
        )
    }
    if (format.stage == Stage.Swiss) {
        StepItem(
            "轮数",
            "${format.swissRounds}",
            step(2..9, format.swissRounds, -1) { format.copy(swissRounds = it) },
            step(2..9, format.swissRounds, 1) { format.copy(swissRounds = it) },
        )
        val cuts = listOf(0, 4, 8, 16)
        val at = cuts.indexOf(format.swissCut)
        StepItem(
            "之后晋级淘汰赛",
            if (format.swissCut == 0) "不打" else "${format.swissCut}",
            cuts.getOrNull(at - 1)?.let { { onChange(format.copy(swissCut = it)) } },
            cuts.getOrNull(at + 1)?.let { { onChange(format.copy(swissCut = it)) } },
        )
    }
    if (!format.stage.isKnockout && format.hasKnockout) {
        ToggleItem("淘汰赛打双败", format.knockout == Stage.Double, { onChange(format.copy(knockout = if (it) Stage.Double else Stage.Single)) })
    }
    if (format.hasKnockout) {
        if (format.knockoutKind == Stage.Single) {
            ToggleItem("季军赛", format.thirdPlace, { onChange(format.copy(thirdPlace = it)) }, note = "两位半决赛的负者再打一场")
        } else {
            ToggleItem("总决赛可以加赛", format.finalReset, { onChange(format.copy(finalReset = it)) }, note = "败者组来的选手要赢两次")
        }
    }
    if (format.mainSize > 0) {
        ToggleItem("初级组", format.junior, { onChange(format.copy(junior = it)) }, note = "没进正赛的选手之间另打一组淘汰赛")
    }
}

/** Songs for the matches of one [kind]. [onChange] with null closes it. Whether they are drawn with a show is up to [onBig]. */
@Composable
private fun RuleSheet(
    kind: RoundKind?,
    format: Format,
    contest: Contest,
    isBig: (RoundKind) -> Boolean,
    onBig: (RoundKind) -> Unit,
    onChange: (RoundKind?, SongRule) -> Unit,
) {
    // Stays while the sheet moves out.
    var latest by remember { mutableStateOf(RoundKind.Early) }
    if (kind != null) latest = kind
    val rule = format.rule(latest)
    Sheet(kind != null, { onChange(null, rule) }) {
        val change = { new: SongRule -> onChange(latest, new) }
        Column(Modifier.fillMaxWidth().sheetBottom()) {
            Text(latest.label, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink)
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("曲数", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink, modifier = Modifier.weight(1f))
                Steps(
                    "曲数",
                    "${rule.count}",
                    { change(rule.copy(count = rule.count - 1)) }.takeIf { rule.count > 1 },
                    { change(rule.copy(count = rule.count + 1)) }.takeIf { rule.count < Format.MOST_SONGS },
                )
            }
            PartTitle("选曲", top = 14.dp)
            // Nobody wants just anything from the whole library.
            val choose = { source: SongSource -> change(rule.copy(source = source, level = if (source == SongSource.Library) rule.level ?: Format().rule(latest).level else rule.level)) }
            ChoiceFlow { SongSource.entries.forEach { Choice(it.label, rule.source == it, { choose(it) }) } }
            Text(rule.source.note, fontSize = 14.sp, color = Mai.palette.sub, modifier = Modifier.padding(top = 8.dp))
            val pool = contest.poolOf(rule)
            if (rule.source.usesPool) {
                PartTitle("曲池")
                if (pool == null) Text("还没有，可以在上一页里新建", fontSize = 14.sp, color = Mai.palette.sub)
                else ChoiceFlow { contest.pools.forEach { Choice(it.name, it.id == pool.id, { change(rule.copy(pool = it.id)) }) } }
            }
            PartTitle("等级")
            ChoiceFlow {
                if (rule.source != SongSource.Library) Choice("不限", rule.level == null, { change(rule.copy(level = null)) })
                Format.Levels.forEach { level ->
                    val count = pool?.songs.orEmpty().count { it.level == level }
                    Choice(if (count == 0) level else "$level × $count", rule.level == level, { change(rule.copy(level = level)) })
                }
            }
            if (rule.source.isDrawn) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 16.dp).toggleable(isBig(latest), role = Role.Switch) { onBig(latest) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 16.dp)) {
                        Text("更有冲击的抽歌动画", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink)
                        Text("曲绘逐个熄灭，剩两首时先出定数", fontSize = 13.sp, color = Mai.palette.sub, modifier = Modifier.padding(top = 3.dp))
                    }
                    Switch(checked = isBig(latest), onCheckedChange = null)
                }
            }
        }
    }
}

@Composable
private fun PartTitle(text: String, top: Dp = 20.dp, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = top, bottom = 10.dp), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink)
