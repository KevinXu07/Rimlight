package com.kevinxu.rimlight.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.kevinxu.rimlight.ui.main.hasSystemBottomBar
import com.kevinxu.rimlight.ui.theme.Mai
import com.kevinxu.rimlight.ui.theme.OffGlow
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.window.WindowBottomSheet
import top.yukonga.miuix.kmp.window.WindowDialog

/*
 * Drawn as part of the page by default. The system's bottom bar lies above everything on the page, so where there
 * is one, sheets and dialogs need a window of their own to cover it.
 */

@Composable
fun Sheet(show: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) = OffGlow {
    val color = Mai.palette.sheet
    val corner = 16.dp
    val margin = DpSize(PageMargin, 0.dp)
    if (hasSystemBottomBar) {
        WindowBottomSheet(show, backgroundColor = color, cornerRadius = corner, insideMargin = margin, onDismissRequest = onDismiss, content = content)
    } else {
        OverlayBottomSheet(show, backgroundColor = color, cornerRadius = corner, insideMargin = margin, onDismissRequest = onDismiss, content = content)
    }
}

/** Space below the last line of a [Sheet]: clear of what the system has down there, and not much more. */
@Composable
fun Modifier.sheetBottom(): Modifier =
    windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).union(WindowInsets(bottom = 10.dp))).padding(bottom = 10.dp)

/**
 * How far a question floats above the edge of the screen: as far as from its sides. The line to swipe home by is so low
 * that it stays clear of the answers, but the three buttons of older systems must not be covered.
 */
@Composable
private fun questionBottom(): Dp {
    val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    return maxOf(if (system <= 36.dp) 0.dp else system, keyboard) + QuestionMargin
}

private val QuestionMargin = 12.dp

/** A question with its [answers] side by side. */
@Composable
fun Question(show: Boolean, title: String, summary: String?, onDismiss: () -> Unit, answers: @Composable RowScope.() -> Unit) = OffGlow {
    val color = Mai.palette.sheet
    val margin = DpSize(QuestionMargin, questionBottom())
    val content = @Composable {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = answers)
    }
    if (hasSystemBottomBar) {
        WindowDialog(
            show,
            title = title,
            summary = summary,
            backgroundColor = color,
            outsideMargin = margin,
            defaultWindowInsetsPadding = false,
            onDismissRequest = onDismiss,
            content = content,
        )
    } else {
        OverlayDialog(
            show,
            title = title,
            summary = summary,
            backgroundColor = color,
            outsideMargin = margin,
            defaultWindowInsetsPadding = false,
            onDismissRequest = onDismiss,
            content = content,
        )
    }
}
