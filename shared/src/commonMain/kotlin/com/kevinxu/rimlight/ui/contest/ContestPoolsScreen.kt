package com.kevinxu.rimlight.ui.contest

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.contest.Format
import com.kevinxu.rimlight.data.contest.SongPool
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.navigation.Route
import com.kevinxu.rimlight.ui.theme.Mai
import top.yukonga.miuix.kmp.basic.Text

private const val JACKETS = 6

private val NameIdeas = listOf("海选", "八强", "半决赛", "决赛", "初级组")

/** All pools, each to be used for some part of an event. */
@Composable
fun ContestPoolsScreen() {
    val state by LocalAppGraph.current.contest.contest.collectAsStateWithLifecycle()
    var isNaming by remember { mutableStateOf(false) }
    val contest = state
    SubPage(
        "曲池",
        maxWidth = FormWidth,
        actions = { if (!contest?.pools.isNullOrEmpty()) TextAction("新建", { isNaming = true }, Modifier.padding(end = 10.dp)) },
        dialogs = { PoolSheet(isNaming, null) { isNaming = false } },
    ) {
        if (contest == null) return@SubPage
        if (contest.pools.isEmpty()) {
            item(key = "none") {
                EmptyNote("还没有曲池", message = "先把比赛要用的歌挑好，正赛从里面抽或让选手选。海选、决赛可以各用各的。") {
                    PrimaryButton("新建曲池", { isNaming = true }, Modifier.width(140.dp))
                }
            }
        }
        items(contest.pools, key = { it.id }) { PoolBlock(it) }
    }
}

@Composable
private fun PoolBlock(pool: SongPool) {
    val navigator = LocalNavigator.current
    val library by LocalAppGraph.current.songs.library.collectAsStateWithLifecycle()
    val p = Mai.palette
    val hardest = remember(pool, library) {
        library?.run { pool.songs.sortedByDescending { it.ds }.mapNotNull { byId[it.songId] }.distinct().take(JACKETS) }
    }
    Block(Modifier.padding(top = PaneGap)) {
        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { navigator.push(Route.ContestPool(pool.id)) }.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(end = 12.dp)) { FlexText(pool.name, 17.sp, p.ink, FontWeight.Bold) }
                if (pool.songs.isNotEmpty()) Num("${pool.songs.size}", 17.sp, Modifier.padding(end = 8.dp), color = p.sub)
                Chevron()
            }
            Text(pool.levels(), fontSize = 13.sp, lineHeight = 19.sp, color = p.sub, modifier = Modifier.padding(top = 3.dp))
            if (pool.songs.isNotEmpty()) JacketRow(hardest, JACKETS, Modifier.padding(top = 12.dp))
        }
    }
}

private fun SongPool.levels(): String =
    Format.Levels.mapNotNull { level -> songs.count { it.level == level }.takeIf { it > 0 }?.let { "$level × $it" } }.joinToString("　").ifEmpty { "还没有选歌" }

/** Names a new pool and goes there, or gives an old one another name. That one can also be copied and given up here. */
@Composable
internal fun PoolSheet(show: Boolean, pool: SongPool?, onDelete: () -> Unit = {}, onDismiss: () -> Unit) {
    val store = LocalAppGraph.current.contest
    val navigator = LocalNavigator.current
    val toaster = LocalToaster.current
    val editor = rememberContestEditor()
    val contest by store.contest.collectAsStateWithLifecycle()
    var name by remember(show) { mutableStateOf(pool?.name.orEmpty()) }

    fun done() {
        val new = name
        if (pool != null) {
            editor.change(onDismiss) { withPoolName(pool.id, new) }
        } else {
            editor.change({
                onDismiss()
                store.contest.value?.pools?.lastOrNull()?.let { navigator.push(Route.ContestPool(it.id)) }
            }) { withNewPool(new) }
        }
    }

    Sheet(show, onDismiss) {
        Column(Modifier.fillMaxWidth().sheetBottom()) {
            Text(if (pool == null) "新建曲池" else "编辑曲池", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Mai.palette.ink)
            TextInput(
                name,
                { name = it.take(12) },
                pool?.name ?: contest?.nextPoolName.orEmpty(),
                Modifier.fillMaxWidth().padding(top = 14.dp),
                KeyboardOptions(imeAction = ImeAction.Done),
                KeyboardActions(onDone = { done() }),
            )
            val ideas = NameIdeas.filter { idea -> contest?.pools.orEmpty().none { it.name == idea && it.id != pool?.id } }
            ChoiceFlow(Modifier.padding(top = 10.dp)) { ideas.forEach { idea -> Choice(idea, name == idea, { name = idea }) } }
            if (pool != null) {
                Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuietButton("删除", onDelete, Modifier.weight(1f))
                    QuietButton("复制一份", {
                        val copy = "${pool.name} 副本"
                        editor.change({ onDismiss(); toaster.show("已复制成「$copy」") }) { withNewPool(copy, pool.songs) }
                    }, Modifier.weight(1f))
                }
            }
            PrimaryButton(if (pool == null) "创建" else "保存", ::done, Modifier.padding(top = if (pool == null) 22.dp else 8.dp).fillMaxWidth())
        }
    }
}
