package io.nekohasekai.screensharing.helper

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.nekohasekai.screensharing.session.DisplaySelection
import io.nekohasekai.screensharing.session.SessionController
import io.nekohasekai.screensharing.sessionui.RemoteScreenView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.min

@Composable
internal fun MacHelper(controller: SessionController, screenView: RemoteScreenView?, open: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val machine = controller.route.computerID?.toString() ?: controller.route.address.toString()
    val store = remember(machine) { PairingStore(context, machine) }
    var connection by remember(controller) { mutableStateOf<HelperConnection?>(null) }
    var automatic by remember(controller) { mutableStateOf(false) }
    var loaded by remember(controller) { mutableStateOf(false) }
    LaunchedEffect(controller) {
        val saved = withContext(Dispatchers.IO) { runCatching { store.load() }.getOrNull() }
        connection = saved?.first
        automatic = saved?.second == true
        loaded = true
    }
    val linked = connection
    val controlling = controller.isControlling
    LaunchedEffect(open, controlling) { if (open && !controlling) close() }
    if (!loaded || !controlling) return
    if (linked != null && automatic && !open && screenView != null) {
        LaunchedEffect(linked, screenView) {
            var editing = false
            while (true) {
                delay(1100)
                if (!controller.hasWindowFocus || !screenView.isShown || controller.editingDraft ||
                    controller.alert != null || controller.credentialPrompt != null || controller.isCustomizingToolbar ||
                    controller.isEditingQuickInputs || controller.isShowingResolution || controller.isToolbarVisible
                ) continue
                try {
                    val current = linked.call("status").optBoolean("editable")
                    if (current && !editing && controller.isControlling && controller.hasWindowFocus &&
                        !controller.isKeyboardVisible && !controller.usesHardwareKeyboard && !controller.editingDraft
                    ) {
                        controller.screen?.setKeyboardVisible(true)
                    }
                    editing = current
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    delay(8000)
                }
            }
        }
    }
    if (!open) return
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Mac Helper", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = close) { Text("关闭") }
                }
                var repairing by remember { mutableStateOf(false) }
                key(linked, repairing) {
                    HelperPanel(
                        controller, if (repairing) null else linked, automatic, context,
                        initialHost = linked?.host ?: controller.route.host,
                        repair = { repairing = true },
                        update = { next, auto ->
                            withContext(Dispatchers.IO) {
                                if (next == null) store.forget() else store.save(next, auto)
                            }
                            repairing = false
                            connection = next
                            automatic = auto
                        },
                        focus = { window, zoom ->
                            close()
                            if (zoom && screenView != null) zoomWindow(controller, screenView, window)
                        },
                    )
                }
            }
        }
    }
}

private fun zoomWindow(controller: SessionController, view: RemoteScreenView, window: JSONObject) {
    val size = controller.imageSize
    val surface = view.surface
    val aspect = window.optDouble("aspect").toFloat()
    val display = (controller.displaySelection as? DisplaySelection.Display)?.id ?: return
    if (!aspect.isFinite() || size.height <= 0 || abs(size.width / size.height - aspect) > 0.04f) return
    if (controller.displays.size > 1 && display != window.optLong("display")) return
    val w = size.width * window.getDouble("w").toFloat()
    val h = size.height * window.getDouble("h").toFloat()
    if (w <= 0 || h <= 0 || surface.displayScale <= 0) return
    val anchor = Offset(size.width * window.getDouble("x").toFloat(), size.height * window.getDouble("y").toFloat())
    val target = Offset(view.width / 2f, view.height / 2f)
    val fit = min(view.width / w, view.height / h) * surface.zoom / surface.displayScale
    surface.setZoom(maxOf(1f, fit * 0.97f), anchor, target)
}

private suspend fun upload(context: Context, uri: Uri, path: String, connection: HelperConnection) = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: error("未获取到文件名")
    val data = ByteArrayOutputStream()
    requireNotNull(resolver.openInputStream(uri)).use { source ->
        val block = ByteArray(65536)
        while (true) {
            val n = source.read(block)
            if (n < 0) break
            check(data.size() + n <= MAX_FILE) { "文件不能超过 16 MiB" }
            data.write(block, 0, n)
        }
    }
    val bytes = Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP)
    connection.call("upload", JSONObject().put("path", path).put("name", name).put("data", bytes))
}

