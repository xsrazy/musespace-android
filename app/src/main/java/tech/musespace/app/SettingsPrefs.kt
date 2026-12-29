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
import androidx.appcompat.app.AppCompatDelegate

/**
 * Everything on the Settings screen, persisted in SharedPreferences.
 * The theme choice is applied app-wide through AppCompatDelegate;
 * the rest are read by the screens that care about them (the reply
 * notification gate reads [notifyDone], the text scale is applied by
 * the dashboard/settings builders).
 */
object SettingsPrefs {

    private const val PREFS_NAME = "muse_settings"

    const val THEME_LIGHT = "terang"
    const val THEME_DARK = "gelap"
    const val THEME_SYSTEM = "sistem"

    const val FREQ_OFTEN = "sering"
    const val FREQ_NORMAL = "normal"
    const val FREQ_LOW = "hemat"

    const val LANG_ID = "id"
    const val LANG_EN = "en"
    /** Follow the phone language (1.6.0 language page). */
    const val LANG_SYSTEM = "sistem"

    const val TEXT_SMALL = "kecil"
    const val TEXT_LARGE = "besar"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Build 88: wrong-typed legacy values degrade to default.
    private fun safeBoolean(context: Context, key: String, def: Boolean): Boolean =
        try { prefs(context).getBoolean(key, def) } catch (_: ClassCastException) { def }
    private fun safeString(context: Context, key: String, def: String?): String? =
        try { prefs(context).getString(key, def) } catch (_: ClassCastException) { def }
    private fun safeInt(context: Context, key: String, def: Int): Int =
        try { prefs(context).getInt(key, def) } catch (_: ClassCastException) { def }
    private fun safeLong(context: Context, key: String, def: Long): Long =
        try { prefs(context).getLong(key, def) } catch (_: ClassCastException) { def }

    fun isAppLock(context: Context): Boolean =
        safeBoolean(context, "app_lock", false)

