<p align="center">
  <img src="assets/logo.png" width="96" alt="Логотип Нотки">
</p>

<h1 align="center">Нотка</h1>

<p align="center">
  <img src="https://img.shields.io/badge/Android-Java-17171a?style=flat-square&amp;labelColor=23232a&amp;color=36363e" alt="Android Java">
  <img src="https://img.shields.io/badge/Windows-.NET%2010-17171a?style=flat-square&amp;labelColor=23232a&amp;color=36363e" alt="Windows .NET 10">
  <img src="https://img.shields.io/badge/License-GPL--3.0-17171a?style=flat-square&amp;labelColor=23232a&amp;color=36363e" alt="GPL-3.0">
</p>

<p align="center">
  Лёгкий музыкальный плеер для Android и Windows с нативным фоновым воспроизведением, системными медиаклавишами и входом через Telegram.<br>
  Открытые клиенты на чистой Java и .NET 10 + WebView2: быстрый старт, минимум памяти, статус Discord и автообновление.
</p>

<p align="center">
  <a href="#скачать"><img src="assets/readme-nav-download.svg" height="45" alt="скачать"></a>&nbsp;
  <a href="#возможности"><img src="assets/readme-nav-features.svg" height="45" alt="возможности"></a>&nbsp;
  <a href="#архитектура"><img src="assets/readme-nav-arch.svg" height="45" alt="архитектура"></a>&nbsp;
  <a href="#сборка"><img src="assets/readme-nav-build.svg" height="45" alt="сборка"></a>
</p>

<a id="скачать"></a>
<h2 align="center">скачать</h2>

<p align="center">
  <a href="https://github.com/crxwov/notka-app/releases/latest/download/notka.apk"><img src="assets/readme-btn-android.svg" width="260" height="64" alt="скачать для android · apk (android 7.0 и новее)"></a>&nbsp;&nbsp;
  <a href="https://github.com/crxwov/notka-app/releases/latest/download/Notka-Setup.msi"><img src="assets/readme-btn-windows.svg" width="260" height="64" alt="скачать для windows · msi (windows 10/11 x64)"></a>
</p>

<p align="center">
  <a href="https://notka.site/app/">открыть в браузере</a> · <a href="https://github.com/crxwov/notka-app/releases/latest">все релизы и контрольные суммы sha-256</a>
</p>

<a id="возможности"></a>
<h2 align="center">возможности</h2>

<table align="center">
  <tr>
    <td align="center" width="330">
      <img src="assets/readme-card-android.svg" width="320" height="112" alt="android-клиент на чистой Java: MediaPlaybackService, управление воспроизведением и обложки на экране блокировки, кэш обложек и офлайн-страница offline.html">
    </td>
    <td align="center" width="330">
      <img src="assets/readme-card-windows.svg" width="320" height="112" alt="windows-клиент на .NET 10 и WebView2: нативная интеграция WinRT SMTC для системных медиаклавиш и оверлея звука, а также активность в Discord RPC">
    </td>
  </tr>
  <tr>
    <td align="center" width="330">
      <img src="assets/readme-card-icons.svg" width="320" height="112" alt="12 сменных иконок приложения на Android и Windows: переключение иконки лаунчера, окна, трея и ярлыков профиля прямо из настроек">
    </td>
    <td align="center" width="330">
      <img src="assets/readme-card-tray.svg" width="320" height="112" alt="тёмное меню системного трея, непрерывное фоновое воспроизведение при сворачивании окна и встроенная проверка обновлений с проверкой SHA-256">
    </td>
  </tr>
</table>

<a id="архитектура"></a>
<h2 align="center">архитектура</h2>

<p align="center">
  оба клиента открывают общий веб-интерфейс в <code>Android WebView</code> и <code>Microsoft Edge WebView2</code>, а нативный слой отвечает за фоновый звук, системные медиа-контроллеры, смену иконок и обновления.
</p>

<p align="center">
  подробная схема моста, медиа-интеграций и патчей сервера описана в <a href="docs/ARCHITECTURE.md">docs/ARCHITECTURE.md</a>.
</p>

<a id="сборка"></a>
<h2 align="center">сборка из исходников</h2>

<details>
<summary><strong>android · apk (pure java, api 24–35)</strong></summary>

<br>

сборка идёт через `android/build.ps1` (`aapt2`, `ecj.jar`, `r8.jar`, `zipalign`, `apksigner`) и создаёт `android/build/dist/notka.apk`.

нужны jdk 11+ и android sdk build-tools. ключ подписи хранится вне репозитория; перед сборкой задайте переменные окружения:

- `NOTKA_KEYSTORE_PATH`, `NOTKA_KEYSTORE_PASSWORD`, `NOTKA_KEY_PASSWORD` (`NOTKA_KEY_ALIAS` по умолчанию `notka`).
- для ротации ключа по APK Signature Scheme v3 (Android 9+) дополнительно задайте `NOTKA_SIGNING_LINEAGE_PATH`, `NOTKA_LEGACY_KEYSTORE_PATH`, `NOTKA_LEGACY_KEYSTORE_PASSWORD`, `NOTKA_LEGACY_KEY_PASSWORD` (`NOTKA_LEGACY_KEY_ALIAS` по умолчанию `notka`).

в github actions используются соответствующие секреты `NOTKA_KEYSTORE_BASE64`, `NOTKA_KEYSTORE_PASSWORD`, `NOTKA_KEY_PASSWORD`, а для v3-ротации — `NOTKA_SIGNING_LINEAGE_BASE64`, `NOTKA_LEGACY_KEYSTORE_BASE64`, `NOTKA_LEGACY_KEYSTORE_PASSWORD`, `NOTKA_LEGACY_KEY_PASSWORD`. ранее опубликованный ключ следует считать скомпрометированным.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File android/build.ps1
```

</details>

<details>
<summary><strong>windows · portable и msi (.net 10 + webview2)</strong></summary>

<br>

нужны windows 10 (19041+) / windows 11, .net 10 sdk и webview2 runtime. для msi также используется wix. подробности в <a href="desktop/README.md">desktop/README.md</a>.

```powershell
# portable-сборка в desktop/bin/publish/
powershell -NoProfile -ExecutionPolicy Bypass -File desktop/build.ps1

# установщик msi в desktop/bin/msi/Notka-Setup.msi
powershell -NoProfile -ExecutionPolicy Bypass -File desktop/build-msi.ps1
```

</details>

<br>

<table align="center">
  <tr>
    <td align="center" width="330">
      <a href="LICENSE"><img src="assets/readme-card-license.svg" width="320" height="88" alt="лицензия GNU GPL-3.0: открытый исходный код и свободная сборка"></a>
    </td>
    <td align="center" width="330">
      <a href="docs/ARCHITECTURE.md"><img src="assets/readme-card-docs.svg" width="320" height="88" alt="архитектура и сборка: подробная документация в docs/ARCHITECTURE.md"></a>
    </td>
  </tr>
</table>

<p align="center">
  исходники: <a href="android/">android/</a> · <a href="desktop/">desktop/</a> · <a href="server-patches/">server-patches/</a>
</p>
