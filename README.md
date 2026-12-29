<p align="center">
  <img src="docs/screenshots/banner.png" alt="MuseSpace - All your Muse accounts. One app." width="860">
</p>

<h1 align="center">MuseSpace for Android</h1>

<p align="center">
  <strong>All your Muse accounts. One app.</strong><br>
  Switch accounts in seconds, watch every token balance at a glance,<br>
  and keep every session fully isolated on your phone.
</p>

<p align="center">
  <a href="https://github.com/xsrazy/musespace-android/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/xsrazy/musespace-android?style=flat-square&color=0a6eff&label=release"></a>
  <a href="https://github.com/xsrazy/musespace-android/releases"><img alt="Downloads" src="https://img.shields.io/github/downloads/xsrazy/musespace-android/total?style=flat-square&color=0a6eff"></a>
  <img alt="Android 9+" src="https://img.shields.io/badge/Android-9%2B-3ddc84?style=flat-square&logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0.20-7f52ff?style=flat-square&logo=kotlin&logoColor=white">
  <a href="LICENSE"><img alt="MIT License" src="https://img.shields.io/badge/license-MIT-blue?style=flat-square"></a>
</p>

<p align="center">
  <a href="#download"><strong>Download</strong></a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#highlights">Highlights</a> ·
  <a href="#features">Features</a> ·
  <a href="#how-it-works">How it works</a> ·
  <a href="#privacy-and-security">Privacy</a> ·
  <a href="#building">Building</a> ·
  <a href="#faq">FAQ</a> ·
  <a href="#ringkasan-bahasa-indonesia">Bahasa Indonesia</a>
</p>

<p align="center">
  <a href="https://musespace.tech">musespace.tech</a> ·
  <a href="https://github.com/xsrazy/musespace-web">Web repo</a> ·
  <a href="CHANGELOG.md">Changelog</a> ·
  Support: <a href="mailto:email@musespace.tech">email@musespace.tech</a>
</p>

---

MuseSpace is an Android app for people who work with more than one Muse account. Add your accounts once, switch between them in seconds, and see every account's token balance and reset time at a glance. Each account keeps its own fully isolated session, so accounts never overwrite each other, and everything stays on your phone.

> [!NOTE]
> **New in v1.6.0:** password-encrypted backup that can include sign-in sessions, edit account name and email, per-account auto approve (off by default), and a daily 07:00 background refresh. See the [changelog](CHANGELOG.md) for details.

## Download

<p align="center">
  <a href="https://github.com/xsrazy/musespace-android/releases/download/v1.6.0/MuseSpace-v1.6.0.apk"><img alt="Download MuseSpace v1.6.0 APK" src="https://img.shields.io/badge/Download-MuseSpace_v1.6.0_APK-0a6eff?style=for-the-badge&logo=android&logoColor=white"></a>
</p>

| | |
| --- | --- |
| **Current version** | 1.6.0 |
| **Package** | `tech.musespace.app` |
| **Requires** | Android 9 (API 28) or newer |
| **APK size** | 9,993,661 bytes |
| **SHA-256** | `defecebc00e6186a8323af9b3112f4308b611cd5c5434f04f3b6e738e403db41` |

