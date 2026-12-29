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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Live status of one account, as shown on its card and story ring. */
enum class AccountStatus { ACTIVE, SLEEPING, NOT_LOGGED_IN }

/**
 * Per-account presentation metadata that the v1 account list does not
 * carry: pin/favourite, sleep state, remaining-usage percentage,
 * last-opened time, bundled photo asset and the colour used for the
 * initial circle. Persisted as one small JSON object per slot (a
 * JSON file per slot since v1.5.13; SharedPreferences before that,
 * see [AccountMetaStore]). Since v1.4 the background checker also reads
 * the account's real usage from its muse.ai subscription page (see
 * UnreadChecker): [usage] then holds the remaining percentage
 * derived from that reading, the raw page figures are kept in
 * [usageUsedPct] / [usageLeftPct] / [tokensLeftRaw] so the
 * used-vs-left direction stays auditable, and [usageConfirmed]
 * marks that the stored numbers came from a real reading (the
 * seeded demo percentages are unconfirmed by definition). The
 * [unread] field is legacy from v1.1 (which showed counters);
 * v1.2 never displays counts anywhere - new replies surface as
 * real notifications from the background sidebar check instead
 * (see UnreadChecker). A fresh install seeds 100 dummy accounts
 * so the dashboard looks full.
 */
