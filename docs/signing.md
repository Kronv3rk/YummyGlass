# Постоянная подпись личных сборок

Для установки обновления Android проверяет идентификатор пакета, сертификат подписи и номер версии. Облачный debug-ключ не подходит для последовательности личных сборок. Прежняя alpha подписана отладочным ключом; первый переход на постоянный сертификат не гарантирует обновление поверх неё. Не удаляйте установленное приложение без сохранения данных. Для будущей beta и 1.0 необходимо отдельно закрепить идентификатор пакета и правила миграции.

## Настройка владельцем

На доверенном компьютере с JDK 17 создайте каталог вне репозитория и выполните команды PowerShell. Хранилище PKCS12 создаётся один раз; пароль задаётся интерактивно. Сохраните защищённую резервную копию хранилища и пароля. Не создавайте новый ключ при каждом обновлении.

```powershell
New-Item -ItemType Directory -Force "$HOME\Yammi-signing" | Out-Null
Set-Location "$HOME\Yammi-signing"
keytool -genkeypair -storetype PKCS12 -keystore yammi.p12 -alias yammi -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Yammi"
keytool -exportcert -storetype PKCS12 -keystore yammi.p12 -alias yammi -file yammi.der
```

При наличии `yammi.p12` используйте существующее хранилище, не заменяя его. Экспортированный `yammi.der` — открытый сертификат. Для GitHub CLI, авторизованного владельцем репозитория, настройте:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path .\yammi.p12).Path)) | gh secret set YAMMI_SIGNING_KEYSTORE_B64 --repo Kronv3rk/YummyGlass
gh secret set YAMMI_SIGNING_PASSWORD --repo Kronv3rk/YummyGlass
gh variable set YAMMI_SIGNING_CERT_SHA256 --repo Kronv3rk/YummyGlass --body (Get-FileHash .\yammi.der -Algorithm SHA256).Hash.ToLowerInvariant()
```

Во втором вызове `gh secret set` введите пароль PKCS12 в интерактивном запросе. Не передавайте пароль или содержимое хранилища в чате и не добавляйте их в Git. Те же два секрета и переменную можно создать в Settings → Secrets and variables → Actions. `YUMMY_APPLICATION_TOKEN` остаётся ранее настроенной переменной приложения.

## Сборка

В Android checks при ручном запуске личной зашифрованной выдачи (`delivery_certificate`) включите `persistent_signing`. Скрипт `scripts/sign-personal-apk.sh` подписывает APK ключом с alias `yammi`, сверяет SHA-256 открытого сертификата и отклоняет отладочный сертификат, отсутствующие параметры или несовпадающий отпечаток. Неудачная подпись не заменяется debug-подписью в этом режиме. Обычные проверки без этого режима не требуют ключа. Секреты доступны только шагу подписи, а артефакт содержит зашифрованный APK, не открытый установщик.

Локальная проверка 8 декабря 2026 г. выполнена на одноразовом тестовом PKCS12 и демонстрационном optimized APK: два подписанных APK имеют одинаковый проверенный сертификат; ошибочный отпечаток и отсутствие хранилища отклонены. Тестовое хранилище удалено. Это не проверка фактического ключа владельца, установки обновления или облачной подписи.
