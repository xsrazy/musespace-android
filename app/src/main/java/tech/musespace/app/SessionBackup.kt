/*
 * MuseSpace
 * Copyright 2026 Rahmatul Usra (Xsrazy)
 *
 * Created by Rahmatul Usra.
 *
 * Website: https://xsrazy.com
 *
 * Licensed under the Apache License, Version 2.0.
 */
package tech.musespace.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The encrypted session backup (v1.5.35): sign-in sessions are
 * exported to a separate password-locked file, so a new device
 * can sign in without typing every password again. The ordinary
 * account backup never carries sessions; this file does, and
 * only ever as an encrypted blob.
 *
 * The file is a JSON envelope holding the AES-256-GCM
 * ciphertext of a JSON document with the sessions. The key
 * comes from PBKDF2-HMAC-SHA256 over the password the owner
 * sets at export time; the salt and IV are random per export
 * and travel inside the envelope, so nothing but the password
 * is needed to open the file again. A wrong password fails
 * the GCM tag check, which is how a wrong password is told
 * apart from a damaged file.
 *
 * Sessions live in per-account WebView profiles, one process
 * per account, so only that account's own process can read
 * or write its cookies. The coordinators below start each
 * account's checker service with a session action (see
 * UnreadScheduler) and collect the answers from staging
 * files in the app's private storage, which every process
 * of the app can read and write. No cookie string ever
 * leaves the phone except inside the encrypted file.
 */
object SessionCrypto {

    const val FORMAT = "musespace-sessions"
    const val VERSION = 1

    private const val PBKDF2_ITERATIONS = 200_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12

    /** The password does not open the file. */
    class WrongPassword : Exception()

    /** The file is not a session backup at all. */
    class BadFile : Exception()

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }

    private fun b64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun unb64(text: String): ByteArray =
        Base64.decode(text, Base64.DEFAULT)

    /** Encrypts the plaintext document into the envelope text. */
    fun encrypt(password: String, plaintext: ByteArray): String {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        val envelope = JSONObject().apply {
            put("format", FORMAT)
            put("version", VERSION)
            put("salt", b64(salt))
            put("iv", b64(iv))
            put("ciphertext", b64(cipher.doFinal(plaintext)))
        }
        return envelope.toString()
    }

    /** Decrypts an envelope back into the plaintext document. */
    fun decrypt(password: String, envelopeText: String): ByteArray {
        val envelope = try {
            JSONObject(envelopeText)
        } catch (_: Exception) {
            throw BadFile()
        }
        if (envelope.optString("format", "") != FORMAT ||
            envelope.optInt("version", 0) != VERSION
        ) {
            throw BadFile()
        }
        val salt: ByteArray
        val iv: ByteArray
        val ciphertext: ByteArray
        try {
            salt = unb64(envelope.getString("salt"))
            iv = unb64(envelope.getString("iv"))
            ciphertext = unb64(envelope.getString("ciphertext"))
        } catch (_: Exception) {
            throw BadFile()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        return try {
            cipher.doFinal(ciphertext)
        } catch (_: AEADBadTagException) {
            throw WrongPassword()
        } catch (_: Exception) {
            throw BadFile()
        }
    }
}

/** One account's session as it travels inside the file. */
data class SessionEntry(
    val slot: String,
    val name: String,
    val cookies: String,
)

/**
 * The staging area for session jobs: plain files under the
 * app's private storage that the account processes write and
 * the main process reads (and the other way round for import
 * payloads). The files hold raw cookie strings, so they are
 * wiped at the start of every run and the payloads are
 * deleted again as soon as their service has read them.
 */
object SessionStage {

    fun dir(context: Context): File =
        File(context.filesDir, "session-backup")

    fun clean(context: Context) {
        try {
            dir(context).listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
            // Best effort; a stale file is ignored by name.
        }
    }

    fun exportFile(context: Context, slotId: String): File =
        File(dir(context), "export-$slotId.json")