data class AccountMeta(
    val pinned: Boolean = false,
    val sleeping: Boolean = false,
    /** "auto" derives from the on-disk WebView profile; "active" and
     *  "none" pin the state (used by the seeded dummy accounts). */
    val state: String = "auto",
    val unread: Int = 0,
    val usage: Int? = null,
    val lastOpenedAt: Long = 0L,
    val photoAsset: String? = null,
    val initialColor: Int? = null,
    /** Raw "% used" figure read from the subscription page. */
    val usageUsedPct: Double? = null,
    /** Raw "% left / remaining" figure read from the page. */
    val usageLeftPct: Double? = null,
    /** Remaining-token total, normalised for display ("26B"). */
    val tokensLeft: String? = null,
    /** The exact phrase the token figure was read from. */
    val tokensLeftRaw: String? = null,
    /** When the last successful usage reading happened (epoch ms). */
    val usageReadAt: Long = 0L,
    /** True once [usage] came from a real page reading. */
    val usageConfirmed: Boolean = false,
    /** Plan name read off the usage page (v1.5.8), in the
     *  account's own language, e.g. "Paket gratis" / "Free plan". */
    val planName: String? = null,
    /** Weekly-limit reset date as printed on the page (v1.5.8),
     *  e.g. "9 Des" / "Dec 9"; display-ready, no year. */
    val weeklyReset: String? = null,
    /** When the last quota check that carried real figures
     *  finished (epoch ms, v1.5.14); 0 when no check ever
     *  succeeded. Drives the card's "last checked" line. Unlike
     *  [usageReadAt] (stamped by any stored reading, partial
     *  ones included), this one moves only on a confirmed read. */
    val lastCheckAt: Long = 0L,
    /** The last quota check found the account signed out
     *  (v1.5.14): the card shows the session-ended line instead
     *  of stale figures until a later check succeeds again.
     *  Set and cleared only by UsageReader, the one funnel
     *  every check (session or dashboard) ends through. */
    val sessionEnded: Boolean = false,
    /** Quota alert anti-spam state (v1.5.16): each flag says
     *  the matching alert already fired for the current cycle.
     *  A flag clears when a later reading drops back below its
     *  threshold, so the alert can fire once more next cycle.
     *  Owned by QuotaAlerter, fed by the same funnel as
     *  [sessionEnded]. */
    val quotaAlert80: Boolean = false,
    val quotaAlert100: Boolean = false,
    val quotaAlertTopup: Boolean = false,
    /** Free-text account label (v1.5.17): at most one per
     *  account, shown on the card as a coloured dot plus a
     *  chip, and offered as a dashboard filter. The colour is
     *  derived from the text (see Accents.labelColor), never
     *  stored. Travels with the backup through the meta JSON,
     *  like every other field here. */
    val label: String? = null,
    /** Per-account lock (v1.5.17): opening this account asks
     *  for the device credential first. Only the opening is
     *  gated; reply notifications and background checks are
     *  untouched. */
    val lockAccount: Boolean = false,
    /** Reset reminder bell (v1.5.36): while on, the app
     *  notifies when this account's weekly limit resets
     *  (see ResetNotify). Only marked accounts ever notify;
     *  a sleeping account never does. Travels with the
     *  backup through the meta JSON, like label and lock. */
    val resetNotify: Boolean = false,
    /** Which reset date was already notified for (v1.5.36):
     *  "M-D" of the account's weekly reset date, so one
     *  reset notifies exactly once even when the daily check
     *  runs again the next day. */
    val resetNotifiedFor: String? = null,
    /** Email login yang terbukti (diketik lalu login sukses,
     *  atau terbaca dari bukti viewer server). Ditampilkan
     *  langsung di bawah nama akun. Null = belum terbukti,
     *  tidak pernah ditebak. */
    val email: String? = null,
    /** Kapan server secara eksplisit menolak sesi (epoch ms).
     *  Satu-satunya dasar vonis Mati. 0 = tidak pernah. */
    val sessionEndedAt: Long = 0L,
    /** Kapan sesi terakhir terbukti hidup di server. */
    val sessionVerifiedAt: Long = 0L,
    /** Sesi pernah terbukti hidup (login/cek server sukses). */
    val sessionConfirmed: Boolean = false,
    val emailReadAt: Long = 0L,
) {
    /** Mati hanya penolakan eksplisit yang lebih baru dari
     *  bukti hidup terakhir. Ambigu bukan vonis. */
    val provenDead: Boolean
        get() = sessionEndedAt > 0L && sessionEndedAt > sessionVerifiedAt

    fun toJson(): JSONObject = JSONObject().apply {
        put("pinned", pinned)
        put("sleeping", sleeping)
        put("state", state)
        put("unread", unread)
        if (usage != null) put("usage", usage)
        put("lastOpenedAt", lastOpenedAt)
        if (photoAsset != null) put("photoAsset", photoAsset)
        if (initialColor != null) put("initialColor", initialColor)
        if (usageUsedPct != null) put("usageUsedPct", usageUsedPct)
        if (usageLeftPct != null) put("usageLeftPct", usageLeftPct)
        if (tokensLeft != null) put("tokensLeft", tokensLeft)
        if (tokensLeftRaw != null) put("tokensLeftRaw", tokensLeftRaw)
        put("usageReadAt", usageReadAt)
        put("usageConfirmed", usageConfirmed)
        if (planName != null) put("planName", planName)
        if (weeklyReset != null) put("weeklyReset", weeklyReset)
        put("lastCheckAt", lastCheckAt)
        put("sessionEnded", sessionEnded)
        put("quotaAlert80", quotaAlert80)
        put("quotaAlert100", quotaAlert100)
        put("quotaAlertTopup", quotaAlertTopup)
        if (label != null) put("label", label)
        put("lockAccount", lockAccount)
        put("resetNotify", resetNotify)
        if (resetNotifiedFor != null) put("resetNotifiedFor", resetNotifiedFor)
        if (email != null) put("email", email)
        put("sessionEndedAt", sessionEndedAt)
        put("sessionVerifiedAt", sessionVerifiedAt)
        put("sessionConfirmed", sessionConfirmed)
        put("emailReadAt", emailReadAt)
    }

    companion object {
        fun fromJson(json: JSONObject): AccountMeta = AccountMeta(
            pinned = json.optBoolean("pinned", false),
            sleeping = json.optBoolean("sleeping", false),
            state = json.optString("state", "auto"),
            unread = json.optInt("unread", 0),
            usage = if (json.has("usage")) json.optInt("usage") else null,
            lastOpenedAt = json.optLong("lastOpenedAt", 0L),
            photoAsset = if (json.has("photoAsset")) json.optString("photoAsset") else null,
            initialColor = if (json.has("initialColor")) json.optInt("initialColor") else null,
            usageUsedPct = if (json.has("usageUsedPct")) {
                json.optDouble("usageUsedPct")
            } else {
                null
            },
            usageLeftPct = if (json.has("usageLeftPct")) {
                json.optDouble("usageLeftPct")
            } else {
                null
            },
            tokensLeft = if (json.has("tokensLeft")) json.optString("tokensLeft") else null,
            tokensLeftRaw = if (json.has("tokensLeftRaw")) {
                json.optString("tokensLeftRaw")
            } else {
                null
            },
            usageReadAt = json.optLong("usageReadAt", 0L),
            usageConfirmed = json.optBoolean("usageConfirmed", false),
            planName = if (json.has("planName")) {
                json.optString("planName").ifBlank { null }
            } else {
                null
            },
            weeklyReset = if (json.has("weeklyReset")) {
                json.optString("weeklyReset").ifBlank { null }
            } else {
                null
            },
            lastCheckAt = json.optLong("lastCheckAt", 0L),
            sessionEnded = json.optBoolean("sessionEnded", false),
            quotaAlert80 = json.optBoolean("quotaAlert80", false),
            quotaAlert100 = json.optBoolean("quotaAlert100", false),
            quotaAlertTopup = json.optBoolean("quotaAlertTopup", false),
            label = if (json.has("label")) {
                json.optString("label").trim().ifBlank { null }
            } else {
                null
            },
            lockAccount = json.optBoolean("lockAccount", false),
            resetNotify = json.optBoolean("resetNotify", false),
            resetNotifiedFor = if (json.has("resetNotifiedFor")) {
                json.optString("resetNotifiedFor").ifBlank { null }
            } else {
                null
            },
            email = if (json.has("email")) {
                json.optString("email").trim().lowercase()
                    .ifBlank { null }
            } else {
                null
            },
            sessionEndedAt = json.optLong("sessionEndedAt", 0L),
            sessionVerifiedAt = json.optLong("sessionVerifiedAt", 0L),
            sessionConfirmed = json.optBoolean("sessionConfirmed", false),
            emailReadAt = json.optLong("emailReadAt", 0L),
        )
    }
}

