package tech.musespace.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/**
 * Backend baru build 94, ditulis dari nol di atas primitif
 * 1.5.36 (UnreadChecker/UsageReader/HttpUsageReader/
 * QuotaQueue/AccountStore/AccountMetaStore/SessionBackup).
 * Backend build 93 dibuang total; file ini hanya menyediakan
 * permukaan API yang FE93 panggil, dengan perilaku:
 * - refresh antrean kuota satu-satu (pola 1.5.36 terbukti),
 *   progress attempt pertama tiap akun bergerak realtime,
 *   profil tidak ada selesai lokal seketika bukan vonis mati;
 * - Mati hanya penolakan server eksplisit (provenDead);
 * - import sukses penuh saja yang refresh, partial/gagal/
 *   cancel tidak refresh dan tidak merusak data (snapshot);
 * - email hanya dari ketikan terbukti login / file yang
 *   mengisi kosong, tidak pernah ditebak.
 */

object RefreshLogic {
    enum class Trigger {
        DAILY, LOGIN, ADD, IMPORT, MANUAL, POST_INSTALL,
        OPEN, FIRST_OPEN, RESUME, TAB, PULL_DOWN,
    }
    enum class AlarmMode { EXACT, INEXACT_WITH_JOB }
    data class DailyPlan(
        val nextTriggerAtMs: Long,
        val nextCycle: String,
        val dueCycle: String?,
    )
    data class EmailDecision(val save: Boolean, val reason: String)
    val DAILY_TIME: LocalTime = LocalTime.of(7, 0)

    fun shouldRefresh(
        trigger: Trigger,
        importSucceeded: Boolean = false,
    ): Boolean = when (trigger) {
        Trigger.DAILY, Trigger.LOGIN, Trigger.ADD,
        Trigger.MANUAL -> true
        Trigger.IMPORT -> importSucceeded
        Trigger.OPEN, Trigger.FIRST_OPEN, Trigger.RESUME, Trigger.POST_INSTALL,
        Trigger.TAB, Trigger.PULL_DOWN -> false
    }

    fun importSucceeded(
        totalInFile: Int,
        restoredOrApplied: Int,
        failed: Int,
        cancelled: Boolean = false,
    ): Boolean = !cancelled && totalInFile > 0 &&
        restoredOrApplied == totalInFile && failed == 0

    fun planSlots(
        trigger: Trigger,
        allSlots: List<String>,
        targetSlots: List<String> = emptyList(),
        importSucceeded: Boolean = false,
    ): List<String> {
        if (!shouldRefresh(trigger, importSucceeded)) return emptyList()
        val targets = targetSlots.distinct()
        return if (targets.isNotEmpty()) targets.filter { it in allSlots }
        else allSlots
    }

    fun mergeTargets(
        existing: List<String>,
        incoming: List<String>,
    ): List<String> = (existing + incoming).distinct()

    fun dateKey(date: LocalDate): String = date.toString()

    fun cycleAt(nowMs: Long, zone: ZoneId): String =
        dateKey(
            java.time.Instant.ofEpochMilli(nowMs).atZone(zone)
                .toLocalDate(),
        )

    /** Rencana harian hanya untuk label siklus; penjadwalan
     *  nyata memakai rantai alarm cek 1.5.36, bukan janji
     *  07.00 saat app tertutup. */
    fun dailyPlan(
        nowMs: Long,
        zone: ZoneId,
        completedCycle: String?,
        runningCycle: String? = null,
    ): DailyPlan {
        val now = java.time.Instant.ofEpochMilli(nowMs).atZone(zone)
        val today7 = now.toLocalDate().atTime(DAILY_TIME).atZone(zone)
        val due = if (!now.isBefore(today7) &&
            completedCycle != dateKey(now.toLocalDate()) &&
            runningCycle != dateKey(now.toLocalDate())
        ) dateKey(now.toLocalDate()) else null
        val next = if (now.isBefore(today7)) today7
        else today7.plusDays(1)
        return DailyPlan(
            nextTriggerAtMs = next.toInstant().toEpochMilli(),
            nextCycle = dateKey(next.toLocalDate()),
            dueCycle = due,
        )
    }

    fun alarmMode(exactAlarmAllowed: Boolean): AlarmMode =
        if (exactAlarmAllowed) AlarmMode.EXACT
        else AlarmMode.INEXACT_WITH_JOB

    fun acceptWrite(
        currentGeneration: Long,
        runGeneration: Long,
        runOpen: Boolean,
    ): Boolean = runOpen && currentGeneration == runGeneration

    fun isStaleRun(
        startedAtMs: Long,
        deadlineMs: Long,
        nowMs: Long,
    ): Boolean = startedAtMs > 0L && deadlineMs > 0L &&
        nowMs > deadlineMs

    const val MAX_PARALLEL = 4
    const val MAX_RETRIES = 1
    const val ACCOUNT_TIMEOUT_MS = 80_000L
    const val LOADING_CAP_MS = 10 * 60_000L
    const val RUNNING_STALE_MS = 80_000L

    fun brakedGate(currentGate: Int): Int = 1 // 429: gate turun ke 1
    fun retryDelayMs(retryIndex: Int): Long = 10_000L

    fun shouldRetry(httpStatus: Int, retriesDone: Int): Boolean =
        retriesDone < MAX_RETRIES &&
            (httpStatus == 429 || httpStatus >= 500 || httpStatus == 0)

    // Only transient failures retry. profile-missing,
    // usage-not-found and action-id-not-found fail the
    // same way on an immediate retry and only kept the
    // progress label stuck below total (build 96 29/32).
    val RETRYABLE_REASONS = setOf(
        "action-request-failed", "page-not-loaded", "timeout",
    )
    val TERMINAL_REASONS = setOf("not-signed-in")

    fun isRetryable(
        httpStatus: Int,
        reason: String?,
        retriesDone: Int,
    ): Boolean = retriesDone < MAX_RETRIES &&
        reason !in TERMINAL_REASONS &&
        (shouldRetry(httpStatus, retriesDone) ||
            reason in RETRYABLE_REASONS)

    fun shouldBrake(httpStatus: Int, retryAfterMs: Long): Boolean =
        httpStatus == 429 || retryAfterMs > 0L

