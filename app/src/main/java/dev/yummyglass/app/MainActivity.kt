package dev.yummyglass.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { YummyGlass() }
    }
}

private fun errorMessage(e: Exception): String = when {
    e is ApiFailure && e.status in listOf(401, 403) -> "Каталог временно недоступен."
    e is ApiFailure && e.status in listOf(420, 429) -> "Слишком много запросов. Повторите позже."
    e is ApiFailure -> "Сервис недоступен (HTTP ${e.status})."
    e is java.io.IOException -> "Не удалось подключиться к сервису."
    else -> "Не удалось прочитать ответ сервиса."
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun YummyGlass() {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) darkColorScheme(
        primary = Color(0xFFD8C9FF), background = Color(0xFF0D1423)
    ) else lightColorScheme(primary = Color(0xFF534291), background = Color(0xFFF0F3FA))
    MaterialTheme(colorScheme = scheme) {
        var query by rememberSaveable { mutableStateOf("") }
        val searchFocus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        var settingsDialog by remember { mutableStateOf(false) }
        var section by rememberSaveable { mutableStateOf("catalog") }
        var focusSearch by remember { mutableStateOf(false) }
        var filters by rememberSaveable(stateSaver = DiscoveryFilterSaver) { mutableStateOf(DiscoveryFilter()) }
        var filterDialog by remember { mutableStateOf(false) }
        val context = LocalContext.current
        val demo = BuildConfig.YUMMY_APPLICATION_TOKEN.isBlank()
        val store = remember(context, demo) { LibraryStore(context, demo) }
        var library by remember(store) { mutableStateOf(LibraryState()) }
        var libraryLoaded by remember(store) { mutableStateOf(false) }
        var libraryReadable by remember(store) { mutableStateOf(false) }
        var libraryError by remember(store) { mutableStateOf<String?>(null) }
        var syncRevision by remember { mutableIntStateOf(0) }
        fun updateLibrary(next: LibraryState, requestSync: Boolean = true): Boolean {
            if (!libraryReadable) return false
            if (runCatching { store.save(next) }.getOrDefault(false)) {
                val statusesChanged = next.entries.associate { it.anime.id to it.status } !=
                    library.entries.associate { it.anime.id to it.status }
                library = next
                if (requestSync && statusesChanged) syncRevision++
                libraryError = null
                return true
            }
            libraryError = "Не удалось сохранить библиотеку."
            return false
        }
        var selected by rememberSaveable(stateSaver = CatalogSelectionSaver) { mutableStateOf<Anime?>(null) }
        var paging by remember(query, filters) { mutableStateOf(CatalogPaging()) }
        var pagingStale by remember(query, filters) { mutableStateOf(false) }
        var requestedOffset by remember(query, filters) { mutableIntStateOf(0) }
        var detail by remember { mutableStateOf<Anime?>(null) }
        var detailStale by remember(selected?.id) { mutableStateOf(false) }
        var loading by remember(query, filters) { mutableStateOf(false) }
        var detailLoading by remember { mutableStateOf(false) }
        var error by remember(query, filters) { mutableStateOf<String?>(null) }
        var detailError by remember { mutableStateOf<String?>(null) }
        var retry by remember { mutableIntStateOf(0) }
        var detailRetry by remember { mutableIntStateOf(0) }
        var showEpisodes by rememberSaveable { mutableStateOf(false) }
        var initialVideoId by rememberSaveable { mutableStateOf<Long?>(null) }
        var initialEpisode by rememberSaveable { mutableStateOf<String?>(null) }
        var episodes by remember(selected?.id) { mutableStateOf<List<Episode>>(emptyList()) }
        var episodesLoading by remember(selected?.id) { mutableStateOf(false) }
        var episodesError by remember(selected?.id) { mutableStateOf<String?>(null) }
        var episodesRetry by remember { mutableIntStateOf(0) }
        val api = remember { BuildConfig.YUMMY_APPLICATION_TOKEN.takeIf { it.isNotBlank() }?.let { YummyApi(it, java.io.File(context.cacheDir, "public_catalog_v1")) } }
        val accountVault = remember(context) { SessionVault(context) }
        val statusBaseline = remember(context) {
            StatusBaselineStore(java.io.File(context.noBackupFilesDir, "account_status_baseline.json"))
        }
        var startupSyncBusy by remember(api) { mutableStateOf(api != null) }
        var startupSyncMessage by remember(api) { mutableStateOf<String?>(null) }
        LaunchedEffect(api, libraryLoaded, libraryReadable) {
            if (!libraryLoaded) return@LaunchedEffect
            if (api == null || !libraryReadable) {
                startupSyncBusy = false
                return@LaunchedEffect
            }
            // Collect sequentially; do not cancel a write just because another status changed.
            snapshotFlow { settingsDialog to syncRevision }.collect { (dialogOpen, _) ->
                if (dialogOpen) return@collect
                startupSyncBusy = true
                try {
                    val result = syncStoredStatuses(api, accountVault, statusBaseline,
                        local = { library }, saveLocal = { updateLibrary(it, requestSync = false) })
                    startupSyncMessage = result?.let {
                        "Отправлено: ${it.uploaded}. Расхождений: ${it.conflicts.size}. " +
                            if (it.deferred.isEmpty()) "" else "Ожидают обновления: ${it.deferred.size}."
                    }?.trim()
                } catch (e: CancellationException) { throw e }
                catch (_: AccountIdentityException) { startupSyncMessage = "Аккаунт изменился. Войдите заново." }
                catch (e: ApiFailure) {
                    startupSyncMessage = if (e.status == 401) "Сессия истекла. Войдите заново."
                        else "Не удалось обновить библиотеку (HTTP ${e.status})."
                } catch (_: Exception) { startupSyncMessage = "Не удалось обновить библиотеку. Проверьте аккаунт и подключение." }
                finally { startupSyncBusy = false }
            }
        }
        val showRecent = api != null && query.isBlank() && filters == DiscoveryFilter()
        val recentListState = rememberLazyListState()
        val catalogGridState = key(query, filters) { rememberLazyGridState() }
        var recentState by remember { mutableStateOf(RecentFeedState()) }
        var recentRefresh by remember { mutableIntStateOf(0) }
        LaunchedEffect(api, showRecent, recentRefresh) {
            if (api != null && showRecent) {
                recentState = recentState.begin()
                try { recentState = recentState.succeeded(api.recentVideos()) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { recentState = recentState.failed(e, errorMessage(e)) }
                finally { if (recentState.loading) recentState = recentState.copy(loading = false) }
            }
        }
        LaunchedEffect(api, query, filters, retry, requestedOffset) {
            if (requestedOffset == 0) { paging = CatalogPaging(); pagingStale = false }
            error = null
            loading = api != null && !showRecent
            if (api != null && !showRecent) {
                try {
                    if (query.isNotBlank()) delay(350)
                    val page = api.catalog(query, requestedOffset, filters, force = retry > 0)
                    paging = paging.append(page.value)
                    pagingStale = pagingStale || page.stale
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = errorMessage(e) }
                finally { loading = false }
            }
        }
        LaunchedEffect(api, selected?.id, detailRetry) {
            detail = null
            detailError = null
            val item = selected
            detailLoading = api != null && item != null
            if (api != null && item != null) {
                try { val result = api.detail(item.id, force = detailRetry > 0); detail = result.value; detailStale = result.stale }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { detailError = errorMessage(e) }
                finally { detailLoading = false }
            }
        }
        LaunchedEffect(api, selected?.id, showEpisodes, episodesRetry) {
            val item = selected
            if (api != null && item != null && showEpisodes) {
                episodesLoading = true
                episodesError = null
                try { episodes = api.episodes(item.id) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { episodesError = errorMessage(e) }
                finally { episodesLoading = false }
            }
        }
        LaunchedEffect(store) {
            try {
                library = withContext(Dispatchers.IO) { store.load() }
                libraryReadable = true
                selected?.let { item ->
                    val saved = library.recent.firstOrNull { it.id == item.id } ?: item
                    updateLibrary(library.opened(saved))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                libraryError = "Не удалось прочитать библиотеку. Данные не перезаписаны."
            } finally {
                libraryLoaded = true
            }
        }
        fun openAnime(anime: Anime) {
            detail = null
            showEpisodes = false
            initialVideoId = null; initialEpisode = null
            detailRetry = 0; episodesRetry = 0
            selected = anime
            if (libraryReadable) updateLibrary(library.opened(anime))
        }
        fun navigate(target: AppSection) {
            selected = null; detail = null; showEpisodes = false
            keyboard?.hide()
            section = target.route
            if (target.route == "library") syncRevision++
            if (target == AppSection.CATALOG) { query = ""; focusSearch = false }
            else focusSearch = target == AppSection.SEARCH
        }
        val results = remember(api, query, filters, paging) {
            if (api == null) filterDemo(searchCatalog(sampleCatalog, query), filters) else paging.items
        }
        val recommended = remember(results, library, query, filters) {
            if (query.isBlank() && filters == DiscoveryFilter()) recommendAnime(results, library) else emptyList()
        }
        val background = if (dark) listOf(Color(0xFF101A30), Color(0xFF291F42), Color(0xFF0A1421))
            else listOf(Color(0xFFE5EFFF), Color(0xFFF4E7FA), Color(0xFFE7F4F7))
        BackHandler(enabled = selected != null || section != "catalog") {
            if (showEpisodes) showEpisodes = false
            else if (selected != null) { selected = null; detail = null }
            else navigate(AppSection.CATALOG)
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(Brush.linearGradient(background)).safeDrawingPadding()) {
            val layout = layoutPolicy(maxWidth.value.toInt())
            Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (layout.sidebar) GlassNavigation(dark, AppSection.fromRoute(section), true,
                    modifier = Modifier.width(196.dp).fillMaxHeight(), onNavigate = ::navigate)
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).widthIn(max = 1120.dp).fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)) {
                val current = selected
                if (current == null && section == "downloads") {
                    CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
                        DownloadsScreen(dark, onBack = { navigate(AppSection.CATALOG) })
                    }
                } else if (current == null && section == "library") {
                    CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
                        libraryError?.let { Text(it, color = scheme.error) }
                        startupSyncMessage?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                            TextButton(enabled = !startupSyncBusy, onClick = { syncRevision++ }) { Text("Синхронизировать") }
                        }
                        if (startupSyncBusy) Text("Обновление библиотеки…", style = MaterialTheme.typography.bodySmall)
                        if (!libraryLoaded) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else LibraryScreen(library, dark, onOpen = ::openAnime, onBack = { navigate(AppSection.CATALOG) })
                    }
                } else if (current == null && section == "schedule") {
                    CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
                        ScheduleScreen(api, library, dark, onOpen = ::openAnime, onBack = { navigate(AppSection.CATALOG) })
                    }
                } else if (current == null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("YummyGlass", fontSize = 14.sp, color = scheme.onBackground.copy(alpha = .7f))
                            Text("Каталог", fontSize = 34.sp, fontWeight = FontWeight.SemiBold, color = scheme.onBackground)
                        }
                        TextButton(enabled = libraryLoaded && !startupSyncBusy, onClick = { settingsDialog = true }) {
                            Text("Аккаунт")
                        }
                    }
                    Text(if (api == null) "Демо-каталог" else "YummyAnime", color = scheme.onBackground.copy(alpha = .7f))
                    Spacer(Modifier.height(12.dp))
                    LaunchedEffect(focusSearch) { if (focusSearch) { searchFocus.requestFocus(); keyboard?.show(); focusSearch = false } }
                    OutlinedTextField(
                        value = query, onValueChange = { query = it; section = if (it.isBlank()) "catalog" else "search" },
                        modifier = Modifier.fillMaxWidth().glass(dark, 24).focusRequester(searchFocus),
                        placeholder = { Text(if (api == null) "Название или жанр" else "Поиск аниме") },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = Color.Transparent, focusedBorderColor = scheme.primary
                        )
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (showRecent) "Последнее добавленное" else if (filters == DiscoveryFilter()) "Все аниме" else "Фильтры применены",
                            color = scheme.onBackground, modifier = Modifier.weight(1f))
                        if (showRecent) TextButton(enabled = !recentState.loading, onClick = { recentRefresh++ }) { Text("Обновить") }
                        TextButton(onClick = { keyboard?.hide(); filterDialog = true }) { Text("Фильтры") }
                    }
                    if (pagingStale) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Сохранённый каталог · без обновления", color = scheme.onBackground, modifier = Modifier.weight(1f))
                            TextButton(onClick = { requestedOffset = 0; retry++ }) { Text("Обновить") }
                        }
                    }
                    if (showRecent) {
                        if (recentState.loading && recentState.items.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (recentState.error != null && recentState.items.isNotEmpty()) {
                            Text("Не удалось обновить. Показаны ранее загруженные серии.", color = scheme.onBackground)
                        }
                        when {
                            recentState.loading && recentState.items.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            recentState.error != null && recentState.items.isEmpty() -> Column(Modifier.weight(1f)) {
                                Text(recentState.error.orEmpty(), color = scheme.onBackground)
                                TextButton(onClick = { recentRefresh++ }) { Text("Повторить") }
                            }
                            recentState.items.isEmpty() -> Text("Новых серий пока нет.", color = scheme.onBackground)
                            else -> LazyColumn(Modifier.weight(1f), state = recentListState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(recentState.items, key = { it.id }) { video ->
                                    val details = video.episode?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it серия" }.orEmpty()
                                    val time = video.date?.let { java.time.format.DateTimeFormatter.ofPattern("dd.MM · HH:mm")
                                        .withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochSecond(it)) }
                                    LibraryRow(video.anime, listOfNotNull(details.takeIf { it.isNotBlank() }, time).joinToString(" · "), dark) { openAnime(video.anime); initialVideoId = video.id; initialEpisode = video.episode; showEpisodes = true }
                                }
                            }
                        }
                    } else if (loading && results.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else if (results.isEmpty()) {
                        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(error ?: "Ничего не найдено", color = scheme.onBackground)
                            if (error != null) TextButton(onClick = { retry++ }) { Text("Повторить") }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(layout.posterWidth.dp), modifier = Modifier.weight(1f),
                            state = catalogGridState,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {

                            if (recommended.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                                Column {
                                    Text("Может понравиться", color = scheme.onBackground, fontWeight = FontWeight.SemiBold)
                                    Text("По жанрам из вашей библиотеки", color = scheme.onBackground.copy(alpha = .7f), fontSize = 12.sp)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        items(recommended, key = { it.id }) { anime ->
                                            Column(Modifier.width(112.dp).clickable { openAnime(anime) }.padding(vertical = 8.dp)) {
                                                Poster(anime, Modifier.fillMaxWidth().aspectRatio(.70f))
                                                Text(anime.title, color = scheme.onBackground, maxLines = 2, fontSize = 13.sp)
                                            }
                                        }
                                    }
                                }
                            }
                            items(results, key = { it.id }) { anime ->
                                AnimeCard(anime, dark) { openAnime(anime) }
                            }
                            if (api != null && (paging.hasMore || loading || error != null)) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Column(Modifier.fillMaxWidth().padding(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally) {
                                        when {
                                            loading -> CircularProgressIndicator()
                                            error != null -> {
                                                Text(error ?: "", color = scheme.onBackground)
                                                TextButton(onClick = { retry++ }) { Text("Повторить") }
                                            }
                                            paging.hasMore -> TextButton(onClick = {
                                                loading = true
                                                requestedOffset = paging.nextOffset
                                            }) { Text("Показать ещё") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (showEpisodes) {
                    CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
                        EpisodeDirectoryScreen(episodes, episodesLoading, episodesError, dark,
                            onRetry = { episodesRetry++ }, onBack = { showEpisodes = false },
                            initialVideoId = initialVideoId, initialEpisode = initialEpisode)
                    }
                } else {
                    val item = detail ?: current
                    TextButton(onClick = { selected = null; detail = null }) { Text("Назад") }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Poster(item, Modifier.widthIn(max = if (layout.sidebar) 320.dp else 240.dp).fillMaxWidth().aspectRatio(.70f))
                        }
                        Spacer(Modifier.height(24.dp))
                        Text(item.title, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, color = scheme.onBackground)
                        Spacer(Modifier.height(12.dp))
                        Column(Modifier.fillMaxWidth().glass(dark, 26).padding(20.dp)) {
                            item.year?.let { Text(it.toString(), color = scheme.onBackground) }
                            item.type?.let { Text(it, color = scheme.onBackground) }
                            if (item.genre.isNotBlank()) Text(item.genre, color = scheme.onBackground)
                            item.episodes?.let { Text("Серий: $it", color = scheme.onBackground) }
                            item.airedEpisodes?.let { Text("Вышло: $it", color = scheme.onBackground) }
                            if (detailStale) Text("Сохранённая карточка", color = scheme.onBackground)
                            if (detailLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                            detailError?.let {
                                Text(it, color = scheme.onBackground)
                                TextButton(onClick = { detailRetry++ }) { Text("Повторить") }
                            }
                        }
                        item.description?.let {
                            Spacer(Modifier.height(16.dp))
                            Text(it, color = scheme.onBackground)
                        }
                        Spacer(Modifier.height(12.dp))
                        CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
                            libraryError?.let { Text(it, color = scheme.error) }
                            if (!libraryLoaded) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else if (libraryReadable) LibraryControls(item, library.entries.firstOrNull { it.anime.id == item.id },
                                onStatus = { updateLibrary(library.save(item, it)) },
                                onProgress = { updateLibrary(library.progress(item.id, it)) },
                                onRemove = { updateLibrary(library.remove(item.id)) })
                        }
                        if (api != null) {
                            Button(onClick = { showEpisodes = true }, modifier = Modifier.fillMaxWidth()) { Text("Серии") }
                        }
                        if (api != null) Text("Доступные серии открываются у видеопровайдера.", color = scheme.onBackground.copy(alpha = .75f))
                    }
                }
            }
                    if (!layout.sidebar && selected == null) {
                        Spacer(Modifier.height(8.dp))
                        GlassNavigation(dark, AppSection.fromRoute(section), false,
                            modifier = Modifier.widthIn(max = 580.dp).fillMaxWidth(), onNavigate = ::navigate)
                    }
                }
            }
        }
        if (filterDialog) DiscoveryDialog(filters, demo, onApply = { filters = it; filterDialog = false },
            onClose = { filterDialog = false })
        if (settingsDialog) AccountDialog(api, library, onImport = { updateLibrary(it) },
            onClose = { settingsDialog = false; startupSyncMessage = null; syncRevision++ },
            sessionVault = accountVault, statusBaseline = statusBaseline)
    }
}

@Composable
private fun AnimeCard(anime: Anime, dark: Boolean, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onBackground
    Column(Modifier.fillMaxWidth().glass(dark, 22).clickable(onClick = onClick).padding(8.dp)) {
        Poster(anime, Modifier.fillMaxWidth().aspectRatio(.70f))
        Spacer(Modifier.height(10.dp))
        Text(anime.title, color = color, fontWeight = FontWeight.Medium, minLines = 1, maxLines = 2)
        val info = listOfNotNull(anime.year?.toString(), anime.episodes?.let { "$it серий" }, anime.type).joinToString(" · ")
        if (info.isNotBlank()) Text(info, color = color.copy(alpha = .75f), fontSize = 12.sp)
    }
}
