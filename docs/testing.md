# Проверка приложения

## Локальная среда

JDK 17, Android SDK 37, Gradle Wrapper 9.8.0. Для воспроизведения приведённых ниже испытаний используется изолированный эмулятор Android 16 (API 36). Реальный аккаунт и идентификатор приложения не нужны. Не выполняйте эти сценарии на личном устройстве с пользовательскими данными.

```powershell
.\gradlew.bat --offline :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

Android Emulator 37.3.10 под Windows с RTX 4060: для испытаний WebView выбран режим `-gpu host`. В режимах `swiftshader_indirect` и `swangle` процесс QEMU завершался с кодом 0xc0000005 при воспроизведении открытого MP4. Это наблюдение о конкретной среде, а не универсальная рекомендация отключать программный рендеринг.

Установка и регрессионный прогон без реального каталога:

```powershell
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$serial = 'emulator-5580'
& $adb -s $serial install -r app\build\outputs\apk\debug\app-debug.apk
& $adb -s $serial install -r app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
$names = @(
    'CatalogNavigationInstrumentedTest',
    'DownloadSchedulerInstrumentedTest',
    'EmbeddedFullscreenInstrumentedTest',
    'EpisodeNavigationInstrumentedTest',
    'LibraryMigrationTest',
    'ReliabilityInstrumentedTest',
    'SessionVaultInstrumentedTest',
    'EmbeddedPlayerLifecycleInstrumentedTest',
    'EmbeddedOpenVideoInstrumentedTest',
    'AdaptivePlaybackInstrumentedTest',
    'AccountDialogInstrumentedTest'
)
$classes = ($names | ForEach-Object { 'dev.yummyglass.app.' + $_ }) -join ','
& $adb -s $serial shell am instrument -w -e class $classes dev.yummyglass.app.test/androidx.test.runner.AndroidJUnitRunner
```

Команда рассчитана на уже запущенный тестовый AVD с указанным serial; перед установкой проверьте `adb devices`. Внешняя сеть нужна только для открытых тестовых MP4, HLS и DASH. Два теста жизненного цикла WebView запускают настоящий EmbeddedPlayerActivity с локальной HTML-страницей, которую инструментальный тест передаёт внутри процесса debug-сборки. В неё не подставляются страницы реальных провайдеров. Тест завершения renderer использует WebViewRenderProcess.terminate() на API 29+; он не завершает эмулятор и не затрагивает другие приложения.

## Результат 7 декабря 2026 г.

| Проверка | Результат |
| --- | --- |
| JVM-тесты | 136/136 |
| Каталог: восстановление фильтра, поиска и карточки после recreate | 1/1 |
| Системный планировщик загрузок | 2/2 |
| Полноэкранный контейнер и события старого WebView | 2/2 |
| Переход к серии и выбор озвучки | 1/1 |
| Миграция и запись библиотеки | 3/3 |
| Дисковый кэш | 2/2 |
| Android Keystore | 1/1 |
| Поворот и восстановление WebView после terminate | 2/2 |
| Открытый MP4 в WebView и fullscreen | 1/1 |
| Открытые HLS/DASH, аудио и WebVTT | 2/2 |
| Android Lint | 0 ошибок, 11 предупреждений |

Итого 17 инструментальных тестов. Все перечисленные испытания прошли на Android 16 с Google WebView 133.0.6943.137. При повороте реального экрана EmbeddedPlayerActivity сохранился тот же экземпляр WebView, выбранная озвучка и продвижение позиции открытого видео. После штатного завершения renderer экран не закрылся, старый WebView удалился, повторная загрузка создала новый. Позиция после завершения renderer не восстанавливается.

Результаты не подтверждают работу Aksor, Alloha или Kodik после последних изменений, восстановление реальной пользовательской сессии, разрешение на распространение, скачивание серий или готовность публичной альфы. Проверки реального каталога и сценарии перезагрузки исключены из этого прогона. Альфа-сборка не заменялась.

[WebView: состояние при изменении конфигурации](https://developer.android.com/develop/adaptive-apps/cookbook/webview-state) · [WebViewRenderProcess](https://developer.android.com/reference/android/webkit/WebViewRenderProcess)

## Повторный прогон после исправлений синхронизации

143/143 модульных тестов и 18/18 инструментальных тестов на Android 16. К предыдущему набору добавлен AccountDialogInstrumentedTest (синтетическая сессия, HTTP 503 и 401), который можно включить в список классов команды выше. Проверены неизменность реальной альфа-сборки и отсутствие ошибок Lint (11 предупреждений). Тесты MP4, HLS, DASH и жизненного цикла WebView повторно прошли. Сборка debug выполнена без идентификатора YummyAnime.

## Встроенный просмотр без перехода в браузер

8 декабря 2026 г. прошли 145 модульных и 20 инструментальных тестов на Android 16. Добавлены проверки фильтрации неподдерживаемых источников, запрета внешней навигации и схем intent, mailto, market, file и HTTP. В реальном экране EmbeddedPlayerActivity на контролируемой HTML-странице попытки перейти по внешней HTTPS-ссылке и intent-ссылке оставили пользователя в том же WebView. Проверен экран серии без поддерживаемого источника: кнопка воспроизведения и переход в браузер отсутствуют. Все прежние испытания открытых MP4, HLS и DASH повторно прошли. Lint — 0 ошибок, 11 предупреждений. Alpha APK не пересобран, включение флага EMBEDDED_PLAYBACK в alpha проверено по конфигурации исходного кода, не на установленной альфе.

## Проверка каталога и перехода между сериями, 8 декабря 2026 г.

153 модульных и 22 инструментальных теста прошли на Android 16 (API 36). Android Lint: 0 ошибок, 4 предупреждения. Debug APK и тестовый APK собраны без идентификатора YummyAnime.

Конфликтующие идентификаторы видео отклоняются. Недоступная выбранная озвучка не заменяется автоматически. Кнопка следующей серии сохраняет провайдера и озвучку; если соседняя серия не имеет подходящего источника, переход недоступен. Проверка выполнена на синтетическом каталоге и локальной HTML-странице.

Сценарий LiveEmbeddedPlayerInstrumentedTest исправлен: после смены источника проверяется новый экземпляр WebView. Тестовый APK с исправлением собран, но сам сценарий с реальным провайдером не запускался. Автоматический переход по завершению видео, реальный каталог, авторизация и синхронизация пока не подтверждены.