private suspend fun download(context: Context, uri: Uri, path: String, name: String, connection: HelperConnection) =
    withContext(Dispatchers.IO) {
        val result = connection.call("download", JSONObject().put("path", path).put("name", name))
        val data = Base64.decode(result.getString("data"), Base64.NO_WRAP)
        require(data.size <= MAX_FILE)
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) }
    }

@Composable
private fun HelperPanel(
    controller: SessionController,
    linked: HelperConnection?,
    automatic: Boolean,
    context: Context,
    initialHost: String,
    repair: () -> Unit,
    update: suspend (HelperConnection?, Boolean) -> Unit,
    focus: (JSONObject, Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var host by remember { mutableStateOf(initialHost) }
    var code by remember { mutableStateOf("") }
    var page by remember { mutableIntStateOf(0) }
    var path by remember { mutableStateOf(".") }
    var status by remember { mutableStateOf(JSONObject()) }
    var entries by remember { mutableStateOf(emptyList<JSONObject>()) }
    var search by remember { mutableStateOf("") }
    var shareName by remember { mutableStateOf("") }
    var rename by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var confirmLock by remember { mutableStateOf(false) }

    fun run(action: suspend () -> Unit) {
        if (busy || !controller.isControlling) return
        busy = true
        message = ""
        scope.launch {
            try {
                action()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                message = when (error) {
                    is javax.net.ssl.SSLHandshakeException -> "无法验证 Mac 证书，请核对地址和配对码。确认是自己的 Mac 后再重新配对。"
                    is java.net.SocketTimeoutException -> "连接超时，请检查网络和 Mac Helper 是否已开启。旧版请先关闭配对码窗口。"
                    is java.io.EOFException -> "连接已断开，请检查配对码是否有效。"
                    is java.net.UnknownHostException, is java.net.SocketException -> "无法连接 Mac，请检查地址、网络和 TCP 57682 端口。"
                    else -> error.message?.takeIf { it.isNotBlank() } ?: "操作失败，请检查 Mac Helper 状态。"
                }
            } finally {
                busy = false
            }
        }
    }

    suspend fun refresh() {
        val server = linked ?: return
        if (page == 0) {
            status = server.call("status")
            return
        }
        val section = listOf("", "apps", "windows", "list")[page]
        val data = server.call(section, JSONObject().put("path", path))
        val array = data.getJSONArray(if (page == 3) "files" else section)
        entries = List(array.length()) { array.getJSONObject(it) }.sortedWith(
            compareByDescending<JSONObject> { it.optBoolean("dir") || it.optBoolean("running") }.thenBy { it.optString("name").lowercase() },
        )
    }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && linked != null) run {
            upload(context, uri, path, linked)
            refresh()
            message = "上传完成"
        }
    }
    val downloadPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null && linked != null && shareName.isNotEmpty()) run {
            download(context, uri, path, shareName, linked)
            message = "下载完成"
        }
    }

    LaunchedEffect(page, path, linked) {
        entries = emptyList()
        search = ""
        if (linked != null) run { refresh() }
    }
    if (linked != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("设备", "应用", "窗口", "文件").forEachIndexed { index, title ->
                TextButton(enabled = !busy, onClick = { page = index }) {
                    Text(title, color = if (index == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (message.isNotBlank()) Text(message.take(220), color = MaterialTheme.colorScheme.primary)
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (linked == null) {
            item { Text("在目标 Mac 打开 Mac Pen Helper，选择开启连接。在可信网络内输入其显示的配对码。Helper 1.1 起可记住配对，重启无需再次输入。") }
            item {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Mac 的 IP 或主机名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filterNot(Char::isWhitespace).take(128) },
                    label = { Text("配对码 mpr1.…") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Button(enabled = !busy && code.isNotBlank() && host.isNotBlank(), onClick = {
                    run {
                        val server = HelperConnection(host.trim().removeSurrounding("[", "]"), code)
                        server.call("status")
                        update(server, automatic)
                    }
                }) { Text(if (busy) "正在验证…" else "验证并配对") }
            }
        } else if (page == 0) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(linked.host + if (status.has("access") && message.isEmpty()) "  ·  已连接" else "  ·  TCP 57682", Modifier.weight(1f))
                    TextButton(enabled = !busy, onClick = repair) { Text("重新配对") }
                }
            }
            if (status.has("access")) item { Text(if (status.optBoolean("access")) "辅助功能已授权" else "窗口管理、自动键盘和锁屏需在 Mac 授予辅助功能权限。") }
            item {
                ListItem(
                    headlineContent = { Text("焦点进入可编辑文本框时弹出键盘") },
                    supportingContent = { Text("不读取字段内容。密码框和部分自绘控件不会触发。") },
                    trailingContent = { Switch(automatic, enabled = !busy, onCheckedChange = { run { update(linked, it) } }) },
                )
            }
            item {
                val volume = status.optInt("volume", -1)
                if (volume >= 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("音量 $volume%")
                        for ((title, target) in listOf("−" to volume - 5, "+" to volume + 5, "静音" to 0)) {
                            TextButton(enabled = !busy, onClick = {
                                run {
                                    linked.call("volume", JSONObject().put("value", target.coerceIn(0, 100)))
                                    refresh()
                                }
                            }) { Text(title) }
                        }
                    }
                }
            }
            item {
                Text(if (status.optBoolean("shared")) "已开启目录共享" else "若需传文件，请在 Mac 菜单栏 Pen 中选择共享文件夹。")
            }
            item {
                Row {
                    TextButton(enabled = !busy, onClick = { run { refresh() } }) { Text("刷新") }
                    TextButton(enabled = !busy, onClick = { confirmLock = true }) { Text("锁定 Mac") }
                    TextButton(enabled = !busy, onClick = { run { update(null, false) } }) { Text("忘记配对") }
                }
            }
        } else {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(search, { search = it }, Modifier.weight(1f), singleLine = true, label = { Text("筛选") })
                    TextButton(enabled = !busy, onClick = { run { refresh() } }) { Text("刷新") }
                }
            }
            if (page == 3) {
                item {
                    Text("共享目录 /" + if (path == ".") "" else path)
                    Text("单文件上限 16 MiB，同名文件不会被覆盖。")
                    Row {
                        TextButton(enabled = !busy && path != ".", onClick = { path = path.substringBeforeLast('/', ".") }) { Text("上一级") }
                        TextButton(enabled = !busy, onClick = { uploadPicker.launch(arrayOf("*/*")) }) { Text("上传文件") }
                    }
                }
            }
            items(entries.filter { it.getString("name").contains(search, ignoreCase = true) }) { item ->
                val name = item.getString("name")
                val dir = item.optBoolean("dir")
                val action = when (page) {
                    1 -> if (item.optBoolean("running")) "切换" else "启动"
                    2 -> "聚焦"
                    else -> if (dir) "打开" else "下载"
                }
                ListItem(
                    headlineContent = { Text(name) },
                    supportingContent = { if (page == 3 && !dir) Text(item.optLong("size").toString() + " B") },
                    modifier = Modifier.clickable(enabled = !busy) {
                        when (page) {
                            1, 2 -> run {
                                linked.call(if (page == 1) "launch" else "focus", JSONObject().put("id", item.getString("id")))
                                focus(item, false)
                            }
                            else -> if (dir) {
                                path = if (path == ".") name else "$path/$name"
                            } else {
                                shareName = name
                                downloadPicker.launch(name)
                            }
                        }
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(action)
                            if (page == 2 && item.has("aspect")) {
                                TextButton(enabled = !busy, onClick = {
                                    run {
                                        linked.call("focus", JSONObject().put("id", item.getString("id")))
                                        focus(item, true)
                                    }
                                }) { Text("放大") }
                            }
                            if (page == 3 && !dir) {
                                TextButton(enabled = !busy, onClick = { rename = name; replacement = name }) { Text("改名") }
                            }
                        }
                    },
                )
            }
        }
    }
    if (confirmLock && linked != null) {
        AlertDialog(
            onDismissRequest = { confirmLock = false },
            title = { Text("锁定当前 Mac？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLock = false
                    run { linked.call("lock") }
                }) { Text("锁定") }
            },
            dismissButton = { TextButton(onClick = { confirmLock = false }) { Text("取消") } },
        )
    }
    if (rename.isNotEmpty() && linked != null) {
        AlertDialog(
            onDismissRequest = { rename = "" },
            title = { Text("重命名文件") },
            text = { OutlinedTextField(replacement, { replacement = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = replacement.isNotBlank() && replacement != rename, onClick = {
                    val request = JSONObject().put("path", path).put("name", rename).put("id", replacement)
                    rename = ""
                    run {
                        linked.call("rename", request)
                        refresh()
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { rename = "" }) { Text("取消") } },
        )
    }
}
