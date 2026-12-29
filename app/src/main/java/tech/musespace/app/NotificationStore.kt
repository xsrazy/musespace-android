package tech.musespace.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Notification rows for the bell list (build 87 unification).
 *
 * There is exactly one store now: the "final_notifications"
 * array NotificationGate records into and the bell page
 * reads. The old A-I panel store ("notifications", with
 * categories from pages that no longer exist) is migrated
 * into the bell list on first read and then cleared, so no
 * event is written to a list nobody reads any more.
 *
 * The Category enum stays only as a legacy mapping for old
 * callers; stored rows carry the bell category string.
 */
object NotificationStore {

    enum class Category(val code: String, val legacy: String, val page: String) {
        A("A", "Akun", "NOTIF_PANEL_A"),
        B("B", "Kuota", "NOTIF_PANEL_B"),
        C("C", "Group Chat", "NOTIF_PANEL_C"),
        D("D", "Broadcast", "NOTIF_PANEL_D"),
        E("E", "Tugas", "NOTIF_PANEL_E"),
        F("F", "Auto Approve", "NOTIF_PANEL_F"),
        G("G", "Cadangan", "NOTIF_PANEL_G"),
        H("H", "File", "NOTIF_PANEL_H"),
        I("I", "Umum", "NOTIF_PANEL_I");

        companion object {
            fun fromCode(code: String?): Category =
                values().firstOrNull { it.code.equals(code, true) } ?: I

            /** Maps the legacy category strings used across the app. */
            fun fromLegacy(raw: String?): Category = when (raw?.trim()?.lowercase()) {
                "a", "akun", "sesi", "session", "relogin", "login" -> A
                "b", "kuota", "quota", "token", "reset" -> B
                "c", "group chat", "group", "grup" -> C
                "d", "broadcast" -> D
                "e", "tugas", "task", "tasks" -> E
                "f", "auto approve", "izin", "permission", "keamanan", "security" -> F
                "g", "cadangan", "backup" -> G
                "h", "file", "lampiran", "attachment" -> H
                else -> I
            }
        }
    }

    data class Item(
        val id: String,
        val at: Long,
        val updatedAt: Long,
        val category: Category,
        val title: String,
        val detail: String,
        val agent: String,
        val read: Boolean,
        val resolved: Boolean,
        val count: Int,
        val quiet: Boolean,
        val target: String,
        val dedupe: String = "",
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id).put("at", at).put("updatedAt", updatedAt)
            .put("cat", category.code).put("category", category.legacy)
            .put("title", title).put("detail", detail).put("agent", agent)
            .put("read", read).put("resolved", resolved).put("count", count)
            .put("quiet", quiet).put("target", target)
            .put("dedupe", dedupe.ifBlank { dedupeKey(category, agent, title) })