/**
 * Tiny file helpers shared by the per-slot JSON stores
 * ([AccountMetaStore] and UsageDiagStore in UnreadChecker.kt).
 * Writes are atomic (write a sibling temp file, then rename
 * over the target) so a reader in another process never sees
 * a half-written file.
 */
internal object JsonFileStore {

    fun write(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(tmp).use {
            it.write(text.toByteArray(Charsets.UTF_8))
        }
        if (!tmp.renameTo(file)) {
            // Same-directory rename should never fail; fall
            // back to a direct write rather than losing data.
            FileOutputStream(file).use {
                it.write(text.toByteArray(Charsets.UTF_8))
            }
            tmp.delete()
        }
    }

    fun read(file: File): String? = try {
        if (file.isFile) file.readText(Charsets.UTF_8) else null
    } catch (_: Exception) {
        null
    }

    fun delete(file: File) {
        try {
            file.delete()
        } catch (_: Exception) {
            // Best effort.
        }
    }
}

object AccountMetaStore {

    private const val PREFS_NAME = "muse_meta"
    private const val KEY_PREFIX = "meta_"
    private const val KEY_SEEDED = "dummy_seeded"
    private const val KEY_LAST_OPENED = "last_opened_slot"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Where the per-slot meta JSON lives since v1.5.13: one
     * file per slot under filesDir ("meta/acc_01.json", ...).
     *
     * Why not SharedPreferences (the store until v1.5.12):
     * Android caches every preferences file per process, in
     * memory, and never refreshes that copy. The usage reader
     * runs in the account's own process (:acc_NN, the session
     * screen or its checker service) while the dashboard runs
     * in the main process, so a plan name and reset date the
     * reader stored were invisible to the dashboard's stale
     * copy - the card kept rendering them empty even though
     * the check had found them (proven on the owner's phone
     * with v1.5.12: the About diagnostic said plan and reset
     * found, the card showed neither). Worse, any dashboard
     * side update (pin, sleep, last opened) read the stale
     * copy and wrote the whole object back, erasing the
     * reader's values on disk. Files under filesDir are shared
     * by every process of the app and [get] reads the file
     * fresh every call, so every process works on the newest
     * stored values. The SharedPreferences entry is kept as a
     * legacy fallback on read (data written by v1.5.12 and
     * earlier is picked up) and as a mirror on write (a
     * downgrade still sees the meta).
     */
    private fun metaFile(context: Context, slotId: String): File =
        File(
            File(context.applicationContext.filesDir, "meta"),
            "$slotId.json",
        )

    fun get(context: Context, slotId: String): AccountMeta {
        val raw = JsonFileStore.read(metaFile(context, slotId))
            ?: prefs(context).getString(KEY_PREFIX + slotId, null)
            ?: return AccountMeta()
        return try {
            AccountMeta.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            AccountMeta()
        }
    }

    fun put(context: Context, slotId: String, meta: AccountMeta) {
        val text = meta.toJson().toString()
        try {
            JsonFileStore.write(metaFile(context, slotId), text)
        } catch (_: Exception) {
            // The prefs mirror below still lands the meta.
        }
        prefs(context).edit()
            .putString(KEY_PREFIX + slotId, text)
            .apply()
    }

    fun update(context: Context, slotId: String, change: (AccountMeta) -> AccountMeta) {
        put(context, slotId, change(get(context, slotId)))
    }

    fun remove(context: Context, slotId: String) {
        JsonFileStore.delete(metaFile(context, slotId))
        prefs(context).edit().remove(KEY_PREFIX + slotId).apply()
        AccountPhotos.delete(context, slotId)
        if (lastOpened(context) == slotId) {
            prefs(context).edit().remove(KEY_LAST_OPENED).apply()
        }
    }

    fun clearAll(context: Context) {
        try {
            metaFile(context, "x").parentFile
                ?.listFiles()
                ?.forEach { JsonFileStore.delete(it) }
        } catch (_: Exception) {
            // Best effort; the prefs wipe below still runs.
        }
        val editor = prefs(context).edit()
        prefs(context).all.keys
            .filter { it.startsWith(KEY_PREFIX) }
            .forEach { editor.remove(it) }
        editor.remove(KEY_LAST_OPENED)
        editor.apply()
    }

    fun lastOpened(context: Context): String? =
        prefs(context).getString(KEY_LAST_OPENED, null)

    /** True when [name] is one of the dummy account names (the
     *  seeded set below; the imported demo file used the same
     *  list). Used by [DummyCleanup] to recognise dummy accounts. */
    fun isDemoAccountName(name: String): Boolean = DEMO_NAMES.contains(name)

    fun setLastOpened(context: Context, slotId: String) {
        prefs(context).edit().putString(KEY_LAST_OPENED, slotId).apply()
        update(context, slotId) {
            it.copy(lastOpenedAt = System.currentTimeMillis())
        }
    }

    /** Status tampil: Tidur menang, lalu Mati hanya bila
     *  penolakan server eksplisit terbukti (provenDead).
     *  Tanpa profil/cookie/pin state bukan vonis; ambigu
     *  mempertahankan Aktif. */
    fun statusOf(context: Context, slotId: String): AccountStatus {
        val meta = get(context, slotId)
        if (meta.sleeping) return AccountStatus.SLEEPING
        // Build 95: Aktif HANYA bukti server fresh
        // (sessionVerifiedAt lebih baru dari penolakan dan
        // tidak lebih tua dari 7 hari; refresh harian
        // memperbaruinya). Tanpa bukti = Mati, termasuk
        // akun hasil import yang sesinya belum terbukti
        // hidup di perangkat ini. Data import/basi tidak
        // pernah menghidupkan status.
        // Build 96: meta lama (sebelum stempel verified ada)
        // menyimpan bukti hidup di sessionConfirmed +
        // lastCheckAt dari bacaan server nyata. Tanpa heal
        // ini semua akun lama terbaca Mati massal walau
        // sesinya hidup. Import mengosongkan keduanya,
        // jadi sesi import mati tetap tidak terbaca idup.
        val verifiedAt = maxOf(
            meta.sessionVerifiedAt,
            if (meta.sessionConfirmed) meta.lastCheckAt else 0L,
        )
        // Build 97: no 7-day expiry. A timestamped server
        // proof stays the verdict until a newer explicit
        // rejection replaces it; ambiguous failures (429,
        // timeout, cold cookie store) preserve the last
        // verdict instead of flipping a live account to
        // Mati because refresh could not land for a week.
        val proven = verifiedAt > meta.sessionEndedAt &&
            verifiedAt > 0L
        return if (proven && !meta.provenDead)
            AccountStatus.ACTIVE
            else AccountStatus.NOT_LOGGED_IN
    }

    /** Pin state lama ("none"/"active" dari dummy/import)
     *  bukan bukti server; kembalikan ke "auto" supaya tidak
     *  ada vonis mati massal palsu. */
    fun healLegacyPins(context: Context) {
        try {
            AccountStore.load(context).forEach { (slot, _) ->
                val meta = get(context, slot)
                if (meta.state != "auto" && !meta.provenDead) {
                    put(context, slot, meta.copy(state = "auto"))
                }
            }
        } catch (_: Exception) {
        }
    }

    /** Relative "last opened" label in the active language. */
    fun lastLabel(context: Context, meta: AccountMeta): String {
        val s = Strings.of(context)
        if (meta.lastOpenedAt <= 0L) return s.notOpenedYet
        val diff = System.currentTimeMillis() - meta.lastOpenedAt
        val minutes = diff / 60_000L
        val hours = minutes / 60L
        val days = hours / 24L
        return when {
            minutes < 1 -> s.justNow
            minutes < 60 -> s.minutesAgo(minutes)
            hours < 24 -> s.hoursAgo(hours)
            days < 7 -> s.daysAgo(days)
            else -> s.weeksAgo(days / 7)
        }
    }

    /** Badge text for the "last opened" pill on the card
     *  (v1.5.34): "Terakhir dibuka • 10:42" today,
     *  "Terakhir dibuka • Kemarin • 10:42" yesterday,
     *  "Terakhir dibuka • 9 Des • 10:42" older, and
     *  "Belum pernah dibuka" when the card was never
     *  opened. The date uses the active language's month
     *  name; the time is always the 24-hour clock. */
    fun lastOpenedBadge(context: Context, meta: AccountMeta): String {
        val s = Strings.of(context)
        if (meta.lastOpenedAt <= 0L) return s.neverOpened
        val locale = if (s.english) Locale.ENGLISH else Locale("in", "ID")
        val time = SimpleDateFormat("HH:mm", locale)
            .format(Date(meta.lastOpenedAt))
        val opened = Calendar.getInstance()
            .apply { timeInMillis = meta.lastOpenedAt }
        val today = Calendar.getInstance()
        val yesterday = Calendar.getInstance()
            .apply { add(Calendar.DAY_OF_YEAR, -1) }
        fun sameDay(a: Calendar, b: Calendar): Boolean =
            a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        val whenPart = when {
            sameDay(opened, today) -> time
            sameDay(opened, yesterday) -> "${s.yesterdayWord} • $time"
            else -> "${SimpleDateFormat("d MMM", locale).format(Date(meta.lastOpenedAt))} • $time"
        }
        return "${s.lastOpenedPrefix} • $whenPart"
    }

    /** Display names of the 100 seeded demo accounts, in slot
     *  order; entry i pairs with the bundled portrait
     *  "avatars/heroNNN.jpg" (i + 1, zero-padded). */
    private val DEMO_NAMES = listOf(
            "Hirara",
            "Marcel",
            "Sora",
            "Obsidia",
            "Zetian",
            "Kalea",
            "Lukas",
            "Suyou",
            "Zhuxin",
            "Chip",
            "Nolan",
            "Cici",
            "Ixia",
            "Novaria",
            "Arlott",
            "Joy",
            "Aamon",
            "Akai",
            "Aldous",
            "Alice",
            "Alpha",
            "Alucard",
            "Angela",
            "Argus",
            "Atlas",
            "Aulus",
            "Aurora",
            "Badang",
            "Balmond",
            "Bane",
            "Barats",
            "Baxia",
            "Beatrix",
            "Belerick",
            "Benedetta",
            "Brody",
            "Bruno",
            "Carmilla",
            "Cecilion",
            "Chang'e",
            "Chou",
            "Claude",
            "Clint",
            "Cyclops",
            "Diggie",
            "Dyrroth",
            "Edith",
            "Esmeralda",
            "Estes",
            "Eudora",
            "Fanny",
            "Faramis",
            "Floryn",
            "Franco",
            "Fredrinn",
            "Freya",
            "Gatotkaca",
            "Gloo",
            "Gord",
            "Granger",
            "Grock",
            "Guinevere",
            "Gusion",
            "Hanabi",
            "Hanzo",
            "Harith",
            "Harley",
            "Hayabusa",
            "Helcurt",
            "Hilda",
            "Hylos",
            "Irithel",
            "Jawhead",
            "Johnson",
            "Julian",
            "Kadita",
            "Kagura",
            "Kaja",
            "Karina",
            "Karrie",
            "Khaleed",
            "Khufra",
            "Kimmy",
            "Lancelot",
            "Lapu-Lapu",
            "Layla",
            "Leomord",
            "Lesley",
            "Ling",
            "Lolita",
            "Lunox",
            "Luo Yi",
            "Lylia",
            "Martis",
            "Masha",
            "Mathilda",
            "Melissa",
            "Minotaur",
            "Minsitthar",
            "Miya"
    )

    /**
     * Seeds 100 demo accounts, exactly once, and only when the
     * account list is still empty (an upgrade with real accounts is
     * left untouched). Every demo account carries a bundled portrait
     * from the app assets; states are mixed (mostly active, some
     * sleeping, some not logged in), usage percentages spread across
     * the range (several in the orange "running low" zone) and
     * last-opened times go from minutes to weeks ago, so the
     * dashboard ships looking full. They are ordinary accounts in
     * every way: deletable, renamable, stored exactly like real ones.
     *
     * v1.5.28: NO LONGER CALLED (MainActivity stopped calling
     * this). Kept only because DummyCleanupFinal still needs
     * DEMO_NAMES / isDemoAccountName to recognise the dummies
     * it removes; a fresh install now starts empty.
     */
    fun seedDummyAccountsIfNeeded(context: Context) {
        val prefs = prefs(context)
        if (prefs.getBoolean(KEY_SEEDED, false)) return
        if (AccountStore.load(context).isNotEmpty()) {
            prefs.edit().putBoolean(KEY_SEEDED, true).apply()
            return
        }
        val now = System.currentTimeMillis()
        val minute = 60_000L
        val hour = 60 * minute
        val day = 24 * hour
        val colors = intArrayOf(
            Color.rgb(0x7C, 0x5C, 0xD6), Color.rgb(0x2E, 0x7F, 0xC2),
            Color.rgb(0x22, 0xA3, 0x55), Color.rgb(0xE8, 0x63, 0x39),
            Color.rgb(0x0E, 0x95, 0x94), Color.rgb(0xB7, 0x79, 0x1F),
            Color.rgb(0x5B, 0x6A, 0xBF), Color.rgb(0x8E, 0x44, 0xAD),
            Color.rgb(0x16, 0xA0, 0x85), Color.rgb(0xC0, 0x39, 0x2B),
            Color.rgb(0x2C, 0x3E, 0x50), Color.rgb(0xD4, 0x6B, 0x08),
        )
        val random = kotlin.random.Random(20261204)
        val seeds = ArrayList<Seed>()
        for (i in DEMO_NAMES.indices) {
            val asset = "avatars/hero%03d.jpg".format(i + 1)
            // Every ninth account sits in the low zone so the orange
            // "running low" state is well represented.
            val usage = if (i % 9 == 4) {
                random.nextInt(6, 21)
            } else {
                random.nextInt(24, 99)
            }
            val roll = when (i) {
                0 -> 0 // first demo account: pinned and active
                else -> random.nextInt(100)
            }
            val meta = when {
                roll < 62 -> AccountMeta(
                    state = "active",
                    usage = usage,
                    pinned = i == 0 || i % 19 == 6,
                    lastOpenedAt = if (i % 13 == 0) {
                        now - random.nextLong(1, 51) * minute
                    } else {
                        now - random.nextLong(0, 12 * 24 * 60) * minute
                    },
                    photoAsset = asset,
                    initialColor = colors[i % colors.size],
                )
                roll < 82 -> AccountMeta(
                    sleeping = true,
                    state = "active",
                    usage = usage,
                    lastOpenedAt = now - random.nextLong(1, 13) * day,
                    photoAsset = asset,
                    initialColor = colors[i % colors.size],
                )
                else -> AccountMeta(
                    state = "none",
                    usage = null,
                    lastOpenedAt = if (i % 2 == 0) {
                        0L
                    } else {
                        now - random.nextLong(1, 21) * day
                    },
                    photoAsset = asset,
                    initialColor = colors[i % colors.size],
                )
            }
            seeds += Seed(DEMO_NAMES[i], meta)
        }

        var firstSlot: String? = null
        for (seed in seeds) {
            val slotId = AccountStore.add(context, seed.name) ?: break
            if (firstSlot == null) firstSlot = slotId
            put(context, slotId, seed.meta)
        }
        if (firstSlot != null) {
            prefs.edit().putString(KEY_LAST_OPENED, firstSlot).apply()
        }
        prefs.edit().putBoolean(KEY_SEEDED, true).apply()
    }

    private data class Seed(val name: String, val meta: AccountMeta)
}

