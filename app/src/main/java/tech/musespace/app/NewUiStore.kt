package tech.musespace.app

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Persistent local backend for the 1.6.0 pages. */
object NewUiStore {
    private const val PREFS = "musespace_160"
    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    // Getters are type-safe: a key stored as another type (for
    // example a boolean read as String during backup export,
    // the build 53 ClassCastException) falls back to the
    // default instead of crashing.
    fun bool(c: Context, k: String, d: Boolean = false): Boolean =
        try { p(c).getBoolean(k, d) } catch (_: ClassCastException) { d }
    fun setBool(c: Context, k: String, v: Boolean) = p(c).edit().putBoolean(k, v).apply()
    fun str(c: Context, k: String, d: String = ""): String =
        try { p(c).getString(k, d) ?: d } catch (_: ClassCastException) { d }
    fun setStr(c: Context, k: String, v: String) = p(c).edit().putString(k, v).apply()
    fun int(c: Context, k: String, d: Int = 0): Int =
        try { p(c).getInt(k, d) } catch (_: ClassCastException) { d }
    fun setInt(c: Context, k: String, v: Int) = p(c).edit().putInt(k, v).apply()
    fun long(c: Context, k: String, d: Long = 0L): Long =
        try { p(c).getLong(k, d) } catch (_: ClassCastException) { d }
    fun setLong(c: Context, k: String, v: Long) = p(c).edit().putLong(k, v).apply()
    fun remove(c: Context, k: String) = p(c).edit().remove(k).apply()
    fun removeByPrefix(c: Context, vararg prefixes: String) {
        val e = p(c).edit()
        p(c).all.keys.filter { k -> prefixes.any { k.startsWith(it) } }
            .forEach { e.remove(it) }
        e.apply()
    }
    /** Every preference with its real type. Rollback snapshots
     *  only; backup export must use [typedAllForExport]. */
    fun typedAll(c: Context): Map<String, Any?> = p(c).all

    /**
     * Settings keys a backup may carry (build 87). Everything
     * else in musespace_160 is device state, not a setting:
     * final_notifications / final_security rows, final_email_*
     * account addresses, delete history/result, last-backup
     * stamps, PIN and recovery hashes never leave the phone,
     * and a crafted import file cannot plant them back.
     */
    private val EXPORTABLE_BOOL = setOf(
        "final_biometric", "final_export_akun", "final_export_foto",
        "final_export_label", "final_export_pengaturan",
        "final_notif_sound", "final_notif_vibrate",
        "final_quiet_enabled", "final_usage_collapsed",
        "quiet_enabled")
    private val EXPORTABLE_STRING = setOf(
        "final_notif_content", "final_quiet_start", "final_quiet_end",
        "final_auto_lock", "final_sleep_check",
        "quiet_start", "quiet_end")
    private val EXPORTABLE_BOOL_PREFIX = listOf(
        "final_notif_cat_", "final_notif_agent_", "final_quiet_",
        "notif_cat_", "notif_agent_", "notif_mute_")

    fun isExportableSettingKey(k: String): Boolean =
        k in EXPORTABLE_BOOL || k in EXPORTABLE_STRING ||
            EXPORTABLE_BOOL_PREFIX.any { k.startsWith(it) }

