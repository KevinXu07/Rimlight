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
import com.kevinxu.rimlight.ui.songs.searchKey
import com.kevinxu.rimlight.ui.theme.Mai
import top.yukonga.miuix.kmp.basic.Text

/** The charts the host has chosen for the main stage, level by level. */
@Composable
fun ContestPoolScreen() {
    val graph = LocalAppGraph.current
    val editor = rememberContestEditor()
    val contest by graph.contest.contest.collectAsStateWithLifecycle()
    val library by graph.songs.library.collectAsStateWithLifecycle()
    var level by rememberSaveable { mutableStateOf("13") }
    var isAdding by rememberSaveable { mutableStateOf(contest?.pool.isNullOrEmpty()) }
    var query by rememberSaveable { mutableStateOf("") }

    val pool = contest?.pool.orEmpty()
    val all = remember(library, level) {
        library?.songs.orEmpty().flatMap { song -> song.chartsAt(level).map { song to song.pick(it) } }.sortedByDescending { it.second.ds }
    }
    val key = query.searchKey()
    val found = remember(all, key) {
        all.filter { (song, _) -> key in song.title.searchKey() || song.aliases.any { key in it.searchKey() } }.map { it.second }
    }
    val chosen = pool.filter { it.level == level }
    val shown = if (isAdding) found else chosen

    fun toggle(pick: SongPick) = editor.change { withPool(if (this.pool.any { it.isSameChart(pick) }) this.pool.filterNot { it.isSameChart(pick) } else this.pool + pick) }

    SubPage("曲池") {
        item(key = "level") {
            ChoiceFlow(Modifier.padding(horizontal = PageMargin).padding(top = 10.dp)) {
                Format.Levels.forEach { one ->
                    val count = pool.count { it.level == one }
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
                    val isWhole = found.isNotEmpty() && found.all { one -> pool.any { it.isSameChart(one) } }
                    SmallButton(
                        {
                            editor.change {
                                val others = this.pool.filterNot { one -> found.any { it.isSameChart(one) } }
                                withPool(if (isWhole) others else others + found)
                            }
                        },
                        height = 46.dp,
                    ) { Text(if (isWhole) "全部移出" else "全部加入", fontSize = 14.sp, color = Mai.palette.ink) }
                }
            }
        }
        if (shown.isEmpty()) item(key = "none") { Note(if (isAdding) "没有找到" else "这个等级还没有选歌", Modifier.padding(top = 16.dp)) }
        items(shown, key = { "${it.songId}-${it.difficulty}" }) { pick ->
            val isIn = pool.any { it.isSameChart(pick) }
            SongLine(pick.songId, pick.title, { toggle(pick) }, trailing = { InsetLabel(if (isIn) "移出" else "加入", color = if (isIn) Mai.palette.sub else Mai.palette.ink) }) {
                ChartMarks(pick)
            }
        }
    }
}