/**
 * One-time removal of the dummy accounts (v1.5.4, by the owner's
 * order: the demo accounts in the app had to go).
 *
 * Runs exactly once, on the first launch after upgrading to
 * v1.5.4, and stamps a guard flag before doing anything, so it
 * can never run again. On a fresh install the account list is
 * still empty at that moment, so nothing is removed and accounts
 * the user imports afterwards are never touched.
 *
 * An account is removed only when EVERY one of these holds:
 * - its name is one of the dummy names (seeded set / imported
 *   demo file, which used the same list);
 * - its meta state is pinned ("active" or "none") the way dummy
 *   accounts carry it - accounts the user added themselves keep
 *   the default "auto" state;
 * - it is not the most recently opened account;
 * - it has no WebView profile directory on disk, meaning its
 *   session was never opened on this phone and it cannot hold a
 *   real sign-in;
 * - the user never picked a profile photo for it.
 * Anything short of the full match is kept, no exceptions: a
 * dummy slot the user renamed, opened, signed into or gave a
 * photo survives with its session, photo, pin and settings
 * intact. Removal goes through the ordinary delete paths, so
 * the account's meta, unread state, diagnostic record, photo
 * file and scheduled checks go with it.
 */
object DummyCleanup {

    private const val PREFS_NAME = "muse_cleanup"
    private const val KEY_DONE = "dummy_cleanup_v154_done"

