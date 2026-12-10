package dev.yummyglass.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class DownloadSnapshot(val state: Int, val progress: Float, val bytes: Long)
private data class ConfirmedQueueBatch(val action: QueueAction, val assets: List<PlaybackAsset>)

@UnstableApi
private fun Int.toQueueStage(): QueueStage = when (this) {
    Download.STATE_QUEUED -> QueueStage.QUEUED
    Download.STATE_DOWNLOADING -> QueueStage.DOWNLOADING
    Download.STATE_STOPPED -> QueueStage.STOPPED
    Download.STATE_COMPLETED -> QueueStage.COMPLETED
    Download.STATE_FAILED -> QueueStage.FAILED
    Download.STATE_REMOVING -> QueueStage.REMOVING
    Download.STATE_RESTARTING -> QueueStage.RESTARTING
    else -> QueueStage.UNKNOWN
}

@UnstableApi
@Composable
internal fun DownloadsScreen(dark: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val manager = remember { OfflineMedia.manager(context) }
    var downloads by remember { mutableStateOf<Map<String, DownloadSnapshot>>(emptyMap()) }
    var initialized by remember { mutableStateOf(false) }
    var freeBytes by remember { mutableLongStateOf(-1L) }
    var batch by remember { mutableStateOf<ConfirmedQueueBatch?>(null) }
    val scope = rememberCoroutineScope()
    var dispatching by remember { mutableStateOf(false) }
    var wifiOnly by remember { mutableStateOf(OfflineMedia.wifiOnly(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<PlaybackAsset?>(null) }

    fun action(block: () -> Unit) {
        try { block(); message = null }
        catch (_: Exception) { message = "Не удалось выполнить операцию." }
    }

    fun submit(operation: QueueAction, candidates: List<PlaybackAsset>) {
        if (dispatching) return
        dispatching = true
        scope.launch {
            try {
                val result = dispatchQueueActions(candidates, operation, readStage = { asset ->
                    check(manager.isInitialized)
                    val saved = withContext(Dispatchers.IO) { manager.downloadIndex.getDownload(asset.id) }
                    (manager.currentDownloads.firstOrNull { it.request.id == asset.id } ?: saved)?.state?.toQueueStage()
                }, dispatch = { asset ->
                    when (operation) {
                        QueueAction.ADD -> OfflineMedia.enqueue(context, asset)
                        QueueAction.PAUSE -> OfflineMedia.stop(context, asset.id, true)
                        QueueAction.RESUME -> OfflineMedia.stop(context, asset.id, false)
                    }
                })
                message = "Команд отправлено: ${result.sent}. Пропущено: ${result.skipped}. Ошибок: ${result.failed}."
            } finally {
                dispatching = false
            }
        }
    }

    LaunchedEffect(manager) {
        while (true) {
            val current = manager.currentDownloads.associateBy { it.request.id }
            val saved = withContext(Dispatchers.IO) {
                PlaybackCatalog.assets.mapNotNull { asset ->
                    try {
                        val download = current[asset.id] ?: manager.downloadIndex.getDownload(asset.id)
                        download?.let { asset.id to DownloadSnapshot(it.state, it.percentDownloaded, it.bytesDownloaded) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        asset.id to DownloadSnapshot(-1, -1f, 0L)
                    }
                }.toMap()
            }
            downloads = saved
            freeBytes = withContext(Dispatchers.IO) { OfflineMedia.usableBytes(context) }
            initialized = manager.isInitialized
            delay(500)
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Загрузки", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onBack) { Text("Назад") }
    }
    Row(Modifier.fillMaxWidth().glass(dark, 20).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("Только по Wi-Fi / безлимитной сети", modifier = Modifier.weight(1f))
        Switch(checked = wifiOnly, onCheckedChange = { value ->
            action { OfflineMedia.setWifiOnly(context, value); wifiOnly = value }
        })
    }
    Spacer(Modifier.height(12.dp))
    val usedBytes = downloads.values.sumOf { it.bytes.coerceAtLeast(0L) }
    Text("Занято загрузками: %.1f МБ".format(usedBytes / 1_000_000.0),
        style = MaterialTheme.typography.bodySmall)
    Text(if (freeBytes >= 0) "Свободно: %.1f ГБ".format(freeBytes / 1_000_000_000.0) else "Проверка свободного места",
        style = MaterialTheme.typography.bodySmall)
    val queue = PlaybackCatalog.assets.map { QueueItem(it, downloads[it.id]?.state?.toQueueStage()) }
    val add = queueTargets(queue, QueueAction.ADD)
    val pause = queueTargets(queue, QueueAction.PAUSE)
    val resume = queueTargets(queue, QueueAction.RESUME)
    if (initialized && PlaybackCatalog.assets.isNotEmpty()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = !dispatching && add.isNotEmpty() && hasDownloadSpace(freeBytes),
                onClick = { batch = ConfirmedQueueBatch(QueueAction.ADD, add) }, modifier = Modifier.weight(1f)) { Text("Скачать доступные") }
            TextButton(enabled = !dispatching && pause.isNotEmpty(), onClick = { batch = ConfirmedQueueBatch(QueueAction.PAUSE, pause) },
                modifier = Modifier.weight(1f)) { Text("Пауза всем") }
            TextButton(enabled = !dispatching && resume.isNotEmpty(), onClick = { batch = ConfirmedQueueBatch(QueueAction.RESUME, resume) },
                modifier = Modifier.weight(1f)) { Text("Продолжить все") }
        }
        if (!hasDownloadSpace(freeBytes)) Text("Для новых загрузок нужно не менее 128 МиБ свободного места.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(8.dp))
    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (PlaybackCatalog.assets.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Загрузки серий пока недоступны.")
        }
    } else {
        Text("Проверка воспроизведения", style = MaterialTheme.typography.titleMedium)
        Text("Big Buck Bunny © 2008 Blender Foundation, CC BY 3.0. Тестовый фрагмент.",
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(PlaybackCatalog.assets, key = { it.id }) { asset ->
                val state = downloads[asset.id]
                Column(Modifier.fillMaxWidth().glass(dark, 24).padding(16.dp)) {
                    Text(asset.title, fontWeight = FontWeight.SemiBold)
                    Text(asset.quality, style = MaterialTheme.typography.bodySmall)
                    val status = when (state?.state) {
                        Download.STATE_COMPLETED -> "Готово к просмотру без интернета"
                        Download.STATE_DOWNLOADING -> "Загрузка"
                        Download.STATE_STOPPED -> "Приостановлено"
                        Download.STATE_QUEUED -> "В очереди"
                        Download.STATE_FAILED -> "Ошибка загрузки"
                        Download.STATE_REMOVING, Download.STATE_RESTARTING -> "Обработка"
                        null -> "Не загружено"
                        else -> "Не удалось определить состояние загрузки"
                    }
                    Text(status)
                    if (state != null) {
                        if (state.progress >= 0f) {
                            LinearProgressIndicator(progress = { (state.progress / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        }
                        Text("%.1f МБ".format(state.bytes / 1_000_000.0), style = MaterialTheme.typography.bodySmall)
                    }
                    if (state?.state == Download.STATE_COMPLETED) {
                        Button(onClick = { PlayerActivity.open(context, asset, true) },
                            modifier = Modifier.fillMaxWidth()) { Text("Смотреть офлайн") }
                    } else {
                        TextButton(onClick = { PlayerActivity.open(context, asset, false) }) { Text("Смотреть онлайн") }
                    }
                    when (state?.state) {
                        null, Download.STATE_FAILED -> Button(onClick = { submit(QueueAction.ADD, listOf(asset)) },
                            enabled = initialized && !dispatching && asset.canDownload && hasDownloadSpace(freeBytes), modifier = Modifier.fillMaxWidth()) { Text("Скачать") }
                        Download.STATE_DOWNLOADING, Download.STATE_QUEUED -> TextButton(enabled = !dispatching, onClick = {
                            submit(QueueAction.PAUSE, listOf(asset))
                        }) { Text("Приостановить") }
                        Download.STATE_STOPPED -> TextButton(enabled = !dispatching, onClick = {
                            submit(QueueAction.RESUME, listOf(asset))
                        }) { Text("Продолжить") }
                    }
                    if (state != null && state.state.toQueueStage() !in setOf(QueueStage.REMOVING, QueueStage.UNKNOWN)) {
                        TextButton(enabled = !dispatching, onClick = { deleting = asset }) { Text("Удалить загрузку") }
                    }
                }
            }
        }
    }
    batch?.let { confirmed ->
        val operation = confirmed.action
        val targets = confirmed.assets
        AlertDialog(
            onDismissRequest = { batch = null },
            title = { Text(when (operation) {
                QueueAction.ADD -> "Добавить загрузки?"
                QueueAction.PAUSE -> "Приостановить загрузки?"
                QueueAction.RESUME -> "Продолжить загрузки?"
            }) },
            text = { Text("Количество: ${targets.size}. Завершённые загрузки не изменятся.") },
            confirmButton = {
                TextButton(enabled = !dispatching && targets.isNotEmpty() && (operation != QueueAction.ADD || hasDownloadSpace(freeBytes)),
                    onClick = {
                        batch = null
                        submit(operation, targets)
                    }) { Text("Подтвердить") }
            },
            dismissButton = { TextButton(onClick = { batch = null }) { Text("Отмена") } }
        )
    }
    deleting?.let { asset ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Удалить загрузку?") },
            text = { Text(asset.title) },
            confirmButton = { TextButton(onClick = {
                action { OfflineMedia.remove(context, asset.id) }; deleting = null
            }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Отмена") } })
    }
}
