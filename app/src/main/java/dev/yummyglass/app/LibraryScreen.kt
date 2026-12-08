package dev.yummyglass.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun LibraryScreen(state: LibraryState, dark: Boolean, onOpen: (Anime) -> Unit, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf("all") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Мои аниме", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onBack) { Text("Назад") }
    }
    Text("На этом устройстве", style = MaterialTheme.typography.bodySmall)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { FilterChip(selected = tab == "all", onClick = { tab = "all" }, label = { Text("Все") }) }
        items(WatchStatus.entries) { status ->
            FilterChip(selected = tab == status.name, onClick = { tab = status.name }, label = { Text(status.label) })
        }
        item { FilterChip(selected = tab == "recent", onClick = { tab = "recent" }, label = { Text("Недавние") }) }
    }
    val entries = state.entries.filter { tab == "all" || it.status.name == tab }
    if ((tab == "recent" && state.recent.isEmpty()) || (tab != "recent" && entries.isEmpty())) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Здесь пока ничего нет")
        }
    } else {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (tab == "recent") {
                items(state.recent, key = { it.id }) { anime -> LibraryRow(anime, "Открывали недавно", dark) { onOpen(anime) } }
            } else {
                items(entries, key = { it.anime.id }) { entry ->
                    val count = entry.anime.episodes?.let { " из $it" }.orEmpty()
                    LibraryRow(entry.anime, "${entry.status.label} · ${entry.watched}$count серий", dark) { onOpen(entry.anime) }
                }
            }
        }
    }
}

@Composable
internal fun LibraryRow(anime: Anime, subtitle: String, dark: Boolean, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().glass(dark, 20).clickable(onClick = onOpen).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Poster(anime, Modifier.width(64.dp).aspectRatio(.70f))
        Column(Modifier.weight(1f)) {
            Text(anime.title, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun LibraryControls(anime: Anime, entry: LibraryEntry?, onStatus: (WatchStatus) -> Unit,
                             onProgress: (Int) -> Unit, onRemove: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(entry?.status?.label ?: "Добавить в мои аниме")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            WatchStatus.entries.forEach { status ->
                DropdownMenuItem(text = { Text(status.label) }, onClick = { expanded = false; onStatus(status) })
            }
            if (entry != null) DropdownMenuItem(text = { Text("Убрать из библиотеки") },
                onClick = { expanded = false; onRemove() })
        }
    }
    if (entry != null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Просмотрено: ${entry.watched}" + (anime.episodes?.let { " / $it" } ?: ""), modifier = Modifier.weight(1f))
            OutlinedButton(enabled = entry.watched > 0, onClick = { onProgress(entry.watched - 1) }) { Text("−") }
            OutlinedButton(enabled = entry.watched < (anime.episodes ?: Int.MAX_VALUE),
                onClick = { onProgress(entry.watched + 1) }) { Text("+") }
        }
    }
}
