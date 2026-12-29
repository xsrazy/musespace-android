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
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import org.json.JSONTokener

/**
 * The usage/quota reader. Since v1.5.11 it has exactly ONE
 * route: the subscription server action, called from inside the
 * account's own signed-in page. The two guessed fallback routes
 * built across v1.5-v1.5.3 - the guided click through the
 * settings dialog and the direct probes of the settings and
 * subscription URLs - are deleted: on the real site they
 * produced no plan name and no reset date, and the URL probes
 * navigated the user's own session WebView to pages that do not
 * exist. A quota check now never navigates anywhere and never
 * clicks anything; it asks the page that is already open and
 * leaves the session exactly as it found it.
 *
 * Since v1.5.31 the read starts over plain HTTPS instead
 * ([HttpUsageReader]): discovery plus the action POST run
 * through an HTTP client carrying the session's own cookies,
 * the way the two open-source muse.ai readers do it, because
 * the in-page fetch kept failing on the phone after every
 * discovery fix. Only when the HTTP attempt fails for a reason
 * other than a signed-out session does the reader fall back to
 * the in-page route (the kickoff script in
 * [UsageScripts.ACTION_KICKOFF_JS]) on the already-loaded page.
 * Both routes parse with [SubscriptionParser] and store through
 * the same [storeUsage]; either route's HTTP status lands in
 * the diagnostic detail, so a failed check says where it
 * stopped instead of only naming a label.
 *
 * Quota checks are automatic since v1.5.31, by the owner's
 * direct order (the "Check quota" button is gone). This reader
 * is created and started by [MuseSessionActivity] whenever the
 * session's page finishes loading and no read has completed
 * yet, and by the per-account checker service when the user
 * asks from the dashboard: a tap on the extra-tokens pill, the
 * dashboard opening, or a pull-to-refresh there (v1.5.14; the
 * dashboard runs those through its one-at-a-time queue, never
 * in parallel, and never on a timer or an alarm). It only ever
 * reads the one account whose page hosts it.
 *
 * [deferOnNotSignedIn] is the session's auto-detect rule: when
 * the session's page is still the sign-in screen, a
 * not-signed-in outcome is not recorded and does not raise the
 * session-ended marker - the read ends quietly (ok=false,
 * reason=null) and the session retries on the next page load,
 * once the login has landed. The dashboard's headless read
 * keeps the old behaviour (defer off): a session that answers
 * signed-out there really is signed out.
 *
 * The read itself: the HTTP route discovers the page's
 * subscription server action id (from the homepage's script
 * chunks, then from the site's settings loader; the pinned id
 * is only the last resort), calls the action with the agreement
 * argument the proven readers use, and retries once on a fresh
 * discovery when the answer says the id went stale (v1.5.12;
 * the mechanism mirrors the two open-source muse.ai readers
 * that work, see DOKUMENTASI.md). The reader polls the stashed
 * outcome, fetches the response text and parses the
 * subscription object out of it (see [SubscriptionParser]). A reading that
 * carries the token total or the remaining percentage is stored
 * and ends the read as a success. A reading without those
 * figures (weekly-only or plan-only) is still stored - it feeds
 * the card's weekly marker - but the read counts as
 * unconfirmed, exactly as the old multi-route reader treated
 * its partials. When the action cannot be called or its answer
 * cannot be parsed, nothing new is stored and the previously
 * stored values stay exactly as they were. Either way the
 * outcome is written to [UsageDiagStore] under this account's
 * own slot, and [onDone] fires exactly once with the result.
 */