    fun cooldownUntilMs(
        nowMs: Long,
        httpStatus: Int,
        retryAfterMs: Long,
        currentUntilMs: Long,
    ): Long = if (shouldBrake(httpStatus, retryAfterMs)) {
        maxOf(currentUntilMs, nowMs + retryAfterMs.coerceAtLeast(10_000L))
    } else currentUntilMs

    fun cleanEmail(raw: String?): String? {
        val v = raw?.trim()?.lowercase() ?: return null
        if (v.length !in 3..254) return null
        val at = v.indexOf('@')
        if (at <= 0 || at != v.lastIndexOf('@')) return null
        val domain = v.substring(at + 1)
        if (!domain.contains('.') || domain.startsWith(".") ||
            domain.endsWith(".") || v.any { it.isWhitespace() }
        ) return null
        return v
    }

    fun emailDecision(
        candidate: String?,
        loginProven: Boolean,
        slotMatches: Boolean,
        profileMatches: Boolean,
        freshLoginProof: Boolean,
        viewerId: String? = null,
        viewerMatchesStored: Boolean = true,
    ): EmailDecision {
        val email = cleanEmail(candidate)
            ?: return EmailDecision(false, "no-email")
        if (!loginProven || !freshLoginProof) {
            return EmailDecision(false, "not-proven")
        }
        if (!slotMatches || !profileMatches || !viewerMatchesStored) {
            return EmailDecision(false, "slot-mismatch")
        }
        return EmailDecision(true, email)
    }
}

object RefreshCoordinator {
    const val ACTION_DAILY = "tech.musespace.app.action.DAILY_REFRESH"
    const val EXTRA_TRIGGER = "refresh_trigger"
    const val EXTRA_SLOTS = "refresh_slots"
    const val EXTRA_CYCLE = "refresh_cycle"
    const val EXTRA_RUN_ID = "refresh_run_id"
    const val EXTRA_ATTEMPT_ID = "refresh_attempt_id"
    const val EXTRA_GENERATION = "refresh_generation"
    const val EXTRA_QUIET = "refresh_quiet"

    data class SnapshotAccount(
        val slot: String,
        val name: String,
        val meta: AccountMeta,
        val status: String,
        val email: String,
    )

    data class Snapshot(
        val runId: String,
        val trigger: String,
        val done: Int,
        val total: Int,
        val attempted: Int = done,
        val terminal: Int = 0,
        val pendingRetries: Int = 0,
        val accounts: List<SnapshotAccount>,
        val history: List<JSONObject>,
    )

    private const val PREFS = "be94_refresh"
    private val lock = Any()

    private fun prefs(c: Context) =
        c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private data class Run(
        var runId: String = "",
        var trigger: String = "",
        var generation: Long = 1L,
        var startedAt: Long = 0L,
        var queue: MutableList<String> = mutableListOf(),
        var current: String? = null,
        var currentSince: Long = 0L,
        var running: MutableMap<String, Long> = mutableMapOf(),
        var gate: Int = RefreshLogic.MAX_PARALLEL,
        var attempted: MutableSet<String> = mutableSetOf(),
        var total: Int = 0,
        var retries: MutableMap<String, Int> = mutableMapOf(),
        var lastImportFull: Boolean = false,
        var lastImportAt: Long = 0L,
    )

    private fun load(c: Context): Run {
        val p = prefs(c)
        val raw = p.getString("run", null) ?: return Run(
            generation = p.getLong("generation", 1L),
            lastImportFull = p.getBoolean("last_import_full", false),
            lastImportAt = p.getLong("last_import_at", 0L),
        )
        return try {
            val o = JSONObject(raw)
            Run(
                runId = o.optString("runId"),
                trigger = o.optString("trigger"),
                generation = o.optLong("generation", 1L),
                startedAt = o.optLong("startedAt"),
                queue = o.optJSONArray("queue")?.let { a ->
                    MutableList(a.length()) { a.optString(it) }
                } ?: mutableListOf(),
                current = o.optString("current").ifBlank { null },
                currentSince = o.optLong("currentSince"),
                running = o.optJSONObject("running")?.let { m ->
                    m.keys().asSequence()
                        .associateWith { m.optLong(it) }
                        .toMutableMap()
                } ?: mutableMapOf(),
                gate = o.optInt("gate", RefreshLogic.MAX_PARALLEL)
                    .coerceIn(1, RefreshLogic.MAX_PARALLEL),
                attempted = o.optJSONArray("attempted")?.let { a ->
                    (0 until a.length()).map { a.optString(it) }.toMutableSet()
                } ?: mutableSetOf(),
                total = o.optInt("total"),
                retries = o.optJSONObject("retries")?.let { m ->
                    m.keys().asSequence()
                        .associateWith { m.optInt(it) }
                        .toMutableMap()
                } ?: mutableMapOf(),
                lastImportFull = p.getBoolean("last_import_full", false),
                lastImportAt = p.getLong("last_import_at", 0L),
            )
        } catch (_: Exception) {
            Run(generation = p.getLong("generation", 1L))
        }
    }

    private fun save(c: Context, r: Run) {
        val o = JSONObject()
            .put("runId", r.runId).put("trigger", r.trigger)
            .put("generation", r.generation)
            .put("startedAt", r.startedAt)
            .put("queue", JSONArray(r.queue))
            .put("current", r.running.keys.firstOrNull() ?: r.current ?: "")
            .put("currentSince", r.running.values.firstOrNull()
                ?: r.currentSince)
            .put("running", JSONObject(
                r.running.mapValues { it.value as Any }))
            .put("gate", r.gate)
            .put("attempted", JSONArray(r.attempted.toList()))
            .put("total", r.total)
            .put("retries", JSONObject(
                r.retries.mapValues { it.value as Any }))
        prefs(c).edit().putString("run", o.toString())
            .putLong("generation", r.generation)
            .putBoolean("last_import_full", r.lastImportFull)
            .putLong("last_import_at", r.lastImportAt)
            .commit()
    }

    fun wipeState(context: Context) {
        synchronized(lock) {
            prefs(context).edit().clear().commit()
        }
    }

    fun currentGeneration(context: Context): Long = try {
        prefs(context).getLong("generation", 1L)
    } catch (_: Exception) {
        1L
    }

    /** Catat hasil import terakhir; refresh IMPORT hanya
     *  jalan bila sukses penuh baru saja tercatat. */
    fun noteImportOutcome(context: Context, full: Boolean) {
        synchronized(lock) {
            val r = load(context)
            r.lastImportFull = full
            r.lastImportAt = System.currentTimeMillis()
            save(context, r)
        }
    }

