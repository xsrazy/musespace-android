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
 * Display language for the 1.6.0 UI (build 71).
 *
 * Root cause of the broken language switch in build 70: the
 * picker saved the choice and recreated the activity, but
 * FinalUiActivity built every label from hardcoded Indonesian
 * literals and never consulted [Strings] or
 * [SettingsPrefs.language], so English changed nothing on
 * screen. The old UI and the system notifications already
 * read [Strings]; only this UI was left out.
 *
 * Every visible label in FinalUiActivity funnels through its
 * text()/toast()/hint helpers, which pass the Indonesian
 * source string through [tr]. Indonesian mode returns the
 * string untouched. English mode maps it to natural product
 * English written for this app, not a word-for-word rendering.
 * Exact strings win first, then anchored patterns for the
 * interpolated ones (counts, names, import results), then
 * fragment rules for stored result/notification text that was
 * written in Indonesian before the switch. Anything unknown
 * (account names, emails, file names, user labels) is shown
 * exactly as stored.
 */
object UiText {

    fun english(context: Context): Boolean =
        SettingsPrefs.language(context) == SettingsPrefs.LANG_EN

    fun tr(context: Context, s: String): String {
        if (s.isEmpty() || !english(context)) return s
        EXACT[s]?.let { return it }
        var out = s
        for ((re, rep) in PATTERNS) out = re.replace(out, rep)
        if (out != s) {
            // A pattern may leave a status word behind
            // ("berstatus Aktif" style); settle known words.
            for ((re, rep) in WORDS) out = re.replace(out, rep)
            return out
        }
        for ((re, rep) in FRAGMENTS) out = re.replace(out, rep)
        return out
    }

