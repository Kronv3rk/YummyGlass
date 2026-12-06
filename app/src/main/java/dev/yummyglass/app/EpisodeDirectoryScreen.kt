package dev.yummyglass.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
    onBack: () -> Unit
) {
    TextButton(onClick = onBack) { Text("Назад") }
    Text("Серии", style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(12.dp))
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
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(episodes, key = { it.number }) { episode ->
                Column(Modifier.fillMaxWidth().glass(dark, 20).padding(16.dp)) {
                    Text("Серия ${episode.number}", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    episode.sources.forEach { source ->
                        val label = listOfNotNull(source.dubbing, source.provider).joinToString(" · ")
                        Text(label.ifBlank { "Источник без названия" },
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