The APK is attached to the [v1.6.0 GitHub Release](https://github.com/xsrazy/musespace-android/releases/tag/v1.6.0) and archived in this repo under [`apk/`](apk/README.md), so it can also be installed straight from here.

### Installation

1. Download `MuseSpace-v1.6.0.apk` from the [latest release](https://github.com/xsrazy/musespace-android/releases/latest) or the [APK archive](apk/README.md).
2. Allow installs from your browser or file manager when Android asks.
3. Open MuseSpace, add your first account, and sign in.

## Screenshots

<p align="center">
  <img src="docs/screenshots/website-desktop.png" alt="MuseSpace website on desktop" width="100%">
</p>

<table width="100%">
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/dashboard.png" alt="MuseSpace dashboard" width="100%"></td>
    <td align="center" valign="top" width="34%"><img src="docs/screenshots/accounts.png" alt="MuseSpace accounts" width="100%"></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/backup.png" alt="MuseSpace backup" width="100%"></td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><strong>Dashboard</strong><br>Tokens, status, reset schedule</td>
    <td align="center" valign="top" width="34%"><strong>Accounts</strong><br>Search, labels, pin, sleep</td>
    <td align="center" valign="top" width="33%"><strong>Backup</strong><br>Export, import, encrypted sessions</td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/account-actions.png" alt="MuseSpace account actions" width="100%"></td>
    <td align="center" valign="top" width="34%"><img src="docs/screenshots/add-account.png" alt="MuseSpace add account" width="100%"></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/chat.png" alt="MuseSpace chat" width="100%"></td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><strong>Account actions</strong><br>Pin, sleep, lock, and more</td>
    <td align="center" valign="top" width="34%"><strong>Add account</strong><br>Sign in once, session stays separate</td>
    <td align="center" valign="top" width="33%"><strong>Chat</strong><br>Full muse.ai in its own session</td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/notifications.png" alt="MuseSpace notifications" width="100%"></td>
    <td align="center" valign="top" width="34%"><img src="docs/screenshots/reset-schedule.png" alt="MuseSpace reset schedule" width="100%"></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/backup-files.png" alt="MuseSpace backup files" width="100%"></td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><strong>Notifications</strong><br>Reply alerts, no unread counters</td>
    <td align="center" valign="top" width="34%"><strong>Reset schedule</strong><br>Know when every limit resets</td>
    <td align="center" valign="top" width="33%"><strong>Backup files</strong><br>Manage exported backups</td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/auto-approve.png" alt="MuseSpace auto approve" width="100%"></td>
    <td align="center" valign="top" width="34%"><img src="docs/screenshots/settings.png" alt="MuseSpace settings" width="100%"></td>
    <td align="center" valign="top" width="33%"><img src="docs/screenshots/security.png" alt="MuseSpace security" width="100%"></td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><strong>Auto approve</strong><br>Per account, off by default</td>
    <td align="center" valign="top" width="34%"><strong>Settings</strong><br>Themes, security, app state</td>
    <td align="center" valign="top" width="33%"><strong>Security</strong><br>PIN, locks, and security history</td>
  </tr>
</table>

## Highlights

| | |
| --- | --- |
| 🔀 **Multi account, isolated sessions** | Every account lives in its own space with its own cookies and storage. Accounts never mix. |
| 📊 **Dashboard token tracking** | Total tokens across accounts, per-account balance, status, and reset schedule. |
| 🔐 **Encrypted backup with sessions** | Optionally include sign-in sessions in a password-encrypted backup, so a new phone comes back signed in. |
| ✏️ **Edit name and email** | Keep account details tidy right from the account list. |
| ✅ **Auto approve, off by default** | Per-account approval automation with sensitive categories locked until you enable them yourself. |
| 🕖 **Daily 07:00 refresh** | Balances refresh in the background once a day, plus on sign-in and import. |
| 🔔 **Reply notifications** | Know when an agent answers, without unread counters. |
| 📌 **Organized by state** | Pinned, active, sleeping, and signed-out accounts, with search, labels, and photos. |

## Navigation

The bottom navigation bar has four tabs:

| Tab | What it does |
| --- | --- |
| **Dashboard** | Token usage and account status at a glance, including reset schedule dates. |
| **Accounts** | The full account list, with search, filters, labels, pinning, and sleep mode. |
| **Backup** | Export, import, and manage backup files. |
| **Settings** | Notifications, security, app state, help, and app information. |

## Features

### Accounts and sessions

- **Unlimited isolated account sessions.** Each account has its own WebView data directory, so cookies, local storage, and cache of different accounts never mix.
- **Full muse.ai in a WebView.** JavaScript, DOM storage, and databases are enabled, file upload works through the system file picker, and the Android Back button walks the WebView history.
- **Voice mode and camera.** When muse.ai asks for the microphone or camera (voice mode, camera attachments), the request is forwarded to Android's runtime permissions and granted only to the muse.ai origin, only for the resources the page actually asked for.
- **Downloads.** Regular files go through the system DownloadManager. `blob:` attachments (the way chat files are served) are intercepted by a small injected script, handed to the app, and saved into the public Downloads folder.
- **Per-account photos, names, and labels.** Pick a profile photo from the gallery for any account, rename accounts, pin accounts to the top, and give an account a free-text label. The account list can be searched and filtered, including by label.
- **Sleep mode.** Accounts can be put to sleep to keep the phone light. The background reply check skips sleeping accounts, and tapping a sleeping account wakes it and opens it.
- **Privacy mode and per-account lock.** Privacy mode masks quota percentages and remaining-token figures on the account cards. An individual account can also be locked, so opening it asks for authentication first, while background checks and reply notifications keep working.
- **Session-ended banner.** When a quota check finds an account signed out, its card says sign-in is needed until the next successful check or a fresh sign-in clears it.

### Dashboard

- **Token and status overview.** The Dashboard summarises token usage and account status across all accounts.
- **Reset schedule.** Reset dates are shown so it is clear when each account's limit resets. Reset reminders can be turned on per account, and the app notifies you when that account's weekly limit resets.
- **Quota checks and alerts.** Account cards show plan, weekly limit usage, the reset date, and extra tokens. Checks run when the app opens, on pull-to-refresh, when returning from an account, and on demand from a card. Alerts can notify you when a weekly limit reaches its thresholds or extra tokens run low, once per cycle.

### Notifications

- **Real reply notifications, no counters.** MuseSpace never shows unread badges or message counts. A background check periodically looks for the blue unread dot next to chat and channel names in each account's sidebar. When a chat newly gets a dot, you receive a notification naming the chat and the account, and tapping it opens that account's session. The first check per account only records a silent baseline, so you are never flooded with old unread chats.
- **"Reply finished" notifications.** While a session is open in the background, a page observer detects when a streaming reply stops growing and posts a notification for that account.
- **Complete notification settings.** Notifications can be configured per agent and per category, with sound, vibration, and notification content options, quiet hours, a test notification, and a reset option that restores the default notification settings.

### Backup

- **Choose what goes into a backup.** A backup can include accounts, labels, profile photos, and app settings. Sign-in sessions are optional: tick "Include sessions" and set a password, and the backup file is encrypted (AES-256-GCM) so importing on another phone restores accounts already signed in. Without the tick, accounts sign in again after an import.
- **Password protection.** A backup can be protected with a password.
- **Clear results.** Export and import report their result, including what was added or skipped. Importing offers merge (add accounts that are not on the phone yet, without overwriting) or replace.
- **Manage backup files.** Backup files can be managed from the Backup tab.

### App state and help

- **App state pages.** Settings includes pages for the state of the app, battery use, sleep checks, and failed checks, so background behaviour can be inspected instead of guessed.
- **Help and information.** Help, FAQ, release notes, Privacy Policy, Terms of Service, Open Source, and About pages are built into the app. The About page carries the app facts and the support address, email@musespace.tech.
- **Themes.** Light, dark, or follow the device, with an accent colour that drives buttons, bars, pills, switches, and highlights across the app. The whole UI is drawn in the bundled Manrope typeface.
- **Update checks.** When the dashboard opens, the app asks GitHub for the latest release of this repository, once per session and silently. If a newer version exists, a banner offers its release page. No token is embedded in the app.

## How it works

```mermaid
flowchart TD
    A["Dashboard · Accounts · Backup · Settings<br/>(main process, no WebView)"] --> B["Account A session<br/>own WebView data directory"]
    A --> C["Account B session<br/>own WebView data directory"]
    A --> D["Account C session<br/>own WebView data directory"]
    B --> E["muse.ai"]
    C --> E
    D --> E
```

- The dashboard and the four main tabs run in the main process and never create a WebView.
- Each account session runs with its own WebView data directory, set before any WebView exists in that account's process, so sessions stay fully isolated from each other.
- Account data, per-account metadata (pin, sleep, usage, last opened, photo, label), and settings are stored locally on the phone. Deleting an account also deletes its WebView profile, which signs that account out for good.
- The background reply check briefly loads muse.ai off-screen for one account at a time, scans the sidebar for blue unread dots, compares the result with the previously seen set, notifies about newly dotted chats, and schedules the next run. Sleeping accounts are skipped.
- Usage figures are read from the account's own signed-in subscription data, best effort and quiet on failure: an unparseable answer simply keeps the previously stored values. A quota check never navigates the user's session anywhere and never clicks through menus.

## Privacy and security

- **Local first.** Account data and sessions stay on your phone. There is no MuseSpace server holding your accounts, and backups are files you export yourself.
- **App PIN.** The app can be protected with a PIN, with a security history that records security events.
- **Encrypted session backup.** Session backups are encrypted with AES-256-GCM under a password you set. Keep that file private.
- **Delete all data.** Deleting all app data requires typing `HAPUS` to confirm. The result is reported honestly, including when only part of the data could be deleted, and a deletion history is kept.
- **No ads, analytics, or tracking SDKs.** The only network traffic is the WebView talking to muse.ai, the system download manager for files you download, and one small GitHub API request per app session for the update check.

## Tech stack

| Layer | Choice |
| --- | --- |
| Language | Kotlin 2.0.20, JVM target 17 |
| Android | compile/target SDK 35, minSdk 28 (Android 9) |
| Build | Android Gradle Plugin 8.5.2, Gradle 8.9 |
| Dependencies | `androidx.appcompat:appcompat:1.7.0`, `androidx.activity:activity:1.9.0`, `androidx.swiperefreshlayout:swiperefreshlayout:1.1.0`, `androidx.webkit:webkit:1.12.1` |

That is the whole dependency list. No ads, analytics, or tracking SDKs.

## Building

You need JDK 17, the Android SDK (platform 35, build-tools 35.0.0), and Gradle 8.9 (the wrapper is included).

```bash
git clone https://github.com/xsrazy/musespace-android.git
cd musespace-android
./gradlew assembleRelease
```

The APK lands in `app/build/outputs/apk/release/app-release.apk`.

<details>
<summary><strong>Release signing and APK verification</strong></summary>

Release signing is read from `keystore.properties` in the project root (git-ignored, together with the `keystore/` directory). If that file is absent, the release build is left unsigned so debug workflows keep working. `keystore.properties` needs four entries: `storeFile`, `storePassword`, `keyAlias`, `keyPassword` (store and key passwords must match for a PKCS12 keystore).

Verify a built APK:

```bash
$ANDROID_HOME/build-tools/35.0.0/aapt dump badging app-release.apk
$ANDROID_HOME/build-tools/35.0.0/apksigner verify --print-certs app-release.apk
```

</details>

## FAQ

### Does MuseSpace store my accounts on a server?

> No. Account data and sessions stay on your phone. Backups are files you export yourself.

---

### Can a backup move my signed-in sessions to a new phone?

> Yes, optionally. Tick "Include sessions", set a password, and the backup is encrypted. Keep that file private.

---

### What is auto approve?

> An optional per-account setting, off by default. Sensitive categories stay locked until you enable them yourself.

---

### Is MuseSpace affiliated with Meta?

> No. MuseSpace is an independent open-source project.

## Contributing

Issues and pull requests are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) and the [Code of Conduct](CODE_OF_CONDUCT.md) first, and see [SECURITY.md](SECURITY.md) for reporting security issues.

## Support and related repositories

Questions or feedback: [email@musespace.tech](mailto:email@musespace.tech)

If MuseSpace helps you, consider [sponsoring the project](https://paypal.me/xsrazydev).

| Repository | What it is |
| --- | --- |
| [xsrazy/musespace-android](https://github.com/xsrazy/musespace-android) | This Android app |
| [xsrazy/musespace-web](https://github.com/xsrazy/musespace-web) | The official website, [musespace.tech](https://musespace.tech) |

## Ringkasan Bahasa Indonesia

MuseSpace adalah aplikasi Android untuk mengelola banyak akun Muse dalam satu aplikasi. Setiap akun punya sesi terpisah, saldo token dan waktu reset terpantau di dashboard, backup bisa membawa sesi dengan enkripsi password, dan auto approve per akun mati secara bawaan. Data akun dan sesi tersimpan lokal di HP. MuseSpace proyek open source independen, tidak berafiliasi dengan Meta.

## License

Copyright 2026 Xsrazy

Licensed under the MIT License. See [LICENSE](LICENSE) for the full text.

---

<p align="center">
  MuseSpace is an independent open-source project and is not affiliated with Meta.<br>
  Support: <a href="mailto:email@musespace.tech">email@musespace.tech</a> · <a href="https://musespace.tech">musespace.tech</a>
</p>
