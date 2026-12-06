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
import androidx.compose.foundation.lazy.grid.GridCells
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { YummyGlass() }
    }
}

private fun errorMessage(e: Exception): String = when {
    e is ApiFailure && e.status in listOf(401, 403) -> "Каталог временно недоступен."
    e is ApiFailure && e.status == 429 -> "Слишком много запросов. Повторите позже."
    e is ApiFailure -> "Сервис недоступен (HTTP ${e.status})."
    e is java.io.IOException -> "Не удалось подключиться к сервису."
    else -> "Не удалось прочитать ответ сервиса."
}

@Composable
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
        var showDownloads by rememberSaveable { mutableStateOf(false) }
        var selected by remember { mutableStateOf<Anime?>(null) }
        var paging by remember(query) { mutableStateOf(CatalogPaging()) }
        var requestedOffset by remember(query) { mutableIntStateOf(0) }
        var detail by remember { mutableStateOf<Anime?>(null) }
        var loading by remember(query) { mutableStateOf(false) }
        var detailLoading by remember { mutableStateOf(false) }
        var error by remember(query) { mutableStateOf<String?>(null) }
        var detailError by remember { mutableStateOf<String?>(null) }
        var retry by remember { mutableIntStateOf(0) }
        var detailRetry by remember { mutableIntStateOf(0) }
        var showEpisodes by remember { mutableStateOf(false) }
        var episodes by remember(selected?.id) { mutableStateOf<List<Episode>>(emptyList()) }
        var episodesLoading by remember(selected?.id) { mutableStateOf(false) }
        var episodesError by remember(selected?.id) { mutableStateOf<String?>(null) }
        var episodesRetry by remember { mutableIntStateOf(0) }
        val api = remember { BuildConfig.YUMMY_APPLICATION_TOKEN.takeIf { it.isNotBlank() }?.let(::YummyApi) }
        LaunchedEffect(api, query, retry, requestedOffset) {
            if (requestedOffset == 0) paging = CatalogPaging()
            error = null
            loading = api != null
            if (api != null) {
                try {
                    if (query.isNotBlank()) delay(350)
                    paging = paging.append(api.catalog(query, requestedOffset))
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
                try { detail = api.detail(item.id) }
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
        val results = if (api == null) searchCatalog(sampleCatalog, query) else paging.items
        val background = if (dark) listOf(Color(0xFF101A30), Color(0xFF291F42), Color(0xFF0A1421))
            else listOf(Color(0xFFE5EFFF), Color(0xFFF4E7FA), Color(0xFFE7F4F7))
        BackHandler(enabled = selected != null || showDownloads) { if (showDownloads) showDownloads = false else if (showEpisodes) showEpisodes = false else { selected = null; detail = null } }
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(background)).safeDrawingPadding()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
                val current = selected
                if (showDownloads) {
                    CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
                        DownloadsScreen(dark, onBack = { showDownloads = false })
                    }
                } else if (current == null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("YummyGlass", fontSize = 14.sp, color = scheme.onBackground.copy(alpha = .7f))
                            Text("Каталог", fontSize = 34.sp, fontWeight = FontWeight.SemiBold, color = scheme.onBackground)
                        }
                        TextButton(onClick = { settingsDialog = true }) {
                            Text("О приложении")
                        }
                    }
                    Text(if (api == null) "Демо-каталог" else "YummyAnime", color = scheme.onBackground.copy(alpha = .7f))
                    Spacer(Modifier.height(18.dp))
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().glass(dark, 24).focusRequester(searchFocus),
                        placeholder = { Text(if (api == null) "Название или жанр" else "Поиск аниме") },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = Color.Transparent, focusedBorderColor = scheme.primary
                        )
                    )
                    Spacer(Modifier.height(16.dp))
                    if (loading && results.isEmpty()) {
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
                            columns = GridCells.Adaptive(124.dp), modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            items(results, key = { it.id }) { anime ->
                                AnimeCard(anime, dark) { detail = null; showEpisodes = false; selected = anime }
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
                    Spacer(Modifier.height(8.dp))
                    GlassDock(dark, query.isNotBlank(), onCatalog = { query = ""; keyboard?.hide() }, onSearch = { searchFocus.requestFocus(); keyboard?.show() }, onDownloads = { keyboard?.hide(); showDownloads = true }, onSettings = { settingsDialog = true })
                } else if (showEpisodes) {
                    CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
                        EpisodeDirectoryScreen(episodes, episodesLoading, episodesError, dark,
                            onRetry = { episodesRetry++ }, onBack = { showEpisodes = false })
                    }
                } else {
                    val item = detail ?: current
                    TextButton(onClick = { selected = null; detail = null }) { Text("Назад") }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Poster(item, Modifier.fillMaxWidth().height(220.dp))
                        Spacer(Modifier.height(24.dp))
                        Text(item.title, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, color = scheme.onBackground)
                        Spacer(Modifier.height(12.dp))
                        Column(Modifier.fillMaxWidth().glass(dark, 26).padding(20.dp)) {
                            item.year?.let { Text(it.toString(), color = scheme.onBackground) }
                            item.type?.let { Text(it, color = scheme.onBackground) }
                            if (item.genre.isNotBlank()) Text(item.genre, color = scheme.onBackground)
                            item.episodes?.let { Text("Серий: $it", color = scheme.onBackground) }
                            item.airedEpisodes?.let { Text("Вышло: $it", color = scheme.onBackground) }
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
                        if (api != null) {
                            Button(onClick = { showEpisodes = true }, modifier = Modifier.fillMaxWidth()) { Text("Серии") }
                        }
                        Text("Видео пока не подключено.", color = scheme.onBackground.copy(alpha = .75f))
                    }
                }
            }
        }
        if (settingsDialog) AlertDialog(
            onDismissRequest = { settingsDialog = false },
            title = { Text("YummyGlass") },
            text = { Text(if (api == null) "Демонстрационная сборка. Каталог YummyAnime ещё не подключён." else "Каталог YummyAnime подключён.") },
            confirmButton = { TextButton(onClick = { settingsDialog = false }) { Text("Закрыть") } }
        )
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
