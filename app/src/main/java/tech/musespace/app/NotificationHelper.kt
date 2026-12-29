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

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/** Posts the reply notifications for MuseSpace accounts. */
object NotificationHelper {

    private const val CHANNEL_ID = "muse_reply_done"
    private const val CHECK_CHANNEL_ID = "muse_unread_check"
    private const val QUOTA_CHANNEL_ID = "quota_alerts"
    private const val SESSION_CHANNEL_ID = "session_reminder"
    private const val NOTIFICATION_BASE = 4100
    private const val UNREAD_BASE = 20000
    private const val QUOTA_BASE = 30000
    private const val RESET_BASE = 34000
    const val CHECK_NOTIFICATION_BASE = 7000
    const val SESSION_REMINDER_NOTIFICATION_ID = 8100

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val s = Strings.of(context)
        val channel = NotificationChannel(
            CHANNEL_ID,
            s.channelReplyName,
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = s.channelReplyDesc
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Shows a notification naming the account. Tapping it brings that
     * account's session to the front. Silently does nothing when the
     * notification permission has not been granted.
     */
    fun notifyReplyDone(
        context: Context,
        slotId: String,
        accountName: String,
        target: Class<out MuseSessionActivity>,
    ) {
        ensureChannel(context)
        val index = AccountRegistry.indexOf(slotId).coerceAtLeast(0)

        val openIntent = Intent(context, target).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(MuseSessionActivity.EXTRA_SLOT_ID, slotId)
        }
        val pending = PendingIntent.getActivity(
            context,
            index,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_muse)
            .setContentTitle(accountName)
            .setContentText(Strings.of(context).replyDoneText)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context)
                .notify(NOTIFICATION_BASE + index, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and post; stay quiet.
        }
    }

    /**
     * Shows the "new reply" notification raised by the background
     * sidebar check: it names the chat that carries a fresh unread
     * dot and the account it belongs to. Tapping it opens that
     * account's session.
     */
    fun notifyNewReply(
        context: Context,
        slotId: String,
        accountName: String,
        chatTitle: String,
        target: Class<out MuseSessionActivity>,
    ) {
        ensureChannel(context)
        val index = AccountRegistry.indexOf(slotId).coerceAtLeast(0)

        val openIntent = Intent(context, target).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(MuseSessionActivity.EXTRA_SLOT_ID, slotId)
        }
        val requestCode = UNREAD_BASE + index * 10 + (chatTitle.hashCode() and 0x3FF)
        val pending = PendingIntent.getActivity(
            context,
            requestCode,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_muse)
            .setContentTitle(Strings.of(context).newReplyTitle)
            .setContentText(Strings.of(context).newReplyText(chatTitle, accountName))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context)
                .notify(requestCode, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and post; stay quiet.
        }
    }

    /**
     * Shows one quota alert (v1.5.16) on its own channel:
     * the weekly limit running low or used up, or the extra
     * tokens almost gone. The wording comes from [Strings];
     * the reset date is re-rendered in the app language there
     * (via [Strings.quotaWeeklyText] fed with the normalised
     * date). Tapping the alert opens the account's session.
     * Silently does nothing without the permission.
     */
    fun notifyQuotaAlert(
        context: Context,
        slotId: String,
        accountName: String,
        kind: QuotaAlertLogic.Kind,
        weeklyUsedPct: Double?,
        weeklyReset: String?,
        tokensLeft: String?,
        topupRemainingPct: Int?,
    ) {
        ensureQuotaChannel(context)
        val s = Strings.of(context)
        val index = AccountRegistry.indexOf(slotId).coerceAtLeast(0)
        val target = AccountRegistry.slots
            .getOrNull(index)?.activity ?: return

        val openIntent = Intent(context, target).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(MuseSessionActivity.EXTRA_SLOT_ID, slotId)
        }
        val id = QUOTA_BASE + index * 4 + kind.ordinal
        val pending = PendingIntent.getActivity(
            context,
            id,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val (title, text) = when (kind) {
            QuotaAlertLogic.Kind.WEEKLY_80 -> s.quotaWeeklyLowTitle to
                s.quotaWeeklyText(
                    accountName,
                    (weeklyUsedPct ?: QuotaAlertLogic.WEEKLY_LOW_PCT)
                        .toInt(),
                    s.displayResetDate(weeklyReset),
                )
            QuotaAlertLogic.Kind.WEEKLY_100 -> s.quotaWeeklyFullTitle to
                s.quotaWeeklyText(
                    accountName,
                    (weeklyUsedPct ?: QuotaAlertLogic.WEEKLY_FULL_PCT)
                        .toInt(),
                    s.displayResetDate(weeklyReset),
                )
            QuotaAlertLogic.Kind.TOPUP_LOW -> s.quotaTopupLowTitle to
                s.quotaTopupText(accountName, tokensLeft, topupRemainingPct)
        }

        val notification = NotificationCompat.Builder(context, QUOTA_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_muse)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and post; stay quiet.
        }
    }

    private fun ensureQuotaChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(QUOTA_CHANNEL_ID) != null) return
        val s = Strings.of(context)
        val channel = NotificationChannel(
            QUOTA_CHANNEL_ID,
            s.channelQuotaName,
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = s.channelQuotaDesc
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * The session export reminder (v1.5.36) on its own
     * channel: the session file is older than the chosen
     * interval. Tapping it opens Settings straight into the
     * Account Backup dialog, where the refresh button sits.
     * Silently does nothing without the permission.
     */
    fun notifySessionReminder(
        context: Context,
        daysOld: Long,
        accountCount: Int,
    ) {
        ensureSessionChannel(context)
        val s = Strings.of(context)
        val openIntent = Intent(context, SettingsActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(
                SettingsActivity.EXTRA_OPEN_BACKUP, true,
            )
        }
        val pending = PendingIntent.getActivity(
            context,
            SESSION_REMINDER_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, SESSION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_muse)
            .setContentTitle(s.sessionReminderNotifTitle)
            .setContentText(s.sessionReminderNotifText(daysOld, accountCount))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context)
                .notify(SESSION_REMINDER_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and post; stay quiet.
        }
    }

    private fun ensureSessionChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(SESSION_CHANNEL_ID) != null) return
        val s = Strings.of(context)
        val channel = NotificationChannel(
            SESSION_CHANNEL_ID,
            s.channelSessionName,
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = s.channelSessionDesc
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * The per-account reset reminder (v1.5.36) on the quota
     * channel: one marked account's weekly limit just came
     * back. Tapping it opens that account's session, like
     * the quota alerts. Silently does nothing without the
     * permission.
     */
    fun notifyQuotaReset(
        context: Context,
        slotId: String,
        accountName: String,
        tokensLeft: String?,
    ) {
        ensureQuotaChannel(context)
        val s = Strings.of(context)
        val index = AccountRegistry.indexOf(slotId).coerceAtLeast(0)
        val target = AccountRegistry.slots
            .getOrNull(index)?.activity ?: return
        val openIntent = Intent(context, target).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(MuseSessionActivity.EXTRA_SLOT_ID, slotId)
        }
        val id = RESET_BASE + index
        val pending = PendingIntent.getActivity(
            context,
            id,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, QUOTA_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_muse)
            .setContentTitle(s.resetNotifyTitle(accountName))
            .setContentText(s.resetNotifyText(tokensLeft))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and post; stay quiet.
        }
    }

    /** The quiet foreground-service notification for a running check. */
    fun checkNotification(context: Context): android.app.Notification {
        ensureCheckChannel(context)
        return NotificationCompat.Builder(context, CHECK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_muse)
            .setContentTitle("MuseSpace")
            .setContentText(Strings.of(context).checkRunningText)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
    }

    private fun ensureCheckChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHECK_CHANNEL_ID) != null) return
        val s = Strings.of(context)
        val channel = NotificationChannel(
            CHECK_CHANNEL_ID,
            s.channelCheckName,
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            description = s.channelCheckDesc
        }
        manager.createNotificationChannel(channel)
    }
}
