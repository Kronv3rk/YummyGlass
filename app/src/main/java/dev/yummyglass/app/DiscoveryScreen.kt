package dev.yummyglass.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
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
internal fun ScheduleScreen(api: YummyApi?, library: LibraryState, dark: Boolean, onOpen: (Anime) -> Unit, onBack: () -> Unit) {
    var items by remember { mutableStateOf<List<ScheduleItem>>(emptyList()) }
    var loading by remember { mutableStateOf(api != null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var stale by remember { mutableStateOf(false) }
    var trackedOnly by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var pending by remember { mutableStateOf<EpisodeReminder?>(null) }
    var reminderMessage by remember { mutableStateOf<String?>(null) }
    var changed by remember { mutableIntStateOf(0) }
    fun schedule(item: EpisodeReminder) {
        try {
            EpisodeReminders.schedule(context, item)
            reminderMessage = "Напоминание установлено."
            changed++
        } catch (_: Exception) { reminderMessage = "Не удалось установить напоминание. Проверьте разрешение уведомлений." }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val item = pending
        pending = null
        if (granted && item != null) schedule(item)
        else reminderMessage = "Уведомления не разрешены."
    }
    LaunchedEffect(api, retry) {
        if (api != null) {
            loading = true; failed = false
            try { val result = api.schedule(force = retry > 0); items = result.value; stale = result.stale }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { loading = false }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Расписание", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onBack) { Text("Назад") }
    }
    if (api != null) {
        FilterChip(selected = trackedOnly, onClick = { trackedOnly = !trackedOnly }, label = { Text("Из моей библиотеки") })
    }
    if (stale) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Сохранённое расписание", modifier = Modifier.weight(1f))
        TextButton(onClick = { retry++ }) { Text("Обновить") }
    }
    reminderMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    Spacer(Modifier.height(12.dp))
    val tracked = library.entries.filter { it.status in setOf(WatchStatus.WATCHING, WatchStatus.PLANNED) }.map { it.anime.id }.toSet()
    val visible = if (trackedOnly) items.filter { it.anime.id in tracked } else items
    when {
        api == null -> Text("Расписание доступно при подключении каталога YummyAnime.")
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        failed -> Column {
            Text("Не удалось загрузить расписание.")
            TextButton(onClick = { retry++ }) { Text("Повторить") }
        }
        visible.isEmpty() -> Text("Нет запланированных выходов.")
        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(visible, key = { it.anime.id }) { entry ->
                val date = entry.nextEpochSeconds?.let {
                    DateTimeFormatter.ofPattern("EEE, d MMMM · HH:mm", Locale.forLanguageTag("ru"))
                        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(it))
                } ?: "Дата уточняется"
                val aired = entry.anime.airedEpisodes?.let { " · вышло $it" }.orEmpty()
                Column {
                    LibraryRow(entry.anime, date + aired, dark) { onOpen(entry.anime) }
                    val saved = remember(entry.anime.id, changed) { EpisodeReminders.get(context, entry.anime.id) }
                    if (saved != null) {
                        TextButton(onClick = {
                            EpisodeReminders.cancel(context, entry.anime.id); changed++
                        }) { Text("Отменить напоминание") }
                    } else if (!stale && reminderEligible(entry.nextEpochSeconds, System.currentTimeMillis() / 1000)) {
                        TextButton(onClick = {
                            val item = EpisodeReminder(entry.anime.id, entry.anime.title, checkNotNull(entry.nextEpochSeconds))
                            if (EpisodeReminders.permitted(context)) schedule(item)
                            else if (android.os.Build.VERSION.SDK_INT >= 33) {
                                pending = item
                                permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            } else reminderMessage = "Разрешите уведомления в настройках Android."
                        }) { Text("Напомнить") }
                    }
                }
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
                val options = listOf(null to "Последнее добавленное", "catalog" to "Все аниме", "year" to "По году выпуска", "title" to "По названию") +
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
