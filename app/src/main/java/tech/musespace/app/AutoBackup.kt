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

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream

/**
 * The backup file builder, shared by the manual export and
 * the automatic backup (v1.5.16): one builder, so an automatic
 * backup is byte-for-byte the same format version 2 file the
 * export produces and the import already reads (accounts with
 * their meta, plus the dashboard profile photos as base64).
 * Sessions are never part of it.
 */
object BackupJson {

    fun passwordAcceptable(password: String?): Boolean =
        (password?.length ?: 0) >= 8

    fun isPasswordProtected(text: String): Boolean = try {
        val o = JSONObject(text)
        o.optString("format", "") == SessionCrypto.FORMAT
    } catch (_: Exception) {
        false
    }

    /** Baca file impor dengan batas 32 MB; null = terlalu besar. */
    fun readImportTextLimited(input: InputStream): String? {
        val limit = 32 * 1024 * 1024
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    fun build(context: Context): String {
        val accounts = AccountStore.load(context)
        val root = JSONObject().apply {
            put("app", "MuseSpace")
            // Backup format version 2 (v1.5.7): adds the
            // "photos" map below; every v1 field is unchanged.
            put("version", 2)
            val list = JSONArray()
            accounts.forEach { (slotId, name) ->
                val entry = JSONObject().apply {
                    put("slot", slotId)
                    put("name", name)
                    val meta = AccountMetaStore.get(context, slotId)
                    put("meta", meta.toJson())
                    meta.email?.let { put("email", it) }
                }
                list.put(entry)
            }
            put("accounts", list)
            // Dashboard profile photos, one base64 JPEG per
            // slot that has one, keyed by the slot id used in
            // the accounts list above.
            val photos = JSONObject()
            accounts.forEach { (slotId, _) ->
                val file = AccountPhotos.file(context, slotId)
                if (file.exists()) {
                    try {
                        photos.put(
                            slotId,
                            Base64.encodeToString(
                                file.readBytes(), Base64.NO_WRAP,
                            ),
                        )
                    } catch (_: Exception) {
                        // A single unreadable photo never sinks
                        // the whole backup.
                    }
                }
            }
            put("photos", photos)
            // riwayat snapshot pemakaian token
            // ikut backup supaya statistik tidak mulai nol
            // di perangkat atau paket baru. Field tambahan,
            // versi format tetap 2, app lama mengabaikannya.
            put("usageHistory", UsageHistoryStore.exportJson(context))
        }
        return root.toString(2)
    }
}

/**
 * The automatic backup itself (v1.5.16): one rolling file in
 * the phone's public Downloads folder, overwritten by every
 * run, in the exact export format above, so the file imports
 * back through the ordinary import flow unchanged and the
 * owner can see and grab it from Downloads. The last-run
 * stamp lives in [SettingsPrefs] and drives the backup page's
 * "Last backup" row.
 *
 * v1.5.30 (second rebuild): the file moved out of the app's
 * private storage (filesDir/autobackup, invisible in a file
 * manager) into Downloads on the owner's order ("file
 * backupnya simpen di folder download masing-masing user
 * aja"). API 29+ writes through MediaStore (no permission
 * needed for the app's own entry); API 28 writes the public
 * Downloads file directly. The old private file is never
 * written again; [delete] removes it too when it is still
 * there.
 */
object AutoBackup {

    const val FILE_NAME = "musespace-autobackup.json"
    private const val MIME_TYPE = "application/json"

    /**
     * The pre-Downloads private location. Only ever deleted
     * (migration/wipe), never written again.
     */
    private fun legacyFile(context: Context): File =
        File(
            File(context.applicationContext.filesDir, "autobackup"),
            FILE_NAME,
        )

    /**
     * Writes a fresh backup to the public Downloads folder,
     * replacing the previous one. Returns false on any
     * failure; nothing is stamped then.
     */
    /** Salin autobackup lama ke folder backups/ yang masuk
     *  root FileProvider supaya bisa dibagikan. */
    fun shareableLegacyFile(context: Context): File? {
        val legacy = legacyFile(context)
        if (!legacy.exists()) return null
        return try {
            val dir = File(context.applicationContext.filesDir, "backups")
            dir.mkdirs()
            val out = File(dir, FILE_NAME)
            legacy.copyTo(out, overwrite = true)
            out
        } catch (_: Exception) {
            null
        }
    }

    fun write(context: Context, text: String): Boolean =
        writeNamed(context, FILE_NAME, text) != null

