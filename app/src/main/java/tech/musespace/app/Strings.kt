/*
 * MuseSpace
 * Copyright 2026 Rahmatul Usra (Xsrazy)
 *
 * Created by Rahmatul Usra.
 *
 * Website: https://xsrazy.com
 * GitHub:  https://github.com/xsrazy
 * Email:   email@xsrazy.com
 *
 * Licensed under the Apache License, Version 2.0.
 */
package tech.musespace.app

import android.content.Context

/**
 * Every user-facing string in the app, in Indonesian (the default)
 * and in English. The whole UI is built in code, so copy lives here
 * instead of in XML resources: each screen asks for the [Strings]
 * matching the language picked on the Settings screen and reads its
 * labels from it. English copy is written as natural product
 * English, not as a word-for-word rendering of the Indonesian.
 */
class Strings private constructor(val english: Boolean) {

    // ------------------------------------------------------------ shared
    val accountFallback: String = if (english) "Account" else "Akun"
    fun accountDefault(number: Int): String =
        if (english) "Account $number" else "Akun $number"
    val active: String = if (english) "Active" else "Aktif"
    val asleep: String = if (english) "Asleep" else "Tidur"
    val notSignedIn: String = if (english) "Not signed in" else "Belum masuk"
    val cancel: String = if (english) "Cancel" else "Batal"

    // ---------------------------------------------------------- dashboard
    val dashboardTitle: String = if (english) "Muse Accounts" else "Akun Muse"
    val dashboardSubtitle: String =
        if (english) "Pick an account to jump into Muse."
        else "Pilih akun untuk mulai menggunakan Muse."
    val searchHint: String = if (english) "Search accounts" else "Cari nama akun"
    val chipAll: String = if (english) "All" else "Semua"
    val chipPinned: String = if (english) "Pinned" else "Disematkan"
    val chipSleeping: String = if (english) "Asleep" else "Tidur"
    val statSaved: String = if (english) "Saved accounts" else "Akun tersimpan"
    val statActive: String = if (english) "Active accounts" else "Akun aktif"
    val statLow: String = if (english) "Running low" else "Hampir habis"
    val emptyNoAccounts: String =
        if (english) "No accounts yet. Tap Add Account to get started with MuseSpace."
        else "Belum ada akun. Ketuk Tambah Akun untuk mulai menggunakan MuseSpace."
    val emptyNoMatch: String =
        if (english) "No accounts match." else "Tidak ada akun yang cocok."
    val addAccount: String = if (english) "Add Account" else "Tambah Akun"
    val openNow: String = if (english) "Open now" else "Sedang dibuka sekarang"
    val switchLabel: String = if (english) "Switch" else "Ganti"
    val switchAccount: String = if (english) "Switch account" else "Ganti akun"
    val statusSleeping: String =
        if (english) "Asleep · battery saver" else "Tidur · hemat baterai"
    val signInToTrack: String =
        if (english) "Sign in to enable tracking" else "Masuk untuk memantau kuota"
    /** The free plan's label in this language. */
    val planFree: String = if (english) "Free plan" else "Paket gratis"

    /**
     * Display form of a plan name read off an account (v1.5.15).
     * The name is stored exactly as the account's own Muse
     * pages report it, and that follows the ACCOUNT's language,
     * not the app's: a card in an English app could otherwise
     * read "Paket gratis". Known plan shapes (the ones the
     * reader can produce: a "Paket ..." / "... plan" heading,
     * or a bare subscription type like "FREE") are re-rendered
     * in the app language; anything unrecognised is shown
     * exactly as stored, never guessed at.
     */
    fun displayPlanName(raw: String?): String? {
        val value = raw?.trim()
            ?.replace(Regex("""\s+"""), " ")
            ?.takeIf { it.isNotEmpty() } ?: return null
        val words = value.lowercase().split(' ')
        val kind = when {
            "gratis" in words || "free" in words -> "free"
            "premium" in words -> "premium"
            "business" in words || "bisnis" in words -> "business"
            "team" in words || "tim" in words -> "team"
            "pro" in words -> "pro"
            else -> return value
        }
        return when (kind) {
            "free" -> planFree
            "pro" -> if (english) "Pro plan" else "Paket pro"
            "premium" -> if (english) "Premium plan" else "Paket premium"
            "team" -> if (english) "Team plan" else "Paket tim"
            else -> if (english) "Business plan" else "Paket bisnis"
        }
    }

    /**
     * Display form of a weekly reset date read off an account
     * (v1.5.15). The stored value follows the ACCOUNT's
     * language and shape: the subscription parser produces the
     * English short form ("Dec 9"), the page parser keeps the
     * date exactly as printed ("9 Des" on an Indonesian page).
     * Both shapes, short or full month names, are recognised
     * here and re-rendered in the app language; anything else
     * is shown exactly as stored.
     *
     * v1.5.26: a date the parser rejected as invalid is stored
     * as [INVALID_RESET_DATE] (see UsageReader.storeUsage) and
     * renders here as "Tidak valid" / "Invalid". A raw stored
     * value that is date-shaped but has an impossible day or
     * month (a printed "99 Des" off the page route, which does
     * not pass through the parser's validation) renders the
     * same way, so no impossible date ever reaches a card.
     */
    fun displayResetDate(raw: String?): String? {
        val value = raw?.trim()
            ?.replace(Regex("""\s+"""), " ")
            ?.takeIf { it.isNotEmpty() } ?: return null
        if (value == INVALID_RESET_DATE) {
            return if (english) "Invalid" else "Tidak valid"
        }
        // A trailing year ("Dec 9, 2026", "9 Des 2026") is not
        // part of the reset date the card prints; strip it so
        // the month below is always the 3-letter form.
        val dated = value.replace(Regex("""[,]?\s+\d{4}$"""), "")
        val (month, day) = parseResetDate(dated)
            ?: return if (looksLikeInvalidDate(dated)) {
                if (english) "Invalid" else "Tidak valid"
            } else {
                value
            }
        return if (english) {
            "${RESET_MONTHS_EN[month - 1]} $day"
        } else {
            "$day ${RESET_MONTHS_ID[month - 1]}"
        }
    }

    /** True when [value] is shaped like a reset date (ISO or
     *  a printed "9 Des" / "Dec 9") but its day or month is
     *  impossible: day outside 1-31, month outside 1-12, or an
     *  unknown month name. Anything not date-shaped is not
     *  invalid, just unrecognised, and stays as stored. */
    private fun looksLikeInvalidDate(value: String): Boolean {
        val iso = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(value)
        if (iso != null) {
            val month = iso.groupValues[2].toIntOrNull()
            val day = iso.groupValues[3].toIntOrNull()
            return month == null || month !in 1..12 ||
                day == null || day !in 1..31
        }
        val dayFirst = Regex("""^(\d{1,2})\s+([A-Za-z]+)$""").find(value)
        if (dayFirst != null) {
            val day = dayFirst.groupValues[1].toIntOrNull()
            return day == null || day !in 1..31 ||
                resetMonthIndex(dayFirst.groupValues[2]) == null
        }
        val monthFirst = Regex("""^([A-Za-z]+)\s+(\d{1,2})$""").find(value)
        if (monthFirst != null) {
            val day = monthFirst.groupValues[2].toIntOrNull()
            return day == null || day !in 1..31 ||
                resetMonthIndex(monthFirst.groupValues[1]) == null
        }
        return false
    }

    /** Month (1-12) and day of a stored weekly reset date
     *  (v1.5.36): the same shapes [displayResetDate]
     *  accepts, with a trailing year stripped the same way.
     *  Used by the reset reminder to tell whether the reset
     *  falls today; null when the stored value is not a date. */
    fun resetMonthDay(raw: String?): Pair<Int, Int>? {
        val value = raw?.trim()
            ?.replace(Regex("""\s+"""), " ")
            ?.takeIf { it.isNotEmpty() } ?: return null
        if (value == INVALID_RESET_DATE) return null
        val dated = value.replace(Regex("""[,]?\s+\d{4}$"""), "")
        return parseResetDate(dated)
    }

    /** Month index (1-12) and day of a printed reset date in
     *  either known shape, or null when it matches neither. */
    private fun parseResetDate(value: String): Pair<Int, Int>? {
        val dayFirst = Regex("""^(\d{1,2})\s+([A-Za-z]+)$""").find(value)
        if (dayFirst != null) {
            val month = resetMonthIndex(dayFirst.groupValues[2])
            val day = dayFirst.groupValues[1].toIntOrNull()
            if (month != null && day != null && day in 1..31) {
                return month to day
            }
        }
        val monthFirst = Regex("""^([A-Za-z]+)\s+(\d{1,2})$""").find(value)
        if (monthFirst != null) {
            val month = resetMonthIndex(monthFirst.groupValues[1])
            val day = monthFirst.groupValues[2].toIntOrNull()
            if (month != null && day != null && day in 1..31) {
                return month to day
            }
        }
        return null
    }

    private fun resetMonthIndex(name: String): Int? {
        val key = name.lowercase().trimEnd('.')
        for (table in RESET_MONTH_TABLES) {
            val index = table.indexOf(key)
            if (index >= 0) return index + 1
        }
        return null
    }

    /** Reset line on the detailed card (v1.5.8). [date] is the
     *  weekly reset date as stored off the account; since
     *  v1.5.15 it is re-rendered in the app language first
     *  (see [displayResetDate]). */
    fun weeklyResetLine(date: String): String {
        val shown = displayResetDate(date) ?: date
        return if (english) "Weekly limit resets $shown"
        else "Reset limit mingguan $shown"
    }
    /** Extra-token pill on the detailed card (v1.5.8): the used
     *  percentage of the additional tokens plus what is left of
     *  them. Either figure may be missing on older readings; the
     *  pill then shows only what is known. */
    fun extraTokensPill(usedPct: Int?, tokensLeft: String?): String {
        val head = if (english) "Extra tokens" else "Token tambahan"
        val pct = usedPct?.let { "$it%" }
        val left = tokensLeft?.let {
            if (english) "$it left" else "Sisa $it"
        }
        return listOfNotNull(head, pct, left).joinToString(" · ")
    }
    /** Shown wherever a usage figure would go when the checker has
     *  not read a real one yet - no invented numbers. */
    val notReadYet: String = if (english) "Not read yet" else "Belum terbaca"

    // ------------------------------------------------------- account sheet
    val pinToTop: String = if (english) "Pin to top" else "Sematkan ke atas"
    val unpin: String = if (english) "Unpin" else "Lepaskan sematan"
    val putToSleep: String = if (english) "Put to sleep" else "Tidurkan akun"
    val wakeUp: String = if (english) "Wake up" else "Bangunkan akun"
    val changePhoto: String = if (english) "Change photo" else "Ganti foto"
    val rename: String = if (english) "Rename" else "Ganti nama"
    val deleteAccount: String = if (english) "Delete account" else "Hapus akun"

    // ------------------------------------------------------------- dialogs
    val addDialogTitle: String =
        if (english) "Add a Muse account" else "Tambah akun Muse"
    val photoPickHint: String =
        if (english) "Tap the circle to pick a photo (optional)"
        else "Ketuk lingkaran untuk pilih foto (opsional)"
    val nameHintExample: String =
        if (english) "Account name, e.g. Work / Personal"
        else "Nama akun, mis. Kantor / Pribadi"
    val nameHint: String = if (english) "Account name" else "Nama akun"
    val addLabel: String = if (english) "Add" else "Tambah"
    val saveLabel: String = if (english) "Save" else "Simpan"
    val renameDialogTitle: String =
        if (english) "Rename account" else "Ganti nama akun"
    fun deleteDialogTitle(name: String): String =
        if (english) "Delete account \"$name\"?" else "Hapus akun \"$name\"?"
    val deleteDialogMessage: String =
        if (english) {
            "This account will be removed from the list and its sign-in " +
                "session cleared. This can't be undone."
        } else {
            "Akun ini akan dihapus dari daftar dan sesi masuknya " +
                "dibersihkan. Tindakan ini tidak dapat dibatalkan."
        }
    val deleteLabel: String = if (english) "Delete" else "Hapus"

    // ------------------------------------------------------------ app lock
    val lockTitle: String =
        if (english) "MuseSpace is locked" else "MuseSpace terkunci"
    val lockSubtitle: String =
        if (english) "Unlock to see your Muse accounts"
        else "Buka kunci untuk melihat akun Muse Anda"
    val unlockLabel: String = if (english) "Unlock" else "Buka kunci"

    // -------------------------------------------------------------- toasts
    val toastPhotoUnreadable: String =
        if (english) "Couldn't read that photo" else "Foto tidak bisa dibaca"
    val toastPhotoUpdated: String =
        if (english) "Profile photo updated" else "Foto profil diganti"
    val toastSlotsFull: String =
        if (english) "All slots are taken" else "Semua slot sudah terpakai"
    val toastAccountDeleted: String =
        if (english) "Account deleted" else "Akun dihapus"

    // ------------------------------------------------------- relative time
    val notOpenedYet: String = if (english) "Not opened yet" else "Belum dibuka"
    val justNow: String = if (english) "just now" else "sekarang"
    fun minutesAgo(n: Long): String = if (english) "$n min ago" else "$n menit lalu"
    fun hoursAgo(n: Long): String = if (english) "$n hr ago" else "$n jam lalu"
    fun daysAgo(n: Long): String = if (english) "$n days ago" else "$n hari lalu"
    fun weeksAgo(n: Long): String = if (english) "$n weeks ago" else "$n minggu lalu"

    // ------------------------------------------- last-opened badge (v1.5.34)
    val lastOpenedPrefix: String =
        if (english) "Last opened" else "Terakhir dibuka"
    val neverOpened: String =
        if (english) "Never opened" else "Belum pernah dibuka"
    val yesterdayWord: String = if (english) "Yesterday" else "Kemarin"

    /** Subtitle of the profile header card on the Settings screen. */
    fun storedAccounts(count: Int): String = when {
        english && count == 1 -> "1 account stored"
        english -> "$count accounts stored"
        else -> "$count akun tersimpan"
    }