    private val EXACT: Map<String, String> = mapOf(
        // Navbar, dashboard, accounts
        "Akun" to "Accounts",
        "Cadangan" to "Backup",
        "Pengaturan" to "Settings",
        "Total akun" to "Total accounts",
        "Total token" to "Total tokens",
        "Reset kuota" to "Quota reset",
        "Pemakaian token" to "Token usage",
        "Minggu ini" to "This week",
        "Bulan ini" to "This month",
        "Belum ada data pemakaian" to "No usage data yet",
        "Status akun" to "Account status",
        "Aktif" to "Active",
        "Tidur" to "Asleep",
        "Mati" to "Dead",
                "Disematkan" to "Pinned",
        "Belum ada akun disematkan" to "No pinned accounts yet",
        "Aksi cepat" to "Quick actions",
        "Tambah akun" to "Add account",
        "Sinkronkan" to "Sync now",
        "Login ulang" to "Sign in again",
        "Jadwal reset kuota" to "Quota reset schedule",
        "Belum ada akun" to "No accounts yet",
        "Cari akun..." to "Search accounts",
        "Status" to "Status",
        "Label" to "Label",
        "Urutkan" to "Sort",
        "Semua" to "All",
        "Semua label" to "All labels",
        "Nama" to "Name",
        "Token" to "Tokens",
        "Reset" to "Reset",
        "Perhatian" to "Needs attention",
        "Tidak ada akun yang cocok" to "No matching accounts",
        "Tambah akun atau impor cadangan" to
            "Add an account or import a backup",
        "Reset filter" to "Reset filters",
        "Sematkan" to "Pin",
        "Lepas sematan" to "Unpin",
        "Tidurkan" to "Put to sleep",
        "Bangunkan" to "Wake up",
        "Hapus" to "Delete",
        "Batal" to "Cancel",
        "Belum ada akun dipilih" to "No accounts selected",
        "Hapus akun" to "Delete account",
        "reset basi, dibaca ulang" to "Reset date passed, refreshing",
        "Buka chat" to "Open chat",
        "Kelola label" to "Manage labels",
        "Ganti foto" to "Change photo",
        "Ganti foto profil" to "Change profile photo",
        "Pilih dari galeri" to "Choose from gallery",
        "Ambil foto" to "Take a photo",
        "Hapus foto profil" to "Remove profile photo",
        "Foto profil dihapus" to "Profile photo removed",
        "Foto profil disimpan" to "Profile photo saved",
        "Foto tidak bisa dibaca" to "That photo could not be read",
        "Tambah label baru" to "Add a new label",
        "Simpan" to "Save",
        "Label disimpan" to "Label saved",
        "Masuk akun Muse baru" to "Sign in to a new Muse account",
        "Impor dari cadangan" to "Import from backup",
        "Nama akun" to "Account name",
        "Email akun" to "Account email",
        "Tambah" to "Add",
        "Akun Muse" to "Muse account",
        "Batas 1000 akun tercapai" to "You have reached the 1000 account limit",
        "Akun tidak ditemukan" to "Account not found",
        "Akun tetap terkunci" to "Account stays locked",
        "Kunci perangkat belum aktif" to "Device lock is not set up",
        "Kunci perangkat belum aktif, akun tidak dibuka" to
            "Device lock is not set up, so the account was not opened",
        "Sesi akun ini berakhir. Login lagi melalui halaman Muse resmi." to
            "This session has ended. Sign in again on the official Muse page.",
        "Sesi akun berakhir. Buka akun itu dan login lagi melalui halaman Muse resmi." to
            "That session has ended. Open the account and sign in again on the official Muse page.",
        // Notifications page
        "Notifikasi" to "Notifications",
        "Belum ada notifikasi" to "No notifications yet",
        "Tandai semua dibaca" to "Mark all as read",
        "Notifikasi belum dibaca" to "Unread notifications",
        "Pesan baru" to "New message",
        "Dinosaurus · Pesan baru masuk" to "Dinosaurus · New message received",
        "Pengingat cadangan" to "Backup reminder",
        "Sinkronisasi gagal" to "Sync failed",
        "Sinkronisasi gagal dijadwalkan" to "Sync could not be scheduled",
        "Tidak ada sesi aktif untuk disinkronkan" to
            "No active sessions to sync",
        // Backup
        "Hasil terakhir" to "Latest result",
        "Sesi dipulihkan dari file" to "Sessions restored from file",
        "Terbaca dari server" to "Read from server",
        "Sesi perlu login ulang" to "Sessions needing sign-in again",
        "Akun perlu login ulang" to "Accounts needing sign-in again",
        "Sesi gagal dibaca dari server" to
            "Sessions that could not be read from the server",
        "Akun gagal dibaca" to "Accounts that could not be read",
        "Sesi tidak terpulihkan" to "Sessions not restored",
        "Akun tidak ada di perangkat" to "Accounts not on this device",
        "Akun ditambah" to "Accounts added",
        "Diperbarui" to "Updated",
        "Alasan" to "Reason",
        "Keterangan" to "Details",
        "Progres" to "Progress",
        "Waktu" to "Time",
        "Impor sesi berjalan" to "Importing sessions",
        "Buat cadangan" to "Create backup",
        "Impor cadangan" to "Import backup",
        "Ekspor" to "Export",
        "Impor" to "Import",
        "Pakai password" to "Use a password",
        "Sertakan sesi" to "Include sessions",
        "Impor langsung hidup" to "Import signs in right away",
        "Sesi" to "Sessions",
        "Cadangan berisi sesi wajib berpassword" to
            "A backup with sessions must have a password",
        "Mengumpulkan sesi..." to "Collecting sessions...",
        "Tidak ada sesi yang bisa diekspor" to
            "No sessions could be exported",
        "Edit nama" to "Edit name",
        "Edit email" to "Edit email",
        "Nama baru" to "New name",
        "Email baru" to "New email",
        "Simpan" to "Save",
        "Nama tidak boleh kosong" to "Name must not be empty",
        "Email tidak valid" to "That email is not valid",
        "Nama disimpan" to "Name saved",
        "Email disimpan" to "Email saved",
        "Password cadangan" to "Backup password",
        "Konfirmasi password" to "Confirm password",
        "Password tidak sama atau terlalu pendek" to
            "Passwords do not match or are too short",
        "Password tidak sama atau minimal 8 karakter" to
            "Passwords do not match, or use at least 8 characters",
        "File terlalu besar" to "That file is too large",
        "Pengaturan dipulihkan" to "Settings restored",
        "Impor cadangan sebagian" to "Backup partly imported",
        "Lanjut" to "Continue",
        "Pilih isi ekspor" to "Choose what to export",
        "Akun dan sesi termasuk foto profil dan label" to
            "Accounts and sessions, including profile photos and labels",
        "Pengaturan aplikasi" to "App settings",
        "Cadangan berhasil" to "Backup complete",
        "Cadangan berhasil dibuat" to "Backup created",
        "Cadangan gagal" to "Backup failed",
        "Akun, Label, Foto profil, Pengaturan aplikasi" to
            "Accounts, Label, Profile photo, App settings",
        "Berpassword" to "Password protected",
        "Tanpa password" to "No password",
        "Kelola file cadangan" to "Manage backup files",
        "Cari, urutkan, impor, bagikan, ganti nama, hapus" to
            "Search, sort, import, share, rename, delete",
        "Cari file cadangan" to "Search backup files",
        "Belum ada file cadangan" to "No backup files yet",
        "Belum ada cadangan" to "No backups yet",
        "Terbaru" to "Newest first",
        "Terlama" to "Oldest first",
        "Ukuran" to "Size",
        "Bagikan" to "Share",
        "Bagikan cadangan" to "Share backup",
        "Ganti nama" to "Rename",
        "Nama file" to "File name",
        "Nama file diganti" to "File renamed",
        "Nama file tidak bisa diganti" to "That file could not be renamed",
        "Hapus file cadangan" to "Delete backup file",
        "File cadangan dihapus" to "Backup file deleted",
        "File tidak bisa dihapus" to "That file could not be deleted",
        "File tidak bisa ditulis" to "That file could not be written",
        "File tidak ditemukan" to "File not found",
        "File kosong" to "That file is empty",
        "File tidak bisa dibaca" to "That file could not be read",
        "File cadangan tidak valid" to "That backup file is not valid",
        "Pilih file cadangan" to "Choose a backup file",
        "Izin penyimpanan ditolak" to "Storage permission denied",
        "Penyimpanan tidak bisa ditulis" to "Storage is not writable",
        "Hasil cadangan" to "Backup result",
        "Berhasil" to "Done",
        "Gagal" to "Failed",
        "Sebagian berhasil" to "Partly done",
        "Selesai" to "Done",
        "Coba lagi" to "Try again",
        "Mengimpor sesi..." to "Importing sessions...",
        "Gagal impor" to "Import failed",
        "Gagal impor sesi" to "Session import failed",
        "Impor cadangan berhasil" to "Backup imported",
        "Impor sesi berhasil" to "Sessions imported",
        "Impor sesi sebagian" to "Sessions partly imported",
        "Password salah atau file sesi tidak valid" to
            "Wrong password, or that session file is not valid",
        "Ekspor sesi gagal" to "Session export failed",
        "Tidak ada sesi yang bisa diekspor" to
            "No sessions available to export",
        "Sesi login tidak ikut diekspor." to
            "Sign-in sessions are not included in the export.",
        "Sesi login tidak ikut diekspor ke cadangan. Cadangan berpassword melindungi isi cadangan." to
            "Sign-in sessions are not included in backups. A backup password protects the backup contents.",
        // Settings home and groups
        "Per agen, per kategori, suara, getar, isi notifikasi, jam tenang, tes notifikasi, reset notifikasi" to
            "Per agent, per category, sound, vibration, content, quiet hours, test, and reset",
        "Keamanan" to "Security",
        "PIN khusus aplikasi, riwayat keamanan" to
            "App PIN and security history",
        "Data" to "Data",
        "Hapus semua data dengan ketik HAPUS" to
            "Delete everything by typing DELETE",
        "Keadaan aplikasi" to "App state",
        "Data baterai, pemeriksaan tidur, pemeriksaan gagal" to
            "Battery, sleep checks, and failed checks",
        "Bantuan" to "Help",
        "FAQ, Privasi, Ketentuan, Tentang" to "FAQ, Privacy, Terms, About",
        "Preferensi aplikasi" to "App preferences",
        "Preferensi aplikasi, otomatisasi dan pembaruan" to
            "App preferences, automation, and updates",
        "Otomatisasi dan pembaruan" to "Automation and updates",
        "Pengaturan tambahan" to "More settings",
        "Tema" to "Theme",
        "Terang" to "Light",
        "Gelap" to "Dark",
        "Otomatis" to "Automatic",
        "Warna aksen" to "Accent color",
        "Biru" to "Blue",
        "Hijau" to "Green",
        "Jingga" to "Orange",
        "Toska" to "Teal",
        "Kustom" to "Custom",
        "Warna kustom" to "Custom color",
        "Terapkan" to "Apply",
        "Ukuran teks" to "Text size",
        "Kecil" to "Small",
        "Normal" to "Normal",
        "Standar" to "Standard",
        "Besar" to "Large",
        "Bahasa" to "Language",
        "Ikuti perangkat" to "Follow device",
        "Frekuensi cek" to "Check frequency",
        "Tidur otomatis" to "Auto sleep",
        "Backup otomatis" to "Auto backup",
        "Backup otomatis aktif" to "Auto backup on",
        "Backup otomatis mati" to "Auto backup off",
        "Pengingat ekspor sesi" to "Session export reminder",
        "Mode privasi" to "Privacy mode",
        "Mode privasi aktif" to "Privacy mode on",
        "Mode privasi mati" to "Privacy mode off",
        "Cek update" to "Check for updates",
        "Memeriksa..." to "Checking...",
        "Sudah versi terbaru" to "You are on the latest version",
        "Pemeriksaan update belum berhasil" to
            "The update check did not finish",
        "Versi" to "Version",
        "Pratinjau" to "Preview",
        "1 menit" to "1 minute",
        "5 menit" to "5 minutes",
        "15 menit" to "15 minutes",
        "30 menit" to "30 minutes",
        "1 jam" to "1 hour",
        "4 jam" to "4 hours",
        "Segera" to "Immediately",
        // Notification settings
        "Per agen" to "Per agent",
        "Per kategori" to "Per category",
        "Semua akun" to "All accounts",
        "Aktifkan semua" to "Turn all on",
        "Nonaktifkan semua" to "Turn all off",
        "Suara" to "Sound",
        "Suara bawaan perangkat" to "Device default sound",
        "Suara dimatikan" to "Sound off",
        "Notifikasi berbunyi dengan suara bawaan perangkat" to
            "Notifications play the device default sound",
        "Notifikasi tampil tanpa suara" to "Notifications arrive silently",
        "Tes suara" to "Test sound",
        "Suara tidak bisa diputar" to "That sound could not be played",
        "Getar" to "Vibration",
        "Getar bawaan perangkat" to "Device default vibration",
        "Getar dimatikan" to "Vibration off",
        "Notifikasi bergetar" to "Notifications vibrate",
        "Notifikasi tampil tanpa getar" to
            "Notifications arrive without vibration",
        "Tanpa suara" to "Silent",
        "Tanpa getar" to "No vibration",
        "Tes getar" to "Test vibration",
        "Getar tidak bisa dijalankan" to "Vibration could not run",
        "Isi notifikasi" to "Notification content",
        "Nama akun dan jenis kejadian" to "Account name and event type",
        "Sembunyikan detail" to "Hide details",
        "Tampilkan isi pesan" to "Show message content",
        "Jam tenang" to "Quiet hours",
        "Bunyi notifikasi ditahan pada jam ini" to
            "Notification sounds are held during these hours",
        "Mulai" to "Start",
        "Jam tenang disimpan" to "Quiet hours saved",
        "Tes notifikasi" to "Test notification",
        "Kirim tes notifikasi" to "Send a test notification",
        "Izin notifikasi" to "Notification permission",
        "Diizinkan" to "Allowed",
        "Belum diizinkan" to "Not allowed yet",
        "Minta izin notifikasi" to "Request notification permission",
        "Reset notifikasi" to "Reset notifications",
        "Notifikasi direset ke bawaan" to
            "Notifications reset to defaults",
        "Pengaturan notifikasi kembali ke bawaan. Akun, sesi, dan cadangan tidak dihapus." to
            "Notification settings go back to defaults. Accounts, sessions, and backups are not deleted.",
        "Akun, sesi, dan cadangan tidak dihapus." to
            "Accounts, sessions, and backups are not deleted.",
        "Sesi perlu login" to "Session needs sign-in",
        "Sesi perlu login ulang" to "Session needs signing in again",
        "Sesi aktif" to "Session active",
        "Sesi akun tidur berakhir" to "A sleeping account session ended",
        "Kuota habis" to "Quota used up",
        // Accessibility labels for icon-only buttons (build 87)
        "Kembali" to "Back",
        "Tutup" to "Close",
        "Opsi akun" to "Account options",
        "Pilih banyak akun" to "Select multiple accounts",
        "Pilih akun" to "Select account",
        "Tampilkan password" to "Show password",
        "Sembunyikan password" to "Hide password",
        "Digit PIN" to "PIN digit",
        "PIN terkunci sementara" to "PIN temporarily locked",
        // Security and PIN
        "PIN khusus app" to "App PIN",
        "Masukkan PIN" to "Enter your PIN",
        "PIN salah" to "Wrong PIN",
        "Pakai kunci perangkat" to "Use device lock",
        "Buka kunci MuseSpace" to "Unlock MuseSpace",
        "Buka kunci PIN" to "Unlock with PIN",
        "Buka kunci perangkat" to "Unlock with device",
        "Status PIN" to "PIN status",
        "PIN aktif" to "PIN on",
        "Belum aktif" to "Not set up yet",
        "Buat PIN" to "Create PIN",
        "Ganti PIN" to "Change PIN",
        "Hapus PIN" to "Remove PIN",
        "PIN dibuat" to "PIN created",
        "PIN diganti" to "PIN changed",
        "PIN dihapus" to "PIN removed",
        "PIN harus 6 digit dan sama" to
            "PIN must be 6 digits and match",
        "PIN lama salah atau PIN baru tidak valid" to
            "Old PIN is wrong, or the new PIN is not valid",
        "Konfirmasi PIN" to "Confirm PIN",
        "PIN 6 digit" to "6-digit PIN",
        "PIN lama 6 digit" to "Current 6-digit PIN",
        "PIN baru 6 digit" to "New 6-digit PIN",
        "Verifikasi PIN" to "Verify PIN",
        "Kunci otomatis" to "Auto lock",
        "Biometrik" to "Biometrics",
        "Biometrik tidak tersedia" to "Biometrics not available",
        "Kunci perangkat sebagai alternatif" to
            "Device lock as a fallback",
        "Riwayat keamanan" to "Security history",
        "Belum ada riwayat keamanan" to "No security history yet",
        "Riwayat keamanan dan data lokal" to
            "Security history and local data",
        // Data, delete, state
        "Hapus semua data" to "Delete all data",
        "Pengaturan aplikasi termasuk PIN" to
            "App settings, including the PIN",
        "Cadangan dalam aplikasi" to "In-app backups",
        "Penghapusan tidak dapat dibatalkan. File di luar aplikasi tidak ikut dihapus." to
            "This cannot be undone. Files outside the app are not deleted.",
        "File di luar aplikasi tidak ikut dihapus." to
            "Files outside the app are not deleted.",
        "Ketik HAPUS" to "Type DELETE",
        "Hasil hapus sebagian" to "Partial delete result",
        "Belum ada hasil hapus sebagian" to "No partial delete result yet",
        "Berhasil — · Gagal — · Penyebab —" to
            "Done — · Failed — · Reason —",
        "Semua data lokal terhapus" to "All local data deleted",
        "Sebagian data belum terhapus" to "Some data was not deleted",
        "Riwayat hapus" to "Delete history",
        "Belum ada riwayat hapus" to "No delete history yet",
        "Semua data" to "All data",
        "Keadaan" to "State",
        "Baterai" to "Battery",
        "Baterai perangkat" to "Device battery",
        "Data baterai" to "Battery data",
        "Mengisi daya" to "Charging",
        "Tidak aktif" to "Inactive",
        "Sedang aktif" to "Active now",
        "Dibatasi perangkat" to "Restricted by device",
        "Optimasi baterai perangkat" to "Device battery optimization",
        "Aktivitas latar belakang" to "Background activity",
        "Buka pengaturan baterai" to "Open battery settings",
        "Tidak tersedia di perangkat ini" to
            "Not available on this device",
        "Belum diketahui" to "Not known yet",
        "Pemeriksaan tidur" to "Sleep checks",
        "Akun tidur" to "Sleeping accounts",
        "Tidak ada akun tidur" to "No sleeping accounts",
        "Apa itu akun tidur?" to "What is a sleeping account?",
        "Akun tidur tidak diperiksa di latar belakang sampai dibangunkan lagi." to
            "Sleeping accounts are not checked in the background until you wake them.",
        "Tidak mengubah status tidur atau sesi akun." to
            "Sleep status and account sessions are left unchanged.",
        "Periksa sekarang" to "Check now",
        "Pemeriksaan terakhir" to "Last check",
        "Pemeriksaan berikutnya" to "Next check",
        "Mengikuti jadwal pemeriksaan" to "Follows the check schedule",
        "Pemeriksaan dijadwalkan" to "Check scheduled",
        "Belum diperiksa" to "Not checked yet",
        "Belum diuji" to "Not tested yet",
        "Pemeriksaan gagal" to "Failed checks",
        "Tidak ada pemeriksaan gagal" to "No failed checks",
        "Penyebab belum diketahui" to "Reason not known yet",
        "Penyimpanan" to "Storage",
        "Disimpan" to "Saved",
        "Kosong" to "Empty",
        "Mati" to "Off",
        // Help, FAQ, info
        "Catatan Rilis" to "Release notes",
        "Versi sebelumnya" to "Previous version",
        "Versi 1.6.0" to "Version 1.6.0",
        "Sumber Terbuka" to "Open source",
        "Tentang" to "About",
        "Privasi" to "Privacy",
        "Ketentuan" to "Terms",
        "Hubungi dukungan" to "Contact support",
        "Tidak ada aplikasi email" to "No email app found",
        "Bagaimana cara tambah akun?" to "How do I add an account?",
        "Buka Akun, pilih Tambah akun, lalu masuk melalui halaman Muse resmi." to
            "Open Accounts, tap Add account, then sign in on the official Muse page.",
        "Apakah sesi login ikut cadangan?" to
            "Are sign-in sessions included in backups?",
        "Tidak di cadangan akun. Cadangan akun berisi akun, label, foto profil, dan pengaturan aplikasi sesuai pilihan ekspor. File sesi lama berformat .enc adalah file terpisah yang berisi cookie login terenkripsi password; siapa pun yang punya file dan passwordnya bisa memakai sesi itu, jadi jangan dibagikan." to
            "Not in account backups. Account backups hold accounts, labels, profile photos, and app settings, based on your export choices. Old .enc session files are separate and hold password-encrypted sign-in cookies; anyone with the file and its password can use that session, so never share it.",
        "Kenapa akun perlu login ulang?" to
            "Why does an account need to sign in again?",
        "Bagaimana cara memakai PIN?" to "How do I use the PIN?",
        "Buka Pengaturan, Keamanan, lalu buat PIN khusus app 6 digit." to
            "Open Settings, then Security, and create a 6-digit app PIN.",
        "Bagaimana mengatur notifikasi?" to
            "How do I set up notifications?",
        "Buka Pengaturan, Notifikasi. Atur per agen, per kategori, suara, getar, isi, dan jam tenang." to
            "Open Settings, then Notifications. Set per-agent and per-category options, sound, vibration, content, and quiet hours.",
        "Data di perangkat" to "Data on this device",
        "Data akun, label, email, foto profil, dan pengaturan tersimpan di perangkat ini. PIN tersimpan sebagai hash, bukan teks asli." to
            "Account data, labels, emails, profile photos, and settings are stored on this device. The PIN is stored as a hash, never as plain text.",
        "Layanan Muse" to "The Muse service",
        "Halaman akun dimuat dari muse.ai di dalam WebView. Data yang kamu kirim di halaman itu, termasuk isi chat dan data login, diproses oleh layanan Muse sesuai ketentuan Muse, sama seperti membuka muse.ai di browser." to
            "Account pages load from muse.ai inside a WebView. Data you send on those pages, including chat content and sign-in data, is processed by the Muse service under Muse terms, just like opening muse.ai in a browser.",
        "Notifikasi dibuat di perangkat ini dari hasil pemeriksaan akun. Isi notifikasi bisa diatur atau disembunyikan di Pengaturan, Notifikasi." to
            "Notifications are created on this device from account check results. Their content can be adjusted or hidden in Settings, Notifications.",
        "Sesi login hanya ikut diekspor kalau kamu mencentang Sertakan sesi, dan file itu selalu terenkripsi password cadangan. File cadangan yang kamu ekspor atau bagikan berada di luar aplikasi, misalnya di folder Downloads, dan tidak ikut terhapus saat data aplikasi dihapus. Cadangan berpassword melindungi isi cadangan. File berisi sesi perlakukan seperti password dan jangan dibagikan." to
            "Sign-in sessions are only exported when you tick Include sessions, and that file is always encrypted with the backup password. Backup files you export or share live outside the app, for example in Downloads, and are not deleted when app data is deleted. A backup password protects the backup contents. Treat a file with sessions like a password and never share it.",
        "Kamera dan mikrofon" to "Camera and microphone",
        "Izin kamera dan mikrofon hanya diminta saat halaman Muse membutuhkannya, misalnya mode suara, dan hanya dipakai setelah kamu mengizinkannya." to
            "Camera and microphone permission is only requested when a Muse page needs it, for example voice mode, and is only used after you allow it.",
        "Hapus semua data menghapus data lokal MuseSpace di perangkat ini, termasuk akun, sesi, PIN, dan riwayat. File cadangan di luar aplikasi, misalnya di Downloads, tidak ikut terhapus." to
            "Delete all data removes MuseSpace local data from this device, including accounts, sessions, the PIN, and history. Backup files outside the app, for example in Downloads, are not deleted.",
        "Dukungan" to "Support",
        "Pertanyaan soal privasi bisa dikirim ke email@musespace.tech." to
            "Privacy questions can be sent to email@musespace.tech.",
        "Penghapusan" to "Deletion",
        "Hapus semua data menghapus data lokal MuseSpace di perangkat ini. File cadangan di luar aplikasi tidak ikut terhapus." to
            "Delete all data removes MuseSpace local data from this device. Backup files outside the app are not deleted.",
        "Penggunaan" to "Use",
        "MuseSpace dipakai untuk mengelola akun Muse milik sendiri." to
            "MuseSpace is for managing your own Muse accounts.",
        "Tanggung jawab" to "Responsibility",
        "Pengguna bertanggung jawab atas akun dan cadangannya. Jangan membagikan password cadangan." to
            "You are responsible for your accounts and backups. Never share your backup password.",
        "Perubahan layanan" to "Service changes",
        "Layanan dan fitur dapat berubah mengikuti layanan Muse." to
            "Features may change as the Muse service evolves.",
        "Apache License 2.0 mengizinkan penggunaan, penyalinan, dan pengubahan dengan menyertakan pemberitahuan lisensi dan hak cipta. Manrope memakai SIL Open Font License 1.1." to
            "The Apache License 2.0 allows use, copying, and modification with the license and copyright notices included. Manrope is under the SIL Open Font License 1.1.",
        "Ya" to "Yes",
        "Tidak" to "No",
        "Perhatian" to "Heads up",
        "Akun tersimpan" to "Saved accounts",
        "Ekspor cadangan" to "Export backup",
        "Foto profil" to "Profile photo",
        "Pemakaian baterai aplikasi dihitung sistem Android dan belum tersedia untuk dibaca aplikasi." to
            "App battery use is tracked by Android and is not available to read yet.",
        // Days
        "Sen" to "Mon", "Sel" to "Tue", "Rab" to "Wed", "Kam" to "Thu",
        "Jum" to "Fri", "Sab" to "Sat", "Min" to "Sun",
        "Senin" to "Monday", "Selasa" to "Tuesday", "Rabu" to "Wednesday",
        "Kamis" to "Thursday", "Jumat" to "Friday", "Sabtu" to "Saturday",
        "Minggu" to "Sunday",
        "Hari" to "Days",
    )