    fun snapshot(context: Context): Snapshot? {
        val r = synchronized(lock) { load(context) }
        if (r.runId.isBlank() || r.total <= 0) return null
        val done = r.attempted.size.coerceAtMost(r.total)
        if (done >= r.total && r.running.isEmpty() && r.queue.isEmpty()) {
            return null
        }
        val app = context.applicationContext
        val accounts = AccountStore.load(app).map { (slot, name) ->
            val meta = AccountMetaStore.get(app, slot)
            SnapshotAccount(
                slot = slot, name = name, meta = meta,
                status = when (AccountMetaStore.statusOf(app, slot)) {
                    AccountStatus.SLEEPING -> "Tidur"
                    AccountStatus.ACTIVE -> "Aktif"
                    AccountStatus.NOT_LOGGED_IN -> "Mati"
                },
                email = meta.email ?: "",
            )
        }
        return Snapshot(
            runId = r.runId, trigger = r.trigger,
            done = done, total = r.total, attempted = done,
            terminal = done, pendingRetries = 0,
            accounts = accounts,
            history = UsageHistoryStore.history(app),
        )
    }

    /** Transaksi import: generasi naik hanya bila blok
     *  menyatakan ada yang mendarat; kerja refresh lama
     *  dibatalkan supaya tidak menimpa data import. */
    fun importTransaction(
        context: Context,
        block: () -> Boolean,
    ): Boolean = synchronized(lock) {
        val landed = try {
            block()
        } catch (_: Exception) {
            false
        }
        if (landed) {
            val r = load(context)
            r.generation += 1
            r.runId = ""; r.queue.clear(); r.current = null; r.running.clear()
            r.attempted.clear(); r.total = 0
            save(context, r)
        }
        landed
    }

    fun beginSuccessfulImport(context: Context) {
        synchronized(lock) {
            val r = load(context)
            r.generation += 1
            r.runId = ""; r.queue.clear(); r.current = null; r.running.clear()
            r.attempted.clear(); r.total = 0
            save(context, r)
        }
    }

    fun acceptWrite(
        context: Context,
        runId: String,
        generation: Long,
        block: () -> Unit,
    ): Boolean = acceptWrite(context, runId, generation, "", block)

    fun acceptWrite(
        context: Context,
        runId: String,
        generation: Long,
        attemptId: String,
        block: () -> Unit,
    ): Boolean = synchronized(lock) {
        val r = load(context)
        val ok = RefreshLogic.acceptWrite(
            r.generation, generation, r.runId == runId,
        )
        if (ok) block()
        ok
    }

