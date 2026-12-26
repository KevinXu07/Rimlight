package com.kevinxu.rimlight.ui.settings

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.explain
import com.kevinxu.rimlight.data.remote.DataUpdateInfo
import com.kevinxu.rimlight.ui.components.LocalToaster
import com.kevinxu.rimlight.ui.components.PrimaryButton
import com.kevinxu.rimlight.ui.components.Question
import com.kevinxu.rimlight.ui.components.QuietButton
import kotlinx.coroutines.launch

/** Confirms and performs a song-data download; [onDone] runs after success, failure or dismissal. */
@Composable
fun DataUpdateDialog(info: DataUpdateInfo?, onDone: () -> Unit) {
    val graph = LocalAppGraph.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    var downloading by remember { mutableStateOf(false) }

    Question(
        show = info != null,
        title = "有新的曲目数据",
        summary = info?.let { "${graph.songs.library.value?.dataVersion.orEmpty()} → ${it.dataVersion}" },
        onDismiss = { if (!downloading) onDone() },
    ) {
        QuietButton("以后再说", { if (!downloading) onDone() }, Modifier.weight(1f))
        PrimaryButton(
            text = "更新",
            busy = downloading,
            modifier = Modifier.weight(1f),
            onClick = {
                val target = info ?: return@PrimaryButton
                downloading = true
                scope.launch {
                    runCatching { graph.songs.applyDataUpdate(target) }
                        .onSuccess { toaster.show("曲目数据已更新到 ${target.dataVersion}") }
                        .onFailure { toaster.show("更新失败：${it.explain()}") }
                    downloading = false
                    onDone()
                }
            },
        )
    }
}
