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
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class DownloadSnapshot(val state: Int, val progress: Float, val bytes: Long)

@UnstableApi
@Composable
internal fun DownloadsScreen(dark: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val manager = remember { OfflineMedia.manager(context) }
    var downloads by remember { mutableStateOf<Map<String, DownloadSnapshot>>(emptyMap()) }
    var wifiOnly by remember { mutableStateOf(OfflineMedia.wifiOnly(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<PlaybackAsset?>(null) }

    fun action(block: () -> Unit) {
        try { block(); message = null }
        catch (_: Exception) { message = "Не удалось выполнить операцию." }
    }

    LaunchedEffect(manager) {
        while (true) {
            val current = manager.currentDownloads.associateBy { it.request.id }
            val saved = withContext(Dispatchers.IO) {
                PlaybackCatalog.assets.mapNotNull { asset ->
                    val download = current[asset.id] ?: runCatching { manager.downloadIndex.getDownload(asset.id) }.getOrNull()
                    download?.let { asset.id to DownloadSnapshot(it.state, it.percentDownloaded,
                        it.bytesDownloaded) }
                }.toMap()
            }
            downloads = saved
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
    Spacer(Modifier.height(8.dp))
    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (PlaybackCatalog.assets.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Нет загруженных серий.")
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
                        else -> "Не загружено"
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
                        null, Download.STATE_FAILED -> Button(onClick = { action { OfflineMedia.enqueue(context, asset) } },
                            enabled = asset.canDownload, modifier = Modifier.fillMaxWidth()) { Text("Скачать") }
                        Download.STATE_DOWNLOADING, Download.STATE_QUEUED -> TextButton(onClick = {
                            action { OfflineMedia.stop(context, asset.id, true) }
                        }) { Text("Приостановить") }
                        Download.STATE_STOPPED -> TextButton(onClick = {
                            action { OfflineMedia.stop(context, asset.id, false) }
                        }) { Text("Продолжить") }
                    }
                    if (state != null && state.state != Download.STATE_REMOVING) {
                        TextButton(onClick = { deleting = asset }) { Text("Удалить загрузку") }
                    }
                }
            }
        }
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