    fun runOnceAfterUpgrade(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_DONE, false)) return
        // Stamp first: whatever happens below, this never runs twice.
        prefs.edit().putBoolean(KEY_DONE, true).apply()
        val accounts = AccountStore.load(context)
        // Fresh install (no accounts yet): nothing to clean, and
        // the stamp above keeps later imports out of scope.
        if (accounts.isEmpty()) return
        val lastOpened = AccountMetaStore.lastOpened(context)
        for ((slotId, name) in accounts) {
            if (!isRemovableDummy(context, slotId, name, lastOpened)) continue
            AccountStore.remove(context, slotId)
            AccountMetaStore.remove(context, slotId)
            UnreadStore.clear(context, slotId)
            UsageDiagStore.remove(context, slotId)
            UnreadScheduler.cancelSlot(context, slotId)
        }
    }

    private fun isRemovableDummy(
        context: Context,
        slotId: String,
        name: String,
        lastOpened: String?,
    ): Boolean {
        if (!AccountMetaStore.isDemoAccountName(name)) return false
        val meta = AccountMetaStore.get(context, slotId)
        if (meta.state != "active" && meta.state != "none") return false
        if (slotId == lastOpened) return false
        val profile = File(
            context.applicationContext.dataDir, "app_webview_$slotId",
        )
        if (profile.exists()) return false
        if (AccountPhotos.exists(context, slotId)) return false
        return true
    }
}

