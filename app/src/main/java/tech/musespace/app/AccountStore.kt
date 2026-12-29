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

import android.app.ActivityManager
import android.content.Context
import java.io.File

/**
 * The user's account list, persisted in SharedPreferences as a single
 * string of "slotId:displayName" entries joined by ';'. Display names
 * are sanitised so the separators can never corrupt the format.
 * A fresh install starts with an empty list; accounts only exist once
 * the user adds them.
 */
object AccountStore {

    private const val PREFS_NAME = "muse_accounts"
    private const val KEY_LIST = "account_list"
    private const val MAX_NAME_LENGTH = 40

    /** All accounts as (slotId, displayName) pairs, in insertion order. */
    fun load(context: Context): List<Pair<String, String>> {
        val raw = prefs(context).getString(KEY_LIST, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(';').mapNotNull { entry ->
            val cut = entry.indexOf(':')
            if (cut <= 0) return@mapNotNull null
            val id = entry.substring(0, cut)
            val name = entry.substring(cut + 1)
            // Drop entries whose slot no longer exists.
            if (AccountRegistry.slotById(id) == null) null else id to name
        }
    }

    /**
     * Adds an account into the first free slot.
     * @return the slot id used, or null when all slots are taken.
     */
    fun add(context: Context, name: String): String? {
        val current = load(context).toMutableList()
        val used = current.map { it.first }.toSet()
        val free = AccountRegistry.slots.firstOrNull { it.id !in used } ?: return null
        val label = clean(name).ifBlank { Strings.of(context).accountDefault(AccountRegistry.indexOf(free.id) + 1) }
        current.add(free.id to label)
        save(context, current)
        return free.id
    }

    /**
     * Adds an account into a specific slot (backup import). Returns
     * false when the slot is unknown or already taken.
     */
    fun addAtSlot(context: Context, slotId: String, name: String): Boolean {
        if (AccountRegistry.slotById(slotId) == null) return false
        val current = load(context).toMutableList()
        if (current.any { it.first == slotId }) return false
        val label = clean(name).ifBlank { Strings.of(context).accountDefault(AccountRegistry.indexOf(slotId) + 1) }
        current.add(slotId to label)
        save(context, current)
        return true
    }

    /**
     * Empties the account list without touching WebView profiles
     * (backup import replaces the list wholesale; the caller decides
     * what happens to sessions).
     */
    fun clearListOnly(context: Context) {
        save(context, emptyList())
    }

    /** Renames an account. Blank input keeps the old name. */
    fun rename(context: Context, slotId: String, newName: String) {
        val label = clean(newName)
        if (label.isBlank()) return
        val updated = load(context).map { (id, name) ->
            if (id == slotId) id to label else id to name
        }
        save(context, updated)
    }

    /**
     * Removes an account from the list and wipes its WebView profile
     * directory, which logs that account out for good. The slot's
     * session process (":<slotId>") is also killed: without that, a
     * still-alive session activity keeps the old account's name in
     * its in-process SharedPreferences cache and its old WebView,
     * and Android hands that stale instance back (via
     * REORDER_TO_FRONT) when a new account later reuses the same
     * slot - so the new card would show the deleted account's name
     * inside the session (v1.5.33). The main process is never
     * touched; only the "<package>:<slotId>" process is killed.
     * The session activity also finishes itself when it finds its
     * slot is no longer registered (see MuseSessionActivity.onResume).
     */
    fun remove(context: Context, slotId: String) {
        save(context, load(context).filter { it.first != slotId })
        wipeProfile(context, slotId)
        killSessionProcess(context, slotId)
    }

    private fun killSessionProcess(context: Context, slotId: String) {
        try {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return
            val target = "${context.packageName}:$slotId"
            val proc = manager.runningAppProcesses
                ?.firstOrNull { it.processName == target } ?: return
            android.os.Process.killProcess(proc.pid)
        } catch (_: Exception) {
            // Best effort only; the account is already off the list
            // and its profile directory is wiped.
        }
    }

    fun nameOf(context: Context, slotId: String): String? =
        load(context).firstOrNull { it.first == slotId }?.second

    private fun wipeProfile(context: Context, slotId: String) {
        try {
            // WebView stores a suffixed profile in "app_webview_<suffix>".
            val dir = File(context.applicationContext.dataDir, "app_webview_$slotId")
            if (dir.exists()) dir.deleteRecursively()
        } catch (_: Exception) {
            // Best effort only; the account is already off the list.
        }
    }

    private fun save(context: Context, accounts: List<Pair<String, String>>) {
        val raw = accounts.joinToString(";") { (id, name) -> "$id:${clean(name)}" }
        prefs(context).edit().putString(KEY_LIST, raw).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun clean(name: String): String =
        name.trim()
            .replace(';', ' ')
            .replace(':', ' ')
            .replace('\n', ' ')
            .take(MAX_NAME_LENGTH)
}
