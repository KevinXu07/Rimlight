package com.kevinxu.rimlight.ui.contest

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.contest.Contest
import com.kevinxu.rimlight.data.contest.Entry
import com.kevinxu.rimlight.data.contest.Flaw
import com.kevinxu.rimlight.data.contest.Target
import com.kevinxu.rimlight.data.model.ChartType
import com.kevinxu.rimlight.data.model.Song
import com.kevinxu.rimlight.data.repository.SongLibrary
import com.kevinxu.rimlight.platform.PhotoProblem
import com.kevinxu.rimlight.platform.rememberPhotoSource
import com.kevinxu.rimlight.platform.toImageBitmap
import com.kevinxu.rimlight.scan.ReadPage
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.navigation.Route
import com.kevinxu.rimlight.ui.theme.Mai
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import kotlin.time.Clock
import kotlin.time.Instant

/** One song of the page, as far as it is known. */
@Stable
private class Line(song: Song?, title: String = "", rate: Int? = null, dx: Int? = null, val picture: ImageBitmap? = null) {
    var song by mutableStateOf(song)
    /** What was read, for as long as it is not clear which song that is. */
    val title = title
    var rate by mutableStateOf(rate?.let(::rateText).orEmpty())
    var dx by mutableStateOf(dx?.toString().orEmpty())

    val isBlank: Boolean get() = song == null && rate.isEmpty() && dx.isEmpty()

    fun toEntry() = Entry(song?.id, song?.shownTitle ?: title, rateUnits(rate), dx.toIntOrNull())
}

/** What a photo says about the page as a whole. */
@Immutable
private class PageTotal(val rate: Int?, val dx: Int?, val picture: ImageBitmap, val missing: List<Int>)

/** What has been typed or read, until it is counted. */
@Stable
private class Draft {
    val lines: SnapshotStateList<Line> = mutableStateListOf()
    var total by mutableStateOf<PageTotal?>(null)
    /** Whether what does not fit together has been looked at. */
    var isChecked by mutableStateOf(false)

    /** Starts anew, with a line for each of the [songs] that are to be played. */
    fun reset(songs: List<Song>) {
        lines.clear()
        lines += songs.map { Line(it) }.ifEmpty { listOf(Line(null)) }
        total = null
        isChecked = false
    }

    fun fill(page: Page) {
        lines.clear()
        lines += page.lines
        total = page.total
        isChecked = false
    }

    /** What the photo says and the lines do not. */
    fun doubts(): List<String> = buildList {
        val total = total ?: return@buildList
        if (total.missing.isNotEmpty()) add("第 ${total.missing.joinToString("、")} 首没有成绩")
        val entries = lines.map { it.toEntry() }
        val rate = entries.sumOf { it.rate ?: 0 }
        val dx = entries.sumOf { it.dx ?: 0 }
        when (total.rate) {
            rate -> Unit
            null -> add("总计的达成率没有读出来")
            else -> add("达成率加起来和总计不一样，总计读到 ${rateText(total.rate)}")
        }
        when (total.dx) {
            dx -> Unit
            null -> add("总计的 DX 分数没有读出来")
            else -> add("DX 分数加起来和总计不一样，总计读到 ${total.dx}")
        }
    }
}

private class Page(val lines: List<Line>, val total: PageTotal)

private enum class PhotoOrigin { Camera, Album }

/** Only pictures and texts, so this can be done off the main thread. [expected] settles which version of a song it was. */
private fun ReadPage.toPage(library: SongLibrary, expected: List<Song>): Page {
    val lines = tracks.mapIndexedNotNull { i, track ->
        if (track == null) return@mapIndexedNotNull null
        val songs = track.title?.let { title -> library.songs.filter { !it.isUtage && it.title == title } }.orEmpty()
        Line(songs.singleOrNull() ?: songs.singleOrNull { it in expected }, track.title.orEmpty(), track.score.rate, track.score.dx, pictures[i].toImageBitmap())
    }
    return Page(lines, PageTotal(total.rate, total.dx, totalPicture.toImageBitmap(), tracks.indices.filter { tracks[it] == null }.map { it + 1 }))
}