class UsageReader(
    context: Context,
    private val slotId: String,
    private val webView: WebView,
    private val deferOnNotSignedIn: Boolean = false,
    private val onDone: (
        ok: Boolean,
        reading: UsageParser.Reading?,
        reason: String?,
        http: Int,
    ) -> Unit,
) {

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var started = false
    private var finished = false

    /** Any page finished loading since the read started. */
    private var anyPageLoaded = false

    /** The page showed a sign-in affordance instead of the app. */
    private var sawLogin = false

    /** How many times the server-action result has been polled. */
    private var actionPollCount = 0

    /**
     * The last HTTP status any route of this read saw (0 when
     * no answer came back). It is appended to the diagnostic
     * detail (v1.5.31), so a failed check records where it
     * stopped instead of only naming a label.
     */
    private var lastHttp: Int = 0

    /**
     * How the server-action route ended when it produced
     * nothing usable (route key -> failure key). With a single
     * route this holds at most one entry; it still feeds the
     * diagnostic record's detail field in the established
     * machine form.
     */
    private val routeOutcomes = LinkedHashMap<String, String>()

    /** The last-check diagnostic was written for this read. */
    private var diagRecorded = false

    /** Only an explicit server rejection may stamp dead. */
    private var definitiveDead = false

    private val actionKickoffRunnable = Runnable { evaluateActionKickoff() }
    private val actionPollRunnable = Runnable { pollActionResult() }
    private val stageTimeoutRunnable = Runnable { onStageTimeout() }
    private val hardCapRunnable = Runnable {
        if (!finished) {
            val reason = recordDiagFailure(null)
            finish(ok = false, reading = null, reason = reason)
        }
    }

    /**
     * Begins the read on the page the session is currently
     * showing. The HTTP route ([HttpUsageReader]) runs first,
     * on its own thread: it needs no page at all, only this
     * account's cookies. A definitive answer from it - a
     * reading, or a signed-out session - ends the read right
     * there and the in-page route never starts. Any other
     * HTTP failure falls through to the in-page kickoff below,
     * posted with the same settle delay the checker used after
     * a page load, and the stage timeout is re-armed so the
     * in-page route gets its full budget after the HTTP attempt.
     * [pageAlreadyLoaded] tells the reader the WebView already
     * finished loading a page (the auto trigger fires from a
     * page-finished event), so a later failure is not misread
     * as "the page did not load".
     */
    fun start(pageAlreadyLoaded: Boolean) {
        if (started || finished) return
        started = true
        anyPageLoaded = pageAlreadyLoaded
        sawLogin = false
        actionPollCount = 0
        lastHttp = 0
        routeOutcomes.clear()
        diagRecorded = false
        definitiveDead = false
        armStageTimeout()
        // Hard cap, mirroring the old service visit: a read never
        // lingers longer than ~4 minutes, however it is stuck.
        mainHandler.postDelayed(hardCapRunnable, 100_000L)
        HttpUsageReader.read(appContext) { result ->
            if (finished) return@read
            when (result) {
                is HttpUsageReader.Result.Success -> onHttpSuccess(result)
                is HttpUsageReader.Result.Alive -> {
                    // Build 98: auth/check hidup, kuota gagal.
                    // Stempel bukti hidup, bersihkan stempel
                    // mati lama, selesai ambigu untuk kuota.
                    lastHttp = result.http
                    try {
                        AccountMetaStore.update(
                            appContext, slotId) {
                            it.copy(
                                sessionEnded = false,
                                sessionEndedAt = 0L,
                                sessionVerifiedAt =
                                    System.currentTimeMillis(),
                                sessionConfirmed = true)
                        }
                    } catch (_: Exception) { }
                    routeOutcomes.putIfAbsent(
                        ROUTE_SERVER_ACTION, result.reason)
                    val reason = recordDiagFailure(null)
                    finish(ok = false, reading = null,
                        reason = reason)
                }
                is HttpUsageReader.Result.NotSignedIn -> {
                    lastHttp = result.http
                    // Build 98 akar false Mati: baris lama
                    // menimpa definitive=false jadi true di
                    // jalur refresh, cookie dingin ambigu
                    // tetap stempel mati. Sekarang definitive
                    // hanya dari auth/check terkonfirmasi.
                    definitiveDead = result.definitive
                    if (deferOnNotSignedIn) {
                        finishDeferredLogin()
                    } else {
                        sawLogin = result.definitive
                        routeOutcomes.putIfAbsent(
                            ROUTE_SERVER_ACTION, REASON_NOT_SIGNED_IN,
                        )
                        val reason = recordDiagFailure(null)
                        finish(ok = false, reading = null, reason = reason)
                    }
                }
                is HttpUsageReader.Result.Failed -> {
                    lastHttp = result.http
                    if (result.http == 429) {
                        // Rate limited: the in-page route would
                        // only hammer the same limit. End now;
                        // the coordinator brakes and retries.
                        routeOutcomes.putIfAbsent(
                            ROUTE_SERVER_ACTION,
                            REASON_ACTION_REQUEST_FAILED,
                        )
                        val reason = recordDiagFailure(null)
                        finish(ok = false, reading = null,
                            reason = reason)
                    } else {
                        armStageTimeout()
                        mainHandler.postDelayed(
                            actionKickoffRunnable, 2_500L)
                    }
                }
            }
        }
    }

    /**
     * The HTTP route's answer carried a reading: the same
     * store-and-finish the in-page route applies to its parsed
     * text (see [fetchActionText]).
     */
    private fun onHttpSuccess(result: HttpUsageReader.Result.Success) {
        if (finished) return
        lastHttp = result.http
        val reading = result.reading
        if (reading.tokensLeft != null || reading.remainingPct != null) {
            storeUsage(reading)
            recordDiag(
                ok = true, route = ROUTE_SERVER_ACTION, reading = reading,
            )
            finish(ok = true, reading = reading, reason = null)
        } else {
            storeUsage(reading)
            val reason = recordDiagFailure(reading)
            finish(ok = false, reading = null, reason = reason)
        }
    }

    /**
     * Ends a session auto-check that found the sign-in screen
     * (v1.5.31): no diagnostic is recorded and the
     * session-ended marker is not raised - the session simply
     * retries on the next page load, once the login has
     * landed. The caller reads this as ok=false with a null
     * reason.
     */
    private fun finishDeferredLogin() {
        if (finished) return
        finished = true
        mainHandler.removeCallbacksAndMessages(null)
        onDone(false, null, null, lastHttp)
    }

    /**
     * The host forwards its WebView's page-finished events here.
     * The single route runs in-page on its own timers, so the
     * event only records that a page did load (a failure on a
     * page that never loaded reads differently in diagnostics).
     */
    fun onPageFinished(url: String?) {
        if (finished || !started) return
        anyPageLoaded = true
    }

    /** Stops the read silently (the session is going away). */
    fun cancel() {
        if (finished) return
        finished = true
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun finish(
        ok: Boolean,
        reading: UsageParser.Reading?,
        reason: String?,
    ) {
        if (finished) return
        finished = true
        mainHandler.removeCallbacksAndMessages(null)
        // The card's session-ended marker (v1.5.14) is kept
        // here, in the one funnel every check ends through -
        // the in-session read and the dashboard's headless read
        // alike. A check that found the account signed out
        // raises the marker; a stored reading clears it again
        // (see storeUsage). Nothing else touches it.
        if (!ok && reason == REASON_NOT_SIGNED_IN &&
            definitiveDead) {
            try {
                AccountMetaStore.update(appContext, slotId) {
                    it.copy(sessionEnded = true, sessionEndedAt = System.currentTimeMillis())
                }
            } catch (_: Exception) {
                // Marking is best effort like everything here.
            }
        }
        onDone(ok, reading, reason, lastHttp)
    }

    /** (Re)arms the timeout of the server-action route. */
    private fun armStageTimeout() {
        mainHandler.removeCallbacks(stageTimeoutRunnable)
        mainHandler.postDelayed(stageTimeoutRunnable, ACTION_TIMEOUT_MS)
    }

    private fun onStageTimeout() {
        if (finished) return
        routeOutcomes.putIfAbsent(
            ROUTE_SERVER_ACTION, REASON_ACTION_REQUEST_FAILED,
        )
        val reason = recordDiagFailure(null)
        finish(ok = false, reading = null, reason = reason)
    }

    /**
     * Step one: kick off the subscription server action inside
     * the signed-in page. The script is fire-and-forget - it
     * stashes its progress on a window global that
     * [pollActionResult] reads back.
     */
    private fun evaluateActionKickoff() {
        if (finished) return
        try {
            webView.evaluateJavascript(UsageScripts.ACTION_KICKOFF_JS) {
                if (finished) return@evaluateJavascript
                actionPollCount = 0
                mainHandler.removeCallbacks(actionPollRunnable)
                mainHandler.postDelayed(actionPollRunnable, 1_500L)
            }
        } catch (_: Exception) {
            routeOutcomes.putIfAbsent(
                ROUTE_SERVER_ACTION, REASON_ACTION_REQUEST_FAILED,
            )
            val reason = recordDiagFailure(null)
            finish(ok = false, reading = null, reason = reason)
        }
    }

    /**
     * Step two: poll the kicked-off action. "done" fetches the
     * response text and parses it; "login" and "error" end the
     * read as failures; anything else polls again until the
     * route timeout ends the read.
     */
    private fun pollActionResult() {
        if (finished) return
        try {
            webView.evaluateJavascript(UsageScripts.ACTION_POLL_JS) { result ->
                if (finished) return@evaluateJavascript
                val status = parseActionStatus(result)
                when (status?.optString("status")) {
                    "done" -> fetchActionText()
                    "login" -> {
                        // v1.5.31: a session auto-check that lands
                        // on the sign-in screen defers instead of
                        // concluding the session ended (see
                        // finishDeferredLogin).
                        if (deferOnNotSignedIn) {
                            finishDeferredLogin()
                            return@evaluateJavascript
                        }
                        sawLogin = true
                        routeOutcomes.putIfAbsent(
                            ROUTE_SERVER_ACTION, REASON_NOT_SIGNED_IN,
                        )
                        val reason = recordDiagFailure(null)
                        finish(ok = false, reading = null, reason = reason)
                    }
                    "error" -> {
                        // v1.5.12: an HTTP 401/403 from the
                        // action call means the session is signed
                        // out, whatever the script's own flags
                        // say; only a call that ran on the pinned
                        // fallback id reports the id as missing.
                        val http = status?.optInt("http") ?: 0
                        lastHttp = http
                        if ((http == 401 || http == 403) && deferOnNotSignedIn) {
                            finishDeferredLogin()
                            return@evaluateJavascript
                        }
                        val reason = when {
                            http == 401 || http == 403 -> {
                                // 403 in-page bisa bot
                                // protection; bukan vonis.
                                REASON_ACTION_REQUEST_FAILED
                            }
                            status?.optBoolean("idMissing") == true ->
                                REASON_ACTION_ID_NOT_FOUND
                            else -> REASON_ACTION_REQUEST_FAILED
                        }
                        routeOutcomes.putIfAbsent(ROUTE_SERVER_ACTION, reason)
                        val diagReason = recordDiagFailure(null)
                        finish(ok = false, reading = null, reason = diagReason)
                    }
                    else -> {
                        actionPollCount++
                        if (actionPollCount <= ACTION_POLL_MAX) {
                            mainHandler.removeCallbacks(actionPollRunnable)
                            mainHandler.postDelayed(actionPollRunnable, 1_500L)
                        }
                        // Past the poll budget the route timeout
                        // (already armed) ends the read.
                    }
                }
            }
        } catch (_: Exception) {
            routeOutcomes.putIfAbsent(
                ROUTE_SERVER_ACTION, REASON_ACTION_REQUEST_FAILED,
            )
            val reason = recordDiagFailure(null)
            finish(ok = false, reading = null, reason = reason)
        }
    }

    /** Parses the small JSON status object of the action poll. */
    private fun parseActionStatus(result: String?): org.json.JSONObject? {
        val text = unwrapJsString(result) ?: return null
        return try {
            org.json.JSONObject(text)
        } catch (_: Exception) {
            null
        }
    }

    /** Step three: pull the response text and parse it. */
    private fun fetchActionText() {
        if (finished) return
        try {
            webView.evaluateJavascript(UsageScripts.ACTION_TEXT_JS) { result ->
                if (finished) return@evaluateJavascript
                val reading = SubscriptionParser.parse(result)
                if (reading != null &&
                    (reading.tokensLeft != null || reading.remainingPct != null)
                ) {
                    // The figures are in: store and finish.
                    storeUsage(reading)
                    recordDiag(
                        ok = true, route = ROUTE_SERVER_ACTION, reading = reading,
                    )
                    finish(ok = true, reading = reading, reason = null)
                } else {
                    // No figures: a weekly-only or plan-only
                    // reading is still stored (it feeds the
                    // card's weekly marker) but the read counts
                    // as unconfirmed; an unparseable answer
                    // stores nothing at all.
                    if (reading == null) {
                        routeOutcomes.putIfAbsent(
                            ROUTE_SERVER_ACTION, REASON_ACTION_PARSE_FAILED,
                        )
                    }
                    storeUsage(reading)
                    val reason = recordDiagFailure(reading)
                    finish(ok = false, reading = null, reason = reason)
                }
            }
        } catch (_: Exception) {
            routeOutcomes.putIfAbsent(
                ROUTE_SERVER_ACTION, REASON_ACTION_REQUEST_FAILED,
            )
            val reason = recordDiagFailure(null)
            finish(ok = false, reading = null, reason = reason)
        }
    }

    /** Unwraps a plain string answer from evaluateJavascript. */
    private fun unwrapJsString(result: String?): String? {
        if (result.isNullOrBlank() || result == "null") return null
        return try {
            JSONTokener(result).nextValue() as? String
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Machine-form per-route failure list for the diagnostic,
     * with the last HTTP status appended when one was seen
     * (v1.5.31): "server-action=action-id-not-found;http=400".
     */
    private fun routeDetail(): String? {
        val base = if (routeOutcomes.isEmpty()) {
            null
        } else {
            routeOutcomes.entries.joinToString(";") { (route, reason) ->
                "$route=$reason"
            }
        }
        return if (lastHttp > 0) {
            (base?.let { "$it;" } ?: "") + "http=$lastHttp"
        } else {
            base
        }
    }

    /** Writes the last-check diagnostic (at most once per read). */
    private fun recordDiag(ok: Boolean, route: String, reading: UsageParser.Reading?) {
        if (diagRecorded) return
        diagRecorded = true
        val name = AccountStore.nameOf(appContext, slotId) ?: return
        try {
            UsageDiagStore.record(
                appContext,
                slotId,
                UsageDiagStore.Record(
                    timeMs = System.currentTimeMillis(),
                    accountName = name,
                    route = route,
                    ok = ok,
                    tokensLeft = reading?.tokensLeft,
                    remainingPct = reading?.remainingPct,
                    reason = null,
                    detail = routeDetail(),
                    planFound = reading?.planName != null,
                    resetFound = reading?.weeklyReset != null,
                    subKeys = reading?.diagKeys
                        ?.joinToString(";")?.take(1500),
                    planValue = reading?.planName,
                    resetValue = reading?.weeklyReset,
                ),
            )
        } catch (_: Exception) {
            // Diagnostics are best effort like everything here.
        }
    }

    /**
     * Failure counterpart of [recordDiag]; picks the reason,
     * records it under this account's slot, and returns the
     * reason so the caller can report it. [reading] is the
     * figure-less reading the parse produced, when it produced
     * one, so the record can still note whether the plan name
     * and the reset date were seen.
     */
    private fun recordDiagFailure(reading: UsageParser.Reading?): String {
        val reason = routeOutcomes[ROUTE_SERVER_ACTION] ?: when {
            sawLogin -> REASON_NOT_SIGNED_IN
            !anyPageLoaded -> REASON_PAGE_NOT_LOADED
            else -> REASON_USAGE_NOT_FOUND
        }
        if (ROUTE_SERVER_ACTION !in routeOutcomes) {
            routeOutcomes[ROUTE_SERVER_ACTION] = reason
        }
        if (!diagRecorded) {
            diagRecorded = true
            val name = AccountStore.nameOf(appContext, slotId)
            if (name != null) {
                try {
                    UsageDiagStore.record(
                        appContext,
                        slotId,
                        UsageDiagStore.Record(
                            timeMs = System.currentTimeMillis(),
                            accountName = name,
                            route = ROUTE_SERVER_ACTION,
                            ok = false,
                            tokensLeft = null,
                            remainingPct = null,
                            reason = reason,
                            detail = routeDetail(),
                            planFound = reading?.planName != null,
                            resetFound = reading?.weeklyReset != null,
                            subKeys = reading?.diagKeys
                                ?.joinToString(";")?.take(1500),
                            planValue = reading?.planName,
                            resetValue = reading?.weeklyReset,
                        ),
                    )
                } catch (_: Exception) {
                    // Diagnostics are best effort like everything here.
                }
            }
        }
        return reason
    }

    private fun storeUsage(reading: UsageParser.Reading?) {
        if (reading == null) {
            // Nothing parseable in the answer: keep the
            // previously stored values exactly as they were.
            // usageConfirmed in the meta keeps telling whether
            // those values ever came from a real reading.
            return
        }
        // A reading only "confirms" the stored figures when it
        // carried the token total or the remaining percentage; a
        // weekly-only reading updates the weekly figure but leaves
        // the previous confirmation state alone.
        val confirm = reading.tokensLeft != null || reading.remainingPct != null
        try {
            AccountMetaStore.update(appContext, slotId) { meta ->
                meta.copy(
                    usage = reading.remainingPct ?: meta.usage,
                    usageUsedPct = reading.usedPct ?: meta.usageUsedPct,
                    usageLeftPct = reading.leftPct ?: meta.usageLeftPct,
                    tokensLeft = reading.tokensLeft ?: meta.tokensLeft,
                    tokensLeftRaw = reading.tokensLeftRaw ?: meta.tokensLeftRaw,
                    planName = reading.planName ?: meta.planName,
                    // v1.5.26: a reset date the parser rejected as
                    // impossible is stored as the invalid marker,
                    // so the card shows "Tidak valid" / "Invalid"
                    // instead of keeping the old date as if it
                    // were still true. A later valid read
                    // overwrites the marker.
                    weeklyReset = if (reading.resetInvalid) {
                        Strings.INVALID_RESET_DATE
                    } else {
                        reading.weeklyReset ?: meta.weeklyReset
                    },
                    usageReadAt = System.currentTimeMillis(),
                    usageConfirmed = if (confirm) true else meta.usageConfirmed,
                    // v1.5.14: the card's "last checked" stamp
                    // moves only on a confirmed read, and any
                    // stored reading proves the session answered,
                    // so a session-ended marker from an earlier
                    // check clears.
                    lastCheckAt = if (confirm) {
                        System.currentTimeMillis()
                    } else {
                        meta.lastCheckAt
                    },
                    sessionEnded = false,
                    sessionEndedAt = 0L,
                    sessionVerifiedAt = System.currentTimeMillis(),
                    sessionConfirmed = true,
                )
            }
        } catch (_: Exception) {
            // Persistence is best effort too.
        }
        // v1.5.16: the quota alerts feed on the figures just
        // stored, here in the one funnel every check (session,
        // pill, dashboard queue) ends through. The alerter
        // applies its own gates and anti-spam state; it never
        // starts a check and never wakes a sleeping account.
        QuotaAlerter.onUsageStored(appContext, slotId)
        try {
            UsageHistoryStore.recordReading(
                appContext, slotId, reading.tokensLeft,
                reading.topupBalance, reading.topupTotal,
            )
        } catch (_: Exception) {
        }
    }

    companion object {
        /** Kait document-start: script tangkap login dipasang
         *  sebelum halaman jalan (bila WebView mendukung),
         *  cadangan onPageFinished di sesi tetap ada. */
        fun installIdentityHook(webView: WebView) {
            try {
                if (androidx.webkit.WebViewFeature.isFeatureSupported(
                        androidx.webkit.WebViewFeature
                            .DOCUMENT_START_SCRIPT,
                    )
                ) {
                    androidx.webkit.WebViewCompat
                        .addDocumentStartJavaScript(
                            webView,
                            LoginCaptureScript.JS,
                            setOf("https://muse.ai", "https://auth.muse.ai"),
                        )
                }
            } catch (_: Exception) {
            }
        }

        /**
         * Budget for the whole server-action route. Since
         * v1.5.12 the kickoff may discover the action id from
         * the site's chunks and retry once on a stale id, so
         * the route gets more room than the old fixed-id call
         * needed; the hard cap still bounds the whole read.
         */
        private const val ACTION_TIMEOUT_MS = 40_000L

        /** Polls of the action status before giving the route up. */
        private const val ACTION_POLL_MAX = 45

        // Diagnostic route key (see UsageDiagStore / Strings).
        private const val ROUTE_SERVER_ACTION = "server-action"

        // Diagnostic failure keys (see Strings.diagFailureLabel).
        private const val REASON_PAGE_NOT_LOADED = "page-not-loaded"
        private const val REASON_USAGE_NOT_FOUND = "usage-not-found"
        private const val REASON_NOT_SIGNED_IN = "not-signed-in"
        private const val REASON_ACTION_ID_NOT_FOUND = "action-id-not-found"
        private const val REASON_ACTION_REQUEST_FAILED = "action-request-failed"
        private const val REASON_ACTION_PARSE_FAILED = "action-parse-failed"
    }
}
