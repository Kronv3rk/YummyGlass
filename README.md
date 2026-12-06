<p align="center">
  <img src="docs/images/cover.svg" alt="YummyGlass — Android client for YummyAnime" width="100%">
</p>

<p align="center">
  <strong>Неофициальный Android-клиент YummyAnime</strong><br>
  Каталог аниме в интерфейсе, вдохновлённом Liquid Glass.
</p>

<p align="center">
  <img alt="Android 8+" src="https://img.shields.io/badge/Android-8%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white">
  <img alt="Version 0.5.0" src="https://img.shields.io/badge/version-0.5.0-64748b">
</p>

> Проект находится в разработке. На скриншотах демонстрационный каталог. Подключение к API проверено отдельно от приложения; просмотр серий YummyAnime пока недоступен. Плеер и офлайн-загрузки проверены на открытом тестовом видео.

## Интерфейс

<p align="center">
  <img src="docs/images/catalog-dark.png" alt="Каталог, тёмная тема" width="30%">
  <img src="docs/images/downloads-dark.png" alt="Загрузки, тестовый материал" width="30%">
  <img src="docs/images/catalog-light.png" alt="Каталог, светлая тема" width="30%">
</p>

Полупрозрачные панели, плавающая навигация, системные светлая и тёмная темы. На Android 13 и новее используются AGSL-шейдеры для световых бликов; на более ранних версиях предусмотрены градиентные поверхности.

## Возможности

| Возможность | Состояние |
| --- | --- |
| Каталог, поиск и карточка | Реализованы, включая постраничную загрузку |
| API каталога | Реальные запросы проверены отдельно от Android-клиента |
| Загрузка постеров | Реализована, не проверена с реальным каталогом |
| Серии и озвучки | Реализован список; проверены тестовые ответы API |
| Личная библиотека и аккаунт | В плане |
| Воспроизведение | Media3, проверено на тестовом MP4 |
| Загрузки и офлайн | Очередь, локальный кэш, позиция, удаление; проверено на тестовом MP4 |

## Как устроен клиент

<p align="center">
  <img src="docs/images/architecture.svg" alt="Архитектура Android-клиента" width="100%">
</p>

Kotlin, Jetpack Compose, Android RuntimeShader, Coroutines, kotlinx.serialization, AndroidX Media3. Подключение к YummyAnime через официальный HTTPS API. Клиент не содержит собственного сервера.

## Сборка

Необходимы JDK 17, Android SDK 37 и Gradle 9.8.0. Сборка без конфигурации сервиса открывает демонстрационный каталог.

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Разработчик регистрирует приложение в [YummyAnime](https://ru.yummyani.me/dev/applications). Публичный идентификатор приложения передаётся при сборке через переменную окружения `YUMMY_APPLICATION_TOKEN`. Пользователям готового APK не нужно регистрировать собственное приложение или вводить этот идентификатор. Release-сборка требует непустой конфигурации каталога.

Подключение и распространение готовой сборки с общим идентификатором должны соответствовать условиям [API YummyAnime](https://api.yani.tv/swagger). Токены пользовательских сессий и закрытые ключи не включаются в APK или исходники.

## Проверки

36 модульных тестов. На Android 16 проверены установка, загрузка открытого видео, воспроизведение из кэша, сохранение позиции и удаление. [Подробности видеоподсистемы](docs/media.md).

YummyGlass не является официальным приложением YummyAnime или Apple. Демонстрационные иллюстрации созданы программно для проекта.

[Критерии готовности релиза](docs/release.md).