/** Scores of one player: from a photo of the result page, or typed. Nothing counts before someone has looked at it. */
@Composable
fun ContestEntryScreen(route: Route.ContestEntry) {
    val graph = LocalAppGraph.current
    val navigator = LocalNavigator.current
    val toaster = LocalToaster.current
    val editor = rememberContestEditor()
    val scope = rememberCoroutineScope()
    val photos = rememberPhotoSource()
    val state by graph.contest.contest.collectAsStateWithLifecycle()
    val library by graph.songs.library.collectAsStateWithLifecycle()
    var player by rememberSaveable { mutableStateOf(route.player) }
    val draft = remember { Draft() }
    // Where the photo came from that is being read right now.
    var reading by remember { mutableStateOf<PhotoOrigin?>(null) }
    // Complaints about a page that has only just been opened are of no use.
    var isStrict by remember { mutableStateOf(false) }
    var wasInTime by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf<Line?>(null) }

    val contest = state ?: return SubPage("录入成绩") {}
    val songs = library ?: return SubPage("录入成绩") {}
    val event = contest.event
    val match = route.match?.let { id -> event?.bracket?.matches?.firstOrNull { it.id == id } }
    val target = when {
        route.match != null -> Target.InMatch(route.match)
        event != null -> Target.Qualifier
        else -> Target.Round(route.round)
    }
    val candidates = if (route.match == null) contest.players else contest.players.filter { match?.has(it.id) == true }
    val end = event?.end.takeIf { target == Target.Qualifier }
    val now = Clock.System.now()
    val isLate = end != null && now > end
    val at: Instant = if (isLate && wasInTime) end else now

    /** The songs this has to be about, or most likely is, without those that [who] is through with. */
    fun expected(contest: Contest, who: Int?): List<Song> {
        val ids = when (target) {
            is Target.Round -> emptyList()
            Target.Qualifier -> event?.designated.orEmpty().map { it.songId }
            is Target.InMatch -> match?.let { event?.songsOf(it) }.orEmpty().mapNotNull { it?.songId }.ifEmpty {
                // Nothing was drawn, so both play what the first of them did.
                contest.event?.played.orEmpty().filter { it.match == match?.id }.map { it.songId }.distinct()
            }
        }
        val done = if (match == null || who == null) emptyList() else contest.event?.playedIn(match, who).orEmpty().map { it.songId }
        return (ids - done.toSet()).mapNotNull { songs.byId[it] }
    }

    LaunchedEffect(Unit) { if (draft.lines.isEmpty()) draft.reset(expected(contest, player)) }

    fun read(origin: PhotoOrigin) {
        if (reading != null || photos == null) return
        scope.launch {
            try {
                val photo = (if (origin == PhotoOrigin.Camera) photos.take() else photos.choose()) ?: return@launch
                reading = origin
                val page = graph.scanner.read(photo, songs)
                if (page == null) {
                    toaster.show("没有找到成绩页，请从「比赛成绩」拍到「总计分数」")
                } else {
                    draft.fill(withContext(Dispatchers.Default) { page.toPage(songs, expected(contest, null)) })
                    isStrict = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PhotoProblem) {
                toaster.show(e.message)
            } catch (_: Exception) {
                toaster.show("这张照片打不开")
            } finally {
                reading = null
            }
        }
    }

    fun save() {
        isStrict = true
        val who = player ?: return toaster.show("请选择选手")
        val entries = draft.lines.filterNot { it.isBlank }.map { it.toEntry() }
        contest.flaws(who, target, entries, at).firstOrNull()?.let { return toaster.show(it.message) }
        if (draft.doubts().isNotEmpty() && !draft.isChecked) return toaster.show("请先核对和总计对不上的地方")
        editor.change({
            toaster.show("已录入 ${contest.nameOf(who)} 的 ${entries.size} 首")
            // The other one has most likely played the same songs just now.
            val other = match?.let { listOf(it.a.player, it.b.player) }?.firstOrNull { it != who && event?.playedIn(match, it ?: 0).isNullOrEmpty() }
            isStrict = false
            if (other == null) navigator.pop() else {
                player = other
                draft.reset(expected(graph.contest.contest.value ?: contest, other))
            }
        }) { withScores(who, target, entries, at) }
    }

    val title = when (target) {
        is Target.Round -> "第 ${target.round} 轮成绩"
        Target.Qualifier -> "刷分赛成绩"
        is Target.InMatch -> match?.label ?: "录入成绩"
    }
    SubPage(
        title,
        maxWidth = FormWidth,
        dialogs = {
            val line = choosing
            val allowed = expected(contest, null).takeIf { it.isNotEmpty() && (target == Target.Qualifier || match != null && event?.songsOf(match)?.none { song -> song == null } == true) }
            SongSheet(line != null, { choosing = null }, initial = line?.takeIf { it.song == null }?.title.orEmpty(), only = allowed?.let { songs -> { it in songs } }) { song, _ ->
                line?.song = song
                choosing = null
            }
        },
    ) {
        item(key = "player") {
            ChoiceFlow(Modifier.padding(horizontal = PageMargin).padding(top = 10.dp)) {
                candidates.forEach { one -> Choice(one.name, player == one.id, { player = one.id }) }
            }
        }
        if (photos != null) {
            item(key = "photo") {
                Row(Modifier.padding(horizontal = PageMargin).padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (photos.hasCamera) QuietButton("拍成绩页", { read(PhotoOrigin.Camera) }, Modifier.weight(1f), busy = reading == PhotoOrigin.Camera)
                    QuietButton("从相册选", { read(PhotoOrigin.Album) }, Modifier.weight(1f), busy = reading == PhotoOrigin.Album)
                }
                if (draft.total == null) Note("从「比赛成绩」拍到「总计分数」，只在手机上识别", Modifier.padding(top = 10.dp))
            }
        }
        val flaws = if (isStrict) contest.flaws(player ?: 0, target, draft.lines.map { it.toEntry() }, at) else emptyList()
        draft.lines.forEachIndexed { i, line ->
            item(key = "line $i") {
                EntryLine(i, line, flaws.filter { it.line == i }, onSong = { choosing = line }, onRemove = if (draft.lines.size > 1) ({ draft.lines -= line }) else null)
            }
        }
        item(key = "more") {
            SmallButton({ draft.lines += Line(null) }, Modifier.padding(horizontal = PageMargin).padding(top = 14.dp)) {
                Text("再加一首", fontSize = 14.sp, color = Mai.palette.ink)
            }
        }
        draft.total?.let { total -> item(key = "total") { Total(total, draft) } }
        item(key = "save") {
            if (isLate) {
                ToggleItem("是在截止之前打的", wasInTime, { wasInTime = it }, Modifier.padding(top = 12.dp), note = "刷分赛已经截止")
            }
            flaws.filter { it.line == null }.forEach { Note(it.message, Modifier.padding(top = 12.dp), color = Mai.palette.alert) }
            PrimaryButton("录入", ::save, Modifier.padding(horizontal = PageMargin).padding(top = 22.dp).fillMaxWidth())
        }
    }
}