    fun setAppLock(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("app_lock", value).apply()

    fun isAutoSleep(context: Context): Boolean =
        safeBoolean(context, "auto_sleep", true)

    fun setAutoSleep(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("auto_sleep", value).apply()

    fun isNotifyDone(context: Context): Boolean =
        safeBoolean(context, "notify_done", true)

    fun setNotifyDone(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("notify_done", value).apply()

    /**
     * Quota alerts (v1.5.16): the weekly-limit and extra-token
     * warnings, gated by this switch AND by the master
     * [isNotifyDone] switch above it on the Notifications page.
     */
    fun isQuotaAlerts(context: Context): Boolean =
        safeBoolean(context, "quota_alerts", true)

    fun setQuotaAlerts(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("quota_alerts", value).apply()

    const val AB_FREQ_DAILY = "harian"
    const val AB_FREQ_WEEKLY = "mingguan"

    /**
     * Auto backup (v1.5.16): off until the owner turns it on
     * in Account Backup. While off, no backup alarm is armed
     * and the receiver does nothing.
     */
    fun isAutoBackup(context: Context): Boolean =
        safeBoolean(context, "auto_backup", false)

    fun setAutoBackup(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("auto_backup", value).apply()

    fun autoBackupFreq(context: Context): String =
        safeString(context, "auto_backup_freq", AB_FREQ_WEEKLY)
            ?: AB_FREQ_WEEKLY

    fun setAutoBackupFreq(context: Context, value: String) =
        prefs(context).edit().putString("auto_backup_freq", value).apply()

    /** When the last automatic (or Back up now) backup was
     *  written, epoch ms; 0 when none ever ran. */
    fun autoBackupLastAt(context: Context): Long =
        safeLong(context, "auto_backup_last", 0L)

    fun setAutoBackupLastAt(context: Context, value: Long) =
        prefs(context).edit().putLong("auto_backup_last", value).apply()

    /**
     * When the last session export was written (v1.5.35),
     * epoch ms; 0 when no session file was ever exported.
     * Drives the "Ekspor terakhir" row in Account Backup.
     */
    fun sessionExportLastAt(context: Context): Long =
        safeLong(context, "session_export_last", 0L)

    fun setSessionExportLastAt(context: Context, value: Long) =
        prefs(context).edit().putLong("session_export_last", value).apply()

    /** How many sessions the last export saved (v1.5.36); 0
     *  when no session file was ever exported. Shown under
     *  the "Ekspor terakhir" row next to its stamp. */
    fun sessionExportLastCount(context: Context): Int =
        safeInt(context, "session_export_last_count", 0)

    fun setSessionExportLastCount(context: Context, value: Int) =
        prefs(context).edit().putInt("session_export_last_count", value).apply()

    /**
     * Session export reminder (v1.5.36): while on, the app
     * reminds the owner to refresh the session file once it
     * is older than [sessionReminderIntervalDays]. On by
     * default, matching the approved mockup; it stays quiet
     * until a session file was exported at least once, so a
     * fresh install never hears about it.
     */
    fun isSessionReminder(context: Context): Boolean =
        safeBoolean(context, "session_reminder", true)

    fun setSessionReminder(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("session_reminder", value).apply()

    /** Reminder interval in days (v1.5.36): 7, 14 or 30. */
    fun sessionReminderIntervalDays(context: Context): Int =
        safeInt(context, "session_reminder_days", 14)

    fun setSessionReminderIntervalDays(context: Context, value: Int) =
        prefs(context).edit().putInt("session_reminder_days", value).apply()

    /** When the last session-export reminder was posted
     *  (v1.5.36), epoch ms; 0 when none ever fired. Throttles
     *  the reminder to at most once a day while the export
     *  stays stale, so it nudges without nagging. */
    fun sessionReminderLastAt(context: Context): Long =
        safeLong(context, "session_reminder_last", 0L)

    fun setSessionReminderLastAt(context: Context, value: Long) =
        prefs(context).edit().putLong("session_reminder_last", value).apply()

    fun checkFreq(context: Context): String =
        safeString(context, "check_freq", FREQ_NORMAL) ?: FREQ_NORMAL

    fun setCheckFreq(context: Context, value: String) =
        prefs(context).edit().putString("check_freq", value).apply()

    /** Build 96: perintah user warna utama biru tema terang.
     *  Default baru build 95 tidak menimpa pilihan tersimpan
     *  lama (ungu + gelap/sistem), jadi migrasi sekali ini
     *  memaksa terang + biru. Sesudahnya user bebas ganti
     *  lagi di Pengaturan; akun/sesi tidak disentuh. */
    fun ensureBlueLightMigration(context: Context) {
        val p = prefs(context)
        if (p.getBoolean("blue_light_v96", false)) return
        p.edit().putBoolean("blue_light_v96", true)
            .putString("theme", THEME_LIGHT)
            .putString("accent", ACCENT_BLUE).commit()
        applyTheme(THEME_LIGHT)
    }

    fun theme(context: Context): String =
        safeString(context, "theme", THEME_LIGHT) ?: THEME_LIGHT

    fun setTheme(context: Context, value: String) {
        prefs(context).edit().putString("theme", value).apply()
        applyTheme(value)
    }

    /** Pushes a stored theme choice into AppCompatDelegate. */
    fun applyStoredTheme(context: Context) = applyTheme(theme(context))

    private fun applyTheme(value: String) {
        val mode = when (value) {
            THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    /** The stored choice: LANG_ID, LANG_EN, or LANG_SYSTEM. */
    fun languageMode(context: Context): String =
        safeString(context, "language", LANG_ID) ?: LANG_ID

    /**
     * The effective language, LANG_ID or LANG_EN. LANG_SYSTEM
     * resolves from the phone locale (Indonesian locales get
     * Indonesian, everything else English, the two languages
     * the app ships). Existing callers such as Strings.of keep
     * working unchanged.
     */
    fun language(context: Context): String = when (languageMode(context)) {
        LANG_EN -> LANG_EN
        LANG_SYSTEM -> {
            val locales = context.resources.configuration.locales
            val lang = if (locales.isEmpty) "" else locales[0].language
            if (lang == "id" || lang == "in") LANG_ID else LANG_EN
        }
        else -> LANG_ID
    }

    fun setLanguage(context: Context, value: String) =
        prefs(context).edit().putString("language", value).apply()

    /**
     * Delete-all-data wipe of the settings store. Everything
     * goes, then fresh-install defaults that must not route
     * back into the old onboarding are written explicitly:
     * onboarding counts as seen and the language follows the
     * phone until the owner picks one again.
     */
    fun clearAllForWipe(context: Context) {
        prefs(context).edit().clear()
            .putBoolean("onboarding_seen", true)
            .putString("language", LANG_ID)
            .commit()
    }

    /**
     * First-install language (v1.5.29, owner's order): whoever
     * installs the app for the first time gets English. Runs
     * once, before language() is first read: if no language was
     * ever stored, store English on a true fresh install
     * (onboarding not seen yet) and Indonesian on an existing
     * install being upgraded (onboarding already seen), so
     * upgraders who never picked a language stay on Indonesian.
     * A language the user picked in Settings is never touched.
     */
    fun ensureFirstInstallLanguage(context: Context) {
        val p = prefs(context)
        if (p.contains("language")) return
        val value = if (isOnboardingSeen(context)) LANG_ID else LANG_EN
        p.edit().putString("language", value).apply()
    }

    /**
     * The stored text size (v1.5.27): the Text Size row was
     * removed from Settings and the owner picks Kecil/Standar/Besar in Pengaturan tambahan.
     * This always returns [TEXT_SMALL] no matter what an older
     * install stored, so no screen can ever scale up again.
     * [TEXT_LARGE] stays as a constant only because older
     * installs may still hold the value; it is never applied.
     */
    fun textSize(context: Context): String =
        safeString(context, "text_size", TEXT_SMALL) ?: TEXT_SMALL

    fun setTextSize(context: Context, value: String) =
        prefs(context).edit().putString("text_size", value).apply()

    /** Multiplier applied to the main text sizes (v1.5.27):
     *  0.92 Kecil, 1.0 Standar, 1.12 Besar. The reset label's own local
     *  1.15 factor (English, v1.5.27 option B) lives in the
     *  label code, not here. */
    fun textScale(context: Context): Float = when (textSize(context)) {
        TEXT_SMALL -> 0.92f
        TEXT_LARGE -> 1.12f
        else -> 1.0f
    }

    // ------------------------------------------------------ v1.5.17

    const val ACCENT_BLUE = "biru"
    const val ACCENT_PURPLE = "ungu"
    const val ACCENT_GREEN = "hijau"
    const val ACCENT_ORANGE = "oranye"
    const val ACCENT_RED = "merah"
    const val ACCENT_PINK = "pink"
    const val ACCENT_CYAN = "cyan"
    const val ACCENT_YELLOW = "kuning"
    const val ACCENT_INDIGO = "indigo"
    const val ACCENT_TEAL = "teal"
    const val ACCENT_CUSTOM = "kustom"

    /**
     * Accent colour key (v1.5.17, ten colours + a custom one
     * since v1.5.18): one of the ACCENT_ constants above.
     * [Palette] resolves the key to the actual colours; blue
     * stays the default, exactly the Muse blue the app
     * always used.
     */
    fun accent(context: Context): String =
        safeString(context, "accent", ACCENT_BLUE) ?: ACCENT_BLUE

    fun setAccent(context: Context, value: String) =
        prefs(context).edit().putString("accent", value).apply()

    /**
     * The custom accent colour (v1.5.18): the ARGB value the
     * owner picked in the Theme page's colour picker, used
     * whenever [accent] is [ACCENT_CUSTOM]. Defaults to the
     * Muse blue until a colour is picked.
     */
    fun customAccentColor(context: Context): Int =
        safeInt(context, 
            "accent_custom_color", Palette.rgb(0x00, 0x82, 0xFB),
        )

    fun setCustomAccentColor(context: Context, value: Int) =
        prefs(context).edit().putInt("accent_custom_color", value).apply()

    /**
     * Privacy mode (v1.5.17): while on, the dashboard hides
     * every quota number (the weekly percentage and the token
     * figures); bars and names stay visible.
     */
    fun isPrivacyMode(context: Context): Boolean =
        safeBoolean(context, "privacy_mode", false)

    fun setPrivacyMode(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("privacy_mode", value).apply()

    /** First-open guide (v1.5.17): shown once, then never again. */
    fun isOnboardingSeen(context: Context): Boolean =
        safeBoolean(context, "onboarding_seen", false)

    fun setOnboardingSeen(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("onboarding_seen", value).apply()
}
