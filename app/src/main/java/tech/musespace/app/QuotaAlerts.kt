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
 * Quota alerts (v1.5.16): a notification when an account's
 * weekly limit runs low, when it is used up, and when its
 * extra tokens run low, worded after the mockup the owner
 * approved. The alerts consume ONLY the figures a quota check
 * already stored (UsageReader.storeUsage is the one funnel
 * every check ends through, and it calls [QuotaAlerter] after
 * storing); nothing here starts a check of its own, and a
 * sleeping account is never woken for an alert.
 *
 * Anti-spam: every threshold fires at most once per cycle.
 * The fired state lives in the account's meta (one JSON file
 * per slot, like every other reader-owned flag), and a flag
 * clears again when a later reading drops back below its
 * threshold, which is exactly what a weekly reset or a fresh
 * top-up looks like, so the next cycle can alert once more.
 */
object QuotaAlertLogic {

    /** Weekly used percentage that counts as running low. */
    const val WEEKLY_LOW_PCT = 80.0

    /** Weekly used percentage that counts as used up. */
    const val WEEKLY_FULL_PCT = 100.0

    /** Extra tokens count as low at or under this share of
     *  them remaining (the reader stores the remaining
     *  percentage of the additional-token balance). */
    const val TOPUP_LOW_REMAINING_PCT = 10

    /** ...or at or under this many tokens left in absolute
     *  terms, the figure the approved mockup shows (100K). */
    const val TOPUP_LOW_TOKENS = 100_000.0

    enum class Kind { WEEKLY_80, WEEKLY_100, TOPUP_LOW }

    /** Which alerts already fired for the current cycle. */
    data class State(
        val weekly80: Boolean = false,
        val weekly100: Boolean = false,
        val topup: Boolean = false,
    )

    /**
     * Decides what fires for one fresh reading. Pure: the
     * caller passes the stored figures and the stored state
     * and gets back the new state plus the alerts to post.
     * A figure that is missing (null) leaves its flags alone.
     * Jumping straight past a threshold (a first reading at
     * 100%) fires only the higher alert, never both.
     */
    fun evaluate(
        weeklyUsedPct: Double?,
        topupRemainingPct: Int?,
        tokensLeft: String?,
        state: State,
    ): Pair<State, List<Kind>> {
        var weekly80 = state.weekly80
        var weekly100 = state.weekly100
        var topup = state.topup
        val fires = ArrayList<Kind>()

        if (weeklyUsedPct != null) {
            when {
                weeklyUsedPct >= WEEKLY_FULL_PCT -> {
                    if (!weekly100) {
                        fires += Kind.WEEKLY_100
                        weekly100 = true
                    }
                    // Crossing 100 crossed 80 on the way; mark
                    // it fired so a later drop into the 80s does
                    // not raise the lower alert after the fact.
                    weekly80 = true
                }
                weeklyUsedPct >= WEEKLY_LOW_PCT -> {
                    weekly100 = false
                    if (!weekly80) {
                        fires += Kind.WEEKLY_80
                        weekly80 = true
                    }
                }
                else -> {
                    weekly80 = false
                    weekly100 = false
                }
            }
        }

        val hasTopupData = topupRemainingPct != null || tokensLeft != null
        if (hasTopupData) {
            val tokens = parseCompactTokens(tokensLeft)
            val low = (topupRemainingPct != null &&
                topupRemainingPct <= TOPUP_LOW_REMAINING_PCT) ||
                (tokens != null && tokens <= TOPUP_LOW_TOKENS)
            if (low) {
                if (!topup) {
                    fires += Kind.TOPUP_LOW
                    topup = true
                }
            } else {
                topup = false
            }
        }

        return State(weekly80, weekly100, topup) to fires
    }

    /**
     * Parses the normalised token figure the reader stores
     * ("100K", "1M", "26B", "1.5M") back into a plain count.
     * Anything else yields null rather than a guess.
     */
    fun parseCompactTokens(raw: String?): Double? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = Regex(
            """^(\d+(?:[.,]\d+)?)\s*([KMB])$""",
            RegexOption.IGNORE_CASE,
        ).find(value) ?: return null
        val amount = match.groupValues[1]
            .replace(',', '.').toDoubleOrNull() ?: return null
        val factor = when (match.groupValues[2].uppercase()) {
            "K" -> 1_000.0
            "M" -> 1_000_000.0
            else -> 1_000_000_000.0
        }
        return amount * factor
    }
}

/**
 * The Android side of the quota alerts: reads the account's
 * freshly stored meta, runs [QuotaAlertLogic], persists the
 * new anti-spam state and posts whatever fired. Called by
 * UsageReader.storeUsage right after it stores a reading, so
 * session checks, card pill checks and the dashboard queue
 * all feed the alerts the same way. Quiet on every failure,
 * like the reader itself.
 */
object QuotaAlerter {

    fun onUsageStored(context: Context, slotId: String) {
        try {
            if (!SettingsPrefs.isNotifyDone(context)) return
            if (!SettingsPrefs.isQuotaAlerts(context)) return
            val meta = AccountMetaStore.get(context, slotId)
            val name = AccountStore.nameOf(context, slotId) ?: return
            val state = QuotaAlertLogic.State(
                weekly80 = meta.quotaAlert80,
                weekly100 = meta.quotaAlert100,
                topup = meta.quotaAlertTopup,
            )
            val (newState, fires) = QuotaAlertLogic.evaluate(
                weeklyUsedPct = meta.usageUsedPct,
                topupRemainingPct = meta.usage,
                tokensLeft = meta.tokensLeft,
                state = state,
            )
            if (newState != state) {
                AccountMetaStore.update(context, slotId) {
                    it.copy(
                        quotaAlert80 = newState.weekly80,
                        quotaAlert100 = newState.weekly100,
                        quotaAlertTopup = newState.topup,
                    )
                }
            }
            for (kind in fires) {
                NotificationHelper.notifyQuotaAlert(
                    context = context,
                    slotId = slotId,
                    accountName = name,
                    kind = kind,
                    weeklyUsedPct = meta.usageUsedPct,
                    weeklyReset = meta.weeklyReset,
                    tokensLeft = meta.tokensLeft,
                    topupRemainingPct = meta.usage,
                )
            }
        } catch (_: Exception) {
            // Alerts are best effort; a failed one never breaks
            // the check that fed it.
        }
    }
}
