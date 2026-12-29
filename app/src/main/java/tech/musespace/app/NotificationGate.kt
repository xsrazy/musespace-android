package tech.musespace.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.util.Calendar

/**
 * Backend gate for the 1.6.0 notification settings (build 54).
 * The Pengaturan > Notifikasi switches write final_* keys in
 * musespace_160; every real system notification funnels through
 * NotificationHelper, which asks this gate first:
 *  - per-agent switch final_notif_agent_slot_<slotId>
 *    (default on; legacy name keys migrate on first use)
 *  - per-category switch final_notif_cat_<category> (default on)
 *  - quiet hours final_quiet_* (system alert suppressed, the
 *    bell-list row is still recorded)
 *  - sound / vibrate pick a channel variant, because on
 *    Android 8+ sound and vibration live on the channel
 *  - content mode final_notif_content rewrites title/text
 * Allowed events are recorded into final_notifications, the
 * same list the bell page reads.
 */
object NotificationGate {

    val CATEGORIES = listOf(
        "Perlu login ulang", "Kuota habis", "Reset kuota", "Pesan baru",
        "Sinkronisasi gagal", "Pengingat cadangan", "Pemeriksaan gagal")

    private fun bool(c: Context, k: String, d: Boolean) = NewUiStore.bool(c, k, d)

    /** Route extra for system-notification taps (build 87).
     *  FinalUiActivity must read it on create/new-intent and
     *  open that tab; values are its tab names. */
    const val EXTRA_ROUTE = "final_route"
    const val ROUTE_BACKUP = "Cadangan"
    const val ROUTE_NOTIFICATIONS = "Notifikasi"

    fun agentSwitchKey(slotId: String) = "final_notif_agent_slot_$slotId"

    /**
     * Per-account switch keyed by slot, not display name
     * (build 87): renaming an account no longer resets it and
     * two accounts sharing a name no longer share a switch.
     * A legacy name key, when present, is the newest write
     * from the old settings page: it wins once, migrates into
     * the slot key, and is removed.
     */
    fun agentAllowed(c: Context, slotId: String, account: String): Boolean {
        if (slotId.isBlank()) return agentAllowed(c, account)
        val slotKey = agentSwitchKey(slotId)
        if (account.isNotBlank() && NewUiStore.has(c, "final_notif_agent_$account")) {
            val legacy = bool(c, "final_notif_agent_$account", true)
            NewUiStore.setBool(c, slotKey, legacy)
            NewUiStore.remove(c, "final_notif_agent_$account")
            return legacy
        }
        return bool(c, slotKey, true)
    }

    fun agentAllowed(c: Context, account: String): Boolean =
        account.isBlank() || bool(c, "final_notif_agent_$account", true)

    fun categoryAllowed(c: Context, category: String): Boolean =
        bool(c, "final_notif_cat_$category", true)

    fun allowed(c: Context, category: String, account: String): Boolean =
        categoryAllowed(c, category) && agentAllowed(c, account)

    fun allowed(c: Context, category: String, slotId: String, account: String): Boolean =
        categoryAllowed(c, category) && agentAllowed(c, slotId, account)

    private fun minutes(raw: String, fallback: Int): Int {
        val parts = raw.replace('.', ':').split(':')
        val h = parts.getOrNull(0)?.filter { it.isDigit() }?.toIntOrNull() ?: return fallback
        val m = parts.getOrNull(1)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        return (h % 24) * 60 + (m % 60)
    }

    private val DAY_NAMES = mapOf(
        Calendar.MONDAY to "Senin", Calendar.TUESDAY to "Selasa",
        Calendar.WEDNESDAY to "Rabu", Calendar.THURSDAY to "Kamis",
        Calendar.FRIDAY to "Jumat", Calendar.SATURDAY to "Sabtu",
        Calendar.SUNDAY to "Minggu")

    /** True while quiet hours cover now, honouring chosen days. */
    fun inQuietHours(c: Context, now: Long = System.currentTimeMillis()): Boolean {
        if (!bool(c, "final_quiet_enabled", false) && !bool(c, "quiet_enabled", false)) return false
        val start = minutes(NewUiStore.str(c, "final_quiet_start", "22.00"), 22 * 60)
        val end = minutes(NewUiStore.str(c, "final_quiet_end", "07.00"), 7 * 60)
        if (start == end) return false
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val cur = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val overnight = start > end
        val inside = if (overnight) cur >= start || cur < end else cur in start until end
        if (!inside) return false
        // For the after-midnight half of an overnight window the
        // governing day is yesterday, when the window started.
        val dayCal = Calendar.getInstance().apply { timeInMillis = now }
        if (overnight && cur < end) dayCal.add(Calendar.DAY_OF_YEAR, -1)
        val dayName = DAY_NAMES[dayCal.get(Calendar.DAY_OF_WEEK)] ?: return true
        return bool(c, "final_quiet_$dayName", true)
    }

