package io.nekohasekai.screensharing.privacy

import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.nekohasekai.screensharing.R
import io.nekohasekai.screensharing.app.ChoiceDialog
import io.nekohasekai.screensharing.app.ListGroup
import io.nekohasekai.screensharing.app.SectionFooter
import io.nekohasekai.screensharing.app.SectionHeader
import io.nekohasekai.screensharing.app.SwitchRow
import io.nekohasekai.screensharing.app.groupItemColors
import io.nekohasekai.screensharing.discovery.LocalNetworkAccess
import io.nekohasekai.screensharing.model.AppDatabase
import io.nekohasekai.screensharing.model.Computer
import io.nekohasekai.screensharing.model.PreferenceStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun PrivacySettings() {
    val activity = LocalActivity.current as? PrivacyActivity ?: return
    var chooseDirection by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    var wake by remember { mutableStateOf(false) }
    val choices = listOf(
        "both" to stringResource(R.string.privacy_both),
        "send" to stringResource(R.string.privacy_send),
        "receive" to stringResource(R.string.privacy_receive),
        "manual" to stringResource(R.string.privacy_manual),
    )
    SectionHeader(stringResource(R.string.privacy_title))
    ListGroup {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            SwitchRow(stringResource(R.string.privacy_lock), PrivacyOptions.lock, activity::changeAppLock)
        }
        SwitchRow(stringResource(R.string.privacy_screen), PrivacyOptions.privateScreen, { PrivacyOptions.privateScreen = it })
        SwitchRow(stringResource(R.string.privacy_thumbnails), PrivacyOptions.thumbnails, { PrivacyOptions.thumbnails = it })
        ListItem(
            headlineContent = { Text(stringResource(R.string.privacy_clear)) },
            colors = groupItemColors(),
            modifier = Modifier.clickable { clear = true },
        )
        ListItem(
            headlineContent = { Text(stringResource(R.string.privacy_clipboard)) },
            supportingContent = { Text(choices.firstOrNull { it.first == PrivacyOptions.clipboardDirection }?.second.orEmpty()) },
            colors = groupItemColors(),
            modifier = Modifier.clickable { chooseDirection = true },
        )
        SwitchRow(stringResource(R.string.privacy_sensitive), PrivacyOptions.allowSensitive, { PrivacyOptions.allowSensitive = it })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
            !PrivacyOptions.lock && !PrivacyOptions.privateScreen
        ) {
            SwitchRow(stringResource(R.string.privacy_pip), PrivacyOptions.pip, { PrivacyOptions.pip = it })
        }
        ListItem(
            headlineContent = { Text(stringResource(R.string.privacy_wake)) },
            colors = groupItemColors(),
            modifier = Modifier.clickable { wake = true },
        )
    }
    SectionFooter(stringResource(R.string.privacy_hint))
    if (chooseDirection) {
        ChoiceDialog(
            stringResource(R.string.privacy_clipboard), choices, PrivacyOptions.clipboardDirection,
            onSelect = {
                PrivacyOptions.clipboardDirection = it
                chooseDirection = false
            },
            onDismiss = { chooseDirection = false },
        )
    }
    if (clear) {
        AlertDialog(
            onDismissRequest = { clear = false },
            title = { Text(stringResource(R.string.privacy_clear_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { AppDatabase.shared.computers().clearThumbnails() }
                        .onFailure { Toast.makeText(activity, R.string.privacy_save_failed, Toast.LENGTH_LONG).show() }
                    clear = false
                }) { Text(stringResource(R.string.privacy_clear)) }
            },
            dismissButton = { TextButton(onClick = { clear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (wake) WakeDialog { wake = false }
}

@Composable
internal fun WakeDialog(computer: Computer? = null, close: () -> Unit) {
    val context = LocalActivity.current ?: return
    val requester = LocalNetworkAccess.permission.rememberRequester()
    val scope = rememberCoroutineScope()
    val key = computer?.let { "wakeMAC.${it.id}" } ?: "wakeMAC"
    var input by remember(key) { mutableStateOf(PreferenceStore.value<String>(key).orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    val valid = WakeOnLan.packet(input) != null
    AlertDialog(
        onDismissRequest = close,
        title = { Text(computer?.displayName ?: stringResource(R.string.privacy_wake)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.take(24) },
                label = { Text(stringResource(R.string.privacy_mac)) },
                placeholder = { Text("00:11:22:33:44:55") },
                singleLine = true,
                isError = input.isNotBlank() && !valid,
                enabled = !busy,
                supportingText = { Text(stringResource(R.string.privacy_wake_help)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = !busy && valid,
                onClick = {
                    busy = true
                    scope.launch {
                        val sent = try {
                            requester.request() && WakeOnLan.send(context, input)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            false
                        }
                        busy = false
                        Toast.makeText(context, if (sent) R.string.privacy_wake_sent else R.string.privacy_wake_failed, Toast.LENGTH_LONG).show()
                        if (sent) {
                            PreferenceStore.set(key, input.trim())
                            close()
                        }
                    }
                },
            ) { Text(stringResource(R.string.privacy_send_packet)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancel)) } },
    )
}