    // ------------------------------------------------------------ settings
    val settingsTitle: String = if (english) "Settings" else "Pengaturan"
    val lockRowTitle: String = if (english) "App Lock" else "Kunci Aplikasi"
    val toastLockOn: String =
        if (english) "App lock is on" else "Kunci aplikasi menyala"
    val toastLockNotOn: String =
        if (english) "App lock isn't on yet" else "Kunci aplikasi belum dinyalakan"
    val toastSetDeviceLock: String =
        if (english) {
            "Set a screen lock on your device first (PIN, pattern, or " +
                "fingerprint) in your device's Settings, then you can turn " +
                "on app lock"
        } else {
            "Atur kunci layar perangkat terlebih dahulu (PIN, pola, atau " +
                "sidik jari) di Pengaturan perangkat untuk mengaktifkan " +
                "kunci aplikasi"
        }
    val toastLockUnavailable: String =
        if (english) "Device lock isn't available on this device"
        else "Kunci perangkat tidak tersedia di perangkat ini"
    val lockEnableTitle: String =
        if (english) "Turn on app lock" else "Aktifkan kunci aplikasi"
    val lockEnableSubtitle: String =
        if (english) "Confirm your device lock to turn on the MuseSpace app lock"
        else "Konfirmasi kunci perangkat Anda untuk mengaktifkan kunci MuseSpace"
    val autoSleepTitle: String =
        if (english) "Auto Sleep" else "Akun Tidur Otomatis"
    val autoSleepSub: String =
        if (english) {
            "Accounts you haven't opened in a while go to sleep " +
                "automatically to keep your device running light. New " +
                "replies still come through."
        } else {
            "Akun yang lama tidak dibuka otomatis masuk mode tidur " +
                "agar perangkat tetap ringan. Balasan baru tetap akan " +
                "diberitahukan."
        }
    val backupTitle: String =
        if (english) "Account Backup" else "Cadangan Akun"
    val backupSub: String =
        if (english) {
            "Save your account list to a file to move it to " +
                "another device. Chats and sign-in sessions aren't " +
                "included, so you'll need to sign in to each account " +
                "again on the new device."
        } else {
            "Simpan daftar akun ke file untuk dipindahkan ke " +
                "perangkat lain. Isi percakapan dan sesi masuk tidak " +
                "ikut tersimpan, sehingga tiap akun perlu masuk ulang " +
                "di perangkat baru."
        }
    /** Short line shown in the backup dialog (v1.5.6): the bars
     *  carry no subtitles anymore, so the dialog explains itself
     *  in one line. Since v1.5.7 the file also carries the
     *  dashboard profile photos, and the dialog says so. */
    val backupDialogSub: String =
        if (english) {
            "Move your account list to another phone with a file. " +
                "Dashboard profile photos are included."
        } else {
            "Pindahkan daftar akun ke perangkat lain menggunakan " +
                "file. Foto profil dashboard ikut tersimpan."
        }
    val exportLabel: String = if (english) "Export" else "Ekspor"
    val importLabel: String = if (english) "Import" else "Impor"
    /** Auto backup section of the backup dialog (v1.5.16): the
     *  toggle, the frequency choice, the last run stamp and the
     *  instant backup button, above the manual export/import. */
    val autoBackupTitle: String =
        if (english) "Auto Backup" else "Cadangan Otomatis"
    val autoBackupFreqTitle: String =
        if (english) "Frequency" else "Frekuensi"
    val autoBackupFreqDaily: String =
        if (english) "Daily" else "Harian"
    val autoBackupFreqWeekly: String =
        if (english) "Weekly" else "Mingguan"
    val autoBackupLastTitle: String =
        if (english) "Last backup" else "Cadangan terakhir"
    val autoBackupNever: String =
        if (english) "Not yet" else "Belum pernah"
    val autoBackupFileTitle: String =
        if (english) "Backup file" else "File cadangan"
    val autoBackupDownloads: String =
        if (english) "Downloads folder" else "Folder Download"
    val autoBackupNowLabel: String =
        if (english) "Back up now" else "Cadangkan sekarang"
    /** Note under the auto backup controls, as approved: what
     *  a backup carries, and that sessions never leave the
     *  phone. */
    val autoBackupNote: String =
        if (english) {
            "Backups include accounts and photos. " +
                "Sessions stay on this device."
        } else {
            "Cadangan berisi akun dan foto. Sesi tetap " +
                "di perangkat ini."
        }
    val toastAutoBackupFailed: String =
        if (english) "Backup failed" else "Cadangan gagal"

    // --------------------------------------- session backup (v1.5.35)

    /** The new section in the backup dialog: the encrypted
     *  session export and import, under the auto backup. */
    val sessionSectionTitle: String =
        if (english) "Sign-in Sessions" else "Sesi Masuk"
    val sessionSectionSub: String =
        if (english) {
            "Export your sign-in sessions to a separate file " +
                "locked with a password, so you don't have to " +
                "sign in again on a new device."
        } else {
            "Ekspor sesi login ke file terpisah yang dikunci " +
                "kata sandi, supaya di perangkat baru tidak " +
                "perlu masuk ulang."
        }
    val sessionFileTitle: String =
        if (english) "Session file" else "File sesi"
    val sessionLastTitle: String =
        if (english) "Last session export" else "Ekspor terakhir"
    val exportSessionsLabel: String =
        if (english) "Export sign-in sessions" else "Ekspor sesi login"
    val importSessionsLabel: String =
        if (english) "Import sign-in sessions" else "Impor sesi login"
    val sessionNote: String =
        if (english) {
            "A session file can only be opened with the " +
                "password set when it was exported."
        } else {
            "File sesi hanya bisa dibuka dengan kata sandi " +
                "yang diatur saat ekspor."
        }

    /** The password sheet shown before an export or an import. */
    val sessionPasswordTitle: String =
        if (english) "Lock the session file" else "Kunci file sesi"
    val sessionPasswordExportMessage: String =
        if (english) {
            "Set a password for the session file. It holds " +
                "the sign-in sessions of the accounts on this device."
        } else {
            "Atur kata sandi untuk file sesi. File ini berisi " +
                "sesi login akun-akun di perangkat ini."
        }
    val sessionPasswordImportMessage: String =
        if (english) {
            "Open the session file with the password set " +
                "when it was exported."
        } else {
            "Buka file sesi dengan kata sandi yang diatur " +
                "saat ekspor."
        }
    val sessionPasswordLabel: String =
        if (english) "Password" else "Kata sandi"
    val sessionPasswordRepeatLabel: String =
        if (english) "Repeat password" else "Ulangi kata sandi"
    val sessionPasswordHint: String =
        if (english) "At least 8 characters." else "Minimal 8 karakter."
    val sessionPasswordWarning: String =
        if (english) {
            "A forgotten password cannot be recovered. If " +
                "you forget it, the session file cannot be " +
                "opened and must be exported again from this device."
        } else {
            "Kata sandi tidak bisa dipulihkan. Kalau lupa, " +
                "file sesi tidak bisa dibuka dan harus ekspor " +
                "ulang dari perangkat ini."
        }
    val sessionContinueExportLabel: String =
        if (english) "Continue export" else "Lanjut ekspor"
    val sessionOpenImportLabel: String =
        if (english) "Open and import" else "Buka dan impor"
    val sessionPasswordTooShort: String =
        if (english) {
            "The password needs at least 8 characters."
        } else {
            "Kata sandi minimal 8 karakter."
        }
    val sessionPasswordMismatch: String =
        if (english) "The passwords don't match." else "Kata sandi tidak cocok."
    val sessionPasswordWrong: String =
        if (english) "Wrong password." else "Kata sandi salah."
    val sessionFileInvalid: String =
        if (english) {
            "That is not a valid session file."
        } else {
            "File sesi tidak valid."
        }
    val sessionExportFailed: String =
        if (english) "Session export failed." else "Ekspor sesi gagal."
    val sessionImportFailed: String =
        if (english) "Session import failed." else "Impor sesi gagal."

    /** Progress while the account processes hand over sessions. */
    val sessionCollecting: String =
        if (english) "Collecting sessions..." else "Mengumpulkan sesi..."
    val sessionRestoring: String =
        if (english) "Restoring sessions..." else "Memulihkan sesi..."
    fun sessionProgress(done: Int, total: Int): String =
        if (english) "$done of $total accounts" else "$done dari $total akun"

    /** The export result sheet (mockup s3). */
    val sessionExportDoneTitle: String =
        if (english) "Sessions exported" else "Sesi berhasil diekspor"
    fun sessionExportSummary(saved: Int, total: Int): String =
        if (english) "$saved of $total sessions saved" else "$saved dari $total sesi tersimpan"
    val sessionExportedAtTitle: String =
        if (english) "Exported" else "Diekspor"
    val sessionLocationTitle: String =
        if (english) "Location" else "Lokasi"
    fun sessionSkippedText(names: List<String>): String =
        if (english) {
            "Skipped (${names.size}): ${names.joinToString(", ")}. " +
                "Their sessions are already signed out. Sign in " +
                "again on those accounts first, then export again " +
                "to include them."
        } else {
            "Dilewati (${names.size}): ${names.joinToString(", ")}. " +
                "Sesinya sudah keluar. Masuk ulang dulu di akun " +
                "itu, lalu ekspor ulang kalau mau ikut tersimpan."
        }
    /** Accounts whose session could not be read at all, even
     *  after a retry. They are not signed out, only unread,
     *  so they are listed apart from the skipped ones. */
    fun sessionFailedText(names: List<String>): String =
        if (english) {
            "Could not read (${names.size}): ${names.joinToString(", ")}. " +
                "Their sessions were not checked, so they are " +
                "not counted as signed out. Export again to try " +
                "them once more."
        } else {
            "Tidak bisa dibaca (${names.size}): ${names.joinToString(", ")}. " +
                "Sesinya belum diperiksa, jadi tidak dihitung " +
                "sudah keluar. Ekspor ulang untuk mencoba lagi."
        }
    val sessionExportStaleNote: String =
        if (english) {
            "Sessions can expire. Export again from time to " +
                "time, especially before switching devices."
        } else {
            "Sesi bisa kedaluwarsa. Ekspor ulang berkala, " +
                "terutama sebelum ganti perangkat."
        }
    val sessionShareLabel: String =
        if (english) "Share file" else "Bagikan file"
    val sessionNoSessions: String =
        if (english) {
            "There are no sessions to export. Every account " +
                "is signed out."
        } else {
            "Tidak ada sesi yang bisa diekspor. Semua akun " +
                "sudah keluar."
        }

    /** The import result sheet (mockup s4). */
    val sessionImportTitle: String =
        if (english) "Import sign-in sessions" else "Impor sesi login"
    fun sessionImportSummary(restored: Int, total: Int): String =
        if (english) {
            "$restored of $total sessions restored"
        } else {
            "$restored dari $total sesi dipulihkan"
        }
    val sessionImportKeptNote: String =
        if (english) {
            "Your account cards stay as they were. Only the " +
                "sign-in sessions were restored."
        } else {
            "Kartu akun tetap seperti sebelumnya. Hanya sesi " +
                "loginnya yang dipulihkan."
        }
    fun sessionVerifiedText(verified: Int, restored: Int): String =
        if (english) {
            "Session check: $verified of $restored still signed in"
        } else {
            "Pemeriksaan sesi: $verified dari $restored masih login"
        }
    fun sessionNeedManualTitle(count: Int): String =
        if (english) {
            "Need to sign in again ($count)"
        } else {
            "Perlu masuk ulang ($count)"
        }
    fun sessionNeedManualNote(expired: Int, unchecked: Int): String =
        if (english) {
            "$expired expired during import, $unchecked no longer " +
                "valid after the check."
        } else {
            "$expired kedaluwarsa saat impor, $unchecked sudah " +
                "tidak berlaku sesudah diperiksa."
        }
    fun sessionNotOnDeviceText(names: List<String>): String =
        if (english) {
            "Not on this device (${names.size}): " +
                names.joinToString(", ") + "."
        } else {
            "Tidak ada di perangkat ini (${names.size}): " +
                names.joinToString(", ") + "."
        }

    // --------------------------------- session reminder (v1.5.36)

    /** The reminder switch in the session section: while on,
     *  the app nudges the owner to refresh the session file
     *  once it is older than the chosen interval. */
    val sessionReminderTitle: String =
        if (english) "Remind me to refresh the export"
        else "Ingatkan perbarui ekspor"
    val sessionReminderIntervalTitle: String =
        if (english) "Remind me every" else "Ingatkan setiap"
    fun sessionReminderIntervalLabel(days: Int): String =
        if (english) "$days days" else "$days hari"
    val sessionRefreshLabel: String =
        if (english) "Refresh session export" else "Perbarui ekspor sesi"
    fun sessionReminderNote(days: Int): String =
        if (english) {
            "The reminder only shows once the session file is " +
                "more than $days days old. The password stays " +
                "the same, no need to set it again."
        } else {
            "Pengingat cuma muncul kalau file sesinya sudah " +
                "lewat $days hari. Kata sandi tetap yang sama, " +
                "tidak perlu atur ulang."
        }
    /** Relative age of the last session export, for the
     *  "Ekspor terakhir" row value. */
    fun sessionExportAge(days: Long): String =
        if (english) {
            when (days) {
                0L -> "Today"
                1L -> "Yesterday"
                else -> "$days days ago"
            }
        } else {
            when (days) {
                0L -> "Hari ini"
                1L -> "Kemarin"
                else -> "$days hari lalu"
            }
        }
    /** Account count under the last export stamp. */
    fun sessionExportCountText(count: Int): String =
        if (english) "$count accounts" else "$count akun"
    /** The session reminder notification (v1.5.36). */
    val sessionReminderNotifTitle: String =
        if (english) "Refresh your session export"
        else "Perbarui ekspor sesi"
    fun sessionReminderNotifText(days: Long, count: Int): String =
        if (english) {
            "Your session export is $days days old. Refresh it " +
                "now so all $count accounts stay backed up."
        } else {
            "Ekspor sesi sudah $days hari. Perbarui sekarang " +
                "biar $count akun tetap kebackup."
        }
    val channelSessionName: String =
        if (english) "Session reminders" else "Pengingat sesi"
    val channelSessionDesc: String =
        if (english) {
            "Periodic reminders to refresh the session export."
        } else {
            "Pengingat berkala untuk memperbarui ekspor sesi."
        }

    // --------------------------------- reset reminder (v1.5.36)

