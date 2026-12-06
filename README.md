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
  <img alt="Version 0.4.0" src="https://img.shields.io/badge/version-0.4.0-64748b">
</p>

> Проект находится в разработке. На скриншотах демонстрационный каталог. Подключение к API проверено отдельно от приложения; просмотр видео пока недоступен.

## Интерфейс

<p align="center">
  <img src="docs/images/catalog-dark.png" alt="Каталог, тёмная тема" width="30%">
  <img src="docs/images/detail-dark.png" alt="Карточка аниме" width="30%">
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
| Воспроизведение | В плане |

## Как устроен клиент

<p align="center">
  <img src="docs/images/architecture.svg" alt="Архитектура Android-клиента" width="100%">
</p>

Kotlin, Jetpack Compose, Android RuntimeShader, Coroutines, kotlinx.serialization. Подключение к YummyAnime через официальный HTTPS API. Клиент не содержит собственного сервера.

## Сборка

Необходимы JDK 17, Android SDK 37 и Gradle 9.8.0. Сборка без конфигурации сервиса открывает демонстрационный каталог.

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Разработчик регистрирует приложение в [YummyAnime](https://ru.yummyani.me/dev/applications). Публичный идентификатор приложения передаётся при сборке через переменную окружения `YUMMY_APPLICATION_TOKEN`. Пользователям готового APK не нужно регистрировать собственное приложение или вводить этот идентификатор. Release-сборка требует непустой конфигурации каталога.

Подключение и распространение готовой сборки с общим идентификатором должны соответствовать условиям [API YummyAnime](https://api.yani.tv/swagger). Токены пользовательских сессий и закрытые ключи не включаются в APK или исходники.

## Проверки

29 модульных тестов: каталог, постраничная загрузка, обработка ответов API, серии, озвучки и проверка адресов изображений. Установка и запуск проверены на эмуляторе Android 16.

YummyGlass не является официальным приложением YummyAnime или Apple. Демонстрационные иллюстрации созданы программно для проекта.

[Критерии готовности релиза](docs/release.md).