    fun soundOn(c: Context) = bool(c, "final_notif_sound", true)
    fun vibrateOn(c: Context) = bool(c, "final_notif_vibrate", true)
    fun contentMode(c: Context) =
        NewUiStore.str(c, "final_notif_content", "Nama akun dan jenis kejadian")

    /** Rewrites title/text per the chosen content mode. */
    fun content(c: Context, category: String, account: String,
                title: String, text: String): Pair<String, String> =
        when (contentMode(c)) {
            "Sembunyikan detail" -> "MuseSpace" to "Notifikasi baru"
            "Tampilkan isi pesan" -> title to text
            else -> (account.ifBlank { "MuseSpace" }) to category
        }

    /**
     * Channel id encoding the sound/vibrate choice, creating the
     * channel with matching sound and vibration on first use.
     */
    fun channelId(c: Context, base: String, name: String): String {
        val s = if (soundOn(c)) 1 else 0
        val v = if (vibrateOn(c)) 1 else 0
        val id = "${base}_s${s}v$v"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = c.getSystemService(NotificationManager::class.java)
            if (manager != null && manager.getNotificationChannel(id) == null) {
                val channel = NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT)
                if (s == 1) {
                    channel.setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
                } else channel.setSound(null, null)
                channel.enableVibration(v == 1)
                if (v == 1) channel.vibrationPattern = longArrayOf(0, 250, 120, 250)
                manager.createNotificationChannel(channel)
            }
        }
        return id
    }

    /**
     * Records an allowed event into the bell list. Returns false
     * when a switch muted it (nothing recorded, nothing posted).
     */
    fun record(c: Context, category: String, account: String, detail: String): Boolean =
        record(c, category, "", account, detail)

    fun record(c: Context, category: String, slotId: String,
               account: String, detail: String): Boolean {
        if (!allowed(c, category, slotId, account)) return false
        NewUiStore.add(c, "final_notifications", JSONObject()
            .put("at", System.currentTimeMillis()).put("category", category)
            .put("account", account).put("slot", slotId)
            .put("detail", detail).put("read", false))
        return true
    }

    /** System alert may post: allowed and outside quiet hours. */
    fun mayPostSystem(c: Context, category: String, account: String): Boolean =
        allowed(c, category, account) && !inQuietHours(c)

    fun mayPostSystem(c: Context, category: String, slotId: String,
                      account: String): Boolean =
        allowed(c, category, slotId, account) && !inQuietHours(c)

    /**
     * Real test notification through the same gate, sound,
     * vibrate and content settings. Returns an honest result
     * line for the Tes notifikasi page.
     */
    fun postTest(c: Context): String {
        val category = "Pesan baru"
        if (!categoryAllowed(c, category))
            return "Tidak terkirim: kategori Pesan baru dimatikan"
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED)
            return "Tidak terkirim: izin notifikasi belum diberikan"
        record(c, category, "MuseSpace", "Tes notifikasi")
        if (inQuietHours(c))
            return "Tercatat di daftar notifikasi, bunyi ditahan jam tenang"
        val (title, text) = content(c, category, "MuseSpace",
            "MuseSpace", "Tes notifikasi berhasil dikirim")
        val intent = Intent(c, FinalUiActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_ROUTE, ROUTE_NOTIFICATIONS)
            data = android.net.Uri.parse("musespace://route/notifikasi")
        }
        val pending = PendingIntent.getActivity(c, 9901, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(
            c, channelId(c, "musespace_test", "Tes notifikasi"))
            .setSmallIcon(R.drawable.ic_stat_muse)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(pending).setAutoCancel(true)
            .build()
        return try {
            NotificationManagerCompat.from(c).notify(9901, notification)
            "Terkirim ke notifikasi sistem"
        } catch (_: SecurityException) {
            "Tidak terkirim: izin notifikasi ditolak sistem"
        }
    }
}