    fun importResultFile(context: Context, slotId: String): File =
        File(dir(context), "import-$slotId.json")

    fun payloadFile(context: Context, slotId: String): File =
        File(dir(context), "payload-$slotId.txt")
}

/** What an export run produced. [skippedNames] are accounts
 *  whose service positively reported an empty session, while
 *  [failedNames] are accounts whose session could not be
 *  read at all even after a retry: they are never counted
 *  as signed out. */
data class SessionExportOutcome(
    val saved: Int,
    val total: Int,
    val skippedNames: List<String>,
    val failedNames: List<String>,
    val fileName: String?,
    val uri: Uri?,
    val exportedAt: Long,
)

/** What an import run produced. */
data class SessionImportOutcome(
    val restored: Int,
    val verified: Int,
    val totalInFile: Int,
    val needManualNames: List<String>,
    val expiredNames: List<String>,
    val uncheckedNames: List<String>,
    val notOnDeviceNames: List<String>,
    val restoredSlots: List<String> = emptyList(),
    val notRestoredNames: List<String> = emptyList(),
)

/**
 * The main-process side of session export and import. Both
 * run on a worker thread; progress is reported back through
 * [onProgress] and must be posted to the UI thread by the
 * caller. A run can be cancelled between batches; services
 * already started finish harmlessly on their own.
 */
object SessionBackup {

    const val FILE_NAME = "musespace-sessions.enc"
    const val ORIGIN = "https://muse.ai"

    private const val BATCH = 5
    private const val EXPORT_SLOT_TIMEOUT_MS = 30_000L
    private const val IMPORT_SLOT_TIMEOUT_MS = 75_000L

    private fun norm(name: String): String = name.trim().lowercase()

    private fun buildPlaintext(
        context: Context,
        sessions: List<SessionEntry>,
        exportedAt: Long,
    ): String {
        val root = JSONObject().apply {
            put("app", "MuseSpace")
            put("version", SessionCrypto.VERSION)
            put("exportedAt", exportedAt)
            val list = JSONArray()
            sessions.forEach { entry ->
                list.put(JSONObject().apply {
                    put("slot", entry.slot)
                    put("name", entry.name)
                    put("cookies", entry.cookies)
                })
            }
            put("sessions", list)
            // riwayat pemakaian ikut file sesi
            // terenkripsi, sama seperti backup akun.
            put("usageHistory", UsageHistoryStore.exportJson(context))
        }
        return root.toString()
    }