@Composable
private fun EntryLine(index: Int, line: Line, flaws: List<Flaw>, onSong: () -> Unit, onRemove: (() -> Unit)?) {
    val song = line.song
    Block(Modifier.padding(top = if (index == 0) 16.dp else PaneGap)) {
        if (line.picture != null) PagePicture(line.picture, "第 ${index + 1} 首在成绩页上的样子")
        SongLine(
            song?.id,
            song?.shownTitle ?: line.title.ifEmpty { "选择曲目" },
            onSong,
            Modifier.padding(top = 6.dp),
            margin = 18.dp,
            trailing = onRemove?.let { { RemoveButton("去掉第 ${index + 1} 首", onClick = it) } },
        ) {
            if (song != null) {
                TypeMark(song.type)
                FlexText(song.artist, 13.sp, Mai.palette.sub)
            } else {
                FlexText(if (line.title.isEmpty()) "点这里从曲库里找" else "有 ${ChartType.SD.name} 和 ${ChartType.DX.name} 两版，点这里选", 13.sp, Mai.palette.sub)
            }
        }
        Row(Modifier.padding(horizontal = 18.dp).padding(top = 4.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            NumberField(line.rate, { line.rate = it.onlyRate() }, "达成率", "100.0000", Modifier.weight(3f), size = 24.sp, decimal = true)
            NumberField(line.dx, { line.dx = it.filter(Char::isDigit).take(5) }, "DX 分数", "0", Modifier.weight(2f), size = 24.sp)
        }
        if (flaws.isNotEmpty()) Text(flaws.joinToString("，") { it.message }, fontSize = 14.sp, lineHeight = 21.sp, color = Mai.palette.alert, modifier = Modifier.padding(horizontal = 18.dp).padding(bottom = 16.dp))
    }
}

/** What the page says about all songs together, and whether that is what the lines add up to. */
@Composable
private fun Total(total: PageTotal, draft: Draft) {
    val doubts = draft.doubts()
    Block(Modifier.padding(top = 20.dp)) {
        PagePicture(total.picture, "成绩页上的总计")
        val line = Modifier.padding(horizontal = 18.dp).padding(top = 12.dp)
        if (doubts.isEmpty()) {
            Text("和总计对得上", fontSize = 14.sp, color = Mai.palette.sub, modifier = line.padding(bottom = 16.dp))
        } else {
            doubts.forEach { Text(it, fontSize = 14.sp, lineHeight = 21.sp, color = Mai.palette.alert, modifier = line) }
            ToggleItem("对照照片核对过了", draft.isChecked, { draft.isChecked = it }, Modifier.padding(top = 4.dp), note = "上面填的就是机台上的成绩")
        }
    }
}

@Composable
private fun PagePicture(picture: ImageBitmap, description: String) {
    Image(
        picture,
        contentDescription = description,
        contentScale = ContentScale.FillWidth,
        modifier = Modifier.fillMaxWidth().aspectRatio(picture.width.toFloat() / picture.height),
    )
}
