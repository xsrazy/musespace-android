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
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Background "new reply" detection (v1.2).
 *
 * There are no unread counters anywhere in the UI anymore. Instead,
 * each account slot gets its own checker service running in that
 * slot's process (":acc_01" .. ":acc_100"), because only that process
 * can open a WebView on the account's own profile directory. The
 * service briefly loads muse.ai off-screen, scans the sidebar DOM
 * for the blue unread dot next to chat/channel names, and compares
 * the dotted titles with the ones seen on the previous check. A
 * title that newly carries a dot raises a notification naming the
 * chat and the account; tapping it opens that account's session.
 *
 * Scheduling is a self-perpetuating AlarmManager chain driven by the
 * "Pemeriksaan pesan baru" setting (Sering 15 min, Normal 1 jam,
 * Hemat 4 jam). Everything here is best effort: a check that cannot
 * run (no profile yet, page changed shape, process killed) simply
 * reschedules and stays quiet.
 *
 * Since v1.4 the same visit also loads the account's subscription
 * page and reads the usage figures printed there (percentages and
 * the total remaining tokens), so the dashboard's "Sisa %" can show
 * real numbers instead of nothing. That reading is best effort in
 * exactly the same way: when nothing parseable is found, the
 * previously stored values are kept untouched.
 *
 * v1.5 recalibrates that reader against the real page: the usage
 * figures live on the settings page ("Penggunaan" section), printed
 * in the account's own language - Indonesian accounts show
 * "% digunakan" and "(sisa 1 M token)". The usage phase now probes
 * the settings page first, then the subscriptions page, the parser
 * maps each figure to the segment it belongs to (weekly limit vs.
 * additional tokens), and the read no longer depends on the reply
 * notification toggle: only the notifications themselves do.
 *
 * v1.5.1: the usage phase no longer depends on the sidebar scan
 * completing - a phase watchdog starts it after 30 seconds in the
 * sidebar phase, a failed sidebar evaluation falls through to it,
 * and it starts at most once per visit however it is reached.
 *
 * v1.5.2: the usage phase stops guessing URLs first. It reloads
 * the account's home page and clicks the settings control that is
 * actually on the page (href, label or aria-label mentioning
 * "settings" / "pengaturan"), then, if the figures are not on the
 * page that opens, clicks the usage / subscription entry inside
 * the settings page. Only when the whole click path fails does it
 * fall back to probing the settings and subscription URLs
 * directly, as before. Every attempt that reaches the usage phase
 * records its outcome in [UsageDiagStore] (time, account, route
 * taken, result or failure reason), and the About dialog shows
 * that record, so a phone-side failure says where it stopped
 * instead of failing silently.
 *
 * v1.5.3: the usage phase stops depending on rendered pages as
 * its first move. Route one asks the app itself: from inside the
 * account's own signed-in home page it calls the page's
 * subscription server action (a Next.js server action whose id
 * is discovered at runtime from the page's own script bundles,
 * with a pinned fallback id) and parses the subscription object
 * out of the streamed response - no menu is opened and nothing
 * depends on what the settings page happens to render. Route
 * two is a guided click through the real dialog: the dock's
 * "more" button, the Settings item in its menu, the General tab,
 * and then only the usage segment of the visible dialog is read
 * with the same bilingual parser. The v1.5 URL probes remain as
 * the last resort. The diagnostic record now also keeps a short
 * per-route failure list, so the About note can say how each
 * route ended, not just the last one.
 *
 * v1.5.4: the usage phase is REMOVED from this background check.
 * Quota reads are automatic since v1.5.31, never the app's
 * timer: the usage reader lives in [UsageReader] and runs only
 * inside a session the user opened (whenever its page finishes
 * loading and no read has completed yet, so a fresh login is
 * detected once the app page settles) or from the dashboard's
 * one-at-a-time queue. The background services below do the
 * sidebar scan and nothing else - they never read usage and
 * never write [UsageDiagStore] records. The dashboard no longer
 * kicks checks for accounts whose reading is missing or stale
 * either. [UsageDiagStore] is keyed per account, so one
 * account's check can never overwrite another account's record
 * again.
 */

/** Per-account record of which sidebar titles carried a blue dot. */
object UnreadStore {

    private const val PREFS_NAME = "muse_unread_state"
    private const val KEY_SEEN_PREFIX = "seen_"
    private const val KEY_BASE_PREFIX = "base_"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun seen(context: Context, slotId: String): Set<String> {
        val raw = prefs(context).getString(KEY_SEEN_PREFIX + slotId, null)
            ?: return emptySet()
        if (raw.isEmpty()) return emptySet()
        return raw.split('\n').filter { it.isNotBlank() }.toSet()
    }

    fun hasBaseline(context: Context, slotId: String): Boolean =
        prefs(context).getBoolean(KEY_BASE_PREFIX + slotId, false)

    fun store(context: Context, slotId: String, titles: Collection<String>) {
        prefs(context).edit()
            .putString(KEY_SEEN_PREFIX + slotId, titles.joinToString("\n"))
            .putBoolean(KEY_BASE_PREFIX + slotId, true)
            .apply()
    }

    fun clear(context: Context, slotId: String) {
        prefs(context).edit()
            .remove(KEY_SEEN_PREFIX + slotId)
            .remove(KEY_BASE_PREFIX + slotId)
            .apply()
    }

    fun clearAll(context: Context) {
        prefs(context).edit().clear().apply()
    }
}

/**
 * The most recent usage-check outcome PER ACCOUNT (v1.5.2 had one
 * global record; v1.5.4 keys every record by slot), kept so the
 * About dialog can show where an account's last read stopped.
 * Written only by [UsageReader] - that is, only by checks the
 * user set in motion by opening a session or tapping "Check
 * quota" - and read by the settings screen; a plain diagnostic
 * note, never used to drive behaviour. Records written by
 * v1.5.3 and earlier used unsuffixed keys and are simply never
 * read again.
 *
 * Since v1.5.13 the record lives in a JSON file per slot under
 * filesDir and is read fresh from disk, for the same reason as
 * [AccountMetaStore]: the writer runs in the account's process
 * and the reader (the settings screen) in the main process, and
 * SharedPreferences never crosses that boundary reliably. The
 * preferences copy stays as a legacy fallback/mirror. Since
 * v1.5.13 the record also carries the plan name and reset date
 * VALUES the reading found, not just that they were found.
 */
object UsageDiagStore {

    data class Record(
        val timeMs: Long,
        val accountName: String,
        /** "server-action", "dialog-click", "click" (pre-1.5.3),
         *  "url-settings" or "url-subscriptions". */
        val route: String,
        val ok: Boolean,
        val tokensLeft: String?,
        val remainingPct: Int?,
        /** Failure key when [ok] is false; see Strings.diagFailureLabel. */
        val reason: String?,
        /**
         * Per-route failure list (v1.5.3), machine form:
         * "route=reason;route=reason" for every route that was
         * tried and produced nothing usable before the recorded
         * outcome. Null when no earlier route failed.
         */
        val detail: String? = null,
        /**
         * Whether the final reading carried a plan name
         * (v1.5.10). Records written before v1.5.10 simply
         * read back as false.
         */
        val planFound: Boolean = false,
        /** Whether the final reading carried a weekly reset
         *  date (v1.5.10). */
        val resetFound: Boolean = false,
        /**
         * The subscription object's leaf key paths seen by the
         * server-action parser on this check (v1.5.10), joined
         * with ";" and capped at 1500 chars; key names only,
         * never values. Null when no subscription object was
         * read.
         */
        val subKeys: String? = null,
        /**
         * The plan name the final reading actually carried
         * (v1.5.13), so the About page can show the value
         * itself, not just that one was found. Null when the
         * reading carried none, and for records written
         * before v1.5.13.
         */
        val planValue: String? = null,
        /**
         * The weekly reset date the final reading actually
         * carried (v1.5.13), in the display form stored for
         * the card ("Dec 9"). Null like [planValue].
         */
        val resetValue: String? = null,
    )

    private const val PREFS_NAME = "muse_usage_diag"
    // Every key carries the slot id as a suffix, so accounts keep
    // separate records ("time_ms_acc_01", "time_ms_acc_02", ...).
    private const val KEY_TIME = "time_ms_"
    private const val KEY_ACCOUNT = "account_"
    private const val KEY_ROUTE = "route_"
    private const val KEY_OK = "ok_"
    private const val KEY_TOKENS = "tokens_left_"
    private const val KEY_PCT = "remaining_pct_"
    private const val KEY_REASON = "reason_"
    private const val KEY_DETAIL = "detail_"
    private const val KEY_PLAN_FOUND = "plan_found_"
    private const val KEY_RESET_FOUND = "reset_found_"
    private const val KEY_SUBKEYS = "sub_keys_"
    private const val KEY_PLAN_VALUE = "plan_value_"
    private const val KEY_RESET_VALUE = "reset_value_"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The record's JSON file (v1.5.13, see the class doc). */
    private fun diagFile(context: Context, slotId: String): File =
        File(
            File(context.applicationContext.filesDir, "usage_diag"),
            "$slotId.json",
        )

    private fun Record.toJson(): org.json.JSONObject =
        org.json.JSONObject().apply {
            put("timeMs", timeMs)
            put("accountName", accountName)
            put("route", route)
            put("ok", ok)
            if (tokensLeft != null) put("tokensLeft", tokensLeft)
            if (remainingPct != null) put("remainingPct", remainingPct)
            if (reason != null) put("reason", reason)
            if (detail != null) put("detail", detail)
            put("planFound", planFound)
            put("resetFound", resetFound)
            if (subKeys != null) put("subKeys", subKeys)
            if (planValue != null) put("planValue", planValue)
            if (resetValue != null) put("resetValue", resetValue)
        }

    private fun recordFromJson(json: org.json.JSONObject): Record =
        Record(
            timeMs = json.optLong("timeMs", 0L),
            accountName = json.optString("accountName", ""),
            route = json.optString("route", ""),
            ok = json.optBoolean("ok", false),
            tokensLeft = if (json.has("tokensLeft")) {
                json.optString("tokensLeft")
            } else {
                null
            },
            remainingPct = if (json.has("remainingPct")) {
                json.optInt("remainingPct")
            } else {
                null
            },
            reason = if (json.has("reason")) {
                json.optString("reason")
            } else {
                null
            },
            detail = if (json.has("detail")) {
                json.optString("detail")
            } else {
                null
            },
            planFound = json.optBoolean("planFound", false),
            resetFound = json.optBoolean("resetFound", false),
            subKeys = if (json.has("subKeys")) {
                json.optString("subKeys")
            } else {
                null
            },
            planValue = if (json.has("planValue")) {
                json.optString("planValue").ifBlank { null }
            } else {
                null
            },
            resetValue = if (json.has("resetValue")) {
                json.optString("resetValue").ifBlank { null }
            } else {
                null
            },
        )

    fun record(context: Context, slotId: String, record: Record) {
        try {
            JsonFileStore.write(
                diagFile(context, slotId), record.toJson().toString(),
            )
        } catch (_: Exception) {
            // The prefs mirror below still lands the record.
        }
        val editor = prefs(context).edit()
            .putLong(KEY_TIME + slotId, record.timeMs)
            .putString(KEY_ACCOUNT + slotId, record.accountName)
            .putString(KEY_ROUTE + slotId, record.route)
            .putBoolean(KEY_OK + slotId, record.ok)
        if (record.tokensLeft != null) {
            editor.putString(KEY_TOKENS + slotId, record.tokensLeft)
        } else {
            editor.remove(KEY_TOKENS + slotId)
        }
        if (record.remainingPct != null) {
            editor.putInt(KEY_PCT + slotId, record.remainingPct)
        } else {
            editor.remove(KEY_PCT + slotId)
        }
        if (record.reason != null) {
            editor.putString(KEY_REASON + slotId, record.reason)
        } else {
            editor.remove(KEY_REASON + slotId)
        }
        if (record.detail != null) {
            editor.putString(KEY_DETAIL + slotId, record.detail)
        } else {
            editor.remove(KEY_DETAIL + slotId)
        }
        editor.putBoolean(KEY_PLAN_FOUND + slotId, record.planFound)
        editor.putBoolean(KEY_RESET_FOUND + slotId, record.resetFound)
        if (record.subKeys != null) {
            editor.putString(KEY_SUBKEYS + slotId, record.subKeys)
        } else {
            editor.remove(KEY_SUBKEYS + slotId)
        }
        if (record.planValue != null) {
            editor.putString(KEY_PLAN_VALUE + slotId, record.planValue)
        } else {
            editor.remove(KEY_PLAN_VALUE + slotId)
        }
        if (record.resetValue != null) {
            editor.putString(KEY_RESET_VALUE + slotId, record.resetValue)
        } else {
            editor.remove(KEY_RESET_VALUE + slotId)
        }
        editor.apply()
    }