    fun exactAlarmAllowed(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 31) {
            val am = context.getSystemService(
                android.app.AlarmManager::class.java,
            )
            am?.canScheduleExactAlarms() == true
        } else true
    } catch (_: Exception) {
        false
    }

    /** Penjadwalan nyata = rantai alarm cek 1.5.36 +
     *  auto-backup + pengingat. Tanpa klaim 07.00 tertutup. */
    fun ensureScheduled(context: Context) {
        try {
            UnreadScheduler.scheduleAll(context.applicationContext)
        } catch (_: Exception) {
        }
        try {
            AutoBackupScheduler.reschedule(context.applicationContext)
        } catch (_: Exception) {
        }
        try {
            SessionReminderScheduler.reschedule(context.applicationContext)
            ResetNotifyScheduler.reschedule(context.applicationContext)
        } catch (_: Exception) {
        }
    }

    fun isOnline(context: Context): Boolean = try {
        val cm = context.getSystemService(
            android.net.ConnectivityManager::class.java,
        )
        val net = cm?.activeNetwork
        val caps = net?.let { cm.getNetworkCapabilities(it) }
        caps?.hasCapability(
            android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET,
        ) == true
    } catch (_: Exception) {
        true
    }

    fun onDailyAlarm(context: Context, cycle: String) {
        requestRefresh(context, RefreshLogic.Trigger.DAILY, cycle = cycle)
    }

    fun recover(context: Context) {
        ensureScheduled(context)
        watchdog(context)
    }

    fun maybePostInstallCycle(context: Context) {
        val p = prefs(context)
        val vc = try {
            context.packageManager.getPackageInfo(
                context.packageName, 0,
            ).longVersionCode
        } catch (_: Exception) {
            0L
        }
        if (vc > 0 && p.getLong("last_vc", 0L) != vc) {
            p.edit().putLong("last_vc", vc).commit()
            // Siklus sesudah install/update hanya bila ada akun.
            if (AccountStore.load(context).isNotEmpty()) {
                requestRefresh(
                    context, RefreshLogic.Trigger.POST_INSTALL,
                )
            }
        }
    }

    fun requestRefresh(
        context: Context,
        trigger: RefreshLogic.Trigger,
        targetSlots: List<String> = emptyList(),
        cycle: String = "",
        importSucceeded: Boolean = false,
    ): Boolean {
        val app = context.applicationContext
        // Gerbang import: FE boleh bilang sukses, tapi yang
        // menentukan catatan hasil import terakhir. Partial/
        // gagal/cancel tidak pernah refresh. ImportActivity
        // dan Settings sudah menghitung penuh sendiri dan
        // meneruskan importSucceeded=false untuk partial,
        // jadi catatan hanya mengikat jalur BackupMerge.
        val importOk = if (trigger == RefreshLogic.Trigger.IMPORT) {
            val r = synchronized(lock) { load(app) }
            val fresh = System.currentTimeMillis() - r.lastImportAt <
                10 * 60_000L
            importSucceeded && (!fresh || r.lastImportFull)
        } else importSucceeded
        if (!RefreshLogic.shouldRefresh(trigger, importOk)) return false
        try {
            AccountMetaStore.healLegacyPins(app)
        } catch (_: Exception) {
        }
        val all = AccountStore.load(app).map { it.first }
        val plan = RefreshLogic.planSlots(
            trigger, all, targetSlots, importOk,
        )
        if (plan.isEmpty()) return false
        synchronized(lock) {
            val r = load(app)
            if (r.runId.isNotBlank() && (r.running.isNotEmpty() || r.queue.isNotEmpty())) {
                // Antrean berjalan: gabung target baru yang
                // belum dicoba, total ikut naik, progress
                // tidak mundur.
                val extra = plan.filter {
                    it !in r.attempted && it !in r.running &&
                        it !in r.queue
                }
                r.queue.addAll(extra)
                r.total += extra.size
                save(app, r)
            } else {
                r.runId = UUID.randomUUID().toString()
                r.trigger = trigger.name
                r.startedAt = System.currentTimeMillis()
                r.queue = plan.toMutableList()
                r.current = null
                r.currentSince = 0L
                r.running = mutableMapOf()
                r.gate = RefreshLogic.MAX_PARALLEL
                r.attempted = mutableSetOf()
                r.total = plan.size
                r.retries = mutableMapOf()
                save(app, r)
            }
        }
        Thread { dispatch(app) }.start()
        return true
    }

    /** Watchdog: job macet > batas attempt dianggap selesai
     *  ambigu (verdict dipertahankan), antrean lanjut. */
    fun watchdog(context: Context) {
        val app = context.applicationContext
        var needDispatch = false
        synchronized(lock) {
            val r = load(app)
            if (r.runId.isBlank()) return
            // Heal state lama: current tunggal masuk running.
            if (r.running.isEmpty() && r.current != null) {
                r.running[r.current!!] =
                    if (r.currentSince > 0) r.currentSince
                    else System.currentTimeMillis()
            }
            val now = System.currentTimeMillis()
            val capHit = r.startedAt > 0 &&
                now - r.startedAt > RefreshLogic.LOADING_CAP_MS
            if (capHit) {
                r.attempted.addAll(r.queue)
                r.attempted.addAll(r.running.keys)
                r.queue.clear(); r.running.clear(); r.current = null
                save(app, r)
                return
            }
            // Attempt macet > batas: selesai ambigu, verdict
            // terakhir dipertahankan, slot paralel lain jalan.
            val stale = r.running.filterValues {
                now - it > RefreshLogic.RUNNING_STALE_MS
            }.keys
            if (stale.isNotEmpty()) {
                r.attempted.addAll(stale)
                stale.forEach { r.running.remove(it) }
                save(app, r)
                needDispatch = true
            } else if (r.queue.isNotEmpty() &&
                r.running.size < r.gate) {
                needDispatch = true
            }
        }
        if (needDispatch) Thread { dispatch(app) }.start()
    }

    /** Build 96: paralel terbatas (gate 4, turun ke 1
     *  saat 429). Tiap slot service proses sendiri, jadi
     *  32 akun tidak lagi antre serial satu-satu yang
     *  bikin progress macet di angka kecil. Profil tidak
     *  ada = attempt selesai lokal seketika. */
    fun dispatch(context: Context) {
        val app = context.applicationContext
        while (true) {
            val next: String
            val runId: String
            synchronized(lock) {
                val r = load(app)
                if (r.runId.isBlank()) return
                if (r.queue.isEmpty()) {
                    if (r.running.isEmpty() &&
                        r.attempted.size >= r.total) {
                        r.runId = ""; r.total = 0
                        r.attempted.clear(); r.retries.clear()
                        save(app, r)
                    }
                    return
                }
                if (r.running.size >= r.gate) return
                next = r.queue.removeAt(0)
                r.running[next] = System.currentTimeMillis()
                r.current = next
                runId = r.runId
                save(app, r)
            }
            val profile = File(app.dataDir, "app_webview_$next")
            val hasProfile = profile.exists() &&
                (profile.list()?.isNotEmpty() == true)
            val cls = if (hasProfile)
                UnreadCheckServices.classFor(next) else null
            if (cls == null) {
                onReaderFinished(
                    app, next, runId, ok = false,
                    reason = "profile-missing", http = 0,
                    retryAfterMs = 0L,
                )
                continue
            }
            val started = try {
                val intent = Intent(app, cls)
                    .setAction(UnreadScheduler.ACTION_CHECK_QUOTA)
                    .putExtra(UnreadScheduler.EXTRA_SLOT, next)
                    .putExtra(EXTRA_RUN_ID, runId)
                    .putExtra(EXTRA_QUIET, true)
                if (Build.VERSION.SDK_INT >= 26) {
                    app.startForegroundService(intent)
                } else {
                    app.startService(intent)
                }
                true
            } catch (_: Exception) {
                false
            }
            if (!started) {
                onReaderFinished(
                    app, next, runId, ok = false,
                    reason = "action-request-failed", http = 0,
                    retryAfterMs = 0L,
                )
                continue
            }
            // Lanjut isi slot paralel berikutnya.
        }
    }

    fun onReaderFinished(
        context: Context,
        slotId: String,
        runId: String,
        ok: Boolean,
        reason: String?,
        http: Int,
        retryAfterMs: Long,
    ) = onReaderFinished(
        context, slotId, runId, "", ok, reason, http, retryAfterMs,
    )

    fun onReaderFinished(
        context: Context,
        slotId: String,
        runId: String,
        attemptId: String,
        ok: Boolean,
        reason: String?,
        http: Int,
        retryAfterMs: Long,
    ) {
        val app = context.applicationContext
        synchronized(lock) {
            val r = load(app)
            if (r.runId.isBlank()) return
            if (runId.isNotBlank() && r.runId != runId) return
            // Progress attempt pertama tiap akun.
            r.attempted.add(slotId)
            r.running.remove(slotId)
            if (r.current == slotId) {
                r.current = r.running.keys.firstOrNull()
                r.currentSince = 0L
            }
            r.queue.remove(slotId)
            if (RefreshLogic.shouldBrake(http, retryAfterMs)) {
                r.gate = RefreshLogic.brakedGate(r.gate)
            }
            // Retry sekali untuk gagal ambigu (429/5xx/
            // timeout/profile), bukan vonis mati. Progress
            // tidak mundur; verdict terakhir dipertahankan
            // selama retry belum membuktikan apa pun.
            val doneRetries = r.retries[slotId] ?: 0
            if (!ok && RefreshLogic.isRetryable(
                    http, reason, doneRetries)) {
                r.retries[slotId] = doneRetries + 1
                r.queue.add(slotId)
                // Progress counts terminal accounts only, so
                // done reaches total exactly when the run
                // really ends instead of stalling at 29/32
                // while retries cycle behind the label.
                r.attempted.remove(slotId)
            }
            save(app, r)
        }
        Thread { dispatch(app) }.start()
    }
}