    /** Toasts when the per-account reset bell is toggled. */
    fun resetNotifyOn(name: String): String =
        if (english) "Reset reminder on for $name"
        else "Pengingat reset aktif untuk $name"
    fun resetNotifyOff(name: String): String =
        if (english) "Reset reminder off for $name"
        else "Pengingat reset mati untuk $name"
    /** The reset notification (v1.5.36): the weekly limit
     *  of one marked account just came back. */
    fun resetNotifyTitle(name: String): String =
        if (english) "$name quota has reset"
        else "Kuota $name sudah reset"
    fun resetNotifyText(tokensLeft: String?): String =
        if (tokensLeft.isNullOrBlank()) {
            if (english) {
                "The weekly limit is back, ready to use."
            } else {
                "Limit mingguannya sudah balik lagi, bisa dipakai."
            }
        } else {
            if (english) "$tokensLeft is back, ready to use."
            else "$tokensLeft balik lagi, bisa dipakai."
        }

    val themeTitle: String = if (english) "Theme" else "Tema"
    val themeLight: String = if (english) "Light" else "Terang"
    val themeDark: String = if (english) "Dark" else "Gelap"
    val themeSystem: String = if (english) "System" else "Ikuti perangkat"
    val notifyTitle: String =
        if (english) "Notifications" else "Notifikasi"
    val notifySub: String =
        if (english) {
            "Get a heads-up the moment Muse finishes replying, so " +
                "you're not stuck watching the screen."
        } else {
            "Dapatkan notifikasi saat Muse selesai menjawab, " +
                "sehingga Anda tidak perlu menunggu di depan layar."
        }
    /** Quota alerts row inside the Notifications page
     *  (v1.5.16): the on/off switch for the weekly and extra
     *  token alerts, plus the line that says when they fire. */
    val quotaAlertsTitle: String =
        if (english) "Quota alerts" else "Peringatan kuota"
    val quotaAlertsHint: String =
        if (english) {
            "Alerts fire at 80% and 100% of the weekly limit, " +
                "and when extra tokens run low."
        } else {
            "Peringatan berbunyi saat limit mingguan mencapai " +
                "80% dan 100%, dan saat token tambahan menipis."
        }
    val freqTitle: String =
        if (english) "New Message Check" else "Cek Pesan Baru"
    val freqSub: String =
        if (english) {
            "How often MuseSpace checks for new messages while the app " +
                "is closed. Battery saver helps conserve battery."
        } else {
            "Seberapa sering MuseSpace mengecek pesan baru saat " +
                "aplikasi tidak dibuka. Mode hemat membantu menghemat " +
                "baterai."
        }
    val freqOften: String = if (english) "Often" else "Sering"
    val freqNormal: String = if (english) "Normal" else "Normal"
    val freqBatterySaver: String = if (english) "Battery saver" else "Hemat"
    val languageTitle: String = if (english) "Language" else "Bahasa"
    val langIndonesian: String = if (english) "Indonesian" else "Indonesia"
    val langEnglish: String = if (english) "English" else "Inggris"
    // v1.5.27: the three Text Size strings are gone with the
    // row; the scale is locked to Small.
    val helpTitle: String = if (english) "Help" else "Bantuan"
    val helpSub: String =
        if (english) "How to use MuseSpace, from adding an account to switching between them."
        else "Cara memakai MuseSpace, dari menambah akun sampai pindah akun."
    val gotIt: String = if (english) "Got it" else "Mengerti"
    /** Settings bar opening the FAQ page (v1.5.6). Same in both. */
    val faqTitle: String = "FAQ"
    /** Settings bar opening the open source page (v1.5.6).
     *  Same label in both languages. */
    val openSourceTitle: String = "Open Source"
    val privacyTitle: String =
        if (english) "Privacy Policy" else "Kebijakan Privasi"
    val termsTitle: String =
        if (english) "Terms of Service" else "Syarat Layanan"
    val aboutTitle: String = if (english) "About" else "Tentang"
    // ------------------------------------------------------ v1.5.17 pages
    /**
     * The About page (v1.5.17, a full page now): app facts
     * only. The version pill is composed from the build's own
     * version name; the info card rows are these labels.
     */
    fun versionPill(version: String): String =
        if (english) "Version $version" else "Versi $version"
    val aboutDesc: String =
        if (english) {
            "MuseSpace is an independent companion app built " +
                "to manage multiple Muse accounts in one place. " +
                "Each account runs in its own isolated session " +
                "and stays stored locally on your device."
        } else {
            "MuseSpace adalah aplikasi pendamping independen " +
                "untuk mengelola banyak akun Muse dalam satu " +
                "tempat. Setiap akun berjalan dalam sesi " +
                "terisolasi dan tersimpan secara lokal di " +
                "perangkat Anda."
        }
    val aboutMadeByLabel: String = if (english) "Developer" else "Pengembang"
    // v1.5.27: the value is just "Xsrazy" in both languages
    // (owner's v1.5.20 correction file, section 6), so it no
    // longer doubles with the Developer label or the tagline.
    val aboutMadeByValue: String = "Xsrazy"
    val aboutTagline: String =
        if (english) "Built for limitless productivity"
        else "Dirancang untuk produktivitas tanpa batas"

    /** FAQ page items (v1.5.17; wording replaced with the
     *  owner's own copy in v1.5.18 and again in v1.5.19,
     *  from his EN & ID info file). */
    val faqItems: List<Pair<String, String>> =
        if (english) {
            listOf(
                "How do I add an account?" to
                    "From the dashboard, tap Add Account and sign " +
                    "in to your Muse account as usual.",
                "Why isn't my account quota showing up?" to
                    "Open the account from the dashboard, then tap " +
                    "Check Quota on that account's screen.",
                "Is my data sent to MuseSpace servers?" to
                    "No. MuseSpace has no servers. All your " +
                    "accounts, sessions, and settings stay stored " +
                    "locally on your device.",
                "How do I move my accounts to another device?" to
                    "Use Account Backup to export your data from " +
                    "your old device and import it on the new one. " +
                    "For security, login sessions aren't " +
                    "transferred, so you'll need to sign in again.",
                "Is MuseSpace an official app?" to
                    "MuseSpace is an independent companion app " +
                    "built by Xsrazy. All Muse accounts and " +
                    "services remain the property of Muse's provider.",
            )
        } else {
            listOf(
                "Bagaimana cara menambahkan akun?" to
                    "Buka dashboard, ketuk tombol Tambah Akun, lalu " +
                    "masuk ke akun Muse seperti biasa.",
                "Mengapa kuota akun belum terbaca?" to
                    "Buka akun terkait dari dashboard, lalu ketuk " +
                    "tombol Cek Kuota pada layar akun tersebut.",
                "Apakah data saya dikirim ke server MuseSpace?" to
                    "Tidak. MuseSpace beroperasi tanpa server. " +
                    "Seluruh akun, sesi, dan pengaturan tersimpan " +
                    "secara lokal di perangkat Anda.",
                "Bagaimana cara memindahkan akun ke perangkat lain?" to
                    "Gunakan fitur Cadangan Akun. Ekspor file dari " +
                    "perangkat lama, lalu impor di perangkat baru. " +
                    "Demi keamanan, sesi masuk tidak ikut tersimpan " +
                    "sehingga Anda perlu masuk ulang.",
                "Apakah MuseSpace merupakan aplikasi resmi?" to
                    "MuseSpace adalah aplikasi pendamping independen " +
                    "buatan Xsrazy. Seluruh akun dan layanan Muse " +
                    "di dalamnya tetap sepenuhnya milik penyedia Muse.",
            )
        }

    /** Help page topics (v1.5.17; wording replaced with the
     *  owner's own copy in v1.5.18 and again in v1.5.19,
     *  from his EN & ID info file): icon key, title, body. */
    val helpItems: List<Triple<String, String, String>> =
        if (english) {
            listOf(
                Triple(
                    "plus", "Adding an Account",
                    "Tap the Add Account button at the bottom, " +
                        "enter a name, and sign in to your Muse " +
                        "account on the screen that opens.",
                ),
                Triple(
                    "switch", "Switching Accounts",
                    "Tap any account card on the dashboard, or " +
                        "use the Switch button on the bottom " +
                        "navigation bar.",
                ),
                Triple(
                    "manage", "Managing Accounts",
                    "Press and hold an account card to pin it, " +
                        "put it to sleep, change its photo, rename " +
                        "it, or delete it.",
                ),
                Triple(
                    "moon", "Sleep Mode",
                    "Sleeping accounts use less battery while " +
                        "still notifying you of new replies. Tap " +
                        "any sleeping account to wake it up.",
                ),
                Triple(
                    "phone", "Moving to Another Device",
                    "Select Export under Account Backup, then " +
                        "import that file on your new device. For " +
                        "security, you'll need to sign in to each " +
                        "account again.",
                ),
            )
        } else {
            listOf(
                Triple(
                    "plus", "Menambahkan Akun",
                    "Ketuk tombol Tambah Akun di bagian bawah, " +
                        "masukkan nama akun, lalu masuk ke akun " +
                        "Muse pada layar yang terbuka.",
                ),
                Triple(
                    "switch", "Berpindah Akun",
                    "Ketuk langsung kartu akun di dashboard, atau " +
                        "gunakan tombol Ganti pada bilah navigasi bawah.",
                ),
                Triple(
                    "manage", "Mengelola Akun",
                    "Tekan dan tahan kartu akun untuk menyematkan, " +
                        "mengaktifkan mode tidur, mengubah foto, " +
                        "mengganti nama, atau menghapus akun.",
                ),
                Triple(
                    "moon", "Mode Tidur",
                    "Akun dalam mode tidur menghemat penggunaan " +
                        "baterai namun tetap mengirim notifikasi " +
                        "saat ada balasan baru. Ketuk kartu akun " +
                        "kapan saja untuk mengaktifkannya kembali.",
                ),
                Triple(
                    "phone", "Pindah Perangkat",
                    "Pilih Ekspor pada menu Cadangan Akun, lalu " +
                        "Impor file tersebut di perangkat baru. " +
                        "Setiap akun tetap perlu masuk ulang demi " +
                        "keamanan sesi.",
                ),
            )
        }

    /** Privacy Policy sections (v1.5.17; wording replaced
     *  with the owner's own copy in v1.5.18 and again in
     *  v1.5.19, from his EN & ID info file): heading to body. */
    val privacySections: List<Pair<String, String>> =
        if (english) {
            listOf(
                "No Data Collection" to
                    "MuseSpace does not collect, transmit, or sell " +
                    "your personal data. The app runs entirely on " +
                    "your device with no external servers.",
                "Stored on Your Device" to
                    "Your accounts, login sessions, dashboard " +
                    "profile photos, and preferences are stored " +
                    "locally on this device.",
                "Inside Muse" to
                    "When you open an account, MuseSpace loads " +
                    "the Muse website via WebView. Any data you " +
                    "enter there is processed by Muse's provider " +
                    "under their privacy policy.",
                "Notifications & Backups" to
                    "Reply notifications are processed locally on " +
                    "your device. Exported backup files are saved " +
                    "to your storage and remain your responsibility.",
                "Delete Anytime" to
                    "Use Delete All Data in Settings to permanently " +
                    "erase all local MuseSpace data from your device.",
            )
        } else {
            listOf(
                "Tanpa Pengumpulan Data" to
                    "MuseSpace tidak mengumpulkan, mengirim, atau " +
                    "menjual data pribadi Anda. Aplikasi ini " +
                    "beroperasi sepenuhnya secara lokal tanpa server.",
                "Tersimpan di Perangkat Anda" to
                    "Akun, sesi masuk, foto profil dashboard, dan " +
                    "pengaturan tersimpan secara lokal di " +
                    "perangkat ini.",
                "Di Dalam Muse" to
                    "Saat Anda membuka akun, aplikasi menampilkan " +
                    "situs Muse melalui WebView. Data yang Anda " +
                    "masukkan di dalamnya diproses oleh penyedia " +
                    "Muse sesuai kebijakan privasi mereka.",
                "Notifikasi dan Cadangan" to
                    "Notifikasi balasan selesai diproses secara " +
                    "lokal di perangkat Anda. File cadangan yang " +
                    "diekspor tersimpan di penyimpanan perangkat " +
                    "dan menjadi tanggung jawab Anda.",
                "Hapus Kapan Saja" to
                    "Menu Hapus Semua Data menghapus seluruh data " +
                    "lokal MuseSpace secara permanen dari " +
                    "perangkat Anda.",
            )
        }

    /** Terms of Service sections (v1.5.17; wording replaced
     *  with the owner's own copy in v1.5.18 and again in
     *  v1.5.19, from his EN & ID info file): heading to body. */
    val termsSections: List<Pair<String, String>> =
        if (english) {
            listOf(
                "Provided \"As Is\"" to
                    "MuseSpace is provided as is, without " +
                    "warranties of any kind.",
                "Your Account, Your Responsibility" to
                    "You are responsible for the accounts you add " +
                    "and for using them in accordance with Muse's " +
                    "terms of service.",
                "Lawful Use" to
                    "Do not use this app to violate any laws or " +
                    "third-party terms of service.",
                "Changes" to
                    "Features and terms may change over time. By " +
                    "continuing to use MuseSpace, you agree to " +
                    "these terms.",
            )
        } else {
            listOf(
                "Disediakan Apa Adanya" to
                    "MuseSpace disediakan sebagaimana adanya, " +
                    "tanpa jaminan dalam bentuk apa pun.",
                "Tanggung Jawab Akun" to
                    "Anda bertanggung jawab penuh atas akun yang " +
                    "ditambahkan serta penggunaannya sesuai syarat " +
                    "dari penyedia Muse.",
                "Penggunaan yang Sah" to
                    "Jangan menggunakan aplikasi ini untuk " +
                    "melanggar hukum atau syarat layanan pihak lain.",
                "Perubahan Ketentuan" to
                    "Fitur dan ketentuan dapat berubah " +
                    "sewaktu-waktu. Dengan terus menggunakan " +
                    "MuseSpace, Anda menyetujui syarat ini.",
            )
        }

    /** Footer under the Privacy Policy and Terms of Service
     *  pages (v1.5.18, the owner's legal pages carry the date
     *  they were last updated; the wording is his info
     *  file's, refreshed in v1.5.19). */
    val legalUpdatedFooter: String =
        if (english) "Last updated: Dec 6, 2026"
        else "Terakhir diperbarui: 6 Des 2026"

