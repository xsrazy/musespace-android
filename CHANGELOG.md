# Changelog

All notable changes to MuseSpace, newest first.

## v1.6.0 - 29 December 2026

- Optional password-encrypted backup including sign-in sessions, edit account name and email, per-account auto approve (off by default, sensitive categories locked), and a daily 07:00 background refresh.

- MuseSpace 1.6.0 ships a Dashboard, account, backup and settings experience. The bottom navigation bar has four tabs: Dashboard, Accounts, Backup and Settings.
- Accounts are unlimited. Each account keeps its own fully isolated session, with its own profile photo, name, label, pin and sleep state.
- The Dashboard shows token usage and account status, including reset schedule dates, so it is clear when each account's limit resets.
- Complete notification settings: notifications can be configured per agent and per category, with sound, vibration and notification content options, quiet hours, a test notification, and a reset option that restores the defaults.
- App PIN protection with a security history.
- Delete all data now requires typing `HAPUS` to confirm. The result is reported honestly, including when only part of the data could be deleted, and a deletion history is kept.
- New app state pages: the state of the app, battery use, sleep checks and failed checks can be inspected in Settings.
- Help and information pages are built in: Help, FAQ, release notes, Privacy Policy, Terms of Service, Open Source and About. Support: email@musespace.tech.
- Backup can now choose its contents: accounts, labels, profile photos and app settings. Login sessions are never included, so accounts sign in again after an import. A backup can be protected with a password, export and import report their result, and backup files can be managed from the Backup tab.
- The original MuseSpace logo and app metadata are used.
- Package: `tech.musespace.app`.
