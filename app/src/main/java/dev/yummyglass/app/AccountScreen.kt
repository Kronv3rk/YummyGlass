package dev.yummyglass.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AccountDialog(api: YummyApi?, local: LibraryState, onImport: (LibraryState) -> Boolean, onClose: () -> Unit, sessionVault: SessionVault? = null, statusBaseline: StatusBaselineStore? = null) {
    val context = LocalContext.current
    val vault = remember(sessionVault) { sessionVault ?: SessionVault(context) }
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<AccountSession?>(null) }
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(api != null) }
    var message by remember { mutableStateOf<String?>(null) }
    var broken by remember { mutableStateOf(false) }
    var remote by remember { mutableStateOf<List<ServerLibraryEntry>?>(null) }
    val latestLocal by rememberUpdatedState(local)
    val preview = remote?.let { previewImport(local, it) }
    var selectStatus by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<StatusCandidate?>(null) }
    var confirmUpload by remember { mutableStateOf<StatusCandidate?>(null) }

    suspend fun invalidateSession() {
        session = null
        try { clearAccountSession(vault, statusBaseline) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { broken = true }
    }

    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        remote = null; chosen = null; confirmUpload = null
        scope.launch {
            try {
                withAccountOperation {
                    try { block() }
                    catch (e: CancellationException) { throw e }
                    catch (_: StaleStatusException) { message = "Статус на сервере изменился. Получите списки заново." }
                    catch (_: AccountIdentityException) {
                        invalidateSession()
                        message = "Аккаунт изменился. Войдите заново."
                    }
                    catch (e: ApiFailure) {
                        if (e.status == 401 && session != null) invalidateSession()
                        message = when (e.status) {
                            401 -> "Сессия недействительна или данные входа неверны. Войдите заново."
                            400, 403, 422 -> "Запрос отклонён. Проверьте данные входа; сервис может требовать hCaptcha."
                            420 -> "Сервис запросил hCaptcha. В приложении её прохождение пока не поддерживается."
                            429 -> "Достигнут лимит запросов. Повторите позже."
                            else -> "Сервис недоступен (HTTP ${e.status})."
                        }
                    }
                    catch (_: Exception) { message = "Не удалось завершить операцию. Перед повтором обновите списки." }
                }
            } finally { busy = false }
        }
    }

    LaunchedEffect(api) {
        if (api != null) {
            try { session = withAccountOperation { withContext(Dispatchers.IO) { vault.load() } } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { broken = true; message = "Не удалось восстановить сессию. Требуется повторный вход." }
            finally { busy = false }
        }
    }

    AlertDialog(
        properties = DialogProperties(securePolicy = if (api == null) SecureFlagPolicy.Inherit else SecureFlagPolicy.SecureOn, dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
        onDismissRequest = { if (!busy) { password = ""; onClose() } },
        title = { Text("Аккаунт YummyAnime") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val current = session
                when {
                    api == null -> Text("В этой сборке подключение к YummyAnime недоступно. Личная библиотека работает на устройстве.")
                    broken -> TextButton(enabled = !busy, onClick = {
                        runAction { clearAccountSession(vault, statusBaseline); broken = false }
                    }) { Text("Удалить повреждённую сессию") }
                    current == null -> {
                        OutlinedTextField(login, { login = it.take(254) }, label = { Text("Логин или почта") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false), singleLine = true,
                            enabled = !busy, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(password, { password = it.take(1024) }, label = { Text("Пароль") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(enabled = !busy && login.isNotBlank() && password.isNotEmpty(), onClick = {
                            val secret = password
                            password = ""
                            runAction {
                                val signedIn = api.login(login, secret)
                                withContext(Dispatchers.IO) {
                                    statusBaseline?.clear()
                                    vault.save(signedIn)
                                }
                                session = signedIn
                                login = ""
                                val rows = api.serverLibrary(signedIn)
                                remote = rows
                                val imported = previewImport(latestLocal, rows)
                                message = if (imported.added == 0 || onImport(imported.result))
                                    "Автоматически добавлено: ${imported.added}. Различающихся статусов: ${imported.conflicts}."
                                else "Не удалось сохранить полученные записи."
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Войти") }
                        Text("Пароль не сохраняется. Если сайт требует проверку hCaptcha, вход в этой версии может быть недоступен.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    else -> {
                        Text(current.profile.nickname, style = MaterialTheme.typography.titleLarge)
                        Button(enabled = !busy, onClick = {
                            runAction {
                                val active = if (refreshDue(current.refreshedAt, System.currentTimeMillis())) {
                                    api.refresh(current).also { renewed ->
                                        withContext(Dispatchers.IO) { vault.save(renewed) }
                                        session = renewed
                                    }
                                } else current
                                chosen = null
                                remote = api.serverLibrary(active)
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Получить списки с сервера") }
                        if (preview != null) {
                            Text("Новых записей: ${preview.added}. Различающихся статусов: ${preview.conflicts}.")
                            Text("Серверных избранных: ${remote?.count { it.favorite } ?: 0}. Избранное пока не импортируется.",
                                style = MaterialTheme.typography.bodySmall)
                            Text("При импорте сохраняются локальные статусы и прогресс.")
                            Button(enabled = !busy && preview.added > 0, onClick = {
                                if (onImport(preview.result)) { remote = null; message = "Новые записи добавлены." }
                                else message = "Не удалось сохранить библиотеку."
                            }, modifier = Modifier.fillMaxWidth()) { Text("Добавить новые записи") }
                            val candidates = statusCandidates(local, remote.orEmpty())
                            if (candidates.isNotEmpty()) {
                                Text("Согласование статусов: ${candidates.size}", style = MaterialTheme.typography.titleSmall)
                                Text("Различающиеся статусы можно согласовать вручную.",
                                    style = MaterialTheme.typography.bodySmall)
                                Box {
                                    OutlinedButton(enabled = !busy, onClick = { selectStatus = true },
                                        modifier = Modifier.fillMaxWidth()) { Text("Выбрать аниме") }
                                    DropdownMenu(expanded = selectStatus, onDismissRequest = { selectStatus = false },
                                        modifier = Modifier.heightIn(max = 280.dp)) {
                                        candidates.forEach { candidate ->
                                            DropdownMenuItem(text = { Text(candidate.local.anime.title) }, onClick = {
                                                chosen = candidate
                                                selectStatus = false
                                            })
                                        }
                                    }
                                }
                                chosen?.takeIf { it in candidates }?.let { candidate ->
                                    Text(candidate.local.anime.title, style = MaterialTheme.typography.titleMedium)
                                    Text("На устройстве: ${candidate.local.status.label}")
                                    Text("На сервере: ${candidate.server?.label ?: "Нет записи"}")
                                    if (candidate.server != null) {
                                        OutlinedButton(enabled = !busy, onClick = {
                                            if (onImport(acceptServerStatus(local, candidate))) {
                                                chosen = null
                                                message = "Серверный статус принят."
                                            } else message = "Не удалось сохранить библиотеку."
                                        }, modifier = Modifier.fillMaxWidth()) { Text("Принять серверный статус") }
                                    }
                                    Button(enabled = !busy, onClick = { confirmUpload = candidate },
                                        modifier = Modifier.fillMaxWidth()) { Text("Передать локальный статус") }
                                }
                            }

                        }
                        TextButton(enabled = !busy, onClick = {
                            runAction {
                                invalidateSession()
                                remote = null; chosen = null
                                message = if (broken) "Не удалось удалить данные сессии. Повторите."
                                    else "Сессия на этом устройстве удалена. Локальная библиотека сохранена."
                            }
                        }) { Text("Выйти на этом устройстве") }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = { password = ""; onClose() }) { Text("Закрыть") } }
    )
    confirmUpload?.let { candidate ->
        AlertDialog(
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = { confirmUpload = null },
            title = { Text("Изменить статус на сервере?") },
            text = { Text("${candidate.local.anime.title}: ${candidate.local.status.label}. Другие записи не меняются.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmUpload = null
                    val current = session
                    if (api != null && current != null && candidate in statusCandidates(local, remote.orEmpty())) runAction {
                        remote = null
                        chosen = null
                        val active = if (refreshDue(current.refreshedAt, System.currentTimeMillis())) {
                            api.refresh(current).also { renewed ->
                                withContext(Dispatchers.IO) { vault.save(renewed) }
                                session = renewed
                            }
                        } else current
                        api.updateStatus(active, candidate)
                        message = "Статус подтверждён сервером. Получите списки заново."
                    }
                }) { Text("Подтвердить") }
            },
            dismissButton = { TextButton(onClick = { confirmUpload = null }) { Text("Отмена") } }
        )
    }
}
