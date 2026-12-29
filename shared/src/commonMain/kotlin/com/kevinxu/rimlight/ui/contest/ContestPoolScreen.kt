package com.kevinxu.rimlight.ui.contest

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.contest.Format
import com.kevinxu.rimlight.data.contest.SongPick
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.songs.searchKey
import com.kevinxu.rimlight.ui.theme.Mai
import top.yukonga.miuix.kmp.basic.Text

/** The charts of one pool, and those it could have. Begins with the level [first] if something is wanted there. */
@Composable
fun ContestPoolScreen(id: Int, first: String?) {
    val graph = LocalAppGraph.current
    val navigator = LocalNavigator.current
    val editor = rememberContestEditor()
    val contest by graph.contest.contest.collectAsStateWithLifecycle()
    val library by graph.songs.library.collectAsStateWithLifecycle()
    val pool = contest?.pools?.firstOrNull { it.id == id }
    // Null for all of them.
    var level by rememberSaveable { mutableStateOf(first ?: "13".takeIf { pool?.songs.isNullOrEmpty() }) }
    var isAdding by rememberSaveable { mutableStateOf(pool?.songs.orEmpty().none { level == null || it.level == level }) }
    var query by rememberSaveable { mutableStateOf("") }
    var isEditing by remember { mutableStateOf(false) }
    var isLeaving by remember { mutableStateOf(false) }

    val songs = pool?.songs.orEmpty()
    val all = remember(library, level) {
        val levels = level?.let(::listOf) ?: Format.Levels
        library?.songs.orEmpty().flatMap { song -> song.chartsAt(null).filter { it.level in levels }.map { song to song.pick(it) } }.sortedByDescending { it.second.ds }
    }
    val key = query.searchKey()
    val found = remember(all, key) {
        if (key.isEmpty()) all.map { it.second } else all.filter { (song, _) -> key in song.title.searchKey() || song.aliases.any { key in it.searchKey() } }.map { it.second }
    }
    val chosen = remember(songs, level) { songs.filter { level == null || it.level == level }.sortedByDescending { it.ds } }
    val shown = if (isAdding) found else chosen

    fun toggle(pick: SongPick) = editor.change { withPoolSongs(id) { old -> if (old.any { it.isSameChart(pick) }) old.filterNot { it.isSameChart(pick) } else old + pick } }

    SubPage(
        pool?.name ?: "曲池",
        actions = { if (pool != null) TextAction("编辑", { isEditing = true }, Modifier.padding(end = 10.dp)) },
        dialogs = {
            fun delete() = editor.change({ navigator.pop() }) { withoutPool(id) }
            // Not asked about if there is nothing to lose, or if it is refused anyway.
            val isPlain = songs.isEmpty() || contest?.needsPool(id) == true
            PoolSheet(isEditing, pool, onDelete = { isEditing = false; if (isPlain) delete() else isLeaving = true }) { isEditing = false }
            Question(isLeaving, "删除「${pool?.name}」？", "里面选好的 ${songs.size} 首也会一起删掉。", { isLeaving = false }) {
                QuietButton("取消", { isLeaving = false }, Modifier.weight(1f))
                PrimaryButton("删除", { isLeaving = false; delete() }, Modifier.weight(1f))
            }
        },
    ) {
        if (contest != null && pool == null) {
            item(key = "gone") { EmptyNote("这个曲池已经不在了") }
            return@SubPage
        }
        item(key = "level") {
            ChoiceFlow(Modifier.padding(horizontal = PageMargin).padding(top = 10.dp)) {
                Choice("全部", level == null, { level = null })
                Format.Levels.forEach { one ->
                    val count = songs.count { it.level == one }
                    Choice(if (count == 0) one else "$one × $count", one == level, { level = one })
                }
            }
            Row(Modifier.padding(horizontal = PageMargin).padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TotalTab("曲池", chosen.size, !isAdding) { isAdding = false }
                TotalTab("曲库", all.size, isAdding) { isAdding = true }
            }
        }
        if (isAdding) {
            item(key = "search") {
                Row(Modifier.padding(horizontal = PageMargin).padding(top = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextInput(query, { query = it }, "曲名或别名", Modifier.weight(1f))
                    // Nobody means to have the whole library in a pool.
                    if (level != null || key.isNotEmpty()) {
                        val isWhole = found.isNotEmpty() && found.all { one -> songs.any { it.isSameChart(one) } }
                        SmallButton(
                            {
                                editor.change {
                                    withPoolSongs(id) { old -> old.filterNot { one -> found.any { it.isSameChart(one) } } + if (isWhole) emptyList() else found }
                                }
                            },
                            height = 46.dp,
                        ) { Text(if (isWhole) "全部移出" else "全部加入", fontSize = 14.sp, color = Mai.palette.ink) }
                    }
                }
            }
        }
        if (shown.isEmpty()) {
            item(key = "none") {
                Note(if (isAdding) "没有找到" else if (level == null) "还没有选歌，去「曲库」里加" else "这个等级还没有选歌", Modifier.padding(top = 16.dp))
            }
        }
        items(shown, key = { "${it.songId}-${it.difficulty}" }) { pick ->
            val isIn = songs.any { it.isSameChart(pick) }
            SongLine(pick.songId, pick.title, { toggle(pick) }, trailing = { InsetLabel(if (isIn) "移出" else "加入", color = if (isIn) Mai.palette.sub else Mai.palette.ink) }) {
                ChartMarks(pick)
            }
        }
    }
}
