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
import android.content.Context
import android.content.Intent
import java.util.Calendar

/**
 * Session export reminder and per-account reset reminder
 * (v1.5.36), both on the proven AlarmManager chain shape
 * the auto backup already uses: one alarm at a time, each
 * firing schedules the next, and the job stops entirely
 * while its toggle is off. Neither reminder starts a quota
 * check or touches a session; both only read what is already
 * stored (the last export stamp, each account's weekly
 * reset date) and post a notification when it is due.
 */
object SessionReminderScheduler {

    const val ACTION_SESSION_REMINDER =
        "tech.musespace.app.action.SESSION_REMINDER"
    private const val REQUEST_CODE = 9701
    private const val DAY_MS = 24 * 3_600_000L

    /** Arms the next run when the toggle is on, disarms fully
     *  when it is off. Called on every toggle or interval
     *  change and after a reboot. */
    fun reschedule(context: Context) {
        if (SettingsPrefs.isSessionReminder(context)) {
            scheduleNext(context)
        } else {
            cancel(context)
        }
    }

    fun scheduleNext(context: Context) {
        val pending = pendingIntent(context, create = true) ?: return
        val alarms = context.getSystemService(AlarmManager::class.java)
            ?: return
        val trigger = System.currentTimeMillis() + DAY_MS
        try {
            alarms.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, trigger, pending,
            )
        } catch (_: Exception) {
            // Best effort; the next app open re-arms everything.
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
        val intent = Intent(context, SessionReminderReceiver::class.java)
            .setAction(ACTION_SESSION_REMINDER)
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

/** One session-reminder run: check, then chain the next alarm. */
class SessionReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SessionReminderScheduler.ACTION_SESSION_REMINDER) {
            return
        }
        val appContext = context.applicationContext
        try {
            SessionReminder.checkNow(appContext)
        } catch (_: Exception) {
            // A failed check never breaks the chain.
        }
        SessionReminderScheduler.scheduleNext(appContext)
    }
}

/**
 * The session export reminder itself: fires when the last
 * session export is older than the chosen interval, at most
 * once a day while the export stays stale, so it nudges
 * without nagging. Quiet until a session file was exported
 * at least once, so a fresh install never hears about it.
 * Also called directly when the toggle is turned on and on
 * every dashboard open, so a missed alarm still lands.
 */
object SessionReminder {

    private const val DAY_MS = 24 * 3_600_000L

    fun checkNow(context: Context) {
        try {
            if (!SettingsPrefs.isNotifyDone(context)) return
            if (!SettingsPrefs.isSessionReminder(context)) return
            val lastExport = SettingsPrefs.sessionExportLastAt(context)
            if (lastExport <= 0L) return
            val now = System.currentTimeMillis()
            val ageMs = now - lastExport
            val intervalMs = SettingsPrefs
                .sessionReminderIntervalDays(context)
                .coerceIn(1, 90) * DAY_MS
            if (ageMs < intervalMs) return
            val lastReminded = SettingsPrefs.sessionReminderLastAt(context)
            if (now - lastReminded < DAY_MS) return
            val count = SettingsPrefs.sessionExportLastCount(context)
                .coerceAtLeast(1)
            NotificationHelper.notifySessionReminder(
                context, ageMs / DAY_MS, count,
            )
            SettingsPrefs.setSessionReminderLastAt(context, now)
        } catch (_: Exception) {
            // Reminders are best effort; a failed one never
            // breaks the screen that triggered it.
        }
    }
}

/**
 * Per-account reset reminder (v1.5.36): the daily alarm
 * twin of the session reminder. Each firing scans the
 * accounts for a marked bell whose weekly reset date falls
 * today (yesterday counts too, so a delayed alarm still
 * lands the day after) and notifies once per reset.
 */
object ResetNotifyScheduler {

    const val ACTION_RESET_CHECK =
        "tech.musespace.app.action.RESET_CHECK"
    private const val REQUEST_CODE = 9702
    private const val DAY_MS = 24 * 3_600_000L

    /** Arms the next run. Unlike the session reminder this
     *  chain has no master toggle: it runs while any account
     *  wears the bell, and stays quiet otherwise. Called on
     *  every bell change and after a reboot. */
    fun reschedule(context: Context) {
        if (AccountStore.load(context).any {
            AccountMetaStore.get(context, it.first).resetNotify
        }) {
            scheduleNext(context)
        } else {
            cancel(context)
        }
    }

    fun scheduleNext(context: Context) {
        val pending = pendingIntent(context, create = true) ?: return
        val alarms = context.getSystemService(AlarmManager::class.java)
            ?: return
        val trigger = System.currentTimeMillis() + DAY_MS
        try {
            alarms.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, trigger, pending,
            )
        } catch (_: Exception) {
            // Best effort; the next app open re-arms everything.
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
        val intent = Intent(context, ResetNotifyReceiver::class.java)
            .setAction(ACTION_RESET_CHECK)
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

/** One reset check run: check, then chain the next alarm. */
class ResetNotifyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ResetNotifyScheduler.ACTION_RESET_CHECK) {
            return
        }
        val appContext = context.applicationContext
        try {
            ResetNotify.checkNow(appContext)
        } catch (_: Exception) {
            // A failed check never breaks the chain.
        }
        ResetNotifyScheduler.scheduleNext(appContext)
    }
}

/**
 * The reset check itself: for every account wearing the
 * bell, compares the stored weekly reset date (month and
 * day, read through the same parser the cards use) with
 * today. A reset notifies exactly once, stamped by its own
 * date, so a later run for the same reset stays quiet.
 * Sleeping accounts never notify, and the master
 * notification switch gates everything, like the quota
 * alerts. The dashboard order is untouched: the
 * notification is what surfaces the account, not a
 * re-sort (the pinned-first, fullest-first order is the
 * owner's v1.5.8 spec, shared with the story rail).
 */
object ResetNotify {

    fun checkNow(context: Context) {
        try {
            if (!SettingsPrefs.isNotifyDone(context)) return
            val today = Calendar.getInstance()
            val dueKeys = setOf(
                monthDayKey(today),
                monthDayKey(
                    (today.clone() as Calendar).apply {
                        add(Calendar.DAY_OF_YEAR, -1)
                    },
                ),
            )
            val strings = Strings.of(context)
            for ((slotId, name) in AccountStore.load(context)) {
                val meta = AccountMetaStore.get(context, slotId)
                if (!meta.resetNotify) continue
                if (meta.sleeping) continue
                val (month, day) = strings
                    .resetMonthDay(meta.weeklyReset) ?: continue
                val key = "$month-$day"
                if (key !in dueKeys) continue
                if (meta.resetNotifiedFor == key) continue
                NotificationHelper.notifyQuotaReset(
                    context, slotId, name, meta.tokensLeft,
                )
                AccountMetaStore.update(context, slotId) {
                    it.copy(resetNotifiedFor = key)
                }
            }
        } catch (_: Exception) {
            // Reminders are best effort; a failed one never
            // breaks the screen that triggered it.
        }
    }

    private fun monthDayKey(cal: Calendar): String =
        "${cal.get(Calendar.MONTH) + 1}-${cal.get(Calendar.DAY_OF_MONTH)}"
}
