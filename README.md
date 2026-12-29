<p align="center"><img src="docs/screenshots/banner.png" alt="MuseSpace" width="860"></p>

<p align="center">
  <img alt="Version 1.6.0" src="https://img.shields.io/badge/version-1.6.0-0a6eff">
  <img alt="Android 9+" src="https://img.shields.io/badge/Android-9%2B-3ddc84">
  <img alt="MIT License" src="https://img.shields.io/badge/license-MIT-blue">
</p>

# MuseSpace

**All your Muse accounts. One app.**

MuseSpace is an Android app for people who work with more than one Muse account. Add your accounts once, switch between them in seconds, and see every account's token balance and reset time at a glance. Each account keeps its own fully isolated session, so accounts never overwrite each other.

Website: [musespace.tech](https://musespace.tech) · Web repo: [xsrazy/musespace-web](https://github.com/xsrazy/musespace-web) · Support: email@musespace.tech

**[Download MuseSpace v1.6.0 APK](https://github.com/xsrazy/musespace-android/releases/download/v1.6.0/MuseSpace-v1.6.0.apk)** - Android 9 or newer.

## Screens

<p align="center">
  <img src="docs/screenshots/dashboard.png" alt="MuseSpace dashboard" width="260">
  <img src="docs/screenshots/accounts.png" alt="MuseSpace accounts" width="260">
  <img src="docs/screenshots/backup.png" alt="MuseSpace backup" width="260">
</p>

## Best features

1. **Multi account, isolated sessions** - every account lives in its own space with its own cookies and storage.
2. **Dashboard token tracking** - total tokens across accounts, per-account balance, status, and reset schedule.
3. **Encrypted backup with sessions** - optionally include sign-in sessions in a password-encrypted backup, so a new phone comes back signed in.
4. **Edit name and email** - keep account details tidy right from the account list.
5. **Auto approve, off by default** - per-account approval automation with sensitive categories locked until you enable them yourself.
6. **Daily 07:00 refresh** - balances refresh in the background once a day, plus on sign-in and import.
7. **Reply notifications** - know when an agent answers, without unread counters.
8. **Pinned, active, sleeping, signed out** - accounts grouped by state, with search, labels, and photos.

New in 1.6.0: encrypted backup with sessions, edit name and email, per-account auto approve, daily 07:00 refresh.

## Download

- **Current version:** 1.6.0
- **Package:** `tech.musespace.app`
- **Requires:** Android 9 (API 28) or newer
- **APK:** [apk/MuseSpace-v1.6.0.apk](apk/MuseSpace-v1.6.0.apk) - every release is archived in [apk/](apk/README.md)

## Navigation

The bottom navigation bar has four tabs:

- **Dashboard:** token usage and account status at a glance, including reset schedule dates.
- **Accounts:** the full account list, with search, filters, labels, pinning and sleep mode.
- **Backup:** export, import and manage backup files.
- **Settings:** notifications, security, app state, help and app information.

## Features

### Accounts and sessions

- **Unlimited isolated account sessions.** Each account has its own WebView data directory, so cookies, local storage and cache of different accounts never mix.
- **Full muse.ai in a WebView.** JavaScript, DOM storage and databases are enabled, file upload works through the system file picker, and the Android Back button walks the WebView history.
- **Voice mode and camera.** When muse.ai asks for the microphone or camera (voice mode, camera attachments), the request is forwarded to Android's runtime permissions and granted only to the muse.ai origin, only for the resources the page actually asked for.
- **Downloads.** Regular files go through the system DownloadManager. `blob:` attachments (the way chat files are served) are intercepted by a small injected script, handed to the app, and saved into the public Downloads folder.
- **Per-account photos, names and labels.** Pick a profile photo from the gallery for any account, rename accounts, pin accounts to the top, and give an account a free-text label. The account list can be searched and filtered, including by label.
- **Sleep mode.** Accounts can be put to sleep to keep the phone light. The background reply check skips sleeping accounts, and tapping a sleeping account wakes it and opens it.
- **Privacy mode and per-account lock.** Privacy mode masks quota percentages and remaining-token figures on the account cards. An individual account can also be locked, so opening it asks for authentication first, while background checks and reply notifications keep working.
- **Session-ended banner.** When a quota check finds an account signed out, its card says sign-in is needed until the next successful check or a fresh sign-in clears it.

### Dashboard

- **Token and status overview.** The Dashboard summarises token usage and account status across all accounts.
- **Reset schedule.** Reset dates are shown so it is clear when each account's limit resets. Reset reminders can be turned on per account, and the app notifies you when that account's weekly limit resets.
- **Quota checks and alerts.** Account cards show plan, weekly limit usage, the reset date and extra tokens. Checks run when the app opens, on pull-to-refresh, when returning from an account, and on demand from a card. Alerts can notify you when a weekly limit reaches its thresholds or extra tokens run low, once per cycle.

### Notifications

- **Real reply notifications, no counters.** MuseSpace never shows unread badges or message counts. A background check periodically looks for the blue unread dot next to chat and channel names in each account's sidebar. When a chat newly gets a dot, you receive a notification naming the chat and the account, and tapping it opens that account's session. The first check per account only records a silent baseline, so you are never flooded with old unread chats.
- **"Reply finished" notifications.** While a session is open in the background, a page observer detects when a streaming reply stops growing and posts a notification for that account.
- **Complete notification settings.** Notifications can be configured per agent and per category, with sound, vibration and notification content options, quiet hours, a test notification, and a reset option that restores the default notification settings.

### Backup

- **Choose what goes into a backup.** A backup can include accounts, labels, profile photos and app settings. Sign-in sessions are optional: tick "Include sessions" and set a password, and the backup file is encrypted (AES-256-GCM) so importing on another phone restores accounts already signed in. Without the tick, accounts sign in again after an import.
- **Password protection.** A backup can be protected with a password.
- **Clear results.** Export and import report their result, including what was added or skipped. Importing offers merge (add accounts that are not on the phone yet, without overwriting) or replace.
- **Manage backup files.** Backup files can be managed from the Backup tab.

### Security and data

- **App PIN.** The app can be protected with a PIN, with a security history that records security events.
- **Delete all data.** Deleting all app data requires typing `HAPUS` to confirm. The result is reported honestly, including when only part of the data could be deleted, and a deletion history is kept.

### App state and help

- **App state pages.** Settings includes pages for the state of the app, battery use, sleep checks and failed checks, so background behaviour can be inspected instead of guessed.
- **Help and information.** Help, FAQ, release notes, Privacy Policy, Terms of Service, Open Source and About pages are built into the app. The About page carries the app facts and the support address, email@musespace.tech.
- **Themes.** Light, dark, or follow the device, with an accent colour that drives buttons, bars, pills, switches and highlights across the app. The whole UI is drawn in the bundled Manrope typeface.
- **Update checks.** When the dashboard opens, the app asks GitHub for the latest release of this repository, once per session and silently. If a newer version exists, a banner offers its release page. No token is embedded in the app.

## How it works

- The dashboard and the four main tabs run in the main process and never create a WebView.
- Each account session runs with its own WebView data directory, set before any WebView exists in that account's process, so sessions stay fully isolated from each other.
- Account data, per-account metadata (pin, sleep, usage, last opened, photo, label) and settings are stored locally on the phone. Deleting an account also deletes its WebView profile, which signs that account out for good.
- The background reply check briefly loads muse.ai off-screen for one account at a time, scans the sidebar for blue unread dots, compares the result with the previously seen set, notifies about newly dotted chats, and schedules the next run. Sleeping accounts are skipped.
- Usage figures are read from the account's own signed-in subscription data, best effort and quiet on failure: an unparseable answer simply keeps the previously stored values. A quota check never navigates the user's session anywhere and never clicks through menus.

## Tech stack

- Kotlin, Android SDK 35 (compile/target), minSdk 28
- Android Gradle Plugin 8.5.2, Kotlin 2.0.20, Gradle 8.9
- Dependencies: only `androidx.appcompat:appcompat:1.7.0`, `androidx.activity:activity:1.9.0` and `androidx.swiperefreshlayout:swiperefreshlayout:1.1.0`
- No ads, analytics, or tracking SDKs. The only network traffic is the WebView talking to muse.ai, the system download manager for files you download, and one small GitHub API request per app session for the update check.

## Building

You need JDK 17, the Android SDK (platform 35, build-tools 35.0.0) and Gradle 8.9.

```bash
./gradlew assembleRelease
```

The APK lands in `app/build/outputs/apk/release/app-release.apk`.

Release signing is read from `keystore.properties` in the project root (git-ignored, together with the `keystore/` directory). If that file is absent, the release build is left unsigned so debug workflows keep working. `keystore.properties` needs four entries: `storeFile`, `storePassword`, `keyAlias`, `keyPassword` (store and key passwords must match for a PKCS12 keystore).

Verify a built APK:

```bash
$ANDROID_HOME/build-tools/35.0.0/aapt dump badging app-release.apk
$ANDROID_HOME/build-tools/35.0.0/apksigner verify --print-certs app-release.apk
```

## Downloads

The v1.6.0 APK is kept in the [`apk/`](apk/) folder of this repo and attached to the [v1.6.0 GitHub Release](https://github.com/xsrazy/musespace-android/releases/tag/v1.6.0). `apk/MuseSpace-v1.6.0.apk` is 9,993,661 bytes, SHA-256 `defecebc00e6186a8323af9b3112f4308b611cd5c5434f04f3b6e738e403db41`, package `tech.musespace.app`. Release notes are in [CHANGELOG.md](CHANGELOG.md), and the APK index is in [`apk/README.md`](apk/README.md).

## License

Copyright 2026 Xsrazy

Licensed under the MIT License. See [LICENSE](LICENSE) for the full text.


---

MuseSpace is an independent open-source project and is not affiliated with Meta. Support: email@musespace.tech

## Installation

1. Download `MuseSpace-v1.6.0.apk` from the [latest release](https://github.com/xsrazy/musespace-android/releases) or the [apk archive](apk/README.md).
2. Allow installs from your browser or file manager when Android asks.
3. Open MuseSpace, add your first account, and sign in.


## FAQ

**Does MuseSpace store my accounts on a server?**
No. Account data and sessions stay on your phone. Backups are files you export yourself.

**Can a backup move my signed-in sessions to a new phone?**
Yes, optionally. Tick "Include sessions", set a password, and the backup is encrypted. Keep that file private.

**What is auto approve?**
An optional per-account setting, off by default. Sensitive categories stay locked until you enable them yourself.

**Is MuseSpace affiliated with Meta?**
No. MuseSpace is an independent open-source project.

## Ringkasan Bahasa Indonesia

MuseSpace adalah aplikasi Android untuk mengelola banyak akun Muse dalam satu aplikasi. Setiap akun punya sesi terpisah, saldo token dan waktu reset terpantau di dashboard, backup bisa membawa sesi dengan enkripsi password, dan auto approve per akun mati secara bawaan. Data akun dan sesi tersimpan lokal di HP. MuseSpace proyek open source independen, tidak berafiliasi dengan Meta.