    private fun parsePlaintextFull(
        bytes: ByteArray,
    ): Pair<List<SessionEntry>, JSONArray?> {
        val root = try {
            JSONObject(bytes.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            throw SessionCrypto.BadFile()
        }
        if (root.optString("app", "") != "MuseSpace") throw SessionCrypto.BadFile()
        val list = root.optJSONArray("sessions") ?: throw SessionCrypto.BadFile()
        val out = ArrayList<SessionEntry>()
        for (i in 0 until list.length()) {
            val entry = list.optJSONObject(i) ?: continue
            val cookies = entry.optString("cookies", "")
            if (cookies.isBlank()) continue
            out.add(SessionEntry(
                slot = entry.optString("slot", ""),
                name = entry.optString("name", ""),
                cookies = cookies,
            ))
        }
        return out to root.optJSONArray("usageHistory")
    }

    private fun parsePlaintext(bytes: ByteArray): List<SessionEntry> =
        parsePlaintextFull(bytes).first

    /** Sessions as they travel inside a combined account
     *  backup. The caller encrypts the whole backup file
     *  with the backup password; this array alone is never
     *  written to an export file. */
    fun sessionsJson(sessions: List<SessionEntry>): JSONArray {
        val list = JSONArray()
        sessions.forEach { entry ->
            list.put(JSONObject().apply {
                put("slot", entry.slot)
                put("name", entry.name)
                put("cookies", entry.cookies)
            })
        }
        return list
    }

    fun parseSessionsJson(list: JSONArray?): List<SessionEntry> {
        if (list == null) return emptyList()
        val out = ArrayList<SessionEntry>()
        for (i in 0 until list.length()) {
            val entry = list.optJSONObject(i) ?: continue
            val cookies = entry.optString("cookies", "")
            if (cookies.isBlank()) continue
            out.add(SessionEntry(
                slot = entry.optString("slot", ""),
                name = entry.optString("name", ""),
                cookies = cookies,
            ))
        }
        return out
    }

    private fun startSessionService(context: Context, slotId: String, action: String): Boolean {
        val serviceClass = UnreadCheckServices.classFor(slotId) ?: return false
        val intent = Intent(context, serviceClass)
            .setAction(action)
            .putExtra(UnreadScheduler.EXTRA_SLOT, slotId)
        return try {
            ContextCompat.startForegroundService(context, intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Waits until every named staging file exists, or the timeout passes. */
    private fun waitForFiles(
        dir: File,
        names: Set<String>,
        timeoutMs: Long,
        cancelled: AtomicBoolean,
    ): Set<String> {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (cancelled.get()) break
            val present = names.filter { File(dir, it).exists() }.toSet()
            if (present.size == names.size) return present
            try {
                Thread.sleep(250)
            } catch (_: InterruptedException) {
                break
            }
        }
        return names.filter { File(dir, it).exists() }.toSet()
    }

    /**
     * Reads one batch's export staging files after the
     * services had their chance to write them. Returns the
     * saved entries, the names positively reported signed
     * out, and the slots that could not be read at all
     * (missing file, unreadable file, or an error marker
     * from the service). A slot is only ever called signed
     * out on the service's own empty marker, never on a
     * missing file.
     */
    private fun readExportBatch(
        app: Context,
        batch: List<Pair<String, String>>,
    ): Triple<List<SessionEntry>, List<String>, List<Pair<String, String>>> {
        val saved = ArrayList<SessionEntry>()
        val skipped = ArrayList<String>()
        val failed = ArrayList<Pair<String, String>>()
        batch.forEach { (slotId, name) ->
            val result = try {
                val file = SessionStage.exportFile(app, slotId)
                if (!file.exists()) null else JSONObject(file.readText())
            } catch (_: Exception) {
                null
            }
            when {
                result == null -> failed.add(slotId to name)
                result.optBoolean("error", false) -> failed.add(slotId to name)
                result.optBoolean("empty", false) -> skipped.add(name)
                result.optString("cookies", "").isNotBlank() ->
                    saved.add(SessionEntry(slotId, name, result.optString("cookies", "")))
                else -> failed.add(slotId to name)
            }
        }
        return Triple(saved, skipped, failed)
    }

    /**
     * Exports every account's session: each account process
     * reads its own cookies, the results are encrypted with
     * [password] and written to the public Downloads folder.
     * Accounts with no session are skipped and named in the
     * outcome, never silently dropped. A slot whose session
     * could not be read is tried once more before it is
     * reported as unread, and an unread slot is never
     * reported as signed out.
     */
    /** Collects every account session from its own
     *  process, with one retry for unread slots. Returns
     *  the entries, the names positively signed out, and
     *  the names that could not be read. */
    fun collectSessions(
        context: Context,
        cancelled: AtomicBoolean,
        onProgress: (done: Int, total: Int, status: String) -> Unit,
    ): Triple<List<SessionEntry>, List<String>, List<String>> {
        val app = context.applicationContext
        val strings = Strings.of(app)
        val accounts = AccountStore.load(app)
        val dir = SessionStage.dir(app)
        SessionStage.clean(app)
        dir.mkdirs()
        val sessions = ArrayList<SessionEntry>()
        val skipped = ArrayList<String>()
        val failed = ArrayList<String>()
        var done = 0
        for (batch in accounts.chunked(BATCH)) {
            if (cancelled.get()) break
            batch.forEach { (slotId, _) ->
                startSessionService(app, slotId, UnreadScheduler.ACTION_EXPORT_SESSION)
            }
            val expected = batch.map { "export-${it.first}.json" }.toSet()
            waitForFiles(dir, expected, EXPORT_SLOT_TIMEOUT_MS, cancelled)
            var (saved, skippedBatch, failedBatch) = readExportBatch(app, batch)
            if (failedBatch.isNotEmpty() && !cancelled.get()) {
                failedBatch.forEach { (slotId, _) ->
                    try {
                        SessionStage.exportFile(app, slotId).delete()
                    } catch (_: Exception) {
                    }
                }
                failedBatch.forEach { (slotId, _) ->
                    startSessionService(app, slotId, UnreadScheduler.ACTION_EXPORT_SESSION)
                }
                val retryExpected = failedBatch.map { "export-${it.first}.json" }.toSet()
                waitForFiles(dir, retryExpected, EXPORT_SLOT_TIMEOUT_MS, cancelled)
                val (savedRetry, skippedRetry, failedRetry) = readExportBatch(app, failedBatch)
                saved = saved + savedRetry
                skippedBatch = skippedBatch + skippedRetry
                failedBatch = failedRetry
            }
            sessions.addAll(saved)
            skipped.addAll(skippedBatch)
            failed.addAll(failedBatch.map { it.second })
            batch.forEach {
                done++
                onProgress(done, accounts.size, strings.sessionCollecting)
            }
        }
        SessionStage.clean(app)
        return Triple(sessions, skipped, failed)
    }

    fun exportSessions(
        context: Context,
        password: String,
        cancelled: AtomicBoolean,
        onProgress: (done: Int, total: Int, status: String) -> Unit,
    ): SessionExportOutcome {
        val app = context.applicationContext
        val accounts = AccountStore.load(app)
        val (sessions, skipped, failed) =
            collectSessions(app, cancelled, onProgress)
        val exportedAt = System.currentTimeMillis()
        if (sessions.isEmpty() || cancelled.get()) {
            return SessionExportOutcome(
                saved = 0,
                total = accounts.size,
                skippedNames = skipped,
                failedNames = failed,
                fileName = null,
                uri = null,
                exportedAt = exportedAt,
            )
        }
        val envelope = SessionCrypto.encrypt(password, buildPlaintext(app, sessions, exportedAt).toByteArray(Charsets.UTF_8))
        val uri = AutoBackup.writeNamed(app, FILE_NAME, envelope)
        if (uri != null) {
            SettingsPrefs.setSessionExportLastAt(app, exportedAt)
            SettingsPrefs.setSessionExportLastCount(app, sessions.size)
        }
        return SessionExportOutcome(
            saved = sessions.size,
            total = accounts.size,
            skippedNames = skipped,
            failedNames = failed,
            fileName = if (uri != null) FILE_NAME else null,
            uri = uri,
            exportedAt = exportedAt,
        )
    }

    /**
     * Imports a session file: decrypts it with [password],
     * matches each session to a local account by name, and
     * restores the cookies into that account's own process,
     * where they are verified right away. Sessions for
     * accounts that are not on this phone are reported, not
     * forced onto another account.
     */
    /** Validasi file+password tanpa menyentuh akun/cookie. */
    fun peekImport(
        context: Context,
        envelopeText: String,
        password: String,
    ): Int {
        val plaintext = SessionCrypto.decrypt(password, envelopeText)
        return parsePlaintext(plaintext).size
    }

    fun importSessions(
        context: Context,
        envelopeText: String,
        password: String,
        cancelled: AtomicBoolean,
        createMissing: Boolean = false,
        onProgress: (done: Int, total: Int, status: String) -> Unit,
    ): SessionImportOutcome {
        val plaintext = SessionCrypto.decrypt(password, envelopeText)
        val (entries, importedHistory) = parsePlaintextFull(plaintext)
        return restoreSessions(context, entries, importedHistory,
            cancelled, createMissing, onProgress)
    }

    /** Restores already-decrypted session entries into the
     *  matching local accounts by name and verifies each
     *  one in its own process. Used by the old session file
     *  and by a combined account backup that carries
     *  sessions; auto approve is never touched here. */
    fun restoreSessions(
        context: Context,
        entries: List<SessionEntry>,
        importedHistory: JSONArray?,
        cancelled: AtomicBoolean,
        createMissing: Boolean = false,
        onProgress: (done: Int, total: Int, status: String) -> Unit,
    ): SessionImportOutcome {
        val app = context.applicationContext
        val strings = Strings.of(app)
        val local = AccountStore.load(app)
        val byName = local.associateBy { norm(it.second) }
        val matched = ArrayList<Pair<String, SessionEntry>>()
        val notOnDevice = ArrayList<String>()
        entries.forEach { entry ->
            var slotId = byName[norm(entry.name)]?.first
            if (slotId == null && createMissing && entry.name.isNotBlank()) {
                slotId = AccountStore.add(app, entry.name)
            }
            if (slotId != null) matched.add(slotId to entry) else notOnDevice.add(entry.name)
        }
        val dir = SessionStage.dir(app)
        SessionStage.clean(app)
        dir.mkdirs()
        matched.forEach { (slotId, entry) ->
            try {
                SessionStage.payloadFile(app, slotId).apply {
                    parentFile?.mkdirs()
                    writeText(entry.cookies, Charsets.UTF_8)
                }
            } catch (_: Exception) {
                // A payload that cannot be written counts as
                // not restored for that account below.
            }
        }
        var restored = 0
        var verified = 0
        val restoredSlots = ArrayList<String>()
        val notRestored = ArrayList<String>()
        val expired = ArrayList<String>()
        val unchecked = ArrayList<String>()
        var done = 0
        val total = matched.size
        for (batch in matched.chunked(BATCH)) {
            if (cancelled.get()) break
            batch.forEach { (slotId, _) ->
                startSessionService(app, slotId, UnreadScheduler.ACTION_IMPORT_SESSION)
            }
            val expected = batch.map { "import-${it.first}.json" }.toSet()
            waitForFiles(dir, expected, IMPORT_SLOT_TIMEOUT_MS, cancelled)
            batch.forEach { (slotId, entry) ->
                val result = try {
                    val file = SessionStage.importResultFile(app, slotId)
                    if (!file.exists()) null else JSONObject(file.readText())
                } catch (_: Exception) {
                    null
                }
                val wasRestored = result?.optBoolean("restored", false) == true
                val wasVerified = result?.optBoolean("verified", false) == true
                val reason = result?.optString("reason", "") ?: ""
                if (wasRestored) { restored++; restoredSlots.add(slotId) } else notRestored.add(entry.name)
                if (wasVerified) verified++
                if (!wasVerified) {
                    if (reason == "expired") expired.add(entry.name) else unchecked.add(entry.name)
                }
                done++
                onProgress(done, total, strings.sessionRestoring)
            }
        }
        SessionStage.clean(app)
        // gabung riwayat file (slot file ke slot
        // perangkat hasil pencocokan nama di atas); akun
        // yang tidak ada di perangkat tidak ikut.
        UsageHistoryStore.mergeImported(
            app, importedHistory,
            matched.associate { it.second.slot to it.first })
        return SessionImportOutcome(
            restored = restored,
            verified = verified,
            totalInFile = entries.size,
            needManualNames = expired + unchecked,
            expiredNames = expired,
            uncheckedNames = unchecked,
            notOnDeviceNames = notOnDevice,
            restoredSlots = restoredSlots.distinct(),
            notRestoredNames = notRestored,
        )
    }

    /** Deletes the session file from Downloads, if it is there. */
    fun deleteExport(context: Context) {
        AutoBackup.deleteNamed(context, FILE_NAME)
    }
}