/**
 * Final removal of the dummy accounts (v1.5.28, by the owner's
 * "bersihin" order 8 Dec 2026): unlike the v1.5.4 cleanup this
 * one removes EVERY account whose name is in DEMO_NAMES, with a
 * single exception: an account that has a WebView profile
 * directory (app_webview_<slotId>) really was signed in to, so
 * it stays. The two v1.5.4 exemptions are deliberately gone:
 * the last-opened slot is removed too when its name is a dummy
 * (AccountMetaStore.remove clears KEY_LAST_OPENED when it points
 * at the removed slot), and a dummy that was only given a photo
 * is removed too, photo file included. A dummy the owner renamed
 * (name no longer in DEMO_NAMES) is untouched, and so is any
 * real account.
 */
object DummyCleanupFinal {

    private const val PREFS_NAME = "muse_cleanup"
    private const val KEY_DONE = "dummy_cleanup_v1528_done"

    fun runOnce(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_DONE, false)) return
        // Stamp first: whatever happens below, this never runs twice.
        prefs.edit().putBoolean(KEY_DONE, true).apply()
        val accounts = AccountStore.load(context)
        if (accounts.isEmpty()) return
        for ((slotId, name) in accounts) {
            if (!AccountMetaStore.isDemoAccountName(name)) continue
            val profile = File(
                context.applicationContext.dataDir, "app_webview_$slotId",
            )
            if (profile.exists()) continue
            AccountStore.remove(context, slotId)
            AccountMetaStore.remove(context, slotId)
            UnreadStore.clear(context, slotId)
            UsageDiagStore.remove(context, slotId)
            UnreadScheduler.cancelSlot(context, slotId)
            // Belt and braces: remove() already deletes the photo
            // via AccountPhotos.delete, but a dummy given a photo
            // must not leave its file behind either way.
            AccountPhotos.file(context, slotId).delete()
        }
    }
}