    private val PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("""^Memperbarui (\d+)/(\d+) akun$""") to
            "Updating $1 of $2 accounts",
        Regex("""^Membaca (\d+) akun dari server$""") to
            "Reading $1 accounts from the server",
        Regex("""^(\d+) Akun$""") to "$1 accounts",
        Regex("""^(\d+) Aktif$""") to "$1 active",
        Regex("""^(\d+) Mati$""") to "$1 dead",
        Regex("""^(\d+) Tidur$""") to "$1 asleep",
        Regex("""^Disematkan \((\d+)\)$""") to "Pinned ($1)",
        Regex("""^Aktif \((\d+)\)$""") to "Active ($1)",
        Regex("""^Tidur \((\d+)\)$""") to "Asleep ($1)",
        Regex("""^Mati \((\d+)\)$""") to "Dead ($1)",
        Regex("""^Login ulang \((\d+)\)$""") to "Sign in again ($1)",
        Regex("""^(\d+) akun tersimpan, ubah filter atau pencarian$""") to
            "$1 accounts saved. Change the filter or search.",
        Regex("""^(\d+) akun dipilih$""") to "$1 accounts selected",
        Regex("""^(\d+) akun disematkan$""") to "$1 accounts pinned",
        Regex("""^(\d+) akun ditidurkan$""") to "$1 accounts put to sleep",
        Regex("""^Akun (.+) dan sesinya dihapus dari perangkat\.$""") to
            "$1 and its session will be removed from this device.",
        Regex("""^(\d+) akun dan sesinya dihapus dari perangkat\.$""") to
            "$1 accounts and their sessions will be removed from this device.",
        Regex("""^Foto profil (.+) dihapus dari perangkat\.$""") to
            "The profile photo for $1 will be removed from this device.",
        Regex("""^File (.+) dihapus dari perangkat\.$""") to
            "$1 will be deleted from this device.",
        Regex("""^Buka kunci akun (.+)$""") to "Unlock $1",
        Regex("""^Akun ini berstatus (.+)\. Login ulang membuka halaman Muse resmi\.$""") to
            "This account is $1. Signing in again opens the official Muse page.",
        Regex("""^reset (.+)$""") to "resets $1",
        Regex("""^Reset: (.+)$""") to "Reset: $1",
        Regex("""^Token: (.+)$""") to "Tokens: $1",
        Regex("""^Minggu (.+)$""") to "Week $1",
        Regex("""^Bulan (.+)$""") to "Month $1",
        Regex("""^Urutkan: (.+)$""") to "Sort: $1",
        Regex("""^Versi (.+) tersedia$""") to "Version $1 is available",
        Regex("""^Sesi (\d+) akun diekspor ke Downloads$""") to
            "Sessions for $1 accounts exported to Downloads",
        Regex("""^Pemeriksaan selesai: (\d+) sehat, (\d+) gagal$""") to
            "Check finished: $1 healthy, $2 failed",
        Regex("""^(.+) selesai$""") to "$1 done",
        Regex("""^Penyebab: (.+)$""") to "Reason: $1",
        Regex("""^(\d+) byte$""") to "$1 bytes",
        Regex("""^Terlalu banyak percobaan\. Coba lagi dalam (\d+) detik$""") to
            "Too many attempts. Try again in $1 seconds",
    )

    /** Stored result and notification text written earlier. */
    private val FRAGMENTS: List<Pair<Regex, String>> = listOf(
        Regex("""Impor sesi berjalan · mulai """) to
            "Session import running · started ",
        Regex("""Impor sesi berjalan · (\d+) dari (\d+) · """) to
            "Session import running · $1 of $2 · ",
        Regex("""(\d+) sesi dipulihkan dari (\d+) di file""") to
            "$1 of $2 sessions in the file restored",
        Regex("""(\d+) terbaca dari server""") to
            "$1 read from the server",
        Regex("""(\d+) sesi perlu login ulang: """) to
            "$1 sessions need signing in again: ",
        Regex("""(\d+) sesi gagal dibaca dari server: """) to
            "$1 sessions could not be read from the server: ",
        Regex("""(\d+) sesi tidak terpulihkan""") to
            "$1 sessions not restored",
        Regex("""(\d+) akun tidak ada di perangkat""") to
            "$1 accounts not on this device",
        Regex("""(\d+) akun ditambah, (\d+) diperbarui, (\d+) gagal""") to
            "$1 accounts added, $2 updated, $3 failed",
        Regex("""(\d+) akun ditambah, (\d+) diperbarui""") to
            "$1 accounts added, $2 updated",
        Regex("""Impor cadangan sebagian""") to "Backup partly imported",
        Regex("""Membaca semua akun dari server\.""") to
            "Reading all accounts from the server.",
        Regex("""Membaca semua akun dari server satu per satu\.""") to
            "Reading all accounts from the server.",
        Regex("""Impor sesi sebagian""") to "Sessions partly imported",
        Regex("""Impor sesi berhasil""") to "Sessions imported",
        Regex("""Impor cadangan berhasil""") to "Backup imported",
        Regex("""Gagal impor sesi""") to "Session import failed",
        Regex("""Gagal impor""") to "Import failed",
        Regex("""Password salah atau file sesi tidak valid""") to
            "Wrong password, or that session file is not valid",
        Regex("""File cadangan tidak valid""") to
            "That backup file is not valid",
        Regex("""File tidak bisa dibaca""") to
            "That file could not be read",
        Regex("""Pengingat cadangan""") to "Backup reminder",
        Regex("""Cadangan berhasil dibuat""") to "Backup created",
        Regex("""Sinkronisasi gagal dijadwalkan""") to
            "Sync could not be scheduled",
        Regex("""Sinkronisasi gagal""") to "Sync failed",
        Regex("""Pemeriksaan gagal""") to "Failed checks",
        Regex("""Sesi perlu login ulang""") to
            "Session needs signing in again",
        Regex("""Sesi akun tidur berakhir""") to
            "A sleeping account session ended",
        Regex("""Berhasil · """) to "Done · ",
        Regex("""Gagal · """) to "Failed · ",
        Regex("""· Berhasil (\d+)""") to "· Done $1",
        Regex("""· Gagal (\d+)""") to "· Failed $1",
        Regex("""· Penyebab: """) to "· Reason: ",
        Regex("""Penyebab: """) to "Reason: ",
        Regex("""Buka kunci PIN""") to "Unlock with PIN",
        Regex("""Buka kunci perangkat""") to "Unlock with device",
        // Stored Indonesian dates, e.g. 23 Des 2026.
        Regex("""(\d{1,2}) Mei (\d{4})""") to "$1 May $2",
        Regex("""(\d{1,2}) Agu (\d{4})""") to "$1 Aug $2",
        Regex("""(\d{1,2}) Okt (\d{4})""") to "$1 Oct $2",
        Regex("""(\d{1,2}) Des (\d{4})""") to "$1 Dec $2",
    )

    private val WORDS: List<Pair<Regex, String>> = listOf(
        Regex("""\bAktif\b""") to "active",
        Regex("""\bTidur\b""") to "asleep",
        Regex("""\bMati\b""") to "dead",
        Regex("""\bNama\b""") to "Name",
        Regex("""\bPerhatian\b""") to "Needs attention",
    )
}