        companion object {
            fun fromJson(o: JSONObject): Item {
                val at = o.optLong("at")
                val title = o.optString("title")
                val storedCat = if (o.has("cat")) Category.fromCode(o.optString("cat"))
                    else Category.fromLegacy(o.optString("category"))
                val cat = storedCat
                val informational = false
                val agent = o.optString("agent")
                return Item(
                    id = o.optString("id").ifBlank { at.toString() },
                    at = at,
                    updatedAt = o.optLong("updatedAt", at),
                    category = cat,
                    title = title,
                    detail = o.optString("detail"),
                    agent = agent,
                    read = o.optBoolean("read") || informational,
                    resolved = o.optBoolean("resolved") || informational,
                    count = o.optInt("count", 1).coerceAtLeast(1),
                    quiet = o.optBoolean("quiet"),
                    target = if (cat != storedCat) cat.page
                        else o.optString("target").ifBlank { cat.page },
                    dedupe = if (cat != storedCat) dedupeKey(cat, agent, title)
                        else o.optString("dedupe"),
                )
            }
        }
    }

    private const val KEY = "final_notifications"
    private const val LEGACY_KEY = "notifications"
    private const val MAX_ITEMS = 200

    fun dedupeKey(category: Category, agent: String, title: String): String =
        category.code + "|" + agent.trim().lowercase() + "|" + title.trim().lowercase()

    /** Legacy category string to bell category. */
    private fun bellCategory(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "cadangan", "backup", "g" -> "Pengingat cadangan"
        "kuota", "quota", "token", "b" -> "Kuota habis"
        "reset" -> "Reset kuota"
        "akun", "sesi", "session", "relogin", "login", "a" -> "Perlu login ulang"
        else -> raw?.takeIf { it in NotificationGate.CATEGORIES } ?: "Pesan baru"
    }

    /** One-time migration of A-I rows into the bell list. */
    @Synchronized
    private fun migrateLegacy(context: Context) {
        val legacy = NewUiStore.list(context, LEGACY_KEY)
        if (legacy.isEmpty()) return
        val bell = NewUiStore.list(context, KEY).toMutableList()
        legacy.forEach { o ->
            bell.add(JSONObject()
                .put("at", o.optLong("at").takeIf { it > 0 }
                    ?: System.currentTimeMillis())
                .put("category", bellCategory(
                    o.optString("category").ifBlank { o.optString("cat") }))
                .put("account", o.optString("agent"))
                .put("detail", o.optString("detail")
                    .ifBlank { o.optString("title") })
                .put("read", o.optBoolean("read")))
        }
        saveBell(context, bell.sortedByDescending { it.optLong("at") })
        NewUiStore.clear(context, LEGACY_KEY)
    }

    private fun saveBell(context: Context, rows: List<JSONObject>) {
        val arr = JSONArray()
        rows.take(MAX_ITEMS).forEach { arr.put(it) }
        NewUiStore.setStr(context, KEY, arr.toString())
    }

    private fun bellRows(context: Context): List<JSONObject> {
        migrateLegacy(context)
        return NewUiStore.list(context, KEY)
            .sortedByDescending { it.optLong("at") }
    }

    fun items(context: Context): List<Item> = bellRows(context).map { o ->
        val at = o.optLong("at")
        Item(
            id = at.toString(), at = at, updatedAt = at,
            category = Category.fromLegacy(o.optString("category")),
            title = o.optString("category"),
            detail = o.optString("detail"),
            agent = o.optString("account"),
            read = o.optBoolean("read"), resolved = o.optBoolean("read"),
            count = 1, quiet = false, target = "", dedupe = "",
        )
    }

    fun items(context: Context, category: Category): List<Item> =
        items(context).filter { it.category == category }

    fun unresolved(context: Context): List<Item> = items(context).filter { !it.resolved }

    fun unreadCount(context: Context): Int = items(context).count { !it.read }

    fun unresolvedCount(context: Context): Int = items(context).count { !it.resolved }

    fun inQuietHours(context: Context, now: Long = System.currentTimeMillis()): Boolean =
        NotificationGate.inQuietHours(context, now)

    /**
     * Posts into the bell list through the same gate as every
     * other notification. Returns null when a switch muted it.
     */
    @Synchronized
    fun post(
        context: Context,
        category: Category,
        title: String,
        detail: String,
        agent: String = "",
        target: String = "",
        dedupe: String = "",
    ): Item? {
        val bell = bellCategory(category.legacy)
        if (!NotificationGate.record(context, bell, agent,
                detail.ifBlank { title })) return null
        return items(context).firstOrNull()
    }

    /** Legacy entry point: category is a legacy string such as "Cadangan". */
    fun postLegacy(context: Context, category: String, title: String, detail: String): Item? {
        val bell = bellCategory(category)
        if (!NotificationGate.record(context, bell, "",
                detail.ifBlank { title })) return null
        return items(context).firstOrNull()
    }

    private fun mutateBell(context: Context, change: (JSONObject) -> JSONObject) {
        saveBell(context, bellRows(context).map(change))
    }

    fun markRead(context: Context, id: String) =
        mutateBell(context) { if (it.optLong("at").toString() == id) it.put("read", true) else it }

    fun markReadAt(context: Context, at: Long) =
        mutateBell(context) { if (it.optLong("at") == at) it.put("read", true) else it }

    fun markAllRead(context: Context) =
        mutateBell(context) { it.put("read", true) }

    fun markCategoryRead(context: Context, category: Category) =
        mutateBell(context) {
            if (Category.fromLegacy(it.optString("category")) == category)
                it.put("read", true) else it
        }

    /** Bell rows have no separate resolved state; resolving reads. */
    fun resolve(context: Context, id: String) = markRead(context, id)

    fun resolveKey(context: Context, category: Category, agent: String, title: String) =
        markCategoryRead(context, category)

    fun resolveCategory(context: Context, category: Category) =
        markCategoryRead(context, category)

    fun remove(context: Context, id: String) =
        saveBell(context, bellRows(context).filter { it.optLong("at").toString() != id })

    fun clearResolved(context: Context) =
        saveBell(context, bellRows(context).filter { !it.optBoolean("read") })

    fun clearAll(context: Context) {
        NewUiStore.clear(context, KEY)
        NewUiStore.clear(context, LEGACY_KEY)
    }
}