/**
 * The label registry (v1.5.17). An account's label lives in
 * its meta, but a label can also exist before any account
 * wears it - the dashboard's "+ Label" chip creates one into
 * this list. The full label list the UI offers is this
 * registry plus every label an account currently wears, so a
 * label never disappears just because its last account was
 * relabelled. Stored as one semicolon-joined string, the
 * AccountStore pattern; label text is sanitised the same way.
 */
object LabelStore {

    private const val PREFS_NAME = "muse_labels"
    private const val KEY_LIST = "labels"
    const val MAX_LABEL_LENGTH = 20

    fun clean(raw: String): String =
        raw.trim()
            .replace(';', ' ')
            .replace('\n', ' ')
            .take(MAX_LABEL_LENGTH)

    private fun registered(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LIST, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(';').map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** Registers [label] (no-op when blank or already known,
     *  compared case-insensitively; the first spelling wins). */
    fun register(context: Context, label: String) {
        val value = clean(label)
        if (value.isEmpty()) return
        val current = registered(context)
        if (current.any { it.equals(value, ignoreCase = true) }) return
        val updated = current + value
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LIST, updated.joinToString(";")).apply()
    }

    /** Renames [old] to [new] (cleaned) in the registry and on
     *  every account wearing it. A case-only respelling is
     *  allowed. Returns false and changes nothing when the
     *  cleaned name is blank, identical to the old name, or
     *  already used by a different label. */
    fun rename(context: Context, old: String, new: String): Boolean {
        val value = clean(new)
        if (value.isEmpty() || value == old) return false
        val clash = all(context).any {
            it.equals(value, ignoreCase = true) &&
                !it.equals(old, ignoreCase = true)
        }
        if (clash) return false
        val updated = registered(context).map {
            if (it.equals(old, ignoreCase = true)) value else it
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LIST, updated.joinToString(";")).apply()
        AccountStore.load(context).forEach { (slotId, _) ->
            val meta = AccountMetaStore.get(context, slotId)
            if (meta.label?.equals(old, ignoreCase = true) == true) {
                AccountMetaStore.update(context, slotId) {
                    it.copy(label = value)
                }
            }
        }
        return true
    }