    /** Backup export view: exportable settings only. */
    fun typedAllForExport(c: Context): Map<String, Any?> =
        p(c).all.filterKeys { isExportableSettingKey(it) }
    /**
     * Applies one exported setting keeping its type, so a
     * boolean switch never comes back as the string "true".
     * Accepts the typed {t, v} form and plain legacy values.
     */
    fun applyTyped(c: Context, k: String, value: Any?): Boolean {
        // Import whitelist (build 87): a backup file may only
        // restore real settings, never PIN/recovery hashes,
        // notification rows, account emails or arbitrary keys.
        if (!isExportableSettingKey(k)) return false
        val e = p(c).edit()
        val typed = value as? JSONObject
        if (typed != null && typed.has("t")) {
            when (typed.optString("t")) {
                "b" -> e.putBoolean(k, typed.optBoolean("v"))
                "i" -> e.putInt(k, typed.optInt("v"))
                "l" -> e.putLong(k, typed.optLong("v"))
                "f" -> e.putFloat(k, typed.optDouble("v").toFloat())
                else -> e.putString(k, typed.optString("v"))
            }
        } else when (value) {
            is Boolean -> e.putBoolean(k, value)
            is Int -> e.putInt(k, value)
            is Long -> e.putLong(k, value)
            is Double -> e.putFloat(k, value.toFloat())
            is String -> {
                // Legacy exports flattened booleans to strings;
                // known switch keys come back as booleans.
                if ((value == "true" || value == "false") &&
                    (k.contains("notif_") || k.contains("quiet_") ||
                     k.contains("export_") || k.contains("biometric")))
                    e.putBoolean(k, value == "true")
                else e.putString(k, value)
            }
            else -> return false
        }
        e.apply()
        return true
    }
    /** Failed-import rollback only. */
    fun restoreTypedAll(c: Context, values: Map<String, Any?>) {
        val e = p(c).edit().clear()
        values.forEach { (k, v) ->
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
                is String -> e.putString(k, v)
                is Set<*> -> e.putStringSet(
                    k, v.filterIsInstance<String>().toSet(),
                )
            }
        }
        e.commit()
    }
    fun has(c: Context, k: String) = p(c).contains(k)
    fun keys(c: Context): Set<String> = p(c).all.keys.toSet()
    /** Wipes every 1.6.0 preference (delete-all-data). */
    fun clearAll(c: Context) = p(c).edit().clear().commit()

    private fun array(c: Context, k: String): JSONArray = try { JSONArray(str(c, k, "[]")) } catch (_: Exception) { JSONArray() }
    private fun save(c: Context, k: String, a: JSONArray) = setStr(c, k, a.toString())
    fun list(c: Context, k: String): List<JSONObject> { val a=array(c,k); return List(a.length()){a.optJSONObject(it) ?: JSONObject()} }
    fun add(c: Context, k: String, o: JSONObject) { val a=array(c,k); val n=JSONArray(); n.put(o); for(i in 0 until minOf(a.length(),199)) n.put(a.opt(i)); save(c,k,n) }
    fun replace(c: Context, k: String, items: List<JSONObject>) { val a=JSONArray(); items.forEach{a.put(it)}; save(c,k,a) }
    fun clear(c: Context, k: String) = save(c,k,JSONArray())

    fun history(c: Context, category: String, title: String, detail: String, status: String = "Berhasil") {
        add(c,"history",JSONObject().put("at",System.currentTimeMillis()).put("category",category).put("title",title).put("detail",detail).put("status",status))
        notify(c,category,title,detail)
    }
    /** Delegates to NotificationStore, which since build 87
     *  writes into the one bell list (final_notifications);
     *  there is no second A-I panel store any more. */
    fun notify(c: Context, category: String, title: String, detail: String) {
        NotificationStore.postLegacy(c, category, title, detail)
    }
    fun unread(c: Context) = NotificationStore.unreadCount(c)
    fun markAllRead(c: Context) = NotificationStore.markAllRead(c)
    fun markRead(c: Context, at: Long) = NotificationStore.markReadAt(c, at)

    // v2 PIN hashes are salted PBKDF2-HMAC-SHA256. The original
    // unsalted SHA-256 form still verifies once and is upgraded
    // in place, so existing PINs keep working.
    private fun legacyHash(pin: String) = MessageDigest.getInstance("SHA-256").digest(("musespace:"+pin).toByteArray()).joinToString(""){"%02x".format(it)}
    private fun pbkdf(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
    private fun newHash(pin: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return "v2:" + Base64.encodeToString(salt, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(pbkdf(pin, salt), Base64.NO_WRAP)
    }
    fun hasPin(c: Context) = str(c,"pin_hash").isNotBlank()
    fun setPin(c: Context, pin: String) { setStr(c,"pin_hash",newHash(pin)); setBool(c,"app_lock_new",true); SettingsPrefs.setAppLock(c,true); resetPinAttempts(c) }

    // Attempt limit (build 87): 5 wrong tries lock PIN and
    // recovery checks, escalating 30s / 2m / 10m / 30m per
    // lockout. Counters live beside the hash, never exported
    // (not on the settings whitelist). The PBKDF2 hash itself
    // is unchanged.
    private const val PIN_MAX_ATTEMPTS = 5
    private val PIN_LOCKOUT_MS = longArrayOf(30_000L, 120_000L, 600_000L, 1_800_000L)
    fun pinLockRemainingMs(c: Context): Long =
        // Build 88: clamp corrupt far-future values to the
        // longest real lockout so the unlock screen timer
        // can never overflow or spin.
        (long(c,"pin_lock_until") - System.currentTimeMillis())
            .coerceIn(0L, PIN_LOCKOUT_MS.last())
    fun pinAttemptsRemaining(c: Context): Int =
        (PIN_MAX_ATTEMPTS - int(c,"pin_fail_count")).coerceIn(0, PIN_MAX_ATTEMPTS)
    private fun resetPinAttempts(c: Context) {
        remove(c,"pin_fail_count"); remove(c,"pin_lock_until"); remove(c,"pin_lock_level")
    }
    private fun registerPinFailure(c: Context) {
        val fails = int(c,"pin_fail_count") + 1
        if (fails >= PIN_MAX_ATTEMPTS) {
            val level = int(c,"pin_lock_level").coerceIn(0, PIN_LOCKOUT_MS.lastIndex)
            setLong(c,"pin_lock_until", System.currentTimeMillis() + PIN_LOCKOUT_MS[level])
            setInt(c,"pin_lock_level", (level + 1).coerceAtMost(PIN_LOCKOUT_MS.lastIndex))
            setInt(c,"pin_fail_count", 0)
        } else setInt(c,"pin_fail_count", fails)
    }
    private fun verifyWithLimit(c: Context, ok: () -> Boolean): Boolean {
        if (pinLockRemainingMs(c) > 0L) return false
        val result = ok()
        if (result) resetPinAttempts(c) else registerPinFailure(c)
        return result
    }

    fun checkPin(c: Context, pin: String): Boolean = verifyWithLimit(c) { checkPinHash(c, pin) }
    private fun checkPinHash(c: Context, pin: String): Boolean {
        val stored = str(c,"pin_hash")
        if (stored.isBlank()) return false
        if (stored.startsWith("v2:")) {
            val parts = stored.split(":")
            if (parts.size != 3) return false
            return try {
                val salt = Base64.decode(parts[1], Base64.DEFAULT)
                val want = Base64.decode(parts[2], Base64.DEFAULT)
                MessageDigest.isEqual(want, pbkdf(pin, salt))
            } catch (_: Exception) { false }
        }
        val ok = MessageDigest.isEqual(
            stored.toByteArray(Charsets.UTF_8), legacyHash(pin).toByteArray(Charsets.UTF_8))
        if (ok) setStr(c,"pin_hash",newHash(pin))
        return ok
    }
    fun clearPin(c: Context) { setStr(c,"pin_hash",""); setStr(c,"recovery_hash",""); setBool(c,"app_lock_new",false); SettingsPrefs.setAppLock(c,false); resetPinAttempts(c) }

    /** Recovery key shown once when a PIN is created; only its
     *  salted hash is stored, checked the same way as the PIN. */
    fun setRecoveryKey(c: Context, key: String) = setStr(c,"recovery_hash",newHash(key.trim().uppercase()))
    fun hasRecoveryKey(c: Context) = str(c,"recovery_hash").isNotBlank()
    fun checkRecoveryKey(c: Context, key: String): Boolean =
        verifyWithLimit(c) { checkRecoveryHash(c, key) }
    private fun checkRecoveryHash(c: Context, key: String): Boolean {
        val stored = str(c,"recovery_hash")
        if (!stored.startsWith("v2:")) return false
        val parts = stored.split(":")
        if (parts.size != 3) return false
        return try {
            val salt = Base64.decode(parts[1], Base64.DEFAULT)
            val want = Base64.decode(parts[2], Base64.DEFAULT)
            MessageDigest.isEqual(want, pbkdf(key.trim().uppercase(), salt))
        } catch (_: Exception) { false }
    }
}
