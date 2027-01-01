package com.kevinxu.rimlight.ui.tools

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.model.Difficulty
import com.kevinxu.rimlight.data.model.LevelLabels
import com.kevinxu.rimlight.data.model.PlateSet
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.navigation.Route

private val PlatesNewestFirst = PlateSet.entries.reversed()
private val VersionTabs = Difficulty.standard.map { DifficultyTab(it) }

@Composable
fun VersionProgressScreen() {
    val graph = LocalAppGraph.current
    val navigator = LocalNavigator.current
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val library by graph.songs.library.collectAsStateWithLifecycle()
    val player by graph.player.player.collectAsStateWithLifecycle()

    val set = selectedPlates(settings, library)
    val difficulty = Difficulty.fromLevelIndex(settings.lastVersionDifficulty)
    val counted = remember(library, player, set) { plateEntries(library, player, set) }
    val entries = remember(library, player, set, difficulty) { versionEntries(library, player, set.versions, difficulty) }
    val groups = remember(entries) { entries.groupBy { it.chart.level } }

    var mark by rememberSaveable { mutableStateOf(ProgressMark.Grade) }

    val wide = isWide()
    val columns = tileColumns()
    SubPage("版本完成度", maxWidth = Dp.Infinity) {
        item(key = "versions") {
            Box(Modifier.padding(top = 8.dp)) {
                Picker(PlatesNewestFirst.map { it.label }, PlatesNewestFirst.indexOf(set)) { index ->
                    graph.settings.update { it.copy(lastVersionQuery = PlatesNewestFirst[index].key) }
                }
            }
        }
        // The plates show what version it is, once there are some.
        if (set.names.isEmpty()) {
            item(key = "logo") {
                VersionLogo(set.versions.first(), Modifier.padding(horizontal = PageMargin).padding(top = 14.dp).height(98.dp))
            }
        }
        item(key = "plates-${set.name}") { Plates(set, counted) { navigator.push(Route.Plate(set, it)) } }
        item(key = "title") { SectionTitle("全部谱面") }
        item(key = "difficulty") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DifficultyTabs(
                    tabs = VersionTabs,
                    selected = difficulty.ordinal,
                    onSelect = { i -> graph.settings.update { it.copy(lastVersionDifficulty = i) } },
                    modifier = Modifier.weight(1f),
                )
                if (wide) MarkPicker(mark, Modifier.weight(1f)) { mark = it }
            }
        }
        if (entries.isEmpty()) {
            item(key = "empty") { EmptyNote("这个版本没有 ${difficulty.label} 谱面") }
            return@SubPage
        }
        if (!wide) item(key = "mark") { MarkPicker(mark, Modifier.padding(top = 14.dp)) { mark = it } }
        groups.forEach { (level, list) ->
            progressGroup("${set.name}-${difficulty.name}-$level", level, list, columns, mark) {
                navigator.push(Route.SongDetail(it.song.id, it.chart.index))
            }
        }
    }
}

@Composable
fun LevelProgressScreen() {
    val graph = LocalAppGraph.current
    val navigator = LocalNavigator.current
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val library by graph.songs.library.collectAsStateWithLifecycle()
    val player by graph.player.player.collectAsStateWithLifecycle()

    val level = selectedLevel(settings)
    val entries = remember(library, player, level) { levelEntries(library, player, level) }
    val groups = remember(entries) { entries.groupBy { formatDs(it.chart.ds) } }

    var mark by rememberSaveable { mutableStateOf(ProgressMark.Grade) }

    val columns = tileColumns()
    SubPage("等级完成度", maxWidth = Dp.Infinity) {
        item(key = "levels") {
            Box(Modifier.padding(top = 8.dp)) {
                Picker(LevelLabels, LevelLabels.indexOf(level)) { index ->
                    graph.settings.update { it.copy(lastLevelQuery = LevelLabels[index]) }
                }
            }
        }
        if (entries.isEmpty()) {
            item(key = "empty") { EmptyNote("没有 $level 的谱面") }
            return@SubPage
        }
        item(key = "milestones") { Milestones(entries) { navigator.push(Route.Level(level, it)) } }
        item(key = "mark") { MarkPicker(mark, Modifier.padding(top = 18.dp)) { mark = it } }
        groups.forEach { (ds, list) ->
            progressGroup("$level-$ds", ds, list, columns, mark) {
                navigator.push(Route.SongDetail(it.song.id, it.chart.index))
            }
        }
    }
}

/** Horizontally scrolling choices, opened with the selected one in view. */
@Composable
private fun Picker(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (selected - 2).coerceAtLeast(0))
    LazyRow(
        // In landscape it ends in the middle of the light.
        modifier = Modifier.fadingSides(PageMargin),
        state = state,
        contentPadding = PaddingValues(horizontal = PageMargin),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(labels, key = { _, label -> label }) { index, label ->
            Choice(label, index == selected, { onSelect(index) })
        }
    }
}