    /** Open Source page (v1.5.17, option C): the intro line
     *  and the three licence rows, name to licence. The
     *  copyright line is the page footer, not a row. The
     *  wording is the owner's info file's (v1.5.19). */
    val openSourceIntro: String =
        if (english) {
            "MuseSpace is open-source software. Its source " +
                "code is available to inspect, modify, and " +
                "redistribute under the licenses below."
        } else {
            "MuseSpace adalah perangkat lunak sumber terbuka. " +
                "Kode sumbernya tersedia untuk dipelajari, " +
                "diubah, dan dibagikan kembali sesuai lisensi " +
                "di bawah ini."
        }
    val openSourceRows: List<Pair<String, String>> = listOf(
        "MuseSpace" to "Apache License 2.0",
        "Kotlin and AndroidX" to "Apache License 2.0",
        // v1.5.27: just "Manrope" (owner's v1.5.20 correction
        // file, section 6), so "font" is not doubled with the
        // SIL Open Font License below it.
        "Manrope" to "SIL Open Font License 1.1",
    )
    val openSourceFooter: String = "© 2026 Xsrazy"
    val changelogLatestTag: String = "LATEST"

    // ------------------------------------------------- v1.5.17 dashboard
    /** Session-ended banner on the account card (v1.5.17). */
    val sessionDeadTitle: String =
        if (english) "Sign-in needed" else "Perlu masuk ulang"
    val sessionDeadTag: String =
        if (english) "Session ended" else "Sesi berakhir"
    val sessionDeadHint: String =
        if (english) "Tap this card to open the account."
        else "Ketuk kartu ini untuk membuka akun."

    /** Bulk selection mode (v1.5.17). */
    val selectLabel: String = if (english) "Select" else "Pilih"
    fun selectedCount(count: Int): String =
        if (english) "$count selected" else "$count dipilih"
    val selectAllLabel: String = if (english) "Select all" else "Pilih semua"
    val bulkPinLabel: String = "Pin"
    val bulkSleepLabel: String = if (english) "Sleep" else "Tidur"
    fun bulkDeleteTitle(count: Int): String =
        if (english) "Delete $count accounts?"
        else "Hapus $count akun?"
    val bulkDeleteMessage: String =
        if (english) {
            "The selected accounts will be removed from the list " +
                "and their sign-in sessions cleared. This can't " +
                "be undone."
        } else {
            "Akun yang dipilih akan dihapus dari daftar dan sesi " +
                "masuknya dibersihkan. Tindakan ini tidak dapat " +
                "dibatalkan."
        }
    fun toastBulkDeleted(count: Int): String =
        if (english) "$count accounts deleted" else "$count akun dihapus"

    /** Account labels (v1.5.17). */
    val labelMenuLabel: String = "Label"
    val labelDialogTitle: String =
        if (english) "Account label" else "Label akun"
    val labelNewLabel: String =
        if (english) "New label…" else "Label baru…"
    val labelRemoveLabel: String =
        if (english) "Remove label" else "Hapus label"
    val labelNameHint: String =
        if (english) "Label name, e.g. Main" else "Nama label, mis. Utama"
    val labelAllLabels: String =
        if (english) "All labels" else "Semua label"
    val labelRenameLabel: String =
        if (english) "Rename" else "Ubah nama"
    val labelDeleteLabel: String =
        if (english) "Delete label" else "Hapus label"
    val labelNameTaken: String =
        if (english) "Label name already in use" else "Nama label sudah dipakai"
    val labelDeleteConfirm: String =
        if (english) "Delete label \"{label}\"? Accounts using this label will have no label."
        else "Hapus label \"{label}\"? Akun yang memakai label ini jadi tanpa label."
    val chipNewLabel: String = "+ Label"

    /** Per-account lock (v1.5.17). */
    val lockAccountLabel: String =
        if (english) "Lock account" else "Kunci akun"
    val unlockAccountLabel: String =
        if (english) "Unlock account" else "Buka kunci akun"
    val accountLockedChip: String =
        if (english) "ACCOUNT LOCKED" else "AKUN TERKUNCI"
    val accountLockText: String =
        if (english) {
            "Use your device's screen lock (fingerprint, face, " +
                "or PIN) to open this account."
        } else {
            "Gunakan kunci layar perangkat Anda (sidik jari, wajah, " +
                "atau PIN) untuk membuka akun ini."
        }

    /** Privacy mode chip under the dashboard header (v1.5.17). */
    val privacyModeChip: String =
        if (english) "PRIVACY MODE ON" else "MODE PRIVASI AKTIF"

    /** Accent colour on the Theme page (v1.5.17). */
    val accentTitle: String =
        if (english) "Accent color" else "Warna aksen"
    fun accentSelected(name: String): String =
        if (english) "Selected: $name. The whole app follows this color."
        else "Terpilih: $name. Seluruh aplikasi akan mengikuti warna ini."
    fun accentName(key: String): String = when (key) {
        SettingsPrefs.ACCENT_PURPLE -> if (english) "Purple" else "Ungu"
        SettingsPrefs.ACCENT_GREEN -> if (english) "Green" else "Hijau"
        SettingsPrefs.ACCENT_ORANGE -> if (english) "Orange" else "Oranye"
        SettingsPrefs.ACCENT_RED -> if (english) "Red" else "Merah"
        SettingsPrefs.ACCENT_PINK -> "Pink"
        SettingsPrefs.ACCENT_CYAN -> "Cyan"
        SettingsPrefs.ACCENT_YELLOW -> if (english) "Yellow" else "Kuning"
        SettingsPrefs.ACCENT_INDIGO -> "Indigo"
        SettingsPrefs.ACCENT_TEAL -> "Teal"
        SettingsPrefs.ACCENT_CUSTOM -> if (english) "Custom" else "Kustom"
        else -> if (english) "Blue" else "Biru"
    }

    /** The custom colour row and picker of the Theme page
     *  (v1.5.18; the picker is RGB sliders since v1.5.19). */
    val customColorTitle: String =
        if (english) "Custom color" else "Warna kustom"
    val customColorSub: String =
        if (english) "Pick your own color with RGB sliders"
        else "Pilih warna sendiri dengan slider RGB"
    val pickColorTitle: String =
        if (english) "Choose a color" else "Pilih warna"
    val applyLabel: String = if (english) "Apply" else "Terapkan"
    val previewLabel: String = if (english) "PREVIEW" else "PRATINJAU"
    /** Raw reset-date sample for the Theme page preview card,
     *  in this language's stored shape; the card renders it
     *  through the usual reset line. */
    val previewResetRaw: String = if (english) "Dec 12" else "12 Des"

    /** Merge import page (v1.5.17). */
    val importTitle: String =
        if (english) "Import Accounts" else "Impor Akun"
    fun importSummary(count: Int): String =
        if (english) {
            "This backup file holds $count accounts. How do you " +
                "want to import them?"
        } else {
            "File cadangan ini berisi $count akun. Bagaimana Anda " +
                "ingin mengimpornya?"
        }
    val mergeOptionTitle: String = if (english) "Merge" else "Gabungkan"
    val mergeOptionDesc: String =
        if (english) {
            "Accounts from the file are added. Accounts already " +
                "on this device are skipped, never overwritten."
        } else {
            "Akun dari file akan ditambahkan. Akun yang sudah ada " +
                "di perangkat ini dilewati dan tidak ditimpa."
        }
    val replaceOptionTitle: String =
        if (english) "Replace all" else "Ganti semua"
    val replaceOptionDesc: String =
        if (english) {
            "Every account currently on this device is deleted " +
                "first, then replaced with the file's contents."
        } else {
            "Semua akun yang ada saat ini akan dihapus terlebih " +
                "dahulu, lalu diganti dengan isi file."
        }
    fun mergePreview(added: Int, skipped: Int): String =
        if (english) {
            "Merge result: $added accounts added, $skipped " +
                "skipped because already here."
        } else {
            "Hasil gabung: $added akun ditambahkan, $skipped " +
                "dilewati karena sudah ada."
        }
    fun replacePreview(count: Int, current: Int): String =
        if (english) {
            "Replace result: $count accounts from the file " +
                "replace the $current accounts currently on this device."
        } else {
            "Hasil ganti: $count akun dari file menggantikan " +
                "$current akun yang ada di perangkat ini."
        }
    fun mergeDone(added: Int, skipped: Int): String =
        if (english) {
            "Done: $added accounts added, $skipped skipped."
        } else {
            "Selesai: $added akun ditambahkan, $skipped dilewati."
        }
    val importButtonLabel: String = if (english) "Import" else "Impor"
    val doneLabel: String = if (english) "Done" else "Selesai"

    /** First-open guide (v1.5.17; copy replaced with the
     *  owner's EN & ID onboarding file in v1.5.19, word for
     *  word in both languages, English primary). */
    val ob1Title: String =
        if (english) "Manage Unlimited\nAccounts"
        else "Kelola Banyak Akun\nTanpa Batas"
    val ob1Body: String =
        if (english) {
            "Switch between Muse accounts in a single tap. " +
                "Each account's data and session stay " +
                "automatically isolated."
        } else {
            "Pindah antarakun Muse dalam sekali sentuh. Data " +
                "dan sesi tiap akun tersimpan terpisah secara " +
                "otomatis."
        }
    val ob2Title: String =
        if (english) "Track Quotas\non Dashboard"
        else "Pantau Kuota\ndi Dashboard"
    val ob2Body: String =
        if (english) {
            "Check weekly limits and extra tokens for each " +
                "account instantly. Get notified when quotas " +
                "run low without opening accounts one by one."
        } else {
            "Cek limit mingguan dan token tambahan tiap akun " +
                "secara instan. Dapatkan pengingat saat kuota " +
                "menipis tanpa perlu membuka akun satu per satu."
        }
    val ob3Title: String =
        if (english) "Auto Backup,\nReady Anytime"
        else "Cadangan Otomatis\nSiap Pindah Kapan Saja"
    val ob3Body: String =
        if (english) {
            "Save your entire account list to a file manually " +
                "or on a schedule. Simply import when switching " +
                "devices, and everything is ready to use."
        } else {
            "Simpan seluruh daftar akun ke file secara manual " +
                "atau terjadwal. Cukup impor saat ganti " +
                "perangkat, semua data langsung siap digunakan."
        }
    val obNext: String = if (english) "Next" else "Lanjut"
    val obSkip: String = if (english) "Skip" else "Lewati"
    val obBack: String = if (english) "Back" else "Kembali"
    val obStart: String = if (english) "Get Started" else "Mulai"

    /** Slide 3's backup card rows (v1.5.18): the sample file
     *  line is built from the app's own weekly schedule word
     *  and the sample date, normalised per language. */
    val obBackupFileName: String = "musespace-backup.json"
    val obBackupFileSub: String =
        if (english) "Weekly · Dec 6, 2026" else "Mingguan · 6 Des 2026"
    val obAutoBackupRow: String =
        if (english) "Auto backup" else "Cadangan otomatis"
    fun obAccountsSaved(count: Int): String =
        if (english) "$count saved accounts" else "$count akun tersimpan"
    val obImportFromFile: String =
        if (english) "Import from file" else "Impor dari file"
    /** Raw reset-date sample for the slide 2 example card, in
     *  this language's stored shape. */
    val obResetRaw: String = if (english) "Dec 9" else "9 Des"

