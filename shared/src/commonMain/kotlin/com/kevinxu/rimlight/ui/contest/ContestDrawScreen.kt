package com.kevinxu.rimlight.ui.contest

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.LocalPlatformContext
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.contest.SongSource
import com.kevinxu.rimlight.data.model.Song
import com.kevinxu.rimlight.data.model.SongHit
import com.kevinxu.rimlight.data.model.pick
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.detail.jacketShine
import com.kevinxu.rimlight.ui.home.boardShine
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.navigation.Route
import com.kevinxu.rimlight.ui.songs.toggle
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
    val toaster = LocalToaster.current
    val state by graph.contest.contest.collectAsStateWithLifecycle()
    val library by graph.songs.library.collectAsStateWithLifecycle()
    val event = state?.event
    val match = event?.bracket?.matches?.firstOrNull { it.id == id }
    val rule = match?.let { event.format.rule(it.kind) }

    val pool = remember(state, library, rule) {
        if (match == null || rule == null) return@remember emptyList()
        val here = event.songsOf(match).filterIndexed { i, _ -> i != place }.filterNotNull()
        val all = if (rule.source == SongSource.Library) {
            library?.songs.orEmpty().flatMap { song -> song.chartsAt(rule.level).map { SongHit(song, it) } }
        } else {
            state?.songsFor(rule).orEmpty().mapNotNull { pick ->
                val song = library?.byId?.get(pick.songId)
                song?.charts?.firstOrNull { it.index == pick.difficulty }?.let { SongHit(song, it) }
            }
        }
        val allowed = all.filterNot { hit -> here.any { it.songId == hit.song.id } }
        // Something new, as long as there is something new.
        val before = event.songs.filterKeys { it != id }.values.flatten().filterNotNull().map { it.songId }.toSet()
        allowed.filterNot { it.song.id in before }.ifEmpty { allowed }
    }

    var drawn by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var latest by remember { mutableStateOf<SongHit?>(null) }
    // Settled before anybody asks for it, and not to be seen: its jacket can take a while to arrive.
    val next = remember(pool, drawn) { pool.pick(drawn) }
    var loaded by remember { mutableStateOf<Int?>(null) }
    val reel = remember { Reel() }
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val isBig = match?.kind in settings.bigDraws
    val show = remember { DrawShow() }
    val touch = LocalHapticFeedback.current
    // Where the page has the jacket, and the constant.
    var spot by remember { mutableStateOf(Rect.Zero) }
    var label by remember { mutableStateOf(Rect.Zero) }
    // From the button on until everybody can see what it is.
    var isDrawing by remember { mutableStateOf(false) }

    // Nothing may roll by that cannot come from this pool.
    suspend fun deck(): List<Song> {
        val songs = library ?: return emptyList()
        val others = if (rule == null || rule.source == SongSource.Library) songs.songs else state?.songsFor(rule).orEmpty().mapNotNull { songs.byId[it.songId] }
        return coversAtHand(context, preferred = pool.map { it.song }, others, DECK)
    }

    fun draw() {
        if (isDrawing || show.isUp) return
        val hit = next ?: return
        drawn = drawn + hit.song.id
        latest = hit
        isDrawing = true
        scope.launch {
            try {
                val deck = deck()
                if (isBig) {
                    val atHand = coversAtHand(context, preferred = pool.map { it.song }, others = emptyList(), WALL)
                    show.play(castOf(hit, pool, atHand.map { it.id }), { touch.performHapticFeedback(HapticFeedbackType.SegmentTick) }) {
                        touch.performHapticFeedback(HapticFeedbackType.LongPress)
                        reel.stopAt(hit.song, deck)
                        isDrawing = false
                    }
                } else {
                    reel.roll(deck, hit.song) { loaded == hit.song.id }
                }
            } finally {
                isDrawing = false
            }
        }
    }

    // The host may have to put something into the pool first. That goes on in front of this page, and has to be over.
    val isWatched = navigator.isInFront(Route.ContestDraw(id, place))
    LaunchedEffect(pool.isEmpty(), isWatched) {
        // Drawing is up to the host, who may want everybody to look first.
        if (pool.isNotEmpty() && isWatched && latest == null) reel.fill(deck(), null)
    }

    // Once it stands still, the jacket lights the page.
    val light = lightOf(jacketShine(latest?.song.takeIf { !isDrawing }) ?: boardShine())
    // The last one goes out before there is anything to be seen of the next. That then takes up its room at once.
    var told by remember { mutableStateOf<SongHit?>(null) }
    LaunchedEffect(latest) {
        if (told != null) delay(400)
        told = latest
    }
    val height = LocalWindowInfo.current.containerDpSize.height
    val isSideways = height < 480.dp
    val density = LocalDensity.current
    LitPage(light) {
        val actions: @Composable RowScope.() -> Unit = {
            if (match != null) Choice("冲击动画", isBig, {
                graph.settings.update { it.copy(bigDraws = it.bigDraws.toggle(match.kind)) }
                toaster.show(if (isBig) "${match.kind.label}抽歌时不再播放" else "${match.kind.label}抽歌时会播放")
            }, Modifier.padding(end = 8.dp))
        }
        SubPageFrame(listOfNotNull("第 ${place + 1} 首", rule?.level).joinToString(" · "), actions = actions) {
            if (match == null || !match.isReady) return@SubPageFrame EmptyNote("这场对局已经不在了")
            if (pool.isEmpty()) {
                if (rule == null || rule.source == SongSource.Library) return@SubPageFrame EmptyNote("曲库里没有 ${rule?.level.orEmpty()}")
                val from = state?.poolOf(rule) ?: return@SubPageFrame EmptyNote("还没有曲池", message = "先建一个，加几首歌，再回来抽。") {
                    PrimaryButton("去建曲池", { navigator.push(Route.ContestPools) }, Modifier.width(140.dp))
                }
                return@SubPageFrame EmptyNote("「${from.name}」里没有可抽的${rule.level?.let { " $it" } ?: "歌"}", message = "先加几首，再回来抽。") {
                    PrimaryButton("打开曲池", { navigator.push(Route.ContestPool(from.id, rule.level)) }, Modifier.width(140.dp))
                }
            }
            Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center) {
                val size = if (isSideways) (height - 250.dp).coerceIn(96.dp, 260.dp) else (height * 0.3f).coerceIn(160.dp, 320.dp)
                Box(
                    Modifier.onGloballyPositioned { box -> spot = box.boundsInRoot().run { Rect(center, with(density) { size.toPx() } / 2) } }
                        .graphicsLayer { alpha = show.back(0.95f, 0.4f) },
                ) {
                    // Not to be seen, only to have the jacket loaded.
                    (if (isDrawing) latest else next)?.song?.let { song -> SongCover(song, Modifier.size(size).graphicsLayer { alpha = 0f }, onSettled = { loaded = song.id }) }
                    Covers(reel, latest.takeIf { !isDrawing }, size) {}
                }
                Box(contentAlignment = Alignment.Center) {
                    Told(told, isTold = !isDrawing && told == latest, show) { label = it }
                    if (latest == null) Text("从 ${pool.size} 张谱面里抽", fontSize = 15.sp, color = Mai.palette.sub)
                }
            }
            Row(
                Modifier.graphicsLayer { alpha = show.back(0.95f, 0.4f) }.align(Alignment.CenterHorizontally).widthIn(max = FormWidth).padding(horizontal = PageMargin).padding(top = 8.dp, bottom = subPageBottom() - 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // The first one has to be there before it can be taken or left.
                if (latest == null || (isDrawing && drawn.size == 1)) {
                    PrimaryButton("抽取", ::draw, Modifier.weight(1f).graphicsLayer { alpha = if (isDrawing) 0.4f else 1f })
                } else {
                    QuietButton("重抽", ::draw, Modifier.weight(1f))
                    PrimaryButton(
                        "用这首",
                        {
                            val hit = latest
                            if (hit != null && !isDrawing) editor.change({ navigator.pop() }) { withSong(match, place, hit.song.pick(hit.chart)) }
                        },
                        Modifier.weight(1f),
                    )
                }
            }
        }
        DrawStage(show, { spot }, { label })
    }
}

/** What was drawn. Keeps quiet about it until it [isTold], but takes up its room. With a [show] it comes in bit by bit. The constant is at [onLabel]. */
@Composable
private fun Told(hit: SongHit?, isTold: Boolean, show: DrawShow, onLabel: (Rect) -> Unit) {
    val p = Mai.palette
    val shown by animateFloatAsState(if (isTold && hit != null) 1f else 0f, label = "drawTold")
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 20.dp).graphicsLayer {
            if (show.isUp && isTold) return@graphicsLayer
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
            onTextLayout = { layout = it },
            modifier = Modifier.rising(show) { layout },
        )
        Row(
            Modifier.padding(top = 10.dp).heightIn(min = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hit != null) {
                DifficultyTag(
                    formatDs(hit.chart.ds),
                    hit.chart.difficulty,
                    Modifier.onGloballyPositioned { onLabel(it.boundsInRoot()) }.graphicsLayer { alpha = if (show.hasLanded) 1f else 0f },
                )
                Row(
                    Modifier.weight(1f, fill = false).graphicsLayer { alpha = show.back(0.8f, 0.4f) },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TypeMark(hit.song.type)
                    FlexText(hit.song.artist, 14.sp, p.sub)
                }
            }
        }
    }
}