object UsageHistoryStore {
    private fun file(c: Context) =
        File(c.applicationContext.filesDir, "usage_history.json")

    // snapshot ditulis dari banyak proses akun.
    // Tulis di bawah lock file antar proses, ke tmp unik
    // per proses, lalu rename atomik menimpa file lama.
    // Pembaca tidak pernah melihat file setengah tertulis,
    // dan dua penulis tidak saling menimpa tmp yang sama.
    private fun <T> withLock(context: Context, block: () -> T): T {
        val dir = context.applicationContext.filesDir
        dir.mkdirs()
        val lockFile = File(dir, "usage_history.lock")
        var channel: java.nio.channels.FileChannel? = null
        var lock: java.nio.channels.FileLock? = null
        try {
            channel = java.io.RandomAccessFile(lockFile, "rw").channel
            val deadline = System.currentTimeMillis() + 3_000L
            while (lock == null) {
                lock = try {
                    channel.tryLock()
                } catch (_: Exception) {
                    null
                }
                if (lock == null) {
                    if (System.currentTimeMillis() >= deadline) break
                    Thread.sleep(25L)
                }
            }
        } catch (_: Exception) {
        }
        try {
            return block()
        } finally {
            try { lock?.release() } catch (_: Exception) {}
            try { channel?.close() } catch (_: Exception) {}
        }
    }