    // ------------------------------------------------------ update check
    /** Slim banner on the dashboard when a newer release exists
     *  (v1.5.7). [version] is the display form, e.g. "1.5.8". */
    fun updateBannerText(version: String): String =
        if (english) "MuseSpace $version is available"
        else "MuseSpace $version tersedia"
    /** Banner button opening the release page. Same in both. */
    val updateButtonLabel: String = "Update"
    /** Settings bar opening the app update history page. The
     *  name is the same word in both languages. Since v1.5.7 the
     *  page shows the version history; before that it showed the
     *  last quota check record (kept in [lastCheckTitle] and the
     *  diag labels below for the session screen's own use). */
    val changelogTitle: String = "Changelog"
    /**
     * The app update history shown by the Changelog bar (v1.5.7):
     * every release, newest first, with its date and a few short
     * public notes. Public wording only - no internal incidents,
     * no process notes.
     */
    val changelogBody: String =
        if (english) {
                                "v1.6.0 (Dec 28, 2026)\n" +
                "- Backup With Sessions: Tick Include sessions when exporting and the same backup file carries every account sign-in, always encrypted with the backup password. Importing it on another phone signs the accounts in right away. Backups without the tick stay accounts only, and older backups still import.\n" +
                "- Edit Name and Email: Edit name and Edit email on the account card change the name and email shown in the app, so an email changed on the Meta account can be matched here without signing in again.\n" +
                "- Token Usage Summary: This week and this month now show the measured token drop recorded by the app so far, with its percentage, instead of a dash when a real drop has already been measured.\n" +
                "- Account Summary: Soft category icons above large centered numbers, so Accounts, Active, Off and Sleeping line up evenly with no dot pushing the figures aside.\n" +
                "- New MuseSpace Interface: A new app shell with four tabs: Dashboard, Accounts, Backup and Settings, plus a notification list from the bell. Everything shown comes from your real accounts and data on this phone.\n" +
                "- Dashboard: Total token, account status counts and token usage history from real readings. Figures that have not been read yet are shown as a dash, never guessed.\n" +
                "- Accounts: Up to 1000 accounts, each in its own isolated session. Add, rename, pin, put to sleep, label and delete accounts, with per-account notifications for new replies, quota and resets.\n" +
                "- Backup and Restore: Export accounts, labels, profile photos and settings to a file, optionally locked with a password. Import replaces the data on this phone with the backup contents. Sessions only ride along when Include sessions is ticked; a separate encrypted session file from older versions can still be imported.\n" +
                "- App Lock: Optional PIN lock with limited attempts. The PIN never leaves this phone and is never part of a backup.\n" +
                "- Delete All Data: Typing HAPUS removes local accounts, sessions, token history, notifications, settings and the app lock from this phone. Backup files outside the app and your Muse accounts on the server stay untouched.\n" +
                "- Notifications: New replies, quota warnings, quota resets, sign-in reminders and backup reminders, with per-account and per-category switches, sound and vibration choices, quiet hours and a test notification.\n" +
                "- Language: Pick English, Indonesian, or follow the phone language. The choice is saved and applied across the app.\n" +
                "- New Package: MuseSpace now uses tech.musespace.app, so it installs as a new app and local accounts do not carry over automatically. Import a backup to bring accounts back.\n\n" +
"v1.5.36 (Dec 11, 2026)\n" +
                "- Session Export Reminder: MuseSpace now reminds you to refresh the session file once it is older than the interval you pick, so an old export never quietly goes stale. The password stays the same.\n" +
                "- Reset Reminders: Tap the bell on any account card and MuseSpace tells you the moment that account's weekly limit resets. Only the accounts you mark ever notify.\n" +
                "- Scrollable Dialogs: Dialogs with long content can now be scrolled, so nothing is cut off on short screens. The Import sign-in sessions button in the Account Backup dialog is reachable again.\n" +
                "- Reliable Session Export: Exporting sessions now waits for each account's sign-in to finish loading before reading it, and retries any account it could not read, so a signed-in account is no longer reported as signed out.\n\n" +
                "v1.5.35 (Dec 11, 2026)\n" +
                "- Encrypted Session Backup: Your sign-in sessions can now be exported to a separate password-locked file, so a new device signs in without typing every password again. The regular backup still never carries sessions.\n" +
                "- Named Skips: Export and import results name the accounts that were skipped or need a manual sign-in, instead of showing a bare count.\n" +
                "- Verified After Import: Every restored session is checked right after import, so the result tells you which ones are actually still signed in.\n\n" +
                "v1.5.34 (Dec 11, 2026)\n" +
                "- Last Opened Badge: Every account card now shows when it was last opened, and the card you opened most recently stands out with an accent frame, so you can jump straight back to it.\n\n" +
                "v1.5.33 (Dec 9, 2026)\n" +
                "- Fresh Sessions: Deleting an account card now fully closes its old session, so a new card in its place never shows the deleted account's name. Opening a card always loads a fresh Muse home page.\n" +
                "- Stay Signed In: Signed-in accounts stay signed in when you reopen them; only the page is reloaded, never your login.\n\n" +
                "v1.5.32 (Dec 9, 2026)\n" +
                "- Pinned Header: The MuseSpace header now stays at the top while you scroll the dashboard, so the logo and settings are always in reach.\n" +
                "- Same-Size Token Pills: The extra-tokens pill on account cards now has one fixed width, so every card's pill measures exactly the same. The Checking pill is unchanged.\n\n" +
                "v1.5.31 (Dec 9, 2026)\n" +
                "- Faster Quota Checks: The quota is now read straight over HTTPS with your session's own sign-in, so it works even when the page itself is slow to load.\n" +
                "- No More Check Quota Button: The Check quota button is gone from the account screen; your quota is detected automatically once you are signed in.\n" +
                "- Clearer Failure Details: When a check fails, the diagnostic now records the exact HTTP status, so the reason is no longer a guess.\n\n" +
                "v1.5.30 (Dec 9, 2026)\n" +
                "- Auto Backup Off: Android Auto Backup is now off, so your accounts no longer come back on their own after you clear the app data or reinstall.\n" +
                "- Backup File in Downloads: The automatic backup file now goes to your Downloads folder as musespace-autobackup.json, so you can find it with any file manager.\n" +
                "- Quota Check Fixed: Check quota now finds the subscription action the way the site actually serves it, so the reading works again after the site's updates.\n\n" +
                "v1.5.29 (Dec 9, 2026)\n" +
                "- Fresh Installs Start in English: A first-time install now opens in English; existing installs keep the language they already use.\n" +
                "- Matching Reset Lines: The reset line on the welcome-screen example card and on the dashboard card now uses the same size, so the two look identical.\n\n" +
                "v1.5.28 (Dec 8, 2026)\n" +
                "- Dummy Accounts Removed: The sample accounts are gone for good; only accounts you actually signed in to stay.\n" +
                "- Fingerprint Icon Fixed: The fingerprint icon on the Unlock button now sits next to the text instead of at the far-left edge.\n\n" +
                "v1.5.27 (Dec 8, 2026)\n" +
                "- Aligned Backup Card: The example card on the third welcome screen now sits at the same height as the second screen's card.\n" +
                "- Simpler Text Size: The Text Size setting is gone; all text now stays at the Small size.\n" +
                "- Readable Reset Lines: The Indonesian reset line stays at its current size, and the English line is a little larger now, so both fit beside the token pill.\n" +
                "- Clearer Fingerprint Icon: The Unlock button now uses the official Material fingerprint icon, bigger and easier to read.\n" +
                "- Accent Session Buttons: The Dashboard and Check Quota buttons on the account screen now follow the accent color you picked.\n" +
                "- Clearer Wording: The Developer line now reads Xsrazy, the font credit reads Manrope, and one changelog note is reworded.\n\n" +
                "v1.5.26 (Dec 8, 2026)\n" +
                "- Headlines That Fit: The title and description boxes on the welcome screens now size themselves to the real text, so nothing is ever cut off on a narrow screen or with Large text. On a 411dp phone they stay exactly the same size as before.\n" +
                "- Readable Status Bar Icons: In light mode the status bar icons are now dark on the dashboard, Settings, info pages, import, and account screens too, so the time, signal, and battery stay readable.\n" +
                "- Clear All Data Wipes Everything: Clear All Data in Settings now also removes saved labels and the automatic backup file.\n" +
                "- Invalid Reset Dates Rejected: A weekly reset date that is not a real date is now rejected; the card shows Invalid instead of an impossible date.\n" +
                "- Broken Imports Fail Fast: A backup file whose account list is not a real list now fails with an error instead of opening an empty import screen.\n" +
                "- Reset Dates Stay Readable: Reset dates on account cards always use the short month form, and the Indonesian reset line is smaller so the token pill no longer cuts it off.\n\n" +
                "v1.5.25 (Dec 8, 2026)\n" +
                "- Headlines in Full: The title box on the welcome screens is taller now, and it grows with the Large text size, so two-line headlines show in full on a 411dp screen.\n" +
                "- Descriptions in Full: The description box is taller too and also grows with the Large text size, so three lines now fit on a 411dp screen.\n" +
                "- Readable Status Bar Icons: In light mode the status bar icons on the welcome screens turn dark, so the time, signal, and battery stay readable.\n" +
                "- Titles Break Where They Read Best: The welcome screen titles now break onto a second line exactly where they read best.\n" +
                "- More Room Before the Quota Card: The example account card on the second welcome screen now sits a little lower, with more breathing space under the description.\n\n" +
                "v1.5.24 (Dec 7, 2026)\n" +
                "- Formal Lock Screen Wording: The lock screen subtitle and the per-account lock explanation now address you as Anda instead of kamu.\n" +
                "- Readable Status Bar Icons: In light mode the status bar icons turn dark, so the time, signal, and battery stay readable on the light blue background.\n" +
                "- Centred Unlock Button: The fingerprint icon and the Unlock text are now centred together as one unit.\n" +
                "- Balanced Lock Layout: The logo, title, and subtitle sit closer to the vertical centre, while the unlock button stays at the bottom.\n\n" +
                "v1.5.23 (Dec 7, 2026)\n" +
                "- Pull-to-Refresh Only on the Dashboard: Pull-to-refresh is removed from the chat view, so scrolling through chat history never reloads the page. Refresh stays available on the dashboard.\n\n" +
                "v1.5.22 (Dec 7, 2026)\n" +
                "- Theme Selection Mark: The selected theme mode on the Theme page now shows the same filled blue circle with a white check as every other selection.\n" +
                "- Card Menu Icon: The Select row in the account menu now uses the same thin check icon as the other menu rows.\n" +
                "- Label Filter Dialog: The label filter now opens as a dialog, so long label names always display in full.\n" +
                "- Quota Bar Shows Extra Tokens: The bar on account cards now shows the additional-tokens used percentage, the same figure as the extra-tokens pill, falling back to the weekly percentage when an account has no extra-token data.\n" +
                "- Login Detected on Return: Coming back from an account now checks that account right away, so a fresh login shows up on its card without tapping anything.\n" +
                "- Chat History Scrolls Again: Pull-to-refresh in the chat view only works at the very top of the page, so scrolling through chat history no longer reloads the page.\n" +
                "- Plan Badge Aligned: The plan badge background now starts flush with the account name's left edge.\n\n" +
                "v1.5.21 (Dec 7, 2026)\n" +
                "- Label Filter Dropdown: Labels now live in a single dropdown filter, so the filter row stays tidy no matter how many labels you have.\n" +
                "- Rename and Delete Labels: Long-press any label to rename it or delete it. Renaming updates every account using that label.\n" +
                "- Clearer Selection Marks: The selected option in every list now shows a filled blue circle with a white check.\n\n" +
                "v1.5.20 (Dec 7, 2026)\n" +
                "- Shorter Weekly Reset Line: Weekly reset dates on account cards are now more concise and no longer cut off.\n" +
                "- Clearer Session Banner: The expired-session banner now gives clear, direct instructions without repetition.\n" +
                "- Neater Long Names: Long account names now end cleanly with \"...\" instead of cutting off abruptly.\n" +
                "- Consistent Wording: Standardized terminology, tone, and labels across the app in both English and Indonesian.\n" +
                "- Under-the-Hood Cleanup: Removed unused text resources to keep the app lean.\n\n" +
                "v1.5.19 (Dec 7, 2026)\n" +
                "- Aligned Plan Badges: Plan labels on account cards now align cleanly with the account name.\n" +
                "- Distinct Accent Colors: All 10 preset accents are now easier to tell apart, with no near-duplicate shades.\n" +
                "- Centered Color Labels: Accent color names are now neatly centered under each color circle.\n" +
                "- RGB Custom Colors: The custom color picker now uses RGB sliders for a cleaner, more modern feel.\n" +
                "- Smoother Onboarding: The final welcome screen now includes a Back button, balanced spacing, and preview cards that match your selected language.\n" +
                "- Refreshed Copy: Info pages and the changelog now feature updated wording in both English and Indonesian.\n\n" +
                "v1.5.18 (Dec 6, 2026)\n" +
                "- Refined Onboarding: Updated layout and copy across the three welcome screens, now with a Back button for smoother navigation.\n" +
                "- Refreshed Account Cards: Updated plan badges, active profile indicators, quota percentages, and token pills for a cleaner, more readable look.\n" +
                "- Custom Accent Colors: Expanded to 10 preset accent colors plus a custom color wheel, complete with a live preview of the new account card.\n" +
                "- Icons in Settings Dialogs: Added icons to the Language, Text Size, and Check for New Messages dialogs for quicker recognition.\n" +
                "- New App Lock Screen: Redesigned the lock screen with a cleaner, more modern layout.\n" +
                "- Updated Info Pages: Polished copy across About, Help, FAQ, Privacy Policy, Terms of Service, and Open Source for better clarity and consistency.\n" +
                "- Legal Update Dates: Privacy Policy and Terms of Service now display their last updated date.\n\n" +
                "v1.5.17 (Dec 6, 2026)\n" +
                "- New Info Page Layouts: About, FAQ, Changelog, Help, Privacy Policy, Terms of Service, and Open Source now use a cleaner full-card layout.\n" +
                "- Session Expired Indicator: Account cards now display a sign-in badge when a session expires.\n" +
                "- Bulk Actions: Select multiple accounts at once to pin, put to sleep, or delete them together.\n" +
                "- Account Labels: Tag accounts with custom labels and filter your dashboard by label.\n" +
                "- Merge Import: Backup imports now add new accounts without overwriting existing ones on your device.\n" +
                "- Privacy Mode: Hide quota numbers on the dashboard with a single tap on the eye icon at the top.\n" +
                "- Per-Account Lock: Protect individual accounts with device lock verification before opening.\n" +
                "- Accent Colors: Choose from blue, purple, green, orange, or red accents across the entire app.\n" +
                "- Quick Onboarding: Added a three-step welcome guide when opening the app for the first time.\n\n" +
                "v1.5.16 (Dec 6, 2026)\n" +
                "- Quota Alerts: Get notified automatically when weekly limits hit 80% or 100%, or when extra tokens run low. Configurable under Settings > Notifications.\n" +
                "- Auto Backup: Schedule daily or weekly automatic backups, plus a Back Up Now button for instant exports.\n\n" +
                "v1.5.15 (Dec 5, 2026)\n" +
                "- Localized Quota Info: Plan names and weekly reset dates now automatically match your selected app language (English or Indonesian).\n" +
                "- Cleaner Account Cards: Removed the last-checked timestamp under reset dates to keep cards concise.\n\n" +
                "v1.5.14 (Dec 5, 2026)\n" +
                "- Background Quota Checks: Tap the token pill on the dashboard to check an account's quota without opening it.\n" +
                "- Automatic Quota Refresh: Quotas refresh sequentially on app launch (pinned accounts first) or when pulling down to refresh the dashboard.\n" +
                "- Smarter Card Status: Cards now show when quotas were last checked and flag expired sessions directly.\n\n" +
                "v1.5.13 (Dec 5, 2026)\n" +
                "- Quota Sync Fix: Plan names and weekly reset dates now display accurately and stay in sync between accounts and the dashboard.\n" +
                "- Quota Summary in About: The About page now shows the plan name and reset date from the latest quota check.\n\n" +
                "v1.5.12 (Dec 5, 2026)\n" +
                "- Improved Data Reading: Rebuilt quota detection to read plan details and reset schedules more reliably.\n\n" +
                "v1.5.11 (Dec 5, 2026)\n" +
                "- Safer Quota Checks: Streamlined quota checks directly from the active page without redirecting your session.\n\n" +
                "v1.5.10 (Dec 5, 2026)\n" +
                "- Better Quota Reliability: Expanded detection for plan names and reset dates so they appear more consistently on account cards.\n" +
                "- Check Diagnostics: Added status details for the latest quota check in the About page.\n\n" +
                "v1.5.9 (Dec 5, 2026)\n" +
                "- Plan Data Fix: Added a fallback reader to fill in missing plan names and weekly reset dates.\n\n" +
                "v1.5.8 (Dec 5, 2026)\n" +
                "- Detailed Account Cards: Cards now display the plan name, weekly limit bar with percentage, reset date, and extra token pill.\n" +
                "- Quota Color Indicators: Weekly limit bars turn yellow at 80% and red when full.\n" +
                "- Account Sleep Mode: Sleeping accounts appear dimmed with a moon badge and can be toggled from the card menu.\n" +
                "- Smart Card Sorting: Pinned accounts stay at the top, followed by accounts with the highest weekly usage.\n" +
                "- Quick Quota Check: Tap the extra token pill on any card to check that account's quota.\n\n" +
                "v1.5.7 (Dec 5, 2026)\n" +
                "- Update Checker: The dashboard now notifies you when a newer version of MuseSpace is available, with a direct link to the release.\n" +
                "- Profile Photo Backups: Dashboard profile photos are now included in backups when moving to another device.\n" +
                "- Full Changelog: The Changelog page now lists the complete version history.\n\n" +
                "v1.5.6 (Dec 5, 2026)\n" +
                "- Redesigned Settings: Each setting now appears in a cleaner, uniform row.\n" +
                "- New Selection Dialogs: Theme, Language, Text Size, and Check for New Messages now use compact selection dialogs.\n" +
                "- New Info Pages: Added FAQ, Privacy Policy, Terms of Service, and Open Source pages.\n\n" +
                "v1.5.5 (Dec 5, 2026)\n" +
                "- Pull to Refresh: Pull down on any session screen to reload the page.\n" +
                "- Settings Polish: Standardized row layouts across the Settings page.\n" +
                "- Changelog & Credits: Added a Changelog row in Settings and updated developer credits to Xsrazy.\n\n" +
                "v1.5.4 (Dec 5, 2026)\n" +
                "- On-Demand Quota Checks: Quotas now only refresh when opening a session or tapping Check Quota.\n" +
                "- Demo Cleanup: Unused demo accounts are automatically cleaned up once.\n" +
                "- Active Story Rings: Status rings are now only shown for active accounts.\n\n" +
                "v1.5.3 (Dec 4, 2026)\n" +
                "- New Subscription Reader: Updated how account subscription data is read for better reliability.\n" +
                "- Better Diagnostics: Improved error logging to make quota issues easier to trace.\n\n" +
                "v1.5.2 (Dec 4, 2026)\n" +
                "- Quota Reader Update: Adjusted quota reading to match the latest settings structure.\n" +
                "- Last Checked Log: Added a record of the latest quota check in the About page.\n\n" +
                "v1.5.1 (Dec 4, 2026)\n" +
                "- Quota Trigger Fix: Newly signed-in accounts now have their quotas read immediately without delay.\n\n" +
                "v1.5 (Dec 4, 2026)\n" +
                "- Bilingual Support: Quota reading now works seamlessly on both English and Indonesian account pages.\n" +
                "- Separate Controls: Separated token reading from the reply notification toggle.\n\n" +
                "v1.4 (Dec 4, 2026)\n" +
                "- Visual Polish: Refined the pin icon, header logo, and heading typography.\n" +
                "- Final Card Layout: Remaining tokens are now highlighted as the primary metric on account cards.\n" +
                "- Early Usage Reader: Added initial support for reading usage data from the subscription page.\n\n" +
                "v1.3.1 (Dec 4, 2026)\n" +
                "- Crisp App Assets: Launcher icon and header logo now use original high-resolution artwork.\n\n" +
                "v1.3 (Dec 4, 2026)\n" +
                "- Smarter Search: Search now filters the story rail too, and the Favorites filter has been renamed to Pinned.\n" +
                "- Simplified Text Size: Text size options are now streamlined to Small and Large.\n" +
                "- Full English Support: Added natural, complete English translations across the entire app.\n" +
                "- Refreshed Demo Accounts: Updated names and avatars for all 100 demo accounts.\n\n" +
                "v1.2 (Dec 4, 2026)\n" +
                "- Accurate Reply Alerts: Detects new replies directly from account activity indicators without extra badges.\n" +
                "- App Lock: Added privacy blur and device lock verification.\n" +
                "- Final Visual Identity: Introduced custom dialogs and toggles, the final logo, and signature Muse blue (#0082FB).\n\n" +
                "v1.1 (Dec 4, 2026)\n" +
                "- Introducing MuseSpace: Rebranded to MuseSpace with a redesigned dashboard.\n" +
                "- Themes & Typography: Added Light, Dark, and System theme modes with the Manrope font throughout the app.\n" +
                "- Account Customization: Added gallery profile photos, long-press card menus, and a full Settings page.\n\n" +
                "v1.0 (Dec 3, 2026)\n" +
                "- Initial Release: Supports up to 100 Muse accounts, each running in its own isolated WebView session.\n" +
                "- Core Features: Full support for file uploads, downloads, and reply completion notifications."
        } else {
                                "v1.6.0 (28 Des 2026)\n" +
                "- Cadangan Bawa Sesi: Centang Sertakan sesi saat ekspor dan file cadangan yang sama ikut membawa sesi login semua akun, selalu terenkripsi password cadangan. Impor file itu ke HP lain langsung hidup. Cadangan tanpa centang tetap akun saja, dan cadangan lama tetap bisa diimpor.\n" +
                "- Edit Nama dan Email: Edit nama dan Edit email di kartu akun mengubah nama dan email yang tampil di aplikasi, jadi email yang diganti di akun Meta bisa disesuaikan di sini tanpa login ulang.\n" +
                "- Ringkasan Pemakaian Token: Minggu ini dan bulan ini kini tampil angka penurunan token terukur yang sudah tercatat aplikasi sejauh ini beserta persennya, bukan strip bila penurunan nyata sudah terukur.\n" +
                "- Ringkasan Akun: Ikon lembut per kategori di atas angka besar rata tengah, jadi Akun, Aktif, Mati dan Tidur sejajar rapi tanpa titik yang menggeser angka.\n" +
                "- Tampilan MuseSpace Baru: Tampilan utama baru dengan empat tab: Dashboard, Akun, Cadangan dan Pengaturan, plus daftar notifikasi dari lonceng. Semua yang tampil berasal dari akun dan data aslimu di HP ini.\n" +
                "- Dashboard: Total token, hitungan status akun dan riwayat pemakaian token dari bacaan asli. Angka yang belum terbaca ditampilkan sebagai strip, tidak pernah ditebak.\n" +
                "- Akun: Sampai 1000 akun, masing-masing dengan sesi terpisah. Tambah, ganti nama, sematkan, tidurkan, beri label dan hapus akun, dengan notifikasi per akun untuk balasan baru, kuota dan reset.\n" +
                "- Cadangan dan Pemulihan: Ekspor akun, label, foto profil dan pengaturan ke file, bisa dikunci kata sandi. Impor menimpa data di HP ini dengan isi cadangan. Sesi hanya ikut bila Sertakan sesi dicentang; file sesi terenkripsi terpisah dari versi lama tetap bisa diimpor.\n" +
                "- Kunci Aplikasi: Kunci PIN opsional dengan batas percobaan. PIN tidak pernah keluar dari HP ini dan tidak pernah ikut cadangan.\n" +
                "- Hapus Semua Data: Mengetik HAPUS menghapus akun lokal, sesi, riwayat token, notifikasi, pengaturan dan kunci aplikasi dari HP ini. File cadangan di luar aplikasi dan akun Muse di server tidak ikut terhapus.\n" +
                "- Notifikasi: Balasan baru, peringatan kuota, reset kuota, pengingat login dan pengingat cadangan, dengan saklar per akun dan per kategori, pilihan suara dan getar, jam tenang dan tes notifikasi.\n" +
                "- Bahasa: Pilih English, Indonesia, atau ikut bahasa HP. Pilihan tersimpan dan diterapkan di seluruh aplikasi.\n" +
                "- Package Baru: MuseSpace kini memakai tech.musespace.app, jadi terpasang sebagai app baru dan akun lokal tidak ikut otomatis. Impor cadangan untuk mengembalikan akun.\n\n" +
"v1.5.36 (11 Des 2026)\n" +
                "- Pengingat Ekspor Sesi: MuseSpace kini mengingatkan untuk memperbarui file sesi begitu sudah lebih lama dari interval yang dipilih, jadi ekspor lama tidak diam-diam basi. Kata sandinya tetap sama.\n" +
                "- Pengingat Reset: Ketuk lonceng di kartu akun mana pun dan MuseSpace memberitahu begitu limit mingguan akun itu reset. Hanya akun yang ditandai yang mengirim notifikasi.\n" +
                "- Dialog Bisa Di-scroll: Dialog yang isinya panjang kini bisa di-scroll, jadi tidak ada yang terpotong di layar pendek. Tombol Impor sesi login di dialog Account Backup terjangkau lagi.\n" +
                "- Ekspor Sesi Lebih Andal: Ekspor sesi kini menunggu login tiap akun selesai dimuat sebelum dibaca, dan mengulang akun yang tidak terbaca, jadi akun yang masih login tidak lagi dilaporkan sudah keluar.\n\n" +
                "v1.5.35 (11 Des 2026)\n" +
                "- Cadangan Sesi Terenkripsi: Sesi login kini bisa diekspor ke file terpisah yang dikunci kata sandi, jadi perangkat baru bisa langsung login tanpa mengetik kata sandi tiap akun. Cadangan biasa tetap tidak membawa sesi.\n" +
                "- Nama Akun yang Dilewati: Hasil ekspor dan impor menyebutkan nama akun yang dilewati atau perlu masuk ulang, bukan cuma angka.\n" +
                "- Diperiksa Sesudah Impor: Setiap sesi yang dipulihkan langsung diperiksa sesudah impor, jadi hasilnya memberitahu sesi mana yang benar-benar masih login.\n\n" +
                "v1.5.34 (11 Des 2026)\n" +
                "- Badge Terakhir Dibuka: Setiap kartu akun kini menampilkan kapan terakhir dibuka, dan kartu yang paling terakhir dibuka tampil menonjol dengan bingkai warna aksen, jadi bisa langsung balik ke akun itu.\n\n" +
                "v1.5.33 (9 Des 2026)\n" +
                "- Sesi Baru yang Bersih: Menghapus kartu akun kini menutup penuh sesi lamanya, jadi kartu baru di tempatnya tidak lagi menampilkan nama akun yang sudah dihapus. Membuka kartu selalu memuat halaman utama Muse yang baru.\n" +
                "- Tetap Login: Akun yang sudah login tetap login saat dibuka lagi; hanya halamannya yang dimuat ulang, bukan loginnya.\n\n" +
                "v1.5.32 (9 Des 2026)\n" +
                "- Header Nempel: Header MuseSpace kini tetap di atas saat dashboard di-scroll, jadi logo dan pengaturan selalu terjangkau.\n" +
                "- Pil Token Sama Ukuran: Pil token tambahan di kartu akun kini memakai satu lebar tetap, jadi pil di semua kartu ukurannya sama persis. Pil Checking tidak berubah.\n\n" +
                "v1.5.31 (9 Des 2026)\n" +
                "- Cek Kuota Lebih Cepat: Kuota kini dibaca langsung lewat HTTPS dengan login sesi sendiri, jadi tetap jalan walau halamannya lambat dimuat.\n" +
                "- Tanpa Tombol Cek Kuota: Tombol Cek kuota di layar akun sudah dihapus; kuota terdeteksi otomatis begitu sudah login.\n" +
                "- Detail Gagal Lebih Jelas: Kalau cek gagal, diagnostik kini mencatat kode HTTP pastinya, jadi penyebabnya tidak lagi ditebak.\n\n" +
                "v1.5.30 (9 Des 2026)\n" +
                "- Cadangan Otomatis Mati: Cadangan Otomatis Android kini dimatikan, jadi akun tidak balik sendiri setelah hapus data atau instal ulang.\n" +
                "- File Cadangan di Downloads: File cadangan otomatis kini masuk ke folder Downloads sebagai musespace-autobackup.json, jadi bisa ditemukan lewat file manager apa pun.\n" +
                "- Cek Kuota Diperbaiki: Cek kuota kini menemukan aksi langganan seperti yang disajikan situs, jadi pembacaan kuota jalan lagi sesudah situs diperbarui.\n\n" +
                "v1.5.29 (9 Des 2026)\n" +
                "- Instal Baru Berbahasa Inggris: Instal pertama kali kini dibuka dalam bahasa Inggris; instal yang sudah ada tetap memakai bahasa yang sudah dipilih.\n" +
                "- Baris Reset yang Sama: Baris reset di kartu contoh layar perkenalan dan di kartu dashboard kini memakai ukuran yang sama, jadi keduanya terlihat sama persis.\n\n" +
                "v1.5.28 (8 Des 2026)\n" +
                "- Akun Dummy Dihapus: Akun contoh sudah hilang selamanya; hanya akun yang benar-benar pernah login yang bertahan.\n" +
                "- Ikon Sidik Jari Diperbaiki: Ikon sidik jari di tombol Buka kunci kini menempel di kiri teks, bukan lagi di ujung kiri tombol.\n\n" +
                "v1.5.27 (8 Des 2026)\n" +
                "- Kartu Cadangan Sejajar: Kartu contoh di layar perkenalan ketiga kini sejajar tingginya dengan kartu di layar kedua.\n" +
                "- Ukuran Teks Lebih Sederhana: Pengaturan Ukuran Teks dihapus; semua teks kini tetap di ukuran Kecil.\n" +
                "- Baris Reset Tetap Terbaca: Baris reset bahasa Indonesia tetap di ukuran sekarang, dan baris bahasa Inggris sedikit lebih besar, jadi keduanya muat di samping pil token.\n" +
                "- Ikon Sidik Jari Lebih Jelas: Tombol Buka kunci kini memakai ikon sidik jari resmi Material, lebih besar dan lebih mudah dibaca.\n" +
                "- Tombol Sesi Mengikuti Aksen: Tombol Dashboard dan Cek Kuota di layar akun kini mengikuti warna aksen yang dipilih.\n" +
                "- Teks Lebih Jelas: Baris Pengembang kini tertulis Xsrazy, kredit font tertulis Manrope, dan satu catatan changelog ditulis ulang.\n\n" +
                "v1.5.26 (8 Des 2026)\n" +
                "- Kotak Judul yang Menyesuaikan: Kotak judul dan deskripsi di halaman pembuka kini menyesuaikan ukuran dengan teks aslinya, jadi tidak ada lagi teks yang terpotong di layar sempit atau dengan ukuran teks Besar. Di HP 411dp ukurannya tetap sama seperti sebelumnya.\n" +
                "- Ikon Status Bar yang Terbaca: Dalam mode terang, ikon status bar kini berwarna gelap di dashboard, Pengaturan, halaman info, impor, dan layar akun, jadi jam, sinyal, dan baterai tetap terbaca.\n" +
                "- Hapus Semua Data Benar-Benar Bersih: Menu Hapus Semua Data di Pengaturan kini juga menghapus label tersimpan dan file cadangan otomatis.\n" +
                "- Tanggal Reset Tidak Valid Ditolak: Tanggal reset mingguan yang bukan tanggal asli kini ditolak; kartu menampilkan Tidak valid, bukan tanggal yang mustahil.\n" +
                "- File Impor Rusak Langsung Gagal: File cadangan yang daftar akunnya bukan daftar asli kini langsung gagal dengan pesan kesalahan, bukan membuka layar impor kosong.\n" +
                "- Tanggal Reset Tetap Terbaca: Tanggal reset di kartu akun selalu memakai nama bulan yang pendek, dan baris reset bahasa Indonesia kini lebih kecil sehingga pil token tidak lagi memotongnya.\n\n" +
                "v1.5.25 (8 Des 2026)\n" +
                "- Judul Tampil Utuh: Kotak judul di layar perkenalan kini lebih tinggi, dan ikut membesar saat ukuran teks Besar, jadi judul dua baris tampil utuh di layar 411dp.\n" +
                "- Deskripsi Tampil Utuh: Kotak deskripsi juga lebih tinggi dan ikut membesar saat ukuran teks Besar, jadi tiga baris kini muat di layar 411dp.\n" +
                "- Ikon Status Bar Terbaca: Di mode terang ikon status bar di layar perkenalan berubah gelap, agar jam, sinyal, dan baterai tetap terbaca.\n" +
                "- Judul Terpotong di Tempat yang Pas: Judul layar perkenalan kini pindah ke baris kedua tepat di tempat yang paling enak dibaca.\n" +
                "- Jarak Kartu Kuota Lebih Lega: Kartu contoh akun di layar perkenalan kedua kini sedikit lebih turun, dengan ruang yang lebih lega di bawah deskripsi.\n\n" +
                "v1.5.24 (7 Des 2026)\n" +
                "- Sapaan Formal di Layar Kunci: Subjudul layar kunci dan penjelasan kunci per akun kini memakai Anda, bukan kamu.\n" +
                "- Ikon Status Bar Terbaca: Di mode terang ikon status bar berubah gelap, agar jam, sinyal, dan baterai tetap terbaca di latar biru muda.\n" +
                "- Tombol Buka Kunci Rata Tengah: Ikon sidik jari dan teks Buka kunci kini rata tengah sebagai satu kesatuan.\n" +
                "- Tata Letak Layar Kunci Seimbang: Logo, judul, dan subjudul kini lebih ke tengah vertikal, sementara tombol tetap di bawah.\n\n" +
                "v1.5.23 (7 Des 2026)\n" +
                "- Tarik untuk Refresh Hanya di Dashboard: Tarik untuk refresh dihapus dari tampilan chat, jadi menggulir histori chat tidak akan pernah memuat ulang halaman. Refresh tetap tersedia di dashboard.\n\n" +
                "v1.5.22 (7 Des 2026)\n" +
                "- Penanda Pilihan Tema: Mode tema yang dipilih di halaman Tema kini memakai lingkaran biru berisi dengan centang putih, sama seperti pilihan lainnya.\n" +
                "- Ikon Pilih di Menu Kartu: Baris Pilih di menu kartu kini memakai ikon centang tipis yang sama dengan baris menu lainnya.\n" +
                "- Filter Label Jadi Dialog: Filter label kini terbuka sebagai dialog, jadi nama label yang panjang selalu tampil utuh.\n" +
                "- Bar Kuota Menampilkan Token Tambahan: Bar pada kartu akun kini menampilkan persentase token tambahan yang terpakai, sama seperti pil token tambahan, dan kembali ke persentase mingguan bila akun tidak punya data token tambahan.\n" +
                "- Login Terdeteksi Saat Kembali: Kembali dari sebuah akun kini langsung mengecek akun itu, jadi login baru langsung tampil di kartunya tanpa menekan apa pun.\n" +
                "- Histori Chat Bisa Di-scroll Lagi: Tarik untuk refresh di tampilan chat hanya aktif saat halaman sudah di posisi paling atas, jadi menggulir histori chat tidak lagi memuat ulang halaman.\n" +
                "- Lencana Paket Sejajar: Latar lencana paket kini mulai sejajar dengan tepi kiri nama akun.\n\n" +
                "v1.5.21 (7 Des 2026)\n" +
                "- Filter Label Dropdown: Label kini tersedia dalam satu filter dropdown, jadi baris filter tetap rapi walau label makin banyak.\n" +
                "- Ubah Nama dan Hapus Label: Tekan lama label mana pun untuk mengubah namanya atau menghapusnya. Mengubah nama akan memperbarui semua akun yang memakai label itu.\n" +
                "- Penanda Pilihan Lebih Jelas: Pilihan yang aktif di semua daftar kini menampilkan lingkaran biru berisi dengan centang putih.\n\n" +
                "v1.5.20 (7 Des 2026)\n" +
                "- Baris Reset Lebih Singkat: Baris reset mingguan pada kartu akun kini lebih ringkas dan tidak lagi terpotong.\n" +
                "- Banner Sesi Lebih Jelas: Banner sesi berakhir kini menyampaikan arahan secara langsung tanpa pengulangan.\n" +
                "- Tampilan Nama Panjang Lebih Rapi: Nama akun yang panjang kini diakhiri \"...\" alih-alih terpotong mendadak.\n" +
                "- Teks Lebih Konsisten: Menyeragamkan istilah, gaya bahasa, dan label di seluruh aplikasi dalam bahasa Inggris maupun Indonesia.\n" +
                "- Pembersihan Internal: Menghapus sumber teks yang tidak lagi digunakan agar aplikasi tetap ringan.\n\n" +
                "v1.5.19 (7 Des 2026)\n" +
                "- Lencana Paket Sejajar: Label paket pada kartu akun kini sejajar rapi dengan nama akun.\n" +
                "- Warna Aksen Lebih Kontras: 10 pilihan aksen kini lebih mudah dibedakan tanpa gradasi yang terlalu mirip.\n" +
                "- Label Warna Rata Tengah: Nama warna aksen kini tampil rata tengah di bawah tiap lingkaran warna.\n" +
                "- Warna Kustom RGB: Pemilih warna kustom kini menggunakan slider RGB dengan tampilan yang lebih modern.\n" +
                "- Panduan Awal Lebih Nyaman: Halaman pembuka terakhir kini dilengkapi tombol Kembali, jarak tata letak yang seimbang, serta kartu pratinjau yang mengikuti bahasa aplikasi.\n" +
                "- Pembaruan Teks: Halaman info dan changelog kini menggunakan teks terbaru dalam bahasa Inggris dan Indonesia.\n\n" +
                "v1.5.18 (6 Des 2026)\n" +
                "- Pembaruan Panduan Awal: Tata letak dan teks pada tiga halaman pembuka kini lebih rapi, dilengkapi tombol Kembali untuk navigasi yang lebih nyaman.\n" +
                "- Desain Baru Kartu Akun: Tampilan lencana paket, indikator aktif pada foto profil, persentase kuota, dan pil token diperbarui agar lebih ringkas dan mudah dibaca.\n" +
                "- Warna Aksen Kustom: Kini tersedia 10 pilihan warna aksen beserta pemilih warna kustom, lengkap dengan pratinjau kartu akun terbaru.\n" +
                "- Ikon pada Dialog Pengaturan: Menu pilihan Bahasa, Ukuran Teks, dan Cek Pesan Baru kini dilengkapi ikon agar lebih mudah dikenali.\n" +
                "- Tampilan Layar Kunci Baru: Layar kunci aplikasi hadir dengan desain baru yang lebih bersih dan modern.\n" +
                "- Pembaruan Halaman Info: Seluruh teks pada halaman Tentang, Bantuan, FAQ, Kebijakan Privasi, Syarat Layanan, dan Open Source diperbarui agar lebih jelas dan seragam.\n" +
                "- Tanggal Pembaruan Legal: Halaman Kebijakan Privasi dan Syarat Layanan kini mencantumkan tanggal pembaruan terakhir.\n\n" +
                "v1.5.17 (6 Des 2026)\n" +
                "- Tampilan Info Baru: Halaman Tentang, FAQ, Changelog, Bantuan, Kebijakan Privasi, Syarat Layanan, dan Open Source kini hadir dalam tata letak kartu penuh yang lebih rapi.\n" +
                "- Penanda Sesi Berakhir: Kartu akun kini menampilkan label masuk ulang saat sesi berakhir.\n" +
                "- Aksi Massal: Pilih beberapa akun sekaligus untuk disematkan, dialihkan ke mode tidur, atau dihapus bersamaan.\n" +
                "- Label Akun: Tambahkan label pada tiap akun dan saring tampilan dashboard berdasarkan label.\n" +
                "- Impor Gabung: Impor cadangan kini mendukung penambahan akun baru tanpa menimpa akun yang sudah ada di perangkat.\n" +
                "- Mode Privasi: Sembunyikan angka kuota di dashboard dengan satu ketukan melalui ikon mata di bagian atas.\n" +
                "- Kunci Per Akun: Lindungi akun tertentu dengan verifikasi kunci perangkat sebelum dibuka.\n" +
                "- Warna Aksen: Pilih tema warna biru, ungu, hijau, oranye, atau merah yang berlaku di seluruh aplikasi.\n" +
                "- Panduan Awal: Menambahkan tiga halaman panduan singkat saat aplikasi pertama kali dibuka.\n\n" +
                "v1.5.16 (6 Des 2026)\n" +
                "- Peringatan Kuota: Notifikasi otomatis saat batas mingguan mencapai 80%, 100%, atau saat token tambahan menipis. Dapat diatur melalui menu Pengaturan > Notifikasi.\n" +
                "- Cadangan Otomatis: Dukung pencadangan terjadwal secara harian atau mingguan, dilengkapi tombol Cadangkan Sekarang untuk ekspor instan.\n\n" +
                "v1.5.15 (5 Des 2026)\n" +
                "- Penyesuaian Bahasa Kuota: Nama paket dan tanggal reset mingguan kini otomatis mengikuti pilihan bahasa aplikasi (Indonesia atau Inggris).\n" +
                "- Tampilan Kartu Lebih Bersih: Menghapus baris waktu pengecekan terakhir di bawah tanggal reset agar kartu lebih ringkas.\n\n" +
                "v1.5.14 (5 Des 2026)\n" +
                "- Cek Kuota Latar Belakang: Ketuk pil token di dashboard untuk memeriksa kuota secara langsung tanpa harus membuka halaman akun.\n" +
                "- Pembaruan Kuota Otomatis: Pengecekan kuota seluruh akun berjalan bergiliran saat aplikasi dibuka (prioritas akun tersemat) atau saat menarik layar dashboard ke bawah.\n" +
                "- Status Kartu Lebih Informatif: Menampilkan waktu pengecekan terakhir serta status sesi berakhir langsung pada kartu akun.\n\n" +
                "v1.5.13 (5 Des 2026)\n" +
                "- Perbaikan Sinkronisasi Kuota: Nama paket dan tanggal reset mingguan kini tampil akurat dan tersinkronisasi penuh antara akun dan dashboard.\n" +
                "- Info Kuota di Tentang: Halaman Tentang kini langsung menampilkan ringkasan nama paket dan tanggal reset dari pengecekan terakhir.\n\n" +
                "v1.5.12 (5 Des 2026)\n" +
                "- Peningkatan Pembacaan Data: Pembaruan sistem pembacaan kuota agar informasi paket dan jadwal reset diambil secara lebih stabil dan akurat.\n\n" +
                "v1.5.11 (5 Des 2026)\n" +
                "- Pengecekan Lebih Aman: Menyederhanakan alur cek kuota langsung dari halaman aktif tanpa mengalihkan sesi pengguna.\n\n" +
                "v1.5.10 (5 Des 2026)\n" +
                "- Keandalan Pembacaan Kuota: Memperluas cakupan pembacaan data paket dan tanggal reset agar lebih konsisten tampil di kartu akun.\n" +
                "- Diagnostik Pengecekan: Menambahkan detail status dan hasil cek kuota terakhir di halaman Tentang.\n\n" +
                "v1.5.9 (5 Des 2026)\n" +
                "- Perbaikan Data Paket: Menambahkan metode pembacaan tambahan untuk melengkapi nama paket dan tanggal reset yang sebelumnya tidak muncul.\n\n" +
                "v1.5.8 (5 Des 2026)\n" +
                "- Detail Kartu Akun: Kini menampilkan nama paket, bilah batas mingguan beserta persentase, tanggal reset, dan pil token tambahan.\n" +
                "- Indikator Warna Kuota: Bilah batas mingguan berubah kuning saat mencapai 80% dan merah saat penuh.\n" +
                "- Mode Tidur Akun: Akun yang ditidurkan tampil redup dengan ikon bulan dan dapat diatur langsung dari menu kartu.\n" +
                "- Urutan Kartu Otomatis: Akun tersemat berada di posisi teratas, diikuti urutan batas kuota mingguan tertinggi.\n" +
                "- Cek Kuota Cepat: Ketuk pil token tambahan pada kartu untuk memeriksa kuota akun terkait.\n\n" +
                "v1.5.7 (5 Des 2026)\n" +
                "- Pemeriksa Pembaruan: Dashboard kini memberi tahu saat tersedia versi MuseSpace terbaru beserta tautan rilisnya.\n" +
                "- Cadangan Foto Profil: Foto profil dashboard kini ikut tersimpan dan dipulihkan saat memindahkan cadangan ke perangkat lain.\n" +
                "- Riwayat Pembaruan: Halaman Changelog kini memuat seluruh catatan versi aplikasi.\n\n" +
                "v1.5.6 (5 Des 2026)\n" +
                "- Desain Ulang Pengaturan: Setiap menu kini tampil dalam baris terpisah yang lebih bersih dan seragam.\n" +
                "- Dialog Pilihan Baru: Pengaturan Tema, Bahasa, Ukuran Teks, dan Cek Pesan Baru kini menggunakan dialog pilihan yang lebih ringkas.\n" +
                "- Halaman Informasi Baru: Menambahkan halaman FAQ, Kebijakan Privasi, Syarat Layanan, dan Open Source.\n\n" +
                "v1.5.5 (5 Des 2026)\n" +
                "- Muat Ulang Cepat: Tarik layar ke bawah pada halaman sesi untuk memuat ulang halaman.\n" +
                "- Penyempurnaan Pengaturan: Menyeragamkan tata letak baris menu di halaman Pengaturan.\n" +
                "- Menu Changelog & Kredit: Menambahkan baris Changelog di Pengaturan serta pembaruan kredit pengembang menjadi Xsrazy.\n\n" +
                "v1.5.4 (5 Des 2026)\n" +
                "- Cek Kuota Sesuai Permintaan: Pembacaan kuota kini hanya berjalan saat sesi dibuka atau melalui tombol Cek Kuota.\n" +
                "- Pembersihan Otomatis: Menghapus akun demo yang tidak digunakan secara otomatis satu kali.\n" +
                "- Indikator Story: Lingkaran status hanya ditampilkan untuk akun yang aktif.\n\n" +
                "v1.5.3 (4 Des 2026)\n" +
                "- Metode Baca Baru: Pembaruan cara membaca data langganan agar jauh lebih andal.\n" +
                "- Diagnostik Lebih Rinci: Meningkatkan pencatatan error agar kendala pembacaan kuota lebih mudah ditelusuri.\n\n" +
                "v1.5.2 (4 Des 2026)\n" +
                "- Penyesuaian Pembaca Kuota: Pembaruan akses pembacaan kuota mengikuti struktur pengaturan terbaru.\n" +
                "- Catatan Cek Kuota: Menambahkan riwayat cek kuota terakhir di halaman Tentang.\n\n" +
                "v1.5.1 (4 Des 2026)\n" +
                "- Perbaikan Pemicu Kuota: Akun yang baru ditambahkan kini langsung dapat dibaca kuotanya tanpa jeda.\n\n" +
                "v1.5 (4 Des 2026)\n" +
                "- Dukungan Dwibahasa: Pembacaan kuota kini mendukung halaman akun berbahasa Indonesia maupun Inggris.\n" +
                "- Pengaturan Terpisah: Memisahkan fitur pembacaan token dari saklar notifikasi balasan selesai.\n\n" +
                "v1.4 (4 Des 2026)\n" +
                "- Penyempurnaan Visual: Memperhalus ikon semat, logo header, dan ketebalan tipografi judul.\n" +
                "- Tata Letak Kartu Final: Sisa token kini ditampilkan sebagai angka utama pada kartu akun.\n" +
                "- Pembacaan Awal Langganan: Menambahkan dukungan awal pembacaan penggunaan dari halaman langganan.\n\n" +
                "v1.3.1 (4 Des 2026)\n" +
                "- Optimalisasi Aset Grafis: Ikon aplikasi dan logo header kini menggunakan aset asli beresolusi tinggi.\n\n" +
                "v1.3 (4 Des 2026)\n" +
                "- Penyempurnaan Pencarian: Pencarian kini turut menyaring baris story, dan filter Favorit diubah menjadi Disematkan.\n" +
                "- Penyederhanaan Ukuran Teks: Opsi ukuran teks diringkas menjadi Kecil dan Besar.\n" +
                "- Dukungan Bahasa Inggris: Terjemahan bahasa Inggris penuh yang lebih natural di seluruh aplikasi.\n" +
                "- Pembaruan Akun Demo: Memperbarui nama dan avatar untuk 100 akun demo.\n\n" +
                "v1.2 (4 Des 2026)\n" +
                "- Notifikasi Balasan Akurat: Deteksi balasan baru langsung dari indikator aktivitas akun tanpa badge berlebih.\n" +
                "- Kunci Aplikasi: Menambahkan proteksi layar buram dan verifikasi kunci perangkat.\n" +
                "- Identitas Visual Final: Penyesuaian dialog, saklar kustom, logo final, dan warna biru khas Muse (#0082FB).\n\n" +
                "v1.1 (4 Des 2026)\n" +
                "- Identitas MuseSpace: Perubahan nama aplikasi menjadi MuseSpace dengan desain ulang dashboard.\n" +
                "- Tema & Tipografi: Mendukung mode Terang, Gelap, dan Ikuti Perangkat dengan font Manrope di seluruh aplikasi.\n" +
                "- Kustomisasi Akun: Menambahkan ubah foto profil dari galeri, menu tekan lama pada kartu, dan halaman Pengaturan lengkap.\n\n" +
                "v1.0 (3 Des 2026)\n" +
                "- Rilis Perdana: Mendukung hingga 100 akun Muse dengan sesi WebView terisolasi untuk setiap akun.\n" +
                "- Fitur Dasar Lengkap: Mendukung unggah file, unduhan, serta notifikasi saat Muse selesai menjawab."
        }
    fun diagSuccessLabel(tokensLeft: String?, remainingPct: Int?): String =
        when {
            tokensLeft != null ->
                if (english) "Read successfully: $tokensLeft tokens left"
                else "Berhasil dibaca: sisa $tokensLeft token"
            remainingPct != null ->
                if (english) "Read successfully: $remainingPct% left"
                else "Berhasil dibaca: sisa $remainingPct%"
            else ->
                if (english) "Read successfully" else "Berhasil dibaca"
        }
    fun diagFailureLabel(reason: String?): String =
        when (reason?.substringBefore(';')) {
        "page-not-loaded" ->
            if (english) "Failed: the page did not load"
            else "Gagal: halaman tidak termuat"
        "settings-not-found" ->
            if (english) "Failed: the settings button was not found"
            else "Gagal: tombol pengaturan tidak ditemukan"
        "usage-not-found" ->
            if (english) "Failed: the usage section was not found"
            else "Gagal: bagian penggunaan tidak ditemukan"
        "not-signed-in" ->
            if (english) "Failed: the account is not signed in"
            else "Gagal: akun belum masuk"
        "action-id-not-found" ->
            if (english) "Failed: the app's data request could not be identified"
            else "Gagal: permintaan data ke aplikasi tidak ditemukan"
        "action-request-failed" ->
            if (english) "Failed: asking the app for the data did not finish"
            else "Gagal: permintaan data ke aplikasi tidak selesai"
        "login-screen" ->
            if (english) "Failed: the sign-in screen showed, session not proven dead"
            else "Gagal: layar login tampil, sesi belum terbukti mati"
        "no-session-cookie" ->
            if (english) "Failed: the session cookie could not be read yet"
            else "Gagal: cookie sesi belum bisa dibaca"
        "partial-reading" ->
            if (english) "Partial: some figures were not in the answer"
            else "Sebagian: ada angka yang tidak ada di jawaban"
        "action-parse-failed" ->
            if (english) "Failed: the app's answer could not be read"
            else "Gagal: jawaban aplikasi tidak bisa dibaca"
        "more-not-found" ->
            if (english) "Failed: the more button was not found"
            else "Gagal: tombol lainnya tidak ditemukan"
        "dialog-not-found" ->
            if (english) "Failed: the settings dialog did not open"
            else "Gagal: dialog pengaturan tidak terbuka"
        else ->
            if (english) "Failed" else "Gagal"
    }
    val closeLabel: String = if (english) "Close" else "Tutup"
    val deleteAllTitle: String = if (english) "Delete All Data" else "Hapus Semua Data"
    val deleteAllSub: String =
        if (english) {
            "Sign out of every account and erase all MuseSpace data " +
                "on this device. This can't be undone."
        } else {
            "Keluar dari semua akun dan hapus seluruh data " +
                "MuseSpace di perangkat ini. Tindakan ini tidak dapat " +
                "dibatalkan."
        }
    val deleteAllDialogTitle: String =
        if (english) "Delete all data?" else "Hapus semua data?"
    val deleteAllDialogMessage: String =
        if (english) {
            "Every account will be removed from the list and its " +
                "sign-in session cleared from this device. This can't " +
                "be undone."
        } else {
            "Semua akun akan dihapus dari daftar dan sesi masuknya " +
                "dibersihkan dari perangkat ini. Tindakan ini tidak " +
                "dapat dibatalkan."
        }
    val deleteAllConfirm: String =
        if (english) "Delete everything" else "Hapus semua"
    val toastAllDeleted: String =
        if (english) "All data deleted" else "Semua data dihapus"
    val toastBackupSaved: String =
        if (english) "Backup saved" else "Cadangan disimpan"
    val toastExportFailed: String =
        if (english) "Export failed" else "Ekspor gagal"
    fun toastImportDone(count: Int): String =
        if (english) "Imported $count accounts" else "Impor selesai: $count akun"
    val toastImportFailed: String =
        if (english) "Import failed: unrecognized file"
        else "Impor gagal: file tidak dikenal"

