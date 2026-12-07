package dev.yummyglass.app

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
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
    var launchError by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var positioned by rememberSaveable(initialVideoId, initialEpisode) { mutableStateOf(false) }
    LaunchedEffect(episodes, loading, error) {
        if (!positioned && !loading && error == null && episodes.isNotEmpty()) {
            listState.scrollToItem(episodeStartIndex(episodes, initialVideoId, initialEpisode))
            positioned = true
        }
    }
    TextButton(onClick = onBack) { Text("Назад") }
    Text("Серии", style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(12.dp))
    if (launchError) Text("Не удалось открыть источник.", color = MaterialTheme.colorScheme.error)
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
                    val sources = episode.sources.filter { safePublicHttpsUrl(it.embedUrl) != null }
                    var chosenId by rememberSaveable(episode.number, initialVideoId) {
                        mutableStateOf(sources.firstOrNull { it.id == initialVideoId }?.id ?: sources.firstOrNull()?.id)
                    }
                    var expanded by remember { mutableStateOf(false) }
                    val chosen = sources.firstOrNull { it.id == chosenId } ?: sources.firstOrNull()
                    fun labelFor(source: VideoSource) = listOfNotNull(source.dubbing, source.provider).joinToString(" · ").ifBlank { "Источник" }
                    if (chosen == null) Text("Нет доступного видео")
                    else {
                        Box {
                            OutlinedButton(onClick = { expanded = true }, enabled = sources.size > 1, modifier = Modifier.fillMaxWidth()) { Text(labelFor(chosen)) }
                            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                sources.forEach { source ->
                                    DropdownMenuItem(text = { Text(labelFor(source)) }, onClick = { chosenId = source.id; expanded = false })
                                }
                            }
                        }
                        val source = chosen
                        val url = source.embedUrl?.let(::safePublicHttpsUrl)
                        if (url != null) {
                            if (BuildConfig.DEBUG && embeddedPlayerUrl(url) != null) {
                                Button(onClick = {
                                    launchError = !EmbeddedPlayerActivity.open(context, url, episode.sources)
                                }, modifier = Modifier.fillMaxWidth()) { Text("Смотреть в приложении") }
                            }
                            TextButton(onClick = {
                                launchError = false
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, url.toUri())
                                        .addCategory(Intent.CATEGORY_BROWSABLE)
                                    context.startActivity(intent)
                                } catch (_: Exception) { launchError = true }
                            }) { Text("Открыть в браузере") }
                        }
                    }
                }
            }
        }
    }
}
