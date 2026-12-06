package dev.yummyglass.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException

@Composable
internal fun ScheduleScreen(api: YummyApi?, dark: Boolean, onOpen: (Anime) -> Unit, onBack: () -> Unit) {
    var items by remember { mutableStateOf<List<ScheduleItem>>(emptyList()) }
    var loading by remember { mutableStateOf(api != null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(api, retry) {
        if (api != null) {
            loading = true; failed = false
            try { items = api.schedule() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { loading = false }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Расписание", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onBack) { Text("Назад") }
    }
    Spacer(Modifier.height(12.dp))
    when {
        api == null -> Text("Расписание доступно при подключении каталога YummyAnime.")
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        failed -> Column {
            Text("Не удалось загрузить расписание.")
            TextButton(onClick = { retry++ }) { Text("Повторить") }
        }
        items.isEmpty() -> Text("Нет запланированных выходов.")
        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items, key = { it.anime.id }) { entry ->
                val date = entry.nextEpochSeconds?.let {
                    DateTimeFormatter.ofPattern("EEE, d MMMM · HH:mm", Locale.forLanguageTag("ru"))
                        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(it))
                } ?: "Дата уточняется"
                val aired = entry.anime.airedEpisodes?.let { " · вышло $it" }.orEmpty()
                LibraryRow(entry.anime, date + aired, dark) { onOpen(entry.anime) }
            }
        }
    }
}

@Composable
internal fun DiscoveryDialog(filter: DiscoveryFilter, demo: Boolean, onApply: (DiscoveryFilter) -> Unit, onClose: () -> Unit) {
    var year by remember { mutableStateOf(filter.year?.toString().orEmpty()) }
    var status by remember { mutableStateOf(filter.status) }
    var sort by remember { mutableStateOf(filter.sort) }
    val valid = year.isBlank() || year.toIntOrNull() in 1900..2100
    AlertDialog(onDismissRequest = onClose, title = { Text("Фильтры") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(year, { year = it.filter(Char::isDigit).take(4) }, label = { Text("Год выпуска") },
                    singleLine = true, isError = !valid, modifier = Modifier.fillMaxWidth())
                if (!demo) {
                    Text("Статус", modifier = Modifier.padding(top = 12.dp))
                    listOf(null to "Все", "ongoing" to "Выходит", "released" to "Завершён", "announcement" to "Анонс").forEach { (value, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = status == value, onClick = { status = value })
                            Text(label)
                        }
                    }
                }
                Text("Сортировка", modifier = Modifier.padding(top = 12.dp))
                val options = listOf(null to "По умолчанию", "year" to "Сначала новые", "title" to "По названию") +
                    if (demo) emptyList() else listOf("rating" to "По рейтингу")
                options.forEach { (value, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = sort == value, onClick = { sort = value })
                        Text(label)
                    }
                }
            }
        }, confirmButton = {
            TextButton(enabled = valid, onClick = { onApply(DiscoveryFilter(year.toIntOrNull(), status, sort)) }) { Text("Применить") }
        }, dismissButton = { TextButton(onClick = { onApply(DiscoveryFilter()) }) { Text("Сбросить") } })
}