    private fun readRows(context: Context): List<JSONObject> = try {
        val f = file(context)
        if (!f.exists()) emptyList()
        else {
            val a = JSONArray(f.readText(Charsets.UTF_8))
            List(a.length()) { a.optJSONObject(it) ?: JSONObject() }
                .filter { it.optLong("at") > 0L }
                .sortedBy { it.optLong("at") }
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun writeRows(context: Context, rows: List<JSONObject>) {
        val sorted = rows.sortedBy { it.optLong("at") }
            .takeLast(500)
        val target = file(context)
        val tmp = File(
            target.parentFile,
            "usage_history." + android.os.Process.myPid() +
                "." + Thread.currentThread().id + ".tmp",
        )
        tmp.writeText(JSONArray(sorted).toString(), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            // Rename menimpa seharusnya atomik di Linux;
            // cadangan hanya bila filesystem menolaknya.
            target.delete()
            if (!tmp.renameTo(target)) {
                target.writeText(
                    JSONArray(sorted).toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    @Synchronized
    fun history(context: Context): List<JSONObject> =
        readRows(context)

    /** Riwayat untuk ikut backup . */
    fun exportJson(context: Context): JSONArray =
        JSONArray(readRows(context))

    /**
     * Gabung riwayat impor : union per timestamp,
     * kunci slot file dipetakan ke slot perangkat lewat
     * [slotMap]. Timestamp sama untuk slot yang sama:
     * nilai perangkat dipertahankan, riwayat lokal yang
     * lebih baru atau lebih panjang tidak ditimpa membabi
     * buta; slot lain dari file tetap masuk. Hasil urut
     * waktu, cap 500 baris terakhir sama seperti pencatatan.
     */
    @Synchronized
    fun mergeImported(
        context: Context,
        imported: JSONArray?,
        slotMap: Map<String, String>,
    ): Int {
        if (imported == null || imported.length() == 0) return 0
        return try {
            withLock(context) {
                val byAt = sortedMapOf<Long, JSONObject>()
                for (row in readRows(context)) {
                    byAt[row.optLong("at")] = row
                }
                var merged = 0
                for (i in 0 until imported.length()) {
                    val src = imported.optJSONObject(i) ?: continue
                    val at = src.optLong("at")
                    if (at <= 0L) continue
                    val srcPer = src.optJSONObject("per") ?: continue
                    val srcPrecise = src.optJSONObject("precise")
                    val row = byAt[at] ?: JSONObject()
                        .put("at", at).put("per", JSONObject())
                    val per = row.optJSONObject("per")
                        ?: JSONObject().also { row.put("per", it) }
                    var precise = row.optJSONObject("precise")
                    srcPer.keys().forEach { fileSlot ->
                        val slot = slotMap[fileSlot] ?: return@forEach
                        if (!per.has(slot)) {
                            per.put(slot, srcPer.optDouble(fileSlot))
                            merged++
                        }
                        val p = srcPrecise?.optJSONObject(fileSlot)
                        if (p != null) {
                            if (precise == null) {
                                precise = JSONObject()
                                row.put("precise", precise)
                            }
                            if (!precise!!.has(slot)) {
                                precise!!.put(
                                    slot, JSONObject(p.toString()))
                            }
                        }
                    }
                    if (per.length() > 0) byAt[at] = row
                }
                writeRows(context, byAt.values.toList())
                merged
            }
        } catch (_: Exception) {
            0
        }
    }

    fun tokenValue(s: String?): Double? {
        if (s.isNullOrBlank()) return null
        val m = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*([KMBT])?""")
            .find(s.trim().uppercase()) ?: return null
        val num = m.groupValues[1].replace(',', '.').toDoubleOrNull()
            ?: return null
        val mult = when (m.groupValues[2]) {
            "K" -> 0.000001; "M" -> 0.001; "B" -> 1.0
            "T" -> 1000.0; else -> 0.000000001
        }
        return num * mult
    }

    @Synchronized
    fun clearAll(context: Context) {
        try {
            withLock(context) { file(context).delete() }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun recordReading(
        context: Context,
        slotId: String,
        tokensLeft: String?,
        topupBalance: Double? = null,
        topupTotal: Double? = null,
    ) {
        val value = tokenValue(tokensLeft) ?: return
        try {
            withLock(context) {
                val rows = readRows(context).toMutableList()
                val now = System.currentTimeMillis()
                val per = JSONObject()
                AccountStore.load(context).forEach { (slot, _) ->
                    val meta = AccountMetaStore.get(context, slot)
                    tokenValue(meta.tokensLeft)?.let { per.put(slot, it) }
                }
                per.put(slotId, value)
                // presisi: balance mentah akun ini
                // disimpan di samping label B yang kasar.
                // Nilai presisi terakhir akun lain dibawa ke
                // baris baru, jadi penurunan antar baris
                // hanya bergerak saat akun itu dibaca lagi.
                val precise = rows.lastOrNull()
                    ?.optJSONObject("precise")
                    ?.let { JSONObject(it.toString()) } ?: JSONObject()
                if (topupBalance != null && topupBalance >= 0.0) {
                    precise.put(slotId, JSONObject()
                        .put("balance", topupBalance)
                        .put("total", topupTotal ?: JSONObject.NULL)
                        .put("labelB", value))
                }
                val last = rows.lastOrNull()
                if (last != null && now - last.optLong("at") < 60_000L) {
                    last.put("at", now).put("per", per)
                    if (precise.length() > 0) {
                        last.put("precise", precise)
                    }
                } else {
                    val row = JSONObject().put("at", now).put("per", per)
                    if (precise.length() > 0) row.put("precise", precise)
                    rows.add(row)
                }
                writeRows(context, rows)
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun seedFromMeta(
        context: Context,
        rows: List<Triple<String, String?, Long>>,
    ) {
        try {
            withLock(context) {
                if (readRows(context).isNotEmpty()) return@withLock
                val per = JSONObject()
                var at = 0L
                rows.forEach { (slot, tokens, readAt) ->
                    tokenValue(tokens)?.let {
                        per.put(slot, it)
                        if (readAt > at) at = readAt
                    }
                }
                if (per.length() == 0 || at <= 0L) return@withLock
                writeRows(context, listOf(
                    JSONObject().put("at", at).put("per", per)))
            }
        } catch (_: Exception) {
        }
    }
}

object BackupMerge {
    data class Preview(
        val totalInFile: Int,
        val newNames: List<String>,
        val existingNames: List<String>,
    )
    data class Outcome(
        val added: Int,
        val skipped: Int,
        val addedNames: List<String>,
        val skippedNames: List<String>,
        val totalInFile: Int = added + skipped,
        val applied: Int = added + skipped,
        val failed: Int = 0,
        val appliedSlots: List<String> = emptyList(),
    )
    data class Mapped(
        val name: String,
        val email: String?,
        val meta: AccountMeta,
    )
    class BadFile : Exception()

    private fun norm(name: String) = name.trim().lowercase()

    private fun parse(text: String): JSONObject {
        val root = try {
            JSONObject(text)
        } catch (_: Exception) {
            throw BadFile()
        }
        if (root.optString("app", "") != "MuseSpace") throw BadFile()
        if (root.optJSONArray("accounts") == null) throw BadFile()
        return root
    }

    fun isAccountBackup(text: String): Boolean = try {
        parse(text); true
    } catch (_: Exception) {
        false
    }

    fun mapEntry(entry: JSONObject): Mapped? {
        val rawName = entry.optString("name", "").trim()
        if (rawName.isBlank()) return null
        val metaJson = entry.optJSONObject("meta") ?: JSONObject()
        var meta = AccountMeta.fromJson(metaJson)
        val email = RefreshLogic.cleanEmail(
            entry.optString("email", "").ifBlank { meta.email },
        ) ?: RefreshLogic.cleanEmail(rawName)
        if (meta.email.isNullOrBlank() && email != null) {
            meta = meta.copy(email = email)
        }
        val name = if (rawName.contains("@")) {
            rawName.substringBefore("@").ifBlank { rawName }
        } else rawName
        return Mapped(name, email, meta)
    }

    /** Build 98 pola ldjx7: impor cookie/akun ke akun lama
     *  mereset status ke Unknown (di UI 2 status = belum
     *  terbukti, tampil Mati sampai bacaan server nyata),
     *  bukti/token perangkat lama tidak menghidupkan file
     *  impor. Import mengalahkan data perangkat, lalu
     *  refresh membaca semua akun beneran. */
    fun mergeExistingMeta(current: AccountMeta, mapped: Mapped): AccountMeta =
        current.copy(
            pinned = mapped.meta.pinned,
            sleeping = mapped.meta.sleeping,
            label = mapped.meta.label ?: current.label,
            lockAccount = mapped.meta.lockAccount,
            resetNotify = mapped.meta.resetNotify,
            email = current.email?.takeIf { it.isNotBlank() }
                ?: mapped.email,
            state = "auto",
            sessionEnded = false,
            sessionEndedAt = 0L,
            sessionVerifiedAt = 0L,
            sessionConfirmed = false,
            usageConfirmed = false,
            usageReadAt = 0L,
            lastCheckAt = 0L,
            tokensLeft = null, tokensLeftRaw = null,
            weeklyReset = null, usage = null,
            usageUsedPct = null, usageLeftPct = null,
            planName = null,
        )

    fun newSlotMeta(mapped: Mapped): AccountMeta = mapped.meta.copy(
        photoAsset = null,
        state = "auto",
        sessionEnded = false,
        sessionEndedAt = 0L,
        sessionVerifiedAt = 0L,
        sessionConfirmed = false,
        usageConfirmed = false,
        usageReadAt = 0L,
        lastCheckAt = 0L,
        // Build 95: angka token/reset file import tidak
        // mendarat sebagai data nyata; hanya bacaan server
        // perangkat ini yang mengisinya.
        tokensLeft = null, tokensLeftRaw = null,
        weeklyReset = null, usage = null,
        usageUsedPct = null, usageLeftPct = null,
        planName = null,
        email = mapped.email,
    )

    fun validate(context: Context, text: String): Int {
        val root = parse(text)
        val accounts = root.optJSONArray("accounts") ?: throw BadFile()
        val seen = HashSet<String>()
        for (i in 0 until accounts.length()) {
            val entry = accounts.optJSONObject(i) ?: throw BadFile()
            val mapped = mapEntry(entry) ?: throw BadFile()
            if (!seen.add(norm(mapped.name))) throw BadFile()
            if (entry.has("meta") && entry.optJSONObject("meta") == null) {
                throw BadFile()
            }
        }
        val photos = root.optJSONObject("photos")
        if (root.has("photos") && photos == null) throw BadFile()
        // riwayat pemakaian ikut backup; bentuk
        // rusak menolak file, file lama tanpa field ini lolos.
        if (root.has("usageHistory") &&
            root.optJSONArray("usageHistory") == null) throw BadFile()
        if (photos != null) {
            photos.keys().forEach { key ->
                val encoded = photos.optString(key, "")
                if (encoded.isNotEmpty()) {
                    try {
                        Base64.decode(encoded, Base64.DEFAULT)
                    } catch (_: Exception) {
                        throw BadFile()
                    }
                }
            }
        }
        return accounts.length()
    }

    fun preview(context: Context, text: String): Preview {
        val root = parse(text)
        val accounts = root.optJSONArray("accounts") ?: JSONArray()
        val existing = AccountStore.load(context)
            .map { norm(it.second) }.toSet()
        val newNames = ArrayList<String>()
        val existingNames = ArrayList<String>()
        for (i in 0 until accounts.length()) {
            val mapped = accounts.optJSONObject(i)
                ?.let { mapEntry(it) } ?: continue
            if (norm(mapped.name) in existing) {
                existingNames.add(mapped.name)
            } else {
                newNames.add(mapped.name)
            }
        }
        return Preview(accounts.length(), newNames, existingNames)
    }

    /** Import mengalahkan data perangkat untuk akun yang
     *  sama nama (meta presentasi), akun baru dibuat, foto
     *  file mendarat di slot tujuan. Gagal per akun dihitung,
     *  tidak merusak akun lain. */
    fun merge(context: Context, text: String): Outcome {
        val app = context.applicationContext
        val root = parse(text)
        val accounts = root.optJSONArray("accounts") ?: JSONArray()
        val photos = root.optJSONObject("photos")
        val byName = AccountStore.load(app)
            .associateBy { norm(it.second) }.toMutableMap()
        var added = 0
        var skipped = 0
        var failed = 0
        val addedNames = ArrayList<String>()
        val skippedNames = ArrayList<String>()
        val appliedSlots = ArrayList<String>()
        val historySlotMap = HashMap<String, String>()
        for (i in 0 until accounts.length()) {
            val entry = accounts.optJSONObject(i)
            val mapped = entry?.let { mapEntry(it) }
            if (entry == null || mapped == null) {
                failed++
                continue
            }
            try {
                val existing = byName[norm(mapped.name)]
                val slot: String
                if (existing != null) {
                    slot = existing.first
                    val current = AccountMetaStore.get(app, slot)
                    AccountMetaStore.put(
                        app, slot, mergeExistingMeta(current, mapped),
                    )
                    skipped++
                    skippedNames.add(mapped.name)
                } else {
                    val created = AccountStore.add(app, mapped.name)
                    if (created == null) {
                        failed++
                        continue
                    }
                    slot = created
                    AccountMetaStore.put(app, slot, newSlotMeta(mapped))
                    byName[norm(mapped.name)] = slot to mapped.name
                    added++
                    addedNames.add(mapped.name)
                }
                val fileSlot = entry.optString("slot", "")
                if (fileSlot.isNotBlank()) historySlotMap[fileSlot] = slot
                val encoded = photos?.optString(fileSlot, "") ?: ""
                if (encoded.isNotEmpty()) {
                    try {
                        val bytes = Base64.decode(encoded, Base64.DEFAULT)
                        val target = AccountPhotos.file(app, slot)
                        target.parentFile?.mkdirs()
                        target.writeBytes(bytes)
                    } catch (_: Exception) {
                        // Foto rusak tidak menggagalkan akun.
                    }
                }
                appliedSlots.add(slot)
            } catch (_: Exception) {
                failed++
            }
        }
        // pulihkan riwayat pemakaian file,
        // digabung per timestamp (perangkat menang di
        // timestamp sama), slot file dipetakan ke slot
        // perangkat hasil impor di atas.
        UsageHistoryStore.mergeImported(
            app, root.optJSONArray("usageHistory"), historySlotMap)
        val outcome = Outcome(
            added = added, skipped = skipped,
            addedNames = addedNames, skippedNames = skippedNames,
            totalInFile = accounts.length(),
            applied = added + skipped, failed = failed,
            appliedSlots = appliedSlots.distinct(),
        )
        RefreshCoordinator.noteImportOutcome(
            app,
            RefreshLogic.importSucceeded(
                outcome.totalInFile, outcome.applied, outcome.failed,
            ) || outcome.totalInFile == 0,
        )
        return outcome
    }
}

class ImportSnapshot private constructor(
    private val accounts: List<Pair<String, String>>,
    private val metas: Map<String, AccountMeta>,
    private val newUi: Map<String, Any?>,
) {
    fun restore(context: Context) {
        val app = context.applicationContext
        try {
            AccountStore.load(app).forEach { (slot, _) ->
                if (accounts.none { it.first == slot }) {
                    AccountStore.remove(app, slot)
                    AccountMetaStore.remove(app, slot)
                }
            }
            accounts.forEach { (slot, name) ->
                if (AccountStore.nameOf(app, slot) == null) {
                    AccountStore.addAtSlot(app, slot, name)
                } else {
                    AccountStore.rename(app, slot, name)
                }
                metas[slot]?.let { AccountMetaStore.put(app, slot, it) }
            }
            NewUiStore.restoreTypedAll(app, newUi)
        } catch (_: Exception) {
        }
    }

    companion object {
        fun capture(context: Context): ImportSnapshot {
            val app = context.applicationContext
            val accounts = AccountStore.load(app)
            return ImportSnapshot(
                accounts = accounts,
                metas = accounts.associate {
                    it.first to AccountMetaStore.get(app, it.first)
                },
                newUi = NewUiStore.typedAll(app),
            )
        }
    }
}

object LoginCaptureScript {
    /** Tangkap email yang diketik + submit login dari halaman
     *  sign-in, kirim ke bridge Android. Tidak membaca
     *  password, tidak mengirim apa pun ke jaringan. */
    const val JS = """
(function(){
  if (window.__msLoginCapture) return;
  window.__msLoginCapture = true;
  function emailValue(){
    var inputs = document.querySelectorAll('input');
    for (var i=0;i<inputs.length;i++){
      var el = inputs[i];
      var type = String(el.type||'').toLowerCase();
      var name = String(el.name||'').toLowerCase();
      var ph = String(el.placeholder||'').toLowerCase();
      if (type==='email' || name.indexOf('email')>=0 ||
          ph.indexOf('email')>=0){
        var v = String(el.value||'').trim();
        if (v.indexOf('@')>0) return v;
      }
    }
    return null;
  }
  document.addEventListener('input', function(ev){
    var v = emailValue();
    if (v && window.MuseLoginBridge) MuseLoginBridge.candidate(v, 'email');
  }, true);
  document.addEventListener('submit', function(ev){
    var v = emailValue();
    if (window.MuseLoginBridge){
      if (v) MuseLoginBridge.candidate(v, 'email');
      MuseLoginBridge.started(v ? 'email' : 'oauth');
    }
  }, true);
  document.addEventListener('click', function(ev){
    var el = ev.target;
    var depth = 0;
    while (el && depth < 5){
      var text = String(el.innerText || el.textContent || '')
        .toLowerCase();
      if (text.indexOf('continue with google') >= 0 ||
          text.indexOf('continue with apple') >= 0 ||
          text.indexOf('sign in with') >= 0){
        if (window.MuseLoginBridge) MuseLoginBridge.started('oauth');
        return;
      }
      if ((el.tagName === 'BUTTON' || el.type === 'submit') &&
          (text.indexOf('continue') >= 0 ||
           text.indexOf('sign in') >= 0 ||
           text.indexOf('log in') >= 0 ||
           text.indexOf('verify') >= 0)){
        var v = emailValue();
        if (window.MuseLoginBridge){
          if (v) MuseLoginBridge.candidate(v, 'email');
          MuseLoginBridge.started(v ? 'email' : 'oauth');
        }
        return;
      }
      el = el.parentElement; depth++;
    }
  }, true);
})();
"""
}

object LoginIdentityStore {
    private fun prefs(c: Context) = c.applicationContext
        .getSharedPreferences("be94_identity", Context.MODE_PRIVATE)

    private fun hash(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun viewerHash(context: Context, slotId: String): String? = try {
        prefs(context).getString("viewer_$slotId", null)
    } catch (_: Exception) {
        null
    }

    fun bindViewerOnly(context: Context, slotId: String, viewerId: String?) {
        if (viewerId.isNullOrBlank()) return
        prefs(context).edit()
            .putString("viewer_$slotId", hash(viewerId)).apply()
    }

    fun markLoginProven(context: Context, slotId: String) {
        val now = System.currentTimeMillis()
        AccountMetaStore.update(context, slotId) {
            it.copy(
                sessionConfirmed = true,
                sessionVerifiedAt = now,
                sessionEnded = false,
                sessionEndedAt = 0L,
                sleeping = false,
            )
        }
    }

    fun saveProvenEmail(
        context: Context,
        slotId: String,
        email: String,
        viewerId: String?,
    ) {
        val clean = RefreshLogic.cleanEmail(email) ?: return
        bindViewerOnly(context, slotId, viewerId)
        AccountMetaStore.update(context, slotId) {
            it.copy(email = clean, emailReadAt = System.currentTimeMillis())
        }
        NewUiStore.setStr(context, "final_email_$slotId", clean)
    }

    fun clear(context: Context, slotId: String) {
        prefs(context).edit().remove("viewer_$slotId").apply()
    }

    fun viewerMatchesStored(
        context: Context,
        slotId: String,
        viewerId: String?,
    ): Boolean {
        val stored = viewerHash(context, slotId) ?: return true
        if (viewerId.isNullOrBlank()) return true
        return stored == hash(viewerId)
    }
}

object LoginTransactionStore {
    data class Transaction(
        val candidate: String?,
        val kind: String,
        val submitAt: Long,
        val deadlineAt: Long,
        val observedSignedOut: Boolean,
    )

    const val WINDOW_MS = 15 * 60_000L

    private fun prefs(c: Context) = c.applicationContext
        .getSharedPreferences("be94_login_tx", Context.MODE_PRIVATE)

    fun save(context: Context, slotId: String, tx: Transaction) {
        val o = JSONObject()
            .put("candidate", tx.candidate ?: "")
            .put("kind", tx.kind ?: "")
            .put("submitAt", tx.submitAt)
            .put("deadlineAt", tx.deadlineAt)
            .put("observedSignedOut", tx.observedSignedOut)
        prefs(context).edit().putString(slotId, o.toString()).apply()
    }

    fun load(context: Context, slotId: String): Transaction? = try {
        val raw = prefs(context).getString(slotId, null) ?: return null
        val o = JSONObject(raw)
        val tx = Transaction(
            candidate = o.optString("candidate").ifBlank { null },
            kind = o.optString("kind"),
            submitAt = o.optLong("submitAt"),
            deadlineAt = o.optLong("deadlineAt"),
            observedSignedOut = o.optBoolean("observedSignedOut"),
        )
        if (System.currentTimeMillis() > tx.deadlineAt) null else tx
    } catch (_: Exception) {
        null
    }

    fun clear(context: Context, slotId: String) {
        prefs(context).edit().remove(slotId).apply()
    }
}

object DataWipe {
    data class Outcome(
        val accountsRemoved: Int,
        val failedSteps: List<String>,
    )

    /** Hapus data bersih tanpa ghost: akun, meta, foto,
     *  profil WebView, store lokal, history, jadwal. */
    fun wipe(
        context: Context,
        onStep: (String) -> Unit = {},
    ): Outcome {
        val app = context.applicationContext
        val failed = ArrayList<String>()
        var removed = 0
        fun step(name: String, block: () -> Unit) {
            try {
                onStep(name)
                block()
            } catch (_: Exception) {
                failed.add(name)
            }
        }
        val accounts = AccountStore.load(app)
        removed = accounts.size
        step("jadwal") {
            UnreadScheduler.cancelAll(app)
            AutoBackupScheduler.cancel(app)
        }
        step("akun") {
            accounts.forEach { (slot, _) ->
                AccountStore.remove(app, slot)
                AccountMetaStore.remove(app, slot)
                AccountPhotos.delete(app, slot)
                LoginIdentityStore.clear(app, slot)
                LoginTransactionStore.clear(app, slot)
            }
            AccountStore.clearListOnly(app)
            AccountMetaStore.clearAll(app)
            UnreadStore.clearAll(app)
            UsageDiagStore.clearAll(app)
        }
        step("profil") {
            app.dataDir.listFiles()?.forEach { f ->
                if (f.name.startsWith("app_webview_")) {
                    f.deleteRecursively()
                }
            }
        }
        step("store") {
            NewUiStore.clearAll(app)
            NotificationStore.clearAll(app)
            UsageHistoryStore.clearAll(app)
            RefreshCoordinator.wipeState(app)
            SessionStage.clean(app)
            AutoBackup.delete(app)
        }
        step("file") {
            File(app.filesDir, "usage_history.json").delete()
            app.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        }
        return Outcome(removed, failed)
    }
}
