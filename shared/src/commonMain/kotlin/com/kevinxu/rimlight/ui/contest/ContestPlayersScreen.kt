package com.kevinxu.rimlight.ui.contest

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.contest.Contestant
import com.kevinxu.rimlight.ui.components.*

@Composable
fun ContestPlayersScreen() {
    val editor = rememberContestEditor()
    val contest by LocalAppGraph.current.contest.contest.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var number by rememberSaveable { mutableStateOf("") }
    var leaving by remember { mutableStateOf<Contestant?>(null) }

    fun add() {
        val (newName, newNumber) = name to number
        editor.change({ name = ""; number = "" }) { withPlayer(newName, newNumber) }
    }

    val players = contest?.players.orEmpty()
    SubPage(
        "选手",
        maxWidth = FormWidth,
        dialogs = {
            Question(leaving != null, "移除这位选手？", "已经录入的成绩也会一起删掉。", { leaving = null }) {
                QuietButton("取消", { leaving = null }, Modifier.weight(1f))
                PrimaryButton("移除", { leaving?.let { player -> editor.change { withoutPlayer(player.id) } }; leaving = null }, Modifier.weight(1f))
            }
        },
    ) {
        item(key = "add") {
            Row(Modifier.padding(horizontal = PageMargin).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val done = KeyboardActions(onDone = { add() })
                val options = KeyboardOptions(imeAction = ImeAction.Done)
                TextInput(name, { name = it.take(20) }, "名字", Modifier.weight(2f), options, done)
                TextInput(number, { number = it.take(8) }, "编号", Modifier.weight(1f), options, done)
            }
            PrimaryButton("添加", ::add, Modifier.padding(horizontal = PageMargin).padding(top = 10.dp).fillMaxWidth())
        }
        if (players.isNotEmpty()) item(key = "title") { SectionTitle("已报名", trailing = "${players.size}") }
        else if (contest != null) item(key = "none") { Note("编号可以不填。报名的先后就是不抽签时的种子顺序。", Modifier.padding(top = 16.dp)) }
        if (players.isNotEmpty()) item(key = "players") {
            Block {
                Column(Modifier.padding(vertical = 4.dp)) {
                    players.forEach { player ->
                        LineItem(player.name, note = player.number?.let { "编号 $it" }) {
                            RemoveButton("移除 ${player.name}", Modifier.offset(x = 11.dp)) {
                                // Without any scores nothing is lost that could not be typed again.
                                if (contest?.played.orEmpty().any { it.player == player.id }) leaving = player else editor.change { withoutPlayer(player.id) }
                            }
                        }
                    }
                }
            }
        }
    }
}