    /**
     * The same Downloads write for a named file (v1.5.35):
     * the session export writes musespace-sessions.enc
     * through this route, so it lands in Downloads exactly
     * like the automatic backup. Returns the MediaStore Uri
     * of the written file, or null on any failure.
     */
    fun writeNamed(context: Context, fileName: String, text: String): Uri? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeViaMediaStore(context, fileName, text)
            } else {
                writeDirectDownload(context, fileName, text)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeViaMediaStore(context: Context, fileName: String, text: String): Uri? {
        val resolver = context.applicationContext.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        // One rolling file: drop any previous entry with our
        // name first, so a run never leaves two copies behind.
        try {
            resolver.delete(
                collection,
                "${MediaStore.Downloads.DISPLAY_NAME}=?",
                arrayOf(fileName),
            )
        } catch (_: Exception) {
            // Best effort; the insert below still replaces it.
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, MIME_TYPE)
            put(
                MediaStore.Downloads.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS,
            )
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use {
                it.write(text.toByteArray(Charsets.UTF_8))
            } ?: return null
        } catch (_: Exception) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            return null
        }
        // Publish the finished file.
        val done = ContentValues().apply {
            put(MediaStore.Downloads.IS_PENDING, 0)
        }
        try {
            resolver.update(uri, done, null, null)
        } catch (_: Exception) {
        }
        return uri
    }

    private fun writeDirectDownload(context: Context, fileName: String, text: String): Uri? {
        // API 28 and below: no scoped storage, the public
        // Downloads folder is a plain directory. Needs
        // WRITE_EXTERNAL_STORAGE (declared maxSdkVersion 28);
        // without the grant the write fails and runNow
        // reports it instead of stamping a backup that
        // never landed.
        val dir = Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS,
        )
        val file = File(dir, fileName)
        JsonFileStore.write(file, text)
        return Uri.fromFile(file)
    }

    /**
     * Deletes the Downloads backup entry (and the legacy
     * private file when it is still there). Best effort;
     * used by the delete-all-data wipe.
     */
    fun delete(context: Context) {
        deleteNamed(context, FILE_NAME)
        try {
            legacyFile(context).delete()
        } catch (_: Exception) {
        }
    }

    /**
     * Deletes one named Downloads entry (v1.5.35): the
     * delete-all-data wipe removes the session export
     * through this too, so no encrypted session file is
     * left behind after a wipe.
     */
    fun deleteNamed(context: Context, fileName: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    context.applicationContext.contentResolver.delete(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        "${MediaStore.Downloads.DISPLAY_NAME}=?",
                        arrayOf(fileName),
                    )
                } catch (_: Exception) {
                    // Best effort.
                }
            } else {
                try {
                    val dir = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS,
                    )
                    File(dir, fileName).delete()
                } catch (_: Exception) {
                    // Best effort.
                }
            }
        } catch (_: Exception) {
            // Best effort.
        }
    }

    /**
     * Writes a fresh backup now and stamps the time. Used by
     * the scheduled receiver and by the page's Back up now
     * button alike. Returns false on any failure; the stamp
     * only moves on success.
     */
    fun runNow(context: Context): Boolean {
        return try {
            val text = BackupJson.build(context)
            if (!write(context, text)) return false
            SettingsPrefs.setAutoBackupLastAt(
                context, System.currentTimeMillis(),
            )
            true
        } catch (_: Exception) {
            false
        }
    }
}

/**
 * Arms the automatic backup (v1.5.16). The scheduling follows
 * the app's proven AlarmManager chain pattern (the same shape
 * as UnreadScheduler): one inexact alarm at a time, and each
 * firing schedules the next, so no new dependency was needed
 * and the job stops entirely while the toggle is off.
 * WorkManager was considered and set aside: this project's
 * build environment cannot fetch new dependency graphs (the
 * SwipeRefreshLayout artifact already needs a checked-in
 * mirror), while the AlarmManager chain is proven in this
 * codebase since v1.2.
 */
object AutoBackupScheduler {

    const val ACTION_AUTO_BACKUP = "tech.musespace.app.action.AUTO_BACKUP"
    private const val REQUEST_CODE = 9700

    fun intervalMs(context: Context): Long =
        if (SettingsPrefs.autoBackupFreq(context) ==
            SettingsPrefs.AB_FREQ_DAILY
        ) {
            24 * 3_600_000L
        } else {
            7 * 24 * 3_600_000L
        }

    /** Arms the next run when the toggle is on, disarms fully
     *  when it is off. Called on every toggle or frequency
     *  change and after a reboot. */
    fun reschedule(context: Context) {
        if (SettingsPrefs.isAutoBackup(context)) {
            scheduleNext(context)
        } else {
            cancel(context)
        }
    }

    fun scheduleNext(context: Context) {
        val pending = pendingIntent(context, create = true) ?: return
        val alarms = context.getSystemService(AlarmManager::class.java)
            ?: return
        val trigger = System.currentTimeMillis() + intervalMs(context)
        try {
            alarms.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, trigger, pending,
            )
        } catch (_: Exception) {
            // Best effort; the next toggle or reboot re-arms.
        }
    }

    fun cancel(context: Context) {
        val pending = pendingIntent(context, create = false) ?: return
        val alarms = context.getSystemService(AlarmManager::class.java)
            ?: return
        try {
            alarms.cancel(pending)
        } catch (_: Exception) {
            // Nothing to cancel.
        }
    }

    private fun pendingIntent(
        context: Context,
        create: Boolean,
    ): PendingIntent? {
        val intent = Intent(context, AutoBackupReceiver::class.java)
            .setAction(ACTION_AUTO_BACKUP)
        val flags = if (create) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return try {
            PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * One automatic backup run: writes the rolling file off the
 * main thread, then chains the next alarm. Does nothing at
 * all while the toggle is off, so a stale alarm left over
 * from before an opt-out can never write a backup.
 */
class AutoBackupReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AutoBackupScheduler.ACTION_AUTO_BACKUP) return
        if (!SettingsPrefs.isAutoBackup(context)) return
        val appContext = context.applicationContext
        val pending = goAsync()
        Thread {
            try {
                AutoBackup.runNow(appContext)
            } catch (_: Exception) {
                // A failed run retries at the next interval.
            }
            try {
                AutoBackupScheduler.scheduleNext(appContext)
            } catch (_: Exception) {
                // A reboot re-arms the chain (see BootReceiver).
            }
            pending.finish()
        }.start()
    }
}
