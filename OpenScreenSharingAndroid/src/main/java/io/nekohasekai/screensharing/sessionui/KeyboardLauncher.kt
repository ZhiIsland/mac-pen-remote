package io.nekohasekai.screensharing.sessionui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.Role
import io.nekohasekai.screensharing.R
import io.nekohasekai.screensharing.model.AppSettings
import io.nekohasekai.screensharing.session.SessionController
import kotlin.math.roundToInt

@Composable
internal fun KeyboardLauncher(controller: SessionController, showHelper: () -> Unit) {
    var x by remember { mutableFloatStateOf(AppSettings.keyboardX) }
    var y by remember { mutableFloatStateOf(AppSettings.keyboardY) }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp)) {
        val width = if (AppSettings.helperButton) 118.dp else 68.dp
        val dx = (constraints.maxWidth - with(androidx.compose.ui.platform.LocalDensity.current) { width.roundToPx() }).coerceAtLeast(1)
        val dy = (constraints.maxHeight - with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.roundToPx() }).coerceAtLeast(1)
        Surface(
            modifier = Modifier
                .offset { IntOffset((x * dx).roundToInt(), (y * dy).roundToInt()) }
                .size(width, 56.dp)
                .focusProperties { canFocus = false }
                .pointerInput(dx, dy) {
                    detectDragGestures(
                        onDragEnd = {
                            AppSettings.keyboardX = x
                            AppSettings.keyboardY = y
                        },
                    ) { change, delta ->
                        change.consume()
                        x = (x + delta.x / dx).coerceIn(0f, 1f)
                        y = (y + delta.y / dy).coerceIn(0f, 1f)
                    }
                },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
            shadowElevation = 4.dp,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(68.dp, 56.dp).combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = stringResource(R.string.draft_title),
                    onLongClick = { controller.editDraft() },
                    onClick = { controller.screen?.setKeyboardVisible(true) },
                ),
                contentAlignment = Alignment.Center,
            ) {
                    Icon(Icons.Outlined.Keyboard, stringResource(R.string.pen_action_keyboard), Modifier.size(32.dp))
                }
                if (AppSettings.helperButton) {
                    IconButton(onClick = showHelper) { Text("Mac", style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
    }
}

@Composable
internal fun DraftEditor(controller: SessionController) {
    val focus = remember { FocusRequester() }
    var text by remember(controller) { mutableStateOf("") }
    var returnAfter by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val close = { controller.editingDraft = false }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val compact = maxWidth >= 500.dp
            LaunchedEffect(compact) { focus.requestFocus() }
            val field: @Composable (Modifier) -> Unit = { modifier ->
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; failed = false },
                    label = { Text(stringResource(R.string.draft_title)) },
                    modifier = modifier.focusRequester(focus),
                    isError = failed,
                    supportingText = if (failed) ({ Text(stringResource(R.string.draft_failed)) }) else null,
                )
            }
            val enter: @Composable () -> Unit = {
                FilterChip(
                    selected = returnAfter,
                    onClick = { returnAfter = !returnAfter },
                    label = { Text(stringResource(R.string.draft_enter)) },
                )
            }
            val send: @Composable () -> Unit = {
                Button(
                    onClick = { if (controller.submitDraft(text, returnAfter)) close() else failed = true },
                    enabled = text.isNotEmpty(),
                ) { Text(stringResource(R.string.draft_send)) }
            }
            val cancel: @Composable () -> Unit = {
                TextButton(onClick = close) { Text(stringResource(R.string.draft_cancel)) }
            }
            Surface(Modifier.widthIn(max = 640.dp), shape = MaterialTheme.shapes.large) {
                if (compact) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        field(Modifier.weight(1f).fillMaxHeight())
                        Column(Modifier.padding(start = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                enter()
                                send()
                            }
                            cancel()
                        }
                    }
                } else {
                    Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(16.dp)) {
                        field(Modifier.fillMaxWidth().weight(1f))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            cancel()
                            enter()
                            send()
                        }
                    }
                }
            }
        }
    }
}