    /** The recorded check for one account, or null if none ran. */
    fun last(context: Context, slotId: String): Record? {
        // v1.5.13: the JSON file first (always current, any
        // process); the preferences copy is the legacy
        // fallback for records written before v1.5.13.
        val raw = JsonFileStore.read(diagFile(context, slotId))
        if (raw != null) {
            try {
                val fromFile = recordFromJson(org.json.JSONObject(raw))
                if (fromFile.timeMs > 0L) return fromFile
            } catch (_: Exception) {
                // Fall through to the preferences copy.
            }
        }
        val p = prefs(context)
        val time = p.getLong(KEY_TIME + slotId, 0L)
        if (time <= 0L) return null
        return Record(
            timeMs = time,
            accountName = p.getString(KEY_ACCOUNT + slotId, "") ?: "",
            route = p.getString(KEY_ROUTE + slotId, "") ?: "",
            ok = p.getBoolean(KEY_OK + slotId, false),
            tokensLeft = p.getString(KEY_TOKENS + slotId, null),
            remainingPct = if (p.contains(KEY_PCT + slotId)) {
                p.getInt(KEY_PCT + slotId, 0)
            } else {
                null
            },
            reason = p.getString(KEY_REASON + slotId, null),
            detail = p.getString(KEY_DETAIL + slotId, null),
            planFound = p.getBoolean(KEY_PLAN_FOUND + slotId, false),
            resetFound = p.getBoolean(KEY_RESET_FOUND + slotId, false),
            subKeys = p.getString(KEY_SUBKEYS + slotId, null),
            planValue = p.getString(KEY_PLAN_VALUE + slotId, null),
            resetValue = p.getString(KEY_RESET_VALUE + slotId, null),
        )
    }

    /** The newest record across all accounts, if any exists. */
    fun newest(context: Context): Record? {
        var best: Record? = null
        for (slot in AccountRegistry.slots) {
            val candidate = last(context, slot.id) ?: continue
            if (best == null || candidate.timeMs > best.timeMs) {
                best = candidate
            }
        }
        return best
    }

    /** Drops one account's record (account deleted). */
    fun remove(context: Context, slotId: String) {
        JsonFileStore.delete(diagFile(context, slotId))
        prefs(context).edit()
            .remove(KEY_TIME + slotId)
            .remove(KEY_ACCOUNT + slotId)
            .remove(KEY_ROUTE + slotId)
            .remove(KEY_OK + slotId)
            .remove(KEY_TOKENS + slotId)
            .remove(KEY_PCT + slotId)
            .remove(KEY_REASON + slotId)
            .remove(KEY_DETAIL + slotId)
            .remove(KEY_PLAN_FOUND + slotId)
            .remove(KEY_RESET_FOUND + slotId)
            .remove(KEY_SUBKEYS + slotId)
            .remove(KEY_PLAN_VALUE + slotId)
            .remove(KEY_RESET_VALUE + slotId)
            .apply()
    }

    fun clearAll(context: Context) {
        try {
            diagFile(context, "x").parentFile
                ?.listFiles()
                ?.forEach { JsonFileStore.delete(it) }
        } catch (_: Exception) {
            // Best effort; the prefs wipe below still runs.
        }
        prefs(context).edit().clear().apply()
    }
}

/** Arms and disarms the per-account check alarms. */
object UnreadScheduler {

    const val ACTION_CHECK = "tech.musespace.app.action.CHECK_UNREAD"
    /** One-off, user-triggered quota read (v1.5.8, card pill tap):
     *  same service, different job - it runs the usage reader
     *  off-screen instead of the sidebar scan and does not touch
     *  the alarm chain. */
    const val ACTION_CHECK_QUOTA = "tech.musespace.app.action.CHECK_QUOTA"
    /**
     * Session backup jobs (v1.5.35): the main process asks
     * each account's own service to read its cookies out
     * (export) or write cookies back in and verify them
     * (import), because only that process can touch the
     * account's WebView profile. The answers travel back
     * through staging files (see SessionStage).
     */
    const val ACTION_EXPORT_SESSION = "tech.musespace.app.action.EXPORT_SESSION"
    const val ACTION_IMPORT_SESSION = "tech.musespace.app.action.IMPORT_SESSION"
    const val EXTRA_SLOT = "check_slot_id"
    private const val REQUEST_BASE = 9000

    fun intervalMs(context: Context): Long = when (SettingsPrefs.checkFreq(context)) {
        SettingsPrefs.FREQ_OFTEN -> 15 * 60_000L
        SettingsPrefs.FREQ_LOW -> 4 * 3_600_000L
        else -> 3_600_000L
    }

    /** Schedules checks for every registered account, cancels the rest. */
    fun scheduleAll(context: Context) {
        val accounts = AccountStore.load(context).map { it.first }.toSet()
        for (slot in AccountRegistry.slots) {
            if (slot.id in accounts) {
                scheduleSlot(context, slot.id)
            } else {
                cancelSlot(context, slot.id)
            }
        }
    }

    fun scheduleSlot(context: Context, slotId: String) {
        val pending = pendingIntent(context, slotId, create = true) ?: return
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val trigger = SystemClock.elapsedRealtime() + intervalMs(context)
        try {
            alarms.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending,
            )
        } catch (_: Exception) {
            // Best effort; the next app open re-arms everything.
        }
    }

    fun cancelSlot(context: Context, slotId: String) {
        val pending = pendingIntent(context, slotId, create = false) ?: return
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        try {
            alarms.cancel(pending)
        } catch (_: Exception) {
            // Nothing to cancel.
        }
    }

    fun cancelAll(context: Context) {
        for (slot in AccountRegistry.slots) cancelSlot(context, slot.id)
    }

    private fun pendingIntent(
        context: Context,
        slotId: String,
        create: Boolean,
    ): PendingIntent? {
        val serviceClass = UnreadCheckServices.classFor(slotId) ?: return null
        val intent = Intent(context, serviceClass)
            .setAction(ACTION_CHECK)
            .putExtra(EXTRA_SLOT, slotId)
        val flags = if (create) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return try {
            PendingIntent.getForegroundService(
                context,
                REQUEST_BASE + AccountRegistry.indexOf(slotId),
                intent,
                flags,
            )
        } catch (_: Exception) {
            null
        }
    }
}

/** Re-arms every account check after a reboot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            UnreadScheduler.scheduleAll(context)
            // v1.5.16: the auto backup chain re-arms too (and
            // stays disarmed while its toggle is off).
            AutoBackupScheduler.reschedule(context)
            // v1.5.36: both reminder chains re-arm too (the
            // session one only while its toggle is on, the
            // reset one only while any account wears the bell).
            SessionReminderScheduler.reschedule(context)
            ResetNotifyScheduler.reschedule(context)
        }
    }
}

/**
 * Base of the per-slot checker services. One subclass per slot lives
 * in UnreadCheckServices.kt, each bound to its slot's process by the
 * manifest, so the WebView it creates reads that account's profile.
 */
abstract class UnreadCheckService : Service() {

    abstract val slotId: String

    private val mainHandler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var running = false
    private var finished = false

    /** The usage reader of a quota-mode run (v1.5.8), if any. */
    private var usageReader: UsageReader? = null

    /** A quota request that arrived while a run was busy: it is
     *  served right after the current run, before stopping. */
    private var quotaQueued = false

    /** The quota reader was started for this run's page. */
    private var quotaReaderStarted = false

    /** Settle debounce for the quota run (v1.5.14): the reader
     *  starts only once the loaded page stops navigating, so a
     *  cold load's intermediate redirect pages cannot wipe the
     *  state the reader stashes on the window. */
    private val quotaSettleRunnable = Runnable { startQuotaReader() }

    /** A main-frame load error was seen during this quota run;
     *  the settle watchdog reads it when it decides the run. */
    private var quotaMainFrameFailed = false
    private var refreshRunId: String = ""
    private var refreshQuiet: Boolean = false
    private var quotaOk: Boolean = false
    private var quotaReason: String? = null
    private var quotaHttp: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNow()
        // Session backup jobs (v1.5.35): one run at a time on
        // this account's profile, like every other job here.
        // A session job that arrives while a run is busy is
        // dropped without an answer; the coordinator retries
        // the slot once (v1.5.36 rebuild 2) before counting
        // it as unread, so a busy service is never called
        // signed out.
        when (intent?.action) {
            UnreadScheduler.ACTION_EXPORT_SESSION -> {
                if (running) return START_NOT_STICKY
                running = true
                runSessionExport()
                return START_NOT_STICKY
            }
            UnreadScheduler.ACTION_IMPORT_SESSION -> {
                if (running) return START_NOT_STICKY
                running = true
                runSessionImport()
                return START_NOT_STICKY
            }
        }
        val quota = intent?.action == UnreadScheduler.ACTION_CHECK_QUOTA
        if (quota) {
            refreshRunId =
                intent?.getStringExtra(RefreshCoordinator.EXTRA_RUN_ID)
                    .orEmpty()
            refreshQuiet = intent?.getBooleanExtra(
                RefreshCoordinator.EXTRA_QUIET, false,
            ) == true
            quotaOk = false
            quotaReason = null
            quotaHttp = 0
        }
        if (running) {
            // One run at a time on this account's profile. A quota
            // request is not dropped: it queues behind the run.
            if (quota) quotaQueued = true
            return START_NOT_STICKY
        }
        running = true
        if (quota) {
            runQuotaCheck()
        } else {
            runCheck()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        usageReader?.cancel()
        usageReader = null
        destroyWebView()
        super.onDestroy()
    }

    private fun startForegroundNow() {
        val index = AccountRegistry.indexOf(slotId).coerceAtLeast(0)
        val notification = NotificationHelper.checkNotification(this)
        try {
            androidx.core.app.ServiceCompat.startForeground(
                this,
                NotificationHelper.CHECK_NOTIFICATION_BASE + index,
                notification,
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else {
                    0
                },
            )
        } catch (_: Exception) {
            try {
                @Suppress("DEPRECATION")
                startForeground(NotificationHelper.CHECK_NOTIFICATION_BASE + index, notification)
            } catch (_: Exception) {
                // If even this fails the check below still runs briefly.
            }
        }
    }