    // -------------------------------------------------------- notifications
    val channelReplyName: String =
        if (english) "Muse replies" else "Balasan Muse selesai"
    val channelReplyDesc: String =
        if (english) "Notifications when Muse finishes replying on one of your accounts"
        else "Notifikasi saat Muse selesai menjawab di salah satu akun"
    val replyDoneText: String =
        if (english) "Muse finished replying" else "Muse selesai menjawab"
    val newReplyTitle: String =
        if (english) "New reply from Muse" else "Balasan baru dari Muse"
    fun newReplyText(chatTitle: String, accountName: String): String =
        if (english) "Chat $chatTitle, account $accountName"
        else "chat $chatTitle, akun $accountName"
    val checkRunningText: String =
        if (english) "Checking for new replies…" else "Mengecek balasan baru…"
    // Quota alert notifications (v1.5.16), worded after the
    // approved mockup: the weekly limit running low at 80%,
    // the weekly limit used up at 100%, and extra tokens
    // almost gone. [reset] arrives already re-rendered in the
    // app language by displayResetDate.
    val channelQuotaName: String =
        if (english) "Quota alerts" else "Peringatan kuota"
    val channelQuotaDesc: String =
        if (english) {
            "Notifications when an account's weekly quota or " +
                "extra tokens run low"
        } else {
            "Notifikasi saat kuota mingguan atau token tambahan " +
                "sebuah akun menipis"
        }
    val quotaWeeklyLowTitle: String =
        if (english) "Weekly quota running low" else "Kuota mingguan menipis"
    val quotaWeeklyFullTitle: String =
        if (english) "Weekly quota used up" else "Kuota mingguan habis"
    fun quotaWeeklyText(name: String, pct: Int, reset: String?): String =
        if (english) {
            if (reset != null) {
                "$name has used $pct% of this week's limit. " +
                    "It resets on $reset."
            } else {
                "$name has used $pct% of this week's limit."
            }
        } else {
            if (reset != null) {
                "$name sudah memakai $pct% dari limit minggu ini. " +
                    "Reset pada $reset."
            } else {
                "$name sudah memakai $pct% dari limit minggu ini."
            }
        }
    val quotaTopupLowTitle: String =
        if (english) "Extra tokens almost gone" else "Token tambahan hampir habis"
    fun quotaTopupText(
        name: String,
        tokensLeft: String?,
        remainingPct: Int?,
    ): String = when {
        english && tokensLeft != null ->
            "$name has $tokensLeft extra tokens left."
        english && remainingPct != null ->
            "$name has $remainingPct% of its extra tokens left."
        english -> "$name is almost out of extra tokens."
        tokensLeft != null ->
            "Sisa token tambahan $name tinggal $tokensLeft."
        remainingPct != null ->
            "Sisa token tambahan $name tinggal $remainingPct%."
        else -> "$name hampir kehabisan token tambahan."
    }
    val channelCheckName: String =
        if (english) "Background checks" else "Cek latar belakang"
    val channelCheckDesc: String =
        if (english) "Appears briefly while MuseSpace checks for new replies in the background"
        else "Muncul sebentar saat MuseSpace mengecek balasan baru di latar belakang"