    /** Deletes [label] from the registry and clears it from
     *  every account wearing it. */
    fun remove(context: Context, label: String) {
        val updated = registered(context).filter {
            !it.equals(label, ignoreCase = true)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LIST, updated.joinToString(";")).apply()
        AccountStore.load(context).forEach { (slotId, _) ->
            val meta = AccountMetaStore.get(context, slotId)
            if (meta.label?.equals(label, ignoreCase = true) == true) {
                AccountMetaStore.update(context, slotId) { it.copy(label = null) }
            }
        }
    }

    /** Wipes the whole registry (v1.5.26): used by Clear All
     *  Data in Settings, so no orphan label survives a wipe. */
    fun clearAll(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }

    /** Every label the UI can offer: the registry plus the
     *  labels accounts wear, deduplicated case-insensitively
     *  and sorted by name. */
    fun all(context: Context): List<String> {
        val seen = LinkedHashMap<String, String>()
        registered(context).forEach { seen.putIfAbsent(it.lowercase(), it) }
        AccountStore.load(context).forEach { (slotId, _) ->
            val worn = AccountMetaStore.get(context, slotId).label
            if (!worn.isNullOrBlank()) {
                seen.putIfAbsent(worn.lowercase(), worn)
            }
        }
        return seen.values.sortedBy { it.lowercase() }
    }
}

/**
 * User-picked profile photos, one JPEG per account in the app's
 * private files directory. A photo beats the bundled dummy asset,
 * which beats the coloured initial circle.
 */
object AccountPhotos {
    private const val MAX_SIDE = 256

    fun file(context: Context, slotId: String): File =
        File(File(context.filesDir, "photos"), "$slotId.jpg")

    fun exists(context: Context, slotId: String): Boolean =
        file(context, slotId).exists()

    /** Saves [source] centre-cropped to a square JPEG for [slotId]. */
    fun save(context: Context, slotId: String, source: Bitmap) {
        val side = minOf(source.width, source.height)
        val square = Bitmap.createBitmap(
            source,
            (source.width - side) / 2,
            (source.height - side) / 2,
            side, side,
        )
        val scaled = if (side > MAX_SIDE) {
            Bitmap.createScaledBitmap(square, MAX_SIDE, MAX_SIDE, true)
        } else {
            square
        }
        val target = file(context, slotId)
        target.parentFile?.mkdirs()
        FileOutputStream(target).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
    }

    fun delete(context: Context, slotId: String) {
        try {
            file(context, slotId).delete()
        } catch (_: Exception) {
            // Best effort; a stale photo for a reused slot is removed
            // again on the next save.
        }
    }

    /** The bitmap to show for an account, or null for the initial. */
    fun bitmap(context: Context, slotId: String, meta: AccountMeta): Bitmap? {
        val userFile = file(context, slotId)
        if (userFile.exists()) {
            try {
                return BitmapFactory.decodeFile(userFile.absolutePath)
            } catch (_: Exception) {
                // Fall through to the asset/initial.
            }
        }
        val asset = meta.photoAsset
        if (asset != null) {
            try {
                context.assets.open(asset).use { input ->
                    return BitmapFactory.decodeStream(input)
                }
            } catch (_: Exception) {
                // Fall through to the initial.
            }
        }
        return null
    }
}