    private fun runCheck() {
        val app = applicationContext
        // Account deleted since the alarm was armed: stop the chain.
        if (AccountStore.nameOf(app, slotId) == null) {
            finish(reschedule = false)
            return
        }
        // Sleeping accounts are skipped (v1.5.8): no sidebar scan
        // while the account sleeps; the chain re-arms as usual, so
        // the first check after the account wakes runs on the
        // normal cadence. (The quota mode below is the one
        // exception: a pill tap reads a sleeping account without
        // waking it, and the account stays asleep.)
        if (AccountMetaStore.get(app, slotId).sleeping) {
            finish(reschedule = true)
            return
        }
        // Note (v1.5): the "Notif jawaban selesai" toggle does not
        // gate the whole visit - it only gates the notifications
        // themselves (see completeCheck), so the seen-baseline
        // bookkeeping stays current either way. Since v1.5.4 the
        // visit is the sidebar scan only; usage figures are read
        // by UsageReader inside user-opened sessions, never here.
        // No WebView profile on disk yet means the account never
        // logged in on this phone; there is nothing to inspect.
        val profile = File(app.dataDir, "app_webview_$slotId")
        if (!profile.exists()) {
            finish(reschedule = true)
            return
        }
        val view = try {
            WebView(app)
        } catch (_: Exception) {
            finish(reschedule = true)
            return
        }
        webView = view
        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
        }
        view.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                // Give the page a moment to render its content.
                mainHandler.postDelayed({ evaluateSidebar() }, 2_500L)
            }
        }
        // Desktop-ish viewport so the sidebar is part of the layout.
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2560, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 1440, 2560)
        view.loadUrl(MuseSessionActivity.HOME_URL)
        // Watchdog: if the sidebar scan has not completed within
        // 30 seconds - slow render, or the JS callback never came
        // back - end the visit quietly; the next alarm retries.
        mainHandler.postDelayed({
            if (!finished) finish(reschedule = true)
        }, 30_000L)
        // Hard cap backstop: never linger longer than ~4 minutes.
        mainHandler.postDelayed({ finish(reschedule = true) }, 240_000L)
    }

    /**
     * Quota mode (v1.5.8): the card pill's per-account check. It
     * reuses this service's off-screen WebView pattern (the only
     * process that can open the account's profile) and hands the
     * loaded page to the same [UsageReader] the session screen
     * runs, so the read itself - parsing, storage,
     * diagnostics - is identical to the in-session check. No
     * session screen ever opens. The result is announced with a
     * toast in the in-session wording; the sidebar alarm chain
     * is neither used nor re-armed by this run.
     *
     * A sleeping account is read exactly the same way: the read
     * never touches the sleep flag, so the account is asleep
     * again (as it always was) when the check ends.
     *
     * v1.5.14 audit - why a dashboard check failed from cold
     * while the same reader succeeded inside an open session:
     * the off-screen WebView was NOT the environment the proven
     * read runs in. (1) It was never resumed and was measured
     * with a made-up desktop size instead of the phone's real
     * display, so the app shell booted (or stalled) under
     * conditions no real visit ever has. (2) The session screen
     * explicitly accepts first- and third-party cookies for its
     * WebView and installs a WebChromeClient; the service did
     * neither. (3) The reader started on the FIRST
     * onPageFinished: on a cold load that is often an
     * intermediate redirect page, the navigation that follows
     * wipes the window state the reader polls, and the read
     * spun on a dead stash until its timeout. (4) A failed cold
     * load had no error path at all: no page finished, no
     * reader started, no diagnostic record, no toast - the run
     * hung until the 270-second backstop and died silently, so
     * from the dashboard the check simply never answered.
     * The run below fixes all four: session-parity WebView
     * setup, a reader that starts only once the page settles,
     * and a settle watchdog that ends a load that never settles
     * with a recorded, announced failure.
     */
    private fun runQuotaCheck() {
        val app = applicationContext
        quotaReaderStarted = false
        quotaMainFrameFailed = false
        if (AccountStore.nameOf(app, slotId) == null) {
            finish(reschedule = false)
            return
        }
        // No WebView profile on disk yet means the account never
        // logged in on this phone; the read cannot succeed. The
        // failure is recorded like every other check outcome
        // (v1.5.14), so the dashboard's queue sees this run as
        // finished instead of waiting on it.
        val profile = File(app.dataDir, "app_webview_$slotId")
        if (!profile.exists()) {
            recordQuotaServiceFailure("profile-missing", null)
            if (!refreshQuiet) toastResult(Strings.of(app).diagFailureLabel("page-not-loaded"))
            finish(reschedule = false)
            return
        }
        val view = try {
            WebView(app)
        } catch (_: Exception) {
            finish(reschedule = false)
            return
        }
        webView = view
        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            // Session parity (v1.5.14): the session screen
            // clears the media gesture gate for its WebView;
            // the headless one now matches it.
            mediaPlaybackRequiresUserGesture = false
        }
        // Session parity (v1.5.14): the session screen accepts
        // cookies (first- and third-party) for its WebView; a
        // cold service process relied on the defaults, under
        // which third-party cookies are off.
        try {
            val cookies = CookieManager.getInstance()
            cookies.setAcceptCookie(true)
            cookies.setAcceptThirdPartyCookies(view, true)
        } catch (_: Exception) {
            // Cookie setup is best effort like everything here.
        }
        view.webChromeClient = WebChromeClient()
        view.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (finished) return
                // The reader wants every page-finished event
                // once it exists; before that, each finish only
                // re-arms the settle debounce, so the reader
                // starts on the page the load settles on, not
                // on an intermediate redirect page.
                usageReader?.onPageFinished(url)
                if (!quotaReaderStarted) {
                    mainHandler.removeCallbacks(quotaSettleRunnable)
                    mainHandler.postDelayed(quotaSettleRunnable, 1_500L)
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                super.onReceivedError(view, request, error)
                // Only noted here: the settle watchdog decides
                // the run, because a later load can still
                // succeed after an early main-frame error.
                if (request?.isForMainFrame == true) {
                    quotaMainFrameFailed = true
                }
            }
        }
        // The phone's real display size, like the session
        // screen's window (v1.5.14) - not the sidebar visit's
        // desktop-ish frame: the quota route needs the page
        // booted the way a real visit boots it.
        val metrics = app.resources.displayMetrics
        val width = metrics.widthPixels.coerceAtLeast(320)
        val height = metrics.heightPixels.coerceAtLeast(320)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
        view.visibility = View.VISIBLE
        // A WebView that was never resumed can keep its page's
        // timers throttled; the session's WebView is resumed by
        // its activity, so resume this one explicitly.
        try {
            view.onResume()
            view.resumeTimers()
        } catch (_: Exception) {
            // Best effort; the load below still runs.
        }
        view.loadUrl(MuseSessionActivity.HOME_URL)
        // Settle watchdog (v1.5.14): if no page settles and the
        // reader never starts - a failed cold load, a stuck
        // redirect chain - the run ends with a recorded,
        // announced failure instead of hanging silently until
        // the backstop below.
        mainHandler.postDelayed({
            if (!finished && !quotaReaderStarted) {
                recordQuotaServiceFailure(
                    "page-not-loaded",
                    if (quotaMainFrameFailed) {
                        "server-action=page-not-loaded"
                    } else {
                        null
                    },
                )
                toastResult(
                    Strings.of(app).diagFailureLabel("page-not-loaded"),
                )
                finish(reschedule = false)
            }
        }, 35_000L)
        // Watchdog: the reader caps itself at ~4 minutes; allow a
        // margin, then end the visit quietly either way.
        mainHandler.postDelayed({
            if (!finished) finish(reschedule = false)
        }, 110_000L)
    }

    /**
     * Starts the quota reader on the settled page (v1.5.14),
     * once the settle debounce fires: the last page-finished
     * event is at least a moment old and no newer navigation
     * replaced it, so the window state the reader stashes and
     * polls belongs to the page that is actually showing.
     */
    private fun startQuotaReader() {
        if (finished || quotaReaderStarted) return
        val host = webView ?: return
        quotaReaderStarted = true
        val app = applicationContext
        // Build 98: probe DOM halaman refresh (muse-deck +
        // ldjx7). Composer = hidup kalahkan stempel lama;
        // form login stabil 2 probe = mati. Kuota/auth
        // reader jalan paralel, bukti hidup terbaru menang.
        probeQuotaDom(host, 0)
        val reader = UsageReader(app, slotId, host) {
                ok, reading, reason, http ->
            usageReader = null
            quotaOk = ok
            quotaReason = reason
            quotaHttp = http
            val strings = Strings.of(app)
            if (!refreshQuiet) toastResult(
                if (reading?.resetInvalid == true) {
                    // v1.5.26: the check itself succeeded, but the
                    // reset date it read is not a real date; the
                    // card shows "Tidak valid" for it, and this
                    // toast says why.
                    strings.toastResetInvalid
                } else if (ok) {
                    strings.diagSuccessLabel(
                        reading?.tokensLeft, reading?.remainingPct,
                    )
                } else {
                    strings.diagFailureLabel(reason)
                },
            )
            finish(reschedule = false)
        }
        usageReader = reader
        reader.start(pageAlreadyLoaded = true)
    }

    private fun probeQuotaDom(view: WebView, attempt: Int) {
        if (finished || attempt > 4) return
        view.evaluateJavascript(
            "(function(){var t=document.body?" +
            "document.body.innerText:'';" +
            "var email=!!document.querySelector(" +
            "'input[type=email],input[type=tel]," +
            "input[autocomplete=username]');" +
            "var pw=!!document.querySelector(" +
            "'input[type=password]');" +
            "var signin=/log in or create an account/i.test(t)" +
            "||/login atau buat akun/i.test(t)" +
            "||/continue with google/i.test(t);" +
            "var login=pw||(email&&signin);" +
            "var shell=!!document.querySelector(" +
            "'textarea,[contenteditable=true]');" +
            "var chatPath=/^\\/(chat|chats|c)(\\/|$)/" +
            ".test(location.pathname);" +
            "return login?'login':" +
            "((shell||chatPath)?'chat':'?');})()") { r ->
            if (finished) return@evaluateJavascript
            val app = applicationContext
            when (r) {
                "\"chat\"" -> AccountMetaStore.update(
                    app, slotId) {
                    it.copy(sessionEnded = false,
                        sessionEndedAt = 0L,
                        sessionVerifiedAt =
                            System.currentTimeMillis(),
                        sessionConfirmed = true)
                }
                "\"login\"" -> {
                    if (attempt >= 1) {
                        val meta = AccountMetaStore.get(
                            app, slotId)
                        // Jangan timpa bukti hidup sangat
                        // baru dari auth/check paralel.
                        if (System.currentTimeMillis() -
                            meta.sessionVerifiedAt > 10_000L) {
                            AccountMetaStore.update(
                                app, slotId) {
                                it.copy(sessionEnded = true,
                                    sessionEndedAt = System
                                        .currentTimeMillis())
                            }
                        }
                    } else {
                        mainHandler.postDelayed(
                            { probeQuotaDom(view, 1) },
                            2_500L)
                    }
                }
                else -> mainHandler.postDelayed(
                    { probeQuotaDom(view, attempt + 1) },
                    2_500L)
            }
        }
    }

    /**
     * Records a quota run that ended before [UsageReader]
     * could report (v1.5.14) in the account's own diagnostic
     * record, in the same shape the reader writes, so the
     * About page can show where the run stopped and the
     * dashboard's queue sees the run as completed. Used for
     * the never-settled page (page-not-loaded) and the missing
     * profile (not-signed-in).
     */
    private fun recordQuotaServiceFailure(reason: String, detail: String?) {
        quotaOk = false
        quotaReason = reason
        quotaHttp = 0
        val app = applicationContext
        val name = AccountStore.nameOf(app, slotId) ?: return
        try {
            UsageDiagStore.record(
                app,
                slotId,
                UsageDiagStore.Record(
                    timeMs = System.currentTimeMillis(),
                    accountName = name,
                    route = "server-action",
                    ok = false,
                    tokensLeft = null,
                    remainingPct = null,
                    reason = reason,
                    detail = detail,
                ),
            )
        } catch (_: Exception) {
            // Diagnostics are best effort like everything here.
        }
    }

    /** Announces a quota-mode result the way the session screen
     *  does: a plain toast with the diagnostic wording. */
    private fun toastResult(message: String) {
        mainHandler.post {
            try {
                Toast.makeText(
                    applicationContext, message, Toast.LENGTH_LONG,
                ).show()
            } catch (_: Exception) {
                // Toasts are best effort like everything here.
            }
        }
    }

    private fun evaluateSidebar() {
        val view = webView ?: run {
            finish(reschedule = true)
            return
        }
        if (finished) return
        try {
            view.evaluateJavascript(SidebarScripts.UNREAD_DOTS_JS) { result ->
                completeCheck(parseTitles(result))
            }
        } catch (_: Exception) {
            // A failed sidebar evaluation ends the visit quietly;
            // the next alarm in the chain retries.
            finish(reschedule = true)
        }
    }

    private fun parseTitles(result: String?): List<String> {
        if (result.isNullOrBlank() || result == "null") return emptyList()
        return try {
            val outer = JSONTokener(result).nextValue() as? String ?: return emptyList()
            val array = JSONArray(outer)
            (0 until array.length()).map { array.optString(it) }
                .filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun completeCheck(titles: List<String>) {
        if (finished) return
        val app = applicationContext
        if (!UnreadStore.hasBaseline(app, slotId)) {
            // First look at this account: record silently, so the
            // user is not flooded with old unread chats.
            UnreadStore.store(app, slotId, titles)
        } else {
            val seen = UnreadStore.seen(app, slotId)
            val fresh = titles.filter { it !in seen }
            val slot = AccountRegistry.slotById(slotId)
            // The master toggle gates only the notifications; the
            // baseline bookkeeping above/below always happens.
            if (slot != null && fresh.isNotEmpty() &&
                SettingsPrefs.isNotifyDone(app)
            ) {
                val accountName = AccountStore.nameOf(app, slotId) ?: "Muse"
                fresh.take(3).forEach { title ->
                    NotificationHelper.notifyNewReply(
                        app, slotId, accountName, title, slot.activity,
                    )
                }
            }
            UnreadStore.store(app, slotId, titles)
        }
        // The visit is complete: since v1.5.4 there is no usage
        // phase after the sidebar scan.
        finish(reschedule = true)
    }

    /**
     * Session export (v1.5.35): reads this account's muse.ai
     * cookies out of its own WebView profile and writes them
     * to the export staging file for the main process to
     * collect. A headless WebView is created first, the same
     * way the quota run does, so the profile's cookie store
     * is open before it is read. No page is ever loaded.
     * An account with no cookies writes an empty marker, so
     * the coordinator can name it as skipped instead of
     * waiting on a file that never comes.
     * (v1.5.36 rebuild 2): on a cold process the cookie store
     * is still loading off disk when the WebView first opens,
     * so a single read can come back empty for an account
     * that is still signed in. The cookies are now polled
     * until they appear (up to about 5 seconds) before the
     * empty marker is written. A read that fails outright
     * writes an error marker instead, so the coordinator
     * retries the slot rather than calling it signed out.
     */
    private fun runSessionExport() {
        Thread {
            val app = applicationContext
            val result = JSONObject().put("slot", slotId)
            try {
                val view = createHeadlessWebView()
                try {
                    var cookies = ""
                    val deadline = System.currentTimeMillis() + 5_000L
                    while (cookies.isEmpty() && System.currentTimeMillis() < deadline) {
                        cookies = try {
                            CookieManager.getInstance().getCookie("${SessionBackup.ORIGIN}/")?.trim().orEmpty()
                        } catch (_: Exception) {
                            ""
                        }
                        if (cookies.isEmpty()) {
                            try {
                                Thread.sleep(250)
                            } catch (_: InterruptedException) {
                                break
                            }
                        }
                    }
                    if (cookies.isEmpty()) {
                        result.put("empty", true)
                    } else {
                        result.put("cookies", cookies)
                    }
                } finally {
                    destroyHeadlessWebView(view)
                }
            } catch (_: Exception) {
                try {
                    result.put("error", true)
                } catch (_: Exception) {
                }
            }
            try {
                SessionStage.exportFile(app, slotId).apply {
                    parentFile?.mkdirs()
                    writeText(result.toString(), Charsets.UTF_8)
                }
            } catch (_: Exception) {
                // No staging file means the coordinator counts
                // this slot as skipped.
            }
            mainHandler.post { finish(reschedule = false) }
        }.start()
    }

    /**
     * Session import (v1.5.35): reads the cookie payload the
     * main process staged for this slot, writes the cookies
     * into this account's WebView profile, then verifies the
     * restored session with the same HTTP reader the quota
     * checks use, so a cookie that no longer signs in is
     * reported as expired instead of silently kept. The
     * outcome lands in the import staging file.
     */
    private fun runSessionImport() {
        Thread {
            val app = applicationContext
            val result = JSONObject().put("slot", slotId)
            try {
                val payload = SessionStage.payloadFile(app, slotId)
                val cookies = try {
                    if (payload.exists()) payload.readText(Charsets.UTF_8).trim() else ""
                } catch (_: Exception) {
                    ""
                }
                if (cookies.isEmpty()) {
                    result.put("restored", false)
                    result.put("verified", false)
                    result.put("reason", "empty")
                } else {
                    val view = createHeadlessWebView()
                    try {
                        setSessionCookies(cookies)
                        val restored = cookiesStillPresent(cookies)
                        if (!restored) {
                            result.put("restored", false)
                            result.put("verified", false)
                            result.put("reason", "set-failed")
                        } else {
                            result.put("restored", true)
                            val latch = CountDownLatch(1)
                            var readResult: HttpUsageReader.Result? = null
                            HttpUsageReader.read(app) { readResult = it; latch.countDown() }
                            latch.await(65, TimeUnit.SECONDS)
                            when (readResult) {
                                is HttpUsageReader.Result.Success,
                                is HttpUsageReader.Result.Alive -> {
                                    result.put("verified", true)
                                }
                                is HttpUsageReader.Result.NotSignedIn -> {
                                    result.put("verified", false)
                                    result.put("reason", "expired")
                                }
                                else -> {
                                    result.put("verified", false)
                                    result.put("reason", "unknown")
                                }
                            }
                        }
                    } finally {
                        destroyHeadlessWebView(view)
                    }
                }
            } catch (_: Exception) {
                try {
                    result.put("restored", false)
                    result.put("verified", false)
                    result.put("reason", "error")
                } catch (_: Exception) {
                }
            }
            try {
                SessionStage.importResultFile(app, slotId).apply {
                    parentFile?.mkdirs()
                    writeText(result.toString(), Charsets.UTF_8)
                }
            } catch (_: Exception) {
                // No staging file means the coordinator counts
                // this slot as not restored.
            }
            try {
                SessionStage.payloadFile(app, slotId).delete()
            } catch (_: Exception) {
                // Best effort; the next run wipes staging anyway.
            }
            mainHandler.post { finish(reschedule = false) }
        }.start()
    }

    /**
     * Builds the headless WebView a session job needs to open
     * this account's profile, on the main thread where a
     * WebView must be created. The page is never loaded.
     */
    private fun createHeadlessWebView(): WebView? {
        val latch = CountDownLatch(1)
        var created: WebView? = null
        mainHandler.post {
            created = try {
                WebView(applicationContext).apply {
                    with(settings) {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                    }
                    try {
                        val cookies = CookieManager.getInstance()
                        cookies.setAcceptCookie(true)
                        cookies.setAcceptThirdPartyCookies(this, true)
                    } catch (_: Exception) {
                        // Cookie setup is best effort.
                    }
                }
            } catch (_: Exception) {
                null
            }
            latch.countDown()
        }
        latch.await(10, TimeUnit.SECONDS)
        return created
    }

    private fun destroyHeadlessWebView(view: WebView?) {
        if (view == null) return
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                view.stopLoading()
                view.destroy()
            } catch (_: Exception) {
                // Already gone.
            }
            latch.countDown()
        }
        latch.await(5, TimeUnit.SECONDS)
    }

    /**
     * Writes each cookie pair from a getCookie header back
     * into this profile, scoped to the muse.ai domain so the
     * session works across the site's hosts. Runs on the main
     * thread, where cookie writes belong.
     */
    private fun setSessionCookies(cookies: String) {
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                val manager = CookieManager.getInstance()
                cookies.split(";").forEach { raw ->
                    val pair = raw.trim()
                    if (pair.isEmpty() || !pair.contains("=")) return@forEach
                    try {
                        manager.setCookie(
                            "${SessionBackup.ORIGIN}/",
                            "$pair; Domain=.muse.ai; Path=/",
                        )
                    } catch (_: Exception) {
                        // One bad pair never sinks the rest.
                    }
                }
                manager.flush()
            } catch (_: Exception) {
                // Best effort; the read-back below decides.
            }
            latch.countDown()
        }
        latch.await(10, TimeUnit.SECONDS)
    }

    /** Polls the cookie store until every restored cookie name is readable again. */
    private fun cookiesStillPresent(cookies: String): Boolean {
        val names = cookies.split(";")
            .map { it.trim().substringBefore("=", "").trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        if (names.isEmpty()) return false
        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline) {
            val now = try {
                CookieManager.getInstance().getCookie("${SessionBackup.ORIGIN}/")?.trim().orEmpty()
            } catch (_: Exception) {
                ""
            }
            val have = now.split(";")
                .map { it.trim().substringBefore("=", "").trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            if (names.all { it in have }) return true
            try {
                Thread.sleep(200)
            } catch (_: InterruptedException) {
                break
            }
        }
        return false
    }

    private fun finish(reschedule: Boolean) {
        if (finished) return
        finished = true
        if (refreshRunId.isNotBlank()) {
            val runId = refreshRunId
            refreshRunId = ""
            try {
                RefreshCoordinator.onReaderFinished(
                    applicationContext, slotId, runId,
                    ok = quotaOk, reason = quotaReason,
                    http = quotaHttp,
                    retryAfterMs =
                        if (quotaHttp == 429) 30_000L else 0L,
                )
            } catch (_: Exception) {
            }
        }
        mainHandler.removeCallbacksAndMessages(null)
        usageReader?.cancel()
        usageReader = null
        destroyWebView()
        if (quotaQueued) {
            // A quota request queued behind this run (v1.5.8):
            // serve it before the service stops. The sidebar
            // chain keeps whatever schedule it already had; the
            // quota run never re-arms it.
            quotaQueued = false
            finished = false
            running = true
            runQuotaCheck()
            return
        }
        running = false
        if (reschedule) {
            UnreadScheduler.scheduleSlot(applicationContext, slotId)
        }
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun destroyWebView() {
        try {
            webView?.stopLoading()
            webView?.destroy()
        } catch (_: Exception) {
            // Already gone.
        }
        webView = null
    }
}

object UsageScripts {

    /**
     * Kicks off the subscription server action and stashes its
     * progress on `window.__museSub` for the poll script.
     *
     * The mechanism is the one two independent open-source
     * readers of muse.ai converged on (v1.5.12; see
     * DOKUMENTASI.md): a POST to the site root with a
     * Next-Action header, an Accept of text/x-component and the
     * argument body [{"includeAgreement":true}] - the agreement
     * argument is what makes the answer carry the subscription
     * object in full. The action id is discovered, never
     * assumed: first from the modules the signed-in page itself
     * loaded (a TURBOPACK.push hook plus a scan of the chunk
     * modules already present, matched by the
     * createServerReference pattern), then CodexBar-style from
     * the site's script chunks (the page's own scripts, the root
     * HTML's chunk list, and finally the chunk list of the
     * settings preload module). The pinned id from v1.5.3 is
     * only the last resort after both discoveries fail. An HTTP
     * 400, 404 or 409 answer means the id went stale: the cache
     * is dropped, discovery runs again and the call retries
     * exactly once. The id is cached on the window only after a
     * successful answer. HTTP 401/403 or a redirect to the auth
     * host means the session is signed out. Answers "started"
     * (or "busy" when a call is already running); the outcome
     * lands on the stash: status done / error / login.
     */
    const val ACTION_KICKOFF_JS = """
        (function() {
          try {
            if (window.__museSub &&
                window.__museSub.status === 'pending') {
              return 'busy';
            }
            var FALLBACK_ID =
              '40e0249eeae158685b6a8d0c3b203f53dd4f2c7d63';
            var state = {
              status: 'pending', http: 0, idUsed: '',
              idMissing: false, stale: false, error: '', text: ''
            };
            window.__museSub = state;

            function visible(el) {
              var r = el.getBoundingClientRect();
              if (r.width <= 0 || r.height <= 0) return false;
              var cs = window.getComputedStyle(el);
              return cs.display !== 'none' &&
                cs.visibility !== 'hidden';
            }
            function labelOf(el) {
              var parts = [
                el.getAttribute('aria-label') || '',
                el.getAttribute('title') || '',
                (el.innerText || el.textContent || '')
              ];
              return parts.join(' ')
                .replace(/\s+/g, ' ').trim().toLowerCase();
            }
            // A sign-in page instead of the app: no action call
            // can succeed, so say so right away.
            var cands = document.querySelectorAll(
              'a, button, [role="button"]');
            for (var i = 0; i < cands.length; i++) {
              if (!visible(cands[i])) continue;
              var lab = labelOf(cands[i]);
              if (lab === 'log in' || lab === 'sign in' ||
                  lab === 'masuk') {
                state.status = 'login';
                return 'started';
              }
            }

            function fetchTimed(url, opts, timeoutMs) {
              return new Promise(function(resolve, reject) {
                var ctrl = ('AbortController' in window) ?
                  new AbortController() : null;
                var timer = setTimeout(function() {
                  if (ctrl) ctrl.abort();
                  reject(new Error('timeout'));
                }, timeoutMs);
                var o = opts || {};
                o.credentials = 'same-origin';
                if (ctrl) o.signal = ctrl.signal;
                fetch(url, o).then(function(r) {
                  clearTimeout(timer);
                  resolve(r);
                }, function(e) {
                  clearTimeout(timer);
                  reject(e);
                });
              });
            }
            function fetchText(url, timeoutMs) {
              return fetchTimed(url, null, timeoutMs)
                .then(function(r) { return r.text(); });
            }

            // The action id sits in a createServerReference
            // call; the minified chunk shape (proven from
            // ldjx7/multi-agent-account-manager,
            // protocol_muse.rs test line 4794) is
            // `createServerReference)("40e0...","x",
            // "fetchSubscriptionAction")` — a ")" after the
            // call name and an extra "x" argument between the
            // id and the name, which both old regexes missed.
            // This is ldjx7's extractor (protocol_muse.rs
            // lines 393-405) translated to JS: find the
            // action name, look back 220 chars, cut from the
            // last createServerReference, split on quotes and
            // take the first 32-64 hex part, scanning from
            // the name backwards.
            function scanSource(src) {
              if (!src) return null;
              var pos = src.indexOf('fetchSubscriptionAction');
              if (pos < 0) return null;
              var slice = src.slice(Math.max(0, pos - 220), pos);
              var refIdx = slice.lastIndexOf('createServerReference');
              var sub = refIdx >= 0 ? slice.slice(refIdx) : slice;
              var parts = sub.split('"').reverse();
              for (var i = 0; i < parts.length; i++) {
                var p = parts[i];
                if (p.length >= 32 && p.length <= 64 &&
                    /^[0-9a-f]+$/.test(p)) {
                  return p;
                }
              }
              return null;
            }

            // Scan a module graph the page itself loaded
            // (function sources and long strings), with a
            // node budget so a strange graph cannot hang the
            // check.
            function scanDeep(node, depth, budget) {
              if (node == null || depth > 4 ||
                  budget.left <= 0) {
                return null;
              }
              budget.left--;
              var t = typeof node;
              if (t === 'function') {
                var s = '';
                try {
                  s = Function.prototype.toString.call(node);
                } catch (e) {}
                return s ? scanSource(s) : null;
              }
              if (t === 'string') {
                return node.length > 200 ?
                  scanSource(node) : null;
              }
              if (t === 'object') {
                if (Array.isArray(node)) {
                  for (var i = 0; i < node.length; i++) {
                    var r = scanDeep(node[i], depth + 1, budget);
                    if (r) return r;
                  }
                } else {
                  for (var k in node) {
                    if (!Object.prototype.hasOwnProperty
                        .call(node, k)) {
                      continue;
                    }
                    var r2 = scanDeep(node[k], depth + 1, budget);
                    if (r2) return r2;
                  }
                }
              }
              return null;
            }
            // The TURBOPACK route: hook the chunk push once
            // (modules loaded later warm the id cache) and
            // scan what is already there.
            function scanTurboPack() {
              try {
                var tp = window.TURBOPACK;
                if (!tp) return null;
                if (Array.isArray(tp) && !tp.__museHooked) {
                  tp.__museHooked = true;
                  var origPush = tp.push.bind(tp);
                  tp.push = function() {
                    for (var i = 0; i < arguments.length; i++) {
                      var found = scanDeep(
                        arguments[i], 0, { left: 4000 });
                      if (found) {
                        window.__museSubActionId = found;
                      }
                    }
                    return origPush.apply(null, arguments);
                  };
                }
                return scanDeep(tp, 0, { left: 4000 });
              } catch (e) {
                return null;
              }
            }

            function scriptUrls() {
              var seen = {}, out = [];
              function add(u) {
                if (u && u.indexOf('/_next/static/') >= 0 &&
                    !seen[u]) {
                  seen[u] = 1;
                  out.push(u);
                }
              }
              var tags = document.querySelectorAll('script[src]');
              for (var i = 0; i < tags.length; i++) {
                add(tags[i].getAttribute('src'));
              }
              try {
                var res = performance.getEntriesByType('resource');
                for (var j = 0; j < res.length; j++) {
                  var n = res[j].name || '';
                  if (n.slice(-3) === '.js') add(n);
                }
              } catch (e) {}
              return out;
            }
            function chunkUrlsFrom(html) {
              var seen = {}, out = [];
              var re = /\/_next\/static\/[A-Za-z0-9_\-\.\/]+\.js/g;
              var m;
              while ((m = re.exec(html)) !== null) {
                if (!seen[m[0]]) {
                  seen[m[0]] = 1;
                  out.push(m[0]);
                }
              }
              return out;
            }
            // Fetch chunks in batches of 8 and scan each;
            // chunks that mention the settings preload helper
            // are kept in bag for the last discovery step.
            // When acc is given, every fetched chunk text is
            // appended to it for the settings-loader step.
            function scanChunks(urls, bag, acc) {
              var idx = 0;
              function nextBatch() {
                if (idx >= urls.length) {
                  return Promise.resolve(null);
                }
                var batch = urls.slice(idx, idx + 8);
                idx += batch.length;
                return Promise.all(batch.map(function(u) {
                  return fetchText(u, 6000).then(function(t) {
                    if (acc) acc.push(t);
                    if (bag && t.indexOf(
                        'preloadHatchSettingsData') >= 0) {
                      bag.push(t);
                    }
                    return scanSource(t);
                  }).catch(function() { return null; });
                })).then(function(results) {
                  for (var i = 0; i < results.length; i++) {
                    if (results[i]) return results[i];
                  }
                  return nextBatch();
                });
              }
              return nextBatch();
            }
            // CodexBar-style settings-loader discovery
            // (v1.5.30, second rebuild): the app chunk
            // preloads settings through
            // `.A(<module>).then(({preloadHatchSettingsData...`
            // and the loader chunk lists that module's files,
            // one of which holds the fetchSubscriptionAction
            // id. Runs on the chunk text the steps above
            // already fetched, so it costs no extra downloads
            // when those steps ran; the settings chunks it
            // names are then scanned in batches of 8 (max 32)
            // with the same id patterns as everywhere else.
            function discoverViaSettingsLoader(acc) {
              var text = acc.join('\n');
              var mm = /\.A\((\d+)\)\.then\(\(\{[^}]*Settings/
                .exec(text);
              if (!mm) return Promise.resolve(null);
              var loaderRe = new RegExp(
                '[,{\\[]' + mm[1] +
                ',\\w+=>\\{\\w+\\.v\\(\\w+=>Promise\\.all' +
                '\\(\\[([^\\]]*)'
              );
              var lm = loaderRe.exec(text);
              if (!lm) return Promise.resolve(null);
              var refs = [], seen = {};
              var re = /static\/(?:immutable\/)?chunks\/[A-Za-z0-9_\-\.]+\.js/g;
              var m;
              while ((m = re.exec(lm[1])) !== null) {
                var u = '/_next/' + m[0];
                if (!seen[u]) {
                  seen[u] = 1;
                  refs.push(u);
                }
              }
              if (!refs.length) return Promise.resolve(null);
              return scanChunks(refs.slice(0, 32), null, null);
            }
            // The chunk route: this page's scripts, then the
            // root HTML's chunk list, then the CodexBar-style
            // settings-loader step, then the chunk list of
            // the settings preload module (the action lives in
            // that lazy settings chunk, not in the main ones).
            function discoverViaChunks() {
              var bag = [];
              var acc = [];
              var own = scriptUrls();
              return scanChunks(own.slice(0, 64), bag, acc)
                .then(function(id) {
                  if (id) return id;
                  return fetchText(
                    window.location.origin + '/', 8000
                  ).then(function(html) {
                    var fresh = chunkUrlsFrom(html).filter(
                      function(u) {
                        return own.indexOf(u) < 0;
                      });
                    return scanChunks(fresh.slice(0, 64), bag, acc);
                  }).catch(function() { return null; });
                })
                .then(function(id) {
                  if (id) return id;
                  return discoverViaSettingsLoader(acc);
                })
                .then(function(id) {
                  if (id || !bag.length) return id;
                  var refs = [], seen = {};
                  var re = /static\/(?:immutable\/)?chunks\/[A-Za-z0-9_\-\.]+\.js/g;
                  bag.forEach(function(t) {
                    var m;
                    while ((m = re.exec(t)) !== null) {
                      var u = '/_next/' + m[0];
                      if (!seen[u]) {
                        seen[u] = 1;
                        refs.push(u);
                      }
                    }
                  });
                  return scanChunks(refs.slice(0, 32), null, null);
                });
            }
            function discover() {
              var cached = null;
              try {
                cached = window.__museSubActionId || null;
              } catch (e) {}
              if (cached) {
                return Promise.resolve(
                  { id: cached, discovered: true });
              }
              var tp = scanTurboPack();
              if (tp) {
                return Promise.resolve(
                  { id: tp, discovered: true });
              }
              return discoverViaChunks().then(function(id) {
                return { id: id, discovered: !!id };
              });
            }
            function callAction(id) {
              state.idUsed = id;
              return fetchTimed(window.location.origin + '/', {
                method: 'POST',
                headers: {
                  'Next-Action': id,
                  'Accept': 'text/x-component',
                  'Content-Type': 'text/plain;charset=UTF-8'
                },
                body: '[{"includeAgreement":true}]'
              }, 15000).then(function(r) {
                state.http = r.status;
                state.finalUrl = (r && r.url) || '';
                return r.text();
              }).then(function(text) {
                return { http: state.http, text: text || '' };
              });
            }
            function finishWith(res) {
              var url = state.finalUrl || '';
              if (res.http === 401 || res.http === 403 ||
                  url.indexOf('auth.') >= 0) {
                state.status = 'login';
                return;
              }
              if (res.http >= 200 && res.http < 300) {
                state.text = (res.text || '').slice(0, 200000);
                try {
                  window.__museSubActionId = state.idUsed;
                } catch (e) {}
                state.status = 'done';
                return;
              }
              state.status = 'error';
              state.error = 'http ' + res.http;
            }
            discover().then(function(d) {
              var id = d.id || FALLBACK_ID;
              state.idMissing = !d.discovered;
              return callAction(id).then(function(res) {
                if (res.http === 400 || res.http === 404 ||
                    res.http === 409) {
                  // The id went stale (the site redeployed):
                  // forget it, discover again, retry once.
                  state.stale = true;
                  try {
                    delete window.__museSubActionId;
                  } catch (e) {}
                  return discoverViaChunks().then(
                    function(id2) {
                      state.idMissing = !id2;
                      return callAction(id2 || FALLBACK_ID)
                        .then(finishWith);
                    });
                }
                finishWith(res);
              });
            }).catch(function(e) {
              state.status = 'error';
              state.error = String((e && e.message) || e);
            });
            return 'started';
          } catch (e) {
            return 'error';
          }
        })();
    """

    /**
     * Reads back the stashed action status as a small JSON
     * object: {status, http, idMissing, stale, error}. The
     * response text itself is fetched separately by
     * [ACTION_TEXT_JS].
     */
    const val ACTION_POLL_JS = """
        (function() {
          try {
            var s = window.__museSub;
            if (!s) return JSON.stringify({ status: 'none' });
            return JSON.stringify({
              status: s.status || 'pending',
              http: s.http || 0,
              idMissing: !!s.idMissing,
              stale: !!s.stale,
              error: s.error || ''
            });
          } catch (e) {
            return JSON.stringify({ status: 'error' });
          }
        })();
    """

    /** The stashed server-action response text (may be empty). */
    const val ACTION_TEXT_JS = """
        (function() {
          try {
            var s = window.__museSub;
            return (s && s.text) || '';
          } catch (e) {
            return '';
          }
        })();
    """
}

/**
 * Reads the usage figures out of the settings page text (v1.5).
 *
 * Calibrated against the real page (owner screenshot, 4 Dec 2026):
 * the "Penggunaan" section of the settings page prints one block
 * per segment, in the account's own language. An Indonesian account
 * shows "Paket gratis / 0% digunakan / Batas mingguan diatur ulang
 * pada 9 Des" and "Token tambahan / 0% digunakan (sisa 1 M token) /
 * Tidak pernah kedaluwarsa"; the same page in English reads
 * "100% of free weekly limit" and "14% used (26B tokens left)".
 * The v1.4 parser only knew the English shapes, which is why real
 * accounts never produced a reading.
 *
 * The parser works line by line (innerText newlines preserved) and
 * maps each figure to the segment it belongs to:
 * - the token total comes from the token figure itself ("sisa"
 *   before the number in Indonesian, "tokens left" after it in
 *   English);
 * - the remaining percentage (the card bar) is 100 minus the used
 *   percentage printed on the token figure's own line or the line
 *   directly above/below it - the "Token tambahan" value line;
 * - the weekly used percentage (which drives the card's amber
 *   "Mingguan NN%" marker) is the used percentage found within two
 *   lines of the line that mentions the weekly limit ("mingguan"
 *   or "weekly").
 *
 * Parsing is fully defensive: input that matches nothing yields
 * null, never an exception, and a reading only counts when at
 * least one of the three figures was actually found.
 */
object UsageParser {

    data class Reading(
        /** Remaining percentage for the card bar (additional tokens). */
        val remainingPct: Int?,
        /** Weekly-limit used percentage, for the card's marker. */
        val usedPct: Double?,
        /** Unused since v1.5 (kept so the stored shape is stable). */
        val leftPct: Double?,
        /** Normalised token total for display, e.g. "26B", "1M". */
        val tokensLeft: String?,
        /** The exact phrase the token figure was read from. */
        val tokensLeftRaw: String?,
        /** Plan name as printed on the page (v1.5.8), e.g.
         *  "Paket gratis" / "Free plan"; null when not found. */
        val planName: String? = null,
        /** Weekly reset date as printed on the page (v1.5.8),
         *  e.g. "9 Des" / "Dec 9"; null when not found. */
        val weeklyReset: String? = null,
        /**
         * A reset date was read but rejected as impossible
         * (v1.5.26): the day was outside 1-31 or the month
         * outside 1-12. The card shows "Tidak valid" /
         * "Invalid" for it instead of the impossible date, and
         * the check announces it with a toast; see
         * [Strings.INVALID_RESET_DATE].
         */
        val resetInvalid: Boolean = false,
        /**
         * Diagnostic only (v1.5.10): the leaf key paths the
         * server-action parser saw inside the subscription
         * object (key names and paths, never values). Carried
         * into the last-check diagnostic record so a missing
         * plan or reset date can be traced to the real object
         * shape; never shown on the card, never stored in the
         * account meta.
         */
        val diagKeys: List<String>? = null,
        /** topupBalance dan topupTotal mentah dari
         *  server (satuan mikro-dolar, bukan token). Hanya
         *  untuk presisi penurunan statistik lokal; tidak
         *  pernah ditampilkan sebagai angka token. */
        val topupBalance: Double? = null,
        val topupTotal: Double? = null,
    ) {
        companion object {
            /**
             * Union of two readings of the same account (v1.5.9):
             * every field comes from [primary] when it has one
             * and from [fallback] otherwise, so a field found by
             * either route survives the merge. Returns null only
             * when both readings are null. Pure and free of side
             * effects (and of Android), so it can be unit tested
             * on its own.
             */
            fun merge(primary: Reading?, fallback: Reading?): Reading? {
                if (primary == null) return fallback
                if (fallback == null) return primary
                return Reading(
                    remainingPct = primary.remainingPct
                        ?: fallback.remainingPct,
                    usedPct = primary.usedPct ?: fallback.usedPct,
                    leftPct = primary.leftPct ?: fallback.leftPct,
                    tokensLeft = primary.tokensLeft ?: fallback.tokensLeft,
                    tokensLeftRaw = primary.tokensLeftRaw
                        ?: fallback.tokensLeftRaw,
                    planName = primary.planName ?: fallback.planName,
                    weeklyReset = primary.weeklyReset
                        ?: fallback.weeklyReset,
                    resetInvalid = primary.resetInvalid
                        || fallback.resetInvalid,
                    diagKeys = primary.diagKeys ?: fallback.diagKeys,
                    topupBalance = primary.topupBalance
                        ?: fallback.topupBalance,
                    topupTotal = primary.topupTotal
                        ?: fallback.topupTotal,
                )
            }
        }
    }

    private val TOKEN_PATTERNS = listOf(
        // Indonesian: "sisa 1 M token" - keyword before the number,
        // a space before the unit, singular "token".
        Regex(
            """sisa\s+(\d[\d.,]*)\s*([KMB])\s*tokens?""",
            RegexOption.IGNORE_CASE,
        ),
        // English: "26B tokens left".
        Regex(
            """(\d[\d.,]*)\s*([KMB])\s*tokens?\s*(?:left|remaining)""",
            RegexOption.IGNORE_CASE,
        ),
        // English fallback: "26B left".
        Regex(
            """(\d[\d.,]*)\s*([KMB])\s*(?:tokens?\s*)?(?:left|remaining)""",
            RegexOption.IGNORE_CASE,
        ),
    )
    private val USED_EN_PATTERN =
        Regex("""(\d+(?:\.\d+)?)\s*%\s*(?:used|of\b)""", RegexOption.IGNORE_CASE)
    private val USED_ID_PATTERN =
        Regex("""(\d+(?:[.,]\d+)?)\s*%\s*digunakan""", RegexOption.IGNORE_CASE)
    private val THOUSAND_GROUP =
        Regex("""\d{1,3}([.,]\d{3})+""")
    // Plan label (v1.5.8): the plan block's heading line, e.g.
    // "Paket gratis" (Indonesian) or "Free plan" (English). Only
    // known plan shapes are matched so prose mentioning a plan in
    // passing is not mistaken for the heading.
    private val PLAN_PATTERN =
        Regex(
            """(paket\s+[a-zà-ÿ]+|free\s+plan|pro\s+plan|premium\s+plan|team\s+plan|business\s+plan)""",
            RegexOption.IGNORE_CASE,
        )
    // Weekly reset phrase (v1.5.8): "Batas mingguan diatur ulang
    // pada 9 Des" / "Weekly limit resets on Dec 9". The date part
    // is captured exactly as printed (short day + month form).
    private val RESET_PATTERN =
        Regex(
            """(?:diatur ulang(?:\s+pada)?|resets\s+on)\s+(.+?)\s*$""",
            RegexOption.IGNORE_CASE,
        )

    /** [result] is the raw evaluateJavascript payload. */
    fun parse(result: String?): Reading? {
        val text = unwrap(result) ?: return null
        if (text.isBlank()) return null
        return try {
            parseText(text)
        } catch (_: Exception) {
            null
        }
    }

    private fun unwrap(result: String?): String? {
        if (result.isNullOrBlank() || result == "null") return null
        return try {
            JSONTokener(result).nextValue() as? String
        } catch (_: Exception) {
            null
        }
    }

    private fun parseText(raw: String): Reading? {
        val lines = raw.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        var tokensLeft: String? = null
        var tokensLeftRaw: String? = null
        var tokenLine = -1
        for (pattern in TOKEN_PATTERNS) {
            for ((index, line) in lines.withIndex()) {
                val match = pattern.find(line) ?: continue
                val number = match.groupValues.getOrNull(1)?.trim().orEmpty()
                val unit = match.groupValues.getOrNull(2)?.trim().orEmpty()
                if (number.isEmpty()) continue
                tokensLeft = normalizeTokenNumber(number) + unit.uppercase()
                tokensLeftRaw = match.value.trim()
                tokenLine = index
                break
            }
            if (tokensLeft != null) break
        }

        // Remaining %: the used % on the token figure's own line or
        // the line directly above/below it (the segment's value
        // line, e.g. "0% digunakan (sisa 1 M token)").
        var remainingPct: Int? = null
        if (tokenLine >= 0) {
            for (index in listOf(tokenLine, tokenLine + 1, tokenLine - 1)) {
                val line = lines.getOrNull(index) ?: continue
                val used = findUsedPct(line) ?: continue
                remainingPct = Math.round(100.0 - used).toInt().coerceIn(0, 100)
                break
            }
        }

        // Weekly used %: the used % within two lines of the line
        // that mentions the weekly limit.
        var weeklyUsed: Double? = null
        val anchor = lines.indexOfFirst { line ->
            line.contains("mingguan", ignoreCase = true) ||
                line.contains("weekly", ignoreCase = true)
        }
        if (anchor >= 0) {
            for (index in listOf(anchor, anchor - 1, anchor + 1, anchor - 2, anchor + 2)) {
                val line = lines.getOrNull(index) ?: continue
                val used = findUsedPct(line) ?: continue
                weeklyUsed = used
                break
            }
        }

        // Plan name (v1.5.8): the first plan-shaped phrase on the
        // page, kept exactly as printed ("Paket gratis" /
        // "Free plan"). A match buried in a long prose line (over
        // 60 chars before the match ends) is skipped, so a help
        // paragraph cannot pose as the plan heading.
        var planName: String? = null
        for (line in lines) {
            val match = PLAN_PATTERN.find(line) ?: continue
            if (match.range.last > 60) continue
            planName = match.value.trim().replace(Regex("""\s+"""), " ")
            break
        }

        // Weekly reset date (v1.5.8): the tail of the reset line,
        // exactly as printed ("9 Des" / "Dec 9"). Trailing
        // punctuation and anything past a sentence break is cut.
        var weeklyReset: String? = null
        for (line in lines) {
            val match = RESET_PATTERN.find(line) ?: continue
            val tail = match.groupValues.getOrNull(1)?.trim()
                ?.substringBefore('.')?.trim()
                ?.trimEnd(',', ';', ')')
            if (!tail.isNullOrEmpty() && tail.length <= 24) {
                weeklyReset = tail
                break
            }
        }

        if (tokensLeft == null && remainingPct == null && weeklyUsed == null &&
            planName == null && weeklyReset == null
        ) {
            return null
        }
        return Reading(
            remainingPct, weeklyUsed, null, tokensLeft, tokensLeftRaw,
            planName, weeklyReset,
        )
    }

    /** First used-percentage on [line], English or Indonesian. */
    private fun findUsedPct(line: String): Double? {
        USED_EN_PATTERN.find(line)?.let { match ->
            return match.groupValues.getOrNull(1)?.toDoubleOrNull()
        }
        USED_ID_PATTERN.find(line)?.let { match ->
            return match.groupValues.getOrNull(1)
                ?.replace(',', '.')?.toDoubleOrNull()
        }
        return null
    }

    /**
     * Display form of a token figure's number: thousand groups
     * ("1,000" / "1.000") collapse to a plain integer, a decimal
     * comma becomes a decimal point, a real decimal point is kept
     * ("1.5" stays "1.5"), and a trailing separator is dropped.
     */
    private fun normalizeTokenNumber(rawNumber: String): String {
        var n = rawNumber.trim()
        while (n.endsWith('.') || n.endsWith(',')) n = n.dropLast(1)
        if (THOUSAND_GROUP.matches(n)) {
            return n.replace(".", "").replace(",", "")
        }
        if (n.contains(',')) n = n.replace(',', '.')
        return n
    }
}

/**
 * Reads the usage figures out of a subscription server-action
 * response (v1.5.3). The response is a streamed React Server
 * Components payload; somewhere in it sits the subscription
 * object the app itself fetched - plan name, the weekly usage
 * percentage and its reset date, and the additional-token
 * figures. Since v1.5.12 the parser first maps the object's
 * proven shape (the Flight row with success == true; plan from
 * the usage row label or the tier object's name, weekly figures
 * from the usage object, topup figures from the topup fields -
 * the mapping two independent open-source readers of muse.ai
 * converged on), and the older schema-light entry walk then
 * fills any field that mapping did not carry. Either way the
 * result lands on the same [UsageParser.Reading] the page
 * parser produces:
 *
 * - the token total reuses the page parser's display mapping
 *   (a figure like "1 M" or "26B" normalises the same way, and a
 *   raw count is compacted to K / M / B);
 * - the card's remaining percentage comes from the token
 *   segment's own used percentage, or from remaining / total
 *   when both counts are present;
 * - the weekly used percentage feeds the card's weekly marker.
 *
 * Fully defensive like the page parser: unrecognisable input
 * yields null, never an exception.
 */
object SubscriptionParser {

    /** [result] is the raw evaluateJavascript payload. */
    fun parse(result: String?): UsageParser.Reading? {
        val text = unwrap(result) ?: return null
        if (text.isBlank()) return null
        return try {
            parseText(text)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Parses a raw response body (v1.5.31): the HTTP route hands
     * over the action answer's text directly, with no
     * evaluateJavascript quoting to unwrap first.
     */
    fun parseRaw(raw: String?): UsageParser.Reading? {
        if (raw.isNullOrBlank()) return null
        return try {
            parseText(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun unwrap(result: String?): String? {
        if (result.isNullOrBlank() || result == "null") return null
        return try {
            JSONTokener(result).nextValue() as? String
        } catch (_: Exception) {
            null
        }
    }

    /** One scalar leaf of the subscription object. */
    private data class Entry(val path: String, val key: String, val value: Any?)

    private fun parseText(raw: String): UsageParser.Reading? {
        // v1.5.12: the proven shape first. The Flight line
        // scan finds the row whose JSON says success and
        // carries the subscription object, and the structured
        // mapping reads the fields the reference readers use
        // (see mapStructured). The v1.5.9 entry walk still
        // runs over the same object and fills any field the
        // structured mapping did not carry, so the shapes the
        // walk already read keep reading.
        val flight = findFlightSubscription(raw)
        val (root, fromSubscriptionKey) =
            if (flight != null) {
                flight to true
            } else {
                extractSubscriptionObject(raw) ?: return null
            }
        val entries = mutableListOf<Entry>()
        collect(root, "", entries)
        if (entries.isEmpty()) return null
        val diagKeys = entries.map { it.path }.distinct()
        val structured = mapStructured(root)
        val legacy = legacyWalk(entries, fromSubscriptionKey, diagKeys)
        val merged = UsageParser.Reading(
            remainingPct = structured.remainingPct
                ?: legacy?.remainingPct,
            usedPct = structured.weeklyUsed ?: legacy?.usedPct,
            leftPct = null,
            tokensLeft = structured.tokensLeft ?: legacy?.tokensLeft,
            tokensLeftRaw = structured.tokensLeftRaw
                ?: legacy?.tokensLeftRaw,
            planName = structured.plan ?: legacy?.planName,
            weeklyReset = structured.weeklyReset
                ?: legacy?.weeklyReset,
            resetInvalid = legacy?.resetInvalid ?: false,
            diagKeys = diagKeys,
            topupBalance = structured.topupBalance
                ?: legacy?.topupBalance,
            topupTotal = structured.topupTotal
                ?: legacy?.topupTotal,
        )
        return if (merged.remainingPct == null &&
            merged.usedPct == null && merged.tokensLeft == null &&
            merged.planName == null && merged.weeklyReset == null &&
            !merged.resetInvalid
        ) {
            null
        } else {
            merged
        }
    }

    /**
     * Finds the subscription object in a React Flight
     * response (v1.5.12): the payload is one chunk per line,
     * and the row that matters is the JSON object with
     * success == true and a "subscription" object. Returns
     * null when no line carries it (the caller then falls
     * back to the generic extraction).
     */
    private fun findFlightSubscription(
        raw: String,
    ): org.json.JSONObject? {
        for (line in raw.split('\n')) {
            val brace = line.indexOf('{')
            if (brace < 0) continue
            val chunk = extractBalanced(line, brace) ?: continue
            val obj = try {
                org.json.JSONObject(chunk)
            } catch (_: Exception) {
                continue
            }
            if (!obj.optBoolean("success", false)) continue
            obj.optJSONObject("subscription")?.let { return it }
        }
        return null
    }

    /** The fields the structured mapping reads (v1.5.12). */
    private data class Structured(
        val plan: String?,
        val weeklyUsed: Double?,
        val weeklyReset: String?,
        val remainingPct: Int?,
        val tokensLeft: String?,
        val tokensLeftRaw: String?,
        val topupBalance: Double?,
        val topupTotal: Double?,
    )

    /** A numeric field, as a JSON number or a numeric string. */
    private fun numField(
        obj: org.json.JSONObject?,
        key: String,
    ): Double? {
        if (obj == null) return null
        return when (val v = obj.opt(key)) {
            is Number -> v.toDouble()
            is String -> v.trim().removeSuffix("%")
                .replace(',', '.').toDoubleOrNull()
            else -> null
        }
    }

    /** A non-blank string field, trimmed. */
    private fun stringField(
        obj: org.json.JSONObject?,
        key: String,
    ): String? {
        if (obj == null) return null
        val v = obj.opt(key) as? String ?: return null
        return v.trim().takeIf { it.isNotEmpty() }
    }

    /**
     * The structured mapping (v1.5.12), mirroring the two
     * open-source readers of muse.ai that work: the plan is
     * the usage row label, else the tier object's name (tier
     * is an OBJECT, not a string), else the subscription
     * type; the weekly used percentage and the reset moment
     * live inside the usage object (percentUsed and resetsAt,
     * an epoch); the additional tokens are the topup figures.
     *
     * Note on units: per the reference implementation the
     * topup balance and total are micro-dollar amounts, not
     * token counts, so they only ever drive the percentage
     * (remaining = balance / total). The displayed tokens-left
     * figure comes from the topup row value label, which
     * prints the real token figure ("14% used (26B tokens
     * left)"); the balance number itself is never shown as a
     * token count.
     */
    private fun mapStructured(root: org.json.JSONObject): Structured {
        val usage = root.optJSONObject("usage")
        val weeklyUsed = numField(usage, "percentUsed")
            ?.takeIf { it in 0.0..100.0 }
        val weeklyReset = numField(usage, "resetsAt")
            ?.let { formatEpochReset(it) }
        val tierName = when (val tier = root.opt("tier")) {
            is org.json.JSONObject -> stringField(tier, "name")
            is String -> tier.trim().takeIf { it.isNotEmpty() }
            else -> null
        }
        val plan = stringField(root, "usageRowLabel")
            ?: tierName
            ?: stringField(root, "subscriptionType")
        val balance = numField(root, "topupBalance")
        val total = numField(root, "topupTotal")
        var remainingPct: Int? = null
        if (balance != null && total != null && total > 0.0) {
            remainingPct = Math.round(balance / total * 100.0)
                .toInt().coerceIn(0, 100)
        }
        var tokensLeft: String? = null
        var tokensLeftRaw: String? = null
        val topupLabel = stringField(root, "topupRowValueLabel")
        if (topupLabel != null) {
            val parsed = parseTokenFigure(topupLabel)
            if (parsed != null) {
                tokensLeft = parsed.first
                tokensLeftRaw = topupLabel
            }
        }
        return Structured(
            plan, weeklyUsed, weeklyReset,
            remainingPct, tokensLeft, tokensLeftRaw,
            balance, total,
        )
    }

    /**
     * The v1.5.9 entry walk over the subscription object:
     * exact plan keys, then the guarded name/title pass; the
     * first "reset" key; weekly and token figures by key
     * shape. Since v1.5.12 it only fills the fields the
     * structured mapping did not carry.
     */
    private fun legacyWalk(
        entries: List<Entry>,
        fromSubscriptionKey: Boolean,
        diagKeys: List<String>,
    ): UsageParser.Reading? {
        fun firstString(keys: Set<String>): String? {
            for (e in entries) {
                if (e.key in keys) {
                    val v = e.value as? String
                    if (!v.isNullOrBlank()) return v.trim()
                }
            }
            return null
        }

        val plan = firstString(setOf("plan", "planname", "tier", "packagename"))
            ?: firstNamedPlan(entries, fromSubscriptionKey)
        // The reset value may be a printed string or an epoch
        // number (seconds or milliseconds, v1.5.9); numbers are
        // normalised to the same short display form the string
        // path produces, so both end up in formatResetDate.
        val reset = entries.firstOrNull { e ->
            e.key.contains("reset") && when (val v = e.value) {
                is String -> v.isNotBlank()
                is Number -> true
                else -> false
            }
        }?.let { e ->
            when (val v = e.value) {
                is String -> v
                is Number -> formatEpochReset(v.toDouble())
                else -> null
            }
        }
        // Weekly used %: a percent-looking leaf whose key path
        // mentions the week; "used" keys win over the rest.
        val weeklyCandidates = entries.filter { e ->
            (e.path + "/" + e.key).contains("week") &&
                percentOf(e.value, e.key) != null
        }
        val weeklyUsed = (
            weeklyCandidates.firstOrNull { it.key.contains("used") }
                ?: weeklyCandidates.firstOrNull()
            )?.let { percentOf(it.value, it.key) }

        // Additional tokens: the remaining figure (string or
        // count), its used percentage, and its total.
        var tokensLeft: String? = null
        var tokensLeftCount: Double? = null
        for (e in entries) {
            val hay = e.path + "/" + e.key
            if (!hay.contains("token")) continue
            if (!(e.key.contains("left") || e.key.contains("remain") ||
                    e.key.contains("balance") || e.key.contains("available"))
            ) {
                continue
            }
            when (val v = e.value) {
                is Number -> {
                    tokensLeftCount = v.toDouble()
                    tokensLeft = compactCount(v.toDouble())
                }
                is String -> {
                    val parsed = parseTokenFigure(v)
                    if (parsed != null) {
                        tokensLeft = parsed.first
                        tokensLeftCount = parsed.second
                    }
                }
            }
            if (tokensLeft != null) break
        }
        val tokenUsedPct = entries.firstOrNull { e ->
            val hay = e.path + "/" + e.key
            hay.contains("token") && e.key.contains("used") &&
                percentOf(e.value, e.key) != null
        }?.let { percentOf(it.value, it.key) }
        val tokenTotal = entries.firstOrNull { e ->
            val hay = e.path + "/" + e.key
            hay.contains("token") &&
                (e.key.contains("total") || e.key.contains("limit")) &&
                e.value is Number
        }?.value?.let { (it as Number).toDouble() }

        var remainingPct: Int? = null
        if (tokenUsedPct != null) {
            remainingPct = Math.round(100.0 - tokenUsedPct)
                .toInt().coerceIn(0, 100)
        } else if (tokensLeftCount != null && tokenTotal != null &&
            tokenTotal > 0.0
        ) {
            remainingPct = Math.round(tokensLeftCount / tokenTotal * 100.0)
                .toInt().coerceIn(0, 100)
        }

        if (tokensLeft == null && remainingPct == null && weeklyUsed == null &&
            plan == null
        ) {
            return null
        }
        val rawParts = mutableListOf<String>()
        rawParts.add("server action")
        if (plan != null) rawParts.add(plan)
        if (tokensLeft != null) rawParts.add("$tokensLeft tokens left")
        if (!reset.isNullOrBlank()) rawParts.add("resets $reset")
        return UsageParser.Reading(
            remainingPct = remainingPct,
            usedPct = weeklyUsed,
            leftPct = null,
            tokensLeft = tokensLeft,
            tokensLeftRaw = rawParts.joinToString(" · "),
            planName = plan?.trim(),
            weeklyReset = formatResetDate(reset),
            // v1.5.26: a reset value was present but its date is
            // impossible, so the card must say so instead of
            // showing the old date as if it were still true.
            resetInvalid = !reset.isNullOrBlank() &&
                formatResetDate(reset) == null,
            diagKeys = diagKeys,
            topupBalance = entries.firstOrNull {
                it.key == "topupbalance" && it.value is Number
            }?.value?.let { (it as Number).toDouble() },
            topupTotal = entries.firstOrNull {
                it.key == "topuptotal" && it.value is Number
            }?.value?.let { (it as Number).toDouble() },
        )
    }

    /**
     * Normalises a reset value from the subscription object to
     * the display form the card prints (v1.5.8). An ISO date or
     * timestamp ("2026-12-09", "2026-12-09T00:00:00Z") becomes
     * the short English form ("Dec 9"), matching how the page
     * parser keeps the date exactly as printed; anything else is
     * kept as-is, trimmed and length-guarded.
     *
     * v1.5.26: an impossible date is rejected (null), not
     * normalised: the day must be 1-31 as well as the month
     * 1-12, so "2026-12-99" no longer becomes "Dec 99". A
     * printed shape is rejected the same way when its day
     * number (a standalone 1-2 digit number) is outside 1-31,
     * so "99 Des" off the page route is rejected too; a year
     * ("2026") is never read as a day.
     */
    private fun formatResetDate(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val iso = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(value)
        if (iso != null) {
            val month = iso.groupValues[2].toIntOrNull() ?: return null
            val day = iso.groupValues[3].toIntOrNull() ?: return null
            if (month !in 1..12 || day !in 1..31) return null
            val months = listOf(
                "Jan", "Feb", "Mar", "Apr", "May", "Jun",
                "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
            )
            val name = months.getOrNull(month - 1) ?: return null
            return "$name $day"
        }
        val day = Regex("""\b(\d{1,2})\b""").find(value)
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (day != null && day !in 1..31) return null
        return value.takeIf { it.length <= 24 }
    }

    /**
     * Plan name carried by a "name" / "title" key (v1.5.9). Only
     * trusted when the value demonstrably belongs to the plan:
     * a segment of the leaf's path is the subscription or the
     * plan object, or the leaf sits directly on a root that was
     * extracted through the "subscription" key itself. A user
     * display name or a chat title elsewhere can never pose as
     * the plan. Length-guarded like the reset date.
     */
    private fun firstNamedPlan(
        entries: List<Entry>,
        rootIsSubscription: Boolean,
    ): String? {
        for (e in entries) {
            if (e.key != "name" && e.key != "title") continue
            val segments = e.path.split('/')
            val guarded = (rootIsSubscription && segments.size == 1) ||
                segments.any { seg ->
                    seg == "subscription" || seg == "plan" ||
                        seg.contains("subscription")
                }
            if (!guarded) continue
            val v = (e.value as? String)?.trim()
            if (!v.isNullOrEmpty() && v.length <= 40) return v
        }
        return null
    }

    /**
     * An epoch reset value (v1.5.9) in the same short display
     * form [formatResetDate] produces ("Dec 9"). Seconds and
     * milliseconds are both accepted, read in UTC; anything
     * outside a sane range (years 2000-2100) is rejected, as is
     * a non-positive value.
     */
    private fun formatEpochReset(value: Double): String? {
        if (value <= 0.0) return null
        val millis = if (value >= 1.0e11) value else value * 1000.0
        if (millis < 946_684_800_000.0 || millis > 4_102_444_800_000.0) {
            return null
        }
        val cal = java.util.Calendar.getInstance(
            java.util.TimeZone.getTimeZone("UTC"),
        )
        cal.timeInMillis = millis.toLong()
        val months = listOf(
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
        )
        val name = months.getOrNull(cal.get(java.util.Calendar.MONTH))
            ?: return null
        return "$name ${cal.get(java.util.Calendar.DAY_OF_MONTH)}"
    }

    /** Collects every scalar leaf with its lowercase key path. */
    private fun collect(node: Any?, path: String, out: MutableList<Entry>) {
        when (node) {
            is org.json.JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val childPath = if (path.isEmpty()) {
                        key.lowercase()
                    } else {
                        path + "/" + key.lowercase()
                    }
                    val value = node.opt(key)
                    if (value is org.json.JSONObject ||
                        value is org.json.JSONArray
                    ) {
                        collect(value, childPath, out)
                    } else {
                        out.add(Entry(childPath, key.lowercase(), value))
                    }
                }
            }
            is org.json.JSONArray -> {
                for (i in 0 until node.length()) {
                    collect(node.opt(i), path, out)
                }
            }
        }
    }

    /**
     * Extracts the subscription object as JSON. Works on a
     * quote-normalised copy (RSC chunks may carry the object
     * double-encoded, with every quote backslash-escaped). When
     * no "subscription" key exists, falls back to the first
     * balanced object in the text that parses and mentions
     * tokens or percents - the action may return the object
     * itself rather than a wrapper. The Boolean reports whether
     * the object came through the "subscription" key (v1.5.9,
     * used by the plan name guard).
     */
    private fun extractSubscriptionObject(
        raw: String,
    ): Pair<org.json.JSONObject, Boolean>? {
        val text = raw.replace("\\\"", "\"")
        val keyIdx = text.indexOf("\"subscription\"")
        if (keyIdx >= 0) {
            val brace = text.indexOf('{', keyIdx)
            if (brace >= 0) {
                extractBalanced(text, brace)?.let { chunk ->
                    try {
                        return org.json.JSONObject(chunk) to true
                    } catch (_: Exception) {
                        // Fall through to the generic scan.
                    }
                }
            }
        }
        var from = 0
        var attempts = 0
        while (attempts < 40) {
            val brace = text.indexOf('{', from)
            if (brace < 0) return null
            attempts++
            val chunk = extractBalanced(text, brace)
            if (chunk == null) {
                from = brace + 1
                continue
            }
            from = brace + 1
            val obj = try {
                org.json.JSONObject(chunk)
            } catch (_: Exception) {
                null
            } ?: continue
            if (mentionsUsage(obj)) return obj to false
        }
        return null
    }

    /** Balanced {...} starting at [start], string-aware. */
    private fun extractBalanced(text: String, start: Int): String? {
        var depth = 0
        var inString = false
        var i = start
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == '"') inString = false
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return text.substring(start, i + 1)
                    }
                }
            }
            i++
        }
        return null
    }

    /** True when the object mentions token or percent keys. */
    private fun mentionsUsage(node: Any?): Boolean {
        when (node) {
            is org.json.JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val lower = key.lowercase()
                    if (lower.contains("token") || lower.contains("percent") ||
                        lower.contains("week")
                    ) {
                        return true
                    }
                    if (mentionsUsage(node.opt(key))) return true
                }
                return false
            }
            is org.json.JSONArray -> {
                for (i in 0 until node.length()) {
                    if (mentionsUsage(node.opt(i))) return true
                }
                return false
            }
            else -> return false
        }
    }

    /**
     * A percentage out of a leaf value: numbers are percents
     * as-is, fractions / ratios (0..1 under a "fraction" or
     * "ratio" key) scale by 100, strings may carry a "%".
     */
    private fun percentOf(value: Any?, key: String): Double? {
        val d = when (value) {
            is Number -> value.toDouble()
            is String -> value.trim().removeSuffix("%")
                .replace(',', '.').toDoubleOrNull()
            else -> null
        } ?: return null
        val scaled = if (key.contains("fraction") || key.contains("ratio")) {
            d * 100.0
        } else {
            d
        }
        if (scaled < 0.0 || scaled > 100.0) return null
        return scaled
    }

    private val TOKEN_FIGURE = Regex(
        """(\d[\d.,]*)\s*([KMB])""", RegexOption.IGNORE_CASE,
    )
    private val THOUSAND_GROUP = Regex("""\d{1,3}([.,]\d{3})+""")
    private val PLAIN_NUMBER = Regex("""\d[\d.,]*""")

    /**
     * A token figure written as text: "26B", "1 M", "600 K
     * tokens", or a plain count. Returns the display form (the
     * page parser's mapping) plus the raw count when the figure
     * was a plain number.
     */
    private fun parseTokenFigure(text: String): Pair<String, Double?>? {
        val withUnit = TOKEN_FIGURE.find(text)
        if (withUnit != null) {
            val number = withUnit.groupValues.getOrNull(1)?.trim().orEmpty()
            val unit = withUnit.groupValues.getOrNull(2)?.trim().orEmpty()
            if (number.isNotEmpty() && unit.isNotEmpty()) {
                return (normalizeTokenNumber(number) + unit.uppercase()) to null
            }
        }
        val plain = PLAIN_NUMBER.find(text) ?: return null
        val cleaned = normalizeTokenNumber(plain.value.trim())
        val count = cleaned.toDoubleOrNull() ?: return null
        return compactCount(count) to count
    }

    /** Same display normalisation as the page parser. */
    private fun normalizeTokenNumber(rawNumber: String): String {
        var n = rawNumber.trim()
        while (n.endsWith('.') || n.endsWith(',')) n = n.dropLast(1)
        if (THOUSAND_GROUP.matches(n)) {
            return n.replace(".", "").replace(",", "")
        }
        if (n.contains(',')) n = n.replace(',', '.')
        return n
    }

    /** A raw token count in the card's compact display form. */
    private fun compactCount(count: Double): String {
        fun trimmed(v: Double): String {
            return if (v == Math.floor(v)) {
                v.toLong().toString()
            } else {
                String.format(java.util.Locale.US, "%.2f", v)
                    .trimEnd('0').trimEnd('.')
            }
        }
        return when {
            count >= 1_000_000_000.0 -> trimmed(count / 1_000_000_000.0) + "B"
            count >= 1_000_000.0 -> trimmed(count / 1_000_000.0) + "M"
            count >= 1_000.0 -> trimmed(count / 1_000.0) + "K"
            else -> trimmed(count)
        }
    }
}