    // ------------------------------------------------------------- session
    /** Top-bar button in a session: run this account's quota
     *  check now, on demand (v1.5.4). */
    val checkQuotaLabel: String =
        if (english) "Check quota" else "Cek kuota"
    /** Top-bar button in a session: back to the dashboard
     *  (v1.5.20). Same word in both languages. */
    val dashboardButton: String = "Dashboard"
    /** Toast shown while a manual quota check is running. */
    val checkQuotaChecking: String =
        if (english) "Checking quota…" else "Mengecek kuota…"
    /** Toast when a quota check read a reset date that is not
     *  a real date (v1.5.26): the card shows "Tidak valid" /
     *  "Invalid" instead of the impossible date. */
    val toastResetInvalid: String =
        if (english) "Invalid reset date" else "Tanggal reset tidak valid"
    /** Card state while a dashboard quota check for this
     *  account is running (v1.5.14): the pill and the muted
     *  line carry it, so the card itself says a check is on
     *  its way instead of answering only at the end. */
    val checkingLabel: String =
        if (english) "Checking…" else "Sedang dicek…"
    val toastStorageDenied: String =
        if (english) "Storage permission denied, download cancelled"
        else "Izin penyimpanan ditolak, unduhan dibatalkan"
    val toastDownloadUnsupported: String =
        if (english) "Downloads aren't supported for this file"
        else "Unduhan tidak didukung untuk file ini"
    val downloadDescription: String =
        if (english) "Downloading from Muse" else "Mengunduh dari Muse"
    fun downloadStarted(name: String): String =
        if (english) "Download started: $name" else "Unduhan dimulai: $name"
    val toastDownloadStartFailed: String =
        if (english) "Couldn't start the download" else "Unduhan gagal dimulai"
    fun downloadFinished(name: String): String =
        if (english) "Download finished: $name" else "Unduhan selesai: $name"
    fun downloadFailed(name: String): String =
        if (english) "Download failed: $name" else "Unduhan gagal: $name"
    val toastDownloadFailed: String =
        if (english) "Download failed" else "Unduhan gagal"

