<p align="center">
  <img src="assets/logo.png" width="96" alt="Логотип Нотки">
</p>

<h1 align="center">Нотка</h1>

<p align="center">
  Музыкальный плеер для Android и Windows.<br>
  Войди через Telegram, чтобы открыть любимые треки и плейлисты.
</p>

<p align="center">
  <a href="https://github.com/crxwov/notka-app/releases/latest/download/notka.apk"><strong>Скачать для Android</strong></a>
  ·
  <a href="https://github.com/crxwov/notka-app/releases/latest/download/Notka-Setup.msi"><strong>Скачать для Windows</strong></a>
  ·
  <a href="https://notka.site/app/">Открыть в браузере</a>
</p>

## Выбери свою платформу

| Платформа | Что умеет приложение |
| --- | --- |
| **Android** · APK | Воспроизведение с выключенным экраном, полоса перемотки и управление из шторки, кэш обложек и автообновление с сервера Нотки. |
| **Windows** · MSI | Фоновое воспроизведение в трее, системные медиаклавиши, статус в Discord и автообновление прямо в приложении. |

На странице последнего релиза есть список изменений и контрольные суммы SHA-256 установщиков. [GitHub Releases](https://github.com/crxwov/notka-app/releases/latest)

## Как устроена Нотка

Клиенты открывают общий веб-интерфейс в Android WebView и Microsoft Edge WebView2. Нативная часть отвечает за воспроизведение в фоне, управление музыкой из системы и интеграции платформы. Изменения веб-интерфейса доступны после загрузки актуальной страницы.

## Сборка из исходников

**Android** использует Java и Android SDK. Скрипт сборки создаёт APK в `android/build/dist/notka.apk`.

для сборки нужны android sdk build-tools с `apksigner` и `zipalign`. ключ хранится за пределами репозитория. перед запуском задайте `NOTKA_KEYSTORE_PATH`, `NOTKA_KEYSTORE_PASSWORD` и `NOTKA_KEY_PASSWORD` в окружении. `NOTKA_KEY_ALIAS` по умолчанию равен `notka`.

для github actions настройте секреты `NOTKA_KEYSTORE_BASE64` (base64 хранилища ключа), `NOTKA_KEYSTORE_PASSWORD` и `NOTKA_KEY_PASSWORD`. для ротации ключа по APK Signature Scheme v3 (Android 9+) дополнительно задайте `NOTKA_SIGNING_LINEAGE_PATH` / `NOTKA_LEGACY_KEYSTORE_PATH` / `NOTKA_LEGACY_KEYSTORE_PASSWORD` / `NOTKA_LEGACY_KEY_PASSWORD` (`NOTKA_LEGACY_KEY_ALIAS` по умолчанию `notka`), а в github actions — `NOTKA_SIGNING_LINEAGE_BASE64`, `NOTKA_LEGACY_KEYSTORE_BASE64`, `NOTKA_LEGACY_KEYSTORE_PASSWORD` и `NOTKA_LEGACY_KEY_PASSWORD`. ранее опубликованный ключ следует считать скомпрометированным.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File android/build.ps1
```

**Windows** использует .NET 10, WebView2 и WiX. Скрипт сборки создаёт MSI в `desktop/bin/msi/Notka-Setup.msi`. [Подробности сборки Windows](desktop/README.md)

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File desktop/build-msi.ps1
```

Исходники клиентов находятся в [android/](android/) и [desktop/](desktop/).

[Лицензия GPL-3.0](LICENSE)
