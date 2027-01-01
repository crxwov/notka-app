# Notka App Architecture

This repository contains the two native client shells for Notka plus backend server patches. Both clients load the shared web player from `https://notka.site/app/` and expose native playback, media-key, icon, and update capabilities through a lightweight JS bridge.

## Repository layout

- `android/` — pure Java Android client (`v2.6.12`, `versionCode 44`, `minSdk 24`, `targetSdk 35`, `compileSdk 35`)
- `desktop/` — .NET 10 + WebView2 Windows client (`v1.4.10`, `net10.0-windows10.0.19041.0`, `win-x64`)
- `server-patches/` — backend patches and systemd/fstab snippets for audio caching and karaoke timing
- `assets/` — brand logo and README SVG assets

## Android client (`v2.6.12`)

Zero external Gradle dependencies (`android/app/build.gradle.kts`). Built directly via `android/build.ps1` using `aapt2`, `ecj.jar`, `r8.jar`, `zipalign`, and `apksigner` (with APK Signature Scheme v3 key-rotation support).

Key classes in `android/app/src/main/java/space/notka/app/`:

- `MainActivity.java` — hosts the WebView, handles fullscreen/system bars, restores state, and falls back to `android/app/src/main/assets/offline.html` when unreachable.
- `MediaPlaybackService.java` — foreground media service keeping playback alive with the screen off, updating lockscreen/notification metadata and seek bar controls.
- `WebAppInterface.java` — JavaScript bridge exposed to the web app (app/API URLs, haptics, launcher icon switching, version info).
- `CoverCache.java` — local cover art cache to avoid redundant network fetches.
- `AppUpdater.java` — in-app update checker and APK downloader against the Notka server.

## Windows client (`v1.4.10`)

Self-contained single-file WinForms host on .NET 10 wrapping `Microsoft.Web.WebView2` (`1.0.3124.44`). Built via `desktop/build.ps1` (portable) or `desktop/build-msi.ps1` (WiX MSI installer).

Key modules in `desktop/`:

- `UI/MainForm.cs` — main window with dark titlebar (`DwmSetWindowAttribute`), persisted window bounds (`%LOCALAPPDATA%\Notka\window-settings.json`), single-instance handoff (`Mutex` + `EventWaitHandle`), and WebView2 lifecycle.
- `Bridge/notka-bridge.js` — injected before page load (`AddScriptToExecuteOnDocumentCreatedAsync`). Signals `window.notkaDesktop = true`, restores Telegram session state, refreshes user avatars, intercepts `navigator.mediaSession` + HTML5 `<audio>` events, and exposes `window.notkaMedia(action)` and icon switching promises to the host.
- `Smtc/SmtcManager.cs` & `Smtc/SmtcInterop.cs` — WinRT `SystemMediaTransportControls` integration via `ISystemMediaTransportControlsInterop` for hardware media keys, Windows volume overlay, track metadata, cover art, and timeline sync.
- `Discord/DiscordRpcManager.cs` — optional Discord Rich Presence status synced with playback state.
- `Tray/TrayIconManager.cs` — system tray icon with custom dark `ContextMenuStrip` renderer (`#141418` background, `#30303C` border), track readout, playback controls, Discord toggle, update check, restore, and exit. Closing the window hides it to tray without interrupting audio.
- `Updater/AppUpdater.cs` — startup and manual update checker against `https://notka.site/app/version.json` (with `notka.duckdns.org` fallback), cache-busting headers, trusted-host checks, SHA-256 verification of the downloaded MSI, and clean handoff to `msiexec` after exit.

## Selectable app icons (12)

Both clients support 12 selectable icons: the default `standard` icon (`notka.ico` on Windows) plus 11 themed variants bundled in `desktop/Assets/AppIcons/`:

`blueprint`, `chrome`, `editorial`, `frost`, `holiday_pink`, `moss`, `new_year`, `porcelain`, `terracotta`, `vinyl`, `winter`

- **Android**: implemented via `LauncherIcon_<id>` `<activity-alias>` entries toggled by `WebAppInterface.listAppIcons()` and `applyAppIcon(id)` using `PackageManager.setComponentEnabledSettings` (API 33+) with a safe fallback for older Android versions.
- **Windows**: embedded `.ico` resources switched asynchronously over the WebView2 bridge (`app_icon_result`), updating the window icon, system tray icon, and user-profile shortcuts. The shared MSI shortcut keeps the default icon.

## Server patches (`server-patches/`)

Patches targeting the backend tree at `/opt/notka/app` (see `server-patches/README.md` for application notes):

- **Audio cache & mounting**: `audio-direct-cache.patch`, `audio-cache.fstab`, `notka-audio-cache.conf`, `local-audio.patch` — keeps audio caching on a dedicated ext4 volume labelled `notka-audio` so writes cannot fill the root filesystem.
- **Media & lyrics**: `cover-previews.patch`, `lyrics-word-cues.patch`, and `karaoke-*.patch` series for word-level timing, transitions, and opt-in karaoke rendering.