    companion object {
        /**
         * Stored weekly-reset value for a reset date the quota
         * parser rejected as invalid (v1.5.26). Never a real
         * date; [displayResetDate] renders it as "Tidak valid"
         * / "Invalid". A later valid read overwrites it.
         */
        const val INVALID_RESET_DATE = "INVALID"

        /** Short month names for printing reset dates. */
        private val RESET_MONTHS_EN = listOf(
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
        )
        private val RESET_MONTHS_ID = listOf(
            "Jan", "Feb", "Mar", "Apr", "Mei", "Jun",
            "Jul", "Agu", "Sep", "Okt", "Nov", "Des",
        )

        /** Month-name lookup tables for reading a printed
         *  reset date: English short, English full, Indonesian
         *  short, Indonesian full (all lowercase). */
        private val RESET_MONTH_TABLES = listOf(
            listOf(
                "jan", "feb", "mar", "apr", "may", "jun",
                "jul", "aug", "sep", "oct", "nov", "dec",
            ),
            listOf(
                "january", "february", "march", "april", "may",
                "june", "july", "august", "september", "october",
                "november", "december",
            ),
            listOf(
                "jan", "feb", "mar", "apr", "mei", "jun",
                "jul", "agu", "sep", "okt", "nov", "des",
            ),
            listOf(
                "januari", "februari", "maret", "april", "mei",
                "juni", "juli", "agustus", "september", "oktober",
                "november", "desember",
            ),
        )

        /** The string set for the language stored in [SettingsPrefs]. */
        fun of(context: Context): Strings =
            Strings(SettingsPrefs.language(context) == SettingsPrefs.LANG_EN)
    }
}
