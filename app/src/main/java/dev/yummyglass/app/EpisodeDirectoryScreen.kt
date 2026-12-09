package dev.yummyglass.app

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.*

import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun EpisodeDirectoryScreen(
    episodes: List<Episode>,
    loading: Boolean,
    error: String?,
    dark: Boolean,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    initialVideoId: Long? = null,
    initialEpisode: String? = null
) {
    val context = LocalContext.current
    var launchError by remember { mutableStateOf<String?>(null) }
    var playingNumber by rememberSaveable(initialVideoId, initialEpisode) { mutableStateOf<String?>(null) }
    var nextFromUrl by rememberSaveable(initialVideoId, initialEpisode) { mutableStateOf<String?>(null) }
    var nextSelectionId by rememberSaveable(initialVideoId, initialEpisode) { mutableStateOf<Long?>(null) }
    val playerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val url = embeddedPlayerUrl(result.data?.getStringExtra(EmbeddedPlayerActivity.RESULT_NEXT_FROM))
        if (result.resultCode == Activity.RESULT_OK && playingNumber != null && url != null) nextFromUrl = url
        else { playingNumber = null; nextFromUrl = null }
    }
    fun launchEpisode(episode: Episode, source: VideoSource) {
        val url = embeddedPlayerUrl(source.embedUrl) ?: return
        val sources = embeddedSources(episode.sources)
        val allowedNext = sources.mapNotNull { option ->
            embeddedPlayerUrl(option.embedUrl)?.takeIf { nextEmbeddedEpisode(episodes, episode.number, it) != null }
        }.toSet()
        val intent = EmbeddedPlayerActivity.createIntent(context, url, sources, episode.number, allowedNext)
        if (intent == null) { launchError = "Не удалось открыть источник."; return }
        playingNumber = episode.number
        launchError = if (runCatching { playerLauncher.launch(intent) }.isSuccess) null else {
            playingNumber = null
            "Не удалось открыть источник."
        }
    }
    val requestedEpisode = remember(episodes, initialVideoId, initialEpisode) {
        initialVideoId?.let { id ->
            episodes.firstOrNull { episode -> episode.sources.any { it.id == id } }?.number
                ?: episodes.firstOrNull { it.number == initialEpisode }?.number
        }
    }
    val listState = rememberLazyListState()
    var positioned by rememberSaveable(initialVideoId, initialEpisode) { mutableStateOf(false) }
    LaunchedEffect(episodes, loading, error) {
        if (!positioned && !loading && error == null && episodes.isNotEmpty()) {
            listState.scrollToItem(episodeStartIndex(episodes, initialVideoId, initialEpisode))
            positioned = true
        }
    }
    LaunchedEffect(nextFromUrl, playingNumber, episodes, loading, error) {
        val from = nextFromUrl ?: return@LaunchedEffect
        val number = playingNumber ?: return@LaunchedEffect
        if (loading || (episodes.isEmpty() && error == null)) return@LaunchedEffect
        nextFromUrl = null
        playingNumber = null
        val next = if (error == null) nextEmbeddedEpisode(episodes, number, from) else null
        if (next == null) {
            launchError = "Следующая серия недоступна с выбранной озвучкой."
        } else {
            nextSelectionId = next.source.id
            listState.requestScrollToItem(episodes.indexOf(next.episode))
            launchEpisode(next.episode, next.source)
        }
    }
    TextButton(onClick = onBack) { Text("Назад") }
    Text("Серии", style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(12.dp))
    launchError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        error != null -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Text(error)
            TextButton(onClick = onRetry) { Text("Повторить") }
        }
        episodes.isEmpty() -> Text("Серии пока недоступны.")
        else -> LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(episodes, key = { it.number }) { episode ->
                Column(Modifier.fillMaxWidth().glass(dark, 20).padding(16.dp)) {
                    Text("Серия ${episode.number}", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    val sources = if (BuildConfig.EMBEDDED_PLAYBACK) embeddedSources(episode.sources) else emptyList()
                    var chosenId by rememberSaveable(episode.number, initialVideoId, initialEpisode) {
                        mutableStateOf(if (episode.number == requestedEpisode) initialVideoId else sources.firstOrNull()?.id)
                    }
                    LaunchedEffect(nextSelectionId) {
                        val id = nextSelectionId
                        if (id != null && sources.any { it.id == id }) {
                            chosenId = id
                            nextSelectionId = null
                        }
                    }
                    var expanded by remember { mutableStateOf(false) }
                    val chosen = sources.firstOrNull { it.id == chosenId }
                    fun labelFor(source: VideoSource) = listOfNotNull(source.dubbing, source.provider).joinToString(" · ").ifBlank { "Источник" }
                    Text("Озвучка и источник", style = MaterialTheme.typography.labelLarge)
                    val available = sources.size
                    val total = episode.sources.size
                    Text("$available из $total источников ${if (available == 1) "поддерживается" else "поддерживаются"}",
                        style = MaterialTheme.typography.bodySmall)
                    if (sources.isEmpty()) Text("Нет источника для просмотра в приложении")
                    else if (chosen == null) Text("Выбранный источник недоступен", color = MaterialTheme.colorScheme.error)
                    if (episode.sources.isNotEmpty()) Box {
                        OutlinedButton(onClick = { expanded = true },
                            enabled = chosen == null || total > 1, modifier = Modifier.fillMaxWidth()) {
                            Text(chosen?.let(::labelFor) ?: "Выбрать другой источник", modifier = Modifier.weight(1f))
                            val color = LocalContentColor.current
                            Canvas(Modifier.size(12.dp)) {
                                drawLine(color, Offset(0f, size.height * .25f), Offset(size.width / 2, size.height * .75f), strokeWidth = 2.dp.toPx())
                                drawLine(color, Offset(size.width / 2, size.height * .75f), Offset(size.width, size.height * .25f), strokeWidth = 2.dp.toPx())
                            }
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                            episode.sources.forEach { source ->
                                val availability = sourceAvailability(source, BuildConfig.EMBEDDED_PLAYBACK)
                                DropdownMenuItem(enabled = availability == SourceAvailability.SUPPORTED,
                                    text = {
                                        Column {
                                            Text(labelFor(source))
                                            source.views?.let { Text("Просмотры: $it", style = MaterialTheme.typography.bodySmall) }
                                            if (availability != SourceAvailability.SUPPORTED) Text(availability.reason,
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                    }, onClick = { chosenId = source.id; expanded = false })
                            }
                        }
                    }
                    if (chosen != null) {
                        Text("Просмотры: ${chosen.views ?: "нет данных"}", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { launchEpisode(episode, chosen) },
                            modifier = Modifier.fillMaxWidth()) { Text("Смотреть в приложении") }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {}, enabled = false) { Text("Скачать") }
                            Text("Нет прямой ссылки для скачивания", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
