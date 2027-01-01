# Notka Desktop (Windows)

Нативный легковесный клиент Notka для Windows **v1.4.10** на базе **.NET 10** и **Microsoft Edge WebView2**.

## Ключевые преимущества перед Electron

| Параметр | Notka Desktop (.NET 10 + WebView2) | Electron |
|---|---|---|
| **Потребление RAM** | **~30–50 МБ** (при сворачивании сжимается до ~20 МБ) | **~180–300 МБ** |
| **Размер исполняемого файла** | **~180 КБ** (`Notka.exe` launcher; self-contained bundle) | **~90–150 МБ** |
| **Время холодного запуска** | **< 300 мс** | **~1.5–3.5 с** |
| **Медиа-клавиши и SMTC** | Нативная WinRT-интеграция `SystemMediaTransportControls` (кнопки гарнитур, клавиатур, оверлей звука Windows, экран блокировки) | Ограниченная Chromium-эмуляция |
| **Фоновое воспроизведение** | Не засыпает при сворачивании; не выгружает аудиотреки | Требует фоновых процессов и костылей |

---

## Архитектура решения

1. **Host (.NET 10 WinForms + WinRT Projection)**:
   - `Notka.Desktop.UI.MainForm`: основное окно приложения с поддержкой Windows 10/11 Dark Titlebar (`DwmSetWindowAttribute`), сохранением позиции и размера окна в `%LOCALAPPDATA%\Notka\window-settings.json`.
   - `Notka.Desktop.Smtc.SmtcManager` и `SmtcInterop`: подключение к системному оверлею Windows SMTC через интерфейс `ISystemMediaTransportControlsInterop`. Поддерживает команды Play, Pause, Next, Previous, Stop, отображение обложки трека, названия, артиста и синхронизацию шкалы времени.
   - `Notka.Desktop.Discord.DiscordRpcManager`: статус текущего трека в Discord Rich Presence с переключением прямо из трея.
   - `Notka.Desktop.Tray.TrayIconManager`: иконка в системном трее с кастомным тёмным контекстным меню (`DarkMenuRenderer`: фон `#141418`, рамка `#30303C`). В меню доступны текущий трек, «Воспроизведение / Пауза», «Следующий трек», «Предыдущий трек», «Активность в Discord», «Проверить обновления», «Развернуть Notka» и «Выход». При нажатии на крестик окно сворачивается в трей и продолжает играть музыку.
   - `Notka.Desktop.Updater.AppUpdater`: проверка обновлений при запуске и вручную по `https://notka.site/app/version.json` (с fallback на `notka.duckdns.org`, заголовками `no-cache`/`no-store`, таймаутом 8 с, проверкой доверенного хоста, проверкой SHA-256 скачанного MSI и чистым запуском `msiexec` после выхода приложения).
   - Одноинстансный режим (`Mutex` + `EventWaitHandle`): повторный запуск приложения восстанавливает и фокусирует уже работающее окно вместо открытия дубликата.

2. **Двусторонний мост (`desktop/Bridge/notka-bridge.js`)**:
   - Автоматически инжектируется в WebView2 перед загрузкой страницы (`AddScriptToExecuteOnDocumentCreatedAsync`).
   - Выставляет `window.notkaDesktop = true`, восстанавливает сохранённую Telegram-сессию и обновляет аватар через `/auth/avatar`.
   - Перехватывает вызовы `navigator.mediaSession.metadata` и `navigator.mediaSession.playbackState`, передавая события в C# через `window.chrome.webview.postMessage`.
   - Слушает HTML5 `<audio>` события (`play`, `pause`, `ended`, `durationchange`) как fallback.
   - Предоставляет `window.notkaMedia(action)` для аппаратных клавиш и меню трея, а также асинхронное переключение иконок через сообщения `app_icon_result`.

3. **12 сменных иконок приложения**:
   - Стандартная иконка (`Assets/notka.ico`) + 11 встроенных тем в `Assets/AppIcons/`: `blueprint`, `chrome`, `editorial`, `frost`, `holiday_pink`, `moss`, `new_year`, `porcelain`, `terracotta`, `vinyl`, `winter`.
   - Выбранная иконка применяется в окне, системном трее и ярлыках профиля Windows. Общий ярлык, который создаёт MSI, сохраняет стандартную иконку.

---

## Сборка и запуск

### Требования
- Windows 10 (билд 19041+) или Windows 11.
- .NET 10 SDK, доступный через `PATH`.
- Microsoft Edge WebView2 Runtime (входит в состав Windows 10/11 по умолчанию).

### Сборка установщика Windows (MSI):
```powershell
powershell -ExecutionPolicy Bypass -File desktop/build-msi.ps1
```
Готовый установщик сохраняется в `desktop/bin/msi/Notka-Setup.msi`. Установщик:
- Разворачивает приложение в `Program Files\Notka\`;
- Создаёт ярлыки в меню «Пуск» и на Рабочем столе с официальной иконкой Notka;
- Содержит self-contained сжатую сборку, не требующую отдельной установки .NET SDK у пользователя;
- Поддерживает тихую установку через `msiexec /i Notka-Setup.msi /qn` и корректное удаление.

### Быстрая сборка portable-версии:
```powershell
powershell -ExecutionPolicy Bypass -File desktop/build.ps1
```

Результат сборки помещается в `desktop/bin/publish/`.

### Запуск с кастомным адресом (например, локальный сервер разработки):
```powershell
.\desktop\bin\publish\Notka.exe http://localhost:8080/app/
```
По умолчанию приложение подключается к продакшену `https://notka.site/app/?source=desktop`.