private object SidebarScripts {

    /**
     * Returns a JSON array with the titles of sidebar rows that carry
     * a blue unread dot. Heuristic, deliberately structure-light: a
     * dot is a small, roughly square, fully rounded leaf element with
     * a solid blue background; its title is the first text line of the
     * nearest ancestor row. muse.ai's exact DOM is not known ahead of
     * time, so this favours precision over recall.
     */
    const val UNREAD_DOTS_JS = """
        (function() {
          function isBlueDot(el) {
            var r = el.getBoundingClientRect();
            if (r.width < 4 || r.width > 18 || r.height < 4 || r.height > 18) return false;
            if (Math.abs(r.width - r.height) > 4) return false;
            var cs = window.getComputedStyle(el);
            var m = (cs.backgroundColor || '').match(/rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?\)/);
            if (!m) return false;
            var R = +m[1], G = +m[2], B = +m[3];
            var A = (m[4] === undefined) ? 1 : parseFloat(m[4]);
            if (A < 0.5) return false;
            if (!(B > 140 && (B - R) > 60)) return false;
            var br = cs.borderRadius || '';
            if (br.indexOf('%') >= 0) {
              if (parseFloat(br) < 40) return false;
            } else if (parseFloat(br) < r.width * 0.35) {
              return false;
            }
            return true;
          }
          function titleFor(el) {
            var node = el;
            for (var i = 0; i < 9 && node; i++) {
              node = node.parentElement;
              if (!node) break;
              var t = ((node.innerText || '') + '').trim().split('\n')[0].trim();
              if (t.length >= 1 && t.length <= 80) return t;
            }
            return '';
          }
          var out = [];
          var all = document.querySelectorAll('body *');
          for (var i = 0; i < all.length; i++) {
            var el = all[i];
            if (el.children && el.children.length > 0) continue;
            if (!isBlueDot(el)) continue;
            var t = titleFor(el);
            if (t && out.indexOf(t) < 0) out.push(t);
            if (out.length >= 50) break;
          }
          return JSON.stringify(out);
        })();
    """
}
