package com.kevinxu.rimlight.ui.contest

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.LocalPlatformContext
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.contest.SongSource
import com.kevinxu.rimlight.data.model.SongHit
import com.kevinxu.rimlight.data.model.pick
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.theme.Mai
import com.kevinxu.rimlight.ui.tools.Covers
import com.kevinxu.rimlight.ui.tools.DECK
import com.kevinxu.rimlight.ui.tools.Reel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text

/** Draws the song at a [place] of a match, for everybody to see. Held sideways, the jackets take up the whole screen. */
@Composable
fun ContestDrawScreen(id: String, place: Int) {
    val graph = LocalAppGraph.current
    val navigator = LocalNavigator.current
    val context = LocalPlatformContext.current
    val scope = rememberCoroutineScope()
    val editor = rememberContestEditor()
    val state by graph.contest.contest.collectAsStateWithLifecycle()
    val library by graph.songs.library.collectAsStateWithLifecycle()
    val event = state?.event
    val match = event?.bracket?.matches?.firstOrNull { it.id == id }
    val rule = match?.let { event.format.rule(it.kind) }

    val pool = remember(state, library, rule) {
        if (match == null || rule == null) return@remember emptyList()
        val here = event.songsOf(match).filterIndexed { i, _ -> i != place }.filterNotNull()
        val all = library?.songs.orEmpty().flatMap { song -> song.chartsAt(rule.level).map { SongHit(song, it) } }
        val allowed = if (rule.source == SongSource.Library) all else {
            all.filter { hit -> state?.pool.orEmpty().any { it.songId == hit.song.id && it.difficulty == hit.chart.index } }
        }.filterNot { hit -> here.any { it.songId == hit.song.id } }
        // Something new, as long as there is something new.
        val before = event.songs.filterKeys { it != id }.values.flatten().filterNotNull().map { it.songId }.toSet()
        allowed.filterNot { it.song.id in before }.ifEmpty { allowed }
    }

    var drawn by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var latest by remember { mutableStateOf<SongHit?>(null) }
    var loaded by remember { mutableStateOf<Int?>(null) }
    val reel = remember { Reel() }

    fun draw() {
        if (reel.rolling) return
        val hit = pool.pick(drawn) ?: return
        drawn = drawn + hit.song.id
        latest = hit
        reel.rolling = true
        scope.launch { reel.roll(coversAtHand(context, pool.map { it.song }, library?.songs.orEmpty(), DECK), hit.song) { loaded == hit.song.id } }
    }

    LaunchedEffect(library != null) {
        val songs = library?.songs ?: return@LaunchedEffect
        if (pool.isEmpty()) return@LaunchedEffect
        reel.fill(coversAtHand(context, pool.map { it.song }, songs, DECK), null)
        // Once the page has slid in.
        delay(420)
        if (latest == null) draw()
    }

    val height = LocalWindowInfo.current.containerDpSize.height
    val isSideways = height < 480.dp
    SubPageFrame("第 ${place + 1} 首 · ${rule?.level.orEmpty()}") {
        if (match == null || !match.isReady) return@SubPageFrame EmptyNote("这场对局已经不在了")
        if (pool.isEmpty()) {
            return@SubPageFrame EmptyNote(
                if (rule?.source == SongSource.Library) "曲库里没有 ${rule.level}" else "曲池里没有可抽的 ${rule?.level}",
                message = if (rule?.source == SongSource.Library) null else "先在曲池里加几首这个等级的歌。比赛开始后也可以加。",
            )
        }
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center) {
            val size = if (isSideways) (height - 250.dp).coerceIn(96.dp, 260.dp) else (height * 0.3f).coerceIn(160.dp, 320.dp)
            Box {
                // Not to be seen, only to have the jacket loaded.
                latest?.song?.let { song -> SongCover(song, Modifier.size(size).graphicsLayer { alpha = 0f }, onSettled = { loaded = song.id }) }
                Covers(reel, latest.takeIf { !reel.rolling }, size) {}
            }
            Told(latest, isTold = !reel.rolling)
        }
        Row(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = FormWidth).padding(horizontal = PageMargin).padding(top = 8.dp, bottom = subPageBottom() - 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuietButton("重抽", ::draw, Modifier.weight(1f))
            PrimaryButton(
                "用这首",
                {
                    val hit = latest
                    if (hit != null && !reel.rolling) editor.change({ navigator.pop() }) { withSong(match, place, hit.song.pick(hit.chart)) }
                },
                Modifier.weight(1f),
            )
        }
    }
}

/** What was drawn. Keeps quiet about it until the reel stands still, but takes up its room. */
@Composable
private fun Told(hit: SongHit?, isTold: Boolean) {
    val p = Mai.palette
    val shown by animateFloatAsState(if (isTold && hit != null) 1f else 0f, label = "drawTold")
    Column(
        Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 20.dp).graphicsLayer {
            alpha = shown
            translationY = (1f - shown) * 8.dp.toPx()
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            hit?.song?.shownTitle.orEmpty(),
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = p.ink,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            Modifier.padding(top = 10.dp).heightIn(min = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hit != null) {
                DifficultyTag(formatDs(hit.chart.ds), hit.chart.difficulty)
                TypeMark(hit.song.type)
                FlexText(hit.song.artist, 14.sp, p.sub)
            }
        }
    }
}
